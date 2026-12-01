package com.lightos.iv.agent

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.ErrorType
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaFallbacksParam
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Duration

/** A tool as Claude is told about it. */
data class ToolSpec(val name: String, val description: String, val parameters: JsonObject)

/**
 * One conversation with Claude, through Anthropic's own SDK and the owner's own API key.
 *
 * Claude's thinking is only valid in the exact conversation that produced it, so this one is
 * only ever added to: [system] and [tools] never change, replies go back as they came, and
 * nothing is trimmed. What changes, like the time, arrives with each question. A turn is
 * kept only once its reply has come back whole.
 *
 * One question at a time. Finish or cancel one, and wait for it, before asking another.
 */
class ClaudeAgent(
    private val model: String,
    private val system: String,
    private val tools: List<ToolSpec>,
    connect: () -> AnthropicClient,
) {
    // Made on the first question: it's large, and home must never wait for it.
    private val client by lazy(connect)
    private val messages = mutableListOf<BetaMessageParam>()

    /** Results Claude is still waiting for. They have to come first in whatever is sent next. */
    private var owed: List<BetaContentBlockParam> = emptyList()

    suspend fun ask(
        question: String,
        phone: String,
        describe: (String, JsonObject) -> String,
        runTool: suspend (String, JsonObject) -> ToolResult,
        onEvent: (AgentEvent) -> Unit,
    ) {
        fun fail(text: String) = onEvent(AgentEvent(AgentEvent.Kind.Error, text))
        var next = owed + BetaContentBlockParam.ofText("The phone right now:\n$phone") +
            BetaContentBlockParam.ofText(question)

        repeat(ToolSteps.MAX_ROUNDS) {
            val turn = BetaMessageParam.ofUserOfContentBlockParams(next)
            val reply = try {
                // Interrupted when the owner taps Stop, so it's really over.
                runInterruptible(Dispatchers.IO) { client.beta().messages().create(request(messages + turn)) }
            } catch (e: Exception) {
                // Stopped, not failed.
                currentCoroutineContext().ensureActive()
                return fail(ClaudeErrors.message(e))
            } catch (_: LinkageError) {
                // A missing part of the SDK must never take home down with it.
                return fail(ClaudeErrors.UNAVAILABLE)
            }
            currentCoroutineContext().ensureActive()

            val stop = reply.stopReason().orElse(null)
            val calls = reply.content().mapNotNull { it.toolUse().orElse(null) }
            val text = reply.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()
            // A reply that was cut off or declined can hold half an action. None of it is run or kept.
            when {
                stop == BetaStopReason.REFUSAL -> return fail(ClaudeErrors.DECLINED)
                stop == BetaStopReason.MODEL_CONTEXT_WINDOW_EXCEEDED -> return fail(ClaudeErrors.FULL)
                stop == BetaStopReason.MAX_TOKENS -> return fail(AgentErrors.TOO_LONG)
                calls.isNotEmpty() && stop != BetaStopReason.TOOL_USE -> return fail(AgentErrors.TOO_LONG)
                calls.isEmpty() && text.isEmpty() -> return fail(AgentErrors.EMPTY)
            }
            messages += turn
            messages += reply.toParam()
            owed = emptyList()
            if (calls.isEmpty()) return onEvent(AgentEvent(AgentEvent.Kind.Answer, text))
            if (text.isNotEmpty()) onEvent(AgentEvent(AgentEvent.Kind.Note, text))

            // Every action gets a result, even if the owner stops part way.
            owed = calls.map { result(it.id(), ToolResult.err(NOT_RUN)) }
            calls.forEachIndexed { i, call ->
                // Once stopped, none of the remaining actions may run.
                currentCoroutineContext().ensureActive()
                val args = call._input().toJson() as? JsonObject ?: JsonObject(emptyMap())
                onEvent(AgentEvent(AgentEvent.Kind.Tool, describe(call.name(), args)))
                owe(i, result(call.id(), ToolResult.err(UNCERTAIN)))
                val done = runTool(call.name(), args)
                owe(i, result(call.id(), done))
                onEvent(AgentEvent(AgentEvent.Kind.Result, done.content.take(400)))
            }
            next = owed
        }
        fail(AgentErrors.TOO_LONG)
    }

    private fun owe(at: Int, block: BetaContentBlockParam) {
        owed = owed.mapIndexed { i, old -> if (i == at) block else old }
    }

    private fun result(id: String, done: ToolResult) = BetaContentBlockParam.ofToolResult(
        BetaToolResultBlockParam.builder()
            .toolUseId(id)
            .content(done.content.take(ToolSteps.MAX_RESULT_CHARS).ifBlank { "Done." })
            .isError(done.isError)
            .build(),
    )

    private fun request(conversation: List<BetaMessageParam>): MessageCreateParams {
        val request = MessageCreateParams.builder()
            .model(model)
            // Thinking counts toward this too.
            .maxTokens(16_000L)
            .system(system)
            .messages(conversation)
            // What was already sent costs much less to send again.
            .cacheControl(BetaCacheControlEphemeral.builder().build())
        tools.forEach { request.addTool(it.toClaude()) }
        // Short, everyday requests: answering soon matters most.
        if (CURRENT.containsMatchIn(model)) {
            request.outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
        }
        // If a safety check declines by mistake, Anthropic can try another of its own models.
        if (model in WITH_FALLBACKS) {
            request.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacks(BetaFallbacksParam.ofDefault())
        }
        return request.build()
    }

    companion object {
        const val NOT_RUN = "Not run. The owner stopped first."
        const val UNCERTAIN = "The owner stopped this part way, so it may or may not have happened. " +
            "Don't do it again unless they ask."

        private val CURRENT = Regex("^claude-(?:fable|opus|sonnet|haiku)-5")
        private val WITH_FALLBACKS = setOf(
            "claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5",
        )

        /** Always Anthropic's own address, so a Claude key can't be sent anywhere else. */
        fun connect(apiKey: String): AnthropicClient = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .baseUrl("https://api.anthropic.com")
            .timeout(Duration.ofSeconds(90))
            .maxRetries(1)
            .build()
    }
}

