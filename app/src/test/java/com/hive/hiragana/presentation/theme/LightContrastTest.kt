package com.hive.hiragana.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.hive.hiragana.presentation.components.qualityBand
import org.junit.Assert.assertTrue
import org.junit.Test

/** Small text on the light surfaces keeps WCAG AA contrast (4.5:1). */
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
            LightBackground, LightSurfaceVariant, LightContainerLow,
            LightContainer, LightContainerHigh, LightContainerHighest,
        )
        val tints = (0..100 step 5).map { scoreSpectrumColor(it) }
        for (ground in surfaces + tints) {
            assertReadable("secondary text on $ground", LightOnSurfaceVariant, ground)
        }
        assertReadable("selected segment", OnSelectedContainer, SelectedContainer)
    }

    @Test
    fun `red labels read on every surface in both themes`() {
        for (ground in listOf(LightBackground, LightContainerHigh, LightContainerHighest, LightSurfaceVariant)) {
            assertReadable("red on $ground", FlagRed, ground)
        }
        assertReadable("dark red label", FlagRedBright, Color(0xFF2A272A))
        assertReadable("dark main button", OnFlagRedBright, FlagRedBright)
        assertReadable("dark selected segment", OnSelectedContainerDark, SelectedContainerDark)
    }

    @Test
    fun `answer feedback and quiz scores read on a card`() {
        assertReadable("correct", correctColor(dark = false), LightContainerHighest)
        assertReadable("miss", practiceMissColor(dark = false), LightContainerHighest)
        for (score in listOf(0, 40, 60, 75, 90)) {
            assertReadable("score $score", qualityBand(score, dark = false).content, LightContainerHighest)
        }
    }
}
