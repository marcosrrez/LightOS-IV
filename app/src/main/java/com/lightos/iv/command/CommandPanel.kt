package com.lightos.iv.command

import androidx.compose.runtime.snapshotFlow
import com.lightos.iv.design.LayerHost
import com.lightos.iv.design.LayerState
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.agent.AgentEvent
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.PressStyle
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.pressable
import com.lightos.iv.design.rememberHaptics
import com.lightos.iv.home.toAndroid

/** Something to try before typing. [fill] goes into the field; with [example], it runs. */
internal class Starter(val label: String, val detail: String, val fill: String = label, val example: String = "")

/** Each teaches one thing the command line does. Tapping one only fills the field. */
internal val STARTERS = listOf(
    Starter("Focus 25", "Start a 25-minute timer"),
    Starter("84 / 4", "Work out a sum"),
)

private const val MAX_ROWS = 5

/** Longer than a name is a question or a note: it steps down so more of it fits. */
private const val NAME_LENGTH = 16

/**
 * "Search or ask". What the owner types is set like a home word, and the rest of the best
 * match, or a sum's result, completes it faintly. The instant layer ([Resolver]) answers on
 * every keystroke; matches stack up from the field, the best one nearest the thumb. Enter
 * runs it. Requests that need reasoning go to the assistant, whose conversation reads above.
 */
@Composable
fun CommandPanel(vm: LightOsViewModel, state: LayerState) {
    val open by vm.commandOpen.collectAsState()
    LayerHost(
        item = if (open) Unit else null,
        state = state,
        color = Light.palette.raised,
        onDismiss = vm::closeCommand,
    ) { PanelContent(vm, state) }
}

@Composable
private fun PanelContent(vm: LightOsViewModel, state: LayerState) {
    val p = Light.palette
    val t = Light.type
    val apps by vm.apps.collectAsState()
    val slots by vm.slots.collectAsState()
    val names = remember(slots, apps) { AppSearch.homeNames(slots, apps) }
    val cfg by vm.agentConfig.collectAsState()
    val events by vm.events.collectAsState()
    val thinking by vm.thinking.collectAsState()
    val view = LocalView.current
    val haptics = rememberHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var field by remember { mutableStateOf(TextFieldValue()) }
    val input = field.text
    val suggestions = remember(input, apps, names, cfg) {
        Completion.rows(Resolver.resolve(input, apps, cfg.isReady, names), MAX_ROWS)
    }
    val talking = events.isNotEmpty() || thinking
    val bounds = remember { mutableMapOf<Int, Rect>() }

    LaunchedEffect(Unit) {
        snapshotFlow { state.visible }.first { it }
        focusRequester.requestFocus()
        keyboard?.show()
    }

    fun run(index: Int) {
        val s = suggestions.getOrNull(index) ?: return
        if (s is Suggestion.OpenApp) haptics.commit()
        vm.run(s, view, bounds[index]?.toAndroid())
        if (s is Suggestion.Ask || s is Suggestion.Calculate) field = TextFieldValue()
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding(),
    ) {
        if (talking) {
            Row(
                Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.s12, top = Space.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LText("Assistant", t.label, color = p.inkSoft, modifier = Modifier.weight(1f))
                if (thinking) TextAction("Stop", color = p.inkSoft) { vm.stopAsking() }
                else TextAction("Clear", color = p.inkSoft) { vm.resetConversation() }
            }

            // Conversation (newest at the bottom, nearest the input).
            val convo = rememberLazyListState()
            LaunchedEffect(events.size, thinking) {
                val last = events.size + (if (thinking) 1 else 0) - 1
                if (last >= 0) convo.animateScrollToItem(last)
            }
            LazyColumn(
                state = convo,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Space.s12, Alignment.Bottom),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.gutter, vertical = Space.s16),
            ) {
                items(events.size) { i -> EventLine(events[i]) }
                if (thinking) item { Thinking() }
            }
        } else {
            // Nothing to read yet: the empty space puts the panel away.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(state) { detectTapGestures { state.dismiss() } },
            )
        }

        // Matches stack up from the field: the best is nearest the thumb.
        if (input.isNotBlank()) {
            suggestions.indices.reversed().forEach { i ->
                SuggestionRow(
                    title = suggestions[i].title,
                    detail = suggestions[i].detail,
                    primary = i == 0,
                    onBounds = { bounds[i] = it },
                    onClick = { run(i) },
                )
            }
        } else if (!talking) {
            STARTERS.forEach { starter ->
                SuggestionRow(title = starter.label, detail = starter.detail, primary = false) {
                    field = TextFieldValue(starter.fill, TextRange(starter.fill.length))
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.s12, top = Space.s8, bottom = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CommandField(
                value = field,
                onValueChange = { field = it },
                completion = Completion.of(input, suggestions.firstOrNull()),
                onSubmit = { run(0) },
                focusRequester = focusRequester,
                modifier = Modifier.weight(1f).padding(end = Space.s12),
            )
            if (input.isEmpty()) TextAction("Close", color = p.inkSoft) { state.dismiss() }
        }
    }
}

