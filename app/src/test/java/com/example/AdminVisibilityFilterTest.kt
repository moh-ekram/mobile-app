package com.example

import com.example.data.firebase.AdminCatalogParser
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityState
import com.example.data.firebase.CatalogLinkMetadata
import com.example.data.firebase.RemoteCatalogItem
import com.example.data.firebase.RemoteExamControlItem
import com.example.data.firebase.RemoteExamCourseItem
import com.example.data.model.ArticleEntity
import com.example.data.model.BookEntity
import com.example.data.model.CourseEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.VocabularyWordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminVisibilityFilterTest {

    @Test
    fun unauthenticatedStateHidesAllContentEverywhere() {
        val state = AdminVisibilityState(
            isAuthenticated = false,
            hasContentCatalogLoaded = true,
            hasExamCatalogLoaded = true,
            contentCatalog = listOf(
                RemoteCatalogItem(id = "c1", type = "course", title = "GRE Words", isActive = true),
                RemoteCatalogItem(id = "q1", type = "qb", title = "BCS QB", isActive = true),
                RemoteCatalogItem(id = "b1", type = "book", title = "Grammar Book", isActive = true),
                RemoteCatalogItem(id = "a1", type = "article", title = "Editorial", isActive = true)
            ),
            examCourseCatalog = listOf(
                RemoteExamCourseItem(id = "ec1", title = "BCS Batch", isActive = true)
            )
        )

        val courses = listOf(CourseEntity(id = "c1", title = "GRE Words"))
        val words = listOf(VocabularyWordEntity(id = "w1", word = "abate", meaning = "reduce", courseId = "c1"))
        val questions = listOf(QuestionBankEntity(id = "q1", question = "Q?", opt1 = "A", opt2 = "B", opt3 = "C", opt4 = "D", answer = "A", bankName = "BCS QB"))
        val books = listOf(BookEntity(id = "b1", title = "Grammar Book"))
        val articles = listOf(ArticleEntity(id = "a1", title = "Editorial", content = "Text"))
        val examCourses = listOf(ExamCourseEntity(id = "ec1", title = "BCS Batch"))
        val exams = listOf(ExamEntity(id = "ex1", title = "Model 1", courseId = "ec1"))

        assertTrue(AdminVisibilityFilter.filterVisibleCourses(courses, state, fallbackAllowedCourseIds = setOf("c1")).isEmpty())
        assertTrue(AdminVisibilityFilter.filterVisibleWords(words, emptyList()).isEmpty())
        assertTrue(AdminVisibilityFilter.filterVisibleQuestions(questions, state, fallbackAllowedBankNames = setOf("BCS QB")).isEmpty())
        assertTrue(AdminVisibilityFilter.filterVisibleBooks(books, state, fallbackAllowedBookIds = setOf("b1")).isEmpty())
        assertTrue(AdminVisibilityFilter.filterVisibleArticles(articles, state, fallbackAllowedArticleIds = setOf("a1")).isEmpty())
        val visibleExamCourses = AdminVisibilityFilter.filterVisibleExamCourses(examCourses, state, fallbackAllowedCourseIds = setOf("ec1"))
        assertTrue(visibleExamCourses.isEmpty())
        assertTrue(AdminVisibilityFilter.filterAndPatchVisibleExams(exams, visibleExamCourses, state).isEmpty())
    }

    @Test
    fun unloadedCatalogRequiresFallbackAllowlistAndRespectsBlockedCourses() {
        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasContentCatalogLoaded = false,
            hasExamCatalogLoaded = false
        )

        val courses = listOf(
            CourseEntity(id = "c1", title = "Allowed"),
            CourseEntity(id = "c2", title = "Blocked"),
            CourseEntity(id = "c3", title = "Unlisted")
        )

        assertTrue(AdminVisibilityFilter.filterVisibleCourses(courses, state).isEmpty())

        val offlineVisible = AdminVisibilityFilter.filterVisibleCourses(
            localCourses = courses,
            state = state,
            fallbackAllowedCourseIds = setOf("c1", "c2"),
            fallbackBlockedCourseIds = setOf("c2")
        )
        assertEquals(listOf("c1"), offlineVisible.map { it.id })
    }

    @Test
    fun filterVisibleCoursesAndWordsHideInactiveAndUnpublishedCourses() {
        val activeRemote = RemoteCatalogItem(
            id = "cat_gre",
            type = "course",
            title = "GRE 333",
            driveFileId = "1AbCdEfGhIjKlMnOpQrStUv",
            isActive = true
        )
        val inactiveRemote = RemoteCatalogItem(
            id = "cat_old",
            type = "course",
            title = "Old Course",
            isActive = false
        )
        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasContentCatalogLoaded = true,
            contentCatalog = listOf(activeRemote, inactiveRemote)
        )

        val localCourses = listOf(
            CourseEntity(id = "local_gre", title = "GRE 333"),
            CourseEntity(id = "cat_old", title = "Old Course"),
            CourseEntity(id = "manual_local", title = "Manual Custom Course")
        )
        val localWords = listOf(
            VocabularyWordEntity(id = "w1", word = "lucid", meaning = "clear", courseId = "local_gre"),
            VocabularyWordEntity(id = "w2", word = "stale", meaning = "old", courseId = "cat_old"),
            VocabularyWordEntity(id = "w3", word = "custom", meaning = "local", courseId = "manual_local")
        )

        val visibleCourses = AdminVisibilityFilter.filterVisibleCourses(
            localCourses = localCourses,
            state = state,
            courseLinks = mapOf(
                "local_gre" to CatalogLinkMetadata(catalogId = "cat_gre", driveFileId = "1AbCdEfGhIjKlMnOpQrStUv", title = "GRE 333")
            )
        )
        assertEquals(listOf("local_gre"), visibleCourses.map { it.id })

        val visibleWords = AdminVisibilityFilter.filterVisibleWords(localWords, visibleCourses)
        assertEquals(listOf("w1"), visibleWords.map { it.id })
    }

    @Test
    fun filterVisibleQuestionsBooksArticlesAndExamCoursesHideInactiveItems() {
        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasContentCatalogLoaded = true,
            hasExamCatalogLoaded = true,
            contentCatalog = listOf(
                RemoteCatalogItem(id = "qb_active", type = "qb", title = "English QB", isActive = true),
                RemoteCatalogItem(id = "qb_inactive", type = "qb", title = "Math QB", isActive = false),
                RemoteCatalogItem(id = "book_active", type = "book", title = "Physics Guide", isActive = true),
                RemoteCatalogItem(id = "book_inactive", type = "book", title = "Hidden Book", isActive = false),
                RemoteCatalogItem(id = "art_active", type = "article", title = "Daily Editorial", isActive = true),
                RemoteCatalogItem(id = "art_inactive", type = "article", title = "Draft Article", isActive = false)
            ),
            examCourseCatalog = listOf(
                RemoteExamCourseItem(id = "ec_active", title = "47th BCS", isActive = true),
                RemoteExamCourseItem(id = "ec_inactive", title = "46th BCS", isActive = false)
            )
        )

        val questions = listOf(
            QuestionBankEntity(id = "q1", question = "E1", opt1 = "A", opt2 = "B", opt3 = "C", opt4 = "D", answer = "A", bankName = "English QB"),
            QuestionBankEntity(id = "q2", question = "M1", opt1 = "A", opt2 = "B", opt3 = "C", opt4 = "D", answer = "A", bankName = "Math QB"),
            QuestionBankEntity(id = "q3", question = "U1", opt1 = "A", opt2 = "B", opt3 = "C", opt4 = "D", answer = "A", bankName = "Unpublished QB")
        )
        assertEquals(listOf("q1"), AdminVisibilityFilter.filterVisibleQuestions(questions, state).map { it.id })

        val books = listOf(
            BookEntity(id = "book_active", title = "Physics Guide"),
            BookEntity(id = "book_inactive", title = "Hidden Book"),
            BookEntity(id = "book_local", title = "Local Book")
        )
        assertEquals(listOf("book_active"), AdminVisibilityFilter.filterVisibleBooks(books, state).map { it.id })

        val articles = listOf(
            ArticleEntity(id = "art_active", title = "Daily Editorial", content = "Body"),
            ArticleEntity(id = "art_inactive", title = "Draft Article", content = "Body"),
            ArticleEntity(id = "art_local", title = "Shared Link Article", content = "Body"),
            ArticleEntity(id = "user_art_1", title = "User Pasted Article", content = "Body", sourceUrl = "https://example.com/post")
        )
        assertEquals(listOf("art_active", "user_art_1"), AdminVisibilityFilter.filterVisibleArticles(articles, state).map { it.id })
        assertEquals(
            listOf("user_art_1"),
            AdminVisibilityFilter.filterVisibleArticles(articles, state.copy(isAuthenticated = false)).map { it.id }
        )

        val examCourses = listOf(
            ExamCourseEntity(id = "ec_active", title = "47th BCS"),
            ExamCourseEntity(id = "ec_inactive", title = "46th BCS"),
            ExamCourseEntity(id = "ec_local", title = "Custom Batch")
        )
        assertEquals(listOf("ec_active"), AdminVisibilityFilter.filterVisibleExamCourses(examCourses, state).map { it.id })
    }

    @Test
    fun filterAndPatchVisibleExamsBlocksInactiveAndPatchesMetadata() {
        val visibleCourse = ExamCourseEntity(id = "ec_active", title = "47th BCS")
        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasExamCatalogLoaded = true,
            hasExamControlsLoaded = true,
            examCourseCatalog = listOf(RemoteExamCourseItem(id = "ec_active", title = "47th BCS", isActive = true)),
            examControls = listOf(
                RemoteExamControlItem(
                    id = "ctrl_1",
                    examId = "ex_live",
                    courseId = "ec_active",
                    title = "Model Test 1",
                    isActive = true,
                    examDate = "2026-12-01",
                    status = "Running",
                    startTime = "10:00",
                    endTime = "11:00",
                    durationMinutes = 60,
                    syllabus = "Full English",
                    instruction = "Do not refresh during exam."
                ),
                RemoteExamControlItem(
                    id = "ctrl_2",
                    examId = "ex_blocked",
                    courseId = "ec_active",
                    title = "Model Test 2",
                    isActive = false
                )
            )
        )

        val localExams = listOf(
            ExamEntity(
                id = "ex_live",
                title = "Model Test 1",
                courseId = "ec_active",
                examDate = "2026-11-01",
                status = "Upcoming",
                durationMinutes = 30
            ),
            ExamEntity(
                id = "ex_blocked",
                title = "Model Test 2",
                courseId = "ec_active",
                status = "Running"
            ),
            ExamEntity(
                id = "ex_other_course",
                title = "Hidden Batch Exam",
                courseId = "ec_inactive"
            ),
            ExamEntity(
                id = "ex_shared",
                title = "Shared Multi-Course Exam",
                courseId = "ec_inactive",
                courseIds = "ec_inactive,ec_active",
                instruction = "Answer all 20 questions."
            )
        )

        val result = AdminVisibilityFilter.filterAndPatchVisibleExams(
            localExams = localExams,
            visibleExamCourses = listOf(visibleCourse),
            state = state
        )

        assertEquals(2, result.size)
        val patched = result.first { it.id == "ex_live" }
        assertEquals("ex_live", patched.id)
        assertEquals("2026-12-01", patched.examDate)
        assertEquals("Running", patched.status)
        assertEquals("10:00", patched.startTime)
        assertEquals("11:00", patched.endTime)
        assertEquals(60, patched.durationMinutes)
        assertEquals("Full English", patched.syllabus)
        assertEquals("Do not refresh during exam.", patched.instruction)

        val shared = result.first { it.id == "ex_shared" }
        assertEquals("Answer all 20 questions.", shared.instruction)
        assertEquals(setOf("ec_inactive", "ec_active"), shared.effectiveCourseIds())
    }

    @Test
    fun parserRespectsActiveFlagsAndStatuses() {
        assertTrue(AdminCatalogParser.isDocActive(mapOf("isActive" to true, "status" to "Running")))
        assertFalse(AdminCatalogParser.isDocActive(mapOf("isActive" to false)))
        assertFalse(AdminCatalogParser.isDocActive(mapOf("status" to "inactive")))
        assertFalse(AdminCatalogParser.isDocActive(mapOf("isDeleted" to true)))

        val parsedCourse = AdminCatalogParser.parseCatalogItem(
            "doc_1",
            mapOf(
                "type" to "vocabulary_course",
                "title" to "Barron 333",
                "driveUrl" to "https://docs.google.com/spreadsheets/d/1AbCdEfGhIjKlMnOpQrStUvWx/edit",
                "isActive" to true
            )
        )
        assertNotNull(parsedCourse)
        assertEquals("course", parsedCourse?.type)
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWx", parsedCourse?.driveFileId)

        val parsedUnknown = AdminCatalogParser.parseCatalogItem("doc_2", mapOf("type" to "unknown_kind", "title" to "X"))
        assertNull(parsedUnknown)
    }

    @Test
    fun parseExamCourseItemExtractsLinkedEbooks() {
        val parsedWithArrays = AdminCatalogParser.parseExamCourseItem(
            "exam_course_bcs",
            mapOf(
                "title" to "47th BCS Live Batch",
                "courseId" to "bcs_47",
                "isActive" to true,
                "linkedBookIds" to listOf("book_eng_1", "book_gk_2"),
                "linkedBookTitles" to listOf("English For Competitive Exams", "GK Digest")
            )
        )
        assertNotNull(parsedWithArrays)
        assertEquals(listOf("book_eng_1", "book_gk_2"), parsedWithArrays?.linkedBookIds)
        assertEquals(listOf("English For Competitive Exams", "GK Digest"), parsedWithArrays?.linkedBookTitles)

        val parsedWithAliases = AdminCatalogParser.parseExamCourseItem(
            "exam_course_bank",
            mapOf(
                "title" to "Bank Job Batch",
                "ebookIds" to "book_math_1, book_bank_2",
                "ebookTitles" to listOf("Bank Math Guide", "Bank Written")
            )
        )
        assertNotNull(parsedWithAliases)
        assertEquals(listOf("book_math_1", "book_bank_2"), parsedWithAliases?.linkedBookIds)
        assertEquals(listOf("Bank Math Guide", "Bank Written"), parsedWithAliases?.linkedBookTitles)
    }
}
