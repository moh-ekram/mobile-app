package com.example

import com.example.data.parser.ArticleParser
import com.example.data.pdf.ArticleContentBlock
import com.example.data.pdf.ArticleRichContentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleTableAndFormattingTest {

    @Test
    fun `parses markdown pipe table with alignment markers`() {
        val md = """
            | Word | Part of Speech | Meaning |
            | :--- | :---: | ---: |
            | Ephemeral | Adjective | ক্ষণস্থায়ী |
            | Lucid | Adjective | স্পষ্ট |
        """.trimIndent()

        val blocks = ArticleRichContentParser.parseBlocks(md)
        assertEquals(1, blocks.size)
        val table = blocks[0] as ArticleContentBlock.TableBlock
        assertTrue(table.hasHeaderRow)
        assertEquals(listOf("Word", "Part of Speech", "Meaning"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("Ephemeral", "Adjective", "ক্ষণস্থায়ী"), table.rows[0])
        assertEquals(listOf("Lucid", "Adjective", "স্পষ্ট"), table.rows[1])
    }

    @Test
    fun `parses outer-pipe-less markdown table`() {
        val md = """
            Metric | Before | After
            --- | --- | ---
            Speed | 120ms | 45ms
            Accuracy | 88% | 97%
        """.trimIndent()

        val blocks = ArticleRichContentParser.parseBlocks(md)
        assertEquals(1, blocks.size)
        val table = blocks[0] as ArticleContentBlock.TableBlock
        assertEquals(listOf("Metric", "Before", "After"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("Speed", "120ms", "45ms"), table.rows[0])
    }

    @Test
    fun `parses copy-pasted tab-separated table and preserves across ArticleParser import`() {
        val pasted = """
            # Economic Overview 2026
            @ Research Desk

            Key sector performance compared year-over-year:

            Sector	2025	2026	Growth
            Technology	$120B	$148B	+23%
            Agriculture	$45B	$49B	+8.9%

            Conclusion follows after the table.
        """.trimIndent()

        val parsed = ArticleParser.parseArticles(pasted)
        assertEquals(1, parsed.size)
        assertEquals("Economic Overview 2026", parsed[0].title)
        assertEquals("Research Desk", parsed[0].author)

        val blocks = ArticleRichContentParser.parseBlocks(parsed[0].content)
        val table = blocks.filterIsInstance<ArticleContentBlock.TableBlock>().single()
        assertEquals(listOf("Sector", "2025", "2026", "Growth"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("Technology", "$120B", "$148B", "+23%"), table.rows[0])
        assertEquals(listOf("Agriculture", "$45B", "$49B", "+8.9%"), table.rows[1])
    }

    @Test
    fun `parses unicode box-drawing table and space-aligned table`() {
        val boxTable = """
            ┌──────────┬──────────┬──────────┐
            │ City     │ Country  │ Rank     │
            ├──────────┼──────────┼──────────┤
            │ Dhaka    │ BD       │ 1        │
            │ Tokyo    │ JP       │ 2        │
            └──────────┴──────────┴──────────┘
        """.trimIndent()

        val boxBlocks = ArticleRichContentParser.parseBlocks(boxTable)
        val bt = boxBlocks.single() as ArticleContentBlock.TableBlock
        assertEquals(listOf("City", "Country", "Rank"), bt.headers)
        assertEquals(listOf("Dhaka", "BD", "1"), bt.rows[0])

        val spaceTable = """
            Language    Paradigm        Year
            --------    --------        ----
            Kotlin      Multiplatform   2011
            Rust        Systems         2015
        """.trimIndent()

        val spaceBlocks = ArticleRichContentParser.parseBlocks(spaceTable)
        val st = spaceBlocks.single() as ArticleContentBlock.TableBlock
        assertEquals(listOf("Language", "Paradigm", "Year"), st.headers)
        assertEquals(listOf("Kotlin", "Multiplatform", "2011"), st.rows[0])
    }

    @Test
    fun `parses pasted HTML table and formatting cleanly`() {
        val htmlPaste = """
            <p>Here is a <strong>summary</strong> table from HTML &amp; entities:</p>
            <table>
              <tr><th>Item</th><th>Status</th></tr>
              <tr><td>Parser</td><td>Ready &mdash; Verified</td></tr>
              <tr><td>PDF Engine</td><td>Done</td></tr>
            </table>
        """.trimIndent()

        val blocks = ArticleRichContentParser.parseBlocks(htmlPaste)
        val p = blocks.filterIsInstance<ArticleContentBlock.Paragraph>().single()
        assertTrue(p.text.contains("**summary**"))
        assertTrue(p.text.contains("HTML & entities"))

        val table = blocks.filterIsInstance<ArticleContentBlock.TableBlock>().single()
        assertEquals(listOf("Item", "Status"), table.headers)
        assertEquals(listOf("Parser", "Ready — Verified"), table.rows[0])
        assertEquals(listOf("PDF Engine", "Done"), table.rows[1])
    }

    @Test
    fun `tab-indented bullet and numbered lists stay lists instead of tables`() {
        val listPaste = """
            1.	First copied point from Google Docs
            2.	Second copied point from Google Docs

            •	First bullet point
            •	Second bullet point
        """.trimIndent()

        val blocks = ArticleRichContentParser.parseBlocks(listPaste)
        assertTrue(blocks.none { it is ArticleContentBlock.TableBlock })
        val items = blocks.filterIsInstance<ArticleContentBlock.BulletItem>()
        assertEquals(4, items.size)
        assertTrue(items[0].isOrdered)
        assertEquals("1.", items[0].marker)
        assertFalse(items[2].isOrdered)
    }

    @Test
    fun `ArticleParser preserves divider rules inside single article and subheadings`() {
        val singleArticle = """
            ## Introduction Without H1

            First paragraph ends nicely with a period.

            ---

            Second section paragraph with a rule above it.
        """.trimIndent()

        val parsed = ArticleParser.parseArticles(singleArticle, fallbackTitle = "Custom Article Title")
        assertEquals(1, parsed.size)
        assertEquals("Custom Article Title", parsed[0].title)
        assertTrue(parsed[0].content.startsWith("## Introduction Without H1"))

        val blocks = ArticleRichContentParser.parseBlocks(parsed[0].content)
        assertTrue(blocks[0] is ArticleContentBlock.Heading)
        assertEquals("Introduction Without H1", (blocks[0] as ArticleContentBlock.Heading).text)
        assertTrue(blocks.any { it is ArticleContentBlock.DividerBlock })
    }

    @Test
    fun `ArticleParser splits genuine multi-article markdown separated by rules`() {
        val batch = """
            # First Story
            @ Alice

            Body of story one.

            ---

            # Second Story
            @ Bob

            Body of story two.
        """.trimIndent()

        val parsed = ArticleParser.parseArticles(batch)
        assertEquals(2, parsed.size)
        assertEquals("First Story", parsed[0].title)
        assertEquals("Alice", parsed[0].author)
        assertEquals("Second Story", parsed[1].title)
        assertEquals("Bob", parsed[1].author)
    }

    @Test
    fun `parses fenced code block inline formatting and single-newline paragraphs`() {
        val text = """
            First complete sentence in this copied paragraph ends here.
            Second paragraph starts immediately after a single newline without blank line!

            Look at **bold text**, *italic text*, `inline_code`, and ~~old_var~~.

            ```kotlin
            val rate = 100
            ```
        """.trimIndent()

        val blocks = ArticleRichContentParser.parseBlocks(text)
        val paragraphs = blocks.filterIsInstance<ArticleContentBlock.Paragraph>()
        assertEquals(3, paragraphs.size)

        val code = blocks.filterIsInstance<ArticleContentBlock.CodeBlock>().single()
        assertEquals("kotlin", code.language)
        assertEquals("val rate = 100", code.code)

        val styledSegs = ArticleRichContentParser.parseInlineSegments(paragraphs[2].text)
        assertTrue(styledSegs.any { it.text == "bold text" && it.isBold && !it.isItalic })
        assertTrue(styledSegs.any { it.text == "italic text" && it.isItalic && !it.isBold })
        assertTrue(styledSegs.any { it.text == "inline_code" && it.isCode })
        assertTrue(styledSegs.any { it.text == "old_var" && it.isStrikethrough })

        val cleanText = ArticleRichContentParser.toCleanReaderText(text)
        assertFalse(cleanText.contains("**"))
        assertFalse(cleanText.contains("~~"))
    }
}
