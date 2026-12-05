package com.lightos.iv.protocol

import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.design.Expand
import com.lightos.iv.design.Field
import com.lightos.iv.design.LRow
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Motion
import com.lightos.iv.design.PressStyle
import com.lightos.iv.design.SectionLabel
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.ToolFrame
import com.lightos.iv.design.onAmount
import com.lightos.iv.design.pressable
import com.lightos.iv.design.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

/** What Today says about the protocol, in one line. */
fun protocolLine(context: Context, state: ProtocolState, now: Long): String {
    val local = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val day = local.toLocalDate()
    val place = Plan.place(state.start(), day)
    val minute = local.hour * 60 + local.minute
    val log = state.log(day)
    val window = when {
        log.done == 4 -> "All four done today"
        minute < Plan.OPENS -> "Eating window opens at ${clock(context, Plan.OPENS)}"
        minute < Plan.CLOSES -> "Eating window open until ${clock(context, Plan.CLOSES)}"
        else -> "Kitchen closed until ${clock(context, Plan.OPENS)}"
    }
    return "Day ${place.day} of ${Plan.DAYS} · $window"
}

private fun clock(context: Context, minutes: Int): String {
    val at = LocalTime.of(minutes / 60 % 24, minutes % 60).atDate(LocalDate.now()).atZone(ZoneId.systemDefault())
    return DateFormat.getTimeFormat(context).format(Date(at.toInstant().toEpochMilli()))
}

private fun span(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

private fun dayName(date: LocalDate): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())

private fun longDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd")))

private fun shortDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd")))

