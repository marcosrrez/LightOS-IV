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
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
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
import com.lightos.iv.AnswerState
import com.lightos.iv.answers.Match
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.AnnotatedString
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.agent.AgentEvent
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Motion
import com.lightos.iv.answers.Link
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import com.lightos.iv.design.PressStyle
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.pressable
import com.lightos.iv.home.toAndroid

/** Something to try before typing. [fill] goes into the field; with [example], it runs. */
internal class Starter(val label: String, val detail: String, val fill: String = label, val example: String = "")

/** Each teaches one thing the command line does. Tapping one only fills the field. */
internal val STARTERS = listOf(
    Starter("Focus 25", "Start a 25-minute timer"),
    Starter("10 miles in km", "Convert, or do the math"),
)


/** Longer than a name is a question or a note: it steps down so more of it fits. */
private const val NAME_LENGTH = 16

/**
 * "Search or ask". What the owner types is set like a home word, and the rest of the best
 * match, or a sum's result, completes it faintly. The instant layer ([Resolver]) answers on
 * every keystroke; matches stack up from the field, the best one nearest the thumb. Enter
 * runs it. Requests that need reasoning go to the assistant, whose conversation reads above.
 */
@Composable
fun CommandPanel(vm: LightOsViewModel, state: LayerState, onFieldHeight: (Int) -> Unit) {
    val open by vm.commandOpen.collectAsState()
    LayerHost(
        item = if (open) Unit else null,
        state = state,
        color = Light.palette.raised,
        onDismiss = vm::closeCommand,
    ) { PanelContent(vm, state, onFieldHeight) }
}

