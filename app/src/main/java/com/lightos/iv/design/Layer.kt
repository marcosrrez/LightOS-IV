package com.lightos.iv.design

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Where a released layer goes. A flick wins from anywhere. Otherwise the layer has to be
 * moved about a third of the way from where it was resting. Velocity is px/s, down positive.
 */
internal fun settlesOpen(progress: Float, velocityDown: Float, flick: Float, wasOpen: Boolean): Boolean = when {
    velocityDown < -flick -> true
    velocityDown > flick -> false
    else -> progress > if (wasOpen) 0.7f else 0.3f
}

/**
 * The one physical model behind the drawer, tools, command panel and sheets. DESIGN.md §5.
 *
 * `progress` is 0 when away and 1 when open. Read it only in layout or draw lambdas, so a
 * moving layer never recomposes. Any motion can be caught, reversed and released again.
 */
@Stable
class LayerState(private val scope: CoroutineScope) {
    var progress by mutableFloatStateOf(0f)
        private set

    /** Where the layer is resting or heading: 0 or 1. Changes once per open or close. */
    var goal by mutableFloatStateOf(0f)
        private set

    val visible by derivedStateOf { progress > 0f }

    /** Finger distance in px for a full open. Content moves exactly this far. */
    var travel = 1f
    var flick = 1f
    var reduced = false

    var onDismiss: (() -> Unit)? = null

    /** False once the owner has already closed this layer, so a catch can't strand it open. */
    var canReopen: () -> Boolean = { true }

    /** Sheets answer the moment they're released; other layers wait until they're away. */
    var commitOnRelease = false

    private var speed = 0f
    private var held = false
    private var dismissing = false
    private var job: Job? = null

    fun grab() {
        job?.cancel()
        job = null
        speed = 0f
        dismissing = false
        held = true
    }

    /** Moves 1:1 with the finger and returns the px used; the caller can pass on the rest. */
    fun dragBy(dyDown: Float, floor: Float = 0f): Float {
        grab()
        val before = progress
        val next = (before - dyDown / travel).coerceIn(floor, 1f)
        progress = next
        return (before - next) * travel
    }

    /** Back-gesture preview: the layer gives a little, and returns if the gesture is abandoned. */
    fun peek(from: Float, fraction: Float) {
        grab()
        progress = (from - 0.14f * fraction).coerceIn(HELD, 1f)
    }

    fun release(velocityDown: Float) {
        if (canReopen() && settlesOpen(progress, velocityDown, flick, wasOpen = goal == 1f)) settleTo(1f, velocityDown)
        else dismiss(velocityDown)
    }

    fun dismiss(velocityDown: Float? = null) {
        if (commitOnRelease) {
            settleTo(0f, velocityDown)
            onDismiss?.invoke()
        } else {
            settleTo(0f, velocityDown, dismiss = true)
        }
    }

    /** With no velocity given, keeps whatever speed the layer already has. */
    fun settleTo(target: Float, velocityDown: Float? = null, dismiss: Boolean = false) {
        held = false
        dismissing = dismiss
        if (velocityDown == null && goal == target && job?.isActive == true) return
        goal = target
        val initialSpeed = if (velocityDown != null) -velocityDown / travel else speed
        job?.cancel()
        job = null
        if (progress == target) {
            finish(target)
            return
        }
        val threshold = if (target == 0f) CLOSE_THRESHOLD else OPEN_THRESHOLD
        job = scope.launch {
            AnimationState(initialValue = progress, initialVelocity = initialSpeed)
                .animateTo(target, Motion.move(reduced, threshold)) {
                    progress = value.coerceIn(0f, 1.06f)
                    speed = velocity
                    // Once it's away it stays away: a closing layer never bounces back in.
                    if (target == 0f && value <= 0f) cancelAnimation()
                }
            progress = target
            finish(target)
        }
    }

    /** Open at once, with no motion. Only when LightOS is arriving on screen. */
    fun show() {
        reset()
        goal = 1f
        progress = 1f
    }

    /** Away at once, with no motion. Only for when LightOS isn't on screen. */
    fun reset() {
        job?.cancel()
        job = null
        speed = 0f
        held = false
        dismissing = false
        goal = 0f
        progress = 0f
    }

