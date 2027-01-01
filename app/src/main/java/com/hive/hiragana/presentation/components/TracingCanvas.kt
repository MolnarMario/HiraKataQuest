package com.hive.hiragana.presentation.components

import androidx.compose.ui.platform.testTag
import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hive.hiragana.domain.model.CharacterForm
import com.hive.hiragana.domain.model.PracticeLayout
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.drawing.canvas.BrushEffect
import com.hive.hiragana.drawing.canvas.CanvasState
import com.hive.hiragana.drawing.canvas.SheetGrid
import com.hive.hiragana.drawing.canvas.drawGhostCharacter
import com.hive.hiragana.drawing.canvas.drawGhostStrokes
import com.hive.hiragana.drawing.canvas.drawPracticeGrid
import com.hive.hiragana.drawing.canvas.ghostFitScale
import com.hive.hiragana.drawing.canvas.nearestCellIndex
import com.hive.hiragana.drawing.canvas.planSheetGrid
import com.hive.hiragana.drawing.replay.ReplayRenderer
import com.hive.hiragana.drawing.replay.ReplayState
import com.hive.hiragana.drawing.stroke.StrokeCapture
import com.hive.hiragana.presentation.theme.LocalKanaColors

/** KanjiVG viewBox the character stroke paths live in (all deck glyphs use 109). */
private const val KANJIVG_VIEWBOX = 109f

/** Gap between adjacent word cells within one copy of the glyph row. */
private val CellGap = 10.dp

/** [CellGap] on a repetition sheet of long words, so a copy's wrapped lines stay together. */
private val TightCellGap = 6.dp

/** Gap between repetition slots — wider than [CellGap] so each copy of a word reads as a group. */
private val SlotGap = 18.dp

/** Gap between the writing squares and the notes below them. */
private val NotesGap = 10.dp

/** Where the writing squares sit on the canvas, in px. */
private data class PlacedSheet(
    val cellCount: Int,
    val slotGap: Float,
    val grid: SheetGrid,
    val left: Float,
    val top: Float,
) {
    private val cellGap = grid.cellGap

    /** Cells on one line of a copy. */
    val across = minOf(grid.cellsPerLine, cellCount)
    val slotWidth = grid.side * across + cellGap * (across - 1)
    val slotHeight = grid.side * grid.lines + cellGap * (grid.lines - 1)
    val bottom = top + slotHeight * grid.rows + slotGap * (grid.rows - 1)
    val cells = List(grid.copies * cellCount) { i ->
        val copy = i / cellCount
        val index = i % cellCount
        val x = left + (copy % grid.cols) * (slotWidth + slotGap) + (index % across) * (grid.side + cellGap)
        val y = top + (copy / grid.cols) * (slotHeight + slotGap) + (index / across) * (grid.side + cellGap)
        Rect(Offset(x, y), Size(grid.side, grid.side))
    }
}

private fun Density.placeSheet(
    size: Size,
    layout: PracticeLayout,
    glyphCount: Int,
    headerHeight: Dp,
    notesMinHeight: Dp,
    scoredReserve: Dp,
): PlacedSheet {
    val cellCount = glyphCount.coerceAtLeast(1)
    val margin = 16.dp.toPx()
    val cellGap = if (cellCount > 1) CellGap.toPx() else 0f
    val slotGap = SlotGap.toPx()
    val grid = planSheetGrid(
        layout = layout,
        cellCount = cellCount,
        availWidth = size.width - margin,
        availHeight = (size.height - margin - notesMinHeight.toPx()).coerceAtLeast(1f),
        singleHeight = (size.height - margin - notesMinHeight.toPx() - scoredReserve.toPx()).coerceAtLeast(1f),
        cellGap = cellGap,
        tightCellGap = minOf(cellGap, TightCellGap.toPx()),
        slotGap = slotGap,
        cellFloor = 40.dp.toPx(),
    )
    val across = minOf(grid.cellsPerLine, cellCount)
    val slotContentWidth = grid.side * across + grid.cellGap * (across - 1)
    val gridWidth = slotContentWidth * grid.cols + slotGap * (grid.cols - 1)
    val gridHeight = (grid.side * grid.lines + grid.cellGap * (grid.lines - 1)) * grid.rows + slotGap * (grid.rows - 1)
    return PlacedSheet(
        cellCount = cellCount,
        slotGap = slotGap,
        grid = grid,
        left = (size.width - gridWidth) / 2f,
        // With a score strip above, the grid anchors right below it (the
        // strip's centering provides the symmetric gap) and ALL leftover
        // height goes below it — to a word's notes, or as the bottom margin.
        // Without a strip, the grid centres.
        top = if (headerHeight > 0.dp) 0f else (size.height - gridHeight) / 2f,
    )
}

