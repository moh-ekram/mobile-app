package com.example.data.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.MetricAffectingSpan
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.ArticleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.min

/**
 * Structured content blocks extracted from saved article text/markdown.
 * Kept pure-Kotlin so unit tests can run directly on the JVM.
 */
sealed class ArticleContentBlock {
    data class Heading(val level: Int, val text: String) : ArticleContentBlock()
    data class BulletItem(val marker: String, val text: String, val isOrdered: Boolean) : ArticleContentBlock()
    data class Blockquote(val text: String) : ArticleContentBlock()
    data class ImageBlock(val caption: String, val url: String) : ArticleContentBlock()
    data class TableBlock(
        val headers: List<String>,
        val rows: List<List<String>>,
        val hasHeaderRow: Boolean = true
    ) : ArticleContentBlock()
    data class CodeBlock(val language: String, val code: String) : ArticleContentBlock()
    object DividerBlock : ArticleContentBlock()
    data class Paragraph(val text: String) : ArticleContentBlock()
}

data class InlineRichSegment(
    val text: String,
    val url: String? = null,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isCode: Boolean = false,
    val isStrikethrough: Boolean = false
)

data class ScriptRun(
    val text: String,
    val isBengali: Boolean
)

data class TocEntryInfo(
    val index: Int,
    val articleId: String,
    val title: String,
    val author: String,
    val websiteName: String,
    val startPage: Int
)

data class GeneratedBookPdfResult(
    val pdfFile: File,
    val pageCount: Int,
    val tocPageCount: Int,
    val tocEntries: List<TocEntryInfo>,
    val bookTitle: String
)

data class DownloadedPdfInfo(
    val uri: Uri,
    val fileName: String,
    val displayLocation: String
)

object ArticleRichContentParser {

    private val markdownLinkRegex = Regex("""\[([^\]]+)]\((https?://[^)\s]+)\)""")
    private val imageBlockRegex = Regex("""^!\[([^\]]*)]\((https?://[^)\s]+)\)$""")
    private val rawUrlRegex = Regex("""https?://[^\s<>()]+""")
    private val orderedListRegex = Regex("""^(\d{1,3}[.)])\s+(.*)$""")

    fun parseArticleIdsJson(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx, "").trim().takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encodeArticleIdsJson(ids: List<String>): String {
        val arr = JSONArray()
        ids.distinct().forEach { arr.put(it) }
        return arr.toString()
    }

    fun isBengaliChar(ch: Char): Boolean = ch in '\u0980'..'\u09FF'

    /**
     * Splits text into contiguous Bengali vs non-Bengali (English/Latin/numbers) runs
     * so bilingual typography applies Aikya for Bengali and Times New Roman for English.
     */
    fun splitScriptRuns(text: String): List<ScriptRun> {
        if (text.isEmpty()) return emptyList()
        val runs = mutableListOf<ScriptRun>()
        var currentIsBengali: Boolean? = null
        val sb = StringBuilder()

        for (ch in text) {
            val charScript: Boolean? = when {
                isBengaliChar(ch) -> true
                ch.isLetter() -> false
                else -> null
            }
            val effectiveIsBengali = charScript ?: (currentIsBengali ?: false)
            if (currentIsBengali == null) {
                currentIsBengali = effectiveIsBengali
                sb.append(ch)
            } else if (charScript != null && charScript != currentIsBengali) {
                if (sb.isNotEmpty()) {
                    runs.add(ScriptRun(sb.toString(), currentIsBengali))
                    sb.setLength(0)
                }
                currentIsBengali = charScript
                sb.append(ch)
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) {
            runs.add(ScriptRun(sb.toString(), currentIsBengali ?: false))
        }
        return runs
    }

    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    private val shareAndUiLabels = setOf(
        "email", "e-mail", "email this", "email article", "share via email",
        "facebook", "flipboard", "twitter", "x", "linkedin", "whatsapp",
        "telegram", "reddit", "pinterest", "threads", "bluesky", "mastodon",
        "instagram", "youtube", "tiktok", "snapchat", "pocket", "tumblr",
        "copy link", "copy url", "share", "share this", "share article",
        "print", "print article", "sms", "text", "gift article",
        "save article", "bookmark", "subscribe", "newsletter", "sign in",
        "log in", "comments", "view comments", "leave a comment",
        "back to top", "read more", "get app", "download app"
    )

    private val noiseParagraphPrefixes = listOf(
        "tags:", "topics:", "keywords:", "filed under:", "categories:",
        "more on:", "related topics:", "related stories:",
        "share this article", "share this story", "share via email",
        "follow us on", "join us on", "sign up for our", "sign up for the",
        "subscribe to our", "get our daily", "get the latest",
        "email the author", "email us at", "send news tips", "contact the newsroom",
        "npr does not offer or accept money for coverage",
        "all rights reserved", "copyright ©"
    )

    private fun stripMarkdownLinkWrapper(text: String): Pair<String, String?> {
        val m = markdownLinkRegex.matchEntire(text.trim())
        return if (m != null) {
            m.groupValues[1].trim() to m.groupValues[2].trim()
        } else {
            text.trim() to null
        }
    }

    private fun isShareOrTagUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("mailto:") ||
            lower.contains("/tag/") ||
            lower.contains("/tags/") ||
            lower.contains("/topic/") ||
            lower.contains("/topics/") ||
            lower.contains("facebook.com/sharer") ||
            lower.contains("facebook.com/dialog/share") ||
            lower.contains("twitter.com/intent") ||
            lower.contains("twitter.com/share") ||
            lower.contains("x.com/intent") ||
            lower.contains("flipboard.com/bookmarklet") ||
            lower.contains("linkedin.com/share") ||
            lower.contains("linkedin.com/sharing") ||
            lower.contains("api.whatsapp.com") ||
            lower.contains("t.me/share") ||
            lower.contains("reddit.com/submit")
    }

    fun isShareOrSocialItem(rawItemText: String): Boolean {
        val (label, url) = stripMarkdownLinkWrapper(rawItemText)
        if (url != null && isShareOrTagUrl(url)) return true
        val norm = label.lowercase().replace(Regex("""[^\p{L}\p{N}\s-]"""), "").trim()
        if (norm in shareAndUiLabels) return true
        if (emailRegex.containsMatchIn(label) && label.length <= 80) return true
        return false
    }

    fun isNoiseParagraph(rawText: String): Boolean {
        val plain = cleanInlineMarkup(rawText).trim()
        if (plain.isBlank()) return true
        val lower = plain.lowercase()
        if (noiseParagraphPrefixes.any { lower.startsWith(it) }) return true
        if (lower.contains("npr does not offer or accept money for coverage")) return true
        if ((lower.startsWith("©") || lower.startsWith("copyright")) && plain.length < 160) return true
        // Short standalone email/contact blurbs ("Questions? Tips? Email foo@bar.com")
        if (emailRegex.containsMatchIn(plain) && plain.length <= 130 &&
            (lower.contains("email") || lower.contains("contact") || lower.contains("tip") || lower.contains("reach ") || plain.split(Regex("""\s+""")).size <= 5)
        ) {
            return true
        }
        // Standalone share / tag-only paragraph (single link or single share label)
        if (plain.length <= 80 && isShareOrSocialItem(rawText)) return true
        return false
    }

    private fun isShortPlainTagOrLabel(rawItemText: String): Boolean {
        val (label, _) = stripMarkdownLinkWrapper(rawItemText)
        val trimmed = label.trim()
        if (trimmed.isEmpty() || trimmed.length > 40) return false
        if (trimmed.endsWith('.') || trimmed.endsWith('!') || trimmed.endsWith('?')) return false
        return trimmed.split(Regex("""\s+""")).size <= 3
    }

    private fun filterBoilerplateBlocks(blocks: List<ArticleContentBlock>): List<ArticleContentBlock> {
        val out = mutableListOf<ArticleContentBlock>()
        var i = 0
        while (i < blocks.size) {
            val block = blocks[i]
            if (block is ArticleContentBlock.BulletItem) {
                // Collect contiguous bullet run to detect tag/share lists as a unit
                val run = mutableListOf<ArticleContentBlock.BulletItem>()
                while (i < blocks.size && blocks[i] is ArticleContentBlock.BulletItem) {
                    run.add(blocks[i] as ArticleContentBlock.BulletItem)
                    i++
                }
                val shareHits = run.count { isShareOrSocialItem(it.text) }
                val allShortTagsOrShare = run.all { isShareOrSocialItem(it.text) || isShortPlainTagOrLabel(it.text) }
                if (shareHits >= 1 && allShortTagsOrShare) {
                    // Drop entire tag + share bullet list (e.g. trump / Facebook / Flipboard / Email)
                    continue
                }
                for (item in run) {
                    if (!isShareOrSocialItem(item.text)) {
                        out.add(item)
                    }
                }
            } else {
                val keep = when (block) {
                    is ArticleContentBlock.Paragraph -> !isNoiseParagraph(block.text)
                    is ArticleContentBlock.Heading -> !isNoiseParagraph(block.text) && block.text.lowercase() !in shareAndUiLabels
                    is ArticleContentBlock.Blockquote -> !isNoiseParagraph(block.text)
                    else -> true
                }
                if (keep) out.add(block)
                i++
            }
        }
        return out
    }

