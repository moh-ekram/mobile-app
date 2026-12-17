package com.example

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.ui.components.DriveConnectOfferSheet
import com.example.ui.components.DriveRestoreConfirmationSheet
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.MemorizerViewModel
import com.example.widget.DailyVocabWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var isScreenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                val ctx = context?.applicationContext ?: return
                val pendingResult = goAsync()
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val prefs = ctx.getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                        val onHomeReturn = prefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_ON_HOME_RETURN, true)
                        if (onHomeReturn) {
                            DailyVocabWidgetProvider.updateAllWidgets(ctx)
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("MainActivity", "Error updating widgets on screen wake", e)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                DailyVocabWidgetProvider.startFrequentTicker(applicationContext)
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Error starting frequent ticker", e)
            }
            try {
                com.example.notification.NotificationHelper.createNotificationChannel(applicationContext)
                if (com.example.notification.NotificationHelper.isNotificationEnabled(applicationContext)) {
                    com.example.notification.NotificationHelper.rescheduleNext(applicationContext)
                }
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Error in notification setup", e)
            }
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
        if (incomingIntent == null || vm == null) return
        try {
            if (incomingIntent.action == Intent.ACTION_SEND) {
                val sharedText = incomingIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val sharedSubject = (
                    incomingIntent.getStringExtra(Intent.EXTRA_SUBJECT)
                        ?: incomingIntent.getStringExtra(Intent.EXTRA_TITLE)
                    ).orEmpty()
                // Consume the share intent so configuration changes do not re-trigger import
                incomingIntent.action = Intent.ACTION_MAIN
                incomingIntent.removeExtra(Intent.EXTRA_TEXT)
                incomingIntent.removeExtra(Intent.EXTRA_SUBJECT)
                incomingIntent.removeExtra(Intent.EXTRA_TITLE)
                if (sharedText.isNotBlank() || sharedSubject.isNotBlank()) {
                    vm.handleSharedArticlePayload(sharedText = sharedText, sharedSubject = sharedSubject)
                }
                return
            }

            val targetRoute = incomingIntent.getStringExtra("target_route")
            if (!targetRoute.isNullOrBlank()) {
                vm.setRoute(targetRoute)
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error handling incoming navigation intent", e)
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            memorizerViewModel?.onAppForegrounded()
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error refreshing catalog on resume", e)
        }
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                DailyVocabWidgetProvider.startFrequentTicker(applicationContext)
                com.example.widget.ConfusionSetWidgetProvider.startFrequentTicker(applicationContext)
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Error starting ticker in onResume", e)
            }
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
        val appCtx = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val prefs = appCtx.getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                val onHomeReturn = prefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_ON_HOME_RETURN, true)
                if (onHomeReturn) {
                    DailyVocabWidgetProvider.updateAllWidgets(appCtx)
                }
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Error in triggerHomeReturnUpdate", e)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        try {
            if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val appCtx = applicationContext
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        com.example.notification.NotificationHelper.rescheduleNext(appCtx)
                    } catch (_: Exception) {}
                }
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
    val showLoginScreen by viewModel.showLoginScreen.collectAsState()
    val isUserSignedIn by viewModel.isUserSignedIn.collectAsState()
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
    val customBackupTreeUri by viewModel.customBackupTreeUri.collectAsState()
    val userProgress by viewModel.userProgress.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val isImportingSharedArticle by viewModel.isImportingSharedArticle.collectAsState()
    val pendingSharedArticleDraft by viewModel.pendingSharedArticleDraft.collectAsState()
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()
    val isFocusMode by viewModel.isFocusMode.collectAsState()
    val isFlipAnimationEnabled by viewModel.isFlipAnimationEnabled.collectAsState()
    val isHapticEnabled by viewModel.isHapticEnabled.collectAsState()
    val isExamExplanationExpandedByDefault by viewModel.isExamExplanationExpandedByDefault.collectAsState()
    val downloadingCourseFileIds by viewModel.downloadingCourseFileIds.collectAsState()
    val selectedCourseIds by viewModel.selectedCourseIds.collectAsState()
    val showOnlyFlagged by viewModel.showOnlyFlagged.collectAsState()
    val allBooks by viewModel.allBooks.collectAsState()
    val allBookBookmarks by viewModel.allBookBookmarks.collectAsState()
    val allBookHighlights by viewModel.allBookHighlights.collectAsState()
    val allBookNotes by viewModel.allBookNotes.collectAsState()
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
    val googleDriveBackupState by viewModel.googleDriveBackupState.collectAsState()
    val pendingDriveAuthIntent by viewModel.pendingDriveAuthIntent.collectAsState()
    val allExamCourses by viewModel.allExamCourses.collectAsState()
    val allExams by viewModel.allExams.collectAsState()
    val allExamAttempts by viewModel.allExamAttempts.collectAsState()
    val examQuestionFlags by viewModel.examQuestionFlags.collectAsState()
    val catalogCourses by viewModel.catalogCourses.collectAsState()
    val catalogQBFiles by viewModel.catalogQBFiles.collectAsState()
    val catalogBooks by viewModel.catalogBooks.collectAsState()
    val catalogArticles by viewModel.catalogArticles.collectAsState()
    val catalogExamCourses by viewModel.catalogExamCourses.collectAsState()
    val isRefreshingCatalog by viewModel.isRefreshingCatalog.collectAsState()
    val catalogLoadError by viewModel.catalogLoadError.collectAsState()
    val downloadingArticleIds by viewModel.downloadingArticleIds.collectAsState()
    val enrollingExamCourseIds by viewModel.enrollingExamCourseIds.collectAsState()
    val homeStats by viewModel.homeStatsSnapshot.collectAsState()
    val packageAds by viewModel.packageAds.collectAsState()
    val packageEntitlements by viewModel.packageEntitlements.collectAsState()
    val packageBundleBreakdowns by viewModel.packageBundleBreakdowns.collectAsState()
    val activatingPackageIds by viewModel.activatingPackageIds.collectAsState()
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findHostActivity() }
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
    val canNavigateBack = !showLoginScreen && currentUser != null && (activeBookTarget != null || currentRoute != "home" || activeArticle != null || viewModel.hasBackStack())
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
        if (com.example.data.model.AuthLoginPolicy.shouldShowLoginScreen(user, showLoginScreen) || user == null) {
            val canDismissLogin = com.example.data.model.AuthLoginPolicy.canDismissLoginScreen(user)
            LoginScreen(
                errorMessage = loginError,
                infoMessage = loginInfo,
                isLoading = isAuthLoading,
                phoneVerificationId = phoneVerificationId,
                pendingPhoneNumber = pendingPhoneNumber,
                canDismiss = canDismissLogin,
                onClearMessages = { viewModel.clearLoginError() },
                onEmailLogin = { email, pass, isSignUp -> viewModel.loginWithEmail(email, pass, isSignUp) },
                onForgotPassword = { email -> viewModel.sendPasswordReset(email) },
                onRequestPhoneOtp = { act, phone -> viewModel.requestPhoneOtp(act, phone) },
                onVerifyPhoneOtp = { code -> viewModel.verifyPhoneOtp(code) },
                onResendPhoneOtp = { act -> viewModel.resendPhoneOtp(act) },
                onResetPhoneStep = { viewModel.resetPhoneVerificationStep() },
                onGoogleLogin = { act -> viewModel.loginWithGoogle(act) },
                onSkip = {
                    if (canDismissLogin) {
                        viewModel.dismissLoginPage()
                    } else {
                        viewModel.skipLoginAsGuest()
                    }
                },
                onBack = if (canDismissLogin) {
                    { viewModel.dismissLoginPage() }
                } else null
            )
        } else {
        var selectedGameSection by remember { mutableStateOf<String?>(null) }
        var isExamSessionActive by remember { mutableStateOf(false) }
        var isPracticeQuizActive by remember { mutableStateOf(false) }
        var showFlashcardFilterDialog by remember { mutableStateOf(false) }
        var showHomeProfileDialog by remember { mutableStateOf(false) }

        LaunchedEffect(currentRoute) {
            if (currentRoute != "games") selectedGameSection = null
            if (currentRoute != "exam") isExamSessionActive = false
            if (currentRoute !in listOf("games", "course_quiz", "question_bank")) {
                isPracticeQuizActive = false
            }
        }

        val isArticleReading = activeArticle != null
        val hideTopBar = (currentRoute == "flashcard" && isFocusMode) ||
                         currentRoute == "article_reader" ||
                         currentRoute == "question_bank" ||
                         currentRoute == "course_quiz" ||
                         currentRoute == "courses" ||
                         currentRoute == "books" ||
                         currentRoute == "exam" ||
                         (currentRoute == "games" && selectedGameSection != null)
        val hideBottomBar = (currentRoute == "flashcard" && isFocusMode) ||
                            isArticleReading ||
                            (currentRoute == "exam" && isExamSessionActive) ||
                            isPracticeQuizActive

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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(end = 12.dp)
                                ) {
                                    if (user.isGuest) {
                                        Surface(
                                            onClick = { viewModel.openLoginPage() },
                                            shape = CircleShape,
                                            color = palette.surface,
                                            border = BorderStroke(1.dp, palette.border),
                                            modifier = Modifier
                                                .heightIn(min = 34.dp)
                                                .testTag("home_google_signin_button")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                GoogleLogoBadge(size = 15.dp)
                                                Text(
                                                    text = "Sign In",
                                                    fontFamily = PoppinsFontFamily,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.textPrimary
                                                )
                                            }
                                        }
                                    }

                                    // Home screen user avatar in top right corner (Clickable -> Opens Profile & Account popup)
                                    Box(
                                        modifier = Modifier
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
                    val navItems = listOf(
                        NavigationItem("home", "Home", Icons.Outlined.Home),
                        NavigationItem("flashcard", "Flashcard", Icons.Outlined.Style),
                        NavigationItem("books", "Books", Icons.AutoMirrored.Outlined.MenuBook),
                        NavigationItem("exam", "Exam", Icons.Outlined.Assignment),
                        NavigationItem("settings", "Settings", Icons.Outlined.Settings)
                    )
                    IosCapsuleNavigationBar(
                        items = navItems,
                        currentRoute = currentRoute,
                        palette = palette,
                        onSelectRoute = { route -> viewModel.setRoute(route) }
                    )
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
                            homeStats = homeStats,
                            packageAds = packageAds,
                            packageEntitlements = packageEntitlements,
                            packageBreakdowns = packageBundleBreakdowns,
                            activatingPackageIds = activatingPackageIds,
                            onActivateFreePackage = { pkg ->
                                viewModel.activateFreePackage(
                                    pkg = pkg,
                                    activity = hostActivity,
                                    onNavigateAfterUnlock = { route -> viewModel.setRoute(route) }
                                )
                            },
                            onOpenPaidPackageCheckout = {
                                viewModel.markExternalCheckoutOpened()
                            },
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
                            activeCourseId = activeCourseId ?: "all",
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
                            onDeleteQuestionsByBank = { bName, keepProgress ->
                                viewModel.deleteQuestionsByBankName(bName, keepProgress)
                            },
                            catalogQBFiles = catalogQBFiles,
                            catalogArticles = catalogArticles,
                            packageAds = packageAds,
                            packageEntitlements = packageEntitlements,
                            isRefreshingCatalog = isRefreshingCatalog,
                            catalogLoadError = catalogLoadError,
                            isUserSignedIn = isUserSignedIn,
                            downloadingCourseFileIds = downloadingCourseFileIds,
                            downloadingArticleIds = downloadingArticleIds,
                            onRefreshCatalog = { viewModel.refreshAdminCatalogs(true) },
                            onOpenLogin = { viewModel.openLoginPage() },
                            onDownloadCatalogQB = { item -> viewModel.downloadCatalogQB(item) },
                            onDownloadCatalogArticle = { item -> viewModel.downloadCatalogArticle(item) },
                            onBackupQBProgress = { viewModel.backupQbProgress() },
                            onRestoreQBProgress = { bytes -> viewModel.restoreQbProgressBytes(bytes) },
                            articles = allArticles,
                            activeArticle = activeArticle,
                            words = allWords,
                            bookGroups = allArticleBookGroups,
                            onSelectArticle = { art -> viewModel.setActiveArticle(art) },
                            onDeleteArticle = { id -> viewModel.deleteArticle(id) },
                            onRateWord = { id, st -> viewModel.rateWord(id, st) },
                            onSaveBookGroup = { title, subtitle, ids, existingId ->
                                viewModel.saveArticleBookGroup(title, subtitle, ids, existingId)
                            },
                            onDeleteBookGroup = { id -> viewModel.deleteArticleBookGroup(id) },
                            onImportArticleFromLink = { url, title, author ->
                                viewModel.importArticleFromLink(url, title, author)
                            },
                            onSavePastedArticle = { rawText, title, author ->
                                viewModel.importArticlesFromPastedText(rawText, title, author)
                            },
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
                            onSectionChange = { selectedGameSection = it },
                            onQuizSessionActiveChange = { isPracticeQuizActive = it }
                        )
                        "books" -> BookLibraryScreen(
                            books = allBooks,
                            bookmarks = allBookBookmarks,
                            highlights = allBookHighlights,
                            notes = allBookNotes,
                            catalogBooks = catalogBooks,
                            isRefreshingCatalog = isRefreshingCatalog,
                            catalogLoadError = catalogLoadError,
                            isUserSignedIn = isUserSignedIn,
                            downloadingBookFileIds = downloadingBookFileIds,
                            isImportingBooks = isImportingBooks,
                            bookImportStatusText = bookImportStatusText,
                            observeBookToc = { bId -> viewModel.bookRepository.getTocForBook(bId) },
                            onRefreshCatalog = { viewModel.refreshAdminCatalogs(true) },
                            onOpenLogin = { viewModel.openLoginPage() },
                            onDownloadCatalogBook = { item -> viewModel.downloadAndAddCatalogBook(item) },
                            onDownloadAllCatalogBooks = { viewModel.downloadAllCatalogBooks() },
                            onOpenReader = { bId, page ->
                                viewModel.openBookInReader(
                                    bookId = bId,
                                    pageNumber = page
                                )
                            },
                            onReindexBook = { bId -> viewModel.reindexBook(bId) },
                            onDeleteBook = { book -> viewModel.deleteBook(book) },
                            onBack = { viewModel.navigateBack() }
                        )
                        "article_reader" -> {
                            ArticleReaderScreen(
                                articles = allArticles,
                                activeArticle = activeArticle,
                                words = allWords,
                                courses = allCourses,
                                bookGroups = allArticleBookGroups,
                                catalogArticles = catalogArticles,
                                downloadingArticleIds = downloadingArticleIds,
                                isRefreshingCatalog = isRefreshingCatalog,
                                catalogLoadError = catalogLoadError,
                                isUserSignedIn = isUserSignedIn,
                                onRefreshCatalog = { viewModel.refreshAdminCatalogs(true) },
                                onOpenLogin = { viewModel.openLoginPage() },
                                onDownloadCatalogArticle = { item -> viewModel.downloadCatalogArticle(item) },
                                onSelectArticle = { art -> viewModel.setActiveArticle(art) },
                                onDeleteArticle = { id -> viewModel.deleteArticle(id) },
                                onRateWord = { id, st -> viewModel.rateWord(id, st) },
                                onSaveBookGroup = { title, subtitle, ids, existingId ->
                                    viewModel.saveArticleBookGroup(title, subtitle, ids, existingId)
                                },
                                onDeleteBookGroup = { id -> viewModel.deleteArticleBookGroup(id) },
                                onImportArticleFromLink = { url, title, author ->
                                    viewModel.importArticleFromLink(url, title, author)
                                },
                                onSavePastedArticle = { rawText, title, author ->
                                    viewModel.importArticlesFromPastedText(rawText, title, author)
                                },
                                isImportingSharedArticle = isImportingSharedArticle,
                                pendingSharedArticleDraft = pendingSharedArticleDraft,
                                onConsumePendingSharedArticleDraft = { viewModel.consumePendingSharedArticleDraft() },
                                onBack = { viewModel.navigateBack() }
                            )
                        }
                        "courses" -> CoursesScreen(
                            courses = allCourses,
                            activeCourseId = activeCourseId,
                            words = allWords,
                            catalogCourses = catalogCourses,
                            packageAds = packageAds,
                            packageEntitlements = packageEntitlements,
                            isRefreshingCatalog = isRefreshingCatalog,
                            catalogLoadError = catalogLoadError,
                            isUserSignedIn = isUserSignedIn,
                            downloadingCourseFileIds = downloadingCourseFileIds,
                            onRefreshCatalog = { viewModel.refreshAdminCatalogs(true) },
                            onOpenLogin = { viewModel.openLoginPage() },
                            onDownloadCatalogCourse = { item -> viewModel.downloadCatalogCourse(item) },
                            onSelectCourse = { cId -> viewModel.setActiveCourse(cId) },
                            onDeleteCourse = { cId, keepProgress -> viewModel.deleteCourse(cId, keepProgress) },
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
                            catalogExamCourses = catalogExamCourses,
                            packageAds = packageAds,
                            packageEntitlements = packageEntitlements,
                            enrollingExamCourseIds = enrollingExamCourseIds,
                            isRefreshingCatalog = isRefreshingCatalog,
                            catalogLoadError = catalogLoadError,
                            isUserSignedIn = isUserSignedIn,
                            onRefreshCatalog = { viewModel.refreshAdminCatalogs(true) },
                            onOpenLogin = { viewModel.openLoginPage() },
                            onEnrollCatalogCourse = { item -> viewModel.enrollCatalogExamCourse(item) },
                            onLoadQuestions = { examId -> viewModel.loadQuestionsForExam(examId) },
                            onToggleCourseEnrollment = { courseId, enrolled, keepProgress ->
                                viewModel.toggleExamCourseEnrollment(courseId, enrolled, keepProgress)
                            },
                            onRecordAttempt = { exam, attempt -> viewModel.recordExamAttempt(exam, attempt) },
                            onLoadExamLeaderboard = { exam -> viewModel.loadExamLeaderboard(exam) },
                            onLoadCourseLeaderboard = { courseId -> viewModel.loadCourseLeaderboard(courseId) },
                            isExamExplanationExpandedByDefault = isExamExplanationExpandedByDefault,
                            questionFlags = examQuestionFlags,
                            onUpdateQuestionFlagTags = { exam, question, tags ->
                                viewModel.setExamQuestionFlagTags(exam, question, tags)
                            },
                            onLoadAggregatedReviewRows = { exams ->
                                viewModel.loadAggregatedExamReviewRows(exams)
                            },
                            onLoadExamQuestionStats = { examId ->
                                viewModel.loadExamQuestionStats(examId)
                            },
                            onFindBookPassages = { exam, question ->
                                viewModel.findBookPassagesForExamQuestion(exam, question)
                            },
                            onOpenBookPassage = { match ->
                                viewModel.openBookInReader(
                                    bookId = match.bookId,
                                    pageNumber = match.pageNumber,
                                    highlightQuery = match.bestLine.ifBlank { match.passageSnippet },
                                    highlightParagraph = match.passageSnippet
                                )
                            },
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
                            isDarkTheme = isDarkTheme,
                            isFlipAnimationEnabled = isFlipAnimationEnabled,
                            isFocusMode = isFocusMode,
                            isHapticEnabled = isHapticEnabled,
                            isExamExplanationExpandedByDefault = isExamExplanationExpandedByDefault,
                            initialTab = 0,
                            onToggleDarkTheme = { enable -> viewModel.setDarkTheme(enable) },
                            onToggleFlipAnimation = { enable -> viewModel.setFlipAnimationEnabled(enable) },
                            onToggleFocusMode = { enable -> viewModel.setFocusMode(enable) },
                            onToggleHaptic = { enable -> viewModel.setHapticEnabled(enable) },
                            onToggleExamExplanationExpandedByDefault = { enable ->
                                viewModel.setExamExplanationExpandedByDefault(enable)
                            },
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
                            onOpenLogin = { viewModel.openLoginPage() },
                            onLogout = { viewModel.logout() },
                            onSelectCourse = { cId -> viewModel.setActiveCourse(cId) },
                            onDeleteCourse = { cId, keepProgress -> viewModel.deleteCourse(cId, keepProgress) },
                            onUpdateStatusForWords = { ids, newStatus -> viewModel.updateStatusForWords(ids, newStatus) },
                            onReportWord = { id, isReported, reason -> viewModel.reportWord(id, isReported, reason) },
                            onDeleteQuestion = { id -> viewModel.deleteQuestionBankItem(id) },
                            onUpdateQuestionStatus = { qId, status -> viewModel.updateQuestionStatus(qId, status) },
                            onDeleteQuestionBank = { bankName, keepProgress -> viewModel.deleteQuestionsByBankName(bankName, keepProgress) },
                            onClearAllQB = { keepProgress -> viewModel.clearAllQuestionBank(keepProgress) },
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
                            isSyncingCloud = isSyncingCloud,
                            lastCloudSyncAt = lastCloudSyncAt,
                            onSyncCloudNow = { viewModel.syncCloudNow(showToast = true) },
                            onExportQBProgressToUri = { uri -> viewModel.exportQbProgressToUri(uri) },
                            onRestoreQBProgress = { bytes -> viewModel.restoreQbProgressBytes(bytes) },
                            googleDriveBackupState = googleDriveBackupState,
                            onConnectGoogleDrive = { viewModel.connectGoogleDriveBackup() },
                            onDisconnectGoogleDrive = { viewModel.disconnectGoogleDriveBackup() },
                            onToggleAutoDriveBackup = { enabled -> viewModel.setAutoDriveBackupEnabled(enabled) },
                            onToggleAutoDriveRestorePrompt = { enabled -> viewModel.setAutoDriveRestorePromptEnabled(enabled) },
                            onBackupToGoogleDriveNow = { viewModel.backupToGoogleDriveNow() },
                            onCheckRestoreFromGoogleDrive = { viewModel.checkGoogleDriveBackupForRestore() },
                            packageAds = packageAds,
                            packageEntitlements = packageEntitlements,
                            onOpenPackageRoute = { route -> viewModel.setRoute(route) },
                            onRefreshEntitlements = {
                                viewModel.refreshPackageEntitlementsFromCloud(showToastOnUnlock = true)
                                viewModel.syncCloudNow(showToast = true)
                            }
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
                    isGuest = user.isGuest,
                    accountLabel = user.email?.takeIf { it.isNotBlank() } ?: user.phoneNumber.takeIf { it.isNotBlank() },
                    onOpenLogin = { viewModel.openLoginPage() },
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

@Composable
private fun IosCapsuleNavigationBar(
    items: List<NavigationItem>,
    currentRoute: String,
    palette: AppPalette,
    onSelectRoute: (String) -> Unit
) {
    val activeColor = if (palette.isDark) Color(0xFFF1F5F9) else Color(0xFF111827)
    val inactiveColor = if (palette.isDark) Color(0xFF64748B) else Color(0xFF9CA3AF)
    val barBg = if (palette.isDark) Color(0xFF151C2C) else Color.White
    val barShape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = barShape,
            color = barBg,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = if (palette.isDark) 6.dp else 10.dp,
                    shape = barShape,
                    ambientColor = Color(0x14101828),
                    spotColor = Color(0x1A101828)
                )
                .testTag("main_navigation_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEach { item ->
                    val selected = when (item.route) {
                        "settings" -> currentRoute == "settings" || currentRoute == "manage_words" || currentRoute == "profile"
                        else -> currentRoute == item.route
                    }
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) activeColor else inactiveColor,
                        animationSpec = tween(durationMillis = 160),
                        label = "nav_content_color"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Tab) { onSelectRoute(item.route) }
                            .testTag("nav_item_${item.route}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = contentColor,
                                modifier = Modifier.size(21.dp)
                            )
                            Text(
                                text = item.label,
                                fontFamily = InterFontFamily,
                                fontSize = 10.5.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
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

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

// Maintained for test compatibility
@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(text = "Hello $name!", modifier = modifier)
}
