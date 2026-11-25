package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.text.font.FontFamily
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
import com.example.data.model.ExamQuestionEntity
import com.example.data.parser.ExamExcelParser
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
    isImporting: Boolean,
    examSyncUrl: String,
    onLoadQuestions: suspend (String) -> List<ExamQuestionEntity>,
    onImportExcelBytes: (bytes: ByteArray, fileName: String, replaceExisting: Boolean) -> Unit,
    onImportFromUrl: (url: String, replaceExisting: Boolean) -> Unit,
    onToggleCourseEnrollment: (courseId: String, enrolled: Boolean) -> Unit,
    onDeleteCourse: (String) -> Unit,
    onUpdateExamStatus: (examId: String, status: String) -> Unit,
    onDeleteExam: (String) -> Unit,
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
    var showDriveSyncDialog by remember { mutableStateOf(false) }
    var showExcelGuideDialog by remember { mutableStateOf(false) }

    // Full-screen session states
    var activeExam by remember { mutableStateOf<ExamEntity?>(null) }
    var activeExamQuestions by remember { mutableStateOf<List<ExamQuestionEntity>>(emptyList()) }
    var marksheetTarget by remember { mutableStateOf<Pair<ExamEntity, List<ExamQuestionEntity>>?>(null) }
    var leaderboardExam by remember { mutableStateOf<ExamEntity?>(null) }

    LaunchedEffect(activeExam, marksheetTarget, leaderboardExam) {
        onActiveExamStateChange(activeExam != null || marksheetTarget != null || leaderboardExam != null)
    }

    // Zero-permission SAF Excel / CSV file picker
    val excelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var fileName = "exams_${System.currentTimeMillis()}.xlsx"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1 && cursor.moveToFirst()) {
                        val found = cursor.getString(nameIdx)?.trim()
                        if (!found.isNullOrBlank()) fileName = found
                    }
                }
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    onImportExcelBytes(bytes, fileName, false)
                } else {
                    Toast.makeText(context, "Selected file is empty.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Unable to read file: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Export sample CSV template (opens directly in Excel / Google Sheets)
    val templateExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val csv = ExamExcelParser.generateSampleTemplateCsv()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Sample Exam Course & Routine CSV saved!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to save template: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun launchExam(exam: ExamEntity) {
        coroutineScope.launch {
            val loaded = onLoadQuestions(exam.id)
            if (loaded.isEmpty()) {
                Toast.makeText(
                    context,
                    "This exam has no questions yet. Add questions in Excel and re-import.",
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
                    },
                    onUpdateStatus = { newStatus ->
                        onUpdateExamStatus(detailExam.id, newStatus)
                        selectedExamForDetail = detailExam.copy(status = newStatus)
                    },
                    onDeleteExam = {
                        onDeleteExam(detailExam.id)
                        selectedExamForDetail = null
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
            examsByCourse = examsByCourse,
            isImporting = isImporting,
            hasSavedDriveUrl = examSyncUrl.isNotBlank(),
            onToggleEnrollment = onToggleCourseEnrollment,
            onDeleteCourse = onDeleteCourse,
            onImportExcelClick = {
                excelPickerLauncher.launch(
                    arrayOf(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "text/csv",
                        "text/comma-separated-values",
                        "application/vnd.ms-excel",
                        "*/*"
                    )
                )
            },
            onOpenDriveSync = { showDriveSyncDialog = true },
            onRefreshDriveCatalog = { onImportFromUrl(examSyncUrl, false) },
            onOpenGuide = { showExcelGuideDialog = true },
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (examSyncUrl.isNotBlank()) {
                        Surface(
                            onClick = { onImportFromUrl(examSyncUrl, false) },
                            enabled = !isImporting,
                            shape = RoundedCornerShape(10.dp),
                            color = palette.surface,
                            border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("exam_refresh_drive_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Sync,
                                    contentDescription = "Refresh exams from Drive",
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = { showExcelGuideDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surface,
                        border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("exam_excel_guide_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Excel format guide",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            if (isImporting) {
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
                                    text = "Tap the button below to enroll in available exam batches or import your Excel/Drive course files.",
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
                    val unenrolledCount = examCourses.count { !it.isEnrolled }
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
                            text = if (unenrolledCount > 0) {
                                "Enroll in Courses ($unenrolledCount available)"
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

    // Google Drive / URL Sync Dialog
    if (showDriveSyncDialog) {
        ExamUrlSyncDialog(
            initialUrl = examSyncUrl,
            onDismiss = { showDriveSyncDialog = false },
            onSync = { url, replace ->
                showDriveSyncDialog = false
                onImportFromUrl(url, replace)
            }
        )
    }

    // Built-in Excel Format Guide & Template Export Dialog
    if (showExcelGuideDialog) {
        ExamExcelFormatGuideDialog(
            onDismiss = { showExcelGuideDialog = false },
            onExportTemplate = {
                templateExportLauncher.launch("Memorizer_Exam_Template.csv")
            }
        )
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
    examsByCourse: Map<String, List<ExamEntity>>,
    isImporting: Boolean,
    hasSavedDriveUrl: Boolean,
    onToggleEnrollment: (courseId: String, enrolled: Boolean) -> Unit,
    onDeleteCourse: (String) -> Unit,
    onImportExcelClick: () -> Unit,
    onOpenDriveSync: () -> Unit,
    onRefreshDriveCatalog: () -> Unit,
    onOpenGuide: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalAppPalette.current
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
                        text = "${allCourses.size} courses available",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }
                IconButton(onClick = onOpenGuide) {
                    Icon(Icons.Default.Description, contentDescription = "Excel Format", tint = palette.textSecondary)
                }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        if (isImporting) {
            LinearProgressIndicator(color = IndigoPrimary, modifier = Modifier.fillMaxWidth())
        }

        // Compact Import & Drive Actions Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onImportExcelClick,
                enabled = !isImporting,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("enroll_import_excel_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import Excel / CSV", fontFamily = PoppinsFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = if (hasSavedDriveUrl) onRefreshDriveCatalog else onOpenDriveSync,
                enabled = !isImporting,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(0.8.dp, palette.border),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("enroll_drive_link_button")
            ) {
                Icon(Icons.Default.Link, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text(if (hasSavedDriveUrl) "Sync Drive" else "Drive Link", fontFamily = PoppinsFontFamily, fontSize = 12.sp, color = palette.textPrimary)
            }
            if (hasSavedDriveUrl) {
                IconButton(onClick = onOpenDriveSync, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Drive Link", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (allCourses.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.LibraryBooks, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(38.dp))
                        Text("No course catalogs loaded yet", fontFamily = PoppinsFontFamily, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        Text(
                            text = "Import an .xlsx / .csv exam workbook from your phone or paste your Google Drive folder link above.",
                            fontSize = 12.sp,
                            color = palette.textMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                items(allCourses, key = { it.id }) { course ->
                    val courseExams = examsByCourse[course.id].orEmpty()
                    val running = courseExams.count { ExamCodec.resolveEffectiveCategory(it) == "Running" }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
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
                                    text = course.title,
                                    fontFamily = selectFontForText(course.title),
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "${courseExams.size} serial exams · $running running",
                                    fontSize = 11.5.sp,
                                    color = palette.textMuted
                                )
                                if (course.description.isNotBlank()) {
                                    Text(
                                        text = course.description,
                                        fontSize = 11.sp,
                                        color = palette.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onDeleteCourse(course.id) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete course", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                            }

                            Button(
                                onClick = { onToggleEnrollment(course.id, !course.isEnrolled) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (course.isEnrolled) EmeraldSuccess else IndigoPrimary,
                                    contentColor = Color.White
                                ),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(38.dp)
                                    .testTag("toggle_enroll_${course.id}")
                            ) {
                                Text(
                                    text = if (course.isEnrolled) "Enrolled" else "Enroll",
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

@Composable
private fun ExamDetailPopup(
    exam: ExamEntity,
    attempts: List<ExamAttemptEntity>,
    onDismiss: () -> Unit,
    onStartExam: () -> Unit,
    onOpenMarksheet: () -> Unit,
    onUpdateStatus: (String) -> Unit,
    onDeleteExam: () -> Unit
) {
    val palette = LocalAppPalette.current
    var confirmDelete by remember { mutableStateOf(false) }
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

                // Quick Status Switcher for Exam Controller
                Text("Exam Status", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Running", "Archive", "Upcoming").forEach { st ->
                        SettingsCompactFilterPill(
                            label = st,
                            selected = category.equals(st, ignoreCase = true),
                            onClick = { onUpdateStatus(st) }
                        )
                    }
                }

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
                if (confirmDelete) {
                    Text("Confirm delete? This removes the exam and attempt history.", fontSize = 12.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.Medium)
                }
            }
        },
        confirmButton = {
            if (confirmDelete) {
                Button(onClick = onDeleteExam, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)), shape = RoundedCornerShape(8.dp)) {
                    Text("Delete", color = Color.White, fontSize = 12.5.sp)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (attempts.isNotEmpty()) {
                        OutlinedButton(onClick = onOpenMarksheet, shape = RoundedCornerShape(8.dp)) {
                            Text("Marksheet", fontSize = 12.sp, color = IndigoPrimary)
                        }
                    }
                    Button(
                        onClick = onStartExam,
                        enabled = exam.questionCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(if (attempts.isNotEmpty()) "Retake" else "Start", color = Color.White, fontSize = 12.5.sp)
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!confirmDelete) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = Color(0xFFDC2626), fontSize = 12.sp)
                    }
                }
                TextButton(onClick = { if (confirmDelete) confirmDelete = false else onDismiss() }) {
                    Text(if (confirmDelete) "Cancel" else "Close", color = palette.textMuted, fontSize = 12.sp)
                }
            }
        }
    )
}

@Composable
private fun ExamUrlSyncDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSync: (String, Boolean) -> Unit
) {
    val palette = LocalAppPalette.current
    var url by remember { mutableStateOf(initialUrl) }
    var replaceExisting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Sync Exam Courses from Link", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a Google Drive folder link containing course .xlsx files, a Google Sheet link, or a direct .xlsx/.csv file URL.",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("https://drive.google.com/...", fontSize = 12.sp) },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                    Text("Replace existing exam courses", fontSize = 12.5.sp, color = palette.textPrimary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSync(url, replaceExisting) },
                enabled = url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Sync Now", color = Color.White, fontSize = 12.5.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textMuted)
            }
        }
    )
}

@Composable
private fun ExamExcelFormatGuideDialog(
    onDismiss: () -> Unit,
    onExportTemplate: () -> Unit
) {
    val palette = LocalAppPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Exam Course & Routine Excel Guide", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Control Exam Courses, Serial Exams, Routines, and Running/Archive states from Excel or Google Sheets:",
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )

                GuideBlock(
                    title = "1. Master Course Workbook (Recommended)",
                    body = "Put 1 .xlsx file per Course (or add a 'Courses' sheet), an 'Exams' / 'Routine' sheet for serials & schedule, plus matching question sheets.",
                    columns = "Courses sheet (optional):\nCourseTitle | Subtitle | Description | Enrolled\n\nExams / Routine sheet:\nSerial | Course | ExamTitle | Subject | Status (Running/Archive/Upcoming) | Date | StartTime | EndTime | Duration | MarksPerQuestion | NegativeMark | Syllabus | SheetName\n\nQuestion sheet:\nId | ExamTitle | Question | Opt1 | Opt2 | Opt3 | Opt4 | Answer | Explanation | Stem | Marks"
                )

                GuideBlock(
                    title = "2. Single Sheet / CSV Multi-Exam",
                    body = "Include Course, Serial, Status, Date, Syllabus alongside Question columns. Rows with matching Course + ExamTitle group automatically.",
                    columns = "Status accepts: Running, Archive, Upcoming"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onExportTemplate,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Save Sample Template", color = Color.White, fontSize = 12.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = palette.textMuted)
            }
        }
    )
}

@Composable
private fun GuideBlock(title: String, body: String, columns: String) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.background,
        border = BorderStroke(0.6.dp, palette.border.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = IndigoPrimary)
            Text(body, fontSize = 11.5.sp, lineHeight = 16.sp, color = palette.textSecondary)
            Text(columns, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, lineHeight = 15.sp, color = palette.textPrimary)
        }
    }
}
