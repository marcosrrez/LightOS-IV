package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.ToolId
import com.lightos.iv.inbox.Waiting

/** Something the command line can do right now, without the network. */
sealed interface Suggestion {
    val title: String
    val detail: String?

    /** It goes online: an article, web results, or the assistant. */
    val reachesOut: Boolean get() = false

    /** [alias] is the owner's own name for the app, when that's what matched. */
    data class OpenApp(val app: AppEntry, val alias: String? = null) : Suggestion {
        override val title get() = alias ?: app.fullName
        override val detail: String? get() = if (alias != null) app.fullName else null
    }

    data class OpenTool(val tool: ToolId) : Suggestion {
        override val title get() = tool.listName
        override val detail get() = if (tool.listName == tool.label) "LightOS" else null
    }

    data class StartFocus(val minutes: Int) : Suggestion {
        override val title get() = "Start a $minutes-minute focus"
        override val detail: String? get() = null
    }

    data class SaveNote(val text: String) : Suggestion {
        override val title get() = "Save note"
        override val detail get() = text
    }

    data class Calculate(val expression: String, val result: String) : Suggestion {
        override val title get() = "= $result"
        override val detail get() = "Copy result"
    }

    data class OpenLink(val url: String, val host: String) : Suggestion {
        override val title get() = "Go to $host"
        override val detail: String? get() = null
    }

    data class Directions(val place: String) : Suggestion {
        override val title get() = "Directions"
        override val detail get() = "To $place"
    }

    data class Nearby(val what: String) : Suggestion {
        override val title get() = "Find nearby"
        override val detail get() = "“$what” in maps"
    }

    data class Dial(val number: String) : Suggestion {
        override val title get() = number
        override val detail get() = "Opens your phone app. You press call."
    }

    data class OpenPage(val page: PhonePage) : Suggestion {
        override val title get() = page.label
        override val detail get() = "Phone settings"
    }

    data class SearchIn(val app: AppEntry, val query: String) : Suggestion {
        override val title get() = "Search ${app.name}"
        override val detail get() = "“$query”"
    }

    /** [typed] is what to search for instead if there's no sure answer. */
    data class LookUp(val lookup: Lookup, val typed: String) : Suggestion {
        override val reachesOut get() = true
        override val title get() = when (lookup) {
            is Lookup.Weather -> "Weather"
            is Lookup.About -> "Look it up"
        }
        override val detail get() = when (lookup) {
            is Lookup.Weather -> "“${lookup.place}” on Open-Meteo"
            is Lookup.About -> "“${lookup.subject}” on Wikipedia"
        }
    }

    /** Weather was asked for without a place, and none is saved yet. */
    data object ChooseWeatherPlace : Suggestion {
        override val title get() = "Weather"
        override val detail get() = "Choose your place first"
    }

    /** Web results from Brave Search with the owner’s key, shown in LightOS. */
    data class SearchWeb(val text: String) : Suggestion {
        override val reachesOut get() = true
        override val title get() = "Search the web"
        override val detail get() = "“$text”"
    }

    /** A reply to [to], who wrote in [app] and is waiting. Asked about before it's sent. */
    data class Reply(val key: String, val to: String, val app: String, val text: String) : Suggestion {
        override val title get() = "Reply to $to"
        override val detail get() = "In $app: “$text”"
    }

    data class Ask(val text: String, val assistantReady: Boolean) : Suggestion {
        override val reachesOut get() = true
        override val title get() = if (assistantReady) "Ask the assistant" else "Search the web"
        // Quoted, so it can't be mistaken for an app's name like the lines around it.
        override val detail get() = "“$text”"
    }
}

/**
 * The instant layer of the command line (DESIGN.md principle 3). Pure and synchronous:
 * it never touches the network, so it can run on every keystroke.
 *
 * Order: commands (note, focus, number, math, link) → a place, app search or lookup that was
 * clearly asked for → apps, tools and phone settings → ask / web search. "Open" or "take me
 * to" puts an app with that name first.
 */
object Resolver {

