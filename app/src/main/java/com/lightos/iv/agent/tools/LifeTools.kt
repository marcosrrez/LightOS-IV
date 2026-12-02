package com.lightos.iv.agent.tools

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.lightos.iv.agent.Confirmation
import com.lightos.iv.agent.PhoneText
import com.lightos.iv.agent.Tool
import com.lightos.iv.agent.ToolHost
import com.lightos.iv.agent.ToolResult
import com.lightos.iv.data.CalendarDay
import com.lightos.iv.agent.int
import com.lightos.iv.agent.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.add
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class SetTimerTool : Tool {
    override val name = "set_timer"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Setting Focus for ${args.int("minutes") ?: 25} minutes"
    override val description = "Start a focus timer that counts down on screen and chimes when done."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("minutes", buildJsonObject { put("type", "integer"); put("description", "duration in minutes") })
            put("label", buildJsonObject { put("type", "string"); put("description", "optional label shown on screen") })
        }
        putJsonArray("required") { add("minutes") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val mins = (args.int("minutes") ?: 25).coerceIn(1, 600)
        val label = args.str("label")
        host.startFocusTimer(mins, label)
        return ToolResult.ok("Started a ${mins}m focus timer${label?.let { " ($it)" } ?: ""}.")
    }
}

class TakeNoteTool : Tool {
    override val name = "take_note"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Saving a note"
    override val description = "Save a note to Notes, on this phone."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("title", buildJsonObject { put("type", "string"); put("description", "short title") })
            put("body", buildJsonObject { put("type", "string"); put("description", "the note content") })
        }
        putJsonArray("required") { add("body") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val body = args.str("body")?.trim().orEmpty()
        if (body.isBlank()) return ToolResult.err("body is required")
        val title = args.str("title")?.trim()?.ifBlank { null } ?: body.take(40)
        host.notes.add(title, body) ?: return ToolResult.err("Notes can't be saved right now. Nothing was saved.")
        return ToolResult.ok("Saved note \"$title\".")
    }
}

class ListRecentNotesTool : Tool {
    override val name = "list_recent_notes"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Reading your recent notes"
    override val description = "Return the owner's most recent notes."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("limit", buildJsonObject { put("type", "integer") }) }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val limit = (args.int("limit") ?: 5).coerceIn(1, 20)
        val notes = host.notes.notes.value.take(limit)
        if (notes.isEmpty()) return ToolResult.ok("No notes yet.")
        val fmt = SimpleDateFormat("MMM d", Locale.getDefault())
        val rendered = notes.joinToString("\n") { "- ${it.title} (${fmt.format(Date(it.createdAt))}): ${it.body.take(160)}" }
        return ToolResult.ok("${notes.size} notes:\n$rendered")
    }
}

class GetScheduleTodayTool : Tool {
    override val name = "get_schedule_today"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Reading today’s schedule"
    override val description = "Return today's calendar events from the system calendar."

    override fun parameters(): JsonObject = buildJsonObject { put("type", "object"); putJsonObject("properties") {  } }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val events = when (val day = host.calendar.today()) {
            CalendarDay.NotAllowed ->
                return ToolResult.err("Calendar permission not granted. The owner can grant it in LightOS settings.")
            CalendarDay.Unreadable ->
                return ToolResult.err("The calendar couldn't be read, so today's schedule is unknown. Don't say it's empty.")
            is CalendarDay.Events -> day.list
        }
        if (events.isEmpty()) return ToolResult.ok("Nothing scheduled today.")
        val fmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = TimeZone.getDefault() }
        val rendered = events.joinToString("\n") { e ->
            val time = if (e.allDay) "all-day" else fmt.format(Date(e.startMs))
            "- $time · ${e.title}${e.location?.let { " @ $it" } ?: ""}"
        }
        return ToolResult.ok("Today (${events.size} events):\n$rendered")
    }
}

class OpenDialerTool : Tool {
    override val name = "open_dialer"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Opening your phone app"
    override val description = "Open the dialer pre-filled with a number. Does not place the call."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("number", buildJsonObject { put("type", "string"); put("description", "phone number to dial") }) }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val number = args.str("number")?.trim().orEmpty()
        val uri = Uri.parse("tel:${Uri.encode(if (number.isBlank()) "" else number)}")
        return try {
            if (!host.start(Intent(Intent.ACTION_DIAL, uri))) ASKED_FIRST
            else ToolResult.ok(if (number.isBlank()) "Opened the dialer." else "Opened the dialer for $number.")
        } catch (e: Exception) { ToolResult.err("No dialer: ${e.message}") }
    }
}

