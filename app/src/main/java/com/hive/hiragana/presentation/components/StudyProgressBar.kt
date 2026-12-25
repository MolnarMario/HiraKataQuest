package com.hive.hiragana.presentation.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * How much of its screen's padding a [StudyProgressBar] replaces. Each caller
 * gives up exactly this much padding, so adding the bar moved nothing.
 */
val StudyProgressBarHeight = 4.dp

/**
 * The thin bar under the header of the flashcards and both quizzes, showing
 * item [number] of [total]. Gray, because solid red marks the main action.
 * Silent to screen readers: the header beside it already says "3/5".
 */
@Composable
fun StudyProgressBar(number: Int, total: Int, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { if (total > 0) number / total.toFloat() else 0f },
        modifier = modifier
            .fillMaxWidth()
            .height(StudyProgressBarHeight)
            .clearAndSetSemantics {},
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        strokeCap = StrokeCap.Butt,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}
