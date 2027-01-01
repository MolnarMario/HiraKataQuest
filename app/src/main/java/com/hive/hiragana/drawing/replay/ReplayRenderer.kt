package com.hive.hiragana.drawing.replay

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.hive.hiragana.domain.scoring.GeometryScorer
import com.hive.hiragana.domain.scoring.Pt

/** A single point still needs some length to show up as a round dot. */
private const val DOT_LENGTH = 0.01f

/** Draws a [WritingReplay], keeping the paths of finished strokes between frames. */
class ReplayRenderer(private val replay: WritingReplay) {

    private class StrokePaths(val whole: Path, val steady: Path, val drifted: Path, val correct: Path?)

    private val finished = replay.strokes.map { stroke ->
        StrokePaths(
            whole = Path().apply { addLine(stroke.points) },
            steady = learnerPath(stroke, 1f, drifted = false),
            drifted = learnerPath(stroke, 1f, drifted = true),
            correct = stroke.correct?.let { Path().apply { addLine(it) } },
        )
    }

    fun DrawScope.draw(elapsedMillis: Float, cells: List<Rect>, ink: Color, drift: Color, correct: Color) {
        if (cells.size != replay.places.size) return
        val slide = FastOutSlowInEasing.transform((elapsedMillis / REPLAY_SLIDE_MILLIS).coerceIn(0f, 1f))
        if (slide < 1f) {
            replay.strokes.forEachIndexed { i, stroke ->
                val place = replay.places[stroke.square]
                if (!stroke.isMissing && place != null) {
                    // The normal ink stops at the square's edge too.
                    val cell = cells[stroke.square]
                    clipRect(cell.left, cell.top, cell.right, cell.bottom) {
                        inCell(cell, place, 1f - slide) { unit ->
                            drawPath(finished[i].whole, ink, style = line(inkWidth(cell) / unit))
                        }
                    }
                }
            }
            return
        }
        // Red goes over everything, also over a later stroke that crosses it.
        for (layer in Layer.entries) {
            replay.strokes.forEachIndexed { i, stroke ->
                val time = stroke.timeAt(elapsedMillis)
                if (elapsedMillis < stroke.startMillis) return@forEachIndexed
                val done = time >= 1f
                val cell = cells[stroke.square]
                inCell(cell) { unit ->
                    if (layer == Layer.CORRECT) {
                        val path = finished[i].correct ?: return@inCell
                        val shown = if (done) path else shortened(stroke.correct!!, stroke.correctShare(time))
                        drawPath(shown, correct, style = line(correctWidth(cell) / unit))
                    } else if (!stroke.isMissing) {
                        val drifted = layer == Layer.DRIFT
                        val shown = when {
                            !done -> learnerPath(stroke, time, drifted)
                            drifted -> finished[i].drifted
                            else -> finished[i].steady
                        }
                        drawPath(shown, if (drifted) drift else ink, style = line(inkWidth(cell) / unit))
                    }
                }
            }
        }
    }

    private enum class Layer { INK, DRIFT, CORRECT }

    private fun DrawScope.inkWidth(cell: Rect) = maxOf(cell.width * 0.045f, 3.dp.toPx())

    private fun DrawScope.correctWidth(cell: Rect) = maxOf(cell.width * 0.012f, 1.5.dp.toPx())

    private fun line(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

    /**
     * Draws in [cell]'s [REPLAY_BOX] space, [away] of the way back to where
     * the writing was. [block] gets the px size of one unit, for line widths.
     */
    private fun DrawScope.inCell(
        cell: Rect,
        place: WrittenPlace? = null,
        away: Float = 0f,
        block: DrawScope.(unit: Float) -> Unit,
    ) {
        val unit = cell.width / REPLAY_BOX
        val size = if (place == null) 1f else 1f + (place.scale - 1f) * away
        val dx = (place?.dx ?: 0f) * away
        val dy = (place?.dy ?: 0f) * away
        withTransform({
            translate(cell.left + dx * unit, cell.top + dy * unit)
            scale(size * unit, size * unit, pivot = Offset.Zero)
        }) { block(size * unit) }
    }

    /** The steady or the drifted parts of a stroke, as far as it is drawn at [time]. */
    private fun learnerPath(stroke: ReplayStroke, time: Float, drifted: Boolean): Path {
        val path = Path()
        val points = stroke.points
        if (points.isEmpty()) return path
        if (points.size == 1 || stroke.lengths.last() == 0f) {
            if (stroke.drifted[0] == drifted) path.addLine(points.take(1))
            return path
        }
        var open = false
        for (i in 1 until points.size) {
            val from = stroke.times[i - 1]
            if (from > time) break
            if ((stroke.drifted[i - 1] || stroke.drifted[i]) != drifted) {
                open = false
                continue
            }
            val to = stroke.times[i]
            val part = if (to > time) (time - from) / (to - from) else 1f
            if (!open) path.moveTo(points[i - 1].x, points[i - 1].y)
            open = true
            path.lineTo(
                points[i - 1].x + (points[i].x - points[i - 1].x) * part,
                points[i - 1].y + (points[i].y - points[i - 1].y) * part,
            )
        }
        return path
    }

    private fun shortened(points: List<Pt>, share: Float): Path {
        val total = GeometryScorer.pathLength(points)
        var left = total * share
        val shown = mutableListOf(points.first())
        for (i in 1 until points.size) {
            val step = GeometryScorer.pathLength(points.subList(i - 1, i + 1))
            if (step >= left) {
                val part = if (step > 0f) left / step else 0f
                shown += Pt(
                    points[i - 1].x + (points[i].x - points[i - 1].x) * part,
                    points[i - 1].y + (points[i].y - points[i - 1].y) * part,
                )
                break
            }
            left -= step
            shown += points[i]
        }
        return Path().apply { addLine(shown) }
    }

    private fun Path.addLine(points: List<Pt>) {
        val first = points.firstOrNull() ?: return
        moveTo(first.x, first.y)
        if (points.all { it == first }) lineTo(first.x + DOT_LENGTH, first.y)
        else for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    }
}
