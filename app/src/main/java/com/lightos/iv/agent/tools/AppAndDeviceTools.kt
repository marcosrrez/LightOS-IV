package com.lightos.iv.agent.tools

import com.lightos.iv.answers.BraveSearch
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.speech.tts.TextToSpeech
import com.lightos.iv.agent.Tool
import com.lightos.iv.agent.ToolHost
import com.lightos.iv.agent.ToolResult
import com.lightos.iv.agent.bool
import com.lightos.iv.agent.int
import com.lightos.iv.agent.str
import com.lightos.iv.command.WebSearch
import com.lightos.iv.design.Surface
import com.lightos.iv.command.AppSearch
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.data.HomePlacement
import com.lightos.iv.data.SearchStyle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.add
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale

internal val ASKED_FIRST = ToolResult.ok(
    "Not opened yet. The owner pauses this app, so they're being asked first. Don't try again or suggest a way around it.",
)

class ListInstalledAppsTool(private val maxResults: Int = 60) : Tool {
    override val name = "list_installed_apps"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Looking through your apps"
    override val description = "List the installed apps the owner can launch. Returns name + packageName."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("limit", buildJsonObject { put("type", "integer"); put("description", "max apps to return") }) }
        putJsonArray("required") {  }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val limit = (args.int("limit") ?: maxResults).coerceAtLeast(1)
        val apps = host.apps.apps.value
        if (apps.isEmpty()) return ToolResult.ok("No apps loaded yet.")
        val rendered = apps.take(limit).joinToString("\n") { "- ${it.name} (${it.packageName})" }
        return ToolResult.ok("${apps.size} apps installed. First $limit:\n$rendered")
    }
}

class SearchAppsTool : Tool {
    override val name = "search_apps"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Looking for an app"
    override val description = "Find installed apps whose name or package matches the query."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("query", buildJsonObject { put("type", "string"); put("description", "app name to match") }) }
        putJsonArray("required") { add("query") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val q = args.str("query")?.trim().orEmpty()
        if (q.isBlank()) return ToolResult.ok("No query provided.")
        val matches = AppSearch.rank(q, host.apps.apps.value, 12)
        if (matches.isEmpty()) return ToolResult.ok("No apps matched \"$q\".")
        return ToolResult.ok(matches.joinToString("\n") { "- ${it.name} (${it.packageName})" })
    }
}

class OpenAppTool : Tool {
    override val name = "open_app"
    override fun summarize(args: JsonObject, host: ToolHost): String {
        val pkg = args.str("packageName")?.trim().orEmpty()
        val name = host.nameOf(pkg) ?: "the app"
        return if (host.paused(pkg)) "Asking before opening $name" else "Opening $name"
    }
    override val description = "Launch an installed app by package name. Returns whether it opened."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("packageName", buildJsonObject { put("type", "string"); put("description", "Android package name, e.g. com.spotify.music") }) }
        putJsonArray("required") { add("packageName") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val pkg = args.str("packageName")?.trim().orEmpty()
        if (pkg.isBlank()) return ToolResult.err("packageName is required")
        val intent = host.apps.launchIntentFor(pkg)
            ?: return ToolResult.err("No launchable app for package \"$pkg\". Use search_apps to find the right one.")
        return try {
            if (host.start(intent)) ToolResult.ok("Opened $pkg.") else ASKED_FIRST
        } catch (e: Exception) {
            ToolResult.err("Could not open $pkg: ${e.message}")
        }
    }
}

class RouteToTool : Tool {
    override val name = "route_to"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Opening directions to ${args.str("destination").orEmpty()}"
    override val description = "Open turn-by-turn navigation to a destination."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("destination", buildJsonObject { put("type", "string"); put("description", "address or place name") }) }
        putJsonArray("required") { add("destination") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val dest = args.str("destination")?.trim().orEmpty()
        if (dest.isBlank()) return ToolResult.err("destination is required")
        val uri = "google.navigation:q=${Uri.encode(dest)}"
        return try {
            if (host.start(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))) ToolResult.ok("Routing to $dest.") else ASKED_FIRST
        } catch (e: Exception) {
            // Fallback to a web maps URL.
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(dest)}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { if (host.start(web)) ToolResult.ok("Routing to $dest (web).") else ASKED_FIRST }
            catch (e2: Exception) { ToolResult.err("No maps app: ${e2.message}") }
        }
    }
}

