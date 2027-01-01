package com.hive.hiragana.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hive.hiragana.domain.audio.VoiceStatus
import com.hive.hiragana.domain.model.BestResult
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.domain.model.StreakEncouragement
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.presentation.components.AutoShrinkText
import com.hive.hiragana.presentation.components.CustomMnemonicStore
import com.hive.hiragana.presentation.components.MnemonicBadge
import com.hive.hiragana.presentation.components.PrintFontFamily
import com.hive.hiragana.presentation.components.PronunciationButton
import com.hive.hiragana.presentation.components.confirmHaptic
import com.hive.hiragana.presentation.components.fontScaleFraction
import com.hive.hiragana.presentation.components.qualityBand
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.correctColor
import com.hive.hiragana.presentation.viewmodels.QuizKind
import com.hive.hiragana.presentation.viewmodels.QuizState
import com.hive.hiragana.presentation.viewmodels.QuizTimerMode
import com.hive.hiragana.presentation.viewmodels.WordQuizItem
import kotlin.math.roundToInt

/** How the clock did, or null when there was none. Without a timer only a Match quiz has a time. */
internal fun quizTimeLine(quiz: QuizState): String? = when (quiz.timerMode) {
    QuizTimerMode.OFF, QuizTimerMode.STOPWATCH -> quiz.elapsedMillis?.let { "Total time ${formatQuizTime(it)}" }
    QuizTimerMode.COUNTDOWN ->
        if (quiz.timedOut) "Time limit ${formatQuizTime(quiz.timeLimitSeconds * 1000L)}"
        else quiz.timeLeftMillis()?.let { "Finished with ${formatTimeLeft(it)} left" }
}

/** Under a new best time: how much faster it was. Whole seconds only, so it never claims too much. */
internal fun bestGainLine(result: BestResult): String {
    val previous = result.previous ?: return "Your first time for this quiz"
    return when (val seconds = (previous - result.millis) / 1000) {
        0L -> "Less than a second faster than before"
        1L -> "1 second faster than before"
        else -> "$seconds seconds faster than before"
    }
}

/**
 * Under the time of a run that set no new best: the [best] time of its setup,
 * or how to get one. Null for a quiz that can't set one, and while a run that
 * counts is still being saved.
 */
internal fun bestLine(quiz: QuizState, best: Long?): String? = when {
    !quiz.isTimedReading || quiz.bestSetup == null -> null
    quiz.countingMillis != null -> quiz.bestResult?.let { bestTimeLabel(it.best) }
    best != null -> bestTimeLabel(best)
    else -> "Get everything right to set a best time"
}

internal fun bestTimeLabel(millis: Long): String = "Best ${formatQuizTime(millis)}"

/** The reading summary's result line, e.g. "1 correct · 3 wrong · 1 skipped · 2 not reached". */
internal fun readingResultLine(correct: Int, wrong: Int, skipped: Int, notReached: Int = 0): String =
    "$correct correct · $wrong wrong" +
        (if (skipped > 0) " · $skipped skipped" else "") +
        (if (notReached > 0) " · $notReached not reached" else "")

/**
 * The reading summary's retake button: it re-asks skipped items too, so it says
 * so. Items a countdown cut off join them as "unanswered".
 */
internal fun retakeLabel(missed: Int, skipped: Int, notReached: Int = 0): String = when {
    notReached > 0 && missed == 0 -> "Retake unanswered (${skipped + notReached})"
    notReached > 0 -> "Retake missed and unanswered (${missed + skipped + notReached})"
    skipped == 0 -> "Retake missed ($missed)"
    missed == 0 -> "Retake skipped ($skipped)"
    else -> "Retake missed and skipped (${missed + skipped})"
}

