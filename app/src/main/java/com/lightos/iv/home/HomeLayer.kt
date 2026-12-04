package com.lightos.iv.home

import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.lazy.LazyListState
import com.lightos.iv.command.AppIndex
import com.lightos.iv.design.LayerBack
import com.lightos.iv.design.LayerState
import com.lightos.iv.drawer.DrawerItems
import com.lightos.iv.drawer.EdgeIndex
import com.lightos.iv.drawer.IndexState
import android.annotation.SuppressLint
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.inbox.InboxSort
import com.lightos.iv.Screen
import com.lightos.iv.Sheet
import com.lightos.iv.WordAction
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.data.HomeLayoutConfig
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.data.SearchStyle
import com.lightos.iv.drawer.Drawer
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.rememberLayerState
import com.lightos.iv.design.movesWhen
import com.lightos.iv.design.pressable
import com.lightos.iv.design.TimeText
import com.lightos.iv.design.rememberHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Window-space bounds → android.graphics.Rect for the clip-reveal launch animation. */
fun Rect.toAndroid() = android.graphics.Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

/**
 * Home, the drawer and the edge index as one surface. Swipes turn the pages of words; on
 * the last page (or the only one) a single upward swipe lifts the drawer and, once it's
 * open, carries on into the list. [cover] is how far any layer
 * above home has risen, so home recedes behind all of them in the same way.
 */
@Composable
fun HomeLayer(
    vm: LightOsViewModel,
    drawer: LayerState,
    index: IndexState,
    pages: HomePages,
    cover: () -> Float,
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val apps by vm.apps.collectAsState()
    val layout by vm.homeLayout.collectAsState()
    val resets by vm.resets.collectAsState()
    val entries = remember(apps) { AppIndex.build(apps) }
    val items = remember(entries) { DrawerItems(entries) }
    val list = remember(resets) { LazyListState() }
    val fling = ScrollableDefaults.flingBehavior()
    val shadePull = with(LocalDensity.current) { 56.dp.toPx() }
    var downPull by remember { mutableFloatStateOf(0f) }
    val railOnLeft = layout.align == HomeAlign.Right

    fun dragHome(dy: Float) {
        var rest = dy
        // Reversing a shade pull uses that pull up first.
        if (rest < 0f && downPull > 0f) {
            val used = maxOf(rest, -downPull)
            downPull += used
            rest -= used
        }
        // Reversing a swipe that reached the list scrolls it back before closing the drawer.
        if (rest > 0f && drawer.progress >= 1f) rest += list.dispatchRawDelta(-rest)
        if (rest == 0f) return
        if (drawer.progress == 0f) {
            rest -= pages.dragBy(rest)
            if (rest > 0f) {
                if (pages.atStart) downPull += rest
                return
            }
            // A swipe that turned a page stops there; the drawer needs its own swipe.
            if (!pages.atEnd) return
        }
        if (rest == 0f) return
        rest -= drawer.dragBy(rest)
        if (rest < 0f) list.dispatchRawDelta(-rest)
    }

    // ---- Home ----
    Box(
        Modifier
            .fillMaxSize()
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { dy -> dragHome(dy) },
                onDragStarted = {
                    drawer.grab()
                    pages.grab()
                    pages.openWord = null
                    downPull = 0f
                },
                onDragStopped = { v ->
                    val pulled = downPull
                    downPull = 0f
                    val turning = drawer.progress == 0f && !pages.atEnd
                    val shade = drawer.progress == 0f && pulled > 0f && (pulled > shadePull || v > drawer.flick)
                    if (shade || !turning) pages.settleTo(pages.anchor)
                    when {
                        shade -> {
                            drawer.settleTo(0f)
                            expandNotificationShade(context)
                        }
                        turning -> {
                            drawer.settleTo(0f)
                            if (pages.release(v)) haptics.tick()
                        }
                        drawer.progress >= 1f && (v < 0f || list.canScrollBackward) -> {
                            drawer.settleTo(1f)
                            scope.launch { list.scroll { with(fling) { performFling(-v) } } }
                        }
                        else -> drawer.release(v)
                    }
                },
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = {
                        haptics.hold()
                        vm.openSheet(Sheet.HomeMenu)
                    },
                    onTap = { pages.openWord = null },
                )
            }
            .graphicsLayer {
                val c = maxOf(drawer.progress, cover()).coerceIn(0f, 1f)
                alpha = (1f - c * 1.6f).coerceIn(0f, 1f) * (1f - index.presence)
                if (!drawer.reduced) {
                    translationY = -c * 48.dp.toPx()
                    val s = 1f - 0.04f * c
                    scaleX = s
                    scaleY = s
                }
            },
    ) {
        key(resets) { HomeContent(vm, pages) }
    }

    val currentCover by rememberUpdatedState(cover)
    val uncovered by remember { derivedStateOf { currentCover() <= 0f } }
    LayerBack(drawer)
    Drawer(
        vm = vm,
        state = drawer,
        listState = list,
        rows = items,
        railOnLeft = railOnLeft,
        searchAlignment = when (layout.align) {
            HomeAlign.Left -> Alignment.CenterStart
            HomeAlign.Center -> Alignment.Center
            HomeAlign.Right -> Alignment.CenterEnd
        },
        contentAlpha = { 1f - index.presence },
    )

    EdgeIndex(
        vm = vm,
        index = index,
        entries = entries,
        onLeft = railOnLeft,
        restAlpha = { drawer.progress },
        onOpenAll = { drawer.settleTo(1f) }.takeIf { drawer.goal == 0f },
        // Only while home or the drawer is what's showing: Today and search keep back.
        claimEdges = uncovered,
        onLetter = { letter ->
            // In the drawer, the list waits at the same letter behind the matches.
            if (drawer.goal == 1f) items.headerAt[letter]?.let { row -> scope.launch { list.scrollToItem(row) } }
        },
    )
}

