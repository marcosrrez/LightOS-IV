package com.lightos.iv.home

import androidx.compose.runtime.key
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.Screen
import com.lightos.iv.Sheet
import com.lightos.iv.command.AppSearch
import com.lightos.iv.data.FormDrafts
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.data.HomeLayoutConfig
import com.lightos.iv.data.HomePlacement
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.data.MAX_HOME_WORDS
import com.lightos.iv.data.RenameDraft
import com.lightos.iv.data.RitualDraft
import com.lightos.iv.data.ToolId
import com.lightos.iv.design.Field
import com.lightos.iv.design.GlassSwatch
import com.lightos.iv.design.LRow
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.PrimaryAction
import com.lightos.iv.design.SectionLabel
import com.lightos.iv.design.Shapes
import com.lightos.iv.design.SheetHost
import com.lightos.iv.design.SheetScroll
import com.lightos.iv.design.Space
import com.lightos.iv.design.Surface
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.onAmount
import com.lightos.iv.design.paletteFor
import com.lightos.iv.design.pressable

@Composable
fun SheetLayer(vm: LightOsViewModel, onCover: (() -> Float) -> Unit) {
    val sheet by vm.sheet.collectAsState()
    val resets by vm.resets.collectAsState()

    // A sheet left behind when LightOS was hidden is gone on return, not seen closing.
    key(resets) { SheetHost(
        item = sheet,
        onDismiss = vm::closeSheet,
        // The words being arranged stay bright.
        dims = { it != Sheet.ArrangeWords },
        onCover = onCover,
    ) { s ->
        when (s) {
            Sheet.HomeMenu -> SheetScroll { HomeMenu(vm) }
            Sheet.ArrangeWords -> SheetScroll { ArrangeWords(vm) }
            Sheet.SearchLook -> SheetScroll { SearchLook(vm) }
            Sheet.Gestures -> SheetScroll { Gestures() }
            Sheet.PausedApps -> SheetScroll { PausedApps(vm) }
            is Sheet.WeatherPlace -> SheetScroll { WeatherPlace(vm, s.ask) }
            Sheet.SearchServer -> SheetScroll { SearchServerSheet(vm) }
            is Sheet.Word -> SheetScroll { WordMenu(vm, s.index) }
            is Sheet.PickSlot -> PickSlot(vm, s.index)
            is Sheet.EditRitual -> SheetScroll { EditRitual(vm, s.id) }
            is Sheet.RitualMenu -> SheetScroll {
                // Kept, so the title doesn't change while the sheet closes after a removal.
                val title = remember(s.id) { vm.rituals.value.firstOrNull { it.id == s.id }?.title ?: "Ritual" }
                val rituals by vm.rituals.collectAsState()
                val at = rituals.indexOfFirst { it.id == s.id }
                SheetTitle(title)
                LRow("Edit", onClick = { vm.openSheet(Sheet.EditRitual(s.id)) })
                // Both always keep their place, so a second tap never undoes the first.
                LRow("Move up", enabled = at > 0, onClick = { vm.moveRitual(s.id, -1) })
                LRow("Move down", enabled = at in 0 until rituals.lastIndex, onClick = { vm.moveRitual(s.id, 1) })
                LRow("Remove ritual", onClick = { vm.removeRitual(s.id) })
            }
            is Sheet.AppMenu -> SheetScroll {
                SheetTitle(s.app.fullName)
                val slots by vm.slots.collectAsState()
                val apps by vm.apps.collectAsState()
                val onHome = slots.any { word ->
                    val app = (word as? HomeSlot.App)?.findIn(apps)
                    app?.packageName == s.app.packageName && app?.userSerial == s.app.userSerial
                }
                if (!onHome) {
                    val full = slots.size >= MAX_HOME_WORDS
                    LRow("Add to home", detail = if (full) HOME_FULL else null, enabled = !full, onClick = {
                        vm.putSlot(null, HomeSlot.App.of(s.app))
                        vm.closeSheet()
                    })
                }
                PauseRow(vm, s.app.packageName)
                LRow("App info", onClick = { vm.closeSheet(); vm.appInfo(s.app) })
                LRow("Uninstall", onClick = { vm.closeSheet(); vm.uninstall(s.app) })
            }
        }
    } }
}

