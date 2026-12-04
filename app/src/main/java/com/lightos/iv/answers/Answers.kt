package com.lightos.iv.answers

import com.lightos.iv.command.AppSearch
import com.lightos.iv.command.Lookup
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * A short answer, always with where it came from. [detail] is a few words saying what it is.
 * When a name could mean several things, [matches] holds the likeliest and [text] is empty.
 */
data class Answer(
    val title: String,
    val text: String,
    val source: String,
    val url: String,
    val detail: String? = null,
    val matches: List<Match> = emptyList(),
    val links: List<Link> = emptyList(),
    /** What the web knows about the thing asked for, shown above its results. */
    val fact: Fact? = null,
    /** Claude's sentence or two from [links], with [n] naming them. Only with the owner's Claude key. */
    val brief: String? = null,
)

/** A web search's own card about a person, place or thing: a few lines, and up to three facts. */
data class Fact(
    val title: String,
    val detail: String?,
    val text: String?,
    val facts: List<Pair<String, String>>,
    val url: String?,
)

/** A web result: its title, its address, the site it's on, and a line about it. */
data class Link(val title: String, val url: String, val site: String, val snippet: String?)

/** Brave Search, with the owner's own API key. */
object BraveSearch {
    const val API = "https://api.search.brave.com/res/v1/web/search"

    /** Brave's own page of results, to see them all. */
    fun page(q: String): String =
        "https://search.brave.com/search".toHttpUrl().newBuilder().addQueryParameter("q", q).build().toString()

    /** Brave said no to the key, or to more searches for now. */
    class Refused(val badKey: Boolean) : IOException(if (badKey) "Key not accepted" else "Too many searches")
}

/** One thing a name could mean: an article's title and its few-word description. */
data class Match(val title: String, val detail: String?)

/** Reads the sources' replies. Anything unsure is null: no answer beats a wrong one. */
internal object AnswerParse {
    private val json = Json { ignoreUnknownKeys = true }

    private fun root(raw: String) = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    private fun JsonObject.obj(key: String) = this[key] as? JsonObject
    private fun JsonObject.list(key: String) = (this[key] as? JsonArray).orEmpty()
    private fun JsonObject.value(key: String) = this[key] as? JsonPrimitive
    private fun JsonObject.text(key: String) = value(key)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.numbers(key: String) = list(key).map { (it as? JsonPrimitive)?.doubleOrNull }

    /** The article, only if it (or a redirect to it) is called what was asked for. */
    fun article(raw: String, subject: String): Answer? {
        val query = root(raw)?.obj("query") ?: return null
        val page = query.list("pages").firstOrNull() as? JsonObject ?: return null
        if (page.obj("pageprops")?.containsKey("disambiguation") == true) return null
        val title = page.text("title") ?: return null
        val text = page.text("extract")?.let(::tidy)?.takeIf { it.isNotBlank() } ?: return null
        val url = page.text("fullurl")?.takeIf { it.startsWith("https://") } ?: return null
        val redirects = query.list("redirects").mapNotNull { (it as? JsonObject)?.text("from") }
        if ((redirects + title).none { name(it) == name(subject) }) return null
        val detail = page.text("description")?.trim()?.replaceFirstChar { it.uppercase() }
        return Answer(title, text, "Wikipedia", url, detail)
    }

