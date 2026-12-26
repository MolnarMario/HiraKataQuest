package com.hive.hiragana.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.hive.hiragana.drawing.canvas.ONE_LINE_MAX
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.drawing.canvas.COMPOSITE_BASE_SCALE
import com.hive.hiragana.drawing.animation.PlaybackState
import com.hive.hiragana.drawing.animation.StrokeAnimationEngine
import com.hive.hiragana.presentation.theme.LocalKanaColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Visual size of each control button; kept small so four fit in the 25% guide panel. */
private val ControlButtonSize = 32.dp

/** Most rows a long word's demos wrap onto. */
private const val MAX_DEMO_ROWS = 3

/** Pen-tip dot radius as a fraction of the canvas edge (viewBox-independent). */
private const val PenDotRadiusFraction = 0.05f

/**
 * Ink width as a fraction of the glyph's size: a round-capped brush rather
 * than the old thin centreline, but kept restrained (~0.065) so fine details —
 * hooks, tapers, tight curves — stay legible instead of blobbing together at
 * the character's real size.
 *
 * Shared (not private) so the tracing canvas can width the USER's ink to the
 * same fraction of the traced glyph — the pen stroke then reads as the same %
 * of the character as this demo, at every cell size. Here it is applied in
 * viewBox units inside the scaled draw; the canvas applies it to the cell size.
 */
internal const val BrushWidthFraction = 0.055f

/**
 * How much taller a composite unit's preview box is than a single kana's, so its
 * base kana (scaled to [COMPOSITE_BASE_SCALE] of the box) renders at the same
 * size as a standalone kana beside it. 1 / 0.62 ≈ 1.61.
 */
private const val COMPOSITE_BOX_WEIGHT = 1f / COMPOSITE_BASE_SCALE

/**
 * The speed steps the cycle button walks through, in tap order. All values
 * are inside the engine's 0.25..4 clamp range, so `setSpeed` never rounds
 * them and `speedMultiplier` reads back exactly what was set.
 */
private val SpeedCycle = listOf(0.5f, 1f, 2f)

/**
 * Animated stroke-order demonstration for the guide panel (Phase 2).
 *
 * Shows the character's strokes being written in order with the recorded
 * rhythm: a faint full-character guide underneath, already-finished and
 * in-progress strokes on top in the diagram color, and a pen-tip dot that
 * disappears between strokes — the visible pen lift. A compact controls
 * row (play/pause, speed cycle, auto-repeat) sits under the canvas.
 *
 * Contract points (docs/PHASE2-DESIGN.md §3):
 * - **Fallback**: when [HiraganaCharacter.strokeAnimations] is empty the
 *   composable renders the static [StrokeOrderDiagram] with the same
 *   [modifier] (squared, since the diagram has no controls row and fills
 *   its square exactly as it did in Phase 1).
 * - **Layout**: callers pass a height constraint only; the square lives on
 *   the preview canvas itself, not the component. This keeps the controls
 *   row at its intrinsic width (four [ControlButtonSize] buttons) instead
 *   of crushing trailing buttons to zero width when a short guide panel
 *   yields a square narrower than the row.
 * - **Engine lifecycle**: one [StrokeAnimationEngine] per character,
 *   remembered on [HiraganaCharacter.character]; a character change swaps
 *   in a fresh engine, which cancels the old driver coroutine and — when
 *   [autoPlay] — starts the new demonstration immediately. `run()` and the
 *   auto-play `play()` live in separate [LaunchedEffect]s because `run()`
 *   suspends forever: sequencing them in one effect would never reach
 *   `play()`.
 * - **Input transparency**: nothing here installs a pointer handler except
 *   the control buttons themselves, so tracing on the canvas below is
 *   never blocked while the preview plays.
 *
 * Drawing happens in viewBox space, uniformly scaled to the canvas exactly
 * like [StrokeOrderDiagram] (stroke width divided by the scale so it stays
 * constant in dp), which keeps the animated preview and the static diagram
 * visually interchangeable.
 */
