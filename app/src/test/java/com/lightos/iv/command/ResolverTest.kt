package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.data.ToolId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverTest {
    private val apps = listOf("Maps", "Messages", "Notion", "Spotify").map { AppEntry(it, "pkg.${it.lowercase()}") }
    private fun first(q: String, ready: Boolean = true) = Resolver.resolve(q, apps, ready).first()

    @Test fun empty() = assertTrue(Resolver.resolve("  ", apps, true).isEmpty())

    @Test fun enterGoesOneWayOnceNothingOnThePhoneAnswers() {
        fun network(q: String) = Resolver.resolve(q, apps, true, webResults = true).filter { it.reachesOut }
        assertEquals(
            "A short name is an article, then the web, then the assistant",
            listOf(Suggestion.LookUp(Lookup.About("Will Smith"), "Will Smith"), Suggestion.SearchWeb("Will Smith"), Suggestion.Ask("Will Smith", true)),
            network("Will Smith"),
        )
        assertEquals(listOf(Suggestion.SearchWeb("did arsenal win"), Suggestion.Ask("did arsenal win", true)), network("did arsenal win"))
        assertEquals(listOf(Suggestion.Ask("why is the sky blue", true), Suggestion.SearchWeb("why is the sky blue")), network("why is the sky blue"))
        assertEquals(
            "Without web results, the browser is the web",
            listOf(Suggestion.Ask("did arsenal win", true), Suggestion.Ask("did arsenal win", false)).toSet(),
            Resolver.resolve("did arsenal win", apps, true).filter { it.reachesOut }.toSet(),
        )
        assertEquals(listOf(Suggestion.Ask("arsenal score", false)), Resolver.resolve("arsenal score", apps, false).filter { it.reachesOut })
        assertEquals("A name, not a question", Destinations.Need.Article, Destinations.need("Will Smith"))
        assertEquals("Too short to be a name", Destinations.Need.Web, Destinations.need("c"))
        assertTrue("An app being typed isn't looked up", Resolver.resolve("spot", apps, true).none { it is Suggestion.LookUp })
        assertEquals(listOf(1, 2, 8, 9), Completion.rows((1..9).toList(), 4, keep = 2))
    }

    @Test fun knowsWhatKindOfQuestionItIs() {
        mapOf(
            "text Mom I'm late and start a 20 minute timer" to Destinations.Need.Assistant,
            "open maps then start focus" to Destinations.Need.Assistant,
            "what's on my schedule" to Destinations.Need.Assistant,
            "how do magnets work" to Destinations.Need.Thinking,
            "iphone vs pixel" to Destinations.Need.Thinking,
            "Will Smith" to Destinations.Need.Article,
            "spike lee" to Destinations.Need.Article,
            "did arsenal win" to Destinations.Need.Web,
            "arsenal score" to Destinations.Need.Web,
            "pizza near downtown 5th street" to Destinations.Need.Web,
        ).forEach { (q, need) -> assertEquals(q, need, Destinations.need(q)) }
    }
    @Test fun note() = assertEquals(Suggestion.SaveNote("buy milk"), first("note: buy milk"))
    @Test fun jot() = assertEquals(Suggestion.SaveNote("call the bank"), first("jot call the bank"))
    @Test fun focusDefault() = assertEquals(Suggestion.StartFocus(25), first("focus"))
    @Test fun focusMinutes() = assertEquals(Suggestion.StartFocus(45), first("focus 45m"))
    @Test fun focusSuffix() = assertEquals(Suggestion.StartFocus(15), first("15 min focus"))
    @Test fun math() = assertEquals(Suggestion.Calculate("45 * 12", "540"), first("45 * 12"))
    @Test fun appPrefix() = assertEquals("Spotify", (first("spo") as Suggestion.OpenApp).app.name)
    @Test fun toolBeforeWeakApp() = assertEquals(Suggestion.OpenTool(ToolId.Notes), first("notes"))
    @Test fun phoneSettingsComeFirst() {
        val all = Resolver.resolve("Sett", apps + AppEntry("Settings", "com.android.settings"), true)
        assertEquals(listOf("Settings", "LightOS settings"), all.take(2).map { it.title })
        assertTrue(all[0] is Suggestion.OpenApp)
    }
    @Test fun ownersNameBeatsTheToolAndSaysWhichApp() {
        val obsidian = AppEntry("Obsidian", "md.obsidian")
        val names = mapOf(obsidian.key to listOf("Notes"))
        val found = Resolver.resolve("Notes", apps + obsidian, true, names)
        assertEquals(Suggestion.OpenApp(obsidian, "Notes"), found[0])
        assertEquals("Obsidian", found[0].detail)
        assertEquals(Suggestion.OpenTool(ToolId.Notes), found[1])
        assertEquals(Suggestion.OpenApp(obsidian), Resolver.resolve("obs", apps + obsidian, true, names).first())
    }
    @Test fun askIsAlwaysLast() {
        val all = Resolver.resolve("what's the weather", apps, true)
        assertEquals(Suggestion.Ask("what's the weather", true), all.last())
    }
    @Test fun webSearchWhenAssistantOff() {
        val s = Resolver.resolve("weather", apps, false).last() as Suggestion.Ask
        assertEquals(false, s.assistantReady)
    }

    @Test fun equalMatchesGoToHomeInItsOrder() {
        val all = listOf("Calculator", "Calendar", "Camera", "Chrome", "Files").map { AppEntry(it, "p.${it.lowercase()}", "Main") }
        fun word(name: String) = HomeSlot.App(name, "p.${name.lowercase()}", "Main")
        fun opens(q: String, vararg home: HomeSlot) =
            Resolver.resolve(q, all, true, home = AppSearch.homeOrder(home.toList(), all)).first()
        fun app(name: String) = Suggestion.OpenApp(all.single { it.name == name })
        assertEquals(app("Calculator"), opens("c"))
        assertEquals(app("Camera"), opens("c", word("Camera"), word("Calendar")))
        assertEquals(app("Calendar"), opens("c", word("Calendar"), word("Camera")))
        assertEquals("A better match still wins", app("Chrome"), opens("ch", word("Camera")))
        assertEquals("A tool goes first", Suggestion.OpenTool(ToolId.Focus), opens("f"))
        assertEquals("Unless home has the app", app("Files"), opens("f", word("Files")))
        assertEquals(Suggestion.OpenTool(ToolId.Focus), opens("f", HomeSlot.Tool(ToolId.Focus), word("Files")))
    }

    @Test fun everydayWordsStartAFocus() {
        mapOf(
            "set a timer for 10 minutes" to 10, "10 minute timer" to 10, "Start a 45-minute focus." to 45,
            "timer 10" to 10, "timer" to 25, "focus session" to 25, "focus for 1 hour" to 60,
            "set a timer for an hour" to 60, "set a timer for half an hour" to 30, "please start a 5 min timer" to 5,
            "pon un temporizador de 10 minutos" to 10, "temporizador de media hora" to 30,
        ).forEach { (said, minutes) -> assertEquals(said, Suggestion.StartFocus(minutes), first(said)) }
        listOf("10 second timer", "timer app", "what is a timer", "focus on the family", "timer for 20 hours", "half a minute timer")
            .forEach { said -> assertTrue(said, Resolver.resolve(said, apps, true).none { it is Suggestion.StartFocus }) }
    }

    @Test fun weatherWithoutAPlaceUsesYours() {
        listOf("weather", "what's the weather", "what’s the weather like today?", "forecast tomorrow", "will it rain today", "el clima hoy").forEach {
            assertEquals(it, Suggestion.ChooseWeatherPlace, first(it))
            val found = Resolver.resolve(it, apps, true, weatherPlace = "Portland, Maine").first()
            assertEquals(it, Suggestion.LookUp(Lookup.Weather("Portland, Maine"), it), found)
        }
        val named = Resolver.resolve("weather in Denver", apps, true, weatherPlace = "Portland, Maine").first()
        assertEquals(Suggestion.LookUp(Lookup.Weather("Denver"), "weather in Denver"), named)
        val own = AppEntry("Weather", "pkg.weather")
        assertEquals("Your weather app first", Suggestion.OpenApp(own), Resolver.resolve("weather", apps + own, true).first())
        listOf("weather app", "temperature conversion", "tiempo").forEach {
            assertTrue(it, Suggestion.ChooseWeatherPlace !in Resolver.resolve(it, apps, true))
        }
    }
}
