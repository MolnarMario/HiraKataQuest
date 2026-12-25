package com.hive.hiragana.presentation.screens

import com.hive.hiragana.domain.model.PracticeSetType
import org.junit.Assert.assertEquals
import org.junit.Test

/** The quiz's wording: its source on the setup card, missed and skipped items on the summary. */
class QuizTextTest {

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

    @Test
    fun `source label names what the quiz draws from`() {
        assertEquals("Hiragana · 46 characters", quizSourceLabel("Hiragana", 46, PracticeSetType.CHARACTERS))
        assertEquals("Colors · 4 words", quizSourceLabel("Colors", 4, PracticeSetType.WORDS))
        assertEquals("Mine · 1 word", quizSourceLabel("Mine", 1, PracticeSetType.WORDS))
    }
}
