package com.example.data.parser

import com.example.data.pdf.ArticleRichContentParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.util.concurrent.TimeUnit

data class ParsedArticleItem(
    val title: String,
    val author: String,
    val content: String,
    val sourceUrl: String = "",
    val websiteName: String = "",
    val publishedDate: String = "",
    val faviconUrl: String = "",
    val coverImageUrl: String = ""
)

data class ScannedArticleLink(
    val url: String,
    val title: String,
    val snippet: String = ""
)

data class RssFeedItem(
    val title: String,
    val link: String,
    val author: String = "",
    val pubDate: String = "",
    val description: String = ""
)

data class RssFeedResult(
    val feedTitle: String,
    val feedDescription: String,
    val items: List<RssFeedItem>
)

object ArticleParser {

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Parses articles using Option 1 Markdown format:
     *
     * # Article Title
     * @ Author Name
     *
     * Content paragraph 1...
     * Content paragraph 2...
     *
     * ---
     *
     * # Second Article Title
     * @ Second Author
     *
     * Content...
     */
    private fun startsWithExplicitArticleMarker(sectionText: String): Boolean {
        val firstNonBlank = sectionText.lines().firstOrNull { it.trim().isNotBlank() }?.trim() ?: return false
        return Regex("""^#\s+\S""").containsMatchIn(firstNonBlank) ||
            firstNonBlank.startsWith("[TITLE]", ignoreCase = true) ||
            firstNonBlank.startsWith("Title:", ignoreCase = true) ||
            (firstNonBlank.startsWith("@") && !firstNonBlank.contains(".com", ignoreCase = true)) ||
            firstNonBlank.startsWith("[AUTHOR]", ignoreCase = true) ||
            firstNonBlank.startsWith("Author:", ignoreCase = true) ||
            firstNonBlank.startsWith("By:", ignoreCase = true)
    }