@Composable
private fun PanelContent(vm: LightOsViewModel, state: LayerState, onFieldHeight: (Int) -> Unit) {
    val p = Light.palette
    val t = Light.type
    val apps by vm.apps.collectAsState()
    val slots by vm.slots.collectAsState()
    val names = remember(slots, apps) { AppSearch.homeNames(slots, apps) }
    val home = remember(slots, apps) { AppSearch.homeOrder(slots, apps) }
    val weatherPlace by vm.weatherPlace.collectAsState()
    val searchKey by vm.searchKey.collectAsState()
    val cfg by vm.agentConfig.collectAsState()
    val events by vm.events.collectAsState()
    val thinking by vm.thinking.collectAsState()
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var field by remember { mutableStateOf(TextFieldValue()) }
    val input = field.text
    val answer by vm.answer.collectAsState()
    val talking = events.isNotEmpty() || thinking
    val heard = remember { events.size }
    // Once looked up, the lookup itself isn't offered again: what's left is to look further.
    val inbox by vm.inbox.collectAsState()
    val suggestions = remember(input, apps, names, home, weatherPlace, searchKey, cfg, answer != null, inbox.waiting) {
        val all = Resolver.resolve(
            input, apps, cfg.isReady, names, home = home, weatherPlace = weatherPlace, webResults = searchKey != null,
            waiting = inbox.waiting,
        )
        // One row for Enter, and one quieter way out: the network's next choice.
        val shown = if (answer == null) all else all.filter { it is Suggestion.Ask || it is Suggestion.SearchWeb }
        val first = shown.firstOrNull()
        val other = shown.drop(1).firstOrNull { it.reachesOut } ?: shown.getOrNull(1)
        listOfNotNull(first, other)
    }
    val best = suggestions.firstOrNull()
    val bounds = remember { mutableMapOf<Int, Rect>() }

    // An answer belongs to its question, and goes when the panel does.
    DisposableEffect(Unit) { onDispose { vm.clearAnswer() } }
    fun type(value: TextFieldValue) {
        if (value.text != field.text) vm.clearAnswer()
        field = value
    }

    LaunchedEffect(Unit) {
        snapshotFlow { state.visible }.first { it }
        focusRequester.requestFocus()
        keyboard?.show()
    }

    fun run(index: Int) {
        val s = suggestions.getOrNull(index) ?: return
        // Room to read the answer or reply. Tapping the field brings the keyboard back.
        if (s is Suggestion.LookUp || s is Suggestion.Ask || s is Suggestion.SearchWeb) keyboard?.hide()
        if (s is Suggestion.Ask) vm.clearAnswer()
        vm.run(s, view, bounds[index]?.toAndroid())
        // A question to the assistant joins the conversation; a web search keeps its words.
        if ((s is Suggestion.Ask && s.assistantReady) || s is Suggestion.Calculate) field = TextFieldValue()
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding(),
    ) {
        // Always here, so screen readers hear it change. Earlier turns aren't read out again.
        Box(
            Modifier.fillMaxWidth().height(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                val said = if (thinking) "Thinking" else events.drop(heard).lastOrNull {
                    it.kind in SPOKEN
                }?.text
                if (said != null) contentDescription = said
            },
        )
        val shown = answer
        if (shown != null) {
            AnswerView(shown, Modifier.weight(1f), onSource = { vm.openLink(it) }, onRead = vm::read, onMatch = vm::lookUpMatch, onClose = { state.dismiss() })
        } else if (talking) {
            // Conversation (newest at the bottom, nearest the input).
            val convo = rememberLazyListState()
            LaunchedEffect(events.size, thinking) {
                val last = events.size + (if (thinking) 1 else 0) - 1
                if (last >= 0) convo.animateScrollToItem(last)
            }
            LazyColumn(
                state = convo,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Space.s24, Alignment.Bottom),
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

        // Read out from the field to the best match, then up to the weakest.
        Column(Modifier.onSizeChanged { onFieldHeight(it.height) }.semantics { isTraversalGroup = true }) {
            // Long descriptions never push the field away: matches scroll, from the best.
            Column(
                Modifier.weight(1f, fill = false)
                    .verticalScroll(rememberScrollState(), reverseScrolling = true),
            ) {
                // Matches stack up from the field: the best is nearest the thumb.
                if (input.isNotBlank()) {
                    suggestions.indices.reversed().forEach { i ->
                        SuggestionRow(
                            title = suggestions[i].title,
                            detail = suggestions[i].detail,
                            primary = i == 0,
                            order = 1f + i,
                            onBounds = { bounds[i] = it },
                            onClick = { run(i) },
                        )
                    }
                } else if (!talking && answer == null) {
                    STARTERS.forEach { starter ->
                        SuggestionRow(title = starter.label, detail = starter.detail, primary = false) {
                            field = TextFieldValue(starter.fill, TextRange(starter.fill.length))
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.s12, top = Space.s8, bottom = Space.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CommandField(
                    value = field,
                    onValueChange = ::type,
                    completion = Completion.of(input, best),
                    opens = Completion.opens(input, best),
                    onOpen = { run(0) },
                    onSubmit = { run(0) },
                    focusRequester = focusRequester,
                    modifier = Modifier.weight(1f).padding(end = Space.s12).semantics { traversalIndex = 0f },
                )
                if (thinking) {
                    TextAction("Stop", Modifier.semantics { traversalIndex = 98f }) { vm.stopAsking() }
                } else if (answer != null) {
                    TextAction("Clear", Modifier.semantics { traversalIndex = 99f }, color = p.inkSoft) {
                        vm.clearAnswer()
                        field = TextFieldValue()
                        focusRequester.requestFocus()
                        keyboard?.show()
                    }
                } else if (input.isEmpty()) {
                    // Within the thumb's reach, beside Close; it still asks first.
                    if (talking) TextAction("Start over", Modifier.semantics { traversalIndex = 99f }, color = p.inkSoft) { vm.startOver() }
                    TextAction("Close", Modifier.semantics { traversalIndex = 100f }, color = p.inkSoft) { state.dismiss() }
                }
            }
        }
    }
}

/**
 * No box and no rule: the owner's text, set like a home word, with its [completion] after
 * it. When the whole word [opens] something, tapping it does. Long-press still selects.
 */
@Composable
private fun CommandField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    completion: String,
    opens: Boolean,
    onOpen: () -> Unit,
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
    var wordEnd by remember { mutableFloatStateOf(0f) }
    val currentOpen by rememberUpdatedState(onOpen)
    val tappable = opens && value.selection.collapsed && value.selection.end == text.length
    val canOpen by rememberUpdatedState(tappable && (fits || completion.isEmpty()))

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Seen before the field sees it, and only taken once it's clearly a tap.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!canOpen || down.position.x > wordEnd + 12.dp.toPx()) return@awaitEachGesture
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        waitForUpOrCancellation(PointerEventPass.Initial)
                    } ?: return@awaitEachGesture
                    val moved = (up.position - down.position).getDistance() > viewConfiguration.touchSlop
                    if (!moved && canOpen) {
                        up.consume()
                        currentOpen()
                    }
                }
            }
            .focusRequester(focusRequester),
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
                if ((completion.isNotEmpty() || opens) && value.selection.end == text.length) {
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
                        onTextLayout = {
                            fits = !it.hasVisualOverflow
                            wordEnd = it.getLineRight(0)
                        },
                        // Read aloud from its row above, not twice.
                        modifier = Modifier
                            .clearAndSetSemantics { }
                            .drawWithContent {
                                // Starts just past the cursor, which would otherwise cover its first letter.
                                if (fits) translate(left = 3.dp.toPx()) { this@drawWithContent.drawContent() }
                            },
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun AnswerView(
    state: AnswerState,
    modifier: Modifier,
    onSource: (String) -> Unit,
    onRead: (url: String, title: String) -> Unit,
    onMatch: (Match) -> Unit,
    onClose: () -> Unit,
) {
    val t = Light.type
    val soft = Light.palette.inkSoft
    val answer = state.answer
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            // Close brings its own padding, so it ends level with Clear.
            .padding(start = Space.gutter, end = Space.s12, top = Space.s24, bottom = Space.s24),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Column(Modifier.padding(end = Space.gutter - Space.s12).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (answer == null) {
                Thinking("Looking it up")
            } else if (answer.links.isNotEmpty()) {
                // Web results as words: what each page is, and where. A tap reads it as words here.
                val fact = answer.fact
                if (fact == null) {
                    LText("“${answer.title}”", t.title, maxLines = 2, modifier = Modifier.semantics { heading() })
                } else {
                    // What the web knows about it, before the pages: a few lines and a few facts.
                    Column(
                        Modifier.fillMaxWidth().then(
                            fact.url?.let { url -> Modifier.pressable(origin = TransformOrigin(0f, 0.5f)) { onRead(url, fact.title) } } ?: Modifier,
                        ),
                    ) {
                        LText(fact.title, t.title, maxLines = 2, modifier = Modifier.semantics { heading() })
                        fact.detail?.let { LText(it, t.caption, color = soft, modifier = Modifier.padding(top = Space.s4)) }
                        fact.text?.let { LText(it, t.reading, maxLines = 5, modifier = Modifier.padding(top = Space.s12)) }
                        if (fact.facts.isNotEmpty()) Column(Modifier.padding(top = Space.s12), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                            fact.facts.forEach { (label, value) ->
                                Row {
                                    LText(label, t.caption, color = soft, maxLines = 1, modifier = Modifier.padding(end = Space.s8))
                                    LText(value, t.caption, maxLines = 2)
                                }
                            }
                        }
                    }
                }
                // Claude's sentence or two from these results, numbered to match them.
                val brief = answer.brief
                // It arrives after the results: its space opens smoothly and the words fade in,
                // so nothing jumps under a finger about to tap.
                Column(Modifier.animateContentSize(Motion.move(Light.reduceMotion))) {
                    Crossfade(brief to state.briefing, animationSpec = Motion.fadeBase(), label = "brief") { (words, reading) ->
                        if (words != null) Column {
                            val ink = Light.palette.ink
                            val marked = remember(words, answer.links) { numbered(words, answer.links, ink, onRead) }
                            LText(marked, t.reading, modifier = Modifier.padding(top = Space.s12))
                            LText("Claude, from these results", t.caption, color = soft, modifier = Modifier.padding(top = Space.s4))
                        } else if (reading) {
                            LText("Reading the results", t.caption, color = soft, modifier = Modifier.padding(top = Space.s12))
                        }
                    }
                }
                Column(Modifier.padding(top = if (fact == null && brief == null) Space.s8 else Space.s24)) {
                    answer.links.forEachIndexed { i, link ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = Space.action)
                                .pressable(origin = TransformOrigin(0f, 0.5f)) { onRead(link.url, link.title) }
                                .padding(vertical = Space.s8),
                            verticalArrangement = Arrangement.spacedBy(Space.s4),
                        ) {
                            LText(link.title, t.item, maxLines = 2)
                            LText(
                                listOfNotNull("${i + 1}".takeIf { brief != null }, link.site, link.snippet).joinToString(" · "),
                                t.caption, color = soft, maxLines = 2,
                            )
                        }
                    }
                }
            } else if (answer.matches.isNotEmpty()) {
                // A name with several meanings: the likeliest, as words to tap.
                LText("“${answer.title}” could mean", t.title, modifier = Modifier.semantics { heading() })
                Column(Modifier.padding(top = Space.s8)) {
                    answer.matches.forEach { match ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = Space.action)
                                .pressable(origin = TransformOrigin(0f, 0.5f)) { onMatch(match) }
                                .padding(vertical = Space.s8),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            LText(match.title, t.item)
                            match.detail?.let { LText(it, t.caption, color = soft) }
                        }
                    }
                }
            } else {
                LText(answer.title, t.title, modifier = Modifier.semantics { heading() })
                answer.detail?.let { LText(it, t.caption, color = soft, modifier = Modifier.padding(top = Space.s4)) }
                LText(answer.text, t.reading, modifier = Modifier.padding(top = Space.s12))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.s8), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (answer != null) Box(
                    Modifier.heightIn(min = Space.action).pressable {
                        // Wikipedia's article reads as words too; other sources open as they are.
                        if (answer.source == "Wikipedia" && answer.matches.isEmpty()) onRead(answer.url, answer.title) else onSource(answer.url)
                    },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // An article has more to read; other sources are only credited.
                    val more = answer.source == "Wikipedia"
                    LText(
                        when {
                            answer.matches.isNotEmpty() -> "See all on ${answer.source}"
                            answer.links.isNotEmpty() -> "See all results"
                            more -> "Read more on ${answer.source}"
                            else -> "From ${answer.source}"
                        },
                        t.label,
                        color = if (more || answer.links.isNotEmpty()) Light.palette.ink else soft,
                    )
                }
            }
            TextAction("Close", color = soft, onClick = onClose)
        }
    }
}

