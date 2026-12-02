package com.lightos.iv.command

/** A question with a known good source. Nothing is sent until the owner taps it or presses Enter. */
sealed interface Lookup {
    data class Weather(val place: String) : Lookup
    data class About(val subject: String, val spanish: Boolean = false) : Lookup
}

/** Pages of the phone's own settings. The Android action for each is in the view model. */
enum class PhonePage(val label: String, val names: List<String>) {
    Wifi("Wi-Fi", listOf("wifi", "wi fi", "internet")),
    Bluetooth("Bluetooth", listOf("bluetooth")),
    Battery("Battery", listOf("battery", "bateria")),
    Display("Display", listOf("display", "brightness", "screen brightness", "brillo")),
    Sound("Sound", listOf("sound", "volume", "ringtone", "sonido", "volumen")),
    Storage("Storage", listOf("storage", "almacenamiento")),
    Location("Location", listOf("location settings", "gps")),
    Airplane("Airplane mode", listOf("airplane mode", "flight mode", "modo avion")),
    Accessibility("Accessibility", listOf("accessibility", "talkback", "accesibilidad")),
    DateTime("Date and time", listOf("date and time", "time zone")),
}

/** Works out where the owner wants to go, from the words alone. Pure, and never online. */
object Destinations {
    private val I = RegexOption.IGNORE_CASE

    /** Punctuation that people type but that means nothing here. */
    fun tidy(raw: String): String =
        raw.trim().replace('’', '\'').trimStart('¿', ' ').trimEnd('?', '!', ' ')

    private val OPEN = Regex("^(?:please\\s+)?(?:open|launch|go to|take me to|abre|abrir|ir a|ve a|ll[eé]vame a)\\s+(.+)$", I)

    /** What follows "open" or "take me to", or null. */
    fun target(text: String): String? = OPEN.matchEntire(text)?.groupValues?.get(1)?.trim()

    private val DIRECTIONS = Regex(
        "^(?:directions to|navigate to|drive to|walk to|how do i get to|take me to|c[oó]mo llegar a|c[oó]mo llego a|ll[eé]vame a)\\s+(.+)$", I,
    )

    fun directions(text: String): String? = DIRECTIONS.matchEntire(text)?.groupValues?.get(1)?.trim()

    private val NEARBY = Regex("^(?:find\\s+)?(.+?)\\s+(?:near me|nearby|cerca de m[ií]|cerca)$", I)

    fun nearby(text: String): String? = NEARBY.matchEntire(text)?.groupValues?.get(1)?.trim()

    private val CALL = Regex("^(?:call|dial|llama a|llamar a|llama|llamar)\\s+(\\+?[\\d\\s().-]{3,24})$", I)
    private val NUMBER = Regex("^(?:\\+?\\d{1,3}[ .-])?\\(?\\d{3}\\)?[ .-]\\d{3}[ .-]\\d{4}$")

    fun phone(text: String): String? {
        val found = CALL.matchEntire(text)?.groupValues?.get(1) ?: text.takeIf { NUMBER.matches(it) } ?: return null
        return found.trim().takeIf { n -> n.count { it.isDigit() } in 3..15 }
    }

    private val ADDRESS = Regex("^(https?://)?((?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+([a-z]{2,24}))(:\\d{1,5})?([/?#]\\S*)?$", I)

    /** Without "https://", only common endings count, so a file name isn't taken for a site. */
    private val ENDINGS = setOf(
        "com", "org", "net", "edu", "gov", "io", "co", "dev", "app", "ai", "me", "tv", "info",
        "us", "uk", "ca", "es", "mx", "ar", "cl", "pe", "eu", "de", "fr",
    )

    fun link(text: String): Suggestion.OpenLink? {
        val (scheme, host, ending) = ADDRESS.matchEntire(text)?.destructured ?: return null
        if (scheme.isEmpty() && ending.lowercase() !in ENDINGS) return null
        return Suggestion.OpenLink(if (scheme.isEmpty()) "https://$text" else text, host.lowercase().removePrefix("www."))
    }

    /** Best first. [exact] pages were named in full. */
    fun pages(q: String): List<Pair<PhonePage, Boolean>> {
        val name = q.removeSuffix(" settings")
        if (name.length < 3) return emptyList()
        return PhonePage.entries.mapNotNull { page ->
            when {
                page.names.any { it == q || it == name } -> page to true
                page.names.any { it.startsWith(name) } -> page to false
                else -> null
            }
        }.sortedByDescending { it.second }
    }

    private val ON_APP = Regex("^(?:(?:search|find|play|look up)\\s+(?:for\\s+)?)?(.+)\\s+(?:on|en)\\s+(.+)$", I)
    private val SEARCH_APP = Regex("^search\\s+(.+?)\\s+for\\s+(.+)$", I)

