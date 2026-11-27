package com.example.data.firebase

import com.example.data.model.ArticleEntity
import com.example.data.model.BookEntity
import com.example.data.model.CourseEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.VocabularyWordEntity
import java.util.Locale

data class RemoteCatalogItem(
    val id: String,
    val type: String, // "course", "qb", "book", "article"
    val title: String,
    val subtitle: String = "",
    val author: String = "",
    val groupName: String = "",
    val driveFileId: String = "",
    val sourceUrl: String = "",
    val inlineContent: String = "",
    val fileName: String = "",
    val isActive: Boolean = true,
    val updatedAt: Long = 0L
) {
    fun effectiveDownloadTarget(): String {
        if (sourceUrl.isNotBlank()) return sourceUrl
        if (driveFileId.isNotBlank()) {
            return when (type) {
                "article" -> "https://docs.google.com/document/d/$driveFileId/edit"
                else -> "https://drive.google.com/file/d/$driveFileId/view"
            }
        }
        return ""
    }
}

data class RemoteExamCourseItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val driveFileId: String = "",
    val sourceUrl: String = "",
    val fileName: String = "",
    val isActive: Boolean = true,
    val updatedAt: Long = 0L
) {
    fun effectiveDownloadTarget(): String {
        if (sourceUrl.isNotBlank()) return sourceUrl
        if (driveFileId.isNotBlank()) {
            return "https://drive.google.com/file/d/$driveFileId/view"
        }
        return ""
    }
}

data class RemoteExamControlItem(
    val id: String,
    val examId: String,
    val courseId: String = "",
    val title: String = "",
    val isActive: Boolean = true,
    val examDate: String? = null,
    val status: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val durationMinutes: Int? = null,
    val syllabus: String? = null,
    val updatedAt: Long = 0L
)

data class AdminVisibilityState(
    val isAuthenticated: Boolean = false,
    val hasContentCatalogLoaded: Boolean = false,
    val hasExamCatalogLoaded: Boolean = false,
    val hasExamControlsLoaded: Boolean = false,
    val contentCatalog: List<RemoteCatalogItem> = emptyList(),
    val examCourseCatalog: List<RemoteExamCourseItem> = emptyList(),
    val examControls: List<RemoteExamControlItem> = emptyList()
) {
    val activeCourses: List<RemoteCatalogItem>
        get() = contentCatalog.filter { it.isActive && it.type == "course" }

    val inactiveCourses: List<RemoteCatalogItem>
        get() = contentCatalog.filter { !it.isActive && it.type == "course" }

    val activeQbFiles: List<RemoteCatalogItem>
        get() = contentCatalog.filter { it.isActive && it.type == "qb" }

    val inactiveQbFiles: List<RemoteCatalogItem>
        get() = contentCatalog.filter { !it.isActive && it.type == "qb" }

    val activeBooks: List<RemoteCatalogItem>
        get() = contentCatalog.filter { it.isActive && it.type == "book" }

    val inactiveBooks: List<RemoteCatalogItem>
        get() = contentCatalog.filter { !it.isActive && it.type == "book" }

    val activeArticles: List<RemoteCatalogItem>
        get() = contentCatalog.filter { it.isActive && it.type == "article" }

    val inactiveArticles: List<RemoteCatalogItem>
        get() = contentCatalog.filter { !it.isActive && it.type == "article" }

    val activeExamCourses: List<RemoteExamCourseItem>
        get() = examCourseCatalog.filter { it.isActive }

    val inactiveExamCourses: List<RemoteExamCourseItem>
        get() = examCourseCatalog.filter { !it.isActive }
}

data class CatalogLinkMetadata(
    val catalogId: String = "",
    val driveFileId: String = "",
    val title: String = ""
)

object AdminCatalogParser {

    private val inactiveStatusSet = setOf(
        "inactive", "disabled", "hidden", "deactivated", "deleted", "draft", "off", "blocked", "paused"
    )

