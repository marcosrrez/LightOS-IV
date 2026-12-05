package com.lightos.iv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import com.lightos.iv.command.CommandPanel
import com.lightos.iv.reader.ReaderScreen
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.design.LayerHost
import com.lightos.iv.design.Light
import com.lightos.iv.design.Space
import com.lightos.iv.design.Whisper
import com.lightos.iv.design.rememberHaptics
import com.lightos.iv.design.rememberLayerState
import com.lightos.iv.drawer.rememberIndexState
import com.lightos.iv.home.ConfirmSheet
import com.lightos.iv.home.HomeLayer
import com.lightos.iv.home.rememberHomePages
import com.lightos.iv.home.SheetLayer
import com.lightos.iv.settings.SettingsScreen
import com.lightos.iv.tools.FocusScreen
import com.lightos.iv.tools.NotesScreen
import com.lightos.iv.tools.TodayScreen

/**
 * Layer order, bottom to top: home, drawer, edge index, tool, command panel, reader, sheet,
 * confirm, pause, whisper. Back handlers register in the same order, so back always closes the
 * topmost open layer, and does nothing on bare home.
 */
@Composable
fun LightOsRoot(vm: LightOsViewModel) {
    val screen by vm.screen.collectAsState()
    val pauseRequest by vm.pause.collectAsState()
    val whisper by vm.whisper.collectAsState()
    val layout by vm.homeLayout.collectAsState()
    val commandOpen by vm.commandOpen.collectAsState()
    // Tools read from the left whatever home does, and so does what's said over them.
    val whisperAlign = if (screen != Screen.Home || commandOpen) TextAlign.Start else when (layout.align) {
        HomeAlign.Left -> TextAlign.Start
        HomeAlign.Center -> TextAlign.Center
        HomeAlign.Right -> TextAlign.End
    }
    // Messages stay clear of the keyboard, and of Search's field and matches.
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    // A sheet's words, above all what a delete can't undo, are never covered.
    val sheet by vm.sheet.collectAsState()
    val confirm by vm.confirm.collectAsState()
    val above = sheet != null || confirm != null || pauseRequest != null
    var sheetCover by remember { mutableStateOf({ 0f }) }
    var confirmCover by remember { mutableStateOf({ 0f }) }
    var searchHeight by remember { mutableIntStateOf(0) }
    val whisperLift = when {
        commandOpen -> with(density) { searchHeight.toDp() }
        typing -> Space.s8
        else -> Space.row + Space.s24
    }

    val drawer = rememberLayerState()
    val tool = rememberLayerState()
    val reader = rememberLayerState()
    val reading by vm.reading.collectAsState()
    val command = rememberLayerState()
    val pause = rememberLayerState()
    val index = rememberIndexState()
    val pages = rememberHomePages()

    LaunchedEffect(vm) {
        vm.homeSignals.collect { signal ->
            when (signal) {
                HomeSignal.GoHome -> {
                    index.dismiss()
                    drawer.settleTo(0f)
                    pages.openWord = null
                    pages.settleTo(0)
                }
                HomeSignal.Reset -> {
                    index.reset()
                    drawer.reset()
                    pages.reset()
                    if (vm.screen.value == Screen.Home) tool.reset()
                    if (!vm.commandOpen.value) command.reset()
                    if (vm.pause.value == null) pause.reset()
                }
            }
        }
    }

    val haptics = rememberHaptics()
    LaunchedEffect(vm) {
        vm.feels.collect { feel ->
            when (feel) {
                Feel.Commit -> haptics.commit()
                Feel.Reject -> haptics.reject()
            }
        }
    }

    BackHandler(enabled = true) { }

    // The window shows the wallpaper. Every surface paints its ground over it: solid ones
    // cover it completely, and Glass dims it.
    Box(Modifier.fillMaxSize().background(Light.palette.ground)) {
        // A light scrim leaves dark words nearly as strong as the sheet's, so they fade too.
        val fades = Light.palette.isLight
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = if (fades) 1f - 0.4f * maxOf(sheetCover(), confirmCover()) else 1f
            },
        ) {
            HomeLayer(vm, drawer, index, pages, cover = { maxOf(tool.progress, command.progress, pause.progress) })

            LayerHost(
                item = screen.takeIf { it != Screen.Home },
                state = tool,
                color = Light.palette.ground,
                onDismiss = vm::popScreen,
                instant = vm::takeOpenInstantly,
            ) { shown ->
                when (shown) {
                    Screen.Notes -> NotesScreen(vm, tool)
                    Screen.Focus -> FocusScreen(vm)
                    Screen.Today -> TodayScreen(vm, tool)
                    Screen.Settings -> SettingsScreen(vm)
                    Screen.Protocol -> com.lightos.iv.protocol.ProtocolScreen(vm)
                    Screen.Home -> Unit
                }
            }

            CommandPanel(vm, command, onFieldHeight = { searchHeight = it })

            // A web result, read as words over the results it came from. Back returns to them.
            LayerHost(item = reading, state = reader, color = Light.palette.ground, onDismiss = vm::closeReading) { r ->
                ReaderScreen(
                    r,
                    onBrowser = vm::readInBrowser,
                    onClose = vm::closeReading,
                    onElsewhere = vm::readElsewhere,
                    onRead = vm::read,
                )
            }
        }
        SheetLayer(vm, onCover = { sheetCover = it })
        ConfirmSheet(vm, onCover = { confirmCover = it })

        // Raised is solid on every surface, so nothing behind shows through, even on Glass.
        LayerHost(item = pauseRequest, state = pause, color = Light.palette.raised, onDismiss = vm::dismissPause) { request ->
            PauseScreen(request.name, onNotNow = { vm.goHome(instant = false) }, onOpen = { vm.openPaused(request) })
        }

        Whisper(
            text = whisper?.text,
            id = whisper?.id ?: 0L,
            textAlign = whisperAlign,
            // Over a tool's text it's raised, so it doesn't read as part of the list. Glass's
            // ground is clear, so there it's always raised.
            color = Light.palette.run { if (above || commandOpen || screen != Screen.Home || ground.alpha < 1f) raised else ground },
            onDismiss = whisper?.onAction?.let { act -> { act(); vm.dismissWhisper() } }
                ?: if (whisper?.stays == true) vm::dismissWhisper else null,
            action = whisper?.action ?: "Dismiss",
            modifier = Modifier
                .align(if (above) Alignment.TopCenter else Alignment.BottomCenter)
                .windowInsetsPadding(if (above) WindowInsets.statusBars else WindowInsets.navigationBars.union(ime))
                // The strip reaches past its words, which keep to the margin.
                .padding(horizontal = (if (screen != Screen.Home) Space.gutterTool else Space.gutter) - Space.s12)
                .padding(top = if (above) Space.s8 else 0.dp, bottom = if (above) 0.dp else whisperLift),
        )
    }
}
