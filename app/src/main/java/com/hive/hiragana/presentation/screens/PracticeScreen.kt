package com.hive.hiragana.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import com.hive.hiragana.presentation.components.confirmHaptic
import com.hive.hiragana.presentation.components.rejectHaptic
import com.hive.hiragana.presentation.components.fontScaleFraction
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.hive.hiragana.domain.update.UpdateState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hive.hiragana.domain.model.AppMode
import com.hive.hiragana.domain.model.CharacterForm
import com.hive.hiragana.domain.model.KanaMnemonics
import com.hive.hiragana.domain.model.PracticeLayout
import com.hive.hiragana.domain.model.PrintDivergence
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.domain.audio.VoiceStatus
import com.hive.hiragana.presentation.viewmodels.QuizKind
import com.hive.hiragana.presentation.viewmodels.QuizStage
import com.hive.hiragana.presentation.viewmodels.SessionPhase
import com.hive.hiragana.presentation.viewmodels.bestTimeFor
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.drawing.canvas.CanvasState
import com.hive.hiragana.drawing.replay.ReplayState
import com.hive.hiragana.presentation.components.CharacterGuidePanel
import com.hive.hiragana.presentation.components.CustomMnemonicStore
import com.hive.hiragana.presentation.components.FreePracticeActionBar
import com.hive.hiragana.presentation.components.MnemonicBadge
import com.hive.hiragana.presentation.components.KanjiBadge
import com.hive.hiragana.presentation.components.PrintDivergenceBadge
import com.hive.hiragana.presentation.components.ScoreFeedbackCard
import com.hive.hiragana.presentation.components.SpecialKanaBadge
import com.hive.hiragana.presentation.components.TracingCanvas
import com.hive.hiragana.presentation.components.WordAverageCard
import com.hive.hiragana.presentation.components.WordCoachingList
import com.hive.hiragana.presentation.components.WordCoachingMinHeight
import com.hive.hiragana.presentation.components.WordScoreChips
import com.hive.hiragana.presentation.components.rememberWordChipStripHeight
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.viewmodels.MatchFeedback
import com.hive.hiragana.presentation.viewmodels.PracticeUiState
import com.hive.hiragana.presentation.viewmodels.PracticeViewModel

/**
 * The single screen:
 *   - LOADING: spinner
 *   - FREE: the three-pane layout (guide 25% / canvas 65% / action bar 10%)
 *   - the library and quiz overlays render above FREE.
 */