    private val NOTE = Regex("^(?:note|jot|remember|todo)\\s*[:\\-]?\\s+(.+)$", RegexOption.IGNORE_CASE)
    fun resolve(
        input: String,
        apps: List<AppEntry>,
        assistantReady: Boolean,
        names: Map<String, List<String>> = emptyMap(),
        maxApps: Int = 4,
        home: AppSearch.HomeOrder = AppSearch.HomeOrder(),
        weatherPlace: String? = null,
        webResults: Boolean = false,
        waiting: List<Waiting> = emptyList(),
    ): List<Suggestion> {
        val raw = input.trim()
        if (raw.isEmpty()) return emptyList()
        val out = mutableListOf<Suggestion>()

        NOTE.matchEntire(raw)?.let { out += Suggestion.SaveNote(it.groupValues[1].trim()) }
        ReplyText.parse(raw, waiting)?.let { out += it }

        val focusMinutes = Destinations.focusMinutes(raw)
        if (focusMinutes != null && focusMinutes in 1..600) out += Suggestion.StartFocus(focusMinutes)

        val text = Destinations.tidy(raw)
        val target = Destinations.target(text)

        val phone = Destinations.phone(text)
        if (phone != null) {
            out += Suggestion.Dial(phone)
        } else {
            val sum = Destinations.sum(text)
            val result = Convert.evaluate(sum) ?: if (MathEval.looksLikeMath(sum)) MathEval.evaluate(sum) else null
            result?.let { out += Suggestion.Calculate(sum, it) }
        }
        Destinations.link(target ?: text)?.let { out += it }

        val named = target ?: raw
        val q = AppSearch.normalize(named)
        val ranked = AppSearch.matches(named, apps, names, maxApps, home)
        val places = listOfNotNull(
            Destinations.directions(text)?.let { Suggestion.Directions(it) },
            Destinations.nearby(text)?.let { Suggestion.Nearby(it) },
            Destinations.searchIn(text, apps, names),
            Destinations.lookup(text)?.let { Suggestion.LookUp(it, raw) }
                ?: if (!Destinations.asksForWeather(text)) null
                else weatherPlace?.let { Suggestion.LookUp(Lookup.Weather(it), raw) } ?: Suggestion.ChooseWeatherPlace,
        )
        val openable = openable(q, ranked, home)
        val namesAnApp = (target != null && ranked.firstOrNull()?.let { it.score <= 1 } == true) ||
            ranked.firstOrNull()?.score == 0
        if (namesAnApp) out += openable + places else out += places + openable

        // One word that's still finding an app is being typed, not looked up.
        val typingAnApp = ranked.isNotEmpty() && ' ' !in raw
        out += network(raw, text, assistantReady, webResults, looked = places.any { it is Suggestion.LookUp }, named = namesAnApp || typingAnApp)
        return out
    }

    /**
     * The network's rows, the one Enter should take first. The assistant takes several actions,
     * the owner's own day and open questions; a short name is an article; the rest is a web
     * search, with the assistant offered after it.
     */
    private fun network(
        raw: String,
        text: String,
        assistantReady: Boolean,
        webResults: Boolean,
        looked: Boolean,
        named: Boolean,
    ): List<Suggestion> {
        val web: Suggestion = if (webResults) Suggestion.SearchWeb(raw) else Suggestion.Ask(raw, false)
        val ask = Suggestion.Ask(raw, true).takeIf { assistantReady }
        val rows = when (Destinations.need(text)) {
            Destinations.Need.Assistant, Destinations.Need.Thinking -> listOfNotNull(ask, web)
            Destinations.Need.Article ->
                if (looked || named) listOfNotNull(web, ask)
                else listOfNotNull(Suggestion.LookUp(Lookup.About(raw.trim()), raw), web, ask)
            Destinations.Need.Web -> listOfNotNull(web, ask)
        }
        return rows.distinct()
    }

    private fun openable(q: String, ranked: List<AppSearch.Match>, home: AppSearch.HomeOrder): List<Suggestion> {
        if (q.isEmpty()) return emptyList()
        val tools = ToolId.entries.mapNotNull { t -> AppSearch.score(q, t.listName)?.let { it to t } }
        val pages = Destinations.pages(q)
        // Tools that match as well as the best app go first, unless the owner named that app
        // themselves or has it ahead of the tool on home. Weaker tool matches go after apps.
        val best = ranked.firstOrNull()
        val (before, after) = tools.partition { (score, tool) ->
            best == null || score < best.score || 
                (score == best.score && best.alias == null && home.of(tool) <= home.of(best.app))
        }
        // A settings page named in full goes before anything but an app or tool of that name.
        val exact = best?.score == 0 || tools.any { it.first == 0 }
        val (pagesFirst, pagesLast) = pages.partition { it.second && !exact }
        return pagesFirst.map { Suggestion.OpenPage(it.first) } +
            before.sortedWith(compareBy({ it.first }, { home.of(it.second) })).map { Suggestion.OpenTool(it.second) } +
            ranked.map { Suggestion.OpenApp(it.app, it.alias) } +
            after.sortedBy { it.first }.map { Suggestion.OpenTool(it.second) } +
            pagesLast.map { Suggestion.OpenPage(it.first) }
    }
}
