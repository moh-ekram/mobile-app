package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.example.data.local.AppDatabase
import com.example.data.model.UserProgressEntity
import com.example.data.model.VocabularyWordEntity
import com.example.data.model.CourseEntity
import com.example.data.model.ArticleEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.ArchivedWordProgressEntity
import com.example.data.model.ExamAttemptEntity
import com.example.data.parser.FileParsers
import com.example.widget.DailyVocabWidgetProvider
import com.example.notification.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedWordProgressRecord(
    val id: String,
    val word: String,
    val status: String,
    val timesReviewed: Int = 0,
    val lastReviewedAt: Long = 0L,
    val quizCorrectCount: Int = 0,
    val quizIncorrectCount: Int = 0,
    val lastQuizStatus: String? = null,
    val isReported: Boolean = false,
    val reportReason: String? = null
)

class BackupManager(private val context: Context, private val database: AppDatabase) {

    private val prefs = context.getSharedPreferences("memorizer_prefs", Context.MODE_PRIVATE)

    /**
     * Gets the custom folder URI if user has selected a custom folder via SAF.
     */
    fun getCustomTreeUri(): String? {
        return prefs.getString("custom_backup_tree_uri", null)
    }

    fun setCustomTreeUri(uriString: String) {
        prefs.edit().putString("custom_backup_tree_uri", uriString).apply()
    }

