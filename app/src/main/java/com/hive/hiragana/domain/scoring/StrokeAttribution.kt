package com.hive.hiragana.domain.scoring

/**
 * One kana unit's handwriting score within a scored whole word — the glyph it
 * was written for, plus its [CharacterScore]. Ordered as the word reads.
 */
data class WordUnitScore(val glyph: String, val score: CharacterScore, val index: Int)

/**
 * Pure geometry that splits a flat list of user strokes into per-cell groups,
 * so each kana of a whole word (traced on one sheet, one cell per
 * [com.hive.hiragana.domain.model.KanaUnits] unit) can be scored independently.
 *
 * Ownership follows the first sample, including slop in a gap. Overshoot
 * stays with the original cell and penalizes fit there. Ties go left/up.
 */
object StrokeAttribution {
    inline fun nearest(x: Float, y: Float, count: Int, cellAt: (Int) -> CellRect): Int {
        var best = -1
        var distance = Float.MAX_VALUE
        for (i in 0 until count) {
            val cell = cellAt(i)
            val dx = maxOf(cell.left - x, 0f, x - (cell.left + cell.size))
            val dy = maxOf(cell.top - y, 0f, y - (cell.top + cell.size))
            val d = dx * dx + dy * dy
            if (d < distance) {
                best = i
                distance = d
            }
        }
        return best
    }

    /**
     * Groups [strokes] by nearest [cells] entry, preserving stroke order within
     * each group. Returns one list per cell (same size/order as [cells]); empty
     * strokes are ignored, and an empty [cells] yields an empty result.
     */
    fun groupByCell(
        strokes: List<List<Pt>>,
        cells: List<CellRect>,
    ): List<List<List<Pt>>> {
        return indicesByCell(strokes, cells).map { group -> group.map { strokes[it] } }
    }

    /** [groupByCell], but as indices into [strokes]. */
    fun indicesByCell(strokes: List<List<Pt>>, cells: List<CellRect>): List<List<Int>> {
        val groups = List(cells.size) { mutableListOf<Int>() }
        if (cells.isEmpty()) return groups
        strokes.forEachIndexed { i, stroke ->
            val start = stroke.firstOrNull() ?: return@forEachIndexed
            groups[nearest(start.x, start.y, cells.size) { cells[it] }].add(i)
        }
        return groups
    }

    /** False for a slop-only mark entirely outside [cell], which can't be part of a word's kana. */
    fun touches(stroke: List<Pt>, cell: CellRect): Boolean = stroke.any {
        it.x in cell.left..(cell.left + cell.size) && it.y in cell.top..(cell.top + cell.size)
    }
}
