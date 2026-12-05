package com.lightos.iv.tools

import android.Manifest
import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.Sheet
import com.lightos.iv.data.CalEvent
import com.lightos.iv.data.CalendarDay
import com.lightos.iv.data.DailyReport
import com.lightos.iv.data.Edition
import com.lightos.iv.data.MAX_RITUALS
import com.lightos.iv.data.NoteDraft
import com.lightos.iv.data.Ritual
import com.lightos.iv.data.Schedule
import com.lightos.iv.design.Expand
import com.lightos.iv.design.Field
import com.lightos.iv.design.Motion
import com.lightos.iv.design.LRow
import com.lightos.iv.design.LText
import com.lightos.iv.design.LayerState
import com.lightos.iv.design.Light
import com.lightos.iv.design.PressStyle
import com.lightos.iv.design.PrimaryAction
import com.lightos.iv.design.Rule
import com.lightos.iv.design.SectionLabel
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.ToolFrame
import com.lightos.iv.design.movesWhen
import com.lightos.iv.design.onAmount
import com.lightos.iv.design.pressable
import com.lightos.iv.design.TimeText
import com.lightos.iv.home.OptionPillRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------------------
// Notes
// ---------------------------------------------------------------------------------------

@Composable
fun NotesScreen(vm: LightOsViewModel, layer: LayerState) {
    val p = Light.palette
    val t = Light.type
    val notes by vm.notes.collectAsState()
    val problem by vm.notesProblem.collectAsState()
    // The field keeps its own copy, so typing never waits on storage.
    var draft by remember { mutableStateOf(vm.noteDraft) }
    val editing = draft.noteId
    fun keep(d: NoteDraft) { draft = d; vm.noteDraft = d }
    val write by vm.writeNote.collectAsState()
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(write) {
        if (write) {
            snapshotFlow { layer.visible }.first { it }
            field.requestFocus()
            keyboard?.show()
            vm.takeWriteNote()
        }
    }

    fun save() {
        val text = draft.text.trim()
        if (text.isEmpty()) return
        val id = draft.noteId
        // If the note has since been deleted, what was written becomes a new one.
        if (id != null && notes.any { it.id == id }) vm.updateNote(id, text.lineSequence().first().take(48), text)
        else if (!vm.addNote("", text)) return
        keep(NoteDraft())
    }

    ToolFrame("Notes") {
        problem?.let {
            LText(
                it.message, t.body,
                modifier = Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s16),
            )
        }
        Column(Modifier.padding(horizontal = Space.gutterTool)) {
            Field(
                value = draft.text,
                onValueChange = { keep(draft.copy(text = it)) },
                placeholder = if (editing != null) "Edit note" else "Write something",
                style = t.reading,
                singleLine = false,
                minLines = 2,
                imeAction = ImeAction.Default,
                focusRequester = field,
            )
            if (draft.text.isNotBlank() || editing != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = Space.s8),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editing != null) {
                        TextAction("Delete", Modifier.offset(x = -Space.s12)) { vm.askToDeleteNote(draft) { keep(NoteDraft()) } }
                        Spacer(Modifier.weight(1f))
                    }
                    TextAction("Cancel", color = p.inkSoft) { keep(NoteDraft()) }
                    Spacer(Modifier.size(Space.s8))
                    PrimaryAction(if (editing != null) "Update" else "Save") { save() }
                }
            }
        }

        if (notes.isEmpty() && problem == null) {
            LText(
                "Notes you save here, or by typing “note …” in Search, appear in this list.",
                t.body, color = p.inkSoft,
                modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s24),
            )
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(top = Space.s16)) {
                items(notes.size, key = { notes[it].id }) { i ->
                    val n = notes[i]
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .pressable(PressStyle.Overlay) {
                                if (draft.changed) vm.warn("Save or cancel what you’re writing first.")
                                else keep(NoteDraft(n.body, n.id, n.body))
                            }
                            .padding(horizontal = Space.gutterTool, vertical = Space.s12),
                    ) {
                        LText(relativeDay(n.createdAt), t.caption, color = p.inkFaint)
                        LText(n.body, t.reading, maxLines = 4, modifier = Modifier.padding(top = Space.s4))
                    }
                    if (i < notes.lastIndex) Rule(Modifier.padding(horizontal = Space.gutterTool))
                }
            }
        }
    }
}

