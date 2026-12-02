package com.lightos.iv.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A launchable activity. Pure data (no Android types) so search and the resolver are
 * unit-testable. `userSerial` identifies the profile (personal / work).
 */
data class AppEntry(
    val name: String,
    val packageName: String,
    val className: String = "",
    val userSerial: Long = 0L,
    /** Where this app takes a search from others, if it does. */
    val searchActivity: String? = null,
    /** Its name as Android says it for another profile ("Work Gmail"), or null in the owner's own. */
    val profileName: String? = null,
) {
    /** For choosing between copies that share a name. */
    val fullName: String get() = profileName ?: name
    val key: String get() = "$packageName/$className/$userSerial"
}

/** Built-in tools that can sit on the home screen next to apps. */
@Serializable
enum class ToolId(
    val label: String,
    /** Its name in search and lists, where an app can share the plain one. */
    val listName: String = label,
) {
    Notes("Notes"),
    Focus("Focus"),
    Today("Today"),
    Assistant("Assistant"),
    Settings("Settings", listName = "LightOS settings"),
}

/** One of the home-screen words: an app or a built-in tool, with an optional custom label. */
@Serializable
sealed interface HomeSlot {
    val label: String

    @Serializable
    @SerialName("app")
    data class App(
        override val label: String,
        val packageName: String,
        val className: String? = null,
        /** The profile it was chosen from. Null on words saved before 10.12. */
        val userSerial: Long? = null,
    ) : HomeSlot {
        /** The app this word opens. A word with a profile never opens another profile's copy. */
        fun findIn(apps: List<AppEntry>): AppEntry? {
            val same = apps.filter { it.packageName == packageName && (userSerial == null || it.userSerial == userSerial) }
            return same.firstOrNull { className == null || it.className == className } ?: same.firstOrNull()
        }

        companion object {
            fun of(app: AppEntry) = App(app.fullName, app.packageName, app.className, app.userSerial)
        }
    }

    @Serializable
    @SerialName("tool")
    data class Tool(val tool: ToolId, val customLabel: String? = null) : HomeSlot {
        override val label: String get() = customLabel ?: tool.label
    }
}

/** At most. A small screen or large text shows fewer a page, on more pages. */
const val WORDS_PER_PAGE = 7
const val MAX_HOME_WORDS = WORDS_PER_PAGE * 3

/** Horizontal alignment of the resting home screen. */
@Serializable
enum class HomeAlign(val key: String, val label: String) {
    Left("left", "Left"),
    Center("center", "Center"),
    Right("right", "Right");

    companion object {
        fun fromKey(key: String?): HomeAlign = entries.firstOrNull { it.key == key } ?: Center
    }
}

/** Vertical placement of the home words block on screen. */
@Serializable
enum class HomePlacement(val key: String, val label: String, val topWeight: Float, val bottomWeight: Float) {
    Top("top", "Top", 0.25f, 1.35f),
    Center("center", "Middle", 0.85f, 0.85f),
    Lower("lower", "Lower", 1.15f, 0.42f);

    companion object {
        fun fromKey(key: String?): HomePlacement = entries.firstOrNull { it.key == key } ?: Center
    }
}

/** How search looks at the bottom of home. Words never move when it changes. */
@Serializable
enum class SearchStyle(val key: String, val label: String) {
    Text("text", "Text"),
    Bar("bar", "Bar"),
    LeftBar("left-bar", "Left bar"),
    SmallBar("small-bar", "Small bar"),
    Icon("icon", "Icon"),
}

/**
 * Where the owner left the search icon: [x] across home from 0 to 1, and [up] in dp above the
 * bottom row. Kept as chosen; when there's less room, it's only drawn nearer.
 */
@Serializable
data class SearchSpot(val x: Float = 0.5f, val up: Float = 0f)

/** Complete customizable layout & element visibility for the resting home screen. */
@Serializable
data class HomeLayoutConfig(
    val align: HomeAlign = HomeAlign.Center,
    val placement: HomePlacement = HomePlacement.Center,
    val showClock: Boolean = true,
    val showDate: Boolean = true,
    val showFocus: Boolean = true,
    /** "Ana wrote" under the date. Off until the owner turns it on. */
    val showWaiting: Boolean = false,
    val showSearch: Boolean = true,
    val searchStyle: SearchStyle = SearchStyle.Text,
    val searchSpot: SearchSpot = SearchSpot(),
)
