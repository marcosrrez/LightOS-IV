package com.lightos.iv.agent

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.lightos.iv.agent.tools.allTools
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Goes through Anthropic's real SDK to a made-up server. Nothing leaves the machine. */
class ClaudeAgentTest {
    private val server = MockWebServer()
    private val events = mutableListOf<AgentEvent>()
    private val ran = mutableListOf<Pair<String, JsonObject>>()

    @After fun stop() = server.shutdown()

    private fun agent(model: String = "claude-opus-5-5") = ClaudeAgent(
        model, fixedSystemPrompt(), allTools().map { ToolSpec(it.name, it.description, it.parameters()) },
    ) {
        AnthropicOkHttpClient.builder().apiKey("made-up").baseUrl(server.url("/").toString().trimEnd('/'))
            .timeout(Duration.ofSeconds(10)).maxRetries(0).build()
    }

    private fun reply(content: String, stop: String) = server.enqueue(
        MockResponse().setHeader("Content-Type", "application/json").setBody(
            """{"id":"m","type":"message","role":"assistant","model":"claude-opus-5-5","content":$content,
            "stop_reason":"$stop","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}""",
        ),
    )

    private fun fails(code: Int, type: String, message: String = "secret detail") = server.enqueue(
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json")
            .setBody("""{"type":"error","error":{"type":"$type","message":"$message"}}"""),
    )

    private suspend fun ClaudeAgent.say(
        text: String,
        phone: String = "Time: 8:00",
        run: suspend (String, JsonObject) -> ToolResult = { name, args -> ran += name to args; ToolResult.ok("Opened.") },
    ) = ask(text, phone, { name, _ -> "Doing $name" }, run, { events += it })

    private fun sent(): JsonObject =
        Json.parseToJsonElement(server.takeRequest(5, TimeUnit.SECONDS)!!.body.readUtf8()).jsonObject

    private val JsonObject.messages: JsonArray get() = getValue("messages").jsonArray
    private fun JsonObject.role() = getValue("role").jsonPrimitive.content
    private fun JsonObject.blocks() = getValue("content").jsonArray.map { it.jsonObject }
    private fun JsonObject.type() = getValue("type").jsonPrimitive.content

    private val openMaps = """[{"type":"thinking","thinking":"","signature":"SIG+a/b=="},
        {"type":"text","text":"On it."},
        {"type":"tool_use","id":"t1","name":"open_app","input":{"packageName":"test.maps"}}]"""

    @Test fun theConversationIsOnlyEverAddedTo() = runBlocking {
        val claude = agent()
        reply(openMaps, "tool_use")
        reply("""[{"type":"text","text":"Maps is open."}]""", "end_turn")
        reply("""[{"type":"text","text":"It's 9."}]""", "end_turn")
        claude.say("open maps")
        claude.say("what time is it", phone = "Time: 9:00")

        val bodies = listOf(sent(), sent(), sent())
        bodies.zipWithNext { before, after ->
            assertEquals(before["system"], after["system"])
            assertEquals(before["tools"], after["tools"])
            assertEquals(before.messages.toList(), after.messages.take(before.messages.size))
        }
        val thinking = bodies[1].messages[1].jsonObject.blocks().first()
        assertEquals("SIG+a/b==", thinking.getValue("signature").jsonPrimitive.content)
        assertEquals("test.maps", ran.single().second.getValue("packageName").jsonPrimitive.content)
        assertEquals(
            listOf(AgentEvent.Kind.Note, AgentEvent.Kind.Tool, AgentEvent.Kind.Result, AgentEvent.Kind.Answer, AgentEvent.Kind.Answer),
            events.map { it.kind },
        )
        // What changes comes with the question, and never in the fixed instructions.
        assertFalse("8:00" in bodies[0]["system"].toString())
        assertTrue("9:00" in bodies[2].messages.last().toString())
        assertEquals("low", bodies[0].getValue("output_config").jsonObject.getValue("effort").jsonPrimitive.content)
        assertEquals("default", bodies[0].getValue("fallbacks").jsonPrimitive.content)
        assertEquals(allTools().size, bodies[0].getValue("tools").jsonArray.size)
    }