@Composable
fun AnimatedStrokePreview(
    character: HiraganaCharacter,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
) {
    if (character.strokeAnimations.isEmpty()) {
        StrokeOrderDiagram(character = character, modifier = modifier.aspectRatio(1f))
        return
    }

    val engine = remember(character.character) {
        StrokeAnimationEngine(character.strokeAnimations)
    }
    LaunchedEffect(engine) { engine.run() }
    LaunchedEffect(engine) { if (autoPlay) engine.play() }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StrokeCanvas(
            engine = engine,
            character = character,
            modifier = Modifier
                .weight(1f)
                .aspectRatio(1f),
        )
        PlaybackControls(engines = listOf(engine))
    }
}

/**
 * The animated stroke-order demo for a whole WORD: one [StrokeCanvas] per kana
 * reading unit, laid side-by-side, sharing a single [PlaybackControls] row so
 * play/pause, replay, speed, and auto-repeat drive every kana together (the
 * same controls a single character gets, §user request). Units without timed
 * data fall back to the static numbered [StrokeOrderDiagram]. Every kana square
 * is sized to fit the whole word across the strip's width, so a long word shows
 * all its demos at once rather than clipping the trailing kana. A word too long
 * for one line of the writing sheet ([ONE_LINE_MAX]) may wrap here too, onto
 * however many rows give the biggest demos.
 */