    private val lifecycleExamStatuses = setOf(
        "running", "live", "ongoing", "archive", "archived", "past", "ended", "closed", "finished", "upcoming", "scheduled"
    )

    fun isDocActive(data: Map<String, Any?>): Boolean {
        val isDeleted = (data["isDeleted"] as? Boolean == true) ||
            (data["deleted"] as? Boolean == true)
        if (isDeleted) return false

        val booleanFlags = listOf("isActive", "active", "enabled", "isEnabled", "visible", "isVisible", "published", "isPublished")
        for (key in booleanFlags) {
            val raw = data[key]
            if (raw is Boolean && !raw) return false
            if (raw is String && raw.trim().lowercase(Locale.US) in setOf("false", "0", "no", "inactive", "disabled")) {
                return false
            }
        }

        val rawStatus = (data["status"] as? String
            ?: data["visibility"] as? String
            ?: data["state"] as? String)
            ?.trim()
            ?.lowercase(Locale.US)
        if (rawStatus != null && rawStatus in inactiveStatusSet) {
            return false
        }
        return true
    }

    fun normalizeContentType(rawType: String?): String? {
        val clean = rawType?.trim()?.lowercase(Locale.US)?.replace("-", "_") ?: return null
        return when {
            clean in setOf("course", "courses", "vocab", "vocabulary", "vocab_course", "vocabulary_course") -> "course"
            clean in setOf("qb", "qbank", "question_bank", "questionbank", "questions", "question_banks") -> "qb"
            clean in setOf("book", "books", "ebook", "ebooks", "e_book", "e_books", "pdf", "docx") -> "book"
            clean in setOf("article", "articles", "reading", "passages", "passage") -> "article"
            clean.contains("question") || clean.contains("qbank") || clean == "qb" -> "qb"
            clean.contains("book") -> "book"
            clean.contains("article") || clean.contains("reading") -> "article"
            clean.contains("course") || clean.contains("vocab") -> "course"
            else -> null
        }
    }

