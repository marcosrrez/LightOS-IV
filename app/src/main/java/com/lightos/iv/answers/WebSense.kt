package com.lightos.iv.answers

/**
 * Small, on-phone judgments about a web search, made before and after asking Brave.
 * Pure and never online, so they cost nothing and are easy to test.
 */
object WebSense {
    private val I = RegexOption.IGNORE_CASE

    /** About right now: today's news, tonight's game. */
    private val TODAY = Regex(
        """\b(?:today|tonight|this morning|this evening|right now|breaking|live|just now|yesterday|last night|hoy|anoche|ayer|ahora)\b""", I,
    )

    /** Recent but not today: the latest, this week, how a match went. */
    private val RECENT = Regex(
        """\b(?:latest|newest|recent|recently|this week|news|headlines|standings|update|updates|[uú]ltim[oa]s?|noticias)\b""", I,
    )
    private val MONTH = Regex("""\b(?:this month|este mes)\b""", I)
    private val YEAR = Regex("""\b(?:this year|este a[nñ]o)\b""", I)

    /**
     * How fresh Brave's results should be, as its `freshness` value: past day, week, month or
     * year. Null when the question isn't about recent things. A match result looks back a
     * month, since the last game may not have been this week.
     */
    fun freshness(q: String): String? = when {
        TODAY.containsMatchIn(q) -> "pd"
        MONTH.containsMatchIn(q) -> "pm"
        YEAR.containsMatchIn(q) -> "py"
        RESULT.containsMatchIn(q) -> "pm"
        RECENT.containsMatchIn(q) -> "pw"
        else -> null
    }

    /** How a game or a vote went: "did Arsenal win", "Lakers score". */
    private val RESULT = Regex(
        """\bdid\b.*\b(?:win|lose)\b|\b(?:won|beat|score|scores|final score|result|results|gan[oó]|perdi[oó]|resultado)\b""", I,
    )

    /** Sites whose page is the source itself, or carefully edited: lifted a little. */
    private val TRUSTED = setOf(
        "wikipedia.org", "britannica.com", "reuters.com", "apnews.com", "bbc.com", "bbc.co.uk", "npr.org",
        "nytimes.com", "theguardian.com", "who.int", "cdc.gov", "nih.gov", "nature.com", "science.org",
        "mayoclinic.org", "espn.com", "premierleague.com", "nasa.gov", "un.org", "europa.eu",
    )

    /** Sites that mostly repeat others or keep pages behind a sign-in: lowered a little. */
    private val THIN = setOf("pinterest.com", "quora.com", "answers.com", "facebook.com", "instagram.com", "tiktok.com", "scribd.com")

    private val LISTICLE = Regex("""^(?:the\s+)?(?:top\s+)?\d+\s+(?:best|ways|things|reasons|tips|signs|facts|mistakes|tricks)\b""", I)
    private val CLICKBAIT = Regex(
        """\b(?:you won'?t believe|shocking|will blow your mind|this one trick|what happened next|doctors hate|must see|gone wrong)\b""", I,
    )

    private fun ends(host: String, sites: Set<String>) = sites.any { host == it || host.endsWith(".$it") }

    /** −1, 0 or 1: how much a page is likely to be the real thing, from its address and title. */
    fun standing(link: Link): Int {
        val host = link.site.lowercase()
        var score = 0
        if (ends(host, TRUSTED) || host.endsWith(".gov") || host.endsWith(".edu") || host.contains(".gov.") || host.contains(".edu.")) score += 1
        if (ends(host, THIN)) score -= 1
        if (LISTICLE.containsMatchIn(link.title) || CLICKBAIT.containsMatchIn(link.title)) score -= 1
        return score.coerceIn(-1, 1)
    }

    /**
     * The real thing first. Only nudges: Brave's order is kept within each standing, so a
     * trusted page moves above an ordinary one but never past one that's better matched and as good.
     */
    fun order(links: List<Link>): List<Link> = links.withIndex()
        .sortedWith(compareByDescending<IndexedValue<Link>> { standing(it.value) }.thenBy { it.index })
        .map { it.value }

    private val MARK = Regex("""\[(\d{1,2})]""")

    /**
     * Claude's short answer, kept only if it holds up: plain words, at most a few sentences,
     * and every [n] naming one of the [count] results. Marks past the end are taken out.
     */
    fun tidyBrief(text: String, count: Int): String? {
        val plain = text.trim()
            .replace("**", "").replace("__", "")
            .lines().joinToString(" ") { it.trim().removePrefix("- ").removePrefix("* ") }
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        if (plain.isEmpty() || plain.startsWith(NO_ANSWER) || plain.length > 600) return null
        val kept = MARK.replace(plain) { m -> if (m.groupValues[1].toInt() in 1..count) m.value else "" }
            .replace(Regex("""\s+([.,;:])"""), "$1")
        return kept.takeIf { MARK.containsMatchIn(it) }
    }

    /** What Claude says when the results don't answer the question. */
    const val NO_ANSWER = "NO_ANSWER"
}