class SearchWebTool : Tool {
    override val name = "search_web"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Searching the web for “${args.str("query").orEmpty()}”"
    override val description =
        "Search the web. When the owner has web results set up, this returns the top results to read; answer from them. Otherwise it opens the browser."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("query", buildJsonObject { put("type", "string") }) }
        putJsonArray("required") { add("query") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val q = args.str("query")?.trim().orEmpty()
        if (q.isBlank()) return ToolResult.err("query is required")
        val links = try {
            host.webResults(q)
        } catch (e: BraveSearch.Refused) {
            return ToolResult.err(if (e.badKey) "Brave Search didn't accept the owner's key." else "Brave Search says no more searches for now.")
        } catch (e: java.io.IOException) {
            return ToolResult.err("Couldn't reach Brave Search: no connection.")
        }
        if (links != null) {
            if (links.isEmpty()) return ToolResult.ok("No web results for \"$q\".")
            val read = links.mapIndexed { i, l ->
                "${i + 1}. ${l.title} (${l.site})" + (l.snippet?.let { "\n   $it" } ?: "") + "\n   ${l.url}"
            }.joinToString("\n")
            return ToolResult.ok(
                "Web results for \"$q\" from Brave Search:\n$read\n\n" +
                    "Answer from these in a few plain sentences. If they don't settle it, say so. " +
                    "End with a line \"Sources:\" naming the sites you used.",
            )
        }
        return try {
            if (WebSearch.open(q, host::start)) ToolResult.ok("Opened web results for \"$q\".") else ASKED_FIRST
        } catch (e: Exception) {
            ToolResult.err("No browser: ${e.message}")
        }
    }
}

class ToggleTorchTool : Tool {
    override val name = "toggle_torch"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Turning the flashlight ${if (args.bool("on") == false) "off" else "on"}"
    override val description = "Turn the flashlight on or off."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("on", buildJsonObject { put("type", "boolean"); put("description", "true to turn on, false to turn off") }) }
        putJsonArray("required") { add("on") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val on = args.bool("on") ?: true
        return try {
            val cm = host.context.getSystemService(android.content.Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return ToolResult.err("No camera with a flash")
            cm.setTorchMode(id, on)
            ToolResult.ok("Torch ${if (on) "on" else "off"}.")
        } catch (e: SecurityException) {
            ToolResult.err("The flashlight couldn't be used. Close other apps using the camera, then try again.")
        } catch (e: Exception) {
            ToolResult.err("The flashlight couldn't be used. Close other apps using the camera, then try again.")
        }
    }
}

class GetDeviceStatusTool : Tool {
    override val name = "get_device_status"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Checking battery and Do Not Disturb"
    override val description = "Return battery percent, charging state, and Do-Not-Disturb."

    override fun parameters(): JsonObject = buildJsonObject { put("type", "object"); putJsonObject("properties") {  } }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val s = host.device.status()
        return ToolResult.ok("Battery ${if (s.batteryPercent < 0) "unknown" else "${s.batteryPercent}%"} (${if (s.charging) "charging" else "on battery"}), DND ${if (s.dnd) "on" else "off"}.")
    }
}

