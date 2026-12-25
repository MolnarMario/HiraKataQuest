package com.hive.hiragana.presentation.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView

/** A light confirming tap: writing was submitted, or an answer was right. */
internal fun View.confirmHaptic() = haptic(correct = true)

/** The "that wasn't it" buzz for a wrong answer. */
internal fun View.rejectHaptic() = haptic(correct = false)

/** Follows the phone's own touch-feedback setting and needs no permission. */
private fun View.haptic(correct: Boolean) {
    // CONFIRM and REJECT arrived in API 30.
    performHapticFeedback(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (correct) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        },
    )
}

/**
 * Reads the verdict ("Correct!", "Not quite", or its streak line) to a screen
 * reader once, when the answer is revealed. Compose doesn't announce a live
 * region that has only just appeared, and the verdict is always new on screen.
 */
@Composable
internal fun AnnounceVerdict(message: String) {
    val view = LocalView.current
    LaunchedEffect(Unit) { view.announceForAccessibility(message) }
}