@Composable
private fun HomeContent(vm: LightOsViewModel, pages: HomePages) {
    val p = Light.palette
    val t = Light.type
    val slots by vm.slots.collectAsState()
    val focus by vm.focus.collectAsState()
    val layout by vm.homeLayout.collectAsState()

    val horizontalAlign = when (layout.align) {
        HomeAlign.Left -> Alignment.Start
        HomeAlign.Center -> Alignment.CenterHorizontally
        HomeAlign.Right -> Alignment.End
    }
    val boxAlign = when (layout.align) {
        HomeAlign.Left -> Alignment.CenterStart
        HomeAlign.Center -> Alignment.Center
        HomeAlign.Right -> Alignment.CenterEnd
    }
    val origin = when (layout.align) {
        HomeAlign.Left -> TransformOrigin(0f, 0.5f)
        HomeAlign.Center -> TransformOrigin(0.5f, 0.5f)
        HomeAlign.Right -> TransformOrigin(1f, 0.5f)
    }

    val look = layout.searchStyle.takeIf { layout.showSearch }
    // Empty space under the lowest word on any page, for the search icon.
    var searchRoom by remember { mutableStateOf(0.dp) }

    Box(
        Modifier
            .fillMaxSize()
            // Not the keyboard: words mustn't change pages behind a sheet being typed in.
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(horizontal = Space.gutter),
    ) {
    // The top row opens Today, as the bottom row opens search. It sits behind the words and
    // the header, so the time, the date and any word there keep their own taps, and nothing moves.
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .semantics { contentDescription = "Today" }
            .pressable(origin = origin) {
                pages.openWord = null
                vm.open(Screen.Today)
            },
    )
    Column(Modifier.fillMaxSize(), horizontalAlignment = horizontalAlign) {
        val inbox by vm.inbox.collectAsState()
        val focusShown = layout.showFocus && focus.running
        // Names only, in the space kept for the Focus line, so no word changes page when it comes or goes.
        val wrote = if (layout.showWaiting && !focusShown) InboxSort.wroteLine(inbox.people) else null
        val hasHeader = layout.showClock || layout.showDate || focusShown || wrote != null
        if (hasHeader) {
            Spacer(Modifier.height(Space.s24))
            Clock(
                layout = layout,
                horizontalAlign = horizontalAlign,
                origin = origin,
                onShowAlarms = vm::openAlarms,
                onShowToday = { vm.open(Screen.Today) },
                onShowFocus = { vm.open(Screen.Focus) },
                focusMinutes = if (focusShown) focus.remainingMinutes else null,
                wrote = wrote,
            )
        }

        // The clock and command line stay still; only the words between them turn.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            // Room for the Focus line is always kept, so starting one never moves a word's page.
            val kept = with(density) {
                if (!(layout.showFocus || layout.showWaiting) || focusShown || wrote != null) 0.dp
                // With nothing above it, the line brings the top margin too.
                else (if (layout.showClock || layout.showDate) Space.s8 else Space.s24) + t.caption.lineHeight.toDp()
            }
            val least = with(density) { maxOf(Space.action, t.word.lineHeight.toDp() + Space.wordGap) }
            val fit = fitWords(maxHeight - kept, least)

            val wordsKnown by vm.wordsKnown.collectAsState()
            val paged = remember(slots, fit.perPage) { slots.withIndex().chunked(fit.perPage) }
            SideEffect {
                pages.setCount(paged.size)
                vm.wordsPerPage.value = fit.perPage
                // The fullest page reaches lowest. Never past the bottom third, where a thumb can reach.
                val fullest = paged.maxOfOrNull { it.size }
                searchRoom = if (fullest == null) 0.dp else {
                    val free = (maxHeight - fit.row * fullest).coerceAtLeast(0.dp)
                    val under = free * layout.placement.run { bottomWeight / (topWeight + bottomWeight) }
                    under.coerceAtMost(maxHeight / 3)
                }
            }
            // Adding a word shows the page it landed on.
            var known by remember { mutableStateOf(slots.size) }
            LaunchedEffect(slots.size) {
                if (known > 0 && slots.size > known) pages.settleTo(pages.last)
                known = slots.size
            }
            // Home follows the word being moved to its page.
            val sheet by vm.sheet.collectAsState()
            val editing = (sheet as? Sheet.Word)?.index
            LaunchedEffect(editing) {
                if (editing != null) pages.settleTo(editing / fit.perPage)
            }

            if (pages.last > 0) {
                // Beside the middle of a full page, so they don't move when a page is short.
                val block = fit.row * fit.perPage
                val above = (maxHeight - block).coerceAtLeast(0.dp) *
                    layout.placement.run { topWeight / (topWeight + bottomWeight) }
                val count = pages.last + 1
                PageDots(
                    pages, count,
                    Modifier
                        .align(Alignment.TopEnd)
                        // Out past home's margin, to the edge of the screen.
                        .offset(x = Space.gutter, y = above + block / 2 - DOT_STEP * count / 2)
                        .movesWhen(layout.placement),
                )
            }

            Pages(pages, Modifier.fillMaxSize()) {
                paged.ifEmpty { listOf(emptyList()) }.forEach { words ->
                    Column(horizontalAlignment = horizontalAlign) {
                        Spacer(Modifier.weight(layout.placement.topWeight))
                        words.forEachIndexed { row, (index, slot) ->
                            // Each word keeps its identity as it's moved, even beside another just like it.
                            key(slot, words.take(row).count { it.value == slot }) {
                                Word(
                                    vm = vm,
                                    pages = pages,
                                    index = index,
                                    slot = slot,
                                    boxAlign = boxAlign,
                                    origin = origin,
                                    row = fit.row,
                                    modifier = Modifier.movesWhen(listOf(index, words.size, layout.placement)),
                                )
                            }
                        }
                        if (words.isEmpty() && wordsKnown) {
                            LText(
                                "Choose your first word", t.title,
                                modifier = Modifier
                                    .pressable(origin = origin) { vm.openSheet(Sheet.PickSlot(null)) }
                                    .padding(vertical = Space.s12),
                            )
                        }
                        Spacer(Modifier.weight(layout.placement.bottomWeight))
                    }
                }
            }
        }

        // The command line. Quiet until touched. Even when hidden, tapping the bottom row opens Search or ask.
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Space.row)
                // Named even when its label is hidden. Long-press isn't the only way to these.
                .then(
                    // The icon says all this itself.
                    if (look == SearchStyle.Icon) Modifier.clearAndSetSemantics { }
                    else Modifier.semantics {
                        contentDescription = "Search or ask"
                        customActions = listOf(
                            CustomAccessibilityAction("Home options") { vm.openSheet(Sheet.HomeMenu); true },
                        )
                    }
                )
                .pressable(
                    origin = if (look == SearchStyle.Bar || look == SearchStyle.LeftBar) TransformOrigin.Center else origin,
                ) {
                    pages.openWord = null
                    vm.openCommand()
                },
            contentAlignment = boxAlign,
        ) {
            if (look != null) SearchFace(look, boxAlign)
        }
        Spacer(Modifier.height(Space.s8))
    }
    if (look == SearchStyle.Icon) {
        MovableSearchIcon(
            spot = layout.searchSpot,
            room = searchRoom,
            railOnLeft = layout.align == HomeAlign.Right,
            onMove = vm::setSearchSpot,
            onHomeOptions = { vm.openSheet(Sheet.HomeMenu) },
        ) {
            pages.openWord = null
            vm.openCommand()
        }
    }
    }
}

