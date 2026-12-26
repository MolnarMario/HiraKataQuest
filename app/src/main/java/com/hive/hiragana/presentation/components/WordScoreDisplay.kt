package com.hive.hiragana.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hive.hiragana.domain.scoring.WordUnitScore
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.scoreSpectrumColor

/**
 * Height to reserve above the writing squares for [WordScoreChips]: its two
 * text lines plus padding. It follows the font size, so it is the same before
 * and after Submit.
 */
@Composable
fun rememberWordChipStripHeight(): Dp = with(LocalDensity.current) {
    MaterialTheme.typography.titleMedium.lineHeight.toDp() +
        MaterialTheme.typography.labelMedium.lineHeight.toDp() +
        24.dp
}

/** Paper kept free below a word's squares for [WordCoachingList]: about two lines. */
val WordCoachingMinHeight: Dp = 56.dp

/**
 * One compact chip per kana of a submitted word, in the order of the squares
 * below: the glyph and its score, tinted on the red→green
 * [scoreSpectrumColor] spectrum. A kana that got no score (nothing written in
 * its square) shows "–" on a neutral chip, so the chips keep the order of
 * the squares, which wrap onto more rows for a long word.
 *
 * The chips share the width equally, and their text shrinks to its chip, so
 * even よろしくおねがいします (11 kana) stays on one row at 360dp. What to
 * improve is in [WordCoachingList]; a chip is too narrow for it.
 */
@Composable
fun WordScoreChips(
    glyphs: List<String>,
    scores: List<WordUnitScore>,
    modifier: Modifier = Modifier,
) {
    val darkTint = LocalKanaColors.current.isDark
    val crowded = glyphs.size > 6
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (crowded) 2.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyphs.forEachIndexed { index, glyph ->
            val headline = scores.firstOrNull { it.index == index }?.score?.headline
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(if (crowded) 6.dp else 10.dp),
                color = headline?.let { scoreSpectrumColor(it, darkTint) }
                    ?: MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (crowded) 1.dp else 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AutoShrinkText(
                        text = glyph,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    AutoShrinkText(
                        text = headline?.toString() ?: "–",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/**
 * A submitted word's coaching, one line per kana that has any, e.g.
 * "い: use 2 strokes (you drew 1)". Fills the free paper below the squares and
 * scrolls when a long word needs more; the bottom edge fades while there is
 * more to see.
 */
@Composable
fun WordCoachingList(
    scores: List<WordUnitScore>,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val paper = LocalKanaColors.current.paper
    Column(
        modifier = modifier
            .fillMaxSize()
            .drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    val fade = 20.dp.toPx().coerceAtMost(size.height)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(paper.copy(alpha = 0f), paper),
                            startY = size.height - fade,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, size.height - fade),
                        size = Size(size.width, fade),
                    )
                }
            }
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        scores.filter { it.score.tags.isNotEmpty() }.forEach { unit ->
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(unit.glyph) }
                    append(": ")
                    append(coachingLine(unit.score.tags))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Joins a kana's coaching tags into one line that reads on after "い: ". */
internal fun coachingLine(tags: List<String>): String =
    tags.joinToString(" · ") { tag -> tag.replaceFirstChar { it.lowercase() } }

/** The average line, saying so when some kana had no score to average. */
internal fun wordAverageNote(scoredCount: Int, totalCount: Int): String? =
    if (scoredCount < totalCount) "$scoredCount of $totalCount scored" else null

/**
 * The whole-word average score, shown below the canvas — a pill tinted by the
 * average on the same red→green spectrum as the per-kana chips. Kana without
 * a score aren't in the average, so the pill says how many counted.
 */
@Composable
fun WordAverageCard(
    average: Int,
    scoredCount: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = scoreSpectrumColor(average, LocalKanaColors.current.isDark),
    ) {
        Row(
            // Vertical padding kept slim so the pill sits shorter than the
            // reserved footer strip — the strip centres it, leaving a clear
            // margin between the pill and the paper card's bottom edge.
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Average",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$average",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            wordAverageNote(scoredCount, totalCount)?.let { note ->
                Text(
                    text = "· $note",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