    /**
     * An article's opening, made to read well in a few lines: whole sentences up to about
     * [MOST] characters (always the first), proper quotes, and none of the empty brackets
     * left behind where a pronunciation was taken out.
     */
    fun tidy(raw: String): String {
        val plain = raw.trim()
            .replace(Regex("""\(\s*\)"""), "")
            .replace(Regex("""\(\s*[;,]\s*"""), "(")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""\s+([,.;])"""), "$1")
        val kept = StringBuilder()
        for (sentence in sentences(plain)) {
            if (kept.isNotEmpty() && kept.length + 1 + sentence.length > MOST) break
            if (kept.isNotEmpty()) kept.append(' ')
            kept.append(sentence)
        }
        return curly(kept.toString())
    }

    private const val MOST = 400

    /** Splits after . ! or ? followed by a capital, but not after an initial or short abbreviation. */
    private fun sentences(text: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        Regex("""[.!?]\s+(?=["“¿¡]?\p{Lu})""").findAll(text).forEach { end ->
            val word = text.substring(start, end.range.first).substringAfterLast(' ')
            if (word.count { it.isLetter() } < 3 && word.none { it.isDigit() || it == ')' }) return@forEach
            out += text.substring(start, end.range.first + 1).trim()
            start = end.range.last + 1
        }
        if (start < text.length) out += text.substring(start).trim()
        return out.filter { it.isNotBlank() }
    }

    private fun curly(text: String) = buildString {
        text.forEachIndexed { i, c ->
            val opens = i == 0 || text[i - 1].isWhitespace() || text[i - 1] in "([{—–-/"
            append(
                when (c) {
                    '"' -> if (opens) '“' else '”'
                    '\'' -> if (opens) '‘' else '’'
                    else -> c
                },
            )
        }
    }

    /** The list of meanings, when what was asked for is one: its title and address. */
    fun meanings(raw: String, subject: String): Pair<String, String>? {
        val query = root(raw)?.obj("query") ?: return null
        val page = query.list("pages").firstOrNull() as? JsonObject ?: return null
        if (page.obj("pageprops")?.containsKey("disambiguation") != true) return null
        val title = page.text("title") ?: return null
        val url = page.text("fullurl")?.takeIf { it.startsWith("https://") } ?: return null
        val redirects = query.list("redirects").mapNotNull { (it as? JsonObject)?.text("from") }
        val asked = name(subject)
        if ((redirects + title).none { name(it.removeSuffix(" (disambiguation)")) == asked }) return null
        return title.removeSuffix(" (disambiguation)") to url
    }

    /** The likeliest articles from a search, in its order, leaving out other lists of meanings. */
    fun matches(raw: String, most: Int = 4): List<Match> =
        root(raw)?.obj("query")?.list("pages").orEmpty()
            .filterIsInstance<JsonObject>()
            .filter { it.obj("pageprops")?.containsKey("disambiguation") != true }
            .sortedBy { it.value("index")?.doubleOrNull ?: Double.MAX_VALUE }
            .mapNotNull { page ->
                val title = page.text("title") ?: return@mapNotNull null
                Match(title, page.text("description")?.trim()?.replaceFirstChar { it.uppercase() })
            }
            .distinctBy { it.title }
            .take(most)

    /**
     * A Brave reply's results, each once, as plain words: the two newest news stories first,
     * saying how old they are, then the web.
     */
    fun web(raw: String, most: Int = 6): List<Link> {
        val reply = root(raw) ?: return emptyList()
        fun links(key: String) = reply.obj(key)?.list("results").orEmpty()
            .filterIsInstance<JsonObject>()
            .mapNotNull { r ->
                val url = r.text("url")?.toHttpUrlOrNull()?.takeIf { it.isHttps || it.scheme == "http" } ?: return@mapNotNull null
                val title = r.text("title")?.let(::plainHtml)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val about = r.text("description")?.let(::plainHtml)?.takeIf { it.isNotBlank() }
                val age = r.text("age")?.let(::plainHtml)?.takeIf { key == "news" && it.isNotBlank() }
                Link(title, url.toString(), url.host.removePrefix("www."), listOfNotNull(age, about).joinToString(" · ").ifBlank { null })
            }
        return (links("news").take(2) + WebSense.order(links("web")))
            .distinctBy { it.url.trimEnd('/') }
            .take(most)
    }

    /** Brave's card about the thing asked for, if it has one. */
    fun fact(raw: String): Fact? {
        val card = root(raw)?.obj("infobox")?.list("results")?.firstOrNull() as? JsonObject ?: return null
        val title = card.text("title")?.let(::plainHtml)?.takeIf { it.isNotBlank() } ?: return null
        val detail = (card.text("description") ?: card.text("label"))?.let(::plainHtml)
            ?.takeIf { it.isNotBlank() && it.length <= 80 }?.replaceFirstChar { it.uppercase() }
        val text = card.text("long_desc")?.let(::plainHtml)?.let(::tidy)?.takeIf { it.isNotBlank() }
        val facts = (card["attributes"] as? JsonArray).orEmpty().mapNotNull { pair ->
            val parts = (pair as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::plainHtml) }
            val label = parts?.getOrNull(0)?.takeIf { it.isNotBlank() && it.length <= 30 } ?: return@mapNotNull null
            val value = parts.getOrNull(1)?.takeIf { it.isNotBlank() && it.length <= 60 } ?: return@mapNotNull null
            label.replaceFirstChar { it.uppercase() } to value
        }.take(3)
        val url = (card.text("url") ?: card.text("website_url"))?.toHttpUrlOrNull()?.takeIf { it.isHttps }?.toString()
        if (text == null && facts.isEmpty()) return null
        return Fact(title, detail, text, facts, url)
    }

