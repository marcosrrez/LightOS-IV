package com.lightos.iv.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePagesTest {
    private val flick = 1000f
    private fun pages(count: Int) =
        HomePages(CoroutineScope(Dispatchers.Unconfined)).apply { travel = 1000f; setCount(count) }

    @Test fun flickUpTurnsForward() = assertEquals(1, pageAfterRelease(0.05f, 0, 2, -1500f, flick))
    @Test fun flickDownTurnsBack() = assertEquals(0, pageAfterRelease(0.95f, 1, 2, 1500f, flick))
    @Test fun flickBackAgainReturns() = assertEquals(1, pageAfterRelease(0.9f, 1, 2, -1500f, flick))
    @Test fun oneSwipeTurnsOnePage() = assertEquals(1, pageAfterRelease(1f, 0, 2, -5000f, flick))
    @Test fun slowSmallDragReturns() = assertEquals(0, pageAfterRelease(0.2f, 0, 2, 0f, flick))
    @Test fun slowLongDragTurns() = assertEquals(1, pageAfterRelease(0.4f, 0, 2, 0f, flick))
    @Test fun neverPastTheEnds() {
        assertEquals(2, pageAfterRelease(2f, 2, 2, -1500f, flick))
        assertEquals(0, pageAfterRelease(0f, 0, 2, 1500f, flick))
    }

    @Test fun onePageLeavesEverySwipeToOthers() {
        val p = pages(1)
        assertEquals(0f, p.dragBy(-300f), 0f)
        assertEquals(0f, p.dragBy(300f), 0f)
        assertTrue(p.atStart && p.atEnd)
    }

    @Test fun dragStopsOnePageAway() {
        val p = pages(3)
        assertEquals(-1000f, p.dragBy(-1600f), 0.01f)
        assertEquals(1f, p.position, 0f)
        assertFalse(p.atEnd)
    }

    @Test fun reachingTheLastPageDoesNotHandOverToTheDrawer() {
        val p = pages(2)
        p.dragBy(-1600f)
        assertEquals(1f, p.position, 0f)
        assertFalse(p.atEnd)
    }

    @Test fun losingAPageMovesBackToTheLastOne() {
        val p = pages(2)
        p.dragBy(-1000f)
        p.release(0f)
        assertTrue(p.atEnd)
        p.setCount(1)
        assertEquals(0f, p.position, 0f)
        assertEquals(0, p.anchor)
    }
}
