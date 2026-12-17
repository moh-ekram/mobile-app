package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.example.data.local.AppDatabase
import com.example.data.model.ArticleBookGroupEntity
import com.example.data.model.ArticleEntity
import com.example.data.model.ArchivedWordProgressEntity
import com.example.data.model.BookBookmarkEntity
import com.example.data.model.BookHighlightEntity
import com.example.data.model.BookNoteEntity
import com.example.data.model.CourseEntity
import com.example.data.model.DeletedArticleTitleEntity
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamQuestionFlagsStore
import com.example.data.model.QuestionBankEntity
import com.example.data.model.UserProgressEntity
import com.example.data.model.VocabularyWordEntity
import com.example.data.parser.FileParsers
import com.example.widget.DailyVocabWidgetProvider
import com.example.notification.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
        val tombstones = DeletedProgressTombstones.loadJson(context)
        val mergedById = linkedMapOf<String, JSONObject>()

        val file = getExamProgressBackupFile()
        if (file.exists() && file.length() > 0L) {
            try {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val fileTs = root.optLong("timestamp", 0L)
                val existingArr = root.optJSONArray("examAttempts")
                if (existingArr != null) {
                    for (i in 0 until existingArr.length()) {
                        val obj = existingArr.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "").trim()
                        if (id.isBlank()) continue
                        val ecId = obj.optString("examCourseId", "").trim()
                        val attTs = obj.optLong("attemptedAt", 0L)
                        if (ecId.isNotBlank() &&
                            DeletedProgressTombstones.isExamCourseTombstoned(tombstones, ecId, maxOf(fileTs, attTs))
                        ) {
                            continue
                        }
                        mergedById[id] = obj
                    }
                }
            } catch (_: Exception) {}
        }

        val attempts = try {
            database.examDao().getAllAttemptsList()
        } catch (_: Exception) {
            emptyList()
        }
        attempts.forEach { att ->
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
        val arr = JSONArray()
        mergedById.values.forEach { arr.put(it) }
        return arr
    }

    internal suspend fun serializeExamEnrollmentsJsonArray(): JSONArray {
        val tombstones = DeletedProgressTombstones.loadJson(context)
        val dbCourses = try {
            database.examDao().getAllExamCoursesList()
        } catch (_: Exception) {
            emptyList()
        }
        val dbById = dbCourses.associateBy { it.id }
        val mergedById = linkedMapOf<String, JSONObject>()

        val file = getExamProgressBackupFile()
        if (file.exists() && file.length() > 0L) {
            try {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val fileTs = root.optLong("timestamp", 0L)
                val existingArr = root.optJSONArray("examEnrollments")
                if (existingArr != null) {
                    for (i in 0 until existingArr.length()) {
                        val obj = existingArr.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "").trim()
                        if (id.isBlank() || !obj.optBoolean("isEnrolled", true)) continue
                        if (DeletedProgressTombstones.isExamCourseTombstoned(tombstones, id, fileTs)) continue
                        val dbEntry = dbById[id]
                        // Respect local unenroll when course exists in DB with isEnrolled == false
                        if (dbEntry != null && !dbEntry.isEnrolled) continue
                        mergedById[id] = obj
                    }
                }
            } catch (_: Exception) {}
        }

        dbCourses.filter { it.isEnrolled }.forEach { c ->
            mergedById[c.id] = JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("isEnrolled", true)
            }
        }
        val arr = JSONArray()
        mergedById.values.forEach { arr.put(it) }
        return arr
    }

    fun serializeExamQuestionFlagsJsonObject(): JSONObject {
        return try {
            val flags = ExamQuestionFlagsStore.load(context)
            val encoded = ExamQuestionFlagsStore.encodeJson(flags)
            if (encoded.isNotBlank()) JSONObject(encoded) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
    }

    fun applyExamQuestionFlagsFromJson(flagsObj: JSONObject?) {
        if (flagsObj == null || flagsObj.length() == 0) return
        try {
            val incoming = ExamQuestionFlagsStore.decodeJson(flagsObj.toString())
            if (incoming.isEmpty()) return
            val existing = ExamQuestionFlagsStore.load(context)
            val merged = ExamQuestionFlagsStore.mergeFlags(existing, incoming)
            if (merged != existing) {
                ExamQuestionFlagsStore.save(context, merged)
            }
        } catch (_: Exception) {}
    }

    suspend fun saveExamProgressBackupFile(): Unit = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject().apply {
                put("type", "exam_progress_backup")
                put("timestamp", System.currentTimeMillis())
                put("examAttempts", serializeExamAttemptsJsonArray())
                put("examEnrollments", serializeExamEnrollmentsJsonArray())
                put("examQuestionFlags", serializeExamQuestionFlagsJsonObject())
            }
            getExamProgressBackupFile().writeText(root.toString(2), Charsets.UTF_8)
        } catch (_: Exception) {}
    }

    suspend fun removeExamCourseFromProgressBackup(examCourseId: String): Unit = withContext(Dispatchers.IO) {
        val targetId = examCourseId.trim()
        if (targetId.isEmpty()) return@withContext
        try {
            val file = getExamProgressBackupFile()
            if (!file.exists() || file.length() == 0L) return@withContext
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val keptAttempts = JSONArray()
            val oldAttempts = root.optJSONArray("examAttempts") ?: JSONArray()
            for (i in 0 until oldAttempts.length()) {
                val obj = oldAttempts.optJSONObject(i) ?: continue
                if (!obj.optString("examCourseId", "").trim().equals(targetId, ignoreCase = true)) {
                    keptAttempts.put(obj)
                }
            }
            val keptEnrollments = JSONArray()
            val oldEnrollments = root.optJSONArray("examEnrollments") ?: JSONArray()
            for (i in 0 until oldEnrollments.length()) {
                val obj = oldEnrollments.optJSONObject(i) ?: continue
                if (!obj.optString("id", "").trim().equals(targetId, ignoreCase = true)) {
                    keptEnrollments.put(obj)
                }
            }
            val updated = JSONObject().apply {
                put("type", "exam_progress_backup")
                put("timestamp", System.currentTimeMillis())
                put("examAttempts", keptAttempts)
                put("examEnrollments", keptEnrollments)
                put("examQuestionFlags", root.optJSONObject("examQuestionFlags") ?: serializeExamQuestionFlagsJsonObject())
            }
            file.writeText(updated.toString(2), Charsets.UTF_8)
        } catch (_: Exception) {}
    }

    suspend fun removeBankFromQbProgressBackup(bankName: String): Unit = withContext(Dispatchers.IO) {
        val target = bankName.trim()
        if (target.isEmpty()) return@withContext
        try {
            val existing = getSavedQbProgressMap()
            val filtered = existing.filterValues { rec ->
                !(rec.bankName ?: "").trim().equals(target, ignoreCase = true)
            }
            val text = jsonTextOrProgress("", filtered)
            getQbProgressBackupFile().writeText(text, Charsets.UTF_8)
            val treeUriStr = getCustomTreeUri()
            if (treeUriStr != null) {
                try {
                    writeToSafTree(Uri.parse(treeUriStr), "qb_progress.json", "application/json", text.toByteArray(Charsets.UTF_8))
                } catch (_: Exception) {}
            }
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
        val savedMap = getSavedQbProgressMap()
        val tombstones = DeletedProgressTombstones.loadJson(context)
        val mergedById = linkedMapOf<String, com.example.data.model.QbProgressRecord>()

        val savedFileTs = try {
            val f = getQbProgressBackupFile()
            if (f.exists() && f.length() > 0L) JSONObject(f.readText(Charsets.UTF_8)).optLong("timestamp", 0L) else 0L
        } catch (_: Exception) { 0L }

        savedMap.values.forEach { saved ->
            val bName = saved.bankName?.trim().orEmpty()
            if (bName.isNotEmpty() && DeletedProgressTombstones.isBankTombstoned(tombstones, bName, saved.lastAnsweredAt, savedFileTs)) {
                return@forEach
            }
            mergedById[saved.id] = saved
        }

        questions.forEach { q ->
            val hasProgress = (q.status.isNotBlank() && !q.status.equals("unrated", true)) || q.timesAnswered > 0
            if (!hasProgress) return@forEach
            val dbRec = com.example.data.model.QbProgressRecord(
                id = q.id,
                status = q.status,
                timesAnswered = q.timesAnswered,
                lastAnsweredAt = q.lastAnsweredAt,
                bankName = q.bankName,
                questionPrompt = ""
            )
            val existing = mergedById[q.id]
            if (existing == null) {
                mergedById[q.id] = dbRec
            } else {
                val dbScore = BackupIntegrityHelper.qbProgressScore(dbRec.status, dbRec.timesAnswered, dbRec.lastAnsweredAt)
                val exScore = BackupIntegrityHelper.qbProgressScore(existing.status, existing.timesAnswered, existing.lastAnsweredAt)
                mergedById[q.id] = if (dbScore >= exScore) dbRec else existing.copy(
                    bankName = existing.bankName?.takeIf { it.isNotBlank() } ?: dbRec.bankName,
                    questionPrompt = ""
                )
            }
        }

        val jsonRoot = JSONObject()
        jsonRoot.put("type", "qb_progress_backup")
        jsonRoot.put("version", "2.0-id-only")
        jsonRoot.put("timestamp", System.currentTimeMillis())
        jsonRoot.put("count", mergedById.size)

        val progArray = JSONArray()
        mergedById.values.forEach { p ->
            val pObj = JSONObject()
            pObj.put("id", p.id)
            pObj.put("status", p.status)
            pObj.put("timesAnswered", p.timesAnswered)
            pObj.put("lastAnsweredAt", p.lastAnsweredAt)
            pObj.put("bankName", p.bankName ?: "")
            progArray.put(pObj)
        }
        jsonRoot.put("progress", progArray)
        jsonRoot.put("deletedTombstones", tombstones)
        jsonRoot.toString(2)
    }

    /**
     * Saves the QB progress backup file directly to local backup directory and SAF linked folder.
     */
    suspend fun saveQbProgressBackupFile(): Result<File> = withContext(Dispatchers.IO) {
        try {
            val jsonText = generateQbProgressJsonString()
            val count = runCatching { JSONObject(jsonText).optInt("count", 0) }.getOrDefault(0)
            val file = getQbProgressBackupFile()
            if (count == 0 && file.exists() && file.length() > 0L) {
                val existingHasData = runCatching { BackupIntegrityHelper.hasMeaningfulQbData(file.readText(Charsets.UTF_8)) }.getOrDefault(false)
                if (existingHasData) {
                    return@withContext Result.success(file)
                }
            }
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

                fun ingestArr(arr: JSONArray?, idKey: String) {
                    if (arr == null) return
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString(idKey).ifBlank { obj.optString("id") }.trim()
                        if (id.isBlank()) continue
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
                        val ex = map[id]
                        if (ex == null ||
                            BackupIntegrityHelper.wordProgressScore(record.status, record.timesReviewed, record.quizCorrectCount, record.quizIncorrectCount, record.lastQuizStatus) >=
                            BackupIntegrityHelper.wordProgressScore(ex.status, ex.timesReviewed, ex.quizCorrectCount, ex.quizIncorrectCount, ex.lastQuizStatus)
                        ) {
                            map[id] = record
                        }
                    }
                }

                // Per user instruction: word progress matches strictly and solely by ID column.
                ingestArr(root.optJSONArray("archived_word_progress"), "originalId")
                ingestArr(root.optJSONArray("words") ?: root.optJSONArray("vocabulary"), "id")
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
            root.put("version", "2.0-id-only")
            root.put("timestamp", System.currentTimeMillis())
            val filtered = map.values.filter {
                (it.status.isNotBlank() && !it.status.equals("unrated", true)) || it.timesAnswered > 0
            }
            root.put("count", filtered.size)
            val arr = JSONArray()
            filtered.forEach { p ->
                val obj = JSONObject()
                obj.put("id", p.id)
                obj.put("status", p.status)
                obj.put("timesAnswered", p.timesAnswered)
                obj.put("lastAnsweredAt", p.lastAnsweredAt)
                obj.put("bankName", p.bankName ?: "")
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

    private suspend fun buildUnifiedFullBackupJson(
        userId: String = "1235",
        selectedCourseIds: Set<String>? = null
    ): String {
        val targetCourseIds = selectedCourseIds?.takeIf { it.isNotEmpty() }
        val allCourses = database.courseDao().getAllCoursesList()
        val courses = if (targetCourseIds != null) {
            allCourses.filter { it.id in targetCourseIds }
        } else {
            allCourses
        }

        val allWords = database.vocabularyDao().getAllWordsList()
        val words = if (targetCourseIds != null) {
            allWords.filter { it.courseId in targetCourseIds }
        } else {
            allWords
        }

        val allArticles = database.articleDao().getAllArticlesList()
        val articles = if (targetCourseIds != null) {
            allArticles.filter { it.courseId == null || it.courseId in targetCourseIds }
        } else {
            allArticles
        }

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

        val qbProgressObj = runCatching { JSONObject(generateQbProgressJsonString()) }.getOrNull()
        val progress = database.userProgressDao().getProgressOnce(userId)

        val books = try { database.bookDao().getAllBooksList() } catch (_: Exception) { emptyList() }
        val bookmarks = try { database.bookDao().getAllBookmarks().first() } catch (_: Exception) { emptyList() }
        val highlights = try { database.bookDao().getAllHighlights().first() } catch (_: Exception) { emptyList() }
        val notes = try { database.bookDao().getAllNotes().first() } catch (_: Exception) { emptyList() }

        val courseMap = courses.associateBy { it.id }

        val jsonRoot = JSONObject()
        jsonRoot.put("app", "Memorizer")
        jsonRoot.put("type", "memorizer_full_backup")
        jsonRoot.put("version", "4.0-id-only")
        jsonRoot.put("userId", userId)
        jsonRoot.put("timestamp", System.currentTimeMillis())

        val coursesArray = JSONArray()
        courses.forEach { c ->
            coursesArray.put(JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("createdAt", c.createdAt)
            })
        }
        jsonRoot.put("courses", coursesArray)

        val statsObj = JSONObject().apply {
            put("totalWords", words.size)
            put("totalCourses", courses.size)
            put("knowCount", words.count { it.status == "know" })
            put("confusionCount", words.count { it.status == "confusion" })
            put("dontKnowCount", words.count { it.status == "dont_know" })
            put("unratedCount", words.count { it.status == "unrated" })
        }
        jsonRoot.put("statistics", statsObj)

        val profilePrefs = context.getSharedPreferences("memorizer_user_profile", Context.MODE_PRIVATE)
        val profileObj = JSONObject().apply {
            put("displayName", profilePrefs.getString("display_name", "User #1235") ?: "User #1235")
            put("avatarUri", profilePrefs.getString("avatar_uri", null) ?: "")
            put("targetExam", profilePrefs.getString("target_exam", "GRE / IELTS") ?: "GRE / IELTS")
            put("dailyGoal", profilePrefs.getInt("daily_goal", 20))
            put("bio", profilePrefs.getString("bio", "Aiming for GRE 330+ and IELTS 8.0") ?: "Aiming for GRE 330+ and IELTS 8.0")
        }
        val avatarFile = File(context.filesDir, "profile_avatar.jpg")
        if (avatarFile.exists() && avatarFile.length() > 0) {
            try {
                val base64 = android.util.Base64.encodeToString(avatarFile.readBytes(), android.util.Base64.NO_WRAP)
                profileObj.put("avatarBase64", base64)
            } catch (e: Exception) {
                android.util.Log.e("BackupManager", "Failed to encode avatarBase64: ${e.message}")
            }
        }
        jsonRoot.put("profile", profileObj)

        val trackedWords = words.filter {
            (it.status.isNotBlank() && it.status != "unrated") ||
                it.timesReviewed > 0 ||
                it.quizCorrectCount > 0 ||
                it.quizIncorrectCount > 0 ||
                it.isReported
        }
        val flaggedWordIdsArray = JSONArray()
        val wordsArray = JSONArray()
        trackedWords.forEach { w ->
            wordsArray.put(JSONObject().apply {
                put("id", w.id)
                put("status", w.status)
                put("courseId", w.courseId)
                put("courseTitle", courseMap[w.courseId]?.title ?: "")
                put("lastQuizStatus", w.lastQuizStatus ?: "not_studied")
                put("quizCorrectCount", w.quizCorrectCount)
                put("quizIncorrectCount", w.quizIncorrectCount)
                put("timesReviewed", w.timesReviewed)
                put("lastReviewedAt", w.lastReviewedAt)
                put("isReported", w.isReported)
                put("reportReason", w.reportReason ?: "")
            })
            if (w.isReported) {
                flaggedWordIdsArray.put(w.id)
            }
        }
        jsonRoot.put("words", wordsArray)
        jsonRoot.put("flaggedWordIds", flaggedWordIdsArray)

        val articlesArray = JSONArray()
        articles
            .filter { !it.id.startsWith("cat_art_") && !it.sourceUrl.startsWith("catalog:") }
            .forEach { a ->
                articlesArray.put(JSONObject().apply {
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
        jsonRoot.put("articles", articlesArray)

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
        jsonRoot.put("articleBookGroups", groupsArr)

        val deletedArticlesArr = JSONArray()
        deletedArticles.forEach { d ->
            deletedArticlesArr.put(JSONObject().apply {
                put("normalizedTitle", d.normalizedTitle)
                put("originalTitle", d.originalTitle)
                put("deletedAt", d.deletedAt)
            })
        }
        jsonRoot.put("deletedArticleTitles", deletedArticlesArr)

        jsonRoot.put("qbProgress", qbProgressObj?.optJSONArray("progress") ?: JSONArray())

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
        jsonRoot.put("books", booksArr)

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
        jsonRoot.put("bookmarks", bmArr)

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
        jsonRoot.put("highlights", hlArr)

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
        jsonRoot.put("notes", notesArr)

        val readerPrefs = context.getSharedPreferences("ebook_reader_prefs", Context.MODE_PRIVATE)
        jsonRoot.put("readerPreferences", JSONObject().apply {
            put("font_size_sp", readerPrefs.getFloat("font_size_sp", 17f).toDouble())
            put("line_height_multiplier", readerPrefs.getFloat("line_height_multiplier", 1.65f).toDouble())
            put("theme_mode", readerPrefs.getString("theme_mode", "PAPER") ?: "PAPER")
            put("font_family", readerPrefs.getString("font_family", "SERIF") ?: "SERIF")
        })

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
        jsonRoot.put("progress", JSONObject().apply {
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

        val archivedItems = try {
            database.archivedWordProgressDao().getAll()
        } catch (_: Exception) {
            emptyList()
        }
        val archivedArray = JSONArray()
        archivedItems.forEach { arch ->
            archivedArray.put(JSONObject().apply {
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
        jsonRoot.put("archived_word_progress", archivedArray)

        jsonRoot.put("examAttempts", serializeExamAttemptsJsonArray())
        jsonRoot.put("examEnrollments", serializeExamEnrollmentsJsonArray())
        jsonRoot.put("examQuestionFlags", serializeExamQuestionFlagsJsonObject())
        jsonRoot.put("deletedTombstones", DeletedProgressTombstones.loadJson(context))
        jsonRoot.put("settings", buildSettingsJson())

        return jsonRoot.toString(2)
    }

    /**
     * Generates the complete JSON backup string containing courses, flashcards, articles, question bank, books, and progress.
     * Monotonically preserves existing rich data when exporting all courses so manual exports have full parity with Drive backups.
     */
    suspend fun generateBackupJsonString(userId: String = "1235", selectedCourseIds: Set<String>? = null): String = withContext(Dispatchers.IO) {
        val fresh = buildUnifiedFullBackupJson(userId, selectedCourseIds)
        if (selectedCourseIds.isNullOrEmpty()) {
            val localFile = getJsonBackupFile()
            val existingLocal = if (localFile.exists() && localFile.length() > 0L) {
                runCatching { localFile.readText(Charsets.UTF_8) }.getOrNull()
            } else null
            if (!existingLocal.isNullOrBlank()) {
                val tombstones = DeletedProgressTombstones.loadJson(context)
                val existingTomb = runCatching { JSONObject(existingLocal).optJSONObject("deletedTombstones") }.getOrNull()
                val mergedTomb = DeletedProgressTombstones.mergeJson(tombstones, existingTomb)
                return@withContext BackupIntegrityHelper.mergeFullUnifiedBackupJson(fresh, existingLocal, mergedTomb)
            }
        }
        fresh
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

    private fun hasMeaningfulUnifiedJson(jsonStr: String?): Boolean {
        if (jsonStr.isNullOrBlank()) return false
        return BackupIntegrityHelper.hasMeaningfulCourseProgressData(jsonStr) ||
            BackupIntegrityHelper.hasMeaningfulQbData(
                runCatching {
                    val root = JSONObject(jsonStr)
                    JSONObject().apply { put("progress", root.optJSONArray("qbProgress") ?: JSONArray()) }.toString()
                }.getOrDefault("{}")
            ) ||
            BackupIntegrityHelper.hasMeaningfulArticlesData(jsonStr) ||
            BackupIntegrityHelper.hasMeaningfulBooksData(jsonStr)
    }

    /**
     * Generates or updates both JSON and CSV files on the device automatically.
     * Monotonically merges with existing local backup and protects richer snapshots against accidental empty overwrites.
     */
    suspend fun saveBackupFiles(userId: String = "1235", selectedCourseIds: Set<String>? = null): Result<Pair<File, File>> = withContext(Dispatchers.IO) {
        try {
            val targetCourseIds = selectedCourseIds?.takeIf { it.isNotEmpty() }
            val allCourses = database.courseDao().getAllCoursesList()
            val courses = if (targetCourseIds != null) allCourses.filter { it.id in targetCourseIds } else allCourses
            val allWords = database.vocabularyDao().getAllWordsList()
            val words = if (targetCourseIds != null) allWords.filter { it.courseId in targetCourseIds } else allWords
            val courseMap = courses.associateBy { it.id }

            saveQbProgressBackupFile()

            val freshJson = buildUnifiedFullBackupJson(userId, selectedCourseIds)
            val jsonFile = getJsonBackupFile()
            val csvFile = getCsvBackupFile()

            val existingLocal = if (jsonFile.exists() && jsonFile.length() > 0L) {
                runCatching { jsonFile.readText(Charsets.UTF_8) }.getOrNull()
            } else null

            // Guard against an accidental empty overwrite when richer local backup already exists
            val jsonString = if (targetCourseIds == null && !existingLocal.isNullOrBlank()) {
                if (!hasMeaningfulUnifiedJson(freshJson) && hasMeaningfulUnifiedJson(existingLocal)) {
                    existingLocal
                } else {
                    val mergedTomb = DeletedProgressTombstones.mergeJson(
                        DeletedProgressTombstones.loadJson(context),
                        runCatching { JSONObject(existingLocal).optJSONObject("deletedTombstones") }.getOrNull()
                    )
                    BackupIntegrityHelper.mergeFullUnifiedBackupJson(freshJson, existingLocal, mergedTomb)
                }
            } else {
                freshJson
            }

            jsonFile.writeText(jsonString, Charsets.UTF_8)

            // 2. ID-only progress CSV (anti-piracy: never export proprietary word/meaning/example/mnemonic text)
            val csvSb = java.lang.StringBuilder()
            csvSb.append("id,courseId,courseTitle,status,timesReviewed,lastReviewedAt,lastQuizStatus,quizCorrectCount,quizIncorrectCount,isReported,reportReason\n")
            words
                .filter {
                    (it.status.isNotBlank() && it.status != "unrated") ||
                        it.timesReviewed > 0 ||
                        it.quizCorrectCount > 0 ||
                        it.quizIncorrectCount > 0 ||
                        it.isReported
                }
                .forEach { w ->
                    val cTitle = courseMap[w.courseId]?.title ?: ""
                    csvSb.append("\"${w.id}\",")
                    csvSb.append("\"${w.courseId}\",")
                    csvSb.append("\"${escapeCsv(cTitle)}\",")
                    csvSb.append("\"${w.status}\",")
                    csvSb.append("${w.timesReviewed},")
                    csvSb.append("${w.lastReviewedAt},")
                    csvSb.append("\"${escapeCsv(w.lastQuizStatus ?: "not_studied")}\",")
                    csvSb.append("${w.quizCorrectCount},")
                    csvSb.append("${w.quizIncorrectCount},")
                    csvSb.append("${w.isReported},")
                    csvSb.append("\"${escapeCsv(w.reportReason ?: "")}\"\n")
                }
            val csvString = csvSb.toString()
            csvFile.writeText(csvString, Charsets.UTF_8)

            // If user granted permission to a custom SAF folder, write only if SAF isn't richer while local is empty
            val customTreeUriStr = getCustomTreeUri()
            if (customTreeUriStr != null && hasMeaningfulUnifiedJson(jsonString)) {
                try {
                    val treeUri = Uri.parse(customTreeUriStr)
                    val existingSaf = readTextFromSafTree(treeUri, "memorizer_backup.json")
                        ?: readTextFromSafTree(treeUri, "memorizer_progress.json")
                    val safJson = if (!existingSaf.isNullOrBlank()) {
                        val mergedTomb = DeletedProgressTombstones.mergeJson(
                            DeletedProgressTombstones.loadJson(context),
                            runCatching { JSONObject(existingSaf).optJSONObject("deletedTombstones") }.getOrNull()
                        )
                        BackupIntegrityHelper.mergeFullUnifiedBackupJson(jsonString, existingSaf, mergedTomb)
                    } else jsonString
                    writeToSafTree(treeUri, "memorizer_backup.json", "application/json", safJson.toByteArray(Charsets.UTF_8))
                    writeToSafTree(treeUri, "memorizer_progress.json", "application/json", safJson.toByteArray(Charsets.UTF_8))
                    writeToSafTree(treeUri, "memorizer_vocabulary.csv", "text/csv", csvString.toByteArray(Charsets.UTF_8))
                } catch (_: Exception) {}
            }

            // Update user progress timestamp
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

            Result.success(Pair(jsonFile, csvFile))
        } catch (e: Exception) {
            val rootCause = e.localizedMessage ?: e.message ?: "Storage operation error"
            val message = "Backup Failed: $rootCause\n\nPossible Solutions:\n• Tap 'Export Backup File' to save directly using the system file picker to Downloads or Google Drive.\n• Ensure device internal storage has available space.\n• Select a custom folder using 'Choose Folder'."
            Result.failure(Exception(message, e))
        }
    }

    /**
     * Directly backups and replaces memorizer_backup.json inside the user's linked Google Drive / SAF folder.
     * Prevents duplicate files by overwriting in-place AND guards against empty/partial overwrites.
     */
    suspend fun backupDirectlyToLinkedFolder(userId: String = "1235"): Result<String> = withContext(Dispatchers.IO) {
        val treeUriStr = getCustomTreeUri()
            ?: return@withContext Result.failure(Exception("No Google Drive folder linked yet. Tap 'Select or create Drive folder' first."))

        try {
            val treeUri = Uri.parse(treeUriStr)
            val existingSaf = readTextFromSafTree(treeUri, "memorizer_backup.json")
                ?: readTextFromSafTree(treeUri, "memorizer_progress.json")
            val freshJson = generateBackupJsonString(userId)

            if (!hasMeaningfulUnifiedJson(freshJson) && hasMeaningfulUnifiedJson(existingSaf)) {
                return@withContext Result.failure(
                    Exception("Your linked folder already contains a richer backup. Restore from Drive first before backing up an empty device.")
                )
            }

            val finalJsonText = if (!existingSaf.isNullOrBlank()) {
                val mergedTomb = DeletedProgressTombstones.mergeJson(
                    DeletedProgressTombstones.loadJson(context),
                    runCatching { JSONObject(existingSaf).optJSONObject("deletedTombstones") }.getOrNull()
                )
                DeletedProgressTombstones.saveJson(context, mergedTomb)
                BackupIntegrityHelper.mergeFullUnifiedBackupJson(freshJson, existingSaf, mergedTomb)
            } else {
                freshJson
            }
            val jsonBytes = finalJsonText.toByteArray(Charsets.UTF_8)

            writeToSafTree(treeUri, "memorizer_backup.json", "application/json", jsonBytes)
            writeToSafTree(treeUri, "memorizer_progress.json", "application/json", jsonBytes)

            val allCourses = database.courseDao().getAllCoursesList()
            val allWords = database.vocabularyDao().getAllWordsList()
            val courseMap = allCourses.associateBy { it.id }
            val csvSb = java.lang.StringBuilder()
            csvSb.append("id,courseId,courseTitle,status,timesReviewed,lastReviewedAt,lastQuizStatus,quizCorrectCount,quizIncorrectCount,isReported,reportReason\n")
            allWords
                .filter {
                    (it.status.isNotBlank() && it.status != "unrated") ||
                        it.timesReviewed > 0 ||
                        it.quizCorrectCount > 0 ||
                        it.quizIncorrectCount > 0 ||
                        it.isReported
                }
                .forEach { w ->
                    val cTitle = courseMap[w.courseId]?.title ?: ""
                    csvSb.append("\"${w.id}\",\"${w.courseId}\",\"${escapeCsv(cTitle)}\",\"${w.status}\",${w.timesReviewed},${w.lastReviewedAt},\"${escapeCsv(w.lastQuizStatus ?: "not_studied")}\",${w.quizCorrectCount},${w.quizIncorrectCount},${w.isReported},\"${escapeCsv(w.reportReason ?: "")}\"\n")
                }
            writeToSafTree(treeUri, "memorizer_vocabulary.csv", "text/csv", csvSb.toString().toByteArray(Charsets.UTF_8))

            // Update timestamp
            val progress = database.userProgressDao().getProgressOnce(userId)
            val updatedProgress = (progress ?: UserProgressEntity(userId)).copy(
                totalWords = allWords.size,
                knowCount = allWords.count { it.status == "know" },
                confusionCount = allWords.count { it.status == "confusion" },
                dontKnowCount = allWords.count { it.status == "dont_know" },
                unratedCount = allWords.count { it.status == "unrated" },
                lastBackupTimestamp = System.currentTimeMillis()
            )
            database.userProgressDao().insertOrUpdate(updatedProgress)

            Result.success("Backup overwritten in-place in your linked Drive folder (memorizer_backup.json, memorizer_progress.json, memorizer_vocabulary.csv)!")
        } catch (e: Exception) {
            Result.failure(Exception("Failed to save to Drive folder: ${e.message}", e))
        }
    }

    private fun readTextFromSafTree(treeUri: Uri, targetFileName: String): String? {
        return try {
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
            var foundUri: Uri? = null
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idIdx >= 0 && nameIdx >= 0) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIdx) ?: ""
                        if (isTargetFileMatch(name, targetFileName)) {
                            foundUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idIdx))
                            break
                        }
                    }
                }
            }
            foundUri?.let { uri ->
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }
        } catch (_: Exception) {
            null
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
            val existingDbCoursesById = try {
                database.courseDao().getAllCoursesList().associateBy { it.id }
            } catch (_: Exception) {
                emptyMap()
            }
            val existingDbWordsById = try {
                database.vocabularyDao().getAllWordsList().associateBy { it.id }
            } catch (_: Exception) {
                emptyMap()
            }
            val existingDbQuestionsById = try {
                database.questionBankDao().getAllQuestionsList().associateBy { it.id }
            } catch (_: Exception) {
                emptyMap()
            }
            val existingFlaggedMap = existingDbWordsById.values
                .filter { it.isReported }
                .associate { it.id to (it.reportReason ?: "") }

            val coursesToInsert = mutableListOf<CourseEntity>()
            val wordsToInsert = mutableListOf<VocabularyWordEntity>()
            val articlesToInsert = mutableListOf<ArticleEntity>()
            val articleBookGroupsToInsert = mutableListOf<ArticleBookGroupEntity>()
            val deletedArticlesToInsert = mutableListOf<DeletedArticleTitleEntity>()
            val questionsToInsert = mutableListOf<QuestionBankEntity>()
            val qbProgressRecordsFromBackup = linkedMapOf<String, com.example.data.model.QbProgressRecord>()
            val archivedToInsert = mutableListOf<ArchivedWordProgressEntity>()
            val examAttemptsFromBackup = mutableListOf<ExamAttemptEntity>()
            val enrolledExamCourseIdsFromBackup = mutableSetOf<String>()
            var extraRestoredCount = 0

            val trimmed = content.trim()
            if (isJson || trimmed.startsWith("{") || trimmed.startsWith("[")) {
                if (trimmed.startsWith("{")) {
                    val root = JSONObject(trimmed)

                    // Check if this is a Question Bank progress-only backup
                    if (root.optString("type") == "qb_progress_backup" || (root.has("progress") && !root.has("courses") && !root.has("words"))) {
                        return@withContext restoreQbProgressFromJsonString(trimmed)
                    }

                    // Merge tombstones metadata if present in backup
                    root.optJSONObject("deletedTombstones")?.let { remoteTomb ->
                        val mergedTomb = DeletedProgressTombstones.mergeJson(
                            DeletedProgressTombstones.loadJson(context),
                            remoteTomb
                        )
                        DeletedProgressTombstones.saveJson(context, mergedTomb)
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

                    // Helper lambdas to parse a word JSON object (hydrating from existing DB when legacy backup only stored IDs):
                    fun parseWordObj(wObj: JSONObject, fallbackCourseId: String, fallbackCourseTitle: String) {
                        val wId = findStr(wObj, "id", "wordId", "word_id").ifEmpty {
                            "word_${System.currentTimeMillis()}_${wordsToInsert.size}"
                        }
                        val existingDbWord = existingDbWordsById[wId]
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

                        val rawGrp = findStr(wObj, "group", "Group", "grp", "category", "Category", "groupNumber", "group_number")
                        val wordCourseId = findStr(wObj, "courseId", "course_id", "courseID", "course", "CourseId").ifEmpty {
                            existingDbWord?.courseId?.ifBlank { null } ?: fallbackCourseId
                        }
                        val existingDbCourseForWord = existingDbCoursesById[wordCourseId]
                        val wordCourseTitle = BackupIntegrityHelper.pickBestCourseTitle(
                            primary = findStr(wObj, "courseTitle", "course_title", "courseName", "course_name", "Course").ifEmpty { fallbackCourseTitle },
                            secondary = existingDbCourseForWord?.title,
                            fallback = "Restored Course"
                        )

                        if (word.isBlank() && existingDbWord != null && existingDbWord.word.isNotBlank()) {
                            word = existingDbWord.word
                            if (meaning.isBlank()) meaning = existingDbWord.meaning
                        }

                        val isFlagged = wObj.optBoolean("isReported", false) ||
                            wObj.optBoolean("isFlagged", false) ||
                            wObj.optString("isReported", "").equals("true", ignoreCase = true) ||
                            backupFlaggedIds.contains(wId) ||
                            existingFlaggedMap.containsKey(wId) ||
                            (existingDbWord?.isReported == true)
                        val flagReason = findStr(wObj, "reportReason", "report_reason", "flagReason").ifEmpty {
                            existingFlaggedMap[wId] ?: existingDbWord?.reportReason
                        }
                        val wStatus = findStr(wObj, "status", "Status", "rating", "Rating").ifEmpty { "unrated" }
                        val wTimesReviewed = findIntVal(wObj, 0, "timesReviewed", "times_reviewed")
                        val wLastReviewedAt = if (wObj.has("lastReviewedAt")) wObj.optLong("lastReviewedAt") else System.currentTimeMillis()
                        val wLastQuizStatus = findStr(wObj, "lastQuizStatus", "last_quiz_status", "quizStatus").ifEmpty { "not_studied" }
                        val wQuizCorrect = findIntVal(wObj, 0, "quizCorrectCount", "quiz_correct_count", "correctCount", "correct")
                        val wQuizIncorrect = findIntVal(wObj, 0, "quizIncorrectCount", "quiz_incorrect_count", "incorrectCount", "incorrect")

                        if (word.isNotBlank()) {
                            val wordGroup = if (rawGrp.isNotBlank()) rawGrp else existingDbWord?.group?.ifBlank { null } ?: "1"
                            if (wordCourseId.isNotBlank() && coursesToInsert.none { it.id == wordCourseId }) {
                                coursesToInsert.add(
                                    CourseEntity(
                                        id = wordCourseId,
                                        title = wordCourseTitle,
                                        description = existingDbCourseForWord?.description,
                                        createdAt = existingDbCourseForWord?.createdAt ?: System.currentTimeMillis(),
                                        columnHeadersJson = existingDbCourseForWord?.columnHeadersJson
                                    )
                                )
                            }

                            wordsToInsert.add(
                                VocabularyWordEntity(
                                    id = wId,
                                    word = word,
                                    meaning = meaning,
                                    group = wordGroup,
                                    synonyms = findStr(wObj, "synonyms", "Synonyms", "synonym", "Synonym", "place4", "Place4", "Place 4").ifEmpty { existingDbWord?.synonyms ?: "" }.ifEmpty { null },
                                    extraWord = findStr(wObj, "extraWord", "ExtraWord", "extra", "Extra", "forms", "Forms", "place5", "Place5", "Place 5").ifEmpty { existingDbWord?.extraWord ?: "" }.ifEmpty { null },
                                    extraMeaning = findStr(wObj, "extraMeaning", "ExtraMeaning").ifEmpty { existingDbWord?.extraMeaning ?: "" }.ifEmpty { null },
                                    example = findStr(wObj, "example", "Example", "place3", "Place3", "Place 3", "sentence", "Sentence").ifEmpty { existingDbWord?.example ?: "" }.ifEmpty { null },
                                    mnemonic = findStr(wObj, "mnemonic", "Mnemonic", "notes", "Notes", "hint", "Hint", "place6", "Place6", "Place 6").ifEmpty { existingDbWord?.mnemonic ?: "" }.ifEmpty { null },
                                    status = wStatus,
                                    courseId = wordCourseId,
                                    customPlacesJson = findStr(wObj, "customPlacesJson", "placesJson").ifEmpty { existingDbWord?.customPlacesJson ?: "" }.ifEmpty { null },
                                    timesReviewed = wTimesReviewed,
                                    lastReviewedAt = wLastReviewedAt,
                                    lastQuizStatus = wLastQuizStatus,
                                    quizCorrectCount = wQuizCorrect,
                                    quizIncorrectCount = wQuizIncorrect,
                                    isReported = isFlagged,
                                    reportReason = flagReason?.ifBlank { null }
                                )
                            )
                        } else if (wId.isNotBlank() && (wStatus != "unrated" || wTimesReviewed > 0 || wQuizCorrect > 0 || wQuizIncorrect > 0 || isFlagged)) {
                            // Legacy "2.1-id-only" backup where course words are not downloaded yet:
                            // preserve progress in archived_word_progress so re-adding the course applies it by originalId
                            archivedToInsert.add(
                                ArchivedWordProgressEntity(
                                    id = "${wordCourseId}_$wId",
                                    originalId = wId,
                                    word = "",
                                    normalizedWord = "",
                                    courseId = wordCourseId,
                                    status = wStatus,
                                    timesReviewed = wTimesReviewed,
                                    lastReviewedAt = wLastReviewedAt,
                                    isReported = isFlagged,
                                    reportReason = flagReason?.ifBlank { null },
                                    lastQuizStatus = wLastQuizStatus,
                                    quizCorrectCount = wQuizCorrect,
                                    quizIncorrectCount = wQuizIncorrect,
                                    archivedAt = System.currentTimeMillis()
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
                            val existingDbCourse = existingDbCoursesById[cId]
                            val rawTitle = findStr(cObj, "title", "name", "courseTitle", "courseName")
                            val cTitle = BackupIntegrityHelper.pickBestCourseTitle(
                                primary = rawTitle,
                                secondary = existingDbCourse?.title,
                                fallback = "Course ${i + 1}"
                            )
                            val cDesc = findStr(cObj, "description", "desc").ifEmpty { existingDbCourse?.description ?: "" }.ifEmpty { null }
                            val cCreated = if (cObj.has("createdAt") && cObj.optLong("createdAt", 0L) > 0L) cObj.optLong("createdAt") else existingDbCourse?.createdAt ?: System.currentTimeMillis()
                            val cHeaders = findStr(cObj, "columnHeadersJson", "headers").ifEmpty { existingDbCourse?.columnHeadersJson ?: "" }.ifEmpty { null }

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

                    // 3. Root-level Articles & Book Groups & Deleted Article Tombstones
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
                                        wordCount = findIntVal(aObj, aContent.split("\\s+".toRegex()).size, "wordCount"),
                                        sourceUrl = findStr(aObj, "sourceUrl", "source_url"),
                                        websiteName = findStr(aObj, "websiteName", "website_name"),
                                        publishedDate = findStr(aObj, "publishedDate", "published_date"),
                                        faviconUrl = findStr(aObj, "faviconUrl", "favicon_url"),
                                        coverImageUrl = findStr(aObj, "coverImageUrl", "cover_image_url")
                                    )
                                )
                            }
                        }
                    }
                    root.optJSONArray("articleBookGroups")?.let { grpArr ->
                        for (i in 0 until grpArr.length()) {
                            val gObj = grpArr.optJSONObject(i) ?: continue
                            val gId = gObj.optString("id", "").trim()
                            val gTitle = gObj.optString("title", "").trim()
                            if (gId.isNotBlank() && gTitle.isNotBlank()) {
                                articleBookGroupsToInsert.add(
                                    ArticleBookGroupEntity(
                                        id = gId,
                                        title = gTitle,
                                        subtitle = gObj.optString("subtitle", ""),
                                        articleIdsJson = gObj.optString("articleIdsJson", "[]"),
                                        createdAt = gObj.optLong("createdAt", System.currentTimeMillis()),
                                        updatedAt = gObj.optLong("updatedAt", System.currentTimeMillis())
                                    )
                                )
                            }
                        }
                    }
                    root.optJSONArray("deletedArticleTitles")?.let { delArr ->
                        for (i in 0 until delArr.length()) {
                            val dObj = delArr.optJSONObject(i) ?: continue
                            val norm = dObj.optString("normalizedTitle", "").trim().lowercase()
                            if (norm.isNotBlank()) {
                                deletedArticlesToInsert.add(
                                    DeletedArticleTitleEntity(
                                        normalizedTitle = norm,
                                        originalTitle = dObj.optString("originalTitle", norm),
                                        deletedAt = dObj.optLong("deletedAt", System.currentTimeMillis())
                                    )
                                )
                            }
                        }
                    }

                    // 5. Root-level Question Bank + QB Progress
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
                    root.optJSONArray("qbProgress")?.let { qbpArr ->
                        val parsedMap = parseQbProgressJsonToMap(
                            JSONObject().apply { put("progress", qbpArr) }.toString()
                        )
                        qbProgressRecordsFromBackup.putAll(parsedMap)
                    }

                    // 5.1 Archived Word Progress
                    val archArr = root.optJSONArray("archived_word_progress")
                    if (archArr != null) {
                        for (i in 0 until archArr.length()) {
                            val aObj = archArr.optJSONObject(i) ?: continue
                            val rawOrigId = aObj.optString("originalId", "").trim()
                            val origId = rawOrigId.ifEmpty { "arch_${System.currentTimeMillis()}_$i" }
                            val word = aObj.optString("word", "").trim().ifEmpty { existingDbWordsById[origId]?.word ?: "" }
                            if (word.isBlank() && rawOrigId.isBlank()) continue
                            val courseId = aObj.optString("courseId", "course_default")
                            val id = aObj.optString("id", "").trim().ifEmpty {
                                if (word.isNotBlank()) "${courseId}_${word.lowercase().trim()}" else "${courseId}_$origId"
                            }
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
                    // Restore personal exam question flag tags from Drive/local backup
                    root.optJSONObject("examQuestionFlags")?.let { flagsObj ->
                        applyExamQuestionFlagsFromJson(flagsObj)
                    }

                    // 5.3 Books, Bookmarks, Highlights, Notes & Reader Preferences (when present in unified backup)
                    root.optJSONObject("readerPreferences")?.let { prefObj ->
                        val rPrefs = context.getSharedPreferences("ebook_reader_prefs", Context.MODE_PRIVATE)
                        val ed = rPrefs.edit()
                        if (prefObj.has("font_size_sp")) ed.putFloat("font_size_sp", prefObj.optDouble("font_size_sp", 17.0).toFloat())
                        if (prefObj.has("line_height_multiplier")) ed.putFloat("line_height_multiplier", prefObj.optDouble("line_height_multiplier", 1.65).toFloat())
                        if (prefObj.has("theme_mode")) ed.putString("theme_mode", prefObj.optString("theme_mode", "PAPER"))
                        if (prefObj.has("font_family")) ed.putString("font_family", prefObj.optString("font_family", "SERIF"))
                        ed.apply()
                    }
                    if (root.has("books") || root.has("bookmarks") || root.has("highlights") || root.has("notes")) {
                        val localBooks = runCatching { database.bookDao().getAllBooksList() }.getOrDefault(emptyList())
                        val bById = localBooks.associateBy { it.id }
                        val bBySourceRef = localBooks.filter { it.sourceRef.isNotBlank() }.associateBy { it.sourceRef }
                        val bByFileName = localBooks.filter { it.fileName.isNotBlank() }.associateBy { it.fileName.trim().lowercase() }
                        val bByTitle = localBooks.filter { it.title.isNotBlank() }.associateBy { it.title.trim().lowercase() }
                        val bookIdRemap = mutableMapOf<String, String>()

                        root.optJSONArray("books")?.let { bArr ->
                            for (i in 0 until bArr.length()) {
                                val bObj = bArr.optJSONObject(i) ?: continue
                                val backupId = bObj.optString("id", "")
                                val sourceRef = bObj.optString("sourceRef", "")
                                val fileName = bObj.optString("fileName", "").trim().lowercase()
                                val title = bObj.optString("title", "").trim().lowercase()
                                val matched = bById[backupId]
                                    ?: (if (sourceRef.isNotBlank()) bBySourceRef[sourceRef] else null)
                                    ?: (if (fileName.isNotBlank()) bByFileName[fileName] else null)
                                    ?: (if (title.isNotBlank()) bByTitle[title] else null)
                                if (matched != null) {
                                    if (backupId.isNotBlank()) bookIdRemap[backupId] = matched.id
                                    val lastReadPage = bObj.optInt("lastReadPage", 1)
                                    val lastOpenedAt = bObj.optLong("lastOpenedAt", System.currentTimeMillis())
                                    if (lastReadPage > matched.lastReadPage) {
                                        database.bookDao().updateReadingProgress(matched.id, lastReadPage, lastOpenedAt)
                                        extraRestoredCount++
                                    }
                                }
                            }
                        }
                        root.optJSONArray("bookmarks")?.let { bmArr ->
                            for (i in 0 until bmArr.length()) {
                                val obj = bmArr.optJSONObject(i) ?: continue
                                val rawBookId = obj.optString("bookId", "")
                                val targetBookId = bookIdRemap[rawBookId] ?: if (bById.containsKey(rawBookId)) rawBookId else null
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
                                    extraRestoredCount++
                                }
                            }
                        }
                        root.optJSONArray("highlights")?.let { hlArr ->
                            for (i in 0 until hlArr.length()) {
                                val obj = hlArr.optJSONObject(i) ?: continue
                                val rawBookId = obj.optString("bookId", "")
                                val targetBookId = bookIdRemap[rawBookId] ?: if (bById.containsKey(rawBookId)) rawBookId else null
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
                                    extraRestoredCount++
                                }
                            }
                        }
                        root.optJSONArray("notes")?.let { notesArr ->
                            for (i in 0 until notesArr.length()) {
                                val obj = notesArr.optJSONObject(i) ?: continue
                                val rawBookId = obj.optString("bookId", "")
                                val targetBookId = bookIdRemap[rawBookId] ?: if (bById.containsKey(rawBookId)) rawBookId else null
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
                                    extraRestoredCount++
                                }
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
                            val cTitle = BackupIntegrityHelper.pickBestCourseTitle(
                                primary = findStr(item, "title", "courseTitle", "name"),
                                secondary = existingDbCoursesById[cId]?.title,
                                fallback = "Course ${i + 1}"
                            )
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
                                val resolvedTitle = BackupIntegrityHelper.pickBestCourseTitle(
                                    primary = findStr(item, "courseTitle"),
                                    secondary = existingDbCoursesById[cId]?.title,
                                    fallback = "Restored Course"
                                )
                                if (coursesToInsert.none { it.id == cId }) {
                                    coursesToInsert.add(CourseEntity(id = cId, title = resolvedTitle))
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
                            val title = existingDbCoursesById[cId]?.title?.takeIf { it.isNotBlank() } ?: "Course $cId"
                            coursesToInsert.add(CourseEntity(id = cId, title = title))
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
                                val csvTitle = if (cTitleIdx != -1 && cTitleIdx in parts.indices) parts[cTitleIdx].trim() else ""
                                val cTitle = BackupIntegrityHelper.pickBestCourseTitle(
                                    primary = csvTitle,
                                    secondary = existingDbCoursesById[cId]?.title,
                                    fallback = "Course $cId"
                                )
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
                        val title = existingDbCoursesById[cId]?.title?.takeIf { it.isNotBlank() } ?: "Course $cId"
                        coursesToInsert.add(CourseEntity(id = cId, title = title))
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
            // =========================================================================

            fun calculateWordProgressScore(w: VocabularyWordEntity): Int {
                return BackupIntegrityHelper.wordProgressScore(
                    status = w.status,
                    timesReviewed = w.timesReviewed,
                    quizCorrectCount = w.quizCorrectCount,
                    quizIncorrectCount = w.quizIncorrectCount,
                    lastQuizStatus = w.lastQuizStatus
                )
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

            // Step 1: Deduplicate courses inside the incoming restore data by course ID / non-placeholder title
            val rawWordsByCourse = wordsToInsert.groupBy { it.courseId }
            val coursesGroupedKey = coursesToInsert.groupBy { c ->
                if (BackupIntegrityHelper.isPlaceholderCourseTitle(c.title)) {
                    "__id__${c.id}"
                } else {
                    c.title.trim().lowercase()
                }
            }
            val deduplicatedIncomingCourses = mutableListOf<CourseEntity>()
            val incomingIdRemap = mutableMapOf<String, String>() // loserId -> winnerId

            for ((_, groupList) in coursesGroupedKey) {
                if (groupList.size == 1) {
                    deduplicatedIncomingCourses.add(groupList.first())
                } else {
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
                } else if (calculateWordProgressScore(w) > calculateWordProgressScore(existingW)) {
                    wordMap[wordId] = w.copy(id = existingW.id, courseId = targetCourseId)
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

            // Deduplicate existing DB courses if any non-placeholder duplicate titles already exist in DB
            val existingDbByTitle = existingDbCourses
                .filter { !BackupIntegrityHelper.isPlaceholderCourseTitle(it.title) }
                .groupBy { it.title.trim().lowercase() }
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

            // Compare incoming deduplicated courses with current DB courses (ID match first, then non-placeholder title)
            for (resCourse in deduplicatedIncomingCourses) {
                val normTitle = resCourse.title.trim().lowercase()
                val isPlaceholderTitle = BackupIntegrityHelper.isPlaceholderCourseTitle(resCourse.title)
                val matchInDb = currentDbCourses.firstOrNull { it.id == resCourse.id }
                    ?: if (!isPlaceholderTitle) currentDbCourses.firstOrNull { it.title.trim().lowercase() == normTitle } else null
                val incomingCourseWords = remappedWordsList.filter { it.courseId == resCourse.id }
                val incomingScore = calculateCourseProgressScore(incomingCourseWords)

                if (matchInDb != null) {
                    val winnerTitle = BackupIntegrityHelper.pickBestCourseTitle(
                        primary = resCourse.title,
                        secondary = matchInDb.title,
                        fallback = matchInDb.title
                    )
                    val mergedCourse = resCourse.copy(
                        title = winnerTitle,
                        description = resCourse.description ?: matchInDb.description,
                        createdAt = minOf(resCourse.createdAt, matchInDb.createdAt).takeIf { it > 0L } ?: matchInDb.createdAt,
                        columnHeadersJson = resCourse.columnHeadersJson ?: matchInDb.columnHeadersJson
                    )

                    val dbWords = currentDbWordsByCourse[matchInDb.id] ?: emptyList()
                    val dbScore = calculateCourseProgressScore(dbWords)

                    val isDbSampleOrUnrated = matchInDb.id.startsWith("course_gre_") ||
                        matchInDb.id.startsWith("course_ielts_") ||
                        matchInDb.id.startsWith("course_bilingual_") ||
                        matchInDb.id == "course_default" ||
                        dbWords.all { it.status == "unrated" && it.timesReviewed == 0 && it.quizCorrectCount == 0 }

                    if (!isDbSampleOrUnrated && (incomingCourseWords.isEmpty() || dbScore > incomingScore)) {
                        if (matchInDb.title != winnerTitle && !BackupIntegrityHelper.isPlaceholderCourseTitle(winnerTitle)) {
                            database.courseDao().updateCourseTitle(matchInDb.id, winnerTitle)
                        }
                        globalCourseIdRemap[resCourse.id] = matchInDb.id
                        val dbWordMap = dbWords.associateBy { it.id }.toMutableMap()
                        for (rw in incomingCourseWords) {
                            val existingW = dbWordMap[rw.id]
                            if (existingW == null) {
                                finalWordsToInsert.add(rw.copy(courseId = matchInDb.id))
                            } else if (calculateWordProgressScore(rw) >= calculateWordProgressScore(existingW)) {
                                finalWordsToInsert.add(rw.copy(id = existingW.id, courseId = matchInDb.id))
                            } else {
                                finalWordsToInsert.add(existingW)
                            }
                        }
                    } else if (incomingCourseWords.isNotEmpty()) {
                        database.courseDao().deleteCourseById(matchInDb.id)
                        database.vocabularyDao().deleteWordsByCourse(matchInDb.id)

                        finalCoursesToInsert.add(mergedCourse)
                        globalCourseIdRemap[matchInDb.id] = mergedCourse.id

                        val restoredWordMap = incomingCourseWords.associateBy { it.id }
                        for (dbW in dbWords) {
                            if (!restoredWordMap.containsKey(dbW.id)) {
                                finalWordsToInsert.add(dbW.copy(courseId = mergedCourse.id))
                            }
                        }
                        finalWordsToInsert.addAll(incomingCourseWords.map { it.copy(courseId = mergedCourse.id) })
                    }
                } else if (incomingCourseWords.isNotEmpty()) {
                    // Never insert an empty 0-word stub course for an ID-only backup whose catalog course
                    // has not been downloaded yet; its word progress is saved in archived_word_progress.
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

            val totalRestoredCount = finalWordsToInsert.size +
                finalCoursesToInsert.size +
                finalArticlesToInsert.size +
                articleBookGroupsToInsert.size +
                deletedArticlesToInsert.size +
                finalQuestionsToInsert.size +
                qbProgressRecordsFromBackup.size +
                archivedToInsert.size +
                examAttemptsFromBackup.size +
                enrolledExamCourseIdsFromBackup.size +
                extraRestoredCount

            if (totalRestoredCount > 0) {
                if (finalCoursesToInsert.isNotEmpty()) {
                    database.courseDao().insertCourses(finalCoursesToInsert)
                    finalCoursesToInsert.forEach { c ->
                        DeletedProgressTombstones.clearCourseDeleted(context, c.id, c.title)
                    }
                }
                if (finalWordsToInsert.isNotEmpty()) {
                    database.vocabularyDao().insertWords(finalWordsToInsert)
                }
                if (finalArticlesToInsert.isNotEmpty()) {
                    database.articleDao().insertArticles(finalArticlesToInsert)
                }
                if (articleBookGroupsToInsert.isNotEmpty()) {
                    articleBookGroupsToInsert.forEach { grp ->
                        database.articleBookGroupDao().insertBookGroup(grp)
                    }
                }
                if (deletedArticlesToInsert.isNotEmpty()) {
                    database.deletedArticleDao().insertDeletedList(deletedArticlesToInsert)
                }
                if (finalQuestionsToInsert.isNotEmpty()) {
                    database.questionBankDao().insertQuestions(finalQuestionsToInsert)
                    finalQuestionsToInsert.map { it.bankName.trim() }.filter { it.isNotEmpty() }.distinct().forEach { bName ->
                        DeletedProgressTombstones.clearBankDeleted(context, bName)
                    }
                }
                if (qbProgressRecordsFromBackup.isNotEmpty() || finalQuestionsToInsert.isNotEmpty()) {
                    val combinedQbMap = LinkedHashMap(getSavedQbProgressMap())
                    finalQuestionsToInsert.forEach { q ->
                        val rec = com.example.data.model.QbProgressRecord(q.id, q.status, q.timesAnswered, q.lastAnsweredAt, q.bankName, q.question)
                        val ex = combinedQbMap[q.id]
                        if (ex == null || BackupIntegrityHelper.qbProgressScore(rec.status, rec.timesAnswered, rec.lastAnsweredAt) >=
                            BackupIntegrityHelper.qbProgressScore(ex.status, ex.timesAnswered, ex.lastAnsweredAt)
                        ) {
                            combinedQbMap[q.id] = rec
                        }
                    }
                    qbProgressRecordsFromBackup.forEach { (qId, rec) ->
                        val ex = combinedQbMap[qId]
                        if (ex == null || BackupIntegrityHelper.qbProgressScore(rec.status, rec.timesAnswered, rec.lastAnsweredAt) >=
                            BackupIntegrityHelper.qbProgressScore(ex.status, ex.timesAnswered, ex.lastAnsweredAt)
                        ) {
                            combinedQbMap[qId] = rec
                        }
                        val dbQ = existingDbQuestionsById[qId]
                        if (dbQ != null && BackupIntegrityHelper.qbProgressScore(rec.status, rec.timesAnswered, rec.lastAnsweredAt) >
                            BackupIntegrityHelper.qbProgressScore(dbQ.status, dbQ.timesAnswered, dbQ.lastAnsweredAt)
                        ) {
                            database.questionBankDao().updateQuestionProgress(
                                id = dbQ.id,
                                status = rec.status,
                                timesAnswered = rec.timesAnswered,
                                lastAnsweredAt = rec.lastAnsweredAt
                            )
                        }
                        rec.bankName?.trim()?.takeIf { it.isNotEmpty() }?.let { bName ->
                            DeletedProgressTombstones.clearBankDeleted(context, bName)
                        }
                    }
                    if (combinedQbMap.isNotEmpty()) {
                        getQbProgressBackupFile().writeText(jsonTextOrProgress("", combinedQbMap), Charsets.UTF_8)
                    }
                }
                if (archivedToInsert.isNotEmpty()) {
                    val existingArchived = runCatching { database.archivedWordProgressDao().getAll() }.getOrDefault(emptyList())
                    val mergedArchByKey = LinkedHashMap<String, ArchivedWordProgressEntity>()
                    existingArchived.forEach { a ->
                        mergedArchByKey[a.originalId.ifBlank { a.id }] = a
                    }
                    archivedToInsert.forEach { inc ->
                        val key = inc.originalId.ifBlank { inc.id }
                        val ex = mergedArchByKey[key]
                        if (ex == null || BackupIntegrityHelper.wordProgressScore(
                                inc.status, inc.timesReviewed, inc.quizCorrectCount, inc.quizIncorrectCount, inc.lastQuizStatus
                            ) >= BackupIntegrityHelper.wordProgressScore(
                                ex.status, ex.timesReviewed, ex.quizCorrectCount, ex.quizIncorrectCount, ex.lastQuizStatus
                            )
                        ) {
                            mergedArchByKey[key] = inc
                        }
                    }
                    database.archivedWordProgressDao().insertAll(mergedArchByKey.values.toList())
                }
                if (enrolledExamCourseIdsFromBackup.isNotEmpty()) {
                    enrolledExamCourseIdsFromBackup.forEach { cId ->
                        DeletedProgressTombstones.clearExamCourseDeleted(context, cId)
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

