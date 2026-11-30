package com.lightos.iv.home

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.lightos.iv.design.Light
import com.lightos.iv.design.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The page a released swipe settles on: a flick goes to the next page in its direction,
 * otherwise the words must have moved about a third of a page. Never more than one page
 * from [anchor], where the swipe began. Velocity is px/s, down positive.
 */
internal fun pageAfterRelease(position: Float, anchor: Int, last: Int, velocityDown: Float, flick: Float): Int {
    val target = when {
        velocityDown < -flick -> floor(position).toInt() + 1
        velocityDown > flick -> ceil(position).toInt() - 1
        position > anchor + 0.3f -> anchor + 1
        position < anchor - 0.3f -> anchor - 1
        else -> anchor
    }
    return target.coerceIn(maxOf(0, anchor - 1), minOf(last, anchor + 1))
}

/**
 * Pages of home words, turned vertically. `position` follows the finger 1:1 and is only
 * read in layout or draw. It also holds which word is showing its actions.
 */
@Stable
class HomePages(private val scope: CoroutineScope) {
    var position by mutableFloatStateOf(0f)
        private set

    /** The page resting, or being settled to. */
    var anchor by mutableIntStateOf(0)
        private set

    var last by mutableIntStateOf(0)
        private set

    /** Index of the word whose actions are showing. */
    var openWord by mutableStateOf<Int?>(null)

    /** Height of one page in px. */
    var travel = 1f
    var flick = 1f
    var reduced = false

    private var speed = 0f
    private var job: Job? = null

    /** True when an upward swipe belongs to the drawer rather than the next page. */
    val atEnd: Boolean get() = anchor == last && position >= last.toFloat()

    /** True when a downward pull belongs to the notification shade. */
    val atStart: Boolean get() = anchor == 0 && position <= 0f

    fun setCount(count: Int) {
        last = (count - 1).coerceAtLeast(0)
        if (anchor > last || position > last) jumpTo(minOf(anchor, last))
    }

    fun grab() {
        job?.cancel()
        job = null
        speed = 0f
    }

    /** Returns the px used, at most one page either side of where the swipe began. */
    fun dragBy(dyDown: Float): Float {
        grab()
        val before = position
        val low = maxOf(0, anchor - 1).toFloat()
        val high = minOf(last, anchor + 1).toFloat()
        position = (before - dyDown / travel).coerceIn(low, high)
        return (before - position) * travel
    }

    /** Returns true when the page changed. */
    fun release(velocityDown: Float): Boolean {
        val from = anchor
        settleTo(pageAfterRelease(position, anchor, last, velocityDown, flick), velocityDown)
        return anchor != from
    }

    fun settleTo(page: Int, velocityDown: Float? = null) {
        val target = page.coerceIn(0, last)
        val initialSpeed = if (velocityDown != null) -velocityDown / travel else speed
        job?.cancel()
        job = null
        anchor = target
        if (position == target.toFloat()) {
            speed = 0f
            return
        }
        job = scope.launch {
            AnimationState(initialValue = position, initialVelocity = initialSpeed)
                .animateTo(target.toFloat(), Motion.move(reduced, 0.0004f)) {
                    position = value.coerceIn(0f, last.toFloat())
                    speed = velocity
                }
            position = target.toFloat()
            speed = 0f
        }
    }

    /** First page at once. Only for when LightOS isn't on screen. */
    fun reset() {
        openWord = null
        jumpTo(0)
    }

    private fun jumpTo(page: Int) {
        grab()
        anchor = page
        position = page.toFloat()
    }
}

@Composable
fun rememberHomePages(): HomePages {
    val scope = rememberCoroutineScope()
    val flick = with(LocalDensity.current) { Motion.FLICK_DP_PER_S.dp.toPx() }
    val reduced = Light.reduceMotion
    val pages = remember { HomePages(scope) }
    SideEffect {
        pages.flick = flick
        pages.reduced = reduced
    }
    return pages
}
