package com.lightos.iv.answers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerParseTest {
    private fun article(title: String, extra: String = "", redirect: String? = null) =
        """{"query":{${redirect?.let { """"redirects":[{"from":"$it","to":"$title"}],""" }.orEmpty()}
        "pages":[{"title":"$title","extract":"Some text.","fullurl":"https://en.wikipedia.org/wiki/X"$extra}]}}"""

    @Test fun usesTheArticleAskedFor() {
        assertEquals(
            Answer("Ada Lovelace", "Some text.", "Wikipedia", "https://en.wikipedia.org/wiki/X"),
            AnswerParse.article(article("Ada Lovelace"), "ada lovelace"),
        )
        assertEquals("The Beatles", AnswerParse.article(article("The Beatles"), "beatles")?.title)
        assertEquals("New York City", AnswerParse.article(article("New York City", redirect = "Nyc"), "NYC")?.title)
    }

    @Test fun neverPassesOffAnother() {
        assertNull(AnswerParse.article(article("Ada Lovelace Day"), "ada lovelace"))
        assertNull(AnswerParse.article(article("Mercury", extra = ""","pageprops":{"disambiguation":""}"""), "mercury"))
        listOf("", "[]", "{}", """{"batchcomplete":true}""", """{"query":{"pages":[]}}""").forEach {
            assertNull(it, AnswerParse.article(it, "x"))
        }
    }

    @Test fun saysWhatItIs() {
        val raw = article("Spike Lee", ""","description":"american filmmaker (born 1957)"""")
        assertEquals("American filmmaker (born 1957)", AnswerParse.article(raw, "spike lee")?.detail)
        assertNull(AnswerParse.article(article("Ada Lovelace"), "ada lovelace")?.detail)
    }

    @Test fun readsWellInAFewLines() {
        assertEquals(
            "Shelton Jackson “Spike” Lee (born March 20, 1957) is an American filmmaker.",
            AnswerParse.tidy("Shelton Jackson \"Spike\" Lee (born March 20, 1957) is an American filmmaker."),
        )
        assertEquals("Empty brackets go", "Ada Lovelace (born 1815) was a mathematician.", AnswerParse.tidy("Ada Lovelace ( ; born 1815) was a mathematician."))
        assertEquals("Paris is the capital.", AnswerParse.tidy("Paris ( ) is the capital."))
        assertEquals("It’s Bob’s.", AnswerParse.tidy("It's Bob's."))
        val long = "A".repeat(150) + " is first. " + "B".repeat(150) + " is second. " + "C".repeat(150) + " is third."
        assertEquals("Whole sentences, up to about 400 characters", 2, AnswerParse.tidy(long).split(". ").size)
        val one = "D".repeat(500) + " is only one."
        assertEquals("The first always stays", one, AnswerParse.tidy(one))
        assertEquals(
            "Initials and short abbreviations don't end a sentence",
            "Martin Luther King Jr. was born in Atlanta. He led the U.S. civil rights movement.",
            AnswerParse.tidy("Martin Luther King Jr. was born in Atlanta. He led the U.S. civil rights movement."),
        )
        assertEquals(
            "Dr. Who",
            AnswerParse.tidy("Dr. Who is a show. " + "E".repeat(390) + " is long.").substringBefore(" is"),
        )
    }

    @Test fun findsTheMeaningsOfAName() {
        val list = """{"query":{"pages":[{"title":"Spike","fullurl":"https://en.wikipedia.org/wiki/Spike","pageprops":{"disambiguation":""}}]}}"""
        assertEquals("Spike" to "https://en.wikipedia.org/wiki/Spike", AnswerParse.meanings(list, "spike"))
        assertEquals(
            "Mercury" to "https://en.wikipedia.org/wiki/M",
            AnswerParse.meanings("""{"query":{"pages":[{"title":"Mercury (disambiguation)","fullurl":"https://en.wikipedia.org/wiki/M","pageprops":{"disambiguation":""}}]}}""", "Mercury"),
        )
        assertNull("Only what was asked for", AnswerParse.meanings(list, "spike lee"))
        assertNull("An article isn't a list", AnswerParse.meanings(article("Spike"), "spike"))
        assertNull(AnswerParse.meanings("{}", "spike"))

        val found = """{"query":{"pages":[
            {"title":"Spike Jonze","index":3,"description":"american filmmaker"},
            {"title":"Spike (disambiguation)","index":1,"pageprops":{"disambiguation":""}},
            {"title":"Spike Lee","index":2,"description":"American filmmaker (born 1957)"},
            {"title":"Spike Milligan","index":4},
            {"title":"Spike (Buffy)","index":5},
            {"title":"Spike Spiegel","index":6}]}}"""
        assertEquals(
            listOf(
                Match("Spike Lee", "American filmmaker (born 1957)"),
                Match("Spike Jonze", "American filmmaker"),
                Match("Spike Milligan", null),
                Match("Spike (Buffy)", null),
            ),
            AnswerParse.matches(found),
        )
        assertEquals(emptyList<Match>(), AnswerParse.matches("{}"))
    }

    @Test fun readsWebResults() {
        val raw = """{"query":"arsenal","results":[
            {"url":"https://www.arsenal.com/","title":"Arsenal.com","content":"Official site of Arsenal FC …Read more"},
            {"url":"https://www.arsenal.com","title":"Arsenal again","content":"Same page"},
            {"url":"https://en.m.wikipedia.org/wiki/Arsenal_F.C.","title":"Arsenal F.C. - Wikipedia","content":""},
            {"url":"javascript:alert(1)","title":"Bad"},
            {"title":"No address"}]}"""
        assertEquals(
            listOf(
                Link("Arsenal.com", "https://www.arsenal.com/", "arsenal.com", "Official site of Arsenal FC…"),
                Link("Arsenal F.C. - Wikipedia", "https://en.m.wikipedia.org/wiki/Arsenal_F.C.", "en.m.wikipedia.org", null),
            ),
            AnswerParse.web(raw),
        )
        assertEquals(emptyList<Link>(), AnswerParse.web("""{"results":[]}"""))
        assertEquals(emptyList<Link>(), AnswerParse.web("not json"))
    }

    @Test fun keepsOnlyTheServersAddress() {
        listOf("search.example.com", "https://search.example.com/", "https://search.example.com/search", " Search.Example.com ").forEach {
            assertEquals(it, "https://search.example.com", SearchServer.clean(it))
        }
        assertEquals("https://example.com:8443/searx", SearchServer.clean("https://example.com:8443/searx/search"))
        listOf("", "http://search.example.com", "https://me:pw@search.example.com", "https://search.example.com/?q=x", "ftp://x.com").forEach {
            assertNull(it, SearchServer.clean(it))
        }
        assertEquals("https://search.example.com/search?q=did%20arsenal%20win", SearchServer.page("https://search.example.com", "did arsenal win"))
    }

    @Test fun saysWhichPlace() {
        fun portland(state: String) =
            """{"name":"Portland","latitude":1.5,"longitude":2.5,"admin1":"$state","country":"United States","country_code":"US"}"""
        val both = """{"results":[${portland("Oregon")},${portland("Maine")},
            {"name":"Portland","latitude":1,"longitude":2,"admin1":"England","country":"United Kingdom","country_code":"GB"}]}"""
        fun found(asked: String) = AnswerParse.place(both, asked)?.name
        assertEquals("Portland, Oregon, United States", found("Portland"))
        listOf("Portland, Maine", "portland, ME", "Portland, Maine, USA", "Portland, me, United States").forEach {
            assertEquals(it, "Portland, Maine, United States", found(it))
        }
        assertEquals("Portland, England, United Kingdom", found("Portland, UK"))
        assertNull("No guessing", found("Portland, Texas"))
        assertNull(AnswerParse.place("{}", "Portland"))
    }

    @Test fun readsTheWeather() {
        val raw = """{"current_units":{"temperature_2m":"°F"},"current":{"temperature_2m":43.9,"weather_code":1},"daily":{
            "temperature_2m_max":[62.1,56.1],"temperature_2m_min":[24.4,32.7],"precipitation_probability_max":[0,10]}}"""
        assertEquals(
            "44°F now, mostly clear.\nToday: 62° high, 24° low. No rain or snow expected.\n" +
                "Tomorrow: 56° high, 33° low. 10% chance of rain or snow.",
            AnswerParse.weather(raw, "Denver")?.text,
        )
        assertEquals(
            "A missing chance isn't none",
            "Today: 62° high, 24° low.",
            AnswerParse.weather(raw.replace("[0,10]", "[null,10]"), "Denver")?.text?.lines()?.get(1),
        )
        assertEquals("5° now.", AnswerParse.weather("""{"current":{"temperature_2m":5}}""", "X")?.text)
        assertNull(AnswerParse.weather("""{"error":true}""", "X"))
    }
}
