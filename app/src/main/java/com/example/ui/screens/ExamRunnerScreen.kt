package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BookPassageMatch
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import com.example.data.model.ExamQuestionFlag
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.LocalCourseTheme
import com.example.ui.theme.PoppinsFontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.ui.theme.RoseError
import com.example.ui.theme.examFontForText
import com.example.ui.theme.selectFontForText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class ExamReviewRow(
    val index: Int,
    val question: ExamQuestionEntity,
    val chosenOption: String?,
    val isCorrect: Boolean,
    val isSkipped: Boolean
)

data class SubjectResultSummary(
    val subject: String,
    val totalQuestions: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val skippedCount: Int,
    val obtainedMarks: Double,
    val totalMarks: Double,
    val percentage: Int
)

private fun resolveEffectiveQuestionSubject(exam: ExamEntity, question: ExamQuestionEntity): String {
    return question.subject.trim()
        .ifBlank { exam.subject.trim() }
        .ifBlank { "General" }
}

private fun computeSubjectResultSummaries(
    exam: ExamEntity,
    reviewRows: List<ExamReviewRow>
): List<SubjectResultSummary> {
    if (reviewRows.isEmpty()) return emptyList()
    val perQMark = if (exam.marksPerQuestion > 0.0) exam.marksPerQuestion else 1.0
    val negMark = exam.negativeMarkPerWrong.coerceAtLeast(0.0)
    val grouped = LinkedHashMap<String, MutableList<ExamReviewRow>>()
    reviewRows.forEach { row ->
        val subj = resolveEffectiveQuestionSubject(exam, row.question)
        grouped.getOrPut(subj) { mutableListOf() }.add(row)
    }
    return grouped.entries.map { (subj, rows) ->
        val correct = rows.count { it.isCorrect }
        val wrong = rows.count { !it.isSkipped && !it.isCorrect }
        val skipped = rows.count { it.isSkipped }
        val totalQ = rows.size
        val rawObtained = (correct * perQMark) - (wrong * negMark)
        val obtained = (rawObtained * 100.0).roundToInt() / 100.0
        val total = ((totalQ * perQMark) * 100.0).roundToInt() / 100.0
        val pct = if (total > 0.0) ((obtained.coerceAtLeast(0.0) / total) * 100.0).roundToInt().coerceIn(0, 100) else 0
        SubjectResultSummary(
            subject = subj,
            totalQuestions = totalQ,
            correctCount = correct,
            wrongCount = wrong,
            skippedCount = skipped,
            obtainedMarks = obtained,
            totalMarks = total,
            percentage = pct
        )
    }
}