@Composable
private fun relativeDay(epochMs: Long): String {
    val context = LocalContext.current
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = epochMs }
    val time = DateFormat.getTimeFormat(context).format(Date(epochMs))
    val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
    val dayDiff = if (sameYear) now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR) else 99
    return when (dayDiff) {
        0 -> "Today, $time"
        1 -> "Yesterday, $time"
        else -> DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), if (sameYear) "MMMd" else "yMMMd"), Date(epochMs)).toString()
    }
}

// ---------------------------------------------------------------------------------------
// Focus
// ---------------------------------------------------------------------------------------

@Composable
fun FocusScreen(vm: LightOsViewModel) {
    val p = Light.palette
    val t = Light.type
    val context = LocalContext.current
    val focus by vm.focus.collectAsState()
    var minutes by remember { mutableIntStateOf(25) }
    // Said until this visit ends, then forgotten.
    DisposableEffect(Unit) { onDispose { vm.focusSeen() } }

    ToolFrame("Focus") {
        // The time holds still between ready and running; what you tap stays by the thumb.
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = Space.gutterTool),
            verticalArrangement = Arrangement.Center,
        ) {
            val shown = if (focus.running) focus.remainingMs else minutes * 60_000L
            val totalSec = (shown + 999) / 1000
            TimeText(
                "%d:%02d".format(totalSec / 60, totalSec % 60), t.timer,
                color = if (focus.running) p.ink else p.inkSoft,
                // Figures of one width leave room before the first. Only the drawing moves.
                modifier = Modifier.graphicsLayer { translationX = t.timer.fontSize.toPx() * -0.09f },
            )
            LText(
                when {
                    focus.running -> "Ends at ${DateFormat.getTimeFormat(context).format(Date(focus.endsAt))}"
                    focus.finishedAt > 0L -> "Finished at ${DateFormat.getTimeFormat(context).format(Date(focus.finishedAt))}"
                    else -> "Ready when you are"
                },
                t.caption,
                color = if (focus.running) p.signal else p.inkSoft,
                modifier = Modifier.padding(top = Space.s8),
            )
        }
        // While it runs the choices are gone, but their space stays, so the time doesn't move.
        Column(if (focus.running) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
            SectionLabel("Minutes")
            OptionPillRow(
                options = listOf(15, 25, 45, 60).map { it to "$it" },
                selected = minutes,
                onSelect = { if (!focus.running) minutes = it },
            )
        }
        Box(
            Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool, vertical = Space.s16),
            contentAlignment = Alignment.Center,
        ) {
            // Starting is the point of this screen. Stopping early isn't, so it's quieter.
            if (focus.running) TextAction("Stop focus", Modifier.fillMaxWidth()) { vm.stopFocus() }
            else PrimaryAction("Start focus", Modifier.fillMaxWidth()) { vm.startFocus(minutes) }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Today
// ---------------------------------------------------------------------------------------

@Composable
fun TodayScreen(vm: LightOsViewModel, layer: LayerState) {
    val p = Light.palette
    val t = Light.type
    val notes by vm.notes.collectAsState()
    val focus by vm.focus.collectAsState()
    var retries by remember { mutableIntStateOf(0) }
    val refused by vm.refused.collectAsState()
    var permissionAsked by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        result.forEach { (name, allowed) -> vm.onPermission(name, allowed) }
        permissionAsked++
    }

    // Read again whenever LightOS comes back, so a new day never shows yesterday's.
    val arrivals by vm.arrivals.collectAsState()
    val rituals by vm.rituals.collectAsState()
    val reporting by vm.reporting.collectAsState()

    // Everything here follows the minute, so an event moves to done when it ends.
    var now by remember(arrivals) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(arrivals) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L + 20L)
            now = System.currentTimeMillis()
        }
    }
    val local = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val day = local.toLocalDate()
    val today = day.toString()
    val hour = local.hour
    val edition = DailyReport.editionAt(hour)

    LaunchedEffect(permissionAsked, arrivals, today, retries) { vm.readCalendar() }
    // Null until today's has been read.
    val read by vm.calendarDay.collectAsState()
    val calendar = read?.takeIf { it.first == day }?.second
    // What the owner swiped away stays in the calendar; only Today lets it go.
    val cleared by vm.clearedToday.collectAsState()
    val events = (calendar as? CalendarDay.Events)?.list?.filterNot { eventKey(it) in cleared }
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(calendar == null) {
        late = false
        if (calendar == null) {
            delay(600)
            late = true
        }
    }
    // What follows the date appears whole, once, instead of rearranging as it's read.
    var ready by remember { mutableStateOf(calendar != null) }
    val appear = remember { Animatable(if (calendar != null) 1f else 0f) }
    LaunchedEffect(calendar != null || late) {
        if (calendar != null || late) {
            ready = true
            appear.animateTo(1f, Motion.fadeBase())
        }
    }

    val date = remember(today) {
        DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), Date()).toString()
    }
    // The evening looks at what's left first. What's done waits behind one line.
    val evening = if (edition == Edition.Evening) events?.let { Schedule.evening(it, now) } else null
    var showDone by remember(today) { mutableStateOf(false) }
    val summary = DailyReport.summary(
        events = events?.size,
        done = rituals.count { it.isDone(day) },
        total = rituals.size,
        ahead = evening?.ahead?.size,
    )
    val greeting = when {
        hour < 5 -> "Good night."
        hour < 12 -> "Good morning."
        hour < 17 -> "Good afternoon."
        else -> "Good evening."
    }

    Column(Modifier.fillMaxSize()) {
        ToolFrame(title = null) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                LText(
                    greeting, t.display,
                    modifier = Modifier.semantics { heading() }.padding(horizontal = Space.gutterTool),
                )
                LText(
                    listOfNotNull(date, edition?.label).joinToString(" · "),
                    t.caption, color = p.inkSoft,
                    modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s4),
                )
                if (ready) Column(Modifier.graphicsLayer { alpha = appear.value }) {
                    if (summary != null) {
                        LText(
                            summary, t.reading,
                            modifier = Modifier.padding(horizontal = Space.gutterTool).padding(top = Space.s12),
                        )
                    }

                    if (focus.running) {
                        LText(
                            "Focus · ${focus.remainingMinutes} min left", t.captionCount, color = p.signal,
                            modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
                        )
                    }

                    WaitingSection(vm, arrivals)

                    val list = events
                    if (list.isNullOrEmpty() || evening == null) SectionLabel("Schedule")
                    when {
                        list == null -> when {
                            calendar == CalendarDay.Unreadable -> LRow(
                                "Your calendar couldn’t be read.",
                                detail = "Open your calendar app to check your day. Tap to try again.",
                                clickLabel = "try again",
                                onClick = { retries++ },
                            )
                            // Ask only once it's known that access is what's missing.
                            calendar == null -> if (late) LText(
                                "Reading your calendar", t.body, color = p.inkSoft,
                                modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
                            )
                            Manifest.permission.READ_CALENDAR in refused -> LRow(
                                "Show your calendar",
                                detail = "Not allowed. You can change this in phone settings.",
                                trailing = "Open settings",
                                trailingColor = p.ink,
                                onClick = vm::openAppSettings,
                            )
                            else -> LRow(
                                "Show your calendar",
                                detail = "LightOS reads today’s events. Nothing leaves your phone unless you ask the assistant.",
                                onClick = { permission.launch(arrayOf(Manifest.permission.READ_CALENDAR)) },
                            )
                        }
                        list.isEmpty() -> LText(
                            "Nothing scheduled today.", t.body, color = p.inkSoft,
                            modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
                        )
                        evening != null -> {
                            if (evening.ahead.isNotEmpty()) {
                                SectionLabel("Still ahead")
                                evening.ahead.forEach { ClearableEvent(vm, it, now) }
                            }
                            if (evening.allDay.isNotEmpty()) {
                                SectionLabel("All day")
                                evening.allDay.forEach { ClearableEvent(vm, it, now, underAllDay = true) }
                            }
                            if (evening.done.isNotEmpty()) {
                                Spacer(Modifier.size(Space.s16))
                                LRow(
                                    "Done today · ${evening.done.size}",
                                    trailing = if (showDone) "Hide" else "Show",
                                    titleColor = p.inkSoft,
                                    onClick = { showDone = !showDone },
                                )
                                Expand(showDone) { evening.done.forEach { ClearableEvent(vm, it, now) } }
                            }
                        }
                        else -> list.forEach { ClearableEvent(vm, it, now) }
                    }

                    SectionLabel("Rituals")
                    Rituals(vm, rituals, day)

                    SectionLabel("Protocol")
                    val context = LocalContext.current
                    LRow(
                        "6-Month Protocol",
                        detail = "Today’s checks, meals and movement",
                        clickLabel = "open",
                        onClick = {
                            context.startActivity(
                                android.content.Intent(context, com.lightos.iv.protocol.ProtocolActivity::class.java),
                            )
                        },
                    )

                    // Only the newest. Once it's swiped away, none, until a newer one is written.
                    notes.firstOrNull()?.takeIf { "note:${it.id}" !in cleared }?.let { latest -> key(latest.id) {
                        SectionLabel("From your notes")
                        SwipeAway(onGone = { vm.clearFromToday("note:${latest.id}", "Note") }) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Space.row)
                                    .pressable(PressStyle.Overlay, clickLabel = "edit") { vm.editNote(latest) }
                                    .padding(horizontal = Space.gutterTool, vertical = Space.s8),
                            ) {
                                LText(latest.body, t.reading, maxLines = 6)
                            }
                        }
                    } }
                }
                Spacer(Modifier.size(Space.s48))
            }
            // Only when the report opened by itself: one clear way on to home.
            if (reporting) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool, vertical = Space.s16),
                    contentAlignment = Alignment.Center,
                ) { PrimaryAction("Continue") { layer.dismiss() } }
            }
        }
    }
}