/** What screen readers hear as it arrives. Steps along the way are only shown. */
private val SPOKEN = setOf(AgentEvent.Kind.Answer, AgentEvent.Kind.Error, AgentEvent.Kind.Stopped)

@Composable
private fun SuggestionRow(
    title: String,
    detail: String?,
    primary: Boolean,
    order: Float = 50f,
    onBounds: (Rect) -> Unit = {},
    onClick: () -> Unit,
) {
    val p = Light.palette
    val t = Light.type
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .semantics { traversalIndex = order }
            .pressable(PressStyle.Overlay, onClick = onClick)
            .padding(horizontal = Space.gutter, vertical = Space.s4)
            .onGloballyPositioned { onBounds(it.boundsInWindow()) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            LText(title, t.title, color = if (primary) p.ink else p.inkSoft, maxLines = 1)
            // The end can be what explains it: "You press call."
            detail?.let { LText(it, t.caption, color = p.inkFaint) }
        }
    }
}

@Composable
private fun EventLine(ev: AgentEvent) {
    val p = Light.palette
    val t = Light.type
    when (ev.kind) {
        AgentEvent.Kind.Question -> Turn("You", AnnotatedString(ev.text), p.inkSoft)
        AgentEvent.Kind.Answer, AgentEvent.Kind.Error -> Turn("Assistant", Prose.of(ev.text), p.ink)
        AgentEvent.Kind.Note -> Turn("Assistant", Prose.of(ev.text), p.inkSoft)
        AgentEvent.Kind.Tool, AgentEvent.Kind.Stopped -> LText(ev.text, t.caption, color = p.inkSoft)
        AgentEvent.Kind.Result -> Unit
    }
}

