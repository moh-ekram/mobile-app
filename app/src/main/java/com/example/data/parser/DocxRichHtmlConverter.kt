package com.example.data.parser

import com.example.data.model.BookPageEntity
import com.example.data.model.BookTocEntity
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * High-fidelity MS Word (.docx / OOXML) to Rich HTML + Plain Text + TOC converter.
 * Supports styles, theme colors, headings/titles, bold/italic/underline/strike/sub/sup/colors/highlights,
 * multi-level bullets & numbered lists, full tables (colspan/rowspan/borders/shading/nested tables),
 * embedded images, DrawingML/VML text boxes & callouts, native SVG charts, SmartArt diagrams,
 * OMML math equations, footnotes/endnotes, hyperlinks, and multi-column section layouts.
 */
object DocxRichHtmlConverter {

    private const val MAX_ZIP_ENTRIES = 800
    private const val MAX_ENTRY_BYTES = 20 * 1024 * 1024 // 20 MB per entry
    private const val MAX_TOTAL_BYTES = 65 * 1024 * 1024 // 65 MB total unzipped

    private val allowedImageExts = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg")

    internal data class RichBlock(
        val html: String,
        val plainText: String,
        val headingLevel: Int = 0,
        val headingTitle: String = "",
        val pageBreakBefore: Boolean = false,
        val pageBreakAfter: Boolean = false,
        val visualWeight: Int = 1,
        val sectionColumns: Int = 1,
        val referencedFootnotes: List<String> = emptyList()
    )

    private data class RelTarget(
        val type: String,
        val target: String,
        val isExternal: Boolean
    )

    internal data class NoteItem(
        val id: String,
        val html: String,
        val plainText: String
    )

    fun parseDocx(
        bookId: String,
        localFile: File,
        mediaOutputDir: File,
        fallbackTitle: String
    ): ParsedBookContent {
        val entries = readZipSafely(localFile)
        val docBytes = entries["word/document.xml"]
            ?: throw IllegalStateException("Invalid DOCX file: word/document.xml not found.")

        // Prepare clean per-book media directory
        if (mediaOutputDir.exists()) {
            mediaOutputDir.listFiles()?.forEach { runCatching { it.delete() } }
        } else {
            mediaOutputDir.mkdirs()
        }

        val mediaUrlByZipPath = extractMediaFiles(entries, mediaOutputDir)
        val (metaTitle, metaAuthor, metaSubject) = parseCoreMetadata(entries["docprops/core.xml"])
        val themeColors = DocxStyleSheet.parseThemeColors(entries["word/theme/theme1.xml"])
        val styleSheet = DocxStyleSheet.parse(entries["word/styles.xml"], themeColors)
        val numbering = DocxNumberingTracker(entries["word/numbering.xml"])
        val rels = parseRelationships(entries["word/_rels/document.xml.rels"])
        val footnotes = parseNotesXml(entries["word/footnotes.xml"], styleSheet, themeColors)
        val endnotes = parseNotesXml(entries["word/endnotes.xml"], styleSheet, themeColors)

        val ctx = ConversionContext(
            entries = entries,
            rels = rels,
            styleSheet = styleSheet,
            numbering = numbering,
            themeColors = themeColors,
            mediaUrlByZipPath = mediaUrlByZipPath,
            footnotes = footnotes,
            endnotes = endnotes
        )

        val doc = DocxXmlUtils.parseXmlSecurely(docBytes)
            ?: throw IllegalStateException("Could not parse word/document.xml.")
        val body = DocxXmlUtils.findFirstDescendant(doc.documentElement, "body")
            ?: throw IllegalStateException("Invalid DOCX structure: missing document body.")

        val blocks = mutableListOf<RichBlock>()
        collectBodyBlocks(body, ctx, blocks)

        // Apply section column counts backward from section break markers if present
        val paginated = paginateBlocks(
            bookId = bookId,
            blocks = blocks,
            footnotes = footnotes,
            endnotes = endnotes
        )

        val (pages, tocEntries) = paginated
        return ParsedBookContent(
            title = metaTitle.ifBlank { fallbackTitle },
            author = metaAuthor,
            subject = metaSubject,
            format = "DOCX",
            totalPages = pages.size,
            pages = pages,
            tocEntries = tocEntries
        )
    }

    private class ConversionContext(
        val entries: Map<String, ByteArray>,
        val rels: Map<String, RelTarget>,
        val styleSheet: DocxStyleSheet,
        val numbering: DocxNumberingTracker,
        val themeColors: Map<String, String>,
        val mediaUrlByZipPath: Map<String, String>,
        val footnotes: Map<String, NoteItem>,
        val endnotes: Map<String, NoteItem>
    ) {
        val baseFontPt: Float = styleSheet.defaultRunStyle.fontSizePt ?: 11f
        val chartCache = mutableMapOf<String, RenderedChartResult?>()
    }

