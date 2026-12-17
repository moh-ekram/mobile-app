package com.example.data.parser

import android.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Safelist
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale

/**
 * Parses legacy MS Word `.doc` and `.rtf` files (OLE2 binary Word 97–2003,
 * RTF-saved-as-.doc, HTML/MHTML-saved-as-.doc, Word 2003 XML, or renamed DOCX)
 * into full rich HTML + searchable plain text + TOC + extracted images.
 */
object LegacyDocParser {

    private val ole2Magic = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )

    fun isOle2Binary(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        for (i in ole2Magic.indices) {
            if (bytes[i] != ole2Magic[i]) return false
        }
        return true
    }

    fun isRtf(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 32)).toString(Charsets.ISO_8859_1).trimStart()
        return head.startsWith("{\\rtf", ignoreCase = true)
    }

    fun isHtmlOrMhtml(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 512)).toString(Charsets.UTF_8).trimStart().lowercase(Locale.US)
        return head.startsWith("<!doctype html") ||
            head.startsWith("<html") ||
            head.contains("mime-version:") ||
            head.contains("<w:worddocument") ||
            head.contains("xmlns:o=\"urn:schemas-microsoft-com:office:office\"")
    }

    fun isWordXml(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 512)).toString(Charsets.UTF_8).trimStart().lowercase(Locale.US)
        return head.startsWith("<?xml") && (head.contains("worddocument") || head.contains("word.document"))
    }

    fun parseLegacyDocOrRtf(
        bookId: String,
        localFile: File,
        mediaOutputDir: File,
        fallbackTitle: String
    ): ParsedBookContent {
        val bytes = localFile.readBytes()
        if (bytes.isEmpty()) {
            throw IllegalStateException("Selected document file is empty.")
        }

        // 1. Renamed DOCX (ZIP PK..)
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return DocxRichHtmlConverter.parseDocx(bookId, localFile, mediaOutputDir, fallbackTitle)
        }

        if (mediaOutputDir.exists()) {
            mediaOutputDir.listFiles()?.forEach { runCatching { it.delete() } }
        } else {
            mediaOutputDir.mkdirs()
        }

        return when {
            isOle2Binary(bytes) -> parseOle2WordDoc(bookId, bytes, mediaOutputDir, fallbackTitle)
            isRtf(bytes) -> parseRtfDocument(bookId, bytes, mediaOutputDir, fallbackTitle)
            isWordXml(bytes) -> parseWord2003Xml(bookId, bytes, fallbackTitle)
            isHtmlOrMhtml(bytes) -> parseHtmlOrMhtmlDoc(bookId, bytes, mediaOutputDir, fallbackTitle)
            else -> parsePlainFallback(bookId, bytes, fallbackTitle)
        }
    }

    // -------------------------------------------------------------------------
    // 1. True MS Word 97–2003 OLE2 Compound File Binary Format (.doc)
    // -------------------------------------------------------------------------

    private data class Ole2DirEntry(
        val name: String,
        val objectType: Int,
        val startSector: Int,
        val size: Long
    )

    private fun parseOle2WordDoc(
        bookId: String,
        bytes: ByteArray,
        mediaOutputDir: File,
        fallbackTitle: String
    ): ParsedBookContent {
        val streams = readOle2Streams(bytes)
        val wordDoc = streams["worddocument"]
            ?: throw IllegalStateException("Invalid Word .doc file: WordDocument stream not found.")
        if (wordDoc.size < 0x01AA) {
            throw IllegalStateException("Corrupted or truncated Word .doc header.")
        }

        val flags = u16(wordDoc, 0x000A)
        val isEncrypted = (flags and 0x0100) != 0
        if (isEncrypted) {
            throw IllegalStateException("Password-protected .doc files are not supported.")
        }
        val tableStreamName = if ((flags and 0x0200) != 0) "1table" else "0table"
        val tableStream = streams[tableStreamName] ?: streams["1table"] ?: streams["0table"]

        val ccpText = u32(wordDoc, 0x004C).toInt().coerceAtLeast(0)
        val fcClx = u32(wordDoc, 0x01A2).toInt()
        val lcbClx = u32(wordDoc, 0x01A6).toInt()

        val rawText = if (tableStream != null && fcClx >= 0 && lcbClx > 0 && fcClx + lcbClx <= tableStream.size) {
            extractPieceTableText(wordDoc, tableStream, fcClx, lcbClx, ccpText)
        } else {
            extractFallbackWordBinaryText(wordDoc)
        }

        // Extract embedded PNG / JPEG images from Data and WordDocument streams
        val extractedImageUrls = mutableListOf<String>()
        var imgCounter = 1
        listOfNotNull(streams["data"], wordDoc).forEach { streamBytes ->
            imgCounter = extractEmbeddedImagesFromBinary(streamBytes, mediaOutputDir, extractedImageUrls, imgCounter)
        }

        val blocks = buildBlocksFromWordText(rawText, extractedImageUrls)
        val (pages, toc) = DocxRichHtmlConverter.paginateBlocks(bookId, blocks)

        return ParsedBookContent(
            title = fallbackTitle,
            author = "",
            subject = "",
            format = "DOC",
            totalPages = pages.size,
            pages = pages,
            tocEntries = toc
        )
    }

    private fun readOle2Streams(bytes: ByteArray): Map<String, ByteArray> {
        val result = HashMap<String, ByteArray>()
        if (bytes.size < 512) return result

        val sectorShift = u16(bytes, 0x1E).coerceIn(9, 12)
        val miniSectorShift = u16(bytes, 0x20).coerceIn(4, 8)
        val sectorSize = 1 shl sectorShift
        val miniSectorSize = 1 shl miniSectorShift
        val dirStart = i32(bytes, 0x30)
        val miniCutoff = u32(bytes, 0x38).coerceIn(512L, 8192L)
        val miniFatStart = i32(bytes, 0x3C)
        val difatStart = i32(bytes, 0x44)
        val difatCount = i32(bytes, 0x48).coerceIn(0, 1024)

        fun sectorOffset(secId: Int): Int = (secId + 1) * sectorSize

        // Collect FAT sector IDs from header DIFAT (109 entries) + chained DIFAT sectors
        val fatSectorIds = mutableListOf<Int>()
        for (i in 0 until 109) {
            val sec = i32(bytes, 0x4C + i * 4)
            if (sec >= 0) fatSectorIds.add(sec)
        }
        var curDif = difatStart
        var difGuard = 0
        while (curDif >= 0 && difGuard < difatCount && difGuard < 1024) {
            val off = sectorOffset(curDif)
            if (off < 0 || off + sectorSize > bytes.size) break
            val entriesPerSec = (sectorSize / 4) - 1
            for (i in 0 until entriesPerSec) {
                val sec = i32(bytes, off + i * 4)
                if (sec >= 0) fatSectorIds.add(sec)
            }
            curDif = i32(bytes, off + entriesPerSec * 4)
            difGuard++
        }

        // Build FAT table
        val fat = IntArray(fatSectorIds.size * (sectorSize / 4))
        var fatIdx = 0
        for (secId in fatSectorIds) {
            val off = sectorOffset(secId)
            if (off < 0 || off + sectorSize > bytes.size) continue
            for (j in 0 until sectorSize / 4) {
                if (fatIdx < fat.size) {
                    fat[fatIdx++] = i32(bytes, off + j * 4)
                }
            }
        }

        fun readSectorChain(startSec: Int, expectedSize: Long? = null): ByteArray {
            val out = ByteArrayOutputStream()
            var cur = startSec
            val visited = HashSet<Int>()
            while (cur >= 0 && cur < fat.size && visited.add(cur)) {
                val off = sectorOffset(cur)
                if (off < 0 || off + sectorSize > bytes.size) break
                out.write(bytes, off, sectorSize)
                if (expectedSize != null && out.size() >= expectedSize) break
                cur = fat[cur]
            }
            val arr = out.toByteArray()
            return if (expectedSize != null && expectedSize >= 0 && arr.size > expectedSize) {
                arr.copyOf(expectedSize.toInt())
            } else arr
        }

        // Read directory entries
        val dirBytes = readSectorChain(dirStart)
        val entries = mutableListOf<Ole2DirEntry>()
        var rootEntry: Ole2DirEntry? = null
        var off = 0
        while (off + 128 <= dirBytes.size) {
            val nameLen = u16(dirBytes, off + 0x40).coerceIn(0, 64)
            val objType = dirBytes[off + 0x42].toInt() and 0xFF
            val startSec = i32(dirBytes, off + 0x74)
            val size = u32(dirBytes, off + 0x78)
            if (objType == 2 || objType == 5) {
                val cleanLen = (nameLen - 2).coerceAtLeast(0)
                val name = if (cleanLen > 0) {
                    String(dirBytes, off, cleanLen, Charsets.UTF_16LE).trim()
                } else ""
                val entry = Ole2DirEntry(name, objType, startSec, size)
                if (objType == 5) rootEntry = entry else entries.add(entry)
            }
            off += 128
        }

        // MiniStream & MiniFAT for streams smaller than miniCutoff
        val miniStreamBytes = rootEntry?.takeIf { it.startSector >= 0 }?.let {
            readSectorChain(it.startSector, it.size)
        } ?: ByteArray(0)

        val miniFatRaw = if (miniFatStart >= 0) readSectorChain(miniFatStart) else ByteArray(0)
        val miniFat = IntArray(miniFatRaw.size / 4) { idx -> i32(miniFatRaw, idx * 4) }

        fun readMiniChain(startSec: Int, expectedSize: Long): ByteArray {
            val out = ByteArrayOutputStream()
            var cur = startSec
            val visited = HashSet<Int>()
            while (cur >= 0 && cur < miniFat.size && visited.add(cur)) {
                val mOff = cur * miniSectorSize
                if (mOff < 0 || mOff + miniSectorSize > miniStreamBytes.size) break
                out.write(miniStreamBytes, mOff, miniSectorSize)
                if (out.size() >= expectedSize) break
                cur = miniFat[cur]
            }
            val arr = out.toByteArray()
            return if (arr.size > expectedSize) arr.copyOf(expectedSize.toInt()) else arr
        }

        for (e in entries) {
            val lower = e.name.lowercase(Locale.US)
            if (lower in setOf("worddocument", "1table", "0table", "data")) {
                val data = if (e.size < miniCutoff && miniStreamBytes.isNotEmpty()) {
                    readMiniChain(e.startSector, e.size)
                } else {
                    readSectorChain(e.startSector, e.size)
                }
                result[lower] = data
            }
        }
        return result
    }

    private fun extractPieceTableText(
        wordDoc: ByteArray,
        tableStream: ByteArray,
        fcClx: Int,
        lcbClx: Int,
        ccpText: Int
    ): String {
        var pos = fcClx
        val end = (fcClx + lcbClx).coerceAtMost(tableStream.size)
        while (pos < end) {
            val clxt = tableStream[pos].toInt() and 0xFF
            if (clxt == 0x01) {
                if (pos + 3 > end) break
                val cb = u16(tableStream, pos + 1)
                pos += 3 + cb
            } else if (clxt == 0x02) {
                if (pos + 5 > end) break
                val lcb = i32(tableStream, pos + 1)
                val plcStart = pos + 5
                if (lcb < 16 || plcStart + lcb > end) break
                val pieceCount = (lcb - 4) / 12
                val sb = StringBuilder()
                val cp1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

                for (i in 0 until pieceCount) {
                    val cpStart = i32(tableStream, plcStart + i * 4)
                    val cpEnd = i32(tableStream, plcStart + (i + 1) * 4)
                    val charCount = (cpEnd - cpStart).coerceAtLeast(0)
                    if (charCount == 0) continue

                    val pcdOff = plcStart + (pieceCount + 1) * 4 + i * 8
                    if (pcdOff + 8 > tableStream.size) break
                    val fcRaw = u32(tableStream, pcdOff + 2)
                    val isCompressed = (fcRaw and 0x40000000L) != 0L
                    if (isCompressed) {
                        val byteOffset = ((fcRaw and 0x3FFFFFFFL) / 2L).toInt()
                        if (byteOffset in 0 until wordDoc.size) {
                            val len = charCount.coerceAtMost(wordDoc.size - byteOffset)
                            sb.append(String(wordDoc, byteOffset, len, cp1252))
                        }
                    } else {
                        val byteOffset = fcRaw.toInt()
                        val byteLen = charCount * 2
                        if (byteOffset in 0 until wordDoc.size) {
                            val len = byteLen.coerceAtMost(wordDoc.size - byteOffset)
                            val evenLen = len - (len % 2)
                            if (evenLen > 0) {
                                sb.append(String(wordDoc, byteOffset, evenLen, Charsets.UTF_16LE))
                            }
                        }
                    }
                    if (ccpText > 0 && sb.length >= ccpText) break
                }
                val full = sb.toString()
                return if (ccpText in 1 until full.length) full.substring(0, ccpText) else full
            } else {
                break
            }
        }
        return extractFallbackWordBinaryText(wordDoc)
    }

    private fun extractFallbackWordBinaryText(wordDoc: ByteArray): String {
        val sb = StringBuilder()
        var i = 0
        while (i + 1 < wordDoc.size) {
            val ch = ((wordDoc[i].toInt() and 0xFF) or ((wordDoc[i + 1].toInt() and 0xFF) shl 8)).toChar()
            if (ch == '\r' || ch == '\n' || ch == '\t' || ch.code in 0x20..0x7E || ch.code in 0x0980..0x09FF) {
                sb.append(ch)
            }
            i += 2
        }
        return sb.toString()
    }

    private fun extractEmbeddedImagesFromBinary(
        bytes: ByteArray,
        mediaOutputDir: File,
        outUrls: MutableList<String>,
        startIndex: Int
    ): Int {
        var idx = startIndex
        var i = 0
        while (i + 16 < bytes.size && outUrls.size < 40) {
            // PNG signature: 89 50 4E 47 0D 0A 1A 0A
            if (bytes[i] == 0x89.toByte() && bytes[i + 1] == 0x50.toByte() &&
                bytes[i + 2] == 0x4E.toByte() && bytes[i + 3] == 0x47.toByte() &&
                bytes[i + 4] == 0x0D.toByte() && bytes[i + 5] == 0x0A.toByte() &&
                bytes[i + 6] == 0x1A.toByte() && bytes[i + 7] == 0x0A.toByte()
            ) {
                val endPos = findPngEnd(bytes, i)
                if (endPos > i + 64 && endPos - i <= 8 * 1024 * 1024) {
                    val fileName = "doc_img_${idx++}.png"
                    File(mediaOutputDir, fileName).writeBytes(bytes.copyOfRange(i, endPos))
                    outUrls.add("https://bookassets.local/media/$fileName")
                    i = endPos
                    continue
                }
            }
            // JPEG signature: FF D8 FF (E0..EF)
            if (bytes[i] == 0xFF.toByte() && bytes[i + 1] == 0xD8.toByte() &&
                bytes[i + 2] == 0xFF.toByte() && ((bytes[i + 3].toInt() and 0xF0) == 0xE0)
            ) {
                val endPos = findJpegEnd(bytes, i)
                if (endPos > i + 256 && endPos - i <= 8 * 1024 * 1024) {
                    val fileName = "doc_img_${idx++}.jpg"
                    File(mediaOutputDir, fileName).writeBytes(bytes.copyOfRange(i, endPos))
                    outUrls.add("https://bookassets.local/media/$fileName")
                    i = endPos
                    continue
                }
            }
            i++
        }
        return idx
    }

    private fun findPngEnd(bytes: ByteArray, start: Int): Int {
        var pos = start + 8
        while (pos + 12 <= bytes.size) {
            val len = ((bytes[pos].toInt() and 0xFF) shl 24) or
                ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            if (len < 0 || pos + 12 + len > bytes.size) return -1
            val isIend = bytes[pos + 4] == 'I'.code.toByte() &&
                bytes[pos + 5] == 'E'.code.toByte() &&
                bytes[pos + 6] == 'N'.code.toByte() &&
                bytes[pos + 7] == 'D'.code.toByte()
            pos += 12 + len
            if (isIend) return pos
        }
        return -1
    }

    private fun findJpegEnd(bytes: ByteArray, start: Int): Int {
        var pos = start + 2
        while (pos + 1 < bytes.size && pos - start < 8 * 1024 * 1024) {
            if (bytes[pos] == 0xFF.toByte() && bytes[pos + 1] == 0xD9.toByte()) {
                return pos + 2
            }
            pos++
        }
        return -1
    }

    private fun buildBlocksFromWordText(
        rawText: String,
        extractedImageUrls: List<String>
    ): List<DocxRichHtmlConverter.RichBlock> {
        val cleaned = stripWordFieldCodes(rawText)
        val blocks = mutableListOf<DocxRichHtmlConverter.RichBlock>()
        val pendingTableRows = mutableListOf<List<String>>()
        val currentTableRow = mutableListOf<String>()
        var imgIndex = 0

        fun flushTable() {
            if (pendingTableRows.isEmpty()) return
            val sb = StringBuilder()
            val plainRows = mutableListOf<String>()
            sb.append("""<div class="word-table-wrap"><table class="word-table">""")
            pendingTableRows.forEachIndexed { rIdx, row ->
                if (rIdx == 0) sb.append("<thead><tr>") else {
                    if (rIdx == 1) sb.append("<tbody>")
                    sb.append("<tr>")
                }
                val tag = if (rIdx == 0) "th" else "td"
                for (cell in row) {
                    val safeCell = DocxXmlUtils.htmlEscape(cell).replace("\n", "<br/>")
                    sb.append("<$tag>${safeCell.ifBlank { "&nbsp;" }}</$tag>")
                }
                sb.append("</tr>")
                if (rIdx == 0) sb.append("</thead>")
                plainRows.add(row.joinToString(" | "))
            }
            if (pendingTableRows.size > 1) sb.append("</tbody>")
            sb.append("</table></div>")
            val plain = plainRows.joinToString("\n")
            blocks.add(
                DocxRichHtmlConverter.RichBlock(
                    html = sb.toString(),
                    plainText = plain,
                    visualWeight = maxOf(35, plain.split(Regex("\\s+")).size + pendingTableRows.size * 10)
                )
            )
            pendingTableRows.clear()
        }

        val segments = cleaned.split('\r')
        for (seg in segments) {
            if (seg.contains('\u0007')) {
                val parts = seg.split('\u0007')
                for (p in parts) {
                    val t = p.replace("\u000B", "\n").trim()
                    if (t.isNotBlank()) currentTableRow.add(t)
                }
                if (seg.endsWith("\u0007\u0007") || (seg == "\u0007" && currentTableRow.isNotEmpty())) {
                    if (currentTableRow.isNotEmpty()) {
                        pendingTableRows.add(currentTableRow.toList())
                        currentTableRow.clear()
                    }
                }
                continue
            }

            if (currentTableRow.isNotEmpty()) {
                pendingTableRows.add(currentTableRow.toList())
                currentTableRow.clear()
            }
            flushTable()

            val hasPageBreak = seg.contains('\u000C')
            val hasPicMarker = seg.contains('\u0001') || seg.contains('\u0008')
            val text = seg
                .replace("\u000C", "")
                .replace("\u0001", "")
                .replace("\u0008", "")
                .replace("\u000B", "\n")
                .replace(Regex("[\\u0000-\\u0008\\u000E-\\u001F]"), "")
                .trim()

            if (hasPicMarker && imgIndex < extractedImageUrls.size) {
                val url = extractedImageUrls[imgIndex++]
                blocks.add(
                    DocxRichHtmlConverter.RichBlock(
                        html = """<figure class="word-figure"><img class="word-img" src="${DocxXmlUtils.htmlEscape(url)}" alt="Embedded image"/></figure>""",
                        plainText = "",
                        pageBreakBefore = hasPageBreak,
                        visualWeight = 60
                    )
                )
            }

            if (text.isBlank()) {
                if (hasPageBreak && blocks.isNotEmpty()) {
                    val last = blocks.removeAt(blocks.lastIndex)
                    blocks.add(last.copy(pageBreakAfter = true))
                }
                continue
            }

            val isBullet = text.startsWith("•") || text.startsWith("▪") || text.startsWith("- ") || text.startsWith("* ")
            val isNumbered = Regex("""^(?:\d+|[০-৯]+|[a-zA-Z]|[ivxIVX]+)[.)]\s+.+""").matches(text)
            val isHeading = !isBullet && !isNumbered && text.length in 3..80 && !text.endsWith(".") &&
                (Regex("""^(?:chapter|unit|lesson|part|module|section|অধ্যায়|অধ্যায়|পরিচ্ছেদ|পাঠ)\b.*""", RegexOption.IGNORE_CASE).matches(text) ||
                    (text == text.uppercase(Locale.US) && text.any { it.isLetter() }))

            val escapedHtml = DocxXmlUtils.htmlEscape(text).replace("\n", "<br/>")
            val block = when {
                isHeading -> DocxRichHtmlConverter.RichBlock(
                    html = """<h2 class="word-h2">$escapedHtml</h2>""",
                    plainText = text,
                    headingLevel = 2,
                    headingTitle = text,
                    pageBreakBefore = hasPageBreak,
                    visualWeight = maxOf(8, text.split(Regex("\\s+")).size)
                )
                isBullet -> {
                    val marker = text.first().toString()
                    val body = DocxXmlUtils.htmlEscape(text.drop(1).trim()).replace("\n", "<br/>")
                    DocxRichHtmlConverter.RichBlock(
                        html = """<div class="word-li word-bullet" style="padding-left:20pt;"><span class="word-li-marker">${DocxXmlUtils.htmlEscape(marker)}</span><span class="word-li-body">$body</span></div>""",
                        plainText = text,
                        pageBreakBefore = hasPageBreak,
                        visualWeight = maxOf(4, text.split(Regex("\\s+")).size)
                    )
                }
                isNumbered -> {
                    val spIdx = text.indexOf(' ')
                    val marker = if (spIdx > 0) text.substring(0, spIdx) else ""
                    val body = if (spIdx > 0) DocxXmlUtils.htmlEscape(text.substring(spIdx + 1).trim()).replace("\n", "<br/>") else escapedHtml
                    DocxRichHtmlConverter.RichBlock(
                        html = """<div class="word-li word-ordered" style="padding-left:22pt;"><span class="word-li-marker">${DocxXmlUtils.htmlEscape(marker)}</span><span class="word-li-body">$body</span></div>""",
                        plainText = text,
                        pageBreakBefore = hasPageBreak,
                        visualWeight = maxOf(4, text.split(Regex("\\s+")).size)
                    )
                }
                else -> DocxRichHtmlConverter.RichBlock(
                    html = """<p class="word-p">$escapedHtml</p>""",
                    plainText = text,
                    pageBreakBefore = hasPageBreak,
                    visualWeight = maxOf(4, text.split(Regex("\\s+")).size)
                )
            }
            blocks.add(block)
        }

        if (currentTableRow.isNotEmpty()) {
            pendingTableRows.add(currentTableRow.toList())
        }
        flushTable()

        // Append any remaining extracted images not tied to an inline marker
        while (imgIndex < extractedImageUrls.size) {
            val url = extractedImageUrls[imgIndex++]
            blocks.add(
                DocxRichHtmlConverter.RichBlock(
                    html = """<figure class="word-figure"><img class="word-img" src="${DocxXmlUtils.htmlEscape(url)}" alt="Embedded image"/></figure>""",
                    plainText = "",
                    visualWeight = 60
                )
            )
        }

        return blocks
    }

    private fun stripWordFieldCodes(raw: String): String {
        val sb = StringBuilder(raw.length)
        var fieldDepth = 0
        var inInstruction = false
        for (ch in raw) {
            when (ch) {
                '\u0013' -> {
                    fieldDepth++
                    inInstruction = true
                }
                '\u0014' -> {
                    if (fieldDepth > 0) inInstruction = false
                }
                '\u0015' -> {
                    if (fieldDepth > 0) fieldDepth--
                    if (fieldDepth == 0) inInstruction = false
                }
                else -> {
                    if (!inInstruction) sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    // -------------------------------------------------------------------------
    // 2. RTF (.rtf or RTF-in-.doc) Parser with Formatting, Tables & Images
    // -------------------------------------------------------------------------

    private data class RtfState(
        var bold: Boolean = false,
        var italic: Boolean = false,
        var underline: Boolean = false,
        var strike: Boolean = false,
        var superScript: Boolean = false,
        var subScript: Boolean = false,
        var fontSizePt: Float = 11f,
        var colorIdx: Int = 0,
        var align: String = "left",
        var inTable: Boolean = false,
        var skipGroup: Boolean = false
    )

    private fun parseRtfDocument(
        bookId: String,
        bytes: ByteArray,
        mediaOutputDir: File,
        fallbackTitle: String
    ): ParsedBookContent {
        val rtf = bytes.toString(Charsets.ISO_8859_1)
        val colorTable = parseRtfColorTable(rtf)
        val blocks = mutableListOf<DocxRichHtmlConverter.RichBlock>()
        val stack = ArrayDeque<RtfState>()
        var state = RtfState()

        val curHtml = StringBuilder()
        val curPlain = StringBuilder()
        val pendingTableRows = mutableListOf<List<Pair<String, String>>>()
        val currentRowCells = mutableListOf<Pair<String, String>>()
        var pageBreakNext = false
        var imgCounter = 1

        fun emitStyledChunk(text: String) {
            if (text.isEmpty() || state.skipGroup) return
            curPlain.append(text)
            var h = DocxXmlUtils.htmlEscape(text)
            if (state.bold) h = "<strong>$h</strong>"
            if (state.italic) h = "<em>$h</em>"
            if (state.superScript) h = "<sup>$h</sup>"
            if (state.subScript) h = "<sub>$h</sub>"
            val css = StringBuilder()
            if (state.underline) css.append("text-decoration:underline;")
            if (state.strike) css.append("text-decoration:line-through;")
            val color = colorTable.getOrNull(state.colorIdx)
            if (!color.isNullOrBlank() && !DocxXmlUtils.isDarkTextColor(color)) {
                css.append("color:$color;")
            }
            val ratio = (state.fontSizePt / 11f).coerceIn(0.75f, 2.2f)
            if (kotlin.math.abs(ratio - 1f) > 0.1f) {
                css.append(String.format(Locale.US, "font-size:%.2fem;", ratio))
            }
            if (css.isNotEmpty()) h = """<span style="$css">$h</span>"""
            curHtml.append(h)
        }

        fun flushTableIfAny() {
            if (pendingTableRows.isEmpty()) return
            val sb = StringBuilder("""<div class="word-table-wrap"><table class="word-table">""")
            val plainRows = mutableListOf<String>()
            pendingTableRows.forEachIndexed { rIdx, row ->
                if (rIdx == 0) sb.append("<thead><tr>") else {
                    if (rIdx == 1) sb.append("<tbody>")
                    sb.append("<tr>")
                }
                val tag = if (rIdx == 0) "th" else "td"
                row.forEach { (h, _) -> sb.append("<$tag>${h.ifBlank { "&nbsp;" }}</$tag>") }
                sb.append("</tr>")
                if (rIdx == 0) sb.append("</thead>")
                plainRows.add(row.joinToString(" | ") { it.second })
            }
            if (pendingTableRows.size > 1) sb.append("</tbody>")
            sb.append("</table></div>")
            val plain = plainRows.joinToString("\n")
            blocks.add(
                DocxRichHtmlConverter.RichBlock(
                    html = sb.toString(),
                    plainText = plain,
                    visualWeight = maxOf(35, plain.split(Regex("\\s+")).size + pendingTableRows.size * 10)
                )
            )
            pendingTableRows.clear()
        }

        fun flushParagraph() {
            val h = curHtml.toString().trim()
            val p = curPlain.toString().trim()
            curHtml.setLength(0)
            curPlain.setLength(0)
            if (h.isBlank() && p.isBlank()) return
            flushTableIfAny()
            val alignCss = if (state.align != "left") "text-align:${state.align};" else ""
            val isHeading = state.fontSizePt >= 14f && p.length in 2..90
            val block = if (isHeading) {
                val cleanHeadingHtml = h.replaceFirst(Regex("""^(?:\s|&nbsp;|&#160;)+""", RegexOption.IGNORE_CASE), "")
                DocxRichHtmlConverter.RichBlock(
                    html = """<h2 class="word-h2" style="$alignCss">$cleanHeadingHtml</h2>""",
                    plainText = p,
                    headingLevel = 2,
                    headingTitle = p,
                    pageBreakBefore = pageBreakNext,
                    visualWeight = maxOf(8, p.split(Regex("\\s+")).size)
                )
            } else {
                DocxRichHtmlConverter.RichBlock(
                    html = """<p class="word-p" style="$alignCss">$h</p>""",
                    plainText = p,
                    pageBreakBefore = pageBreakNext,
                    visualWeight = maxOf(4, p.split(Regex("\\s+")).size)
                )
            }
            pageBreakNext = false
            blocks.add(block)
        }

        val skippedDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "header", "footer",
            "headerl", "headerr", "headerf", "footerl", "footerr", "footerf",
            "listtable", "listoverridetable", "revtbl", "rsidtbl", "generator", "xmlnstbl"
        )

        var i = 0
        val len = rtf.length
        while (i < len) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    stack.addLast(state.copy())
                    i++
                }
                '}' -> {
                    state = if (stack.isNotEmpty()) stack.removeLast() else RtfState()
                    i++
                }
                '\r', '\n' -> i++
                '\\' -> {
                    i++
                    if (i >= len) break
                    val next = rtf[i]
                    when {
                        next == '\\' || next == '{' || next == '}' -> {
                            emitStyledChunk(next.toString())
                            i++
                        }
                        next == '*' -> {
                            state.skipGroup = true
                            i++
                        }
                        next == '~' -> {
                            emitStyledChunk("\u00A0")
                            i++
                        }
                        next == '\'' -> {
                            if (i + 2 < len) {
                                val hex = rtf.substring(i + 1, i + 3).toIntOrNull(16)
                                if (hex != null) emitStyledChunk(hex.toChar().toString())
                                i += 3
                            } else i++
                        }
                        next.isLetter() -> {
                            val wordStart = i
                            while (i < len && rtf[i].isLetter()) i++
                            val word = rtf.substring(wordStart, i)
                            var param: Int? = null
                            if (i < len && (rtf[i] == '-' || rtf[i].isDigit())) {
                                val numStart = i
                                if (rtf[i] == '-') i++
                                while (i < len && rtf[i].isDigit()) i++
                                param = rtf.substring(numStart, i).toIntOrNull()
                            }
                            if (i < len && rtf[i] == ' ') i++

                            if (word in skippedDestinations) {
                                state.skipGroup = true
                            } else if (word == "pict" && !state.skipGroup) {
                                // Extract embedded hex PNG/JPEG image from \pict group
                                val closeIdx = findMatchingBrace(rtf, i)
                                if (closeIdx > i) {
                                    val pictBody = rtf.substring(i, closeIdx)
                                    val ext = when {
                                        pictBody.contains("\\pngblip") -> "png"
                                        pictBody.contains("\\jpegblip") -> "jpg"
                                        else -> null
                                    }
                                    if (ext != null) {
                                        val hexOnly = pictBody.replace(Regex("\\\\[a-zA-Z]+-?\\d*\\s?|[^0-9a-fA-F]"), "")
                                        val imgBytes = hexStringToBytes(hexOnly)
                                        if (imgBytes.size > 32) {
                                            val fileName = "rtf_img_${imgCounter++}.$ext"
                                            File(mediaOutputDir, fileName).writeBytes(imgBytes)
                                            curHtml.append("""<figure class="word-figure"><img class="word-img" src="https://bookassets.local/media/$fileName" alt="Document image"/></figure>""")
                                        }
                                    }
                                    i = closeIdx
                                }
                            } else if (!state.skipGroup) {
                                when (word) {
                                    "b" -> state.bold = (param != 0)
                                    "i" -> state.italic = (param != 0)
                                    "ul" -> state.underline = (param != 0)
                                    "ulnone" -> state.underline = false
                                    "strike" -> state.strike = (param != 0)
                                    "super" -> { state.superScript = true; state.subScript = false }
                                    "sub" -> { state.subScript = true; state.superScript = false }
                                    "nosupersub" -> { state.superScript = false; state.subScript = false }
                                    "plain" -> {
                                        state.bold = false; state.italic = false
                                        state.underline = false; state.strike = false
                                        state.superScript = false; state.subScript = false
                                        state.fontSizePt = 11f; state.colorIdx = 0
                                    }
                                    "fs" -> if (param != null && param > 0) state.fontSizePt = param / 2f
                                    "cf" -> if (param != null) state.colorIdx = param
                                    "qc" -> state.align = "center"
                                    "qr" -> state.align = "right"
                                    "qj" -> state.align = "justify"
                                    "ql" -> state.align = "left"
                                    "pard" -> { state.align = "left"; state.inTable = false }
                                    "intbl" -> state.inTable = true
                                    "cell" -> {
                                        currentRowCells.add(curHtml.toString().trim() to curPlain.toString().trim())
                                        curHtml.setLength(0)
                                        curPlain.setLength(0)
                                    }
                                    "row" -> {
                                        if (currentRowCells.isNotEmpty()) {
                                            pendingTableRows.add(currentRowCells.toList())
                                            currentRowCells.clear()
                                        }
                                    }
                                    "par" -> if (!state.inTable) flushParagraph()
                                    "line" -> { curHtml.append("<br/>"); curPlain.append('\n') }
                                    "tab" -> { curHtml.append("""<span class="word-tab">&emsp;</span>"""); curPlain.append("    ") }
                                    "page" -> { flushParagraph(); pageBreakNext = true }
                                    "u" -> if (param != null) {
                                        val code = if (param < 0) param + 65536 else param
                                        if (code in 1..0xFFFF) emitStyledChunk(code.toChar().toString())
                                        // Skip replacement character (typically '?')
                                        if (i < len && rtf[i] == '?') i++
                                    }
                                }
                            }
                        }
                        else -> i++
                    }
                }
                else -> {
                    val start = i
                    while (i < len && rtf[i] != '\\' && rtf[i] != '{' && rtf[i] != '}' && rtf[i] != '\r' && rtf[i] != '\n') {
                        i++
                    }
                    emitStyledChunk(rtf.substring(start, i))
                }
            }
        }
        flushParagraph()
        flushTableIfAny()

        val (pages, toc) = DocxRichHtmlConverter.paginateBlocks(bookId, blocks)
        return ParsedBookContent(
            title = fallbackTitle,
            author = "",
            subject = "",
            format = "DOC",
            totalPages = pages.size,
            pages = pages,
            tocEntries = toc
        )
    }

    private fun parseRtfColorTable(rtf: String): List<String?> {
        val list = mutableListOf<String?>()
        val match = Regex("""\{\\colortbl\s*;?([^}]*)\}""").find(rtf) ?: return list
        val entries = match.groupValues[1].split(';')
        list.add(null) // index 0 = auto
        for (entry in entries) {
            val r = Regex("""\\red(\d+)""").find(entry)?.groupValues?.get(1)?.toIntOrNull()
            val g = Regex("""\\green(\d+)""").find(entry)?.groupValues?.get(1)?.toIntOrNull()
            val b = Regex("""\\blue(\d+)""").find(entry)?.groupValues?.get(1)?.toIntOrNull()
            if (r != null && g != null && b != null) {
                list.add(String.format(Locale.US, "#%02X%02X%02X", r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255)))
            } else {
                list.add(null)
            }
        }
        return list
    }

    private fun findMatchingBrace(text: String, fromIndex: Int): Int {
        var depth = 1
        var i = fromIndex
        while (i < text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun hexStringToBytes(hex: String): ByteArray {
        val len = hex.length / 2
        val out = ByteArray(len)
        for (i in 0 until len) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi >= 0 && lo >= 0) out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    // -------------------------------------------------------------------------
    // 3. HTML / MHTML saved as .doc (Common MS Word / Web Export Format)
    // -------------------------------------------------------------------------

    private fun parseHtmlOrMhtmlDoc(
        bookId: String,
        bytes: ByteArray,
        mediaOutputDir: File,
        fallbackTitle: String
    ): ParsedBookContent {
        var rawHtml = bytes.toString(Charsets.UTF_8)
        val extractedMedia = mutableMapOf<String, String>()

        if (rawHtml.contains("MIME-Version:", ignoreCase = true) && rawHtml.contains("boundary=", ignoreCase = true)) {
            val (htmlPart, mediaMap) = unpackMhtml(rawHtml, mediaOutputDir)
            if (htmlPart.isNotBlank()) rawHtml = htmlPart
            extractedMedia.putAll(mediaMap)
        }

        val doc = Jsoup.parse(rawHtml)
        val docTitle = doc.title().trim()

        // Remap safe embedded images / data URIs to local book media files
        var imgCounter = 1
        for (img in doc.select("img[src]")) {
            val src = img.attr("src").trim()
            when {
                src.startsWith("data:image/", ignoreCase = true) && src.contains("base64,") -> {
                    val mime = src.substringAfter("data:image/").substringBefore(';').lowercase(Locale.US)
                    val ext = when (mime) {
                        "jpeg", "jpg" -> "jpg"
                        "png" -> "png"
                        "gif" -> "gif"
                        "webp" -> "webp"
                        else -> null
                    }
                    if (ext != null) {
                        val b64 = src.substringAfter("base64,").replace(Regex("\\s+"), "")
                        runCatching {
                            val decoded = Base64.decode(b64, Base64.DEFAULT)
                            val fileName = "html_img_${imgCounter++}.$ext"
                            File(mediaOutputDir, fileName).writeBytes(decoded)
                            img.attr("src", "https://bookassets.local/media/$fileName")
                        }
                    } else {
                        img.remove()
                    }
                }
                extractedMedia.containsKey(src) -> {
                    img.attr("src", extractedMedia[src]!!)
                }
                else -> {
                    val tail = src.substringAfterLast('/')
                    val matched = extractedMedia.entries.firstOrNull { it.key.endsWith(tail) }?.value
                    if (matched != null) img.attr("src", matched) else img.remove()
                }
            }
        }

        val safelist = Safelist.relaxed()
            .addTags("section", "article", "figure", "figcaption", "mark", "hr", "colgroup", "col")
            .addAttributes(":all", "class", "dir")
            .addAttributes("td", "colspan", "rowspan", "align", "valign")
            .addAttributes("th", "colspan", "rowspan", "align", "valign")
            .addAttributes("img", "src", "alt", "width", "height")
            .addProtocols("img", "src", "https")
            .addProtocols("a", "href", "http", "https", "mailto")

        val blocks = mutableListOf<DocxRichHtmlConverter.RichBlock>()
        for (child in doc.body().children()) {
            val cleanHtml = Jsoup.clean(child.outerHtml(), "https://bookassets.local/", safelist)
            val plain = child.text().trim()
            if (cleanHtml.isBlank() && plain.isBlank()) continue
            val tag = child.tagName().lowercase(Locale.US)
            val hLevel = when (tag) {
                "h1" -> 1; "h2" -> 2; "h3" -> 3; else -> 0
            }
            val wrappedHtml = if (tag == "table") {
                """<div class="word-table-wrap">$cleanHtml</div>"""
            } else cleanHtml
            blocks.add(
                DocxRichHtmlConverter.RichBlock(
                    html = wrappedHtml,
                    plainText = plain,
                    headingLevel = hLevel,
                    headingTitle = if (hLevel > 0) plain.take(140) else "",
                    visualWeight = maxOf(6, plain.split(Regex("\\s+")).size + if (tag == "table") 30 else 0)
                )
            )
        }

        val (pages, toc) = DocxRichHtmlConverter.paginateBlocks(bookId, blocks)
        return ParsedBookContent(
            title = docTitle.ifBlank { fallbackTitle },
            author = "",
            subject = "",
            format = "DOC",
            totalPages = pages.size,
            pages = pages,
            tocEntries = toc
        )
    }

    private fun unpackMhtml(raw: String, mediaOutputDir: File): Pair<String, Map<String, String>> {
        val boundaryMatch = Regex("""boundary=["']?([^"'\r\n;]+)["']?""", RegexOption.IGNORE_CASE).find(raw)
            ?: return "" to emptyMap()
        val boundary = "--" + boundaryMatch.groupValues[1].trim()
        val parts = raw.split(boundary)
        var htmlBody = ""
        val mediaMap = mutableMapOf<String, String>()
        var imgCounter = 1

        for (part in parts) {
            val splitIdx = part.indexOf("\r\n\r\n").takeIf { it >= 0 } ?: part.indexOf("\n\n")
            if (splitIdx < 0) continue
            val headers = part.substring(0, splitIdx)
            val body = part.substring(splitIdx).trim()
            val contentType = Regex("""Content-Type:\s*([^\r\n;]+)""", RegexOption.IGNORE_CASE)
                .find(headers)?.groupValues?.get(1)?.trim()?.lowercase(Locale.US).orEmpty()
            val location = Regex("""Content-Location:\s*([^\r\n]+)""", RegexOption.IGNORE_CASE)
                .find(headers)?.groupValues?.get(1)?.trim().orEmpty()
            val encoding = Regex("""Content-Transfer-Encoding:\s*([^\r\n]+)""", RegexOption.IGNORE_CASE)
                .find(headers)?.groupValues?.get(1)?.trim()?.lowercase(Locale.US).orEmpty()

            if (contentType.contains("text/html") && htmlBody.isBlank()) {
                htmlBody = if (encoding == "quoted-printable") decodeQuotedPrintable(body) else body
            } else if (contentType.startsWith("image/") && encoding == "base64") {
                val ext = when {
                    contentType.contains("png") -> "png"
                    contentType.contains("jpeg") || contentType.contains("jpg") -> "jpg"
                    contentType.contains("gif") -> "gif"
                    contentType.contains("webp") -> "webp"
                    else -> null
                }
                if (ext != null) {
                    runCatching {
                        val decoded = Base64.decode(body.replace(Regex("\\s+"), ""), Base64.DEFAULT)
                        val fileName = "mht_img_${imgCounter++}.$ext"
                        File(mediaOutputDir, fileName).writeBytes(decoded)
                        val url = "https://bookassets.local/media/$fileName"
                        if (location.isNotBlank()) mediaMap[location] = url
                    }
                }
            }
        }
        return htmlBody to mediaMap
    }

    private fun decodeQuotedPrintable(input: String): String {
        val unfolded = input.replace("=\r\n", "").replace("=\n", "")
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < unfolded.length) {
            if (unfolded[i] == '=' && i + 2 < unfolded.length) {
                val hex = unfolded.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    out.write(hex)
                    i += 3
                    continue
                }
            }
            out.write(unfolded[i].code and 0xFF)
            i++
        }
        return out.toByteArray().toString(Charsets.UTF_8)
    }

    // -------------------------------------------------------------------------
    // 4. Word 2003 XML (WordprocessingML) & Plain Fallback
    // -------------------------------------------------------------------------

    private fun parseWord2003Xml(
        bookId: String,
        bytes: ByteArray,
        fallbackTitle: String
    ): ParsedBookContent {
        val doc = DocxXmlUtils.parseXmlSecurely(bytes)
            ?: return parsePlainFallback(bookId, bytes, fallbackTitle)
        val body = DocxXmlUtils.findFirstDescendant(doc.documentElement, "body") ?: doc.documentElement
        val blocks = mutableListOf<DocxRichHtmlConverter.RichBlock>()
        for (child in DocxXmlUtils.childElements(body)) {
            val ln = DocxXmlUtils.localName(child)
            if (ln == "p") {
                val text = child.textContent?.trim().orEmpty()
                if (text.isNotBlank()) {
                    blocks.add(
                        DocxRichHtmlConverter.RichBlock(
                            html = """<p class="word-p">${DocxXmlUtils.htmlEscape(text)}</p>""",
                            plainText = text,
                            visualWeight = maxOf(4, text.split(Regex("\\s+")).size)
                        )
                    )
                }
            } else if (ln == "tbl") {
                val rows = DocxXmlUtils.childElements(child).filter { DocxXmlUtils.localName(it) == "tr" }
                if (rows.isNotEmpty()) {
                    val sb = StringBuilder("""<div class="word-table-wrap"><table class="word-table"><tbody>""")
                    val plainRows = mutableListOf<String>()
                    for (tr in rows) {
                        sb.append("<tr>")
                        val cells = DocxXmlUtils.childElements(tr)
                            .filter { DocxXmlUtils.localName(it) == "tc" }
                            .map { it.textContent?.trim().orEmpty() }
                        cells.forEach { sb.append("<td>${DocxXmlUtils.htmlEscape(it).ifBlank { "&nbsp;" }}</td>") }
                        sb.append("</tr>")
                        plainRows.add(cells.joinToString(" | "))
                    }
                    sb.append("</tbody></table></div>")
                    blocks.add(
                        DocxRichHtmlConverter.RichBlock(
                            html = sb.toString(),
                            plainText = plainRows.joinToString("\n"),
                            visualWeight = maxOf(30, rows.size * 12)
                        )
                    )
                }
            }
        }
        val (pages, toc) = DocxRichHtmlConverter.paginateBlocks(bookId, blocks)
        return ParsedBookContent(
            title = fallbackTitle,
            author = "",
            subject = "",
            format = "DOC",
            totalPages = pages.size,
            pages = pages,
            tocEntries = toc
        )
    }

    private fun parsePlainFallback(
        bookId: String,
        bytes: ByteArray,
        fallbackTitle: String
    ): ParsedBookContent {
        val text = bytes.toString(Charsets.UTF_8)
        val blocks = buildBlocksFromWordText(text.replace("\n", "\r"), emptyList())
        val (pages, toc) = DocxRichHtmlConverter.paginateBlocks(bookId, blocks)
        return ParsedBookContent(
            title = fallbackTitle,
            author = "",
            subject = "",
            format = "DOC",
            totalPages = pages.size,
            pages = pages,
            tocEntries = toc
        )
    }

    // Little-endian integer helpers
    private fun u16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun i32(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun u32(b: ByteArray, off: Int): Long =
        i32(b, off).toLong() and 0xFFFFFFFFL
}
