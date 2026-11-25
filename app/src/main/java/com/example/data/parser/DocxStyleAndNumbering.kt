package com.example.data.parser

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

internal object DocxXmlUtils {

    fun parseXmlSecurely(bytes: ByteArray?): Document? {
        if (bytes == null || bytes.isEmpty()) return null
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        } catch (_: Exception) {
            null
        }
    }

    fun localName(node: Node?): String {
        if (node == null) return ""
        return node.localName ?: node.nodeName.substringAfter(':')
    }

    fun childElements(parent: Node?): List<Element> {
        if (parent == null) return emptyList()
        val list = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                list.add(n as Element)
            }
        }
        return list
    }

    fun firstChild(parent: Node?, localName: String): Element? {
        if (parent == null) return null
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && localName(n) == localName) {
                return n as Element
            }
        }
        return null
    }

    fun findFirstDescendant(root: Element?, localName: String): Element? {
        if (root == null) return null
        val queue = ArrayDeque<Element>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val children = cur.childNodes
            for (i in 0 until children.length) {
                val n = children.item(i)
                if (n.nodeType == Node.ELEMENT_NODE) {
                    val el = n as Element
                    if (localName(el) == localName) return el
                    queue.add(el)
                }
            }
        }
        return null
    }

    fun attr(el: Element?, localName: String): String? {
        if (el == null) return null
        val attrs = el.attributes ?: return null
        for (i in 0 until attrs.length) {
            val item = attrs.item(i)
            val name = item.localName ?: item.nodeName.substringAfter(':')
            if (name == localName) {
                return item.nodeValue
            }
        }
        return null
    }

    fun isFlagEnabled(el: Element?): Boolean {
        if (el == null) return false
        val v = attr(el, "val")?.lowercase()?.trim()
        return v == null || (v != "0" && v != "false" && v != "off" && v != "none")
    }

    fun htmlEscape(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun sanitizeExternalHref(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("#")) return trimmed
        val lower = trimmed.lowercase(Locale.US)
        return if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
            trimmed
        } else null
    }

    fun sanitizeMediaFileName(rawName: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return cleaned.ifBlank { "media_item" }
    }

    fun twipsToPt(twips: Int): Float = twips / 20f

    fun emuToPx(emu: Long): Int = (emu / 9525L).toInt()

    fun normalizeHexColor(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim().removePrefix("#")
        if (clean.equals("auto", ignoreCase = true) || clean.equals("none", ignoreCase = true)) return null
        if (clean.matches(Regex("^[0-9A-Fa-f]{6}$"))) return "#${clean.uppercase(Locale.US)}"
        return null
    }

    fun applyTintOrShade(hexColor: String, tintHex: String?, shadeHex: String?): String {
        val clean = hexColor.removePrefix("#")
        if (clean.length != 6) return hexColor
        var r = clean.substring(0, 2).toIntOrNull(16) ?: return hexColor
        var g = clean.substring(2, 4).toIntOrNull(16) ?: return hexColor
        var b = clean.substring(4, 6).toIntOrNull(16) ?: return hexColor

        val tint = tintHex?.toIntOrNull(16)
        if (tint != null && tint in 1..254) {
            val factor = tint / 255.0
            r = (r * factor + 255.0 * (1.0 - factor)).roundToInt().coerceIn(0, 255)
            g = (g * factor + 255.0 * (1.0 - factor)).roundToInt().coerceIn(0, 255)
            b = (b * factor + 255.0 * (1.0 - factor)).roundToInt().coerceIn(0, 255)
        }
        val shade = shadeHex?.toIntOrNull(16)
        if (shade != null && shade in 1..254) {
            val factor = shade / 255.0
            r = (r * factor).roundToInt().coerceIn(0, 255)
            g = (g * factor).roundToInt().coerceIn(0, 255)
            b = (b * factor).roundToInt().coerceIn(0, 255)
        }
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    fun resolveColorElement(colorEl: Element?, themeColors: Map<String, String>): String? {
        if (colorEl == null) return null
        val direct = normalizeHexColor(attr(colorEl, "val"))
        if (direct != null) return direct
        val themeKey = attr(colorEl, "themeColor")?.trim()
        if (!themeKey.isNullOrBlank()) {
            val base = themeColors[themeKey] ?: themeColors[themeKey.lowercase(Locale.US)]
            if (base != null) {
                return applyTintOrShade(base, attr(colorEl, "themeTint"), attr(colorEl, "themeShade"))
            }
        }
        return null
    }

    fun resolveShadingFill(shdEl: Element?, themeColors: Map<String, String>): String? {
        if (shdEl == null) return null
        val valAttr = attr(shdEl, "val")?.lowercase(Locale.US)
        if (valAttr == "nil" || valAttr == "none") return null
        val fill = normalizeHexColor(attr(shdEl, "fill"))
        if (fill != null) return fill
        val themeFill = attr(shdEl, "themeFill")?.trim()
        if (!themeFill.isNullOrBlank()) {
            val base = themeColors[themeFill] ?: themeColors[themeFill.lowercase(Locale.US)]
            if (base != null) {
                return applyTintOrShade(base, attr(shdEl, "themeFillTint"), attr(shdEl, "themeFillShade"))
            }
        }
        return null
    }

    fun highlightColorToCss(name: String?): String? {
        return when (name?.lowercase(Locale.US)?.trim()) {
            "yellow" -> "#FEF08A"
            "green" -> "#BBF7D0"
            "cyan" -> "#A5F3FC"
            "magenta" -> "#F5D0FE"
            "blue" -> "#BFDBFE"
            "red" -> "#FECACA"
            "darkblue" -> "#1E3A8A"
            "darkcyan" -> "#155E75"
            "darkgreen" -> "#166534"
            "darkmagenta" -> "#701A75"
            "darkred" -> "#991B1B"
            "darkyellow" -> "#CA8A04"
            "darkgray" -> "#64748B"
            "lightgray" -> "#E2E8F0"
            "black" -> "#0F172A"
            "white" -> "#FFFFFF"
            else -> null
        }
    }

    fun isDarkTextColor(hexColor: String): Boolean {
        val clean = hexColor.removePrefix("#")
        if (clean.length != 6) return false
        val r = clean.substring(0, 2).toIntOrNull(16) ?: return false
        val g = clean.substring(2, 4).toIntOrNull(16) ?: return false
        val b = clean.substring(4, 6).toIntOrNull(16) ?: return false
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b)
        return luminance < 62.0
    }

    fun isVeryLightBgColor(hexColor: String): Boolean {
        val clean = hexColor.removePrefix("#")
        if (clean.length != 6) return false
        val r = clean.substring(0, 2).toIntOrNull(16) ?: return false
        val g = clean.substring(2, 4).toIntOrNull(16) ?: return false
        val b = clean.substring(4, 6).toIntOrNull(16) ?: return false
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b)
        return luminance > 235.0
    }
}

