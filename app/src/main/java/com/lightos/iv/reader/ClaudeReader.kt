package com.lightos.iv.reader

import com.anthropic.client.AnthropicClient
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.WebFetchTool20260209
import com.anthropic.models.messages.WebSearchTool20260209
import com.lightos.iv.agent.ClaudeAgent
import com.lightos.iv.data.AgentConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.URI

/**
 * When the phone can't read a page itself, Claude can, with the owner's own key. Claude's
 * servers fetch the page, so the site sees Anthropic, not the phone. Only ever after the
 * phone has tried, and never for anything but the page the owner tapped.
 *
 * A paywall stays a paywall: Claude is told to stop at one, and when looking for the story
 * elsewhere, the paywalled site is the one place it can't go.
 */
object ClaudeReader {
    /** Claude's answer when there's nothing to tell. */
    const val NOTHING = "NO_ARTICLE"

    /** Tells the owner what the page at [url] says. Null when Claude couldn't read it either. */
    suspend fun read(cfg: AgentConfig, url: String): ReadablePage? {
        val prompt = """
            The owner tapped a web result in LightOS, but their phone couldn't load the page. Use web_fetch on this address, then tell them what the page says.

            Address: $url

            Retell it closely and completely, in the page's own order. Keep its facts, names, numbers and dates, and quote only short phrases. Plain words: no preamble, no opinion, no notes about yourself.
            Format: the first line is "# " and the page's headline. Then paragraphs. "## " starts a section heading, "- " a list item.
            If the page can't be fetched, or shows only a paywall, a sign-in, a cookie wall or an error, reply with only: $NOTHING
        """.trimIndent()
        return ask(cfg, prompt, fetchTool(blocked = null), search = null)?.let { parse(it, url, site(url), ReadablePage.Teller.Claude) }
    }

    /** Finds open coverage of the same story, from anywhere but the page's own site. */
    suspend fun elsewhere(cfg: AgentConfig, url: String, title: String): ReadablePage? {
        val host = site(url)
        val prompt = """
            The owner wants to know what this story says, but the page is behind a paywall or won't load:
            "$title" ($url)

            Use web_search to find openly available coverage of the same story on other sites, read the best one or two with web_fetch, and tell the owner what happened. Don't try to get around the paywall.
            Format: the first line is "# " and a short headline. Then two to five short paragraphs in plain words. Say so plainly if the coverage is thin or the sources disagree. Then a line "Sources:" and each source you used as "- [Its title](its address)".
            If you can't find the same story, reply with only: $NOTHING
        """.trimIndent()
        val blocked = host.takeIf { it.contains('.') }
        return ask(cfg, prompt, fetchTool(blocked), searchTool(blocked))?.let { parse(it, url, "Other coverage", ReadablePage.Teller.Elsewhere) }
    }

    private fun fetchTool(blocked: String?) = WebFetchTool20260209.builder()
        .maxUses(3L)
        // An article, not a whole site: this also keeps the cost to a few cents.
        .maxContentTokens(40_000L)
        .apply { if (blocked != null) blockedDomains(listOf(blocked)) }
        .build()

    private fun searchTool(blocked: String?) = WebSearchTool20260209.builder()
        .maxUses(3L)
        .apply { if (blocked != null) blockedDomains(listOf(blocked)) }
        .build()

    private suspend fun ask(
        cfg: AgentConfig,
        prompt: String,
        fetch: WebFetchTool20260209,
        search: WebSearchTool20260209?,
    ): String? {
        val client = clientFor(cfg.apiKey)
        val messages = mutableListOf(MessageParam.builder().role(MessageParam.Role.USER).content(prompt).build())
        // Claude's own fetching can pause part way; it carries on from where it was.
        repeat(MAX_RESUMES + 1) {
            val request = MessageCreateParams.builder()
                .model(cfg.model)
                .maxTokens(8_000L)
                .messages(messages)
                .addTool(fetch)
            search?.let { request.addTool(it) }
            if (CURRENT.containsMatchIn(cfg.model)) {
                request.outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
            }
            val reply = runInterruptible(Dispatchers.IO) { client.messages().create(request.build()) }
            when (reply.stopReason().orElse(null)) {
                StopReason.PAUSE_TURN -> {
                    messages += reply.toParam()
                    return@repeat
                }
                StopReason.END_TURN -> {
                    val text = reply.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()
                    return text.takeIf { it.isNotEmpty() && NOTHING !in it.take(40) }
                }
                // Declined, cut off or anything else: nothing half-told is shown.
                else -> return null
            }
        }
        return null
    }

    private var client: Pair<String, AnthropicClient>? = null

    @Synchronized
    private fun clientFor(key: String): AnthropicClient {
        client?.let { (with, made) -> if (with == key) return made }
        return ClaudeAgent.connect(key).also { client = key to it }
    }

    private val CURRENT = Regex("^claude-(?:fable|opus|sonnet|haiku)-5")
    private const val MAX_RESUMES = 2

    fun site(url: String): String =
        runCatching { URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull().orEmpty()

    private val LINK = Regex("""\[([^\]]+)]\((https?://[^)\s]+)\)""")

    /** Claude's words, as a page. Null when there's too little to be worth showing. */
    fun parse(text: String, url: String, site: String, teller: ReadablePage.Teller): ReadablePage? {
        var title: String? = null
        val blocks = mutableListOf<ReadablePage.Block>()
        val sources = mutableListOf<ReadablePage.Source>()
        var inSources = false
        val para = StringBuilder()
        fun flush() {
            if (para.isNotBlank()) blocks += ReadablePage.Block.Para(para.toString().trim())
            para.clear()
        }
        text.lines().map { it.trim() }.forEach { line ->
            val plain = line.replace("**", "").replace("__", "")
            when {
                plain.isEmpty() -> flush()
                inSources -> LINK.find(plain)?.let { m ->
                    sources += ReadablePage.Source(m.groupValues[1].trim(), m.groupValues[2])
                }
                plain.trimEnd(':').equals("Sources", ignoreCase = true) -> { flush(); inSources = true }
                plain.startsWith("# ") && title == null && blocks.isEmpty() -> title = plain.drop(2).trim()
                plain.startsWith("#") -> { flush(); blocks += ReadablePage.Block.Heading(plain.trimStart('#').trim()) }
                plain.startsWith("- ") || plain.startsWith("* ") -> {
                    flush(); blocks += ReadablePage.Block.Item(LINK.replace(plain.drop(2).trim()) { it.groupValues[1] })
                }
                plain.startsWith(">") -> { flush(); blocks += ReadablePage.Block.Quote(plain.trimStart('>').trim()) }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(LINK.replace(plain) { it.groupValues[1] }) }
            }
        }
        flush()
        if (blocks.sumOf { it.text.length } < ENOUGH) return null
        return ReadablePage(
            url = url,
            title = title ?: site,
            site = site,
            byline = null,
            blocks = blocks,
            teller = teller,
            sources = sources,
        )
    }

    private const val ENOUGH = 120
}
