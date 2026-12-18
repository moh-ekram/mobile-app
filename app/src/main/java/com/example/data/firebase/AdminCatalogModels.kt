package com.example.data.firebase

import com.example.data.model.ArticleEntity
import com.example.data.model.BookEntity
import com.example.data.model.CourseEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.VocabularyWordEntity
import com.example.data.sync.GoogleDriveSyncService
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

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
    val updatedAt: Long = 0L,
    val contentHash: String = "",
    val revision: Long = 0L,
    val driveModifiedTime: String = "",
    val parsedJson: String = "",
    val linkedBookIds: List<String> = emptyList(),
    val linkedBookTitles: List<String> = emptyList(),
    val courseKey: String = ""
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

    fun hasInlinePayload(): Boolean = parsedJson.isNotBlank() || inlineContent.isNotBlank()

    fun syncFingerprint(): String {
        val raw = listOf(
            id,
            type,
            title.trim(),
            subtitle.trim(),
            author.trim(),
            groupName.trim(),
            driveFileId.trim(),
            sourceUrl.trim(),
            fileName.trim(),
            contentHash.trim(),
            revision.toString(),
            driveModifiedTime.trim(),
            updatedAt.toString(),
            if (inlineContent.isNotBlank()) GoogleDriveSyncService.sha256Hex(inlineContent) else "",
            if (parsedJson.isNotBlank()) GoogleDriveSyncService.sha256Hex(parsedJson) else ""
        ).joinToString("|")
        return GoogleDriveSyncService.sha256Hex(raw)
    }
}

data class RemoteExamSourceFile(
    val driveFileId: String = "",
    val sourceUrl: String = "",
    val fileName: String = "",
    val modifiedTime: String = "",
    val contentHash: String = "",
    val revision: Long = 0L
) {
    fun fileKey(): String =
        driveFileId.trim().ifBlank { sourceUrl.trim() }.ifBlank { fileName.trim() }

    fun effectiveDownloadTarget(): String {
        if (sourceUrl.isNotBlank()) return sourceUrl
        if (driveFileId.isNotBlank()) {
            return "https://drive.google.com/file/d/$driveFileId/view"
        }
        return ""
    }

    fun fileSignature(): String = listOf(
        driveFileId.trim(),
        sourceUrl.trim(),
        modifiedTime.trim(),
        contentHash.trim(),
        revision.toString()
    ).joinToString("|")
}

data class RemoteExamCourseItem(
    val id: String,
    val title: String,
    val excelCourseId: String = "",
    val subtitle: String = "",
    val description: String = "",
    val driveFileId: String = "",
    val sourceUrl: String = "",
    val fileName: String = "",
    val isActive: Boolean = true,
    val updatedAt: Long = 0L,
    val contentHash: String = "",
    val revision: Long = 0L,
    val driveModifiedTime: String = "",
    val parsedJson: String = "",
    val examCount: Int = 0,
    val linkedBookIds: List<String> = emptyList(),
    val linkedBookTitles: List<String> = emptyList(),
    val themeAccentHex: String = "",
    val sourceFiles: List<RemoteExamSourceFile> = emptyList()
) {
    fun effectiveSourceFiles(): List<RemoteExamSourceFile> {
        if (sourceFiles.isNotEmpty()) return sourceFiles
        if (sourceUrl.isNotBlank() || driveFileId.isNotBlank()) {
            return listOf(
                RemoteExamSourceFile(
                    driveFileId = driveFileId,
                    sourceUrl = sourceUrl,
                    fileName = fileName,
                    modifiedTime = driveModifiedTime,
                    contentHash = contentHash,
                    revision = revision
                )
            )
        }
        return emptyList()
    }

    fun effectiveDownloadTarget(): String {
        if (sourceUrl.isNotBlank()) return sourceUrl
        if (driveFileId.isNotBlank()) {
            return "https://drive.google.com/file/d/$driveFileId/view"
        }
        return effectiveSourceFiles().firstOrNull()?.effectiveDownloadTarget().orEmpty()
    }

    fun hasInlinePayload(): Boolean = parsedJson.isNotBlank() && effectiveSourceFiles().size <= 1

    fun syncFingerprint(): String {
        val sourceSig = effectiveSourceFiles().joinToString(";") { "${it.fileKey()}:${it.fileSignature()}" }
        val raw = listOf(
            id,
            title.trim(),
            excelCourseId.trim(),
            subtitle.trim(),
            description.trim(),
            driveFileId.trim(),
            sourceUrl.trim(),
            fileName.trim(),
            contentHash.trim(),
            revision.toString(),
            driveModifiedTime.trim(),
            updatedAt.toString(),
            examCount.toString(),
            themeAccentHex.trim(),
            sourceSig,
            if (parsedJson.isNotBlank()) GoogleDriveSyncService.sha256Hex(parsedJson) else ""
        ).joinToString("|")
        return GoogleDriveSyncService.sha256Hex(raw)
    }
}

data class RemoteExamControlItem(
    val id: String,
    val examId: String,
    val courseId: String = "",
    val title: String = "",
    val isActive: Boolean = true,
    val isPublished: Boolean = true,
    val examDate: String? = null,
    val hasExplicitDate: Boolean = false,
    val status: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val durationMinutes: Int? = null,
    val marksPerQuestion: Double? = null,
    val negativeMarkPerWrong: Double? = null,
    val syllabus: String? = null,
    val updatedAt: Long = 0L,
    val instruction: String = ""
)

data class PackageBundleItem(
    val id: String = "",
    val type: String = "", // "course", "qb", "exam_course", "exam"
    val courseId: String = "",
    val title: String = "",
    val name: String = "",
    val courseKey: String = "",
    val driveFileId: String = ""
) {
    val effectiveId: String
        get() = id.ifBlank { courseId }.trim()

    val effectiveTitle: String
        get() = title.ifBlank { name }.trim()
}

data class RemotePackageAdItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val badgeText: String = "",
    val bannerMode: String = "auto", // "image", "template", or "auto"
    val imageUrl: String = "",
    val features: List<String> = emptyList(),
    val priceText: String = "",
    val originalPriceText: String = "",
    val accentColorHex: String = "",
    val ctaLabel: String = "View Details",
    val targetRoute: String = "",
    val actionUrl: String = "",
    val description: String = "",
    val displayOrder: Int = 0,
    val isActive: Boolean = true,
    val updatedAt: Long = 0L,
    val courseIds: List<String> = emptyList(),
    val qbIds: List<String> = emptyList(),
    val examCourseIds: List<String> = emptyList(),
    val examIds: List<String> = emptyList(),
    val bundleItems: List<PackageBundleItem> = emptyList()
) {
    val includedCourseIds: List<String> get() = courseIds
    val includedQbIds: List<String> get() = qbIds
    val includedExamCourseIds: List<String> get() = examCourseIds
    val includedExamIds: List<String> get() = examIds

    val usesCustomImage: Boolean
        get() = when (bannerMode.trim().lowercase(Locale.US)) {
            "image" -> imageUrl.isNotBlank()
            "template" -> false
            else -> imageUrl.isNotBlank()
        }

    val isFreePackage: Boolean
        get() {
            val clean = priceText.trim().lowercase(Locale.US)
            return clean in setOf(
                "free", "free access", "ফ্রি", "0", "0.0", "0.00", "৳0", "৳ 0", "$0", "bdt 0", "0 tk"
            )
        }

    val isExplicitlyFreePrice: Boolean
        get() {
            val clean = priceText.trim().lowercase(Locale.US)
            return clean in setOf(
                "free", "free access", "ফ্রি", "0", "0.0", "0.00", "৳0", "৳ 0", "bdt 0", "0 tk"
            )
        }

    val hasIncludedComboItems: Boolean
        get() = courseIds.isNotEmpty() || qbIds.isNotEmpty() || examCourseIds.isNotEmpty() || examIds.isNotEmpty()
}

data class PackageEntitlements(
    val activePackageIds: Set<String> = emptySet(),
    val unlockedCourseIds: Set<String> = emptySet(),
    val unlockedCourseKeys: Set<String> = emptySet(),
    val unlockedCourseDriveFileIds: Set<String> = emptySet(),
    val unlockedQbIds: Set<String> = emptySet(),
    val unlockedQbDriveFileIds: Set<String> = emptySet(),
    val unlockedExamCourseIds: Set<String> = emptySet(),
    val unlockedExamIds: Set<String> = emptySet(),
    val directEnrolledCourseIds: Set<String> = emptySet(),
    val directEnrolledExamCourseIds: Set<String> = emptySet(),
    val updatedAt: Long = 0L
) {
    fun isPackageEnrolled(packageId: String): Boolean =
        packageId.isNotBlank() && packageId in activePackageIds

    fun hasAnyEntitlements(): Boolean =
        activePackageIds.isNotEmpty() ||
            unlockedCourseIds.isNotEmpty() ||
            unlockedCourseKeys.isNotEmpty() ||
            unlockedCourseDriveFileIds.isNotEmpty() ||
            unlockedQbIds.isNotEmpty() ||
            unlockedQbDriveFileIds.isNotEmpty() ||
            unlockedExamCourseIds.isNotEmpty() ||
            unlockedExamIds.isNotEmpty() ||
            directEnrolledCourseIds.isNotEmpty() ||
            directEnrolledExamCourseIds.isNotEmpty()

    fun mergeWith(other: PackageEntitlements): PackageEntitlements = PackageEntitlements(
        activePackageIds = activePackageIds + other.activePackageIds,
        unlockedCourseIds = unlockedCourseIds + other.unlockedCourseIds,
        unlockedCourseKeys = unlockedCourseKeys + other.unlockedCourseKeys,
        unlockedCourseDriveFileIds = unlockedCourseDriveFileIds + other.unlockedCourseDriveFileIds,
        unlockedQbIds = unlockedQbIds + other.unlockedQbIds,
        unlockedQbDriveFileIds = unlockedQbDriveFileIds + other.unlockedQbDriveFileIds,
        unlockedExamCourseIds = unlockedExamCourseIds + other.unlockedExamCourseIds,
        unlockedExamIds = unlockedExamIds + other.unlockedExamIds,
        directEnrolledCourseIds = directEnrolledCourseIds + other.directEnrolledCourseIds,
        directEnrolledExamCourseIds = directEnrolledExamCourseIds + other.directEnrolledExamCourseIds,
        updatedAt = maxOf(updatedAt, other.updatedAt)
    )
}

