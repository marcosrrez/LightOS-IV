@file:OptIn(ExperimentalFoundationApi::class)

package com.lightos.iv.design

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------------------
// Text
// ---------------------------------------------------------------------------------------

/** All text goes through here so the surface's text shadow (Glass) is applied uniformly. */
@Composable
fun LText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Light.palette.ink,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) = LText(AnnotatedString(text), style, modifier, color, maxLines, overflow)

@Composable
fun LText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Light.palette.ink,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val density = LocalDensity.current.density
    val shadow = Light.palette.textShadow?.let { it.copy(offset = it.offset * density, blurRadius = it.blurRadius * density) }
    BasicText(
        text = text,
        modifier = modifier,
        style = style.merge(TextStyle(color = color, shadow = shadow)),
        maxLines = maxLines,
        overflow = overflow,
    )
}

// ---------------------------------------------------------------------------------------
// Press feedback (DESIGN.md §5): scale + dim, or a full-width overlay for rows. No ripple.
// ---------------------------------------------------------------------------------------

enum class PressStyle { Scale, Overlay }

fun Modifier.pressable(
    style: PressStyle = PressStyle.Scale,
    origin: TransformOrigin = TransformOrigin.Center,
    enabled: Boolean = true,
    onLongPress: (() -> Unit)? = null,
    role: Role? = Role.Button,
    /** What a tap does, for screen readers, when the words don't say. */
    clickLabel: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = Light.reduceMotion
    val haptics = rememberHaptics()
    val progress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) tween(60) else Motion.snap(reduced),
        label = "press",
    )
    val pressColor = Light.palette.press
    val base = when (style) {
        PressStyle.Scale -> Modifier.graphicsLayer {
            val s = if (reduced) 1f else 1f - 0.03f * progress
            scaleX = s; scaleY = s
            alpha = 1f - 0.36f * progress
            transformOrigin = origin
        }
        PressStyle.Overlay -> Modifier.background(pressColor.copy(alpha = pressColor.alpha * progress))
    }
    base.combinedClickable(
        interactionSource = interaction,
        indication = null,
        enabled = enabled,
        role = role,
        onClickLabel = clickLabel,
        onLongClick = onLongPress?.let { lp -> { haptics.hold(); lp() } },
        onClick = onClick,
    )
}

// ---------------------------------------------------------------------------------------
// Rows & actions
// ---------------------------------------------------------------------------------------

@Composable
fun Rule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Light.palette.rule))
}

/**
 * A list row: `item` title, optional caption, optional trailing text. 56dp minimum. With
 * [onTrailing], the trailing text is its own action, apart from the row's. With [checked],
 * the row is a switch, and screen readers say whether it's on. Off is never drawn like
 * unavailable: only a row that isn't [enabled] is faint.
 */
@Composable
fun LRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    trailing: String? = null,
    trailingColor: Color = Light.palette.inkSoft,
    titleLines: Int = 2,
    checked: Boolean? = null,
    enabled: Boolean = true,
    titleColor: Color = Light.palette.ink,
    horizontalPadding: androidx.compose.ui.unit.Dp = Space.gutterTool,
    onLongPress: (() -> Unit)? = null,
    onTrailing: (() -> Unit)? = null,
    clickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = Light.palette
    val t = Light.type
    val clickMod = if (!enabled) Modifier.semantics(mergeDescendants = true) { disabled() } else if (onClick != null) {
        Modifier
            .then(if (checked != null) Modifier.semantics { toggleableState = ToggleableState(checked) } else Modifier)
            .pressable(
                PressStyle.Overlay,
                onLongPress = onLongPress,
                role = if (checked != null) Role.Switch else Role.Button,
                clickLabel = clickLabel,
                onClick = onClick,
            )
    } else Modifier
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .then(clickMod)
            // An action brings its own padding, so its text still ends at the margin.
            .padding(
                start = horizontalPadding,
                end = if (onTrailing != null) horizontalPadding - Space.s12 else horizontalPadding,
            )
            .padding(vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val words = @Composable {
            Column {
                LText(title, t.item, color = if (enabled) titleColor else p.inkFaint, maxLines = titleLines)
                // Never cut short: at large text sizes the end is often the part that matters.
                if (detail != null) LText(detail, t.caption, color = p.inkSoft)
            }
        }
        when {
            trailing == null -> Box(Modifier.weight(1f)) { words() }
            onTrailing != null -> BesideOrBelow(Modifier.weight(1f), gap = 0.dp, inset = Space.s12, words) {
                TextAction(trailing, onClick = onTrailing)
            }
            else -> BesideOrBelow(Modifier.weight(1f), gap = Space.s16, inset = 0.dp, words) {
                if (checked == null) LText(trailing, t.label, color = trailingColor, maxLines = 1)
                else AnimatedContent(
                    trailing,
                    transitionSpec = { fadeIn(Motion.fadeFast()) togetherWith fadeOut(Motion.fadeFast()) using null },
                    contentAlignment = Alignment.CenterEnd,
                    label = "state",
                ) { LText(it, t.label, color = trailingColor, maxLines = 1) }
            }
        }
    }
}