@Composable
fun SheetTitle(text: String, detail: String? = null) {
    Column(Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s8)) {
        // Never cut: a number or a ritual is sometimes what's being confirmed.
        LText(text, Light.type.title, modifier = Modifier.semantics { heading() })
        if (detail != null) LText(detail, Light.type.caption, color = Light.palette.inkSoft)
    }
}

@Composable
private fun HomeMenu(vm: LightOsViewModel) {
    val surface by vm.surface.collectAsState()
    val layout by vm.homeLayout.collectAsState()
    SheetTitle("Home")
    SurfacePicker(current = surface, onPick = vm::setSurface)
    Spacer(Modifier.size(Space.s8))
    LRow("Arrange words", detail = arrangement(layout), onClick = { vm.openSheet(Sheet.ArrangeWords) })
    AddWordRow(vm)
    LRow("Today", onClick = { vm.open(Screen.Today) })
    LRow("Settings", onClick = { vm.open(Screen.Settings) })
}

const val HOME_FULL = "Home is full. Remove a word first."

fun arrangement(layout: HomeLayoutConfig) = "${layout.align.label}, ${layout.placement.label}"

/** Says when home is full before anything is chosen. */
@Composable
fun AddWordRow(vm: LightOsViewModel, detail: String? = null, trailing: String? = null) {
    val slots by vm.slots.collectAsState()
    val full = slots.size >= MAX_HOME_WORDS
    LRow(
        "Add a word",
        detail = if (full) HOME_FULL else detail,
        trailing = trailing.takeIf { !full },
        enabled = !full,
        onClick = { vm.openSheet(Sheet.PickSlot(null)) },
    )
}

/** Short, with nothing dimmed, so the words can be seen moving behind it. */
@Composable
private fun ArrangeWords(vm: LightOsViewModel) {
    val layout by vm.homeLayout.collectAsState()
    SheetTitle("Arrange words")
    // Where the sheet would hide them, a small picture moves instead.
    val hidden = LocalDensity.current.fontScale > 1.3f || LocalConfiguration.current.screenHeightDp < 720
    if (hidden) ArrangementPicture(layout)
    SectionLabel("Alignment", top = Space.s8, bottom = 0.dp)
    OptionPillRow(
        options = HomeAlign.entries.map { it to it.label },
        selected = layout.align,
        onSelect = vm::setHomeAlign,
    )
    SectionLabel("Position", top = Space.s8, bottom = 0.dp)
    OptionPillRow(
        options = HomePlacement.entries.map { it to it.label },
        selected = layout.placement,
        onSelect = vm::setHomePlacement,
    )
}

/** Home as seven lines, placed as the words are. */
@Composable
private fun ArrangementPicture(layout: HomeLayoutConfig) {
    val p = Light.palette
    Box(Modifier.fillMaxWidth().padding(vertical = Space.s4), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(width = 64.dp, height = 104.dp).drawBehind {
                val line = 1.dp.toPx()
                drawRoundRect(p.inkFaint, cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(line))
                val inset = 10.dp.toPx()
                val step = 8.dp.toPx()
                val free = size.height - inset * 2 - step * 6
                val top = inset + free * layout.placement.run { topWeight / (topWeight + bottomWeight) }
                listOf(26, 34, 22, 24, 20, 28, 32).forEachIndexed { i, dp ->
                    val width = dp.dp.toPx()
                    val room = size.width - inset * 2 - width
                    val x = inset + when (layout.align) {
                        HomeAlign.Left -> 0f
                        HomeAlign.Center -> room / 2
                        HomeAlign.Right -> room
                    }
                    val y = top + step * i
                    drawLine(p.ink, Offset(x, y), Offset(x + width, y), 2.dp.toPx(), StrokeCap.Round)
                }
            },
        )
    }
}

/** Opened only from Settings. Home itself never explains or hints. */
@Composable
private fun Gestures() {
    SheetTitle("Gestures")
    listOf(
        "Swipe up for the next page. On the last page, swipe up for all apps.",
        "Swipe down for the previous page. On the first page, swipe down for notifications.",
        "Swipe a word right for its actions.",
        "Touch the side edge to browse by letter.",
        "Long-press a word to change it. Long-press empty space for Home options.",
    ).forEach {
        LText(
            it, Light.type.body,
            modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
        )
    }
}

