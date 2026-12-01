package com.lightos.iv.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class Note(val id: Long, val title: String, val body: String, val createdAt: Long = id)

/** Unsaved writing: a new note, or changes to [noteId], whose saved text is [original]. */
@Serializable
data class NoteDraft(val text: String = "", val noteId: Long? = null, val original: String = "") {
    /** Whether replacing this would lose something. */
    val changed: Boolean get() = if (noteId == null) text.isNotBlank() else text != original
}

enum class NotesProblem(val message: String) {
    /** Some notes were unreadable. A copy was kept before anything new was saved. */
    Partial("Some notes couldn't be read. LightOS kept a copy instead of writing over them."),

    /** Nothing could be read, so nothing is written. */
    Unreadable("Your notes can't be read right now. LightOS won't change them or save new ones. Restart your phone to try again."),
    SaveFailed("Your latest changes aren't saved. Your phone may be out of space. Copy anything you need before closing LightOS."),
}

/** All notes as one Markdown file. Pure, so it's testable. */
object NotesExport {
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** [unreadable] is saved data LightOS couldn't turn into notes, included as it is. */
    fun markdown(notes: List<Note>, unreadable: List<String>, zone: ZoneId): String = buildString {
        append("# Notes\n")
        notes.forEach { note ->
            append("\n## ").append(DATE.format(Instant.ofEpochMilli(note.createdAt).atZone(zone))).append("\n\n")
            // Most titles are only the start of the note. Those would just repeat it.
            if (note.title.isNotBlank() && !note.body.startsWith(note.title)) {
                append("**").append(note.title).append("**\n\n")
            }
            append(note.body).append('\n')
        }
        if (unreadable.isNotEmpty()) {
            append("\n## Saved data that couldn't be read\n")
            unreadable.forEach { raw ->
                val longest = Regex("`+").findAll(raw).maxOfOrNull { it.value.length } ?: 0
                val fence = "`".repeat(maxOf(3, longest + 1))
                append('\n').append(fence).append('\n').append(raw).append('\n').append(fence).append('\n')
            }
        }
    }
}

/**
 * The notebook. Starts empty (no sample entries). Every mutation waits for the initial
 * load, and anything that couldn't be read is copied before the list is written again.
 */
class NotesRepository(context: Context) {
    private val app = context.applicationContext
    private val store = safePreferences(app, FILE, mustKeepCopy = true)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True once it's safe to write; false if the saved notes must be left alone. */
    private val loaded = CompletableDeferred<Boolean>()

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    private val _problem = MutableStateFlow<NotesProblem?>(null)
    val problem: StateFlow<NotesProblem?> = _problem.asStateFlow()

    /** Saved data that couldn't be read as notes, kept exactly as it was. */
    private val _unreadable = MutableStateFlow<List<String>>(emptyList())
    val unreadable: StateFlow<List<String>> = _unreadable.asStateFlow()

    // Its own small file, so typing never rewrites the notes themselves.
    private val draftStore = safePreferences(app, DRAFT_FILE, mustKeepCopy = false)

    // Read in the background at startup. Anything that needs it sooner waits for that read,
    // so an empty field can't replace what was kept.
    private val _draft by lazy {
        val saved = runBlocking {
            runCatching {
                draftStore.data.first()[DRAFT]?.let { json.decodeFromString(NoteDraft.serializer(), it) }
            }.getOrNull()
        }
        MutableStateFlow(saved ?: NoteDraft())
    }

    var draft: NoteDraft
        get() = _draft.value
        set(value) { _draft.value = value }

    init {
        scope.launch {
            var written = _draft.value
            // While one write is under way, newer text replaces older text waiting its turn.
            _draft.collect { d ->
                if (d == written) return@collect
                runCatching {
                    draftStore.edit { it[DRAFT] = json.encodeToString(NoteDraft.serializer(), d) }
                }.onSuccess { written = d }
            }
        }
        scope.launch {
            val ok = runCatching { load() }.isSuccess
            if (!ok) _problem.value = NotesProblem.Unreadable
            loaded.complete(ok)
        }
    }

    private suspend fun load() {
        val prefs = store.data.first()
        val raw = prefs[KEY]
        val decoded = raw?.let { json.decodeEach(Note.serializer(), it) }
        val kept = prefs.asMap().filterKeys { it.name.startsWith(UNREADABLE) }.values.map { it.toString() }
        val copy = raw.takeIf { decoded?.complete == false && it !in kept }
        if (copy != null) {
            store.edit { it[stringPreferencesKey(UNREADABLE + System.currentTimeMillis())] = copy }
        }
        _unreadable.value = kept + listOfNotNull(copy)
        if (_unreadable.value.isNotEmpty() || hasUnreadableCopy(app, FILE)) _problem.value = NotesProblem.Partial
        _notes.update { pending ->
            (pending + decoded?.items.orEmpty()).distinctBy { it.id }.sortedByDescending { it.createdAt }
        }
    }

    /** Null when notes can't be saved. */
    fun add(title: String, body: String): Note? {
        if (_problem.value == NotesProblem.Unreadable) return null
        val now = System.currentTimeMillis()
        var note = Note(now, "", body)
        _notes.update { list ->
            // Two notes saved in the same millisecond still need their own ids.
            val id = maxOf(now, (list.maxOfOrNull { it.id } ?: 0L) + 1)
            note = Note(id, title.ifBlank { body.lineSequence().first().take(48) }, body, now)
            listOf(note) + list
        }
        persist()
        return note
    }

    fun update(id: Long, title: String, body: String) {
        _notes.update { list -> list.map { if (it.id == id) it.copy(title = title, body = body) else it } }
        persist()
    }

    fun delete(id: Long) {
        _notes.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    /** Everything saved, as Markdown, or null if the notes can't be read. */
    suspend fun export(): String? =
        if (!loaded.await()) null
        else NotesExport.markdown(_notes.value, _unreadable.value, ZoneId.systemDefault())

    private fun persist() {
        scope.launch {
            if (!loaded.await()) return@launch
            val saved = runCatching {
                store.edit { it[KEY] = json.encodeToString(ListSerializer(Note.serializer()), _notes.value) }
            }.isSuccess
            if (!saved) _problem.value = NotesProblem.SaveFailed
            else if (_problem.value == NotesProblem.SaveFailed) {
                val partial = _unreadable.value.isNotEmpty() || hasUnreadableCopy(app, FILE)
                _problem.value = if (partial) NotesProblem.Partial else null
            }
        }
    }

    private companion object {
        const val FILE = "lightos_notes"
        const val DRAFT_FILE = "lightos_note_draft"
        val DRAFT = stringPreferencesKey("draft_v1")
        const val UNREADABLE = "notes_unreadable_"
        val KEY = stringPreferencesKey("notes_json_v2")
    }
}
