package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoLight
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.RoseError
import com.example.ui.theme.TealAlmost

data class MinimalStatusIconOption(
    val key: String,
    val contentDescription: String,
    val icon: ImageVector,
    val brandColor: Color
)

fun buildStandardStatusOptions(
    unratedColor: Color,
    includeAll: Boolean = true,
    includeFlagged: Boolean = false
): List<MinimalStatusIconOption> = buildList {
    if (includeAll) {
        add(MinimalStatusIconOption("all", "All", Icons.Outlined.DoneAll, IndigoPrimary))
    }
    add(MinimalStatusIconOption("know", "Know", Icons.Outlined.CheckCircle, EmeraldSuccess))
    add(MinimalStatusIconOption("almost_learned", "Almost Learned", Icons.AutoMirrored.Outlined.TrendingUp, TealAlmost))
    add(MinimalStatusIconOption("confusion", "Confusion", Icons.Outlined.Psychology, AmberWarning))
    add(MinimalStatusIconOption("dont_know", "Don't Know", Icons.Outlined.Cancel, RoseError))
    add(MinimalStatusIconOption("unrated", "Unrated", Icons.Outlined.HelpOutline, unratedColor))
    if (includeFlagged) {
        add(MinimalStatusIconOption("flagged", "Flagged", Icons.Outlined.Flag, RoseError))
    }
}

@Composable
fun MinimalStatusIconButton(
    icon: ImageVector,
    contentDescription: String,
    brandColor: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 12.dp,
    unselectedContainerColor: Color? = null,
    unselectedBorderColor: Color? = null
) {
    val palette = LocalAppPalette.current
    val inactiveBg = unselectedContainerColor ?: if (palette.isDark) palette.surface else Color(0xFFF2F2F7)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(cornerRadius),
        color = if (isSelected) brandColor else inactiveBg,
        modifier = modifier.height(height)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isSelected) Color.White else brandColor,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun MinimalStatusIconRow(
    options: List<MinimalStatusIconOption>,
    isOptionSelected: (String) -> Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    buttonHeight: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    spacing: Dp = 8.dp,
    testTagPrefix: String? = null
) {
    val effectiveSpacing = if (options.size >= 7) minOf(spacing, 5.dp) else spacing
    val effectiveIconSize = if (options.size >= 7) minOf(iconSize, 18.dp) else iconSize
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(effectiveSpacing)
    ) {
        options.forEach { opt ->
            val btnModifier = Modifier
                .weight(1f)
                .let { base ->
                    if (!testTagPrefix.isNullOrBlank()) base.testTag("${testTagPrefix}_${opt.key}") else base
                }
            MinimalStatusIconButton(
                icon = opt.icon,
                contentDescription = opt.contentDescription,
                brandColor = opt.brandColor,
                isSelected = isOptionSelected(opt.key),
                onClick = { onSelect(opt.key) },
                height = buttonHeight,
                iconSize = effectiveIconSize,
                modifier = btnModifier
            )
        }
    }
}

@Composable
fun MinimalGridTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showCheckWhenSelected: Boolean = false,
    accentColor: Color = IndigoPrimary,
    minHeight: Dp = 42.dp,
    subtitle: String? = null
) {
    val palette = LocalAppPalette.current
    val inactiveBg = if (palette.isDark) palette.surface else Color(0xFFF2F2F7)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accentColor else inactiveBg,
        modifier = modifier.heightIn(min = minHeight)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = if (subtitle != null) 8.dp else 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    fontFamily = PoppinsFontFamily,
                    fontSize = if (label.length > 14) 11.5.sp else 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) Color.White else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                if (selected && showCheckWhenSelected) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 10.sp,
                    color = if (selected) Color.White.copy(alpha = 0.85f) else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MinimalAllToggleTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    val inactiveBg = if (palette.isDark) palette.surface else Color(0xFFF2F2F7)
    val selectedBg = if (palette.isDark) IndigoPrimary.copy(alpha = 0.28f) else IndigoPrimary.copy(alpha = 0.12f)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) selectedBg else inactiveBg,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) (if (palette.isDark) Color(0xFFC7D2FE) else IndigoPrimary) else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun <T> MinimalOptionGrid(
    items: List<T>,
    columns: Int,
    itemLabel: (T) -> String,
    isItemSelected: (T) -> Boolean,
    onItemClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    itemSubtitle: ((T) -> String?)? = null,
    showCheckWhenSelected: Boolean = false,
    accentColor: Color = IndigoPrimary,
    spacing: Dp = 8.dp,
    minTileHeight: Dp = 42.dp
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        items.chunked(columns).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                rowItems.forEach { item ->
                    MinimalGridTile(
                        label = itemLabel(item),
                        selected = isItemSelected(item),
                        onClick = { onItemClick(item) },
                        showCheckWhenSelected = showCheckWhenSelected,
                        accentColor = accentColor,
                        minHeight = minTileHeight,
                        subtitle = itemSubtitle?.invoke(item),
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
