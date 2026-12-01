package com.lightos.iv.data

import kotlinx.serialization.Serializable
import java.time.LocalDate

const val MAX_RITUALS = 7

/**
 * Something small the owner means to do every day, tied to something they already do.
 * Days are local dates (2026-11-30), so today's check clears itself overnight.
 */
@Serializable
data class Ritual(
    val id: Long,
    val title: String,
    /** Up to 10.10, only the last day it was done. Read, then folded into [days]. */
    val doneOn: String? = null,
    /** What it follows: "pour my coffee". */
    val cue: String = "",
    /** Who it's helping the owner become: "a reader". */
    val becoming: String = "",
    val days: List<String> = emptyList(),
    /** The first day LightOS knows about. Earlier days are unknown, which isn't the same as missed. */
    val since: String? = null,
) {
    private val known: Set<String> get() = (days + listOfNotNull(doneOn)).toSet()

    fun isDone(day: LocalDate): Boolean = day.toString() in known

    fun toggled(today: LocalDate): Ritual {
        val day = today.toString()
        val next = if (day in known) known - day else known + day
        val oldest = today.minusDays(KEEP_DAYS - 1).toString()
        return copy(
            doneOn = null,
            days = next.filter { it >= oldest }.sorted(),
            since = since ?: (known + day).min(),
        )
    }

    /** Up to the last seven days, oldest first, with whether each was done. Never a guess. */
    fun week(today: LocalDate): List<Pair<LocalDate, Boolean>> {
        val from = since ?: doneOn ?: return emptyList()
        return (6L downTo 0L).map { today.minusDays(it) }
            .filter { it.toString() >= from }
            .map { it to isDone(it) }
    }

    /** One day was missed, after doing it the day before that. Said for that one day only. */
    fun canPickUp(today: LocalDate): Boolean =
        !isDone(today) && !isDone(today.minusDays(1)) && isDone(today.minusDays(2))

    companion object {
        /** Enough for the week and the day before it. Nothing needs a longer record. */
        private const val KEEP_DAYS = 14L
        private const val MAX_LENGTH = 80

        private val AFTER = Regex("^(?:after\\s+)?(?:i\\s+)?", RegexOption.IGNORE_CASE)
        private val WILL = Regex("^(?:i\\s+will\\s+|i'll\\s+|i’ll\\s+)", RegexOption.IGNORE_CASE)
        private val BECOMING = Regex("^(?:(?:i'm|i’m|i am)\\s+)?(?:becoming\\s+)?", RegexOption.IGNORE_CASE)

        // The form already says these words, so typing them again shouldn't repeat them.
        fun cleanTitle(s: String) = clean(s, WILL).replaceFirstChar { it.uppercase() }
        fun cleanCue(s: String) = clean(s, AFTER)
        fun cleanBecoming(s: String) = clean(s, BECOMING)

        private fun clean(s: String, said: Regex) =
            s.trim().replaceFirst(said, "").trim().trimEnd('.', ',').take(MAX_LENGTH)
    }
}
