package com.lightos.iv.answers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebSenseTest {
    @Test fun freshnessFollowsTheWordsAboutTime() {
        listOf(
            "did arsenal win last night" to "pd",
            "news today" to "pd",
            "did arsenal win" to "pm",
            "lakers score" to "pm",
            "latest iphone" to "pw",
            "best movies this year" to "py",
            "who is spike lee" to null,
            "current president of france" to null,
            "lost in translation" to null,
            "how to win at chess" to null,
        ).forEach { (q, f) -> assertEquals(q, f, WebSense.freshness(q)) }
    }

    @Test fun theRealThingMovesUpButOnlyANudge() {
        val farm = Link("10 best ways to boil an egg", "https://a.com/x", "a.com", null)
        val plain = Link("Boiling eggs", "https://b.com/x", "b.com", null)
        val trusted = Link("Egg", "https://en.wikipedia.org/wiki/Egg", "en.wikipedia.org", null)
        val gov = Link("Egg safety", "https://www.fda.gov/eggs", "fda.gov", null)
        val pin = Link("Eggs", "https://pinterest.com/e", "pinterest.com", null)
        assertEquals(listOf(trusted, gov, plain, farm, pin), WebSense.order(listOf(farm, plain, trusted, gov, pin)))
        assertEquals("Equals keep Brave's order", listOf(plain, Link("B", "u", "c.com", null)), WebSense.order(listOf(plain, Link("B", "u", "c.com", null))))
    }

    @Test fun aBriefHoldsUpOrIsLeftOut() {
        assertEquals("Arsenal won 2–1 [1].", WebSense.tidyBrief("**Arsenal** won 2–1 [1] [7].", 3))
        assertNull("Nothing to say", WebSense.tidyBrief("NO_ANSWER", 3))
        assertNull("No source named", WebSense.tidyBrief("Arsenal won.", 3))
        assertNull("Only a made-up number", WebSense.tidyBrief("Arsenal won [9].", 3))
    }
}
