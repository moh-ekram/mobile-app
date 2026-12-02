package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import com.example.ui.util.FlashcardDesignConfig
import com.example.ui.util.FlashcardDesignManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.example.data.model.VocabularyWordEntity
import com.example.ui.components.Flashcard
import com.example.ui.theme.*
import com.example.ui.util.HapticHelper
import com.example.ui.util.TtsManager

@Composable
fun FlashcardScreen(
    words: List<VocabularyWordEntity>,
    currentIndex: Int,
    courseName: String = "",
    selectedGroups: Set<String> = emptySet(),
    selectedStatuses: Set<String> = emptySet(),
    sortOrder: String = "default",
    availableGroups: List<String> = emptyList(),
    showOnlyFlagged: Boolean = false,
    totalFlaggedCount: Int = 0,
    showFilterDialog: Boolean = false,
    onDismissFilterDialog: () -> Unit = {},
    isFocusMode: Boolean = false,
    isFlipAnimationEnabled: Boolean = true,
    isHapticEnabled: Boolean = true,
    onToggleFocusMode: (Boolean) -> Unit = {},
    onToggleGroup: (String) -> Unit = {},
    onClearGroups: () -> Unit = {},
    onToggleStatus: (String) -> Unit = {},
    onClearStatuses: () -> Unit = {},
    onToggleShowOnlyFlagged: () -> Unit = {},
    onSetSortOrder: (String) -> Unit = {},
    onReshuffle: () -> Unit = {},
    onResetAllFilters: () -> Unit = {},
    onRate: (String, String) -> Unit, // (wordId, status)
    onReportWord: (String, Boolean, String?) -> Unit = { _, _, _ -> },
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler {
        onBack()
    }

    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val ttsManager = remember { TtsManager(context) }
    val hapticHelper = remember { HapticHelper(context) }

    DisposableEffect(Unit) {
        onDispose {
            ttsManager.shutdown()
        }
    }

    var internalShowFilterDialog by remember { mutableStateOf(false) }
    val isFilterDialogVisible = showFilterDialog || internalShowFilterDialog
    var wordToReport by remember { mutableStateOf<VocabularyWordEntity?>(null) }
    var isAutoAdvanceEnabled by remember { mutableStateOf(false) }

    // Auto-advance to next word every 10 seconds (with safe cancellation on manual swipe / rating / pause)
    LaunchedEffect(isAutoAdvanceEnabled, currentIndex, words.size) {
        if (isAutoAdvanceEnabled && words.size > 1) {
            delay(10_000L) // 10 seconds
            if (isActive) {
                onNext()
            }
        }
    }

    val hasActiveFilters = selectedGroups.isNotEmpty() || selectedStatuses.isNotEmpty() || sortOrder != "default" || showOnlyFlagged

    if (isFilterDialogVisible) {
        FlashcardFilterDialog(
            selectedGroups = selectedGroups,
            selectedStatuses = selectedStatuses,
            sortOrder = sortOrder,
            availableGroups = availableGroups,
            showOnlyFlagged = showOnlyFlagged,
            totalFlaggedCount = totalFlaggedCount,
            isAutoAdvanceEnabled = isAutoAdvanceEnabled,
            onToggleAutoAdvance = { isAutoAdvanceEnabled = !isAutoAdvanceEnabled },
            onToggleGroup = onToggleGroup,
            onClearGroups = onClearGroups,
            onToggleStatus = onToggleStatus,
            onClearStatuses = onClearStatuses,
            onToggleShowOnlyFlagged = onToggleShowOnlyFlagged,
            onSetSortOrder = onSetSortOrder,
            onReshuffle = onReshuffle,
            onResetAllFilters = onResetAllFilters,
            onDismiss = {
                internalShowFilterDialog = false
                onDismissFilterDialog()
            }
        )
    }

    wordToReport?.let { targetWord ->
        ReportWordDialog(
            word = targetWord,
            onDismiss = { wordToReport = null },
            onReport = { isReported, reason ->
                onReportWord(targetWord.id, isReported, reason)
                wordToReport = null
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = if (isFocusMode) 8.dp else 16.dp, vertical = if (isFocusMode) 4.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Section: Filter Bar or Minimal Focus Mode Header
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isFocusMode) {
                // Focus Mode Active: All filter options are completely turned off/hidden!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { onToggleFocusMode(false) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = palette.surface,
                            contentColor = palette.textPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.FullscreenExit,
                            contentDescription = "Exit Focus Mode",
                            modifier = Modifier.size(16.dp),
                            tint = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Exit Focus",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary
                        )
                    }
                }
            }

            // Card Counter
            if (words.isNotEmpty()) {
                val safeIndex = currentIndex.coerceIn(0, words.size - 1)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Card ${safeIndex + 1} of ${words.size}",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateMuted
                    )

                    // Small indicator badge ONLY if Auto 10s is turned ON in filter dialog
                    if (isAutoAdvanceEnabled) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = IndigoPrimary.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, IndigoPrimary.copy(alpha = 0.3f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = "Auto Advance Active",
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Auto 10s",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = IndigoPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Center: Flashcard with Smooth Animated Transitions & Horizontal Swipe Gestures
        if (words.isNotEmpty()) {
            val safeIndex = currentIndex.coerceIn(0, words.size - 1)
            val currentWord = words[safeIndex]
            var dragAccumulator by remember { mutableFloatStateOf(0f) }
            val designConfig = remember { FlashcardDesignManager.loadConfig(context) }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(currentWord.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (dragAccumulator < -60f) {
                                    if (isHapticEnabled) hapticHelper.cardSwipe()
                                    onNext()
                                } else if (dragAccumulator > 60f) {
                                    if (isHapticEnabled) hapticHelper.cardSwipe()
                                    onPrevious()
                                }
                                dragAccumulator = 0f
                            },
                            onHorizontalDrag = { _, dragAmount ->
                                dragAccumulator += dragAmount
                            }
                        )
                    }
            ) {
                AnimatedContent(
                    targetState = currentWord,
                    transitionSpec = {
                        when (designConfig.swipeAnimationStyle) {
                            "stack_rotate" -> {
                                (slideInHorizontally(initialOffsetX = { (it * 0.35f).toInt() }) + scaleIn(initialScale = 0.88f) + fadeIn())
                                    .togetherWith(slideOutHorizontally(targetOffsetX = { (-it * 0.35f).toInt() }) + scaleOut(targetScale = 0.88f) + fadeOut())
                            }
                            "zoom_fade" -> {
                                (scaleIn(initialScale = 0.80f, animationSpec = tween(280)) + fadeIn(animationSpec = tween(280)))
                                    .togetherWith(scaleOut(targetScale = 1.15f, animationSpec = tween(220)) + fadeOut(animationSpec = tween(220)))
                            }
                            "flip" -> {
                                (slideInHorizontally(initialOffsetX = { it / 2 }) + fadeIn())
                                    .togetherWith(slideOutHorizontally(targetOffsetX = { -it / 2 }) + fadeOut())
                            }
                            else -> { // "slide"
                                (slideInHorizontally(
                                    initialOffsetX = { fullWidth -> (fullWidth * 0.4f).toInt() },
                                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                                ) + fadeIn(animationSpec = tween(280))).togetherWith(
                                    slideOutHorizontally(
                                        targetOffsetX = { fullWidth -> (-fullWidth * 0.4f).toInt() },
                                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                                    ) + fadeOut(animationSpec = tween(220))
                                )
                            }
                        }
                    },
                    label = "flashcard_slide_transition",
                    modifier = Modifier.fillMaxSize()
                ) { targetWord ->
                    val resolvedWord = words.firstOrNull { it.id == targetWord.id } ?: targetWord
                    Flashcard(
                        word = resolvedWord,
                        status = resolvedWord.status,
                        courseName = courseName,
                        isFlipAnimationEnabled = isFlipAnimationEnabled,
                        isFocusMode = isFocusMode,
                        isHapticEnabled = isHapticEnabled,
                        isAutoAdvanceEnabled = isAutoAdvanceEnabled,
                        isCurrentCard = targetWord.id == currentWord.id,
                        designConfig = designConfig,
                        onRate = { newStatus ->
                            if (isHapticEnabled) hapticHelper.ratingSelected()
                            onRate(resolvedWord.id, newStatus)
                        },
                        onNext = {
                            if (isHapticEnabled) hapticHelper.cardSwipe()
                            onNext()
                        },
                        onSpeak = { text -> ttsManager.speak(text) },
                        onSpeakSequence = { texts -> ttsManager.speakSequence(texts) },
                        onStopSpeak = { ttsManager.stop() },
                        onReportClick = { wordToReport = resolvedWord },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (showOnlyFlagged) "No Flagged Words" else "No Words in this Filter",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (showOnlyFlagged)
                                "You don't have any flagged words in this selection. Flag words with the flag icon during study to review them here."
                            else
                                "Clear filters to view cards",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            color = palette.textMuted,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = {
                                if (showOnlyFlagged) onToggleShowOnlyFlagged() else onResetAllFilters()
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                        ) {
                            Text(
                                if (showOnlyFlagged) "View All Cards" else "Reset All Filters",
                                fontFamily = PoppinsFontFamily,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Bottom Navigation Bar (Hidden in Focus Mode for maximum card height and bottom tag buttons)
        if (!isFocusMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = {
                        if (isHapticEnabled) hapticHelper.cardSwipe()
                        onPrevious()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("prev_card_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = palette.surface,
                        contentColor = palette.textPrimary
                    )
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous Card")
                }

                FilledTonalIconButton(
                    onClick = {
                        if (isHapticEnabled) hapticHelper.cardSwipe()
                        onNext()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("next_card_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = palette.surface,
                        contentColor = palette.textPrimary
                    )
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next Card")
                }
            }
        }
    }
}

@Composable
private fun FlashcardFilterDialog(
    selectedGroups: Set<String>,
    selectedStatuses: Set<String>,
    sortOrder: String,
    availableGroups: List<String>,
    showOnlyFlagged: Boolean = false,
    totalFlaggedCount: Int = 0,
    isAutoAdvanceEnabled: Boolean = false,
    onToggleAutoAdvance: () -> Unit = {},
    onToggleGroup: (String) -> Unit,
    onClearGroups: () -> Unit,
    onToggleStatus: (String) -> Unit,
    onClearStatuses: () -> Unit,
    onToggleShowOnlyFlagged: () -> Unit = {},
    onSetSortOrder: (String) -> Unit,
    onReshuffle: () -> Unit,
    onResetAllFilters: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = IndigoPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Filter Categories",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Status Category
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Status",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (selectedStatuses.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndigoPrimary,
                                modifier = Modifier.clickable { onClearStatuses() }
                            )
                        }
                    }

                    // Word Status Filter with Icons Only (No text, No flagged option)
                    val statusFilterIcons = listOf(
                        Triple("all", Icons.Default.DoneAll, IndigoPrimary),
                        Triple("know", Icons.Default.CheckCircle, EmeraldSuccess),
                        Triple("almost_learned", Icons.AutoMirrored.Filled.TrendingUp, TealAlmost),
                        Triple("confusion", Icons.Default.Psychology, AmberWarning),
                        Triple("dont_know", Icons.Default.Cancel, RoseError),
                        Triple("unrated", Icons.Default.HelpOutline, palette.textPrimary)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        statusFilterIcons.forEach { (stKey, icon, brandColor) ->
                            val isSelected = if (stKey == "all") selectedStatuses.isEmpty() else selectedStatuses.contains(stKey)
                            Surface(
                                onClick = {
                                    if (stKey == "all") {
                                        onClearStatuses()
                                    } else {
                                        onToggleStatus(stKey)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) brandColor else palette.surface,
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) brandColor else palette.cardBorder
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = stKey,
                                        modifier = Modifier.size(19.dp),
                                        tint = if (isSelected) Color.White else brandColor
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.cardBorder)

                // 2. Groups Category
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Groups",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (selectedGroups.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndigoPrimary,
                                modifier = Modifier.clickable { onClearGroups() }
                            )
                        }
                    }

                    // All Groups Box
                    val isAllGroups = selectedGroups.isEmpty()
                    Surface(
                        onClick = { onClearGroups() },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isAllGroups) (if (palette.isDark) Color(0xFF312E81) else IndigoLight) else palette.surface,
                        border = BorderStroke(if (isAllGroups) 1.5.dp else 1.dp, if (isAllGroups) IndigoPrimary else palette.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "All Groups",
                                fontSize = 12.sp,
                                fontWeight = if (isAllGroups) FontWeight.Bold else FontWeight.Medium,
                                color = if (isAllGroups) IndigoPrimary else palette.textPrimary
                            )
                        }
                    }

                    // Group Grid Boxes (4 per row)
                    if (availableGroups.isNotEmpty()) {
                        availableGroups.chunked(4).forEach { rowGrps ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowGrps.forEach { grp ->
                                    val isChecked = selectedGroups.contains(grp)
                                    Surface(
                                        onClick = { onToggleGroup(grp) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isChecked) IndigoPrimary else palette.surface,
                                        border = BorderStroke(
                                            if (isChecked) 1.5.dp else 1.dp,
                                            if (isChecked) IndigoPrimary else palette.cardBorder
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            val grpLabel = if (grp.all { it.isDigit() }) "G$grp" else grp
                                            Text(
                                                text = grpLabel,
                                                fontSize = if (grpLabel.length > 6) 10.sp else 12.sp,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isChecked) Color.White else palette.textPrimary
                                            )
                                            if (isChecked) {
                                                Spacer(modifier = Modifier.width(2.dp))
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                repeat(4 - rowGrps.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.cardBorder)

                // 3. Card Sort Order - 2x2 Grid Boxes
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Sequence & Sorting",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )

                    val sortOptions = listOf(
                        Triple("default", "Default Order", Icons.Default.FormatListNumbered),
                        Triple("a_z", "A - Z", Icons.Default.ArrowUpward),
                        Triple("z_a", "Z - A", Icons.Default.ArrowDownward),
                        Triple("random", "Random Shuffle", Icons.Default.Shuffle)
                    )

                    sortOptions.chunked(2).forEach { rowSorts ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowSorts.forEach { (orderKey, label, icon) ->
                                val isSelected = sortOrder == orderKey
                                Surface(
                                    onClick = {
                                        onSetSortOrder(orderKey)
                                        if (orderKey == "random") {
                                            onReshuffle()
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) (if (palette.isDark) Color(0xFF312E81) else IndigoLight) else palette.surface,
                                    border = BorderStroke(
                                        if (isSelected) 1.5.dp else 1.dp,
                                        if (isSelected) IndigoPrimary else palette.cardBorder
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (isSelected) IndigoPrimary else palette.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) IndigoPrimary else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (sortOrder == "random") {
                        OutlinedButton(
                            onClick = { onReshuffle() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reshuffle Cards Now", fontSize = 12.sp)
                        }
                    }
                }

                HorizontalDivider(color = palette.cardBorder)

                // 4. Auto Rotate / Advance (Every 10s) - Default OFF
                Surface(
                    onClick = { onToggleAutoAdvance() },
                    shape = RoundedCornerShape(14.dp),
                    color = if (isAutoAdvanceEnabled) (if (palette.isDark) Color(0xFF312E81).copy(alpha = 0.5f) else IndigoLight) else palette.surface,
                    border = BorderStroke(
                        if (isAutoAdvanceEnabled) 1.5.dp else 1.dp,
                        if (isAutoAdvanceEnabled) IndigoPrimary else palette.cardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (isAutoAdvanceEnabled) IndigoPrimary else palette.cardBorder.copy(alpha = 0.4f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = null,
                                    tint = if (isAutoAdvanceEnabled) Color.White else palette.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Auto Advance (10s)",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = if (isAutoAdvanceEnabled) "Advances every 10s (Active)" else "Off by default • Tap to enable",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    color = if (isAutoAdvanceEnabled) IndigoPrimary else palette.textMuted
                                )
                            }
                        }
                        Switch(
                            checked = isAutoAdvanceEnabled,
                            onCheckedChange = { onToggleAutoAdvance() },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = IndigoPrimary,
                                uncheckedThumbColor = palette.textMuted,
                                uncheckedTrackColor = palette.cardBorder
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
            ) {
                Text("Apply & Close", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = { onResetAllFilters() }) {
                Text("Reset All", color = RoseError, fontWeight = FontWeight.Medium)
            }
        },
        containerColor = palette.surface,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun ReportWordDialog(
    word: VocabularyWordEntity,
    onDismiss: () -> Unit,
    onReport: (isReported: Boolean, reason: String?) -> Unit
) {
    val palette = LocalAppPalette.current
    var selectedReason by remember { mutableStateOf(word.reportReason ?: "Typo / Spelling issue") }
    var customReason by remember { mutableStateOf("") }
    val quickReasons = listOf(
        "Typo / Spelling issue",
        "Incorrect meaning / translation",
        "Inappropriate example",
        "Mnemonic error",
        "Other"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Flag,
                    contentDescription = null,
                    tint = RoseError,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = if (word.isReported) "Reported Word" else "Report Word",
                    fontFamily = PoppinsFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Word: \"${word.word}\"",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = IndigoPrimary
                )

                if (word.isReported) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (palette.isDark) Color(0xFF381219) else RoseLight
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "This word is currently flagged as reported.\nReason: ${word.reportReason ?: "No reason given"}",
                            fontSize = 12.sp,
                            color = RoseError,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Text(
                    text = "Select a reason for reporting:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textMuted
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickReasons.forEach { reason ->
                        val isSelected = selectedReason == reason
                        Surface(
                            onClick = { selectedReason = reason },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) (if (palette.isDark) Color(0xFF312E81) else IndigoLight) else palette.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) IndigoPrimary else palette.cardBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = reason,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) IndigoPrimary else palette.textPrimary
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = IndigoPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedReason == "Other") {
                    OutlinedTextField(
                        value = customReason,
                        onValueChange = { customReason = it },
                        label = { Text("Specify Reason") },
                        placeholder = { Text("Describe the issue...") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = false,
                        maxLines = 3
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalReason = if (selectedReason == "Other") customReason.ifBlank { "Other" } else selectedReason
                    onReport(true, finalReason)
                },
                colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Submit Report", color = Color.White)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (word.isReported) {
                    OutlinedButton(
                        onClick = { onReport(false, null) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Clear Report")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
        containerColor = palette.surface
    )
}
