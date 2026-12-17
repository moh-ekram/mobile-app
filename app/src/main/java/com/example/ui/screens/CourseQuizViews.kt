package com.example.ui.screens

import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.model.*
import com.example.ui.components.ExplanationRichContent
import com.example.ui.components.ExplanationSourceToggleButton
import com.example.ui.components.MinimalAllToggleTile
import com.example.ui.components.MinimalOptionGrid
import com.example.ui.components.MinimalStatusIconRow
import com.example.ui.components.buildStandardStatusOptions
import com.example.ui.theme.*
import com.example.ui.util.LatexMathParser
import com.example.ui.util.LatexMathText
import com.example.ui.util.HapticHelper
import com.example.ui.util.TtsManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun QuizProgressHeaderCard(
    answeredCount: Int,
    totalCount: Int
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$answeredCount of $totalCount Answered",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = IndigoPrimary
                )
                val percent = if (totalCount > 0) (answeredCount * 100 / totalCount) else 0
                Text(
                    text = "$percent%",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = {
                    if (totalCount > 0) answeredCount.toFloat() / totalCount else 0f
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = IndigoPrimary,
                trackColor = Color(0xFFE2E8F0)
            )
        }
    }
}

@Composable
internal fun QuizQuestionCardView(
    qIdx: Int,
    currentQ: QuizQuestionItem,
    selectedOpt: String?,
    isAnswered: Boolean,
    onOptionSelect: (String, Boolean) -> Unit,
    onStatusUpdate: (String) -> Unit,
    onResetAnswer: () -> Unit = {},
    wordHighlightColor: String = "red",
    qbQuestionFontSize: Float = 16f,
    qbQuestionFont: String = "auto",
    qbAnswerFontSize: Float = 14f,
    qbAnswerFont: String = "auto",
    qbExplanationFontSize: Float = 12f,
    qbExplanationFont: String = "auto",
    selectedSection: String? = null,
    onOpenStem: (stemText: String, stemId: String?) -> Unit = { _, _ -> },
    onFindBookPassages: (suspend (QuizQuestionItem) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {}
) {
    val options = remember(currentQ) {
        listOf(currentQ.opt1, currentQ.opt2, currentQ.opt3, currentQ.opt4, currentQ.opt5)
            .filter { it.isNotBlank() }
    }

    val palette = LocalAppPalette.current

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quiz_question_card_$qIdx")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            // Top Row: Question ID badge (Clickable to reset answer when answered) + Stem chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Box(
                        modifier = Modifier
                            .clickable(enabled = isAnswered) {
                                onResetAnswer()
                            }
                            .padding(vertical = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val displayId = when {
                                currentQ.id.isNotBlank() && !currentQ.id.startsWith("qb_") -> currentQ.id
                                currentQ.id.startsWith("qb_") && currentQ.id.contains("_") -> "ID: ${currentQ.id.substringAfterLast("_")}"
                                else -> "ID: ${qIdx + 1}"
                            }
                            Text(
                                text = displayId,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndigoPrimary
                            )
                            if (isAnswered) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset Answer",
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }

                    // Stem button: ONLY shown if this question has a stem!
                    if (!currentQ.stem.isNullOrBlank()) {
                        Surface(
                            onClick = { onOpenStem(currentQ.stem, currentQ.stemId) },
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Transparent,
                            modifier = Modifier.testTag("read_stem_button_${currentQ.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MenuBook,
                                    contentDescription = "Read Stem",
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (!currentQ.stemId.isNullOrBlank()) "Stem: ${currentQ.stemId}" else "Read Stem",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = IndigoPrimary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Question Title with Colorized [Word] / Status Color & Customizable Font + Font Size
            ColorizedQuestionText(
                question = currentQ.question,
                colorChoice = wordHighlightColor,
                fontSize = qbQuestionFontSize.sp,
                fontFamily = resolveQbFontFamily(qbQuestionFont, currentQ.question),
                status = currentQ.wordStatus,
                isQuestionBank = (currentQ.sheetType == "qb" || selectedSection == "question_bank")
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Options: Modern lighter tints, stroke removed
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { optIdx, opt ->
                    val isThisOptionSelected = selectedOpt == opt
                    val isThisOptionAnswer = isOptionTheAnswer(opt, optIdx, currentQ.answer)

                    val (btnBg, btnText) = when {
                        !isAnswered -> Pair(Color(0xFFF1F5F9), SlateText)
                        isThisOptionAnswer -> Pair(Color(0xFFDCFCE7), Color(0xFF15803D)) // Modern light emerald with crisp dark emerald text
                        isThisOptionSelected && !isThisOptionAnswer -> Pair(Color(0xFFFEE2E2), Color(0xFFB91C1C)) // Modern light rose with crisp dark red text
                        else -> Pair(Color(0xFFF8FAFC), Color(0xFF94A3B8))
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(btnBg)
                            .clickable(enabled = !isAnswered) {
                                val isCorrect = isOptionTheAnswer(opt, optIdx, currentQ.answer)
                                onOptionSelect(opt, isCorrect)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        LatexMathText(
                            text = "${('A' + optIdx)}.  $opt",
                            fontFamily = resolveQbFontFamily(qbAnswerFont, opt),
                            fontSize = qbAnswerFontSize.sp,
                            fontWeight = if (isThisOptionSelected || (isAnswered && isThisOptionAnswer)) FontWeight.Bold else FontWeight.Medium,
                            color = btnText,
                            lineHeight = (qbAnswerFontSize * 1.35f).sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Explanation Section with Toggle between Book Explanation and Excel Explanation
            if (isAnswered) {
                var bookPassages by remember(currentQ.id, currentQ.question) {
                    mutableStateOf<List<BookPassageMatch>>(emptyList())
                }
                var isSearchingBooks by remember(currentQ.id, currentQ.question) { mutableStateOf(false) }
                var showBookExplanation by remember(currentQ.id) { mutableStateOf(false) }

                LaunchedEffect(currentQ.id, currentQ.question, isAnswered) {
                    if (onFindBookPassages != null) {
                        isSearchingBooks = true
                        bookPassages = try {
                            onFindBookPassages(currentQ)
                        } catch (_: Exception) {
                            emptyList()
                        }
                        isSearchingBooks = false
                    }
                }

                val hasExcelExplanation = !currentQ.explanation.isNullOrBlank()
                val hasBookExplanation = bookPassages.isNotEmpty()
                val isShowingBook = hasBookExplanation && (showBookExplanation || !hasExcelExplanation)

                if (hasExcelExplanation || hasBookExplanation || isSearchingBooks) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .testTag("explanation_card_${currentQ.id}"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isShowingBook) palette.background else IndigoPrimary.copy(alpha = if (palette.isDark) 0.12f else 0.06f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val firstBookTitle = bookPassages.firstOrNull()?.bookTitle?.trim().orEmpty()
                            val headerLabel = if (isShowingBook) {
                                firstBookTitle.ifBlank { "BOOK EXPLANATION" }
                            } else {
                                "EXPLANATION"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isShowingBook) Icons.Default.MenuBook else Icons.Default.Info,
                                        contentDescription = null,
                                        tint = IndigoPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = headerLabel,
                                        fontFamily = if (isShowingBook && firstBookTitle.isNotBlank()) {
                                            selectFontForText(firstBookTitle)
                                        } else {
                                            PoppinsFontFamily
                                        },
                                        fontSize = if (isShowingBook && firstBookTitle.isNotBlank()) 11.5.sp else 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = IndigoPrimary,
                                        letterSpacing = if (isShowingBook && firstBookTitle.isNotBlank()) 0.sp else 0.8.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (hasExcelExplanation && hasBookExplanation) {
                                    ExplanationSourceToggleButton(
                                        showBookExplanation = showBookExplanation,
                                        onToggle = { showBookExplanation = it },
                                        testTag = "qb_explanation_toggle_${currentQ.id}"
                                    )
                                }
                            }

                            if (isSearchingBooks && !hasExcelExplanation) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = IndigoPrimary
                                    )
                                    Text(
                                        text = "Searching linked books...",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 12.sp,
                                        color = SlateMuted
                                    )
                                }
                            } else if (isShowingBook) {
                                bookPassages.forEach { match ->
                                    Surface(
                                        onClick = { onOpenBookPassage(match) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("book_passage_item_${match.bookId}_${match.pageNumber}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = match.bookTitle,
                                                    fontFamily = selectFontForText(match.bookTitle),
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SlateText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = IndigoLight
                                                ) {
                                                    Text(
                                                        text = "Page ${match.pageNumber}",
                                                        fontFamily = PoppinsFontFamily,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = IndigoPrimary,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            ExplanationRichContent(
                                                text = match.passageSnippet,
                                                textColor = SlateText,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp,
                                                useLatexMath = false
                                            )
                                        }
                                    }
                                }
                            } else if (hasExcelExplanation) {
                                val expText = currentQ.explanation ?: ""
                                ExplanationRichContent(
                                    text = expText,
                                    textColor = SlateText,
                                    fontSize = qbExplanationFontSize.sp,
                                    lineHeight = (qbExplanationFontSize * 1.4f).sp,
                                    fontFamily = if (qbExplanationFont == "default") null else resolveQbFontFamily(qbExplanationFont, expText),
                                    useLatexMath = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuizSummaryView(
    score: Int,
    total: Int,
    isQuestionBank: Boolean = false,
    onRetake: () -> Unit,
    onBackToBanks: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val percent = if (total > 0) (score * 100 / total) else 0

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(IndigoPrimary.copy(alpha = 0.11f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.EmojiEvents,
                    contentDescription = null,
                    tint = IndigoPrimary,
                    modifier = Modifier.size(38.dp)
                )
            }

            Text(
                text = "Practice Complete!",
                fontFamily = PoppinsFontFamily,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )

            Text(
                text = "Round Score: $score / $total ($percent%)",
                fontFamily = PoppinsFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (percent >= 70) EmeraldSuccess else RoseError
            )

            Text(
                text = if (percent >= 70) "Great score, keep it up!" else "Keep practicing to improve scores",
                fontFamily = PoppinsFontFamily,
                fontSize = 13.sp,
                color = palette.textMuted,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onRetake,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(IndigoPrimary, IndigoSecondary)))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null)
                    Text("Try Another Round", fontWeight = FontWeight.SemiBold)
                }
            }

            if (isQuestionBank && onBackToBanks != null) {
                FilledTonalButton(
                    onClick = onBackToBanks,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (palette.isDark) palette.background else Color(0xFFF2F2F7),
                        contentColor = IndigoPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = IndigoPrimary)
                        Text("Back to Question Banks", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CourseQuizConfigView(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>,
    selectedCourseIds: Set<String>,
    onCoursesChange: (Set<String>) -> Unit,
    selectedStatuses: Set<String>,
    onStatusesChange: (Set<String>) -> Unit,
    selectedGroups: Set<String>,
    onGroupsChange: (Set<String>) -> Unit,
    questionCount: Int,
    onCountChange: (Int) -> Unit,
    questionOrder: String = "serial",
    onOrderChange: (String) -> Unit = {},
    quizViewMode: String = "continuous",
    onViewModeChange: (String) -> Unit = {},
    getPlace1: (VocabularyWordEntity) -> String,
    getPlace2: (VocabularyWordEntity) -> String,
    onStart: () -> Unit
) {
    var isCourseExpanded by remember { mutableStateOf(true) }
    var isGroupExpanded by remember { mutableStateOf(false) }

    val currentCourseWords = remember(words, selectedCourseIds) {
        if (selectedCourseIds.isEmpty() || "all" in selectedCourseIds) words
        else words.filter { it.courseId in selectedCourseIds }
    }

    val availableGroups = remember(currentCourseWords) {
        currentCourseWords.map { it.group }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val groupFilteredWords = remember(currentCourseWords, selectedGroups) {
        if (selectedGroups.isEmpty() || "all" in selectedGroups) currentCourseWords
        else currentCourseWords.filter { it.group in selectedGroups }
    }

    val matchingWords = remember(groupFilteredWords, selectedStatuses) {
        val base = groupFilteredWords.filter { word ->
            isWordMatchingFlashcardStatus(word, selectedStatuses)
        }
        base.filter { getPlace1(it).isNotBlank() && getPlace2(it).isNotBlank() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
    ) {
        // Filter Options Card - Always Open per user requirement
        item {
            val palette = LocalAppPalette.current
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quiz_test_filter_grid")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(IndigoLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "Filter Options",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateText
                            )
                        }

                        // Eligible count badge
                        Surface(
                            shape = CircleShape,
                            color = IndigoPrimary.copy(alpha = 0.11f)
                        ) {
                            Text(
                                text = "${matchingWords.size} Words",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IndigoPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // 1. SELECT QUIZ / COURSE (Collapsible / Foldable per user request)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { isCourseExpanded = !isCourseExpanded }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Quiz / Course",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateText
                                )
                                Text(
                                    text = if (selectedCourseIds.isEmpty() || "all" in selectedCourseIds) "(All)" else "(${selectedCourseIds.size})",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    color = SlateMuted
                                )
                            }
                            Icon(
                                imageVector = if (isCourseExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isCourseExpanded) "Collapse Courses" else "Expand Courses",
                                tint = SlateMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        AnimatedVisibility(visible = isCourseExpanded) {
                            val isAllCoursesSelected = selectedCourseIds.isEmpty() || "all" in selectedCourseIds

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MinimalAllToggleTile(
                                    label = "All Courses",
                                    selected = isAllCoursesSelected,
                                    onClick = { onCoursesChange(setOf("all")) }
                                )

                                if (courses.isNotEmpty()) {
                                    MinimalOptionGrid(
                                        items = courses,
                                        columns = 2,
                                        itemLabel = { it.title },
                                        isItemSelected = { !isAllCoursesSelected && it.id in selectedCourseIds },
                                        onItemClick = { course ->
                                            val cId = course.id
                                            val newSet = if (isAllCoursesSelected) {
                                                mutableSetOf(cId)
                                            } else {
                                                val s = selectedCourseIds.toMutableSet()
                                                if (s.contains(cId)) s.remove(cId) else s.add(cId)
                                                if (s.isEmpty()) mutableSetOf("all") else s
                                            }
                                            onCoursesChange(newSet)
                                        },
                                        showCheckWhenSelected = true,
                                        minTileHeight = 40.dp
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // 2. GROUPS (Collapsible / Foldable per user request)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { isGroupExpanded = !isGroupExpanded }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Group",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateText
                                )
                                Text(
                                    text = if (selectedGroups.isEmpty() || "all" in selectedGroups) "(All)" else "(${selectedGroups.size})",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    color = SlateMuted
                                )
                            }
                            Icon(
                                imageVector = if (isGroupExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isGroupExpanded) "Collapse Groups" else "Expand Groups",
                                tint = SlateMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        AnimatedVisibility(visible = isGroupExpanded) {
                            val isAllGroupsSelected = selectedGroups.isEmpty() || "all" in selectedGroups

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MinimalAllToggleTile(
                                    label = "All Groups",
                                    selected = isAllGroupsSelected,
                                    onClick = { onGroupsChange(setOf("all")) }
                                )

                                if (availableGroups.isNotEmpty()) {
                                    MinimalOptionGrid(
                                        items = availableGroups,
                                        columns = 4,
                                        itemLabel = { grp -> if (grp.all { it.isDigit() }) "G$grp" else grp },
                                        isItemSelected = { grp -> !isAllGroupsSelected && grp in selectedGroups },
                                        onItemClick = { grp ->
                                            val newSet = if (isAllGroupsSelected) {
                                                mutableSetOf(grp)
                                            } else {
                                                val s = selectedGroups.toMutableSet()
                                                if (s.contains(grp)) s.remove(grp) else s.add(grp)
                                                if (s.isEmpty()) mutableSetOf("all") else s
                                            }
                                            onGroupsChange(newSet)
                                        },
                                        showCheckWhenSelected = true,
                                        minTileHeight = 40.dp
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // 3. STATUS FILTER (Minimal icon buttons matching reference)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val palette = LocalAppPalette.current
                        val isAllStatusesSelected = selectedStatuses.isEmpty() || "all" in selectedStatuses
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Status",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateText
                            )
                            if (!isAllStatusesSelected) {
                                Text(
                                    text = "Clear",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = IndigoPrimary,
                                    modifier = Modifier.clickable { onStatusesChange(setOf("all")) }
                                )
                            } else {
                                Text(
                                    text = "All Words",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    color = SlateMuted
                                )
                            }
                        }

                        MinimalStatusIconRow(
                            options = buildStandardStatusOptions(unratedColor = palette.textPrimary),
                            isOptionSelected = { stKey ->
                                if (stKey == "all") isAllStatusesSelected
                                else !isAllStatusesSelected && stKey in selectedStatuses
                            },
                            onSelect = { stKey ->
                                if (stKey == "all") {
                                    onStatusesChange(setOf("all"))
                                } else {
                                    val newSet = if (isAllStatusesSelected) {
                                        mutableSetOf(stKey)
                                    } else {
                                        val s = selectedStatuses.toMutableSet()
                                        if (s.contains(stKey)) s.remove(stKey) else s.add(stKey)
                                        if (s.isEmpty()) mutableSetOf("all") else s
                                    }
                                    onStatusesChange(newSet)
                                }
                            },
                            buttonHeight = 44.dp,
                            testTagPrefix = "quiz_test_status"
                        )
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // 4. ORDER & VIEW MODE (Serial/Random and Scroll/1-by-1/Reels per user request)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Order selection
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Order",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateText
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF2F2F7))
                                    .padding(3.dp)
                            ) {
                                listOf("serial" to "Serial", "random" to "Random").forEach { (ordKey, ordLabel) ->
                                    val isSel = questionOrder == ordKey
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSel) IndigoPrimary else Color.Transparent)
                                            .clickable { onOrderChange(ordKey) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = ordLabel,
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSel) Color.White else SlateText
                                        )
                                    }
                                }
                            }
                        }

                        // View Mode selection
                        Column(modifier = Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "View Style",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SlateText
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF2F2F7))
                                    .padding(3.dp)
                            ) {
                                listOf(
                                    "continuous" to "Scroll",
                                    "one_by_one" to "1-by-1",
                                    "reels" to "Reels"
                                ).forEach { (vmKey, vmLabel) ->
                                    val isSel = quizViewMode == vmKey
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSel) IndigoPrimary else Color.Transparent)
                                            .clickable { onViewModeChange(vmKey) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = vmLabel,
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSel) Color.White else SlateText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Question Limit Card
        item {
            val palette = LocalAppPalette.current
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = if (palette.isDark) 0.dp else 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Question Limit",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val softBg = if (palette.isDark) palette.background else Color(0xFFF2F2F7)
                        // All / Infinite Icon Button
                        Surface(
                            onClick = { onCountChange(0) },
                            shape = CircleShape,
                            color = if (questionCount == 0) IndigoPrimary else softBg,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Outlined.AllInclusive,
                                    contentDescription = "All",
                                    tint = if (questionCount == 0) Color.White else palette.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Numbers
                        listOf(5, 10, 20, 50, 100).forEach { cnt ->
                            val isSel = questionCount == cnt
                            Surface(
                                onClick = { onCountChange(cnt) },
                                shape = CircleShape,
                                color = if (isSel) IndigoPrimary else softBg,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = cnt.toString(),
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSel) Color.White else palette.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Start Quiz Button
        item {
            val totalEligible = matchingWords.size
            Button(
                onClick = onStart,
                enabled = totalEligible > 0,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (totalEligible > 0) Color.Transparent else SlateBorder,
                    contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
                    .then(
                        if (totalEligible > 0) Modifier.background(Brush.horizontalGradient(listOf(IndigoPrimary, IndigoSecondary)))
                        else Modifier
                    )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                    Text(
                        text = if (totalEligible > 0) {
                            val countText = if (questionCount > 0 && questionCount < totalEligible) "$questionCount of $totalEligible" else "$totalEligible"
                            "Start Quiz ($countText Questions)"
                        } else {
                            "No Matching Words for this Selection"
                        },
                        fontFamily = PoppinsFontFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}


