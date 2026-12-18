package com.example.data.backup

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Pure-Kotlin monotonic backup integrity & merge engine.
 *
 * Prevents partial/empty local snapshots (such as a fresh install or returning session before restore)
 * from overwriting richer backups in Google Drive or local SAF folders, preserves real course titles
 * instead of falling back to `"Course 1"`, `"Course 4"`, etc., and respects explicit delete-progress
 * tombstones recorded in [DeletedProgressTombstones].
 */
object BackupIntegrityHelper {

    private val PLACEHOLDER_COURSE_PATTERNS = listOf(
        Regex("^course\\s*\\d+$", RegexOption.IGNORE_CASE),
        Regex("^course\\s+cat_.*$", RegexOption.IGNORE_CASE),
        Regex("^course\\s+course_.*$", RegexOption.IGNORE_CASE)
    )

    fun isPlaceholderCourseTitle(title: String?): Boolean {
        val trimmed = title?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        if (trimmed.equals("Restored Course", ignoreCase = true) ||
            trimmed.equals("Restored", ignoreCase = true) ||
            trimmed.equals("General Course", ignoreCase = true)
        ) {
            return true
        }
        return PLACEHOLDER_COURSE_PATTERNS.any { it.matches(trimmed) }
    }

    fun pickBestCourseTitle(primary: String?, secondary: String?, fallback: String = "Restored Course"): String {
        val p = primary?.trim().orEmpty()
        val s = secondary?.trim().orEmpty()
        return when {
            p.isNotEmpty() && !isPlaceholderCourseTitle(p) -> p
            s.isNotEmpty() && !isPlaceholderCourseTitle(s) -> s
            p.isNotEmpty() -> p
            s.isNotEmpty() -> s
            else -> fallback
        }
    }

    fun wordProgressScore(
        status: String,
        timesReviewed: Int,
        quizCorrectCount: Int,
        quizIncorrectCount: Int,
        lastQuizStatus: String?
    ): Int {
        var score = when (status.lowercase(Locale.US).trim()) {
            "know" -> 100
            "almost_learned" -> 75
            "confusion", "review" -> 50
            "dont_know" -> 25
            else -> 0
        }
        score += timesReviewed * 10
        score += quizCorrectCount * 15
        score += quizIncorrectCount * 5
        if (lastQuizStatus.equals("correct", ignoreCase = true)) score += 10
        else if (lastQuizStatus.equals("incorrect", ignoreCase = true)) score += 5
        return score
    }

    fun qbProgressScore(status: String, timesAnswered: Int, lastAnsweredAt: Long): Long {
        val statusWeight = when (status.lowercase(Locale.US).trim()) {
            "know" -> 400L
            "almost_learned" -> 300L
            "confusion", "review" -> 200L
            "dont_know" -> 100L
            else -> 0L
        }
        val tsBonus = if (lastAnsweredAt > 0L) 1L else 0L
        return statusWeight + (timesAnswered.toLong() * 50L) + tsBonus
    }

    fun hasMeaningfulCourseProgressData(jsonStr: String): Boolean {
        return try {
            val root = JSONObject(jsonStr.trim())
            val words = root.optJSONArray("words") ?: JSONArray()
            for (i in 0 until words.length()) {
                val w = words.optJSONObject(i) ?: continue
                val st = w.optString("status", "unrated")
                if ((!st.equals("unrated", true) && st.isNotBlank()) ||
                    w.optInt("timesReviewed", 0) > 0 ||
                    w.optInt("quizCorrectCount", 0) > 0 ||
                    w.optInt("quizIncorrectCount", 0) > 0 ||
                    w.optBoolean("isReported", false)
                ) {
                    return true
                }
            }
            val archived = root.optJSONArray("archived_word_progress") ?: JSONArray()
            if (archived.length() > 0) return true
            val attempts = root.optJSONArray("examAttempts") ?: JSONArray()
            attempts.length() > 0
        } catch (_: Exception) {
            false
        }
    }

