package com.example.ui.theme

import androidx.compose.ui.graphics.Color

val IndigoPrimary = Color(0xFF4F46E5)
val IndigoSecondary = Color(0xFF6366F1)
val IndigoLight = Color(0xFFEEF2FF)
val IndigoDark = Color(0xFF3730A3)

val EmeraldSuccess = Color(0xFF059669)
val EmeraldLight = Color(0xFFECFDF5)
val EmeraldBorder = Color(0xFFA7F3D0)

val RoseError = Color(0xFFE11D48)
val RoseLight = Color(0xFFFFF1F2)
val RoseBorder = Color(0xFFFECDD3)

val AmberWarning = Color(0xFFD97706)
val AmberLight = Color(0xFFFFFBEB)
val AmberBorder = Color(0xFFFDE68A)

val TealAlmost = Color(0xFF0891B2)
val TealAlmostLight = Color(0xFFECFEFF)
val TealAlmostBorder = Color(0xFFA5F3FC)

val SlateText = Color(0xFF0F172A)
val SlateMuted = Color(0xFF64748B)
val SlateLight = Color(0xFF8E9BB0)
val SlateBorder = Color(0xFFE2E8F0)
val SlateBg = Color(0xFFF8FAFC)
val CardBorder = Color(0xFFF1F5F9)

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = IndigoPrimary
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

fun normalizeWordStatus(rawStatus: String?): String {
    val s = rawStatus?.lowercase()?.trim() ?: return "unrated"
    return when {
        s == "almost_learned" || s == "almostlearned" || s == "almost learned" || s == "almost" || s.contains("almost") -> "almost_learned"
        s == "dont_know" || s == "dontknow" || s == "don't know" || s == "unknown" || s.contains("dont") || s.contains("don't") -> "dont_know"
        s == "confusion" || s == "confused" || s.contains("confus") -> "confusion"
        s == "know" || s == "known" || s == "learned" || (s.contains("know") && !s.contains("dont") && !s.contains("not")) -> "know"
        else -> "unrated"
    }
}

fun getWordStatusColor(rawStatus: String?, isDark: Boolean = false): Color {
    return when (normalizeWordStatus(rawStatus)) {
        "know" -> EmeraldSuccess
        "almost_learned" -> if (isDark) Color(0xFF22D3EE) else TealAlmost
        "dont_know" -> RoseError
        "confusion" -> AmberWarning
        else -> if (isDark) Color(0xFFA5B4FC) else IndigoPrimary
    }
}

