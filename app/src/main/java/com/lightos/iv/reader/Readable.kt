package com.lightos.iv.reader

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.concurrent.TimeUnit

/** A web page as words only: what it's called, where it's from and what it says. */
data class ReadablePage(
    val url: String,
    val title: String,
    val site: String,
    val byline: String?,
    val blocks: List<Block>,
    /** Who put it into words: the page itself, or Claude when the phone couldn't read it. */
    val teller: Teller = Teller.Page,
    /** Where Claude's account came from, when it looked beyond the page. */
    val sources: List<Source> = emptyList(),
) {
    enum class Teller { Page, Claude, Elsewhere }
    data class Source(val title: String, val url: String)

    sealed interface Block {
        val text: String
        data class Heading(override val text: String) : Block
        data class Para(override val text: String) : Block
        data class Item(override val text: String) : Block
        data class Quote(override val text: String) : Block
    }
}

/**
 * Fetches a page on the phone, as a browser would, and keeps only its words. Nothing goes
 * anywhere but the page's own site. Null when it has too little to read: a paywall, a
 * sign-in, or a page built only by scripts.
 */
object Readable {
    private val http by lazy {
        OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).followRedirects(true).build()
    }

    /** Sites answer a plain phone browser best; LightOS reads the page, it doesn't run it. */
    private const val AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    private const val MAX_BYTES = 4L * 1024 * 1024

    /** Less than this many letters of paragraphs isn't an article worth showing as one. */
    internal const val ENOUGH = 400

    fun fetch(url: String): ReadablePage? {
        val request = Request.Builder().url(url).header("User-Agent", AGENT)
            .header("Accept", "text/html,application/xhtml+xml").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val type = body.contentType()
            if (type != null && type.subtype != "html" && type.subtype != "xhtml+xml") return null
            if (body.contentLength() > MAX_BYTES) return null
            val source = body.source()
            // True when there's at least this much: more than a page of words ever needs.
            if (source.request(MAX_BYTES)) return null
            val html = source.buffer.readString(type?.charset() ?: Charsets.UTF_8)
            return parse(html, response.request.url.toString())
        }
    }

    private val NOISE = listOf(
        "script", "style", "noscript", "template", "svg", "canvas", "iframe", "form", "button", "input", "select",
        "nav", "header", "footer", "aside", "menu", "dialog", "table", "figure", "picture", "video", "audio", "sup",
        "[role=navigation]", "[role=banner]", "[role=contentinfo]", "[role=complementary]", "[role=dialog]",
        "[aria-hidden=true]", "[hidden]",
        ".mw-editsection", ".reference", ".reflist", ".navbox", ".infobox", ".hatnote", ".thumb", ".toc",
    ).joinToString(",")

    private val NOISE_NAMES = Regex(
        "(^|[-_ ])(ad|ads|advert|promo|share|social|related|recommend|newsletter|subscribe|signup|comment|comments|" +
            "cookie|consent|banner|popup|modal|breadcrumb|sidebar|footer|byline-share|paywall|outbrain|taboola)([-_ ]|$)",
        RegexOption.IGNORE_CASE,
    )

    private const val BLOCKS = "h1,h2,h3,h4,p,li,blockquote,pre"

    fun parse(html: String, url: String): ReadablePage? {
        val doc = Jsoup.parse(html, url)
        val title = meta(doc, "og:title") ?: doc.title().ifBlank { null } ?: doc.selectFirst("h1")?.text()
        val site = meta(doc, "og:site_name") ?: host(url)
        val byline = meta(doc, "author")?.takeIf { it.length < 80 && !it.startsWith("http") }

        doc.select(NOISE).remove()
        doc.getAllElements().filter { e ->
            e !== doc.body() && e.tagName() !in setOf("html", "body", "article", "main") &&
                (NOISE_NAMES.containsMatchIn(e.className()) || NOISE_NAMES.containsMatchIn(e.id())) &&
                // A name like "no-ads" on the whole story mustn't take the story with it.
                e.select("p").sumOf { it.text().length } < 600
        }.forEach { it.remove() }

        val root = best(doc) ?: return null
        val blocks = root.select(BLOCKS)
            // Only the innermost, so a quote's paragraphs aren't read twice.
            .filter { e -> e.select(BLOCKS).size == 1 }
            .mapNotNull { e ->
                val text = e.text().trim()
                if (text.length < 2) return@mapNotNull null
                when (e.tagName()) {
                    "h1", "h2", "h3", "h4" -> ReadablePage.Block.Heading(text)
                    "li" -> if (e.closest("blockquote") != null) ReadablePage.Block.Quote(text) else ReadablePage.Block.Item(text)
                    else -> if (e.closest("blockquote") != null) ReadablePage.Block.Quote(text) else ReadablePage.Block.Para(text)
                }
            }
            .dropWhile { it is ReadablePage.Block.Heading && title != null && same(it.text, title) }
            .let { all -> all.filterIndexed { i, b -> i == 0 || b != all[i - 1] } }

        if (blocks.filterIsInstance<ReadablePage.Block.Para>().sumOf { it.text.length } < ENOUGH) return null
        return ReadablePage(url, title?.trim() ?: site, site, byline, blocks)
    }

    /** The article, or else the element holding the most paragraph text. */
    private fun best(doc: Document): Element? {
        val scores = HashMap<Element, Int>()
        doc.select("p").forEach { p ->
            val n = p.text().length
            if (n < 25) return@forEach
            p.parent()?.let { scores.merge(it, n, Int::plus) }
            p.parent()?.parent()?.let { scores.merge(it, n / 2, Int::plus) }
        }
        val top = scores.maxByOrNull { it.value }?.key
        val article = doc.select("article").maxByOrNull { a -> a.select("p").sumOf { it.text().length } }
        val articleText = article?.select("p")?.sumOf { it.text().length } ?: 0
        val topText = top?.select("p")?.sumOf { it.text().length } ?: 0
        return if (article != null && articleText >= topText / 2) article else top ?: doc.body()
    }

    private fun meta(doc: Document, name: String): String? =
        (doc.selectFirst("meta[property=$name]") ?: doc.selectFirst("meta[name=$name]"))
            ?.attr("content")?.trim()?.ifBlank { null }

    private fun host(url: String): String =
        runCatching { URI(url).host.removePrefix("www.") }.getOrNull() ?: url

    private fun same(a: String, b: String): Boolean {
        val x = a.lowercase().filter { it.isLetterOrDigit() }
        val y = b.lowercase().filter { it.isLetterOrDigit() }
        return x.isNotEmpty() && (y.startsWith(x) || x.startsWith(y))
    }
}
