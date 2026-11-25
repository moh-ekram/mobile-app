package com.example.data.backup

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DriveUploadedFileInfo(
    val fileId: String,
    val fileName: String,
    val updatedExisting: Boolean
)

/**
 * Streams APK or arbitrary user-selected files into a specific Google Drive folder
 * using Google Drive API v3 Resumable Upload (zero RAM bloat for 30+ MB APKs).
 *
 * Security notes:
 * - OAuth2 access tokens are held strictly in memory for the single upload and never persisted/logged.
 * - Uses HTTPS only and escapes all Drive query literals.
 */
object DriveFolderUploader {
    private const val TAG = "DriveFolderUploader"
    const val TARGET_FOLDER_ID = "1XqaL7V1Mtnq3XD77nGXuiXRYb9BXza6P"
    const val TARGET_FOLDER_URL = "https://drive.google.com/drive/folders/1XqaL7V1Mtnq3XD77nGXuiXRYb9BXza6P"

    private const val DRIVE_FULL_SCOPE = "https://www.googleapis.com/auth/drive"
    private const val DRIVE_FILES_BASE = "https://www.googleapis.com/drive/v3/files"
    private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3/files"
    private const val JSON_MIME = "application/json; charset=utf-8"

    private val uploadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(240, TimeUnit.SECONDS)
            .build()
    }

    suspend fun authorizeDriveFolderAccess(
        context: Context,
        accountEmail: String? = null
    ): DriveAuthOutcome = withContext(Dispatchers.IO) {
        try {
            val builder = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_FULL_SCOPE)))
            val cleanEmail = accountEmail?.trim().orEmpty()
            if (cleanEmail.isNotBlank() && cleanEmail.contains("@")) {
                builder.setAccount(Account(cleanEmail, "com.google"))
            }
            val result = Identity.getAuthorizationClient(context)
                .authorize(builder.build())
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
            Log.w(TAG, "authorizeDriveFolderAccess failed: ${e.message}")
            DriveAuthOutcome.Error(e.localizedMessage ?: "Google Drive authorization failed.")
        }
    }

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

    suspend fun uploadUriToDriveFolder(
        context: Context,
        accessToken: String,
        uri: Uri,
        folderId: String = TARGET_FOLDER_ID,
        onProgress: (bytesSent: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<DriveUploadedFileInfo> = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        try {
            var displayName = "upload_${System.currentTimeMillis()}"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx != -1 && cursor.moveToFirst()) {
                    val found = cursor.getString(nameIdx)?.trim()
                    if (!found.isNullOrBlank()) displayName = found
                }
            }
            val mimeType = context.contentResolver.getType(uri)
                ?.takeIf { it.isNotBlank() }
                ?: guessMimeType(displayName)

            val tempDir = File(context.cacheDir, "drive_upload_tmp")
            if (!tempDir.exists()) tempDir.mkdirs()
            tempFile = File(tempDir, "tmp_${System.currentTimeMillis()}_${displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")

            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: return@withContext Result.failure(IOException("Unable to read the selected file."))

            uploadFileToDriveFolder(
                accessToken = accessToken,
                file = tempFile,
                fileName = displayName,
                mimeType = mimeType,
                folderId = folderId,
                onProgress = onProgress
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                tempFile?.delete()
            } catch (_: Exception) {}
        }
    }

    suspend fun uploadFileToDriveFolder(
        accessToken: String,
        file: File,
        fileName: String,
        mimeType: String,
        folderId: String = TARGET_FOLDER_ID,
        onProgress: (bytesSent: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<DriveUploadedFileInfo> = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.canRead()) {
            return@withContext Result.failure(IOException("File could not be read on this device."))
        }
        val totalBytes = file.length()
        if (totalBytes <= 0L) {
            return@withContext Result.failure(IOException("Selected file is empty."))
        }

        try {
            val existingId = findExistingFileInFolder(accessToken, folderId, fileName)
            val sessionUrl = initiateResumableSession(
                accessToken = accessToken,
                folderId = folderId,
                fileName = fileName,
                mimeType = mimeType,
                totalBytes = totalBytes,
                existingFileId = existingId
            ).getOrElse { err ->
                return@withContext Result.failure(err)
            }

            val streamingBody = object : RequestBody() {
                override fun contentType(): MediaType? = mimeType.toMediaTypeOrNull()
                override fun contentLength(): Long = totalBytes
                override fun writeTo(sink: BufferedSink) {
                    val buffer = ByteArray(64 * 1024)
                    var uploaded = 0L
                    onProgress(0L, totalBytes)
                    FileInputStream(file).use { fis ->
                        while (true) {
                            val read = fis.read(buffer)
                            if (read == -1) break
                            sink.write(buffer, 0, read)
                            uploaded += read
                            onProgress(uploaded, totalBytes)
                        }
                    }
                    sink.flush()
                }
            }

            val putReq = Request.Builder()
                .url(sessionUrl)
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", mimeType)
                .put(streamingBody)
                .build()

            uploadHttpClient.newCall(putReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(formatUploadError(resp.code, body)))
                }
                val id = try {
                    JSONObject(body).optString("id", existingId.orEmpty())
                } catch (_: Exception) {
                    existingId.orEmpty()
                }
                Result.success(
                    DriveUploadedFileInfo(
                        fileId = id,
                        fileName = fileName,
                        updatedExisting = !existingId.isNullOrBlank()
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun findExistingFileInFolder(
        accessToken: String,
        folderId: String,
        fileName: String
    ): String? {
        return try {
            val safeFolder = GoogleDriveBackupClient.escapeDriveQueryLiteral(folderId)
            val safeName = GoogleDriveBackupClient.escapeDriveQueryLiteral(fileName)
            val url = DRIVE_FILES_BASE.toHttpUrl().newBuilder()
                .addQueryParameter("q", "'$safeFolder' in parents and name = '$safeName' and trashed = false")
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
                .addQueryParameter("pageSize", "1")
                .addQueryParameter("fields", "files(id,name)")
                .build()

            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            uploadHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
                if (files.length() == 0) return null
                files.optJSONObject(0)?.optString("id", "")?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun initiateResumableSession(
        accessToken: String,
        folderId: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        existingFileId: String?
    ): Result<String> {
        val metadata = JSONObject().apply {
            put("name", fileName)
            put("mimeType", mimeType)
            if (existingFileId.isNullOrBlank()) {
                put("parents", JSONArray().put(folderId))
            }
        }

        val urlBuilder = if (existingFileId.isNullOrBlank()) {
            DRIVE_UPLOAD_BASE.toHttpUrl().newBuilder()
        } else {
            "$DRIVE_UPLOAD_BASE/$existingFileId".toHttpUrl().newBuilder()
        }
        val url = urlBuilder
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", "id,name")
            .build()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mimeType)
            .header("X-Upload-Content-Length", totalBytes.toString())

        val body = metadata.toString().toRequestBody(JSON_MIME.toMediaType())
        val req = if (existingFileId.isNullOrBlank()) {
            reqBuilder.post(body).build()
        } else {
            reqBuilder.patch(body).build()
        }

        uploadHttpClient.newCall(req).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return Result.failure(IOException(formatUploadError(resp.code, respBody)))
            }
            val location = resp.header("Location")?.trim()
            if (location.isNullOrBlank()) {
                return Result.failure(IOException("Google Drive did not return an upload session URL."))
            }
            return Result.success(location)
        }
    }

    private fun formatUploadError(statusCode: Int, responseBody: String): String {
        val lower = responseBody.lowercase()
        return when (statusCode) {
            401 -> "Google Drive session expired. Please try again."
            403 -> when {
                lower.contains("storagequotaexceeded") -> "Google Drive storage is full."
                lower.contains("insufficient") -> "Google Drive write permission is required. Please reconnect and allow access."
                else -> "This Google account does not have permission to upload into the target Drive folder."
            }
            404 -> "Target Drive folder was not found or is not shared with edit access for this Google account."
            else -> GoogleDriveBackupClient.formatDriveHttpError(statusCode, responseBody)
        }
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "json" -> "application/json"
            "csv" -> "text/csv"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "xls" -> "application/vnd.ms-excel"
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
    }
}
