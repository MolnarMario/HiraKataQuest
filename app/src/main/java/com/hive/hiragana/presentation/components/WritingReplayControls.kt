package com.hive.hiragana.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hive.hiragana.presentation.theme.LocalKanaColors

/** Plays the submitted writing back over the correct strokes. */
@Composable
internal fun ReplayButton(
    onClick: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = "Replay my writing" },
        contentPadding = contentPadding,
    ) {
        AutoShrinkText(text = "Replay")
    }
}

/** What the replay's colors mean. The red line is drawn thinner, so its sample is too. */
@Composable
internal fun ReplayLegend(modifier: Modifier = Modifier) {
    val paper = LocalKanaColors.current
    val entries = listOf(
        Triple("Correct", MaterialTheme.colorScheme.primary, 3.dp),
        Triple("Yours", paper.defaultInk, 7.dp),
        Triple("Drifted", paper.drift, 7.dp),
    )
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val style = MaterialTheme.typography.labelLarge
        val scale = rememberUniformTextScale(
            labels = entries.map { it.first },
            style = style,
            availableWidth = maxWidth,
            reservedPerItem = 42.dp,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            entries.forEach { (label, color, thickness) ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 20.dp, height = thickness).background(color, CircleShape))
                    Text(
                        text = label,
                        style = style.copy(fontSize = style.fontSize * scale),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