@Composable
fun ExamRunnerScreen(
    exam: ExamEntity,
    questions: List<ExamQuestionEntity>,
    onCompleteAttempt: (ExamAttemptEntity) -> Unit,
    isExplanationExpandedByDefault: Boolean = false,
    questionFlags: Map<String, ExamQuestionFlag> = emptyMap(),
    onUpdateQuestionFlagTags: (ExamEntity, ExamQuestionEntity, List<String>) -> Unit = { _, _, _ -> },
    onFindBookPassages: (suspend (ExamEntity, ExamQuestionEntity) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {},
    onExit: () -> Unit
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val totalSeconds = remember(exam.id, exam.durationMinutes) { max(60, exam.durationMinutes * 60) }
    var remainingSeconds by remember(exam.id) { mutableIntStateOf(totalSeconds) }
    val selectedAnswers = remember(exam.id) { mutableStateMapOf<String, String>() }
    var submittedAttempt by remember(exam.id) { mutableStateOf<ExamAttemptEntity?>(null) }
    var reviewRows by remember(exam.id) { mutableStateOf<List<ExamReviewRow>>(emptyList()) }
    var showPaletteSheet by remember { mutableStateOf(false) }
    var showSubmitConfirm by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var reviewFilter by remember { mutableStateOf("all") }

    fun finalizeSubmission() {
        if (submittedAttempt != null) return
        var correct = 0
        var wrong = 0
        var skipped = 0
        var obtained = 0.0
        var totalMarks = 0.0
        val rows = mutableListOf<ExamReviewRow>()

        questions.forEachIndexed { idx, q ->
            val qMark = if (exam.marksPerQuestion > 0.0) exam.marksPerQuestion else if (q.marks > 0.0) q.marks else 1.0
            totalMarks += qMark
            val chosen = selectedAnswers[q.id]
            val isSkip = chosen.isNullOrBlank()
            val isRight = !isSkip && chosen.trim().equals(q.answer.trim(), ignoreCase = true)
            when {
                isSkip -> skipped++
                isRight -> {
                    correct++
                    obtained += qMark
                }
                else -> {
                    wrong++
                    obtained -= exam.negativeMarkPerWrong
                }
            }
            rows.add(
                ExamReviewRow(
                    index = idx,
                    question = q,
                    chosenOption = chosen,
                    isCorrect = isRight,
                    isSkipped = isSkip
                )
            )
        }

        val effectiveTotal = if (exam.totalMarks > 0.0) exam.totalMarks else totalMarks
        val effectivePass = if (exam.passMarks > 0.0) exam.passMarks else effectiveTotal * 0.40
        val roundedObtained = (obtained * 100.0).roundToInt() / 100.0
        val answersMap = LinkedHashMap<String, String>(selectedAnswers)
        val isRunning = ExamCodec.resolveEffectiveCategory(exam) == "Running"
        val attempt = ExamAttemptEntity(
            id = "att_${UUID.randomUUID().toString().take(12)}",
            examId = exam.id,
            examTitle = exam.title,
            attemptedAt = System.currentTimeMillis(),
            totalQuestions = questions.size,
            answeredCount = correct + wrong,
            correctCount = correct,
            wrongCount = wrong,
            skippedCount = skipped,
            obtainedMarks = roundedObtained,
            totalMarks = effectiveTotal,
            passed = roundedObtained >= effectivePass,
            durationSecondsUsed = (totalSeconds - remainingSeconds).coerceAtLeast(1),
            examCourseId = exam.courseId,
            answersJson = ExamCodec.encodeAnswersJson(answersMap),
            isRunningAttempt = isRunning
        )
        reviewRows = rows
        submittedAttempt = attempt
        onCompleteAttempt(attempt)
    }

    LaunchedEffect(exam.id, submittedAttempt) {
        while (submittedAttempt == null && remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds--
            if (remainingSeconds <= 0 && submittedAttempt == null) {
                finalizeSubmission()
            }
        }
    }

    BackHandler(enabled = true) {
        if (submittedAttempt != null) {
            onExit()
        } else {
            showExitConfirm = true
        }
    }

    val attempt = submittedAttempt
    if (attempt != null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(n.pageBackground)
        ) {
            ExamAppBar(
                title = "Marksheet",
                subtitle = exam.title,
                onBack = onExit,
                backTestTag = "exam_result_back_button",
                applyStatusBarPadding = false
            )
            ExamScorecardAndReview(
                exam = exam,
                attempt = attempt,
                reviewRows = reviewRows,
                reviewFilter = reviewFilter,
                onChangeFilter = { reviewFilter = it },
                isExplanationExpandedByDefault = isExplanationExpandedByDefault,
                questionFlags = questionFlags,
                onUpdateQuestionFlagTags = onUpdateQuestionFlagTags,
                onFindBookPassages = onFindBookPassages,
                onOpenBookPassage = onOpenBookPassage
            )
        }
        return
    }

    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60
    val timerLabel = String.format(Locale.US, "%02d:%02d", mins, secs)
    val isUrgentTime = remainingSeconds <= 120
    val answeredCount = selectedAnswers.size
    val timerColor = if (isUrgentTime) n.wrongText else theme.accent

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(n.pageBackground)
            .testTag("exam_runner_screen")
    ) {
        ExamAppBar(
            title = exam.title,
            subtitle = "$answeredCount of ${questions.size} answered",
            onBack = { showExitConfirm = true },
            backTestTag = "exam_runner_exit_button",
            backDescription = "Exit exam",
            applyStatusBarPadding = false,
            trailingContent = {
                ExamScorePill(
                    text = timerLabel,
                    textColor = timerColor,
                    backgroundColor = if (isUrgentTime) n.wrongTint else theme.tint,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        )

        LinearProgressIndicator(
            progress = { if (questions.isEmpty()) 0f else answeredCount.toFloat() / questions.size.toFloat() },
            color = theme.accent,
            trackColor = n.divider,
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (exam.instruction.isNotBlank()) {
                item(key = "exam_instruction_banner") {
                    ExamInstructionNoticeCard(
                        instruction = exam.instruction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("exam_runner_instruction_banner")
                    )
                }
            }
            itemsIndexed(questions, key = { _, q -> q.id }) { qIdx, q ->
                val options = remember(q.id, q.opt1, q.opt2, q.opt3, q.opt4, q.opt5) {
                    listOf(
                        "A" to q.opt1,
                        "B" to q.opt2,
                        "C" to q.opt3,
                        "D" to q.opt4,
                        "E" to q.opt5
                    ).filter { it.second.isNotBlank() }
                }
                val selectedOpt = selectedAnswers[q.id]
                val isAnswered = !selectedOpt.isNullOrBlank()

                ExamSurfaceCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exam_question_card_${qIdx + 1}")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isAnswered) theme.accent else theme.tint
                            ) {
                                Text(
                                    text = "Q${qIdx + 1}",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isAnswered) theme.onAccent else theme.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            ExamSmallCapsLabel(
                                text = q.subject.ifBlank { exam.subject },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (!q.stem.isNullOrBlank()) {
                            ExamPassageCallout(stem = q.stem)
                        }

                        Text(
                            text = q.question,
                            fontFamily = selectFontForText(q.question),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 23.sp,
                            color = n.textPrimary
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { (letter, optText) ->
                                val isChosen = selectedOpt == optText
                                ExamOptionRow(
                                    letter = letter,
                                    text = optText,
                                    state = if (isChosen) ExamOptionState.SELECTED else ExamOptionState.DEFAULT,
                                    onClick = {
                                        if (isChosen) {
                                            selectedAnswers.remove(q.id)
                                        } else {
                                            selectedAnswers[q.id] = optText
                                        }
                                    },
                                    testTag = "exam_q${qIdx + 1}_option_$letter"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Minimal bottom dock: Question Map (secondary) + Submit (primary accent)
        HorizontalDivider(thickness = 1.dp, color = n.divider)
        Surface(
            color = n.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExamSecondaryButton(
                    label = "$answeredCount/${questions.size}",
                    icon = Icons.Outlined.GridView,
                    onClick = { showPaletteSheet = true },
                    modifier = Modifier.width(108.dp),
                    testTag = "exam_palette_button"
                )
                ExamPrimaryButton(
                    label = "Submit",
                    icon = Icons.Outlined.Check,
                    onClick = { showSubmitConfirm = true },
                    modifier = Modifier.weight(1f),
                    testTag = "exam_submit_button"
                )
            }
        }
    }

    if (showPaletteSheet) {
        AlertDialog(
            onDismissRequest = { showPaletteSheet = false },
            containerColor = n.surface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Question Map",
                        fontFamily = InterFontFamily,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = n.textPrimary
                    )
                    ExamScorePill("$answeredCount/${questions.size}")
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    questions.chunked(5).forEachIndexed { rowIdx, rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEachIndexed { colIdx, q ->
                                val qIdx = rowIdx * 5 + colIdx
                                val answered = selectedAnswers.containsKey(q.id)
                                Surface(
                                    onClick = {
                                        showPaletteSheet = false
                                        coroutineScope.launch { listState.animateScrollToItem(qIdx) }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (answered) theme.tint else n.cellFill,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${qIdx + 1}",
                                            fontFamily = InterFontFamily,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (answered) theme.accent else n.bodyOnCell
                                        )
                                    }
                                }
                            }
                            repeat(5 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                ExamPrimaryButton(
                    label = "Submit",
                    onClick = {
                        showPaletteSheet = false
                        showSubmitConfirm = true
                    },
                    modifier = Modifier.width(120.dp)
                )
            },
            dismissButton = {
                TextButton(onClick = { showPaletteSheet = false }) {
                    Text("Close", fontFamily = InterFontFamily, color = n.textSecondary)
                }
            }
        )
    }

    if (showSubmitConfirm) {
        val unanswered = questions.size - selectedAnswers.size
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            containerColor = n.surface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    "Submit Exam?",
                    fontFamily = InterFontFamily,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = n.textPrimary
                )
            },
            text = {
                Text(
                    text = if (unanswered > 0) {
                        "Answered ${selectedAnswers.size} of ${questions.size} questions ($unanswered skipped). Submit now to view your marksheet?"
                    } else {
                        "All ${questions.size} questions answered. Submit now to calculate your result?"
                    },
                    fontFamily = InterFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = n.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSubmitConfirm = false
                        finalizeSubmission()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.onAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Submit Now", fontFamily = InterFontFamily, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirm = false }) {
                    Text("Continue", fontFamily = InterFontFamily, color = n.textSecondary)
                }
            }
        )
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            containerColor = n.surface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    "Leave Exam?",
                    fontFamily = InterFontFamily,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = n.textPrimary
                )
            },
            text = {
                Text(
                    text = "Your current attempt is not submitted yet. Exit without saving?",
                    fontFamily = InterFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = n.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExitConfirm = false
                        onExit()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = n.wrongText, contentColor = n.surface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Leave", fontFamily = InterFontFamily, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text("Stay", fontFamily = InterFontFamily, color = n.textSecondary)
                }
            }
        )
    }
}

