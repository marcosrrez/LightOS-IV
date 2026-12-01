package com.lightos.iv.agent

import com.lightos.iv.agent.tools.MakeDirectCallTool
import com.lightos.iv.agent.tools.SendSmsTool
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WordsTest {
    @Test fun errorsSayWhatToDoAndNothingElse() {
        val all = (listOf(400, 401, 403, 404, 429, 500).map { LlmException(it) } +
            listOf(IOException("secret.example.com"), IllegalStateException("{raw}"))).map { AgentErrors.message(it) }
        all.forEach { text ->
            assertFalse(text, text.any { it.isDigit() } || "HTTP" in text || "secret" in text || "raw" in text)
        }
        assertTrue("API key" in AgentErrors.message(LlmException(401)))
        assertTrue("internet" in AgentErrors.message(IOException()))
        assertEquals("The assistant couldn’t finish. Try again.", AgentErrors.message(LlmException(500)))
    }

    @Test fun onlyTheLookOfANumberChanges() {
        assertEquals("555 0134", PhoneText.readable("5550134"))
        assertEquals("555 013 4000", PhoneText.readable("5550134000"))
        assertEquals("+1 555 013 4000", PhoneText.readable("+15550134000"))
        listOf("555-0134", "*#21#", "911", "+525550134000", "5550134,,12", "+5550134").forEach {
            assertEquals(it, PhoneText.readable(it))
        }
        listOf("5550134", "5550134000", "+15550134000").forEach {
            assertEquals(it, PhoneText.readable(it).replace(" ", ""))
        }
    }

    @Test fun onlyRealNumbersAreEverAskedAbout() {
        listOf("5550134", "+1 (555) 013-4000", "*#21#", "5550134,,12").forEach { assertTrue(it, PhoneText.isNumber(it)) }
        listOf("", "Mom", "+", "555\u202E0134", "\u0665\u0665\u0665", "555\n0134", "5".repeat(41)).forEach {
            assertFalse(it, PhoneText.isNumber(it))
        }
    }

    @Test fun theOwnerSeesExactlyWhatWillHappen() {
        fun call(number: String) = MakeDirectCallTool().confirmation(buildJsonObject { put("number", number) })
        fun text(number: String, body: String) =
            SendSmsTool().confirmation(buildJsonObject { put("number", number); put("body", body) })
        assertEquals("Call 555 0134?", call(" 5550134 ")?.title)
        assertNull(call("Mom"))
        val long = "Running late. ".repeat(40).trim()
        assertEquals("To 555 0134\n\n$long", text("5550134", long)?.body)
        assertEquals(PhoneText.UNCHECKED, text("5550134", "Hi")?.caution)
        assertNull(text("5550134", "  "))
    }
}
