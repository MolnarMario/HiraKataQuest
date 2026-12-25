package com.hive.hiragana.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.hive.hiragana.presentation.components.qualityBand
import org.junit.Assert.assertTrue
import org.junit.Test

/** Small text on the warm light surfaces keeps WCAG AA contrast (4.5:1). */
class LightContrastTest {

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun assertReadable(name: String, text: Color, ground: Color) {
        val ratio = contrast(text, ground)
        assertTrue("$name measures $ratio:1", ratio >= 4.5f)
    }

    @Test
    fun `secondary text reads on every surface and score tint`() {
        val surfaces = listOf(
            WashiBackground, WashiSurfaceVariant, WashiContainerLow,
            WashiContainer, WashiContainerHigh, WashiContainerHighest,
        )
        val tints = (0..100 step 5).map { scoreSpectrumColor(it) }
        for (ground in surfaces + tints) {
            assertReadable("secondary text on $ground", WashiOnSurfaceVariant, ground)
        }
        assertReadable("selected segment", OnIndigoContainer, IndigoContainer)
    }

    @Test
    fun `answer feedback and quiz scores read on a card`() {
        assertReadable("correct", correctColor(dark = false), WashiContainerHighest)
        assertReadable("miss", practiceMissColor(dark = false), WashiContainerHighest)
        for (score in listOf(0, 40, 60, 75, 90)) {
            assertReadable("score $score", qualityBand(score, dark = false).content, WashiContainerHighest)
        }
    }
}
