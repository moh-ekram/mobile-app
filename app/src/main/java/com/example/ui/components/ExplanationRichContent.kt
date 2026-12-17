package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.selectFontForText
import com.example.ui.util.LatexMathParser
import com.example.ui.util.LatexMathText
import org.jsoup.Jsoup
import kotlin.math.max

sealed class ExplanationBlock {
    data class TextBlock(val text: String) : ExplanationBlock()
    data class TableBlock(
        val headers: List<String>,
        val rows: List<List<String>>,
        val hasExplicitHeader: Boolean = true
    ) : ExplanationBlock()
}

object ExplanationParser {

    private val htmlTableRegex = Regex("(?is)<table\\b[^>]*>.*?</table>")

    fun parse(rawText: String): List<ExplanationBlock> {
        val cleaned = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (cleaned.isBlank()) return emptyList()

        val result = mutableListOf<ExplanationBlock>()
        if (htmlTableRegex.containsMatchIn(cleaned)) {
            var cursor = 0
            for (match in htmlTableRegex.findAll(cleaned)) {
                val before = cleaned.substring(cursor, match.range.first).trim()
                if (before.isNotBlank()) {
                    parsePlainAndDelimitedTables(stripBasicHtml(before), result)
                }
                parseHtmlTable(match.value)?.let { result.add(it) }
                cursor = match.range.last + 1
            }
            val after = cleaned.substring(cursor).trim()
            if (after.isNotBlank()) {
                parsePlainAndDelimitedTables(stripBasicHtml(after), result)
            }
        } else {
            parsePlainAndDelimitedTables(cleaned, result)
        }

        return result.ifEmpty { listOf(ExplanationBlock.TextBlock(cleaned)) }
    }

    private fun stripBasicHtml(fragment: String): String {
        if (!fragment.contains('<')) return fragment
        val withBreaks = fragment
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n\n")
        return Jsoup.parseBodyFragment(withBreaks).text().trim()
    }