    private val zeroWidthAndControlRegex = Regex("""[\u200B\u200E\u200F\uFEFF]""")
    private val atxHeadingRegex = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
    private val compactHashHeadingRegex = Regex("""^(#{2,6})\s*(.+?)\s*#*$""")
    private val bulletItemRegex = Regex("""^\s{0,6}(?:(✓|✔|→)|[•●▪◦▫‣\-*+–—])\s+(.+)$""")
    private val horizontalRuleRegex = Regex("""^\s*(?:[-*_]{3,}|={3,}|(?:-\s+){2,}-|(?:\*\s+){2,}\*)\s*$""")
    private val setextEqualsRegex = Regex("""^\s*={3,}\s*$""")
    private val setextDashRegex = Regex("""^\s*-{3,}\s*$""")
    private val boxBorderLineRegex = Regex("""^[\s+┌┐└┘├┤┬┴┼╔╗╚╝╠╣╦╩╬─═|-]+$""")
    private val markdownSeparatorCellRegex = Regex("""^:?-{2,}:?$""")
    private val multiSpaceSplitRegex = Regex("""\s{2,}""")
    private val dashedColumnRuleRegex = Regex("""^\s*-{2,}(?:\s{2,}-{2,})+\s*$""")
    private val htmlTableBlockRegex = Regex("""<table\b[^>]*>(.*?)</table>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val htmlRowRegex = Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val htmlCellRegex = Regex("""<t[hd]\b[^>]*>(.*?)</t[hd]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val htmlTagStripRegex = Regex("""<[^>]+>""")
    private val inlineStyleRegex = Regex(
        """(`[^`\n]+`|\*\*\*[^*\n]+?\*\*\*|___[^_\n]+?___|~~[^~\n]+?~~|\*\*[^*\n]+?\*\*|__[^_\n]+?__|(?<!\*)\*[^*\s](?:[^*\n]*?[^*\s])?\*(?!\*)|(?<![\w\u0980-\u09FF])_[^_\s](?:[^_\n]*?[^_\s])?_(?![\w\u0980-\u09FF]))"""
    )

    fun decodeCommonEntities(text: String): String {
        if (!text.contains('&')) return text
        return text
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&#160;", " ")
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#34;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&rsquo;", "’", ignoreCase = true)
            .replace("&lsquo;", "‘", ignoreCase = true)
            .replace("&rdquo;", "”", ignoreCase = true)
            .replace("&ldquo;", "“", ignoreCase = true)
            .replace("&mdash;", "—", ignoreCase = true)
            .replace("&ndash;", "–", ignoreCase = true)
            .replace("&hellip;", "…", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
    }

    fun normalizePastedFormatting(rawContent: String): String {
        var text = rawContent
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(zeroWidthAndControlRegex, "")
            .replace('\u00A0', ' ')
            .replace('\u2007', ' ')
            .replace('\u202F', ' ')

        if (text.contains("<table", ignoreCase = true) && text.contains("<tr", ignoreCase = true)) {
            text = htmlTableBlockRegex.replace(text) { match ->
                val rows = htmlRowRegex.findAll(match.groupValues[1]).map { rowMatch ->
                    htmlCellRegex.findAll(rowMatch.groupValues[1]).map { cellMatch ->
                        decodeCommonEntities(
                            cellMatch.groupValues[1]
                                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), " ")
                                .replace(htmlTagStripRegex, "")
                                .replace(Regex("""\s+"""), " ")
                                .replace("|", "/")
                                .trim()
                        )
                    }.toList()
                }.filter { it.isNotEmpty() }.toList()

                if (rows.isEmpty() || rows.maxOf { it.size } < 2) {
                    decodeCommonEntities(match.value.replace(htmlTagStripRegex, " ").trim())
                } else {
                    formatRowsAsMarkdownTable(rows.first(), rows.drop(1))
                }
            }
        }

        if (Regex("""<(?:p|br|div|li|h[1-6]|blockquote)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            text = text
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""</(?:p|div|li|h[1-6]|blockquote)>""", RegexOption.IGNORE_CASE), "\n\n")
                .replace(Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE), "• ")
                .replace(Regex("""<h[12]\b[^>]*>""", RegexOption.IGNORE_CASE), "## ")
                .replace(Regex("""<h[3-6]\b[^>]*>""", RegexOption.IGNORE_CASE), "### ")
                .replace(Regex("""<blockquote\b[^>]*>""", RegexOption.IGNORE_CASE), "> ")
                .replace(Regex("""<(?:strong|b)\b[^>]*>""", RegexOption.IGNORE_CASE), "**")
                .replace(Regex("""</(?:strong|b)>""", RegexOption.IGNORE_CASE), "**")
                .replace(Regex("""<(?:em|i)\b[^>]*>""", RegexOption.IGNORE_CASE), "*")
                .replace(Regex("""</(?:em|i)>""", RegexOption.IGNORE_CASE), "*")
                .replace(htmlTagStripRegex, "")
        }

        text = decodeCommonEntities(text)
        return normalizeTablesInText(text)
    }

    fun formatRowsAsMarkdownTable(headers: List<String>, rows: List<List<String>>): String {
        val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        val normHeader = (0 until colCount).map { idx ->
            headers.getOrNull(idx).orEmpty().replace("|", "\\|").replace(Regex("""\s+"""), " ").trim()
        }
        val sep = List(colCount) { "---" }
        val sb = StringBuilder()
        sb.append("| ").append(normHeader.joinToString(" | ")).append(" |")
        sb.append("\n| ").append(sep.joinToString(" | ")).append(" |")
        for (row in rows) {
            val normRow = (0 until colCount).map { idx ->
                row.getOrNull(idx).orEmpty().replace("|", "\\|").replace(Regex("""\s+"""), " ").trim()
            }
            sb.append("\n| ").append(normRow.joinToString(" | ")).append(" |")
        }
        return sb.toString()
    }

    private fun normalizeTablesInText(rawText: String): String {
        val lines = rawText.lines()
        val out = mutableListOf<String>()
        var i = 0
        var inCodeFence = false
        while (i < lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inCodeFence = !inCodeFence
                out.add(lines[i])
                i++
                continue
            }
            if (!inCodeFence) {
                val tableConsume = tryConsumeTable(lines, i)
                if (tableConsume != null) {
                    val (table, nextIdx) = tableConsume
                    out.add(formatRowsAsMarkdownTable(table.headers, table.rows))
                    i = nextIdx
                    continue
                }
            }
            out.add(lines[i])
            i++
        }
        return out.joinToString("\n")
    }

    private fun isDecorativeBoxBorder(trimmed: String): Boolean {
        if (trimmed.isBlank()) return false
        val hasBoxChar = trimmed.any { it in "┌┐└┘├┤┬┴┼╔╗╚╝╠╣╦╩╬─═" } ||
            (trimmed.contains("+") && trimmed.contains("-"))
        return hasBoxChar && boxBorderLineRegex.matches(trimmed)
    }

    private fun isMarkdownSeparatorCells(cells: List<String>): Boolean {
        if (cells.isEmpty()) return false
        var hasDash = false
        for (cell in cells) {
            val c = cell.trim()
            if (c.isEmpty()) continue
            if (!markdownSeparatorCellRegex.matches(c)) return false
            hasDash = true
        }
        return hasDash
    }

    private fun splitPipeRow(line: String): List<String>? {
        val normalized = line.trim()
            .replace('│', '|')
            .replace('║', '|')
        if (!normalized.contains('|')) return null

        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var escaped = false
        for (ch in normalized) {
            if (escaped) {
                cur.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '|') {
                cells.add(cur.toString().trim())
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
        }
        cells.add(cur.toString().trim())

        if (normalized.startsWith("|") && cells.isNotEmpty() && cells.first().isEmpty()) {
            cells.removeAt(0)
        }
        if (normalized.endsWith("|") && cells.isNotEmpty() && cells.last().isEmpty()) {
            cells.removeAt(cells.size - 1)
        }
        return cells
    }

    private fun looksLikePipeTableStart(lines: List<String>, idx: Int): Boolean {
        val t = lines[idx].trim()
        if (t.isEmpty()) return false
        if (isDecorativeBoxBorder(t)) return true
        val norm = t.replace('│', '|').replace('║', '|')
        if (!norm.replace("\\|", "").contains('|')) return false
        val cells = splitPipeRow(t) ?: return false
        if (cells.size < 2 && !norm.startsWith("|")) return false
        if (idx + 1 < lines.size) {
            val next = lines[idx + 1].trim()
            if (isDecorativeBoxBorder(next)) return true
            val nextCells = splitPipeRow(next)
            if (nextCells != null && (isMarkdownSeparatorCells(nextCells) || nextCells.size >= 2)) {
                return true
            }
        }
        return false
    }

    private fun tryConsumeTable(
        lines: List<String>,
        startIdx: Int
    ): Pair<ArticleContentBlock.TableBlock, Int>? {
        val firstTrimmed = lines[startIdx].trim()
        if (firstTrimmed.isEmpty()) return null

        // 1. Pipe / Markdown / Unicode Box-Drawing Table
        if (looksLikePipeTableStart(lines, startIdx)) {
            var j = startIdx
            var seenSeparatorIdx = -1
            val parsedRows = mutableListOf<List<String>>()
            var seenBorder = false

            while (j < lines.size) {
                val lt = lines[j].trim()
                if (lt.isEmpty()) break
                if (isDecorativeBoxBorder(lt)) {
                    seenBorder = true
                    j++
                    continue
                }
                val norm = lt.replace('│', '|').replace('║', '|')
                if (!norm.replace("\\|", "").contains('|')) break
                val cells = splitPipeRow(lt) ?: break
                if (isMarkdownSeparatorCells(cells)) {
                    if (seenSeparatorIdx == -1 && parsedRows.isNotEmpty()) {
                        seenSeparatorIdx = parsedRows.size
                    }
                    j++
                    continue
                }
                parsedRows.add(cells)
                j++
            }

            if (parsedRows.isNotEmpty()) {
                val maxCols = parsedRows.maxOf { it.size }
                val hasValidStructure = (seenSeparatorIdx >= 1 && maxCols >= 1) ||
                    (seenBorder && parsedRows.size >= 1 && maxCols >= 2) ||
                    (parsedRows.size >= 2 && maxCols >= 2)
                if (hasValidStructure) {
                    val normalized = parsedRows.map { r ->
                        (0 until maxCols).map { idx -> r.getOrNull(idx).orEmpty().trim() }
                    }
                    val headers = normalized.first()
                    val dataRows = normalized.drop(1)
                    return ArticleContentBlock.TableBlock(
                        headers = headers,
                        rows = dataRows,
                        hasHeaderRow = seenSeparatorIdx == 1 || dataRows.isNotEmpty()
                    ) to j
                }
            }
        }

        // 2. Tab-Separated Table (TSV copy-pasted from Browser / Google Docs / Excel / Sheets)
        val trimmedLine = lines[startIdx].trim('\r', '\n').trim()
        if (trimmedLine.contains('\t')) {
            val tsvRows = mutableListOf<List<String>>()
            var j = startIdx
            while (j < lines.size) {
                val rawL = lines[j].trim('\r', '\n')
                val t = rawL.trim()
                if (t.isEmpty()) break
                if (horizontalRuleRegex.matches(t) && tsvRows.isNotEmpty()) {
                    j++
                    continue
                }
                if (!t.contains('\t')) break
                val cols = rawL.trimStart(' ').trimEnd(' ').split('\t').map { it.trim() }
                tsvRows.add(cols)
                j++
            }
            val maxCols = tsvRows.maxOfOrNull { it.size } ?: 0
            val listMarkerColRegex = Regex("""^(?:[•●▪◦▫‣\-*+–—✓✔→]|\d{1,3}[.)])$""")
            val looksLikeTabIndentedList = maxCols == 2 &&
                tsvRows.isNotEmpty() &&
                tsvRows.all { row -> listMarkerColRegex.matches(row.firstOrNull()?.trim().orEmpty()) }
            if (!looksLikeTabIndentedList && maxCols >= 2 && (tsvRows.size >= 2 || maxCols >= 3)) {
                val normalized = tsvRows.map { r ->
                    (0 until maxCols).map { idx -> r.getOrNull(idx).orEmpty() }
                }
                return ArticleContentBlock.TableBlock(
                    headers = normalized.first(),
                    rows = normalized.drop(1),
                    hasHeaderRow = true
                ) to j
            }
        }

        // 3. Space-Aligned Plain-Text Table
        val firstTrimmedNoBullet = !bulletItemRegex.matches(firstTrimmed) &&
            !firstTrimmed.startsWith("#") &&
            !firstTrimmed.startsWith(">") &&
            !horizontalRuleRegex.matches(firstTrimmed)
        if (firstTrimmedNoBullet && firstTrimmed.contains(multiSpaceSplitRegex)) {
            val firstCols = firstTrimmed.split(multiSpaceSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
            if (firstCols.size in 2..8 && firstCols.all { it.length <= 65 }) {
                val spaceRows = mutableListOf<List<String>>()
                var j = startIdx
                var hasDashedColRule = false
                while (j < lines.size) {
                    val lt = lines[j].trim()
                    if (lt.isEmpty()) break
                    if (dashedColumnRuleRegex.matches(lt) || (horizontalRuleRegex.matches(lt) && spaceRows.isNotEmpty())) {
                        hasDashedColRule = true
                        j++
                        continue
                    }
                    if (bulletItemRegex.matches(lt) || lt.startsWith("#") || lt.startsWith(">")) break
                    val cols = lt.split(multiSpaceSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
                    if (cols.size != firstCols.size || cols.any { it.length > 65 }) break
                    spaceRows.add(cols)
                    j++
                }
                val isConvincingSpaceTable = (hasDashedColRule && spaceRows.size >= 2) ||
                    (spaceRows.size >= 3 && spaceRows.flatten().map { it.length }.average() <= 40.0) ||
                    (firstCols.size >= 3 && spaceRows.size >= 2 && spaceRows.flatten().map { it.length }.average() <= 35.0)
                if (isConvincingSpaceTable) {
                    return ArticleContentBlock.TableBlock(
                        headers = spaceRows.first(),
                        rows = spaceRows.drop(1),
                        hasHeaderRow = true
                    ) to j
                }
            }
        }

        return null
    }

    private fun shouldBreakSingleNewlineParagraph(prevLine: String, nextLine: String): Boolean {
        val prev = prevLine.trim()
        val next = nextLine.trim()
        if (prev.isEmpty() || next.isEmpty()) return false
        if (prev.length <= 72 && prev.endsWith(":")) return true
        if ((prev.startsWith("**") && prev.endsWith("**")) || (prev.startsWith("__") && prev.endsWith("__"))) return true
        if (Regex("""^\*\*[^*\n]{2,48}:?\*\*(?:\s|$)""").containsMatchIn(next)) return true

        val terminalChars = setOf('.', '!', '?', '।', '"', '”', '’', ')')
        if (prev.last() in terminalChars && prev.length >= 28) {
            val commonAbbrevs = listOf("Mr.", "Mrs.", "Ms.", "Dr.", "Prof.", "Sr.", "Jr.", "U.S.", "U.K.", "e.g.", "i.e.", "vs.", "etc.")
            if (commonAbbrevs.any { prev.endsWith(it, ignoreCase = true) }) return false
            val firstNext = next.first()
            if (firstNext.isUpperCase() || isBengaliChar(firstNext) || firstNext in setOf('"', '“', '‘', '(') || firstNext.isDigit()) {
                return true
            }
        }
        return false
    }

    /**
     * Parses raw article content into structured headings, lists, quotes, images, tables, code, dividers, and paragraphs.
     */
    fun parseBlocks(rawContent: String): List<ArticleContentBlock> {
        val normalized = normalizePastedFormatting(rawContent)
        val lines = normalized.lines()
        val blocks = mutableListOf<ArticleContentBlock>()
        val paragraphBuffer = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphBuffer.isNotEmpty()) {
                val joined = paragraphBuffer.joinToString(" ").trim()
                if (joined.isNotBlank()) {
                    blocks.add(ArticleContentBlock.Paragraph(joined))
                }
                paragraphBuffer.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val rawLine = lines[i]
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // 1. Fenced Code Blocks (``` or ~~~)
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flushParagraph()
                val fence = trimmed.take(3)
                val lang = trimmed.drop(3).trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size && lines[i].trim().startsWith(fence)) i++
                val codeText = codeLines.joinToString("\n").trimEnd()
                if (codeText.isNotBlank()) {
                    blocks.add(ArticleContentBlock.CodeBlock(lang, codeText))
                }
                continue
            }

            // 2. Table Blocks (Markdown pipe, Unicode box-drawing, TSV copy-paste, space-aligned)
            val tableMatch = tryConsumeTable(lines, i)
            if (tableMatch != null) {
                flushParagraph()
                blocks.add(tableMatch.first)
                i = tableMatch.second
                continue
            }

            // 3. Image marker: ![caption](url)
            val imgMatch = imageBlockRegex.matchEntire(trimmed)
            if (imgMatch != null) {
                flushParagraph()
                val caption = imgMatch.groupValues[1].trim()
                val url = imgMatch.groupValues[2].trim()
                blocks.add(ArticleContentBlock.ImageBlock(caption, url))
                i++
                continue
            }

            // 4. Setext Underline Heading (Title \n === or ---)
            if (paragraphBuffer.isEmpty() && i + 1 < lines.size &&
                trimmed.length <= 90 &&
                !trimmed.startsWith("#") &&
                !trimmed.endsWith(".") &&
                !bulletItemRegex.matches(trimmed) &&
                !trimmed.startsWith(">") &&
                !horizontalRuleRegex.matches(trimmed)
            ) {
                val nextLine = lines[i + 1].trim()
                if (setextEqualsRegex.matches(nextLine)) {
                    blocks.add(ArticleContentBlock.Heading(2, trimmed))
                    i += 2
                    continue
                } else if (setextDashRegex.matches(nextLine)) {
                    blocks.add(ArticleContentBlock.Heading(3, trimmed))
                    i += 2
                    continue
                }
            }

            // 5. Horizontal Rule / Divider (---, ***, ___, ===)
            if (horizontalRuleRegex.matches(trimmed)) {
                flushParagraph()
                blocks.add(ArticleContentBlock.DividerBlock)
                i++
                continue
            }

            // 6. ATX Headings (# .. ######)
            val atxMatch = atxHeadingRegex.matchEntire(trimmed) ?: compactHashHeadingRegex.matchEntire(trimmed)
            if (atxMatch != null) {
                flushParagraph()
                val level = atxMatch.groupValues[1].length.coerceIn(2, 4)
                val text = atxMatch.groupValues[2].trim()
                if (text.isNotBlank()) blocks.add(ArticleContentBlock.Heading(level, text))
                i++
                continue
            }

            // 7. Blockquote (> ...) — merge contiguous > lines into one quote block
            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (i < lines.size) {
                    val ql = lines[i].trim()
                    if (!ql.startsWith(">")) break
                    val cleaned = ql.removePrefix(">").trim()
                    if (cleaned.isNotBlank()) quoteLines.add(cleaned)
                    i++
                }
                val quote = quoteLines.joinToString(" ").trim()
                if (quote.isNotBlank()) blocks.add(ArticleContentBlock.Blockquote(quote))
                continue
            }

            // 8. Bullet lists (•, -, *, +, ●, ▪, ◦, ✓, →)
            val bulletMatch = bulletItemRegex.matchEntire(rawLine)
            if (bulletMatch != null) {
                flushParagraph()
                val marker = bulletMatch.groupValues[1].ifBlank { "•" }
                val itemText = bulletMatch.groupValues[2].trim()
                if (itemText.isNotBlank()) {
                    blocks.add(ArticleContentBlock.BulletItem(marker, itemText, isOrdered = false))
                }
                i++
                continue
            }

            // 9. Ordered lists (1. , 2) )
            val ordMatch = orderedListRegex.matchEntire(trimmed)
            if (ordMatch != null) {
                flushParagraph()
                val marker = ordMatch.groupValues[1]
                val itemText = ordMatch.groupValues[2].trim()
                if (itemText.isNotBlank()) {
                    blocks.add(ArticleContentBlock.BulletItem(marker, itemText, isOrdered = true))
                }
                i++
                continue
            }

            // 10. Normal Paragraph Line (preserving single-newline paragraph breaks cleanly)
            if (paragraphBuffer.isNotEmpty() && shouldBreakSingleNewlineParagraph(paragraphBuffer.last(), trimmed)) {
                flushParagraph()
            }
            paragraphBuffer.add(trimmed)
            i++
        }
        flushParagraph()

        return filterBoilerplateBlocks(blocks)
    }

    /**
     * Parses inline `[label](url)`, raw URLs, `**bold**`, `*italic*`, `` `code` ``, and `~~strike~~`.
     */
    fun parseInlineSegments(text: String): List<InlineRichSegment> {
        if (text.isEmpty()) return emptyList()
        val segments = mutableListOf<InlineRichSegment>()
        var cursor = 0
        val matches = markdownLinkRegex.findAll(text).toList()
        for (m in matches) {
            if (m.range.first > cursor) {
                appendWithRawUrls(text.substring(cursor, m.range.first), segments)
            }
            val label = cleanStyleMarkersOnly(m.groupValues[1].trim())
            val url = m.groupValues[2].trim()
            segments.add(InlineRichSegment(label.ifBlank { url }, url))
            cursor = m.range.last + 1
        }
        if (cursor < text.length) {
            appendWithRawUrls(text.substring(cursor), segments)
        }
        return segments
    }

    private fun appendWithRawUrls(chunk: String, out: MutableList<InlineRichSegment>) {
        if (chunk.isEmpty()) return
        var cursor = 0
        for (m in rawUrlRegex.findAll(chunk)) {
            if (m.range.first > cursor) {
                appendWithInlineStyles(chunk.substring(cursor, m.range.first), out)
            }
            val cleanUrl = m.value.trimEnd('.', ',', ';', ':')
            val trailing = m.value.removePrefix(cleanUrl)
            out.add(InlineRichSegment(cleanUrl, cleanUrl))
            if (trailing.isNotEmpty()) {
                appendWithInlineStyles(trailing, out)
            }
            cursor = m.range.last + 1
        }
        if (cursor < chunk.length) {
            appendWithInlineStyles(chunk.substring(cursor), out)
        }
    }

    private fun appendWithInlineStyles(chunk: String, out: MutableList<InlineRichSegment>) {
        if (chunk.isEmpty()) return
        var cursor = 0
        for (m in inlineStyleRegex.findAll(chunk)) {
            if (m.range.first > cursor) {
                out.add(InlineRichSegment(chunk.substring(cursor, m.range.first)))
            }
            val token = m.value
            val segment = when {
                token.startsWith("`") && token.endsWith("`") && token.length >= 3 -> {
                    InlineRichSegment(token.substring(1, token.length - 1), isCode = true)
                }
                (token.startsWith("***") && token.endsWith("***") && token.length >= 7) ||
                    (token.startsWith("___") && token.endsWith("___") && token.length >= 7) -> {
                    InlineRichSegment(token.substring(3, token.length - 3), isBold = true, isItalic = true)
                }
                (token.startsWith("**") && token.endsWith("**") && token.length >= 5) ||
                    (token.startsWith("__") && token.endsWith("__") && token.length >= 5) -> {
                    InlineRichSegment(token.substring(2, token.length - 2), isBold = true)
                }
                token.startsWith("~~") && token.endsWith("~~") && token.length >= 5 -> {
                    InlineRichSegment(token.substring(2, token.length - 2), isStrikethrough = true)
                }
                ((token.startsWith("*") && token.endsWith("*")) || (token.startsWith("_") && token.endsWith("_"))) && token.length >= 3 -> {
                    InlineRichSegment(token.substring(1, token.length - 1), isItalic = true)
                }
                else -> InlineRichSegment(token)
            }
            if (segment.text.isNotEmpty()) {
                out.add(segment)
            }
            cursor = m.range.last + 1
        }
        if (cursor < chunk.length) {
            out.add(InlineRichSegment(chunk.substring(cursor)))
        }
    }

    private fun cleanStyleMarkersOnly(text: String): String {
        val segments = mutableListOf<InlineRichSegment>()
        appendWithInlineStyles(text, segments)
        return segments.joinToString("") { it.text }
    }

    /**
     * Converts rich article markdown (`##`, `[text](url)`, `![caption](url)`, tables, `**bold**`) into clean readable
     * text for the in-app reader while preserving paragraph spacing and vocabulary matching.
     */
    fun toCleanReaderText(rawContent: String): String {
        val blocks = parseBlocks(rawContent)
        if (blocks.isEmpty()) return rawContent
        return blocks.mapNotNull { block ->
            when (block) {
                is ArticleContentBlock.Heading -> cleanInlineMarkup(block.text)
                is ArticleContentBlock.BulletItem -> "${block.marker} ${cleanInlineMarkup(block.text)}"
                is ArticleContentBlock.Blockquote -> "“${cleanInlineMarkup(block.text)}”"
                is ArticleContentBlock.ImageBlock -> block.caption.takeIf { it.isNotBlank() }?.let { "[$it]" }
                is ArticleContentBlock.TableBlock -> {
                    val allRows = buildList {
                        if (block.headers.isNotEmpty()) add(block.headers)
                        addAll(block.rows)
                    }
                    allRows.joinToString("\n") { row ->
                        row.joinToString(" | ") { cleanInlineMarkup(it) }
                    }.takeIf { it.isNotBlank() }
                }
                is ArticleContentBlock.CodeBlock -> block.code
                is ArticleContentBlock.DividerBlock -> null
                is ArticleContentBlock.Paragraph -> cleanInlineMarkup(block.text)
            }
        }.joinToString("\n\n")
    }

    private fun cleanInlineMarkup(text: String): String {
        return parseInlineSegments(text).joinToString("") { it.text }
    }

    fun deriveWebsiteName(article: ArticleEntity): String {
        if (article.websiteName.isNotBlank()) return article.websiteName.trim()
        if (article.sourceUrl.isNotBlank()) {
            try {
                val host = URI(article.sourceUrl.trim()).host?.removePrefix("www.")
                if (!host.isNullOrBlank()) return host
            } catch (_: Exception) {}
        }
        val author = article.author.trim()
        if (author.contains(".") && !author.contains(" ")) return author
        return "Saved Article"
    }

    fun derivePublishedDate(article: ArticleEntity): String {
        if (article.publishedDate.isNotBlank()) return article.publishedDate.trim()
        if (article.createdAt > 0L) {
            return try {
                SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date(article.createdAt))
            } catch (_: Exception) {
                ""
            }
        }
        return ""
    }
}

