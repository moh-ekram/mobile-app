package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.ui.components.DriveConnectOfferSheet
import com.example.ui.components.DriveRestoreConfirmationSheet
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.MemorizerViewModel
import com.example.widget.DailyVocabWidgetProvider
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var isScreenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                context?.let { ctx ->
                    try {
                        val prefs = ctx.getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                        val onHomeReturn = prefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_ON_HOME_RETURN, true)
                        if (onHomeReturn) {
                            DailyVocabWidgetProvider.updateAllWidgets(ctx)
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("MainActivity", "Error updating widgets on screen wake", e)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        try {
            // Start frequent 10-second background ticker
            DailyVocabWidgetProvider.startFrequentTicker(this)
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error starting frequent ticker", e)
        }

        try {
            // Initialize notification channel and schedule reminder if enabled
            com.example.notification.NotificationHelper.createNotificationChannel(this)
            if (com.example.notification.NotificationHelper.isNotificationEnabled(this)) {
                com.example.notification.NotificationHelper.rescheduleNext(this)
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error in notification setup", e)
        }

        // Register screen wake / unlock receiver for instant widget updates with Android 14+ export flag
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isScreenReceiverRegistered = true
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error registering screenReceiver", e)
        }

        setContent {
            val viewModel: MemorizerViewModel = viewModel()
            memorizerViewModel = viewModel
            LaunchedEffect(intent) {
                handleIncomingSendIntent(intent, viewModel)
            }
            val isDarkTheme by viewModel.isDarkTheme.collectAsState()
            MyApplicationTheme(darkTheme = isDarkTheme) {
                MemorizerApp(viewModel = viewModel)
            }
        }
    }

    private var memorizerViewModel: MemorizerViewModel? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingSendIntent(intent, memorizerViewModel)
    }

    private fun handleIncomingSendIntent(incomingIntent: Intent?, vm: MemorizerViewModel? = memorizerViewModel) {
        try {
            val targetRoute = incomingIntent?.getStringExtra("target_route")
            if (!targetRoute.isNullOrBlank()) {
                vm?.setRoute(targetRoute)
            }
            if (incomingIntent?.action == Intent.ACTION_SEND) {
                val clipText = try {
                    val clip = incomingIntent.clipData
                    if (clip != null && clip.itemCount > 0) {
                        clip.getItemAt(0)?.text?.toString()
                    } else null
                } catch (_: Exception) { null }
                val text = incomingIntent.getStringExtra(Intent.EXTRA_TEXT) ?: clipText
                if (!text.isNullOrBlank()) {
                    vm?.setPendingSharedTextOrUrl(text.trim())
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error handling incoming send intent", e)
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            DailyVocabWidgetProvider.startFrequentTicker(this)
            com.example.widget.ConfusionSetWidgetProvider.startFrequentTicker(this)
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error starting ticker in onResume", e)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Called when user presses Home or switches apps to leave to home screen
        triggerHomeReturnUpdate()
    }

    override fun onStop() {
        super.onStop()
        // Ensure widget is freshly updated when app goes into background/home
        triggerHomeReturnUpdate()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isScreenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
                isScreenReceiverRegistered = false
            } catch (_: Exception) {}
        }
    }

    private fun triggerHomeReturnUpdate() {
        try {
            val prefs = getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val onHomeReturn = prefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_ON_HOME_RETURN, true)
            if (onHomeReturn) {
                DailyVocabWidgetProvider.updateAllWidgets(applicationContext)
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error in triggerHomeReturnUpdate", e)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        try {
            if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                com.example.notification.NotificationHelper.rescheduleNext(this)
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error in onRequestPermissionsResult", e)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemorizerApp(viewModel: MemorizerViewModel = viewModel()) {
    val currentUser by viewModel.currentUser.collectAsState()
    val managedUsers by viewModel.managedUsers.collectAsState()
    val currentRoute by viewModel.currentRoute.collectAsState()
    val allCourses by viewModel.allCourses.collectAsState()
    val activeCourseId by viewModel.activeCourseId.collectAsState()
    val allWords by viewModel.allWords.collectAsState()
    val filteredWords by viewModel.filteredWords.collectAsState()
    val currentWordIdx by viewModel.currentWordIndex.collectAsState()
    val selectedGroup by viewModel.selectedGroup.collectAsState()
    val selectedStatus by viewModel.selectedStatusFilter.collectAsState()
    val selectedGroups by viewModel.selectedGroups.collectAsState()
    val selectedStatuses by viewModel.selectedStatuses.collectAsState()
    val cardSortOrder by viewModel.cardSortOrder.collectAsState()
    val distinctGroups by viewModel.distinctGroups.collectAsState()
    val allQuestions by viewModel.allQuestions.collectAsState()
    val allArticles by viewModel.allArticles.collectAsState()
    val allArticleBookGroups by viewModel.allArticleBookGroups.collectAsState()
    val activeArticle by viewModel.activeArticle.collectAsState()
    val isSyncingArticles by viewModel.isSyncingArticles.collectAsState()
    val articleSyncUrl by viewModel.articleSyncUrl.collectAsState()
    val customBackupTreeUri by viewModel.customBackupTreeUri.collectAsState()
    val userProgress by viewModel.userProgress.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()
    val isFocusMode by viewModel.isFocusMode.collectAsState()
    val isFlipAnimationEnabled by viewModel.isFlipAnimationEnabled.collectAsState()
    val isHapticEnabled by viewModel.isHapticEnabled.collectAsState()
    val isSyncingDrive by viewModel.isSyncingDrive.collectAsState()
    val driveSyncUrl by viewModel.driveSyncUrl.collectAsState()
    val driveSyncSummary by viewModel.driveSyncSummary.collectAsState()
    val driveCourses by viewModel.driveCourses.collectAsState()
    val isRefreshingDriveCourses by viewModel.isRefreshingDriveCourses.collectAsState()
    val driveQBFiles by viewModel.driveQBFiles.collectAsState()
    val isRefreshingDriveQB by viewModel.isRefreshingDriveQB.collectAsState()
    val downloadingCourseFileIds by viewModel.downloadingCourseFileIds.collectAsState()
    val qbSyncUrl by viewModel.qbSyncUrl.collectAsState()
    val isSyncingQB by viewModel.isSyncingQB.collectAsState()
    val selectedCourseIds by viewModel.selectedCourseIds.collectAsState()
    val showOnlyFlagged by viewModel.showOnlyFlagged.collectAsState()
    val allBooks by viewModel.allBooks.collectAsState()
    val allBookBookmarks by viewModel.allBookBookmarks.collectAsState()
    val allBookHighlights by viewModel.allBookHighlights.collectAsState()
    val allBookNotes by viewModel.allBookNotes.collectAsState()
    val driveBooks by viewModel.driveBooks.collectAsState()
    val isRefreshingDriveBooks by viewModel.isRefreshingDriveBooks.collectAsState()
    val downloadingBookFileIds by viewModel.downloadingBookFileIds.collectAsState()
    val isImportingBooks by viewModel.isImportingBooks.collectAsState()
    val bookImportStatusText by viewModel.bookImportStatusText.collectAsState()
    val activeBookTarget by viewModel.activeBookTarget.collectAsState()
    val ebookReaderPreferences by viewModel.ebookReaderPreferences.collectAsState()
    val loginError by viewModel.loginError.collectAsState()
    val loginInfo by viewModel.loginInfo.collectAsState()
    val isAuthLoading by viewModel.isAuthLoading.collectAsState()
    val phoneVerificationId by viewModel.phoneVerificationId.collectAsState()
    val pendingPhoneNumber by viewModel.pendingPhoneNumber.collectAsState()
    val isSyncingCloud by viewModel.isSyncingCloud.collectAsState()
    val lastCloudSyncAt by viewModel.lastCloudSyncAt.collectAsState()
    val isAdminEmailVerified by viewModel.isAdminEmailVerified.collectAsState()
    val googleDriveBackupState by viewModel.googleDriveBackupState.collectAsState()
    val pendingDriveAuthIntent by viewModel.pendingDriveAuthIntent.collectAsState()
    val allExamCourses by viewModel.allExamCourses.collectAsState()
    val allExams by viewModel.allExams.collectAsState()
    val allExamAttempts by viewModel.allExamAttempts.collectAsState()
    val isImportingExams by viewModel.isImportingExams.collectAsState()
    val examSyncUrl by viewModel.examSyncUrl.collectAsState()
    val palette = LocalAppPalette.current

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onGoogleDriveAuthResult(result.resultCode, result.data)
    }

    LaunchedEffect(pendingDriveAuthIntent) {
        val intent = pendingDriveAuthIntent ?: return@LaunchedEffect
        viewModel.consumePendingDriveAuthIntent()
        try {
            driveAuthLauncher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Failed to launch Google Drive consent intent", e)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            scope.launch {
                snackbarHostState.showSnackbar(msg)
                viewModel.clearStatusMessage()
            }
        }
    }

    // System Back Button Handling
    val canNavigateBack = activeBookTarget != null || currentRoute != "home" || activeArticle != null || viewModel.hasBackStack()
    BackHandler(enabled = canNavigateBack) {
        if (activeBookTarget != null) {
            viewModel.clearActiveBookTarget()
        } else if (activeArticle != null) {
            viewModel.selectArticle(null)
        } else if (currentRoute == "flashcard") {
            if (isFocusMode) {
                viewModel.setFocusMode(false)
            }
            viewModel.setRoute("home")
        } else {
            viewModel.navigateBack()
        }
    }

        val user = currentUser
        if (user == null) {
            LoginScreen(
                errorMessage = loginError,
                infoMessage = loginInfo,
                isLoading = isAuthLoading,
                phoneVerificationId = phoneVerificationId,
                pendingPhoneNumber = pendingPhoneNumber,
                onClearMessages = { viewModel.clearLoginError() },
                onEmailLogin = { email, pass, isSignUp -> viewModel.loginWithEmail(email, pass, isSignUp) },
                onForgotPassword = { email -> viewModel.sendPasswordReset(email) },
                onRequestPhoneOtp = { act, phone -> viewModel.requestPhoneOtp(act, phone) },
                onVerifyPhoneOtp = { code -> viewModel.verifyPhoneOtp(code) },
                onResendPhoneOtp = { act -> viewModel.resendPhoneOtp(act) },
                onResetPhoneStep = { viewModel.resetPhoneVerificationStep() },
                onGoogleLogin = { act -> viewModel.loginWithGoogle(act) },
                onSkip = { viewModel.skipLoginAsGuest() }
            )
        } else {
        var selectedGameSection by remember { mutableStateOf<String?>(null) }
        var isExamSessionActive by remember { mutableStateOf(false) }
        var showFlashcardFilterDialog by remember { mutableStateOf(false) }
        var showHomeProfileDialog by remember { mutableStateOf(false) }

        LaunchedEffect(currentRoute) {
            if (currentRoute != "games") selectedGameSection = null
            if (currentRoute != "exam") isExamSessionActive = false
        }

        val isArticleReading = activeArticle != null
        val hideTopBar = (currentRoute == "flashcard" && isFocusMode) ||
                         currentRoute == "article_reader" ||
                         currentRoute == "question_bank" ||
                         currentRoute == "course_quiz" ||
                         currentRoute == "courses" ||
                         currentRoute == "books" ||
                         (currentRoute == "exam" && isExamSessionActive) ||
                         (currentRoute == "games" && selectedGameSection != null)
        val hideBottomBar = currentRoute == "flashcard" ||
                            currentRoute == "question_bank" ||
                            currentRoute == "course_quiz" ||
                            isArticleReading ||
                            (currentRoute == "exam" && isExamSessionActive) ||
                            (currentRoute == "games" && selectedGameSection != null)

        Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                if (!hideTopBar) {
                    TopAppBar(
                        navigationIcon = {
                            if (currentRoute != "home") {
                                IconButton(onClick = { viewModel.setRoute("home") }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back to Home",
                                        tint = palette.textPrimary
                                    )
                                }
                            }
                        },
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (currentRoute == "home") {
                                    // [m] Memorizer icon is ONLY visible on the main Dashboard
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(IndigoPrimary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "M",
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color.White
                                        )
                                    }
                                    Text(
                                        text = "Memorizer",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = palette.textPrimary
                                    )
                                } else {
                                    // On all other screens, the [m] Memorizer icon is EXPLICITLY HIDDEN
                                    val screenTitle = when (currentRoute) {
                                        "flashcard" -> "Flashcards"
                                        "games" -> "Features"
                                        "course_quiz" -> "Quiz test"
                                        "books" -> "Books"
                                        "exam" -> "Exam"
                                        "confusion_set" -> "Confusion Set"
                                        "courses" -> "Course Library"
                                        "settings", "manage_words", "profile" -> "Settings"
                                        else -> currentRoute.replaceFirstChar { it.uppercase() }
                                    }
                                    Text(
                                        text = screenTitle,
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        },
                        actions = {
                            if (currentRoute == "home") {
                                // Home screen user avatar in top right corner (Clickable -> Opens Profile popup)
                                Box(
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (palette.isDark) Color(0xFF1E293B) else IndigoLight)
                                        .border(1.5.dp, IndigoPrimary.copy(alpha = 0.8f), CircleShape)
                                        .clickable { showHomeProfileDialog = true }
                                        .testTag("home_user_avatar_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val avatarUrl = user.avatarUri
                                    if (!avatarUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = avatarUrl,
                                            contentDescription = "User Profile",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        val firstLetter = user.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "U"
                                        Text(
                                            text = firstLetter,
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = IndigoPrimary
                                        )
                                    }
                                }
                            } else if (currentRoute == "flashcard") {
                                val hasActiveFilters = selectedGroups.isNotEmpty() || selectedStatuses.isNotEmpty() || cardSortOrder != "default" || showOnlyFlagged
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(end = 4.dp)
                                ) {
                                    IconButton(
                                        onClick = { showFlashcardFilterDialog = true },
                                        modifier = Modifier.testTag("flashcard_filter_icon_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Style,
                                            contentDescription = "Flashcard Filters",
                                            tint = if (hasActiveFilters) (if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary) else palette.textPrimary
                                        )
                                    }

                                    IconButton(
                                        onClick = { viewModel.setFocusMode(true) },
                                        modifier = Modifier.testTag("flashcard_fullscreen_icon_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Fullscreen,
                                            contentDescription = "Full Screen Focus Mode",
                                            tint = palette.textPrimary
                                        )
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = palette.surface,
                            titleContentColor = palette.textPrimary
                        )
                    )
                }
            },
            bottomBar = {
                if (!hideBottomBar) {
                    NavigationBar(
                        containerColor = palette.surface,
                        tonalElevation = 8.dp,
                        modifier = Modifier.testTag("main_navigation_bar")
                    ) {
                        val navItems = listOf(
                            NavigationItem("home", "Home", Icons.Default.Home),
                            NavigationItem("flashcard", "Flashcard", Icons.Default.Style),
                            NavigationItem("books", "Books", Icons.AutoMirrored.Filled.MenuBook),
                            NavigationItem("exam", "Exam", Icons.Default.Assignment),
                            NavigationItem("settings", "Settings", Icons.Default.Settings)
                        )

                        navItems.forEach { item ->
                            val selected = when (item.route) {
                                "settings" -> currentRoute == "settings" || currentRoute == "manage_words" || currentRoute == "profile"
                                else -> currentRoute == item.route
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.setRoute(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = item.label,
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary,
                                    selectedTextColor = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary,
                                    unselectedIconColor = palette.textMuted,
                                    unselectedTextColor = palette.textMuted,
                                    indicatorColor = if (palette.isDark) Color(0xFF312E81) else IndigoLight
                                ),
                                modifier = Modifier.testTag("nav_item_${item.route}")
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = palette.background
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                Crossfade(targetState = currentRoute, label = "screen_transition") { route ->
                    when (route) {
                        "home" -> HomeScreen(
                            user = currentUser,
                            words = allWords,
                            courses = allCourses,
                            activeCourseId = activeCourseId,
                            onSelectCourse = { cId -> viewModel.setActiveCourse(cId) },
                            onCreateCourseClick = { viewModel.setRoute("courses") },
                            onNavigate = { target -> viewModel.setRoute(target) },
                            onSelectGroup = { grp -> viewModel.selectGroup(grp) },
                            onSelectStatus = { status ->
                                viewModel.selectStatusFilter(status)
                                viewModel.setRoute("flashcard")
                            },
                            onSelectFlagged = {
                                viewModel.setShowOnlyFlagged(true)
                                viewModel.setRoute("flashcard")
                            },
                            onRefreshWidget = { viewModel.cycleNextWidgetWord() }
                        )
                        "flashcard" -> {
                            val totalFlaggedCount = remember(allWords, activeCourseId) {
                                allWords.count { (activeCourseId == null || it.courseId == activeCourseId) && it.isReported }
                            }
                            FlashcardScreen(
                                words = filteredWords,
                                currentIndex = currentWordIdx,
                                courseName = allCourses.find { it.id == activeCourseId }?.title ?: "Vocabulary",
                                selectedGroups = selectedGroups,
                                selectedStatuses = selectedStatuses,
                                sortOrder = cardSortOrder,
                                availableGroups = distinctGroups,
                                isFocusMode = isFocusMode,
                                isFlipAnimationEnabled = isFlipAnimationEnabled,
                                isHapticEnabled = isHapticEnabled,
                                showOnlyFlagged = showOnlyFlagged,
                                totalFlaggedCount = totalFlaggedCount,
                                showFilterDialog = showFlashcardFilterDialog,
                                onDismissFilterDialog = { showFlashcardFilterDialog = false },
                                onToggleShowOnlyFlagged = { viewModel.toggleShowOnlyFlagged() },
                                onToggleFocusMode = { enable -> viewModel.setFocusMode(enable) },
                                onToggleGroup = { grp -> viewModel.toggleGroup(grp) },
                                onClearGroups = { viewModel.clearGroups() },
                                onToggleStatus = { st -> viewModel.toggleStatus(st) },
                                onClearStatuses = { viewModel.clearStatuses() },
                                onSetSortOrder = { ord -> viewModel.setCardSortOrder(ord) },
                                onReshuffle = { viewModel.reshuffleCards() },
                                onResetAllFilters = { viewModel.resetAllCardFilters() },
                                onRate = { id, st -> viewModel.rateWord(id, st) },
                                onReportWord = { id, isReported, reason -> viewModel.reportWord(id, isReported, reason) },
                                onNext = { viewModel.nextWord() },
                                onPrevious = { viewModel.previousWord() },
                                onBack = {
                                    viewModel.setRoute("home")
                                }
                            )
                        }
                        "games", "course_quiz", "question_bank", "confusion_set" -> GamePracticeScreen(
                            questions = allQuestions,
                            courses = allCourses,
                            activeCourseId = activeCourseId,
                            driveCourses = driveCourses,
                            isRefreshingDriveCourses = isRefreshingDriveCourses,
                            driveQBFiles = driveQBFiles,
                            isRefreshingDriveQB = isRefreshingDriveQB,
                            downloadingCourseFileIds = downloadingCourseFileIds,
                            onRefreshDriveCourses = { viewModel.refreshDriveCoursesList() },
                            onRefreshDriveQB = { viewModel.refreshDriveQBList() },
                            onDownloadDriveQB = { item -> viewModel.downloadAndAddDriveQB(item) },
                            initialSection = when (currentRoute) {
                                "course_quiz" -> "course_quiz"
                                "question_bank" -> "question_bank"
                                "confusion_set" -> "confusion_set"
                                else -> null
                            },
                            onCompleteQuiz = { score, total ->
                                viewModel.recordQuizCompletion(score, total)
                            },
                            onRecordWordQuizAnswer = { wId, isCorrect ->
                                viewModel.recordWordQuizAnswer(wId, isCorrect)
                            },
                            onUpdateQuestionStatus = { id, st ->
                                viewModel.updateQuestionStatus(id, st)
                            },
                            onDeleteQuestionsByBank = { bName ->
                                viewModel.deleteQuestionsByBankName(bName)
                            },
                            onRenameBank = { old, new ->
                                viewModel.renameBank(old, new)
                            },
                            onImportQBBytes = { bytes, fileName, clear ->
                                viewModel.importQuestionBankBytes(bytes, fileName, clear)
                            },
                            onAddSampleData = {
                                viewModel.addSampleData(force = true)
                            },
                            onBackupQBProgress = { viewModel.backupQbProgress() },
                            onRestoreQBProgress = { bytes -> viewModel.restoreQbProgressBytes(bytes) },
                            articles = allArticles,
                            activeArticle = activeArticle,
                            words = allWords,
                            bookGroups = allArticleBookGroups,
                            onSelectArticle = { art -> viewModel.setActiveArticle(art) },
                            onSaveArticle = { title, content, author, id ->
                                viewModel.saveArticle(title, content, author, id)
                            },
                            onSaveParsedArticle = { item ->
                                viewModel.saveParsedArticle(item)
                            },
                            onSaveArticlesBatch = { batch ->
                                viewModel.saveArticlesBatch(batch)
                            },
                            onSaveParsedArticlesBatch = { items ->
                                viewModel.saveParsedArticlesBatch(items)
                            },
                            onDeleteArticle = { id -> viewModel.deleteArticle(id) },
                            onRateWord = { id, st -> viewModel.rateWord(id, st) },
                            onSaveBookGroup = { title, subtitle, ids, existingId ->
                                viewModel.saveArticleBookGroup(title, subtitle, ids, existingId)
                            },
                            onDeleteBookGroup = { id -> viewModel.deleteArticleBookGroup(id) },
                            onFindBookPassages = { question ->
                                viewModel.findBookPassagesForQuestion(question)
                            },
                            onOpenBookPassage = { match ->
                                viewModel.openBookInReader(
                                    bookId = match.bookId,
                                    pageNumber = match.pageNumber,
                                    highlightQuery = match.bestLine.ifBlank { match.passageSnippet },
                                    highlightParagraph = match.passageSnippet
                                )
                            },
                            onBack = { viewModel.navigateBack() },
                            onSectionChange = { selectedGameSection = it }
                        )
                        "books" -> BookLibraryScreen(
                            books = allBooks,
                            bookmarks = allBookBookmarks,
                            highlights = allBookHighlights,
                            notes = allBookNotes,
                            driveBooks = driveBooks,
                            isRefreshingDriveBooks = isRefreshingDriveBooks,
                            downloadingBookFileIds = downloadingBookFileIds,
                            isImportingBooks = isImportingBooks,
                            bookImportStatusText = bookImportStatusText,
                            observeBookToc = { bId -> viewModel.bookRepository.getTocForBook(bId) },
                            onImportBookUris = { uris -> viewModel.importBooksFromUris(uris) },
                            onImportFolderUri = { uri -> viewModel.importBooksFromFolderUri(uri) },
                            onRefreshDriveBooks = { folderId -> viewModel.refreshDriveBooksList(folderId) },
                            onDownloadDriveBook = { item -> viewModel.downloadAndAddDriveBook(item) },
                            onDownloadAllDriveBooks = { viewModel.downloadAllDriveBooks() },
                            onOpenReader = { bId, page ->
                                viewModel.openBookInReader(
                                    bookId = bId,
                                    pageNumber = page
                                )
                            },
                            onUpdateBookMetadata = { bId, title, author, subject, desc ->
                                viewModel.updateBookMetadata(bId, title, author, subject, desc)
                            },
                            onReindexBook = { bId -> viewModel.reindexBook(bId) },
                            onDeleteBook = { book -> viewModel.deleteBook(book) },
                            onBack = { viewModel.navigateBack() }
                        )
                        "article_reader" -> {
                            val pendingShared by viewModel.pendingSharedTextOrUrl.collectAsState()
                            ArticleReaderScreen(
                                articles = allArticles,
                                activeArticle = activeArticle,
                                words = allWords,
                                courses = allCourses,
                                bookGroups = allArticleBookGroups,
                                isSyncing = isSyncingArticles,
                                syncUrl = articleSyncUrl,
                                pendingSharedTextOrUrl = pendingShared,
                                onClearPendingShared = { viewModel.clearPendingSharedTextOrUrl() },
                                onSync = { source -> viewModel.syncArticles(source) },
                                onSetSyncUrl = { url -> viewModel.setArticleSyncUrl(url) },
                                onSelectArticle = { art -> viewModel.setActiveArticle(art) },
                                onSaveArticle = { title, content, author, id ->
                                    viewModel.saveArticle(title, content, author, id)
                                },
                                onSaveParsedArticle = { item ->
                                    viewModel.saveParsedArticle(item)
                                },
                                onSaveArticlesBatch = { batch ->
                                    viewModel.saveArticlesBatch(batch)
                                },
                                onSaveParsedArticlesBatch = { items ->
                                    viewModel.saveParsedArticlesBatch(items)
                                },
                                onDeleteArticle = { id -> viewModel.deleteArticle(id) },
                                onRateWord = { id, st -> viewModel.rateWord(id, st) },
                                onSaveBookGroup = { title, subtitle, ids, existingId ->
                                    viewModel.saveArticleBookGroup(title, subtitle, ids, existingId)
                                },
                                onDeleteBookGroup = { id -> viewModel.deleteArticleBookGroup(id) },
                                onAddSampleData = { viewModel.addSampleData(force = true) },
                                onBack = { viewModel.navigateBack() }
                            )
                        }
                        "courses" -> CoursesScreen(
                            courses = allCourses,
                            activeCourseId = activeCourseId,
                            words = allWords,
                            isSyncingDrive = isSyncingDrive,
                            driveSyncUrl = driveSyncUrl,
                            driveSyncSummary = driveSyncSummary,
                            driveCourses = driveCourses,
                            isRefreshingDriveCourses = isRefreshingDriveCourses,
                            downloadingCourseFileIds = downloadingCourseFileIds,
                            onRefreshDriveCourses = { viewModel.refreshDriveCoursesList() },
                            onDownloadDriveCourse = { item -> viewModel.downloadAndAddDriveCourse(item) },
                            onSelectCourse = { cId -> viewModel.setActiveCourse(cId) },
                            onDeleteCourse = { cId, keepProgress -> viewModel.deleteCourse(cId, keepProgress) },
                            onUpdateCourse = { cId, title, desc -> viewModel.updateCourse(cId, title, desc) },
                            onCreateCourse = { title, desc, fileContent, isJson -> viewModel.createCourse(title, desc, fileContent, isJson) },
                            onSyncFromDrive = { url, preserve -> viewModel.syncCoursesFromDrive(url, preserve) },
                            onBatchImportFiles = { files, preserve -> viewModel.importMultipleCourseFiles(files, preserve) },
                            onClearDriveSummary = { viewModel.clearDriveSyncSummary() },
                            onManageWords = { cId ->
                                viewModel.setActiveCourse(cId)
                                viewModel.setRoute("settings")
                            },
                            onBack = { viewModel.setRoute("home") }
                        )
                        "exam" -> ExamScreen(
                            examCourses = allExamCourses,
                            exams = allExams,
                            attempts = allExamAttempts,
                            isImporting = isImportingExams,
                            examSyncUrl = examSyncUrl,
                            onLoadQuestions = { examId -> viewModel.loadQuestionsForExam(examId) },
                            onImportExcelBytes = { bytes, fileName, replace ->
                                viewModel.importExamsFromBytes(bytes, fileName, replace)
                            },
                            onImportFromUrl = { url, replace ->
                                viewModel.importExamsFromUrl(url, replace)
                            },
                            onToggleCourseEnrollment = { courseId, enrolled ->
                                viewModel.toggleExamCourseEnrollment(courseId, enrolled)
                            },
                            onDeleteCourse = { courseId ->
                                viewModel.deleteExamCourse(courseId)
                            },
                            onUpdateExamStatus = { examId, newStatus ->
                                viewModel.updateExamStatus(examId, newStatus)
                            },
                            onDeleteExam = { examId -> viewModel.deleteExam(examId) },
                            onRecordAttempt = { exam, attempt -> viewModel.recordExamAttempt(exam, attempt) },
                            onLoadExamLeaderboard = { exam -> viewModel.loadExamLeaderboard(exam) },
                            onLoadCourseLeaderboard = { courseId -> viewModel.loadCourseLeaderboard(courseId) },
                            onActiveExamStateChange = { active -> isExamSessionActive = active }
                        )
                        "settings", "manage_words", "profile" -> SettingsScreen(
                            user = currentUser,
                            progress = userProgress,
                            backupDirectoryPath = viewModel.repository.backupManager.getBackupPathString(),
                            customBackupTreeUri = customBackupTreeUri,
                            words = allWords,
                            questions = allQuestions,
                            courses = allCourses,
                            articles = allArticles,
                            books = allBooks,
                            activeCourseId = activeCourseId,
                            selectedCourseIds = selectedCourseIds,
                            isDarkTheme = isDarkTheme,
                            isFlipAnimationEnabled = isFlipAnimationEnabled,
                            isFocusMode = isFocusMode,
                            isHapticEnabled = isHapticEnabled,
                            isSyncingDrive = isSyncingDrive,
                            isSyncingArticles = isSyncingArticles,
                            driveSyncUrl = driveSyncUrl,
                            driveSyncSummary = driveSyncSummary,
                            driveCourses = driveCourses,
                            isRefreshingDriveCourses = isRefreshingDriveCourses,
                            downloadingCourseFileIds = downloadingCourseFileIds,
                            onRefreshDriveCourses = { viewModel.refreshDriveCoursesList() },
                            onDownloadDriveCourse = { item -> viewModel.downloadAndAddDriveCourse(item) },
                            initialTab = if (currentRoute == "manage_words") 1 else 0,
                            initialLibrarySection = if (currentRoute == "manage_words") "vocabulary" else "courses",
                            onToggleDarkTheme = { enable -> viewModel.setDarkTheme(enable) },
                            onToggleFlipAnimation = { enable -> viewModel.setFlipAnimationEnabled(enable) },
                            onToggleFocusMode = { enable -> viewModel.setFocusMode(enable) },
                            onToggleHaptic = { enable -> viewModel.setHapticEnabled(enable) },
                            onSetCustomBackupTreeUri = { uri -> viewModel.setCustomBackupTreeUri(uri) },
                            onManualBackup = { viewModel.triggerManualBackup() },
                            onBackupToDriveDirect = { viewModel.backupDirectlyToLinkedFolder() },
                            onRestoreFromDriveDirect = { viewModel.restoreDirectlyFromLinkedFolder() },
                            onRefreshWidget = { viewModel.refreshWidget() },
                            onExportToUri = { uri -> viewModel.exportBackupToUri(uri) },
                            onRestoreFromUri = { uri -> viewModel.restoreFromUri(uri) },
                            onRestoreBackup = { content, isJson -> viewModel.restoreBackupContent(content, isJson) },
                            onUpdateProfile = { name, avatar, targetExam, goal, bio ->
                                viewModel.updateProfile(name, avatar, targetExam, goal, bio)
                            },
                            onLogout = { viewModel.logout() },
                            onToggleCourseSelection = { cId -> viewModel.toggleCourseSelection(cId) },
                            onSelectAllCourses = { viewModel.selectAllCourses() },
                            onDeselectAllCourses = { viewModel.deselectAllCourses() },
                            onSyncFromDrive = { url, preserve -> viewModel.syncCoursesFromDrive(url, preserve) },
                            onSyncCoursesDirect = { viewModel.syncCoursesFromDrive(driveSyncUrl, true) },
                            onBatchImportFiles = { files, preserve -> viewModel.importMultipleCourseFiles(files, preserve) },
                            onClearDriveSummary = { viewModel.clearDriveSyncSummary() },
                            onCreateCourse = { title, desc, fileContent, isJson -> viewModel.createCourse(title, desc, fileContent, isJson) },
                            onSelectCourse = { cId -> viewModel.setActiveCourse(cId) },
                            onDeleteCourse = { cId, keepProgress -> viewModel.deleteCourse(cId, keepProgress) },
                            onAddWord = { word -> viewModel.addCustomWord(word) },
                            onUpdateWord = { word -> viewModel.updateWord(word) },
                            onUpdateCourse = { cId, title, desc -> viewModel.updateCourse(cId, title, desc) },
                            onDeleteWord = { id -> viewModel.deleteWord(id) },
                            onDeleteWords = { ids -> viewModel.deleteWords(ids) },
                            onUpdateGroupForWords = { ids, newGroup -> viewModel.updateGroupForWords(ids, newGroup) },
                            onMoveWordsToCourse = { ids, newCourseId -> viewModel.moveWordsToCourse(ids, newCourseId) },
                            onUpdateStatusForWords = { ids, newStatus -> viewModel.updateStatusForWords(ids, newStatus) },
                            onReportWord = { id, isReported, reason -> viewModel.reportWord(id, isReported, reason) },
                            onDeleteQuestion = { id -> viewModel.deleteQuestionBankItem(id) },
                            onUpdateQuestion = { updated -> viewModel.updateQuestionBankItem(updated) },
                            onUpdateQuestionStatus = { qId, status -> viewModel.updateQuestionStatus(qId, status) },
                            onRenameQuestionBank = { oldName, newName -> viewModel.renameQuestionBank(oldName, newName) },
                            onDeleteQuestionBank = { bankName -> viewModel.deleteQuestionsByBankName(bankName) },
                            onClearAllQB = { viewModel.clearAllQuestionBank() },
                            onSyncQuestionBankDirect = { viewModel.importQuestionBankFromUrl(qbSyncUrl, false) },
                            onSyncArticles = { viewModel.syncArticles(articleSyncUrl) },
                            onOpenArticle = { art ->
                                viewModel.selectArticle(art)
                                viewModel.setRoute("article_reader")
                            },
                            onDeleteArticle = { aId -> viewModel.deleteArticle(aId) },
                            onOpenBook = { bk ->
                                viewModel.openBookInReader(
                                    bookId = bk.id,
                                    pageNumber = bk.lastReadPage.coerceAtLeast(1)
                                )
                            },
                            onReindexBook = { bId -> viewModel.reindexBook(bId) },
                            onDeleteBook = { bk -> viewModel.deleteBook(bk) },
                            onImportCourse = { content, isJson, cId, title -> viewModel.importCourseFile(content, isJson, cId, title) },
                            onImportQB = { content -> viewModel.importQuestionBankFile(content) },
                            qbSyncUrl = qbSyncUrl,
                            isSyncingQB = isSyncingQB,
                            isSyncingCloud = isSyncingCloud,
                            lastCloudSyncAt = lastCloudSyncAt,
                            onSyncCloudNow = { viewModel.syncCloudNow(showToast = true) },
                            onImportQBFromUrl = { url, clearExisting -> viewModel.importQuestionBankFromUrl(url, clearExisting) },
                            onImportQBBytes = { bytes, fileName, clearExisting -> viewModel.importQuestionBankBytes(bytes, fileName, clearExisting) },
                            onExportQBProgressToUri = { uri -> viewModel.exportQbProgressToUri(uri) },
                            onRestoreQBProgress = { bytes -> viewModel.restoreQbProgressBytes(bytes) },
                            googleDriveBackupState = googleDriveBackupState,
                            onConnectGoogleDrive = { viewModel.connectGoogleDriveBackup() },
                            onDisconnectGoogleDrive = { viewModel.disconnectGoogleDriveBackup() },
                            onToggleAutoDriveBackup = { enabled -> viewModel.setAutoDriveBackupEnabled(enabled) },
                            onToggleAutoDriveRestorePrompt = { enabled -> viewModel.setAutoDriveRestorePromptEnabled(enabled) },
                            onBackupToGoogleDriveNow = { viewModel.backupToGoogleDriveNow() },
                            onCheckRestoreFromGoogleDrive = { viewModel.checkGoogleDriveBackupForRestore() },
                            onResetData = { viewModel.resetToSample() }
                        )
                    }
                }
            }

            if (showHomeProfileDialog) {
                EditProfileModal(
                    currentName = user.displayName,
                    currentAvatar = user.avatarUri,
                    currentTargetExam = user.targetExam,
                    currentGoal = user.dailyWordGoal,
                    currentBio = user.bio,
                    onDismiss = { showHomeProfileDialog = false },
                    onSave = { name, avatar, exam, goal, bio ->
                        viewModel.updateProfile(name, avatar, exam, goal, bio)
                        showHomeProfileDialog = false
                    }
                )
            }

            val pendingManifest = googleDriveBackupState.pendingRestoreOffer
            if (pendingManifest != null) {
                DriveRestoreConfirmationSheet(
                    manifest = pendingManifest,
                    isRestoring = googleDriveBackupState.isRestoring,
                    onConfirmRestore = { selected ->
                        viewModel.confirmRestoreFromGoogleDrive(selected)
                    },
                    onDismiss = {
                        viewModel.dismissGoogleDriveRestoreOffer()
                    }
                )
            } else if (googleDriveBackupState.showPostSignInConnectPrompt) {
                DriveConnectOfferSheet(
                    accountEmail = googleDriveBackupState.accountEmail.ifBlank { user.email.orEmpty() },
                    onConnect = { viewModel.connectGoogleDriveBackup() },
                    onDismiss = { viewModel.dismissGoogleDriveConnectOffer() }
                )
            }
        }

        val currentBookTarget = activeBookTarget
        if (currentBookTarget != null) {
            val targetBook = allBooks.find { it.id == currentBookTarget.bookId }
            val readerPages by remember(currentBookTarget.bookId) {
                viewModel.bookRepository.getPagesForBook(currentBookTarget.bookId)
            }.collectAsState(initial = emptyList())
            val readerToc by remember(currentBookTarget.bookId) {
                viewModel.bookRepository.getTocForBook(currentBookTarget.bookId)
            }.collectAsState(initial = emptyList())
            val readerBookmarks by remember(currentBookTarget.bookId) {
                viewModel.bookRepository.getBookmarksForBook(currentBookTarget.bookId)
            }.collectAsState(initial = emptyList())
            val readerHighlights by remember(currentBookTarget.bookId) {
                viewModel.bookRepository.getHighlightsForBook(currentBookTarget.bookId)
            }.collectAsState(initial = emptyList())
            val readerNotes by remember(currentBookTarget.bookId) {
                viewModel.bookRepository.getNotesForBook(currentBookTarget.bookId)
            }.collectAsState(initial = emptyList())

            if (targetBook != null) {
                HybridBookReaderScreen(
                    book = targetBook,
                    pages = readerPages,
                    tocEntries = readerToc,
                    bookmarks = readerBookmarks,
                    highlights = readerHighlights,
                    notes = readerNotes,
                    initialTarget = currentBookTarget,
                    ebookPreferences = ebookReaderPreferences,
                    onUpdateEbookPreferences = { prefs -> viewModel.updateEbookPreferences(prefs) },
                    onUpdateReadingProgress = { bId, page ->
                        viewModel.updateBookReadingProgress(bId, page)
                    },
                    onToggleBookmark = { bId, page, title, snippet ->
                        viewModel.toggleBookBookmark(bId, page, title, snippet)
                    },
                    onDeleteBookmark = { id -> viewModel.deleteBookBookmark(id) },
                    onAddHighlight = { bId, page, txt, hex ->
                        viewModel.addBookHighlight(bId, page, txt, hex)
                    },
                    onDeleteHighlight = { id -> viewModel.deleteBookHighlight(id) },
                    onSaveNote = { bId, page, noteTxt, selTxt, exId ->
                        viewModel.saveBookNote(bId, page, noteTxt, selTxt, existingId = exId)
                    },
                    onDeleteNote = { id -> viewModel.deleteBookNote(id) },
                    onSearchInBook = { bId, q -> viewModel.searchInsideBook(bId, q) },
                    onReindexBook = { bId -> viewModel.reindexBook(bId) },
                    onBack = { viewModel.clearActiveBookTarget() }
                )
            }
        }
        }
    }
}

data class NavigationItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

// Maintained for test compatibility
@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(text = "Hello $name!", modifier = modifier)
}
