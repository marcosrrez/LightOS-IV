package com.lightos.iv.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RitualTest {
    private val today = LocalDate.of(2026, 12, 1)
    private fun ago(days: Long) = today.minusDays(days)
    private fun done(vararg daysAgo: Long, since: Long = 10) =
        Ritual(1, "Read", days = daysAgo.map { ago(it).toString() }, since = ago(since).toString())

    @Test fun oldRitualsCarryOver() {
        val old = Json.decodeFromString(Ritual.serializer(), """{"id":5,"title":"Walk","doneOn":"2026-12-01"}""")
        assertTrue(old.isDone(today))
        assertFalse(old.isDone(ago(1)))
        // Untracked days before the last known one are left out, not shown as missed.
        assertEquals(listOf(today to true), old.week(today))
        assertTrue(Ritual(5, "Walk").week(today).isEmpty())
        assertEquals(listOf(today to true), Ritual(5, "Walk").toggled(today).week(today))
    }

    @Test fun oldDayIsKeptWhenTheNextIsAdded() {
        val next = Ritual(5, "Walk", doneOn = ago(1).toString()).toggled(today)
        assertEquals(listOf(ago(1) to true, today to true), next.week(today))
        assertEquals(null, next.doneOn)
    }

    @Test fun undoTakesBackOnlyToday() {
        val undone = done(1).toggled(today).toggled(today)
        assertFalse(undone.isDone(today))
        assertTrue(undone.isDone(ago(1)))
        assertFalse(Ritual(1, "Walk", doneOn = today.toString()).toggled(today).isDone(today))
    }

    @Test fun theWeekIsSevenDaysAtMost() {
        val week = done(0, 2, 9).week(today)
        assertEquals(7, week.size)
        assertEquals(listOf(ago(2), today), week.filter { it.second }.map { it.first })
        assertEquals(3, done(0, since = 2).week(today).size)
    }

    @Test fun nudgesOnceAfterOneMissedDay() {
        assertTrue(done(2).canPickUp(today))
        assertFalse("done today", done(0, 2).canPickUp(today))
        assertFalse("done yesterday", done(1, 2).canPickUp(today))
        assertFalse("missed more than one", done(3).canPickUp(today))
        assertFalse("never done", done().canPickUp(today))
    }

    @Test fun oldDaysAreLetGo() =
        assertEquals(listOf(ago(13).toString(), today.toString()), done(40, 14, 13).toggled(today).days)

    @Test fun doesntRepeatTheFormsWords() {
        assertEquals("pour my coffee", Ritual.cleanCue(" After I pour my coffee, "))
        assertEquals("iron my shirt", Ritual.cleanCue("iron my shirt"))
        assertEquals("Read one page", Ritual.cleanTitle("I will read one page."))
        assertEquals("a reader", Ritual.cleanBecoming("I'm becoming a reader"))
        assertEquals("Willow walk", Ritual.cleanTitle("willow walk"))
        assertEquals("", Ritual.cleanTitle("  "))
    }
}