private fun number(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else "%.1f".format(Locale.getDefault(), value)

/**
 * The owner's 6-month protocol, as a LightOS tool. One page: the chosen day first (window,
 * checks, movement, meals), then the week, the kitchen, the month, the numbers and the
 * six months. Back closes it.
 */
@Composable
fun ProtocolScreen(vm: LightOsViewModel) {
    val p = Light.palette
    val t = Light.type
    val context = LocalContext.current
    val store = remember { ProtocolStore.get(context) }
    val state by store.state.collectAsState()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val reduced = Light.reduceMotion

    LaunchedEffect(Unit) {
        store.bringOverWebVersion()
        store.begin()
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L + 20L)
            now = System.currentTimeMillis()
        }
    }
    val local = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val today = local.toLocalDate()
    val minute = local.hour * 60 + local.minute

    var chosenText by rememberSaveable { mutableStateOf<String?>(null) }
    val chosen = chosenText?.let { LocalDate.parse(it) } ?: today
    fun choose(date: LocalDate, toTop: Boolean = false) {
        chosenText = if (date == today) null else date.toString()
        if (toTop) scope.launch { scroll.animateScrollTo(0, Motion.move(reduced)) }
    }

    val start = state.start()
    val place = Plan.place(start, chosen)
    val log = state.log(chosen)
    val plan = Plan.day(place.rotationWeek, chosen.dayOfWeek)
    val workout = Plan.workouts.getValue(chosen.dayOfWeek)

    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch { exportTo(context, store, uri, vm) }
    }
    val importFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { importFrom(context, store, uri, vm) }
    }

    ToolFrame(title = null) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            // ---- The day ------------------------------------------------------------------
            LText(
                "Day ${place.day} of ${Plan.DAYS}", t.display,
                modifier = Modifier.semantics { heading() }.padding(horizontal = Space.gutterTool),
            )
            LText(
                "6-month protocol · Month ${place.month} · Rotation week ${place.rotationWeek}",
                t.caption, color = p.inkSoft,
                modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s4),
            )
            LText(
                "“${Plan.IDENTITY}”", t.reading, color = p.inkSoft,
                modifier = Modifier.padding(horizontal = Space.gutterTool).padding(top = Space.s12),
            )

            DayPicker(chosen, today, onChoose = { choose(it) })

            if (chosen == today) EatingWindow(context, minute)

            // ---- Checks ---------------------------------------------------------------------
            SectionLabel(if (chosen == today) "Checks" else "Checks for ${dayName(chosen)}")
            val yesterday = state.logs[chosen.minusDays(1).toString()]
            if (yesterday != null && yesterday.done < 4 && log.done < 4 && chosen <= today) {
                LText(
                    "Never miss twice. Pick it back up today.", t.caption,
                    modifier = Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s4),
                )
            }
            Plan.checks.forEach { check ->
                key(check.id) {
                    val detail = when (check.id) {
                        "fasting" -> "Water, black coffee or tea outside ${clock(context, Plan.OPENS)} to ${clock(context, Plan.CLOSES)}"
                        "movement" -> workout.title
                        "meal1" -> Plan.meal(log.meal1Swap ?: plan.first).name
                        else -> Plan.meal(log.meal2Swap ?: plan.second).name
                    }
                    CheckRow(check.title, detail, log.isOn(check.id)) {
                        store.update { s -> s.withLog(chosen) { it.toggled(check.id) } }
                    }
                }
            }
            LRow(
                "Two-minute version",
                detail = "Busy or tired? Make it smaller. Never skip it.",
                trailing = if (state.twoMinuteMode) "On" else "Off",
                checked = state.twoMinuteMode,
                onClick = { store.update { it.copy(twoMinuteMode = !it.twoMinuteMode) } },
            )

            // ---- Movement -------------------------------------------------------------------
            SectionLabel("Movement")
            Column(Modifier.padding(horizontal = Space.gutterTool)) {
                if (state.twoMinuteMode) Smaller(Plan.SMALL_MOVE)
                LText(workout.title, t.item)
                LText("${workout.kind} · ${workout.minutes}", t.caption, color = p.inkSoft)
                LText(workout.about, t.body, color = p.inkSoft, modifier = Modifier.padding(top = Space.s8))
                Spacer(Modifier.height(Space.s8))
                val numbered = workout.steps.size > 1
                workout.steps.forEachIndexed { i, step ->
                    Row(Modifier.padding(vertical = Space.s4)) {
                        if (numbered) LText("${i + 1}", t.body, color = p.inkFaint, modifier = Modifier.width(Space.s24))
                        LText(step, t.body)
                    }
                }
            }

            // ---- Meals ----------------------------------------------------------------------
            SectionLabel("Meals")
            LText(
                Plan.FUEL, t.caption, color = p.inkSoft,
                modifier = Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s8),
            )
            if (state.twoMinuteMode) Box(Modifier.padding(horizontal = Space.gutterTool)) { Smaller(Plan.SMALL_MEAL) }
            MealSlot(
                "Meal 1 · ${clock(context, Plan.OPENS)}", plan.first, log.meal1Swap,
                onSwap = { id -> store.update { s -> s.withLog(chosen) { it.copy(meal1Swap = id) } } },
            )
            MealSlot(
                "Meal 2 · ${clock(context, Plan.CLOSES - 30)}", plan.second, log.meal2Swap,
                onSwap = { id -> store.update { s -> s.withLog(chosen) { it.copy(meal2Swap = id) } } },
            )
            plan.note?.let {
                LText(
                    it, t.body, color = p.inkSoft,
                    modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
                )
            }

            // ---- The week -------------------------------------------------------------------
            Week(state, chosen, today, onChoose = { choose(it, toTop = true) })

            // ---- Kitchen --------------------------------------------------------------------
            ListHeading("Kitchen reset", if (state.prepChecks.values.any { it }) "Clear" else null) {
                store.update { it.copy(prepChecks = emptyMap()) }
            }
            LText(
                "Sunday and Wednesday, 30 minutes", t.caption, color = p.inkSoft,
                modifier = Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s4),
            )
            Plan.prep.forEach { item ->
                key(item.id) {
                    CheckRow(item.text, null, state.prepChecks[item.id] == true, small = true) {
                        store.update { it.copy(prepChecks = it.prepChecks + (item.id to (it.prepChecks[item.id] != true))) }
                    }
                }
            }

            ListHeading("Groceries", if (state.groceryChecks.values.any { it }) "Clear" else null) {
                store.update { it.copy(groceryChecks = emptyMap()) }
            }
            Plan.groceries.forEach { aisle ->
                LText(
                    aisle.name, t.caption, color = p.inkSoft,
                    modifier = Modifier.padding(horizontal = Space.gutterTool).padding(top = Space.s12, bottom = Space.s4),
                )
                aisle.items.forEach { item ->
                    key(item) {
                        CheckRow(item, null, state.groceryChecks[item] == true, small = true) {
                            store.update { it.copy(groceryChecks = it.groceryChecks + (item to (it.groceryChecks[item] != true))) }
                        }
                    }
                }
            }

            // ---- The month ------------------------------------------------------------------
            Month(state, start, chosen, today, onChoose = { choose(it, toTop = true) })

            // ---- Numbers --------------------------------------------------------------------
            Numbers(vm, store, state, chosen, today)

            // ---- Six months -----------------------------------------------------------------
            SectionLabel("Six months")
            Plan.milestones.forEach { m ->
                key(m.id) {
                    CheckRow(m.title, "${m.period} · ${m.about}", state.milestones[m.id] == true) {
                        store.update { it.copy(milestones = it.milestones + (m.id to (it.milestones[m.id] != true))) }
                    }
                }
            }

            // ---- The protocol itself --------------------------------------------------------
            SectionLabel("Protocol")
            StartedRow(store, start)
            LRow(
                "Export",
                detail = "Save everything here as a file",
                onClick = { exportTo.launch("protocol-${today}.json") },
            )
            LRow(
                "Import",
                detail = "Replace this with a saved copy, from here or the web page",
                onClick = { importFrom.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            )
            Spacer(Modifier.height(Space.s48))
        }
    }
}

