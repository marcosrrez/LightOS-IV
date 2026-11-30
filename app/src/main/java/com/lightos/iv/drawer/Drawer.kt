package com.lightos.iv.drawer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.Sheet
import com.lightos.iv.command.AppIndex
import com.lightos.iv.command.IndexEntry
import com.lightos.iv.design.LText
import com.lightos.iv.design.LayerState
import com.lightos.iv.design.LayerSurface
import com.lightos.iv.design.Light
import com.lightos.iv.design.PressStyle
import com.lightos.iv.design.Space
import com.lightos.iv.design.Surface
import com.lightos.iv.design.pressable
import com.lightos.iv.design.rememberHaptics
import com.lightos.iv.home.toAndroid

sealed interface DrawerItem {
    data class Header(val letter: Char) : DrawerItem
    data class Entry(val entry: IndexEntry) : DrawerItem
}

/** The index flattened for the list, with the row where each letter starts. */
class DrawerItems(index: AppIndex) {
    val items: List<DrawerItem>
    val headerAt: Map<Char, Int>

    init {
        val rows = ArrayList<DrawerItem>()
        val at = HashMap<Char, Int>()
        index.groups.forEach { (letter, entries) ->
            at[letter] = rows.size
            rows += DrawerItem.Header(letter)
            entries.forEach { rows += DrawerItem.Entry(it) }
        }
        items = rows
        headerAt = at
    }
}

/**
 * Every app and tool. Search is the same "Search or ask" line as on home, in the same
 * place. [contentAlpha] lets the edge index clear the list while the thumb is on it.
 */
@Composable
fun Drawer(
    vm: LightOsViewModel,
    state: LayerState,
    listState: LazyListState,
    rows: DrawerItems,
    railOnLeft: Boolean,
    searchAlignment: Alignment,
    contentAlpha: () -> Float,
) {
    val p = Light.palette
    val color = if (p.surface == Surface.Glass) Color.Black.copy(alpha = 0.62f) else p.ground

    LayerSurface(state, color, contentAlpha) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = Space.s16, bottom = Space.s24),
            ) {
                items(
                    rows.items.size,
                    key = { i ->
                        when (val item = rows.items[i]) {
                            is DrawerItem.Header -> "header:${item.letter}"
                            is DrawerItem.Entry -> item.entry.key
                        }
                    },
                    contentType = { i -> rows.items[i] is DrawerItem.Header },
                ) { i ->
                    when (val item = rows.items[i]) {
                        is DrawerItem.Header -> LText(
                            item.letter.toString(), Light.type.caption, color = p.inkFaint,
                            modifier = Modifier.padding(
                                start = if (railOnLeft) 56.dp else Space.gutter,
                                top = Space.s16, bottom = Space.s4,
                            ),
                        )
                        is DrawerItem.Entry -> EntryRow(
                            entry = item.entry,
                            vm = vm,
                            style = Light.type.item,
                            alignment = Alignment.CenterStart,
                            start = if (railOnLeft) 56.dp else Space.gutter,
                            end = if (railOnLeft) Space.gutter else 56.dp,
                        )
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Space.row)
                    .pressable { vm.openCommand() }
                    .padding(horizontal = Space.gutter),
                contentAlignment = searchAlignment,
            ) { LText("Search or ask", Light.type.body, color = p.inkFaint, maxLines = 1) }
            Spacer(Modifier.height(Space.s8))
        }
    }
}

/** One app or tool, shared by the drawer and the edge index. */
@Composable
fun EntryRow(
    entry: IndexEntry,
    vm: LightOsViewModel,
    style: TextStyle,
    alignment: Alignment,
    start: Dp,
    end: Dp,
    onOpenTool: () -> Unit = {},
) {
    val haptics = rememberHaptics()
    val view = LocalView.current
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val onHold: (() -> Unit)? = (entry as? IndexEntry.App)?.let { e -> { vm.openSheet(Sheet.AppMenu(e.app)) } }

    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .pressable(style = PressStyle.Overlay, onLongPress = onHold) {
                when (entry) {
                    is IndexEntry.App -> {
                        haptics.commit()
                        vm.launch(entry.app, view, bounds?.toAndroid())
                    }
                    is IndexEntry.Tool -> {
                        onOpenTool()
                        vm.openTool(entry.tool)
                    }
                }
            }
            .padding(start = start, end = end),
        contentAlignment = alignment,
    ) {
        LText(
            entry.label, style, maxLines = 1,
            modifier = Modifier.wrapContentWidth().onGloballyPositioned { bounds = it.boundsInWindow() },
        )
    }
}
