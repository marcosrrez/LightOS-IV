package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.data.ToolId
import java.text.Normalizer

/**
 * Ranks apps for a query the way people actually type:
 *  0. exact name          "maps"  → Maps
 *  1. name prefix         "ma"    → Maps (before Amazon)
 *  2. word prefix         "music" → YouTube Music
 *  3. initials            "gm"    → Google Maps
 *  4. substring           "tube"  → YouTube
 *  5. a small slip        "spotfy" → Spotify, only when nothing else matches
 * Ties go to what's on home, in home's order, then alphabetically. Nothing is learned from use. Diacritics and case are ignored.
 */
object AppSearch {

    /** Where things are on home, first to last. What isn't there comes after. */
    class HomeOrder(private val apps: Map<String, Int> = emptyMap(), private val tools: Map<ToolId, Int> = emptyMap()) {
        fun of(app: AppEntry): Int = apps[app.key] ?: Int.MAX_VALUE
        fun of(tool: ToolId): Int = tools[tool] ?: Int.MAX_VALUE
    }

    /** Finds each app as home does. Something there twice counts from its first place. */
    fun homeOrder(slots: List<HomeSlot>, apps: List<AppEntry>): HomeOrder {
        val appPlaces = mutableMapOf<String, Int>()
        val toolPlaces = mutableMapOf<ToolId, Int>()
        slots.forEachIndexed { i, slot ->
            when (slot) {
                is HomeSlot.App -> slot.findIn(apps)?.let { appPlaces.putIfAbsent(it.key, i) }
                is HomeSlot.Tool -> toolPlaces.putIfAbsent(slot.tool, i)
            }
        }
        return HomeOrder(appPlaces, toolPlaces)
    }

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
        home: HomeOrder = HomeOrder(),
    ): List<Match> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        val found = apps.mapNotNull { app -> match(q, app, names[app.key].orEmpty()) }
            .ifEmpty { apps.mapNotNull { app -> slip(q, app, names[app.key].orEmpty()) } }
        return found
            .sortedWith(
                compareBy<Match> { it.score }
                    .thenBy { home.of(it.app) }
                    .thenBy { it.alias == null }
                    .thenBy { normalize(it.alias ?: it.app.name) }
                    // The owner's own copy goes before another profile's.
                    .thenBy { it.app.profileName != null }
            )
            .take(limit)
    }

    private fun match(q: String, app: AppEntry, aliases: List<String>): Match? {
        // "Gmail" and "Work Gmail" both find the work copy.
        val own = listOfNotNull(score(q, app.name), app.profileName?.let { score(q, it) }).minOrNull()
        val (alias, best) = aliases.mapNotNull { name -> score(q, name)?.let { name to it } }
            .minByOrNull { it.second } ?: return own?.let { Match(app, it) }
        return if (own == null || best < own) Match(app, best, alias) else Match(app, own)
    }

    private fun slip(q: String, app: AppEntry, aliases: List<String>): Match? = when {
        q.length < 4 || ' ' in q -> null
        isSlip(q, normalize(app.name)) || isSlip(q, normalize(app.fullName)) -> Match(app, SLIP)
        else -> aliases.firstOrNull { isSlip(q, normalize(it)) }?.let { Match(app, SLIP, it) }
    }

    /** One letter wrong, missing, extra or swapped (two in long names), in a name or its start. */
    internal fun isSlip(q: String, name: String): Boolean {
        if (name.isEmpty() || name[0] != q[0]) return false
        val allowed = if (q.length >= 8) 2 else 1
        return (q.length - allowed..q.length + allowed).any { n ->
            n in 1..name.length && distance(q, name.take(n)) <= allowed
        }
    }

    private fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            val same = if (a[i - 1] == b[j - 1]) 0 else 1
            var best = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + same)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) best = minOf(best, d[i - 2][j - 2] + 1)
            d[i][j] = best
        }
        return d[a.length][b.length]
    }

    private const val SLIP = 5

    /** Names the owner has given apps on home, by app key. Finds each app as home does. */
    fun homeNames(slots: List<HomeSlot>, apps: List<AppEntry>): Map<String, List<String>> =
        slots.filterIsInstance<HomeSlot.App>().mapNotNull { slot ->
            slot.findIn(apps)?.takeIf { it.name != slot.label && it.fullName != slot.label }?.let { it.key to slot.label }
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
