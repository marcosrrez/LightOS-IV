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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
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
import com.lightos.iv.design.paletteFor
import com.lightos.iv.design.pressable

@Composable
fun SheetLayer(vm: LightOsViewModel) {
    val sheet by vm.sheet.collectAsState()
    val resets by vm.resets.collectAsState()

    // A sheet left behind when LightOS was hidden is gone on return, not seen closing.
    key(resets) { SheetHost(item = sheet, onDismiss = vm::closeSheet) { s ->
        when (s) {
            Sheet.HomeMenu -> SheetScroll { HomeMenu(vm) }
            Sheet.HomeCustomize -> SheetScroll { HomeCustomizeSheet(vm) }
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
                if (at > 0) LRow("Move up", onClick = { vm.moveRitual(s.id, -1) })
                if (at in 0 until rituals.lastIndex) LRow("Move down", onClick = { vm.moveRitual(s.id, 1) })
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
                if (slots.size < MAX_HOME_WORDS && !onHome) {
                    LRow("Add to home", onClick = {
                        vm.putSlot(null, HomeSlot.App.of(s.app))
                        vm.closeSheet()
                        vm.whisper("Added ${s.app.name} to home")
                    })
                }
                PauseRow(vm, s.app.packageName)
                LRow("App info", onClick = { vm.closeSheet(); vm.appInfo(s.app) })
                LRow("Uninstall", titleColor = Light.palette.danger, onClick = { vm.closeSheet(); vm.uninstall(s.app) })
            }
        }
    } }
}

@Composable
fun SheetTitle(text: String, detail: String? = null) {
    Column(Modifier.padding(horizontal = Space.gutterTool).padding(bottom = Space.s8)) {
        LText(text, Light.type.title, maxLines = 1, modifier = Modifier.semantics { heading() })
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
    LRow(
        "Layout",
        detail = "${layout.align.label} · ${layout.placement.label} · ${visibleElementsSummary(layout)}",
        onClick = { vm.openSheet(Sheet.HomeCustomize) },
    )
    LRow("Add a word", onClick = { vm.openSheet(Sheet.PickSlot(null)) })
    LRow("Today", onClick = { vm.open(Screen.Today) })
    LRow("Settings", onClick = { vm.open(Screen.Settings) })
}

fun visibleElementsSummary(layout: HomeLayoutConfig): String {
    val parts = buildList {
        if (layout.showClock) add("Time")
        if (layout.showDate) add("Date")
        if (layout.showSearch) add("Search")
    }
    return if (parts.isEmpty()) "Words only" else parts.joinToString(", ")
}

@Composable
private fun HomeCustomizeSheet(vm: LightOsViewModel) {
    val layout by vm.homeLayout.collectAsState()
    SheetTitle("Layout")
    HomeLayoutControls(vm, layout)
}

@Composable
fun HomeLayoutControls(vm: LightOsViewModel, layout: HomeLayoutConfig) {
    val p = Light.palette

    SectionLabel("Alignment")
    OptionPillRow(
        options = HomeAlign.entries.map { it to it.label },
        selected = layout.align,
        onSelect = vm::setHomeAlign,
    )

    SectionLabel("Position")
    OptionPillRow(
        options = HomePlacement.entries.map { it to it.label },
        selected = layout.placement,
        onSelect = vm::setHomePlacement,
    )

    SectionLabel("On the home screen")
    LRow(
        "Time",
        detail = "Tap it for your alarms",
        trailing = if (layout.showClock) "Shown" else "Hidden",
        checked = layout.showClock,
        titleColor = if (layout.showClock) p.ink else p.inkSoft,
        onClick = { vm.setShowClock(!layout.showClock) },
    )
    LRow(
        "Date",
        detail = "Tap it for Today",
        trailing = if (layout.showDate) "Shown" else "Hidden",
        checked = layout.showDate,
        titleColor = if (layout.showDate) p.ink else p.inkSoft,
        onClick = { vm.setShowDate(!layout.showDate) },
    )
    LRow(
        "Focus countdown",
        detail = "Minutes left, only while a timer runs",
        trailing = if (layout.showFocus) "Shown" else "Hidden",
        checked = layout.showFocus,
        titleColor = if (layout.showFocus) p.ink else p.inkSoft,
        onClick = { vm.setShowFocus(!layout.showFocus) },
    )
    LRow(
        "Search or ask",
        detail = "When hidden, tapping the bottom still opens it",
        trailing = if (layout.showSearch) "Shown" else "Hidden",
        checked = layout.showSearch,
        titleColor = if (layout.showSearch) p.ink else p.inkSoft,
        onClick = { vm.setShowSearch(!layout.showSearch) },
    )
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
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = Space.action)
                    .semantics { this.selected = isSelected }
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) p.ink else p.rule, Shapes.pill)
                    .background(if (isSelected) p.ink.copy(alpha = 0.12f) else p.ground.copy(alpha = 0f), Shapes.pill)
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

