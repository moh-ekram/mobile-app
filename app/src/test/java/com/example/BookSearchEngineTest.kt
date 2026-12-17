package com.example

import com.example.data.model.BookEntity
import com.example.data.model.BookPageEntity
import com.example.data.search.BookSearchEngine
import com.example.ui.components.ExplanationBlock
import com.example.ui.components.ExplanationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSearchEngineTest {

    private fun sampleBook(id: String = "book_1", title: String = "Bangladesh Affairs & Science") = BookEntity(
        id = id,
        title = title,
        author = "Editorial Board",
        subject = "BCS Preparation",
        description = "Comprehensive offline reference",
        format = "PDF",
        fileName = "bcs_guide.pdf",
        localFilePath = "/tmp/bcs_guide.pdf",
        totalPages = 3
    )

    @Test
    fun `mcq profile resolves option letter and ranks exact concept plus answer page first`() {
        val book = sampleBook()
        val booksById = mapOf(book.id to book)
        val pages = listOf(
            BookPageEntity(
                id = "${book.id}_p1",
                bookId = book.id,
                pageNumber = 1,
                chapterTitle = "Chapter 1: Geography",
                textContent = "The Padma is one of the major rivers flowing through western Bangladesh and merging with the Jamuna.",
                wordCount = 17
            ),
            BookPageEntity(
                id = "${book.id}_p2",
                bookId = book.id,
                pageNumber = 2,
                chapterTitle = "Chapter 2: Constitutional Amendments",
                textContent = "The Thirteenth Amendment to the Constitution of Bangladesh introduced the Caretaker Government system in 1996 to oversee parliamentary elections.",
                wordCount = 20
            ),
            BookPageEntity(
                id = "${book.id}_p3",
                bookId = book.id,
                pageNumber = 3,
                chapterTitle = "Chapter 3: Optics",
                textContent = "Refraction occurs when light waves change speed and bend upon entering a denser optical medium such as glass.",
                wordCount = 19
            )
        )

        val profile = BookSearchEngine.buildMcqSearchProfile(
            question = "Which constitutional amendment introduced the Caretaker Government system in Bangladesh?",
            options = listOf("Twelfth Amendment", "Thirteenth Amendment", "Fifteenth Amendment", "Eighth Amendment"),
            rawAnswer = "B"
        )

        assertEquals("Thirteenth Amendment", profile.resolvedAnswerText)

        val results = BookSearchEngine.rankPagesForMcq(
            pages = pages,
            booksById = booksById,
            profile = profile
        )

        assertTrue("Expected relevant page to match", results.isNotEmpty())
        assertEquals(2, results.first().pageNumber)
        assertEquals("Chapter 2: Constitutional Amendments", results.first().chapterTitle)
        assertTrue(results.first().passageSnippet.contains("Caretaker Government"))
    }

    @Test
    fun `mcq search supports bengali text inflections and excludes unrelated books`() {
        val book = sampleBook(id = "bn_book", title = "বাংলা ব্যাকরণ ও সাহিত্য")
        val booksById = mapOf(book.id to book)
        val pages = listOf(
            BookPageEntity(
                id = "${book.id}_p10",
                bookId = book.id,
                pageNumber = 10,
                chapterTitle = "সমাস",
                textContent = "বহুব্রীহি সমাসে পূর্বপদ ও পরপদ কোনোটির অর্থ প্রাধান্য না পেয়ে অন্য কোনো নতুন অর্থ প্রকাশ পায়। যেমন: নীলকণ্ঠ।",
                wordCount = 20
            ),
            BookPageEntity(
                id = "${book.id}_p11",
                bookId = book.id,
                pageNumber = 11,
                chapterTitle = "সন্ধি",
                textContent = "স্বরসন্ধি হলো দুটি স্বরধ্বনির মিলন। যেমন: বিদ্যা + আলয় = বিদ্যালয়।",
                wordCount = 12
            )
        )

        val profile = BookSearchEngine.buildMcqSearchProfile(
            question = "কোন সমাসে পূর্বপদ ও পরপদের অর্থ প্রাধান্য না পেয়ে নতুন অর্থ প্রকাশ পায়?",
            options = listOf("দ্বন্দ্ব সমাস", "বহুব্রীহি সমাস", "তৎপুরুষ সমাস", "কর্মধারয় সমাস"),
            rawAnswer = "খ"
        )

        assertEquals("বহুব্রীহি সমাস", profile.resolvedAnswerText)

        val results = BookSearchEngine.rankPagesForMcq(
            pages = pages,
            booksById = booksById,
            profile = profile
        )

        assertTrue(results.isNotEmpty())
        assertEquals(10, results.first().pageNumber)
        assertTrue(results.none { it.pageNumber == 11 })
    }

    @Test
    fun `unrelated books return empty matches instead of fabricating explanations`() {
        val book = sampleBook()
        val booksById = mapOf(book.id to book)
        val pages = listOf(
            BookPageEntity(
                id = "${book.id}_p1",
                bookId = book.id,
                pageNumber = 1,
                chapterTitle = "Agriculture",
                textContent = "Rice cultivation requires alluvial soil and seasonal monsoon rainfall across river deltas.",
                wordCount = 13
            )
        )

        val profile = BookSearchEngine.buildMcqSearchProfile(
            question = "What is the powerhouse organelle responsible for ATP synthesis in eukaryotic cells?",
            options = listOf("Ribosome", "Mitochondria", "Golgi Apparatus", "Lysosome"),
            rawAnswer = "Mitochondria"
        )

        val results = BookSearchEngine.rankPagesForMcq(
            pages = pages,
            booksById = booksById,
            profile = profile
        )

        assertTrue("Unrelated pages must not produce hallucinated matches", results.isEmpty())
    }

    @Test
    fun `filterBooksByLinkedIds strictly limits search to Admin-linked book IDs`() {
        val linked1 = sampleBook(id = "book_bangla").copy(title = "Bangla Grammar")
        val linked2 = sampleBook(id = "book_gk").copy(title = "Bangladesh Affairs")
        val unlinked = sampleBook(id = "book_physics").copy(title = "Physics Guide")
        val library = listOf(linked1, linked2, unlinked)

        val matchedSingle = BookSearchEngine.filterBooksByLinkedIds(library, setOf("book_bangla"))
        assertEquals(listOf("book_bangla"), matchedSingle.map { it.id })

        val matchedMultiple = BookSearchEngine.filterBooksByLinkedIds(library, setOf("book_bangla", "book_gk"))
        assertEquals(listOf("book_bangla", "book_gk"), matchedMultiple.map { it.id })

        assertTrue(BookSearchEngine.filterBooksByLinkedIds(library, emptySet()).isEmpty())
        assertTrue(BookSearchEngine.filterBooksByLinkedIds(library, setOf("unknown_id")).isEmpty())
    }

    @Test
    fun `extracts winning paragraph and single highest matching bestLine inside it`() {
        val book = sampleBook(id = "multi_para", title = "Constitutional History")
        val booksById = mapOf(book.id to book)
        val multiParaText = """
            The Constituent Assembly began drafting national charters immediately after independence. Many committees reviewed administrative frameworks across districts.

            Constitutional evolution reshaped parliamentary governance over multiple decades. The Thirteenth Amendment introduced the Caretaker Government system in 1996 to oversee national elections. Subsequent debates focused on judicial review and transparency.

            Local municipal councils oversee urban drainage and road maintenance budgets every fiscal year.
        """.trimIndent()

        val pages = listOf(
            BookPageEntity(
                id = "${book.id}_p5",
                bookId = book.id,
                pageNumber = 5,
                chapterTitle = "Amendments",
                textContent = multiParaText,
                wordCount = 65
            )
        )

        val profile = BookSearchEngine.buildMcqSearchProfile(
            question = "Which amendment introduced the Caretaker Government system in 1996?",
            options = listOf("Twelfth", "Thirteenth Amendment", "Fourteenth", "Fifteenth"),
            rawAnswer = "B"
        )

        val results = BookSearchEngine.rankPagesForMcq(pages, booksById, profile)
        assertTrue(results.isNotEmpty())
        val top = results.first()
        assertEquals(
            "The Thirteenth Amendment introduced the Caretaker Government system in 1996 to oversee national elections.",
            top.bestLine
        )
        assertTrue(top.passageSnippet.contains("Constitutional evolution reshaped"))
        assertTrue(top.passageSnippet.contains(top.bestLine))
        assertTrue(!top.passageSnippet.contains("municipal councils"))
    }

    @Test
    fun `findBestMatchingLine picks strongest bengali sentence inside paragraph`() {
        val para = "বাংলা সাহিত্যের প্রাচীনতম নিদর্শন হলো চর্যাপদ। এটি ১৯০৭ সালে নেপালের রাজদরবার থেকে হরপ্রসাদ শাস্ত্রী আবিষ্কার করেন। পরবর্তীতে বাংলা গদ্যের বিকাশ ঘটে।"
        val line = BookSearchEngine.findBestMatchingLine(para, "হরপ্রসাদ শাস্ত্রী নেপাল আবিষ্কার")
        assertEquals("এটি ১৯০৭ সালে নেপালের রাজদরবার থেকে হরপ্রসাদ শাস্ত্রী আবিষ্কার করেন।", line)
    }

    @Test
    fun `long table snippet preserves row newlines, header row, and parses as TableBlock`() {
        val book = sampleBook(id = "lit_book", title = "বাংলা সাহিত্য")
        val booksById = mapOf(book.id to book)
        val tableText = buildString {
            appendLine("লেখক | বিখ্যাত সাহিত্যকর্ম | রচনার ধরন")
            appendLine("রবীন্দ্রনাথ ঠাকুর | গীতাঞ্জলি | কাব্য")
            appendLine("রবীন্দ্রনাথ ঠাকুর | গোরা | উপন্যাস")
            appendLine("নীলিমা ইব্রাহিম | আমি বীরাঙ্গনা বলছি | মুক্তিযুদ্ধভিত্তিক গ্রন্থ")
            appendLine("প্রমথ চৌধুরী | চার-ইয়ারী কথা | গল্পগ্রন্থ")
            appendLine("বঙ্কিমচন্দ্র | দুর্গেশনন্দিনী | উপন্যাস")
            appendLine("বিভূতিভূষণ | পথের পাঁচালী | উপন্যাস")
            appendLine("মীর মশাররফ | বিষাদ-সিন্ধু | উপন্যাস")
            appendLine("মুনীর চৌধুরী | কবর | নাটক")
            appendLine("গোবিন্দচন্দ্র দাস | মগের মুল্লুক | ব্যঙ্গকবিতা")
            appendLine("মুহম্মদ শহীদুল্লাহ | বাংলা ভাষার ইতিবৃত্ত | গবেষণাগ্রন্থ")
            appendLine("হ্যালহেড | A Grammar of the Bengal Language | ব্যাকরণ")
            appendLine("ফয়জুন্নেসা | রূপজালাল | আখ্যানধর্মী রচনা")
            appendLine("ঈশ্বরচন্দ্র বিদ্যাসাগর | বেতালপঞ্চবিংশতি | গদ্যরচনা")
            appendLine("মাইকেল মধুসূদন দত্ত | মেঘনাদবধ কাব্য | মহাকাব্য")
            appendLine("কাজী নজরুল ইসলাম | অগ্নিবীণা | কাব্যগ্রন্থ")
            appendLine("জসীমউদ্দীন | নকশী কাঁথার মাঠ | কাহিনীকাব্য")
            appendLine("সুফিয়া কামাল | সাঁঝের মায়া | কাব্যগ্রন্থ")
            appendLine("শামসুর রাহমান | স্বাধীনতা তুমি | কবিতা")
            appendLine("আল মাহমুদ | সোনালী কাবিন | কাব্যগ্রন্থ")
            appendLine("হুমায়ূন আহমেদ | নন্দিত নরকে | উপন্যাস")
            appendLine("সৈয়দ ওয়ালীউল্লাহ | লালসালু | উপন্যাস")
            appendLine("শওকত ওসমান | ক্রীতদাসের হাসি | উপন্যাস")
            appendLine("দীনবন্ধু মিত্র | নীলদর্পণ | নাটক")
            append("শরৎচন্দ্র চট্টোপাধ্যায় | শ্রীকান্ত | উপন্যাস")
        }
        assertTrue("Expected table length > 900, was ${tableText.length}", tableText.length > 900)

        val pages = listOf(
            BookPageEntity(
                id = "${book.id}_p25",
                bookId = book.id,
                pageNumber = 25,
                chapterTitle = "সাহিত্যকর্ম",
                textContent = tableText,
                wordCount = 140
            )
        )

        val profile = BookSearchEngine.buildMcqSearchProfile(
            question = "নীলদর্পণ নাটকটির রচয়িতা কে?",
            options = listOf("ডাকঘর", "রক্তকরবী", "বিসর্জন", "দীনবন্ধু মিত্র"),
            rawAnswer = "দীনবন্ধু মিত্র"
        )

        val results = BookSearchEngine.rankPagesForMcq(pages, booksById, profile)
        assertTrue(results.isNotEmpty())
        val snippet = results.first().passageSnippet
        assertTrue("Snippet should preserve newlines between table rows", snippet.contains("\n"))
        assertTrue("Snippet should preserve table header row", snippet.contains("লেখক | বিখ্যাত সাহিত্যকর্ম | রচনার ধরন"))
        assertTrue("Snippet should include matched row", snippet.contains("দীনবন্ধু মিত্র | নীলদর্পণ | নাটক"))

        val parsedBlocks = ExplanationParser.parse(snippet)
        assertEquals(1, parsedBlocks.size)
        val table = parsedBlocks.first() as ExplanationBlock.TableBlock
        assertEquals(listOf("লেখক", "বিখ্যাত সাহিত্যকর্ম", "রচনার ধরন"), table.headers)
        assertTrue(table.rows.any { it == listOf("দীনবন্ধু মিত্র", "নীলদর্পণ", "নাটক") })
    }

    @Test
    fun `explanation parser extracts markdown, html, and tab tables alongside text`() {
        val markdownWithIntro = """
            সংক্ষিপ্ত তালিকা:
            | কবি | কাব্য | ধরণ |
            | --- | --- | --- |
            | নজরুল | অগ্নিবীণা | বিদ্রোহী |
            | জসীমউদ্দীন | সোজন বাদিয়ার ঘাট | পল্লী |
            আরও পড়ুন।
        """.trimIndent()
        val mdBlocks = ExplanationParser.parse(markdownWithIntro)
        assertEquals(3, mdBlocks.size)
        assertTrue(mdBlocks[0] is ExplanationBlock.TextBlock)
        val mdTable = mdBlocks[1] as ExplanationBlock.TableBlock
        assertEquals(listOf("কবি", "কাব্য", "ধরণ"), mdTable.headers)
        assertEquals(2, mdTable.rows.size)
        assertTrue(mdBlocks[2] is ExplanationBlock.TextBlock)

        val htmlExplanation = """
            Note: Compare values below.
            <table>
              <tr><th>Term</th><th>Formula</th></tr>
              <tr><td>Force</td><td>F = ma</td></tr>
              <tr><td>Work</td><td>W = Fs</td></tr>
            </table>
        """.trimIndent()
        val htmlBlocks = ExplanationParser.parse(htmlExplanation)
        assertEquals(2, htmlBlocks.size)
        val htmlTable = htmlBlocks[1] as ExplanationBlock.TableBlock
        assertEquals(listOf("Term", "Formula"), htmlTable.headers)
        assertEquals(listOf(listOf("Force", "F = ma"), listOf("Work", "W = Fs")), htmlTable.rows)

        val singlePipeLine = "Logical OR is written as A | B in boolean algebra."
        val singleBlocks = ExplanationParser.parse(singlePipeLine)
        assertEquals(1, singleBlocks.size)
        assertTrue(singleBlocks[0] is ExplanationBlock.TextBlock)
    }
}
