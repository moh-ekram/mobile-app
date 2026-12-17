package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.firebase.AdminCatalogParser
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityPrefsStore
import com.example.data.local.AppDatabase
import com.example.data.local.BookFtsHelper
import com.example.data.model.*
import com.example.data.parser.BookParserService
import com.example.data.search.BookSearchEngine
import com.example.data.sync.DiscoveredDriveFile
import com.example.data.sync.GoogleDriveSyncService
import com.example.ui.screens.QuizQuestionItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class BookRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context)
) {
    private val bookDao = database.bookDao()
    private val readerPrefs = context.getSharedPreferences("memorizer_ebook_reader_prefs", Context.MODE_PRIVATE)
    private val bookMutationMutex = Mutex()

    val booksDirectory: File by lazy {
        File(context.filesDir, "books").apply {
            if (!exists()) mkdirs()
        }
    }

    val allBooks: Flow<List<BookEntity>> = bookDao.getAllBooks()
    val allBookmarks: Flow<List<BookBookmarkEntity>> = bookDao.getAllBookmarks()
    val allHighlights: Flow<List<BookHighlightEntity>> = bookDao.getAllHighlights()
    val allNotes: Flow<List<BookNoteEntity>> = bookDao.getAllNotes()

    suspend fun getAllBooksList(): List<BookEntity> = withContext(Dispatchers.IO) {
        bookDao.getAllBooksList()
    }

    fun observeBook(bookId: String): Flow<BookEntity?> = bookDao.observeBookById(bookId)
    fun getPagesForBook(bookId: String): Flow<List<BookPageEntity>> = bookDao.getPagesForBook(bookId)
    fun getTocForBook(bookId: String): Flow<List<BookTocEntity>> = bookDao.getTocForBook(bookId)
    fun getBookmarksForBook(bookId: String): Flow<List<BookBookmarkEntity>> = bookDao.getBookmarksForBook(bookId)
    fun getHighlightsForBook(bookId: String): Flow<List<BookHighlightEntity>> = bookDao.getHighlightsForBook(bookId)
    fun getNotesForBook(bookId: String): Flow<List<BookNoteEntity>> = bookDao.getNotesForBook(bookId)

    fun loadEbookPreferences(): EbookReaderPreferences {
        return EbookReaderPreferences(
            fontSizeSp = readerPrefs.getFloat("font_size_sp", 17f),
            fontFamilyKey = readerPrefs.getString("font_family", "auto") ?: "auto",
            lineSpacingMultiplier = readerPrefs.getFloat("line_spacing", 1.55f),
            horizontalMarginDp = readerPrefs.getFloat("margin_dp", 20f),
            themeKey = readerPrefs.getString("theme_key", "paper") ?: "paper"
        )
    }

    fun saveEbookPreferences(prefs: EbookReaderPreferences) {
        readerPrefs.edit()
            .putFloat("font_size_sp", prefs.fontSizeSp)
            .putString("font_family", prefs.fontFamilyKey)
            .putFloat("line_spacing", prefs.lineSpacingMultiplier)
            .putFloat("margin_dp", prefs.horizontalMarginDp)
            .putString("theme_key", prefs.themeKey)
            .apply()
    }

    suspend fun importBookFromUri(
        uri: Uri,
        sourceType: String = "device"
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        try {
            val fileName = resolveFileNameFromUri(uri)
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext Result.failure(IllegalStateException("Could not open selected file."))

            if (bytes.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Selected file is empty."))
            }

            importBookFromBytes(
                fileName = fileName,
                bytes = bytes,
                sourceType = sourceType,
                sourceRef = uri.toString()
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importBooksFromFolderUri(
        treeUri: Uri,
        onProgress: (current: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): Result<List<BookEntity>> = withContext(Dispatchers.IO) {
        try {
            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                ?: return@withContext Result.failure(IllegalStateException("Unable to access selected folder."))

            val supportedFiles = mutableListOf<DocumentFile>()
            fun collectSupported(dir: DocumentFile, depth: Int) {
                if (depth > 3) return
                for (child in dir.listFiles()) {
                    if (child.isDirectory) {
                        collectSupported(child, depth + 1)
                    } else if (child.isFile) {
                        val name = child.name?.lowercase() ?: ""
                        val mime = child.type?.lowercase() ?: ""
                        if (name.endsWith(".docx") ||
                            name.endsWith(".doc") ||
                            name.endsWith(".rtf") ||
                            mime.contains("wordprocessingml.document") ||
                            mime == "application/msword" ||
                            mime == "application/rtf" ||
                            mime == "text/rtf"
                        ) {
                            supportedFiles.add(child)
                        }
                    }
                }
            }
            collectSupported(rootDoc, 0)

            if (supportedFiles.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No MS Word (.docx / .doc / .rtf) eBook files found in the selected folder."))
            }

            val imported = mutableListOf<BookEntity>()
            supportedFiles.forEachIndexed { idx, doc ->
                val name = doc.name ?: "Book_${idx + 1}.docx"
                onProgress(idx + 1, supportedFiles.size, name)
                val res = importBookFromUri(doc.uri, sourceType = "folder")
                res.getOrNull()?.let { imported.add(it) }
            }

            if (imported.isEmpty()) {
                Result.failure(IllegalStateException("Failed to import DOCX eBooks from the selected folder."))
            } else {
                Result.success(imported)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndImportDriveBook(item: DiscoveredDriveFile): Result<BookEntity> =
        bookMutationMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val existing = bookDao.getBookBySourceRef("drive:${item.fileId}")
                        ?: bookDao.getAllBooksList().firstOrNull { bk ->
                            AdminCatalogParser.extractDriveIdFromAny(bk.sourceRef) == item.fileId
                        }
                    val downloaded = GoogleDriveSyncService.downloadSingleBookDriveFile(item)
                    importBookFromBytesInternal(
                        fileName = downloaded.fileName,
                        bytes = downloaded.bytes,
                        sourceType = "drive",
                        sourceRef = "drive:${item.fileId}",
                        existingBookId = existing?.id
                    )
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    data class CatalogBookSyncOutcome(
        val book: BookEntity,
        val contentSha256: String,
        val reindexed: Boolean
    )

    suspend fun downloadAndImportCatalogBook(
        item: com.example.data.firebase.RemoteCatalogItem
    ): Result<BookEntity> = downloadAndSyncCatalogBook(item).map { it.book }

    suspend fun downloadAndSyncCatalogBook(
        item: com.example.data.firebase.RemoteCatalogItem,
        existingBookIdOverride: String? = null,
        knownContentSha256: String? = null
    ): Result<CatalogBookSyncOutcome> = bookMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val sourceRef = "catalog:${item.id}"
                val allExisting = bookDao.getAllBooksList()
                val bookLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "book")
                val existing = existingBookIdOverride?.let { id -> allExisting.firstOrNull { it.id == id } ?: bookDao.getBookById(id) }
                    ?: allExisting.firstOrNull { bk ->
                        AdminVisibilityFilter.matchesCatalogItem(bk.id, bk.title, bk.sourceRef, bookLinks[bk.id], item)
                    }
                    ?: bookDao.getBookBySourceRef(sourceRef)
                    ?: item.driveFileId.takeIf { it.isNotBlank() }?.let { dId ->
                        bookDao.getBookBySourceRef("drive:$dId")
                            ?: allExisting.firstOrNull { AdminCatalogParser.extractDriveIdFromAny(it.sourceRef) == dId }
                    }

                val preferredTitle = item.fileName.ifBlank { item.title }
                val downloaded = GoogleDriveSyncService.downloadSingleBookFromUrlOrId(
                    urlOrId = item.effectiveDownloadTarget(),
                    driveFileId = item.driveFileId,
                    preferredTitle = preferredTitle
                )
                val bytesHash = GoogleDriveSyncService.sha256Hex(downloaded.bytes)
                val desiredTitle = item.title.ifBlank { existing?.title ?: "Untitled Book" }

                if (existing != null && !knownContentSha256.isNullOrBlank() && bytesHash == knownContentSha256 && existing.indexStatus == "ready") {
                    val desiredAuthor = item.author.ifBlank { existing.author }
                    val desiredSubject = item.groupName.ifBlank { existing.subject }
                    val desiredDesc = item.subtitle.ifBlank { existing.description }
                    val metadataChanged = existing.title != desiredTitle ||
                        existing.author != desiredAuthor ||
                        existing.subject != desiredSubject ||
                        existing.description != desiredDesc ||
                        existing.sourceRef != sourceRef
                    if (metadataChanged) {
                        val updatedMeta = existing.copy(
                            title = desiredTitle,
                            author = desiredAuthor,
                            subject = desiredSubject,
                            description = desiredDesc,
                            sourceType = "catalog",
                            sourceRef = sourceRef
                        )
                        bookDao.updateBook(updatedMeta)
                        BookFtsHelper.updateBookTitleInIndex(database.openHelper.writableDatabase, updatedMeta.id, desiredTitle)
                        return@withContext Result.success(
                            CatalogBookSyncOutcome(updatedMeta, bytesHash, reindexed = false)
                        )
                    }
                    return@withContext Result.success(
                        CatalogBookSyncOutcome(existing, bytesHash, reindexed = false)
                    )
                }

                val result = importBookFromBytesInternal(
                    fileName = downloaded.fileName,
                    bytes = downloaded.bytes,
                    sourceType = "catalog",
                    sourceRef = sourceRef,
                    existingBookId = existing?.id
                )
                result.map { saved ->
                    val targetAuthor = item.author.ifBlank { saved.author }
                    val targetSubject = item.groupName.ifBlank { saved.subject }
                    val targetDesc = item.subtitle.ifBlank { saved.description }
                    val finalBook = if (
                        (item.title.isNotBlank() && saved.title != item.title) ||
                        saved.author != targetAuthor ||
                        saved.subject != targetSubject ||
                        saved.description != targetDesc
                    ) {
                        updateBookMetadata(
                            bookId = saved.id,
                            title = item.title.ifBlank { saved.title },
                            author = targetAuthor,
                            subject = targetSubject,
                            description = targetDesc
                        )
                        saved.copy(
                            title = item.title.ifBlank { saved.title },
                            author = targetAuthor,
                            subject = targetSubject,
                            description = targetDesc
                        )
                    } else {
                        saved
                    }
                    CatalogBookSyncOutcome(finalBook, bytesHash, reindexed = true)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun importBookFromBytes(
        fileName: String,
        bytes: ByteArray,
        sourceType: String = "device",
        sourceRef: String = "",
        existingBookId: String? = null
    ): Result<BookEntity> = bookMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            importBookFromBytesInternal(
                fileName = fileName,
                bytes = bytes,
                sourceType = sourceType,
                sourceRef = sourceRef,
                existingBookId = existingBookId
            )
        }
    }

    private suspend fun importBookFromBytesInternal(
        fileName: String,
        bytes: ByteArray,
        sourceType: String = "device",
        sourceRef: String = "",
        existingBookId: String? = null
    ): Result<BookEntity> {
        return try {
            val format = BookParserService.detectFormat(fileName, bytes)
            val lowerName = fileName.lowercase()
            val isSupported = format == "DOCX" || format == "DOC" ||
                lowerName.endsWith(".docx") || lowerName.endsWith(".doc") || lowerName.endsWith(".rtf")
            if (!isSupported) {
                return Result.failure(IllegalArgumentException("Unsupported format. Only MS Word (.docx, .doc, .rtf) eBooks are supported."))
            }

            val cleanBaseTitle = fileName.substringBeforeLast(".").replace("_", " ").trim().ifBlank { "Untitled Book" }
            val existing = existingBookId?.let { bookDao.getBookById(it) }
                ?: sourceRef.takeIf { it.isNotBlank() }?.let { bookDao.getBookBySourceRef(it) }
                ?: if (sourceType == "device" || sourceType == "folder") {
                    bookDao.getAllBooksList().firstOrNull {
                        it.fileName.equals(fileName, ignoreCase = true) && it.fileSizeBytes == bytes.size.toLong()
                    }
                } else null
            val bookId = existing?.id ?: existingBookId ?: ("book_" + UUID.randomUUID().toString().replace("-", "").take(12))
            val ext = format.lowercase().ifBlank { "docx" }
            val targetFile = File(booksDirectory, "$bookId.$ext")
            targetFile.writeBytes(bytes)
            if (existing != null && existing.localFilePath.isNotBlank() && existing.localFilePath != targetFile.absolutePath) {
                try {
                    val oldFile = File(existing.localFilePath)
                    if (oldFile.exists()) oldFile.delete()
                } catch (_: Exception) {}
            }

            val now = System.currentTimeMillis()
            val placeholder = if (existing != null) {
                existing.copy(
                    title = existing.title.ifBlank { cleanBaseTitle },
                    format = format.ifBlank { existing.format },
                    fileName = fileName,
                    localFilePath = targetFile.absolutePath,
                    sourceType = sourceType,
                    sourceRef = sourceRef.ifBlank { existing.sourceRef },
                    fileSizeBytes = targetFile.length(),
                    indexStatus = "indexing",
                    indexError = null
                )
            } else {
                BookEntity(
                    id = bookId,
                    title = cleanBaseTitle,
                    format = format.ifBlank { "DOCX" },
                    fileName = fileName,
                    localFilePath = targetFile.absolutePath,
                    sourceType = sourceType,
                    sourceRef = sourceRef,
                    fileSizeBytes = targetFile.length(),
                    totalPages = 0,
                    lastReadPage = 1,
                    indexStatus = "indexing",
                    importedAt = now,
                    lastOpenedAt = now
                )
            }
            // IMPORTANT: Use updateBook for existing books so OnConflictStrategy.REPLACE does NOT delete & CASCADE-wipe bookmarks, highlights, or notes!
            if (existing != null) {
                bookDao.updateBook(placeholder)
            } else {
                bookDao.insertBook(placeholder)
            }

            parseAndIndexInternal(placeholder, cleanBaseTitle)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Consolidates duplicate BookEntity rows in Room (preserving annotations and max reading progress)
     * so identical eBooks never appear multiple times in the library or search results.
     */
    suspend fun deduplicateBooks(): Int = bookMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            val allBooks = bookDao.getAllBooksList()
            if (allBooks.size <= 1) return@withContext 0

            fun areDuplicateBooks(a: BookEntity, b: BookEntity): Boolean {
                if (a.id == b.id) return false
                val refA = a.sourceRef.trim()
                val refB = b.sourceRef.trim()
                if (refA.isNotBlank() && refA == refB) return true

                val driveA = AdminCatalogParser.extractDriveIdFromAny(refA)
                val driveB = AdminCatalogParser.extractDriveIdFromAny(refB)
                if (!driveA.isNullOrBlank() && driveA == driveB) return true

                val titleA = AdminCatalogParser.normalizeComparableTitle(a.title)
                val titleB = AdminCatalogParser.normalizeComparableTitle(b.title)
                if (titleA.isNotBlank() && titleA == titleB) {
                    val fileMatch = a.fileName.isNotBlank() && a.fileName.equals(b.fileName, ignoreCase = true)
                    val sizeMatch = a.fileSizeBytes > 0L && a.fileSizeBytes == b.fileSizeBytes
                    val bothCloudSynced = (a.sourceType == "catalog" || a.sourceType == "drive") &&
                        (b.sourceType == "catalog" || b.sourceType == "drive")
                    val oneIncomplete = a.indexStatus != "ready" || b.indexStatus != "ready" || a.totalPages == 0 || b.totalPages == 0
                    if (fileMatch || sizeMatch || bothCloudSynced || oneIncomplete) {
                        return true
                    }
                }
                return false
            }

            val visited = HashSet<String>()
            val clusters = mutableListOf<List<BookEntity>>()
            for (book in allBooks) {
                if (book.id in visited) continue
                val cluster = mutableListOf<BookEntity>()
                val queue = ArrayDeque<BookEntity>()
                queue.add(book)
                visited.add(book.id)
                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    cluster.add(cur)
                    for (candidate in allBooks) {
                        if (candidate.id !in visited && areDuplicateBooks(cur, candidate)) {
                            visited.add(candidate.id)
                            queue.add(candidate)
                        }
                    }
                }
                if (cluster.size > 1) {
                    clusters.add(cluster)
                }
            }

            if (clusters.isEmpty()) return@withContext 0

            val links = AdminVisibilityPrefsStore.loadLinksForModule(context, "book")
            var removedCount = 0

            for (cluster in clusters) {
                val scored = cluster.map { bk ->
                    val annotationCount = bookDao.getBookmarkCount(bk.id) +
                        bookDao.getHighlightCount(bk.id) +
                        bookDao.getNoteCount(bk.id)
                    bk to annotationCount
                }.sortedWith(
                    compareByDescending<Pair<BookEntity, Int>> { it.first.indexStatus == "ready" }
                        .thenByDescending { it.second }
                        .thenByDescending { it.first.totalPages > 0 }
                        .thenByDescending { it.first.sourceType == "catalog" }
                        .thenByDescending { it.first.lastReadPage }
                        .thenByDescending { it.first.lastOpenedAt }
                        .thenByDescending { it.first.importedAt }
                )

                val primary = scored.first().first
                val maxReadPage = cluster.maxOf { it.lastReadPage }.coerceIn(1, primary.totalPages.coerceAtLeast(1))
                val maxOpenedAt = cluster.maxOf { it.lastOpenedAt }
                var primaryLink = links[primary.id]

                for ((dup, _) in scored.drop(1)) {
                    bookDao.deleteOverlappingBookmarks(dup.id, primary.id)
                    bookDao.reassignBookmarks(dup.id, primary.id)
                    bookDao.reassignHighlights(dup.id, primary.id)
                    bookDao.reassignNotes(dup.id, primary.id)

                    val dupLink = links[dup.id]
                    if (primaryLink == null && dupLink != null) {
                        AdminVisibilityPrefsStore.saveCatalogLink(
                            context = context,
                            module = "book",
                            localKey = primary.id,
                            catalogId = dupLink.catalogId,
                            driveFileId = dupLink.driveFileId,
                            title = dupLink.title.ifBlank { primary.title },
                            syncedFingerprint = dupLink.syncedFingerprint,
                            syncedContentHash = dupLink.syncedContentHash,
                            syncedAt = dupLink.syncedAt
                        )
                        primaryLink = dupLink
                    }
                    AdminVisibilityPrefsStore.removeCatalogLinkByLocalKey(context, "book", dup.id)

                    BookFtsHelper.removeBookFromIndex(database.openHelper.writableDatabase, dup.id)
                    bookDao.deleteBookById(dup.id)
                    try {
                        if (dup.localFilePath.isNotBlank() && dup.localFilePath != primary.localFilePath) {
                            val dupFile = File(dup.localFilePath)
                            if (dupFile.exists()) dupFile.delete()
                        }
                        val dupAssetsDir = BookParserService.assetsRootDirForBook(context, dup.id)
                        if (dupAssetsDir.exists()) dupAssetsDir.deleteRecursively()
                    } catch (_: Exception) {}
                    removedCount++
                }

                if (maxReadPage > primary.lastReadPage || maxOpenedAt > primary.lastOpenedAt) {
                    bookDao.updateReadingProgress(primary.id, maxReadPage, maxOpenedAt)
                }
            }
            removedCount
        }
    }

    suspend fun reindexBook(bookId: String): Result<BookEntity> = withContext(Dispatchers.IO) {
        val book = bookDao.getBookById(bookId)
            ?: return@withContext Result.failure(IllegalStateException("Book not found."))
        bookDao.updateIndexStatus(bookId, "indexing", null, book.totalPages)
        parseAndIndexInternal(book, book.title)
    }

    private suspend fun parseAndIndexInternal(book: BookEntity, fallbackTitle: String): Result<BookEntity> {
        val file = File(book.localFilePath)
        if (!file.exists() || file.length() == 0L) {
            bookDao.updateIndexStatus(book.id, "error", "Offline file is missing.", 0)
            return Result.failure(IllegalStateException("Offline book file is missing."))
        }

        return try {
            val parsed = BookParserService.parseBookFile(
                context = context,
                bookId = book.id,
                localFile = file,
                fallbackTitle = fallbackTitle,
                formatHint = book.format
            )
            val finalTitle = if (parsed.title.isNotBlank() && parsed.title.length >= 2) {
                parsed.title
            } else {
                fallbackTitle
            }

            val updatedBook = book.copy(
                title = finalTitle,
                author = parsed.author.ifBlank { book.author },
                subject = parsed.subject.ifBlank { book.subject },
                format = parsed.format,
                totalPages = parsed.totalPages,
                lastReadPage = book.lastReadPage.coerceIn(1, parsed.totalPages.coerceAtLeast(1)),
                indexStatus = "ready",
                indexError = null
            )

            // Update existing row in-place to preserve ForeignKey children (bookmarks, highlights, notes)
            if (bookDao.getBookById(updatedBook.id) != null) {
                bookDao.updateBook(updatedBook)
            } else {
                bookDao.insertBook(updatedBook)
            }
            bookDao.deletePagesForBook(updatedBook.id)
            bookDao.insertPages(parsed.pages)
            bookDao.deleteTocForBook(updatedBook.id)
            if (parsed.tocEntries.isNotEmpty()) {
                bookDao.insertTocEntries(parsed.tocEntries)
            }

            BookFtsHelper.replaceBookIndex(
                db = database.openHelper.writableDatabase,
                bookId = updatedBook.id,
                bookTitle = updatedBook.title,
                pages = parsed.pages
            )

            Result.success(updatedBook)
        } catch (e: Exception) {
            bookDao.updateIndexStatus(book.id, "error", e.message ?: "Failed to parse book.", book.totalPages)
            Result.failure(e)
        }
    }

    suspend fun updateBookMetadata(
        bookId: String,
        title: String,
        author: String,
        subject: String,
        description: String
    ) = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank { "Untitled Book" }
        bookDao.updateBookMetadata(bookId, cleanTitle, author.trim(), subject.trim(), description.trim())
        BookFtsHelper.updateBookTitleInIndex(database.openHelper.writableDatabase, bookId, cleanTitle)
    }

    suspend fun updateReadingProgress(bookId: String, page: Int) = withContext(Dispatchers.IO) {
        bookDao.updateReadingProgress(bookId, page.coerceAtLeast(1), System.currentTimeMillis())
    }

    suspend fun toggleBookmark(bookId: String, pageNumber: Int, title: String, snippet: String): Boolean =
        withContext(Dispatchers.IO) {
            val existing = bookDao.getBookmarkForPage(bookId, pageNumber)
            if (existing != null) {
                bookDao.deleteBookmarkForPage(bookId, pageNumber)
                false
            } else {
                bookDao.insertBookmark(
                    BookBookmarkEntity(
                        id = "${bookId}_bm_${pageNumber}_${System.currentTimeMillis()}",
                        bookId = bookId,
                        pageNumber = pageNumber,
                        title = title.ifBlank { "Page $pageNumber" },
                        snippet = snippet.take(140)
                    )
                )
                true
            }
        }

    suspend fun deleteBookmarkById(id: String) = withContext(Dispatchers.IO) {
        bookDao.deleteBookmarkById(id)
    }

    suspend fun addHighlight(
        bookId: String,
        pageNumber: Int,
        selectedText: String,
        colorHex: String = "#FDE047",
        startOffset: Int = 0,
        endOffset: Int = 0
    ): BookHighlightEntity = withContext(Dispatchers.IO) {
        val entity = BookHighlightEntity(
            id = "${bookId}_hl_${UUID.randomUUID().toString().take(8)}",
            bookId = bookId,
            pageNumber = pageNumber,
            selectedText = selectedText.trim(),
            colorHex = colorHex,
            startOffset = startOffset,
            endOffset = endOffset
        )
        bookDao.insertHighlight(entity)
        entity
    }

    suspend fun deleteHighlightById(id: String) = withContext(Dispatchers.IO) {
        bookDao.deleteHighlightById(id)
    }

    suspend fun saveNote(
        bookId: String,
        pageNumber: Int,
        noteText: String,
        selectedText: String = "",
        highlightId: String? = null,
        existingId: String? = null
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val note = BookNoteEntity(
            id = existingId ?: "${bookId}_note_${UUID.randomUUID().toString().take(8)}",
            bookId = bookId,
            pageNumber = pageNumber,
            highlightId = highlightId,
            selectedText = selectedText.trim(),
            noteText = noteText.trim(),
            createdAt = now,
            updatedAt = now
        )
        bookDao.insertNote(note)
    }

    suspend fun deleteNoteById(id: String) = withContext(Dispatchers.IO) {
        bookDao.deleteNoteById(id)
    }

    suspend fun deleteBook(book: BookEntity) = withContext(Dispatchers.IO) {
        BookFtsHelper.removeBookFromIndex(database.openHelper.writableDatabase, book.id)
        bookDao.deleteBookById(book.id)
        try {
            val file = File(book.localFilePath)
            if (file.exists()) file.delete()
            val assetsDir = BookParserService.assetsRootDirForBook(context, book.id)
            if (assetsDir.exists()) assetsDir.deleteRecursively()
        } catch (_: Exception) {}
    }

    suspend fun searchForMcqPassages(
        questionItem: QuizQuestionItem,
        linkedBookIds: Set<String> = emptySet(),
        maxResults: Int = 3
    ): List<BookPassageMatch> {
        return BookSearchEngine.searchForMcqExplanation(database, questionItem, linkedBookIds, maxResults)
    }

    suspend fun searchInsideBook(bookId: String, query: String): List<BookPassageMatch> {
        return BookSearchEngine.searchInBook(database, bookId, query)
    }

    private fun resolveFileNameFromUri(uri: Uri): String {
        var name = ""
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && idx >= 0) {
                    name = cursor.getString(idx) ?: ""
                }
            }
        } catch (_: Exception) {}
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast("/") ?: "ImportedBook.docx"
        }
        return name
    }
}
