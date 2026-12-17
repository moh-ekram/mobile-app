package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.R
import com.example.data.model.BookHighlightEntity
import com.example.data.model.BookPageEntity
import com.example.data.model.EbookReaderPreferences
import com.example.data.parser.BookParserService
import com.example.data.parser.DocxXmlUtils
import com.example.ui.theme.ReaderThemePalette
import com.example.ui.theme.isBengaliText
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Wraps rich MS Word HTML page fragments into a sandboxed, CSP-hardened,
 * editorial paper-sheet HTML5 document with bundled Bengali/English fonts,
 * mobile-friendly reflow normalization (single-column reflow, clean alignment,
 * normalized indents), and safe TextNode-only highlighting.
 */
object BookHtmlDocumentBuilder {

    const val ASSET_HOST = "bookassets.local"
    const val BASE_URL = "https://$ASSET_HOST/"

    private val allowedFontResources = mapOf(
        // Use aikya_regular for Bengali rendering across weights (aikya_bold & kalpurush TTFs lack Bengali glyphs)
        "kalpurush.ttf" to R.font.aikya_regular,
        "aikya_regular.ttf" to R.font.aikya_regular,
        "aikya_bold.ttf" to R.font.aikya_regular,
        "poppins_regular.ttf" to R.font.poppins_regular,
        "poppins_semibold.ttf" to R.font.poppins_semibold,
        "poppins_bold.ttf" to R.font.poppins_bold,
        "tinos.ttf" to R.font.tinos
    )

