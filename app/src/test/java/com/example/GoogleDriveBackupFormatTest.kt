package com.example

import com.example.data.backup.DomainRestoreSummary
import com.example.data.backup.DriveBackupDomain
import com.example.data.backup.DriveBackupManifest
import com.example.data.backup.GoogleDriveBackupClient
import com.example.data.backup.SplitDomainBackupHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveBackupFormatTest {

    @Test
    fun escapeDriveQueryLiteral_escapesQuotesBackslashesAndNewlines() {
        val raw = "O'Brien\\Backup\n' or '1'='1"
        val escaped = GoogleDriveBackupClient.escapeDriveQueryLiteral(raw)
        assertFalse(escaped.contains("\n"))
        assertTrue(escaped.contains("\\'"))
        assertTrue(escaped.contains("\\\\"))
        assertEquals("O\\'Brien\\\\Backup\\' or \\'1\\'=\\'1", escaped)
    }

    @Test
    fun buildFolderAndFileQueries_containExpectedConstraints() {
        val folderQuery = GoogleDriveBackupClient.buildFolderSearchQuery("Memorizer Backup")
        assertTrue(folderQuery.contains("name = 'Memorizer Backup'"))
        assertTrue(folderQuery.contains("mimeType = 'application/vnd.google-apps.folder'"))
        assertTrue(folderQuery.contains("trashed = false"))

        val fileQuery = GoogleDriveBackupClient.buildFileInFolderQuery("folder_123", "course_progress.json")
        assertTrue(fileQuery.contains("'folder_123' in parents"))
        assertTrue(fileQuery.contains("name = 'course_progress.json'"))
        assertTrue(fileQuery.contains("trashed = false"))
    }

    @Test
    fun formatDriveHttpError_mapsStatusCodesAccurately() {
        assertTrue(GoogleDriveBackupClient.formatDriveHttpError(401, "").contains("expired", ignoreCase = true))
        assertTrue(
            GoogleDriveBackupClient.formatDriveHttpError(403, """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}""")
                .contains("not enabled", ignoreCase = true)
        )
        assertTrue(
            GoogleDriveBackupClient.formatDriveHttpError(403, """{"error":{"errors":[{"reason":"insufficientPermissions"}]}}""")
                .contains("permission", ignoreCase = true)
        )
        assertTrue(
            GoogleDriveBackupClient.formatDriveHttpError(403, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
                .contains("storage is full", ignoreCase = true)
        )
        assertTrue(GoogleDriveBackupClient.formatDriveHttpError(429, "").contains("Too many", ignoreCase = true))
        assertTrue(GoogleDriveBackupClient.formatDriveHttpError(503, "").contains("503"))
    }

    @Test
    fun manifestJson_roundTripsCountsAndSeparateDomainFiles() {
        val original = DriveBackupManifest(
            schemaVersion = 1,
            timestamp = 1_760_000_123_456L,
            deviceName = "Google Pixel 9",
            accountEmail = "learner@example.com",
            coursesCount = 4,
            wordsCount = 1240,
            ratedWordsCount = 580,
            qbProgressCount = 315,
            articlesCount = 12,
            articleGroupsCount = 2,
            bookProgressCount = 3,
            bookAnnotationsCount = 27,
            availableDomains = setOf(
                DriveBackupDomain.COURSES,
                DriveBackupDomain.QUESTION_BANK,
                DriveBackupDomain.ARTICLES_AND_SETTINGS,
                DriveBackupDomain.BOOKS_ANNOTATIONS
            )
        )

        val json = SplitDomainBackupHelper.buildManifestJson(original)
        val parsed = SplitDomainBackupHelper.parseManifestJson(json, folderId = "drv_folder_1")

        assertNotNull(parsed)
        assertEquals(original.timestamp, parsed!!.timestamp)
        assertEquals("Google Pixel 9", parsed.deviceName)
        assertEquals("learner@example.com", parsed.accountEmail)
        assertEquals(4, parsed.coursesCount)
        assertEquals(1240, parsed.wordsCount)
        assertEquals(580, parsed.ratedWordsCount)
        assertEquals(315, parsed.qbProgressCount)
        assertEquals(12, parsed.articlesCount)
        assertEquals(2, parsed.articleGroupsCount)
        assertEquals(3, parsed.bookProgressCount)
        assertEquals(27, parsed.bookAnnotationsCount)
        assertEquals("drv_folder_1", parsed.folderId)
        assertEquals(DriveBackupDomain.entries.toSet(), parsed.availableDomains)
        assertTrue(parsed.hasAnyRestorableContent())
        assertTrue(parsed.domainSummary(DriveBackupDomain.COURSES).contains("1240 words"))
        assertTrue(parsed.domainSummary(DriveBackupDomain.QUESTION_BANK).contains("315"))
    }

    @Test
    fun parseManifestJson_rejectsMalformedOrEmptyPayloadsSafely() {
        assertNull(SplitDomainBackupHelper.parseManifestJson(""))
        assertNull(SplitDomainBackupHelper.parseManifestJson("not-json"))
        assertNull(SplitDomainBackupHelper.parseManifestJson("[]"))
        assertNull(SplitDomainBackupHelper.parseManifestJson("""{"timestamp": 0}"""))
    }

    @Test
    fun domainLookupAndRestoreSummaryMessage_workForAllSeparateFiles() {
        assertEquals(DriveBackupDomain.COURSES, DriveBackupDomain.fromFileName("course_progress.json"))
        assertEquals(DriveBackupDomain.QUESTION_BANK, DriveBackupDomain.fromFileName("question_bank_progress.json"))
        assertEquals(DriveBackupDomain.ARTICLES_AND_SETTINGS, DriveBackupDomain.fromFileName("articles_and_settings.json"))
        assertEquals(DriveBackupDomain.BOOKS_ANNOTATIONS, DriveBackupDomain.fromFileName("books_annotations.json"))
        assertEquals(DriveBackupDomain.QUESTION_BANK, DriveBackupDomain.fromKey("question_bank"))

        val summary = DomainRestoreSummary(
            restoredCoursesAndWords = 150,
            restoredQbRecords = 42,
            restoredArticlesAndSettings = 5,
            restoredBookAnnotations = 9,
            restoredDomains = setOf(DriveBackupDomain.COURSES, DriveBackupDomain.QUESTION_BANK)
        )
        assertEquals(206, summary.totalRestoredItems)
        val msg = summary.toSummaryMessage()
        assertTrue(msg.contains("Course Progress"))
        assertTrue(msg.contains("Question Bank (42)"))
    }
}
