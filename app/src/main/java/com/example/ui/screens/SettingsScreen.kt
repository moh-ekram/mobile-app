package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import coil.compose.AsyncImage
import com.example.data.model.ArticleEntity
import com.example.data.model.BookEntity
import com.example.data.model.CourseEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.UserProgressEntity
import com.example.data.model.UserSession
import com.example.data.model.VocabularyWordEntity
import com.example.data.repository.DriveSyncSummary
import com.example.data.repository.LocalCourseFileInput
import com.example.data.sync.DiscoveredDriveFile
import com.example.notification.NotificationHelper
import com.example.ui.components.MinimalAllToggleTile
import com.example.ui.components.MinimalOptionGrid
import com.example.ui.components.MinimalStatusIconRow
import com.example.ui.components.buildStandardStatusOptions
import com.example.ui.components.resolveAvailablePlacesForCourse
import com.example.ui.theme.*
import com.example.ui.util.ApkShareHelper
import com.example.ui.util.AutoPronunciationPrefs
import com.example.widget.DailyVocabWidgetProvider
import com.example.widget.ConfusionSetWidgetProvider
import com.example.data.engine.ConfusionSetCacheManager
import com.example.data.backup.DriveAuthOutcome
import com.example.data.backup.DriveBackupDomain
import com.example.data.backup.DriveFolderUploader
import com.example.data.backup.DriveUploadedFileInfo
import com.example.data.backup.GoogleDriveBackupUiState
import com.example.data.engine.ConfusionSimilarityEngine
import com.example.data.local.AppDatabase
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    user: UserSession?,
    progress: UserProgressEntity?,
    backupDirectoryPath: String,
    customBackupTreeUri: String? = null,
    words: List<VocabularyWordEntity> = emptyList(),
    questions: List<QuestionBankEntity> = emptyList(),
    courses: List<CourseEntity> = emptyList(),
    articles: List<ArticleEntity> = emptyList(),
    books: List<BookEntity> = emptyList(),
    activeCourseId: String = "",
    selectedCourseIds: Set<String> = emptySet(),
    isDarkTheme: Boolean = false,
    isFlipAnimationEnabled: Boolean = true,
    isFocusMode: Boolean = false,
    isHapticEnabled: Boolean = true,
    isSyncingDrive: Boolean = false,
    isSyncingArticles: Boolean = false,
    driveSyncUrl: String = "",
    driveSyncSummary: DriveSyncSummary? = null,
    driveCourses: List<DiscoveredDriveFile> = emptyList(),
    isRefreshingDriveCourses: Boolean = false,
    downloadingCourseFileIds: Set<String> = emptySet(),
    initialTab: Int = 0,
    initialLibrarySection: String = "courses",
    onToggleDarkTheme: (Boolean) -> Unit = {},
    onToggleFlipAnimation: (Boolean) -> Unit = {},
    onToggleFocusMode: (Boolean) -> Unit = {},
    onToggleHaptic: (Boolean) -> Unit = {},
    onSetCustomBackupTreeUri: (Uri) -> Unit = {},
    onManualBackup: () -> Unit = {},
    onBackupToDriveDirect: () -> Unit = {},
    onRestoreFromDriveDirect: () -> Unit = {},
    onRefreshWidget: () -> Unit = {},
    onExportToUri: (Uri) -> Unit = {},
    onRestoreFromUri: (Uri) -> Unit = {},
    onRefreshDriveCourses: () -> Unit = {},
    onDownloadDriveCourse: (DiscoveredDriveFile) -> Unit = {},
    onRestoreBackup: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateProfile: (displayName: String, avatarUri: String?, targetExam: String, dailyGoal: Int, bio: String) -> Unit = { _, _, _, _, _ -> },
    onLogout: () -> Unit = {},
    onToggleCourseSelection: (String) -> Unit = {},
    onSelectAllCourses: () -> Unit = {},
    onDeselectAllCourses: () -> Unit = {},
    onSyncFromDrive: (String, Boolean) -> Unit = { _, _ -> },
    onSyncCoursesDirect: () -> Unit = {},
    onBatchImportFiles: (List<LocalCourseFileInput>, Boolean) -> Unit = { _, _ -> },
    onClearDriveSummary: () -> Unit = {},
    onCreateCourse: (String, String?, String?, Boolean) -> Unit = { _, _, _, _ -> },
    onSelectCourse: (String) -> Unit = {},
    onDeleteCourse: (String, Boolean) -> Unit = { _, _ -> },
    onAddWord: (VocabularyWordEntity) -> Unit = {},
    onUpdateWord: (VocabularyWordEntity) -> Unit = {},
    onUpdateCourse: (String, String, String?) -> Unit = { _, _, _ -> },
    onDeleteWord: (String) -> Unit = {},
    onDeleteWords: (List<String>) -> Unit = {},
    onUpdateGroupForWords: (List<String>, String) -> Unit = { _, _ -> },
    onMoveWordsToCourse: (List<String>, String) -> Unit = { _, _ -> },
    onUpdateStatusForWords: (List<String>, String) -> Unit = { _, _ -> },
    onReportWord: (String, Boolean, String?) -> Unit = { _, _, _ -> },
    onDeleteQuestion: (String) -> Unit = {},
    onUpdateQuestion: (QuestionBankEntity) -> Unit = {},
    onUpdateQuestionStatus: (String, String) -> Unit = { _, _ -> },
    onRenameQuestionBank: (String, String) -> Unit = { _, _ -> },
    onDeleteQuestionBank: (String) -> Unit = {},
    onClearAllQB: () -> Unit = {},
    onSyncQuestionBankDirect: () -> Unit = {},
    onSyncArticles: () -> Unit = {},
    onOpenArticle: (ArticleEntity) -> Unit = {},
    onDeleteArticle: (String) -> Unit = {},
    onOpenBook: (BookEntity) -> Unit = {},
    onReindexBook: (String) -> Unit = {},
    onDeleteBook: (BookEntity) -> Unit = {},
    onImportCourse: (String, Boolean, String, String?) -> Unit = { _, _, _, _ -> },
    onImportQB: (String) -> Unit = {},
    qbSyncUrl: String = "",
    isSyncingQB: Boolean = false,
    isSyncingCloud: Boolean = false,
    lastCloudSyncAt: Long = 0L,
    onSyncCloudNow: () -> Unit = {},
    onImportQBFromUrl: (String, Boolean) -> Unit = { _, _ -> },
    onImportQBBytes: (ByteArray, String, Boolean) -> Unit = { _, _, _ -> },
    onExportQBProgressToUri: (Uri) -> Unit = {},
    onRestoreQBProgress: (ByteArray) -> Unit = {},
    googleDriveBackupState: GoogleDriveBackupUiState = GoogleDriveBackupUiState(),
    onConnectGoogleDrive: () -> Unit = {},
    onDisconnectGoogleDrive: () -> Unit = {},
    onToggleAutoDriveBackup: (Boolean) -> Unit = {},
    onToggleAutoDriveRestorePrompt: (Boolean) -> Unit = {},
    onBackupToGoogleDriveNow: () -> Unit = {},
    onCheckRestoreFromGoogleDrive: () -> Unit = {},
    onResetData: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val coroutineScope = rememberCoroutineScope()

    // Dialog states
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showCreateCourseDialog by remember { mutableStateOf(false) }
    var showAddWordDialog by remember { mutableStateOf(false) }
    var showDriveSyncDialog by remember { mutableStateOf(false) }
    var showQbSyncDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var restoreText by remember { mutableStateOf("") }
    var wordBeingEdited by remember { mutableStateOf<VocabularyWordEntity?>(null) }
    var courseBeingEdited by remember { mutableStateOf<CourseEntity?>(null) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }

    // File picker for Question Bank (CSV/JSON/Excel)
    val qbFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var fileName = "qb_${System.currentTimeMillis()}"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1 && cursor.moveToFirst()) {
                        fileName = cursor.getString(nameIndex)
                    }
                }
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    onImportQBBytes(bytes, fileName, false)
                    Toast.makeText(context, "Processing Question Bank file...", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to read file: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Multi-file picker for batch courses
    val batchFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val fileInputs = mutableListOf<LocalCourseFileInput>()
            for (uri in uris) {
                try {
                    var fileName = "Course_${System.currentTimeMillis()}"
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1 && cursor.moveToFirst()) {
                            fileName = cursor.getString(nameIndex)
                        }
                    }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    if (bytes != null && bytes.isNotEmpty()) {
                        fileInputs.add(LocalCourseFileInput(fileName, bytes))
                    }
                } catch (_: Exception) {}
            }
            if (fileInputs.isNotEmpty()) {
                onBatchImportFiles(fileInputs, true)
            }
        }
    }

    // SAF Document Launchers
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (_: Exception) {}
            onSetCustomBackupTreeUri(uri)
        }
    }

    val driveExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) onExportToUri(uri)
    }

    val driveRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onRestoreFromUri(uri)
    }

    val qbProgressExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) onExportQBProgressToUri(uri)
    }

    val qbProgressRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    onRestoreQBProgress(bytes)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to read file: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Settings tabs definition: General, Library (Courses, Vocabulary, Q. Bank, Articles, Books), Widgets & Alerts, Backup
    val tabs = listOf(
        SettingsTabItem("General", Icons.Default.Tune),
        SettingsTabItem("Library", Icons.Default.FolderCopy),
        SettingsTabItem("Widgets & Alerts", Icons.Default.Widgets),
        SettingsTabItem("Backup", Icons.Default.CloudSync)
    )

    val pagerState = rememberPagerState(initialPage = initialTab.coerceIn(0, tabs.size - 1)) { tabs.size }

    LaunchedEffect(initialTab) {
        if (initialTab in 0 until tabs.size && pagerState.currentPage != initialTab) {
            pagerState.animateScrollToPage(initialTab)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Minimal Borderless Tab Row
        ScrollableTabRow(
            selectedTabIndex = pagerState.currentPage,
            containerColor = palette.background,
            contentColor = IndigoPrimary,
            edgePadding = 12.dp,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[pagerState.currentPage]),
                    color = IndigoPrimary,
                    height = 1.5.dp
                )
            },
            divider = { HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.45f)) }
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = pagerState.currentPage == index
                Tab(
                    selected = selected,
                    onClick = {
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(index)
                        }
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("settings_tab_${tab.title.lowercase().replace(" ", "_").replace(".", "")}"),
                    text = {
                        Text(
                            text = tab.title,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            fontFamily = PoppinsFontFamily,
                            color = if (selected) IndigoPrimary else palette.textMuted,
                            maxLines = 1
                        )
                    }
                )
            }
        }

        // Swipeable Tab Content with HorizontalPager
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) { page ->
            when (page) {
                0 -> GeneralSettingsTab(
                    user = user,
                    progress = progress,
                    courses = courses,
                    activeCourseId = activeCourseId,
                    words = words,
                    isDarkTheme = isDarkTheme,
                    onToggleDarkTheme = onToggleDarkTheme,
                    onEditProfile = { showEditProfileDialog = true },
                    onUpdateProfile = onUpdateProfile,
                    onLogout = onLogout
                )
                1 -> SettingsContentLibraryTab(
                    initialSection = initialLibrarySection,
                    courses = courses,
                    activeCourseId = activeCourseId,
                    words = words,
                    questions = questions,
                    articles = articles,
                    books = books,
                    isSyncingDrive = isSyncingDrive,
                    isSyncingQB = isSyncingQB,
                    isSyncingArticles = isSyncingArticles,
                    onSelectCourse = onSelectCourse,
                    onCreateCourse = { title, desc -> onCreateCourse(title, desc, null, false) },
                    onUpdateCourse = onUpdateCourse,
                    onDeleteCourse = onDeleteCourse,
                    onSyncCourses = onSyncCoursesDirect,
                    onBatchImportClick = { batchFilePicker.launch("*/*") },
                    onAddWordClick = { showAddWordDialog = true },
                    onEditWordClick = { wordBeingEdited = it },
                    onUpdateStatusForWords = onUpdateStatusForWords,
                    onReportWord = onReportWord,
                    onDeleteWord = onDeleteWord,
                    onSyncQuestionBank = onSyncQuestionBankDirect,
                    onImportQBFileClick = { qbFilePicker.launch("*/*") },
                    onUpdateQuestion = onUpdateQuestion,
                    onUpdateQuestionStatus = onUpdateQuestionStatus,
                    onDeleteQuestion = onDeleteQuestion,
                    onRenameQuestionBank = onRenameQuestionBank,
                    onDeleteQuestionBank = onDeleteQuestionBank,
                    onClearAllQB = onClearAllQB,
                    onSyncArticles = onSyncArticles,
                    onOpenArticle = onOpenArticle,
                    onDeleteArticle = onDeleteArticle,
                    onOpenBook = onOpenBook,
                    onReindexBook = onReindexBook,
                    onDeleteBook = onDeleteBook
                )
                2 -> WidgetsAndAlertsTab(
                    courses = courses,
                    words = words,
                    onRefreshWidget = onRefreshWidget
                )
                3 -> BackupSettingsTab(
                    user = user,
                    progress = progress,
                    backupDirectoryPath = backupDirectoryPath,
                    customBackupTreeUri = customBackupTreeUri,
                    courses = courses,
                    words = words,
                    isSyncingCloud = isSyncingCloud,
                    lastCloudSyncAt = lastCloudSyncAt,
                    onSyncCloudNow = onSyncCloudNow,
                    onSignInFromGuest = onLogout,
                    onSelectFolder = { folderPickerLauncher.launch(null) },
                    onManualBackup = onManualBackup,
                    onBackupToDriveDirect = onBackupToDriveDirect,
                    onRestoreFromDriveDirect = onRestoreFromDriveDirect,
                    onExportFile = { driveExportLauncher.launch("memorizer_backup_${System.currentTimeMillis()}.json") },
                    onRestoreFile = { driveRestoreLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                    onDirectPasteRestore = { showRestoreDialog = true },
                    onResetData = { showResetConfirmDialog = true },
                    onImportQBClick = { showQbSyncDialog = true },
                    onExportQBProgress = { qbProgressExportLauncher.launch("qb_progress_${System.currentTimeMillis()}.json") },
                    onRestoreQBProgress = { qbProgressRestoreLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                    googleDriveBackupState = googleDriveBackupState,
                    onConnectGoogleDrive = onConnectGoogleDrive,
                    onDisconnectGoogleDrive = onDisconnectGoogleDrive,
                    onToggleAutoDriveBackup = onToggleAutoDriveBackup,
                    onToggleAutoDriveRestorePrompt = onToggleAutoDriveRestorePrompt,
                    onBackupToGoogleDriveNow = onBackupToGoogleDriveNow,
                    onCheckRestoreFromGoogleDrive = onCheckRestoreFromGoogleDrive
                )
            }
        }
    }

    // Dialogs
    if (showEditProfileDialog && user != null) {
        EditProfileModal(
            currentName = user.displayName,
            currentAvatar = user.avatarUri,
            currentTargetExam = user.targetExam,
            currentGoal = user.dailyWordGoal,
            currentBio = user.bio,
            onDismiss = { showEditProfileDialog = false },
            onSave = { name, avatar, exam, goal, bio ->
                onUpdateProfile(name, avatar, exam, goal, bio)
                showEditProfileDialog = false
            }
        )
    }

    if (showCreateCourseDialog) {
        CompactCreateCourseModal(
            onDismiss = { showCreateCourseDialog = false },
            onCreate = { title, desc, fileContent, isJson ->
                onCreateCourse(title, desc, fileContent, isJson)
                showCreateCourseDialog = false
            }
        )
    }

    if (courseBeingEdited != null) {
        CompactEditCourseModal(
            course = courseBeingEdited!!,
            onDismiss = { courseBeingEdited = null },
            onSave = { id, title, desc ->
                onUpdateCourse(id, title, desc)
                courseBeingEdited = null
            }
        )
    }

    if (showAddWordDialog) {
        CompactWordModal(
            initialWord = null,
            activeCourseId = activeCourseId,
            courses = courses,
            onDismiss = { showAddWordDialog = false },
            onSave = { word ->
                onAddWord(word)
                showAddWordDialog = false
            }
        )
    }

    if (wordBeingEdited != null) {
        CompactWordModal(
            initialWord = wordBeingEdited,
            activeCourseId = activeCourseId,
            courses = courses,
            onDismiss = { wordBeingEdited = null },
            onSave = { word ->
                onUpdateWord(word)
                wordBeingEdited = null
            }
        )
    }

    if (showDriveSyncDialog) {
        CompactDriveSyncModal(
            initialUrl = driveSyncUrl,
            isSyncing = isSyncingDrive,
            onDismiss = { showDriveSyncDialog = false },
            onSync = { url, preserve ->
                onSyncFromDrive(url, preserve)
                showDriveSyncDialog = false
            }
        )
    }

    if (showQbSyncDialog) {
        CompactQbSyncModal(
            initialUrl = qbSyncUrl,
            isSyncing = isSyncingQB,
            onDismiss = { showQbSyncDialog = false },
            onSync = { url, clearExisting ->
                onImportQBFromUrl(url, clearExisting)
                showQbSyncDialog = false
            }
        )
    }

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            title = { Text("Paste JSON Backup", fontWeight = FontWeight.SemiBold, fontSize = 16.sp) },
            text = {
                Column {
                    TextField(
                        value = restoreText,
                        onValueChange = { restoreText = it },
                        placeholder = { Text("Paste JSON string here...", fontSize = 13.sp, color = palette.textMuted) },
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        colors = minimalTextFieldColors(palette),
                        textStyle = LocalTextStyle.current.copy(fontSize = 12.5.sp)
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.5f))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (restoreText.isNotBlank()) {
                            onRestoreBackup(restoreText, true)
                            showRestoreDialog = false
                            restoreText = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Restore", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreDialog = false }) { Text("Cancel", color = palette.textMuted) }
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            containerColor = palette.surface,
            title = { Text("Reset to Sample Data", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Color(0xFFDC2626)) },
            text = { Text("Reset all courses, words, and question banks back to default sample content? Custom progress will be replaced.", fontSize = 13.sp, color = palette.textSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onResetData()
                        showResetConfirmDialog = false
                        Toast.makeText(context, "Data reset to sample", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Reset", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) { Text("Cancel", color = palette.textMuted) }
            }
        )
    }
}

// ----------------------------------------------------
// TAB 0: General & Profile
// ----------------------------------------------------
@Composable
private fun GeneralSettingsTab(
    user: UserSession?,
    progress: UserProgressEntity?,
    courses: List<CourseEntity>,
    activeCourseId: String,
    words: List<VocabularyWordEntity>,
    isDarkTheme: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    onEditProfile: () -> Unit,
    onUpdateProfile: (String, String?, String, Int, String) -> Unit,
    onLogout: () -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            onUpdateProfile(
                user?.displayName ?: "Guest",
                uri.toString(),
                user?.targetExam ?: "GRE / IELTS",
                user?.dailyWordGoal ?: 20,
                user?.bio ?: ""
            )
        }
    }

    val accountSubtitle = when {
        user?.authMethod == "email" && !user.email.isNullOrBlank() -> user.email
        user?.authMethod == "phone" && user.phoneNumber.isNotBlank() -> user.phoneNumber
        user?.isGoogleUser == true -> user.email ?: "Google account"
        user?.isGuest == true -> "Guest session"
        else -> user?.email ?: "Local account"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        // Minimal borderless Profile header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp)
                    .testTag("centered_profile_section"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .clickable {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (!user?.avatarUri.isNullOrBlank()) {
                        AsyncImage(
                            model = user.avatarUri,
                            contentDescription = "Profile photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.textMuted.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (user?.displayName?.take(1) ?: "U").uppercase(),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 24.sp,
                                color = palette.textPrimary
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user?.displayName ?: "Guest",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = accountSubtitle,
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onEditProfile,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = IndigoPrimary.copy(alpha = 0.12f),
                        contentColor = IndigoPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Edit",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Clean borderless stats row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MinimalStatColumn(
                    value = "${progress?.streakDays ?: 1}d",
                    label = "Streak",
                    modifier = Modifier.weight(1f)
                )
                MinimalStatColumn(
                    value = "${progress?.knowCount ?: 0}",
                    label = "Mastered",
                    modifier = Modifier.weight(1f)
                )
                MinimalStatColumn(
                    value = "${progress?.quizTotalScore ?: 0}",
                    label = "Score",
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Appearance section
        item {
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = "APPEARANCE",
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = palette.textMuted,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            SettingSwitchRow(
                icon = Icons.Default.DarkMode,
                title = "Dark Theme",
                checked = isDarkTheme,
                onCheckedChange = onToggleDarkTheme
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Flashcard Auto Pronunciation (Active course available Place labels multi-selectable grid)
        item {
            val ctx = LocalContext.current
            val activeCourse = remember(courses, activeCourseId) {
                courses.firstOrNull { it.id == activeCourseId } ?: courses.firstOrNull()
            }
            val availablePlaces by produceState(
                initialValue = remember(activeCourse?.id, activeCourse?.columnHeadersJson) {
                    resolveAvailablePlacesForCourse(activeCourse, emptyList())
                },
                key1 = activeCourse?.id,
                key2 = activeCourse?.columnHeadersJson,
                key3 = words.size
            ) {
                value = withContext(Dispatchers.Default) {
                    val activeWords = if (activeCourse == null) {
                        words
                    } else {
                        words.filter { it.courseId == activeCourse.id }.ifEmpty { words }
                    }
                    resolveAvailablePlacesForCourse(activeCourse, activeWords)
                }
            }
            val labelByPlace = remember(availablePlaces) {
                availablePlaces.associate { it.placeNumber to it.label }
            }

            var autoPronounceEnabled by remember {
                mutableStateOf(AutoPronunciationPrefs.isEnabled(ctx))
            }
            var selectedPlaces by remember {
                mutableStateOf(AutoPronunciationPrefs.getSelectedPlaces(ctx))
            }
            val activeSummary = remember(autoPronounceEnabled, selectedPlaces, labelByPlace) {
                val visibleSelected = selectedPlaces.filter { it in labelByPlace.keys }.sorted()
                if (!autoPronounceEnabled || visibleSelected.isEmpty()) {
                    val frontLabel = labelByPlace[1] ?: "Place 1"
                    "Off · $frontLabel speaks on front, others on back"
                } else {
                    val parts = mutableListOf<String>()
                    if (1 in visibleSelected) {
                        parts.add("Front: ${labelByPlace[1] ?: "Place 1"}")
                    }
                    val backLabels = visibleSelected
                        .filter { it in 2..6 }
                        .mapNotNull { labelByPlace[it] }
                    if (backLabels.isNotEmpty()) {
                        parts.add("Back: ${backLabels.joinToString(", ")}")
                    }
                    parts.joinToString(" · ")
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "FLASHCARD AUDIO",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = palette.textMuted
                )
                if (activeCourse != null) {
                    Text(
                        text = activeCourse.title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable {
                        val next = !autoPronounceEnabled
                        if (next && selectedPlaces.none { it in labelByPlace.keys }) {
                            val defaultPlace = availablePlaces.firstOrNull()?.placeNumber ?: 1
                            AutoPronunciationPrefs.setSelectedPlaces(ctx, selectedPlaces + defaultPlace)
                        }
                        AutoPronunciationPrefs.setEnabled(ctx, next)
                        autoPronounceEnabled = AutoPronunciationPrefs.isEnabled(ctx)
                        selectedPlaces = AutoPronunciationPrefs.getSelectedPlaces(ctx)
                    }
                    .padding(vertical = 8.dp)
                    .testTag("settings_auto_pronunciation_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "Auto Pronunciation",
                    tint = if (autoPronounceEnabled) IndigoPrimary else palette.textMuted,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto Pronunciation",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = activeSummary,
                        fontSize = 11.5.sp,
                        color = if (autoPronounceEnabled) IndigoPrimary else palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = autoPronounceEnabled,
                    onCheckedChange = { next ->
                        if (next && selectedPlaces.none { it in labelByPlace.keys }) {
                            val defaultPlace = availablePlaces.firstOrNull()?.placeNumber ?: 1
                            AutoPronunciationPrefs.setSelectedPlaces(ctx, selectedPlaces + defaultPlace)
                        }
                        AutoPronunciationPrefs.setEnabled(ctx, next)
                        autoPronounceEnabled = AutoPronunciationPrefs.isEnabled(ctx)
                        selectedPlaces = AutoPronunciationPrefs.getSelectedPlaces(ctx)
                    },
                    modifier = Modifier.testTag("settings_auto_pronunciation_switch")
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
            ) {
                val adaptiveColumns = when {
                    availablePlaces.size <= 1 -> 1
                    availablePlaces.size == 2 || availablePlaces.size == 4 -> 2
                    maxWidth < 340.dp -> 2
                    else -> 3
                }
                MinimalOptionGrid(
                    items = availablePlaces,
                    columns = adaptiveColumns,
                    itemLabel = { option -> option.label },
                    itemSubtitle = { option -> if (option.placeNumber == 1) "Front" else "Back" },
                    isItemSelected = { option -> autoPronounceEnabled && option.placeNumber in selectedPlaces },
                    onItemClick = { option ->
                        val (nextEnabled, nextPlaces) = AutoPronunciationPrefs.togglePlace(ctx, option.placeNumber)
                        autoPronounceEnabled = nextEnabled
                        selectedPlaces = nextPlaces
                    },
                    showCheckWhenSelected = true,
                    spacing = 8.dp,
                    minTileHeight = 50.dp,
                    modifier = Modifier.testTag("settings_auto_pronunciation_places_grid")
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Share App (APK File) - borderless flat rows
        item {
            Spacer(modifier = Modifier.height(22.dp))
            ShareAppApkCard(palette = palette, accountEmail = user?.email)
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // Account / Sign Out
        item {
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = "ACCOUNT",
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = palette.textMuted,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            if (user?.isGuest == true) {
                Button(
                    onClick = onLogout,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_logout_button")
                ) {
                    Text(
                        text = "Sign In or Switch Account",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onLogout,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_logout_button")
                ) {
                    Icon(Icons.Default.Logout, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Sign Out",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFDC2626)
                    )
                }
            }
        }
    }
}

@Composable
private fun MinimalStatColumn(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary
        )
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = palette.textMuted
        )
    }
}


// ----------------------------------------------------
// TAB 1: Courses & Content Management
// ----------------------------------------------------
@Composable
private fun CoursesSettingsTab(
    courses: List<CourseEntity>,
    activeCourseId: String,
    selectedCourseIds: Set<String>,
    words: List<VocabularyWordEntity>,
    questions: List<QuestionBankEntity>,
    isSyncingDrive: Boolean,
    driveSyncSummary: DriveSyncSummary?,
    driveCourses: List<DiscoveredDriveFile> = emptyList(),
    isRefreshingDriveCourses: Boolean = false,
    downloadingCourseFileIds: Set<String> = emptySet(),
    onRefreshDriveCourses: () -> Unit = {},
    onDownloadDriveCourse: (DiscoveredDriveFile) -> Unit = {},
    onToggleCourseSelection: (String) -> Unit,
    onSelectAllCourses: () -> Unit,
    onDeselectAllCourses: () -> Unit,
    onSelectCourse: (String) -> Unit,
    onDeleteCourse: (String, Boolean) -> Unit,
    onCreateCourseClick: () -> Unit,
    onEditCourseClick: (CourseEntity) -> Unit,
    onBatchImportClick: () -> Unit,
    onDriveSyncClick: () -> Unit,
    onClearDriveSummary: () -> Unit,
    onAddWordClick: () -> Unit,
    onEditWordClick: (VocabularyWordEntity) -> Unit,
    onDeleteWord: (String) -> Unit,
    onDeleteWords: (List<String>) -> Unit,
    onUpdateGroupForWords: (List<String>, String) -> Unit,
    onMoveWordsToCourse: (List<String>, String) -> Unit,
    onUpdateStatusForWords: (List<String>, String) -> Unit,
    onReportWord: (String, Boolean, String?) -> Unit,
    onDeleteQuestion: (String) -> Unit,
    onClearAllQB: () -> Unit,
    onImportQBClick: () -> Unit,
    onImportQBFileClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    var contentSubView by remember { mutableStateOf("words") } // "words", "qb"
    var wordSearchQuery by remember { mutableStateOf("") }
    var qbSearchQuery by remember { mutableStateOf("") }
    var showClearAllQBConfirm by remember { mutableStateOf(false) }
    var selectedCourseFilterForWords by remember(activeCourseId, courses) {
        mutableStateOf(if (activeCourseId.isNotBlank() && courses.any { it.id == activeCourseId }) activeCourseId else "all")
    }
    var selectedGroupFilterForWords by remember { mutableStateOf("all") }
    var selectedStatusFilters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedWordIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showBulkEditDialog by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var showDeleteGroupConfirm by remember { mutableStateOf(false) }
    var courseToDelete by remember { mutableStateOf<CourseEntity?>(null) }
    var wordPendingDeletion by remember { mutableStateOf<VocabularyWordEntity?>(null) }
    var courseDropdownExpanded by remember { mutableStateOf(false) }
    var groupDropdownExpanded by remember { mutableStateOf(false) }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedWordIds = emptySet()
    }

    val wordsInCourse = remember(words, selectedCourseFilterForWords) {
        if (selectedCourseFilterForWords == "all") words
        else words.filter { it.courseId == selectedCourseFilterForWords }
    }

    val availableGroups = remember(wordsInCourse) {
        wordsInCourse.mapNotNull { it.group.takeIf { g -> g.isNotBlank() } }
            .distinct()
            .sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
    }

    LaunchedEffect(availableGroups, selectedGroupFilterForWords) {
        if (selectedGroupFilterForWords != "all" && selectedGroupFilterForWords !in availableGroups) {
            selectedGroupFilterForWords = "all"
        }
    }

    val filteredWords = remember(wordsInCourse, selectedGroupFilterForWords, wordSearchQuery, selectedStatusFilters) {
        wordsInCourse.filter { word ->
            val groupMatch = selectedGroupFilterForWords == "all" || word.group == selectedGroupFilterForWords
            val textMatch = wordSearchQuery.isBlank() ||
                word.word.contains(wordSearchQuery, ignoreCase = true) ||
                word.meaning.contains(wordSearchQuery, ignoreCase = true) ||
                word.group.contains(wordSearchQuery, ignoreCase = true) ||
                (word.synonyms?.contains(wordSearchQuery, ignoreCase = true) == true)
            val statusMatch = selectedStatusFilters.isEmpty() || selectedStatusFilters.any { filter ->
                when (filter) {
                    "flagged" -> word.isReported
                    else -> word.status.equals(filter, ignoreCase = true)
                }
            }
            groupMatch && textMatch && statusMatch
        }
    }

    if (showClearAllQBConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllQBConfirm = false },
            title = { Text("Clear All Questions?", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text("Are you sure you want to delete all ${questions.size} questions from Question Bank? This cannot be undone.", fontSize = 12.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearAllQBConfirm = false
                        onClearAllQB()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Clear All", fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllQBConfirm = false }) { Text("Cancel", fontSize = 12.sp) }
            }
        )
    }

    // Course Delete Confirmation Dialog
    if (courseToDelete != null) {
        val course = courseToDelete!!
        AlertDialog(
            onDismissRequest = { courseToDelete = null },
            title = {
                Text("Delete Course", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Delete \"${course.title}\"?",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        "Keep your learning progress (ratings & review history) for future re-imports?",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
            },
            confirmButton = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val id = course.id
                            courseToDelete = null
                            onDeleteCourse(id, true)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Keep Progress", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            val id = course.id
                            courseToDelete = null
                            onDeleteCourse(id, false)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Delete All", fontSize = 11.5.sp, color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { courseToDelete = null }) {
                    Text("Cancel", fontSize = 12.sp)
                }
            }
        )
    }

    // Bulk Edit Dialog
    if (showBulkEditDialog && selectedWordIds.isNotEmpty()) {
        CompactBulkEditModal(
            selectedCount = selectedWordIds.size,
            courses = courses,
            availableGroups = availableGroups,
            onDismiss = { showBulkEditDialog = false },
            onApply = { newGroup, newCourseId, newStatus ->
                val idsList = selectedWordIds.toList()
                if (!newGroup.isNullOrBlank()) {
                    onUpdateGroupForWords(idsList, newGroup)
                }
                if (!newCourseId.isNullOrBlank()) {
                    onMoveWordsToCourse(idsList, newCourseId)
                }
                if (!newStatus.isNullOrBlank()) {
                    onUpdateStatusForWords(idsList, newStatus)
                }
                selectedWordIds = emptySet()
                showBulkEditDialog = false
            }
        )
    }

    // Bulk Delete Confirmation Dialog
    if (showBulkDeleteConfirm && selectedWordIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = {
                Text("Delete ${selectedWordIds.size} Words?", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                Text(
                    "Are you sure you want to permanently delete these ${selectedWordIds.size} selected words from the course? This action cannot be undone.",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val idsList = selectedWordIds.toList()
                        showBulkDeleteConfirm = false
                        selectedWordIds = emptySet()
                        onDeleteWords(idsList)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete (${selectedWordIds.size})", fontSize = 12.sp, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text("Cancel", fontSize = 12.sp)
                }
            }
        )
    }

    // Delete Group Confirmation Dialog
    if (showDeleteGroupConfirm && selectedGroupFilterForWords != "all") {
        val wordsInThisGroup = filteredWords.filter { it.group == selectedGroupFilterForWords }
        AlertDialog(
            onDismissRequest = { showDeleteGroupConfirm = false },
            title = {
                Text("Delete Group $selectedGroupFilterForWords?", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                Text(
                    "Are you sure you want to delete all ${wordsInThisGroup.size} words in Group $selectedGroupFilterForWords? This will permanently remove the entire group.",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val idsList = wordsInThisGroup.map { it.id }
                        showDeleteGroupConfirm = false
                        selectedWordIds = selectedWordIds - idsList.toSet()
                        selectedGroupFilterForWords = "all"
                        onDeleteWords(idsList)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete All ${wordsInThisGroup.size} Words", fontSize = 12.sp, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteGroupConfirm = false }) {
                    Text("Cancel", fontSize = 12.sp)
                }
            }
        )
    }

    // Single Word Delete Confirmation Dialog (Swiping Left confirmation)
    if (wordPendingDeletion != null) {
        val wordToDeleteObj = wordPendingDeletion!!
        AlertDialog(
            onDismissRequest = { wordPendingDeletion = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFE11D48),
                        modifier = Modifier.size(22.dp)
                    )
                    Text("Delete Word?", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Are you sure you want to delete \"${wordToDeleteObj.word}\"?",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = palette.textPrimary
                    )
                    if (wordToDeleteObj.meaning.isNotBlank()) {
                        Text(
                            text = "Meaning: ${wordToDeleteObj.meaning}",
                            fontSize = 12.sp,
                            color = palette.textMuted
                        )
                    }
                    Text(
                        text = "This action cannot be undone.",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val wId = wordToDeleteObj.id
                        wordPendingDeletion = null
                        selectedWordIds = selectedWordIds - wId
                        onDeleteWord(wId)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { wordPendingDeletion = null }) {
                    Text("Cancel", fontSize = 12.sp)
                }
            }
        )
    }

    val dividerColor = palette.border.copy(alpha = 0.45f)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // Minimal underline sub-view tabs
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                listOf("words" to "Words", "qb" to "Question Bank").forEach { (key, label) ->
                    val selected = contentSubView == key
                    Column(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { contentSubView = key },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = label,
                            fontFamily = PoppinsFontFamily,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) IndigoPrimary else palette.textMuted,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 2.dp)
                        )
                        Box(
                            modifier = Modifier
                                .width(40.dp)
                                .height(2.dp)
                                .background(if (selected) IndigoPrimary else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            Spacer(modifier = Modifier.height(10.dp))
        }

        // Sub-View: WORDS
        if (contentSubView == "words") {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Course Vocabulary (${filteredWords.size})",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = palette.textPrimary
                    )
                    FilledTonalButton(
                        onClick = onAddWordClick,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = IndigoPrimary.copy(alpha = 0.12f),
                            contentColor = IndigoPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Word", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Borderless Search Bar & Filter Action
            item {
                val hasActiveFilters = selectedCourseFilterForWords != "all" || selectedGroupFilterForWords != "all" || selectedStatusFilters.isNotEmpty()
                TextField(
                    value = wordSearchQuery,
                    onValueChange = { wordSearchQuery = it },
                    placeholder = { Text("Search word or meaning...", fontSize = 13.5.sp, color = palette.textMuted.copy(alpha = 0.65f)) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(18.dp), tint = palette.textMuted)
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (wordSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { wordSearchQuery = "" }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = { showFilterDialog = true }, modifier = Modifier.size(44.dp)) {
                                Icon(
                                    Icons.Default.FilterList,
                                    contentDescription = "Filter",
                                    tint = if (hasActiveFilters) IndigoPrimary else palette.textMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }

            // Minimal Bulk Action Bar
            if (isSelectionMode) {
                item {
                    val allFilteredIds = remember(filteredWords) { filteredWords.map { it.id }.toSet() }
                    val areAllSelected = filteredWords.isNotEmpty() && allFilteredIds.all { it in selectedWordIds }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable {
                                    selectedWordIds = if (areAllSelected) emptySet() else allFilteredIds
                                }
                        ) {
                            Checkbox(
                                checked = areAllSelected,
                                onCheckedChange = null,
                                colors = CheckboxDefaults.colors(
                                    checkedColor = IndigoPrimary,
                                    uncheckedColor = palette.textMuted
                                )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (selectedWordIds.isEmpty()) "All (${filteredWords.size})" else "${selectedWordIds.size} selected",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (selectedWordIds.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = { showBulkEditDialog = true },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = IndigoPrimary.copy(alpha = 0.12f),
                                        contentColor = IndigoPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Text("Edit", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                }
                                OutlinedButton(
                                    onClick = { showBulkDeleteConfirm = true },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Text("Delete", fontSize = 12.5.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.Medium)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    isSelectionMode = false
                                    selectedWordIds = emptySet()
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Text("Done", fontSize = 12.5.sp, color = palette.textSecondary)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }
            }

            if (filteredWords.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("No matching words", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.textPrimary)
                        Text("Try adjusting the search or filters.", fontSize = 12.5.sp, color = palette.textMuted)
                    }
                }
            } else {
                items(filteredWords, key = { it.id }) { word ->
                    val isSelected = word.id in selectedWordIds
                    WordSwipeableCard(
                        word = word,
                        isSelected = isSelected,
                        isSelectionMode = isSelectionMode,
                        palette = palette,
                        onSelectToggle = {
                            selectedWordIds = if (isSelected) selectedWordIds - word.id else selectedWordIds + word.id
                            if (selectedWordIds.isEmpty()) isSelectionMode = false
                        },
                        onLongClick = {
                            if (!isSelectionMode) {
                                isSelectionMode = true
                                selectedWordIds = setOf(word.id)
                            }
                        },
                        onEdit = { onEditWordClick(word) },
                        onDelete = { wordPendingDeletion = word },
                        onToggleFlag = {
                            onReportWord(word.id, !word.isReported, if (!word.isReported) "Flagged in list" else null)
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }
            }
        }

        // Sub-View: QUESTION BANK (QB)
        if (contentSubView == "qb") {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Question Bank", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.textPrimary)
                        Text(
                            text = "${questions.size} questions",
                            fontSize = 12.sp,
                            color = palette.textMuted
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onImportQBClick,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = IndigoPrimary.copy(alpha = 0.12f),
                                contentColor = IndigoPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text("Link", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                        OutlinedButton(
                            onClick = onImportQBFileClick,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text("File", fontSize = 12.5.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
                        }
                        if (questions.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showClearAllQBConfirm = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Text("Clear", fontSize = 12.5.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }

            if (questions.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Question Bank is empty",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Import quiz questions from a Google Drive, Google Sheets, CSV/JSON link, or local file.",
                            fontSize = 12.5.sp,
                            color = palette.textMuted,
                            textAlign = TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onImportQBClick,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Text("Add Link", color = Color.White, fontWeight = FontWeight.Medium)
                            }
                            OutlinedButton(
                                onClick = onImportQBFileClick,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Text("Choose File", color = IndigoPrimary, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            } else {
                item {
                    TextField(
                        value = qbSearchQuery,
                        onValueChange = { qbSearchQuery = it },
                        placeholder = { Text("Search question or answer...", fontSize = 13.5.sp, color = palette.textMuted.copy(alpha = 0.65f)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", tint = palette.textMuted, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (qbSearchQuery.isNotBlank()) {
                                IconButton(onClick = { qbSearchQuery = "" }, modifier = Modifier.size(44.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = minimalTextFieldColors(palette),
                        textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                        singleLine = true
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }

                val filtered = if (qbSearchQuery.isBlank()) questions else questions.filter {
                    it.question.contains(qbSearchQuery, ignoreCase = true) ||
                        it.answer.contains(qbSearchQuery, ignoreCase = true) ||
                        (!it.explanation.isNullOrBlank() && it.explanation.contains(qbSearchQuery, ignoreCase = true)) ||
                        (!it.filter1.isNullOrBlank() && it.filter1.contains(qbSearchQuery, ignoreCase = true))
                }

                items(filtered.take(60), key = { it.id }) { q ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = q.question,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.5.sp,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Ans: ${q.answer}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = EmeraldSuccess)
                                if (!q.filter1.isNullOrBlank()) {
                                    Text("• ${q.filter1}", fontSize = 11.5.sp, color = palette.textMuted)
                                }
                            }
                            if (!q.explanation.isNullOrBlank()) {
                                Text(
                                    text = q.explanation,
                                    fontSize = 11.5.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = { onDeleteQuestion(q.id) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete question", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }
            }
        }
    }

    if (showFilterDialog) {
        VocabularyFilterDialog(
            courses = courses,
            words = words,
            selectedCourseId = selectedCourseFilterForWords,
            onSelectCourse = { selectedCourseFilterForWords = it },
            availableGroups = availableGroups,
            wordsInCourseCount = wordsInCourse.size,
            selectedGroup = selectedGroupFilterForWords,
            onSelectGroup = { selectedGroupFilterForWords = it },
            selectedStatusFilters = selectedStatusFilters,
            onToggleStatusFilter = { st ->
                selectedStatusFilters = if (st in selectedStatusFilters) selectedStatusFilters - st else selectedStatusFilters + st
            },
            onClearStatusFilters = { selectedStatusFilters = emptySet() },
            onResetAllFilters = {
                selectedCourseFilterForWords = "all"
                selectedGroupFilterForWords = "all"
                selectedStatusFilters = emptySet()
            },
            onDismiss = { showFilterDialog = false },
            palette = palette
        )
    }
}

// ----------------------------------------------------
// TAB 1: Unified Widgets & Alerts (Independent Systems)
// ----------------------------------------------------
@Composable
private fun WidgetsAndAlertsTab(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>,
    onRefreshWidget: () -> Unit
) {
    val palette = LocalAppPalette.current
    var activeChannel by remember { mutableIntStateOf(0) }
    val channelTabs = listOf("Daily Widget", "Confusion Widget", "Word Alerts")
    val dividerColor = palette.border.copy(alpha = 0.45f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Minimal iOS-like 3-channel switcher (keeps each system clearly separated)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            channelTabs.forEachIndexed { idx, label ->
                val selected = activeChannel == idx
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { activeChannel = idx }
                        .testTag("widget_alert_subtab_$idx"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        fontFamily = PoppinsFontFamily,
                        color = if (selected) IndigoPrimary else palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(if (selected) IndigoPrimary else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

        when (activeChannel) {
            0 -> DailyWidgetSettingsPanel(
                courses = courses,
                words = words,
                onRefreshWidget = onRefreshWidget
            )
            1 -> ConfusionWidgetSettingsPanel(
                courses = courses,
                words = words
            )
            else -> WordAlertsSettingsPanel(
                courses = courses,
                words = words
            )
        }
    }
}

private fun filterWordsPool(
    words: List<VocabularyWordEntity>,
    courseIds: Set<String>,
    tagFilters: Set<String>
): List<VocabularyWordEntity> {
    val byCourse = if (courseIds.isNotEmpty()) {
        val matched = words.filter { it.courseId in courseIds }
        matched.ifEmpty { emptyList() }
    } else {
        words
    }
    return if (tagFilters.isNotEmpty()) {
        byCourse.filter { word ->
            tagFilters.any { tag ->
                if (tag == "flagged") word.isReported else word.status.equals(tag, ignoreCase = true)
            }
        }
    } else {
        byCourse
    }
}

@Composable
private fun IndependentStatusAndCourseFilterSection(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>,
    selectedStatusFilters: Set<String>,
    onStatusFiltersChange: (Set<String>) -> Unit,
    selectedCourseIds: Set<String>,
    onCourseIdsChange: (Set<String>) -> Unit,
    poolLabel: String,
    testTagPrefix: String
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    val matchingCount = remember(words, selectedCourseIds, selectedStatusFilters) {
        filterWordsPool(words, selectedCourseIds, selectedStatusFilters).size
    }

    Spacer(modifier = Modifier.height(20.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MinimalSettingsSectionHeader("STATUS FILTER")
        if (selectedStatusFilters.isNotEmpty()) {
            Text(
                text = "Clear",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = IndigoPrimary,
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .clickable { onStatusFiltersChange(emptySet()) }
            )
        }
    }

    MinimalStatusIconRow(
        options = buildStandardStatusOptions(
            unratedColor = palette.textPrimary,
            includeAll = true,
            includeFlagged = true
        ),
        isOptionSelected = { key ->
            if (key == "all") selectedStatusFilters.isEmpty() else key in selectedStatusFilters
        },
        onSelect = { key ->
            val newFilters = if (key == "all") {
                emptySet()
            } else {
                if (key in selectedStatusFilters) selectedStatusFilters - key else selectedStatusFilters + key
            }
            onStatusFiltersChange(newFilters)
        },
        buttonHeight = 44.dp,
        spacing = 8.dp,
        modifier = Modifier
            .padding(vertical = 6.dp)
            .testTag("${testTagPrefix}_status_filter")
    )
    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

    Spacer(modifier = Modifier.height(20.dp))
    MinimalSettingsSectionHeader("COURSES · $matchingCount $poolLabel")

    var isCoursesExpanded by remember { mutableStateOf(false) }
    val selectedCount = selectedCourseIds.size
    val summaryText = when {
        courses.isEmpty() -> "No courses"
        selectedCount == 0 -> "All courses"
        selectedCount >= courses.size -> "All ${courses.size}"
        else -> "$selectedCount of ${courses.size}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { isCoursesExpanded = !isCoursesExpanded }
            .padding(vertical = 8.dp)
            .testTag("${testTagPrefix}_courses_toggle"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Included Courses", fontSize = 14.sp, color = palette.textPrimary)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(summaryText, fontSize = 13.sp, color = palette.textMuted)
            Icon(
                imageVector = if (isCoursesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (isCoursesExpanded) "Collapse" else "Expand",
                tint = palette.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    AnimatedVisibility(
        visible = isCoursesExpanded,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val allSelected = selectedCourseIds.isEmpty()
            MinimalAllToggleTile(
                label = "All Courses",
                selected = allSelected,
                onClick = {
                    onCourseIdsChange(emptySet())
                }
            )

            if (courses.isEmpty()) {
                Text(
                    text = "No courses in library",
                    fontSize = 12.5.sp,
                    color = palette.textMuted,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                MinimalOptionGrid(
                    items = courses,
                    columns = 2,
                    itemLabel = { it.title },
                    itemSubtitle = { course -> "${words.count { it.courseId == course.id }} words" },
                    isItemSelected = { it.id in selectedCourseIds },
                    onItemClick = { course ->
                        val nextSet = if (course.id in selectedCourseIds) {
                            selectedCourseIds - course.id
                        } else {
                            selectedCourseIds + course.id
                        }
                        onCourseIdsChange(nextSet)
                    },
                    showCheckWhenSelected = true,
                    minTileHeight = 46.dp
                )
            }
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
}

@Composable
private fun DailyWidgetSettingsPanel(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>,
    onRefreshWidget: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val widgetPrefs = remember { context.getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE) }
    val dividerColor = palette.border.copy(alpha = 0.45f)

    var selectedCourseIds by remember { mutableStateOf(DailyVocabWidgetProvider.getSelectedCourseIds(context)) }
    var selectedStatusFilters by remember { mutableStateOf(DailyVocabWidgetProvider.getSelectedTagFilters(context)) }
    var selectedFontSize by remember {
        mutableStateOf(widgetPrefs.getString(DailyVocabWidgetProvider.KEY_WIDGET_FONT_SIZE, "medium") ?: "medium")
    }
    var selectedWidgetSize by remember {
        mutableStateOf(widgetPrefs.getString(DailyVocabWidgetProvider.KEY_WIDGET_SIZE, "standard") ?: "standard")
    }
    var rotate10s by remember {
        mutableStateOf(widgetPrefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_10S, true))
    }
    var selectedPlace2Delay by remember {
        mutableFloatStateOf(widgetPrefs.getFloat(DailyVocabWidgetProvider.KEY_PLACE2_DELAY_SECONDS, 1.0f))
    }
    var selectedWidgetTheme by remember { mutableStateOf(DailyVocabWidgetProvider.getWidgetTheme(context)) }
    var previewWordIdx by remember { mutableIntStateOf(0) }

    fun persistDailyWidget(
        newCourseIds: Set<String> = selectedCourseIds,
        newStatusFilters: Set<String> = selectedStatusFilters,
        newFontSize: String = selectedFontSize,
        newWidgetSize: String = selectedWidgetSize,
        newRotate10s: Boolean = rotate10s,
        newPlace2Delay: Float = selectedPlace2Delay,
        newTheme: String = selectedWidgetTheme
    ) {
        DailyVocabWidgetProvider.saveSelectedCourseIds(context, newCourseIds)
        DailyVocabWidgetProvider.saveSelectedTagFilters(context, newStatusFilters)
        DailyVocabWidgetProvider.saveWidgetTheme(context, newTheme)
        widgetPrefs.edit()
            .putString(DailyVocabWidgetProvider.KEY_WIDGET_FONT_SIZE, newFontSize)
            .putString(DailyVocabWidgetProvider.KEY_WIDGET_SIZE, newWidgetSize)
            .putBoolean(DailyVocabWidgetProvider.KEY_ROTATE_10S, newRotate10s)
            .putFloat(DailyVocabWidgetProvider.KEY_PLACE2_DELAY_SECONDS, newPlace2Delay)
            .apply()
        DailyVocabWidgetProvider.updateAllWidgets(context)
        onRefreshWidget()
    }

    val systemDark = isSystemInDarkTheme()
    val effectivePreviewTheme = when (selectedWidgetTheme) {
        "light", "warm", "dark" -> selectedWidgetTheme
        else -> if (systemDark) "dark" else "light"
    }
    val previewSurfaceBg = when (effectivePreviewTheme) {
        "dark" -> Color(0xFF1C1C1E)
        "warm" -> Color(0xFFF7F5F0)
        else -> Color.White
    }
    val previewBorderColor = when (effectivePreviewTheme) {
        "dark" -> Color.White.copy(alpha = 0.14f)
        "warm" -> Color(0xFF3F3B36).copy(alpha = 0.10f)
        else -> Color(0xFF0F172A).copy(alpha = 0.08f)
    }
    val previewTitleColor = when (effectivePreviewTheme) {
        "dark" -> Color(0xFFF5F5F7)
        "warm" -> Color(0xFF1F1B18)
        else -> Color(0xFF1C1C1E)
    }
    val previewBodyColor = when (effectivePreviewTheme) {
        "dark" -> Color(0xFFD1D1D6)
        "warm" -> Color(0xFF443E38)
        else -> Color(0xFF3A3A3C)
    }
    val previewMutedColor = Color(0xFF8E8E93)
    val previewControlBg = if (effectivePreviewTheme == "dark") {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.05f)
    }
    val samplePreviewWords = remember(words, selectedCourseIds, selectedStatusFilters) {
        val pool = filterWordsPool(words, selectedCourseIds, selectedStatusFilters)
        (if (pool.isNotEmpty()) pool else words).take(6)
    }
    val activePreviewWord = samplePreviewWords.getOrNull(
        if (samplePreviewWords.isNotEmpty()) previewWordIdx % samplePreviewWords.size else 0
    )
    val previewWordText = activePreviewWord?.word?.ifBlank { "Ephemeral" } ?: "Ephemeral"
    val previewMeaningText = activePreviewWord?.meaning?.ifBlank { "Lasting for a very short time." }
        ?: "Lasting for a very short time; fleeting or transient."
    val previewExampleText = activePreviewWord?.example?.takeIf { it.isNotBlank() }
        ?: "The morning mist was ephemeral."
    val previewDotColor = when (com.example.ui.theme.normalizeWordStatus(activePreviewWord?.status)) {
        "know" -> Color(0xFF34C759)
        "confusion" -> Color(0xFFFF9F0A)
        "dont_know" -> Color(0xFFFF453A)
        else -> Color(0xFF8E8E93)
    }
    val previewFontMult = when (selectedFontSize) {
        "small" -> 0.88f
        "large" -> 1.16f
        else -> 1.0f
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            MinimalSettingsSectionHeader("PREVIEW")
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = previewSurfaceBg,
                border = BorderStroke(0.75.dp, previewBorderColor),
                shadowElevation = if (effectivePreviewTheme == "dark") 0.dp else 1.5.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(previewDotColor)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Vocabulary",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = previewMutedColor,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    previewWordIdx = if (previewWordIdx > 0) previewWordIdx - 1 else 5
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(previewControlBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Previous preview word",
                                    tint = previewMutedColor,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { previewWordIdx += 1 },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(previewControlBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Next preview word",
                                    tint = previewMutedColor,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = previewWordText,
                        fontSize = (22f * previewFontMult).sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.3).sp,
                        color = previewTitleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = previewMeaningText,
                        fontSize = (13.5f * previewFontMult).sp,
                        lineHeight = (18.5f * previewFontMult).sp,
                        color = previewBodyColor,
                        maxLines = if (selectedWidgetSize == "compact") 2 else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedWidgetSize != "compact") {
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = "“$previewExampleText”",
                            fontSize = (11.5f * previewFontMult).sp,
                            fontStyle = FontStyle.Italic,
                            color = previewMutedColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Surface", fontSize = 14.sp, color = palette.textPrimary)
                MinimalOptionGrid(
                    items = listOf("auto" to "Auto", "light" to "Light", "warm" to "Warm", "dark" to "Dark"),
                    columns = 4,
                    itemLabel = { it.second },
                    isItemSelected = { selectedWidgetTheme == it.first },
                    onItemClick = { (themeKey, _) ->
                        selectedWidgetTheme = themeKey
                        persistDailyWidget(newTheme = themeKey)
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        item {
            Spacer(modifier = Modifier.height(20.dp))
            MinimalSettingsSectionHeader("DISPLAY & TIMING")

            val fontSizes = listOf("small", "medium", "large")
            val currentIdx = fontSizes.indexOf(selectedFontSize).coerceAtLeast(0)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Font Size", fontSize = 14.sp, color = palette.textPrimary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalIconButton(
                        onClick = {
                            if (currentIdx > 0) {
                                val newKey = fontSizes[currentIdx - 1]
                                selectedFontSize = newKey
                                persistDailyWidget(newFontSize = newKey)
                            }
                        },
                        enabled = currentIdx > 0,
                        modifier = Modifier.size(40.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = IndigoPrimary.copy(alpha = 0.10f),
                            contentColor = IndigoPrimary
                        )
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease font size", modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = when (selectedFontSize) {
                            "small" -> "Small"
                            "large" -> "Large"
                            else -> "Medium"
                        },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        modifier = Modifier.widthIn(min = 60.dp),
                        textAlign = TextAlign.Center
                    )
                    FilledTonalIconButton(
                        onClick = {
                            if (currentIdx < fontSizes.size - 1) {
                                val newKey = fontSizes[currentIdx + 1]
                                selectedFontSize = newKey
                                persistDailyWidget(newFontSize = newKey)
                            }
                        },
                        enabled = currentIdx < fontSizes.size - 1,
                        modifier = Modifier.size(40.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = IndigoPrimary.copy(alpha = 0.10f),
                            contentColor = IndigoPrimary
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Increase font size", modifier = Modifier.size(16.dp))
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Layout", fontSize = 14.sp, color = palette.textPrimary)
                MinimalOptionGrid(
                    items = listOf("compact" to "Compact", "standard" to "Standard", "large" to "Large"),
                    columns = 3,
                    itemLabel = { it.second },
                    isItemSelected = { selectedWidgetSize == it.first },
                    onItemClick = { (key, _) ->
                        selectedWidgetSize = key
                        persistDailyWidget(newWidgetSize = key)
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            SettingSwitchRow(
                icon = Icons.Default.RotateRight,
                title = "Rotate Every 10 Seconds",
                checked = rotate10s,
                onCheckedChange = {
                    rotate10s = it
                    persistDailyWidget(newRotate10s = it)
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Column(
                modifier = Modifier.padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Meaning Reveal Delay", fontSize = 14.sp, color = palette.textPrimary)
                val delayOptions = listOf(
                    0f to "Instant",
                    0.5f to "0.5s",
                    1.0f to "1.0s",
                    1.5f to "1.5s",
                    2.0f to "2.0s",
                    3.0f to "3.0s",
                    5.0f to "5.0s"
                )
                MinimalOptionGrid(
                    items = delayOptions,
                    columns = 4,
                    itemLabel = { it.second },
                    isItemSelected = { selectedPlace2Delay == it.first },
                    onItemClick = { (sec, _) ->
                        selectedPlace2Delay = sec
                        persistDailyWidget(newPlace2Delay = sec)
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        item {
            IndependentStatusAndCourseFilterSection(
                courses = courses,
                words = words,
                selectedStatusFilters = selectedStatusFilters,
                onStatusFiltersChange = { newFilters ->
                    selectedStatusFilters = newFilters
                    persistDailyWidget(newStatusFilters = newFilters)
                },
                selectedCourseIds = selectedCourseIds,
                onCourseIdsChange = { newCourses ->
                    selectedCourseIds = newCourses
                    persistDailyWidget(newCourseIds = newCourses)
                },
                poolLabel = "words in daily widget",
                testTagPrefix = "daily_widget"
            )

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    persistDailyWidget()
                    DailyVocabWidgetProvider.updateAllWidgets(context, direction = 1)
                    Toast.makeText(context, "Daily Widget refreshed", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Refresh Daily Widget", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ConfusionWidgetSettingsPanel(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val coroutineScope = rememberCoroutineScope()
    val dividerColor = palette.border.copy(alpha = 0.45f)

    var selectedCourseIds by remember { mutableStateOf(ConfusionSetWidgetProvider.getSelectedCourseIds(context)) }
    var selectedStatusFilters by remember { mutableStateOf(ConfusionSetWidgetProvider.getSelectedTagFilters(context)) }
    var selectedTheme by remember { mutableStateOf(ConfusionSetWidgetProvider.getWidgetTheme(context)) }
    var cAutoShuffle by remember { mutableStateOf(ConfusionSetWidgetProvider.isAutoShuffleEnabled(context)) }
    var cIntervalSec by remember { mutableIntStateOf(ConfusionSetWidgetProvider.getShuffleIntervalSeconds(context)) }
    var cThreshold by remember { mutableIntStateOf(ConfusionSetWidgetProvider.getMinSimilarityThreshold(context)) }
    var cMaxWords by remember { mutableIntStateOf(ConfusionSetWidgetProvider.getMaxWordsPerGroup(context)) }
    var cShowMeaning by remember { mutableStateOf(ConfusionSetWidgetProvider.isShowMeaning(context)) }
    var cColorByStatus by remember { mutableStateOf(ConfusionSetWidgetProvider.isColorByStatus(context)) }
    var isRecomputingConfusion by remember { mutableStateOf(false) }
    var cachedConfusionGroupCount by remember { mutableIntStateOf(ConfusionSetCacheManager.getCachedGroupsForWidget(context).size) }

    val systemDark = isSystemInDarkTheme()
    val effectivePreviewTheme = when (selectedTheme) {
        "light", "warm", "dark" -> selectedTheme
        else -> if (systemDark) "dark" else "light"
    }
    val previewSurfaceBg = when (effectivePreviewTheme) {
        "dark" -> Color(0xFF1C1C1E)
        "warm" -> Color(0xFFF7F5F0)
        else -> Color.White
    }
    val previewBorderColor = when (effectivePreviewTheme) {
        "dark" -> Color.White.copy(alpha = 0.14f)
        "warm" -> Color(0xFF3F3B36).copy(alpha = 0.10f)
        else -> Color(0xFF0F172A).copy(alpha = 0.08f)
    }
    val previewTitleColor = when (effectivePreviewTheme) {
        "dark" -> Color(0xFFF5F5F7)
        "warm" -> Color(0xFF1F1B18)
        else -> Color(0xFF1C1C1E)
    }
    val previewBodyColor = when (effectivePreviewTheme) {
        "dark" -> Color(0xFFD1D1D6)
        "warm" -> Color(0xFF443E38)
        else -> Color(0xFF3A3A3C)
    }
    val previewMutedColor = Color(0xFF8E8E93)
    val previewDivider = if (effectivePreviewTheme == "dark") {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.06f)
    }
    val samplePair = remember(cMaxWords) {
        val base = listOf(
            Triple("Principal", "Most important; head of a school", Color(0xFF34C759)),
            Triple("Principle", "Fundamental truth or moral rule", Color(0xFFFF9F0A)),
            Triple("Principled", "Acting in accordance with morality", Color(0xFF8E8E93))
        )
        base.take(cMaxWords.coerceIn(2, 3))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            MinimalSettingsSectionHeader("PREVIEW")
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = previewSurfaceBg,
                border = BorderStroke(0.75.dp, previewBorderColor),
                shadowElevation = if (effectivePreviewTheme == "dark") 0.dp else 1.5.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Similar Words · $cThreshold%+",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = previewMutedColor
                        )
                        Text(
                            text = "1/${maxOf(1, cachedConfusionGroupCount)}",
                            fontSize = 11.sp,
                            color = previewMutedColor
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    samplePair.forEachIndexed { idx, (wordStr, meaningStr, dotColor) ->
                        if (idx > 0) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = previewDivider,
                                modifier = Modifier.padding(vertical = 7.dp)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (cColorByStatus) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                            Text(
                                text = wordStr,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = previewTitleColor
                            )
                        }
                        if (cShowMeaning) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = meaningStr,
                                fontSize = 12.5.sp,
                                color = previewBodyColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Surface", fontSize = 14.sp, color = palette.textPrimary)
                MinimalOptionGrid(
                    items = listOf("auto" to "Auto", "light" to "Light", "warm" to "Warm", "dark" to "Dark"),
                    columns = 4,
                    itemLabel = { it.second },
                    isItemSelected = { selectedTheme == it.first },
                    onItemClick = { (themeKey, _) ->
                        selectedTheme = themeKey
                        ConfusionSetWidgetProvider.saveWidgetTheme(context, themeKey)
                        ConfusionSetWidgetProvider.updateAllWidgets(context)
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        item {
            Spacer(modifier = Modifier.height(20.dp))
            MinimalSettingsSectionHeader("SIMILARITY & DISPLAY")

            SettingSwitchRow(
                icon = Icons.Default.Shuffle,
                title = "Auto Shuffle Groups",
                subtitle = if (cAutoShuffle) "${cIntervalSec}s interval" else "Manual rotation",
                checked = cAutoShuffle,
                onCheckedChange = { checked ->
                    cAutoShuffle = checked
                    ConfusionSetWidgetProvider.setAutoShuffleEnabled(context, checked)
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            if (cAutoShuffle) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Shuffle Interval", fontSize = 14.sp, color = palette.textPrimary)
                    MinimalOptionGrid(
                        items = listOf(5 to "5s", 10 to "10s", 15 to "15s", 30 to "30s", 60 to "1m"),
                        columns = 3,
                        itemLabel = { it.second },
                        isItemSelected = { cIntervalSec == it.first },
                        onItemClick = { (sec, _) ->
                            cIntervalSec = sec
                            ConfusionSetWidgetProvider.setShuffleIntervalSeconds(context, sec)
                        },
                        minTileHeight = 40.dp
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Similarity Threshold", fontSize = 14.sp, color = palette.textPrimary)
                MinimalOptionGrid(
                    items = listOf(60, 70, 80, 90),
                    columns = 4,
                    itemLabel = { "$it%" },
                    isItemSelected = { cThreshold == it },
                    onItemClick = { pct ->
                        cThreshold = pct
                        ConfusionSetWidgetProvider.setMinSimilarityThreshold(context, pct)
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Words per Group", fontSize = 14.sp, color = palette.textPrimary)
                MinimalOptionGrid(
                    items = listOf(2 to "2 Words", 3 to "3 Words"),
                    columns = 2,
                    itemLabel = { it.second },
                    isItemSelected = { cMaxWords == it.first },
                    onItemClick = { (count, _) ->
                        cMaxWords = count
                        ConfusionSetWidgetProvider.setMaxWordsPerGroup(context, count)
                        ConfusionSetWidgetProvider.updateAllWidgets(context)
                    },
                    minTileHeight = 40.dp
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            SettingSwitchRow(
                icon = Icons.Default.Notes,
                title = "Show Word Meanings",
                subtitle = "Display definitions under each word",
                checked = cShowMeaning,
                onCheckedChange = { checked ->
                    cShowMeaning = checked
                    ConfusionSetWidgetProvider.setShowMeaning(context, checked)
                    ConfusionSetWidgetProvider.updateAllWidgets(context)
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            SettingSwitchRow(
                icon = Icons.Default.Palette,
                title = "Color by Status",
                checked = cColorByStatus,
                onCheckedChange = { checked ->
                    cColorByStatus = checked
                    ConfusionSetWidgetProvider.setColorByStatus(context, checked)
                    ConfusionSetWidgetProvider.updateAllWidgets(context)
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        item {
            IndependentStatusAndCourseFilterSection(
                courses = courses,
                words = words,
                selectedStatusFilters = selectedStatusFilters,
                onStatusFiltersChange = { newFilters ->
                    selectedStatusFilters = newFilters
                    ConfusionSetWidgetProvider.saveSelectedTagFilters(context, newFilters)
                    ConfusionSetWidgetProvider.updateAllWidgets(context)
                },
                selectedCourseIds = selectedCourseIds,
                onCourseIdsChange = { newCourses ->
                    selectedCourseIds = newCourses
                    ConfusionSetWidgetProvider.saveSelectedCourseIds(context, newCourses)
                    ConfusionSetWidgetProvider.updateAllWidgets(context)
                },
                poolLabel = "words for confusion groups",
                testTagPrefix = "confusion_widget"
            )

            MinimalActionButtonRow(
                title = "Shuffle Confusion Widget",
                buttonLabel = "Shuffle",
                onClick = {
                    ConfusionSetWidgetProvider.updateAllWidgets(context, direction = 1)
                    Toast.makeText(context, "Rotated widget to next group", Toast.LENGTH_SHORT).show()
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            MinimalActionButtonRow(
                title = "Recompute Confusion Groups",
                subtitle = "$cachedConfusionGroupCount cached groups",
                buttonLabel = if (isRecomputingConfusion) "Analyzing..." else "Recompute",
                enabled = !isRecomputingConfusion,
                onClick = {
                    isRecomputingConfusion = true
                    coroutineScope.launch(Dispatchers.IO) {
                        val db = AppDatabase.getDatabase(context)
                        val allWords = db.vocabularyDao().getAllWordsList()
                        val filteredPool = filterWordsPool(allWords, selectedCourseIds, selectedStatusFilters)
                            .ifEmpty { allWords }
                        val candidateWords = if (filteredPool.size > 200) filteredPool.take(200) else filteredPool
                        val config = ConfusionSimilarityEngine.ConfusionConfig(threshold = cThreshold.toDouble())
                        val newGroups = ConfusionSimilarityEngine.findConfusionGroups(
                            words = candidateWords,
                            config = config
                        ) { w, num ->
                            when (num) {
                                1 -> w.word
                                2 -> w.meaning
                                else -> w.synonyms ?: ""
                            }
                        }
                        ConfusionSetCacheManager.saveWidgetConfusionGroups(context, candidateWords, config, newGroups)
                        withContext(Dispatchers.Main) {
                            cachedConfusionGroupCount = newGroups.size
                            isRecomputingConfusion = false
                            ConfusionSetWidgetProvider.updateAllWidgets(context)
                            Toast.makeText(context, "Calculated ${newGroups.size} confusion groups", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun WordAlertsSettingsPanel(
    words: List<VocabularyWordEntity>,
    courses: List<CourseEntity>
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current

    val initialNotifSettings = remember { NotificationHelper.getNotificationSettings(context) }
    var isNotifEnabled by remember { mutableStateOf(initialNotifSettings.enabled) }
    var notifFrequency by remember { mutableStateOf(initialNotifSettings.frequency) }
    var showWordMeaning by remember { mutableStateOf(initialNotifSettings.showWordMeaning) }
    var showWordExample by remember { mutableStateOf(initialNotifSettings.showExample) }
    var silentDelivery by remember { mutableStateOf(initialNotifSettings.silentDelivery) }
    var notifHour by remember { mutableIntStateOf(initialNotifSettings.hour) }
    var notifMinute by remember { mutableIntStateOf(initialNotifSettings.minute) }

    var selectedCourseIds by remember { mutableStateOf(NotificationHelper.getSelectedCourseIds(context)) }
    var selectedStatusFilters by remember { mutableStateOf(NotificationHelper.getSelectedTagFilters(context)) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            isNotifEnabled = true
            NotificationHelper.scheduleReminder(
                context = context,
                enabled = true,
                frequency = notifFrequency,
                hour = notifHour,
                minute = notifMinute,
                showWordMeaning = showWordMeaning,
                showExample = showWordExample,
                silentDelivery = silentDelivery
            )
            Toast.makeText(context, "Notifications enabled", Toast.LENGTH_SHORT).show()
        } else {
            isNotifEnabled = false
            NotificationHelper.scheduleReminder(
                context = context,
                enabled = false,
                frequency = notifFrequency,
                hour = notifHour,
                minute = notifMinute,
                showWordMeaning = showWordMeaning,
                showExample = showWordExample,
                silentDelivery = silentDelivery
            )
            Toast.makeText(context, "Notification permission required for alerts", Toast.LENGTH_LONG).show()
        }
    }

    fun persistReminder(
        newEnabled: Boolean = isNotifEnabled,
        newFreq: String = notifFrequency,
        newShowWord: Boolean = showWordMeaning,
        newShowExample: Boolean = showWordExample,
        newSilent: Boolean = silentDelivery,
        newH: Int = notifHour,
        newM: Int = notifMinute
    ) {
        NotificationHelper.scheduleReminder(
            context = context,
            enabled = newEnabled,
            frequency = newFreq,
            hour = newH,
            minute = newM,
            showWordMeaning = newShowWord,
            showExample = newShowExample,
            silentDelivery = newSilent
        )
    }

    val eligibleWordsPool = remember(words, selectedCourseIds, selectedStatusFilters) {
        filterWordsPool(words, selectedCourseIds, selectedStatusFilters)
    }
    val eligibleWordsCount = eligibleWordsPool.size

    val frequencies = listOf(
        Pair("10m", "10 min"),
        Pair("15m", "15 min"),
        Pair("20m", "20 min"),
        Pair("30m", "30 min"),
        Pair("45m", "45 min"),
        Pair("1h", "1 hour"),
        Pair("2h", "2 hours"),
        Pair("3h", "3 hours"),
        Pair("4h", "4 hours"),
        Pair("6h", "6 hours"),
        Pair("8h", "8 hours"),
        Pair("12h", "12 hours"),
        Pair("daily", "Daily")
    )

    val dividerColor = palette.border.copy(alpha = 0.45f)
    val isDarkSystem = isSystemInDarkTheme()
    val notifBannerBg = if (isDarkSystem) Color(0xFF1C1C1E) else Color(0xFFF5F5F7)
    val notifTitleColor = if (isDarkSystem) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    val notifBodyColor = if (isDarkSystem) Color(0xFFD1D1D6) else Color(0xFF3A3A3C)
    val notifMutedColor = Color(0xFF8E8E93)
    val previewWord = remember(eligibleWordsPool, words) {
        val pool = eligibleWordsPool.ifEmpty { words }
        pool.firstOrNull { !it.example.isNullOrBlank() } ?: pool.firstOrNull()
    }
    val sampleWordName = previewWord?.word?.ifBlank { "Ephemeral" } ?: "Ephemeral"
    val sampleWordMeaning = previewWord?.meaning?.ifBlank { "Lasting for a very short time; fleeting or transient." }
        ?: "Lasting for a very short time; fleeting or transient."
    val sampleWordExample = previewWord?.example?.takeIf { it.isNotBlank() }
        ?: "The morning mist was ephemeral."

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    ) {
        item {
            MinimalSettingsSectionHeader("PREVIEW")
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = notifBannerBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFF475569)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MenuBook,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (showWordMeaning) "Memorizer · Vocabulary" else "Memorizer",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = notifMutedColor,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "now",
                            fontSize = 11.sp,
                            color = notifMutedColor
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (showWordMeaning) sampleWordName else "Quiet Review",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = notifTitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (showWordMeaning) sampleWordMeaning else "A few saved words are ready whenever you have a moment.",
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        color = notifBodyColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showWordMeaning && showWordExample) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "“$sampleWordExample”",
                            fontSize = 12.sp,
                            fontStyle = FontStyle.Italic,
                            color = notifMutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        item {
            MinimalSettingsSectionHeader("STUDY REMINDERS")

            SettingSwitchRow(
                icon = Icons.Default.NotificationsActive,
                title = "Study Reminders",
                subtitle = if (isNotifEnabled) "Active • $eligibleWordsCount words in alert pool" else "Off",
                checked = isNotifEnabled,
                onCheckedChange = { checked ->
                    if (checked) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                                isNotifEnabled = true
                                persistReminder(newEnabled = true)
                            } else {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            isNotifEnabled = true
                            persistReminder(newEnabled = true)
                        }
                    } else {
                        isNotifEnabled = false
                        persistReminder(newEnabled = false)
                    }
                }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        if (isNotifEnabled) {
            item {
                Spacer(modifier = Modifier.height(20.dp))
                MinimalSettingsSectionHeader("FREQUENCY")

                MinimalOptionGrid(
                    items = frequencies,
                    columns = 4,
                    itemLabel = { it.second },
                    isItemSelected = { notifFrequency == it.first },
                    onItemClick = { (key, _) ->
                        notifFrequency = key
                        persistReminder(newFreq = key)
                    },
                    minTileHeight = 40.dp,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }

            if (notifFrequency == "daily") {
                item {
                    MinimalActionButtonRow(
                        title = "Daily Alert Time",
                        buttonLabel = String.format(Locale.US, "%02d:%02d", notifHour, notifMinute),
                        onClick = {
                            notifHour = if (notifHour >= 23) 0 else notifHour + 1
                            persistReminder(newH = notifHour)
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                MinimalSettingsSectionHeader("CONTENT & CALM STYLE")

                SettingSwitchRow(
                    icon = Icons.Default.Visibility,
                    title = "Show Word & Meaning",
                    subtitle = "Starts notification headline with the word",
                    checked = showWordMeaning,
                    onCheckedChange = {
                        showWordMeaning = it
                        persistReminder(newShowWord = it)
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                if (showWordMeaning) {
                    SettingSwitchRow(
                        icon = Icons.Default.FormatQuote,
                        title = "Include Example Sentence",
                        subtitle = "Quietly italicized beneath meaning",
                        checked = showWordExample,
                        onCheckedChange = {
                            showWordExample = it
                            persistReminder(newShowExample = it)
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }

                SettingSwitchRow(
                    icon = Icons.Default.NotificationsPaused,
                    title = "Quiet Delivery",
                    subtitle = "Deliver silently without sound or vibration",
                    checked = silentDelivery,
                    onCheckedChange = {
                        silentDelivery = it
                        persistReminder(newSilent = it)
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }

            item {
                IndependentStatusAndCourseFilterSection(
                    courses = courses,
                    words = words,
                    selectedStatusFilters = selectedStatusFilters,
                    onStatusFiltersChange = { newFilters ->
                        selectedStatusFilters = newFilters
                        NotificationHelper.saveSelectedTagFilters(context, newFilters)
                    },
                    selectedCourseIds = selectedCourseIds,
                    onCourseIdsChange = { newCourses ->
                        selectedCourseIds = newCourses
                        NotificationHelper.saveSelectedCourseIds(context, newCourses)
                    },
                    poolLabel = "words in alerts",
                    testTagPrefix = "word_alerts"
                )
            }

            item {
                Spacer(modifier = Modifier.height(20.dp))
                MinimalSettingsSectionHeader("TEST")
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            NotificationHelper.createNotificationChannel(context)
                            NotificationHelper.triggerInstantSampleNotification(context)
                            Toast.makeText(context, "Sample notification sent! Check notification bar.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Send Test Notification Now", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

// ----------------------------------------------------
// TAB 3: Backup & Cloud Sync
// ----------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupSettingsTab(
    user: UserSession? = null,
    progress: UserProgressEntity?,
    backupDirectoryPath: String,
    customBackupTreeUri: String?,
    courses: List<CourseEntity> = emptyList(),
    words: List<VocabularyWordEntity> = emptyList(),
    isSyncingCloud: Boolean = false,
    lastCloudSyncAt: Long = 0L,
    onSyncCloudNow: () -> Unit = {},
    onSignInFromGuest: () -> Unit = {},
    onSelectFolder: () -> Unit,
    onManualBackup: () -> Unit,
    onBackupToDriveDirect: () -> Unit,
    onRestoreFromDriveDirect: () -> Unit,
    onExportFile: () -> Unit,
    onRestoreFile: () -> Unit,
    onDirectPasteRestore: () -> Unit,
    onResetData: () -> Unit,
    onImportQBClick: () -> Unit = {},
    onExportQBProgress: () -> Unit = {},
    onRestoreQBProgress: () -> Unit = {},
    googleDriveBackupState: GoogleDriveBackupUiState = GoogleDriveBackupUiState(),
    onConnectGoogleDrive: () -> Unit = {},
    onDisconnectGoogleDrive: () -> Unit = {},
    onToggleAutoDriveBackup: (Boolean) -> Unit = {},
    onToggleAutoDriveRestorePrompt: (Boolean) -> Unit = {},
    onBackupToGoogleDriveNow: () -> Unit = {},
    onCheckRestoreFromGoogleDrive: () -> Unit = {}
) {
    val palette = LocalAppPalette.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var showExportSheet by remember { mutableStateOf(false) }
    var isAdvancedExpanded by remember { mutableStateOf(false) }

    // Filter states for Filtered Words Export inside the Export sheet
    var exportSelectedCourseIds by remember(courses) {
        mutableStateOf(courses.map { it.id }.toSet())
    }
    var exportSelectedStatusTags by remember {
        mutableStateOf<Set<String>>(emptySet())
    }
    var isExportCoursesExpanded by remember { mutableStateOf(false) }
    var isFilteredExportExpanded by remember { mutableStateOf(false) }

    val filteredWords = remember(words, exportSelectedCourseIds, exportSelectedStatusTags) {
        val courseFiltered = if (exportSelectedCourseIds.isEmpty()) {
            words
        } else {
            words.filter { it.courseId in exportSelectedCourseIds }
        }
        if (exportSelectedStatusTags.isEmpty()) {
            courseFiltered
        } else {
            courseFiltered.filter { word ->
                exportSelectedStatusTags.any { tag ->
                    if (tag.equals("flagged", ignoreCase = true)) word.isReported
                    else word.status.equals(tag, ignoreCase = true)
                }
            }
        }
    }

    var pendingExportFormat by remember { mutableStateOf<String?>(null) }

    val filteredDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/*")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val content = if (pendingExportFormat == "csv") {
                        generateFilteredCsv(filteredWords, courses)
                    } else {
                        generateFilteredJson(filteredWords, courses, exportSelectedStatusTags)
                    }
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(content.toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Filtered data exported successfully!", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val dateFormat = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
    val dividerColor = palette.border.copy(alpha = 0.45f)

    val isSignedIn = user != null && !user.isGuest
    val isAnyBackupBusy = isSyncingCloud ||
        googleDriveBackupState.isBackingUp ||
        googleDriveBackupState.isCheckingRestore ||
        googleDriveBackupState.isRestoring

    val accountTitle = when {
        !isSignedIn -> "Guest mode (local only)"
        !user?.email.isNullOrBlank() -> user!!.email!!
        !user?.phoneNumber.isNullOrBlank() -> user!!.phoneNumber!!
        else -> user?.displayName ?: "Signed-in learner"
    }

    val latestBackupTs = maxOf(
        googleDriveBackupState.lastBackupAt,
        lastCloudSyncAt,
        progress?.lastCloudSyncTimestamp ?: 0L,
        progress?.lastBackupTimestamp ?: 0L
    )
    val latestBackupLabel = if (latestBackupTs > 0L) dateFormat.format(Date(latestBackupTs)) else "Not backed up yet"
    val statusSubtitle = when {
        !isSignedIn -> "Sign in to enable Cloud & Google Drive backup"
        googleDriveBackupState.isConnected -> "Drive: ${googleDriveBackupState.folderName} · Last: $latestBackupLabel"
        else -> "Cloud active · Last: $latestBackupLabel · Drive not linked"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // ------------------------------------------------------------
        // 1. CLOUD & AUTO BACKUP (Unified primary section)
        // ------------------------------------------------------------
        item {
            MinimalSettingsSectionHeader("CLOUD & AUTO BACKUP")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = accountTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = statusSubtitle,
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                when {
                    !isSignedIn -> {
                        FilledTonalButton(
                            onClick = onSignInFromGuest,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = IndigoPrimary.copy(alpha = 0.12f),
                                contentColor = IndigoPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cloud_sign_in_button")
                        ) {
                            Text("Sign In", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    googleDriveBackupState.isConnected -> {
                        TextButton(
                            onClick = onDisconnectGoogleDrive,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("gdrive_disconnect_button")
                        ) {
                            Text(
                                text = "Disconnect",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textMuted
                            )
                        }
                    }
                    else -> {
                        FilledTonalButton(
                            onClick = onConnectGoogleDrive,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = IndigoPrimary.copy(alpha = 0.12f),
                                contentColor = IndigoPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("gdrive_connect_button")
                        ) {
                            Text("Connect Drive", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            // Toggle 1: Daily Auto-Backup (Local + Google Drive)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Backup (Daily 2:00 AM)",
                        fontSize = 14.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Automatically updates device & Google Drive backups",
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = googleDriveBackupState.autoBackupEnabled,
                    onCheckedChange = onToggleAutoDriveBackup,
                    modifier = Modifier.testTag("gdrive_auto_backup_switch")
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            // Toggle 2: Confirmation prompt on sign-in
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Restore Prompt on Sign-In",
                        fontSize = 14.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Ask for confirmation before restoring from Drive",
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = googleDriveBackupState.autoRestorePromptEnabled,
                    onCheckedChange = onToggleAutoDriveRestorePrompt,
                    modifier = Modifier.testTag("gdrive_auto_restore_switch")
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            Spacer(modifier = Modifier.height(14.dp))

            // Unified primary action pair: Backup Now + Restore Drive
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onManualBackup()
                        if (isSignedIn) {
                            onSyncCloudNow()
                            onBackupToGoogleDriveNow()
                        } else {
                            Toast.makeText(context, "Saved local backup. Sign in to sync with Google Drive.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isAnyBackupBusy,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("gdrive_backup_now_button")
                ) {
                    if (googleDriveBackupState.isBackingUp || isSyncingCloud) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Backing up...", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Backup Now", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = onCheckRestoreFromGoogleDrive,
                    enabled = !isAnyBackupBusy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("gdrive_restore_button")
                ) {
                    if (googleDriveBackupState.isCheckingRestore || googleDriveBackupState.isRestoring) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = IndigoPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (googleDriveBackupState.isRestoring) "Restoring..." else "Checking...",
                            fontSize = 13.sp,
                            color = IndigoPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    } else {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore Drive", fontSize = 13.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (!googleDriveBackupState.lastError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = googleDriveBackupState.lastError,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Separate files in ${googleDriveBackupState.folderName}: " +
                    DriveBackupDomain.entries.joinToString(" · ") { it.fileName },
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = palette.textMuted
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // ------------------------------------------------------------
        // 2. FILE EXPORT & RESTORE (Consolidated manual file tools)
        // ------------------------------------------------------------
        item {
            Spacer(modifier = Modifier.height(22.dp))
            MinimalSettingsSectionHeader("FILE EXPORT & RESTORE")

            MinimalActionButtonRow(
                title = "Export Data",
                subtitle = "Full backup, QB progress, or filtered words",
                buttonLabel = "Export",
                onClick = { showExportSheet = true }
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            MinimalActionButtonRow(
                title = "Restore from File",
                subtitle = "Auto-detects Full Backup, Courses, or QB Progress",
                buttonLabel = "Restore",
                isOutlined = true,
                onClick = onRestoreFile
            )
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            // Collapsible Advanced Options (Paste JSON & Custom Local SAF Folder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clickable { isAdvancedExpanded = !isAdvancedExpanded }
                    .testTag("backup_advanced_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Advanced Options",
                        fontSize = 14.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (!customBackupTreeUri.isNullOrBlank()) {
                            "Paste raw JSON · Custom folder linked"
                        } else {
                            "Paste raw JSON · Custom local folder"
                        },
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                }
                Icon(
                    imageVector = if (isAdvancedExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isAdvancedExpanded) "Collapse advanced options" else "Expand advanced options",
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(
                visible = isAdvancedExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.padding(bottom = 12.dp)) {
                    MinimalActionButtonRow(
                        title = "Paste Raw JSON",
                        subtitle = "Restore directly from copied backup text",
                        buttonLabel = "Paste",
                        isOutlined = true,
                        onClick = onDirectPasteRestore
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                    MinimalActionButtonRow(
                        title = "Custom Local Folder",
                        subtitle = if (!customBackupTreeUri.isNullOrBlank()) "Linked folder active" else "App storage (Default)",
                        buttonLabel = "Change",
                        isOutlined = true,
                        onClick = onSelectFolder
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onBackupToDriveDirect()
                                Toast.makeText(context, "Saving to linked folder...", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Save Folder", fontSize = 13.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
                        }
                        OutlinedButton(
                            onClick = onRestoreFromDriveDirect,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Load Folder", fontSize = 13.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        }

        // ------------------------------------------------------------
        // 3. RESET
        // ------------------------------------------------------------
        item {
            Spacer(modifier = Modifier.height(28.dp))
            OutlinedButton(
                onClick = onResetData,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("backup_reset_data_button")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Reset to Sample Data",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFDC2626)
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    // Minimal Export Options Bottom Sheet (Full Backup, QB Progress, or Filtered Words)
    if (showExportSheet) {
        val exportSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showExportSheet = false },
            sheetState = exportSheetState,
            containerColor = palette.surface,
            contentColor = palette.textPrimary,
            dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Export Data",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Choose what to export to a file on your device",
                    fontSize = 12.sp,
                    color = palette.textMuted
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                MinimalActionButtonRow(
                    title = "Full App Backup",
                    subtitle = "All courses, words, articles, QB & settings (JSON)",
                    buttonLabel = "Export JSON",
                    onClick = {
                        showExportSheet = false
                        onExportFile()
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                MinimalActionButtonRow(
                    title = "Question Bank Progress",
                    subtitle = "Answered status & practice progress only (JSON)",
                    buttonLabel = "Export QB",
                    onClick = {
                        showExportSheet = false
                        onExportQBProgress()
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                // Collapsible Filtered Vocabulary Words Export inside the sheet
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable { isFilteredExportExpanded = !isFilteredExportExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Filtered Vocabulary Words",
                            fontSize = 14.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "${filteredWords.size} words matched · JSON, CSV or Share",
                            fontSize = 12.sp,
                            color = palette.textMuted
                        )
                    }
                    Icon(
                        imageVector = if (isFilteredExportExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (isFilteredExportExpanded) "Collapse filtered export" else "Expand filtered export",
                        tint = palette.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(
                    visible = isFilteredExportExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Word Status", fontSize = 13.sp, color = palette.textPrimary)
                            if (exportSelectedStatusTags.isNotEmpty()) {
                                Text(
                                    text = "Clear",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = IndigoPrimary,
                                    modifier = Modifier.clickable { exportSelectedStatusTags = emptySet() }
                                )
                            }
                        }

                        MinimalStatusIconRow(
                            options = buildStandardStatusOptions(
                                unratedColor = palette.textPrimary,
                                includeAll = true,
                                includeFlagged = true
                            ),
                            isOptionSelected = { key ->
                                if (key == "all") exportSelectedStatusTags.isEmpty() else key in exportSelectedStatusTags
                            },
                            onSelect = { key ->
                                exportSelectedStatusTags = if (key == "all") {
                                    emptySet()
                                } else {
                                    if (exportSelectedStatusTags.isEmpty()) {
                                        setOf(key)
                                    } else if (key in exportSelectedStatusTags) {
                                        val next = exportSelectedStatusTags - key
                                        if (next.isEmpty()) emptySet() else next
                                    } else {
                                        (exportSelectedStatusTags - "none") + key
                                    }
                                }
                            },
                            buttonHeight = 44.dp,
                            spacing = 8.dp,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { isExportCoursesExpanded = !isExportCoursesExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Courses (${exportSelectedCourseIds.size}/${courses.size})",
                                fontSize = 13.sp,
                                color = palette.textPrimary
                            )
                            Icon(
                                imageVector = if (isExportCoursesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isExportCoursesExpanded) "Collapse courses" else "Expand courses",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = isExportCoursesExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            if (courses.isEmpty()) {
                                Text(
                                    text = "No courses found",
                                    fontSize = 12.sp,
                                    color = palette.textMuted,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val allSelected = courses.isNotEmpty() && exportSelectedCourseIds.size >= courses.size
                                    MinimalAllToggleTile(
                                        label = if (allSelected) "All Courses Selected" else "Select All Courses",
                                        selected = allSelected,
                                        onClick = {
                                            exportSelectedCourseIds = if (allSelected) emptySet() else courses.map { it.id }.toSet()
                                        }
                                    )
                                    MinimalOptionGrid(
                                        items = courses,
                                        columns = 2,
                                        itemLabel = { it.title },
                                        itemSubtitle = { course -> "${words.count { it.courseId == course.id }} words" },
                                        isItemSelected = { it.id in exportSelectedCourseIds },
                                        onItemClick = { course ->
                                            exportSelectedCourseIds = if (course.id in exportSelectedCourseIds) {
                                                exportSelectedCourseIds - course.id
                                            } else {
                                                exportSelectedCourseIds + course.id
                                            }
                                        },
                                        showCheckWhenSelected = true,
                                        minTileHeight = 46.dp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (filteredWords.isEmpty()) {
                                        Toast.makeText(context, "No words matched the selected filters", Toast.LENGTH_SHORT).show()
                                    } else {
                                        pendingExportFormat = "json"
                                        showExportSheet = false
                                        filteredDocLauncher.launch("memorizer_filtered_${System.currentTimeMillis()}.json")
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Export JSON", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = {
                                    if (filteredWords.isEmpty()) {
                                        Toast.makeText(context, "No words matched the selected filters", Toast.LENGTH_SHORT).show()
                                    } else {
                                        pendingExportFormat = "csv"
                                        showExportSheet = false
                                        filteredDocLauncher.launch("memorizer_filtered_${System.currentTimeMillis()}.csv")
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Export CSV", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                if (filteredWords.isEmpty()) {
                                    Toast.makeText(context, "No words matched to share", Toast.LENGTH_SHORT).show()
                                } else {
                                    try {
                                        val content = generateFilteredCsv(filteredWords, courses)
                                        val sendIntent = Intent().apply {
                                            action = Intent.ACTION_SEND
                                            putExtra(Intent.EXTRA_TEXT, content)
                                            type = "text/plain"
                                        }
                                        showExportSheet = false
                                        context.startActivity(Intent.createChooser(sendIntent, "Share Filtered Words (CSV)"))
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Share Filtered List (CSV)", fontSize = 13.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------
// Share App APK & Drive Upload Card
// ----------------------------------------------------
private sealed interface PendingDriveUploadTarget {
    data object AppApk : PendingDriveUploadTarget
    data class SelectedFile(val uri: Uri) : PendingDriveUploadTarget
}

@Composable
private fun ShareAppApkCard(
    palette: AppPalette,
    accountEmail: String? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var isUploadingToDrive by remember { mutableStateOf(false) }
    var uploadProgressFraction by remember { mutableFloatStateOf(0f) }
    var uploadStatusText by remember { mutableStateOf<String?>(null) }
    var uploadResultMessage by remember { mutableStateOf<String?>(null) }
    var uploadErrorMessage by remember { mutableStateOf<String?>(null) }
    var pendingDriveTarget by remember { mutableStateOf<PendingDriveUploadTarget?>(null) }

    val appVersion by produceState(initialValue = "1.0") {
        value = withContext(Dispatchers.IO) { ApkShareHelper.getAppVersion(context) }
    }
    val apkSize by produceState(initialValue = "...") {
        value = withContext(Dispatchers.IO) { ApkShareHelper.getApkFileSizeFormatted(context) }
    }

    fun formatBytesMb(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
        else String.format(Locale.US, "%.0f KB", bytes.toDouble() / 1024.0)
    }

    fun executeDriveUpload(accessToken: String, target: PendingDriveUploadTarget) {
        coroutineScope.launch {
            isUploadingToDrive = true
            uploadProgressFraction = 0f
            uploadResultMessage = null
            uploadErrorMessage = null

            val label = when (target) {
                is PendingDriveUploadTarget.AppApk -> "Memorizer_v${appVersion}.apk"
                is PendingDriveUploadTarget.SelectedFile -> "selected file"
            }
            uploadStatusText = "Uploading $label to Google Drive..."

            var lastPercentReported = -1
            val progressCallback: (Long, Long) -> Unit = { sent, total ->
                val fraction = if (total > 0L) (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                val pct = (fraction * 100f).roundToInt()
                if (pct != lastPercentReported || sent >= total) {
                    lastPercentReported = pct
                    coroutineScope.launch(Dispatchers.Main) {
                        uploadProgressFraction = fraction
                        uploadStatusText = if (total > 0L) {
                            "Uploading $label… $pct% (${formatBytesMb(sent)} / ${formatBytesMb(total)})"
                        } else {
                            "Uploading $label…"
                        }
                    }
                }
            }

            val uploadResult: Result<DriveUploadedFileInfo> = when (target) {
                is PendingDriveUploadTarget.AppApk -> {
                    val apkFile = ApkShareHelper.getApkFile(context)
                    if (apkFile == null) {
                        Result.failure(IllegalStateException("APK file could not be accessed on this device."))
                    } else {
                        DriveFolderUploader.uploadFileToDriveFolder(
                            accessToken = accessToken,
                            file = apkFile,
                            fileName = "Memorizer_v${appVersion}.apk",
                            mimeType = "application/vnd.android.package-archive",
                            folderId = DriveFolderUploader.TARGET_FOLDER_ID,
                            onProgress = progressCallback
                        )
                    }
                }
                is PendingDriveUploadTarget.SelectedFile -> {
                    DriveFolderUploader.uploadUriToDriveFolder(
                        context = context,
                        accessToken = accessToken,
                        uri = target.uri,
                        folderId = DriveFolderUploader.TARGET_FOLDER_ID,
                        onProgress = progressCallback
                    )
                }
            }

            isUploadingToDrive = false
            uploadStatusText = null
            pendingDriveTarget = null

            uploadResult.onSuccess { info ->
                val verb = if (info.updatedExisting) "Updated" else "Saved"
                uploadResultMessage = "$verb \"${info.fileName}\" in target Google Drive folder."
                Toast.makeText(context, "$verb ${info.fileName} to Drive", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                uploadErrorMessage = err.localizedMessage ?: "Failed to upload file to Google Drive."
                Toast.makeText(context, uploadErrorMessage, Toast.LENGTH_LONG).show()
            }
        }
    }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val target = pendingDriveTarget
        if (target == null) {
            isUploadingToDrive = false
            return@rememberLauncherForActivityResult
        }
        if (activityResult.resultCode != Activity.RESULT_OK) {
            isUploadingToDrive = false
            pendingDriveTarget = null
            uploadStatusText = null
            uploadErrorMessage = "Google Drive sign-in or permission was cancelled."
            return@rememberLauncherForActivityResult
        }
        DriveFolderUploader.extractTokenFromIntent(context, activityResult.data)
            .onSuccess { token ->
                executeDriveUpload(token, target)
            }
            .onFailure { err ->
                isUploadingToDrive = false
                pendingDriveTarget = null
                uploadStatusText = null
                uploadErrorMessage = err.localizedMessage ?: "Google Drive authorization failed."
            }
    }

    fun startDriveUploadFlow(target: PendingDriveUploadTarget) {
        if (isUploadingToDrive) return
        coroutineScope.launch {
            pendingDriveTarget = target
            isUploadingToDrive = true
            uploadProgressFraction = 0f
            uploadResultMessage = null
            uploadErrorMessage = null
            uploadStatusText = "Authorizing Google Drive access…"

            when (val outcome = DriveFolderUploader.authorizeDriveFolderAccess(context, accountEmail)) {
                is DriveAuthOutcome.Authorized -> {
                    executeDriveUpload(outcome.accessToken, target)
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    try {
                        driveAuthLauncher.launch(
                            IntentSenderRequest.Builder(outcome.pendingIntent.intentSender).build()
                        )
                    } catch (e: Exception) {
                        isUploadingToDrive = false
                        pendingDriveTarget = null
                        uploadStatusText = null
                        uploadErrorMessage = e.localizedMessage ?: "Unable to launch Google Drive consent."
                    }
                }
                is DriveAuthOutcome.Error -> {
                    isUploadingToDrive = false
                    pendingDriveTarget = null
                    uploadStatusText = null
                    uploadErrorMessage = outcome.message
                }
            }
        }
    }

    val docLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                isSaving = true
                val result = ApkShareHelper.saveApkToUri(context, uri)
                isSaving = false
                if (result.isSuccess) {
                    Toast.makeText(context, "APK saved successfully!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Failed to save APK: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val driveFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            startDriveUploadFlow(PendingDriveUploadTarget.SelectedFile(uri))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("share_app_apk_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "APP",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = palette.textMuted,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                Text(
                    text = "Version $appVersion • $apkSize",
                    fontSize = 12.5.sp,
                    color = palette.textMuted
                )
            }
            TextButton(
                onClick = {
                    try {
                        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(DriveFolderUploader.TARGET_FOLDER_URL)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(openIntent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Unable to open Google Drive folder link.", Toast.LENGTH_SHORT).show()
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("open_target_drive_folder_button")
            ) {
                Icon(
                    imageVector = Icons.Default.FolderShared,
                    contentDescription = "Open target Drive folder",
                    tint = IndigoPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "Drive Folder",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = IndigoPrimary
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = {
                    coroutineScope.launch {
                        isSharing = true
                        Toast.makeText(context, "Preparing APK file...", Toast.LENGTH_SHORT).show()
                        val result = ApkShareHelper.shareApkFile(context)
                        isSharing = false
                        if (result.isFailure) {
                            Toast.makeText(context, "Failed: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                enabled = !isSharing,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = IndigoPrimary.copy(alpha = 0.12f),
                    contentColor = IndigoPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("share_apk_button")
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isSharing) "Preparing..." else "Share APK", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }

            OutlinedButton(
                onClick = { docLauncher.launch("Memorizer_v${appVersion}.apk") },
                enabled = !isSaving,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("save_apk_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isSaving) "Saving..." else "Save APK", fontSize = 13.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = { startDriveUploadFlow(PendingDriveUploadTarget.AppApk) },
                enabled = !isUploadingToDrive,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = IndigoPrimary.copy(alpha = 0.12f),
                    contentColor = IndigoPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("save_apk_to_drive_button")
            ) {
                Icon(Icons.Default.CloudUpload, contentDescription = "Save APK to Drive", modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isUploadingToDrive && pendingDriveTarget is PendingDriveUploadTarget.AppApk) "Uploading…" else "APK to Drive",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = { driveFilePickerLauncher.launch(arrayOf("*/*")) },
                enabled = !isUploadingToDrive,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("upload_file_to_drive_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = "Upload file to Drive", tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isUploadingToDrive && pendingDriveTarget is PendingDriveUploadTarget.SelectedFile) "Uploading…" else "File to Drive",
                    fontSize = 13.sp,
                    color = IndigoPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AnimatedVisibility(visible = isUploadingToDrive) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                if (uploadProgressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { uploadProgressFraction },
                        color = IndigoPrimary,
                        trackColor = IndigoPrimary.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = IndigoPrimary,
                        trackColor = IndigoPrimary.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
                if (!uploadStatusText.isNullOrBlank()) {
                    Text(
                        text = uploadStatusText.orEmpty(),
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(top = 5.dp)
                    )
                }
            }
        }

        if (!uploadResultMessage.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Upload succeeded",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = uploadResultMessage.orEmpty(),
                    fontSize = 12.sp,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (!uploadErrorMessage.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "Upload error",
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = uploadErrorMessage.orEmpty(),
                    fontSize = 12.sp,
                    color = Color(0xFFEF4444),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

// ----------------------------------------------------
// Compact Reusable UI Components
// ----------------------------------------------------
@Composable
private fun MinimalSettingsSectionHeader(title: String) {
    val palette = LocalAppPalette.current
    Text(
        text = title,
        fontFamily = PoppinsFontFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = palette.textMuted,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun MinimalActionButtonRow(
    title: String,
    subtitle: String? = null,
    buttonLabel: String,
    isOutlined: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                color = palette.textPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = palette.textMuted
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (isOutlined) {
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 42.dp)
            ) {
                Text(buttonLabel, fontSize = 12.5.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
            }
        } else {
            FilledTonalButton(
                onClick = onClick,
                enabled = enabled,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = IndigoPrimary.copy(alpha = 0.12f),
                    contentColor = IndigoPrimary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 42.dp)
            ) {
                Text(buttonLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SettingsToggleButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    if (selected) {
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = IndigoPrimary,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 40.dp)
        ) {
            Text(text = label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 40.dp)
        ) {
            Text(text = label, fontSize = 12.5.sp, color = palette.textSecondary)
        }
    }
}

@Composable
private fun minimalTextFieldColors(palette: AppPalette): TextFieldColors {
    return TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        cursorColor = IndigoPrimary
    )
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
            Column {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Normal, color = palette.textPrimary)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, fontSize = 12.sp, color = palette.textMuted)
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = IndigoPrimary
            )
        )
    }
}

data class SettingsTabItem(
    val title: String,
    val icon: ImageVector
)

// ----------------------------------------------------
// Compact Modals for Settings
// ----------------------------------------------------
@Composable
fun EditProfileModal(
    currentName: String,
    currentAvatar: String?,
    currentTargetExam: String,
    currentGoal: Int,
    currentBio: String,
    onDismiss: () -> Unit,
    onSave: (name: String, avatar: String?, exam: String, goal: Int, bio: String) -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    var name by remember { mutableStateOf(currentName) }
    var avatarUriState by remember { mutableStateOf(currentAvatar) }
    var targetExam by remember { mutableStateOf(currentTargetExam) }
    var dailyGoalStr by remember { mutableStateOf(currentGoal.toString()) }
    var bio by remember { mutableStateOf(currentBio) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            avatarUriState = uri.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Edit Profile", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(palette.background)
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (!avatarUriState.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUriState,
                            contentDescription = "Avatar",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.AddAPhoto,
                            contentDescription = "Pick Photo",
                            tint = IndigoPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                FilledTonalButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = IndigoPrimary.copy(alpha = 0.12f),
                        contentColor = IndigoPrimary
                    ),
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = if (avatarUriState.isNullOrBlank()) "Choose Photo" else "Change Photo",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                TextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("Display Name", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = targetExam,
                    onValueChange = { targetExam = it },
                    placeholder = { Text("Target Exam (e.g. GRE, IELTS)", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = dailyGoalStr,
                    onValueChange = { dailyGoalStr = it },
                    placeholder = { Text("Daily Word Goal", fontSize = 13.sp, color = palette.textMuted) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = bio,
                    onValueChange = { bio = it },
                    placeholder = { Text("Short Bio", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    maxLines = 2
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(name.trim(), avatarUriState, targetExam.trim(), dailyGoalStr.toIntOrNull() ?: 20, bio.trim())
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textMuted) }
        }
    )
}

@Composable
private fun CompactCreateCourseModal(
    onDismiss: () -> Unit,
    onCreate: (title: String, desc: String?, fileContent: String?, isJson: Boolean) -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Create Course", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text("Course Title", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = desc,
                    onValueChange = { desc = it },
                    placeholder = { Text("Description (Optional)", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    maxLines = 2
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) onCreate(title.trim(), desc.ifBlank { null }, null, false)
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Create", fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textMuted) }
        }
    )
}

@Composable
private fun CompactEditCourseModal(
    course: CourseEntity,
    onDismiss: () -> Unit,
    onSave: (id: String, title: String, desc: String?) -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    var title by remember { mutableStateOf(course.title) }
    var desc by remember { mutableStateOf(course.description ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Edit Course", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text("Course Title", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = desc,
                    onValueChange = { desc = it },
                    placeholder = { Text("Description", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    maxLines = 2
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) onSave(course.id, title.trim(), desc.ifBlank { null })
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Update", fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textMuted) }
        }
    )
}

@Composable
private fun CompactWordModal(
    initialWord: VocabularyWordEntity?,
    activeCourseId: String,
    courses: List<CourseEntity>,
    onDismiss: () -> Unit,
    onSave: (VocabularyWordEntity) -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    var word by remember { mutableStateOf(initialWord?.word ?: "") }
    var meaning by remember { mutableStateOf(initialWord?.meaning ?: "") }
    var group by remember { mutableStateOf(initialWord?.group ?: "1") }
    var synonyms by remember { mutableStateOf(initialWord?.synonyms ?: "") }
    var example by remember { mutableStateOf(initialWord?.example ?: "") }
    var selectedCourseId by remember { mutableStateOf(initialWord?.courseId ?: activeCourseId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(if (initialWord == null) "Add Word" else "Edit Word", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TextField(
                    value = word,
                    onValueChange = { word = it },
                    placeholder = { Text("Word", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = meaning,
                    onValueChange = { meaning = it },
                    placeholder = { Text("Meaning", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = group,
                    onValueChange = { group = it },
                    placeholder = { Text("Group (e.g. 1, 2, 3)", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    singleLine = true
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = synonyms,
                    onValueChange = { synonyms = it },
                    placeholder = { Text("Synonyms (Optional)", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                TextField(
                    value = example,
                    onValueChange = { example = it },
                    placeholder = { Text("Example Sentence (Optional)", fontSize = 13.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (word.isNotBlank() && meaning.isNotBlank()) {
                        val wordEntity = initialWord?.copy(
                            word = word.trim(),
                            meaning = meaning.trim(),
                            group = group.trim().ifBlank { "1" },
                            synonyms = synonyms.ifBlank { null },
                            example = example.ifBlank { null },
                            courseId = selectedCourseId
                        ) ?: VocabularyWordEntity(
                            id = "custom_${System.currentTimeMillis()}",
                            word = word.trim(),
                            meaning = meaning.trim(),
                            group = group.trim().ifBlank { "1" },
                            synonyms = synonyms.ifBlank { null },
                            example = example.ifBlank { null },
                            courseId = selectedCourseId
                        )
                        onSave(wordEntity)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (initialWord == null) "Add" else "Save", fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textMuted) }
        }
    )
}

@Composable
private fun CompactDriveSyncModal(
    initialUrl: String,
    isSyncing: Boolean,
    onDismiss: () -> Unit,
    onSync: (url: String, preserve: Boolean) -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    var url by remember { mutableStateOf("") }
    var preserve by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Sync from Drive / Sheets", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("https://docs.google.com/spreadsheets/...", fontSize = 12.5.sp, color = palette.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 13.5.sp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { preserve = !preserve }
                ) {
                    Checkbox(
                        checked = preserve,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = IndigoPrimary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Preserve existing data", fontSize = 13.sp, color = palette.textPrimary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (url.isNotBlank()) onSync(url.trim(), preserve)
                },
                enabled = !isSyncing,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = if (isSyncing) "Syncing..." else "Sync Now",
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textMuted) }
        }
    )
}

@Composable
private fun CompactQbSyncModal(
    initialUrl: String,
    isSyncing: Boolean,
    onDismiss: () -> Unit,
    onSync: (url: String, clearExisting: Boolean) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var clearExisting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Sync Question Bank", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("Paste Google Drive / Sheets link...", fontSize = 12.5.sp, color = palette.textMuted) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (url.isNotBlank()) {
                                IconButton(onClick = { url = "" }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    val clip = clipboard?.primaryClip
                                    if (clip != null && clip.itemCount > 0) {
                                        val pasteText = clip.getItemAt(0).text?.toString() ?: ""
                                        if (pasteText.isNotBlank()) {
                                            url = pasteText.trim()
                                        }
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "Paste", tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = minimalTextFieldColors(palette),
                    textStyle = LocalTextStyle.current.copy(fontSize = 13.5.sp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { clearExisting = !clearExisting },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = clearExisting,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = IndigoPrimary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Replace existing questions", fontSize = 13.sp, color = palette.textPrimary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (url.isNotBlank()) onSync(url.trim(), clearExisting)
                },
                enabled = url.isNotBlank() && !isSyncing,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = if (isSyncing) "Importing..." else "Import Now",
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSyncing) {
                Text("Cancel", color = palette.textMuted)
            }
        }
    )
}

@Composable
private fun CompactBulkEditModal(
    selectedCount: Int,
    courses: List<CourseEntity>,
    availableGroups: List<String>,
    onDismiss: () -> Unit,
    onApply: (newGroup: String?, newCourseId: String?, newStatus: String?) -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.45f)
    var changeGroupEnabled by remember { mutableStateOf(false) }
    var targetGroup by remember { mutableStateOf("") }

    var changeCourseEnabled by remember { mutableStateOf(false) }
    var targetCourseId by remember { mutableStateOf(courses.firstOrNull()?.id ?: "") }
    var courseDropdownOpen by remember { mutableStateOf(false) }

    var changeStatusEnabled by remember { mutableStateOf(false) }
    var targetStatus by remember { mutableStateOf("know") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Bulk Edit ($selectedCount items)", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Section 1: Change Group
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { changeGroupEnabled = !changeGroupEnabled }
                ) {
                    Checkbox(
                        checked = changeGroupEnabled,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = IndigoPrimary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Change Group", fontWeight = FontWeight.Medium, fontSize = 14.sp, color = palette.textPrimary)
                }

                if (changeGroupEnabled) {
                    TextField(
                        value = targetGroup,
                        onValueChange = { targetGroup = it },
                        placeholder = { Text("Target Group (e.g. 1, 2, 3)", fontSize = 12.5.sp, color = palette.textMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = minimalTextFieldColors(palette),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.5.sp)
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                    if (availableGroups.isNotEmpty()) {
                        MinimalOptionGrid(
                            items = availableGroups,
                            columns = 4,
                            itemLabel = { grp -> if (grp.all { it.isDigit() }) "G$grp" else grp },
                            isItemSelected = { targetGroup == it },
                            onItemClick = { targetGroup = it },
                            showCheckWhenSelected = true,
                            minTileHeight = 38.dp,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                // Section 2: Move to Course
                if (courses.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { changeCourseEnabled = !changeCourseEnabled }
                    ) {
                        Checkbox(
                            checked = changeCourseEnabled,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = IndigoPrimary)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Move to Course", fontWeight = FontWeight.Medium, fontSize = 14.sp, color = palette.textPrimary)
                    }

                    if (changeCourseEnabled) {
                        val selectedCourseObj = courses.firstOrNull { it.id == targetCourseId }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { courseDropdownOpen = true }
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = selectedCourseObj?.title ?: "Select Course",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = IndigoPrimary
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = palette.textMuted)
                            }

                            DropdownMenu(
                                expanded = courseDropdownOpen,
                                onDismissRequest = { courseDropdownOpen = false }
                            ) {
                                courses.forEach { course ->
                                    DropdownMenuItem(
                                        text = { Text(course.title, fontSize = 13.sp) },
                                        onClick = {
                                            targetCourseId = course.id
                                            courseDropdownOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                }

                // Section 3: Change Learning Status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { changeStatusEnabled = !changeStatusEnabled }
                ) {
                    Checkbox(
                        checked = changeStatusEnabled,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = IndigoPrimary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Update Learning Status", fontWeight = FontWeight.Medium, fontSize = 14.sp, color = palette.textPrimary)
                }

                if (changeStatusEnabled) {
                    MinimalStatusIconRow(
                        options = buildStandardStatusOptions(
                            unratedColor = palette.textPrimary,
                            includeAll = false,
                            includeFlagged = false
                        ),
                        isOptionSelected = { targetStatus == it },
                        onSelect = { targetStatus = it },
                        buttonHeight = 44.dp,
                        spacing = 8.dp,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalGroup = if (changeGroupEnabled && targetGroup.isNotBlank()) targetGroup.trim() else null
                    val finalCourse = if (changeCourseEnabled && targetCourseId.isNotBlank()) targetCourseId else null
                    val finalStatus = if (changeStatusEnabled && targetStatus.isNotBlank()) targetStatus else null
                    onApply(finalGroup, finalCourse, finalStatus)
                },
                enabled = changeGroupEnabled || changeCourseEnabled || changeStatusEnabled,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = "Apply ($selectedCount)",
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textMuted)
            }
        }
    )
}

private fun generateFilteredJson(
    filteredWords: List<VocabularyWordEntity>,
    courses: List<CourseEntity>,
    statusTags: Set<String>
): String {
    val courseMap = courses.associateBy { it.id }
    val root = JSONObject()
    root.put("app", "Memorizer")
    root.put("type", "filtered_export")
    root.put("version", "2.0")
    root.put("timestamp", System.currentTimeMillis())
    root.put("totalWords", filteredWords.size)
    val tagsArray = JSONArray()
    if (statusTags.isEmpty()) {
        tagsArray.put("all")
    } else {
        statusTags.forEach { tagsArray.put(it) }
    }
    root.put("selectedStatuses", tagsArray)

    val coursesArray = JSONArray()
    courses.filter { c -> filteredWords.any { it.courseId == c.id } }.forEach { c ->
        val cObj = JSONObject()
        cObj.put("id", c.id)
        cObj.put("title", c.title)
        cObj.put("description", c.description ?: "")
        coursesArray.put(cObj)
    }
    root.put("courses", coursesArray)

    val wordsArray = JSONArray()
    filteredWords.forEach { w ->
        val wObj = JSONObject()
        wObj.put("id", w.id)
        wObj.put("courseId", w.courseId)
        wObj.put("courseTitle", courseMap[w.courseId]?.title ?: "General")
        wObj.put("word", w.word)
        wObj.put("meaning", w.meaning)
        wObj.put("group", w.group)
        wObj.put("synonyms", w.synonyms ?: "")
        wObj.put("extraWord", w.extraWord ?: "")
        wObj.put("extraMeaning", w.extraMeaning ?: "")
        wObj.put("example", w.example ?: "")
        wObj.put("mnemonic", w.mnemonic ?: "")
        wObj.put("status", w.status)
        wObj.put("isReported", w.isReported)
        wObj.put("reportReason", w.reportReason ?: "")
        wObj.put("quizCorrectCount", w.quizCorrectCount)
        wObj.put("quizIncorrectCount", w.quizIncorrectCount)
        wordsArray.put(wObj)
    }
    root.put("words", wordsArray)
    return root.toString(2)
}

private fun generateFilteredCsv(
    filteredWords: List<VocabularyWordEntity>,
    courses: List<CourseEntity>
): String {
    val courseMap = courses.associateBy { it.id }
    val sb = StringBuilder()
    sb.append("id,courseId,courseTitle,group,word,meaning,example,synonyms,extraWord,mnemonic,status,isReported,reportReason\n")
    filteredWords.forEach { w ->
        sb.append("\"${w.id}\",")
        sb.append("\"${w.courseId}\",")
        sb.append("\"${(courseMap[w.courseId]?.title ?: "General").replace("\"", "\"\"")}\",")
        sb.append("\"${w.group.replace("\"", "\"\"")}\",")
        sb.append("\"${w.word.replace("\"", "\"\"")}\",")
        sb.append("\"${w.meaning.replace("\"", "\"\"")}\",")
        sb.append("\"${(w.example ?: "").replace("\"", "\"\"")}\",")
        sb.append("\"${(w.synonyms ?: "").replace("\"", "\"\"")}\",")
        sb.append("\"${(w.extraWord ?: "").replace("\"", "\"\"")}\",")
        sb.append("\"${(w.mnemonic ?: "").replace("\"", "\"\"")}\",")
        sb.append("\"${w.status}\",")
        sb.append("\"${w.isReported}\",")
        sb.append("\"${(w.reportReason ?: "").replace("\"", "\"\"")}\"\n")
    }
    return sb.toString()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WordSwipeableCard(
    word: VocabularyWordEntity,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    palette: AppPalette,
    onSelectToggle: () -> Unit,
    onLongClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleFlag: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val maxDrag = 150f
    val triggerThreshold = 80f

    val statusColor = when (word.status) {
        "know" -> EmeraldSuccess
        "confusion" -> AmberWarning
        "dont_know" -> Color(0xFFDC2626)
        else -> palette.textPrimary
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val currentOffset = offsetX.value
            if (currentOffset != 0f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            if (currentOffset > 0) IndigoPrimary.copy(alpha = 0.92f)
                            else Color(0xFFDC2626).copy(alpha = 0.92f)
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = if (currentOffset > 0) Alignment.CenterStart else Alignment.CenterEnd
                ) {
                    if (currentOffset > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.clickable {
                                    coroutineScope.launch { offsetX.animateTo(0f) }
                                    onEdit()
                                }
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit", tint = Color.White, modifier = Modifier.size(16.dp))
                                Text("Edit", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.clickable {
                                    coroutineScope.launch { offsetX.animateTo(0f) }
                                    onToggleFlag()
                                }
                            ) {
                                Icon(
                                    if (word.isReported) Icons.Default.Flag else Icons.Default.OutlinedFlag,
                                    contentDescription = "Flag",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(if (word.isReported) "Unflag" else "Flag", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable {
                                coroutineScope.launch { offsetX.animateTo(0f) }
                                onDelete()
                            }
                        ) {
                            Text("Delete", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                    .background(palette.background)
                    .pointerInput(word.id, isSelectionMode) {
                        if (!isSelectionMode) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    coroutineScope.launch {
                                        val currentVal = offsetX.value
                                        offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                        if (currentVal > triggerThreshold) {
                                            onEdit()
                                        } else if (currentVal < -triggerThreshold) {
                                            onDelete()
                                        }
                                    }
                                },
                                onDragCancel = {
                                    coroutineScope.launch { offsetX.animateTo(0f) }
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    coroutineScope.launch {
                                        val newOffset = (offsetX.value + dragAmount).coerceIn(-maxDrag, maxDrag)
                                        offsetX.snapTo(newOffset)
                                    }
                                }
                            )
                        }
                    }
                    .combinedClickable(
                        onClick = {
                            if (isSelectionMode) {
                                onSelectToggle()
                            }
                        },
                        onLongClick = onLongClick
                    )
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isSelectionMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = IndigoPrimary,
                            uncheckedColor = palette.textMuted
                        )
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = word.word,
                            fontFamily = selectFontForText(word.word),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp,
                            color = statusColor
                        )

                        if (word.isReported) {
                            Icon(
                                Icons.Default.Flag,
                                contentDescription = "Flagged",
                                tint = Color(0xFFDC2626),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    Text(
                        text = word.meaning,
                        fontFamily = selectFontForText(word.meaning),
                        fontSize = 12.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!word.example.isNullOrBlank()) {
                        Text(
                            text = word.example,
                            fontFamily = selectFontForText(word.example),
                            fontSize = 11.sp,
                            color = palette.textMuted.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (word.isReported && !word.reportReason.isNullOrBlank()) {
                        Text(
                            text = "Reason: ${word.reportReason}",
                            fontSize = 11.sp,
                            color = Color(0xFFDC2626),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isSelectionMode) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Edit word",
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.45f))
    }
}

@Composable
private fun VocabularyFilterDialog(
    courses: List<CourseEntity>,
    words: List<VocabularyWordEntity>,
    selectedCourseId: String,
    onSelectCourse: (String) -> Unit,
    availableGroups: List<String>,
    wordsInCourseCount: Int,
    selectedGroup: String,
    onSelectGroup: (String) -> Unit,
    selectedStatusFilters: Set<String>,
    onToggleStatusFilter: (String) -> Unit,
    onClearStatusFilters: () -> Unit,
    onResetAllFilters: () -> Unit,
    onDismiss: () -> Unit,
    palette: AppPalette
) {
    val dividerColor = palette.border.copy(alpha = 0.45f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filter Vocabulary", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = palette.textPrimary)
                OutlinedButton(
                    onClick = onResetAllFilters,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 38.dp)
                ) {
                    Text("Reset", fontSize = 12.5.sp, color = IndigoPrimary, fontWeight = FontWeight.Medium)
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
                // 1. Status Filter (Minimal iconized buttons)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MinimalSettingsSectionHeader("STATUS")
                        if (selectedStatusFilters.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndigoPrimary,
                                modifier = Modifier
                                    .padding(bottom = 6.dp)
                                    .clickable { onClearStatusFilters() }
                            )
                        }
                    }

                    MinimalStatusIconRow(
                        options = buildStandardStatusOptions(
                            unratedColor = palette.textPrimary,
                            includeAll = true,
                            includeFlagged = true
                        ),
                        isOptionSelected = { stKey ->
                            if (stKey == "all") selectedStatusFilters.isEmpty() else selectedStatusFilters.contains(stKey)
                        },
                        onSelect = { stKey ->
                            if (stKey == "all") onClearStatusFilters() else onToggleStatusFilter(stKey)
                        },
                        buttonHeight = 44.dp,
                        spacing = 8.dp
                    )
                }

                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                // 2. Groups (All Groups + 4-col grid matching screenshot)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MinimalSettingsSectionHeader("GROUPS")
                        if (selectedGroup != "all") {
                            Text(
                                text = "Clear",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = IndigoPrimary,
                                modifier = Modifier
                                    .padding(bottom = 6.dp)
                                    .clickable { onSelectGroup("all") }
                            )
                        }
                    }

                    MinimalAllToggleTile(
                        label = "All Groups ($wordsInCourseCount)",
                        selected = selectedGroup == "all",
                        onClick = { onSelectGroup("all") }
                    )

                    if (availableGroups.isNotEmpty()) {
                        MinimalOptionGrid(
                            items = availableGroups,
                            columns = 4,
                            itemLabel = { grp -> if (grp.all { it.isDigit() }) "G$grp" else grp },
                            isItemSelected = { selectedGroup == it },
                            onItemClick = { grp ->
                                onSelectGroup(if (selectedGroup == grp) "all" else grp)
                            },
                            showCheckWhenSelected = true,
                            minTileHeight = 40.dp
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                // 3. Courses (All Courses + 2-col grid)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MinimalSettingsSectionHeader("COURSES")

                    MinimalAllToggleTile(
                        label = "All Courses (${words.size})",
                        selected = selectedCourseId == "all",
                        onClick = { onSelectCourse("all") }
                    )

                    if (courses.isNotEmpty()) {
                        MinimalOptionGrid(
                            items = courses,
                            columns = 2,
                            itemLabel = { it.title },
                            itemSubtitle = { c -> "${words.count { it.courseId == c.id }} words" },
                            isItemSelected = { selectedCourseId == it.id },
                            onItemClick = { course ->
                                onSelectCourse(if (selectedCourseId == course.id) "all" else course.id)
                            },
                            showCheckWhenSelected = true,
                            minTileHeight = 46.dp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Done", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    )
}
