package com.hive.hiragana.presentation.viewmodels

import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import com.hive.hiragana.domain.update.UpdateHandoffException
import com.hive.hiragana.domain.update.UpdateState
import com.hive.hiragana.domain.model.DefaultSetSpec
import com.hive.hiragana.domain.audio.PronunciationPlayer
import com.hive.hiragana.domain.audio.VoiceStatus
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.matching.MatchTile
import com.hive.hiragana.domain.matching.MatchTileState
import com.hive.hiragana.domain.model.AppMode
import com.hive.hiragana.domain.model.AppearanceMode
import com.hive.hiragana.domain.model.CharacterForm
import com.hive.hiragana.domain.model.CUSTOM_MNEMONIC_STORY_MAX
import com.hive.hiragana.domain.model.CUSTOM_MNEMONIC_TITLE_MAX
import com.hive.hiragana.domain.model.Grade
import com.hive.hiragana.domain.model.KanaMnemonic
import com.hive.hiragana.domain.model.ReadingProgress
import com.hive.hiragana.domain.repository.ReadingProgressRepository
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.PracticeAttempt
import com.hive.hiragana.domain.model.PracticeLayout
import com.hive.hiragana.domain.model.Script
import com.hive.hiragana.domain.model.StrokeDefinition
import com.hive.hiragana.domain.model.StrokeFrame
import com.hive.hiragana.domain.model.VocabularyProgress
import com.hive.hiragana.domain.model.VocabularyWord
import com.hive.hiragana.domain.model.PracticeSet
import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.domain.repository.CharacterRepository
import com.hive.hiragana.domain.repository.HandwritingRecognizer
import com.hive.hiragana.domain.repository.PersonalBestRepository
import com.hive.hiragana.domain.repository.PracticeRepository
import com.hive.hiragana.domain.repository.PracticeSetRepository
import com.hive.hiragana.domain.repository.RecognizerStrokePoint
import com.hive.hiragana.domain.repository.SettingsRepository
import com.hive.hiragana.domain.update.AppUpdater
import com.hive.hiragana.domain.update.UpdateInfo
import com.hive.hiragana.domain.repository.VocabularyRepository
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.domain.scoring.CharacterScoreSummary
import com.hive.hiragana.drawing.canvas.BrushEffect
import com.hive.hiragana.domain.scoring.RecognitionResult
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.drawing.stroke.DrawingSession
import com.hive.hiragana.drawing.stroke.StrokePoint
import com.hive.hiragana.drawing.stroke.UserStroke
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The project's first [PracticeViewModel] tests. Focus: the durable-field
 * preservation that funnels through [PracticeUiState.rebuilt], where a code
 * review found bugs that no test caught (e.g. [startNextSession] dropping
 * scoringMode), plus the recognition-guard against a stale async score
 * clobbering the current glyph.
 *
 * These are pure-JVM unit tests: every Android dependency is faked, and
 * [viewModelScope]'s Main dispatcher is swapped for a StandardTestDispatcher
 * so coroutine work is deterministically drained with [advanceUntilIdle].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PracticeViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUpMain() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    // ---- fixtures --------------------------------------------------------

    /** A 2-char deck with valid reference stroke geometry so scoring can run. */
    private fun deck(): List<HiraganaCharacter> = listOf(
        character("a", "あ", frequency = 1),
        character("i", "い", frequency = 2),
    )

    private fun character(id: String, glyph: String, frequency: Int) = HiraganaCharacter(
        id = id,
        character = glyph,
        romaji = id,
        frequency = frequency,
        svgPath = "M0,0 L50,50",
        strokeImage = "$id.png",
        strokes = listOf("M0,0 L50,50"),
        viewBox = 109f,
        strokeAnimations = listOf(
            StrokeDefinition(
                order = 1,
                points = listOf(
                    StrokeFrame(x = 10f, y = 10f, time = 0L),
                    StrokeFrame(x = 90f, y = 90f, time = 100L),
                ),
            ),
        ),
    )

    /** A drawing session with one non-empty stroke, so scoring is enabled. */
    private fun inkSession(): DrawingSession = DrawingSession(
        strokes = mutableListOf(
            UserStroke(
                points = mutableListOf(
                    StrokePoint(x = 12f, y = 12f, pressure = 1f, timestamp = 0L),
                    StrokePoint(x = 88f, y = 88f, pressure = 1f, timestamp = 50L),
                ),
            ),
        ),
    )

    /**
     * A single 1×1 guide cell — the reference frame for FIT scoring, and the
     * signal that ONE glyph was written ONCE. Scoring only runs when this is
     * non-null (see [PracticeViewModel] recordAttempt / CanvasState.lastCell).
     */
    private fun cell(): CellRect = CellRect(left = 0f, top = 0f, size = 109f)

    private val fixedClock: Clock =
        Clock.fixed(Instant.ofEpochMilli(1_800_000_000_000L), ZoneOffset.UTC)

    private fun buildViewModel(
        characters: List<HiraganaCharacter> = deck(),
        recognizer: HandwritingRecognizer = FakeRecognizer(),
        updater: AppUpdater = FakeAppUpdater(),
        grading: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Main.immediate,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
        practiceRepository: FakePracticeRepository = FakePracticeRepository(),
        practiceSetRepository: FakePracticeSetRepository = FakePracticeSetRepository(),
        words: List<VocabularyWord> = emptyList(),
        ttsPlayer: PronunciationPlayer = FakePronunciationPlayer(),
        readingProgressRepository: ReadingProgressRepository = FakeReadingProgressRepository(),
        bests: FakePersonalBestRepository = FakePersonalBestRepository(),
        characterRepository: CharacterRepository = FakeCharacterRepository(characters),
    ) = PracticeViewModel(
        characterRepository = characterRepository,
        practiceRepository = practiceRepository,
        vocabularyRepository = FakeVocabularyRepository(words),
        settingsRepository = settings,
        practiceSetRepository = practiceSetRepository,
        readingProgressRepository = readingProgressRepository,
        personalBestRepository = bests,
        handwritingRecognizer = recognizer,
        ttsPlayer = ttsPlayer,
        appUpdater = updater,
        elapsedTime = { dispatcher.scheduler.currentTime },
        scoringDispatcher = grading,
        clock = fixedClock,
    )

    // ---- tests -----------------------------------------------------------

    /**
     * A scope-setter rebuild ([setActiveScript]) must preserve scoringMode.
     * Exercises the shared [PracticeUiState.rebuilt] helper.
     */
    @Test
    fun `scoringMode survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setScoringMode(ScoringMode.OFF)
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(ScoringMode.OFF, vm.uiState.value.scoringMode)
        assertEquals(Script.KATAKANA, vm.uiState.value.activeScript)
    }

    /**
     * scoringMode is preserved when free practice re-scopes (via
     * [practiceCharacter] here it just needs to survive a state change). The
     * durable-field rebuild used by the scope setters must not drop it.
     */
    @Test
    fun `scoringMode survives entering free practice`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setScoringMode(ScoringMode.OFF)
        vm.practiceCharacter(deck().first())
        advanceUntilIdle()
        assertEquals(SessionPhase.FREE, vm.uiState.value.phase)
        assertEquals(ScoringMode.OFF, vm.uiState.value.scoringMode)
    }

    /**
     * The brush effect persists and, because it bakes different stroke
     * geometry, switching it clears the sheet (bumps [canvasClearKey]).
     */
    @Test
    fun `setBrushEffect persists and clears the sheet`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        val before = vm.uiState.value.canvasClearKey
        vm.setBrushEffect(BrushEffect.CALLIGRAPHY)

        assertEquals(BrushEffect.CALLIGRAPHY, vm.uiState.value.brushEffect)
        assertEquals(BrushEffect.CALLIGRAPHY, settings.getBrushEffect())
        assertEquals(before + 1, vm.uiState.value.canvasClearKey)
    }

    /**
     * The TTS voice status is fed once by a status collector and never
     * re-emits (StateFlow conflates equal values), so a scope-setter rebuild
     * MUST carry it — otherwise audio greys out permanently after any
     * script/opt-in change. Regression guard for the rebuilt() drop.
     */
    @Test
    fun `ttsStatus survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel(ttsPlayer = FakePronunciationPlayer(VoiceStatus.READY))
        advanceUntilIdle()
        assertEquals(VoiceStatus.READY, vm.uiState.value.ttsStatus)

        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(VoiceStatus.READY, vm.uiState.value.ttsStatus)
    }

    /** The persisted brush effect must survive a scope-setter rebuild. */
    @Test
    fun `brushEffect survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setBrushEffect(BrushEffect.MARKER)
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(BrushEffect.MARKER, vm.uiState.value.brushEffect)
    }

    /** The sets-manager sort order persists and publishes into UI state. */
    @Test
    fun `setSetsSort persists and updates state`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(null, vm.uiState.value.setsSortKey)
        vm.setSetsSort("NEWEST")

        assertEquals("NEWEST", vm.uiState.value.setsSortKey)
        assertEquals("NEWEST", settings.getSetsSortKey())
    }

    /** The persisted sets sort must survive a scope-setter rebuild. */
    @Test
    fun `setsSortKey survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setSetsSort("SCORE_DESC")
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals("SCORE_DESC", vm.uiState.value.setsSortKey)
    }

    /** The auto-narrate toggle persists and publishes into UI state. */
    @Test
    fun `setAutoNarrate persists and updates state`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(false, vm.uiState.value.autoNarrateEnabled)
        vm.setAutoNarrate(true)

        assertEquals(true, vm.uiState.value.autoNarrateEnabled)
        assertEquals(true, settings.isAutoNarrateEnabled())
    }

    /** The persisted auto-narrate preference must survive a scope-setter rebuild. */
    @Test
    fun `autoNarrate survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setAutoNarrate(true)
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(true, vm.uiState.value.autoNarrateEnabled)
    }

    /** The appearance selector persists, publishes, and never clears the sheet. */
    @Test
    fun `setAppearance persists and updates state`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(AppearanceMode.LIGHT, vm.uiState.value.appearance)
        val clearKey = vm.uiState.value.canvasClearKey
        vm.setAppearance(AppearanceMode.DARK)

        assertEquals(AppearanceMode.DARK, vm.uiState.value.appearance)
        assertEquals(AppearanceMode.DARK, settings.getAppearance())
        // A theme flip recolors but never moves the sheet — no clear.
        assertEquals(clearKey, vm.uiState.value.canvasClearKey)
    }

    /** The persisted appearance must survive a scope-setter rebuild. */
    @Test
    fun `appearance survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setAppearance(AppearanceMode.DARK)
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(AppearanceMode.DARK, vm.uiState.value.appearance)
    }

    /** The dark ink persists and, like the light ink, never clears the sheet. */
    @Test
    fun `setBrushInkColorDark persists and does not clear the sheet`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(0xFFE9EAEC.toInt(), vm.uiState.value.brushInkColorDark)
        val clearKey = vm.uiState.value.canvasClearKey
        vm.setBrushInkColorDark(0xFF112233.toInt())

        assertEquals(0xFF112233.toInt(), vm.uiState.value.brushInkColorDark)
        assertEquals(0xFF112233.toInt(), settings.getBrushInkColorDark())
        assertEquals(clearKey, vm.uiState.value.canvasClearKey)
    }

    /** The persisted dark ink must survive a scope-setter rebuild. */
    @Test
    fun `brushInkColorDark survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setBrushInkColorDark(0xFF112233.toInt())
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(0xFF112233.toInt(), vm.uiState.value.brushInkColorDark)
    }

    /** The reading answer read-aloud toggle defaults ON, persists, and publishes into UI state. */
    @Test
    fun `setReadingAutoSpeak persists and updates state`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(true, vm.uiState.value.readingAutoSpeakEnabled)
        vm.setReadingAutoSpeak(false)

        assertEquals(false, vm.uiState.value.readingAutoSpeakEnabled)
        assertEquals(false, settings.isReadingAutoSpeakEnabled())
    }

    /** The persisted reading read-aloud preference must survive a scope-setter rebuild. */
    @Test
    fun `readingAutoSpeak survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setReadingAutoSpeak(false)
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(false, vm.uiState.value.readingAutoSpeakEnabled)
    }

    /** Beginner mode defaults off, persists, and survives a scope-setter rebuild. */
    @Test
    fun `setBeginnerMode persists and survives a rebuild`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(false, vm.uiState.value.beginnerMode)
        vm.setBeginnerMode(true)
        assertEquals(true, vm.uiState.value.beginnerMode)
        assertEquals(true, settings.isBeginnerMode())

        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()
        assertEquals(true, vm.uiState.value.beginnerMode)
    }

    /**
     * The memory-hints toggle defaults ON, persists, publishes into UI state,
     * and clears the sheet (the chip lives in the paper card's reserved footer
     * strip, so the strip layout changes — same rule as a brush-effect change).
     */
    @Test
    fun `setMnemonicsEnabled persists and clears the sheet`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        assertEquals(true, vm.uiState.value.mnemonicsEnabled)
        val clearKey = vm.uiState.value.canvasClearKey
        vm.setMnemonicsEnabled(false)

        assertEquals(false, vm.uiState.value.mnemonicsEnabled)
        assertEquals(false, settings.isMnemonicsEnabled())
        assertEquals(clearKey + 1, vm.uiState.value.canvasClearKey)
    }

    /** The persisted memory-hints preference must survive a scope-setter rebuild. */
    @Test
    fun `mnemonicsEnabled survives a scope-setter rebuild`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setMnemonicsEnabled(false)
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()

        assertEquals(false, vm.uiState.value.mnemonicsEnabled)
    }

    /**
     * Promoting a mnemonic alternate persists per kana, clears back to the
     * default with null, and survives a scope-setter rebuild.
     */
    @Test
    fun `chooseMnemonic persists per kana and survives a rebuild`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        vm.chooseMnemonic("あ", "ANTENNA")
        assertEquals("ANTENNA", vm.uiState.value.mnemonicChoices["あ"])
        assertEquals("ANTENNA", settings.getMnemonicChoices()["あ"])

        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()
        assertEquals("ANTENNA", vm.uiState.value.mnemonicChoices["あ"])

        vm.chooseMnemonic("あ", null)
        assertEquals(false, vm.uiState.value.mnemonicChoices.containsKey("あ"))
        assertEquals(false, settings.getMnemonicChoices().containsKey("あ"))
    }

    /**
     * Adding a custom mnemonic stores it (title uppercased + clamped), promotes
     * it to the kana's default, survives a rebuild, and deleting it restores
     * the built-in default.
     */
    @Test
    fun `add and delete custom mnemonic`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        vm.addCustomMnemonic("あ", "my apple", "It looks like an apple to me.")
        val saved = vm.uiState.value.customMnemonics["あ"]!!.single()
        assertEquals("MY APPLE", saved.keyword)          // uppercased
        assertEquals("It looks like an apple to me.", saved.story)
        assertEquals("MY APPLE", vm.uiState.value.mnemonicChoices["あ"])  // now default
        assertEquals("MY APPLE", settings.getCustomMnemonics()["あ"]!!.single().keyword)

        // Survives a scope-setter rebuild.
        vm.setActiveScript(Script.KATAKANA)
        advanceUntilIdle()
        assertEquals("MY APPLE", vm.uiState.value.customMnemonics["あ"]!!.single().keyword)

        // Blank input is ignored.
        vm.addCustomMnemonic("あ", "   ", "   ")
        assertEquals(1, vm.uiState.value.customMnemonics["あ"]!!.size)

        // Delete removes it and clears the (now-dangling) default choice.
        vm.deleteCustomMnemonic("あ", "MY APPLE")
        assertEquals(false, vm.uiState.value.customMnemonics.containsKey("あ"))
        assertEquals(false, vm.uiState.value.mnemonicChoices.containsKey("あ"))
        assertEquals(false, settings.getCustomMnemonics().containsKey("あ"))
    }

    /** A custom title/description longer than the limits is clamped when stored. */
    @Test
    fun `custom mnemonic is clamped to the character limits`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.addCustomMnemonic("い", "x".repeat(100), "y".repeat(500))
        val saved = vm.uiState.value.customMnemonics["い"]!!.single()
        assertEquals(CUSTOM_MNEMONIC_TITLE_MAX, saved.keyword.length)
        assertEquals(CUSTOM_MNEMONIC_STORY_MAX, saved.story.length)
    }

    /**
     * A stale recognition result for a previous glyph must not clobber the
     * current glyph's score. Two FREE submits (A then B) each launch a
     * recognition coroutine that suspends on a per-target deferred we control;
     * completing A's deferred AFTER B was submitted must leave lastScore labelled
     * with B, because the guard only refines when `lastScoredCharacter == target`.
     */
    @Test
    fun `stale recognition does not clobber current glyph score`() = runTest(dispatcher) {
        val recognizer = ControllableRecognizer()
        // FORM is fine (default); scoring just has to be enabled so a
        // recognition coroutine is launched at all.
        val vm = buildViewModel(recognizer = recognizer)
        advanceUntilIdle()

        // Enter FREE over the whole deck (あ at index 0).
        vm.practiceCharacter(deck().first())
        advanceUntilIdle()
        assertEquals("あ", vm.uiState.value.currentCharacter?.character)

        // Submit A (あ) — synchronous geometry sets lastScore/-Character to あ,
        // recognition for あ is now suspended. A real 1×1 cell is required for
        // scoring to run at all (the multi-cell gate).
        vm.freeSubmit(inkSession(), cell())
        advanceUntilIdle()
        assertEquals("あ", vm.uiState.value.lastScoredCharacter)

        // Advance to index 1 (い); this clears the feedback, so submit B refreshes it.
        vm.advanceToNextCharacter()
        advanceUntilIdle()
        assertEquals("い", vm.uiState.value.currentCharacter?.character)

        // Submit B (い) — geometry sets lastScore/-Character to い; recognition
        // for い is now suspended too.
        vm.freeSubmit(inkSession(), cell())
        advanceUntilIdle()
        assertEquals("い", vm.uiState.value.lastScoredCharacter)
        val scoreForB = vm.uiState.value.lastScore
        assertNotNull(scoreForB)

        // Now A's recognition finally resolves — the stale result. Because
        // lastScoredCharacter is い (B), the guard must reject the update.
        recognizer.complete("あ", RecognitionResult(recognized = true, rank = 0, topCandidate = "あ"))
        advanceUntilIdle()

        assertEquals("い", vm.uiState.value.lastScoredCharacter)
        // Still B's score object — A's late recognition did not overwrite it.
        assertEquals(scoreForB, vm.uiState.value.lastScore)

        // Let B's recognition drain so the test doesn't leak a suspended coroutine.
        recognizer.complete("い", RecognitionResult.UNAVAILABLE)
        advanceUntilIdle()
    }

    // ---- launch behavior -------------------------------------------------

    /**
     * A cold start drops straight into FREE practice (no graded SRS session) on
     * a character from the scoped deck when the last-used Library section was
     * Characters (the default).
     */
    @Test
    fun `launch enters free practice on a character by default`() = runTest(dispatcher) {
        val vm = buildViewModel() // librarySection defaults to 0 (Characters)
        advanceUntilIdle()
        // Launch now shows the opening screen; picking Writing enters free practice.
        vm.setAppMode(AppMode.WRITING)

        val state = vm.uiState.value
        assertEquals(SessionPhase.FREE, state.phase)
        assertTrue(state.freeCharacters.isNotEmpty())
        assertTrue(state.freeWords.isEmpty())
        assertNull(state.freeWord)
        // The random start index must be a valid position in the free deck.
        assertNotNull(state.currentCharacter)
    }

    /**
     * Entering the Writing track lands on the Library (so the learner picks what
     * to practice) rather than dropping straight onto a random character. A
     * free-practice item is still set up underneath so a Library tap flows
     * straight into practice.
     */
    @Test
    fun `entering writing lands on the library`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.setAppMode(AppMode.WRITING)

        val state = vm.uiState.value
        assertTrue(state.isLibraryOpen)
        assertEquals(SessionPhase.FREE, state.phase)
        assertNotNull(state.currentCharacter)
    }

    /**
     * Leaving the Writing Library (Back or its arrow, both [goToOpening]) shows
     * the opening screen, not the tracing sheet set up underneath. Picking
     * Writing again lands on the Library once more.
     */
    @Test
    fun `leaving the writing library returns to the opening screen`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.setAppMode(AppMode.WRITING)

        vm.goToOpening()

        assertNull(vm.uiState.value.appMode)
        assertFalse(vm.uiState.value.isLibraryOpen)

        vm.setAppMode(AppMode.WRITING)

        assertEquals(AppMode.WRITING, vm.uiState.value.appMode)
        assertTrue(vm.uiState.value.isLibraryOpen)
    }

    /**
     * When the last-used section was Words, a cold start resumes free practice
     * on a random word, with the whole scoped word list loaded so Next cycles.
     */
    @Test
    fun `launch enters free practice on a word when last section was words`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        settings.sectionPref = 1 // Words
        val vm = buildViewModel(settings = settings, words = listOf(aiWord()))
        advanceUntilIdle()
        vm.setAppMode(AppMode.WRITING)

        val state = vm.uiState.value
        assertEquals(SessionPhase.FREE, state.phase)
        assertNotNull(state.freeWord)
        assertEquals("あい", state.freeWord?.kana)
        assertTrue(state.freeWords.isNotEmpty())
        assertTrue(state.freeCharacters.isEmpty())
    }

    /**
     * Words section but no words in scope: launch must not land on a blank
     * sheet — it falls back to a character.
     */
    @Test
    fun `launch falls back to a character when the words section is empty`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        settings.sectionPref = 1 // Words, but the fake vocab repo has none
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()
        vm.setAppMode(AppMode.WRITING)

        val state = vm.uiState.value
        assertEquals(SessionPhase.FREE, state.phase)
        assertTrue(state.freeCharacters.isNotEmpty())
        assertNull(state.freeWord)
    }

    /**
     * The Sets tab (section 2) has no single item to resume, so a cold start
     * with it as the last section falls back to a character — even with words
     * in scope — rather than landing on a blank sheet.
     */
    @Test
    fun `launch falls back to a character when last section was the sets tab`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        settings.sectionPref = 2 // Sets
        val vm = buildViewModel(settings = settings, words = listOf(aiWord()))
        advanceUntilIdle()
        vm.setAppMode(AppMode.WRITING)

        val state = vm.uiState.value
        assertEquals(SessionPhase.FREE, state.phase)
        assertTrue(state.freeCharacters.isNotEmpty())
        assertNull(state.freeWord)
    }

    /** Selecting the Sets tab persists (index 2) and publishes into UI state. */
    @Test
    fun `setLibrarySection persists the sets tab`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        vm.setLibrarySection(2)

        assertEquals(2, vm.uiState.value.librarySection)
        assertEquals(2, settings.getLibrarySection())
    }

    /**
     * [PracticeViewModel.generateStrongKanaWordSet] creates a Word set of exactly
     * the words whose every kana is mastered (85+ in BOTH writing and reading).
     * ねこ (both ね/こ mastered) is included; いぬ (い/ぬ unscored) is excluded.
     */
    @Test
    fun `generateStrongKanaWordSet builds a set from mastered kana`() = runTest(dispatcher) {
        val summaries = listOf(
            CharacterScoreSummary("ね", attempts = 3, avgForm = 90, bestForm = 92, avgFit = null, bestFit = null),
            CharacterScoreSummary("こ", attempts = 3, avgForm = 88, bestForm = 90, avgFit = null, bestFit = null),
        )
        val reading = listOf(
            ReadingProgress("ね", mcqAttempts = 10, mcqCorrect = 9, typeAttempts = 0, typeCorrect = 0),
            ReadingProgress("こ", mcqAttempts = 10, mcqCorrect = 9, typeAttempts = 0, typeCorrect = 0),
        )
        val vm = buildViewModel(
            settings = FakeSettingsRepository().apply { seededDefaults = true },
            words = listOf(
                VocabularyWord.fromKana("ねこ", "cat"),
                VocabularyWord.fromKana("いぬ", "dog"),
            ),
            practiceRepository = FakePracticeRepository(summaries = summaries),
            readingProgressRepository = FakeReadingProgressRepository(reading),
        )
        advanceUntilIdle()

        vm.generateStrongKanaWordSet()
        advanceUntilIdle()

        val sets = vm.uiState.value.practiceSets
        assertEquals(1, sets.size)
        assertEquals(PracticeSetType.WORDS, sets.first().type)
        assertEquals(listOf("ねこ"), sets.first().members)
    }

    /**
     * With no mastered kana, [PracticeViewModel.generateStrongKanaWordSet]
     * creates nothing and surfaces a one-shot guidance message.
     */
    @Test
    fun `generateStrongKanaWordSet with no mastery shows a message and no set`() = runTest(dispatcher) {
        val vm = buildViewModel(
            settings = FakeSettingsRepository().apply { seededDefaults = true },
            words = listOf(VocabularyWord.fromKana("ねこ", "cat")),
        )
        advanceUntilIdle()

        vm.generateStrongKanaWordSet()
        advanceUntilIdle()

        assertEquals(0, vm.uiState.value.practiceSets.size)
        assertNotNull(vm.uiState.value.transientMessage)
    }

    /**
     * The Library category filter is VM-backed so it survives leaving the
     * Library (a practice tap rebuilds state). Toggling adds/removes; entering
     * free practice preserves it; switching script clears it.
     */
    @Test
    fun `library category filter toggles, persists across rebuild, and clears on script switch`() =
        runTest(dispatcher) {
            val vm = buildViewModel(words = listOf(VocabularyWord.fromKana("ねこ", "cat")))
            advanceUntilIdle()

            vm.toggleLibraryCategory("body")
            vm.toggleLibraryCategory("food")
            assertEquals(listOf("body", "food"), vm.uiState.value.libraryCategories)

            vm.toggleLibraryCategory("body") // remove one
            assertEquals(listOf("food"), vm.uiState.value.libraryCategories)

            // A practice tap rebuilds state — the filter must survive it.
            vm.practiceCharacter(deck().first())
            advanceUntilIdle()
            assertEquals(listOf("food"), vm.uiState.value.libraryCategories)

            // Switching script clears it (categories are hiragana-only).
            vm.setActiveScript(Script.KATAKANA)
            advanceUntilIdle()
            assertEquals(emptyList<String>(), vm.uiState.value.libraryCategories)
        }

    /**
     * Closing a quiz that was launched from a saved set raises the one-shot so
     * the Library reopens on the Sets tab; consuming it clears the shot.
     */
    @Test
    fun `closing a set-launched quiz raises and consumes the sets-tab signal`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.savePracticeSet("MySet", PracticeSetType.CHARACTERS, Script.HIRAGANA, listOf("あ"))
        advanceUntilIdle()
        val id = vm.uiState.value.practiceSets.first { it.name == "MySet" }.id

        vm.openQuiz(id)
        vm.closeQuiz()
        assertEquals(true, vm.uiState.value.pendingOpenSetsManager)

        vm.consumeOpenSetsManager()
        assertEquals(false, vm.uiState.value.pendingOpenSetsManager)
    }

    /**
     * From the reading-quiz summary, [PracticeViewModel.retryWrong] restarts the
     * quiz with only the items not answered correctly this round — the wrong AND
     * the skipped ones — and resets the per-item state. The correctly-answered
     * item is dropped.
     */
    @Test
    fun `retryWrong restarts with only the wrong and skipped items`() = runTest(dispatcher) {
        val vm = buildViewModel(
            characters = listOf(
                character("a", "あ", frequency = 1),
                character("i", "い", frequency = 2),
                character("u", "う", frequency = 3),
                character("e", "え", frequency = 4),
            ),
        )
        advanceUntilIdle()

        vm.openQuiz(kind = QuizKind.READING)
        vm.startQuiz()
        advanceUntilIdle()
        // A full 4-item reading quiz: one correct, one wrong, two skipped.
        assertEquals(4, vm.uiState.value.quiz!!.items.size)

        val correctKey = vm.uiState.value.quiz!!.current!!.key
        vm.readingResult(correct = true)
        vm.quizAdvance()
        vm.readingResult(correct = false)
        vm.quizAdvance()
        vm.quizAdvance() // skip
        vm.quizAdvance() // skip -> SUMMARY
        advanceUntilIdle()
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz!!.stage)

        vm.retryWrong()
        advanceUntilIdle()

        val quiz = vm.uiState.value.quiz!!
        assertEquals(QuizStage.RUNNING, quiz.stage)
        assertEquals(3, quiz.items.size) // 1 wrong + 2 skipped
        assertTrue(quiz.items.none { it.key == correctKey })
        assertEquals(0, quiz.index)
        assertTrue(quiz.results.isEmpty())
        assertTrue(quiz.submittedKeys.isEmpty())
        assertFalse(quiz.revealed)
    }

    /**
     * A reading quiz opens in the original recognition direction, so an
     * untouched setup card runs exactly the quiz it always did.
     */
    @Test
    fun `reading quiz defaults to the kana-to-romaji direction`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.openQuiz(kind = QuizKind.READING)

        assertEquals(ReadingDirection.KANA_TO_ROMAJI, vm.uiState.value.quiz!!.readingDirection)
    }

    /** The setup card's direction toggle flips the quiz round. */
    @Test
    fun `setReadingDirection switches the quiz to reverse`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.openQuiz(kind = QuizKind.READING)

        vm.setReadingDirection(ReadingDirection.ROMAJI_TO_KANA)

        assertEquals(ReadingDirection.ROMAJI_TO_KANA, vm.uiState.value.quiz!!.readingDirection)
    }

    /**
     * A reverse answer is recorded against the same item and the same two
     * tallies as a forward one — recognising and recalling a kana are two goes
     * at the same item, so they share its reading score (no schema split).
     * Typed reverse answers land in the TYPED tally, not the multiple-choice one.
     */
    @Test
    fun `a typed reverse answer records into the typed tally`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = buildViewModel(
            characters = listOf(character("a", "あ", 1)),
            readingProgressRepository = reading,
        )
        advanceUntilIdle()

        vm.openQuiz(kind = QuizKind.READING)
        vm.setReadingDirection(ReadingDirection.ROMAJI_TO_KANA)
        vm.setReadingAnswerStyle(ReadingAnswerStyle.TYPE)
        vm.startQuiz()
        advanceUntilIdle()

        vm.readingResult(correct = true)
        advanceUntilIdle()

        // Keyed by the kana, which is the item's identity in either direction.
        assertEquals(listOf(RecordedReading("あ", typed = true, correct = true)), reading.recorded)
    }

    /**
     * A retake keeps the direction. Without this the learner would be bounced
     * back to recognition halfway through drilling recall.
     */
    @Test
    fun `retryWrong preserves the reading direction`() = runTest(dispatcher) {
        val vm = buildViewModel(
            characters = listOf(character("a", "あ", 1), character("i", "い", 2)),
        )
        advanceUntilIdle()

        vm.openQuiz(kind = QuizKind.READING)
        vm.setReadingDirection(ReadingDirection.ROMAJI_TO_KANA)
        vm.startQuiz()
        advanceUntilIdle()
        vm.readingResult(correct = false)
        vm.quizAdvance()
        vm.readingResult(correct = false)
        vm.quizAdvance()
        advanceUntilIdle()
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz!!.stage)

        vm.retryWrong()
        advanceUntilIdle()

        val quiz = vm.uiState.value.quiz!!
        assertEquals(QuizStage.RUNNING, quiz.stage)
        assertEquals(ReadingDirection.ROMAJI_TO_KANA, quiz.readingDirection)
    }

    /**
     * Reverse multiple-choice distractors come from the whole quiz SOURCE, not
     * the drawn items — otherwise a short run could only ever offer its own few
     * kana as wrong answers. The pool is script-scoped for free, because it is
     * the same scoped deck the quiz pool itself is built from.
     */
    @Test
    fun `the distractor pool is the scoped deck for the default source`() = runTest(dispatcher) {
        val vm = buildViewModel(
            characters = listOf(
                character("a", "あ", 1),
                character("i", "い", 2),
                character("u", "う", 3),
            ),
        )
        advanceUntilIdle()

        assertEquals(listOf("あ", "い", "う"), vm.uiState.value.quizDistractorPool(null))
    }

    /** A set-sourced quiz distracts with that set's own members. */
    @Test
    fun `the distractor pool is the set members for a set source`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.savePracticeSet("Vowels", PracticeSetType.CHARACTERS, Script.HIRAGANA, listOf("あ", "い"))
        advanceUntilIdle()
        val id = vm.uiState.value.practiceSets.first { it.name == "Vowels" }.id

        assertEquals(listOf("あ", "い"), vm.uiState.value.quizDistractorPool(id))
    }

    /**
     * Forward multiple choice draws its readings from the SOURCE too. Before
     * this, options came from the drawn items, so "Retake the ones I missed" on
     * one missed item offered exactly one option to tap.
     */
    @Test
    fun `the reading pool is the scoped deck readings for the default source`() = runTest(dispatcher) {
        val vm = buildViewModel(
            characters = listOf(
                character("a", "あ", 1),
                character("i", "い", 2),
                character("u", "う", 3),
            ),
        )
        advanceUntilIdle()

        assertEquals(listOf("a", "i", "u"), vm.uiState.value.quizReadingPool(null))
    }

    /** A character set's reading pool is its own members' readings. */
    @Test
    fun `the reading pool is the set members readings for a character set`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.savePracticeSet("Vowels", PracticeSetType.CHARACTERS, Script.HIRAGANA, listOf("あ", "い"))
        advanceUntilIdle()
        val id = vm.uiState.value.practiceSets.first { it.name == "Vowels" }.id

        assertEquals(listOf("a", "i"), vm.uiState.value.quizReadingPool(id))
    }

    /** A word set's reading pool is its words' spaced romaji, matching the prompts. */
    @Test
    fun `the reading pool is the spaced romaji for a word set`() = runTest(dispatcher) {
        val vm = buildViewModel(
            words = listOf(VocabularyWord.fromKana("あい", "love")),
        )
        advanceUntilIdle()
        vm.savePracticeSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, listOf("あい"))
        advanceUntilIdle()
        val id = vm.uiState.value.practiceSets.first { it.name == "Words" }.id

        assertEquals(listOf("a i"), vm.uiState.value.quizReadingPool(id))
    }

    /**
     * From the writing-quiz summary, [PracticeViewModel.retryBelowScore] restarts
     * the quiz with only the items whose score was below the given cutoff. Scored
     * items count; genuinely-skipped items (no result) are excluded — they have no
     * score to be "under". A cutoff above every possible score picks all scored
     * items; per-item state resets like [startQuiz].
     */
    @Test
    fun `retryBelowScore restarts with only the scored-below-cutoff items`() = runTest(dispatcher) {
        val vm = buildViewModel(
            characters = listOf(
                character("a", "あ", frequency = 1),
                character("i", "い", frequency = 2),
                character("u", "う", frequency = 3),
                character("e", "え", frequency = 4),
            ),
        )
        advanceUntilIdle()

        vm.openQuiz(kind = QuizKind.WRITING)
        vm.startQuiz()
        advanceUntilIdle()
        assertEquals(4, vm.uiState.value.quiz!!.items.size)

        // Write (and score) the first two items; skip the last two.
        val firstKey = vm.uiState.value.quiz!!.current!!.key
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance()
        val secondKey = vm.uiState.value.quiz!!.current!!.key
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance()
        vm.quizAdvance() // skip
        vm.quizAdvance() // skip -> SUMMARY
        advanceUntilIdle()
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz!!.stage)
        // Both written items produced a headline; the skips did not.
        assertEquals(2, vm.uiState.value.quiz!!.results.size)

        // A cutoff above the max possible score (100) selects every scored item.
        vm.retryBelowScore(101)
        advanceUntilIdle()

        val quiz = vm.uiState.value.quiz!!
        assertEquals(QuizStage.RUNNING, quiz.stage)
        assertEquals(2, quiz.items.size) // the two scored items only
        assertEquals(setOf(firstKey, secondKey), quiz.items.map { it.key }.toSet())
        assertEquals(0, quiz.index)
        assertTrue(quiz.results.isEmpty())
        assertTrue(quiz.submittedKeys.isEmpty())
        assertFalse(quiz.revealed)
    }

    /**
     * A cutoff below every score selects nothing, so [retryBelowScore] is a no-op
     * and the quiz stays on the summary.
     */
    @Test
    fun `retryBelowScore with an unreachable cutoff is a no-op`() = runTest(dispatcher) {
        val vm = buildViewModel(
            characters = listOf(
                character("a", "あ", frequency = 1),
                character("i", "い", frequency = 2),
            ),
        )
        advanceUntilIdle()

        vm.openQuiz(kind = QuizKind.WRITING)
        vm.startQuiz()
        advanceUntilIdle()
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance()
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance() // -> SUMMARY
        advanceUntilIdle()
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz!!.stage)

        // No score can be below 1, so nothing qualifies.
        vm.retryBelowScore(1)
        advanceUntilIdle()
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz!!.stage)
    }

    // ---- default practice sets ------------------------------------------

    /**
     * On first launch (the seed latch is off) the built-in default practice
     * sets are seeded into the library in Room.
     */
    @Test
    fun `default sets seed once on first launch`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository().apply { seededDefaults = false }
        val sets = FakePracticeSetRepository()
        val vm = buildViewModel(settings = settings, practiceSetRepository = sets)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.practiceSets.isNotEmpty())
        assertFalse(settings.seededDefaults) // Room owns new seed markers.
    }

    /**
     * When the latch is already on (a subsequent launch, or a user who deleted
     * a default), nothing is re-seeded.
     */
    @Test
    fun `default sets do not re-seed when already seeded`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository().apply { seededDefaults = true }
        val sets = FakePracticeSetRepository()
        val vm = buildViewModel(settings = settings, practiceSetRepository = sets)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.practiceSets.isEmpty())
    }

    /**
     * Multi-copy 2×2/3×3 layouts are repetition worksheets, not scored
     * attempts. In FREE, [freeSubmit] is guarded off for a multi-cell character
     * (the UI shows Clear·Next there, never Submit): no score is produced and
     * the writing↔reviewing flag never flips.
     */
    @Test
    fun `multi-cell layout suppresses free-practice scoring`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        settings.setPracticeLayout(PracticeLayout.LARGE)
        val vm = buildViewModel(settings = settings)
        advanceUntilIdle()

        vm.practiceCharacter(deck().first())
        advanceUntilIdle()
        assertEquals(PracticeLayout.LARGE, vm.uiState.value.practiceLayout)
        assertEquals(SessionPhase.FREE, vm.uiState.value.phase)

        // A cell is passed, but the multi-cell guard short-circuits regardless.
        vm.freeSubmit(inkSession(), cell())
        advanceUntilIdle()
        assertNull(vm.uiState.value.lastScore)
        assertFalse(vm.uiState.value.freeSubmitted)
    }

    /**
     * The counterpart: a single character in the SINGLE layout with a real 1×1
     * cell still scores on Submit and enters the reviewing sub-state.
     */
    @Test
    fun `single-cell layout scores on submit`() = runTest(dispatcher) {
        val vm = buildViewModel() // default layout SINGLE
        advanceUntilIdle()

        vm.practiceCharacter(deck().first())
        advanceUntilIdle()

        vm.freeSubmit(inkSession(), cell())
        advanceUntilIdle()
        assertTrue(vm.uiState.value.freeSubmitted)
        assertNotNull(vm.uiState.value.lastScore)
    }

    /**
     * Changing the practice layout after a FREE submit must clear the pending
     * feedback (the submitted flag + score cards) along with the sheet — the
     * ghost cells move, so stale "Again·Next" chrome and a score card would
     * otherwise float over a freshly-blanked canvas.
     */
    @Test
    fun `changing layout clears pending free-practice feedback`() = runTest(dispatcher) {
        val vm = buildViewModel() // default layout SINGLE
        advanceUntilIdle()

        vm.practiceCharacter(deck().first())
        advanceUntilIdle()

        vm.freeSubmit(inkSession(), cell())
        advanceUntilIdle()
        assertTrue(vm.uiState.value.freeSubmitted)
        assertNotNull(vm.uiState.value.lastScore)

        vm.setPracticeLayout(PracticeLayout.LARGE)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.freeSubmitted)
        assertNull(vm.uiState.value.lastScore)
        assertNull(vm.uiState.value.lastScoredCharacter)
        assertNull(vm.uiState.value.lastWordScores)
        assertNull(vm.uiState.value.lastWordAverage)
    }

    /**
     * With scoring OFF, a FREE submit produces no headline and records no
     * attempt — the geometry/persistence path is skipped entirely, so nothing
     * lands in the practice repository.
     */
    @Test
    fun `free submit with scoring off records no attempt`() = runTest(dispatcher) {
        val practice = FakePracticeRepository()
        val settings = FakeSettingsRepository()
        settings.setScoringMode(ScoringMode.OFF)
        val vm = buildViewModel(settings = settings, practiceRepository = practice)
        advanceUntilIdle()

        vm.practiceCharacter(deck().first())
        advanceUntilIdle()

        vm.freeSubmit(inkSession(), cell())
        advanceUntilIdle()

        assertTrue(practice.recorded.isEmpty())
    }

    // ---- word (per-cell) scoring ----------------------------------------

    /** The word "あい" — both kana are in the deck, so it can be per-kana scored. */
    private fun aiWord(): VocabularyWord =
        VocabularyWord.fromKana(kana = "あい", meaning = "love")

    /** Two 109-wide guide cells side by side (one per kana of "あい"). */
    private fun twoCells(): List<CellRect> = listOf(
        CellRect(left = 0f, top = 0f, size = 109f),   // center (54.5, 54.5)
        CellRect(left = 120f, top = 0f, size = 109f), // center (174.5, 54.5)
    )

    /** A session with one stroke inside cell 0 and one inside cell 1. */
    private fun wordSession(): DrawingSession = DrawingSession(
        strokes = mutableListOf(
            UserStroke(
                points = mutableListOf(
                    StrokePoint(x = 12f, y = 12f, pressure = 1f, timestamp = 0L),
                    StrokePoint(x = 88f, y = 88f, pressure = 1f, timestamp = 50L),
                ),
            ),
            UserStroke(
                points = mutableListOf(
                    StrokePoint(x = 132f, y = 12f, pressure = 1f, timestamp = 100L),
                    StrokePoint(x = 208f, y = 88f, pressure = 1f, timestamp = 150L),
                ),
            ),
        ),
    )

    /**
     * Free WORD practice with one guide cell per kana (`cells.size == units.size`)
     * scores each kana independently: [PracticeUiState.lastWordScores] carries one
     * [WordUnitScore] per kana and [lastWordAverage] the 0..100 headline average.
     */
    @Test
    fun `free word practice scores each kana per cell`() = runTest(dispatcher) {
        val vm = buildViewModel(words = listOf(aiWord()))
        advanceUntilIdle()

        vm.practiceWord(aiWord())
        advanceUntilIdle()
        assertEquals(SessionPhase.FREE, vm.uiState.value.phase)
        assertEquals("あい", vm.uiState.value.freeWord?.kana)

        val cells = twoCells()
        vm.freeSubmit(wordSession(), cells.first(), cells)
        advanceUntilIdle()

        val scores = vm.uiState.value.lastWordScores
        assertNotNull(scores)
        assertEquals(2, scores!!.size)
        assertEquals("あ", scores[0].glyph)
        assertEquals("い", scores[1].glyph)

        val avg = vm.uiState.value.lastWordAverage
        assertNotNull(avg)
        assertTrue("word average $avg out of range", avg!! in 0..100)
    }

    /**
     * A library word tap loads the whole active-script word list (positioned at
     * the tapped word) so **Next** cycles the words, mirroring [practiceCharacter]
     * on the character deck. [advanceToNextCharacter] then steps to the next word.
     */
    @Test
    fun `practiceWord loads the word list so Next cycles words`() = runTest(dispatcher) {
        val second = VocabularyWord.fromKana(kana = "うえ", meaning = "up")
        val vm = buildViewModel(words = listOf(aiWord(), second))
        advanceUntilIdle()

        vm.practiceWord(aiWord())
        advanceUntilIdle()
        assertEquals("あい", vm.uiState.value.freeWord?.kana)
        assertEquals(2, vm.uiState.value.freeWords.size)

        vm.advanceToNextCharacter()
        advanceUntilIdle()
        assertEquals("うえ", vm.uiState.value.freeWord?.kana)
    }

    /** A Library item counts through the script's deck or word list. */
    @Test
    fun `position label counts a library item through its list`() = runTest(dispatcher) {
        val second = VocabularyWord.fromKana(kana = "うえ", meaning = "up")
        val vm = buildViewModel(words = listOf(aiWord(), second))
        advanceUntilIdle()

        vm.practiceCharacter(deck()[1])
        assertEquals("character 2 of 2", vm.uiState.value.practicePositionLabel)

        vm.practiceWord(second)
        assertEquals("word 2 of 2", vm.uiState.value.practicePositionLabel)

        // Not in the list, so there is no position to give.
        vm.practiceWord(VocabularyWord.fromKana(kana = "いう", meaning = "say"))
        assertNull(vm.uiState.value.practicePositionLabel)
    }

    /** A practice set counts through its own members, not the whole deck. */
    @Test
    fun `position label counts through a practice set`() = runTest(dispatcher) {
        val second = VocabularyWord.fromKana(kana = "うえ", meaning = "up")
        val sets = FakePracticeSetRepository()
        val characterSet = sets.createSet("い", PracticeSetType.CHARACTERS, Script.HIRAGANA, listOf("い"))
        val wordSet = sets.createSet("up", PracticeSetType.WORDS, Script.HIRAGANA, listOf("うえ"))
        val bothWords = sets.createSet("both", PracticeSetType.WORDS, Script.HIRAGANA, listOf("うえ", "あい"))
        val vm = buildViewModel(words = listOf(aiWord(), second), practiceSetRepository = sets)
        advanceUntilIdle()

        vm.practiceSet(characterSet)
        assertEquals("character 1 of 1", vm.uiState.value.practicePositionLabel)

        vm.practiceSet(wordSet)
        assertEquals("word 1 of 1", vm.uiState.value.practicePositionLabel)

        vm.practiceSet(bothWords)
        vm.advanceToNextCharacter()
        assertEquals("word 2 of 2", vm.uiState.value.practicePositionLabel)
    }

    /** The position line says "not scored" exactly on the sheets that never score. */
    @Test
    fun `position label says when a sheet is not scored`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.practiceCharacter(deck().first())
        assertEquals("character 1 of 2", vm.uiState.value.practicePositionLabel)

        vm.setPracticeLayout(PracticeLayout.entries.first { it != PracticeLayout.SINGLE })
        assertEquals("character 1 of 2 · not scored", vm.uiState.value.practicePositionLabel)

        vm.setPracticeLayout(PracticeLayout.SINGLE)
        vm.setScoringMode(ScoringMode.OFF)
        assertEquals("character 1 of 2 · not scored", vm.uiState.value.practicePositionLabel)
    }

    /**
     * Changing the scoring mode must clear the per-kana word chips too — the
     * "reset wherever lastScore is" invariant. Regression for a round-2 review
     * finding where [setScoringMode] cleared only [lastScore], leaving stale
     * word chips lingering over the sheet after a Library mode change.
     */
    @Test
    fun `setScoringMode clears lingering word-score chips`() = runTest(dispatcher) {
        val vm = buildViewModel(words = listOf(aiWord()))
        advanceUntilIdle()

        vm.practiceWord(aiWord())
        advanceUntilIdle()
        val cells = twoCells()
        vm.freeSubmit(wordSession(), cells.first(), cells)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.lastWordScores)

        // Default is FORM; switching to BOTH must wipe the chips.
        vm.setScoringMode(ScoringMode.BOTH)
        advanceUntilIdle()
        assertNull(vm.uiState.value.lastWordScores)
        assertNull(vm.uiState.value.lastWordAverage)
    }

    /**
     * Per-kana scoring runs only when there is exactly one guide cell per reading
     * unit. With no cells (multi-copy sheet / fit meaningless), [lastWordScores]
     * stays null and a single plain word row is recorded instead.
     */
    @Test
    fun `free word practice without matching cells leaves word scores null`() = runTest(dispatcher) {
        val vm = buildViewModel(words = listOf(aiWord()))
        advanceUntilIdle()

        vm.practiceWord(aiWord())
        advanceUntilIdle()

        // No cells → cells.size (0) != units.size (2): the per-cell gate is off.
        vm.freeSubmit(wordSession(), null, emptyList())
        advanceUntilIdle()

        assertNull(vm.uiState.value.lastWordScores)
        assertNull(vm.uiState.value.lastWordAverage)
        assertTrue(vm.uiState.value.freeSubmitted)
    }

    /**
     * On a scored word submit, each kana persists its own scored [PracticeAttempt]
     * (character = the unit glyph, form score set) plus a word-level row keyed by
     * the whole word string carrying the average form.
     */
    @Test
    fun `free word practice persists per-kana and word-level attempts`() = runTest(dispatcher) {
        val practice = FakePracticeRepository()
        val vm = buildViewModel(practiceRepository = practice, words = listOf(aiWord()))
        advanceUntilIdle()

        vm.practiceWord(aiWord())
        advanceUntilIdle()

        val cells = twoCells()
        vm.freeSubmit(wordSession(), cells.first(), cells)
        advanceUntilIdle()

        // Per-kana rows: "あ" and "い" with a non-null form score.
        val aRow = practice.recorded.firstOrNull { it.character == "あ" }
        val iRow = practice.recorded.firstOrNull { it.character == "い" }
        assertNotNull("no per-kana row for あ", aRow)
        assertNotNull("no per-kana row for い", iRow)
        assertNotNull(aRow!!.formScore)
        assertNotNull(iRow!!.formScore)

        // Word-level row keyed by the full word.
        val wordRow = practice.recorded.firstOrNull { it.character == "あい" }
        assertNotNull("no word-level row for あい", wordRow)
        assertNotNull(wordRow!!.formScore)
    }

    // ---- home screen widget ----------------------------------------------

    /** Base い plus the opt-in が and a katakana. */
    private fun widgetDeck() = deck() + character("ga", "が", 47) +
        character("kata_a", "ア", 101).copy(script = Script.KATAKANA)

    private fun PracticeViewModel.shownKana() = uiState.value.let { state ->
        if (state.appMode == AppMode.WRITING && state.quiz == null && state.readingFlashcard == null &&
            !state.isLibraryOpen && !state.isLoading
        ) state.currentCharacter?.character else null
    }

    @Test
    fun `a kana from the widget waits for the library to load`() = runTest(dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = buildViewModel(settings = settings)
        vm.requestKana("い")
        assertNull(vm.shownKana())
        advanceUntilIdle()

        assertEquals("い", vm.shownKana())
        assertEquals(AppMode.WRITING, settings.getAppMode())
        assertNull(vm.uiState.value.kanaRequest)
        // Next goes on through the normal deck, Back goes to the Library.
        vm.advanceToNextCharacter()
        assertEquals("あ", vm.shownKana())
        vm.openLibrary()
        assertTrue(vm.uiState.value.isLibraryShowing)
    }

    @Test
    fun `a kana from the widget opens after a failed load and Retry`() = runTest(dispatcher) {
        var broken = true
        val vm = buildViewModel(
            characterRepository = object : CharacterRepository {
                override suspend fun getCharacters() = if (broken) throw java.io.IOException() else deck()
            },
        )
        vm.requestKana("い")
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.errorMessage)
        assertNotNull(vm.uiState.value.kanaRequest)

        broken = false
        vm.retrySession()
        advanceUntilIdle()
        assertEquals("い", vm.shownKana())
    }

    @Test
    fun `a kana from the widget asks before it ends a running quiz`() = runTest(dispatcher) {
        for (kind in QuizKind.entries) {
            val vm = buildViewModel()
            advanceUntilIdle()
            vm.setAppMode(if (kind == QuizKind.READING) AppMode.READING else AppMode.WRITING)
            vm.openQuiz(kind = kind)
            vm.startQuiz()
            val quiz = vm.uiState.value.quiz
            val clearKey = vm.uiState.value.canvasClearKey

            vm.requestKana("い")
            assertTrue(vm.uiState.value.kanaRequest!!.askToExitQuiz)
            vm.dropKanaRequest()
            assertEquals(quiz, vm.uiState.value.quiz)
            assertEquals(clearKey, vm.uiState.value.canvasClearKey)
            assertNull(vm.uiState.value.kanaRequest)

            vm.requestKana("い")
            vm.openRequestedKana()
            assertEquals("い", vm.shownKana())
        }
    }

    @Test
    fun `the exit question stays when the countdown ends the quiz meanwhile`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.openQuiz(kind = QuizKind.READING)
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        vm.startQuiz()
        vm.requestKana("い")
        advanceUntilIdle()

        assertTrue(vm.uiState.value.quiz!!.timedOut)
        assertNotNull(vm.uiState.value.kanaRequest)
        vm.dropKanaRequest()
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz?.stage)
    }

    @Test
    fun `a kana from the widget closes everything else without asking`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()

        vm.requestKana("い") // from the opening screen
        assertEquals("い", vm.shownKana())

        vm.openQuiz() // setup card
        vm.requestKana("あ")
        assertEquals("あ", vm.shownKana())

        vm.openQuiz()
        vm.startQuiz()
        repeat(2) { vm.quizAdvance() }
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz?.stage)
        vm.requestKana("い")
        assertEquals("い", vm.shownKana())

        vm.setAppMode(AppMode.READING)
        vm.openReadingFlashcardsForCharacter(deck().first())
        vm.requestKana("い")
        assertEquals("い", vm.shownKana())

        val opens = vm.uiState.value.widgetOpens
        vm.requestKana("あ") // from another kana's sheet
        assertEquals("あ", vm.shownKana())
        assertEquals(opens + 1, vm.uiState.value.widgetOpens)
    }

    /** Only the Library knows about an unsaved set selection, so it answers. */
    @Test
    fun `the library decides about a kana from the widget`() = runTest(dispatcher) {
        for (mode in AppMode.entries) {
            val vm = buildViewModel()
            advanceUntilIdle()
            vm.setAppMode(mode)
            assertTrue(vm.uiState.value.isLibraryShowing)
            vm.requestKana("い")
            assertNotNull(vm.uiState.value.kanaRequest)
            assertTrue(vm.uiState.value.isLibraryShowing)

            vm.openRequestedKana()
            assertEquals("い", vm.shownKana())
        }
    }

    @Test
    fun `a kana that left the scope opens alone, never another one`() = runTest(dispatcher) {
        for (glyph in listOf("が", "ア")) {
            val vm = buildViewModel(characters = widgetDeck())
            vm.requestKana(glyph)
            advanceUntilIdle()
            assertEquals(glyph, vm.shownKana())
            vm.advanceToNextCharacter()
            assertEquals(glyph, vm.shownKana())
            assertEquals(Script.HIRAGANA, vm.uiState.value.activeScript)
        }
    }

    @Test
    fun `a kana the app doesn't know changes nothing`() = runTest(dispatcher) {
        val vm = buildViewModel()
        advanceUntilIdle()
        vm.requestKana("漢")
        assertNull(vm.uiState.value.appMode)
        assertNull(vm.uiState.value.kanaRequest)
    }

    // ---- fakes -----------------------------------------------------------

    @Test
    fun `one unit words share one row and repeated units keep separate rows`() = runTest(dispatcher) {
        val history = FakePracticeRepository()
        val vm = buildViewModel(characters = listOf(character("te", "て", 1)), practiceRepository = history)
        advanceUntilIdle()
        vm.practiceWord(VocabularyWord.fromKana("て", "hand"))
        vm.freeSubmit(inkSession(), cell(), listOf(cell()))
        advanceUntilIdle()
        assertEquals(listOf("て"), history.recorded.map { it.character })
        vm.practiceWord(VocabularyWord.fromKana("てて", "test"))
        vm.freeSubmit(wordSession(), cell(), twoCells())
        advanceUntilIdle()
        assertEquals(listOf("て", "て", "て", "てて"), history.recorded.map { it.character })
    }

    @Test
    fun `incomplete word is retried and only written cells enter history`() = runTest(dispatcher) {
        val history = FakePracticeRepository()
        val word = VocabularyWord.fromKana("あいあ", "test")
        val sets = FakePracticeSetRepository()
        val id = sets.createSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, listOf(word.kana))
        val vm = buildViewModel(words = listOf(word), practiceRepository = history, practiceSetRepository = sets)
        advanceUntilIdle()
        vm.openQuiz(id)
        vm.startQuiz()
        vm.quizSubmit(inkSession(), cell(), twoCells() + CellRect(240f, 0f, 109f))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.incompleteWord)
        assertNull(vm.uiState.value.lastWordAverage)
        assertEquals(listOf("あ"), history.recorded.map { it.character })
        vm.quizAdvance()
        vm.retryBelowScore(80)
        assertEquals(word.kana, vm.uiState.value.quiz!!.current!!.answer)
        assertEquals(QuizStage.RUNNING, vm.uiState.value.quiz!!.stage)
    }

    @Test
    fun `a missing reference does not count as a blank cell`() = runTest(dispatcher) {
        val vm = buildViewModel(characters = deck().take(1))
        advanceUntilIdle()
        vm.practiceWord(aiWord())
        vm.freeSubmit(wordSession(), cell(), twoCells())
        assertFalse(vm.uiState.value.incompleteWord)
        assertNull(vm.uiState.value.lastWordAverage)
        assertEquals(1, vm.uiState.value.lastWordScores!!.size)
    }

    @Test
    fun `recognition after next and finish refines only the matching result and retake`() = runTest(dispatcher) {
        val recognizer = ControllableRecognizer()
        val history = FakePracticeRepository()
        val vm = buildViewModel(recognizer = recognizer, practiceRepository = history)
        runCurrent()
        vm.openQuiz()
        vm.startQuiz()
        val first = vm.uiState.value.quiz!!.current!!
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance()
        val last = vm.uiState.value.quiz!!.current!!
        vm.quizSubmit(inkSession(), cell())
        runCurrent()
        recognizer.complete(first.answer, RecognitionResult(false, null, "other"))
        runCurrent()
        assertTrue(vm.uiState.value.quiz!!.results.getValue(first.key) < 80)
        assertTrue(vm.uiState.value.lastScore!!.headline >= 80)
        vm.quizAdvance()
        vm.retryBelowScore(80)
        assertEquals(QuizStage.SUMMARY, vm.uiState.value.quiz!!.stage)
        recognizer.complete(last.answer, RecognitionResult(false, null, "other"))
        runCurrent()
        val summary = vm.uiState.value.quiz!!
        assertTrue(summary.pending.isEmpty())
        assertEquals(history.recorded.map { it.headlineScore!!.toInt() }, summary.items.map { summary.results[it.key] })
        vm.retryBelowScore(80)
        assertEquals(2, vm.uiState.value.quiz!!.items.size)
        assertEquals(QuizStage.RUNNING, vm.uiState.value.quiz!!.stage)
    }

    @Test
    fun `timeout finalizes geometry before a second run with the same glyph`() = runTest(dispatcher) {
        val recognizer = ControllableRecognizer()
        val vm = buildViewModel(characters = deck().take(1), recognizer = recognizer)
        runCurrent()
        vm.openQuiz()
        vm.startQuiz()
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance()
        advanceTimeBy(2001)
        assertTrue(vm.uiState.value.quiz!!.pending.isEmpty())
        vm.startQuiz()
        recognizer.complete("あ", RecognitionResult(false, null, "other"))
        runCurrent()
        assertTrue(vm.uiState.value.quiz!!.results.isEmpty())
        assertNull(vm.uiState.value.lastScore)
    }

    @Test
    fun `displayed mastery controls generation even with high form and reading`() = runTest(dispatcher) {
        val summaries = listOf(
            CharacterScoreSummary("あ", 1, 90, 90, null, null, 63),
            CharacterScoreSummary("い", 1, 90, 90, null, null, 85),
        )
        val vm = buildViewModel(
            practiceRepository = FakePracticeRepository(summaries = summaries),
            words = listOf(aiWord(), VocabularyWord.fromKana("いい", "good")),
            readingProgressRepository = FakeReadingProgressRepository(
                summaries.map { ReadingProgress(it.character, 1, 1, 0, 0) },
            ),
        )
        advanceUntilIdle()
        vm.generateStrongKanaWordSet()
        advanceUntilIdle()
        assertEquals(listOf("いい"), vm.uiState.value.practiceSets.single().members)
    }

    @Test
    fun `a large word set keeps flashcard order and every alternative for one question`() = runTest(dispatcher) {
        val words = List(600) { index ->
            val kana = index.toString(3).padStart(6, '0').map { "あいう"[it - '0'] }.joinToString("")
            VocabularyWord.fromKana(kana, "word $index")
        }
        val sets = FakePracticeSetRepository()
        val members = words.map { it.kana }.reversed()
        val id = sets.createSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, members)
        val vm = buildViewModel(
            characters = deck() + character("u", "う", 3),
            words = words, practiceSetRepository = sets,
        )
        advanceUntilIdle()
        vm.openReadingFlashcardsForSet(id)
        assertEquals(members, vm.uiState.value.readingFlashcard!!.cards.map { it.glyph })
        vm.closeReadingFlashcards()
        vm.openQuiz(id, QuizKind.READING)
        vm.setQuizCount(1)
        vm.setReadingTestMeaning(true)
        vm.startQuiz()
        val quiz = vm.uiState.value.quiz!!
        assertEquals(1, quiz.items.size)
        assertEquals(members.toSet(), quiz.options.glyphs.toSet())
        assertEquals(words.map { it.meaning }.toSet(), quiz.options.meanings.toSet())
        assertEquals(words.size, quiz.options.readings.size)
    }

    @Test
    fun `one member set keeps alternatives across a timed retry and resets streak`() = runTest(dispatcher) {
        val sets = FakePracticeSetRepository()
        val id = sets.createSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, listOf("あい"))
        val vm = buildViewModel(words = listOf(aiWord(), VocabularyWord.fromKana("いい", "good")), practiceSetRepository = sets)
        advanceUntilIdle()
        vm.openReadingFlashcardsForSet(id)
        assertEquals(2, vm.uiState.value.readingFlashcard!!.options.readings.size)
        vm.closeReadingFlashcards()
        vm.openQuiz(id, QuizKind.READING)
        vm.setTimerMode(QuizTimerMode.STOPWATCH)
        vm.startQuiz()
        advanceTimeBy(1500)
        vm.readingResult(true)
        vm.quizAdvance()
        val summary = vm.uiState.value.quiz!!
        assertEquals(1500L, summary.elapsedMillis)
        assertEquals(1, summary.streak)
        assertEquals(2, summary.options.meanings.size)
        vm.startQuiz()
        assertEquals(0, vm.uiState.value.quiz!!.streak)
        vm.readingResult(false)
        vm.quizAdvance()
        vm.retryWrong()
        assertEquals(summary.options, vm.uiState.value.quiz!!.options)
    }

    // ---- quiz countdown --------------------------------------------------

    private val PracticeViewModel.quiz get() = uiState.value.quiz!!

    /** A 4-item deck in a running countdown quiz of [limit] seconds. */
    private fun kotlinx.coroutines.test.TestScope.countdownQuiz(
        kind: QuizKind = QuizKind.READING,
        limit: Int = 15,
        items: Int = 4,
        recognizer: HandwritingRecognizer = FakeRecognizer(),
        history: FakePracticeRepository = FakePracticeRepository(),
        reading: FakeReadingProgressRepository = FakeReadingProgressRepository(),
    ): PracticeViewModel {
        val vm = buildViewModel(
            characters = deck() + character("u", "う", 3) + character("e", "え", 4),
            recognizer = recognizer, practiceRepository = history, readingProgressRepository = reading,
        )
        runCurrent()
        vm.openQuiz(kind = kind)
        vm.setQuizCount(items)
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        vm.setTimeLimit(limit)
        vm.startQuiz()
        runCurrent()
        return vm
    }

    private fun kotlinx.coroutines.test.TestScope.pass(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `suggested time follows the answer type, count, source and meaning`() = runTest(dispatcher) {
        val sets = FakePracticeSetRepository()
        val id = sets.createSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, listOf("あい", "いい"))
        val vm = buildViewModel(
            characters = "かきくけこさしすせそ".map { character("k$it", "$it", 3) } + deck(),
            words = listOf(aiWord(), VocabularyWord.fromKana("いい", "good")),
            practiceSetRepository = sets,
        )
        runCurrent()
        vm.openQuiz(kind = QuizKind.READING)
        assertEquals(QuizTimerMode.OFF, vm.quiz.timerMode)
        assertEquals(30, vm.quiz.timeLimitSeconds) // 5 x 5, rounded up
        vm.setReadingAnswerStyle(ReadingAnswerStyle.TYPE)
        assertEquals(45, vm.quiz.timeLimitSeconds) // 5 x 8
        vm.setReadingTestMeaning(true)
        assertEquals(45, vm.quiz.timeLimitSeconds) // characters have no meaning
        vm.setQuizCount(10)
        assertEquals(90, vm.quiz.timeLimitSeconds) // 10 x 8
        vm.setQuizSource(id)
        assertEquals(30, vm.quiz.timeLimitSeconds) // 2 x (8 + 5)
        vm.setReadingAnswerStyle(ReadingAnswerStyle.CHOICE)
        assertEquals(30, vm.quiz.timeLimitSeconds) // 2 x (5 + 5)
        vm.setReadingTestMeaning(false)
        assertEquals(15, vm.quiz.timeLimitSeconds) // 2 x 5
        vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
        vm.setReadingTestMeaning(true)
        assertEquals(30, vm.quiz.timeLimitSeconds) // 2 x (5 + 5)

        vm.openQuiz(kind = QuizKind.WRITING)
        assertEquals(105, vm.quiz.timeLimitSeconds) // 5 x 20
        vm.openQuiz(id, QuizKind.WRITING)
        assertEquals(45, vm.quiz.timeLimitSeconds) // a whole word is 20 too

        assertEquals(3600, suggestedTimeLimit(items = 500, secondsPerItem = 20))
    }

    @Test
    fun `time limit steps and range`() {
        assertEquals(45, stepTimeLimit(30, up = true))
        assertEquals(300, stepTimeLimit(285, up = true))
        assertEquals(360, stepTimeLimit(300, up = true))
        assertEquals(3600, stepTimeLimit(3585, up = true))
        assertEquals(3600, stepTimeLimit(3600, up = true))
        assertEquals(300, stepTimeLimit(360, up = false))
        assertEquals(300, stepTimeLimit(345, up = false))
        assertEquals(285, stepTimeLimit(300, up = false))
        assertEquals(15, stepTimeLimit(15, up = false))
    }

    @Test
    fun `the learner's time stays for retakes and an untouched one is worked out again`() = runTest(dispatcher) {
        val vm = countdownQuiz(limit = 60)
        vm.setTimeLimit(5)
        assertEquals(15, vm.quiz.timeLimitSeconds)
        vm.setTimeLimit(60)
        vm.readingResult(true)
        repeat(4) { vm.quizAdvance() }
        vm.retryWrong()
        assertEquals(3, vm.quiz.items.size)
        assertEquals(60_000L, vm.quiz.timeLeftMillis())
        vm.quizAdvance(); vm.quizAdvance(); vm.quizAdvance()
        vm.startQuiz()
        assertEquals(60_000L, vm.quiz.timeLeftMillis())
        vm.closeQuiz()

        vm.openQuiz(kind = QuizKind.WRITING)
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        assertEquals(90, vm.quiz.timeLimitSeconds) // 4 x 20
        vm.startQuiz()
        vm.quizSubmit(inkSession(), cell())
        repeat(4) { vm.quizAdvance() }
        runCurrent()
        vm.retryBelowScore(101)
        assertEquals(1, vm.quiz.items.size)
        assertEquals(30_000L, vm.quiz.timeLeftMillis())
    }

    @Test
    fun `zero during an unanswered item keeps results and records nothing more`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = countdownQuiz(reading = reading)
        val keys = vm.quiz.items.map { it.key }
        vm.readingResult(true)
        vm.quizAdvance()
        vm.quizAdvance() // skipped
        pass(14_999)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        pass(1)
        assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
        assertTrue(vm.quiz.timedOut)
        assertEquals(mapOf(keys[0] to 100), vm.quiz.results)
        assertEquals(keys.drop(2), keys.filter { vm.quiz.notReached(it) })
        // Late taps change nothing.
        vm.readingResult(false)
        vm.quizAdvance()
        vm.quizBack()
        runCurrent()
        assertEquals(1, reading.recorded.size)
        assertEquals(1, vm.quiz.results.size)
        vm.retryWrong()
        assertEquals(keys.drop(1).toSet(), vm.quiz.items.map { it.key }.toSet())
        assertFalse(vm.quiz.timedOut)
        assertFalse(vm.quiz.lastSeconds)
    }

    /** The clock itself decides, even before the waiting job gets to run. */
    @Test
    fun `an answer at zero is dropped before the job has run`() = runTest(dispatcher) {
        for (kind in QuizKind.entries) {
            val history = FakePracticeRepository()
            val reading = FakeReadingProgressRepository()
            val vm = countdownQuiz(kind = kind, history = history, reading = reading)
            dispatcher.scheduler.advanceTimeBy(15_000) // up to, not including, tasks due now
            assertEquals(QuizStage.RUNNING, vm.quiz.stage)
            if (kind == QuizKind.READING) vm.readingResult(true) else vm.quizSubmit(inkSession(), cell())
            assertTrue(vm.quiz.timedOut)
            runCurrent()
            assertTrue(vm.quiz.results.isEmpty())
            assertTrue(reading.recorded.isEmpty() && history.recorded.isEmpty())
        }
    }

    /**
     * The screen reports a word only once its meaning is answered too, so at
     * zero in between there is no result, not even for a wrong reading.
     */
    @Test
    fun `zero between a word's reading and its meaning leaves it not reached`() = runTest(dispatcher) {
        val sets = FakePracticeSetRepository()
        val reading = FakeReadingProgressRepository()
        val id = sets.createSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, listOf("あい"))
        val vm = buildViewModel(words = listOf(aiWord()), practiceSetRepository = sets, readingProgressRepository = reading)
        runCurrent()
        vm.openQuiz(id, QuizKind.READING)
        vm.setReadingTestMeaning(true)
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        vm.startQuiz()
        pass(15_000)
        vm.readingResult(false) // the meaning, tapped too late
        runCurrent()
        assertTrue(vm.quiz.notReached("あい"))
        assertTrue(reading.recorded.isEmpty())
    }

    @Test
    fun `the clock stops at the last answer and never turns into a timeout`() = runTest(dispatcher) {
        val vm = countdownQuiz(items = 2)
        vm.readingResult(true)
        vm.quizAdvance()
        pass(9_000)
        vm.readingResult(false)
        pass(60_000)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        // Going back with everything answered keeps it stopped.
        vm.quizBack()
        pass(60_000)
        vm.quizAdvance()
        vm.quizAdvance()
        assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
        assertFalse(vm.quiz.timedOut)
        assertEquals(6_000L, vm.quiz.timeLeftMillis())
    }

    @Test
    fun `going back for a skipped item after the last answer restarts the clock`() = runTest(dispatcher) {
        val vm = countdownQuiz(items = 3)
        vm.quizAdvance()
        vm.quizAdvance()
        val open = vm.quiz.items[1].key
        pass(5_000)
        vm.readingResult(true)
        pass(60_000)
        vm.quizBack()
        pass(9_999)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        pass(1)
        assertTrue(vm.quiz.timedOut)
        // The one on screen was open again; the other stays skipped.
        assertEquals(listOf(open), vm.quiz.items.map { it.key }.filter { vm.quiz.notReached(it) })
    }

    @Test
    fun `the countdown waits in the background and the stopwatch does not`() = runTest(dispatcher) {
        val vm = countdownQuiz()
        pass(4_000)
        vm.pauseQuizCountdown()
        pass(600_000)
        assertEquals(11_000L, vm.quiz.timeLeftMillis())
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        vm.resumeQuizCountdown()
        vm.resumeQuizCountdown()
        pass(999)
        assertFalse(vm.quiz.lastSeconds)
        pass(1)
        assertTrue(vm.quiz.lastSeconds)
        pass(9_999)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        pass(1)
        assertTrue(vm.quiz.timedOut)
        vm.closeQuiz()

        // A clock the last answer stopped stays stopped.
        vm.openQuiz(kind = QuizKind.READING)
        vm.setQuizCount(1)
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        vm.startQuiz()
        vm.readingResult(true)
        vm.pauseQuizCountdown()
        vm.resumeQuizCountdown()
        pass(60_000)
        assertFalse(vm.quiz.timedOut)
        assertEquals(15_000L, vm.quiz.timeLeftMillis())

        vm.openQuiz(kind = QuizKind.READING)
        vm.setTimerMode(QuizTimerMode.STOPWATCH)
        vm.startQuiz()
        vm.pauseQuizCountdown()
        pass(20_000)
        vm.resumeQuizCountdown()
        repeat(4) { vm.quizAdvance() }
        assertEquals(20_000L, vm.quiz.elapsedMillis)
        assertNull(vm.quiz.timeLeftMillis())
    }

    @Test
    fun `the countdown waits while a memory hint is being written`() = runTest(dispatcher) {
        val vm = countdownQuiz(items = 1)
        pass(4_000)
        vm.setEditingMnemonic(true)
        pass(600_000)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        assertEquals(11_000L, vm.quiz.timeLeftMillis())

        // Leaving the app and coming back doesn't restart it under the editor.
        vm.pauseQuizCountdown()
        vm.resumeQuizCountdown()
        pass(600_000)
        assertEquals(11_000L, vm.quiz.timeLeftMillis())

        // The editor closing in the background doesn't restart it either.
        vm.pauseQuizCountdown()
        vm.setEditingMnemonic(false)
        pass(600_000)
        assertEquals(11_000L, vm.quiz.timeLeftMillis())
        vm.resumeQuizCountdown()
        pass(11_000)
        assertTrue(vm.quiz.timedOut)
    }

    @Test
    fun `an old countdown never ends a newer run`() = runTest(dispatcher) {
        val vm = countdownQuiz(items = 1)
        pass(10_000)
        vm.quizAdvance()
        vm.startQuiz() // Quiz again
        pass(14_999)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        val oldRun = vm.quiz.runId

        vm.closeQuiz()
        vm.openQuiz(kind = QuizKind.READING)
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        vm.startQuiz()
        assertTrue(vm.quiz.runId > oldRun)
        pass(29_999)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        pass(1)
        assertTrue(vm.quiz.timedOut)
    }

    @Test
    fun `writing submitted before zero gets its score after it`() = runTest(dispatcher) {
        val recognizer = ControllableRecognizer()
        val vm = countdownQuiz(QuizKind.WRITING, recognizer = recognizer)
        val item = vm.quiz.current!!
        pass(14_500)
        vm.quizSubmit(inkSession(), cell())
        pass(500)
        assertTrue(vm.quiz.timedOut)
        assertEquals(setOf(item.key), vm.quiz.pending.keys)
        assertFalse(vm.quiz.notReached(item.key))
        recognizer.complete(item.answer, RecognitionResult(false, null, "other"))
        runCurrent()
        assertTrue(vm.quiz.pending.isEmpty())
        assertTrue(vm.quiz.results.getValue(item.key) < 80)
        assertNull(vm.uiState.value.lastScore)
    }

    @Test
    fun `writing submitted as the last item finishes with time left`() = runTest(dispatcher) {
        val recognizer = ControllableRecognizer()
        val vm = countdownQuiz(QuizKind.WRITING, items = 1, recognizer = recognizer)
        val item = vm.quiz.current!!
        pass(14_000)
        vm.quizSubmit(inkSession(), cell())
        pass(1_500)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        vm.quizAdvance()
        assertFalse(vm.quiz.timedOut)
        assertEquals(1_000L, vm.quiz.timeLeftMillis())
        recognizer.complete(item.answer, RecognitionResult(false, null, "other"))
        runCurrent()
        assertTrue(item.key in vm.quiz.results)
        assertTrue(vm.quiz.pending.isEmpty())
    }

    // ---- flashcard practice: Match ---------------------------------------

    private val PracticeViewModel.cards get() = uiState.value.readingFlashcard!!
    private val PracticeViewModel.board get() = cards.match!!.board

    /** Practice over the first [count] kana or, with [words], words (kept in a set), opened on card [start]. */
    private fun kotlinx.coroutines.test.TestScope.matchPractice(
        count: Int,
        start: Int = 0,
        words: Boolean = false,
        testMeaning: Boolean = false,
        reading: FakeReadingProgressRepository = FakeReadingProgressRepository(),
    ): PracticeViewModel {
        val glyphs = "あいうえおかきくけこさしすせそたちつてとなにぬ"
        val deck = glyphs.mapIndexed { i, glyph -> character("r$i", "$glyph", i + 1) }
        val list = glyphs.take(count).map { VocabularyWord.fromKana("あ$it", "means $it") }
        val vm = buildViewModel(
            characters = if (words) deck else deck.take(count),
            words = list,
            readingProgressRepository = reading,
        )
        runCurrent()
        vm.setReadingMeaningPractice(testMeaning)
        if (words) vm.openReadingFlashcardsForWord(list[start]) else vm.openReadingFlashcardsForCharacter(deck[start])
        assertEquals(ReadingAnswerStyle.CHOICE, vm.cards.answerStyle)
        assertNull(vm.cards.match)
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
        return vm
    }

    private fun PracticeViewModel.tryCard(key: String, right: MatchTile): MatchFeedback? {
        assertNull(flashcardMatchTap(MatchSide.LEFT, board.left.indexOfFirst { it.key == key }))
        return flashcardMatchTap(MatchSide.RIGHT, board.right.indexOfFirst { it.id == right.id })
    }

    private fun PracticeViewModel.matchCard(key: String = board.left.open().first().key!!) =
        tryCard(key, board.right.open().first { it.key == key })

    private fun PracticeViewModel.missCard(key: String = board.left.open().first().key!!) =
        tryCard(key, board.right.open().first { it.key != key })

    private fun PracticeViewModel.freshBoard() = board.matchedCount == 0 && cards.match!!.feedback == null &&
        MatchSide.entries.all { side -> board.tiles(side).all { it.state == MatchTileState.NORMAL } }

    /** The keys on the left, in the order this pass asks them. */
    private fun PracticeViewModel.passKeys() =
        cards.match!!.rounds.filterNot { it.meaning }.flatMap { it.items }.map { it.key }

    @Test
    fun `match practice starts at the current card and goes on in shuffled passes`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = matchPractice(count = 12, start = 9, reading = reading)
        val deckOrder = vm.cards.cards.map { it.key }
        assertEquals(deckOrder.drop(9) + deckOrder.take(9), vm.passKeys())
        // Three to the end of the deck, then on from its start.
        assertEquals((deckOrder.drop(9) + deckOrder.take(2)).toSet(), vm.board.left.map { it.key }.toSet())
        assertEquals(6, vm.board.right.size)
        assertEquals(MatchFeedback("Not a match, try again"), vm.missCard())
        pass(600)
        assertEquals("Matched!", vm.matchCard()!!.text)
        pass(600)
        val orders = mutableSetOf(vm.passKeys())
        repeat(3) { round ->
            repeat(if (round == 0) 11 else 12) { vm.matchCard(); pass(if (vm.board.isFinished) 599 else 600) }
            assertEquals(12, vm.cards.match!!.matchedPairs)
            pass(1)
            assertTrue(vm.freshBoard())
            assertEquals(0, vm.cards.match!!.matchedPairs)
            assertEquals(12, vm.cards.match!!.totalPairs)
            assertEquals(deckOrder.toSet(), vm.passKeys().toSet())
            orders += vm.passKeys()
        }
        assertTrue(orders.size > 2)
        assertEquals(35, vm.cards.streak)
        vm.closeReadingFlashcards()
        advanceUntilIdle()
        assertNull(vm.uiState.value.readingFlashcard)
        assertTrue(reading.recorded.isEmpty())
    }

    @Test
    fun `a one-card and a two-card set keep going in match practice`() = runTest(dispatcher) {
        for (members in listOf(listOf("い"), listOf("い", "あ"))) {
            val sets = FakePracticeSetRepository()
            val id = sets.createSet("Few", PracticeSetType.CHARACTERS, Script.HIRAGANA, members)
            val reading = FakeReadingProgressRepository()
            val vm = buildViewModel(
                characters = deck() + character("u", "う", 3) + character("e", "え", 4),
                practiceSetRepository = sets, readingProgressRepository = reading,
            )
            runCurrent()
            vm.openReadingFlashcardsForSet(id)
            vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
            repeat(3) {
                assertEquals(members.size, vm.board.left.size)
                // The options of a one-card set come from the rest of the script.
                assertEquals(if (members.size == 1) 3 else 2, vm.board.right.size)
                repeat(members.size) { assertNotNull(vm.matchCard()!!.kana); pass(600) }
                assertTrue(vm.freshBoard())
            }
            vm.setFlashcardAnswerStyle(ReadingAnswerStyle.CHOICE)
            assertTrue(vm.cards.current != null && !vm.cards.revealed)
            vm.closeReadingFlashcards()
            assertTrue(vm.uiState.value.pendingOpenSetsManager)
            pass(1_000)
            assertTrue(reading.recorded.isEmpty())
        }
    }

    @Test
    fun `leaving match goes to the first card not fully matched`() = runTest(dispatcher) {
        val vm = matchPractice(count = 12, start = 9)
        val order = vm.passKeys()
        val opened = vm.cards.serial
        vm.matchCard(order[0])
        vm.matchCard(order[2])
        // The refill is still waiting: it must not come back.
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.TYPE)
        assertNull(vm.cards.match)
        assertEquals(order[1], vm.cards.current!!.key)
        assertTrue(vm.cards.serial > opened)
        assertNull(vm.flashcardMatchTap(MatchSide.LEFT, 0))
        pass(1_000)
        assertNull(vm.cards.match)
        // Choose and Type share the card, as before.
        val serial = vm.cards.serial
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.CHOICE)
        assertEquals(serial, vm.cards.serial)
        // From a revealed card, Match starts at that card, and nothing stays revealed.
        vm.flashcardReveal(true)
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
        assertFalse(vm.cards.revealed)
        assertEquals(order[1], vm.passKeys().first())
        // Tapping the selected type changes nothing.
        val match = vm.cards.match
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
        assertEquals(match, vm.cards.match)
    }

    @Test
    fun `a waiting refill or new pass never touches a newer practice board`() = runTest(dispatcher) {
        for (count in listOf(12, 1)) {
            val again = listOf<(PracticeViewModel) -> Unit>(
                { vm ->
                    vm.setFlashcardAnswerStyle(ReadingAnswerStyle.CHOICE)
                    vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
                },
                { vm -> vm.setReadingMeaningPractice(!vm.uiState.value.readingMeaningPractice) },
                { vm ->
                    vm.closeReadingFlashcards()
                    vm.openReadingFlashcardsForWord(vm.uiState.value.allWords.first())
                    vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
                },
            )
            for (restart in again) {
                val vm = matchPractice(count, words = true)
                vm.matchCard()
                pass(300)
                restart(vm)
                val fresh = vm.cards.match!!
                assertTrue(vm.freshBoard())
                pass(1_000)
                assertEquals(fresh, vm.cards.match)
                if (count == 1) continue // one word alone has no wrong answer to pick
                // A mark on the old board doesn't clear one on the new board early.
                vm.missCard()
                pass(300)
                restart(vm)
                vm.missCard()
                pass(599)
                assertEquals(1, vm.board.left.count { it.state == MatchTileState.WRONG })
                pass(1)
                assertEquals(0, vm.board.left.count { it.state == MatchTileState.WRONG })
            }
        }
    }

    @Test
    fun `practice matches words to their readings and then to their meanings`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = matchPractice(count = 12, start = 3, words = true, testMeaning = true, reading = reading)
        fun match() = vm.cards.match!!
        assertEquals(listOf(6, 6, 6, 6), match().rounds.map { it.items.size })
        assertEquals(24, match().totalPairs)
        val order = vm.passKeys()
        repeat(6) { vm.matchCard(); pass(600) }
        assertTrue(match().round.meaning)
        assertEquals(6, match().matchedPairs)
        assertTrue(vm.board.right.all { it.text.startsWith("means ") })
        // Only the first word is fully matched.
        vm.matchCard(order[0])
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.CHOICE)
        assertEquals(order[1], vm.cards.current!!.key)

        // A new pass runs through both groups and starts over with new ones.
        vm.setFlashcardAnswerStyle(ReadingAnswerStyle.MATCH)
        val pass = vm.passKeys()
        repeat(24) { done ->
            assertEquals(done, match().matchedPairs)
            vm.matchCard()
            pass(600)
        }
        assertEquals(0, match().matchedPairs)
        assertEquals(0, match().roundIndex)
        assertEquals(pass.toSet(), vm.passKeys().toSet())
        assertTrue(reading.recorded.isEmpty())
    }

    @Test
    fun `test meaning restarts the current group and keeps the earlier ones`() = runTest(dispatcher) {
        val vm = matchPractice(count = 12, words = true, testMeaning = true)
        fun match() = vm.cards.match!!
        val order = vm.passKeys()
        repeat(12) { vm.matchCard(); pass(600) } // the first group, both rounds
        vm.matchCard()
        assertEquals(13, match().matchedPairs)

        vm.setReadingMeaningPractice(false)
        assertTrue(vm.freshBoard())
        assertFalse(match().round.meaning)
        assertEquals(6, match().matchedPairs)
        assertEquals(12, match().totalPairs)
        assertEquals(order, vm.passKeys())
        assertEquals(order.drop(6).toSet(), match().round.items.map { it.key }.toSet())

        vm.matchCard()
        vm.setReadingMeaningPractice(true)
        assertEquals(12, match().matchedPairs)
        assertEquals(24, match().totalPairs)
        assertEquals(order.drop(6).toSet(), match().round.items.map { it.key }.toSet())

        // Between the reading and the meaning round the whole group is still open.
        repeat(6) { vm.matchCard(); if (it < 5) pass(600) }
        vm.setReadingMeaningPractice(false)
        assertEquals(6, match().matchedPairs)

        // With the last pair of the pass matched, the next pass begins.
        repeat(6) { vm.matchCard(); if (it < 5) pass(600) }
        assertEquals(12, match().matchedPairs)
        vm.setReadingMeaningPractice(true)
        assertEquals(0, match().matchedPairs)
        pass(1_000)
        assertTrue(vm.freshBoard())
        assertEquals(24, match().totalPairs)
    }

    // ---- quiz: Match -----------------------------------------------------

    private val PracticeViewModel.match get() = quiz.match!!

    private fun kotlinx.coroutines.test.TestScope.matchQuiz(
        items: Int,
        reading: FakeReadingProgressRepository = FakeReadingProgressRepository(),
        setUp: PracticeViewModel.() -> Unit = {},
    ): PracticeViewModel {
        val glyphs = "あいうえおかきくけこさしすせそ"
        val vm = buildViewModel(
            characters = glyphs.mapIndexed { i, glyph -> character("r$i", "$glyph", i + 1) },
            readingProgressRepository = reading,
        )
        runCurrent()
        vm.openQuiz(kind = QuizKind.READING)
        vm.setQuizCount(items)
        vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
        vm.setUp()
        vm.startQuiz()
        runCurrent()
        return vm
    }

    /** A Match quiz over [count] words, also asking their meanings. */
    private fun kotlinx.coroutines.test.TestScope.matchWordQuiz(
        count: Int,
        reading: FakeReadingProgressRepository = FakeReadingProgressRepository(),
        setUp: PracticeViewModel.() -> Unit = {},
    ): PracticeViewModel {
        val sets = FakePracticeSetRepository()
        val words = "あいうえおかきくけこさしすせそ".take(count).map { VocabularyWord.fromKana("あ$it", "means $it") }
        val vm = buildViewModel(
            characters = "あいうえおかきくけこさしすせそ".mapIndexed { i, glyph -> character("r$i", "$glyph", i + 1) },
            words = words, practiceSetRepository = sets, readingProgressRepository = reading,
        )
        backgroundScope.launch { sets.createSet("Words", PracticeSetType.WORDS, Script.HIRAGANA, words.map { it.kana }) }
        runCurrent()
        vm.openQuiz(vm.uiState.value.practiceSets.single().id, QuizKind.READING)
        vm.setQuizCount(count)
        vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
        vm.setReadingTestMeaning(true)
        vm.setUp()
        vm.startQuiz()
        runCurrent()
        return vm
    }

    private fun List<MatchTile>.open() = filter { it.state == MatchTileState.NORMAL }

    private fun PracticeViewModel.tapPair(leftKey: String, right: MatchTile): MatchFeedback? {
        assertNull(matchTap(MatchSide.LEFT, match.board.left.indexOfFirst { it.key == leftKey }))
        return matchTap(MatchSide.RIGHT, match.board.right.indexOfFirst { it.id == right.id })
    }

    /** Matches [key], or the first prompt on the board. */
    private fun PracticeViewModel.matchPair(key: String = match.board.left.open().first().key!!): MatchFeedback? =
        tapPair(key, match.board.right.open().first { it.key == key })

    private fun PracticeViewModel.missPair(key: String = match.board.left.open().first().key!!): MatchFeedback? =
        tapPair(key, match.board.right.open().first { it.key != key })

    private fun PracticeViewModel.matchedTiles() = match.board.left.count { it.state == MatchTileState.MATCHED }

    @Test
    fun `a match quiz runs to its summary and records each kana once`() = runTest(dispatcher) {
        for (direction in ReadingDirection.entries) {
            val reading = FakeReadingProgressRepository()
            val vm = matchQuiz(items = 8, reading = reading) {
                setReadingDirection(direction)
                setTimerMode(QuizTimerMode.STOPWATCH)
            }
            assertEquals(5, vm.match.board.left.size)
            assertEquals(6, vm.match.board.right.size)
            val kana = if (direction == ReadingDirection.KANA_TO_ROMAJI) vm.match.board.left else vm.match.board.right
            assertTrue(kana.all { it.text in "あいうえおかきくけこさしすせそ" })

            // Two misses on one item and one on another.
            val (first, second) = vm.match.board.left.map { it.key!! }
            for (key in listOf(first, second, first)) {
                assertNull(vm.missPair(key)!!.kana)
                pass(600)
            }
            assertEquals(mapOf(first to 0, second to 0), vm.quiz.results)
            assertEquals(MatchFeedback("Matched!", vm.quiz.items.first { it.key == first }.answer), vm.matchPair(first))
            assertEquals(0, vm.quiz.streak)
            pass(600)
            repeat(7) {
                assertEquals(QuizStage.RUNNING, vm.quiz.stage)
                assertNotNull(vm.matchPair()!!.kana)
                pass(if (it < 6) 600 else 599)
            }
            assertEquals(6, vm.quiz.streak)
            assertEquals(8, vm.match.matchedPairs)
            assertEquals(QuizStage.RUNNING, vm.quiz.stage)
            pass(1)
            assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
            // The clock stopped at the last pair.
            assertEquals(9 * 600L + 600, vm.quiz.elapsedMillis)
            assertEquals(6, vm.quiz.results.values.count { it == 100 })
            assertEquals(vm.quiz.items.map { it.answer }.toSet(), reading.recorded.map { it.itemKey }.toSet())
            assertEquals(8, reading.recorded.size)
            assertEquals(2, reading.recorded.count { !it.correct })
            assertTrue(reading.recorded.none { it.typed })
        }
    }

    @Test
    fun `new tiles wait for the latest match but never too long`() = runTest(dispatcher) {
        val vm = matchQuiz(items = 15)
        vm.matchPair()
        pass(599)
        assertEquals(1, vm.matchedTiles())
        vm.matchPair() // at 599, so the refill moves to 1199
        pass(599)
        assertEquals(2, vm.matchedTiles())
        vm.matchPair() // at 1198, and 1200 is the limit
        pass(1)
        assertEquals(3, vm.matchedTiles())
        pass(1)
        assertEquals(0, vm.matchedTiles())
        assertEquals(5, vm.match.board.left.open().size)
        // The limit starts over with the next match.
        vm.matchPair()
        pass(599)
        assertEquals(1, vm.matchedTiles())
        pass(1)
        assertEquals(0, vm.matchedTiles())
    }

    @Test
    fun `a wrong pair is marked for 600ms while the rest stays usable`() = runTest(dispatcher) {
        val vm = matchQuiz(items = 5)
        val key = vm.match.board.left.first().key!!
        assertEquals(MatchFeedback("Not a match, try again"), vm.missPair(key))
        pass(300)
        val other = vm.match.board.right.open().first { it.key != null && it.key != key }.key!!
        assertNotNull(vm.matchPair(other)!!.kana)
        pass(299)
        assertEquals(1, vm.match.board.left.count { it.state == MatchTileState.WRONG })
        pass(1)
        assertEquals(0, vm.match.board.left.count { it.state == MatchTileState.WRONG })
        assertEquals("Matched!", vm.matchPair(key)!!.text)
    }

    @Test
    fun `eleven words with meanings are matched in groups of six and five`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = matchWordQuiz(11, reading)
        assertEquals(listOf(6, 6, 5, 5), vm.match.rounds.map { it.items.size })
        assertEquals(listOf(false, true, false, true), vm.match.rounds.map { it.meaning })
        assertEquals(22, vm.match.totalPairs)
        val missedReading = vm.match.rounds[0].items[0].key
        val missedMeaning = vm.match.rounds[2].items[1].key
        val prompts = mutableMapOf<Int, MutableSet<String>>()
        while (vm.quiz.stage == QuizStage.RUNNING) {
            val round = vm.match.roundIndex
            prompts.getOrPut(round) { mutableSetOf() } += vm.match.board.left.open().map { it.text }
            // Matching a reading counts nothing yet: only the first group is done here.
            if (round == 2) assertEquals(6, reading.recorded.size)
            val onBoard = vm.match.board.left.open().map { it.key!! }
            for ((missRound, key) in listOf(0 to missedReading, 3 to missedMeaning)) {
                if (round == missRound && key in onBoard && vm.quiz.results[key] == null) {
                    vm.missPair(key)
                    pass(600)
                }
            }
            vm.matchPair()
            pass(600)
        }
        assertEquals(prompts[0], prompts[1])
        assertEquals(prompts[2], prompts[3])
        assertEquals(setOf(missedReading, missedMeaning), vm.quiz.results.filterValues { it == 0 }.keys)
        assertEquals(9, vm.quiz.results.values.count { it == 100 })
        assertEquals(11, reading.recorded.size)
        assertEquals(setOf(missedReading, missedMeaning), reading.recorded.filter { !it.correct }.map { it.itemKey }.toSet())
    }

    @Test
    fun `match groups are nearly equal`() {
        val items = List(100) { CharQuizItem(character("$it", "あ", it)) }
        for (count in 1..100) {
            val sizes = matchRounds(items.take(count), withMeanings = true).filter { it.meaning }.map { it.items.size }
            assertEquals(count, sizes.sum())
            assertTrue(sizes.max() <= 10 && sizes.max() - sizes.min() <= 1)
            assertEquals((count + 9) / 10, sizes.size)
        }
    }

    @Test
    fun `at zero a missed pair is wrong and an unfinished one not reached`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = matchWordQuiz(3, reading) {
            setTimerMode(QuizTimerMode.COUNTDOWN)
            setTimeLimit(15)
        }
        val (missed, open, done) = vm.quiz.items.map { it.key }
        vm.missPair(missed)
        pass(600)
        repeat(3) { vm.matchPair() }
        pass(600)
        assertTrue(vm.match.round.meaning)
        assertNull(vm.match.feedback)
        assertEquals(setOf(missed), vm.quiz.results.keys)
        vm.matchPair(done)
        pass(13_800)
        assertTrue(vm.quiz.timedOut)
        assertEquals(mapOf(missed to 0, done to 100), vm.quiz.results)
        assertEquals(listOf(open), listOf(missed, open, done).filter { vm.quiz.notReached(it) })
        assertNull(vm.matchTap(MatchSide.LEFT, 0))
        pass(5_000)
        assertEquals(2, reading.recorded.size)
        vm.retryWrong()
        assertEquals(setOf(missed, open), vm.quiz.items.map { it.key }.toSet())
    }

    @Test
    fun `the countdown stops at the last pair`() = runTest(dispatcher) {
        val vm = matchQuiz(items = 2) { setTimerMode(QuizTimerMode.COUNTDOWN) }
        // A missed item is answered but still on the board, so the clock runs on.
        for (key in vm.quiz.items.map { it.key }) vm.missPair(key).also { pass(600) }
        assertNotNull(vm.quiz.countdownSince)
        vm.matchPair()
        pass(13_700) // 14.9 of 15 seconds
        vm.matchPair()
        pass(599)
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        pass(1)
        assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
        assertFalse(vm.quiz.timedOut)
        assertEquals(100L, vm.quiz.timeLeftMillis())
    }

    @Test
    fun `a waiting refill or summary never touches a newer run`() = runTest(dispatcher) {
        // Closed during a refill, then during the wait for the summary.
        for (items in listOf(8, 1)) {
            val vm = matchQuiz(items)
            vm.matchPair()
            pass(300)
            vm.closeQuiz()
            pass(300)
            assertNull(vm.uiState.value.quiz)

            // Closed and started again within the wait.
            vm.openQuiz(kind = QuizKind.READING)
            vm.setQuizCount(items)
            vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
            vm.startQuiz()
            vm.matchPair()
            pass(100)
            vm.closeQuiz()
            vm.openQuiz(kind = QuizKind.READING)
            vm.setQuizCount(items)
            vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
            vm.startQuiz()
            vm.matchPair()
            pass(599)
            assertEquals(1, vm.matchedTiles())
            assertEquals(QuizStage.RUNNING, vm.quiz.stage)
            pass(1)
            if (items == 1) assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
            else assertEquals(0, vm.matchedTiles())
        }
    }

    @Test
    fun `a retake keeps matching and its direction even for one item`() = runTest(dispatcher) {
        val vm = matchQuiz(items = 3) { setReadingDirection(ReadingDirection.ROMAJI_TO_KANA) }
        val missed = vm.quiz.items.first().key
        vm.missPair(missed)
        pass(600)
        repeat(3) { vm.matchPair(); pass(600) }
        vm.retryWrong()
        assertEquals(listOf(missed), vm.quiz.items.map { it.key })
        assertEquals(1, vm.match.board.left.size)
        assertEquals(3, vm.match.board.right.size)
        assertEquals(vm.quiz.items.single().prompt, vm.match.board.left.single().text)
        assertTrue(vm.quiz.results.isEmpty())
        vm.matchPair()
        pass(600)
        assertEquals(mapOf(missed to 100), vm.quiz.results)
        vm.startQuiz() // Quiz again
        assertEquals(3, vm.quiz.items.size)
        assertEquals(0, vm.match.matchedPairs)
    }

    @Test
    fun `marks and kana that share a romaji get their own labels`() = runTest(dispatcher) {
        fun kana(id: String, glyph: String, romaji: String) = character(id, glyph, 1).copy(romaji = romaji)
        val vm = buildViewModel(
            characters = listOf(
                kana("1", "ウィ", "wi"), kana("2", "ヰ", "wi"), kana("3", "ー", "-"), kana("4", "ア", "a"),
            ).map { it.copy(script = Script.KATAKANA) },
        )
        runCurrent()
        vm.setActiveScript(Script.KATAKANA)
        vm.setIncludeExtended(true)
        runCurrent()
        vm.openQuiz(kind = QuizKind.READING)
        vm.setQuizCount(4)
        vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
        vm.startQuiz()
        assertEquals(
            setOf("wi · combination", "wi · historical kana", "long vowel", "a"),
            vm.match.board.right.map { it.text }.toSet(),
        )
        // The plain "wi" of the pool must not stand next to one of them.
        repeat(20) {
            vm.setQuizCount(2)
            vm.startQuiz()
            val asksWi = vm.quiz.items.any { it.prompt == "wi" }
            assertFalse(asksWi && vm.match.board.right.any { it.text == "wi" })
        }
    }

    @Test
    fun `installer errors and denied permission remain retryable`() = runTest(dispatcher) {
        var failure = "settings"
        val vm = buildViewModel(updater = object : AppUpdater {
            override suspend fun check() = UpdateInfo("9", "notes", "url")
            override fun canInstall() = failure !in listOf("settings", "denied")
            override fun requestInstallPermission() {
                if (failure == "settings") throw UpdateHandoffException("settings")
            }
            override suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): java.io.File {
                if (failure == "truncated") throw java.io.IOException(failure)
                return java.io.File("test")
            }
            override fun install(apk: java.io.File) {
                if (failure == "installer") throw UpdateHandoffException(failure)
            }
        })
        advanceUntilIdle()
        for (error in listOf("settings", "denied", "truncated", "installer")) {
            failure = error
            vm.retryUpdate()
            advanceUntilIdle()
            vm.resumeUpdate()
            val state = vm.uiState.value.updateState as UpdateState.Failed
            assertTrue(state.message.contains(error))
        }
        failure = ""
        vm.retryUpdate()
        advanceUntilIdle()
        assertEquals(UpdateState.Idle, vm.uiState.value.updateState)
    }

    @Test
    fun `delayed geometry uses the original ink and cannot replace a newer card`() = runTest(dispatcher) {
        val history = FakePracticeRepository()
        val vm = buildViewModel(practiceRepository = history, grading = dispatcher)
        runCurrent()
        vm.openQuiz()
        vm.startQuiz()
        val first = vm.uiState.value.quiz!!.current!!
        val original = inkSession()
        vm.quizSubmit(original, cell())
        vm.quizSubmit(inkSession(), cell())
        original.strokes.clear()
        vm.quizAdvance()
        val last = vm.uiState.value.quiz!!.current!!
        vm.quizSubmit(inkSession(), cell())
        advanceUntilIdle()
        assertEquals(2, history.recorded.size)
        assertTrue(vm.uiState.value.quiz!!.results.getValue(first.key) > 80)
        assertEquals(last.answer, vm.uiState.value.lastScoredCharacter)
    }

    @Test
    fun `retrying a failed save retains the answer and cannot count it twice`() = runTest(dispatcher) {
        val history = FakePracticeRepository(failOnce = true)
        val vm = buildViewModel(practiceRepository = history)
        advanceUntilIdle()
        vm.openQuiz()
        vm.startQuiz()
        vm.quizSubmit(inkSession(), cell())
        vm.quizAdvance()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.storageError)
        assertTrue(history.recorded.isEmpty())
        vm.resolveStorageError(true)
        vm.resolveStorageError(true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.storageError)
        assertEquals(1, history.recorded.size)
    }

    @Test
    fun `starter transaction completing after a tap preserves the chosen sheet`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = buildViewModel(
            practiceSetRepository = FakePracticeSetRepository(gate),
            settings = FakeSettingsRepository().apply { seededDefaults = false },
        )
        vm.setAppMode(AppMode.WRITING)
        runCurrent()
        vm.practiceWord(aiWord())
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(aiWord(), vm.uiState.value.freeWord)
        assertFalse(vm.uiState.value.isLibraryOpen)
    }

    // ---- Today's 10 -------------------------------------------------------

    private val fortyKana = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらり"
        .mapIndexed { i, glyph -> character("t$i", "$glyph", i + 1) }

    private val firstTen = fortyKana.take(10).map { it.character }.toSet()

    private val PracticeViewModel.asked get() = quiz.items.map { it.answer }.toSet()

    /** A Library in [mode] on tab [section], with forty kana and a word for each of them. */
    private fun kotlinx.coroutines.test.TestScope.tenLibrary(
        mode: AppMode = AppMode.READING,
        section: Int = 0,
        reading: FakeReadingProgressRepository = FakeReadingProgressRepository(),
        writing: FakePracticeRepository = FakePracticeRepository(),
        bests: FakePersonalBestRepository = FakePersonalBestRepository(),
    ): PracticeViewModel {
        val vm = buildViewModel(
            characters = fortyKana, words = fortyKana.map { VocabularyWord.fromKana("あ${it.character}", "means ${it.id}") },
            readingProgressRepository = reading, practiceRepository = writing, bests = bests,
        )
        runCurrent()
        vm.setAppMode(mode)
        vm.setLibrarySection(section)
        runCurrent()
        return vm
    }

    private fun PracticeViewModel.answerAll() = repeat(quiz.items.size) { readingResult(true); quizAdvance() }

    @Test
    fun `today's 10 opens running in both tracks, for kana and words`() = runTest(dispatcher) {
        for (mode in AppMode.entries) for (section in 0..2) {
            val vm = tenLibrary(mode, section)
            vm.startTodaysTen()
            vm.startTodaysTen()
            runCurrent()
            val quiz = vm.quiz
            val words = section == 1
            assertEquals(QuizStage.RUNNING, quiz.stage)
            assertEquals(1L, quiz.runId)
            assertEquals(if (mode == AppMode.READING) QuizKind.READING else QuizKind.WRITING, quiz.kind)
            assertEquals(QuizTimerMode.OFF, quiz.timerMode)
            assertEquals(ReadingAnswerStyle.CHOICE, quiz.readingAnswerStyle)
            assertEquals(ReadingDirection.KANA_TO_ROMAJI, quiz.readingDirection)
            assertFalse(quiz.readingTestMeaning)
            assertEquals(if (words) firstTen.map { "あ$it" }.toSet() else firstTen, vm.asked)
            if (mode == AppMode.READING) assertEquals(40, quiz.options.readings.size)
            vm.closeQuiz()
            assertEquals(section, vm.uiState.value.librarySection)
            assertFalse(vm.uiState.value.pendingOpenSetsManager)
        }
    }

    @Test
    fun `finished items make room in the next mix without a restart`() = runTest(dispatcher) {
        val reading = FakeReadingProgressRepository()
        val vm = tenLibrary(reading = reading)
        vm.startTodaysTen()
        runCurrent()
        vm.answerAll()
        assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
        runCurrent()
        vm.closeQuiz()
        vm.startTodaysTen()
        runCurrent()
        assertEquals(fortyKana.drop(10).take(10).map { it.character }.toSet(), vm.asked)
        vm.closeQuiz()

        // The same in writing, where scored rows carry the date.
        val writer = tenLibrary(AppMode.WRITING)
        writer.startTodaysTen()
        runCurrent()
        repeat(10) { writer.quizSubmit(inkSession(), cell()); runCurrent(); writer.quizAdvance() }
        writer.closeQuiz()
        writer.startTodaysTen()
        runCurrent()
        assertEquals(fortyKana.drop(10).take(10).map { it.character }.toSet(), writer.asked)
    }

    @Test
    fun `quiz again brings a new mix even if nothing was saved, also after a retake`() = runTest(dispatcher) {
        val vm = tenLibrary()
        vm.startTodaysTen()
        runCurrent()
        vm.readingResult(true)
        repeat(10) { vm.quizAdvance() } // nine skipped
        vm.retryWrong()
        assertTrue(vm.quiz.retake && vm.quiz.todaysTen)
        assertEquals(9, vm.quiz.items.size)
        repeat(9) { vm.quizAdvance() }
        vm.startQuiz()
        vm.startQuiz()
        runCurrent()
        assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        assertEquals(3L, vm.quiz.runId)
        assertFalse(vm.quiz.retake)
        assertEquals(fortyKana.drop(10).take(10).map { it.character }.toSet(), vm.asked)
    }

    @Test
    fun `weak items come first and a failed read only loses the dates`() = runTest(dispatcher) {
        fun progress(i: Int, right: Int) = ReadingProgress(fortyKana[i].character, 10, right, 0, 0)
        val reading = FakeReadingProgressRepository((20..26).map { progress(it, it - 20) })
        for (fail in listOf(false, true)) {
            reading.readsFail = fail
            // Two of the weakest were answered today, which only the dates tell.
            for (i in 20..21) reading.dates[fortyKana[i].character] = fixedClock.millis()
            val vm = tenLibrary(reading = reading)
            vm.startTodaysTen()
            runCurrent()
            val seen = if (fail) 20..26 else 22..26
            val new = 10 - seen.count()
            assertEquals((seen + (0 until new)).map { fortyKana[it].character }.toSet(), vm.asked)
            assertNull(vm.uiState.value.storageError)
        }
    }

    @Test
    fun `leaving before today's 10 has opened cancels it`() = runTest(dispatcher) {
        val leave = listOf<(PracticeViewModel) -> Unit>(
            { it.setLibrarySection(1); runCurrent(); it.setLibrarySection(0) },
            { it.setAppMode(AppMode.WRITING); runCurrent(); it.setAppMode(AppMode.READING) },
            { it.goToOpening(); runCurrent(); it.setAppMode(AppMode.READING) },
            { it.openReadingFlashcardsForCharacter(fortyKana[0]); runCurrent(); it.closeReadingFlashcards() },
            { it.openQuiz(kind = QuizKind.READING); runCurrent(); it.closeQuiz() },
            // A tap on the widget, while the Library hasn't answered it yet.
            { it.requestKana(fortyKana[0].character); runCurrent(); it.dropKanaRequest() },
        )
        for (go in leave) {
            val reading = FakeReadingProgressRepository()
            val vm = tenLibrary(reading = reading)
            val gate = CompletableDeferred<Unit>()
            reading.gate = gate
            vm.startTodaysTen()
            runCurrent()
            vm.startTodaysTen() // does nothing meanwhile
            go(vm)
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, reading.reads)
            assertNull(vm.uiState.value.quiz)
            // And it can be started again.
            vm.startTodaysTen()
            runCurrent()
            assertEquals(QuizStage.RUNNING, vm.quiz.stage)
        }

        // Closing the summary while "Quiz again" works out its mix.
        val reading = FakeReadingProgressRepository()
        val vm = tenLibrary(reading = reading)
        vm.startTodaysTen()
        runCurrent()
        vm.answerAll()
        reading.gate = CompletableDeferred()
        vm.startQuiz()
        runCurrent()
        vm.closeQuiz()
        reading.gate!!.complete(Unit)
        runCurrent()
        assertNull(vm.uiState.value.quiz)
    }

    @Test
    fun `today's 10 needs the library`() = runTest(dispatcher) {
        val vm = tenLibrary(AppMode.WRITING)
        vm.practiceCharacter(fortyKana[0])
        vm.startTodaysTen()
        vm.goToOpening()
        vm.startTodaysTen()
        runCurrent()
        assertNull(vm.uiState.value.quiz)
    }

    // ---- personal bests ---------------------------------------------------

    /** A reading quiz over [items] kana, set up by [setUp] and started. */
    private fun kotlinx.coroutines.test.TestScope.bestQuiz(
        bests: FakePersonalBestRepository,
        items: Int = 3,
        setUp: PracticeViewModel.() -> Unit = { setTimerMode(QuizTimerMode.STOPWATCH) },
    ): PracticeViewModel {
        val vm = tenLibrary(bests = bests)
        vm.openQuiz(kind = QuizKind.READING)
        vm.setQuizCount(items)
        vm.setUp()
        vm.startQuiz()
        runCurrent()
        return vm
    }

    @Test
    fun `a clean run saves its best once and stopwatch and countdown share it`() = runTest(dispatcher) {
        val bests = FakePersonalBestRepository()
        val vm = bestQuiz(bests)
        repeat(3) { pass(2_000); vm.readingResult(true); pass(500); if (it < 2) vm.quizAdvance() }
        pass(60_000) // reading the last answer costs nothing
        assertTrue(bests.offered.isEmpty())
        vm.quizAdvance()
        vm.quizAdvance()
        runCurrent()
        assertEquals(7_000L, vm.quiz.elapsedMillis)
        assertEquals(listOf(7_000L), bests.offered)
        assertNull(vm.quiz.bestResult!!.previous)
        assertTrue(vm.quiz.bestResult!!.isNew)

        // The setup card follows every change.
        fun shown() = vm.uiState.value.bestTimeFor(vm.quiz)
        vm.openQuiz(kind = QuizKind.READING)
        vm.setQuizCount(3)
        assertNull(shown()) // no clock
        vm.setTimerMode(QuizTimerMode.COUNTDOWN)
        assertEquals(7_000L, shown())
        vm.setReadingTestMeaning(true) // kana have none
        assertEquals(7_000L, shown())
        vm.setQuizCount(4)
        assertNull(shown())
        vm.setQuizCount(3)
        vm.setReadingDirection(ReadingDirection.ROMAJI_TO_KANA)
        assertNull(shown())
        vm.setReadingDirection(ReadingDirection.KANA_TO_ROMAJI)
        vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
        assertNull(shown())
        vm.setReadingAnswerStyle(ReadingAnswerStyle.CHOICE)
        vm.startQuiz()
        repeat(3) { pass(2_000); vm.readingResult(true); vm.quizAdvance() }
        runCurrent()
        assertEquals(listOf(7_000L, 6_000L), bests.offered)
        assertEquals(7_000L, vm.quiz.bestResult!!.previous)
        assertEquals(6_000L, vm.uiState.value.bestTimeFor(vm.quiz))

        // Just as fast again is no new best.
        vm.startQuiz()
        repeat(3) { pass(2_000); vm.readingResult(true); vm.quizAdvance() }
        runCurrent()
        assertFalse(vm.quiz.bestResult!!.isNew)
    }

    @Test
    fun `mistakes, skips, timeouts and retakes never set a best`() = runTest(dispatcher) {
        val bests = FakePersonalBestRepository()
        // Corrected after going back, in full and halfway through a word.
        for (mistake in listOf<PracticeViewModel.() -> Unit>({ readingResult(false) }, { readingMistake() })) {
            val vm = bestQuiz(bests)
            vm.readingResult(true)
            vm.quizAdvance()
            mistake(vm)
            vm.quizAdvance()
            vm.quizBack()
            vm.readingResult(true)
            vm.quizAdvance()
            vm.readingResult(true)
            vm.quizAdvance()
            runCurrent()
            assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
            assertEquals(3, vm.quiz.results.values.count { it == 100 })
            assertNull(vm.quiz.bestResult)
        }
        val skipped = bestQuiz(bests)
        skipped.quizAdvance()
        repeat(2) { skipped.readingResult(true); skipped.quizAdvance() }
        skipped.retryWrong()
        skipped.answerAll() // a clean retake
        runCurrent()
        val late = bestQuiz(bests) { setTimerMode(QuizTimerMode.COUNTDOWN); setTimeLimit(15) }
        repeat(2) { late.readingResult(true); late.quizAdvance() }
        pass(15_000)
        assertTrue(late.quiz.timedOut)
        // Without a clock there is nothing to save either.
        bestQuiz(bests) {}.run { answerAll(); runCurrent(); assertNull(quiz.elapsedMillis) }
        assertTrue(bests.offered.isEmpty())
    }

    @Test
    fun `both clocks leave out reading the last answer and go on for a skipped item`() = runTest(dispatcher) {
        for (mode in listOf(QuizTimerMode.STOPWATCH, QuizTimerMode.COUNTDOWN)) {
            val bests = FakePersonalBestRepository()
            val vm = bestQuiz(bests, items = 2) { setTimerMode(mode); setTimeLimit(60) }
            vm.quizAdvance()
            pass(5_000)
            vm.readingResult(true)
            pass(30_000)
            vm.quizBack()
            pass(4_000)
            vm.readingResult(true)
            pass(30_000)
            vm.quizBack() // nothing to go back to
            vm.quizAdvance()
            pass(30_000)
            vm.quizAdvance()
            runCurrent()
            assertEquals(listOf(9_000L), bests.offered)
        }
    }

    @Test
    fun `matching is timed without a timer and a miss rules it out`() = runTest(dispatcher) {
        val bests = FakePersonalBestRepository()
        fun setUp(vm: PracticeViewModel) = vm.setReadingAnswerStyle(ReadingAnswerStyle.MATCH)
        val vm = bestQuiz(bests) { setUp(this) }
        repeat(3) { pass(1_000); vm.matchPair() }
        assertTrue(bests.offered.isEmpty())
        pass(600)
        assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
        assertEquals(listOf(3_000L), bests.offered)
        assertTrue(vm.quiz.bestResult!!.isNew)
        vm.startQuiz()
        vm.missPair()
        pass(600)
        repeat(3) { vm.matchPair() }
        pass(600)
        assertEquals(QuizStage.SUMMARY, vm.quiz.stage)
        assertEquals(1, bests.offered.size)
        assertNull(vm.quiz.bestResult)
        assertEquals(3_000L, vm.uiState.value.bestTimeFor(vm.quiz))
    }

    @Test
    fun `an edited set starts fresh and a renamed one keeps its best`() = runTest(dispatcher) {
        val sets = FakePracticeSetRepository()
        val id = sets.createSet("Two", PracticeSetType.CHARACTERS, Script.HIRAGANA, listOf("あ", "い"))
        val vm = buildViewModel(practiceSetRepository = sets)
        runCurrent()
        vm.openQuiz(id, QuizKind.READING)
        vm.setTimerMode(QuizTimerMode.STOPWATCH)
        vm.startQuiz()
        pass(1_000)
        vm.answerAll()
        runCurrent()
        fun shown(): Long? {
            vm.openQuiz(id, QuizKind.READING)
            vm.setQuizCount(2)
            vm.setTimerMode(QuizTimerMode.STOPWATCH)
            return vm.uiState.value.bestTimeFor(vm.quiz)
        }
        sets.renameSet(id, "Pair")
        runCurrent()
        assertEquals(1_000L, shown())
        sets.editSet(id, "Pair", listOf("あ", "い", "う"))
        runCurrent()
        assertNull(shown())
    }

    @Test
    fun `a best that couldn't be saved can be retried and is shown only then`() = runTest(dispatcher) {
        val bests = FakePersonalBestRepository().apply { failOnce = true }
        val vm = bestQuiz(bests)
        pass(3_000)
        vm.answerAll()
        runCurrent()
        assertNull(vm.quiz.bestResult)
        assertNotNull(vm.uiState.value.storageError)
        vm.resolveStorageError(retry = true)
        runCurrent()
        assertTrue(vm.quiz.bestResult!!.isNew)
        assertEquals(listOf(3_000L), bests.offered)
    }

    private class FakeCharacterRepository(
        private val characters: List<HiraganaCharacter>,
    ) : CharacterRepository {
        override suspend fun getCharacters(): List<HiraganaCharacter> = characters
    }

    private class FakePracticeRepository(
        /** Every recorded attempt is appended here so tests can assert on persistence. */
        val recorded: MutableList<PracticeAttempt> = mutableListOf(),
        /** Preset per-glyph score summaries the VM's collector will publish. */
        private val summaries: List<CharacterScoreSummary> = emptyList(),
        var failOnce: Boolean = false,
        /** Dates from before the test; [recorded] attempts come on top. */
        private val dates: Map<String, Long> = emptyMap(),
    ) : PracticeRepository {
        /** Ids are 1-based row indices, mirroring Room's autoGenerate. */
        override suspend fun recordAttempts(attempts: List<PracticeAttempt>): List<Long> {
            if (failOnce) {
                failOnce = false
                error("disk full")
            }
            return attempts.map { recordAttempt(it) }
        }
        private fun recordAttempt(attempt: PracticeAttempt): Long {
            recorded.add(attempt)
            return recorded.size.toLong()
        }

        /** Applies the refinement in place, so tests see the stored headline. */
        override suspend fun updateHeadline(id: Long, headline: Int) {
            val index = (id - 1).toInt()
            recorded.getOrNull(index)?.let {
                recorded[index] = it.copy(headlineScore = headline.toFloat())
            }
        }

        override fun observeAttempts(): Flow<List<PracticeAttempt>> = emptyFlow()
        override suspend fun lastPracticed() = dates + recorded.associate { it.character to it.createdAt }
        override fun observeScoreSummaries(): Flow<List<CharacterScoreSummary>> = flowOf(summaries)
    }

    private class FakeVocabularyRepository(
        private val words: List<VocabularyWord> = emptyList(),
    ) : VocabularyRepository {
        override suspend fun getWords(): List<VocabularyWord> = words
        override suspend fun getProgress(): List<VocabularyProgress> = emptyList()
        override suspend fun unlock(kana: String, atMillis: Long) = Unit
        override suspend fun recordPractice(kana: String, atMillis: Long) = Unit
    }

    /** Returns UNAVAILABLE immediately — the common no-op recognizer. */
    private class FakeRecognizer : HandwritingRecognizer {
        override suspend fun recognize(
            strokes: List<List<RecognizerStrokePoint>>,
            target: String,
        ): RecognitionResult = RecognitionResult.UNAVAILABLE
    }

    /** No-op pronunciation engine — the VM only forwards calls to it. */
    private class FakePronunciationPlayer(
        initial: VoiceStatus = VoiceStatus.UNAVAILABLE,
    ) : PronunciationPlayer {
        override val status = MutableStateFlow(initial)
        override fun play(glyph: String) {}
        override fun refresh() {}
        override fun release() {}
    }

    /**
     * Suspends each [recognize] on a per-target [CompletableDeferred] so the
     * test controls exactly when (and in what order) results resolve.
     */
    private class ControllableRecognizer : HandwritingRecognizer {
        private val gates = mutableMapOf<String, CompletableDeferred<RecognitionResult>>()

        override suspend fun recognize(
            strokes: List<List<RecognizerStrokePoint>>,
            target: String,
        ): RecognitionResult {
            val gate = gates.getOrPut(target) { CompletableDeferred() }
            return gate.await()
        }

        fun complete(target: String, result: RecognitionResult) {
            gates.getOrPut(target) { CompletableDeferred() }.complete(result)
        }
    }

    /**
     * In-memory settings: stores whatever is set, returns the documented
     * defaults otherwise (scoringMode FORM, activeScript HIRAGANA, all opt-ins
     * false, grid/ghost true, layout SINGLE, library-grid false).
     */
    private class FakeSettingsRepository : SettingsRepository {
        private var beginner = false
        private var grid = true
        private var ghost = true
        private var layout = PracticeLayout.SINGLE
        private var script = Script.HIRAGANA
        private var diacritics = false
        private var yoon = false
        private var extended = false
        private var scoringMode = ScoringMode.FORM
        private var libraryGridView = false
        var sectionPref = 0
        private var setsSortPref: String? = null
        // Defaults to true so unrelated tests don't seed the built-in sets; the
        // seeding tests set it explicitly.
        var seededDefaults = true
        private var brushInkColor = 0xFF20222E.toInt()
        private var brushInkColorDark = 0xFFE9EAEC.toInt()
        private var appearance = AppearanceMode.LIGHT
        private var brushEffect = BrushEffect.BRUSH
        private var autoNarrate = false
        private var readingAutoSpeak = true
        private var readingMeaningPractice = false
        private var characterForm = CharacterForm.PRINTED

        override fun isBeginnerMode(): Boolean = beginner
        override fun setBeginnerMode(enabled: Boolean) { beginner = enabled }
        override fun isGridEnabled(): Boolean = grid
        override fun setGridEnabled(enabled: Boolean) { grid = enabled }
        override fun isGhostEnabled(): Boolean = ghost
        override fun setGhostEnabled(enabled: Boolean) { ghost = enabled }
        override fun getPracticeLayout(): PracticeLayout = layout
        override fun setPracticeLayout(layout: PracticeLayout) { this.layout = layout }
        override fun getActiveScript(): Script = script
        override fun setActiveScript(script: Script) { this.script = script }
        override fun isDiacriticsIncluded(): Boolean = diacritics
        override fun setDiacriticsIncluded(included: Boolean) { diacritics = included }
        override fun isYoonIncluded(): Boolean = yoon
        override fun setYoonIncluded(included: Boolean) { yoon = included }
        override fun isExtendedIncluded(): Boolean = extended
        override fun setExtendedIncluded(included: Boolean) { extended = included }
        override fun getScoringMode(): ScoringMode = scoringMode
        override fun setScoringMode(mode: ScoringMode) { scoringMode = mode }
        override fun isLibraryGridView(): Boolean = libraryGridView
        override fun setLibraryGridView(gridView: Boolean) { libraryGridView = gridView }
        override fun getLibrarySection(): Int = sectionPref
        override fun setLibrarySection(index: Int) { sectionPref = index }
        override fun getSetsSortKey(): String? = setsSortPref
        override fun setSetsSortKey(key: String) { setsSortPref = key }
        override fun hasSeededDefaultSets(): Boolean = seededDefaults
        override fun getBrushInkColor(): Int = brushInkColor
        override fun setBrushInkColor(color: Int) { brushInkColor = color }
        override fun getBrushInkColorDark(): Int = brushInkColorDark
        override fun setBrushInkColorDark(color: Int) { brushInkColorDark = color }
        override fun getBrushEffect(): BrushEffect = brushEffect
        override fun setBrushEffect(effect: BrushEffect) { brushEffect = effect }
        override fun isAutoNarrateEnabled(): Boolean = autoNarrate
        override fun setAutoNarrateEnabled(enabled: Boolean) { autoNarrate = enabled }
        override fun isReadingAutoSpeakEnabled(): Boolean = readingAutoSpeak
        override fun setReadingAutoSpeakEnabled(enabled: Boolean) { readingAutoSpeak = enabled }
        override fun isReadingMeaningPractice(): Boolean = readingMeaningPractice
        override fun setReadingMeaningPractice(enabled: Boolean) { readingMeaningPractice = enabled }
        private var mnemonics = true
        override fun isMnemonicsEnabled(): Boolean = mnemonics
        override fun setMnemonicsEnabled(enabled: Boolean) { mnemonics = enabled }
        private var kanjiHints = false
        override fun isKanjiHintsEnabled(): Boolean = kanjiHints
        override fun setKanjiHintsEnabled(enabled: Boolean) { kanjiHints = enabled }
        private var mnemonicChoices = mapOf<String, String>()
        override fun getMnemonicChoices(): Map<String, String> = mnemonicChoices
        override fun setMnemonicChoices(choices: Map<String, String>) {
            mnemonicChoices = choices
        }
        private var customMnemonics = mapOf<String, List<KanaMnemonic>>()
        override fun getCustomMnemonics(): Map<String, List<KanaMnemonic>> = customMnemonics
        override fun setCustomMnemonics(customs: Map<String, List<KanaMnemonic>>) {
            customMnemonics = customs
        }
        override fun getCharacterForm(): CharacterForm = characterForm
        override fun setCharacterForm(form: CharacterForm) { characterForm = form }
        private var appModeValue: AppMode? = null
        override fun getAppMode(): AppMode? = appModeValue
        override fun setAppMode(mode: AppMode) { appModeValue = mode }
        override fun getAppearance(): AppearanceMode = appearance
        override fun setAppearance(mode: AppearanceMode) { appearance = mode }
        private var skippedUpdate: String? = null
        override fun getSkippedUpdateVersion(): String? = skippedUpdate
        override fun setSkippedUpdateVersion(versionName: String) { skippedUpdate = versionName }
    }

    /** No-op updater: the launch check finds nothing, so no dialog is offered. */
    private class FakeAppUpdater : AppUpdater {
        override suspend fun check(): UpdateInfo? = null
        override suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit) =
            java.io.File("unused")
        override fun canInstall(): Boolean = true
        override fun requestInstallPermission() {}
        override fun install(apk: java.io.File) {}
    }

    /** One captured [ReadingProgressRepository.record] call. */
    private data class RecordedReading(
        val itemKey: String,
        val typed: Boolean,
        val correct: Boolean,
    )

    /** Observes canned progress and captures what the ViewModel records. */
    private class FakeReadingProgressRepository(
        private val progress: List<ReadingProgress> = emptyList(),
    ) : ReadingProgressRepository {
        val recorded = mutableListOf<RecordedReading>()
        val dates = mutableMapOf<String, Long>()
        var readsFail = false
        /** Holds back [lastPracticed] until completed. */
        var gate: CompletableDeferred<Unit>? = null
        var reads = 0

        override suspend fun lastPracticed(): Map<String, Long> {
            reads++
            gate?.await()
            if (readsFail) error("no dates")
            return dates.toMap()
        }

        override fun observe(): Flow<List<ReadingProgress>> = MutableStateFlow(progress)

        override suspend fun record(itemKey: String, typed: Boolean, correct: Boolean, answeredAt: Long) {
            recorded += RecordedReading(itemKey, typed, correct)
            dates[itemKey] = answeredAt
        }
    }

    private class FakePersonalBestRepository : PersonalBestRepository {
        val times = MutableStateFlow<Map<String, Long>>(emptyMap())
        /** Every time handed in, whether it was a new best or not. */
        val offered = mutableListOf<Long>()
        var failOnce = false

        override fun observe(): Flow<Map<String, Long>> = times

        override suspend fun record(setup: String, millis: Long, achievedAt: Long): Long? {
            if (failOnce) {
                failOnce = false
                error("disk full")
            }
            offered += millis
            val previous = times.value[setup]
            if (previous == null || millis < previous) times.value += setup to millis
            return previous
        }
    }

    private class FakePracticeSetRepository(private val seedGate: CompletableDeferred<Unit>? = null) : PracticeSetRepository {
        private val sets = MutableStateFlow<List<PracticeSet>>(emptyList())
        private var nextId = 1L

        override fun observeSets(): Flow<List<PracticeSet>> = sets

        override suspend fun createSet(
            name: String,
            type: PracticeSetType,
            script: Script,
            members: List<String>,
        ): Long {
            val id = nextId++
            sets.value = sets.value + PracticeSet(id, name, type, script, members)
            return id
        }

        override suspend fun renameSet(id: Long, name: String) {
            sets.value = sets.value.map { if (it.id == id) it.copy(name = name) else it }
        }

        override suspend fun deleteSet(id: Long) {
            sets.value = sets.value.filterNot { it.id == id }
        }

        override suspend fun seedDefaults(defaults: List<DefaultSetSpec>) {
            seedGate?.await()
            defaults.forEach { createSet(it.name, it.type, it.script, it.members) }
        }

        override suspend fun editSet(id: Long, name: String, members: List<String>) {
            sets.value = sets.value.map { if (it.id == id) it.copy(name = name, members = members) else it }
        }
    }
}
