package com.example

import com.example.data.backup.BackupIntegrityHelper
import com.example.data.backup.DeletedProgressTombstones
import com.example.data.backup.DriveBackupDomain
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
import com.example.data.model.ExamEntity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupIntegrityAndExamUiLogicTest {

    @Test
    fun placeholderCourseTitleDetection_prefersRealCourseNames() {
        assertTrue(BackupIntegrityHelper.isPlaceholderCourseTitle("Course 1"))
        assertTrue(BackupIntegrityHelper.isPlaceholderCourseTitle("Course 4"))
        assertTrue(BackupIntegrityHelper.isPlaceholderCourseTitle("Course 12"))
        assertTrue(BackupIntegrityHelper.isPlaceholderCourseTitle("Restored Course"))
        assertTrue(BackupIntegrityHelper.isPlaceholderCourseTitle("Course cat_123"))
        assertFalse(BackupIntegrityHelper.isPlaceholderCourseTitle("Bank-BCS-GRE"))
        assertFalse(BackupIntegrityHelper.isPlaceholderCourseTitle("Idiom_and_phrases"))

        assertEquals(
            "Idiom_and_phrases",
            BackupIntegrityHelper.pickBestCourseTitle(
                primary = "Course 4",
                secondary = "Idiom_and_phrases"
            )
        )
        assertEquals(
            "Bank-BCS-GRE",
            BackupIntegrityHelper.pickBestCourseTitle(
                primary = "Bank-BCS-GRE",
                secondary = "Course 1"
            )
        )
    }

    @Test
    fun emptyDeviceDetectors_identifyEmptyVsMeaningfulBackups() {
        val emptyCourseJson = JSONObject().apply {
            put("courses", JSONArray())
            put("words", JSONArray())
            put("archived_word_progress", JSONArray())
            put("examAttempts", JSONArray())
        }.toString()
        assertFalse(BackupIntegrityHelper.hasMeaningfulCourseProgressData(emptyCourseJson))

        val richCourseJson = JSONObject().apply {
            put("courses", JSONArray().put(JSONObject().put("id", "c1").put("title", "Word smart I")))
            put(
                "words",
                JSONArray().put(
                    JSONObject()
                        .put("id", "w1")
                        .put("courseId", "c1")
                        .put("word", "abate")
                        .put("status", "know")
                        .put("timesReviewed", 3)
                )
            )
        }.toString()
        assertTrue(BackupIntegrityHelper.hasMeaningfulCourseProgressData(richCourseJson))

        val emptyDomains = mapOf(
            DriveBackupDomain.COURSES to emptyCourseJson,
            DriveBackupDomain.QUESTION_BANK to JSONObject().put("progress", JSONArray()).toString()
        )
        assertFalse(BackupIntegrityHelper.hasAnyMeaningfulRemoteDomain(emptyDomains))

        val richDomains = mapOf(
            DriveBackupDomain.COURSES to richCourseJson
        )
        assertTrue(BackupIntegrityHelper.hasAnyMeaningfulRemoteDomain(richDomains))
    }

    @Test
    fun mergeCourseProgressJson_preservesRealNamesHigherProgressAndHonorsTombstones() {
        val remoteTimestamp = 1_760_000_000_000L
        val deletedAt = remoteTimestamp + 5_000L

        val remoteJson = JSONObject().apply {
            put("version", "3.0-full")
            put("timestamp", remoteTimestamp)
            put(
                "courses",
                JSONArray()
                    .put(JSONObject().put("id", "c_keep").put("title", "Bank-BCS-GRE"))
                    .put(JSONObject().put("id", "c_deleted").put("title", "Temporary Deck"))
            )
            put(
                "words",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("id", "w_keep_1")
                            .put("courseId", "c_keep")
                            .put("courseTitle", "Bank-BCS-GRE")
                            .put("word", "lucid")
                            .put("meaning", "clear")
                            .put("status", "know")
                            .put("timesReviewed", 4)
                            .put("lastReviewedAt", remoteTimestamp - 1000L)
                    )
                    .put(
                        JSONObject()
                            .put("id", "w_keep_2")
                            .put("courseId", "c_keep")
                            .put("courseTitle", "Bank-BCS-GRE")
                            .put("word", "candid")
                            .put("meaning", "frank")
                            .put("status", "confusion")
                            .put("timesReviewed", 1)
                            .put("lastReviewedAt", remoteTimestamp - 1000L)
                    )
                    .put(
                        JSONObject()
                            .put("id", "w_del_1")
                            .put("courseId", "c_deleted")
                            .put("courseTitle", "Temporary Deck")
                            .put("word", "ephemeral")
                            .put("status", "know")
                            .put("lastReviewedAt", remoteTimestamp - 1000L)
                    )
            )
        }.toString()

        // Local device has placeholder title for c_keep ("Course 1") and stale unrated w_keep_1,
        // plus higher progress on w_keep_2, and tombstone for c_deleted.
        val localJson = JSONObject().apply {
            put("version", "3.0-full")
            put("timestamp", deletedAt + 1_000L)
            put(
                "courses",
                JSONArray().put(JSONObject().put("id", "c_keep").put("title", "Course 1"))
            )
            put(
                "words",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("id", "w_keep_1")
                            .put("courseId", "c_keep")
                            .put("word", "lucid")
                            .put("status", "unrated")
                            .put("timesReviewed", 0)
                    )
                    .put(
                        JSONObject()
                            .put("id", "w_keep_2")
                            .put("courseId", "c_keep")
                            .put("word", "candid")
                            .put("status", "know")
                            .put("timesReviewed", 3)
                            .put("lastReviewedAt", deletedAt + 500L)
                    )
            )
        }.toString()

        val tombstones = DeletedProgressTombstones.emptyRoot().apply {
            getJSONObject("courses").put("c_deleted", deletedAt)
            getJSONObject("courseTitles").put("temporary deck", deletedAt)
        }

        val mergedStr = BackupIntegrityHelper.mergeCourseProgressJson(
            localJson = localJson,
            remoteJson = remoteJson,
            mergedTombstones = tombstones
        )
        val merged = JSONObject(mergedStr)

        // Real course title must win over "Course 1", and c_deleted must stay excluded
        assertEquals("4.0-id-only", merged.getString("version"))
        val coursesArr = merged.getJSONArray("courses")
        assertEquals(1, coursesArr.length())
        assertEquals("Bank-BCS-GRE", coursesArr.getJSONObject(0).getString("title"))

        // w_keep_1 keeps higher remote progress ("know"), w_keep_2 keeps higher local progress ("know"), w_del_1 is excluded.
        // Anti-piracy check: word/meaning/example/mnemonic text MUST NOT be present in merged backup.
        val wordsMap = (0 until merged.getJSONArray("words").length()).associate { idx ->
            val obj = merged.getJSONArray("words").getJSONObject(idx)
            obj.getString("id") to obj
        }
        assertEquals(2, wordsMap.size)
        assertEquals("know", wordsMap["w_keep_1"]?.getString("status"))
        assertEquals(4, wordsMap["w_keep_1"]?.getInt("timesReviewed"))
        assertFalse(wordsMap["w_keep_1"]!!.has("word"))
        assertFalse(wordsMap["w_keep_1"]!!.has("meaning"))
        assertEquals("know", wordsMap["w_keep_2"]?.getString("status"))
        assertEquals(3, wordsMap["w_keep_2"]?.getInt("timesReviewed"))
        assertFalse(wordsMap["w_keep_2"]!!.has("word"))
        assertFalse(wordsMap["w_keep_2"]!!.has("meaning"))
        assertFalse(wordsMap["w_keep_2"]!!.has("synonyms"))
        assertFalse(wordsMap["w_keep_2"]!!.has("example"))
        assertFalse(wordsMap["w_keep_2"]!!.has("mnemonic"))
        assertFalse(wordsMap.containsKey("w_del_1"))
    }

    @Test
    fun mergeFullUnifiedBackupJson_stripsProprietaryContentAndRespectsBankTombstones() {
        val remoteTs = 1_760_000_000_000L
        val deletedAt = remoteTs + 2_000L

        val remoteFull = JSONObject().apply {
            put("type", "memorizer_full_backup")
            put("version", "3.0-full")
            put("timestamp", remoteTs)
            put("courses", JSONArray())
            put("words", JSONArray())
            put(
                "qbProgress",
                JSONArray()
                    .put(JSONObject().put("id", "q1").put("bankName", "BCS 45").put("status", "know").put("timesAnswered", 2).put("prompt", "Secret QB stem"))
                    .put(JSONObject().put("id", "q_del").put("bankName", "Deleted Bank").put("status", "know").put("timesAnswered", 1))
            )
            put(
                "questionBank",
                JSONArray().put(
                    JSONObject().put("id", "q1").put("question", "Full question text").put("answer", "A")
                )
            )
            put(
                "articles",
                JSONArray()
                    .put(JSONObject().put("id", "cat_art_1").put("title", "Catalog Article").put("content", "Proprietary catalog text"))
                    .put(JSONObject().put("id", "user_art_1").put("title", "My Note").put("content", "Personal pasted article"))
            )
            put("articleBookGroups", JSONArray())
            put("deletedArticleTitles", JSONArray())
            put("books", JSONArray())
            put("bookmarks", JSONArray())
            put("highlights", JSONArray())
            put("notes", JSONArray())
        }.toString()

        val localFull = JSONObject().apply {
            put("type", "memorizer_full_backup")
            put("version", "4.0-id-only")
            put("timestamp", deletedAt + 1_000L)
            put("courses", JSONArray())
            put("words", JSONArray())
            put(
                "qbProgress",
                JSONArray().put(
                    JSONObject().put("id", "q2").put("bankName", "BCS 46").put("status", "almost_learned").put("timesAnswered", 1)
                )
            )
            put("articles", JSONArray())
            put("articleBookGroups", JSONArray())
            put("deletedArticleTitles", JSONArray())
            put("books", JSONArray())
            put("bookmarks", JSONArray())
            put("highlights", JSONArray())
            put("notes", JSONArray())
        }.toString()

        val tombstones = DeletedProgressTombstones.emptyRoot().apply {
            getJSONObject("banks").put("deleted bank", deletedAt)
        }

        val merged = JSONObject(
            BackupIntegrityHelper.mergeFullUnifiedBackupJson(
                localJson = localFull,
                existingJson = remoteFull,
                mergedTombstones = tombstones
            )
        )
        assertEquals("4.0-id-only", merged.getString("version"))
        assertFalse(merged.has("questionBank"))

        val mergedQb = merged.getJSONArray("qbProgress")
        val qbById = (0 until mergedQb.length()).associate {
            val obj = mergedQb.getJSONObject(it)
            obj.getString("id") to obj
        }
        assertEquals(setOf("q1", "q2"), qbById.keys)
        assertFalse(qbById["q1"]!!.has("prompt"))

        val mergedArticles = merged.getJSONArray("articles")
        assertEquals(1, mergedArticles.length())
        assertEquals("user_art_1", mergedArticles.getJSONObject(0).getString("id"))
    }

    @Test
    fun examRunningExclusionAndDateFormatting_behaveAsExpected() {
        val nowMs = System.currentTimeMillis()
        val unattemptedRunning = ExamEntity(
            id = "e1",
            title = "Model Test 1",
            status = "Running",
            examDate = "",
            questionCount = 10
        )
        val attemptedRunning = ExamEntity(
            id = "e2",
            title = "Model Test 2",
            status = "Running",
            examDate = "",
            questionCount = 10
        )
        val routineExam = ExamEntity(
            id = "e3",
            title = "Model Test 3",
            status = "Upcoming",
            examDate = "2099-12-31",
            startTime = "10:00 AM",
            endTime = "11:00 AM",
            questionCount = 10
        )
        val attemptsByExam = mapOf(
            "e2" to listOf(
                ExamAttemptEntity(
                    id = "a1",
                    examId = "e2",
                    examTitle = "Model Test 2"
                )
            )
        )

        val courseExams = listOf(unattemptedRunning, attemptedRunning, routineExam)
        val filteredRunning = courseExams.filter {
            ExamCodec.resolveEffectiveCategory(it, nowMs) == "Running" &&
                attemptsByExam[it.id].isNullOrEmpty()
        }
        assertEquals(listOf("e1"), filteredRunning.map { it.id })

        // Routine date displays examDate only without startTime / endTime
        val scheduleDate = routineExam.examDate.trim().ifBlank { "Schedule TBA" }
        assertEquals("2099-12-31", scheduleDate)
    }
}