    /**
     * "lofi on YouTube", "search YouTube for lofi" and "YouTube lofi", for any app that
     * takes searches. [names] are what the owner calls apps on home, by app key.
     */
    fun searchIn(
        text: String,
        apps: List<com.lightos.iv.data.AppEntry>,
        names: Map<String, List<String>>,
    ): Suggestion.SearchIn? {
        val open = apps.filter { it.searchActivity != null }
        if (open.isEmpty()) return null
        fun called(name: String) = AppSearch.normalize(name).let { n ->
            open.firstOrNull { app -> (names[app.key].orEmpty() + app.name).any { AppSearch.normalize(it) == n } }
        }
        SEARCH_APP.matchEntire(text)?.destructured?.let { (app, query) ->
            called(app)?.let { return Suggestion.SearchIn(it, query.trim()) }
        }
        ON_APP.matchEntire(text)?.destructured?.let { (query, app) ->
            called(app)?.let { return Suggestion.SearchIn(it, query.trim()) }
        }
        val words = text.split(Regex("\\s+"))
        return (words.size - 1 downTo 1).firstNotNullOfOrNull { n ->
            called(words.take(n).joinToString(" "))?.let { Suggestion.SearchIn(it, words.drop(n).joinToString(" ")) }
        }
    }

    private val WEATHER = listOf(
        Regex("^(?:(?:what's|what is|how's|how is)\\s+)?(?:the\\s+)?(?:weather|forecast|temperature)(?:\\s+like)?(?:\\s+(?:today|tomorrow|now))?\\s+(?:in|for|at)\\s+(.+)$", I),
        Regex("^will it (?:rain|snow)(?:\\s+(?:today|tomorrow))?\\s+in\\s+(.+)$", I),
        Regex("^(?:(?:qu[eé]|c[oó]mo est[aá])\\s+)?(?:el\\s+)?(?:clima|pron[oó]stico|tiempo)(?:\\s+(?:hoy|mañana))?\\s+(?:hace\\s+)?en\\s+(.+)$", I),
        Regex("^(.+?)\\s+(?:weather|forecast)$", I),
    )
    private val JUST_WEATHER = listOf(
        Regex("^(?:(?:what's|what is|how's|how is)\\s+)?(?:the\\s+)?(?:weather|forecast|temperature)(?:\\s+like)?(?:\\s+(?:outside|today|tomorrow|tonight|now|right now))?$", I),
        Regex("^will it (?:rain|snow)(?:\\s+(?:today|tomorrow|tonight))?$", I),
        Regex("^(?:(?:qu[eé]|c[oó]mo est[aá])\\s+)?(?:(?:el\\s+)?(?:clima|pron[oó]stico)|el\\s+tiempo)(?:\\s+hace)?(?:\\s+(?:hoy|mañana))?$", I),
    )

    /** Weather, with no place named. */
    fun asksForWeather(text: String): Boolean = JUST_WEATHER.any { it.matches(text) }

    private const val LENGTH = "(?:(?:for|de|por)\\s+)?(\\d{1,3}|an?|one|una?|half an|media)(?:\\s*-?\\s*(m|mins?|minutes?|minutos?|h|hrs?|hours?|horas?))"
    private const val TIMER = "(?:focus(?:\\s+(?:timer|session))?|timer|temporizador)"
    private const val START = "^(?:please\\s+)?(?:(?:set|start|begin|pon|inicia|empieza)\\s+)?(?:(?:an?|my|un|mi)\\s+)?"

    /** "timer 10", "set a timer for 10 minutes". */
    private val TIMER_THEN_LENGTH = Regex("$START$TIMER(?:\\s+$LENGTH|\\s+(?:(?:for|de)\\s+)?(\\d{1,3}))?$", I)

    /** "10 minute timer", "start a 1-hour focus". */
    private val LENGTH_THEN_TIMER = Regex("$START$LENGTH\\s+$TIMER$", I)

    /** How long a focus was asked for: 25 minutes unless it says, or null if none was. */
    fun focusMinutes(text: String): Int? {
        val said = text.trim().trimEnd('.', '!', '?')
        TIMER_THEN_LENGTH.matchEntire(said)?.let { m ->
            val (amount, unit, bare) = m.destructured
            return if (amount.isNotEmpty()) minutes(amount, unit) else bare.toIntOrNull() ?: 25
        }
        return LENGTH_THEN_TIMER.matchEntire(said)?.let { m -> minutes(m.groupValues[1], m.groupValues[2]) }
    }

