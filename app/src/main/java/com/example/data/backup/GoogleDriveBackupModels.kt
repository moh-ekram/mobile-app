package com.example.data.backup

import android.content.Context

/**
 * Separate backup domains stored as individual JSON files inside the visible
 * Google Drive folder ("Memorizer Backup").
 */
enum class DriveBackupDomain(
    val key: String,
    val fileName: String,
    val title: String,
    val description: String
) {
    COURSES(
        key = "courses",
        fileName = "course_progress.json",
        title = "Course Progress",
        description = "Courses, vocabulary words, ratings & quiz stats"
    ),
    QUESTION_BANK(
        key = "question_bank",
        fileName = "question_bank_progress.json",
        title = "Question Bank Progress",
        description = "Answered status, counts & practice progress"
    ),
    ARTICLES_AND_SETTINGS(
        key = "articles_settings",
        fileName = "articles_and_settings.json",
        title = "Articles & Settings",
        description = "Saved articles, book groups, profile & preferences"
    ),
    BOOKS_ANNOTATIONS(
        key = "books_annotations",
        fileName = "books_annotations.json",
        title = "Book Notes & Highlights",
        description = "Reading progress, bookmarks, highlights & notes"
    );

    companion object {
        fun fromKey(key: String): DriveBackupDomain? = entries.firstOrNull { it.key == key }
        fun fromFileName(fileName: String): DriveBackupDomain? = entries.firstOrNull { it.fileName == fileName }
    }
}

/**
 * Lightweight manifest stored as `backup_manifest.json` inside `Memorizer Backup`.
 * Enables fast restore checks and a rich confirmation dialog before downloading domain files.
 */
data class DriveBackupManifest(
    val schemaVersion: Int = 1,
    val timestamp: Long = 0L,
    val deviceName: String = "",
    val accountEmail: String = "",
    val coursesCount: Int = 0,
    val wordsCount: Int = 0,
    val ratedWordsCount: Int = 0,
    val qbProgressCount: Int = 0,
    val articlesCount: Int = 0,
    val articleGroupsCount: Int = 0,
    val bookProgressCount: Int = 0,
    val bookAnnotationsCount: Int = 0,
    val availableDomains: Set<DriveBackupDomain> = DriveBackupDomain.entries.toSet(),
    val folderId: String = ""
) {
    fun hasAnyRestorableContent(): Boolean {
        return coursesCount > 0 ||
            wordsCount > 0 ||
            qbProgressCount > 0 ||
            articlesCount > 0 ||
            bookAnnotationsCount > 0 ||
            bookProgressCount > 0 ||
            availableDomains.isNotEmpty()
    }

    fun domainSummary(domain: DriveBackupDomain): String {
        return when (domain) {
            DriveBackupDomain.COURSES -> {
                if (coursesCount > 0 || wordsCount > 0) {
                    "$coursesCount courses · $wordsCount words ($ratedWordsCount studied)"
                } else {
                    "Courses & vocabulary progress"
                }
            }
            DriveBackupDomain.QUESTION_BANK -> {
                if (qbProgressCount > 0) {
                    "$qbProgressCount answered question records"
                } else {
                    "Question bank practice progress"
                }
            }
            DriveBackupDomain.ARTICLES_AND_SETTINGS -> {
                if (articlesCount > 0) {
                    "$articlesCount articles · Profile & app preferences"
                } else {
                    "Profile, widget & app preferences"
                }
            }
            DriveBackupDomain.BOOKS_ANNOTATIONS -> {
                if (bookAnnotationsCount > 0 || bookProgressCount > 0) {
                    "$bookAnnotationsCount bookmarks/highlights/notes · $bookProgressCount books"
                } else {
                    "Book reading positions & annotations"
                }
            }
        }
    }
}

/**
 * UI state for automatic Google Drive backup & confirmation-based restore.
 */
data class GoogleDriveBackupUiState(
    val isConnected: Boolean = false,
    val accountEmail: String = "",
    val folderName: String = GoogleDriveBackupClient.BACKUP_FOLDER_NAME,
    val autoBackupEnabled: Boolean = true,
    val autoRestorePromptEnabled: Boolean = true,
    val lastBackupAt: Long = 0L,
    val lastSavedFileCount: Int = 0,
    val hasUnsavedChanges: Boolean = false,
    val isBackingUp: Boolean = false,
    val isCheckingRestore: Boolean = false,
    val isRestoring: Boolean = false,
    val lastError: String? = null,
    val pendingRestoreOffer: DriveBackupManifest? = null,
    val showPostSignInConnectPrompt: Boolean = false
)

/**
 * Stores ONLY non-secret Google Drive backup preferences & sync timestamps.
 * OAuth2 access tokens are NEVER stored here or persisted to disk.
 */