internal data class DocxBorderSpec(
    val style: String, // "none", "solid", "double", "dashed", "dotted"
    val widthPx: Float,
    val colorHex: String?
) {
    fun toCss(defaultColor: String = "var(--reader-border)"): String {
        if (style == "none") return "none"
        val w = widthPx.coerceIn(0.75f, 4.5f)
        val c = colorHex ?: defaultColor
        return String.format(Locale.US, "%.1fpx %s %s", w, style, c)
    }
}

internal data class DocxBorders(
    val top: DocxBorderSpec? = null,
    val bottom: DocxBorderSpec? = null,
    val left: DocxBorderSpec? = null,
    val right: DocxBorderSpec? = null,
    val insideH: DocxBorderSpec? = null,
    val insideV: DocxBorderSpec? = null
) {
    fun mergeWith(override: DocxBorders?): DocxBorders {
        if (override == null) return this
        return DocxBorders(
            top = override.top ?: top,
            bottom = override.bottom ?: bottom,
            left = override.left ?: left,
            right = override.right ?: right,
            insideH = override.insideH ?: insideH,
            insideV = override.insideV ?: insideV
        )
    }
}

internal data class DocxRunStyle(
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: String? = null, // "none", "single", "double", "dotted", "dashed", "wavy"
    val underlineColorHex: String? = null,
    val strike: Boolean? = null,
    val dstrike: Boolean? = null,
    val vertAlign: String? = null, // "superscript", "subscript", "baseline"
    val fontSizePt: Float? = null,
    val colorHex: String? = null,
    val highlightHex: String? = null,
    val shadingFillHex: String? = null,
    val fontFamily: String? = null,
    val allCaps: Boolean? = null,
    val smallCaps: Boolean? = null,
    val letterSpacingPt: Float? = null
) {
    fun mergeWith(override: DocxRunStyle?): DocxRunStyle {
        if (override == null) return this
        return DocxRunStyle(
            bold = override.bold ?: bold,
            italic = override.italic ?: italic,
            underline = override.underline ?: underline,
            underlineColorHex = override.underlineColorHex ?: underlineColorHex,
            strike = override.strike ?: strike,
            dstrike = override.dstrike ?: dstrike,
            vertAlign = override.vertAlign ?: vertAlign,
            fontSizePt = override.fontSizePt ?: fontSizePt,
            colorHex = override.colorHex ?: colorHex,
            highlightHex = override.highlightHex ?: highlightHex,
            shadingFillHex = override.shadingFillHex ?: shadingFillHex,
            fontFamily = override.fontFamily ?: fontFamily,
            allCaps = override.allCaps ?: allCaps,
            smallCaps = override.smallCaps ?: smallCaps,
            letterSpacingPt = override.letterSpacingPt ?: letterSpacingPt
        )
    }
}

internal data class DocxParaStyle(
    val styleId: String = "",
    val styleName: String = "",
    val basedOn: String? = null,
    val headingLevel: Int? = null, // 1..6
    val align: String? = null, // left, center, right, justify
    val indentLeftPt: Float? = null,
    val indentRightPt: Float? = null,
    val firstLinePt: Float? = null,
    val hangingPt: Float? = null,
    val spaceBeforePt: Float? = null,
    val spaceAfterPt: Float? = null,
    val lineHeightRatio: Float? = null,
    val shadingFillHex: String? = null,
    val borders: DocxBorders? = null,
    val bidi: Boolean? = null,
    val numId: String? = null,
    val numIlvl: Int? = null,
    val pageBreakBefore: Boolean? = null,
    val runStyle: DocxRunStyle = DocxRunStyle()
) {
    fun mergeWith(override: DocxParaStyle?): DocxParaStyle {
        if (override == null) return this
        return DocxParaStyle(
            styleId = override.styleId.ifBlank { styleId },
            styleName = override.styleName.ifBlank { styleName },
            basedOn = override.basedOn ?: basedOn,
            headingLevel = override.headingLevel ?: headingLevel,
            align = override.align ?: align,
            indentLeftPt = override.indentLeftPt ?: indentLeftPt,
            indentRightPt = override.indentRightPt ?: indentRightPt,
            firstLinePt = override.firstLinePt ?: firstLinePt,
            hangingPt = override.hangingPt ?: hangingPt,
            spaceBeforePt = override.spaceBeforePt ?: spaceBeforePt,
            spaceAfterPt = override.spaceAfterPt ?: spaceAfterPt,
            lineHeightRatio = override.lineHeightRatio ?: lineHeightRatio,
            shadingFillHex = override.shadingFillHex ?: shadingFillHex,
            borders = borders?.mergeWith(override.borders) ?: override.borders,
            bidi = override.bidi ?: bidi,
            numId = override.numId ?: numId,
            numIlvl = override.numIlvl ?: numIlvl,
            pageBreakBefore = override.pageBreakBefore ?: pageBreakBefore,
            runStyle = runStyle.mergeWith(override.runStyle)
        )
    }
}

