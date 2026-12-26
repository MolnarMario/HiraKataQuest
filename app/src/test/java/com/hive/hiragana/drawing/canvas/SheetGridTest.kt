package com.hive.hiragana.drawing.canvas

import com.hive.hiragana.domain.model.PracticeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Property-style checks of the practice-sheet size ladder across the real
 * variation space: 1-cell characters through 11-cell words, on canvas shapes
 * from square to tall to compact. These pin the guarantees the sizes were
 * redesigned around (2026-07-24) after two on-device regressions where
 * adjacent sizes produced the same number of squares.
 */
class SheetGridTest {

    // 10dp / 18dp / 40dp at the Realme's 3x density.
    private val cellGapPx = 30f
    private val slotGapPx = 54f
    private val floorPx = 120f

    private val canvasShapes = listOf(
        1050f to 1050f, // square
        1050f to 1300f, // tall (Pixel-like)
        1050f to 1150f, // the Realme's practice canvas
        1050f to 900f, // short (large-font panel boost eats height)
        900f to 1100f, // compact width
    )

    private val repetitionSizes =
        listOf(PracticeLayout.LARGE, PracticeLayout.MEDIUM, PracticeLayout.SMALL)

    private fun plan(layout: PracticeLayout, k: Int, w: Float, h: Float): SheetGrid =
        planSheetGrid(
            layout = layout,
            cellCount = k,
            availWidth = w,
            availHeight = h,
            cellGap = if (k > 1) cellGapPx else 0f,
            slotGap = slotGapPx,
            cellFloor = floorPx,
        )

    private fun extent(grid: SheetGrid, slotGap: Float = slotGapPx): Pair<Float, Float> {
        val copyWidth = grid.side * grid.cellsPerLine + grid.cellGap * (grid.cellsPerLine - 1)
        val copyHeight = grid.side * grid.lines + grid.cellGap * (grid.lines - 1)
        return copyWidth * grid.cols + slotGap * (grid.cols - 1) to
            copyHeight * grid.rows + slotGap * (grid.rows - 1)
    }

    /** A grid saturated at the floor may stop growing; everything else must not. */
    private fun isFloorBound(grid: SheetGrid): Boolean = grid.side <= floorPx / 0.9f

    @Test
    fun `XL is always exactly one copy`() {
        for ((w, h) in canvasShapes) for (k in 1..11) {
            val xl = plan(PracticeLayout.SINGLE, k, w, h)
            assertEquals("cols k=$k ${w}x$h", 1, xl.cols)
            assertEquals("rows k=$k ${w}x$h", 1, xl.rows)
            assertTrue("side k=$k ${w}x$h", xl.side > 0f)
        }
    }

    @Test
    fun `every step down strictly increases copies until the floor`() {
        for ((w, h) in canvasShapes) for (k in 1..11) {
            var prev = plan(PracticeLayout.SINGLE, k, w, h)
            for (size in repetitionSizes) {
                val grid = plan(size, k, w, h)
                if (!isFloorBound(grid)) {
                    assertTrue(
                        "$size k=$k ${w}x$h: ${grid.copies} !> ${prev.copies}",
                        grid.copies > prev.copies,
                    )
                } else {
                    // Saturated ladders may stall, but must never go backwards.
                    assertTrue(
                        "$size k=$k ${w}x$h: ${grid.copies} < ${prev.copies}",
                        grid.copies >= prev.copies,
                    )
                }
                prev = grid
            }
        }
    }

    @Test
    fun `every step down visibly shrinks the cells until the floor`() {
        for ((w, h) in canvasShapes) for (k in 1..11) {
            var prev = plan(PracticeLayout.SINGLE, k, w, h)
            for (size in repetitionSizes) {
                val grid = plan(size, k, w, h)
                if (!isFloorBound(grid)) {
                    assertTrue(
                        "$size k=$k ${w}x$h: side ${grid.side} !<= 0.9*${prev.side}",
                        grid.side <= prev.side * 0.9f + 0.5f,
                    )
                }
                assertTrue("$size k=$k ${w}x$h", grid.side <= prev.side + 0.5f)
                prev = grid
            }
        }
    }

    @Test
    fun `grids always fit the canvas`() {
        for ((w, h) in canvasShapes) for (k in 1..11) {
            for (size in PracticeLayout.entries) {
                val grid = plan(size, k, w, h)
                val (gridWidth, gridHeight) = extent(grid)
                assertTrue("$size k=$k ${w}x$h width $gridWidth > $w", gridWidth <= w + 0.5f)
                assertTrue("$size k=$k ${w}x$h height $gridHeight > $h", gridHeight <= h + 0.5f)
            }
        }
    }

