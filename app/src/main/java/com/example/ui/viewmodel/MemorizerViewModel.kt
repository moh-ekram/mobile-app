package com.example.ui.viewmodel

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.backup.DriveBackupDomain
import com.example.data.backup.GoogleDriveBackupCoordinator
import com.example.data.backup.GoogleDriveBackupUiState
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityPrefsStore
import com.example.data.firebase.AdminVisibilityState
import com.example.data.firebase.CatalogAutoSyncCoordinator
import com.example.data.firebase.FirebaseAuthManager
import com.example.data.firebase.FirestoreErrorHandler
import com.example.data.firebase.FirestoreSyncRepository
import com.example.data.firebase.GlobalAppConfig
import com.example.data.firebase.GoogleSignInResult
import com.example.data.firebase.PhoneVerificationEvent
import com.example.data.firebase.RemoteCatalogItem
import com.example.data.firebase.RemoteExamControlItem
import com.example.data.firebase.RemoteExamCourseItem
import com.example.data.local.AppDatabase
import com.example.data.model.*
import com.example.data.repository.*
import com.example.data.sync.DiscoveredDriveFile
import com.example.data.sync.GoogleDriveSyncService
import com.example.ui.screens.QuizQuestionItem
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MemorizerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("memorizer_prefs", android.content.Context.MODE_PRIVATE)
    private val profilePrefs = application.getSharedPreferences("memorizer_user_profile", android.content.Context.MODE_PRIVATE)
    private val adminUsersPrefs = application.getSharedPreferences("memorizer_admin_users", android.content.Context.MODE_PRIVATE)
    private val appDatabase = AppDatabase.getDatabase(application)
    val repository = MemorizerRepository(application, appDatabase)
    val bookRepository = BookRepository(application)
    val firebaseAuthManager = FirebaseAuthManager(application)
    val firestoreSyncRepository = FirestoreSyncRepository(application, firebaseAuthManager.auth)
    private val googleDriveBackupCoordinator = GoogleDriveBackupCoordinator(
        context = application,
        database = appDatabase,
        backupManager = repository.backupManager
    )
    val googleDriveBackupState: StateFlow<GoogleDriveBackupUiState> = googleDriveBackupCoordinator.uiState
    val pendingDriveAuthIntent: StateFlow<PendingIntent?> = googleDriveBackupCoordinator.pendingAuthIntent

    private val catalogAutoSyncCoordinator = CatalogAutoSyncCoordinator(
        context = application,
        repository = repository,
        bookRepository = bookRepository,
        firestoreSyncRepository = firestoreSyncRepository
    )

    companion object {
        const val ADMIN_EMAIL = "mohammad.001ekram@gmail.com"
        val ADMIN_EMAILS = setOf(
            "mohammad.001ekram@gmail.com",
            "ekram.bhuiyan110@gmail.com"
        )
        private const val FOREGROUND_PROBE_INTERVAL_MS = 30_000L

        fun isAdminEmail(email: String?): Boolean {
            val normalized = email?.trim()?.lowercase() ?: return false
            return normalized in ADMIN_EMAILS
        }
    }

    // Web-Admin-Only Catalog & Strict Visibility State
    private val _adminVisibilityState = MutableStateFlow(
        AdminVisibilityState(isAuthenticated = firebaseAuthManager.currentUser != null)
    )
    val adminVisibilityState: StateFlow<AdminVisibilityState> = _adminVisibilityState.asStateFlow()

    private val _catalogLinksVersion = MutableStateFlow(0)
    private val _isRefreshingCatalog = MutableStateFlow(false)
    val isRefreshingCatalog: StateFlow<Boolean> = _isRefreshingCatalog.asStateFlow()

    private val _catalogLoadError = MutableStateFlow<String?>(null)
    val catalogLoadError: StateFlow<String?> = _catalogLoadError.asStateFlow()

    val catalogCourses: StateFlow<List<RemoteCatalogItem>> = _adminVisibilityState
        .map { it.activeCourses.sortedBy { item -> item.title.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val catalogQBFiles: StateFlow<List<RemoteCatalogItem>> = _adminVisibilityState
        .map { it.activeQbFiles.sortedBy { item -> item.title.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val catalogBooks: StateFlow<List<RemoteCatalogItem>> = _adminVisibilityState
        .map { it.activeBooks.sortedBy { item -> item.title.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val catalogArticles: StateFlow<List<RemoteCatalogItem>> = _adminVisibilityState
        .map { it.activeArticles.sortedBy { item -> item.title.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val catalogExamCourses: StateFlow<List<RemoteExamCourseItem>> = _adminVisibilityState
        .map { it.activeExamCourses.sortedBy { item -> item.title.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var catalogObserverJob: Job? = null
    private var autoSyncJob: Job? = null
    private var pendingForceDriveProbe = false
    private var pendingIncludeHeavyBooks = false
    private var lastForegroundProbeAt: Long = 0L

    // Admin User Directory State (retained only for internal session tracking)
    private val _managedUsers = MutableStateFlow<List<ManagedUserRecord>>(emptyList())
    val managedUsers: StateFlow<List<ManagedUserRecord>> = _managedUsers.asStateFlow()

    // Auth & Cloud Sync States
    private val _isAuthLoading = MutableStateFlow(false)
    val isAuthLoading: StateFlow<Boolean> = _isAuthLoading.asStateFlow()

    private val _phoneVerificationId = MutableStateFlow<String?>(null)
    val phoneVerificationId: StateFlow<String?> = _phoneVerificationId.asStateFlow()

    private val _pendingPhoneNumber = MutableStateFlow("")
    val pendingPhoneNumber: StateFlow<String> = _pendingPhoneNumber.asStateFlow()

    private var phoneResendToken: PhoneAuthProvider.ForceResendingToken? = null

    private val _isSyncingCloud = MutableStateFlow(false)
    val isSyncingCloud: StateFlow<Boolean> = _isSyncingCloud.asStateFlow()

    private val _lastCloudSyncAt = MutableStateFlow(prefs.getLong("last_cloud_sync_at", 0L))
    val lastCloudSyncAt: StateFlow<Long> = _lastCloudSyncAt.asStateFlow()

    private val _isAdminEmailVerified = MutableStateFlow(
        firebaseAuthManager.currentUser?.isEmailVerified == true
    )
    val isAdminEmailVerified: StateFlow<Boolean> = _isAdminEmailVerified.asStateFlow()

    // Auth State
    private val _currentUser = MutableStateFlow<UserSession?>(resolveInitialUserSession())
    val currentUser: StateFlow<UserSession?> = _currentUser.asStateFlow()

    val isUserSignedIn: StateFlow<Boolean> = _currentUser
        .map { it != null && !it.isGuest && firebaseAuthManager.currentUser != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), firebaseAuthManager.currentUser != null)

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _loginInfo = MutableStateFlow<String?>(null)
    val loginInfo: StateFlow<String?> = _loginInfo.asStateFlow()

    fun clearLoginError() {
        _loginError.value = null
        _loginInfo.value = null
    }

    private fun resolveInitialUserSession(): UserSession {
        val fbUser = firebaseAuthManager.currentUser
        if (fbUser != null) {
            return buildSessionFromFirebaseUser(fbUser)
        }
        return loadSavedUserSession()
    }

    private fun loadManagedUsersFromPrefs(): List<ManagedUserRecord> {
        val raw = adminUsersPrefs.getString("users_json", null)
        val parsed = mutableListOf<ManagedUserRecord>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    parsed.add(
                        ManagedUserRecord(
                            id = obj.optString("id"),
                            displayName = obj.optString("displayName", "User"),
                            email = obj.optString("email", "").takeIf { it.isNotBlank() },
                            phoneNumber = obj.optString("phoneNumber", ""),
                            authMethod = obj.optString("authMethod", "email"),
                            isAdmin = obj.optBoolean("isAdmin", false),
                            isSuspended = obj.optBoolean("isSuspended", false),
                            dailyWordGoal = obj.optInt("dailyWordGoal", 20),
                            targetExam = obj.optString("targetExam", "GRE / IELTS"),
                            lastActiveAt = obj.optLong("lastActiveAt", System.currentTimeMillis())
                        )
                    )
                }
            } catch (_: Exception) {}
        }
        if (parsed.none { it.email.equals(ADMIN_EMAIL, ignoreCase = true) }) {
            parsed.add(
                0,
                ManagedUserRecord(
                    id = "admin_primary",
                    displayName = "Admin",
                    email = ADMIN_EMAIL,
                    authMethod = "email",
                    isAdmin = true,
                    isSuspended = false,
                    dailyWordGoal = 30,
                    targetExam = "GRE / IELTS"
                )
            )
        }
        _currentUser.value?.let { active ->
            val keyMatch = parsed.indexOfFirst { u ->
                (!active.email.isNullOrBlank() && u.email.equals(active.email, ignoreCase = true)) ||
                    (active.phoneNumber.isNotBlank() && u.phoneNumber == active.phoneNumber) ||
                    (active.isGuest && u.authMethod == "guest")
            }
            if (keyMatch < 0) {
                parsed.add(
                    ManagedUserRecord(
                        id = "user_${active.authMethod}_${System.currentTimeMillis()}",
                        displayName = active.displayName,
                        email = active.email,
                        phoneNumber = active.phoneNumber,
                        authMethod = active.authMethod,
                        isAdmin = active.isAdmin,
                        isSuspended = false,
                        dailyWordGoal = active.dailyWordGoal,
                        targetExam = active.targetExam
                    )
                )
            }
        }
        saveManagedUsersToPrefs(parsed)
        return parsed
    }

    private fun saveManagedUsersToPrefs(users: List<ManagedUserRecord>) {
        val arr = org.json.JSONArray()
        users.forEach { u ->
            val obj = org.json.JSONObject()
            obj.put("id", u.id)
            obj.put("displayName", u.displayName)
            obj.put("email", u.email ?: "")
            obj.put("phoneNumber", u.phoneNumber)
            obj.put("authMethod", u.authMethod)
            obj.put("isAdmin", u.isAdmin)
            obj.put("isSuspended", u.isSuspended)
            obj.put("dailyWordGoal", u.dailyWordGoal)
            obj.put("targetExam", u.targetExam)
            obj.put("lastActiveAt", u.lastActiveAt)
            arr.put(obj)
        }
        adminUsersPrefs.edit().putString("users_json", arr.toString()).apply()
    }

    private fun upsertManagedUserFromSession(
        displayName: String,
        email: String? = null,
        phone: String = "",
        authMethod: String,
        isAdmin: Boolean,
        dailyGoal: Int = 20,
        targetExam: String = "GRE / IELTS"
    ) {
        val list = _managedUsers.value.toMutableList()
        val now = System.currentTimeMillis()
        val idx = list.indexOfFirst { u ->
            (!email.isNullOrBlank() && u.email.equals(email, ignoreCase = true)) ||
                (phone.isNotBlank() && u.phoneNumber == phone) ||
                (authMethod == "guest" && u.authMethod == "guest") ||
                (authMethod == "google" && u.authMethod == "google" && u.email.equals(email, ignoreCase = true))
        }
        if (idx >= 0) {
            val existing = list[idx]
            list[idx] = existing.copy(
                displayName = displayName,
                email = email ?: existing.email,
                phoneNumber = phone.ifBlank { existing.phoneNumber },
                authMethod = authMethod,
                isAdmin = isAdmin || isAdminEmail(existing.email),
                dailyWordGoal = dailyGoal,
                targetExam = targetExam,
                lastActiveAt = now
            )
        } else {
            list.add(
                ManagedUserRecord(
                    id = "user_${now}_${list.size}",
                    displayName = displayName,
                    email = email,
                    phoneNumber = phone,
                    authMethod = authMethod,
                    isAdmin = isAdmin,
                    isSuspended = false,
                    dailyWordGoal = dailyGoal,
                    targetExam = targetExam,
                    lastActiveAt = now
                )
            )
        }
        _managedUsers.value = list
        saveManagedUsersToPrefs(list)
    }

    fun adminAddOrUpdateUser(record: ManagedUserRecord) {
        val list = _managedUsers.value.toMutableList()
        val isPrimaryAdmin = isAdminEmail(record.email)
        val normalized = record.copy(
            isAdmin = if (isPrimaryAdmin) true else record.isAdmin,
            isSuspended = if (isPrimaryAdmin) false else record.isSuspended
        )
        val idx = list.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) {
            list[idx] = normalized
        } else {
            list.add(0, normalized)
        }
        _managedUsers.value = list
        saveManagedUsersToPrefs(list)
        if (firebaseAuthManager.currentUser != null) {
            viewModelScope.launch {
                firestoreSyncRepository.adminUpsertUser(normalized)
            }
        }
        _statusMessage.value = "User '${normalized.displayName}' saved"
    }

    fun adminToggleUserSuspended(userId: String) {
        val list = _managedUsers.value.toMutableList()
        val idx = list.indexOfFirst { it.id == userId }
        if (idx < 0) return
        val target = list[idx]
        if (isAdminEmail(target.email)) {
            _statusMessage.value = "Primary admin cannot be suspended"
            return
        }
        val nextSuspended = !target.isSuspended
        val updated = target.copy(isSuspended = nextSuspended)
        list[idx] = updated
        _managedUsers.value = list
        saveManagedUsersToPrefs(list)
        if (firebaseAuthManager.currentUser != null) {
            viewModelScope.launch {
                firestoreSyncRepository.adminUpsertUser(updated)
            }
        }
        _statusMessage.value = if (nextSuspended) "${target.displayName} suspended" else "${target.displayName} activated"
    }

    fun adminToggleUserRole(userId: String) {
        val list = _managedUsers.value.toMutableList()
        val idx = list.indexOfFirst { it.id == userId }
        if (idx < 0) return
        val target = list[idx]
        if (isAdminEmail(target.email)) {
            _statusMessage.value = "Primary admin role is locked"
            return
        }
        val nextAdmin = !target.isAdmin
        val updated = target.copy(isAdmin = nextAdmin)
        list[idx] = updated
        _managedUsers.value = list
        saveManagedUsersToPrefs(list)
        if (firebaseAuthManager.currentUser != null) {
            viewModelScope.launch {
                firestoreSyncRepository.adminUpsertUser(updated)
            }
        }
        _statusMessage.value = "${target.displayName} set to ${if (nextAdmin) "Admin" else "User"}"
    }

    fun adminDeleteUser(userId: String) {
        val list = _managedUsers.value.toMutableList()
        val target = list.firstOrNull { it.id == userId } ?: return
        if (isAdminEmail(target.email)) {
            _statusMessage.value = "Primary admin cannot be deleted"
            return
        }
        list.removeAll { it.id == userId }
        _managedUsers.value = list
        saveManagedUsersToPrefs(list)
        if (firebaseAuthManager.currentUser != null) {
            viewModelScope.launch {
                firestoreSyncRepository.adminDeleteUser(userId)
            }
        }
        _statusMessage.value = "Removed user '${target.displayName}'"
    }

    fun refreshAdminUsersFromCloud(showFeedback: Boolean = true) {
        val fbUser = firebaseAuthManager.currentUser ?: return
        if (!isAdminEmail(fbUser.email)) return
        viewModelScope.launch {
            val res = firestoreSyncRepository.fetchAllUsersForAdmin()
            res.onSuccess { remoteUsers ->
                if (remoteUsers.isNotEmpty()) {
                    _managedUsers.value = remoteUsers
                    saveManagedUsersToPrefs(remoteUsers)
                }
                if (showFeedback) {
                    _statusMessage.value = "Synced ${remoteUsers.size} user(s) from cloud"
                }
            }.onFailure { err ->
                if (showFeedback) {
                    _statusMessage.value = err.message ?: "Could not load cloud users"
                }
            }
        }
    }

    fun resendAdminVerificationEmail() {
        viewModelScope.launch {
            val res = firebaseAuthManager.sendEmailVerification()
            res.onSuccess {
                _statusMessage.value = "Verification link sent to $ADMIN_EMAIL"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Failed to send verification email"
            }
        }
    }

    fun refreshAdminVerificationStatus() {
        viewModelScope.launch {
            val res = firebaseAuthManager.reloadUser()
            res.onSuccess { user ->
                val verified = user?.isEmailVerified == true
                _isAdminEmailVerified.value = verified
                if (verified && user != null) {
                    firestoreSyncRepository.syncUserProfileOnLogin(
                        firebaseUser = user,
                        authMethod = _currentUser.value?.authMethod ?: "email",
                        localFallback = _currentUser.value
                    )
                    refreshAdminUsersFromCloud(showFeedback = false)
                    _statusMessage.value = "Admin email verified! Cloud controls enabled."
                } else {
                    _statusMessage.value = "Email not verified yet. Open the link in $ADMIN_EMAIL."
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to refresh verification status"
            }
        }
    }

    fun syncCloudNow(showToast: Boolean = true) {
        if (firebaseAuthManager.currentUser == null) {
            if (showToast) {
                _statusMessage.value = "Sign in with Google, Email, or Phone to use cloud sync."
            }
            return
        }
        if (_isSyncingCloud.value) return
        viewModelScope.launch {
            _isSyncingCloud.value = true
            val uid = _currentUser.value?.userId ?: "1235"
            val catalogSummary = catalogAutoSyncCoordinator.syncAllActiveCatalogs(
                state = _adminVisibilityState.value,
                userId = uid,
                forceDriveProbe = true,
                includeHeavyBooks = true,
                onLinksUpdated = { _catalogLinksVersion.value += 1 }
            )
            applyNewlyAddedAutoSyncedCourses(catalogSummary.newlyAddedCourseIds)
            val res = firestoreSyncRepository.performFullHybridSync(appDatabase)
            _isSyncingCloud.value = false
            res.onSuccess { summary ->
                _lastCloudSyncAt.value = summary.syncedAt
                prefs.edit().putLong("last_cloud_sync_at", summary.syncedAt).apply()
                if (showToast) {
                    val pulledTotal = summary.pulledCourses + summary.pulledWords + summary.pulledQb + summary.pulledArticles + catalogSummary.totalUpdated
                    _statusMessage.value = if (pulledTotal > 0) {
                        "Cloud synced: pulled $pulledTotal updates, pushed ${summary.pushedCount} items"
                    } else {
                        "Cloud synced (${summary.pushedCount} items up to date)"
                    }
                }
            }.onFailure { err ->
                if (showToast) {
                    _statusMessage.value = FirestoreErrorHandler.toUserFriendlyMessage(err, "Cloud sync failed")
                }
            }
        }
    }

    fun saveGlobalConfigToCloud(dailyGoal: Int, flipAnim: Boolean, haptic: Boolean, notice: String = "") {
        if (firebaseAuthManager.currentUser == null) return
        viewModelScope.launch {
            val res = firestoreSyncRepository.saveGlobalAppConfig(
                GlobalAppConfig(
                    defaultDailyWordGoal = dailyGoal,
                    defaultFlipAnimation = flipAnim,
                    defaultHaptic = haptic,
                    maintenanceNotice = notice
                )
            )
            res.onSuccess {
                _statusMessage.value = "Global defaults published to cloud"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Could not publish global config"
            }
        }
    }

    private fun syncWordByIdInCloud(wordId: String) {
        if (firebaseAuthManager.currentUser == null) return
        viewModelScope.launch {
            appDatabase.vocabularyDao().getWordById(wordId)?.let { w ->
                firestoreSyncRepository.syncSingleWord(w)
            }
        }
    }

    private fun syncWordsByIdsInCloud(ids: List<String>) {
        if (firebaseAuthManager.currentUser == null || ids.isEmpty()) return
        viewModelScope.launch {
            ids.chunked(100).forEach { chunk ->
                appDatabase.vocabularyDao().getWordsByIds(chunk).forEach { w ->
                    firestoreSyncRepository.syncSingleWord(w)
                }
            }
        }
    }

    private fun syncProgressInCloud(userId: String) {
        if (firebaseAuthManager.currentUser == null) return
        viewModelScope.launch {
            appDatabase.userProgressDao().getProgressOnce(userId)?.let { prog ->
                firestoreSyncRepository.syncProgressSummary(prog)
            }
        }
    }

    private fun syncCourseByIdInCloud(courseId: String) {
        if (firebaseAuthManager.currentUser == null || courseId.isBlank()) return
        viewModelScope.launch {
            appDatabase.courseDao().getCourseById(courseId)?.let { c ->
                firestoreSyncRepository.syncSingleCourse(c)
            }
        }
    }

    private fun buildSessionFromFirebaseUser(
        fbUser: FirebaseUser,
        useStoredProfilePrefs: Boolean = true
    ): UserSession {
        val email = fbUser.email?.takeIf { it.isNotBlank() }
        val phone = fbUser.phoneNumber?.takeIf { it.isNotBlank() } ?: ""
        val providers = fbUser.providerData.map { it.providerId }
        val method = when {
            "google.com" in providers -> "google"
            "phone" in providers && phone.isNotBlank() -> "phone"
            else -> if (useStoredProfilePrefs) {
                profilePrefs.getString("auth_method", "email")?.takeIf { it.isNotBlank() } ?: "email"
            } else {
                "email"
            }
        }
        val isAdmin = isAdminEmail(email)
        val savedName = if (useStoredProfilePrefs) {
            profilePrefs.getString("display_name", null)?.takeIf { it.isNotBlank() && it != "Guest" }
        } else null
        val resolvedName = fbUser.displayName?.takeIf { it.isNotBlank() }
            ?: savedName
            ?: if (isAdmin) "Admin" else email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: phone.takeIf { it.isNotBlank() }
            ?: "Learner"

        var savedAvatar = if (useStoredProfilePrefs) {
            profilePrefs.getString("avatar_uri", null)
        } else null
        if (savedAvatar.isNullOrBlank()) {
            val localAvatar = java.io.File(getApplication<Application>().filesDir, "profile_avatar.jpg")
            if (useStoredProfilePrefs && localAvatar.exists() && localAvatar.length() > 0) {
                savedAvatar = Uri.fromFile(localAvatar).toString()
            } else {
                savedAvatar = fbUser.photoUrl?.toString()
            }
        }
        val savedExam = if (useStoredProfilePrefs) {
            profilePrefs.getString("target_exam", "GRE / IELTS") ?: "GRE / IELTS"
        } else "GRE / IELTS"
        val savedGoal = if (useStoredProfilePrefs) {
            profilePrefs.getInt("daily_goal", 20)
        } else 20
        val savedBio = if (useStoredProfilePrefs) {
            profilePrefs.getString("bio", "Aiming for GRE 330+ and IELTS 8.0")
                ?: "Aiming for GRE 330+ and IELTS 8.0"
        } else "Aiming for GRE 330+ and IELTS 8.0"

        return UserSession(
            userId = fbUser.uid,
            email = email,
            phoneNumber = phone,
            displayName = resolvedName,
            isGuest = false,
            isGoogleUser = method == "google",
            isAdmin = isAdmin,
            authMethod = method,
            avatarUri = savedAvatar,
            targetExam = savedExam,
            dailyWordGoal = savedGoal,
            bio = savedBio
        )
    }

    private fun loadSavedUserSession(): UserSession {
        val fbUser = firebaseAuthManager.currentUser
        if (fbUser != null) {
            return buildSessionFromFirebaseUser(fbUser)
        }
        val method = profilePrefs.getString("auth_method", "guest") ?: "guest"
        val savedEmail = profilePrefs.getString("auth_email", null)?.takeIf { it.isNotBlank() }
        val savedPhone = profilePrefs.getString("auth_phone", "") ?: ""
        val defaultName = when (method) {
            "email" -> savedEmail?.substringBefore("@")?.ifBlank { "Learner" } ?: "Learner"
            "phone" -> savedPhone.ifBlank { "Phone User" }
            "google" -> "Google User"
            else -> "Guest"
        }
        val savedName = profilePrefs.getString("display_name", defaultName)?.takeIf { it.isNotBlank() } ?: defaultName
        var savedAvatar = profilePrefs.getString("avatar_uri", null)
        if (savedAvatar.isNullOrBlank()) {
            val localAvatar = java.io.File(getApplication<Application>().filesDir, "profile_avatar.jpg")
            if (localAvatar.exists() && localAvatar.length() > 0) {
                savedAvatar = Uri.fromFile(localAvatar).toString()
            }
        }
        val savedExam = profilePrefs.getString("target_exam", "GRE / IELTS") ?: "GRE / IELTS"
        val savedGoal = profilePrefs.getInt("daily_goal", 20)
        val savedBio = profilePrefs.getString("bio", "Aiming for GRE 330+ and IELTS 8.0") ?: "Aiming for GRE 330+ and IELTS 8.0"
        return UserSession(
            userId = "guest_local",
            email = savedEmail,
            phoneNumber = savedPhone,
            displayName = savedName,
            isGuest = true,
            isGoogleUser = false,
            isAdmin = false,
            authMethod = "guest",
            avatarUri = savedAvatar,
            targetExam = savedExam,
            dailyWordGoal = savedGoal,
            bio = savedBio
        )
    }

    fun reloadProfileFromStorage() {
        val fbUser = firebaseAuthManager.currentUser
        if (fbUser != null) {
            _currentUser.value = buildSessionFromFirebaseUser(fbUser)
        } else if (profilePrefs.getBoolean("auth_has_entered", false)) {
            _currentUser.value = loadSavedUserSession()
        }
    }

    // Navigation State: "home", "flashcard", "books", "exam", "settings", "games", "profile", "article_reader"
    private val _currentRoute = MutableStateFlow("home")
    val currentRoute: StateFlow<String> = _currentRoute.asStateFlow()
    private val routeBackStack = mutableListOf<String>()

    fun setRoute(route: String) {
        if (_currentRoute.value != route) {
            if (routeBackStack.isEmpty() || routeBackStack.last() != _currentRoute.value) {
                routeBackStack.add(_currentRoute.value)
            }
            _currentRoute.value = route
        }
    }

    fun handleBackPress(): Boolean {
        return navigateBack()
    }

    fun hasBackStack(): Boolean {
        return routeBackStack.isNotEmpty() || _currentRoute.value != "home" || activeArticle.value != null
    }

    fun navigateBack(): Boolean {
        if (activeArticle.value != null) {
            activeArticle.value = null
            return true
        }
        while (routeBackStack.isNotEmpty()) {
            val prev = routeBackStack.removeAt(routeBackStack.lastIndex)
            if (prev != _currentRoute.value) {
                _currentRoute.value = prev
                return true
            }
        }
        if (_currentRoute.value != "home") {
            _currentRoute.value = "home"
            return true
        }
        return false
    }

    // Courses State & Persistent Active Course (Strictly filtered by active Admin catalog)
    private val rawCourses: StateFlow<List<CourseEntity>> = repository.allCourses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCourses: StateFlow<List<CourseEntity>> = combine(
        rawCourses,
        _adminVisibilityState,
        _catalogLinksVersion
    ) { localCourses, visState, _ ->
        val app = getApplication<Application>()
        val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "course")
        AdminVisibilityFilter.filterVisibleCourses(
            localCourses = localCourses,
            state = visState,
            courseLinks = links,
            fallbackAllowedCourseIds = AdminVisibilityPrefsStore.getAllowedCourses(app),
            fallbackBlockedCourseIds = AdminVisibilityPrefsStore.getBlockedCourses(app)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val coursePrefs = application.getSharedPreferences("memorizer_course_prefs", android.content.Context.MODE_PRIVATE)
    val activeCourseId = MutableStateFlow(coursePrefs.getString("saved_active_course_id", "") ?: "")

    private fun loadSavedSelectedCourseIds(): Set<String>? {
        val csv = coursePrefs.getString("selected_course_ids_csv", null)
        if (csv != null) {
            return if (csv.isBlank()) emptySet() else csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }
        val set = coursePrefs.getStringSet("selected_course_ids", null)
        return set?.toSet()
    }

    private fun saveSelectedCoursesToPrefs(ids: Set<String>) {
        coursePrefs.edit()
            .putString("selected_course_ids_csv", ids.joinToString(","))
            .putStringSet("selected_course_ids", HashSet(ids))
            .putBoolean("has_configured_course_selection", true)
            .commit()
    }

    // Selected Courses State (Multi-Course Selection for Study & Backup)
    private val _selectedCourseIds = MutableStateFlow<Set<String>>(
        loadSavedSelectedCourseIds() ?: emptySet()
    )
    val selectedCourseIds: StateFlow<Set<String>> = _selectedCourseIds.asStateFlow()

    val driveCourses = MutableStateFlow<List<DiscoveredDriveFile>>(emptyList())
    val isRefreshingDriveCourses = MutableStateFlow(false)
    val downloadingCourseFileIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingArticleIds = MutableStateFlow<Set<String>>(emptySet())
    val enrollingExamCourseIds = MutableStateFlow<Set<String>>(emptySet())

    val driveQBFiles = MutableStateFlow<List<DiscoveredDriveFile>>(emptyList())
    val isRefreshingDriveQB = MutableStateFlow(false)

    private fun startAdminCatalogObservers() {
        catalogObserverJob?.cancel()
        autoSyncJob?.cancel()
        val fbUser = firebaseAuthManager.currentUser
        val app = getApplication<Application>()
        if (fbUser == null) {
            AdminVisibilityPrefsStore.clearSessionVisibility(app)
            _adminVisibilityState.value = AdminVisibilityState(isAuthenticated = false)
            _catalogLoadError.value = null
            _isRefreshingCatalog.value = false
            return
        }

        AdminVisibilityPrefsStore.setSignedIn(app, true)
        _catalogLoadError.value = null
        _isRefreshingCatalog.value = true
        _adminVisibilityState.value = AdminVisibilityState(isAuthenticated = true)

        catalogObserverJob = viewModelScope.launch {
            launch {
                firestoreSyncRepository.observeContentCatalog().collect { result ->
                    _isRefreshingCatalog.value = false
                    result.onSuccess { items ->
                        _catalogLoadError.value = null
                        _adminVisibilityState.update { cur ->
                            cur.copy(
                                isAuthenticated = true,
                                hasContentCatalogLoaded = true,
                                contentCatalog = items
                            )
                        }
                        triggerBackgroundCatalogSync(forceDriveProbe = false, includeHeavyBooks = false)
                    }.onFailure { err ->
                        _catalogLoadError.value = FirestoreErrorHandler.toUserFriendlyMessage(
                            err,
                            "Unable to load active Admin catalog"
                        )
                    }
                }
            }
            launch {
                firestoreSyncRepository.observeExamCourseCatalog().collect { result ->
                    result.onSuccess { items ->
                        _adminVisibilityState.update { cur ->
                            cur.copy(
                                isAuthenticated = true,
                                hasExamCatalogLoaded = true,
                                examCourseCatalog = items
                            )
                        }
                        triggerBackgroundCatalogSync(forceDriveProbe = false, includeHeavyBooks = false)
                    }.onFailure { err ->
                        if (_catalogLoadError.value == null) {
                            _catalogLoadError.value = FirestoreErrorHandler.toUserFriendlyMessage(
                                err,
                                "Unable to load active Exam catalog"
                            )
                        }
                    }
                }
            }
            launch {
                firestoreSyncRepository.observeExamControls().collect { result ->
                    result.onSuccess { controls ->
                        _adminVisibilityState.update { cur ->
                            cur.copy(
                                isAuthenticated = true,
                                hasExamControlsLoaded = true,
                                examControls = controls
                            )
                        }
                    }
                }
            }
        }
    }

    private fun applyNewlyAddedAutoSyncedCourses(newCourseIds: List<String>) {
        if (newCourseIds.isEmpty()) return
        val hasConfigured = coursePrefs.getBoolean("has_configured_course_selection", false)
        if (hasConfigured) {
            val cur = _selectedCourseIds.value.toMutableSet()
            if (cur.addAll(newCourseIds)) {
                _selectedCourseIds.value = cur
                saveSelectedCoursesToPrefs(cur)
                com.example.widget.DailyVocabWidgetProvider.saveSelectedCourseIds(getApplication(), cur)
            }
        }
        if (activeCourseId.value.isBlank()) {
            selectCourse(newCourseIds.first())
        }
    }

    private fun triggerBackgroundCatalogSync(
        forceDriveProbe: Boolean = false,
        includeHeavyBooks: Boolean = false,
        immediate: Boolean = false,
        showCompletionToast: Boolean = false
    ) {
        if (firebaseAuthManager.currentUser == null) return
        if (forceDriveProbe) pendingForceDriveProbe = true
        if (includeHeavyBooks) pendingIncludeHeavyBooks = true

        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            if (!immediate) {
                delay(250L)
            }
            val probe = pendingForceDriveProbe
            val heavy = pendingIncludeHeavyBooks
            pendingForceDriveProbe = false
            pendingIncludeHeavyBooks = false

            val visState = _adminVisibilityState.value
            if (!visState.isAuthenticated || (!visState.hasContentCatalogLoaded && !visState.hasExamCatalogLoaded)) {
                return@launch
            }
            val uid = _currentUser.value?.userId ?: "1235"
            val summary = catalogAutoSyncCoordinator.syncAllActiveCatalogs(
                state = visState,
                userId = uid,
                forceDriveProbe = probe,
                includeHeavyBooks = heavy,
                onLinksUpdated = { _catalogLinksVersion.value += 1 }
            )
            applyNewlyAddedAutoSyncedCourses(summary.newlyAddedCourseIds)
            _isRefreshingCatalog.value = false
            if (showCompletionToast) {
                _statusMessage.value = if (summary.totalUpdated > 0) {
                    "Synced ${summary.totalUpdated} update(s) from Drive & Admin Console!"
                } else {
                    "All Admin courses & Drive files are up to date."
                }
            }
        }
    }

    fun onAppForegrounded() {
        if (firebaseAuthManager.currentUser == null) return
        val now = System.currentTimeMillis()
        if (now - lastForegroundProbeAt < FOREGROUND_PROBE_INTERVAL_MS) return
        lastForegroundProbeAt = now
        val visState = _adminVisibilityState.value
        if (visState.hasContentCatalogLoaded || visState.hasExamCatalogLoaded) {
            triggerBackgroundCatalogSync(forceDriveProbe = true, includeHeavyBooks = false)
        } else if (catalogObserverJob == null || catalogObserverJob?.isActive != true) {
            startAdminCatalogObservers()
        }
    }

    fun refreshAdminCatalogs(showToast: Boolean = false) {
        if (firebaseAuthManager.currentUser == null) {
            if (showToast) {
                _statusMessage.value = "Sign in to view active Admin courses & materials."
            }
            return
        }
        _isRefreshingCatalog.value = true
        lastForegroundProbeAt = System.currentTimeMillis()
        if (catalogObserverJob == null || catalogObserverJob?.isActive != true) {
            startAdminCatalogObservers()
        }
        triggerBackgroundCatalogSync(
            forceDriveProbe = true,
            includeHeavyBooks = true,
            immediate = true,
            showCompletionToast = showToast
        )
        if (showToast) {
            _statusMessage.value = "Checking Google Drive & Admin catalog for updates..."
        }
    }

    fun refreshDriveCoursesList() = refreshAdminCatalogs()

    fun refreshDriveQBList() = refreshAdminCatalogs()

    fun toggleCourseSelection(courseId: String) {
        val current = _selectedCourseIds.value.toMutableSet()
        if (current.contains(courseId)) {
            // Keep at least one course selected
            if (current.size > 1) {
                current.remove(courseId)
            }
        } else {
            current.add(courseId)
        }
        _selectedCourseIds.value = current
        saveSelectedCoursesToPrefs(current)

        // Sync with widget preferences & update widgets immediately
        com.example.widget.DailyVocabWidgetProvider.saveSelectedCourseIds(getApplication(), current)
        com.example.widget.DailyVocabWidgetProvider.updateAllWidgets(getApplication())

        // If current active course was deselected, switch to another selected course
        if (activeCourseId.value.isNotBlank() && !current.contains(activeCourseId.value)) {
            val fallback = current.firstOrNull() ?: ""
            selectCourse(fallback)
        } else if (activeCourseId.value.isBlank() && current.isNotEmpty()) {
            selectCourse(current.first())
        }
    }

    fun selectAllCourses() {
        val allIds = allCourses.value.map { it.id }.toSet()
        _selectedCourseIds.value = allIds
        saveSelectedCoursesToPrefs(allIds)

        com.example.widget.DailyVocabWidgetProvider.saveSelectedCourseIds(getApplication(), allIds)
        com.example.widget.DailyVocabWidgetProvider.updateAllWidgets(getApplication())

        if (activeCourseId.value.isBlank() && allIds.isNotEmpty()) {
            selectCourse(allIds.first())
        }
    }

    fun deselectAllCourses() {
        // Keep at least one course selected
        val firstId = allCourses.value.firstOrNull()?.id
        val newSelection = if (firstId != null) setOf(firstId) else emptySet()
        _selectedCourseIds.value = newSelection
        saveSelectedCoursesToPrefs(newSelection)

        com.example.widget.DailyVocabWidgetProvider.saveSelectedCourseIds(getApplication(), newSelection)
        com.example.widget.DailyVocabWidgetProvider.updateAllWidgets(getApplication())

        activeCourseId.value = firstId ?: ""
        coursePrefs.edit().putString("saved_active_course_id", firstId ?: "").apply()
    }

    fun setCourseSelected(courseId: String, selected: Boolean) {
        val current = _selectedCourseIds.value.toMutableSet()
        if (selected) {
            current.add(courseId)
        } else {
            if (current.size > 1) {
                current.remove(courseId)
            }
        }
        _selectedCourseIds.value = current
        saveSelectedCoursesToPrefs(current)

        com.example.widget.DailyVocabWidgetProvider.saveSelectedCourseIds(getApplication(), current)
        com.example.widget.DailyVocabWidgetProvider.updateAllWidgets(getApplication())

        if (activeCourseId.value.isNotBlank() && !current.contains(activeCourseId.value)) {
            val fallback = current.firstOrNull() ?: ""
            selectCourse(fallback)
        } else if (activeCourseId.value.isBlank() && current.isNotEmpty()) {
            selectCourse(current.first())
        }
    }

    // Google Drive Sync State & Safe Progress Preservation
    private val _isSyncingDrive = MutableStateFlow(false)
    val isSyncingDrive: StateFlow<Boolean> = _isSyncingDrive.asStateFlow()

    private val _driveSyncSummary = MutableStateFlow<DriveSyncSummary?>(null)
    val driveSyncSummary: StateFlow<DriveSyncSummary?> = _driveSyncSummary.asStateFlow()

    private val syncPrefs = application.getSharedPreferences("memorizer_sync_prefs", android.content.Context.MODE_PRIVATE)
    val driveSyncUrl = MutableStateFlow(
        syncPrefs.getString("saved_drive_sync_url", "") ?: ""
    )

    val qbSyncUrl = MutableStateFlow(
        syncPrefs.getString("saved_qb_sync_url", "") ?: ""
    )
    val isSyncingQB = MutableStateFlow(false)

    fun setDriveSyncUrl(url: String) {
        driveSyncUrl.value = url
        syncPrefs.edit().putString("saved_drive_sync_url", url).apply()
    }

    fun setQbSyncUrl(url: String) {
        qbSyncUrl.value = url
        syncPrefs.edit().putString("saved_qb_sync_url", url).apply()
    }

    fun clearDriveSyncSummary() {
        _driveSyncSummary.value = null
    }

    fun downloadCatalogCourse(item: RemoteCatalogItem) {
        val fid = item.id
        if (fid in downloadingCourseFileIds.value) return
        downloadingCourseFileIds.value = downloadingCourseFileIds.value + fid

        viewModelScope.launch {
            _statusMessage.value = "Downloading '${item.title}'..."
            val app = getApplication<Application>()
            AdminVisibilityPrefsStore.clearCatalogItemDismissed(app, "course", item.id)
            val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "course")
            val existingMatch = repository.getAllCoursesList().firstOrNull { c ->
                AdminVisibilityFilter.matchesCatalogItem(c.id, c.title, c.description.orEmpty(), links[c.id], item)
            }
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.syncCatalogCourseItem(
                item = item,
                preserveProgress = true,
                userId = uid,
                existingCourseIdOverride = existingMatch?.id
            )
            downloadingCourseFileIds.value = downloadingCourseFileIds.value - fid

            result.onSuccess { outcome ->
                val detail = outcome.detail
                if (detail.courseId.isNotBlank()) {
                    AdminVisibilityPrefsStore.saveCatalogLink(
                        context = app,
                        module = "course",
                        localKey = detail.courseId,
                        catalogId = item.id,
                        driveFileId = item.driveFileId,
                        title = item.title,
                        syncedFingerprint = item.syncFingerprint(),
                        syncedContentHash = outcome.contentSha256,
                        syncedAt = System.currentTimeMillis()
                    )
                    _catalogLinksVersion.value += 1
                    selectCourse(detail.courseId)
                    syncCourseByIdInCloud(detail.courseId)
                }
                _statusMessage.value = "'${detail.courseTitle}' synced (${detail.totalWords} words)!"
                syncCloudNow(showToast = false)
            }.onFailure { err ->
                _statusMessage.value = "Failed to download '${item.title}': ${err.message}"
            }
        }
    }

    fun downloadCatalogQB(item: RemoteCatalogItem) {
        val fid = item.id
        if (fid in downloadingCourseFileIds.value) return
        downloadingCourseFileIds.value = downloadingCourseFileIds.value + fid

        viewModelScope.launch {
            _statusMessage.value = "Downloading '${item.title}' for Question Bank..."
            val app = getApplication<Application>()
            AdminVisibilityPrefsStore.clearCatalogItemDismissed(app, "qb", item.id)
            val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "qb")
            val existingBank = repository.getDistinctQbBankNamesList().firstOrNull { bank ->
                AdminVisibilityFilter.matchesCatalogItem(bank, bank, "", links[bank], item)
            }
            val result = repository.syncCatalogQuestionBankItem(
                item = item,
                existingBankNameOverride = existingBank
            )
            downloadingCourseFileIds.value = downloadingCourseFileIds.value - fid
            result.onSuccess { outcome ->
                AdminVisibilityPrefsStore.saveCatalogLink(
                    context = app,
                    module = "qb",
                    localKey = outcome.bankName,
                    catalogId = item.id,
                    driveFileId = item.driveFileId,
                    title = item.title,
                    syncedFingerprint = item.syncFingerprint(),
                    syncedContentHash = outcome.contentSha256,
                    syncedAt = System.currentTimeMillis()
                )
                _catalogLinksVersion.value += 1
                _statusMessage.value = "'${outcome.bankName}' synced (${outcome.questionCount} questions)!"
            }.onFailure { err ->
                _statusMessage.value = "Failed to add '${item.title}': ${err.message}"
            }
        }
    }

    fun downloadAndAddDriveCourse(item: DiscoveredDriveFile) {
        _statusMessage.value = "Select an active course from Admin catalog."
    }

    fun downloadAndAddDriveQB(item: DiscoveredDriveFile) {
        _statusMessage.value = "Select an active Question Bank from Admin catalog."
    }

    fun syncCoursesFromDrive(url: String = driveSyncUrl.value, preserveProgress: Boolean = true) {
        val targetUrl = url.trim()
        if (targetUrl.isBlank()) {
            _statusMessage.value = "Please enter a valid Google Drive folder or file link."
            return
        }
        setDriveSyncUrl(targetUrl)
        viewModelScope.launch {
            _isSyncingDrive.value = true
            _statusMessage.value = "Connecting to Google Drive and scanning files..."
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.syncCoursesFromDrive(targetUrl, preserveProgress, uid)
            _isSyncingDrive.value = false
            result.onSuccess { summary ->
                _driveSyncSummary.value = summary
                _statusMessage.value = "Sync complete: ${summary.totalCourses} course(s) processed (${summary.totalUpdatedWords} updated, ${summary.totalAddedWords} new words)!"
                val courses = repository.allCourses.firstOrNull() ?: emptyList()
                val savedId = coursePrefs.getString("saved_active_course_id", "") ?: ""
                if (courses.isNotEmpty()) {
                    if (savedId.isNotBlank() && courses.any { it.id == savedId }) {
                        selectCourse(savedId)
                    } else if (activeCourseId.value.isBlank() || courses.none { it.id == activeCourseId.value }) {
                        selectCourse(courses.first().id)
                    }
                }
                syncCloudNow(showToast = false)
            }.onFailure { err ->
                _statusMessage.value = "Sync failed: ${err.message}"
            }
        }
    }

    fun importMultipleCourseFiles(files: List<LocalCourseFileInput>, preserveProgress: Boolean = true) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            _isSyncingDrive.value = true
            _statusMessage.value = "Processing ${files.size} course file(s)..."
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.importMultipleCourseFiles(files, preserveProgress, uid)
            _isSyncingDrive.value = false
            result.onSuccess { summary ->
                _driveSyncSummary.value = summary
                _statusMessage.value = "Batch import complete: ${summary.totalCourses} course(s) processed (${summary.totalUpdatedWords} updated, ${summary.totalAddedWords} new words)!"
                val courses = repository.allCourses.firstOrNull() ?: emptyList()
                val savedId = coursePrefs.getString("saved_active_course_id", "") ?: ""
                if (courses.isNotEmpty()) {
                    if (savedId.isNotBlank() && courses.any { it.id == savedId }) {
                        selectCourse(savedId)
                    } else if (activeCourseId.value.isBlank() || courses.none { it.id == activeCourseId.value }) {
                        selectCourse(courses.first().id)
                    }
                }
                syncCloudNow(showToast = false)
            }.onFailure { err ->
                _statusMessage.value = "Batch import failed: ${err.message}"
            }
        }
    }

    fun selectCourse(id: String) {
        if (id.isNotBlank()) {
            coursePrefs.edit().putString("saved_active_course_id", id).commit()
            val curSel = _selectedCourseIds.value.toMutableSet()
            if (!curSel.contains(id)) {
                curSel.add(id)
                _selectedCourseIds.value = curSel
                saveSelectedCoursesToPrefs(curSel)
            }
        }
        activeCourseId.value = id
        currentWordIndex.value = 0
    }

    fun createCourse(title: String, description: String? = null, initialContent: String? = null, isJson: Boolean = false) {
        viewModelScope.launch {
            val course = repository.createCourse(title, description)
            activeCourseId.value = course.id
            val curSel = _selectedCourseIds.value.toMutableSet()
            curSel.add(course.id)
            _selectedCourseIds.value = curSel
            coursePrefs.edit().putStringSet("selected_course_ids", curSel).apply()

            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.syncSingleCourse(course)
            }

            _statusMessage.value = "Course '${course.title}' created & selected!"
            if (!initialContent.isNullOrBlank()) {
                val uid = _currentUser.value?.userId ?: "1235"
                val res = repository.importCourseFile(initialContent, isJson, course.id, uid)
                res.onSuccess { count ->
                    _statusMessage.value = "Course '${course.title}' created with $count words!"
                    syncCloudNow(showToast = false)
                }
            }
        }
    }

    fun updateCourseTitle(courseId: String, newTitle: String) {
        viewModelScope.launch {
            repository.updateCourseTitle(courseId, newTitle)
            syncCourseByIdInCloud(courseId)
            _statusMessage.value = "Course renamed to '$newTitle'"
        }
    }

    fun deleteCourse(courseId: String, keepProgress: Boolean = true) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "course")
            val linkedMeta = links[courseId]
            if (linkedMeta != null && linkedMeta.catalogId.isNotBlank()) {
                val remote = _adminVisibilityState.value.activeCourses.firstOrNull { it.id == linkedMeta.catalogId }
                val fp = remote?.syncFingerprint() ?: linkedMeta.syncedFingerprint
                AdminVisibilityPrefsStore.markCatalogItemDismissed(app, "course", linkedMeta.catalogId, fp)
                AdminVisibilityPrefsStore.removeCatalogLinkByLocalKey(app, "course", courseId)
                _catalogLinksVersion.value += 1
            }

            val uid = _currentUser.value?.userId ?: "1235"
            repository.deleteCourse(courseId, keepProgress, uid)
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.deleteRemoteCourse(courseId)
                syncProgressInCloud(uid)
            }
            val curSel = _selectedCourseIds.value.toMutableSet()
            curSel.remove(courseId)
            _selectedCourseIds.value = curSel
            coursePrefs.edit().putStringSet("selected_course_ids", curSel).apply()

            if (activeCourseId.value == courseId) {
                val remaining = allCourses.value.filter { it.id != courseId && curSel.contains(it.id) }
                activeCourseId.value = remaining.firstOrNull()?.id ?: curSel.firstOrNull() ?: ""
            }
            _statusMessage.value = if (keepProgress) "Course deleted (progress saved)" else "Course & progress deleted"
        }
    }

    // Articles State (Read Article Feature - Strictly filtered by active Admin catalog)
    private val rawArticles: StateFlow<List<ArticleEntity>> = repository.allArticles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allArticles: StateFlow<List<ArticleEntity>> = combine(
        rawArticles,
        _adminVisibilityState,
        _catalogLinksVersion
    ) { localArticles, visState, _ ->
        val app = getApplication<Application>()
        val filtered = AdminVisibilityFilter.filterVisibleArticles(
            allArticles = localArticles,
            state = visState,
            articleLinks = AdminVisibilityPrefsStore.loadLinksForModule(app, "article"),
            fallbackAllowedArticleIds = AdminVisibilityPrefsStore.getAllowedArticles(app)
        )
        if (visState.isAuthenticated && visState.hasContentCatalogLoaded) {
            AdminVisibilityPrefsStore.saveAllowedArticles(app, filtered.map { it.id }.toSet())
        }
        filtered
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allArticleBookGroups: StateFlow<List<ArticleBookGroupEntity>> = repository.allArticleBookGroups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeArticle = MutableStateFlow<ArticleEntity?>(null)

    fun selectArticle(article: ArticleEntity?) {
        activeArticle.value = article
    }

    fun downloadCatalogArticle(item: RemoteCatalogItem) {
        val aid = item.id
        if (aid in downloadingArticleIds.value) return
        downloadingArticleIds.value = downloadingArticleIds.value + aid
        viewModelScope.launch {
            _statusMessage.value = "Downloading '${item.title}'..."
            val app = getApplication<Application>()
            AdminVisibilityPrefsStore.clearCatalogItemDismissed(app, "article", item.id)
            val res = repository.syncCatalogArticleItem(item, clearDeletedMark = true)
            downloadingArticleIds.value = downloadingArticleIds.value - aid
            res.onSuccess { outcome ->
                val article = outcome.article
                AdminVisibilityPrefsStore.saveCatalogLink(
                    context = app,
                    module = "article",
                    localKey = article.id,
                    catalogId = item.id,
                    driveFileId = item.driveFileId,
                    title = item.title,
                    syncedFingerprint = item.syncFingerprint(),
                    syncedContentHash = outcome.contentSha256,
                    syncedAt = System.currentTimeMillis()
                )
                _catalogLinksVersion.value += 1
                activeArticle.value = article
                if (firebaseAuthManager.currentUser != null) {
                    firestoreSyncRepository.syncSingleArticle(article)
                }
                _statusMessage.value = "'${article.title}' synced to your Articles!"
            }.onFailure { err ->
                _statusMessage.value = "Failed to download '${item.title}': ${err.message}"
            }
        }
    }

    fun addSampleData(force: Boolean = true) {
        _statusMessage.value = "Content is managed from the Admin Console."
    }

    // Dark / Night Theme State
    val isDarkTheme = MutableStateFlow(prefs.getBoolean("is_dark_theme", false))

    fun setDarkTheme(enabled: Boolean) {
        isDarkTheme.value = enabled
        prefs.edit().putBoolean("is_dark_theme", enabled).commit()
    }

    fun toggleDarkTheme() {
        setDarkTheme(!isDarkTheme.value)
    }

    // Flashcard Flip Animation Setting (Toggle in Profile: On/Off)
    val isFlipAnimationEnabled = MutableStateFlow(prefs.getBoolean("is_flip_animation_enabled", true))

    fun setFlipAnimationEnabled(enabled: Boolean) {
        isFlipAnimationEnabled.value = enabled
        prefs.edit().putBoolean("is_flip_animation_enabled", enabled).commit()
        _statusMessage.value = if (enabled) "Card flip animation enabled" else "Card flip animation disabled"
    }

    // Flashcard Haptic Feedback Setting (Toggle in Profile: On/Off)
    val isHapticEnabled = MutableStateFlow(prefs.getBoolean("is_haptic_enabled", true))

    fun setHapticEnabled(enabled: Boolean) {
        isHapticEnabled.value = enabled
        prefs.edit().putBoolean("is_haptic_enabled", enabled).commit()
        _statusMessage.value = if (enabled) "Haptic feedback enabled" else "Haptic feedback disabled"
    }

    // Flashcard Focus Mode (Hides bottom nav, enlarges card, positions tag buttons at bottom)
    val isFocusMode = MutableStateFlow(prefs.getBoolean("is_focus_mode", false))

    fun toggleFocusMode() {
        setFocusMode(!isFocusMode.value)
    }

    fun setFocusMode(enabled: Boolean) {
        isFocusMode.value = enabled
        prefs.edit().putBoolean("is_focus_mode", enabled).commit()
    }

    // Home Widget State
    val widgetCategory = MutableStateFlow("all") // "all", "know", "almost_learned", "confusion", "dont_know", "unrated"
    val currentWidgetWord = MutableStateFlow<VocabularyWordEntity?>(null)

    fun setWidgetCategory(category: String) {
        widgetCategory.value = category
        cycleNextWidgetWord()
    }

    fun cycleNextWidgetWord() {
        val cat = widgetCategory.value
        val all = allWords.value
        val filtered = when (cat) {
            "all" -> all
            "know" -> all.filter { it.status.equals("know", ignoreCase = true) }
            "almost_learned" -> all.filter { it.status.equals("almost_learned", ignoreCase = true) }
            "confusion" -> all.filter { it.status.equals("confusion", ignoreCase = true) }
            "dont_know" -> all.filter { it.status.equals("dont_know", ignoreCase = true) }
            "unrated" -> all.filter { it.status.equals("unrated", ignoreCase = true) }
            else -> all
        }
        val candidates = if (filtered.isNotEmpty()) filtered else all
        if (candidates.isNotEmpty()) {
            val currentId = currentWidgetWord.value?.id
            val pool = if (candidates.size > 1) candidates.filter { it.id != currentId } else candidates
            currentWidgetWord.value = pool.randomOrNull() ?: candidates.first()
        }
    }

    fun saveArticle(
        title: String,
        content: String,
        author: String = "Unknown Author",
        id: String? = null,
        sourceUrl: String = "",
        websiteName: String = "",
        publishedDate: String = "",
        faviconUrl: String = "",
        coverImageUrl: String = ""
    ) {
        viewModelScope.launch {
            val saved = repository.saveArticle(
                title = title,
                content = content,
                author = author,
                courseId = activeCourseId.value,
                articleId = id,
                sourceUrl = sourceUrl,
                websiteName = websiteName,
                publishedDate = publishedDate,
                faviconUrl = faviconUrl,
                coverImageUrl = coverImageUrl
            )
            activeArticle.value = saved
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.syncSingleArticle(saved)
            }
            _statusMessage.value = "Article '${saved.title}' saved locally!"
        }
    }

    fun saveParsedArticle(item: com.example.data.parser.ParsedArticleItem, existingId: String? = null) {
        saveArticle(
            title = item.title,
            content = item.content,
            author = item.author,
            id = existingId,
            sourceUrl = item.sourceUrl,
            websiteName = item.websiteName,
            publishedDate = item.publishedDate,
            faviconUrl = item.faviconUrl,
            coverImageUrl = item.coverImageUrl
        )
    }

    fun saveParsedArticlesBatch(items: List<com.example.data.parser.ParsedArticleItem>) {
        viewModelScope.launch {
            val entities = repository.saveParsedArticlesBatch(items, activeCourseId.value)
            if (entities.isNotEmpty()) {
                activeArticle.value = entities.first()
                if (firebaseAuthManager.currentUser != null) {
                    entities.forEach { firestoreSyncRepository.syncSingleArticle(it) }
                }
                _statusMessage.value = "${entities.size} articles imported successfully!"
            }
        }
    }

    fun saveArticlesBatch(articles: List<Triple<String, String, String>>) {
        viewModelScope.launch {
            val entities = articles.mapIndexed { index, (title, content, author) ->
                val id = "art_${System.currentTimeMillis()}_$index"
                val count = content.split("\\s+".toRegex()).count { it.isNotBlank() }
                com.example.data.model.ArticleEntity(
                    id = id,
                    title = title.ifBlank { "Article ${index + 1}" },
                    content = content,
                    author = author.ifBlank { "Anonymous Author" },
                    courseId = activeCourseId.value,
                    createdAt = System.currentTimeMillis() + (articles.size - index),
                    wordCount = count
                )
            }
            if (entities.isNotEmpty()) {
                repository.saveArticles(entities)
                activeArticle.value = entities.first()
                if (firebaseAuthManager.currentUser != null) {
                    entities.forEach { firestoreSyncRepository.syncSingleArticle(it) }
                }
                _statusMessage.value = "${entities.size} articles imported successfully!"
            }
        }
    }

    fun saveArticleBookGroup(
        title: String,
        subtitle: String,
        articleIds: List<String>,
        id: String? = null
    ) {
        viewModelScope.launch {
            val jsonArr = org.json.JSONArray()
            articleIds.distinct().forEach { jsonArr.put(it) }
            val now = System.currentTimeMillis()
            val groupId = id ?: "bookgrp_$now"
            val existing = allArticleBookGroups.value.firstOrNull { it.id == groupId }
            val group = ArticleBookGroupEntity(
                id = groupId,
                title = title.trim().ifBlank { "Compiled Reading Book" },
                subtitle = subtitle.trim(),
                articleIdsJson = jsonArr.toString(),
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            repository.saveArticleBookGroup(group)
            _statusMessage.value = "Book group '${group.title}' saved"
        }
    }

    fun deleteArticleBookGroup(id: String) {
        viewModelScope.launch {
            repository.deleteArticleBookGroup(id)
            _statusMessage.value = "Book group deleted"
        }
    }

    fun deleteArticle(id: String) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val linkedMeta = AdminVisibilityPrefsStore.loadLinksForModule(app, "article")[id]
            if (linkedMeta != null && linkedMeta.catalogId.isNotBlank()) {
                val remote = _adminVisibilityState.value.activeArticles.firstOrNull { it.id == linkedMeta.catalogId }
                val fp = remote?.syncFingerprint() ?: linkedMeta.syncedFingerprint
                AdminVisibilityPrefsStore.markCatalogItemDismissed(app, "article", linkedMeta.catalogId, fp)
                AdminVisibilityPrefsStore.removeCatalogLinkByLocalKey(app, "article", id)
                _catalogLinksVersion.value += 1
            }
            repository.deleteArticle(id)
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.deleteRemoteArticle(id)
            }
            if (activeArticle.value?.id == id) {
                activeArticle.value = null
            }
            _statusMessage.value = "Article removed"
        }
    }

    val isSyncingArticles = MutableStateFlow(false)
    val articleSyncUrl = MutableStateFlow(repository.getArticleSyncUrl())

    val pendingSharedTextOrUrl = MutableStateFlow<String?>(null)

    fun setPendingSharedTextOrUrl(textOrUrl: String) {
        // Direct external URL/text imports are disabled; all content comes from the Admin Console.
    }

    fun clearPendingSharedTextOrUrl() {
        pendingSharedTextOrUrl.value = null
    }

    fun setArticleSyncUrl(url: String) {
        articleSyncUrl.value = url
        repository.setArticleSyncUrl(url)
    }

    fun syncArticles(customUrlOrText: String? = null, onComplete: ((String) -> Unit)? = null) {
        refreshAdminCatalogs(showToast = true)
        onComplete?.invoke("Synced with Admin catalog.")
    }

    // Custom Backup Tree URI state
    val customBackupTreeUri = MutableStateFlow<String?>(repository.backupManager.getCustomTreeUri())

    fun setCustomBackupTreeUri(uri: Uri) {
        val uriStr = uri.toString()
        repository.backupManager.setCustomTreeUri(uriStr)
        customBackupTreeUri.value = uriStr
        _statusMessage.value = "Custom backup directory configured!"
    }

    fun setActiveCourse(id: String) = selectCourse(id)
    fun setActiveArticle(article: ArticleEntity?) = selectArticle(article)

    // Vocabulary State (Strictly filtered by visible active Admin courses)
    private val rawWords: StateFlow<List<VocabularyWordEntity>> = repository.allWords
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allWords: StateFlow<List<VocabularyWordEntity>> = combine(
        rawWords,
        allCourses
    ) { words, visibleCourses ->
        AdminVisibilityFilter.filterVisibleWords(words, visibleCourses)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val distinctGroups: StateFlow<List<String>> = combine(allWords, activeCourseId) { words, actId ->
        val relevantWords = if (actId.isNotBlank()) words.filter { it.courseId == actId } else words
        relevantWords.mapNotNull { it.group?.takeIf { g -> g.isNotBlank() } }.distinct().sorted()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Flashcard Screen Filters, Sorting & Navigation (Persisted across sessions)
    private val savedGroups: Set<String> = prefs.getString("selected_card_groups_csv", null)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        ?: prefs.getStringSet("selected_card_groups", emptySet())?.toSet()
        ?: emptySet()
    private val savedStatuses: Set<String> = prefs.getString("selected_card_statuses_csv", null)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        ?: prefs.getStringSet("selected_card_statuses", emptySet())?.toSet()
        ?: emptySet()
    private val savedSortOrder = prefs.getString("card_sort_order", "default") ?: "default"
    val hasUserExplicitlySetStatus = MutableStateFlow(prefs.getBoolean("has_user_set_status", false))

    val selectedGroups = MutableStateFlow<Set<String>>(savedGroups) // empty = all groups
    val selectedStatuses = MutableStateFlow<Set<String>>(
        if (savedStatuses.isNotEmpty() && prefs.getBoolean("has_user_set_status", false)) savedStatuses
        else setOf("unrated")
    )
    val cardSortOrder = MutableStateFlow(savedSortOrder) // "default", "a_z", "z_a", "random"
    private val randomOrderMap = MutableStateFlow<Map<String, Int>>(emptyMap())
    val currentWordIndex = MutableStateFlow(0)

    // Legacy compatibility accessors
    val selectedGroup = MutableStateFlow<String?>(null)
    val selectedStatusFilter = MutableStateFlow("all")

    fun computeDefaultStatuses(
        words: List<VocabularyWordEntity> = allWords.value,
        courseId: String = activeCourseId.value,
        groups: Set<String> = selectedGroups.value
    ): Set<String> {
        val pool = words.filter { w ->
            (courseId.isBlank() || w.courseId == courseId) &&
            (groups.isEmpty() || groups.contains(w.group))
        }
        if (pool.isEmpty()) return setOf("unrated")

        val hasUnrated = pool.any { it.status.equals("unrated", ignoreCase = true) }
        if (hasUnrated) {
            return setOf("unrated")
        }

        val hasDontKnow = pool.any { it.status.equals("dont_know", ignoreCase = true) }
        val hasConfusion = pool.any { it.status.equals("confusion", ignoreCase = true) }
        val hasAlmostLearned = pool.any { it.status.equals("almost_learned", ignoreCase = true) }
        if (hasDontKnow || hasConfusion || hasAlmostLearned) {
            return setOf("dont_know", "confusion", "almost_learned")
        }

        return setOf("know")
    }

    fun applyDefaultStatusFilter(
        words: List<VocabularyWordEntity> = allWords.value,
        courseId: String = activeCourseId.value,
        groups: Set<String> = selectedGroups.value
    ) {
        hasUserExplicitlySetStatus.value = false
        prefs.edit().putBoolean("has_user_set_status", false).apply()
        val computed = computeDefaultStatuses(words, courseId, groups)
        selectedStatuses.value = computed
        persistFilters()
    }

    private fun persistFilters() {
        prefs.edit()
            .putString("selected_card_groups_csv", selectedGroups.value.joinToString(","))
            .putString("selected_card_statuses_csv", selectedStatuses.value.joinToString(","))
            .putStringSet("selected_card_groups", HashSet(selectedGroups.value))
            .putStringSet("selected_card_statuses", HashSet(selectedStatuses.value))
            .putString("card_sort_order", cardSortOrder.value)
            .putBoolean("has_user_set_status", hasUserExplicitlySetStatus.value)
            .commit()
    }

    fun toggleGroup(group: String) {
        val current = selectedGroups.value
        val newGroups = if (current.contains(group)) current - group else current + group
        selectedGroups.value = newGroups
        selectedGroup.value = if (newGroups.size == 1) newGroups.first() else null
        currentWordIndex.value = 0
        if (!hasUserExplicitlySetStatus.value) {
            selectedStatuses.value = computeDefaultStatuses(allWords.value, activeCourseId.value, newGroups)
        }
        persistFilters()
    }

    fun clearGroups() {
        selectedGroups.value = emptySet()
        selectedGroup.value = null
        currentWordIndex.value = 0
        if (!hasUserExplicitlySetStatus.value) {
            selectedStatuses.value = computeDefaultStatuses(allWords.value, activeCourseId.value, emptySet())
        }
        persistFilters()
    }

    fun selectGroup(group: String?) {
        val newGroups = if (group == null) emptySet() else setOf(group)
        selectedGroups.value = newGroups
        selectedGroup.value = group
        currentWordIndex.value = 0
        if (!hasUserExplicitlySetStatus.value) {
            selectedStatuses.value = computeDefaultStatuses(allWords.value, activeCourseId.value, newGroups)
        }
        persistFilters()
    }

    fun toggleStatus(status: String) {
        hasUserExplicitlySetStatus.value = true
        val current = selectedStatuses.value
        selectedStatuses.value = if (current.contains(status)) current - status else current + status
        currentWordIndex.value = 0
        persistFilters()
    }

    fun clearStatuses() {
        hasUserExplicitlySetStatus.value = true
        selectedStatuses.value = emptySet()
        currentWordIndex.value = 0
        persistFilters()
    }

    fun selectStatusFilter(status: String) {
        hasUserExplicitlySetStatus.value = true
        selectedStatuses.value = if (status == "all") emptySet() else setOf(status)
        selectedStatusFilter.value = status
        currentWordIndex.value = 0
        persistFilters()
    }

    private fun regenerateRandomOrder() {
        val words = allWords.value
        val shuffledIds = words.map { it.id }.shuffled(kotlin.random.Random(System.currentTimeMillis()))
        randomOrderMap.value = shuffledIds.mapIndexed { index, id -> id to index }.toMap()
    }

    fun setCardSortOrder(order: String) {
        if (order == "random") {
            regenerateRandomOrder()
        }
        cardSortOrder.value = order
        currentWordIndex.value = 0
        persistFilters()
    }

    fun reshuffleCards() {
        regenerateRandomOrder()
        currentWordIndex.value = 0
    }

    val showOnlyFlagged = MutableStateFlow(false)

    fun toggleShowOnlyFlagged() {
        showOnlyFlagged.value = !showOnlyFlagged.value
        currentWordIndex.value = 0
    }

    fun setShowOnlyFlagged(enabled: Boolean) {
        showOnlyFlagged.value = enabled
        currentWordIndex.value = 0
    }

    fun resetAllCardFilters() {
        hasUserExplicitlySetStatus.value = false
        selectedGroups.value = emptySet()
        selectedGroup.value = null
        cardSortOrder.value = "default"
        showOnlyFlagged.value = false
        selectedStatuses.value = computeDefaultStatuses(allWords.value, activeCourseId.value, emptySet())
        currentWordIndex.value = 0
        persistFilters()
    }

    val filteredWords: StateFlow<List<VocabularyWordEntity>> = combine(
        combine(allWords, activeCourseId, selectedGroups) { words, courseId, groups ->
            Triple(words, courseId, groups)
        },
        selectedStatuses,
        showOnlyFlagged,
        cardSortOrder,
        randomOrderMap
    ) { (words, courseId, groups), statuses, onlyFlagged, sortOrder, orderMap ->
        if (courseId.isBlank() && words.isNotEmpty()) {
            emptyList()
        } else {
            val filtered = words.filter { w ->
                (courseId.isBlank() || w.courseId == courseId) &&
                (!onlyFlagged || w.isReported) &&
                (groups.isEmpty() || groups.contains(w.group)) &&
                (statuses.isEmpty() || statuses.contains(w.status))
            }

            when (sortOrder) {
                "a_z" -> filtered.sortedBy { it.word.lowercase() }
                "z_a" -> filtered.sortedByDescending { it.word.lowercase() }
                "random" -> {
                    filtered.sortedBy { orderMap[it.id] ?: (it.id.hashCode() and 0x7FFFFFFF) }
                }
                else -> filtered // Default course/insertion order
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun reloadAllPreferences() {
        isDarkTheme.value = prefs.getBoolean("is_dark_theme", false)
        isFlipAnimationEnabled.value = prefs.getBoolean("is_flip_animation_enabled", true)
        isFocusMode.value = prefs.getBoolean("is_focus_mode", false)
        isHapticEnabled.value = prefs.getBoolean("is_haptic_enabled", true)
        cardSortOrder.value = prefs.getString("card_sort_order", "default") ?: "default"

        val savedG = prefs.getString("selected_card_groups_csv", null)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
            ?: prefs.getStringSet("selected_card_groups", emptySet())?.toSet()
            ?: emptySet()
        selectedGroups.value = savedG

        val savedS = prefs.getString("selected_card_statuses_csv", null)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
            ?: prefs.getStringSet("selected_card_statuses", emptySet())?.toSet()
            ?: emptySet()
        selectedStatuses.value = savedS

        val savedCourses = loadSavedSelectedCourseIds()
        if (savedCourses != null) {
            _selectedCourseIds.value = savedCourses
        }
        val savedActive = coursePrefs.getString("saved_active_course_id", "") ?: ""
        if (savedActive.isNotBlank()) {
            activeCourseId.value = savedActive
        }
    }

    // Question Bank State (Strictly filtered by active Admin catalog)
    private val rawQuestions: StateFlow<List<QuestionBankEntity>> = repository.allQuestions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allQuestions: StateFlow<List<QuestionBankEntity>> = combine(
        rawQuestions,
        _adminVisibilityState,
        _catalogLinksVersion
    ) { qs, visState, _ ->
        val app = getApplication<Application>()
        val filtered = AdminVisibilityFilter.filterVisibleQuestions(
            allQuestions = qs,
            state = visState,
            qbLinks = AdminVisibilityPrefsStore.loadLinksForModule(app, "qb"),
            fallbackAllowedBankNames = AdminVisibilityPrefsStore.getAllowedQbBanks(app)
        )
        if (visState.isAuthenticated && visState.hasContentCatalogLoaded) {
            AdminVisibilityPrefsStore.saveAllowedQbBanks(app, filtered.map { it.bankName }.toSet())
        }
        filtered
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Exams State (Strictly filtered by active Admin catalog & examControls)
    private val rawExamCourses: StateFlow<List<ExamCourseEntity>> = repository.allExamCourses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allExamCourses: StateFlow<List<ExamCourseEntity>> = combine(
        rawExamCourses,
        _adminVisibilityState,
        _catalogLinksVersion
    ) { courses, visState, _ ->
        val app = getApplication<Application>()
        val filtered = AdminVisibilityFilter.filterVisibleExamCourses(
            localCourses = courses,
            state = visState,
            examCourseLinks = AdminVisibilityPrefsStore.loadLinksForModule(app, "exam_course"),
            fallbackAllowedCourseIds = AdminVisibilityPrefsStore.getAllowedExamCourses(app)
        )
        if (visState.isAuthenticated && visState.hasExamCatalogLoaded) {
            AdminVisibilityPrefsStore.saveAllowedExamCourses(app, filtered.map { it.id }.toSet())
        }
        filtered
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val rawExams: StateFlow<List<ExamEntity>> = repository.allExams
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allExams: StateFlow<List<ExamEntity>> = combine(
        rawExams,
        allExamCourses,
        _adminVisibilityState
    ) { exams, visibleCourses, visState ->
        AdminVisibilityFilter.filterAndPatchVisibleExams(exams, visibleCourses, visState)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allExamAttempts: StateFlow<List<ExamAttemptEntity>> = repository.allExamAttempts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isImportingExams = MutableStateFlow(false)
    val isImportingExams: StateFlow<Boolean> = _isImportingExams.asStateFlow()

    private val _examSyncUrl = MutableStateFlow(prefs.getString("exam_sync_url", "") ?: "")
    val examSyncUrl: StateFlow<String> = _examSyncUrl.asStateFlow()

    // User Progress State
    val userProgress: StateFlow<UserProgressEntity?> = _currentUser.flatMapLatest { user ->
        val id = user?.userId ?: "1235"
        repository.getProgress(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Notification / Toast Message
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // Book Library State (Declared before init block so allBooks & activeBookTarget are initialized)
    private val rawBooks: StateFlow<List<BookEntity>> = bookRepository.allBooks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBooks: StateFlow<List<BookEntity>> = combine(
        rawBooks,
        _adminVisibilityState,
        _catalogLinksVersion
    ) { localBooks, visState, _ ->
        val app = getApplication<Application>()
        val filtered = AdminVisibilityFilter.filterVisibleBooks(
            allBooks = localBooks,
            state = visState,
            bookLinks = AdminVisibilityPrefsStore.loadLinksForModule(app, "book"),
            fallbackAllowedBookIds = AdminVisibilityPrefsStore.getAllowedBooks(app)
        )
        if (visState.isAuthenticated && visState.hasContentCatalogLoaded) {
            AdminVisibilityPrefsStore.saveAllowedBooks(app, filtered.map { it.id }.toSet())
        }
        filtered
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBookBookmarks: StateFlow<List<BookBookmarkEntity>> = bookRepository.allBookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBookHighlights: StateFlow<List<BookHighlightEntity>> = bookRepository.allHighlights
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBookNotes: StateFlow<List<BookNoteEntity>> = bookRepository.allNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val driveBooks = MutableStateFlow<List<DiscoveredDriveFile>>(emptyList())
    val isRefreshingDriveBooks = MutableStateFlow(false)
    val downloadingBookFileIds = MutableStateFlow<Set<String>>(emptySet())
    val isImportingBooks = MutableStateFlow(false)
    val bookImportStatusText = MutableStateFlow<String?>(null)

    val activeBookTarget = MutableStateFlow<BookReaderTarget?>(null)
    val ebookReaderPreferences = MutableStateFlow(bookRepository.loadEbookPreferences())

    // Consolidated initialization AFTER all properties & StateFlows are initialized
    init {
        viewModelScope.launch {
            allCourses.collect { courses ->
                val app = getApplication<Application>()
                val visibleIds = courses.map { it.id }.toSet()
                val visState = _adminVisibilityState.value
                if (visState.isAuthenticated && visState.hasContentCatalogLoaded) {
                    val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "course")
                    val blockedIds = rawCourses.value.filter { lc ->
                        val meta = links[lc.id]
                        visState.inactiveCourses.any {
                            com.example.data.firebase.AdminVisibilityFilter.matchesCatalogItem(
                                lc.id, lc.title, lc.description.orEmpty(), meta, it
                            )
                        }
                    }.map { it.id }.toSet()
                    AdminVisibilityPrefsStore.saveAllowedCourses(
                        context = app,
                        hasGate = true,
                        allowedCourseIds = visibleIds,
                        blockedCourseIds = blockedIds
                    )
                } else if (!visState.isAuthenticated) {
                    AdminVisibilityPrefsStore.clearSessionVisibility(app)
                }

                if (courses.isNotEmpty()) {
                    val hasConfigured = coursePrefs.getBoolean("has_configured_course_selection", false)
                    if (!hasConfigured) {
                        val allIds = courses.map { it.id }.toSet()
                        _selectedCourseIds.value = allIds
                        saveSelectedCoursesToPrefs(allIds)
                        com.example.widget.DailyVocabWidgetProvider.saveSelectedCourseIds(app, allIds)
                    } else {
                        val saved = loadSavedSelectedCourseIds()
                        val validSaved = saved?.filter { sId -> courses.any { it.id == sId } }?.toSet()
                        if (!validSaved.isNullOrEmpty()) {
                            _selectedCourseIds.value = validSaved
                        } else {
                            _selectedCourseIds.value = setOf(courses.first().id)
                        }
                    }

                    val savedActive = coursePrefs.getString("saved_active_course_id", "") ?: ""
                    if (savedActive.isNotBlank() && courses.any { it.id == savedActive }) {
                        if (activeCourseId.value != savedActive) {
                            activeCourseId.value = savedActive
                        }
                    } else if (activeCourseId.value.isNotBlank() && courses.any { it.id == activeCourseId.value }) {
                        coursePrefs.edit().putString("saved_active_course_id", activeCourseId.value).commit()
                    } else {
                        val fallback = _selectedCourseIds.value.firstOrNull { selId -> courses.any { it.id == selId } }
                            ?: courses.first().id
                        activeCourseId.value = fallback
                        coursePrefs.edit().putString("saved_active_course_id", fallback).commit()
                    }
                } else {
                    activeCourseId.value = ""
                    _selectedCourseIds.value = emptySet()
                }
                com.example.widget.DailyVocabWidgetProvider.updateAllWidgets(app)
                com.example.widget.ConfusionSetWidgetProvider.updateAllWidgets(app)
            }
        }
        viewModelScope.launch {
            filteredWords.collect { list ->
                if (list.isEmpty()) {
                    currentWordIndex.value = 0
                } else if (currentWordIndex.value >= list.size) {
                    currentWordIndex.value = list.size - 1
                }
            }
        }
        viewModelScope.launch {
            allWords.collect { words ->
                if (words.isNotEmpty()) {
                    if (currentWidgetWord.value == null) {
                        cycleNextWidgetWord()
                    }
                    if (!hasUserExplicitlySetStatus.value) {
                        val computed = computeDefaultStatuses(words, activeCourseId.value, selectedGroups.value)
                        if (selectedStatuses.value != computed) {
                            selectedStatuses.value = computed
                        }
                    }
                    if (cardSortOrder.value == "random" && randomOrderMap.value.isEmpty()) {
                        regenerateRandomOrder()
                    }
                }
            }
        }
        viewModelScope.launch {
            allArticles.collect { visibleArticles ->
                val cur = activeArticle.value
                if (cur != null && visibleArticles.none { it.id == cur.id }) {
                    activeArticle.value = null
                }
            }
        }
        viewModelScope.launch {
            allBooks.collect { visibleBooks ->
                val curTarget = activeBookTarget.value
                if (curTarget != null && visibleBooks.none { it.id == curTarget.bookId }) {
                    activeBookTarget.value = null
                }
            }
        }
        _managedUsers.value = loadManagedUsersFromPrefs()
        startAdminCatalogObservers()
        firebaseAuthManager.currentUser?.let { existingUser ->
            viewModelScope.launch {
                completeFirebaseSignIn(existingUser, existingUser.providerData.lastOrNull()?.providerId ?: "email", initialBoot = true)
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun showMessage(msg: String) {
        _statusMessage.value = msg
    }

    // Profile Management
    fun updateProfile(displayName: String, avatarUri: String?, targetExam: String, dailyGoal: Int, bio: String) {
        var finalAvatarUri = avatarUri
        // If avatarUri is an external content:// or file URI, copy it to app internal storage permanently
        if (!avatarUri.isNullOrBlank() && (!avatarUri.contains("profile_avatar.jpg") || avatarUri.startsWith("content://"))) {
            try {
                val inputUri = Uri.parse(avatarUri)
                val targetFile = java.io.File(getApplication<Application>().filesDir, "profile_avatar.jpg")
                getApplication<Application>().contentResolver.openInputStream(inputUri)?.use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                if (targetFile.exists() && targetFile.length() > 0) {
                    // Copy to backup dir as well for redundancy
                    try {
                        val backupDir = repository.backupManager.getBackupDirectory()
                        val backupAvatarFile = java.io.File(backupDir, "profile_avatar.jpg")
                        targetFile.copyTo(backupAvatarFile, overwrite = true)
                    } catch (_: Exception) {}

                    finalAvatarUri = "${Uri.fromFile(targetFile)}?v=${System.currentTimeMillis()}"
                }
            } catch (e: Exception) {
                android.util.Log.e("MemorizerVM", "Error saving profile avatar: ${e.message}")
            }
        }

        profilePrefs.edit()
            .putString("display_name", displayName)
            .putString("avatar_uri", finalAvatarUri)
            .putString("target_exam", targetExam)
            .putInt("daily_goal", dailyGoal)
            .putString("bio", bio)
            .apply()

        val current = _currentUser.value ?: UserSession(userId = "1235", displayName = displayName)
        val updatedSession = current.copy(
            displayName = displayName,
            avatarUri = finalAvatarUri,
            targetExam = targetExam,
            dailyWordGoal = dailyGoal,
            bio = bio
        )
        _currentUser.value = updatedSession
        upsertManagedUserFromSession(
            displayName = displayName,
            email = updatedSession.email,
            phone = updatedSession.phoneNumber,
            authMethod = updatedSession.authMethod,
            isAdmin = updatedSession.isAdmin,
            dailyGoal = dailyGoal,
            targetExam = targetExam
        )
        _statusMessage.value = "Profile updated successfully!"

        if (firebaseAuthManager.currentUser != null) {
            viewModelScope.launch {
                firestoreSyncRepository.updateUserProfileFields(displayName, targetExam, dailyGoal, bio)
            }
        }

        // Auto-save backup file in background so photo and profile are backed up immediately
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val json = repository.backupManager.generateBackupJsonString(current.userId)
                repository.backupManager.getJsonBackupFile().writeText(json)
            } catch (e: Exception) {
                android.util.Log.e("MemorizerVM", "Auto-backup error: ${e.message}")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Real Firebase Auth Actions + Guest Offline Skip
    // -------------------------------------------------------------------------

    /**
     * Wipes all locally cached user-specific progress, study filters, cached profile/avatar,
     * and Drive session state so switching Gmail accounts never leaks progress from A to B.
     */
    private suspend fun clearLocalAccountSessionState() {
        repository.clearLocalUserProgressForAccountSwitch()
        currentWordIndex.value = 0
        selectedGroups.value = emptySet()
        selectedStatuses.value = emptySet()
        hasUserExplicitlySetStatus.value = false
        _lastCloudSyncAt.value = 0L
        prefs.edit().remove("last_cloud_sync_at").apply()
        profilePrefs.edit()
            .putBoolean("auth_has_entered", false)
            .putBoolean("auth_is_admin", false)
            .putString("auth_method", "")
            .putString("auth_email", "")
            .putString("auth_phone", "")
            .remove("display_name")
            .remove("avatar_uri")
            .remove("target_exam")
            .remove("daily_goal")
            .remove("bio")
            .apply()
        try {
            val localAvatar = java.io.File(getApplication<Application>().filesDir, "profile_avatar.jpg")
            if (localAvatar.exists()) localAvatar.delete()
        } catch (_: Exception) {}
        googleDriveBackupCoordinator.onUserSignedOut()
    }

    private suspend fun completeFirebaseSignIn(
        fbUser: FirebaseUser,
        methodOverride: String,
        initialBoot: Boolean = false
    ) {
        val previousUid = prefs.getString("last_active_user_uid", "") ?: ""
        val isSwitchingOrFreshLogin = !initialBoot && (previousUid.isBlank() || previousUid != fbUser.uid)
        if (isSwitchingOrFreshLogin) {
            clearLocalAccountSessionState()
        }

        val providers = fbUser.providerData.map { it.providerId }
        val resolvedMethod = when {
            "google.com" in providers -> "google"
            "phone" in providers && !fbUser.phoneNumber.isNullOrBlank() -> "phone"
            else -> methodOverride
        }
        var session = buildSessionFromFirebaseUser(
            fbUser = fbUser,
            useStoredProfilePrefs = !isSwitchingOrFreshLogin
        ).copy(
            authMethod = resolvedMethod,
            isGoogleUser = resolvedMethod == "google"
        )
        _isAdminEmailVerified.value = fbUser.isEmailVerified

        val cloudProfileRes = firestoreSyncRepository.syncUserProfileOnLogin(
            firebaseUser = fbUser,
            authMethod = resolvedMethod,
            localFallback = session
        )
        val outcome = cloudProfileRes.getOrNull()
        if (outcome?.isSuspended == true) {
            firebaseAuthManager.signOut()
            clearLocalAccountSessionState()
            prefs.edit().remove("last_active_user_uid").apply()
            _currentUser.value = null
            _loginError.value = "This account is suspended by admin"
            _isAuthLoading.value = false
            return
        }

        if (outcome != null) {
            session = session.copy(
                displayName = outcome.displayName?.takeIf { it.isNotBlank() } ?: session.displayName,
                targetExam = outcome.targetExam?.takeIf { it.isNotBlank() } ?: session.targetExam,
                dailyWordGoal = outcome.dailyWordGoal ?: session.dailyWordGoal,
                bio = outcome.bio?.takeIf { it.isNotBlank() } ?: session.bio,
                isAdmin = session.isAdmin || outcome.isAdmin
            )
        }

        prefs.edit().putString("last_active_user_uid", fbUser.uid).apply()
        profilePrefs.edit()
            .putBoolean("auth_has_entered", true)
            .putString("auth_method", resolvedMethod)
            .putString("auth_email", session.email ?: "")
            .putString("auth_phone", session.phoneNumber)
            .putBoolean("auth_is_admin", session.isAdmin)
            .putString("display_name", session.displayName)
            .putString("target_exam", session.targetExam)
            .putInt("daily_goal", session.dailyWordGoal)
            .putString("bio", session.bio)
            .apply()

        _loginError.value = null
        _loginInfo.value = null
        _phoneVerificationId.value = null
        phoneResendToken = null
        _currentUser.value = session
        if (!initialBoot) {
            routeBackStack.clear()
            _currentRoute.value = "home"
        }

        upsertManagedUserFromSession(
            displayName = session.displayName,
            email = session.email,
            phone = session.phoneNumber,
            authMethod = resolvedMethod,
            isAdmin = session.isAdmin,
            dailyGoal = session.dailyWordGoal,
            targetExam = session.targetExam
        )

        startAdminCatalogObservers()

        // Sync ONLY this signed-in account's Firestore data first, then check this Gmail's Google Drive
        viewModelScope.launch {
            _isSyncingCloud.value = true
            val syncRes = firestoreSyncRepository.performFullHybridSync(appDatabase)
            _isSyncingCloud.value = false
            syncRes.onSuccess { summary ->
                _lastCloudSyncAt.value = summary.syncedAt
                prefs.edit().putLong("last_cloud_sync_at", summary.syncedAt).apply()
            }
            googleDriveBackupCoordinator.onUserSignedIn(
                session = session,
                authMethod = resolvedMethod,
                isFreshSignIn = !initialBoot,
                scope = viewModelScope
            )
        }
    }

    fun loginWithEmail(emailInput: String, passwordInput: String, isSignUp: Boolean) {
        val email = emailInput.trim()
        if (email.isBlank() || !email.contains("@")) {
            _loginError.value = "Enter a valid email address"
            return
        }
        if (passwordInput.length < 6) {
            _loginError.value = "Password must be at least 6 characters"
            return
        }
        if (_isAuthLoading.value) return

        viewModelScope.launch {
            _isAuthLoading.value = true
            _loginError.value = null
            _loginInfo.value = null
            val res = if (isSignUp) {
                firebaseAuthManager.signUpWithEmail(email, passwordInput)
            } else {
                firebaseAuthManager.signInWithEmail(email, passwordInput)
            }
            res.onSuccess { fbUser ->
                completeFirebaseSignIn(fbUser, "email")
                _isAuthLoading.value = false
            }.onFailure { err ->
                _isAuthLoading.value = false
                _loginError.value = err.message ?: "Email authentication failed"
            }
        }
    }

    fun sendPasswordReset(emailInput: String) {
        if (_isAuthLoading.value) return
        viewModelScope.launch {
            _isAuthLoading.value = true
            _loginError.value = null
            _loginInfo.value = null
            val res = firebaseAuthManager.sendPasswordReset(emailInput)
            _isAuthLoading.value = false
            res.onSuccess {
                _loginInfo.value = "Password reset link sent to ${emailInput.trim()}"
            }.onFailure { err ->
                _loginError.value = err.message ?: "Failed to send reset link"
            }
        }
    }

    fun requestPhoneOtp(activity: Activity?, phoneInput: String) {
        if (activity == null) {
            _loginError.value = "Unable to launch verification from this context."
            return
        }
        val normalized = firebaseAuthManager.normalizePhoneNumber(phoneInput)
        if (!normalized.startsWith("+") || normalized.count { it.isDigit() } < 8) {
            _loginError.value = "Enter a valid phone number with country code (e.g. +8801XXXXXXXXX)"
            return
        }
        _isAuthLoading.value = true
        _loginError.value = null
        _loginInfo.value = null
        _pendingPhoneNumber.value = normalized

        firebaseAuthManager.startPhoneVerification(
            activity = activity,
            rawPhoneNumber = normalized,
            resendToken = null
        ) { event ->
            handlePhoneVerificationEvent(event)
        }
    }

    fun resendPhoneOtp(activity: Activity?) {
        val phone = _pendingPhoneNumber.value
        if (activity == null || phone.isBlank()) return
        _isAuthLoading.value = true
        _loginError.value = null
        firebaseAuthManager.startPhoneVerification(
            activity = activity,
            rawPhoneNumber = phone,
            resendToken = phoneResendToken
        ) { event ->
            handlePhoneVerificationEvent(event)
        }
    }

    private fun handlePhoneVerificationEvent(event: PhoneVerificationEvent) {
        when (event) {
            is PhoneVerificationEvent.CodeSent -> {
                _isAuthLoading.value = false
                _phoneVerificationId.value = event.verificationId
                phoneResendToken = event.resendToken
                _loginInfo.value = "SMS verification code sent"
            }
            is PhoneVerificationEvent.AutoVerified -> {
                viewModelScope.launch {
                    completeFirebaseSignIn(event.user, "phone")
                    _isAuthLoading.value = false
                }
            }
            is PhoneVerificationEvent.Failed -> {
                _isAuthLoading.value = false
                _loginError.value = event.message
            }
        }
    }

    fun verifyPhoneOtp(code: String) {
        val verId = _phoneVerificationId.value ?: return
        if (_isAuthLoading.value) return
        viewModelScope.launch {
            _isAuthLoading.value = true
            _loginError.value = null
            val res = firebaseAuthManager.verifyPhoneOtp(verId, code)
            res.onSuccess { fbUser ->
                completeFirebaseSignIn(fbUser, "phone")
                _isAuthLoading.value = false
            }.onFailure { err ->
                _isAuthLoading.value = false
                _loginError.value = err.message ?: "OTP verification failed"
            }
        }
    }

    fun resetPhoneVerificationStep() {
        _phoneVerificationId.value = null
        phoneResendToken = null
        _loginError.value = null
        _loginInfo.value = null
    }

    fun loginWithGoogle(activity: Activity?) {
        if (activity == null) {
            _loginError.value = "Google Sign-In requires an active screen."
            return
        }
        if (_isAuthLoading.value) return
        viewModelScope.launch {
            _isAuthLoading.value = true
            _loginError.value = null
            _loginInfo.value = null
            when (val result = firebaseAuthManager.signInWithGoogle(activity)) {
                is GoogleSignInResult.Success -> {
                    completeFirebaseSignIn(result.user, "google")
                    _isAuthLoading.value = false
                }
                is GoogleSignInResult.Cancelled -> {
                    _isAuthLoading.value = false
                }
                is GoogleSignInResult.Error -> {
                    _isAuthLoading.value = false
                    _loginError.value = result.message
                }
            }
        }
    }

    fun skipLoginAsGuest() {
        profilePrefs.edit()
            .putBoolean("auth_has_entered", true)
            .putString("auth_method", "guest")
            .putString("auth_email", "")
            .putString("auth_phone", "")
            .putBoolean("auth_is_admin", false)
            .putString("display_name", "Guest")
            .apply()
        _loginError.value = null
        _loginInfo.value = null
        _phoneVerificationId.value = null
        routeBackStack.clear()
        _currentRoute.value = "home"
        val session = loadSavedUserSession()
        _currentUser.value = session
        startAdminCatalogObservers()
    }

    fun loginWithCredentials(id: String, pass: String) {
        loginWithEmail(id, pass, isSignUp = false)
    }

    fun logout() {
        viewModelScope.launch {
            // Best-effort final cloud push for the outgoing account before clearing local progress
            if (firebaseAuthManager.currentUser != null) {
                try {
                    withTimeoutOrNull(4000L) {
                        firestoreSyncRepository.performFullHybridSync(appDatabase)
                    }
                } catch (_: Exception) {}
            }
            firebaseAuthManager.signOut()
            clearLocalAccountSessionState()
            AdminVisibilityPrefsStore.clearSessionVisibility(getApplication())
            prefs.edit().remove("last_active_user_uid").apply()
            routeBackStack.clear()
            _currentRoute.value = "home"
            _loginError.value = null
            _loginInfo.value = null
            _phoneVerificationId.value = null
            phoneResendToken = null
            _isAdminEmailVerified.value = false
            _currentUser.value = loadSavedUserSession()
            startAdminCatalogObservers()
            _statusMessage.value = "Signed out"
        }
    }

    // Flashcard & Word Actions: Persist status across all screens (Reader, Flashcards, Quiz)
    fun rateWord(wordId: String, status: String) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            // Always persist status to database immediately
            repository.updateWordStatus(wordId, status, uid)
            syncWordByIdInCloud(wordId)
            syncProgressInCloud(uid)

            val currentList = filteredWords.value
            if (currentList.isEmpty() || !currentList.any { it.id == wordId }) return@launch

            val currentIndex = currentWordIndex.value.coerceIn(0, currentList.size - 1)

            val currentActiveStatuses = selectedStatuses.value
            val willLeaveFilter = currentActiveStatuses.isNotEmpty() && !currentActiveStatuses.contains(status)

            val nextCardId = if (currentList.size > 1) {
                if (currentIndex < currentList.size - 1) {
                    currentList[currentIndex + 1].id
                } else {
                    currentList[0].id // wrap around to first card
                }
            } else null

            if (!hasUserExplicitlySetStatus.value) {
                val updatedWords = allWords.value.map { if (it.id == wordId) it.copy(status = status) else it }
                val currentPool = updatedWords.filter { w ->
                    (activeCourseId.value.isBlank() || w.courseId == activeCourseId.value) &&
                    (selectedGroups.value.isEmpty() || selectedGroups.value.contains(w.group))
                }
                val matchingCount = currentPool.count { selectedStatuses.value.contains(it.status) }
                if (matchingCount == 0) {
                    val fallback = computeDefaultStatuses(updatedWords, activeCourseId.value, selectedGroups.value)
                    selectedStatuses.value = fallback
                    currentWordIndex.value = 0
                    return@launch
                }
            }

            if (nextCardId != null) {
                if (willLeaveFilter) {
                    // Since the current card is removed from the filtered list,
                    // the next card naturally slides into currentIndex.
                    val newSize = currentList.size - 1
                    if (currentIndex >= newSize) {
                        currentWordIndex.value = 0
                    } else {
                        currentWordIndex.value = currentIndex
                    }
                } else {
                    // The card remains in the list, advance forward by 1
                    currentWordIndex.value = (currentIndex + 1) % currentList.size
                }
            } else {
                currentWordIndex.value = 0
            }
        }
    }

    fun reportWord(wordId: String, isReported: Boolean = true, reason: String? = null) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.reportWord(wordId, isReported, reason, uid)
            syncWordByIdInCloud(wordId)
            _statusMessage.value = if (isReported) "Word reported. Review it in Control panel." else "Report cleared."
        }
    }

    fun updateWord(word: VocabularyWordEntity) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.updateWord(word, uid)
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.syncSingleWord(word)
            }
            _statusMessage.value = "Word '${word.word}' updated!"
        }
    }

    fun updateCourse(courseId: String, newTitle: String, newDescription: String? = null) {
        viewModelScope.launch {
            repository.updateCourseTitle(courseId, newTitle.trim())
            syncCourseByIdInCloud(courseId)
            _statusMessage.value = "Course updated!"
        }
    }

    fun nextWord() {
        val currentList = filteredWords.value
        if (currentList.isNotEmpty()) {
            if (currentWordIndex.value < currentList.size - 1) {
                currentWordIndex.value += 1
            } else {
                currentWordIndex.value = 0 // loop
            }
        }
    }

    fun previousWord() {
        val currentList = filteredWords.value
        if (currentList.isNotEmpty()) {
            if (currentWordIndex.value > 0) {
                currentWordIndex.value -= 1
            } else {
                currentWordIndex.value = currentList.size - 1
            }
        }
    }

    // Backup & Sync
    fun connectGoogleDriveBackup() {
        val user = _currentUser.value
        googleDriveBackupCoordinator.connectGoogleDrive(
            userId = user?.userId ?: "1235",
            accountEmail = user?.email.orEmpty(),
            scope = viewModelScope,
            showFeedback = { msg -> _statusMessage.value = msg }
        )
    }

    fun dismissGoogleDriveConnectOffer() {
        val email = _currentUser.value?.email.orEmpty()
        googleDriveBackupCoordinator.dismissPostSignInConnectPrompt(email)
    }

    fun disconnectGoogleDriveBackup() {
        googleDriveBackupCoordinator.disconnect { msg -> _statusMessage.value = msg }
    }

    fun setAutoDriveBackupEnabled(enabled: Boolean) {
        googleDriveBackupCoordinator.setAutoBackupEnabled(enabled)
    }

    fun setAutoDriveRestorePromptEnabled(enabled: Boolean) {
        googleDriveBackupCoordinator.setAutoRestorePromptEnabled(enabled)
    }

    fun backupToGoogleDriveNow() {
        val user = _currentUser.value
        googleDriveBackupCoordinator.backupNow(
            userId = user?.userId ?: "1235",
            accountEmail = user?.email.orEmpty(),
            scope = viewModelScope,
            showFeedback = { msg -> _statusMessage.value = msg }
        )
    }

    fun checkGoogleDriveBackupForRestore() {
        googleDriveBackupCoordinator.checkForRestoreManually(
            accountEmail = _currentUser.value?.email.orEmpty(),
            scope = viewModelScope,
            showFeedback = { msg -> _statusMessage.value = msg }
        )
    }

    fun confirmRestoreFromGoogleDrive(selectedDomains: Set<DriveBackupDomain>) {
        val user = _currentUser.value
        val uid = user?.userId ?: "1235"
        googleDriveBackupCoordinator.confirmRestoreSelected(
            selectedDomains = selectedDomains,
            userId = uid,
            accountEmail = user?.email.orEmpty(),
            scope = viewModelScope,
            onAfterRestore = { refreshStateAfterDriveRestore(uid) },
            showFeedback = { msg -> _statusMessage.value = msg }
        )
    }

    fun dismissGoogleDriveRestoreOffer() {
        googleDriveBackupCoordinator.dismissRestoreOffer { msg -> _statusMessage.value = msg }
    }

    fun onGoogleDriveAuthResult(resultCode: Int, data: Intent?) {
        val user = _currentUser.value
        val uid = user?.userId ?: "1235"
        googleDriveBackupCoordinator.onAuthResolutionResult(
            resultCode = resultCode,
            data = data,
            userId = uid,
            accountEmail = user?.email.orEmpty(),
            scope = viewModelScope,
            onAfterRestore = { refreshStateAfterDriveRestore(uid) },
            showFeedback = { msg -> _statusMessage.value = msg }
        )
    }

    fun consumePendingDriveAuthIntent() {
        googleDriveBackupCoordinator.consumePendingAuthIntent()
    }

    private suspend fun refreshStateAfterDriveRestore(uid: String) {
        reloadProfileFromStorage()
        reloadAllPreferences()
        repository.refreshProgressAndSync(uid)
        val courses = repository.allCourses.firstOrNull() ?: emptyList()
        val savedId = coursePrefs.getString("saved_active_course_id", "") ?: ""
        val words = repository.allWords.firstOrNull() ?: emptyList()
        if (courses.isNotEmpty()) {
            val targetCourseId = if (savedId.isNotBlank() && courses.any { it.id == savedId }) {
                savedId
            } else {
                courses.maxByOrNull { c ->
                    val cWords = words.filter { it.courseId == c.id }
                    cWords.count { it.status != "unrated" } * 20 + cWords.size
                }?.id ?: courses.first().id
            }
            selectCourse(targetCourseId)
        }
    }

    fun triggerManualBackup() {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.backupManager.saveBackupFiles(uid)
            result.onSuccess {
                _statusMessage.value = "Backup files successfully updated in: ${repository.backupManager.getBackupPathString()}"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Backup failed"
            }
        }
    }

    fun backupDirectlyToLinkedFolder() {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.backupManager.backupDirectlyToLinkedFolder(uid)
            result.onSuccess { msg ->
                _statusMessage.value = msg
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Drive backup failed"
            }
        }
    }

    fun restoreDirectlyFromLinkedFolder() {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.backupManager.restoreDirectlyFromLinkedFolder(uid)
            result.onSuccess { count ->
                reloadProfileFromStorage()
                reloadAllPreferences()
                _statusMessage.value = "Successfully restored $count items from linked Drive folder!"
                repository.refreshProgressAndSync(uid)
                val courses = repository.allCourses.firstOrNull() ?: emptyList()
                val savedId = coursePrefs.getString("saved_active_course_id", "") ?: ""
                val words = repository.allWords.firstOrNull() ?: emptyList()
                if (courses.isNotEmpty()) {
                    val targetCourseId = if (savedId.isNotBlank() && courses.any { it.id == savedId }) {
                        savedId
                    } else {
                        courses.maxByOrNull { c ->
                            val cWords = words.filter { it.courseId == c.id }
                            cWords.count { it.status != "unrated" } * 20 + cWords.size
                        }?.id ?: courses.first().id
                    }
                    selectCourse(targetCourseId)
                }
            }
        }
    }

    fun refreshWidget() {
        viewModelScope.launch {
            try {
                com.example.widget.DailyVocabWidgetProvider.updateAllWidgets(getApplication())
                _statusMessage.value = "Home screen widget refreshed!"
            } catch (_: Exception) {}
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.backupManager.exportBackupToUri(uri, uid)
            result.onSuccess { msg ->
                _statusMessage.value = "Backup successfully saved to Google Drive / Storage!"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Export failed"
            }
        }
    }

    fun restoreFromUri(uri: Uri) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.backupManager.restoreFromUri(uri, uid)
            result.onSuccess { count ->
                reloadProfileFromStorage()
                reloadAllPreferences()
                _statusMessage.value = "Successfully restored $count items from Google Drive / Storage!"
                repository.refreshProgressAndSync(uid)
                val courses = repository.allCourses.firstOrNull() ?: emptyList()
                val savedId = coursePrefs.getString("saved_active_course_id", "") ?: ""
                val words = repository.allWords.firstOrNull() ?: emptyList()
                if (courses.isNotEmpty()) {
                    val targetCourseId = if (savedId.isNotBlank() && courses.any { it.id == savedId }) {
                        savedId
                    } else {
                        courses.maxByOrNull { c ->
                            val cWords = words.filter { it.courseId == c.id }
                            cWords.count { it.status != "unrated" } * 20 + cWords.size
                        }?.id ?: courses.first().id
                    }
                    selectCourse(targetCourseId)
                }
            }.onFailure { err ->
                _statusMessage.value = "Restore failed: ${err.message}"
            }
        }
    }

    suspend fun getBackupJsonText(): String {
        val uid = _currentUser.value?.userId ?: "1235"
        return repository.backupManager.generateBackupJsonString(uid)
    }

    fun restoreBackupContent(content: String, isJson: Boolean) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.backupManager.restoreFromFileContent(content, isJson, uid)
            result.onSuccess { count ->
                reloadProfileFromStorage()
                reloadAllPreferences()
                _statusMessage.value = "Successfully restored $count items across courses!"
                repository.refreshProgressAndSync(uid)
                val courses = repository.allCourses.firstOrNull() ?: emptyList()
                val savedId = coursePrefs.getString("saved_active_course_id", "") ?: ""
                val words = repository.allWords.firstOrNull() ?: emptyList()
                if (courses.isNotEmpty()) {
                    val targetCourseId = if (savedId.isNotBlank() && courses.any { it.id == savedId }) {
                        savedId
                    } else {
                        courses.maxByOrNull { c ->
                            val cWords = words.filter { it.courseId == c.id }
                            cWords.count { it.status != "unrated" } * 20 + cWords.size
                        }?.id ?: courses.first().id
                    }
                    selectCourse(targetCourseId)
                }
            }.onFailure { err ->
                _statusMessage.value = "Restore failed: ${err.message}"
            }
        }
    }

    // Admin Panel Uploads
    fun importCourseFile(content: String, isJson: Boolean, courseId: String = activeCourseId.value, customTitle: String? = null) {
        viewModelScope.launch {
            if (!customTitle.isNullOrBlank() && courseId.isNotBlank()) {
                repository.updateCourseTitle(courseId, customTitle.trim())
            }
            val uid = _currentUser.value?.userId ?: "1235"
            val result = repository.importCourseFile(content, isJson, courseId, uid)
            result.onSuccess { count ->
                _statusMessage.value = "Imported $count words into course!"
                syncCourseByIdInCloud(courseId)
                syncCloudNow(showToast = false)
            }.onFailure { err ->
                _statusMessage.value = "Import failed: ${err.message}"
            }
        }
    }

    fun importQuestionBankFile(content: String, clearExisting: Boolean = false, bankName: String = "General QB") {
        viewModelScope.launch {
            val result = repository.importQuestionBankFile(content, clearExisting, bankName)
            result.onSuccess { count ->
                _statusMessage.value = "Imported $count Question Bank items for $bankName!"
            }.onFailure { err ->
                _statusMessage.value = "QB import failed: ${err.message}"
            }
        }
    }

    fun updateQuestionStatus(id: String, status: String) {
        viewModelScope.launch {
            repository.updateQuestionStatus(id, status)
            if (firebaseAuthManager.currentUser != null) {
                appDatabase.questionBankDao().getQuestionById(id)?.let { q ->
                    firestoreSyncRepository.syncSingleQuestionProgress(q)
                }
            }
        }
    }

    fun deleteQuestionsByBankName(bankName: String) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val linkedMeta = AdminVisibilityPrefsStore.loadLinksForModule(app, "qb")[bankName]
            if (linkedMeta != null && linkedMeta.catalogId.isNotBlank()) {
                val remote = _adminVisibilityState.value.activeQbFiles.firstOrNull { it.id == linkedMeta.catalogId }
                val fp = remote?.syncFingerprint() ?: linkedMeta.syncedFingerprint
                AdminVisibilityPrefsStore.markCatalogItemDismissed(app, "qb", linkedMeta.catalogId, fp)
                AdminVisibilityPrefsStore.removeCatalogLinkByLocalKey(app, "qb", bankName)
                _catalogLinksVersion.value += 1
            }
            repository.deleteQuestionsByBankName(bankName)
            _statusMessage.value = "Deleted Question Bank: $bankName"
        }
    }

    fun renameBank(oldBankName: String, newBankName: String) {
        viewModelScope.launch {
            repository.renameBank(oldBankName, newBankName)
            _statusMessage.value = "Renamed bank to: $newBankName"
        }
    }

    fun importQuestionBankBytes(bytes: ByteArray, fileName: String, clearExisting: Boolean = false) {
        viewModelScope.launch {
            val result = repository.importQuestionBankFromBytes(bytes, fileName, clearExisting)
            result.onSuccess { count ->
                _statusMessage.value = "Imported $count Question Bank items from $fileName!"
            }.onFailure { err ->
                _statusMessage.value = "QB import failed: ${err.message}"
            }
        }
    }

    fun importQuestionBankFromUrl(
        url: String = qbSyncUrl.value,
        clearExisting: Boolean = false,
        onComplete: ((Result<Int>) -> Unit)? = null
    ) {
        val targetUrl = url.trim()
        if (targetUrl.isBlank()) {
            _statusMessage.value = "Please enter a valid Question Bank link."
            onComplete?.invoke(Result.failure(Exception("Please enter a valid link.")))
            return
        }
        setQbSyncUrl(targetUrl)
        viewModelScope.launch {
            isSyncingQB.value = true
            _statusMessage.value = "Connecting and importing Question Bank from link..."
            val result = repository.importQuestionBankFromUrl(targetUrl, clearExisting)
            isSyncingQB.value = false
            result.onSuccess { count ->
                _statusMessage.value = "Successfully imported $count Question Bank items from link!"
            }.onFailure { err ->
                _statusMessage.value = "QB import failed: ${err.message}"
            }
            onComplete?.invoke(result)
        }
    }

    fun backupQbProgress(onComplete: ((Result<String>) -> Unit)? = null) {
        viewModelScope.launch {
            val result = repository.backupQbProgress()
            result.onSuccess { json ->
                _statusMessage.value = "QB progress backed up to separate file (qb_progress.json)!"
            }.onFailure { err ->
                _statusMessage.value = "QB progress backup failed: ${err.message}"
            }
            onComplete?.invoke(result)
        }
    }

    fun exportQbProgressToUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val json = repository.backupManager.generateQbProgressJsonString()
                val context = getApplication<Application>()
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(json.toByteArray(Charsets.UTF_8))
                }
                _statusMessage.value = "QB progress successfully exported to selected file!"
            } catch (e: Exception) {
                _statusMessage.value = "Failed exporting QB progress: ${e.message}"
            }
        }
    }

    fun restoreQbProgress(jsonContent: String, onComplete: ((Result<Int>) -> Unit)? = null) {
        viewModelScope.launch {
            val result = repository.restoreQbProgress(jsonContent)
            result.onSuccess { matchedCount ->
                _statusMessage.value = "Successfully matched and restored progress for $matchedCount questions!"
            }.onFailure { err ->
                _statusMessage.value = "QB progress restore failed: ${err.message}"
            }
            onComplete?.invoke(result)
        }
    }

    fun restoreQbProgressBytes(bytes: ByteArray, onComplete: ((Result<Int>) -> Unit)? = null) {
        val text = try {
            bytes.toString(Charsets.UTF_8)
        } catch (e: Exception) {
            _statusMessage.value = "Failed to read progress file bytes: ${e.message}"
            onComplete?.invoke(Result.failure(e))
            return
        }
        restoreQbProgress(text, onComplete)
    }

    fun resetToSample() {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.resetAllData(uid)
            _statusMessage.value = "Cleared all locally downloaded data."
        }
    }

    fun addCustomWord(word: VocabularyWordEntity) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.addWord(word, uid)
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.syncSingleWord(word)
                syncProgressInCloud(uid)
            }
            _statusMessage.value = "Word '${word.word}' added!"
        }
    }

    fun deleteWord(id: String) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.deleteWord(id, uid)
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.deleteRemoteWords(listOf(id))
                syncProgressInCloud(uid)
            }
            _statusMessage.value = "Word removed"
        }
    }

    fun deleteWords(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.deleteWords(ids, uid)
            if (firebaseAuthManager.currentUser != null) {
                firestoreSyncRepository.deleteRemoteWords(ids)
                syncProgressInCloud(uid)
            }
            _statusMessage.value = "${ids.size} words deleted"
        }
    }

    fun updateGroupForWords(ids: List<String>, newGroup: String) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.updateGroupForWords(ids, newGroup, uid)
            syncWordsByIdsInCloud(ids)
            _statusMessage.value = "${ids.size} words moved to group '$newGroup'"
        }
    }

    fun moveWordsToCourse(ids: List<String>, newCourseId: String) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.moveWordsToCourse(ids, newCourseId, uid)
            syncWordsByIdsInCloud(ids)
            _statusMessage.value = "${ids.size} words moved to selected course"
        }
    }

    fun updateStatusForWords(ids: List<String>, newStatus: String) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.updateStatusForWords(ids, newStatus, uid)
            syncWordsByIdsInCloud(ids)
            syncProgressInCloud(uid)
            _statusMessage.value = "Status updated for ${ids.size} words"
        }
    }

    fun recordWordQuizAnswer(wordId: String, isCorrect: Boolean) {
        viewModelScope.launch {
            try {
                val uid = _currentUser.value?.userId ?: "1235"
                repository.recordWordQuizAnswer(wordId, isCorrect, uid)
                syncWordByIdInCloud(wordId)
            } catch (_: Exception) {}
        }
    }

    fun deleteQuestionBankItem(id: String) {
        viewModelScope.launch {
            repository.deleteQuestionBankItem(id)
            _statusMessage.value = "Question bank item removed"
        }
    }

    fun updateQuestionBankItem(item: QuestionBankEntity) {
        viewModelScope.launch {
            repository.updateQuestionBankItem(item)
            _statusMessage.value = "Question updated"
        }
    }

    fun renameQuestionBank(oldBankName: String, newBankName: String) {
        val cleanNew = newBankName.trim()
        if (cleanNew.isBlank() || cleanNew == oldBankName) return
        viewModelScope.launch {
            repository.renameBank(oldBankName, cleanNew)
            _statusMessage.value = "Bank renamed to \"$cleanNew\""
        }
    }

    fun clearAllQuestionBank() {
        viewModelScope.launch {
            repository.clearAllQuestionBank()
            _statusMessage.value = "Question bank cleared"
        }
    }

    fun recordQuizCompletion(score: Int, total: Int) {
        viewModelScope.launch {
            val uid = _currentUser.value?.userId ?: "1235"
            repository.recordQuizResult(score, total, uid)
            syncProgressInCloud(uid)
            _statusMessage.value = "Practice completed! Score: $score / $total"
        }
    }

    // =========================================================================
    // OFFLINE BOOK LIBRARY, HYBRID READER & SMART MCQ EXPLANATION SYSTEM
    // =========================================================================

    fun updateEbookPreferences(prefs: EbookReaderPreferences) {
        ebookReaderPreferences.value = prefs
        bookRepository.saveEbookPreferences(prefs)
    }

    fun openBookInReader(
        bookId: String,
        pageNumber: Int? = null,
        highlightQuery: String? = null,
        highlightParagraph: String? = null
    ) {
        val targetBook = allBooks.value.find { it.id == bookId }
        val resolvedPage = (pageNumber ?: targetBook?.lastReadPage ?: 1).coerceAtLeast(1)
        activeBookTarget.value = BookReaderTarget(
            bookId = bookId,
            pageNumber = resolvedPage,
            highlightQuery = highlightQuery,
            highlightParagraph = highlightParagraph
        )
    }

    fun clearActiveBookTarget() {
        activeBookTarget.value = null
    }

    fun refreshDriveBooksList(folderUrlOrId: String = "") {
        refreshAdminCatalogs()
    }

    fun downloadAndAddCatalogBook(item: RemoteCatalogItem) {
        val cid = item.id
        if (cid in downloadingBookFileIds.value) return
        downloadingBookFileIds.value = downloadingBookFileIds.value + cid
        viewModelScope.launch {
            _statusMessage.value = "Downloading '${item.title}' for offline reading..."
            val app = getApplication<Application>()
            AdminVisibilityPrefsStore.clearCatalogItemDismissed(app, "book", item.id)
            val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "book")
            val existingBook = bookRepository.getAllBooksList().firstOrNull { bk ->
                AdminVisibilityFilter.matchesCatalogItem(bk.id, bk.title, bk.sourceRef, links[bk.id], item)
            }
            val res = bookRepository.downloadAndSyncCatalogBook(
                item = item,
                existingBookIdOverride = existingBook?.id
            )
            downloadingBookFileIds.value = downloadingBookFileIds.value - cid
            res.onSuccess { outcome ->
                val book = outcome.book
                AdminVisibilityPrefsStore.saveCatalogLink(
                    context = app,
                    module = "book",
                    localKey = book.id,
                    catalogId = item.id,
                    driveFileId = item.driveFileId,
                    title = item.title,
                    syncedFingerprint = item.syncFingerprint(),
                    syncedContentHash = outcome.contentSha256,
                    syncedAt = System.currentTimeMillis()
                )
                _catalogLinksVersion.value += 1
                _statusMessage.value = "'${book.title}' (${book.totalPages} pages) synced offline!"
            }.onFailure { err ->
                _statusMessage.value = "Book download failed: ${err.message}"
            }
        }
    }

    fun downloadAllCatalogBooks() {
        val list = catalogBooks.value
        if (list.isEmpty()) {
            _statusMessage.value = "No active Admin books available to download."
            return
        }
        viewModelScope.launch {
            isImportingBooks.value = true
            var successCount = 0
            val app = getApplication<Application>()
            val links = AdminVisibilityPrefsStore.loadLinksForModule(app, "book")
            val existingBooks = bookRepository.getAllBooksList()
            list.forEachIndexed { idx, item ->
                if (item.id !in downloadingBookFileIds.value) {
                    downloadingBookFileIds.value = downloadingBookFileIds.value + item.id
                    AdminVisibilityPrefsStore.clearCatalogItemDismissed(app, "book", item.id)
                    bookImportStatusText.value = "Downloading ${idx + 1}/${list.size}: ${item.title}"
                    val existingBook = existingBooks.firstOrNull { bk ->
                        AdminVisibilityFilter.matchesCatalogItem(bk.id, bk.title, bk.sourceRef, links[bk.id], item)
                    }
                    val res = bookRepository.downloadAndSyncCatalogBook(
                        item = item,
                        existingBookIdOverride = existingBook?.id
                    )
                    res.onSuccess { outcome ->
                        val book = outcome.book
                        successCount++
                        AdminVisibilityPrefsStore.saveCatalogLink(
                            context = app,
                            module = "book",
                            localKey = book.id,
                            catalogId = item.id,
                            driveFileId = item.driveFileId,
                            title = item.title,
                            syncedFingerprint = item.syncFingerprint(),
                            syncedContentHash = outcome.contentSha256,
                            syncedAt = System.currentTimeMillis()
                        )
                    }
                    downloadingBookFileIds.value = downloadingBookFileIds.value - item.id
                }
            }
            _catalogLinksVersion.value += 1
            isImportingBooks.value = false
            bookImportStatusText.value = null
            _statusMessage.value = "Synced & indexed $successCount of ${list.size} book(s) offline!"
        }
    }

    fun downloadAndAddDriveBook(item: DiscoveredDriveFile) {
        _statusMessage.value = "Select an active eBook from the Admin catalog."
    }

    fun downloadAllDriveBooks() = downloadAllCatalogBooks()

    fun importBooksFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            isImportingBooks.value = true
            var successCount = 0
            var lastError: String? = null
            uris.forEachIndexed { idx, uri ->
                bookImportStatusText.value = "Importing book ${idx + 1} of ${uris.size}..."
                val res = bookRepository.importBookFromUri(uri, sourceType = "device")
                res.onSuccess { successCount++ }
                    .onFailure { lastError = it.message }
            }
            isImportingBooks.value = false
            bookImportStatusText.value = null
            _statusMessage.value = if (successCount > 0) {
                "Imported & indexed $successCount book(s) offline!"
            } else {
                "Import failed: ${lastError ?: "Unsupported file"}"
            }
        }
    }

    fun importBooksFromFolderUri(treeUri: Uri) {
        viewModelScope.launch {
            isImportingBooks.value = true
            bookImportStatusText.value = "Scanning selected folder..."
            val res = bookRepository.importBooksFromFolderUri(treeUri) { cur, tot, name ->
                bookImportStatusText.value = "Indexing ($cur/$tot): $name"
            }
            isImportingBooks.value = false
            bookImportStatusText.value = null
            res.onSuccess { list ->
                _statusMessage.value = "Imported & indexed ${list.size} book(s) from folder!"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Folder import failed."
            }
        }
    }

    fun reindexBook(bookId: String) {
        viewModelScope.launch {
            isImportingBooks.value = true
            bookImportStatusText.value = "Re-indexing book..."
            val res = bookRepository.reindexBook(bookId)
            isImportingBooks.value = false
            bookImportStatusText.value = null
            res.onSuccess {
                _statusMessage.value = "Re-indexed '${it.title}' (${it.totalPages} pages)"
            }.onFailure { err ->
                _statusMessage.value = "Re-index failed: ${err.message}"
            }
        }
    }

    fun updateBookMetadata(bookId: String, title: String, author: String, subject: String, description: String) {
        viewModelScope.launch {
            bookRepository.updateBookMetadata(bookId, title, author, subject, description)
            _statusMessage.value = "Book profile updated"
        }
    }

    fun updateBookReadingProgress(bookId: String, page: Int) {
        viewModelScope.launch {
            bookRepository.updateReadingProgress(bookId, page)
            if (firebaseAuthManager.currentUser != null) {
                appDatabase.bookDao().getBookById(bookId)?.let { book ->
                    firestoreSyncRepository.syncBookReadingProgress(book.id, book.title, page, book.totalPages)
                }
            }
        }
    }

    fun toggleBookBookmark(bookId: String, pageNumber: Int, title: String, snippet: String) {
        viewModelScope.launch {
            val added = bookRepository.toggleBookmark(bookId, pageNumber, title, snippet)
            _statusMessage.value = if (added) "Bookmarked Page $pageNumber" else "Bookmark removed"
        }
    }

    fun deleteBookBookmark(id: String) {
        viewModelScope.launch {
            bookRepository.deleteBookmarkById(id)
        }
    }

    fun addBookHighlight(bookId: String, pageNumber: Int, selectedText: String, colorHex: String) {
        viewModelScope.launch {
            bookRepository.addHighlight(bookId, pageNumber, selectedText, colorHex)
            _statusMessage.value = "Highlight saved"
        }
    }

    fun deleteBookHighlight(id: String) {
        viewModelScope.launch {
            bookRepository.deleteHighlightById(id)
        }
    }

    fun saveBookNote(
        bookId: String,
        pageNumber: Int,
        noteText: String,
        selectedText: String = "",
        highlightId: String? = null,
        existingId: String? = null
    ) {
        viewModelScope.launch {
            bookRepository.saveNote(bookId, pageNumber, noteText, selectedText, highlightId, existingId)
            _statusMessage.value = "Note saved"
        }
    }

    fun deleteBookNote(id: String) {
        viewModelScope.launch {
            bookRepository.deleteNoteById(id)
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val linkedMeta = AdminVisibilityPrefsStore.loadLinksForModule(app, "book")[book.id]
            if (linkedMeta != null && linkedMeta.catalogId.isNotBlank()) {
                val remote = _adminVisibilityState.value.activeBooks.firstOrNull { it.id == linkedMeta.catalogId }
                val fp = remote?.syncFingerprint() ?: linkedMeta.syncedFingerprint
                AdminVisibilityPrefsStore.markCatalogItemDismissed(app, "book", linkedMeta.catalogId, fp)
                AdminVisibilityPrefsStore.removeCatalogLinkByLocalKey(app, "book", book.id)
                _catalogLinksVersion.value += 1
            }
            bookRepository.deleteBook(book)
            _statusMessage.value = "Removed '${book.title}' from offline library"
        }
    }

    suspend fun searchInsideBook(bookId: String, query: String): List<BookPassageMatch> {
        return bookRepository.searchInsideBook(bookId, query)
    }

    suspend fun findBookPassagesForQuestion(questionItem: QuizQuestionItem): List<BookPassageMatch> {
        return bookRepository.searchForMcqPassages(questionItem, maxResults = 3)
    }

    // ---------------------------------------------------------
    // Exam Management (Excel / CSV / Google Drive)
    // ---------------------------------------------------------
    fun observeQuestionsForExam(examId: String): Flow<List<ExamQuestionEntity>> =
        repository.getQuestionsForExam(examId)

    suspend fun loadQuestionsForExam(examId: String): List<ExamQuestionEntity> =
        repository.getQuestionsForExamList(examId)

    fun importExamsFromBytes(bytes: ByteArray, fileName: String, replaceExisting: Boolean = false) {
        if (_isImportingExams.value) return
        viewModelScope.launch {
            _isImportingExams.value = true
            val result = repository.importExamsFromBytes(bytes, fileName, replaceExisting)
            _isImportingExams.value = false
            result.onSuccess { summary ->
                val examCount = summary.exams.size
                val qCount = summary.totalQuestions
                val skippedNote = if (summary.skippedRows > 0) " (${summary.skippedRows} rows skipped)" else ""
                _statusMessage.value = "Imported $examCount exam${if (examCount == 1) "" else "s"} with $qCount questions$skippedNote."
            }.onFailure { err ->
                _statusMessage.value = "Exam import failed: ${err.localizedMessage ?: "Unsupported file format."}"
            }
        }
    }

    fun importExamsFromUrl(inputUrl: String, replaceExisting: Boolean = false) {
        if (_isImportingExams.value) return
        val trimmed = inputUrl.trim()
        if (trimmed.isBlank()) {
            _statusMessage.value = "Please enter a valid Google Drive or Excel file link."
            return
        }
        prefs.edit().putString("exam_sync_url", trimmed).apply()
        _examSyncUrl.value = trimmed
        viewModelScope.launch {
            _isImportingExams.value = true
            val result = repository.importExamsFromUrl(trimmed, replaceExisting)
            _isImportingExams.value = false
            result.onSuccess { summary ->
                val examCount = summary.exams.size
                val qCount = summary.totalQuestions
                _statusMessage.value = "Synced $examCount exam${if (examCount == 1) "" else "s"} ($qCount questions) from link."
            }.onFailure { err ->
                _statusMessage.value = "Exam sync failed: ${err.localizedMessage ?: "Unable to read link."}"
            }
        }
    }

    fun deleteExam(examId: String) {
        viewModelScope.launch {
            repository.deleteExam(examId)
            _statusMessage.value = "Exam deleted."
        }
    }

    fun deleteExamCourse(courseId: String) {
        viewModelScope.launch {
            repository.deleteExamCourse(courseId)
            _statusMessage.value = "Exam course deleted."
        }
    }

    fun enrollCatalogExamCourse(item: RemoteExamCourseItem) {
        val eid = item.id
        if (eid in enrollingExamCourseIds.value) return
        enrollingExamCourseIds.value = enrollingExamCourseIds.value + eid
        viewModelScope.launch {
            val app = getApplication<Application>()
            val existingLinks = AdminVisibilityPrefsStore.loadLinksForModule(app, "exam_course")
            val existingCourse = repository.getAllExamCoursesList().firstOrNull { local ->
                AdminVisibilityFilter.matchesExamCourse(local, existingLinks[local.id], item)
            }
            val linkMeta = existingCourse?.let { existingLinks[it.id] }
            val currentFp = item.syncFingerprint()
            val hasLocalExams = existingCourse != null && repository.getExamsByCourseIdList(existingCourse.id).isNotEmpty()
            val isFreshUpToDate = linkMeta != null && linkMeta.syncedFingerprint == currentFp && hasLocalExams

            if (existingCourse != null && isFreshUpToDate) {
                val targetEnrolled = !existingCourse.isEnrolled
                val updated = repository.setExamCourseEnrolled(existingCourse.id, targetEnrolled)
                enrollingExamCourseIds.value = enrollingExamCourseIds.value - eid
                if (updated != null) {
                    AdminVisibilityPrefsStore.saveCatalogLink(
                        context = app,
                        module = "exam_course",
                        localKey = updated.id,
                        catalogId = item.id,
                        driveFileId = item.driveFileId,
                        title = item.title,
                        syncedFingerprint = currentFp,
                        syncedContentHash = linkMeta?.syncedContentHash,
                        syncedAt = System.currentTimeMillis()
                    )
                    _catalogLinksVersion.value += 1
                    firestoreSyncRepository.syncExamEnrollment(updated)
                    _statusMessage.value = if (updated.isEnrolled) {
                        "Enrolled in ${updated.title}."
                    } else {
                        "Unenrolled from ${updated.title}."
                    }
                }
                return@launch
            }

            val nextEnroll = if (existingCourse != null) !existingCourse.isEnrolled else true
            _isImportingExams.value = true
            _statusMessage.value = if (nextEnroll) "Syncing & enrolling in '${item.title}'..." else "Updating '${item.title}'..."
            val result = repository.syncCatalogExamCourseItem(
                item = item,
                enroll = nextEnroll,
                existingCourseIdOverride = existingCourse?.id
            )
            _isImportingExams.value = false
            enrollingExamCourseIds.value = enrollingExamCourseIds.value - eid
            result.onSuccess { outcome ->
                val summary = outcome.result
                val targetCourses = summary.courses.filter { c ->
                    summary.courses.size == 1 || AdminVisibilityFilter.matchesExamCourse(c, null, item)
                }.ifEmpty { summary.courses.take(1) }
                targetCourses.forEach { course ->
                    AdminVisibilityPrefsStore.saveCatalogLink(
                        context = app,
                        module = "exam_course",
                        localKey = course.id,
                        catalogId = item.id,
                        driveFileId = item.driveFileId,
                        title = item.title,
                        syncedFingerprint = currentFp,
                        syncedContentHash = outcome.contentSha256,
                        syncedAt = System.currentTimeMillis()
                    )
                    firestoreSyncRepository.syncExamEnrollment(course)
                }
                _catalogLinksVersion.value += 1
                val targetCourseIds = targetCourses.map { it.id }.toSet()
                val examCount = summary.exams.count { it.exam.courseId in targetCourseIds }
                _statusMessage.value = when {
                    !nextEnroll -> "Unenrolled from '${item.title}'."
                    examCount > 0 -> "Enrolled in '${item.title}' ($examCount exams ready)!"
                    else -> "Enrolled in '${item.title}'!"
                }
            }.onFailure { err ->
                _statusMessage.value = "Failed to enroll in '${item.title}': ${err.message}"
            }
        }
    }

    fun toggleExamCourseEnrollment(courseId: String, enrolled: Boolean) {
        viewModelScope.launch {
            val updated = repository.setExamCourseEnrolled(courseId, enrolled)
            if (updated != null) {
                firestoreSyncRepository.syncExamEnrollment(updated)
                _statusMessage.value = if (enrolled) {
                    "Enrolled in ${updated.title}."
                } else {
                    "Unenrolled from ${updated.title}."
                }
            }
        }
    }

    fun updateExamStatus(examId: String, newStatus: String) {
        viewModelScope.launch {
            repository.updateExamStatus(examId, newStatus)
            _statusMessage.value = "Exam moved to $newStatus."
        }
    }

    fun clearAllExams() {
        viewModelScope.launch {
            repository.clearAllExams()
            _statusMessage.value = "All exams cleared."
        }
    }

    fun recordExamAttempt(exam: ExamEntity, attempt: ExamAttemptEntity) {
        viewModelScope.launch {
            val user = _currentUser.value
            val participantName = user?.displayName?.takeIf { it.isNotBlank() && it != "Guest" }
                ?: user?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "You"
            val enriched = attempt.copy(
                examCourseId = exam.courseId,
                participantUid = firebaseAuthManager.currentUser?.uid ?: user?.userId ?: "local_user",
                participantName = participantName
            )
            repository.recordExamAttempt(enriched)
            val courseAttempts = repository.getAttemptsForCourseList(exam.courseId)
            firestoreSyncRepository.syncExamAttemptAndLeaderboard(
                exam = exam,
                attempt = enriched,
                participantName = participantName,
                courseAttemptsForUser = courseAttempts
            )
        }
    }

    suspend fun loadExamLeaderboard(exam: ExamEntity): Pair<List<ExamLeaderboardEntry>, String?> {
        val currentUid = firebaseAuthManager.currentUser?.uid ?: _currentUser.value?.userId ?: "local_user"
        val currentName = _currentUser.value?.displayName?.takeIf { it.isNotBlank() && it != "Guest" }
            ?: _currentUser.value?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "You"

        val localRunning = allExamAttempts.value
            .filter { it.examId == exam.id && it.isRunningAttempt }
            .minByOrNull { it.attemptedAt }

        val cloudResult = firestoreSyncRepository.fetchExamLeaderboard(exam.id)
        val cloudEntries = cloudResult.getOrNull().orEmpty()
        val note = when {
            firebaseAuthManager.currentUser == null -> "Sign in with Google/Email to compare live rankings with other participants."
            cloudResult.isFailure -> "Showing local ranking (${FirestoreErrorHandler.toUserFriendlyMessage(cloudResult.exceptionOrNull()!!, "Cloud leaderboard unavailable")})."
            else -> null
        }

        val merged = cloudEntries.toMutableList()
        if (localRunning != null && merged.none { it.isCurrentUser || it.userId == currentUid }) {
            merged.add(
                ExamLeaderboardEntry(
                    userId = currentUid,
                    examId = exam.id,
                    examCourseId = exam.courseId,
                    participantName = localRunning.participantName.ifBlank { currentName },
                    obtainedMarks = localRunning.obtainedMarks,
                    totalMarks = localRunning.totalMarks,
                    correctCount = localRunning.correctCount,
                    wrongCount = localRunning.wrongCount,
                    skippedCount = localRunning.skippedCount,
                    durationSecondsUsed = localRunning.durationSecondsUsed,
                    passed = localRunning.passed,
                    attemptedAt = localRunning.attemptedAt,
                    isCurrentUser = true
                )
            )
        }

        val sorted = merged.sortedWith(
            compareByDescending<ExamLeaderboardEntry> { it.obtainedMarks }
                .thenBy { it.durationSecondsUsed }
                .thenByDescending { it.correctCount }
        )
        return sorted to note
    }

    suspend fun loadCourseLeaderboard(courseId: String): Pair<List<ExamCourseLeaderboardEntry>, String?> {
        val currentUid = firebaseAuthManager.currentUser?.uid ?: _currentUser.value?.userId ?: "local_user"
        val currentName = _currentUser.value?.displayName?.takeIf { it.isNotBlank() && it != "Guest" }
            ?: _currentUser.value?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "You"

        val courseAttempts = repository.getAttemptsForCourseList(courseId)
        val bestPerExam = courseAttempts
            .groupBy { it.examId }
            .values
            .mapNotNull { list ->
                list.filter { it.isRunningAttempt }.minByOrNull { it.attemptedAt }
                    ?: list.maxByOrNull { it.obtainedMarks }
            }

        val cloudResult = firestoreSyncRepository.fetchCourseLeaderboard(courseId)
        val cloudEntries = cloudResult.getOrNull().orEmpty()
        val note = when {
            firebaseAuthManager.currentUser == null -> "Sign in with Google/Email to view shared batch rankings."
            cloudResult.isFailure -> "Showing local ranking (${FirestoreErrorHandler.toUserFriendlyMessage(cloudResult.exceptionOrNull()!!, "Cloud leaderboard unavailable")})."
            else -> null
        }

        val merged = cloudEntries.toMutableList()
        if (bestPerExam.isNotEmpty() && merged.none { it.isCurrentUser || it.userId == currentUid }) {
            val totalObtained = bestPerExam.sumOf { it.obtainedMarks }
            val totalPossible = bestPerExam.sumOf { it.totalMarks }
            val totalAns = bestPerExam.sumOf { it.answeredCount }
            val totalCor = bestPerExam.sumOf { it.correctCount }
            val totalTime = bestPerExam.sumOf { it.durationSecondsUsed }
            merged.add(
                ExamCourseLeaderboardEntry(
                    rank = 0,
                    userId = currentUid,
                    participantName = currentName,
                    totalObtainedMarks = totalObtained,
                    totalPossibleMarks = totalPossible,
                    examsParticipated = bestPerExam.size,
                    avgAccuracyPercent = if (totalAns > 0) (totalCor * 100 / totalAns) else 0,
                    totalDurationSeconds = totalTime,
                    isCurrentUser = true
                )
            )
        }

        val sorted = merged.sortedWith(
            compareByDescending<ExamCourseLeaderboardEntry> { it.totalObtainedMarks }
                .thenByDescending { it.avgAccuracyPercent }
                .thenBy { it.totalDurationSeconds }
        ).mapIndexed { idx, item -> item.copy(rank = idx + 1) }

        return sorted to note
    }
}