    @Test fun stoppingMidActionSaysItMayHaveHappened() = runBlocking {
        val claude = agent()
        reply(
            """[{"type":"tool_use","id":"t1","name":"send_sms","input":{}},
            {"type":"tool_use","id":"t2","name":"open_app","input":{}}]""",
            "tool_use",
        )
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            claude.say("text them", run = { _, _ -> started.complete(Unit); awaitCancellation() })
        }
        started.await()
        job.cancelAndJoin()

        reply("""[{"type":"text","text":"Okay."}]""", "end_turn")
        claude.say("never mind")
        sent()
        val messages = sent().messages.map { it.jsonObject }
        assertEquals(listOf("user", "assistant", "user"), messages.map { it.role() })
        val last = messages.last().blocks()
        assertEquals(listOf("tool_result", "tool_result", "text", "text"), last.map { it.type() })
        assertTrue(ClaudeAgent.UNCERTAIN in last[0].toString().replace("\\'", "'"))
        assertTrue(ClaudeAgent.NOT_RUN in last[1].toString())
        assertTrue("Nothing else ran", ran.isEmpty())
    }

    @Test fun aDeclinedOrCutOffReplyIsNeverActedOn() = runBlocking {
        listOf("refusal" to ClaudeErrors.DECLINED, "max_tokens" to AgentErrors.TOO_LONG).forEach { (stop, message) ->
            events.clear()
            val claude = agent()
            reply(openMaps, stop)
            claude.say("open maps")
            assertEquals(message, events.single().text)
            assertTrue(ran.isEmpty())
            reply("""[{"type":"text","text":"Hi."}]""", "end_turn")
            claude.say("hello")
            sent()
            assertEquals("Not kept", 1, sent().messages.size)
        }
    }

    @Test fun aFailedQuestionIsntKeptButFinishedActionsAre() = runBlocking {
        val claude = agent()
        reply(openMaps, "tool_use")
        fails(529, "overloaded_error")
        reply("""[{"type":"text","text":"It's open."}]""", "end_turn")
        claude.say("open maps")
        claude.say("did it open?")
        sent(); sent()
        val last = sent().messages.last().jsonObject.blocks()
        assertTrue("Opened." in last.first().toString())
        assertEquals(1, ran.size)
    }

    @Test fun errorsSayWhatToDoAndNothingElse() = runBlocking {
        val claude = agent()
        suspend fun after(code: Int, type: String, message: String = "secret detail"): String {
            events.clear()
            fails(code, type, message)
            claude.say("hello")
            return events.single().text.also { assertFalse(it, "secret" in it || it.any(Char::isDigit)) }
        }
        assertTrue("API key" in after(401, "authentication_error"))
        assertTrue("model" in after(404, "not_found_error"))
        assertTrue("limit" in after(429, "rate_limit_error"))
        assertTrue("busy" in after(529, "overloaded_error"))
        assertEquals(ClaudeErrors.NO_CREDIT, after(402, "billing_error"))
        assertEquals(
            ClaudeErrors.NO_CREDIT,
            after(400, "invalid_request_error", "Your credit balance is too low to access the Anthropic API."),
        )
        server.shutdown()
        events.clear()
        claude.say("hello")
        assertTrue("internet" in events.single().text)
    }

    @Test fun olderModelsAreOnlySentWhatTheyAccept() = runBlocking {
        reply("""[{"type":"text","text":"Hi."}]""", "end_turn")
        agent("claude-haiku-4-5").say("hello")
        val body = sent()
        listOf("output_config", "fallbacks", "thinking", "temperature").forEach { assertNull(it, body[it]) }
    }
}
