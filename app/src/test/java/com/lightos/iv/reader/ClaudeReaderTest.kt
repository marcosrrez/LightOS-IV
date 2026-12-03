package com.lightos.iv.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeReaderTest {
    private val url = "https://www.example.com/news/story"

    @Test fun claudesWordsBecomeAPage() {
        val page = ClaudeReader.parse(
            """
            # A bridge opens after ten years

            The new bridge opened on **Monday** morning, linking the two halves of the made-up town of Riverton.
            It took ten years and cost more than first planned.

            ## What changes
            - Buses no longer go the long way round.
            - The old ferry stops at the end of the month.
            > "It feels like one town now," a resident said.
            """.trimIndent(),
            url, ClaudeReader.site(url), ReadablePage.Teller.Claude,
        )!!
        assertEquals("A bridge opens after ten years", page.title)
        assertEquals("example.com", page.site)
        assertEquals(ReadablePage.Teller.Claude, page.teller)
        val first = page.blocks.first() as ReadablePage.Block.Para
        assertTrue("Lines of one paragraph join, bold marks go", first.text.startsWith("The new bridge opened on Monday morning"))
        assertTrue(first.text.endsWith("cost more than first planned."))
        assertEquals(ReadablePage.Block.Heading("What changes"), page.blocks[1])
        assertEquals(2, page.blocks.count { it is ReadablePage.Block.Item })
        assertTrue(page.blocks.last() is ReadablePage.Block.Quote)
    }

    @Test fun sourcesAreKeptApartAsLinks() {
        val page = ClaudeReader.parse(
            """
            # Riverton's bridge opens

            Two other papers covered the opening. Both say the bridge opened on Monday after ten years of work, and both mention the ferry closing.

            Sources:
            - [Bridge opens in Riverton](https://example.org/bridge)
            - [Ferry to close](https://example.net/ferry)
            """.trimIndent(),
            url, "Other coverage", ReadablePage.Teller.Elsewhere,
        )!!
        assertEquals(1, page.blocks.size)
        assertEquals(
            listOf(
                ReadablePage.Source("Bridge opens in Riverton", "https://example.org/bridge"),
                ReadablePage.Source("Ferry to close", "https://example.net/ferry"),
            ),
            page.sources,
        )
    }

    @Test fun tooLittleIsNothing() {
        assertNull(ClaudeReader.parse("# Sorry\n\nNothing here.", url, "example.com", ReadablePage.Teller.Claude))
    }
}
