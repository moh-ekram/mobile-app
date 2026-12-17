package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalCourseTheme
import com.example.ui.theme.examFontForText

/**
 * Reusable minimal white card: radius 20dp, soft shadow 0 1px 2px rgba(16,24,40,.05), no border.
 */
@Composable
fun ExamSurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalCourseTheme.current
    val shape = RoundedCornerShape(20.dp)
    val shadowMod = if (theme.neutrals.isDark) {
        Modifier
    } else {
        Modifier.shadow(
            elevation = 2.dp,
            shape = shape,
            ambientColor = theme.neutrals.cardShadowAmbient,
            spotColor = theme.neutrals.cardShadowAmbient
        )
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = theme.neutrals.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = modifier
                .then(shadowMod)
                .clip(shape)
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            shape = shape,
            color = theme.neutrals.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = modifier.then(shadowMod)
        ) {
            Column(content = content)
        }
    }
}

/**
 * Minimal white App Bar: height 76dp, 1dp #EEF0F3 bottom border,
 * back arrow in course accent, two-line title (title + ellipsized subtitle).
 */
@Composable
fun ExamAppBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backTestTag: String = "",
    backDescription: String = "Back",
    applyStatusBarPadding: Boolean = false,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val theme = LocalCourseTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.neutrals.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
                .heightIn(min = 76.dp)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .then(if (backTestTag.isNotBlank()) Modifier.testTag(backTestTag) else Modifier)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = backDescription,
                        tint = theme.accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(8.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    fontFamily = examFontForText(title),
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.neutrals.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontFamily = examFontForText(subtitle),
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = theme.neutrals.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (trailingContent != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    content = trailingContent
                )
            } else {
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = theme.neutrals.divider)
    }
}

/**
 * Tinted icon square: 40x40dp, radius 12dp, course tint fill + course accent icon.
 */