    private fun readZipSafely(file: File): Map<String, ByteArray> {
        val result = HashMap<String, ByteArray>()
        var totalBytes = 0L
        var entryCount = 0
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entryCount < MAX_ZIP_ENTRIES) {
                entryCount++
                val rawName = entry.name.replace('\\', '/').trimStart('/')
                if (!entry.isDirectory && !rawName.contains("..")) {
                    val lower = rawName.lowercase(Locale.US)
                    val shouldRead = lower == "word/document.xml" ||
                        lower == "word/styles.xml" ||
                        lower == "word/numbering.xml" ||
                        lower == "word/footnotes.xml" ||
                        lower == "word/endnotes.xml" ||
                        lower == "word/theme/theme1.xml" ||
                        lower == "docprops/core.xml" ||
                        lower == "word/_rels/document.xml.rels" ||
                        lower.startsWith("word/charts/") ||
                        lower.startsWith("word/diagrams/") ||
                        lower.startsWith("word/media/")

                    if (shouldRead) {
                        val bytes = readBoundedEntry(zip, MAX_ENTRY_BYTES)
                        if (bytes != null && totalBytes + bytes.size <= MAX_TOTAL_BYTES) {
                            result[lower] = bytes
                            totalBytes += bytes.size
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return result
    }

    private fun readBoundedEntry(zip: ZipInputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zip.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun extractMediaFiles(
        entries: Map<String, ByteArray>,
        mediaOutputDir: File
    ): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val usedNames = mutableSetOf<String>()
        for ((zipPath, bytes) in entries) {
            if (!zipPath.startsWith("word/media/")) continue
            val ext = zipPath.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext !in allowedImageExts) continue

            var safeName = DocxXmlUtils.sanitizeMediaFileName(zipPath)
            var counter = 1
            while (!usedNames.add(safeName.lowercase(Locale.US))) {
                val base = safeName.substringBeforeLast('.')
                safeName = "${base}_${counter++}.$ext"
            }

            val outBytes = if (ext == "svg") sanitizeSvgBytes(bytes) else bytes
            val targetFile = File(mediaOutputDir, safeName)
            runCatching {
                targetFile.writeBytes(outBytes)
                map[zipPath] = "https://bookassets.local/media/$safeName"
            }
        }
        return map
    }

    private fun sanitizeSvgBytes(raw: ByteArray): ByteArray {
        var text = raw.toString(Charsets.UTF_8)
        text = text.replace(Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE), "")
        text = text.replace(Regex("""<foreignObject\b[^>]*>[\s\S]*?</foreignObject>""", RegexOption.IGNORE_CASE), "")
        text = text.replace(Regex("""\son[a-zA-Z]+\s*=\s*("[^"]*"|'[^']*')""", RegexOption.IGNORE_CASE), "")
        text = text.replace(Regex("""javascript\s*:""", RegexOption.IGNORE_CASE), "")
        return text.toByteArray(Charsets.UTF_8)
    }

    private fun parseCoreMetadata(coreBytes: ByteArray?): Triple<String, String, String> {
        val doc = DocxXmlUtils.parseXmlSecurely(coreBytes) ?: return Triple("", "", "")
        var title = ""
        var author = ""
        var subject = ""
        for (child in DocxXmlUtils.childElements(doc.documentElement)) {
            val txt = child.textContent?.trim().orEmpty()
            if (txt.isBlank()) continue
            when (DocxXmlUtils.localName(child)) {
                "title" -> if (title.isBlank()) title = txt
                "creator" -> if (author.isBlank()) author = txt
                "subject" -> if (subject.isBlank()) subject = txt
            }
        }
        return Triple(title, author, subject)
    }

    private fun parseRelationships(relsBytes: ByteArray?): Map<String, RelTarget> {
        val map = mutableMapOf<String, RelTarget>()
        val doc = DocxXmlUtils.parseXmlSecurely(relsBytes) ?: return map
        for (el in DocxXmlUtils.childElements(doc.documentElement)) {
            if (DocxXmlUtils.localName(el) != "Relationship") continue
            val id = DocxXmlUtils.attr(el, "Id") ?: continue
            val type = DocxXmlUtils.attr(el, "Type").orEmpty()
            val target = DocxXmlUtils.attr(el, "Target").orEmpty()
            val mode = DocxXmlUtils.attr(el, "TargetMode").orEmpty()
            map[id] = RelTarget(type, target, mode.equals("External", ignoreCase = true))
        }
        return map
    }

    private fun parseNotesXml(
        notesBytes: ByteArray?,
        styleSheet: DocxStyleSheet,
        themeColors: Map<String, String>
    ): Map<String, NoteItem> {
        val map = mutableMapOf<String, NoteItem>()
        val doc = DocxXmlUtils.parseXmlSecurely(notesBytes) ?: return map
        for (el in DocxXmlUtils.childElements(doc.documentElement)) {
            val ln = DocxXmlUtils.localName(el)
            if (ln != "footnote" && ln != "endnote") continue
            val id = DocxXmlUtils.attr(el, "id") ?: continue
            val type = DocxXmlUtils.attr(el, "type")
            if (type == "separator" || type == "continuationSeparator" || id.toIntOrNull()?.let { it <= 0 } == true) {
                continue
            }
            val textParts = mutableListOf<String>()
            val htmlParts = mutableListOf<String>()
            for (p in DocxXmlUtils.childElements(el)) {
                if (DocxXmlUtils.localName(p) != "p") continue
                val txt = extractSimpleParagraphText(p).trim()
                if (txt.isNotBlank()) {
                    textParts.add(txt)
                    htmlParts.add(DocxXmlUtils.htmlEscape(txt))
                }
            }
            if (textParts.isNotEmpty()) {
                map[id] = NoteItem(
                    id = id,
                    html = htmlParts.joinToString("<br/>"),
                    plainText = textParts.joinToString(" ")
                )
            }
        }
        return map
    }

    private fun extractSimpleParagraphText(p: Element): String {
        val sb = StringBuilder()
        fun walk(node: Node) {
            if (node.nodeType != Node.ELEMENT_NODE) return
            val el = node as Element
            when (DocxXmlUtils.localName(el)) {
                "t", "delText" -> if (DocxXmlUtils.localName(el) == "t") sb.append(el.textContent.orEmpty())
                "tab" -> sb.append(" ")
                "br", "cr" -> sb.append("\n")
                "del", "pPr", "rPr" -> return
                else -> {
                    val children = el.childNodes
                    for (i in 0 until children.length) walk(children.item(i))
                }
            }
        }
        walk(p)
        return sb.toString()
    }

    private fun collectBodyBlocks(
        container: Element,
        ctx: ConversionContext,
        out: MutableList<RichBlock>
    ) {
        var sectionStartIndex = out.size
        for (child in DocxXmlUtils.childElements(container)) {
            when (DocxXmlUtils.localName(child)) {
                "p" -> {
                    val sectPr = DocxXmlUtils.firstChild(DocxXmlUtils.firstChild(child, "pPr"), "sectPr")
                    val block = convertParagraph(child, ctx, inTableCell = false)
                    if (block != null) {
                        out.add(block)
                    }
                    if (sectPr != null) {
                        applySectionColumns(sectPr, out, sectionStartIndex)
                        val sectType = DocxXmlUtils.attr(DocxXmlUtils.firstChild(sectPr, "type"), "val")
                        if (!sectType.equals("continuous", ignoreCase = true) && out.isNotEmpty()) {
                            val last = out.removeAt(out.lastIndex)
                            out.add(last.copy(pageBreakAfter = true))
                        }
                        sectionStartIndex = out.size
                    }
                }
                "tbl" -> {
                    val tblBlock = convertTable(child, ctx)
                    if (tblBlock != null) out.add(tblBlock)
                }
                "sdt" -> {
                    val sdtContent = DocxXmlUtils.firstChild(child, "sdtContent")
                    if (sdtContent != null) {
                        collectBodyBlocks(sdtContent, ctx, out)
                    }
                }
                "oMathPara" -> {
                    val (mathHtml, mathText) = renderOmml(child)
                    if (mathHtml.isNotBlank()) {
                        out.add(
                            RichBlock(
                                html = """<div class="word-math-block">$mathHtml</div>""",
                                plainText = mathText,
                                visualWeight = 2
                            )
                        )
                    }
                }
                "sectPr" -> {
                    applySectionColumns(child, out, sectionStartIndex)
                    sectionStartIndex = out.size
                }
            }
        }
    }

    private fun applySectionColumns(sectPr: Element, blocks: MutableList<RichBlock>, startIdx: Int) {
        val colsEl = DocxXmlUtils.firstChild(sectPr, "cols") ?: return
        val colCount = DocxXmlUtils.attr(colsEl, "num")?.toIntOrNull()?.coerceIn(1, 3) ?: 1
        if (colCount > 1) {
            for (i in startIdx until blocks.size) {
                blocks[i] = blocks[i].copy(sectionColumns = colCount)
            }
        }
    }

    private fun convertParagraph(
        pEl: Element,
        ctx: ConversionContext,
        inTableCell: Boolean
    ): RichBlock? {
        val pPr = DocxXmlUtils.firstChild(pEl, "pPr")
        val styleId = DocxXmlUtils.attr(DocxXmlUtils.firstChild(pPr, "pStyle"), "val")
        val baseParaStyle = ctx.styleSheet.resolveParaStyle(styleId)
        val directParaStyle = DocxStyleSheet.parseParaProperties(pPr, ctx.themeColors)
        val effectivePara = baseParaStyle.mergeWith(directParaStyle)
        val inheritedRunStyle = effectivePara.runStyle

        var pageBreakBefore = effectivePara.pageBreakBefore == true
        var pageBreakAfter = false
        val referencedFootnotes = mutableListOf<String>()

        val innerHtml = StringBuilder()
        val innerText = StringBuilder()
        var hasVisualMedia = false
        var allRunsBold = true
        var hasAnyText = false

        fun processParagraphChild(el: Element) {
            when (DocxXmlUtils.localName(el)) {
                "pPr", "proofErr", "bookmarkEnd", "commentRangeStart", "commentRangeEnd", "del" -> return
                "bookmarkStart" -> {
                    val bmName = DocxXmlUtils.attr(el, "name")?.trim().orEmpty()
                    if (bmName.isNotBlank() && !bmName.startsWith("_")) {
                        innerHtml.append("""<span id="${DocxXmlUtils.htmlEscape(bmName)}"></span>""")
                    }
                }
                "r" -> {
                    val runRes = convertRun(el, ctx, inheritedRunStyle, referencedFootnotes)
                    if (runRes.pageBreakBefore) {
                        if (innerText.isEmpty() && !hasVisualMedia) pageBreakBefore = true else pageBreakAfter = true
                    }
                    if (runRes.pageBreakAfter) pageBreakAfter = true
                    if (runRes.hasMedia) hasVisualMedia = true
                    if (runRes.plainText.isNotBlank()) {
                        hasAnyText = true
                        if (!runRes.isBold) allRunsBold = false
                    }
                    innerHtml.append(runRes.html)
                    innerText.append(runRes.plainText)
                }
                "hyperlink" -> {
                    val rId = DocxXmlUtils.attr(el, "id")
                    val anchor = DocxXmlUtils.attr(el, "anchor")
                    val rawHref = when {
                        !rId.isNullOrBlank() -> ctx.rels[rId]?.target
                        !anchor.isNullOrBlank() -> "#$anchor"
                        else -> null
                    }
                    val safeHref = DocxXmlUtils.sanitizeExternalHref(rawHref)
                    val linkHtml = StringBuilder()
                    val linkText = StringBuilder()
                    for (sub in DocxXmlUtils.childElements(el)) {
                        if (DocxXmlUtils.localName(sub) == "r") {
                            val r = convertRun(sub, ctx, inheritedRunStyle, referencedFootnotes)
                            linkHtml.append(r.html)
                            linkText.append(r.plainText)
                            if (r.hasMedia) hasVisualMedia = true
                            if (r.plainText.isNotBlank()) {
                                hasAnyText = true
                                if (!r.isBold) allRunsBold = false
                            }
                        }
                    }
                    if (safeHref != null && linkHtml.isNotEmpty()) {
                        innerHtml.append("""<a class="word-link" href="${DocxXmlUtils.htmlEscape(safeHref)}">$linkHtml</a>""")
                    } else {
                        innerHtml.append(linkHtml)
                    }
                    innerText.append(linkText)
                }
                "ins", "smartTag", "sdt", "sdtContent", "fldSimple" -> {
                    val targetNode = if (DocxXmlUtils.localName(el) == "sdt") {
                        DocxXmlUtils.firstChild(el, "sdtContent") ?: el
                    } else el
                    for (sub in DocxXmlUtils.childElements(targetNode)) {
                        processParagraphChild(sub)
                    }
                }
                "oMath", "oMathPara" -> {
                    val (mathHtml, mathText) = renderOmml(el)
                    if (mathHtml.isNotBlank()) {
                        innerHtml.append("""<span class="word-math-inline">$mathHtml</span>""")
                        innerText.append(mathText)
                        hasAnyText = true
                        allRunsBold = false
                    }
                }
                "pict", "drawing", "AlternateContent" -> {
                    val mediaRes = renderDrawingOrAlternate(el, ctx)
                    if (mediaRes != null) {
                        innerHtml.append(mediaRes.html)
                        if (mediaRes.plainText.isNotBlank()) {
                            if (innerText.isNotEmpty()) innerText.append(' ')
                            innerText.append(mediaRes.plainText)
                        }
                        hasVisualMedia = true
                    }
                }
            }
        }

        for (child in DocxXmlUtils.childElements(pEl)) {
            processParagraphChild(child)
        }

        val plainClean = innerText.toString().trim()
        val hasBorders = effectivePara.borders != null &&
            (effectivePara.borders.bottom != null || effectivePara.borders.top != null)

        if (plainClean.isBlank() && !hasVisualMedia) {
            // Preserve horizontal divider paragraphs (bottom border with empty text)
            if (hasBorders && !inTableCell) {
                val bdr = effectivePara.borders?.bottom ?: effectivePara.borders?.top
                val hrCss = bdr?.toCss() ?: "1px solid var(--reader-border)"
                return RichBlock(
                    html = """<hr class="word-hr" style="border-top: $hrCss;"/>""",
                    plainText = "",
                    pageBreakBefore = pageBreakBefore,
                    pageBreakAfter = pageBreakAfter,
                    visualWeight = 1
                )
            }
            if (pageBreakBefore || pageBreakAfter) {
                return RichBlock(
                    html = "",
                    plainText = "",
                    pageBreakBefore = pageBreakBefore,
                    pageBreakAfter = pageBreakAfter,
                    visualWeight = 0
                )
            }
            return null
        }

        val listMarker = if (!inTableCell || effectivePara.numId != null) {
            ctx.numbering.nextMarker(effectivePara.numId, effectivePara.numIlvl)
        } else null

        val explicitHeading = effectivePara.headingLevel?.coerceIn(1, 6) ?: 0
        val isLargeFont = (effectivePara.runStyle.fontSizePt ?: ctx.baseFontPt) >= ctx.baseFontPt * 1.15f
        val isStandaloneBoldHeadline = !inTableCell && listMarker == null && allRunsBold && hasAnyText &&
            !hasVisualMedia && plainClean.length in 3..85 &&
            !plainClean.endsWith(".") && !plainClean.endsWith("।") &&
            (isLargeFont || (!plainClean.contains(". ") && plainClean.count { it == ' ' } <= 10))
        val inferredHeading = when {
            explicitHeading > 0 -> explicitHeading
            isStandaloneBoldHeadline -> 2
            else -> 0
        }

        val isHeadingBlock = inferredHeading in 1..6 && !inTableCell
        val css = buildParagraphStyleCss(effectivePara, listMarker, inTableCell, isHeadingBlock)
        val dirAttr = if (effectivePara.bidi == true) """ dir="rtl"""" else ""
        val isCallout = effectivePara.shadingFillHex != null || effectivePara.borders != null

        val rawInnerHtml = innerHtml.toString()
        val cleanedInnerHtml = if (isHeadingBlock || listMarker != null) {
            stripLeadingHtmlTabsAndSpaces(rawInnerHtml)
        } else {
            rawInnerHtml
        }

        val blockHtml = when {
            isHeadingBlock -> {
                val tag = "h$inferredHeading"
                val extraClass = buildString {
                    append("word-h$inferredHeading")
                    if (effectivePara.styleName.equals("title", true) || effectivePara.styleId.equals("title", true)) {
                        append(" word-doc-title")
                    } else if (effectivePara.styleName.equals("subtitle", true) || effectivePara.styleId.equals("subtitle", true)) {
                        append(" word-doc-subtitle")
                    }
                    if (isCallout) append(" word-box")
                }
                val markerPrefix = if (listMarker != null && !plainClean.startsWith(listMarker.markerText)) {
                    "${DocxXmlUtils.htmlEscape(listMarker.markerText)} "
                } else ""
                """<$tag class="$extraClass"$dirAttr style="$css">$markerPrefix$cleanedInnerHtml</$tag>"""
            }
            listMarker != null -> {
                val indentLeft = max(listMarker.indentPt, effectivePara.indentLeftPt ?: 0f)
                val padLeftCss = String.format(Locale.US, "padding-left: %.1fpt;", indentLeft.coerceIn(14f, 110f))
                val extraClass = if (listMarker.isBullet) "word-li word-bullet" else "word-li word-ordered"
                """<div class="$extraClass"$dirAttr style="$padLeftCss $css"><span class="word-li-marker">${DocxXmlUtils.htmlEscape(listMarker.markerText)}</span><span class="word-li-body">$cleanedInnerHtml</span></div>"""
            }
            else -> {
                val cls = buildString {
                    append(if (inTableCell) "word-cell-p" else "word-p")
                    if (isCallout) append(" word-box")
                }
                """<p class="$cls"$dirAttr style="$css">$cleanedInnerHtml</p>"""
            }
        }

        val finalPlain = if (listMarker != null && !plainClean.startsWith(listMarker.markerText)) {
            "${listMarker.markerText} $plainClean"
        } else {
            plainClean
        }

        val weight = max(1, countWords(finalPlain) + if (hasVisualMedia) 60 else 0)
        return RichBlock(
            html = blockHtml,
            plainText = finalPlain,
            headingLevel = if (inferredHeading in 1..3 && !inTableCell) inferredHeading else 0,
            headingTitle = if (inferredHeading in 1..3 && !inTableCell) plainClean.take(140) else "",
            pageBreakBefore = pageBreakBefore,
            pageBreakAfter = pageBreakAfter,
            visualWeight = weight,
            referencedFootnotes = referencedFootnotes
        )
    }

    private fun stripLeadingHtmlTabsAndSpaces(rawHtml: String): String {
        var s = rawHtml
        val leadingTabRegex = Regex("""^(?:\s|&nbsp;|&#160;|<span class="word-tab">.*?</span>|<br\s*/?>)+""", RegexOption.IGNORE_CASE)
        s = s.replaceFirst(leadingTabRegex, "")
        // Also clean leading spaces/nbsp right inside an opening inline tag like <strong>&nbsp; Title</strong>
        val innerLeadRegex = Regex("""^((?:<(?:strong|b|em|i|span|u|font)\b[^>]*>)+)(?:\s|&nbsp;|&#160;)+""", RegexOption.IGNORE_CASE)
        s = s.replaceFirst(innerLeadRegex, "$1")
        return s
    }

    private fun buildParagraphStyleCss(
        style: DocxParaStyle,
        listMarker: ListMarkerInfo?,
        inTableCell: Boolean,
        isHeading: Boolean = false
    ): String {
        val sb = StringBuilder()
        style.align?.let { sb.append("text-align:$it;") }
        if (listMarker == null && !isHeading) {
            style.indentLeftPt?.takeIf { it > 0.5f }?.let {
                sb.append(String.format(Locale.US, "margin-left:%.1fpt;", it.coerceAtMost(90f)))
            }
            style.indentRightPt?.takeIf { it > 0.5f }?.let {
                sb.append(String.format(Locale.US, "margin-right:%.1fpt;", it.coerceAtMost(72f)))
            }
            style.firstLinePt?.takeIf { it > 0.5f }?.let {
                sb.append(String.format(Locale.US, "text-indent:%.1fpt;", it.coerceAtMost(48f)))
            }
        }
        if (!inTableCell) {
            style.spaceBeforePt?.takeIf { it > 0.5f }?.let {
                sb.append(String.format(Locale.US, "margin-top:%.1fpt;", it.coerceAtMost(32f)))
            }
            style.spaceAfterPt?.takeIf { it > 0.5f }?.let {
                sb.append(String.format(Locale.US, "margin-bottom:%.1fpt;", it.coerceAtMost(28f)))
            }
        }
        style.shadingFillHex?.let { fill ->
            if (!DocxXmlUtils.isVeryLightBgColor(fill)) {
                sb.append("background-color:$fill;padding:8px 12px;border-radius:6px;")
            } else {
                sb.append("background-color:var(--reader-subtle);padding:8px 12px;border-radius:6px;")
            }
        }
        style.borders?.let { b ->
            var hasAny = false
            b.top?.takeIf { it.style != "none" }?.let { sb.append("border-top:${it.toCss()};"); hasAny = true }
            b.bottom?.takeIf { it.style != "none" }?.let { sb.append("border-bottom:${it.toCss()};"); hasAny = true }
            b.left?.takeIf { it.style != "none" }?.let { sb.append("border-left:${it.toCss()};"); hasAny = true }
            b.right?.takeIf { it.style != "none" }?.let { sb.append("border-right:${it.toCss()};"); hasAny = true }
            if (hasAny && style.shadingFillHex == null) {
                sb.append("padding:6px 10px;")
            }
        }
        return sb.toString()
    }

    private data class RunRenderResult(
        val html: String,
        val plainText: String,
        val isBold: Boolean,
        val hasMedia: Boolean,
        val pageBreakBefore: Boolean,
        val pageBreakAfter: Boolean
    )

    private fun convertRun(
        rEl: Element,
        ctx: ConversionContext,
        inheritedStyle: DocxRunStyle,
        referencedFootnotes: MutableList<String>
    ): RunRenderResult {
        val rPr = DocxXmlUtils.firstChild(rEl, "rPr")
        val charStyleId = DocxXmlUtils.attr(DocxXmlUtils.firstChild(rPr, "rStyle"), "val")
        val charStyle = ctx.styleSheet.resolveCharStyle(charStyleId)
        val directRun = DocxStyleSheet.parseRunProperties(rPr, ctx.themeColors)
        val effective = inheritedStyle.mergeWith(charStyle).mergeWith(directRun)

        val htmlOut = StringBuilder()
        val textOut = StringBuilder()
        var hasMedia = false
        var brBefore = false
        var brAfter = false

        val textChunk = StringBuilder()

        fun flushTextChunk() {
            if (textChunk.isEmpty()) return
            val raw = textChunk.toString()
            textChunk.setLength(0)
            textOut.append(raw)
            htmlOut.append(wrapStyledText(raw, effective, ctx.baseFontPt))
        }

        for (child in DocxXmlUtils.childElements(rEl)) {
            when (DocxXmlUtils.localName(child)) {
                "rPr", "fldChar", "instrText", "delInstrText", "delText" -> continue
                "t" -> textChunk.append(child.textContent.orEmpty())
                "tab" -> {
                    flushTextChunk()
                    htmlOut.append("""<span class="word-tab">&emsp;</span>""")
                    textOut.append("    ")
                }
                "noBreakHyphen" -> textChunk.append("\u2011")
                "softHyphen" -> textChunk.append("\u00AD")
                "sym" -> {
                    val charHex = DocxXmlUtils.attr(child, "char")
                    val code = charHex?.toIntOrNull(16)
                    if (code != null && code in 0x20..0xFFFF && code !in 0xF000..0xF8FF) {
                        textChunk.append(code.toChar())
                    } else {
                        textChunk.append("•")
                    }
                }
                "br" -> {
                    val brType = DocxXmlUtils.attr(child, "type")?.lowercase(Locale.US)
                    if (brType == "page") {
                        flushTextChunk()
                        if (textOut.isEmpty() && !hasMedia) brBefore = true else brAfter = true
                    } else {
                        flushTextChunk()
                        htmlOut.append("<br/>")
                        textOut.append('\n')
                    }
                }
                "cr" -> {
                    flushTextChunk()
                    htmlOut.append("<br/>")
                    textOut.append('\n')
                }
                "lastRenderedPageBreak" -> {
                    flushTextChunk()
                    if (textOut.isEmpty() && !hasMedia) brBefore = true else brAfter = true
                }
                "footnoteReference" -> {
                    flushTextChunk()
                    val fnId = DocxXmlUtils.attr(child, "id")?.trim().orEmpty()
                    if (fnId.isNotBlank() && ctx.footnotes.containsKey(fnId)) {
                        referencedFootnotes.add("fn:$fnId")
                        htmlOut.append("""<sup class="word-fn-ref">[${DocxXmlUtils.htmlEscape(fnId)}]</sup>""")
                        textOut.append("[$fnId]")
                    }
                }
                "endnoteReference" -> {
                    flushTextChunk()
                    val enId = DocxXmlUtils.attr(child, "id")?.trim().orEmpty()
                    if (enId.isNotBlank() && ctx.endnotes.containsKey(enId)) {
                        referencedFootnotes.add("en:$enId")
                        htmlOut.append("""<sup class="word-fn-ref">[${DocxXmlUtils.htmlEscape(enId)}]</sup>""")
                        textOut.append("[$enId]")
                    }
                }
                "drawing", "pict", "AlternateContent" -> {
                    flushTextChunk()
                    val mediaRes = renderDrawingOrAlternate(child, ctx)
                    if (mediaRes != null) {
                        htmlOut.append(mediaRes.html)
                        if (mediaRes.plainText.isNotBlank()) {
                            if (textOut.isNotEmpty()) textOut.append(' ')
                            textOut.append(mediaRes.plainText)
                        }
                        hasMedia = true
                    }
                }
            }
        }
        flushTextChunk()

        return RunRenderResult(
            html = htmlOut.toString(),
            plainText = textOut.toString(),
            isBold = effective.bold == true,
            hasMedia = hasMedia,
            pageBreakBefore = brBefore,
            pageBreakAfter = brAfter
        )
    }

    private fun wrapStyledText(raw: String, style: DocxRunStyle, baseFontPt: Float): String {
        var content = DocxXmlUtils.htmlEscape(raw)
        if (style.bold == true) content = "<strong>$content</strong>"
        if (style.italic == true) content = "<em>$content</em>"
        if (style.vertAlign == "superscript") content = "<sup>$content</sup>"
        if (style.vertAlign == "subscript") content = "<sub>$content</sub>"

        val css = StringBuilder()
        val classes = mutableListOf<String>()

        if (style.underline != null && style.underline != "none") {
            val decLine = if (style.strike == true || style.dstrike == true) "underline line-through" else "underline"
            css.append("text-decoration-line:$decLine;")
            if (style.underline != "single") css.append("text-decoration-style:${style.underline};")
            style.underlineColorHex?.let { css.append("text-decoration-color:$it;") }
        } else if (style.strike == true || style.dstrike == true) {
            css.append("text-decoration:line-through;")
        }

        style.fontSizePt?.let { sz ->
            val ratio = (sz / baseFontPt.coerceAtLeast(8f)).coerceIn(0.72f, 2.35f)
            if (kotlin.math.abs(ratio - 1f) > 0.08f) {
                css.append(String.format(Locale.US, "font-size:%.2fem;", ratio))
            }
        }

        style.colorHex?.let { hex ->
            if (DocxXmlUtils.isDarkTextColor(hex)) {
                // Dark text adapts to Night theme automatically via CSS class
                classes.add("word-dark-ink")
            } else {
                css.append("color:$hex;")
            }
        }

        val bgHex = style.highlightHex ?: style.shadingFillHex
        if (bgHex != null && !DocxXmlUtils.isVeryLightBgColor(bgHex)) {
            css.append("background-color:$bgHex;padding:0 2px;border-radius:3px;")
            if (DocxXmlUtils.isDarkTextColor(bgHex) && style.colorHex == null) {
                css.append("color:#FFFFFF;")
            } else if (!DocxXmlUtils.isDarkTextColor(bgHex) && style.colorHex == null) {
                classes.add("word-on-light-hl")
            }
        }

        style.fontFamily?.lowercase(Locale.US)?.let { fam ->
            if (fam.contains("courier") || fam.contains("consolas") || fam.contains("mono") || fam.contains("fira code")) {
                classes.add("word-code")
            }
        }

        if (style.allCaps == true) css.append("text-transform:uppercase;")
        if (style.smallCaps == true) css.append("font-variant:small-caps;")
        style.letterSpacingPt?.takeIf { kotlin.math.abs(it) > 0.2f }?.let {
            css.append(String.format(Locale.US, "letter-spacing:%.1fpt;", it))
        }

        return if (css.isNotEmpty() || classes.isNotEmpty()) {
            val clsAttr = if (classes.isNotEmpty()) """ class="${classes.joinToString(" ")}"""" else ""
            val styleAttr = if (css.isNotEmpty()) """ style="$css"""" else ""
            "<span$clsAttr$styleAttr>$content</span>"
        } else {
            content
        }
    }

    private data class MediaRenderResult(
        val html: String,
        val plainText: String = ""
    )

    private fun renderDrawingOrAlternate(el: Element, ctx: ConversionContext): MediaRenderResult? {
        val ln = DocxXmlUtils.localName(el)
        if (ln == "AlternateContent") {
            // Prefer mc:Choice if it yields renderable content (chart, image, textbox, SmartArt); else mc:Fallback
            val choice = DocxXmlUtils.firstChild(el, "Choice")
            val choiceRes = choice?.let { renderDrawingOrAlternate(it, ctx) }
            if (choiceRes != null) return choiceRes
            val fallback = DocxXmlUtils.firstChild(el, "Fallback")
            return fallback?.let { renderDrawingOrAlternate(it, ctx) }
        }

        // 1. Embedded Chart (c:chart r:id="...")
        val chartRef = DocxXmlUtils.findFirstDescendant(el, "chart")
        if (chartRef != null) {
            val rId = DocxXmlUtils.attr(chartRef, "id")
            val rel = rId?.let { ctx.rels[it] }
            if (rel != null) {
                val zipPath = resolveWordZipPath(rel.target)
                val rendered = ctx.chartCache.getOrPut(zipPath) {
                    val bytes = ctx.entries[zipPath]
                    if (bytes != null) DocxChartSvgRenderer.renderChartXml(bytes, ctx.themeColors) else null
                }
                if (rendered != null) {
                    return MediaRenderResult(rendered.html, rendered.plainTextSummary)
                }
            }
        }

        // 2. SmartArt Diagram (dgm:relIds r:dm="...")
        val dgmRelIds = DocxXmlUtils.findFirstDescendant(el, "relIds")
        if (dgmRelIds != null) {
            val dmId = DocxXmlUtils.attr(dgmRelIds, "dm")
            val rel = dmId?.let { ctx.rels[it] }
            if (rel != null) {
                val zipPath = resolveWordZipPath(rel.target)
                val diagramBytes = ctx.entries[zipPath]
                val smartArt = renderSmartArtDiagram(diagramBytes)
                if (smartArt != null) return smartArt
            }
        }

        // 3. Text Box / Callout Shape (w:txbxContent)
        val txbxContent = DocxXmlUtils.findFirstDescendant(el, "txbxContent")
        if (txbxContent != null) {
            val innerBlocks = mutableListOf<RichBlock>()
            collectBodyBlocks(txbxContent, ctx, innerBlocks)
            if (innerBlocks.isNotEmpty()) {
                val boxFill = extractShapeFillColor(el, ctx.themeColors)
                val boxBorder = extractShapeLineColor(el, ctx.themeColors)
                val boxStyle = buildString {
                    if (boxFill != null && !DocxXmlUtils.isVeryLightBgColor(boxFill)) {
                        append("background-color:$boxFill;")
                    }
                    if (boxBorder != null) {
                        append("border-color:$boxBorder;")
                    }
                }
                val combinedHtml = innerBlocks.joinToString("\n") { it.html }
                val combinedText = innerBlocks.map { it.plainText }.filter { it.isNotBlank() }.joinToString("\n")
                val styleAttr = if (boxStyle.isNotEmpty()) """ style="$boxStyle"""" else ""
                return MediaRenderResult(
                    html = """<div class="word-textbox"$styleAttr>$combinedHtml</div>""",
                    plainText = combinedText
                )
            }
        }

        // 4. Embedded Image: DrawingML (a:blip r:embed) or Legacy VML (v:imagedata r:id)
        val blip = DocxXmlUtils.findFirstDescendant(el, "blip")
        val imageData = if (blip == null) DocxXmlUtils.findFirstDescendant(el, "imagedata") else null
        val rId = DocxXmlUtils.attr(blip, "embed")
            ?: DocxXmlUtils.attr(blip, "link")
            ?: DocxXmlUtils.attr(imageData, "id")
            ?: DocxXmlUtils.attr(imageData, "relid")
        if (!rId.isNullOrBlank()) {
            val rel = ctx.rels[rId]
            if (rel != null && !rel.isExternal) {
                val zipPath = resolveWordZipPath(rel.target)
                val mediaUrl = ctx.mediaUrlByZipPath[zipPath]
                if (mediaUrl != null) {
                    val extent = DocxXmlUtils.findFirstDescendant(el, "extent")
                    val cx = DocxXmlUtils.attr(extent, "cx")?.toLongOrNull()
                    val cy = DocxXmlUtils.attr(extent, "cy")?.toLongOrNull()
                    val widthPx = cx?.let { DocxXmlUtils.emuToPx(it) }?.takeIf { it in 24..2400 }
                    val docPr = DocxXmlUtils.findFirstDescendant(el, "docPr")
                    val altText = (DocxXmlUtils.attr(docPr, "descr")
                        ?: DocxXmlUtils.attr(docPr, "title")
                        ?: DocxXmlUtils.attr(docPr, "name")
                        ?: "Document image").trim()

                    val dimStyle = buildString {
                        if (widthPx != null) append("width:${widthPx}px;max-width:100%;height:auto;")
                        else append("max-width:100%;height:auto;")
                    }
                    val html = """<figure class="word-figure"><img class="word-img" src="${DocxXmlUtils.htmlEscape(mediaUrl)}" alt="${DocxXmlUtils.htmlEscape(altText)}" style="$dimStyle"/></figure>"""
                    return MediaRenderResult(html = html, plainText = "")
                }
            }
        }
        return null
    }

    private fun extractShapeFillColor(el: Element, themeColors: Map<String, String>): String? {
        val spPr = DocxXmlUtils.findFirstDescendant(el, "spPr") ?: return null
        val solidFill = DocxXmlUtils.firstChild(spPr, "solidFill") ?: return null
        val srgb = DocxXmlUtils.firstChild(solidFill, "srgbClr")
        DocxXmlUtils.normalizeHexColor(DocxXmlUtils.attr(srgb, "val"))?.let { return it }
        val scheme = DocxXmlUtils.firstChild(solidFill, "schemeClr")
        val schemeVal = DocxXmlUtils.attr(scheme, "val")
        return schemeVal?.let { themeColors[it] ?: themeColors[it.lowercase(Locale.US)] }
    }

    private fun extractShapeLineColor(el: Element, themeColors: Map<String, String>): String? {
        val spPr = DocxXmlUtils.findFirstDescendant(el, "spPr") ?: return null
        val ln = DocxXmlUtils.firstChild(spPr, "ln") ?: return null
        val solidFill = DocxXmlUtils.firstChild(ln, "solidFill") ?: return null
        val srgb = DocxXmlUtils.firstChild(solidFill, "srgbClr")
        DocxXmlUtils.normalizeHexColor(DocxXmlUtils.attr(srgb, "val"))?.let { return it }
        val scheme = DocxXmlUtils.firstChild(solidFill, "schemeClr")
        val schemeVal = DocxXmlUtils.attr(scheme, "val")
        return schemeVal?.let { themeColors[it] ?: themeColors[it.lowercase(Locale.US)] }
    }

    private fun renderSmartArtDiagram(diagramBytes: ByteArray?): MediaRenderResult? {
        val doc = DocxXmlUtils.parseXmlSecurely(diagramBytes) ?: return null
        val items = mutableListOf<String>()
        val pts = DocxXmlUtils.findFirstDescendant(doc.documentElement, "ptLst") ?: doc.documentElement
        for (pt in DocxXmlUtils.childElements(pts)) {
            if (DocxXmlUtils.localName(pt) != "pt") continue
            val texts = mutableListOf<String>()
            fun collectT(n: Node) {
                if (n.nodeType != Node.ELEMENT_NODE) return
                val e = n as Element
                if (DocxXmlUtils.localName(e) == "t") {
                    val t = e.textContent?.trim().orEmpty()
                    if (t.isNotBlank()) texts.add(t)
                } else {
                    val ch = e.childNodes
                    for (i in 0 until ch.length) collectT(ch.item(i))
                }
            }
            collectT(pt)
            val joined = texts.joinToString(" ").trim()
            if (joined.isNotBlank()) items.add(joined)
        }
        if (items.isEmpty()) return null
        val html = buildString {
            append("""<div class="word-smartart">""")
            items.forEachIndexed { idx, label ->
                append("""<div class="word-smartart-node">${DocxXmlUtils.htmlEscape(label)}</div>""")
                if (idx < items.lastIndex) {
                    append("""<div class="word-smartart-arrow">↓</div>""")
                }
            }
            append("</div>")
        }
        return MediaRenderResult(html = html, plainText = items.joinToString(" → "))
    }

    private fun convertTable(tblEl: Element, ctx: ConversionContext): RichBlock? {
        val tblPr = DocxXmlUtils.firstChild(tblEl, "tblPr")
        val tblStyleId = DocxXmlUtils.attr(DocxXmlUtils.firstChild(tblPr, "tblStyle"), "val")
        val tblStyle = ctx.styleSheet.resolveTableStyle(tblStyleId)
        val directBorders = DocxStyleSheet.parseBorders(DocxXmlUtils.firstChild(tblPr, "tblBorders"), ctx.themeColors)
        val effectiveBorders = tblStyle?.borders?.mergeWith(directBorders) ?: directBorders
        val tblLook = DocxXmlUtils.firstChild(tblPr, "tblLook")
        val useFirstRowStyle = DocxXmlUtils.attr(tblLook, "firstRow") != "0"
        val useHBand = DocxXmlUtils.attr(tblLook, "noHBand") != "1"
        val tblCellMar = DocxXmlUtils.firstChild(tblPr, "tblCellMar")

        val tblAlign = DocxXmlUtils.attr(DocxXmlUtils.firstChild(tblPr, "jc"), "val")?.lowercase(Locale.US)
        val tblAlignCss = when (tblAlign) {
            "center" -> "margin-left:auto;margin-right:auto;"
            "right", "end" -> "margin-left:auto;margin-right:0;"
            else -> ""
        }

        // Column widths from w:tblGrid
        val tblGrid = DocxXmlUtils.firstChild(tblEl, "tblGrid")
        val colWidthsTwips = DocxXmlUtils.childElements(tblGrid)
            .filter { DocxXmlUtils.localName(it) == "gridCol" }
            .mapNotNull { DocxXmlUtils.attr(it, "w")?.toIntOrNull() }
        val totalGridTwips = colWidthsTwips.sum().coerceAtLeast(1)

        // First pass: build cell matrix to resolve vertical merges (rowspan)
        data class ParsedCell(
            val tcEl: Element,
            val colIndex: Int,
            val colSpan: Int,
            val vMergeState: String?, // "restart", "continue", null
            var rowSpan: Int = 1,
            var skip: Boolean = false
        )
        data class ParsedRow(
            val isHeader: Boolean,
            val cells: MutableList<ParsedCell>
        )

        val rawRows = DocxXmlUtils.childElements(tblEl).filter { DocxXmlUtils.localName(it) == "tr" }
        if (rawRows.isEmpty()) return null

        val parsedRows = mutableListOf<ParsedRow>()
        for (trEl in rawRows) {
            val trPr = DocxXmlUtils.firstChild(trEl, "trPr")
            val isHeader = DocxXmlUtils.firstChild(trPr, "tblHeader") != null
            val rowCells = mutableListOf<ParsedCell>()
            var colCursor = 0
            for (tcEl in DocxXmlUtils.childElements(trEl)) {
                if (DocxXmlUtils.localName(tcEl) != "tc") continue
                val tcPr = DocxXmlUtils.firstChild(tcEl, "tcPr")
                val gridSpan = DocxXmlUtils.attr(DocxXmlUtils.firstChild(tcPr, "gridSpan"), "val")
                    ?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val vMergeEl = DocxXmlUtils.firstChild(tcPr, "vMerge")
                val vMergeState = when {
                    vMergeEl == null -> null
                    DocxXmlUtils.attr(vMergeEl, "val").equals("restart", ignoreCase = true) -> "restart"
                    else -> "continue"
                }
                rowCells.add(ParsedCell(tcEl, colCursor, gridSpan, vMergeState))
                colCursor += gridSpan
            }
            if (rowCells.isNotEmpty()) {
                parsedRows.add(ParsedRow(isHeader, rowCells))
            }
        }
        if (parsedRows.isEmpty()) return null

        // Resolve vertical merges (rowspan)
        val activeRestartByCol = mutableMapOf<Int, ParsedCell>()
        for (row in parsedRows) {
            val presentCols = mutableSetOf<Int>()
            for (cell in row.cells) {
                presentCols.add(cell.colIndex)
                when (cell.vMergeState) {
                    "restart" -> activeRestartByCol[cell.colIndex] = cell
                    "continue" -> {
                        val starter = activeRestartByCol[cell.colIndex]
                        if (starter != null) {
                            starter.rowSpan += 1
                            cell.skip = true
                        }
                    }
                    else -> activeRestartByCol.remove(cell.colIndex)
                }
            }
        }

        // Check if table is explicitly borderless (used purely for side-by-side layout)
        val isBorderlessLayout = effectiveBorders != null &&
            effectiveBorders.top?.style == "none" &&
            effectiveBorders.bottom?.style == "none" &&
            effectiveBorders.left?.style == "none" &&
            effectiveBorders.right?.style == "none" &&
            effectiveBorders.insideH?.style == "none" &&
            effectiveBorders.insideV?.style == "none"

        val defaultPadV = (DocxStyleSheet.parseMarginPt(tblCellMar, "top") ?: tblStyle?.cellPadTopPt ?: 5f).coerceIn(3f, 14f)
        val defaultPadH = (DocxStyleSheet.parseMarginPt(tblCellMar, "left") ?: tblStyle?.cellPadLeftPt ?: 7f).coerceIn(4f, 16f)

        val tableClass = if (isBorderlessLayout) "word-table word-table-layout" else "word-table"
        val html = StringBuilder()
        val plainRows = mutableListOf<String>()

        html.append("""<div class="word-table-wrap"><table class="$tableClass" style="$tblAlignCss">""")
        if (colWidthsTwips.isNotEmpty()) {
            html.append("<colgroup>")
            for (w in colWidthsTwips) {
                val pct = (w * 100.0 / totalGridTwips).coerceIn(4.0, 96.0)
                html.append(String.format(Locale.US, """<col style="width:%.1f%%;"/>""", pct))
            }
            html.append("</colgroup>")
        }

        val headerRowCount = parsedRows.takeWhile { it.isHeader }.size
        var inThead = false
        var inTbody = false

        parsedRows.forEachIndexed { rowIdx, row ->
            if (rowIdx == 0 && headerRowCount > 0) {
                html.append("<thead>")
                inThead = true
            } else if (rowIdx == headerRowCount) {
                if (inThead) {
                    html.append("</thead>")
                    inThead = false
                }
                html.append("<tbody>")
                inTbody = true
            }

            html.append("<tr>")
            val rowPlainCells = mutableListOf<String>()
            val isFirstRow = rowIdx == 0
            val isBandedRow = !isFirstRow && useHBand && (rowIdx % 2 == 1)

            for (cell in row.cells) {
                if (cell.skip) continue
                val tcPr = DocxXmlUtils.firstChild(cell.tcEl, "tcPr")
                val cellShd = DocxXmlUtils.resolveShadingFill(DocxXmlUtils.firstChild(tcPr, "shd"), ctx.themeColors)
                val cellBorders = DocxStyleSheet.parseBorders(DocxXmlUtils.firstChild(tcPr, "tcBorders"), ctx.themeColors)
                val vAlign = when (DocxXmlUtils.attr(DocxXmlUtils.firstChild(tcPr, "vAlign"), "val")?.lowercase(Locale.US)) {
                    "center" -> "middle"
                    "bottom" -> "bottom"
                    else -> "top"
                }

                val effectiveBg = cellShd
                    ?: (if (isFirstRow && useFirstRowStyle) tblStyle?.firstRowShadingHex else null)
                    ?: (if (isBandedRow) tblStyle?.band1HorzShadingHex else null)
                    ?: tblStyle?.cellShadingHex

                val cellCss = StringBuilder()
                cellCss.append(String.format(Locale.US, "vertical-align:%s;padding:%.1fpt %.1fpt;", vAlign, defaultPadV, defaultPadH))
                if (effectiveBg != null && !DocxXmlUtils.isVeryLightBgColor(effectiveBg)) {
                    cellCss.append("background-color:$effectiveBg;")
                    if (DocxXmlUtils.isDarkTextColor(effectiveBg)) {
                        cellCss.append("color:#FFFFFF;")
                    } else {
                        cellCss.append("color:#1E293B;")
                    }
                }
                if (isFirstRow && useFirstRowStyle && tblStyle?.firstRowBold == true) {
                    cellCss.append("font-weight:600;")
                }

                // Borders (cell override -> table borders -> subtle default border unless layout table)
                val bTop = cellBorders?.top ?: if (rowIdx == 0) effectiveBorders?.top else effectiveBorders?.insideH
                val bBottom = cellBorders?.bottom ?: if (rowIdx == parsedRows.lastIndex) effectiveBorders?.bottom else effectiveBorders?.insideH
                val bLeft = cellBorders?.left ?: if (cell.colIndex == 0) effectiveBorders?.left else effectiveBorders?.insideV
                val bRight = cellBorders?.right ?: effectiveBorders?.insideV

                bTop?.let { cellCss.append("border-top:${it.toCss()};") }
                bBottom?.let { cellCss.append("border-bottom:${it.toCss()};") }
                bLeft?.let { cellCss.append("border-left:${it.toCss()};") }
                bRight?.let { cellCss.append("border-right:${it.toCss()};") }

                val tag = if (inThead || (isFirstRow && headerRowCount == 0 && tblStyle?.firstRowShadingHex != null)) "th" else "td"
                val spanAttrs = buildString {
                    if (cell.colSpan > 1) append(""" colspan="${cell.colSpan}"""")
                    if (cell.rowSpan > 1) append(""" rowspan="${cell.rowSpan}"""")
                }

                // Render rich cell contents (paragraphs, nested tables, lists, images)
                val cellHtml = StringBuilder()
                val cellTexts = mutableListOf<String>()
                for (sub in DocxXmlUtils.childElements(cell.tcEl)) {
                    when (DocxXmlUtils.localName(sub)) {
                        "p" -> {
                            val pb = convertParagraph(sub, ctx, inTableCell = true)
                            if (pb != null) {
                                cellHtml.append(pb.html)
                                if (pb.plainText.isNotBlank()) cellTexts.add(pb.plainText)
                            }
                        }
                        "tbl" -> {
                            val nested = convertTable(sub, ctx)
                            if (nested != null) {
                                cellHtml.append(nested.html)
                                if (nested.plainText.isNotBlank()) cellTexts.add(nested.plainText)
                            }
                        }
                        "sdt" -> {
                            val sdtContent = DocxXmlUtils.firstChild(sub, "sdtContent")
                            if (sdtContent != null) {
                                val nestedBlocks = mutableListOf<RichBlock>()
                                collectBodyBlocks(sdtContent, ctx, nestedBlocks)
                                nestedBlocks.forEach {
                                    cellHtml.append(it.html)
                                    if (it.plainText.isNotBlank()) cellTexts.add(it.plainText)
                                }
                            }
                        }
                    }
                }
                val finalCellHtml = if (cellHtml.isEmpty()) "&nbsp;" else cellHtml.toString()
                html.append("""<$tag$spanAttrs style="$cellCss">$finalCellHtml</$tag>""")
                val joinedCellText = cellTexts.joinToString(" ").trim()
                if (joinedCellText.isNotBlank()) rowPlainCells.add(joinedCellText)
            }
            html.append("</tr>")
            if (rowPlainCells.isNotEmpty()) {
                plainRows.add(rowPlainCells.joinToString(" | "))
            }
        }

        if (inThead) html.append("</thead>")
        if (inTbody) html.append("</tbody>")
        html.append("</table></div>")

        val plainTable = plainRows.joinToString("\n")
        val visualWeight = max(35, countWords(plainTable) + parsedRows.size * 12)
        return RichBlock(
            html = html.toString(),
            plainText = plainTable,
            visualWeight = visualWeight
        )
    }

    /**
     * Converts Office Math Markup Language (OMML `m:oMath` / `m:oMathPara`) into
     * crisp, semantic HTML/CSS math structures (fractions, radicals, sub/sup, matrices, n-ary).
     */
    private fun renderOmml(el: Element): Pair<String, String> {
        val html = StringBuilder()
        val text = StringBuilder()

        fun walk(node: Node) {
            if (node.nodeType != Node.ELEMENT_NODE) return
            val cur = node as Element
            when (DocxXmlUtils.localName(cur)) {
                "t" -> {
                    val t = cur.textContent.orEmpty()
                    html.append(DocxXmlUtils.htmlEscape(t))
                    text.append(t)
                }
                "f" -> { // Fraction
                    val (numH, numT) = DocxXmlUtils.firstChild(cur, "num")?.let { renderOmml(it) } ?: ("" to "")
                    val (denH, denT) = DocxXmlUtils.firstChild(cur, "den")?.let { renderOmml(it) } ?: ("" to "")
                    html.append("""<span class="omml-frac"><span class="omml-num">$numH</span><span class="omml-den">$denH</span></span>""")
                    text.append("($numT)/($denT)")
                }
                "sSup" -> {
                    val (eH, eT) = DocxXmlUtils.firstChild(cur, "e")?.let { renderOmml(it) } ?: ("" to "")
                    val (sH, sT) = DocxXmlUtils.firstChild(cur, "sup")?.let { renderOmml(it) } ?: ("" to "")
                    html.append("$eH<sup>$sH</sup>")
                    text.append("$eT^$sT")
                }
                "sSub" -> {
                    val (eH, eT) = DocxXmlUtils.firstChild(cur, "e")?.let { renderOmml(it) } ?: ("" to "")
                    val (sH, sT) = DocxXmlUtils.firstChild(cur, "sub")?.let { renderOmml(it) } ?: ("" to "")
                    html.append("$eH<sub>$sH</sub>")
                    text.append("${eT}_$sT")
                }
                "sSubSup" -> {
                    val (eH, eT) = DocxXmlUtils.firstChild(cur, "e")?.let { renderOmml(it) } ?: ("" to "")
                    val (subH, subT) = DocxXmlUtils.firstChild(cur, "sub")?.let { renderOmml(it) } ?: ("" to "")
                    val (supH, supT) = DocxXmlUtils.firstChild(cur, "sup")?.let { renderOmml(it) } ?: ("" to "")
                    html.append("$eH<sub>$subH</sub><sup>$supH</sup>")
                    text.append("${eT}_${subT}^$supT")
                }
                "rad" -> {
                    val (degH, degT) = DocxXmlUtils.firstChild(cur, "deg")?.let { renderOmml(it) } ?: ("" to "")
                    val (eH, eT) = DocxXmlUtils.firstChild(cur, "e")?.let { renderOmml(it) } ?: ("" to "")
                    if (degH.isNotBlank()) html.append("<sup class=\"omml-deg\">$degH</sup>")
                    html.append("""<span class="omml-rad">√<span class="omml-radicand">$eH</span></span>""")
                    text.append(if (degT.isNotBlank()) "${degT}√($eT)" else "√($eT)")
                }
                "nary" -> {
                    val naryPr = DocxXmlUtils.firstChild(cur, "naryPr")
                    val chr = DocxXmlUtils.attr(DocxXmlUtils.firstChild(naryPr, "chr"), "val") ?: "∫"
                    val (subH, subT) = DocxXmlUtils.firstChild(cur, "sub")?.let { renderOmml(it) } ?: ("" to "")
                    val (supH, supT) = DocxXmlUtils.firstChild(cur, "sup")?.let { renderOmml(it) } ?: ("" to "")
                    val (eH, eT) = DocxXmlUtils.firstChild(cur, "e")?.let { renderOmml(it) } ?: ("" to "")
                    html.append("""<span class="omml-nary">${DocxXmlUtils.htmlEscape(chr)}</span>""")
                    if (subH.isNotBlank()) html.append("<sub>$subH</sub>")
                    if (supH.isNotBlank()) html.append("<sup>$supH</sup>")
                    html.append(" $eH")
                    text.append("$chr($subT..$supT) $eT")
                }
                "d" -> { // Delimiters (parentheses, brackets)
                    val dPr = DocxXmlUtils.firstChild(cur, "dPr")
                    val beg = DocxXmlUtils.attr(DocxXmlUtils.firstChild(dPr, "begChr"), "val") ?: "("
                    val end = DocxXmlUtils.attr(DocxXmlUtils.firstChild(dPr, "endChr"), "val") ?: ")"
                    val parts = DocxXmlUtils.childElements(cur)
                        .filter { DocxXmlUtils.localName(it) == "e" }
                        .map { renderOmml(it) }
                    html.append(DocxXmlUtils.htmlEscape(beg))
                    html.append(parts.joinToString(", ") { it.first })
                    html.append(DocxXmlUtils.htmlEscape(end))
                    text.append(beg).append(parts.joinToString(", ") { it.second }).append(end)
                }
                "m" -> { // Matrix
                    val rows = DocxXmlUtils.childElements(cur).filter { DocxXmlUtils.localName(it) == "mr" }
                    html.append("""<span class="omml-matrix"><table>""")
                    for (mr in rows) {
                        html.append("<tr>")
                        for (e in DocxXmlUtils.childElements(mr)) {
                            if (DocxXmlUtils.localName(e) != "e") continue
                            val (chH, chT) = renderOmml(e)
                            html.append("<td>$chH</td>")
                            text.append(chT).append(' ')
                        }
                        html.append("</tr>")
                    }
                    html.append("</table></span>")
                }
                "rPr", "ctrlPr", "fPr", "radPr", "dPr", "naryPr", "mPr", "oMathParaPr" -> return
                else -> {
                    val children = cur.childNodes
                    for (i in 0 until children.length) walk(children.item(i))
                }
            }
        }

        walk(el)
        return html.toString() to text.toString().trim()
    }

    private fun resolveWordZipPath(relTarget: String): String {
        val clean = relTarget.replace('\\', '/').trimStart('/')
        return when {
            clean.startsWith("word/", ignoreCase = true) -> clean.lowercase(Locale.US)
            clean.startsWith("../") -> clean.removePrefix("../").lowercase(Locale.US)
            else -> "word/${clean.lowercase(Locale.US)}"
        }
    }

    internal fun paginateBlocks(
        bookId: String,
        blocks: List<RichBlock>,
        footnotes: Map<String, NoteItem> = emptyMap(),
        endnotes: Map<String, NoteItem> = emptyMap()
    ): Pair<List<BookPageEntity>, List<BookTocEntity>> {
        val pageChunks = mutableListOf<MutableList<RichBlock>>()
        var current = mutableListOf<RichBlock>()
        var currentWeight = 0

        fun flush() {
            if (current.isNotEmpty()) {
                pageChunks.add(current)
                current = mutableListOf()
                currentWeight = 0
            }
        }

        for (block in blocks) {
            if (block.pageBreakBefore && current.isNotEmpty()) {
                flush()
            }
            if (block.html.isBlank() && block.plainText.isBlank()) {
                if (block.pageBreakAfter && current.isNotEmpty()) flush()
                continue
            }

            // Prefer splitting cleanly before a major heading when page is already reasonably full
            val isHeadingBreak = block.headingLevel in 1..2 && currentWeight >= 220
            val isWeightOverflow = currentWeight > 0 && currentWeight + block.visualWeight > 460 && currentWeight >= 180
            if (isHeadingBreak || isWeightOverflow) {
                flush()
            }

            current.add(block)
            currentWeight += block.visualWeight

            if (block.pageBreakAfter && currentWeight >= 40) {
                flush()
            }
        }
        flush()

        if (pageChunks.isEmpty()) {
            pageChunks.add(
                mutableListOf(
                    RichBlock(
                        html = """<p class="word-p">(Empty document)</p>""",
                        plainText = "(Empty document)"
                    )
                )
            )
        }

        val tocList = mutableListOf<BookTocEntity>()
        var tocOrder = 0
        val rawPlainPages = mutableListOf<String>()
        val rawHtmlPages = mutableListOf<String>()

        pageChunks.forEachIndexed { idx, chunk ->
            val pageNum = idx + 1
            val pageFnKeys = LinkedHashSet<String>()

            for (b in chunk) {
                if (b.headingLevel in 1..3 && b.headingTitle.length in 2..140) {
                    tocList.add(
                        BookTocEntity(
                            id = "${bookId}_toc_$tocOrder",
                            bookId = bookId,
                            title = b.headingTitle,
                            level = b.headingLevel,
                            pageNumber = pageNum,
                            sortOrder = tocOrder
                        )
                    )
                    tocOrder++
                }
                pageFnKeys.addAll(b.referencedFootnotes)
            }

            val htmlBuilder = StringBuilder()
            var openCols = 1
            for (b in chunk) {
                if (b.sectionColumns != openCols) {
                    if (openCols > 1) htmlBuilder.append("</div>")
                    openCols = b.sectionColumns
                    if (openCols > 1) {
                        htmlBuilder.append("""<div class="word-cols" style="--word-cols:$openCols;">""")
                    }
                }
                htmlBuilder.append(b.html).append('\n')
            }
            if (openCols > 1) htmlBuilder.append("</div>")

            // Append footnotes/endnotes referenced on this page
            val pageNotes = pageFnKeys.mapNotNull { key ->
                when {
                    key.startsWith("fn:") -> footnotes[key.removePrefix("fn:")]
                    key.startsWith("en:") -> endnotes[key.removePrefix("en:")]
                    else -> null
                }
            }
            if (pageNotes.isNotEmpty()) {
                htmlBuilder.append("""<aside class="word-footnotes">""")
                for (note in pageNotes) {
                    htmlBuilder.append("""<div class="word-fn-item"><span class="word-fn-num">[${DocxXmlUtils.htmlEscape(note.id)}]</span> ${note.html}</div>""")
                }
                htmlBuilder.append("</aside>")
            }

            val plain = BookParserService.cleanExtractedText(
                chunk.map { it.plainText }.filter { it.isNotBlank() }.joinToString("\n\n") +
                    if (pageNotes.isNotEmpty()) "\n\n" + pageNotes.joinToString("\n") { "[${it.id}] ${it.plainText}" } else ""
            )

            rawPlainPages.add(plain)
            rawHtmlPages.add(htmlBuilder.toString().trim())
        }

        if (tocList.isEmpty()) {
            tocList.addAll(BookParserService.extractHeuristicTocFromPages(bookId, rawPlainPages))
        }

        val sortedToc = tocList.sortedBy { it.pageNumber }
        val pages = rawPlainPages.mapIndexed { idx, plain ->
            val pageNum = idx + 1
            val activeChapter = sortedToc.lastOrNull { it.pageNumber <= pageNum }?.title ?: ""
            BookPageEntity(
                id = "${bookId}_p$pageNum",
                bookId = bookId,
                pageNumber = pageNum,
                chapterTitle = activeChapter,
                textContent = plain,
                htmlContent = rawHtmlPages[idx],
                wordCount = countWords(plain)
            )
        }
        return pages to tocList
    }

    private fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
}