data class AdminVisibilityState(
    val isAuthenticated: Boolean = false,
    val hasContentCatalogLoaded: Boolean = false,
    val hasExamCatalogLoaded: Boolean = false,
    val hasExamControlsLoaded: Boolean = false,
    val hasPackagesLoaded: Boolean = false,
    val contentCatalog: List<RemoteCatalogItem> = emptyList(),
    val examCourseCatalog: List<RemoteExamCourseItem> = emptyList(),
    val examControls: List<RemoteExamControlItem> = emptyList(),
    val packageAds: List<RemotePackageAdItem> = emptyList()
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

    val activePackageAds: List<RemotePackageAdItem>
        get() = packageAds
            .filter { it.isActive }
            .sortedWith(compareBy<RemotePackageAdItem> { it.displayOrder }.thenByDescending { it.updatedAt })
}

data class CatalogLinkMetadata(
    val catalogId: String = "",
    val driveFileId: String = "",
    val title: String = "",
    val syncedFingerprint: String = "",
    val syncedContentHash: String = "",
    val syncedAt: Long = 0L,
    val linkedBookIds: List<String> = emptyList(),
    val linkedBookTitles: List<String> = emptyList()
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

    fun normalizeCourseKey(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .replace(Regex("""\.(xlsx|xls|csv|tsv|json|docx|doc|rtf|pdf|txt)$""", RegexOption.IGNORE_CASE), "")
            .lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9\u0980-\u09FF]+"""), "_")
            .trim('_')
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

        val updatedAt = extractTimestampMs(
            data["updatedAt"] ?: data["updatedAtMs"] ?: data["lastSyncedAt"] ?: data["modifiedAt"] ?: data["createdAt"]
        )
        val contentHash = firstNonBlankString(
            data,
            listOf("contentHash", "fileHash", "sha256", "checksum", "md5", "etag")
        ) ?: ""
        val revision = extractLong(data, listOf("revision", "version", "syncVersion", "syncNonce", "editVersion"))
        val driveModifiedTime = firstNonBlankString(
            data,
            listOf("driveModifiedTime", "modifiedTime", "lastModified")
        ) ?: ""
        val parsedJson = extractStructuredJson(
            data,
            listOf("parsedJson", "parsedData", "parsedContent", "itemsJson", "rowsJson", "wordsJson", "questionsJson", "items", "words", "questions")
        )
        val linkedBookIds = extractIdList(
            data,
            listOf("linkedBookIds", "ebookIds", "explanationBookIds", "bookIds", "linkedEbookIds", "linkedBookId", "ebookId", "explanationBookId")
        )
        val linkedBookTitles = extractIdList(
            data,
            listOf("linkedBookTitles", "ebookTitles", "explanationBookTitles", "bookTitles", "linkedBookTitle", "ebookTitle")
        )
        val courseKey = firstNonBlankString(
            data,
            listOf("courseKey", "key", "slug", "courseCode", "code")
        ) ?: ""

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
            updatedAt = updatedAt,
            contentHash = contentHash,
            revision = revision,
            driveModifiedTime = driveModifiedTime,
            parsedJson = parsedJson,
            linkedBookIds = linkedBookIds,
            linkedBookTitles = linkedBookTitles,
            courseKey = courseKey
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

        val excelCourseId = firstNonBlankString(
            data,
            listOf("courseId", "excelCourseId", "courseCode")
        ) ?: ""

        val updatedAt = extractTimestampMs(
            data["updatedAt"] ?: data["updatedAtMs"] ?: data["lastSyncedAt"] ?: data["modifiedAt"] ?: data["createdAt"]
        )
        val contentHash = firstNonBlankString(
            data,
            listOf("contentHash", "fileHash", "sha256", "checksum", "md5", "etag")
        ) ?: ""
        val revision = extractLong(data, listOf("revision", "version", "syncVersion", "syncNonce", "editVersion"))
        val driveModifiedTime = firstNonBlankString(
            data,
            listOf("driveModifiedTime", "modifiedTime", "lastModified")
        ) ?: ""
        val parsedJson = extractStructuredJson(
            data,
            listOf("parsedJson", "parsedData", "parsedContent", "examsJson", "workbookJson", "exams")
        )
        val explicitExamCount = extractLong(
            data,
            listOf("examCount", "totalExams", "examsCount", "paperCount", "count")
        ).toInt().coerceAtLeast(0)
        val examCount = if (explicitExamCount > 0) explicitExamCount else countExamsFromParsedJson(parsedJson)
        val linkedBookIds = extractIdList(
            data,
            listOf("linkedBookIds", "ebookIds", "explanationBookIds", "bookIds", "linkedEbookIds", "linkedBookId", "ebookId", "explanationBookId")
        )
        val linkedBookTitles = extractIdList(
            data,
            listOf("linkedBookTitles", "ebookTitles", "explanationBookTitles", "bookTitles", "linkedBookTitle", "ebookTitle")
        )
        val themeMap = data["theme"] as? Map<*, *>
        val themeAccentHex = (themeMap?.get("accent") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: firstNonBlankString(
                data,
                listOf("themeAccent", "themeAccentHex", "accentColor", "accentColorHex", "themeColor", "accent")
            ) ?: ""

        val sourceFiles = extractExamSourceFiles(data)
        val firstSource = sourceFiles.firstOrNull()
        val effectiveFileName = rawFileName.ifBlank { firstSource?.fileName.orEmpty() }
        val effectiveSourceUrl = sourceUrl.ifBlank { firstSource?.sourceUrl.orEmpty() }
        val effectiveDriveId = driveFileId.ifBlank { firstSource?.driveFileId.orEmpty() }

        return RemoteExamCourseItem(
            id = docId,
            title = title,
            excelCourseId = excelCourseId,
            subtitle = subtitle,
            description = description,
            driveFileId = effectiveDriveId,
            sourceUrl = effectiveSourceUrl,
            fileName = effectiveFileName,
            isActive = isDocActive(data),
            updatedAt = updatedAt,
            contentHash = contentHash.ifBlank { firstSource?.contentHash.orEmpty() },
            revision = if (revision > 0L) revision else (firstSource?.revision ?: 0L),
            driveModifiedTime = driveModifiedTime.ifBlank { firstSource?.modifiedTime.orEmpty() },
            parsedJson = parsedJson,
            examCount = examCount,
            linkedBookIds = linkedBookIds,
            linkedBookTitles = linkedBookTitles,
            themeAccentHex = themeAccentHex,
            sourceFiles = sourceFiles
        )
    }

    private fun extractExamSourceFiles(data: Map<String, Any?>): List<RemoteExamSourceFile> {
        val result = mutableListOf<RemoteExamSourceFile>()
        fun addFromMap(m: Map<*, *>) {
            val sUrl = (m["sourceUrl"] ?: m["driveUrl"] ?: m["driveLink"] ?: m["url"] ?: m["link"]
                ?: m["sheetUrl"] ?: m["workbookUrl"] ?: m["excelUrl"] ?: m["fileUrl"] ?: m["downloadUrl"])
                ?.toString()?.trim().orEmpty()
            val explicitId = (m["driveFileId"] ?: m["fileId"] ?: m["googleDriveId"] ?: m["sheetId"])
                ?.toString()?.trim().orEmpty()
            val dId = explicitId.ifBlank { extractDriveIdFromAny(sUrl) ?: "" }
            val fName = (m["fileName"] ?: m["filename"] ?: m["name"] ?: m["sourceFileName"])
                ?.toString()?.trim().orEmpty()
            val modTime = (m["modifiedTime"] ?: m["driveModifiedTime"] ?: m["lastModified"])
                ?.toString()?.trim().orEmpty()
            val hash = (m["contentHash"] ?: m["fileHash"] ?: m["sha256"] ?: m["checksum"] ?: m["md5"] ?: m["etag"])
                ?.toString()?.trim().orEmpty()
            val rev = when (val rawRev = m["revision"] ?: m["version"] ?: m["syncVersion"]) {
                is Number -> rawRev.toLong()
                is String -> rawRev.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
            if (dId.isNotBlank() || sUrl.isNotBlank() || fName.isNotBlank()) {
                result.add(
                    RemoteExamSourceFile(
                        driveFileId = dId,
                        sourceUrl = sUrl,
                        fileName = fName,
                        modifiedTime = modTime,
                        contentHash = hash,
                        revision = rev
                    )
                )
            }
        }
        val rawSourceContainer = data["sourceFiles"]
            ?: data["excelFiles"]
            ?: data["files"]
            ?: data["sources"]
        when (rawSourceContainer) {
            is List<*> -> {
                rawSourceContainer.forEach { entry ->
                    when (entry) {
                        is Map<*, *> -> addFromMap(entry)
                        is String -> {
                            val trimmedUrl = entry.trim()
                            if (trimmedUrl.isNotBlank()) {
                                val dId = extractDriveIdFromAny(trimmedUrl).orEmpty()
                                result.add(
                                    RemoteExamSourceFile(
                                        driveFileId = dId,
                                        sourceUrl = trimmedUrl,
                                        fileName = ""
                                    )
                                )
                            }
                        }
                    }
                }
            }
            is String -> {
                val trimmed = rawSourceContainer.trim()
                if (trimmed.startsWith("[")) {
                    try {
                        val arr = JSONArray(trimmed)
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i)
                            if (obj != null) {
                                val sUrl = obj.optString(
                                    "sourceUrl",
                                    obj.optString("driveUrl", obj.optString("url", ""))
                                ).trim()
                                val dId = obj.optString("driveFileId", obj.optString("fileId", "")).trim()
                                    .ifBlank { extractDriveIdFromAny(sUrl) ?: "" }
                                val fName = obj.optString(
                                    "fileName",
                                    obj.optString("filename", obj.optString("name", ""))
                                ).trim()
                                val modTime = obj.optString("modifiedTime", obj.optString("driveModifiedTime", "")).trim()
                                val hash = obj.optString("contentHash", obj.optString("sha256", obj.optString("hash", ""))).trim()
                                val rev = obj.optLong("revision", obj.optLong("version", 0L))
                                if (dId.isNotBlank() || sUrl.isNotBlank() || fName.isNotBlank()) {
                                    result.add(RemoteExamSourceFile(dId, sUrl, fName, modTime, hash, rev))
                                }
                            } else {
                                val strVal = arr.optString(i, "").trim()
                                if (strVal.isNotBlank()) {
                                    val dId = extractDriveIdFromAny(strVal).orEmpty()
                                    result.add(RemoteExamSourceFile(driveFileId = dId, sourceUrl = strVal))
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        }
        return result.distinctBy { it.fileKey() }
    }

    private fun countExamsFromParsedJson(parsedJson: String): Int {
        val trimmed = parsedJson.trim()
        if (trimmed.isBlank()) return 0
        return try {
            when {
                trimmed.startsWith("[") -> JSONArray(trimmed).length()
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(trimmed)
                    obj.optJSONArray("exams")?.length()
                        ?: obj.optJSONArray("sheets")?.length()
                        ?: obj.optJSONArray("papers")?.length()
                        ?: 0
                }
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
    }

    private fun extractDouble(data: Map<String, Any?>, keys: List<String>): Double? {
        for (key in keys) {
            val raw = data[key] ?: continue
            val parsed = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.trim().toDoubleOrNull()
                else -> null
            }
            if (parsed != null && !parsed.isNaN() && !parsed.isInfinite()) {
                return parsed
            }
        }
        return null
    }

    private fun extractPositiveInt(data: Map<String, Any?>, keys: List<String>): Int? {
        for (key in keys) {
            val raw = data[key] ?: continue
            val parsed = when (raw) {
                is Number -> raw.toInt()
                is String -> raw.trim().toDoubleOrNull()?.toInt()
                else -> null
            }
            if (parsed != null && parsed > 0) return parsed
        }
        return null
    }

    private fun extractBooleanDefaultTrue(data: Map<String, Any?>, keys: List<String>): Boolean {
        for (key in keys) {
            when (val raw = data[key]) {
                is Boolean -> return raw
                is Number -> return raw.toInt() != 0
                is String -> {
                    val norm = raw.trim().lowercase(Locale.US)
                    if (norm in setOf("false", "0", "no", "inactive", "disabled", "unpublished")) return false
                    if (norm in setOf("true", "1", "yes", "active", "enabled", "published")) return true
                }
            }
        }
        return true
    }

    fun parseExamControlItem(docId: String, data: Map<String, Any?>): RemoteExamControlItem {
        val examId = firstNonBlankString(data, listOf("examId", "rawExamId", "id")) ?: docId
        val courseId = firstNonBlankString(data, listOf("courseId", "examCourseId")) ?: ""
        val title = firstNonBlankString(data, listOf("title", "examTitle", "name")) ?: ""
        val hasExplicitDate = data.containsKey("runningDate") ||
            data.containsKey("examDate") ||
            data.containsKey("scheduledDate") ||
            data.containsKey("date")
        val examDate = firstNonBlankString(data, listOf("runningDate", "examDate", "scheduledDate", "date"))
        val rawStatus = firstNonBlankString(data, listOf("examStatus", "lifecycleStatus", "status"))
        val lifecycleStatus = rawStatus?.takeIf { it.trim().lowercase(Locale.US) in lifecycleExamStatuses }
        val startTime = firstNonBlankString(data, listOf("startTime", "startsAt"))
        val endTime = firstNonBlankString(data, listOf("endTime", "endsAt"))
        val duration = extractPositiveInt(data, listOf("durationMinutes", "duration"))
        val marksPerQuestion = extractDouble(
            data,
            listOf("marksPerQuestion", "markPerQuestion", "marksPerQ", "markPerQ")
        )?.takeIf { it > 0.0 }
        val negativeMarkPerWrong = extractDouble(
            data,
            listOf("negativeMark", "negativeMarks", "negativeMarkPerWrong", "negativeMarking", "negMark")
        )?.takeIf { it >= 0.0 }
        val syllabus = firstNonBlankString(data, listOf("syllabus", "description"))
        val instruction = firstNonBlankString(
            data,
            listOf("instruction", "instructions", "examInstruction", "examInstructions", "notice", "guidelines")
        ) ?: ""
        val isPublished = extractBooleanDefaultTrue(data, listOf("isPublished", "published"))
        val updatedAt = extractTimestampMs(data["updatedAt"] ?: data["updatedAtMs"] ?: data["modifiedAt"])

        return RemoteExamControlItem(
            id = docId,
            examId = examId,
            courseId = courseId,
            title = title,
            isActive = isDocActive(data) && isPublished,
            isPublished = isPublished,
            examDate = examDate,
            hasExplicitDate = hasExplicitDate,
            status = lifecycleStatus,
            startTime = startTime,
            endTime = endTime,
            durationMinutes = duration,
            marksPerQuestion = marksPerQuestion,
            negativeMarkPerWrong = negativeMarkPerWrong,
            syllabus = syllabus,
            updatedAt = updatedAt,
            instruction = instruction
        )
    }

    fun normalizeAdImageUrl(rawUrl: String?): String {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotBlank() } ?: return ""
        if (trimmed.contains("drive.google.com", ignoreCase = true) ||
            trimmed.contains("docs.google.com", ignoreCase = true)
        ) {
            val driveId = extractDriveIdFromAny(trimmed)
            if (!driveId.isNullOrBlank()) {
                return "https://drive.google.com/uc?export=view&id=$driveId"
            }
        }
        return trimmed
    }

    fun parsePackageAdItem(docId: String, data: Map<String, Any?>): RemotePackageAdItem? {
        val rawImageUrl = firstNonBlankString(
            data,
            listOf("imageUrl", "bannerUrl", "posterUrl", "photoUrl", "thumbnailUrl", "image", "bannerImageUrl")
        )
        val imageUrl = normalizeAdImageUrl(rawImageUrl)
        val title = firstNonBlankString(
            data,
            listOf("title", "packageTitle", "name", "heading", "displayName")
        ) ?: if (imageUrl.isNotBlank()) "Featured Package" else return null

        val subtitle = firstNonBlankString(
            data,
            listOf("subtitle", "tagline", "caption", "subTitle")
        ) ?: ""

        val badgeText = firstNonBlankString(
            data,
            listOf("badgeText", "badge", "tag", "discountBadge", "label")
        ) ?: ""

        val rawMode = firstNonBlankString(
            data,
            listOf("bannerMode", "mode", "adType", "templateMode")
        )?.lowercase(Locale.US) ?: "auto"
        val bannerMode = when (rawMode) {
            "image", "custom_image", "uploaded", "poster" -> "image"
            "template", "auto_template", "generated", "card" -> "template"
            else -> "auto"
        }

        val features = extractFeatureList(data)
        val priceText = extractPriceString(data, listOf("priceText", "price", "offerPrice", "salePrice", "discountedPrice"))
        val originalPriceText = extractPriceString(data, listOf("originalPriceText", "originalPrice", "regularPrice", "mrp"))
        val accentColorHex = firstNonBlankString(
            data,
            listOf("accentColorHex", "accentColor", "themeColor", "colorHex", "color")
        ) ?: ""
        val ctaLabel = firstNonBlankString(
            data,
            listOf("ctaLabel", "buttonText", "ctaText", "actionLabel")
        ) ?: "View Details"
        val targetRoute = firstNonBlankString(
            data,
            listOf("targetRoute", "destinationRoute", "navigateTo", "route")
        ) ?: ""
        val actionUrl = firstNonBlankString(
            data,
            listOf("actionUrl", "linkUrl", "checkoutUrl", "externalUrl", "url", "link")
        ) ?: ""
        val description = firstNonBlankString(
            data,
            listOf("description", "details", "summary")
        ) ?: ""
        val displayOrder = (data["displayOrder"] as? Number)?.toInt()
            ?: (data["order"] as? Number)?.toInt()
            ?: (data["sortOrder"] as? Number)?.toInt()
            ?: (data["priority"] as? Number)?.toInt()
            ?: 0
        val updatedAt = extractTimestampMs(
            data["updatedAt"] ?: data["updatedAtMs"] ?: data["modifiedAt"] ?: data["createdAt"]
        )
        val bundleItems = extractBundleItems(data)
        val courseIds = (extractIdList(
            data,
            listOf("includedCourseIds", "courseIds", "selectedCourseIds", "courses", "courseCatalogIds")
        ) + bundleItems.filter { it.type == "course" }.mapNotNull { it.effectiveId.takeIf(String::isNotBlank) }).distinct()
        val qbIds = (extractIdList(
            data,
            listOf("includedQbIds", "qbIds", "selectedQbIds", "qbs", "questionBankIds", "qbCatalogIds", "questionBanks")
        ) + bundleItems.filter { it.type == "qb" }.mapNotNull { it.effectiveId.takeIf(String::isNotBlank) }).distinct()
        val examCourseIds = (extractIdList(
            data,
            listOf("includedExamCourseIds", "examCourseIds", "selectedExamCourseIds", "examCourses", "examCatalogIds", "batchIds")
        ) + bundleItems.filter { it.type == "exam_course" }.mapNotNull { it.effectiveId.takeIf(String::isNotBlank) }).distinct()
        val examIds = (extractIdList(
            data,
            listOf("includedExamIds", "examIds", "selectedExamIds", "exams")
        ) + bundleItems.filter { it.type == "exam" }.mapNotNull { it.effectiveId.takeIf(String::isNotBlank) }).distinct()

        return RemotePackageAdItem(
            id = docId,
            title = title,
            subtitle = subtitle,
            badgeText = badgeText,
            bannerMode = bannerMode,
            imageUrl = imageUrl,
            features = features,
            priceText = priceText,
            originalPriceText = originalPriceText,
            accentColorHex = accentColorHex,
            ctaLabel = ctaLabel,
            targetRoute = targetRoute,
            actionUrl = actionUrl,
            description = description,
            displayOrder = displayOrder,
            isActive = isDocActive(data),
            updatedAt = updatedAt,
            courseIds = courseIds,
            qbIds = qbIds,
            examCourseIds = examCourseIds,
            examIds = examIds,
            bundleItems = bundleItems
        )
    }

    fun extractBundleItems(data: Map<String, Any?>): List<PackageBundleItem> {
        val result = mutableListOf<PackageBundleItem>()
        fun normalizeItemType(raw: String?): String {
            val clean = raw?.trim()?.lowercase(Locale.US)?.replace("-", "_") ?: return ""
            return when {
                clean == "exam_course" || clean == "examcourse" || clean == "exam_batch" || clean == "batch" -> "exam_course"
                clean == "exam" || clean == "exams" -> "exam"
                clean == "qb" || clean == "qbank" || clean.contains("question") -> "qb"
                clean == "course" || clean == "courses" || clean.contains("vocab") -> "course"
                else -> clean
            }
        }
        fun parseMapEntry(rawMap: Map<*, *>, defaultType: String = "") {
            val id = (rawMap["id"] ?: rawMap["catalogId"] ?: rawMap["qbId"] ?: rawMap["examCourseId"] ?: rawMap["examId"] ?: rawMap["courseId"])
                ?.toString()?.trim().orEmpty()
            val courseId = (rawMap["courseId"] ?: rawMap["id"])?.toString()?.trim().orEmpty()
            val title = (rawMap["title"] ?: rawMap["courseTitle"] ?: rawMap["name"])?.toString()?.trim().orEmpty()
            val name = (rawMap["name"] ?: rawMap["title"])?.toString()?.trim().orEmpty()
            val courseKey = (rawMap["courseKey"] ?: rawMap["key"] ?: rawMap["slug"])?.toString()?.trim().orEmpty()
            val driveFileId = (rawMap["driveFileId"] ?: rawMap["fileId"])?.toString()?.trim().orEmpty()
            val type = normalizeItemType((rawMap["type"] ?: rawMap["module"] ?: rawMap["kind"] ?: rawMap["category"])?.toString())
                .ifBlank { defaultType }
            if (id.isNotBlank() || courseId.isNotBlank() || title.isNotBlank() || driveFileId.isNotBlank()) {
                result.add(
                    PackageBundleItem(
                        id = id.ifBlank { courseId },
                        type = type,
                        courseId = courseId.ifBlank { id },
                        title = title.ifBlank { name },
                        name = name.ifBlank { title },
                        courseKey = courseKey,
                        driveFileId = driveFileId
                    )
                )
            }
        }
        for (key in listOf("bundleItems", "packageItems", "modules", "includedItems", "items")) {
            when (val raw = data[key]) {
                is List<*> -> {
                    val mapElems = raw.filterIsInstance<Map<*, *>>()
                    if (mapElems.isNotEmpty()) {
                        mapElems.forEach { parseMapEntry(it) }
                        if (result.isNotEmpty()) return result
                    }
                }
                is Map<*, *> -> {
                    (raw["courses"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { parseMapEntry(it, "course") }
                    (raw["qbs"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { parseMapEntry(it, "qb") }
                    (raw["questionBanks"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { parseMapEntry(it, "qb") }
                    (raw["examCourses"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { parseMapEntry(it, "exam_course") }
                    (raw["exams"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { parseMapEntry(it, "exam") }
                    if (result.isNotEmpty()) return result
                }
                is String -> {
                    val trimmed = raw.trim()
                    if (trimmed.startsWith("[")) {
                        try {
                            val arr = JSONArray(trimmed)
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val id = obj.optString("id", obj.optString("courseId", "")).trim()
                                val cId = obj.optString("courseId", id).trim()
                                val t = obj.optString("title", obj.optString("name", "")).trim()
                                val n = obj.optString("name", t).trim()
                                val ck = obj.optString("courseKey", obj.optString("key", "")).trim()
                                val dfId = obj.optString("driveFileId", obj.optString("fileId", "")).trim()
                                val tp = normalizeItemType(obj.optString("type", obj.optString("module", "")))
                                if (id.isNotBlank() || cId.isNotBlank() || t.isNotBlank() || dfId.isNotBlank()) {
                                    result.add(PackageBundleItem(id, tp, cId, t, n, ck, dfId))
                                }
                            }
                            if (result.isNotEmpty()) return result
                        } catch (_: Exception) {}
                    }
                }
            }
        }
        return result
    }

    fun parsePackageEntitlements(data: Map<String, Any?>?): PackageEntitlements {
        if (data == null || data.isEmpty()) return PackageEntitlements()
        return PackageEntitlements(
            activePackageIds = extractIdList(data, listOf("activePackageIds", "packageIds", "enrolledPackageIds")).toSet(),
            unlockedCourseIds = extractIdList(data, listOf("unlockedCourseIds", "courseIds", "includedCourseIds")).toSet(),
            unlockedCourseKeys = extractIdList(data, listOf("unlockedCourseKeys", "courseKeys"))
                .mapNotNull { normalizeCourseKey(it).takeIf(String::isNotBlank) }
                .toSet(),
            unlockedCourseDriveFileIds = extractIdList(data, listOf("unlockedCourseDriveFileIds", "courseDriveFileIds")).toSet(),
            unlockedQbIds = extractIdList(data, listOf("unlockedQbIds", "qbIds", "questionBankIds", "includedQbIds")).toSet(),
            unlockedQbDriveFileIds = extractIdList(data, listOf("unlockedQbDriveFileIds", "qbDriveFileIds")).toSet(),
            unlockedExamCourseIds = extractIdList(data, listOf("unlockedExamCourseIds", "examCourseIds", "includedExamCourseIds")).toSet(),
            unlockedExamIds = extractIdList(data, listOf("unlockedExamIds", "examIds", "includedExamIds")).toSet(),
            updatedAt = extractTimestampMs(data["updatedAt"] ?: data["updatedAtMs"] ?: data["syncedAt"])
        )
    }

    private val approvedEnrollmentStatusSet = setOf(
        "active", "approved", "verified", "enrolled", "completed", "paid", "success", "granted"
    )

    private val rejectedOrPendingEnrollmentStatusSet = setOf(
        "pending", "submitted", "under_review", "review", "waiting", "queued",
        "rejected", "declined", "revoked", "cancelled", "canceled", "expired",
        "inactive", "failed", "unpaid"
    )

    fun parseApprovedPackageEnrollmentDoc(docId: String, data: Map<String, Any?>?): PackageEntitlements? {
        if (data == null || data.isEmpty()) return null
        if (!isDocActive(data)) return null
        val rawStatus = firstNonBlankString(
            data,
            listOf("status", "approvalStatus", "paymentStatus", "enrollmentStatus", "state")
        )?.lowercase(Locale.US) ?: ""
        if (rawStatus in rejectedOrPendingEnrollmentStatusSet) return null
        val approvedByFlag = (data["isApproved"] as? Boolean == true) ||
            (data["approved"] as? Boolean == true) ||
            (data["isActive"] as? Boolean == true) ||
            (data["isEnrolled"] as? Boolean == true)
        val isApproved = if (rawStatus.isNotBlank()) {
            rawStatus in approvedEnrollmentStatusSet
        } else {
            approvedByFlag
        }
        if (!isApproved) return null

        val base = parsePackageEntitlements(data)
        val pkgIds = (base.activePackageIds + listOfNotNull(
            firstNonBlankString(data, listOf("packageId", "pkgId", "adPackageId")),
            if (docId.startsWith("pkg_")) docId else null
        )).toSet()
        val bundleItems = extractBundleItems(data)
        val courseIds = base.unlockedCourseIds.toMutableSet()
        val courseKeys = base.unlockedCourseKeys.toMutableSet()
        val courseDriveIds = base.unlockedCourseDriveFileIds.toMutableSet()
        val qbIds = base.unlockedQbIds.toMutableSet()
        val qbDriveIds = base.unlockedQbDriveFileIds.toMutableSet()
        val examCourseIds = base.unlockedExamCourseIds.toMutableSet()
        val examIds = base.unlockedExamIds.toMutableSet()

        bundleItems.forEach { b ->
            val rawKey = b.courseKey.ifBlank { b.effectiveTitle }
            when (b.type) {
                "course" -> {
                    if (b.effectiveId.isNotBlank()) courseIds.add(b.effectiveId)
                    if (b.driveFileId.isNotBlank()) courseDriveIds.add(b.driveFileId)
                    normalizeCourseKey(rawKey).takeIf { it.isNotBlank() }?.let { courseKeys.add(it) }
                }
                "qb" -> {
                    if (b.effectiveId.isNotBlank()) qbIds.add(b.effectiveId)
                    if (b.driveFileId.isNotBlank()) qbDriveIds.add(b.driveFileId)
                }
                "exam_course" -> if (b.effectiveId.isNotBlank()) examCourseIds.add(b.effectiveId)
                "exam" -> if (b.effectiveId.isNotBlank()) examIds.add(b.effectiveId)
            }
        }
        return base.copy(
            activePackageIds = pkgIds,
            unlockedCourseIds = courseIds,
            unlockedCourseKeys = courseKeys,
            unlockedCourseDriveFileIds = courseDriveIds,
            unlockedQbIds = qbIds,
            unlockedQbDriveFileIds = qbDriveIds,
            unlockedExamCourseIds = examCourseIds,
            unlockedExamIds = examIds
        )
    }

    private fun extractIdList(data: Map<String, Any?>, keys: List<String>): List<String> {
        val collected = mutableListOf<String>()
        for (key in keys) {
            when (val raw = data[key]) {
                is List<*> -> {
                    raw.forEach { elem ->
                        when (elem) {
                            is String -> elem.trim().takeIf { it.isNotEmpty() }?.let { collected.add(it) }
                            is Map<*, *> -> {
                                val idVal = (elem["id"] ?: elem["catalogId"] ?: elem["courseId"] ?: elem["examCourseId"] ?: elem["examId"] ?: elem["driveFileId"])
                                    ?.toString()?.trim()
                                if (!idVal.isNullOrEmpty()) collected.add(idVal)
                            }
                        }
                    }
                    if (collected.isNotEmpty()) return collected.distinct()
                }
                is String -> {
                    if (raw.isNotBlank()) {
                        val trimmed = raw.trim()
                        if (trimmed.startsWith("[")) {
                            try {
                                val arr = JSONArray(trimmed)
                                for (i in 0 until arr.length()) {
                                    arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { collected.add(it) }
                                }
                            } catch (_: Exception) {}
                        }
                        if (collected.isEmpty()) {
                            trimmed.split(',', '\n', '|')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .let { collected.addAll(it) }
                        }
                        if (collected.isNotEmpty()) return collected.distinct()
                    }
                }
            }
        }
        return collected.distinct()
    }

    private fun extractFeatureList(data: Map<String, Any?>): List<String> {
        val keys = listOf("features", "includedFeatures", "items", "highlights", "featureList")
        val collected = mutableListOf<String>()
        for (key in keys) {
            when (val raw = data[key]) {
                is List<*> -> {
                    raw.forEach { elem ->
                        when (elem) {
                            is String -> elem.trim().takeIf { it.isNotEmpty() }?.let { collected.add(it) }
                            is Map<*, *> -> {
                                val text = (elem["label"] ?: elem["title"] ?: elem["name"] ?: elem["text"])?.toString()?.trim()
                                if (!text.isNullOrEmpty()) collected.add(text)
                            }
                        }
                    }
                    if (collected.isNotEmpty()) return collected.distinct()
                }
                is String -> {
                    if (raw.isNotBlank()) {
                        val trimmed = raw.trim()
                        if (trimmed.startsWith("[")) {
                            try {
                                val arr = JSONArray(trimmed)
                                for (i in 0 until arr.length()) {
                                    arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { collected.add(it) }
                                }
                            } catch (_: Exception) {}
                        }
                        if (collected.isEmpty()) {
                            trimmed.split(',', '\n', '•', '|')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .let { collected.addAll(it) }
                        }
                        if (collected.isNotEmpty()) return collected.distinct()
                    }
                }
            }
        }
        // Fallback boolean feature toggles if admin form writes booleans
        val boolMap = listOf(
            "includeCourses" to "Courses",
            "includeQb" to "Question Bank",
            "includeQuestionBank" to "Question Bank",
            "includeExams" to "Exams",
            "includeBooks" to "eBooks",
            "includeArticles" to "Articles"
        )
        for ((k, label) in boolMap) {
            if (data[k] as? Boolean == true) collected.add(label)
        }
        return collected.distinct()
    }

    private fun extractPriceString(data: Map<String, Any?>, keys: List<String>): String {
        for (key in keys) {
            when (val raw = data[key]) {
                is String -> if (raw.isNotBlank()) return raw.trim()
                is Number -> {
                    val d = raw.toDouble()
                    if (d <= 0.0) return "Free"
                    return if (d % 1.0 == 0.0) "৳${d.toInt()}" else "৳$d"
                }
            }
        }
        return ""
    }

    private fun firstNonBlankString(data: Map<String, Any?>, keys: List<String>): String? {
        for (key in keys) {
            val value = data[key] as? String
            if (!value.isNullOrBlank()) return value.trim()
        }
        return null
    }

    private fun extractLong(data: Map<String, Any?>, keys: List<String>): Long {
        for (key in keys) {
            val raw = data[key]
            when (raw) {
                is Number -> return raw.toLong()
                is String -> raw.trim().toLongOrNull()?.let { return it }
            }
        }
        return 0L
    }

    private fun extractStructuredJson(data: Map<String, Any?>, keys: List<String>): String {
        for (key in keys) {
            when (val raw = data[key]) {
                is String -> if (raw.isNotBlank()) return raw.trim()
                is Map<*, *> -> if (raw.isNotEmpty()) return anyToJsonValue(raw).toString()
                is List<*> -> if (raw.isNotEmpty()) return anyToJsonValue(raw).toString()
            }
        }
        return ""
    }

    private fun anyToJsonValue(value: Any?): Any {
        return when (value) {
            null -> JSONObject.NULL
            is Map<*, *> -> JSONObject().apply {
                value.forEach { (k, v) ->
                    if (k != null) put(k.toString(), anyToJsonValue(v))
                }
            }
            is List<*> -> JSONArray().apply {
                value.forEach { item -> put(anyToJsonValue(item)) }
            }
            is Boolean, is Number, is String -> value
            else -> value.toString()
        }
    }

    private fun extractTimestampMs(raw: Any?): Long {
        return when (raw) {
            is Number -> raw.toLong()
            is com.google.firebase.Timestamp -> raw.toDate().time
            is String -> {
                val trimmed = raw.trim()
                trimmed.toLongOrNull() ?: parseIsoTimestampMs(trimmed)
            }
            else -> 0L
        }
    }

    private fun parseIsoTimestampMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = true
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                sdf.parse(raw)?.time?.let { return it }
            } catch (_: Exception) {
            }
        }
        return 0L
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
        val cleanCourseId = course.id.trim().removePrefix("exam_course_").lowercase(Locale.US)
        val itemIdNorm = item.id.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\u0980-\\u09FF]+"), "_").trim('_')
            .removePrefix("exam_course_")
        val excelIdNorm = item.excelCourseId.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\u0980-\\u09FF]+"), "_").trim('_')
            .removePrefix("exam_course_")

        // 1. Exact ID match always wins (survives course renames on Website)
        if (course.id == item.id) return true
        if (itemIdNorm.isNotBlank() && cleanCourseId == itemIdNorm) return true
        if (excelIdNorm.isNotBlank() && (course.id == item.excelCourseId || cleanCourseId == excelIdNorm)) {
            return true
        }

        val normCourse = AdminCatalogParser.normalizeComparableTitle(course.title)
        val normItem = AdminCatalogParser.normalizeComparableTitle(item.title)

        // 2. If both course and remote item carry distinct explicit exam_course_* IDs and distinct titles,
        // never cross-match them via stale links or a shared spreadsheet URL.
        val hasExplicitCoursePrefix = course.id.startsWith("exam_course_")
        val hasExplicitRemoteId = item.id.startsWith("exam_course_") || excelIdNorm.isNotBlank()
        if (hasExplicitCoursePrefix && hasExplicitRemoteId &&
            normCourse.isNotBlank() && normItem.isNotBlank() && normCourse != normItem
        ) {
            return false
        }

        // 3. Explicit catalogId link (survives renames)
        if (linkMeta != null && linkMeta.catalogId.isNotBlank()) {
            return linkMeta.catalogId == item.id
        }

        // 4. Exact title match
        if (normCourse.isNotBlank() && normItem.isNotBlank()) {
            if (normCourse == normItem) return true
            // Different non-blank titles must NOT cross-match on shared Drive fileId/URL
            return false
        }

        val normFile = AdminCatalogParser.normalizeComparableTitle(item.fileName)
        val normCourseFile = AdminCatalogParser.normalizeComparableTitle(course.sourceFileName)
        if (normCourse.isNotBlank() && normFile.isNotBlank() && normCourse == normFile) return true
        if (normCourseFile.isNotBlank() && normFile.isNotBlank() && normCourseFile == normFile) return true

        val refDriveId = AdminCatalogParser.extractDriveIdFromAny(course.sourceUrl)
        val allSourceDriveIds = (listOf(item.driveFileId) + item.sourceFiles.map { it.driveFileId })
            .filter { it.isNotBlank() }
        if (!refDriveId.isNullOrBlank() && refDriveId in allSourceDriveIds) {
            return true
        }
        val allSourceUrls = (listOf(item.sourceUrl) + item.sourceFiles.map { it.sourceUrl })
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (course.sourceUrl.isNotBlank() && course.sourceUrl.trim() in allSourceUrls) {
            return true
        }
        return false
    }

    fun filterVisibleCourses(
        localCourses: List<CourseEntity>,
        state: AdminVisibilityState,
        courseLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedCourseIds: Set<String> = emptySet(),
        fallbackBlockedCourseIds: Set<String> = emptySet(),
        wordCountsByCourseId: Map<String, Int> = emptyMap(),
        progressScoresByCourseId: Map<String, Int> = emptyMap()
    ): List<CourseEntity> {
        val rawVisible = if (!state.hasContentCatalogLoaded) {
            if (fallbackAllowedCourseIds.isEmpty()) emptyList()
            else localCourses.filter { it.id in fallbackAllowedCourseIds && it.id !in fallbackBlockedCourseIds }
        } else {
            val active = state.activeCourses
            val inactive = state.inactiveCourses
            localCourses.filter { course ->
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
        if (rawVisible.size <= 1) return rawVisible

        val ranked = rawVisible.sortedWith(
            compareByDescending<CourseEntity> { progressScoresByCourseId[it.id] ?: 0 }
                .thenByDescending { wordCountsByCourseId[it.id] ?: 0 }
                .thenByDescending { if ((wordCountsByCourseId[it.id] ?: 0) > 0) 1 else 0 }
                .thenByDescending { if (courseLinks[it.id]?.catalogId?.isNotBlank() == true) 1 else 0 }
                .thenByDescending { if (it.id.startsWith("cat_c_")) 1 else 0 }
                .thenByDescending { it.createdAt }
        )
        val seenKeys = HashSet<String>()
        val deduped = ArrayList<CourseEntity>(ranked.size)
        for (course in ranked) {
            val meta = courseLinks[course.id]
            val catalogKey = meta?.catalogId?.takeIf { it.isNotBlank() }?.let { "cat:$it" }
            val driveKey = (meta?.driveFileId?.takeIf { it.isNotBlank() }
                ?: AdminCatalogParser.extractDriveIdFromAny(course.description))
                ?.takeIf { it.isNotBlank() }
                ?.let { "drive:$it" }
            val titleKey = AdminCatalogParser.normalizeComparableTitle(course.title)
                .takeIf { it.isNotBlank() }
                ?.let { "title:$it" }
            val keys = listOfNotNull(catalogKey, driveKey, titleKey).ifEmpty { listOf("id:${course.id}") }
            if (keys.any { it in seenKeys }) continue
            seenKeys.addAll(keys)
            deduped.add(course)
        }
        return deduped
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
        val rawVisible = if (!state.hasContentCatalogLoaded) {
            if (fallbackAllowedBookIds.isEmpty()) emptyList()
            else allBooks.filter { it.id in fallbackAllowedBookIds }
        } else {
            val active = state.activeBooks
            val inactive = state.inactiveBooks
            allBooks.filter { book ->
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
        if (rawVisible.size <= 1) return rawVisible

        val ranked = rawVisible.sortedWith(
            compareByDescending<BookEntity> { it.indexStatus == "ready" }
                .thenByDescending { it.totalPages > 0 }
                .thenByDescending { it.sourceType == "catalog" }
                .thenByDescending { it.lastReadPage }
                .thenByDescending { it.lastOpenedAt }
                .thenByDescending { it.importedAt }
        )
        val seenKeys = HashSet<String>()
        val deduped = ArrayList<BookEntity>(ranked.size)
        for (book in ranked) {
            val driveKey = AdminCatalogParser.extractDriveIdFromAny(book.sourceRef)
                ?.takeIf { it.isNotBlank() }
                ?.let { "drive:$it" }
            val catalogKey = bookLinks[book.id]?.catalogId
                ?.takeIf { it.isNotBlank() }
                ?.let { "cat:$it" }
            val titleKey = AdminCatalogParser.normalizeComparableTitle(book.title)
                .takeIf { it.isNotBlank() }
                ?.let { "title:$it" }
            val keys = listOfNotNull(driveKey, catalogKey, titleKey).ifEmpty { listOf("id:${book.id}") }
            if (keys.any { it in seenKeys }) continue
            seenKeys.addAll(keys)
            deduped.add(book)
        }
        return deduped
    }

    private fun isUserPersonalArticle(article: ArticleEntity, linkMeta: CatalogLinkMetadata?): Boolean {
        if (linkMeta != null && linkMeta.catalogId.isNotBlank()) return false
        if (article.id.startsWith("cat_art_") || article.id.startsWith("art_sample_")) return false
        if (article.sourceUrl.startsWith("catalog:")) return false
        return article.id.startsWith("user_art_")
    }

    fun filterVisibleArticles(
        allArticles: List<ArticleEntity>,
        state: AdminVisibilityState,
        articleLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        fallbackAllowedArticleIds: Set<String> = emptySet()
    ): List<ArticleEntity> {
        return allArticles.filter { article ->
            val meta = articleLinks[article.id]
            // Always keep user-added personal articles (added via URL link or paste text) visible
            if (isUserPersonalArticle(article, meta)) {
                return@filter true
            }
            if (!state.hasContentCatalogLoaded) {
                return@filter article.id in fallbackAllowedArticleIds
            }
            val active = state.activeArticles
            val inactive = state.inactiveArticles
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

    fun findMatchingExamControl(
        exam: ExamEntity,
        controls: List<RemoteExamControlItem>
    ): RemoteExamControlItem? {
        if (controls.isEmpty()) return null
        val examCids = exam.effectiveCourseIds()
        return controls.firstOrNull { ctrl ->
            ctrl.id == exam.id ||
                ctrl.examId == exam.id ||
                ctrl.id == sanitizeForId(exam.id)
        } ?: controls.firstOrNull { ctrl ->
            ctrl.title.isNotBlank() &&
                AdminCatalogParser.normalizeComparableTitle(ctrl.title) ==
                AdminCatalogParser.normalizeComparableTitle(exam.title) &&
                (ctrl.courseId.isBlank() || ctrl.courseId in examCids || examCids.any { PackageAccessResolver.anyIdMatches(ctrl.courseId, listOf(it)) })
        }
    }

    fun applyExamControlPatch(
        exam: ExamEntity,
        matchedControl: RemoteExamControlItem
    ): ExamEntity {
        val patchedDate = when {
            !matchedControl.examDate.isNullOrBlank() -> matchedControl.examDate
            matchedControl.hasExplicitDate -> ""
            else -> exam.examDate
        }
        val patchedMarksPerQ = matchedControl.marksPerQuestion?.takeIf { it > 0.0 } ?: exam.marksPerQuestion
        val patchedNegativeMark = matchedControl.negativeMarkPerWrong?.takeIf { it >= 0.0 } ?: exam.negativeMarkPerWrong
        val patchedTotalMarks = if (matchedControl.marksPerQuestion != null && exam.questionCount > 0) {
            ((exam.questionCount * patchedMarksPerQ) * 100.0).roundToInt() / 100.0
        } else {
            exam.totalMarks
        }
        val patchedPassMarks = if (matchedControl.marksPerQuestion != null && exam.questionCount > 0 && patchedTotalMarks > 0.0) {
            val ratio = if (exam.totalMarks > 0.0 && exam.passMarks > 0.0) (exam.passMarks / exam.totalMarks) else 0.40
            ((patchedTotalMarks * ratio) * 100.0).roundToInt() / 100.0
        } else {
            exam.passMarks
        }
        return exam.copy(
            title = matchedControl.title.ifBlank { null } ?: exam.title,
            examDate = patchedDate,
            status = matchedControl.status?.ifBlank { null } ?: exam.status,
            startTime = matchedControl.startTime?.ifBlank { null } ?: exam.startTime,
            endTime = matchedControl.endTime?.ifBlank { null } ?: exam.endTime,
            durationMinutes = matchedControl.durationMinutes ?: exam.durationMinutes,
            marksPerQuestion = patchedMarksPerQ,
            negativeMarkPerWrong = patchedNegativeMark,
            totalMarks = patchedTotalMarks,
            passMarks = patchedPassMarks,
            syllabus = matchedControl.syllabus?.ifBlank { null } ?: exam.syllabus,
            instruction = matchedControl.instruction.ifBlank { null } ?: exam.instruction
        )
    }

    fun filterAndPatchVisibleExams(
        localExams: List<ExamEntity>,
        visibleExamCourses: List<ExamCourseEntity>,
        state: AdminVisibilityState
    ): List<ExamEntity> {
        val visibleCourseIds = visibleExamCourses.map { it.id }.toSet()
        if (visibleCourseIds.isEmpty()) return emptyList()

        val controls = state.examControls
        return localExams.mapNotNull { exam ->
            val examCids = exam.effectiveCourseIds()
            val matchesVisible = examCids.any { cid ->
                cid in visibleCourseIds || visibleCourseIds.any { vcId ->
                    PackageAccessResolver.anyIdMatches(vcId, listOf(cid))
                }
            }
            if (!matchesVisible) return@mapNotNull null

            val matchedControl = findMatchingExamControl(exam, controls)
            if (matchedControl != null && (!matchedControl.isActive || !matchedControl.isPublished)) {
                return@mapNotNull null
            }

            if (matchedControl != null) {
                applyExamControlPatch(exam, matchedControl)
            } else {
                exam
            }
        }
    }

    private fun sanitizeForId(raw: String): String =
        raw.replace("/", "_").replace("..", "_").trim()
}

data class AccessibleBundleKeys(
    val courseIds: Set<String> = emptySet(),
    val courseKeys: Set<String> = emptySet(),
    val courseDriveFileIds: Set<String> = emptySet(),
    val qbIds: Set<String> = emptySet(),
    val qbDriveFileIds: Set<String> = emptySet(),
    val examCourseIds: Set<String> = emptySet(),
    val examIds: Set<String> = emptySet()
)

data class PackageBundleBreakdown(
    val courseNames: List<String> = emptyList(),
    val qbNames: List<String> = emptyList(),
    val examCourseNames: List<String> = emptyList(),
    val totalExamCount: Int = 0
) {
    val courseCount: Int get() = courseNames.size
    val qbCount: Int get() = qbNames.size
    val examCourseCount: Int get() = examCourseNames.size

    fun summaryPills(): List<String> = buildList {
        if (courseCount > 0) add("$courseCount ${if (courseCount == 1) "Course" else "Courses"}")
        if (qbCount > 0) add("$qbCount ${if (qbCount == 1) "Question bank" else "Question banks"}")
        if (totalExamCount > 0) {
            add("$totalExamCount ${if (totalExamCount == 1) "Exam" else "Exams"}")
        } else if (examCourseCount > 0) {
            add("$examCourseCount ${if (examCourseCount == 1) "Exam course" else "Exam courses"}")
        }
    }
}

/**
 * Resolves whether a Course, Question Bank, or Exam Course is accessible via active Free Packages
 * or unlocked via the student's PackageEntitlements, and computes package breakdown counts/names.
 */
object PackageAccessResolver {

    private fun idVariants(raw: String): Set<String> {
        val clean = raw.trim()
        if (clean.isEmpty()) return emptySet()
        return setOf(
            clean,
            clean.lowercase(Locale.US),
            clean.removePrefix("course_"),
            clean.removePrefix("course_").lowercase(Locale.US),
            clean.removePrefix("exam_course_"),
            clean.removePrefix("exam_course_").lowercase(Locale.US)
        )
    }

    internal fun anyIdMatches(targetId: String, candidates: Collection<String>): Boolean {
        if (candidates.isEmpty() || targetId.isBlank()) return false
        val targetVars = idVariants(targetId)
        for (c in candidates) {
            val cVars = idVariants(c)
            if (targetVars.any { it in cVars }) return true
        }
        return false
    }

    internal fun anyKeyMatches(rawCandidate: String?, normalizedKeys: Set<String>): Boolean {
        if (normalizedKeys.isEmpty() || rawCandidate.isNullOrBlank()) return false
        val norm = AdminCatalogParser.normalizeCourseKey(rawCandidate)
        if (norm.isBlank()) return false
        return normalizedKeys.any { key ->
            key == norm || AdminCatalogParser.normalizeCourseKey(key) == norm
        }
    }

    fun expandEntitlementsWithPackages(
        base: PackageEntitlements,
        packages: List<RemotePackageAdItem>
    ): PackageEntitlements {
        if (base.activePackageIds.isEmpty() || packages.isEmpty()) return base
        val courses = base.unlockedCourseIds.toMutableSet()
        val courseKeys = base.unlockedCourseKeys.toMutableSet()
        val courseDriveIds = base.unlockedCourseDriveFileIds.toMutableSet()
        val qbs = base.unlockedQbIds.toMutableSet()
        val qbDriveIds = base.unlockedQbDriveFileIds.toMutableSet()
        val examCourses = base.unlockedExamCourseIds.toMutableSet()
        val exams = base.unlockedExamIds.toMutableSet()

        packages.filter { it.id in base.activePackageIds }.forEach { pkg ->
            courses.addAll(pkg.courseIds)
            qbs.addAll(pkg.qbIds)
            examCourses.addAll(pkg.examCourseIds)
            exams.addAll(pkg.examIds)
            pkg.bundleItems.forEach { b ->
                val rawKey = b.courseKey.ifBlank { b.effectiveTitle }
                when (b.type) {
                    "course" -> {
                        if (b.effectiveId.isNotBlank()) courses.add(b.effectiveId)
                        if (b.driveFileId.isNotBlank()) courseDriveIds.add(b.driveFileId)
                        AdminCatalogParser.normalizeCourseKey(rawKey).takeIf(String::isNotBlank)?.let { courseKeys.add(it) }
                    }
                    "qb" -> {
                        if (b.effectiveId.isNotBlank()) qbs.add(b.effectiveId)
                        if (b.driveFileId.isNotBlank()) qbDriveIds.add(b.driveFileId)
                    }
                    "exam_course" -> if (b.effectiveId.isNotBlank()) examCourses.add(b.effectiveId)
                    "exam" -> if (b.effectiveId.isNotBlank()) exams.add(b.effectiveId)
                }
            }
        }
        return base.copy(
            unlockedCourseIds = courses,
            unlockedCourseKeys = courseKeys,
            unlockedCourseDriveFileIds = courseDriveIds,
            unlockedQbIds = qbs,
            unlockedQbDriveFileIds = qbDriveIds,
            unlockedExamCourseIds = examCourses,
            unlockedExamIds = exams
        )
    }

    /**
     * Combines all IDs, DriveFileIds, and CourseKeys from active Free Packages AND user-entitled/purchased packages.
     * Any course, question bank, or exam outside this set stays hidden to the user.
     */
    fun collectAccessibleKeys(
        packages: List<RemotePackageAdItem>,
        entitlements: PackageEntitlements
    ): AccessibleBundleKeys {
        val expanded = expandEntitlementsWithPackages(entitlements, packages)
        val courses = (expanded.unlockedCourseIds + expanded.directEnrolledCourseIds).toMutableSet()
        val courseKeys = expanded.unlockedCourseKeys
            .mapNotNull { AdminCatalogParser.normalizeCourseKey(it).takeIf(String::isNotBlank) }
            .toMutableSet()
        val courseDriveIds = expanded.unlockedCourseDriveFileIds.toMutableSet()
        val qbs = expanded.unlockedQbIds.toMutableSet()
        val qbDriveIds = expanded.unlockedQbDriveFileIds.toMutableSet()
        val examCourses = (expanded.unlockedExamCourseIds + expanded.directEnrolledExamCourseIds).toMutableSet()
        val exams = expanded.unlockedExamIds.toMutableSet()

        packages.filter { it.isActive && it.isFreePackage }.forEach { freePkg ->
            courses.addAll(freePkg.courseIds)
            qbs.addAll(freePkg.qbIds)
            examCourses.addAll(freePkg.examCourseIds)
            exams.addAll(freePkg.examIds)
            freePkg.bundleItems.forEach { b ->
                val rawKey = b.courseKey.ifBlank { b.effectiveTitle }
                when (b.type) {
                    "course" -> {
                        if (b.effectiveId.isNotBlank()) courses.add(b.effectiveId)
                        if (b.driveFileId.isNotBlank()) courseDriveIds.add(b.driveFileId)
                        AdminCatalogParser.normalizeCourseKey(rawKey).takeIf(String::isNotBlank)?.let { courseKeys.add(it) }
                    }
                    "qb" -> {
                        if (b.effectiveId.isNotBlank()) qbs.add(b.effectiveId)
                        if (b.driveFileId.isNotBlank()) qbDriveIds.add(b.driveFileId)
                    }
                    "exam_course" -> if (b.effectiveId.isNotBlank()) examCourses.add(b.effectiveId)
                    "exam" -> if (b.effectiveId.isNotBlank()) exams.add(b.effectiveId)
                }
            }
        }
        return AccessibleBundleKeys(
            courseIds = courses,
            courseKeys = courseKeys,
            courseDriveFileIds = courseDriveIds,
            qbIds = qbs,
            qbDriveFileIds = qbDriveIds,
            examCourseIds = examCourses,
            examIds = exams
        )
    }

    fun isCourseCatalogItemAccessible(
        item: RemoteCatalogItem,
        accessible: AccessibleBundleKeys
    ): Boolean {
        if (anyIdMatches(item.id, accessible.courseIds)) return true
        if (item.driveFileId.isNotBlank() &&
            (anyIdMatches(item.driveFileId, accessible.courseDriveFileIds) ||
                anyIdMatches(item.driveFileId, accessible.courseIds))
        ) {
            return true
        }
        val keyCandidate = item.courseKey.ifBlank { item.title }
        if (anyKeyMatches(keyCandidate, accessible.courseKeys)) return true
        if (item.courseKey.isNotBlank() && anyKeyMatches(item.title, accessible.courseKeys)) return true
        return false
    }

    fun isQbCatalogItemAccessible(
        item: RemoteCatalogItem,
        accessible: AccessibleBundleKeys
    ): Boolean {
        if (anyIdMatches(item.id, accessible.qbIds)) return true
        if (item.driveFileId.isNotBlank() &&
            (anyIdMatches(item.driveFileId, accessible.qbDriveFileIds) ||
                anyIdMatches(item.driveFileId, accessible.qbIds))
        ) {
            return true
        }
        return false
    }

    fun isExamCourseCatalogItemAccessible(
        item: RemoteExamCourseItem,
        accessible: AccessibleBundleKeys,
        localCourses: List<ExamCourseEntity> = emptyList(),
        examLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        localExams: List<ExamEntity> = emptyList()
    ): Boolean {
        val matchedLocal = if (localCourses.isNotEmpty()) {
            localCourses.firstOrNull { local ->
                AdminVisibilityFilter.matchesExamCourse(local, examLinks[local.id], item)
            }
        } else null
        val keys = (listOfNotNull(
            item.id.takeIf { it.isNotBlank() },
            item.excelCourseId.takeIf { it.isNotBlank() },
            item.driveFileId.takeIf { it.isNotBlank() },
            matchedLocal?.id?.takeIf { it.isNotBlank() }
        ) + item.sourceFiles.mapNotNull { it.driveFileId.takeIf(String::isNotBlank) }).distinct()
        if (keys.any { anyIdMatches(it, accessible.examCourseIds) }) return true
        if (accessible.examIds.isNotEmpty()) {
            if (matchedLocal != null && localExams.isNotEmpty()) {
                if (localExams.any { matchedLocal.id in it.effectiveCourseIds() && anyIdMatches(it.id, accessible.examIds) }) {
                    return true
                }
            }
            if (parsedJsonContainsAnyExamId(item.parsedJson, accessible.examIds)) {
                return true
            }
        }
        return false
    }

    private fun parsedJsonContainsAnyExamId(parsedJson: String, targetExamIds: Set<String>): Boolean {
        if (parsedJson.isBlank() || targetExamIds.isEmpty()) return false
        return try {
            val trimmed = parsedJson.trim()
            val arr = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(trimmed)
                    obj.optJSONArray("exams") ?: obj.optJSONArray("sheets") ?: obj.optJSONArray("papers")
                }
                else -> null
            } ?: return false
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val candidates = listOf(
                    e.optString("id", ""),
                    e.optString("examId", ""),
                    e.optString("rawExamId", "")
                ).filter { it.isNotBlank() }
                if (candidates.any { anyIdMatches(it, targetExamIds) }) return true
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun isLocalCourseAccessible(
        course: CourseEntity,
        linkMeta: CatalogLinkMetadata?,
        state: AdminVisibilityState,
        accessible: AccessibleBundleKeys
    ): Boolean {
        if (state.hasContentCatalogLoaded) {
            val matchedRemote = state.activeCourses.firstOrNull {
                AdminVisibilityFilter.matchesCatalogItem(course.id, course.title, course.description.orEmpty(), linkMeta, it)
            } ?: return false
            return isCourseCatalogItemAccessible(matchedRemote, accessible)
        }
        val localKeys = listOfNotNull(
            course.id.takeIf { it.isNotBlank() },
            linkMeta?.catalogId?.takeIf { it.isNotBlank() }
        )
        if (localKeys.any { anyIdMatches(it, accessible.courseIds) }) return true

        val localDriveIds = listOfNotNull(
            linkMeta?.driveFileId?.takeIf { it.isNotBlank() },
            AdminCatalogParser.extractDriveIdFromAny(course.description)
        )
        if (localDriveIds.any { anyIdMatches(it, accessible.courseDriveFileIds) || anyIdMatches(it, accessible.courseIds) }) {
            return true
        }
        return anyKeyMatches(course.title, accessible.courseKeys)
    }

    fun isLocalQbBankAccessible(
        bankName: String,
        linkMeta: CatalogLinkMetadata?,
        state: AdminVisibilityState,
        accessible: AccessibleBundleKeys
    ): Boolean {
        if (state.hasContentCatalogLoaded) {
            val matchedRemote = state.activeQbFiles.firstOrNull {
                AdminVisibilityFilter.matchesCatalogItem(bankName, bankName, "", linkMeta, it)
            } ?: return false
            return isQbCatalogItemAccessible(matchedRemote, accessible)
        }
        val localKeys = listOfNotNull(
            bankName.takeIf { it.isNotBlank() },
            linkMeta?.catalogId?.takeIf { it.isNotBlank() }
        )
        if (localKeys.any { anyIdMatches(it, accessible.qbIds) }) return true
        val driveId = linkMeta?.driveFileId?.takeIf { it.isNotBlank() }
        return driveId != null && (anyIdMatches(driveId, accessible.qbDriveFileIds) || anyIdMatches(driveId, accessible.qbIds))
    }

    fun isLocalExamCourseAccessible(
        course: ExamCourseEntity,
        linkMeta: CatalogLinkMetadata?,
        state: AdminVisibilityState,
        accessible: AccessibleBundleKeys,
        localExamsForCourse: List<ExamEntity> = emptyList()
    ): Boolean {
        if (state.hasExamCatalogLoaded) {
            val matchedRemote = state.activeExamCourses.firstOrNull {
                AdminVisibilityFilter.matchesExamCourse(course, linkMeta, it)
            } ?: return false
            val keys = (listOfNotNull(
                matchedRemote.id.takeIf { it.isNotBlank() },
                matchedRemote.excelCourseId.takeIf { it.isNotBlank() },
                matchedRemote.driveFileId.takeIf { it.isNotBlank() },
                course.id.takeIf { it.isNotBlank() },
                linkMeta?.catalogId?.takeIf { it.isNotBlank() },
                linkMeta?.driveFileId?.takeIf { it.isNotBlank() }
            ) + matchedRemote.sourceFiles.mapNotNull { it.driveFileId.takeIf(String::isNotBlank) }).distinct()
            if (keys.any { anyIdMatches(it, accessible.examCourseIds) }) return true
            return localExamsForCourse.any { anyIdMatches(it.id, accessible.examIds) }
        }
        val localKeys = listOfNotNull(
            course.id.takeIf { it.isNotBlank() },
            linkMeta?.catalogId?.takeIf { it.isNotBlank() },
            linkMeta?.driveFileId?.takeIf { it.isNotBlank() },
            AdminCatalogParser.extractDriveIdFromAny(course.sourceUrl)
        )
        if (localKeys.any { anyIdMatches(it, accessible.examCourseIds) }) return true
        return localExamsForCourse.any { anyIdMatches(it.id, accessible.examIds) }
    }

    fun isExamEntityAccessible(
        exam: ExamEntity,
        course: ExamCourseEntity?,
        courseLinkMeta: CatalogLinkMetadata?,
        state: AdminVisibilityState,
        accessible: AccessibleBundleKeys
    ): Boolean {
        if (exam.effectiveCourseIds().any { anyIdMatches(it, accessible.examCourseIds) }) {
            return true
        }
        if (course != null) {
            val matchedRemote = if (state.hasExamCatalogLoaded) {
                state.activeExamCourses.firstOrNull {
                    AdminVisibilityFilter.matchesExamCourse(course, courseLinkMeta, it)
                }
            } else null
            val courseKeys = buildList {
                add(course.id)
                courseLinkMeta?.catalogId?.takeIf { it.isNotBlank() }?.let { add(it) }
                courseLinkMeta?.driveFileId?.takeIf { it.isNotBlank() }?.let { add(it) }
                matchedRemote?.let { r ->
                    add(r.id)
                    if (r.excelCourseId.isNotBlank()) add(r.excelCourseId)
                    if (r.driveFileId.isNotBlank()) add(r.driveFileId)
                    r.sourceFiles.forEach { sf ->
                        if (sf.driveFileId.isNotBlank()) add(sf.driveFileId)
                    }
                }
            }
            if (courseKeys.any { anyIdMatches(it, accessible.examCourseIds) }) return true
        }
        return anyIdMatches(exam.id, accessible.examIds)
    }

    fun resolvePackageBreakdown(
        pkg: RemotePackageAdItem,
        activeCourses: List<RemoteCatalogItem>,
        activeQbFiles: List<RemoteCatalogItem>,
        activeExamCourses: List<RemoteExamCourseItem>,
        examControls: List<RemoteExamControlItem> = emptyList(),
        localCourses: List<CourseEntity> = emptyList(),
        localExamCourses: List<ExamCourseEntity> = emptyList(),
        localExams: List<ExamEntity> = emptyList(),
        courseLinks: Map<String, CatalogLinkMetadata> = emptyMap(),
        examLinks: Map<String, CatalogLinkMetadata> = emptyMap()
    ): PackageBundleBreakdown {
        val courseNames = mutableListOf<String>()
        pkg.courseIds.forEach { rawId ->
            val bundleHint = pkg.bundleItems.firstOrNull { it.type == "course" && anyIdMatches(rawId, listOf(it.effectiveId)) }
            val remote = activeCourses.firstOrNull {
                anyIdMatches(rawId, listOfNotNull(it.id, it.driveFileId.takeIf(String::isNotBlank)))
            }
            val local = if (remote == null) {
                localCourses.firstOrNull { c ->
                    anyIdMatches(rawId, listOfNotNull(c.id, courseLinks[c.id]?.catalogId?.takeIf(String::isNotBlank)))
                }
            } else null
            val resolvedTitle = (remote?.title ?: local?.title ?: bundleHint?.effectiveTitle ?: rawId.removePrefix("course_")).trim()
            if (resolvedTitle.isNotEmpty() && resolvedTitle !in courseNames) {
                courseNames.add(resolvedTitle)
            }
        }

        val qbNames = mutableListOf<String>()
        pkg.qbIds.forEach { rawId ->
            val bundleHint = pkg.bundleItems.firstOrNull { it.type == "qb" && anyIdMatches(rawId, listOf(it.effectiveId)) }
            val remote = activeQbFiles.firstOrNull {
                anyIdMatches(rawId, listOfNotNull(it.id, it.driveFileId.takeIf(String::isNotBlank)))
            }
            val resolvedTitle = (remote?.title ?: bundleHint?.effectiveTitle ?: rawId).trim()
            if (resolvedTitle.isNotEmpty() && resolvedTitle !in qbNames) {
                qbNames.add(resolvedTitle)
            }
        }

        val examCourseNames = mutableListOf<String>()
        val coveredLocalExamIds = HashSet<String>()
        var totalExams = 0

        fun isExamActive(exam: ExamEntity): Boolean {
            val examCids = exam.effectiveCourseIds()
            val ctrl = examControls.firstOrNull { c ->
                c.id == exam.id || c.examId == exam.id || c.id == exam.id.replace("/", "_").replace("..", "_").trim()
            } ?: examControls.firstOrNull { c ->
                c.title.isNotBlank() &&
                    AdminCatalogParser.normalizeComparableTitle(c.title) == AdminCatalogParser.normalizeComparableTitle(exam.title) &&
                    (c.courseId.isBlank() || c.courseId in examCids)
            }
            return ctrl == null || (ctrl.isActive && ctrl.isPublished)
        }

        pkg.examCourseIds.forEach { rawId ->
            val bundleHint = pkg.bundleItems.firstOrNull { it.type == "exam_course" && anyIdMatches(rawId, listOf(it.effectiveId)) }
            val remote = activeExamCourses.firstOrNull {
                anyIdMatches(
                    rawId,
                    listOfNotNull(
                        it.id,
                        it.excelCourseId.takeIf(String::isNotBlank),
                        it.driveFileId.takeIf(String::isNotBlank)
                    )
                )
            }
            val local = if (remote != null) {
                localExamCourses.firstOrNull { lc -> AdminVisibilityFilter.matchesExamCourse(lc, examLinks[lc.id], remote) }
            } else {
                localExamCourses.firstOrNull { lc ->
                    anyIdMatches(rawId, listOfNotNull(lc.id, examLinks[lc.id]?.catalogId?.takeIf(String::isNotBlank)))
                }
            }
            val courseTitle = (remote?.title ?: local?.title ?: bundleHint?.effectiveTitle ?: rawId.removePrefix("exam_course_")).trim()
            if (courseTitle.isNotEmpty() && courseTitle !in examCourseNames) {
                examCourseNames.add(courseTitle)
            }
            val activeLocalExams = if (local != null) {
                localExams.filter { local.id in it.effectiveCourseIds() && isExamActive(it) }
            } else emptyList()

            if (activeLocalExams.isNotEmpty()) {
                totalExams += activeLocalExams.size
                activeLocalExams.forEach { coveredLocalExamIds.add(it.id) }
            } else if (remote != null && remote.examCount > 0) {
                totalExams += remote.examCount
            }
        }

        if (pkg.examIds.isNotEmpty()) {
            var extraUncoveredExams = 0
            pkg.examIds.distinct().forEach { rawExamId ->
                val matchedExam = localExams.firstOrNull { anyIdMatches(rawExamId, listOf(it.id)) }
                if (matchedExam != null) {
                    if (matchedExam.id !in coveredLocalExamIds && isExamActive(matchedExam)) {
                        coveredLocalExamIds.add(matchedExam.id)
                        extraUncoveredExams++
                        val parentLocal = localExamCourses.firstOrNull { it.id in matchedExam.effectiveCourseIds() }
                        val parentRemote = if (parentLocal != null) {
                            activeExamCourses.firstOrNull { AdminVisibilityFilter.matchesExamCourse(parentLocal, examLinks[parentLocal.id], it) }
                        } else null
                        val parentTitle = (parentRemote?.title ?: parentLocal?.title).orEmpty().trim()
                        if (parentTitle.isNotEmpty() && parentTitle !in examCourseNames) {
                            examCourseNames.add(parentTitle)
                        }
                    }
                } else if (pkg.examCourseIds.isEmpty()) {
                    extraUncoveredExams++
                }
            }
            totalExams += extraUncoveredExams
        }

        return PackageBundleBreakdown(
            courseNames = courseNames,
            qbNames = qbNames,
            examCourseNames = examCourseNames,
            totalExamCount = totalExams
        )
    }

    fun findBlockingPackageForCourse(
        item: RemoteCatalogItem,
        packages: List<RemotePackageAdItem>,
        entitlements: PackageEntitlements,
        alreadyInstalledLocally: Boolean = false
    ): RemotePackageAdItem? {
        if (alreadyInstalledLocally) return null
        val accessible = collectAccessibleKeys(packages, entitlements)
        if (isCourseCatalogItemAccessible(item, accessible)) return null
        val expanded = expandEntitlementsWithPackages(entitlements, packages)
        val itemKeys = listOfNotNull(
            item.id.takeIf { it.isNotBlank() },
            item.driveFileId.takeIf { it.isNotBlank() }
        )
        val matchingPaid = packages.filter { pkg ->
            pkg.isActive && !pkg.isFreePackage && itemKeys.any { anyIdMatches(it, pkg.courseIds) }
        }
        if (matchingPaid.isEmpty()) return null
        val hasUnlockedPackage = matchingPaid.any { it.id in expanded.activePackageIds }
        return if (hasUnlockedPackage) null else matchingPaid.first()
    }

    fun findBlockingPackageForQb(
        item: RemoteCatalogItem,
        packages: List<RemotePackageAdItem>,
        entitlements: PackageEntitlements,
        alreadyInstalledLocally: Boolean = false
    ): RemotePackageAdItem? {
        if (alreadyInstalledLocally) return null
        val accessible = collectAccessibleKeys(packages, entitlements)
        if (isQbCatalogItemAccessible(item, accessible)) return null
        val expanded = expandEntitlementsWithPackages(entitlements, packages)
        val itemKeys = listOfNotNull(
            item.id.takeIf { it.isNotBlank() },
            item.driveFileId.takeIf { it.isNotBlank() }
        )
        val matchingPaid = packages.filter { pkg ->
            pkg.isActive && !pkg.isFreePackage && itemKeys.any { anyIdMatches(it, pkg.qbIds) }
        }
        if (matchingPaid.isEmpty()) return null
        val hasUnlockedPackage = matchingPaid.any { it.id in expanded.activePackageIds }
        return if (hasUnlockedPackage) null else matchingPaid.first()
    }

    fun findBlockingPackageForExamCourse(
        item: RemoteExamCourseItem,
        packages: List<RemotePackageAdItem>,
        entitlements: PackageEntitlements,
        alreadyEnrolledLocally: Boolean = false
    ): RemotePackageAdItem? {
        if (alreadyEnrolledLocally) return null
        val accessible = collectAccessibleKeys(packages, entitlements)
        if (isExamCourseCatalogItemAccessible(item, accessible)) return null
        val expanded = expandEntitlementsWithPackages(entitlements, packages)
        val itemKeys = listOfNotNull(
            item.id.takeIf { it.isNotBlank() },
            item.excelCourseId.takeIf { it.isNotBlank() },
            item.driveFileId.takeIf { it.isNotBlank() }
        )
        val matchingPaid = packages.filter { pkg ->
            pkg.isActive && !pkg.isFreePackage && itemKeys.any { anyIdMatches(it, pkg.examCourseIds) }
        }
        if (matchingPaid.isEmpty()) return null
        val hasUnlockedPackage = matchingPaid.any { it.id in expanded.activePackageIds }
        return if (hasUnlockedPackage) null else matchingPaid.first()
    }

    fun resolvePrimaryInAppRouteForPackage(pkg: RemotePackageAdItem): String? {
        return when {
            pkg.courseIds.isNotEmpty() -> "courses"
            pkg.examCourseIds.isNotEmpty() || pkg.examIds.isNotEmpty() -> "exam"
            pkg.qbIds.isNotEmpty() -> "question_bank"
            else -> null
        }
    }
}

