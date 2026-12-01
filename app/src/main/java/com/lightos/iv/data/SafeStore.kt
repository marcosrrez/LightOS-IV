package com.lightos.iv.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import java.io.File

/** What could be read from a saved list, and whether that was all of it. */
internal class Decoded<T>(val items: List<T>, val complete: Boolean)

/** Reads a saved list one item at a time, so one bad item can't take the rest with it. */
internal fun <T> Json.decodeEach(serializer: KSerializer<T>, raw: String): Decoded<T> {
    val array = runCatching { parseToJsonElement(raw).jsonArray }.getOrNull()
        ?: return Decoded(emptyList(), complete = false)
    val items = array.mapNotNull { runCatching { decodeFromJsonElement(serializer, it) }.getOrNull() }
    return Decoded(items, complete = items.size == array.size)
}

private fun unreadableDir(context: Context) = File(context.filesDir, "unreadable")

/** True when a damaged file called [name] was set aside rather than lost. */
internal fun hasUnreadableCopy(context: Context, name: String): Boolean =
    unreadableDir(context).list().orEmpty().any { it.startsWith("$name-") }

/**
 * A preferences file that can't crash the home screen by being damaged. The damaged file
 * is copied aside before a fresh one replaces it. With [mustKeepCopy], it's only replaced
 * if that copy worked; otherwise reading fails and the file is left alone.
 *
 * Create one per [name] per process.
 */
internal fun safePreferences(context: Context, name: String, mustKeepCopy: Boolean): DataStore<Preferences> {
    val app = context.applicationContext
    val file = app.preferencesDataStoreFile(name)
    return PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler {
            val kept = runCatching {
                file.copyTo(File(unreadableDir(app).apply { mkdirs() }, "$name-${System.currentTimeMillis()}"))
            }
            if (mustKeepCopy) kept.getOrThrow()
            emptyPreferences()
        },
        produceFile = { file },
    )
}
