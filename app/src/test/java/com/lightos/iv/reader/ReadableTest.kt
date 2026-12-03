package com.lightos.iv.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadableTest {
    private val para = "Arsenal drew one each at Brentford on Wednesday night, a late goal taking the points away from them in west London. "
    private val more = "The visitors had led through a fine strike before the break, and looked the stronger side for most of the evening. "
    private val last = "Next for both is a home game on Saturday, with the league table tight at the top as the winter fixtures begin. "

    private fun page(body: String, head: String = "") = """
        <html><head><title>Match report | Example News</title>
        <meta property="og:title" content="Brentford 1–1 Arsenal">
        <meta property="og:site_name" content="Example News">
        <meta name="author" content="A. Writer">$head</head>
        <body>$body</body></html>
    """.trimIndent()

    @Test fun keepsTheArticleWordsAndLeavesTheRest() {
        val html = page(
            """
            <header><nav><a href="/">Home</a><a href="/sport">Sport</a></nav></header>
            <div class="cookie-banner"><p>We use cookies to make this site work properly for everyone who visits.</p></div>
            <article>
              <h1>Brentford 1–1 Arsenal</h1>
              <p>$para</p>
              <h2>How it happened</h2>
              <p>$more$last</p>
              <blockquote><p>“We wanted more from today,” the manager said.</p></blockquote>
              <ul><li>Brentford 1–1 Arsenal</li><li>Arsenal 2–0 Everton</li></ul>
              <div class="share-tools"><p>Share this on every social network you have ever used today.</p></div>
              <script>track()</script>
              <p>$last</p>
            </article>
            <aside><p>Most read: something else entirely that nobody asked for in this article.</p></aside>
            <footer><p>Copyright Example News, all rights reserved, every single one of them.</p></footer>
            """,
        )
        val read = Readable.parse(html, "https://www.example.com/report")
        assertNotNull(read)
        read!!
        assertEquals("Brentford 1–1 Arsenal", read.title)
        assertEquals("Example News", read.site)
        assertEquals("A. Writer", read.byline)
        val texts = read.blocks.map { it.text }
        assertFalse("the title isn't read twice", read.blocks.first() is ReadablePage.Block.Heading)
        assertTrue(read.blocks.contains(ReadablePage.Block.Heading("How it happened")))
        assertTrue(read.blocks.contains(ReadablePage.Block.Quote("“We wanted more from today,” the manager said.")))
        assertTrue(read.blocks.contains(ReadablePage.Block.Item("Arsenal 2–0 Everton")))
        listOf("cookies", "Share this", "Most read", "Copyright", "Home").forEach { noise ->
            assertTrue("leaves out \"$noise\"", texts.none { it.contains(noise) })
        }
    }

    @Test fun findsTheWordsWithoutAnArticleTag() {
        val html = page(
            """
            <div id="menu"><a>One</a><a>Two</a></div>
            <div class="mw-parser-output">
              <p>$para$more<sup class="reference">[1]</sup></p>
              <p>$more$last</p>
              <table class="infobox"><tr><td>Founded 1886 and a lot of other table text</td></tr></table>
              <p>$last$para</p>
            </div>
            """,
        )
        val read = Readable.parse(html, "https://en.example.org/wiki/Arsenal")!!
        assertEquals(3, read.blocks.size)
        assertTrue(read.blocks.none { it.text.contains("[1]") || it.text.contains("Founded") })
    }

    @Test fun aPageWithoutEnoughWordsIsntShownAsOne() {
        val paywall = page("<article><h1>Brentford 1–1 Arsenal</h1><p>Subscribe to keep reading.</p></article>")
        assertNull(Readable.parse(paywall, "https://example.com/p"))
        assertNull(Readable.parse("<html><body><div id=app></div><script>render()</script></body></html>", "https://example.com"))
    }

    @Test fun theSiteIsItsAddressWhenItDoesntSay() {
        val html = "<html><head><title>Notes</title></head><body><div><p>$para$more</p><p>$last$para</p></div></body></html>"
        val read = Readable.parse(html, "https://www.example.net/notes")!!
        assertEquals("example.net", read.site)
        assertEquals("Notes", read.title)
        assertNull(read.byline)
    }
}