/** What went wrong with Claude, and what to do. Never what the service itself wrote. */
object ClaudeErrors {
    const val DECLINED = "Claude can’t help with that. Try asking another way."
    const val FULL = "This conversation is too long. Start over to keep going."
    const val UNAVAILABLE = "Claude couldn’t start on this phone. Restart LightOS and try again."
    const val NO_CREDIT = "Your Claude API credits have run out. Add more in Claude Console, " +
        "or wait for your plan’s next monthly credits."

    fun message(e: Exception): String = when {
        e is AnthropicIoException -> "Couldn’t connect to Claude. Check your internet and try again."
        e !is AnthropicServiceException -> "Claude couldn’t finish. Try again."
        e.statusCode() == 402 || e.errorType().orElse(null) == ErrorType.BILLING_ERROR -> NO_CREDIT
        // Anthropic documents this wording. It's only looked for, never shown.
        e.statusCode() == 400 && "credit balance is too low" in e.body().toString() -> NO_CREDIT
        e.statusCode() == 401 -> "Claude didn’t accept your API key. Check it in LightOS settings."
        e.statusCode() == 403 -> "Your API key can’t use that model. Check both in Claude Console."
        e.statusCode() == 404 -> "Claude couldn’t find that model. Check its name in LightOS settings."
        e.statusCode() == 429 -> "You’ve reached a limit on your Claude account. Wait a little, then try again."
        e.statusCode() >= 500 -> "Claude is busy right now. Try again in a moment."
        else -> "Claude couldn’t finish. Try again, or start over."
    }
}

private fun ToolSpec.toClaude(): BetaTool {
    val properties = BetaTool.InputSchema.Properties.builder()
    (parameters["properties"] as? JsonObject).orEmpty().forEach { (name, schema) ->
        properties.putAdditionalProperty(name, JsonValue.from(schema.plain()))
    }
    val required = (parameters["required"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
    return BetaTool.builder()
        .name(name)
        .description(description)
        .inputSchema(BetaTool.InputSchema.builder().properties(properties.build()).required(required).build())
        .build()
}

internal fun JsonElement.plain(): Any? = when (this) {
    is JsonNull -> null
    is JsonObject -> mapValues { it.value.plain() }
    is JsonArray -> map { it.plain() }
    is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: doubleOrNull ?: content
}

internal fun JsonValue.toJson(): JsonElement {
    asObject().orElse(null)?.let { o -> return JsonObject(o.mapValues { it.value.toJson() }) }
    asArray().orElse(null)?.let { a -> return JsonArray(a.map { it.toJson() }) }
    asString().orElse(null)?.let { return JsonPrimitive(it) }
    asBoolean().orElse(null)?.let { return JsonPrimitive(it) }
    asNumber().orElse(null)?.let { return JsonPrimitive(it) }
    return JsonNull
}
