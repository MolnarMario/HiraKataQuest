package com.hive.hiragana

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.hive.hiragana.domain.matching.MatchBoard
import com.hive.hiragana.domain.matching.MatchPair
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.presentation.components.MatchBoardView
import com.hive.hiragana.presentation.components.MatchTextKind
import com.hive.hiragana.presentation.components.matchTileTag
import com.hive.hiragana.presentation.theme.HiraganaTheme
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MatchBoardViewTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val longWord = "よろしくおねがいします"
    private val pairs = listOf(
        MatchPair("1", longWord, "please treat me well"),
        MatchPair("2", "あの", "that over there (before noun)"),
        MatchPair("3", "いる", "to exist (people/animals)"),
        MatchPair("4", "みせ", "shop"),
        MatchPair("5", "しゅくだい", "homework"),
        MatchPair("6", "ねこ", "cat"),
    )

    private var board by mutableStateOf(MatchBoard.create(pairs, listOf("dog"), Random(1)))
    private var dark by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)
    private var width by mutableStateOf(360.dp)
    private var height by mutableStateOf(500.dp)
    private val taps = mutableListOf<Pair<MatchSide, Int>>()

    private fun show(play: Boolean = false) = ui.setContent {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
            HiraganaTheme(darkTheme = dark) {
                MatchBoardView(
                    board = board,
                    leftKind = MatchTextKind.KANA,
                    rightKind = MatchTextKind.MEANING,
                    onTap = { side, slot ->
                        taps += side to slot
                        if (play) board = board.tap(side, slot).board
                    },
                    modifier = Modifier.requiredSize(width, height).testTag("board"),
                )
            }
        }
    }

    private fun tile(side: MatchSide, slot: Int) = ui.onNodeWithTag(matchTileTag(side, slot))

    private fun SemanticsNodeInteraction.bounds(): Rect =
        fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    @Test
    fun tapsReportSideAndSlot() {
        show()
        val all = MatchSide.entries.flatMap { side -> board.tiles(side).indices.map { side to it } }
        assertEquals(11, all.size)
        all.forEach { (side, slot) -> tile(side, slot).performClick() }
        ui.runOnIdle { assertEquals(all, taps) }
    }

    @Test
    fun columnsAreCenteredWithEqualGaps() {
        show()
        ui.waitForIdle()
        val area = ui.onNodeWithTag("board").bounds()
        val gap = 10 * ui.activity.resources.displayMetrics.density
        val heights = mutableListOf<Float>()
        for (side in MatchSide.entries) {
            val tiles = board.tiles(side).indices.map { tile(side, it).bounds() }
            heights += tiles.map { it.height }
            assertEquals(area.center.y, (tiles.first().top + tiles.last().bottom) / 2, 2f)
            tiles.zipWithNext { above, below -> assertEquals(gap, below.top - above.bottom, 2f) }
            assertTrue(tiles.first().top >= area.top - 1 && tiles.last().bottom <= area.bottom + 1)
        }
        assertEquals(heights.min(), heights.max(), 1f)
    }

    @Test
    fun longTextsFitInBothThemesAndFontSizes() {
        show()
        // A roomy board, then the smallest one: 48dp tiles inside a 360dp phone's margins.
        val sizes = listOf(360.dp to 500.dp, 328.dp to 338.dp)
        for (isDark in listOf(false, true)) for (scale in listOf(1f, 1.3f)) for (size in sizes) {
            ui.runOnIdle {
                dark = isDark
                fontScale = scale
                width = size.first
                height = size.second
            }
            ui.waitForIdle()
            for (side in MatchSide.entries) for (slot in board.tiles(side).indices) {
                val node = tile(side, slot)
                val text = board.tiles(side)[slot].text
                node.assertTextEquals(text)
                val layouts = mutableListOf<TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                assertFalse("$text overflows at $scale", layout.hasVisualOverflow)
                assertTrue(layout.lineCount <= if (text == "しゅくだい") 1 else 2)
                assertFalse((0 until layout.lineCount).any(layout::isLineEllipsized))
                assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
            }
        }
    }

    @Test
    fun lowBoardScrollsToItsLastTile() {
        height = 200.dp
        show()
        tile(MatchSide.RIGHT, 5).performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(MatchSide.RIGHT to 5), taps) }
        assertEquals(48 * ui.activity.resources.displayMetrics.density, tile(MatchSide.RIGHT, 5).bounds().height, 2f)
    }

    @Test
    fun marksAreSpokenAndMarkedTilesTakeNoTaps() {
        show(play = true)
        val left = board.left.indexOfFirst { it.text == longWord }
        val right = board.right.indexOfFirst { it.text == "please treat me well" }
        val other = board.right.indexOfFirst { it.text == "shop" }
        fun state(side: MatchSide, slot: Int) =
            tile(side, slot).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

        tile(MatchSide.LEFT, left).assertIsNotSelected().performClick().assertIsSelected()
        tile(MatchSide.RIGHT, other).performClick()
        assertEquals("wrong", state(MatchSide.LEFT, left))
        tile(MatchSide.RIGHT, other).assertIsNotEnabled()

        ui.runOnIdle { board = MatchBoard.create(pairs, listOf("dog"), Random(1)) }
        tile(MatchSide.RIGHT, right).performClick()
        tile(MatchSide.LEFT, left).performClick()
        assertEquals("matched", state(MatchSide.LEFT, left))
        assertEquals("matched", state(MatchSide.RIGHT, right))

        val before = tile(MatchSide.LEFT, left).bounds()
        ui.runOnIdle { board = board.refill(Random(1)) }
        tile(MatchSide.LEFT, left).assertTextEquals(board.left[left].text).assertIsEnabled()
        assertEquals(before, tile(MatchSide.LEFT, left).bounds())
    }
}
