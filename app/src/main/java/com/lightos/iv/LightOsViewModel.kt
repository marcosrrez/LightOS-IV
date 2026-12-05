package com.lightos.iv

import android.Manifest
import android.app.ActivityOptions
import android.app.Application
import android.app.role.RoleManager
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lightos.iv.agent.Agent
import com.lightos.iv.agent.AgentEvent
import com.lightos.iv.agent.ChatMessage
import com.lightos.iv.agent.ClaudeAgent
import com.lightos.iv.agent.DeviceContext
import com.lightos.iv.agent.LlmClient
import com.lightos.iv.agent.ToolHost
import com.lightos.iv.agent.ToolSpec
import com.lightos.iv.agent.ToolSteps
import com.lightos.iv.agent.fixedSystemPrompt
import com.lightos.iv.agent.phoneState
import com.lightos.iv.agent.buildSystemPrompt
import com.lightos.iv.answers.Answer
import com.lightos.iv.answers.Match
import com.lightos.iv.answers.Link
import com.lightos.iv.answers.BraveSearch
import com.lightos.iv.answers.AnswerClient
import com.lightos.iv.answers.WebBrief
import com.lightos.iv.reader.ClaudeReader
import com.lightos.iv.reader.Readable
import com.lightos.iv.reader.ReadablePage
import com.lightos.iv.reader.Reading
import com.lightos.iv.command.Lookup
import com.lightos.iv.command.PhonePage
import com.lightos.iv.command.Suggestion
import com.lightos.iv.command.WebSearch
import com.lightos.iv.data.AgentConfig
import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.CalEvent
import com.lightos.iv.data.CalendarDay
import com.lightos.iv.data.DailyReport
import com.lightos.iv.data.FormDrafts
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.data.HomeLayoutConfig
import com.lightos.iv.data.SearchSpot
import com.lightos.iv.data.SearchStyle
import com.lightos.iv.data.HomePlacement
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.data.MAX_HOME_WORDS
import com.lightos.iv.data.MAX_RITUALS
import com.lightos.iv.data.Note
import com.lightos.iv.data.NoteDraft
import com.lightos.iv.data.NotesProblem
import com.lightos.iv.data.Ritual
import com.lightos.iv.data.ToolId
import com.lightos.iv.data.WORDS_PER_PAGE
import com.lightos.iv.design.Surface
import com.lightos.iv.inbox.Inbox
import com.lightos.iv.inbox.InboxState
import com.lightos.iv.inbox.Waiting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale

enum class Screen { Home, Notes, Focus, Today, Settings, Protocol }

/** Bottom sheets. Only one is open at a time. */
sealed interface Sheet {
    data object HomeMenu : Sheet
    data object ArrangeWords : Sheet
    data object SearchLook : Sheet
    data object Gestures : Sheet
    data object PausedApps : Sheet
    /** [ask] when it was opened by asking for the weather, which then goes ahead. */
    data class WeatherPlace(val ask: Boolean) : Sheet
    data object SearchKey : Sheet
    data class Word(val index: Int) : Sheet
    data class PickSlot(val index: Int?) : Sheet // null = add a new word
    data class AppMenu(val app: AppEntry) : Sheet
    data class RitualMenu(val id: Long) : Sheet
    data class EditRitual(val id: Long?) : Sheet // null = add a new one
}

/** An app the owner chose to pause, waiting for their answer. [open] says whether it opened. */
class PauseRequest(val name: String, val open: () -> Boolean)

/** A lookup in progress, or its [answer]. */
/** [briefing] while Claude writes its sentence or two above web results. */
data class AnswerState(val answer: Answer? = null, val briefing: Boolean = false)

/** [caution] always stays in view. [danger] is only for what can't be brought back. */
data class ConfirmRequest(
    val title: String,
    val body: String,
    val verb: String,
    val caution: String? = null,
    val danger: Boolean = false,
)

/**
 * One quick action behind a home word. [leaves] means it opens something outside LightOS,
 * so home holds still and Android animates the trip.
 */
class WordAction(val label: String, val leaves: Boolean = false, val run: () -> Unit)

/** [id] counts up, so the same words said again are still a new message. */
data class WhisperMsg(
    val text: String,
    val id: Long,
    val stays: Boolean = false,
    /** A word to tap beside the text, such as Undo, and what it does. */
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
)

/** Problems whose message stays until it's dismissed or the problem is over. */
enum class Trouble { Notes, Export, AssistantKey }

/** What a result feels like. It follows what happened, not the tap. DESIGN.md §6. */
enum class Feel { Commit, Reject }

/** Signals the home layer reacts to (drawer close, reset). */
enum class HomeSignal { GoHome, Reset }

class LightOsViewModel(app: Application) : AndroidViewModel(app) {
    private val la = app as LightOsApp
    private val notesRepo = la.notesRepo
    private val appRepo = la.appRepo
    private val calendarRepo = la.calendarRepo
    private val deviceRepo = la.deviceRepo
    private val settingsRepo = la.settingsRepo
    private val focusCtl = la.focus

    val surface: StateFlow<Surface> = settingsRepo.surface
    val homeLayout: StateFlow<HomeLayoutConfig> = settingsRepo.homeLayout
    val agentConfig: StateFlow<AgentConfig> = settingsRepo.agentConfig
    val notes: StateFlow<List<Note>> = notesRepo.notes
    val notesProblem: StateFlow<NotesProblem?> = notesRepo.problem
    val unreadableNotes: StateFlow<List<String>> = notesRepo.unreadable
    val apps: StateFlow<List<AppEntry>> = appRepo.apps
    val focus: StateFlow<FocusState> = focusCtl.state
    val rituals: StateFlow<List<Ritual>> = settingsRepo.rituals
    val paused: StateFlow<Set<String>> = settingsRepo.paused
    val weatherPlace: StateFlow<String?> = settingsRepo.weatherPlace
    val searchKey: StateFlow<String?> = settingsRepo.searchKey

