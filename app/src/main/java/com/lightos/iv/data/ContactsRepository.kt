package com.lightos.iv.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import androidx.core.content.ContextCompat
import com.lightos.iv.inbox.People

/** One of a contact's numbers, with its label as the phone shows it ("Mobile"). */
data class ContactNumber(val number: String, val label: String?)

/** Someone in the owner's contacts. [starred] when they're a favorite. */
data class Contact(val name: String, val numbers: List<ContactNumber>, val starred: Boolean)

/**
 * The phone's own contacts, read when asked and never kept. Needs the owner's permission,
 * asked for in Settings under Assistant.
 */
class ContactsRepository(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /**
     * People whose name matches [name], best first, favorites ahead of equal matches. Null
     * without access. Call off the main thread.
     */
    fun find(name: String, limit: Int = 5): List<Contact>? {
        if (!hasPermission()) return null
        val q = name.trim()
        if (q.isEmpty()) return emptyList()
        val byId = LinkedHashMap<Long, Triple<String, Boolean, MutableList<ContactNumber>>>()
        val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(q))
        val columns = arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED)
        runCatching {
            context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val shown = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val number = c.getString(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val label = runCatching {
                        Phone.getTypeLabel(context.resources, c.getInt(3), c.getString(4)).toString()
                    }.getOrNull()
                    val entry = byId.getOrPut(id) { Triple(shown, c.getInt(5) == 1, mutableListOf()) }
                    // The same number written two ways is one number.
                    val digits = number.filter { it.isDigit() }
                    if (entry.third.none { it.number.filter { d -> d.isDigit() } == digits }) {
                        entry.third += ContactNumber(number, label)
                    }
                }
            }
        }.onFailure { return null }
        return rank(q, byId.values.map { (n, starred, numbers) -> Contact(n, numbers, starred) }).take(limit)
    }

    /** The contact's name for [number], or null when it isn't one of theirs or can't be read. */
    fun nameFor(number: String): String? {
        if (!hasPermission() || number.none { it.isDigit() }) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    companion object {
        /** Best match first; among equal ones, favorites, then by name. */
        fun rank(typed: String, all: List<Contact>): List<Contact> =
            all.sortedWith(
                compareBy<Contact>({ People.score(typed, it.name) ?: 9 }, { !it.starred }, { it.name.lowercase() })
            )
    }
}
