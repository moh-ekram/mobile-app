package com.example

import com.example.data.model.NaturalOrderComparator
import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderComparatorTest {

    @Test
    fun sortsSimpleNumericSuffixesSerially() {
        val shuffled = listOf("id_10", "id_2", "id_1", "id_20", "id_3", "id_11")
        val sorted = shuffled.sortedWith(NaturalOrderComparator)
        assertEquals(
            listOf("id_1", "id_2", "id_3", "id_10", "id_11", "id_20"),
            sorted
        )
    }

    @Test
    fun sortsCompoundYearAndQuestionIdsSerially() {
        val shuffled = listOf(
            "mba_2011_31",
            "mba_2011_2",
            "mba_2011_10",
            "mba_2011_1",
            "mba_2012_1",
            "mba_2011_32"
        )
        val sorted = shuffled.sortedWith(NaturalOrderComparator)
        assertEquals(
            listOf(
                "mba_2011_1",
                "mba_2011_2",
                "mba_2011_10",
                "mba_2011_31",
                "mba_2011_32",
                "mba_2012_1"
            ),
            sorted
        )
    }

    @Test
    fun handlesLeadingZerosAndLargeNumericTokensWithoutOverflow() {
        val shuffled = listOf(
            "q_99999999999999",
            "q_02",
            "q_2",
            "q_100",
            "q_10"
        )
        val sorted = shuffled.sortedWith(NaturalOrderComparator)
        assertEquals(
            listOf("q_2", "q_02", "q_10", "q_100", "q_99999999999999"),
            sorted
        )
    }
}