/**
 * The main drawing surface. Renders, in order:
 *   1. one 2x2 practice grid per glyph (a single square for a lone
 *      character; a row of smaller cells for a whole word, wrapped onto
 *      several rows when it is long) — XL ([PracticeLayout.SINGLE]) draws
 *      exactly one copy; the L/M/S repetition sizes come from
 *      [planSheetGrid], where each step down has visibly smaller cells AND
 *      strictly more copies,
 *      filling the sheet with complete rows — so the learner can trace the
 *      same character/word several times on one sheet with no dead corner
 *   2. the light-grey ghost glyph centred in each cell
 *   3. the user's completed strokes
 *   4. the stroke currently being drawn
 * (or, instead of 3 and 4, the [replay] of a submitted sheet)
 *
 * Each stroke is confined to the guide cell it starts in: a stroke that
 * begins outside every cell is rejected, and one that begins inside a cell
 * is clipped to that cell's edges, so ink can never cross into a neighbouring
 * character's box or into the paper margins.
 *
 * Input arrives as raw [android.view.MotionEvent]s via pointerInteropFilter
 * so stylus pressure and batched historical samples are captured.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TracingCanvas(
    canvasState: CanvasState,
    characters: List<String>,
    modifier: Modifier = Modifier,
    inputEnabled: Boolean = true,
    showGrid: Boolean = true,
    showGhost: Boolean = true,
    layout: PracticeLayout = PracticeLayout.SINGLE,
    inkColor: Color = LocalKanaColors.current.defaultInk,
    // The artistic brush effect the user's ink is rendered with (uniform brush,
    // calligraphy, fountain pen, marker). Purely visual — baked into new strokes
    // at input time and applied as the fill alpha at draw time; never touches the
    // raw points the scorer reads.
    brushEffect: BrushEffect = BrushEffect.BRUSH,
    // Which form the traced ghost shows. PRINTED (default) draws the system-font
    // glyph; HANDWRITTEN draws [glyphStrokes] as a grey brush (the same strokes
    // the demo and scorer use). Falls back to the font ghost for any cell whose
    // [glyphStrokes] entry is empty.
    characterForm: CharacterForm = CharacterForm.PRINTED,
    // Per-cell KanjiVG stroke paths (viewBox space), aligned with [characters];
    // only consulted in HANDWRITTEN mode. Empty (the default) keeps the font ghost.
    glyphStrokes: List<List<String>> = emptyList(),
    // Reserved feedback strip INSIDE the paper card, above the writing area
    // (the score/chips land here on Submit). Its height is CONSTANT for the
    // sheet whether or not [header] draws anything: ink is stored in canvas
    // pixels, so a strip that only appeared on Submit would move the grid
    // out from under the already-drawn strokes.
    headerHeight: Dp = 0.dp,
    header: (@Composable BoxScope.() -> Unit)? = null,
    // Text shown in the free paper BELOW the writing squares (a word's
    // coaching after Submit). It gets exactly the space the squares leave, so
    // it can't cover them. [notesMinHeight] is kept free from the start, by
    // shrinking the squares if needed, for the same reason the strips have a
    // constant height: nothing may move once there is ink.
    notesMinHeight: Dp = 0.dp,
    notes: (@Composable () -> Unit)? = null,
    // On an L/M/S sheet: the height the XL sheet gives up to its feedback
    // strips, so the three sizes are planned against the real XL squares.
    scoredReserve: Dp = 0.dp,
    // Reserved strip BELOW the writing area (the "Looks different in print"
    // chip / the word-average pill). Same constant-height rule as [header]:
    // the writing square sizes itself around both strips, so footer content
    // can never overlap the square's border.
    footerHeight: Dp = 0.dp,
    footer: (@Composable BoxScope.() -> Unit)? = null,
    // "Replay my writing" on a submitted sheet. Once started it is drawn in
    // place of the ink, and its legend in place of [footer].
    replay: ReplayState? = null,
) {
    val strokeCapture = remember(canvasState) { StrokeCapture(canvasState) }
    // CanvasState outlives this canvas across an Activity recreation. A
    // finger that was down when the old window went away never sends its
    // ACTION_UP, so commit what it drew instead of leaving a stroke open.
    DisposableEffect(canvasState) {
        onDispose { canvasState.finishStroke() }
    }
    // The canvas ("paper") palette for the active appearance (light or dark).
    val kanaColors = LocalKanaColors.current
    // Keyed on the theme's ghost color so a light/dark flip rebuilds the
    // cached paint (an unkeyed remember would keep the old theme's grey).
    val ghostPaint = remember(kanaColors.ghost) {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            color = kanaColors.ghost.toArgb()
        }
    }
    // Parse the handwritten-ghost stroke paths once per glyph set (not per draw
    // frame). Unparseable strokes drop out; an empty inner list falls back to
    // the font ghost for that cell.
    val ghostStrokePaths: List<List<Path>> = remember(glyphStrokes) {
        glyphStrokes.map { cellStrokes ->
            cellStrokes.mapNotNull { d ->
                runCatching { PathParser().parsePathString(d).toPath() }.getOrNull()
            }
        }
    }

    val playing = replay?.replay
    val replayRenderer = remember(playing) { playing?.let(::ReplayRenderer) }
    val replayRed = MaterialTheme.colorScheme.primary
    val view = LocalView.current
    LaunchedEffect(replay, replay?.run) {
        replay?.play()?.let { view.announceForAccessibility(it.announcement) }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = kanaColors.paper,
        shadowElevation = 2.dp,
        // In dark mode the elevation shadow is invisible, so a hairline edge
        // keeps the sheet reading as a card against the dark background.
        border = if (kanaColors.isDark) BorderStroke(1.dp, kanaColors.gridGuide) else null,
    ) {
        val rejectStroke = remember(canvasState) { booleanArrayOf(false) }
        val touchSlopPx = with(LocalDensity.current) { 6.dp.toPx() }

        Column(modifier = Modifier.fillMaxSize()) {
        if (headerHeight > 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight)
                    .padding(horizontal = 12.dp),
                // Centered with NO fixed vertical padding: the strip's slack
                // splits evenly above and below the score card, and the
                // writing square starts at the strip's bottom edge — so the
                // card sits at the SAME distance from the paper's top as
                // from the square's border (user requirement).
                contentAlignment = Alignment.Center,
            ) {
                header?.invoke(this)
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
        val density = LocalDensity.current
        val sheet = remember(density, constraints, layout, characters.size, headerHeight, notesMinHeight, scoredReserve) {
            with(density) {
                val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                placeSheet(size, layout, characters.size, headerHeight, notesMinHeight, scoredReserve)
            }
        }
        val inkBounds = sheet.cells
        val frames = remember(sheet) {
            if (sheet.grid.copies == 1) inkBounds.map { CellRect(it.left, it.top, it.width) } else emptyList()
        }
        val width = remember(characters, ghostPaint, sheet) {
            val side = sheet.grid.side
            val fit = characters.filter { it.isNotEmpty() }.minOfOrNull { ghostFitScale(ghostPaint, it, side) } ?: 1f
            (side * fit * BrushWidthFraction).coerceAtLeast(1f)
        }
        SideEffect {
            canvasState.lastCell = frames.singleOrNull()
            canvasState.kanaCellRects = frames
            canvasState.brushBaseWidthPx = width
            canvasState.brushEffect = brushEffect
            canvasState.fitToSheet(inkBounds)
        }

        // Separate display list so moving the pen never repaints static guides.
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            inkBounds.forEachIndexed { i, cell ->
                val index = i % sheet.cellCount
                if (showGrid) drawPracticeGrid(cell, kanaColors.gridBorder, kanaColors.gridGuide)
                if (showGhost) {
                    val strokes = ghostStrokePaths.getOrNull(index)
                    if (characterForm == CharacterForm.HANDWRITTEN && !strokes.isNullOrEmpty()) {
                        drawGhostStrokes(strokes, cell, KANJIVG_VIEWBOX, kanaColors.ghost)
                    } else {
                        characters.getOrNull(index)?.let { drawGhostCharacter(it, cell, ghostPaint) }
                    }
                }
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .testTag("writing-area")
                .pointerInteropFilter { event ->
                    if (!inputEnabled) return@pointerInteropFilter true
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            val start = Offset(event.x, event.y)
                            val inside = inkBounds.isEmpty() ||
                                inkBounds.any { it.inflate(touchSlopPx).contains(start) }
                            rejectStroke[0] = !inside
                            if (inside) strokeCapture.onMotionEvent(event) else true
                        }
                        else ->
                            if (rejectStroke[0]) true else strokeCapture.onMotionEvent(event)
                    }
                },
        ) {
            fun drawInk(path: Path, x: Float, y: Float) {
                val cell = inkBounds.getOrNull(nearestCellIndex(x, y, inkBounds)) ?: return
                clipRect(cell.left, cell.top, cell.right, cell.bottom) {
                    drawPath(path, inkColor, alpha = brushEffect.spec.alpha)
                }
            }
            if (replayRenderer != null) {
                with(replayRenderer) {
                    draw(replay!!.elapsedMillis, inkBounds, kanaColors.defaultInk, kanaColors.drift, replayRed)
                }
                return@Canvas
            }
            canvasState.completedPaths.forEachIndexed { i, path ->
                canvasState.currentSession.strokes[i].points.firstOrNull()?.let { drawInk(path, it.x, it.y) }
            }
            canvasState.activePath?.let { path ->
                canvasState.activeStrokeStart?.let { drawInk(path, it.x, it.y) }
            }
        }
        if (notes != null) {
            val sheetBottom = with(density) { sheet.bottom.toDp() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = sheetBottom + NotesGap),
            ) {
                notes()
            }
        }
        }
        if (footerHeight > 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(footerHeight)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (playing != null) ReplayLegend() else footer?.invoke(this)
            }
        }
        }
    }
}
