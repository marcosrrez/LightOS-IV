package com.lightos.iv.design

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerStateTest {
    private val flick = 1000f
    private fun layer() = LayerState(CoroutineScope(Dispatchers.Unconfined)).apply { travel = 1000f }

    @Test fun flickUpOpensFromAlmostNothing() = assertTrue(settlesOpen(0.05f, -1500f, flick, wasOpen = false))
    @Test fun flickDownClosesWhenNearlyOpen() = assertFalse(settlesOpen(0.95f, 1500f, flick, wasOpen = true))
    @Test fun slowSmallPullReturnsOpen() = assertTrue(settlesOpen(0.8f, 100f, flick, wasOpen = true))
    @Test fun slowLongPullCloses() = assertFalse(settlesOpen(0.6f, 100f, flick, wasOpen = true))
    @Test fun slowSmallLiftReturnsClosed() = assertFalse(settlesOpen(0.2f, 0f, flick, wasOpen = false))

    @Test fun dragIsOneToOne() {
        val layer = layer()
        assertEquals(-250f, layer.dragBy(-250f), 0.01f)
        assertEquals(0.25f, layer.progress, 0.0001f)
    }

    @Test fun dragPassesOnWhatItDoesNotUse() {
        val layer = layer()
        layer.dragBy(-900f)
        assertEquals(-100f, layer.dragBy(-250f), 0.01f)
        assertEquals(1f, layer.progress, 0f)
    }

    @Test fun heldLayerNeverDisappearsUnderTheFinger() {
        val layer = layer()
        layer.dragBy(-500f, LayerState.HELD)
        layer.dragBy(5000f, LayerState.HELD)
        assertTrue(layer.progress > 0f)
    }

    @Test fun resetPutsItAway() {
        val layer = layer()
        layer.dragBy(-500f)
        layer.reset()
        assertEquals(0f, layer.progress, 0f)
        assertEquals(0f, layer.goal, 0f)
    }
}
