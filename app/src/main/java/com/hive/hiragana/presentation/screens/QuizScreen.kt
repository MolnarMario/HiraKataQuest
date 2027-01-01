package com.hive.hiragana.presentation.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hive.hiragana.domain.audio.VoiceStatus
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.model.CharacterForm
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.StrokeDefinition
import com.hive.hiragana.domain.model.KanaAnswerMatch
import com.hive.hiragana.domain.model.PracticeLayout
import com.hive.hiragana.domain.model.PracticeSet
import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.domain.model.PrintDivergence
import com.hive.hiragana.domain.model.RomajiMatch
import com.hive.hiragana.domain.model.Script
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.domain.scoring.CharacterScore
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.domain.scoring.WordUnitScore
import com.hive.hiragana.drawing.canvas.BrushEffect
import com.hive.hiragana.drawing.canvas.CanvasState
import com.hive.hiragana.drawing.replay.ReplayState
import com.hive.hiragana.drawing.canvas.ONE_LINE_MAX
import com.hive.hiragana.presentation.components.AnimatedStrokePreview
import com.hive.hiragana.presentation.components.AnnounceVerdict
import com.hive.hiragana.presentation.components.AutoShrinkText
import com.hive.hiragana.presentation.components.ChoiceRow
import com.hive.hiragana.presentation.components.CustomMnemonicStore
import com.hive.hiragana.presentation.components.KanjiBadge
import com.hive.hiragana.presentation.components.MissedChoice
import com.hive.hiragana.presentation.components.MnemonicBadge
import com.hive.hiragana.presentation.components.MnemonicHintButton
import com.hive.hiragana.presentation.components.MultipleChoiceNextButton
import com.hive.hiragana.presentation.components.MultipleChoiceOptionsGrid
import com.hive.hiragana.presentation.components.NumberPill
import com.hive.hiragana.presentation.components.PrintDivergenceBadge
import com.hive.hiragana.presentation.components.PrintFontFamily
import com.hive.hiragana.presentation.components.PronunciationButton
import com.hive.hiragana.presentation.components.ReadingReveal
import com.hive.hiragana.presentation.components.ScoreFeedbackCard
import com.hive.hiragana.presentation.components.SettingsSwitchRow
import com.hive.hiragana.presentation.components.ShortcutRow
import com.hive.hiragana.presentation.components.SpecialKanaBadge
import com.hive.hiragana.presentation.components.SpentOptionRows
import com.hive.hiragana.presentation.components.StudyProgressBar
import com.hive.hiragana.presentation.components.TitledPill
import com.hive.hiragana.presentation.components.ReplayButton
import com.hive.hiragana.presentation.components.TracingCanvas
import com.hive.hiragana.presentation.components.WordAverageCard
import com.hive.hiragana.presentation.components.WordCoachingList
import com.hive.hiragana.presentation.components.WordCoachingMinHeight
import com.hive.hiragana.presentation.components.WordScoreChips
import com.hive.hiragana.presentation.components.WordStrokePreview
import com.hive.hiragana.presentation.components.confirmHaptic
import com.hive.hiragana.presentation.components.fontScaleFraction
import com.hive.hiragana.presentation.components.mainActionColors
import com.hive.hiragana.presentation.components.rejectHaptic
import com.hive.hiragana.presentation.components.rememberRevealStacks
import com.hive.hiragana.presentation.components.rememberWordChipStripHeight
import com.hive.hiragana.presentation.components.toNonScalingSp
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.correctColor
import com.hive.hiragana.presentation.viewmodels.MAX_TIME_LIMIT
import com.hive.hiragana.presentation.viewmodels.MIN_TIME_LIMIT
import com.hive.hiragana.presentation.viewmodels.QuizKind
import com.hive.hiragana.presentation.viewmodels.QuizStage
import com.hive.hiragana.presentation.viewmodels.QuizState
import com.hive.hiragana.presentation.viewmodels.QuizTimerMode
import com.hive.hiragana.presentation.viewmodels.ReadingAnswerStyle
import com.hive.hiragana.presentation.viewmodels.ReadingDirection
import com.hive.hiragana.presentation.viewmodels.WordQuizItem
import com.hive.hiragana.presentation.viewmodels.recallPrompt
import com.hive.hiragana.presentation.viewmodels.stepTimeLimit
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Full-screen "Quiz me!" overlay, launched from the library: the learner
 * writes an item (a single character, or — for a word set — a whole word)
 * from its romaji prompt alone. The ghost tracing guide is off while writing;
 * "Show answer" reveals it on the canvas (plus the kana in the header) for
 * self-checking. The crosshair practice grid is a per-quiz choice (setup
 * switch, changeable mid-quiz).
 *
 * Three stages ([QuizState.stage]): SETUP picks the source (the active-script
 * character scope, or any saved practice set), how many items (5/10/20/All
 * presets, or an exact number), and whether to show the grid; RUNNING is
 * prompt → write → optional reveal → submit (auto-scored), advancing forward
 * with Next (Undo reverts the last stroke; there is no Back to a prior item);
 * SUMMARY lists every item with its score, or
 * "Skipped" if it was never written. Attempts persist as PracticeSource.QUIZ;
 * scheduling is never touched. Words are scored per-kana (the same engine as
 * whole-word practice) and their average is the item's quiz score.
 */
