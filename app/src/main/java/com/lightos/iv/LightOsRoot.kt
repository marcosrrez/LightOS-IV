package com.lightos.iv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lightos.iv.command.CommandPanel
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.design.LayerHost
import com.lightos.iv.design.Light
import com.lightos.iv.design.Space
import com.lightos.iv.design.Whisper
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
 * Layer order, bottom to top: home, drawer, edge index, tool, command panel, sheet,
 * confirm, pause, whisper. Back handlers register in the same order, so back always closes the
 * topmost open layer, and does nothing on bare home.
 */
@Composable
fun LightOsRoot(vm: LightOsViewModel) {
    val screen by vm.screen.collectAsState()
    val pauseRequest by vm.pause.collectAsState()
    val whisper by vm.whisper.collectAsState()
    val layout by vm.homeLayout.collectAsState()
    // Tools read from the left whatever home does, and so does what's said over them.
    val whisperAlign = if (screen != Screen.Home) Alignment.BottomStart else when (layout.align) {
        HomeAlign.Left -> Alignment.BottomStart
        HomeAlign.Center -> Alignment.BottomCenter
        HomeAlign.Right -> Alignment.BottomEnd
    }

    val drawer = rememberLayerState()
    val tool = rememberLayerState()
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

    BackHandler(enabled = true) { }

    // The window shows the wallpaper. Every surface paints its ground over it: solid ones
    // cover it completely, and Glass dims it.
    Box(Modifier.fillMaxSize().background(Light.palette.ground)) {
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
                Screen.Home -> Unit
            }
        }

        CommandPanel(vm, command)
        SheetLayer(vm)
        ConfirmSheet(vm)

        // Raised is solid on every surface, so nothing behind shows through, even on Glass.
        LayerHost(item = pauseRequest, state = pause, color = Light.palette.raised, onDismiss = vm::dismissPause) { request ->
            PauseScreen(request.name, onNotNow = { vm.goHome(instant = false) }, onOpen = { vm.openPaused(request) })
        }

        Whisper(
            text = whisper?.text,
            modifier = Modifier
                .align(whisperAlign)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = Space.gutter)
                .padding(bottom = Space.row + Space.s24),
        )
    }
}
