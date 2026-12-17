package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityPrefsStore
import com.example.data.firebase.PackageAccessResolver
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemoteExamCourseItem
import com.example.data.firebase.RemotePackageAdItem
import com.example.data.model.BookPassageMatch
import com.example.data.model.ExamAggregatedReviewRow
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamCourseLeaderboardEntry
import com.example.data.model.ExamEntity
import com.example.data.model.ExamLeaderboardEntry
import com.example.data.model.ExamQuestionEntity
import com.example.data.model.ExamQuestionFlag
import com.example.data.model.ExamQuestionParticipantStats
import com.example.data.model.ExamQuestionReviewFilter
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.LocalCourseTheme
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.ProvideCourseTheme
import com.example.ui.theme.examFontForText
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
    packageAds: List<RemotePackageAdItem> = emptyList(),
    packageEntitlements: PackageEntitlements = PackageEntitlements(),
    enrollingExamCourseIds: Set<String> = emptySet(),
    isRefreshingCatalog: Boolean = false,
    catalogLoadError: String? = null,
    isUserSignedIn: Boolean = false,
    onRefreshCatalog: () -> Unit = {},
    onOpenLogin: () -> Unit = {},
    onEnrollCatalogCourse: (RemoteExamCourseItem) -> Unit = {},
    onLoadQuestions: suspend (String) -> List<ExamQuestionEntity>,
    onToggleCourseEnrollment: (courseId: String, enrolled: Boolean, keepProgress: Boolean) -> Unit,
    onRecordAttempt: (ExamEntity, ExamAttemptEntity) -> Unit,
    onLoadExamLeaderboard: suspend (ExamEntity) -> Pair<List<ExamLeaderboardEntry>, String?>,
    onLoadCourseLeaderboard: suspend (String) -> Pair<List<ExamCourseLeaderboardEntry>, String?>,
    isExamExplanationExpandedByDefault: Boolean = false,
    questionFlags: Map<String, ExamQuestionFlag> = emptyMap(),
    onUpdateQuestionFlagTags: (ExamEntity, ExamQuestionEntity, List<String>) -> Unit = { _, _, _ -> },
    onLoadAggregatedReviewRows: suspend (List<ExamEntity>) -> List<ExamAggregatedReviewRow> = { emptyList() },
    onLoadExamQuestionStats: (suspend (String) -> Map<String, ExamQuestionParticipantStats>)? = null,
    onFindBookPassages: (suspend (ExamEntity, ExamQuestionEntity) -> List<BookPassageMatch>)? = null,
    onOpenBookPassage: (BookPassageMatch) -> Unit = {},
    onActiveExamStateChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedCourseNav by remember { mutableStateOf<Pair<String, ExamCourseSection>?>(null) }
    var showEnrollCoursesScreen by remember { mutableStateOf(false) }
    var selectedExamForDetail by remember { mutableStateOf<ExamEntity?>(null) }
    var pendingUnenrollCourse by remember { mutableStateOf<ExamCourseEntity?>(null) }

    var activeExam by remember { mutableStateOf<ExamEntity?>(null) }
    var activeExamQuestions by remember { mutableStateOf<List<ExamQuestionEntity>>(emptyList()) }
    var marksheetTarget by remember { mutableStateOf<Pair<ExamEntity, List<ExamQuestionEntity>>?>(null) }
    var leaderboardExam by remember { mutableStateOf<ExamEntity?>(null) }
    var reviewTarget by remember { mutableStateOf<Triple<String, List<ExamEntity>, ExamQuestionReviewFilter>?>(null) }
    var reviewThemePair by remember { mutableStateOf<Pair<String?, Int>>(null to 0) }

    LaunchedEffect(activeExam, marksheetTarget, leaderboardExam, reviewTarget) {
        onActiveExamStateChange(activeExam != null || marksheetTarget != null || leaderboardExam != null || reviewTarget != null)
    }

    val links = remember(examCourses, catalogExamCourses) {
        AdminVisibilityPrefsStore.loadLinksForModule(context, "exam_course")
    }
    val enrolledCourses = remember(examCourses) { examCourses.filter { it.isEnrolled } }

    fun resolveAccentForCourse(course: ExamCourseEntity?): Pair<String?, Int> {
        if (course == null) return null to 0
        val idx = enrolledCourses.indexOfFirst { it.id == course.id }
            .takeIf { it >= 0 }
            ?: examCourses.indexOfFirst { it.id == course.id }.coerceAtLeast(0)
        val liveRemoteAccent = catalogExamCourses
            .firstOrNull { remote -> AdminVisibilityFilter.matchesExamCourse(course, links[course.id], remote) }
            ?.themeAccentHex
            ?.takeIf { it.isNotBlank() }
        val accent = liveRemoteAccent ?: course.themeAccentHex.takeIf { it.isNotBlank() }
        return accent to idx
    }

    fun resolveAccentForExam(exam: ExamEntity): Pair<String?, Int> {
        val course = examCourses.firstOrNull { it.id in exam.effectiveCourseIds() }
        return resolveAccentForCourse(course)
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
        val (accentHex, courseIdx) = resolveAccentForExam(current)
        ProvideCourseTheme(accentHex = accentHex, courseIndex = courseIdx) {
            ExamRunnerScreen(
                exam = current,
                questions = activeExamQuestions,
                onCompleteAttempt = { attempt -> onRecordAttempt(current, attempt) },
                isExplanationExpandedByDefault = isExamExplanationExpandedByDefault,
                questionFlags = questionFlags,
                onUpdateQuestionFlagTags = onUpdateQuestionFlagTags,
                onLoadExamQuestionStats = onLoadExamQuestionStats,
                onFindBookPassages = onFindBookPassages,
                onOpenBookPassage = onOpenBookPassage,
                onExit = {
                    activeExam = null
                    activeExamQuestions = emptyList()
                }
            )
        }
        return
    }

    if (marksheetTarget != null) {
        val (mExam, mQuestions) = marksheetTarget!!
        val (accentHex, courseIdx) = resolveAccentForExam(mExam)
        ProvideCourseTheme(accentHex = accentHex, courseIndex = courseIdx) {
            ExamMarksheetScreen(
                exam = mExam,
                questions = mQuestions,
                attempts = attempts.filter { it.examId == mExam.id },
                onRetakeExam = { launchExam(mExam) },
                isExplanationExpandedByDefault = isExamExplanationExpandedByDefault,
                questionFlags = questionFlags,
                onUpdateQuestionFlagTags = onUpdateQuestionFlagTags,
                onLoadExamQuestionStats = onLoadExamQuestionStats,
                onFindBookPassages = onFindBookPassages,
                onOpenBookPassage = onOpenBookPassage,
                onClose = { marksheetTarget = null }
            )
        }
        return
    }

    if (reviewTarget != null) {
        val (rSubtitle, rExams, rFilter) = reviewTarget!!
        ProvideCourseTheme(accentHex = reviewThemePair.first, courseIndex = reviewThemePair.second) {
            ExamGlobalReviewScreen(
                title = "All Questions",
                subtitle = rSubtitle,
                initialFilter = rFilter,
                exams = rExams,
                questionFlags = questionFlags,
                isExplanationExpandedByDefault = isExamExplanationExpandedByDefault,
                onLoadReviewRows = onLoadAggregatedReviewRows,
                onUpdateQuestionFlagTags = onUpdateQuestionFlagTags,
                onLoadExamQuestionStats = { examId -> onLoadExamQuestionStats?.invoke(examId).orEmpty() },
                onFindBookPassages = onFindBookPassages,
                onOpenBookPassage = onOpenBookPassage,
                onClose = { reviewTarget = null }
            )
        }
        return
    }

    if (leaderboardExam != null) {
        val lExam = leaderboardExam!!
        val (accentHex, courseIdx) = resolveAccentForExam(lExam)
        ProvideCourseTheme(accentHex = accentHex, courseIndex = courseIdx) {
            ExamLeaderboardScreen(
                exam = lExam,
                onLoadLeaderboard = onLoadExamLeaderboard,
                onStartExam = { launchExam(lExam) },
                onClose = { leaderboardExam = null }
            )
        }
        return
    }

    val attemptsByExam = remember(attempts) { attempts.groupBy { it.examId } }
    val examsByCourse = remember(exams, examCourses) {
        val map = linkedMapOf<String, MutableList<ExamEntity>>()
        for (exam in exams) {
            val examCids = exam.effectiveCourseIds()
            val matchedCourseIds = if (examCourses.isNotEmpty()) {
                examCourses
                    .filter { ec ->
                        ec.id in examCids || examCids.any { cid ->
                            PackageAccessResolver.anyIdMatches(ec.id, listOf(cid))
                        }
                    }
                    .map { it.id }
            } else {
                examCids.toList()
            }
            val targets = (matchedCourseIds + examCids).distinct()
            for (cid in targets) {
                val list = map.getOrPut(cid) { mutableListOf() }
                if (list.none { it.id == exam.id }) {
                    list.add(exam)
                }
            }
        }
        map
    }

    val navCourse = selectedCourseNav
    if (navCourse != null) {
        val courseObj = examCourses.firstOrNull { it.id == navCourse.first }
        if (courseObj == null) {
            LaunchedEffect(Unit) { selectedCourseNav = null }
        } else {
            val (accentHex, courseIdx) = resolveAccentForCourse(courseObj)
            ProvideCourseTheme(accentHex = accentHex, courseIndex = courseIdx) {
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
                    onOpenCourseQuestionReview = { filter ->
                        reviewThemePair = accentHex to courseIdx
                        reviewTarget = Triple(courseObj.title, examsByCourse[courseObj.id].orEmpty(), filter)
                    },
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
            }
            return
        }
    }

    ProvideCourseTheme(accentHex = null, courseIndex = 0) {
        val rootTheme = LocalCourseTheme.current
        if (showEnrollCoursesScreen) {
            EnrollCoursesScreen(
                allCourses = examCourses,
                catalogExamCourses = catalogExamCourses,
                enrollingCourseIds = enrollingExamCourseIds,
                examsByCourse = examsByCourse,
                isRefreshing = isRefreshingCatalog,
                catalogLoadError = catalogLoadError,
                isUserSignedIn = isUserSignedIn,
                packageAds = packageAds,
                packageEntitlements = packageEntitlements,
                onToggleEnrollment = { courseId, enrolled ->
                    if (!enrolled) {
                        val target = examCourses.firstOrNull { it.id == courseId }
                        if (target != null) {
                            pendingUnenrollCourse = target
                        } else {
                            onToggleCourseEnrollment(courseId, false, true)
                        }
                    } else {
                        onToggleCourseEnrollment(courseId, true, true)
                    }
                },
                onEnrollCatalogCourse = onEnrollCatalogCourse,
                onRefreshCatalog = onRefreshCatalog,
                onOpenLogin = onOpenLogin,
                onBack = { showEnrollCoursesScreen = false }
            )
        } else {
            val palette = LocalAppPalette.current
            val availableCatalogCount = remember(catalogExamCourses, enrolledCourses, links) {
                catalogExamCourses.count { remote ->
                    enrolledCourses.none { local ->
                        AdminVisibilityFilter.matchesExamCourse(local, links[local.id], remote)
                    }
                }
            }
            val headerAccent = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary
            val enrollPillBg = if (palette.isDark) IndigoPrimary.copy(alpha = 0.22f) else Color(0xFFECECFF)
            val pageBg = if (palette.isDark) palette.background else Color(0xFFFDFDFF)
            val allEnrolledExams = remember(enrolledCourses, examsByCourse, exams) {
                if (enrolledCourses.isNotEmpty()) {
                    enrolledCourses.flatMap { examsByCourse[it.id].orEmpty() }.distinctBy { it.id }
                } else {
                    exams
                }
            }

            Column(
                modifier = modifier
                    .fillMaxSize()
                    .background(pageBg)
                    .testTag("exam_screen")
            ) {
                // Header: "Exams" + soft lavender "Enroll in Courses (N)" pill + Sync icon
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 6.dp, top = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Exams",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 27.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )

                    Surface(
                        onClick = { showEnrollCoursesScreen = true },
                        shape = CircleShape,
                        color = enrollPillBg,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 42.dp)
                            .testTag("exam_enroll_courses_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddCircleOutline,
                                contentDescription = null,
                                tint = headerAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (availableCatalogCount > 0) {
                                    "Enroll in Courses ($availableCatalogCount)"
                                } else {
                                    "Enroll in Courses"
                                },
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = headerAccent,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefreshCatalog,
                        enabled = !isRefreshingCatalog,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("exam_refresh_catalog_button")
                    ) {
                        if (isRefreshingCatalog) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = headerAccent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Sync,
                                contentDescription = "Refresh exam catalog",
                                tint = headerAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Compact equal-width status filter tags (All, Correct, Wrong, Skipped, Flagged)
                ExamQuestionFilterChipRow(
                    selectedFilter = null,
                    onSelectFilter = { filter ->
                        reviewThemePair = null to 0
                        reviewTarget = Triple("All Exam Courses", allEnrolledExams, filter)
                    },
                    modifier = Modifier.padding(bottom = 12.dp),
                    testTagPrefix = "exam_menu_review_chip"
                )

                if (isRefreshingCatalog || enrollingExamCourseIds.isNotEmpty()) {
                    LinearProgressIndicator(
                        color = headerAccent,
                        trackColor = enrollPillBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .height(2.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 28.dp)
                ) {
                    if (enrolledCourses.isEmpty()) {
                        item {
                            ExamSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ExamTintedIconSquare(
                                        icon = Icons.Outlined.School,
                                        size = 48.dp,
                                        iconSize = 24.dp,
                                        cornerRadius = 14.dp,
                                        contentDescription = "No enrolled courses"
                                    )
                                    Text(
                                        text = "No Enrolled Courses",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "Tap Enroll in Courses above to browse active exam batches.",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 13.5.sp,
                                        color = palette.textSecondary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 20.sp
                                    )
                                }
                            }
                        }
                    } else {
                        itemsIndexed(enrolledCourses, key = { _, c -> c.id }) { idx, course ->
                            val (accentHex, resolvedIdx) = resolveAccentForCourse(course)
                            val courseExams = examsByCourse[course.id].orEmpty()
                            ProvideCourseTheme(accentHex = accentHex, courseIndex = if (accentHex != null) resolvedIdx else idx) {
                                ExamCourseCard(
                                    course = course,
                                    courseExams = courseExams,
                                    attemptsByExam = attemptsByExam,
                                    onSelectSection = { sec -> selectedCourseNav = course.id to sec },
                                    onUnenroll = { pendingUnenrollCourse = course }
                                )
                            }
                        }
                    }
                }
            }
        }

        val unenrollTarget = pendingUnenrollCourse
        if (unenrollTarget != null) {
            AlertDialog(
                onDismissRequest = { pendingUnenrollCourse = null },
                containerColor = rootTheme.neutrals.surface,
                shape = RoundedCornerShape(20.dp),
                title = {
                    Text(
                        text = "Unenroll Batch",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp,
                        color = rootTheme.neutrals.textPrimary
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Unenroll from \"${unenrollTarget.title}\"?",
                            fontFamily = examFontForText(unenrollTarget.title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = rootTheme.neutrals.textPrimary
                        )
                        Text(
                            text = "Keep Progress saves your marksheets and attempt history. Delete Progress removes them permanently.",
                            fontFamily = InterFontFamily,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = rootTheme.neutrals.textSecondary
                        )
                    }
                },
                confirmButton = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                val targetId = unenrollTarget.id
                                pendingUnenrollCourse = null
                                onToggleCourseEnrollment(targetId, false, true)
                            },
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("exam_unenroll_keep_progress_btn")
                        ) {
                            Text(
                                "Keep Progress",
                                fontFamily = InterFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = rootTheme.accent
                            )
                        }
                        Button(
                            onClick = {
                                val targetId = unenrollTarget.id
                                pendingUnenrollCourse = null
                                onToggleCourseEnrollment(targetId, false, false)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = rootTheme.neutrals.wrongText,
                                contentColor = rootTheme.neutrals.surface
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("exam_unenroll_delete_all_btn")
                        ) {
                            Text(
                                "Delete",
                                fontFamily = InterFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingUnenrollCourse = null },
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("exam_unenroll_cancel_btn")
                    ) {
                        Text(
                            "Cancel",
                            fontFamily = InterFontFamily,
                            fontSize = 13.sp,
                            color = rootTheme.neutrals.textSecondary
                        )
                    }
                }
            )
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
    val runningCount = remember(courseExams, attemptsByExam, nowMs) {
        courseExams.count {
            ExamCodec.resolveEffectiveCategory(it, nowMs) == "Running" &&
                attemptsByExam[it.id].isNullOrEmpty()
        }
    }
    val archiveCount = remember(courseExams, nowMs) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Archive" }
    }
    val routineCount = remember(courseExams, nowMs) {
        courseExams.count { ExamCodec.resolveEffectiveCategory(it, nowMs) == "Upcoming" }
    }
    val participatedCount = remember(courseExams, attemptsByExam) {
        courseExams.count { exam ->
            attemptsByExam[exam.id]?.any { it.isRunningAttempt } == true
        }
    }
    var showMenu by remember { mutableStateOf(false) }

    val cardShape = RoundedCornerShape(22.dp)
    val shadowMod = if (palette.isDark) {
        Modifier
    } else {
        Modifier.shadow(
            elevation = 6.dp,
            shape = cardShape,
            ambientColor = Color(0x140F172A),
            spotColor = Color(0x100F172A)
        )
    }

    Surface(
        shape = cardShape,
        color = palette.surface,
        border = if (palette.isDark) BorderStroke(1.dp, palette.cardBorder) else BorderStroke(0.5.dp, Color(0xFFF1F5F9)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(shadowMod)
            .testTag("exam_course_card_${course.id}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 2.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = course.title,
                        fontFamily = selectFontForText(course.title),
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${courseExams.size} ${if (courseExams.size == 1) "exam" else "exams"}",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = palette.textSecondary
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
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Unenroll Course", fontFamily = PoppinsFontFamily, fontSize = 13.5.sp) },
                            leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onUnenroll()
                            }
                        )
                    }
                }
            }

            // 5 colorful pastel rounded-square tiles in one row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                ExamCoursePastelTile(
                    label = "Running",
                    icon = Icons.Outlined.PlayCircle,
                    count = runningCount,
                    accentColor = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary,
                    backgroundColor = if (palette.isDark) IndigoPrimary.copy(alpha = 0.20f) else Color(0xFFEEEFFF),
                    badgeBgColor = if (palette.isDark) IndigoPrimary.copy(alpha = 0.35f) else Color(0xFFDCDDFC),
                    onClick = { onSelectSection(ExamCourseSection.RUNNING) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_running_${course.id}"
                )
                ExamCoursePastelTile(
                    label = "Archive",
                    icon = Icons.Outlined.Inventory2,
                    count = archiveCount,
                    accentColor = if (palette.isDark) Color(0xFF7DD3FC) else Color(0xFF0284C7),
                    backgroundColor = if (palette.isDark) Color(0xFF0284C7).copy(alpha = 0.20f) else Color(0xFFE7F6FE),
                    badgeBgColor = if (palette.isDark) Color(0xFF0284C7).copy(alpha = 0.35f) else Color(0xFFCCEAFB),
                    onClick = { onSelectSection(ExamCourseSection.ARCHIVE) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_archive_${course.id}"
                )
                ExamCoursePastelTile(
                    label = "Participated",
                    icon = Icons.AutoMirrored.Outlined.FactCheck,
                    count = participatedCount,
                    accentColor = if (palette.isDark) Color(0xFF6EE7B7) else EmeraldSuccess,
                    backgroundColor = if (palette.isDark) EmeraldSuccess.copy(alpha = 0.20f) else Color(0xFFE7F6F0),
                    badgeBgColor = if (palette.isDark) EmeraldSuccess.copy(alpha = 0.35f) else Color(0xFFC8EDE0),
                    onClick = { onSelectSection(ExamCourseSection.PARTICIPATED) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_participated_${course.id}"
                )
                ExamCoursePastelTile(
                    label = "Routine",
                    icon = Icons.Outlined.CalendarToday,
                    count = routineCount,
                    accentColor = if (palette.isDark) Color(0xFFFCD34D) else AmberWarning,
                    backgroundColor = if (palette.isDark) AmberWarning.copy(alpha = 0.20f) else Color(0xFFFFF5E5),
                    badgeBgColor = if (palette.isDark) AmberWarning.copy(alpha = 0.35f) else Color(0xFFFCE6BF),
                    onClick = { onSelectSection(ExamCourseSection.ROUTINE) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_routine_${course.id}"
                )
                ExamCoursePastelTile(
                    label = "Leaderboard",
                    icon = Icons.Outlined.EmojiEvents,
                    count = 0,
                    accentColor = if (palette.isDark) Color(0xFFF9A8D4) else Color(0xFFDB2777),
                    backgroundColor = if (palette.isDark) Color(0xFFDB2777).copy(alpha = 0.20f) else Color(0xFFFCEEF5),
                    badgeBgColor = if (palette.isDark) Color(0xFFDB2777).copy(alpha = 0.35f) else Color(0xFFFAD8EA),
                    onClick = { onSelectSection(ExamCourseSection.LEADERBOARD) },
                    modifier = Modifier.weight(1f),
                    testTag = "course_grid_leaderboard_${course.id}"
                )
            }
        }
    }
}

