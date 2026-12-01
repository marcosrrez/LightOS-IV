package com.lightos.iv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class DailyReportTest {
    private fun at(hour: Int, minute: Int = 0, day: Int = 1) = LocalDateTime.of(2026, 12, day, hour, minute)

    @Test fun opensInsideItsWindows() {
        assertEquals(Edition.Morning, DailyReport.due(at(5), null))
        assertEquals(Edition.Morning, DailyReport.due(at(10, 30), null))
        assertEquals(Edition.Evening, DailyReport.due(at(18), null))
        assertEquals(Edition.Evening, DailyReport.due(at(23), null))
    }

    @Test fun staysAwayOutsideThem() {
        listOf(at(4, 59), at(10, 31), at(14), at(17, 59), at(23, 1)).forEach { assertNull(DailyReport.due(it, null)) }
    }

    @Test fun opensOncePerEdition() {
        val morning = DailyReport.key(at(7), Edition.Morning)
        assertNull(DailyReport.due(at(9), morning))
        assertEquals(Edition.Evening, DailyReport.due(at(19), morning))
        assertEquals(Edition.Morning, DailyReport.due(at(7, day = 2), morning))
    }

    @Test fun summarySaysOnlyWhatIsKnown() {
        assertNull(DailyReport.summary(null, 0, 0))
        assertEquals("Nothing is on your schedule today.", DailyReport.summary(0, 0, 0))
        assertEquals("Your ritual is done.", DailyReport.summary(null, 1, 1))
        assertEquals(
            "Two things are on your schedule today, and all your rituals are done.",
            DailyReport.summary(2, 3, 3),
        )
        assertEquals("Nine things are on your schedule today.", DailyReport.summary(9, 0, 0))
        assertEquals("10 things are on your schedule today.", DailyReport.summary(10, 0, 0))
    }

    @Test fun summaryNeverCountsWhatIsLeft() {
        (0..2).forEach { assertNull(DailyReport.summary(null, it, 3)) }
        assertEquals("One thing is on your schedule today.", DailyReport.summary(1, 2, 3))
    }

    @Test fun eveningSummaryCountsWhatIsLeft() {
        assertEquals("Two things are still ahead today.", DailyReport.summary(9, 0, 0, ahead = 2))
        assertEquals("One thing is still ahead today.", DailyReport.summary(9, 0, 0, ahead = 1))
        assertEquals("Nothing else is on your schedule today.", DailyReport.summary(9, 0, 0, ahead = 0))
        assertEquals("Nothing is on your schedule today.", DailyReport.summary(0, 0, 0, ahead = 0))
        assertNull(DailyReport.summary(null, 0, 0, ahead = null))
    }
}