@Composable
fun PracticeScreen(
    viewModel: PracticeViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Activity-scoped, so the user's ink survives a configuration change
    // (font size, system dark mode, display size, locale) instead of
    // vanishing with the recreated composition.
    val canvasHolder = viewModel { CanvasStateHolder() }
    val canvasState = canvasHolder.canvasState

    // The ink for the ACTIVE theme: dark mode has its own persisted ink
    // (default chalk) because a charcoal picked for white paper vanishes
    // on the dark sheet. Resolved here for both canvases (quiz + practice).
    val activeInkColor = Color(
        if (LocalKanaColors.current.isDark) uiState.brushInkColorDark else uiState.brushInkColor,
    )

    // The learner's own mnemonics + add/delete sinks, bundled once for every
    // mnemonic dialog surface (footer chip, flashcards, both quizzes).
    val customMnemonicStore = remember(uiState.customMnemonics) {
        CustomMnemonicStore(
            byGlyph = uiState.customMnemonics,
            onAdd = viewModel::addCustomMnemonic,
            onDelete = viewModel::deleteCustomMnemonic,
            onEditing = viewModel::setEditingMnemonic,
        )
    }

    // Re-check the Japanese TTS voice each time the app resumes, so a voice the
    // user just installed (via the pronunciation button's download prompt)
    // flips the button from "download" to "play" without a restart.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshTtsAvailability()
        viewModel.resumeUpdate()
    }

    // A quiz countdown waits while the app is off screen. ON_START also arrives
    // when a recreated Activity composes this again, so no time is lost there.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.pauseQuizCountdown() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.resumeQuizCountdown() }

    // One-shot user messages (e.g. the result of "generate a set from my strong
    // kana") surface as a toast, then clear so they don't repeat on recomposition.
    val context = LocalContext.current
    val view = LocalView.current
    LaunchedEffect(uiState.transientMessage) {
        uiState.transientMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            viewModel.clearTransientMessage()
        }
    }

    // Auto-narration (opt-in, Writing only): speak each newly shown
    // character/word aloud the instant it appears — in free practice AND the
    // writing quiz. Driven off UI state here (not the ViewModel) so it covers
    // every transition into a new glyph — Next, a Library pick, a scope change,
    // each quiz item — with one rule. Reading never narrates (hearing the answer
    // defeats recognition). The status gate matters: play() no-ops until the
    // voice is READY, so we key on it too and remember the last glyph we spoke
    // so returning from an overlay (Library) to the same glyph doesn't repeat.
    val narrateGlyph: String? = when {
        !uiState.autoNarrateEnabled -> null
        uiState.ttsStatus != VoiceStatus.READY -> null
        uiState.quiz != null -> uiState.quiz
            ?.takeIf { it.kind == QuizKind.WRITING && it.stage == QuizStage.RUNNING }
            ?.current?.answer
        uiState.appMode == AppMode.WRITING &&
            !uiState.isLibraryOpen &&
            uiState.readingFlashcard == null &&
            uiState.phase == SessionPhase.FREE ->
            uiState.freeWord?.kana ?: uiState.currentCharacter?.character
        else -> null
    }
    var lastNarrated by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(narrateGlyph) {
        val glyph = narrateGlyph ?: return@LaunchedEffect
        if (glyph != lastNarrated) {
            viewModel.speakTts(glyph)
            lastNarrated = glyph
        }
    }

    // Reading answer read-aloud (opt-out, Reading only): the mirror of the
    // narration above — Reading must NOT speak a glyph when it appears (that
    // would give the recognition answer away), so it speaks once the answer is
    // REVEALED instead: after a flashcard Check/choice tap and after a
    // reading-quiz answer, covering both surfaces with one rule. No dedup
    // guard needed: the key drops to null between items (revealed resets on
    // advance), so each reveal is its own transition — and unlike narration
    // there is no overlay that can re-show an already-revealed item.
    val answerGlyph: String? = when {
        !uiState.readingAutoSpeakEnabled -> null
        uiState.ttsStatus != VoiceStatus.READY -> null
        uiState.readingFlashcard?.revealed == true ->
            uiState.readingFlashcard?.current?.glyph
        uiState.quiz?.kind == QuizKind.READING &&
            uiState.quiz?.stage == QuizStage.RUNNING &&
            uiState.quiz?.revealed == true ->
            uiState.quiz?.current?.answer
        else -> null
    }
    LaunchedEffect(answerGlyph) {
        if (answerGlyph != null) viewModel.speakTts(answerGlyph)
    }

    // The matching board reacts to the tap itself, not to state: a recreated
    // Activity must not repeat the haptic, the announcement or the read-aloud,
    // and two matches can come close together.
    fun onMatchTried(feedback: MatchFeedback?) {
        if (feedback == null) return
        if (feedback.kana != null) view.confirmHaptic() else view.rejectHaptic()
        view.announceForAccessibility(feedback.text)
        if (feedback.kana != null && uiState.readingAutoSpeakEnabled &&
            uiState.ttsStatus == VoiceStatus.READY
        ) viewModel.speakTts(feedback.kana)
    }

    // Start from a blank sheet on every advance — each review, each
    // practice rep, each word, and every phase change bump this
    // monotonic counter (see PracticeUiState.canvasClearKey). The effect
    // also re-runs when the Activity is recreated; the holder remembers
    // which key it last cleared for, so that doesn't wipe the kept ink.
    LaunchedEffect(uiState.canvasClearKey) {
        if (canvasHolder.clearedForKey != uiState.canvasClearKey) {
            canvasState.clear()
            canvasHolder.clearedForKey = uiState.canvasClearKey
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        // The Surface paints the app background edge-to-edge (behind the
        // system bars — see enableEdgeToEdge in MainActivity); the routing Box
        // insets ALL content by safeDrawing (status/nav bars + display cutout
        // + keyboard), so every when{} branch below is covered by this one
        // modifier and nothing renders under bars or cutouts.
        val route = uiState.route
        // A new screen fades in; the old one is simply gone. AnimatedContent or
        // Crossfade would keep it alive while its state (uiState.quiz, say) is
        // already null, with two BackHandlers active. Keyed on the route alone,
        // so moving between two characters or cards never fades.
        val fade = remember(route) { Animatable(0f) }
        LaunchedEffect(fade) { fade.animateTo(1f, tween(ScreenFadeMillis)) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .graphicsLayer { alpha = fade.value },
        ) {
        when (route) {
            Route.LOADING -> CenteredBox {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Loading your library…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Route.ERROR -> CenteredBox {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = uiState.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    FilledTonalButton(onClick = viewModel::retrySession) {
                        Text("Retry")
                    }
                }
            }

            Route.OPENING -> {
                // Home: pick a track. Back here falls through to the system (exit).
                OpeningScreen(
                    onPick = viewModel::setAppMode,
                    activeScript = uiState.activeScript,
                    handwrittenSpecimen = openingSpecimen(uiState.activeScript).let { kana ->
                        uiState.characters.firstOrNull { it.character == kana }
                    },
                    onSelectScript = viewModel::setActiveScript,
                    beginnerMode = uiState.beginnerMode,
                    onSetBeginnerMode = viewModel::setBeginnerMode,
                )
            }

            Route.QUIZ -> {
                BackHandler { viewModel.closeQuiz() }
                val quiz = uiState.quiz ?: return@Surface
                QuizScreen(
                    quiz = quiz,
                    // Bound to the selected source (the active-script scope, or
                    // a saved set) so the count presets, the "All" label, and
                    // the stepper match the pool startQuiz will build.
                    deckSize = uiState.quizSourceSize(uiState.quiz?.selectedSetId),
                    activeScript = uiState.activeScript,
                    scopeSize = uiState.quizSourceSize(null),
                    // Scope the "Practice from" dropdown to the active script so it
                    // matches the Library's Sets tab (a set is built in one writing
                    // system); otherwise Katakana sets leak into a Hiragana quiz.
                    practiceSets = uiState.practiceSets.filter { it.script == uiState.activeScript },
                    canvasState = canvasState,
                    onSetCount = viewModel::setQuizCount,
                    onToggleGrid = viewModel::toggleQuizGrid,
                    onSelectSource = viewModel::setQuizSource,
                    onStart = viewModel::startQuiz,
                    onSubmit = {
                        view.confirmHaptic()
                        // Pass the per-kana cells too so a WORD quiz item scores
                        // cell-by-cell (harmless for a single character).
                        viewModel.quizSubmit(
                            canvasState.submittedSession(),
                            canvasState.lastCell,
                            canvasState.kanaCellRects,
                        )
                    },
                    onAdvance = viewModel::quizAdvance,
                    onBack = viewModel::quizBack,
                    onQuizAgain = viewModel::startQuiz,
                    onRetryWrong = viewModel::retryWrong,
                    onRetryBelowScore = viewModel::retryBelowScore,
                    onClose = viewModel::closeQuiz,
                    scoringMode = uiState.scoringMode,
                    onSetScoringMode = viewModel::setScoringMode,
                    lastScore = uiState.lastScore,
                    lastScoredCharacter = uiState.lastScoredCharacter,
                    lastWordScores = uiState.lastWordScores,
                    lastWordAverage = uiState.lastWordAverage,
                    inkColor = activeInkColor,
                    brushEffect = uiState.brushEffect,
                    characterForm = CharacterForm.HANDWRITTEN,
                    glyphStrokesFor = uiState::ghostStrokesFor,
                    correctStrokesFor = uiState.deck::correctStrokes,
                    onReadingResult = viewModel::readingResult,
                    onReadingMistake = viewModel::readingMistake,
                    onMatchTap = { side, slot -> onMatchTried(viewModel.matchTap(side, slot)) },
                    onSetAnswerStyle = viewModel::setReadingAnswerStyle,
                    onSetReadingDirection = viewModel::setReadingDirection,
                    distractorPool = quiz.options.glyphs,
                    readingPool = quiz.options.readings,
                    onSetTestMeaning = viewModel::setReadingTestMeaning,
                    onSetShowHints = viewModel::setShowHints,
                    onSetShowStrokeDemo = viewModel::setShowStrokeDemo,
                    onSetTimerMode = viewModel::setTimerMode,
                    onSetTimeLimit = viewModel::setTimeLimit,
                    bestTime = uiState.bestTimeFor(quiz),
                    unitCharactersFor = uiState::unitCharacters,
                    mnemonicsEnabled = uiState.mnemonicsEnabled,
                    kanjiHintsEnabled = uiState.kanjiHintsEnabled,
                    mnemonicChoices = uiState.mnemonicChoices,
                    onChooseMnemonic = viewModel::chooseMnemonic,
                    customMnemonics = customMnemonicStore,
                    onSpeak = viewModel::speakTts,
                    ttsStatus = uiState.ttsStatus,
                )
            }

            Route.FLASHCARDS -> {
                BackHandler { viewModel.closeReadingFlashcards() }
                ReadingFlashcardScreen(
                    state = uiState.readingFlashcard ?: return@Surface,
                    onReveal = viewModel::flashcardReveal,
                    onNext = viewModel::flashcardNext,
                    onSetAnswerStyle = viewModel::setFlashcardAnswerStyle,
                    onMatchTap = { side, slot -> onMatchTried(viewModel.flashcardMatchTap(side, slot)) },
                    onClose = viewModel::closeReadingFlashcards,
                    onSpeak = viewModel::speakTts,
                    ttsStatus = uiState.ttsStatus,
                    unitCharactersFor = uiState::unitCharacters,
                    testMeaning = uiState.readingMeaningPractice,
                    onSetTestMeaning = viewModel::setReadingMeaningPractice,
                    mnemonicsEnabled = uiState.mnemonicsEnabled,
                    kanjiHintsEnabled = uiState.kanjiHintsEnabled,
                    mnemonicChoices = uiState.mnemonicChoices,
                    onChooseMnemonic = viewModel::chooseMnemonic,
                    customMnemonics = customMnemonicStore,
                )
            }

            Route.LIBRARY -> {
                // The Library is the shared hub: Reading always lands here;
                // Writing opens it on demand. Hardware Back and the in-app Back
                // arrow both go to the opening "home" screen (home → Back → exit),
                // in either track. The arrow used to drop Writing onto the
                // tracing canvas underneath, which read as a broken Back.
                BackHandler { viewModel.goToOpening() }
                LibraryScreen(
                    characters = uiState.characters,
                    words = uiState.allWords,
                    writingScoreStats = uiState.scoreStats,
                    readingStats = uiState.readingStats,
                    activeScript = uiState.activeScript,
                    onSelectScript = viewModel::setActiveScript,
                    includeDiacritics = uiState.includeDiacritics,
                    onToggleDiacritics = viewModel::setIncludeDiacritics,
                    includeYoon = uiState.includeYoon,
                    onToggleYoon = viewModel::setIncludeYoon,
                    includeExtended = uiState.includeExtended,
                    onToggleExtended = viewModel::setIncludeExtended,
                    onPracticeCharacter = { ch ->
                        // Reading mode: tapping an item opens the flashcard flip;
                        // Writing mode: free handwriting practice (as before).
                        if (uiState.appMode == AppMode.READING) {
                            viewModel.openReadingFlashcardsForCharacter(ch)
                        } else {
                            viewModel.practiceCharacter(ch)
                        }
                    },
                    onPracticeWord = { w ->
                        if (uiState.appMode == AppMode.READING) {
                            viewModel.openReadingFlashcardsForWord(w)
                        } else {
                            viewModel.practiceWord(w)
                        }
                    },
                    onStartQuiz = {
                        viewModel.openQuiz(
                            kind = if (uiState.appMode == AppMode.READING) {
                                QuizKind.READING
                            } else {
                                QuizKind.WRITING
                            },
                        )
                    },
                    onStartTodaysTen = viewModel::startTodaysTen,
                    onClose = viewModel::goToOpening,
                    isGridView = uiState.isLibraryGridView,
                    onSetGridView = viewModel::setLibraryGridView,
                    appMode = uiState.appMode ?: AppMode.WRITING,
                    onSetAppMode = viewModel::setAppMode,
                    initialTab = uiState.librarySection,
                    onSelectTab = viewModel::setLibrarySection,
                    pronunciation = uiState::pronunciationOf,
                    beginnerMode = uiState.beginnerMode,
                    brushInkColor = uiState.brushInkColor,
                    onSelectBrushColor = viewModel::setBrushInkColor,
                    brushInkColorDark = uiState.brushInkColorDark,
                    onSelectBrushColorDark = viewModel::setBrushInkColorDark,
                    brushEffect = uiState.brushEffect,
                    onSelectBrushEffect = viewModel::setBrushEffect,
                    scoringMode = uiState.scoringMode,
                    onSetScoringMode = viewModel::setScoringMode,
                    autoNarrateEnabled = uiState.autoNarrateEnabled,
                    onSetAutoNarrate = viewModel::setAutoNarrate,
                    readingAutoSpeakEnabled = uiState.readingAutoSpeakEnabled,
                    onSetReadingAutoSpeak = viewModel::setReadingAutoSpeak,
                    mnemonicsEnabled = uiState.mnemonicsEnabled,
                    onSetMnemonics = viewModel::setMnemonicsEnabled,
                    kanjiHintsEnabled = uiState.kanjiHintsEnabled,
                    onSetKanjiHints = viewModel::setKanjiHintsEnabled,
                    appearance = uiState.appearance,
                    onSetAppearance = viewModel::setAppearance,
                    practiceSets = uiState.practiceSets,
                    onSaveDraft = viewModel::saveSetDraft,
                    setSave = uiState.setSave,
                    onClearSave = viewModel::clearSetSave,
                    onRenameSet = viewModel::renamePracticeSet,
                    onDeleteSet = viewModel::deletePracticeSet,
                    onLaunchSetQuiz = { id ->
                        viewModel.openQuiz(
                            id,
                            kind = if (uiState.appMode == AppMode.READING) {
                                QuizKind.READING
                            } else {
                                QuizKind.WRITING
                            },
                        )
                    },
                    onPracticeSet = { id ->
                        // Reading mode: flip the set as flashcards; Writing mode:
                        // free handwriting practice over the set (as before).
                        if (uiState.appMode == AppMode.READING) {
                            viewModel.openReadingFlashcardsForSet(id)
                        } else {
                            viewModel.practiceSet(id)
                        }
                    },
                    onGenerateStrongKanaSet = viewModel::generateStrongKanaWordSet,
                    libraryCategories = uiState.libraryCategories,
                    onToggleCategory = viewModel::toggleLibraryCategory,
                    onClearCategories = viewModel::clearLibraryCategories,
                    setsSortKey = uiState.setsSortKey,
                    onSetsSortSelected = viewModel::setSetsSort,
                    openSetsManagerSignal = uiState.pendingOpenSetsManager,
                    onConsumeOpenSetsManager = viewModel::consumeOpenSetsManager,
                    leaveRequested = uiState.kanaRequest != null,
                    onLeave = viewModel::openRequestedKana,
                    onStay = viewModel::dropKanaRequest,
                    onSpeak = viewModel::speakTts,
                    ttsStatus = uiState.ttsStatus,
                )
            }

            Route.PRACTICE -> {
                // Free practice is a "detail" screen: hardware Back returns to
                // the Library rather than exiting the app.
                BackHandler { viewModel.openLibrary() }
                key(uiState.widgetOpens) {
                    PracticeContent(
                        uiState = uiState,
                        canvasState = canvasState,
                        viewModel = viewModel,
                    )
                }
            }
        }

            // The widget was tapped during a quiz. Stays up until answered, also
            // when the countdown ends the quiz meanwhile.
            if (uiState.kanaRequest?.askToExitQuiz == true) {
                if (uiState.quiz?.kind == QuizKind.READING) {
                    ExitReadingQuizDialog(viewModel::dropKanaRequest, viewModel::openRequestedKana)
                } else {
                    ExitWritingQuizDialog(viewModel::dropKanaRequest, viewModel::openRequestedKana)
                }
            }

            // Update-available overlay — a Dialog window, so it floats over any
            // branch above (incl. the opening/home screen where it usually appears).
            uiState.storageError?.let { message ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Storage problem") },
                    text = { Text(message) },
                    confirmButton = {
                        TextButton(onClick = { viewModel.resolveStorageError(true) }) { Text("Retry") }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.resolveStorageError(false) }) { Text("Dismiss") }
                    },
                )
            }
            UpdateDialog(
                state = uiState.updateState,
                onUpdate = viewModel::startUpdate,
                onRetry = viewModel::retryUpdate,
                onLater = viewModel::dismissUpdate,
                onSkip = viewModel::skipUpdate,
            )
        }
    }
}

