package com.hive.hiragana.presentation.screens

import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.presentation.viewmodels.QuizStage
import com.hive.hiragana.presentation.viewmodels.QuizState
import com.hive.hiragana.presentation.viewmodels.QuizTimerMode
import com.hive.hiragana.presentation.viewmodels.ReadingAnswerStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The quiz's wording: its source on the setup card, missed and skipped items on the summary. */
class QuizTextTest {

    @Test
    fun `retake label names what it re-asks`() {
        assertEquals("Retake missed and skipped (5)", retakeLabel(missed = 3, skipped = 2))
        assertEquals("Retake missed (3)", retakeLabel(missed = 3, skipped = 0))
        assertEquals("Retake skipped (2)", retakeLabel(missed = 0, skipped = 2))
        assertEquals("Retake missed and unanswered (5)", retakeLabel(missed = 2, skipped = 0, notReached = 3))
        assertEquals("Retake missed and unanswered (5)", retakeLabel(missed = 2, skipped = 1, notReached = 2))
        assertEquals("Retake unanswered (3)", retakeLabel(missed = 0, skipped = 0, notReached = 3))
    }

    @Test
    fun `result line mentions skipped items only when there are some`() {
        assertEquals("1 correct · 3 wrong · 1 skipped", readingResultLine(1, 3, 1))
        assertEquals("5 correct · 0 wrong", readingResultLine(5, 0, 0))
        assertEquals("1 correct · 0 wrong · 3 not reached", readingResultLine(1, 0, 0, notReached = 3))
    }

    @Test
    fun `time line and time left`() {
        val quiz = QuizState(elapsedTime = { 0L }, stage = QuizStage.SUMMARY)
        assertNull(quizTimeLine(quiz))
        assertEquals("Total time 1:05", quizTimeLine(quiz.copy(timerMode = QuizTimerMode.STOPWATCH, elapsedMillis = 65_900)))
        val countdown = quiz.copy(timerMode = QuizTimerMode.COUNTDOWN, userTimeLimitSeconds = 60, remainingMillis = 13_200)
        assertEquals("Finished with 0:14 left", quizTimeLine(countdown))
        assertEquals("Time limit 1:00", quizTimeLine(countdown.copy(timedOut = true, remainingMillis = 0)))
        assertEquals("0:00", formatTimeLeft(0))
        assertEquals("0:01", formatTimeLeft(1))
        assertEquals("60:00", formatTimeLeft(3_600_000))
    }

    @Test
    fun `match caption and instructions follow the source, direction and round`() {
        fun caption(reverse: Boolean, words: Boolean) = answerStyleCaption(ReadingAnswerStyle.MATCH, reverse, words)
        val rest = " to pair them. Matched pairs make way for new ones."
        assertEquals("Tap a kana and its reading$rest", caption(reverse = false, words = false))
        assertEquals("Tap a reading and its word$rest", caption(reverse = true, words = true))
        assertEquals("Match each kana to its reading", matchInstruction(words = false, reverse = false, meaning = false))
        assertEquals("Match each reading to its kana", matchInstruction(words = false, reverse = true, meaning = false))
        assertEquals("Match each word to its meaning", matchInstruction(words = true, reverse = false, meaning = true))
        assertEquals("Match each reading to its meaning", matchInstruction(words = true, reverse = true, meaning = true))
    }

    @Test
    fun `source label names what the quiz draws from`() {
        assertEquals("Hiragana · 46 characters", quizSourceLabel("Hiragana", 46, PracticeSetType.CHARACTERS))
        assertEquals("Colors · 4 words", quizSourceLabel("Colors", 4, PracticeSetType.WORDS))
        assertEquals("Mine · 1 word", quizSourceLabel("Mine", 1, PracticeSetType.WORDS))
    }
}