    fun parseArticles(
        rawText: String,
        fallbackTitle: String = "Untitled Article",
        fallbackAuthor: String = "Anonymous Author"
    ): List<ParsedArticleItem> {
        val normalizedInput = ArticleRichContentParser.normalizePastedFormatting(rawText).trim()
        if (normalizedInput.isEmpty()) return emptyList()

        val hasExplicitArticleTags = Regex("""(?im)^\s*\[/?ARTICLE\]\s*$""").containsMatchIn(normalizedInput)
        val sections = if (hasExplicitArticleTags) {
            normalizedInput.split(Regex("""(?im)^\s*\[/?ARTICLE\]\s*$"""))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        } else {
            val candidateSections = normalizedInput
                .split(Regex("""(?m)^\s*[-=_]{3,}\s*$"""))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (candidateSections.size >= 2 && candidateSections.count { startsWithExplicitArticleMarker(it) } >= 2) {
                candidateSections
            } else {
                listOf(normalizedInput)
            }
        }

        val result = mutableListOf<ParsedArticleItem>()
        val level1TitleRegex = Regex("""^#\s+(.+?)\s*#*$""")

        for (section in sections) {
            val lines = section.lines()
            var extractedTitle: String? = null
            var extractedAuthor: String? = null
            val contentLines = mutableListOf<String>()

            var isContentStarted = false

            for (line in lines) {
                val lineTrimmed = line.trim()

                // 1. Article Title Marker: single "# Title", "[TITLE]...[/TITLE]", or "Title: ..."
                if (!isContentStarted && extractedTitle == null) {
                    val h1Match = level1TitleRegex.matchEntire(lineTrimmed)
                    when {
                        h1Match != null -> {
                            val t = h1Match.groupValues[1].trim()
                                .removeSurrounding("**")
                                .removeSurrounding("__")
                                .trim()
                            if (t.isNotEmpty()) {
                                extractedTitle = t
                                continue
                            }
                        }
                        lineTrimmed.startsWith("[TITLE]", ignoreCase = true) -> {
                            val t = lineTrimmed
                                .replace(Regex("""(?i)^\[TITLE\]"""), "")
                                .replace(Regex("""(?i)\[/TITLE\]$"""), "")
                                .trim()
                            if (t.isNotEmpty()) {
                                extractedTitle = t
                                continue
                            }
                        }
                        lineTrimmed.startsWith("Title:", ignoreCase = true) -> {
                            val t = lineTrimmed.substringAfter(":").trim()
                            if (t.isNotEmpty()) {
                                extractedTitle = t
                                continue
                            }
                        }
                    }
                }

                // 2. Author Marker: "@ Author", "[AUTHOR]...[/AUTHOR]", "Author: ...", or "By: ..."
                if (!isContentStarted && extractedAuthor == null && (
                        (lineTrimmed.startsWith("@") && !lineTrimmed.contains(".com", ignoreCase = true)) ||
                        lineTrimmed.startsWith("[AUTHOR]", ignoreCase = true) ||
                        lineTrimmed.startsWith("Author:", ignoreCase = true) ||
                        lineTrimmed.startsWith("By:", ignoreCase = true)
                    )) {
                    val a = when {
                        lineTrimmed.startsWith("@") -> lineTrimmed.removePrefix("@")
                        lineTrimmed.startsWith("[AUTHOR]", ignoreCase = true) -> lineTrimmed
                            .replace(Regex("""(?i)^\[AUTHOR\]"""), "")
                            .replace(Regex("""(?i)\[/AUTHOR\]$"""), "")
                        else -> lineTrimmed.substringAfter(":")
                    }.trim()
                    if (a.isNotEmpty()) {
                        extractedAuthor = a
                    }
                    continue
                }

                // Skip tag lines if user happened to include any legacy tags
                if (lineTrimmed.equals("[CONTENT]", ignoreCase = true) ||
                    lineTrimmed.equals("[/CONTENT]", ignoreCase = true) ||
                    lineTrimmed.startsWith("[TAGS]", ignoreCase = true) ||
                    (!isContentStarted && lineTrimmed.startsWith("+") && !lineTrimmed.startsWith("+ "))
                ) {
                    continue
                }

                // First non-empty, non-marker line marks content start
                if (lineTrimmed.isNotEmpty()) {
                    isContentStarted = true
                }
                contentLines.add(line)
            }

            val rawContent = contentLines.joinToString("\n").trim()
            if (rawContent.isNotEmpty() || extractedTitle != null) {
                val finalTitle = when {
                    !extractedTitle.isNullOrBlank() -> extractedTitle
                    sections.size == 1 && fallbackTitle.isNotBlank() -> fallbackTitle
                    else -> {
                        val firstPlainLine = ArticleRichContentParser
                            .toCleanReaderText(rawContent)
                            .lines()
                            .firstOrNull { it.isNotBlank() }
                            ?: "Untitled Article"
                        if (firstPlainLine.length <= 80) firstPlainLine else firstPlainLine.take(77) + "..."
                    }
                }
                val finalAuthor = extractedAuthor?.ifBlank { null } ?: fallbackAuthor.ifBlank { "Anonymous Author" }

                result.add(
                    ParsedArticleItem(
                        title = finalTitle,
                        author = finalAuthor,
                        content = rawContent.ifBlank { finalTitle }
                    )
                )
            }
        }

        return result
    }

    /**
     * Extracts Google Docs TXT export URL from a Google Docs link or document ID
     */
    fun getGoogleDocsExportUrl(input: String): String {
        val trimmed = input.trim()
        val docIdMatch = Regex("""/document/d/([a-zA-Z0-9_-]+)""").find(trimmed)
        val docId = docIdMatch?.groupValues?.get(1) ?: trimmed
        return "https://docs.google.com/document/d/$docId/export?format=txt"
    }

    /**
     * Downloads the plain text content of a Google Doc using OkHttp.
     * Note: The document must be shared as "Anyone with the link can view".
     */
    suspend fun fetchGoogleDocText(urlOrId: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val exportUrl = "${getGoogleDocsExportUrl(urlOrId)}&_cb=${System.currentTimeMillis()}"
            val request = Request.Builder()
                .url(exportUrl)
                .cacheControl(CacheControl.Builder().noCache().noStore().build())
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                .header("Cache-Control", "no-cache, no-store, max-age=0")
                .header("Pragma", "no-cache")
                .build()

            val response = httpClient.newCall(request).execute()
            if (response.isSuccessful) {
                val body = response.body?.string() ?: ""
                if (body.contains("<!DOCTYPE html", ignoreCase = true) &&
                    (body.contains("Sign in - Google Accounts", ignoreCase = true) || body.contains("accounts.google.com", ignoreCase = true))
                ) {
                    Result.failure(Exception("Document is private. Please set Google Doc link sharing to 'Anyone with the link can view'."))
                } else if (body.isBlank()) {
                    Result.failure(Exception("Document appears to be empty."))
                } else {
                    Result.success(body)
                }
            } else {
                Result.failure(Exception("HTTP Error ${response.code}: Could not fetch Google Doc. Check link permission."))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Failed to connect to Google Doc"))
        }
    }

