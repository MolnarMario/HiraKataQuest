package com.hive.hiragana.drawing.replay

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.hive.hiragana.domain.model.StrokeDefinition
import com.hive.hiragana.drawing.canvas.CanvasState

/** A frame that took longer (the app was in the background) counts as this much. */
private const val MAX_FRAME_MILLIS = 100f

/**
 * The replay on one submitted sheet. Transient drawing state, so the screen
 * remembers it per sheet and it stays out of the ViewModel: a new sheet or a
 * recreated Activity starts without one. UI thread only.
 */
@Stable
class ReplayState {
    /** What is playing or has finished; null while the sheet shows the normal ink. */
    var replay: WritingReplay? by mutableStateOf(null)
        private set

    /** Time since the replay started, read while drawing. */
    var elapsedMillis by mutableFloatStateOf(0f)
        private set

    /** Goes up with every start, so starting again restarts the clock. */
    var run by mutableIntStateOf(0)
        private set

    /**
     * Replays the submitted ink on [canvasState], from the start if it was
     * already playing. [glyphs] are the kana on the sheet and [correct] their
     * timed strokes. The ink itself is only read.
     */
    fun start(canvasState: CanvasState, glyphs: List<String>, correct: List<List<StrokeDefinition>>) {
        replay = WritingReplay.build(
            ink = canvasState.currentSession.strokes.map { it.points },
            glyphs = glyphs,
            cells = canvasState.kanaCellRects,
            correct = correct,
        ) ?: return
        elapsedMillis = 0f
        run++
    }

    /**
     * Runs the clock to the end and returns the finished replay, or null if
     * none was started. It counts frames itself, so it also plays when the
     * phone's animations are off.
     */
    suspend fun play(): WritingReplay? {
        val current = replay ?: return null
        var last = withFrameNanos { it }
        while (elapsedMillis < current.totalMillis) {
            withFrameNanos { now ->
                elapsedMillis += ((now - last) / 1_000_000f).coerceIn(0f, MAX_FRAME_MILLIS)
                last = now
            }
        }
        return current
    }
}
