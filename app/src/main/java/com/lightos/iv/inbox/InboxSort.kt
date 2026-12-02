package com.lightos.iv.inbox

import java.text.Normalizer

/**
 * Something waiting for the owner: a message from a person, or a line from an app. Read from
 * the notifications on this phone and only ever kept in memory.
 */
data class Waiting(
    /** Android's key for the notification it came from. */
    val key: String,
    val packageName: String,
    /** The app's name, as the owner knows it. */
    val app: String,
    /** Who wrote, when a person did. */
    val person: String?,
    /** The group's name, when it was written in a group. */
    val group: String?,
    /** An app's own title, when no person wrote it. */
    val title: String?,
    val text: String,
    val postedAt: Long,
    /** The app lets a reply be written from its notification. */
    val canReply: Boolean,
) {
    val fromPerson: Boolean get() = person != null

    /** Who it's from, as the owner would say it. */
    val from: String get() = when {
        person != null && group != null -> "$person in $group"
        person != null -> person
        else -> app
    }

    /** Who a reply goes to: the group, when it was written in one. */
    val replyTo: String get() = group ?: person ?: app
}

/** One line of a conversation, as an app's notification gives it. [fromOwner] when the owner wrote it. */
data class Line(val sender: String?, val text: String, val fromOwner: Boolean)

/** What LightOS reads from one notification, before deciding whether it's worth showing. */
data class Seen(
    val key: String,
    val packageName: String,
    val app: String,
    val postedAt: Long,
    val category: String? = null,
    val ongoing: Boolean = false,
    val groupSummary: Boolean = false,
    /** LightOS's own. */
    val own: Boolean = false,
    val title: String? = null,
    val text: String? = null,
    /** From a conversation's notification, oldest first. Empty when it isn't one. */
    val lines: List<Line> = emptyList(),
    val conversationTitle: String? = null,
    val isGroup: Boolean = false,
    /** The app named a person it's about. */
    val hasPeople: Boolean = false,
    val canReply: Boolean = false,
)

/**
 * Decides what's worth showing, and how. Pure, so every rule here can be tested without a
 * phone. Nothing is counted: DESIGN.md principle 8.
 */
object InboxSort {
    /** Things that are going on rather than waiting: music, calls, timers, downloads. */
    private val NOT_WAITING = setOf(
        "transport", "service", "progress", "sys", "navigation", "call", "status", "alarm", "stopwatch",
        "location_sharing", "workout",
    )
    private const val MAX_TEXT = 400

    /** Null when it isn't something waiting for the owner. */
    fun sort(seen: Seen): Waiting? {
        if (seen.own || seen.ongoing || seen.groupSummary || seen.category in NOT_WAITING) return null

        val lastLine = seen.lines.lastOrNull()
        if (lastLine != null) {
            // The owner answered last: nothing is waiting.
            if (lastLine.fromOwner) return null
            val text = tidy(lastLine.text) ?: return null
            val group = if (seen.isGroup) tidy(seen.conversationTitle) else null
            val person = tidy(lastLine.sender) ?: (if (!seen.isGroup) tidy(seen.conversationTitle) else null) ?: tidy(seen.title)
            return Waiting(
                seen.key, seen.packageName, seen.app,
                person = person ?: group ?: seen.app,
                group = group.takeIf { person != null && it != person },
                title = null,
                text = text,
                postedAt = seen.postedAt,
                canReply = seen.canReply,
            )
        }

        val title = tidy(seen.title)
        val text = tidy(seen.text)
        if (title == null && text == null) return null
        val byPerson = seen.category == "msg" || seen.category == "missed_call" || seen.hasPeople
        return if (byPerson && title != null && text != null) {
            Waiting(seen.key, seen.packageName, seen.app, person = title, group = null, title = null, text = text, postedAt = seen.postedAt, canReply = seen.canReply)
        } else {
            Waiting(
                seen.key, seen.packageName, seen.app, person = null, group = null,
                title = title.takeIf { it != seen.app && text != null },
                text = text ?: title.orEmpty(),
                postedAt = seen.postedAt,
                canReply = seen.canReply,
            )
        }
    }

