package com.hive.hiragana.drawing.canvas

import com.hive.hiragana.domain.model.PracticeLayout
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One planned practice grid: [cols] × [rows] whole copies of the item, each
 * cell [side] px square. A copy of a long word wraps onto [lines] lines of up
 * to [cellsPerLine] cells, [cellGap] px apart. Always a complete grid — no
 * ragged last row of copies.
 */
data class SheetGrid(
    val cols: Int,
    val rows: Int,
    val side: Float,
    val cellsPerLine: Int,
    val lines: Int = 1,
    val cellGap: Float = 0f,
) {
    val copies: Int get() = cols * rows
}

/**
 * Plans the practice sheet's grid for a [PracticeLayout] — pure geometry, no
 * Compose/Android dependencies (same testability pattern as GeometryScorer).
 *
 * XL ([PracticeLayout.SINGLE]) is exactly one copy, sized to the sheet — the
 * only layout with well-defined scoring cells. Up to [ONE_LINE_MAX] cells it
 * is a single row; a longer word wraps ([wrapOneCopy]), because on one line
 * its squares shrink to a sliver above an empty sheet (device-found:
 * コンピューター got 45dp squares, half the size it has room for).
 *
 * The repetition sizes L → M → S must each have visibly smaller cells AND
 * strictly more copies than the size before. Two planners share that job:
 *
 * - [chainSizes] for characters and short words: the classic sizes.
 * - [spreadSizes] for wrapped words, and for any item whose chain hits
 *   [cellFloor] early. There the chain gives two or three identical sizes
 *   (device-found: L, M and S all the same for 5- and 6-kana words, M and S
 *   for 4-kana ones), so the three sizes are chosen together instead.
 *
 * A "copy" is the full unit being practiced: one cell for a character, all
 * [cellCount] kana cells for a word. [cellGap] separates cells within a copy
 * ([tightCellGap] in spread grids, where wrapped lines must still read as one
 * copy), [slotGap] separates copies. [singleHeight] is the height XL gets when
 * it differs from [availHeight] (a scored sheet reserves room for feedback),
 * so L is compared with the XL the learner really sees.
 */
fun planSheetGrid(
    layout: PracticeLayout,
    cellCount: Int,
    availWidth: Float,
    availHeight: Float,
    cellGap: Float,
    slotGap: Float,
    cellFloor: Float,
    tightCellGap: Float = cellGap,
    singleHeight: Float = availHeight,
): SheetGrid {
    val k = cellCount.coerceAtLeast(1)
    val xl = if (k > ONE_LINE_MAX) {
        wrapOneCopy(k, availWidth, singleHeight, cellGap, comfort = cellFloor * COMFORT)
    } else {
        val side = minOf((availWidth - cellGap * (k - 1)) / k, singleHeight)
        SheetGrid(cols = 1, rows = 1, side = side, cellsPerLine = k, cellGap = cellGap)
    }
    if (layout == PracticeLayout.SINGLE) return xl

    val sizes = chainSizes(k, availWidth, availHeight, cellGap, slotGap, cellFloor)
        .takeIf { k <= ONE_LINE_MAX && (listOf(xl) + it).zipWithNext().all { (a, b) -> b.copies > a.copies } }
        ?: spreadSizes(xl, k, availWidth, availHeight, tightCellGap, slotGap, cellFloor)
    return when (layout) {
        PracticeLayout.LARGE -> sizes[0]
        PracticeLayout.MEDIUM -> sizes[1]
        else -> sizes[2]
    }
}

/**
 * One copy of a long word, wrapped onto the fewest lines whose cells are big
 * enough: at least [comfort], or close to the largest any wrapping can give.
 * Fewest rather than largest, so a word isn't broken up more than it needs
 * (アイスク/リーム, not アイス/クリー/ム).
 */
