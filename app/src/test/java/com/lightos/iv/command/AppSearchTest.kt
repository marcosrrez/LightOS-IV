package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.HomeSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {
    private val apps = listOf(
        "Amazon", "Maps", "Google Maps", "Messages", "YouTube Music", "YouTube", "WhatsApp", "Café Bustelo", "2FAS Auth",
    ).map { AppEntry(it, "pkg." + it.lowercase().replace(" ", "")) }

    private fun top(q: String) = AppSearch.rank(q, apps).firstOrNull()?.name

    @Test fun prefixBeatsSubstring() = assertEquals("Maps", top("ma"))
    @Test fun exactWins() = assertEquals("Maps", top("maps"))
    @Test fun wordPrefix() = assertEquals("YouTube Music", top("music"))
    @Test fun initials() = assertEquals("Google Maps", top("gm"))
    @Test fun camelHump() = assertEquals("WhatsApp", top("app"))
    @Test fun diacriticsIgnored() = assertEquals("Café Bustelo", top("cafe"))
    @Test fun digits() = assertEquals("2FAS Auth", top("2fa"))
    @Test fun substringLast() = assertEquals("YouTube", top("tube"))
    @Test fun homeNamesFindTheAppHomeOpens() {
        val main = AppEntry("Obsidian", "md.obsidian", "Main")
        val other = AppEntry("Capture", "md.obsidian", "Capture")
        fun names(vararg slots: HomeSlot) = AppSearch.homeNames(slots.toList(), listOf(main, other))
        assertEquals(mapOf(other.key to listOf("Notes")), names(HomeSlot.App("Notes", "md.obsidian", "Capture")))
        assertEquals(mapOf(main.key to listOf("Notes")), names(HomeSlot.App("Notes", "md.obsidian")))
        assertEquals(mapOf(main.key to listOf("Notes")), names(HomeSlot.App("Notes", "md.obsidian", "Renamed")))
        assertTrue(names(HomeSlot.App("Obsidian", "md.obsidian"), HomeSlot.App("Gone", "not.installed")).isEmpty())
    }
    @Test fun aWordOnlyOpensItsOwnProfile() {
        val own = AppEntry("Gmail", "gm", "Main", userSerial = 0)
        val work = AppEntry("Gmail", "gm", "Main", userSerial = 10, profileName = "Work Gmail")
        val both = listOf(own, work)
        both.forEach { assertEquals(it, HomeSlot.App.of(it).findIn(both)) }
        assertEquals(null, HomeSlot.App.of(work).findIn(listOf(own)))
        // Words saved before profiles were kept still open what they did.
        assertEquals(own, HomeSlot.App("Gmail", "gm", "Main").findIn(both))
        // An update that renames its screen doesn't send a word to the other profile.
        assertEquals(work, HomeSlot.App("Gmail", "gm", "Old", 10).findIn(both))
        assertEquals(mapOf(work.key to listOf("Office")), AppSearch.homeNames(listOf(HomeSlot.App("Office", "gm", "Main", 10)), both))
    }
    @Test fun noMatch() = assertTrue(AppSearch.rank("zzz", apps).isEmpty())
    @Test fun emptyQueryKeepsOrder() = assertEquals(apps, AppSearch.rank("  ", apps))
}