    fun extractDriveIdFromAny(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val patterns = listOf(
            Regex("""/file/d/([a-zA-Z0-9_-]{12,})"""),
            Regex("""/spreadsheets/d/([a-zA-Z0-9_-]{12,})"""),
            Regex("""/document/d/([a-zA-Z0-9_-]{12,})"""),
            Regex("""[?&]id=([a-zA-Z0-9_-]{12,})""")
        )
        for (regex in patterns) {
            val match = regex.find(trimmed)
            if (match != null) return match.groupValues[1]
        }
        if (!trimmed.contains("/") && !trimmed.contains(" ") && trimmed.length >= 18 &&
            trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }
        ) {
            return trimmed
        }
        return null
    }

    fun normalizeComparableTitle(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .replace(Regex("""\.(xlsx|xls|csv|tsv|json|docx|doc|rtf|pdf|txt)$""", RegexOption.IGNORE_CASE), "")
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase(Locale.US)
    }

    fun parseCatalogItem(docId: String, data: Map<String, Any?>): RemoteCatalogItem? {
        val rawType = firstNonBlankString(
            data,
            listOf("type", "contentType", "category", "kind", "module", "itemType")
        )
        val normalizedType = normalizeContentType(rawType) ?: return null

        val rawFileName = firstNonBlankString(
            data,
            listOf("fileName", "filename", "originalFileName", "driveFileName")
        ) ?: ""

        val title = firstNonBlankString(
            data,
            listOf("title", "name", "courseTitle", "bankName", "bookTitle", "articleTitle", "displayName")
        ) ?: rawFileName.substringBeforeLast(".").replace('_', ' ').replace('-', ' ').trim()
            .ifBlank { "Untitled" }

        val sourceUrl = firstNonBlankString(
            data,
            listOf("driveUrl", "driveLink", "sourceUrl", "url", "link", "sheetUrl", "docUrl", "fileUrl", "downloadUrl")
        ) ?: ""

        val explicitDriveId = firstNonBlankString(
            data,
            listOf("driveFileId", "fileId", "googleDriveId", "sheetId", "docId")
        ) ?: ""
        val driveFileId = explicitDriveId.ifBlank { extractDriveIdFromAny(sourceUrl) ?: "" }

        val inlineContent = firstNonBlankString(
            data,
            listOf("content", "body", "text", "articleContent", "markdown")
        ) ?: ""

        val subtitle = firstNonBlankString(
            data,
            listOf("subtitle", "description", "summary", "courseDescription")
        ) ?: ""

        val author = firstNonBlankString(
            data,
            listOf("author", "writer", "instructor", "creator")
        ) ?: ""

        val groupName = firstNonBlankString(
            data,
            listOf("group", "groupName", "subject", "section", "batch")
        ) ?: ""

        val updatedAt = extractTimestampMs(data["updatedAt"] ?: data["updatedAtMs"] ?: data["createdAt"])

        return RemoteCatalogItem(
            id = docId,
            type = normalizedType,
            title = title,
            subtitle = subtitle,
            author = author,
            groupName = groupName,
            driveFileId = driveFileId,
            sourceUrl = sourceUrl,
            inlineContent = inlineContent,
            fileName = rawFileName,
            isActive = isDocActive(data),
            updatedAt = updatedAt
        )
    }

    fun parseExamCourseItem(docId: String, data: Map<String, Any?>): RemoteExamCourseItem? {
        val rawFileName = firstNonBlankString(
            data,
            listOf("fileName", "filename", "sourceFileName", "driveFileName")
        ) ?: ""

        val title = firstNonBlankString(
            data,
            listOf("title", "name", "courseTitle", "batchTitle", "displayName")
        ) ?: rawFileName.substringBeforeLast(".").replace('_', ' ').replace('-', ' ').trim()
            .ifBlank { return null }

        val sourceUrl = firstNonBlankString(
            data,
            listOf("driveUrl", "driveLink", "sourceUrl", "url", "link", "sheetUrl", "workbookUrl", "excelUrl", "fileUrl", "downloadUrl")
        ) ?: ""

        val explicitDriveId = firstNonBlankString(
            data,
            listOf("driveFileId", "fileId", "googleDriveId", "sheetId")
        ) ?: ""
        val driveFileId = explicitDriveId.ifBlank { extractDriveIdFromAny(sourceUrl) ?: "" }

        val subtitle = firstNonBlankString(
            data,
            listOf("subtitle", "group", "subGroup", "batch", "category")
        ) ?: ""

        val description = firstNonBlankString(
            data,
            listOf("description", "summary", "syllabus")
        ) ?: ""

        val updatedAt = extractTimestampMs(data["updatedAt"] ?: data["updatedAtMs"] ?: data["createdAt"])

        return RemoteExamCourseItem(
            id = docId,
            title = title,
            subtitle = subtitle,
            description = description,
            driveFileId = driveFileId,
            sourceUrl = sourceUrl,
            fileName = rawFileName,
            isActive = isDocActive(data),
            updatedAt = updatedAt
        )
    }

    fun parseExamControlItem(docId: String, data: Map<String, Any?>): RemoteExamControlItem {
        val examId = firstNonBlankString(data, listOf("examId", "rawExamId", "id")) ?: docId
        val courseId = firstNonBlankString(data, listOf("courseId", "examCourseId")) ?: ""
        val title = firstNonBlankString(data, listOf("title", "examTitle", "name")) ?: ""
        val examDate = firstNonBlankString(data, listOf("runningDate", "examDate", "scheduledDate", "date"))
        val rawStatus = firstNonBlankString(data, listOf("examStatus", "lifecycleStatus", "status"))
        val lifecycleStatus = rawStatus?.takeIf { it.trim().lowercase(Locale.US) in lifecycleExamStatuses }
        val startTime = firstNonBlankString(data, listOf("startTime", "startsAt"))
        val endTime = firstNonBlankString(data, listOf("endTime", "endsAt"))
        val duration = (data["durationMinutes"] as? Number)?.toInt()
            ?: (data["duration"] as? Number)?.toInt()
        val syllabus = firstNonBlankString(data, listOf("syllabus", "description"))
        val updatedAt = extractTimestampMs(data["updatedAt"] ?: data["updatedAtMs"])

        return RemoteExamControlItem(
            id = docId,
            examId = examId,
            courseId = courseId,
            title = title,
            isActive = isDocActive(data),
            examDate = examDate,
            status = lifecycleStatus,
            startTime = startTime,
            endTime = endTime,
            durationMinutes = duration,
            syllabus = syllabus,
            updatedAt = updatedAt
        )
    }

    private fun firstNonBlankString(data: Map<String, Any?>, keys: List<String>): String? {
        for (key in keys) {
            val value = data[key] as? String
            if (!value.isNullOrBlank()) return value.trim()
        }
        return null
    }

    private fun extractTimestampMs(raw: Any?): Long {
        return when (raw) {
            is Number -> raw.toLong()
            is com.google.firebase.Timestamp -> raw.toDate().time
            else -> 0L
        }
    }
}