private fun wrapOneCopy(k: Int, width: Float, height: Float, gap: Float, comfort: Float): SheetGrid {
    val options = (1..k).map { lines ->
        val across = (k + lines - 1) / lines
        val side = minOf(
            (width - gap * (across - 1)) / across,
            (height - gap * (lines - 1)) / lines,
        )
        SheetGrid(1, 1, side.coerceAtLeast(1f), across, lines, gap)
    }
    val enough = minOf(comfort, options.maxOf { it.side } * NEAR_BEST)
    return options.first { it.side >= enough }
}

/**
 * L, M and S chosen together: the three different copy counts whose sides come
 * closest to even steps from [xl] down to [cellFloor], each at most [SPREAD_STEP]
 * of the one before, preferring counts that fill the sheet. If three don't fit
 * above the floor, the smallest sizes may go a little below it; if even that
 * fails (a very long word in a very large font), the last sizes repeat.
 */
private fun spreadSizes(
    xl: SheetGrid,
    k: Int,
    width: Float,
    height: Float,
    gap: Float,
    slotGap: Float,
    cellFloor: Float,
): List<SheetGrid> {
    // The biggest cells for each copy count. A wrapped word stacks its copies
    // in one column: side by side, two wrapped copies would read as one.
    fun largestPerCount(minSide: Float): List<SheetGrid> {
        val best = sortedMapOf<Int, SheetGrid>()
        for (lines in 1..xl.lines) {
            val across = (k + lines - 1) / lines
            for (cols in 1..if (lines == 1) MAX_WORD_COLS else 1) {
                val fitWidth = ((width - slotGap * (cols - 1)) / cols - gap * (across - 1)) / across
                var rows = 1
                while (true) {
                    val fitHeight = ((height - slotGap * (rows - 1)) / rows - gap * (lines - 1)) / lines
                    val grid = SheetGrid(cols, rows, minOf(fitWidth, fitHeight), across, lines, gap)
                    if (grid.side < minSide) break
                    if (grid.copies > 1 && grid.side > (best[grid.copies]?.side ?: 0f)) best[grid.copies] = grid
                    rows++
                }
            }
        }
        return best.values.toList()
    }

    val smallest = minOf(cellFloor, xl.side * SMALLEST_SHARE)
    val targets = (1..3).map { xl.side * (smallest / xl.side).pow(it / 3f) }

    fun pick(options: List<SheetGrid>, minSide: Float, steps: Int): List<SheetGrid>? {
        var bestCost = Float.MAX_VALUE
        var best: List<SheetGrid>? = null
        fun search(from: Int, prev: Float, cost: Float, chosen: List<SheetGrid>) {
            if (cost >= bestCost) return
            if (chosen.size == steps) {
                bestCost = cost
                best = chosen
                return
            }
            for (i in from until options.size) {
                val side = minOf(options[i].side, prev * SPREAD_STEP)
                if (side < minSide) continue
                val miss = ln(side / targets[chosen.size])
                // Rows left empty: the most copies that fit at nearly this side.
                val full = options.last { it.side >= side * NEARLY_SAME }.copies
                val unused = ln(full.toFloat() / options[i].copies)
                search(i + 1, side, cost + miss * miss + UNUSED_WEIGHT * unused * unused, chosen + options[i].copy(side = side))
            }
        }
        search(0, xl.side, 0f, emptyList())
        return best
    }

    for (steps in 3 downTo 1) {
        for (share in FLOOR_SHARES) {
            val minSide = cellFloor * share
            val sizes = pick(largestPerCount(minSide), minSide, steps) ?: continue
            return List(3) { sizes[minOf(it, sizes.lastIndex)] }
        }
    }
    return List(3) { xl }
}

/**
 * The classic L → M → S chain, each size derived from the previous one's
 * actual result, because cells quantize to whole grids and independent targets
 * can land on the same grid (device-found: single-char M and S with equal
 * square counts, 2-kana L and M both at 10 copies):
 *
 * 1. **Visibly smaller cells** — each size's target side is
 *    `min(availWidth / divisor, SIZE_STEP × previous side)`. The absolute
 *    anchors (width / 2 / 2.5 / 3) keep lone characters on the classic sizes;
 *    the chain cap guarantees a ≥25% drop for words.
 * 2. **Strictly more copies** — after packing, rows are added (shrinking the
 *    cells) until the count strictly exceeds the previous size's.
 * 3. **Never unusably small** — targets clamp to [cellFloor]; when that makes
 *    a strict increase impossible the sizes repeat, and [planSheetGrid] uses
 *    [spreadSizes] instead.
 */
