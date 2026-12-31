package com.hive.hiragana.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.presentation.components.AutoShrinkText
import com.hive.hiragana.presentation.components.MatchBoardView
import com.hive.hiragana.presentation.components.MatchTextKind
import com.hive.hiragana.presentation.components.StudyProgressBar
import com.hive.hiragana.presentation.components.fontScaleFraction
import com.hive.hiragana.presentation.components.toNonScalingSp
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.correctColor
import com.hive.hiragana.presentation.viewmodels.MatchQuiz
import com.hive.hiragana.presentation.viewmodels.QuizState
import com.hive.hiragana.presentation.viewmodels.ReadingDirection
import com.hive.hiragana.presentation.viewmodels.WordQuizItem

/** What a round asks for, e.g. "Match each kana to its reading". */
internal fun matchInstruction(words: Boolean, reverse: Boolean, meaning: Boolean): String {
    val kana = if (words) "word" else "kana"
    val prompt = if (reverse) "reading" else kana
    val answer = if (meaning) "meaning" else if (reverse) kana else "reading"
    return "Match each $prompt to its $answer"
}

/**
 * The READING quiz's running screen with the Match answer type. The
 * ViewModel owns the board, its waiting times and the way to the summary.
 */
@Composable
internal fun MatchQuizRunning(
    quiz: QuizState,
    onTap: (MatchSide, Int) -> Unit,
    onClose: () -> Unit,
) {
    val match = quiz.match ?: return
    var showExitConfirm by rememberSaveable { mutableStateOf(false) }
    // Wins over PracticeScreen's Back, which would close the quiz unasked.
    BackHandler { showExitConfirm = true }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = { showExitConfirm = true }) { Text("Exit") }
            // Shrinks at large fonts, so the clock beside it is never cut off.
            AutoShrinkText(
                text = "Match ${match.matchedPairs}/${match.totalPairs}",
                style = MaterialTheme.typography.titleMedium,
                minFontSize = 10.dp.toNonScalingSp(),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            QuizTimerChip(quiz)
        }
        StudyProgressBar(number = match.matchedPairs, total = match.totalPairs)

        MatchPanel(
            match = match,
            words = quiz.items.first() is WordQuizItem,
            reverse = quiz.readingDirection == ReadingDirection.ROMAJI_TO_KANA,
            onTap = onTap,
        )
    }

    if (showExitConfirm) {
        ExitReadingQuizDialog(onDismiss = { showExitConfirm = false }, onExit = onClose)
    }
}

/**
 * The line that says what to do and how the latest try went, over the board.
 * Shared by the quiz and flashcard practice, which marks a miss in its own
 * [missColor] instead of the error red.
 */
@Composable
internal fun ColumnScope.MatchPanel(
    match: MatchQuiz,
    words: Boolean,
    reverse: Boolean,
    onTap: (MatchSide, Int) -> Unit,
    missColor: Color? = null,
) {
    val instruction = matchInstruction(words, reverse, match.round.meaning)
    // A later round changes what to do without a tap, so it is read out.
    val view = LocalView.current
    val round = "${match.runId}-${match.roundIndex}"
    var saidRound by rememberSaveable { mutableStateOf(round) }
    LaunchedEffect(round) {
        if (saidRound != round) {
            saidRound = round
            view.announceForAccessibility(instruction)
        }
    }

    // Always the same height, so the board never moves.
    val feedback = match.feedback
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp * fontScaleFraction())
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        AutoShrinkText(
            text = feedback?.text ?: instruction,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            color = when {
                feedback == null -> MaterialTheme.colorScheme.onBackground
                feedback.kana != null -> correctColor(LocalKanaColors.current.isDark)
                else -> missColor ?: MaterialTheme.colorScheme.error
            },
        )
    }
    MatchBoardView(
        board = match.board,
        leftKind = if (reverse) MatchTextKind.READING else MatchTextKind.KANA,
        rightKind = when {
            match.round.meaning -> MatchTextKind.MEANING
            reverse -> MatchTextKind.KANA
            else -> MatchTextKind.READING
        },
        onTap = onTap,
        round = round,
        missColor = missColor,
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
    )
}
