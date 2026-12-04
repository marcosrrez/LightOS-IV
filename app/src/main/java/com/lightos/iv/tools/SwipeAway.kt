package com.lightos.iv.tools

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lightos.iv.design.Light
import com.lightos.iv.design.Motion
import com.lightos.iv.design.rememberHaptics
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Follows the finger sideways and fades as it goes. Past 40% of the width, or flicked, it
 * leaves, the space it took closes so what's below slides up, and [onGone] runs. Otherwise
 * it springs back. To a screen reader, an action named [label].
 *
 * Its place in a list must be keyed by what it shows, or another row would inherit its state.
 */
@Composable
internal fun SwipeAway(
    enabled: Boolean = true,
    label: String = "Clear from Today",
    onGone: () -> Unit,
    content: @Composable () -> Unit,
) {
    val reduced = Light.reduceMotion
    val haptics = rememberHaptics()
    val flick = with(LocalDensity.current) { Motion.FLICK_DP_PER_S.dp.toPx() }
    var dx by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    // Of its own height, while it closes.
    var kept by remember { mutableFloatStateOf(1f) }
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, (placeable.height * kept.coerceIn(0f, 1f)).roundToInt()) { placeable.place(0, 0) }
            }
            .clipToBounds()
            .onSizeChanged { if (kept == 1f) width = it.width.toFloat().coerceAtLeast(1f) }
            .semantics {
                if (enabled) customActions = listOf(CustomAccessibilityAction(label) { onGone(); true })
            }
            .draggable(
                state = rememberDraggableState { dx += it },
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStopped = { v ->
                    val far = abs(dx) > width * 0.4f
                    val flicked = abs(v) > flick && (dx == 0f || sign(v) == sign(dx))
                    if (far || flicked) {
                        haptics.commit()
                        val way = if (dx != 0f) sign(dx) else sign(v)
                        animate(dx, way * width, animationSpec = Motion.fadeBase()) { x, _ -> dx = x }
                        animate(1f, 0f, animationSpec = Motion.move(reduced)) { h, _ -> kept = h }
                        onGone()
                        // Normally gone by now. If it wasn't let go after all, it comes back.
                        delay(600)
                        kept = 1f
                        animate(dx, 0f, animationSpec = Motion.snap(reduced)) { x, _ -> dx = x }
                    } else {
                        animate(dx, 0f, animationSpec = Motion.snap(reduced)) { x, _ -> dx = x }
                    }
                },
            )
            .graphicsLayer {
                translationX = dx
                alpha = 1f - (abs(dx) / width).coerceIn(0f, 1f)
            },
    ) { content() }
}