// ---------------------------------------------------------------------------------------
// The day
// ---------------------------------------------------------------------------------------

@Composable
private fun DayPicker(chosen: LocalDate, today: LocalDate, onChoose: (LocalDate) -> Unit) {
    val t = Light.type
    val label = when (chosen) {
        today -> "Today, ${shortDate(chosen)}"
        today.minusDays(1) -> "Yesterday, ${shortDate(chosen)}"
        today.plusDays(1) -> "Tomorrow, ${shortDate(chosen)}"
        else -> longDate(chosen)
    }
    val actions = @Composable {
        if (chosen != today) TextAction("Today", color = Light.palette.inkSoft) { onChoose(today) }
        TextAction("Earlier") { onChoose(chosen.minusDays(1)) }
        TextAction("Later") { onChoose(chosen.plusDays(1)) }
    }
    // With large text the day takes the whole line and the actions go under it.
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(Modifier.fillMaxWidth().padding(top = Space.s16)) {
            Crossfade(label, animationSpec = Motion.fadeFast(), modifier = Modifier.padding(horizontal = Space.gutterTool), label = "day") {
                LText(it, t.item)
            }
            Row(Modifier.padding(start = Space.gutterTool - Space.s12)) { actions() }
        }
    } else Row(
        Modifier.fillMaxWidth().padding(top = Space.s16).padding(start = Space.gutterTool, end = Space.gutterTool - Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(label, animationSpec = Motion.fadeFast(), modifier = Modifier.weight(1f), label = "day") {
            LText(it, t.item, maxLines = 2)
        }
        actions()
    }
}

/** Where now sits in the day, and how long until the window opens or closes. */
@Composable
private fun EatingWindow(context: Context, minute: Int) {
    val p = Light.palette
    val t = Light.type
    val open = minute in Plan.OPENS until Plan.CLOSES
    val (state, detail) = when {
        open -> "Eating window open" to "Closes at ${clock(context, Plan.CLOSES)}, in ${span(Plan.CLOSES - minute)}"
        minute < Plan.OPENS -> "Fasting" to "The window opens at ${clock(context, Plan.OPENS)}, in ${span(Plan.OPENS - minute)}"
        else -> "Kitchen closed" to "The window opens at ${clock(context, Plan.OPENS)}, in ${span(24 * 60 - minute + Plan.OPENS)}"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutterTool)
            .padding(top = Space.s12)
            .semantics(mergeDescendants = true) { },
    ) {
        LText(state, t.body)
        LText(detail, t.caption, color = p.inkSoft)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = Space.s12)
                .height(12.dp)
                .clearAndSetSemantics { }
                .drawBehind {
                    val mid = size.height / 2f
                    val line = 2.dp.toPx()
                    val from = size.width * Plan.OPENS / 1440f
                    val to = size.width * Plan.CLOSES / 1440f
                    drawLine(p.rule, Offset(0f, mid), Offset(size.width, mid), line, StrokeCap.Round)
                    drawLine(p.inkFaint, Offset(from, mid), Offset(to, mid), line * 2f, StrokeCap.Round)
                    val x = size.width * minute / 1440f
                    drawRoundRect(
                        p.ink, topLeft = Offset(x - line, 0f), size = Size(line * 2f, size.height),
                        cornerRadius = CornerRadius(line, line),
                    )
                },
        )
        // The two ends are the same word, so noon sits exactly in the middle.
        Row(
            Modifier.fillMaxWidth().padding(top = Space.s4).clearAndSetSemantics { },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LText("Midnight", t.caption, color = p.inkFaint)
            LText("Noon", t.caption, color = p.inkFaint)
            LText("Midnight", t.caption, color = p.inkFaint)
        }
    }
}