    /** Blank removes it, and web results open in the browser again. */
    fun saveSearchKey(typed: String) {
        val key = typed.trim().takeIf { it.isNotEmpty() }
        closeSheet()
        viewModelScope.launch {
            val kept = settingsRepo.setSearchKey(key)
            when {
                !kept -> warn("The key couldn’t be saved securely. It works until LightOS restarts.")
                key == null -> whisper("Web results open in the browser again")
                else -> whisper("Brave Search key saved")
            }
        }
    }
    val refused: StateFlow<Set<String>> = settingsRepo.refused
    val autoReport: StateFlow<Boolean> = settingsRepo.autoReport
    val slots: StateFlow<List<HomeSlot>> = settingsRepo.slots
        .map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settingsRepo.slots.value.orEmpty())

    /** False until the saved or first words are known, so home never asks for one too soon. */
    val wordsKnown: StateFlow<Boolean> = settingsRepo.slots
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settingsRepo.slots.value != null)

    // ---- Layers ----------------------------------------------------------------------
    private val stack = MutableStateFlow(listOf(Screen.Home))
    private val _screen = MutableStateFlow(Screen.Home)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _sheet = MutableStateFlow<Sheet?>(null)
    val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()

    private val _commandOpen = MutableStateFlow(false)
    val commandOpen: StateFlow<Boolean> = _commandOpen.asStateFlow()

    private val _confirm = MutableStateFlow<ConfirmRequest?>(null)
    val confirm: StateFlow<ConfirmRequest?> = _confirm.asStateFlow()
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private val confirmTurn = Mutex()
    private var confirmEnded = -CONFIRM_GAP

    private val _whisper = MutableStateFlow<WhisperMsg?>(null)
    val whisper: StateFlow<WhisperMsg?> = _whisper.asStateFlow()
    private var whisperJob: Job? = null
    private var whispers = 0L
    private val standing = LinkedHashMap<Trouble, WhisperMsg>()

    private val _pause = MutableStateFlow<PauseRequest?>(null)
    val pause: StateFlow<PauseRequest?> = _pause.asStateFlow()

    private val _answer = MutableStateFlow<AnswerState?>(null)
    val answer: StateFlow<AnswerState?> = _answer.asStateFlow()
    private var answerJob: Job? = null
    /** Replaced in tests, which never go online. */
    internal var findAnswer: suspend (Lookup) -> Answer? = AnswerClient()::find
    internal var findWeb: suspend (key: String, q: String) -> Answer? = AnswerClient()::web
    /** Claude's sentence or two from web results. Replaced in tests, which never reach Claude. */
    internal var writeBrief: suspend (AgentConfig, String, List<Link>) -> String? = WebBrief::write

    private val _homeSignals = MutableSharedFlow<HomeSignal>(extraBufferCapacity = 8)
    val homeSignals: SharedFlow<HomeSignal> = _homeSignals.asSharedFlow()

    private val _feels = MutableSharedFlow<Feel>(extraBufferCapacity = 8)
    val feels: SharedFlow<Feel> = _feels.asSharedFlow()
    private fun feel(feel: Feel) { _feels.tryEmit(feel) }

    private val _calendarDay = MutableStateFlow<Pair<LocalDate, CalendarDay>?>(null)
    /** Today's calendar and the day it was read for. Only ever in memory. */
    val calendarDay: StateFlow<Pair<LocalDate, CalendarDay>?> = _calendarDay.asStateFlow()
    private var reads = 0
    private var lastRead = 0

    private var onScreen = false
    /** The finished timer already spoken of, so it's said once. */
    private var finishSaid = focusCtl.state.value.finishedAt

    /** How many words fit on a page of home. Home sets it once it knows its size. */
    val wordsPerPage = MutableStateFlow(WORDS_PER_PAGE)

    /** Bumped when layers are cleared off screen, so nothing is seen closing on return. */
    private val _resets = MutableStateFlow(0)
    val resets: StateFlow<Int> = _resets.asStateFlow()

    /** Bumped each time LightOS comes back on screen, so Today can re-read the day. */
    private val _arrivals = MutableStateFlow(0)
    val arrivals: StateFlow<Int> = _arrivals.asStateFlow()
    private var arriving = false

    /** True when Today opened by itself as the daily report. */
    private val _reporting = MutableStateFlow(false)
    val reporting: StateFlow<Boolean> = _reporting.asStateFlow()
    private var openInstantly = false

    /** Notes was opened to write straight away. */
    private val _writeNote = MutableStateFlow(false)
    val writeNote: StateFlow<Boolean> = _writeNote.asStateFlow()

    /** An app was opened from the command panel: keep it still, and clear it once covered. */
    private var leavingFromCommand = false

    // ---- Assistant ---------------------------------------------------------------------
    private val _events = MutableStateFlow<List<AgentEvent>>(emptyList())
    val events: StateFlow<List<AgentEvent>> = _events.asStateFlow()
    private val _thinking = MutableStateFlow(false)
    val thinking: StateFlow<Boolean> = _thinking.asStateFlow()
    private var conversation: List<ChatMessage> = emptyList()
    private var claude: Pair<AgentConfig, ClaudeAgent>? = null
    private var agentJob: Job? = null

    private val host = ToolHost(
        context = getApplication(),
        notes = notesRepo,
        apps = appRepo,
        calendar = calendarRepo,
        device = deviceRepo,
        onStep = { },
        onConfirm = { confirm(ConfirmRequest(it.title, it.body, it.verb, it.caution)) },
        isPaused = { it in settingsRepo.paused.value },
        onSurface = { setSurface(it) },
        onHomeLayout = { settingsRepo.updateHomeLayout(it) },
        onTimerStart = { mins, _ -> focusCtl.start(mins) },
        onStatusBarLight = { },
        onStart = ::start,
        onDone = { feel(Feel.Commit) },
        onWebResults = { webResultsFor(it) },
        contacts = la.contactsRepo,
        onLookUp = { lookup -> remembered("look:$lookup") { findAnswer(lookup) } },
        weatherPlace = { settingsRepo.weatherPlace.value },
        onReply = { key, text -> sendReply(key, text) },
    )

    // ---- Waiting for you -----------------------------------------------------------------
    /** Messages and notifications waiting on the phone. Only ever in memory. */
    val inbox: StateFlow<InboxState> = Inbox.state

    fun messagesAllowed(): Boolean = Inbox.allowed(getApplication())

    /** Replies being written in Today, by conversation. Only in memory, like what they answer. */
    val replyDrafts = mutableMapOf<String, String>()

    fun openMessagesAccess() {
        // Not every phone has the page for one app; then the list of them.
        val opened = runCatching { start(Inbox.settingsIntent(getApplication())) }.isSuccess
        if (!opened) leaveTo(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Notification access couldn’t be opened.")
    }

    /** Opens the conversation in its app, or the app itself once the notification has gone. */
    fun openWaiting(w: Waiting) {
        val app = getApplication<Application>()
        val opened = unlessPaused(w.packageName, { w.app }) {
            Inbox.open(app, w.key) || runCatching {
                val intent = appRepo.launchIntentFor(w.packageName) ?: return@runCatching false
                app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        if (!opened && _pause.value == null) warn("${w.app} couldn’t be opened.")
    }

    /** Today stops showing [w] until something new arrives from them. Their app still has it. */
    fun dismissWaiting(w: Waiting) {
        val draft = replyDrafts.remove(w.key)
        if (!Inbox.dismiss(w.key)) return
        offerUndo(if (w.fromPerson) "${w.from} cleared from Today" else "Cleared from Today") {
            Inbox.restore(listOf(w.key))
            draft?.let { replyDrafts[w.key] = it }
        }
    }

    /** Every app's notification, at once. People stay. */
    fun dismissApps() {
        val keys = Inbox.dismissApps()
        if (keys.isNotEmpty()) offerUndo("Cleared from Today") { Inbox.restore(keys) }
    }

    // ---- Cleared from Today --------------------------------------------------------------
    /**
     * Events and notes the owner swiped away in Today, by [todayKey]. Only Today stops showing
     * them: the calendar and Notes keep them. In memory, and an event's key holds its day.
     */
    private val _clearedToday = MutableStateFlow<Set<String>>(emptySet())
    val clearedToday: StateFlow<Set<String>> = _clearedToday.asStateFlow()

    fun clearFromToday(key: String, what: String) {
        _clearedToday.update { it + key }
        offerUndo("$what cleared from Today") { _clearedToday.update { it - key } }
    }

    /** Opens Notes with [note] ready to change, unless something else is half written there. */
    fun editNote(note: Note) {
        val busy = notesRepo.draft.changed
        open(Screen.Notes)
        if (!busy) notesRepo.draft = NoteDraft(note.body, note.id, note.body)
    }

    /**
     * Sends a reply the owner wrote in Today. Their own words, typed and sent with a tap, so
     * there's nothing to confirm. True when the app took it.
     */
    fun replyInPlace(w: Waiting, text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val sent = sendReply(w.key, clean)
        if (sent) whisper("Sent to ${w.replyTo}")
        else warn("${w.app} didn’t take the reply. Open the conversation to answer.")
        return sent
    }

    /** A reply worked out from what was typed in search: shown in full and asked about first. */
    private fun replyFromSearch(s: Suggestion.Reply) {
        viewModelScope.launch {
            val w = Inbox.find(s.key)
            if (w == null) {
                warn("That conversation is no longer waiting. Nothing was sent.")
                return@launch
            }
            val sure = confirm(ConfirmRequest("Reply to ${w.replyTo}?", "In ${w.app}\n\n${s.text}", "Send"))
            if (!sure) return@launch
            if (sendReply(w.key, s.text)) {
                closeCommand()
                whisper("Sent to ${w.replyTo}")
            } else warn("${w.app} didn’t take the reply. Open the conversation to answer.")
        }
    }

    private fun sendReply(key: String, text: String): Boolean =
        Inbox.reply(getApplication(), key, text).also { if (it) feel(Feel.Commit) }

    init {
        viewModelScope.launch {
            notesRepo.problem.collect {
                if (it == NotesProblem.SaveFailed) warnUntilOver(Trouble.Notes, it.message) else isOver(Trouble.Notes)
            }
        }
    }

    init {
        viewModelScope.launch { focus.collect { sayFocusFinished() } }
    }

    private fun sayFocusFinished() {
        val finished = focus.value.finishedAt
        if (!onScreen || finished == 0L || finished == finishSaid) return
        finishSaid = finished
        // Focus itself says when. Any later, it would seem to be about something happening now.
        val fresh = System.currentTimeMillis() - finished <= FocusState.FRESH_MS
        if (fresh && _screen.value != Screen.Focus) whisper("Focus finished")
    }

    fun focusSeen() = focusCtl.seen()

    // ---- Navigation ----------------------------------------------------------------------
    fun open(screen: Screen) {
        _sheet.value = null
        _commandOpen.value = false
        openInstantly = false
        _reporting.value = false
        if (_screen.value == screen) return
        // Started with the tap, so Today can usually appear whole.
        if (screen == Screen.Today) readCalendar()
        // A note that was only opened, not changed, isn't waiting to be finished.
        if (screen == Screen.Notes && !notesRepo.draft.changed) notesRepo.draft = NoteDraft()
        stack.value = if (screen == Screen.Home) listOf(Screen.Home) else listOf(Screen.Home, screen)
        _screen.value = screen
    }

    fun openTool(tool: ToolId) = when (tool) {
        ToolId.Notes -> open(Screen.Notes)
        ToolId.Focus -> open(Screen.Focus)
        ToolId.Today -> open(Screen.Today)
        ToolId.Settings -> open(Screen.Settings)
        ToolId.Assistant -> openCommand()
    }

    /** Opens [screen] over the one showing, so back returns to it. */
    fun push(screen: Screen) {
        _sheet.value = null
        _commandOpen.value = false
        if (_screen.value == screen) return
        stack.value = stack.value + screen
        _screen.value = screen
    }

    /** Pops one screen. The launcher never exits on back. */
    fun popScreen() {
        val s = stack.value
        if (s.size <= 1) return
        stack.value = s.dropLast(1)
        _screen.value = stack.value.last()
    }

    /**
     * Home button: close everything and return to the resting home screen. [instant] when
     * arriving from another app, where Android already animates the return.
     */
    fun goHome(instant: Boolean) {
        _pause.value = null
        closeReading()
        respondConfirmation(false)
        openInstantly = false
        _sheet.value = null
        _commandOpen.value = false
        stack.value = listOf(Screen.Home)
        _screen.value = Screen.Home
        if (instant) clearLayers() else _homeSignals.tryEmit(HomeSignal.GoHome)
    }

    fun onShown() {
        onScreen = true
        focusCtl.refresh()
        sayFocusFinished()
        _arrivals.value++
        arriving = true
    }

    /** On screen, with any Home press already handled: the moment a due report can open. */
    fun onReady() {
        if (!arriving) return
        arriving = false
        val resting = _screen.value == Screen.Home && _sheet.value == null &&
            !_commandOpen.value && _confirm.value == null && _pause.value == null
        if (!resting || !autoReport.value || settingsRepo.slots.value == null) return
        val now = LocalDateTime.now()
        val edition = DailyReport.due(now, settingsRepo.lastReport) ?: return
        settingsRepo.markReportShown(DailyReport.key(now, edition))
        open(Screen.Today)
        _reporting.value = true
        openInstantly = true
    }

    /** Asked once as a tool opens. */
    fun takeOpenInstantly(): Boolean = openInstantly.also { openInstantly = false }

    fun takeWriteNote() { _writeNote.value = false }

    fun onHidden() {
        onScreen = false
        _sheet.value = null
        _pause.value = null
        // An answer still on its way mustn't open a browser over another app.
        if (_answer.value?.answer == null) clearAnswer()
        if (leavingFromCommand) closeCommand()
        clearLayers()
    }

    private fun clearLayers() {
        _resets.value++
        _homeSignals.tryEmit(HomeSignal.Reset)
    }

    fun openSheet(sheet: Sheet) { _sheet.value = sheet }
    fun closeSheet() { _sheet.value = null }

    /** Goes home first, so the words can be seen as they move. */
    fun arrangeWords() {
        goHome(instant = false)
        openSheet(Sheet.ArrangeWords)
    }
    fun openCommand() { leavingFromCommand = false; _sheet.value = null; _commandOpen.value = true }
    fun closeCommand() { leavingFromCommand = false; _commandOpen.value = false }

    /** Says something worked. */
    fun whisper(text: String) = say(text, 2_400)

    /**
     * Says something didn't work, or needs the owner, for long enough to read. It's felt
     * too when it answers what was just [tapped].
     */
    fun warn(text: String, tapped: Boolean = true) {
        if (tapped) feel(Feel.Reject)
        say(text, 5_000)
    }

    /** Says what was just let go, with Undo beside it for as long as it shows. */
    fun offerUndo(text: String, undo: () -> Unit) = say(text, 5_000, "Undo", undo)

    private fun say(text: String, millis: Int, action: String? = null, onAction: (() -> Unit)? = null) {
        whisperJob?.cancel()
        _whisper.value = WhisperMsg(text, ++whispers, action = action, onAction = onAction)
        // Longer if the owner has asked Android for more time to read.
        val time = if (Build.VERSION.SDK_INT < 29) millis else {
            getApplication<Application>().getSystemService(AccessibilityManager::class.java)
                ?.getRecommendedTimeoutMillis(millis, AccessibilityManager.FLAG_CONTENT_TEXT) ?: millis
        }
        whisperJob = viewModelScope.launch {
            delay(time.toLong())
            // A problem that isn't over comes back.
            _whisper.value = standing.values.lastOrNull()
        }
    }

    private fun warnUntilOver(trouble: Trouble, text: String) {
        whisperJob?.cancel()
        val message = WhisperMsg(text, ++whispers, stays = true)
        standing.remove(trouble)
        standing[trouble] = message
        _whisper.value = message
    }

    private fun isOver(trouble: Trouble) {
        val message = standing.remove(trouble) ?: return
        if (_whisper.value == message) _whisper.value = standing.values.lastOrNull()
    }

    fun dismissWhisper() {
        standing.values.remove(_whisper.value)
        _whisper.value = standing.values.lastOrNull()
    }

    // ---- Surfaces & home words ---------------------------------------------------------------
    fun setSurface(surface: Surface) = settingsRepo.setSurface(surface)

    fun setHomeAlign(align: HomeAlign) = settingsRepo.updateHomeLayout { it.copy(align = align) }
    fun setHomePlacement(placement: HomePlacement) = settingsRepo.updateHomeLayout { it.copy(placement = placement) }
    fun setShowClock(show: Boolean) = settingsRepo.updateHomeLayout { it.copy(showClock = show) }
    fun setShowDate(show: Boolean) = settingsRepo.updateHomeLayout { it.copy(showDate = show) }
    fun setShowFocus(show: Boolean) = settingsRepo.updateHomeLayout { it.copy(showFocus = show) }
    fun setShowWaiting(show: Boolean) = settingsRepo.updateHomeLayout { it.copy(showWaiting = show) }
    /** Null hides it. */
    fun setSearchStyle(style: SearchStyle?) = settingsRepo.updateHomeLayout {
        if (style == null) it.copy(showSearch = false) else it.copy(showSearch = true, searchStyle = style)
    }
    fun setSearchSpot(spot: SearchSpot) = settingsRepo.updateHomeLayout { it.copy(searchSpot = spot) }
    fun updateHomeLayout(transform: (HomeLayoutConfig) -> HomeLayoutConfig) = settingsRepo.updateHomeLayout(transform)

    fun moveSlot(index: Int, delta: Int) {
        val list = slots.value.toMutableList()
        val to = index + delta
        if (index !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(index))
        settingsRepo.setSlots(list)
    }

    fun removeSlot(index: Int) {
        val list = slots.value.toMutableList()
        if (index !in list.indices) return
        if (list.removeAt(index) == forms.rename?.word) forms = forms.copy(rename = null)
        settingsRepo.setSlots(list)
    }

    fun putSlot(index: Int?, slot: HomeSlot) {
        val list = slots.value.toMutableList()
        val changes = index != null && index in list.indices
        if (changes) list[index!!] = slot
        else if (list.size < MAX_HOME_WORDS) list += slot
        else {
            warn("Home is full. Remove a word first.")
            return
        }
        settingsRepo.setSlots(list)
        whisper(if (changes) "Changed to ${slot.label}" else "Added ${slot.label} to home")
    }

    fun renameSlot(index: Int, label: String) {
        val list = slots.value.toMutableList()
        val s = list.getOrNull(index) ?: return
        val clean = label.trim().ifBlank { return }
        list[index] = when (s) {
            is HomeSlot.App -> s.copy(label = clean)
            is HomeSlot.Tool -> s.copy(customLabel = clean)
        }
        settingsRepo.setSlots(list)
    }

    // ---- Launching ---------------------------------------------------------------------
    fun setPaused(packageName: String, on: Boolean) = settingsRepo.setPaused(packageName, on)

    /**
     * Every way LightOS opens another app comes through here. Returns false when the app
     * didn't open now: either it couldn't, or the owner is being asked first.
     */
    private fun unlessPaused(packageName: String?, name: () -> String, open: (afterPause: Boolean) -> Boolean): Boolean {
        // Asking first isn't opening, so only a real opening is felt.
        fun go(afterPause: Boolean) = open(afterPause).also { if (it) feel(Feel.Commit) }
        if (packageName == null || packageName !in settingsRepo.paused.value) return go(false)
        _sheet.value = null
        _pause.value = PauseRequest(name()) { go(true) }
        return false
    }

    fun openPaused(request: PauseRequest) {
        if (_pause.value !== request) return
        leavingFromCommand = _commandOpen.value
        if (!request.open()) {
            leavingFromCommand = false
            _pause.value = null
            return
        }
        // It's cleared once covered. If the app doesn't cover LightOS (split screen), clear it here.
        viewModelScope.launch {
            delay(1_000)
            if (_pause.value === request) _pause.value = null
        }
    }

    fun dismissPause() { _pause.value = null }

    private fun nameOf(packageName: String) = appRepo.find(packageName)?.name ?: "this app"

    /** Starts [intent], pausing if it would open an app the owner paused. Throws if nothing can. */
    private fun start(intent: Intent): Boolean {
        val app = getApplication<Application>()
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = intent.component?.packageName ?: intent.`package`
            ?: app.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return unlessPaused(target, { nameOf(target.orEmpty()) }) { afterPause ->
            if (!afterPause) {
                app.startActivity(intent)
                true
            } else {
                runCatching { app.startActivity(intent) }
                    .onFailure { warn("That couldn’t be opened.") }
                    .isSuccess
            }
        }
    }

    /** Launches with the system clip-reveal growing out of [bounds] (window coordinates). */
    fun launch(app: AppEntry, view: View?, bounds: android.graphics.Rect?): Boolean {
        return unlessPaused(app.packageName, { app.fullName }) { afterPause ->
            // After a pause, the word it would grow out of is no longer there.
            val from = bounds.takeIf { !afterPause }
            val opts = if (view != null && from != null) {
                ActivityOptions.makeClipRevealAnimation(view, from.left, from.top, from.width(), from.height()).toBundle()
            } else null
            appRepo.launch(app, from, opts).also { if (!it) warn("${app.fullName} couldn’t be opened.") }
        }
    }

    fun launchSlot(slot: HomeSlot, view: View?, bounds: android.graphics.Rect?) {
        when (slot) {
            is HomeSlot.Tool -> openTool(slot.tool)
            is HomeSlot.App -> {
                val app = appRepo.find(slot)
                if (app != null) launch(app, view, bounds)
                else if (!appRepo.isOwn(slot.userSerial)) {
                    // Its profile may only be turned off, so don't say it's gone.
                    warn("${slot.label} isn’t available right now.")
                } else {
                    val intent = appRepo.launchIntentFor(slot.packageName)
                    if (intent != null) leaveTo(intent, "${slot.label} couldn’t be opened.")
                    else warn("${slot.label} isn’t installed anymore. Long-press to change it.")
                }
            }
        }
    }

    /** What swiping a word shows: an app's own shortcuts, or what a tool can do right away. */
    suspend fun actionsFor(index: Int, slot: HomeSlot): List<WordAction> {
        val edit = WordAction("Edit") { openSheet(Sheet.Word(index)) }
        return when (slot) {
            is HomeSlot.Tool -> toolActions(slot.tool)
            is HomeSlot.App -> {
                val app = appRepo.find(slot) ?: return listOf(edit)
                val shortcuts = withContext(Dispatchers.IO) { appRepo.shortcuts(app, MAX_ACTIONS) }
                shortcuts.map { s ->
                    WordAction(s.shortLabel?.toString().orEmpty().ifBlank { app.name }, leaves = true) {
                        unlessPaused(app.packageName, { app.fullName }) {
                            appRepo.startShortcut(s).also { if (!it) warn("${app.fullName} couldn’t open that.") }
                        }
                    }
                }.ifEmpty { listOf(WordAction("App info", leaves = true) { appInfo(app) }, edit) }
            }
        }
    }

    private fun toolActions(tool: ToolId): List<WordAction> = when (tool) {
        ToolId.Notes -> listOf(WordAction("New note") {
            _writeNote.value = true
            open(Screen.Notes)
        })
        ToolId.Focus ->
            if (focus.value.running) listOf(WordAction("Stop focus") { stopFocus(); whisper("Focus stopped") })
            else listOf(15, 25, 45).map { m -> WordAction("$m min") { startFocus(m) } }
        ToolId.Today -> listOf(WordAction("New event", leaves = true) {
            leaveTo(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI), "No calendar app can add an event.")
        })
        ToolId.Assistant -> listOf(WordAction("New conversation") { startOver(::openCommand) })
        ToolId.Settings -> listOf(
            WordAction("Arrange words") { openSheet(Sheet.ArrangeWords) },
            WordAction("Phone settings", leaves = true) {
                leaveTo(Intent(Settings.ACTION_SETTINGS), "Phone settings couldn’t be opened.")
            },
        )
    }

    /** Returns whether it opened now. */
    private fun leaveTo(intent: Intent, failure: String): Boolean =
        runCatching { start(intent) }.onFailure { warn(failure) }.getOrDefault(false)

    fun appInfo(app: AppEntry) =
        if (appRepo.openAppInfo(app)) feel(Feel.Commit) else warn("App info couldn’t be opened.")

    fun uninstall(app: AppEntry) =
        if (appRepo.uninstall(app)) feel(Feel.Commit) else warn("${app.fullName} can’t be uninstalled from here.")

    // ---- Daily report ----------------------------------------------------------------------
    fun setAutoReport(on: Boolean) = settingsRepo.setAutoReport(on)

    /** Adds a ritual, or changes the one with [id] and keeps its days. */
    fun saveRitual(id: Long?, title: String, cue: String, becoming: String) {
        val name = Ritual.cleanTitle(title).ifBlank { return }
        val after = Ritual.cleanCue(cue)
        val who = Ritual.cleanBecoming(becoming)
        val all = rituals.value
        if (id != null) {
            settingsRepo.setRituals(all.map { if (it.id == id) it.copy(title = name, cue = after, becoming = who) else it })
        } else if (all.size < MAX_RITUALS) {
            val next = maxOf(System.currentTimeMillis(), (all.maxOfOrNull { it.id } ?: 0L) + 1)
            settingsRepo.setRituals(
                all + Ritual(next, name, cue = after, becoming = who, since = LocalDate.now().toString())
            )
        }
    }

    fun toggleRitual(id: Long) {
        val today = LocalDate.now()
        if (rituals.value.any { it.id == id && !it.isDone(today) }) feel(Feel.Commit)
        settingsRepo.setRituals(rituals.value.map { if (it.id == id) it.toggled(today) else it })
    }

    fun moveRitual(id: Long, delta: Int) {
        val list = rituals.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        settingsRepo.setRituals(list)
    }

    /** Asks first: its record of days goes too. */
    fun removeRitual(id: Long) {
        val ritual = rituals.value.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val sure = confirm(
                ConfirmRequest(
                    "Remove this ritual?", ritual.title, "Remove ritual",
                    caution = "This also removes its record of days. This can’t be undone.",
                    danger = true,
                )
            )
            if (!sure) return@launch
            closeSheet()
            settingsRepo.setRituals(rituals.value.filter { it.id != id })
            forms = forms.withRitual(id, null)
        }
    }

    // ---- Focus & notes ---------------------------------------------------------------------
    fun startFocus(minutes: Int) {
        focusCtl.start(minutes)
        feel(Feel.Commit)
        // On Focus itself, the running time already says so.
        if (_screen.value != Screen.Focus) whisper("Focus set for $minutes minutes")
    }

    fun stopFocus() = focusCtl.stop()

    /** False when nothing was saved, so whatever was typed can stay where it is. */
    fun addNote(title: String, body: String): Boolean {
        val saved = notesRepo.add(title, body) != null
        if (saved) {
            feel(Feel.Commit)
            whisper("Saved")
        } else warn("Notes can’t be saved right now.")
        return saved
    }

    /** Writes every note to the file the owner chose, and only says so once it reads back. */
    fun exportNotes(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = checkNotNull(notesRepo.export()).toByteArray(Charsets.UTF_8)
                    val files = getApplication<Application>().contentResolver
                    checkNotNull(files.openOutputStream(uri, "wt")).use { it.write(bytes) }
                    checkNotNull(files.openInputStream(uri)).use { it.readBytes() }.contentEquals(bytes)
                }.getOrDefault(false)
            }
            if (ok) {
                isOver(Trouble.Export)
                whisper("Notes exported")
            } else warnUntilOver(Trouble.Export, "The export didn’t finish. Don’t rely on that file.")
        }
    }

    /** What's being written in Notes, kept until it's saved or canceled. */
    var noteDraft: NoteDraft by notesRepo::draft

    fun updateNote(id: Long, title: String, body: String) {
        notesRepo.update(id, title, body)
        feel(Feel.Commit)
    }
    fun deleteNote(id: Long) = notesRepo.delete(id)

    /** Asks before deleting the note being edited, shown as it is in the field. */
    fun askToDeleteNote(draft: NoteDraft, onDeleted: () -> Unit) {
        val id = draft.noteId ?: return
        viewModelScope.launch {
            val sure = confirm(
                ConfirmRequest(
                    "Delete this note?", draft.text.ifBlank { draft.original }, "Delete note",
                    caution = "This can’t be undone." +
                        if (draft.changed) " Any unsaved changes will be lost too." else "",
                    danger = true,
                )
            )
            if (!sure) return@launch
            notesRepo.delete(id)
            onDeleted()
        }
    }

    /** Forms left unfinished. They come back when opened again, never by themselves. */
    var forms: FormDrafts by la.formDrafts::value

    /** An API key not saved yet. Only ever in memory. */
    var keyDraft: String? = null

    // ---- Command line ------------------------------------------------------------------
    fun run(s: Suggestion, view: View?, bounds: android.graphics.Rect?) {
        when (s) {
            is Suggestion.OpenApp -> leavingFromCommand = launch(s.app, view, bounds)
            is Suggestion.OpenTool -> openTool(s.tool)
            is Suggestion.StartFocus -> { closeCommand(); startFocus(s.minutes) }
            is Suggestion.SaveNote -> if (addNote("", s.text)) closeCommand()
            is Suggestion.Calculate -> {
                val cm = getApplication<Application>().getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("result", s.result))
                whisper("Copied ${s.result}")
            }
            is Suggestion.OpenLink -> leavingFromCommand =
                leaveTo(Intent(Intent.ACTION_VIEW, Uri.parse(s.url)), "No app can open this link.")
            is Suggestion.Directions -> leavingFromCommand = directions(s.place)
            is Suggestion.Nearby -> leavingFromCommand =
                leaveTo(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(s.what)}")), "No maps app can search for that.")
            is Suggestion.Dial -> leavingFromCommand =
                leaveTo(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", s.number, null)), "No phone app can open this number.")
            is Suggestion.OpenPage -> leavingFromCommand =
                leaveTo(Intent(actionFor(s.page)), "That settings page couldn’t be opened.")
            is Suggestion.SearchIn -> {
                val intent = Intent(Intent.ACTION_SEARCH)
                    .setComponent(ComponentName(s.app.packageName, s.app.searchActivity.orEmpty()))
                    .putExtra(SearchManager.QUERY, s.query)
                leavingFromCommand = leaveTo(intent, "${s.app.name} couldn’t search for that.")
            }
            is Suggestion.LookUp -> lookUp(s)
            Suggestion.ChooseWeatherPlace -> openSheet(Sheet.WeatherPlace(ask = true))
            is Suggestion.Ask -> if (s.assistantReady) ask(s.text) else webSearch(s.text)
            is Suggestion.SearchWeb -> webSearch(s.text)
            is Suggestion.Reply -> replyFromSearch(s)
        }
    }

    private fun directions(place: String): Boolean {
        val to = Uri.encode(place)
        val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$to"))
        return runCatching { start(maps) }.getOrElse {
            leaveTo(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$to")), "No maps app can open this place.")
        }
    }

    private fun actionFor(page: PhonePage): String = when (page) {
        PhonePage.Wifi -> Settings.ACTION_WIFI_SETTINGS
        PhonePage.Bluetooth -> Settings.ACTION_BLUETOOTH_SETTINGS
        PhonePage.Battery -> Intent.ACTION_POWER_USAGE_SUMMARY
        PhonePage.Display -> Settings.ACTION_DISPLAY_SETTINGS
        PhonePage.Sound -> Settings.ACTION_SOUND_SETTINGS
        PhonePage.Storage -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
        PhonePage.Location -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        PhonePage.Airplane -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
        PhonePage.Accessibility -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        PhonePage.DateTime -> Settings.ACTION_DATE_SETTINGS
    }

    /** With no sure answer, goes straight on to the assistant or the web. */
    /** Saves the place. If it was asked for along the way, the weather follows. */
    fun saveWeatherPlace(place: String, ask: Boolean) {
        val clean = place.trim().ifEmpty { return }
        settingsRepo.setWeatherPlace(clean)
        forms = forms.copy(weatherPlace = null)
        closeSheet()
        if (ask && _commandOpen.value) lookUp(Suggestion.LookUp(Lookup.Weather(clean), "weather in $clean"))
        else whisper("Weather place saved")
    }

    fun clearWeatherPlace() {
        settingsRepo.setWeatherPlace(null)
        forms = forms.copy(weatherPlace = null)
        closeSheet()
        whisper("Weather place cleared")
    }

    /** Looks up one of the meanings a name could have, in the same language as before. */
    fun lookUpMatch(match: Match) {
        val spanish = (lastLookup as? Lookup.About)?.spanish ?: false
        lookUp(Suggestion.LookUp(Lookup.About(match.title, spanish), match.title))
    }

    private var lastLookup: Lookup? = null

    private fun lookUp(s: Suggestion.LookUp) {
        lastLookup = s.lookup
        answerJob?.cancel()
        _answer.value = AnswerState()
        answerJob = viewModelScope.launch {
            val found = try {
                remembered("look:${s.lookup}") { findAnswer(s.lookup) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                _answer.value = null
                warn("Couldn’t connect. Check your internet and try again.", tapped = false)
                return@launch
            } catch (_: Exception) {
                null
            }
            if (found != null) {
                _answer.value = AnswerState(found)
            } else {
                _answer.value = null
                // No sure article: web results here if set up, else the assistant, else the browser.
                when {
                    settingsRepo.searchKey.value != null -> webSearch(s.typed)
                    agentConfig.value.isReady -> ask(s.typed)
                    else -> webSearch(s.typed)
                }
            }
        }
    }

    fun clearAnswer() {
        answerJob?.cancel()
        _answer.value = null
    }

    /** Answers already found, for 15 minutes: looking again at a score or a forecast is free. */
    private val recent = LinkedHashMap<String, Pair<Long, Answer>>()

    private suspend fun remembered(key: String, find: suspend () -> Answer?): Answer? {
        val now = System.currentTimeMillis()
        synchronized(recent) { recent[key] }?.let { (at, answer) -> if (now - at < REMEMBER_MS) return answer }
        val found = find() ?: return null
        synchronized(recent) {
            recent[key] = now to found
            if (recent.size > 40) recent.remove(recent.keys.first())
        }
        return found
    }

    /** For the assistant: the top results, or null when web results aren't set up. */
    private suspend fun webResultsFor(q: String): List<Link>? {
        val key = settingsRepo.searchKey.value ?: return null
        return remembered("web:$q") { findWeb(key, q) }?.links.orEmpty()
    }

    /** With the owner's Brave key, shown here; else in the browser. */
    private fun webSearch(q: String) {
        val key = settingsRepo.searchKey.value ?: return openWebSearch(q)
        lastLookup = null
        _answer.value = AnswerState()
        answerJob = viewModelScope.launch {
            val found = try {
                remembered("web:$q") { findWeb(key, q) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BraveSearch.Refused) {
                _answer.value = null
                warn(
                    if (e.badKey) "Brave didn’t accept your key. Check it in Settings, under Web results."
                    else "Brave says that’s enough searches for now. Opening the browser instead.",
                    tapped = false,
                )
                if (!e.badKey) openWebSearch(q)
                return@launch
            } catch (_: IOException) {
                _answer.value = null
                warn("Couldn’t connect. Check your internet and try again.", tapped = false)
                return@launch
            } catch (_: Exception) {
                _answer.value = null
                openWebSearch(q)
                return@launch
            }
            if (found != null) {
                val cfg = agentConfig.value
                val brief = found.brief == null && cfg.isReady && cfg.isClaude
                _answer.value = AnswerState(found, briefing = brief)
                if (brief) briefOn(cfg, q, found)
            } else {
                _answer.value = null
                openWebSearch(q)
            }
        }
    }

    /**
     * Claude's sentence or two, added above the results once it's written. If it can't be,
     * the results simply stay as they are: there's nothing to warn about.
     */
    private suspend fun briefOn(cfg: AgentConfig, q: String, found: Answer) {
        val brief = try {
            writeBrief(cfg, q, found.links)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val shown = if (brief != null) found.copy(brief = brief) else found
        if (brief != null) synchronized(recent) { recent["web:$q"]?.let { (at, _) -> recent["web:$q"] = at to shown } }
        if (_answer.value?.answer === found) _answer.value = AnswerState(shown)
    }

    private fun openWebSearch(q: String) {
        leavingFromCommand = runCatching { WebSearch.open(q, ::start) }
            .onFailure { warn("No app can search the web.") }
            .getOrDefault(false)
    }

    // ---- Assistant ---------------------------------------------------------------------
    fun ask(text: String) {
        if (text.isBlank()) return
        val cfg = agentConfig.value
        if (!cfg.isReady) {
            _events.value = _events.value + AgentEvent(AgentEvent.Kind.Error, "Set up the assistant in LightOS settings to ask questions.")
            return
        }
        _events.value = _events.value + AgentEvent(AgentEvent.Kind.Question, text)
        _thinking.value = true
        val previous = agentJob
        agentJob = viewModelScope.launch {
            // Two questions must never add to one conversation at once.
            previous?.cancelAndJoin()
            val onEvent = { ev: AgentEvent -> _events.value = _events.value + ev }
            if (cfg.isClaude) {
                claudeFor(cfg).ask(
                    question = text,
                    phone = phoneState(deviceContext()),
                    describe = { name, args -> steps.describe(name, args, host) },
                    runTool = { name, args -> steps.run(name, args, host) },
                    onEvent = onEvent,
                )
            } else {
                val agent = Agent(
                    client = LlmClient(cfg.baseUrl, cfg.apiKey),
                    tools = la.toolSet,
                    systemPrompt = { buildSystemPrompt(deviceContext()) },
                )
                // Trim history to whole turns: never start on a tool result orphaned from its call.
                val history = conversation.takeLast(24).dropWhile { it.role != "user" }
                conversation = agent.run(cfg.model, history, text, host, onEvent)
            }
            _thinking.value = false
        }
    }

    private val steps by lazy { ToolSteps(la.toolSet) }

    /** The conversation under way, or a new one if the assistant's settings have changed. */
    private fun claudeFor(cfg: AgentConfig): ClaudeAgent {
        claude?.let { (with, agent) -> if (with == cfg) return agent }
        val specs = la.toolSet.map { ToolSpec(it.name, it.description, it.parameters()) }
        return ClaudeAgent(cfg.model, fixedSystemPrompt(), specs) { ClaudeAgent.connect(cfg.apiKey) }
            .also { claude = cfg to it }
    }

    fun stopAsking() {
        agentJob?.cancel()
        if (_thinking.value) {
            _events.value = _events.value + AgentEvent(AgentEvent.Kind.Stopped, "Stopped. You can ask again.")
        }
        _thinking.value = false
        respondConfirmation(false)
    }

    /** Asks first when there's a conversation to lose. */
    fun startOver(then: () -> Unit = {}) {
        viewModelScope.launch {
            val nothing = _events.value.isEmpty() && !_thinking.value
            if (nothing || confirm(ConfirmRequest("Start over?", "This clears the conversation.", "Start over"))) {
                resetConversation()
                then()
            }
        }
    }

    private fun resetConversation() {
        stopAsking()
        conversation = emptyList()
        claude = null
        _events.value = emptyList()
    }

    /**
     * One at a time. The next waits a moment after the last, so a second tap meant for one
     * can't answer another.
     */
    internal suspend fun confirm(request: ConfirmRequest): Boolean = confirmTurn.withLock {
        delay(confirmEnded + CONFIRM_GAP - SystemClock.uptimeMillis())
        val d = CompletableDeferred<Boolean>()
        confirmDeferred = d
        _confirm.value = request
        try { d.await() } finally {
            _confirm.value = null
            confirmDeferred = null
            confirmEnded = SystemClock.uptimeMillis()
        }
    }

    fun respondConfirmation(approved: Boolean) {
        confirmDeferred?.complete(approved)
    }

    private suspend fun deviceContext(): DeviceContext = withContext(Dispatchers.IO) {
        val status = deviceRepo.status()
        val clock = SimpleDateFormat("h:mm a, EEEE, MMMM d", Locale.getDefault()).format(Date())
        val nextEvent = when (val day = calendarRepo.today()) {
            CalendarDay.NotAllowed -> "unknown (no calendar access)"
            CalendarDay.Unreadable -> "unknown (the calendar couldn’t be read)"
            is CalendarDay.Events -> day.list.firstOrNull { it.startMs >= System.currentTimeMillis() }
                ?.let { SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it.startMs)) + " " + it.title }
                ?: "nothing else scheduled today"
        }
        DeviceContext(
            clockText = clock,
            surface = surface.value.label,
            installedAppCount = apps.value.size,
            batteryPercent = status.batteryPercent,
            charging = status.charging,
            dnd = status.dnd,
            nextEvent = nextEvent,
        )
    }

    // ---- Settings & data ---------------------------------------------------------------
    fun setAgentConfig(config: AgentConfig) {
        viewModelScope.launch {
            val secured = settingsRepo.setAgentConfig(config)
            if (secured) {
                isOver(Trouble.AssistantKey)
                whisper("Assistant settings saved")
            } else warnUntilOver(Trouble.AssistantKey, "Couldn’t save that securely. It lasts until LightOS restarts.")
        }
    }

    /** Keeps the address and model, removes the key, and stops whatever was using it. */
    fun turnOffAssistant() {
        viewModelScope.launch {
            val sure = confirm(
                ConfirmRequest(
                    "Turn off the assistant?",
                    "This removes its saved API key. Your service address and model stay here.",
                    "Turn off",
                )
            )
            if (!sure) return@launch
            stopAsking()
            forms = forms.copy(assistant = null)
            keyDraft = null
            if (settingsRepo.setAgentConfig(agentConfig.value.copy(apiKey = "", off = true))) {
                isOver(Trouble.AssistantKey)
                whisper("Assistant turned off")
            } else warnUntilOver(Trouble.AssistantKey, "That couldn’t be saved. It lasts until LightOS restarts.")
        }
    }

    /** Whether LightOS is the home app, or null if Android can't say. */
    fun isHomeApp(): Boolean? = runCatching {
        val app = getApplication<Application>()
        val roles = if (Build.VERSION.SDK_INT >= 29) app.getSystemService(RoleManager::class.java) else null
        if (Build.VERSION.SDK_INT >= 29 && roles?.isRoleAvailable(RoleManager.ROLE_HOME) == true) {
            roles.isRoleHeld(RoleManager.ROLE_HOME)
        } else {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            app.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.let { it.activityInfo.packageName == app.packageName }
        }
    }.getOrNull()

    fun openHomeAppSettings() {
        leaveTo(Intent(Settings.ACTION_HOME_SETTINGS), "Home app settings couldn’t be opened.")
    }

    /** What was read for today stays until this replaces it. Yesterday's is never shown. */
    fun readCalendar() {
        val mine = ++reads
        viewModelScope.launch {
            val day = LocalDate.now()
            val read = withContext(Dispatchers.IO) { calendarRepo.today() }
            // A slow earlier read never replaces a later one.
            if (mine < lastRead) return@launch
            lastRead = mine
            _calendarDay.value = day to read
            if (read != CalendarDay.NotAllowed) onPermission(Manifest.permission.READ_CALENDAR, true)
        }
    }

    /** Remembers a refusal, so the next step can be Android's settings, and forgets it once allowed. */
    fun onPermission(permission: String, granted: Boolean) {
        if ((permission in refused.value) == granted) settingsRepo.setRefused(permission, !granted)
    }

    /** LightOS's own page in Android's settings, where access can be changed. */
    fun openAppSettings() {
        val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", getApplication<Application>().packageName, null))
        leaveTo(page, "Phone settings couldn’t be opened.")
    }

    fun openAlarms() {
        leaveTo(Intent(AlarmClock.ACTION_SHOW_ALARMS), "No clock app can show your alarms.")
    }

    fun openLink(url: String) {
        leaveTo(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "No app can open this link.")
    }

    // ---- Reading a web result as words -------------------------------------------------
    private val _reading = MutableStateFlow<Reading?>(null)
    /** A page from a web result, shown as words over search. Null when nothing is being read. */
    val reading: StateFlow<Reading?> = _reading.asStateFlow()
    private var readJob: Job? = null
    /** Replaced in tests, which never reach the web. */
    internal var fetchReadable: suspend (String) -> com.lightos.iv.reader.ReadablePage? =
        { url -> withContext(Dispatchers.IO) { Readable.fetch(url) } }

    /** Claude's account of a page, or of the same story elsewhere. Replaced in tests. */
    internal var askClaudeToRead: suspend (cfg: AgentConfig, url: String, title: String, elsewhere: Boolean) -> ReadablePage? =
        { cfg, url, title, elsewhere ->
            if (elsewhere) ClaudeReader.elsewhere(cfg, url, title) else ClaudeReader.read(cfg, url)
        }

    /** Claude can help read, with the owner's own key. Other assistants have no way to fetch pages. */
    private val claudeCanRead get() = agentConfig.value.let { it.isReady && it.isClaude }

    /**
     * Shows [url] as words in LightOS; the browser stays one tap away. The phone tries first;
     * only when it can't does the page go to Claude, and the screen says so while it does.
     */
    fun read(url: String, title: String) {
        readJob?.cancel()
        _reading.value = Reading.Loading(url, title)
        readJob = viewModelScope.launch {
            var page = quietly { fetchReadable(url) }
            if (page == null && claudeCanRead) {
                _reading.value = Reading.Loading(url, title, ReadablePage.Teller.Claude)
                page = quietly { askClaudeToRead(agentConfig.value, url, title, false) }
            }
            if (_reading.value?.url != url) return@launch
            _reading.value = page?.let { Reading.Ready(url, it) } ?: Reading.Failed(url, title, elsewhere = claudeCanRead)
        }
    }

    /** Only on the owner's tap: the story from other sites, never the paywalled one. */
    fun readElsewhere() {
        val failed = _reading.value as? Reading.Failed ?: return
        if (!claudeCanRead) return
        readJob?.cancel()
        _reading.value = Reading.Loading(failed.url, failed.title, ReadablePage.Teller.Elsewhere)
        readJob = viewModelScope.launch {
            val page = quietly { askClaudeToRead(agentConfig.value, failed.url, failed.title, true) }
            if (_reading.value?.url != failed.url) return@launch
            _reading.value = page?.let { Reading.Ready(failed.url, it) } ?: failed.copy(elsewhere = false, looked = true)
        }
    }

    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun closeReading() {
        readJob?.cancel()
        _reading.value = null
    }

    fun readInBrowser() {
        val url = _reading.value?.url ?: return
        openLink(url)
    }

    /** Opens this one occurrence in the calendar app: the times tell repeats apart. */
    fun openEvent(event: CalEvent) {
        val id = event.id ?: return
        val intent = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.startMs)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.endMs)
        leaveTo(intent, "No calendar app can open this event.")
    }

    fun calendarHasPermission(): Boolean = calendarRepo.hasPermission()

    private companion object {
        const val CONFIRM_GAP = 600L
        /** As many as fit on one line. */
        const val MAX_ACTIONS = 3
    }
}

private const val REMEMBER_MS = 15 * 60 * 1000L