    /** Brave marks matches with tags like <strong>, and escapes some characters. */
    fun plainHtml(s: String): String = s
        .replace(Regex("<[^>]*>"), "")
        .replace(Regex("&#(x[0-9a-fA-F]+|[0-9]+);")) { m ->
            val code = m.groupValues[1]
            val n = if (code.startsWith("x")) code.drop(1).toIntOrNull(16) else code.toIntOrNull()
            n?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: m.value
        }
        .replace("&quot;", "\"").replace("&ndash;", "–").replace("&mdash;", "—").replace("&hellip;", "…")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun name(s: String) = AppSearch.normalize(s).removePrefix("the ")

    class Place(val name: String, val latitude: Double, val longitude: Double)

    /** The first place found, or the first in the state or country named after a comma in [asked]. */
    fun place(raw: String, asked: String): Place? {
        val all = root(raw)?.list("results").orEmpty().filterIsInstance<JsonObject>()
        val within = asked.split(',').drop(1).map { AppSearch.normalize(it) }.filter { it.isNotEmpty() }
        // Portland, Maine isn't Portland, Oregon: with no match there's no sure answer.
        val found = all.firstOrNull { place -> within.all { it in regions(place) } } ?: return null
        val name = found.text("name") ?: return null
        val latitude = found.value("latitude")?.doubleOrNull ?: return null
        val longitude = found.value("longitude")?.doubleOrNull ?: return null
        // Many places share a name, so always say which one this is.
        val full = listOfNotNull(name, found.text("admin1"), found.text("country")).distinct().joinToString(", ")
        return Place(full, latitude, longitude)
    }

    /** Every name that says where [place] is, with US states' letters too. */
    private fun regions(place: JsonObject): Set<String> {
        val state = place.text("admin1")?.let { AppSearch.normalize(it) }
        val code = place.text("country_code")?.lowercase()
        return buildSet {
            listOf("admin1", "admin2", "country").forEach { key -> place.text(key)?.let { add(AppSearch.normalize(it)) } }
            code?.let { add(it) }
            if (code == "us") {
                addAll(listOf("usa", "america"))
                STATES[state]?.let { add(it) }
            }
            if (code == "gb") add("uk")
        }
    }

    private val STATES = (
        "alabama al,alaska ak,arizona az,arkansas ar,california ca,colorado co,connecticut ct,delaware de,florida fl," +
            "georgia ga,hawaii hi,idaho id,illinois il,indiana in,iowa ia,kansas ks,kentucky ky,louisiana la,maine me," +
            "maryland md,massachusetts ma,michigan mi,minnesota mn,mississippi ms,missouri mo,montana mt,nebraska ne," +
            "nevada nv,new hampshire nh,new jersey nj,new mexico nm,new york ny,north carolina nc,north dakota nd," +
            "ohio oh,oklahoma ok,oregon or,pennsylvania pa,rhode island ri,south carolina sc,south dakota sd," +
            "tennessee tn,texas tx,utah ut,vermont vt,virginia va,washington wa,west virginia wv,wisconsin wi," +
            "wyoming wy,district of columbia dc"
        ).split(',').associate { it.substringBeforeLast(' ') to it.substringAfterLast(' ') }

