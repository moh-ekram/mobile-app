package com.example.data.parser

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

data class RenderedChartResult(
    val html: String,
    val plainTextSummary: String
)

/**
 * Parses OOXML DrawingML chart parts (`word/charts/chart*.xml`) and renders
 * responsive, self-contained inline SVG graphics (zero JavaScript required).
 */
object DocxChartSvgRenderer {

    private val defaultSeriesPalette = listOf(
        "#4F46E5", // Indigo
        "#0EA5E9", // Sky
        "#10B981", // Emerald
        "#F59E0B", // Amber
        "#EF4444", // Rose
        "#8B5CF6", // Violet
        "#14B8A6", // Teal
        "#EC4899"  // Pink
    )

    private data class ChartSeries(
        val name: String,
        val categories: List<String>,
        val values: List<Double>,
        val xValues: List<Double> = emptyList(),
        val colorHex: String? = null
    )

    fun renderChartXml(
        chartXmlBytes: ByteArray,
        themeColors: Map<String, String> = emptyMap()
    ): RenderedChartResult? {
        return try {
            val doc = parseXmlSecurely(chartXmlBytes) ?: return null
            val chartEl = findFirstByLocalName(doc.documentElement, "chart") ?: return null
            val plotArea = findFirstByLocalName(chartEl, "plotArea") ?: return null

            val title = extractChartTitle(chartEl)
            val palette = buildPalette(themeColors)

            val barChart = findFirstByLocalName(plotArea, "barChart")
                ?: findFirstByLocalName(plotArea, "bar3DChart")
            val lineChart = findFirstByLocalName(plotArea, "lineChart")
                ?: findFirstByLocalName(plotArea, "line3DChart")
            val areaChart = findFirstByLocalName(plotArea, "areaChart")
                ?: findFirstByLocalName(plotArea, "area3DChart")
            val pieChart = findFirstByLocalName(plotArea, "pieChart")
                ?: findFirstByLocalName(plotArea, "pie3DChart")
                ?: findFirstByLocalName(plotArea, "ofPieChart")
            val doughnutChart = findFirstByLocalName(plotArea, "doughnutChart")
            val scatterChart = findFirstByLocalName(plotArea, "scatterChart")
                ?: findFirstByLocalName(plotArea, "bubbleChart")
            val radarChart = findFirstByLocalName(plotArea, "radarChart")

            val (svgMarkup, seriesList) = when {
                pieChart != null -> {
                    val series = extractSeriesList(pieChart, themeColors)
                    renderPieOrDoughnutSvg(title, series, palette, isDoughnut = false) to series
                }
                doughnutChart != null -> {
                    val series = extractSeriesList(doughnutChart, themeColors)
                    renderPieOrDoughnutSvg(title, series, palette, isDoughnut = true) to series
                }
                barChart != null -> {
                    val barDir = firstChildAttr(barChart, "barDir", "val")?.lowercase() ?: "col"
                    val grouping = firstChildAttr(barChart, "grouping", "val")?.lowercase() ?: "clustered"
                    val series = extractSeriesList(barChart, themeColors)
                    val isStacked = grouping.contains("stack")
                    val svg = if (barDir == "bar") {
                        renderHorizontalBarSvg(title, series, palette, isStacked)
                    } else {
                        renderColumnChartSvg(title, series, palette, isStacked)
                    }
                    svg to series
                }
                lineChart != null -> {
                    val series = extractSeriesList(lineChart, themeColors)
                    renderLineOrAreaSvg(title, series, palette, filled = false) to series
                }
                areaChart != null -> {
                    val series = extractSeriesList(areaChart, themeColors)
                    renderLineOrAreaSvg(title, series, palette, filled = true) to series
                }
                scatterChart != null -> {
                    val series = extractScatterSeriesList(scatterChart, themeColors)
                    renderScatterSvg(title, series, palette) to series
                }
                radarChart != null -> {
                    val series = extractSeriesList(radarChart, themeColors)
                    renderRadarSvg(title, series, palette) to series
                }
                else -> {
                    val fallbackSeries = extractSeriesList(plotArea, themeColors)
                    if (fallbackSeries.isEmpty()) return null
                    renderColumnChartSvg(title, fallbackSeries, palette, isStacked = false) to fallbackSeries
                }
            }

            if (seriesList.isEmpty()) return null

            val summaryBuilder = StringBuilder()
            if (title.isNotBlank()) {
                summaryBuilder.append(title).append('\n')
            }
            val cats = seriesList.firstOrNull()?.categories.orEmpty()
            seriesList.forEach { s ->
                if (s.name.isNotBlank()) summaryBuilder.append(s.name).append(": ")
                val pairs = s.values.mapIndexed { idx, v ->
                    val label = cats.getOrNull(idx) ?: s.xValues.getOrNull(idx)?.let { formatNum(it) } ?: "${idx + 1}"
                    "$label (${formatNum(v)})"
                }
                summaryBuilder.append(pairs.joinToString(", ")).append('\n')
            }

            val captionHtml = if (title.isNotBlank()) {
                """<figcaption class="word-chart-caption">${escapeHtml(title)}</figcaption>"""
            } else ""

            val html = buildString {
                append("""<figure class="word-chart">""")
                append(svgMarkup)
                append(captionHtml)
                append("""</figure>""")
            }

            RenderedChartResult(
                html = html,
                plainTextSummary = summaryBuilder.toString().trim()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun buildPalette(themeColors: Map<String, String>): List<String> {
        val themed = (1..6).mapNotNull { idx ->
            themeColors["accent$idx"]?.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) }
        }
        return if (themed.size >= 3) themed + defaultSeriesPalette else defaultSeriesPalette
    }

    private fun extractChartTitle(chartEl: Element): String {
        val titleEl = findFirstByLocalName(chartEl, "title") ?: return ""
        val texts = mutableListOf<String>()
        collectTextByLocalName(titleEl, "t", texts)
        if (texts.isEmpty()) {
            collectTextByLocalName(titleEl, "v", texts)
        }
        return texts.joinToString("").trim()
    }

    private fun extractSeriesList(
        chartContainer: Element,
        themeColors: Map<String, String>
    ): List<ChartSeries> {
        val serNodes = findDirectOrNestedByLocalName(chartContainer, "ser")
        val list = mutableListOf<ChartSeries>()
        for ((index, ser) in serNodes.withIndex()) {
            val txEl = findFirstByLocalName(ser, "tx")
            val name = if (txEl != null) {
                val parts = mutableListOf<String>()
                collectTextByLocalName(txEl, "v", parts)
                parts.joinToString("").trim()
            } else ""

            val catEl = findFirstByLocalName(ser, "cat")
            val categories = extractIndexedStrings(catEl)

            val valEl = findFirstByLocalName(ser, "val")
            val values = extractIndexedDoubles(valEl)

            val colorHex = extractSeriesColor(ser, themeColors)

            if (values.isNotEmpty()) {
                val paddedCats = if (categories.size >= values.size) {
                    categories.take(values.size)
                } else {
                    List(values.size) { i -> categories.getOrElse(i) { "${i + 1}" } }
                }
                list.add(
                    ChartSeries(
                        name = name.ifBlank { "Series ${index + 1}" },
                        categories = paddedCats,
                        values = values,
                        colorHex = colorHex
                    )
                )
            }
        }
        return list
    }

    private fun extractScatterSeriesList(
        chartContainer: Element,
        themeColors: Map<String, String>
    ): List<ChartSeries> {
        val serNodes = findDirectOrNestedByLocalName(chartContainer, "ser")
        val list = mutableListOf<ChartSeries>()
        for ((index, ser) in serNodes.withIndex()) {
            val txEl = findFirstByLocalName(ser, "tx")
            val name = if (txEl != null) {
                val parts = mutableListOf<String>()
                collectTextByLocalName(txEl, "v", parts)
                parts.joinToString("").trim()
            } else ""

            val xVals = extractIndexedDoubles(findFirstByLocalName(ser, "xVal"))
            val yVals = extractIndexedDoubles(findFirstByLocalName(ser, "yVal"))
            val count = min(xVals.size, yVals.size)
            if (count > 0) {
                list.add(
                    ChartSeries(
                        name = name.ifBlank { "Series ${index + 1}" },
                        categories = xVals.take(count).map { formatNum(it) },
                        values = yVals.take(count),
                        xValues = xVals.take(count),
                        colorHex = extractSeriesColor(ser, themeColors)
                    )
                )
            }
        }
        return list
    }

    private fun extractIndexedStrings(container: Element?): List<String> {
        if (container == null) return emptyList()
        val cache = findFirstByLocalName(container, "strCache")
            ?: findFirstByLocalName(container, "numCache")
            ?: findFirstByLocalName(container, "multiLvlStrCache")
            ?: container

        val pts = findDirectOrNestedByLocalName(cache, "pt")
        if (pts.isEmpty()) return emptyList()
        val indexed = mutableMapOf<Int, String>()
        var maxIdx = -1
        for ((fallbackIdx, pt) in pts.withIndex()) {
            val idx = pt.getAttribute("idx").toIntOrNull() ?: fallbackIdx
            val vEl = findFirstByLocalName(pt, "v")
            val txt = vEl?.textContent?.trim().orEmpty()
            indexed[idx] = if (indexed.containsKey(idx) && txt.isNotBlank()) {
                "${indexed[idx]} $txt"
            } else txt
            if (idx > maxIdx) maxIdx = idx
        }
        return (0..maxIdx).map { indexed[it].orEmpty() }
    }

    private fun extractIndexedDoubles(container: Element?): List<Double> {
        if (container == null) return emptyList()
        val cache = findFirstByLocalName(container, "numCache")
            ?: findFirstByLocalName(container, "strCache")
            ?: container
        val pts = findDirectOrNestedByLocalName(cache, "pt")
        if (pts.isEmpty()) return emptyList()
        val indexed = mutableMapOf<Int, Double>()
        var maxIdx = -1
        for ((fallbackIdx, pt) in pts.withIndex()) {
            val idx = pt.getAttribute("idx").toIntOrNull() ?: fallbackIdx
            val vText = findFirstByLocalName(pt, "v")?.textContent?.trim().orEmpty()
            val num = vText.toDoubleOrNull() ?: 0.0
            indexed[idx] = num
            if (idx > maxIdx) maxIdx = idx
        }
        return (0..maxIdx).map { indexed[it] ?: 0.0 }
    }

    private fun extractSeriesColor(ser: Element, themeColors: Map<String, String>): String? {
        val spPr = findFirstByLocalName(ser, "spPr") ?: return null
        val solidFill = findFirstByLocalName(spPr, "solidFill") ?: spPr
        val srgb = findFirstByLocalName(solidFill, "srgbClr")?.getAttribute("val")
        if (!srgb.isNullOrBlank() && srgb.matches(Regex("^[0-9A-Fa-f]{6}$"))) {
            return "#$srgb"
        }
        val scheme = findFirstByLocalName(solidFill, "schemeClr")?.getAttribute("val")
        if (!scheme.isNullOrBlank()) {
            return themeColors[scheme] ?: themeColors[scheme.lowercase()]
        }
        return null
    }

    private fun renderColumnChartSvg(
        title: String,
        series: List<ChartSeries>,
        palette: List<String>,
        isStacked: Boolean
    ): String {
        val categories = series.maxByOrNull { it.categories.size }?.categories.orEmpty()
        if (categories.isEmpty()) return ""

        val width = 620.0
        val hasLegend = series.size > 1
        val topPad = if (title.isNotBlank()) 36.0 else 18.0
        val legendHeight = if (hasLegend) 30.0 else 0.0
        val bottomPad = 56.0 + legendHeight
        val leftPad = 56.0
        val rightPad = 20.0
        val height = 300.0 + legendHeight
        val plotW = width - leftPad - rightPad
        val plotH = height - topPad - bottomPad

        val maxVal = if (isStacked) {
            categories.indices.maxOfOrNull { cIdx ->
                series.sumOf { max(0.0, it.values.getOrElse(cIdx) { 0.0 }) }
            } ?: 1.0
        } else {
            series.flatMap { it.values }.maxOrNull() ?: 1.0
        }
        val minVal = if (isStacked) 0.0 else min(0.0, series.flatMap { it.values }.minOrNull() ?: 0.0)
        val (yMin, yMax, step) = niceAxisBounds(minVal, max(maxVal, if (maxVal <= 0.0) 1.0 else maxVal))
        val yRange = (yMax - yMin).coerceAtLeast(1e-6)

        fun yPos(v: Double): Double = topPad + plotH * (1.0 - (v - yMin) / yRange)

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width.toInt()} ${height.toInt()}" class="word-chart-svg" role="img" aria-label="${escapeXmlAttr(title.ifBlank { "Column chart" })}">""")