object ArticlePdfBookGenerator {

    // Standard A4 in points (1 pt = 1/72 inch): 595 x 842
    const val A4_WIDTH = 595
    const val A4_HEIGHT = 842

    private const val MARGIN_LEFT = 46f
    private const val MARGIN_RIGHT = 46f
    private const val CONTENT_WIDTH = A4_WIDTH - MARGIN_LEFT - MARGIN_RIGHT // 503f
    private const val HEADER_Y = 28f
    private const val CONTENT_TOP = 54f
    private const val CONTENT_BOTTOM = 788f
    private const val FOOTER_Y = 818f

    data class PdfFontOption(val key: String, val label: String)

    val pdfFontOptions = listOf(
        PdfFontOption("aikya_tinos", "Aikya · Tinos"),
        PdfFontOption("aikya_poppins", "Aikya · Poppins"),
        PdfFontOption("aikya_serif", "Aikya · Serif"),
        PdfFontOption("aikya_sans", "Aikya · Sans"),
        PdfFontOption("aikya_mono", "Aikya · Mono"),
        PdfFontOption("system_serif", "Bangla · Serif")
    )

    private val imageHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private class BilingualTypefaceSpan(
        private val typeface: Typeface,
        private val fakeBold: Boolean = false,
        private val linkColor: Int? = null,
        private val underline: Boolean = false,
        private val strikethrough: Boolean = false
    ) : MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) {
            tp.typeface = typeface
            if (fakeBold) tp.isFakeBoldText = true
            if (linkColor != null) tp.color = linkColor
            if (underline) tp.isUnderlineText = true
            if (strikethrough) tp.isStrikeThruText = true
        }

        override fun updateMeasureState(tp: TextPaint) {
            tp.typeface = typeface
            if (fakeBold) tp.isFakeBoldText = true
        }
    }

    private class FontSet(context: Context, fontFamilyKey: String) {
        val latinRegular: Typeface
        val latinBold: Typeface
        val latinItalic: Typeface
        val bengaliRegular: Typeface
        val bengaliBold: Typeface
        val preferSystemBengali: Boolean = (fontFamilyKey == "system_serif")
        val hasNativeBoldLatin: Boolean

        init {
            val loadedTinos = ResourcesCompat.getFont(context, R.font.tinos) ?: Typeface.SERIF
            val loadedPoppinsReg = ResourcesCompat.getFont(context, R.font.poppins_regular) ?: Typeface.SANS_SERIF
            val loadedPoppinsBold = ResourcesCompat.getFont(context, R.font.poppins_bold) ?: Typeface.create(loadedPoppinsReg, Typeface.BOLD)
            val loadedAikyaReg = ResourcesCompat.getFont(context, R.font.aikya_regular) ?: Typeface.DEFAULT

            when (fontFamilyKey) {
                "aikya_poppins" -> {
                    latinRegular = buildCompositeTypeface(context, R.font.poppins_regular, R.font.aikya_regular) ?: loadedPoppinsReg
                    latinBold = buildCompositeTypeface(context, R.font.poppins_bold, R.font.aikya_regular) ?: loadedPoppinsBold
                    latinItalic = Typeface.create(latinRegular, Typeface.ITALIC)
                    hasNativeBoldLatin = true
                }
                "aikya_serif" -> {
                    latinRegular = Typeface.SERIF
                    latinBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    latinItalic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                    hasNativeBoldLatin = true
                }
                "aikya_sans" -> {
                    latinRegular = Typeface.SANS_SERIF
                    latinBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    latinItalic = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
                    hasNativeBoldLatin = true
                }
                "aikya_mono" -> {
                    latinRegular = Typeface.MONOSPACE
                    latinBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    latinItalic = Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)
                    hasNativeBoldLatin = true
                }
                "system_serif" -> {
                    latinRegular = Typeface.SERIF
                    latinBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    latinItalic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                    hasNativeBoldLatin = true
                }
                else -> { // "aikya_tinos"
                    latinRegular = buildCompositeTypeface(context, R.font.tinos, R.font.aikya_regular) ?: loadedTinos
                    latinBold = Typeface.create(latinRegular, Typeface.BOLD)
                    latinItalic = Typeface.create(latinRegular, Typeface.ITALIC)
                    hasNativeBoldLatin = false
                }
            }

            if (preferSystemBengali) {
                bengaliRegular = Typeface.SERIF
                bengaliBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            } else {
                val latinRes = if (fontFamilyKey == "aikya_poppins") R.font.poppins_regular else R.font.tinos
                val aikyaComposite = buildCompositeTypeface(context, R.font.aikya_regular, latinRes) ?: loadedAikyaReg
                // Always use aikya_regular for Bengali bold too (aikya_bold & kalpurush TTFs lack Bengali glyphs);
                // BilingualTypefaceSpan applies isFakeBoldText = true cleanly so Bangla titles match the body font.
                bengaliRegular = aikyaComposite
                bengaliBold = aikyaComposite
            }
        }

        private fun buildCompositeTypeface(
            context: Context,
            primaryRes: Int,
            secondaryRes: Int
        ): Typeface? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            return try {
                val primaryFamily = FontFamily.Builder(Font.Builder(context.resources, primaryRes).build()).build()
                val builder = Typeface.CustomFallbackBuilder(primaryFamily)
                val secFamily = FontFamily.Builder(Font.Builder(context.resources, secondaryRes).build()).build()
                builder.addCustomFallback(secFamily)
                builder.build()
            } catch (_: Exception) {
                null
            }
        }
    }

    private data class PreparedArticle(
        val article: ArticleEntity,
        val displayTitle: String,
        val authorDisplay: String,
        val websiteDisplay: String,
        val dateDisplay: String,
        val faviconBitmap: Bitmap?,
        val coverBitmap: Bitmap?,
        val blocks: List<ArticleContentBlock>,
        val bodyImages: Map<String, Bitmap>
    )

    private sealed class PageDrawOp {
        data class DrawStaticLayoutSlice(
            val layout: StaticLayout,
            val firstLine: Int,
            val lastLineExclusive: Int,
            val x: Float,
            val y: Float,
            val quoteBarColor: Int? = null,
            val bulletMarker: String? = null,
            val bulletMarkerPaint: TextPaint? = null,
            val bulletMarkerX: Float = 0f
        ) : PageDrawOp()

        data class DrawTitleWithFavicon(
            val titleLayout: StaticLayout,
            val favicon: Bitmap?,
            val monogram: String,
            val titleX: Float,
            val iconRightEdge: Float,
            val y: Float
        ) : PageDrawOp()

        data class DrawMetadataRow(
            val layout: StaticLayout,
            val x: Float,
            val y: Float
        ) : PageDrawOp()

        data class DrawImage(
            val bitmap: Bitmap,
            val captionLayout: StaticLayout?,
            val x: Float,
            val y: Float,
            val width: Float,
            val height: Float
        ) : PageDrawOp()

        data class DrawDivider(
            val x1: Float,
            val x2: Float,
            val y: Float,
            val color: Int,
            val strokeWidth: Float
        ) : PageDrawOp()

        data class DrawTableRow(
            val cellLayouts: List<StaticLayout>,
            val colWidths: List<Float>,
            val x: Float,
            val y: Float,
            val rowHeight: Float,
            val bgColor: Int,
            val borderColor: Int,
            val hPad: Float,
            val vPad: Float
        ) : PageDrawOp()

        data class DrawCodeBox(
            val layout: StaticLayout,
            val firstLine: Int,
            val lastLineExclusive: Int,
            val x: Float,
            val y: Float,
            val width: Float,
            val boxHeight: Float
        ) : PageDrawOp()
    }

    suspend fun generateBookPdf(
        context: Context,
        bookTitle: String,
        bookSubtitle: String,
        articles: List<ArticleEntity>,
        fontFamilyKey: String = "aikya_tinos",
        bodyFontSizePt: Float = 10.8f,
        onProgress: (stage: String) -> Unit = {}
    ): Result<GeneratedBookPdfResult> = withContext(Dispatchers.IO) {
        try {
            if (articles.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Select at least one article to compile a book."))
            }

            onProgress("Loading typography & article assets...")
            val fonts = FontSet(context, fontFamilyKey)
            val effectiveBodyPt = bodyFontSizePt.coerceIn(8.5f, 15.5f)
            val prepared = prepareArticles(articles) { loaded, total ->
                onProgress("Preparing article $loaded of $total...")
            }

            onProgress("Paginating chapters & Table of Contents...")

            // Estimate TOC pages cleanly first using real measured TOC layout
            val estimatedEntries = prepared.mapIndexed { idx, p ->
                TocEntryInfo(
                    index = idx + 1,
                    articleId = p.article.id,
                    title = p.displayTitle,
                    author = p.authorDisplay,
                    websiteName = p.websiteDisplay,
                    startPage = 100 + idx
                )
            }
            val tocPageCount = measureTocPages(bookTitle, bookSubtitle, estimatedEntries, fonts, effectiveBodyPt).size.coerceAtLeast(1)

            // Layout all articles continuously starting right after TOC pages (no inter-article page breaks)
            val articlePages = mutableListOf<MutableList<PageDrawOp>>()
            val articlePageTitles = mutableListOf<String>()
            val resolvedTocEntries = mutableListOf<TocEntryInfo>()
            layoutArticlesContinuously(
                preparedArticles = prepared,
                fonts = fonts,
                bodyFontSizePt = effectiveBodyPt,
                firstArticlePageNumber = tocPageCount + 1,
                outPages = articlePages,
                outPageArticleTitles = articlePageTitles,
                outTocEntries = resolvedTocEntries
            )

            // Re-render TOC pages with exact final page numbers
            val tocPages = buildTocPages(
                bookTitle = bookTitle,
                bookSubtitle = bookSubtitle,
                entries = resolvedTocEntries,
                fonts = fonts,
                bodyFontSizePt = effectiveBodyPt,
                expectedPageCount = tocPageCount
            )

            // Adjust startPage numbers if real TOC pages somehow grew beyond initial estimate
            val pageDelta = tocPages.size - tocPageCount
            val finalTocEntries = if (pageDelta != 0) {
                val adjusted = resolvedTocEntries.map { it.copy(startPage = it.startPage + pageDelta) }
                buildTocPages(bookTitle, bookSubtitle, adjusted, fonts, effectiveBodyPt, tocPages.size)
                adjusted
            } else {
                resolvedTocEntries
            }
            val finalTocPages = if (pageDelta != 0) {
                buildTocPages(bookTitle, bookSubtitle, finalTocEntries, fonts, effectiveBodyPt, tocPages.size)
            } else {
                tocPages
            }

            val totalPages = finalTocPages.size + articlePages.size

            onProgress("Rendering A4 PDF document ($totalPages pages)...")
            val pdfDocument = PdfDocument()

            var pageNumber = 1
            for (ops in finalTocPages) {
                renderPdfPage(
                    pdfDocument = pdfDocument,
                    pageNumber = pageNumber,
                    totalPages = totalPages,
                    bookTitle = bookTitle,
                    pageArticleTitle = "Table of Contents",
                    isTocPage = true,
                    ops = ops,
                    fonts = fonts
                )
                pageNumber++
            }
            articlePages.forEachIndexed { pageIdx, ops ->
                val activeTitleForPage = articlePageTitles.getOrElse(pageIdx) {
                    prepared.firstOrNull()?.displayTitle ?: bookTitle
                }
                renderPdfPage(
                    pdfDocument = pdfDocument,
                    pageNumber = pageNumber,
                    totalPages = totalPages,
                    bookTitle = bookTitle,
                    pageArticleTitle = activeTitleForPage,
                    isTocPage = false,
                    ops = ops,
                    fonts = fonts
                )
                pageNumber++
            }

            val outputDir = File(context.cacheDir, "article_books").apply { mkdirs() }
            // Clean older cached previews to avoid clutter
            outputDir.listFiles()?.forEach { old ->
                if (System.currentTimeMillis() - old.lastModified() > 2 * 60 * 60 * 1000L) {
                    old.delete()
                }
            }
            val safeName = bookTitle
                .trim()
                .replace(Regex("""[^a-zA-Z0-9\u0980-\u09FF_-]+"""), "_")
                .trim('_')
                .take(36)
                .ifBlank { "Article_Book" }
            val outFile = File(outputDir, "${safeName}_${System.currentTimeMillis()}.pdf")
            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
            }
            pdfDocument.close()

            Result.success(
                GeneratedBookPdfResult(
                    pdfFile = outFile,
                    pageCount = totalPages,
                    tocPageCount = finalTocPages.size,
                    tocEntries = finalTocEntries,
                    bookTitle = bookTitle.trim().ifBlank { "Compiled Reading Book" }
                )
            )
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Failed to compile PDF book."))
        }
    }

    private suspend fun prepareArticles(
        articles: List<ArticleEntity>,
        onStep: (Int, Int) -> Unit
    ): List<PreparedArticle> = coroutineScope {
        val total = articles.size
        var completed = 0
        articles.map { article ->
            async {
                val websiteDisplay = ArticleRichContentParser.deriveWebsiteName(article)
                val dateDisplay = ArticleRichContentParser.derivePublishedDate(article)
                val authorDisplay = article.author.trim().takeIf {
                    it.isNotBlank() && !it.equals("Anonymous Author", ignoreCase = true)
                } ?: "Editorial Desk"

                val blocks = ArticleRichContentParser.parseBlocks(article.content)

                val faviconUrlCandidate = article.faviconUrl.ifBlank {
                    val host = try { URI(article.sourceUrl).host } catch (_: Exception) { null }
                    if (!host.isNullOrBlank()) "https://www.google.com/s2/favicons?domain=$host&sz=64" else ""
                }

                val favDeferred = async {
                    if (faviconUrlCandidate.isNotBlank()) downloadBitmap(faviconUrlCandidate, maxDim = 96) else null
                }

                // Download cover image if valid and not already present in blocks
                val blockImageUrls = blocks.filterIsInstance<ArticleContentBlock.ImageBlock>()
                    .map { it.url }
                    .distinct()
                    .take(4)

                val coverUrl = article.coverImageUrl.takeIf {
                    it.isNotBlank() && it !in blockImageUrls
                }
                val coverDeferred = async {
                    if (coverUrl != null) downloadBitmap(coverUrl, maxDim = 900) else null
                }

                val bodyImagesDeferred = blockImageUrls.map { url ->
                    async { url to downloadBitmap(url, maxDim = 900) }
                }

                val favBmp = favDeferred.await()
                val coverBmp = coverDeferred.await()
                val bodyImages = bodyImagesDeferred.awaitAll()
                    .mapNotNull { (url, bmp) -> if (bmp != null) url to bmp else null }
                    .toMap()

                completed++
                onStep(completed, total)

                PreparedArticle(
                    article = article,
                    displayTitle = article.title.trim().ifBlank { "Untitled Article" },
                    authorDisplay = authorDisplay,
                    websiteDisplay = websiteDisplay,
                    dateDisplay = dateDisplay,
                    faviconBitmap = favBmp,
                    coverBitmap = coverBmp,
                    blocks = blocks,
                    bodyImages = bodyImages
                )
            }
        }.awaitAll()
    }

    private fun downloadBitmap(url: String, maxDim: Int): Bitmap? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android 14; Mobile) MemorizerReader/1.0")
                .build()
            imageHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.isEmpty() || bytes.size > 4_000_000) return null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

                var sample = 1
                while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildBilingualSpannable(
        text: String,
        fonts: FontSet,
        isBold: Boolean = false,
        isItalic: Boolean = false,
        parseLinks: Boolean = false,
        linkColor: Int = Color.rgb(37, 99, 235)
    ): SpannableStringBuilder {
        val builder = SpannableStringBuilder()
        val segments = if (parseLinks) {
            ArticleRichContentParser.parseInlineSegments(text)
        } else {
            listOf(InlineRichSegment(text, null))
        }

        for (seg in segments) {
            val isLink = seg.url != null
            val segBold = isBold || seg.isBold
            val segItalic = isItalic || seg.isItalic
            val runs = ArticleRichContentParser.splitScriptRuns(seg.text)
            for (run in runs) {
                val start = builder.length
                builder.append(run.text)
                val end = builder.length
                val tf = when {
                    seg.isCode && !run.isBengali -> Typeface.MONOSPACE
                    run.isBengali && segBold -> fonts.bengaliBold
                    run.isBengali -> fonts.bengaliRegular
                    segBold -> fonts.latinBold
                    segItalic -> fonts.latinItalic
                    else -> fonts.latinRegular
                }
                val needsFakeBold = segBold && (if (run.isBengali) !fonts.preferSystemBengali else !fonts.hasNativeBoldLatin)
                builder.setSpan(
                    BilingualTypefaceSpan(
                        typeface = tf,
                        fakeBold = needsFakeBold,
                        linkColor = if (isLink) linkColor else null,
                        underline = isLink,
                        strikethrough = seg.isStrikethrough
                    ),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return builder
    }

    private fun createStaticLayout(
        source: CharSequence,
        paint: TextPaint,
        widthPx: Int,
        lineSpacingMultiplier: Float = 1.28f,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    ): StaticLayout {
        return StaticLayout.Builder
            .obtain(source, 0, source.length, paint, widthPx.coerceAtLeast(40))
            .setAlignment(alignment)
            .setLineSpacing(0f, lineSpacingMultiplier)
            .setIncludePad(false)
            .build()
    }

    private fun measureTocPages(
        bookTitle: String,
        bookSubtitle: String,
        entries: List<TocEntryInfo>,
        fonts: FontSet,
        bodyFontSizePt: Float
    ): List<MutableList<PageDrawOp>> {
        return buildTocPages(bookTitle, bookSubtitle, entries, fonts, bodyFontSizePt, null)
    }

    private fun buildTocPages(
        bookTitle: String,
        bookSubtitle: String,
        entries: List<TocEntryInfo>,
        fonts: FontSet,
        bodyFontSizePt: Float,
        expectedPageCount: Int?
    ): List<MutableList<PageDrawOp>> {
        val pages = mutableListOf<MutableList<PageDrawOp>>()
        var currentPage = mutableListOf<PageDrawOp>()
        pages.add(currentPage)

        val scale = (bodyFontSizePt.coerceIn(8.5f, 15.5f) / 10.8f)
        var y = CONTENT_TOP + 8f

        // Book Title
        val bookTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (24f * scale).coerceIn(20f, 28f)
            typeface = fonts.latinBold
        }
        val cleanBookTitle = bookTitle.trim().ifBlank { "Compiled Reading Book" }
        val bookTitleSpannable = buildBilingualSpannable(cleanBookTitle, fonts, isBold = true)
        val bookTitleLayout = createStaticLayout(bookTitleSpannable, bookTitlePaint, CONTENT_WIDTH.toInt(), 1.18f)
        currentPage.add(PageDrawOp.DrawStaticLayoutSlice(bookTitleLayout, 0, bookTitleLayout.lineCount, MARGIN_LEFT, y))
        y += bookTitleLayout.height + 6f

        if (bookSubtitle.isNotBlank()) {
            val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(71, 85, 105)
                textSize = (11.5f * scale).coerceIn(10f, 14f)
                typeface = fonts.latinItalic
            }
            val subSpannable = buildBilingualSpannable(bookSubtitle.trim(), fonts, isItalic = true)
            val subLayout = createStaticLayout(subSpannable, subtitlePaint, CONTENT_WIDTH.toInt(), 1.25f)
            currentPage.add(PageDrawOp.DrawStaticLayoutSlice(subLayout, 0, subLayout.lineCount, MARGIN_LEFT, y))
            y += subLayout.height + 6f
        }

        val todayStr = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date())
        val bookMetaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 9.5f
            typeface = fonts.latinRegular
        }
        val metaLine = "${entries.size} Articles  •  Compiled on $todayStr  •  A4 Edition"
        val metaSpannable = buildBilingualSpannable(metaLine, fonts)
        val metaLayout = createStaticLayout(metaSpannable, bookMetaPaint, CONTENT_WIDTH.toInt(), 1.2f)
        currentPage.add(PageDrawOp.DrawStaticLayoutSlice(metaLayout, 0, metaLayout.lineCount, MARGIN_LEFT, y))
        y += metaLayout.height + 14f

        currentPage.add(PageDrawOp.DrawDivider(MARGIN_LEFT, MARGIN_LEFT + CONTENT_WIDTH, y, Color.rgb(59, 68, 226), 1.4f))
        y += 18f

        // TOC Section Heading
        val tocHeadingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = (14f * scale).coerceIn(12f, 17f)
            typeface = fonts.latinBold
        }
        val tocHeadingSpannable = buildBilingualSpannable("Table of Contents", fonts, isBold = true)
        val tocHeadingLayout = createStaticLayout(tocHeadingSpannable, tocHeadingPaint, CONTENT_WIDTH.toInt(), 1.2f)
        currentPage.add(PageDrawOp.DrawStaticLayoutSlice(tocHeadingLayout, 0, tocHeadingLayout.lineCount, MARGIN_LEFT, y))
        y += tocHeadingLayout.height + 12f

        val entryTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (11.5f * scale).coerceIn(10f, 14.5f)
            typeface = fonts.latinBold
        }
        val entrySubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = (9f * scale).coerceIn(8f, 11.5f)
            typeface = fonts.latinRegular
        }
        val pageNumPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(59, 68, 226)
            textSize = (11f * scale).coerceIn(10f, 14f)
            typeface = fonts.latinBold
        }

        val numColWidth = 26f
        val pageColWidth = 38f
        val titleColWidth = (CONTENT_WIDTH - numColWidth - pageColWidth - 10f).toInt()

        for (entry in entries) {
            val idxStr = String.format(Locale.ENGLISH, "%02d.", entry.index)
            val idxLayout = createStaticLayout(buildBilingualSpannable(idxStr, fonts, isBold = true), entryTitlePaint, numColWidth.toInt(), 1.2f)
            val titleLayout = createStaticLayout(buildBilingualSpannable(entry.title, fonts, isBold = true), entryTitlePaint, titleColWidth, 1.22f)
            val subText = "${entry.websiteName}  •  ${entry.author}"
            val subLayout = createStaticLayout(buildBilingualSpannable(subText, fonts), entrySubPaint, titleColWidth, 1.15f)
            val pNumLayout = createStaticLayout(
                buildBilingualSpannable("${entry.startPage}", fonts, isBold = true),
                pageNumPaint,
                pageColWidth.toInt(),
                1.2f,
                Layout.Alignment.ALIGN_OPPOSITE
            )

            val itemHeight = maxOf(titleLayout.height + subLayout.height + 2f, idxLayout.height.toFloat()) + 9f
            if (y + itemHeight > CONTENT_BOTTOM) {
                currentPage = mutableListOf()
                pages.add(currentPage)
                y = CONTENT_TOP + 6f
            }

            currentPage.add(PageDrawOp.DrawStaticLayoutSlice(idxLayout, 0, idxLayout.lineCount, MARGIN_LEFT, y))
            currentPage.add(PageDrawOp.DrawStaticLayoutSlice(titleLayout, 0, titleLayout.lineCount, MARGIN_LEFT + numColWidth, y))
            currentPage.add(PageDrawOp.DrawStaticLayoutSlice(subLayout, 0, subLayout.lineCount, MARGIN_LEFT + numColWidth, y + titleLayout.height + 2f))
            currentPage.add(
                PageDrawOp.DrawStaticLayoutSlice(
                    pNumLayout,
                    0,
                    pNumLayout.lineCount,
                    MARGIN_LEFT + CONTENT_WIDTH - pageColWidth,
                    y
                )
            )
            val dividerY = y + itemHeight - 4f
            currentPage.add(PageDrawOp.DrawDivider(MARGIN_LEFT + numColWidth, MARGIN_LEFT + CONTENT_WIDTH, dividerY, Color.rgb(226, 232, 240), 0.5f))
            y += itemHeight + 3f
        }

        if (expectedPageCount != null && pages.size < expectedPageCount) {
            repeat(expectedPageCount - pages.size) {
                pages.add(mutableListOf())
            }
        }
        return pages
    }

    private fun layoutArticlesContinuously(
        preparedArticles: List<PreparedArticle>,
        fonts: FontSet,
        bodyFontSizePt: Float,
        firstArticlePageNumber: Int,
        outPages: MutableList<MutableList<PageDrawOp>>,
        outPageArticleTitles: MutableList<String>,
        outTocEntries: MutableList<TocEntryInfo>
    ) {
        var currentPage = mutableListOf<PageDrawOp>()
        outPages.add(currentPage)
        val pageArticleWeights = mutableListOf(mutableMapOf<String, Float>())
        var activeArticleTitle = preparedArticles.firstOrNull()?.displayTitle ?: ""
        var currentPageNumber = firstArticlePageNumber
        var y = CONTENT_TOP

        fun recordWeight(weight: Float) {
            if (activeArticleTitle.isNotBlank()) {
                val map = pageArticleWeights.last()
                map[activeArticleTitle] = (map[activeArticleTitle] ?: 0f) + weight.coerceAtLeast(1f)
            }
        }

        fun startNewPage() {
            currentPage = mutableListOf()
            outPages.add(currentPage)
            pageArticleWeights.add(mutableMapOf())
            currentPageNumber++
            y = CONTENT_TOP
        }

        val base = bodyFontSizePt.coerceIn(8.5f, 15.5f)
        val scale = base / 10.8f

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (17.5f * scale).coerceIn(14f, 24f)
            typeface = fonts.latinBold
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = (9.2f * scale).coerceIn(8f, 12f)
            typeface = fonts.latinRegular
        }
        val heading2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = (13f * scale).coerceIn(11f, 19f)
            typeface = fonts.latinBold
        }
        val heading3Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            textSize = (11.5f * scale).coerceIn(10f, 17f)
            typeface = fonts.latinBold
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = base
            typeface = fonts.latinRegular
        }
        val tableHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = (base * 0.88f).coerceIn(7.8f, 13.5f)
            typeface = fonts.latinBold
        }
        val tableCellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = (base * 0.88f).coerceIn(7.8f, 13.5f)
            typeface = fonts.latinRegular
        }
        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = (base * 0.86f).coerceIn(7.5f, 13f)
            typeface = Typeface.MONOSPACE
        }
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = (base * 0.96f)
            typeface = fonts.latinItalic
        }
        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = (8.8f * scale).coerceIn(7.8f, 11.5f)
            typeface = fonts.latinItalic
        }

        val titleAreaWidth = (CONTENT_WIDTH - 34f).toInt() // Reserve space for right-side website icon

        fun emitSplitLayout(
            layout: StaticLayout,
            x: Float,
            quoteBarColor: Int? = null,
            bulletMarker: String? = null,
            bulletMarkerPaint: TextPaint? = null,
            bulletMarkerX: Float = 0f,
            bottomGap: Float = 7f
        ) {
            var lineIdx = 0
            while (lineIdx < layout.lineCount) {
                val avail = CONTENT_BOTTOM - y
                if (avail < (layout.getLineBottom(lineIdx) - layout.getLineTop(lineIdx))) {
                    startNewPage()
                }
                val sliceTopPx = layout.getLineTop(lineIdx)
                var endIdx = lineIdx
                while (endIdx < layout.lineCount) {
                    val neededHeight = (layout.getLineBottom(endIdx) - sliceTopPx).toFloat()
                    if (y + neededHeight <= CONTENT_BOTTOM) {
                        endIdx++
                    } else {
                        break
                    }
                }
                if (endIdx == lineIdx) {
                    startNewPage()
                    endIdx = lineIdx + 1
                }
                currentPage.add(
                    PageDrawOp.DrawStaticLayoutSlice(
                        layout = layout,
                        firstLine = lineIdx,
                        lastLineExclusive = endIdx,
                        x = x,
                        y = y,
                        quoteBarColor = quoteBarColor,
                        bulletMarker = if (lineIdx == 0) bulletMarker else null,
                        bulletMarkerPaint = bulletMarkerPaint,
                        bulletMarkerX = bulletMarkerX
                    )
                )
                val sliceHeight = (layout.getLineBottom(endIdx - 1) - sliceTopPx).toFloat()
                recordWeight(sliceHeight)
                y += sliceHeight
                lineIdx = endIdx
                if (lineIdx < layout.lineCount) {
                    startNewPage()
                }
            }
            y += bottomGap
        }

        fun emitCodeBlock(codeText: String) {
            val hPad = 8f
            val vPad = 6f
            val codeLayout = createStaticLayout(
                buildBilingualSpannable(codeText, fonts, parseLinks = false),
                codePaint,
                (CONTENT_WIDTH - hPad * 2).toInt(),
                1.24f
            )
            var lineIdx = 0
            while (lineIdx < codeLayout.lineCount) {
                val firstLineH = codeLayout.getLineBottom(lineIdx) - codeLayout.getLineTop(lineIdx)
                if (y + firstLineH + vPad * 2 > CONTENT_BOTTOM) {
                    startNewPage()
                }
                val sliceTopPx = codeLayout.getLineTop(lineIdx)
                var endIdx = lineIdx
                while (endIdx < codeLayout.lineCount) {
                    val needed = (codeLayout.getLineBottom(endIdx) - sliceTopPx).toFloat() + vPad * 2
                    if (y + needed <= CONTENT_BOTTOM) endIdx++ else break
                }
                if (endIdx == lineIdx) {
                    startNewPage()
                    endIdx = lineIdx + 1
                }
                val sliceH = (codeLayout.getLineBottom(endIdx - 1) - sliceTopPx).toFloat()
                val boxH = sliceH + vPad * 2
                currentPage.add(
                    PageDrawOp.DrawCodeBox(
                        layout = codeLayout,
                        firstLine = lineIdx,
                        lastLineExclusive = endIdx,
                        x = MARGIN_LEFT,
                        y = y,
                        width = CONTENT_WIDTH,
                        boxHeight = boxH
                    )
                )
                recordWeight(boxH)
                y += boxH + 4f
                lineIdx = endIdx
                if (lineIdx < codeLayout.lineCount) startNewPage()
            }
            y += 5f
        }

        fun emitTable(table: ArticleContentBlock.TableBlock) {
            val colCount = maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
            val allRows = buildList {
                if (table.headers.isNotEmpty()) add(table.headers)
                addAll(table.rows)
            }
            if (allRows.isEmpty()) return

            // Compute proportional column widths based on max text length in each column
            val maxLens = (0 until colCount).map { colIdx ->
                allRows.maxOfOrNull { r -> r.getOrNull(colIdx).orEmpty().length }?.coerceIn(4, 42) ?: 8
            }
            val minColW = (CONTENT_WIDTH / colCount).coerceAtMost(64f).coerceAtLeast(36f)
            val totalWeight = maxLens.sum().toFloat().coerceAtLeast(1f)
            val rawWidths = maxLens.map { w ->
                (CONTENT_WIDTH * (w / totalWeight)).coerceAtLeast(minColW)
            }
            val rawSum = rawWidths.sum().coerceAtLeast(1f)
            val colWidths = rawWidths.map { it * (CONTENT_WIDTH / rawSum) }

            val hPad = 5.5f
            val vPad = 4.5f
            val borderColor = Color.rgb(203, 213, 225)
            val headerBg = Color.rgb(238, 242, 255)
            val zebraBg = Color.rgb(248, 250, 252)

            fun measureTableRow(cells: List<String>, isHeader: Boolean): Pair<List<StaticLayout>, Float> {
                val paint = if (isHeader) tableHeaderPaint else tableCellPaint
                val layouts = (0 until colCount).map { colIdx ->
                    val cellText = cells.getOrNull(colIdx).orEmpty()
                    val innerW = (colWidths[colIdx] - hPad * 2).toInt().coerceAtLeast(24)
                    val span = buildBilingualSpannable(cellText, fonts, isBold = isHeader, parseLinks = true)
                    createStaticLayout(span, paint, innerW, 1.2f)
                }
                val maxCellH = layouts.maxOfOrNull { it.height.toFloat() } ?: 12f
                return layouts to (maxCellH + vPad * 2).coerceAtLeast(20f)
            }

            val headerData = if (table.hasHeaderRow && table.headers.isNotEmpty()) {
                measureTableRow(table.headers, isHeader = true)
            } else null
            val bodyRowsMeasured = table.rows.map { r -> measureTableRow(r, isHeader = false) }

            // Guard against stranding just a table header at page bottom
            val initialNeeded = (headerData?.second ?: 0f) + (bodyRowsMeasured.firstOrNull()?.second ?: 0f)
            if (y + initialNeeded > CONTENT_BOTTOM && y > CONTENT_TOP + 20f) {
                startNewPage()
            }

            fun drawHeaderRow() {
                val (hLayouts, hHeight) = headerData ?: return
                currentPage.add(
                    PageDrawOp.DrawTableRow(
                        cellLayouts = hLayouts,
                        colWidths = colWidths,
                        x = MARGIN_LEFT,
                        y = y,
                        rowHeight = hHeight,
                        bgColor = headerBg,
                        borderColor = borderColor,
                        hPad = hPad,
                        vPad = vPad
                    )
                )
                recordWeight(hHeight)
                y += hHeight
            }

            drawHeaderRow()

            bodyRowsMeasured.forEachIndexed { rIdx, (rLayouts, rHeight) ->
                if (y + rHeight > CONTENT_BOTTOM) {
                    startNewPage()
                    drawHeaderRow()
                }
                currentPage.add(
                    PageDrawOp.DrawTableRow(
                        cellLayouts = rLayouts,
                        colWidths = colWidths,
                        x = MARGIN_LEFT,
                        y = y,
                        rowHeight = rHeight,
                        bgColor = if (rIdx % 2 == 1) zebraBg else Color.WHITE,
                        borderColor = borderColor,
                        hPad = hPad,
                        vPad = vPad
                    )
                )
                recordWeight(rHeight)
                y += rHeight
            }

            y += 9f
        }

        fun emitBitmap(bitmap: Bitmap, caption: String?) {
            val maxImgW = CONTENT_WIDTH * 0.88f
            val maxImgH = 220f
            val ratio = min(maxImgW / bitmap.width.toFloat(), maxImgH / bitmap.height.toFloat()).coerceAtMost(1.8f)
            val drawW = (bitmap.width * ratio).coerceAtLeast(60f)
            val drawH = (bitmap.height * ratio).coerceAtLeast(40f)
            val captionLayout = if (!caption.isNullOrBlank()) {
                createStaticLayout(
                    buildBilingualSpannable(caption, fonts, isItalic = true),
                    captionPaint,
                    drawW.toInt(),
                    1.15f,
                    Layout.Alignment.ALIGN_CENTER
                )
            } else null
            val totalH = drawH + (captionLayout?.height?.plus(4f) ?: 0f)
            if (y + totalH > CONTENT_BOTTOM) {
                startNewPage()
            }
            val centeredX = MARGIN_LEFT + (CONTENT_WIDTH - drawW) / 2f
            currentPage.add(PageDrawOp.DrawImage(bitmap, captionLayout, centeredX, y, drawW, drawH))
            recordWeight(totalH)
            y += totalH + 10f
        }

        preparedArticles.forEachIndexed { articleIdx, prep ->
            // Continuous article flow: NO mandatory page break between articles!
            if (articleIdx > 0) {
                if (y + 38f > CONTENT_BOTTOM) {
                    startNewPage()
                } else {
                    y += 10f
                    currentPage.add(
                        PageDrawOp.DrawDivider(
                            MARGIN_LEFT,
                            MARGIN_LEFT + CONTENT_WIDTH,
                            y,
                            Color.rgb(203, 213, 225),
                            0.8f
                        )
                    )
                    y += 18f
                }
            }

            // Prepare Title + Metadata before emitting to ensure title isn't stranded at bottom edge
            val titleSpannable = buildBilingualSpannable(prep.displayTitle, fonts, isBold = true)
            val titleLayout = createStaticLayout(titleSpannable, titlePaint, titleAreaWidth, 1.18f)

            val metaParts = listOfNotNull(
                prep.authorDisplay.takeIf { it.isNotBlank() },
                prep.dateDisplay.takeIf { it.isNotBlank() },
                prep.websiteDisplay.takeIf { it.isNotBlank() }
            )
            val metaText = metaParts.joinToString("   •   ")
            val metaSpannable = buildBilingualSpannable(metaText, fonts)
            val metaLayout = createStaticLayout(metaSpannable, metaPaint, CONTENT_WIDTH.toInt(), 1.2f)

            val headerTotalHeight = maxOf(titleLayout.height.toFloat(), 24f) + 5f + metaLayout.height + 12f
            if (y + headerTotalHeight + 24f > CONTENT_BOTTOM && y > CONTENT_TOP + 20f) {
                startNewPage()
            }

            activeArticleTitle = prep.displayTitle
            val articleStartPage = currentPageNumber
            outTocEntries.add(
                TocEntryInfo(
                    index = articleIdx + 1,
                    articleId = prep.article.id,
                    title = prep.displayTitle,
                    author = prep.authorDisplay,
                    websiteName = prep.websiteDisplay,
                    startPage = articleStartPage
                )
            )

            val monogram = prep.websiteDisplay.firstOrNull()?.uppercaseChar()?.toString() ?: "A"
            currentPage.add(
                PageDrawOp.DrawTitleWithFavicon(
                    titleLayout = titleLayout,
                    favicon = prep.faviconBitmap,
                    monogram = monogram,
                    titleX = MARGIN_LEFT,
                    iconRightEdge = MARGIN_LEFT + CONTENT_WIDTH,
                    y = y
                )
            )
            recordWeight(maxOf(titleLayout.height.toFloat(), 24f) + 20f)
            y += maxOf(titleLayout.height.toFloat(), 24f) + 4f

            currentPage.add(PageDrawOp.DrawMetadataRow(metaLayout, MARGIN_LEFT, y))
            y += metaLayout.height + 6f

            currentPage.add(
                PageDrawOp.DrawDivider(
                    MARGIN_LEFT,
                    MARGIN_LEFT + 72f,
                    y,
                    Color.rgb(99, 102, 241),
                    1.2f
                )
            )
            y += 10f

            if (prep.coverBitmap != null) {
                emitBitmap(prep.coverBitmap, null)
            }

            // Render every content block continuously
            for (block in prep.blocks) {
                when (block) {
                    is ArticleContentBlock.Heading -> {
                        val p = if (block.level <= 2) heading2Paint else heading3Paint
                        val hSpannable = buildBilingualSpannable(block.text, fonts, isBold = true, parseLinks = true)
                        val hLayout = createStaticLayout(hSpannable, p, CONTENT_WIDTH.toInt(), 1.22f)
                        if (y + hLayout.height + 18f > CONTENT_BOTTOM) {
                            startNewPage()
                        } else if (y > CONTENT_TOP + 12f) {
                            y += 4f
                        }
                        emitSplitLayout(hLayout, MARGIN_LEFT, bottomGap = 5f)
                    }

                    is ArticleContentBlock.BulletItem -> {
                        val indent = 18f
                        val itemSpannable = buildBilingualSpannable(block.text, fonts, parseLinks = true)
                        val itemLayout = createStaticLayout(itemSpannable, bodyPaint, (CONTENT_WIDTH - indent).toInt(), 1.32f)
                        emitSplitLayout(
                            layout = itemLayout,
                            x = MARGIN_LEFT + indent,
                            bulletMarker = block.marker,
                            bulletMarkerPaint = bodyPaint,
                            bulletMarkerX = MARGIN_LEFT + 4f,
                            bottomGap = 4.5f
                        )
                    }

                    is ArticleContentBlock.Blockquote -> {
                        val quoteIndent = 14f
                        val qSpannable = buildBilingualSpannable(block.text, fonts, isItalic = true, parseLinks = true)
                        val qLayout = createStaticLayout(qSpannable, quotePaint, (CONTENT_WIDTH - quoteIndent).toInt(), 1.32f)
                        emitSplitLayout(
                            layout = qLayout,
                            x = MARGIN_LEFT + quoteIndent,
                            quoteBarColor = Color.rgb(99, 102, 241),
                            bottomGap = 7f
                        )
                    }

                    is ArticleContentBlock.ImageBlock -> {
                        val bmp = prep.bodyImages[block.url]
                        if (bmp != null) {
                            emitBitmap(bmp, block.caption)
                        }
                    }

                    is ArticleContentBlock.TableBlock -> {
                        emitTable(block)
                    }

                    is ArticleContentBlock.CodeBlock -> {
                        emitCodeBlock(block.code)
                    }

                    is ArticleContentBlock.DividerBlock -> {
                        if (y + 16f > CONTENT_BOTTOM) {
                            startNewPage()
                        } else {
                            y += 4f
                            currentPage.add(
                                PageDrawOp.DrawDivider(
                                    MARGIN_LEFT + 36f,
                                    MARGIN_LEFT + CONTENT_WIDTH - 36f,
                                    y,
                                    Color.rgb(203, 213, 225),
                                    0.75f
                                )
                            )
                            recordWeight(10f)
                            y += 10f
                        }
                    }

                    is ArticleContentBlock.Paragraph -> {
                        val pSpannable = buildBilingualSpannable(block.text, fonts, parseLinks = true)
                        val pLayout = createStaticLayout(pSpannable, bodyPaint, CONTENT_WIDTH.toInt(), 1.34f)
                        emitSplitLayout(pLayout, MARGIN_LEFT, bottomGap = 7.5f)
                    }
                }
            }
        }

        // Resolve dominant article title for each generated page
        var lastKnown = preparedArticles.firstOrNull()?.displayTitle ?: ""
        pageArticleWeights.forEach { weightMap ->
            val dominant = weightMap.maxByOrNull { it.value }?.key
            if (!dominant.isNullOrBlank()) {
                lastKnown = dominant
            }
            outPageArticleTitles.add(lastKnown)
        }
    }

    private fun renderPdfPage(
        pdfDocument: PdfDocument,
        pageNumber: Int,
        totalPages: Int,
        bookTitle: String,
        pageArticleTitle: String,
        isTocPage: Boolean,
        ops: List<PageDrawOp>,
        fonts: FontSet
    ) {
        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        // Clean crisp white paper canvas
        canvas.drawColor(Color.WHITE)

        // Running Header on non-first TOC / article pages
        if (!(isTocPage && pageNumber == 1)) {
            val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(148, 163, 184)
                textSize = 8.5f
                typeface = fonts.latinItalic
            }
            val leftRaw = bookTitle.trim().replace(Regex("""\s+"""), " ").ifBlank { "Reading Book" }
            val rightRaw = if (isTocPage) {
                "Table of Contents"
            } else {
                pageArticleTitle.trim().replace(Regex("""\s+"""), " ").ifBlank { leftRaw }
            }
            val leftMaxPx = (CONTENT_WIDTH * 0.46f).toInt()
            val rightMaxPx = (CONTENT_WIDTH * 0.50f).toInt()

            val leftEllipsized = TextUtils.ellipsize(
                buildBilingualSpannable(leftRaw, fonts, isItalic = true),
                headerPaint,
                (leftMaxPx - 2).toFloat(),
                TextUtils.TruncateAt.END
            )
            val leftLayout = createStaticLayout(leftEllipsized, headerPaint, leftMaxPx, 1.0f)
            if (leftLayout.lineCount > 0) {
                val leftTopY = HEADER_Y - leftLayout.getLineBaseline(0).toFloat()
                canvas.save()
                canvas.translate(MARGIN_LEFT, leftTopY)
                leftLayout.draw(canvas)
                canvas.restore()
            }

            val rightEllipsized = TextUtils.ellipsize(
                buildBilingualSpannable(rightRaw, fonts, isItalic = true),
                headerPaint,
                (rightMaxPx - 2).toFloat(),
                TextUtils.TruncateAt.END
            )
            val rightLayout = createStaticLayout(
                rightEllipsized,
                headerPaint,
                rightMaxPx,
                1.0f,
                Layout.Alignment.ALIGN_OPPOSITE
            )
            if (rightLayout.lineCount > 0) {
                val rightTopY = HEADER_Y - rightLayout.getLineBaseline(0).toFloat()
                canvas.save()
                canvas.translate(MARGIN_LEFT + CONTENT_WIDTH - rightMaxPx, rightTopY)
                rightLayout.draw(canvas)
                canvas.restore()
            }

            val hLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(226, 232, 240)
                strokeWidth = 0.6f
            }
            canvas.drawLine(MARGIN_LEFT, HEADER_Y + 6f, MARGIN_LEFT + CONTENT_WIDTH, HEADER_Y + 6f, hLinePaint)
        }

        // Draw operations
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cellBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }
        val codeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val codeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(238, 242, 255)
            style = Paint.Style.FILL
        }
        val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(199, 210, 254)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(67, 56, 202)
            textSize = 11f
            typeface = fonts.latinBold
            textAlign = Paint.Align.CENTER
        }

        for (op in ops) {
            when (op) {
                is PageDrawOp.DrawStaticLayoutSlice -> {
                    val topPx = op.layout.getLineTop(op.firstLine)
                    val bottomPx = op.layout.getLineBottom(op.lastLineExclusive - 1)
                    val sliceH = (bottomPx - topPx).toFloat()

                    if (op.quoteBarColor != null) {
                        quotePaint.color = op.quoteBarColor
                        quotePaint.strokeWidth = 2.2f
                        canvas.drawLine(op.x - 8f, op.y + 1f, op.x - 8f, op.y + sliceH - 1f, quotePaint)
                    }
                    if (op.bulletMarker != null && op.bulletMarkerPaint != null) {
                        val baseline = op.y + (op.layout.getLineBaseline(0) - op.layout.getLineTop(0))
                        canvas.drawText(op.bulletMarker, op.bulletMarkerX, baseline, op.bulletMarkerPaint)
                    }

                    canvas.save()
                    canvas.clipRect(op.x - 2f, op.y, op.x + op.layout.width + 2f, op.y + sliceH + 1f)
                    canvas.translate(op.x, op.y - topPx)
                    op.layout.draw(canvas)
                    canvas.restore()
                }

                is PageDrawOp.DrawTitleWithFavicon -> {
                    canvas.save()
                    canvas.translate(op.titleX, op.y)
                    op.titleLayout.draw(canvas)
                    canvas.restore()

                    val iconSize = 22f
                    val iconLeft = op.iconRightEdge - iconSize
                    val iconTop = op.y + 2f
                    val rect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
                    canvas.drawRoundRect(rect, 5f, 5f, badgeBgPaint)
                    canvas.drawRoundRect(rect, 5f, 5f, badgeBorderPaint)

                    if (op.favicon != null) {
                        val inset = 3f
                        val dst = RectF(iconLeft + inset, iconTop + inset, iconLeft + iconSize - inset, iconTop + iconSize - inset)
                        canvas.drawBitmap(op.favicon, null, dst, bitmapPaint)
                    } else {
                        val textY = rect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
                        canvas.drawText(op.monogram, rect.centerX(), textY, badgeTextPaint)
                    }
                }

                is PageDrawOp.DrawMetadataRow -> {
                    canvas.save()
                    canvas.translate(op.x, op.y)
                    op.layout.draw(canvas)
                    canvas.restore()
                }

                is PageDrawOp.DrawImage -> {
                    val rect = RectF(op.x, op.y, op.x + op.width, op.y + op.height)
                    canvas.drawBitmap(op.bitmap, null, rect, bitmapPaint)
                    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.rgb(226, 232, 240)
                        style = Paint.Style.STROKE
                        strokeWidth = 0.7f
                    }
                    canvas.drawRect(rect, border)
                    if (op.captionLayout != null) {
                        canvas.save()
                        canvas.translate(op.x, op.y + op.height + 4f)
                        op.captionLayout.draw(canvas)
                        canvas.restore()
                    }
                }

                is PageDrawOp.DrawDivider -> {
                    linePaint.color = op.color
                    linePaint.strokeWidth = op.strokeWidth
                    canvas.drawLine(op.x1, op.y, op.x2, op.y, linePaint)
                }

                is PageDrawOp.DrawTableRow -> {
                    cellBgPaint.color = op.bgColor
                    cellBorderPaint.color = op.borderColor
                    var curX = op.x
                    op.colWidths.forEachIndexed { colIdx, colW ->
                        val cellRect = RectF(curX, op.y, curX + colW, op.y + op.rowHeight)
                        canvas.drawRect(cellRect, cellBgPaint)
                        canvas.drawRect(cellRect, cellBorderPaint)

                        val cellLayout = op.cellLayouts.getOrNull(colIdx)
                        if (cellLayout != null) {
                            canvas.save()
                            canvas.clipRect(
                                curX + op.hPad - 1f,
                                op.y + 1f,
                                curX + colW - op.hPad + 1f,
                                op.y + op.rowHeight - 1f
                            )
                            canvas.translate(curX + op.hPad, op.y + op.vPad)
                            cellLayout.draw(canvas)
                            canvas.restore()
                        }
                        curX += colW
                    }
                }

                is PageDrawOp.DrawCodeBox -> {
                    val rect = RectF(op.x, op.y, op.x + op.width, op.y + op.boxHeight)
                    canvas.drawRoundRect(rect, 4f, 4f, codeBgPaint)
                    canvas.drawRoundRect(rect, 4f, 4f, codeBorderPaint)

                    val topPx = op.layout.getLineTop(op.firstLine)
                    val bottomPx = op.layout.getLineBottom(op.lastLineExclusive - 1)
                    val sliceH = (bottomPx - topPx).toFloat()
                    canvas.save()
                    canvas.clipRect(op.x + 6f, op.y + 4f, op.x + op.width - 6f, op.y + op.boxHeight - 4f)
                    canvas.translate(op.x + 8f, op.y + 6f - topPx)
                    op.layout.draw(canvas)
                    canvas.restore()
                    // Silence unused warning if sliceH not needed directly
                    if (sliceH < 0f) Unit
                }
            }
        }

        // Centered A4 Footer Page Number
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 9.5f
            typeface = fonts.latinRegular
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Page $pageNumber of $totalPages", A4_WIDTH / 2f, FOOTER_Y, footerPaint)

        pdfDocument.finishPage(page)
    }

    /**
     * Saves the compiled PDF into the user's device Downloads folder cleanly.
     */
    suspend fun savePdfToDownloads(
        context: Context,
        sourceFile: File,
        bookTitle: String
    ): Result<DownloadedPdfInfo> = withContext(Dispatchers.IO) {
        try {
            if (!sourceFile.exists() || sourceFile.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("Compiled PDF file not found."))
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ENGLISH).format(Date())
            val safeTitle = bookTitle
                .trim()
                .replace(Regex("""[^a-zA-Z0-9\u0980-\u09FF_-]+"""), "_")
                .trim('_')
                .take(40)
                .ifBlank { "Article_Book" }
            val fileName = "${safeTitle}_$stamp.pdf"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to create file in Downloads."))

                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: return@withContext Result.failure(IllegalStateException("Unable to write PDF to Downloads."))
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                } catch (writeErr: Exception) {
                    resolver.delete(uri, null, null)
                    throw writeErr
                }

                Result.success(
                    DownloadedPdfInfo(
                        uri = uri,
                        fileName = fileName,
                        displayLocation = "Downloads/$fileName"
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = try {
                    publicDownloads.apply { mkdirs() }
                    if (publicDownloads.canWrite()) publicDownloads else (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir)
                } catch (_: Exception) {
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                }
                targetDir.mkdirs()
                val destFile = File(targetDir, fileName)
                sourceFile.inputStream().use { input ->
                    FileOutputStream(destFile).use { output -> input.copyTo(output) }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
                Result.success(
                    DownloadedPdfInfo(
                        uri = uri,
                        fileName = fileName,
                        displayLocation = destFile.absolutePath
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Failed to save PDF to Downloads."))
        }
    }
}