@Composable
private fun Smaller(text: String) {
    val p = Light.palette
    Column(Modifier.padding(bottom = Space.s12)) {
        LText("Two-minute version", Light.type.caption, color = p.inkSoft)
        LText(text, Light.type.body)
    }
}

// ---------------------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------------------

/** A ring that fills from its center, then is checked, as rituals are. */
@Composable
private fun CheckRow(title: String, detail: String?, on: Boolean, small: Boolean = false, onToggle: () -> Unit) {
    val p = Light.palette
    val t = Light.type
    val haptics = rememberHaptics()
    val amount = onAmount(on)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.row)
            .semantics { toggleableState = ToggleableState(on) }
            .pressable(PressStyle.Overlay, role = Role.Checkbox) {
                if (!on) haptics.commit()
                onToggle()
            }
            .padding(horizontal = Space.gutterTool, vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) { Row(Modifier.fillMaxWidth()) {
        // The ring belongs to the name, so it's centered on the name's first line.
        val style = if (small) t.body else t.item
        Box(contentAlignment = Alignment.Center) {
            LText("\u200B", style, modifier = Modifier.clearAndSetSemantics { })
            Ring(amount, if (small) 20.dp else 24.dp)
        }
        Spacer(Modifier.size(Space.s16))
        Column(Modifier.weight(1f)) {
            LText(title, style, color = if (on) p.inkSoft else p.ink)
            if (detail != null) LText(detail, t.caption, color = p.inkSoft)
        }
    } }
}

@Composable
private fun Ring(amount: State<Float>, base: androidx.compose.ui.unit.Dp) {
    val p = Light.palette
    val larger = LocalDensity.current.fontScale.coerceIn(1f, 2f) - 1f
    Box(
        Modifier
            .size(base + 8.dp * larger)
            .drawBehind {
                val line = 1.5.dp.toPx()
                val on = amount.value.coerceIn(0f, 1f)
                val fill = (on / 0.6f).coerceAtMost(1f)
                val drawn = ((on - 0.6f) / 0.4f).coerceAtLeast(0f)
                if (fill < 1f) drawCircle(p.inkFaint, radius = (size.minDimension - line) / 2f, style = Stroke(line))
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
                    drawPath(check, p.onInk, style = Stroke(line * 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            },
    )
}

/** A section heading with one action at its end. */
@Composable
private fun ListHeading(text: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = Space.s24 - Space.s12).padding(start = Space.gutterTool, end = Space.gutterTool - Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LText(text, Light.type.label, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null) TextAction(action, onClick = onAction) else Spacer(Modifier.height(Space.action))
    }
}

/** A meal, what's in it, and the others it can be swapped for. */
@Composable
private fun MealSlot(time: String, planned: String, swap: String?, onSwap: (String?) -> Unit) {
    val p = Light.palette
    val t = Light.type
    val meal = Plan.meal(swap ?: planned)
    var choosing by rememberSaveable(time) { mutableStateOf(false) }
    LRow(
        meal.name,
        detail = if (swap != null) "$time · Swapped" else time,
        trailing = if (choosing) "Done" else "Swap",
        onTrailing = { choosing = !choosing },
    )
    LText(
        meal.portion, t.body, color = p.inkSoft,
        modifier = Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s8),
    )
    Expand(choosing) {
        Plan.meals.filter { it.id != meal.id }.forEach { other ->
            LRow(
                other.name, detail = other.about,
                horizontalPadding = Space.gutterTool + Space.s16,
                clickLabel = "swap",
                onClick = {
                    onSwap(if (other.id == planned) null else other.id)
                    choosing = false
                },
            )
        }
        if (swap != null) {
            LRow(
                "Back to the plan", detail = Plan.meal(planned).name, titleColor = p.inkSoft,
                horizontalPadding = Space.gutterTool + Space.s16,
                onClick = { onSwap(null); choosing = false },
            )
        }
        Spacer(Modifier.height(Space.s8))
    }
}

