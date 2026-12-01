package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.HomeSlot
import java.text.Normalizer

/**
 * Ranks apps for a query the way people actually type:
 *  0. exact name          "maps"  → Maps
 *  1. name prefix         "ma"    → Maps (before Amazon)
 *  2. word prefix         "music" → YouTube Music
 *  3. initials            "gm"    → Google Maps
 *  4. substring           "tube"  → YouTube
 * Ties keep alphabetical order. Diacritics and case are ignored.
 */
object AppSearch {

    /** [alias] is the owner's own name for the app, when that's the better match. */
    data class Match(val app: AppEntry, val score: Int, val alias: String? = null)

    fun rank(query: String, apps: List<AppEntry>, limit: Int = Int.MAX_VALUE): List<AppEntry> =
        if (normalize(query).isEmpty()) apps.take(limit) else matches(query, apps, emptyMap(), limit).map { it.app }

    /** As [rank], also matching [names]: what the owner calls apps on home, by app key. */
    fun matches(
        query: String,
        apps: List<AppEntry>,
        names: Map<String, List<String>>,
        limit: Int = Int.MAX_VALUE,
    ): List<Match> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        return apps.mapNotNull { app -> match(q, app, names[app.key].orEmpty()) }
            .sortedWith(
                compareBy<Match> { it.score }
                    .thenBy { it.alias == null }
                    .thenBy { normalize(it.alias ?: it.app.name) }
            )
            .take(limit)
    }

    private fun match(q: String, app: AppEntry, aliases: List<String>): Match? {
        val own = score(q, app.name)
        val (alias, best) = aliases.mapNotNull { name -> score(q, name)?.let { name to it } }
            .minByOrNull { it.second } ?: return own?.let { Match(app, it) }
        return if (own == null || best < own) Match(app, best, alias) else Match(app, own)
    }

    /** Names the owner has given apps on home, by app key. Finds each app as home does. */
    fun homeNames(slots: List<HomeSlot>, apps: List<AppEntry>): Map<String, List<String>> =
        slots.filterIsInstance<HomeSlot.App>().mapNotNull { slot ->
            val same = apps.filter { it.packageName == slot.packageName }
            val app = same.firstOrNull { slot.className == null || it.className == slot.className } ?: same.firstOrNull()
            app?.takeIf { it.name != slot.label }?.let { it.key to slot.label }
        }.groupBy({ it.first }, { it.second })

    /** Lower is better; null means no match. */
    fun score(normalizedQuery: String, name: String): Int? {
        val n = normalize(name)
        if (n.isEmpty()) return null
        val q = normalizedQuery
        if (n == q) return 0
        if (n.startsWith(q)) return 1
        val words = splitWords(name).map(::normalize).filter { it.isNotEmpty() }
        if (words.drop(1).any { it.startsWith(q) }) return 2
        if (q.length >= 2 && words.size >= q.length && words.joinToString("") { it.take(1) }.startsWith(q)) return 3
        if (n.replace(" ", "").contains(q.replace(" ", ""))) return 4
        return null
    }

    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase()
            .replace(NON_ALNUM, " ")
            .trim()
            .replace(SPACES, " ")

    /** Splits on spaces/punctuation and camel humps ("WhatsApp" → What, App). */
    private fun splitWords(name: String): List<String> =
        name.split(NON_ALNUM_RAW).flatMap { part -> part.split(CAMEL) }.filter { it.isNotBlank() }

    private val DIACRITICS = Regex("\\p{Mn}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val NON_ALNUM_RAW = Regex("[^\\p{L}\\p{N}]+")
    private val CAMEL = Regex("(?<=\\p{Ll})(?=\\p{Lu})")
    private val SPACES = Regex(" +")
}
