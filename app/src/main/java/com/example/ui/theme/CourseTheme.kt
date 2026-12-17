package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

/**
 * Strict minimal design tokens for the Exam section.
 * Light-mode values match the design spec exactly; dark-mode preserves contrast and calm neutrals.
 */
@Immutable
data class ExamNeutrals(
    val isDark: Boolean,
    val pageBackground: Color,
    val surface: Color,
    val cellFill: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val bodyOnCell: Color,
    val inactiveChipText: Color,
    val activeChipBg: Color,
    val activeChipText: Color,
    val correctText: Color,
    val correctTint: Color,
    val wrongText: Color,
    val wrongTint: Color,
    val skippedText: Color,
    val skippedTint: Color,
    val cardShadowAmbient: Color
)

private val LightExamNeutrals = ExamNeutrals(
    isDark = false,
    pageBackground = Color(0xFFF6F7F9),
    surface = Color(0xFFFFFFFF),
    cellFill = Color(0xFFF6F7F9),
    divider = Color(0xFFEEF0F3),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF6B7280),
    textTertiary = Color(0xFF9CA3AF),
    bodyOnCell = Color(0xFF374151),
    inactiveChipText = Color(0xFF4B5563),
    activeChipBg = Color(0xFF111827),
    activeChipText = Color(0xFFFFFFFF),
    correctText = Color(0xFF0F7A55),
    correctTint = Color(0xFFE6F4EE),
    wrongText = Color(0xFFC0264B),
    wrongTint = Color(0xFFF8E5EA),
    skippedText = Color(0xFFB45309),
    skippedTint = Color(0xFFF6EADF),
    cardShadowAmbient = Color(0x14101828)
)

private val DarkExamNeutrals = ExamNeutrals(
    isDark = true,
    pageBackground = Color(0xFF0B0F19),
    surface = Color(0xFF151C2C),
    cellFill = Color(0xFF1E2638),
    divider = Color(0xFF263044),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    textTertiary = Color(0xFF64748B),
    bodyOnCell = Color(0xFFCBD5E1),
    inactiveChipText = Color(0xFFCBD5E1),
    activeChipBg = Color(0xFFF1F5F9),
    activeChipText = Color(0xFF0B0F19),
    correctText = Color(0xFF34D399),
    correctTint = Color(0xFF102A22),
    wrongText = Color(0xFFFB7185),
    wrongTint = Color(0xFF331823),
    skippedText = Color(0xFFFBBF24),
    skippedTint = Color(0xFF332610),
    cardShadowAmbient = Color(0x00000000)
)

fun examNeutralsFor(isDark: Boolean): ExamNeutrals =
    if (isDark) DarkExamNeutrals else LightExamNeutrals

/**
 * Approved 6-color Course Accent Palette.
 * Exactly one accent per course; never mixed inside a course.
 */
@Immutable
data class CourseAccentPreset(
    val name: String,
    val accentHex: String,
    val accent: Color,
    val tint: Color
)

object CourseAccentPalette {
    val Indigo = CourseAccentPreset("Indigo", "#4F46E5", Color(0xFF4F46E5), Color(0xFFEEF0FF))
    val Teal = CourseAccentPreset("Teal", "#0F766E", Color(0xFF0F766E), Color(0xFFE3F3F0))
    val Orange = CourseAccentPreset("Orange", "#C2410C", Color(0xFFC2410C), Color(0xFFFDEDE3))
    val Rose = CourseAccentPreset("Rose", "#BE185D", Color(0xFFBE185D), Color(0xFFFCE7F1))
    val Sky = CourseAccentPreset("Sky", "#0369A1", Color(0xFF0369A1), Color(0xFFE0F2FE))
    val Violet = CourseAccentPreset("Violet", "#6D28D9", Color(0xFF6D28D9), Color(0xFFEEE8FD))

    val presets: List<CourseAccentPreset> = listOf(Indigo, Teal, Orange, Rose, Sky, Violet)

    fun byIndex(index: Int): CourseAccentPreset {
        val safeIdx = if (index < 0) 0 else index % presets.size
        return presets[safeIdx]
    }
}

@Immutable
data class CourseThemeData(
    val accent: Color,
    val tint: Color,
    val onAccent: Color = Color.White,
    val neutrals: ExamNeutrals = LightExamNeutrals,
    val accentHex: String = CourseAccentPalette.Indigo.accentHex
)

val LocalCourseTheme = staticCompositionLocalOf {
    CourseThemeData(
        accent = CourseAccentPalette.Indigo.accent,
        tint = CourseAccentPalette.Indigo.tint,
        onAccent = Color.White,
        neutrals = LightExamNeutrals,
        accentHex = CourseAccentPalette.Indigo.accentHex
    )
}

/**
 * Parses a #RRGGBB (or RRGGBB) hex string into a Compose Color, returning null if invalid.
 */
fun parseHexColorOrNull(raw: String?): Color? {
    val clean = raw?.trim()?.removePrefix("#") ?: return null
    if (clean.length != 6 && clean.length != 8) return null
    val hex = if (clean.length == 6) "FF$clean" else clean
    val argb = hex.toLongOrNull(16) ?: return null
    return Color(argb.toInt())
}

/**
 * Derives the soft tint surface as mix(accent, white, 0.88) in light mode,
 * or mix(accent, darkSurface, 0.82) in dark mode so accents remain calm and legible.
 */
fun deriveAccentTint(accent: Color, isDark: Boolean = false): Color {
    return if (isDark) {
        lerp(accent, DarkExamNeutrals.surface, 0.82f)
    } else {
        lerp(accent, Color.White, 0.88f)
    }
}

/**
 * Slightly lifts very dark accents in dark mode so text/icons stay readable on dark cards.
 */
private fun readableAccentForDark(accent: Color): Color {
    return lerp(accent, Color.White, 0.28f)
}

fun resolveCourseTheme(
    accentHex: String?,
    courseIndex: Int = 0,
    isDark: Boolean = false
): CourseThemeData {
    val preset = CourseAccentPalette.byIndex(courseIndex)
    val parsed = parseHexColorOrNull(accentHex)
    val matchingPreset = if (parsed != null) {
        CourseAccentPalette.presets.firstOrNull {
            it.accent.toArgb() == parsed.toArgb()
        }
    } else {
        null
    }
    val baseAccent = parsed ?: preset.accent
    val resolvedAccent = if (isDark) readableAccentForDark(baseAccent) else baseAccent
    val resolvedTint = when {
        isDark -> deriveAccentTint(baseAccent, isDark = true)
        matchingPreset != null -> matchingPreset.tint
        parsed != null -> deriveAccentTint(parsed, isDark = false)
        else -> preset.tint
    }
    val normalizedHex = if (parsed != null) {
        "#${Integer.toHexString(parsed.toArgb() and 0xFFFFFF).padStart(6, '0').uppercase()}"
    } else {
        preset.accentHex
    }
    return CourseThemeData(
        accent = resolvedAccent,
        tint = resolvedTint,
        onAccent = if (isDark) Color(0xFF0B0F19) else Color.White,
        neutrals = examNeutralsFor(isDark),
        accentHex = normalizedHex
    )
}

@Composable
fun ProvideCourseTheme(
    accentHex: String?,
    courseIndex: Int = 0,
    content: @Composable () -> Unit
) {
    val isDark = LocalAppPalette.current.isDark
    val theme = resolveCourseTheme(
        accentHex = accentHex,
        courseIndex = courseIndex,
        isDark = isDark
    )
    CompositionLocalProvider(LocalCourseTheme provides theme, content = content)
}
