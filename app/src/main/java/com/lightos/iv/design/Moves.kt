package com.lightos.iv.design

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Slides to a new place when the owner moves it, which is when [key] changes. Any other
 * change of place, like a wider minute on the clock, is simply drawn there: home stays still.
 */
fun Modifier.movesWhen(key: Any?): Modifier = composed {
    val reduced = Light.reduceMotion
    val scope = rememberCoroutineScope()
    val slide = remember { Slide(scope, key) }
    onPlaced { slide.place(it.positionInParent(), key, reduced) }
        .graphicsLayer {
            translationX = slide.shift.x
            translationY = slide.shift.y
        }
}

private class Slide(private val scope: CoroutineScope, private var key: Any?) {
    var shift by mutableStateOf(Offset.Zero)
        private set
    private var at: Offset? = null
    private var job: Job? = null

    fun place(to: Offset, newKey: Any?, reduced: Boolean) {
        val from = at
        val moved = newKey != key
        at = to
        key = newKey
        if (from == null || from == to || !moved || reduced) return
        // Set before this frame is drawn, so it starts exactly where it was, even mid-slide.
        job?.cancel()
        shift += from - to
        job = scope.launch {
            animate(Offset.VectorConverter, shift, Offset.Zero, animationSpec = Motion.move()) { v, _ -> shift = v }
        }
    }
}