@Composable
fun ExamTintedIconSquare(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 12.dp,
    tintOverride: Color? = null,
    backgroundOverride: Color? = null,
    contentDescription: String? = null
) {
    val theme = LocalCourseTheme.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(backgroundOverride ?: theme.tint),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tintOverride ?: theme.accent,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Small caps metadata label: 11sp, SemiBold, letter-spacing 0.06em, #9CA3AF.
 */
@Composable
fun ExamSmallCapsLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null
) {
    val theme = LocalCourseTheme.current
    Text(
        text = text.uppercase(),
        fontFamily = InterFontFamily,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.66.sp,
        color = color ?: theme.neutrals.textTertiary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/**
 * Primary course action button: height 46dp, radius 12dp, solid accent fill, white text 14sp/600.
 */
@Composable
fun ExamPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val bgColor = if (enabled) theme.accent else theme.neutrals.cellFill
    val fgColor = if (enabled) theme.onAccent else theme.neutrals.textTertiary

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        modifier = modifier
            .height(46.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = label,
                fontFamily = examFontForText(label),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Secondary neutral button: height 46dp, radius 12dp, fill #F6F7F9, text #374151, icon in accent.
 */
@Composable
fun ExamSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    iconTintOverride: Color? = null,
    textColorOverride: Color? = null,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val fgColor = if (enabled) (textColorOverride ?: theme.neutrals.bodyOnCell) else theme.neutrals.textTertiary
    val iconColor = if (enabled) (iconTintOverride ?: theme.accent) else theme.neutrals.textTertiary

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = theme.neutrals.cellFill,
        modifier = modifier
            .height(46.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = label,
                fontFamily = examFontForText(label),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact neutral button row item for question cards (Explanation / Flag / Percentage).
 * Same neutral fill #F6F7F9, #374151 text, icon in course accent.
 */
@Composable
fun ExamCompactNeutralButton(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val bgColor = if (active) theme.tint else theme.neutrals.cellFill
    val textColor = if (active) theme.accent else theme.neutrals.bodyOnCell

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        modifier = modifier
            .heightIn(min = 44.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = theme.accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontFamily = InterFontFamily,
                fontSize = 11.5.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Action cell (icon + label): equal width, height 54dp, radius 12dp, fill #F6F7F9,
 * icon 18dp in course accent, label 11sp #374151, optional tiny accent count at top-right.
 */
@Composable
fun ExamActionCell(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 0,
    showZeroCount: Boolean = false,
    enabled: Boolean = true,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val iconColor = if (enabled) theme.accent else theme.neutrals.textTertiary
    val labelColor = if (enabled) theme.neutrals.bodyOnCell else theme.neutrals.textTertiary

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = theme.neutrals.cellFill,
        modifier = modifier
            .height(54.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            if (count > 0 || showZeroCount) {
                Text(
                    text = "$count",
                    fontFamily = InterFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) theme.accent else theme.neutrals.textTertiary,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 3.dp)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    fontFamily = InterFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * Filter chip: height 36dp, radius 18dp, horizontal padding 14dp, 13sp/500.
 * Inactive: white + #4B5563. Active: #111827 + white.
 */
@Composable
fun ExamFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val bgColor = if (selected) theme.neutrals.activeChipBg else theme.neutrals.surface
    val fgColor = if (selected) theme.neutrals.activeChipText else theme.neutrals.inactiveChipText

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .heightIn(min = 36.dp)
            .then(
                if (!theme.neutrals.isDark && !selected) {
                    Modifier.shadow(
                        elevation = 1.dp,
                        shape = RoundedCornerShape(18.dp),
                        ambientColor = theme.neutrals.cardShadowAmbient,
                        spotColor = theme.neutrals.cardShadowAmbient
                    )
                } else {
                    Modifier
                }
            )
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Underline tabs: height 44dp, active text in course accent + 2dp accent bottom line, inactive #6B7280.
 */
@Composable
fun <T> ExamUnderlineTabs(
    tabs: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagFor: (T) -> String = { "" }
) {
    val theme = LocalCourseTheme.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(theme.neutrals.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { (item, label) ->
                val isSelected = item == selected
                val tag = testTagFor(item)
                Column(
                    modifier = Modifier
                        .height(44.dp)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 10.dp)
                        .width(IntrinsicSize.Max)
                        .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = label,
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) theme.accent else theme.neutrals.textSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (isSelected) theme.accent else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = theme.neutrals.divider)
    }
}

/**
 * Pill badge for scores and statuses: height 24-26dp, CircleShape, tint background + solid text.
 */
@Composable
fun ExamScorePill(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color? = null,
    backgroundColor: Color? = null
) {
    val theme = LocalCourseTheme.current
    Surface(
        shape = CircleShape,
        color = backgroundColor ?: theme.tint,
        modifier = modifier.heightIn(min = 24.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontFamily = InterFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor ?: theme.accent,
                maxLines = 1
            )
        }
    }
}

/**
 * Minimal white search field: radius 14dp, height 44dp.
 */
@Composable
fun ExamSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    testTag: String = "exam_search_input"
) {
    val theme = LocalCourseTheme.current
    val shape = RoundedCornerShape(14.dp)
    Surface(
        shape = shape,
        color = theme.neutrals.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .then(
                if (!theme.neutrals.isDark) {
                    Modifier.shadow(
                        elevation = 1.dp,
                        shape = shape,
                        ambientColor = theme.neutrals.cardShadowAmbient,
                        spotColor = theme.neutrals.cardShadowAmbient
                    )
                } else {
                    Modifier
                }
            )
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Search",
                tint = theme.neutrals.textTertiary,
                modifier = Modifier.size(18.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontFamily = InterFontFamily,
                        fontSize = 14.sp,
                        color = theme.neutrals.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(theme.accent),
                    textStyle = TextStyle(
                        fontFamily = examFontForText(value),
                        fontSize = 14.sp,
                        color = theme.neutrals.textPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear search",
                        tint = theme.neutrals.textTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

enum class ExamOptionState {
    DEFAULT,
    SELECTED,
    CORRECT,
    WRONG,
    SKIPPED_ANSWER
}

/**
 * Consistent MCQ option row used in both Exam Runner and Marksheet.
 * Neutral default fill #F6F7F9; correct/wrong/skipped use semantic status tint + 1.5dp border + solid letter circle.
 */
@Composable
fun ExamOptionRow(
    letter: String,
    text: String,
    state: ExamOptionState,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals

    val (fillColor, borderColor, circleColor, circleTextColor, labelColor) = when (state) {
        ExamOptionState.DEFAULT -> OptionColors(
            fill = n.cellFill,
            border = null,
            circleBg = n.surface,
            circleFg = n.textSecondary,
            text = n.bodyOnCell
        )
        ExamOptionState.SELECTED -> OptionColors(
            fill = theme.accent.copy(alpha = if (n.isDark) 0.18f else 0.10f),
            border = null,
            circleBg = theme.accent,
            circleFg = theme.onAccent,
            text = n.textPrimary
        )
        ExamOptionState.CORRECT -> OptionColors(
            fill = n.correctTint,
            border = n.correctText,
            circleBg = n.correctText,
            circleFg = Color.White,
            text = n.textPrimary
        )
        ExamOptionState.WRONG -> OptionColors(
            fill = n.wrongTint,
            border = n.wrongText,
            circleBg = n.wrongText,
            circleFg = Color.White,
            text = n.textPrimary
        )
        ExamOptionState.SKIPPED_ANSWER -> OptionColors(
            fill = n.skippedTint,
            border = n.skippedText,
            circleBg = n.skippedText,
            circleFg = Color.White,
            text = n.textPrimary
        )
    }

    val shape = RoundedCornerShape(12.dp)
    val borderStroke = borderColor?.let { BorderStroke(1.5.dp, it) }

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(circleColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = letter,
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = circleTextColor
                )
            }
            Text(
                text = text,
                fontFamily = examFontForText(text),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = if (state == ExamOptionState.DEFAULT) FontWeight.Normal else FontWeight.Medium,
                color = labelColor,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = fillColor,
            border = borderStroke,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
        ) {
            rowContent()
        }
    } else {
        Surface(
            shape = shape,
            color = fillColor,
            border = borderStroke,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
        ) {
            rowContent()
        }
    }
}

private data class OptionColors(
    val fill: Color,
    val border: Color?,
    val circleBg: Color,
    val circleFg: Color,
    val text: Color
)