            if (title.isNotBlank()) {
                append("""<text x="${(width / 2).fmt()}" y="22" text-anchor="middle" font-size="14" font-weight="600" fill="currentColor">${escapeHtml(title)}</text>""")
            }

            // Gridlines & Y labels
            var tick = yMin
            var guard = 0
            while (tick <= yMax + step * 0.01 && guard < 12) {
                val y = yPos(tick)
                append("""<line x1="${leftPad.fmt()}" y1="${y.fmt()}" x2="${(width - rightPad).fmt()}" y2="${y.fmt()}" stroke="currentColor" stroke-opacity="0.14" stroke-width="1"/>""")
                append("""<text x="${(leftPad - 8).fmt()}" y="${(y + 4).fmt()}" text-anchor="end" font-size="10.5" fill="currentColor" fill-opacity="0.72">${escapeHtml(formatNum(tick))}</text>""")
                tick += step
                guard++
            }

            val zeroY = yPos(0.0)
            append("""<line x1="${leftPad.fmt()}" y1="${zeroY.fmt()}" x2="${(width - rightPad).fmt()}" y2="${zeroY.fmt()}" stroke="currentColor" stroke-opacity="0.35" stroke-width="1.2"/>""")

            val groupW = plotW / categories.size
            val innerPad = groupW * 0.16

