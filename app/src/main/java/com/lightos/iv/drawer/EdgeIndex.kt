package com.lightos.iv.drawer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.command.AppIndex
import com.lightos.iv.design.Light
import com.lightos.iv.design.Motion
import com.lightos.iv.design.Space
import com.lightos.iv.design.rememberHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The edge index. `touchY` is the raw thumb position and is never animated. Only
 * `presence` (the matches) and `lift` (the wave) ease in and out.
 */
@Stable
class IndexState(private val scope: CoroutineScope) {
    var letter by mutableStateOf<Char?>(null)
        private set
    var touchY by mutableFloatStateOf(0f)
        private set
    var open by mutableStateOf(false)
        private set
    var presence by mutableFloatStateOf(0f)
        private set
    var lift by mutableFloatStateOf(0f)
        private set
    val visible by derivedStateOf { presence > 0f }
    var reduced = false

    private var scrubbing = false
    private var presenceJob: Job? = null
    private var liftJob: Job? = null

    /** Returns true when the thumb reaches a new letter. */
    fun scrubTo(target: Char, y: Float): Boolean {
        val isNew = !scrubbing || letter != target
        touchY = y
        letter = target
        if (!scrubbing) {
            scrubbing = true
            open = true
            animatePresence(1f)
            animateLift(1f)
        }
        return isNew
    }

    /** Thumb up: the wave settles and the matches stay, ready to tap. */
    fun release() {
        scrubbing = false
        animateLift(0f)
    }

    fun dismiss() {
        scrubbing = false
        open = false
        animatePresence(0f)
        animateLift(0f)
    }

    fun reset() {
        presenceJob?.cancel()
        liftJob?.cancel()
        scrubbing = false
        open = false
        presence = 0f
        lift = 0f
    }

    private fun animatePresence(target: Float) {
        presenceJob?.cancel()
        presenceJob = scope.launch {
            animate(presence, target, 0f, Motion.snap(reduced)) { v, _ -> presence = v.coerceIn(0f, 1f) }
            presence = target
        }
    }

    private fun animateLift(target: Float) {
        liftJob?.cancel()
        liftJob = scope.launch {
            animate(lift, target, 0f, Motion.snap(reduced)) { v, _ -> lift = v.coerceIn(0f, 1f) }
            lift = target
        }
    }
}

/** How far, mostly up or down, before a touch is for the letters. */
private val START = 8.dp

/** Public Sans capitals, as a share of the text size. */
private const val CAPITAL_HEIGHT = 0.723f

/** The rail's width; its letters are drawn in its middle. */
private val RAIL = 40.dp

/**
 * The other edge only takes touches this close to the side, so it never reaches home's
 * words or the search icon at the margin (28dp in). It draws nothing: it moves the rail.
 */
private val OTHER_EDGE = 20.dp

/**
 * How much of each edge is kept from Android's back gesture while home or the drawer shows:
 * Android allows 200dp an edge. Without it, a touch in the outer ~24dp is the system's,
 * which is all of the other edge. Centered on the rail, where letters are most often started.
 */
private val CLAIMED = 200.dp

/** How long a still thumb on home's edge takes to bring them up. */
private const val REST_MS = 120L

@Composable
fun rememberIndexState(): IndexState {
    val scope = rememberCoroutineScope()
    val reduced = Light.reduceMotion
    val state = remember { IndexState(scope) }
    SideEffect { state.reduced = reduced }
    return state
}

/**
 * Touch either edge of home or the drawer and everything else recedes; the names under each
 * letter appear beside the thumb. [onLeft] is where the rail is: the other edge is only
 * another place to start, and the letters and names still show on the rail's side.
 * Letting go keeps them there and never launches anything.
 * A screen reader can't scrub, so to it this is a button for every app, while there's
 * [onOpenAll]. [restAlpha] is how visible the rail is untouched: 0 on home, 1 in the drawer.
 */
