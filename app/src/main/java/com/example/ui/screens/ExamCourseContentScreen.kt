package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.*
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
import com.example.data.model.ExamQuestionReviewFilter
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.LocalCourseTheme
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.examFontForText
import com.example.ui.theme.selectFontForText
import java.text.SimpleDateFormat
import java.util.Date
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
    onOpenCourseQuestionReview: (ExamQuestionReviewFilter) -> Unit = {},
    onBack: () -> Unit
) {
    val theme = LocalCourseTheme.current
    var activeSection by remember(course.id, initialSection) { mutableStateOf(initialSection) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchExpanded by remember { mutableStateOf(false) }
    var selectedSyllabusExam by remember { mutableStateOf<ExamEntity?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    BackHandler { onBack() }

    val runningExams = remember(courseExams, attemptsByExam, nowMs) {
        courseExams.filter {
            ExamCodec.resolveEffectiveCategory(it, nowMs) == "Running" &&
                attemptsByExam[it.id].isNullOrEmpty()
        }.sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenBy { it.examDate }.thenBy { it.title })
    }
    val archiveExams = remember(courseExams, nowMs) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Archive" }
            .sortedWith(compareBy<ExamEntity> { it.serialNumber }.thenByDescending { it.examDate }.thenBy { it.title })
    }
    val participatedExams = remember(courseExams, attemptsByExam) {
        courseExams.filter { exam ->
            attemptsByExam[exam.id]?.any { it.isRunningAttempt } == true
        }.sortedByDescending { exam ->
            attemptsByExam[exam.id]
                ?.filter { it.isRunningAttempt }
                ?.maxOfOrNull { it.attemptedAt } ?: 0L
        }
    }
    val routineExams = remember(courseExams, nowMs) {
        courseExams.filter { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Upcoming" }
            .sortedWith(compareBy<ExamEntity> { it.examDate.ifBlank { "9999-12-31" } }.thenBy { it.serialNumber }.thenBy { it.title })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.neutrals.pageBackground)
            .testTag("exam_course_content_screen")
    ) {
        ExamAppBar(
            title = course.title,
            subtitle = activeSection.label,
            onBack = onBack,
            backTestTag = "exam_course_back_button",
            backDescription = "Back to exam courses",
            applyStatusBarPadding = false,
            trailingContent = if (activeSection != ExamCourseSection.LEADERBOARD) {
                {
                    IconButton(
                        onClick = {
                            if (isSearchExpanded) {
                                searchQuery = ""
                                isSearchExpanded = false
                            } else {
                                isSearchExpanded = true
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("exam_course_search_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (isSearchExpanded) Icons.Outlined.Close else Icons.Outlined.Search,
                            contentDescription = if (isSearchExpanded) "Close search" else "Search exams",
                            tint = theme.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else null
        )

        val tabs = listOf(
            ExamCourseSection.RUNNING to "Running · ${runningExams.size}",
            ExamCourseSection.ARCHIVE to "Archive · ${archiveExams.size}",
            ExamCourseSection.PARTICIPATED to "Done · ${participatedExams.size}",
            ExamCourseSection.ROUTINE to "Routine · ${routineExams.size}",
            ExamCourseSection.LEADERBOARD to "Ranks"
        )
        ExamUnderlineTabs(
            tabs = tabs,
            selected = activeSection,
            onSelect = { activeSection = it },
            testTagFor = { "course_tab_${it.name.lowercase(Locale.US)}" }
        )

        // Horizontal status filter chips (All, Correct, Wrong, Skipped, Flagged)
        ExamQuestionFilterChipRow(
            selectedFilter = null,
            onSelectFilter = onOpenCourseQuestionReview,
            modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
            testTagPrefix = "course_review_chip"
        )

        if (isSearchExpanded && activeSection != ExamCourseSection.LEADERBOARD) {
            ExamSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search ${activeSection.label.lowercase(Locale.US)} exams...",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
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

            if (filtered.isEmpty()) {
                val emptyIcon = when (activeSection) {
                    ExamCourseSection.RUNNING -> Icons.Outlined.PlayCircle
                    ExamCourseSection.ARCHIVE -> Icons.Outlined.Inventory2
                    else -> Icons.AutoMirrored.Outlined.FactCheck
                }
                CourseSectionEmptyState(
                    icon = emptyIcon,
                    accentColor = theme.accent,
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
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { exam ->
                        val examAttempts = attemptsByExam[exam.id].orEmpty()
                        val bestAttempt = examAttempts.maxByOrNull { it.obtainedMarks }
                        ExamListCard(
                            exam = exam,
                            attemptCount = examAttempts.size,
                            bestAttempt = bestAttempt,
                            onStartOrRetake = { onLaunchExam(exam) },
                            onOpenMarksheet = { onOpenMarksheet(exam) },
                            onOpenSyllabus = { selectedSyllabusExam = exam },
                            onOpenLeaderboard = { onOpenExamLeaderboard(exam) },
                            onOpenDetail = { onOpenExamDetail(exam) }
                        )
                    }
                }
            }
        } else if (activeSection == ExamCourseSection.ROUTINE) {
            val filteredRoutine = remember(routineExams, searchQuery) {
                if (searchQuery.isBlank()) routineExams
                else routineExams.filter { e ->
                    e.title.contains(searchQuery, ignoreCase = true) ||
                        e.subject.contains(searchQuery, ignoreCase = true) ||
                        e.syllabus.contains(searchQuery, ignoreCase = true)
                }
            }
            CourseRoutineView(
                exams = filteredRoutine,
                attemptsByExam = attemptsByExam,
                onLaunchExam = onLaunchExam,
                onOpenSyllabus = { selectedSyllabusExam = it },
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

    val syllabusExam = selectedSyllabusExam
    if (syllabusExam != null) {
        AlertDialog(
            onDismissRequest = { selectedSyllabusExam = null },
            containerColor = theme.neutrals.surface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExamTintedIconSquare(
                        icon = Icons.Outlined.Description,
                        size = 40.dp,
                        iconSize = 20.dp,
                        cornerRadius = 12.dp
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ExamSmallCapsLabel("#${syllabusExam.serialNumber.toString().padStart(2, '0')} · ${syllabusExam.subject}")
                        Text(
                            text = syllabusExam.title,
                            fontFamily = selectFontForText(syllabusExam.title),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.neutrals.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (syllabusExam.examDate.isNotBlank()) {
                        ExamScorePill(
                            text = "Date: ${formatExamShortDate(syllabusExam.examDate)}",
                            textColor = theme.accent,
                            backgroundColor = theme.tint
                        )
                    }
                    ExamSmallCapsLabel("Syllabus")
                    val syllabusBody = syllabusExam.syllabus.trim()
                        .ifBlank { "No detailed syllabus provided for this exam." }
                    Text(
                        text = syllabusBody,
                        fontFamily = examFontForText(syllabusBody),
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = theme.neutrals.bodyOnCell
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { selectedSyllabusExam = null },
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("exam_syllabus_dialog_close")
                ) {
                    Text(
                        text = "Close",
                        fontFamily = InterFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.accent
                    )
                }
            }
        )
    }
}

@Composable
private fun ExamListCard(
    exam: ExamEntity,
    attemptCount: Int,
    bestAttempt: ExamAttemptEntity?,
    onStartOrRetake: () -> Unit,
    onOpenMarksheet: () -> Unit,
    onOpenSyllabus: () -> Unit,
    onOpenLeaderboard: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val theme = LocalCourseTheme.current
    val category = remember(exam, exam.examDate, exam.status) { ExamCodec.resolveEffectiveCategory(exam) }
    val hasAttempt = attemptCount > 0

    ExamSurfaceCard(
        onClick = onOpenDetail,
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
                ExamSmallCapsLabel(
                    text = "#${exam.serialNumber.toString().padStart(2, '0')} · ${exam.subject}",
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )

                if (bestAttempt != null) {
                    ExamScorePill(
                        text = "${formatExamMark(bestAttempt.obtainedMarks)}/${formatExamMark(bestAttempt.totalMarks)}",
                        textColor = Color.White,
                        backgroundColor = EmeraldSuccess
                    )
                } else {
                    val dateLabel = remember(exam.examDate, category) {
                        formatExamShortDate(exam.examDate).ifBlank { category }
                    }
                    Text(
                        text = dateLabel,
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.neutrals.textTertiary,
                        maxLines = 1
                    )
                }
            }

            Text(
                text = exam.title,
                fontFamily = selectFontForText(exam.title),
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = theme.neutrals.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // 4 equal pastel colorized buttons matching the Exam course page
            val palette = LocalAppPalette.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExamCardPastelActionButton(
                    label = when {
                        exam.questionCount <= 0 -> "Soon"
                        hasAttempt -> "Retake"
                        else -> "Start"
                    },
                    icon = if (hasAttempt) Icons.Outlined.Replay else Icons.Outlined.PlayArrow,
                    accentColor = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary,
                    backgroundColor = if (palette.isDark) IndigoPrimary.copy(alpha = 0.20f) else Color(0xFFEEEFFF),
                    enabled = exam.questionCount > 0,
                    onClick = onStartOrRetake,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_start_${exam.id}"
                )
                ExamCardPastelActionButton(
                    label = "Marksheet",
                    icon = Icons.AutoMirrored.Outlined.FactCheck,
                    accentColor = if (palette.isDark) Color(0xFF6EE7B7) else EmeraldSuccess,
                    backgroundColor = if (palette.isDark) EmeraldSuccess.copy(alpha = 0.20f) else Color(0xFFE7F6F0),
                    onClick = onOpenMarksheet,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_marksheet_${exam.id}"
                )
                ExamCardPastelActionButton(
                    label = "Syllabus",
                    icon = Icons.Outlined.Description,
                    accentColor = if (palette.isDark) Color(0xFF7DD3FC) else Color(0xFF0284C7),
                    backgroundColor = if (palette.isDark) Color(0xFF0284C7).copy(alpha = 0.20f) else Color(0xFFE7F6FE),
                    onClick = onOpenSyllabus,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_syllabus_${exam.id}"
                )
                ExamCardPastelActionButton(
                    label = "Rank",
                    icon = Icons.Outlined.EmojiEvents,
                    accentColor = if (palette.isDark) Color(0xFFF9A8D4) else Color(0xFFDB2777),
                    backgroundColor = if (palette.isDark) Color(0xFFDB2777).copy(alpha = 0.20f) else Color(0xFFFCEEF5),
                    onClick = onOpenLeaderboard,
                    modifier = Modifier.weight(1f),
                    testTag = "exam_btn_leaderboard_${exam.id}"
                )
            }
        }
    }
}

@Composable
private fun ExamCardPastelActionButton(
    label: String,
    icon: ImageVector,
    accentColor: Color,
    backgroundColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = ""
) {
    val theme = LocalCourseTheme.current
    val palette = LocalAppPalette.current
    val effectiveBg = if (enabled) backgroundColor else theme.neutrals.cellFill
    val effectiveIcon = if (enabled) accentColor else theme.neutrals.textTertiary
    val effectiveLabel = if (enabled) palette.textPrimary else theme.neutrals.textTertiary

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = effectiveBg,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .height(56.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = effectiveIcon,
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
                color = effectiveLabel,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun formatExamShortDate(rawDate: String): String {
    val clean = rawDate.trim()
    if (clean.isBlank()) return ""
    val bounds = ExamCodec.parseExamDayBounds(clean) ?: return clean
    return SimpleDateFormat("d MMM, yy", Locale.US).format(Date(bounds.first))
}

@Composable
private fun CourseRoutineView(
    exams: List<ExamEntity>,
    attemptsByExam: Map<String, List<ExamAttemptEntity>>,
    onLaunchExam: (ExamEntity) -> Unit,
    onOpenSyllabus: (ExamEntity) -> Unit,
    onOpenDetail: (ExamEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalCourseTheme.current
    if (exams.isEmpty()) {
        CourseSectionEmptyState(
            icon = Icons.Outlined.CalendarMonth,
            accentColor = theme.accent,
            title = "No upcoming exams",
            subtitle = "Exams scheduled ahead appear here until the day before their Running Date.",
            modifier = modifier
        )
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(exams, key = { it.id }) { exam ->
            val category = remember(exam, exam.examDate, exam.status) { ExamCodec.resolveEffectiveCategory(exam) }
            val daysUntil = remember(exam.examDate) { ExamCodec.daysUntilExamDate(exam.examDate) }
            val attempted = !attemptsByExam[exam.id].isNullOrEmpty()
            val scheduleDate = formatExamShortDate(exam.examDate).ifBlank { "Schedule TBA" }

            ExamSurfaceCard(
                onClick = { onOpenDetail(exam) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(theme.tint),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = exam.serialNumber.toString().padStart(2, '0'),
                                fontFamily = InterFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = theme.accent
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            ExamSmallCapsLabel(scheduleDate)
                            Text(
                                text = exam.title,
                                fontFamily = selectFontForText(exam.title),
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = theme.neutrals.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val syllabusText = exam.syllabus.ifBlank { exam.subject }
                            Text(
                                text = "$syllabusText · ${exam.questionCount} Qs · ${exam.durationMinutes}m",
                                fontFamily = examFontForText(syllabusText),
                                fontSize = 12.5.sp,
                                color = theme.neutrals.textSecondary,
                                maxLines = 1,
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
                            ExamScorePill(
                                text = badgeLabel,
                                textColor = theme.accent,
                                backgroundColor = theme.tint
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExamSecondaryButton(
                            label = "Syllabus",
                            icon = Icons.Outlined.Description,
                            onClick = { onOpenSyllabus(exam) },
                            modifier = Modifier.weight(1f),
                            testTag = "exam_routine_syllabus_${exam.id}"
                        )
                        if (category != "Upcoming" && exam.questionCount > 0) {
                            ExamPrimaryButton(
                                label = if (attempted) "Retake" else "Start",
                                icon = if (attempted) Icons.Outlined.Replay else Icons.Outlined.PlayArrow,
                                onClick = { onLaunchExam(exam) },
                                modifier = Modifier.weight(1f),
                                testTag = "exam_routine_start_${exam.id}"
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
    val theme = LocalCourseTheme.current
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
                fontFamily = InterFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = theme.neutrals.textPrimary
            )
            IconButton(
                onClick = { refreshTick++ },
                enabled = !isLoading,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh leaderboard", tint = theme.accent, modifier = Modifier.size(19.dp))
            }
        }

        if (!note.isNullOrBlank()) {
            ExamSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = note!!,
                    fontFamily = InterFontFamily,
                    fontSize = 12.5.sp,
                    color = theme.neutrals.textSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        when {
            isLoading -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = theme.accent, modifier = Modifier.size(28.dp))
            }
            entries.isEmpty() -> CourseSectionEmptyState(
                icon = Icons.Outlined.EmojiEvents,
                accentColor = theme.accent,
                title = "No rankings yet",
                subtitle = "Participate in exams in this batch to appear on the course leaderboard.",
                modifier = Modifier.weight(1f)
            )
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(entries, key = { _, e -> e.userId }) { idx, item ->
                    val rankBg = if (idx < 3) theme.tint else theme.neutrals.cellFill
                    val rankFg = if (idx < 3) theme.accent else theme.neutrals.textSecondary
                    ExamSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(rankBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (item.rank < 0) "50+" else "#${item.rank}",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = rankFg
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = item.participantName,
                                        fontFamily = examFontForText(item.participantName),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.neutrals.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.isCurrentUser) {
                                        ExamScorePill("YOU", textColor = theme.accent, backgroundColor = theme.tint)
                                    }
                                }
                                Text(
                                    text = "${item.examsParticipated} exams · ${item.avgAccuracyPercent}% accuracy",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = theme.neutrals.textSecondary
                                )
                            }
                            ExamScorePill(
                                text = "${formatExamMark(item.totalObtainedMarks)}/${formatExamMark(item.totalPossibleMarks)}",
                                textColor = theme.accent,
                                backgroundColor = theme.tint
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
    val theme = LocalCourseTheme.current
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
            .background(theme.neutrals.pageBackground)
            .testTag("exam_leaderboard_screen")
    ) {
        ExamAppBar(
            title = "Leaderboard",
            subtitle = exam.title,
            onBack = onClose,
            backTestTag = "exam_leaderboard_back_button",
            applyStatusBarPadding = false,
            trailingContent = {
                IconButton(
                    onClick = { refreshTick++ },
                    enabled = !isLoading,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = theme.accent, modifier = Modifier.size(20.dp))
                }
            }
        )

        if (!note.isNullOrBlank()) {
            ExamSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = note!!,
                    fontFamily = InterFontFamily,
                    fontSize = 12.5.sp,
                    color = theme.neutrals.textSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        when {
            isLoading -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = theme.accent, modifier = Modifier.size(28.dp))
            }
            entries.isEmpty() -> Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ExamTintedIconSquare(
                    icon = Icons.Outlined.EmojiEvents,
                    size = 56.dp,
                    iconSize = 26.dp,
                    cornerRadius = 16.dp,
                    contentDescription = "Leaderboard"
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text("No participants yet", fontFamily = InterFontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.neutrals.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Submit this Running Exam first to claim Rank #1.",
                    fontFamily = InterFontFamily,
                    fontSize = 13.5.sp,
                    color = theme.neutrals.textSecondary,
                    textAlign = TextAlign.Center
                )
                if (exam.questionCount > 0) {
                    Spacer(modifier = Modifier.height(18.dp))
                    ExamPrimaryButton(
                        label = "Start Exam",
                        icon = Icons.Outlined.PlayArrow,
                        onClick = onStartExam,
                        modifier = Modifier.widthIn(min = 180.dp)
                    )
                }
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(entries, key = { _, e -> e.userId }) { idx, entry ->
                    val rankBg = if (idx < 3) theme.tint else theme.neutrals.cellFill
                    val rankFg = if (idx < 3) theme.accent else theme.neutrals.textSecondary
                    ExamSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(rankBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when {
                                        entry.rank < 0 -> "50+"
                                        entry.rank > 0 -> "#${entry.rank}"
                                        else -> "#${idx + 1}"
                                    },
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = rankFg
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = entry.participantName,
                                        fontFamily = examFontForText(entry.participantName),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.neutrals.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (entry.isCurrentUser) {
                                        ExamScorePill("YOU", textColor = theme.accent, backgroundColor = theme.tint)
                                    }
                                }
                                Text(
                                    text = "${entry.correctCount} right · ${entry.wrongCount} wrong · ${entry.durationSecondsUsed / 60}m ${entry.durationSecondsUsed % 60}s",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = theme.neutrals.textSecondary
                                )
                            }
                            ExamScorePill(
                                text = "${formatExamMark(entry.obtainedMarks)}/${formatExamMark(entry.totalMarks)}",
                                textColor = if (entry.passed) theme.neutrals.correctText else theme.accent,
                                backgroundColor = if (entry.passed) theme.neutrals.correctTint else theme.tint
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CourseSectionEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    accentColor: Color? = null
) {
    val theme = LocalCourseTheme.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ExamTintedIconSquare(
            icon = icon,
            tintOverride = accentColor ?: theme.accent,
            size = 56.dp,
            iconSize = 26.dp,
            cornerRadius = 16.dp,
            contentDescription = title
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            title,
            fontFamily = InterFontFamily,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = theme.neutrals.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            subtitle,
            fontFamily = InterFontFamily,
            fontSize = 13.5.sp,
            color = theme.neutrals.textSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
    }
}