/**
 * One page per child, stacked vertically. Pages are measured once and only placed while
 * any part of them shows, so a turn never recomposes and hidden words can't be touched.
 */
@Composable
private fun Pages(pages: HomePages, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(
        content = content,
        modifier = modifier.drawWithContent {
            // Words turn under the clock and command line. Sideways they may slide freely.
            clipRect(left = -size.width, right = size.width * 2f) { this@drawWithContent.drawContent() }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = width, minHeight = height)) }
        pages.travel = height.coerceAtLeast(1).toFloat()
        layout(width, height) {
            val reach = if (pages.reduced) 0.5f else 1f
            placeables.forEachIndexed { i, page ->
                val away = i - pages.position
                if (abs(away) < reach) {
                    page.placeWithLayer(0, if (pages.reduced) 0 else (away * height).roundToInt()) {
                        alpha = (1f - abs(i - pages.position) / reach).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }
}

private val DOT_STEP = 18.dp

/** Light Phone-style dots on the right edge: one per page, filled for the page you're on. */
@Composable
private fun PageDots(pages: HomePages, count: Int, modifier: Modifier) {
    val p = Light.palette
    Box(
        modifier
            .padding(end = 12.dp)
            .size(width = 8.dp, height = DOT_STEP * count)
            .semantics {
                contentDescription = "Page ${pages.anchor + 1} of $count"
                customActions = listOf(
                    CustomAccessibilityAction("Next page") { pages.settleTo(pages.anchor + 1); true },
                    CustomAccessibilityAction("Previous page") { pages.settleTo(pages.anchor - 1); true },
                )
            }
            .drawBehind {
                val step = size.height / count
                val line = 1.25.dp.toPx()
                val radius = size.width / 2f
                repeat(count) { i ->
                    val here = (1f - abs(i - pages.position)).coerceIn(0f, 1f)
                    val center = Offset(size.width / 2f, (i + 0.5f) * step)
                    drawCircle(p.inkFaint, radius - line / 2f, center, alpha = 1f - here, style = Stroke(line))
                    drawCircle(p.ink, radius, center, alpha = here)
                }
            },
    )
}

/** A home word. Swiped right, it slides away with the finger and its actions take its place. */
@Composable
private fun Word(
    vm: LightOsViewModel,
    pages: HomePages,
    index: Int,
    slot: HomeSlot,
    boxAlign: Alignment,
    origin: TransformOrigin,
    row: Dp,
    modifier: Modifier = Modifier,
) {
    val swipe = rememberLayerState()
    val slide = with(LocalDensity.current) { 96.dp.toPx() }
    val open = swipe.goal == 1f
    var actions by remember(slot) { mutableStateOf<List<WordAction>>(emptyList()) }

    SideEffect { swipe.travel = slide }
    LaunchedEffect(swipe.visible, slot) {
        if (swipe.visible) actions = vm.actionsFor(index, slot)
    }
    // Only one word shows its actions at a time.
    LaunchedEffect(open) {
        if (open) pages.openWord = index else if (pages.openWord == index) pages.openWord = null
    }
    LaunchedEffect(pages.openWord) {
        if (pages.openWord != index && swipe.goal == 1f) swipe.settleTo(0f)
    }
    LayerBack(swipe)

    val view = LocalView.current
    var bounds by remember { mutableStateOf<Rect?>(null) }

    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = row)
            .padding(vertical = Space.wordGap / 2)
            .draggable(
                orientation = Orientation.Horizontal,
                // LayerState opens on negative travel, and this opens to the right.
                state = rememberDraggableState { dx -> swipe.dragBy(-dx) },
                onDragStarted = {
                    swipe.grab()
                    if (pages.openWord != index) pages.openWord = null
                },
                onDragStopped = { v -> swipe.release(-v) },
            ),
        contentAlignment = boxAlign,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = row - Space.wordGap)
                .graphicsLayer {
                    alpha = (1f - swipe.progress * 1.8f).coerceIn(0f, 1f)
                    if (!swipe.reduced) translationX = swipe.progress * slide
                }
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Show actions") { swipe.settleTo(1f); true })
                }
                .pressable(
                    origin = origin,
                    enabled = !open,
                    onLongPress = { vm.openSheet(Sheet.Word(index)) },
                ) {
                    if (pages.openWord != null) {
                        // With another word's actions showing, a tap only puts them away.
                        pages.openWord = null
                    } else {
                        vm.launchSlot(slot, view, bounds?.toAndroid())
                    }
                },
            contentAlignment = boxAlign,
        ) {
            LText(
                slot.label,
                Light.type.word,
                maxLines = 1,
                modifier = Modifier
                    .movesWhen(boxAlign)
                    .wrapContentWidth()
                    .onGloballyPositioned { bounds = it.boundsInWindow() },
            )
        }
        if (swipe.visible) {
            ActionRow(
                // Clear of the edge index, whose touch strip reaches past the gutter.
                Modifier
                    .padding(horizontal = Space.s12)
                    .graphicsLayer {
                        alpha = ((swipe.progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        if (!swipe.reduced) translationX = (swipe.progress - 1f) * slide
                    },
            ) {
                actions.forEach { action ->
                    TextAction(action.label, style = Light.type.body) {
                        if (open) {
                            if (!action.leaves) pages.openWord = null
                            action.run()
                        }
                    }
                }
            }
        }
    }
}