internal data class DocxTableStyle(
    val styleId: String,
    val basedOn: String? = null,
    val borders: DocxBorders? = null,
    val cellShadingHex: String? = null,
    val firstRowShadingHex: String? = null,
    val firstRowBold: Boolean? = null,
    val firstRowTextColorHex: String? = null,
    val band1HorzShadingHex: String? = null,
    val cellPadTopPt: Float? = null,
    val cellPadBottomPt: Float? = null,
    val cellPadLeftPt: Float? = null,
    val cellPadRightPt: Float? = null
)

internal class DocxStyleSheet(
    val themeColors: Map<String, String>,
    val defaultRunStyle: DocxRunStyle,
    val defaultParaStyle: DocxParaStyle,
    private val rawParaStyles: Map<String, DocxParaStyle>,
    private val rawCharStyles: Map<String, Pair<String?, DocxRunStyle>>,
    private val rawTableStyles: Map<String, DocxTableStyle>
) {
    private val resolvedParaCache = HashMap<String, DocxParaStyle>()
    private val resolvedCharCache = HashMap<String, DocxRunStyle>()
    private val resolvedTableCache = HashMap<String, DocxTableStyle>()

    fun resolveParaStyle(styleId: String?): DocxParaStyle {
        if (styleId.isNullOrBlank()) return defaultParaStyle
        resolvedParaCache[styleId]?.let { return it }
        val resolved = resolveParaInternal(styleId, mutableSetOf())
        resolvedParaCache[styleId] = resolved
        return resolved
    }

    private fun resolveParaInternal(styleId: String, visited: MutableSet<String>): DocxParaStyle {
        if (!visited.add(styleId)) return defaultParaStyle
        val raw = rawParaStyles[styleId] ?: return defaultParaStyle.copy(
            headingLevel = detectHeadingLevelFromName(styleId).takeIf { it > 0 }
        )
        val parent = if (!raw.basedOn.isNullOrBlank()) {
            resolveParaInternal(raw.basedOn, visited)
        } else {
            defaultParaStyle
        }
        return parent.mergeWith(raw)
    }

    fun resolveCharStyle(styleId: String?): DocxRunStyle {
        if (styleId.isNullOrBlank()) return DocxRunStyle()
        resolvedCharCache[styleId]?.let { return it }
        val resolved = resolveCharInternal(styleId, mutableSetOf())
        resolvedCharCache[styleId] = resolved
        return resolved
    }

    private fun resolveCharInternal(styleId: String, visited: MutableSet<String>): DocxRunStyle {
        if (!visited.add(styleId)) return DocxRunStyle()
        val (basedOn, raw) = rawCharStyles[styleId] ?: return DocxRunStyle()
        val parent = if (!basedOn.isNullOrBlank()) resolveCharInternal(basedOn, visited) else DocxRunStyle()
        return parent.mergeWith(raw)
    }

    fun resolveTableStyle(styleId: String?): DocxTableStyle? {
        if (styleId.isNullOrBlank()) return null
        resolvedTableCache[styleId]?.let { return it }
        val resolved = resolveTableInternal(styleId, mutableSetOf())
        if (resolved != null) resolvedTableCache[styleId] = resolved
        return resolved
    }

    private fun resolveTableInternal(styleId: String, visited: MutableSet<String>): DocxTableStyle? {
        if (!visited.add(styleId)) return null
        val raw = rawTableStyles[styleId] ?: return null
        val parent = if (!raw.basedOn.isNullOrBlank()) resolveTableInternal(raw.basedOn, visited) else null
        return if (parent == null) raw else DocxTableStyle(
            styleId = raw.styleId,
            basedOn = raw.basedOn,
            borders = parent.borders?.mergeWith(raw.borders) ?: raw.borders,
            cellShadingHex = raw.cellShadingHex ?: parent.cellShadingHex,
            firstRowShadingHex = raw.firstRowShadingHex ?: parent.firstRowShadingHex,
            firstRowBold = raw.firstRowBold ?: parent.firstRowBold,
            firstRowTextColorHex = raw.firstRowTextColorHex ?: parent.firstRowTextColorHex,
            band1HorzShadingHex = raw.band1HorzShadingHex ?: parent.band1HorzShadingHex,
            cellPadTopPt = raw.cellPadTopPt ?: parent.cellPadTopPt,
            cellPadBottomPt = raw.cellPadBottomPt ?: parent.cellPadBottomPt,
            cellPadLeftPt = raw.cellPadLeftPt ?: parent.cellPadLeftPt,
            cellPadRightPt = raw.cellPadRightPt ?: parent.cellPadRightPt
        )
    }

    companion object {
        fun parseThemeColors(themeBytes: ByteArray?): Map<String, String> {
            val map = linkedMapOf(
                "dk1" to "#000000",
                "lt1" to "#FFFFFF",
                "dk2" to "#1F497D",
                "lt2" to "#EEECE1",
                "accent1" to "#4F81BD",
                "accent2" to "#C0504D",
                "accent3" to "#9BBB59",
                "accent4" to "#8064A2",
                "accent5" to "#4BACC6",
                "accent6" to "#F79646",
                "hlink" to "#2563EB",
                "folHlink" to "#7C3AED"
            )
            val doc = DocxXmlUtils.parseXmlSecurely(themeBytes) ?: return map
            val clrScheme = DocxXmlUtils.findFirstDescendant(doc.documentElement, "clrScheme") ?: return map
            for (child in DocxXmlUtils.childElements(clrScheme)) {
                val key = DocxXmlUtils.localName(child)
                val srgb = DocxXmlUtils.firstChild(child, "srgbClr")
                val sys = DocxXmlUtils.firstChild(child, "sysClr")
                val hex = DocxXmlUtils.normalizeHexColor(DocxXmlUtils.attr(srgb, "val"))
                    ?: DocxXmlUtils.normalizeHexColor(DocxXmlUtils.attr(sys, "lastClr"))
                if (hex != null) {
                    map[key] = hex
                }
            }
            // Alias mapping used by Word themeColor attributes
            map["dark1"] = map["dk1"] ?: "#000000"
            map["light1"] = map["lt1"] ?: "#FFFFFF"
            map["dark2"] = map["dk2"] ?: "#1F497D"
            map["light2"] = map["lt2"] ?: "#EEECE1"
            map["text1"] = map["dk1"] ?: "#000000"
            map["text2"] = map["dk2"] ?: "#1F497D"
            map["background1"] = map["lt1"] ?: "#FFFFFF"
            map["background2"] = map["lt2"] ?: "#EEECE1"
            return map
        }

        fun parse(stylesBytes: ByteArray?, themeColors: Map<String, String>): DocxStyleSheet {
            var defaultRun = DocxRunStyle(fontSizePt = 11f)
            var defaultPara = DocxParaStyle(runStyle = defaultRun)
            val paraStyles = mutableMapOf<String, DocxParaStyle>()
            val charStyles = mutableMapOf<String, Pair<String?, DocxRunStyle>>()
            val tableStyles = mutableMapOf<String, DocxTableStyle>()

            val doc = DocxXmlUtils.parseXmlSecurely(stylesBytes)
                ?: return DocxStyleSheet(themeColors, defaultRun, defaultPara, paraStyles, charStyles, tableStyles)

            val root = doc.documentElement
            val docDefaults = DocxXmlUtils.firstChild(root, "docDefaults")
            if (docDefaults != null) {
                val rPrDef = DocxXmlUtils.firstChild(DocxXmlUtils.firstChild(docDefaults, "rPrDefault"), "rPr")
                if (rPrDef != null) {
                    defaultRun = defaultRun.mergeWith(parseRunProperties(rPrDef, themeColors))
                }
                val pPrDef = DocxXmlUtils.firstChild(DocxXmlUtils.firstChild(docDefaults, "pPrDefault"), "pPr")
                if (pPrDef != null) {
                    defaultPara = defaultPara.mergeWith(parseParaProperties(pPrDef, themeColors))
                }
                defaultPara = defaultPara.copy(runStyle = defaultRun)
            }

            for (styleEl in DocxXmlUtils.childElements(root)) {
                if (DocxXmlUtils.localName(styleEl) != "style") continue
                val type = DocxXmlUtils.attr(styleEl, "type")?.lowercase(Locale.US) ?: "paragraph"
                val styleId = DocxXmlUtils.attr(styleEl, "styleId")?.trim().orEmpty()
                if (styleId.isBlank()) continue
                val name = DocxXmlUtils.attr(DocxXmlUtils.firstChild(styleEl, "name"), "val").orEmpty()
                val basedOn = DocxXmlUtils.attr(DocxXmlUtils.firstChild(styleEl, "basedOn"), "val")
                val pPr = DocxXmlUtils.firstChild(styleEl, "pPr")
                val rPr = DocxXmlUtils.firstChild(styleEl, "rPr")

                when (type) {
                    "paragraph" -> {
                        val parsedP = parseParaProperties(pPr, themeColors)
                        val parsedR = parseRunProperties(rPr, themeColors)
                        val detectedHeading = parsedP.headingLevel
                            ?: detectHeadingLevelFromName(name).takeIf { it > 0 }
                            ?: detectHeadingLevelFromName(styleId).takeIf { it > 0 }
                        paraStyles[styleId] = parsedP.copy(
                            styleId = styleId,
                            styleName = name,
                            basedOn = basedOn,
                            headingLevel = detectedHeading,
                            runStyle = parsedR
                        )
                    }
                    "character" -> {
                        charStyles[styleId] = basedOn to parseRunProperties(rPr, themeColors)
                    }
                    "table" -> {
                        val tblPr = DocxXmlUtils.firstChild(styleEl, "tblPr")
                        val tcPr = DocxXmlUtils.firstChild(styleEl, "tcPr")
                        val borders = parseBorders(DocxXmlUtils.firstChild(tblPr, "tblBorders"), themeColors)
                        val cellShd = DocxXmlUtils.resolveShadingFill(DocxXmlUtils.firstChild(tcPr, "shd"), themeColors)
                        val tblCellMar = DocxXmlUtils.firstChild(tblPr, "tblCellMar")

                        var firstRowShd: String? = null
                        var firstRowBold: Boolean? = null
                        var firstRowColor: String? = null
                        var band1Shd: String? = null

                        for (tblStylePr in DocxXmlUtils.childElements(styleEl)) {
                            if (DocxXmlUtils.localName(tblStylePr) != "tblStylePr") continue
                            val condType = DocxXmlUtils.attr(tblStylePr, "type")
                            val condTcPr = DocxXmlUtils.firstChild(tblStylePr, "tcPr")
                            val condRPr = DocxXmlUtils.firstChild(tblStylePr, "rPr")
                            when (condType) {
                                "firstRow" -> {
                                    firstRowShd = DocxXmlUtils.resolveShadingFill(DocxXmlUtils.firstChild(condTcPr, "shd"), themeColors)
                                    val condRun = parseRunProperties(condRPr, themeColors)
                                    firstRowBold = condRun.bold
                                    firstRowColor = condRun.colorHex
                                }
                                "band1Horz" -> {
                                    band1Shd = DocxXmlUtils.resolveShadingFill(DocxXmlUtils.firstChild(condTcPr, "shd"), themeColors)
                                }
                            }
                        }

                        tableStyles[styleId] = DocxTableStyle(
                            styleId = styleId,
                            basedOn = basedOn,
                            borders = borders,
                            cellShadingHex = cellShd,
                            firstRowShadingHex = firstRowShd,
                            firstRowBold = firstRowBold,
                            firstRowTextColorHex = firstRowColor,
                            band1HorzShadingHex = band1Shd,
                            cellPadTopPt = parseMarginPt(tblCellMar, "top"),
                            cellPadBottomPt = parseMarginPt(tblCellMar, "bottom"),
                            cellPadLeftPt = parseMarginPt(tblCellMar, "left") ?: parseMarginPt(tblCellMar, "start"),
                            cellPadRightPt = parseMarginPt(tblCellMar, "right") ?: parseMarginPt(tblCellMar, "end")
                        )
                    }
                }
            }

            return DocxStyleSheet(themeColors, defaultRun, defaultPara, paraStyles, charStyles, tableStyles)
        }

        fun detectHeadingLevelFromName(nameOrId: String): Int {
            val lower = nameOrId.lowercase(Locale.US).trim()
            return when {
                lower == "title" || lower == "heading 1" || lower == "heading1" || lower == "h1" -> 1
                lower == "subtitle" || lower == "heading 2" || lower == "heading2" || lower == "h2" -> 2
                lower == "heading 3" || lower == "heading3" || lower == "h3" -> 3
                lower == "heading 4" || lower == "heading4" || lower == "h4" -> 4
                lower == "heading 5" || lower == "heading5" || lower == "h5" -> 5
                lower == "heading 6" || lower == "heading6" || lower == "h6" -> 6
                lower.startsWith("heading") -> 2
                else -> 0
            }
        }

        fun parseMarginPt(marEl: Element?, side: String): Float? {
            if (marEl == null) return null
            val child = DocxXmlUtils.firstChild(marEl, side) ?: return null
            val w = DocxXmlUtils.attr(child, "w")?.toIntOrNull() ?: return null
            return DocxXmlUtils.twipsToPt(w).coerceIn(0f, 36f)
        }

        fun parseBorders(bdrContainer: Element?, themeColors: Map<String, String>): DocxBorders? {
            if (bdrContainer == null) return null
            val top = parseSingleBorder(DocxXmlUtils.firstChild(bdrContainer, "top"), themeColors)
            val bottom = parseSingleBorder(DocxXmlUtils.firstChild(bdrContainer, "bottom"), themeColors)
            val left = parseSingleBorder(
                DocxXmlUtils.firstChild(bdrContainer, "left") ?: DocxXmlUtils.firstChild(bdrContainer, "start"),
                themeColors
            )
            val right = parseSingleBorder(
                DocxXmlUtils.firstChild(bdrContainer, "right") ?: DocxXmlUtils.firstChild(bdrContainer, "end"),
                themeColors
            )
            val insideH = parseSingleBorder(DocxXmlUtils.firstChild(bdrContainer, "insideH"), themeColors)
            val insideV = parseSingleBorder(DocxXmlUtils.firstChild(bdrContainer, "insideV"), themeColors)
            if (top == null && bottom == null && left == null && right == null && insideH == null && insideV == null) {
                return null
            }
            return DocxBorders(top, bottom, left, right, insideH, insideV)
        }

        private fun parseSingleBorder(el: Element?, themeColors: Map<String, String>): DocxBorderSpec? {
            if (el == null) return null
            val valStr = DocxXmlUtils.attr(el, "val")?.lowercase(Locale.US) ?: return null
            if (valStr == "none" || valStr == "nil") {
                return DocxBorderSpec("none", 0f, null)
            }
            val cssStyle = when {
                valStr.contains("double") -> "double"
                valStr.contains("dash") -> "dashed"
                valStr.contains("dot") -> "dotted"
                else -> "solid"
            }
            // w:sz is in eighths of a point
            val szEighths = DocxXmlUtils.attr(el, "sz")?.toFloatOrNull() ?: 4f
            val widthPx = (szEighths / 8f * 1.33f).coerceIn(0.8f, 4.5f)
            val color = DocxXmlUtils.normalizeHexColor(DocxXmlUtils.attr(el, "color"))
                ?: DocxXmlUtils.attr(el, "themeColor")?.let { themeColors[it] ?: themeColors[it.lowercase(Locale.US)] }
            return DocxBorderSpec(cssStyle, widthPx, color)
        }

        fun parseRunProperties(rPr: Element?, themeColors: Map<String, String>): DocxRunStyle {
            if (rPr == null) return DocxRunStyle()
            var bold: Boolean? = null
            var italic: Boolean? = null
            var underline: String? = null
            var underlineColor: String? = null
            var strike: Boolean? = null
            var dstrike: Boolean? = null
            var vertAlign: String? = null
            var fontSizePt: Float? = null
            var colorHex: String? = null
            var highlightHex: String? = null
            var shadingFill: String? = null
            var fontFamily: String? = null
            var allCaps: Boolean? = null
            var smallCaps: Boolean? = null
            var letterSpacingPt: Float? = null

            for (child in DocxXmlUtils.childElements(rPr)) {
                when (DocxXmlUtils.localName(child)) {
                    "b", "bCs" -> bold = DocxXmlUtils.isFlagEnabled(child)
                    "i", "iCs" -> italic = DocxXmlUtils.isFlagEnabled(child)
                    "u" -> {
                        val uVal = DocxXmlUtils.attr(child, "val")?.lowercase(Locale.US) ?: "single"
                        underline = when {
                            uVal == "none" -> "none"
                            uVal == "double" -> "double"
                            uVal.contains("dash") -> "dashed"
                            uVal.contains("dot") -> "dotted"
                            uVal.contains("wave") -> "wavy"
                            else -> "single"
                        }
                        underlineColor = DocxXmlUtils.normalizeHexColor(DocxXmlUtils.attr(child, "color"))
                    }
                    "strike" -> strike = DocxXmlUtils.isFlagEnabled(child)
                    "dstrike" -> dstrike = DocxXmlUtils.isFlagEnabled(child)
                    "vertAlign" -> vertAlign = DocxXmlUtils.attr(child, "val")?.lowercase(Locale.US)
                    "sz" -> {
                        DocxXmlUtils.attr(child, "val")?.toFloatOrNull()?.let { fontSizePt = it / 2f }
                    }
                    "szCs" -> {
                        if (fontSizePt == null) {
                            DocxXmlUtils.attr(child, "val")?.toFloatOrNull()?.let { fontSizePt = it / 2f }
                        }
                    }
                    "color" -> colorHex = DocxXmlUtils.resolveColorElement(child, themeColors)
                    "highlight" -> highlightHex = DocxXmlUtils.highlightColorToCss(DocxXmlUtils.attr(child, "val"))
                    "shd" -> shadingFill = DocxXmlUtils.resolveShadingFill(child, themeColors)
                    "rFonts" -> {
                        val ascii = DocxXmlUtils.attr(child, "ascii") ?: DocxXmlUtils.attr(child, "hAnsi")
                        if (!ascii.isNullOrBlank()) fontFamily = ascii
                    }
                    "caps" -> allCaps = DocxXmlUtils.isFlagEnabled(child)
                    "smallCaps" -> smallCaps = DocxXmlUtils.isFlagEnabled(child)
                    "spacing" -> {
                        DocxXmlUtils.attr(child, "val")?.toIntOrNull()?.let {
                            letterSpacingPt = DocxXmlUtils.twipsToPt(it).coerceIn(-2f, 8f)
                        }
                    }
                }
            }

            return DocxRunStyle(
                bold = bold,
                italic = italic,
                underline = underline,
                underlineColorHex = underlineColor,
                strike = strike,
                dstrike = dstrike,
                vertAlign = vertAlign,
                fontSizePt = fontSizePt,
                colorHex = colorHex,
                highlightHex = highlightHex,
                shadingFillHex = shadingFill,
                fontFamily = fontFamily,
                allCaps = allCaps,
                smallCaps = smallCaps,
                letterSpacingPt = letterSpacingPt
            )
        }

        fun parseParaProperties(pPr: Element?, themeColors: Map<String, String>): DocxParaStyle {
            if (pPr == null) return DocxParaStyle()
            var headingLevel: Int? = null
            var align: String? = null
            var indentLeftPt: Float? = null
            var indentRightPt: Float? = null
            var firstLinePt: Float? = null
            var hangingPt: Float? = null
            var spaceBeforePt: Float? = null
            var spaceAfterPt: Float? = null
            var lineHeightRatio: Float? = null
            var shadingFill: String? = null
            var borders: DocxBorders? = null
            var bidi: Boolean? = null
            var numId: String? = null
            var numIlvl: Int? = null
            var pageBreakBefore: Boolean? = null
            var runStyle = DocxRunStyle()

            for (child in DocxXmlUtils.childElements(pPr)) {
                when (DocxXmlUtils.localName(child)) {
                    "outlineLvl" -> {
                        val lvl = DocxXmlUtils.attr(child, "val")?.toIntOrNull()
                        if (lvl != null && lvl in 0..5) {
                            headingLevel = lvl + 1
                        }
                    }
                    "jc" -> {
                        align = when (DocxXmlUtils.attr(child, "val")?.lowercase(Locale.US)) {
                            "center" -> "center"
                            "right", "end" -> "right"
                            "both", "distribute" -> "justify"
                            "left", "start" -> "left"
                            else -> null
                        }
                    }
                    "ind" -> {
                        (DocxXmlUtils.attr(child, "left") ?: DocxXmlUtils.attr(child, "start"))
                            ?.toIntOrNull()?.let { indentLeftPt = DocxXmlUtils.twipsToPt(it) }
                        (DocxXmlUtils.attr(child, "right") ?: DocxXmlUtils.attr(child, "end"))
                            ?.toIntOrNull()?.let { indentRightPt = DocxXmlUtils.twipsToPt(it) }
                        DocxXmlUtils.attr(child, "firstLine")?.toIntOrNull()?.let {
                            firstLinePt = DocxXmlUtils.twipsToPt(it)
                        }
                        DocxXmlUtils.attr(child, "hanging")?.toIntOrNull()?.let {
                            hangingPt = DocxXmlUtils.twipsToPt(it)
                        }
                    }
                    "spacing" -> {
                        DocxXmlUtils.attr(child, "before")?.toIntOrNull()?.let {
                            spaceBeforePt = DocxXmlUtils.twipsToPt(it).coerceIn(0f, 48f)
                        }
                        DocxXmlUtils.attr(child, "after")?.toIntOrNull()?.let {
                            spaceAfterPt = DocxXmlUtils.twipsToPt(it).coerceIn(0f, 48f)
                        }
                        val lineVal = DocxXmlUtils.attr(child, "line")?.toFloatOrNull()
                        val lineRule = DocxXmlUtils.attr(child, "lineRule")?.lowercase(Locale.US) ?: "auto"
                        if (lineVal != null && lineVal > 0f && lineRule == "auto") {
                            lineHeightRatio = (lineVal / 240f).coerceIn(1.05f, 2.6f)
                        }
                    }
                    "shd" -> shadingFill = DocxXmlUtils.resolveShadingFill(child, themeColors)
                    "pBdr" -> borders = parseBorders(child, themeColors)
                    "bidi" -> bidi = DocxXmlUtils.isFlagEnabled(child)
                    "pageBreakBefore" -> pageBreakBefore = DocxXmlUtils.isFlagEnabled(child)
                    "numPr" -> {
                        numId = DocxXmlUtils.attr(DocxXmlUtils.firstChild(child, "numId"), "val")
                        numIlvl = DocxXmlUtils.attr(DocxXmlUtils.firstChild(child, "ilvl"), "val")?.toIntOrNull()
                    }
                    "rPr" -> runStyle = parseRunProperties(child, themeColors)
                }
            }

            return DocxParaStyle(
                headingLevel = headingLevel,
                align = align,
                indentLeftPt = indentLeftPt,
                indentRightPt = indentRightPt,
                firstLinePt = firstLinePt,
                hangingPt = hangingPt,
                spaceBeforePt = spaceBeforePt,
                spaceAfterPt = spaceAfterPt,
                lineHeightRatio = lineHeightRatio,
                shadingFillHex = shadingFill,
                borders = borders,
                bidi = bidi,
                numId = numId,
                numIlvl = numIlvl,
                pageBreakBefore = pageBreakBefore,
                runStyle = runStyle
            )
        }
    }
}

