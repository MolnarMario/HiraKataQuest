package com.hive.hiragana.drawing.replay

import com.hive.hiragana.domain.model.StrokeDefinition
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.domain.scoring.GeometryScorer
import com.hive.hiragana.domain.scoring.Pt
import com.hive.hiragana.domain.scoring.StrokeAttribution
import com.hive.hiragana.drawing.stroke.StrokePoint
import kotlin.math.ceil
import kotlin.math.hypot

/** Side of the square every replay coordinate lives in: the KanjiVG viewBox. */
const val REPLAY_BOX = 109f

/** How long the writing takes to slide onto the correct character. */
const val REPLAY_SLIDE_MILLIS = 700f

/** The whole replay, slide included, never takes longer than this. */
const val REPLAY_MAX_MILLIS = 12_000f

private const val PAUSE_MILLIS = 300f
private const val MIN_STROKE_MILLIS = 250f
private const val MAX_STROKE_MILLIS = 1_500f

/**
 * Farthest a point may be from its correct stroke, as a share of the square.
 * At 4 percent a careful but slightly unsteady trace already turned orange;
 * WritingReplayTest pins both sides over every kana.
 */
internal const val DRIFT_TOLERANCE = 0.05f

/** Longest gap between two points, so a color change lands where the drift starts. */
private const val POINT_SPACING = REPLAY_BOX * 0.01f

/**
 * One stroke of the replay, in its square's [REPLAY_BOX] space.
 *
 * @param square   index of the writing square
 * @param number   1-based: the learner's stroke count in that square, or the
 *                 correct stroke's number when the learner left it out
 * @param points   the learner's stroke on the correct character; empty if missing
 * @param times    when each point is reached, 0..1 of the stroke's duration
 * @param lengths  how much of the line is drawn by each point, 0..1
 * @param drifted  which points are too far from [correct]
 * @param correct  the correct stroke with the same number; null for a surplus one
 */
class ReplayStroke internal constructor(
    val square: Int,
    val number: Int,
    val points: List<Pt>,
    val times: FloatArray,
    val lengths: FloatArray,
    val drifted: BooleanArray,
    val correct: List<Pt>?,
    val startMillis: Float,
    val durationMillis: Float,
) {
    val isMissing: Boolean get() = points.isEmpty()
    val hasDrift: Boolean get() = drifted.any { it }

    /** 0 before the stroke starts, 1 once it is complete. */
    fun timeAt(elapsedMillis: Float): Float =
        ((elapsedMillis - startMillis) / durationMillis).coerceIn(0f, 1f)

    /**
     * How much of the correct stroke to show: as much as the learner has drawn
     * of theirs, so the two lines run side by side.
     */
    fun correctShare(time: Float): Float {
        if (time >= 1f || lengths.isEmpty() || lengths.last() == 0f) return time
        val next = times.indexOfFirst { it > time }
        if (next <= 0) return if (next == 0) 0f else 1f
        val span = times[next] - times[next - 1]
        val part = (time - times[next - 1]) / span
        return lengths[next - 1] + (lengths[next] - lengths[next - 1]) * part
    }
}

/**
 * Takes a point of the lined-up writing back to where the learner wrote it:
 * times [scale], plus the shift. The slide runs from this to no change at all.
 */
class WrittenPlace internal constructor(val scale: Float, val dx: Float, val dy: Float)

/**
 * Everything "Replay my writing" shows: the learner's strokes lined up with
 * the correct character the way the form score does it, their timing, and the
 * parts that drifted. Pure: it knows nothing of Android or of the canvas size,
 * and never changes the ink it is built from.
 */
