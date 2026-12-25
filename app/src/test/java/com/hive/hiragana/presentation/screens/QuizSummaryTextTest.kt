package com.hive.hiragana.presentation.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/** The reading summary's wording for missed and skipped items. */
class QuizSummaryTextTest {

    @Test
    fun `retake label names what it re-asks`() {
        assertEquals("Retake missed and skipped (5)", retakeLabel(missed = 3, skipped = 2))
        assertEquals("Retake missed (3)", retakeLabel(missed = 3, skipped = 0))
        assertEquals("Retake skipped (2)", retakeLabel(missed = 0, skipped = 2))
    }

    @Test
    fun `result line mentions skipped items only when there are some`() {
        assertEquals("1 correct · 3 wrong · 1 skipped", readingResultLine(1, 3, 1))
        assertEquals("5 correct · 0 wrong", readingResultLine(5, 0, 0))
    }
}
