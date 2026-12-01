package com.lightos.iv.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A single visible event in the agent's reasoning trace, shown in the agent sheet. */
data class AgentEvent(val kind: Kind, val text: String) {
    /** [Question] is the owner's. [Note] is what the assistant says before it acts. */
    enum class Kind { Question, Note, Tool, Result, Answer, Error, Stopped }
}

/**
 * The ReAct-style tool-calling loop. Each turn:
 *  1. Send the system prompt (always fresh) + conversation + tool definitions to the model.
 *  2. If it returns tool calls, execute them against real Android capabilities, feed the
 *     results back, and loop. Confirmation-gated tools ask the user before running.
 *  3. If it returns a plain message, that is the answer and the loop ends.
 *
 * Bounded by [MAX_ITERATIONS] so a misbehaving model can't loop forever.
 */
class Agent(
    private val client: LlmClient,
    private val tools: List<Tool>,
    private val systemPrompt: suspend () -> String,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun run(
        model: String,
        history: List<ChatMessage>,
        userText: String,
        host: ToolHost,
        onEvent: (AgentEvent) -> Unit,
    ): List<ChatMessage> {
        val toolDefs = tools.map { ToolDef(function = ToolDefFunction(it.name, it.description, it.parameters())) }
        var working = history + ChatMessage(role = "user", content = userText)
        val system = ChatMessage(role = "system", content = systemPrompt())

        repeat(MAX_ITERATIONS) {
            val response = try {
                client.chat(model, listOf(system) + working, toolDefs)
            } catch (e: Exception) {
                // Stopped, not failed.
                currentCoroutineContext().ensureActive()
                onEvent(AgentEvent(AgentEvent.Kind.Error, AgentErrors.message(e)))
                return working
            }
            val message = response.choices.firstOrNull()?.message
            if (message == null || (message.toolCalls.isNullOrEmpty() && message.content.isNullOrBlank())) {
                onEvent(AgentEvent(AgentEvent.Kind.Error, AgentErrors.EMPTY))
                return working
            }

            working = working + message

            val calls = message.toolCalls
            if (calls.isNullOrEmpty()) {
                onEvent(AgentEvent(AgentEvent.Kind.Answer, message.content.orEmpty()))
                return working
            }

            message.content?.takeIf { it.isNotBlank() }?.let { onEvent(AgentEvent(AgentEvent.Kind.Note, it)) }

            for (call in calls) {
                // Once stopped, none of the remaining actions may run.
                currentCoroutineContext().ensureActive()
                onEvent(AgentEvent(AgentEvent.Kind.Tool, describe(call, host)))
                val result = executeToolCall(call, host)
                onEvent(AgentEvent(AgentEvent.Kind.Result, result.content.take(400)))
                working = working + ChatMessage(
                    role = "tool",
                    content = result.content.take(MAX_RESULT_CHARS),
                    toolCallId = call.id,
                    name = call.function.name,
                )
            }
        }

        onEvent(AgentEvent(AgentEvent.Kind.Error, AgentErrors.TOO_LONG))
        return working
    }

    private suspend fun executeToolCall(call: ToolCall, host: ToolHost): ToolResult {
        val tool = tools.firstOrNull { it.name == call.function.name }
            ?: return ToolResult.err("Unknown tool: ${call.function.name}")
        val args: JsonObject = try {
            json.decodeFromString(JsonObject.serializer(), call.function.arguments.ifBlank { "{}" })
        } catch (e: Exception) {
            JsonObject(emptyMap())
        }
        return try {
            if (tool.requiresConfirmation) {
                // Nothing that needs a yes ever runs without one.
                val question = tool.confirmation(args)
                    ?: return ToolResult.err("Those details can't be used. Ask the owner for them.")
                val approved = host.confirm(question)
                currentCoroutineContext().ensureActive()
                if (!approved) ToolResult.ok("User declined to run this action.")
                else tool.run(args, host)
            } else {
                tool.run(args, host)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            ToolResult.err("Permission denied for ${tool.name}: ${e.message}")
        } catch (e: Exception) {
            ToolResult.err("${tool.name} failed: ${e.message ?: e::class.simpleName}")
        }
    }

    /** What's being done, in plain words, such as "Opening Maps". */
    private fun describe(call: ToolCall, host: ToolHost): String {
        val tool = tools.firstOrNull { it.name == call.function.name } ?: return UNKNOWN_STEP
        val args = runCatching { json.decodeFromString(JsonObject.serializer(), call.function.arguments.ifBlank { "{}" }) }
            .getOrElse { JsonObject(emptyMap()) }
        return runCatching { tool.summarize(args, host) }.getOrDefault(UNKNOWN_STEP)
    }

    companion object {
        private const val MAX_ITERATIONS = 6
        private const val UNKNOWN_STEP = "Working on it"
        private const val MAX_RESULT_CHARS = 2000
    }
}
