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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.example.ui.theme.EmeraldSuccess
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
fun ColoredGridOptionTile(
    label: String,
    icon: ImageVector,
    iconColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    val bgColor = if (emphasized && enabled) {
        iconColor.copy(alpha = 0.08f)
    } else {
        palette.background
    }
    val borderColor = if (emphasized && enabled) {
        iconColor.copy(alpha = 0.35f)
    } else {
        palette.border.copy(alpha = 0.5f)
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier
            .heightIn(min = 66.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (enabled) iconColor.copy(alpha = 0.14f)
                        else palette.border.copy(alpha = 0.25f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (enabled) iconColor else palette.textMuted.copy(alpha = 0.6f),
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (!sublabel.isNullOrBlank()) {
                Text(
                    text = sublabel,
                    fontSize = 9.5.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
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

    BackHandler { onBack() }

    val runningExams = remember(courseExams) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it) == "Running" }
            .sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenBy { it.examDate }.thenBy { it.title })
    }
    val archiveExams = remember(courseExams) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it) == "Archive" }
            .sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenByDescending { it.examDate }.thenBy { it.title })
    }
    val participatedExams = remember(courseExams, attemptsByExam) {
        courseExams.filter { !attemptsByExam[it.id].isNullOrEmpty() }
            .sortedByDescending { attemptsByExam[it.id]?.maxOfOrNull { a -> a.attemptedAt } ?: 0L }
    }
    val routineExams = remember(courseExams) {
        courseExams.sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenBy { it.examDate }.thenBy { it.title })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("exam_course_content_screen")
    ) {
        // Minimal Top Header
        Surface(
            color = palette.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("exam_course_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to exam courses",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.title,
                        fontFamily = selectFontForText(course.title),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${runningExams.size} running · ${archiveExams.size} archive · ${participatedExams.size} done",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        // Course Section Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val sectionLabels = mapOf(
                ExamCourseSection.RUNNING to "Running (${runningExams.size})",
                ExamCourseSection.ARCHIVE to "Archive (${archiveExams.size})",
                ExamCourseSection.PARTICIPATED to "Done (${participatedExams.size})",
                ExamCourseSection.ROUTINE to "Routine (${routineExams.size})",
                ExamCourseSection.LEADERBOARD to "Leaderboard"
            )
            ExamCourseSection.entries.forEach { sec ->
                SettingsCompactFilterPill(
                    label = sectionLabels[sec] ?: sec.label,
                    selected = activeSection == sec,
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
                CourseSectionEmptyState(
                    icon = when (activeSection) {
                        ExamCourseSection.RUNNING -> Icons.Default.PlayCircle
                        ExamCourseSection.ARCHIVE -> Icons.Default.Inventory2
                        else -> Icons.Default.FactCheck
                    },
                    title = when (activeSection) {
                        ExamCourseSection.RUNNING -> "No running exams right now"
                        ExamCourseSection.ARCHIVE -> "No archive exams yet"
                        else -> "No participated exams yet"
                    },
                    subtitle = when (activeSection) {
                        ExamCourseSection.RUNNING -> "Check the Routine tab for upcoming schedules or refresh active exams."
                        ExamCourseSection.ARCHIVE -> "Completed or past exams marked as Archive will appear here for anytime practice."
                        else -> "Once you attempt an exam in this batch, your scorecards and marksheets will appear here."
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
    val category = remember(exam) { ExamCodec.resolveEffectiveCategory(exam) }
    val hasAttempt = attemptCount > 0

    Surface(
        onClick = onOpenDetail,
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exam_item_card_${exam.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append("#${exam.serialNumber.toString().padStart(2, '0')}  ·  ")
                        append(exam.subject.uppercase(Locale.US))
                        if (exam.examDate.isNotBlank()) append("  ·  ${exam.examDate}")
                    },
                    fontFamily = PoppinsFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                val badgeColor = when {
                    bestAttempt?.passed == true -> EmeraldSuccess
                    category == "Running" -> IndigoPrimary
                    else -> palette.textSecondary
                }
                Text(
                    text = if (bestAttempt != null) {
                        "${formatExamMark(bestAttempt.obtainedMarks)}/${formatExamMark(bestAttempt.totalMarks)}"
                    } else {
                        category
                    },
                    fontFamily = PoppinsFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = exam.title,
                    fontFamily = selectFontForText(exam.title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val infoLine = listOfNotNull(
                    "${exam.questionCount} Qs",
                    "${exam.durationMinutes} min",
                    if (exam.negativeMarkPerWrong > 0.0) "-${formatExamMark(exam.negativeMarkPerWrong)}" else null,
                    if (attemptCount > 0) "${attemptCount}x taken" else null
                ).joinToString("  ·  ")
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
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 3-Button Colored-Icon Grid for each Exam: Start/Retake | Marksheet | Leaderboard
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val startColor = if (hasAttempt) EmeraldSuccess else IndigoPrimary
                ColoredGridOptionTile(
                    label = when {
                        exam.questionCount <= 0 -> "No Qs"
                        hasAttempt -> "Retake"
                        else -> "Start"
                    },
                    sublabel = if (exam.questionCount > 0) "${exam.durationMinutes}m" else "Soon",
                    icon = if (hasAttempt) Icons.Default.Replay else Icons.Default.PlayArrow,
                    iconColor = startColor,
                    enabled = exam.questionCount > 0,
                    emphasized = exam.questionCount > 0,
                    onClick = onStartOrRetake,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_start_${exam.id}"
                )

                ColoredGridOptionTile(
                    label = "Marksheet",
                    sublabel = if (hasAttempt) "${attemptCount} script" else "Unattempted",
                    icon = Icons.Default.FactCheck,
                    iconColor = Color(0xFF0284C7),
                    enabled = true,
                    onClick = onOpenMarksheet,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_marksheet_${exam.id}"
                )

                ColoredGridOptionTile(
                    label = "Leaderboard",
                    sublabel = "Ranks",
                    icon = Icons.Default.EmojiEvents,
                    iconColor = Color(0xFFD97706),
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
            title = "No exam routine published",
            subtitle = "Upcoming and scheduled exams published by Admin will appear here.",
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
            val category = remember(exam) { ExamCodec.resolveEffectiveCategory(exam) }
            val attempted = !attemptsByExam[exam.id].isNullOrEmpty()
            val statusColor = when (category) {
                "Running" -> EmeraldSuccess
                "Upcoming" -> Color(0xFFD97706)
                else -> palette.textMuted
            }
            val timeWindow = listOf(exam.examDate, exam.startTime, exam.endTime)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "Flexible schedule" }

            Surface(
                onClick = { onOpenDetail(exam) },
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.5f)),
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
                            .clip(RoundedCornerShape(10.dp))
                            .background(statusColor.copy(alpha = 0.12f)),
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = category.uppercase(Locale.US),
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor
                            )
                            Text(
                                text = "·  $timeWindow",
                                fontSize = 10.5.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = exam.title,
                            fontFamily = selectFontForText(exam.title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        val syllabusText = exam.syllabus.ifBlank { exam.subject }
                        Text(
                            text = "$syllabusText · ${exam.questionCount} Qs · ${exam.durationMinutes}m",
                            fontFamily = selectFontForText(syllabusText),
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (category == "Upcoming") {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFD97706).copy(alpha = 0.12f),
                            border = BorderStroke(0.6.dp, Color(0xFFD97706).copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = if (exam.examDate.isNotBlank()) "Scheduled" else "Soon",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFD97706),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    } else if (exam.questionCount > 0) {
                        TextButton(
                            onClick = { onLaunchExam(exam) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (attempted) "Retake" else "Start",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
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
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh leaderboard", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
            }
        }

        if (!note.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = note!!,
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        when {
            isLoading -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IndigoPrimary, modifier = Modifier.size(28.dp))
            }
            entries.isEmpty() -> CourseSectionEmptyState(
                icon = Icons.Default.EmojiEvents,
                title = "No course rankings yet",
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
                        0 -> Color(0xFFD97706)
                        1 -> Color(0xFF64748B)
                        2 -> Color(0xFFB45309)
                        else -> palette.textMuted
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (item.isCurrentUser) IndigoPrimary.copy(alpha = 0.08f) else palette.surface,
                        border = BorderStroke(
                            if (item.isCurrentUser) 1.2.dp else 0.7.dp,
                            if (item.isCurrentUser) IndigoPrimary.copy(alpha = 0.5f) else palette.border.copy(alpha = 0.5f)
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
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(rankColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#${item.rank}",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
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
                                        Text("YOU", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = IndigoPrimary)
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
                IconButton(onClick = onClose, modifier = Modifier.testTag("exam_leaderboard_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Running Exam Leaderboard",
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
                IconButton(onClick = { refreshTick++ }, enabled = !isLoading) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = palette.textSecondary)
                }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.5f))

        if (!note.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surface,
                border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(text = note!!, fontSize = 11.5.sp, color = palette.textSecondary, modifier = Modifier.padding(10.dp))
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
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.EmojiEvents, contentDescription = "Leaderboard", tint = Color(0xFFD97706), modifier = Modifier.size(44.dp))
                Spacer(modifier = Modifier.height(12.dp))
                Text("No participants yet", fontFamily = PoppinsFontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Be the first Running Exam taker to submit and claim Rank #1.",
                    fontSize = 12.5.sp,
                    color = palette.textMuted,
                    textAlign = TextAlign.Center
                )
                if (exam.questionCount > 0) {
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onStartExam,
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp)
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
                        0 -> Color(0xFFD97706)
                        1 -> Color(0xFF64748B)
                        2 -> Color(0xFFB45309)
                        else -> palette.textMuted
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (entry.isCurrentUser) IndigoPrimary.copy(alpha = 0.08f) else palette.surface,
                        border = BorderStroke(
                            if (entry.isCurrentUser) 1.2.dp else 0.7.dp,
                            if (entry.isCurrentUser) IndigoPrimary.copy(alpha = 0.5f) else palette.border.copy(alpha = 0.5f)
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
                                    .clip(CircleShape)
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
                                        Text("YOU", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = IndigoPrimary)
                                    }
                                }
                                Text(
                                    text = "${entry.correctCount}✓  ${entry.wrongCount}✗  ·  ${entry.durationSecondsUsed / 60}m ${entry.durationSecondsUsed % 60}s",
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                            }
                            Text(
                                text = "${formatExamMark(entry.obtainedMarks)}/${formatExamMark(entry.totalMarks)}",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (entry.passed) EmeraldSuccess else IndigoPrimary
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
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surface,
            border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
            modifier = Modifier.size(56.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = title, tint = palette.textMuted, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(title, fontFamily = PoppinsFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(6.dp))
        Text(subtitle, fontSize = 12.5.sp, color = palette.textMuted, textAlign = TextAlign.Center, lineHeight = 19.sp)
    }
}