/** Says who's speaking, then what they said. */
@Composable
private fun Turn(who: String, text: AnnotatedString, color: Color) {
    Column {
        LText(who, Light.type.caption, color = Light.palette.inkSoft)
        LText(text, Light.type.body, color = color)
    }
}

@Composable
private fun Thinking(label: String = "Thinking") {
    val p = Light.palette
    val pulse = rememberInfiniteTransition(label = "thinking")
    val a by pulse.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).graphicsLayer { alpha = a }.background(p.signal, CircleShape))
        Spacer(Modifier.size(Space.s8))
        LText(label, Light.type.caption, color = p.inkSoft)
    }
}

/** Each [n] in Claude's sentence becomes a tap that reads that result. */
private fun numbered(
    brief: String,
    links: List<Link>,
    color: Color,
    onRead: (url: String, title: String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    var from = 0
    Regex("""\[(\d+)]""").findAll(brief).forEach { m ->
        append(brief.substring(from, m.range.first))
        val link = links.getOrNull(m.groupValues[1].toInt() - 1)
        if (link == null) append(m.value)
        else withLink(
            LinkAnnotation.Clickable(
                "source ${m.groupValues[1]}",
                TextLinkStyles(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)),
            ) { onRead(link.url, link.title) },
        ) { append(m.value) }
        from = m.range.last + 1
    }
    append(brief.substring(from))
}