            categories.forEachIndexed { cIdx, catLabel ->
                val gx = leftPad + cIdx * groupW + innerPad
                val availW = (groupW - innerPad * 2).coerceAtLeast(6.0)
                if (isStacked) {
                    var runningTop = 0.0
                    val barW = min(availW, 44.0)
                    val bx = gx + (availW - barW) / 2.0
                    series.forEachIndexed { sIdx, s ->
                        val v = max(0.0, s.values.getOrElse(cIdx) { 0.0 })
                        if (v > 0.0) {
                            val y1 = yPos(runningTop + v)
                            val y2 = yPos(runningTop)
                            val color = s.colorHex ?: palette[sIdx % palette.size]
                            append("""<rect x="${bx.fmt()}" y="${y1.fmt()}" width="${barW.fmt()}" height="${max(1.0, y2 - y1).fmt()}" rx="2" fill="$color"/>""")
                            runningTop += v
                        }
                    }
                } else {
                    val singleW = min(availW / series.size.coerceAtLeast(1) - 2.0, 36.0).coerceAtLeast(4.0)
                    val totalBarsW = singleW * series.size + (series.size - 1) * 2.0
                    val startX = gx + (availW - totalBarsW) / 2.0
                    series.forEachIndexed { sIdx, s ->
                        val v = s.values.getOrElse(cIdx) { 0.0 }
                        val yVal = yPos(v)
                        val barTop = min(yVal, zeroY)
                        val barH = abs(zeroY - yVal).coerceAtLeast(1.0)
                        val bx = startX + sIdx * (singleW + 2.0)
                        val color = s.colorHex ?: palette[sIdx % palette.size]
                        append("""<rect x="${bx.fmt()}" y="${barTop.fmt()}" width="${singleW.fmt()}" height="${barH.fmt()}" rx="2.5" fill="$color"/>""")
                        if (categories.size <= 8 && series.size <= 2) {
                            val lblY = if (v >= 0) barTop - 4.0 else barTop + barH + 11.0
                            append("""<text x="${(bx + singleW / 2.0).fmt()}" y="${lblY.fmt()}" text-anchor="middle" font-size="9.5" fill="currentColor" fill-opacity="0.78">${escapeHtml(formatNum(v))}</text>""")
                        }
                    }
                }

                // Category label
                val cx = leftPad + cIdx * groupW + groupW / 2.0
                val shortCat = truncateLabel(catLabel, if (categories.size > 6) 10 else 16)
                append("""<text x="${cx.fmt()}" y="${(topPad + plotH + 18).fmt()}" text-anchor="middle" font-size="10.5" fill="currentColor" fill-opacity="0.82">${escapeHtml(shortCat)}</text>""")
            }