/** Only what the owner chose. It never says how often an app was opened. */
@Composable
private fun PausedApps(vm: LightOsViewModel) {
    val paused by vm.paused.collectAsState()
    val apps by vm.apps.collectAsState()
    // An app turned off here stays listed, so it can be turned back on.
    val listed = remember { vm.paused.value }
    val copies = remember(apps) { apps.filter { it.packageName in listed }.groupBy { it.packageName } }
    SheetTitle("Pause first")
    if (listed.isEmpty()) {
        LText(
            "To pause an app, long-press it in the app list or on home.",
            Light.type.body, color = Light.palette.inkSoft,
            modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
        )
        return
    }
    copies.map { (packageName, all) ->
        val own = all.firstOrNull { it.profileName == null }
        Triple(packageName, (own ?: all.first()).fullName, own != null && all.any { it.profileName != null })
    }.sortedBy { it.second.lowercase() }.forEach { (packageName, name, both) ->
        val on = packageName in paused
        LRow(
            name,
            detail = if (both) "This covers your work and personal copies." else null,
            trailing = if (on) "On" else "Off",
            checked = on,
            onClick = { vm.setPaused(packageName, !on) },
        )
    }
    // Before the apps have loaded, none of them are known to be gone.
    if (apps.isNotEmpty()) (listed - copies.keys).filter { it in paused }.forEach { packageName ->
        LRow("App not installed", trailing = "Remove", onTrailing = { vm.setPaused(packageName, false) })
    }
}

