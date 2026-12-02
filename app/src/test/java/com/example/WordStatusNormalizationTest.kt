package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.components.buildStandardStatusOptions
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseError
import com.example.ui.theme.TealAlmost
import com.example.ui.theme.getWordStatusColor
import com.example.ui.theme.normalizeWordStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WordStatusNormalizationTest {

    @Test
    fun `normalizeWordStatus recognizes almost_learned and aliases distinctly from know`() {
        assertEquals("almost_learned", normalizeWordStatus("almost_learned"))
        assertEquals("almost_learned", normalizeWordStatus("Almost Learned"))
        assertEquals("almost_learned", normalizeWordStatus("almostlearned"))
        assertEquals("almost_learned", normalizeWordStatus("almost"))

        assertEquals("know", normalizeWordStatus("know"))
        assertEquals("know", normalizeWordStatus("learned"))
        assertEquals("confusion", normalizeWordStatus("confusion"))
        assertEquals("dont_know", normalizeWordStatus("dont_know"))
        assertEquals("unrated", normalizeWordStatus("unrated"))
        assertEquals("unrated", normalizeWordStatus(null))
    }

    @Test
    fun `getWordStatusColor assigns distinct accent for almost_learned`() {
        val almostLight = getWordStatusColor("almost_learned", isDark = false)
        assertEquals(TealAlmost, almostLight)
        assertNotEquals(EmeraldSuccess, almostLight)
        assertNotEquals(AmberWarning, almostLight)
        assertNotEquals(RoseError, almostLight)
    }

    @Test
    fun `buildStandardStatusOptions includes almost_learned between know and confusion`() {
        val options = buildStandardStatusOptions(
            unratedColor = Color.Gray,
            includeAll = true,
            includeFlagged = false
        )
        val keys = options.map { it.key }
        assertEquals(
            listOf("all", "know", "almost_learned", "confusion", "dont_know", "unrated"),
            keys
        )
    }
}