/** No box and no rule: the owner's text, set like a home word, with its [completion] after it. */
@Composable
private fun CommandField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    completion: String,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val p = Light.palette
    val t = Light.type
    val text = value.text
    val style = if (text.length > NAME_LENGTH) t.title else t.word
    // Set in layout and read in draw, so a completion that doesn't fit never shows.
    var fits by remember { mutableStateOf(false) }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.focusRequester(focusRequester),
        textStyle = style.merge(TextStyle(color = p.ink)),
        cursorBrush = SolidColor(p.ink),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onAny = { onSubmit() }),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().heightIn(min = Space.row), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) LText(
                        "Search or ask", style, color = p.inkFaint, maxLines = 1,
                        // Clear of the cursor, which would otherwise cut through the S.
                        modifier = Modifier.padding(start = Space.s4),
                    )
                if (completion.isNotEmpty() && value.selection.end == text.length) {
                    // The owner's text is laid out again, unseen, so the rest starts where it ends.
                    BasicText(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.Transparent)) { append(text) }
                            withStyle(SpanStyle(color = p.inkFaint)) { append(completion) }
                        },
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        onTextLayout = { fits = !it.hasVisualOverflow },
                        // Read aloud from its row above, not twice.
                        modifier = Modifier
                            .clearAndSetSemantics { }
                            .drawWithContent {
                                // Starts just past the cursor, which would otherwise cover its first letter.
                                if (fits) translate(left = 2.dp.toPx()) { this@drawWithContent.drawContent() }
                            },
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun SuggestionRow(
    title: String,
    detail: String?,
    primary: Boolean,
    onBounds: (Rect) -> Unit = {},
    onClick: () -> Unit,
) {
    val p = Light.palette
    val t = Light.type
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .pressable(PressStyle.Overlay, onClick = onClick)
            .padding(horizontal = Space.gutter)
            .onGloballyPositioned { onBounds(it.boundsInWindow()) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            LText(title, t.title, color = if (primary) p.ink else p.inkSoft, maxLines = 1)
            detail?.let { LText(it, t.caption, color = p.inkFaint, maxLines = 1) }
        }
    }
}

@Composable
private fun EventLine(ev: AgentEvent) {
    val p = Light.palette
    val t = Light.type
    when (ev.kind) {
        AgentEvent.Kind.Thought -> LText(ev.text, t.body, color = p.inkSoft)
        AgentEvent.Kind.Tool -> LText("↳ ${ev.text}", t.caption, color = p.inkFaint)
        AgentEvent.Kind.Result -> Unit
        AgentEvent.Kind.Answer -> LText(ev.text, t.body)
        AgentEvent.Kind.Error -> LText(ev.text, t.caption, color = p.danger)
    }
}

@Composable
private fun Thinking() {
    val p = Light.palette
    val pulse = rememberInfiniteTransition(label = "thinking")
    val a by pulse.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).graphicsLayer { alpha = a }.background(p.signal, CircleShape))
        Spacer(Modifier.size(Space.s8))
        LText("Thinking", Light.type.caption, color = p.inkSoft)
    }
}
