package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.ToolId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionTest {
    private fun app(name: String) = Suggestion.OpenApp(AppEntry(name, "pkg"))

    @Test fun restOfAnApp() = assertEquals("era", Completion.of("cam", app("Camera")))
    @Test fun restOfATool() = assertEquals("day", Completion.of("To", Suggestion.OpenTool(ToolId.Today)))
    @Test fun accentsDontMatter() = assertEquals("sica", Completion.of("mu", app("Música")))
    @Test fun keepsSpaces() = assertEquals("Maps", Completion.of("google ", app("Google Maps")))
    @Test fun wholeNameAddsNothing() = assertEquals("", Completion.of("camera", app("Camera")))
    @Test fun matchInsideAddsNothing() = assertEquals("", Completion.of("maps", app("Google Maps")))
    @Test fun blankAddsNothing() = assertEquals("", Completion.of(" ", app("Camera")))
    @Test fun noMatch() = assertEquals("", Completion.of("cam", null))
    @Test fun askAddsNothing() = assertEquals("", Completion.of("why", Suggestion.Ask("why", true)))
    @Test fun sum() = assertEquals(" = 21", Completion.of("84 / 4", Suggestion.Calculate("84 / 4", "21")))
    @Test fun sumAfterASpace() = assertEquals("= 21", Completion.of("84 / 4 ", Suggestion.Calculate("84 / 4", "21")))

    @Test fun onlyAWholeNameOpens() {
        assertTrue(Completion.opens("cam", app("Camera")))
        assertTrue(Completion.opens("Camera ", app("Camera")))
        assertTrue(Completion.opens("blue", Suggestion.OpenPage(PhonePage.Bluetooth)))
        assertFalse(Completion.opens("maps", app("Google Maps")))
        assertFalse(Completion.opens("spotfy", app("Spotify")))
        assertFalse(Completion.opens("why", Suggestion.Ask("why", true)))
        assertFalse(Completion.opens("", app("Camera")))
    }

    @Test fun rowsKeepTheLast() {
        assertEquals(listOf(1, 2, 3, 4, 7), Completion.rows((1..7).toList(), 5))
        assertEquals(listOf(1, 2), Completion.rows(listOf(1, 2), 5))
        assertEquals(emptyList<Int>(), Completion.rows(emptyList<Int>(), 5))
    }

    @Test fun everyStarterWorks() {
        val best = STARTERS.map { Resolver.resolve(it.fill + it.example, emptyList(), false).first() }
        assertTrue(best[0] is Suggestion.StartFocus)
        assertEquals("16.0934 km", (best[1] as Suggestion.Calculate).result)
    }
}
