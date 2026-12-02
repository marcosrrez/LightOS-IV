package com.lightos.iv.agent

import com.lightos.iv.answers.Answer
import com.lightos.iv.answers.Link
import com.lightos.iv.command.Lookup
import android.content.Context
import android.content.Intent
import com.lightos.iv.data.AppRepository
import com.lightos.iv.data.CalendarRepository
import com.lightos.iv.data.ContactsRepository
import com.lightos.iv.data.DeviceRepository
import com.lightos.iv.data.HomeLayoutConfig
import com.lightos.iv.data.NotesRepository
import com.lightos.iv.design.Surface
import kotlinx.serialization.json.JsonObject

/** Result of executing a tool call. `content` is fed back to the model as the tool message. */
data class ToolResult(val content: String, val isError: Boolean = false) {
    companion object {
        fun ok(content: String) = ToolResult(content)
        fun err(message: String) = ToolResult(message, isError = true)
    }
}

/**
 * The bridge a tool uses to reach Android and the live UI state. Built once by
 * the view-model and passed to every tool execution. Tools should never touch the
 * view-model directly — they go through this host so side effects stay auditable.
 */
class ToolHost(
    val context: Context,
    val notes: NotesRepository,
    val apps: AppRepository,
    val calendar: CalendarRepository,
    val device: DeviceRepository,
    private val onStep: (String) -> Unit,
    private val onConfirm: suspend (Confirmation) -> Boolean,
    private val isPaused: (String) -> Boolean,
    private val onSurface: (Surface) -> Unit,
    private val onHomeLayout: ((HomeLayoutConfig) -> HomeLayoutConfig) -> Unit,
    private val onTimerStart: (Int, String?) -> Unit,
    private val onStatusBarLight: (Boolean) -> Unit,
    private val onStart: (Intent) -> Boolean,
    private val onDone: () -> Unit,
    /** The owner's web results for a query, or null when they aren't set up. */
    private val onWebResults: suspend (String) -> List<Link>? = { null },
    /** The phone's contacts. Null in tests that don't need them. */
    val contacts: ContactsRepository? = null,
    /** An article or forecast, or null when there's no sure one. Throws when offline. */
    private val onLookUp: suspend (Lookup) -> Answer? = { null },
    /** The place the owner chose for the weather, if any. */
    private val weatherPlace: () -> String? = { null },
    /** Sends a reply through the app's own notification; false when it can't. */
    private val onReply: suspend (key: String, text: String) -> Boolean = { _, _ -> false },
) {
    suspend fun webResults(query: String): List<Link>? = onWebResults(query)
    suspend fun lookUp(lookup: Lookup): Answer? = onLookUp(lookup)
    fun weatherPlace(): String? = weatherPlace.invoke()
    suspend fun reply(key: String, text: String): Boolean = onReply(key, text)

    /** False when the owner paused this app and is being asked first. Throws if nothing can open it. */
    fun start(intent: Intent): Boolean = onStart(intent)
    /** A call or text the owner confirmed has gone out. */
    fun done() = onDone()
    fun emitStep(text: String) = onStep(text)
    suspend fun confirm(question: Confirmation): Boolean = onConfirm(question)

    /** The app's name, or null if there isn't one to show. */
    fun nameOf(packageName: String): String? = apps.find(packageName)?.name
    fun paused(packageName: String): Boolean = isPaused(packageName)
    fun setSurface(surface: Surface) = onSurface(surface)
    fun updateHomeLayout(transform: (HomeLayoutConfig) -> HomeLayoutConfig) = onHomeLayout(transform)
    fun startFocusTimer(minutes: Int, label: String?) = onTimerStart(minutes, label)
    fun statusBarLight(isLight: Boolean) = onStatusBarLight(isLight)
}

/** A single capability the agent can call. JSON schema is emitted to the model. */
interface Tool {
    val name: String
    val description: String

    /** When true, the executor asks the user to confirm before [run] is called. */
    val requiresConfirmation: Boolean get() = false

    /** JSON Schema "parameters" object describing the tool's arguments. */
    fun parameters(): JsonObject

    /** What it's doing, as the owner would say it. Never a package or tool name. */
    fun summarize(args: JsonObject, host: ToolHost): String

    /** Exactly what the owner is approving, never shortened. Null if it can't be used. */
    fun confirmation(args: JsonObject): Confirmation? = null

    /** The same, when it needs the phone: a contact's name, or the conversation it answers. */
    suspend fun confirmation(args: JsonObject, host: ToolHost): Confirmation? = confirmation(args)

    /** Why the details can't be used, for the assistant to say or ask about. Null for the usual reason. */
    suspend fun whyNot(args: JsonObject, host: ToolHost): String? = null

    suspend fun run(args: JsonObject, host: ToolHost): ToolResult
}
