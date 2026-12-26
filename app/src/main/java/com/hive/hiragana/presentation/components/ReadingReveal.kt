package com.hive.hiragana.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Space between the parts of a reveal line. */
private val PartGap = 8.dp
private val InnerGap = 4.dp

/** Room a ✓/✗ takes beside its part when the meaning is tested too. */
private val MarkWidth = 20.dp

private fun meaningText(meaning: String, marked: Boolean) = if (marked) meaning else "·  $meaning"

/**
 * Whether a revealed answer's reading, speaker and meaning need two lines at
 * [width]. The caller tightens its row spacing then: the reveal regions have a
 * fixed height, and a second full-size line pushed the badges out of it.
 */
@Composable
fun rememberRevealStacks(reading: String, meaning: String?, marked: Boolean, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.headlineSmall
    return remember(reading, meaning, marked, width, density, style) {
        fun textWidth(text: String): Dp =
            with(density) { measurer.measure(text, style, softWrap = false).size.width.toDp() }
        val marks = if (marked) MarkWidth + InnerGap else 0.dp
        val readingPart = marks + textWidth(reading) + InnerGap + PronunciationButtonSize
        val meaningPart = meaning?.let { PartGap + marks + textWidth(meaningText(it, marked)) } ?: 0.dp
        readingPart + meaningPart > width
    }
}

/**
 * A revealed answer: reading · audio · meaning on one line, or — when
 * [stacked], see [rememberRevealStacks] — the meaning under the reading with
 * the speaker beside both, each line shrinking to stay whole. [readingMark] and
 * [meaningMark] are the ✓/✗ shown when both were tested (null when not).
 */
@Composable
fun ReadingReveal(
    reading: String,
    meaning: String?,
    stacked: Boolean,
    modifier: Modifier = Modifier,
    readingMark: (@Composable () -> Unit)? = null,
    meaningMark: (@Composable () -> Unit)? = null,
    speaker: @Composable () -> Unit,
) {
    val typography = MaterialTheme.typography
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (!stacked) {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(InnerGap, Alignment.CenterHorizontally),
        ) {
            readingMark?.invoke()
            Text(text = reading, style = typography.headlineSmall)
            speaker()
            if (meaning != null) {
                meaningMark?.invoke()
                Text(
                    text = meaningText(meaning, marked = meaningMark != null),
                    style = typography.headlineSmall,
                    color = muted,
                    modifier = Modifier.padding(start = if (meaningMark == null) PartGap - InnerGap else 0.dp),
                )
            }
        }
        return
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(InnerGap, Alignment.CenterHorizontally),
    ) {
        Column(
            modifier = Modifier.weight(1f, fill = false),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MarkedLine(readingMark) {
                AutoShrinkText(text = reading, style = typography.titleLarge, textAlign = TextAlign.Center)
            }
            if (meaning != null) {
                MarkedLine(meaningMark) {
                    AutoShrinkText(
                        text = meaning,
                        style = typography.titleMedium,
                        color = muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        speaker()
    }
}

@Composable
private fun MarkedLine(mark: (@Composable () -> Unit)?, text: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(InnerGap),
    ) {
        mark?.invoke()
        text()
    }
}