/**
 * Pure filtering and matching engine that enforces strict Web-Admin-Console-only visibility.
 * Any item not present in active Admin catalogs (or explicitly marked inactive) is hidden everywhere.
 */
object AdminVisibilityFilter {

    fun matchesCatalogItem(
        localId: String,
        localTitle: String,
        localRef: String = "",
        linkMeta: CatalogLinkMetadata? = null,
        item: RemoteCatalogItem
    ): Boolean {
        if (linkMeta != null) {
            if (linkMeta.catalogId.isNotBlank() && linkMeta.catalogId == item.id) return true
            if (linkMeta.driveFileId.isNotBlank() && item.driveFileId.isNotBlank() &&
                linkMeta.driveFileId == item.driveFileId
            ) return true
        }
        if (localId == item.id || localId == "course_${item.id}") return true

        val refDriveId = AdminCatalogParser.extractDriveIdFromAny(localRef)
        if (!refDriveId.isNullOrBlank() && item.driveFileId.isNotBlank() && refDriveId == item.driveFileId) {
            return true
        }
        if (localRef.isNotBlank() && (localRef.contains("catalog:${item.id}") ||
                (item.driveFileId.isNotBlank() && localRef.contains(item.driveFileId)))
        ) {
            return true
        }

        val normLocal = AdminCatalogParser.normalizeComparableTitle(localTitle)
        if (normLocal.isNotBlank()) {
            val normItem = AdminCatalogParser.normalizeComparableTitle(item.title)
            val normFile = AdminCatalogParser.normalizeComparableTitle(item.fileName)
            if (normLocal == normItem || (normFile.isNotBlank() && normLocal == normFile)) {
                return true
            }
        }
        return false
    }

    fun matchesExamCourse(
        course: ExamCourseEntity,
        linkMeta: CatalogLinkMetadata? = null,
        item: RemoteExamCourseItem
    ): Boolean {
        if (linkMeta != null) {
            if (linkMeta.catalogId.isNotBlank() && linkMeta.catalogId == item.id) return true
            if (linkMeta.driveFileId.isNotBlank() && item.driveFileId.isNotBlank() &&
                linkMeta.driveFileId == item.driveFileId
            ) return true
        }
        if (course.id == item.id) return true

        val refDriveId = AdminCatalogParser.extractDriveIdFromAny(course.sourceUrl)
        if (!refDriveId.isNullOrBlank() && item.driveFileId.isNotBlank() && refDriveId == item.driveFileId) {
            return true
        }
        if (course.sourceUrl.isNotBlank() && item.sourceUrl.isNotBlank() &&
            course.sourceUrl.trim() == item.sourceUrl.trim()
        ) {
            return true
        }

        val normCourse = AdminCatalogParser.normalizeComparableTitle(course.title)
        val normItem = AdminCatalogParser.normalizeComparableTitle(item.title)
        val normFile = AdminCatalogParser.normalizeComparableTitle(item.fileName)
        val normCourseFile = AdminCatalogParser.normalizeComparableTitle(course.sourceFileName)

        if (normCourse.isNotBlank() && (normCourse == normItem || (normFile.isNotBlank() && normCourse == normFile))) {
            return true
        }
        if (normCourseFile.isNotBlank() && normFile.isNotBlank() && normCourseFile == normFile) {
            return true
        }
        return false
    }

