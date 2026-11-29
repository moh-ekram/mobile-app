package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamCourseLeaderboardEntry
import com.example.data.model.ExamEntity
import com.example.data.model.ExamLeaderboardEntry
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.selectFontForText
import java.util.Locale

enum class ExamCourseSection(val label: String) {
    RUNNING("Running"),
    ARCHIVE("Archive"),
    PARTICIPATED("Participated"),
    ROUTINE("Routine"),
    LEADERBOARD("Leaderboard")
}

@Composable
fun ExamCourseContentScreen(
    course: ExamCourseEntity,
    courseExams: List<ExamEntity>,
    attemptsByExam: Map<String, List<ExamAttemptEntity>>,
    initialSection: ExamCourseSection,
    onLoadCourseLeaderboard: suspend (String) -> Pair<List<ExamCourseLeaderboardEntry>, String?>,
    onLaunchExam: (ExamEntity) -> Unit,
    onOpenMarksheet: (ExamEntity) -> Unit,
    onOpenExamLeaderboard: (ExamEntity) -> Unit,
    onOpenExamDetail: (ExamEntity) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalAppPalette.current
    var activeSection by remember(course.id, initialSection) { mutableStateOf(initialSection) }
    var searchQuery by remember { mutableStateOf("") }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    BackHandler { onBack() }

    val runningExams = remember(courseExams, nowMs) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Running" }
            .sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenBy { it.examDate }.thenBy { it.title })
    }
    val archiveExams = remember(courseExams, nowMs) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Archive" }
            .sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenByDescending { it.examDate }.thenBy { it.title })
    }
    val participatedExams = remember(courseExams, attemptsByExam) {
        courseExams.filter { !attemptsByExam[it.id].isNullOrEmpty() }
            .sortedByDescending { attemptsByExam[it.id]?.maxOfOrNull { a -> a.attemptedAt } ?: 0L }
    }
    val routineExams = remember(courseExams, nowMs) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Upcoming" }
            .sortedWith(compareBy<ExamEntity> { it.examDate.ifBlank { "9999-12-31" } }.thenBy { it.serialNumber }.thenBy { it.title })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("exam_course_content_screen")
    ) {
        IosExamNavBar(
            title = course.title,
            subtitle = activeSection.label,
            onBack = onBack,
            backTestTag = "exam_course_back_button",
            backDescription = "Back to exam courses",
            applyStatusBarPadding = false
        )

        // iOS Segmented Pill Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sectionConfigs = listOf(
                Triple(ExamCourseSection.RUNNING, "Running · ${runningExams.size}", ExamAccent.Running),
                Triple(ExamCourseSection.ARCHIVE, "Archive · ${archiveExams.size}", ExamAccent.Archive),
                Triple(ExamCourseSection.PARTICIPATED, "Done · ${participatedExams.size}", ExamAccent.Participated),
                Triple(ExamCourseSection.ROUTINE, "Routine · ${routineExams.size}", ExamAccent.Routine),
                Triple(ExamCourseSection.LEADERBOARD, "Ranks", ExamAccent.Leaderboard)
            )
            sectionConfigs.forEach { (sec, label, accent) ->
                IosSegmentedPill(
                    label = label,
                    selected = activeSection == sec,
                    accentColor = accent,
                    onClick = { activeSection = sec },
                    testTag = "course_tab_${sec.name.lowercase(Locale.US)}"
                )
            }
        }

        if (activeSection == ExamCourseSection.RUNNING ||
            activeSection == ExamCourseSection.ARCHIVE ||
            activeSection == ExamCourseSection.PARTICIPATED
        ) {
            val listForTab = when (activeSection) {
                ExamCourseSection.RUNNING -> runningExams
                ExamCourseSection.ARCHIVE -> archiveExams
                ExamCourseSection.PARTICIPATED -> participatedExams
                else -> emptyList()
            }
            val filtered = remember(listForTab, searchQuery) {
                if (searchQuery.isBlank()) listForTab
                else listForTab.filter { e ->
                    e.title.contains(searchQuery, ignoreCase = true) ||
                        e.subject.contains(searchQuery, ignoreCase = true) ||
                        e.syllabus.contains(searchQuery, ignoreCase = true)
                }
            }

            if (listForTab.size > 3) {
                SettingsCompactSearchBar(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "Search ${activeSection.label.lowercase(Locale.US)} exams...",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (filtered.isEmpty()) {
                val (emptyIcon, emptyAccent) = when (activeSection) {
                    ExamCourseSection.RUNNING -> Icons.Default.PlayCircle to ExamAccent.Running
                    ExamCourseSection.ARCHIVE -> Icons.Default.Inventory2 to ExamAccent.Archive
                    else -> Icons.AutoMirrored.Filled.FactCheck to ExamAccent.Participated
                }
                CourseSectionEmptyState(
                    icon = emptyIcon,
                    accentColor = emptyAccent,
                    title = when (activeSection) {
                        ExamCourseSection.RUNNING -> "No running exams today"
                        ExamCourseSection.ARCHIVE -> "No archive exams yet"
                        else -> "No participated exams yet"
                    },
                    subtitle = when (activeSection) {
                        ExamCourseSection.RUNNING -> "Upcoming exams unlock on their scheduled Running Date."
                        ExamCourseSection.ARCHIVE -> "Past exams automatically move here the day after their Running Date."
                        else -> "Your completed papers and answer scripts will appear here."
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { exam ->
                        val examAttempts = attemptsByExam[exam.id].orEmpty()
                        val bestAttempt = examAttempts.maxByOrNull { it.obtainedMarks }
                        ExamItemWithGridCard(
                            exam = exam,
                            attemptCount = examAttempts.size,
                            bestAttempt = bestAttempt,
                            onStartOrRetake = { onLaunchExam(exam) },
                            onOpenMarksheet = { onOpenMarksheet(exam) },
                            onOpenLeaderboard = { onOpenExamLeaderboard(exam) },
                            onOpenDetail = { onOpenExamDetail(exam) }
                        )
                    }
                }
            }
        } else if (activeSection == ExamCourseSection.ROUTINE) {
            CourseRoutineView(
                exams = routineExams,
                attemptsByExam = attemptsByExam,
                onLaunchExam = onLaunchExam,
                onOpenDetail = onOpenExamDetail,
                modifier = Modifier.weight(1f)
            )
        } else {
            CourseLeaderboardView(
                course = course,
                onLoadCourseLeaderboard = onLoadCourseLeaderboard,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ExamItemWithGridCard(
    exam: ExamEntity,
    attemptCount: Int,
    bestAttempt: ExamAttemptEntity?,
    onStartOrRetake: () -> Unit,
    onOpenMarksheet: () -> Unit,
    onOpenLeaderboard: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val palette = LocalAppPalette.current
    val category = remember(exam, exam.examDate, exam.status) { ExamCodec.resolveEffectiveCategory(exam) }
    val hasAttempt = attemptCount > 0

    Surface(
        onClick = onOpenDetail,
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        border = BorderStroke(0.55.dp, palette.border.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exam_item_card_${exam.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#${exam.serialNumber.toString().padStart(2, '0')} · ${exam.subject.uppercase(Locale.US)}",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                val badgeColor = when {
                    bestAttempt?.passed == true -> ExamAccent.Correct
                    bestAttempt != null -> ExamAccent.Wrong
                    category == "Running" -> ExamAccent.Running
                    else -> palette.textSecondary
                }
                val badgeText = when {
                    bestAttempt != null -> "${formatExamMark(bestAttempt.obtainedMarks)}/${formatExamMark(bestAttempt.totalMarks)}"
                    exam.examDate.isNotBlank() -> exam.examDate
                    else -> category
                }
                Surface(
                    shape = CircleShape,
                    color = badgeColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = badgeText,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = exam.title,
                    fontFamily = selectFontForText(exam.title),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val infoLine = listOfNotNull(
                    "${exam.questionCount} Qs",
                    "${exam.durationMinutes} min",
                    if (exam.negativeMarkPerWrong > 0.0) "-${formatExamMark(exam.negativeMarkPerWrong)} neg" else null
                ).joinToString(" · ")
                Text(
                    text = infoLine,
                    fontSize = 11.5.sp,
                    color = palette.textMuted
                )
                val topicText = exam.syllabus.ifBlank { exam.description }
                if (topicText.isNotBlank()) {
                    Text(
                        text = topicText,
                        fontFamily = selectFontForText(topicText),
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Minimal 3-Action Colored Icon Bar (zero redundant sublabels)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val startColor = if (hasAttempt) ExamAccent.Running else IndigoPrimary
                IosActionPillButton(
                    label = when {
                        exam.questionCount <= 0 -> "Soon"
                        hasAttempt -> "Retake"
                        else -> "Start"
                    },
                    icon = if (hasAttempt) Icons.Default.Replay else Icons.Default.PlayArrow,
                    iconColor = startColor,
                    enabled = exam.questionCount > 0,
                    emphasized = exam.questionCount > 0,
                    onClick = onStartOrRetake,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_start_${exam.id}"
                )

                IosActionPillButton(
                    label = "Marksheet",
                    icon = Icons.AutoMirrored.Filled.FactCheck,
                    iconColor = ExamAccent.Participated,
                    enabled = true,
                    onClick = onOpenMarksheet,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_marksheet_${exam.id}"
                )

                IosActionPillButton(
                    label = "Ranks",
                    icon = Icons.Default.EmojiEvents,
                    iconColor = ExamAccent.Leaderboard,
                    enabled = true,
                    onClick = onOpenLeaderboard,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_leaderboard_${exam.id}"
                )
            }
        }
    }
}

@Composable
private fun CourseRoutineView(
    exams: List<ExamEntity>,
    attemptsByExam: Map<String, List<ExamAttemptEntity>>,
    onLaunchExam: (ExamEntity) -> Unit,
    onOpenDetail: (ExamEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    if (exams.isEmpty()) {
        CourseSectionEmptyState(
            icon = Icons.Default.CalendarMonth,
            accentColor = ExamAccent.Routine,
            title = "No upcoming exams",
            subtitle = "Exams scheduled ahead appear here until the day before their Running Date.",
            modifier = modifier
        )
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(exams, key = { it.id }) { exam ->
            val category = remember(exam, exam.examDate, exam.status) { ExamCodec.resolveEffectiveCategory(exam) }
            val daysUntil = remember(exam.examDate) { ExamCodec.daysUntilExamDate(exam.examDate) }
            val attempted = !attemptsByExam[exam.id].isNullOrEmpty()
            val statusColor = when (category) {
                "Running" -> ExamAccent.Running
                "Upcoming" -> ExamAccent.Routine
                else -> palette.textMuted
            }
            val timeWindow = listOf(exam.examDate, exam.startTime, exam.endTime)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "Schedule TBA" }

            Surface(
                onClick = { onOpenDetail(exam) },
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(0.55.dp, palette.border.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(statusColor.copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = exam.serialNumber.toString().padStart(2, '0'),
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = timeWindow,
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = exam.title,
                            fontFamily = selectFontForText(exam.title),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        val syllabusText = exam.syllabus.ifBlank { exam.subject }
                        Text(
                            text = "$syllabusText · ${exam.questionCount} Qs · ${exam.durationMinutes}m",
                            fontFamily = selectFontForText(syllabusText),
                            fontSize = 11.5.sp,
                            color = palette.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (category == "Upcoming") {
                        val badgeLabel = when {
                            daysUntil == 1 -> "Tomorrow"
                            daysUntil != null && daysUntil > 1 -> "In ${daysUntil}d"
                            exam.examDate.isNotBlank() -> "Scheduled"
                            else -> "Soon"
                        }
                        Surface(
                            shape = CircleShape,
                            color = ExamAccent.Routine.copy(alpha = 0.13f)
                        ) {
                            Text(
                                text = badgeLabel,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ExamAccent.Routine,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    } else if (exam.questionCount > 0) {
                        Button(
                            onClick = { onLaunchExam(exam) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = if (attempted) "Retake" else "Start",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseLeaderboardView(
    course: ExamCourseEntity,
    onLoadCourseLeaderboard: suspend (String) -> Pair<List<ExamCourseLeaderboardEntry>, String?>,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    var entries by remember(course.id) { mutableStateOf<List<ExamCourseLeaderboardEntry>>(emptyList()) }
    var note by remember(course.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(course.id) { mutableStateOf(true) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(course.id, refreshTick) {
        isLoading = true
        val (loaded, msg) = onLoadCourseLeaderboard(course.id)
        entries = loaded
        note = msg
        isLoading = false
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Course Standings (${entries.size})",
                fontFamily = PoppinsFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            IconButton(
                onClick = { refreshTick++ },
                enabled = !isLoading,
                modifier = Modifier.size(40.dp).minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh leaderboard", tint = IndigoPrimary, modifier = Modifier.size(18.dp))
            }
        }

        if (!note.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(0.55.dp, palette.border.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = note!!,
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        when {
            isLoading -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IndigoPrimary, modifier = Modifier.size(28.dp))
            }
            entries.isEmpty() -> CourseSectionEmptyState(
                icon = Icons.Default.EmojiEvents,
                accentColor = ExamAccent.Leaderboard,
                title = "No rankings yet",
                subtitle = "Participate in exams in this batch to appear on the course leaderboard.",
                modifier = Modifier.weight(1f)
            )
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(entries, key = { _, e -> e.userId }) { idx, item ->
                    val rankColor = when (idx) {
                        0 -> Color(0xFFF59E0B)
                        1 -> Color(0xFF64748B)
                        2 -> Color(0xFFB45309)
                        else -> palette.textMuted
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (item.isCurrentUser) IndigoPrimary.copy(alpha = 0.08f) else palette.surface,
                        border = BorderStroke(
                            if (item.isCurrentUser) 1.dp else 0.55.dp,
                            if (item.isCurrentUser) IndigoPrimary.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(rankColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#${item.rank}",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = rankColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = item.participantName,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.isCurrentUser) {
                                        Surface(shape = CircleShape, color = IndigoPrimary.copy(alpha = 0.14f)) {
                                            Text(
                                                "YOU",
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = IndigoPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${item.examsParticipated} exams · ${item.avgAccuracyPercent}% accuracy",
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                            }
                            Text(
                                text = "${formatExamMark(item.totalObtainedMarks)}/${formatExamMark(item.totalPossibleMarks)}",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndigoPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExamLeaderboardScreen(
    exam: ExamEntity,
    onLoadLeaderboard: suspend (ExamEntity) -> Pair<List<ExamLeaderboardEntry>, String?>,
    onStartExam: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalAppPalette.current
    BackHandler { onClose() }

    var entries by remember(exam.id) { mutableStateOf<List<ExamLeaderboardEntry>>(emptyList()) }
    var note by remember(exam.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(exam.id) { mutableStateOf(true) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(exam.id, refreshTick) {
        isLoading = true
        val (loaded, msg) = onLoadLeaderboard(exam)
        entries = loaded
        note = msg
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("exam_leaderboard_screen")
    ) {
        IosExamNavBar(
            title = "Leaderboard",
            subtitle = exam.title,
            onBack = onClose,
            backTestTag = "exam_leaderboard_back_button",
            trailingContent = {
                Surface(
                    onClick = { refreshTick++ },
                    enabled = !isLoading,
                    shape = CircleShape,
                    color = palette.background,
                    border = BorderStroke(0.5.dp, palette.border.copy(alpha = 0.45f)),
                    modifier = Modifier.size(40.dp).minimumInteractiveComponentSize()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = IndigoPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        )

        if (!note.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(0.55.dp, palette.border.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(text = note!!, fontSize = 11.5.sp, color = palette.textSecondary, modifier = Modifier.padding(12.dp))
            }
        }

        when {
            isLoading -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IndigoPrimary, modifier = Modifier.size(30.dp))
            }
            entries.isEmpty() -> Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                IosIconSquircle(
                    icon = Icons.Default.EmojiEvents,
                    tint = ExamAccent.Routine,
                    size = 58.dp,
                    iconSize = 28.dp,
                    cornerRadius = 16.dp,
                    contentDescription = "Leaderboard"
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text("No participants yet", fontFamily = PoppinsFontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Submit this Running Exam first to claim Rank #1.",
                    fontSize = 12.5.sp,
                    color = palette.textMuted,
                    textAlign = TextAlign.Center
                )
                if (exam.questionCount > 0) {
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onStartExam,
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.height(46.dp)
                    ) {
                        Text("Start Exam", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            else -> LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(entries, key = { _, e -> e.userId }) { idx, entry ->
                    val rankColor = when (idx) {
                        0 -> Color(0xFFF59E0B)
                        1 -> Color(0xFF64748B)
                        2 -> Color(0xFFB45309)
                        else -> palette.textMuted
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (entry.isCurrentUser) IndigoPrimary.copy(alpha = 0.08f) else palette.surface,
                        border = BorderStroke(
                            if (entry.isCurrentUser) 1.dp else 0.55.dp,
                            if (entry.isCurrentUser) IndigoPrimary.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(rankColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = rankColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = entry.participantName,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (entry.isCurrentUser) {
                                        Surface(shape = CircleShape, color = IndigoPrimary.copy(alpha = 0.14f)) {
                                            Text(
                                                "YOU",
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = IndigoPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${entry.correctCount}✓  ${entry.wrongCount}✗ · ${entry.durationSecondsUsed / 60}m ${entry.durationSecondsUsed % 60}s",
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                            }
                            Text(
                                text = "${formatExamMark(entry.obtainedMarks)}/${formatExamMark(entry.totalMarks)}",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (entry.passed) ExamAccent.Correct else IndigoPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseSectionEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    accentColor: Color = IndigoPrimary
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IosIconSquircle(
            icon = icon,
            tint = accentColor,
            size = 58.dp,
            iconSize = 27.dp,
            cornerRadius = 16.dp,
            contentDescription = title
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(title, fontFamily = PoppinsFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(6.dp))
        Text(subtitle, fontSize = 12.5.sp, color = palette.textMuted, textAlign = TextAlign.Center, lineHeight = 19.sp)
    }
}