            if (hasLegend) {
                appendLegend(series, palette, width, height - 14.0)
            }
            append("</svg>")
        }
    }

    private fun renderHorizontalBarSvg(
        title: String,
        series: List<ChartSeries>,
        palette: List<String>,
        isStacked: Boolean
    ): String {
        val categories = series.maxByOrNull { it.categories.size }?.categories.orEmpty()
        if (categories.isEmpty()) return ""

        val width = 620.0
        val hasLegend = series.size > 1
        val topPad = if (title.isNotBlank()) 34.0 else 16.0
        val legendHeight = if (hasLegend) 28.0 else 0.0
        val rowHeight = max(28.0, (series.size * 14.0 + 12.0).coerceAtMost(56.0))
        val plotH = (categories.size * rowHeight).coerceIn(140.0, 420.0)
        val bottomPad = 34.0 + legendHeight
        val height = topPad + plotH + bottomPad
        val leftPad = 112.0
        val rightPad = 42.0
        val plotW = width - leftPad - rightPad

        val maxVal = if (isStacked) {
            categories.indices.maxOfOrNull { cIdx ->
                series.sumOf { max(0.0, it.values.getOrElse(cIdx) { 0.0 }) }
            } ?: 1.0
        } else {
            series.flatMap { it.values }.maxOrNull() ?: 1.0
        }
        val (_, xMax, step) = niceAxisBounds(0.0, max(maxVal, 1.0))
        fun xPos(v: Double): Double = leftPad + plotW * (v.coerceAtLeast(0.0) / xMax.coerceAtLeast(1e-6))

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width.toInt()} ${height.toInt()}" class="word-chart-svg" role="img" aria-label="${escapeXmlAttr(title.ifBlank { "Bar chart" })}">""")
            if (title.isNotBlank()) {
                append("""<text x="${(width / 2).fmt()}" y="22" text-anchor="middle" font-size="14" font-weight="600" fill="currentColor">${escapeHtml(title)}</text>""")
            }

            var tick = 0.0
            var guard = 0
            while (tick <= xMax + step * 0.01 && guard < 10) {
                val x = xPos(tick)
                append("""<line x1="${x.fmt()}" y1="${topPad.fmt()}" x2="${x.fmt()}" y2="${(topPad + plotH).fmt()}" stroke="currentColor" stroke-opacity="0.14" stroke-width="1"/>""")
                append("""<text x="${x.fmt()}" y="${(topPad + plotH + 16).fmt()}" text-anchor="middle" font-size="10" fill="currentColor" fill-opacity="0.72">${escapeHtml(formatNum(tick))}</text>""")
                tick += step
                guard++
            }

            val bandH = plotH / categories.size
            categories.forEachIndexed { cIdx, catLabel ->
                val gy = topPad + cIdx * bandH
                val labelY = gy + bandH / 2.0 + 4.0
                append("""<text x="${(leftPad - 8).fmt()}" y="${labelY.fmt()}" text-anchor="end" font-size="10.5" fill="currentColor" fill-opacity="0.85">${escapeHtml(truncateLabel(catLabel, 16))}</text>""")

                if (isStacked) {
                    val bh = min(bandH * 0.6, 22.0)
                    val by = gy + (bandH - bh) / 2.0
                    var runX = 0.0
                    series.forEachIndexed { sIdx, s ->
                        val v = max(0.0, s.values.getOrElse(cIdx) { 0.0 })
                        if (v > 0.0) {
                            val x1 = xPos(runX)
                            val x2 = xPos(runX + v)
                            val color = s.colorHex ?: palette[sIdx % palette.size]
                            append("""<rect x="${x1.fmt()}" y="${by.fmt()}" width="${max(1.0, x2 - x1).fmt()}" height="${bh.fmt()}" rx="2" fill="$color"/>""")
                            runX += v
                        }
                    }
                } else {
                    val innerH = bandH * 0.72
                    val singleH = (innerH / series.size.coerceAtLeast(1) - 2.0).coerceIn(5.0, 20.0)
                    val startY = gy + (bandH - (singleH * series.size + (series.size - 1) * 2.0)) / 2.0
                    series.forEachIndexed { sIdx, s ->
                        val v = max(0.0, s.values.getOrElse(cIdx) { 0.0 })
                        val bw = (xPos(v) - leftPad).coerceAtLeast(1.0)
                        val by = startY + sIdx * (singleH + 2.0)
                        val color = s.colorHex ?: palette[sIdx % palette.size]
                        append("""<rect x="${leftPad.fmt()}" y="${by.fmt()}" width="${bw.fmt()}" height="${singleH.fmt()}" rx="2" fill="$color"/>""")
                        if (series.size == 1) {
                            append("""<text x="${(leftPad + bw + 5).fmt()}" y="${(by + singleH * 0.78).fmt()}" font-size="9.5" fill="currentColor" fill-opacity="0.78">${escapeHtml(formatNum(v))}</text>""")
                        }
                    }
                }
            }

            if (hasLegend) {
                appendLegend(series, palette, width, height - 12.0)
            }
            append("</svg>")
        }
    }

    private fun renderLineOrAreaSvg(
        title: String,
        series: List<ChartSeries>,
        palette: List<String>,
        filled: Boolean
    ): String {
        val categories = series.maxByOrNull { it.categories.size }?.categories.orEmpty()
        if (categories.isEmpty()) return ""

        val width = 620.0
        val hasLegend = series.size > 1
        val topPad = if (title.isNotBlank()) 36.0 else 18.0
        val legendHeight = if (hasLegend) 30.0 else 0.0
        val bottomPad = 52.0 + legendHeight
        val leftPad = 56.0
        val rightPad = 24.0
        val height = 296.0 + legendHeight
        val plotW = width - leftPad - rightPad
        val plotH = height - topPad - bottomPad

        val allVals = series.flatMap { it.values }
        val rawMin = min(0.0, allVals.minOrNull() ?: 0.0)
        val rawMax = max(1.0, allVals.maxOrNull() ?: 1.0)
        val (yMin, yMax, step) = niceAxisBounds(rawMin, rawMax)
        val yRange = (yMax - yMin).coerceAtLeast(1e-6)

        fun xPos(idx: Int): Double = if (categories.size <= 1) {
            leftPad + plotW / 2.0
        } else {
            leftPad + plotW * idx / (categories.size - 1).toDouble()
        }
        fun yPos(v: Double): Double = topPad + plotH * (1.0 - (v - yMin) / yRange)

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width.toInt()} ${height.toInt()}" class="word-chart-svg" role="img" aria-label="${escapeXmlAttr(title.ifBlank { "Line chart" })}">""")
            if (title.isNotBlank()) {
                append("""<text x="${(width / 2).fmt()}" y="22" text-anchor="middle" font-size="14" font-weight="600" fill="currentColor">${escapeHtml(title)}</text>""")
            }

            var tick = yMin
            var guard = 0
            while (tick <= yMax + step * 0.01 && guard < 12) {
                val y = yPos(tick)
                append("""<line x1="${leftPad.fmt()}" y1="${y.fmt()}" x2="${(width - rightPad).fmt()}" y2="${y.fmt()}" stroke="currentColor" stroke-opacity="0.14" stroke-width="1"/>""")
                append("""<text x="${(leftPad - 8).fmt()}" y="${(y + 4).fmt()}" text-anchor="end" font-size="10.5" fill="currentColor" fill-opacity="0.72">${escapeHtml(formatNum(tick))}</text>""")
                tick += step
                guard++
            }

            val baselineY = yPos(max(yMin, 0.0))

            series.forEachIndexed { sIdx, s ->
                val color = s.colorHex ?: palette[sIdx % palette.size]
                val pts = s.values.mapIndexed { i, v -> xPos(i) to yPos(v) }
                if (pts.isNotEmpty()) {
                    if (filled && pts.size >= 2) {
                        val areaPath = buildString {
                            append("M ${pts.first().first.fmt()} ${baselineY.fmt()} ")
                            pts.forEach { (x, y) -> append("L ${x.fmt()} ${y.fmt()} ") }
                            append("L ${pts.last().first.fmt()} ${baselineY.fmt()} Z")
                        }
                        append("""<path d="$areaPath" fill="$color" fill-opacity="0.18"/>""")
                    }
                    val polyPoints = pts.joinToString(" ") { "${it.first.fmt()},${it.second.fmt()}" }
                    append("""<polyline fill="none" stroke="$color" stroke-width="2.4" stroke-linejoin="round" stroke-linecap="round" points="$polyPoints"/>""")
                    pts.forEach { (x, y) ->
                        append("""<circle cx="${x.fmt()}" cy="${y.fmt()}" r="3.4" fill="$color"/>""")
                    }
                }
            }

            val labelStride = max(1, ceil(categories.size / 8.0).toInt())
            categories.forEachIndexed { idx, label ->
                if (idx % labelStride == 0 || idx == categories.lastIndex) {
                    append("""<text x="${xPos(idx).fmt()}" y="${(topPad + plotH + 18).fmt()}" text-anchor="middle" font-size="10.5" fill="currentColor" fill-opacity="0.82">${escapeHtml(truncateLabel(label, 12))}</text>""")
                }
            }

            if (hasLegend) {
                appendLegend(series, palette, width, height - 14.0)
            }
            append("</svg>")
        }
    }

    private fun renderPieOrDoughnutSvg(
        title: String,
        series: List<ChartSeries>,
        palette: List<String>,
        isDoughnut: Boolean
    ): String {
        val first = series.firstOrNull() ?: return ""
        val positivePairs = first.categories.zip(first.values).filter { it.second > 0.0 }
        val total = positivePairs.sumOf { it.second }
        if (positivePairs.isEmpty() || total <= 0.0) return ""

        val width = 600.0
        val topOffset = if (title.isNotBlank()) 32.0 else 10.0
        val legendRows = positivePairs.size
        val height = max(260.0, topOffset + max(210.0, legendRows * 22.0 + 30.0))
        val cx = 150.0
        val cy = topOffset + 108.0
        val r = 92.0
        val innerR = if (isDoughnut) 48.0 else 0.0

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width.toInt()} ${height.toInt()}" class="word-chart-svg" role="img" aria-label="${escapeXmlAttr(title.ifBlank { "Pie chart" })}">""")
            if (title.isNotBlank()) {
                append("""<text x="${(width / 2).fmt()}" y="22" text-anchor="middle" font-size="14" font-weight="600" fill="currentColor">${escapeHtml(title)}</text>""")
            }

            var startAngle = -PI / 2.0
            positivePairs.forEachIndexed { idx, (_, value) ->
                val sliceAngle = (value / total) * 2.0 * PI
                val endAngle = startAngle + sliceAngle
                val color = palette[idx % palette.size]

                if (positivePairs.size == 1) {
                    append("""<circle cx="${cx.fmt()}" cy="${cy.fmt()}" r="${r.fmt()}" fill="$color"/>""")
                    if (isDoughnut) {
                        append("""<circle cx="${cx.fmt()}" cy="${cy.fmt()}" r="${innerR.fmt()}" fill="var(--reader-bg, #ffffff)"/>""")
                    }
                } else {
                    val x1 = cx + r * cos(startAngle)
                    val y1 = cy + r * sin(startAngle)
                    val x2 = cx + r * cos(endAngle)
                    val y2 = cy + r * sin(endAngle)
                    val largeArc = if (sliceAngle > PI) 1 else 0
                    val path = if (isDoughnut) {
                        val ix1 = cx + innerR * cos(endAngle)
                        val iy1 = cy + innerR * sin(endAngle)
                        val ix2 = cx + innerR * cos(startAngle)
                        val iy2 = cy + innerR * sin(startAngle)
                        "M ${x1.fmt()} ${y1.fmt()} A ${r.fmt()} ${r.fmt()} 0 $largeArc 1 ${x2.fmt()} ${y2.fmt()} " +
                            "L ${ix1.fmt()} ${iy1.fmt()} A ${innerR.fmt()} ${innerR.fmt()} 0 $largeArc 0 ${ix2.fmt()} ${iy2.fmt()} Z"
                    } else {
                        "M ${cx.fmt()} ${cy.fmt()} L ${x1.fmt()} ${y1.fmt()} A ${r.fmt()} ${r.fmt()} 0 $largeArc 1 ${x2.fmt()} ${y2.fmt()} Z"
                    }
                    append("""<path d="$path" fill="$color" stroke="var(--reader-bg, #ffffff)" stroke-width="1.5"/>""")
                }
                startAngle = endAngle
            }

            // Side legend with percentages
            val legendX = 278.0
            var legendY = topOffset + 28.0
            positivePairs.forEachIndexed { idx, (label, value) ->
                val color = palette[idx % palette.size]
                val pct = ((value / total) * 100.0)
                val pctText = String.format(Locale.US, "%.1f%%", pct)
                append("""<rect x="${legendX.fmt()}" y="${(legendY - 10).fmt()}" width="11" height="11" rx="2.5" fill="$color"/>""")
                append("""<text x="${(legendX + 18).fmt()}" y="${legendY.fmt()}" font-size="11.5" fill="currentColor">${escapeHtml(truncateLabel(label, 24))} (${escapeHtml(formatNum(value))} · $pctText)</text>""")
                legendY += 22.0
            }
            append("</svg>")
        }
    }

    private fun renderScatterSvg(
        title: String,
        series: List<ChartSeries>,
        palette: List<String>
    ): String {
        val allX = series.flatMap { it.xValues }
        val allY = series.flatMap { it.values }
        if (allX.isEmpty() || allY.isEmpty()) return ""

        val width = 620.0
        val hasLegend = series.size > 1
        val topPad = if (title.isNotBlank()) 36.0 else 18.0
        val legendHeight = if (hasLegend) 28.0 else 0.0
        val bottomPad = 46.0 + legendHeight
        val leftPad = 56.0
        val rightPad = 24.0
        val height = 292.0 + legendHeight
        val plotW = width - leftPad - rightPad
        val plotH = height - topPad - bottomPad

        val (xMin, xMax, xStep) = niceAxisBounds(allX.minOrNull() ?: 0.0, allX.maxOrNull() ?: 1.0)
        val (yMin, yMax, yStep) = niceAxisBounds(allY.minOrNull() ?: 0.0, allY.maxOrNull() ?: 1.0)
        val xRange = (xMax - xMin).coerceAtLeast(1e-6)
        val yRange = (yMax - yMin).coerceAtLeast(1e-6)

        fun xPos(v: Double) = leftPad + plotW * ((v - xMin) / xRange)
        fun yPos(v: Double) = topPad + plotH * (1.0 - (v - yMin) / yRange)

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width.toInt()} ${height.toInt()}" class="word-chart-svg" role="img" aria-label="${escapeXmlAttr(title.ifBlank { "Scatter chart" })}">""")
            if (title.isNotBlank()) {
                append("""<text x="${(width / 2).fmt()}" y="22" text-anchor="middle" font-size="14" font-weight="600" fill="currentColor">${escapeHtml(title)}</text>""")
            }
            var yt = yMin
            var g = 0
            while (yt <= yMax + yStep * 0.01 && g < 10) {
                val y = yPos(yt)
                append("""<line x1="${leftPad.fmt()}" y1="${y.fmt()}" x2="${(width - rightPad).fmt()}" y2="${y.fmt()}" stroke="currentColor" stroke-opacity="0.14" stroke-width="1"/>""")
                append("""<text x="${(leftPad - 8).fmt()}" y="${(y + 4).fmt()}" text-anchor="end" font-size="10" fill="currentColor" fill-opacity="0.72">${escapeHtml(formatNum(yt))}</text>""")
                yt += yStep
                g++
            }
            var xt = xMin
            g = 0
            while (xt <= xMax + xStep * 0.01 && g < 10) {
                val x = xPos(xt)
                append("""<line x1="${x.fmt()}" y1="${topPad.fmt()}" x2="${x.fmt()}" y2="${(topPad + plotH).fmt()}" stroke="currentColor" stroke-opacity="0.10" stroke-width="1"/>""")
                append("""<text x="${x.fmt()}" y="${(topPad + plotH + 16).fmt()}" text-anchor="middle" font-size="10" fill="currentColor" fill-opacity="0.72">${escapeHtml(formatNum(xt))}</text>""")
                xt += xStep
                g++
            }
            series.forEachIndexed { sIdx, s ->
                val color = s.colorHex ?: palette[sIdx % palette.size]
                s.xValues.zip(s.values).forEach { (xv, yv) ->
                    append("""<circle cx="${xPos(xv).fmt()}" cy="${yPos(yv).fmt()}" r="4" fill="$color" fill-opacity="0.88"/>""")
                }
            }
            if (hasLegend) {
                appendLegend(series, palette, width, height - 12.0)
            }
            append("</svg>")
        }
    }

    private fun renderRadarSvg(
        title: String,
        series: List<ChartSeries>,
        palette: List<String>
    ): String {
        val categories = series.maxByOrNull { it.categories.size }?.categories.orEmpty()
        if (categories.size < 3) return renderColumnChartSvg(title, series, palette, isStacked = false)

        val width = 520.0
        val height = 310.0
        val cx = width / 2.0
        val cy = 158.0
        val radius = 104.0
        val maxVal = max(1.0, series.flatMap { it.values }.maxOrNull() ?: 1.0)

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${width.toInt()} ${height.toInt()}" class="word-chart-svg" role="img" aria-label="${escapeXmlAttr(title.ifBlank { "Radar chart" })}">""")
            if (title.isNotBlank()) {
                append("""<text x="${cx.fmt()}" y="20" text-anchor="middle" font-size="14" font-weight="600" fill="currentColor">${escapeHtml(title)}</text>""")
            }
            for (ring in 1..4) {
                val r = radius * ring / 4.0
                val ringPts = categories.indices.joinToString(" ") { idx ->
                    val angle = -PI / 2.0 + 2.0 * PI * idx / categories.size
                    "${(cx + r * cos(angle)).fmt()},${(cy + r * sin(angle)).fmt()}"
                }
                append("""<polygon points="$ringPts" fill="none" stroke="currentColor" stroke-opacity="0.16" stroke-width="1"/>""")
            }
            categories.forEachIndexed { idx, label ->
                val angle = -PI / 2.0 + 2.0 * PI * idx / categories.size
                val lx = cx + (radius + 16) * cos(angle)
                val ly = cy + (radius + 16) * sin(angle)
                append("""<line x1="${cx.fmt()}" y1="${cy.fmt()}" x2="${(cx + radius * cos(angle)).fmt()}" y2="${(cy + radius * sin(angle)).fmt()}" stroke="currentColor" stroke-opacity="0.15"/>""")
                append("""<text x="${lx.fmt()}" y="${(ly + 3).fmt()}" text-anchor="middle" font-size="10" fill="currentColor" fill-opacity="0.82">${escapeHtml(truncateLabel(label, 12))}</text>""")
            }
            series.forEachIndexed { sIdx, s ->
                val color = s.colorHex ?: palette[sIdx % palette.size]
                val poly = categories.indices.joinToString(" ") { idx ->
                    val v = (s.values.getOrElse(idx) { 0.0 } / maxVal).coerceIn(0.0, 1.0)
                    val angle = -PI / 2.0 + 2.0 * PI * idx / categories.size
                    "${(cx + radius * v * cos(angle)).fmt()},${(cy + radius * v * sin(angle)).fmt()}"
                }
                append("""<polygon points="$poly" fill="$color" fill-opacity="0.22" stroke="$color" stroke-width="2"/>""")
            }
            if (series.size > 1) {
                appendLegend(series, palette, width, height - 12.0)
            }
            append("</svg>")
        }
    }

    private fun StringBuilder.appendLegend(
        series: List<ChartSeries>,
        palette: List<String>,
        totalWidth: Double,
        y: Double
    ) {
        val itemWidth = min(130.0, (totalWidth - 40.0) / series.size.coerceAtLeast(1))
        val startX = (totalWidth - itemWidth * series.size) / 2.0
        series.forEachIndexed { idx, s ->
            val x = startX + idx * itemWidth
            val color = s.colorHex ?: palette[idx % palette.size]
            append("""<rect x="${x.fmt()}" y="${(y - 9).fmt()}" width="10" height="10" rx="2" fill="$color"/>""")
            append("""<text x="${(x + 14).fmt()}" y="${y.fmt()}" font-size="10.5" fill="currentColor" fill-opacity="0.85">${escapeHtml(truncateLabel(s.name, 14))}</text>""")
        }
    }

    private fun niceAxisBounds(rawMin: Double, rawMax: Double): Triple<Double, Double, Double> {
        val span = (rawMax - rawMin).let { if (it <= 1e-9) 1.0 else it }
        val roughStep = span / 5.0
        val mag = 10.0.pow(floor(log10(roughStep)))
        val norm = roughStep / mag
        val niceStep = when {
            norm <= 1.0 -> 1.0 * mag
            norm <= 2.0 -> 2.0 * mag
            norm <= 5.0 -> 5.0 * mag
            else -> 10.0 * mag
        }
        val niceMin = floor(rawMin / niceStep) * niceStep
        val niceMax = ceil(rawMax / niceStep) * niceStep
        return Triple(niceMin, max(niceMax, niceMin + niceStep), niceStep)
    }

    private fun formatNum(value: Double): String {
        if (abs(value - value.toLong().toDouble()) < 1e-6) {
            return value.toLong().toString()
        }
        return String.format(Locale.US, "%.1f", value)
    }

    private fun truncateLabel(text: String, maxChars: Int): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        return if (clean.length > maxChars) clean.take(maxChars - 1) + "…" else clean
    }

    private fun Double.fmt(): String = String.format(Locale.US, "%.1f", this)

    private fun parseXmlSecurely(bytes: ByteArray): Document? {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun findFirstByLocalName(root: Element, localName: String): Element? {
        val queue = ArrayDeque<Element>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val children = current.childNodes
            for (i in 0 until children.length) {
                val n = children.item(i)
                if (n.nodeType == Node.ELEMENT_NODE) {
                    val el = n as Element
                    if (localNameOf(el) == localName) return el
                    queue.add(el)
                }
            }
        }
        return null
    }

    private fun findDirectOrNestedByLocalName(root: Element, localName: String): List<Element> {
        val result = mutableListOf<Element>()
        fun walk(el: Element) {
            val children = el.childNodes
            for (i in 0 until children.length) {
                val n = children.item(i)
                if (n.nodeType == Node.ELEMENT_NODE) {
                    val child = n as Element
                    if (localNameOf(child) == localName) {
                        result.add(child)
                    } else {
                        walk(child)
                    }
                }
            }
        }
        walk(root)
        return result
    }

    private fun collectTextByLocalName(root: Element, localName: String, out: MutableList<String>) {
        val children = root.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val el = n as Element
                if (localNameOf(el) == localName) {
                    out.add(el.textContent.orEmpty())
                } else {
                    collectTextByLocalName(el, localName, out)
                }
            }
        }
    }

    private fun firstChildAttr(parent: Element, childLocalName: String, attrName: String): String? {
        val child = findFirstByLocalName(parent, childLocalName) ?: return null
        val direct = child.getAttribute(attrName)
        if (direct.isNotBlank()) return direct
        val attrs = child.attributes ?: return null
        for (i in 0 until attrs.length) {
            val item = attrs.item(i)
            val ln = item.localName ?: item.nodeName.substringAfter(':')
            if (ln == attrName && !item.nodeValue.isNullOrBlank()) {
                return item.nodeValue
            }
        }
        return null
    }

    private fun localNameOf(el: Element): String {
        return el.localName ?: el.tagName.substringAfter(':')
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun escapeXmlAttr(raw: String): String = escapeHtml(raw)
}