/** How far something has turned on, 0 to 1. A spring can pass either end a little. */
@Composable
fun onAmount(on: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (on) 1f else 0f,
    animationSpec = if (Light.reduceMotion) Motion.fadeFast() else Motion.snap(),
    label = "on",
)

/** Opens downward from the row that shows it. With motion reduced, it only fades. */
@Composable
fun Expand(open: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val reduced = Light.reduceMotion
    AnimatedVisibility(
        visible = open,
        enter = if (reduced) fadeIn(Motion.fadeFast())
        else expandVertically(Motion.move(), expandFrom = Alignment.Top) + fadeIn(Motion.fadeBase()),
        exit = if (reduced) fadeOut(Motion.fadeFast())
        else shrinkVertically(Motion.move(), shrinkTowards = Alignment.Top) + fadeOut(Motion.fadeFast()),
    ) { Column(content = content) }
}

/**
 * [state] sits beside [words], or on its own line when that would leave them under 60% of
 * the width. [inset] is padding inside [state], so below, its text still lines up.
 */
@Composable
private fun BesideOrBelow(
    modifier: Modifier,
    gap: Dp,
    inset: Dp,
    words: @Composable () -> Unit,
    state: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box { words() }
            Box { state() }
        },
        modifier = modifier,
    ) { (wordsPart, statePart), constraints ->
        val width = constraints.maxWidth
        val end = statePart.measure(Constraints(maxWidth = width))
        val left = width - end.width - gap.roundToPx()
        val below = left < width * 0.6f
        val start = wordsPart.measure(Constraints(maxWidth = if (below) width else left))
        val between = Space.s4.roundToPx()
        val height = if (below) start.height + between + end.height else maxOf(start.height, end.height)
        layout(width, height) {
            if (below) {
                start.placeRelative(0, 0)
                end.placeRelative(-inset.roundToPx(), start.height + between)
            } else {
                start.placeRelative(0, (height - start.height) / 2)
                end.placeRelative(width - end.width, (height - end.height) / 2)
            }
        }
    }
}

/** Text action: a verb in ink, `label` unless it stands in for a larger word. */
@Composable
fun TextAction(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Light.palette.ink,
    style: TextStyle = Light.type.label,
    onClick: () -> Unit,
) {
    Box(
        modifier.heightIn(min = Space.action).pressable(onClick = onClick).padding(horizontal = Space.s12),
        contentAlignment = Alignment.Center,
    ) { LText(text, style, color = color, maxLines = 1) }
}

/** The one filled action per sheet: ink pill, ground text. */
@Composable
fun PrimaryAction(text: String, modifier: Modifier = Modifier, color: Color = Light.palette.ink, onClick: () -> Unit) {
    val p = Light.palette
    Box(
        modifier
            .heightIn(min = Space.action)
            .pressable(onClick = onClick)
            .background(color, Shapes.pill)
            .padding(horizontal = Space.s24),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Light.type.label.merge(TextStyle(color = p.onInk)), maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------
// Field: no box, a single rule that turns ink while focused.
// ---------------------------------------------------------------------------------------

@Composable
fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Light.type.label,
    singleLine: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    onSubmit: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    secret: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    keyboardType: KeyboardType = KeyboardType.Text,
    minLines: Int = 1,
    /** Stays visible once there's text, where a placeholder can't. */
    label: String? = null,
) {
    val p = Light.palette
    var focused by remember { mutableStateOf(false) }
    val focusAmount by onAmount(focused)
    val ruleColor = lerp(p.inkFaint, p.ink, focusAmount.coerceIn(0f, 1f))
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused },
        textStyle = style.merge(TextStyle(color = p.ink)),
        cursorBrush = SolidColor(p.ink),
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            keyboardType = if (secret) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
        ),
        // Setting any action replaces the keyboard's own, so Done would no longer close it.
        keyboardActions = if (onSubmit != null) KeyboardActions(onAny = { onSubmit() }) else KeyboardActions.Default,
        decorationBox = { inner ->
            Column {
                if (label != null) {
                    LText(label, Light.type.caption, color = p.inkSoft, modifier = Modifier.padding(top = Space.s12))
                }
                Box(Modifier.fillMaxWidth().heightIn(min = Space.action).padding(vertical = Space.s12), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) LText(placeholder, style, color = p.inkFaint, maxLines = 1)
                    inner()
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(ruleColor))
            }
        },
    )
}

// ---------------------------------------------------------------------------------------
// Sheet: raised, 28dp top radius, drag to dismiss, scrim, back closes (caller's BackHandler).
// ---------------------------------------------------------------------------------------

/**
 * Shows [content] for a non-null [item] and keeps the last one while closing. Moves on
 * [LayerState]: the scrim follows the finger, and lists inside hand their pull to the sheet.
 */