/** Which event, on which day: repeats of one event share the calendar's id. */
private fun eventKey(e: CalEvent): String = "event:${e.id}:${e.title}:${e.startMs}"

/** An event that can be swiped out of Today. Keyed, so its neighbors never take its place mid-swipe. */
@Composable
private fun ClearableEvent(vm: LightOsViewModel, event: CalEvent, now: Long, underAllDay: Boolean = false) {
    val k = eventKey(event)
    key(k) {
        SwipeAway(onGone = { vm.clearFromToday(k, "Event") }) { EventRow(vm, event, now, underAllDay) }
    }
}

/**
 * One event. A tap opens it in the calendar. A link in its location becomes a name, with
 * its own action until the event ends.
 */
@Composable
private fun EventRow(vm: LightOsViewModel, event: CalEvent, now: Long, underAllDay: Boolean = false) {
    val p = Light.palette
    val context = LocalContext.current
    val place = remember(event.location) { Schedule.place(event.location) }
    val over = event.isOver(now)
    val time = when {
        event.allDay -> if (underAllDay) null else "All day"
        event.isOn(now) -> "Now · until ${DateFormat.getTimeFormat(context).format(Date(event.endMs))}"
        else -> DateFormat.getTimeFormat(context).format(Date(event.startMs))
    }
    val link = place.link?.takeIf { !over }
    LRow(
        event.title,
        detail = listOfNotNull(time, place.text, place.link?.name).joinToString(" · ").ifEmpty { null },
        trailing = link?.let { if (it.isMeeting) "Join" else "Open" },
        titleColor = if (over) p.inkSoft else p.ink,
        onTrailing = link?.let {
            { vm.openLink(it.url) }
        },
        onClick = event.id?.let {
            { vm.openEvent(event) }
        },
    )
}

