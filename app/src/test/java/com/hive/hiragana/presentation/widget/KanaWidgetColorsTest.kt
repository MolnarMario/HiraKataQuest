package com.hive.hiragana.presentation.widget

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.hive.hiragana.presentation.theme.DarkBackground
import com.hive.hiragana.presentation.theme.DarkOnBackground
import com.hive.hiragana.presentation.theme.DarkOnSurfaceVariant
import com.hive.hiragana.presentation.theme.FlagRed
import com.hive.hiragana.presentation.theme.FlagRedBright
import com.hive.hiragana.presentation.theme.LightBackground
import com.hive.hiragana.presentation.theme.LightOnSurfaceVariant
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** The widget's color resources are copies of the theme's: keep them equal. */
class KanaWidgetColorsTest {
    private fun colors(folder: String) = Regex("name=\"(widget_\\w+)\">([^<]+)<")
        .findAll(File("src/main/res/$folder/colors.xml").readText())
        .associate { it.groupValues[1] to it.groupValues[2] }

    @Test
    fun `the widget colors are the theme's, in light and dark`() {
        fun hex(color: Color) = "#%08X".format(color.toArgb())
        val day = colors("values")
        val expected = mapOf(
            "widget_card" to (LightBackground to DarkBackground),
            "widget_caption" to (LightOnSurfaceVariant to DarkOnSurfaceVariant),
            "widget_kana" to (FlagRed to FlagRedBright),
            "widget_reading" to (lightColorScheme().onSurface to DarkOnBackground),
        )
        val night = colors("values-night")
        assertEquals(expected.keys, night.keys)
        for ((name, pair) in expected) {
            assertEquals(hex(pair.first), day["${name}_light"])
            assertEquals(hex(pair.second), day["${name}_dark"])
            assertEquals("@color/${name}_light", day[name])
            assertEquals("@color/${name}_dark", night[name])
        }
    }
}