class SetSurfaceTool : Tool {
    override val name = "set_surface"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Changing the surface"
    override val description = "Change the display surface. Surface one of: oled, glass, paper, amber, matte."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("surface", buildJsonObject { put("type", "string"); put("description", "oled | glass | paper | amber | matte") }) }
        putJsonArray("required") { add("surface") }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val key = args.str("surface")?.trim()?.lowercase().orEmpty()
        val surface = Surface.entries.firstOrNull { it.key == key }
            ?: return ToolResult.err("Unknown surface \"$key\". Use oled, glass, paper, amber, or matte.")
        host.setSurface(surface)
        host.statusBarLight(surface == Surface.Paper || surface == Surface.Amber)
        return ToolResult.ok("Surface set to ${surface.label}.")
    }
}

class ReadAloudTool : Tool {
    override val name = "read_aloud"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Reading aloud"
    override val description = "Speak text aloud using the system text-to-speech engine."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { put("text", buildJsonObject { put("type", "string"); put("description", "text to speak") }) }
        putJsonArray("required") { add("text") }
    }

    private var tts: TextToSpeech? = null

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val text = args.str("text")?.trim().orEmpty()
        if (text.isBlank()) return ToolResult.err("text is required")
        return try {
            if (tts == null) tts = TextToSpeech(host.context) { /* init */ }
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lightos_tts")
            ToolResult.ok("Reading aloud.")
        } catch (e: Exception) {
            ToolResult.err("TTS failed: ${e.message}")
        }
    }
}

class CustomizeHomeTool : Tool {
    override val name = "customize_home"
    override fun summarize(args: JsonObject, host: ToolHost): String = "Arranging home"
    override val description = "Customize the home screen layout and element visibility: horizontal alignment (left, center, right), vertical placement (top, center, lower), and showing or hiding the clock, date, live focus indicator, or bottom search prompt."

    override fun parameters(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("align", buildJsonObject { put("type", "string"); put("description", "left | center | right") })
            put("placement", buildJsonObject { put("type", "string"); put("description", "top | center | lower") })
            put("showClock", buildJsonObject { put("type", "boolean"); put("description", "true to show clock, false to hide time") })
            put("showDate", buildJsonObject { put("type", "boolean"); put("description", "true to show date, false to hide date") })
            put("showFocus", buildJsonObject { put("type", "boolean"); put("description", "true to show live focus countdown on home") })
            put("showSearch", buildJsonObject { put("type", "boolean"); put("description", "true to show search at the bottom, false to hide it") })
            put("searchStyle", buildJsonObject { put("type", "string"); put("description", "how search looks, which also shows it: text | bar | left-bar | small-bar | icon") })
        }
        putJsonArray("required") { }
    }

    override suspend fun run(args: JsonObject, host: ToolHost): ToolResult {
        val alignArg = args.str("align")?.trim()?.lowercase()
        val placeArg = args.str("placement")?.trim()?.lowercase()
        val showClock = args.bool("showClock")
        val showDate = args.bool("showDate")
        val showFocus = args.bool("showFocus")
        val searchArg = args.str("searchStyle")?.trim()?.lowercase()
        val searchStyle = SearchStyle.entries.firstOrNull { it.key == searchArg }
        val showSearch = args.bool("showSearch") ?: if (searchStyle != null) true else null

        var updatedSummary = ""
        host.updateHomeLayout { cur ->
            val next = cur.copy(
                align = alignArg?.let { k -> HomeAlign.entries.firstOrNull { it.key == k } } ?: cur.align,
                placement = placeArg?.let { k -> HomePlacement.entries.firstOrNull { it.key == k } } ?: cur.placement,
                showClock = showClock ?: cur.showClock,
                showDate = showDate ?: cur.showDate,
                showFocus = showFocus ?: cur.showFocus,
                showSearch = showSearch ?: cur.showSearch,
                searchStyle = searchStyle ?: cur.searchStyle,
            )
            updatedSummary = "align=${next.align.label}, placement=${next.placement.label}, clock=${next.showClock}, date=${next.showDate}, focus=${next.showFocus}, search=${if (next.showSearch) next.searchStyle.key else "hidden"}"
            next
        }
        return ToolResult.ok("Home screen updated ($updatedSummary).")
    }
}