    fun weather(raw: String, place: String): Answer? {
        val root = root(raw) ?: return null
        val now = root.obj("current") ?: return null
        val temperature = now.value("temperature_2m")?.doubleOrNull ?: return null
        // Said once, as the forecast gives it rather than as it was asked for.
        val unit = root.obj("current_units")?.text("temperature_2m") ?: "°"
        val sky = sky(now.value("weather_code")?.intOrNull)
        val daily = root.obj("daily")
        val highs = daily?.numbers("temperature_2m_max").orEmpty()
        val lows = daily?.numbers("temperature_2m_min").orEmpty()
        val rain = daily?.numbers("precipitation_probability_max").orEmpty()
        fun day(name: String, i: Int): String? {
            val high = highs.getOrNull(i) ?: return null
            val low = lows.getOrNull(i) ?: return null
            val chance = rain.getOrNull(i)?.let {
                if (it == 0.0) " No rain or snow expected." else " ${it.roundToInt()}% chance of rain or snow."
            }.orEmpty()
            return "$name: ${high.roundToInt()}° high, ${low.roundToInt()}° low.$chance"
        }
        val first = listOfNotNull("${temperature.roundToInt()}$unit now", sky).joinToString(", ") + "."
        val text = listOfNotNull(first, day("Today", 0), day("Tomorrow", 1)).joinToString("\n")
        return Answer(place, text, "Open-Meteo", "https://open-meteo.com/")
    }

    /** WMO weather codes. */
    private fun sky(code: Int?): String? = when (code) {
        0 -> "clear"
        1 -> "mostly clear"
        2 -> "partly cloudy"
        3 -> "cloudy"
        45, 48 -> "foggy"
        in 51..57 -> "drizzle"
        in 61..67, in 80..82 -> "rain"
        in 71..77, 85, 86 -> "snow"
        in 95..99 -> "thunderstorms"
        else -> null
    }
}

/**
 * Asks a source directly. Only the subject or place is sent, only when asked for, and
 * nothing is kept. Null means there's no sure answer; [IOException] means no connection.
 */
class AnswerClient {
    private val http by lazy {
        OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    }

    /** Asks Brave Search with the owner's key. Null when it found nothing. */
    suspend fun web(key: String, q: String): Answer? {
        // About now ("last night", "latest"): only recent pages. If none, any age.
        val fresh = WebSense.freshness(q)
        val raw = send(braveRequest(key, q, fresh))
        val (found, links) = AnswerParse.web(raw).takeIf { it.isNotEmpty() }?.let { raw to it }
            ?: if (fresh != null) send(braveRequest(key, q, null)).let { r -> r to AnswerParse.web(r) } else (raw to emptyList())
        if (links.isEmpty()) return null
        return Answer(q, "", "Brave Search", BraveSearch.page(q), links = links, fact = AnswerParse.fact(found))
    }

    private fun braveRequest(key: String, q: String, freshness: String?): Request {
        val url = BraveSearch.API.toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("count", "8")
            .addQueryParameter("text_decorations", "false")
            .apply { if (freshness != null) addQueryParameter("freshness", freshness) }
            .build()
        return Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("X-Subscription-Token", key)
            .build()
    }

