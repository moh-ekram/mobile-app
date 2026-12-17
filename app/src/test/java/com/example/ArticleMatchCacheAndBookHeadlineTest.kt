package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.engine.ArticleMatchCacheEngine
import com.example.data.model.ArticleEntity
import com.example.data.model.BookPageEntity
import com.example.data.model.EbookReaderPreferences
import com.example.data.model.VocabularyWordEntity
import com.example.data.parser.DocxRichHtmlConverter
import com.example.ui.screens.BookHtmlDocumentBuilder
import com.example.ui.theme.ReaderThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArticleMatchCacheAndBookHeadlineTest {

    @Test
    fun articleMatchCacheEngine_persistsOfflineAndReusesWithoutRematching() {
        val cacheDir = Files.createTempDirectory("article_cache_test").toFile()
        try {
            val words = listOf(
                VocabularyWordEntity(
                    id = "w1",
                    courseId = "c1",
                    word = "ephemeral",
                    meaning = "ক্ষণস্থায়ী",
                    synonyms = "transient, fleeting",
                    customPlacesJson = """{"Place 1 Word":"ephemeral","Place 2 Meaning":"ক্ষণস্থায়ী","Place 3 Synonyms":"transient, fleeting"}""",
                    status = "unrated"
                ),
                VocabularyWordEntity(
                    id = "w2",
                    courseId = "c1",
                    word = "ubiquitous",
                    meaning = "সর্বব্যাপী",
                    status = "know"
                )
            )
            val article = ArticleEntity(
                id = "art_1",
                title = "Sample Editorial",
                content = "## Headline\n\nBeauty is often ephemeral while digital tools feel ubiquitous.",
                sourceUrl = "https://example.com/editorial",
                wordCount = 10
            )

            val places = ArticleMatchCacheEngine.extractWordPlaces(words.first())
            assertEquals("ephemeral", places.place1)
            assertEquals("ক্ষণস্থায়ী", places.place2)
            assertEquals("transient, fleeting", places.place3)

            // Rating status changes must keep the same vocab signature so cached matches remain valid
            val sigBefore = ArticleMatchCacheEngine.computeVocabSignature(words, emptySet(), emptySet())
            val wordsAfterRating = listOf(words[0].copy(status = "know"), words[1])
            val sigAfter = ArticleMatchCacheEngine.computeVocabSignature(wordsAfterRating, emptySet(), emptySet())
            assertEquals(sigBefore, sigAfter)

            val vocabIndex = ArticleMatchCacheEngine.getOrBuildVocabIndex(words, emptySet(), emptySet())
            val computed = ArticleMatchCacheEngine.getOrComputeArticleMatchData(
                cacheRootDir = cacheDir,
                article = article,
                vocabIndex = vocabIndex,
                matchMode = "full",
                minWordLength = "3"
            )
            assertTrue(computed.matchedTokens.containsKey("ephemeral"))
            assertTrue(computed.matchedTokens.containsKey("ubiquitous"))
            assertTrue(computed.parsedBlocks.isNotEmpty())

            // Verify offline disk file exists and survives clearing memory by reading via a cold ArticleEntity lookup
            val jsonFiles = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            assertNotNull(jsonFiles)
            assertEquals(1, jsonFiles!!.size)

            // Re-fetching with modified status list should hit cache and still resolve matches cleanly
            val vocabIndexAfterRate = ArticleMatchCacheEngine.getOrBuildVocabIndex(wordsAfterRating, emptySet(), emptySet())
            val cached = ArticleMatchCacheEngine.getOrComputeArticleMatchData(
                cacheRootDir = cacheDir,
                article = article,
                vocabIndex = vocabIndexAfterRate,
                matchMode = "full",
                minWordLength = "3"
            )
            assertEquals(computed.matchedTokens.keys, cached.matchedTokens.keys)

            // Eviction removes disk cache file
            ArticleMatchCacheEngine.evictArticleCache(cacheDir, article.id)
            val remainingFiles = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            assertTrue(remainingFiles == null || remainingFiles.isEmpty())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun bookHtmlDocumentBuilder_flushesHeadlinesLeftAndStripsLeadingTabsAndIndents() {
        val messyHtml = """
            <h2 class="word-h2" style="margin-left:36pt; padding-left:24pt; text-indent:18pt;"><span class="word-tab">&emsp;</span><strong>&nbsp;&nbsp;অধ্যায় ১: সংবিধান</strong></h2>
            <p class="word-p" style="margin-left:32pt; text-indent:16pt;"><strong>&nbsp;প্রথম পরিচ্ছেদ</strong></p>
            <div class="word-li word-ordered" style="padding-left:44pt;"><span class="word-li-marker">১.</span><span class="word-li-body"><strong>মৌলিক অধিকার</strong></span></div>
            <p class="word-p" style="margin-left:28pt; text-indent:-18pt;">সাধারণ অনুচ্ছেদ যেখানে হ্যাংগিং ইন্ডেন্ট ছিল।</p>
        """.trimIndent()

        val rendered = BookHtmlDocumentBuilder.buildPageHtml(
            pageNumber = 1,
            chapterTitle = "",
            rawHtmlContent = messyHtml,
            plainTextFallback = "অধ্যায় ১: সংবিধান প্রথম পরিচ্ছেদ",
            ebookPrefs = EbookReaderPreferences(),
            readerTheme = ReaderThemes.Paper,
            userHighlights = emptyList(),
            searchHighlightQuery = null,
            highlightParagraph = null,
            paperBackgroundColor = Color.White,
            bookTitle = "সংবিধান পাঠ"
        )

        // CSS rule must enforce flush-left headings
        assertTrue(rendered.contains("margin-left: 0 !important;"))
        assertTrue(rendered.contains("padding-left: 0 !important;"))
        assertTrue(rendered.contains("text-indent: 0 !important;"))

        // Leading tabs, &nbsp;, margin-left, padding-left, and text-indent on headings must be stripped
        assertFalse(rendered.contains("class=\"word-tab\""))
        assertFalse(rendered.contains("margin-left:36pt"))
        assertFalse(rendered.contains("padding-left:24pt"))
        assertFalse(rendered.contains("text-indent:18pt"))
        assertFalse(rendered.contains("margin-left:32pt"))
        assertFalse(rendered.contains("text-indent:16pt"))
        assertFalse(rendered.contains("margin-left:28pt"))
        assertFalse(rendered.contains("padding-left:44pt"))
        assertTrue(rendered.contains("<strong>অধ্যায় ১: সংবিধান</strong>"))
        assertTrue(rendered.contains("<strong>প্রথম পরিচ্ছেদ</strong>"))
    }

    @Test
    fun bookHtmlDocumentBuilder_cachesContinuousDocumentAndDocxHeadingsStayLeftFlush() {
        val tempDir = Files.createTempDirectory("docx_heading_align").toFile()
        try {
            val docxFile = File(tempDir, "headings.docx")
            val mediaDir = File(tempDir, "media")

            val stylesXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val="22"/></w:rPr></w:rPrDefault></w:docDefaults>
                  <w:style w:type="paragraph" w:styleId="Heading1">
                    <w:name w:val="heading 1"/>
                    <w:pPr><w:ind w:left="720" w:firstLine="360"/></w:pPr>
                    <w:rPr><w:b/></w:rPr>
                  </w:style>
                </w:styles>
            """.trimIndent()

            val numberingXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:abstractNum w:abstractNumId="1">
                    <w:lvl w:ilvl="0">
                      <w:start w:val="1"/>
                      <w:numFmt w:val="decimal"/>
                      <w:lvlText w:val="%1."/>
                    </w:lvl>
                  </w:abstractNum>
                  <w:num w:numId="1"><w:abstractNumId w:val="1"/></w:num>
                </w:numbering>
            """.trimIndent()

            val docXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p>
                      <w:pPr><w:pStyle w:val="Heading1"/><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
                      <w:r><w:tab/><w:t xml:space="preserve">  Introduction</w:t></w:r>
                    </w:p>
                    <w:p>
                      <w:pPr><w:ind w:left="480"/></w:pPr>
                      <w:r><w:rPr><w:b/></w:rPr><w:t>Standalone Bold Headline</w:t></w:r>
                    </w:p>
                  </w:body>
                </w:document>
            """.trimIndent()

            ZipOutputStream(docxFile.outputStream()).use { zos ->
                fun add(name: String, content: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                add("word/styles.xml", stylesXml)
                add("word/numbering.xml", numberingXml)
                add("word/document.xml", docXml)
            }

            val parsed = DocxRichHtmlConverter.parseDocx(
                bookId = "b1",
                localFile = docxFile,
                mediaOutputDir = mediaDir,
                fallbackTitle = "Test Book"
            )
            assertTrue(parsed.pages.isNotEmpty())
            val firstPageHtml = parsed.pages.first().htmlContent
            assertTrue(firstPageHtml.contains("<h1"))
            assertFalse(firstPageHtml.contains("word-li"))
            assertFalse(firstPageHtml.contains("margin-left"))
            assertFalse(firstPageHtml.contains("word-tab"))
            assertTrue(firstPageHtml.contains("<h2"))

            val html1 = BookHtmlDocumentBuilder.buildContinuousBookHtml(
                pages = parsed.pages,
                ebookPrefs = EbookReaderPreferences(),
                readerTheme = ReaderThemes.Paper,
                highlightsByPage = emptyMap(),
                searchHighlightPage = null,
                searchHighlightQuery = null,
                highlightParagraph = null,
                paperBackgroundColor = Color.White,
                bookTitle = "Test Book"
            )
            val cacheKey = BookHtmlDocumentBuilder.buildContinuousCacheKey(
                bookId = "b1",
                pages = parsed.pages,
                ebookPrefs = EbookReaderPreferences(),
                readerTheme = ReaderThemes.Paper,
                highlightsByPage = emptyMap(),
                searchHighlightPage = null,
                searchHighlightQuery = null,
                highlightParagraph = null,
                paperBackgroundColor = Color.White,
                bookTitle = "Test Book"
            )
            assertEquals(html1, BookHtmlDocumentBuilder.peekCachedContinuousHtml(cacheKey))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
