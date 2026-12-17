package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SplitBackupBundle(
    val manifest: DriveBackupManifest,
    val manifestJson: String,
    val domainPayloads: Map<DriveBackupDomain, String>
)

data class DomainRestoreSummary(
    val restoredCoursesAndWords: Int = 0,
    val restoredQbRecords: Int = 0,
    val restoredArticlesAndSettings: Int = 0,
    val restoredBookAnnotations: Int = 0,
    val restoredDomains: Set<DriveBackupDomain> = emptySet()
) {
    val totalRestoredItems: Int
        get() = restoredCoursesAndWords + restoredQbRecords + restoredArticlesAndSettings + restoredBookAnnotations

    fun toSummaryMessage(): String {
        val parts = mutableListOf<String>()
        if (DriveBackupDomain.COURSES in restoredDomains) parts.add("Course Progress")
        if (DriveBackupDomain.QUESTION_BANK in restoredDomains) parts.add("Question Bank ($restoredQbRecords)")
        if (DriveBackupDomain.ARTICLES_AND_SETTINGS in restoredDomains) parts.add("Articles & Settings")
        if (DriveBackupDomain.BOOKS_ANNOTATIONS in restoredDomains) parts.add("Book Notes ($restoredBookAnnotations)")
        return if (parts.isEmpty()) {
            "Restore completed."
        } else {
            "Restored from Drive: ${parts.joinToString(", ")}"
        }
    }
}

/**
 * Generates and restores separate, self-contained JSON files per data domain:
 * 1. `backup_manifest.json`
 * 2. `course_progress.json`
 * 3. `question_bank_progress.json`
 * 4. `articles_and_settings.json`
 * 5. `books_annotations.json`
 */
