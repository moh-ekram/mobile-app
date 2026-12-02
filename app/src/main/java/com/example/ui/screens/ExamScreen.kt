package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityPrefsStore
import com.example.data.firebase.RemoteExamCourseItem
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamCourseLeaderboardEntry
import com.example.data.model.ExamEntity
import com.example.data.model.ExamLeaderboardEntry
import com.example.data.model.ExamQuestionEntity
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.IndigoSecondary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.selectFontForText
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ExamScreen(
    examCourses: List<ExamCourseEntity>,
    exams: List<ExamEntity>,
    attempts: List<ExamAttemptEntity>,
    catalogExamCourses: List<RemoteExamCourseItem> = emptyList(),
    enrollingExamCourseIds: Set<String> = emptySet(),
    isRefreshingCatalog: Boolean = false,
    catalogLoadError: String? = null,
    isUserSignedIn: Boolean = false,
    onRefreshCatalog: () -> Unit = {},
    onEnrollCatalogCourse: (RemoteExamCourseItem) -> Unit = {},
    onLoadQuestions: suspend (String) -> List<ExamQuestionEntity>,
    onToggleCourseEnrollment: (courseId: String, enrolled: Boolean) -> Unit,
    onRecordAttempt: (ExamEntity, ExamAttemptEntity) -> Unit,
    onLoadExamLeaderboard: suspend (ExamEntity) -> Pair<List<ExamLeaderboardEntry>, String?>,
    onLoadCourseLeaderboard: suspend (String) -> Pair<List<ExamCourseLeaderboardEntry>, String?>,
    onActiveExamStateChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val coroutineScope = rememberCoroutineScope()

    var selectedCourseNav by remember { mutableStateOf<Pair<String, ExamCourseSection>?>(null) }
    var showEnrollCoursesScreen by remember { mutableStateOf(false) }
    var selectedExamForDetail by remember { mutableStateOf<ExamEntity?>(null) }

    var activeExam by remember { mutableStateOf<ExamEntity?>(null) }
    var activeExamQuestions by remember { mutableStateOf<List<ExamQuestionEntity>>(emptyList()) }
    var marksheetTarget by remember { mutableStateOf<Pair<ExamEntity, List<ExamQuestionEntity>>?>(null) }
    var leaderboardExam by remember { mutableStateOf<ExamEntity?>(null) }

    LaunchedEffect(activeExam, marksheetTarget, leaderboardExam) {
        onActiveExamStateChange(activeExam != null || marksheetTarget != null || leaderboardExam != null)
    }

    fun launchExam(exam: ExamEntity) {
        coroutineScope.launch {
            val loaded = onLoadQuestions(exam.id)
            if (loaded.isEmpty()) {
                Toast.makeText(
                    context,
                    "This exam has no questions available yet.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                selectedExamForDetail = null
                marksheetTarget = null
                leaderboardExam = null
                activeExamQuestions = loaded
                activeExam = exam
            }
        }
    }

    fun openMarksheet(exam: ExamEntity) {
        coroutineScope.launch {
            val examAttempts = attempts.filter { it.examId == exam.id }
            if (examAttempts.isEmpty()) {
                Toast.makeText(context, "Attempt this exam first to view its Marksheet.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val loaded = onLoadQuestions(exam.id)
            if (loaded.isEmpty()) {
                Toast.makeText(context, "Question script unavailable for this exam.", Toast.LENGTH_SHORT).show()
            } else {
                marksheetTarget = exam to loaded
            }
        }
    }

    if (activeExam != null) {
        val current = activeExam!!
        ExamRunnerScreen(
            exam = current,
            questions = activeExamQuestions,
            onCompleteAttempt = { attempt -> onRecordAttempt(current, attempt) },
            onExit = {
                activeExam = null
                activeExamQuestions = emptyList()
            }
        )
        return
    }

    if (marksheetTarget != null) {
        val (mExam, mQuestions) = marksheetTarget!!
        ExamMarksheetScreen(
            exam = mExam,
            questions = mQuestions,
            attempts = attempts.filter { it.examId == mExam.id },
            onRetakeExam = { launchExam(mExam) },
            onClose = { marksheetTarget = null }
        )
        return
    }

    if (leaderboardExam != null) {
        val lExam = leaderboardExam!!
        ExamLeaderboardScreen(
            exam = lExam,
            onLoadLeaderboard = onLoadExamLeaderboard,
            onStartExam = { launchExam(lExam) },
            onClose = { leaderboardExam = null }
        )
        return
    }

    val attemptsByExam = remember(attempts) { attempts.groupBy { it.examId } }
    val examsByCourse = remember(exams) { exams.groupBy { it.courseId } }
    val enrolledCourses = remember(examCourses) { examCourses.filter { it.isEnrolled } }

    val navCourse = selectedCourseNav
    if (navCourse != null) {
        val courseObj = examCourses.firstOrNull { it.id == navCourse.first }
        if (courseObj == null) {
            LaunchedEffect(Unit) { selectedCourseNav = null }
        } else {
            ExamCourseContentScreen(
                course = courseObj,
                courseExams = examsByCourse[courseObj.id].orEmpty(),
                attemptsByExam = attemptsByExam,
                initialSection = navCourse.second,
                onLoadCourseLeaderboard = onLoadCourseLeaderboard,
                onLaunchExam = { launchExam(it) },
                onOpenMarksheet = { openMarksheet(it) },
                onOpenExamLeaderboard = { leaderboardExam = it },
                onOpenExamDetail = { selectedExamForDetail = it },
                onBack = { selectedCourseNav = null }
            )
            val detailExam = selectedExamForDetail
            if (detailExam != null) {
                ExamDetailPopup(
                    exam = detailExam,
                    attempts = attemptsByExam[detailExam.id].orEmpty(),
                    onDismiss = { selectedExamForDetail = null },
                    onStartExam = { launchExam(detailExam) },
                    onOpenMarksheet = {
                        selectedExamForDetail = null
                        openMarksheet(detailExam)
                    }
                )
            }
            return
        }
    }

    if (showEnrollCoursesScreen) {
        EnrollCoursesScreen(
            allCourses = examCourses,
            catalogExamCourses = catalogExamCourses,
            enrollingCourseIds = enrollingExamCourseIds,
            examsByCourse = examsByCourse,
            isRefreshing = isRefreshingCatalog,
            catalogLoadError = catalogLoadError,
            isUserSignedIn = isUserSignedIn,
            onToggleEnrollment = onToggleCourseEnrollment,
            onEnrollCatalogCourse = onEnrollCatalogCourse,
            onRefreshCatalog = onRefreshCatalog,
            onBack = { showEnrollCoursesScreen = false }
        )
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.background)
                .padding(horizontal = 16.dp)
                .testTag("exam_screen")
        ) {
            // Minimal iPhone-style Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Exams",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    val enrolledPaperCount = remember(enrolledCourses, examsByCourse) {
                        enrolledCourses.sumOf { examsByCourse[it.id]?.size ?: 0 }
                    }
                    Text(
                        text = if (enrolledCourses.isEmpty()) {
                            "Enroll in an active batch to start"
                        } else {
                            "${enrolledCourses.size} ${if (enrolledCourses.size == 1) "batch" else "batches"} · $enrolledPaperCount papers"
                        },
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }

                Surface(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshingCatalog && isUserSignedIn,
                    shape = CircleShape,
                    color = palette.surface,
                    shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("exam_refresh_catalog_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isRefreshingCatalog) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = IndigoPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Sync,
                                contentDescription = "Refresh exam catalog",
                                tint = IndigoPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            if (isRefreshingCatalog || enrollingExamCourseIds.isNotEmpty()) {
                LinearProgressIndicator(
                    color = IndigoPrimary,
                    trackColor = IndigoPrimary.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (enrolledCourses.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surface,
                            shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                IosIconSquircle(
                                    icon = Icons.Outlined.School,
                                    tint = IndigoPrimary,
                                    size = 56.dp,
                                    iconSize = 26.dp,
                                    cornerRadius = 16.dp,
                                    contentDescription = "Enrolled exam courses"
                                )
                                Text(
                                    text = "No Enrolled Courses",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Browse active Admin exam batches below to add your first course.",
                                    fontSize = 12.5.sp,
                                    color = palette.textMuted,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 19.sp
                                )
                            }
                        }
                    }
                } else {
                    items(enrolledCourses, key = { it.id }) { course ->
                        val courseExams = examsByCourse[course.id].orEmpty()
                        ExamCourseCard(
                            course = course,
                            courseExams = courseExams,
                            attemptsByExam = attemptsByExam,
                            onSelectSection = { sec -> selectedCourseNav = course.id to sec },
                            onUnenroll = { onToggleCourseEnrollment(course.id, false) }
                        )
                    }
                }

                // Minimal iOS-style Inset Row CTA for Catalog Enrollment
                item {
                    val links = remember(examCourses, catalogExamCourses) {
                        AdminVisibilityPrefsStore.loadLinksForModule(context, "exam_course")
                    }
                    val availableCatalogCount = remember(catalogExamCourses, enrolledCourses, links) {
                        catalogExamCourses.count { remote ->
                            enrolledCourses.none { local ->
                                AdminVisibilityFilter.matchesExamCourse(local, links[local.id], remote)
                            }
                        }
                    }
                    Surface(
                        onClick = { showEnrollCoursesScreen = true },
                        shape = RoundedCornerShape(16.dp),
                        color = palette.surface,
                        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .testTag("exam_enroll_courses_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IosIconSquircle(
                                icon = Icons.Outlined.AddCircleOutline,
                                tint = IndigoPrimary,
                                size = 36.dp,
                                iconSize = 19.dp,
                                cornerRadius = 10.dp,
                                contentDescription = "Enroll in courses"
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enroll in Courses",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = if (availableCatalogCount > 0) {
                                        "$availableCatalogCount active ${if (availableCatalogCount == 1) "batch" else "batches"} available"
                                    } else {
                                        "Browse active Admin batches"
                                    },
                                    fontSize = 11.5.sp,
                                    color = palette.textMuted
                                )
                            }
                            if (availableCatalogCount > 0) {
                                Surface(
                                    shape = CircleShape,
                                    color = IndigoPrimary.copy(alpha = 0.11f)
                                ) {
                                    Text(
                                        text = "$availableCatalogCount",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IndigoPrimary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = palette.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamCourseCard(
    course: ExamCourseEntity,
    courseExams: List<ExamEntity>,
    attemptsByExam: Map<String, List<ExamAttemptEntity>>,
    onSelectSection: (ExamCourseSection) -> Unit,
    onUnenroll: () -> Unit
) {
    val palette = LocalAppPalette.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val runningCount = remember(courseExams, nowMs) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Running" }
    }
    val archiveCount = remember(courseExams, nowMs) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Archive" }
    }
    val routineCount = remember(courseExams, nowMs) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Upcoming" }
    }
    val participatedCount = remember(courseExams, attemptsByExam) {
        courseExams.count { !attemptsByExam[it.id].isNullOrEmpty() }
    }
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exam_course_card_${course.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IosIconSquircle(
                    icon = Icons.Outlined.School,
                    tint = IndigoPrimary,
                    size = 34.dp,
                    iconSize = 17.dp,
                    cornerRadius = 10.dp,
                    contentDescription = null
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = course.title,
                        fontFamily = selectFontForText(course.title),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${courseExams.size} ${if (courseExams.size == 1) "exam" else "exams"}",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreHoriz,
                            contentDescription = "Course options",
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Unenroll Course", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onUnenroll()
                            }
                        )
                    }
                }
            }

            // Single horizontal row for all 5 Action Buttons (all visible without clipping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IosExamActionPill(
                    label = "Running",
                    count = runningCount,
                    icon = Icons.Outlined.PlayCircle,
                    iconColor = IndigoPrimary,
                    onClick = { onSelectSection(ExamCourseSection.RUNNING) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_running_${course.id}"
                )
                IosExamActionPill(
                    label = "Archive",
                    count = archiveCount,
                    icon = Icons.Outlined.Inventory2,
                    iconColor = IndigoPrimary,
                    onClick = { onSelectSection(ExamCourseSection.ARCHIVE) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_archive_${course.id}"
                )
                IosExamActionPill(
                    label = "Participated",
                    count = participatedCount,
                    icon = Icons.AutoMirrored.Outlined.FactCheck,
                    iconColor = IndigoPrimary,
                    onClick = { onSelectSection(ExamCourseSection.PARTICIPATED) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_participated_${course.id}"
                )
                IosExamActionPill(
                    label = "Routine",
                    count = routineCount,
                    icon = Icons.Outlined.CalendarMonth,
                    iconColor = IndigoPrimary,
                    onClick = { onSelectSection(ExamCourseSection.ROUTINE) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_routine_${course.id}"
                )
                IosExamActionPill(
                    label = "Leaderboard",
                    count = 0,
                    icon = Icons.Outlined.EmojiEvents,
                    iconColor = IndigoPrimary,
                    onClick = { onSelectSection(ExamCourseSection.LEADERBOARD) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_leaderboard_${course.id}"
                )
            }
        }
    }
}

@Composable
private fun EnrollCoursesScreen(
    allCourses: List<ExamCourseEntity>,
    catalogExamCourses: List<RemoteExamCourseItem>,
    enrollingCourseIds: Set<String>,
    examsByCourse: Map<String, List<ExamEntity>>,
    isRefreshing: Boolean,
    catalogLoadError: String?,
    isUserSignedIn: Boolean,
    onToggleEnrollment: (courseId: String, enrolled: Boolean) -> Unit,
    onEnrollCatalogCourse: (RemoteExamCourseItem) -> Unit,
    onRefreshCatalog: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val links = remember(allCourses, catalogExamCourses) {
        AdminVisibilityPrefsStore.loadLinksForModule(context, "exam_course")
    }
    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("enroll_courses_screen")
    ) {
        IosExamNavBar(
            title = "Enroll in Courses",
            subtitle = "${catalogExamCourses.size} active ${if (catalogExamCourses.size == 1) "batch" else "batches"}",
            onBack = onBack,
            backTestTag = "enroll_back_button",
            applyStatusBarPadding = false,
            trailingContent = {
                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshing && isUserSignedIn,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("enroll_refresh_catalog_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = IndigoPrimary)
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Catalog", tint = IndigoPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        )

        if (isRefreshing || enrollingCourseIds.isNotEmpty()) {
            LinearProgressIndicator(
                color = IndigoPrimary,
                trackColor = IndigoPrimary.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth().height(2.5.dp)
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                !isUserSignedIn -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surface,
                            shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IosIconSquircle(Icons.Outlined.Lock, palette.textMuted, size = 48.dp, iconSize = 22.dp, cornerRadius = 14.dp)
                                Text("Sign In Required", fontFamily = PoppinsFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(
                                    text = "Sign in with your account to view active Admin exam batches.",
                                    fontSize = 12.sp,
                                    color = palette.textMuted,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                catalogLoadError != null && catalogExamCourses.isEmpty() -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surface,
                            shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                IosIconSquircle(Icons.Outlined.ErrorOutline, ExamAccent.Wrong, size = 48.dp, iconSize = 22.dp, cornerRadius = 14.dp)
                                Text("Catalog Unavailable", fontFamily = PoppinsFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(catalogLoadError, fontSize = 12.sp, color = palette.textMuted, textAlign = TextAlign.Center)
                                FilledTonalButton(
                                    onClick = onRefreshCatalog,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = IndigoPrimary.copy(alpha = 0.11f),
                                        contentColor = IndigoPrimary
                                    )
                                ) {
                                    Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                isRefreshing && catalogExamCourses.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = IndigoPrimary)
                            Text("Loading active batches...", fontSize = 12.5.sp, color = palette.textMuted)
                        }
                    }
                }
                catalogExamCourses.isEmpty() -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surface,
                            shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IosIconSquircle(Icons.AutoMirrored.Outlined.LibraryBooks, IndigoPrimary, size = 48.dp, iconSize = 22.dp, cornerRadius = 14.dp)
                                Text("No Active Batches Yet", fontFamily = PoppinsFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(
                                    text = "Active exam batches published by Admin will appear here.",
                                    fontSize = 12.sp,
                                    color = palette.textMuted,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                else -> {
                    items(catalogExamCourses.distinctBy { it.id }, key = { it.id }) { remoteCourse ->
                        val matchedLocal = allCourses.firstOrNull { local ->
                            AdminVisibilityFilter.matchesExamCourse(local, links[local.id], remoteCourse)
                        }
                        val isEnrolled = matchedLocal?.isEnrolled == true
                        val isEnrolling = remoteCourse.id in enrollingCourseIds
                        val localExams = if (matchedLocal != null) examsByCourse[matchedLocal.id].orEmpty() else emptyList()
                        val subtitleLine = when {
                            localExams.isNotEmpty() -> "${localExams.size} exam papers"
                            remoteCourse.description.isNotBlank() -> remoteCourse.description
                            remoteCourse.subtitle.isNotBlank() -> remoteCourse.subtitle
                            else -> "Active batch"
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surface,
                            shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("catalog_exam_course_${remoteCourse.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                IosIconSquircle(
                                    icon = if (isEnrolled) Icons.Outlined.CheckCircle else Icons.Outlined.MenuBook,
                                    tint = IndigoPrimary,
                                    size = 38.dp,
                                    iconSize = 19.dp,
                                    cornerRadius = 11.dp
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = remoteCourse.title,
                                        fontFamily = selectFontForText(remoteCourse.title),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = subtitleLine,
                                        fontSize = 11.5.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (isEnrolled && matchedLocal != null) {
                                            onToggleEnrollment(matchedLocal.id, false)
                                        } else {
                                            onEnrollCatalogCourse(remoteCourse)
                                        }
                                    },
                                    enabled = !isEnrolling,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isEnrolled) IndigoPrimary.copy(alpha = 0.11f) else Color.Transparent,
                                        contentColor = if (isEnrolled) IndigoPrimary else Color.White
                                    ),
                                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .clip(CircleShape)
                                        .then(
                                            if (!isEnrolled) {
                                                Modifier.background(Brush.horizontalGradient(listOf(IndigoPrimary, IndigoSecondary)))
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .testTag("toggle_enroll_${remoteCourse.id}")
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isEnrolling) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = if (isEnrolled) IndigoPrimary else Color.White
                                            )
                                        } else {
                                            Text(
                                                text = if (isEnrolled) "Enrolled" else "Enroll",
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamDetailPopup(
    exam: ExamEntity,
    attempts: List<ExamAttemptEntity>,
    onDismiss: () -> Unit,
    onStartExam: () -> Unit,
    onOpenMarksheet: () -> Unit
) {
    val palette = LocalAppPalette.current
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }
    val category = remember(exam, exam.examDate, exam.status) { ExamCodec.resolveEffectiveCategory(exam) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IosIconSquircle(
                    icon = Icons.Outlined.Assignment,
                    tint = IndigoPrimary,
                    size = 36.dp,
                    iconSize = 18.dp,
                    cornerRadius = 10.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = exam.title,
                        fontFamily = selectFontForText(exam.title),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "#${exam.serialNumber.toString().padStart(2, '0')} · ${exam.subject}",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExamDetailChip("${exam.questionCount} Qs", "Questions", IndigoPrimary, Modifier.weight(1f))
                    ExamDetailChip("${exam.durationMinutes}m", "Duration", IndigoPrimary, Modifier.weight(1f))
                    ExamDetailChip(
                        value = "+${formatExamMark(exam.marksPerQuestion)}",
                        label = if (exam.negativeMarkPerWrong > 0.0) "-${formatExamMark(exam.negativeMarkPerWrong)}" else "No Neg",
                        accent = IndigoPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (exam.examDate.isNotBlank() || exam.startTime.isNotBlank()) {
                    val scheduleStr = listOf(exam.examDate, exam.startTime, exam.endTime)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    Text("Date: $scheduleStr", fontSize = 12.sp, color = palette.textSecondary)
                }
                if (exam.syllabus.isNotBlank()) {
                    Text("Syllabus: ${exam.syllabus}", fontFamily = selectFontForText(exam.syllabus), fontSize = 12.sp, color = palette.textSecondary)
                }

                if (attempts.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = palette.border)
                    Text("Recent Attempts (${attempts.size})", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    attempts.take(3).forEach { att ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(dateFmt.format(Date(att.attemptedAt)), fontSize = 11.5.sp, color = palette.textMuted)
                            Text(
                                text = "${formatExamMark(att.obtainedMarks)}/${formatExamMark(att.totalMarks)}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (att.passed) ExamAccent.Correct else ExamAccent.Wrong
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (attempts.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = onOpenMarksheet,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = IndigoPrimary.copy(alpha = 0.11f),
                            contentColor = IndigoPrimary
                        )
                    ) {
                        Text("Marksheet", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                val canStart = exam.questionCount > 0 && category != "Upcoming"
                Button(
                    onClick = onStartExam,
                    enabled = canStart,
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = CircleShape
                ) {
                    Text(
                        text = when {
                            category == "Upcoming" -> "Scheduled"
                            attempts.isNotEmpty() -> "Retake"
                            else -> "Start"
                        },
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = palette.textMuted, fontSize = 12.sp)
            }
        }
    )
}

@Composable
private fun ExamDetailChip(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (palette.isDark) palette.background else Color(0xFFF2F2F7),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontFamily = PoppinsFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1
            )
            Text(
                text = label,
                fontSize = 10.sp,
                color = palette.textMuted,
                maxLines = 1
            )
        }
    }
}
