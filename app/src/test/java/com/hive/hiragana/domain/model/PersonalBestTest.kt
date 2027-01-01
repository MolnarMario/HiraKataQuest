package com.hive.hiragana.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalBestTest {

    private val scope = BestSource.Scope(voiced = false, combined = false, extended = false)
    private val setup = BestSetup(
        words = false, answer = "choice", reverse = false, testMeaning = false,
        script = Script.HIRAGANA, items = 10, source = scope,
    )

    @Test
    fun `each part of a setup has its own best`() {
        val set = BestSource.SavedSet(3, listOf("え", "あ"))
        val setups = listOf(
            setup, setup.copy(words = true), setup.copy(words = true, testMeaning = true),
            setup.copy(answer = "match"), setup.copy(reverse = true), setup.copy(script = Script.KATAKANA),
            setup.copy(items = 11), setup.copy(source = scope.copy(voiced = true)),
            setup.copy(source = scope.copy(combined = true)), setup.copy(source = scope.copy(extended = true)),
            setup.copy(source = set), setup.copy(source = set.copy(id = 4)),
            setup.copy(source = set.copy(members = listOf("え", "あ", "い"))),
            // A one-kana word and the kana itself look the same.
            setup.copy(words = true, source = set),
        )
        assertEquals(setups.size, setups.map { it.key }.distinct().size)
        assertNotEquals(setup.key, setup.copy(words = true).key)
    }

    @Test
    fun `what makes no difference shares a best`() {
        assertEquals(setup.key, setup.copy(testMeaning = true).key)
        fun members(vararg kana: String) = setup.copy(source = BestSource.SavedSet(3, kana.toList())).key
        assertEquals(members("え", "あ"), members("あ", "え"))
    }

    @Test
    fun `only a clean finished run counts`() {
        val run = FinishedRun(
            millis = 41_000, items = 5, right = 5, everWrong = false,
            timedOut = false, retake = false, todaysTen = false,
        )
        assertEquals(41_000L, run.countingMillis)
        for (out in listOf(
            run.copy(millis = null), run.copy(right = 4), run.copy(everWrong = true), run.copy(timedOut = true),
            run.copy(retake = true), run.copy(todaysTen = true), run.copy(items = 0, right = 0),
        )) assertNull(out.countingMillis)
    }

    @Test
    fun `an equal or slower time is no new best`() {
        assertTrue(BestResult(41_000, previous = null).isNew)
        assertTrue(BestResult(41_000, previous = 41_001).isNew)
        assertFalse(BestResult(41_000, previous = 41_000).isNew)
        assertEquals(40_000L, BestResult(41_000, previous = 40_000).best)
        assertEquals(41_000L, BestResult(41_000, previous = 48_000).best)
    }
}