@Composable
fun <T : Any> SheetHost(
    item: T?,
    onDismiss: () -> Unit,
    /** False when what's behind is what's being changed. */
    dims: (T) -> Boolean = { true },
    /** Given how far this covers what's behind, 0 to 1, to read while drawing. */
    onCover: (() -> Float) -> Unit = {},
    content: @Composable ColumnScope.(T) -> Unit,
) {
    var last by remember { mutableStateOf(item) }
    if (item != null) last = item
    val current by rememberUpdatedState(item)
    val state = rememberLayerState()
    val covering by rememberUpdatedState(last?.let(dims) == true)
    val cover = remember(state) { { if (covering) state.progress.coerceIn(0f, 1f) else 0f } }
    SideEffect {
        onCover(cover)
        state.commitOnRelease = true
        state.onDismiss = onDismiss
        state.canReopen = { current != null }
    }
    LaunchedEffect(item != null) { state.settleTo(if (item != null) 1f else 0f) }
    LayerBack(state)

    val shown = item ?: (if (state.visible) last else null) ?: return
    val drag = rememberDraggableState { d -> state.dragBy(d, LayerState.HELD) }
    val p = Light.palette
    Box(Modifier.fillMaxSize()) {
        // Scrim
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = state.progress.coerceIn(0f, 1f) }
                .then(if (dims(shown)) Modifier.background(p.scrim) else Modifier)
                .pointerInput(state) { detectTapOnly { state.dismiss() } },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // Even the tallest sheet stops below the status bar.
                .windowInsetsPadding(WindowInsets.statusBars)
                .onSizeChanged { state.travel = it.height.coerceAtLeast(1).toFloat() }
                .graphicsLayer {
                    if (state.reduced) alpha = state.progress.coerceIn(0f, 1f)
                    else translationY = ((1f - state.progress) * size.height).coerceAtLeast(0f)
                }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = drag,
                    onDragStarted = { state.grab() },
                    onDragStopped = { v -> state.release(v) },
                )
                .nestedScroll(state.nestedScroll)
                .background(p.raised, Shapes.sheet)
                .pointerInput(Unit) { detectTapOnly { } } // swallow taps so they don't hit the scrim
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .padding(top = Space.s12, bottom = Space.s16),
            verticalArrangement = Arrangement.spacedBy(Space.s4),
        ) {
            // Grabber
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = Space.s8)) {
                Box(Modifier.height(4.dp).fillMaxWidth(0.1f).background(p.inkFaint, Shapes.pill))
            }
            content(shown)
        }
    }
}

/** For a sheet's content: scrolls when large text makes it taller than the screen. */
@Composable
fun ColumnScope.SheetScroll(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.s4),
        content = content,
    )
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectTapOnly(onTap: () -> Unit) {
    detectTapGestures(onTap = { onTap() })
}

// ---------------------------------------------------------------------------------------
// Whisper: what just happened, or what went wrong. Plain, on the surface it's over.
// ---------------------------------------------------------------------------------------

/** [id] tells apart the same words said twice. With [onDismiss], it stays until dismissed. */
@Composable
fun Whisper(
    text: String?,
    id: Long,
    textAlign: TextAlign,
    /** The surface it's over. */
    color: Color,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    /** The word for [onDismiss]: Dismiss, or Undo after something was let go. */
    action: String = "Dismiss",
) {
    var last by remember { mutableStateOf(text) }
    var lastDismiss by remember { mutableStateOf(onDismiss) }
    var lastAction by remember { mutableStateOf(action) }
    if (text != null) {
        last = text
        lastDismiss = onDismiss
        lastAction = action
    }
    val p = Light.palette
    // Always here, and never empty in size: screen readers announce a change, not an arrival.
    Box(
        modifier.fillMaxWidth().heightIn(min = 1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            // An unseen mark makes repeated words a change too.
            if (text != null) this.text = AnnotatedString(if (id % 2 == 0L) text else text + "\u200B")
        },
    ) {
        AnimatedVisibility(
            visible = text != null,
            enter = fadeIn(Motion.fadeBase()),
            exit = fadeOut(Motion.fadeFast()),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(color)
                    .padding(Space.s12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LText(
                    last.orEmpty(), Light.type.caption.merge(TextStyle(textAlign = textAlign)), color = p.inkSoft,
                    modifier = Modifier.weight(1f).clearAndSetSemantics { },
                )
                lastDismiss?.let { TextAction(lastAction, onClick = it) }
            }
        }
    }
}

/** Section label inside tool screens and sheets. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, top: Dp = Space.s24, bottom: Dp = Space.s4) {
    LText(
        text, Light.type.label,
        modifier = modifier
            .semantics { heading() }
            .padding(horizontal = Space.gutterTool)
            .padding(top = top, bottom = bottom),
    )
}

/** A full-screen tool frame: inset-safe, back via system back. No title when its content opens with one. */
@Composable
fun ToolFrame(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        if (title != null) {
            LText(
                title, Light.type.title,
                modifier = Modifier
                    .semantics { heading() }
                    .padding(horizontal = Space.gutterTool)
                    .padding(top = Space.s24, bottom = Space.s16),
            )
        } else {
            Spacer(Modifier.height(Space.s24))
        }
        content()
    }
}