@Composable
fun QuizScreen(
    quiz: QuizState,
    deckSize: Int,
    // Names the source used when no set is picked: the active script's
    // characters in scope ("Hiragana · 46 characters").
    activeScript: Script,
    scopeSize: Int,
    practiceSets: List<PracticeSet>,
    canvasState: CanvasState,
    onSetCount: (Int) -> Unit,
    onToggleGrid: () -> Unit,
    onSelectSource: (Long?) -> Unit,
    onStart: () -> Unit,
    onSubmit: () -> Unit,
    onAdvance: () -> Unit,
    onBack: () -> Unit,
    onQuizAgain: () -> Unit,
    modifier: Modifier = Modifier,
    onRetryWrong: () -> Unit = {},
    onRetryBelowScore: (Int) -> Unit = {},
    onClose: () -> Unit,
    scoringMode: ScoringMode,
    onSetScoringMode: (ScoringMode) -> Unit,
    lastScore: CharacterScore?,
    lastScoredCharacter: String?,
    lastWordScores: List<WordUnitScore>?,
    lastWordAverage: Int?,
    inkColor: Color = LocalKanaColors.current.defaultInk,
    brushEffect: BrushEffect = BrushEffect.BRUSH,
    // Traced-ghost form + a per-glyph stroke lookup for the HANDWRITTEN ghost
    // (the quiz reveals the ghost only after Submit); PRINTED keeps the font.
    characterForm: CharacterForm = CharacterForm.PRINTED,
    glyphStrokesFor: (List<String>) -> List<List<String>> = { emptyList() },
    correctStrokesFor: (List<String>) -> List<List<StrokeDefinition>>? = { null },
    // Reading-quiz callbacks (ignored by writing quizzes).
    onReadingResult: (Boolean) -> Unit = {},
    // A word's reading was wrong and its meaning is still to come.
    onReadingMistake: () -> Unit = {},
    onMatchTap: (MatchSide, Int) -> Unit = { _, _ -> },
    onSetAnswerStyle: (ReadingAnswerStyle) -> Unit = {},
    onSetReadingDirection: (ReadingDirection) -> Unit = {},
    // Candidate answers the reading quiz draws multiple-choice distractors from
    // — the whole quiz source, not just the drawn items, so a short run (or a
    // retake of one missed item) still offers plausible wrong answers. Kana for
    // the reverse direction, readings for the forward one. See
    // PracticeUiState.quizDistractorPool / quizReadingPool.
    distractorPool: List<String> = emptyList(),
    readingPool: List<String> = emptyList(),
    onSetShowHints: (Boolean) -> Unit = {},
    onSetShowStrokeDemo: (Boolean) -> Unit = {},
    onSetTimerMode: (QuizTimerMode) -> Unit = {},
    onSetTimeLimit: (Int) -> Unit = {},
    onSetTestMeaning: (Boolean) -> Unit = {},
    // The best time in millis for the setup on the card, or the one just run.
    bestTime: Long? = null,
    // Deck characters for a kana string's reading units — the reading quiz's
    // reveal card uses it for the "print differs" badge (handwritten strokes).
    unitCharactersFor: (String) -> List<HiraganaCharacter> = { emptyList() },
    // Memory hints: the pre-answer Hint buttons + the reveal chip, plus the
    // learner's promoted alternates and the picker's selection sink.
    mnemonicsEnabled: Boolean = true,
    // Whether the informative "Kanji" button shows on word reveals (opt-in).
    kanjiHintsEnabled: Boolean = false,
    mnemonicChoices: Map<String, String> = emptyMap(),
    onChooseMnemonic: (String, String?) -> Unit = { _, _ -> },
    customMnemonics: CustomMnemonicStore = CustomMnemonicStore(),
    // Pronunciation (device TTS).
    onSpeak: (String) -> Unit = {},
    ttsStatus: VoiceStatus = VoiceStatus.UNAVAILABLE,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        when (quiz.stage) {
            QuizStage.SETUP -> QuizSetup(
                quiz = quiz,
                deckSize = deckSize,
                activeScript = activeScript,
                scopeSize = scopeSize,
                practiceSets = practiceSets,
                onSetCount = onSetCount,
                onToggleGrid = onToggleGrid,
                onSelectSource = onSelectSource,
                onStart = onStart,
                onClose = onClose,
                scoringMode = scoringMode,
                onSetScoringMode = onSetScoringMode,
                onSetAnswerStyle = onSetAnswerStyle,
                onSetReadingDirection = onSetReadingDirection,
                onSetTestMeaning = onSetTestMeaning,
                onSetShowHints = onSetShowHints,
                onSetShowStrokeDemo = onSetShowStrokeDemo,
                onSetTimerMode = onSetTimerMode,
                onSetTimeLimit = onSetTimeLimit,
                bestTime = bestTime,
                mnemonicsEnabled = mnemonicsEnabled,
            )
            QuizStage.RUNNING -> if (quiz.match != null) {
                MatchQuizRunning(quiz = quiz, onTap = onMatchTap, onClose = onClose)
            } else if (quiz.kind == QuizKind.READING) {
                ReadingQuizRunning(
                    quiz = quiz,
                    onReadingResult = onReadingResult,
                    onReadingMistake = onReadingMistake,
                    onAdvance = onAdvance,
                    onBack = onBack,
                    onClose = onClose,
                    distractorPool = distractorPool,
                    readingPool = readingPool,
                    onSpeak = onSpeak,
                    ttsStatus = ttsStatus,
                    unitCharactersFor = unitCharactersFor,
                    mnemonicsEnabled = mnemonicsEnabled,
                    kanjiHintsEnabled = kanjiHintsEnabled,
                    mnemonicChoices = mnemonicChoices,
                    onChooseMnemonic = onChooseMnemonic,
                    customMnemonics = customMnemonics,
                )
            } else {
                QuizRunning(
                    quiz = quiz,
                    canvasState = canvasState,
                    onToggleGrid = onToggleGrid,
                    onSubmit = onSubmit,
                    onAdvance = onAdvance,
                    onClose = onClose,
                    lastScore = lastScore,
                    lastScoredCharacter = lastScoredCharacter,
                    lastWordScores = lastWordScores,
                    lastWordAverage = lastWordAverage,
                    inkColor = inkColor,
                    brushEffect = brushEffect,
                    characterForm = characterForm,
                    glyphStrokesFor = glyphStrokesFor,
                    correctStrokesFor = correctStrokesFor,
                    unitCharactersFor = unitCharactersFor,
                    mnemonicsEnabled = mnemonicsEnabled,
                    kanjiHintsEnabled = kanjiHintsEnabled,
                    mnemonicChoices = mnemonicChoices,
                    onChooseMnemonic = onChooseMnemonic,
                    customMnemonics = customMnemonics,
                    onSpeak = onSpeak,
                    ttsStatus = ttsStatus,
                )
            }
            QuizStage.SUMMARY -> QuizSummary(
                quiz = quiz,
                onQuizAgain = onQuizAgain,
                onRetryWrong = onRetryWrong,
                onRetryBelowScore = onRetryBelowScore,
                onClose = onClose,
                bestTime = bestTime,
                onSpeak = onSpeak,
                ttsStatus = ttsStatus,
                unitCharactersFor = unitCharactersFor,
                mnemonicsEnabled = mnemonicsEnabled,
                mnemonicChoices = mnemonicChoices,
                onChooseMnemonic = onChooseMnemonic,
                customMnemonics = customMnemonics,
            )
        }
    }
}

// The reading quiz keeps the same solid, no-reflow layout as the reading
// flashcard (Practice mode): the prompt glyph takes the leftover height above a
// FIXED reveal reserve, and the answer input is pinned in a fixed bottom
// section, so revealing the answer fills reserved space in place — the glyph
// never moves and nothing scrolls.
/** Height reserved for the reveal/prompt region, sized to hold the reveal. */
private val ReadingRevealReserve = 150.dp

/** Reading-quiz answer styles shown on the setup card. */
internal val READING_ANSWER_CHOICES = listOf(
    ReadingAnswerStyle.CHOICE to "Choose",
    ReadingAnswerStyle.TYPE to "Type",
    ReadingAnswerStyle.MATCH to "Match",
)

/** Reading-quiz directions shown on the setup card (see [ReadingDirection]). */
private val READING_DIRECTION_CHOICES = listOf(
    ReadingDirection.KANA_TO_ROMAJI to "Kana → romaji",
    ReadingDirection.ROMAJI_TO_KANA to "Romaji → kana",
)

/** Scoring-mode chips shown on the quiz setup card. */
private val SCORING_CHOICES = listOf(
    ScoringMode.FORM to "Form",
    ScoringMode.FIT to "Fit",
    ScoringMode.BOTH to "Both",
    ScoringMode.OFF to "Off",
)

/** Timer choices shown on the setup card. */
private val TIMER_CHOICES = listOf(
    QuizTimerMode.OFF to "Off",
    QuizTimerMode.STOPWATCH to "Stopwatch",
    QuizTimerMode.COUNTDOWN to "Countdown",
)

private class TimeShortcut(val seconds: Int, val label: String, val spoken: String)

private val TIME_SHORTCUTS = listOf(
    TimeShortcut(30, "30s", "30 seconds"),
    TimeShortcut(60, "1m", "1 minute"),
    TimeShortcut(120, "2m", "2 minutes"),
    TimeShortcut(300, "5m", "5 minutes"),
)

/** Preset count choices; the deck size itself is always last ("All n"). */
private fun quizCountOptions(deckSize: Int): List<Int> =
    (listOf(5, 10, 20).filter { it < deckSize } + deckSize).distinct()

