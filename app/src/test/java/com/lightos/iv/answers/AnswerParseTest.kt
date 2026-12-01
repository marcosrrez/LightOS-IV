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

    @Test fun saysWhichPlace() {
        val place = AnswerParse.place(
            """{"results":[{"name":"Portland","latitude":45.5,"longitude":-122.7,"admin1":"Oregon","country":"United States"}]}""",
        )
        assertEquals("Portland, Oregon, United States", place?.name)
        assertNull(AnswerParse.place("{}"))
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
