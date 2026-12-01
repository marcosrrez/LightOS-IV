package com.lightos.iv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.data.SearchSpot
import com.lightos.iv.data.SearchStyle
import com.lightos.iv.design.Expand
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Shapes
import com.lightos.iv.design.Space
import com.lightos.iv.design.movesWhen
import com.lightos.iv.design.onAmount
import com.lightos.iv.design.pressable
import com.lightos.iv.design.rememberHaptics
import kotlin.math.abs
import kotlin.math.roundToInt

private val GLYPH = 22.dp

/**
 * Where the search icon's middle can go, in dp: across [width], between home's margins, and
 * up into the [room] under the words. Beside the edge index it stays clear of its touch
 * strip; on the other side it lines up with the margin.
 */
internal class SearchReach(private val width: Float, room: Float, railOnLeft: Boolean) {
    private val left = if (railOnLeft) BESIDE_RAIL else AT_MARGIN
    private val right = (width - if (railOnLeft) AT_MARGIN else BESIDE_RAIL).coerceAtLeast(left)
    private val top = room.coerceAtLeast(0f)

    /** Across from the left margin, and up from the bottom row. */
    fun middle(spot: SearchSpot) = Offset((spot.x * width).coerceIn(left, right), spot.up.coerceIn(0f, top))

    /** The spot nearest [x] and [up]. The sides, the middle and the bottom row pull it in. */
    fun spotAt(x: Float, up: Float) = SearchSpot(
        x = when {
            x <= left -> 0f
            x >= right -> 1f
            abs(x - width / 2f) < SNAP -> 0.5f
            else -> x / width
        },
        up = if (up < SNAP) 0f else up.coerceAtMost(top),
    )

    private companion object {
        const val AT_MARGIN = 11f // half the glyph
        const val BESIDE_RAIL = 36f // half the touch target, past the strip's 12dp inside the margin
        const val SNAP = 8f
    }
}

/** What's drawn in the bottom row, for every look but the icon. The row itself takes the touch. */
@Composable
fun BoxScope.SearchFace(style: SearchStyle, align: Alignment) {
    val p = Light.palette
    val t = Light.type
    val bar = Modifier
        .background(p.ink.copy(alpha = 0.08f), Shapes.pill)
        .border(1.dp, p.ink.copy(alpha = 0.20f), Shapes.pill)
        .padding(horizontal = Space.s24)
    when (style) {
        SearchStyle.Text ->
            LText("Search or ask", t.body, color = p.inkFaint, maxLines = 1, modifier = Modifier.align(align).movesWhen(align))
        SearchStyle.Bar, SearchStyle.LeftBar -> Box(
            Modifier.fillMaxWidth().heightIn(min = Space.row).then(bar),
            contentAlignment = if (style == SearchStyle.Bar) Alignment.Center else Alignment.CenterStart,
        ) { LText("Search or ask", t.body, color = p.inkSoft, maxLines = 1) }
        SearchStyle.SmallBar -> Box(
            Modifier.align(align).movesWhen(align).heightIn(min = Space.action).then(bar),
            contentAlignment = Alignment.Center,
        ) { LText("Search or ask", t.body, color = p.inkSoft, maxLines = 1) }
        SearchStyle.Icon -> Unit
    }
}

/** The icon in the drawer: across from where it is on home, always in the bottom row. */
@Composable
fun StillSearchIcon(spot: SearchSpot, railOnLeft: Boolean) {
    val color = Light.palette.inkSoft
    BoxWithConstraints(Modifier.fillMaxWidth().height(Space.row)) {
        val x = SearchReach(maxWidth.value, 0f, railOnLeft).middle(spot).x
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(x = x.dp - Space.action / 2)
                .size(Space.action)
                .drawBehind { magnifier(color, center, GLYPH.toPx()) },
        )
    }
}

/**
 * The icon on home. A tap searches. Held, it lifts and follows the finger; letting go leaves
 * it there. It takes nothing until it's been held, so a swipe that starts on it is home's.
 */
@Composable
fun MovableSearchIcon(
    spot: SearchSpot,
    room: Dp,
    railOnLeft: Boolean,
    onMove: (SearchSpot) -> Unit,
    onHomeOptions: () -> Unit,
    onOpen: () -> Unit,
) {
    val color = Light.palette.inkSoft
    val ink = Light.palette.ink
    val reduced = Light.reduceMotion
    val haptics = rememberHaptics()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val reach by rememberUpdatedState(SearchReach(maxWidth.value, room.value, railOnLeft))
        val saved by rememberUpdatedState(spot)
        val move by rememberUpdatedState(onMove)
        // Kept here too, so it never jumps back for a frame while the new place is saved.
        var at by remember { mutableStateOf(spot) }
        var held by remember { mutableStateOf(false) }
        LaunchedEffect(spot) { if (!held) at = spot }
        val lift by onAmount(held)

        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset {
                    val middle = reach.middle(at)
                    val half = Space.action / 2
                    val base = Space.s8 + Space.row / 2
                    IntOffset(
                        (middle.x.dp - half).toPx().roundToInt(),
                        -(base + middle.y.dp - half).toPx().roundToInt(),
                    )
                }
                .size(Space.action)
                .semantics {
                    contentDescription = "Search or ask"
                    customActions = listOf(
                        CustomAccessibilityAction("Home options") { onHomeOptions(); true },
                    )
                }
                .pressable(onClick = onOpen)
                // Inside the press, so it has the finger first: letting go after a hold never searches.
                .pointerInput(Unit) {
                    var finger = Offset.Zero
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            finger = reach.middle(at)
                            held = true
                            haptics.hold()
                        },
                        onDrag = { _, by ->
                            finger += Offset(by.x.toDp().value, -by.y.toDp().value)
                            val next = reach.spotAt(finger.x, finger.y)
                            if (next.x == 0.5f && at.x != 0.5f) haptics.tick()
                            at = next
                        },
                        onDragEnd = {
                            held = false
                            if (at != saved) move(at)
                        },
                        onDragCancel = {
                            held = false
                            at = saved
                        },
                    )
                }
                .graphicsLayer {
                    val s = if (reduced) 1f else 1f + 0.15f * lift
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    drawCircle(ink, alpha = (0.12f * lift).coerceIn(0f, 1f))
                    magnifier(color, center, GLYPH.toPx())
                },
        )
    }
}

