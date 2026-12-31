package com.hive.hiragana.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hive.hiragana.domain.matching.MatchBoard
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.matching.MatchTile
import com.hive.hiragana.domain.matching.MatchTileState
import com.hive.hiragana.domain.model.KanaUnits
import com.hive.hiragana.drawing.canvas.ONE_LINE_MAX
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.correctColor
import kotlin.math.floor

/** What a column of the matching board holds; it decides font and size. */
enum class MatchTextKind { KANA, READING, MEANING }

private val TileGap = 10.dp
private val MinTileHeight = 48.dp
private val MaxTileHeight = 80.dp
private val TileShape = RoundedCornerShape(14.dp)
private val MarkSize = 16.dp

private const val FadeMillis = 250

// A matched pair shows its check first, then is gone when the first refill can
// come (600ms after the match).
private const val MatchedHoldMillis = 350

internal fun matchTileTag(side: MatchSide, slot: Int) = "match-${side.name.lowercase()}-$slot"

/**
 * Draws one round of the matching board in the space it is given and reports
 * taps as (side, slot). It keeps no game state and starts no timers.
 *
 * [round] must change with every new round, so the new tiles all fade in.
 * [missColor] replaces the theme's error colors on a wrong pair.
 */
@Composable
fun MatchBoardView(
    board: MatchBoard,
    leftKind: MatchTextKind,
    rightKind: MatchTextKind,
    onTap: (MatchSide, Int) -> Unit,
    modifier: Modifier = Modifier,
    round: Any = Unit,
    missColor: Color? = null,
) {
    BoxWithConstraints(modifier) {
        val slots = maxOf(board.right.size, board.left.size, 1)
        val tileHeight = ((maxHeight - TileGap * (slots - 1)) / slots)
            .coerceIn(MinTileHeight, MaxTileHeight)
            // Whole pixels, or rounding up pushes the last tile past the edge.
            .let { with(LocalDensity.current) { floor(it.toPx()).toDp() } }
        key(round) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight),
                horizontalArrangement = Arrangement.spacedBy(TileGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (side in MatchSide.entries) {
                    Column(
                        // Screen readers go through one column, then the other.
                        modifier = Modifier.weight(1f).semantics { isTraversalGroup = true },
                        verticalArrangement = Arrangement.spacedBy(TileGap),
                    ) {
                        board.tiles(side).forEachIndexed { slot, tile ->
                            val slotModifier = Modifier
                                .testTag(matchTileTag(side, slot))
                                .fillMaxWidth()
                                .height(tileHeight)
                            if (tile.state == MatchTileState.EMPTY) {
                                Spacer(slotModifier)
                            } else {
                                MatchTileView(
                                    tile = tile,
                                    kind = if (side == MatchSide.LEFT) leftKind else rightKind,
                                    missColor = missColor,
                                    onClick = { onTap(side, slot) },
                                    modifier = slotModifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchTileView(
    tile: MatchTile,
    kind: MatchTextKind,
    missColor: Color?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val matched = tile.state == MatchTileState.MATCHED
    val wrong = tile.state == MatchTileState.WRONG
    val selected = tile.state == MatchTileState.SELECTED

    // Keyed on the tile, so a newcomer starts invisible in the very first frame.
    val fade = remember(tile.id) { Animatable(0f) }
    LaunchedEffect(tile.id, matched) {
        when {
            // Animations are off: no fades, and a matched pair keeps its check
            // until the refill takes it away.
            coroutineContext[MotionDurationScale]?.scaleFactor == 0f -> fade.snapTo(1f)
            matched -> {
                fade.snapTo(1f)
                fade.animateTo(0f, tween(FadeMillis, delayMillis = MatchedHoldMillis))
            }
            else -> fade.animateTo(1f, tween(FadeMillis))
        }
    }

    val scheme = MaterialTheme.colorScheme
    val green = correctColor(LocalKanaColors.current.isDark)
    val container: Color
    val content: Color
    val border: BorderStroke
    when (tile.state) {
        MatchTileState.SELECTED -> {
            container = scheme.secondaryContainer
            content = scheme.onSecondaryContainer
            border = BorderStroke(2.5.dp, scheme.primary)
        }
        MatchTileState.MATCHED -> {
            container = green.copy(alpha = 0.16f).compositeOver(scheme.background)
            content = green
            border = BorderStroke(1.dp, green)
        }
        MatchTileState.WRONG -> {
            container = missColor?.copy(alpha = 0.16f)?.compositeOver(scheme.background) ?: scheme.errorContainer
            content = missColor ?: scheme.onErrorContainer
            border = BorderStroke(1.dp, missColor ?: scheme.error)
        }
        else -> {
            container = scheme.background
            content = scheme.onBackground
            border = BorderStroke(1.dp, scheme.outline)
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer { alpha = fade.value }
            .clip(TileShape)
            .background(container)
            .border(border, TileShape)
            .clickable(enabled = !matched && !wrong, role = Role.Button, onClick = onClick)
            .semantics {
                when {
                    matched -> stateDescription = "matched"
                    wrong -> stateDescription = "wrong"
                    else -> this.selected = selected
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AutoShrinkText(
            text = remember(tile.text, kind) { tileText(tile.text, kind) },
            // Room for the mark on both sides, always, so the text never moves.
            modifier = Modifier.padding(horizontal = MarkSize + 6.dp, vertical = 3.dp),
            style = tileStyle(kind).let { if (selected) it.copy(fontWeight = FontWeight.Bold) else it },
            // As low as it takes: a whole answer beats a truncated one.
            minFontSize = 6.sp,
            color = content,
            textAlign = TextAlign.Center,
            // Short kana words stay on one line, like everywhere in the app.
            maxLines = if (kind == MatchTextKind.KANA && KanaUnits.split(tile.text).size <= ONE_LINE_MAX) 1 else 2,
            // The smallest tile is lower than a full-size line of kana.
            fitHeight = true,
        )
        if (matched || wrong) {
            Icon(
                imageVector = if (matched) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                tint = content,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(MarkSize),
            )
        }
    }
}

/** Kana are marked Japanese, so a screen reader picks the right voice. */
private fun tileText(text: String, kind: MatchTextKind): AnnotatedString =
    if (kind == MatchTextKind.KANA) AnnotatedString(text, SpanStyle(localeList = LocaleList("ja")))
    else AnnotatedString(text)

@Composable
private fun tileStyle(kind: MatchTextKind): TextStyle = when (kind) {
    // Sized like a picture: the same on every font scale.
    MatchTextKind.KANA -> MaterialTheme.typography.titleLarge.copy(
        fontFamily = PrintFontFamily,
        fontSize = 30.dp.toNonScalingSp(),
        lineHeight = 36.dp.toNonScalingSp(),
    )
    MatchTextKind.READING -> MaterialTheme.typography.titleLarge
    MatchTextKind.MEANING -> MaterialTheme.typography.titleMedium
}
