package com.example.data.backup

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.data.model.UserSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates automatic Google Drive backup ("Memorizer Backup" visible folder with
 * separate domain JSON files) and confirmation-based auto-restore lifecycle.
 *
 * Keeps OAuth2 access tokens strictly in memory for the duration of each request.
 */
class GoogleDriveBackupCoordinator(
    private val context: Context,
    private val database: AppDatabase,
    private val backupManager: BackupManager,
    private val driveClient: GoogleDriveBackupClient = GoogleDriveBackupClient()
) {
    private val splitHelper = SplitDomainBackupHelper(context, database, backupManager)

    private sealed class PendingDriveAction {
        data object ConnectAndCheckRestore : PendingDriveAction()
        data object BackupNow : PendingDriveAction()
        data object CheckRestoreManual : PendingDriveAction()
        data class RestoreDomains(val domains: Set<DriveBackupDomain>) : PendingDriveAction()
    }

    private var pendingAction: PendingDriveAction? = null
    private var autoBackupJob: Job? = null

    private val _uiState = MutableStateFlow(loadInitialUiState())
    val uiState: StateFlow<GoogleDriveBackupUiState> = _uiState.asStateFlow()

    private val _pendingAuthIntent = MutableStateFlow<PendingIntent?>(null)
    val pendingAuthIntent: StateFlow<PendingIntent?> = _pendingAuthIntent.asStateFlow()

    companion object {
        private const val TAG = "GDriveBackupCoord"
        private const val AUTO_BACKUP_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val AUTO_BACKUP_DEBOUNCE_MS = 5_000L
        private const val APP_DATA_FOLDER_SENTINEL = "__appdata__"
    }

    private fun loadInitialUiState(): GoogleDriveBackupUiState {
        return GoogleDriveBackupUiState(
            isConnected = GoogleDriveBackupPreferences.isConnected(context),
            accountEmail = GoogleDriveBackupPreferences.getAccountEmail(context),
            folderName = GoogleDriveBackupClient.BACKUP_FOLDER_NAME,
            autoBackupEnabled = GoogleDriveBackupPreferences.isAutoBackupEnabled(context),
            autoRestorePromptEnabled = GoogleDriveBackupPreferences.isAutoRestorePromptEnabled(context),
            lastBackupAt = GoogleDriveBackupPreferences.getLastBackupAt(context),
            lastSavedFileCount = GoogleDriveBackupPreferences.getLastSavedFileCount(context)
        )
    }

    fun consumePendingAuthIntent() {
        _pendingAuthIntent.value = null
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        GoogleDriveBackupPreferences.setAutoBackupEnabled(context, enabled)
        _uiState.update { it.copy(autoBackupEnabled = enabled) }
    }

    fun setAutoRestorePromptEnabled(enabled: Boolean) {
        GoogleDriveBackupPreferences.setAutoRestorePromptEnabled(context, enabled)
        _uiState.update { it.copy(autoRestorePromptEnabled = enabled) }
    }

    fun dismissPostSignInConnectPrompt(accountEmail: String) {
        GoogleDriveBackupPreferences.markConnectPromptDismissedFor(context, accountEmail)
        _uiState.update { it.copy(showPostSignInConnectPrompt = false) }
    }

    fun disconnect(showFeedback: (String) -> Unit) {
        GoogleDriveBackupPreferences.setConnected(context, false)
        _uiState.update {
            it.copy(
                isConnected = false,
                pendingRestoreOffer = null,
                showPostSignInConnectPrompt = false,
                lastError = null
            )
        }
        showFeedback("Google Drive auto-backup disconnected. Your files in Drive remain safe.")
    }

    fun onUserSignedOut() {
        autoBackupJob?.cancel()
        autoBackupJob = null
        GoogleDriveBackupPreferences.clearOnSignOut(context)
        pendingAction = null
        _pendingAuthIntent.value = null
        _uiState.value = loadInitialUiState()
    }

    /**
     * Marks personal data as changed and silently schedules a debounced upload to Google Drive
     * when the user has Drive connected and auto-backup enabled.
     */
    fun scheduleAutoBackupIfConnected(
        userId: String,
        accountEmail: String,
        scope: CoroutineScope
    ) {
        _uiState.update { it.copy(hasUnsavedChanges = true) }
        if (!GoogleDriveBackupPreferences.isConnected(context) ||
            !GoogleDriveBackupPreferences.isAutoBackupEnabled(context) ||
            accountEmail.isBlank()
        ) {
            return
        }
        autoBackupJob?.cancel()
        autoBackupJob = scope.launch(Dispatchers.IO) {
            delay(AUTO_BACKUP_DEBOUNCE_MS)
            if (_uiState.value.isBackingUp || _uiState.value.isRestoring) return@launch
            when (val auth = driveClient.authorizeDrive(context, accountEmail)) {
                is DriveAuthOutcome.Authorized -> {
                    performBackupWithToken(
                        accessToken = auth.accessToken,
                        userId = userId,
                        accountEmail = accountEmail,
                        showFeedback = {}
                    )
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    _uiState.update {
                        it.copy(lastError = "Google Drive permission needed to auto-save.")
                    }
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(lastError = auth.message) }
                }
            }
        }
    }

    /**
     * Called right after Firebase sign-in or app launch while signed in.
     * - If Drive is already authorized silently: checks for a newer backup to offer restore confirmation,
     *   or runs an opportunistic daily auto-backup if local data exists and >24h have elapsed.
     * - If Drive is not yet authorized on a fresh Google sign-in: displays a clean one-time offer sheet
     *   so the user can connect Google Drive with one tap (never creating/picking folders manually).
     */
    fun onUserSignedIn(
        session: UserSession,
        authMethod: String,
        isFreshSignIn: Boolean,
        scope: CoroutineScope
    ) {
        if (session.isGuest) return
        val email = session.email.orEmpty()
        val previousDriveEmail = GoogleDriveBackupPreferences.getAccountEmail(context)
        if (previousDriveEmail.isNotBlank() && !previousDriveEmail.equals(email, ignoreCase = true)) {
            GoogleDriveBackupPreferences.clearOnSignOut(context)
            _uiState.value = loadInitialUiState()
        }

        scope.launch(Dispatchers.IO) {
            when (val auth = driveClient.authorizeDrive(context, email)) {
                is DriveAuthOutcome.Authorized -> {
                    GoogleDriveBackupPreferences.setConnected(context, true, email.ifBlank { null })
                    _uiState.update {
                        it.copy(
                            isConnected = true,
                            accountEmail = email.ifBlank { it.accountEmail },
                            lastError = null
                        )
                    }

                    val autoRestoreEnabled = GoogleDriveBackupPreferences.isAutoRestorePromptEnabled(context)
                    var restoreOffered = false
                    if (autoRestoreEnabled) {
                        restoreOffered = checkManifestAndOfferIfEligible(
                            accessToken = auth.accessToken,
                            userInitiated = false
                        )
                    }

                    // Only run opportunistic daily auto-backup on returning sessions (never on a fresh sign-in)
                    if (!isFreshSignIn && !restoreOffered && GoogleDriveBackupPreferences.isAutoBackupEnabled(context)) {
                        val lastAt = GoogleDriveBackupPreferences.getLastBackupAt(context)
                        val elapsed = System.currentTimeMillis() - lastAt
                        if ((lastAt == 0L || elapsed >= AUTO_BACKUP_INTERVAL_MS) && splitHelper.hasMeaningfulLocalData()) {
                            performBackupWithToken(
                                accessToken = auth.accessToken,
                                userId = session.userId,
                                accountEmail = email,
                                showFeedback = {}
                            )
                        }
                    }
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    val alreadyConnectedFlag = GoogleDriveBackupPreferences.isConnected(context)
                    if (isFreshSignIn &&
                        authMethod.equals("google", ignoreCase = true) &&
                        !alreadyConnectedFlag &&
                        !GoogleDriveBackupPreferences.hasDismissedConnectPromptFor(context, email)
                    ) {
                        _uiState.update {
                            it.copy(
                                accountEmail = email.ifBlank { it.accountEmail },
                                showPostSignInConnectPrompt = true
                            )
                        }
                    }
                }
                is DriveAuthOutcome.Error -> {
                    Log.d(TAG, "Silent Drive check skipped: ${auth.message}")
                }
            }
        }
    }

    /**
     * Initiates Google Drive OAuth2 authorization (`drive.file`).
     * Once granted, automatically checks for an existing `Memorizer Backup` folder to offer restore,
     * or creates the folder & uploads the first split backup if none exists yet!
     */
    fun connectGoogleDrive(
        userId: String,
        accountEmail: String,
        scope: CoroutineScope,
        showFeedback: (String) -> Unit
    ) {
        _uiState.update { it.copy(showPostSignInConnectPrompt = false, lastError = null) }
        scope.launch(Dispatchers.IO) {
            when (val auth = driveClient.authorizeDrive(context, accountEmail)) {
                is DriveAuthOutcome.Authorized -> {
                    handleAuthorizedConnection(auth.accessToken, userId, accountEmail, showFeedback)
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    pendingAction = PendingDriveAction.ConnectAndCheckRestore
                    _pendingAuthIntent.value = auth.pendingIntent
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(lastError = auth.message) }
                    showFeedback(auth.message)
                }
            }
        }
    }

    /**
     * Uploads all 4 separate domain files + `backup_manifest.json` into visible `Memorizer Backup` folder.
     */
    fun backupNow(
        userId: String,
        accountEmail: String,
        scope: CoroutineScope,
        showFeedback: (String) -> Unit
    ) {
        if (_uiState.value.isBackingUp || _uiState.value.isRestoring) return
        _uiState.update { it.copy(lastError = null) }
        scope.launch(Dispatchers.IO) {
            when (val auth = driveClient.authorizeDrive(context, accountEmail)) {
                is DriveAuthOutcome.Authorized -> {
                    GoogleDriveBackupPreferences.setConnected(context, true, accountEmail.ifBlank { null })
                    _uiState.update {
                        it.copy(
                            isConnected = true,
                            accountEmail = accountEmail.ifBlank { it.accountEmail }
                        )
                    }
                    performBackupWithToken(auth.accessToken, userId, accountEmail, showFeedback)
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    pendingAction = PendingDriveAction.BackupNow
                    _pendingAuthIntent.value = auth.pendingIntent
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(lastError = auth.message) }
                    showFeedback(auth.message)
                }
            }
        }
    }

    /**
     * Manually checks `Memorizer Backup` in Google Drive and opens the confirmation bottom sheet
     * (even if the user previously dismissed an automatic prompt).
     */
    fun checkForRestoreManually(
        accountEmail: String,
        scope: CoroutineScope,
        showFeedback: (String) -> Unit
    ) {
        if (_uiState.value.isCheckingRestore || _uiState.value.isRestoring) return
        _uiState.update { it.copy(isCheckingRestore = true, lastError = null) }
        scope.launch(Dispatchers.IO) {
            when (val auth = driveClient.authorizeDrive(context, accountEmail)) {
                is DriveAuthOutcome.Authorized -> {
                    GoogleDriveBackupPreferences.setConnected(context, true, accountEmail.ifBlank { null })
                    _uiState.update {
                        it.copy(
                            isConnected = true,
                            accountEmail = accountEmail.ifBlank { it.accountEmail }
                        )
                    }
                    val offered = checkManifestAndOfferIfEligible(
                        accessToken = auth.accessToken,
                        userInitiated = true,
                        onUserFacingError = showFeedback
                    )
                    _uiState.update { it.copy(isCheckingRestore = false) }
                    if (!offered && _uiState.value.lastError == null) {
                        showFeedback("No backup found in Google Drive / ${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}.")
                    }
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    _uiState.update { it.copy(isCheckingRestore = false) }
                    pendingAction = PendingDriveAction.CheckRestoreManual
                    _pendingAuthIntent.value = auth.pendingIntent
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(isCheckingRestore = false, lastError = auth.message) }
                    showFeedback(auth.message)
                }
            }
        }
    }

    /**
     * Restores ONLY the user-selected separate domain files after they confirm in the bottom sheet.
     */
    fun confirmRestoreSelected(
        selectedDomains: Set<DriveBackupDomain>,
        userId: String,
        accountEmail: String = "",
        scope: CoroutineScope,
        onAfterRestore: suspend () -> Unit,
        showFeedback: (String) -> Unit
    ) {
        val manifest = _uiState.value.pendingRestoreOffer ?: return
        if (selectedDomains.isEmpty() || _uiState.value.isRestoring) return

        _uiState.update { it.copy(isRestoring = true, lastError = null) }
        scope.launch(Dispatchers.IO) {
            when (val auth = driveClient.authorizeDrive(context, accountEmail.ifBlank { _uiState.value.accountEmail })) {
                is DriveAuthOutcome.Authorized -> {
                    performRestoreWithToken(
                        accessToken = auth.accessToken,
                        manifest = manifest,
                        selectedDomains = selectedDomains,
                        userId = userId,
                        onAfterRestore = onAfterRestore,
                        showFeedback = showFeedback
                    )
                }
                is DriveAuthOutcome.NeedsResolution -> {
                    _uiState.update { it.copy(isRestoring = false) }
                    pendingAction = PendingDriveAction.RestoreDomains(selectedDomains)
                    _pendingAuthIntent.value = auth.pendingIntent
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(isRestoring = false, lastError = auth.message) }
                    showFeedback(auth.message)
                }
            }
        }
    }

    fun dismissRestoreOffer(showFeedback: (String) -> Unit) {
        val offer = _uiState.value.pendingRestoreOffer
        if (offer != null && offer.timestamp > 0L) {
            GoogleDriveBackupPreferences.setLastDismissedManifestTimestamp(context, offer.timestamp)
        }
        _uiState.update { it.copy(pendingRestoreOffer = null) }
        showFeedback("Skipped for now. You can restore anytime from Settings → Backup.")
    }

    /**
     * Receives the ActivityResult from Play Services AuthorizationClient consent UI,
     * extracts the short-lived in-memory access token, and continues the pending Drive action.
     */
    fun onAuthResolutionResult(
        resultCode: Int,
        data: Intent?,
        userId: String,
        accountEmail: String,
        scope: CoroutineScope,
        onAfterRestore: suspend () -> Unit,
        showFeedback: (String) -> Unit
    ) {
        _pendingAuthIntent.value = null
        val action = pendingAction
        pendingAction = null

        if (resultCode != Activity.RESULT_OK) {
            showFeedback("Google Drive access was cancelled. You can connect anytime in Settings → Backup.")
            return
        }

        val tokenResult = driveClient.extractTokenFromIntent(context, data)
        val accessToken = tokenResult.getOrNull()
        if (accessToken.isNullOrBlank()) {
            val msg = tokenResult.exceptionOrNull()?.message ?: "Google Drive authorization was not completed."
            _uiState.update { it.copy(lastError = msg) }
            showFeedback(msg)
            return
        }

        GoogleDriveBackupPreferences.setConnected(context, true, accountEmail.ifBlank { null })
        _uiState.update {
            it.copy(
                isConnected = true,
                accountEmail = accountEmail.ifBlank { it.accountEmail },
                lastError = null
            )
        }

        scope.launch(Dispatchers.IO) {
            when (action) {
                is PendingDriveAction.ConnectAndCheckRestore, null -> {
                    handleAuthorizedConnection(accessToken, userId, accountEmail, showFeedback)
                }
                is PendingDriveAction.BackupNow -> {
                    performBackupWithToken(accessToken, userId, accountEmail, showFeedback)
                }
                is PendingDriveAction.CheckRestoreManual -> {
                    _uiState.update { it.copy(isCheckingRestore = true) }
                    val offered = checkManifestAndOfferIfEligible(
                        accessToken = accessToken,
                        userInitiated = true,
                        onUserFacingError = showFeedback
                    )
                    _uiState.update { it.copy(isCheckingRestore = false) }
                    if (!offered && _uiState.value.lastError == null) {
                        showFeedback("No backup found in Google Drive / ${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}.")
                    }
                }
                is PendingDriveAction.RestoreDomains -> {
                    val manifest = _uiState.value.pendingRestoreOffer
                    if (manifest != null) {
                        _uiState.update { it.copy(isRestoring = true) }
                        performRestoreWithToken(
                            accessToken = accessToken,
                            manifest = manifest,
                            selectedDomains = action.domains,
                            userId = userId,
                            onAfterRestore = onAfterRestore,
                            showFeedback = showFeedback
                        )
                    }
                }
            }
        }
    }

    private suspend fun handleAuthorizedConnection(
        accessToken: String,
        userId: String,
        accountEmail: String,
        showFeedback: (String) -> Unit
    ) {
        GoogleDriveBackupPreferences.setConnected(context, true, accountEmail.ifBlank { null })
        _uiState.update {
            it.copy(
                isConnected = true,
                accountEmail = accountEmail.ifBlank { it.accountEmail },
                lastError = null,
                isCheckingRestore = true
            )
        }

        val offered = checkManifestAndOfferIfEligible(
            accessToken = accessToken,
            userInitiated = true,
            onUserFacingError = showFeedback
        )
        _uiState.update { it.copy(isCheckingRestore = false) }

        if (offered) {
            showFeedback("Google Drive connected! Existing backup found.")
        } else if (_uiState.value.lastError == null) {
            // No existing backup found in Drive — automatically create "Memorizer Backup" and upload initial backup!
            if (splitHelper.hasMeaningfulLocalData()) {
                performBackupWithToken(accessToken, userId, accountEmail, showFeedback)
            } else {
                // Still create the visible folder so user sees it immediately in Google Drive
                val folderRes = driveClient.findOrCreateBackupFolder(
                    accessToken,
                    GoogleDriveBackupPreferences.getCachedFolderId(context)
                )
                folderRes.onSuccess { folderId ->
                    GoogleDriveBackupPreferences.setCachedFolderId(context, folderId)
                    showFeedback("Google Drive connected! Folder \"${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}\" is ready.")
                }.onFailure { err ->
                    val msg = err.message ?: "Failed to create Google Drive folder."
                    _uiState.update { it.copy(lastError = msg) }
                    showFeedback(msg)
                }
            }
        }
    }

    private suspend fun performBackupWithToken(
        accessToken: String,
        userId: String,
        accountEmail: String,
        showFeedback: (String) -> Unit
    ) {
        _uiState.update { it.copy(isBackingUp = true, lastError = null) }
        try {
            val cachedFolderId = GoogleDriveBackupPreferences.getCachedFolderId(context)
            val folderRes = driveClient.findOrCreateBackupFolder(accessToken, cachedFolderId)
            val folderId = folderRes.getOrNull()
            if (folderId.isNullOrBlank()) {
                val msg = folderRes.exceptionOrNull()?.message ?: "Could not access Google Drive folder."
                _uiState.update { it.copy(isBackingUp = false, lastError = msg) }
                showFeedback(msg)
                return
            }
            GoogleDriveBackupPreferences.setCachedFolderId(context, folderId)

            val existingFiles = driveClient.listFilesInFolder(accessToken, folderId)
                .getOrNull()
                .orEmpty()
                .associateBy { it.name }
            val existingAppDataFiles = runCatching {
                driveClient.listAppDataFiles(accessToken).getOrNull().orEmpty().associateBy { it.name }
            }.getOrDefault(emptyMap())

            val existingRemotePayloads = mutableMapOf<DriveBackupDomain, String>()
            for (domain in DriveBackupDomain.entries) {
                val remoteFile = existingFiles[domain.fileName] ?: existingAppDataFiles[domain.fileName] ?: continue
                val remoteText = driveClient.downloadFileText(accessToken, remoteFile.id).getOrNull()
                if (!remoteText.isNullOrBlank()) {
                    existingRemotePayloads[domain] = remoteText
                }
            }

            // Guard: never let an empty/fresh device overwrite a richer Google Drive backup
            val hasLocalMeaningful = splitHelper.hasMeaningfulLocalData()
            val hasRemoteMeaningful = BackupIntegrityHelper.hasAnyMeaningfulRemoteDomain(existingRemotePayloads)
            if (!hasLocalMeaningful && hasRemoteMeaningful) {
                val msg = "Google Drive already has saved progress. Tap Restore Drive before backing up an empty device."
                _uiState.update { it.copy(isBackingUp = false, lastError = msg) }
                showFeedback(msg)
                return
            }

            // Reconcile delete-progress tombstones between remote & local before merging domains
            val localTombstones = DeletedProgressTombstones.loadJson(context)
            val remoteCoursesTomb = existingRemotePayloads[DriveBackupDomain.COURSES]?.let {
                runCatching { org.json.JSONObject(it).optJSONObject("deletedTombstones") }.getOrNull()
            }
            val remoteQbTomb = existingRemotePayloads[DriveBackupDomain.QUESTION_BANK]?.let {
                runCatching { org.json.JSONObject(it).optJSONObject("deletedTombstones") }.getOrNull()
            }
            val mergedTombstones = DeletedProgressTombstones.mergeJson(
                DeletedProgressTombstones.mergeJson(localTombstones, remoteCoursesTomb),
                remoteQbTomb
            )
            DeletedProgressTombstones.saveJson(context, mergedTombstones)

            val localBundle = splitHelper.buildAllDomainPayloads(userId, accountEmail)
            val mergedPayloads = linkedMapOf<DriveBackupDomain, String>()
            for (domain in DriveBackupDomain.entries) {
                val localPayload = localBundle.domainPayloads[domain] ?: continue
                val remotePayload = existingRemotePayloads[domain]
                mergedPayloads[domain] = when (domain) {
                    DriveBackupDomain.COURSES ->
                        BackupIntegrityHelper.mergeCourseProgressJson(localPayload, remotePayload, mergedTombstones)
                    DriveBackupDomain.QUESTION_BANK ->
                        BackupIntegrityHelper.mergeQbProgressJson(localPayload, remotePayload, mergedTombstones)
                    DriveBackupDomain.ARTICLES_AND_SETTINGS ->
                        BackupIntegrityHelper.mergeArticlesAndSettingsJson(localPayload, remotePayload)
                    DriveBackupDomain.BOOKS_ANNOTATIONS ->
                        BackupIntegrityHelper.mergeBooksAnnotationsJson(localPayload, remotePayload)
                }
            }

            val mergedNow = System.currentTimeMillis()
            val (mergedManifest, mergedManifestJson) = SplitDomainBackupHelper.buildManifestFromMergedDomainPayloads(
                timestamp = mergedNow,
                deviceName = splitHelper.buildDeviceLabel(),
                accountEmail = accountEmail,
                domainPayloads = mergedPayloads
            )

            for ((domain, payload) in mergedPayloads) {
                val upRes = driveClient.upsertJsonFile(
                    accessToken = accessToken,
                    folderId = folderId,
                    fileName = domain.fileName,
                    jsonContent = payload,
                    knownFileId = existingFiles[domain.fileName]?.id
                )
                if (upRes.isFailure) {
                    val msg = upRes.exceptionOrNull()?.message ?: "Failed to upload ${domain.fileName}"
                    _uiState.update { it.copy(isBackingUp = false, lastError = msg) }
                    showFeedback(msg)
                    return
                }
            }

            val manifestRes = driveClient.upsertJsonFile(
                accessToken = accessToken,
                folderId = folderId,
                fileName = GoogleDriveBackupClient.MANIFEST_FILE_NAME,
                jsonContent = mergedManifestJson,
                knownFileId = existingFiles[GoogleDriveBackupClient.MANIFEST_FILE_NAME]?.id
            )
            if (manifestRes.isFailure) {
                val msg = manifestRes.exceptionOrNull()?.message ?: "Failed to save backup manifest."
                _uiState.update { it.copy(isBackingUp = false, lastError = msg) }
                showFeedback(msg)
                return
            }

            // Mirror personal progress domains & manifest to hidden appDataFolder non-blockingly
            runCatching {
                for ((domain, payload) in mergedPayloads) {
                    driveClient.upsertAppDataJsonFile(
                        accessToken = accessToken,
                        fileName = domain.fileName,
                        jsonContent = payload,
                        knownFileId = existingAppDataFiles[domain.fileName]?.id
                    )
                }
                driveClient.upsertAppDataJsonFile(
                    accessToken = accessToken,
                    fileName = GoogleDriveBackupClient.MANIFEST_FILE_NAME,
                    jsonContent = mergedManifestJson,
                    knownFileId = existingAppDataFiles[GoogleDriveBackupClient.MANIFEST_FILE_NAME]?.id
                )
            }

            GoogleDriveBackupPreferences.setLastBackupAt(context, mergedManifest.timestamp)
            GoogleDriveBackupPreferences.setLastSavedFileCount(context, mergedPayloads.size)
            GoogleDriveBackupPreferences.setLastRestoredManifestTimestamp(context, mergedManifest.timestamp)
            _uiState.update {
                it.copy(
                    isBackingUp = false,
                    lastBackupAt = mergedManifest.timestamp,
                    lastSavedFileCount = mergedPayloads.size,
                    hasUnsavedChanges = false,
                    lastError = null
                )
            }
            showFeedback("Backed up ${mergedPayloads.size} separate files to Drive / ${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}.")
        } catch (e: Exception) {
            val msg = e.message ?: "Google Drive backup failed."
            _uiState.update { it.copy(isBackingUp = false, lastError = msg) }
            showFeedback(msg)
        }
    }

    private suspend fun checkManifestAndOfferIfEligible(
        accessToken: String,
        userInitiated: Boolean,
        onUserFacingError: (String) -> Unit = {}
    ): Boolean {
        val cachedFolderId = GoogleDriveBackupPreferences.getCachedFolderId(context)
        val folderRes = driveClient.findBackupFolder(accessToken, cachedFolderId)
        if (folderRes.isFailure) {
            val msg = folderRes.exceptionOrNull()?.message ?: "Could not check Google Drive."
            if (userInitiated) {
                _uiState.update { it.copy(lastError = msg) }
                onUserFacingError(msg)
            }
            return false
        }
        val folderId = folderRes.getOrNull()
        var resolvedFolderId = folderId.orEmpty()
        var remoteFiles: List<DriveRemoteFile> = emptyList()

        if (!folderId.isNullOrBlank()) {
            GoogleDriveBackupPreferences.setCachedFolderId(context, folderId)
            val filesRes = driveClient.listFilesInFolder(accessToken, folderId)
            if (filesRes.isFailure) {
                val msg = filesRes.exceptionOrNull()?.message ?: "Could not list Google Drive backup files."
                if (userInitiated) {
                    _uiState.update { it.copy(lastError = msg) }
                    onUserFacingError(msg)
                }
                return false
            }
            remoteFiles = filesRes.getOrNull().orEmpty()
        }

        if (remoteFiles.isEmpty()) {
            val appDataFiles = runCatching {
                driveClient.listAppDataFiles(accessToken).getOrNull().orEmpty()
            }.getOrDefault(emptyList())
            if (appDataFiles.isEmpty()) return false
            remoteFiles = appDataFiles
            resolvedFolderId = APP_DATA_FOLDER_SENTINEL
        }

        val filesByName = remoteFiles.associateBy { it.name }
        val manifestFile = filesByName[GoogleDriveBackupClient.MANIFEST_FILE_NAME]

        val manifest: DriveBackupManifest? = if (manifestFile != null) {
            val textRes = driveClient.downloadFileText(accessToken, manifestFile.id)
            textRes.getOrNull()?.let { SplitDomainBackupHelper.parseManifestJson(it, resolvedFolderId) }
        } else {
            // Fallback if user has individual domain files without a manifest
            val detectedDomains = DriveBackupDomain.entries.filter { filesByName.containsKey(it.fileName) }.toSet()
            if (detectedDomains.isNotEmpty()) {
                DriveBackupManifest(
                    timestamp = System.currentTimeMillis(),
                    deviceName = "Google Drive Backup",
                    availableDomains = detectedDomains,
                    folderId = resolvedFolderId
                )
            } else {
                null
            }
        }

        if (manifest == null || !manifest.hasAnyRestorableContent()) return false

        if (userInitiated) {
            _uiState.update { it.copy(pendingRestoreOffer = manifest, lastError = null) }
            return true
        }

        val lastRestoredTs = GoogleDriveBackupPreferences.getLastRestoredManifestTimestamp(context)
        val lastDismissedTs = GoogleDriveBackupPreferences.getLastDismissedManifestTimestamp(context)
        val lastLocalBackupTs = GoogleDriveBackupPreferences.getLastBackupAt(context)
        val hasLocalData = splitHelper.hasMeaningfulLocalData()

        // Only auto-prompt if Drive snapshot is newer than what we already backed up/restored on this device
        val isNewerThanRestored = manifest.timestamp > lastRestoredTs && manifest.timestamp > lastLocalBackupTs
        val wasNotDismissed = manifest.timestamp != lastDismissedTs
        val shouldAutoOffer = if (!hasLocalData) {
            manifest.timestamp > lastRestoredTs && wasNotDismissed
        } else {
            isNewerThanRestored && wasNotDismissed
        }

        if (shouldAutoOffer) {
            _uiState.update { it.copy(pendingRestoreOffer = manifest, lastError = null) }
            return true
        }
        return false
    }

    private suspend fun performRestoreWithToken(
        accessToken: String,
        manifest: DriveBackupManifest,
        selectedDomains: Set<DriveBackupDomain>,
        userId: String,
        onAfterRestore: suspend () -> Unit,
        showFeedback: (String) -> Unit
    ) {
        try {
            val folderId = manifest.folderId.ifBlank {
                driveClient.findBackupFolder(accessToken, GoogleDriveBackupPreferences.getCachedFolderId(context))
                    .getOrNull()
                    .orEmpty()
            }
            val remoteFilesList = when {
                folderId == APP_DATA_FOLDER_SENTINEL -> {
                    driveClient.listAppDataFiles(accessToken).getOrElse { err ->
                        val msg = err.message ?: "Failed to read Drive app data backup files."
                        _uiState.update { it.copy(isRestoring = false, lastError = msg) }
                        showFeedback(msg)
                        return
                    }
                }
                folderId.isBlank() -> {
                    val appDataFallback = runCatching {
                        driveClient.listAppDataFiles(accessToken).getOrNull().orEmpty()
                    }.getOrDefault(emptyList())
                    if (appDataFallback.isEmpty()) {
                        val msg = "Backup folder \"${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}\" was not found in Drive."
                        _uiState.update { it.copy(isRestoring = false, lastError = msg) }
                        showFeedback(msg)
                        return
                    }
                    appDataFallback
                }
                else -> {
                    driveClient.listFilesInFolder(accessToken, folderId).getOrElse { err ->
                        val msg = err.message ?: "Failed to read Drive backup files."
                        _uiState.update { it.copy(isRestoring = false, lastError = msg) }
                        showFeedback(msg)
                        return
                    }
                }
            }
            val remoteFiles = remoteFilesList.associateBy { it.name }

            var coursesCount = 0
            var qbCount = 0
            var articlesCount = 0
            var booksCount = 0
            val restoredDomains = mutableSetOf<DriveBackupDomain>()
            val errors = mutableListOf<String>()

            // Restore in deterministic order: Courses first, then QB, Articles & Settings, Book Annotations
            for (domain in DriveBackupDomain.entries) {
                if (domain !in selectedDomains) continue
                val file = remoteFiles[domain.fileName] ?: continue
                val contentRes = driveClient.downloadFileText(accessToken, file.id)
                val jsonText = contentRes.getOrNull()
                if (jsonText.isNullOrBlank()) {
                    errors.add("${domain.title}: ${contentRes.exceptionOrNull()?.message ?: "Empty file"}")
                    continue
                }

                when (domain) {
                    DriveBackupDomain.COURSES -> {
                        val r = splitHelper.restoreCourseProgressJson(jsonText, userId)
                        r.onSuccess { c ->
                            coursesCount += c
                            restoredDomains.add(domain)
                        }.onFailure { err ->
                            errors.add("Courses: ${err.message}")
                        }
                    }
                    DriveBackupDomain.QUESTION_BANK -> {
                        val r = splitHelper.restoreQuestionBankProgressJson(jsonText)
                        r.onSuccess { c ->
                            qbCount += c
                            restoredDomains.add(domain)
                        }.onFailure { err ->
                            errors.add("Question Bank: ${err.message}")
                        }
                    }
                    DriveBackupDomain.ARTICLES_AND_SETTINGS -> {
                        val r = splitHelper.restoreArticlesAndSettingsJson(jsonText)
                        r.onSuccess { c ->
                            articlesCount += c
                            restoredDomains.add(domain)
                        }.onFailure { err ->
                            errors.add("Articles & Settings: ${err.message}")
                        }
                    }
                    DriveBackupDomain.BOOKS_ANNOTATIONS -> {
                        val r = splitHelper.restoreBooksAnnotationsJson(jsonText)
                        r.onSuccess { c ->
                            booksCount += c
                            restoredDomains.add(domain)
                        }.onFailure { err ->
                            errors.add("Book Notes: ${err.message}")
                        }
                    }
                }
            }

            if (restoredDomains.isNotEmpty()) {
                if (manifest.timestamp > 0L) {
                    GoogleDriveBackupPreferences.setLastRestoredManifestTimestamp(context, manifest.timestamp)
                }
                onAfterRestore()
                val summary = DomainRestoreSummary(
                    restoredCoursesAndWords = coursesCount,
                    restoredQbRecords = qbCount,
                    restoredArticlesAndSettings = articlesCount,
                    restoredBookAnnotations = booksCount,
                    restoredDomains = restoredDomains
                )
                _uiState.update {
                    it.copy(
                        isRestoring = false,
                        pendingRestoreOffer = null,
                        lastError = if (errors.isEmpty()) null else errors.joinToString("; ")
                    )
                }
                showFeedback(summary.toSummaryMessage())
            } else {
                val msg = if (errors.isNotEmpty()) {
                    "Restore failed: ${errors.first()}"
                } else {
                    "No matching backup files were found in Drive."
                }
                _uiState.update { it.copy(isRestoring = false, lastError = msg) }
                showFeedback(msg)
            }
        } catch (e: Exception) {
            val msg = e.message ?: "Restore from Google Drive failed."
            _uiState.update { it.copy(isRestoring = false, lastError = msg) }
            showFeedback(msg)
        }
    }
}
