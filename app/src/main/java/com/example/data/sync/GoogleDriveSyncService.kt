package com.example.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class DownloadedCourseFile(
    val fileName: String,
    val bytes: ByteArray,
    val isExcel: Boolean,
    val isCsv: Boolean,
    val isJson: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DownloadedCourseFile
        return fileName == other.fileName && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = fileName.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

data class DiscoveredDriveFile(
    val fileId: String,
    val title: String,
    val isGoogleSheet: Boolean = false
)

data class DownloadedBookFile(
    val fileName: String,
    val format: String, // "PDF" or "DOCX"
    val bytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DownloadedBookFile
        return fileName == other.fileName && format == other.format && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = fileName.hashCode()
        result = 31 * result + format.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

object GoogleDriveSyncService {

    const val DEFAULT_DRIVE_FOLDER_ID = "1FTKJCe98AEK3VzIyNK8t1siQEXdTUcJ9"
    const val DEFAULT_DRIVE_FOLDER_URL = "https://drive.google.com/drive/folders/1FTKJCe98AEK3VzIyNK8t1siQEXdTUcJ9"

    const val DEFAULT_QB_DRIVE_FOLDER_ID = "1DMmfgwslw7oEdZDm-moxDJRXQ3QGdd75"
    const val DEFAULT_QB_DRIVE_FOLDER_URL = "https://drive.google.com/drive/folders/1DMmfgwslw7oEdZDm-moxDJRXQ3QGdd75"

    const val DEFAULT_BOOKS_DRIVE_FOLDER_ID = "1mUInz6xBqp6B4w7--k7nrbleiZaG8fW3"
    const val DEFAULT_BOOKS_DRIVE_FOLDER_URL = "https://drive.google.com/drive/folders/1mUInz6xBqp6B4w7--k7nrbleiZaG8fW3"

    val DEFAULT_FALLBACK_DRIVE_QB_FILES = listOf(
        DiscoveredDriveFile("1QQy7FAcpG9UvDSS3Y4_bHsHuNBooVNAf", "BCS Q.Bank.xlsx"),
        DiscoveredDriveFile("15uZbA6b0RGIYLnk-0r4KKE6ubPyy60Nm", "GRE analytical practice.xlsx"),
        DiscoveredDriveFile("1FSe4g6TEMCjUeBadJhPd_95wDRlxkrTh", "GRE analytical T1 S1-S4.xlsx"),
        DiscoveredDriveFile("1iD9Tnxl1x3yUOefejn3tHmoBBQkrs8Ka", "IBA English QB.xlsx"),
        DiscoveredDriveFile("1XeQunZhB4-LTfLLLPS5xRx7IfW5zO92a", "TOEFL All Exercise.xlsx")
    )

    val DEFAULT_FALLBACK_DRIVE_COURSES = listOf(
        DiscoveredDriveFile("1NdowDhMVRs--uhIgw767NwSFjVqe8pV5", "Bank-BCS-GRE.xlsx"),
        DiscoveredDriveFile("1vUeX5zqmwhT4SOkCN2pxlKRRfQgDEvga", "Barron.xlsx"),
        DiscoveredDriveFile("1pekebNsjjkYKz1ywAcrmMdxhqLXJ-4Xz", "Idiom and phrases.xlsx"),
        DiscoveredDriveFile("1VXU6uFxxc4rcn7oZLGSC7y88aYf-3vyW", "IELTS.xlsx"),
        DiscoveredDriveFile("1GMDDKix7rheFYoGu1Yix0CPjFU6jv56Q", "One word sub.xlsx"),
        DiscoveredDriveFile("16S9zEGlHJniSP2LkXOru6poeHuQbnVKn", "Previous year exam vocabulary.xlsx"),
        DiscoveredDriveFile("1UtUR09puaNW7vrbG311FYtVYU9TwKCyy", "SSC.xlsx"),
        DiscoveredDriveFile("1c6f3xGVDcZEfmNXXEQFCfzCbi4iGlbYD", "Word smart I .xlsx"),
        DiscoveredDriveFile("1-ZrNoSTZzLbu-atxsbRL72t0SqeUqYvo", "এক কথায় প্রকাশ.xlsx"),
        DiscoveredDriveFile("1GZLTKt1ufBE_qpsato1633B_l2MV5enZ", "ণ-ত্ব ও ষ-ত্ব বানান পরীক্ষা.xlsx"),
        DiscoveredDriveFile("199-Y8x4IWdTlCcl6CACDFbFZIqs8vSnM", "ধ্বনি পরিবর্তন.xlsx"),
        DiscoveredDriveFile("1nNesTeaNvfO37BiaBLWinPIrikr1fCqm", "পরিভাষা.xlsx"),
        DiscoveredDriveFile("1vR38fquHI7ZUFXpyrd-C27w1MDWC-cwk", "বাংলা বাগধারা.xlsx"),
        DiscoveredDriveFile("1EW95o1k4CkEhc6ZE-CK8vXQxGkhEKiNR", "বানান চেক.xlsx"),
        DiscoveredDriveFile("1syFXX00-b-b7DgedwAyyNF2Ni1u80dMP", "সকল সমাস পরীক্ষা.xlsx")
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

    /**
     * Resolves and downloads all course files from a Google Drive Folder URL,
     * Google Sheet URL, Google Drive File URL, or direct data URLs.
     */
    suspend fun fetchFilesFromInput(inputUrl: String): List<DownloadedCourseFile> = withContext(Dispatchers.IO) {
        val trimmed = inputUrl.trim()
        if (trimmed.isBlank()) {
            throw IllegalArgumentException("Please provide a valid Google Drive link or URL.")
        }

        // Check if multiple URLs were provided (e.g. split by newline or comma)
        val candidateUrls = trimmed.split(Regex("[\r\n,]+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (candidateUrls.size > 1) {
            val combinedList = mutableListOf<DownloadedCourseFile>()
            for (url in candidateUrls) {
                try {
                    val downloaded = fetchSingleUrlOrFolder(url)
                    combinedList.addAll(downloaded)
                } catch (_: Exception) {}
            }
            if (combinedList.isEmpty()) {
                throw IOException("Could not download files from the provided links. Ensure links have public access ('Anyone with link can view').")
            }
            return@withContext combinedList
        } else {
            return@withContext fetchSingleUrlOrFolder(candidateUrls.first())
        }
    }

    private suspend fun fetchSingleUrlOrFolder(url: String): List<DownloadedCourseFile> {
        val trimmed = url.trim()

        // 1. Google Drive Folder Link
        val folderId = extractDriveFolderId(trimmed)
        if (folderId != null) {
            return fetchFilesFromDriveFolder(folderId)
        }

        // 2. Google Sheets Link
        val sheetId = extractGoogleSheetId(trimmed)
        if (sheetId != null) {
            val file = downloadGoogleSheetAsXlsx(sheetId)
            return listOf(file)
        }

        // 3. Google Drive Single File Link
        val fileId = extractDriveFileId(trimmed)
        if (fileId != null) {
            val file = downloadDriveFile(fileId)
            return listOf(file)
        }

        // 4. Direct CSV/XLSX/JSON link
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val file = downloadDirectUrl(trimmed)
            return listOf(file)
        }

        throw IllegalArgumentException("Unrecognized link format. Please provide a Google Drive folder link, file link, or Google Sheets link.")
    }

    /**
     * Extracts folder ID from URLs like:
     * - https://drive.google.com/drive/folders/1abc1234XYZ...
     * - https://drive.google.com/drive/u/0/folders/1abc1234XYZ...
     * - https://drive.google.com/open?id=1abc1234XYZ...
     */
    fun extractDriveFolderId(url: String): String? {
        val pattern1 = Pattern.compile("""folders/([a-zA-Z0-9_-]{15,})""")
        val matcher1 = pattern1.matcher(url)
        if (matcher1.find()) return matcher1.group(1)

        val pattern2 = Pattern.compile("""[?&]id=([a-zA-Z0-9_-]{15,})""")
        val matcher2 = pattern2.matcher(url)
        if (matcher2.find() && url.contains("folder", ignoreCase = true)) return matcher2.group(1)

        return null
    }

    /**
     * Extracts spreadsheet ID from Google Sheets URLs:
     * - https://docs.google.com/spreadsheets/d/1abc1234XYZ.../edit
     */
    fun extractGoogleSheetId(url: String): String? {
        if (!url.contains("spreadsheets", ignoreCase = true)) return null
        val pattern = Pattern.compile("""spreadsheets/d/([a-zA-Z0-9_-]{15,})""")
        val matcher = pattern.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }

    /**
     * Extracts file ID from Google Drive file URLs:
     * - https://drive.google.com/file/d/1abc1234XYZ.../view
     * - https://drive.google.com/open?id=1abc1234XYZ...
     */
    fun extractDriveFileId(url: String): String? {
        val pattern1 = Pattern.compile("""/file/d/([a-zA-Z0-9_-]{15,})""")
        val matcher1 = pattern1.matcher(url)
        if (matcher1.find()) return matcher1.group(1)

        val pattern2 = Pattern.compile("""[?&]id=([a-zA-Z0-9_-]{15,})""")
        val matcher2 = pattern2.matcher(url)
        if (matcher2.find() && !url.contains("folder", ignoreCase = true)) return matcher2.group(1)

        return null
    }

    /**
     * Crawls a public Google Drive folder HTML to return the list of files discovered.
     */
    suspend fun fetchFolderFileList(folderId: String = DEFAULT_DRIVE_FOLDER_ID): List<DiscoveredDriveFile> = withContext(Dispatchers.IO) {
        try {
            val folderListUrl = "https://drive.google.com/embeddedfolderview?id=$folderId#list"
            val request = Request.Builder()
                .url(folderListUrl)
                .header("User-Agent", USER_AGENT)
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() ?: "" else ""
            }

            val discoveredFiles = parseFolderHtml(html, folderId)
            if (discoveredFiles.isNotEmpty()) {
                return@withContext discoveredFiles
            }

            // Fallback: Try the main drive folder URL
            val fallbackUrl = "https://drive.google.com/drive/folders/$folderId"
            val fbRequest = Request.Builder()
                .url(fallbackUrl)
                .header("User-Agent", USER_AGENT)
                .build()

            val fbHtml = client.newCall(fbRequest).execute().use { response ->
                if (response.isSuccessful) response.body?.string() ?: "" else ""
            }
            val fbDiscovered = parseFolderHtml(fbHtml, folderId)
            if (fbDiscovered.isNotEmpty()) {
                return@withContext fbDiscovered
            }
        } catch (_: Exception) {}

        if (folderId == DEFAULT_DRIVE_FOLDER_ID) {
            return@withContext DEFAULT_FALLBACK_DRIVE_COURSES
        }
        if (folderId == DEFAULT_QB_DRIVE_FOLDER_ID) {
            return@withContext DEFAULT_FALLBACK_DRIVE_QB_FILES
        }
        return@withContext emptyList()
    }

    /**
     * Downloads a single drive file by item descriptor.
     */
    suspend fun downloadSingleDriveFile(item: DiscoveredDriveFile): DownloadedCourseFile = withContext(Dispatchers.IO) {
        val lower = item.title.lowercase()
        if (lower.endsWith(".csv") || lower.endsWith(".tsv") || lower.endsWith(".json")) {
            downloadDriveFile(item.fileId, item.title)
        } else {
            try {
                downloadGoogleSheetAsXlsx(item.fileId, item.title)
            } catch (_: Exception) {
                downloadDriveFile(item.fileId, item.title)
            }
        }
    }

    /**
     * Crawls a public Google Drive folder HTML to discover PDF and DOCX book files.
     */
    suspend fun fetchBookFolderFileList(
        folderIdOrUrl: String = DEFAULT_BOOKS_DRIVE_FOLDER_ID
    ): List<DiscoveredDriveFile> = withContext(Dispatchers.IO) {
        val folderId = extractDriveFolderId(folderIdOrUrl) ?: folderIdOrUrl.trim().ifBlank { DEFAULT_BOOKS_DRIVE_FOLDER_ID }
        try {
            val folderListUrl = "https://drive.google.com/embeddedfolderview?id=$folderId#list"
            val request = Request.Builder()
                .url(folderListUrl)
                .header("User-Agent", USER_AGENT)
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() ?: "" else ""
            }

            val discoveredFiles = parseBookFolderHtml(html, folderId)
            if (discoveredFiles.isNotEmpty()) {
                return@withContext discoveredFiles
            }

            // Fallback: Try the main drive folder URL
            val fallbackUrl = "https://drive.google.com/drive/folders/$folderId"
            val fbRequest = Request.Builder()
                .url(fallbackUrl)
                .header("User-Agent", USER_AGENT)
                .build()

            val fbHtml = client.newCall(fbRequest).execute().use { response ->
                if (response.isSuccessful) response.body?.string() ?: "" else ""
            }
            val fbDiscovered = parseBookFolderHtml(fbHtml, folderId)
            if (fbDiscovered.isNotEmpty()) {
                return@withContext fbDiscovered
            }
        } catch (_: Exception) {}
        return@withContext emptyList()
    }

    private fun parseBookFolderHtml(html: String, folderId: String): List<DiscoveredDriveFile> {
        val list = mutableListOf<DiscoveredDriveFile>()
        val seenIds = mutableSetOf<String>()

        fun addCandidate(id: String?, rawTitle: String?) {
            val cleanId = id?.trim() ?: return
            if (cleanId == folderId || cleanId.length < 15 || !seenIds.add(cleanId)) return
            val title = (rawTitle ?: "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .removePrefix("File: ")
                .removePrefix("Document: ")
                .removePrefix("PDF: ")
                .trim()
                .ifBlank { "Book_${cleanId.take(6)}" }
            list.add(DiscoveredDriveFile(cleanId, title))
        }

        // Pattern 1: embeddedfolderview flip-entry
        val p1 = Pattern.compile("""id=["']entry-([a-zA-Z0-9_-]{15,})["'][^>]*>[\s\S]*?<div[^>]*class=["'][^"']*flip-entry-title[^"']*["'][^>]*>([^<]+)</div>""", Pattern.CASE_INSENSITIVE)
        val m1 = p1.matcher(html)
        while (m1.find()) addCandidate(m1.group(1), m1.group(2))

        // Pattern 2: JSON array entries in folder JS payload
        val p3 = Pattern.compile("""\["([a-zA-Z0-9_-]{20,})"\s*,\s*"([^"]+\.(?:docx|doc))"""", Pattern.CASE_INSENSITIVE)
        val m3 = p3.matcher(html)
        while (m3.find()) addCandidate(m3.group(1), m3.group(2))

        // Pattern 3: href=".../file/d/(ID)/..." with title or aria-label
        val p2 = Pattern.compile("""(?:file/d/|document/d/|id=)([a-zA-Z0-9_-]{15,})[^"'>]*["'][^>]*>[\s\S]*?(?:class=["'][^"']*(?:doc-title|flip-entry-title)[^"']*["'][^>]*>|aria-label=["'])([^<"']+)""", Pattern.CASE_INSENSITIVE)
        val m2 = p2.matcher(html)
        while (m2.find()) addCandidate(m2.group(1), m2.group(2))

        // Pattern 4: generic flip-entry link
        val p4 = Pattern.compile("""href=["'][^"']*file/d/([a-zA-Z0-9_-]{15,})[^"']*["'][\s\S]*?class=["'][^"']*flip-entry-title[^"']*["'][^>]*>([^<]+)<""", Pattern.CASE_INSENSITIVE)
        val m4 = p4.matcher(html)
        while (m4.find()) addCandidate(m4.group(1), m4.group(2))

        return list.filter {
            val lower = it.title.lowercase()
            lower.endsWith(".docx") || lower.endsWith(".doc") || lower.endsWith(".rtf") || !lower.contains(".")
        }
    }

    /**
     * Downloads a single DOCX eBook from Google Drive (supports direct files,
     * large-file usercontent bypass, and Google Docs export as DOCX).
     */
    suspend fun downloadSingleBookDriveFile(item: DiscoveredDriveFile): DownloadedBookFile = withContext(Dispatchers.IO) {
        val candidateUrls = listOf(
            "https://drive.usercontent.google.com/download?id=${item.fileId}&export=download&confirm=t",
            "https://drive.google.com/uc?export=download&id=${item.fileId}&confirm=t",
            "https://docs.google.com/document/d/${item.fileId}/export?format=docx"
        )

        for (url in candidateUrls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val contentType = response.header("Content-Type")?.lowercase() ?: ""
                    val bytes = response.body?.bytes() ?: return@use
                    if (bytes.size < 32) return@use

                    val isZipMagic = bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() // PK.. (docx)
                    val isOle2Magic = com.example.data.parser.LegacyDocParser.isOle2Binary(bytes)
                    val isRtfMagic = com.example.data.parser.LegacyDocParser.isRtf(bytes)

                    if (!isZipMagic && !isOle2Magic && !isRtfMagic) {
                        if (contentType.contains("text/html")) return@use
                    }

                    val disposition = response.header("Content-Disposition")
                    var fileName = item.title.trim()
                    if (disposition != null && (fileName.isBlank() || !fileName.contains("."))) {
                        val fnMatch = Regex("""filename\*?=['"]?(?:UTF-\d['"]*)?([^'";]+)""").find(disposition)
                        if (fnMatch != null) {
                            fileName = fnMatch.groupValues[1].trim()
                        }
                    }

                    val format = when {
                        isZipMagic -> "DOCX"
                        isOle2Magic || isRtfMagic -> "DOC"
                        fileName.endsWith(".docx", true) -> "DOCX"
                        fileName.endsWith(".doc", true) || fileName.endsWith(".rtf", true) -> "DOC"
                        else -> return@use
                    }

                    if (format == "DOCX" && !fileName.endsWith(".docx", true)) {
                        fileName = "$fileName.docx"
                    } else if (format == "DOC" && !fileName.endsWith(".doc", true) && !fileName.endsWith(".rtf", true)) {
                        fileName = "$fileName.doc"
                    }

                    return@withContext DownloadedBookFile(
                        fileName = fileName,
                        format = format,
                        bytes = bytes
                    )
                }
            } catch (_: Exception) {}
        }

        throw IOException("Could not download '${item.title}' as MS Word eBook. Ensure sharing is 'Anyone with the link'.")
    }

    /**
     * Crawls a public Google Drive folder HTML to find files.
     */
    private suspend fun fetchFilesFromDriveFolder(folderId: String): List<DownloadedCourseFile> = withContext(Dispatchers.IO) {
        val discoveredFiles = fetchFolderFileList(folderId)
        if (discoveredFiles.isEmpty()) {
            throw IOException("No files found in Google Drive folder. Please verify the folder contains .xlsx, .csv, or Google Sheets files and that sharing is set to 'Anyone with the link'.")
        }
        return@withContext downloadAllDiscovered(discoveredFiles)
    }

    private fun parseFolderHtml(html: String, folderId: String): List<DiscoveredDriveFile> {
        val list = mutableListOf<DiscoveredDriveFile>()
        val seenIds = mutableSetOf<String>()

        // Pattern 1: <div class="flip-entry" id="entry-(ID)">...<div class="flip-entry-title">(TITLE)</div>
        val p1 = Pattern.compile("""id=["']entry-([a-zA-Z0-9_-]{15,})["'][^>]*>[\s\S]*?<div[^>]*class=["'][^"']*flip-entry-title[^"']*["'][^>]*>([^<]+)</div>""", Pattern.CASE_INSENSITIVE)
        val m1 = p1.matcher(html)
        while (m1.find()) {
            val id = m1.group(1) ?: continue
            val title = (m1.group(2) ?: "Course_${id.take(6)}").trim()
            if (id != folderId && seenIds.add(id)) {
                list.add(DiscoveredDriveFile(id, title))
            }
        }

        // Pattern 2: href=".../file/d/(ID)/..." with title or doc-title attribute
        val p2 = Pattern.compile("""(?:file/d/|id=)([a-zA-Z0-9_-]{15,})[^"'>]*["'][^>]*>[\s\S]*?(?:class=["'][^"']*doc-title[^"']*["'][^>]*>|aria-label=["'])([^<"']+)""", Pattern.CASE_INSENSITIVE)
        val m2 = p2.matcher(html)
        while (m2.find()) {
            val id = m2.group(1) ?: continue
            val rawTitle = (m2.group(2) ?: "Course_${id.take(6)}").trim()
            val cleanTitle = rawTitle.removePrefix("File: ").removePrefix("Spreadsheet: ").trim()
            if (id != folderId && seenIds.add(id)) {
                list.add(DiscoveredDriveFile(id, cleanTitle))
            }
        }

        // Pattern 3: JSON-like items inside embedded Javascript
        // e.g. ["ID","TITLE",...
        val p3 = Pattern.compile("""\["([a-zA-Z0-9_-]{25,})"\s*,\s*"([^"]+\.(?:xlsx|csv|tsv|json))"""", Pattern.CASE_INSENSITIVE)
        val m3 = p3.matcher(html)
        while (m3.find()) {
            val id = m3.group(1) ?: continue
            val title = (m3.group(2) ?: "Course_${id.take(6)}").trim()
            if (id != folderId && seenIds.add(id)) {
                list.add(DiscoveredDriveFile(id, title))
            }
        }

        // Pattern 4: Embedded folderview flip-entry items
        val p4 = Pattern.compile("""href=["'][^"']*file/d/([a-zA-Z0-9_-]{15,})/view[^"']*["'][\s\S]*?class=["'][^"']*flip-entry-title[^"']*["'][^>]*>([^<]+)<""", Pattern.CASE_INSENSITIVE)
        val m4 = p4.matcher(html)
        while (m4.find()) {
            val id = m4.group(1) ?: continue
            val title = (m4.group(2) ?: "File_${id.take(6)}").trim()
            if (id != folderId && seenIds.add(id)) {
                list.add(DiscoveredDriveFile(id, title))
            }
        }

        // Filter to supported formats or extensionless titles (which might be Google Sheets)
        return list.filter {
            val lower = it.title.lowercase()
            lower.endsWith(".xlsx") || lower.endsWith(".csv") || lower.endsWith(".tsv") ||
            lower.endsWith(".json") || !lower.contains(".")
        }
    }

    private suspend fun downloadAllDiscovered(files: List<DiscoveredDriveFile>): List<DownloadedCourseFile> {
        val downloaded = mutableListOf<DownloadedCourseFile>()
        for (item in files) {
            try {
                val lower = item.title.lowercase()
                val file = if (lower.endsWith(".csv") || lower.endsWith(".tsv")) {
                    downloadDriveFile(item.fileId, item.title)
                } else if (lower.endsWith(".json")) {
                    downloadDriveFile(item.fileId, item.title)
                } else {
                    // Try downloading as XLSX or Google Sheet Export
                    try {
                        downloadGoogleSheetAsXlsx(item.fileId, item.title)
                    } catch (_: Exception) {
                        downloadDriveFile(item.fileId, item.title)
                    }
                }
                downloaded.add(file)
            } catch (e: Exception) {
                // Ignore single file failures and continue downloading others
            }
        }
        if (downloaded.isEmpty()) {
            throw IOException("Failed to download files from Drive folder. Please verify files are accessible.")
        }
        return downloaded
    }

    /**
     * Downloads a file from Google Drive by its file ID.
     */
    private fun downloadDriveFile(fileId: String, preferredTitle: String? = null): DownloadedCourseFile {
        // Direct download URL
        val downloadUrl = "https://drive.google.com/uc?export=download&id=$fileId&confirm=t"
        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to download file from Google Drive (HTTP ${response.code}).")
            }

            val bodyBytes = response.body?.bytes() ?: throw IOException("Empty file received from Google Drive.")

            // Determine filename from Content-Disposition header if available
            val disposition = response.header("Content-Disposition")
            var resolvedName = preferredTitle
            if (resolvedName.isNullOrBlank() && disposition != null) {
                val fnMatch = Regex("""filename\*?=['"]?(?:UTF-\d['"]*)?([^'";]+)""").find(disposition)
                if (fnMatch != null) {
                    resolvedName = fnMatch.groupValues[1].trim()
                }
            }

            if (resolvedName.isNullOrBlank()) {
                // Inspect header bytes to detect zip/xlsx
                val isZip = bodyBytes.size > 4 && bodyBytes[0] == 0x50.toByte() && bodyBytes[1] == 0x4B.toByte()
                resolvedName = if (isZip) "Course_$fileId.xlsx" else "Course_$fileId.csv"
            }

            val isXlsx = resolvedName.endsWith(".xlsx", ignoreCase = true) ||
                (bodyBytes.size > 4 && bodyBytes[0] == 0x50.toByte() && bodyBytes[1] == 0x4B.toByte())
            val isCsv = resolvedName.endsWith(".csv", ignoreCase = true) || resolvedName.endsWith(".tsv", ignoreCase = true)
            val isJson = resolvedName.endsWith(".json", ignoreCase = true)

            return DownloadedCourseFile(
                fileName = resolvedName,
                bytes = bodyBytes,
                isExcel = isXlsx,
                isCsv = isCsv,
                isJson = isJson
            )
        }
    }

    /**
     * Exports a Google Sheet directly as XLSX.
     */
    private fun downloadGoogleSheetAsXlsx(sheetId: String, preferredTitle: String? = null): DownloadedCourseFile {
        val exportUrl = "https://docs.google.com/spreadsheets/d/$sheetId/export?format=xlsx"
        val request = Request.Builder()
            .url(exportUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                // Try CSV fallback if xlsx export fails
                return downloadGoogleSheetAsCsv(sheetId, preferredTitle)
            }
            val bodyBytes = response.body?.bytes() ?: throw IOException("Empty spreadsheet received from Google Sheets.")
            val finalName = if (!preferredTitle.isNullOrBlank()) {
                if (preferredTitle.endsWith(".xlsx", ignoreCase = true)) preferredTitle else "$preferredTitle.xlsx"
            } else {
                "Spreadsheet_$sheetId.xlsx"
            }

            return DownloadedCourseFile(
                fileName = finalName,
                bytes = bodyBytes,
                isExcel = true,
                isCsv = false,
                isJson = false
            )
        }
    }

    /**
     * Exports a Google Sheet directly as CSV.
     */
    private fun downloadGoogleSheetAsCsv(sheetId: String, preferredTitle: String? = null): DownloadedCourseFile {
        val exportUrl = "https://docs.google.com/spreadsheets/d/$sheetId/export?format=csv"
        val request = Request.Builder()
            .url(exportUrl)
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to export Google Sheet (HTTP ${response.code}). Ensure it is shared with 'Anyone with the link'.")
            }
            val bodyBytes = response.body?.bytes() ?: throw IOException("Empty response from Google Sheets.")
            val finalName = if (!preferredTitle.isNullOrBlank()) {
                if (preferredTitle.endsWith(".csv", ignoreCase = true)) preferredTitle else "$preferredTitle.csv"
            } else {
                "Spreadsheet_$sheetId.csv"
            }

            return DownloadedCourseFile(
                fileName = finalName,
                bytes = bodyBytes,
                isExcel = false,
                isCsv = true,
                isJson = false
            )
        }
    }

    /**
     * Downloads a direct web link (e.g. Published Google Sheet CSV or raw file).
     */
    private fun downloadDirectUrl(url: String): DownloadedCourseFile {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to download link (HTTP ${response.code}).")
            }
            val bytes = response.body?.bytes() ?: throw IOException("Empty response from URL.")
            val disposition = response.header("Content-Disposition")
            var filename = "Downloaded_Course.csv"
            if (disposition != null) {
                val fnMatch = Regex("""filename\*?=['"]?(?:UTF-\d['"]*)?([^'";]+)""").find(disposition)
                if (fnMatch != null) {
                    filename = fnMatch.groupValues[1].trim()
                }
            } else {
                val pathSegment = url.substringBefore("?").substringAfterLast("/")
                if (pathSegment.isNotBlank() && pathSegment.contains(".")) {
                    filename = pathSegment
                }
            }

            val isXlsx = filename.endsWith(".xlsx", ignoreCase = true) ||
                (bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte())
            val isCsv = filename.endsWith(".csv", ignoreCase = true) || filename.endsWith(".tsv", ignoreCase = true) || !isXlsx
            val isJson = filename.endsWith(".json", ignoreCase = true)

            return DownloadedCourseFile(
                fileName = filename,
                bytes = bytes,
                isExcel = isXlsx,
                isCsv = isCsv,
                isJson = isJson
            )
        }
    }
}
