package com.lightos.iv.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject

/** Runs what an assistant asks for, whichever service it's from. The owner's yes is asked for here. */
class ToolSteps(private val tools: List<Tool>) {

    suspend fun run(name: String, args: JsonObject, host: ToolHost): ToolResult {
        val tool = tools.firstOrNull { it.name == name } ?: return ToolResult.err("Unknown tool: $name")
        return try {
            if (tool.requiresConfirmation) {
                // Nothing that needs a yes ever runs without one.
                val question = tool.confirmation(args, host)
                    ?: return ToolResult.err(tool.whyNot(args, host) ?: "Those details can't be used. Ask the owner for them.")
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
    fun describe(name: String, args: JsonObject, host: ToolHost): String {
        val tool = tools.firstOrNull { it.name == name } ?: return UNKNOWN_STEP
        return runCatching { tool.summarize(args, host) }.getOrDefault(UNKNOWN_STEP)
    }

    companion object {
        const val MAX_ROUNDS = 6
        const val MAX_RESULT_CHARS = 2000
        private const val UNKNOWN_STEP = "Working on it"
    }
}