@Composable
fun EdgeIndex(
    vm: LightOsViewModel,
    index: IndexState,
    entries: AppIndex,
    onLeft: Boolean,
    restAlpha: () -> Float,
    onOpenAll: (() -> Unit)?,
    claimEdges: Boolean,
    onLetter: (Char) -> Unit,
) {
    BackHandler(enabled = index.open) { index.dismiss() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val railTop = maxHeight * 0.27f
        val railHeight = maxHeight * 0.58f

        val topPx = with(LocalDensity.current) { railTop.toPx() }
        val claimedPx = with(LocalDensity.current) { CLAIMED.toPx() }
        if (index.visible) Matches(vm, index, entries, onLeft)

        // The rail's own edge, then the other one, for the other hand.
        listOf(onLeft, !onLeft).forEach { left ->
            val home = left == onLeft
            Rail(
                index = index,
                letters = entries.letters,
                topPx = topPx,
                onLeft = left,
                drawn = home,
                restAlpha = if (home) restAlpha else { { 0f } },
                onOpenAll = onOpenAll.takeIf { home },
                onLetter = onLetter,
                modifier = Modifier
                    .align(if (left) Alignment.TopStart else Alignment.TopEnd)
                    .offset(y = railTop)
                    .height(railHeight)
                    .width(if (home) RAIL else OTHER_EDGE)
                    .then(if (claimEdges) Modifier.claimFromBack(claimedPx) else Modifier),
            )
        }
    }
}

@Composable
private fun Matches(vm: LightOsViewModel, index: IndexState, entries: AppIndex, onLeft: Boolean) {
    val letter = index.letter
    val matches = letter?.let { entries.groups[it] }.orEmpty()
    val drag = rememberDraggableState { }

    Box(
        Modifier
            .fillMaxSize()
            .draggable(drag, Orientation.Vertical, onDragStarted = { index.dismiss() })
            .pointerInput(index) { detectTapGestures { index.dismiss() } }
            .graphicsLayer { alpha = index.presence },
    ) {
        key(letter) {
            val list = rememberLazyListState()
            LazyColumn(
                state = list,
                modifier = Modifier
                    .layout { measurable, constraints ->
                        // A long letter gets nearly the whole screen, not a window in the middle.
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = 0, maxHeight = (constraints.maxHeight * 0.86f).roundToInt()),
                        )
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val top = constraints.maxHeight * 0.07f
                            val bottom = (constraints.maxHeight * 0.93f - placeable.height).coerceAtLeast(top)
                            val y = (index.touchY - placeable.height / 2f).coerceIn(top, bottom)
                            placeable.place(0, y.roundToInt())
                        }
                    }
                    .fadingEdges(list)
                    .fillMaxWidth(),
            ) {
                items(matches.size, key = { matches[it].key }) { i ->
                    EntryRow(
                        entry = matches[i],
                        vm = vm,
                        style = Light.type.title,
                        alignment = if (onLeft) Alignment.CenterStart else Alignment.CenterEnd,
                        start = if (onLeft) 112.dp else Space.gutter,
                        end = if (onLeft) Space.gutter else 112.dp,
                        onOpenTool = { index.dismiss() },
                    )
                }
            }
        }
    }
}

/** The middle [CLAIMED] of this strip, kept from the system's back gesture. */
private fun Modifier.claimFromBack(claimedPx: Float): Modifier = systemGestureExclusion { coords ->
    val h = coords.size.height.toFloat()
    val half = (claimedPx / 2f).coerceAtMost(h / 2f)
    Rect(0f, h / 2f - half, coords.size.width.toFloat(), h / 2f + half)
}

/**
 * Names past the top or bottom fade out instead of being cut, and only on a side where
 * there's more to scroll, so a short list keeps hard, clean ends.
 */