/** The owner's own daily rituals. Tap to mark one done for today; long-press to change it. */
@Composable
private fun Rituals(vm: LightOsViewModel, rituals: List<Ritual>, today: LocalDate) {
    val p = Light.palette

    if (rituals.isEmpty()) {
        LText(
            "Start with one small thing, right after something you already do every day.",
            Light.type.body, color = p.inkSoft,
            modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
        )
    }
    rituals.forEachIndexed { place, ritual -> key(ritual.id) {
        val done = ritual.isDone(today)
        val amount = onAmount(done)
        Row(
            Modifier
                .movesWhen(place)
                .fillMaxWidth()
                .heightIn(min = Space.row)
                .semantics {
                    toggleableState = ToggleableState(done)
                }
                .pressable(
                    PressStyle.Overlay,
                    onLongPress = { vm.openSheet(Sheet.RitualMenu(ritual.id)) },
                    role = Role.Checkbox,
                ) {
                    vm.toggleRitual(ritual.id)
                }
                .padding(horizontal = Space.gutterTool, vertical = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) { Row(Modifier.fillMaxWidth()) {
            // The ring fills and gains a check when the ritual is done. A dot would read as a choice.
            // It belongs to the name, so it's centered on the name's first line.
            val larger = LocalDensity.current.fontScale.coerceIn(1f, 2f) - 1f
            Box(contentAlignment = Alignment.Center) {
                // An unseen character is exactly one line tall, however Android scales the text.
                LText("\u200B", Light.type.item, modifier = Modifier.clearAndSetSemantics { })
                Box(
                Modifier
                    .size(24.dp + 8.dp * larger)
                    .drawBehind {
                        val line = 1.5.dp.toPx()
                        // It fills from the center, then the check is drawn.
                        val on = amount.value.coerceIn(0f, 1f)
                        val fill = (on / 0.6f).coerceAtMost(1f)
                        val drawn = ((on - 0.6f) / 0.4f).coerceAtLeast(0f)
                        if (fill < 1f) {
                            drawCircle(p.inkFaint, radius = (size.minDimension - line) / 2f, style = Stroke(line))
                        }
                        if (fill > 0f) drawCircle(p.ink, radius = size.minDimension / 2f * fill)
                        if (drawn > 0f) {
                            val whole = Path().apply {
                                moveTo(size.width * 0.29f, size.height * 0.52f)
                                lineTo(size.width * 0.44f, size.height * 0.67f)
                                lineTo(size.width * 0.72f, size.height * 0.36f)
                            }
                            val check = Path()
                            PathMeasure().apply {
                                setPath(whole, false)
                                getSegment(0f, length * drawn, check, true)
                            }
                            drawPath(
                                check, p.onInk,
                                style = Stroke(line * 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    },
            ) }
            Spacer(Modifier.size(Space.s16))
            Column(Modifier.weight(1f)) {
                LText(ritual.title, Light.type.item, color = if (done) p.inkSoft else p.ink, maxLines = 2)
                // Before, what it follows. After, who it's for.
                val line = when {
                    done && ritual.becoming.isNotEmpty() -> "Becoming ${ritual.becoming}"
                    ritual.cue.isNotEmpty() -> "After I ${ritual.cue}"
                    else -> null
                }
                Crossfade(line, animationSpec = Motion.fadeFast(), label = "ritual") {
                    if (it != null) LText(it, Light.type.caption, color = p.inkSoft)
                }
                if (ritual.canPickUp(today)) LText("Pick it back up today", Light.type.caption)
                WeekDots(ritual.week(today))
            }
        } }
    } }

    if (rituals.size < MAX_RITUALS) {
        LRow("Add a ritual", titleColor = p.inkSoft, onClick = { vm.openSheet(Sheet.EditRitual(null)) })
    }
}

/** This week, oldest first: filled when done. Only days LightOS knows about, and no count. */
@Composable
private fun WeekDots(week: List<Pair<LocalDate, Boolean>>) {
    if (week.none { it.second }) return
    val dot = 8.dp + 4.dp * (LocalDensity.current.fontScale.coerceIn(1f, 2f) - 1f)
    val p = Light.palette
    val spoken = week.filter { it.second }.joinToString(", ") { (date, _) ->
        date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
    }
    Row(
        Modifier
            .padding(top = Space.s8)
            .semantics { contentDescription = "This week: $spoken" },
        horizontalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        week.forEach { (_, done) ->
            Box(
                Modifier.size(dot).drawBehind {
                    val line = 1.25.dp.toPx()
                    if (done) drawCircle(p.inkSoft)
                    else drawCircle(p.inkFaint, radius = (size.minDimension - line) / 2f, style = Stroke(line))
                },
            )
        }
    }
}