/** Formats a duration as m:ss (minutes not zero-padded). */
internal fun formatQuizTime(millis: Long): String {
    val totalSec = (millis / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/** Countdown time left as m:ss, rounded up so it reads 0:00 only once the time is up. */
internal fun formatTimeLeft(millis: Long): String = formatQuizTime(millis + 999)

/**
 * The running quiz's clock: a stopwatch, a countdown, or nothing. [isDrawing]
 * tells whether a stroke is on its way, which holds back the countdown's tap.
 */
@Composable
internal fun QuizTimerChip(
    quiz: QuizState,
    modifier: Modifier = Modifier,
    isDrawing: () -> Boolean = { false },
) {
    when (quiz.timerMode) {
        QuizTimerMode.OFF -> Unit
        QuizTimerMode.STOPWATCH -> StopwatchChip(quiz, modifier)
        QuizTimerMode.COUNTDOWN -> CountdownChip(quiz, modifier, isDrawing)
    }
}

/**
 * While the quiz is RUNNING ([QuizState.elapsedMillis] still null) it ticks
 * once a second using the same monotonic time source as the frozen total.
 */
@Composable
private fun StopwatchChip(quiz: QuizState, modifier: Modifier) {
    val start = quiz.startedAtMillis ?: return
    val running = quiz.elapsedMillis == null
    var now by remember(start) { mutableLongStateOf(quiz.elapsedTime()) }
    LaunchedEffect(running, start) {
        while (running) {
            now = quiz.elapsedTime()
            delay(1000)
        }
    }
    TimerPill(formatQuizTime(quiz.elapsedMillis ?: (now - start)), urgent = false, modifier)
}

/**
 * Only shows the time left. The ViewModel ends the quiz at zero and flags the
 * last ten seconds: those turn the chip red, with one tap and one announcement, saved so that a recreated
 * Activity doesn't repeat them. The phone never vibrates mid-stroke, so the
 * tap waits for the pen to lift.
 */
@Composable
private fun CountdownChip(quiz: QuizState, modifier: Modifier, isDrawing: () -> Boolean) {
    val since = quiz.countdownSince
    var left by remember(quiz.runId, since) { mutableLongStateOf(quiz.timeLeftMillis() ?: 0L) }
    LaunchedEffect(quiz.runId, since) {
        while (since != null && left > 0) {
            // Wake exactly when the rounded-up second changes.
            delay((left - 1) % 1000 + 1)
            left = quiz.timeLeftMillis() ?: 0L
        }
    }
    val urgent = quiz.lastSeconds
    val view = LocalView.current
    var warned by rememberSaveable(quiz.runId) { mutableStateOf(false) }
    LaunchedEffect(quiz.runId, urgent) {
        if (urgent && !warned) {
            warned = true
            view.announceForAccessibility("10 seconds left")
            snapshotFlow { isDrawing() }.first { !it }
            view.confirmHaptic()
        }
    }
    TimerPill(formatTimeLeft(left), urgent, modifier)
}

@Composable
private fun TimerPill(time: String, urgent: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = if (urgent) colors.primary else colors.secondaryContainer,
    ) {
        Text(
            text = "⏱ $time",
            style = MaterialTheme.typography.titleMedium,
            color = if (urgent) colors.onPrimary else colors.onSecondaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * Side margin outside the setup card and padding inside it. Kept to 16dp so the
 * four scoring choices fit one segmented row on a 384dp phone, as they do in
 * the Options sheet; at 24dp + 24dp [ChoiceRow] ran out of width and stacked.
 */
private val QuizSetupMargin = 16.dp

@Composable
private fun QuizSetup(
    quiz: QuizState,
    deckSize: Int,
    activeScript: Script,
    scopeSize: Int,
    practiceSets: List<PracticeSet>,
    onSetCount: (Int) -> Unit,
    onToggleGrid: () -> Unit,
    onSelectSource: (Long?) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
    scoringMode: ScoringMode,
    onSetScoringMode: (ScoringMode) -> Unit,
    onSetAnswerStyle: (ReadingAnswerStyle) -> Unit,
    onSetReadingDirection: (ReadingDirection) -> Unit = {},
    onSetTestMeaning: (Boolean) -> Unit,
    onSetShowHints: (Boolean) -> Unit,
    onSetShowStrokeDemo: (Boolean) -> Unit = {},
    onSetTimerMode: (QuizTimerMode) -> Unit = {},
    onSetTimeLimit: (Int) -> Unit = {},
    bestTime: Long? = null,
    mnemonicsEnabled: Boolean = true,
) {
    val selectedSet = practiceSets.firstOrNull { it.id == quiz.selectedSetId }
    val isWordSource = selectedSet?.type == PracticeSetType.WORDS
    val reading = quiz.kind == QuizKind.READING
    val reverse = quiz.readingDirection == ReadingDirection.ROMAJI_TO_KANA
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Close quiz",
                )
            }
            Text(
                text = "Quiz me!",
                style = MaterialTheme.typography.headlineSmall,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = QuizSetupMargin)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
        ) {
            Card {
                Column(
                    modifier = Modifier.padding(QuizSetupMargin),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = when {
                            reading && reverse -> "Recall the kana"
                            reading -> "Read from sight"
                            else -> "Write from memory"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = when {
                            reading && reverse ->
                                "See the reading and recall which character or " +
                                    "word it spells. Choose, type or match the kana."
                            reading ->
                                "See the printed character or word and recall its " +
                                    "reading. Choose, type or match the romaji."
                            scoringMode == ScoringMode.OFF ->
                                "See the romaji and write the kana from memory. " +
                                    "The guide appears after you submit."
                            else ->
                                "See the romaji and write the kana from memory. " +
                                    "The guide and your score appear after you submit."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // Source picker — only when the learner has saved sets to
                    // choose from; otherwise the default scope source is implied.
                    if (practiceSets.isNotEmpty()) {
                        Text(
                            text = "Practice from",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        QuizSourcePicker(
                            selectedSet = selectedSet,
                            scopeLabel = quizSourceLabel(
                                activeScript.displayName, scopeSize, PracticeSetType.CHARACTERS,
                            ),
                            practiceSets = practiceSets,
                            onSelectSource = onSelectSource,
                        )
                    }

                    QuizCountSection(
                        count = quiz.requestedCount,
                        deckSize = deckSize,
                        onSetCount = onSetCount,
                    )
                    HorizontalDivider()
                    QuizTimerSection(
                        quiz = quiz,
                        onSetTimerMode = onSetTimerMode,
                        onSetTimeLimit = onSetTimeLimit,
                        bestTime = bestTime,
                    )
                    if (reading) {
                        // Direction first: it decides what the item even asks,
                        // which the answer-style control below then qualifies.
                        // No icon param — the default selected-checkmark is the
                        // whole cue here, and no core icon means "this way round".
                        Text(
                            text = "Which way round?",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        ChoiceRow(
                            labels = READING_DIRECTION_CHOICES.map { it.second },
                            selectedIndex = READING_DIRECTION_CHOICES
                                .indexOfFirst { it.first == quiz.readingDirection },
                            onSelect = { onSetReadingDirection(READING_DIRECTION_CHOICES[it].first) },
                        )
                        Text(
                            text = if (reverse) {
                                "You'll see the reading and answer with the kana. " +
                                    "That's recall, the harder way round."
                            } else {
                                "You'll see the kana and answer with its reading."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "How would you like to answer?",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        // No icons or checkmark, like the Timer row, so all
                        // three fit on one line at 360dp. The caption under it
                        // spells out the selected mode.
                        ChoiceRow(
                            labels = READING_ANSWER_CHOICES.map { it.second },
                            selectedIndex = READING_ANSWER_CHOICES
                                .indexOfFirst { it.first == quiz.readingAnswerStyle },
                            onSelect = { onSetAnswerStyle(READING_ANSWER_CHOICES[it].first) },
                            showCheckmark = false,
                        )
                        Text(
                            text = answerStyleCaption(quiz.readingAnswerStyle, reverse, isWordSource),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Typing kana needs a Japanese IME, which the app can
                        // neither detect nor install. So this warns rather than
                        // blocks: the mode stays selectable (plenty of learners
                        // already have the keyboard), and the button opens the
                        // system settings where one is added — the same
                        // learner-fixes-a-device-gap route PronunciationButton
                        // uses for the missing TTS voice.
                        if (reverse && quiz.readingAnswerStyle == ReadingAnswerStyle.TYPE) {
                            JapaneseKeyboardWarning()
                        }
                        // Only meaningful when memory hints are globally on; the
                        // pre-answer Hint button is gated on both. Matching
                        // has no hints.
                        if (mnemonicsEnabled && quiz.readingAnswerStyle != ReadingAnswerStyle.MATCH) {
                            SettingsSwitchRow(
                                title = "Hints during the quiz",
                                hint = "Show a “Hint” button on each item to peek at " +
                                    "its memory aid. Turn off to test yourself cold.",
                                checked = quiz.showHints,
                                onCheckedChange = onSetShowHints,
                            )
                        }
                        if (isWordSource) {
                            SettingsSwitchRow(
                                title = "Also test meaning",
                                hint = "As well as the reading, ask what the word means.",
                                checked = quiz.readingTestMeaning,
                                onCheckedChange = onSetTestMeaning,
                            )
                        }
                    } else {
                        // Same per-run pre-answer hints toggle as the reading
                        // quiz, gated on the global memory-hints setting.
                        if (mnemonicsEnabled) {
                            SettingsSwitchRow(
                                title = "Hints during the quiz",
                                hint = "Show a “Hint” button on each item to peek at " +
                                    "its memory aid. Turn off to test yourself cold.",
                                checked = quiz.showHints,
                                onCheckedChange = onSetShowHints,
                            )
                        }
                        SettingsSwitchRow(
                            title = "Practice grid",
                            hint = "The crosshair cell behind your writing",
                            checked = quiz.showGrid,
                            onCheckedChange = { onToggleGrid() },
                        )
                        SettingsSwitchRow(
                            title = "Stroke animation",
                            hint = "After you submit, play the answer's stroke " +
                                "order in the corner. Turn off to just compare shapes.",
                            checked = quiz.showStrokeDemo,
                            onCheckedChange = onSetShowStrokeDemo,
                        )
                        Text(
                            text = "Score my writing",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Form rewards correct shape and stroke order; Fit rewards " +
                                "filling the box. This setting sticks across all practice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ChoiceRow(
                            labels = SCORING_CHOICES.map { it.second },
                            selectedIndex = SCORING_CHOICES.indexOfFirst { it.first == scoringMode },
                            onSelect = { onSetScoringMode(SCORING_CHOICES[it].first) },
                        )
                    }
                }
            }
        }

        // Outside the scrolling form, so it stays on screen whatever the form's
        // length, and above the keyboard while a number is typed.
        Button(
            onClick = onStart,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QuizSetupMargin, vertical = 12.dp),
        ) {
            Text("Start quiz")
        }
    }
}

/** The setup card's line under the answer types. [words] = the source holds words. */
internal fun answerStyleCaption(style: ReadingAnswerStyle, reverse: Boolean, words: Boolean): String = when (style) {
    ReadingAnswerStyle.CHOICE ->
        if (reverse) "Pick the correct kana from a few options. Tap “Type” to write it yourself instead."
        else "Pick the correct reading from a few options. Tap “Type” to enter the romaji yourself instead."
    ReadingAnswerStyle.TYPE ->
        (if (reverse) "Type the kana yourself." else "Type the romaji reading yourself.") +
            " Tap “Choose” to pick from options instead."
    ReadingAnswerStyle.MATCH -> {
        val kana = if (words) "word" else "kana"
        (if (reverse) "Tap a reading and its $kana" else "Tap a $kana and its reading") +
            " to pair them. Matched pairs make way for new ones."
    }
}

/**
 * Setup-card notice for the one combination the device may not support: typing
 * kana requires a Japanese keyboard, and there is no API to ask whether the
 * learner has one or to install it for them. It is styled as a warning, not an
 * error, and never disables anything — a learner who does have the keyboard
 * should read past it, and one who doesn't can either tap through to the
 * keyboard settings or switch to another answer type.
 */
@Composable
private fun JapaneseKeyboardWarning() {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Needs a Japanese keyboard",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "Typing kana only works if your phone's keyboard has " +
                    "Japanese installed. If it doesn't, add it below or pick " +
                    "“Choose” or “Match” instead.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(
                onClick = { openKeyboardSettings(context) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("Keyboard settings")
            }
        }
    }
}

/**
 * Opens the system input-method settings, where a Japanese keyboard is enabled
 * or downloaded. Mirrors PronunciationButtons.installVoiceData: try the precise
 * screen, fall back to the general settings, and stay a silent no-op if neither
 * resolves rather than crashing on an unusual device.
 */
private fun openKeyboardSettings(context: Context) {
    val languageSettings = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(languageSettings)
        return
    } catch (_: ActivityNotFoundException) {
        // no input-method screen — fall through to general settings
    }
    try {
        context.startActivity(
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: ActivityNotFoundException) {
        // Nothing to open — leave the button as a no-op on this device.
    }
}

/**
 * The READING quiz's running screen, in both directions ([ReadingDirection]).
 *
 * Forward (KANA_TO_ROMAJI) shows the printed (gothic) glyph/word and has the
 * learner recall its reading — by picking or typing the romaji, and optionally
 * the English meaning for words. Reverse (ROMAJI_TO_KANA) swaps the two: the
 * reading is the prompt and the kana is the answer, picked from [distractorPool]
 * or typed with a Japanese keyboard. Either way there is no canvas, answering
 * reveals the item (correctness + reading + meaning + audio) via
 * [onReadingResult], and Next advances.
 *
 * The layout is identical in both directions and deliberately rigid: the prompt
 * takes the leftover height above a FIXED reveal reserve, and the answer input is
 * pinned in a fixed-height bottom section, so revealing fills reserved space in
 * place. In reverse the prompt box swaps romaji for the answer glyph on reveal —
 * same box, same constraints, so the size and position still don't move.
 */
@Composable
private fun ReadingQuizRunning(
    quiz: QuizState,
    onReadingResult: (Boolean) -> Unit,
    onReadingMistake: () -> Unit,
    onAdvance: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    distractorPool: List<String>,
    readingPool: List<String>,
    onSpeak: (String) -> Unit,
    ttsStatus: VoiceStatus,
    unitCharactersFor: (String) -> List<HiraganaCharacter>,
    mnemonicsEnabled: Boolean,
    kanjiHintsEnabled: Boolean,
    mnemonicChoices: Map<String, String>,
    onChooseMnemonic: (String, String?) -> Unit,
    customMnemonics: CustomMnemonicStore,
) {
    val current = quiz.current ?: return
    var showExitConfirm by rememberSaveable { mutableStateOf(false) }
    // Hardware/gesture Back during a running quiz asks to confirm rather than
    // discarding the quiz outright (the parent PracticeScreen's Back would call
    // closeQuiz with no prompt). Composed after the parent, so LIFO wins here.
    BackHandler { showExitConfirm = true }
    val needMeaning = quiz.readingTestMeaning && current.subtitle != null
    val reverse = quiz.readingDirection == ReadingDirection.ROMAJI_TO_KANA
    // A special mark (ー, small tsu, small vowels) has no romaji, so it is
    // tested by its role ("long vowel", "small tsu") and always by choice —
    // still quizzed, just on knowing what the mark is. That holds in BOTH
    // directions: forward there is nothing to type, and reverse shouldn't ask
    // anyone to find ー on a keyboard. ん/を read normally, so markStyle is
    // false for them and they keep the chosen answer style.
    val readingAnswer = SpecialKana.readingLabel(current.answer) ?: current.prompt
    val markStyle = SpecialKana.readingLabel(current.answer) != null
    val readingStyle = if (markStyle) ReadingAnswerStyle.CHOICE else quiz.readingAnswerStyle

    // Per-item answer state; resets when the index changes. [romajiOk] is the
    // reading step's verdict in either direction — reverse just grades the kana
    // rather than the romaji.
    var romajiOk by rememberSaveable(quiz.index) { mutableStateOf<Boolean?>(null) }
    var meaningOk by rememberSaveable(quiz.index) { mutableStateOf<Boolean?>(null) }
    var typed by rememberSaveable(quiz.index) { mutableStateOf("") }
    // The options tapped in multiple choice, so a miss can name the mix-up.
    var pickedReading by rememberSaveable(quiz.index) { mutableStateOf<String?>(null) }
    var pickedMeaning by rememberSaveable(quiz.index) { mutableStateOf<String?>(null) }

    val romajiOptions = remember(quiz.index, reverse, distractorPool, readingPool) {
        if (reverse) {
            // Reverse options are kana, drawn from the whole quiz SOURCE rather
            // than the drawn items — otherwise a 5-item run would only ever
            // offer those 5 kana as wrong answers.
            readingOptions(current.answer, distractorPool, quiz.index)
        } else {
            // Forward options are readings, drawn from the SOURCE for the same
            // reason: the drawn items shrink on a retake, and one missed item
            // left exactly one option to tap. Correct answer + pool both use the
            // readable reading (a role label for marks, romaji otherwise) so no
            // placeholder like "xtsu" leaks into the options. The items are the
            // fallback for callers that pass no pool (previews/tests).
            readingOptions(
                readingAnswer,
                readingPool.ifEmpty { quiz.items.map { SpecialKana.readingLabel(it.answer) ?: it.prompt } },
                quiz.index,
            )
        }
    }
    val meaningOptions = remember(quiz.index) {
        readingOptions(current.subtitle.orEmpty(), quiz.options.meanings, quiz.index + 7)
    }

    val view = LocalView.current
    fun finish() {
        val correct = romajiOk == true && (!needMeaning || meaningOk == true)
        if (correct) view.confirmHaptic() else view.rejectHaptic()
        onReadingResult(correct)
    }
    fun readingAnswered() {
        if (!needMeaning) finish() else if (romajiOk == false) onReadingMistake()
    }

    // Typing ergonomics, mirroring the reading flashcard: the answer field and
    // its action share ONE bottom row, the soft keyboard stays open across
    // items, and its Done key drives Check → Next so the whole run can be typed
    // without reaching for a button. Marks force multiple choice (nothing to
    // type), so typing is suppressed for them (readingStyle is CHOICE there).
    val typingReading = readingStyle == ReadingAnswerStyle.TYPE
    // The typed field is on screen during the reading step and after the reveal
    // (locked, driving Next); it yields to the multiple-choice buttons during
    // the words-only meaning step.
    val showTypingField = typingReading && (quiz.revealed || romajiOk == null)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Keep the keyboard up whenever the field is shown and drop it when it isn't
    // (meaning step, multiple choice, marks) so the choice buttons aren't hidden.
    // Across a normal item the field is shown continuously (reading → reveal →
    // next reading), so focus persists and the keyboard never blinks closed.
    LaunchedEffect(showTypingField) {
        if (showTypingField) runCatching { focusRequester.requestFocus() }
        else focusManager.clearFocus()
    }
    // Bottom-row action: Next when revealed, Check with input, Skip when empty.
    fun submitTyped() {
        when {
            quiz.revealed -> onAdvance()
            typed.isNotBlank() -> {
                // Reverse grades the typed KANA (exact after IME normalization);
                // forward grades typed romaji (lenient across romanizations).
                romajiOk = if (reverse) {
                    KanaAnswerMatch.matches(typed, current.answer)
                } else {
                    RomajiMatch.matches(typed, readingAnswer)
                }
                readingAnswered()
            }
            else -> onAdvance() // empty field acts as Skip
        }
    }

    // Which step the item is on (drives both the reserve content and the pinned
    // bottom answer section).
    val readingStep = !quiz.revealed && romajiOk == null
    val meaningStep = !quiz.revealed && romajiOk != null && needMeaning && meaningOk == null

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            // The progress bar below stands in for the bottom padding.
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = { showExitConfirm = true }) { Text("Exit") }
            IconButton(onClick = onBack, enabled = quiz.index > 0) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous")
            }
            // Shrinks at large fonts, so the clock beside it is never cut off.
            AutoShrinkText(
                text = "${if (reverse) "Recall" else "Read"} " +
                    "${quiz.index + 1}/${quiz.items.size}",
                style = MaterialTheme.typography.titleMedium,
                minFontSize = 10.dp.toNonScalingSp(),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp, end = 8.dp),
            )
            QuizTimerChip(quiz)
        }
        StudyProgressBar(number = quiz.index + 1, total = quiz.items.size)

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            val gap = if (maxHeight >= 320.dp) 12.dp else 8.dp
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The headline box. Forward it holds the printed prompt glyph —
                // the real-world (gothic) form to recognize (print_forms swaps
                // さ/き/り to their connected printed forms; everything else falls
                // back to the system font). Reverse it holds the READING as the
                // prompt, and swaps to that same glyph on reveal, which is the
                // one moment the hidden answer should be shown large.
                //
                // Either way it fits its box (width, leftover height, and a cap)
                // and, because the reserve below is a constant height, keeps the
                // exact same size and position on reveal — nothing jumps.
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (reverse && !quiz.revealed) {
                        // Sized to its box rather than to the type scale, so the
                        // reading is the headline the glyph is in the other
                        // direction instead of a caption adrift in white space.
                        // That makes it font-scale-independent for the same
                        // reason FlashcardGlyph is: it is already as large as the
                        // space allows. AutoShrinkText then shrinks a long word's
                        // spaced reading ("ko o hi i") to one line, and the
                        // parent Box centres whatever width it settles on (its
                        // own textAlign can't — the inner Text wraps content).
                        val promptSize = (this.maxHeight * 0.34f)
                            .coerceIn(28.dp, 96.dp)
                        AutoShrinkText(
                            text = current.recallPrompt,
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = promptSize.toNonScalingSp(),
                                lineHeight = (promptSize * 1.2f).toNonScalingSp(),
                            ),
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        FlashcardGlyph(
                            glyph = current.answer,
                            boxWidth = this.maxWidth,
                            boxHeight = this.maxHeight,
                        )
                    }
                }

                // Fixed reveal/prompt reserve — reserved in every state so the
                // glyph above never shifts. Holds the pre-answer prompt (+ hint),
                // the meaning question, or the reveal; NEVER the answer input,
                // which is pinned in the bottom section. verticalScroll is an
                // extreme-font / small-screen safety only. Content is BOTTOM-
                // aligned (was centered) so the short pre-answer prompt sits
                // right above the answer pills instead of floating in the
                // middle of the reserve with a dead gap below it (device
                // feedback, 2026-08-22) — the reserve's own box is unaffected,
                // so the glyph above never moves.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ReadingRevealReserve)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(gap, Alignment.Bottom),
                ) {
                    when {
                        quiz.revealed -> ReadingRevealContent(
                            item = current,
                            romajiOk = romajiOk == true,
                            meaningOk = if (needMeaning) meaningOk == true else null,
                            streakMessage = quiz.streakMessage,
                            onSpeak = onSpeak,
                            ttsStatus = ttsStatus,
                            unitCharacters = unitCharactersFor(current.answer),
                            mnemonicsEnabled = mnemonicsEnabled,
                            kanjiHintsEnabled = kanjiHintsEnabled,
                            mnemonicChoices = mnemonicChoices,
                            onChooseMnemonic = onChooseMnemonic,
                            customMnemonics = customMnemonics,
                        )
                        meaningStep -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Reading: ${current.prompt}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (romajiOk == true) {
                                        correctColor(LocalKanaColors.current.isDark)
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                )
                                ReadingResultMark(romajiOk == true)
                            }
                            Text(
                                text = "What does it mean?",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        else -> {
                            Text(
                                text = when {
                                    markStyle && reverse -> "Which mark is this?"
                                    markStyle -> "What is this mark?"
                                    reverse && current is WordQuizItem -> "Which word is this?"
                                    reverse -> "Which kana is this?"
                                    else -> "What's the reading?"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            // Pre-answer memory hint (opt-in via the setup card).
                            // Forward the glyph is the visible prompt, so the
                            // dialog may show it and the keyword hints the hidden
                            // sound. REVERSE inverts that: the glyph IS the hidden
                            // answer, so this takes the writing quiz's text-only
                            // variant (the stories are already pinned never to
                            // contain kana). Renders nothing when no unit has a
                            // mnemonic.
                            if (mnemonicsEnabled && quiz.showHints) {
                                MnemonicHintButton(
                                    unitCharacters = unitCharactersFor(current.answer),
                                    showGlyph = !reverse,
                                    mnemonicChoices = mnemonicChoices,
                                    onChoose = onChooseMnemonic,
                                    customs = customMnemonics,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom answer section — pinned, with fixed slot heights so it (hence
        // the reserve and glyph above) stays a constant height across the
        // question/answer/reveal states. Extra bottom margin (vs. the 16dp top)
        // lifts the pills off the physical screen edge for easier one-handed
        // reach (device feedback, 2026-08-22) — same reasoning as
        // MultipleChoiceRowHeight above.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                // Typing: the field + action share ONE row for the reading step
                // AND the reveal, so the keyboard stays open across items and its
                // Done key drives Check → Next. The field is never read-only —
                // after reveal it just ignores keystrokes but keeps focus.
                typingReading && (readingStep || quiz.revealed) -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = typed,
                            onValueChange = { if (!quiz.revealed) typed = it },
                            modifier = Modifier
                                .weight(2f)
                                .focusRequester(focusRequester),
                            label = { Text(if (reverse) "Type the kana" else "Type the romaji") },
                            singleLine = true,
                            // Only the IME action is constrained: forcing a
                            // keyboard type here (Ascii, Text …) can suppress the
                            // learner's Japanese IME, which reverse mode needs.
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                if (quiz.revealed || typed.isNotBlank()) submitTyped()
                            }),
                        )
                        Button(
                            onClick = { submitTyped() },
                            colors = mainActionColors(skip = !quiz.revealed && typed.isBlank()),
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            // The default 24dp padding is too much for a third
                            // of a 360dp row (same as the flashcards' button).
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            AutoShrinkText(
                                text = when {
                                    quiz.revealed -> if (quiz.isLast) "Finish" else "Next"
                                    typed.isNotBlank() -> "Check"
                                    else -> "Skip"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                minFontSize = 10.dp.toNonScalingSp(),
                            )
                        }
                    }
                }
                // Multiple-choice options, two pills per row (fixed-height slots).
                // Forward they are readings; reverse they are kana, set in the
                // print font at a readable size — the option IS the character
                // being judged, so it has to be legible enough to tell き from ぎ.
                // A half-width pill can't hold a long answer on one line (the
                // longest, よろしくおねがいします, overflows even at font scale 1),
                // so the label wraps to two lines and then shrinks, the same as
                // the grid's default label. An ellipsized answer can't be judged.
                readingStep -> {
                    val correctOption = if (reverse) current.answer else readingAnswer
                    val optionStyle = if (reverse) {
                        MaterialTheme.typography.titleLarge.copy(fontFamily = PrintFontFamily)
                    } else {
                        MaterialTheme.typography.titleLarge
                    }
                    MultipleChoiceOptionsGrid(
                        options = romajiOptions,
                        onSelect = { option ->
                            pickedReading = option
                            romajiOk = option == correctOption
                            readingAnswered()
                        },
                        optionContent = { option ->
                            AutoShrinkText(
                                text = option,
                                style = optionStyle,
                                minFontSize = 9.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        },
                    )
                }
                // Meaning step is always multiple choice (typing an English gloss
                // would be too strict).
                meaningStep -> MultipleChoiceOptionsGrid(
                    options = meaningOptions,
                    onSelect = { option ->
                        pickedMeaning = option
                        meaningOk = option == current.subtitle
                        finish()
                    },
                )
                // Revealed on a multiple-choice run: Next fills the first slot and
                // the spent option rows keep their height (a miss names the
                // picked option there), so nothing above moves.
                quiz.revealed -> {
                    val slots = if (needMeaning) meaningOptions else romajiOptions
                    MultipleChoiceNextButton(
                        text = if (quiz.isLast) "Finish" else "Next",
                        onClick = onAdvance,
                    )
                    SpentOptionRows(
                        optionCount = slots.size,
                        misses = listOfNotNull(
                            pickedReading?.takeIf { romajiOk == false }?.let {
                                MissedChoice(
                                    picked = it,
                                    answer = if (reverse) current.answer else readingAnswer,
                                    isKana = reverse,
                                )
                            },
                            pickedMeaning?.takeIf { meaningOk == false }
                                ?.let { MissedChoice(it, current.subtitle.orEmpty()) },
                        ),
                    )
                }
            }
        }
    }

    if (showExitConfirm) {
        ExitReadingQuizDialog(onDismiss = { showExitConfirm = false }, onExit = onClose)
    }
}

/** Asks before a running reading quiz is left. */
@Composable
internal fun ExitReadingQuizDialog(onDismiss: () -> Unit, onExit: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exit quiz?") },
        text = { Text("Your answered items are saved.") },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onExit() }) { Text("Exit") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/** MCQ options for one reading item: the correct answer plus up to 3 distinct distractors, order fixed per item. */
private fun readingOptions(correct: String, pool: List<String>, seed: Int): List<String> {
    val distractors = pool.filter { it != correct }.distinct().shuffled(Random(seed.toLong())).take(3)
    return (distractors + correct).shuffled(Random(seed.toLong() + 1))
}

/**
 * Post-answer reveal content, laid out INLINE (no Card) so it fits the fixed
 * reveal reserve in [ReadingQuizRunning] without resizing the layout — the same
 * compact, solid reveal the reading flashcard (Practice mode) uses. Shows the
 * verdict, the reading (+ audio), the meaning, and the "looks different / how to
 * remember" badges. The three badges share ONE row (the mnemonic chip goes
 * icon-only when a divergence/special badge is also present) so the reveal stays
 * within the reserve.
 */
@Composable
private fun ReadingRevealContent(
    item: com.hive.hiragana.presentation.viewmodels.QuizItem,
    romajiOk: Boolean,
    meaningOk: Boolean?,
    streakMessage: String?,
    onSpeak: (String) -> Unit,
    ttsStatus: VoiceStatus,
    unitCharacters: List<HiraganaCharacter>,
    mnemonicsEnabled: Boolean,
    kanjiHintsEnabled: Boolean,
    mnemonicChoices: Map<String, String>,
    onChooseMnemonic: (String, String?) -> Unit,
    customMnemonics: CustomMnemonicStore,
) {
    val needMeaning = meaningOk != null
    val allOk = romajiOk && (meaningOk != false)
    val hasDivergence = unitCharacters.any { PrintDivergence.noteFor(it.character) != null }
    val hasSpecial = unitCharacters.any { SpecialKana.noteFor(it.character) != null }

    // The streak encouragement IS the headline (a green tier line when correct,
    // a gentle red streak-broken line when wrong), falling back to the plain
    // verdict when there is no streak message. One line: a second would push the
    // badges out of the reveal reserve.
    val verdict = streakMessage ?: if (allOk) "Correct!" else "Not quite"
    AnnounceVerdict(verdict)
    AutoShrinkText(
        text = verdict,
        style = MaterialTheme.typography.titleMedium,
        color = if (allOk) correctColor(LocalKanaColors.current.isDark) else MaterialTheme.colorScheme.error,
    )
    // Reading · audio · meaning on one line, or stacked when they can't fit.
    // When meaning was tested, each part carries a ✓/✗ so the missed step is
    // clear. readingLabel gives a lone mark its role, not its placeholder romaji.
    val reading = SpecialKana.readingLabel(item.answer) ?: item.prompt
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        ReadingReveal(
            reading = reading,
            meaning = item.subtitle,
            stacked = rememberRevealStacks(reading, item.subtitle, needMeaning, maxWidth),
            readingMark = if (needMeaning) ({ ReadingResultMark(romajiOk) }) else null,
            meaningMark = if (needMeaning) ({ ReadingResultMark(meaningOk == true) }) else null,
        ) {
            PronunciationButton(glyph = item.answer, status = ttsStatus, onSpeak = onSpeak)
        }
    }
    // All three badges share ONE row so the reveal stays compact. The quiz
    // prompt was the printed form, so the divergence badge is labelled for the
    // handwritten side; the mnemonic chip goes icon-only when another badge is
    // present. Each renders nothing when it has no content.
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrintDivergenceBadge(
            unitCharacters = unitCharacters,
            label = "Looks different in handwriting",
            modifier = Modifier.weight(1f, fill = false),
        )
        SpecialKanaBadge(unitCharacters = unitCharacters, iconOnly = hasDivergence)
        // The word's kanji spelling, for reference (opt-in; renders nothing
        // when off or the word has none). Informative only — never quizzed.
        KanjiBadge(
            kanji = item.kanji.takeIf { kanjiHintsEnabled },
            reading = SpecialKana.readingLabel(item.answer) ?: item.prompt,
            meaning = item.subtitle.orEmpty(),
            kanjiUsage = item.kanjiUsage,
            otherForms = item.otherKanjiForms,
        )
        if (mnemonicsEnabled) {
            MnemonicBadge(
                unitCharacters = unitCharacters,
                iconOnly = hasDivergence || hasSpecial,
                mnemonicChoices = mnemonicChoices,
                onChoose = onChooseMnemonic,
                customs = customMnemonics,
            )
        }
    }
}

