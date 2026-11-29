package com.example

import com.example.data.firebase.AdminCatalogParser
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityState
import com.example.data.firebase.CatalogLinkMetadata
import com.example.data.firebase.RemoteExamControlItem
import com.example.data.firebase.RemoteExamCourseItem
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.parser.ExamExcelParser
import com.example.data.parser.FileParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogAutoSyncParserTest {

    @Test
    fun parseCatalogItemExtractsHashRevisionIsoTimestampAndParsedJson() {
        val data = mapOf(
            "type" to "course",
            "title" to "IELTS Core",
            "subtitle" to "Updated Edition",
            "driveUrl" to "https://docs.google.com/spreadsheets/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/edit",
            "contentHash" to "abc123sha",
            "revision" to 4L,
            "driveModifiedTime" to "2026-11-29T09:15:30.000Z",
            "updatedAt" to "2026-11-29T09:16:00.000Z",
            "parsedJson" to mapOf(
                "words" to listOf(
                    mapOf("id" to "1", "word" to "Lucid", "meaning" to "Clear")
                )
            ),
            "isActive" to true
        )

        val item = AdminCatalogParser.parseCatalogItem("cat_ielts", data)
        assertNotNull(item)
        assertEquals("course", item?.type)
        assertEquals("IELTS Core", item?.title)
        assertEquals("abc123sha", item?.contentHash)
        assertEquals(4L, item?.revision)
        assertEquals("2026-11-29T09:15:30.000Z", item?.driveModifiedTime)
        assertTrue((item?.updatedAt ?: 0L) > 0L)
        assertTrue(item?.hasInlinePayload() == true)
        assertTrue(item?.parsedJson?.contains("Lucid") == true)

        val edited = item!!.copy(revision = 5L)
        assertNotEquals(item.syncFingerprint(), edited.syncFingerprint())

        val driveEdited = item.copy(driveModifiedTime = "2026-11-29T09:20:00.000Z")
        assertNotEquals(item.syncFingerprint(), driveEdited.syncFingerprint())
    }

    @Test
    fun parseExamCourseItemDetectsFingerprintChangesOnPayloadOrRevisionEdit() {
        val item = AdminCatalogParser.parseExamCourseItem(
            "exam_bcs_47",
            mapOf(
                "title" to "47th BCS Batch",
                "courseId" to "bcs47",
                "driveUrl" to "https://drive.google.com/file/d/9XyZaBcDeFgHiJkLmNoPqRsTu/view",
                "revision" to 2,
                "contentHash" to "hash_v2",
                "isActive" to true,
                "exams" to listOf(
                    mapOf("examTitle" to "Model Test 1", "runningDate" to "2026-12-01")
                )
            )
        )
        assertNotNull(item)
        assertEquals("bcs47", item?.excelCourseId)
        assertEquals(2L, item?.revision)
        assertTrue(item?.hasInlinePayload() == true)

        val updatedPayload = item!!.copy(parsedJson = """{"exams":[{"examTitle":"Model Test 1 Updated"}]}""")
        assertNotEquals(item.syncFingerprint(), updatedPayload.syncFingerprint())
    }

    @Test
    fun filterAndPatchVisibleExamsAppliesLiveTitleScheduleAndHidesInactive() {
        val visibleCourse = ExamCourseEntity(id = "exam_course_bcs", title = "BCS Batch")
        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasExamCatalogLoaded = true,
            hasExamControlsLoaded = true,
            examCourseCatalog = listOf(RemoteExamCourseItem(id = "exam_course_bcs", title = "BCS Batch", isActive = true)),
            examControls = listOf(
                RemoteExamControlItem(
                    id = "ctrl_ex1",
                    examId = "ex1",
                    courseId = "exam_course_bcs",
                    title = "Model Test 01 (Revised)",
                    isActive = true,
                    examDate = "2026-12-02",
                    status = "Running",
                    durationMinutes = 45
                ),
                RemoteExamControlItem(
                    id = "ctrl_ex2",
                    examId = "ex2",
                    courseId = "exam_course_bcs",
                    title = "Model Test 02",
                    isActive = false
                )
            )
        )

        val localExams = listOf(
            ExamEntity(id = "ex1", title = "Model Test 01", courseId = "exam_course_bcs", examDate = "2026-11-30", durationMinutes = 30),
            ExamEntity(id = "ex2", title = "Model Test 02", courseId = "exam_course_bcs", examDate = "2026-12-05", durationMinutes = 30)
        )

        val patched = AdminVisibilityFilter.filterAndPatchVisibleExams(
            localExams = localExams,
            visibleExamCourses = listOf(visibleCourse),
            state = state
        )

        assertEquals(1, patched.size)
        assertEquals("Model Test 01 (Revised)", patched[0].title)
        assertEquals("2026-12-02", patched[0].examDate)
        assertEquals("Running", patched[0].status)
        assertEquals(45, patched[0].durationMinutes)
    }

    @Test
    fun parseFromJsonSupportsStructuredCoursesAndExamsPayload() {
        val json = """
            {
              "courses": [
                {
                  "courseId": "bcs47",
                  "courseTitle": "47th BCS Batch",
                  "description": "Weekly tests"
                }
              ],
              "exams": [
                {
                  "examId": "mt1",
                  "courseId": "bcs47",
                  "examTitle": "Bangla & English Live",
                  "subject": "Mixed",
                  "runningDate": "2026-12-01",
                  "durationMinutes": 25,
                  "marksPerQuestion": 1.0,
                  "negativeMark": 0.25,
                  "syllabus": "Grammar",
                  "questions": [
                    {
                      "id": "q1",
                      "question": "Synonym of Abate?",
                      "opt1": "Lessen",
                      "opt2": "Increase",
                      "opt3": "Extend",
                      "opt4": "Build",
                      "ans": "A",
                      "explanation": "Abate means to become less intense."
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = ExamExcelParser.parseFromJson(json)
        assertEquals(1, result.courses.size)
        assertEquals("exam_course_bcs47", result.courses[0].id)
        assertEquals(1, result.exams.size)
        assertEquals("exam_mt1", result.exams[0].exam.id)
        assertEquals(25, result.exams[0].exam.durationMinutes)
        assertEquals(1, result.exams[0].questions.size)
        assertEquals("Lessen", result.exams[0].questions[0].answer)
    }

    @Test
    fun parseJsonCourseSupportsItemsArrayAndPlaceColumns() {
        val json = """
            {
              "items": [
                {
                  "id": "101",
                  "place1": "Ephemeral",
                  "place1Label": "Word",
                  "place2": "Short-lived",
                  "place2Label": "Meaning",
                  "group": "High Yield"
                }
              ]
            }
        """.trimIndent()

        val words = FileParsers.parseJsonCourse(json, courseId = "c_gre")
        assertEquals(1, words.size)
        assertEquals("101", words[0].id)
        assertEquals("Ephemeral", words[0].word)
        assertEquals("Short-lived", words[0].meaning)
        assertEquals("High Yield", words[0].group)
        assertTrue(words[0].customPlacesJson?.contains("Place 1: Word") == true)
    }

    @Test
    fun matchesExamCourseDoesNotCrossMatchSharedDriveBatches() {
        val sharedDriveId = "1SharedSpreadsheetIdForAllThreeBatches"
        val sharedUrl = "https://docs.google.com/spreadsheets/d/$sharedDriveId/edit"

        val localBcs = ExamCourseEntity(
            id = "exam_course_crs_102",
            title = "BCS Preliminary Preparation",
            sourceUrl = sharedUrl
        )
        val stalePollutedLink = CatalogLinkMetadata(
            catalogId = "exam_course_crs_103",
            driveFileId = sharedDriveId,
            title = "IBA preparation"
        )
        val remoteIba = RemoteExamCourseItem(
            id = "exam_course_crs_103",
            title = "IBA preparation",
            excelCourseId = "crs_103",
            driveFileId = sharedDriveId,
            sourceUrl = sharedUrl
        )
        val remoteBank = RemoteExamCourseItem(
            id = "exam_course_crs_101",
            title = "Bank Job Recruitment Course",
            excelCourseId = "crs_101",
            driveFileId = sharedDriveId,
            sourceUrl = sharedUrl
        )
        val remoteBcsRenamed = RemoteExamCourseItem(
            id = "exam_course_crs_102",
            title = "47th BCS Preliminary Preparation",
            excelCourseId = "crs_102",
            driveFileId = sharedDriveId,
            sourceUrl = sharedUrl
        )

        assertFalse(AdminVisibilityFilter.matchesExamCourse(localBcs, stalePollutedLink, remoteIba))
        assertFalse(AdminVisibilityFilter.matchesExamCourse(localBcs, stalePollutedLink, remoteBank))
        assertTrue(AdminVisibilityFilter.matchesExamCourse(localBcs, stalePollutedLink, remoteBcsRenamed))
    }

    @Test
    fun parseFromJsonDoesNotDoublePrefixExamCourseAndKeepsAllExams() {
        val json = """
            {
              "courses": [
                {
                  "courseId": "exam_course_crs_103",
                  "courseTitle": "IBA preparation"
                }
              ],
              "exams": [
                {
                  "examId": "exam_mba_error_correction_chapter_1",
                  "courseId": "exam_course_crs_103",
                  "examTitle": "MBA error correction Chapter 1"
                },
                {
                  "examId": "exam_mba_error_correction_chapter_2",
                  "courseId": "exam_course_crs_103",
                  "examTitle": "MBA error correction Chapter 2"
                }
              ]
            }
        """.trimIndent()

        val result = ExamExcelParser.parseFromJson(json)
        assertEquals(1, result.courses.size)
        assertEquals("exam_course_crs_103", result.courses[0].id)
        assertEquals(2, result.exams.size)
        assertTrue(result.exams.all { it.exam.courseId == "exam_course_crs_103" })
    }
}
