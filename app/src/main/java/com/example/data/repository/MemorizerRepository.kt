package com.example.data.repository

import android.content.Context
import com.example.data.backup.BackupManager
import com.example.data.local.AppDatabase
import com.example.data.model.ArticleBookGroupEntity
import com.example.data.model.ArticleEntity
import com.example.data.model.DeletedArticleTitleEntity
import com.example.data.model.CourseEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.QbProgressRecord
import com.example.data.model.UserProgressEntity
import com.example.data.model.VocabularyWordEntity
import com.example.data.model.ArchivedWordProgressEntity
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import com.example.data.parser.ArticleParser
import com.example.data.parser.ExamExcelImportResult
import com.example.data.parser.ExamExcelParser
import com.example.data.parser.FileParsers
import com.example.data.supabase.SupabaseSyncService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

import com.example.data.sync.GoogleDriveSyncService
import java.io.ByteArrayInputStream
import java.util.UUID

data class CourseSyncDetail(
    val courseId: String,
    val courseTitle: String,
    val updatedCount: Int,
    val newCount: Int,
    val totalWords: Int
)

data class CatalogCourseSyncOutcome(
    val detail: CourseSyncDetail,
    val contentSha256: String,
    val updated: Boolean
)

data class CatalogQbSyncOutcome(
    val bankName: String,
    val questionCount: Int,
    val contentSha256: String,
    val updated: Boolean
)

data class CatalogArticleSyncOutcome(
    val article: ArticleEntity,
    val contentSha256: String,
    val updated: Boolean
)

data class CatalogExamSyncOutcome(
    val result: ExamExcelImportResult,
    val contentSha256: String,
    val updated: Boolean
)

data class DriveSyncSummary(
    val totalCourses: Int,
    val totalUpdatedWords: Int,
    val totalAddedWords: Int,
    val courseDetails: List<CourseSyncDetail>,
    val timestamp: Long = System.currentTimeMillis()
)

data class LocalCourseFileInput(
    val fileName: String,
    val bytes: ByteArray
)

class MemorizerRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context)
) {
    val backupManager = BackupManager(context, database)
    val supabaseService = SupabaseSyncService(context)
    private val prefs = context.getSharedPreferences("memorizer_prefs", Context.MODE_PRIVATE)

    val allWords: Flow<List<VocabularyWordEntity>> = database.vocabularyDao().getAllWords()
    val distinctGroups: Flow<List<String>> = database.vocabularyDao().getDistinctGroups()
    val allCourses: Flow<List<CourseEntity>> = database.courseDao().getAllCourses()
    val allArticles: Flow<List<ArticleEntity>> = database.articleDao().getAllArticles()
    val allArticleBookGroups: Flow<List<ArticleBookGroupEntity>> = database.articleBookGroupDao().getAllBookGroups()
    val allQuestions: Flow<List<QuestionBankEntity>> = database.questionBankDao().getAllQuestions()
    val allExamCourses: Flow<List<ExamCourseEntity>> = database.examDao().getAllExamCourses()
    val allExams: Flow<List<ExamEntity>> = database.examDao().getAllExams()
    val allExamAttempts: Flow<List<ExamAttemptEntity>> = database.examDao().getAllAttempts()

    fun getQuestionsForExam(examId: String): Flow<List<ExamQuestionEntity>> =
        database.examDao().getQuestionsForExam(examId)

    suspend fun getQuestionsForExamList(examId: String): List<ExamQuestionEntity> = withContext(Dispatchers.IO) {
        database.examDao().getQuestionsForExamList(examId)
    }

    suspend fun getQuestionsForExamsList(examIds: List<String>): List<ExamQuestionEntity> = withContext(Dispatchers.IO) {
        if (examIds.isEmpty()) return@withContext emptyList()
        examIds.distinct().chunked(500).flatMap { chunk ->
            database.examDao().getQuestionsForExamsList(chunk)
        }
    }

    suspend fun getAllCoursesList(): List<CourseEntity> = withContext(Dispatchers.IO) {
        database.courseDao().getAllCoursesList()
    }

    suspend fun getDistinctQbBankNamesList(): List<String> = withContext(Dispatchers.IO) {
        database.questionBankDao().getDistinctBankNamesList()
    }

    suspend fun getAllArticlesList(): List<ArticleEntity> = withContext(Dispatchers.IO) {
        database.articleDao().getAllArticlesList()
    }

    suspend fun getAllExamCoursesList(): List<ExamCourseEntity> = withContext(Dispatchers.IO) {
        database.examDao().getAllExamCoursesList()
    }

    suspend fun getAllExamsList(): List<ExamEntity> = withContext(Dispatchers.IO) {
        database.examDao().getAllExamsList()
    }

    suspend fun getExamsByCourseIdList(courseId: String): List<ExamEntity> = withContext(Dispatchers.IO) {
        database.examDao().getAllExamsList().filter { exam ->
            val cids = exam.effectiveCourseIds()
            courseId in cids || cids.any { cid ->
                com.example.data.firebase.PackageAccessResolver.anyIdMatches(courseId, listOf(cid))
            }
        }
    }

    fun getWordsForCourse(courseId: String): Flow<List<VocabularyWordEntity>> =
        if (courseId == "all") database.vocabularyDao().getAllWords()
        else database.vocabularyDao().getWordsByCourse(courseId)

    fun getDistinctGroupsForCourse(courseId: String): Flow<List<String>> =
        if (courseId == "all") database.vocabularyDao().getDistinctGroups()
        else database.vocabularyDao().getDistinctGroupsByCourse(courseId)

    fun getProgress(userId: String): Flow<UserProgressEntity?> =
        database.userProgressDao().getProgress(userId)

    init {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Remove any legacy bundled sample courses so only active Admin courses exist
                val defaultCourseIds = listOf("course_gre_essential", "course_ielts_academic", "course_bilingual_daily")
                defaultCourseIds.forEach { defId ->
                    database.vocabularyDao().deleteWordsByCourse(defId)
                    database.courseDao().deleteCourseById(defId)
                }
            } catch (_: Exception) {}
        }
    }

    suspend fun seedSampleData(force: Boolean = false) = withContext(Dispatchers.IO) {
        refreshProgressAndSync("1235")
    }

    suspend fun seedInitialData() = seedSampleData(force = false)

    suspend fun createCourse(title: String, description: String? = null, headersJson: String? = null): CourseEntity = withContext(Dispatchers.IO) {
        val id = "course_" + System.currentTimeMillis()
        val course = CourseEntity(
            id = id,
            title = title,
            description = description,
            columnHeadersJson = headersJson
        )
        database.courseDao().insertCourse(course)
        course
    }

    suspend fun updateCourseTitle(courseId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val oldTitle = database.courseDao().getCourseById(courseId)?.title
        database.courseDao().updateCourseTitle(courseId, newTitle)
        com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, courseId, oldTitle)
        com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, courseId, newTitle)
    }

    suspend fun deleteCourse(courseId: String, keepProgress: Boolean = true, userId: String = "1235") = withContext(Dispatchers.IO) {
        val course = database.courseDao().getCourseById(courseId)
        if (keepProgress) {
            val words = database.vocabularyDao().getWordsListByCourse(courseId)
            if (words.isNotEmpty()) {
                val archived = words.map { w ->
                    ArchivedWordProgressEntity(
                        id = "${courseId}_${w.id}",
                        originalId = w.id,
                        word = w.word,
                        normalizedWord = w.word.lowercase().trim(),
                        courseId = courseId,
                        status = w.status,
                        timesReviewed = w.timesReviewed,
                        lastReviewedAt = w.lastReviewedAt,
                        isReported = w.isReported,
                        reportReason = w.reportReason,
                        lastQuizStatus = w.lastQuizStatus,
                        quizCorrectCount = w.quizCorrectCount,
                        quizIncorrectCount = w.quizIncorrectCount
                    )
                }
                database.archivedWordProgressDao().insertAll(archived)
            }
            com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, courseId, course?.title)
        } else {
            database.archivedWordProgressDao().deleteByCourse(courseId)
            com.example.data.backup.DeletedProgressTombstones.markCourseDeleted(context, courseId, course?.title)
        }
        database.courseDao().deleteCourseById(courseId)
        database.vocabularyDao().deleteWordsByCourse(courseId)
        refreshProgressAndSync(userId)
    }

    suspend fun saveArticle(
        title: String,
        content: String,
        author: String = "Unknown Author",
        courseId: String = "course_default",
        articleId: String? = null,
        sourceUrl: String = "",
        websiteName: String = "",
        publishedDate: String = "",
        faviconUrl: String = "",
        coverImageUrl: String = ""
    ): ArticleEntity = withContext(Dispatchers.IO) {
        val id = articleId ?: ("user_art_" + System.currentTimeMillis())
        val existing = if (articleId != null) database.articleDao().getArticleById(articleId) else null
        val count = content.split("\\s+".toRegex()).count { it.isNotBlank() }
        val article = ArticleEntity(
            id = id,
            title = title.ifBlank { "Untitled Article" },
            content = content,
            author = author.ifBlank { "Unknown Author" },
            courseId = courseId,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            wordCount = count,
            sourceUrl = sourceUrl.ifBlank { existing?.sourceUrl ?: "" },
            websiteName = websiteName.ifBlank { existing?.websiteName ?: "" },
            publishedDate = publishedDate.ifBlank { existing?.publishedDate ?: "" },
            faviconUrl = faviconUrl.ifBlank { existing?.faviconUrl ?: "" },
            coverImageUrl = coverImageUrl.ifBlank { existing?.coverImageUrl ?: "" }
        )
        database.deletedArticleDao().removeDeleted(article.title.trim().lowercase())
        database.articleDao().insertArticle(article)
        article
    }

    suspend fun saveParsedArticlesBatch(
        items: List<com.example.data.parser.ParsedArticleItem>,
        courseId: String = "course_default"
    ): List<ArticleEntity> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val entities = items.mapIndexed { index, item ->
            val count = item.content.split("\\s+".toRegex()).count { it.isNotBlank() }
            ArticleEntity(
                id = "user_art_${now}_$index",
                title = item.title.ifBlank { "Article ${index + 1}" },
                content = item.content,
                author = item.author.ifBlank { "Anonymous Author" },
                courseId = courseId,
                createdAt = now + (items.size - index),
                wordCount = count,
                sourceUrl = item.sourceUrl,
                websiteName = item.websiteName,
                publishedDate = item.publishedDate,
                faviconUrl = item.faviconUrl,
                coverImageUrl = item.coverImageUrl
            )
        }
        if (entities.isNotEmpty()) {
            entities.forEach { database.deletedArticleDao().removeDeleted(it.title.trim().lowercase()) }
            database.articleDao().insertArticles(entities)
        }
        entities
    }

    suspend fun saveArticleBookGroup(group: ArticleBookGroupEntity) = withContext(Dispatchers.IO) {
        database.articleBookGroupDao().insertBookGroup(group)
    }

    suspend fun deleteArticleBookGroup(id: String) = withContext(Dispatchers.IO) {
        database.articleBookGroupDao().deleteBookGroupById(id)
    }

    suspend fun saveArticles(articles: List<ArticleEntity>) = withContext(Dispatchers.IO) {
        database.articleDao().insertArticles(articles)
    }

    fun getArticleSyncUrl(): String {
        return prefs.getString("article_sync_url", "") ?: ""
    }

    fun setArticleSyncUrl(url: String) {
        prefs.edit().putString("article_sync_url", url).apply()
    }

    suspend fun deleteArticle(articleId: String) = withContext(Dispatchers.IO) {
        val existing = database.articleDao().getArticleById(articleId)
        if (existing != null) {
            val norm = existing.title.trim().lowercase()
            database.deletedArticleDao().insertDeleted(
                DeletedArticleTitleEntity(normalizedTitle = norm, originalTitle = existing.title)
            )
        }
        database.articleDao().deleteArticleById(articleId)
    }

    data class ArticleSyncSummary(
        val updatedCount: Int,
        val addedCount: Int,
        val skippedDeletedCount: Int,
        val totalProcessed: Int
    )

    suspend fun syncArticlesFromSource(source: String): Result<ArticleSyncSummary> = withContext(Dispatchers.IO) {
        try {
            val trimmedSource = source.trim()
            val contentText = if (trimmedSource.startsWith("http://") || trimmedSource.startsWith("https://") || trimmedSource.contains("docs.google.com")) {
                setArticleSyncUrl(trimmedSource)
                val fetchRes = ArticleParser.fetchGoogleDocText(trimmedSource)
                fetchRes.getOrThrow()
            } else {
                trimmedSource
            }

            val parsedArticles = ArticleParser.parseArticles(contentText)
            if (parsedArticles.isEmpty()) {
                return@withContext Result.failure(Exception("No valid articles found in document."))
            }

            val deletedTitles = database.deletedArticleDao().getAllDeletedNormalizedTitles().toSet()
            val existingArticles = database.articleDao().getAllArticlesList()
            val existingMap = existingArticles.associateBy { it.title.trim().lowercase() }

            var updatedCount = 0
            var addedCount = 0
            var skippedDeletedCount = 0

            parsedArticles.forEachIndexed { idx, item ->
                val normTitle = item.title.trim().lowercase()
                if (deletedTitles.contains(normTitle)) {
                    // Deleted article - strictly ignore and never re-sync!
                    skippedDeletedCount++
                } else if (existingMap.containsKey(normTitle)) {
                    // Match found! Update content and author
                    val existing = existingMap[normTitle]!!
                    val count = item.content.split("\\s+".toRegex()).count { it.isNotBlank() }
                    val updated = existing.copy(
                        title = item.title,
                        content = item.content,
                        author = item.author,
                        wordCount = count
                    )
                    database.articleDao().insertArticle(updated)
                    updatedCount++
                } else {
                    // New article!
                    val count = item.content.split("\\s+".toRegex()).count { it.isNotBlank() }
                    val newEntity = ArticleEntity(
                        id = "user_art_${System.currentTimeMillis()}_$idx",
                        title = item.title,
                        content = item.content,
                        author = item.author,
                        courseId = "course_default",
                        wordCount = count
                    )
                    database.articleDao().insertArticle(newEntity)
                    addedCount++
                }
            }

            Result.success(
                ArticleSyncSummary(
                    updatedCount = updatedCount,
                    addedCount = addedCount,
                    skippedDeletedCount = skippedDeletedCount,
                    totalProcessed = parsedArticles.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateWordStatus(id: String, status: String, userId: String = "1235") = withContext(Dispatchers.IO) {
        database.vocabularyDao().updateWordStatus(id, status)
        database.vocabularyDao().getWordById(id)?.let { w ->
            val cTitle = database.courseDao().getCourseById(w.courseId)?.title
            com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, w.courseId, cTitle)
        }
        refreshProgressAndSync(userId)
    }

    suspend fun addWord(word: VocabularyWordEntity, userId: String = "1235") = withContext(Dispatchers.IO) {
        database.vocabularyDao().insertWord(word)
        refreshProgressAndSync(userId)
    }

    suspend fun updateWord(word: VocabularyWordEntity, userId: String = "1235") = withContext(Dispatchers.IO) {
        database.vocabularyDao().updateWord(word)
        refreshProgressAndSync(userId)
    }

    suspend fun reportWord(id: String, isReported: Boolean = true, reason: String? = null, userId: String = "1235") = withContext(Dispatchers.IO) {
        database.vocabularyDao().reportWord(id, isReported, reason)
        refreshProgressAndSync(userId)
    }

    suspend fun deleteWord(id: String, userId: String = "1235") = withContext(Dispatchers.IO) {
        database.vocabularyDao().deleteWordById(id)
        refreshProgressAndSync(userId)
    }

    suspend fun deleteWords(ids: List<String>, userId: String = "1235") = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        database.vocabularyDao().deleteWordsByIds(ids)
        refreshProgressAndSync(userId)
    }

    suspend fun updateGroupForWords(ids: List<String>, newGroup: String, userId: String = "1235") = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        database.vocabularyDao().updateGroupForWords(ids, newGroup.trim())
    }

    suspend fun moveWordsToCourse(ids: List<String>, newCourseId: String, userId: String = "1235") = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        database.vocabularyDao().moveWordsToCourse(ids, newCourseId)
        refreshProgressAndSync(userId)
    }

    suspend fun updateStatusForWords(ids: List<String>, newStatus: String, userId: String = "1235") = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        database.vocabularyDao().updateStatusForWords(ids, newStatus)
        refreshProgressAndSync(userId)
    }

    suspend fun recordWordQuizAnswer(wordId: String, isCorrect: Boolean, userId: String = "1235") = withContext(Dispatchers.IO) {
        val quizStatus = if (isCorrect) "correct" else "incorrect"
        database.vocabularyDao().recordQuizAttempt(wordId, quizStatus, isCorrect)
        // Quiz answers maintain their own dedicated stats (quizCorrectCount, quizIncorrectCount, lastQuizStatus)
        // and do not change flashcard rating status (know/confusion/dont_know/unrated)
    }

    suspend fun addQuestionBankItem(item: QuestionBankEntity) = withContext(Dispatchers.IO) {
        database.questionBankDao().insertQuestion(item)
    }

    suspend fun deleteQuestionBankItem(id: String) = withContext(Dispatchers.IO) {
        database.questionBankDao().deleteQuestionById(id)
    }

    suspend fun deleteQuestionBankItems(ids: List<String>) = withContext(Dispatchers.IO) {
        if (ids.isNotEmpty()) {
            database.questionBankDao().deleteQuestionsByIds(ids)
        }
    }

    suspend fun clearAllQuestionBank(keepProgress: Boolean = true) = withContext(Dispatchers.IO) {
        val bankNames = database.questionBankDao().getDistinctBankNamesList()
            .map { it.ifBlank { "General QB" } }
            .distinct()
        if (keepProgress) {
            try {
                backupManager.saveQbProgressBackupFile()
            } catch (_: Exception) {}
            bankNames.forEach { bank ->
                com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, bank)
            }
        } else {
            bankNames.forEach { bank ->
                com.example.data.backup.DeletedProgressTombstones.markBankDeleted(context, bank)
                try {
                    backupManager.removeBankFromQbProgressBackup(bank)
                } catch (_: Exception) {}
            }
        }
        database.questionBankDao().clearAll()
    }

    suspend fun updateQuestionStatus(id: String, status: String) = withContext(Dispatchers.IO) {
        database.questionBankDao().updateQuestionStatus(id, status, System.currentTimeMillis())
        database.questionBankDao().getQuestionById(id)?.let { q ->
            com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, q.bankName.ifBlank { "General QB" })
        }
        try {
            backupManager.saveQbProgressBackupFile()
        } catch (_: Exception) {}
    }

    suspend fun deleteQuestionsByBankName(bankName: String, keepProgress: Boolean = true) = withContext(Dispatchers.IO) {
        val resolvedBank = bankName.ifBlank { "General QB" }
        if (keepProgress) {
            try {
                backupManager.saveQbProgressBackupFile()
            } catch (_: Exception) {}
            com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, resolvedBank)
        } else {
            com.example.data.backup.DeletedProgressTombstones.markBankDeleted(context, resolvedBank)
            try {
                backupManager.removeBankFromQbProgressBackup(resolvedBank)
            } catch (_: Exception) {}
        }
        database.questionBankDao().deleteQuestionsByBankName(bankName)
    }

    suspend fun renameBank(oldBankName: String, newBankName: String) = withContext(Dispatchers.IO) {
        database.questionBankDao().renameBank(oldBankName, newBankName)
    }

    suspend fun updateQuestionBankItem(item: QuestionBankEntity) = withContext(Dispatchers.IO) {
        database.questionBankDao().insertQuestions(listOf(item))
    }

    suspend fun recordQuizResult(score: Int, total: Int, userId: String = "1235") = withContext(Dispatchers.IO) {
        val current = database.userProgressDao().getProgressOnce(userId) ?: UserProgressEntity(userId)
        val updated = current.copy(
            quizCompleted = current.quizCompleted + 1,
            quizTotalScore = current.quizTotalScore + score
        )
        database.userProgressDao().insertOrUpdate(updated)
        // Auto-backup only occurs strictly at 02:00 AM as scheduled
        supabaseService.syncProgressRecord(updated)
    }

    suspend fun refreshProgressAndSync(userId: String = "1235") = withContext(Dispatchers.IO) {
        val words = database.vocabularyDao().getAllWordsList()
        val current = database.userProgressDao().getProgressOnce(userId) ?: UserProgressEntity(userId)
        val updated = current.copy(
            totalWords = words.size,
            knowCount = words.count { it.status == "know" },
            confusionCount = words.count { it.status == "confusion" },
            dontKnowCount = words.count { it.status == "dont_know" },
            unratedCount = words.count { it.status == "unrated" }
        )
        database.userProgressDao().insertOrUpdate(updated)

        // Supabase cloud sync (file backup runs strictly at 02:00 AM or on manual user request)
        supabaseService.syncProgressRecord(updated)
    }

    suspend fun importCourseFile(content: String, isJson: Boolean, courseId: String = "course_default", userId: String = "1235"): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val words = if (isJson) {
                FileParsers.parseJsonCourse(content, courseId)
            } else {
                FileParsers.parseCourseCsv(content, courseId)
            }
            if (words.isNotEmpty()) {
                // If not JSON, extract headers and save to course
                if (!isJson) {
                    val headers = FileParsers.extractHeaders(content)
                    if (headers.isNotEmpty()) {
                        val course = database.courseDao().getCourseById(courseId)
                        if (course != null) {
                            val headersJson = org.json.JSONArray(headers).toString()
                            database.courseDao().insertCourse(course.copy(columnHeadersJson = headersJson))
                        }
                    }
                }
                val courseTitle = database.courseDao().getCourseById(courseId)?.title
                com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, courseId, courseTitle)
                val progressApplied = applySavedProgressFromBackupFiles(words)
                database.vocabularyDao().safeUpsertWordsPreservingProgress(progressApplied)
                refreshProgressAndSync(userId)
                Result.success(words.size)
            } else {
                Result.failure(Exception("No valid vocabulary rows found in course file"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Downloads and synchronizes all courses found inside a Google Drive folder link,
     * Google Sheet link, or Google Drive file link.
     * ID-based safe upsert ensures all user learning status (Know, Confusion, Don't Know),
     * review counts, and quiz statistics are preserved for existing words.
     */
    suspend fun syncCoursesFromDrive(
        inputUrl: String,
        preserveProgress: Boolean = true,
        userId: String = "1235"
    ): Result<DriveSyncSummary> = withContext(Dispatchers.IO) {
        try {
            val downloadedFiles = GoogleDriveSyncService.fetchFilesFromInput(inputUrl)
            if (downloadedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("No readable course files found in the provided Google Drive link."))
            }
            processDownloadedOrBatchFiles(
                files = downloadedFiles.map { LocalCourseFileInput(it.fileName, it.bytes) },
                preserveProgress = preserveProgress,
                userId = userId
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Synchronizes multiple course files selected directly from the user's device.
     * Each file becomes a distinct course, preserving existing IDs and user learning progress.
     */
    suspend fun importMultipleCourseFiles(
        files: List<LocalCourseFileInput>,
        preserveProgress: Boolean = true,
        userId: String = "1235"
    ): Result<DriveSyncSummary> = withContext(Dispatchers.IO) {
        try {
            if (files.isEmpty()) {
                return@withContext Result.failure(Exception("No files selected."))
            }
            processDownloadedOrBatchFiles(files, preserveProgress, userId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun processDownloadedOrBatchFiles(
        files: List<LocalCourseFileInput>,
        preserveProgress: Boolean,
        userId: String
    ): Result<DriveSyncSummary> {
        val existingCourses = database.courseDao().getAllCoursesList().toMutableList()
        val details = mutableListOf<CourseSyncDetail>()
        var overallUpdated = 0
        var overallAdded = 0

        for (file in files) {
            val cleanTitle = file.fileName
                .substringBeforeLast(".")
                .replace("_", " ")
                .replace("-", " ")
                .trim()
                .ifBlank { "Imported Course" }

            // Find existing course by title or create new
            var course = existingCourses.find { it.title.equals(cleanTitle, ignoreCase = true) }
            if (course == null) {
                val newCourseId = "c_" + UUID.randomUUID().toString().take(8)
                course = CourseEntity(id = newCourseId, title = cleanTitle)
                database.courseDao().insertCourse(course)
                existingCourses.add(course)
            }
            val courseId = course.id

            val words = mutableListOf<VocabularyWordEntity>()
            val isExcel = file.fileName.endsWith(".xlsx", ignoreCase = true) ||
                (file.bytes.size > 4 && file.bytes[0] == 0x50.toByte() && file.bytes[1] == 0x4B.toByte())

            if (isExcel) {
                val sheets = FileParsers.parseMultiSheetXlsx(ByteArrayInputStream(file.bytes))
                for (sheet in sheets) {
                    val sheetWords = FileParsers.parseCourseRows(sheet.rows, courseId, defaultGroupName = sheet.sheetName)
                    words.addAll(sheetWords)
                }
            } else if (file.fileName.endsWith(".json", ignoreCase = true)) {
                val jsonStr = String(file.bytes, Charsets.UTF_8)
                val jsonWords = FileParsers.parseJsonCourse(jsonStr, courseId)
                words.addAll(jsonWords)
            } else {
                // CSV / TSV
                val csvStr = String(file.bytes, Charsets.UTF_8)
                val csvWords = FileParsers.parseCourseCsv(csvStr, courseId)
                words.addAll(csvWords)
            }

            if (words.isNotEmpty()) {
                com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, courseId, course.title)
                val progressAppliedWords = applySavedProgressFromBackupFiles(words)
                val (updated, inserted) = if (preserveProgress) {
                    database.vocabularyDao().safeUpsertWordsPreservingProgress(progressAppliedWords)
                } else {
                    database.vocabularyDao().insertWords(progressAppliedWords)
                    Pair(0, progressAppliedWords.size)
                }
                overallUpdated += updated
                overallAdded += inserted
                details.add(
                    CourseSyncDetail(
                        courseId = courseId,
                        courseTitle = cleanTitle,
                        updatedCount = updated,
                        newCount = inserted,
                        totalWords = words.size
                    )
                )
            }
        }

        if (details.isEmpty()) {
            return Result.failure(Exception("None of the files contained valid vocabulary rows."))
        }

        refreshProgressAndSync(userId)

        return Result.success(
            DriveSyncSummary(
                totalCourses = details.size,
                totalUpdatedWords = overallUpdated,
                totalAddedWords = overallAdded,
                courseDetails = details
            )
        )
    }

    /**
     * Matches word IDs strictly and solely against saved progress in memorizer_progress.json,
     * memorizer_backup.json, and custom linked folder.
     * Never matches against word text or any other column to prevent cross-course progress contamination.
     */
    private suspend fun applySavedProgressFromBackupFiles(incomingWords: List<VocabularyWordEntity>): List<VocabularyWordEntity> {
        val savedMap = backupManager.getSavedWordProgressMap()
        if (savedMap.isEmpty()) return incomingWords

        return incomingWords.map { word ->
            // Strictly match solely by ID, never by word text or any other column
            val match = savedMap[word.id] ?: savedMap[word.id.trim()]

            val hasSavedProgress = (match != null) && (
                (match.status.isNotBlank() && match.status != "unrated") ||
                    match.timesReviewed > 0 ||
                    match.quizCorrectCount > 0 ||
                    match.quizIncorrectCount > 0 ||
                    match.isReported
                )
            if (hasSavedProgress && match != null) {
                word.copy(
                    status = if (match.status.isNotBlank() && match.status != "unrated") match.status else word.status,
                    timesReviewed = if (match.timesReviewed > 0) match.timesReviewed else word.timesReviewed,
                    lastReviewedAt = if (match.lastReviewedAt > 0L) match.lastReviewedAt else word.lastReviewedAt,
                    quizCorrectCount = if (match.quizCorrectCount > 0) match.quizCorrectCount else word.quizCorrectCount,
                    quizIncorrectCount = if (match.quizIncorrectCount > 0) match.quizIncorrectCount else word.quizIncorrectCount,
                    lastQuizStatus = match.lastQuizStatus ?: word.lastQuizStatus,
                    isReported = match.isReported || word.isReported,
                    reportReason = match.reportReason ?: word.reportReason
                )
            } else {
                word
            }
        }
    }

    /**
     * Downloads and imports a single course from Google Drive by DiscoveredDriveFile.
     * Matches word ID with progress files to automatically restore status.
     */
    suspend fun downloadAndAddSingleDriveCourse(
        item: com.example.data.sync.DiscoveredDriveFile,
        preserveProgress: Boolean = true,
        userId: String = "1235"
    ): Result<CourseSyncDetail> = withContext(Dispatchers.IO) {
        try {
            val downloaded = GoogleDriveSyncService.downloadSingleDriveFile(item)
            val fileInput = LocalCourseFileInput(downloaded.fileName, downloaded.bytes)
            val res = processDownloadedOrBatchFiles(listOf(fileInput), preserveProgress, userId)
            if (res.isSuccess) {
                val detail = res.getOrNull()?.courseDetails?.firstOrNull() ?: CourseSyncDetail(
                    courseId = "",
                    courseTitle = item.title,
                    updatedCount = 0,
                    newCount = 0,
                    totalWords = 0
                )
                Result.success(detail)
            } else {
                Result.failure(res.exceptionOrNull() ?: Exception("Failed to import course"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importCatalogCourseItem(
        item: com.example.data.firebase.RemoteCatalogItem,
        preserveProgress: Boolean = true,
        userId: String = "1235"
    ): Result<CourseSyncDetail> = syncCatalogCourseItem(
        item = item,
        preserveProgress = preserveProgress,
        userId = userId
    ).map { it.detail }

    suspend fun syncCatalogCourseItem(
        item: com.example.data.firebase.RemoteCatalogItem,
        preserveProgress: Boolean = true,
        userId: String = "1235",
        existingCourseIdOverride: String? = null,
        knownContentSha256: String? = null
    ): Result<CatalogCourseSyncOutcome> = withContext(Dispatchers.IO) {
        try {
            val preferredFileName = item.fileName.ifBlank { item.title }
            val desiredTitle = item.title.ifBlank {
                preferredFileName.substringBeforeLast(".")
                    .replace("_", " ")
                    .replace("-", " ")
                    .trim()
                    .ifBlank { "Imported Course" }
            }

            val existingCourses = database.courseDao().getAllCoursesList()
            val wordCountByCourse = database.vocabularyDao().getAllWordsList()
                .groupingBy { it.courseId }
                .eachCount()
            val desiredNormTitle = com.example.data.firebase.AdminCatalogParser.normalizeComparableTitle(desiredTitle)
            val existingCourse = existingCourseIdOverride?.let { ovId ->
                existingCourses.firstOrNull { it.id == ovId } ?: database.courseDao().getCourseById(ovId)
            } ?: existingCourses
                .filter {
                    it.id == item.id ||
                        it.id == "course_${item.id}" ||
                        (desiredNormTitle.isNotBlank() &&
                            com.example.data.firebase.AdminCatalogParser.normalizeComparableTitle(it.title) == desiredNormTitle)
                }
                .maxWithOrNull(
                    compareBy<CourseEntity> { wordCountByCourse[it.id] ?: 0 }
                        .thenBy { if (it.id.startsWith("cat_c_")) 1 else 0 }
                        .thenBy { if (it.id == item.id) 1 else 0 }
                )

            val courseId = existingCourse?.id ?: run {
                val safeSlug = item.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36)
                val candidate = if (safeSlug.isNotBlank()) "cat_c_$safeSlug" else "c_${UUID.randomUUID().toString().take(8)}"
                if (database.courseDao().getCourseById(candidate) == null) candidate else "c_${UUID.randomUUID().toString().take(8)}"
            }
            val desiredDesc = item.subtitle.ifBlank { existingCourse?.description ?: "" }.ifBlank { null }

            val target = item.effectiveDownloadTarget()
            val downloaded = if (item.parsedJson.isNotBlank() || (item.inlineContent.isNotBlank() && target.isBlank())) {
                null
            } else {
                GoogleDriveSyncService.downloadSingleCourseFromUrlOrId(target, preferredFileName)
            }

            val payloadSha256 = when {
                item.parsedJson.isNotBlank() -> GoogleDriveSyncService.sha256Hex(item.parsedJson)
                downloaded != null -> GoogleDriveSyncService.sha256Hex(downloaded.bytes)
                else -> GoogleDriveSyncService.sha256Hex(item.inlineContent)
            }

            if (existingCourse != null && !knownContentSha256.isNullOrBlank() && payloadSha256 == knownContentSha256) {
                val existingWords = database.vocabularyDao().getWordsListByCourse(courseId)
                if (existingWords.isNotEmpty()) {
                    val metaChanged = existingCourse.title != desiredTitle || existingCourse.description != desiredDesc
                    if (metaChanged) {
                        database.courseDao().updateCourseMetadata(courseId, desiredTitle, desiredDesc)
                    }
                    return@withContext Result.success(
                        CatalogCourseSyncOutcome(
                            detail = CourseSyncDetail(
                                courseId = courseId,
                                courseTitle = desiredTitle,
                                updatedCount = 0,
                                newCount = 0,
                                totalWords = existingWords.size
                            ),
                            contentSha256 = payloadSha256,
                            updated = metaChanged
                        )
                    )
                }
            }

            var headersJsonUpdate: String? = null
            val rawWords: List<VocabularyWordEntity> = when {
                item.parsedJson.isNotBlank() -> {
                    val jsonTrimmed = item.parsedJson.trim()
                    if (jsonTrimmed.startsWith("[") || jsonTrimmed.startsWith("{")) {
                        FileParsers.parseJsonCourse(jsonTrimmed, courseId)
                    } else {
                        val h = FileParsers.extractHeaders(jsonTrimmed)
                        if (h.isNotEmpty()) headersJsonUpdate = org.json.JSONArray(h).toString()
                        FileParsers.parseCourseCsv(jsonTrimmed, courseId)
                    }
                }
                downloaded == null -> {
                    val raw = item.inlineContent.trim()
                    if (raw.startsWith("[") || raw.startsWith("{")) {
                        FileParsers.parseJsonCourse(raw, courseId)
                    } else {
                        val h = FileParsers.extractHeaders(raw)
                        if (h.isNotEmpty()) headersJsonUpdate = org.json.JSONArray(h).toString()
                        FileParsers.parseCourseCsv(raw, courseId)
                    }
                }
                downloaded.isExcel -> {
                    val sheets = FileParsers.parseMultiSheetXlsx(ByteArrayInputStream(downloaded.bytes))
                    sheets.flatMap { sheet ->
                        FileParsers.parseCourseRows(sheet.rows, courseId, defaultGroupName = sheet.sheetName)
                    }
                }
                downloaded.isJson -> {
                    FileParsers.parseJsonCourse(String(downloaded.bytes, Charsets.UTF_8), courseId)
                }
                else -> {
                    val csvStr = String(downloaded.bytes, Charsets.UTF_8)
                    val h = FileParsers.extractHeaders(csvStr)
                    if (h.isNotEmpty()) headersJsonUpdate = org.json.JSONArray(h).toString()
                    FileParsers.parseCourseCsv(csvStr, courseId)
                }
            }.map { it.copy(courseId = courseId) }

            if (rawWords.isEmpty()) {
                return@withContext Result.failure(Exception("No vocabulary rows found in '${item.title}'."))
            }

            if (existingCourse == null) {
                database.courseDao().insertCourse(
                    CourseEntity(
                        id = courseId,
                        title = desiredTitle,
                        description = desiredDesc,
                        columnHeadersJson = headersJsonUpdate
                    )
                )
            } else {
                database.courseDao().insertCourse(
                    existingCourse.copy(
                        title = desiredTitle,
                        description = desiredDesc,
                        columnHeadersJson = headersJsonUpdate ?: existingCourse.columnHeadersJson
                    )
                )
            }

            com.example.data.backup.DeletedProgressTombstones.clearCourseDeleted(context, courseId, desiredTitle)
            val progressAppliedWords = applySavedProgressFromBackupFiles(rawWords)
            val (updated, inserted) = if (preserveProgress) {
                database.vocabularyDao().safeUpsertWordsPreservingProgress(progressAppliedWords)
            } else {
                database.vocabularyDao().insertWords(progressAppliedWords)
                Pair(0, progressAppliedWords.size)
            }

            // Preserve user progress of any removed rows before pruning them from the active course
            val activeWordIds = progressAppliedWords.map { it.id }.toSet()
            val currentCourseWords = database.vocabularyDao().getWordsListByCourse(courseId)
            val removedWithProgress = currentCourseWords.filter { w ->
                w.id !in activeWordIds && (
                    (w.status.isNotBlank() && w.status != "unrated") ||
                        w.timesReviewed > 0 ||
                        w.quizCorrectCount > 0 ||
                        w.quizIncorrectCount > 0 ||
                        w.isReported
                    )
            }
            if (removedWithProgress.isNotEmpty()) {
                database.archivedWordProgressDao().insertAll(
                    removedWithProgress.map { w ->
                        ArchivedWordProgressEntity(
                            id = "${courseId}_${w.id}",
                            originalId = w.id,
                            word = w.word,
                            normalizedWord = w.word.lowercase().trim(),
                            courseId = courseId,
                            status = w.status,
                            timesReviewed = w.timesReviewed,
                            lastReviewedAt = w.lastReviewedAt,
                            isReported = w.isReported,
                            reportReason = w.reportReason,
                            lastQuizStatus = w.lastQuizStatus,
                            quizCorrectCount = w.quizCorrectCount,
                            quizIncorrectCount = w.quizIncorrectCount
                        )
                    }
                )
            }
            database.vocabularyDao().pruneRemovedWordsInCourse(courseId, activeWordIds)
            // Prune any 0-word duplicate courses with the same normalized title
            if (desiredNormTitle.isNotBlank()) {
                database.courseDao().getAllCoursesList()
                    .filter { other ->
                        other.id != courseId &&
                            com.example.data.firebase.AdminCatalogParser.normalizeComparableTitle(other.title) == desiredNormTitle &&
                            database.vocabularyDao().getWordsListByCourse(other.id).isEmpty()
                    }
                    .forEach { dupe ->
                        database.courseDao().deleteCourseById(dupe.id)
                    }
            }
            refreshProgressAndSync(userId)

            Result.success(
                CatalogCourseSyncOutcome(
                    detail = CourseSyncDetail(
                        courseId = courseId,
                        courseTitle = desiredTitle,
                        updatedCount = updated,
                        newCount = inserted,
                        totalWords = progressAppliedWords.size
                    ),
                    contentSha256 = payloadSha256,
                    updated = true
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importCatalogQuestionBankItem(
        item: com.example.data.firebase.RemoteCatalogItem
    ): Result<Pair<String, Int>> = syncCatalogQuestionBankItem(item).map { it.bankName to it.questionCount }

    suspend fun syncCatalogQuestionBankItem(
        item: com.example.data.firebase.RemoteCatalogItem,
        existingBankNameOverride: String? = null,
        knownContentSha256: String? = null
    ): Result<CatalogQbSyncOutcome> = withContext(Dispatchers.IO) {
        try {
            val preferredFileName = item.fileName.ifBlank { item.title }
            val fallbackBankTitle = item.title.ifBlank {
                preferredFileName.substringBeforeLast(".")
                    .replace("_", " ")
                    .replace("-", " ")
                    .trim()
                    .ifBlank { "General QB" }
            }
            val target = item.effectiveDownloadTarget()
            val downloaded = if (item.parsedJson.isNotBlank() || (item.inlineContent.isNotBlank() && target.isBlank())) {
                null
            } else {
                GoogleDriveSyncService.downloadSingleCourseFromUrlOrId(target, preferredFileName)
            }

            val payloadSha256 = when {
                item.parsedJson.isNotBlank() -> GoogleDriveSyncService.sha256Hex(item.parsedJson)
                downloaded != null -> GoogleDriveSyncService.sha256Hex(downloaded.bytes)
                else -> GoogleDriveSyncService.sha256Hex(item.inlineContent)
            }

            if (existingBankNameOverride != null && !knownContentSha256.isNullOrBlank() && payloadSha256 == knownContentSha256) {
                val targetBankOnRename = item.title.trim().ifBlank { existingBankNameOverride }
                val existingList = database.questionBankDao().getQuestionsListByBank(existingBankNameOverride)
                if (existingList.isNotEmpty()) {
                    var renamed = false
                    if (existingBankNameOverride != targetBankOnRename) {
                        database.questionBankDao().renameBank(existingBankNameOverride, targetBankOnRename)
                        renamed = true
                    }
                    return@withContext Result.success(
                        CatalogQbSyncOutcome(
                            bankName = targetBankOnRename,
                            questionCount = existingList.size,
                            contentSha256 = payloadSha256,
                            updated = renamed
                        )
                    )
                }
            }

            val parsedRaw = when {
                item.parsedJson.isNotBlank() -> FileParsers.parseQuestionBankAny(item.parsedJson, fallbackBankTitle)
                downloaded != null -> FileParsers.parseQuestionBankFromBytes(downloaded.bytes, downloaded.fileName)
                else -> FileParsers.parseQuestionBankAny(item.inlineContent, fallbackBankTitle)
            }

            if (parsedRaw.isEmpty()) {
                return@withContext Result.failure(Exception("No valid Question Bank questions found in '${item.title}'."))
            }

            val targetBank = item.title.trim().ifBlank {
                parsedRaw.firstOrNull()?.bankName?.ifBlank { null } ?: "General QB"
            }
            if (existingBankNameOverride != null && existingBankNameOverride != targetBank) {
                database.questionBankDao().renameBank(existingBankNameOverride, targetBank)
            }

            val parsedItems = parsedRaw.map { it.copy(bankName = targetBank) }

            val existingQuestions = database.questionBankDao().getAllQuestionsList()
            val existingProgMap = existingQuestions.associate {
                it.id to QbProgressRecord(it.id, it.status, it.timesAnswered, it.lastAnsweredAt, it.bankName)
            }
            val savedProgressMap = backupManager.getSavedQbProgressMap()
            val combinedProgMap = savedProgressMap + existingProgMap

            com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, targetBank)
            database.questionBankDao().insertOrMergeQuestions(parsedItems, combinedProgMap)
            database.questionBankDao().pruneRemovedQuestionsInBank(targetBank, parsedItems.map { it.id }.toSet())
            backupManager.saveQbProgressBackupFile()

            Result.success(
                CatalogQbSyncOutcome(
                    bankName = targetBank,
                    questionCount = parsedItems.size,
                    contentSha256 = payloadSha256,
                    updated = true
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importCatalogArticleItem(
        item: com.example.data.firebase.RemoteCatalogItem
    ): Result<ArticleEntity> = syncCatalogArticleItem(item, clearDeletedMark = true).map { it.article }

    suspend fun syncCatalogArticleItem(
        item: com.example.data.firebase.RemoteCatalogItem,
        knownContentSha256: String? = null,
        clearDeletedMark: Boolean = false
    ): Result<CatalogArticleSyncOutcome> = withContext(Dispatchers.IO) {
        try {
            val cleanId = "cat_art_" + item.id.replace("/", "_").replace("..", "_").take(80)
            val existing = database.articleDao().getArticleById(cleanId)
            val now = System.currentTimeMillis()
            val resolvedArticle = if (item.inlineContent.isNotBlank()) {
                val parsed = ArticleParser.parseArticles(
                    rawText = item.inlineContent,
                    fallbackTitle = item.title,
                    fallbackAuthor = item.author.ifBlank { "Memorizer Editorial" }
                ).firstOrNull()
                val title = item.title.ifBlank { parsed?.title ?: "Untitled Article" }
                val author = item.author.ifBlank { parsed?.author ?: "Memorizer Editorial" }
                val content = parsed?.content?.ifBlank { item.inlineContent } ?: item.inlineContent
                val count = content.split("\\s+".toRegex()).count { it.isNotBlank() }
                ArticleEntity(
                    id = cleanId,
                    title = title,
                    content = content,
                    author = author,
                    courseId = item.groupName.ifBlank { "course_default" },
                    createdAt = existing?.createdAt ?: now,
                    wordCount = count,
                    sourceUrl = item.effectiveDownloadTarget().ifBlank { "catalog:${item.id}" },
                    websiteName = item.subtitle.ifBlank { "Admin Library" }
                )
            } else {
                val targetUrl = item.effectiveDownloadTarget()
                if (targetUrl.isBlank()) {
                    return@withContext Result.failure(Exception("Article '${item.title}' has no content or link."))
                }
                val parsedItem = if (targetUrl.contains("docs.google.com/document", ignoreCase = true) ||
                    item.driveFileId.isNotBlank()
                ) {
                    val docTarget = if (item.driveFileId.isNotBlank()) {
                        "https://docs.google.com/document/d/${item.driveFileId}/edit"
                    } else {
                        targetUrl
                    }
                    val rawDocText = ArticleParser.fetchGoogleDocText(docTarget).getOrThrow()
                    ArticleParser.parseArticles(
                        rawText = rawDocText,
                        fallbackTitle = item.title,
                        fallbackAuthor = item.author.ifBlank { "Memorizer Editorial" }
                    ).firstOrNull() ?: com.example.data.parser.ParsedArticleItem(
                        title = item.title,
                        author = item.author.ifBlank { "Memorizer Editorial" },
                        content = rawDocText,
                        sourceUrl = docTarget
                    )
                } else {
                    ArticleParser.fetchWebArticle(targetUrl).getOrThrow()
                }
                val title = item.title.ifBlank { parsedItem.title }
                val author = item.author.ifBlank { parsedItem.author }
                val content = parsedItem.content
                val count = content.split("\\s+".toRegex()).count { it.isNotBlank() }
                ArticleEntity(
                    id = cleanId,
                    title = title,
                    content = content,
                    author = author,
                    courseId = item.groupName.ifBlank { "course_default" },
                    createdAt = existing?.createdAt ?: now,
                    wordCount = count,
                    sourceUrl = targetUrl,
                    websiteName = parsedItem.websiteName.ifBlank { item.subtitle },
                    publishedDate = parsedItem.publishedDate,
                    faviconUrl = parsedItem.faviconUrl,
                    coverImageUrl = parsedItem.coverImageUrl
                )
            }
            val contentHash = GoogleDriveSyncService.sha256Hex(
                "${resolvedArticle.title}|${resolvedArticle.author}|${resolvedArticle.websiteName}|${resolvedArticle.courseId}|${resolvedArticle.content}"
            )
            if (existing != null && !knownContentSha256.isNullOrBlank() && contentHash == knownContentSha256) {
                return@withContext Result.success(
                    CatalogArticleSyncOutcome(
                        article = existing,
                        contentSha256 = contentHash,
                        updated = false
                    )
                )
            }
            if (clearDeletedMark) {
                database.deletedArticleDao().removeDeleted(resolvedArticle.title.trim().lowercase())
            }
            database.articleDao().insertArticle(resolvedArticle)
            Result.success(
                CatalogArticleSyncOutcome(
                    article = resolvedArticle,
                    contentSha256 = contentHash,
                    updated = true
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importCatalogExamCourseItem(
        item: com.example.data.firebase.RemoteExamCourseItem,
        enroll: Boolean = true
    ): Result<ExamExcelImportResult> = syncCatalogExamCourseItem(
        item = item,
        enroll = enroll
    ).map { it.result }

    suspend fun syncCatalogExamCourseItem(
        item: com.example.data.firebase.RemoteExamCourseItem,
        enroll: Boolean? = true,
        existingCourseIdOverride: String? = null,
        knownContentSha256: String? = null,
        forceDriveProbe: Boolean = false,
        examControls: List<com.example.data.firebase.RemoteExamControlItem> = emptyList()
    ): Result<CatalogExamSyncOutcome> = withContext(Dispatchers.IO) {
        try {
            val effectiveControls = examControls.ifEmpty {
                com.example.data.firebase.AdminCatalogCacheStore.load(context)?.examControls.orEmpty()
            }
            val sourceFiles = item.effectiveSourceFiles()
            val target = item.effectiveDownloadTarget()
            if (sourceFiles.isEmpty() && target.isBlank() && item.parsedJson.isBlank()) {
                val resolvedId = existingCourseIdOverride ?: item.id
                val existing = database.examDao().getExamCourseById(resolvedId)
                val courseEntity = ExamCourseEntity(
                    id = resolvedId,
                    title = item.title,
                    subtitle = item.subtitle,
                    description = item.description,
                    isEnrolled = enroll ?: existing?.isEnrolled ?: false,
                    sourceUrl = "catalog:${item.id}",
                    sourceFileName = item.fileName,
                    themeAccentHex = item.themeAccentHex.ifBlank { existing?.themeAccentHex.orEmpty() }
                )
                database.examDao().upsertExamCoursePreservingEnrollment(courseEntity, forceEnrolled = enroll)
                val metaHash = GoogleDriveSyncService.sha256Hex("${item.title}|${item.subtitle}|${item.description}")
                return@withContext Result.success(
                    CatalogExamSyncOutcome(
                        result = ExamExcelImportResult(
                            courses = listOf(courseEntity),
                            exams = emptyList(),
                            totalQuestions = 0,
                            skippedRows = 0,
                            warnings = emptyList()
                        ),
                        contentSha256 = metaHash,
                        updated = existing == null || existing.title != courseEntity.title || existing.description != courseEntity.description
                    )
                )
            }

            val existingCourses = database.examDao().getAllExamCoursesList()
            val matchedExisting = existingCourseIdOverride?.let { ov ->
                existingCourses.firstOrNull { it.id == ov } ?: database.examDao().getExamCourseById(ov)
            } ?: existingCourses.firstOrNull {
                com.example.data.firebase.AdminVisibilityFilter.matchesExamCourse(it, null, item)
            }
            val existingExams = matchedExisting?.let { getExamsByCourseIdList(it.id) }.orEmpty()
            val existingExamIdsSet = existingExams.map { it.id }.toSet()

            // Inline parsedJson fast path (single-payload docs)
            if (item.hasInlinePayload()) {
                val payloadSha256 = GoogleDriveSyncService.sha256Hex(item.parsedJson)
                if (matchedExisting != null && !knownContentSha256.isNullOrBlank() &&
                    payloadSha256 == knownContentSha256 && existingExams.isNotEmpty()
                ) {
                    val desiredTitle = item.title.ifBlank { matchedExisting.title }
                    val desiredSubtitle = item.subtitle.ifBlank { matchedExisting.subtitle }
                    val desiredDesc = item.description.ifBlank { matchedExisting.description }
                    val desiredAccent = item.themeAccentHex.ifBlank { matchedExisting.themeAccentHex }
                    val metaChanged = matchedExisting.title != desiredTitle ||
                        matchedExisting.subtitle != desiredSubtitle ||
                        matchedExisting.description != desiredDesc ||
                        matchedExisting.themeAccentHex != desiredAccent ||
                        (enroll != null && matchedExisting.isEnrolled != enroll)
                    val updatedCourse = if (metaChanged) {
                        matchedExisting.copy(
                            title = desiredTitle,
                            subtitle = desiredSubtitle,
                            description = desiredDesc,
                            themeAccentHex = desiredAccent,
                            isEnrolled = enroll ?: matchedExisting.isEnrolled
                        ).also {
                            database.examDao().upsertExamCoursePreservingEnrollment(it, forceEnrolled = enroll)
                        }
                    } else {
                        matchedExisting
                    }
                    return@withContext Result.success(
                        CatalogExamSyncOutcome(
                            result = ExamExcelImportResult(
                                courses = listOf(updatedCourse),
                                exams = emptyList(),
                                totalQuestions = existingExams.sumOf { it.questionCount },
                                skippedRows = 0,
                                warnings = emptyList()
                            ),
                            contentSha256 = payloadSha256,
                            updated = metaChanged
                        )
                    )
                }

                val parsed = ExamExcelParser.parseFromJson(
                    jsonStr = item.parsedJson,
                    fallbackCourseId = item.excelCourseId.ifBlank { item.id },
                    fallbackCourseTitle = item.title,
                    fallbackSubtitle = item.subtitle,
                    fallbackDescription = item.description,
                    fallbackSourceUrl = target.ifBlank { "catalog:${item.id}" },
                    fallbackFileName = item.fileName.ifBlank { "${item.title}.json" }
                )
                return@withContext Result.success(
                    applyParsedExamCourseResults(
                        item = item,
                        enroll = enroll,
                        matchedExisting = matchedExisting,
                        parsedList = listOf(Triple(target.ifBlank { "catalog:${item.id}" }, item.fileName, parsed)),
                        payloadSha256 = payloadSha256,
                        allFilesResolved = true,
                        cachedExamIdsUnion = emptySet(),
                        forceMetaUpdated = false,
                        examControls = effectiveControls
                    )
                )
            }

            // Multi-file (or single Drive-backed) incremental sourceFiles[] sync
            val savedStates = com.example.data.firebase.AdminVisibilityPrefsStore.loadExamSourceFileStates(context, item.id)
            val activeFileKeys = sourceFiles.map { it.fileKey() }.toSet()
            val activeSavedEntries = savedStates.filterKeys { it in activeFileKeys }
            val totalSavedIdRefs = activeSavedEntries.values.sumOf { it.examIds.size }
            val distinctSavedIds = activeSavedEntries.values.flatMap { it.examIds }.toSet()
            val hasSavedIdCollision = totalSavedIdRefs > distinctSavedIds.size
            val needsMultiFileSchemaUpgrade = sourceFiles.size > 1 && activeSavedEntries.values.any {
                it.schemaVersion < com.example.data.firebase.AdminVisibilityPrefsStore.CURRENT_EXAM_SOURCE_SCHEMA_VERSION
            }
            val hasExamCountDeficit = item.examCount > 0 && existingExams.size < item.examCount
            val forceCleanReparseAll = hasSavedIdCollision || needsMultiFileSchemaUpgrade || hasExamCountDeficit

            val nextStates = LinkedHashMap<String, com.example.data.firebase.AdminVisibilityPrefsStore.ExamSourceFileState>()
            val parsedBatches = mutableListOf<Triple<String, String, ExamExcelImportResult>>()
            val parsedBatchMeta = mutableListOf<Pair<com.example.data.firebase.RemoteExamSourceFile, String>>() // sourceFile to bytesSha
            val parsedBatchFileKeys = mutableListOf<String>()
            val cachedExamIdsUnion = linkedSetOf<String>()
            val skippedFileExamIdsByKey = linkedMapOf<String, Set<String>>()
            var allFilesResolved = true
            var firstFailure: Throwable? = null

            for (srcFile in sourceFiles) {
                val fKey = srcFile.fileKey()
                val fTarget = srcFile.effectiveDownloadTarget()
                val fSig = srcFile.fileSignature()
                val saved = savedStates[fKey]
                val canSkipFromSig = !forceDriveProbe &&
                    !forceCleanReparseAll &&
                    saved != null &&
                    saved.signature == fSig &&
                    saved.examIds.isNotEmpty() &&
                    matchedExisting != null &&
                    saved.examIds.all { it in existingExamIdsSet }

                if (canSkipFromSig && saved != null) {
                    nextStates[fKey] = saved
                    cachedExamIdsUnion.addAll(saved.examIds)
                    skippedFileExamIdsByKey[fKey] = saved.examIds
                    continue
                }

                if (fTarget.isBlank()) {
                    allFilesResolved = false
                    continue
                }

                val dlOutcome = runCatching {
                    val downloaded = GoogleDriveSyncService.downloadSingleCourseFromUrlOrId(
                        urlOrId = fTarget,
                        preferredTitle = srcFile.fileName.ifBlank { item.fileName }.ifBlank { item.title }
                    )
                    val bytesSha = GoogleDriveSyncService.sha256Hex(downloaded.bytes)
                    if (!forceCleanReparseAll &&
                        saved != null &&
                        saved.contentSha256.isNotBlank() &&
                        saved.contentSha256 == bytesSha &&
                        saved.examIds.isNotEmpty() &&
                        matchedExisting != null &&
                        saved.examIds.all { it in existingExamIdsSet }
                    ) {
                        Triple<ExamExcelImportResult?, String, String>(null, bytesSha, downloaded.fileName)
                    } else {
                        val parsed = ExamExcelParser.parseFromBytes(downloaded.bytes, downloaded.fileName)
                        Triple<ExamExcelImportResult?, String, String>(parsed, bytesSha, downloaded.fileName)
                    }
                }

                dlOutcome.onSuccess { (maybeParsed, bytesSha, dlFileName) ->
                    if (maybeParsed == null && saved != null) {
                        nextStates[fKey] = saved.copy(
                            signature = fSig,
                            schemaVersion = com.example.data.firebase.AdminVisibilityPrefsStore.CURRENT_EXAM_SOURCE_SCHEMA_VERSION
                        )
                        cachedExamIdsUnion.addAll(saved.examIds)
                        skippedFileExamIdsByKey[fKey] = saved.examIds
                    } else if (maybeParsed != null) {
                        parsedBatches.add(Triple(fTarget, dlFileName, maybeParsed))
                        parsedBatchMeta.add(srcFile to bytesSha)
                        parsedBatchFileKeys.add(fKey)
                    }
                }.onFailure { err ->
                    allFilesResolved = false
                    if (firstFailure == null) firstFailure = err
                    // Do not add to nextStates so the next sync retries this missing/failed file.
                }
            }

            if (!allFilesResolved && item.parsedJson.isNotBlank()) {
                val jsonParsed = runCatching {
                    ExamExcelParser.parseFromJson(
                        jsonStr = item.parsedJson,
                        fallbackCourseId = item.excelCourseId.ifBlank { item.id },
                        fallbackCourseTitle = item.title,
                        fallbackSubtitle = item.subtitle,
                        fallbackDescription = item.description,
                        fallbackSourceUrl = target.ifBlank { "catalog:${item.id}" },
                        fallbackFileName = item.fileName.ifBlank { "${item.title}.json" }
                    )
                }.getOrNull()
                val partialExamCount = parsedBatches.sumOf { it.third.exams.size } + cachedExamIdsUnion.size
                if (jsonParsed != null && (jsonParsed.exams.size >= maxOf(item.examCount, 1) || jsonParsed.exams.size > partialExamCount)) {
                    val payloadSha256 = GoogleDriveSyncService.sha256Hex(item.parsedJson)
                    return@withContext Result.success(
                        applyParsedExamCourseResults(
                            item = item,
                            enroll = enroll,
                            matchedExisting = matchedExisting,
                            parsedList = listOf(Triple(target.ifBlank { "catalog:${item.id}" }, item.fileName, jsonParsed)),
                            payloadSha256 = payloadSha256,
                            allFilesResolved = true,
                            cachedExamIdsUnion = emptySet(),
                            forceMetaUpdated = true,
                            examControls = effectiveControls
                        )
                    )
                }
            }

            if (parsedBatches.isEmpty() && cachedExamIdsUnion.isEmpty() && firstFailure != null) {
                return@withContext Result.failure(firstFailure!!)
            }

            if (parsedBatches.isEmpty() && matchedExisting != null) {
                // All resolved files matched cache — apply any course-level metadata/enrollment updates and prune if complete
                com.example.data.firebase.AdminVisibilityPrefsStore.saveExamSourceFileStates(context, item.id, nextStates)
                val desiredTitle = item.title.ifBlank { matchedExisting.title }
                val desiredSubtitle = item.subtitle.ifBlank { matchedExisting.subtitle }
                val desiredDesc = item.description.ifBlank { matchedExisting.description }
                val desiredAccent = item.themeAccentHex.ifBlank { matchedExisting.themeAccentHex }
                val metaChanged = matchedExisting.title != desiredTitle ||
                    matchedExisting.subtitle != desiredSubtitle ||
                    matchedExisting.description != desiredDesc ||
                    matchedExisting.themeAccentHex != desiredAccent ||
                    (enroll != null && matchedExisting.isEnrolled != enroll)
                val updatedCourse = if (metaChanged) {
                    matchedExisting.copy(
                        title = desiredTitle,
                        subtitle = desiredSubtitle,
                        description = desiredDesc,
                        themeAccentHex = desiredAccent,
                        isEnrolled = enroll ?: matchedExisting.isEnrolled
                    ).also {
                        database.examDao().upsertExamCoursePreservingEnrollment(it, forceEnrolled = enroll)
                    }
                } else {
                    matchedExisting
                }
                var prunedAny = false
                if (allFilesResolved && cachedExamIdsUnion.isNotEmpty()) {
                    prunedAny = pruneDeletedExamsInCourse(updatedCourse.id, cachedExamIdsUnion)
                }
                if (!allFilesResolved && firstFailure != null) {
                    return@withContext Result.failure(firstFailure!!)
                }
                val combinedSha = GoogleDriveSyncService.sha256Hex(
                    sourceFiles.joinToString("|") { nextStates[it.fileKey()]?.contentSha256.orEmpty() }
                )
                return@withContext Result.success(
                    CatalogExamSyncOutcome(
                        result = ExamExcelImportResult(
                            courses = listOf(updatedCourse),
                            exams = emptyList(),
                            totalQuestions = existingExams.sumOf { it.questionCount },
                            skippedRows = 0,
                            warnings = emptyList()
                        ),
                        contentSha256 = combinedSha,
                        updated = metaChanged || prunedAny
                    )
                )
            }

            // Upsert merged courses & exams across all newly downloaded files
            val outcome = applyParsedExamCourseResults(
                item = item,
                enroll = enroll,
                matchedExisting = matchedExisting,
                parsedList = parsedBatches,
                payloadSha256 = "",
                allFilesResolved = allFilesResolved,
                cachedExamIdsUnion = cachedExamIdsUnion,
                forceMetaUpdated = true,
                batchSourceKeys = parsedBatchFileKeys,
                skippedFileExamIdsByKey = skippedFileExamIdsByKey,
                onBatchExamsUpserted = { batchIdx, examIdsForBatch ->
                    val (srcFile, bytesSha) = parsedBatchMeta[batchIdx]
                    nextStates[srcFile.fileKey()] = com.example.data.firebase.AdminVisibilityPrefsStore.ExamSourceFileState(
                        fileKey = srcFile.fileKey(),
                        signature = srcFile.fileSignature(),
                        contentSha256 = bytesSha,
                        examIds = examIdsForBatch,
                        schemaVersion = com.example.data.firebase.AdminVisibilityPrefsStore.CURRENT_EXAM_SOURCE_SCHEMA_VERSION
                    )
                },
                examControls = effectiveControls
            )
            com.example.data.firebase.AdminVisibilityPrefsStore.saveExamSourceFileStates(context, item.id, nextStates)
            if (!allFilesResolved && firstFailure != null) {
                return@withContext Result.failure(firstFailure!!)
            }
            val combinedSha = GoogleDriveSyncService.sha256Hex(
                sourceFiles.joinToString("|") { nextStates[it.fileKey()]?.contentSha256.orEmpty() }
            )
            Result.success(outcome.copy(contentSha256 = combinedSha))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun applyParsedExamCourseResults(
        item: com.example.data.firebase.RemoteExamCourseItem,
        enroll: Boolean?,
        matchedExisting: ExamCourseEntity?,
        parsedList: List<Triple<String, String, ExamExcelImportResult>>,
        payloadSha256: String,
        allFilesResolved: Boolean,
        cachedExamIdsUnion: Set<String>,
        forceMetaUpdated: Boolean,
        batchSourceKeys: List<String> = emptyList(),
        skippedFileExamIdsByKey: Map<String, Set<String>> = emptyMap(),
        onBatchExamsUpserted: (Int, Set<String>) -> Unit = { _, _ -> },
        examControls: List<com.example.data.firebase.RemoteExamControlItem> = emptyList()
    ): CatalogExamSyncOutcome {
        val resolvedCoursesById = linkedMapOf<String, ExamCourseEntity>()
        val updatedBundles = mutableListOf<com.example.data.parser.ParsedExamBundle>()
        val importedExamIdsByCourse = mutableMapOf<String, MutableSet<String>>()
        val targetFallback = item.effectiveDownloadTarget().ifBlank { "catalog:${item.id}" }
        val claimedIdsByFileKey = linkedMapOf<String, MutableSet<String>>()
        skippedFileExamIdsByKey.forEach { (fKey, ids) ->
            claimedIdsByFileKey[fKey] = ids.toMutableSet()
        }

        parsedList.forEachIndexed { batchIdx, (srcTarget, dlFileName, parsed) ->
            val currentFileKey = batchSourceKeys.getOrNull(batchIdx).orEmpty().ifBlank { "batch_$batchIdx" }
            val courseIdRemap = mutableMapOf<String, String>()
            val resolvedFileName = dlFileName.ifBlank { item.fileName }
            val singleCourseMode = parsed.courses.size == 1
            val batchResolvedCourses = mutableListOf<ExamCourseEntity>()

            for (course in parsed.courses) {
                val matchesTargetCourse = singleCourseMode ||
                    com.example.data.firebase.AdminVisibilityFilter.matchesExamCourse(course, null, item)
                if (!matchesTargetCourse) continue
                val existingResolved = matchedExisting
                    ?: resolvedCoursesById[course.id]
                    ?: resolvedCoursesById.values.firstOrNull {
                        com.example.data.firebase.AdminVisibilityFilter.matchesExamCourse(it, null, item)
                    }
                    ?: if (resolvedCoursesById.size == 1) resolvedCoursesById.values.first() else null
                val targetCourseId = existingResolved?.id ?: course.id
                if (targetCourseId != course.id) {
                    courseIdRemap[course.id] = targetCourseId
                }
                val preservedEnroll = existingResolved?.isEnrolled ?: false
                val enriched = course.copy(
                    id = targetCourseId,
                    title = item.title.ifBlank { course.title },
                    subtitle = item.subtitle.ifBlank { course.subtitle },
                    description = item.description.ifBlank { course.description },
                    sourceUrl = course.sourceUrl.ifBlank { srcTarget.ifBlank { targetFallback } },
                    sourceFileName = resolvedFileName.ifBlank { course.sourceFileName },
                    themeAccentHex = item.themeAccentHex.ifBlank { existingResolved?.themeAccentHex.orEmpty() },
                    isEnrolled = enroll ?: preservedEnroll
                )
                database.examDao().upsertExamCoursePreservingEnrollment(enriched, forceEnrolled = enroll)
                resolvedCoursesById[enriched.id] = enriched
                batchResolvedCourses.add(enriched)
            }
            if (batchResolvedCourses.isEmpty()) {
                val fallbackId = matchedExisting?.id
                    ?: resolvedCoursesById.values.firstOrNull()?.id
                    ?: item.id
                val existingResolved = resolvedCoursesById[fallbackId]
                val fallback = existingResolved ?: ExamCourseEntity(
                    id = fallbackId,
                    title = item.title,
                    subtitle = item.subtitle,
                    description = item.description,
                    isEnrolled = enroll ?: matchedExisting?.isEnrolled ?: false,
                    sourceUrl = srcTarget.ifBlank { targetFallback },
                    sourceFileName = resolvedFileName,
                    themeAccentHex = item.themeAccentHex.ifBlank { matchedExisting?.themeAccentHex.orEmpty() }
                ).also {
                    database.examDao().upsertExamCoursePreservingEnrollment(it, forceEnrolled = enroll)
                    resolvedCoursesById[it.id] = it
                }
                batchResolvedCourses.add(fallback)
            }

            val idsClaimedByOtherFiles = claimedIdsByFileKey
                .filterKeys { it != currentFileKey }
                .values
                .flatten()
                .toSet()
            val batchExamIds = linkedSetOf<String>()
            val fileHashTag = GoogleDriveSyncService.sha256Hex(currentFileKey).take(8)

            for (bundle in parsed.exams) {
                val originalCids = bundle.exam.effectiveCourseIds().toList()
                val remappedCids = originalCids.map { cid -> courseIdRemap[cid] ?: cid }.distinct()
                val matchingOwners = batchResolvedCourses.filter { owner ->
                    owner.id in remappedCids || originalCids.any { orig ->
                        com.example.data.firebase.PackageAccessResolver.anyIdMatches(owner.id, listOf(orig))
                    }
                }
                val ownerCourse = matchingOwners.firstOrNull()
                    ?: batchResolvedCourses.firstOrNull()
                    ?: continue

                val resolvedExamId = if (bundle.exam.id !in idsClaimedByOtherFiles && bundle.exam.id !in batchExamIds) {
                    bundle.exam.id
                } else {
                    var candidate = "${bundle.exam.id}_f_$fileHashTag"
                    var suffixIdx = 2
                    while (candidate in idsClaimedByOtherFiles || candidate in batchExamIds) {
                        candidate = "${bundle.exam.id}_f_${fileHashTag}_$suffixIdx"
                        suffixIdx++
                    }
                    candidate
                }
                val resolvedQuestions = if (resolvedExamId == bundle.exam.id) {
                    bundle.questions
                } else {
                    bundle.questions.mapIndexed { qIdx, q ->
                        val qSuffix = q.id.substringAfter("_q_", (qIdx + 1).toString())
                        q.copy(
                            id = "${resolvedExamId}_q_$qSuffix",
                            examId = resolvedExamId
                        )
                    }
                }

                val existingExam = database.examDao().getExamById(resolvedExamId)
                val preservedFromExisting = existingExam?.effectiveCourseIds()?.filter { oldCid ->
                    originalCids.any { orig ->
                        com.example.data.firebase.PackageAccessResolver.anyIdMatches(oldCid, listOf(orig))
                    }
                }.orEmpty()
                val mergedCids = (listOf(ownerCourse.id) + matchingOwners.map { it.id } + remappedCids + preservedFromExisting).distinct()
                val primaryCid = if (existingExam != null && existingExam.courseId in mergedCids) {
                    existingExam.courseId
                } else {
                    ownerCourse.id
                }
                val rawFixedExam = bundle.exam.copy(
                    id = resolvedExamId,
                    courseId = primaryCid,
                    courseTitle = ownerCourse.title,
                    courseIds = mergedCids.joinToString(",")
                )
                val matchedControl = com.example.data.firebase.AdminVisibilityFilter
                    .findMatchingExamControl(rawFixedExam, examControls)
                val fixedExam = if (matchedControl != null) {
                    com.example.data.firebase.AdminVisibilityFilter.applyExamControlPatch(rawFixedExam, matchedControl)
                } else {
                    rawFixedExam
                }
                database.examDao().upsertExamWithQuestions(fixedExam, resolvedQuestions)
                matchingOwners.forEach { owner ->
                    importedExamIdsByCourse.getOrPut(owner.id) { mutableSetOf() }.add(fixedExam.id)
                }
                importedExamIdsByCourse.getOrPut(ownerCourse.id) { mutableSetOf() }.add(fixedExam.id)
                batchExamIds.add(fixedExam.id)
                claimedIdsByFileKey.getOrPut(currentFileKey) { mutableSetOf() }.add(fixedExam.id)
                updatedBundles.add(bundle.copy(exam = fixedExam, questions = resolvedQuestions))
            }
            onBatchExamsUpserted(batchIdx, batchExamIds)
        }

        val resolvedCourses = resolvedCoursesById.values.toList()
        if (allFilesResolved) {
            for (c in resolvedCourses) {
                val activeIdsForCourse = importedExamIdsByCourse[c.id].orEmpty() + cachedExamIdsUnion
                if (activeIdsForCourse.isNotEmpty()) {
                    pruneDeletedExamsInCourse(c.id, activeIdsForCourse)
                }
            }
        }

        if (enroll == true) {
            resolvedCourses.forEach { rc ->
                com.example.data.backup.DeletedProgressTombstones.clearExamCourseDeleted(context, rc.id)
            }
        }
        val allImportedIds = updatedBundles.map { it.exam.id }.toSet()
        backupManager.restoreSavedExamAttemptsForExamIds(allImportedIds)

        val totalQuestions = updatedBundles.sumOf { it.questions.size }
        val totalSkipped = parsedList.sumOf { it.third.skippedRows }
        val allWarnings = parsedList.flatMap { it.third.warnings }.distinct()
        return CatalogExamSyncOutcome(
            result = ExamExcelImportResult(
                courses = resolvedCourses,
                exams = updatedBundles,
                totalQuestions = totalQuestions,
                skippedRows = totalSkipped,
                warnings = allWarnings
            ),
            contentSha256 = payloadSha256,
            updated = forceMetaUpdated || updatedBundles.isNotEmpty()
        )
    }

    private suspend fun pruneDeletedExamsInCourse(courseId: String, activeExamIds: Set<String>): Boolean {
        var pruned = false
        val existingExams = getExamsByCourseIdList(courseId)
        for (oldExam in existingExams) {
            if (oldExam.id !in activeExamIds) {
                val remainingCids = oldExam.effectiveCourseIds()
                    .filterNot { cid ->
                        cid == courseId || com.example.data.firebase.PackageAccessResolver.anyIdMatches(courseId, listOf(cid))
                    }
                if (remainingCids.isNotEmpty()) {
                    val nextPrimary = if (oldExam.courseId in remainingCids) oldExam.courseId else remainingCids.first()
                    database.examDao().updateExam(
                        oldExam.copy(
                            courseId = nextPrimary,
                            courseIds = remainingCids.joinToString(",")
                        )
                    )
                } else {
                    val attemptCount = database.examDao().getAttemptsCountForExam(oldExam.id)
                    if (attemptCount == 0) {
                        database.examDao().deleteExamById(oldExam.id)
                    } else if (!oldExam.status.equals("Archive", ignoreCase = true)) {
                        database.examDao().updateExamStatus(oldExam.id, "Archive")
                    }
                }
                pruned = true
            }
        }
        return pruned
    }

    suspend fun importQuestionBankFile(content: String, clearExisting: Boolean = false, bankName: String = "General QB"): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val items = FileParsers.parseQuestionBankAny(content, bankName)
            if (items.isNotEmpty()) {
                val targetBank = items.firstOrNull()?.bankName ?: bankName
                // Pre-gather all existing question progress by ID before any deletion
                val existingQuestions = database.questionBankDao().getAllQuestionsList()
                val existingProgMap = existingQuestions.associate {
                    it.id to QbProgressRecord(it.id, it.status, it.timesAnswered, it.lastAnsweredAt, it.bankName)
                }
                val savedProgressMap = backupManager.getSavedQbProgressMap()
                val combinedProgMap = savedProgressMap + existingProgMap

                if (clearExisting) {
                    database.questionBankDao().deleteQuestionsByBankName(targetBank)
                }
                com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, targetBank)
                database.questionBankDao().insertOrMergeQuestions(items, combinedProgMap)
                backupManager.saveQbProgressBackupFile()
                Result.success(items.size)
            } else {
                Result.failure(Exception("No valid Question Bank questions found"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importQuestionBankFromBytes(bytes: ByteArray, fileName: String, clearExisting: Boolean = false): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val items = FileParsers.parseQuestionBankFromBytes(bytes, fileName)
            if (items.isNotEmpty()) {
                val targetBank = items.firstOrNull()?.bankName ?: fileName.substringBeforeLast(".").ifBlank { "General QB" }
                // Pre-gather all existing question progress by ID before any deletion
                val existingQuestions = database.questionBankDao().getAllQuestionsList()
                val existingProgMap = existingQuestions.associate {
                    it.id to QbProgressRecord(it.id, it.status, it.timesAnswered, it.lastAnsweredAt, it.bankName)
                }
                val savedProgressMap = backupManager.getSavedQbProgressMap()
                val combinedProgMap = savedProgressMap + existingProgMap

                if (clearExisting) {
                    database.questionBankDao().deleteQuestionsByBankName(targetBank)
                }
                com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, targetBank)
                database.questionBankDao().insertOrMergeQuestions(items, combinedProgMap)
                backupManager.saveQbProgressBackupFile()
                Result.success(items.size)
            } else {
                Result.failure(Exception("No valid Question Bank questions found in $fileName"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importQuestionBankFromUrl(
        inputUrl: String,
        clearExisting: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val downloadedFiles = GoogleDriveSyncService.fetchFilesFromInput(inputUrl)
            if (downloadedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("No readable files found in the provided link."))
            }
            val allQuestions = mutableListOf<QuestionBankEntity>()
            for (file in downloadedFiles) {
                val questions = FileParsers.parseQuestionBankFromBytes(file.bytes, file.fileName)
                allQuestions.addAll(questions)
            }
            if (allQuestions.isNotEmpty()) {
                // Pre-gather all existing question progress by ID before any deletion
                val existingQuestions = database.questionBankDao().getAllQuestionsList()
                val existingProgMap = existingQuestions.associate {
                    it.id to QbProgressRecord(it.id, it.status, it.timesAnswered, it.lastAnsweredAt, it.bankName)
                }
                val savedProgressMap = backupManager.getSavedQbProgressMap()
                val combinedProgMap = savedProgressMap + existingProgMap

                if (clearExisting) {
                    database.questionBankDao().getAllQuestionsList().forEach {
                        database.questionBankDao().deleteQuestion(it)
                    }
                }
                allQuestions.map { it.bankName.ifBlank { "General QB" } }.distinct().forEach { bank ->
                    com.example.data.backup.DeletedProgressTombstones.clearBankDeleted(context, bank)
                }
                database.questionBankDao().insertOrMergeQuestions(allQuestions, combinedProgMap)
                backupManager.saveQbProgressBackupFile()
                Result.success(allQuestions.size)
            } else {
                Result.failure(Exception("No valid Question Bank questions found in the link data."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun backupQbProgress(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val json = backupManager.generateQbProgressJsonString()
            backupManager.saveQbProgressBackupFile()
            Result.success(json)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreQbProgress(jsonContent: String): Result<Int> = withContext(Dispatchers.IO) {
        backupManager.restoreQbProgressFromJsonString(jsonContent)
    }

    fun getQbProgressBackupFile(): java.io.File = backupManager.getQbProgressBackupFile()

    // ---------------------------------------------------------
    // Exam Import & Management (Excel / CSV / Google Drive)
    // ---------------------------------------------------------
    suspend fun importExamsFromBytes(
        bytes: ByteArray,
        fileName: String,
        replaceExisting: Boolean = false
    ): Result<ExamExcelImportResult> = withContext(Dispatchers.IO) {
        try {
            val parsed = ExamExcelParser.parseFromBytes(bytes, fileName)
            if (replaceExisting) {
                database.examDao().clearAllExams()
                database.examDao().clearAllExamCourses()
            }
            for (course in parsed.courses) {
                database.examDao().upsertExamCoursePreservingEnrollment(course, forceEnrolled = if (course.isEnrolled) true else null)
            }
            for (bundle in parsed.exams) {
                database.examDao().upsertExamWithQuestions(bundle.exam, bundle.questions)
            }
            backupManager.restoreSavedExamAttemptsForExamIds(parsed.exams.map { it.exam.id }.toSet())
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importExamsFromUrl(
        inputUrl: String,
        replaceExisting: Boolean = false
    ): Result<ExamExcelImportResult> = withContext(Dispatchers.IO) {
        try {
            val downloadedFiles = GoogleDriveSyncService.fetchFilesFromInput(inputUrl)
            if (downloadedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("No readable Excel/CSV files found in the provided link."))
            }
            if (replaceExisting) {
                database.examDao().clearAllExams()
                database.examDao().clearAllExamCourses()
            }
            val allCourses = linkedMapOf<String, ExamCourseEntity>()
            val allBundles = mutableListOf<com.example.data.parser.ParsedExamBundle>()
            var totalQuestions = 0
            var totalSkipped = 0
            val allWarnings = mutableListOf<String>()

            for (file in downloadedFiles) {
                val parsed = ExamExcelParser.parseFromBytes(file.bytes, file.fileName)
                for (course in parsed.courses) {
                    val enriched = course.copy(sourceUrl = course.sourceUrl.ifBlank { inputUrl })
                    database.examDao().upsertExamCoursePreservingEnrollment(
                        enriched,
                        forceEnrolled = if (enriched.isEnrolled) true else null
                    )
                    allCourses[enriched.id] = enriched
                }
                for (bundle in parsed.exams) {
                    database.examDao().upsertExamWithQuestions(bundle.exam, bundle.questions)
                }
                allBundles.addAll(parsed.exams)
                totalQuestions += parsed.totalQuestions
                totalSkipped += parsed.skippedRows
                allWarnings.addAll(parsed.warnings)
            }

            if (allBundles.isEmpty() && allCourses.isEmpty()) {
                Result.failure(Exception("No valid exams were found in the linked Excel/CSV files."))
            } else {
                Result.success(
                    ExamExcelImportResult(
                        courses = allCourses.values.toList(),
                        exams = allBundles,
                        totalQuestions = totalQuestions,
                        skippedRows = totalSkipped,
                        warnings = allWarnings.take(10)
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setExamCourseEnrolled(courseId: String, enrolled: Boolean): ExamCourseEntity? = withContext(Dispatchers.IO) {
        if (enrolled) {
            com.example.data.backup.DeletedProgressTombstones.clearExamCourseDeleted(context, courseId)
        }
        database.examDao().setExamCourseEnrolled(courseId, enrolled)
        database.examDao().getExamCourseById(courseId)
    }

    suspend fun unenrollExamCourse(courseId: String, keepProgress: Boolean = true): ExamCourseEntity? = withContext(Dispatchers.IO) {
        if (keepProgress) {
            com.example.data.backup.DeletedProgressTombstones.clearExamCourseDeleted(context, courseId)
            try {
                backupManager.saveExamProgressBackupFile()
            } catch (_: Exception) {}
        } else {
            database.examDao().deleteAttemptsByCourseId(courseId)
            try {
                backupManager.removeExamCourseFromProgressBackup(courseId)
            } catch (_: Exception) {}
            com.example.data.backup.DeletedProgressTombstones.markExamCourseDeleted(context, courseId)
        }
        database.examDao().setExamCourseEnrolled(courseId, false)
        database.examDao().getExamCourseById(courseId)
    }

    suspend fun deleteExamCourse(courseId: String) = withContext(Dispatchers.IO) {
        database.examDao().deleteExamsByCourseId(courseId)
        database.examDao().deleteExamCourseById(courseId)
    }

    suspend fun updateExamStatus(examId: String, status: String) = withContext(Dispatchers.IO) {
        database.examDao().updateExamStatus(examId, status)
    }

    suspend fun getAttemptsForCourseList(courseId: String): List<ExamAttemptEntity> = withContext(Dispatchers.IO) {
        database.examDao().getAllAttemptsList().filter { it.examCourseId == courseId }
    }

    suspend fun saveExamMetadata(exam: ExamEntity) = withContext(Dispatchers.IO) {
        database.examDao().insertExam(exam.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteExam(examId: String) = withContext(Dispatchers.IO) {
        database.examDao().deleteExamById(examId)
    }

    suspend fun clearAllExams() = withContext(Dispatchers.IO) {
        database.examDao().clearAllExams()
        database.examDao().clearAllExamCourses()
    }

    suspend fun recordExamAttempt(attempt: ExamAttemptEntity) = withContext(Dispatchers.IO) {
        if (attempt.examCourseId.isNotBlank()) {
            com.example.data.backup.DeletedProgressTombstones.clearExamCourseDeleted(context, attempt.examCourseId)
        }
        database.examDao().insertAttempt(attempt)
        backupManager.saveExamProgressBackupFile()
    }

    /**
     * Resets all user-specific learning progress, quiz statistics, reading positions,
     * bookmarks/highlights/notes, exam attempts, and archived progress when signing out
     * or switching accounts.
     */
    suspend fun clearLocalUserProgressForAccountSwitch() = withContext(Dispatchers.IO) {
        database.vocabularyDao().resetAllWordProgress()
        database.questionBankDao().resetAllQuestionProgress()
        database.userProgressDao().clearAll()
        database.archivedWordProgressDao().clearAll()
        database.bookDao().resetAllReadingProgress()
        database.bookDao().clearAllBookmarks()
        database.bookDao().clearAllHighlights()
        database.bookDao().clearAllNotes()
        database.deletedArticleDao().clearAll()
        database.examDao().clearAllAttempts()
        database.examDao().getAllExamCoursesList().forEach { ec ->
            if (ec.isEnrolled) {
                database.examDao().setExamCourseEnrolled(ec.id, false)
            }
        }
        backupManager.clearExamProgressBackupFile()
    }

    suspend fun resetAllData(userId: String = "1235") = withContext(Dispatchers.IO) {
        database.vocabularyDao().clearAll()
        database.questionBankDao().clearAll()
        database.articleBookGroupDao().clearAll()
        database.articleDao().clearAll()
        database.courseDao().clearAll()
        database.examDao().clearAllExams()
        database.examDao().clearAllExamCourses()
        val emptyProgress = UserProgressEntity(
            userId = userId,
            totalWords = 0,
            knowCount = 0,
            confusionCount = 0,
            dontKnowCount = 0,
            unratedCount = 0,
            streakDays = 1,
            quizCompleted = 0,
            quizTotalScore = 0
        )
        database.userProgressDao().insertOrUpdate(emptyProgress)
    }
}
