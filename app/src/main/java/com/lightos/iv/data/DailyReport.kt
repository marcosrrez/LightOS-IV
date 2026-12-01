package com.lightos.iv.data

import java.time.LocalDateTime

enum class Edition(val label: String) {
    Morning("Morning edition"),
    Evening("Evening reflection"),
}

/** The daily report's rules. Pure, and always in the owner's local time. */
object DailyReport {
    /** The edition Today reads as at this hour, or null in the afternoon. */
    fun editionAt(hour: Int): Edition? = when (hour) {
        in 5..11 -> Edition.Morning
        in 17..23 -> Edition.Evening
        else -> null
    }

    /** The edition to open by itself now: 5:00 to 10:30, and 18:00 to 23:00, once each a day. */
    fun due(now: LocalDateTime, lastShown: String?): Edition? {
        val minute = now.hour * 60 + now.minute
        val edition = when (minute) {
            in 5 * 60..10 * 60 + 30 -> Edition.Morning
            in 18 * 60..23 * 60 -> Edition.Evening
            else -> return null
        }
        return edition.takeIf { key(now, it) != lastShown }
    }

    fun key(now: LocalDateTime, edition: Edition): String = "${now.toLocalDate()}/${edition.name}"

    /**
     * One true sentence. [events] is null when the calendar can't be read; then it isn't
     * mentioned. In the evening, [ahead] counts what's left and is all that's mentioned.
     * Rituals are only mentioned once they're all done: what's left is never counted.
     */
    fun summary(events: Int?, done: Int, total: Int, ahead: Int? = null): String? {
        val schedule = when {
            events == null -> null
            events == 0 -> "nothing is on your schedule today"
            ahead == 0 -> "nothing else is on your schedule today"
            ahead == 1 -> "one thing is still ahead today"
            ahead != null -> "${count(ahead)} things are still ahead today"
            events == 1 -> "one thing is on your schedule today"
            else -> "${count(events)} things are on your schedule today"
        }
        val rituals = when {
            total == 0 || done < total -> null
            total == 1 -> "your ritual is done"
            else -> "all your rituals are done"
        }
        return listOfNotNull(schedule, rituals)
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", and ", postfix = ".")
            ?.replaceFirstChar { it.uppercase() }
    }

    private fun count(n: Int) = NUMBERS.getOrNull(n) ?: "$n"
    private val NUMBERS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
}
