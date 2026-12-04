package com.lightos.iv.answers

import com.anthropic.client.AnthropicClient
import com.anthropic.models.messages.MessageCreateParams
import com.lightos.iv.agent.ClaudeAgent
import com.lightos.iv.data.AgentConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.time.LocalDate

/**
 * A sentence or two above web results, from those results only, with [n] naming each one
 * used. Only with the owner's own Claude key; only the question and the results' titles and
 * lines are sent, never anything else from the phone. A small, fast model: about a tenth of a cent.
 */
object WebBrief {
    /** Fast and cheap, for a sentence or two. */
    const val MODEL = "claude-haiku-5-5"

    suspend fun write(cfg: AgentConfig, q: String, links: List<Link>): String? {
        if (links.isEmpty()) return null
        val numbered = links.mapIndexed { i, l ->
            "[${i + 1}] ${l.title} (${l.site})" + (l.snippet?.let { "\n    $it" } ?: "")
        }.joinToString("\n")
        val prompt = """
            Today is ${LocalDate.now()}. Someone searched: "$q"

            Web results:
            $numbered

            Answer their question in one or two short, plain sentences, using only what these results say. Put [n] right after each claim, naming the result it came from. Lead with the answer itself (who won and the score, the date, the number). Say so if the results disagree or might be out of date.
            No preamble, no lists, no Markdown. If the results don't answer the question, reply with only: ${WebSense.NO_ANSWER}
        """.trimIndent()
        val request = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(300L)
            .addUserMessage(prompt)
            .build()
        val reply = runInterruptible(Dispatchers.IO) { clientFor(cfg.apiKey).messages().create(request) }
        val text = reply.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString(" ")
        return WebSense.tidyBrief(text, links.size)
    }

    private var client: Pair<String, AnthropicClient>? = null

    @Synchronized
    private fun clientFor(key: String): AnthropicClient {
        client?.let { (with, made) -> if (with == key) return made }
        return ClaudeAgent.connect(key).also { client = key to it }
    }
}
