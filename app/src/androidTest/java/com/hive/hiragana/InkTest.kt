package com.hive.hiragana

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.hive.hiragana.drawing.canvas.CanvasState
import com.hive.hiragana.drawing.stroke.StrokePoint
import com.hive.hiragana.presentation.components.TracingCanvas
import com.hive.hiragana.presentation.theme.HiraganaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class InkTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun stylusAndFingerCannotAlterGradedInkAndResumeOnRetry() {
        val state = CanvasState()
        val writing = mutableStateOf(true)
        ui.setContent {
            HiraganaTheme {
                TracingCanvas(state, listOf("て"), inputEnabled = writing.value)
            }
        }
        fun draw() {
            ui.onNodeWithTag("writing-area").performTouchInput { swipe(center, center + Offset(50f, 60f)) }
            ui.runOnIdle {
                val window = ui.activity.window.decorView
                val start = SystemClock.uptimeMillis()
                val pen = MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_STYLUS
                }
                val coords = MotionEvent.PointerCoords().apply {
                    x = window.width / 2f
                    y = window.height / 2f
                    pressure = 0.6f
                }
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    coords.x += 10f
                    val event = MotionEvent.obtain(
                        start, start + action, action, 1, arrayOf(pen), arrayOf(coords),
                        0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0,
                    )
                    window.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
        }
        draw()
        ui.runOnIdle {
            assertEquals(2, state.currentSession.strokes.size)
            writing.value = false
        }
        draw()
        ui.runOnIdle {
            assertEquals(2, state.currentSession.strokes.size)
            state.clear()
            writing.value = true
        }
        draw()
        ui.runOnIdle { assertEquals(2, state.currentSession.strokes.size) }
    }

    @Test
    fun frameCoalescingKeepsPressureAndReusesFinalPreview() {
        ui.runOnIdle {
            val state = CanvasState()
            val samples = List(240) { StrokePoint(it.toFloat(), it / 2f, it / 180f, it.toLong()) }
            state.startStroke(samples.first())
            for (p in samples.drop(1)) state.extendStroke(listOf(p))
            val final = state.activePath
            state.finishStroke()
            assertSame(final, state.completedPaths.single())
            assertEquals(samples, state.currentSession.strokes.single().points)
        }
    }
}