@Composable
fun <T> OptionPillRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val p = Light.palette
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutterTool, vertical = Space.s8),
        horizontalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val amount = onAmount(isSelected).value.coerceIn(0f, 1f)
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = Space.action)
                    .semantics { this.selected = isSelected }
                    .border(lerp(1.dp, 2.dp, amount), lerp(p.inkFaint, p.ink, amount), Shapes.pill)
                    .background(p.ink.copy(alpha = 0.12f * amount), Shapes.pill)
                    .pressable(role = Role.RadioButton) { onSelect(value) }
                    .padding(vertical = Space.s12),
                contentAlignment = Alignment.Center,
            ) {
                LText(
                    label,
                    Light.type.label,
                    color = if (isSelected) p.ink else p.inkSoft,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Five swatches in equal columns, each in its surface's own ground and ink. Large text gets rows of three. */
@Composable
fun SurfacePicker(current: Surface, onPick: (Surface) -> Unit) {
    val large = LocalDensity.current.fontScale > 1.3f
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool, vertical = Space.s8),
        verticalArrangement = Arrangement.spacedBy(Space.s16),
    ) {
        val columns = if (large) 3 else Surface.entries.size
        Surface.entries.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { s -> Swatch(s, selected = s == current, Modifier.weight(1f)) { onPick(s) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Swatch(s: Surface, selected: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val p = Light.palette
    val sp = paletteFor(s)
    val amount = onAmount(selected).value.coerceIn(0f, 1f)
    // The sample is a picture of the surface, so it fits its circle at every text size.
    val sample = with(LocalDensity.current) { 12.5.dp.toSp() }
    Column(
        modifier
            .semantics { this.selected = selected }
            .pressable(role = Role.RadioButton, onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .border(lerp(1.dp, 2.dp, amount), lerp(p.inkFaint, p.ink, amount), Shapes.pill)
                .padding(4.dp)
                .then(
                    if (s == Surface.Glass) Modifier.background(GlassSwatch, Shapes.pill)
                    else Modifier.background(sp.ground, Shapes.pill)
                ),
            contentAlignment = Alignment.Center,
        ) {
            // Not LText: the current surface's shadow doesn't belong on another's swatch.
            BasicText(
                "Aa",
                style = Light.type.caption.merge(TextStyle(color = sp.ink, fontSize = sample)),
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
        LText(
            s.label, Light.type.caption.merge(TextStyle(textAlign = TextAlign.Center)),
            color = if (selected) p.ink else p.inkSoft,
            maxLines = 2,
            modifier = Modifier.padding(top = Space.s4),
        )
    }
}

/** The owner's own SearXNG server. Its results then show in LightOS instead of the browser. */
@Composable
private fun SearchServerSheet(vm: LightOsViewModel) {
    val saved = remember { vm.searchServer.value.orEmpty() }
    var address by remember { mutableStateOf(saved) }
    var wrong by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun save() { wrong = !vm.saveSearchServer(address) }

    SheetTitle("Search server")
    Column(Modifier.padding(horizontal = Space.gutterTool), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
        Field(
            value = address,
            onValueChange = { address = it; wrong = false },
            placeholder = "search.example.com",
            label = "Your SearXNG address",
            style = Light.type.body,
            focusRequester = focus,
            capitalization = KeyboardCapitalization.None,
            onSubmit = ::save,
        )
        LText(
            if (wrong) "Use an https:// address, with no sign-in in it."
            else "Web results then show here as words, and each opens its page. What you search for is sent only to this server, and only when you search. Its JSON format has to be turned on.",
            Light.type.caption, color = if (wrong) Light.palette.ink else Light.palette.inkSoft,
            modifier = Modifier.padding(top = Space.s4),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (saved.isNotEmpty()) {
                TextAction("Remove", Modifier.offset(x = -Space.s12)) { vm.clearSearchServer() }
            }
            Spacer(Modifier.weight(1f))
            TextAction("Cancel", color = Light.palette.inkSoft) { vm.closeSheet() }
            Spacer(Modifier.size(Space.s8))
            if (address.isNotBlank()) PrimaryAction("Save", onClick = ::save)
            else LText(
                "Save", Light.type.label, color = Light.palette.inkFaint,
                modifier = Modifier
                    .semantics { disabled() }
                    .padding(horizontal = Space.s24, vertical = Space.s16),
            )
        }
    }
}

/** Typed, never read from the phone's location. */
@Composable
private fun WeatherPlace(vm: LightOsViewModel, ask: Boolean) {
    val saved = remember { vm.weatherPlace.value.orEmpty() }
    var place by remember { mutableStateOf(vm.forms.weatherPlace ?: saved) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ready = place.isNotBlank()

    SheetTitle("Weather place")
    Column(Modifier.padding(horizontal = Space.gutterTool), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
        Field(
            value = place,
            onValueChange = {
                place = it
                vm.forms = vm.forms.copy(weatherPlace = it.takeIf { new -> new != saved })
            },
            placeholder = "Portland, Maine",
            label = "City, and its state or country",
            style = Light.type.body,
            focusRequester = focus,
            capitalization = KeyboardCapitalization.Words,
            onSubmit = { vm.saveWeatherPlace(place, ask) },
        )
        LText(
            "Saved on this phone. It’s only sent to Open-Meteo when you ask for the weather.",
            Light.type.caption, color = Light.palette.inkSoft,
            modifier = Modifier.padding(top = Space.s4),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (saved.isNotEmpty()) {
                TextAction("Clear", Modifier.offset(x = -Space.s12)) { vm.clearWeatherPlace() }
            }
            Spacer(Modifier.weight(1f))
            TextAction("Cancel", color = Light.palette.inkSoft) {
                vm.forms = vm.forms.copy(weatherPlace = null)
                vm.closeSheet()
            }
            Spacer(Modifier.size(Space.s8))
            if (ready) PrimaryAction("Save") { vm.saveWeatherPlace(place, ask) }
            else LText(
                "Save", Light.type.label, color = Light.palette.inkFaint,
                modifier = Modifier
                    .semantics { disabled() }
                    .padding(horizontal = Space.s24, vertical = Space.s16),
            )
        }
    }
}

/** Reads as one sentence: after I…, I will…, I'm becoming…. Only the middle is needed. */
@Composable
private fun EditRitual(vm: LightOsViewModel, id: Long?) {
    val start = remember(id) { vm.rituals.value.firstOrNull { it.id == id } }
    val saved = remember(id) { RitualDraft(start?.cue.orEmpty(), start?.title.orEmpty(), start?.becoming.orEmpty()) }
    var form by remember(id) { mutableStateOf(vm.forms.rituals[id ?: FormDrafts.NEW_RITUAL] ?: saved) }
    fun keep(new: RitualDraft) {
        form = new
        vm.forms = vm.forms.withRitual(id, new.takeIf { it != saved })
    }
    val focus = LocalFocusManager.current
    val ready = form.title.isNotBlank()

    fun save() {
        if (!ready) return
        vm.saveRitual(id, form.title, form.cue, form.becoming)
        vm.forms = vm.forms.withRitual(id, null)
        vm.closeSheet()
    }

    SheetTitle(if (id == null) "Add a ritual" else "Edit ritual")
    Column(
        Modifier.padding(horizontal = Space.gutterTool),
        verticalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        Field(
            form.cue, { keep(form.copy(cue = it)) }, "pour my coffee",
            label = "After I… (optional)", style = Light.type.body, imeAction = ImeAction.Next,
            onSubmit = { focus.moveFocus(FocusDirection.Down) }, capitalization = KeyboardCapitalization.None,
        )
        Field(
            form.title, { keep(form.copy(title = it)) }, "read one page",
            label = "I will…", style = Light.type.body, imeAction = ImeAction.Next,
            onSubmit = { focus.moveFocus(FocusDirection.Down) }, capitalization = KeyboardCapitalization.None,
        )
        LText(
            "Keep it to about two minutes. You can always do more.",
            Light.type.caption, color = Light.palette.inkSoft,
            modifier = Modifier.padding(top = Space.s4),
        )
        Field(
            form.becoming, { keep(form.copy(becoming = it)) }, "a reader",
            label = "I’m becoming… (optional)", style = Light.type.body,
            onSubmit = ::save, capitalization = KeyboardCapitalization.None,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = Space.s12),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction("Cancel", color = Light.palette.inkSoft) {
                vm.forms = vm.forms.withRitual(id, null)
                vm.closeSheet()
            }
            Spacer(Modifier.size(Space.s8))
            if (ready) PrimaryAction("Save") { save() }
            else LText(
                "Save", Light.type.label, color = Light.palette.inkFaint,
                modifier = Modifier
                    .semantics { disabled() }
                    .padding(horizontal = Space.s24, vertical = Space.s16),
            )
        }
    }
}

@Composable
private fun PauseRow(vm: LightOsViewModel, packageName: String) {
    val paused by vm.paused.collectAsState()
    val on = packageName in paused
    LRow(
        "Pause first",
        detail = "Asks before LightOS opens it. You can always say yes.",
        trailing = if (on) "On" else "Off",
        checked = on,
        onClick = { vm.setPaused(packageName, !on) },
    )
}

@Composable
private fun WordMenu(vm: LightOsViewModel, index: Int) {
    val slots by vm.slots.collectAsState()
    val slot = slots.getOrNull(index) ?: return
    var renaming by remember(index) { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }
    val perPage by vm.wordsPerPage.collectAsState()
    var name by remember(index) {
        mutableStateOf(vm.forms.rename?.takeIf { it.word == slot }?.name ?: slot.label)
    }
    fun rename() {
        vm.renameSlot(index, name)
        vm.forms = vm.forms.copy(rename = null)
        vm.closeSheet()
    }

    val apps by vm.apps.collectAsState()
    // A word can be called anything, so say what it opens.
    val opens = when (slot) {
        is HomeSlot.Tool -> "LightOS tool"
        is HomeSlot.App -> slot.findIn(apps)
            ?.fullName?.takeIf { it != slot.label }?.let { "Opens $it" }
    }
    SheetTitle(slot.label, opens)
    LText(
        "Word ${index + 1} of ${slots.size} · Page ${index / perPage + 1}",
        Light.type.caption, color = Light.palette.inkSoft,
        modifier = Modifier
            .padding(horizontal = Space.gutterTool)
            .padding(bottom = Space.s8)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
    // The sheet can cover the word, so it's shown here between its neighbors. The sheet
    // rests on the bottom edge, so this pushes up and the rows stay under the thumb.
    if (moved && !renaming) {
        Column(Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s8).clearAndSetSemantics { }) {
            (index - 1..index + 1).forEach { i ->
                slots.getOrNull(i)?.let {
                    LText(
                        it.label, Light.type.label, maxLines = 1,
                        color = if (i == index) Light.palette.ink else Light.palette.inkSoft,
                    )
                }
            }
        }
    }
    if (renaming) {
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { fr.requestFocus() }
        Column(Modifier.padding(horizontal = Space.gutterTool)) {
            Field(
                value = name,
                onValueChange = {
                    name = it
                    vm.forms = vm.forms.copy(rename = RenameDraft(slot, it).takeIf { d -> d.name != slot.label })
                },
                placeholder = "Word",
                style = Light.type.item, focusRequester = fr,
                onSubmit = ::rename,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = Space.s12),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextAction("Cancel", color = Light.palette.inkSoft) {
                    vm.forms = vm.forms.copy(rename = null)
                    name = slot.label
                    renaming = false
                }
                Spacer(Modifier.size(Space.s8))
                PrimaryAction("Save") { rename() }
            }
        }
    } else {
        LRow("Change what it opens", onClick = { vm.openSheet(Sheet.PickSlot(index)) })
        LRow("Rename", onClick = { renaming = true })
        if (slot is HomeSlot.App) PauseRow(vm, slot.packageName)
        fun move(by: Int) {
            moved = true
            vm.moveSlot(index, by)
            vm.openSheet(Sheet.Word(index + by))
        }
        // Both always keep their place, so a second tap never undoes the first.
        LRow("Move up", enabled = index > 0, onClick = { move(-1) })
        LRow("Move down", enabled = index < slots.lastIndex, onClick = { move(1) })
        LRow("Remove from home", onClick = { vm.removeSlot(index); vm.closeSheet() })
    }
}

@Composable
private fun PickSlot(vm: LightOsViewModel, index: Int?) {
    val apps by vm.apps.collectAsState()
    var query by remember { mutableStateOf("") }
    val tools = remember(query) {
        ToolId.entries.filter { query.isBlank() || AppSearch.score(AppSearch.normalize(query), it.listName) != null }
    }
    val ranked = remember(apps, query) { AppSearch.rank(query, apps) }

    SheetTitle(if (index == null) "Add a word" else "Choose what opens")
    Column(Modifier.fillMaxHeight(0.8f)) {
        Box(Modifier.padding(horizontal = Space.gutterTool)) {
            Field(value = query, onValueChange = { query = it }, placeholder = "Search apps and tools", style = Light.type.body)
        }
        LazyColumn(Modifier.weight(1f)) {
            items(ranked.size, key = { ranked[it].key }) { i ->
                val app = ranked[i]
                LRow(app.fullName, onClick = {
                    vm.putSlot(index, HomeSlot.App.of(app)); vm.closeSheet()
                })
            }
            if (ranked.isEmpty() && tools.isEmpty() && query.isNotBlank()) item {
                LText(
                    "No app or tool matches “${query.trim()}”. Try the full name.",
                    Light.type.body, color = Light.palette.inkSoft,
                    modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s16),
                )
            }
            // Your apps come first.
            if (tools.isNotEmpty()) item { SectionLabel("LightOS tools") }
            items(tools.size) { i ->
                val tool = tools[i]
                LRow(tool.listName, onClick = {
                    vm.putSlot(index, HomeSlot.Tool(tool)); vm.closeSheet()
                })
            }
        }
    }
}

/** Calls, texts and other irreversible actions: everything shown verbatim, verb on the button. */
@Composable
fun ConfirmSheet(vm: LightOsViewModel, onCover: (() -> Float) -> Unit) {
    val req by vm.confirm.collectAsState()
    SheetHost(item = req, onDismiss = { vm.respondConfirmation(false) }, onCover = onCover) { r ->
        SheetTitle(r.title)
        LText(
            r.body, Light.type.body,
            // A long message scrolls, so its buttons are never pushed off screen.
            modifier = Modifier
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.gutterTool, vertical = Space.s8),
        )
        r.caution?.let {
            LText(
                it, Light.type.caption, color = Light.palette.inkSoft,
                modifier = Modifier.padding(horizontal = Space.gutterTool),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool, vertical = Space.s12),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction("Cancel", color = Light.palette.inkSoft) { vm.respondConfirmation(false) }
            Spacer(Modifier.size(Space.s8))
            PrimaryAction(r.verb, color = if (r.danger) Light.palette.danger else Light.palette.ink) { vm.respondConfirmation(true) }
        }
    }
}
