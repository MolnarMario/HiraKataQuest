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
}
