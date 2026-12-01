package com.lightos.iv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ScheduleTest {
    private val zone = ZoneId.of("America/Chicago")
    private val day = LocalDate.of(2026, 11, 30)

    private fun ms(hour: Int, on: LocalDate = day) = on.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun event(title: String, from: Int = 9, to: Int = 10, place: String? = null) =
        CalEvent(title, ms(from), ms(to), place, allDay = false)
    private fun allDay(title: String, on: LocalDate) = CalEvent(
        title,
        on.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        on.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        null, allDay = true,
    )
    private fun titles(vararg rows: CalEvent, z: ZoneId = zone) = Schedule.of(rows.toList(), day, z).map { it.title }

    @Test fun leavesOutCanceled() = assertEquals(
        listOf("Lunch", "Canceled orders review"),
        titles(
            event("Canceled: Review"), event("Cancelled: Review"), event("cancelado: Cita"),
            event("Standup").copy(canceled = true), event("Lunch"), event("Canceled orders review"),
        ),
    )

    @Test fun mergesCopiesAndKeepsTheOneYouCanJoin() {
        val zoom = event("Review", place = "https://acme.zoom.us/j/1")
        val kept = Schedule.of(listOf(event("Review"), event("review ", place = "Room 4"), zoom), day, zone)
        assertEquals(listOf(zoom), kept)
    }

    @Test fun sameNameAtAnotherTimeStays() =
        assertEquals(2, titles(event("Walk", 8, 9), event("Walk", 17, 18)).size)

    @Test fun allDayEventsStayOnTheirOwnDay() {
        val rows = arrayOf(
            allDay("Yesterday", day.minusDays(1)), allDay("Today", day), allDay("Tomorrow", day.plusDays(1)),
        )
        assertEquals(listOf("Today"), titles(*rows))
        assertEquals(listOf("Today"), titles(*rows, z = ZoneId.of("Asia/Tokyo")))
    }

    @Test fun overnightEventsCount() {
        val overnight = CalEvent("Flight", ms(22, day.minusDays(1)), ms(6), null, false)
        val endedAtMidnight = CalEvent("Party", ms(20, day.minusDays(1)), ms(0), null, false)
        assertEquals(listOf("Flight"), titles(overnight, endedAtMidnight))
    }

    @Test fun overOnAndAhead() {
        val e = event("Review", 9, 10)
        assertFalse(e.isOver(ms(8)) || e.isOn(ms(8)))
        assertTrue(e.isOn(ms(9)))
        assertFalse(e.isOver(ms(9)))
        assertTrue(e.isOver(ms(10)))
        assertFalse(e.isOn(ms(10)))
        assertFalse(allDay("Birthday", day).isOver(ms(23)))
    }

    @Test fun allDayIsNeitherAheadNorDone() {
        val past = event("Review", 9, 10)
        val on = event("Dinner", 20, 22)
        val later = event("Call", 22, 23)
        val birthday = allDay("Birthday", day)
        assertEquals(
            Evening(ahead = listOf(on, later), allDay = listOf(birthday), done = listOf(past)),
            Schedule.evening(listOf(birthday, past, on, later), ms(21)),
        )
    }

    @Test fun mergedCopyOpensAsItself() {
        val plain = event("Review").copy(id = 1)
        val zoom = event("Review", place = "https://acme.zoom.us/j/1").copy(id = 2)
        assertEquals(listOf<Long?>(2), Schedule.of(listOf(plain, zoom), day, zone).map { it.id })
    }

    @Test fun namesMeetingLinks() {
        fun link(s: String) = Schedule.place(s).link
        assertEquals(EventLink("Zoom", "https://us02web.zoom.us/j/1?pwd=a", true), link("https://us02web.zoom.us/j/1?pwd=a"))
        assertEquals(EventLink("Zoom", "https://acme.zoom.us/j/1", true), link("acme.zoom.us/j/1"))
        assertEquals("Google Meet", link("https://meet.google.com/abc")?.name)
        assertEquals(EventLink("example.com", "https://www.example.com/a", false), link("https://www.example.com/a"))
    }

    @Test fun neverNamesALookalike() {
        fun link(s: String) = Schedule.place(s).link
        assertEquals("zoom.us.example.com", link("https://zoom.us.example.com/j/1")?.name)
        assertEquals("example.com", link("https://zoom.us@example.com/j/1")?.name)
        assertEquals("notzoom.us", link("https://notzoom.us/j/1")?.name)
        assertEquals(false, link("https://notzoom.us/j/1")?.isMeeting)
        assertNull(link("notzoom.us/j/1"))
    }

    @Test fun keepsTheRestOfThePlace() {
        val both = Schedule.place("Room 4; https://example.com/map, https://zoom.us/j/1")
        assertEquals("Room 4", both.text)
        assertEquals("https://zoom.us/j/1", both.link?.url)
        assertEquals(EventPlace("12 Main St", null), Schedule.place("12 Main St"))
        assertEquals(EventPlace(null, null), Schedule.place("  "))
        assertNull(Schedule.place("https://zoom.us/j/1").text)
    }
}
