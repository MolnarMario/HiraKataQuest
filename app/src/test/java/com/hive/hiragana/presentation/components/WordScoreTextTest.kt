package com.hive.hiragana.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The text of a submitted word's coaching list and average pill. */
class WordScoreTextTest {

    @Test
    fun `coaching reads on after the kana`() {
        assertEquals(
            "use 2 strokes (you drew 1) · fill more of the box",
            coachingLine(listOf("Use 2 strokes (you drew 1)", "fill more of the box")),
        )
    }

    @Test
    fun `average says when some kana were not scored`() {
        assertEquals("3 of 4 scored", wordAverageNote(scoredCount = 3, totalCount = 4))
        assertNull(wordAverageNote(scoredCount = 4, totalCount = 4))
    }
}
