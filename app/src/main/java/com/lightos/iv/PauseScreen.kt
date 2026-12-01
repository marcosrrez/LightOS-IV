package com.lightos.iv

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Shapes
import com.lightos.iv.design.Space
import com.lightos.iv.design.pressable
import com.lightos.iv.design.rememberHaptics

/**
 * Between the owner and an app they chose to pause. Both answers are here at once and look
 * the same: no wait, no reason to give, and nothing is counted.
 */
@Composable
fun PauseScreen(name: String, onNotNow: () -> Unit, onOpen: () -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val haptics = rememberHaptics()
    LaunchedEffect(Unit) {
        focus.clearFocus()
        keyboard?.hide()
    }
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = Space.gutterTool),
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            LText("Open $name?", Light.type.display, modifier = Modifier.semantics { heading() })
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = Space.s16),
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            Choice("Not now", Modifier.weight(1f), onNotNow)
            Choice("Open", Modifier.weight(1f)) {
                haptics.commit()
                onOpen()
            }
        }
    }
}

@Composable
private fun Choice(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = Space.row)
            .pressable(onClick = onClick)
            .border(Space.s4 / 4, Light.palette.inkFaint, Shapes.pill)
            .padding(Space.s12),
        contentAlignment = Alignment.Center,
    ) { LText(text, Light.type.body, maxLines = 1) }
}
