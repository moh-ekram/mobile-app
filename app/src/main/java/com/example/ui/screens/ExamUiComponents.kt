package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.RoseError
import com.example.ui.theme.selectFontForText

object ExamAccent {
    val Running = Color(0xFF10B981)
    val Archive = IndigoPrimary
    val Participated = Color(0xFF0EA5E9)
    val Routine = Color(0xFFF59E0B)
    val Leaderboard = Color(0xFF8B5CF6)
    val Wrong = RoseError
    val Skipped = Color(0xFFF59E0B)
    val Correct = EmeraldSuccess
}

@Composable
fun IosIconSquircle(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    iconSize: Dp = 18.dp,
    cornerRadius: Dp = 10.dp,
    enabled: Boolean = true,
    contentDescription: String? = null
) {
    val palette = LocalAppPalette.current
    val effectiveTint = if (enabled) tint else palette.textMuted.copy(alpha = 0.5f)
    val bgBrush = if (enabled) {
        Brush.linearGradient(
            colors = listOf(
                effectiveTint.copy(alpha = if (palette.isDark) 0.26f else 0.17f),
                effectiveTint.copy(alpha = if (palette.isDark) 0.14f else 0.08f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                palette.border.copy(alpha = 0.25f),
                palette.border.copy(alpha = 0.16f)
            )
        )
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(bgBrush),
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
    val palette = LocalAppPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (onBack != null) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = palette.background,
                    border = BorderStroke(0.5.dp, palette.border.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .size(40.dp)
                        .minimumInteractiveComponentSize()
                        .then(if (backTestTag.isNotBlank()) Modifier.testTag(backTestTag) else Modifier)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = backDescription,
                            tint = palette.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    fontFamily = selectFontForText(title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (trailingContent != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = trailingContent
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.4f))
    }
}

@Composable
fun IosSegmentedPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = IndigoPrimary,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    val containerColor by animateColorAsState(
        targetValue = if (selected) accentColor else palette.surface,
        label = "pill_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Color.White else palette.textSecondary,
        label = "pill_fg"
    )

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        border = if (selected) null else BorderStroke(0.6.dp, palette.border.copy(alpha = 0.45f)),
        modifier = modifier
            .height(36.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun IosCompactHorizontalTile(
    label: String,
    sublabel: String?,
    icon: ImageVector,
    iconColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = palette.background,
        border = BorderStroke(0.55.dp, palette.border.copy(alpha = 0.42f)),
        modifier = modifier
            .heightIn(min = 52.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            IosIconSquircle(
                icon = icon,
                tint = iconColor,
                size = 32.dp,
                iconSize = 17.dp,
                cornerRadius = 9.dp,
                enabled = enabled,
                contentDescription = label
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = label,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!sublabel.isNullOrBlank()) {
                    Text(
                        text = sublabel,
                        fontSize = 10.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun IosActionPillButton(
    label: String,
    icon: ImageVector,
    iconColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    val bgColor = if (emphasized && enabled) {
        iconColor.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
    } else {
        palette.background
    }
    val borderColor = if (emphasized && enabled) {
        iconColor.copy(alpha = 0.32f)
    } else {
        palette.border.copy(alpha = 0.42f)
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(0.6.dp, borderColor),
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            IosIconSquircle(
                icon = icon,
                tint = iconColor,
                size = 24.dp,
                iconSize = 14.dp,
                cornerRadius = 7.dp,
                enabled = enabled,
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ColoredGridOptionTile(
    label: String,
    icon: ImageVector,
    iconColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    val bgColor = if (emphasized && enabled) {
        iconColor.copy(alpha = if (palette.isDark) 0.14f else 0.08f)
    } else {
        palette.background
    }
    val borderColor = if (emphasized && enabled) {
        iconColor.copy(alpha = 0.30f)
    } else {
        palette.border.copy(alpha = 0.42f)
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(0.55.dp, borderColor),
        modifier = modifier
            .heightIn(min = 68.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            IosIconSquircle(
                icon = icon,
                tint = iconColor,
                size = 32.dp,
                iconSize = 17.dp,
                cornerRadius = 9.dp,
                enabled = enabled,
                contentDescription = label
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (!sublabel.isNullOrBlank()) {
                Text(
                    text = sublabel,
                    fontSize = 10.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun IosExamActionPill(
    label: String,
    count: Int,
    icon: ImageVector,
    iconColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = palette.background,
        border = BorderStroke(0.5.dp, palette.border.copy(alpha = 0.4f)),
        modifier = modifier
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 3.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                IosIconSquircle(
                    icon = icon,
                    tint = iconColor,
                    size = 22.dp,
                    iconSize = 12.dp,
                    cornerRadius = 6.dp,
                    enabled = enabled,
                    contentDescription = null
                )
                if (count > 0) {
                    Surface(
                        shape = CircleShape,
                        color = iconColor.copy(alpha = if (palette.isDark) 0.22f else 0.13f)
                    ) {
                        Text(
                            text = "$count",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = iconColor,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
                        )
                    }
                }
            }
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 9.sp,
                letterSpacing = (-0.2).sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = 0.6f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