@Composable
private fun ExamCoursePastelTile(
    label: String,
    icon: ImageVector,
    count: Int,
    accentColor: Color,
    backgroundColor: Color,
    badgeBgColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = backgroundColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .height(68.dp)
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accentColor,
                    modifier = Modifier.size(19.dp)
                )
                if (count > 0) {
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = badgeBgColor
                    ) {
                        Text(
                            text = "$count",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 10.5.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                letterSpacing = (-0.25).sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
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
    packageAds: List<RemotePackageAdItem> = emptyList(),
    packageEntitlements: PackageEntitlements = PackageEntitlements(),
    onToggleEnrollment: (courseId: String, enrolled: Boolean) -> Unit,
    onEnrollCatalogCourse: (RemoteExamCourseItem) -> Unit,
    onRefreshCatalog: () -> Unit,
    onOpenLogin: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val theme = LocalCourseTheme.current
    val links = remember(allCourses, catalogExamCourses) {
        AdminVisibilityPrefsStore.loadLinksForModule(context, "exam_course")
    }
    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.neutrals.pageBackground)
            .testTag("enroll_courses_screen")
    ) {
        ExamAppBar(
            title = "Enroll in Courses",
            subtitle = "${catalogExamCourses.size} active ${if (catalogExamCourses.size == 1) "batch" else "batches"}",
            onBack = onBack,
            backTestTag = "enroll_back_button",
            applyStatusBarPadding = false,
            trailingContent = {
                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshing,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("enroll_refresh_catalog_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = theme.accent)
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Catalog", tint = theme.accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        )

        if (isRefreshing || enrollingCourseIds.isNotEmpty()) {
            LinearProgressIndicator(
                color = theme.accent,
                trackColor = theme.neutrals.divider,
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                catalogLoadError != null && catalogExamCourses.isEmpty() -> {
                    item {
                        ExamSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ExamTintedIconSquare(
                                    icon = Icons.Outlined.ErrorOutline,
                                    tintOverride = theme.neutrals.wrongText,
                                    backgroundOverride = theme.neutrals.wrongTint,
                                    size = 48.dp,
                                    iconSize = 22.dp,
                                    cornerRadius = 14.dp
                                )
                                Text("Catalog Unavailable", fontFamily = InterFontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.neutrals.textPrimary)
                                Text(catalogLoadError, fontFamily = InterFontFamily, fontSize = 13.sp, color = theme.neutrals.textSecondary, textAlign = TextAlign.Center)
                                ExamPrimaryButton(
                                    label = "Retry",
                                    onClick = onRefreshCatalog,
                                    modifier = Modifier.widthIn(min = 140.dp)
                                )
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
                            CircularProgressIndicator(color = theme.accent)
                            Text("Loading active batches...", fontFamily = InterFontFamily, fontSize = 13.sp, color = theme.neutrals.textSecondary)
                        }
                    }
                }
                catalogExamCourses.isEmpty() -> {
                    item {
                        val hasPaidExamPackages = packageAds.any {
                            it.isActive && !it.isFreePackage && (it.examCourseIds.isNotEmpty() || it.examIds.isNotEmpty())
                        }
                        ExamSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ExamTintedIconSquare(Icons.AutoMirrored.Outlined.LibraryBooks, size = 48.dp, iconSize = 22.dp, cornerRadius = 14.dp)
                                Text("No Accessible Exam Batches", fontFamily = InterFontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.neutrals.textPrimary)
                                Text(
                                    text = if (hasPaidExamPackages) {
                                        "Only batches in Free or Purchased Packages appear here. Unlock more from Packages on Home."
                                    } else {
                                        "Exam batches included in active Free or Purchased Packages will appear here."
                                    },
                                    fontFamily = InterFontFamily,
                                    fontSize = 13.sp,
                                    color = theme.neutrals.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                else -> {
                    itemsIndexed(catalogExamCourses.distinctBy { it.id }, key = { _, rc -> rc.id }) { idx, remoteCourse ->
                        val matchedLocal = allCourses.firstOrNull { local ->
                            AdminVisibilityFilter.matchesExamCourse(local, links[local.id], remoteCourse)
                        }
                        val isEnrolled = matchedLocal?.isEnrolled == true
                        val isEnrolling = remoteCourse.id in enrollingCourseIds
                        val blockingPackage = remember(remoteCourse, packageAds, packageEntitlements, isEnrolled) {
                            PackageAccessResolver.findBlockingPackageForExamCourse(
                                item = remoteCourse,
                                packages = packageAds,
                                entitlements = packageEntitlements,
                                alreadyEnrolledLocally = isEnrolled
                            )
                        }
                        val localExams = if (matchedLocal != null) examsByCourse[matchedLocal.id].orEmpty() else emptyList()
                        val subtitleLine = when {
                            blockingPackage != null -> "Included in ${blockingPackage.title}"
                            localExams.isNotEmpty() -> "${localExams.size} exams"
                            remoteCourse.description.isNotBlank() -> remoteCourse.description
                            remoteCourse.subtitle.isNotBlank() -> remoteCourse.subtitle
                            else -> "Active batch"
                        }

                        ProvideCourseTheme(
                            accentHex = remoteCourse.themeAccentHex.ifBlank { matchedLocal?.themeAccentHex },
                            courseIndex = idx
                        ) {
                            val itemTheme = LocalCourseTheme.current
                            ExamSurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("catalog_exam_course_${remoteCourse.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ExamTintedIconSquare(
                                        icon = when {
                                            isEnrolled -> Icons.Outlined.CheckCircle
                                            blockingPackage != null -> Icons.Outlined.Lock
                                            else -> Icons.Outlined.MenuBook
                                        },
                                        size = 40.dp,
                                        iconSize = 20.dp,
                                        cornerRadius = 12.dp
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = remoteCourse.title,
                                            fontFamily = examFontForText(remoteCourse.title),
                                            fontSize = 15.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = itemTheme.neutrals.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitleLine,
                                            fontFamily = examFontForText(subtitleLine),
                                            fontSize = 12.5.sp,
                                            color = itemTheme.neutrals.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    when {
                                        blockingPackage != null -> {
                                            Surface(
                                                onClick = {
                                                    if (blockingPackage.actionUrl.isNotBlank()) {
                                                        openExternalPackageCheckoutUrl(context, blockingPackage.actionUrl)
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                color = itemTheme.neutrals.cellFill,
                                                modifier = Modifier
                                                    .heightIn(min = 40.dp)
                                                    .testTag("unlock_exam_course_${remoteCourse.id}")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = itemTheme.accent, modifier = Modifier.size(14.dp))
                                                    Text(
                                                        text = "Unlock",
                                                        fontFamily = InterFontFamily,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = itemTheme.neutrals.bodyOnCell
                                                    )
                                                }
                                            }
                                        }
                                        else -> {
                                            Surface(
                                                onClick = {
                                                    if (isEnrolled && matchedLocal != null) {
                                                        onToggleEnrollment(matchedLocal.id, false)
                                                    } else {
                                                        onEnrollCatalogCourse(remoteCourse)
                                                    }
                                                },
                                                enabled = !isEnrolling,
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (isEnrolled) itemTheme.neutrals.correctTint else itemTheme.accent,
                                                modifier = Modifier
                                                    .heightIn(min = 40.dp)
                                                    .testTag("toggle_enroll_${remoteCourse.id}")
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (isEnrolling) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(14.dp),
                                                            strokeWidth = 2.dp,
                                                            color = if (isEnrolled) itemTheme.neutrals.correctText else itemTheme.onAccent
                                                        )
                                                    } else {
                                                        Text(
                                                            text = if (isEnrolled) "Enrolled" else "Enroll",
                                                            fontFamily = InterFontFamily,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (isEnrolled) itemTheme.neutrals.correctText else itemTheme.onAccent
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
    val theme = LocalCourseTheme.current
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }
    val category = remember(exam, exam.examDate, exam.status) { ExamCodec.resolveEffectiveCategory(exam) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.neutrals.surface,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ExamTintedIconSquare(
                    icon = Icons.Outlined.Assignment,
                    size = 40.dp,
                    iconSize = 20.dp,
                    cornerRadius = 12.dp
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExamSmallCapsLabel("#${exam.serialNumber.toString().padStart(2, '0')} · ${exam.subject}")
                    Text(
                        text = exam.title,
                        fontFamily = examFontForText(exam.title),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExamDetailStatCell("${exam.questionCount}", "Questions", Modifier.weight(1f))
                    ExamDetailStatCell("${exam.durationMinutes}m", "Duration", Modifier.weight(1f))
                    ExamDetailStatCell(
                        value = "+${formatExamMark(exam.marksPerQuestion)}",
                        label = if (exam.negativeMarkPerWrong > 0.0) "-${formatExamMark(exam.negativeMarkPerWrong)} neg" else "No neg",
                        modifier = Modifier.weight(1f)
                    )
                }

                if (exam.examDate.isNotBlank()) {
                    Text(
                        text = "Date: ${exam.examDate.trim()}",
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        color = theme.neutrals.textSecondary
                    )
                }
                if (exam.syllabus.isNotBlank()) {
                    Text(
                        text = "Syllabus: ${exam.syllabus}",
                        fontFamily = examFontForText(exam.syllabus),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = theme.neutrals.textSecondary
                    )
                }
                if (exam.instruction.isNotBlank()) {
                    ExamInstructionNoticeCard(
                        instruction = exam.instruction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("exam_detail_instruction_banner")
                    )
                }

                if (attempts.isNotEmpty()) {
                    HorizontalDivider(thickness = 1.dp, color = theme.neutrals.divider)
                    Text(
                        text = "Recent Attempts (${attempts.size})",
                        fontFamily = InterFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.neutrals.textPrimary
                    )
                    attempts.take(3).forEach { att ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                dateFmt.format(Date(att.attemptedAt)),
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp,
                                color = theme.neutrals.textSecondary
                            )
                            Text(
                                text = "${formatExamMark(att.obtainedMarks)}/${formatExamMark(att.totalMarks)}",
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (att.passed) theme.neutrals.correctText else theme.neutrals.wrongText
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (attempts.isNotEmpty()) {
                    ExamSecondaryButton(
                        label = "Marksheet",
                        onClick = onOpenMarksheet,
                        modifier = Modifier.weight(1f)
                    )
                }
                val canStart = exam.questionCount > 0 && category != "Upcoming"
                ExamPrimaryButton(
                    label = when {
                        category == "Upcoming" -> "Scheduled"
                        attempts.isNotEmpty() -> "Retake"
                        else -> "Start"
                    },
                    enabled = canStart,
                    onClick = onStartExam,
                    modifier = Modifier.weight(1f)
                )
            }
        },
        dismissButton = null
    )
}

@Composable
private fun ExamDetailStatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val theme = LocalCourseTheme.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = theme.neutrals.cellFill,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontFamily = InterFontFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = theme.neutrals.textPrimary,
                maxLines = 1
            )
            Text(
                text = label,
                fontFamily = InterFontFamily,
                fontSize = 11.sp,
                color = theme.neutrals.textSecondary,
                maxLines = 1
            )
        }
    }
}