// ---------------------------------------------------------------------------------------
// The week and the month
// ---------------------------------------------------------------------------------------

@Composable
private fun Week(state: ProtocolState, chosen: LocalDate, today: LocalDate, onChoose: (LocalDate) -> Unit) {
    val p = Light.palette
    val monday = chosen.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val label = when (monday) {
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) -> "This week"
        else -> "Week of ${shortDate(monday)}"
    }
    SectionLabel(label)
    (0L..6L).forEach { i ->
        val d = monday.plusDays(i)
        key(d.toString()) {
            val place = Plan.place(state.start(), d)
            val plan = Plan.day(place.rotationWeek, d.dayOfWeek)
            val log = state.logs[d.toString()]
            val first = Plan.meal(log?.meal1Swap ?: plan.first).short
            val second = Plan.meal(log?.meal2Swap ?: plan.second).short
            val title = dayName(d) + when (d) {
                today -> " · Today"
                chosen -> " · Shown"
                else -> ""
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Space.row)
                    .pressable(PressStyle.Overlay, clickLabel = "show this day") { onChoose(d) }
                    .padding(horizontal = Space.gutterTool, vertical = Space.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    LText(title, Light.type.item)
                    LText(
                        "${Plan.workouts.getValue(d.dayOfWeek).short} · $first, ${second.replaceFirstChar { it.lowercase() }}",
                        Light.type.caption, color = p.inkSoft,
                    )
                }
                if (log != null && log.done > 0) {
                    Spacer(Modifier.size(Space.s16))
                    Dots(log)
                }
            }
        }
    }
}

/** The four checks of a day, filled when done. Only drawn for days with something done. */
@Composable
private fun Dots(log: DayLog) {
    val p = Light.palette
    val dot = 8.dp + 4.dp * (LocalDensity.current.fontScale.coerceIn(1f, 2f) - 1f)
    Row(
        Modifier.semantics { contentDescription = Plan.checks.filter { log.isOn(it.id) }.joinToString(", ") { it.title } },
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        Plan.checks.forEach { c ->
            val on = log.isOn(c.id)
            Box(
                Modifier.size(dot).drawBehind {
                    val line = 1.25.dp.toPx()
                    if (on) drawCircle(p.inkSoft)
                    else drawCircle(p.inkFaint, radius = (size.minDimension - line) / 2f, style = Stroke(line))
                },
            )
        }
    }
}

/**
 * The month, a circle a day that fills with what was done. Days before the start, and days
 * still to come, are only numbers: an unknown day is never drawn as missed.
 */
