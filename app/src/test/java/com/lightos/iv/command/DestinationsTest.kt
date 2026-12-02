package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationsTest {
    private val youtube = AppEntry("YouTube", "pkg.youtube", searchActivity = "Search")
    private val apps = listOf("Maps", "Spotify", "Target", "Wallet").map { AppEntry(it, "pkg.${it.lowercase()}") } + youtube
    private fun all(q: String) = Resolver.resolve(q, apps, false)
    private fun first(q: String) = all(q).first()
    private fun app(q: String) = (first(q) as Suggestion.OpenApp).app.name

    @Test fun opensByAsking() {
        assertEquals("Spotify", app("open spotify"))
        assertEquals("Spotify", app("Take me to Spotify"))
        assertEquals("Maps", app("abre maps"))
    }

    @Test fun forgivesASlip() {
        assertEquals("Spotify", app("spotfy"))
        assertEquals("Spotify", app("sptoify"))
        assertTrue("No app: a short name goes online", first("sxyzify").reachesOut)
        assertTrue(first("map of the world") is Suggestion.Ask)
        assertFalse(AppSearch.isSlip("gaps", "maps"))
    }

    @Test fun takesYouThere() {
        assertEquals(Suggestion.Directions("the airport"), first("take me to the airport"))
        assertEquals(Suggestion.Directions("12 Main St"), first("directions to 12 Main St"))
        assertEquals(Suggestion.Directions("el parque"), first("¿Cómo llegar a el parque?"))
        assertEquals(Suggestion.Nearby("coffee"), first("coffee near me"))
        // An app can share a place's name, so both are there.
        assertEquals("Target", app("take me to Target"))
        assertTrue(Suggestion.Directions("Target") in all("take me to Target"))
    }

    @Test fun linksOnlyWhenTheyAre() {
        assertEquals(Suggestion.OpenLink("https://github.com", "github.com"), first("github.com"))
        assertEquals("example.org", (first("go to www.example.org/a?b=1") as Suggestion.OpenLink).host)
        listOf("notes.md", "3.14", "me@example.com", "https://bank.com@evil.com/x", "example. com").forEach {
            assertNull(it, Destinations.link(it))
        }
    }

    @Test fun numbersAreDialedNotSubtracted() {
        assertEquals(Suggestion.Dial("555-010-0199"), first("555-010-0199"))
        assertEquals(Suggestion.Dial("911"), first("call 911"))
        assertNull(Destinations.phone("call mom"))
        assertEquals("25", (first("100-75") as Suggestion.Calculate).result)
    }

    @Test fun phoneSettings() {
        assertEquals(Suggestion.OpenPage(PhonePage.Wifi), first("wifi"))
        assertEquals(Suggestion.OpenPage(PhonePage.Wifi), first("Wi-Fi settings"))
        assertEquals(Suggestion.OpenPage(PhonePage.Bluetooth), first("open bluetooth"))
        assertTrue(Suggestion.OpenPage(PhonePage.Battery) in all("batt"))
        val own = Resolver.resolve("Battery", apps + AppEntry("Battery", "pkg.b"), false)
        assertTrue(own.first() is Suggestion.OpenApp)
    }

    @Test fun searchesInsideAnApp() {
        val wanted = Suggestion.SearchIn(youtube, "lofi beats")
        listOf("youtube lofi beats", "lofi beats on YouTube", "search youtube for lofi beats").forEach {
            assertEquals(it, wanted, first(it))
        }
        // Spotify doesn't take searches here, so nothing pretends it does.
        assertTrue(all("jazz on spotify").none { it is Suggestion.SearchIn })
        assertEquals("YouTube", app("youtube"))
    }

    @Test fun weatherNeedsAPlace() {
        fun place(q: String) = (Destinations.lookup(Destinations.tidy(q)) as? Lookup.Weather)?.place
        assertEquals("Denver", place("weather in Denver"))
        assertEquals("Denver", place("What’s the weather like in Denver tomorrow?"))
        assertEquals("New York", place("New York weather"))
        assertEquals("Bogotá", place("clima en Bogotá"))
        listOf("weather", "the weather", "today's weather", "what is the weather", "how's the weather").forEach { assertNull(it, place(it)) }
    }

    @Test fun looksUpSubjectsNotNews() {
        fun about(q: String) = Destinations.lookup(Destinations.tidy(q)) as? Lookup.About
        assertEquals(Lookup.About("Ada Lovelace"), about("who was Ada Lovelace?"))
        assertEquals(Lookup.About("black hole"), about("what is a black hole"))
        assertEquals(Lookup.About("Frida Kahlo", spanish = true), about("¿Quién fue Frida Kahlo?"))
        listOf(
            "what is the time", "what's my schedule", "what is the best phone", "who is winning",
            "what is the difference between a crow and a raven", "why is the sky blue",
        ).forEach { assertNull(it, about(it)) }
    }

    @Test fun converts() {
        assertEquals("16.0934 km", Convert.evaluate("10 miles in km"))
        assertEquals("22.2222 °C", Convert.evaluate("72 f to c"))
        assertEquals("-40 °F", Convert.evaluate("-40 C to F"))
        assertEquals("12.7 cm", Convert.evaluate("5 in to cm"))
        assertEquals("12", Convert.evaluate("15% of 80"))
        assertEquals("12", (first("What is 15% of 80?") as Suggestion.Calculate).result)
        listOf("10 miles in kg", "5 cm in cm", "ten miles in km", "5 people in km").forEach { assertNull(it, Convert.evaluate(it)) }
    }

    @Test fun theWebIsAlwaysLast() {
        listOf("wifi", "who was Ada Lovelace", "github.com", "coffee near me", "spotfy").forEach {
            assertTrue(it, all(it).last() is Suggestion.Ask)
        }
    }
}
