package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PieChartOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BookPassageMatch
import com.example.data.model.DEFAULT_EXAM_FLAG_TAGS
import com.example.data.model.ExamAggregatedReviewRow
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import com.example.data.model.ExamQuestionFlag
import com.example.data.model.ExamQuestionParticipantStats
import com.example.data.model.ExamQuestionReviewFilter
import com.example.ui.components.ExplanationRichContent
import com.example.ui.components.ExplanationSourceToggleButton
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.LocalCourseTheme
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.RoseError
import com.example.ui.theme.examFontForText
import com.example.ui.theme.selectFontForText
import java.util.Locale

/**
 * Compact equal-width filter tag row: All, Correct, Wrong, Skipped, Flagged.
 * Sized so all 5 tags fit equally spaced across a single screen width.
 */
@Composable
fun ExamQuestionFilterChipRow(
    selectedFilter: ExamQuestionReviewFilter?,
    onSelectFilter: (ExamQuestionReviewFilter) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "exam_filter_chip"
) {
    val theme = LocalCourseTheme.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExamQuestionReviewFilter.entries.forEach { filter ->
            val chipLabel = when (filter) {
                ExamQuestionReviewFilter.ALL -> "All"
                ExamQuestionReviewFilter.CORRECT -> "Correct"
                ExamQuestionReviewFilter.WRONG -> "Wrong"
                ExamQuestionReviewFilter.SKIPPED -> "Skipped"
                ExamQuestionReviewFilter.FLAGGED -> "Flagged"
            }
            val selected = selectedFilter == filter
            val bgColor = if (selected) theme.neutrals.activeChipBg else theme.neutrals.surface
            val fgColor = if (selected) theme.neutrals.activeChipText else theme.neutrals.inactiveChipText
            Surface(
                onClick = { onSelectFilter(filter) },
                shape = RoundedCornerShape(16.dp),
                color = bgColor,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 32.dp)
                    .then(
                        if (!theme.neutrals.isDark && !selected) {
                            Modifier.shadow(
                                elevation = 1.dp,
                                shape = RoundedCornerShape(16.dp),
                                ambientColor = theme.neutrals.cardShadowAmbient,
                                spotColor = theme.neutrals.cardShadowAmbient
                            )
                        } else {
                            Modifier
                        }
                    )
                    .testTag("${testTagPrefix}_${filter.key}")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 3.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = chipLabel,
                        fontFamily = InterFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        letterSpacing = (-0.15).sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = fgColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamMarksheetQuestionCard(
    displayIndex: Int,
    exam: ExamEntity,
    question: ExamQuestionEntity,
    chosenOption: String?,
    isCorrect: Boolean,
    isSkipped: Boolean,
    isExplanationExpandedByDefault: Boolean,
    flag: ExamQuestionFlag?,
    participantStats: ExamQuestionParticipantStats?,
    isStatsLoading: Boolean,
    onRequestLoadStats: () -> Unit,
    onUpdateFlagTags: (List<String>) -> Unit,
    onFindBookPassages: (suspend (ExamEntity, ExamQuestionEntity) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {},
    showExamBadge: Boolean = false,
    testTag: String = "marksheet_question_card_${displayIndex + 1}"
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    val statusColor = when {
        isCorrect -> n.correctText
        isSkipped -> n.skippedText
        else -> n.wrongText
    }
    val statusLabel = when {
        isCorrect -> "Correct"
        isSkipped -> "Skipped"
        else -> "Wrong"
    }
    val isFlagged = flag?.isFlagged == true
    val savedTags = flag?.tags.orEmpty()

    var isExplanationExpanded by remember(exam.id, question.id, isExplanationExpandedByDefault) {
        mutableStateOf(isExplanationExpandedByDefault)
    }
    var isStatsExpanded by remember(exam.id, question.id) {
        mutableStateOf(false)
    }
    var showFlagTagDialog by remember(exam.id, question.id) {
        mutableStateOf(false)
    }

    var bookPassages by remember(exam.id, question.id, question.question) {
        mutableStateOf<List<BookPassageMatch>>(emptyList())
    }
    var hasSearchedBooks by remember(exam.id, question.id, question.question) {
        mutableStateOf(false)
    }
    var isSearchingBooks by remember(exam.id, question.id, question.question) {
        mutableStateOf(false)
    }
    var showBookExplanation by remember(exam.id, question.id) {
        mutableStateOf(false)
    }

    LaunchedEffect(isExplanationExpanded, exam.id, question.id, question.question) {
        if (isExplanationExpanded && !hasSearchedBooks && onFindBookPassages != null) {
            isSearchingBooks = true
            bookPassages = try {
                onFindBookPassages(exam, question)
            } catch (_: Exception) {
                emptyList()
            }
            hasSearchedBooks = true
            isSearchingBooks = false
        }
    }

    val options = remember(question.id, question.opt1, question.opt2, question.opt3, question.opt4, question.opt5) {
        listOf(
            "A" to question.opt1,
            "B" to question.opt2,
            "C" to question.opt3,
            "D" to question.opt4,
            "E" to question.opt5
        ).filter { it.second.isNotBlank() }
    }

    ExamSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Q1 tinted badge + subject small caps + status text
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = theme.tint
                    ) {
                        Text(
                            text = "Q${displayIndex + 1}",
                            fontFamily = InterFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    ExamSmallCapsLabel(
                        text = question.subject.ifBlank { exam.subject },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                Text(
                    text = statusLabel,
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor
                )
            }

            if (showExamBadge && exam.title.isNotBlank()) {
                Text(
                    text = exam.title,
                    fontFamily = selectFontForText(exam.title),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.neutrals.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!question.stem.isNullOrBlank()) {
                ExamPassageCallout(stem = question.stem)
            }

            val palette = LocalAppPalette.current
            Text(
                text = question.question,
                fontFamily = selectFontForText(question.question),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 23.5.sp,
                color = palette.textPrimary
            )

            // Previous borderless soft-tinted options with Green / Red / Amber highlights
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (letter, optText) ->
                    val isAnswerOption = optText.trim().equals(question.answer.trim(), ignoreCase = true)
                    val isChosenOption = !chosenOption.isNullOrBlank() &&
                        optText.trim().equals(chosenOption.trim(), ignoreCase = true)

                    val optionAccent: Color? = when {
                        isAnswerOption -> if (isSkipped) Color(0xFFF59E0B) else EmeraldSuccess
                        !isSkipped && !isCorrect && isChosenOption -> RoseError
                        else -> null
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (optionAccent != null) {
                            optionAccent.copy(alpha = if (palette.isDark) 0.16f else 0.10f)
                        } else {
                            palette.background
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(optionAccent ?: palette.surface),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = letter,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (optionAccent != null) Color.White else palette.textSecondary
                                )
                            }
                            Text(
                                text = optText,
                                fontFamily = selectFontForText(optText),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = if (optionAccent != null) FontWeight.Medium else FontWeight.Normal,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Icon-only black action buttons: Explanation / Flag / Percentage
            val actionIconColor = if (n.isDark) n.textPrimary else Color.Black
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { isExplanationExpanded = !isExplanationExpanded },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isExplanationExpanded) n.divider else n.cellFill,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("question_action_explanation_${question.id}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Lightbulb,
                            contentDescription = "Explanation",
                            tint = actionIconColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Surface(
                    onClick = { showFlagTagDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isFlagged) n.divider else n.cellFill,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("question_action_flag_${question.id}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isFlagged) Icons.Filled.Flag else Icons.Outlined.Flag,
                            contentDescription = if (isFlagged) "Edit flag tags" else "Flag question",
                            tint = actionIconColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Surface(
                    onClick = {
                        val opening = !isStatsExpanded
                        isStatsExpanded = opening
                        if (opening) onRequestLoadStats()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isStatsExpanded) n.divider else n.cellFill,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("question_action_percentage_${question.id}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PieChartOutline,
                            contentDescription = "Participant percentages",
                            tint = actionIconColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Saved flag tags displayed as plain black hashtags (no capsule pill)
            if (savedTags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    savedTags.forEach { tag ->
                        Text(
                            text = "#${tag.trim()}",
                            fontFamily = selectFontForText(tag),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = actionIconColor,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { showFlagTagDialog = true }
                                .padding(vertical = 2.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isStatsExpanded) {
                ExamQuestionStatsPieCard(
                    stats = participantStats,
                    isLoading = isStatsLoading,
                    testTag = "exam_stats_card_${question.id}"
                )
            }

            AnimatedVisibility(visible = isExplanationExpanded) {
                val staticExplanation = question.explanation?.trim().orEmpty()
                val hasStaticExplanation = staticExplanation.isNotBlank()
                val hasBookExplanation = bookPassages.isNotEmpty()
                val isShowingBook = hasBookExplanation && (showBookExplanation || !hasStaticExplanation)
                val firstBookTitle = bookPassages.firstOrNull()?.bookTitle?.trim().orEmpty()

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = n.cellFill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exam_explanation_card_${question.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isShowingBook) Icons.AutoMirrored.Outlined.MenuBook else Icons.Outlined.Lightbulb,
                                    contentDescription = if (isShowingBook) "Book Explanation" else "Explanation",
                                    tint = theme.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (isShowingBook) {
                                        firstBookTitle.ifBlank { "Book Explanation" }
                                    } else {
                                        "Explanation"
                                    },
                                    fontFamily = if (isShowingBook && firstBookTitle.isNotBlank()) {
                                        examFontForText(firstBookTitle)
                                    } else {
                                        InterFontFamily
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = theme.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (hasStaticExplanation && hasBookExplanation) {
                                ExplanationSourceToggleButton(
                                    showBookExplanation = showBookExplanation,
                                    onToggle = { showBookExplanation = it },
                                    testTag = "exam_explanation_toggle_${question.id}"
                                )
                            }
                        }

                        when {
                            isSearchingBooks && !hasStaticExplanation -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = theme.accent
                                    )
                                    Text(
                                        text = "Searching linked books...",
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.5.sp,
                                        color = n.textSecondary
                                    )
                                }
                            }
                            isShowingBook -> {
                                bookPassages.forEach { match ->
                                    Surface(
                                        onClick = { onOpenBookPassage(match) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = n.surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("exam_book_passage_item_${match.bookId}_${match.pageNumber}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = match.bookTitle,
                                                    fontFamily = examFontForText(match.bookTitle),
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = n.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                ExamScorePill(
                                                    text = "Page ${match.pageNumber}",
                                                    textColor = theme.accent,
                                                    backgroundColor = theme.tint
                                                )
                                            }
                                            ExplanationRichContent(
                                                text = match.passageSnippet,
                                                textColor = n.bodyOnCell,
                                                fontSize = 13.sp,
                                                lineHeight = 19.sp,
                                                useLatexMath = false
                                            )
                                        }
                                    }
                                }
                            }
                            hasStaticExplanation -> {
                                ExplanationRichContent(
                                    text = staticExplanation,
                                    textColor = n.bodyOnCell,
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp,
                                    useLatexMath = true
                                )
                            }
                            else -> {
                                Text(
                                    text = "No explanation available for this question.",
                                    fontFamily = InterFontFamily,
                                    fontSize = 13.sp,
                                    color = n.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFlagTagDialog) {
        ExamQuestionFlagTagDialog(
            initialTags = savedTags,
            onDismiss = { showFlagTagDialog = false },
            onSave = { nextTags ->
                showFlagTagDialog = false
                onUpdateFlagTags(nextTags)
            }
        )
    }
}

@Composable
private fun ExamQuestionStatsPieCard(
    stats: ExamQuestionParticipantStats?,
    isLoading: Boolean,
    testTag: String
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = n.cellFill,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        when {
            isLoading && (stats == null || stats.totalCount == 0) -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = theme.accent
                    )
                    Text(
                        text = "Loading participant stats...",
                        fontFamily = InterFontFamily,
                        fontSize = 12.5.sp,
                        color = n.textSecondary
                    )
                }
            }
            stats == null || stats.totalCount == 0 -> {
                Text(
                    text = "No participant data recorded for this question yet.",
                    fontFamily = InterFontFamily,
                    fontSize = 12.5.sp,
                    color = n.textSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
            else -> {
                val total = stats.totalCount.toFloat()
                val rightTarget = (stats.rightCount / total) * 360f
                val wrongTarget = (stats.wrongCount / total) * 360f
                val skippedTarget = (360f - rightTarget - wrongTarget).coerceAtLeast(0f)

                var startAnim by remember(stats) { mutableStateOf(false) }
                LaunchedEffect(stats) { startAnim = true }
                val progress by animateFloatAsState(
                    targetValue = if (startAnim) 1f else 0f,
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                    label = "pie_sweep"
                )

                val trackColor = n.divider
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(84.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokeWidth = 12.dp.toPx()
                                val inset = strokeWidth / 2f
                                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                                val topLeft = Offset(inset, inset)

                                drawArc(
                                    color = trackColor,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokeWidth)
                                )

                                var currentAngle = -90f
                                if (rightTarget > 0f) {
                                    val sweep = rightTarget * progress
                                    drawArc(
                                        color = n.correctText,
                                        startAngle = currentAngle,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                                    )
                                    currentAngle += sweep
                                }
                                if (wrongTarget > 0f) {
                                    val sweep = wrongTarget * progress
                                    drawArc(
                                        color = n.wrongText,
                                        startAngle = currentAngle,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                                    )
                                    currentAngle += sweep
                                }
                                if (skippedTarget > 0f) {
                                    val sweep = skippedTarget * progress
                                    drawArc(
                                        color = n.skippedText,
                                        startAngle = currentAngle,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "${stats.totalCount}",
                                    fontFamily = InterFontFamily,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = n.textPrimary
                                )
                                Text(
                                    text = if (stats.totalCount == 1) "entry" else "users",
                                    fontFamily = InterFontFamily,
                                    fontSize = 10.sp,
                                    color = n.textTertiary
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            PieLegendRow("Correct", stats.rightPercent, stats.rightCount, n.correctText)
                            PieLegendRow("Wrong", stats.wrongPercent, stats.wrongCount, n.wrongText)
                            PieLegendRow("Skipped", stats.skippedPercent, stats.skippedCount, n.skippedText)
                        }
                    }

                    Text(
                        text = if (stats.isGlobal) {
                            "Based on ${stats.totalCount} participant${if (stats.totalCount == 1) "" else "s"}"
                        } else {
                            "Based on your attempt · Sign in for global stats"
                        },
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp,
                        color = n.textTertiary
                    )
                }
            }
        }
    }
}

@Composable
private fun PieLegendRow(
    label: String,
    percent: Int,
    count: Int,
    color: androidx.compose.ui.graphics.Color
) {
    val n = LocalCourseTheme.current.neutrals
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = label,
                fontFamily = InterFontFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = n.bodyOnCell
            )
        }
        Text(
            text = "$percent% ($count)",
            fontFamily = InterFontFamily,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamQuestionFlagTagDialog(
    initialTags: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    var selectedTags by remember(initialTags) {
        mutableStateOf(initialTags.map { it.trim() }.filter { it.isNotEmpty() }.toSet())
    }
    var customTagInput by remember { mutableStateOf("") }

    val availableTags = remember(selectedTags) {
        (DEFAULT_EXAM_FLAG_TAGS + selectedTags).distinct()
    }

    fun addCustomTag() {
        val clean = customTagInput.trim()
        if (clean.isNotEmpty()) {
            selectedTags = selectedTags + clean.take(28)
            customTagInput = ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = n.surface,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Flag,
                    contentDescription = "Tag Question",
                    tint = theme.accent,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Tag Question",
                    fontFamily = InterFontFamily,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = n.textPrimary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableTags.forEach { tag ->
                        val isSelected = selectedTags.any { it.equals(tag, ignoreCase = true) }
                        Surface(
                            onClick = {
                                selectedTags = if (isSelected) {
                                    selectedTags.filterNot { it.equals(tag, ignoreCase = true) }.toSet()
                                } else {
                                    selectedTags + tag
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            color = if (isSelected) n.activeChipBg else n.cellFill,
                            modifier = Modifier.testTag("flag_tag_chip_${tag.lowercase(Locale.US).replace(' ', '_')}")
                        ) {
                            Text(
                                text = tag,
                                fontFamily = examFontForText(tag),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isSelected) n.activeChipText else n.inactiveChipText,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customTagInput,
                        onValueChange = { if (it.length <= 28) customTagInput = it },
                        placeholder = { Text("Add custom tag...", fontFamily = InterFontFamily, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addCustomTag() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = theme.accent,
                            unfocusedBorderColor = n.divider,
                            focusedTextColor = n.textPrimary,
                            unfocusedTextColor = n.textPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("flag_custom_tag_input")
                    )
                    FilledTonalIconButton(
                        onClick = { addCustomTag() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = theme.accent,
                            contentColor = theme.onAccent
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("flag_custom_tag_add_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add custom tag"
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initialTags.isNotEmpty() || selectedTags.isNotEmpty()) {
                    TextButton(
                        onClick = { onSave(emptyList()) },
                        modifier = Modifier.testTag("flag_clear_all_button")
                    ) {
                        Text("Clear", color = n.textTertiary, fontFamily = InterFontFamily)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = n.textSecondary, fontFamily = InterFontFamily)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pending = customTagInput.trim()
                    val finalTags = if (pending.isNotEmpty()) {
                        (selectedTags + pending.take(28)).toList()
                    } else {
                        selectedTags.toList()
                    }
                    onSave(finalTags)
                },
                colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.onAccent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("flag_save_tags_button")
            ) {
                Text("Save", fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
fun ExamGlobalReviewScreen(
    title: String,
    subtitle: String,
    initialFilter: ExamQuestionReviewFilter,
    exams: List<ExamEntity>,
    questionFlags: Map<String, ExamQuestionFlag>,
    isExplanationExpandedByDefault: Boolean,
    onLoadReviewRows: suspend (List<ExamEntity>) -> List<ExamAggregatedReviewRow>,
    onUpdateQuestionFlagTags: (ExamEntity, ExamQuestionEntity, List<String>) -> Unit,
    onLoadExamQuestionStats: suspend (String) -> Map<String, ExamQuestionParticipantStats>,
    onFindBookPassages: (suspend (ExamEntity, ExamQuestionEntity) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {},
    onClose: () -> Unit
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    BackHandler { onClose() }

    var activeFilter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var selectedFlagTag by remember { mutableStateOf<String?>(null) }
    var allRows by remember(exams) { mutableStateOf<List<ExamAggregatedReviewRow>>(emptyList()) }
    var isLoading by remember(exams) { mutableStateOf(true) }

    val statsByExam = remember { mutableStateMapOf<String, Map<String, ExamQuestionParticipantStats>>() }
    val loadingStatsExams = remember { mutableStateMapOf<String, Boolean>() }
    var pendingStatsExamId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(exams) {
        isLoading = true
        allRows = onLoadReviewRows(exams)
        isLoading = false
    }

    LaunchedEffect(pendingStatsExamId) {
        val targetExamId = pendingStatsExamId ?: return@LaunchedEffect
        if (statsByExam[targetExamId] == null && loadingStatsExams[targetExamId] != true) {
            loadingStatsExams[targetExamId] = true
            val loaded = try {
                onLoadExamQuestionStats(targetExamId)
            } catch (_: Exception) {
                emptyMap()
            }
            statsByExam[targetExamId] = loaded
            loadingStatsExams[targetExamId] = false
        }
        pendingStatsExamId = null
    }

    val availableFlagTags = remember(allRows, questionFlags) {
        allRows.mapNotNull { questionFlags[it.question.id]?.tags }
            .flatten()
            .distinct()
            .sorted()
    }

    val filteredRows = remember(allRows, activeFilter, questionFlags, selectedFlagTag) {
        when (activeFilter) {
            ExamQuestionReviewFilter.ALL -> allRows
            ExamQuestionReviewFilter.CORRECT -> allRows.filter { it.isCorrect }
            ExamQuestionReviewFilter.WRONG -> allRows.filter { !it.isSkipped && !it.isCorrect }
            ExamQuestionReviewFilter.SKIPPED -> allRows.filter { it.isSkipped }
            ExamQuestionReviewFilter.FLAGGED -> allRows.filter { row ->
                val flag = questionFlags[row.question.id]
                flag?.isFlagged == true && (selectedFlagTag == null || flag.tags.any { it.equals(selectedFlagTag, ignoreCase = true) })
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(n.pageBackground)
            .testTag("exam_global_review_screen")
    ) {
        ExamAppBar(
            title = when (activeFilter) {
                ExamQuestionReviewFilter.ALL -> title
                ExamQuestionReviewFilter.CORRECT -> "Correct Questions"
                ExamQuestionReviewFilter.WRONG -> "Wrong Questions"
                ExamQuestionReviewFilter.SKIPPED -> "Skipped Questions"
                ExamQuestionReviewFilter.FLAGGED -> "Flagged Questions"
            },
            subtitle = subtitle,
            onBack = onClose,
            backTestTag = "exam_global_review_back_button",
            applyStatusBarPadding = false
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ExamQuestionFilterChipRow(
                selectedFilter = activeFilter,
                onSelectFilter = {
                    activeFilter = it
                    if (it != ExamQuestionReviewFilter.FLAGGED) selectedFlagTag = null
                },
                testTagPrefix = "review_filter_chip"
            )

            if (activeFilter == ExamQuestionReviewFilter.FLAGGED && availableFlagTags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExamFilterChip(
                        label = "All Tags",
                        selected = selectedFlagTag == null,
                        onClick = { selectedFlagTag = null }
                    )
                    availableFlagTags.forEach { tag ->
                        val isTagSel = selectedFlagTag.equals(tag, ignoreCase = true)
                        ExamFilterChip(
                            label = tag,
                            selected = isTagSel,
                            onClick = { selectedFlagTag = if (isTagSel) null else tag }
                        )
                    }
                }
            }
        }

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = theme.accent)
                }
            }
            filteredRows.isEmpty() -> {
                CourseSectionEmptyState(
                    icon = activeFilter.icon,
                    accentColor = theme.accent,
                    title = when (activeFilter) {
                        ExamQuestionReviewFilter.ALL -> "No attempted questions yet"
                        ExamQuestionReviewFilter.CORRECT -> "No correct answers yet"
                        ExamQuestionReviewFilter.WRONG -> "No wrong answers yet"
                        ExamQuestionReviewFilter.SKIPPED -> "No skipped questions yet"
                        ExamQuestionReviewFilter.FLAGGED -> "No flagged questions yet"
                    },
                    subtitle = when (activeFilter) {
                        ExamQuestionReviewFilter.FLAGGED -> "Tap the Flag button on any question inside Marksheet to tag it here."
                        else -> "Participate in an exam to review your questions in marksheet style."
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(
                        items = filteredRows,
                        key = { idx, row -> "${row.exam.id}_${row.question.id}_$idx" }
                    ) { idx, row ->
                        ExamMarksheetQuestionCard(
                            displayIndex = idx,
                            exam = row.exam,
                            question = row.question,
                            chosenOption = row.chosenOption,
                            isCorrect = row.isCorrect,
                            isSkipped = row.isSkipped,
                            isExplanationExpandedByDefault = isExplanationExpandedByDefault,
                            flag = questionFlags[row.question.id],
                            participantStats = statsByExam[row.exam.id]?.get(row.question.id),
                            isStatsLoading = loadingStatsExams[row.exam.id] == true,
                            onRequestLoadStats = { pendingStatsExamId = row.exam.id },
                            onUpdateFlagTags = { nextTags -> onUpdateQuestionFlagTags(row.exam, row.question, nextTags) },
                            onFindBookPassages = onFindBookPassages,
                            onOpenBookPassage = onOpenBookPassage,
                            showExamBadge = true,
                            testTag = "global_review_card_${idx + 1}"
                        )
                    }
                }
            }
        }
    }
}