    fun filterVisibleCourses(
        localCourses: List<CourseEntity>,
        state: AdminVisibilityState,
        courseLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedCourseIds: Set<String> = emptySet(),
        fallbackBlockedCourseIds: Set<String> = emptySet()
    ): List<CourseEntity> {
        if (!state.isAuthenticated) return emptyList()
        if (!state.hasContentCatalogLoaded) {
            return if (fallbackAllowedCourseIds.isEmpty()) emptyList()
            else localCourses.filter { it.id in fallbackAllowedCourseIds && it.id !in fallbackBlockedCourseIds }
        }
        val active = state.activeCourses
        val inactive = state.inactiveCourses
        return localCourses.filter { course ->
            val meta = courseLinks[course.id]
            val explicitlyInactive = inactive.any {
                matchesCatalogItem(course.id, course.title, course.description.orEmpty(), meta, it)
            }
            if (explicitlyInactive) return@filter false
            active.any {
                matchesCatalogItem(course.id, course.title, course.description.orEmpty(), meta, it)
            }
        }
    }

    fun filterVisibleWords(
        allWords: List<VocabularyWordEntity>,
        visibleCourses: List<CourseEntity>
    ): List<VocabularyWordEntity> {
        val visibleIds = visibleCourses.map { it.id }.toSet()
        if (visibleIds.isEmpty()) return emptyList()
        return allWords.filter { it.courseId in visibleIds }
    }

    fun filterVisibleQuestions(
        allQuestions: List<QuestionBankEntity>,
        state: AdminVisibilityState,
        qbLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedBankNames: Set<String> = emptySet()
    ): List<QuestionBankEntity> {
        if (!state.isAuthenticated) return emptyList()
        if (!state.hasContentCatalogLoaded) {
            return if (fallbackAllowedBankNames.isEmpty()) emptyList()
            else allQuestions.filter { it.bankName in fallbackAllowedBankNames }
        }
        val active = state.activeQbFiles
        val inactive = state.inactiveQbFiles
        val visibleBanks = allQuestions.map { it.bankName }.distinct().filter { bank ->
            val meta = qbLinks[bank]
            val explicitlyInactive = inactive.any {
                matchesCatalogItem(bank, bank, "", meta, it)
            }
            if (explicitlyInactive) return@filter false
            active.any {
                matchesCatalogItem(bank, bank, "", meta, it)
            }
        }.toSet()
        return allQuestions.filter { it.bankName in visibleBanks }
    }

    fun filterVisibleBooks(
        allBooks: List<BookEntity>,
        state: AdminVisibilityState,
        bookLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedBookIds: Set<String> = emptySet()
    ): List<BookEntity> {
        if (!state.isAuthenticated) return emptyList()
        if (!state.hasContentCatalogLoaded) {
            return if (fallbackAllowedBookIds.isEmpty()) emptyList()
            else allBooks.filter { it.id in fallbackAllowedBookIds }
        }
        val active = state.activeBooks
        val inactive = state.inactiveBooks
        return allBooks.filter { book ->
            val meta = bookLinks[book.id]
            val explicitlyInactive = inactive.any {
                matchesCatalogItem(book.id, book.title, book.sourceRef, meta, it)
            }
            if (explicitlyInactive) return@filter false
            active.any {
                matchesCatalogItem(book.id, book.title, book.sourceRef, meta, it)
            }
        }
    }