class SplitDomainBackupHelper(
    private val context: Context,
    private val database: AppDatabase,
    private val backupManager: BackupManager
) {
    companion object {
        private const val TAG = "SplitDomainBackupHelper"
        private const val SCHEMA_VERSION = 1

        internal fun parseManifestJson(jsonStr: String, folderId: String = ""): DriveBackupManifest? {
            return try {
                val trimmed = jsonStr.trim()
                if (!trimmed.startsWith("{")) return null
                val root = JSONObject(trimmed)
                val timestamp = root.optLong("timestamp", 0L)
                if (timestamp <= 0L) return null

                val counts = root.optJSONObject("counts") ?: JSONObject()
                val filesArr = root.optJSONArray("files")
                val domains = mutableSetOf<DriveBackupDomain>()
                if (filesArr != null) {
                    for (i in 0 until filesArr.length()) {
                        val fName = filesArr.optString(i, "")
                        DriveBackupDomain.fromFileName(fName)?.let { domains.add(it) }
                    }
                }
                if (domains.isEmpty()) {
                    domains.addAll(DriveBackupDomain.entries)
                }

                DriveBackupManifest(
                    schemaVersion = root.optInt("schemaVersion", SCHEMA_VERSION),
                    timestamp = timestamp,
                    deviceName = root.optString("deviceName", ""),
                    accountEmail = root.optString("accountEmail", ""),
                    coursesCount = counts.optInt("courses", 0),
                    wordsCount = counts.optInt("words", 0),
                    ratedWordsCount = counts.optInt("ratedWords", 0),
                    qbProgressCount = counts.optInt("qbProgress", 0),
                    articlesCount = counts.optInt("articles", 0),
                    articleGroupsCount = counts.optInt("articleGroups", 0),
                    bookProgressCount = counts.optInt("bookProgress", 0),
                    bookAnnotationsCount = counts.optInt("bookAnnotations", 0),
                    availableDomains = domains,
                    folderId = folderId
                )
            } catch (e: Exception) {
                runCatching { Log.w(TAG, "Failed to parse backup_manifest.json: ${e.message}") }
                null
            }
        }

        internal fun buildManifestJson(manifest: DriveBackupManifest): String {
            val root = JSONObject().apply {
                put("app", "Memorizer")
                put("type", "memorizer_drive_manifest")
                put("schemaVersion", manifest.schemaVersion)
                put("timestamp", manifest.timestamp)
                put("deviceName", manifest.deviceName)
                put("accountEmail", manifest.accountEmail)
                put("counts", JSONObject().apply {
                    put("courses", manifest.coursesCount)
                    put("words", manifest.wordsCount)
                    put("ratedWords", manifest.ratedWordsCount)
                    put("qbProgress", manifest.qbProgressCount)
                    put("articles", manifest.articlesCount)
                    put("articleGroups", manifest.articleGroupsCount)
                    put("bookProgress", manifest.bookProgressCount)
                    put("bookAnnotations", manifest.bookAnnotationsCount)
                })
                val filesArr = JSONArray()
                manifest.availableDomains.forEach { filesArr.put(it.fileName) }
                put("files", filesArr)
            }
            return root.toString(2)
        }

        internal fun buildManifestFromMergedDomainPayloads(
            timestamp: Long,
            deviceName: String,
            accountEmail: String,
            domainPayloads: Map<DriveBackupDomain, String>
        ): Pair<DriveBackupManifest, String> {
            val coursesRoot = domainPayloads[DriveBackupDomain.COURSES]?.let { runCatching { JSONObject(it) }.getOrNull() }
            val qbRoot = domainPayloads[DriveBackupDomain.QUESTION_BANK]?.let { runCatching { JSONObject(it) }.getOrNull() }
            val artRoot = domainPayloads[DriveBackupDomain.ARTICLES_AND_SETTINGS]?.let { runCatching { JSONObject(it) }.getOrNull() }
            val bookRoot = domainPayloads[DriveBackupDomain.BOOKS_ANNOTATIONS]?.let { runCatching { JSONObject(it) }.getOrNull() }

            val coursesArr = coursesRoot?.optJSONArray("courses") ?: JSONArray()
            val wordsArr = coursesRoot?.optJSONArray("words") ?: JSONArray()
            val archivedArr = coursesRoot?.optJSONArray("archived_word_progress") ?: JSONArray()
            val ratedWordIds = HashSet<String>()
            fun collectRated(arr: JSONArray, idKey: String) {
                for (i in 0 until arr.length()) {
                    val w = arr.optJSONObject(i) ?: continue
                    val id = w.optString(idKey, "").ifBlank { w.optString("id", "") }.trim()
                    if (id.isEmpty()) continue
                    val st = w.optString("status", "unrated")
                    if ((!st.equals("unrated", true) && st.isNotBlank()) ||
                        w.optInt("timesReviewed", 0) > 0 ||
                        w.optInt("quizCorrectCount", 0) > 0 ||
                        w.optInt("quizIncorrectCount", 0) > 0 ||
                        w.optBoolean("isReported", false)
                    ) {
                        ratedWordIds.add(id)
                    }
                }
            }
            collectRated(wordsArr, "id")
            collectRated(archivedArr, "originalId")
            val ratedWordsCount = ratedWordIds.size

            val qbArr = qbRoot?.optJSONArray("progress") ?: JSONArray()
            val artArr = artRoot?.optJSONArray("articles") ?: JSONArray()
            val artGroupsArr = artRoot?.optJSONArray("articleBookGroups") ?: JSONArray()
            val booksArr = bookRoot?.optJSONArray("books") ?: JSONArray()
            val bmArr = bookRoot?.optJSONArray("bookmarks") ?: JSONArray()
            val hlArr = bookRoot?.optJSONArray("highlights") ?: JSONArray()
            val notesArr = bookRoot?.optJSONArray("notes") ?: JSONArray()

            val manifest = DriveBackupManifest(
                schemaVersion = SCHEMA_VERSION,
                timestamp = timestamp,
                deviceName = deviceName,
                accountEmail = accountEmail,
                coursesCount = coursesArr.length(),
                wordsCount = maxOf(wordsArr.length(), archivedArr.length(), ratedWordsCount),
                ratedWordsCount = ratedWordsCount,
                qbProgressCount = qbArr.length(),
                articlesCount = artArr.length(),
                articleGroupsCount = artGroupsArr.length(),
                bookProgressCount = booksArr.length(),
                bookAnnotationsCount = bmArr.length() + hlArr.length() + notesArr.length(),
                availableDomains = DriveBackupDomain.entries.toSet()
            )
            return manifest to buildManifestJson(manifest)
        }
    }

    /**
     * Checks whether the device has meaningful user study progress or saved content.
     * Used to detect fresh installs where restoring from Drive is especially helpful.
     */
    suspend fun hasMeaningfulLocalData(): Boolean = withContext(Dispatchers.IO) {
        try {
            val words = database.vocabularyDao().getAllWordsList()
            val ratedWords = words.count {
                it.status != "unrated" || it.timesReviewed > 0 || it.quizCorrectCount > 0 || it.quizIncorrectCount > 0 || it.isReported
            }
            if (ratedWords > 0) return@withContext true

            val archivedWords = runCatching { database.archivedWordProgressDao().getAll() }.getOrDefault(emptyList())
            if (archivedWords.isNotEmpty()) return@withContext true

            val qbAnswered = database.questionBankDao().getAllQuestionsList().count {
                it.status != "unrated" || it.timesAnswered > 0
            }
            if (qbAnswered > 0) return@withContext true

            val articles = database.articleDao().getAllArticlesList()
            if (articles.any { !it.id.startsWith("cat_art_") && !it.sourceUrl.startsWith("catalog:") }) {
                return@withContext true
            }

            val bookmarks = database.bookDao().getAllBookmarks().first()
            val highlights = database.bookDao().getAllHighlights().first()
            val notes = database.bookDao().getAllNotes().first()
            if (bookmarks.isNotEmpty() || highlights.isNotEmpty() || notes.isNotEmpty()) return@withContext true

            val examAttempts = database.examDao().getAllAttemptsList()
            if (examAttempts.isNotEmpty()) return@withContext true

            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Generates all 4 separate domain JSON payloads plus `backup_manifest.json`.
     */
    suspend fun buildAllDomainPayloads(
        userId: String = "1235",
        accountEmail: String = ""
    ): SplitBackupBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val deviceName = buildDeviceLabel()

        // 1. Course Progress payload
        val courses = database.courseDao().getAllCoursesList()
        val words = database.vocabularyDao().getAllWordsList()
        val archivedWords = try {
            database.archivedWordProgressDao().getAll()
        } catch (_: Exception) {
            emptyList()
        }
        val progress = database.userProgressDao().getProgressOnce(userId)
        val examAttemptsArr = backupManager.serializeExamAttemptsJsonArray()
        val examEnrollmentsArr = backupManager.serializeExamEnrollmentsJsonArray()
        val examQuestionFlagsObj = backupManager.serializeExamQuestionFlagsJsonObject()
        val courseProgressJson = buildCourseProgressJson(
            userId, now, courses, words, archivedWords, progress, examAttemptsArr, examEnrollmentsArr, examQuestionFlagsObj
        )

        // 2. Question Bank Progress payload (reusing standalone QB progress format)
        val qbProgressJson = backupManager.generateQbProgressJsonString()
        val qbProgressCount = try {
            JSONObject(qbProgressJson).optInt("count", 0)
        } catch (_: Exception) {
            0
        }

        // 3. Articles & Settings payload
        val articles = database.articleDao().getAllArticlesList()
        val articleGroups = try {
            database.articleBookGroupDao().getAllBookGroups().first()
        } catch (_: Exception) {
            emptyList()
        }
        val deletedArticles = try {
            database.deletedArticleDao().getAllDeletedEntities()
        } catch (_: Exception) {
            emptyList()
        }
        val userArticles = articles.filter { !it.id.startsWith("cat_art_") && !it.sourceUrl.startsWith("catalog:") }
        val articlesAndSettingsJson = buildArticlesAndSettingsJson(now, userArticles, articleGroups, deletedArticles)

        // 4. Books Annotations & Reading Progress payload
        val books = database.bookDao().getAllBooksList()
        val bookmarks = database.bookDao().getAllBookmarks().first()
        val highlights = database.bookDao().getAllHighlights().first()
        val notes = database.bookDao().getAllNotes().first()
        val booksAnnotationsJson = buildBooksAnnotationsJson(now, books, bookmarks, highlights, notes)

        val ratedWordsCount = words.count {
            it.status != "unrated" || it.timesReviewed > 0 || it.quizCorrectCount > 0 || it.quizIncorrectCount > 0 || it.isReported
        } + archivedWords.count {
            it.status != "unrated" || it.timesReviewed > 0 || it.quizCorrectCount > 0 || it.quizIncorrectCount > 0 || it.isReported
        }
        val manifest = DriveBackupManifest(
            schemaVersion = SCHEMA_VERSION,
            timestamp = now,
            deviceName = deviceName,
            accountEmail = accountEmail,
            coursesCount = courses.size,
            wordsCount = ratedWordsCount,
            ratedWordsCount = ratedWordsCount,
            qbProgressCount = qbProgressCount,
            articlesCount = userArticles.size,
            articleGroupsCount = articleGroups.size,
            bookProgressCount = books.size,
            bookAnnotationsCount = bookmarks.size + highlights.size + notes.size,
            availableDomains = DriveBackupDomain.entries.toSet()
        )
        val manifestJson = buildManifestJson(manifest)

        SplitBackupBundle(
            manifest = manifest,
            manifestJson = manifestJson,
            domainPayloads = mapOf(
                DriveBackupDomain.COURSES to courseProgressJson,
                DriveBackupDomain.QUESTION_BANK to qbProgressJson,
                DriveBackupDomain.ARTICLES_AND_SETTINGS to articlesAndSettingsJson,
                DriveBackupDomain.BOOKS_ANNOTATIONS to booksAnnotationsJson
            )
        )
    }

    /**
     * Restores `course_progress.json` using BackupManager's battle-tested course/word deduplication
     * and higher-progress preservation logic.
     */
    suspend fun restoreCourseProgressJson(jsonStr: String, userId: String = "1235"): Result<Int> {
        return backupManager.restoreFromFileContent(jsonStr, isJson = true, userId = userId)
    }

    /**
     * Restores `question_bank_progress.json` (also persists local qb_progress.json so future
     * Question Bank downloads automatically inherit the restored progress!).
     */
    suspend fun restoreQuestionBankProgressJson(jsonStr: String): Result<Int> {
        val result = backupManager.restoreQbProgressFromJsonString(jsonStr)
        // Treat empty QB progress file as 0 restored items rather than hard failure during multi-domain restore
        return if (result.isFailure && result.exceptionOrNull()?.message?.contains("No progress records") == true) {
            Result.success(0)
        } else {
            result
        }
    }

    /**
     * Restores `articles_and_settings.json`: articles (all metadata fields), article book groups,
     * deleted article titles, profile, and app/widget/notification/game settings.
     */
    suspend fun restoreArticlesAndSettingsJson(jsonStr: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val trimmed = jsonStr.trim()
            if (!trimmed.startsWith("{")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid articles & settings JSON"))
            }
            val root = JSONObject(trimmed)
            var restoredCount = 0

            // 1. Articles (full metadata)
            val articlesArr = root.optJSONArray("articles")
            if (articlesArr != null && articlesArr.length() > 0) {
                val existingArticles = database.articleDao().getAllArticlesList()
                val existingById = existingArticles.associateBy { it.id }
                val toInsert = mutableListOf<ArticleEntity>()
                for (i in 0 until articlesArr.length()) {
                    val obj = articlesArr.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    val content = obj.optString("content", "")
                    if (title.isBlank() && content.isBlank()) continue
                    val id = obj.optString("id", "").ifBlank { "art_restored_${System.currentTimeMillis()}_$i" }
                    val existing = existingById[id]
                    if (existing == null || content.length >= existing.content.length) {
                        toInsert.add(
                            ArticleEntity(
                                id = id,
                                title = title.ifBlank { "Article ${i + 1}" },
                                content = content,
                                author = obj.optString("author", "Unknown Author").ifBlank { "Unknown Author" },
                                courseId = obj.optString("courseId", "course_default").ifBlank { "course_default" },
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                                wordCount = obj.optInt("wordCount", content.split("\\s+".toRegex()).count { it.isNotBlank() }),
                                sourceUrl = obj.optString("sourceUrl", ""),
                                websiteName = obj.optString("websiteName", ""),
                                publishedDate = obj.optString("publishedDate", ""),
                                faviconUrl = obj.optString("faviconUrl", ""),
                                coverImageUrl = obj.optString("coverImageUrl", "")
                            )
                        )
                    }
                }
                if (toInsert.isNotEmpty()) {
                    database.articleDao().insertArticles(toInsert)
                    restoredCount += toInsert.size
                }
            }

            // 2. Article Book Groups
            val groupsArr = root.optJSONArray("articleBookGroups")
            if (groupsArr != null && groupsArr.length() > 0) {
                for (i in 0 until groupsArr.length()) {
                    val obj = groupsArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "")
                    val title = obj.optString("title", "")
                    if (id.isBlank() || title.isBlank()) continue
                    database.articleBookGroupDao().insertBookGroup(
                        ArticleBookGroupEntity(
                            id = id,
                            title = title,
                            subtitle = obj.optString("subtitle", ""),
                            articleIdsJson = obj.optString("articleIdsJson", "[]"),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                    restoredCount++
                }
            }

            // 3. Deleted article titles tombstone list
            val deletedArr = root.optJSONArray("deletedArticleTitles")
            if (deletedArr != null && deletedArr.length() > 0) {
                val deletedList = mutableListOf<DeletedArticleTitleEntity>()
                for (i in 0 until deletedArr.length()) {
                    val obj = deletedArr.optJSONObject(i) ?: continue
                    val norm = obj.optString("normalizedTitle", "")
                    if (norm.isNotBlank()) {
                        deletedList.add(
                            DeletedArticleTitleEntity(
                                normalizedTitle = norm,
                                originalTitle = obj.optString("originalTitle", ""),
                                deletedAt = obj.optLong("deletedAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
                if (deletedList.isNotEmpty()) {
                    database.deletedArticleDao().insertDeletedList(deletedList)
                }
            }

            // 4. Profile
            val profObj = root.optJSONObject("profile")
            if (profObj != null) {
                val profilePrefs = context.getSharedPreferences("memorizer_user_profile", Context.MODE_PRIVATE)
                val editor = profilePrefs.edit()
                val pName = profObj.optString("displayName", "")
                val pExam = profObj.optString("targetExam", "")
                val pGoal = profObj.optInt("dailyGoal", 20)
                val pBio = profObj.optString("bio", "")
                if (pName.isNotBlank()) editor.putString("display_name", pName)
                if (pExam.isNotBlank()) editor.putString("target_exam", pExam)
                if (pGoal > 0) editor.putInt("daily_goal", pGoal)
                if (pBio.isNotBlank()) editor.putString("bio", pBio)

                val b64 = profObj.optString("avatarBase64", "")
                if (b64.isNotBlank()) {
                    try {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        if (bytes.size <= 5 * 1024 * 1024) {
                            val avatarFile = File(context.filesDir, "profile_avatar.jpg")
                            avatarFile.writeBytes(bytes)
                            editor.putString("avatar_uri", Uri.fromFile(avatarFile).toString())
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to restore profile avatar: ${e.message}")
                    }
                }
                editor.apply()
                restoredCount++
            }

            // 5. App, Widget, Notification & Game settings
            val settingsObj = root.optJSONObject("settings")
            if (settingsObj != null) {
                backupManager.applySettingsFromJson(settingsObj)
                restoredCount++
            }

            Result.success(restoredCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Restores `books_annotations.json`: e-book reader preferences, reading progress,
     * bookmarks, highlights, and notes matched to local books by id, sourceRef, fileName, or title.
     */
    suspend fun restoreBooksAnnotationsJson(jsonStr: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val trimmed = jsonStr.trim()
            if (!trimmed.startsWith("{")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid books annotations JSON"))
            }
            val root = JSONObject(trimmed)
            var restoredCount = 0

            // Restore e-book reader preferences if present
            root.optJSONObject("readerPreferences")?.let { prefObj ->
                val prefs = context.getSharedPreferences("ebook_reader_prefs", Context.MODE_PRIVATE)
                val ed = prefs.edit()
                if (prefObj.has("font_size_sp")) ed.putFloat("font_size_sp", prefObj.optDouble("font_size_sp", 17.0).toFloat())
                if (prefObj.has("line_height_multiplier")) ed.putFloat("line_height_multiplier", prefObj.optDouble("line_height_multiplier", 1.65).toFloat())
                if (prefObj.has("theme_mode")) ed.putString("theme_mode", prefObj.optString("theme_mode", "PAPER"))
                if (prefObj.has("font_family")) ed.putString("font_family", prefObj.optString("font_family", "SERIF"))
                ed.apply()
            }

            val localBooks = database.bookDao().getAllBooksList()
            val byId = localBooks.associateBy { it.id }
            val bySourceRef = localBooks.filter { it.sourceRef.isNotBlank() }.associateBy { it.sourceRef }
            val byFileName = localBooks.filter { it.fileName.isNotBlank() }.associateBy { it.fileName.trim().lowercase() }
            val byTitle = localBooks.filter { it.title.isNotBlank() }.associateBy { it.title.trim().lowercase() }

            // Map backed-up bookId -> matched local BookEntity.id
            val bookIdRemap = mutableMapOf<String, String>()
            val booksArr = root.optJSONArray("books")
            if (booksArr != null) {
                for (i in 0 until booksArr.length()) {
                    val bObj = booksArr.optJSONObject(i) ?: continue
                    val backupId = bObj.optString("id", "")
                    val sourceRef = bObj.optString("sourceRef", "")
                    val fileName = bObj.optString("fileName", "").trim().lowercase()
                    val title = bObj.optString("title", "").trim().lowercase()

                    val matched = byId[backupId]
                        ?: (if (sourceRef.isNotBlank()) bySourceRef[sourceRef] else null)
                        ?: (if (fileName.isNotBlank()) byFileName[fileName] else null)
                        ?: (if (title.isNotBlank()) byTitle[title] else null)

                    if (matched != null) {
                        if (backupId.isNotBlank()) {
                            bookIdRemap[backupId] = matched.id
                        }
                        val lastReadPage = bObj.optInt("lastReadPage", 1)
                        val lastOpenedAt = bObj.optLong("lastOpenedAt", System.currentTimeMillis())
                        if (lastReadPage > 1 && lastReadPage != matched.lastReadPage) {
                            database.bookDao().updateReadingProgress(matched.id, lastReadPage, lastOpenedAt)
                            restoredCount++
                        }
                    }
                }
            }

            // Bookmarks
            val bmArr = root.optJSONArray("bookmarks")
            if (bmArr != null) {
                for (i in 0 until bmArr.length()) {
                    val obj = bmArr.optJSONObject(i) ?: continue
                    val rawBookId = obj.optString("bookId", "")
                    val targetBookId = bookIdRemap[rawBookId] ?: if (byId.containsKey(rawBookId)) rawBookId else null
                    if (targetBookId != null) {
                        val id = obj.optString("id", "").ifBlank { "bm_${targetBookId}_${obj.optInt("pageNumber", 1)}" }
                        database.bookDao().insertBookmark(
                            BookBookmarkEntity(
                                id = id,
                                bookId = targetBookId,
                                pageNumber = obj.optInt("pageNumber", 1),
                                title = obj.optString("title", ""),
                                snippet = obj.optString("snippet", ""),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        restoredCount++
                    }
                }
            }

            // Highlights
            val hlArr = root.optJSONArray("highlights")
            if (hlArr != null) {
                for (i in 0 until hlArr.length()) {
                    val obj = hlArr.optJSONObject(i) ?: continue
                    val rawBookId = obj.optString("bookId", "")
                    val targetBookId = bookIdRemap[rawBookId] ?: if (byId.containsKey(rawBookId)) rawBookId else null
                    if (targetBookId != null) {
                        val id = obj.optString("id", "").ifBlank { "hl_${System.currentTimeMillis()}_$i" }
                        database.bookDao().insertHighlight(
                            BookHighlightEntity(
                                id = id,
                                bookId = targetBookId,
                                pageNumber = obj.optInt("pageNumber", 1),
                                selectedText = obj.optString("selectedText", ""),
                                colorHex = obj.optString("colorHex", "#FDE047"),
                                startOffset = obj.optInt("startOffset", 0),
                                endOffset = obj.optInt("endOffset", 0),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        restoredCount++
                    }
                }
            }

            // Notes
            val notesArr = root.optJSONArray("notes")
            if (notesArr != null) {
                for (i in 0 until notesArr.length()) {
                    val obj = notesArr.optJSONObject(i) ?: continue
                    val rawBookId = obj.optString("bookId", "")
                    val targetBookId = bookIdRemap[rawBookId] ?: if (byId.containsKey(rawBookId)) rawBookId else null
                    if (targetBookId != null) {
                        val id = obj.optString("id", "").ifBlank { "note_${System.currentTimeMillis()}_$i" }
                        database.bookDao().insertNote(
                            BookNoteEntity(
                                id = id,
                                bookId = targetBookId,
                                pageNumber = obj.optInt("pageNumber", 1),
                                highlightId = obj.optString("highlightId", "").takeIf { it.isNotBlank() },
                                selectedText = obj.optString("selectedText", ""),
                                noteText = obj.optString("noteText", ""),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                        restoredCount++
                    }
                }
            }

            // Also cache latest books_annotations.json locally so user's notes snapshot is preserved
            try {
                File(context.filesDir, "last_restored_books_annotations.json").writeText(trimmed, Charsets.UTF_8)
            } catch (_: Exception) {}

            Result.success(restoredCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun buildCourseProgressJson(
        userId: String,
        timestamp: Long,
        courses: List<CourseEntity>,
        words: List<VocabularyWordEntity>,
        archivedItems: List<ArchivedWordProgressEntity>,
        progress: UserProgressEntity?,
        examAttemptsArr: JSONArray = JSONArray(),
        examEnrollmentsArr: JSONArray = JSONArray(),
        examQuestionFlagsObj: JSONObject = JSONObject()
    ): String {
        val courseMap = courses.associateBy { it.id }
        val root = JSONObject().apply {
            put("app", "Memorizer")
            put("type", "course_progress_backup")
            put("version", "4.0-id-only")
            put("userId", userId)
            put("timestamp", timestamp)
        }

        val coursesArray = JSONArray()
        courses.forEach { c ->
            coursesArray.put(JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("createdAt", c.createdAt)
            })
        }
        root.put("courses", coursesArray)

        // Anti-piracy ID-only backup: export only words with actual progress/quiz/flag state,
        // keyed strictly by word ID + course reference (never word/meaning/example/mnemonic text).
        val trackedWords = words.filter {
            (it.status.isNotBlank() && it.status != "unrated") ||
                it.timesReviewed > 0 ||
                it.quizCorrectCount > 0 ||
                it.quizIncorrectCount > 0 ||
                it.isReported
        }
        val flaggedIds = JSONArray()
        val wordsArray = JSONArray()
        trackedWords.forEach { w ->
            wordsArray.put(JSONObject().apply {
                put("id", w.id)
                put("courseId", w.courseId)
                put("courseTitle", courseMap[w.courseId]?.title ?: "")
                put("status", w.status)
                put("timesReviewed", w.timesReviewed)
                put("lastReviewedAt", w.lastReviewedAt)
                put("lastQuizStatus", w.lastQuizStatus ?: "not_studied")
                put("quizCorrectCount", w.quizCorrectCount)
                put("quizIncorrectCount", w.quizIncorrectCount)
                put("isReported", w.isReported)
                put("reportReason", w.reportReason ?: "")
            })
            if (w.isReported) flaggedIds.put(w.id)
        }
        root.put("words", wordsArray)
        root.put("flaggedWordIds", flaggedIds)

        val pToSave = progress ?: UserProgressEntity(
            userId = userId,
            totalWords = words.size,
            knowCount = words.count { it.status.equals("know", ignoreCase = true) },
            confusionCount = words.count { it.status.equals("confusion", ignoreCase = true) },
            dontKnowCount = words.count { it.status.equals("dont_know", ignoreCase = true) },
            unratedCount = words.count { it.status.equals("unrated", ignoreCase = true) },
            streakDays = 1,
            quizCompleted = words.count { it.quizCorrectCount > 0 || (it.lastQuizStatus != null && it.lastQuizStatus != "not_studied") },
            quizTotalScore = words.sumOf { it.quizCorrectCount }
        )
        root.put("progress", JSONObject().apply {
            put("userId", pToSave.userId)
            put("totalWords", pToSave.totalWords)
            put("knowCount", pToSave.knowCount)
            put("confusionCount", pToSave.confusionCount)
            put("dontKnowCount", pToSave.dontKnowCount)
            put("unratedCount", pToSave.unratedCount)
            put("streakDays", pToSave.streakDays)
            put("quizCompleted", pToSave.quizCompleted)
            put("quizTotalScore", pToSave.quizTotalScore)
        })

        val archivedArr = JSONArray()
        archivedItems.forEach { arch ->
            archivedArr.put(JSONObject().apply {
                put("id", arch.id)
                put("originalId", arch.originalId)
                put("courseId", arch.courseId)
                put("status", arch.status)
                put("timesReviewed", arch.timesReviewed)
                put("lastReviewedAt", arch.lastReviewedAt)
                put("isReported", arch.isReported)
                put("reportReason", arch.reportReason ?: "")
                put("lastQuizStatus", arch.lastQuizStatus ?: "not_studied")
                put("quizCorrectCount", arch.quizCorrectCount)
                put("quizIncorrectCount", arch.quizIncorrectCount)
                put("archivedAt", arch.archivedAt)
            })
        }
        root.put("archived_word_progress", archivedArr)
        root.put("examAttempts", examAttemptsArr)
        root.put("examEnrollments", examEnrollmentsArr)
        root.put("examQuestionFlags", examQuestionFlagsObj)
        root.put("deletedTombstones", DeletedProgressTombstones.loadJson(context))

        return root.toString(2)
    }

    private fun buildArticlesAndSettingsJson(
        timestamp: Long,
        articles: List<ArticleEntity>,
        articleGroups: List<ArticleBookGroupEntity>,
        deletedArticles: List<DeletedArticleTitleEntity>
    ): String {
        val root = JSONObject().apply {
            put("app", "Memorizer")
            put("type", "articles_and_settings_backup")
            put("version", "1.0")
            put("timestamp", timestamp)
        }

        val articlesArr = JSONArray()
        articles
            .filter { !it.id.startsWith("cat_art_") && !it.sourceUrl.startsWith("catalog:") }
            .forEach { a ->
                articlesArr.put(JSONObject().apply {
                    put("id", a.id)
                    put("title", a.title)
                    put("content", a.content)
                    put("author", a.author)
                    put("courseId", a.courseId)
                    put("createdAt", a.createdAt)
                    put("wordCount", a.wordCount)
                    put("sourceUrl", a.sourceUrl)
                    put("websiteName", a.websiteName)
                    put("publishedDate", a.publishedDate)
                    put("faviconUrl", a.faviconUrl)
                    put("coverImageUrl", a.coverImageUrl)
                })
            }
        root.put("articles", articlesArr)

        val groupsArr = JSONArray()
        articleGroups.forEach { g ->
            groupsArr.put(JSONObject().apply {
                put("id", g.id)
                put("title", g.title)
                put("subtitle", g.subtitle)
                put("articleIdsJson", g.articleIdsJson)
                put("createdAt", g.createdAt)
                put("updatedAt", g.updatedAt)
            })
        }
        root.put("articleBookGroups", groupsArr)

        val deletedArr = JSONArray()
        deletedArticles.forEach { d ->
            deletedArr.put(JSONObject().apply {
                put("normalizedTitle", d.normalizedTitle)
                put("originalTitle", d.originalTitle)
                put("deletedAt", d.deletedAt)
            })
        }
        root.put("deletedArticleTitles", deletedArr)

        // Profile
        val profilePrefs = context.getSharedPreferences("memorizer_user_profile", Context.MODE_PRIVATE)
        val profileObj = JSONObject().apply {
            put("displayName", profilePrefs.getString("display_name", "User #1235") ?: "User #1235")
            put("targetExam", profilePrefs.getString("target_exam", "GRE / IELTS") ?: "GRE / IELTS")
            put("dailyGoal", profilePrefs.getInt("daily_goal", 20))
            put("bio", profilePrefs.getString("bio", "") ?: "")
        }
        val avatarFile = File(context.filesDir, "profile_avatar.jpg")
        if (avatarFile.exists() && avatarFile.length() in 1..(3 * 1024 * 1024)) {
            try {
                profileObj.put("avatarBase64", Base64.encodeToString(avatarFile.readBytes(), Base64.NO_WRAP))
            } catch (_: Exception) {}
        }
        root.put("profile", profileObj)

        // App, Widget, Notification & Game settings
        root.put("settings", backupManager.buildSettingsJson())

        return root.toString(2)
    }

    private fun buildBooksAnnotationsJson(
        timestamp: Long,
        books: List<BookEntity>,
        bookmarks: List<BookBookmarkEntity>,
        highlights: List<BookHighlightEntity>,
        notes: List<BookNoteEntity>
    ): String {
        val root = JSONObject().apply {
            put("app", "Memorizer")
            put("type", "books_annotations_backup")
            put("version", "1.0")
            put("timestamp", timestamp)
        }

        val booksArr = JSONArray()
        books.forEach { b ->
            booksArr.put(JSONObject().apply {
                put("id", b.id)
                put("title", b.title)
                put("author", b.author)
                put("subject", b.subject)
                put("format", b.format)
                put("fileName", b.fileName)
                put("sourceType", b.sourceType)
                put("sourceRef", b.sourceRef)
                put("totalPages", b.totalPages)
                put("lastReadPage", b.lastReadPage)
                put("lastOpenedAt", b.lastOpenedAt)
            })
        }
        root.put("books", booksArr)

        val bmArr = JSONArray()
        bookmarks.forEach { bm ->
            bmArr.put(JSONObject().apply {
                put("id", bm.id)
                put("bookId", bm.bookId)
                put("pageNumber", bm.pageNumber)
                put("title", bm.title)
                put("snippet", bm.snippet)
                put("createdAt", bm.createdAt)
            })
        }
        root.put("bookmarks", bmArr)

        val hlArr = JSONArray()
        highlights.forEach { hl ->
            hlArr.put(JSONObject().apply {
                put("id", hl.id)
                put("bookId", hl.bookId)
                put("pageNumber", hl.pageNumber)
                put("selectedText", hl.selectedText)
                put("colorHex", hl.colorHex)
                put("startOffset", hl.startOffset)
                put("endOffset", hl.endOffset)
                put("createdAt", hl.createdAt)
            })
        }
        root.put("highlights", hlArr)

        val notesArr = JSONArray()
        notes.forEach { n ->
            notesArr.put(JSONObject().apply {
                put("id", n.id)
                put("bookId", n.bookId)
                put("pageNumber", n.pageNumber)
                put("highlightId", n.highlightId ?: "")
                put("selectedText", n.selectedText)
                put("noteText", n.noteText)
                put("createdAt", n.createdAt)
                put("updatedAt", n.updatedAt)
            })
        }
        root.put("notes", notesArr)

        val readerPrefs = context.getSharedPreferences("ebook_reader_prefs", Context.MODE_PRIVATE)
        root.put("readerPreferences", JSONObject().apply {
            put("font_size_sp", readerPrefs.getFloat("font_size_sp", 17f).toDouble())
            put("line_height_multiplier", readerPrefs.getFloat("line_height_multiplier", 1.65f).toDouble())
            put("theme_mode", readerPrefs.getString("theme_mode", "PAPER") ?: "PAPER")
            put("font_family", readerPrefs.getString("font_family", "SERIF") ?: "SERIF")
        })

        return root.toString(2)
    }

    fun buildDeviceLabel(): String {
        val brand = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        return when {
            model.isBlank() -> "Android Device"
            brand.isNotBlank() && !model.startsWith(brand, ignoreCase = true) -> "$brand $model"
            else -> model
        }
    }
}