/** The one screen showing, in priority order (see [route]). */
private enum class Route { LOADING, ERROR, OPENING, QUIZ, FLASHCARDS, LIBRARY, PRACTICE }

private val PracticeUiState.route: Route
    get() = when {
        isLoading && (appMode != null || kanaRequest != null) -> Route.LOADING
        errorMessage != null -> Route.ERROR
        appMode == null -> Route.OPENING
        quiz != null -> Route.QUIZ
        readingFlashcard != null -> Route.FLASHCARDS
        isLibraryShowing -> Route.LIBRARY
        else -> Route.PRACTICE
    }

private const val ScreenFadeMillis = 150

/** The chip strip below the writing squares. */
internal val FooterStripHeight = 44.dp

@Composable
private fun PracticeContent(
    uiState: PracticeUiState,
    canvasState: CanvasState,
    viewModel: PracticeViewModel,
) {
    val character = uiState.currentCharacter
    val activeWord = uiState.freeWord
    val view = LocalView.current
    // One per sheet, so Again and Next end it at once.
    val replay = remember(uiState.canvasClearKey) { ReplayState() }
    val correctStrokes = if (uiState.freeSubmitted) uiState.deck.correctStrokes(uiState.canvasGlyphs) else null

    // Ink for the active theme (dark mode keeps its own ink; see PracticeScreen).
    val activeInkColor = Color(
        if (LocalKanaColors.current.isDark) uiState.brushInkColorDark else uiState.brushInkColor,
    )

    // The guide panel and action bar hold text that grows with the system
    // font scale, but their 25%/10% height shares were hand-tuned at scale 1
    // — grow both with the font (weights are relative, so the canvas simply
    // absorbs the difference) instead of letting the panel texts clip.
    val fontGrow = fontScaleFraction(1.4f)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Short screens (a 360dp-wide compact phone gives ~700dp of content
        // height vs ~890 on the tuning device) starve the 25% guide panel
        // until its headline glyph shrinks to a sliver. Give the panel a
        // bigger share there — the canvas is width-bound (square cells), so
        // on those same screens its 65% slot has spare white space to give.
        val panelBoost = if (maxHeight < 760.dp) 1.25f else 1f
    Column(modifier = Modifier.fillMaxSize()) {
        CharacterGuidePanel(
            character = character,
            positionLabel = uiState.practicePositionLabel,
            word = activeWord,
            wordCharacters = activeWord?.let(uiState::wordUnitCharacters) ?: emptyList(),
            pronunciation = activeWord?.let(uiState::pronunciationOf),
            onOpenLibrary = viewModel::openLibrary,
            isGridEnabled = uiState.isGridEnabled,
            onToggleGrid = viewModel::toggleGrid,
            isGhostEnabled = uiState.isGhostEnabled,
            onToggleGhost = viewModel::toggleGhost,
            practiceLayout = uiState.practiceLayout,
            onSelectLayout = viewModel::setPracticeLayout,
            onSpeak = viewModel::speakTts,
            ttsStatus = uiState.ttsStatus,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.25f * fontGrow * panelBoost),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.65f),
        ) {
            // Advisory quality readout lives in a RESERVED strip inside the
            // paper card, above the writing square — empty until Submit
            // (fixed height, so the grid never moves under already-drawn
            // ink). A scored WHOLE WORD fills it with the per-kana chips
            // (its coaching goes below the squares and its average in the
            // footer); a single character, or a one-kana word, shows the
            // one feedback card. Scoring OFF ⇒ nothing
            // ever fills the strip, so it isn't reserved at all.
            val wordScores = uiState.lastWordScores
            val isWordSheet = uiState.canvasGlyphs.size > 1
            // The footer strip below the writing square is reserved when there
            // is something to say there: a "Looks different in print"
            // divergence or a memory hint ("How to remember"), and on every
            // scored sheet, for a word's average and the replay's legend.
            val footerUnits = activeWord?.let(uiState::wordUnitCharacters)
                ?: listOfNotNull(character)
            val hasDivergence = footerUnits.any {
                PrintDivergence.noteFor(it.character) != null
            }
            val hasMnemonic = uiState.mnemonicsEnabled && footerUnits.any {
                KanaMnemonics.mnemonicFor(it.character) != null
            }
            // A special-kana note (ー, small tsu, small vowels, ん, を): the
            // "this isn't an ordinary syllable" chip.
            val hasSpecial = footerUnits.any {
                SpecialKana.noteFor(it.character) != null
            }
            // The active word's kanji spelling, if any — the informative-only
            // "see the kanji" chip (opt-in via the Kanji-reference toggle; never
            // applies to single-character practice).
            val hasKanji = uiState.kanjiHintsEnabled && activeWord?.kanji != null
            val scoredSheet = uiState.isScoredSheet
            val hasFooterChip = hasDivergence || hasMnemonic || hasSpecial || hasKanji
            TracingCanvas(
                inputEnabled = !uiState.freeSubmitted,
                canvasState = canvasState,
                characters = uiState.canvasGlyphs,
                showGrid = uiState.isGridEnabled,
                showGhost = uiState.isGhostEnabled,
                layout = uiState.practiceLayout,
                inkColor = activeInkColor,
                brushEffect = uiState.brushEffect,
                // Writing always traces the handwritten (KanjiVG) ghost — the
                // form you actually write, coherent with the demo and scorer.
                characterForm = CharacterForm.HANDWRITTEN,
                glyphStrokes = uiState.canvasGhostStrokes,
                headerHeight = when {
                    !scoredSheet -> 0.dp
                    isWordSheet -> rememberWordChipStripHeight()
                    else -> 84.dp
                },
                header = {
                    if (isWordSheet && wordScores != null) {
                        WordScoreChips(
                            glyphs = uiState.canvasGlyphs,
                            scores = wordScores,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        val single = wordScores?.singleOrNull()
                        (uiState.lastScore ?: single?.score)?.let { score ->
                            ScoreFeedbackCard(
                                score = score,
                                glyph = uiState.lastScoredCharacter ?: single?.glyph,
                            )
                        }
                    }
                },
                notesMinHeight = if (isWordSheet && scoredSheet) WordCoachingMinHeight else 0.dp,
                scoredReserve = if (isWordSheet && !scoredSheet && uiState.scoringMode != ScoringMode.OFF) {
                    rememberWordChipStripHeight() + WordCoachingMinHeight +
                        if (hasFooterChip) 0.dp else FooterStripHeight
                } else {
                    0.dp
                },
                notes = if (isWordSheet && wordScores != null) {
                    { WordCoachingList(wordScores) }
                } else {
                    null
                },
                // Reserved strip BELOW the square: the divergence chip (and,
                // after a word submit, the word average — they share it, the
                // average taking precedence). Reserved structurally so the
                // chip can never overlap the square's border (it did when it
                // floated on whatever margin was left).
                footerHeight = if (hasFooterChip || scoredSheet) {
                    FooterStripHeight
                } else {
                    0.dp
                },
                footer = {
                    val avg = uiState.lastWordAverage
                    if (wordScores != null && avg == null) {
                        Text(if (uiState.incompleteWord) "Incomplete · ${wordScores.size} scored" else "Reference unavailable")
                    } else if (isWordSheet && wordScores != null && avg != null) {
                        WordAverageCard(
                            average = avg,
                            scoredCount = wordScores.size,
                            totalCount = uiState.canvasGlyphs.size,
                        )
                    } else {
                        // A plain Row, NOT a FlowRow (whose overflow silently
                        // drops children on compact screens). At most one
                        // full-text pill fits a 360dp strip, so we keep a
                        // single anchor and collapse the rest to icon-only:
                        // the rare divergence warning wins the text, then the
                        // special-kana note, and the mnemonic chip is the
                        // first to shrink whenever anything else is present.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (hasMnemonic) {
                                MnemonicBadge(
                                    unitCharacters = footerUnits,
                                    iconOnly = hasDivergence || hasSpecial || hasKanji,
                                    mnemonicChoices = uiState.mnemonicChoices,
                                    onChoose = viewModel::chooseMnemonic,
                                    customs = CustomMnemonicStore(
                                        byGlyph = uiState.customMnemonics,
                                        onAdd = viewModel::addCustomMnemonic,
                                        onDelete = viewModel::deleteCustomMnemonic,
                                    ),
                                )
                            }
                            SpecialKanaBadge(
                                unitCharacters = footerUnits,
                                iconOnly = hasDivergence,
                            )
                            if (hasKanji) {
                                KanjiBadge(
                                    kanji = activeWord?.kanji,
                                    reading = activeWord?.kana.orEmpty(),
                                    meaning = activeWord?.meaning.orEmpty(),
                                    kanjiUsage = activeWord?.kanjiUsage,
                                    otherForms = activeWord?.otherKanjiForms ?: emptyList(),
                                    // Tighter padding when other chips share the row.
                                    compact = hasDivergence || hasSpecial,
                                )
                            }
                            PrintDivergenceBadge(
                                unitCharacters = footerUnits,
                                modifier = Modifier.weight(1f, fill = false),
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

        // Free practice: two-step Submit→Next (mirrors the quiz). "Again"
        // rewrites the same character/word; Next advances to the next.
        FreePracticeActionBar(
            hasInk = canvasState.hasInk,
            submitted = uiState.freeSubmitted,
            // Next cycles the deck: a character deck, or a word queue (>1
            // word — library word taps now load the whole word list). A lone
            // word (a word out of scope, or a 1-word set) has nothing to
            // advance to, so it stays a single repeating sheet.
            canAdvance = if (uiState.freeWord != null) {
                uiState.freeWords.size > 1
            } else {
                uiState.freeCharacters.isNotEmpty()
            },
            // Any multi-copy 2×2/3×3 sheet — character OR word — is a
            // repetition worksheet (Clear·Next, no Submit/scoring); scoring
            // is a 1×1-only feature, so only the SINGLE layout keeps the
            // Submit two-step.
            repetitionMode = uiState.practiceLayout != PracticeLayout.SINGLE,
            // Scoring Off (Options → "Score my writing" = Off) drops
            // the Submit/score step, leaving just Undo · Clear · Next.
            scoringEnabled = uiState.scoringMode != ScoringMode.OFF,
            canUndo = canvasState.canUndo,
            onUndo = { canvasState.undoLastStroke() },
            onClear = { canvasState.clear() },
            onSubmit = {
                view.confirmHaptic()
                viewModel.freeSubmit(
                    canvasState.submittedSession(),
                    canvasState.lastCell,
                    canvasState.kanaCellRects,
                )
            },
            onRetry = viewModel::freeRetry,
            onReplay = correctStrokes?.let { correct ->
                { replay.start(canvasState, uiState.canvasGlyphs, correct) }
            },
            onNext = viewModel::advanceToNextCharacter,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.10f * fontGrow),
        )
    }
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * The in-app update flow, rendered as a dialog window (so it floats over whatever
 * screen is showing). [UpdateState.Idle]/[UpdateState.Checking]/
 * [UpdateState.UpToDate]/[UpdateState.Installing] render nothing. See
 * [com.hive.hiragana.domain.update.AppUpdater].
 */
@Composable
private fun UpdateDialog(
    state: UpdateState,
    onUpdate: () -> Unit,
    onRetry: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
) {
    when (state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = onLater,
            title = { Text("Update available") },
            text = {
                // Release notes come from GitHub with no length limit, and an
                // AlertDialog's text slot clips rather than scrolls.
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Version ${state.info.versionName} is ready to install.")
                    if (state.info.notes.isNotBlank()) {
                        Text(
                            text = state.info.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Calm the sideload-install scare: Android/Play Protect shows a
                    // security warning for apps not from the Play Store. Tell the
                    // user up front so "Install anyway" reads as expected, not alarming.
                    Text(
                        text = "Heads up: Android may show a security warning. Tap " +
                            "\"More details\", then \"Install anyway\". That's expected " +
                            "for apps installed outside the Play Store.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = onUpdate) { Text("Update") } },
            dismissButton = {
                Row {
                    TextButton(onClick = onSkip) { Text("Skip this version") }
                    TextButton(onClick = onLater) { Text("Later") }
                }
            },
        )

        is UpdateState.Downloading -> AlertDialog(
            // Non-cancellable while downloading (tapping outside / Back does nothing).
            onDismissRequest = {},
            title = { Text("Downloading update") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Version ${state.info.versionName} · ${state.percent}%")
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {},
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = onLater,
            title = { Text("Update failed") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onRetry) { Text("Try again") } },
            dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
        )

        UpdateState.Idle,
        UpdateState.Checking,
        UpdateState.Installing,
        UpdateState.UpToDate -> Unit
    }
}

/**
 * Keeps the drawing state alive across Activity recreation. It holds no deck
 * or session state (that's [PracticeViewModel]'s); it only outlives the
 * composition, which is what [CanvasState] needs. Process death still drops
 * the ink, as it drops the current character.
 */
private class CanvasStateHolder : ViewModel() {
    val canvasState = CanvasState()

    /** The canvasClearKey this holder last cleared for, or null if none yet. */
    var clearedForKey: Int? = null
}