    /** The reply's text; Brave's refusals are told apart so the owner knows which. */
    private suspend fun send(request: Request): String = suspendCancellableCoroutine { waiting ->
        val call = http.newCall(request)
        waiting.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (waiting.isActive) waiting.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = runCatching {
                    response.use {
                        when {
                            it.isSuccessful -> it.peekBody(MAX_BYTES).string()
                            it.code in setOf(401, 403, 404, 422) -> throw BraveSearch.Refused(badKey = true)
                            it.code == 429 -> throw BraveSearch.Refused(badKey = false)
                            else -> throw IOException("HTTP ${it.code}")
                        }
                    }
                }
                if (!waiting.isActive) return
                body.fold({ waiting.resume(it) }, { waiting.resumeWithException(it) })
            }
        })
    }

    suspend fun find(lookup: Lookup): Answer? = when (lookup) {
        is Lookup.About -> {
            val site = if (lookup.spanish) "es" else "en"
            val url = "https://$site.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
                .addQueryParameter("action", "query")
                .addQueryParameter("format", "json")
                .addQueryParameter("formatversion", "2")
                .addQueryParameter("redirects", "1")
                .addQueryParameter("generator", "prefixsearch")
                .addQueryParameter("gpssearch", lookup.subject)
                .addQueryParameter("gpslimit", "1")
                .addQueryParameter("prop", "extracts|info|pageprops|description")
                .addQueryParameter("exintro", "1")
                .addQueryParameter("explaintext", "1")
                .addQueryParameter("exsentences", "3")
                .addQueryParameter("inprop", "url")
                .addQueryParameter("ppprop", "disambiguation")
                .build()
            val raw = get(url)
            raw?.let { AnswerParse.article(it, lookup.subject) }
                ?: raw?.let { AnswerParse.meanings(it, lookup.subject) }?.let { (title, list) ->
                    val search = "https://$site.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
                        .addQueryParameter("action", "query")
                        .addQueryParameter("format", "json")
                        .addQueryParameter("formatversion", "2")
                        .addQueryParameter("generator", "search")
                        .addQueryParameter("gsrsearch", lookup.subject)
                        .addQueryParameter("gsrlimit", "8")
                        .addQueryParameter("prop", "pageprops|description")
                        .addQueryParameter("ppprop", "disambiguation")
                        .build()
                    val found = get(search)?.let { AnswerParse.matches(it) }.orEmpty()
                    found.takeIf { it.size >= 2 }?.let { Answer(title, "", "Wikipedia", list, matches = it) }
                }
        }
        is Lookup.Weather -> {
            val search = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
                .addQueryParameter("name", lookup.place.substringBefore(','))
                .addQueryParameter("count", if (',' in lookup.place) "100" else "1")
                .addQueryParameter("format", "json")
                .build()
            get(search)?.let { AnswerParse.place(it, lookup.place) }?.let { place ->
                val forecast = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
                    .addQueryParameter("latitude", place.latitude.toString())
                    .addQueryParameter("longitude", place.longitude.toString())
                    .addQueryParameter("timezone", "auto")
                    .addQueryParameter("current", "temperature_2m,weather_code")
                    .addQueryParameter("daily", "temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                    .addQueryParameter("forecast_days", "2")
                    .addQueryParameter("temperature_unit", if (usesFahrenheit()) "fahrenheit" else "celsius")
                    .build()
                get(forecast)?.let { AnswerParse.weather(it, place.name) }
            }
        }
    }

    private fun usesFahrenheit() = Locale.getDefault().country in setOf("US", "LR", "PR", "GU", "VI", "AS", "MP")

    private suspend fun get(url: HttpUrl): String? = suspendCancellableCoroutine { waiting ->
        // Says what kind of app this is, and nothing about whose it is.
        val call = http.newCall(Request.Builder().url(url).header("User-Agent", "AndroidLauncher/1.0").build())
        waiting.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (waiting.isActive) waiting.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = runCatching {
                    response.use { if (it.isSuccessful) it.peekBody(MAX_BYTES).string() else null }
                }
                if (!waiting.isActive) return
                body.fold({ waiting.resume(it) }, { waiting.resumeWithException(it) })
            }
        })
    }

    private companion object {
        const val MAX_BYTES = 512L * 1024
    }
}