    private val allowedMediaMimeTypes = mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "svg" to "image/svg+xml"
    )

    private const val MAX_CONTINUOUS_HTML_CACHE = 6
    private val continuousHtmlCacheLock = Any()
    private val continuousHtmlCache = object : LinkedHashMap<String, String>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_CONTINUOUS_HTML_CACHE
    }

    fun buildContinuousCacheKey(
        bookId: String,
        pages: List<BookPageEntity>,
        ebookPrefs: EbookReaderPreferences,
        readerTheme: ReaderThemePalette,
        highlightsByPage: Map<Int, List<BookHighlightEntity>>,
        searchHighlightPage: Int?,
        searchHighlightQuery: String?,
        highlightParagraph: String?,
        paperBackgroundColor: Color,
        bookTitle: String
    ): String {
        val sb = StringBuilder(128)
        sb.append(bookId).append('|')
        sb.append(pages.firstOrNull()?.pageNumber ?: 0).append('-').append(pages.lastOrNull()?.pageNumber ?: 0)
            .append(':').append(pages.size).append('|')
        var pageContentHash = 17L
        for (p in pages) {
            pageContentHash = 31L * pageContentHash + p.pageNumber
            pageContentHash = 31L * pageContentHash + p.htmlContent.hashCode()
            pageContentHash = 31L * pageContentHash + p.textContent.hashCode()
        }
        sb.append(java.lang.Long.toHexString(pageContentHash)).append('|')
        sb.append(ebookPrefs.hashCode()).append('|')
        sb.append(readerTheme.key).append('|')
        sb.append(paperBackgroundColor.toArgb()).append('|')
        sb.append(bookTitle.hashCode()).append('|')
        sb.append(highlightsByPage.hashCode()).append('|')
        sb.append(searchHighlightPage ?: -1).append('|')
        sb.append(searchHighlightQuery.orEmpty().hashCode()).append('|')
        sb.append(highlightParagraph.orEmpty().hashCode())
        return sb.toString()
    }

    fun peekCachedContinuousHtml(cacheKey: String): String? {
        synchronized(continuousHtmlCacheLock) {
            return continuousHtmlCache[cacheKey]
        }
    }

    /**
     * Cleans noisy auto-generated file identifiers (e.g. "বাংলাদেশ বিষয়াবলি id-b123...")
     * or trailing file extensions from book titles for calm editorial headers.
     */
    fun cleanDisplayBookTitle(rawTitle: String): String {
        return rawTitle
            .replace(Regex("""\s+id-[A-Za-z0-9_-]+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\.(docx|doc|pdf|txt)$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { rawTitle.trim() }
    }

    fun buildPageHtml(
        pageNumber: Int,
        chapterTitle: String,
        rawHtmlContent: String,
        plainTextFallback: String,
        ebookPrefs: EbookReaderPreferences,
        readerTheme: ReaderThemePalette,
        userHighlights: List<BookHighlightEntity>,
        searchHighlightQuery: String?,
        highlightParagraph: String?,
        topInsetPx: Int = 14,
        bottomInsetPx: Int = 22,
        paperBackgroundColor: Color = readerTheme.background,
        bookTitle: String = ""
    ): String {
        val sampleText = plainTextFallback.ifBlank { chapterTitle }
        val isBengali = isBengaliText(sampleText)
        val effectiveLineHeight = if (isBengali) {
            maxOf(ebookPrefs.lineSpacingMultiplier, 1.74f)
        } else {
            maxOf(ebookPrefs.lineSpacingMultiplier, 1.56f)
        }
        val fontFamilyCss = resolveCssFontFamily(ebookPrefs.fontFamilyKey, isBengali)

        val bgHex = paperBackgroundColor.toCssHex()
        val inkHex = readerTheme.ink.toCssHex()
        val subtleHex = readerTheme.subtleSurface.toCssHex()
        val accentHex = readerTheme.accent.toCssHex()
        val mutedHex = readerTheme.chromeMuted.toCssHex()
        val borderHex = readerTheme.chromeBorder.toCssHex()
        val themeClass = if (readerTheme.isDark) "dark-theme" else "light-theme"

        val baseFragment = if (rawHtmlContent.isNotBlank()) {
            rawHtmlContent
        } else {
            buildFallbackHtmlFromPlainText(plainTextFallback, pageNumber)
        }

        val normalizedAndHighlightedBody = normalizeLayoutAndApplyHighlights(
            fragmentHtml = baseFragment,
            userHighlights = userHighlights,
            searchQuery = searchHighlightQuery,
            highlightParagraph = highlightParagraph
        )

        val hasExplicitTitle = baseFragment.contains("word-doc-title") ||
            baseFragment.contains("<h1", ignoreCase = true)
        val cleanBookTitle = cleanDisplayBookTitle(bookTitle)
        val cleanChapterTitle = chapterTitle.trim()
        val bodyAlreadyStartsWithChapter = cleanChapterTitle.isNotBlank() &&
            plainTextFallback.trimStart().startsWith(cleanChapterTitle, ignoreCase = true)

        val editorialHeaderHtml = when {
            cleanChapterTitle.isNotBlank() && !hasExplicitTitle && !bodyAlreadyStartsWithChapter -> {
                val monogram = (cleanBookTitle.ifBlank { cleanChapterTitle })
                    .firstOrNull { it.isLetterOrDigit() }
                    ?.uppercaseChar()
                    ?.toString()
                    ?: "B"
                val metaSubtitle = if (cleanBookTitle.isNotBlank() && !cleanBookTitle.equals(cleanChapterTitle, ignoreCase = true)) {
                    """<div class="editorial-meta">${DocxXmlUtils.htmlEscape(cleanBookTitle)} • Page $pageNumber</div>"""
                } else {
                    """<div class="editorial-meta">Page $pageNumber</div>"""
                }
                """
                <header class="editorial-header">
                  <div class="editorial-title-row">
                    <div class="editorial-title">${DocxXmlUtils.htmlEscape(cleanChapterTitle)}</div>
                    <div class="editorial-monogram" aria-hidden="true">${DocxXmlUtils.htmlEscape(monogram)}</div>
                  </div>
                  $metaSubtitle
                  <div class="editorial-accent-bar"></div>
                </header>
                """.trimIndent()
            }
            else -> ""
        }

        val horizontalPaddingPx = ebookPrefs.horizontalMarginDp.toInt().coerceIn(12, 32)
        val combinedBody = buildString {
            append(editorialHeaderHtml)
            append(normalizedAndHighlightedBody)
        }
        return wrapEditorialDocument(
            bodyInnerHtml = combinedBody,
            isBengali = isBengali,
            fontFamilyCss = fontFamilyCss,
            bgHex = bgHex,
            inkHex = inkHex,
            subtleHex = subtleHex,
            accentHex = accentHex,
            mutedHex = mutedHex,
            borderHex = borderHex,
            themeClass = themeClass,
            fontSizePx = ebookPrefs.fontSizeSp.toInt(),
            effectiveLineHeight = effectiveLineHeight,
            horizontalPaddingPx = horizontalPaddingPx,
            topInsetPx = topInsetPx,
            bottomInsetPx = bottomInsetPx
        )
    }

    /**
     * Builds a continuously vertically scrollable HTML5 document containing multiple consecutive
     * book pages (`<section id="page-N" class="book-page-section">`) so readers can scroll
     * effortlessly through the entire book while preserving anchor jumps to any page or search match.
     */
    fun buildContinuousBookHtml(
        pages: List<BookPageEntity>,
        ebookPrefs: EbookReaderPreferences,
        readerTheme: ReaderThemePalette,
        highlightsByPage: Map<Int, List<BookHighlightEntity>>,
        searchHighlightPage: Int?,
        searchHighlightQuery: String?,
        highlightParagraph: String?,
        topInsetPx: Int = 12,
        bottomInsetPx: Int = 28,
        paperBackgroundColor: Color = readerTheme.background,
        bookTitle: String = ""
    ): String {
        val cacheKey = buildContinuousCacheKey(
            bookId = pages.firstOrNull()?.bookId.orEmpty(),
            pages = pages,
            ebookPrefs = ebookPrefs,
            readerTheme = readerTheme,
            highlightsByPage = highlightsByPage,
            searchHighlightPage = searchHighlightPage,
            searchHighlightQuery = searchHighlightQuery,
            highlightParagraph = highlightParagraph,
            paperBackgroundColor = paperBackgroundColor,
            bookTitle = bookTitle
        )
        peekCachedContinuousHtml(cacheKey)?.let { return it }

        val sampleText = pages.asSequence()
            .take(6)
            .joinToString(" ") { it.textContent.take(240) }
            .ifBlank { bookTitle }
        val isBengali = isBengaliText(sampleText)
        val effectiveLineHeight = if (isBengali) {
            maxOf(ebookPrefs.lineSpacingMultiplier, 1.74f)
        } else {
            maxOf(ebookPrefs.lineSpacingMultiplier, 1.56f)
        }
        val fontFamilyCss = resolveCssFontFamily(ebookPrefs.fontFamilyKey, isBengali)

        val bgHex = paperBackgroundColor.toCssHex()
        val inkHex = readerTheme.ink.toCssHex()
        val subtleHex = readerTheme.subtleSurface.toCssHex()
        val accentHex = readerTheme.accent.toCssHex()
        val mutedHex = readerTheme.chromeMuted.toCssHex()
        val borderHex = readerTheme.chromeBorder.toCssHex()
        val themeClass = if (readerTheme.isDark) "dark-theme" else "light-theme"
        val horizontalPaddingPx = ebookPrefs.horizontalMarginDp.toInt().coerceIn(12, 32)
        val cleanBookTitle = cleanDisplayBookTitle(bookTitle)

        val bodyBuilder = StringBuilder()
        pages.forEachIndexed { idx, page ->
            val pNum = page.pageNumber
            val baseFragment = if (page.htmlContent.isNotBlank()) {
                page.htmlContent
            } else {
                buildFallbackHtmlFromPlainText(page.textContent, pNum)
            }
            val applySearch = searchHighlightPage == null || searchHighlightPage == pNum
            val normalized = normalizeLayoutAndApplyHighlights(
                fragmentHtml = baseFragment,
                userHighlights = highlightsByPage[pNum].orEmpty(),
                searchQuery = if (applySearch) searchHighlightQuery else null,
                highlightParagraph = if (applySearch) highlightParagraph else null
            )

            val chapterTitle = page.chapterTitle.trim()
            val hasExplicitTitle = baseFragment.contains("word-doc-title") ||
                baseFragment.contains("<h1", ignoreCase = true)
            val bodyAlreadyStartsWithChapter = chapterTitle.isNotBlank() &&
                page.textContent.trimStart().startsWith(chapterTitle, ignoreCase = true)

            val sectionHeaderHtml = if (idx == 0 && chapterTitle.isNotBlank() && !hasExplicitTitle && !bodyAlreadyStartsWithChapter) {
                val monogram = (cleanBookTitle.ifBlank { chapterTitle })
                    .firstOrNull { it.isLetterOrDigit() }
                    ?.uppercaseChar()
                    ?.toString()
                    ?: "B"
                val metaSubtitle = if (cleanBookTitle.isNotBlank() && !cleanBookTitle.equals(chapterTitle, ignoreCase = true)) {
                    """<div class="editorial-meta">${DocxXmlUtils.htmlEscape(cleanBookTitle)} • Page $pNum</div>"""
                } else {
                    """<div class="editorial-meta">Page $pNum</div>"""
                }
                """
                <header class="editorial-header">
                  <div class="editorial-title-row">
                    <div class="editorial-title">${DocxXmlUtils.htmlEscape(chapterTitle)}</div>
                    <div class="editorial-monogram" aria-hidden="true">${DocxXmlUtils.htmlEscape(monogram)}</div>
                  </div>
                  $metaSubtitle
                  <div class="editorial-accent-bar"></div>
                </header>
                """.trimIndent()
            } else ""

            if (idx > 0) {
                bodyBuilder.append("""<div class="page-break-marker"><span>Page $pNum</span></div>""")
            }
            bodyBuilder.append("""<section class="book-page-section" id="page-$pNum" data-page="$pNum">""")
            bodyBuilder.append(sectionHeaderHtml)
            bodyBuilder.append(normalized)
            bodyBuilder.append("</section>\n")
        }

        return wrapEditorialDocument(
            bodyInnerHtml = bodyBuilder.toString(),
            isBengali = isBengali,
            fontFamilyCss = fontFamilyCss,
            bgHex = bgHex,
            inkHex = inkHex,
            subtleHex = subtleHex,
            accentHex = accentHex,
            mutedHex = mutedHex,
            borderHex = borderHex,
            themeClass = themeClass,
            fontSizePx = ebookPrefs.fontSizeSp.toInt(),
            effectiveLineHeight = effectiveLineHeight,
            horizontalPaddingPx = horizontalPaddingPx,
            topInsetPx = topInsetPx,
            bottomInsetPx = bottomInsetPx
        ).also { compiled ->
            synchronized(continuousHtmlCacheLock) {
                continuousHtmlCache[cacheKey] = compiled
            }
        }
    }

    private fun wrapEditorialDocument(
        bodyInnerHtml: String,
        isBengali: Boolean,
        fontFamilyCss: String,
        bgHex: String,
        inkHex: String,
        subtleHex: String,
        accentHex: String,
        mutedHex: String,
        borderHex: String,
        themeClass: String,
        fontSizePx: Int,
        effectiveLineHeight: Float,
        horizontalPaddingPx: Int,
        topInsetPx: Int,
        bottomInsetPx: Int
    ): String {
        return """
            <!DOCTYPE html>
            <html lang="${if (isBengali) "bn" else "en"}">
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=4.0, user-scalable=yes"/>
              <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https://$ASSET_HOST data:; style-src 'unsafe-inline'; font-src https://$ASSET_HOST;"/>
              <style>
                /* Formal Bangla font: declare weight 400 only with aikya_regular.ttf so Chromium
                   synthesizes crisp bold weight using authentic Aikya Bangla glyphs for strong/b/headings. */
                @font-face {
                  font-family: 'Aikya';
                  src: url('https://$ASSET_HOST/fonts/aikya_regular.ttf') format('truetype');
                  font-weight: 400;
                  font-style: normal;
                  font-display: swap;
                }
                @font-face {
                  font-family: 'Kalpurush';
                  src: url('https://$ASSET_HOST/fonts/aikya_regular.ttf') format('truetype');
                  font-weight: 400;
                  font-style: normal;
                  font-display: swap;
                }
                @font-face {
                  font-family: 'Poppins';
                  src: url('https://$ASSET_HOST/fonts/poppins_regular.ttf') format('truetype');
                  font-weight: 400;
                  font-display: swap;
                }
                @font-face {
                  font-family: 'Poppins';
                  src: url('https://$ASSET_HOST/fonts/poppins_semibold.ttf') format('truetype');
                  font-weight: 600;
                  font-display: swap;
                }
                @font-face {
                  font-family: 'Poppins';
                  src: url('https://$ASSET_HOST/fonts/poppins_bold.ttf') format('truetype');
                  font-weight: 700;
                  font-display: swap;
                }
                @font-face {
                  font-family: 'Tinos';
                  src: url('https://$ASSET_HOST/fonts/tinos.ttf') format('truetype');
                  font-weight: 400;
                  font-display: swap;
                }

                :root {
                  --reader-bg: $bgHex;
                  --reader-ink: $inkHex;
                  --reader-subtle: $subtleHex;
                  --reader-accent: $accentHex;
                  --reader-muted: $mutedHex;
                  --reader-border: $borderHex;
                  --reader-font-size: ${fontSizePx}px;
                  --reader-line-height: ${String.format(Locale.US, "%.2f", effectiveLineHeight)};
                  --reader-margin-x: ${horizontalPaddingPx}px;
                }

                * { box-sizing: border-box; }
                html, body {
                  margin: 0;
                  padding: 0;
                  height: auto;
                  min-height: 100%;
                  overflow-x: hidden;
                  overflow-y: auto;
                  -webkit-overflow-scrolling: touch;
                  touch-action: pan-y pinch-zoom;
                  background: var(--reader-bg);
                  color: var(--reader-ink);
                  font-family: $fontFamilyCss;
                  font-synthesis: weight style;
                  font-size: var(--reader-font-size);
                  line-height: var(--reader-line-height);
                  text-align: start;
                  -webkit-font-smoothing: antialiased;
                  overflow-wrap: break-word;
                  word-wrap: break-word;
                }

                strong, b, th, h1, h2, h3, h4, h5, h6 {
                  font-family: inherit !important;
                }
                strong, b {
                  font-weight: 700;
                }

                main.reader-page {
                  max-width: 760px;
                  margin: 0 auto;
                  padding: ${topInsetPx}px var(--reader-margin-x) ${bottomInsetPx}px var(--reader-margin-x);
                }

                section.book-page-section {
                  display: block;
                  scroll-margin-top: 10px;
                }
                .page-break-marker {
                  display: flex;
                  align-items: center;
                  gap: 10px;
                  margin: 22px 0 18px 0;
                  color: var(--reader-muted);
                  font-family: 'Poppins', sans-serif;
                  font-size: 10.5px;
                  font-weight: 500;
                  letter-spacing: 0.04em;
                }
                .page-break-marker::before,
                .page-break-marker::after {
                  content: "";
                  flex: 1 1 auto;
                  height: 1px;
                  background: var(--reader-border);
                  opacity: 0.7;
                }

                /* Article-Reader-matched Editorial Header */
                header.editorial-header {
                  margin-bottom: 14px;
                }
                .editorial-title-row {
                  display: flex;
                  align-items: flex-start;
                  justify-content: space-between;
                  gap: 12px;
                }
                .editorial-title {
                  flex: 1 1 auto;
                  min-width: 0;
                  font-size: 1.32em;
                  line-height: 1.28;
                  font-weight: 700;
                  color: var(--reader-ink);
                }
                .editorial-monogram {
                  flex: 0 0 auto;
                  width: 28px;
                  height: 28px;
                  border-radius: 6px;
                  display: flex;
                  align-items: center;
                  justify-content: center;
                  font-family: 'Poppins', sans-serif;
                  font-size: 13px;
                  font-weight: 700;
                  background: #EEF2FF;
                  color: #4338CA;
                  border: 1px solid #C7D2FE;
                  margin-top: 2px;
                }
                .dark-theme .editorial-monogram {
                  background: #312E81;
                  color: #A5B4FC;
                  border-color: #4338CA;
                }
                .editorial-meta {
                  margin-top: 5px;
                  font-size: 0.72em;
                  color: var(--reader-muted);
                }
                .editorial-accent-bar {
                  width: 72px;
                  height: 2px;
                  border-radius: 2px;
                  background: var(--reader-accent);
                  margin-top: 9px;
                }

                /* Typography & Headings */
                p.word-p {
                  margin: 0 0 0.78em 0;
                  text-align: start;
                }
                p.word-p:last-child {
                  margin-bottom: 0.2em;
                }
                p.word-cell-p {
                  margin: 0 0 0.32em 0;
                }
                p.word-cell-p:last-child {
                  margin-bottom: 0;
                }
                h1, h2, h3, h4, h5, h6,
                .word-doc-title, .word-doc-subtitle {
                  margin: 1.12em 0 0.48em 0;
                  margin-left: 0 !important;
                  padding-left: 0 !important;
                  text-indent: 0 !important;
                  line-height: 1.3;
                  font-weight: 700;
                  color: var(--reader-ink);
                }
                h1.word-box, h2.word-box, h3.word-box, h4.word-box, h5.word-box, h6.word-box {
                  padding-left: 12px !important;
                }
                main.reader-page > h1:first-child,
                main.reader-page > h2:first-child,
                main.reader-page > .word-cols:first-child > h1:first-child,
                main.reader-page > .word-cols:first-child > h2:first-child,
                section.book-page-section > h1:first-child,
                section.book-page-section > h2:first-child {
                  margin-top: 0.1em;
                }
                h1.word-doc-title {
                  font-size: 1.38em;
                  line-height: 1.28;
                  margin-top: 0.1em;
                  margin-bottom: 0.55em;
                  letter-spacing: -0.01em;
                }
                h1.word-doc-title::after {
                  content: "";
                  display: block;
                  width: 72px;
                  height: 2px;
                  border-radius: 2px;
                  background: var(--reader-accent);
                  margin-top: 10px;
                }
                h2.word-doc-subtitle {
                  font-size: 1.10em;
                  font-weight: 500;
                  color: var(--reader-muted);
                  margin-top: 0;
                }
                h1 { font-size: 1.32em; }
                h2 { font-size: 1.18em; }
                h3 { font-size: 1.08em; }
                h4 { font-size: 1.02em; }
                h5, h6 { font-size: 0.96em; color: var(--reader-muted); }

                .dark-theme .word-dark-ink {
                  color: var(--reader-ink) !important;
                }
                .dark-theme .word-on-light-hl {
                  color: #0F172A !important;
                }

                .word-code {
                  font-family: ui-monospace, 'SFMono-Regular', Menlo, Consolas, monospace;
                  font-size: 0.88em;
                  background: var(--reader-subtle);
                  padding: 1px 5px;
                  border-radius: 4px;
                }

                .word-link {
                  color: var(--reader-accent);
                  text-decoration: underline;
                  text-underline-offset: 2px;
                }

                hr.word-hr {
                  border: 0;
                  border-top: 1px solid var(--reader-border);
                  margin: 1em 0;
                }

                /* Multi-level Bullets & Numbered Lists (Refined Editorial Alignment) */
                .word-li {
                  display: flex;
                  align-items: flex-start;
                  gap: 8px;
                  margin: 0 0 0.52em 0;
                }
                .word-li-marker {
                  flex: 0 0 auto;
                  min-width: 1.05em;
                  font-weight: 600;
                  color: var(--reader-ink);
                }
                .word-li-body {
                  flex: 1 1 auto;
                  min-width: 0;
                  text-align: start;
                }

                /* Tables (Full MS Word fidelity with horizontal scroll for wide tables) */
                .word-table-wrap {
                  width: 100%;
                  overflow-x: auto;
                  -webkit-overflow-scrolling: touch;
                  margin: 0.9em 0 1.05em 0;
                  border-radius: 8px;
                }
                table.word-table {
                  width: 100%;
                  border-collapse: collapse;
                  font-size: 0.90em;
                  line-height: 1.5;
                  border: 1px solid var(--reader-border);
                }
                table.word-table th,
                table.word-table td {
                  border: 1px solid var(--reader-border);
                  padding: 7px 9px;
                  text-align: left;
                  vertical-align: top;
                  word-break: break-word;
                }
                table.word-table thead th {
                  background: var(--reader-subtle);
                  font-weight: 600;
                }
                table.word-table.word-table-layout,
                table.word-table.word-table-layout th,
                table.word-table.word-table-layout td {
                  border: none;
                }

                /* Images & Figures */
                figure.word-figure {
                  margin: 0.9em auto;
                  text-align: center;
                  max-width: 100%;
                }
                img.word-img {
                  display: block;
                  margin: 0 auto;
                  max-width: 100%;
                  height: auto;
                  border-radius: 8px;
                }

                /* Embedded Charts (Vector SVG) */
                figure.word-chart {
                  margin: 1em 0;
                  padding: 12px 10px 8px 10px;
                  background: var(--reader-subtle);
                  border-radius: 10px;
                  text-align: center;
                }
                svg.word-chart-svg {
                  width: 100%;
                  height: auto;
                  max-width: 640px;
                  display: block;
                  margin: 0 auto;
                  color: var(--reader-ink);
                }
                figcaption.word-chart-caption {
                  margin-top: 6px;
                  font-size: 0.82em;
                  color: var(--reader-muted);
                }

                /* Callout Text Boxes & SmartArt */
                .word-textbox {
                  margin: 0.9em 0;
                  padding: 10px 14px;
                  background: var(--reader-subtle);
                  border: 1px solid var(--reader-border);
                  border-left: 3px solid var(--reader-accent);
                  border-radius: 8px;
                }
                .word-smartart {
                  display: flex;
                  flex-direction: column;
                  align-items: center;
                  gap: 4px;
                  margin: 0.9em 0;
                  padding: 12px;
                  background: var(--reader-subtle);
                  border-radius: 10px;
                }
                .word-smartart-node {
                  width: 100%;
                  max-width: 440px;
                  text-align: center;
                  padding: 8px 12px;
                  background: var(--reader-bg);
                  border: 1px solid var(--reader-border);
                  border-radius: 8px;
                  font-weight: 500;
                }
                .word-smartart-arrow {
                  color: var(--reader-accent);
                  font-size: 0.95em;
                  line-height: 1;
                }

                /* Mobile-first Single-Column Reflow (Desktop 2-col Word docs become crisp single-column on phones) */
                .word-cols {
                  column-count: 1 !important;
                  column-gap: 0 !important;
                  column-rule: none !important;
                  margin: 0.35em 0;
                }
                @media (min-width: 780px) {
                  .word-cols {
                    column-count: var(--word-cols, 2) !important;
                    column-gap: 28px !important;
                    column-rule: 1px solid var(--reader-border) !important;
                  }
                }

                /* OMML Math Equations */
                .word-math-block {
                  display: block;
                  text-align: center;
                  margin: 0.85em 0;
                  padding: 6px 8px;
                  overflow-x: auto;
                  font-family: 'Tinos', Georgia, serif;
                  font-size: 1.06em;
                }
                .word-math-inline {
                  font-family: 'Tinos', Georgia, serif;
                }
                .omml-frac {
                  display: inline-flex;
                  flex-direction: column;
                  align-items: center;
                  vertical-align: middle;
                  margin: 0 3px;
                  font-size: 0.88em;
                  line-height: 1.15;
                }
                .omml-num {
                  border-bottom: 1px solid currentColor;
                  padding: 0 4px 1px 4px;
                }
                .omml-den {
                  padding: 1px 4px 0 4px;
                }
                .omml-rad {
                  display: inline-flex;
                  align-items: baseline;
                }
                .omml-radicand {
                  border-top: 1px solid currentColor;
                  padding: 0 3px;
                }
                .omml-nary {
                  font-size: 1.25em;
                  vertical-align: middle;
                }
                .omml-matrix {
                  display: inline-block;
                  vertical-align: middle;
                  border-left: 1.5px solid currentColor;
                  border-right: 1.5px solid currentColor;
                  padding: 2px 6px;
                  margin: 0 4px;
                }
                .omml-matrix table { border-collapse: collapse; }
                .omml-matrix td { padding: 1px 6px; text-align: center; border: none; }

                /* Footnotes */
                .word-fn-ref {
                  color: var(--reader-accent);
                  font-size: 0.75em;
                  font-weight: 600;
                  margin-left: 1px;
                }
                aside.word-footnotes {
                  margin-top: 1.6em;
                  padding-top: 0.75em;
                  border-top: 1px solid var(--reader-border);
                  font-size: 0.84em;
                  color: var(--reader-muted);
                }
                .word-fn-item {
                  margin-bottom: 0.35em;
                }
                .word-fn-num {
                  font-weight: 600;
                  color: var(--reader-accent);
                  margin-right: 4px;
                }

                /* User Highlights & Search Target */
                mark.user-hl {
                  border-radius: 3px;
                  padding: 0 2px;
                  color: #0F172A;
                }
                mark.search-hl {
                  background: ${accentHex}30;
                  border-bottom: 2px solid var(--reader-accent);
                  border-radius: 3px;
                  padding: 0 2px;
                  color: inherit;
                  font-weight: 600;
                }
              </style>
            </head>
            <body class="$themeClass">
              <main class="reader-page">
                $bodyInnerHtml
              </main>
            </body>
            </html>
        """.trimIndent()
    }

    /**
     * Strictly confined local asset interceptor for WebView:
     * - Returns null for `data:` and `about:` URIs so Chromium renders inline data URLs / blank frames natively
     * - Serves ONLY `https://bookassets.local/media/<file>` inside `books_assets/<bookId>/media`
     * - Serves ONLY `https://bookassets.local/fonts/<file>` from allowlisted bundled R.font resources
     * - Blocks all external network requests and any path traversal attempts with 403 Forbidden.
     */
    fun interceptLocalAssetRequest(
        context: Context,
        bookId: String,
        uri: Uri
    ): WebResourceResponse? {
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme == "data" || scheme == "about") {
            return null
        }

        val host = uri.host?.lowercase(Locale.US)
        if (host != ASSET_HOST || scheme != "https") {
            return forbiddenResponse()
        }

        val corsHeaders = mapOf(
            "Access-Control-Allow-Origin" to "https://$ASSET_HOST",
            "Cache-Control" to "public, max-age=31536000, immutable"
        )

        val path = uri.path.orEmpty()
        if (path.startsWith("/fonts/")) {
            val fontName = path.removePrefix("/fonts/")
            val resId = allowedFontResources[fontName] ?: return forbiddenResponse()
            return try {
                val stream = context.resources.openRawResource(resId)
                WebResourceResponse("font/ttf", null, 200, "OK", corsHeaders, stream)
            } catch (_: Exception) {
                forbiddenResponse()
            }
        }

        if (path.startsWith("/media/")) {
            val requestedName = path.removePrefix("/media/")
            if (requestedName.isBlank() || requestedName.contains("/") || requestedName.contains("\\") || requestedName.contains("..")) {
                return forbiddenResponse()
            }
            val ext = requestedName.substringAfterLast('.', "").lowercase(Locale.US)
            val mime = allowedMediaMimeTypes[ext] ?: return forbiddenResponse()
            return try {
                val baseDir = BookParserService.mediaDirForBook(context, bookId).canonicalFile
                val resolved = File(baseDir, requestedName).canonicalFile
                if (!resolved.path.startsWith(baseDir.path + File.separator) || !resolved.isFile) {
                    return forbiddenResponse()
                }
                WebResourceResponse(mime, if (ext == "svg") "UTF-8" else null, 200, "OK", corsHeaders, FileInputStream(resolved))
            } catch (_: Exception) {
                forbiddenResponse()
            }
        }

        return forbiddenResponse()
    }

    fun buildLocalHtmlResponse(html: String): WebResourceResponse {
        val bytes = html.toByteArray(Charsets.UTF_8)
        return WebResourceResponse(
            "text/html",
            "UTF-8",
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(bytes)
        )
    }

    private fun forbiddenResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            403,
            "Forbidden",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    private fun resolveCssFontFamily(key: String, isBengali: Boolean): String {
        return when (key) {
            "kalpurush" -> "'Aikya', 'Poppins', sans-serif"
            "aikya" -> "'Aikya', 'Poppins', sans-serif"
            "poppins" -> "'Poppins', 'Aikya', sans-serif"
            "serif" -> "'Tinos', Georgia, 'Aikya', serif"
            "sans" -> "system-ui, -apple-system, 'Aikya', sans-serif"
            "mono" -> "ui-monospace, Menlo, Consolas, 'Aikya', monospace"
            else -> if (isBengali) "'Aikya', 'Poppins', sans-serif" else "'Poppins', 'Aikya', sans-serif"
        }
    }

    private fun buildFallbackHtmlFromPlainText(plain: String, pageNumber: Int): String {
        val trimmed = plain.trim()
        if (trimmed.isBlank()) {
            return """<p class="word-p">No extractable content on Page $pageNumber.</p>"""
        }
        return trimmed.split(Regex("\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n") { para ->
                val escaped = DocxXmlUtils.htmlEscape(para).replace("\n", "<br/>")
                """<p class="word-p">$escaped</p>"""
            }
    }

    /**
     * Single-pass Jsoup DOM processor:
     * 1. Normalizes desktop Word inline styles for clean mobile editorial reading
     *    (removes stretched `text-align: justify` word gaps while keeping center/right,
     *     maps large desktop list/paragraph indents into crisp mobile indentation,
     *     removes consecutive blank spacer paragraphs).
     * 2. Safely applies `<mark>` highlights exclusively to HTML TextNodes (never modifying tags,
     *    attributes, or SVG elements).
     */
    private fun normalizeLayoutAndApplyHighlights(
        fragmentHtml: String,
        userHighlights: List<BookHighlightEntity>,
        searchQuery: String?,
        highlightParagraph: String?
    ): String {
        return try {
            val doc = Jsoup.parseBodyFragment(fragmentHtml)
            doc.outputSettings().prettyPrint(false)

            normalizeEditorialDom(doc.body())

            val cleanSearch = searchQuery?.trim().orEmpty()
            val cleanPara = highlightParagraph?.removePrefix("...")?.removeSuffix("...")?.trim().orEmpty()

            // Apply user highlights
            for (hl in userHighlights) {
                val target = hl.selectedText.trim()
                if (target.length < 2) continue
                val safeHex = DocxXmlUtils.normalizeHexColor(hl.colorHex) ?: "#FDE047"
                highlightFirstTextMatch(
                    root = doc.body(),
                    needle = target,
                    markClass = "user-hl",
                    inlineStyle = "background-color:${safeHex}88;",
                    anchorId = null
                )
            }

            // Apply search / MCQ highlight target
            val searchTarget = when {
                cleanSearch.length >= 2 -> cleanSearch
                cleanPara.length >= 4 -> cleanPara.take(80)
                else -> ""
            }
            if (searchTarget.length >= 2) {
                val matched = highlightFirstTextMatch(
                    root = doc.body(),
                    needle = searchTarget,
                    markClass = "search-hl",
                    inlineStyle = null,
                    anchorId = "search-target"
                )
                if (!matched && cleanPara.length >= 4) {
                    val words = cleanPara.split(Regex("\\s+")).filter { it.length >= 3 }.take(4).joinToString(" ")
                    if (words.length >= 4) {
                        highlightFirstTextMatch(doc.body(), words, "search-hl", null, "search-target")
                    }
                }
            }

            doc.body().html()
        } catch (_: Exception) {
            fragmentHtml
        }
    }

    private fun isHorizontalBlankChar(c: Char): Boolean {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' ||
            c == '\u00A0' || c == '\u2002' || c == '\u2003' ||
            c == '\u2007' || c == '\u2008' || c == '\u2009' ||
            c == '\u200A' || c == '\u200B' || c == '\u3000' || c == '\uFEFF'
    }

    private fun trimLeadingHorizontalSpace(root: Element) {
        fun trimFirst(node: Node): Boolean {
            if (node is TextNode) {
                val raw = node.wholeText
                var idx = 0
                while (idx < raw.length && isHorizontalBlankChar(raw[idx])) {
                    idx++
                }
                if (idx >= raw.length) {
                    node.remove()
                    return false
                }
                if (idx > 0) {
                    node.text(raw.substring(idx))
                }
                return true
            }
            if (node is Element) {
                val tag = node.tagName().lowercase(Locale.US)
                if (tag == "img" || tag == "svg" || tag == "table" || tag == "hr" || tag == "sup" || tag == "sub") {
                    return true
                }
                if (node.hasClass("word-tab") || tag == "br") {
                    node.remove()
                    return false
                }
                val children = node.childNodes().toList()
                for (child in children) {
                    if (trimFirst(child)) {
                        return true
                    }
                }
                node.remove()
                return false
            }
            return false
        }

        val children = root.childNodes().toList()
        for (child in children) {
            if (trimFirst(child)) break
        }
    }

    private fun isHeadlineLikeParagraph(el: Element): Boolean {
        if (el.selectFirst("img, svg, table, hr") != null) return false
        val cleanText = el.text().replace('\u00A0', ' ').trim()
        if (cleanText.length !in 2..95) return false
        if (cleanText.endsWith(".") || cleanText.endsWith("।")) return false
        val rawStyle = el.attr("style").lowercase(Locale.US)
        if (rawStyle.contains("font-weight:bold") || rawStyle.contains("font-weight: bold") ||
            rawStyle.contains("font-weight:700") || rawStyle.contains("font-weight: 700") ||
            rawStyle.contains("font-weight:600") || rawStyle.contains("font-weight: 600")
        ) {
            return true
        }
        val boldChars = el.select("strong, b").sumOf { it.text().replace('\u00A0', ' ').trim().length }
        if (boldChars > 0 && boldChars >= (cleanText.length * 0.8f).toInt()) {
            return true
        }
        if (Regex("""^(?:chapter|unit|lesson|part|module|section|অধ্যায়|অধ্যায়|পরিচ্ছেদ|পাঠ)\b.*""", RegexOption.IGNORE_CASE)
                .matches(cleanText)
        ) {
            return true
        }
        return false
    }

    private fun normalizeEditorialDom(body: Element) {
        val allElements = body.allElements.toList()
        for (el in allElements) {
            if (el === body) continue
            val tag = el.tagName().lowercase(Locale.US)
            if (tag == "svg" || tag == "style" || tag == "script") continue

            // Remove completely empty spacer paragraphs that create uneven vertical holes
            if (tag == "p" && el.hasClass("word-p")) {
                val textOnly = el.text().replace("\u00A0", "").trim()
                val hasVisualChild = el.selectFirst("img, svg, table, hr") != null
                if (textOnly.isEmpty() && !hasVisualChild) {
                    el.remove()
                    continue
                }
            }

            if (tag == "img" && !el.hasAttr("loading")) {
                el.attr("loading", "lazy")
            }

            // Strip legacy HTML <font face="..."> attributes that override formal Bangla typography
            if (tag == "font" && el.hasAttr("face")) {
                el.removeAttr("face")
            }

            val isCodeOrMath = el.hasClass("word-code") || el.hasClass("word-math-inline") || el.hasClass("word-math-block")
            val isListItem = el.hasClass("word-li")
            val isExplicitHeading = tag in setOf("h1", "h2", "h3", "h4", "h5", "h6") ||
                el.hasClass("word-doc-title") || el.hasClass("word-doc-subtitle")
            val isParagraph = tag == "p"
            val isTableCell = tag == "td" || tag == "th" || el.parents().any { it.tagName().equals("td", true) || it.tagName().equals("th", true) }
            val isHeadlineParagraph = isParagraph && !isTableCell && isHeadlineLikeParagraph(el)
            val isHeading = isExplicitHeading || isHeadlineParagraph

            // Trim accidental leading tabs (<span class="word-tab">), &nbsp;, and spaces on headings, paragraphs, and list bodies
            if (isHeading || (isParagraph && !isCodeOrMath) || el.hasClass("word-li-body")) {
                trimLeadingHorizontalSpace(el)
            }

            val rawStyle = el.attr("style")
            if (rawStyle.isBlank()) continue

            // Detect hanging indent (negative text-indent paired with positive margin-left)
            val declarations = rawStyle.split(';').mapNotNull { part ->
                val colonIdx = part.indexOf(':')
                if (colonIdx <= 0) return@mapNotNull null
                val prop = part.substring(0, colonIdx).trim().lowercase(Locale.US)
                val value = part.substring(colonIdx + 1).trim()
                if (prop.isEmpty() || value.isEmpty()) null else prop to value
            }
            val hasNegativeTextIndent = declarations.any { (p, v) ->
                p == "text-indent" && (parseCssPoints(v) ?: 0f) < 0f
            }

            val cleanedDeclarations = mutableListOf<String>()
            for ((prop, value) in declarations) {
                when (prop) {
                    "font-family" -> {
                        // Strip embedded desktop/Word font families (e.g. SutonnyMJ, Sonar Bangla, Vrinda, Calibri)
                        // so the reader's formal Bangla Aikya/Poppins typography applies uniformly to regular & bold text.
                        if (isCodeOrMath) {
                            cleanedDeclarations.add("$prop:$value")
                        }
                    }
                    "text-align" -> {
                        val lowerVal = value.lowercase(Locale.US)
                        // Drop ugly Word full-justification that creates huge word gaps on phones;
                        // preserve intentional center / right / end alignment.
                        if (lowerVal == "justify" || lowerVal == "both" || lowerVal == "distribute") {
                            continue
                        }
                        cleanedDeclarations.add("$prop:$value")
                    }
                    "padding-left" -> {
                        if (isHeading) {
                            // Keep callout box padding only if styled as a box; otherwise keep headings flush left
                            if (el.hasClass("word-box")) {
                                cleanedDeclarations.add("padding-left:12px")
                            }
                        } else if (isListItem) {
                            val liBody = el.selectFirst(".word-li-body")
                            if (liBody != null && isHeadlineLikeParagraph(liBody)) {
                                cleanedDeclarations.add("padding-left:0px")
                            } else {
                                val pt = parseCssPoints(value)
                                if (pt != null) {
                                    val normalizedPx = when {
                                        pt <= 28f -> 4
                                        pt <= 56f -> 18
                                        pt <= 84f -> 30
                                        else -> 42
                                    }
                                    cleanedDeclarations.add("padding-left:${normalizedPx}px")
                                } else {
                                    cleanedDeclarations.add("$prop:$value")
                                }
                            }
                        } else if (isParagraph && !el.hasClass("word-box")) {
                            continue
                        } else {
                            cleanedDeclarations.add("$prop:$value")
                        }
                    }
                    "margin-left" -> {
                        if (isHeading || (isParagraph && hasNegativeTextIndent)) {
                            // Keep headings and hanging-indent paragraphs crisp and flush with the editorial margin
                            continue
                        } else if (isParagraph || isListItem) {
                            val pt = parseCssPoints(value)
                            if (pt != null) {
                                if (pt <= 10f) continue
                                val cappedPx = (pt * 0.45f).toInt().coerceIn(8, 24)
                                cleanedDeclarations.add("margin-left:${cappedPx}px")
                            } else if (!value.equals("auto", ignoreCase = true)) {
                                cleanedDeclarations.add("$prop:$value")
                            }
                        } else {
                            cleanedDeclarations.add("$prop:$value")
                        }
                    }
                    "margin-right" -> {
                        if ((isParagraph || isHeading || isListItem) && !value.equals("auto", ignoreCase = true)) {
                            // Strip desktop right-column indents on mobile text blocks
                            continue
                        }
                        cleanedDeclarations.add("$prop:$value")
                    }
                    "text-indent" -> {
                        if (isHeading) {
                            // Headlines never take a first-line indent gap on the left
                            continue
                        }
                        if (isParagraph || isListItem) {
                            val pt = parseCssPoints(value)
                            if (pt != null && (pt < 0f || pt > 20f)) {
                                continue
                            }
                        }
                        cleanedDeclarations.add("$prop:$value")
                    }
                    "line-height" -> {
                        // Let the reader's unified comfortable line-height govern body & lists
                        if ((isParagraph || isListItem) && !isTableCell) {
                            continue
                        }
                        cleanedDeclarations.add("$prop:$value")
                    }
                    else -> cleanedDeclarations.add("$prop:$value")
                }
            }

            if (cleanedDeclarations.isEmpty()) {
                el.removeAttr("style")
            } else {
                el.attr("style", cleanedDeclarations.joinToString("; ") + ";")
            }
        }
    }

    private fun parseCssPoints(rawValue: String): Float? {
        val v = rawValue.trim().lowercase(Locale.US)
        return when {
            v.endsWith("pt") -> v.removeSuffix("pt").trim().toFloatOrNull()
            v.endsWith("px") -> v.removeSuffix("px").trim().toFloatOrNull()?.times(0.75f)
            v.endsWith("em") -> v.removeSuffix("em").trim().toFloatOrNull()?.times(12f)
            v.endsWith("rem") -> v.removeSuffix("rem").trim().toFloatOrNull()?.times(12f)
            v.endsWith("in") -> v.removeSuffix("in").trim().toFloatOrNull()?.times(72f)
            v.endsWith("cm") -> v.removeSuffix("cm").trim().toFloatOrNull()?.times(28.35f)
            v.endsWith("mm") -> v.removeSuffix("mm").trim().toFloatOrNull()?.times(2.835f)
            else -> null
        }
    }

    private fun highlightFirstTextMatch(
        root: Node,
        needle: String,
        markClass: String,
        inlineStyle: String?,
        anchorId: String?
    ): Boolean {
        val textNodes = mutableListOf<TextNode>()
        fun collect(node: Node) {
            if (node is Element) {
                val tag = node.tagName().lowercase(Locale.US)
                if (tag == "svg" || tag == "style" || tag == "script" || tag == "mark") return
            }
            if (node is TextNode) {
                if (!node.isBlank) textNodes.add(node)
                return
            }
            for (child in node.childNodes()) collect(child)
        }
        collect(root)

        val lowerNeedle = needle.lowercase(Locale.US)
        for (tn in textNodes) {
            val whole = tn.wholeText
            val idx = whole.lowercase(Locale.US).indexOf(lowerNeedle)
            if (idx >= 0) {
                val end = (idx + needle.length).coerceAtMost(whole.length)
                val before = whole.substring(0, idx)
                val matched = whole.substring(idx, end)
                val after = whole.substring(end)

                val idAttr = if (!anchorId.isNullOrBlank()) """ id="$anchorId"""" else ""
                val styleAttr = if (!inlineStyle.isNullOrBlank()) """ style="$inlineStyle"""" else ""
                val replacement = "${DocxXmlUtils.htmlEscape(before)}<mark class=\"$markClass\"$idAttr$styleAttr>${DocxXmlUtils.htmlEscape(matched)}</mark>${DocxXmlUtils.htmlEscape(after)}"
                tn.after(replacement)
                tn.remove()
                return true
            }
        }
        return false
    }

    private fun Color.toCssHex(): String {
        val rgb = this.toArgb() and 0xFFFFFF
        return String.format(Locale.US, "#%06X", rgb)
    }
}