    private fun parseHtmlTable(tableHtml: String): ExplanationBlock.TableBlock? {
        return try {
            val doc = Jsoup.parseBodyFragment(tableHtml)
            val trElements = doc.select("tr")
            if (trElements.isEmpty()) return null

            val parsedRows = mutableListOf<Pair<Boolean, List<String>>>()
            for (tr in trElements) {
                val cells = tr.select("> th, > td").ifEmpty { tr.select("th, td") }
                if (cells.isEmpty()) continue
                val isHeaderRow = cells.all { it.tagName().equals("th", ignoreCase = true) } ||
                    tr.parent()?.tagName().equals("thead", ignoreCase = true)
                val rowText = cells.map { it.text().trim() }
                if (rowText.any { it.isNotBlank() }) {
                    parsedRows.add(isHeaderRow to rowText)
                }
            }
            if (parsedRows.size < 2) return null

            val maxCols = parsedRows.maxOf { it.second.size }.coerceAtLeast(1)
            val normalized = parsedRows.map { (hdr, row) ->
                hdr to padRow(row, maxCols)
            }
            val headers = normalized.first().second
            val dataRows = normalized.drop(1).map { it.second }
            ExplanationBlock.TableBlock(
                headers = headers,
                rows = dataRows,
                hasExplicitHeader = true
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parsePlainAndDelimitedTables(text: String, out: MutableList<ExplanationBlock>) {
        val lines = text.split("\n")
        val pendingTextLines = mutableListOf<String>()

        fun flushText() {
            val joined = pendingTextLines.joinToString("\n").trim()
            if (joined.isNotBlank()) {
                out.add(ExplanationBlock.TextBlock(joined))
            }
            pendingTextLines.clear()
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // Try pipe-delimited table starting at index i
            if (isPipeTableCandidate(trimmed)) {
                val collected = mutableListOf<String>()
                var j = i
                while (j < lines.size) {
                    val candidate = lines[j].trim()
                    if (isPipeTableCandidate(candidate) || isMarkdownSeparatorRow(candidate)) {
                        collected.add(candidate)
                        j++
                    } else {
                        break
                    }
                }
                val parsedTable = buildPipeTableBlock(collected)
                if (parsedTable != null) {
                    flushText()
                    out.add(parsedTable)
                    i = j
                    continue
                }
            }

            // Try tab-delimited table starting at index i
            if (isTabTableCandidate(trimmed)) {
                val collected = mutableListOf<String>()
                var j = i
                while (j < lines.size) {
                    val candidate = lines[j].trim()
                    if (isTabTableCandidate(candidate)) {
                        collected.add(candidate)
                        j++
                    } else {
                        break
                    }
                }
                val parsedTable = buildTabTableBlock(collected)
                if (parsedTable != null) {
                    flushText()
                    out.add(parsedTable)
                    i = j
                    continue
                }
            }

            pendingTextLines.add(line)
            i++
        }
        flushText()
    }

    private fun isPipeTableCandidate(trimmedLine: String): Boolean {
        if (trimmedLine.isBlank()) return false
        if (isMarkdownSeparatorRow(trimmedLine)) return false
        if (!trimmedLine.contains("|")) return false
        return splitPipeCells(trimmedLine).size >= 2
    }

    private fun isMarkdownSeparatorRow(trimmedLine: String): Boolean {
        if (!trimmedLine.contains("-")) return false
        val stripped = trimmedLine.removePrefix("|").removeSuffix("|").trim()
        if (stripped.isBlank()) return false
        val parts = stripped.split("|").map { it.trim() }
        return parts.size >= 2 && parts.all { part ->
            part.isNotEmpty() && part.all { it == '-' || it == ':' || it == ' ' }
        }
    }

    private fun splitPipeCells(trimmedLine: String): List<String> {
        var core = trimmedLine
        if (core.startsWith("|")) core = core.drop(1)
        if (core.endsWith("|")) core = core.dropLast(1)
        return core.split("|").map { it.trim() }
    }

    private fun buildPipeTableBlock(rawLines: List<String>): ExplanationBlock.TableBlock? {
        val dataRows = mutableListOf<List<String>>()
        var sawSeparator = false
        for (line in rawLines) {
            if (isMarkdownSeparatorRow(line)) {
                sawSeparator = true
                continue
            }
            val cells = splitPipeCells(line)
            if (cells.size >= 2 && cells.any { it.isNotBlank() }) {
                dataRows.add(cells)
            }
        }
        if (dataRows.size < 2) return null

        val maxCols = dataRows.maxOf { it.size }.coerceAtLeast(2)
        val normalized = dataRows.map { padRow(it, maxCols) }
        return ExplanationBlock.TableBlock(
            headers = normalized.first(),
            rows = normalized.drop(1),
            hasExplicitHeader = sawSeparator || normalized.size >= 2
        )
    }

    private fun isTabTableCandidate(trimmedLine: String): Boolean {
        if (!trimmedLine.contains('\t')) return false
        val cells = trimmedLine.split('\t').map { it.trim() }
        return cells.size >= 2 && cells.count { it.isNotBlank() } >= 2
    }

    private fun buildTabTableBlock(rawLines: List<String>): ExplanationBlock.TableBlock? {
        if (rawLines.size < 2) return null
        val parsed = rawLines.map { line -> line.split('\t').map { it.trim() } }
        val maxCols = parsed.maxOf { it.size }.coerceAtLeast(2)
        val normalized = parsed.map { padRow(it, maxCols) }
        return ExplanationBlock.TableBlock(
            headers = normalized.first(),
            rows = normalized.drop(1),
            hasExplicitHeader = true
        )
    }

    private fun padRow(row: List<String>, colCount: Int): List<String> {
        if (row.size == colCount) return row
        if (row.size > colCount) return row.take(colCount)
        return row + List(colCount - row.size) { "" }
    }
}

@Composable
fun ExplanationSourceToggleButton(
    showBookExplanation: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    bookLabel: String = "Book",
    defaultLabel: String = "Default",
    testTag: String = "explanation_source_toggle"
) {
    val palette = LocalAppPalette.current
    val bookBg by animateColorAsState(
        targetValue = if (showBookExplanation) IndigoPrimary else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "book_toggle_bg"
    )
    val bookFg by animateColorAsState(
        targetValue = if (showBookExplanation) Color.White else palette.textSecondary,
        animationSpec = tween(durationMillis = 180),
        label = "book_toggle_fg"
    )
    val defaultBg by animateColorAsState(
        targetValue = if (!showBookExplanation) IndigoPrimary else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "default_toggle_bg"
    )
    val defaultFg by animateColorAsState(
        targetValue = if (!showBookExplanation) Color.White else palette.textSecondary,
        animationSpec = tween(durationMillis = 180),
        label = "default_toggle_fg"
    )

    Surface(
        modifier = modifier.testTag(testTag),
        shape = RoundedCornerShape(50),
        color = if (palette.isDark) palette.cardBackground else Color.White,
        border = BorderStroke(1.dp, IndigoPrimary.copy(alpha = 0.24f))
    ) {
        Row(
            modifier = Modifier.padding(2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(bookBg)
                    .clickable { onToggle(true) }
                    .heightIn(min = 30.dp)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
                    .testTag("${testTag}_book"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = "Book Explanation",
                    tint = bookFg,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = bookLabel,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = if (showBookExplanation) FontWeight.SemiBold else FontWeight.Medium,
                    color = bookFg,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(defaultBg)
                    .clickable { onToggle(false) }
                    .heightIn(min = 30.dp)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
                    .testTag("${testTag}_default"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lightbulb,
                    contentDescription = "Default Explanation",
                    tint = defaultFg,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = defaultLabel,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = if (!showBookExplanation) FontWeight.SemiBold else FontWeight.Medium,
                    color = defaultFg,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun ExplanationRichContent(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = LocalAppPalette.current.textPrimary,
    fontSize: TextUnit = 12.5.sp,
    lineHeight: TextUnit = 18.sp,
    fontFamily: FontFamily? = null,
    useLatexMath: Boolean = false
) {
    val blocks = remember(text) { ExplanationParser.parse(text) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is ExplanationBlock.TextBlock -> {
                    val resolvedFamily = fontFamily ?: selectFontForText(block.text)
                    if (useLatexMath) {
                        LatexMathText(
                            text = block.text,
                            fontFamily = resolvedFamily,
                            fontSize = fontSize,
                            fontWeight = FontWeight.Normal,
                            color = textColor,
                            lineHeight = lineHeight,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = block.text,
                            fontFamily = resolvedFamily,
                            fontSize = fontSize,
                            fontWeight = FontWeight.Normal,
                            color = textColor,
                            lineHeight = lineHeight,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                is ExplanationBlock.TableBlock -> {
                    ExplanationTableCard(
                        table = block,
                        textColor = textColor,
                        fontSize = (fontSize.value - 0.5f).coerceAtLeast(11f).sp,
                        fontFamily = fontFamily,
                        useLatexMath = useLatexMath
                    )
                }
            }
        }
    }
}

@Composable
fun ExplanationTableCard(
    table: ExplanationBlock.TableBlock,
    modifier: Modifier = Modifier,
    textColor: Color = LocalAppPalette.current.textPrimary,
    fontSize: TextUnit = 12.sp,
    fontFamily: FontFamily? = null,
    useLatexMath: Boolean = false
) {
    val palette = LocalAppPalette.current
    val colCount = table.headers.size.coerceAtLeast(1)
    val colMaxChars = remember(table) {
        (0 until colCount).map { c ->
            val headerLen = table.headers.getOrElse(c) { "" }.length
            val maxRowLen = table.rows.maxOfOrNull { it.getOrElse(c) { "" }.length } ?: 0
            max(headerLen, maxRowLen)
        }
    }

    val borderColor = palette.border
    val headerBg = IndigoPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.10f)
    val headerTextColor = if (palette.isDark) Color(0xFFE0E7FF) else IndigoPrimary
    val altRowBg = palette.background.copy(alpha = if (palette.isDark) 0.50f else 0.72f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("explanation_table_card")
    ) {
        val availableWidth = maxWidth
        val colWidths: List<Dp> = remember(colMaxChars, availableWidth) {
            val raw = colMaxChars.map { chars ->
                (chars * 7.8f + 22f).coerceIn(82f, 195f).dp
            }
            val total = raw.fold(0.dp) { acc, w -> acc + w }
            if (total > 0.dp && total < availableWidth) {
                val factor = availableWidth / total
                raw.map { it * factor }
            } else {
                raw
            }
        }
        val totalTableWidth = colWidths.fold(0.dp) { acc, w -> acc + w }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = palette.surface,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                Column(modifier = Modifier.width(totalTableWidth)) {
                    // Header row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .background(headerBg)
                    ) {
                        table.headers.forEachIndexed { idx, cellText ->
                            TableCellBox(
                                text = cellText,
                                width = colWidths[idx],
                                textColor = headerTextColor,
                                fontSize = fontSize,
                                fontWeight = FontWeight.Bold,
                                fontFamily = fontFamily,
                                useLatexMath = useLatexMath
                            )
                            if (idx < colCount - 1) {
                                VerticalDivider(
                                    modifier = Modifier.fillMaxHeight(),
                                    thickness = 0.75.dp,
                                    color = borderColor
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = borderColor)

                    // Data rows
                    table.rows.forEachIndexed { rowIdx, rowCells ->
                        val rowBg = if (rowIdx % 2 == 1) altRowBg else Color.Transparent
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .background(rowBg)
                        ) {
                            rowCells.forEachIndexed { colIdx, cellText ->
                                TableCellBox(
                                    text = cellText,
                                    width = colWidths[colIdx],
                                    textColor = textColor,
                                    fontSize = fontSize,
                                    fontWeight = FontWeight.Normal,
                                    fontFamily = fontFamily,
                                    useLatexMath = useLatexMath
                                )
                                if (colIdx < colCount - 1) {
                                    VerticalDivider(
                                        modifier = Modifier.fillMaxHeight(),
                                        thickness = 0.75.dp,
                                        color = borderColor.copy(alpha = 0.75f)
                                    )
                                }
                            }
                        }
                        if (rowIdx < table.rows.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = borderColor.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCellBox(
    text: String,
    width: Dp,
    textColor: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    fontFamily: FontFamily?,
    useLatexMath: Boolean
) {
    val clean = text.ifBlank { "—" }
    val resolvedFont = fontFamily ?: selectFontForText(clean)
    val lineHeight = (fontSize.value * 1.42f).sp
    Box(
        modifier = Modifier
            .width(width)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (useLatexMath && LatexMathParser.hasLatex(clean)) {
            LatexMathText(
                text = clean,
                color = textColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                fontFamily = resolvedFont,
                lineHeight = lineHeight,
                overflow = TextOverflow.Visible
            )
        } else {
            Text(
                text = clean,
                color = textColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                fontFamily = resolvedFont,
                lineHeight = lineHeight
            )
        }
    }
}