private fun chainSizes(
    k: Int,
    availWidth: Float,
    availHeight: Float,
    cellGap: Float,
    slotGap: Float,
    cellFloor: Float,
): List<SheetGrid> {
    val sizes = mutableListOf<SheetGrid>()
    // Cell side when `cols` whole copies share the width / `rows` share the height.
    fun widthFit(cols: Int): Float =
        ((availWidth - slotGap * (cols - 1)) / cols - cellGap * (k - 1)) / k
    fun heightFit(rows: Int): Float = (availHeight - slotGap * (rows - 1)) / rows

    var prev = SheetGrid(1, 1, minOf(widthFit(1), availHeight), k, cellGap = cellGap)
    for (size in listOf(PracticeLayout.LARGE, PracticeLayout.MEDIUM, PracticeLayout.SMALL)) {
        val target = minOf(availWidth / size.divisor, prev.side * SIZE_STEP)
            .coerceAtLeast(cellFloor)
        // Columns: whole copies across the width at the target size. Rounding
        // UP packs an extra column only while the squeezed cells stay within
        // ~10% of the target (the gaps otherwise cost an exact-fit column).
        val slotWidth = target * k + cellGap * (k - 1)
        val exactCols = (availWidth + slotGap) / (slotWidth + slotGap)
        val roundedCols = exactCols.roundToInt().coerceAtLeast(1)
        val cols = if (widthFit(roundedCols) >= target * SQUEEZE) {
            roundedCols
        } else {
            exactCols.toInt().coerceAtLeast(1)
        }
        val side0 = minOf(target, widthFit(cols), availHeight)
        // Rows: fill the height, with the same ~10% round-up tolerance.
        val exactRows = (availHeight + slotGap) / (side0 + slotGap)
        val roundedRows = exactRows.roundToInt().coerceAtLeast(1)
        var rows = if (heightFit(roundedRows) >= side0 * SQUEEZE) {
            roundedRows
        } else {
            exactRows.toInt().coerceAtLeast(1)
        }
        // A size step must buy strictly more copies; add rows (shrinking the
        // cells) until it does — unless that would sink below the floor, where
        // the ladder saturates.
        while (cols * rows <= prev.copies &&
            minOf(side0, heightFit(rows + 1)) >= cellFloor
        ) {
            rows++
        }
        val grid = SheetGrid(cols, rows, minOf(side0, heightFit(rows)), k, cellGap = cellGap)
        sizes += grid
        prev = grid
    }
    return sizes
}

/** Words up to this many cells stay on one line at every size. */
internal const val ONE_LINE_MAX = 4

/** Cells this many times the writability floor (70dp) are big enough to stop wrapping. */
private const val COMFORT = 1.75f

/** Cells this close to the largest possible also stop the wrapping. */
private const val NEAR_BEST = 0.85f

/** Each spread size's cells are at most this fraction of the previous size's. */
private const val SPREAD_STEP = 0.85f

/** S aims for the floor, but for at most this share of XL when XL is already near it. */
private const val SMALLEST_SHARE = 0.7f

/** How far below the floor spread cells may go: 34dp, then 30dp if sizes would repeat. */
private val FLOOR_SHARES = listOf(0.85f, 0.75f)

/** How much empty paper counts against a spread size, next to missing its target. */
private const val UNUSED_WEIGHT = 0.15f

/** Cells this close in size look the same, so the grid with more copies is better. */
private const val NEARLY_SAME = 0.92f

/** More one-line copies than this never fit side by side on a phone. */
private const val MAX_WORD_COLS = 4

/** Each size's cells are at most this fraction of the previous size's. */
private const val SIZE_STEP = 0.75f

/** How far below target a squeezed row/column may shrink the cells (~10%). */
private const val SQUEEZE = 0.9f