    fun filterVisibleArticles(
        allArticles: List<ArticleEntity>,
        state: AdminVisibilityState,
        articleLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedArticleIds: Set<String> = emptySet()
    ): List<ArticleEntity> {
        if (!state.isAuthenticated) return emptyList()
        if (!state.hasContentCatalogLoaded) {
            return if (fallbackAllowedArticleIds.isEmpty()) emptyList()
            else allArticles.filter { it.id in fallbackAllowedArticleIds }
        }
        val active = state.activeArticles
        val inactive = state.inactiveArticles
        return allArticles.filter { article ->
            val meta = articleLinks[article.id]
            val explicitlyInactive = inactive.any {
                matchesCatalogItem(article.id, article.title, article.sourceUrl, meta, it)
            }
            if (explicitlyInactive) return@filter false
            active.any {
                matchesCatalogItem(article.id, article.title, article.sourceUrl, meta, it)
            }
        }
    }

    fun filterVisibleExamCourses(
        localCourses: List<ExamCourseEntity>,
        state: AdminVisibilityState,
        examCourseLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedCourseIds: Set<String> = emptySet()
    ): List<ExamCourseEntity> {
        if (!state.isAuthenticated) return emptyList()
        if (!state.hasExamCatalogLoaded) {
            return if (fallbackAllowedCourseIds.isEmpty()) emptyList()
            else localCourses.filter { it.id in fallbackAllowedCourseIds }
        }
        val active = state.activeExamCourses
        val inactive = state.inactiveExamCourses
        return localCourses.filter { course ->
            val meta = examCourseLinks[course.id]
            val explicitlyInactive = inactive.any { matchesExamCourse(course, meta, it) }
            if (explicitlyInactive) return@filter false
            active.any { matchesExamCourse(course, meta, it) }
        }
    }

    fun filterAndPatchVisibleExams(
        localExams: List<ExamEntity>,
        visibleExamCourses: List<ExamCourseEntity>,
        state: AdminVisibilityState
    ): List<ExamEntity> {
        if (!state.isAuthenticated) return emptyList()
        val visibleCourseIds = visibleExamCourses.map { it.id }.toSet()
        if (visibleCourseIds.isEmpty()) return emptyList()

        val controls = state.examControls
        return localExams.mapNotNull { exam ->
            if (exam.courseId !in visibleCourseIds) return@mapNotNull null

            val matchedControl = controls.firstOrNull { ctrl ->
                ctrl.id == exam.id ||
                    ctrl.examId == exam.id ||
                    ctrl.id == sanitizeForId(exam.id) ||
                    (ctrl.title.isNotBlank() &&
                        AdminCatalogParser.normalizeComparableTitle(ctrl.title) ==
                        AdminCatalogParser.normalizeComparableTitle(exam.title) &&
                        (ctrl.courseId.isBlank() || ctrl.courseId == exam.courseId))
            }

            if (matchedControl != null && !matchedControl.isActive) {
                return@mapNotNull null
            }

            if (matchedControl != null) {
                exam.copy(
                    examDate = matchedControl.examDate?.ifBlank { null } ?: exam.examDate,
                    status = matchedControl.status?.ifBlank { null } ?: exam.status,
                    startTime = matchedControl.startTime?.ifBlank { null } ?: exam.startTime,
                    endTime = matchedControl.endTime?.ifBlank { null } ?: exam.endTime,
                    durationMinutes = matchedControl.durationMinutes ?: exam.durationMinutes,
                    syllabus = matchedControl.syllabus?.ifBlank { null } ?: exam.syllabus
                )
            } else {
                exam
            }
        }
    }

    private fun sanitizeForId(raw: String): String =
        raw.replace("/", "_").replace("..", "_").trim()
}