    @Test
    fun `cells never sink below the writability floor unless XL itself is smaller`() {
        for ((w, h) in canvasShapes) for (k in 1..11) {
            val xl = plan(PracticeLayout.SINGLE, k, w, h)
            for (size in repetitionSizes) {
                val grid = plan(size, k, w, h)
                assertTrue(
                    "$size k=$k ${w}x$h side ${grid.side}",
                    grid.side >= minOf(floorPx * 0.75f, xl.side),
                )
            }
        }
    }

    /** Pinned regression: single-char M and S showed the same square count. */
    @Test
    fun `single character M and S are distinct on the Realme canvas`() {
        val m = plan(PracticeLayout.MEDIUM, 1, 1050f, 1150f)
        val s = plan(PracticeLayout.SMALL, 1, 1050f, 1150f)
        assertTrue("copies ${s.copies} !> ${m.copies}", s.copies > m.copies)
        assertTrue("side ${s.side} !< ${m.side}", s.side < m.side)
    }

    /** Pinned regression: a 2-kana word's L and M both gave 10 copies. */
    @Test
    fun `2-kana word L and M are distinct on the Realme canvas`() {
        val l = plan(PracticeLayout.LARGE, 2, 1050f, 1150f)
        val m = plan(PracticeLayout.MEDIUM, 2, 1050f, 1150f)
        assertTrue("copies ${m.copies} !> ${l.copies}", m.copies > l.copies)
        assertTrue("side ${m.side} !< ${l.side}", m.side < l.side)
    }

    /** L must not be XL-sized for a 2-kana word (the original complaint). */
    @Test
    fun `2-kana word L is visibly smaller than XL`() {
        val xl = plan(PracticeLayout.SINGLE, 2, 1050f, 1150f)
        val l = plan(PracticeLayout.LARGE, 2, 1050f, 1150f)
        assertTrue("side ${l.side} !<= 0.8*${xl.side}", l.side <= xl.side * 0.8f)
        assertTrue(l.copies > 1)
    }

    @Test
    fun `long words wrap within phone and enlarged font bounds`() {
        for (count in 7..11) for (height in listOf(160f, 260f, 320f)) {
            val grid = planSheetGrid(PracticeLayout.SINGLE, count, 340f, height, 10f, 18f, 40f)
            assertTrue(grid.side >= 40f)
            assertTrue(grid.lines > 1)
            assertTrue(grid.lines * grid.cellsPerLine >= count)
            assertTrue((grid.side + 10) * grid.cellsPerLine <= 350.01f)
            assertTrue((grid.side + 10) * grid.lines <= height + 10.01f)
        }
    }

    // ----- Real sheets, in dp: the width, the height of an L/M/S sheet, and
    // the smaller height XL has once its feedback strips are reserved.

    private class Sheet(val name: String, val width: Float, val height: Float, val single: Float)

    private val phones = listOf(
        Sheet("Realme", 316f, 373f, 253f),
        Sheet("Realme, font 1.3", 316f, 328f, 208f),
        Sheet("S26 Ultra", 340f, 434f, 314f),
        Sheet("S26 Ultra, font 1.3", 340f, 387f, 267f),
        Sheet("Pixel 7", 367f, 499f, 379f),
        Sheet("Pixel 7, font 1.3", 367f, 446f, 326f),
    )

    private fun planDp(layout: PracticeLayout, k: Int, width: Float, height: Float, single: Float) = planSheetGrid(
        layout = layout,
        cellCount = k,
        availWidth = width,
        availHeight = if (layout == PracticeLayout.SINGLE) single else height,
        cellGap = if (k > 1) 10f else 0f,
        slotGap = 18f,
        cellFloor = 40f,
        tightCellGap = if (k > 1) 6f else 0f,
        singleHeight = single,
    )

    private fun ladder(sheet: Sheet, k: Int) =
        PracticeLayout.entries.map { planDp(it, k, sheet.width, sheet.height, sheet.single) }

    /** Pinned regression: コンピューター looked the same at L, M and S. */
    @Test
    fun `every word length has four different sizes on real phones`() {
        for (sheet in phones) for (k in 1..11) {
            ladder(sheet, k).zipWithNext { bigger, smaller ->
                val where = "${sheet.name} k=$k: $bigger -> $smaller"
                assertTrue(where, smaller.copies > bigger.copies)
                assertTrue(where, smaller.side <= bigger.side * 0.9f)
                assertTrue(where, smaller.side >= 30f)
            }
        }
    }

    @Test
    fun `grids fit real phones`() {
        for (sheet in phones) for (k in 1..11) for (layout in PracticeLayout.entries) {
            val grid = planDp(layout, k, sheet.width, sheet.height, sheet.single)
            val (width, height) = extent(grid, slotGap = 18f)
            val room = if (layout == PracticeLayout.SINGLE) sheet.single else sheet.height
            assertTrue("${sheet.name} $layout k=$k $width", width <= sheet.width + 0.1f)
            assertTrue("${sheet.name} $layout k=$k $height", height <= room + 0.1f)
            assertTrue(grid.lines * grid.cellsPerLine >= k)
        }
    }

