package com.lightos.iv.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.core.content.ContextCompat
import com.lightos.iv.BuildConfig
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.Sheet
import com.lightos.iv.data.AgentConfig
import com.lightos.iv.data.AssistantDraft
import com.lightos.iv.data.MAX_HOME_WORDS
import com.lightos.iv.data.NotesProblem
import com.lightos.iv.design.Expand
import com.lightos.iv.design.Field
import com.lightos.iv.design.LRow
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.PrimaryAction
import com.lightos.iv.design.SectionLabel
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.ToolFrame
import com.lightos.iv.home.SurfacePicker
import com.lightos.iv.home.AddWordRow
import com.lightos.iv.home.arrangement
import java.time.LocalDate

@Composable
fun SettingsScreen(vm: LightOsViewModel) {
    val p = Light.palette
    val t = Light.type
    val context = LocalContext.current
    val surface by vm.surface.collectAsState()
    val layout by vm.homeLayout.collectAsState()
    val slots by vm.slots.collectAsState()
    val autoReport by vm.autoReport.collectAsState()
    val cfg by vm.agentConfig.collectAsState()

    val paused by vm.paused.collectAsState()
    val weatherPlace by vm.weatherPlace.collectAsState()
    val searchKey by vm.searchKey.collectAsState()

    var editing by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf<Pair<AgentConfig.Part, String>?>(null) }
    val focus = remember { AgentConfig.Part.entries.associateWith { FocusRequester() } }
    var baseUrl by remember(cfg) { mutableStateOf(vm.forms.assistant?.baseUrl ?: cfg.baseUrl) }
    var model by remember(cfg) { mutableStateOf(vm.forms.assistant?.model ?: cfg.model) }
    var apiKey by remember(cfg) { mutableStateOf(vm.keyDraft ?: cfg.apiKey) }
    fun keepAssistant() {
        vm.forms = vm.forms.copy(
            assistant = AssistantDraft(baseUrl, model).takeIf { baseUrl != cfg.baseUrl || model != cfg.model },
        )
    }
    fun forgetAssistant() {
        vm.forms = vm.forms.copy(assistant = null)
        vm.keyDraft = null
    }

    val notes by vm.notes.collectAsState()
    val notesProblem by vm.notesProblem.collectAsState()
    val unreadable by vm.unreadableNotes.collectAsState()
    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) vm.exportNotes(uri)
    }

    var refresh by remember { mutableIntStateOf(0) }
    fun granted(perm: String) = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        result.forEach { (permission, allowed) -> vm.onPermission(permission, allowed) }
        refresh++
    }
    // Access can also change in Android's settings, so look again on every return.
    val arrivals by vm.arrivals.collectAsState()

    val look = refresh + arrivals
    val inbox by vm.inbox.collectAsState()
    @Composable
    fun Access(title: String, detail: String, permission: String) {
        val allowed = remember(look) { granted(permission) }
        PermissionRow(vm, title, detail, permission, allowed) { ask.launch(arrayOf(permission)) }
    }

    ToolFrame("Settings") {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Heading("Surface", first = true)
            SurfacePicker(current = surface, onPick = vm::setSurface)

            Heading("Home")
            LRow("Arrange words", detail = arrangement(layout), trailing = "Open", onClick = vm::arrangeWords)
            ShownRow("Time", "Tap it for your alarms", layout.showClock, vm::setShowClock)
            ShownRow("Date", "Tap it for Today", layout.showDate, vm::setShowDate)
            ShownRow("Focus countdown", "Minutes left, only while a timer runs", layout.showFocus, vm::setShowFocus)
            ShownRow(
                "Who’s waiting",
                "Names who wrote, under the date, when Focus isn’t running. Needs Messages, under Today.",
                layout.showWaiting, vm::setShowWaiting,
            )
            LRow(
                "Search or ask",
                detail = "How it looks at the bottom of home",
                trailing = if (layout.showSearch) layout.searchStyle.label else "Hidden",
                onClick = { vm.openSheet(Sheet.SearchLook) },
            )
            AddWordRow(
                vm,
                detail = "${slots.size} of $MAX_HOME_WORDS words. Long-press one on home to change it.",
                trailing = "Open",
            )
            LRow(
                "Gestures",
                detail = "See how to move around LightOS",
                trailing = "Open",
                onClick = { vm.openSheet(Sheet.Gestures) },
            )

            Heading("Today")
            LRow(
                "Open automatically",
                detail = "The first time you see home each morning and evening",
                trailing = if (autoReport) "On" else "Off",
                checked = autoReport,
                onClick = { vm.setAutoReport(!autoReport) },
            )
            Access(
                "Calendar access",
                "Shows your events in Today. The assistant can use them if you set it up.",
                Manifest.permission.READ_CALENDAR,
            )
            val messages = remember(look, inbox.listening) { vm.messagesAllowed() }
            LRow(
                "Messages",
                detail = "Shows who wrote in Today, and lets you reply there or from search. " +
                    "Notifications are read on this phone and never kept.",
                trailing = if (messages) "Allowed" else "Allow",
                trailingColor = if (messages) p.inkSoft else p.ink,
                clickLabel = "open phone settings",
                onClick = vm::openMessagesAccess,
            )

            Heading("Apps")
            LRow(
                "Pause first",
                detail = "Apps that ask before LightOS opens them",
                trailing = when (paused.size) {
                    0 -> "None"
                    1 -> "1 app"
                    else -> "${paused.size} apps"
                },
                onClick = { vm.openSheet(Sheet.PausedApps) },
            )

            Heading("Search")
            LRow(
                "Weather place",
                detail = weatherPlace ?: "Used when you don’t name a place",
                trailing = if (weatherPlace == null) "Choose" else "Change",
                onClick = { vm.openSheet(Sheet.WeatherPlace(ask = false)) },
            )
            LRow(
                "Web results",
                detail = if (searchKey != null) "Shown here, from Brave Search" else "Open in the browser",
                trailing = if (searchKey == null) "Add key" else "Change",
                onClick = { vm.openSheet(Sheet.SearchKey) },
            )

            Heading("Assistant")
            LRow(
                "Assistant",
                detail = if (cfg.isReady) "Uses ${cfg.model}" else "Optional. Search works without it.",
                trailing = if (editing) "Close" else if (cfg.isReady) "Edit" else "Set up",
                trailingColor = p.ink,
                onClick = { editing = !editing },
            )
            Expand(editing) {
                Column(Modifier.padding(horizontal = Space.gutterTool), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                    LText(
                        "Works with Claude, or any OpenAI-compatible service. What you ask is sent there, along with basic phone details and your next event. If your request needs them, so are your app list, today’s schedule, recent notes, the messages waiting for you or matching contacts.",
                        t.caption, color = p.inkSoft,
                    )
                    if (AgentConfig(baseUrl).isClaude) {
                        LText(
                            "Claude uses your own API key, and Anthropic bills it separately from your Claude plan. Max, Ultra and Team plans include monthly API credits you can claim for it.",
                            t.caption, color = p.inkSoft,
                            modifier = Modifier.padding(top = Space.s8),
                        )
                        TextAction("Get an API key", Modifier.offset(x = -Space.s12)) {
                            vm.openLink("https://platform.claude.com/settings/keys")
                        }
                    } else {
                        TextAction("Use Claude", Modifier.offset(x = -Space.s12)) {
                            baseUrl = AgentConfig.CLAUDE_URL
                            model = AgentConfig.CLAUDE_MODEL
                            // Another service's key must never be sent to Anthropic.
                            apiKey = ""
                            vm.keyDraft = "".takeIf { cfg.apiKey.isNotEmpty() }
                            missing = null
                            keepAssistant()
                        }
                    }
                    Field(
                        baseUrl, { baseUrl = it; missing = null; keepAssistant() }, "https://",
                        label = "Service address", imeAction = ImeAction.Next,
                        capitalization = KeyboardCapitalization.None, focusRequester = focus.getValue(AgentConfig.Part.Address),
                    )
                    Missing(missing, AgentConfig.Part.Address)
                    Field(
                        model, { model = it; missing = null; keepAssistant() }, "Model name",
                        label = "Model", imeAction = ImeAction.Next,
                        capitalization = KeyboardCapitalization.None, focusRequester = focus.getValue(AgentConfig.Part.Model),
                    )
                    Missing(missing, AgentConfig.Part.Model)
                    Field(
                        apiKey, { apiKey = it; missing = null; vm.keyDraft = it.takeIf { k -> k != cfg.apiKey } },
                        if (AgentConfig(baseUrl).isClaude) "From Claude Console" else "Blank only for a server on this phone",
                        label = "API key", secret = true,
                        capitalization = KeyboardCapitalization.None, focusRequester = focus.getValue(AgentConfig.Part.Key),
                    )
                    Missing(missing, AgentConfig.Part.Key)
                    Row(Modifier.fillMaxWidth().padding(top = Space.s8), horizontalArrangement = Arrangement.End) {
                        if (baseUrl != cfg.baseUrl || model != cfg.model || apiKey != cfg.apiKey) {
                            TextAction("Cancel", color = p.inkSoft) {
                                forgetAssistant()
                                baseUrl = cfg.baseUrl
                                model = cfg.model
                                apiKey = cfg.apiKey
                                missing = null
                                editing = false
                            }
                            Spacer(Modifier.size(Space.s8))
                        }
                        PrimaryAction("Save assistant") {
                            val new = AgentConfig(baseUrl.trim(), model.trim(), apiKey.trim())
                            missing = new.missing()
                            val part = missing?.first
                            if (part != null) focus.getValue(part).requestFocus()
                            else {
                                forgetAssistant()
                                vm.setAgentConfig(new)
                                editing = false
                            }
                        }
                    }
                    if (cfg.isReady) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextAction("Turn off assistant", Modifier.offset(x = Space.s12)) { vm.turnOffAssistant() }
                        }
                    }
                }
            }
            // Only once there's an assistant to use them, or something allowed to take back.
            if (cfg.isReady || remember(look) { granted(Manifest.permission.CALL_PHONE) }) {
                Access("Phone calls", "Only after you confirm each call", Manifest.permission.CALL_PHONE)
            }
            if (cfg.isReady || remember(look) { granted(Manifest.permission.SEND_SMS) }) {
                Access("Text messages", "Only after you confirm each text", Manifest.permission.SEND_SMS)
            }
            if (cfg.isReady || remember(look) { granted(Manifest.permission.READ_CONTACTS) }) {
                Access(
                    "Contacts",
                    "Lets the assistant find who you mean, and shows their name before a call or text",
                    Manifest.permission.READ_CONTACTS,
                )
            }

            Heading("Notes")
            val canExport = notesProblem != NotesProblem.Unreadable && (notes.isNotEmpty() || unreadable.isNotEmpty())
            LRow(
                "Export notes",
                detail = when {
                    notesProblem != null -> notesProblem?.message
                    canExport -> "Saves them all as one Markdown file. They also stay here."
                    else -> "There are no notes to export"
                },
                trailing = when (notes.size) {
                    0 -> null
                    1 -> "1 note"
                    else -> "${notes.size} notes"
                },
                enabled = canExport,
                onClick = {
                    runCatching { exportTo.launch("LightOS notes ${LocalDate.now()}.md") }
                        .onFailure { vm.warn("No app can save the file.") }
                },
            )

            Heading("About LightOS")
            LRow(
                "Home app",
                detail = "Change in phone settings",
                trailing = when (remember(look) { vm.isHomeApp() }) {
                    true -> "LightOS"
                    false -> "Not LightOS"
                    null -> "Open"
                },
                onClick = vm::openHomeAppSettings,
            )
            LRow(
                "Version",
                detail = "Fonts: Public Sans and Newsreader, under the SIL Open Font License.",
                trailing = BuildConfig.VERSION_NAME,
            )
            Spacer(Modifier.size(Space.s48))
        }
    }
}