@Composable
fun WordStrokePreview(
    characters: List<HiraganaCharacter>,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    // Shown at the start of the controls row; the controls then move to its end
    // and the demos line up with this content's left edge.
    besideControls: (@Composable RowScope.() -> Unit)? = null,
) {
    // One engine per kana that has timed data (null = static-diagram fallback,
    // e.g. the long-vowel mark ー). Keyed on the word so switching words rebuilds.
    val engines = remember(characters.joinToString("|") { it.character }) {
        characters.map { unit ->
            if (unit.strokeAnimations.isNotEmpty()) StrokeAnimationEngine(unit.strokeAnimations) else null
        }
    }
    val active = engines.filterNotNull()
    // key(engine) pins each engine's effects to its identity rather than its
    // position in the loop, so they stay correct even if a future change makes
    // the list length vary within a composition.
    active.forEach { engine ->
        key(engine) {
            LaunchedEffect(engine) { engine.run() }
            LaunchedEffect(engine) { if (autoPlay) engine.play() }
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = if (besideControls != null) Alignment.CenterStart else Alignment.Center,
        ) {
            // Size every kana box to the largest that fits ALL units across the
            // available width (never taller than the strip), so a 3+ kana word
            // shows every demo at once. Sizing off height alone (fillMaxHeight +
            // aspectRatio) made each square as tall as the strip, so a long word
            // overflowed and clipped its trailing kana into a hidden scroll.
            //
            // Composite units (yōon/extended like ぎゃ, ファ) pack a base kana
            // scaled to 0.62 of their box plus a small kana at 0.40 (YOON_BASE /
            // YOON_SMALL in tools/import_kanjivg.py). Rendered in a box the same
            // size as a single kana, the base looks ~62% the size of its
            // neighbours — so ぎゃく's く dwarfs its ぎ. Give composites a taller
            // box (÷0.62) so their base kana renders at single-kana size; the
            // small kana then reads correctly small. Words with no composites are
            // unaffected (every weight is 1).
            val gap = 6.dp
            val n = characters.size
            val weights = characters.map {
                if (it.character.length > 1) COMPOSITE_BOX_WEIGHT else 1f
            }
            // Kana box size with the word on this many rows (largest wins).
            fun unitFor(rows: List<List<Int>>): Dp = minOf(
                (maxHeight - gap * (rows.size - 1)) / rows.sumOf { row -> row.maxOf { weights[it] }.toDouble() }.toFloat(),
                rows.minOf { row ->
                    (maxWidth - gap * (row.size - 1)) / row.sumOf { weights[it].toDouble() }.toFloat()
                },
            )
            val rowOptions = (1..if (n > ONE_LINE_MAX) MAX_DEMO_ROWS else 1).map { count ->
                characters.indices.chunked((n + count - 1) / count)
            }
            val rows = rowOptions.maxBy { unitFor(it) }
            val unit = unitFor(rows).coerceAtLeast(0.dp)
            Column(
                verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
                horizontalAlignment = if (besideControls != null) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                rows.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        row.forEach { index ->
                            val character = characters[index]
                            val engine = engines[index]
                            val box = unit * weights[index]
                            if (engine != null) {
                                StrokeCanvas(
                                    engine = engine,
                                    character = character,
                                    modifier = Modifier.size(box),
                                )
                            } else {
                                StrokeOrderDiagram(
                                    character = character,
                                    modifier = Modifier.size(box),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (besideControls != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                besideControls()
                PlaybackControls(engines = active)
            }
        } else if (active.isNotEmpty()) {
            PlaybackControls(engines = active)
        }
    }
}

/**
 * Draws one glyph's stroke animation: the faint full-character guide, the
 * completed/active strokes on top in the diagram color, and the pen-tip dot
 * (hidden between strokes to show the lift). Pure rendering off [engine]'s
 * snapshot state — no controls, no engine lifecycle; callers own both.
 */
@Composable
private fun StrokeCanvas(
    engine: StrokeAnimationEngine,
    character: HiraganaCharacter,
    modifier: Modifier = Modifier,
) {
    // The static guide geometry never changes for a given character, so it is
    // parsed once per character, not per frame. Unparseable strokes are skipped.
    val guidePaths = remember(character.character) {
        character.strokes.mapNotNull { pathData ->
            runCatching { PathParser().parsePathString(pathData).toPath() }.getOrNull()
        }
    }
    val penColor = MaterialTheme.colorScheme.primary
    val diagramStroke = LocalKanaColors.current.diagramStroke
    // The faint full-character guide the animation draws on top of.
    val guideStrokeColor = diagramStroke.copy(alpha = 0.25f)

    Canvas(modifier = modifier) {
        val scale = size.minDimension / character.viewBox
        // Filled-brush look: a bold, glyph-proportional round-capped ribbon
        // (width in viewBox units, so it scales with the canvas and is applied
        // inside the scaled transform below) instead of a thin constant-dp
        // centreline — reads as a written character, not a wireframe skeleton.
        // A composite (2-code-point) glyph packs its base kana at
        // COMPOSITE_BASE_SCALE of the box, so thin the ribbon to match — else it
        // reads ~1.6× too thick over the shrunken base, chubby next to its
        // single-kana neighbours (whose box is already scaled to compensate).
        val widthScale = if (character.character.length > 1) COMPOSITE_BASE_SCALE else 1f
        val strokeStyle = Stroke(
            width = character.viewBox * BrushWidthFraction * widthScale,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        // Engine outputs are snapshot state: reading them here makes the
        // canvas redraw (not recompose) on every animation frame.
        withTransform({ scale(scale, scale, Offset.Zero) }) {
            guidePaths.forEach { path ->
                drawPath(path = path, color = guideStrokeColor, style = strokeStyle)
            }
            engine.completedPaths.forEach { path ->
                drawPath(path = path, color = diagramStroke, style = strokeStyle)
            }
            engine.activePath?.let { path ->
                drawPath(path = path, color = diagramStroke, style = strokeStyle)
            }
        }

        // Pen tip, hidden while the pen is lifted (penPosition == null) —
        // its disappearing between strokes is what makes lifts visible.
        engine.penPosition?.let { pen ->
            drawCircle(
                color = penColor,
                radius = size.minDimension * PenDotRadiusFraction,
                center = Offset(pen.x * scale, pen.y * scale),
            )
        }
    }
}

/**
 * Compact playback controls: play/pause toggle, speed cycle
 * (0.5× → 1× → 2×), auto-repeat toggle.
 *
 * All handlers are the engine's non-suspend control methods — they only
 * mutate desired state; the engine's single `run()` driver does the actual
 * suspend work. Pause and repeat glyphs are drawn by hand because those
 * icons are not in the bundled core material icon set and pulling in
 * material-icons-extended for two glyphs is not worth the dependency.
 */
@Composable
private fun PlaybackControls(
    engines: List<StrokeAnimationEngine>,
    modifier: Modifier = Modifier,
) {
    // One control row drives every engine together (a word's kana, or the
    // single character). The play/pause button state is aggregated across
    // engines (any-playing) so it stays truthful when kana of unequal
    // duration finish at different times; speed and auto-repeat mirror the
    // first engine (both are settings always applied to all via forEach).
    val primary = engines.firstOrNull() ?: return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val playing = engines.any { it.playbackState == PlaybackState.Playing }

        IconButton(
            onClick = { if (playing) engines.forEach { it.pause() } else engines.forEach { it.play() } },
            modifier = Modifier.size(ControlButtonSize),
        ) {
            if (playing) {
                val glyphColor = LocalContentColor.current
                Canvas(
                    modifier = Modifier.size(14.dp),
                    contentDescription = "Pause",
                ) {
                    drawPauseGlyph(glyphColor)
                }
            } else {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play",
                )
            }
        }

        IconButton(
            onClick = {
                val next = nextSpeed(primary.speedMultiplier)
                engines.forEach { it.setSpeed(next) }
            },
            modifier = Modifier.size(ControlButtonSize),
        ) {
            Text(
                text = speedLabel(primary.speedMultiplier),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }

        // Same on/off look as the panel's grid and guide toggles.
        FilledIconToggleButton(
            checked = primary.autoRepeat,
            onCheckedChange = { on -> engines.forEach { it.setAutoRepeat(on) } },
            colors = quietToggleColors(),
            modifier = Modifier.size(ControlButtonSize),
        ) {
            val glyphColor = LocalContentColor.current
            Canvas(
                modifier = Modifier.size(16.dp),
                contentDescription = if (primary.autoRepeat) "Auto-repeat on" else "Auto-repeat off",
            ) {
                drawRepeatGlyph(glyphColor)
            }
        }
    }
}

/**
 * Next step in [SpeedCycle] after [current]. An unknown value (possible
 * only if some future caller sets a speed outside the cycle) restarts the
 * cycle at its first step rather than throwing.
 */
private fun nextSpeed(current: Float): Float {
    val index = SpeedCycle.indexOf(current)
    return SpeedCycle[(index + 1) % SpeedCycle.size]
}

/** "1×"/"2×" for whole multipliers, "0.5×"-style otherwise. */
private fun speedLabel(multiplier: Float): String =
    if (multiplier % 1f == 0f) "${multiplier.toInt()}×" else "${multiplier}×"

/** Two rounded vertical bars — the classic pause glyph. */
private fun DrawScope.drawPauseGlyph(color: Color) {
    val barWidth = size.width * 0.28f
    val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width * 0.14f, 0f),
        size = Size(barWidth, size.height),
        cornerRadius = corner,
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width * 0.58f, 0f),
        size = Size(barWidth, size.height),
        cornerRadius = corner,
    )
}

/** A near-full circular arc with an arrowhead at its open end — a loop/repeat glyph. */
private fun DrawScope.drawRepeatGlyph(color: Color) {
    val strokeWidth = size.minDimension * 0.12f
    val inset = strokeWidth
    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
    val startAngle = -60f
    val sweepAngle = 285f
    drawArc(
        color = color,
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = false,
        topLeft = Offset(inset, inset),
        size = arcSize,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
    )

    // Arrowhead at the arc's end, pointing clockwise (the sweep direction).
    val endRad = ((startAngle + sweepAngle) * PI / 180.0).toFloat()
    val radius = arcSize.minDimension / 2f
    val tip = center + Offset(cos(endRad), sin(endRad)) * radius
    val tangent = Offset(-sin(endRad), cos(endRad))
    val normal = Offset(cos(endRad), sin(endRad))
    val head = size.minDimension * 0.24f
    val arrow = Path().apply {
        moveTo(tip.x + tangent.x * head, tip.y + tangent.y * head)
        lineTo(tip.x + normal.x * head * 0.55f, tip.y + normal.y * head * 0.55f)
        lineTo(tip.x - normal.x * head * 0.55f, tip.y - normal.y * head * 0.55f)
        close()
    }
    drawPath(path = arrow, color = color)
}
