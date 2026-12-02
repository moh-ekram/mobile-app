package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.engine.ConfusionSetCacheManager
import com.example.data.engine.ConfusionSimilarityEngine
import com.example.data.engine.ConfusionSimilarityEngine.ComparisonField
import com.example.data.engine.ConfusionSimilarityEngine.ConfusionConfig
import com.example.data.engine.ConfusionSimilarityEngine.ConfusionGroup
import com.example.data.engine.ConfusionSimilarityEngine.MatchingMode
import com.example.data.engine.ConfusionSimilarityEngine.SimilarityAlgorithm
import com.example.data.engine.ConfusionSimilarityEngine.SortOption
import com.example.data.model.CourseEntity
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.*
import com.example.ui.util.ConfusionExportHelper
import com.example.ui.util.HapticHelper
import com.example.ui.util.TtsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

// iOS Accent Color
private val IOSBlue = Color(0xFF007AFF)
private val IOSBg = Color(0xFFF2F2F7)
private val IOSCardBg = Color(0xFFFFFFFF)
private val IOSTextPrimary = Color(0xFF1C1C1E)
private val IOSTextSecondary = Color(0xFF48484A)
private val IOSTextMuted = Color(0xFF8E8E93)
private val IOSDivider = Color(0xFFE5E5EA)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfusionSetScreen(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>,
    initialCourseId: String = "all",
    getPlaceValue: (VocabularyWordEntity, Int) -> String,
    getPlaceLabel: (Int, String) -> String = { num, _ -> when (num) { 1 -> "Word"; 2 -> "Meaning"; else -> "Synonym" } },
    onRateWord: (wordId: String, status: String) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tts = remember(context) { TtsManager(context) }
    val hapticHelper = remember(context) { HapticHelper(context) }
    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }

    val initialSavedCourseId = remember {
        ConfusionSetCacheManager.getLastCourseId(context)
    }
    val initialSavedConfig = remember {
        ConfusionSetCacheManager.loadConfig(context)
    }

    val eligibleCourses = remember(courses, words) {
        val courseIdsWithWords = words.map { it.courseId }.toSet()
        courses.filter { it.id in courseIdsWithWords }.ifEmpty { courses }
    }

    var selectedCourseId by remember(eligibleCourses, initialCourseId) {
        val candidate = when {
            initialCourseId.isNotBlank() && initialCourseId != "all" && eligibleCourses.any { it.id == initialCourseId } -> initialCourseId
            initialSavedCourseId != null && eligibleCourses.any { it.id == initialSavedCourseId } -> initialSavedCourseId
            else -> eligibleCourses.firstOrNull()?.id ?: "course_default"
        }
        mutableStateOf(candidate)
    }

    var showCourseMenu by remember { mutableStateOf(false) }
    var showAdvancedSettings by remember { mutableStateOf(false) }
    var showGlobalQuiz by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchExpanded by remember { mutableStateOf(false) }

    var config by remember { mutableStateOf(initialSavedConfig) }

    val courseWords = remember(words, selectedCourseId) {
        words.filter { it.courseId == selectedCourseId }
    }

    val initialCache = remember(selectedCourseId) {
        ConfusionSetCacheManager.loadConfusionGroups(
            context = context,
            courseId = selectedCourseId,
            currentWords = words.filter { it.courseId == selectedCourseId },
            config = config
        )
    }

    var isComputing by remember { mutableStateOf(false) }
    var confusionGroups by remember(selectedCourseId) {
        val initial = initialCache?.groups ?: emptyList()
        mutableStateOf<List<ConfusionGroup>>(if (config.sortBy == SortOption.RANDOM) initial.shuffled() else initial)
    }
    var isCachedMatch by remember(selectedCourseId) {
        mutableStateOf(initialCache?.isExactMatch == true)
    }
    var cacheTimestamp by remember(selectedCourseId) {
        mutableStateOf(initialCache?.timestamp ?: 0L)
    }
    var rematchTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(courseWords, config, rematchTrigger) {
        if (courseWords.isEmpty()) {
            confusionGroups = emptyList()
            isComputing = false
            isCachedMatch = false
            return@LaunchedEffect
        }

        val cached = ConfusionSetCacheManager.loadConfusionGroups(
            context = context,
            courseId = selectedCourseId,
            currentWords = courseWords,
            config = config
        )

        if (rematchTrigger == 0 && cached != null && cached.isExactMatch) {
            confusionGroups = if (config.sortBy == SortOption.RANDOM) cached.groups.shuffled() else cached.groups
            isCachedMatch = true
            cacheTimestamp = cached.timestamp
            isComputing = false
            return@LaunchedEffect
        }

        isComputing = true
        withContext(Dispatchers.Default) {
            val groups = ConfusionSimilarityEngine.findConfusionGroups(
                words = courseWords,
                config = config,
                getPlaceValue = getPlaceValue
            )
            ConfusionSetCacheManager.saveConfusionGroups(
                context = context,
                courseId = selectedCourseId,
                words = courseWords,
                config = config,
                groups = groups
            )
            withContext(Dispatchers.Main) {
                confusionGroups = if (config.sortBy == SortOption.RANDOM) groups.shuffled() else groups
                isCachedMatch = true
                cacheTimestamp = System.currentTimeMillis()
                isComputing = false
            }
        }
    }

    val filteredGroups = remember(confusionGroups, searchQuery) {
        val query = searchQuery.trim().lowercase(Locale.ROOT)
        if (query.isBlank()) confusionGroups
        else confusionGroups.filter { group ->
            group.words.any { item ->
                item.place1.lowercase(Locale.ROOT).contains(query) ||
                item.place2.lowercase(Locale.ROOT).contains(query) ||
                (item.place3?.lowercase(Locale.ROOT)?.contains(query) == true)
            }
        }
    }

    val uniqueWordsCount = remember(filteredGroups) {
        filteredGroups.flatMap { it.words.map { w -> w.wordEntity.id } }.distinct().size
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(IOSBg)
    ) {
        // 1. iOS Header (Translucent, single centered title, back chevron, no 75% badge)
        Surface(
            color = Color.White.copy(alpha = 0.9f),
            shadowElevation = 0.5.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    // Back button on left
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("confusion_set_back_button")
                        ) {
                            Text(
                                text = "‹",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Light,
                                color = IOSBlue
                            )
                        }

                        // Settings button on right
                        IconButton(
                            onClick = { showAdvancedSettings = true },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("confusion_set_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Advanced Settings",
                                tint = IOSBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Centered Title
                    Text(
                        text = "Confusion Set",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IOSTextPrimary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 2. Top Controls (No white container box, slim rounded folder dropdown, plain icon buttons)
                val selectedCourse = courses.find { it.id == selectedCourseId }

                if (isSearchExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = "Search in ${selectedCourse?.title ?: "course"}...",
                                    fontSize = 12.sp,
                                    color = IOSTextMuted
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = IOSBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        searchQuery = ""
                                        isSearchExpanded = false
                                    },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Collapse search",
                                        tint = IOSTextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color(0xFFE5E5EA).copy(alpha = 0.5f),
                                focusedBorderColor = IOSBlue,
                                unfocusedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Slim rounded folder dropdown button
                        Surface(
                            onClick = { showCourseMenu = true },
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFE5E5EA).copy(alpha = 0.5f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = IOSBlue,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = selectedCourse?.title ?: "Select Course",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = IOSTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "(${courseWords.size})",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.sp,
                                        color = IOSTextMuted
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "Select Course",
                                    tint = IOSTextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Plain search icon button (no big circular background)
                        IconButton(
                            onClick = { isSearchExpanded = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search words",
                                tint = if (searchQuery.isNotBlank()) IOSBlue else IOSTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                DropdownMenu(
                    expanded = showCourseMenu,
                    onDismissRequest = { showCourseMenu = false }
                ) {
                    eligibleCourses.forEach { course ->
                        val count = words.count { it.courseId == course.id }
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = course.title,
                                        fontWeight = if (course.id == selectedCourseId) FontWeight.Bold else FontWeight.Normal,
                                        color = if (course.id == selectedCourseId) IOSBlue else IOSTextPrimary
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "$count words",
                                        fontSize = 11.sp,
                                        color = IOSTextMuted
                                    )
                                }
                            },
                            onClick = {
                                selectedCourseId = course.id
                                ConfusionSetCacheManager.saveLastCourseId(context, course.id)
                                showCourseMenu = false
                            }
                        )
                    }
                }
            }
        }

        // 3. Info Row ("60 groups · 141 words" in small light-gray text, plain shuffle/refresh, clean accent pill quiz button)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${filteredGroups.size} groups · $uniqueWordsCount words",
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = IOSTextMuted
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Shuffle plain icon button
                IconButton(
                    onClick = {
                        hapticHelper.subtleTick()
                        confusionGroups = confusionGroups.shuffled()
                    },
                    modifier = Modifier
                        .size(28.dp)
                        .testTag("confusion_shuffle_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = "Shuffle groups",
                        tint = IOSTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }

                // Refresh plain icon button
                IconButton(
                    onClick = {
                        hapticHelper.subtleTick()
                        rematchTrigger++
                    },
                    modifier = Modifier
                        .size(28.dp)
                        .testTag("confusion_rematch_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Re-match words",
                        tint = if (isComputing) IOSBlue else IOSTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }

                // Quiz clean filled pill button in accent color with white text, no border
                if (filteredGroups.isNotEmpty()) {
                    Surface(
                        onClick = { showGlobalQuiz = true },
                        shape = RoundedCornerShape(16.dp),
                        color = IOSBlue,
                        modifier = Modifier.testTag("global_confusion_quiz_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Quiz,
                                contentDescription = "Quiz All Sets",
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Quiz (${filteredGroups.size})",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // 4. Main Content: List of Confusion Groups
        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            when {
                isComputing -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = IOSBlue,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Analyzing vocabulary similarity...",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.5.sp,
                            color = IOSTextMuted
                        )
                    }
                }
                courseWords.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = IOSTextMuted,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No words found in this course",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IOSTextPrimary
                        )
                        Text(
                            text = "Select another course or add vocabulary words.",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = IOSTextMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                filteredGroups.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SearchOff,
                            contentDescription = null,
                            tint = IOSTextMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (searchQuery.isNotBlank()) "No matching confusion groups found" else "No confusion pairs found",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IOSTextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "Try searching for a different word or clearing the query."
                            } else {
                                "No words meet the current ${config.threshold.toInt()}% threshold. Try lowering the threshold."
                            },
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = IOSTextMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredGroups, key = { it.id }) { group ->
                            ConfusionGroupCard(
                                group = group,
                                config = config,
                                onSpeak = { text -> tts.speak(text) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAdvancedSettings) {
        val selectedCourse = courses.find { it.id == selectedCourseId }
        AdvancedSettingsDialog(
            config = config,
            selectedCourseId = selectedCourseId,
            courseTitle = selectedCourse?.title ?: "Vocabulary",
            groups = filteredGroups,
            getPlaceLabel = { num, cId -> getPlaceLabel(num, cId ?: "") },
            onConfigChange = { newConfig ->
                config = newConfig
                ConfusionSetCacheManager.saveConfig(context, newConfig)
            },
            onDismiss = { showAdvancedSettings = false }
        )
    }

    if (showGlobalQuiz && filteredGroups.isNotEmpty()) {
        GlobalConfusionQuizDialog(
            groups = filteredGroups,
            onDismiss = { showGlobalQuiz = false },
            onRateWord = onRateWord,
            onSpeak = { tts.speak(it) }
        )
    }
}

/**
 * iOS Group Card:
 * - One white rounded card (radius 16px) with soft shadow or none.
 * - No inner boxes or borders.
 * - Separate words with thin light divider line only.
 * - Remove "2 Words" text.
 * - Match percentage as small pill with just "75%".
 */
@Composable
private fun ConfusionGroupCard(
    group: ConfusionGroup,
    config: ConfusionConfig,
    onSpeak: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = IOSCardBg,
        shadowElevation = 0.5.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Match percentage pill (just "75%") in accent color / pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                Surface(
                    color = IOSBlue.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "%.0f%%".format(Locale.US, group.maxSimilarity),
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = IOSBlue,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Word Items inside the confusion group separated by thin divider line only
            group.words.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        color = IOSDivider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                ConfusionWordRow(
                    item = item,
                    config = config,
                    onSpeak = { onSpeak(item.place1) }
                )
            }
        }
    }
}

/**
 * Individual Word Row:
 * - English word: near-black, semibold.
 * - Bengali meaning: medium gray.
 * - Synonyms: lighter gray.
 * - Speaker icon: small and gray.
 * - Removed green/purple/rose status colors.
 */
@Composable
private fun ConfusionWordRow(
    item: ConfusionSimilarityEngine.ConfusionWordItem,
    config: ConfusionConfig,
    onSpeak: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = item.place1,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IOSTextPrimary
                )

                IconButton(
                    onClick = onSpeak,
                    modifier = Modifier.size(20.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = "Speak word",
                        tint = IOSTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }

                if (config.mode == MatchingMode.PRONUNCIATION && !item.phoneticPrimary.isNullOrBlank()) {
                    Text(
                        text = "[${item.phoneticPrimary}]",
                        fontSize = 10.sp,
                        fontFamily = PoppinsFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = IOSTextMuted
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        // Bengali meaning (medium gray)
        Text(
            text = item.place2,
            fontSize = 12.sp,
            color = IOSTextSecondary,
            lineHeight = 16.sp
        )

        // Synonyms / Place 3 (lighter gray)
        if (!item.place3.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = item.place3,
                fontSize = 11.sp,
                color = IOSTextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AdvancedSettingsDialog(
    config: ConfusionConfig,
    selectedCourseId: String?,
    courseTitle: String,
    groups: List<ConfusionGroup>,
    getPlaceLabel: (Int, String?) -> String,
    onConfigChange: (ConfusionConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tempConfig by remember(config) { mutableStateOf(config) }

    var isExporting by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<ConfusionExportHelper.ExportResult?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Advanced Settings",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = IOSTextPrimary
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = IOSTextMuted
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Comparison Field",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IOSTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ComparisonField.entries.forEach { field ->
                        val isSelected = tempConfig.field == field
                        val dynamicLabel = getPlaceLabel(field.placeNumber, selectedCourseId)

                        Surface(
                            onClick = {
                                tempConfig = tempConfig.copy(
                                    field = field,
                                    mode = if (field != ComparisonField.PLACE1 && tempConfig.mode == MatchingMode.SPELLING) {
                                        MatchingMode.MEANING
                                    } else if (field == ComparisonField.PLACE1 && tempConfig.mode == MatchingMode.MEANING) {
                                        MatchingMode.SPELLING
                                    } else tempConfig.mode
                                )
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) IOSBlue.copy(alpha = 0.1f) else Color(0xFFF2F2F7),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dynamicLabel,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) IOSBlue else IOSTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Matching Mode",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IOSTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                val modeList = listOf(
                    Triple(MatchingMode.SPELLING, "Spelling", Icons.Default.Spellcheck),
                    Triple(MatchingMode.PRONUNCIATION, "Phonetic", Icons.Default.VolumeUp),
                    Triple(MatchingMode.COMBINED, "Combined", Icons.Default.Tune),
                    Triple(MatchingMode.MEANING, "Meaning", Icons.Default.Translate)
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        modeList.take(2).forEach { (mode, label, icon) ->
                            val isSel = tempConfig.mode == mode
                            Surface(
                                onClick = { tempConfig = tempConfig.copy(mode = mode) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) IOSBlue.copy(alpha = 0.1f) else Color(0xFFF2F2F7),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (isSel) IOSBlue else IOSTextMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) IOSBlue else IOSTextPrimary
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        modeList.drop(2).forEach { (mode, label, icon) ->
                            val isSel = tempConfig.mode == mode
                            Surface(
                                onClick = { tempConfig = tempConfig.copy(mode = mode) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSel) IOSBlue.copy(alpha = 0.1f) else Color(0xFFF2F2F7),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (isSel) IOSBlue else IOSTextMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) IOSBlue else IOSTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Threshold",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IOSTextPrimary
                    )
                    Text(
                        text = "${tempConfig.threshold.toInt()}%",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = IOSBlue
                    )
                }
                Slider(
                    value = tempConfig.threshold.toFloat(),
                    onValueChange = { tempConfig = tempConfig.copy(threshold = it.toDouble()) },
                    valueRange = 50f..95f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = IOSBlue,
                        activeTrackColor = IOSBlue
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Algorithm",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IOSTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                Surface(
                    color = Color(0xFFF2F2F7),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(2.dp)
                    ) {
                        SimilarityAlgorithm.entries.forEach { alg ->
                            val isSel = tempConfig.algorithm == alg
                            val shortName = if (alg == SimilarityAlgorithm.LEVENSHTEIN) "Levenshtein" else "Jaro-Winkler"
                            Surface(
                                onClick = { tempConfig = tempConfig.copy(algorithm = alg) },
                                shape = RoundedCornerShape(6.dp),
                                color = if (isSel) Color.White else Color.Transparent,
                                shadowElevation = if (isSel) 1.dp else 0.dp,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = shortName,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) IOSBlue else IOSTextMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Sort Groups By",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IOSTextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                val sortOptions = listOf(
                    Triple(SortOption.RANDOM, "Random", Icons.Default.Shuffle),
                    Triple(SortOption.SIMILARITY_DESC, "Score", Icons.Default.TrendingUp),
                    Triple(SortOption.SIZE_DESC, "Size", Icons.Default.Groups),
                    Triple(SortOption.ALPHABETICAL, "A–Z", Icons.Default.SortByAlpha)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sortOptions.forEach { (sort, label, icon) ->
                        val isSel = tempConfig.sortBy == sort
                        Surface(
                            onClick = { tempConfig = tempConfig.copy(sortBy = sort) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSel) IOSBlue.copy(alpha = 0.1f) else Color(0xFFF2F2F7),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (isSel) IOSBlue else IOSTextMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSel) IOSBlue else IOSTextPrimary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { tempConfig = ConfusionConfig() },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Reset", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            onConfigChange(tempConfig)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IOSBlue),
                        modifier = Modifier.weight(1.5f)
                    ) {
                        Text("Apply Settings", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private data class GlobalQuizQuestionItem(
    val targetWord: ConfusionSimilarityEngine.ConfusionWordItem,
    val options: List<ConfusionSimilarityEngine.ConfusionWordItem>,
    val groupIndex: Int
)

@Composable
private fun GlobalConfusionQuizDialog(
    groups: List<ConfusionGroup>,
    onDismiss: () -> Unit,
    onRateWord: (String, String) -> Unit,
    onSpeak: (String) -> Unit
) {
    val questions = remember(groups) {
        val qList = mutableListOf<GlobalQuizQuestionItem>()
        groups.forEachIndexed { gIdx, grp ->
            grp.words.forEach { word ->
                qList.add(
                    GlobalQuizQuestionItem(
                        targetWord = word,
                        options = grp.words.shuffled(),
                        groupIndex = gIdx + 1
                    )
                )
            }
        }
        qList.shuffled().take(20)
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    var selectedOption by remember { mutableStateOf<String?>(null) }
    var isAnswered by remember { mutableStateOf(false) }
    var correctCount by remember { mutableIntStateOf(0) }

    val currentQ = questions.getOrNull(currentIndex)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Confusion Set Quiz",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = IOSTextPrimary
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = IOSTextMuted
                        )
                    }
                }

                if (currentQ == null || currentIndex >= questions.size) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Quiz Completed!",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = IOSBlue
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "$correctCount of ${questions.size} Correct",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IOSTextPrimary
                        )
                        val accuracy = if (questions.isNotEmpty()) (correctCount * 100 / questions.size) else 0
                        Text(
                            text = "Accuracy: $accuracy%",
                            fontSize = 12.5.sp,
                            color = IOSTextMuted
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IOSBlue)
                        ) {
                            Text("Done")
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Question ${currentIndex + 1} of ${questions.size}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IOSBlue
                        )
                        Text(
                            text = "Set #${currentQ.groupIndex}",
                            fontSize = 11.sp,
                            color = IOSTextMuted
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        color = Color(0xFFF2F2F7),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Which word matches this meaning?",
                                fontSize = 11.sp,
                                color = IOSTextMuted
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = currentQ.targetWord.place2,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = IOSTextPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        currentQ.options.forEach { opt ->
                            val isCorrect = opt.wordEntity.id == currentQ.targetWord.wordEntity.id
                            val isChosen = selectedOption == opt.place1

                            val containerBg = when {
                                !isAnswered -> Color.White
                                isCorrect -> IOSBlue.copy(alpha = 0.15f)
                                isChosen -> Color(0xFFFF3B30).copy(alpha = 0.15f)
                                else -> Color.White
                            }
                            val borderCol = when {
                                !isAnswered -> IOSDivider
                                isCorrect -> IOSBlue
                                isChosen -> Color(0xFFFF3B30)
                                else -> IOSDivider
                            }

                            Surface(
                                onClick = {
                                    if (!isAnswered) {
                                        selectedOption = opt.place1
                                        isAnswered = true
                                        if (isCorrect) {
                                            correctCount++
                                            onRateWord(currentQ.targetWord.wordEntity.id, "know")
                                        } else {
                                            onRateWord(currentQ.targetWord.wordEntity.id, "confusion")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = containerBg,
                                border = BorderStroke(1.dp, borderCol),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = opt.place1,
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = IOSTextPrimary
                                        )
                                        IconButton(
                                            onClick = { onSpeak(opt.place1) },
                                            modifier = Modifier.size(22.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.VolumeUp,
                                                contentDescription = "Speak",
                                                tint = IOSBlue,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }

                                    if (isAnswered) {
                                        if (isCorrect) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Correct",
                                                tint = IOSBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        } else if (isChosen) {
                                            Icon(
                                                imageVector = Icons.Default.Cancel,
                                                contentDescription = "Wrong",
                                                tint = Color(0xFFFF3B30),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isAnswered) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = {
                                selectedOption = null
                                isAnswered = false
                                currentIndex++
                            },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IOSBlue),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (currentIndex + 1 < questions.size) "Next Word" else "See Results")
                        }
                    }
                }
            }
        }
    }
}