    private fun minutes(amount: String, unit: String): Int? {
        val hours = unit.startsWith("h", ignoreCase = true)
        return when (amount.lowercase()) {
            "half an", "media" -> if (hours) 30 else null
            "a", "an", "one", "un", "una" -> if (hours) 60 else 1
            else -> amount.toIntOrNull()?.let { if (hours) it * 60 else it }
        }
    }

    private val WHEN = Regex("\\s+(?:today|tomorrow|tonight|now|right now|this week|hoy|mañana)$", I)
    private val NOT_A_PLACE = setOf("what", "how", "is", "my", "local", "current", "today", "tomorrow", "weekend", "hourly", "weekly")

    private val ABOUT = Regex("^(?:(?:who|what)(?:'s| is| are| was| were)|define|tell me about)\\s+(?:(?:a|an|the)\\s+)?(.+)$", I)
    private val ABOUT_ES = Regex("^(?:qui[eé]n|qu[eé])\\s+(?:es|son|fue|fueron)\\s+(?:(?:el|la|los|las|un|una)\\s+)?(.+)$", I)

    /** Words that make it a question about now, about the owner, or a comparison: not one article. */
    private val NOT_AN_ARTICLE = setOf(
        "my", "your", "me", "i", "you", "it", "this", "that", "he", "she", "they", "time", "date", "today", "tonight",
        "tomorrow", "yesterday", "now", "latest", "current", "best", "worst", "price", "cost", "score", "weather",
        "difference", "between", "happening", "winning", "playing", "open", "mi", "tu", "hoy", "mejor", "precio",
    )

    fun lookup(text: String): Lookup? {
        WEATHER.firstNotNullOfOrNull { it.matchEntire(text) }?.let { m ->
            val place = m.groupValues[1].replace(WHEN, "").trim()
            val words = AppSearch.normalize(place).split(' ')
            val named = place.length in 2..60 && words != listOf("the") && words.none { it in NOT_A_PLACE }
            return if (named) Lookup.Weather(place) else null
        }
        ABOUT.matchEntire(text)?.let { m -> return article(m.groupValues[1])?.let { Lookup.About(it) } }
        ABOUT_ES.matchEntire(text)?.let { m -> return article(m.groupValues[1])?.let { Lookup.About(it, spanish = true) } }
        return null
    }

    private fun article(subject: String): String? {
        val words = AppSearch.normalize(subject).split(' ')
        return subject.trim().takeIf { it.any(Char::isLetter) && words.size <= 6 && words.none { w -> w in NOT_AN_ARTICLE } }
    }

    /** What kind of question needs the network, to send Enter the right way. */
    enum class Need { Assistant, Thinking, Article, Web }

    private val COMPOUND = Regex("""\b(?:and then|then|and also|y luego)\b""", I)
    private val ACTS = Regex("""^(?:text|call|message|start|open|set|turn|route|remind|send|play|switch)\b.*\band\b""", I)
    private val PERSONAL = Regex("""\b(?:my|mis?)\s+(?:schedule|calendar|notes?|day|agenda|notas|calendario)\b""", I)
    private val OPEN_QUESTION = Regex(
        """^(?:how|why|should|could|would|can|which|explain|compare|c[oó]mo|por\s?qu[eé])\b|\b(?:difference between|vs\.?|versus|pros and cons)\b""",
        I,
    )
    private val FRAMED = Regex("""^(?:who|what|when|where|did|does|do|is|are|was|were|qui[eé]n|qu[eé]|cu[aá]ndo|d[oó]nde)\b""", I)
    private val NAME = Regex("""^[\p{L}][\p{L}.'’\-]*(?:\s+[\p{L}][\p{L}.'’\-]*){0,2}$""")

    /**
     * Where a question goes once nothing on the phone answers it: several actions or the
     * owner's own day go to the assistant, as do open questions (how, why, which is better);
     * a short name is an article; anything else is a web search.
     */
    fun need(text: String): Need {
        val t = text.trim()
        return when {
            COMPOUND.containsMatchIn(t) || ACTS.containsMatchIn(t) || PERSONAL.containsMatchIn(t) -> Need.Assistant
            OPEN_QUESTION.containsMatchIn(t) -> Need.Thinking
            t.count(Char::isLetter) >= 4 && !FRAMED.containsMatchIn(t) && NAME.matches(t) &&
                AppSearch.normalize(t).split(' ').none { it in NOT_AN_ARTICLE } -> Need.Article
            else -> Need.Web
        }
    }

    private val ASKING = Regex("^(?:what's|what is|how much is|cu[aá]nto es)\\s+", I)

    /** "what is 15% of 80" without the asking. */
    fun sum(text: String): String = text.replace(ASKING, "")
}
