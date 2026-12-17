package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CourseAccentPalette
import com.example.ui.theme.LocalCourseTheme

/**
 * Result status tokens only (never used decoratively).
 */
object ExamAccent {
    val DefaultAccent: Color get() = CourseAccentPalette.Indigo.accent
    val Correct = Color(0xFF0F7A55)
    val CorrectTint = Color(0xFFE6F4EE)
    val Wrong = Color(0xFFC0264B)
    val WrongTint = Color(0xFFF8E5EA)
    val Skipped = Color(0xFFB45309)
    val SkippedTint = Color(0xFFF6EADF)
}

@Composable
fun IosIconSquircle(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 12.dp,
    enabled: Boolean = true,
    contentDescription: String? = null
) {
    val theme = LocalCourseTheme.current
    val effectiveTint = if (enabled) tint else theme.neutrals.textTertiary
    val bgColor = if (enabled) theme.tint else theme.neutrals.cellFill
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = effectiveTint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun IosExamNavBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backTestTag: String = "",
    backDescription: String = "Back",
    applyStatusBarPadding: Boolean = true,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    ExamAppBar(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        backTestTag = backTestTag,
        backDescription = backDescription,
        applyStatusBarPadding = applyStatusBarPadding,
        trailingContent = trailingContent
    )
}