    /** People first, then apps, newest first in each. One app's lines are kept together. */
    fun order(all: Collection<Waiting>): List<Waiting> =
        all.sortedWith(compareBy<Waiting> { !it.fromPerson }.thenByDescending { it.postedAt })

    /**
     * The apps with something waiting, named once each and never counted: "Also from Bank,
     * Uber and Gmail". Null when there are none.
     */
    fun alsoFrom(apps: List<String>): String? {
        val names = apps.distinct()
        return when (names.size) {
            0 -> null
            1 -> "Also from ${names[0]}"
            2 -> "Also from ${names[0]} and ${names[1]}"
            3 -> "Also from ${names[0]}, ${names[1]} and ${names[2]}"
            else -> "Also from ${names[0]}, ${names[1]}, ${names[2]} and others"
        }
    }

    /**
     * Who wrote, for the quiet line under the date: "Ana wrote", "Ana and Leo wrote", "Ana, Leo
     * and others wrote". Names only, never a count. Null when no one is waiting.
     */
    fun wroteLine(people: List<Waiting>): String? {
        val names = people.mapNotNull { it.person }.distinct()
        return when (names.size) {
            0 -> null
            1 -> "${names[0]} wrote"
            2 -> "${names[0]} and ${names[1]} wrote"
            else -> "${names[0]}, ${names[1]} and others wrote"
        }
    }

    /** One line of text, without the marks some apps add, or null if nothing is left. */
    fun tidy(text: CharSequence?): String? {
        val s = text?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (s.isEmpty()) return null
        return if (s.length <= MAX_TEXT) s else s.take(MAX_TEXT - 1).trimEnd() + "…"
    }
}

/**
 * Finds the person the owner means from a few words they typed: "chrissy" for "Chrissy Mi
 * Amor ❤️", "mom" for "Mommy". Only a sure answer counts.
 */
object People {
    sealed interface Pick<out T> {
        data class One<T>(val item: T) : Pick<T>
        data class Several<T>(val items: List<T>) : Pick<T>
        data object None : Pick<Nothing>
    }

    /** The item when exactly one was found. */
    fun <T> Pick<T>.only(): T? = when (this) {
        is Pick.One -> item
        else -> null
    }

    /** Lowercase, without accents, emoji or marks, single-spaced. */
    fun plain(name: String): String {
        val noAccents = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return noAccents.lowercase()
            .replace(Regex("[^\\p{L}\\p{N} ]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** How well [typed] names [name]: 0 is the whole name, 1 its first word, 2 the start of a word. Null is no match. */
    fun score(typed: String, name: String): Int? {
        val q = plain(typed)
        val n = plain(name)
        if (q.isEmpty() || n.isEmpty()) return null
        if (q == n) return 0
        val words = n.split(' ')
        if (words.first() == q || n.startsWith("$q ")) return 1
        // A short start would match too much: "a" would be everyone.
        if (q.length >= 3 && (n.startsWith(q) || words.any { it.startsWith(q) })) return 2
        return null
    }

    /**
     * The one [items] entry [typed] names best, by [nameOf]. Two with the same name are the
     * same person when [samePerson] says so, such as two notifications from one chat.
     */
    fun <T> pick(typed: String, items: List<T>, nameOf: (T) -> String, samePerson: (T, T) -> Boolean = { a, b -> a == b }): Pick<T> {
        val scored = items.mapNotNull { item -> score(typed, nameOf(item))?.let { it to item } }
        val best = scored.minOfOrNull { it.first } ?: return Pick.None
        val top = scored.filter { it.first == best }.map { it.second }
        val distinct = top.fold(mutableListOf<T>()) { acc, item ->
            if (acc.none { samePerson(it, item) }) acc += item
            acc
        }
        return if (distinct.size == 1) Pick.One(top.first()) else Pick.Several(distinct)
    }
}
