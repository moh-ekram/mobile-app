package com.example

import com.example.data.parser.DocxRichHtmlConverter
import com.example.data.parser.LegacyDocParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxAndDocParserTest {

    @Test
    fun docxConverter_preservesTitlesBulletsBoldTablesImagesChartsMathAndSanitizesLinks() {
        val tempDir = Files.createTempDirectory("docx_test").toFile()
        val docxFile = File(tempDir, "rich_sample.docx")
        val mediaDir = File(tempDir, "media")

        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:docDefaults>
                <w:rPrDefault><w:rPr><w:sz w:val="22"/></w:rPr></w:rPrDefault>
              </w:docDefaults>
              <w:style w:type="paragraph" w:styleId="Title">
                <w:name w:val="Title"/>
                <w:rPr><w:b/><w:sz w:val="44"/></w:rPr>
              </w:style>
              <w:style w:type="paragraph" w:styleId="Heading1">
                <w:name w:val="heading 1"/>
                <w:pPr><w:outlineLvl w:val="0"/></w:pPr>
                <w:rPr><w:b/><w:color w:val="1D4ED8"/></w:rPr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val numberingXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:abstractNum w:abstractNumId="1">
                <w:lvl w:ilvl="0">
                  <w:start w:val="1"/>
                  <w:numFmt w:val="bullet"/>
                  <w:lvlText w:val="•"/>
                </w:lvl>
              </w:abstractNum>
              <w:abstractNum w:abstractNumId="2">
                <w:lvl w:ilvl="0">
                  <w:start w:val="1"/>
                  <w:numFmt w:val="decimal"/>
                  <w:lvlText w:val="%1."/>
                </w:lvl>
              </w:abstractNum>
              <w:num w:numId="1"><w:abstractNumId w:val="1"/></w:num>
              <w:num w:numId="2"><w:abstractNumId w:val="2"/></w:num>
            </w:numbering>
        """.trimIndent()

        val relsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/photo1.png"/>
              <Relationship Id="rIdChart1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="charts/chart1.xml"/>
              <Relationship Id="rIdBadLink" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="javascript:alert(1)" TargetMode="External"/>
              <Relationship Id="rIdGoodLink" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="https://example.org/study" TargetMode="External"/>
            </Relationships>
        """.trimIndent()

        val chart1Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                          xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <c:chart>
                <c:title><c:tx><c:rich><a:p><a:r><a:t>Score Progress</a:t></a:r></a:p></c:rich></c:tx></c:title>
                <c:plotArea>
                  <c:barChart>
                    <c:barDir val="col"/>
                    <c:grouping val="clustered"/>
                    <c:ser>
                      <c:tx><c:strRef><c:strCache><c:pt idx="0"><c:v>Marks</c:v></c:pt></c:strCache></c:strRef></c:tx>
                      <c:cat><c:strRef><c:strCache>
                        <c:pt idx="0"><c:v>Math</c:v></c:pt>
                        <c:pt idx="1"><c:v>English</c:v></c:pt>
                      </c:strCache></c:strRef></c:cat>
                      <c:val><c:numRef><c:numCache>
                        <c:pt idx="0"><c:v>85</c:v></c:pt>
                        <c:pt idx="1"><c:v>92</c:v></c:pt>
                      </c:numCache></c:numRef></c:val>
                    </c:ser>
                  </c:barChart>
                </c:plotArea>
              </c:chart>
            </c:chartSpace>
        """.trimIndent()

        val documentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Title"/><w:jc w:val="center"/></w:pPr>
                  <w:r><w:t>বাংলাদেশ ও বিশ্বপরিচয়</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Chapter 1: Summary</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:rPr><w:b/><w:i/><w:u w:val="single"/><w:color w:val="DC2626"/></w:rPr><w:t>Important Bold Italic</w:t></w:r>
                  <w:r><w:t> with H</w:t></w:r>
                  <w:r><w:rPr><w:vertAlign w:val="subscript"/></w:rPr><w:t>2</w:t></w:r>
                  <w:r><w:t>O and </w:t></w:r>
                  <w:hyperlink r:id="rIdBadLink"><w:r><w:t>BlockedScript</w:t></w:r></w:hyperlink>
                  <w:r><w:t> </w:t></w:r>
                  <w:hyperlink r:id="rIdGoodLink"><w:r><w:t>SafeLink</w:t></w:r></w:hyperlink>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
                  <w:r><w:t>Bullet item one</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="2"/></w:numPr></w:pPr>
                  <w:r><w:t>Numbered step one</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:trPr><w:tblHeader/></w:trPr>
                    <w:tc><w:tcPr><w:gridSpan w:val="2"/><w:shd w:fill="E0E7FF"/></w:tcPr><w:p><w:r><w:b/><w:t>Merged Header</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:tcPr><w:vMerge w:val="restart"/></w:tcPr><w:p><w:r><w:t>Vertical Span</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Row 1 Value</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc>
                    <w:tc><w:p><w:r><w:t>Row 2 Value</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
                <w:p>
                  <w:r><w:drawing><wp:inline><wp:extent cx="1905000" cy="952500"/><a:blip r:embed="rIdImg1"/></wp:inline></w:drawing></w:r>
                </w:p>
                <w:p>
                  <w:r><w:drawing><wp:inline><c:chart r:id="rIdChart1"/></wp:inline></w:drawing></w:r>
                </w:p>
                <m:oMathPara><m:oMath><m:f><m:num><m:r><m:t>a+b</m:t></m:r></m:num><m:den><m:r><m:t>2</m:t></m:r></m:den></m:f></m:oMath></m:oMathPara>
              </w:body>
            </w:document>
        """.trimIndent()

        // Minimal valid 1x1 PNG header bytes
        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )

        ZipOutputStream(docxFile.outputStream()).use { zos ->
            fun add(name: String, content: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }
            add("word/styles.xml", stylesXml.toByteArray())
            add("word/numbering.xml", numberingXml.toByteArray())
            add("word/_rels/document.xml.rels", relsXml.toByteArray())
            add("word/charts/chart1.xml", chart1Xml.toByteArray())
            add("word/document.xml", documentXml.toByteArray())
            add("word/media/photo1.png", pngBytes)
        }

        val parsed = DocxRichHtmlConverter.parseDocx(
            bookId = "test_book",
            localFile = docxFile,
            mediaOutputDir = mediaDir,
            fallbackTitle = "Sample"
        )

        assertTrue(parsed.pages.isNotEmpty())
        val html = parsed.pages.joinToString("\n") { it.htmlContent }
        val plain = parsed.pages.joinToString("\n") { it.textContent }

        // Titles, Headings & TOC
        assertTrue(html.contains("word-doc-title"))
        assertTrue(html.contains("বাংলাদেশ ও বিশ্বপরিচয়"))
        assertTrue(parsed.tocEntries.any { it.title.contains("Chapter 1: Summary") })

        // Bold, Italic, Underline, Subscript, Color
        assertTrue(html.contains("<strong>") && html.contains("<em>"))
        assertTrue(html.contains("text-decoration-line:underline"))
        assertTrue(html.contains("<sub>2</sub>"))
        assertTrue(html.contains("#DC2626"))

        // Bullets & Numbered Lists
        assertTrue(html.contains("word-bullet") && html.contains("Bullet item one"))
        assertTrue(html.contains("word-ordered") && html.contains("1.") && html.contains("Numbered step one"))

        // Table with colspan, rowspan, thead, shading
        assertTrue(html.contains("<table") && html.contains("colspan=\"2\"") && html.contains("rowspan=\"2\""))
        assertTrue(html.contains("<thead>") && html.contains("Merged Header"))

        // Embedded Image extracted to mediaDir
        assertTrue(html.contains("https://bookassets.local/media/photo1.png"))
        assertTrue(File(mediaDir, "photo1.png").exists())

        // Embedded Chart rendered as vector SVG + searchable summary
        assertTrue(html.contains("<svg") && html.contains("Score Progress"))
        assertTrue(plain.contains("Score Progress") && plain.contains("Math (85)"))

        // OMML Math fraction
        assertTrue(html.contains("omml-frac") && html.contains("a+b"))

        // Security: javascript: link blocked, safe https link kept
        assertFalse(html.contains("javascript:"))
        assertTrue(html.contains("https://example.org/study"))

        tempDir.deleteRecursively()
    }

    @Test
    fun legacyDocParser_parsesRtfTablesBoldAndUnicode() {
        val tempDir = Files.createTempDirectory("rtf_test").toFile()
        val rtfFile = File(tempDir, "legacy.doc")
        val mediaDir = File(tempDir, "media")

        val rtfContent = """
            {\rtf1\ansi{\colortbl;\red220\green38\blue38;}
            \qc\b\fs32 Legacy Word Title\b0\fs22\par
            \ql Normal \b bold\b0  and \i italic\i0  \cf1 red\cf0  text.\par
            \trowd\intbl Header 1\cell Header 2\cell\row
            \trowd\intbl Value A\cell Value B\cell\row
            }
        """.trimIndent()
        rtfFile.writeText(rtfContent)

        val parsed = LegacyDocParser.parseLegacyDocOrRtf(
            bookId = "legacy_book",
            localFile = rtfFile,
            mediaOutputDir = mediaDir,
            fallbackTitle = "Legacy"
        )

        val html = parsed.pages.joinToString("\n") { it.htmlContent }
        assertTrue(html.contains("Legacy Word Title"))
        assertTrue(html.contains("<strong>bold</strong>"))
        assertTrue(html.contains("<em>italic</em>"))
        assertTrue(html.contains("<table") && html.contains("Header 1") && html.contains("Value B"))

        tempDir.deleteRecursively()
    }

    @Test
    fun bookHtmlDocumentBuilder_reflowsColumnsAndNormalizesJustifyAndDesktopIndents() {
        val cleaned = com.example.ui.screens.BookHtmlDocumentBuilder.cleanDisplayBookTitle(
            "বাংলাদেশ বিষয়াবলি id-b91a8c2d.docx"
        )
        assertTrue(cleaned == "বাংলাদেশ বিষয়াবলি")

        val messyWordHtml = """
            <div class="word-cols" style="--word-cols:2;">
              <h1 class="word-doc-title" style="text-align:center; margin-left:42pt;">বাংলাদেশ বিষয়াবলি</h1>
              <p class="word-p" style="text-align:justify; margin-left:64pt; margin-right:36pt; text-indent:-18pt;">
                <strong>বাংলাদেশের ইতিহাস:</strong> প্রাচীন জনপদ ও ভাষা আন্দোলন।
              </p>
              <p class="word-p" style="text-align:right;">পৃষ্ঠা নোট</p>
              <div class="word-li word-bullet" style="padding-left:72pt; text-align:justify;">
                <span class="word-li-marker">•</span>
                <span class="word-li-body">ছয় দফা ও আগরতলা মামলা</span>
              </div>
              <p class="word-p">&nbsp;</p>
              <table class="word-table"><thead><tr><th>অধ্যায়</th></tr></thead><tbody><tr><td>মুক্তিযুদ্ধ</td></tr></tbody></table>
            </div>
        """.trimIndent()

        val rendered = com.example.ui.screens.BookHtmlDocumentBuilder.buildPageHtml(
            pageNumber = 1,
            chapterTitle = "১. প্রশ্নব্যাংক বিশ্লেষণ",
            rawHtmlContent = messyWordHtml,
            plainTextFallback = "বাংলাদেশ বিষয়াবলি বাংলাদেশের ইতিহাস ছয় দফা",
            ebookPrefs = com.example.data.model.EbookReaderPreferences(),
            readerTheme = com.example.ui.theme.ReaderThemes.Paper,
            userHighlights = emptyList(),
            searchHighlightQuery = null,
            highlightParagraph = null,
            bookTitle = "বাংলাদেশ বিষয়াবলি id-b91a8c2d"
        )

        // Mobile single-column reflow CSS rule must exist
        assertTrue(rendered.contains("column-count: 1 !important"))
        // Ugly justify must be stripped from inline styles, while center & right stay intact
        assertFalse(rendered.contains("text-align:justify"))
        assertTrue(rendered.contains("text-align:center"))
        assertTrue(rendered.contains("text-align:right"))
        // Oversized desktop indents must be normalized
        assertFalse(rendered.contains("padding-left:72pt"))
        assertFalse(rendered.contains("margin-left:64pt"))
        assertFalse(rendered.contains("text-indent:-18pt"))
        // Rich Word formatting (bold, bullets, tables) must remain intact
        assertTrue(rendered.contains("<strong>বাংলাদেশের ইতিহাস:</strong>"))
        assertTrue(rendered.contains("word-li-marker"))
        assertTrue(rendered.contains("<table class=\"word-table\">"))
    }
}