    fun hasMeaningfulQbData(jsonStr: String): Boolean {
        return try {
            val root = JSONObject(jsonStr.trim())
            val arr = root.optJSONArray("progress") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val st = p.optString("status", "unrated")
                if ((!st.equals("unrated", true) && st.isNotBlank()) || p.optInt("timesAnswered", 0) > 0) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun hasMeaningfulArticlesData(jsonStr: String): Boolean {
        return try {
            val root = JSONObject(jsonStr.trim())
            val articles = root.optJSONArray("articles") ?: JSONArray()
            for (i in 0 until articles.length()) {
                val a = articles.optJSONObject(i) ?: continue
                val id = a.optString("id", "")
                val src = a.optString("sourceUrl", "")
                if (!id.startsWith("cat_art_") && !src.startsWith("catalog:")) return true
            }
            val groups = root.optJSONArray("articleBookGroups") ?: JSONArray()
            groups.length() > 0
        } catch (_: Exception) {
            false
        }
    }

    fun hasMeaningfulBooksData(jsonStr: String): Boolean {
        return try {
            val root = JSONObject(jsonStr.trim())
            val bm = root.optJSONArray("bookmarks") ?: JSONArray()
            val hl = root.optJSONArray("highlights") ?: JSONArray()
            val notes = root.optJSONArray("notes") ?: JSONArray()
            if (bm.length() > 0 || hl.length() > 0 || notes.length() > 0) return true
            val books = root.optJSONArray("books") ?: JSONArray()
            for (i in 0 until books.length()) {
                val b = books.optJSONObject(i) ?: continue
                if (b.optInt("lastReadPage", 1) > 1) return true
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun hasAnyMeaningfulRemoteDomain(domainPayloads: Map<DriveBackupDomain, String>): Boolean {
        return (domainPayloads[DriveBackupDomain.COURSES]?.let(::hasMeaningfulCourseProgressData) == true) ||
            (domainPayloads[DriveBackupDomain.QUESTION_BANK]?.let(::hasMeaningfulQbData) == true) ||
            (domainPayloads[DriveBackupDomain.ARTICLES_AND_SETTINGS]?.let(::hasMeaningfulArticlesData) == true) ||
            (domainPayloads[DriveBackupDomain.BOOKS_ANNOTATIONS]?.let(::hasMeaningfulBooksData) == true)
    }

    /**
     * Merges [localJson] (`course_progress.json`) with an optional [remoteJson] monotonically,
     * preserving real course names, full word payloads, higher study progress per word, archived
     * progress, and exam attempts/enrollments while excluding tombstoned items.
     */
    fun mergeCourseProgressJson(
        localJson: String,
        remoteJson: String?,
        mergedTombstones: JSONObject
    ): String {
        if (remoteJson.isNullOrBlank()) return localJson
        val localRoot = runCatching { JSONObject(localJson) }.getOrNull() ?: return remoteJson
        val remoteRoot = runCatching { JSONObject(remoteJson) }.getOrNull() ?: return localJson

        val remoteTs = remoteRoot.optLong("timestamp", 0L)
        val localTs = localRoot.optLong("timestamp", System.currentTimeMillis())

        val result = JSONObject(localRoot.toString())
        result.put("app", "Memorizer")
        result.put("type", "course_progress_backup")
        result.put("version", "4.0-id-only")
        result.put("timestamp", maxOf(localTs, remoteTs, System.currentTimeMillis()))

        // 1. Merge courses (by id, preserving real non-placeholder titles & metadata)
        val mergedCoursesById = linkedMapOf<String, JSONObject>()
        val remCourseArr = remoteRoot.optJSONArray("courses") ?: JSONArray()
        for (i in 0 until remCourseArr.length()) {
            val cObj = remCourseArr.optJSONObject(i) ?: continue
            val cid = cObj.optString("id", "").trim()
            if (cid.isEmpty()) continue
            val cTitle = cObj.optString("title", cObj.optString("courseTitle", "")).trim()
            if (DeletedProgressTombstones.isCourseTombstoned(mergedTombstones, cid, cTitle, remoteTs)) {
                continue
            }
            mergedCoursesById[cid] = JSONObject().apply {
                put("id", cid)
                if (cTitle.isNotEmpty()) put("title", cTitle)
                if (cObj.optLong("createdAt", 0L) > 0L) put("createdAt", cObj.optLong("createdAt"))
            }
        }
        val locCourseArr = localRoot.optJSONArray("courses") ?: JSONArray()
        for (i in 0 until locCourseArr.length()) {
            val cObj = locCourseArr.optJSONObject(i) ?: continue
            val cid = cObj.optString("id", "").trim()
            if (cid.isEmpty()) continue
            val existing = mergedCoursesById[cid]
            val bestTitle = pickBestCourseTitle(
                primary = cObj.optString("title", ""),
                secondary = existing?.optString("title", existing.optString("courseTitle", "")),
                fallback = ""
            )
            val createdAt = when {
                cObj.optLong("createdAt", 0L) > 0L -> cObj.optLong("createdAt")
                existing != null && existing.optLong("createdAt", 0L) > 0L -> existing.optLong("createdAt")
                else -> 0L
            }
            mergedCoursesById[cid] = JSONObject().apply {
                put("id", cid)
                if (bestTitle.isNotEmpty()) put("title", bestTitle)
                if (createdAt > 0L) put("createdAt", createdAt)
            }
        }

        // 2. Merge word progress strictly by ID (anti-piracy: never store word/meaning/example/mnemonic text)
        val mergedWordsById = linkedMapOf<String, JSONObject>()

        fun hasWordActivity(obj: JSONObject): Boolean {
            val st = obj.optString("status", "unrated")
            return (!st.equals("unrated", true) && st.isNotBlank()) ||
                obj.optInt("timesReviewed", 0) > 0 ||
                obj.optInt("quizCorrectCount", 0) > 0 ||
                obj.optInt("quizIncorrectCount", 0) > 0 ||
                obj.optBoolean("isReported", false)
        }

        fun toIdOnlyWordProgress(src: JSONObject, courseTitleFallback: String): JSONObject {
            val cid = src.optString("courseId", "").trim()
            val cTitle = pickBestCourseTitle(
                primary = src.optString("courseTitle", ""),
                secondary = courseTitleFallback,
                fallback = ""
            )
            return JSONObject().apply {
                put("id", src.optString("id", "").trim())
                if (cid.isNotEmpty()) put("courseId", cid)
                if (cTitle.isNotEmpty()) put("courseTitle", cTitle)
                put("status", src.optString("status", "unrated").ifBlank { "unrated" })
                put("timesReviewed", src.optInt("timesReviewed", 0))
                put("lastReviewedAt", src.optLong("lastReviewedAt", 0L))
                put("lastQuizStatus", src.optString("lastQuizStatus", "not_studied").ifBlank { "not_studied" })
                put("quizCorrectCount", src.optInt("quizCorrectCount", 0))
                put("quizIncorrectCount", src.optInt("quizIncorrectCount", 0))
                put("isReported", src.optBoolean("isReported", false))
                put("reportReason", src.optString("reportReason", ""))
            }
        }

        fun ingestWords(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val wObj = arr.optJSONObject(i) ?: continue
                val wid = wObj.optString("id", "").trim()
                if (wid.isEmpty() || !hasWordActivity(wObj)) continue
                val cid = wObj.optString("courseId", "").trim()
                val cTitle = wObj.optString("courseTitle", mergedCoursesById[cid]?.optString("title", "") ?: "")
                val wordTs = wObj.optLong("lastReviewedAt", 0L)
                if (isRemote && DeletedProgressTombstones.isCourseTombstoned(mergedTombstones, cid, cTitle, maxOf(remoteTs, wordTs))) {
                    continue
                }

                val existing = mergedWordsById[wid]
                if (existing == null) {
                    mergedWordsById[wid] = toIdOnlyWordProgress(wObj, cTitle)
                } else {
                    val winner = pickHigherWordRecord(existing, wObj, preferSecondOnTie = !isRemote)
                    val clean = toIdOnlyWordProgress(winner, existing.optString("courseTitle", cTitle))
                    if (!clean.optBoolean("isReported", false) &&
                        (existing.optBoolean("isReported", false) || wObj.optBoolean("isReported", false))
                    ) {
                        clean.put("isReported", true)
                        fillBlankField(clean, existing, "reportReason")
                        fillBlankField(clean, wObj, "reportReason")
                    }
                    mergedWordsById[wid] = clean
                }
            }
        }

        ingestWords(remCourseWordsFallback(remoteRoot), isRemote = true)
        ingestWords(locCourseWordsFallback(localRoot), isRemote = false)

        // Ensure any referenced courseId with a courseTitle has an entry in mergedCoursesById
        mergedWordsById.values.forEach { w ->
            val cid = w.optString("courseId", "").trim()
            val wTitle = w.optString("courseTitle", "").trim()
            if (cid.isNotEmpty() && !mergedCoursesById.containsKey(cid)) {
                val cObj = JSONObject().apply {
                    put("id", cid)
                    if (wTitle.isNotEmpty()) put("title", wTitle)
                }
                mergedCoursesById[cid] = cObj
            }
        }

        val finalCoursesArr = JSONArray()
        mergedCoursesById.values.forEach { finalCoursesArr.put(it) }
        result.put("courses", finalCoursesArr)

        val finalWordsArr = JSONArray()
        val finalFlaggedIds = JSONArray()
        var knowCount = 0
        var confCount = 0
        var dontKnowCount = 0
        var unratedCount = 0
        var quizCompletedWords = 0
        var quizTotalScoreWords = 0

        mergedWordsById.values.forEach { w ->
            finalWordsArr.put(w)
            if (w.optBoolean("isReported", false)) {
                finalFlaggedIds.put(w.optString("id"))
            }
            when (w.optString("status", "unrated").lowercase(Locale.US)) {
                "know" -> knowCount++
                "confusion", "review" -> confCount++
                "dont_know" -> dontKnowCount++
                else -> unratedCount++
            }
            val qc = w.optInt("quizCorrectCount", 0)
            val lqs = w.optString("lastQuizStatus", "not_studied")
            if (qc > 0 || (lqs.isNotBlank() && lqs != "not_studied")) {
                quizCompletedWords++
            }
            quizTotalScoreWords += qc
        }
        result.put("words", finalWordsArr)
        result.put("flaggedWordIds", finalFlaggedIds)

        // 2. Merge archived_word_progress (ID-only, without word/normalizedWord text)
        val mergedArchived = linkedMapOf<String, JSONObject>()
        fun toIdOnlyArchived(src: JSONObject): JSONObject = JSONObject().apply {
            put("id", src.optString("id", "").trim())
            put("originalId", src.optString("originalId", "").trim())
            put("courseId", src.optString("courseId", "").trim())
            put("status", src.optString("status", "unrated").ifBlank { "unrated" })
            put("timesReviewed", src.optInt("timesReviewed", 0))
            put("lastReviewedAt", src.optLong("lastReviewedAt", 0L))
            put("isReported", src.optBoolean("isReported", false))
            put("reportReason", src.optString("reportReason", ""))
            put("lastQuizStatus", src.optString("lastQuizStatus", "not_studied").ifBlank { "not_studied" })
            put("quizCorrectCount", src.optInt("quizCorrectCount", 0))
            put("quizIncorrectCount", src.optInt("quizIncorrectCount", 0))
            put("archivedAt", src.optLong("archivedAt", 0L))
        }
        fun ingestArchived(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                val id = a.optString("id", "").trim()
                if (id.isEmpty()) continue
                val cid = a.optString("courseId", "").trim()
                val archTs = maxOf(a.optLong("archivedAt", 0L), a.optLong("lastReviewedAt", 0L))
                if (isRemote && DeletedProgressTombstones.isCourseTombstoned(mergedTombstones, cid, "", maxOf(remoteTs, archTs))) {
                    continue
                }
                val existing = mergedArchived[id]
                if (existing == null) {
                    mergedArchived[id] = toIdOnlyArchived(a)
                } else {
                    val winner = pickHigherWordRecord(existing, a, preferSecondOnTie = !isRemote)
                    mergedArchived[id] = toIdOnlyArchived(winner)
                }
            }
        }
        ingestArchived(remoteRoot.optJSONArray("archived_word_progress"), isRemote = true)
        ingestArchived(localRoot.optJSONArray("archived_word_progress"), isRemote = false)
        val finalArchivedArr = JSONArray()
        mergedArchived.values.forEach { finalArchivedArr.put(it) }
        result.put("archived_word_progress", finalArchivedArr)

        // 3. Merge examAttempts (respecting examCourse tombstones)
        val mergedAttempts = linkedMapOf<String, JSONObject>()
        fun ingestAttempts(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                val ecId = obj.optString("examCourseId", "").trim()
                val attTs = obj.optLong("attemptedAt", 0L)
                if (isRemote && ecId.isNotEmpty() &&
                    DeletedProgressTombstones.isExamCourseTombstoned(mergedTombstones, ecId, maxOf(remoteTs, attTs))
                ) {
                    continue
                }
                val ex = mergedAttempts[id]
                val ans = obj.optInt("answeredCount", 0)
                val exAns = ex?.optInt("answeredCount", 0) ?: -1
                val exTs = ex?.optLong("attemptedAt", 0L) ?: 0L
                if (ex == null || ans > exAns || (ans == exAns && attTs >= exTs)) {
                    mergedAttempts[id] = JSONObject(obj.toString())
                }
            }
        }
        ingestAttempts(remoteRoot.optJSONArray("examAttempts"), isRemote = true)
        ingestAttempts(localRoot.optJSONArray("examAttempts"), isRemote = false)
        val finalAttemptsArr = JSONArray()
        mergedAttempts.values.forEach { finalAttemptsArr.put(it) }
        result.put("examAttempts", finalAttemptsArr)

        // 4. Merge examEnrollments
        val mergedEnrollments = linkedMapOf<String, JSONObject>()
        fun ingestEnrollments(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty() || !obj.optBoolean("isEnrolled", true)) continue
                if (isRemote && DeletedProgressTombstones.isExamCourseTombstoned(mergedTombstones, id, remoteTs)) {
                    continue
                }
                mergedEnrollments[id] = JSONObject(obj.toString())
            }
        }
        ingestEnrollments(remoteRoot.optJSONArray("examEnrollments"), isRemote = true)
        ingestEnrollments(localRoot.optJSONArray("examEnrollments"), isRemote = false)
        val finalEnrollArr = JSONArray()
        mergedEnrollments.values.forEach { finalEnrollArr.put(it) }
        result.put("examEnrollments", finalEnrollArr)

        // 4b. Merge examQuestionFlags by updatedAt (never drop newer tags from either side)
        val mergedFlags = JSONObject()
        fun ingestFlags(obj: JSONObject?) {
            if (obj == null) return
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val incoming = obj.optJSONObject(key) ?: continue
                val existing = mergedFlags.optJSONObject(key)
                if (existing == null || incoming.optLong("updatedAt", 0L) >= existing.optLong("updatedAt", 0L)) {
                    mergedFlags.put(key, JSONObject(incoming.toString()))
                }
            }
        }
        ingestFlags(remoteRoot.optJSONObject("examQuestionFlags"))
        ingestFlags(localRoot.optJSONObject("examQuestionFlags"))
        result.put("examQuestionFlags", mergedFlags)