internal data class ListMarkerInfo(
    val markerText: String,
    val isBullet: Boolean,
    val indentPt: Float,
    val hangingPt: Float
)

internal class DocxNumberingTracker(numberingBytes: ByteArray?) {

    private data class LevelDef(
        val start: Int = 1,
        val numFmt: String = "bullet",
        val lvlText: String = "•",
        val indentLeftPt: Float = 24f,
        val hangingPt: Float = 14f
    )

    private val abstractLevels = mutableMapOf<String, Map<Int, LevelDef>>()
    private val numToAbstract = mutableMapOf<String, String>()
    private val startOverrides = mutableMapOf<Pair<String, Int>, Int>()
    private val counters = mutableMapOf<String, IntArray>()

    init {
        val doc = DocxXmlUtils.parseXmlSecurely(numberingBytes)
        if (doc != null) {
            val root = doc.documentElement
            for (el in DocxXmlUtils.childElements(root)) {
                when (DocxXmlUtils.localName(el)) {
                    "abstractNum" -> {
                        val absId = DocxXmlUtils.attr(el, "abstractNumId") ?: continue
                        val lvlMap = mutableMapOf<Int, LevelDef>()
                        for (child in DocxXmlUtils.childElements(el)) {
                            if (DocxXmlUtils.localName(child) != "lvl") continue
                            val ilvl = DocxXmlUtils.attr(child, "ilvl")?.toIntOrNull() ?: 0
                            val start = DocxXmlUtils.attr(DocxXmlUtils.firstChild(child, "start"), "val")?.toIntOrNull() ?: 1
                            val fmt = DocxXmlUtils.attr(DocxXmlUtils.firstChild(child, "numFmt"), "val") ?: "bullet"
                            val txt = DocxXmlUtils.attr(DocxXmlUtils.firstChild(child, "lvlText"), "val") ?: "•"
                            val pPr = DocxXmlUtils.firstChild(child, "pPr")
                            val ind = DocxXmlUtils.firstChild(pPr, "ind")
                            val leftPt = (DocxXmlUtils.attr(ind, "left") ?: DocxXmlUtils.attr(ind, "start"))
                                ?.toIntOrNull()?.let { DocxXmlUtils.twipsToPt(it) }
                                ?: ((ilvl + 1) * 22f)
                            val hangingPt = DocxXmlUtils.attr(ind, "hanging")
                                ?.toIntOrNull()?.let { DocxXmlUtils.twipsToPt(it) }
                                ?: 14f
                            lvlMap[ilvl] = LevelDef(start, fmt, txt, leftPt, hangingPt)
                        }
                        abstractLevels[absId] = lvlMap
                    }
                    "num" -> {
                        val numId = DocxXmlUtils.attr(el, "numId") ?: continue
                        val absId = DocxXmlUtils.attr(DocxXmlUtils.firstChild(el, "abstractNumId"), "val")
                        if (!absId.isNullOrBlank()) {
                            numToAbstract[numId] = absId
                        }
                        for (child in DocxXmlUtils.childElements(el)) {
                            if (DocxXmlUtils.localName(child) != "lvlOverride") continue
                            val ilvl = DocxXmlUtils.attr(child, "ilvl")?.toIntOrNull() ?: 0
                            val startOv = DocxXmlUtils.attr(DocxXmlUtils.firstChild(child, "startOverride"), "val")?.toIntOrNull()
                            if (startOv != null) {
                                startOverrides[numId to ilvl] = startOv
                            }
                        }
                    }
                }
            }
        }
    }

