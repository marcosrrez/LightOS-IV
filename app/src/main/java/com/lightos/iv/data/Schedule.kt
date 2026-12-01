package com.lightos.iv.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Reading today's calendar. A failed read is never an empty day. */
sealed interface CalendarDay {
    data object NotAllowed : CalendarDay
    data object Unreadable : CalendarDay
    data class Events(val list: List<CalEvent>) : CalendarDay
}

data class CalEvent(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val location: String?,
    val allDay: Boolean,
    val canceled: Boolean = false,
    /** The calendar's own id, for opening the event there. Repeats of one event share it. */
    val id: Long? = null,
) {
    /** All-day events last until the day does. */
    fun isOver(now: Long): Boolean = !allDay && maxOf(startMs, endMs) <= now
    fun isOn(now: Long): Boolean = !allDay && startMs <= now && now < endMs
}

/** A link found in an event's location, with the name people know it by. */
data class EventLink(val name: String, val url: String, val isMeeting: Boolean)

/** What an event's location says, apart from any link in it. */
data class EventPlace(val text: String?, val link: EventLink?)

/** The evening's view: what's left, what lasts all day, and what's done. */
data class Evening(val ahead: List<CalEvent>, val allDay: List<CalEvent>, val done: List<CalEvent>)

/** Turns raw calendar rows into the owner's day. Pure, so it's testable. */
object Schedule {

    /** Today's events only: none canceled, and none twice. Keeps the given order. */
    fun of(rows: List<CalEvent>, day: LocalDate, zone: ZoneId): List<CalEvent> =
        rows.filter { !it.canceled && !CANCELED.containsMatchIn(it.title) && it.isDuring(day, zone) }
            .groupBy { listOf(it.title.trim().lowercase(), it.startMs, it.endMs, it.allDay) }
            // Copies from two calendars can differ in detail: keep the one you can join, then any place.
            .map { (_, copies) ->
                copies.firstOrNull { place(it.location).link?.isMeeting == true }
                    ?: copies.firstOrNull { it.location != null }
                    ?: copies.first()
            }

    /** All-day events are neither ahead nor done: they're simply today. */
    fun evening(events: List<CalEvent>, now: Long): Evening {
        val (allDay, timed) = events.partition { it.allDay }
        val (done, ahead) = timed.partition { it.isOver(now) }
        return Evening(ahead, allDay, done)
    }

    /** Android stores all-day events at midnight UTC, so tomorrow's can fall inside today's hours. */
    private fun CalEvent.isDuring(day: LocalDate, zone: ZoneId): Boolean {
        val z = if (allDay) ZoneOffset.UTC else zone
        val from = day.atStartOfDay(z).toInstant()
        val until = day.plusDays(1).atStartOfDay(z).toInstant()
        val start = Instant.ofEpochMilli(startMs)
        return start < until && (start >= from || Instant.ofEpochMilli(endMs) > from)
    }

    fun place(location: String?): EventPlace {
        if (location.isNullOrBlank()) return EventPlace(null, null)
        val links = URL.findAll(location).mapNotNull { link(it.value) }.toList()
        if (links.isEmpty()) return EventPlace(location.trim(), null)
        val text = URL.replace(location, " ").replace(SPACES, " ").trim { it in " ,;|·-" }
        return EventPlace(text.ifEmpty { null }, links.firstOrNull { it.isMeeting } ?: links.first())
    }

    private fun link(found: String): EventLink? {
        val raw = found.trimEnd('.', ',', ';', ')', ']')
        val url = if (raw.contains("://")) raw else "https://$raw"
        // The host the browser would really open: "zoom.us@example.com" goes to example.com.
        val host = url.substringAfter("://").takeWhile { it !in "/?#" }
            .substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isEmpty()) return null
        val meeting = MEETINGS.firstOrNull { (domain, _) -> host == domain || host.endsWith(".$domain") }
        return EventLink(meeting?.second ?: host.removePrefix("www."), url, meeting != null)
    }

    private val MEETINGS = listOf(
        "zoom.us" to "Zoom",
        "zoomgov.com" to "Zoom",
        "meet.google.com" to "Google Meet",
        "teams.microsoft.com" to "Microsoft Teams",
        "teams.live.com" to "Microsoft Teams",
        "webex.com" to "Webex",
    )

    /** Outlook and others mark a canceled event only in its title. */
    private val CANCELED = Regex("^\\s*(?:cancell?ed|cancelad[oa])\\s*:", RegexOption.IGNORE_CASE)
    private val URL = Regex(
        "https?://[^\\s<>\"\\\\]+|" +
            "(?<![\\w@./-])(?:[\\w-]+\\.)?(?:zoom\\.us|meet\\.google\\.com|teams\\.microsoft\\.com)/[^\\s<>\"\\\\]+",
        RegexOption.IGNORE_CASE,
    )
    private val SPACES = Regex("\\s+")
}
