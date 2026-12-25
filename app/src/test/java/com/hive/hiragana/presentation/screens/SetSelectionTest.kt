package com.hive.hiragana.presentation.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When leaving the set builder asks "Discard selection?". */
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
}
