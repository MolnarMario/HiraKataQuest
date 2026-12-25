package com.hive.hiragana.presentation.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The set builder: when leaving asks "Discard selection?", and what "Select…" picks. */
class SetSelectionTest {

    @Test
    fun `a new set is unsaved once anything is picked`() {
        assertFalse(hasUnsavedSelection(emptyList(), savedMembers = null))
        assertTrue(hasUnsavedSelection(listOf("あ"), savedMembers = null))
    }

    @Test
    fun `an edited set is unsaved only when its members differ`() {
        val saved = listOf("あ", "い")
        assertFalse(hasUnsavedSelection(listOf("い", "あ"), saved)) // order ignored
        assertTrue(hasUnsavedSelection(listOf("あ"), saved))
        assertTrue(hasUnsavedSelection(listOf("あ", "い", "う"), saved))
        assertTrue(hasUnsavedSelection(emptyList(), saved))
    }

    @Test
    fun `select menu picks weak items and optionally the unstudied ones`() {
        val scores = mapOf("あ" to 60, "い" to 85, "う" to 95)
        val all = listOf("あ", "い", "う", "え")
        fun pick(below: Int?, excludeUnstudied: Boolean) =
            smartSelection(all, scores::get, below, excludeUnstudied)

        assertEquals(listOf("あ"), pick(below = 85, excludeUnstudied = true))
        assertEquals(listOf("あ", "え"), pick(below = 85, excludeUnstudied = false))
        assertEquals(all, pick(below = null, excludeUnstudied = true)) // no cap = everything
    }
}