@Composable
private fun Heading(text: String, first: Boolean = false) =
    SectionLabel(text, top = if (first) 0.dp else Space.s32, bottom = Space.s8)

@Composable
private fun ShownRow(title: String, detail: String, shown: Boolean, onChange: (Boolean) -> Unit) = LRow(
    title,
    detail = detail,
    trailing = if (shown) "Shown" else "Hidden",
    checked = shown,
    onClick = { onChange(!shown) },
)

/** What the field above still needs. */
@Composable
private fun Missing(missing: Pair<AgentConfig.Part, String>?, part: AgentConfig.Part) {
    if (missing != null && missing.first == part) LText(
        missing.second, Light.type.caption,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Once turned down, Android may not ask again, so the way on is its settings. */
@Composable
private fun PermissionRow(
    vm: LightOsViewModel,
    title: String,
    detail: String,
    permission: String,
    granted: Boolean,
    onAsk: () -> Unit,
) {
    val refused by vm.refused.collectAsState()
    LaunchedEffect(granted) { if (granted) vm.onPermission(permission, true) }
    val throughSettings = granted || permission in refused
    LRow(
        title,
        detail = if (!granted && throughSettings) "Not allowed. You can change this in phone settings." else detail,
        trailing = if (granted) "Allowed" else if (throughSettings) "Open settings" else "Allow",
        // Something to do is in ink; something already settled isn't.
        trailingColor = if (granted) Light.palette.inkSoft else Light.palette.ink,
        clickLabel = if (throughSettings) "open phone settings" else null,
        onClick = if (throughSettings) vm::openAppSettings else onAsk,
    )
}