    private fun finish(target: Float) {
        speed = 0f
        if (target == 0f && dismissing) {
            dismissing = false
            onDismiss?.invoke()
        }
    }

    /** Lists scroll first. At their top, the same pull carries on into closing the layer. */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0f || progress >= 1f) return Offset.Zero
            return Offset(0f, dragBy(available.y, HELD))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            dragBy(available.y, HELD)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!held) return Velocity.Zero
            if (progress >= 1f) {
                settleTo(1f)
                return Velocity.Zero
            }
            release(available.y)
            return available
        }
    }

    companion object {
        /** Keeps a held layer placed, so it keeps receiving the gesture that's moving it. */
        const val HELD = 0.0005f

        /** Settling ends well under a pixel away. Compose's 0.01 default can be ~10px or more. */
        private const val OPEN_THRESHOLD = 0.0004f

        /** The layer is transparent by this point; ending sooner gives touches back to home. */
        private const val CLOSE_THRESHOLD = 0.004f

        /** Share of the screen height a full-screen layer rises through. */
        const val TRAVEL = 0.42f
    }
}

@Composable
fun rememberLayerState(): LayerState {
    val scope = rememberCoroutineScope()
    val flick = with(LocalDensity.current) { Motion.FLICK_DP_PER_S.dp.toPx() }
    val reduced = Light.reduceMotion
    val state = remember { LayerState(scope) }
    SideEffect {
        state.flick = flick
        state.reduced = reduced
    }
    return state
}

/** Back closes the layer, previewed by Android's predictive back gesture. */
@Composable
fun LayerBack(state: LayerState) {
    PredictiveBackHandler(enabled = state.goal == 1f) { events ->
        val from = state.progress
        try {
            events.collect { state.peek(from, it.progress) }
            state.dismiss()
        } catch (e: CancellationException) {
            state.settleTo(state.goal)
            throw e
        }
    }
}

/**
 * A full-screen layer. Its surface fades up in place while its content rises with the
 * finger, so a spring overshoot can't expose a gap. While away it's measured but not
 * placed: ready for its first frame, and invisible to touch.
 */
@Composable
fun LayerSurface(
    state: LayerState,
    color: Color,
    contentAlpha: () -> Float = { 1f },
    content: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    LaunchedEffect(state) {
        // The keyboard leaves together with its layer.
        snapshotFlow { state.goal }.drop(1).collect { if (it == 0f) focus.clearFocus() }
    }
    val drag = rememberDraggableState { dy -> state.dragBy(dy, LayerState.HELD) }

    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                state.travel = (placeable.height * LayerState.TRAVEL).coerceAtLeast(1f)
                layout(placeable.width, placeable.height) {
                    if (state.visible) placeable.place(0, 0)
                }
            }
            .drawBehind { drawRect(color, alpha = (state.progress * 1.8f).coerceIn(0f, 1f)) }
            .draggable(
                state = drag,
                orientation = Orientation.Vertical,
                onDragStarted = { state.grab() },
                onDragStopped = { v -> state.release(v) },
            )
            .nestedScroll(state.nestedScroll),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = if (state.reduced) 0f else (1f - state.progress) * state.travel
                    alpha = ((state.progress - 0.1f) / 0.6f).coerceIn(0f, 1f) * contentAlpha()
                },
        ) { content() }
    }
}

/**
 * A [LayerSurface] shown while [item] isn't null. It keeps the last item while closing.
 * [instant] is asked once per opening: true places it already open, with no motion.
 */
@Composable
fun <T : Any> LayerHost(
    item: T?,
    state: LayerState,
    color: Color,
    onDismiss: () -> Unit,
    instant: () -> Boolean = { false },
    content: @Composable (T) -> Unit,
) {
    var last by remember { mutableStateOf(item) }
    if (item != null) last = item
    val current by rememberUpdatedState(item)
    SideEffect {
        state.onDismiss = onDismiss
        state.canReopen = { current != null }
    }
    LaunchedEffect(item) {
        if (item != null && instant()) state.show() else state.settleTo(if (item != null) 1f else 0f)
    }
    LayerBack(state)

    val shown = item ?: (if (state.visible) last else null)
    if (shown != null) LayerSurface(state, color) { content(shown) }
}
