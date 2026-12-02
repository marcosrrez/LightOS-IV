package com.lightos.iv.data

import com.lightos.iv.data.AgentConfig.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentConfigTest {
    private fun missing(url: String, model: String = "m", key: String = "k") = AgentConfig(url, model, key).missing()?.first

    @Test fun saysWhatsMissing() {
        assertNull(missing("https://example.com/v1"))
        assertEquals(Part.Address, missing(""))
        assertEquals(Part.Address, missing("example.com"))
        assertEquals(Part.Address, missing("https://"))
        assertEquals(Part.Address, missing("ftp://example.com"))
        assertEquals("Phones block it", Part.Address, missing("http://example.com"))
        assertEquals(Part.Model, missing("https://example.com", model = " "))
        assertEquals(Part.Key, missing("https://example.com", key = ""))
    }

    @Test fun anUnusedOldDefaultBecomesClaude() {
        val claude = AgentConfig().withoutOldDefault()
        assertEquals(AgentConfig(), AgentConfig("https://api.openai.com/v1", "gpt-4o-mini").withoutOldDefault())
        assertEquals(AgentConfig(off = true), AgentConfig("https://api.openai.com/v1/", "gpt-4o-mini", off = true).withoutOldDefault())
        assertEquals(AgentConfig(), claude)
        val chosen = AgentConfig("https://api.openai.com/v1", "gpt-4o-mini", "sk-made-up")
        assertEquals("A set-up service stays", chosen, chosen.withoutOldDefault())
        val local = AgentConfig("http://localhost:11434/v1", "llama")
        assertEquals(local, local.withoutOldDefault())
    }

    @Test fun onlyThisPhoneNeedsNoKey() {
        listOf("http://localhost:11434/v1", "http://127.0.0.1:8080", "http://10.0.2.2/v1", "HTTP://LOCALHOST").forEach {
            assertNull(it, missing(it, key = ""))
            assertTrue(it, AgentConfig(it, "m").isReady)
        }
        listOf("https://localhost.example.com", "https://127.0.0.1.example.com", "https://example.com/?://localhost").forEach {
            assertEquals(it, Part.Key, missing(it, key = ""))
            assertFalse(it, AgentConfig(it, "m").isReady)
        }
        assertEquals(Part.Address, missing("http://localhost.example.com"))
    }

    @Test fun onlyAnthropicsOwnAddressIsClaude() {
        assertTrue(AgentConfig().isClaude)
        assertTrue(AgentConfig("https://API.anthropic.com/v1").isClaude)
        listOf("http://api.anthropic.com", "https://api.anthropic.com.example.com", "https://example.com/api.anthropic.com",
            "https://api.anthropic.com@example.com", "https://api.openai.com/v1").forEach {
            assertFalse(it, AgentConfig(it).isClaude)
        }
    }

    @Test fun aPlansSignInIsNotAnApiKey() {
        assertEquals(Part.Key, missing(AgentConfig.CLAUDE_URL, key = " sk-ant-oat01-made-up"))
        assertNull(missing(AgentConfig.CLAUDE_URL, key = "sk-ant-api03-made-up"))
    }

    @Test fun offMeansOffEvenOnThisPhone() = assertFalse(AgentConfig("http://localhost", "m", off = true).isReady)
}