/** A small ✓/✗ marking one answered step right or wrong on the reveal. */
@Composable
private fun ReadingResultMark(ok: Boolean) {
    Text(
        text = if (ok) "✓" else "✗",
        style = MaterialTheme.typography.titleMedium,
        color = if (ok) correctColor(LocalKanaColors.current.isDark) else MaterialTheme.colorScheme.error,
    )
}

/** Names a quiz source by what it holds: "Hiragana · 46 characters", "Colors · 4 words". */
internal fun quizSourceLabel(name: String, count: Int, type: PracticeSetType): String {
    val noun = if (type == PracticeSetType.WORDS) "word" else "character"
    return "$name · $count $noun${if (count == 1) "" else "s"}"
}

/**
 * The quiz-source dropdown: the default active-script character scope
 * ([scopeLabel]), or any saved practice set. Rendered as a button opening a [DropdownMenu].
 */
@Composable
private fun QuizSourcePicker(
    selectedSet: PracticeSet?,
    scopeLabel: String,
    practiceSets: List<PracticeSet>,
    onSelectSource: (Long?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = selectedSet?.let { quizSourceLabel(it.name, it.members.size, it.type) }
                    ?: scopeLabel,
                modifier = Modifier.weight(1f),
                // Two lines, so a long set name doesn't push its count off.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
            )
            Icon(imageVector = Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(scopeLabel) },
                onClick = {
                    onSelectSource(null)
                    expanded = false
                },
            )
            practiceSets.forEach { set ->
                DropdownMenuItem(
                    text = { Text(quizSourceLabel(set.name, set.members.size, set.type)) },
                    onClick = {
                        onSelectSource(set.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * "How many?": the count pill and its shortcuts. The number is also an editable
 * field, clamped to 1..[deckSize] on input, so what it shows is always what the
 * quiz will use, even when the clamp lands on the count it already had.
 */
@Composable
private fun QuizCountSection(
    count: Int,
    deckSize: Int,
    onSetCount: (Int) -> Unit,
) {
    var countText by remember { mutableStateOf(count.toString()) }
    // The shortcuts and −/+ change the count from outside the field.
    LaunchedEffect(count) {
        if (countText.toIntOrNull() != count) countText = count.toString()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TitledPill("How many?") {
            NumberPill(
                decreaseLabel = "Fewer items",
                increaseLabel = "More items",
                canDecrease = count > 1,
                canIncrease = count < deckSize,
                onDecrease = { onSetCount(count - 1) },
                onIncrease = { onSetCount(count + 1) },
            ) {
                BasicTextField(
                    value = countText,
                    onValueChange = { new ->
                        if (new.length <= 3 && new.all { it.isDigit() }) {
                            val n = new.toIntOrNull()
                            if (n == null) {
                                countText = new // allow a transient empty field
                            } else {
                                val clamped = n.coerceIn(1, deckSize.coerceAtLeast(1))
                                countText = clamped.toString()
                                onSetCount(clamped)
                            }
                        }
                    },
                    // Grows with the font scale so 3 digits stay visible.
                    modifier = Modifier
                        .width(48.dp * fontScaleFraction())
                        .onFocusChanged { if (!it.isFocused) countText = count.toString() },
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    decorationBox = { field ->
                        // The whole 48dp height takes the tap.
                        Box(
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) { field() }
                    },
                )
            }
        }
        val options = quizCountOptions(deckSize)
        ShortcutRow(
            labels = options.map { if (it == deckSize) "All" else "$it" },
            selectedIndex = options.indexOf(count),
            onSelect = { onSetCount(options[it]) },
        )
    }
}

/**
 * "Timer": off, stopwatch or countdown, with the time limit under a countdown,
 * and the [bestTime] if this exact setup has one.
 */
@Composable
private fun QuizTimerSection(
    quiz: QuizState,
    onSetTimerMode: (QuizTimerMode) -> Unit,
    onSetTimeLimit: (Int) -> Unit,
    bestTime: Long?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "Timer", style = MaterialTheme.typography.titleSmall)
        ChoiceRow(
            labels = TIMER_CHOICES.map { it.second },
            selectedIndex = TIMER_CHOICES.indexOfFirst { it.first == quiz.timerMode },
            onSelect = { onSetTimerMode(TIMER_CHOICES[it].first) },
            showCheckmark = false,
        )
        Text(
            text = when (quiz.timerMode) {
                QuizTimerMode.OFF -> "No clock during the quiz."
                QuizTimerMode.STOPWATCH -> "Counts up and shows your total time at the end."
                QuizTimerMode.COUNTDOWN -> "The quiz ends when the time runs out."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (quiz.timerMode == QuizTimerMode.COUNTDOWN) {
            val limit = quiz.timeLimitSeconds
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TitledPill("Time limit") {
                    NumberPill(
                        decreaseLabel = "Less time",
                        increaseLabel = "More time",
                        canDecrease = limit > MIN_TIME_LIMIT,
                        canIncrease = limit < MAX_TIME_LIMIT,
                        onDecrease = { onSetTimeLimit(stepTimeLimit(limit, up = false)) },
                        onIncrease = { onSetTimeLimit(stepTimeLimit(limit, up = true)) },
                    ) {
                        Text(
                            text = formatQuizTime(limit * 1000L),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                ShortcutRow(
                    labels = TIME_SHORTCUTS.map { it.label },
                    selectedIndex = TIME_SHORTCUTS.indexOfFirst { it.seconds == limit },
                    onSelect = { onSetTimeLimit(TIME_SHORTCUTS[it].seconds) },
                    descriptions = TIME_SHORTCUTS.map { it.spoken },
                )
            }
        }
        if (bestTime != null) {
            Text(text = bestTimeLabel(bestTime), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun QuizRunning(
    quiz: QuizState,
    canvasState: CanvasState,
    onToggleGrid: () -> Unit,
    onSubmit: () -> Unit,
    onAdvance: () -> Unit,
    onClose: () -> Unit,
    lastScore: CharacterScore?,
    lastScoredCharacter: String?,
    lastWordScores: List<WordUnitScore>?,
    lastWordAverage: Int?,
    inkColor: Color,
    brushEffect: BrushEffect = BrushEffect.BRUSH,
    characterForm: CharacterForm = CharacterForm.PRINTED,
    glyphStrokesFor: (List<String>) -> List<List<String>> = { emptyList() },
    correctStrokesFor: (List<String>) -> List<List<StrokeDefinition>>? = { null },
    unitCharactersFor: (String) -> List<HiraganaCharacter> = { emptyList() },
    mnemonicsEnabled: Boolean = true,
    kanjiHintsEnabled: Boolean = false,
    mnemonicChoices: Map<String, String> = emptyMap(),
    onChooseMnemonic: (String, String?) -> Unit = { _, _ -> },
    customMnemonics: CustomMnemonicStore = CustomMnemonicStore(),
    onSpeak: (String) -> Unit = {},
    ttsStatus: VoiceStatus = VoiceStatus.UNAVAILABLE,
) {
    val current = quiz.current ?: return
    var showExitConfirm by rememberSaveable { mutableStateOf(false) }
    // Hardware/gesture Back during a running quiz asks to confirm rather than
    // discarding the quiz outright (the parent PracticeScreen's Back would call
    // closeQuiz with no prompt). Composed after the parent, so LIFO wins here.
    BackHandler { showExitConfirm = true }
    // A one-kana word (め) has one square like a character, so it gets the
    // character's feedback card instead of the word layout.
    val isWord = current.glyphs.size > 1
    // One per submitted sheet, so Next ends it at once.
    val replay = remember(quiz.runId, quiz.index, quiz.submitted) { ReplayState() }
    val correctStrokes = if (quiz.submitted) correctStrokesFor(current.glyphs) else null

    // On reveal the right column shows the answer's stroke-order ANIMATION (the
    // same demo free practice uses). Resolve its units up front so the header
    // can claim extra height for it, and so a mark with no timed data quietly
    // falls back to just the glyph + hint.
    val answerUnits = if (quiz.revealed) unitCharactersFor(current.answer) else emptyList()
    val hasStrokeDemo = quiz.showStrokeDemo && answerUnits.any { it.strokeAnimations.isNotEmpty() }

    // The header and action bar hold text that grows with the system font
    // scale, but their height shares were hand-tuned at scale 1 — grow both
    // (weights are relative, so the canvas shrinks to absorb it) instead of
    // letting the stacked header texts clip.
    val fontGrow = fontScaleFraction(1.4f)
    // Fixed header share whether or not the stroke demo is showing, so the
    // canvas below never moves when the learner submits. The demo instead
    // fits into the header's constant leftover height (right column, weight
    // 1f) — as large as it can be without perturbing the layout.
    val headerWeight = 0.22f
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(headerWeight * fontGrow),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Shrinks at large fonts, so the clock is never cut off.
                        AutoShrinkText(
                            text = "Quiz ${quiz.index + 1}/${quiz.items.size}",
                            style = MaterialTheme.typography.labelLarge,
                            minFontSize = 10.dp.toNonScalingSp(),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        QuizTimerChip(quiz, isDrawing = { canvasState.activeStrokeStart != null })
                    }
                    // The prompt is the item under test, so it shrinks (floor
                    // 12sp) rather than ellipsizing — a long word's romaji must
                    // stay fully readable at any font scale.
                    AutoShrinkText(
                        text = current.recallPrompt,
                        style = MaterialTheme.typography.displaySmall,
                        minFontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    // Meaning hint for words (helps recall the whole word).
                    current.subtitle?.let { meaning ->
                        Text(
                            text = meaning,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Hear the reading — the same sound the romaji prompt already
                    // gives, so it never reveals the glyph shape being tested.
                    // Before Submit the Hint shares this row (TEXT-ONLY here,
                    // showGlyph = false — the shape IS the hidden answer). After
                    // Submit the answer's typed (printed) form appears right here,
                    // in the hint's place, with the "how to remember" pill beside
                    // it — so the reveal lands next to the prompt instead of a tall
                    // block that pushes the header content down.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PronunciationButton(
                            glyph = current.answer,
                            status = ttsStatus,
                            onSpeak = onSpeak,
                        )
                        if (!quiz.submitted && mnemonicsEnabled && quiz.showHints) {
                            MnemonicHintButton(
                                unitCharacters = unitCharactersFor(current.answer),
                                showGlyph = false,
                                mnemonicChoices = mnemonicChoices,
                                onChoose = onChooseMnemonic,
                                customs = customMnemonics,
                            )
                        }
                        if (quiz.revealed) {
                            AutoShrinkText(
                                text = current.answer,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = PrintFontFamily,
                                ),
                                minFontSize = 12.sp,
                                // A long word reads better broken than tiny.
                                maxLines = if (current.glyphs.size > ONE_LINE_MAX) 2 else 1,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(start = 8.dp),
                            )
                            if (mnemonicsEnabled) {
                                MnemonicBadge(
                                    unitCharacters = answerUnits,
                                    iconOnly = true,
                                    mnemonicChoices = mnemonicChoices,
                                    onChoose = onChooseMnemonic,
                                    customs = customMnemonics,
                                )
                            }
                            // The word's kanji, for reference (opt-in; compact in
                            // this tight header; renders nothing when off/none).
                            KanjiBadge(
                                kanji = current.kanji.takeIf { kanjiHintsEnabled },
                                reading = current.prompt,
                                meaning = current.subtitle.orEmpty(),
                                kanjiUsage = current.kanjiUsage,
                                otherForms = current.otherKanjiForms,
                                compact = true,
                            )
                        }
                    }
                }
                // Always fills the header height so the Grid switch pins to the
                // BOTTOM — right above the canvas's top-right corner. The
                // stroke-order demo (shown only after Submit) sits at the TOP and
                // claims the leftover height via weight(1f); before Submit an empty
                // spacer holds that space so the switch stays put. The revealed
                // answer glyph no longer lives here — it moved into the prompt's
                // hint row on the left, so the reveal doesn't push this column
                // taller.
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    horizontalAlignment = Alignment.End,
                ) {
                    // The stroke-order demo: shows HOW the answer is written
                    // (order + direction), not just the finished shape, so a
                    // missed attempt teaches the fix. One kana → the single-
                    // character demo; a word → a per-kana strip. Auto-plays on
                    // reveal and can be replayed/slowed with its own controls.
                    if (quiz.revealed && hasStrokeDemo) {
                        if (answerUnits.size == 1) {
                            AnimatedStrokePreview(
                                character = answerUnits[0],
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 2.dp),
                            )
                        } else {
                            WordStrokePreview(
                                characters = answerUnits,
                                modifier = Modifier
                                    .weight(1f)
                                    .width(132.dp)
                                    .padding(top = 2.dp),
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Grid",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Switch(
                            checked = quiz.showGrid,
                            onCheckedChange = { onToggleGrid() },
                        )
                    }
                }
            }
            // Drawn inside the header's bottom padding, so it takes no height.
            StudyProgressBar(
                number = quiz.index + 1,
                total = quiz.items.size,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.68f),
        ) {
            TracingCanvas(
                inputEnabled = !quiz.submitted,
                canvasState = canvasState,
                characters = current.glyphs,
                showGrid = quiz.showGrid,
                // Ghost guide strokes appear only after Submit (revealed) — the
                // "official answer" comes up alongside the score.
                showGhost = quiz.revealed,
                layout = PracticeLayout.SINGLE,
                inkColor = inkColor,
                brushEffect = brushEffect,
                characterForm = characterForm,
                glyphStrokes = if (characterForm == CharacterForm.HANDWRITTEN) {
                    glyphStrokesFor(current.glyphs)
                } else {
                    emptyList()
                },
                // Feedback fills the reserved strip inside the paper (above
                // the writing square) after Submit — same slot as free
                // practice; a word's coaching goes below its squares and its
                // average in the reserved footer strip.
                headerHeight = if (isWord) rememberWordChipStripHeight() else 84.dp,
                header = {
                    if (quiz.submitted) {
                        if (isWord && lastWordScores != null) {
                            WordScoreChips(
                                glyphs = current.glyphs,
                                scores = lastWordScores,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            val single = lastWordScores?.singleOrNull()
                            (lastScore ?: single?.score)?.let { score ->
                                ScoreFeedbackCard(
                                    score = score,
                                    glyph = lastScoredCharacter ?: single?.glyph,
                                )
                            }
                        }
                    }
                },
                notesMinHeight = if (isWord) WordCoachingMinHeight else 0.dp,
                notes = if (isWord && quiz.submitted && lastWordScores != null) {
                    { WordCoachingList(lastWordScores) }
                } else {
                    null
                },
                // Also for a single kana: the replay's legend goes there.
                footerHeight = FooterStripHeight,
                footer = {
                    if (quiz.submitted && lastWordScores != null) {
                        if (lastWordAverage == null) {
                            Text(if (current.key in quiz.incomplete) "Incomplete · ${lastWordScores.size} scored" else "Reference unavailable")
                        }
                        lastWordAverage?.let { avg ->
                            WordAverageCard(
                                average = avg,
                                scoredCount = lastWordScores.size,
                                totalCount = current.glyphs.size,
                            )
                        }
                    }
                },
                replay = replay,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
            )
        }

        // No self-grade — handwriting is auto-scored. Submit scores + reveals the
        // guide strokes; Next advances (feedback clears). Exit (confirmed) · Undo ·
        // Clear · Submit, then Exit · Replay · Next. There is deliberately no Back
        // to a previous item:
        // the quiz moves forward only, and Undo instead reverts the last stroke.
        val hasInk = canvasState.hasInk
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.10f * fontGrow)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val compact = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
            OutlinedButton(
                onClick = { showExitConfirm = true },
                contentPadding = compact,
                modifier = Modifier.weight(1f),
            ) {
                Text("Exit")
            }
            if (correctStrokes != null) {
                ReplayButton(
                    onClick = { replay.start(canvasState, current.glyphs, correctStrokes) },
                    contentPadding = compact,
                    modifier = Modifier.weight(2f),
                )
            } else {
                // Undo reverts just the latest committed stroke, so a slip on a
                // many-stroke character or word doesn't force a full Clear. Only
                // meaningful while writing (before Submit) with ink to remove.
                OutlinedButton(
                    onClick = { canvasState.undoLastStroke() },
                    enabled = canvasState.canUndo && !quiz.submitted,
                    contentPadding = compact,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Undo")
                }
                OutlinedButton(
                    onClick = { canvasState.clear() },
                    enabled = hasInk && !quiz.submitted,
                    contentPadding = compact,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Clear")
                }
            }
            Button(
                onClick = {
                    when {
                        quiz.submitted -> onAdvance()
                        hasInk -> onSubmit()
                        else -> onAdvance()
                    }
                },
                colors = mainActionColors(skip = !quiz.submitted && !hasInk),
                contentPadding = compact,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = when {
                        quiz.submitted -> if (quiz.isLast) "Finish" else "Next"
                        hasInk -> "Submit"
                        else -> "Skip"
                    },
                    maxLines = 1,
                )
            }
        }
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("Exit quiz?") },
            text = {
                Text("Items you've already submitted are saved, but you'll leave the quiz.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirm = false
                        onClose()
                    },
                ) { Text("Exit") }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("Cancel") }
            },
        )
    }
}