private fun DrawScope.magnifier(color: Color, middle: Offset, size: Float) {
    val line = size * 0.08f
    val radius = size * 0.34f
    val lens = middle - Offset(size * 0.09f, size * 0.09f)
    val rim = radius * 0.7071f
    drawCircle(color, radius, lens, style = Stroke(line))
    drawLine(color, lens + Offset(rim, rim), middle + Offset(size * 0.42f, size * 0.42f), line, StrokeCap.Round)
}

/** Every look as a small picture, since a sheet covers the real one. */
@Composable
fun SearchLook(vm: LightOsViewModel) {
    val layout by vm.homeLayout.collectAsState()
    val current = layout.searchStyle.takeIf { layout.showSearch }
    val columns = if (LocalDensity.current.fontScale > 1.3f) 2 else 3
    val looks = buildList<SearchStyle?> {
        addAll(SearchStyle.entries)
        add(null)
    }
    SheetTitle("Search or ask")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool, vertical = Space.s8),
        verticalArrangement = Arrangement.spacedBy(Space.s16),
    ) {
        looks.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
                row.forEach { look ->
                    Look(look, selected = look == current, Modifier.weight(1f)) { vm.setSearchStyle(look) }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Expand(current == SearchStyle.Icon) {
        Note("To move it, hold it on home, then drag. It stays below your words.")
        OptionPillRow<Float?>(
            options = listOf(0f to "Left", 0.5f to "Center", 1f to "Right"),
            selected = layout.searchSpot.x.takeIf { layout.searchSpot.up == 0f },
            onSelect = { x -> vm.setSearchSpot(SearchSpot(x = x ?: 0.5f)) },
        )
    }
    Expand(current == null) { Note("Tap the bottom of home to search.") }
}

@Composable
private fun Note(text: String) = LText(
    text, Light.type.caption, color = Light.palette.inkSoft,
    modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
)

/** The bottom of home, with [look] under two words. Null hides it. */
@Composable
private fun Look(look: SearchStyle?, selected: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val p = Light.palette
    val amount = onAmount(selected).value.coerceIn(0f, 1f)
    Column(
        modifier
            .semantics { this.selected = selected }
            .pressable(role = Role.RadioButton, onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        Box(
            Modifier.fillMaxWidth().height(80.dp).drawBehind {
                val edge = lerp(1.dp, 2.dp, amount).toPx()
                drawRoundRect(
                    lerp(p.inkFaint, p.ink, amount),
                    topLeft = Offset(edge / 2, edge / 2),
                    size = Size(size.width - edge, size.height - edge),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(edge),
                )
                fun line(x: Float, y: Float, width: Float, color: Color) =
                    drawLine(color, Offset(x, y), Offset(x + width, y), 2.dp.toPx(), StrokeCap.Round)
                val mid = size.width / 2
                listOf(16 to 28, 28 to 20).forEach { (y, width) ->
                    line(mid - width.dp.toPx() / 2, y.dp.toPx(), width.dp.toPx(), p.inkFaint)
                }

                val y = size.height - 20.dp.toPx()
                val words = 24.dp.toPx()
                val tall = 18.dp.toPx()
                fun bar(width: Float) {
                    val from = Offset(mid - width / 2, y - tall / 2)
                    val round = CornerRadius(tall / 2)
                    drawRoundRect(p.ink.copy(alpha = 0.08f), from, Size(width, tall), round)
                    drawRoundRect(p.inkFaint, from, Size(width, tall), round, style = Stroke(1.dp.toPx()))
                }
                val full = size.width - 20.dp.toPx()
                when (look) {
                    SearchStyle.Text -> line(mid - words / 2, y, words, p.ink)
                    SearchStyle.Bar -> { bar(full); line(mid - words / 2, y, words, p.ink) }
                    SearchStyle.LeftBar -> { bar(full); line(mid - full / 2 + 10.dp.toPx(), y, words, p.ink) }
                    SearchStyle.SmallBar -> { bar(words + 20.dp.toPx()); line(mid - words / 2, y, words, p.ink) }
                    SearchStyle.Icon -> magnifier(p.ink, Offset(mid, y), 18.dp.toPx())
                    null -> Unit
                }
            },
        )
        LText(look?.label ?: "Hidden", Light.type.label, color = if (selected) p.ink else p.inkSoft, maxLines = 1)
    }
}