class MakeDirectCallTool : Tool {
    override val name = "make_direct_call"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Asking before calling"
    override val description = "Place a phone call directly (CALL_PHONE). Needs the call permission and owner confirmation."
    override val requiresConfirmation = true

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("number", buildJsonObject { put("type", "string"); put("description", "phone number to call") }) }
        putJsonArray("required") { add("number") }
    }

    // The same trimmed number that gets called.
    override fun confirmation(args: JsonObject): Confirmation? {
        val number = args.str("number")?.trim().orEmpty()
        if (!PhoneText.isNumber(number)) return null
        return Confirmation("Call ${PhoneText.readable(number)}?", PhoneText.UNCHECKED, "Call")
    }

    // With the contact's name when it's theirs: then there's nothing left to check.
    override suspend fun confirmation(args: JsonObject, host: ToolHost): Confirmation? {
        val plain = confirmation(args) ?: return null
        val number = args.str("number")?.trim().orEmpty()
        val name = contactName(host, number) ?: return plain
        return Confirmation("Call $name?", PhoneText.readable(number), "Call")
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val number = args.str("number")?.trim().orEmpty()
        if (number.isBlank()) return ToolResult.err("number is required")
        val granted = ContextCompat.checkSelfPermission(host.context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return ToolResult.err("Call permission not granted. The owner can grant it in LightOS settings.")
        return try {
            host.context.startActivity(
                Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(number)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            host.done()
            ToolResult.ok("Calling $number.")
        } catch (e: Exception) { ToolResult.err("Could not place call: ${e.message}") }
    }
}

class SendSmsTool : Tool {
    override val name = "send_sms"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Asking before sending a text"
    override val description = "Send an SMS to a number. Needs the SMS permission and owner confirmation."
    override val requiresConfirmation = true

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("number", buildJsonObject { put("type", "string"); put("description", "recipient phone number") })
            put("body", buildJsonObject { put("type", "string"); put("description", "message text") })
        }
        putJsonArray("required") { add("number"); add("body") }
    }

    // The same trimmed values that get sent.
    override fun confirmation(args: JsonObject): Confirmation? {
        val number = args.str("number")?.trim().orEmpty()
        val body = args.str("body")?.trim().orEmpty()
        if (!PhoneText.isNumber(number) || body.isEmpty()) return null
        return Confirmation("Send this text?", "To ${PhoneText.readable(number)}\n\n$body", "Send", PhoneText.UNCHECKED)
    }

    override suspend fun confirmation(args: JsonObject, host: ToolHost): Confirmation? {
        val plain = confirmation(args) ?: return null
        val number = args.str("number")?.trim().orEmpty()
        val body = args.str("body")?.trim().orEmpty()
        val name = contactName(host, number) ?: return plain
        return Confirmation("Send this text to $name?", "To $name · ${PhoneText.readable(number)}\n\n$body", "Send")
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val number = args.str("number")?.trim().orEmpty()
        val body = args.str("body")?.trim().orEmpty()
        if (number.isBlank() || body.isBlank()) return ToolResult.err("number and body are required")
        val granted = ContextCompat.checkSelfPermission(host.context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return ToolResult.err("SMS permission not granted. The owner can grant it in LightOS settings.")
        return try {
            // A long text goes out in parts; as a single one it would fail without saying so.
            val sms = SmsManager.getDefault()
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(body), null, null)
            host.done()
            ToolResult.ok("Handed the text to $number to the phone for sending. Delivery isn't confirmed.")
        } catch (e: Exception) { ToolResult.err("Could not send SMS: ${e.message}") }
    }
}

/** The contact's own name for [number], when LightOS may read contacts and it's one of theirs. */
internal suspend fun contactName(host: ToolHost, number: String): String? =
    withContext(Dispatchers.IO) { runCatching { host.contacts?.nameFor(number) }.getOrNull() }
        ?.let(::plainName)

/** A name without the invisible marks that can reorder what's shown around it. */
internal fun plainName(name: String): String? =
    name.filterNot { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }
        .trim().takeIf { it.isNotEmpty() }
