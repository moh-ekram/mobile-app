package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.MinimalOptionGrid
import com.example.ui.theme.*
import com.example.ui.util.FlashcardDesignConfig
import com.example.ui.util.FlashcardDesignManager
import com.example.ui.util.HapticHelper
import kotlin.math.roundToInt

/**
 * Minimal, borderless iOS-style settings tab for Flashcard Design.
 */
@Composable
fun FlashcardDesignTab(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    val hapticHelper = remember { HapticHelper(context) }

    var config by remember { mutableStateOf(FlashcardDesignManager.loadConfig(context)) }
    var isPreviewFlipped by remember { mutableStateOf(false) }

    fun updateConfig(newConfig: FlashcardDesignConfig) {
        config = newConfig
        FlashcardDesignManager.saveConfig(context, newConfig)
    }

    val previewRotation by animateFloatAsState(
        targetValue = if (isPreviewFlipped) 180f else 0f,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "flashcard_preview_flip"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("flashcard_design_tab"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // Header Row: Title & Minimal Text Reset Action
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Flashcard Design",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Tap the preview card to flip",
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }

                OutlinedButton(
                    onClick = {
                        hapticHelper.subtleTick()
                        val def = FlashcardDesignManager.resetToDefault(context)
                        config = def
                        isPreviewFlipped = false
                        Toast.makeText(context, "Reset to default style", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("reset_flashcard_design_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = IndigoPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Reset",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = IndigoPrimary
                    )
                }
            }
        }

        // Live Interactive Card Preview
        item {
            val resolvedBg = config.resolveCardBackgroundColor(palette.surface)
            val previewFontFamily = when (config.fontFamilyType) {
                "serif" -> FontFamily.Serif
                "monospace" -> FontFamily.Monospace
                "sans" -> FontFamily.SansSerif
                else -> PoppinsFontFamily
            }
            val previewTextAlign = if (config.textAlignment == "start") TextAlign.Start else TextAlign.Center

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .clip(RoundedCornerShape(config.cornerRadiusDp.dp))
                    .background(
                        if (config.cardStyle == "gradient") {
                            Brush.verticalGradient(listOf(resolvedBg, resolvedBg.copy(alpha = 0.85f)))
                        } else {
                            Brush.linearGradient(listOf(resolvedBg, resolvedBg))
                        }
                    )
                    .clickable {
                        hapticHelper.cardFlip()
                        isPreviewFlipped = !isPreviewFlipped
                    }
                    .padding(18.dp)
                    .then(
                        when (config.flipAnimationStyle) {
                            "flip_3d_v" -> Modifier.graphicsLayer {
                                rotationX = previewRotation
                                cameraDistance = 14f * density
                            }
                            else -> Modifier.graphicsLayer {
                                rotationY = previewRotation
                                cameraDistance = 14f * density
                            }
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                val showFront = previewRotation <= 90f
                if (showFront) {
                    Column(
                        horizontalAlignment = if (config.textAlignment == "start") Alignment.Start else Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Text(
                            text = "WORD",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textMuted,
                            letterSpacing = 0.8.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Ephemeral",
                            fontFamily = previewFontFamily,
                            fontSize = (config.place1MaxFontSize * 0.74f).sp,
                            fontWeight = FontWeight.Bold,
                            color = if (palette.isDark && resolvedBg == Color(0xFF1E293B)) Color.White else IndigoPrimary,
                            textAlign = previewTextAlign
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = if (config.textAlignment == "start") Alignment.Start else Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                when (config.flipAnimationStyle) {
                                    "flip_3d_v" -> Modifier.graphicsLayer { rotationX = 180f }
                                    else -> Modifier.graphicsLayer { rotationY = 180f }
                                }
                            )
                    ) {
                        Text(
                            text = "MEANING",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldSuccess,
                            letterSpacing = 0.8.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Lasting for a very short time",
                            fontFamily = previewFontFamily,
                            fontSize = (config.place2MaxFontSize * 0.74f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            textAlign = previewTextAlign
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Synonyms: Fleeting, Transient",
                            fontFamily = previewFontFamily,
                            fontSize = (config.place3MaxFontSize * 0.82f).sp,
                            color = palette.textMuted,
                            textAlign = previewTextAlign
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Style & Color
        item {
            Spacer(modifier = Modifier.height(20.dp))
            DesignSectionHeader("STYLE & COLOR")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Preset",
                    fontSize = 14.sp,
                    color = palette.textPrimary
                )
                MinimalOptionGrid(
                    items = FlashcardDesignManager.CARD_STYLES,
                    columns = 3,
                    itemLabel = { it.second },
                    isItemSelected = { config.cardStyle == it.first },
                    onItemClick = { (key, _) ->
                        hapticHelper.subtleTick()
                        updateConfig(config.copy(cardStyle = key))
                    },
                    minTileHeight = 40.dp
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Background Color",
                    fontSize = 14.sp,
                    color = palette.textPrimary
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FlashcardDesignManager.COLOR_PRESETS.chunked(4).forEach { rowSwatches ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowSwatches.forEach { swatch ->
                                val isSelected = config.backgroundColorHex.equals(swatch.hex, ignoreCase = true)
                                val swatchColor = if (swatch.hex == "default") palette.surface else {
                                    try { Color(android.graphics.Color.parseColor(swatch.hex)) } catch (_: Exception) { palette.surface }
                                }

                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            hapticHelper.subtleTick()
                                            updateConfig(config.copy(backgroundColorHex = swatch.hex))
                                        }
                                        .padding(vertical = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = swatch.name,
                                                tint = if (swatch.isDark) Color.White else IndigoPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = swatch.name,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) IndigoPrimary else palette.textMuted
                                    )
                                }
                            }
                            repeat(4 - rowSwatches.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Typography & Alignment
        item {
            Spacer(modifier = Modifier.height(22.dp))
            DesignSectionHeader("TYPOGRAPHY")

            FontSizeSliderItem(
                label = "Word Size",
                fontSizeSp = config.place1MaxFontSize,
                range = 18f..42f,
                palette = palette,
                onValueChange = { updateConfig(config.copy(place1MaxFontSize = it)) }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            FontSizeSliderItem(
                label = "Meaning Size",
                fontSizeSp = config.place2MaxFontSize,
                range = 14f..32f,
                palette = palette,
                onValueChange = { updateConfig(config.copy(place2MaxFontSize = it)) }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            FontSizeSliderItem(
                label = "Extra Size",
                fontSizeSp = config.place3MaxFontSize,
                range = 12f..24f,
                palette = palette,
                onValueChange = { updateConfig(config.copy(place3MaxFontSize = it)) }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Text Alignment",
                    fontSize = 14.sp,
                    color = palette.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("center" to "Center", "start" to "Left").forEach { (alignKey, label) ->
                        val isSelected = config.textAlignment == alignKey
                        DesignToggleButton(
                            label = label,
                            selected = isSelected,
                            onClick = {
                                hapticHelper.subtleTick()
                                updateConfig(config.copy(textAlignment = alignKey))
                            }
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Motion & Animations
        item {
            Spacer(modifier = Modifier.height(22.dp))
            DesignSectionHeader("MOTION")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Swipe Animation",
                    fontSize = 14.sp,
                    color = palette.textPrimary
                )
                MinimalOptionGrid(
                    items = FlashcardDesignManager.SWIPE_ANIMATIONS,
                    columns = 2,
                    itemLabel = { it.second },
                    isItemSelected = { config.swipeAnimationStyle == it.first },
                    onItemClick = { (key, _) ->
                        hapticHelper.subtleTick()
                        updateConfig(config.copy(swipeAnimationStyle = key))
                    },
                    minTileHeight = 40.dp
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Flip Animation",
                    fontSize = 14.sp,
                    color = palette.textPrimary
                )
                MinimalOptionGrid(
                    items = FlashcardDesignManager.FLIP_ANIMATIONS,
                    columns = 2,
                    itemLabel = { it.second },
                    isItemSelected = { config.flipAnimationStyle == it.first },
                    onItemClick = { (key, _) ->
                        hapticHelper.subtleTick()
                        updateConfig(config.copy(flipAnimationStyle = key))
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Geometry
        item {
            Spacer(modifier = Modifier.height(22.dp))
            DesignSectionHeader("GEOMETRY")

            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Corner Radius", fontSize = 14.sp, color = palette.textPrimary)
                    Text("${config.cornerRadiusDp} dp", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
                }
                Slider(
                    value = config.cornerRadiusDp.toFloat(),
                    onValueChange = { updateConfig(config.copy(cornerRadiusDp = it.roundToInt())) },
                    valueRange = 8f..36f,
                    steps = 13,
                    colors = SliderDefaults.colors(thumbColor = IndigoPrimary, activeTrackColor = IndigoPrimary)
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Elevation", fontSize = 14.sp, color = palette.textPrimary)
                    Text("${config.cardElevationDp} dp", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
                }
                Slider(
                    value = config.cardElevationDp.toFloat(),
                    onValueChange = { updateConfig(config.copy(cardElevationDp = it.roundToInt())) },
                    valueRange = 0f..10f,
                    steps = 10,
                    colors = SliderDefaults.colors(thumbColor = IndigoPrimary, activeTrackColor = IndigoPrimary)
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun FlashcardDesignSection(
    modifier: Modifier = Modifier
) {
    FlashcardDesignTab(modifier = modifier)
}

@Composable
private fun DesignSectionHeader(title: String) {
    val palette = LocalAppPalette.current
    Text(
        text = title,
        fontFamily = PoppinsFontFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = palette.textMuted,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun FontSizeSliderItem(
    label: String,
    fontSizeSp: Int,
    range: ClosedFloatingPointRange<Float>,
    palette: AppPalette,
    onValueChange: (Int) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, fontSize = 14.sp, color = palette.textPrimary)
            Text("$fontSizeSp sp", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
        }
        Slider(
            value = fontSizeSp.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            valueRange = range,
            steps = (range.endInclusive - range.start).toInt() - 1,
            colors = SliderDefaults.colors(thumbColor = IndigoPrimary, activeTrackColor = IndigoPrimary)
        )
    }
}

@Composable
private fun DesignToggleButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    if (selected) {
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = IndigoPrimary,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 40.dp)
        ) {
            Text(text = label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 40.dp)
        ) {
            Text(text = label, fontSize = 12.5.sp, color = palette.textSecondary)
        }
    }
}