@Composable
internal fun ExamPassageCallout(stem: String) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = n.cellFill,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(theme.accent)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                ExamSmallCapsLabel("Passage", color = theme.accent)
                Text(
                    text = stem,
                    fontFamily = examFontForText(stem),
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = n.bodyOnCell
                )
            }
        }
    }
}

@Composable
private fun ExamScorecardAndReview(
    exam: ExamEntity,
    attempt: ExamAttemptEntity,
    reviewRows: List<ExamReviewRow>,
    reviewFilter: String,
    onChangeFilter: (String) -> Unit,
    isExplanationExpandedByDefault: Boolean = false,
    questionFlags: Map<String, ExamQuestionFlag> = emptyMap(),
    onUpdateQuestionFlagTags: (ExamEntity, ExamQuestionEntity, List<String>) -> Unit = { _, _, _ -> },
    onFindBookPassages: (suspend (ExamEntity, ExamQuestionEntity) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {}
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    val accuracy = if (attempt.answeredCount > 0) (attempt.correctCount * 100 / attempt.answeredCount) else 0
    val flaggedCount = remember(reviewRows, questionFlags) {
        reviewRows.count { questionFlags[it.question.id]?.isFlagged == true }
    }

    val subjectSummaries = remember(exam, reviewRows) {
        computeSubjectResultSummaries(exam, reviewRows)
    }
    val hasMultipleSubjects = subjectSummaries.size > 1
    var selectedSubject by remember(exam.id, attempt.id) { mutableStateOf("all") }

    val filteredRows = remember(reviewRows, reviewFilter, selectedSubject, questionFlags, hasMultipleSubjects) {
        val statusFiltered = when (reviewFilter) {
            "wrong" -> reviewRows.filter { !it.isSkipped && !it.isCorrect }
            "skipped" -> reviewRows.filter { it.isSkipped }
            "correct" -> reviewRows.filter { it.isCorrect }
            "flagged" -> reviewRows.filter { questionFlags[it.question.id]?.isFlagged == true }
            else -> reviewRows
        }
        if (!hasMultipleSubjects || selectedSubject == "all") {
            statusFiltered
        } else {
            statusFiltered.filter { resolveEffectiveQuestionSubject(exam, it.question) == selectedSubject }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(n.pageBackground)
            .testTag("exam_result_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Previous Scorecard Card Design
        item {
            val palette = LocalAppPalette.current
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Scorecard",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (attempt.passed) EmeraldSuccess else Color(0xFF64748B)
                        ) {
                            Text(
                                text = if (attempt.passed) "PASSED" else "COMPLETED",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.5.sp,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Compact Centered Score Display
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        Text(
                            text = "${formatExamMark(attempt.obtainedMarks)} / ${formatExamMark(attempt.totalMarks)}",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 30.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        val negNote = if (exam.negativeMarkPerWrong > 0.0 && attempt.wrongCount > 0) {
                            val penalty = attempt.wrongCount * exam.negativeMarkPerWrong
                            " · -${formatExamMark(penalty)} neg"
                        } else ""
                        Text(
                            text = "$accuracy% accuracy$negNote",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = if (attempt.passed) EmeraldSuccess else palette.textMuted,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Soft Tinted Semantic Result Cards (Correct / Wrong / Skipped)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScoreMetricTile(
                            label = "Correct",
                            value = "${attempt.correctCount}",
                            icon = Icons.Outlined.CheckCircle,
                            accent = EmeraldSuccess,
                            modifier = Modifier.weight(1f)
                        )
                        ScoreMetricTile(
                            label = "Wrong",
                            value = "${attempt.wrongCount}",
                            icon = Icons.Outlined.Cancel,
                            accent = RoseError,
                            modifier = Modifier.weight(1f)
                        )
                        ScoreMetricTile(
                            label = "Skipped",
                            value = "${attempt.skippedCount}",
                            icon = Icons.Outlined.RemoveCircleOutline,
                            accent = Color(0xFFF59E0B),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (hasMultipleSubjects) {
            item(key = "subject_wise_breakdown") {
                ExamSubjectWiseResultCard(
                    summaries = subjectSummaries,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("marksheet_subject_breakdown_card")
                )
            }
        }

        // Equal-width compact filter row: All, Wrong, Skipped, Correct, Flagged (single row, no scroll)
        item {
            val filters = listOf(
                Triple("all", "All", reviewRows.size),
                Triple("wrong", "Wrong", attempt.wrongCount),
                Triple("skipped", "Skipped", attempt.skippedCount),
                Triple("correct", "Correct", attempt.correctCount),
                Triple("flagged", "Flagged", flaggedCount)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                filters.forEach { (key, label, count) ->
                    val selected = reviewFilter == key
                    val bgColor = if (selected) n.activeChipBg else n.surface
                    val fgColor = if (selected) n.activeChipText else n.inactiveChipText
                    Surface(
                        onClick = { onChangeFilter(key) },
                        shape = RoundedCornerShape(14.dp),
                        color = bgColor,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("marksheet_filter_$key")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = label,
                                fontFamily = InterFontFamily,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                letterSpacing = (-0.15).sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = fgColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "$count",
                                fontFamily = InterFontFamily,
                                fontSize = 10.5.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) fgColor else n.textPrimary,
                                maxLines = 1,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        if (hasMultipleSubjects) {
            item(key = "subject_filter_row") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val subjectTabs = buildList {
                        add("all" to "All Subjects")
                        subjectSummaries.forEach { add(it.subject to "${it.subject} (${it.totalQuestions})") }
                    }
                    subjectTabs.forEach { (key, label) ->
                        val isSelected = selectedSubject == key
                        ExamFilterChip(
                            label = label,
                            selected = isSelected,
                            onClick = { selectedSubject = key },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("marksheet_subject_filter_${key.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_")}")
                        )
                    }
                }
            }
        }

        if (filteredRows.isEmpty()) {
            item(key = "marksheet_empty_filter_state") {
                val palette = LocalAppPalette.current
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No questions match the selected filter.",
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        color = palette.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 22.dp)
                    )
                }
            }
        }

        itemsIndexed(filteredRows, key = { _, row -> row.question.id }) { _, row ->
            ExamMarksheetQuestionCard(
                displayIndex = row.index,
                exam = exam,
                question = row.question,
                chosenOption = row.chosenOption,
                isCorrect = row.isCorrect,
                isSkipped = row.isSkipped,
                isExplanationExpandedByDefault = isExplanationExpandedByDefault,
                flag = questionFlags[row.question.id],
                onUpdateFlagTags = { nextTags -> onUpdateQuestionFlagTags(exam, row.question, nextTags) },
                onFindBookPassages = onFindBookPassages,
                onOpenBookPassage = onOpenBookPassage,
                showExamBadge = false,
                testTag = "marksheet_question_card_${row.index + 1}"
            )
        }
    }
}

@Composable
private fun ExamSubjectWiseResultCard(
    summaries: List<SubjectResultSummary>,
    modifier: Modifier = Modifier
) {
    val theme = LocalCourseTheme.current
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Subject-wise Result",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                ExamScorePill(
                    text = "${summaries.size} Subjects",
                    textColor = theme.accent,
                    backgroundColor = theme.tint
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summaries.forEach { summary ->
                    val ratio = if (summary.totalMarks > 0.0) {
                        (summary.obtainedMarks.coerceAtLeast(0.0) / summary.totalMarks).toFloat().coerceIn(0f, 1f)
                    } else 0f
                    val pctColor = when {
                        summary.percentage >= 70 -> EmeraldSuccess
                        summary.percentage >= 40 -> theme.accent
                        else -> RoseError
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = theme.neutrals.cellFill,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = summary.subject,
                                    fontFamily = selectFontForText(summary.subject),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${formatExamMark(summary.obtainedMarks)} / ${formatExamMark(summary.totalMarks)}",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = pctColor.copy(alpha = if (palette.isDark) 0.20f else 0.12f)
                                    ) {
                                        Text(
                                            text = "${summary.percentage}%",
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = pctColor,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            LinearProgressIndicator(
                                progress = { ratio },
                                color = pctColor,
                                trackColor = theme.neutrals.divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${summary.totalQuestions} Qs",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textMuted
                                )
                                Text(
                                    text = "${summary.correctCount} Correct",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldSuccess
                                )
                                Text(
                                    text = "${summary.wrongCount} Wrong",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = RoseError
                                )
                                Text(
                                    text = "${summary.skippedCount} Skipped",
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFFF59E0B)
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
fun ExamMarksheetScreen(
    exam: ExamEntity,
    questions: List<ExamQuestionEntity>,
    attempts: List<ExamAttemptEntity>,
    onRetakeExam: () -> Unit,
    isExplanationExpandedByDefault: Boolean = false,
    questionFlags: Map<String, ExamQuestionFlag> = emptyMap(),
    onUpdateQuestionFlagTags: (ExamEntity, ExamQuestionEntity, List<String>) -> Unit = { _, _, _ -> },
    onFindBookPassages: (suspend (ExamEntity, ExamQuestionEntity) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {},
    onClose: () -> Unit
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    BackHandler { onClose() }

    val sortedAttempts = remember(attempts) { attempts.sortedByDescending { it.attemptedAt } }
    var selectedAttemptId by remember(sortedAttempts) { mutableStateOf(sortedAttempts.firstOrNull()?.id) }
    val activeAttempt = remember(sortedAttempts, selectedAttemptId) {
        sortedAttempts.firstOrNull { it.id == selectedAttemptId } ?: sortedAttempts.firstOrNull()
    }
    var reviewFilter by remember { mutableStateOf("all") }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    if (activeAttempt == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(n.pageBackground)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ExamTintedIconSquare(
                icon = Icons.Outlined.Assignment,
                size = 56.dp,
                iconSize = 26.dp,
                cornerRadius = 16.dp
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "No attempts recorded yet",
                fontFamily = InterFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = n.textPrimary
            )
            Spacer(modifier = Modifier.height(16.dp))
            ExamPrimaryButton(
                label = "Start Exam",
                onClick = onRetakeExam,
                modifier = Modifier.width(180.dp)
            )
            TextButton(onClick = onClose) {
                Text("Back", fontFamily = InterFontFamily, color = n.textSecondary)
            }
        }
        return
    }

    val decodedAnswers = remember(activeAttempt.id, activeAttempt.answersJson) {
        ExamCodec.decodeAnswersJson(activeAttempt.answersJson)
    }
    val hasPerQuestionScript = decodedAnswers.isNotEmpty() || activeAttempt.answeredCount == 0

    val reviewRows = remember(questions, decodedAnswers) {
        questions.mapIndexed { idx, q ->
            val chosen = decodedAnswers[q.id]
            val isSkip = chosen.isNullOrBlank()
            val isRight = !isSkip && chosen.trim().equals(q.answer.trim(), ignoreCase = true)
            ExamReviewRow(
                index = idx,
                question = q,
                chosenOption = chosen,
                isCorrect = isRight,
                isSkipped = isSkip
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(n.pageBackground)
            .testTag("exam_marksheet_screen")
    ) {
        ExamAppBar(
            title = "Marksheet",
            subtitle = exam.title,
            onBack = onClose,
            backTestTag = "marksheet_back_button",
            applyStatusBarPadding = false
        )

        if (sortedAttempts.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sortedAttempts.forEachIndexed { idx, att ->
                    val label = if (idx == 0) {
                        "Latest · ${formatExamMark(att.obtainedMarks)}"
                    } else {
                        "${dateFmt.format(Date(att.attemptedAt))} · ${formatExamMark(att.obtainedMarks)}"
                    }
                    ExamFilterChip(
                        label = label,
                        selected = att.id == activeAttempt.id,
                        onClick = { selectedAttemptId = att.id }
                    )
                }
            }
        }

        if (!hasPerQuestionScript) {
            ExamSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "This earlier attempt saved summary marks only. Retake to record per-question answers.",
                    fontFamily = InterFontFamily,
                    fontSize = 12.5.sp,
                    color = n.textSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        ExamScorecardAndReview(
            exam = exam,
            attempt = activeAttempt,
            reviewRows = reviewRows,
            reviewFilter = reviewFilter,
            onChangeFilter = { reviewFilter = it },
            isExplanationExpandedByDefault = isExplanationExpandedByDefault,
            questionFlags = questionFlags,
            onUpdateQuestionFlagTags = onUpdateQuestionFlagTags,
            onFindBookPassages = onFindBookPassages,
            onOpenBookPassage = onOpenBookPassage
        )
    }
}

@Composable
private fun ScoreMetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = if (palette.isDark) 0.14f else 0.08f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                accent.copy(alpha = if (palette.isDark) 0.22f else 0.13f),
                                accent.copy(alpha = if (palette.isDark) 0.12f else 0.07f)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = value,
                fontFamily = PoppinsFontFamily,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
            Text(
                text = label,
                fontSize = 10.5.sp,
                color = palette.textMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun ExamInstructionNoticeCard(
    instruction: String,
    modifier: Modifier = Modifier
) {
    val theme = LocalCourseTheme.current
    val n = theme.neutrals
    val trimmed = instruction.trim()
    if (trimmed.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = n.cellFill,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Exam instruction",
                tint = theme.accent,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                ExamSmallCapsLabel("Instruction", color = theme.accent)
                Text(
                    text = trimmed,
                    fontFamily = examFontForText(trimmed),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    color = n.bodyOnCell
                )
            }
        }
    }
}

fun formatExamMark(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}
