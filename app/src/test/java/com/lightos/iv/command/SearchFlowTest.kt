package com.lightos.iv.command

import com.lightos.iv.answers.WebSense
import com.lightos.iv.data.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Real-world things people type, and where Enter sends each one. The table is kept with the
 * screens (search-flow.txt) so the whole flow can be read at a glance.
 */
class SearchFlowTest {
    private val apps = listOf("Maps", "Messages", "Notion", "Spotify", "YouTube").map { AppEntry(it, "pkg.${it.lowercase()}") }

    private fun enter(q: String): String {
        val s = Resolver.resolve(q, apps, true, webResults = true).firstOrNull() ?: return "nothing"
        return when (s) {
            is Suggestion.LookUp -> when (val l = s.lookup) {
                is Lookup.About -> "Wikipedia: ${l.subject}"
                is Lookup.Weather -> "Weather: ${l.place}"
            }
            is Suggestion.SearchWeb -> "Web" + (WebSense.freshness(q)?.let { " (fresh: $it)" } ?: "") + " + Claude's answer"
            is Suggestion.Ask -> if (s.assistantReady) "Assistant" else "Browser"
            else -> s::class.simpleName.orEmpty()
        }
    }

    private val asked = listOf(
        "who is spike lee", "Taylor Swift", "what is photosynthesis", "Mount Everest", "quien es Bad Bunny",
        "did arsenal win", "lakers score last night", "latest iphone", "news today", "cheap flights to madrid",
        "best pizza in chicago", "nvda stock price", "weather in denver", "will it rain tomorrow",
        "how do vaccines work", "why is the sky blue", "compare iphone and pixel", "should I learn kotlin or swift",
        "what's on my calendar today", "text ana and then call mom", "15% of 80", "5 km in miles",
        "lofi on youtube", "open spotify", "coffee near me",
    )

    @Test fun whereEachQuestionGoes() {
        val table = asked.joinToString("\n") { q -> "%-36s → %s".format(q, enter(q)) }
        System.getProperty("screens.dir")?.let { dir -> File(dir).apply { mkdirs() }.resolve("search-flow.txt").writeText(table + "\n") }
        assertEquals("Wikipedia: spike lee", enter("who is spike lee"))
        assertEquals("Assistant", enter("why is the sky blue"))
        assertEquals("Web (fresh: pm) + Claude's answer", enter("did arsenal win"))
    }
}
