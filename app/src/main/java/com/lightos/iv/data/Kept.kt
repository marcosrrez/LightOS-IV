package com.lightos.iv.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Unfinished work, in its own small [file]. It's read in the background at startup. Anything
 * that needs it sooner waits for that read, so an empty field can't replace what was kept.
 */
class Kept<T : Any>(
    context: Context,
    file: String,
    private val serializer: KSerializer<T>,
    private val empty: T,
    scope: CoroutineScope,
) {
    private val store = safePreferences(context, file, mustKeepCopy = false)
    private val json = Json { ignoreUnknownKeys = true }
    private val state by lazy {
        val saved = runBlocking {
            runCatching { store.data.first()[KEY]?.let { json.decodeFromString(serializer, it) } }.getOrNull()
        }
        MutableStateFlow(saved ?: empty)
    }

    var value: T
        get() = state.value
        set(new) { state.value = new }

    init {
        scope.launch {
            var written = state.value
            // While one write is under way, newer work replaces older work waiting its turn.
            state.collect { v ->
                if (v == written) return@collect
                runCatching { store.edit { it[KEY] = json.encodeToString(serializer, v) } }
                    .onSuccess { written = v }
            }
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("draft_v1")
    }
}

@Serializable
data class RitualDraft(val cue: String = "", val title: String = "", val becoming: String = "")

@Serializable
data class RenameDraft(val word: HomeSlot, val name: String)

/** Never the API key: that's only ever stored encrypted, once it's saved. */
@Serializable
data class AssistantDraft(val baseUrl: String, val model: String)

/** Forms left unfinished, until each is saved or canceled. */
@Serializable
data class FormDrafts(
    /** By ritual id, or [NEW_RITUAL]. */
    val rituals: Map<Long, RitualDraft> = emptyMap(),
    val rename: RenameDraft? = null,
    val assistant: AssistantDraft? = null,
    val weatherPlace: String? = null,
) {
    /** Null [draft] forgets it. */
    fun withRitual(id: Long?, draft: RitualDraft?): FormDrafts {
        val key = id ?: NEW_RITUAL
        return copy(rituals = if (draft == null) rituals - key else rituals + (key to draft))
    }

    companion object {
        const val NEW_RITUAL = 0L
    }
}