class WritingReplay private constructor(
    /** In playing order, missing strokes last. */
    val strokes: List<ReplayStroke>,
    /** Per square, where its writing was; null for an empty square. */
    val places: List<WrittenPlace?>,
    val totalMillis: Float,
    /** Read to screen readers at the end. */
    val announcement: String,
) {
    companion object {
        /**
         * @param ink     the submitted strokes, in canvas px
         * @param glyphs  the kana on the sheet, one per square
         * @param cells   the writing squares, in canvas px
         * @param correct per square, the timed strokes the scorer uses
         * @return null if there is nothing to replay or the sheet doesn't fit together
         */
        fun build(
            ink: List<List<StrokePoint>>,
            glyphs: List<String>,
            cells: List<CellRect>,
            correct: List<List<StrokeDefinition>>,
        ): WritingReplay? {
            if (glyphs.isEmpty() || cells.size != glyphs.size || correct.size != glyphs.size) return null
            if (cells.any { it.size <= 0f } || correct.any { it.isEmpty() }) return null
            val drawn = ink.filter { it.isNotEmpty() }
            if (drawn.isEmpty()) return null

            val outlines = drawn.map { stroke -> stroke.map { Pt(it.x, it.y) } }
            val groups = StrokeAttribution.indicesByCell(outlines, cells).mapIndexed { square, group ->
                // The grader ignores marks outside a word's squares too.
                if (glyphs.size == 1) group
                else group.filter { StrokeAttribution.touches(outlines[it], cells[square]) }
            }

            val places = arrayOfNulls<WrittenPlace>(glyphs.size)
            val planned = mutableListOf<ReplayStroke>()
            val missing = mutableListOf<ReplayStroke>()
            val squares = glyphs.indices.sortedBy { groups[it].firstOrNull() ?: Int.MAX_VALUE }
            for (square in squares) {
                val cell = cells[square]
                val reference = correct[square].map { def -> def.points.map { Pt(it.x, it.y) } }
                val written = groups[square].map { i ->
                    outlines[i].map {
                        Pt(
                            (it.x - cell.left) / cell.size * REPLAY_BOX,
                            (it.y - cell.top) / cell.size * REPLAY_BOX,
                        )
                    }
                }
                val lineUp = if (written.isEmpty()) null else LineUp(written, reference)
                places[square] = lineUp?.place
                written.forEachIndexed { i, stroke ->
                    planned += learnerStroke(
                        square, i + 1, stroke.map(lineUp!!::apply),
                        drawn[groups[square][i]].map { it.timestamp }, reference.getOrNull(i),
                    )
                }
                for (i in written.size until reference.size) {
                    missing += ReplayStroke(
                        square, i + 1, emptyList(), FloatArray(0), FloatArray(0), BooleanArray(0),
                        reference[i], 0f, strokeMillis(correct[square][i].points.last().time),
                    )
                }
            }
            val strokes = schedule(planned + missing.sortedBy { it.square })
            return WritingReplay(
                strokes = strokes,
                places = places.toList(),
                totalMillis = strokes.last().run { startMillis + durationMillis },
                announcement = announcement(strokes, glyphs),
            )
        }

        private fun strokeMillis(own: Long) = own.toFloat().coerceIn(MIN_STROKE_MILLIS, MAX_STROKE_MILLIS)

        private fun learnerStroke(
            square: Int,
            number: Int,
            raw: List<Pt>,
            stamps: List<Long>,
            correct: List<Pt>?,
        ): ReplayStroke {
            val own = stamps.last() - stamps.first()
            val points = mutableListOf(raw.first())
            val millis = mutableListOf(0f)
            for (i in 1 until raw.size) {
                val from = raw[i - 1]
                val to = raw[i]
                val parts = ceil(distance(from, to) / POINT_SPACING).toInt().coerceAtLeast(1)
                val start = (stamps[i - 1] - stamps.first()).toFloat()
                val end = (stamps[i] - stamps.first()).toFloat()
                for (part in 1..parts) {
                    val t = part / parts.toFloat()
                    points += Pt(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
                    millis += start + (end - start) * t
                }
            }
            val lengths = FloatArray(points.size)
            for (i in 1 until points.size) lengths[i] = lengths[i - 1] + distance(points[i - 1], points[i])
            val total = lengths.last()
            if (total > 0f) for (i in lengths.indices) lengths[i] /= total
            return ReplayStroke(
                square = square,
                number = number,
                points = points,
                // Ink without usable times runs at an even speed.
                times = if (own > 0L) FloatArray(points.size) { millis[it] / own } else lengths.copyOf(),
                lengths = lengths,
                drifted = BooleanArray(points.size) { i ->
                    correct == null || distanceTo(correct, points[i]) > DRIFT_TOLERANCE * REPLAY_BOX
                },
                correct = correct,
                startMillis = 0f,
                durationMillis = strokeMillis(own),
            )
        }

        /** Puts the strokes one after another, shortened evenly if they would take too long. */
        private fun schedule(strokes: List<ReplayStroke>): List<ReplayStroke> {
            val wanted = strokes.sumOf { it.durationMillis.toDouble() }.toFloat() + PAUSE_MILLIS * (strokes.size - 1)
            val pace = minOf(1f, (REPLAY_MAX_MILLIS - REPLAY_SLIDE_MILLIS) / wanted)
            var start = REPLAY_SLIDE_MILLIS
            return strokes.map { stroke ->
                val duration = stroke.durationMillis * pace
                val placed = stroke.run {
                    ReplayStroke(square, number, points, times, lengths, drifted, correct, start, duration)
                }
                start += duration + PAUSE_MILLIS * pace
                placed
            }
        }

        private fun announcement(strokes: List<ReplayStroke>, glyphs: List<String>): String {
            fun list(chosen: List<ReplayStroke>): String {
                if (glyphs.size == 1) return chosen.joinToString(", ") { "${it.number}" }
                return chosen.groupBy { it.square }.toSortedMap().entries.joinToString("; ") { (square, group) ->
                    val glyph = glyphs[square]
                    val where = if (glyphs.count { it == glyph } > 1) "$glyph in square ${square + 1}" else glyph
                    "$where: " + group.joinToString(", ") { "${it.number}" }
                }
            }
            val drifted = strokes.filter { it.hasDrift }
            val missing = strokes.filter { it.isMissing }
            return listOfNotNull(
                drifted.takeIf { it.isNotEmpty() }?.let { "Strokes that drifted: ${list(it)}" },
                missing.takeIf { it.isNotEmpty() }?.let { "Missing strokes: ${list(it)}" },
            ).joinToString(". ").ifEmpty { "No strokes drifted" }
        }
    }
}

/**
 * Lines [written] up with [reference]: both go through the form score's unit
 * square, so the writing's box is scaled evenly and centred on the correct one.
 */
private class LineUp(written: List<List<Pt>>, reference: List<List<Pt>>) {
    private val from = GeometryScorer.unitSquare(written)!!
    private val to = GeometryScorer.unitSquare(reference)!!

    fun apply(p: Pt): Pt = if (to.scale > 0f) to.invert(from.apply(p)) else Pt(to.minX, to.minY)

    val place: WrittenPlace = run {
        // A lone dot has no size to scale, so it only moves.
        val scale = if (from.scale > 0f) to.scale / from.scale else 1f
        val origin = Pt(from.minX, from.minY)
        val landed = apply(origin)
        WrittenPlace(scale, origin.x - landed.x * scale, origin.y - landed.y * scale)
    }
}

private fun distance(a: Pt, b: Pt): Float = hypot(a.x - b.x, a.y - b.y)

/** From [p] to the nearest place on the line through [line]'s points. */
private fun distanceTo(line: List<Pt>, p: Pt): Float {
    var nearest = distance(line.first(), p)
    for (i in 1 until line.size) {
        val a = line[i - 1]
        val dx = line[i].x - a.x
        val dy = line[i].y - a.y
        val square = dx * dx + dy * dy
        val t = if (square > 0f) (((p.x - a.x) * dx + (p.y - a.y) * dy) / square).coerceIn(0f, 1f) else 0f
        nearest = minOf(nearest, hypot(p.x - (a.x + dx * t), p.y - (a.y + dy * t)))
    }
    return nearest
}
