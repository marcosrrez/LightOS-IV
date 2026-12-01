package com.lightos.iv.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsFitTest {
    @Test fun sevenFullRowsWhereThereIsRoom() {
        assertEquals(WordsFit(7, 56.dp), fitWords(650.dp, 48.dp))
        assertEquals(WordsFit(7, 56.dp), fitWords(392.dp, 48.dp))
    }

    @Test fun rowsGiveWayBeforeWordsDo() {
        assertEquals(WordsFit(7, 50.dp), fitWords(350.dp, 48.dp))
        assertEquals(WordsFit(7, 48.dp), fitWords(336.dp, 48.dp))
        assertEquals(WordsFit(6, 55.dp), fitWords(330.dp, 48.dp))
    }

    @Test fun neverTooSmallToTapAndNeverTooManyToFit() = (40..700).forEach { height ->
        listOf(48.dp, 56.dp, 64.dp).forEach { least ->
            val fit = fitWords(height.dp, least)
            assertTrue(fit.row >= least)
            assertTrue("$height $least", fit.perPage == 1 || fit.row.value * fit.perPage <= height + 0.01f)
        }
    }
}
