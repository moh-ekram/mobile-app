package com.example.data.parser

import android.content.Context
import com.example.data.model.BookPageEntity
import com.example.data.model.BookTocEntity
import java.io.File
import java.util.Locale

data class ParsedBookContent(
    val title: String,
    val author: String,
    val subject: String,
    val format: String, // "DOCX" or "DOC"
    val totalPages: Int,
    val pages: List<BookPageEntity>,
    val tocEntries: List<BookTocEntity>
)

object BookParserService {

    fun mediaDirForBook(context: Context, bookId: String): File {
        val safeBookId = bookId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(File(File(context.filesDir, "books_assets"), safeBookId), "media")
    }

    fun assetsRootDirForBook(context: Context, bookId: String): File {
        val safeBookId = bookId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(File(context.filesDir, "books_assets"), safeBookId)
    }

    fun detectFormat(fileName: String, headerBytes: ByteArray? = null): String {
        val lower = fileName.lowercase(Locale.US).trim()
        if (headerBytes != null && headerBytes.size >= 4) {
            // PK.. (ZIP / DOCX)
            if (headerBytes[0] == 0x50.toByte() && headerBytes[1] == 0x4B.toByte()) {
                return "DOCX"
            }
            // OLE2 Binary Word 97-2003 (.doc)
            if (LegacyDocParser.isOle2Binary(headerBytes)) {
                return "DOC"
            }
            // RTF saved as .rtf or .doc
            if (LegacyDocParser.isRtf(headerBytes)) {
                return "DOC"
            }
            // HTML / MHTML / Word 2003 XML saved as .doc
            if (lower.endsWith(".doc") &&
                (LegacyDocParser.isHtmlOrMhtml(headerBytes) || LegacyDocParser.isWordXml(headerBytes))
            ) {
                return "DOC"
            }
        }
        return when {
            lower.endsWith(".docx") -> "DOCX"
            lower.endsWith(".doc") || lower.endsWith(".rtf") -> "DOC"
            else -> ""
        }
    }

    fun parseBookFile(
        context: Context,
        bookId: String,
        localFile: File,
        fallbackTitle: String,
        formatHint: String
    ): ParsedBookContent {
        val header = ByteArray(512).also { buf ->
            try {
                localFile.inputStream().use { it.read(buf) }
            } catch (_: Exception) {}
        }
        val detected = detectFormat(
            if (formatHint.isNotBlank()) "file.${formatHint.lowercase(Locale.US)}" else localFile.name,
            header
        )
        val mediaDir = mediaDirForBook(context, bookId)

        return when (detected) {
            "DOCX" -> DocxRichHtmlConverter.parseDocx(
                bookId = bookId,
                localFile = localFile,
                mediaOutputDir = mediaDir,
                fallbackTitle = fallbackTitle
            )
            "DOC" -> LegacyDocParser.parseLegacyDocOrRtf(
                bookId = bookId,
                localFile = localFile,
                mediaOutputDir = mediaDir,
                fallbackTitle = fallbackTitle
            )
            else -> throw IllegalArgumentException("Unsupported format. Only MS Word (.docx, .doc, .rtf) eBooks are supported.")
        }
    }

    internal fun extractHeuristicTocFromPages(
        bookId: String,
        pages: List<String>
    ): List<BookTocEntity> {
        val toc = mutableListOf<BookTocEntity>()
        val seenTitles = mutableSetOf<String>()
        val chapterRegex = Regex(
            """^(?:chapter|unit|lesson|part|module|section|topic|অধ্যায়|অধ্যায়|পরিচ্ছেদ|পাঠ|পর্ব)\s*[\d০-৯IVXLC]+.*$""",
            RegexOption.IGNORE_CASE
        )
        val numberedHeadingRegex = Regex("""^(?:[\d০-৯]{1,2}\.)\s+[^\n]{3,70}$""")

        var order = 0
        pages.forEachIndexed { idx, text ->
            val pageNum = idx + 1
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }.take(8)
            for (line in lines) {
                if (line.length in 4..85 && !line.endsWith(",") && !line.endsWith(";")) {
                    val isChapter = chapterRegex.matches(line)
                    val isNumbered = numberedHeadingRegex.matches(line) && !line.endsWith(".")
                    if ((isChapter || isNumbered) && seenTitles.add(line.lowercase(Locale.US))) {
                        toc.add(
                            BookTocEntity(
                                id = "${bookId}_toc_$order",
                                bookId = bookId,
                                title = line,
                                level = if (isChapter) 1 else 2,
                                pageNumber = pageNum,
                                sortOrder = order
                            )
                        )
                        order++
                        if (toc.size >= 80) return toc
                    }
                }
            }
        }
        return toc
    }

    fun cleanExtractedText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace("\u00A0", " ")
            .replace("\u200B", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