    fun nextMarker(numId: String?, ilvlRaw: Int?): ListMarkerInfo? {
        if (numId.isNullOrBlank() || numId == "0") return null
        val ilvl = (ilvlRaw ?: 0).coerceIn(0, 8)
        val absId = numToAbstract[numId]
        val lvlDef = absId?.let { abstractLevels[it]?.get(ilvl) }
            ?: LevelDef(
                start = 1,
                numFmt = "bullet",
                lvlText = defaultBulletForLevel(ilvl),
                indentLeftPt = (ilvl + 1) * 20f,
                hangingPt = 14f
            )

        if (lvlDef.numFmt.equals("none", ignoreCase = true)) return null

        val isBullet = lvlDef.numFmt.equals("bullet", ignoreCase = true)
        if (isBullet) {
            val cleanBullet = normalizeBulletGlyph(lvlDef.lvlText, ilvl)
            return ListMarkerInfo(
                markerText = cleanBullet,
                isBullet = true,
                indentPt = lvlDef.indentLeftPt.coerceIn(14f, 120f),
                hangingPt = lvlDef.hangingPt.coerceIn(10f, 28f)
            )
        }

        val state = counters.getOrPut(numId) { IntArray(9) { Int.MIN_VALUE } }
        val startVal = startOverrides[numId to ilvl] ?: lvlDef.start
        state[ilvl] = if (state[ilvl] == Int.MIN_VALUE) startVal else state[ilvl] + 1
        // Reset deeper sub-levels
        for (d in (ilvl + 1) until 9) {
            state[d] = Int.MIN_VALUE
        }
        // Ensure parent levels have valid numbers for compound templates like %1.%2.
        for (p in 0 until ilvl) {
            if (state[p] == Int.MIN_VALUE) {
                val pDef = absId?.let { abstractLevels[it]?.get(p) }
                state[p] = startOverrides[numId to p] ?: (pDef?.start ?: 1)
            }
        }

        var rendered = lvlDef.lvlText
        for (levelIdx in 0..8) {
            val token = "%${levelIdx + 1}"
            if (rendered.contains(token)) {
                val targetDef = absId?.let { abstractLevels[it]?.get(levelIdx) }
                val numVal = if (state[levelIdx] == Int.MIN_VALUE) (targetDef?.start ?: 1) else state[levelIdx]
                val formatted = formatCounter(numVal, targetDef?.numFmt ?: lvlDef.numFmt)
                rendered = rendered.replace(token, formatted)
            }
        }
        if (rendered.isBlank()) {
            rendered = "${formatCounter(state[ilvl], lvlDef.numFmt)}."
        }

        return ListMarkerInfo(
            markerText = rendered,
            isBullet = false,
            indentPt = lvlDef.indentLeftPt.coerceIn(18f, 120f),
            hangingPt = lvlDef.hangingPt.coerceIn(14f, 36f)
        )
    }

