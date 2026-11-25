package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
    val totalSeconds = remember(exam.id, exam.durationMinutes) { max(60, exam.durationMinutes * 60) }
    var remainingSeconds by remember(exam.id) { mutableIntStateOf(totalSeconds) }
    var currentIndex by remember(exam.id) { mutableIntStateOf(0) }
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
                currentIndex = 0
                remainingSeconds = totalSeconds
                submittedAttempt = null
                reviewRows = emptyList()
                reviewFilter = "all"
            },
            onExit = onExit
        )
        return
    }

    val currentQuestion = questions.getOrNull(currentIndex)
    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60
    val timerLabel = String.format(Locale.US, "%02d:%02d", mins, secs)
    val isUrgentTime = remainingSeconds <= 120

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
                        text = "Question ${currentIndex + 1} of ${questions.size}  ·  ${selectedAnswers.size} answered",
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

        // Razor-thin Minimal Progress Indicator
        LinearProgressIndicator(
            progress = { if (questions.isEmpty()) 0f else (currentIndex + 1).toFloat() / questions.size.toFloat() },
            color = IndigoPrimary,
            trackColor = palette.border.copy(alpha = 0.35f),
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
        )

        if (currentQuestion != null) {
            val options = remember(currentQuestion.id) {
                listOf(
                    "A" to currentQuestion.opt1,
                    "B" to currentQuestion.opt2,
                    "C" to currentQuestion.opt3,
                    "D" to currentQuestion.opt4,
                    "E" to currentQuestion.opt5
                ).filter { it.second.isNotBlank() }
            }
            val selectedOpt = selectedAnswers[currentQuestion.id]

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = currentQuestion.subject.ifBlank { exam.subject }.uppercase(Locale.US),
                        fontFamily = PoppinsFontFamily,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                        color = palette.textMuted
                    )
                    Text(
                        text = buildString {
                            append("+${formatExamMark(currentQuestion.marks)}")
                            if (exam.negativeMarkPerWrong > 0.0) {
                                append("  /  -${formatExamMark(exam.negativeMarkPerWrong)}")
                            }
                        },
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textMuted
                    )
                }

                if (!currentQuestion.stem.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surface,
                        border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "PASSAGE",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                                color = palette.textMuted
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = currentQuestion.stem,
                                fontFamily = selectFontForText(currentQuestion.stem),
                                fontSize = 13.5.sp,
                                lineHeight = 21.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }

                Text(
                    text = "${currentIndex + 1}. ${currentQuestion.question}",
                    fontFamily = selectFontForText(currentQuestion.question),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 26.sp,
                    color = palette.textPrimary
                )

                Spacer(modifier = Modifier.height(4.dp))

                options.forEach { (letter, optText) ->
                    val isChosen = selectedOpt == optText
                    Surface(
                        onClick = {
                            if (isChosen) {
                                selectedAnswers.remove(currentQuestion.id)
                            } else {
                                selectedAnswers[currentQuestion.id] = optText
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isChosen) IndigoPrimary.copy(alpha = 0.08f) else palette.surface,
                        border = BorderStroke(
                            width = if (isChosen) 1.4.dp else 0.7.dp,
                            color = if (isChosen) IndigoPrimary else palette.border.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("exam_option_$letter")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(if (isChosen) IndigoPrimary else palette.background),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = letter,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isChosen) Color.White else palette.textSecondary
                                )
                            }
                            Text(
                                text = optText,
                                fontFamily = selectFontForText(optText),
                                fontSize = 14.5.sp,
                                lineHeight = 21.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Minimal Bottom Controls Bar: Monochrome Prev & Palette, Indigo Next / Emerald Submit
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { if (currentIndex > 0) currentIndex-- },
                    enabled = currentIndex > 0,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.8.dp, palette.border),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier
                        .height(46.dp)
                        .testTag("exam_prev_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Previous",
                        tint = if (currentIndex > 0) palette.textPrimary else palette.textMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "Prev",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        color = if (currentIndex > 0) palette.textPrimary else palette.textMuted.copy(alpha = 0.45f)
                    )
                }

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
                        "${selectedAnswers.size}/${questions.size}",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (currentIndex < questions.lastIndex) {
                    Button(
                        onClick = { currentIndex++ },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        modifier = Modifier
                            .height(46.dp)
                            .testTag("exam_next_button")
                    ) {
                        Text("Next", fontFamily = PoppinsFontFamily, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next", modifier = Modifier.size(16.dp))
                    }
                } else {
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
                    Text("${selectedAnswers.size}/${questions.size} answered", fontSize = 12.sp, color = palette.textMuted)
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
                                val isCurrent = qIdx == currentIndex
                                Surface(
                                    onClick = {
                                        currentIndex = qIdx
                                        showPaletteSheet = false
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = when {
                                        isCurrent -> IndigoPrimary
                                        answered -> EmeraldSuccess.copy(alpha = 0.16f)
                                        else -> palette.background
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            isCurrent -> IndigoPrimary
                                            answered -> EmeraldSuccess
                                            else -> palette.border.copy(alpha = 0.6f)
                                        }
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
                                            color = when {
                                                isCurrent -> Color.White
                                                answered -> EmeraldSuccess
                                                else -> palette.textPrimary
                                            }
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
            val statusColor = when {
                row.isCorrect -> EmeraldSuccess
                row.isSkipped -> palette.textMuted
                else -> Color(0xFFDC2626)
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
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
                            text = "Q${row.index + 1}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndigoPrimary
                        )
                        Text(
                            text = when {
                                row.isCorrect -> "Correct"
                                row.isSkipped -> "Skipped"
                                else -> "Wrong"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                    }
                    Text(
                        text = row.question.question,
                        fontFamily = selectFontForText(row.question.question),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    if (!row.isSkipped && !row.isCorrect) {
                        Text(
                            text = "Your answer: ${row.chosenOption.orEmpty()}",
                            fontFamily = selectFontForText(row.chosenOption.orEmpty()),
                            fontSize = 12.sp,
                            color = Color(0xFFDC2626)
                        )
                    }
                    Text(
                        text = "Correct answer: ${row.question.answer}",
                        fontFamily = selectFontForText(row.question.answer),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldSuccess
                    )
                    if (!row.question.explanation.isNullOrBlank()) {
                        Text(
                            text = row.question.explanation,
                            fontFamily = selectFontForText(row.question.explanation),
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = palette.textSecondary
                        )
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