object GoogleDriveBackupPreferences {
    private const val PREFS_NAME = "memorizer_gdrive_backup_prefs"
    private const val KEY_IS_CONNECTED = "gdrive_is_connected"
    private const val KEY_ACCOUNT_EMAIL = "gdrive_account_email"
    private const val KEY_FOLDER_ID = "gdrive_folder_id"
    private const val KEY_AUTO_BACKUP_ENABLED = "gdrive_auto_backup_enabled"
    private const val KEY_AUTO_RESTORE_PROMPT_ENABLED = "gdrive_auto_restore_prompt_enabled"
    private const val KEY_LAST_BACKUP_AT = "gdrive_last_backup_at"
    private const val KEY_LAST_SAVED_FILE_COUNT = "gdrive_last_saved_file_count"
    private const val KEY_LAST_RESTORED_MANIFEST_TS = "gdrive_last_restored_manifest_ts"
    private const val KEY_LAST_DISMISSED_MANIFEST_TS = "gdrive_last_dismissed_manifest_ts"
    private const val KEY_CONNECT_PROMPT_DISMISSED_EMAIL = "gdrive_connect_prompt_dismissed_email"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isConnected(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IS_CONNECTED, false)

    fun setConnected(context: Context, connected: Boolean, email: String? = null) {
        val editor = prefs(context).edit().putBoolean(KEY_IS_CONNECTED, connected)
        if (email != null) {
            editor.putString(KEY_ACCOUNT_EMAIL, email)
        }
        if (!connected) {
            editor.remove(KEY_FOLDER_ID)
        }
        editor.apply()
    }

    fun getAccountEmail(context: Context): String =
        prefs(context).getString(KEY_ACCOUNT_EMAIL, "") ?: ""

    fun getCachedFolderId(context: Context): String? =
        prefs(context).getString(KEY_FOLDER_ID, null)?.takeIf { it.isNotBlank() }

    fun setCachedFolderId(context: Context, folderId: String?) {
        val editor = prefs(context).edit()
        if (folderId.isNullOrBlank()) editor.remove(KEY_FOLDER_ID) else editor.putString(KEY_FOLDER_ID, folderId)
        editor.apply()
    }

    fun isAutoBackupEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_BACKUP_ENABLED, true)

    fun setAutoBackupEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, enabled).apply()
    }

    fun isAutoRestorePromptEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_RESTORE_PROMPT_ENABLED, true)

    fun setAutoRestorePromptEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_RESTORE_PROMPT_ENABLED, enabled).apply()
    }

    fun getLastBackupAt(context: Context): Long =
        prefs(context).getLong(KEY_LAST_BACKUP_AT, 0L)

    fun setLastBackupAt(context: Context, timestamp: Long) {
        prefs(context).edit().putLong(KEY_LAST_BACKUP_AT, timestamp).apply()
    }

    fun getLastSavedFileCount(context: Context): Int =
        prefs(context).getInt(KEY_LAST_SAVED_FILE_COUNT, 0)

    fun setLastSavedFileCount(context: Context, count: Int) {
        prefs(context).edit().putInt(KEY_LAST_SAVED_FILE_COUNT, count).apply()
    }

    fun getLastRestoredManifestTimestamp(context: Context): Long =
        prefs(context).getLong(KEY_LAST_RESTORED_MANIFEST_TS, 0L)

    fun setLastRestoredManifestTimestamp(context: Context, timestamp: Long) {
        prefs(context).edit().putLong(KEY_LAST_RESTORED_MANIFEST_TS, timestamp).apply()
    }

    fun getLastDismissedManifestTimestamp(context: Context): Long =
        prefs(context).getLong(KEY_LAST_DISMISSED_MANIFEST_TS, 0L)

    fun setLastDismissedManifestTimestamp(context: Context, timestamp: Long) {
        prefs(context).edit().putLong(KEY_LAST_DISMISSED_MANIFEST_TS, timestamp).apply()
    }

    fun hasDismissedConnectPromptFor(context: Context, email: String): Boolean {
        val normalized = email.trim().lowercase()
        if (normalized.isBlank()) return false
        return prefs(context).getString(KEY_CONNECT_PROMPT_DISMISSED_EMAIL, "") == normalized
    }

    fun markConnectPromptDismissedFor(context: Context, email: String) {
        val normalized = email.trim().lowercase()
        prefs(context).edit().putString(KEY_CONNECT_PROMPT_DISMISSED_EMAIL, normalized).apply()
    }

    fun clearOnSignOut(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_IS_CONNECTED, false)
            .remove(KEY_FOLDER_ID)
            .remove(KEY_ACCOUNT_EMAIL)
            .remove(KEY_LAST_BACKUP_AT)
            .remove(KEY_LAST_SAVED_FILE_COUNT)
            .remove(KEY_LAST_RESTORED_MANIFEST_TS)
            .remove(KEY_LAST_DISMISSED_MANIFEST_TS)
            .remove(KEY_CONNECT_PROMPT_DISMISSED_EMAIL)
            .apply()
    }
}
