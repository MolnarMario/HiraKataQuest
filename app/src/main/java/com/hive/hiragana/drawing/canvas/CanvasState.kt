package com.hive.hiragana.drawing.canvas

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.drawing.stroke.DrawingSession
import com.hive.hiragana.drawing.stroke.StrokePoint
import com.hive.hiragana.drawing.stroke.UserStroke

/**
 * Snapshot-state holder for everything drawn on the tracing canvas.
 *
 * - [activePath]      brush ribbon of the stroke currently being drawn
 * - [completedPaths]  render-ready brush ribbons of all finished strokes
 * - [currentSession]  raw point data ([DrawingSession]) for the character
 *                     currently on the canvas
 *
 * Paths are filled fixed-width brush ribbons (see
 * [StrokeRenderer.buildBrushPath]) with the ink width baked into the
 * geometry, so consumers draw them with a plain fill — no stroke style,
 * no width multiplier.
 *
 * All mutations reassign snapshot state, so any composable reading these
 * properties redraws automatically. Must only be touched from the UI thread.
 */
@Stable
class CanvasState {

    /**
     * Full brush width (px) at neutral pressure and speed, baked into every
     * path built from then on. Plain state (not snapshot) — the canvas
     * assigns it from dp on every draw pass, before input can arrive.
     */
    var brushBaseWidthPx: Float = 48f

    /**
     * The brush effect to render new strokes with (uniform ribbon, calligraphy,
     * etc). Plain state, assigned by the canvas each draw pass like
     * [brushBaseWidthPx]; baked into a stroke's geometry when it is built, so a
     * change only affects strokes drawn afterwards (switching effect clears the
     * sheet, so committed ink never mixes effects).
     */
    var brushEffect: BrushEffect = BrushEffect.BRUSH

    /**
     * The single guide cell (px) when the canvas is showing one character in
     * a 1×1 layout — the reference frame for FIT scoring. Null for word
     * sheets and multi-copy layouts, where "fit to the cell" is ill-defined.
     * Plain state, refreshed by the canvas each draw pass like
     * [brushBaseWidthPx].
     */
    var lastCell: CellRect? = null

    /**
     * Per-kana guide cells (px) for the current single-copy sheet, in glyph
     * order — the reference frames for per-character scoring of a whole word
     * (one cell per [com.hive.hiragana.domain.model.KanaUnits] unit). Empty for
     * multi-copy 2×2/3×3 layouts (where a word can't be meaningfully scored per
     * cell). For a lone character this holds the single cell (same rect as
     * [lastCell]). Plain state, refreshed by the canvas each draw pass.
     */
    var kanaCellRects: List<CellRect> = emptyList()

    var currentSession: DrawingSession by mutableStateOf(DrawingSession())
        private set

    val completedPaths: SnapshotStateList<Path> = mutableStateListOf()

    // Movement invalidates only the ink layer. Build the ribbon on its next
    // draw, coalescing any number of input batches without dropping samples.
    private var revision by mutableIntStateOf(0)
    private var renderedRevision = -1
    private var preview: Path? = null
    val activePath: Path?
        get() {
            val current = revision
            val stroke = activeStroke ?: return null
            if (renderedRevision != current) {
                preview = buildActivePath(stroke)
                renderedRevision = current
            }
            return preview
        }

    private var activeStroke: UserStroke? by mutableStateOf(null)

    /**
     * First sampled point of the in-progress stroke, or null when none is
     * active. Read at draw time (whenever [activePath] is non-null) so the
     * canvas can clamp the live stroke's ink to the guide cell it started in.
     */
    val activeStrokeStart: StrokePoint?
        get() = activeStroke?.points?.firstOrNull()

    /** True when there is anything on the canvas (used to enable buttons). */
    val hasInk by derivedStateOf { completedPaths.isNotEmpty() || activeStroke != null }

    /** True when there is a committed stroke [undoLastStroke] could remove. */
    val canUndo: Boolean
        get() = completedPaths.isNotEmpty()

    fun startStroke(point: StrokePoint) {
        // Defensive: if a stroke was somehow left open, commit it first.
        activeStroke?.let(::commitStroke)

        val stroke = UserStroke(points = mutableListOf(point))
        activeStroke = stroke
        revision++
    }

    fun extendStroke(points: List<StrokePoint>) {
        val stroke = activeStroke ?: return
        if (points.isEmpty()) return
        stroke.points.addAll(points)
        revision++
    }

    fun submittedSession(): DrawingSession {
        finishStroke()
        return currentSession
    }

    fun finishStroke() {
        val stroke = activeStroke ?: return
        commitStroke(stroke)
    }

    fun cancelStroke() {
        activeStroke = null
        preview = null
    }

    fun clear() {
        activeStroke = null
        preview = null
        completedPaths.clear()
        currentSession = DrawingSession()
    }

    /**
     * Removes the most recently committed stroke — both its rendered ribbon
     * and its raw points, so the two lists stay index-aligned (the canvas
     * clips ribbon i to the cell stroke i started in) and a later score sees
     * exactly what is on screen. A stroke still being drawn is untouched:
     * Undo targets finished strokes only.
     */
    fun undoLastStroke() {
        if (completedPaths.isEmpty()) return
        completedPaths.removeAt(completedPaths.lastIndex)
        currentSession.strokes.removeLastOrNull()
    }

    /**
     * The writing cells (canvas px) the stored ink is positioned against: the
     * ones the canvas last reported through [fitToSheet].
     */
    private var sheetCells: List<Rect> = emptyList()

    /**
     * Called by the canvas on every draw pass with its current writing cells,
     * after it has published [brushBaseWidthPx]. Ink is stored in canvas px,
     * so when the cells have moved since the last pass (the canvas was
     * resized: a font-size change, a fold, a multi-window resize, or the
     * Activity coming back after a configuration change) each stroke is
     * mapped from its old cell to the cell with the same index and its
     * ribbon rebuilt at the new brush width. That keeps ink lined up with the
     * grid and the raw points right for scoring.
     *
     * A different cell COUNT means a different sheet (another word, another
     * layout); the ViewModel's clear key is about to wipe it anyway, so the
     * ink is dropped here rather than drawn into the wrong cells for a frame.
     */
    fun fitToSheet(cells: List<Rect>) {
        val old = sheetCells
        sheetCells = cells
        if (old.isEmpty() || old == cells) return
        if (currentSession.strokes.isEmpty() && activeStroke == null) return
        if (old.size != cells.size) {
            clear()
            return
        }
        fun remap(stroke: UserStroke) {
            val start = stroke.points.firstOrNull() ?: return
            val index = nearestCellIndex(start.x, start.y, old)
            if (index < 0) return
            for (i in stroke.points.indices) {
                stroke.points[i] = remapPoint(stroke.points[i], old[index], cells[index])
            }
        }
        currentSession.strokes.forEachIndexed { i, stroke ->
            remap(stroke)
            if (i < completedPaths.size) completedPaths[i] = buildActivePath(stroke)
        }
        activeStroke?.let { stroke ->
            remap(stroke)
            revision++
        }
    }

    private fun buildActivePath(stroke: UserStroke): Path =
        StrokeRenderer.buildBrushPath(
            stroke.points,
            brushBaseWidthPx * brushEffect.spec.widthScale,
            brushEffect.spec.widthProfile,
            brushEffect.spec.cap,
        )

    private fun commitStroke(stroke: UserStroke) {
        currentSession.strokes.add(stroke)
        completedPaths.add(checkNotNull(activePath))
        activeStroke = null
        preview = null
    }
}
