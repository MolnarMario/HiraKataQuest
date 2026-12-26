package com.hive.hiragana.presentation.screens

import com.hive.hiragana.domain.model.Script
import com.hive.hiragana.domain.model.VocabularyWord
import org.junit.Assert.assertEquals
import org.junit.Test

class OpeningSpecimenTest {
    /** The home cards must show a kana of the script the learner is studying. */
    @Test
    fun `specimen belongs to the active script`() {
        Script.entries.forEach { script ->
            val word = VocabularyWord.fromKana(kana = openingSpecimen(script), meaning = "")
            assertEquals(script, word.script)
        }
    }

    /** Only the script words in the titles react to a tap, never "Quest". */
    @Test
    fun `title words name their script`() {
        val h = Script.HIRAGANA
        val k = Script.KATAKANA
        assertEquals(
            listOf(h, h, k, k, null, null, null, null, null),
            JAPANESE_TITLE.indices.map { titleScriptAt(JAPANESE_TITLE, it) },
        )
        assertEquals(
            List(4) { h } + List(4) { k } + List(5) { null },
            LATIN_TITLE.indices.map { titleScriptAt(LATIN_TITLE, it) },
        )
    }
}