/** A word's actions in one line. Each takes the width it needs; only the longest give way. */
@Composable
private fun ActionRow(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val wanted = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        val placeables = measurables.zip(shareWidth(wanted, constraints.maxWidth)) { action, width ->
            action.measure(constraints.copy(minWidth = 0, maxWidth = width, minHeight = 0))
        }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(placeables.sumOf { it.width }, height) {
            var x = 0
            placeables.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width
            }
        }
    }
}

@Composable
private fun Clock(
    layout: HomeLayoutConfig,
    horizontalAlign: Alignment.Horizontal,
    origin: TransformOrigin,
    onShowAlarms: () -> Unit,
    onShowToday: () -> Unit,
    onShowFocus: () -> Unit,
    focusMinutes: Int?,
    wrote: String? = null,
) {
    val p = Light.palette
    val t = Light.type
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Tick exactly on the minute boundary.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - (now % 60_000L) + 20L)
        }
    }

    val is24 = DateFormat.is24HourFormat(context)
    val locale = Locale.getDefault()
    val time = remember(now, is24) {
        DateFormat.format(if (is24) "H:mm" else "h:mm", Date(now)).toString()
    }
    val date = remember(now) {
        DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), Date(now)).toString()
    }

    Column(Modifier.movesWhen(horizontalAlign), horizontalAlignment = horizontalAlign) {
        if (layout.showClock) {
            TimeText(
                time, t.clock, airy = true,
                modifier = Modifier.movesWhen(horizontalAlign).pressable(origin = origin, onClick = onShowAlarms),
            )
        }
        if (layout.showDate) {
            LText(
                date, t.caption, color = p.inkSoft, maxLines = 1,
                modifier = Modifier
                    .movesWhen(horizontalAlign)
                    .padding(top = if (layout.showClock) Space.s4 else 0.dp)
                    // 48dp with the space below. A running Focus shares that space.
                    .reach(above = Space.s12, below = if (focusMinutes == null && wrote == null) 20.dp else Space.s4) {
                        Modifier.pressable(origin = origin, onClick = onShowToday)
                    },
            )
        }
        if (focusMinutes != null) {
            LText(
                "Focus · $focusMinutes min left", t.captionCount, color = p.signal, maxLines = 1,
                modifier = Modifier
                    .movesWhen(horizontalAlign)
                    .padding(top = if (layout.showClock || layout.showDate) Space.s8 else 0.dp)
                    .reach(above = Space.s4, below = 28.dp) {
                        Modifier.pressable(origin = origin, onClick = onShowFocus)
                    },
            )
        } else if (wrote != null) {
            LText(
                wrote, t.caption, color = p.inkSoft, maxLines = 1,
                modifier = Modifier
                    .movesWhen(horizontalAlign)
                    .padding(top = if (layout.showClock || layout.showDate) Space.s8 else 0.dp)
                    .reach(above = Space.s4, below = 28.dp) {
                        Modifier.pressable(origin = origin, onClick = onShowToday)
                    },
            )
        }
    }
}

/**
 * Makes [tap]'s area taller without moving anything. It reaches into empty space: words
 * come later, so where one is there, the word gets the touch.
 */
private fun Modifier.reach(above: Dp, below: Dp, tap: @Composable () -> Modifier): Modifier = composed {
    layout { measurable, constraints ->
        val up = above.roundToPx()
        val placeable = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
        layout(placeable.width, (placeable.height - up - below.roundToPx()).coerceAtLeast(0)) {
            placeable.place(0, -up)
        }
    }.then(tap()).padding(top = above, bottom = below)
}

/** Pull down on home → the system notification shade (needs EXPAND_STATUS_BAR). */
@SuppressLint("WrongConstant")
fun expandNotificationShade(context: Context) {
    runCatching {
        val service = context.getSystemService("statusbar")
        Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
    }
}