    private fun normalizeBulletGlyph(raw: String, ilvl: Int): String {
        val t = raw.trim()
        if (t.isBlank()) return defaultBulletForLevel(ilvl)
        // Wingdings / Symbol Private Use Area characters commonly mapped by MS Word
        val ch = t.first()
        return when (ch.code) {
            0xF0B7, 0xF0A7, 0x2022 -> "•"
            0xF06F, 0x25CB, 0x25E6 -> "◦"
            0xF0A8, 0xF071, 0x25AA, 0x25A0 -> "▪"
            0xF0D8, 0xF076, 0x2713, 0x2714 -> "✓"
            0xF0FC, 0x27A2, 0x25B8 -> "▸"
            in 0xF000..0xF8FF -> defaultBulletForLevel(ilvl)
            else -> t.take(3)
        }
    }

    private fun defaultBulletForLevel(ilvl: Int): String = when (ilvl % 3) {
        0 -> "•"
        1 -> "◦"
        else -> "▪"
    }

    private fun formatCounter(n: Int, fmt: String): String {
        val safe = n.coerceAtLeast(1)
        return when (fmt.lowercase(Locale.US)) {
            "lowerletter" -> toAlpha(safe, upper = false)
            "upperletter" -> toAlpha(safe, upper = true)
            "lowerroman" -> toRoman(safe).lowercase(Locale.US)
            "upperroman" -> toRoman(safe)
            "decimalzero" -> if (safe < 10) "0$safe" else safe.toString()
            else -> safe.toString()
        }
    }

    private fun toAlpha(n: Int, upper: Boolean): String {
        var v = n
        val sb = StringBuilder()
        val base = if (upper) 'A'.code else 'a'.code
        while (v > 0) {
            v--
            sb.append((base + (v % 26)).toChar())
            v /= 26
        }
        return sb.reverse().toString()
    }

    private fun toRoman(n: Int): String {
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var rem = n.coerceAtMost(3999)
        val sb = StringBuilder()
        for (i in values.indices) {
            while (rem >= values[i]) {
                sb.append(symbols[i])
                rem -= values[i]
            }
        }
        return sb.toString()
    }
}
