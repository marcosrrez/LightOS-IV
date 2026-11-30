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
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.Screen
import com.lightos.iv.Sheet
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.data.HomeLayoutConfig
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.drawer.Drawer
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Space
import com.lightos.iv.design.pressable
import com.lightos.iv.design.rememberHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import java.util.Locale

/** Window-space bounds → android.graphics.Rect for the clip-reveal launch animation. */
fun Rect.toAndroid() = android.graphics.Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

/**
 * Home, the drawer and the edge index as one surface. A single upward swipe lifts the
 * drawer and, once it's open, carries on into the list. [cover] is how far any layer
 * above home has risen, so home recedes behind all of them in the same way.
 */
@Composable
fun HomeLayer(vm: LightOsViewModel, drawer: LayerState, index: IndexState, cover: () -> Float) {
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
        if (rest > 0f && drawer.progress == 0f) {
            downPull += rest
            return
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
                    downPull = 0f
                },
                onDragStopped = { v ->
                    val pulled = downPull
                    downPull = 0f
                    when {
                        drawer.progress == 0f && pulled > 0f && (pulled > shadePull || v > drawer.flick) -> {
                            drawer.settleTo(0f)
                            expandNotificationShade(context)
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
                detectTapGestures(onLongPress = { vm.openSheet(Sheet.HomeMenu) })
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
        HomeContent(vm)
    }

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
        onLetter = { letter ->
            // In the drawer, the list waits at the same letter behind the matches.
            if (drawer.goal == 1f) items.headerAt[letter]?.let { row -> scope.launch { list.scrollToItem(row) } }
        },
    )
}

@Composable
private fun HomeContent(vm: LightOsViewModel) {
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

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = Space.gutter),
        horizontalAlignment = horizontalAlign,
    ) {
        val hasHeader = layout.showClock || layout.showDate || (layout.showFocus && focus.running)
        if (hasHeader) {
            Spacer(Modifier.height(Space.s24))
            Clock(
                layout = layout,
                horizontalAlign = horizontalAlign,
                origin = origin,
                onShowFocus = { vm.open(Screen.Focus) },
                focusMinutes = if (layout.showFocus && focus.running) focus.remainingMinutes else null,
            )
        }

        Spacer(Modifier.weight(layout.placement.topWeight))

        slots.forEachIndexed { index, slot ->
            Word(
                slot = slot,
                boxAlign = boxAlign,
                origin = origin,
                onOpen = { view, bounds -> vm.launchSlot(slot, view, bounds) },
                onHold = { vm.openSheet(Sheet.Word(index)) },
            )
        }
        if (slots.isEmpty()) {
            LText("Long-press here to choose your words.", t.body, color = p.inkFaint)
        }

        Spacer(Modifier.weight(layout.placement.bottomWeight))

        // The command line. Quiet until touched. Even when hidden, tapping the bottom row opens Search or ask.
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Space.row)
                .pressable(origin = origin) { vm.openCommand() },
            contentAlignment = boxAlign,
        ) {
            if (layout.showSearch) {
                LText("Search or ask", t.body, color = p.inkFaint, maxLines = 1)
            }
        }
        Spacer(Modifier.height(Space.s8))
    }
}

@Composable
private fun Word(
    slot: HomeSlot,
    boxAlign: Alignment,
    origin: TransformOrigin,
    onOpen: (android.view.View, android.graphics.Rect?) -> Unit,
    onHold: () -> Unit,
) {
    val view = LocalView.current
    val haptics = rememberHaptics()
    var bounds by remember { mutableStateOf<Rect?>(null) }

    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .padding(vertical = Space.wordGap / 2)
            .pressable(origin = origin, onLongPress = onHold) {
                haptics.commit()
                onOpen(view, bounds?.toAndroid())
            },
        contentAlignment = boxAlign,
    ) {
        LText(
            slot.label,
            Light.type.word,
            maxLines = 1,
            modifier = Modifier
                .wrapContentWidth()
                .onGloballyPositioned { bounds = it.boundsInWindow() },
        )
    }
}

@Composable
private fun Clock(
    layout: HomeLayoutConfig,
    horizontalAlign: Alignment.Horizontal,
    origin: TransformOrigin,
    onShowFocus: () -> Unit,
    focusMinutes: Int?,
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

    Column(horizontalAlignment = horizontalAlign) {
        if (layout.showClock) {
            LText(
                time, t.clock, maxLines = 1,
                modifier = Modifier.pressable(origin = origin) { openClock(context) },
            )
        }
        if (layout.showDate) {
            LText(
                date, t.caption, color = p.inkSoft, maxLines = 1,
                modifier = Modifier
                    .padding(top = if (layout.showClock) Space.s4 else 0.dp)
                    .pressable(origin = origin) { openCalendar(context) },
            )
        }
        if (focusMinutes != null) {
            LText(
                "Focus · $focusMinutes min left", t.caption, color = p.signal, maxLines = 1,
                modifier = Modifier
                    .padding(top = if (layout.showClock || layout.showDate) Space.s8 else 0.dp)
                    .pressable(origin = origin, onClick = onShowFocus),
            )
        }
    }
}

private fun openClock(context: Context) {
    runCatching {
        context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openCalendar(context: Context) {
    runCatching {
        val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
            .appendPath(System.currentTimeMillis().toString()).build()
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Pull down on home → the system notification shade (needs EXPAND_STATUS_BAR). */
@SuppressLint("WrongConstant")
fun expandNotificationShade(context: Context) {
    runCatching {
        val service = context.getSystemService("statusbar")
        Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
    }
}
