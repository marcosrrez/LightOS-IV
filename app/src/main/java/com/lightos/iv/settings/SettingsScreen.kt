package com.lightos.iv.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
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
import com.lightos.iv.home.visibleElementsSummary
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

    var editing by remember { mutableStateOf(false) }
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

    ToolFrame("Settings") {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionLabel("Surface")
            SurfacePicker(current = surface, onPick = vm::setSurface)

            SectionLabel("Home")
            LRow(
                "Layout",
                detail = "${layout.align.label} · ${layout.placement.label} · ${visibleElementsSummary(layout)}",
                onClick = { vm.openSheet(Sheet.HomeCustomize) },
            )
            if (slots.size < MAX_HOME_WORDS) {
                LRow(
                    "Add a word",
                    detail = "To change or remove a word, long-press it on your home screen",
                    onClick = { vm.openSheet(Sheet.PickSlot(null)) },
                )
            }

            SectionLabel("Tools")
            LRow(
                "Open Today automatically",
                detail = "Once each morning and once each evening",
                trailing = if (autoReport) "On" else "Off",
                checked = autoReport,
                titleColor = if (autoReport) p.ink else p.inkSoft,
                onClick = { vm.setAutoReport(!autoReport) },
            )

            val noteCount = notes.size
            val canExport = notesProblem != NotesProblem.Unreadable && (noteCount > 0 || unreadable.isNotEmpty())
            LRow(
                "Export notes",
                detail = when {
                    notesProblem != null -> notesProblem?.message
                    canExport -> "Saves them all as one Markdown file. They also stay here."
                    else -> "There are no notes to export"
                },
                trailing = if (noteCount > 0) "$noteCount" else null,
                titleColor = if (canExport) p.ink else p.inkSoft,
                onClick = if (canExport) ({
                    runCatching { exportTo.launch("LightOS notes ${LocalDate.now()}.md") }
                        .onFailure { vm.warn("No app can save the file.") }
                    Unit
                }) else null,
            )

            LRow(
                "Assistant",
                detail = if (cfg.isReady) "Uses ${cfg.model}" else "Optional. Search works without it.",
                trailing = if (editing) "Close" else if (cfg.isReady) "Edit" else "Set up",
                trailingColor = p.ink,
                onClick = { editing = !editing },
            )
            if (editing) {
                Column(Modifier.padding(horizontal = Space.gutterTool), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                    LText(
                        "Works with any OpenAI-compatible service. What you ask is sent there, along with basic phone details and your next event. If your request needs them, so are your app list, today's schedule or recent notes.",
                        t.caption, color = p.inkSoft,
                    )
                    Field(baseUrl, { baseUrl = it; keepAssistant() }, "https://", label = "Service address", imeAction = ImeAction.Next, capitalization = KeyboardCapitalization.None)
                    Field(model, { model = it; keepAssistant() }, "Model name", label = "Model", imeAction = ImeAction.Next, capitalization = KeyboardCapitalization.None)
                    Field(apiKey, { apiKey = it; vm.keyDraft = it.takeIf { k -> k != cfg.apiKey } }, "Blank only for a server on this phone", label = "API key", secret = true, capitalization = KeyboardCapitalization.None)
                    Row(Modifier.fillMaxWidth().padding(top = Space.s8), horizontalArrangement = Arrangement.End) {
                        if (baseUrl != cfg.baseUrl || model != cfg.model || apiKey != cfg.apiKey) {
                            TextAction("Cancel", color = p.inkSoft) {
                                forgetAssistant()
                                baseUrl = cfg.baseUrl
                                model = cfg.model
                                apiKey = cfg.apiKey
                                editing = false
                            }
                            Spacer(Modifier.size(Space.s8))
                        }
                        PrimaryAction("Save assistant") {
                            forgetAssistant()
                            vm.setAgentConfig(AgentConfig(baseUrl.trim(), model.trim(), apiKey.trim()))
                            editing = false
                        }
                    }
                }
            }

            SectionLabel("Permissions")
            key(refresh + arrivals) {
                listOf(
                    Triple("Calendar", "For Today and the assistant", Manifest.permission.READ_CALENDAR),
                    Triple("Phone calls", "The assistant can call after you confirm", Manifest.permission.CALL_PHONE),
                    Triple("Text messages", "The assistant can text after you confirm", Manifest.permission.SEND_SMS),
                ).forEach { (title, detail, permission) ->
                    PermissionRow(vm, title, detail, permission, granted(permission)) { ask.launch(arrayOf(permission)) }
                }
            }

            SectionLabel("System")
            LRow("Default home app", detail = "Choose LightOS as your home screen", onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
            LRow("About", detail = "LightOS ${BuildConfig.VERSION_NAME}. Fonts: Public Sans and Newsreader (SIL Open Font License).")
            Spacer(Modifier.size(Space.s48))
        }
    }
}

@Composable
private fun key(k: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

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
