package com.lightos.iv.agent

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
 * Bounded by [ToolSteps.MAX_ROUNDS] so a misbehaving model can't loop forever.
 */
class Agent(
    private val client: LlmClient,
    private val tools: List<Tool>,
    private val systemPrompt: suspend () -> String,
) {
    private val steps = ToolSteps(tools)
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

        repeat(ToolSteps.MAX_ROUNDS) {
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
                onEvent(AgentEvent(AgentEvent.Kind.Tool, steps.describe(call.function.name, argsOf(call), host)))
                val result = steps.run(call.function.name, argsOf(call), host)
                onEvent(AgentEvent(AgentEvent.Kind.Result, result.content.take(400)))
                working = working + ChatMessage(
                    role = "tool",
                    content = result.content.take(ToolSteps.MAX_RESULT_CHARS),
                    toolCallId = call.id,
                    name = call.function.name,
                )
            }
        }

        onEvent(AgentEvent(AgentEvent.Kind.Error, AgentErrors.TOO_LONG))
        return working
    }

    private fun argsOf(call: ToolCall): JsonObject =
        runCatching { json.decodeFromString(JsonObject.serializer(), call.function.arguments.ifBlank { "{}" }) }
            .getOrElse { JsonObject(emptyMap()) }
}
