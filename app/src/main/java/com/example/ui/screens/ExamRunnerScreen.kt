package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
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

@Composable
fun ExamRunnerScreen(
    exam: ExamEntity,
    questions: List<ExamQuestionEntity>,
    onCompleteAttempt: (ExamAttemptEntity) -> Unit,
    onExit: () -> Unit
) {
    val palette = LocalAppPalette.current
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
    var reviewFilter by remember { mutableStateOf("all") } // all, wrong, skipped, correct

    fun finalizeSubmission() {
        if (submittedAttempt != null) return
        var correct = 0
        var wrong = 0
        var skipped = 0
        var obtained = 0.0
        var totalMarks = 0.0
        val rows = mutableListOf<ExamReviewRow>()

        questions.forEachIndexed { idx, q ->
            val qMark = if (q.marks > 0.0) q.marks else exam.marksPerQuestion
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

    // Live countdown timer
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
        ExamScorecardAndReview(
            exam = exam,
            attempt = attempt,
            reviewRows = reviewRows,
            reviewFilter = reviewFilter,
            onChangeFilter = { reviewFilter = it },
            onRetake = {
                selectedAnswers.clear()
                remainingSeconds = totalSeconds
                submittedAttempt = null
                reviewRows = emptyList()
                reviewFilter = "all"
                coroutineScope.launch { listState.scrollToItem(0) }
            },
            onExit = onExit
        )
        return
    }

    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60
    val timerLabel = String.format(Locale.US, "%02d:%02d", mins, secs)
    val isUrgentTime = remainingSeconds <= 120
    val answeredCount = selectedAnswers.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("exam_runner_screen")
    ) {
        // Cool Minimal Top Exam Bar
        Surface(
            color = palette.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { showExitConfirm = true },
                    modifier = Modifier.testTag("exam_runner_exit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Exit exam",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = exam.title,
                        fontFamily = selectFontForText(exam.title),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${questions.size} Questions  ·  $answeredCount answered",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isUrgentTime) Color(0xFFDC2626).copy(alpha = 0.1f) else palette.background,
                    border = BorderStroke(
                        0.7.dp,
                        if (isUrgentTime) Color(0xFFDC2626).copy(alpha = 0.4f) else palette.border.copy(alpha = 0.6f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Time remaining",
                            tint = if (isUrgentTime) Color(0xFFDC2626) else palette.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = timerLabel,
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isUrgentTime) Color(0xFFDC2626) else palette.textPrimary
                        )
                    }
                }
            }
        }

        // Razor-thin Minimal Answered Progress Indicator
        LinearProgressIndicator(
            progress = { if (questions.isEmpty()) 0f else answeredCount.toFloat() / questions.size.toFloat() },
            color = IndigoPrimary,
            trackColor = palette.border.copy(alpha = 0.35f),
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
        )

        // Serial Question Paper List (one question below another)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(questions, key = { _, q -> q.id }) { qIdx, q ->
                val options = remember(q.id) {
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

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(
                        width = if (isAnswered) 1.dp else 0.7.dp,
                        color = if (isAnswered) IndigoPrimary.copy(alpha = 0.4f) else palette.border.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exam_question_card_${qIdx + 1}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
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
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isAnswered) IndigoPrimary else palette.background
                                ) {
                                    Text(
                                        text = "Q${qIdx + 1}",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isAnswered) Color.White else palette.textPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    text = q.subject.ifBlank { exam.subject }.uppercase(Locale.US),
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = buildString {
                                    append("+${formatExamMark(q.marks)}")
                                    if (exam.negativeMarkPerWrong > 0.0) {
                                        append(" / -${formatExamMark(exam.negativeMarkPerWrong)}")
                                    }
                                },
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textMuted
                            )
                        }

                        if (!q.stem.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.background,
                                border = BorderStroke(0.6.dp, palette.border.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "PASSAGE",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp,
                                        color = palette.textMuted
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = q.stem,
                                        fontFamily = selectFontForText(q.stem),
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }

                        Text(
                            text = "${qIdx + 1}. ${q.question}",
                            fontFamily = selectFontForText(q.question),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 23.sp,
                            color = palette.textPrimary
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { (letter, optText) ->
                                val isChosen = selectedOpt == optText
                                Surface(
                                    onClick = {
                                        if (isChosen) {
                                            selectedAnswers.remove(q.id)
                                        } else {
                                            selectedAnswers[q.id] = optText
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isChosen) IndigoPrimary.copy(alpha = 0.09f) else palette.background,
                                    border = BorderStroke(
                                        width = if (isChosen) 1.4.dp else 0.7.dp,
                                        color = if (isChosen) IndigoPrimary else palette.border.copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("exam_q${qIdx + 1}_option_$letter")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (isChosen) IndigoPrimary else palette.surface),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = letter,
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isChosen) Color.White else palette.textSecondary
                                            )
                                        }
                                        Text(
                                            text = optText,
                                            fontFamily = selectFontForText(optText),
                                            fontSize = 14.sp,
                                            lineHeight = 20.sp,
                                            color = palette.textPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (questions.isNotEmpty()) {
                item(key = "bottom_submit_footer") {
                    Button(
                        onClick = { showSubmitConfirm = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = Color.White),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Finish & Submit ($answeredCount/${questions.size} answered)",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Minimal Bottom Controls Bar: Palette Jump, Next Skipped, & Submit
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.5f))
        Surface(
            color = palette.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showPaletteSheet = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.8.dp, palette.border),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .height(46.dp)
                        .testTag("exam_palette_button")
                ) {
                    Icon(
                        Icons.Default.GridView,
                        contentDescription = "Question palette",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "$answeredCount/${questions.size}",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                }

                val remainingUnanswered = questions.size - answeredCount
                if (remainingUnanswered > 0) {
                    OutlinedButton(
                        onClick = {
                            val firstVisible = listState.firstVisibleItemIndex
                            val nextIdx = (firstVisible until questions.size)
                                .firstOrNull { !selectedAnswers.containsKey(questions[it].id) }
                                ?: questions.indexOfFirst { !selectedAnswers.containsKey(it.id) }
                            if (nextIdx >= 0) {
                                coroutineScope.launch { listState.animateScrollToItem(nextIdx) }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.8.dp, palette.border),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(46.dp)
                    ) {
                        Text(
                            text = "$remainingUnanswered Left",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = palette.textSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = { showSubmitConfirm = true },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    modifier = Modifier
                        .height(46.dp)
                        .testTag("exam_submit_button")
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Submit exam", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Submit", fontFamily = PoppinsFontFamily, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showPaletteSheet) {
        AlertDialog(
            onDismissRequest = { showPaletteSheet = false },
            containerColor = palette.surface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Question Palette", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text("$answeredCount/${questions.size} answered", fontSize = 12.sp, color = palette.textMuted)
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
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (answered) EmeraldSuccess.copy(alpha = 0.16f) else palette.background,
                                    border = BorderStroke(
                                        1.dp,
                                        if (answered) EmeraldSuccess else palette.border.copy(alpha = 0.6f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${qIdx + 1}",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (answered) EmeraldSuccess else palette.textPrimary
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
                Button(
                    onClick = {
                        showPaletteSheet = false
                        showSubmitConfirm = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Submit Exam", fontSize = 12.sp, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPaletteSheet = false }) {
                    Text("Close", color = palette.textMuted)
                }
            }
        )
    }

    if (showSubmitConfirm) {
        val unanswered = questions.size - selectedAnswers.size
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            containerColor = palette.surface,
            title = { Text("Submit Exam?", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
            text = {
                Text(
                    text = if (unanswered > 0) {
                        "You answered ${selectedAnswers.size} of ${questions.size} questions ($unanswered skipped). Submit now to view your score?"
                    } else {
                        "All ${questions.size} questions answered. Submit now to calculate your score?"
                    },
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSubmitConfirm = false
                        finalizeSubmission()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Submit Now", color = Color.White, fontSize = 12.5.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirm = false }) {
                    Text("Continue Exam", color = palette.textMuted)
                }
            }
        )
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            containerColor = palette.surface,
            title = { Text("Leave Exam?", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
            text = {
                Text(
                    text = "Your current exam attempt has not been submitted yet. Exit without saving?",
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExitConfirm = false
                        onExit()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Exit", color = Color.White, fontSize = 12.5.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text("Stay", color = palette.textMuted)
                }
            }
        )
    }
}

@Composable
private fun ExamScorecardAndReview(
    exam: ExamEntity,
    attempt: ExamAttemptEntity,
    reviewRows: List<ExamReviewRow>,
    reviewFilter: String,
    onChangeFilter: (String) -> Unit,
    onRetake: () -> Unit,
    onExit: () -> Unit,
    applyTopInsets: Boolean = true
) {
    val palette = LocalAppPalette.current
    val accuracy = if (attempt.answeredCount > 0) (attempt.correctCount * 100 / attempt.answeredCount) else 0
    val filteredRows = remember(reviewRows, reviewFilter) {
        when (reviewFilter) {
            "wrong" -> reviewRows.filter { !it.isSkipped && !it.isCorrect }
            "skipped" -> reviewRows.filter { it.isSkipped }
            "correct" -> reviewRows.filter { it.isCorrect }
            else -> reviewRows
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("exam_result_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (applyTopInsets) Modifier.statusBarsPadding() else Modifier)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = exam.title,
                                fontFamily = selectFontForText(exam.title),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Finished in ${attempt.durationSecondsUsed / 60}m ${attempt.durationSecondsUsed % 60}s",
                                fontSize = 12.sp,
                                color = palette.textMuted
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (attempt.passed) EmeraldSuccess.copy(alpha = 0.12f) else palette.background,
                            border = BorderStroke(
                                0.7.dp,
                                if (attempt.passed) EmeraldSuccess.copy(alpha = 0.35f) else palette.border
                            )
                        ) {
                            Text(
                                text = if (attempt.passed) "PASSED" else "COMPLETED",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.5.sp,
                                color = if (attempt.passed) EmeraldSuccess else palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Clean Centered Hero Score
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "${formatExamMark(attempt.obtainedMarks)} / ${formatExamMark(attempt.totalMarks)}",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "$accuracy% accuracy",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = if (attempt.passed) EmeraldSuccess else palette.textMuted,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        ScoreMetricTile(
                            label = "Correct",
                            value = "${attempt.correctCount}",
                            accent = EmeraldSuccess,
                            modifier = Modifier.weight(1f)
                        )
                        ScoreMetricTile(
                            label = "Wrong",
                            value = "${attempt.wrongCount}",
                            accent = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        ScoreMetricTile(
                            label = "Skipped",
                            value = "${attempt.skippedCount}",
                            accent = palette.textMuted,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (exam.negativeMarkPerWrong > 0.0 && attempt.wrongCount > 0) {
                        val penalty = attempt.wrongCount * exam.negativeMarkPerWrong
                        Text(
                            text = "Negative marking: -${formatExamMark(penalty)} (${attempt.wrongCount} × ${formatExamMark(exam.negativeMarkPerWrong)})",
                            fontSize = 11.5.sp,
                            color = palette.textMuted
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRetake,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.8.dp, palette.border),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("exam_retake_button")
                        ) {
                            Text("Retake", fontFamily = PoppinsFontFamily, fontSize = 13.sp, color = palette.textPrimary, fontWeight = FontWeight.Medium)
                        }
                        Button(
                            onClick = onExit,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("exam_done_button")
                        ) {
                            Text("Done", fontFamily = PoppinsFontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsCompactFilterPill("All (${reviewRows.size})", reviewFilter == "all") { onChangeFilter("all") }
                SettingsCompactFilterPill("Wrong (${attempt.wrongCount})", reviewFilter == "wrong") { onChangeFilter("wrong") }
                SettingsCompactFilterPill("Skipped (${attempt.skippedCount})", reviewFilter == "skipped") { onChangeFilter("skipped") }
                SettingsCompactFilterPill("Correct (${attempt.correctCount})", reviewFilter == "correct") { onChangeFilter("correct") }
            }
        }

        itemsIndexed(filteredRows, key = { _, row -> row.question.id }) { _, row ->
            val correctColor = EmeraldSuccess
            val wrongColor = Color(0xFFDC2626)
            val skippedColor = Color(0xFFD97706)
            val statusColor = when {
                row.isCorrect -> correctColor
                row.isSkipped -> skippedColor
                else -> wrongColor
            }
            val options = remember(row.question.id) {
                listOf(
                    "A" to row.question.opt1,
                    "B" to row.question.opt2,
                    "C" to row.question.opt3,
                    "D" to row.question.opt4,
                    "E" to row.question.opt5
                ).filter { it.second.isNotBlank() }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(0.9.dp, statusColor.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("marksheet_question_card_${row.index + 1}")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    // Header matching Question Paper card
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
                                shape = RoundedCornerShape(6.dp),
                                color = statusColor.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "Q${row.index + 1}",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = row.question.subject.ifBlank { exam.subject }.uppercase(Locale.US),
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusColor.copy(alpha = 0.12f),
                            border = BorderStroke(0.6.dp, statusColor.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = when {
                                    row.isCorrect -> "Correct"
                                    row.isSkipped -> "Skipped"
                                    else -> "Wrong"
                                },
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (!row.question.stem.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.background,
                            border = BorderStroke(0.6.dp, palette.border.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "PASSAGE",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp,
                                    color = palette.textMuted
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = row.question.stem,
                                    fontFamily = selectFontForText(row.question.stem),
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }

                    Text(
                        text = "${row.index + 1}. ${row.question.question}",
                        fontFamily = selectFontForText(row.question.question),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 23.sp,
                        color = palette.textPrimary
                    )

                    // Question Paper Option List with Green (Correct) / Red (Wrong) / Amber (Skipped) highlighting
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { (letter, optText) ->
                            val isAnswerOption = optText.trim().equals(row.question.answer.trim(), ignoreCase = true)
                            val isChosenOption = !row.chosenOption.isNullOrBlank() &&
                                optText.trim().equals(row.chosenOption.trim(), ignoreCase = true)

                            val optionAccent: Color? = when {
                                row.isCorrect && (isChosenOption || isAnswerOption) -> correctColor
                                !row.isSkipped && !row.isCorrect && isChosenOption -> wrongColor
                                !row.isSkipped && !row.isCorrect && isAnswerOption -> correctColor
                                row.isSkipped && isAnswerOption -> skippedColor
                                else -> null
                            }
                            val optionTag: String? = when {
                                row.isCorrect && (isChosenOption || isAnswerOption) -> "Correct"
                                !row.isSkipped && !row.isCorrect && isChosenOption -> "Your Pick"
                                !row.isSkipped && !row.isCorrect && isAnswerOption -> "Correct"
                                row.isSkipped && isAnswerOption -> "Skipped · Answer"
                                else -> null
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (optionAccent != null) optionAccent.copy(alpha = 0.11f) else palette.background,
                                border = BorderStroke(
                                    width = if (optionAccent != null) 1.3.dp else 0.7.dp,
                                    color = optionAccent ?: palette.border.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 46.dp)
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
                                            .size(26.dp)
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
                                    if (optionTag != null && optionAccent != null) {
                                        Text(
                                            text = optionTag,
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = optionAccent
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Explanation directly below the question options
                    if (!row.question.explanation.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.background,
                            border = BorderStroke(0.6.dp, IndigoPrimary.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lightbulb,
                                        contentDescription = "Explanation",
                                        tint = IndigoPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "EXPLANATION",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.7.sp,
                                        color = IndigoPrimary
                                    )
                                }
                                Text(
                                    text = row.question.explanation,
                                    fontFamily = selectFontForText(row.question.explanation),
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen Marksheet viewer opened from any exam card's "Marksheet" button.
 * Reconstructs the user's attempted answer script (chosen option vs correct answer + explanation)
 * and lets them switch across multiple past attempts if present.
 */
@Composable
fun ExamMarksheetScreen(
    exam: ExamEntity,
    questions: List<ExamQuestionEntity>,
    attempts: List<ExamAttemptEntity>,
    onRetakeExam: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalAppPalette.current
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
                .background(palette.background)
                .statusBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "No attempts recorded yet for this exam.",
                fontSize = 14.sp,
                color = palette.textSecondary
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onRetakeExam,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Start Exam", fontFamily = PoppinsFontFamily)
            }
            TextButton(onClick = onClose) {
                Text("Back", color = palette.textMuted)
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
            .background(palette.background)
            .testTag("exam_marksheet_screen")
    ) {
        Surface(
            color = palette.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("marksheet_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Marksheet & Answer Script",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = exam.title,
                        fontFamily = selectFontForText(exam.title),
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.5f))

        if (sortedAttempts.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sortedAttempts.forEachIndexed { idx, att ->
                    val label = if (idx == 0) {
                        "Latest · ${formatExamMark(att.obtainedMarks)}"
                    } else {
                        "${dateFmt.format(Date(att.attemptedAt))} · ${formatExamMark(att.obtainedMarks)}"
                    }
                    SettingsCompactFilterPill(
                        label = label,
                        selected = att.id == activeAttempt.id,
                        onClick = { selectedAttemptId = att.id }
                    )
                }
            }
        }

        if (!hasPerQuestionScript) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "This earlier attempt recorded summary scores only. Retaking the exam saves every chosen option for full answer-script review.",
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        ExamScorecardAndReview(
            exam = exam,
            attempt = activeAttempt,
            reviewRows = reviewRows,
            reviewFilter = reviewFilter,
            onChangeFilter = { reviewFilter = it },
            onRetake = onRetakeExam,
            onExit = onClose,
            applyTopInsets = false
        )
    }
}

@Composable
private fun ScoreMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.background,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontFamily = PoppinsFontFamily,
                fontSize = 13.5.sp,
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

fun formatExamMark(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}
