package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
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

    // Full-screen session states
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

    // Full-screen overlays first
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

    // Course Detail Screen (when user tapped any of the 5 colored-icon grid buttons on a course)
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
            // Detail popup can also appear above course content screen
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

    // Enroll Courses Catalog Screen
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
        // Page 1: Enrolled Exam Courses List + "Enroll in Courses" Button Below
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.background)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("exam_screen"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exams",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (enrolledCourses.isEmpty()) {
                            "Enroll in an exam course to start"
                        } else {
                            "${enrolledCourses.size} enrolled ${if (enrolledCourses.size == 1) "course" else "courses"}  ·  ${exams.size} exams"
                        },
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }

                Surface(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshingCatalog && isUserSignedIn,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .size(40.dp)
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
                                imageVector = Icons.Default.Sync,
                                contentDescription = "Refresh exam catalog",
                                tint = IndigoPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (isRefreshingCatalog || enrollingExamCourseIds.isNotEmpty()) {
                LinearProgressIndicator(
                    color = IndigoPrimary,
                    trackColor = IndigoPrimary.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                )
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
                            border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .background(IndigoPrimary.copy(alpha = 0.1f), RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.School,
                                        contentDescription = "Enrolled exam courses",
                                        tint = IndigoPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Text(
                                    text = "No enrolled exam courses yet",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Tap the button below to browse active exam batches published by Admin.",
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

                // Required button directly below the Enrolled Exam Courses list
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
                    Button(
                        onClick = { showEnrollCoursesScreen = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IndigoPrimary,
                            contentColor = Color.White
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("exam_enroll_courses_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddCircleOutline,
                            contentDescription = "Enroll in courses",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (availableCatalogCount > 0) {
                                "Enroll in Courses ($availableCatalogCount available)"
                            } else {
                                "Enroll in Courses"
                            },
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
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
    val runningCount = remember(courseExams) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it) == "Running" }
    }
    val archiveCount = remember(courseExams) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it) == "Archive" }
    }
    val participatedCount = remember(courseExams, attemptsByExam) {
        courseExams.count { !attemptsByExam[it.id].isNullOrEmpty() }
    }
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(0.75.dp, palette.border.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exam_course_card_${course.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = course.title,
                        fontFamily = selectFontForText(course.title),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${courseExams.size} serial exams  ·  $runningCount live  ·  $participatedCount done",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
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
                            leadingIcon = { Icon(Icons.Default.RemoveCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onUnenroll()
                            }
                        )
                    }
                }
            }

            // 5 Course Action Options in Clean Colored-Icon Grid (Row 1: 3 items, Row 2: 2 items)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColoredGridOptionTile(
                        label = "Running",
                        sublabel = "$runningCount live",
                        icon = Icons.Default.PlayCircle,
                        iconColor = EmeraldSuccess,
                        onClick = { onSelectSection(ExamCourseSection.RUNNING) },
                        modifier = Modifier.weight(1f),
                        testTag = "course_grid_running_${course.id}"
                    )
                    ColoredGridOptionTile(
                        label = "Archive",
                        sublabel = "$archiveCount past",
                        icon = Icons.Default.Inventory2,
                        iconColor = IndigoPrimary,
                        onClick = { onSelectSection(ExamCourseSection.ARCHIVE) },
                        modifier = Modifier.weight(1f),
                        testTag = "course_grid_archive_${course.id}"
                    )
                    ColoredGridOptionTile(
                        label = "Participated",
                        sublabel = "$participatedCount done",
                        icon = Icons.Default.FactCheck,
                        iconColor = Color(0xFF0284C7),
                        onClick = { onSelectSection(ExamCourseSection.PARTICIPATED) },
                        modifier = Modifier.weight(1f),
                        testTag = "course_grid_participated_${course.id}"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColoredGridOptionTile(
                        label = "Routine",
                        sublabel = "${courseExams.size} schedule",
                        icon = Icons.Default.CalendarMonth,
                        iconColor = Color(0xFFD97706),
                        onClick = { onSelectSection(ExamCourseSection.ROUTINE) },
                        modifier = Modifier.weight(1f),
                        testTag = "course_grid_routine_${course.id}"
                    )
                    ColoredGridOptionTile(
                        label = "Leaderboard",
                        sublabel = "Batch ranks",
                        icon = Icons.Default.EmojiEvents,
                        iconColor = Color(0xFF7C3AED),
                        onClick = { onSelectSection(ExamCourseSection.LEADERBOARD) },
                        modifier = Modifier.weight(1f),
                        testTag = "course_grid_leaderboard_${course.id}"
                    )
                }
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
        Surface(
            color = palette.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("enroll_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enroll in Exam Courses",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${catalogExamCourses.size} active batches",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }
                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshing && isUserSignedIn,
                    modifier = Modifier.testTag("enroll_refresh_catalog_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = IndigoPrimary)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Catalog", tint = IndigoPrimary)
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        if (isRefreshing || enrollingCourseIds.isNotEmpty()) {
            LinearProgressIndicator(color = IndigoPrimary, modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                !isUserSignedIn -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(36.dp))
                            Text("Sign In Required", fontFamily = PoppinsFontFamily, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = "Sign in with your account to view active Admin exam batches.",
                                fontSize = 12.sp,
                                color = palette.textMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                catalogLoadError != null && catalogExamCourses.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(36.dp))
                            Text("Catalog Unavailable", fontFamily = PoppinsFontFamily, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = catalogLoadError,
                                fontSize = 12.sp,
                                color = palette.textMuted,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(onClick = onRefreshCatalog, shape = RoundedCornerShape(10.dp)) {
                                Text("Retry", fontSize = 12.sp, color = IndigoPrimary)
                            }
                        }
                    }
                }
                isRefreshing && catalogExamCourses.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = IndigoPrimary)
                            Text("Loading active exam batches...", fontSize = 12.5.sp, color = palette.textMuted)
                        }
                    }
                }
                catalogExamCourses.isEmpty() -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.LibraryBooks, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(38.dp))
                            Text("No active exam batches yet", fontFamily = PoppinsFontFamily, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = "Active exam batches published by Admin will appear here.",
                                fontSize = 12.sp,
                                color = palette.textMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                else -> {
                    items(catalogExamCourses.distinctBy { it.id }, key = { it.id }) { remoteCourse ->
                        val matchedLocal = allCourses.firstOrNull { local ->
                            AdminVisibilityFilter.matchesExamCourse(local, links[local.id], remoteCourse)
                        }
                        val isEnrolled = matchedLocal?.isEnrolled == true
                        val isEnrolling = remoteCourse.id in enrollingCourseIds || remoteCourse.fileId in enrollingCourseIds
                        val localExams = if (matchedLocal != null) examsByCourse[matchedLocal.id].orEmpty() else emptyList()
                        val examCountText = if (localExams.isNotEmpty()) {
                            val running = localExams.count { ExamCodec.resolveEffectiveCategory(it) == "Running" }
                            "${localExams.size} serial exams · $running running"
                        } else if (remoteCourse.subtitle.isNotBlank()) {
                            remoteCourse.subtitle
                        } else if (remoteCourse.examCount > 0) {
                            "${remoteCourse.examCount} serial exams"
                        } else {
                            "Active batch"
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = palette.surface,
                            border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("catalog_exam_course_${remoteCourse.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = remoteCourse.title,
                                        fontFamily = selectFontForText(remoteCourse.title),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = examCountText,
                                        fontSize = 11.5.sp,
                                        color = palette.textMuted
                                    )
                                    if (remoteCourse.description.isNotBlank()) {
                                        Text(
                                            text = remoteCourse.description,
                                            fontSize = 11.sp,
                                            color = palette.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        if (isEnrolled && matchedLocal != null) {
                                            onToggleEnrollment(matchedLocal.id, false)
                                        } else if (matchedLocal != null && !matchedLocal.isEnrolled) {
                                            onToggleEnrollment(matchedLocal.id, true)
                                        } else {
                                            onEnrollCatalogCourse(remoteCourse)
                                        }
                                    },
                                    enabled = !isEnrolling,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isEnrolled) EmeraldSuccess else IndigoPrimary,
                                        contentColor = Color.White
                                    ),
                                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .testTag("toggle_enroll_${remoteCourse.id}")
                                ) {
                                    if (isEnrolling) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White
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
    val category = remember(exam) { ExamCodec.resolveEffectiveCategory(exam) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text(
                text = "#${exam.serialNumber.toString().padStart(2, '0')} · ${exam.title}",
                fontFamily = selectFontForText(exam.title),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${exam.courseTitle} • ${exam.subject} • ${exam.questionCount} Qs • ${exam.durationMinutes} min",
                    fontSize = 12.sp,
                    color = IndigoPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Total: ${formatExamMark(exam.totalMarks)}  |  Pass: ${formatExamMark(exam.passMarks)}  |  +${formatExamMark(exam.marksPerQuestion)} / -${formatExamMark(exam.negativeMarkPerWrong)}",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                if (exam.examDate.isNotBlank() || exam.startTime.isNotBlank()) {
                    val scheduleStr = listOf(exam.examDate, exam.startTime, exam.endTime)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    Text("Schedule: $scheduleStr", fontSize = 12.sp, color = palette.textSecondary)
                }
                if (exam.syllabus.isNotBlank()) {
                    Text("Syllabus: ${exam.syllabus}", fontFamily = selectFontForText(exam.syllabus), fontSize = 12.sp, color = palette.textSecondary)
                }

                Text("Status: $category", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted)

                if (attempts.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.5f))
                    Text("Recent Attempts (${attempts.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    attempts.take(3).forEach { att ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(dateFmt.format(Date(att.attemptedAt)), fontSize = 11.5.sp, color = palette.textMuted)
                            Text(
                                text = "${formatExamMark(att.obtainedMarks)}/${formatExamMark(att.totalMarks)} (${att.correctCount}✓ ${att.wrongCount}✗)",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (att.passed) EmeraldSuccess else Color(0xFFDC2626)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (attempts.isNotEmpty()) {
                    OutlinedButton(onClick = onOpenMarksheet, shape = RoundedCornerShape(8.dp)) {
                        Text("Marksheet", fontSize = 12.sp, color = IndigoPrimary)
                    }
                }
                val canStart = exam.questionCount > 0 && category != "Upcoming"
                Button(
                    onClick = onStartExam,
                    enabled = canStart,
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = when {
                            category == "Upcoming" -> "Scheduled"
                            attempts.isNotEmpty() -> "Retake"
                            else -> "Start"
                        },
                        color = Color.White,
                        fontSize = 12.5.sp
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