    /**
     * Extracts article title, author, and readable paragraphs from any web article link or Google Doc URL.
     */
    suspend fun fetchWebArticle(urlInput: String): Result<ParsedArticleItem> = withContext(Dispatchers.IO) {
        try {
            var url = urlInput.trim()
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                url = "https://$url"
            }

            // Route Google Docs links to Google Docs plain-text handler
            if (url.contains("docs.google.com/document", ignoreCase = true)) {
                val docResult = fetchGoogleDocText(url)
                return@withContext docResult.mapCatching { docText ->
                    val parsed = parseArticles(docText)
                    if (parsed.isNotEmpty()) parsed.first()
                    else throw Exception("No article content found in Google Doc.")
                }
            }

            val request = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.Builder().noCache().noStore().build())
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Cache-Control", "no-cache, no-store, max-age=0")
                .build()

            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                return@withContext Result.failure(Exception("HTTP Error ${response.code}: Could not load article."))
            }

            val html = response.body?.string() ?: ""
            if (html.isBlank()) {
                return@withContext Result.failure(Exception("The webpage is empty."))
            }

            val doc = Jsoup.parse(html, url)

            val hostName = try {
                URI(url).host?.removePrefix("www.") ?: "Web Source"
            } catch (_: Exception) {
                "Web Source"
            }

            // Extract Website Name, Published Date, Favicon & Cover Image BEFORE stripping head/chrome
            val websiteName = doc.select("meta[property=og:site_name]").attr("content").trim()
                .ifBlank { doc.select("meta[name=application-name]").attr("content").trim() }
                .ifBlank { hostName }

            val rawDate = doc.select("meta[property=article:published_time]").attr("content")
                .ifBlank { doc.select("meta[name=pubdate], meta[name=publishdate], meta[name=date], meta[property=og:updated_time]").attr("content") }
                .ifBlank { doc.select("time[datetime]").firstOrNull()?.attr("datetime") ?: "" }
                .ifBlank { doc.select("time").firstOrNull()?.text() ?: "" }
            val publishedDate = normalizeArticleDate(rawDate)

            val rawFavicon = listOf(
                doc.select("link[rel=apple-touch-icon]").firstOrNull()?.absUrl("href").orEmpty(),
                doc.select("link[rel=icon]").firstOrNull()?.absUrl("href").orEmpty(),
                doc.select("link[rel=\"shortcut icon\"]").firstOrNull()?.absUrl("href").orEmpty()
            ).firstOrNull { it.startsWith("http", ignoreCase = true) }
                ?: if (hostName.contains(".")) "https://www.google.com/s2/favicons?domain=$hostName&sz=64" else ""

            val coverImageUrl = doc.select("meta[property=og:image]").firstOrNull()?.absUrl("content")
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: doc.select("meta[name=twitter:image]").firstOrNull()?.absUrl("content")
                    ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: ""

            // Strip out navigation, scripts, ads, footers, share tools, tag clouds, mailto/email widgets, etc.
            doc.select(
                "script, style, noscript, nav, header, footer, aside, form, svg, iframe, button, " +
                    ".ad, .ads, .advertisement, .cookie, .banner, .social-share, .share-tools, .sharebar, .share-links, " +
                    ".tags, .tag-list, .article-tags, .story-tags, .topics, .topic-list, .comments, #comments, " +
                    ".menu, .sidebar, .author-bio, .newsletter, .newsletter-signup, .editorial-note, .recirc, .related-stories, " +
                    "[rel=tag], [role=navigation], [role=banner], [role=complementary], [role=button], a[href^=mailto:]"
            ).not("html, body, main, article, [role=main]").remove()

            // 1. Extract Title
            val rawTitle = doc.select("meta[property=og:title]").attr("content").ifBlank {
                doc.select("h1").firstOrNull()?.text()?.ifBlank { null } ?: doc.title()
            }
            val cleanTitle = rawTitle.replace(Regex("""\s*[-|–—•]\s*[^|–—•]+$"""), "").trim().ifBlank { "Imported Article" }

            // 2. Extract Author
            val rawAuthor = doc.select("meta[name=author]").attr("content").ifBlank {
                doc.select("meta[property=article:author]").attr("content").ifBlank {
                    doc.select("meta[name=twitter:creator]").attr("content").ifBlank {
                        doc.select("[rel=author], .author, .byline, .author-name").firstOrNull()?.text()
                    }
                }
            }
            val cleanAuthor = rawAuthor?.trim()?.takeIf { it.isNotBlank() && it.length < 60 } ?: websiteName

            // 3. Extract Rich Content (Headings, Paragraphs with Links, Lists, Blockquotes, Images)
            val wikiContent = doc.select(".mw-parser-output").firstOrNull()
            val container = wikiContent ?: doc.select("article, [role=main], main, .article-body, .post-content, .entry-content, .story-body, #content, .content").firstOrNull() ?: doc.body()

            val richBlocks = mutableListOf<String>()
            val seenImages = HashSet<String>()
            if (coverImageUrl.isNotBlank()) seenImages.add(coverImageUrl)

            val blockElements = container.select("h2, h3, h4, h5, p, ul, ol, blockquote, figure, table")
            for (el in blockElements) {
                val tag = el.tagName().lowercase()
                if (tag != "table" && el.parents().any { it.tagName().lowercase() in setOf("blockquote", "li", "figure", "table", "td", "th") }) {
                    continue
                }
                when (tag) {
                    "h2" -> {
                        val txt = el.text().trim()
                        if (txt.length >= 3) richBlocks.add("## $txt")
                    }
                    "h3", "h4", "h5" -> {
                        val txt = el.text().trim()
                        if (txt.length >= 3) richBlocks.add("### $txt")
                    }
                    "blockquote" -> {
                        val txt = formatInlineWithLinks(el).trim()
                        if (txt.length >= 12) richBlocks.add("> $txt")
                    }
                    "table" -> {
                        if (el.parents().any { it.tagName().equals("table", ignoreCase = true) }) continue
                        val rowEls = el.select("> thead > tr, > tbody > tr, > tr")
                        val tableRows = rowEls.map { tr ->
                            tr.select("> th, > td").map { cell ->
                                formatInlineWithLinks(cell).replace(Regex("""\s+"""), " ").trim()
                            }
                        }.filter { cells -> cells.any { it.isNotBlank() } }
                        val maxCols = tableRows.maxOfOrNull { it.size } ?: 0
                        if (tableRows.size >= 2 && maxCols >= 2) {
                            richBlocks.add(
                                ArticleRichContentParser.formatRowsAsMarkdownTable(
                                    headers = tableRows.first(),
                                    rows = tableRows.drop(1)
                                )
                            )
                        }
                    }
                    "ul" -> {
                        val listContextAttr = "${el.className()} ${el.id()} ${el.attr("aria-label")} ${el.parent()?.className().orEmpty()} ${el.parent()?.id().orEmpty()}".lowercase()
                        val isChromeList = Regex("""\b(share|social|tags?|topics?|tools|actions|toolbar|breadcrumb|newsletter|related)\b""")
                            .containsMatchIn(listContextAttr)
                        if (isChromeList) continue

                        val rawItems = el.select("> li").mapNotNull { li ->
                            val t = formatInlineWithLinks(li).trim()
                            if (t.length >= 2) t else null
                        }
                        if (rawItems.isEmpty()) continue

                        val shareHits = rawItems.count { ArticleRichContentParser.isShareOrSocialItem(it) }
                        val allShortLabels = rawItems.all { item ->
                            val plain = item.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1").trim()
                            plain.length <= 40 && !plain.endsWith('.') && plain.split(Regex("""\s+""")).size <= 3
                        }
                        if (shareHits >= 1 && allShortLabels) continue

                        val cleanItems = rawItems
                            .filterNot { ArticleRichContentParser.isShareOrSocialItem(it) }
                            .filter { it.length >= 3 }
                            .map { "• $it" }
                        if (cleanItems.isNotEmpty()) richBlocks.add(cleanItems.joinToString("\n"))
                    }
                    "ol" -> {
                        val items = el.select("> li").mapIndexedNotNull { idx, li ->
                            val t = formatInlineWithLinks(li).trim()
                            if (t.length >= 3 && !ArticleRichContentParser.isShareOrSocialItem(t)) "${idx + 1}. $t" else null
                        }
                        if (items.isNotEmpty()) richBlocks.add(items.joinToString("\n"))
                    }
                    "figure" -> {
                        val imgEl = el.select("img").firstOrNull()
                        val imgSrc = extractValidImageUrl(imgEl)
                        if (!imgSrc.isNullOrBlank() && seenImages.add(imgSrc) && seenImages.size <= 6) {
                            val caption = el.select("figcaption").text().trim()
                                .ifBlank { imgEl?.attr("alt")?.trim().orEmpty() }
                            richBlocks.add("![${caption.replace("[", "").replace("]", "")}]($imgSrc)")
                        }
                    }
                    "p" -> {
                        val pContextAttr = "${el.className()} ${el.id()} ${el.parent()?.className().orEmpty()}".lowercase()
                        if (Regex("""\b(share|social|tags?|newsletter|editorial-note|disclaimer|copyright|recirc)\b""")
                                .containsMatchIn(pContextAttr)
                        ) {
                            continue
                        }
                        // Also check inline image inside paragraph
                        val imgEl = el.select("img").firstOrNull()
                        val imgSrc = extractValidImageUrl(imgEl)
                        if (!imgSrc.isNullOrBlank() && seenImages.add(imgSrc) && seenImages.size <= 6) {
                            val caption = imgEl?.attr("alt")?.trim().orEmpty()
                            richBlocks.add("![${caption.replace("[", "").replace("]", "")}]($imgSrc)")
                        }
                        val formatted = formatInlineWithLinks(el).trim()
                        if (formatted.length >= 20 && !ArticleRichContentParser.isNoiseParagraph(formatted)) {
                            richBlocks.add(formatted)
                        }
                    }
                }
            }

            val content = if (richBlocks.isNotEmpty()) {
                richBlocks.joinToString("\n\n")
            } else {
                val fallbackParas = container.select("p, h2, h3, blockquote")
                    .map { it.text().trim() }
                    .filter { it.length >= 25 }
                if (fallbackParas.isNotEmpty()) fallbackParas.joinToString("\n\n")
                else container.text().trim()
            }

            if (content.length < 60) {
                return@withContext Result.failure(Exception("Could not extract readable article text from this page."))
            }

            Result.success(
                ParsedArticleItem(
                    title = cleanTitle,
                    author = cleanAuthor,
                    content = content,
                    sourceUrl = url,
                    websiteName = websiteName,
                    publishedDate = publishedDate,
                    faviconUrl = rawFavicon,
                    coverImageUrl = coverImageUrl
                )
            )
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Failed to extract article from link."))
        }
    }

    private fun extractValidImageUrl(img: org.jsoup.nodes.Element?): String? {
        if (img == null) return null
        val candidates = listOf(
            img.absUrl("src"),
            img.absUrl("data-src"),
            img.absUrl("data-lazy-src")
        )
        val url = candidates.firstOrNull {
            it.startsWith("http", ignoreCase = true) &&
                !it.contains("avatar", ignoreCase = true) &&
                !it.contains("icon", ignoreCase = true) &&
                !it.contains("logo", ignoreCase = true) &&
                !it.contains("1x1", ignoreCase = true) &&
                !it.endsWith(".svg", ignoreCase = true)
        }
        return url
    }

    private fun formatInlineWithLinks(el: org.jsoup.nodes.Element): String {
        val sb = StringBuilder()
        for (node in el.childNodes()) {
            when (node) {
                is org.jsoup.nodes.TextNode -> sb.append(node.text())
                is org.jsoup.nodes.Element -> {
                    val tag = node.tagName().lowercase()
                    if (tag == "a") {
                        val linkText = node.text().trim()
                        val href = node.absUrl("href").trim()
                        val hrefLower = href.lowercase()
                        val isChromeHref = hrefLower.startsWith("mailto:") ||
                            hrefLower.contains("javascript:") ||
                            hrefLower.contains("/tag/") ||
                            hrefLower.contains("/tags/") ||
                            hrefLower.contains("facebook.com/sharer") ||
                            hrefLower.contains("twitter.com/intent") ||
                            hrefLower.contains("flipboard.com/bookmarklet")
                        if (linkText.isNotBlank() &&
                            href.startsWith("http", ignoreCase = true) &&
                            !isChromeHref &&
                            linkText.length in 2..80
                        ) {
                            sb.append("[").append(linkText).append("](").append(href).append(")")
                        } else {
                            sb.append(node.text())
                        }
                    } else if (tag == "br") {
                        sb.append("\n")
                    } else {
                        sb.append(formatInlineWithLinks(node))
                    }
                }
            }
        }
        return sb.toString().replace(Regex("""[ \t]+"""), " ")
    }

    private fun normalizeArticleDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val isoPrefix = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(trimmed)
        if (isoPrefix != null) {
            return try {
                val sdfIn = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                val sdfOut = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US)
                val dt = sdfIn.parse(isoPrefix.value)
                if (dt != null) sdfOut.format(dt) else isoPrefix.value
            } catch (_: Exception) {
                isoPrefix.value
            }
        }
        return trimmed.take(32)
    }

    /**
     * Scans a website homepage, blog, or category listing page for multiple article links.
     */
    suspend fun scanPageForArticles(pageUrlInput: String): Result<List<ScannedArticleLink>> = withContext(Dispatchers.IO) {
        try {
            var pageUrl = pageUrlInput.trim()
            if (!pageUrl.startsWith("http://", ignoreCase = true) && !pageUrl.startsWith("https://", ignoreCase = true)) {
                pageUrl = "https://$pageUrl"
            }

            val request = Request.Builder()
                .url(pageUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                return@withContext Result.failure(Exception("HTTP Error ${response.code}: Could not load page."))
            }

            val html = response.body?.string() ?: ""
            if (html.isBlank()) {
                return@withContext Result.failure(Exception("The webpage is empty."))
            }

            val doc = Jsoup.parse(html, pageUrl)

            // Remove headers, navs, footers, sidebars, ads, scripts
            doc.select("script, style, noscript, nav, header, footer, aside, form, svg, iframe, .ad, .ads, .advertisement, .cookie, .banner, .social-share, .comments, #comments, .menu, .sidebar, [role=navigation], [role=banner]").remove()

            val baseUri = try { URI(pageUrl) } catch (_: Exception) { null }
            val baseHost = baseUri?.host?.removePrefix("www.")?.lowercase() ?: ""

            val ignoredKeywords = setOf(
                "read more", "click here", "learn more", "continue reading", "sign in", "log in",
                "subscribe", "privacy", "terms", "cookies", "about us", "contact", "home",
                "next", "previous", "share", "view all", "load more", "comments"
            )

            val ignoredUrlPatterns = listOf(
                "/tag/", "/tags/", "/category/", "/categories/", "/author/", "/users/",
                "/search", "/privacy", "/terms", "/about", "/contact", "/login", "/signup",
                "/register", "/subscribe", "/feed", "/rss", ".jpg", ".png", ".pdf", ".mp4",
                "/wp-login", "/wp-admin", "/cart", "/checkout"
            )

            val candidateLinks = doc.select("article a[href], h1 a[href], h2 a[href], h3 a[href], h4 a[href], [class*=story] a[href], [class*=post] a[href], [class*=article] a[href], [class*=card] a[href], main a[href], body a[href]")

            val seenUrls = mutableSetOf<String>()
            val articles = mutableListOf<ScannedArticleLink>()

            for (linkEl in candidateLinks) {
                val rawHref = linkEl.attr("href").trim()
                if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:") || rawHref.startsWith("mailto:")) {
                    continue
                }

                val absUrl = try {
                    linkEl.absUrl("href").trim()
                } catch (_: Exception) { "" }

                if (absUrl.isBlank() || !absUrl.startsWith("http", ignoreCase = true)) continue

                // Clean URL by stripping fragments and tracking query params
                val cleanUrl = absUrl.substringBefore("#").replace(Regex("""[?&](utm_[^&]+|ref=[^&]+|source=[^&]+)"""), "")

                // Domain check: ensure it matches host or subdomain
                val linkUri = try { URI(cleanUrl) } catch (_: Exception) { null }
                val linkHost = linkUri?.host?.removePrefix("www.")?.lowercase() ?: ""
                if (baseHost.isNotBlank() && !linkHost.contains(baseHost) && !baseHost.contains(linkHost)) {
                    continue
                }

                // Check URL path against ignored patterns
                val path = linkUri?.path?.lowercase() ?: ""
                if (path.length <= 1 || ignoredUrlPatterns.any { path.contains(it) }) {
                    continue
                }

                // Extract and clean headline title
                var title = linkEl.text().trim()
                if (title.isBlank() || title.length < 12) {
                    val childHeading = linkEl.select("h1, h2, h3, h4, [class*=title], [class*=headline]").firstOrNull()
                    if (childHeading != null) {
                        title = childHeading.text().trim()
                    }
                }
                if (title.isBlank()) {
                    title = linkEl.attr("title").trim()
                }

                val lowerTitle = title.lowercase()
                if (title.length < 12 || title.length > 250 || ignoredKeywords.contains(lowerTitle)) {
                    continue
                }

                // Normalize title
                val cleanTitle = title.replace(Regex("""\s*[-|–—•]\s*[^|–—•]+$"""), "").trim()

                if (seenUrls.add(cleanUrl)) {
                    articles.add(ScannedArticleLink(url = cleanUrl, title = cleanTitle))
                    if (articles.size >= 40) break
                }
            }

            if (articles.isEmpty()) {
                Result.failure(Exception("No individual article links found on this page. Try an RSS feed or direct links."))
            } else {
                Result.success(articles)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Failed to scan page."))
        }
    }

    /**
     * Parses an RSS (2.0) or Atom (1.0) feed and returns article items.
     */
    suspend fun fetchRssFeed(feedUrlInput: String): Result<RssFeedResult> = withContext(Dispatchers.IO) {
        try {
            var feedUrl = feedUrlInput.trim()
            if (!feedUrl.startsWith("http://", ignoreCase = true) && !feedUrl.startsWith("https://", ignoreCase = true)) {
                feedUrl = "https://$feedUrl"
            }

            val request = Request.Builder()
                .url(feedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, text/html;q=0.9")
                .build()

            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                return@withContext Result.failure(Exception("HTTP Error ${response.code}: Could not load RSS feed."))
            }

            val rawBody = response.body?.string() ?: ""
            if (rawBody.isBlank()) {
                return@withContext Result.failure(Exception("The RSS feed response is empty."))
            }

            // Check if user entered a regular HTML webpage that links to an RSS feed
            if (rawBody.contains("<html", ignoreCase = true) && !rawBody.contains("<rss", ignoreCase = true) && !rawBody.contains("<feed", ignoreCase = true)) {
                val htmlDoc = Jsoup.parse(rawBody, feedUrl)
                val rssLinkEl = htmlDoc.select("link[type=application/rss+xml], link[type=application/atom+xml]").firstOrNull()
                if (rssLinkEl != null) {
                    val linkedRss = rssLinkEl.absUrl("href")
                    if (linkedRss.isNotBlank() && linkedRss != feedUrl) {
                        return@withContext fetchRssFeed(linkedRss)
                    }
                }
            }

            val xmlDoc = Jsoup.parse(rawBody, feedUrl, org.jsoup.parser.Parser.xmlParser())

            val items = mutableListOf<RssFeedItem>()

            // Case 1: RSS 2.0 (<rss><channel><item>...)
            val rssItems = xmlDoc.select("channel > item, item")
            if (rssItems.isNotEmpty()) {
                val feedTitle = xmlDoc.select("channel > title").firstOrNull()?.text()?.trim() ?: "RSS Feed"
                val feedDesc = xmlDoc.select("channel > description").firstOrNull()?.text()?.trim() ?: ""

                for (item in rssItems.take(30)) {
                    val title = item.select("title").firstOrNull()?.text()?.trim() ?: ""
                    val link = item.select("link").firstOrNull()?.text()?.trim()
                        ?: item.select("guid[isPermaLink=true]").firstOrNull()?.text()?.trim()
                        ?: ""
                    val author = item.select("dc|creator, author").firstOrNull()?.text()?.trim() ?: ""
                    val pubDate = item.select("pubDate").firstOrNull()?.text()?.trim() ?: ""
                    val rawDesc = item.select("description").firstOrNull()?.text() ?: ""
                    val cleanDesc = Jsoup.parse(rawDesc).text().trim()

                    if (title.isNotBlank() && link.isNotBlank()) {
                        items.add(
                            RssFeedItem(
                                title = title,
                                link = link,
                                author = author,
                                pubDate = pubDate,
                                description = cleanDesc.take(240)
                            )
                        )
                    }
                }
                return@withContext Result.success(RssFeedResult(feedTitle, feedDesc, items))
            }

            // Case 2: Atom 1.0 (<feed><entry>...)
            val atomEntries = xmlDoc.select("feed > entry, entry")
            if (atomEntries.isNotEmpty()) {
                val feedTitle = xmlDoc.select("feed > title").firstOrNull()?.text()?.trim() ?: "Atom Feed"
                val feedDesc = xmlDoc.select("feed > subtitle").firstOrNull()?.text()?.trim() ?: ""

                for (entry in atomEntries.take(30)) {
                    val title = entry.select("title").firstOrNull()?.text()?.trim() ?: ""
                    val link = entry.select("link[rel=alternate]").attr("href").ifBlank {
                        entry.select("link").attr("href")
                    }.trim()
                    val author = entry.select("author > name").firstOrNull()?.text()?.trim() ?: ""
                    val pubDate = entry.select("published, updated").firstOrNull()?.text()?.trim() ?: ""
                    val rawSummary = entry.select("summary, content").firstOrNull()?.text() ?: ""
                    val cleanSummary = Jsoup.parse(rawSummary).text().trim()

                    if (title.isNotBlank() && link.isNotBlank()) {
                        items.add(
                            RssFeedItem(
                                title = title,
                                link = link,
                                author = author,
                                pubDate = pubDate,
                                description = cleanSummary.take(240)
                            )
                        )
                    }
                }
                return@withContext Result.success(RssFeedResult(feedTitle, feedDesc, items))
            }

            Result.failure(Exception("Could not find standard RSS or Atom articles in this feed."))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Failed to load RSS feed."))
        }
    }

    /**
     * Concurrently extracts full article contents from a list of URLs with progress callback.
     */
    suspend fun fetchBulkWebArticles(
        urls: List<String>,
        onProgress: ((current: Int, total: Int, currentTitle: String) -> Unit)? = null
    ): List<ParsedArticleItem> = withContext(Dispatchers.IO) {
        val cleanUrls = urls.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanUrls.isEmpty()) return@withContext emptyList()

        val results = mutableListOf<ParsedArticleItem>()
        val semaphore = Semaphore(3) // Politeness limit: 3 concurrent requests

        cleanUrls.mapIndexed { idx, url ->
            async {
                semaphore.withPermit {
                    val fetchResult = fetchWebArticle(url)
                    fetchResult.onSuccess { item ->
                        synchronized(results) {
                            results.add(item)
                        }
                        onProgress?.invoke(idx + 1, cleanUrls.size, item.title)
                    }.onFailure {
                        onProgress?.invoke(idx + 1, cleanUrls.size, "Failed: $url")
                    }
                }
            }
        }.awaitAll()

        results
    }
}