private fun Modifier.fadingEdges(list: LazyListState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edge = 56.dp.toPx().coerceAtMost(size.height / 3f)
        if (list.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, edge / size.height to Color.Black),
                blendMode = BlendMode.DstIn,
            )
        }
        if (list.canScrollForward) {
            drawRect(
                Brush.verticalGradient(1f - edge / size.height to Color.Black, 1f to Color.Transparent),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * The letters are measured once, then only redrawn. The wave reads the thumb position
 * during draw, so letters stay with the thumb with no recomposition and no lag.
 */
@Composable
private fun Rail(
    index: IndexState,
    letters: List<Char>,
    topPx: Float,
    onLeft: Boolean,
    drawn: Boolean,
    restAlpha: () -> Float,
    onOpenAll: (() -> Unit)?,
    onLetter: (Char) -> Unit,
    modifier: Modifier,
) {
    if (letters.isEmpty()) return
    val p = Light.palette
    val style = Light.type.caption
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer()
    val marks = remember(letters, style, density) { letters.map { measurer.measure(it.toString(), style) } }
    val capital = with(density) { style.fontSize.toPx() } * CAPITAL_HEIGHT
    val sigma = with(density) { 40.dp.toPx() }
    val shift = with(density) { 64.dp.toPx() }
    val currentOnLetter by rememberUpdatedState(onLetter)
    val currentRest by rememberUpdatedState(restAlpha)

    Box(
        modifier
            .then(
                if (onOpenAll == null) Modifier
                else Modifier.semantics {
                    contentDescription = "All apps"
                    role = Role.Button
                    onClick { onOpenAll(); true }
                }
            )
            .pointerInput(letters, topPx) {
                awaitEachGesture {
                    // Nothing is shown, felt or consumed until it's clear this is for the
                    // letters. A back swipe, or a brush, leaves home as it was.
                    val down = awaitFirstDown()
                    val onHome = currentRest() <= 0.5f
                    var at = down.position
                    var lifted = false

                    suspend fun AwaitPointerEventScope.isForLetters(): Boolean {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null || change.isConsumed) return false
                            at = change.position
                            if (!change.pressed) {
                                // In the drawer the letters show, so they can be tapped.
                                lifted = true
                                return !onHome
                            }
                            val moved = change.position - down.position
                            if (moved.getDistance() > START.toPx()) return abs(moved.y) > abs(moved.x)
                        }
                    }
                    // On home, resting a thumb there works too.
                    val starts = if (onHome) withTimeoutOrNull(REST_MS) { isForLetters() } ?: true else isForLetters()
                    if (!starts) return@awaitEachGesture

                    fun pick(rawY: Float) {
                        val y = rawY.coerceIn(0f, size.height.toFloat())
                        val i = (y / size.height * letters.size).toInt().coerceIn(0, letters.lastIndex)
                        if (index.scrubTo(letters[i], topPx + y)) {
                            haptics.tick()
                            currentOnLetter(letters[i])
                        }
                    }

                    var keep = false
                    try {
                        pick(at.y)
                        keep = lifted
                        while (!lifted) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                // Already consumed means the system took the gesture (edge back).
                                keep = !change.isConsumed
                                break
                            }
                            change.consume()
                            pick(change.position.y)
                        }
                    } finally {
                        if (keep) index.release() else index.dismiss()
                    }
                }
            }
            .drawBehind {
                // The other edge is only a place to start: the rail's letters do the showing.
                if (!drawn) return@drawBehind
                val lift = index.lift
                val shown = maxOf(currentRest().coerceIn(0f, 1f), lift, index.presence)
                if (shown <= 0f) return@drawBehind
                val step = size.height / marks.size
                // At large text sizes they're only as tall as their space allows.
                val rest = (step * 0.75f / capital).coerceAtMost(1f)
                val thumb = index.touchY - topPx
                val active = if (index.open) index.letter else null
                marks.forEachIndexed { i, mark ->
                    val cy = (i + 0.5f) * step
                    val d = cy - thumb
                    val wave = lift * exp(-(d * d) / (2f * sigma * sigma))
                    val cx = size.width / 2f + (if (onLeft) shift else -shift) * wave
                    val zoom = rest * (1f + 0.8f * wave)
                    withTransform({ scale(zoom, zoom, Offset(cx, cy)) }) {
                        drawText(
                            textLayoutResult = mark,
                            color = if (letters[i] == active) p.ink else p.inkFaint,
                            topLeft = Offset(cx - mark.size.width / 2f, cy - mark.size.height / 2f),
                            alpha = shown,
                        )
                    }
                }
            },
    )
}