    /**
     * App-specific external storage directory where backup files are saved automatically.
     * Safe on all Android versions (Android 10+ scoped storage compliant) with zero permission issues (no EACCES).
     */
    fun getBackupDirectory(): File {
        val externalDir = context.getExternalFilesDir("backup")
        val dir = externalDir ?: File(context.filesDir, "backup")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getJsonBackupFile(): File = File(getBackupDirectory(), "memorizer_progress.json")
    fun getCsvBackupFile(): File = File(getBackupDirectory(), "memorizer_vocabulary.csv")
    fun getQbProgressBackupFile(): File = File(getBackupDirectory(), "qb_progress.json")
    fun getExamProgressBackupFile(): File = File(getBackupDirectory(), "exam_progress.json")

    internal suspend fun serializeExamAttemptsJsonArray(): JSONArray {
        val arr = JSONArray()
        val attempts = try {
            database.examDao().getAllAttemptsList()
        } catch (_: Exception) {
            emptyList()
        }
        attempts.forEach { att ->
            arr.put(JSONObject().apply {
                put("id", att.id)
                put("examId", att.examId)
                put("examTitle", att.examTitle)
                put("attemptedAt", att.attemptedAt)
                put("totalQuestions", att.totalQuestions)
                put("answeredCount", att.answeredCount)
                put("correctCount", att.correctCount)
                put("wrongCount", att.wrongCount)
                put("skippedCount", att.skippedCount)
                put("obtainedMarks", att.obtainedMarks)
                put("totalMarks", att.totalMarks)
                put("passed", att.passed)
                put("durationSecondsUsed", att.durationSecondsUsed)
                put("examCourseId", att.examCourseId)
                put("answersJson", att.answersJson)
                put("isRunningAttempt", att.isRunningAttempt)
                put("participantUid", att.participantUid)
                put("participantName", att.participantName)
            })
        }
        return arr
    }

    internal suspend fun serializeExamEnrollmentsJsonArray(): JSONArray {
        val arr = JSONArray()
        val courses = try {
            database.examDao().getAllExamCoursesList()
        } catch (_: Exception) {
            emptyList()
        }
        courses.filter { it.isEnrolled }.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("isEnrolled", true)
            })
        }
        return arr
    }

    suspend fun saveExamProgressBackupFile(): Unit = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject().apply {
                put("type", "exam_progress_backup")
                put("timestamp", System.currentTimeMillis())
                put("examAttempts", serializeExamAttemptsJsonArray())
                put("examEnrollments", serializeExamEnrollmentsJsonArray())
            }
            getExamProgressBackupFile().writeText(root.toString(2), Charsets.UTF_8)
        } catch (_: Exception) {}
    }

    fun clearExamProgressBackupFile() {
        try {
            val f = getExamProgressBackupFile()
            if (f.exists()) f.delete()
        } catch (_: Exception) {}
    }

    suspend fun restoreSavedExamAttemptsForExamIds(examIds: Set<String>): Int = withContext(Dispatchers.IO) {
        if (examIds.isEmpty()) return@withContext 0
        val file = getExamProgressBackupFile()
        if (!file.exists() || file.length() == 0L) return@withContext 0
        try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("examAttempts") ?: return@withContext 0
            val existingAttemptIds = database.examDao().getAllAttemptsList().map { it.id }.toSet()
            val toInsert = mutableListOf<ExamAttemptEntity>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val attId = obj.optString("id", "").trim()
                val examId = obj.optString("examId", "").trim()
                if (attId.isBlank() || examId !in examIds || attId in existingAttemptIds) continue
                toInsert.add(parseExamAttemptJson(obj))
            }
            if (toInsert.isNotEmpty()) {
                database.examDao().insertAttempts(toInsert)
            }
            toInsert.size
        } catch (_: Exception) {
            0
        }
    }

    private fun parseExamAttemptJson(obj: JSONObject): ExamAttemptEntity {
        return ExamAttemptEntity(
            id = obj.optString("id", ""),
            examId = obj.optString("examId", ""),
            examTitle = obj.optString("examTitle", ""),
            attemptedAt = obj.optLong("attemptedAt", System.currentTimeMillis()),
            totalQuestions = obj.optInt("totalQuestions", 0),
            answeredCount = obj.optInt("answeredCount", 0),
            correctCount = obj.optInt("correctCount", 0),
            wrongCount = obj.optInt("wrongCount", 0),
            skippedCount = obj.optInt("skippedCount", 0),
            obtainedMarks = obj.optDouble("obtainedMarks", 0.0),
            totalMarks = obj.optDouble("totalMarks", 0.0),
            passed = obj.optBoolean("passed", false),
            durationSecondsUsed = obj.optInt("durationSecondsUsed", 0),
            examCourseId = obj.optString("examCourseId", ""),
            answersJson = obj.optString("answersJson", "{}").ifBlank { "{}" },
            isRunningAttempt = obj.optBoolean("isRunningAttempt", true),
            participantUid = obj.optString("participantUid", ""),
            participantName = obj.optString("participantName", "")
        )
    }

    /**
     * Generates a separate JSON backup string containing ONLY Question Bank progress (no questions data).
     * Format: { "type": "qb_progress_backup", "timestamp": ..., "count": ..., "progress": [{ "id": ..., "status": ..., "timesAnswered": ..., "lastAnsweredAt": ..., "bankName": ... }] }
     */
    suspend fun generateQbProgressJsonString(): String = withContext(Dispatchers.IO) {
        val questions = database.questionBankDao().getAllQuestionsList()
        val jsonRoot = JSONObject()
        jsonRoot.put("type", "qb_progress_backup")
        jsonRoot.put("version", "1.0")
        jsonRoot.put("timestamp", System.currentTimeMillis())
        jsonRoot.put("count", questions.size)

        val progArray = JSONArray()
        questions.forEach { q ->
            val pObj = JSONObject()
            pObj.put("id", q.id)
            pObj.put("status", q.status)
            pObj.put("timesAnswered", q.timesAnswered)
            pObj.put("lastAnsweredAt", q.lastAnsweredAt)
            pObj.put("bankName", q.bankName)
            pObj.put("prompt", q.question.trim())
            progArray.put(pObj)
        }
        jsonRoot.put("progress", progArray)
        jsonRoot.toString(2)
    }

    /**
     * Saves the QB progress backup file directly to local backup directory and SAF linked folder.
     */
    suspend fun saveQbProgressBackupFile(): Result<File> = withContext(Dispatchers.IO) {
        try {
            val jsonText = generateQbProgressJsonString()
            val file = getQbProgressBackupFile()
            file.writeText(jsonText, Charsets.UTF_8)

            // Also write to custom linked folder if SAF is granted
            val treeUriStr = getCustomTreeUri()
            if (treeUriStr != null) {
                try {
                    val treeUri = Uri.parse(treeUriStr)
                    writeToSafTree(treeUri, "qb_progress.json", "application/json", jsonText.toByteArray(Charsets.UTF_8))
                } catch (e: Exception) {
                    android.util.Log.e("BackupManager", "Failed writing qb_progress to SAF tree: ${e.message}")
                }
            }
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Reads saved QB progress map from qb_progress.json on disk if present.
     */
    suspend fun getSavedQbProgressMap(): Map<String, com.example.data.model.QbProgressRecord> = withContext(Dispatchers.IO) {
        val file = getQbProgressBackupFile()
        if (!file.exists() || file.length() == 0L) return@withContext emptyMap()
        try {
            val content = file.readText(Charsets.UTF_8)
            parseQbProgressJsonToMap(content)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /**
     * Reads saved vocabulary word progress from memorizer_progress.json (or memorizer_backup.json) on disk if present.
     * Maps by both word ID and normalized word text.
     */
    suspend fun getSavedWordProgressMap(): Map<String, SavedWordProgressRecord> = withContext(Dispatchers.IO) {
        val map = mutableMapOf<String, SavedWordProgressRecord>()
        try {
            val jsonFile = if (getJsonBackupFile().exists() && getJsonBackupFile().length() > 0) {
                getJsonBackupFile()
            } else {
                val alt = File(getBackupDirectory(), "memorizer_backup.json")
                if (alt.exists() && alt.length() > 0) alt else null
            }

            if (jsonFile != null) {
                val content = jsonFile.readText(Charsets.UTF_8)
                val root = JSONObject(content)
                val wordsArr = root.optJSONArray("words") ?: root.optJSONArray("vocabulary") ?: JSONArray()
                for (i in 0 until wordsArr.length()) {
                    val obj = wordsArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val word = obj.optString("word").trim()
                    val status = obj.optString("status", "unrated")
                    val timesReviewed = obj.optInt("timesReviewed", 0)
                    val lastReviewedAt = obj.optLong("lastReviewedAt", 0L)
                    val quizCorrect = obj.optInt("quizCorrectCount", 0)
                    val quizIncorrect = obj.optInt("quizIncorrectCount", 0)
                    val lastQuizStatus = if (obj.has("lastQuizStatus")) obj.optString("lastQuizStatus") else null
                    val isReported = obj.optBoolean("isReported", false)
                    val reportReason = if (obj.has("reportReason")) obj.optString("reportReason") else null

                    val record = SavedWordProgressRecord(
                        id = id,
                        word = word,
                        status = status,
                        timesReviewed = timesReviewed,
                        lastReviewedAt = lastReviewedAt,
                        quizCorrectCount = quizCorrect,
                        quizIncorrectCount = quizIncorrect,
                        lastQuizStatus = lastQuizStatus,
                        isReported = isReported,
                        reportReason = reportReason
                    )
                    // Per user instruction:
                    // "word এর প্রগ্রেস শুধু মৌলিক ও এককভাবে id কলাম অনুযায়ী ম্যাচ হবে৷ কোনভাবেই অন্য কোন কলামের ডেটার সাথে মিলিয়ে ম্যাচ করবে না।"
                    if (id.isNotBlank()) {
                        map[id] = record
                    }
                }
            }
        } catch (_: Exception) {}
        map
    }

    fun parseQbProgressJsonToMap(jsonStr: String): Map<String, com.example.data.model.QbProgressRecord> {
        val map = mutableMapOf<String, com.example.data.model.QbProgressRecord>()
        try {
            val trimmed = jsonStr.trim()
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("progress")
                    ?: root.optJSONArray("items")
                    ?: root.optJSONArray("qb_progress")
                    ?: root.optJSONArray("data")
                    ?: JSONArray()
            }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val prompt = obj.optString("prompt", obj.optString("question", obj.optString("q", obj.optString("title", obj.optString("stem", ""))))).trim()
                var id = obj.optString("id", obj.optString("qbId", "")).trim()
                if (id.isBlank() && prompt.isNotBlank()) {
                    id = "qb_${prompt.hashCode()}"
                }
                if (id.isNotBlank()) {
                    val status = obj.optString("status", "unrated")
                    val timesAnswered = obj.optInt("timesAnswered", 0)
                    val lastAnsweredAt = obj.optLong("lastAnsweredAt", 0L)
                    val bankName = if (obj.has("bankName")) obj.optString("bankName", null) else null
                    map[id] = com.example.data.model.QbProgressRecord(
                        id = id,
                        status = status,
                        timesAnswered = timesAnswered,
                        lastAnsweredAt = lastAnsweredAt,
                        bankName = bankName,
                        questionPrompt = prompt
                    )
                }
            }
        } catch (_: Exception) {}
        return map
    }

    private fun normalizePrompt(text: String): String {
        val key = text.lowercase().trim().replace(Regex("[^\\p{L}\\p{Nd}]"), "")
        return if (key.isNotBlank()) key else text.lowercase().trim()
    }

    /**
     * Restores QB progress from a progress JSON string by matching question ID numbers or prompts.
     * Sets progress (status, timesAnswered, lastAnsweredAt) for each matched question in the database.
     * Supports all Unicode languages including Bengali characters seamlessly.
     */
    suspend fun restoreQbProgressFromJsonString(jsonStr: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val progressMap = parseQbProgressJsonToMap(jsonStr)
            if (progressMap.isEmpty()) {
                return@withContext Result.failure(Exception("No progress records found in file."))
            }

            var matchedCount = 0
            val allQuestions = database.questionBankDao().getAllQuestionsList()
            val questionMapById = allQuestions.associateBy { it.id }
            val questionMapByNormPrompt = allQuestions.associateBy { normalizePrompt(it.question) }
            val questionMapByRawPrompt = allQuestions.associateBy { it.question.trim().lowercase() }

            progressMap.forEach { (id, prog) ->
                val normPrompt = normalizePrompt(prog.questionPrompt)
                val rawPrompt = prog.questionPrompt.trim().lowercase()
                val existing = questionMapById[id]
                    ?: questionMapById[id.replace("qb_", "")]
                    ?: questionMapById["qb_$id"]
                    ?: (if (normPrompt.isNotBlank()) questionMapByNormPrompt[normPrompt] else null)
                    ?: (if (rawPrompt.isNotBlank()) questionMapByRawPrompt[rawPrompt] else null)

                if (existing != null) {
                    database.questionBankDao().updateQuestionProgress(
                        id = existing.id,
                        status = prog.status,
                        timesAnswered = prog.timesAnswered,
                        lastAnsweredAt = prog.lastAnsweredAt
                    )
                    matchedCount++
                }
            }

            // Also persist to local qb_progress.json (merging with existing progress) so future question imports will match and set progress automatically
            val existingLocalMap = getSavedQbProgressMap()
            val mergedMap = existingLocalMap + progressMap
            val file = getQbProgressBackupFile()
            file.writeText(jsonTextOrProgress(jsonStr, mergedMap), Charsets.UTF_8)

            val reportCount = if (matchedCount > 0) matchedCount else progressMap.size
            Result.success(reportCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun jsonTextOrProgress(original: String, map: Map<String, com.example.data.model.QbProgressRecord>): String {
        return try {
            val root = JSONObject()
            root.put("type", "qb_progress_backup")
            root.put("version", "1.0")
            root.put("timestamp", System.currentTimeMillis())
            root.put("count", map.size)
            val arr = JSONArray()
            map.values.forEach { p ->
                val obj = JSONObject()
                obj.put("id", p.id)
                obj.put("status", p.status)
                obj.put("timesAnswered", p.timesAnswered)
                obj.put("lastAnsweredAt", p.lastAnsweredAt)
                obj.put("bankName", p.bankName)
                if (p.questionPrompt.isNotBlank()) obj.put("prompt", p.questionPrompt)
                arr.put(obj)
            }
            root.put("progress", arr)
            root.toString(2)
        } catch (_: Exception) {
            original
        }
    }

    fun getBackupPathString(): String {
        val treeUri = getCustomTreeUri()
        if (treeUri != null) {
            return "SAF Linked Folder"
        }
        return getBackupDirectory().absolutePath
    }

    /**
     * Retrieves the set of courses selected by user for study and backup.
     */
    fun getSelectedCourseIds(): Set<String>? {
        val coursePrefs = context.getSharedPreferences("memorizer_course_prefs", Context.MODE_PRIVATE)
        return coursePrefs.getStringSet("selected_course_ids", null)?.takeIf { it.isNotEmpty() }
    }

    /**
     * Generates the complete JSON backup string containing courses, flashcards, articles, games, and questions.
     * Only includes data belonging to selectedCourseIds if specified.
     */
    suspend fun generateBackupJsonString(userId: String = "1235", selectedCourseIds: Set<String>? = null): String = withContext(Dispatchers.IO) {
        val targetCourseIds = selectedCourseIds
        val allCourses = database.courseDao().getAllCoursesList()
        val courses = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
            allCourses.filter { it.id in targetCourseIds }
        } else {
            allCourses
        }

        val allWords = database.vocabularyDao().getAllWordsList()
        val words = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
            allWords.filter { it.courseId in targetCourseIds }
        } else {
            allWords
        }

        val allArticles = database.articleDao().getAllArticlesList()
        val articles = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
            allArticles.filter { it.courseId == null || it.courseId in targetCourseIds }
        } else {
            allArticles
        }

        val questions = database.questionBankDao().getAllQuestionsList()
        val progress = database.userProgressDao().getProgressOnce(userId)

        val courseMap = courses.associateBy { it.id }

        val jsonRoot = JSONObject()
        jsonRoot.put("app", "Memorizer")
        jsonRoot.put("version", "2.0")
        jsonRoot.put("userId", userId)
        jsonRoot.put("timestamp", System.currentTimeMillis())

        val coursesArray = JSONArray()
        courses.forEach { c ->
            val cObj = JSONObject()
            cObj.put("id", c.id)
            cObj.put("title", c.title)
            cObj.put("description", c.description ?: "")
            cObj.put("createdAt", c.createdAt)
            cObj.put("columnHeadersJson", c.columnHeadersJson ?: "")
            coursesArray.put(cObj)
        }
        jsonRoot.put("courses", coursesArray)

        val statsObj = JSONObject()
        statsObj.put("totalWords", words.size)
        statsObj.put("totalCourses", courses.size)
        statsObj.put("knowCount", words.count { it.status == "know" })
        statsObj.put("confusionCount", words.count { it.status == "confusion" })
        statsObj.put("dontKnowCount", words.count { it.status == "dont_know" })
        statsObj.put("unratedCount", words.count { it.status == "unrated" })
        jsonRoot.put("statistics", statsObj)

        // User Profile & Photo serialization
        val profilePrefs = context.getSharedPreferences("memorizer_user_profile", Context.MODE_PRIVATE)
        val profileObj = JSONObject()
        val displayName = profilePrefs.getString("display_name", "User #1235") ?: "User #1235"
        val avatarUri = profilePrefs.getString("avatar_uri", null)
        val targetExam = profilePrefs.getString("target_exam", "GRE / IELTS") ?: "GRE / IELTS"
        val dailyGoal = profilePrefs.getInt("daily_goal", 20)
        val bio = profilePrefs.getString("bio", "Aiming for GRE 330+ and IELTS 8.0") ?: "Aiming for GRE 330+ and IELTS 8.0"
        profileObj.put("displayName", displayName)
        profileObj.put("avatarUri", avatarUri ?: "")
        profileObj.put("targetExam", targetExam)
        profileObj.put("dailyGoal", dailyGoal)
        profileObj.put("bio", bio)

        val avatarFile = File(context.filesDir, "profile_avatar.jpg")
        if (avatarFile.exists() && avatarFile.length() > 0) {
            try {
                val bytes = avatarFile.readBytes()
                val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                profileObj.put("avatarBase64", base64)
            } catch (e: Exception) {
                android.util.Log.e("BackupManager", "Failed to encode avatarBase64: ${e.message}")
            }
        }
        jsonRoot.put("profile", profileObj)

        val flaggedWordIdsArray = JSONArray()
        val wordsArray = JSONArray()
        words.forEach { w ->
            val wObj = JSONObject()
            wObj.put("id", w.id)
            wObj.put("word", w.word)
            wObj.put("meaning", w.meaning)
            wObj.put("group", w.group)
            wObj.put("synonyms", w.synonyms ?: "")
            wObj.put("extraWord", w.extraWord ?: "")
            wObj.put("extraMeaning", w.extraMeaning ?: "")
            wObj.put("example", w.example ?: "")
            wObj.put("mnemonic", w.mnemonic ?: "")
            wObj.put("status", w.status)
            wObj.put("courseId", w.courseId)
            wObj.put("courseTitle", courseMap[w.courseId]?.title ?: "General Course")
            wObj.put("customPlacesJson", w.customPlacesJson ?: "")
            wObj.put("lastQuizStatus", w.lastQuizStatus ?: "not_studied")
            wObj.put("quizCorrectCount", w.quizCorrectCount)
            wObj.put("quizIncorrectCount", w.quizIncorrectCount)
            wObj.put("isReported", w.isReported)
            wObj.put("reportReason", w.reportReason ?: "")
            if (w.isReported) {
                flaggedWordIdsArray.put(w.id)
            }
            wordsArray.put(wObj)
        }
        jsonRoot.put("words", wordsArray)
        jsonRoot.put("flaggedWordIds", flaggedWordIdsArray)

        val articlesArray = JSONArray()
        articles.forEach { a ->
            val aObj = JSONObject()
            aObj.put("id", a.id)
            aObj.put("title", a.title)
            aObj.put("content", a.content)
            aObj.put("author", a.author)
            aObj.put("createdAt", a.createdAt)
            articlesArray.put(aObj)
        }
        jsonRoot.put("articles", articlesArray)

        val qbArray = JSONArray()
        questions.forEach { q ->
            val qObj = JSONObject()
            qObj.put("id", q.id)
            qObj.put("question", q.question)
            qObj.put("opt1", q.opt1)
            qObj.put("opt2", q.opt2)
            qObj.put("opt3", q.opt3)
            qObj.put("opt4", q.opt4)
            qObj.put("opt5", q.opt5)
            qObj.put("answer", q.answer)
            qObj.put("explanation", q.explanation ?: "")
            qObj.put("stem", q.stem ?: "")
            qObj.put("stemId", q.stemId ?: "")
            qObj.put("filter1", q.filter1 ?: "")
            qObj.put("filter2", q.filter2 ?: "")
            qObj.put("filter3", q.filter3 ?: "")
            qObj.put("filter1Label", q.filter1Label ?: "Course")
            qObj.put("filter2Label", q.filter2Label ?: "Q.type")
            qObj.put("filter3Label", q.filter3Label ?: "Session")
            qObj.put("bankName", q.bankName)
            qObj.put("status", q.status)
            qObj.put("timesAnswered", q.timesAnswered)
            qObj.put("lastAnsweredAt", q.lastAnsweredAt)
            qbArray.put(qObj)
        }
        jsonRoot.put("questionBank", qbArray)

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
        val pObj = JSONObject()
        pObj.put("userId", pToSave.userId)
        pObj.put("totalWords", pToSave.totalWords)
        pObj.put("knowCount", pToSave.knowCount)
        pObj.put("confusionCount", pToSave.confusionCount)
        pObj.put("dontKnowCount", pToSave.dontKnowCount)
        pObj.put("unratedCount", pToSave.unratedCount)
        pObj.put("streakDays", pToSave.streakDays)
        pObj.put("quizCompleted", pToSave.quizCompleted)
        pObj.put("quizTotalScore", pToSave.quizTotalScore)
        jsonRoot.put("progress", pObj)

        val archivedItems = try {
            database.archivedWordProgressDao().getAll()
        } catch (_: Exception) {
            emptyList()
        }
        val archivedArray = JSONArray()
        archivedItems.forEach { arch ->
            val aObj = JSONObject()
            aObj.put("id", arch.id)
            aObj.put("originalId", arch.originalId)
            aObj.put("word", arch.word)
            aObj.put("normalizedWord", arch.normalizedWord)
            aObj.put("courseId", arch.courseId)
            aObj.put("status", arch.status)
            aObj.put("timesReviewed", arch.timesReviewed)
            aObj.put("lastReviewedAt", arch.lastReviewedAt)
            aObj.put("isReported", arch.isReported)
            aObj.put("reportReason", arch.reportReason ?: "")
            aObj.put("lastQuizStatus", arch.lastQuizStatus ?: "not_studied")
            aObj.put("quizCorrectCount", arch.quizCorrectCount)
            aObj.put("quizIncorrectCount", arch.quizIncorrectCount)
            aObj.put("archivedAt", arch.archivedAt)
            archivedArray.put(aObj)
        }
        jsonRoot.put("archived_word_progress", archivedArray)

        // Exam Attempts (question-Id keyed answer scripts) & Exam Enrollments
        jsonRoot.put("examAttempts", serializeExamAttemptsJsonArray())
        jsonRoot.put("examEnrollments", serializeExamEnrollmentsJsonArray())

        // Preferred Settings & User Preferences Backup
        jsonRoot.put("settings", buildSettingsJson())

        jsonRoot.toString(2)
    }

    /**
     * Exports backup data directly to a user-chosen SAF file URI.
     */
    suspend fun exportBackupToUri(uri: Uri, userId: String = "1235", selectedCourseIds: Set<String>? = null): Result<String> = withContext(Dispatchers.IO) {
        try {
            val jsonText = generateBackupJsonString(userId, selectedCourseIds)
            context.contentResolver.openOutputStream(uri)?.use { os ->
                os.write(jsonText.toByteArray())
            } ?: return@withContext Result.failure(Exception("Failed to open output stream for selected file"))
            Result.success("Backup successfully exported to device!")
        } catch (e: Exception) {
            val friendlyError = "Export failed: ${e.localizedMessage ?: e.message}\n" +
                "Possible solution: Ensure sufficient storage space and select a writable folder like Downloads."
            Result.failure(Exception(friendlyError, e))
        }
    }

    /**
     * Generates or updates both JSON and CSV files on the device automatically.
     * Writes to the public Documents/MemorizerBackup folder and also to custom SAF folder if granted.
     * Only courses, vocabulary words, and articles belonging to selectedCourseIds are included.
     */
    suspend fun saveBackupFiles(userId: String = "1235", selectedCourseIds: Set<String>? = null): Result<Pair<File, File>> = withContext(Dispatchers.IO) {
        try {
            val targetCourseIds = selectedCourseIds
            val allCourses = database.courseDao().getAllCoursesList()
            val courses = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
                allCourses.filter { it.id in targetCourseIds }
            } else {
                allCourses
            }

            val allWords = database.vocabularyDao().getAllWordsList()
            val words = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
                allWords.filter { it.courseId in targetCourseIds }
            } else {
                allWords
            }

            val allArticles = database.articleDao().getAllArticlesList()
            val articles = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
                allArticles.filter { it.courseId == null || it.courseId in targetCourseIds }
            } else {
                allArticles
            }

            val questions = database.questionBankDao().getAllQuestionsList()
            val progress = database.userProgressDao().getProgressOnce(userId)

            val courseMap = courses.associateBy { it.id }

            // 1. JSON Backup content - Full Course Hierarchy & Associated Entities
            val jsonRoot = JSONObject()
            jsonRoot.put("app", "Memorizer")
            jsonRoot.put("version", "2.0")
            jsonRoot.put("userId", userId)
            jsonRoot.put("timestamp", System.currentTimeMillis())

            // Courses Array
            val coursesArray = JSONArray()
            courses.forEach { c ->
                val cObj = JSONObject()
                cObj.put("id", c.id)
                cObj.put("title", c.title)
                cObj.put("description", c.description ?: "")
                cObj.put("createdAt", c.createdAt)
                cObj.put("columnHeadersJson", c.columnHeadersJson ?: "")
                coursesArray.put(cObj)
            }
            jsonRoot.put("courses", coursesArray)

            // Statistics
            val statsObj = JSONObject()
            statsObj.put("totalWords", words.size)
            statsObj.put("totalCourses", courses.size)
            statsObj.put("knowCount", words.count { it.status == "know" })
            statsObj.put("confusionCount", words.count { it.status == "confusion" })
            statsObj.put("dontKnowCount", words.count { it.status == "dont_know" })
            statsObj.put("unratedCount", words.count { it.status == "unrated" })
            jsonRoot.put("statistics", statsObj)

            // User Profile & Photo serialization
            val profilePrefs = context.getSharedPreferences("memorizer_user_profile", Context.MODE_PRIVATE)
            val profileObj = JSONObject()
            val displayName = profilePrefs.getString("display_name", "User #1235") ?: "User #1235"
            val avatarUri = profilePrefs.getString("avatar_uri", null)
            val targetExam = profilePrefs.getString("target_exam", "GRE / IELTS") ?: "GRE / IELTS"
            val dailyGoal = profilePrefs.getInt("daily_goal", 20)
            val bio = profilePrefs.getString("bio", "Aiming for GRE 330+ and IELTS 8.0") ?: "Aiming for GRE 330+ and IELTS 8.0"
            profileObj.put("displayName", displayName)
            profileObj.put("avatarUri", avatarUri ?: "")
            profileObj.put("targetExam", targetExam)
            profileObj.put("dailyGoal", dailyGoal)
            profileObj.put("bio", bio)

            val avatarFile = File(context.filesDir, "profile_avatar.jpg")
            if (avatarFile.exists() && avatarFile.length() > 0) {
                try {
                    val bytes = avatarFile.readBytes()
                    val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                    profileObj.put("avatarBase64", base64)
                } catch (e: Exception) {
                    android.util.Log.e("BackupManager", "Failed to encode avatarBase64: ${e.message}")
                }
            }
            jsonRoot.put("profile", profileObj)

            // Words Array with course association
            val flaggedWordIdsArray = JSONArray()
            val wordsArray = JSONArray()
            words.forEach { w ->
                val wObj = JSONObject()
                wObj.put("id", w.id)
                wObj.put("word", w.word)
                wObj.put("meaning", w.meaning)
                wObj.put("group", w.group)
                wObj.put("synonyms", w.synonyms ?: "")
                wObj.put("extraWord", w.extraWord ?: "")
                wObj.put("extraMeaning", w.extraMeaning ?: "")
                wObj.put("example", w.example ?: "")
                wObj.put("mnemonic", w.mnemonic ?: "")
                wObj.put("status", w.status)
                wObj.put("courseId", w.courseId)
                wObj.put("courseTitle", courseMap[w.courseId]?.title ?: "General Course")
                wObj.put("customPlacesJson", w.customPlacesJson ?: "")
                wObj.put("lastQuizStatus", w.lastQuizStatus ?: "not_studied")
                wObj.put("quizCorrectCount", w.quizCorrectCount)
                wObj.put("quizIncorrectCount", w.quizIncorrectCount)
                wObj.put("timesReviewed", w.timesReviewed)
                wObj.put("lastReviewedAt", w.lastReviewedAt)
                wObj.put("isReported", w.isReported)
                wObj.put("reportReason", w.reportReason ?: "")
                if (w.isReported) {
                    flaggedWordIdsArray.put(w.id)
                }
                wordsArray.put(wObj)
            }
            jsonRoot.put("words", wordsArray)
            jsonRoot.put("flaggedWordIds", flaggedWordIdsArray)

            // Articles Array
            val articlesArray = JSONArray()
            articles.forEach { a ->
                val aObj = JSONObject()
                aObj.put("id", a.id)
                aObj.put("title", a.title)
                aObj.put("content", a.content)
                aObj.put("author", a.author)
                aObj.put("courseId", a.courseId)
                aObj.put("createdAt", a.createdAt)
                aObj.put("wordCount", a.wordCount)
                articlesArray.put(aObj)
            }
            jsonRoot.put("articles", articlesArray)

            // Save Question Bank progress to separate dedicated file
            saveQbProgressBackupFile()

            val qbArray = JSONArray()
            questions.forEach { q ->
                val qObj = JSONObject()
                qObj.put("id", q.id)
                qObj.put("question", q.question)
                qObj.put("opt1", q.opt1)
                qObj.put("opt2", q.opt2)
                qObj.put("opt3", q.opt3)
                qObj.put("opt4", q.opt4)
                qObj.put("opt5", q.opt5)
                qObj.put("answer", q.answer)
                qObj.put("explanation", q.explanation ?: "")
                qObj.put("stem", q.stem ?: "")
                qObj.put("stemId", q.stemId ?: "")
                qObj.put("filter1", q.filter1 ?: "")
                qObj.put("filter2", q.filter2 ?: "")
                qObj.put("filter3", q.filter3 ?: "")
                qObj.put("filter1Label", q.filter1Label ?: "Course")
                qObj.put("filter2Label", q.filter2Label ?: "Q.type")
                qObj.put("filter3Label", q.filter3Label ?: "Session")
                qObj.put("bankName", q.bankName)
                qObj.put("status", q.status)
                qObj.put("timesAnswered", q.timesAnswered)
                qObj.put("lastAnsweredAt", q.lastAnsweredAt)
                qbArray.put(qObj)
            }
            jsonRoot.put("questionBank", qbArray)

            // User Progress - always serialized, fallback calculated from words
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
            val pObj = JSONObject()
            pObj.put("userId", pToSave.userId)
            pObj.put("totalWords", pToSave.totalWords)
            pObj.put("knowCount", pToSave.knowCount)
            pObj.put("confusionCount", pToSave.confusionCount)
            pObj.put("dontKnowCount", pToSave.dontKnowCount)
            pObj.put("unratedCount", pToSave.unratedCount)
            pObj.put("streakDays", pToSave.streakDays)
            pObj.put("quizCompleted", pToSave.quizCompleted)
            pObj.put("quizTotalScore", pToSave.quizTotalScore)
            jsonRoot.put("progress", pObj)

            // Exam Attempts & Enrollments Backup
            jsonRoot.put("examAttempts", serializeExamAttemptsJsonArray())
            jsonRoot.put("examEnrollments", serializeExamEnrollmentsJsonArray())

            // Preferred Settings & User Preferences Backup
            jsonRoot.put("settings", buildSettingsJson())

            val jsonString = jsonRoot.toString(2)
            val jsonFile = getJsonBackupFile()
            jsonFile.writeText(jsonString)

            // 2. CSV / Excel format backup content - includes courseId & courseTitle
            val csvSb = java.lang.StringBuilder()
            csvSb.append("id,courseId,courseTitle,group,Place1: Word,Place2: Meaning,Place3: Example,Place4: Synonyms,Place5: Extra,Place6: Mnemonic,status,isReported,reportReason\n")
            words.forEach { w ->
                val cTitle = courseMap[w.courseId]?.title ?: "General Course"
                csvSb.append("\"${w.id}\",")
                csvSb.append("\"${w.courseId}\",")
                csvSb.append("\"${escapeCsv(cTitle)}\",")
                csvSb.append("\"${escapeCsv(w.group)}\",")
                csvSb.append("\"${escapeCsv(w.word)}\",")
                csvSb.append("\"${escapeCsv(w.meaning)}\",")
                csvSb.append("\"${escapeCsv(w.example ?: "")}\",")
                csvSb.append("\"${escapeCsv(w.synonyms ?: "")}\",")
                csvSb.append("\"${escapeCsv(w.extraWord ?: "")}\",")
                csvSb.append("\"${escapeCsv(w.mnemonic ?: "")}\",")
                csvSb.append("\"${w.status}\",")
                csvSb.append("\"${w.isReported}\",")
                csvSb.append("\"${escapeCsv(w.reportReason ?: "")}\"\n")
            }
            val csvString = csvSb.toString()
            val csvFile = getCsvBackupFile()
            csvFile.writeText(csvString)

            // If user granted permission to a custom SAF folder, write to it as well
            val customTreeUriStr = getCustomTreeUri()
            if (customTreeUriStr != null) {
                try {
                    val treeUri = Uri.parse(customTreeUriStr)
                    writeToSafTree(treeUri, "memorizer_backup.json", "application/json", jsonString.toByteArray())
                    writeToSafTree(treeUri, "memorizer_progress.json", "application/json", jsonString.toByteArray())
                    writeToSafTree(treeUri, "memorizer_vocabulary.csv", "text/csv", csvString.toByteArray())
                } catch (_: Exception) {}
            }

            // Update user progress timestamp
            val updatedProgress = (progress ?: UserProgressEntity(userId)).copy(
                totalWords = words.size,
                knowCount = words.count { it.status == "know" },
                confusionCount = words.count { it.status == "confusion" },
                dontKnowCount = words.count { it.status == "dont_know" },
                unratedCount = words.count { it.status == "unrated" },
                lastBackupTimestamp = System.currentTimeMillis()
            )
            database.userProgressDao().insertOrUpdate(updatedProgress)

            Result.success(Pair(jsonFile, csvFile))
        } catch (e: Exception) {
            val rootCause = e.localizedMessage ?: e.message ?: "Storage operation error"
            val message = "Backup Failed: $rootCause\n\nPossible Solutions:\n• Tap 'Export Backup File' to save directly using the system file picker to Downloads or Google Drive.\n• Ensure device internal storage has available space.\n• Select a custom folder using 'Choose Folder'."
            Result.failure(Exception(message, e))
        }
    }

    /**
     * Directly backups and replaces memorizer_backup.json inside the user's linked Google Drive / SAF folder.
     * Prevents duplicate files by overwriting in-place.
     */
    suspend fun backupDirectlyToLinkedFolder(userId: String = "1235"): Result<String> = withContext(Dispatchers.IO) {
        val treeUriStr = getCustomTreeUri()
            ?: return@withContext Result.failure(Exception("No Google Drive folder linked yet. Tap 'Select or create Drive folder' first."))

        try {
            val treeUri = Uri.parse(treeUriStr)
            val jsonText = generateBackupJsonString(userId)
            val jsonBytes = jsonText.toByteArray()

            writeToSafTree(treeUri, "memorizer_backup.json", "application/json", jsonBytes)
            writeToSafTree(treeUri, "memorizer_progress.json", "application/json", jsonBytes)

            val targetCourseIds = getSelectedCourseIds()
            val allCourses = database.courseDao().getAllCoursesList()
            val courses = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
                allCourses.filter { it.id in targetCourseIds }
            } else {
                allCourses
            }
            val allWords = database.vocabularyDao().getAllWordsList()
            val words = if (targetCourseIds != null && targetCourseIds.isNotEmpty()) {
                allWords.filter { it.courseId in targetCourseIds }
            } else {
                allWords
            }
            val courseMap = courses.associateBy { it.id }
            val csvSb = java.lang.StringBuilder()
            csvSb.append("id,courseId,courseTitle,group,Place1: Word,Place2: Meaning,Place3: Example,Place4: Synonyms,Place5: Extra,Place6: Mnemonic,status,isReported,reportReason\n")
            words.forEach { w ->
                val cTitle = courseMap[w.courseId]?.title ?: "General Course"
                csvSb.append("\"${w.id}\",\"${w.courseId}\",\"${escapeCsv(cTitle)}\",\"${escapeCsv(w.group)}\",\"${escapeCsv(w.word)}\",\"${escapeCsv(w.meaning)}\",\"${escapeCsv(w.example ?: "")}\",\"${escapeCsv(w.synonyms ?: "")}\",\"${escapeCsv(w.extraWord ?: "")}\",\"${escapeCsv(w.mnemonic ?: "")}\",\"${w.status}\",\"${w.isReported}\",\"${escapeCsv(w.reportReason ?: "")}\"\n")
            }
            writeToSafTree(treeUri, "memorizer_vocabulary.csv", "text/csv", csvSb.toString().toByteArray())

            // Update timestamp
            val progress = database.userProgressDao().getProgressOnce(userId)
            val updatedProgress = (progress ?: UserProgressEntity(userId)).copy(
                totalWords = words.size,
                knowCount = words.count { it.status == "know" },
                confusionCount = words.count { it.status == "confusion" },
                dontKnowCount = words.count { it.status == "dont_know" },
                unratedCount = words.count { it.status == "unrated" },
                lastBackupTimestamp = System.currentTimeMillis()
            )
            database.userProgressDao().insertOrUpdate(updatedProgress)

            Result.success("Backup overwritten in-place in your linked Drive folder (memorizer_backup.json, memorizer_progress.json, memorizer_vocabulary.csv)!")
        } catch (e: Exception) {
            Result.failure(Exception("Failed to save to Drive folder: ${e.message}", e))
        }
    }

    /**
     * Directly restores from the linked Google Drive folder by reading memorizer_backup.json or memorizer_progress.json.
     */
    suspend fun restoreDirectlyFromLinkedFolder(userId: String = "1235"): Result<Int> = withContext(Dispatchers.IO) {
        val treeUriStr = getCustomTreeUri()
            ?: return@withContext Result.failure(Exception("No Google Drive folder linked yet. Please select a Drive folder first."))

        try {
            val treeUri = Uri.parse(treeUriStr)
            val parentDocId = try {
                if (DocumentsContract.isDocumentUri(context, treeUri)) {
                    DocumentsContract.getDocumentId(treeUri)
                } else {
                    DocumentsContract.getTreeDocumentId(treeUri)
                }
            } catch (_: Exception) {
                DocumentsContract.getTreeDocumentId(treeUri)
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            var backupJsonUri: Uri? = null
            var progressJsonUri: Uri? = null
            var anyJsonUri: Uri? = null
            var backupCsvUri: Uri? = null
            var anyCsvUri: Uri? = null

            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idIdx >= 0 && nameIdx >= 0) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIdx) ?: ""
                        val childId = cursor.getString(idIdx)
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val lower = name.lowercase()
                        when {
                            isTargetFileMatch(name, "memorizer_backup.json") -> backupJsonUri = docUri
                            isTargetFileMatch(name, "memorizer_progress.json") -> progressJsonUri = docUri
                            lower.endsWith(".json") && anyJsonUri == null -> anyJsonUri = docUri
                            isTargetFileMatch(name, "memorizer_vocabulary.csv") -> backupCsvUri = docUri
                            lower.endsWith(".csv") && anyCsvUri == null -> anyCsvUri = docUri
                        }
                    }
                }
            }

            val targetDocUri = backupJsonUri ?: progressJsonUri ?: anyJsonUri ?: backupCsvUri ?: anyCsvUri
            val isJson = targetDocUri == backupJsonUri || targetDocUri == progressJsonUri || targetDocUri == anyJsonUri

            if (targetDocUri == null) {
                return@withContext Result.failure(Exception("No backup file (.json or .csv) found in your linked Drive folder. Please tap 'Backup to Drive' first."))
            }

            val content = context.contentResolver.openInputStream(targetDocUri)?.bufferedReader()?.use { it.readText() }
                ?: return@withContext Result.failure(Exception("Could not read backup file from linked folder."))

            restoreFromFileContent(content, isJson, userId)
        } catch (e: Exception) {
            Result.failure(Exception("Failed to restore from linked folder: ${e.message}", e))
        }
    }

    /**
     * Checks if a display name in the SAF cursor matches the target file name.
     * Handles:
     * - Exact case-insensitive match (e.g. "memorizer_backup.json")
     * - Extension stripped by Google Drive (e.g. "memorizer_backup")
     * - Double extensions (e.g. "memorizer_backup.json.json")
     * - System duplicate suffixes created by earlier runs or pickers (e.g. "memorizer_backup (1).json", "memorizer_backup (1)")
     */
    private fun isTargetFileMatch(displayName: String, targetFileName: String): Boolean {
        val trimmed = displayName.trim()
        if (trimmed.equals(targetFileName, ignoreCase = true)) return true

        val targetBase = targetFileName.substringBeforeLast('.')
        val targetExt = targetFileName.substringAfterLast('.', "")

        if (trimmed.equals(targetBase, ignoreCase = true)) return true
        if (targetExt.isNotEmpty() && trimmed.equals("$targetFileName.$targetExt", ignoreCase = true)) return true

        if (targetExt.isNotEmpty()) {
            val pattern = Regex("""^${Regex.escape(targetBase)}\s*\(\d+\)(\.${Regex.escape(targetExt)})?$""", RegexOption.IGNORE_CASE)
            if (pattern.matches(trimmed)) return true
        } else {
            val pattern = Regex("""^${Regex.escape(targetBase)}\s*\(\d+\)$""", RegexOption.IGNORE_CASE)
            if (pattern.matches(trimmed)) return true
        }
        return false
    }

    /**
     * Overwrites target file in-place inside the SAF / Google Drive tree folder.
     * Prevents duplicate files by finding any existing file or variation, deleting redundant duplicates,
     * and performing an in-place truncation and write.
     */
    private fun writeToSafTree(treeUri: Uri, fileName: String, mimeType: String, data: ByteArray) {
        val parentDocId = try {
            if (DocumentsContract.isDocumentUri(context, treeUri)) {
                DocumentsContract.getDocumentId(treeUri)
            } else {
                DocumentsContract.getTreeDocumentId(treeUri)
            }
        } catch (_: Exception) {
            DocumentsContract.getTreeDocumentId(treeUri)
        }

        val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)

        val matchingDocEntries = mutableListOf<Pair<Uri, String>>()
        try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idIdx >= 0 && nameIdx >= 0) {
                    while (cursor.moveToNext()) {
                        val childId = cursor.getString(idIdx)
                        val name = cursor.getString(nameIdx) ?: ""
                        if (isTargetFileMatch(name, fileName)) {
                            val childDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            matchingDocEntries.add(Pair(childDocUri, name))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("BackupManager", "Query children failed for $childrenUri: ${e.message}")
        }

        // Pick primary target URI: exact match first, then base match, then any duplicate match
        val exactMatch = matchingDocEntries.firstOrNull { it.second.trim().equals(fileName, ignoreCase = true) }
        val baseMatch = matchingDocEntries.firstOrNull { it.second.trim().equals(fileName.substringBeforeLast('.'), ignoreCase = true) }
        val targetEntry = exactMatch ?: baseMatch ?: matchingDocEntries.firstOrNull()

        val targetDocUri: Uri = if (targetEntry != null) {
            targetEntry.first
        } else {
            DocumentsContract.createDocument(context.contentResolver, dirUri, mimeType, fileName)
                ?: throw IllegalStateException("Unable to create document for $fileName in linked folder")
        }

        // Clean up redundant duplicate files (e.g. memorizer_backup (1).json or duplicate Google Drive entries)
        for (entry in matchingDocEntries) {
            if (entry.first != targetDocUri) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, entry.first)
                } catch (_: Exception) {
                    // Non-fatal if provider doesn't permit deleting
                }
            }
        }

        // Overwrite in-place with truncation
        var written = false

        // Attempt 1: File descriptor with "rwt" + truncate (clears any old trailing bytes)
        try {
            context.contentResolver.openFileDescriptor(targetDocUri, "rwt")?.use { pfd ->
                try {
                    android.system.Os.ftruncate(pfd.fileDescriptor, 0)
                } catch (_: Throwable) {}
                java.io.FileOutputStream(pfd.fileDescriptor).use { fos ->
                    fos.write(data)
                    fos.flush()
                }
                written = true
            }
        } catch (_: Throwable) {}

        // Attempt 2: File descriptor with "wt"
        if (!written) {
            try {
                context.contentResolver.openFileDescriptor(targetDocUri, "wt")?.use { pfd ->
                    try {
                        android.system.Os.ftruncate(pfd.fileDescriptor, 0)
                    } catch (_: Throwable) {}
                    java.io.FileOutputStream(pfd.fileDescriptor).use { fos ->
                        fos.write(data)
                        fos.flush()
                    }
                    written = true
                }
            } catch (_: Throwable) {}
        }

        // Attempt 3: openOutputStream with "wt"
        if (!written) {
            try {
                context.contentResolver.openOutputStream(targetDocUri, "wt")?.use { os ->
                    os.write(data)
                    os.flush()
                    written = true
                }
            } catch (_: Throwable) {}
        }

        // Attempt 4: Universal fallback openOutputStream with "w"
        if (!written) {
            context.contentResolver.openOutputStream(targetDocUri, "w")?.use { os ->
                os.write(data)
                os.flush()
                written = true
            } ?: throw IllegalStateException("Failed to open output stream to overwrite $fileName")
        }
    }

    private fun findStr(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = obj.optString(k, "").trim()
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    private fun findIntVal(obj: JSONObject, defaultValue: Int, vararg keys: String): Int {
        for (k in keys) {
            if (obj.has(k)) {
                return obj.optInt(k, defaultValue)
            }
        }
        return defaultValue
    }

    /**
     * Restores state from JSON or CSV text.
     * Re-creates the complete course hierarchy so each word is strictly mapped to its course.
     * All items (courses, words, articles, games, question bank, progress) are restored.
     */
    suspend fun restoreFromFileContent(content: String, isJson: Boolean, userId: String = "1235"): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val existingFlaggedMap = try {
                database.vocabularyDao().getAllWordsList().filter { it.isReported }.associate { it.id to (it.reportReason ?: "") }
            } catch (_: Exception) {
                emptyMap<String, String>()
            }

            val coursesToInsert = mutableListOf<CourseEntity>()
            val wordsToInsert = mutableListOf<VocabularyWordEntity>()
            val articlesToInsert = mutableListOf<ArticleEntity>()
            val questionsToInsert = mutableListOf<QuestionBankEntity>()
            val archivedToInsert = mutableListOf<ArchivedWordProgressEntity>()
            val examAttemptsFromBackup = mutableListOf<ExamAttemptEntity>()
            val enrolledExamCourseIdsFromBackup = mutableSetOf<String>()

            val trimmed = content.trim()
            if (isJson || trimmed.startsWith("{") || trimmed.startsWith("[")) {
                if (trimmed.startsWith("{")) {
                    val root = JSONObject(trimmed)

                    // Check if this is a Question Bank progress-only backup
                    if (root.optString("type") == "qb_progress_backup" || (root.has("progress") && !root.has("courses") && !root.has("words"))) {
                        return@withContext restoreQbProgressFromJsonString(trimmed)
                    }

                    val backupFlaggedIds = mutableSetOf<String>()
                    root.optJSONArray("flaggedWordIds")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val fid = arr.optString(i, "")
                            if (fid.isNotBlank()) backupFlaggedIds.add(fid)
                        }
                    }

                    // 0. User Profile & Photo Restore
                    val profObj = root.optJSONObject("profile") ?: root.optJSONObject("userProfile") ?: root.optJSONObject("user")
                    if (profObj != null) {
                        val pName = findStr(profObj, "displayName", "display_name", "name", "Name").ifEmpty { "User #1235" }
                        val pExam = findStr(profObj, "targetExam", "target_exam", "exam", "Exam").ifEmpty { "GRE / IELTS" }
                        val pGoal = findIntVal(profObj, 20, "dailyGoal", "daily_goal", "goal")
                        val pBio = findStr(profObj, "bio", "Bio", "about")
                        var restoredAvatarUri: String? = null

                        val b64 = findStr(profObj, "avatarBase64", "avatar_base64")
                        if (b64.isNotBlank()) {
                            try {
                                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                                val avatarFile = File(context.filesDir, "profile_avatar.jpg")
                                avatarFile.writeBytes(bytes)
                                restoredAvatarUri = Uri.fromFile(avatarFile).toString()
                            } catch (e: Exception) {
                                android.util.Log.e("BackupManager", "Failed to decode avatarBase64: ${e.message}")
                            }
                        } else {
                            val rawUri = findStr(profObj, "avatarUri", "avatar_uri", "avatar")
                            if (rawUri.isNotBlank()) {
                                restoredAvatarUri = rawUri
                            }
                        }

                        val profilePrefs = context.getSharedPreferences("memorizer_user_profile", Context.MODE_PRIVATE)
                        profilePrefs.edit()
                            .putString("display_name", pName)
                            .putString("avatar_uri", restoredAvatarUri)
                            .putString("target_exam", pExam)
                            .putInt("daily_goal", pGoal)
                            .putString("bio", pBio)
                            .apply()
                    }

                    // 0.1 Preferred Settings & User Preferences Restore
                    val settingsObj = root.optJSONObject("settings") ?: root.optJSONObject("preferences")
                    if (settingsObj != null) {
                        applySettingsFromJson(settingsObj)
                    }

                    // Helper lambdas to parse a word JSON object:
                    fun parseWordObj(wObj: JSONObject, fallbackCourseId: String, fallbackCourseTitle: String) {
                        val wId = findStr(wObj, "id", "wordId", "word_id").ifEmpty {
                            "word_${System.currentTimeMillis()}_${wordsToInsert.size}"
                        }
                        var word = findStr(wObj, "word", "Word", "place1", "Place1", "Place 1", "Place1: Word", "Place 1: Word", "term", "Term", "vocabulary", "Vocabulary", "name")
                        if (word.isBlank()) {
                            val keys = wObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val lk = k.lowercase()
                                if (lk.contains("word") || lk.startsWith("place1") || lk.contains("term")) {
                                    val v = wObj.optString(k, "").trim()
                                    if (v.isNotBlank()) { word = v; break }
                                }
                            }
                        }
                        var meaning = findStr(wObj, "meaning", "Meaning", "place2", "Place2", "Place 2", "Place2: Meaning", "Place 2: Meaning", "definition", "Definition", "translation", "Translation", "desc", "description")
                        if (meaning.isBlank()) {
                            val keys = wObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val lk = k.lowercase()
                                if (lk.contains("meaning") || lk.startsWith("place2") || lk.contains("definition")) {
                                    val v = wObj.optString(k, "").trim()
                                    if (v.isNotBlank()) { meaning = v; break }
                                }
                            }
                        }

                        if (word.isNotBlank()) {
                            val rawGrp = findStr(wObj, "group", "Group", "grp", "category", "Category", "groupNumber", "group_number")
                            val wordGroup = if (rawGrp.isNotBlank()) rawGrp else "1"
                            val wordCourseId = findStr(wObj, "courseId", "course_id", "courseID", "course", "CourseId").ifEmpty {
                                fallbackCourseId
                            }
                            val wordCourseTitle = findStr(wObj, "courseTitle", "course_title", "courseName", "course_name", "Course").ifEmpty {
                                fallbackCourseTitle
                            }

                            if (wordCourseId.isNotBlank() && coursesToInsert.none { it.id == wordCourseId }) {
                                coursesToInsert.add(CourseEntity(id = wordCourseId, title = wordCourseTitle.ifEmpty { "Restored Course" }))
                            }

                            val isFlagged = wObj.optBoolean("isReported", false) ||
                                    wObj.optBoolean("isFlagged", false) ||
                                    wObj.optString("isReported", "").equals("true", ignoreCase = true) ||
                                    backupFlaggedIds.contains(wId) ||
                                    existingFlaggedMap.containsKey(wId)
                            val flagReason = findStr(wObj, "reportReason", "report_reason", "flagReason").ifEmpty {
                                existingFlaggedMap[wId]
                            }

                            wordsToInsert.add(
                                VocabularyWordEntity(
                                    id = wId,
                                    word = word,
                                    meaning = meaning,
                                    group = wordGroup,
                                    synonyms = findStr(wObj, "synonyms", "Synonyms", "synonym", "Synonym", "place4", "Place4", "Place 4").ifEmpty { null },
                                    extraWord = findStr(wObj, "extraWord", "ExtraWord", "extra", "Extra", "forms", "Forms", "place5", "Place5", "Place 5").ifEmpty { null },
                                    extraMeaning = findStr(wObj, "extraMeaning", "ExtraMeaning").ifEmpty { null },
                                    example = findStr(wObj, "example", "Example", "place3", "Place3", "Place 3", "sentence", "Sentence").ifEmpty { null },
                                    mnemonic = findStr(wObj, "mnemonic", "Mnemonic", "notes", "Notes", "hint", "Hint", "place6", "Place6", "Place 6").ifEmpty { null },
                                    status = findStr(wObj, "status", "Status", "rating", "Rating").ifEmpty { "unrated" },
                                    courseId = wordCourseId,
                                    customPlacesJson = findStr(wObj, "customPlacesJson", "placesJson").ifEmpty { null },
                                    timesReviewed = findIntVal(wObj, 0, "timesReviewed", "times_reviewed"),
                                    lastReviewedAt = if (wObj.has("lastReviewedAt")) wObj.optLong("lastReviewedAt") else System.currentTimeMillis(),
                                    lastQuizStatus = findStr(wObj, "lastQuizStatus", "last_quiz_status", "quizStatus").ifEmpty { "not_studied" },
                                    quizCorrectCount = findIntVal(wObj, 0, "quizCorrectCount", "quiz_correct_count", "correctCount", "correct"),
                                    quizIncorrectCount = findIntVal(wObj, 0, "quizIncorrectCount", "quiz_incorrect_count", "incorrectCount", "incorrect"),
                                    isReported = isFlagged,
                                    reportReason = flagReason?.ifBlank { null }
                                )
                            )
                        }
                    }

                    // 1. Courses (and any nested words inside course objects)
                    val cArr = root.optJSONArray("courses") ?: root.optJSONArray("courseList")
                    if (cArr != null) {
                        for (i in 0 until cArr.length()) {
                            val cObj = cArr.getJSONObject(i)
                            val cId = findStr(cObj, "id", "courseId", "course_id").ifEmpty { "course_${System.currentTimeMillis()}_$i" }
                            val cTitle = findStr(cObj, "title", "name", "courseTitle", "courseName").ifEmpty { "Course ${i + 1}" }
                            val cDesc = findStr(cObj, "description", "desc").ifEmpty { null }
                            val cCreated = if (cObj.has("createdAt")) cObj.optLong("createdAt") else System.currentTimeMillis()
                            val cHeaders = findStr(cObj, "columnHeadersJson", "headers").ifEmpty { null }

                            if (coursesToInsert.none { it.id == cId }) {
                                coursesToInsert.add(
                                    CourseEntity(
                                        id = cId,
                                        title = cTitle,
                                        description = cDesc,
                                        createdAt = cCreated,
                                        columnHeadersJson = cHeaders
                                    )
                                )
                            }

                            // Nested words inside course
                            val nestedWords = cObj.optJSONArray("words") ?: cObj.optJSONArray("vocabulary") ?: cObj.optJSONArray("items") ?: cObj.optJSONArray("flashcards")
                            if (nestedWords != null) {
                                for (wIdx in 0 until nestedWords.length()) {
                                    val wObj = nestedWords.getJSONObject(wIdx)
                                    parseWordObj(wObj, fallbackCourseId = cId, fallbackCourseTitle = cTitle)
                                }
                            }

                            // Nested articles inside course
                            val nestedArticles = cObj.optJSONArray("articles")
                            if (nestedArticles != null) {
                                for (aIdx in 0 until nestedArticles.length()) {
                                    val aObj = nestedArticles.getJSONObject(aIdx)
                                    val aTitle = findStr(aObj, "title", "Title").ifEmpty { "Article" }
                                    val aContent = findStr(aObj, "content", "Content", "body", "text")
                                    if (aContent.isNotBlank()) {
                                        articlesToInsert.add(
                                            ArticleEntity(
                                                id = findStr(aObj, "id").ifEmpty { "art_${System.currentTimeMillis()}_$aIdx" },
                                                title = aTitle,
                                                content = aContent,
                                                author = findStr(aObj, "author").ifEmpty { "Author" },
                                                courseId = cId,
                                                createdAt = if (aObj.has("createdAt")) aObj.optLong("createdAt") else System.currentTimeMillis(),
                                                wordCount = findIntVal(aObj, aContent.split("\\s+".toRegex()).size, "wordCount", "word_count")
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. Root-level Words
                    val wArr = root.optJSONArray("words") ?: root.optJSONArray("vocabulary") ?: root.optJSONArray("items") ?: root.optJSONArray("flashcards") ?: root.optJSONArray("cards")
                    if (wArr != null) {
                        val fallbackCId = if (coursesToInsert.isNotEmpty()) coursesToInsert.first().id else "course_restored_${System.currentTimeMillis()}"
                        val fallbackCTitle = if (coursesToInsert.isNotEmpty()) coursesToInsert.first().title else "Restored Course"
                        for (i in 0 until wArr.length()) {
                            val wObj = wArr.getJSONObject(i)
                            parseWordObj(wObj, fallbackCourseId = fallbackCId, fallbackCourseTitle = fallbackCTitle)
                        }
                    }

                    // 3. Root-level Articles
                    val aArr = root.optJSONArray("articles")
                    if (aArr != null) {
                        for (i in 0 until aArr.length()) {
                            val aObj = aArr.getJSONObject(i)
                            val aTitle = findStr(aObj, "title", "Title").ifEmpty { "Article ${i + 1}" }
                            val aContent = findStr(aObj, "content", "Content", "body", "text")
                            val aCourseId = findStr(aObj, "courseId", "course_id").ifEmpty {
                                if (coursesToInsert.isNotEmpty()) coursesToInsert.first().id else "course_restored_1"
                            }
                            if (aContent.isNotBlank()) {
                                articlesToInsert.add(
                                    ArticleEntity(
                                        id = findStr(aObj, "id").ifEmpty { "art_$i" },
                                        title = aTitle,
                                        content = aContent,
                                        author = findStr(aObj, "author").ifEmpty { "Unknown Author" },
                                        courseId = aCourseId,
                                        createdAt = if (aObj.has("createdAt")) aObj.optLong("createdAt") else System.currentTimeMillis(),
                                        wordCount = findIntVal(aObj, aContent.split("\\s+".toRegex()).size, "wordCount")
                                    )
                                )
                            }
                        }
                    }

                    // 5. Root-level Question Bank
                    val qArr = root.optJSONArray("questionBank")
                        ?: root.optJSONArray("question_bank")
                        ?: root.optJSONArray("questions")
                        ?: root.optJSONArray("qb")
                    if (qArr != null) {
                        for (i in 0 until qArr.length()) {
                            val qObj = qArr.getJSONObject(i)
                            val qText = findStr(qObj, "question", "Question", "q", "Q", "prompt")
                            val qAns = findStr(qObj, "answer", "Answer", "ans", "Ans", "correctAnswer")
                            val o1 = findStr(qObj, "opt1", "Opt1", "option1", "Option1", "a", "A")
                            val o2 = findStr(qObj, "opt2", "Opt2", "option2", "Option2", "b", "B")
                            val o3 = findStr(qObj, "opt3", "Opt3", "option3", "Option3", "c", "C")
                            val o4 = findStr(qObj, "opt4", "Opt4", "option4", "Option4", "d", "D")
                            val o5 = findStr(qObj, "opt5", "Opt5", "option5", "Option5", "e", "E")
                            val exp = findStr(qObj, "explanation", "Explanation", "exp").ifEmpty { null }
                            val stemText = findStr(qObj, "stem", "Stem", "passage", "scenario").ifEmpty { null }
                            val stemId = findStr(qObj, "stemId", "stem_id", "StemId").ifEmpty { null }
                            val bankName = findStr(qObj, "bankName", "bank_name", "bank").ifEmpty { "General QB" }
                            val status = findStr(qObj, "status", "Status").ifEmpty { "unrated" }
                            val timesAnswered = findIntVal(qObj, 0, "timesAnswered", "times_answered")
                            val lastAnsweredAt = if (qObj.has("lastAnsweredAt")) qObj.optLong("lastAnsweredAt") else 0L

                            if (qText.isNotBlank() && (qAns.isNotBlank() || o1.isNotBlank())) {
                                questionsToInsert.add(
                                    QuestionBankEntity(
                                        id = findStr(qObj, "id", "qbId").ifEmpty { "qb_$i" },
                                        question = qText,
                                        opt1 = o1,
                                        opt2 = o2,
                                        opt3 = o3,
                                        opt4 = o4,
                                        opt5 = o5,
                                        answer = qAns,
                                        explanation = exp,
                                        stem = stemText,
                                        stemId = stemId,
                                        filter1 = findStr(qObj, "filter1", "filter1:Course", "filter1:course", "course", "Course", "cat", "category", "topic", "subject").ifEmpty { null },
                                        filter2 = findStr(qObj, "filter2", "filter2: Q.type", "filter2:Q.type", "qtype", "q.type", "Q.type", "diff", "difficulty").ifEmpty { null },
                                        filter3 = findStr(qObj, "filter3", "filter3: Session", "filter3:Session", "session", "Session", "src", "source").ifEmpty { null },
                                        filter1Label = findStr(qObj, "filter1Label", "filter1_label").ifEmpty { "Course" },
                                        filter2Label = findStr(qObj, "filter2Label", "filter2_label").ifEmpty { "Q.type" },
                                        filter3Label = findStr(qObj, "filter3Label", "filter3_label").ifEmpty { "Session" },
                                        bankName = bankName,
                                        status = status,
                                        timesAnswered = timesAnswered,
                                        lastAnsweredAt = lastAnsweredAt
                                    )
                                )
                            }
                        }
                    }

                    // 5.1 Archived Word Progress
                    val archArr = root.optJSONArray("archived_word_progress")
                    if (archArr != null) {
                        for (i in 0 until archArr.length()) {
                            val aObj = archArr.optJSONObject(i) ?: continue
                            val word = aObj.optString("word", "").trim()
                            if (word.isBlank()) continue
                            val origId = aObj.optString("originalId", "arch_${System.currentTimeMillis()}_$i")
                            val courseId = aObj.optString("courseId", "course_default")
                            val id = aObj.optString("id", "${courseId}_${word.lowercase().trim()}")
                            val rawReason = aObj.optString("reportReason", "").trim()
                            archivedToInsert.add(
                                ArchivedWordProgressEntity(
                                    id = id,
                                    originalId = origId,
                                    word = word,
                                    normalizedWord = aObj.optString("normalizedWord", word.lowercase().trim()),
                                    courseId = courseId,
                                    status = aObj.optString("status", "unrated"),
                                    timesReviewed = aObj.optInt("timesReviewed", 0),
                                    lastReviewedAt = aObj.optLong("lastReviewedAt", System.currentTimeMillis()),
                                    isReported = aObj.optBoolean("isReported", false),
                                    reportReason = if (rawReason.isNotEmpty()) rawReason else null,
                                    lastQuizStatus = aObj.optString("lastQuizStatus", "not_studied"),
                                    quizCorrectCount = aObj.optInt("quizCorrectCount", 0),
                                    quizIncorrectCount = aObj.optInt("quizIncorrectCount", 0),
                                    archivedAt = aObj.optLong("archivedAt", System.currentTimeMillis())
                                )
                            )
                        }
                    }

                    // 5.2 Exam Attempts & Exam Course Enrollments
                    val examAttemptsArr = root.optJSONArray("examAttempts")
                    if (examAttemptsArr != null) {
                        for (i in 0 until examAttemptsArr.length()) {
                            val obj = examAttemptsArr.optJSONObject(i) ?: continue
                            val att = parseExamAttemptJson(obj)
                            if (att.id.isNotBlank() && att.examId.isNotBlank()) {
                                examAttemptsFromBackup.add(att)
                            }
                        }
                    }
                    val examEnrollArr = root.optJSONArray("examEnrollments")
                    if (examEnrollArr != null) {
                        for (i in 0 until examEnrollArr.length()) {
                            val obj = examEnrollArr.optJSONObject(i) ?: continue
                            val cId = obj.optString("id", "").trim()
                            if (cId.isNotBlank() && obj.optBoolean("isEnrolled", true)) {
                                enrolledExamCourseIdsFromBackup.add(cId)
                            }
                        }
                    }

                    // 6. Progress Restoration (with smart derivation from restored words)
                    val pObj = root.optJSONObject("progress")
                        ?: root.optJSONObject("userProgress")
                        ?: root.optJSONObject("user_progress")
                        ?: root.optJSONObject("statistics")
                        ?: root.optJSONObject("stats")

                    val knowFromWords = wordsToInsert.count { it.status.equals("know", ignoreCase = true) }
                    val confFromWords = wordsToInsert.count { it.status.equals("confusion", ignoreCase = true) }
                    val dontKnowFromWords = wordsToInsert.count { it.status.equals("dont_know", ignoreCase = true) }
                    val unratedFromWords = wordsToInsert.count { it.status.equals("unrated", ignoreCase = true) }
                    val quizFromWords = wordsToInsert.count { it.quizCorrectCount > 0 || (it.lastQuizStatus != null && it.lastQuizStatus != "not_studied") }
                    val quizScoreFromWords = wordsToInsert.sumOf { it.quizCorrectCount }

                    val pKnow = pObj?.optInt("knowCount", 0) ?: 0
                    val pConf = pObj?.optInt("confusionCount", 0) ?: 0
                    val pDontKnow = pObj?.optInt("dontKnowCount", 0) ?: 0
                    val pUnrated = pObj?.optInt("unratedCount", 0) ?: 0
                    val pTotal = pObj?.optInt("totalWords", 0) ?: 0
                    val pStreak = pObj?.optInt("streakDays", 1) ?: 1
                    val pQuiz = pObj?.optInt("quizCompleted", 0) ?: 0
                    val pQuizScore = pObj?.optInt("quizTotalScore", 0) ?: 0

                    val finalKnow = if (pKnow > 0) pKnow else knowFromWords
                    val finalConf = if (pConf > 0) pConf else confFromWords
                    val finalDontKnow = if (pDontKnow > 0) pDontKnow else dontKnowFromWords
                    val finalUnrated = if (pUnrated > 0) pUnrated else unratedFromWords
                    val finalTotal = if (pTotal > 0) pTotal else wordsToInsert.size
                    val finalStreak = if (pStreak > 0) pStreak else 1
                    val finalQuiz = if (pQuiz > 0) pQuiz else quizFromWords
                    val finalQuizScore = if (pQuizScore > 0) pQuizScore else quizScoreFromWords

                    val targetUids = setOf(userId, "1235")
                    targetUids.forEach { uid ->
                        val restoredProg = UserProgressEntity(
                            userId = uid,
                            totalWords = finalTotal,
                            knowCount = finalKnow,
                            confusionCount = finalConf,
                            dontKnowCount = finalDontKnow,
                            unratedCount = finalUnrated,
                            streakDays = finalStreak,
                            quizCompleted = finalQuiz,
                            quizTotalScore = finalQuizScore
                        )
                        database.userProgressDao().insertOrUpdate(restoredProg)
                    }
                } else {
                    // JSON array [...] at root
                    val rootArr = JSONArray(trimmed)
                    var hasCoursesOrWords = false
                    for (i in 0 until rootArr.length()) {
                        val item = rootArr.optJSONObject(i) ?: continue
                        if (item.has("title") || item.has("courseTitle") || item.has("name")) {
                            val cId = findStr(item, "id", "courseId").ifEmpty { "course_${System.currentTimeMillis()}_$i" }
                            val cTitle = findStr(item, "title", "courseTitle", "name").ifEmpty { "Course ${i + 1}" }
                            if (coursesToInsert.none { it.id == cId }) {
                                coursesToInsert.add(CourseEntity(id = cId, title = cTitle))
                            }
                            val nestedW = item.optJSONArray("words") ?: item.optJSONArray("vocabulary")
                            if (nestedW != null) {
                                for (j in 0 until nestedW.length()) {
                                    val wObj = nestedW.getJSONObject(j)
                                    val word = findStr(wObj, "word", "Word", "place1", "Place1")
                                    val meaning = findStr(wObj, "meaning", "Meaning", "place2", "Place2")
                                    if (word.isNotBlank()) {
                                        wordsToInsert.add(
                                            VocabularyWordEntity(
                                                id = findStr(wObj, "id").ifEmpty { "word_${System.currentTimeMillis()}_${wordsToInsert.size}" },
                                                word = word,
                                                meaning = meaning,
                                                group = findStr(wObj, "group").ifEmpty { "1" },
                                                courseId = cId
                                            )
                                        )
                                    }
                                }
                            }
                            hasCoursesOrWords = true
                        } else if (item.has("word") || item.has("Word") || item.has("place1")) {
                            val word = findStr(item, "word", "Word", "place1", "Place1")
                            val meaning = findStr(item, "meaning", "Meaning", "place2", "Place2")
                            val cId = findStr(item, "courseId", "course_id").ifEmpty { "course_restored_1" }
                            if (word.isNotBlank()) {
                                if (coursesToInsert.none { it.id == cId }) {
                                    coursesToInsert.add(CourseEntity(id = cId, title = findStr(item, "courseTitle").ifEmpty { "Restored Course" }))
                                }
                                wordsToInsert.add(
                                    VocabularyWordEntity(
                                        id = findStr(item, "id").ifEmpty { "word_${System.currentTimeMillis()}_$i" },
                                        word = word,
                                        meaning = meaning,
                                        group = findStr(item, "group").ifEmpty { "1" },
                                        courseId = cId
                                    )
                                )
                            }
                            hasCoursesOrWords = true
                        }
                    }

                    if (!hasCoursesOrWords) {
                        val rawWords = FileParsers.parseJsonCourse(trimmed)
                        wordsToInsert.addAll(rawWords)
                        val distinctCIds = rawWords.map { it.courseId }.distinct()
                        distinctCIds.forEach { cId ->
                            coursesToInsert.add(CourseEntity(id = cId, title = "Course $cId"))
                        }
                    }
                }
            } else {
                // CSV Backup Restore
                val rawWords = FileParsers.parseCourseCsv(trimmed)
                wordsToInsert.addAll(rawWords)

                val lines = trimmed.lines().filter { it.isNotBlank() }
                if (lines.size >= 2) {
                    val headerLine = lines[0]
                    val headers = FileParsers.extractHeaders(headerLine).map { it.lowercase() }
                    val cIdIdx = headers.indexOfFirst { it == "courseid" || it == "course_id" }
                    val cTitleIdx = headers.indexOfFirst { it == "coursetitle" || it == "course_title" || it == "coursename" }

                    val courseMap = mutableMapOf<String, String>()
                    if (cIdIdx != -1) {
                        for (i in 1 until lines.size) {
                            val parts = FileParsers.extractHeaders(lines[i])
                            if (cIdIdx in parts.indices && parts[cIdIdx].isNotBlank()) {
                                val cId = parts[cIdIdx].trim()
                                val cTitle = if (cTitleIdx != -1 && cTitleIdx in parts.indices && parts[cTitleIdx].isNotBlank()) {
                                    parts[cTitleIdx].trim()
                                } else {
                                    "Course $cId"
                                }
                                courseMap[cId] = cTitle
                            }
                        }
                    }
                    courseMap.forEach { (id, title) ->
                        coursesToInsert.add(CourseEntity(id = id, title = title))
                    }
                }

                // Ensure every word has a matching course
                wordsToInsert.map { it.courseId }.distinct().forEach { cId ->
                    if (coursesToInsert.none { it.id == cId }) {
                        coursesToInsert.add(CourseEntity(id = cId, title = "Course $cId"))
                    }
                }
            }

            // Restore flagged state if ID matches any flagged word
            if (existingFlaggedMap.isNotEmpty()) {
                val markedWords = wordsToInsert.map { w ->
                    if (!w.isReported && existingFlaggedMap.containsKey(w.id)) {
                        w.copy(isReported = true, reportReason = w.reportReason ?: existingFlaggedMap[w.id])
                    } else {
                        w
                    }
                }
                wordsToInsert.clear()
                wordsToInsert.addAll(markedWords)
            }

            // =========================================================================
            // INTELLIGENT DEDUPLICATION & PROGRESS MERGING
            // Requirement:
            // 1. If course name appears multiple times in restore file, keep ONLY ONCE.
            // 2. The course with HIGHER progress record is kept as winner.
            // 3. No course should ever appear twice in the app.
            // 4. Intelligent progress preservation: words and progress from duplicate courses
            //    are merged safely into the winner course so no data or progress is lost.
            // =========================================================================

            fun calculateWordProgressScore(w: VocabularyWordEntity): Int {
                var score = when (w.status.lowercase().trim()) {
                    "know" -> 100
                    "confusion" -> 50
                    "dont_know" -> 25
                    else -> 0
                }
                score += w.timesReviewed * 10
                score += w.quizCorrectCount * 15
                if (w.lastQuizStatus.equals("correct", ignoreCase = true)) score += 10
                else if (w.lastQuizStatus.equals("incorrect", ignoreCase = true)) score += 5
                return score
            }

            fun calculateCourseProgressScore(words: List<VocabularyWordEntity>): Int {
                var score = 0
                for (w in words) {
                    score += calculateWordProgressScore(w)
                    if (w.status.lowercase().trim() != "unrated" || w.timesReviewed > 0 || w.quizCorrectCount > 0) {
                        score += 30
                    }
                }
                return score
            }

            // Step 1: Deduplicate courses inside the incoming restore data by course title
            val rawWordsByCourse = wordsToInsert.groupBy { it.courseId }
            val coursesGroupedByTitle = coursesToInsert.groupBy { it.title.trim().lowercase() }
            val deduplicatedIncomingCourses = mutableListOf<CourseEntity>()
            val incomingIdRemap = mutableMapOf<String, String>() // loserId -> winnerId

            for ((_, groupList) in coursesGroupedByTitle) {
                if (groupList.size == 1) {
                    deduplicatedIncomingCourses.add(groupList.first())
                } else {
                    // Multiple courses with the exact same title in incoming restore file!
                    // Select the winner based on higher progress record score
                    val winner = groupList.maxWithOrNull(compareBy(
                        { calculateCourseProgressScore(rawWordsByCourse[it.id] ?: emptyList()) },
                        { (rawWordsByCourse[it.id] ?: emptyList()).size },
                        { it.createdAt }
                    )) ?: groupList.first()

                    deduplicatedIncomingCourses.add(winner)
                    for (loser in groupList) {
                        if (loser.id != winner.id) {
                            incomingIdRemap[loser.id] = winner.id
                        }
                    }
                }
            }

            // Remap words to winner courses and merge duplicate words (strictly by ID, preserving higher progress)
            val wordsGroupedByWinner = mutableMapOf<String, MutableMap<String, VocabularyWordEntity>>()
            for (w in wordsToInsert) {
                val targetCourseId = incomingIdRemap[w.courseId] ?: w.courseId
                val wordMap = wordsGroupedByWinner.getOrPut(targetCourseId) { mutableMapOf() }
                val wordId = w.id
                val existingW = wordMap[wordId]
                if (existingW == null) {
                    wordMap[wordId] = w.copy(courseId = targetCourseId)
                } else {
                    // Same word ID in duplicate courses: keep the one with higher learning progress!
                    if (calculateWordProgressScore(w) > calculateWordProgressScore(existingW)) {
                        wordMap[wordId] = w.copy(id = existingW.id, courseId = targetCourseId)
                    }
                }
            }

            val remappedWordsList = mutableListOf<VocabularyWordEntity>()
            for ((_, map) in wordsGroupedByWinner) {
                remappedWordsList.addAll(map.values)
            }

            // Step 2: Compare with existing courses in the Room database & clean DB duplicates
            val existingDbCourses = database.courseDao().getAllCoursesList()
            val existingDbWords = database.vocabularyDao().getAllWordsList()
            val existingDbWordsByCourse = existingDbWords.groupBy { it.courseId }

            // Deduplicate existing DB courses if any duplicate titles already exist in DB
            val existingDbByTitle = existingDbCourses.groupBy { it.title.trim().lowercase() }
            for ((_, dupList) in existingDbByTitle) {
                if (dupList.size > 1) {
                    val dbWinner = dupList.maxWithOrNull(compareBy(
                        { calculateCourseProgressScore(existingDbWordsByCourse[it.id] ?: emptyList()) },
                        { (existingDbWordsByCourse[it.id] ?: emptyList()).size },
                        { it.createdAt }
                    )) ?: dupList.first()

                    for (dbLoser in dupList) {
                        if (dbLoser.id != dbWinner.id) {
                            database.courseDao().deleteCourseById(dbLoser.id)
                            val loserWords = existingDbWordsByCourse[dbLoser.id] ?: emptyList()
                            val remappedLoserWords = loserWords.map { it.copy(courseId = dbWinner.id) }
                            database.vocabularyDao().insertWords(remappedLoserWords)
                        }
                    }
                }
            }

            // Fresh state of DB after DB duplicate cleanup
            val currentDbCourses = database.courseDao().getAllCoursesList()
            val currentDbWords = database.vocabularyDao().getAllWordsList()
            val currentDbWordsByCourse = currentDbWords.groupBy { it.courseId }

            val finalCoursesToInsert = mutableListOf<CourseEntity>()
            val finalWordsToInsert = mutableListOf<VocabularyWordEntity>()
            val globalCourseIdRemap = mutableMapOf<String, String>()

            // Compare incoming deduplicated courses with current DB courses
            for (resCourse in deduplicatedIncomingCourses) {
                val normTitle = resCourse.title.trim().lowercase()
                val matchInDb = currentDbCourses.firstOrNull { it.title.trim().lowercase() == normTitle }
                val incomingCourseWords = remappedWordsList.filter { it.courseId == resCourse.id }
                val incomingScore = calculateCourseProgressScore(incomingCourseWords)

                if (matchInDb != null) {
                    // Match found in DB! Compare progress records
                    val dbWords = currentDbWordsByCourse[matchInDb.id] ?: emptyList()
                    val dbScore = calculateCourseProgressScore(dbWords)

                    val isDbSampleOrUnrated = matchInDb.id.startsWith("course_gre_") ||
                            matchInDb.id.startsWith("course_ielts_") ||
                            matchInDb.id.startsWith("course_bilingual_") ||
                            matchInDb.id == "course_default" ||
                            dbWords.all { it.status == "unrated" && it.timesReviewed == 0 && it.quizCorrectCount == 0 }

                    if (!isDbSampleOrUnrated && dbScore > incomingScore) {
                        // DB course has legitimately higher progress: preserve DB course ID as sole course!
                        globalCourseIdRemap[resCourse.id] = matchInDb.id
                        val dbWordMap = dbWords.associateBy { it.id }.toMutableMap()
                        for (rw in incomingCourseWords) {
                            val existingW = dbWordMap[rw.id]
                            if (existingW == null) {
                                finalWordsToInsert.add(rw.copy(courseId = matchInDb.id))
                            } else {
                                if (calculateWordProgressScore(rw) >= calculateWordProgressScore(existingW)) {
                                    finalWordsToInsert.add(rw.copy(id = existingW.id, courseId = matchInDb.id))
                                } else {
                                    finalWordsToInsert.add(existingW)
                                }
                            }
                        }
                    } else {
                        // Restored course has higher progress or DB had sample/unrated data!
                        database.courseDao().deleteCourseById(matchInDb.id)
                        database.vocabularyDao().deleteWordsByCourse(matchInDb.id)

                        finalCoursesToInsert.add(resCourse)
                        globalCourseIdRemap[matchInDb.id] = resCourse.id

                        val restoredWordMap = incomingCourseWords.associateBy { it.id }
                        for (dbW in dbWords) {
                            if (!restoredWordMap.containsKey(dbW.id)) {
                                finalWordsToInsert.add(dbW.copy(courseId = resCourse.id))
                            }
                        }
                        finalWordsToInsert.addAll(incomingCourseWords)
                    }
                } else {
                    // Brand new unique course
                    finalCoursesToInsert.add(resCourse)
                    finalWordsToInsert.addAll(incomingCourseWords)
                }
            }

            // Step 3: Articles Remap & Deduplication
            val finalArticlesToInsert = mutableListOf<ArticleEntity>()
            val articlesByTitle = articlesToInsert.groupBy { it.title.trim().lowercase() }
            for ((_, artGroup) in articlesByTitle) {
                val bestArticle = artGroup.maxByOrNull { it.content.length } ?: artGroup.first()
                val targetCourseId = globalCourseIdRemap[bestArticle.courseId]
                    ?: incomingIdRemap[bestArticle.courseId]
                    ?: bestArticle.courseId
                finalArticlesToInsert.add(bestArticle.copy(courseId = targetCourseId))
            }

            // Step 4: Question Bank items deduplication strictly by ID
            val finalQuestionsToInsert = mutableListOf<QuestionBankEntity>()
            val questionsById = questionsToInsert.groupBy { it.id }
            for ((_, qGroup) in questionsById) {
                val bestQ = qGroup.maxByOrNull {
                    (it.explanation ?: "").length + it.opt1.length + it.opt2.length + it.opt3.length + it.opt4.length
                } ?: qGroup.first()
                finalQuestionsToInsert.add(bestQ)
            }

            // Step 5: Clean up course_default if valid restored courses exist
            if (finalCoursesToInsert.isNotEmpty() || currentDbCourses.isNotEmpty()) {
                database.courseDao().deleteCourseById("course_default")
                database.vocabularyDao().deleteWordsByCourse("course_default")
                val fallbackCourseId = finalCoursesToInsert.firstOrNull()?.id
                    ?: currentDbCourses.firstOrNull()?.id
                    ?: "course_1"

                val safeWords = finalWordsToInsert.map { w ->
                    if (w.courseId == "course_default") w.copy(courseId = fallbackCourseId) else w
                }
                finalWordsToInsert.clear()
                finalWordsToInsert.addAll(safeWords)
            }

            val totalRestoredCount = finalWordsToInsert.size + finalCoursesToInsert.size + finalArticlesToInsert.size + finalQuestionsToInsert.size + archivedToInsert.size + examAttemptsFromBackup.size + enrolledExamCourseIdsFromBackup.size
            if (totalRestoredCount > 0) {
                if (finalCoursesToInsert.isNotEmpty()) {
                    database.courseDao().insertCourses(finalCoursesToInsert)
                }
                if (finalWordsToInsert.isNotEmpty()) {
                    database.vocabularyDao().insertWords(finalWordsToInsert)
                }
                if (finalArticlesToInsert.isNotEmpty()) {
                    database.articleDao().insertArticles(finalArticlesToInsert)
                }
                if (finalQuestionsToInsert.isNotEmpty()) {
                    database.questionBankDao().insertQuestions(finalQuestionsToInsert)
                    val qbProgMap = finalQuestionsToInsert.associate {
                        it.id to com.example.data.model.QbProgressRecord(it.id, it.status, it.timesAnswered, it.lastAnsweredAt, it.bankName, it.question)
                    }
                    if (qbProgMap.isNotEmpty()) {
                        val existingLocalMap = getSavedQbProgressMap()
                        val merged = existingLocalMap + qbProgMap
                        getQbProgressBackupFile().writeText(jsonTextOrProgress("", merged), Charsets.UTF_8)
                    }
                }
                if (archivedToInsert.isNotEmpty()) {
                    database.archivedWordProgressDao().insertAll(archivedToInsert)
                }
                if (enrolledExamCourseIdsFromBackup.isNotEmpty()) {
                    enrolledExamCourseIdsFromBackup.forEach { cId ->
                        database.examDao().setExamCourseEnrolled(cId, true)
                    }
                }
                if (examAttemptsFromBackup.isNotEmpty()) {
                    // Persist full examAttempts snapshot locally so exams downloaded later also re-attach attempts
                    try {
                        val existingFile = getExamProgressBackupFile()
                        val existingArr = if (existingFile.exists() && existingFile.length() > 0L) {
                            JSONObject(existingFile.readText(Charsets.UTF_8)).optJSONArray("examAttempts") ?: JSONArray()
                        } else JSONArray()
                        val mergedById = linkedMapOf<String, JSONObject>()
                        for (i in 0 until existingArr.length()) {
                            existingArr.optJSONObject(i)?.let { o ->
                                val k = o.optString("id")
                                if (k.isNotBlank()) mergedById[k] = o
                            }
                        }
                        examAttemptsFromBackup.forEach { att ->
                            mergedById[att.id] = JSONObject().apply {
                                put("id", att.id)
                                put("examId", att.examId)
                                put("examTitle", att.examTitle)
                                put("attemptedAt", att.attemptedAt)
                                put("totalQuestions", att.totalQuestions)
                                put("answeredCount", att.answeredCount)
                                put("correctCount", att.correctCount)
                                put("wrongCount", att.wrongCount)
                                put("skippedCount", att.skippedCount)
                                put("obtainedMarks", att.obtainedMarks)
                                put("totalMarks", att.totalMarks)
                                put("passed", att.passed)
                                put("durationSecondsUsed", att.durationSecondsUsed)
                                put("examCourseId", att.examCourseId)
                                put("answersJson", att.answersJson)
                                put("isRunningAttempt", att.isRunningAttempt)
                                put("participantUid", att.participantUid)
                                put("participantName", att.participantName)
                            }
                        }
                        val combinedArr = JSONArray()
                        mergedById.values.forEach { combinedArr.put(it) }
                        val snap = JSONObject().apply {
                            put("type", "exam_progress_backup")
                            put("timestamp", System.currentTimeMillis())
                            put("examAttempts", combinedArr)
                        }
                        existingFile.writeText(snap.toString(2), Charsets.UTF_8)
                    } catch (_: Exception) {}

                    val existingExamIds = database.examDao().getAllExamsList().map { it.id }.toSet()
                    val existingAttemptIds = database.examDao().getAllAttemptsList().map { it.id }.toSet()
                    val readyAttempts = examAttemptsFromBackup.filter { it.examId in existingExamIds && it.id !in existingAttemptIds }
                    if (readyAttempts.isNotEmpty()) {
                        database.examDao().insertAttempts(readyAttempts)
                    }
                }

                // Update course preference selection to ensure active course points to course with most progress
                val coursePrefs = context.getSharedPreferences("memorizer_course_prefs", Context.MODE_PRIVATE)
                val allRemainingCourses = database.courseDao().getAllCoursesList()
                val allRemainingWords = database.vocabularyDao().getAllWordsList()
                val bestActive = allRemainingCourses.maxByOrNull { c ->
                    val cWords = allRemainingWords.filter { it.courseId == c.id }
                    cWords.count { it.status != "unrated" } * 20 + cWords.size
                }?.id ?: allRemainingCourses.firstOrNull()?.id ?: ""
                coursePrefs.edit().putString("saved_active_course_id", bestActive).apply()

                val updatedProg = UserProgressEntity(
                    userId = userId,
                    totalWords = allRemainingWords.size,
                    knowCount = allRemainingWords.count { it.status == "know" },
                    confusionCount = allRemainingWords.count { it.status == "confusion" },
                    dontKnowCount = allRemainingWords.count { it.status == "dont_know" },
                    unratedCount = allRemainingWords.count { it.status == "unrated" }
                )
                database.userProgressDao().insertOrUpdate(updatedProg)

                // Auto-sync backup file on disk locally
                saveBackupFiles(userId)
                Result.success(totalRestoredCount)
            } else {
                Result.failure(Exception("No valid data (courses, words, articles, games, or questions) found in file"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Reads and restores backup content directly from a SAF or Google Drive file Uri.
     */
    suspend fun restoreFromUri(uri: Uri, userId: String = "1235"): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader().use { it.readText() }
            } ?: return@withContext Result.failure(Exception("Failed to read selected file from Google Drive / Storage"))
            val isJson = content.trim().startsWith("{") || content.trim().startsWith("[")
            restoreFromFileContent(content, isJson, userId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun buildSettingsJson(): JSONObject {
        val sObj = JSONObject()
        try {
            // General / Study / Screen Preferences
            val appPrefs = context.getSharedPreferences("memorizer_prefs", Context.MODE_PRIVATE)
            val genObj = JSONObject()
            genObj.put("is_dark_theme", appPrefs.getBoolean("is_dark_theme", false))
            genObj.put("is_flip_animation_enabled", appPrefs.getBoolean("is_flip_animation_enabled", true))
            genObj.put("is_focus_mode", appPrefs.getBoolean("is_focus_mode", false))
            genObj.put("is_haptic_enabled", appPrefs.getBoolean("is_haptic_enabled", true))
            genObj.put("card_sort_order", appPrefs.getString("card_sort_order", "default"))
            genObj.put("selected_card_groups_csv", appPrefs.getString("selected_card_groups_csv", ""))
            genObj.put("selected_card_statuses_csv", appPrefs.getString("selected_card_statuses_csv", ""))
            genObj.put("article_sync_url", appPrefs.getString("article_sync_url", ""))
            sObj.put("general", genObj)

            // Course Selections
            val coursePrefs = context.getSharedPreferences("memorizer_course_prefs", Context.MODE_PRIVATE)
            val courseObj = JSONObject()
            courseObj.put("selected_course_ids_csv", coursePrefs.getString("selected_course_ids_csv", ""))
            courseObj.put("saved_active_course_id", coursePrefs.getString("saved_active_course_id", ""))
            sObj.put("course_preferences", courseObj)

            // Widget Preferences
            val widgetPrefs = context.getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            val widgetObj = JSONObject()
            widgetObj.put("font_size", widgetPrefs.getString(DailyVocabWidgetProvider.KEY_WIDGET_FONT_SIZE, "medium"))
            widgetObj.put("widget_size", widgetPrefs.getString(DailyVocabWidgetProvider.KEY_WIDGET_SIZE, "standard"))
            widgetObj.put("rotate_10s", widgetPrefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_10S, true))
            widgetObj.put("rotate_on_home_return", widgetPrefs.getBoolean(DailyVocabWidgetProvider.KEY_ROTATE_ON_HOME_RETURN, true))
            widgetObj.put("selected_tags_csv", widgetPrefs.getString(DailyVocabWidgetProvider.KEY_WIDGET_TAG_FILTER, "all"))
            widgetObj.put("selected_courses_csv", widgetPrefs.getString(DailyVocabWidgetProvider.KEY_WIDGET_COURSE_IDS, "all"))
            sObj.put("widget_preferences", widgetObj)

            // Notification Preferences
            val notifPrefs = context.getSharedPreferences(NotificationHelper.PREFS_NAME, Context.MODE_PRIVATE)
            val notifObj = JSONObject()
            notifObj.put("notifications_enabled", notifPrefs.getBoolean(NotificationHelper.KEY_ENABLED, true))
            notifObj.put("notification_hour", notifPrefs.getInt(NotificationHelper.KEY_HOUR, 20))
            notifObj.put("notification_minute", notifPrefs.getInt(NotificationHelper.KEY_MINUTE, 0))
            notifObj.put("notification_frequency", notifPrefs.getString(NotificationHelper.KEY_FREQUENCY, "2h"))
            notifObj.put("show_word_meaning", notifPrefs.getBoolean(NotificationHelper.KEY_SHOW_WORD, true))
            notifObj.put("streak_alert_enabled", notifPrefs.getBoolean(NotificationHelper.KEY_STREAK_ALERT, true))
            notifObj.put("sound_enabled", notifPrefs.getBoolean(NotificationHelper.KEY_SOUND_ENABLED, true))
            sObj.put("notification_preferences", notifObj)

            // Game Stats & Accuracy Ratio Backup
            val cmPrefs = context.getSharedPreferences("column_match_stats_prefs", Context.MODE_PRIVATE)
            val archerPrefs = context.getSharedPreferences("archer_aim_stats_prefs", Context.MODE_PRIVATE)
            val gameStatsObj = JSONObject()
            gameStatsObj.put("cm_total_matches", cmPrefs.getInt("cm_total_matches", 0))
            gameStatsObj.put("cm_total_mistakes", cmPrefs.getInt("cm_total_mistakes", 0))
            gameStatsObj.put("cm_rounds", cmPrefs.getInt("cm_rounds", 0))
            gameStatsObj.put("archer_total_hits", archerPrefs.getInt("archer_total_hits", 0))
            gameStatsObj.put("archer_total_misses", archerPrefs.getInt("archer_total_misses", 0))
            gameStatsObj.put("archer_rounds", archerPrefs.getInt("archer_rounds", 0))
            sObj.put("game_stats", gameStatsObj)
        } catch (e: Exception) {
            android.util.Log.e("BackupManager", "Error building settings JSON", e)
        }
        return sObj
    }

    internal fun applySettingsFromJson(sObj: JSONObject) {
        try {
            // General
            val genObj = sObj.optJSONObject("general") ?: sObj.optJSONObject("study")
            if (genObj != null) {
                val appPrefs = context.getSharedPreferences("memorizer_prefs", Context.MODE_PRIVATE)
                val editor = appPrefs.edit()
                if (genObj.has("is_dark_theme")) editor.putBoolean("is_dark_theme", genObj.optBoolean("is_dark_theme", false))
                if (genObj.has("is_flip_animation_enabled")) editor.putBoolean("is_flip_animation_enabled", genObj.optBoolean("is_flip_animation_enabled", true))
                if (genObj.has("is_focus_mode")) editor.putBoolean("is_focus_mode", genObj.optBoolean("is_focus_mode", false))
                if (genObj.has("is_haptic_enabled")) editor.putBoolean("is_haptic_enabled", genObj.optBoolean("is_haptic_enabled", true))
                if (genObj.has("card_sort_order")) editor.putString("card_sort_order", genObj.optString("card_sort_order", "default"))
                if (genObj.has("selected_card_groups_csv")) {
                    val csv = genObj.optString("selected_card_groups_csv", "")
                    editor.putString("selected_card_groups_csv", csv)
                    val set = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    editor.putStringSet("selected_card_groups", set)
                }
                if (genObj.has("selected_card_statuses_csv")) {
                    val csv = genObj.optString("selected_card_statuses_csv", "")
                    editor.putString("selected_card_statuses_csv", csv)
                    val set = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    editor.putStringSet("selected_card_statuses", set)
                }
                if (genObj.has("article_sync_url")) editor.putString("article_sync_url", genObj.optString("article_sync_url", ""))
                editor.apply()
            }

            // Course preferences
            val courseObj = sObj.optJSONObject("course_preferences") ?: sObj.optJSONObject("courses")
            if (courseObj != null) {
                val coursePrefs = context.getSharedPreferences("memorizer_course_prefs", Context.MODE_PRIVATE)
                val cEditor = coursePrefs.edit()
                if (courseObj.has("selected_course_ids_csv")) {
                    val csv = courseObj.optString("selected_course_ids_csv", "")
                    cEditor.putString("selected_course_ids_csv", csv)
                    val set = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    cEditor.putStringSet("selected_course_ids", set)
                }
                if (courseObj.has("saved_active_course_id")) {
                    cEditor.putString("saved_active_course_id", courseObj.optString("saved_active_course_id", ""))
                }
                cEditor.apply()
            }

            // Widget preferences
            val widgetObj = sObj.optJSONObject("widget_preferences") ?: sObj.optJSONObject("widget")
            if (widgetObj != null) {
                val widgetPrefs = context.getSharedPreferences(DailyVocabWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
                val wEditor = widgetPrefs.edit()
                if (widgetObj.has("font_size")) wEditor.putString(DailyVocabWidgetProvider.KEY_WIDGET_FONT_SIZE, widgetObj.optString("font_size", "medium"))
                if (widgetObj.has("widget_size")) wEditor.putString(DailyVocabWidgetProvider.KEY_WIDGET_SIZE, widgetObj.optString("widget_size", "standard"))
                if (widgetObj.has("rotate_10s")) wEditor.putBoolean(DailyVocabWidgetProvider.KEY_ROTATE_10S, widgetObj.optBoolean("rotate_10s", true))
                if (widgetObj.has("rotate_on_home_return")) wEditor.putBoolean(DailyVocabWidgetProvider.KEY_ROTATE_ON_HOME_RETURN, widgetObj.optBoolean("rotate_on_home_return", true))
                if (widgetObj.has("selected_tags_csv")) {
                    val raw = widgetObj.optString("selected_tags_csv", "all")
                    wEditor.putString(DailyVocabWidgetProvider.KEY_WIDGET_TAG_FILTER, raw)
                }
                if (widgetObj.has("selected_courses_csv")) {
                    val raw = widgetObj.optString("selected_courses_csv", "all")
                    wEditor.putString(DailyVocabWidgetProvider.KEY_WIDGET_COURSE_IDS, raw)
                }
                wEditor.apply()
                DailyVocabWidgetProvider.updateAllWidgets(context)
            }

            // Notification preferences
            val notifObj = sObj.optJSONObject("notification_preferences") ?: sObj.optJSONObject("notification")
            if (notifObj != null) {
                val notifPrefs = context.getSharedPreferences(NotificationHelper.PREFS_NAME, Context.MODE_PRIVATE)
                val nEditor = notifPrefs.edit()
                val isEn = if (notifObj.has("notifications_enabled")) notifObj.optBoolean("notifications_enabled", true) else true
                nEditor.putBoolean(NotificationHelper.KEY_ENABLED, isEn)
                if (notifObj.has("notification_hour")) nEditor.putInt(NotificationHelper.KEY_HOUR, notifObj.optInt("notification_hour", 20))
                if (notifObj.has("notification_minute")) nEditor.putInt(NotificationHelper.KEY_MINUTE, notifObj.optInt("notification_minute", 0))
                if (notifObj.has("notification_frequency")) nEditor.putString(NotificationHelper.KEY_FREQUENCY, notifObj.optString("notification_frequency", "2h"))
                if (notifObj.has("show_word_meaning")) nEditor.putBoolean(NotificationHelper.KEY_SHOW_WORD, notifObj.optBoolean("show_word_meaning", true))
                if (notifObj.has("streak_alert_enabled")) nEditor.putBoolean(NotificationHelper.KEY_STREAK_ALERT, notifObj.optBoolean("streak_alert_enabled", true))
                if (notifObj.has("sound_enabled")) nEditor.putBoolean(NotificationHelper.KEY_SOUND_ENABLED, notifObj.optBoolean("sound_enabled", true))
                nEditor.apply()
                if (isEn) {
                    NotificationHelper.rescheduleNext(context)
                } else {
                    NotificationHelper.cancelDailyReminder(context)
                }
            }

            // Restore Game Stats
            val gameStatsObj = sObj.optJSONObject("game_stats")
            if (gameStatsObj != null) {
                val cmPrefs = context.getSharedPreferences("column_match_stats_prefs", Context.MODE_PRIVATE)
                val cmEditor = cmPrefs.edit()
                if (gameStatsObj.has("cm_total_matches")) cmEditor.putInt("cm_total_matches", gameStatsObj.optInt("cm_total_matches", 0))
                if (gameStatsObj.has("cm_total_mistakes")) cmEditor.putInt("cm_total_mistakes", gameStatsObj.optInt("cm_total_mistakes", 0))
                if (gameStatsObj.has("cm_rounds")) cmEditor.putInt("cm_rounds", gameStatsObj.optInt("cm_rounds", 0))
                cmEditor.apply()

                val archerPrefs = context.getSharedPreferences("archer_aim_stats_prefs", Context.MODE_PRIVATE)
                val aEditor = archerPrefs.edit()
                if (gameStatsObj.has("archer_total_hits")) aEditor.putInt("archer_total_hits", gameStatsObj.optInt("archer_total_hits", 0))
                if (gameStatsObj.has("archer_total_misses")) aEditor.putInt("archer_total_misses", gameStatsObj.optInt("archer_total_misses", 0))
                if (gameStatsObj.has("archer_rounds")) aEditor.putInt("archer_rounds", gameStatsObj.optInt("archer_rounds", 0))
                aEditor.apply()
            }
        } catch (e: Exception) {
            android.util.Log.e("BackupManager", "Error restoring settings JSON", e)
        }
    }

    private fun escapeCsv(s: String): String {
        return s.replace("\"", "\"\"")
    }
}