data class SharedArticleDraft(
    val url: String = "",
    val rawText: String = "",
    val suggestedTitle: String = "",
    val isUrlShare: Boolean = false,
    val errorMessage: String? = null
)

object SharedArticleIntentParser {
    private val httpUrlRegex = Regex("""https?://[^\s<>"'\[\]]+""", RegexOption.IGNORE_CASE)
    private val wwwUrlRegex = Regex("""\bwww\.[a-z0-9.-]+\.[a-z]{2,}[^\s<>"'\[\]]*""", RegexOption.IGNORE_CASE)

    fun parse(sharedText: String?, sharedSubject: String? = null): SharedArticleDraft? {
        val raw = sharedText?.trim().orEmpty()
        val subject = sharedSubject?.trim().orEmpty()
        if (raw.isBlank() && subject.isBlank()) return null

        val rawMatch = httpUrlRegex.find(raw)?.value ?: wwwUrlRegex.find(raw)?.value
        if (rawMatch != null) {
            val cleanedUrl = trimTrailingUrlPunctuation(rawMatch)
            val normalizedUrl = if (
                cleanedUrl.startsWith("http://", ignoreCase = true) ||
                cleanedUrl.startsWith("https://", ignoreCase = true)
            ) {
                cleanedUrl
            } else {
                "https://$cleanedUrl"
            }

            val remainder = raw.replace(rawMatch, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trim('-', '|', ':', '–', '—', '•')
                .trim()

            // Treat as a URL article share when the shared text is purely a link or a short headline + link
            if (remainder.length <= 220) {
                val titleHint = subject.ifBlank {
                    remainder.takeIf { it.length in 3..140 && !it.startsWith("http", ignoreCase = true) }.orEmpty()
                }
                return SharedArticleDraft(
                    url = normalizedUrl,
                    rawText = raw,
                    suggestedTitle = titleHint,
                    isUrlShare = true
                )
            }
        }

        val fallbackContent = raw.ifBlank { subject }
        return SharedArticleDraft(
            url = "",
            rawText = fallbackContent,
            suggestedTitle = if (raw.isNotBlank()) subject else "",
            isUrlShare = false
        )
    }

    private fun trimTrailingUrlPunctuation(candidate: String): String {
        var result = candidate
        while (result.isNotEmpty()) {
            val last = result.last()
            val shouldTrim = when (last) {
                '.', ',', ';', ':', '!', '?', '"', '\'' -> true
                ')' -> result.count { it == '(' } < result.count { it == ')' }
                ']' -> result.count { it == '[' } < result.count { it == ']' }
                else -> false
            }
            if (shouldTrim) {
                result = result.dropLast(1)
            } else {
                break
            }
        }
        return result
    }
}