        // 5. Merge progress & statistics conservatively (preserve highest streak & cumulative scores)
        val localProg = localRoot.optJSONObject("progress")
        val remoteProg = remoteRoot.optJSONObject("progress")
        val mergedProg = JSONObject().apply {
            put("userId", localProg?.optString("userId", "")?.ifBlank { null } ?: remoteProg?.optString("userId", "1235") ?: "1235")
            put("totalWords", mergedWordsById.size)
            put("knowCount", knowCount)
            put("confusionCount", confCount)
            put("dontKnowCount", dontKnowCount)
            put("unratedCount", unratedCount)
            put("streakDays", maxOf(localProg?.optInt("streakDays", 1) ?: 1, remoteProg?.optInt("streakDays", 1) ?: 1))
            put(
                "quizCompleted",
                maxOf(
                    quizCompletedWords,
                    localProg?.optInt("quizCompleted", 0) ?: 0,
                    remoteProg?.optInt("quizCompleted", 0) ?: 0
                )
            )
            put(
                "quizTotalScore",
                maxOf(
                    quizTotalScoreWords,
                    localProg?.optInt("quizTotalScore", 0) ?: 0,
                    remoteProg?.optInt("quizTotalScore", 0) ?: 0
                )
            )
        }
        result.put("progress", mergedProg)
        result.put("statistics", JSONObject().apply {
            put("totalWords", mergedWordsById.size)
            put("totalCourses", mergedCoursesById.size)
            put("knowCount", knowCount)
            put("confusionCount", confCount)
            put("dontKnowCount", dontKnowCount)
            put("unratedCount", unratedCount)
        })
        result.put("deletedTombstones", mergedTombstones)