    /** Pinned regression: 6 kana on one line got 44dp squares on the Realme. */
    @Test
    fun `5 and 6 kana words wrap onto two lines at XL`() {
        for (sheet in phones) for (k in 5..6) {
            val xl = ladder(sheet, k).first()
            assertEquals(sheet.name, 2, xl.lines)
            assertEquals(sheet.name, 3, xl.cellsPerLine)
            assertTrue("${sheet.name} k=$k ${xl.side}", xl.side >= 95f)
        }
    }

    @Test
    fun `a word is not broken into more lines than it needs`() {
        for (sheet in phones) {
            for (k in 1..4) assertEquals("${sheet.name} k=$k", 1, ladder(sheet, k).first().lines)
            for (k in 7..8) assertEquals("${sheet.name} k=$k", 2, ladder(sheet, k).first().lines)
        }
    }

    private class Classic(val k: Int, val w: Float, val h: Float, val single: Float, val sizes: List<Pair<Int, Float>>)

    /** Characters and short words keep the sizes they had before long words wrapped. */
    @Test
    fun `short items keep their classic sizes`() {
        val classics = listOf(
            Classic(1, 316f, 373f, 289f, listOf(1 to 289.0f, 4 to 149.0f, 6 to 111.8f, 12 to 79.8f)), // Realme
            Classic(2, 316f, 373f, 253f, listOf(1 to 153.0f, 3 to 112.3f, 4 to 79.8f, 10 to 59.8f)), // Realme
            Classic(3, 316f, 373f, 253f, listOf(1 to 98.7f, 4 to 74.0f, 5 to 55.5f, 14 to 37.9f)), // Realme
            Classic(1, 316f, 328f, 244f, listOf(1 to 244.0f, 4 to 149.0f, 6 to 97.3f, 12 to 68.5f)), // Realme, font 1.3
            Classic(2, 316f, 328f, 208f, listOf(1 to 153.0f, 2 to 114.8f, 3 to 86.1f, 8 to 64.5f)), // Realme, font 1.3
            Classic(3, 316f, 328f, 208f, listOf(1 to 98.7f, 4 to 68.5f, 5 to 51.2f, 12 to 39.7f)), // Realme, font 1.3
            Classic(1, 340f, 434f, 350f, listOf(1 to 340.0f, 4 to 161.0f, 6 to 120.8f, 12 to 90.6f)), // S26 Ultra
            Classic(2, 340f, 434f, 314f, listOf(1 to 165.0f, 3 to 123.8f, 4 to 92.8f, 10 to 69.6f)), // S26 Ultra
            Classic(3, 340f, 434f, 314f, listOf(1 to 106.7f, 5 to 72.4f, 6 to 54.3f, 16 to 38.5f)), // S26 Ultra
            Classic(4, 340f, 434f, 314f, listOf(1 to 77.5f, 6 to 57.3f, 7 to 43.0f, 8 to 38.5f)), // S26 Ultra
            Classic(1, 367f, 499f, 415f, listOf(1 to 367.0f, 4 to 174.5f, 6 to 130.9f, 12 to 98.2f)), // Pixel 7
            Classic(2, 367f, 499f, 379f, listOf(1 to 178.5f, 3 to 133.9f, 4 to 100.4f, 12 to 68.2f)), // Pixel 7
            Classic(3, 367f, 499f, 379f, listOf(1 to 115.7f, 5 to 85.4f, 6 to 64.1f, 16 to 46.6f)), // Pixel 7
            Classic(4, 367f, 499f, 379f, listOf(1 to 84.2f, 6 to 63.2f, 8 to 46.6f, 20 to 33.7f)), // Pixel 7
            Classic(1, 367f, 446f, 362f, listOf(1 to 362.0f, 4 to 174.5f, 6 to 130.9f, 12 to 98.0f)), // Pixel 7, font 1.3
            Classic(2, 367f, 446f, 326f, listOf(1 to 178.5f, 3 to 133.9f, 4 to 98.0f, 10 to 73.5f)), // Pixel 7, font 1.3
            Classic(3, 367f, 446f, 326f, listOf(1 to 115.7f, 4 to 86.8f, 6 to 59.3f, 14 to 44.5f)), // Pixel 7, font 1.3
            Classic(4, 367f, 446f, 326f, listOf(1 to 84.2f, 6 to 59.3f, 7 to 44.5f, 18 to 33.6f)), // Pixel 7, font 1.3
        )
        for (c in classics) PracticeLayout.entries.forEachIndexed { i, layout ->
            val grid = planDp(layout, c.k, c.w, c.h, c.single)
            assertEquals("$layout k=${c.k} ${c.w}x${c.h}", c.sizes[i].first, grid.copies)
            assertEquals("$layout k=${c.k} ${c.w}x${c.h}", c.sizes[i].second, grid.side, 0.1f)
        }
    }
}
