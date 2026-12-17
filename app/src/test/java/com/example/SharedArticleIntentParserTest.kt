package com.example

import com.example.data.parser.SharedArticleIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedArticleIntentParserTest {

    @Test
    fun extractsDirectWebUrlAndSubject() {
        val draft = SharedArticleIntentParser.parse(
            sharedText = "https://www.bbc.com/news/world-12345",
            sharedSubject = "World News Headline"
        )
        assertNotNull(draft)
        assertTrue(draft!!.isUrlShare)
        assertEquals("https://www.bbc.com/news/world-12345", draft.url)
        assertEquals("World News Headline", draft.suggestedTitle)
    }

    @Test
    fun extractsUrlFromHeadlinePlusUrlShareAndTrimsTrailingPunctuation() {
        val draft = SharedArticleIntentParser.parse(
            sharedText = "Check out this editorial: https://www.thedailystar.net/opinion/article-99.",
            sharedSubject = null
        )
        assertNotNull(draft)
        assertTrue(draft!!.isUrlShare)
        assertEquals("https://www.thedailystar.net/opinion/article-99", draft.url)
        assertEquals("Check out this editorial", draft.suggestedTitle)
    }

    @Test
    fun prependsHttpsToBareWwwUrl() {
        val draft = SharedArticleIntentParser.parse(
            sharedText = "www.economist.com/finance/2026/12/01/markets",
            sharedSubject = "Global Markets"
        )
        assertNotNull(draft)
        assertTrue(draft!!.isUrlShare)
        assertEquals("https://www.economist.com/finance/2026/12/01/markets", draft.url)
    }

    @Test
    fun keepsPlainTextShareAsTextDraft() {
        val draft = SharedArticleIntentParser.parse(
            sharedText = "Monetary policy decisions take several quarters to propagate through credit markets.",
            sharedSubject = "Macro Note"
        )
        assertNotNull(draft)
        assertFalse(draft!!.isUrlShare)
        assertEquals("Macro Note", draft.suggestedTitle)
        assertTrue(draft.rawText.contains("Monetary policy"))
    }

    @Test
    fun keepsLongArticleTextContainingCitationUrlAsTextShare() {
        val longBody = "Paragraph one discussing economic trends across emerging markets. ".repeat(6) +
            "Reference: https://example.com/report"
        val draft = SharedArticleIntentParser.parse(
            sharedText = longBody,
            sharedSubject = "Economic Report"
        )
        assertNotNull(draft)
        assertFalse(draft!!.isUrlShare)
        assertEquals(longBody, draft.rawText)
    }

    @Test
    fun returnsNullForBlankShare() {
        assertNull(SharedArticleIntentParser.parse("   ", ""))
    }
}
