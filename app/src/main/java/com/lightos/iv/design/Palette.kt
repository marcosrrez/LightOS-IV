package com.lightos.iv.design

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

/** The five display surfaces. `key` is the persisted / agent-facing id. See DESIGN.md §2. */
enum class Surface(val key: String, val label: String) {
    Oled("oled", "OLED"),
    Glass("glass", "Glass"),
    Paper("paper", "Paper"),
    Amber("amber", "Amber"),
    Matte("matte", "Matte");

    companion object {
        /** Until the owner picks one. */
        val Default = Matte

        fun fromKey(key: String?): Surface = entries.firstOrNull { it.key == key } ?: Default
    }
}

/** A complete set of color roles. Components read roles, never literal colors. */
@Immutable
data class Palette(
    val surface: Surface,
    val ground: Color,
    val raised: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val signal: Color,
    val danger: Color,
    val scrim: Color,
    val isLight: Boolean,
    /** In dp, so it's the same size on every phone. [LText] scales it. */
    val textShadow: Shadow? = null,
) {
    val rule: Color get() = ink.copy(alpha = 0.12f)
    val press: Color get() = ink.copy(alpha = 0.08f)

    /** On anything filled with ink. Glass's ground is clear, so there it's raised. */
    val onInk: Color get() = if (surface == Surface.Glass) raised else ground

    /** Behind the app list. On Glass it dims home's own ground a little further. */
    val drawer: Color get() = if (surface == Surface.Glass) Color.Black.copy(alpha = 0.62f) else ground
}

/** Glass has no ground of its own to show, so its swatch suggests a dimmed wallpaper. */
val GlassSwatch = Brush.linearGradient(listOf(Color(0xFF6B6B69), Color(0xFF2A2A28)))

private val DarkScrim = Color.Black.copy(alpha = 0.60f)
private val LightScrim = Color(0xFF2A2416).copy(alpha = 0.35f)

fun paletteFor(surface: Surface): Palette = when (surface) {
    Surface.Oled -> Palette(
        surface = surface,
        ground = Color(0xFF000000),
        raised = Color(0xFF121211),
        ink = Color(0xFFF2EFE8),
        inkSoft = Color(0xFFB8B5AE),
        inkFaint = Color(0xFF858279),
        signal = Color(0xFFFFB547),
        danger = Color(0xFFFF6B5E),
        scrim = DarkScrim,
        isLight = false,
    )
    Surface.Glass -> Palette(
        surface = surface,
        // Dark enough that every text role passes 4.5:1 on a pure white wallpaper.
        ground = Color.Black.copy(alpha = 0.64f),
        // Solid: home's words must never show through a sheet's own.
        raised = Color(0xFF141413),
        ink = Color.White,
        inkSoft = Color.White.copy(alpha = 0.88f),
        inkFaint = Color.White.copy(alpha = 0.78f),
        signal = Color(0xFFFFD08A),
        danger = Color(0xFFFFCFC9),
        scrim = DarkScrim,
        isLight = false,
        textShadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 3f),
    )
    Surface.Paper -> Palette(
        surface = surface,
        ground = Color(0xFFF2F0EB),
        raised = Color(0xFFFBFAF7),
        ink = Color(0xFF141413),
        inkSoft = Color(0xFF4C4A46),
        inkFaint = Color(0xFF6A6761),
        signal = Color(0xFFA34A07),
        danger = Color(0xFFB3261E),
        scrim = LightScrim,
        isLight = true,
    )
    Surface.Amber -> Palette(
        surface = surface,
        ground = Color(0xFFEFE0C0),
        raised = Color(0xFFF6EAD0),
        ink = Color(0xFF1F1810),
        inkSoft = Color(0xFF54452F),
        inkFaint = Color(0xFF69593F),
        signal = Color(0xFF9A3E0A),
        danger = Color(0xFFA3241A),
        scrim = LightScrim,
        isLight = true,
    )
    Surface.Matte -> Palette(
        surface = surface,
        ground = Color(0xFF161615),
        raised = Color(0xFF20201E),
        ink = Color(0xFFE6E2D8),
        inkSoft = Color(0xFFB5B1A7),
        inkFaint = Color(0xFF8D8980),
        signal = Color(0xFFE8A33D),
        danger = Color(0xFFF07167),
        scrim = DarkScrim,
        isLight = false,
    )
}