@Composable
private fun Month(state: ProtocolState, start: LocalDate, chosen: LocalDate, today: LocalDate, onChoose: (LocalDate) -> Unit) {
    val p = Light.palette
    val t = Light.type
    var shownText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val shown = YearMonth.parse(shownText)
    val name = shown.atDay(1).format(
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMMyyyy")),
    )
    Row(
        Modifier.fillMaxWidth().padding(top = Space.s24 - Space.s12).padding(start = Space.gutterTool, end = Space.gutterTool - Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(name, animationSpec = Motion.fadeFast(), modifier = Modifier.weight(1f), label = "month") {
            LText(it, t.label, modifier = Modifier.semantics { heading() })
        }
        TextAction("Earlier") { shownText = shown.minusMonths(1).toString() }
        TextAction("Later") { shownText = shown.plusMonths(1).toString() }
    }
    val firstDow = DayOfWeek.MONDAY
    Column(Modifier.padding(horizontal = Space.gutterTool - Space.s4).padding(top = Space.s4)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            (0L..6L).forEach { i ->
                Box(Modifier.weight(1f).padding(vertical = Space.s4), contentAlignment = Alignment.Center) {
                    LText(firstDow.plus(i).getDisplayName(TextStyle.NARROW, Locale.getDefault()), t.caption, color = p.inkFaint)
                }
            }
        }
        val lead = (shown.atDay(1).dayOfWeek.value - firstDow.value + 7) % 7
        val cells = lead + shown.lengthOfMonth()
        (0 until (cells + 6) / 7).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                (0..6).forEach { col ->
                    val n = row * 7 + col - lead + 1
                    Box(Modifier.weight(1f).heightIn(min = Space.action), contentAlignment = Alignment.Center) {
                        if (n in 1..shown.lengthOfMonth()) {
                            val d = shown.atDay(n)
                            DayCell(d, state.logs[d.toString()]?.done ?: 0, known = d in start..today, isToday = d == today, isChosen = d == chosen) {
                                onChoose(d)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(d: LocalDate, done: Int, known: Boolean, isToday: Boolean, isChosen: Boolean, onClick: () -> Unit) {
    val p = Light.palette
    val t = Light.type
    val filled = known && done == 4
    Box(
        Modifier
            .size(36.dp + 8.dp * (LocalDensity.current.fontScale.coerceIn(1f, 2f) - 1f))
            .semantics { contentDescription = "${longDate(d)}" + if (known) ", $done of 4" else "" }
            .pressable(onClick = onClick)
            .drawBehind {
                val line = 1.25.dp.toPx()
                val r = size.minDimension / 2f
                if (known) {
                    // A quarter of the ring for each check, clockwise from the top; all four fill it.
                    if (filled) drawCircle(p.ink, radius = r)
                    else {
                        drawCircle(p.rule, radius = r - line / 2f, style = Stroke(line))
                        if (done > 0) drawArc(
                            p.inkSoft, startAngle = -90f, sweepAngle = 90f * done, useCenter = false,
                            topLeft = Offset(line, line), size = Size(size.width - 2 * line, size.height - 2 * line),
                            style = Stroke(line * 2f, cap = StrokeCap.Round),
                        )
                    }
                }
                if (isToday && !filled) drawCircle(p.ink, radius = r - line / 2f, style = Stroke(line * 1.4f))
                if (isChosen && !isToday) drawCircle(p.inkSoft, radius = r - line / 2f, style = Stroke(line))
            },
        contentAlignment = Alignment.Center,
    ) {
        LText(
            "${d.dayOfMonth}", t.caption,
            color = when {
                filled -> p.onInk
                known || isToday -> p.ink
                else -> p.inkFaint
            },
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

// ---------------------------------------------------------------------------------------
// Numbers
// ---------------------------------------------------------------------------------------

@Composable
private fun Numbers(vm: LightOsViewModel, store: ProtocolStore, state: ProtocolState, chosen: LocalDate, today: LocalDate) {
    val p = Light.palette
    val t = Light.type
    val focus = LocalFocusManager.current
    SectionLabel("Weight and cholesterol")
    LText(
        "Goal: ${Plan.GOAL.replaceFirstChar { it.lowercase() }}", t.caption, color = p.inkSoft,
        modifier = Modifier.padding(horizontal = Space.gutterTool),
    )
    val byDate = state.biomarkers.sortedWith(compareBy({ it.date }, { it.id }))
    val weights = byDate.mapNotNull { it.weight }
    val chol = byDate.mapNotNull { it.cholesterol }
    if (weights.isNotEmpty() || chol.isNotEmpty()) {
        Column(Modifier.padding(horizontal = Space.gutterTool).padding(top = Space.s12)) {
            if (weights.isNotEmpty()) Trend("Weight", "${number(weights.first())} lb", "${number(weights.last())} lb", weights.size > 1)
            if (chol.isNotEmpty()) {
                Trend("Total cholesterol", "${chol.first()} mg/dL", "${chol.last()} mg/dL", chol.size > 1)
                if (chol.last() < Plan.GOAL_MG_DL) LText("Under ${Plan.GOAL_MG_DL}.", t.caption, modifier = Modifier.padding(top = Space.s4))
            }
        }
    }

    var weight by rememberSaveable { mutableStateOf("") }
    var cholesterol by rememberSaveable { mutableStateOf("") }
    fun log() {
        val w = weight.replace(',', '.').toDoubleOrNull()?.takeIf { it in 50.0..700.0 }
        val c = cholesterol.toIntOrNull()?.takeIf { it in 50..600 }
        if (w == null && c == null) {
            vm.warn("Write a weight in pounds or a total cholesterol in mg/dL.")
            return
        }
        store.update {
            it.copy(biomarkers = it.biomarkers + Biomarker("bio_${System.currentTimeMillis()}", chosen.toString(), w, c))
        }
        weight = ""
        cholesterol = ""
        focus.clearFocus()
        vm.whisper("Logged for ${if (chosen == today) "today" else longDate(chosen)}")
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool), horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
        Field(
            weight, { weight = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) }, "Weight",
            label = "Pounds", keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next,
            modifier = Modifier.weight(1f),
        )
        Field(
            cholesterol, { cholesterol = it.filter { c -> c.isDigit() }.take(3) }, "Cholesterol",
            label = "mg/dL", keyboardType = KeyboardType.Number, imeAction = ImeAction.Done, onSubmit = ::log,
            modifier = Modifier.weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth().padding(start = Space.gutterTool - Space.s12, top = Space.s4), verticalAlignment = Alignment.CenterVertically) {
        TextAction("Log for ${if (chosen == today) "today" else shortDate(chosen)}", onClick = ::log)
    }
    byDate.asReversed().forEach { entry ->
        key(entry.id) {
            val what = listOfNotNull(entry.weight?.let { "${number(it)} lb" }, entry.cholesterol?.let { "$it mg/dL" }).joinToString(" · ")
            val date = runCatching { LocalDate.parse(entry.date) }.getOrNull()
            LRow(
                what.ifEmpty { "Nothing written" },
                detail = date?.let { longDate(it) } ?: entry.date,
                trailing = "Remove",
                onTrailing = {
                    store.update { s -> s.copy(biomarkers = s.biomarkers.filterNot { it.id == entry.id }) }
                    vm.offerUndo("Removed") {
                        store.update { s -> if (s.biomarkers.any { it.id == entry.id }) s else s.copy(biomarkers = s.biomarkers + entry) }
                    }
                },
            )
        }
    }
}

@Composable
private fun Trend(name: String, first: String, last: String, moved: Boolean) {
    val t = Light.type
    Row(Modifier.fillMaxWidth().padding(vertical = Space.s4), verticalAlignment = Alignment.Bottom) {
        LText(name, t.body, color = Light.palette.inkSoft, modifier = Modifier.weight(1f))
        LText(if (moved) "$first → $last" else first, t.body)
    }
}

// ---------------------------------------------------------------------------------------
// The protocol itself
// ---------------------------------------------------------------------------------------

@Composable
private fun StartedRow(store: ProtocolStore, start: LocalDate) {
    val context = LocalContext.current
    LRow(
        "Started",
        detail = "${longDate(start)}, ${start.year}",
        trailing = "Change",
        onTrailing = {
            android.app.DatePickerDialog(
                context,
                { _, y, m, d -> store.update { it.copy(startDate = LocalDate.of(y, m + 1, d).toString()) } },
                start.year, start.monthValue - 1, start.dayOfMonth,
            ).show()
        },
    )
}

private suspend fun exportTo(context: Context, store: ProtocolStore, uri: Uri, vm: LightOsViewModel) {
    val bytes = store.export().toByteArray(Charsets.UTF_8)
    val ok = withContext(Dispatchers.IO) {
        runCatching {
            val files = context.contentResolver
            checkNotNull(files.openOutputStream(uri, "wt")).use { it.write(bytes) }
            checkNotNull(files.openInputStream(uri)).use { it.readBytes() }.contentEquals(bytes)
        }.getOrDefault(false)
    }
    if (ok) vm.whisper("Protocol exported") else vm.warn("The export didn’t finish. Don’t rely on that file.")
}

private suspend fun importFrom(context: Context, store: ProtocolStore, uri: Uri, vm: LightOsViewModel) {
    val read = withContext(Dispatchers.IO) {
        runCatching {
            val text = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }.toString(Charsets.UTF_8)
            ProtocolStore.decode(text)
        }.getOrNull()
    }
    if (read == null) {
        vm.warn("That file isn’t a protocol backup. Nothing was changed.")
        return
    }
    val before = store.state.value
    store.update { read }
    vm.offerUndo("Protocol imported") { store.update { before } }
}