/** Five swatches, each drawn in its own surface's ground and ink. Large text gets two rows. */
@Composable
fun SurfacePicker(current: Surface, onPick: (Surface) -> Unit) {
    val large = LocalDensity.current.fontScale > 1.3f
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.gutterTool, vertical = Space.s8),
        verticalArrangement = Arrangement.spacedBy(Space.s16),
    ) {
        Surface.entries.chunked(if (large) 3 else Surface.entries.size).forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (large) Arrangement.spacedBy(Space.s24) else Arrangement.SpaceBetween,
            ) {
                row.forEach { s -> Swatch(s, selected = s == current) { onPick(s) } }
            }
        }
    }
}

@Composable
private fun Swatch(s: Surface, selected: Boolean, onPick: () -> Unit) {
    val p = Light.palette
    val sp = paletteFor(s)
    // The sample is a picture of the surface, so it fits its circle at every text size.
    val sample = with(LocalDensity.current) { 12.5.dp.toSp() }
    Column(
        Modifier
            .semantics { this.selected = selected }
            .pressable(role = Role.RadioButton, onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .border(if (selected) 2.dp else 1.dp, if (selected) p.ink else p.rule, Shapes.pill)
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
            s.label, Light.type.caption,
            color = if (selected) p.ink else p.inkSoft,
            modifier = Modifier.padding(top = Space.s4),
        )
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
            label = "I'm becoming… (optional)", style = Light.type.body,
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
            Row(Modifier.fillMaxWidth().padding(top = Space.s12), horizontalArrangement = Arrangement.End) {
                TextAction("Cancel") {
                    vm.forms = vm.forms.copy(rename = null)
                    name = slot.label
                    renaming = false
                }
                PrimaryAction("Save") { rename() }
            }
        }
    } else {
        LRow("Change app", onClick = { vm.openSheet(Sheet.PickSlot(index)) })
        LRow("Rename", onClick = { renaming = true })
        if (slot is HomeSlot.App) PauseRow(vm, slot.packageName)
        if (index > 0) LRow("Move up", onClick = { vm.moveSlot(index, -1); vm.openSheet(Sheet.Word(index - 1)) })
        if (index < slots.lastIndex) LRow("Move down", onClick = { vm.moveSlot(index, 1); vm.openSheet(Sheet.Word(index + 1)) })
        LRow("Remove from home", titleColor = Light.palette.danger, onClick = { vm.removeSlot(index); vm.closeSheet() })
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

    SheetTitle(if (index == null) "Add a word" else "Choose an app")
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
fun ConfirmSheet(vm: LightOsViewModel) {
    val req by vm.confirm.collectAsState()
    SheetHost(item = req, onDismiss = { vm.respondConfirmation(false) }) { r ->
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
            TextAction("Cancel") { vm.respondConfirmation(false) }
            Spacer(Modifier.size(Space.s8))
            PrimaryAction(r.verb, color = if (r.danger) Light.palette.danger else Light.palette.ink) { vm.respondConfirmation(true) }
        }
    }
}