@Composable
internal fun QuizSummary(
    quiz: QuizState,
    onQuizAgain: () -> Unit,
    onRetryWrong: () -> Unit,
    onRetryBelowScore: (Int) -> Unit,
    onClose: () -> Unit,
    // The best time of this run's setup, in millis, if it has one.
    bestTime: Long? = null,
    onSpeak: (String) -> Unit = {},
    ttsStatus: VoiceStatus = VoiceStatus.UNAVAILABLE,
    unitCharactersFor: (String) -> List<HiraganaCharacter> = { emptyList() },
    mnemonicsEnabled: Boolean = true,
    mnemonicChoices: Map<String, String> = emptyMap(),
    onChooseMnemonic: (String, String?) -> Unit = { _, _ -> },
    customMnemonics: CustomMnemonicStore = CustomMnemonicStore(),
) {
    // One tap and one announcement when the countdown ends the quiz. Saveable,
    // so a recreated Activity doesn't repeat them.
    val view = LocalView.current
    var timeUpSaid by rememberSaveable(quiz.runId) { mutableStateOf(false) }
    LaunchedEffect(quiz.runId) {
        if (quiz.timedOut && !timeUpSaid) {
            timeUpSaid = true
            view.confirmHaptic()
            view.announceForAccessibility("Time's up")
        }
    }
    val newBest = quiz.bestResult?.takeIf { it.isNew }
    var bestSaid by rememberSaveable(quiz.runId) { mutableStateOf(false) }
    LaunchedEffect(quiz.runId, newBest) {
        if (newBest != null && !bestSaid) {
            bestSaid = true
            view.announceForAccessibility("New best: ${formatQuizTime(newBest.millis)}. ${bestGainLine(newBest)}")
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card {
            var wrongFirst by rememberSaveable { mutableStateOf(true) }
            var lowScoreFirst by rememberSaveable { mutableStateOf(true) }
            var retakeThreshold by rememberSaveable { mutableIntStateOf(80) }
            val reading = quiz.kind == QuizKind.READING
            val answered = quiz.submittedKeys.size
            val scored = quiz.results.values
            val timeLine = quizTimeLine(quiz)
            val notReachedCount = quiz.items.count { quiz.notReached(it.key) }
            LazyColumn(
                modifier = Modifier.padding(horizontal = 24.dp),
                contentPadding = PaddingValues(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = when {
                            quiz.timedOut -> "Time's up"
                            quiz.todaysTen && !quiz.retake -> "Today's 10 complete"
                            else -> "Quiz complete"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
                if (quiz.pending.isNotEmpty()) item { Text("Checking handwriting…") }
                item {
                    Text(
                        text = when {
                            answered == 0 && quiz.timedOut -> "No items answered in time"
                            answered == 0 -> "You skipped every item"
                            // Reading is pass/fail: a result of 100 means correct.
                            reading -> readingResultLine(
                                correct = scored.count { it >= 100 },
                                wrong = scored.count { it < 100 },
                                skipped = quiz.items.size - scored.size - notReachedCount,
                                notReached = notReachedCount,
                            )
                            scored.isNotEmpty() ->
                                "Wrote $answered of ${quiz.items.size} · average ${scored.average().roundToInt()}"
                            else -> "Wrote $answered of ${quiz.items.size}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
                if (newBest != null) item {
                    val green = correctColor(LocalKanaColors.current.isDark)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "New best: ${formatQuizTime(newBest.millis)}",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleMedium,
                            color = green,
                        )
                        Text(
                            text = bestGainLine(newBest),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            color = green,
                        )
                    }
                } else if (timeLine != null) item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = timeLine,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        bestLine(quiz, bestTime)?.let {
                            Text(
                                text = it,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (reading) {
                    // Group the results by outcome so wrong/skipped/correct
                    // aren't scattered through the list. One tap flips the group
                    // order between Wrong→Skipped→Correct and Correct→Skipped→
                    // Wrong. Skipped, and Not reached after a timeout, always
                    // sit in the middle.
                    // Session-local, like the Library's list sort.
                    val correct = quiz.items.filter { quiz.results[it.key] == 100 }
                    val wrong = quiz.items.filter { quiz.results[it.key] == 0 }
                    val (notReached, skipped) = quiz.items
                        .filter { it.key !in quiz.results }
                        .partition { quiz.notReached(it.key) }
                    val unanswered = listOf("Skipped" to skipped, "Not reached" to notReached)
                    val groups = if (wrongFirst) {
                        listOf("Wrong" to wrong) + unanswered + ("Correct" to correct)
                    } else {
                        listOf("Correct" to correct) + unanswered + ("Wrong" to wrong)
                    }
                    // A "needs work first" sort is meaningless with nothing to
                    // review, so a mistake-free set swaps the toggle for a hype
                    // line instead (scaled by how many were gotten right, the
                    // same escalating-tier idea as the live streak lines).
                    if (wrong.isEmpty()) {
                        if (correct.isNotEmpty()) item {
                            val perfectMessage = remember(correct.size) {
                                StreakEncouragement.perfectSetMessage(correct.size)
                            }
                            Text(
                                // An unanswered item means the set wasn't perfect.
                                text = if (skipped.isEmpty() && notReached.isEmpty()) {
                                    perfectMessage
                                } else {
                                    "All answered items correct"
                                },
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.titleMedium,
                                color = correctColor(LocalKanaColors.current.isDark),
                            )
                        }
                    } else {
                        item {
                    TextButton(onClick = { wrongFirst = !wrongFirst }) {
                            Text(if (wrongFirst) "Sorted: needs work first" else "Sorted: correct first") }
                        }
                    }
                    groups.forEach { (label, items) ->
                        if (items.isNotEmpty()) {
                            item {
                                Text(
                                    text = "$label · ${items.size}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = when (label) {
                                        "Correct" -> correctColor(LocalKanaColors.current.isDark)
                                        "Wrong" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            items(items, key = { it.key }) { item ->
                                ReadingSummaryRow(
                                    item = item,
                                    onSpeak = onSpeak,
                                    ttsStatus = ttsStatus,
                                    unitCharacters = unitCharactersFor(item.answer),
                                    mnemonicsEnabled = mnemonicsEnabled,
                                    mnemonicChoices = mnemonicChoices,
                                    onChooseMnemonic = onChooseMnemonic,
                                    customMnemonics = customMnemonics,
                                )
                            }
                        }
                    }
                } else {
                    // Sort the written items by their score so the ones that need
                    // work group together. Unscored items (skipped, or under
                    // ScoringMode.OFF) have no score to rank, so they always sink
                    // to the end regardless of direction. Session-local, like the
                    // reading group order and the Library's list sort.
                    val (scoredItems, unscoredItems) =
                        quiz.items.partition { quiz.results[it.key] != null }
                    val orderedScored = if (lowScoreFirst) {
                        scoredItems.sortedBy { quiz.results[it.key] }
                    } else {
                        scoredItems.sortedByDescending { quiz.results[it.key] }
                    }
                    val orderedItems = orderedScored + unscoredItems
                    if (scoredItems.size > 1) item {
                        TextButton(onClick = { lowScoreFirst = !lowScoreFirst }) {
                            Text(
                                if (lowScoreFirst) {
                                    "Sorted: lowest score first"
                                } else {
                                    "Sorted: highest score first"
                                },
                            )
                        }
                    }
                    items(orderedItems, key = { it.key }) { item ->
                        val score = quiz.results[item.key]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AnswerWithReading(
                                answer = item.answer,
                                reading = item.prompt,
                                answerStyle = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f),
                            )
                            PronunciationButton(
                                glyph = item.answer,
                                status = ttsStatus,
                                onSpeak = onSpeak,
                            )
                            // Writing shows the numeric quality score in the
                            // score card's band color. "Not scored" is an item
                            // done with scoring off; "Skipped" one left blank;
                            // "Not reached" one the countdown cut off.
                            val wasAnswered = item.key in quiz.submittedKeys
                            Text(
                                text = when {
                                    item.key in quiz.incomplete -> "Incomplete"
                                    quiz.notReached(item.key) -> "Not reached"
                                    score == null -> if (wasAnswered) "Not scored" else "Skipped"
                                    else -> score.toString()
                                },
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (score == null) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    qualityBand(score, LocalKanaColors.current.isDark).content
                                },
                            )
                        }
                    }
                }
                // Drill just what wasn't answered correctly (wrong + unanswered).
                // Hidden on a perfect round and for writing quizzes.
                if (reading) {
                    val unansweredCount = quiz.items.count { it.key !in quiz.results }
                    val missedCount = quiz.items.count { quiz.results[it.key] != 100 } - unansweredCount
                    if (missedCount + unansweredCount > 0) item {
                        Button(
                            onClick = onRetryWrong,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = retakeLabel(missedCount, unansweredCount - notReachedCount, notReachedCount),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    // Writing: retake every item that scored below a cutoff the
                    // learner sets here (default 80, stepped elegantly). Only
                    // meaningful once something was actually scored — hidden when
                    // scoring produced no headlines (e.g. ScoringMode.OFF).
                    if (scored.isNotEmpty() || quiz.incomplete.isNotEmpty()) item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val isWordQuiz = quiz.items.firstOrNull() is WordQuizItem
                            val underCount = quiz.items.count { item ->
                                quiz.needsRetake(item.key, retakeThreshold)
                            }
                            Text(
                                text = "Retake the ones that need work",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "Set a target score. You'll re-take every item " +
                                    "scored below it and any incomplete words.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            QuizScoreThresholdStepper(
                                value = retakeThreshold,
                                onValueChange = { retakeThreshold = it },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val noun = when {
                                underCount == 1 && isWordQuiz -> "word"
                                isWordQuiz -> "words"
                                underCount == 1 -> "character"
                                else -> "characters"
                            }
                            Button(
                                onClick = { onRetryBelowScore(retakeThreshold) },
                                enabled = underCount > 0 && quiz.pending.isEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = if (underCount > 0) {
                                        "Retake $underCount $noun"
                                    } else {
                                        "Nothing under $retakeThreshold"
                                    },
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = onQuizAgain,
                        enabled = quiz.pending.isEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Quiz again")
                    }
                }
                item {
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

/**
 * A summary row's answer and its reading: side by side, or the reading under
 * the answer when a long word leaves it no room. It must take the row's
 * leftover width (weight): a long word used to push the speaker and the score
 * out of the row.
 */
@Composable
private fun AnswerWithReading(
    answer: String,
    reading: String,
    answerStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val readingStyle = MaterialTheme.typography.bodyMedium
    val readingColor = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val gap = 12.dp
        val density = LocalDensity.current
        val sideBySide = remember(answer, reading, answerStyle, readingStyle, maxWidth, density) {
            fun width(text: String, style: TextStyle) =
                with(density) { measurer.measure(text, style, softWrap = false).size.width.toDp() }
            width(answer, answerStyle) + gap + width(reading, readingStyle) <= maxWidth
        }
        if (sideBySide) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                Text(text = answer, style = answerStyle)
                Text(text = reading, style = readingStyle, color = readingColor)
            }
        } else {
            Column {
                AutoShrinkText(text = answer, style = answerStyle)
                AutoShrinkText(text = reading, style = readingStyle, color = readingColor)
            }
        }
    }
}

/**
 * One reading-summary row: glyph + reading, then the mnemonic-info icon and the
 * audio button in FIXED-width trailing slots so those icons line up in a
 * vertical column across rows — the mnemonic slot renders nothing for kana
 * without a mnemonic and the audio slot nothing for a silent mark, but the
 * reserved width keeps the alignment either way. The outcome (Correct/Wrong/
 * Skipped) is stated by the section header above, so no variable-width result
 * label is needed on the row.
 */
@Composable
private fun ReadingSummaryRow(
    item: com.hive.hiragana.presentation.viewmodels.QuizItem,
    onSpeak: (String) -> Unit,
    ttsStatus: VoiceStatus,
    unitCharacters: List<HiraganaCharacter>,
    mnemonicsEnabled: Boolean,
    mnemonicChoices: Map<String, String>,
    onChooseMnemonic: (String, String?) -> Unit,
    customMnemonics: CustomMnemonicStore,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnswerWithReading(
            answer = item.answer,
            reading = SpecialKana.readingLabel(item.answer) ?: item.prompt,
            answerStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = PrintFontFamily),
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (mnemonicsEnabled) {
                MnemonicBadge(
                    unitCharacters = unitCharacters,
                    mnemonicChoices = mnemonicChoices,
                    onChoose = onChooseMnemonic,
                    customs = customMnemonics,
                    iconOnly = true,
                )
            }
        }
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            PronunciationButton(
                glyph = item.answer,
                status = ttsStatus,
                onSpeak = onSpeak,
            )
        }
    }
}

/**
 * Score-cutoff editor for the writing summary's "retake the ones that need
 * work" button: a numeric box flanked by −/+ steppers, with the 70 and 90
 * quick picks together on the row below, all centered. Clamps to 1..99 (a whole
 * number under a perfect 100) and snaps the box back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuizScoreThresholdStepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun clamp(n: Int) = n.coerceIn(1, 99)
    var text by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value) {
        if (text.toIntOrNull() != value) text = value.toString()
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalIconButton(
                onClick = { onValueChange(clamp(value - 1)) },
                enabled = value > 1,
            ) {
                Text(text = "−", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedTextField(
                value = text,
                onValueChange = { new ->
                    if (new.length <= 2 && new.all { it.isDigit() }) {
                        val n = new.toIntOrNull()
                        if (n == null) {
                            text = new // allow a transient empty field
                        } else {
                            // Clamp on input so the box always shows the value in
                            // effect, even when the clamp lands on the current one.
                            val clamped = clamp(n)
                            text = clamped.toString()
                            onValueChange(clamped)
                        }
                    }
                },
                modifier = Modifier.width(72.dp * fontScaleFraction()),
                textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )
            FilledTonalIconButton(
                onClick = { onValueChange(clamp(value + 1)) },
                enabled = value < 99,
            ) {
                Text(text = "+", style = MaterialTheme.typography.titleMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(70, 90).forEach { pick ->
                FilterChip(
                    selected = value == pick,
                    onClick = { onValueChange(pick) },
                    label = { Text("$pick") },
                )
            }
        }
    }
}