        return result.toString(2)
    }

    /**
     * Merges `question_bank_progress.json` monotonically, keeping higher progress per question `id`
     * (without proprietary prompt/question text) while honoring bank delete-progress tombstones.
     */
    fun mergeQbProgressJson(
        localJson: String,
        remoteJson: String?,
        mergedTombstones: JSONObject
    ): String {
        if (remoteJson.isNullOrBlank()) return localJson
        val localRoot = runCatching { JSONObject(localJson) }.getOrNull() ?: return remoteJson
        val remoteRoot = runCatching { JSONObject(remoteJson) }.getOrNull() ?: return localJson

        val remoteTs = remoteRoot.optLong("timestamp", 0L)
        val localTs = localRoot.optLong("timestamp", System.currentTimeMillis())

        val mergedMap = linkedMapOf<String, JSONObject>()
        fun toIdOnlyQbRecord(src: JSONObject): JSONObject = JSONObject().apply {
            put("id", src.optString("id", "").trim())
            put("status", src.optString("status", "unrated").ifBlank { "unrated" })
            put("timesAnswered", src.optInt("timesAnswered", 0))
            put("lastAnsweredAt", src.optLong("lastAnsweredAt", 0L))
            put("bankName", src.optString("bankName", ""))
        }
        fun ingest(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                val st = obj.optString("status", "unrated")
                val times = obj.optInt("timesAnswered", 0)
                if ((st.equals("unrated", true) || st.isBlank()) && times <= 0) continue
                val bankName = obj.optString("bankName", "").trim()
                val itemTs = obj.optLong("lastAnsweredAt", 0L)
                if (isRemote && bankName.isNotEmpty() &&
                    DeletedProgressTombstones.isBankTombstoned(mergedTombstones, bankName, itemTs, remoteTs)
                ) {
                    continue
                }
                val ex = mergedMap[id]
                if (ex == null) {
                    mergedMap[id] = toIdOnlyQbRecord(obj)
                } else {
                    val exScore = qbProgressScore(ex.optString("status", "unrated"), ex.optInt("timesAnswered", 0), ex.optLong("lastAnsweredAt", 0L))
                    val inScore = qbProgressScore(st, times, itemTs)
                    val winner = if (inScore > exScore || (inScore == exScore && !isRemote)) {
                        toIdOnlyQbRecord(obj)
                    } else {
                        toIdOnlyQbRecord(ex)
                    }
                    fillBlankField(winner, ex, "bankName")
                    fillBlankField(winner, obj, "bankName")
                    mergedMap[id] = winner
                }
            }
        }

        ingest(remoteRoot.optJSONArray("progress"), isRemote = true)
        ingest(localRoot.optJSONArray("progress"), isRemote = false)

        val outArr = JSONArray()
        mergedMap.values.forEach { outArr.put(it) }

        return JSONObject().apply {
            put("type", "qb_progress_backup")
            put("version", "2.0-id-only")
            put("timestamp", maxOf(localTs, remoteTs, System.currentTimeMillis()))
            put("count", outArr.length())
            put("progress", outArr)
            put("deletedTombstones", mergedTombstones)
        }.toString(2)
    }

    /**
     * Merges `articles_and_settings.json` monotonically, respecting `deletedArticleTitles` tombstones.
     */
    fun mergeArticlesAndSettingsJson(localJson: String, remoteJson: String?): String {
        if (remoteJson.isNullOrBlank()) return localJson
        val localRoot = runCatching { JSONObject(localJson) }.getOrNull() ?: return remoteJson
        val remoteRoot = runCatching { JSONObject(remoteJson) }.getOrNull() ?: return localJson

        val deletedByNorm = linkedMapOf<String, JSONObject>()
        fun ingestDeleted(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val norm = obj.optString("normalizedTitle", "").trim().lowercase(Locale.US)
                if (norm.isNotEmpty()) {
                    val existing = deletedByNorm[norm]
                    if (existing == null || obj.optLong("deletedAt", 0L) >= existing.optLong("deletedAt", 0L)) {
                        deletedByNorm[norm] = JSONObject(obj.toString())
                    }
                }
            }
        }
        ingestDeleted(remoteRoot.optJSONArray("deletedArticleTitles"))
        ingestDeleted(localRoot.optJSONArray("deletedArticleTitles"))

        val articlesById = linkedMapOf<String, JSONObject>()
        fun ingestArticles(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val title = obj.optString("title", "").trim()
                val sourceUrl = obj.optString("sourceUrl", "").trim()
                if (id.isEmpty() || id.startsWith("cat_art_") || sourceUrl.startsWith("catalog:")) continue
                val normTitle = title.lowercase(Locale.US)
                if (isRemote && normTitle.isNotEmpty() && deletedByNorm.containsKey(normTitle)) {
                    val delTs = deletedByNorm[normTitle]?.optLong("deletedAt", 0L) ?: 0L
                    if (delTs >= obj.optLong("createdAt", 0L)) continue
                }
                val ex = articlesById[id]
                if (ex == null || obj.optString("content", "").length >= ex.optString("content", "").length) {
                    articlesById[id] = JSONObject(obj.toString())
                }
            }
        }
        ingestArticles(remoteRoot.optJSONArray("articles"), isRemote = true)
        ingestArticles(localRoot.optJSONArray("articles"), isRemote = false)

        val groupsById = linkedMapOf<String, JSONObject>()
        fun ingestGroups(arr: JSONArray?, isRemote: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                val ex = groupsById[id]
                if (ex == null || obj.optLong("updatedAt", 0L) > ex.optLong("updatedAt", 0L) ||
                    (obj.optLong("updatedAt", 0L) == ex.optLong("updatedAt", 0L) && !isRemote)
                ) {
                    groupsById[id] = JSONObject(obj.toString())
                }
            }
        }
        ingestGroups(remoteRoot.optJSONArray("articleBookGroups"), isRemote = true)
        ingestGroups(localRoot.optJSONArray("articleBookGroups"), isRemote = false)

        val result = JSONObject(localRoot.toString())
        result.put("timestamp", maxOf(localRoot.optLong("timestamp", 0L), remoteRoot.optLong("timestamp", 0L), System.currentTimeMillis()))
        result.put("articles", JSONArray().apply { articlesById.values.forEach { put(it) } })
        result.put("articleBookGroups", JSONArray().apply { groupsById.values.forEach { put(it) } })
        result.put("deletedArticleTitles", JSONArray().apply { deletedByNorm.values.forEach { put(it) } })
        return result.toString(2)
    }

    /**
     * Merges `books_annotations.json` monotonically (max reading page + union bookmarks/highlights/notes).
     */
    fun mergeBooksAnnotationsJson(localJson: String, remoteJson: String?): String {
        if (remoteJson.isNullOrBlank()) return localJson
        val localRoot = runCatching { JSONObject(localJson) }.getOrNull() ?: return remoteJson
        val remoteRoot = runCatching { JSONObject(remoteJson) }.getOrNull() ?: return localJson

        val booksById = linkedMapOf<String, JSONObject>()
        fun ingestBooks(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                val id = b.optString("id", "").trim()
                if (id.isEmpty()) continue
                val ex = booksById[id]
                if (ex == null) {
                    booksById[id] = JSONObject(b.toString())
                } else {
                    val copy = JSONObject(b.toString())
                    if (ex.optInt("lastReadPage", 1) > copy.optInt("lastReadPage", 1)) {
                        copy.put("lastReadPage", ex.optInt("lastReadPage", 1))
                    }
                    if (ex.optLong("lastOpenedAt", 0L) > copy.optLong("lastOpenedAt", 0L)) {
                        copy.put("lastOpenedAt", ex.optLong("lastOpenedAt", 0L))
                    }
                    booksById[id] = copy
                }
            }
        }
        ingestBooks(remoteRoot.optJSONArray("books"))
        ingestBooks(localRoot.optJSONArray("books"))

        fun mergeByIdArray(localArr: JSONArray?, remoteArr: JSONArray?, preferNewerKey: String? = null): JSONArray {
            val map = linkedMapOf<String, JSONObject>()
            fun putAll(arr: JSONArray?) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    val ex = map[id]
                    if (ex == null) {
                        map[id] = JSONObject(obj.toString())
                    } else if (preferNewerKey != null && obj.optLong(preferNewerKey, 0L) >= ex.optLong(preferNewerKey, 0L)) {
                        map[id] = JSONObject(obj.toString())
                    }
                }
            }
            putAll(remoteArr)
            putAll(localArr)
            return JSONArray().apply { map.values.forEach { put(it) } }
        }

        val result = JSONObject(localRoot.toString())
        result.put("timestamp", maxOf(localRoot.optLong("timestamp", 0L), remoteRoot.optLong("timestamp", 0L), System.currentTimeMillis()))
        result.put("books", JSONArray().apply { booksById.values.forEach { put(it) } })
        result.put("bookmarks", mergeByIdArray(localRoot.optJSONArray("bookmarks"), remoteRoot.optJSONArray("bookmarks")))
        result.put("highlights", mergeByIdArray(localRoot.optJSONArray("highlights"), remoteRoot.optJSONArray("highlights")))
        result.put("notes", mergeByIdArray(localRoot.optJSONArray("notes"), remoteRoot.optJSONArray("notes"), "updatedAt"))
        return result.toString(2)
    }

    /**
     * Merges two full single-file unified backups (used by Manual Export & local/SAF backups)
     * monotonically across every domain so an existing richer backup is never wiped.
     */
    fun mergeFullUnifiedBackupJson(
        localJson: String,
        existingJson: String?,
        mergedTombstones: JSONObject
    ): String {
        if (existingJson.isNullOrBlank()) return localJson
        val step1 = mergeCourseProgressJson(localJson, existingJson, mergedTombstones)
        val mergedQb = JSONObject(mergeQbProgressJson(
            JSONObject(localJson).apply { put("progress", JSONObject(localJson).optJSONArray("qbProgress") ?: JSONArray()) }.toString(),
            JSONObject(existingJson).apply { put("progress", JSONObject(existingJson).optJSONArray("qbProgress") ?: JSONArray()) }.toString(),
            mergedTombstones
        ))
        val mergedArticles = JSONObject(mergeArticlesAndSettingsJson(localJson, existingJson))
        val mergedBooks = JSONObject(mergeBooksAnnotationsJson(localJson, existingJson))

        val out = JSONObject(step1)
        out.put("type", "memorizer_full_backup")
        out.put("version", "4.0-id-only")
        out.put("articles", mergedArticles.optJSONArray("articles") ?: JSONArray())
        out.put("articleBookGroups", mergedArticles.optJSONArray("articleBookGroups") ?: JSONArray())
        out.put("deletedArticleTitles", mergedArticles.optJSONArray("deletedArticleTitles") ?: JSONArray())
        out.put("qbProgress", mergedQb.optJSONArray("progress") ?: JSONArray())
        // Anti-piracy: never store full Question Bank questions/options/answers/explanations in backup
        out.remove("questionBank")

        val localRoot = runCatching { JSONObject(localJson) }.getOrNull()
        val existRoot = runCatching { JSONObject(existingJson) }.getOrNull()
        out.put("books", mergedBooks.optJSONArray("books") ?: JSONArray())
        out.put("bookmarks", mergedBooks.optJSONArray("bookmarks") ?: JSONArray())
        out.put("highlights", mergedBooks.optJSONArray("highlights") ?: JSONArray())
        out.put("notes", mergedBooks.optJSONArray("notes") ?: JSONArray())
        if (localRoot?.has("readerPreferences") == true) {
            out.put("readerPreferences", localRoot.optJSONObject("readerPreferences"))
        } else if (existRoot?.has("readerPreferences") == true) {
            out.put("readerPreferences", existRoot.optJSONObject("readerPreferences"))
        }
        return out.toString(2)
    }

    private fun remCourseWordsFallback(root: JSONObject): JSONArray? =
        root.optJSONArray("words") ?: root.optJSONArray("vocabulary")

    private fun locCourseWordsFallback(root: JSONObject): JSONArray? =
        root.optJSONArray("words") ?: root.optJSONArray("vocabulary")

    private fun pickHigherWordRecord(first: JSONObject, second: JSONObject, preferSecondOnTie: Boolean): JSONObject {
        val s1 = wordProgressScore(
            first.optString("status", "unrated"),
            first.optInt("timesReviewed", 0),
            first.optInt("quizCorrectCount", 0),
            first.optInt("quizIncorrectCount", 0),
            first.optString("lastQuizStatus", null)
        )
        val s2 = wordProgressScore(
            second.optString("status", "unrated"),
            second.optInt("timesReviewed", 0),
            second.optInt("quizCorrectCount", 0),
            second.optInt("quizIncorrectCount", 0),
            second.optString("lastQuizStatus", null)
        )
        val pickSecond = when {
            s2 > s1 -> true
            s1 > s2 -> false
            else -> {
                val ts1 = first.optLong("lastReviewedAt", 0L)
                val ts2 = second.optLong("lastReviewedAt", 0L)
                when {
                    ts2 > ts1 -> true
                    ts1 > ts2 -> false
                    else -> preferSecondOnTie
                }
            }
        }
        return JSONObject((if (pickSecond) second else first).toString())
    }

    private fun fillBlankField(target: JSONObject, source: JSONObject, key: String) {
        if (target.optString(key, "").isBlank()) {
            val v = source.optString(key, "").trim()
            if (v.isNotEmpty()) target.put(key, v)
        }
    }
}
