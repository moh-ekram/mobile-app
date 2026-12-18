package com.example.data.backup

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed class DriveAuthOutcome {
    data class Authorized(val accessToken: String) : DriveAuthOutcome()
    data class NeedsResolution(val pendingIntent: PendingIntent) : DriveAuthOutcome()
    data class Error(val message: String) : DriveAuthOutcome()
}

data class DriveRemoteFile(
    val id: String,
    val name: String,
    val modifiedTime: String = "",
    val sizeBytes: Long = 0L
)

/**
 * Lightweight, zero-dependency Google Drive REST API v3 client using OkHttp and
 * Google Play Services AuthorizationClient (`drive.file` least-privilege scope).
 *
 * Security notes:
 * - Access tokens are acquired on-demand in memory only and NEVER persisted or logged.
 * - Uses `https://www.googleapis.com/auth/drive.file` (non-sensitive, app-created files only).
 * - All Drive query literals are escaped before building query strings.
 * - All network endpoints use HTTPS only.
 */
class GoogleDriveBackupClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        private const val TAG = "GoogleDriveBackupClient"
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val BACKUP_FOLDER_NAME = "Memorizer Backup"
        const val MANIFEST_FILE_NAME = "backup_manifest.json"
        private const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        private const val JSON_MIME_TYPE = "application/json; charset=utf-8"
        private const val DRIVE_FILES_BASE = "https://www.googleapis.com/drive/v3/files"
        private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3/files"
        private const val MAX_DOWNLOAD_BYTES = 25L * 1024L * 1024L // 25 MB safety limit

        /**
         * Escapes a string literal for safe embedding inside single-quoted Google Drive API v3 `q` queries.
         */
        internal fun escapeDriveQueryLiteral(value: String): String {
            return value
                .replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\r", "")
                .replace("\n", "")
        }

        /**
         * Builds a safe Google Drive v3 search query for an exact non-trashed folder name in Drive root.
         */
        internal fun buildFolderSearchQuery(folderName: String): String {
            val safeName = escapeDriveQueryLiteral(folderName)
            return "name = '$safeName' and mimeType = '$FOLDER_MIME_TYPE' and trashed = false"
        }

        /**
         * Builds a safe Google Drive v3 search query for an exact file name inside a parent folder.
         */
        internal fun buildFileInFolderQuery(folderId: String, fileName: String): String {
            val safeFolder = escapeDriveQueryLiteral(folderId)
            val safeName = escapeDriveQueryLiteral(fileName)
            return "'$safeFolder' in parents and name = '$safeName' and trashed = false"
        }

        /**
         * Maps Google Drive HTTP error status codes and bodies into clear, actionable user messages.
         */
        internal fun formatDriveHttpError(statusCode: Int, responseBody: String): String {
            val lower = responseBody.lowercase()
            return when (statusCode) {
                401 -> "Google Drive session expired. Please tap Connect Google Drive again."
                403 -> when {
                    lower.contains("accessnotconfigured") || lower.contains("has not been used in project") ->
                        "Google Drive API is not enabled yet for this app's Google Cloud project."
                    lower.contains("insufficientpermissions") || lower.contains("insufficient authentication scopes") ->
                        "Google Drive permission is missing. Please reconnect Google Drive."
                    lower.contains("storagequotaexceeded") ->
                        "Your Google Drive storage is full. Free up space and try again."
                    else -> "Google Drive denied access (403). Please reconnect your account."
                }
                404 -> "Backup folder or file was not found in Google Drive."
                429 -> "Too many requests to Google Drive. Please try again in a moment."
                in 500..599 -> "Google Drive is temporarily unavailable ($statusCode). Please try again."
                else -> "Google Drive request failed (HTTP $statusCode)."
            }
        }
    }

    /**
     * Requests a short-lived OAuth2 access token for `drive.file`.
     * - If the user has already granted access, returns [DriveAuthOutcome.Authorized] silently (works in background).
     * - If user consent is needed, returns [DriveAuthOutcome.NeedsResolution] with a [PendingIntent].
     */
    suspend fun authorizeDrive(
        context: Context,
        accountEmail: String? = null
    ): DriveAuthOutcome = withContext(Dispatchers.IO) {
        try {
            val builder = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE), Scope(DRIVE_APPDATA_SCOPE)))
            val cleanEmail = accountEmail?.trim().orEmpty()
            if (cleanEmail.isNotBlank() && cleanEmail.contains("@")) {
                builder.setAccount(Account(cleanEmail, "com.google"))
            }
            val authRequest = builder.build()
            val result = Identity.getAuthorizationClient(context)
                .authorize(authRequest)
                .await()

            val pendingIntent = result.pendingIntent
            if (result.hasResolution() && pendingIntent != null) {
                DriveAuthOutcome.NeedsResolution(pendingIntent)
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    DriveAuthOutcome.Authorized(token)
                } else {
                    DriveAuthOutcome.Error("Could not obtain Google Drive authorization token.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "authorizeDrive failed: ${e.message}")
            DriveAuthOutcome.Error(e.localizedMessage ?: "Google Drive authorization failed.")
        }
    }

    /**
     * Extracts the in-memory OAuth2 access token from the ActivityResult intent returned by
     * Google Play Services consent UI. Never persists or logs the token.
     */
    fun extractTokenFromIntent(context: Context, data: Intent?): Result<String> {
        return try {
            if (data == null) {
                return Result.failure(IllegalStateException("Google Drive authorization was cancelled."))
            }
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                Result.failure(IllegalStateException("Google Drive access was not granted."))
            } else {
                Result.success(token)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Read-only lookup for the visible `Memorizer Backup` folder in Google Drive.
     * Returns the folder ID if found, or null if no backup folder exists yet.
     */
    suspend fun findBackupFolder(
        accessToken: String,
        cachedFolderId: String? = null
    ): Result<String?> = withContext(Dispatchers.IO) {
        try {
            if (!cachedFolderId.isNullOrBlank() && verifyFolderExists(accessToken, cachedFolderId)) {
                return@withContext Result.success(cachedFolderId)
            }

            val url = DRIVE_FILES_BASE.toHttpUrl().newBuilder()
                .addQueryParameter("q", buildFolderSearchQuery(BACKUP_FOLDER_NAME))
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("orderBy", "modifiedTime desc")
                .addQueryParameter("pageSize", "5")
                .addQueryParameter("fields", "files(id,name,trashed)")
                .build()

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                }
                val files = JSONObject(body).optJSONArray("files")
                if (files != null && files.length() > 0) {
                    for (i in 0 until files.length()) {
                        val f = files.optJSONObject(i) ?: continue
                        val id = f.optString("id", "")
                        val trashed = f.optBoolean("trashed", false)
                        if (id.isNotBlank() && !trashed) {
                            return@withContext Result.success(id)
                        }
                    }
                }
                Result.success(null)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Finds or automatically creates the visible `Memorizer Backup` folder in Google Drive.
     */
    suspend fun findOrCreateBackupFolder(
        accessToken: String,
        cachedFolderId: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val existing = findBackupFolder(accessToken, cachedFolderId)
        if (existing.isFailure) {
            return@withContext Result.failure(existing.exceptionOrNull() ?: IOException("Drive lookup failed"))
        }
        val foundId = existing.getOrNull()
        if (!foundId.isNullOrBlank()) {
            return@withContext Result.success(foundId)
        }

        try {
            val metadata = JSONObject().apply {
                put("name", BACKUP_FOLDER_NAME)
                put("mimeType", FOLDER_MIME_TYPE)
                put("description", "Automatic Memorizer app backups (separate progress files)")
            }
            val request = Request.Builder()
                .url(DRIVE_FILES_BASE.toHttpUrl().newBuilder().addQueryParameter("fields", "id,name").build())
                .header("Authorization", "Bearer $accessToken")
                .post(metadata.toString().toRequestBody(JSON_MIME_TYPE.toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                }
                val newId = JSONObject(body).optString("id", "")
                if (newId.isBlank()) {
                    return@withContext Result.failure(IOException("Google Drive did not return a folder ID."))
                }
                Result.success(newId)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lists all non-trashed files inside the given Google Drive backup folder.
     */
    suspend fun listFilesInFolder(
        accessToken: String,
        folderId: String
    ): Result<List<DriveRemoteFile>> = withContext(Dispatchers.IO) {
        try {
            val safeFolder = escapeDriveQueryLiteral(folderId)
            val url = DRIVE_FILES_BASE.toHttpUrl().newBuilder()
                .addQueryParameter("q", "'$safeFolder' in parents and trashed = false")
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("orderBy", "modifiedTime desc")
                .addQueryParameter("pageSize", "50")
                .addQueryParameter("fields", "files(id,name,modifiedTime,size)")
                .build()

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                }
                val result = mutableListOf<DriveRemoteFile>()
                val arr = JSONObject(body).optJSONArray("files") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "")
                    val name = obj.optString("name", "")
                    if (id.isNotBlank() && name.isNotBlank()) {
                        result.add(
                            DriveRemoteFile(
                                id = id,
                                name = name,
                                modifiedTime = obj.optString("modifiedTime", ""),
                                sizeBytes = obj.optString("size", "0").toLongOrNull() ?: 0L
                            )
                        )
                    }
                }
                Result.success(result)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Uploads or overwrites a UTF-8 JSON file by exact [fileName] inside [folderId].
     */
    suspend fun upsertJsonFile(
        accessToken: String,
        folderId: String,
        fileName: String,
        jsonContent: String,
        knownFileId: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val existingFileId = knownFileId?.takeIf { it.isNotBlank() }
                ?: findFileIdInFolder(accessToken, folderId, fileName)

            if (!existingFileId.isNullOrBlank()) {
                // Overwrite existing file cleanly via PATCH uploadType=media
                val url = "$DRIVE_UPLOAD_BASE/$existingFileId".toHttpUrl().newBuilder()
                    .addQueryParameter("uploadType", "media")
                    .addQueryParameter("fields", "id,name,modifiedTime")
                    .build()
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .patch(jsonContent.toRequestBody(JSON_MIME_TYPE.toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                    }
                    return@withContext Result.success(existingFileId)
                }
            } else {
                // Create new file inside Memorizer Backup via multipart upload
                val boundary = "memorizer_${UUID.randomUUID().toString().replace("-", "")}"
                val metadata = JSONObject().apply {
                    put("name", fileName)
                    put("mimeType", "application/json")
                    put("parents", JSONArray().put(folderId))
                }
                val multipartPayload = buildString {
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(metadata.toString()).append("\r\n")
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(jsonContent).append("\r\n")
                    append("--").append(boundary).append("--\r\n")
                }

                val url = DRIVE_UPLOAD_BASE.toHttpUrl().newBuilder()
                    .addQueryParameter("uploadType", "multipart")
                    .addQueryParameter("fields", "id,name,modifiedTime")
                    .build()

                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .post(multipartPayload.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                    }
                    val newId = JSONObject(body).optString("id", "")
                    if (newId.isBlank()) {
                        return@withContext Result.failure(IOException("Failed to create $fileName in Drive."))
                    }
                    return@withContext Result.success(newId)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lists all non-trashed files inside the hidden Google Drive `appDataFolder` space.
     */
    suspend fun listAppDataFiles(
        accessToken: String
    ): Result<List<DriveRemoteFile>> = withContext(Dispatchers.IO) {
        try {
            val url = DRIVE_FILES_BASE.toHttpUrl().newBuilder()
                .addQueryParameter("spaces", "appDataFolder")
                .addQueryParameter("q", "trashed = false")
                .addQueryParameter("orderBy", "modifiedTime desc")
                .addQueryParameter("pageSize", "50")
                .addQueryParameter("fields", "files(id,name,modifiedTime,size)")
                .build()

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                }
                val result = mutableListOf<DriveRemoteFile>()
                val arr = JSONObject(body).optJSONArray("files") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "")
                    val name = obj.optString("name", "")
                    if (id.isNotBlank() && name.isNotBlank()) {
                        result.add(
                            DriveRemoteFile(
                                id = id,
                                name = name,
                                modifiedTime = obj.optString("modifiedTime", ""),
                                sizeBytes = obj.optString("size", "0").toLongOrNull() ?: 0L
                            )
                        )
                    }
                }
                Result.success(result)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Uploads or overwrites a UTF-8 JSON file by exact [fileName] inside Drive's `appDataFolder`.
     */
    suspend fun upsertAppDataJsonFile(
        accessToken: String,
        fileName: String,
        jsonContent: String,
        knownFileId: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val existingFileId = knownFileId?.takeIf { it.isNotBlank() }
                ?: findFileIdInAppData(accessToken, fileName)

            if (!existingFileId.isNullOrBlank()) {
                val url = "$DRIVE_UPLOAD_BASE/$existingFileId".toHttpUrl().newBuilder()
                    .addQueryParameter("uploadType", "media")
                    .addQueryParameter("fields", "id,name,modifiedTime")
                    .build()
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .patch(jsonContent.toRequestBody(JSON_MIME_TYPE.toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                    }
                    return@withContext Result.success(existingFileId)
                }
            } else {
                val boundary = "memorizer_${UUID.randomUUID().toString().replace("-", "")}"
                val metadata = JSONObject().apply {
                    put("name", fileName)
                    put("mimeType", "application/json")
                    put("parents", JSONArray().put("appDataFolder"))
                }
                val multipartPayload = buildString {
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(metadata.toString()).append("\r\n")
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(jsonContent).append("\r\n")
                    append("--").append(boundary).append("--\r\n")
                }

                val url = DRIVE_UPLOAD_BASE.toHttpUrl().newBuilder()
                    .addQueryParameter("uploadType", "multipart")
                    .addQueryParameter("fields", "id,name,modifiedTime")
                    .build()

                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .post(multipartPayload.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, body)))
                    }
                    val newId = JSONObject(body).optString("id", "")
                    if (newId.isBlank()) {
                        return@withContext Result.failure(IOException("Failed to create $fileName in appDataFolder."))
                    }
                    return@withContext Result.success(newId)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Downloads a UTF-8 JSON file by Drive [fileId], enforcing a max size safety limit.
     */
    suspend fun downloadFileText(
        accessToken: String,
        fileId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val url = "$DRIVE_FILES_BASE/$fileId".toHttpUrl().newBuilder()
                .addQueryParameter("alt", "media")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    return@withContext Result.failure(IOException(formatDriveHttpError(resp.code, errBody)))
                }
                val contentLength = resp.body?.contentLength() ?: -1L
                if (contentLength > MAX_DOWNLOAD_BYTES) {
                    return@withContext Result.failure(IOException("Backup file exceeds maximum supported size."))
                }
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (bytes.size.toLong() > MAX_DOWNLOAD_BYTES) {
                    return@withContext Result.failure(IOException("Backup file exceeds maximum supported size."))
                }
                Result.success(String(bytes, Charsets.UTF_8))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun verifyFolderExists(accessToken: String, folderId: String): Boolean {
        return try {
            val url = "$DRIVE_FILES_BASE/$folderId".toHttpUrl().newBuilder()
                .addQueryParameter("fields", "id,mimeType,trashed")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val obj = JSONObject(resp.body?.string().orEmpty())
                obj.optString("mimeType") == FOLDER_MIME_TYPE && !obj.optBoolean("trashed", false)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun findFileIdInFolder(accessToken: String, folderId: String, fileName: String): String? {
        val url = DRIVE_FILES_BASE.toHttpUrl().newBuilder()
            .addQueryParameter("q", buildFileInFolderQuery(folderId, fileName))
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "1")
            .addQueryParameter("fields", "files(id,name)")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            if (files.length() == 0) return null
            return files.optJSONObject(0)?.optString("id", "")?.takeIf { it.isNotBlank() }
        }
    }

    private fun findFileIdInAppData(accessToken: String, fileName: String): String? {
        val safeName = escapeDriveQueryLiteral(fileName)
        val url = DRIVE_FILES_BASE.toHttpUrl().newBuilder()
            .addQueryParameter("q", "name = '$safeName' and trashed = false")
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "1")
            .addQueryParameter("fields", "files(id,name)")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            if (files.length() == 0) return null
            return files.optJSONObject(0)?.optString("id", "")?.takeIf { it.isNotBlank() }
        }
    }
}
