package com.hive.hiragana.presentation.viewmodels

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineStart
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hive.hiragana.HiraganaApplication
import com.hive.hiragana.domain.audio.PronunciationPlayer
import com.hive.hiragana.domain.audio.VoiceStatus
import com.hive.hiragana.domain.matching.MatchEvent
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.model.AppMode
import com.hive.hiragana.domain.model.AppearanceMode
import com.hive.hiragana.domain.model.CUSTOM_MNEMONIC_STORY_MAX
import com.hive.hiragana.domain.model.CUSTOM_MNEMONIC_TITLE_MAX
import com.hive.hiragana.domain.model.BestResult
import com.hive.hiragana.domain.model.CharacterForm
import com.hive.hiragana.domain.model.DefaultPracticeSets
import com.hive.hiragana.domain.model.DeviceClock
import com.hive.hiragana.domain.model.Grade
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.KanaMnemonic
import com.hive.hiragana.domain.model.KanaReading
import com.hive.hiragana.domain.model.KanaUnits
import com.hive.hiragana.domain.model.PracticeLayout
import com.hive.hiragana.domain.model.PracticeRecord
import com.hive.hiragana.domain.model.PracticeSet
import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.domain.model.PracticeSource
import com.hive.hiragana.domain.model.ReadingProgress
import com.hive.hiragana.domain.model.Script
import com.hive.hiragana.domain.model.ScriptScope
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.domain.model.StreakEncouragement
import com.hive.hiragana.domain.model.StrongKanaWords
import com.hive.hiragana.domain.model.TodaysTen
import com.hive.hiragana.domain.model.VocabularyWord
import com.hive.hiragana.domain.repository.CharacterRepository
import com.hive.hiragana.domain.repository.HandwritingRecognizer
import com.hive.hiragana.domain.repository.PersonalBestRepository
import com.hive.hiragana.domain.repository.PracticeRepository
import com.hive.hiragana.domain.repository.PracticeSetRepository
import com.hive.hiragana.domain.repository.ReadingProgressRepository
import com.hive.hiragana.domain.repository.RecognizerStrokePoint
import com.hive.hiragana.domain.repository.SettingsRepository
import com.hive.hiragana.domain.repository.VocabularyRepository
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.domain.scoring.CharacterScore
import com.hive.hiragana.domain.scoring.CharacterScoreSummary
import com.hive.hiragana.domain.scoring.RecognitionResult
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.domain.scoring.WordUnitScore
import com.hive.hiragana.domain.update.AppUpdater
import com.hive.hiragana.domain.update.UpdateInfo
import com.hive.hiragana.domain.update.UpdateState
import com.hive.hiragana.drawing.canvas.BrushEffect
import com.hive.hiragana.drawing.stroke.DrawingSession
import java.time.Clock
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "HiraganaSession"

/** Library section (tab) index persisted via [SettingsRepository]. */
private const val SECTION_CHARACTERS = 0
private const val SECTION_WORDS = 1
private const val SECTION_SETS = 2

/** How long a try stays marked on the matching board before the board moves on. */
private const val MATCH_MARK_MILLIS = 600L

/** The longest a free slot waits for a new tile while the learner keeps matching. */
private const val MATCH_REFILL_MAX_MILLIS = 1200L

/**
 * Which surface the practice screen is showing. The app has only free
 * practice now (the guided SRS study session was removed), so this is just
 * [LOADING] while the deck loads, then [FREE] for all practice.
 */
enum class SessionPhase {
    LOADING,
    FREE,
}

/**
 * A kana the home screen widget asked for, kept until it is shown or the learner
 * turns it down. [askToExitQuiz] is set while "Exit quiz?" waits for an answer.
 */
data class KanaRequest(val glyph: String, val askToExitQuiz: Boolean = false)

enum class SetSave { IDLE, SAVING, SAVED, FAILED }

/**
 * Session/deck state for the practice screen. Drawing state is deliberately
 * kept out — it lives in the UI-owned CanvasState.
 *
 * A free-practice sheet shows one character or one word. Advancing
 * increments [canvasClearKey] so PracticeScreen clears the retained ink.
 */
data class PracticeUiState(
    val isLoading: Boolean = true,
    val phase: SessionPhase = SessionPhase.LOADING,
    val characters: List<HiraganaCharacter> = emptyList(),
    val errorMessage: String? = null,
    val canvasClearKey: Int = 0,
    // FREE practice deck: any characters (from the library it can hold the
    // whole scoped deck), and optionally a word context.
    val freeCharacters: List<HiraganaCharacter> = emptyList(),
    val currentIndex: Int = 0,
    val gradedCount: Int = 0,
    val freeWord: VocabularyWord? = null,
    // When free practice is cycling a WORD set, the queue of words; [freeWord]
    // is kept pointing at freeWords[currentIndex] and Next steps through them.
    // Empty for single-word or character free practice.
    val freeWords: List<VocabularyWord> = emptyList(),
    // FREE two-step (mirrors the quiz): false = writing (button "Submit"),
    // true = the attempt has been submitted/scored and the feedback card
    // shows (buttons "Again"/"Next"). Reset on advance, retry, and every FREE
    // entry point.
    val freeSubmitted: Boolean = false,
    // LIBRARY (browse everything; overlays whatever phase is active)
    val isLibraryOpen: Boolean = false,
    val allWords: List<VocabularyWord> = emptyList(),
    val deck: DeckIndex = DeckIndex(characters, allWords),
    val storageError: String? = null,
    val setSave: SetSave = SetSave.IDLE,
    val incompleteWord: Boolean = false,
    // Saved practice sets (user-curated character/word lists), newest first.
    // Observed from the repository; durable across session rebuilds.
    val practiceSets: List<PracticeSet> = emptyList(),
    // QUIZ (write-from-memory overlay, launched from the library; renders
    // above the library so closing it drops back into browsing)
    val quiz: QuizState? = null,
    // READING flashcard study overlay (Reading mode: tap a Library item to flip
    // through the scoped deck/words). Transient, like [quiz].
    val readingFlashcard: ReadingFlashcardState? = null,
    // One-shot: set true when a SET-launched quiz closes, so the library
    // reopens on the Sets tab (not the browse page) underneath. Consumed by
    // LibraryScreen once acted on. Transient (not in rebuilt()).
    val pendingOpenSetsManager: Boolean = false,
    // The widget's kana, until it is on screen (see PracticeViewModel.requestKana).
    val kanaRequest: KanaRequest? = null,
    // How many kana the widget opened. PracticeScreen starts its sheet afresh on
    // each, so a dialog left open over the previous kana closes.
    val widgetOpens: Int = 0,
    // SETTINGS (persisted via SettingsRepository)
    // Beginner mode: when on, the kana-concept ⓘ help icons + "New to kana?"
    // overview are shown; off (default) hides them for a cleaner UI. Persisted.
    val beginnerMode: Boolean = false,
    val isGridEnabled: Boolean = true,
    val isGhostEnabled: Boolean = true,
    val isLibraryGridView: Boolean = false,
    // Which Library tab the learner last had open (0 = Characters, 1 = Words,
    // 2 = Sets), persisted. Seeds the Library's initial tab AND decides whether
    // a cold start resumes free practice on a character or a word (Sets falls
    // back to a character — see enterFreePracticeFromLastSection).
    val librarySection: Int = SECTION_CHARACTERS,
    // The Sets tab's last-used sort order (the UI sort enum's name; null =
    // never picked, default order). Persisted so the list keeps its order
    // across edit flows, quiz round-trips, and restarts.
    val setsSortKey: String? = null,
    val practiceLayout: PracticeLayout = PracticeLayout.SINGLE,
    // SCRIPT (which writing system is being studied; persisted). [characters]
    // and [allWords] stay the FULL merged deck so cross-script glyph→romaji
    // lookups always resolve; [activeScriptCharacters] is the scoped view that
    // feeds session generation, the quiz pool, and free practice.
    val activeScript: Script = Script.HIRAGANA,
    // Whether voiced (dakuten) / semi-voiced (handakuten) kana are part of the
    // study flow (persisted; default false so beginners start on base kana).
    val includeDiacritics: Boolean = false,
    // Whether yōon (contracted syllables like きょ) are part of the study flow
    // (persisted; default false — the most advanced kana, opted in last).
    val includeYoon: Boolean = false,
    // Whether extended kana (small tsu, small-vowel/foreign combos, obsolete
    // kana) are part of the study flow (persisted; default false).
    val includeExtended: Boolean = false,
    // What handwriting-quality scoring judges (persisted; default FORM).
    val scoringMode: ScoringMode = ScoringMode.FORM,
    // Brush ink color as a packed ARGB Int (persisted; purely visual — feeds
    // TracingCanvas.inkColor, never affects geometry or scoring). Default InkBlack.
    val brushInkColor: Int = 0xFF20222E.toInt(),
    // Brush ink color for the DARK appearance (persisted; purely visual — the
    // dark twin of brushInkColor). PracticeScreen resolves which one is active
    // off LocalKanaColors.current.isDark. Default InkChalk (a cool off-white).
    val brushInkColorDark: Int = 0xFFE9EAEC.toInt(),
    // The artistic brush effect strokes are drawn with (persisted; default
    // BRUSH = the original ribbon). Purely visual — feeds TracingCanvas.brushEffect,
    // never affects the raw points the scorer reads.
    val brushEffect: BrushEffect = BrushEffect.BRUSH,
    // Which form the traced ghost shows (persisted; default PRINTED). Purely a
    // rendering choice — the stroke-order demo and the scorer always use the
    // KanjiVG strokes, so this switches only the ghost's rendering.
    val characterForm: CharacterForm = CharacterForm.PRINTED,
    // The chosen top-level track (Reading / Writing). null = not chosen yet →
    // the opening screen is shown. Durable across scope rebuilds; reset to null
    // only when the learner goes back to the opening "home".
    val appMode: AppMode? = null,
    // The chosen light/dark appearance (persisted; default LIGHT so existing
    // installs are unchanged). Resolved to a dark boolean in MainActivity —
    // SYSTEM follows the device. Purely visual; never touches scoring.
    val appearance: AppearanceMode = AppearanceMode.LIGHT,
    // In-app self-update flow (GitHub Releases). Idle = no dialog shown. Transient
    // UI state, never persisted; a quiet launch check that finds nothing stays Idle.
    val updateState: UpdateState = UpdateState.Idle,
    // Latest computed quality score, shown as advisory feedback after a graded
    // single character. Null when scoring is off/unavailable or on word steps.
    // Purely transient UI state — never persisted.
    val lastScore: CharacterScore? = null,
    // The glyph [lastScore] was computed for. The canvas advances on grade, so
    // the card can outlive its character — labelling it with the scored glyph
    // stops the score reading as if it judged the character now on screen.
    val lastScoredCharacter: String? = null,
    // Per-kana scores for the most recent WHOLE-WORD attempt (1×1 only), in
    // reading order — shown as chips above the canvas with [lastWordAverage]
    // below. Null outside a scored word step. Transient, like [lastScore];
    // reset wherever [lastScore] is.
    val lastWordScores: List<WordUnitScore>? = null,
    // Average headline across [lastWordScores] (the number shown below the
    // canvas). Only complete, fully scoreable words have an average.
    val lastWordAverage: Int? = null,
    // Per-glyph quality history (avg/best), keyed by glyph string, for the
    // Library rows in WRITING mode. Sourced from the DB, carried across resets.
    val scoreStats: Map<String, CharacterScoreSummary> = emptyMap(),
    // Per-glyph/word reading-quiz accuracy (MCQ% + typed%), keyed by glyph/kana
    // string, for the Library tint + rows in READING mode. From the DB, carried
    // across resets.
    val readingStats: Map<String, ReadingProgress> = emptyMap(),
    // The best time in millis per reading quiz setup (BestSetup.key). From the
    // DB, carried across resets.
    val personalBests: Map<String, Long> = emptyMap(),
    // The device's Japanese TTS voice status — gates the pronunciation button
    // (play / offer download / disabled). Set by the VM's status collector.
    val ttsStatus: VoiceStatus = VoiceStatus.UNAVAILABLE,
    // Whether a newly shown character/word is spoken aloud automatically the
    // moment it appears (persisted; default false). Writing track + writing quiz
    // ONLY — never in Reading (that would give the answer away). The actual
    // speaking is driven by PracticeScreen off this flag + the shown glyph.
    val autoNarrateEnabled: Boolean = false,
    // Whether the Reading track speaks the answer aloud once it is revealed —
    // after a flashcard Check/choice tap or a reading-quiz answer (persisted;
    // default true). The Reading counterpart of autoNarrateEnabled: speaking
    // only AFTER the answer keeps recognition honest. Driven by PracticeScreen
    // off this flag + the revealed glyph, like auto-narration.
    val readingAutoSpeakEnabled: Boolean = true,
    // Whether the Reading flashcards also test the word's MEANING after the
    // reading (words only — characters have none). Persisted; default false.
    val readingMeaningPractice: Boolean = false,
    // Whether memory hints (mnemonics) show: the "How to remember" chip in
    // free practice and on answer reveals, plus the quiz/flashcard Hint
    // buttons (persisted; default true). Display-only — never touches
    // scoring, attempts, or scheduling.
    val mnemonicsEnabled: Boolean = true,
    // Whether the informative "Kanji" reference button shows on words that have
    // a kanji spelling (default FALSE — opt-in extra, this app teaches kana).
    val kanjiHintsEnabled: Boolean = false,
    // The learner's per-kana mnemonic choices (glyph -> promoted alternate's
    // keyword; absent = the default). Persisted. Display-only.
    val mnemonicChoices: Map<String, String> = emptyMap(),
    // The learner's own ("Add your own") mnemonics: glyph -> the entries they
    // authored (title/description). Merged with the built-ins in the dialog;
    // creating one promotes it to that kana's default (via mnemonicChoices).
    // Persisted. Display-only.
    val customMnemonics: Map<String, List<KanaMnemonic>> = emptyMap(),
    // The Library Words-tab category filter (hiragana only). Lives in the VM (not
    // LibraryScreen-local) so it survives entering a word and returning — the
    // Library overlay leaves composition on a practice tap. Empty = all words.
    val libraryCategories: List<String> = emptyList(),
    // A one-shot user message (e.g. the result of generating a set), surfaced as
    // a toast by PracticeScreen then cleared. Not preserved across rebuilds.
    val transientMessage: String? = null,
) {
    /**
     * The scoped study deck: the active script, minus voiced kana / yōon /
     * extended kana unless their opt-ins are on. Feeds session generation, the
     * quiz pool, FREE practice, and the Library lists.
     */
    val activeScriptCharacters: List<HiraganaCharacter>
        get() = ScriptScope.scopedCharacters(
            characters, activeScript, includeDiacritics, includeYoon, includeExtended,
        )

    /** The scoped word list for the active script (same scoping as the deck). */
    val activeScriptWords: List<VocabularyWord>
        get() = ScriptScope.scopedWords(
            allWords, activeScript, includeDiacritics, includeYoon, includeExtended,
        )

    /**
     * "character 12 of 73" / "word 20 of 84" for the item currently in FREE
     * practice — its 1-based position in the queue Next steps through, which is
     * the script's deck or word list for a Library item and the set's own
     * members for a practice set. A lone word with no queue is placed in the
     * scoped word list. Null outside FREE or when the item isn't in scope (so
     * nothing misleading shows).
     * A sheet that won't be scored says so ("character 12 of 73 · not scored").
     */
    val practicePositionLabel: String?
        get() = practicePosition?.let { if (isScoredSheet) it else "$it · not scored" }

    /**
     * Whether the free-practice sheet leads to a score: scoring is on and the
     * item is written once. The multi-copy sheets are repetition worksheets.
     */
    val isScoredSheet: Boolean
        get() = scoringMode != ScoringMode.OFF && practiceLayout == PracticeLayout.SINGLE

    private val practicePosition: String?
        get() {
            if (phase != SessionPhase.FREE) return null
            freeWord?.let { word ->
                if (freeWords.isNotEmpty()) return "word ${currentIndex + 1} of ${freeWords.size}"
                val words = activeScriptWords
                val i = words.indexOfFirst { it.kana == word.kana }
                return if (i >= 0) "word ${i + 1} of ${words.size}" else null
            }
            if (currentCharacter == null) return null
            return "character ${currentIndex + 1} of ${freeCharacters.size}"
        }

    /** Whether the Library is the screen on show: no quiz or flashcards over it. */
    val isLibraryShowing: Boolean
        get() = quiz == null && readingFlashcard == null &&
            (appMode == AppMode.READING || appMode == AppMode.WRITING && isLibraryOpen)

    /** The saved set with [setId], or null for the default (active-script) source. */
    fun practiceSet(setId: Long?): PracticeSet? =
        setId?.let { id -> practiceSets.firstOrNull { it.id == id } }

    /**
     * How many items the quiz would draw from [setId] — a set's member count,
     * or the active-script deck size for the default source. Bounds the count
     * presets/stepper on the quiz setup card.
     */
    fun quizSourceSize(setId: Long?): Int =
        practiceSet(setId)?.members?.size ?: activeScriptCharacters.size

    /**
     * Candidate answers the REVERSE reading quiz draws its multiple-choice
     * distractors from — the same source the quiz pool itself is built from
     * (see PracticeViewModel.buildQuizPool), which keeps the wrong options in
     * the active script and inside the learner's kana opt-ins.
     *
     * It matters that this is the whole source rather than the quiz's own
     * items: a 5-item reverse run would otherwise only ever offer those 5 kana.
     * Drawing from the source keeps the options plausible at any quiz length.
     */
    fun quizDistractorPool(setId: Long?): List<String> =
        practiceSet(setId)?.members ?: activeScriptCharacters.map { it.character }

    /**
     * The FORWARD reading quiz's multiple-choice distractor pool: the readable
     * reading of every item in the quiz SOURCE (a mark's role label, a word's
     * spaced romaji, a character's romaji). The mirror of [quizDistractorPool],
     * and drawn from the source for the same reason.
     *
     * Forward options used to come from the DRAWN items, which shrinks with the
     * run: "Retake the ones I missed" on a single missed item left the pool at
     * one reading, so the learner was shown exactly ONE option to tap
     * (device-found 2026-08-11). A short quiz had the same problem more mildly:
     * a 3-item run only ever offered 3 readings.
     */
    fun quizReadingPool(setId: Long?): List<String> {
        val set = practiceSet(setId)
        return when {
            set == null -> activeScriptCharacters.map { readingOf(it) }
            set.type == PracticeSetType.WORDS ->
                set.members
                    .mapNotNull { kana -> deck.byKana[kana] }
                    .map { pronunciationOf(it) }
            else -> set.members.mapNotNull { characterByGlyph[it] }.map { readingOf(it) }
        }
    }

    /** How a character's reading reads on study surfaces (marks by role, not placeholder romaji). */
    private fun readingOf(character: HiraganaCharacter): String =
        SpecialKana.readingLabel(character.character) ?: character.romaji

    val currentCharacter: HiraganaCharacter?
        get() = when (phase) {
            // A word is traced whole — no single current character.
            SessionPhase.FREE -> if (freeWord != null) null else freeCharacters.getOrNull(currentIndex)
            SessionPhase.LOADING -> null
        }

    /**
     * Glyphs the tracing canvas renders, one practice cell each: the free
     * word's kana (split into reading units so a yōon like きょ shares one cell
     * instead of orphaning the small ょ), otherwise the single current character.
     */
    val canvasGlyphs: List<String>
        get() {
            val word = if (phase == SessionPhase.FREE) freeWord else null
            return word?.kana?.let { KanaUnits.split(it) }
                ?: currentCharacter?.let { listOf(it.character) }
                ?: emptyList()
        }

    val total: Int get() = characters.size

    /**
     * O(1) glyph -> deck character lookup, built once per state instance. Backs
     * [pronunciationOf]/[wordUnitCharacters] so they don't linear-scan the full
     * ~250-character deck per reading unit — that scan is hot when the Library's
     * Words grid composes cards while fast-scrolling. Not a constructor property,
     * so it stays out of the data class's equals/copy.
     */
    private val characterByGlyph get() = deck.byGlyph

    /**
     * Space-separated per-unit romaji for [word] — the pronunciation shown
     * next to its meaning in the guide panel (かう -> "ka u", きょう -> "kyo u").
     * Splitting into reading units means a yōon resolves as one sound (きょ ->
     * "kyo"); a unit with no deck entry falls back to the glyph(s) themselves.
     */
    fun pronunciationOf(word: VocabularyWord): String =
        KanaReading.spacedRomaji(word.kana) { unit -> characterByGlyph[unit]?.romaji }

    /**
     * The deck [HiraganaCharacter] for each reading unit of [word], in order —
     * feeds the guide panel's per-kana stroke-order previews. Units with no
     * deck entry (unexpected) are dropped; composites (きょ/ファ) resolve to
     * their single composite character with its composed strokes.
     */
    fun wordUnitCharacters(word: VocabularyWord): List<HiraganaCharacter> =
        unitCharacters(word.kana)

    /**
     * The deck [HiraganaCharacter] for each reading unit of [kana], in order
     * (units with no deck entry are dropped). Also feeds the "print differs"
     * badge, which needs each unit's strokes to render the handwritten form.
     */
    fun unitCharacters(kana: String): List<HiraganaCharacter> =
        KanaUnits.split(kana).mapNotNull { unit ->
            characterByGlyph[unit]
        }

    /**
     * KanjiVG stroke paths (viewBox space) for each cell of [canvasGlyphs] — the
     * geometry the HANDWRITTEN-form ghost traces. An empty inner list marks a
     * glyph not in the deck; the canvas then falls back to the font ghost there.
     */
    val canvasGhostStrokes: List<List<String>>
        get() = ghostStrokesFor(canvasGlyphs)

    /** Per-glyph KanjiVG stroke paths (viewBox space) for [glyphs]; empty if unknown. */
    fun ghostStrokesFor(glyphs: List<String>): List<List<String>> =
        glyphs.map { characterByGlyph[it]?.strokes ?: emptyList() }
}

/**
 * Loads the Library, coordinates reading and writing, and saves submissions
 * asynchronously. Failed operations remain available for retry until dismissed.
 */
class PracticeViewModel(
    private val characterRepository: CharacterRepository,
    private val practiceRepository: PracticeRepository,
    private val vocabularyRepository: VocabularyRepository,
    private val settingsRepository: SettingsRepository,
    private val practiceSetRepository: PracticeSetRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val personalBestRepository: PersonalBestRepository,
    private val handwritingRecognizer: HandwritingRecognizer,
    // Speaks readings aloud via the device's built-in Japanese TTS.
    private val ttsPlayer: PronunciationPlayer,
    // Checks GitHub Releases for a newer build and installs it (no Play Store).
    private val appUpdater: AppUpdater,
    private val clock: Clock = DeviceClock,
    private val scoringDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val elapsedTime: () -> Long = android.os.SystemClock::elapsedRealtime,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PracticeUiState(
            beginnerMode = settingsRepository.isBeginnerMode(),
            isGridEnabled = settingsRepository.isGridEnabled(),
            isGhostEnabled = settingsRepository.isGhostEnabled(),
            isLibraryGridView = settingsRepository.isLibraryGridView(),
            librarySection = settingsRepository.getLibrarySection(),
            setsSortKey = settingsRepository.getSetsSortKey(),
            practiceLayout = settingsRepository.getPracticeLayout(),
            activeScript = settingsRepository.getActiveScript(),
            includeDiacritics = settingsRepository.isDiacriticsIncluded(),
            includeYoon = settingsRepository.isYoonIncluded(),
            includeExtended = settingsRepository.isExtendedIncluded(),
            scoringMode = settingsRepository.getScoringMode(),
            brushInkColor = settingsRepository.getBrushInkColor(),
            brushInkColorDark = settingsRepository.getBrushInkColorDark(),
            brushEffect = settingsRepository.getBrushEffect(),
            characterForm = settingsRepository.getCharacterForm(),
            appearance = settingsRepository.getAppearance(),
            autoNarrateEnabled = settingsRepository.isAutoNarrateEnabled(),
            readingAutoSpeakEnabled = settingsRepository.isReadingAutoSpeakEnabled(),
            readingMeaningPractice = settingsRepository.isReadingMeaningPractice(),
            mnemonicsEnabled = settingsRepository.isMnemonicsEnabled(),
            kanjiHintsEnabled = settingsRepository.isKanjiHintsEnabled(),
            mnemonicChoices = settingsRepository.getMnemonicChoices(),
            customMnemonics = settingsRepository.getCustomMnemonics(),
        ),
    )
    val uiState: StateFlow<PracticeUiState> = _uiState.asStateFlow()

    /**
     * The [DrawingSession] consumed by the most recent grade. Grade buttons
     * are only disabled once the canvas clears on the NEXT frame, so two
     * near-simultaneous taps (e.g. two fingers on adjacent grade buttons)
     * can both fire against the same ink; the second would otherwise grade
     * the already-advanced step. [CanvasState.clear] replaces the session
     * object, so identity comparison exactly detects that race.
     */
    private var lastGradedSession: DrawingSession? = null

    /**
     * Monotonic id bumped on every scored attempt. The async recognition
     * refinement captures the id at submit and only applies its result if this
     * is still the latest attempt — so a slow recognition from attempt N-1 can't
     * clobber attempt N's score on the Submit→Again→resubmit flow (same glyph,
     * so a glyph-only guard would wrongly pass). Written only on the main thread.
     */
    private var scoreAttemptSeq = 0L

    private data class FailedStorage(val message: String, val retry: suspend () -> Unit)
    private val failures = ArrayDeque<FailedStorage>()

    private fun storage(message: String, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, message, e)
                failures.addLast(FailedStorage(message, action))
                _uiState.update { it.copy(storageError = failures.first().message) }
            }
        }
    }

    fun resolveStorageError(retry: Boolean) {
        val failed = failures.removeFirstOrNull() ?: return
        _uiState.update { it.copy(storageError = failures.firstOrNull()?.message) }
        if (retry) storage(failed.message, failed.retry)
    }

    init {
        startPractice()
        // Long-lived: keeps the Library's per-glyph score history live as
        // attempts are recorded. Independent of session resets.
        storage("Couldn’t load writing scores. Retry to reconnect.") {
            practiceRepository.observeScoreSummaries().collect { summaries ->
                _uiState.update { it.copy(scoreStats = summaries.associateBy { s -> s.character }) }
            }
        }
        // Long-lived: keeps saved practice sets live for the Library's Sets tab
        // and the Quiz-me source picker. Independent of session resets (carried
        // through rebuilt()).
        storage("Couldn’t load practice sets. Retry to reconnect.") {
            practiceSetRepository.observeSets().collect { sets ->
                _uiState.update { it.copy(practiceSets = sets) }
            }
        }
        // Long-lived: keeps per-glyph reading-quiz accuracy live for the
        // Library's Reading-mode tint + rows. Independent of session resets.
        storage("Couldn’t load reading scores. Retry to reconnect.") {
            readingProgressRepository.observe().collect { stats ->
                _uiState.update { it.copy(readingStats = stats.associateBy { s -> s.itemKey }) }
            }
        }
        storage("Couldn’t load your best times. Retry to reconnect.") {
            personalBestRepository.observe().collect { bests ->
                _uiState.update { it.copy(personalBests = bests) }
            }
        }
        // Long-lived: mirrors the TTS engine's async status into UI state so the
        // pronunciation button can play, offer the voice download, or grey out.
        viewModelScope.launch {
            ttsPlayer.status.collect { status ->
                _uiState.update { it.copy(ttsStatus = status) }
            }
        }
        // Quiet, one-shot check for a newer GitHub release on launch. Shows the
        // "Update available" dialog only if there's a newer version the user
        // hasn't skipped; any failure stays silent (Idle).
        checkForUpdate()
    }

    // --- In-app update (GitHub Releases; see AppUpdater/GithubAppUpdater) ---

    /** The update offered by the last successful check; drives download/retry. */
    private var pendingUpdate: UpdateInfo? = null

    /**
     * Check GitHub for a newer release. No-op unless currently [UpdateState.Idle]
     * (so it never interrupts an open dialog or in-progress download). Skips a
     * version the user chose to skip. Safe to call on launch and on resume.
     */
    fun checkForUpdate() {
        if (_uiState.value.updateState !is UpdateState.Idle) return
        viewModelScope.launch {
            val info = appUpdater.check() ?: return@launch
            if (info.versionName == settingsRepository.getSkippedUpdateVersion()) return@launch
            pendingUpdate = info
            _uiState.update { it.copy(updateState = UpdateState.Available(info)) }
        }
    }

    /**
     * Download the pending update and hand it to the installer. If the app can't
     * yet request installs, sends the user to grant the permission and leaves the
     * dialog up until the permission result is checked on resume.
     */
    fun startUpdate() {
        val info = pendingUpdate ?: return
        if (_uiState.value.updateState is UpdateState.Downloading) return
        viewModelScope.launch {
            try {
                if (!appUpdater.canInstall()) {
                    appUpdater.requestInstallPermission()
                    waitingForPermission = true
                    return@launch
                }
                _uiState.update { it.copy(updateState = UpdateState.Downloading(info, 0)) }
                val apk = appUpdater.download(info) { pct ->
                    _uiState.update { st ->
                        if (st.updateState is UpdateState.Downloading) {
                            st.copy(updateState = UpdateState.Downloading(info, pct))
                        } else {
                            st
                        }
                    }
                }
                _uiState.update { it.copy(updateState = UpdateState.Installing) }
                appUpdater.install(apk)
                // The system installer takes over; reset so re-opening the app
                // mid-flow doesn't re-nag, and a cancelled install just clears.
                _uiState.update { it.copy(updateState = UpdateState.Idle) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(updateState = UpdateState.Failed(e.message ?: "Couldn't download the update."))
                }
            }
        }
    }

    private var waitingForPermission = false

    fun resumeUpdate() {
        if (!waitingForPermission) return
        waitingForPermission = false
        if (appUpdater.canInstall()) startUpdate()
        else _uiState.update {
            it.copy(updateState = UpdateState.Failed("Install permission was denied. Allow installs to continue."))
        }
    }

    fun retryUpdate() = startUpdate()

    /** Dismiss the update dialog for now ("Later"); it re-offers next launch. */
    fun dismissUpdate() {
        waitingForPermission = false
        _uiState.update { it.copy(updateState = UpdateState.Idle) }
    }

    /** Don't offer this specific version again ("Skip this version"). */
    fun skipUpdate() {
        waitingForPermission = false
        pendingUpdate?.let { settingsRepository.setSkippedUpdateVersion(it.versionName) }
        _uiState.update { it.copy(updateState = UpdateState.Idle) }
    }

    /** Speak [glyph] via the device's built-in Japanese TTS. */
    fun speakTts(glyph: String) {
        // A lone soundless mark (ー, small tsu) would only make the engine
        // stumble, so it is never spoken — including by auto-narration. A word
        // that contains one is a normal glyph string and speaks fine.
        if (SpecialKana.isSilentMark(glyph)) return
        ttsPlayer.play(SpecialKana.ttsGlyph(glyph))
    }

    /**
     * Re-check the Japanese voice status — called on ON_RESUME so a voice the
     * user just installed flips the button from "download" to "play".
     */
    fun refreshTtsAvailability() = ttsPlayer.refresh()

    // NOTE: the TTS engine is deliberately NOT released here. It's an
    // Application-scoped singleton in AppContainer (like handwritingRecognizer),
    // shared across every ViewModel instance. Releasing it in onCleared() would
    // shut down the shared engine when the Activity finishes (e.g. Back out of
    // the app) even though the process lives on — so the next launch would reuse
    // a dead engine and all audio would silently stop. The OS reclaims the
    // engine when the process dies.

    /**
     * Recovery path for the error state: back to LOADING, then a fresh
     * load. Without it a failed [startPractice] leaves the user on a
     * dead-end error screen whose only exit is killing the app.
     */
    fun retrySession() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        startPractice()
    }

    /** Home can accept a track choice while the two cached asset loads run. */
    private fun startPractice() {
        viewModelScope.launch {
            try {
                val load = coroutineScope {
                    val words = async { vocabularyRepository.getWords() }
                    DeckLoad(characterRepository.getCharacters(), words.await())
                }
                val deck = DeckIndex(load.characters, load.allWords)
                _uiState.update {
                    it.copy(
                        isLoading = false, characters = load.characters, allWords = load.allWords,
                        deck = deck, errorMessage = if (load.characters.isEmpty()) "No characters found." else null,
                    )
                }
                if (load.characters.isEmpty()) return@launch
                // Resolve an early Home tap before seeding. Seed completion never navigates.
                if (_uiState.value.appMode == AppMode.WRITING) enterWritingLibrary()
                // Nothing was open yet, so there is nothing to ask about.
                openRequestedKana()
                if (!settingsRepository.hasSeededDefaultSets()) {
                    storage("Couldn’t prepare starter sets.") {
                        practiceSetRepository.seedDefaults(DefaultPracticeSets.build(load.characters, load.allWords))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to start practice", e)
                _uiState.update { it.copy(isLoading = false, errorMessage = "Couldn't load the library") }
            }
        }
    }

    private fun enterFreePracticeFromLastSection() {
        val state = _uiState.value
        // Words resume on a random word; Characters AND the Sets tab
        // (SECTION_SETS — no single item to resume) both fall to a character.
        if (state.librarySection == SECTION_WORDS) {
            val words = ScriptScope.scopedWords(
                state.allWords,
                state.activeScript,
                state.includeDiacritics,
                state.includeYoon,
                state.includeExtended,
            )
            if (words.isNotEmpty()) {
                val start = Random.nextInt(words.size)
                _uiState.update {
                    it.copy(
                        phase = SessionPhase.FREE,
                        freeCharacters = emptyList(),
                        freeWords = words,
                        currentIndex = start,
                        freeWord = words[start],
                        gradedCount = 0,
                        freeSubmitted = false,
                        lastScore = null,
                        lastScoredCharacter = null,
                        lastWordScores = null,
                        lastWordAverage = null,
                        canvasClearKey = it.canvasClearKey + 1,
                    )
                }
                return
            }
            // No words in scope — fall through to a character so launch never
            // lands on a blank sheet.
        }
        val deck = state.activeScriptCharacters
        if (deck.isEmpty()) return
        val start = Random.nextInt(deck.size)
        _uiState.update {
            it.copy(
                phase = SessionPhase.FREE,
                freeCharacters = deck,
                freeWords = emptyList(),
                currentIndex = start,
                freeWord = null,
                gradedCount = 0,
                freeSubmitted = false,
                lastScore = null,
                lastScoredCharacter = null,
                lastWordScores = null,
                lastWordAverage = null,
                canvasClearKey = it.canvasClearKey + 1,
            )
        }
    }

    /**
     * "Submit" — step one of the two-step FREE-practice flow (mirrors the
     * quiz). Scores the ink and records a [PracticeSource.FREE] attempt with a
     * neutral placeholder grade (FREE never touches scheduling/unlocks), shows
     * the feedback card, and KEEPS the ink on screen (no [canvasClearKey]
     * bump). No-op outside FREE, without ink, or if already submitted;
     * double-tap guarded via [lastGradedSession] like the other grade paths.
     */
    fun freeSubmit(
        session: DrawingSession,
        cellRect: CellRect? = null,
        cells: List<CellRect> = emptyList(),
    ) {
        val state = _uiState.value
        if (state.phase != SessionPhase.FREE || state.freeSubmitted) return
        // Any multi-copy (2×2/3×3) sheet — character OR word — is a repetition
        // worksheet, not a scored attempt: scoring is a 1×1-only feature (one
        // guide cell per glyph), so the UI shows Clear·Next there with no
        // Submit. Never submit/score outside the SINGLE layout.
        if (state.practiceLayout != PracticeLayout.SINGLE) return
        if (session.strokes.none { it.points.isNotEmpty() }) return
        if (session === lastGradedSession) return

        val item = state.freeWord?.let { WordQuizItem(it, state.pronunciationOf(it)) }
            ?: state.currentCharacter?.let(::CharQuizItem) ?: return
        submitWriting(item, session, cellRect, cells, null)
    }

    /**
     * "Again" — after a submit, discard the ink and let the learner rewrite the
     * SAME character/word (this replaces the old behaviour where a grade tap
     * advanced past it). Clears the feedback and returns to the writing
     * sub-state without changing deck position.
     */
    fun freeRetry() {
        _uiState.update {
            if (it.phase != SessionPhase.FREE) {
                it
            } else {
                it.copy(
                    freeSubmitted = false,
                    lastScore = null,
                    lastScoredCharacter = null,
                    lastWordScores = null,
                    lastWordAverage = null,
                    canvasClearKey = it.canvasClearKey + 1,
                )
            }
        }
    }

    /**
     * "Next"/"Skip" — step two of the FREE flow (and the empty-canvas skip).
     * Advances to the next character in the free deck, returns to the writing
     * sub-state, and clears the feedback so it doesn't distract on the next
     * character. Single-word free practice has no deck to advance (no-op).
     */
    fun advanceToNextCharacter() {
        _uiState.update { state ->
            if (state.phase != SessionPhase.FREE) return@update state
            when {
                // Word-set free practice: step through the word queue, keeping
                // freeWord pointed at the new current word.
                state.freeWords.isNotEmpty() -> {
                    val next = (state.currentIndex + 1) % state.freeWords.size
                    state.copy(
                        currentIndex = next,
                        freeWord = state.freeWords[next],
                        freeSubmitted = false,
                        lastScore = null,
                        lastScoredCharacter = null,
                        lastWordScores = null,
                        lastWordAverage = null,
                        canvasClearKey = state.canvasClearKey + 1,
                    )
                }
                state.freeCharacters.isNotEmpty() -> state.copy(
                    currentIndex = (state.currentIndex + 1) % state.freeCharacters.size,
                    freeSubmitted = false,
                    lastScore = null,
                    lastScoredCharacter = null,
                    lastWordScores = null,
                    lastWordAverage = null,
                    canvasClearKey = state.canvasClearKey + 1,
                )
                else -> state
            }
        }
    }

    /**
     * A fresh [PracticeUiState] for a rebuild after a scope change: every
     * DURABLE field — the loaded deck, all persisted settings (grid/ghost/
     * layout/ink color/library view/section, script + the three opt-ins, AND
     * scoringMode/scoreStats) plus the long-lived collector-fed fields
     * ([ttsStatus]) and the in-flight [updateState] — is carried over from the
     * current state, the transient practice fields reset to defaults, and
     * [canvasClearKey] bumped. Callers override only what differs. Every rebuild
     * path funnels through here so no path can silently drop a carried field.
     *
     * NOTE: [ttsStatus] MUST be carried. It is fed once by the TTS status
     * collector and never re-emits (a StateFlow conflates equal values), so a
     * rebuild that dropped it would reset every install to UNAVAILABLE — greying
     * out all pronunciation/auto-narration for the rest of the process.
     */
    private fun PracticeUiState.rebuilt(
        isLoading: Boolean,
        isLibraryOpen: Boolean = this.isLibraryOpen,
        activeScript: Script = this.activeScript,
        includeDiacritics: Boolean = this.includeDiacritics,
        includeYoon: Boolean = this.includeYoon,
        includeExtended: Boolean = this.includeExtended,
    ): PracticeUiState = copy(
        isLoading = isLoading, isLibraryOpen = isLibraryOpen, activeScript = activeScript,
        includeDiacritics = includeDiacritics, includeYoon = includeYoon, includeExtended = includeExtended,
        phase = SessionPhase.LOADING, freeCharacters = emptyList(), freeWords = emptyList(),
        currentIndex = 0, gradedCount = 0, freeWord = null, freeSubmitted = false,
        quiz = null, readingFlashcard = null, pendingOpenSetsManager = false,
        lastScore = null, lastScoredCharacter = null, lastWordScores = null, lastWordAverage = null,
        incompleteWord = false, canvasClearKey = canvasClearKey + 1,
    )

    /**
     * Switches the studied writing system (the Library's Hiragana/Katakana
     * selector). Persists the choice, then re-scopes free practice to the new
     * script in place. The selector lives in the library, which overlays any
     * phase, so it force-resets regardless of where practice was.
     * [lastGradedSession] is cleared so a stray in-flight submit can't land
     * against the discarded session, and the full [characters]/[allWords] deck
     * is preserved across the reset. The library stays open
     * ([PracticeUiState.isLibraryOpen] preserved) so the selector reads as an
     * in-place filter — the re-scoped practice waits behind the overlay.
     */
    fun setActiveScript(script: Script) {
        if (script == _uiState.value.activeScript) return
        settingsRepository.setActiveScript(script)
        lastGradedSession = null
        // Not isLoading: the library overlay stays mounted and re-scopes in
        // place; the rebuilt free practice waits behind it. No reload needed —
        // the full merged deck is already in memory, so re-scoping is enough.
        // Categories are per-script (hiragana only), so a script switch clears them.
        _uiState.update { it.rebuilt(isLoading = false, activeScript = script).copy(libraryCategories = emptyList()) }
        enterFreePracticeFromLastSection()
    }

    /** Toggles a Library category filter (Words tab). Persisted in the VM. */
    fun toggleLibraryCategory(category: String) {
        _uiState.update {
            val next = if (category in it.libraryCategories) {
                it.libraryCategories - category
            } else {
                it.libraryCategories + category
            }
            it.copy(libraryCategories = next)
        }
    }

    /** Clears the Library category filter (back to all words). */
    fun clearLibraryCategories() {
        if (_uiState.value.libraryCategories.isNotEmpty()) {
            _uiState.update { it.copy(libraryCategories = emptyList()) }
        }
    }

    /**
     * Voiced-kana opt-in (the Library's "voiced kana" toggle). When enabled,
     * dakuten/handakuten characters and their words fold into the active
     * script's flow (after the base gojūon, by frequency); when disabled they
     * vanish from sessions, the quiz, unlocks, and the Library lists. Persisted
     * and — like [setActiveScript] — a phase-independent rebuild, since the
     * toggle lives in the library which overlays any phase. Any progress made
     * on voiced kana while enabled is preserved (their cards simply go inert
     * as off-scope orphans, resurfacing when re-enabled).
     */
    fun setIncludeDiacritics(included: Boolean) {
        if (included == _uiState.value.includeDiacritics) return
        settingsRepository.setDiacriticsIncluded(included)
        lastGradedSession = null
        _uiState.update { it.rebuilt(isLoading = false, includeDiacritics = included) }
        enterFreePracticeFromLastSection()
    }

    /**
     * Yōon opt-in (the Library's "combined kana" toggle). When enabled, yōon
     * characters (きょ, しゅ …) and their words fold into the active script's
     * flow (after the base and voiced kana, by frequency); when disabled they
     * vanish from sessions, the quiz, unlocks, and the Library lists.
     * Independent of the voiced-kana opt-in and, like it, a persisted
     * phase-independent rebuild that keeps the library open. Progress on yōon
     * is preserved when toggled off (cards go inert as off-scope orphans).
     */
    fun setIncludeYoon(included: Boolean) {
        if (included == _uiState.value.includeYoon) return
        settingsRepository.setYoonIncluded(included)
        lastGradedSession = null
        _uiState.update { it.rebuilt(isLoading = false, includeYoon = included) }
        enterFreePracticeFromLastSection()
    }

    /**
     * Extended-kana opt-in (the Library's "extended kana" toggle). When
     * enabled, the small tsu (っ/ッ), small-vowel foreign combos (ファ, ティ …),
     * and obsolete kana — plus their words — fold into the active script's
     * flow; when disabled they vanish from sessions, the quiz, unlocks, and the
     * Library lists. Independent of the other opt-ins and, like them, a
     * persisted phase-independent rebuild that keeps the library open. Progress
     * is preserved when toggled off (cards go inert as off-scope orphans).
     */
    fun setIncludeExtended(included: Boolean) {
        if (included == _uiState.value.includeExtended) return
        settingsRepository.setExtendedIncluded(included)
        lastGradedSession = null
        _uiState.update { it.rebuilt(isLoading = false, includeExtended = included) }
        enterFreePracticeFromLastSection()
    }

    /**
     * Grid-free mode toggle: hides/shows the practice-grid helper lines on
     * the tracing canvas (the ghost glyph stays). Persisted, so the choice
     * survives app restarts.
     */
    fun toggleGrid() {
        _uiState.update { state ->
            val enabled = !state.isGridEnabled
            settingsRepository.setGridEnabled(enabled)
            state.copy(isGridEnabled = enabled)
        }
    }

    /**
     * Ghost-free mode toggle: hides/shows the light-grey ghost glyph on the
     * tracing canvas (the grid stays), for writing from memory once tracing
     * feels easy. Persisted, so the choice survives app restarts.
     */
    fun toggleGhost() {
        _uiState.update { state ->
            val enabled = !state.isGhostEnabled
            settingsRepository.setGhostEnabled(enabled)
            state.copy(isGhostEnabled = enabled)
        }
    }

    /**
     * Library list ⇄ chart(grid) view. A view preference only — no effect on
     * study/scope. Persisted so it survives restarts like the canvas toggles.
     */
    fun setLibraryGridView(gridView: Boolean) {
        settingsRepository.setLibraryGridView(gridView)
        _uiState.update { it.copy(isLibraryGridView = gridView) }
    }

    /**
     * Switches the traced ghost between the PRINTED (typographic) and
     * HANDWRITTEN (kaisho stroke) forms. Purely a rendering choice — the
     * stroke-order demo and the scorer always use the KanjiVG strokes — so this
     * just updates state (the canvas redraws the ghost). No rebuild and no
     * [PracticeUiState.canvasClearKey] bump: committed ink and the guide cells
     * are unchanged, so in-progress writing is preserved. Persisted.
     */
    fun setCharacterForm(form: CharacterForm) {
        if (form == _uiState.value.characterForm) return
        settingsRepository.setCharacterForm(form)
        _uiState.update { it.copy(characterForm = form) }
    }

    /**
     * Picks (or switches to) a top-level track. Persisted. Writing sets up its
     * free-practice item eagerly; Reading is rendered as the Library hub by its
     * own screen branch. Called both from the opening screen and from the
     * Study-scope Reading/Writing toggle (which lives inside the Library, so it
     * reads as an in-place switch — the Library stays open across the flip).
     */
    fun setAppMode(mode: AppMode) {
        if (mode == _uiState.value.appMode) return
        settingsRepository.setAppMode(mode)
        _uiState.update { it.copy(appMode = mode) }
        if (mode == AppMode.WRITING && !_uiState.value.isLoading) enterWritingLibrary()
    }

    /**
     * Enters the Writing track on the Library hub rather than dropping straight
     * onto a random character: the learner picks what to practice, mirroring the
     * Reading track (which always lands on the Library). A free-practice item is
     * still set up underneath so a Library character/word tap flows into free
     * practice exactly as before. Leaving the Library (Back or its arrow) goes to
     * the opening screen via [goToOpening], never down onto that sheet.
     */
    private fun enterWritingLibrary() {
        enterFreePracticeFromLastSection()
        _uiState.update { it.copy(isLibraryOpen = true) }
    }

    /** Returns to the opening screen ("home"); keeps the persisted last mode. */
    fun goToOpening() {
        _uiState.update { it.copy(appMode = null, isLibraryOpen = false) }
    }

    /**
     * Remembers which Library tab (0 = Characters, 1 = Words, 2 = Sets) the
     * learner last viewed. Persisted so the next cold start resumes free
     * practice in that same area (see [enterFreePracticeFromLastSection]; the
     * Sets tab resumes on a character). A view preference only — no effect on
     * the current in-progress practice.
     */
    fun setLibrarySection(index: Int) {
        if (index == _uiState.value.librarySection) return
        settingsRepository.setLibrarySection(index)
        _uiState.update { it.copy(librarySection = index) }
    }

    /**
     * Persists the Sets tab's sort order (the UI sort enum's name). Kept
     * so the list stays in the learner's chosen order across edit flows, quiz
     * round-trips, and restarts — it only changes when they pick another sort.
     */
    fun setSetsSort(key: String) {
        if (key == _uiState.value.setsSortKey) return
        settingsRepository.setSetsSortKey(key)
        _uiState.update { it.copy(setsSortKey = key) }
    }

    /**
     * Handwriting-quality scoring mode (form / fit / both / off). Persisted.
     * Only changes what the headline score reports and whether feedback shows;
     * both dials are always computed and stored, so switching modes never
     * invalidates the recorded score history. Clears any stale feedback.
     */
    fun setScoringMode(mode: ScoringMode) {
        _uiState.update { state ->
            if (state.scoringMode == mode) return@update state
            settingsRepository.setScoringMode(mode)
            // Clear ALL advisory feedback (single-char AND per-kana word chips),
            // per the "reset wherever lastScore is" invariant — a mode change
            // must not leave stale chips lingering over the sheet.
            state.copy(
                scoringMode = mode,
                lastScore = null,
                lastScoredCharacter = null,
                lastWordScores = null,
                lastWordAverage = null,
            )
        }
    }

    /**
     * Brush ink color picker (persisted ARGB Int). Purely visual — it recolors
     * the ink via [PracticeUiState.brushInkColor] → TracingCanvas, and leaves
     * stroke geometry, scoring, and scheduling untouched (no session rebuild).
     */
    fun setBrushInkColor(color: Int) {
        _uiState.update { state ->
            if (state.brushInkColor == color) return@update state
            settingsRepository.setBrushInkColor(color)
            state.copy(brushInkColor = color)
        }
    }

    /**
     * Dark-appearance brush ink picker (persisted ARGB Int) — the dark twin of
     * [setBrushInkColor], edited by the same Options row while dark mode is
     * active. Purely visual: recolors ink at draw time, no sheet clear.
     */
    fun setBrushInkColorDark(color: Int) {
        _uiState.update { state ->
            if (state.brushInkColorDark == color) return@update state
            settingsRepository.setBrushInkColorDark(color)
            state.copy(brushInkColorDark = color)
        }
    }

    /**
     * Clears the writing sheet plus any pending FREE feedback that would
     * otherwise float over it — the shared tail of every setter whose change
     * invalidates committed ink or the paper card's strip layout
     * ([setPracticeLayout], [setBrushEffect], [setMnemonicsEnabled]).
     */
    private fun PracticeUiState.withClearedSheet(): PracticeUiState = copy(
        freeSubmitted = false,
        lastScore = null,
        lastScoredCharacter = null,
        lastWordScores = null,
        lastWordAverage = null,
        canvasClearKey = canvasClearKey + 1,
    )

    /**
     * Brush effect picker (persisted). Unlike the ink color, an effect bakes
     * different geometry into committed ink, so switching clears the current
     * sheet (same rule as a layout change — see [setPracticeLayout]) and drops
     * any pending FREE feedback that would otherwise float over the blank sheet.
     */
    fun setBrushEffect(effect: BrushEffect) {
        _uiState.update { state ->
            if (state.brushEffect == effect) return@update state
            settingsRepository.setBrushEffect(effect)
            state.copy(brushEffect = effect).withClearedSheet()
        }
    }

    /**
     * Auto-narration toggle (Options sheet, Writing only). When on, the
     * device TTS speaks each newly shown character/word the instant it appears —
     * in free practice AND the writing quiz — so the learner hears the reading
     * without tapping the speaker. Persisted. Reading never narrates (hearing
     * the answer would defeat recognition practice), so the toggle is hidden in
     * Reading mode. The speaking itself is driven by PracticeScreen off this
     * flag and the shown glyph; this just persists + publishes the preference.
     */
    fun setAutoNarrate(enabled: Boolean) {
        if (enabled == _uiState.value.autoNarrateEnabled) return
        settingsRepository.setAutoNarrateEnabled(enabled)
        _uiState.update { it.copy(autoNarrateEnabled = enabled) }
    }

    /**
     * Appearance selector (Options sheet, both modes): System / Light /
     * Dark. Persisted + published; MainActivity resolves it to the theme.
     * NO canvasClearKey bump / withClearedSheet — a theme flip recolors the
     * sheet but never moves the strips or the grid, so committed ink stays
     * exactly where it was drawn (it simply redraws in the active theme's ink).
     */
    fun setAppearance(mode: AppearanceMode) {
        if (mode == _uiState.value.appearance) return
        settingsRepository.setAppearance(mode)
        _uiState.update { it.copy(appearance = mode) }
    }

    /**
     * Reading answer read-aloud toggle (Options sheet, Reading only). When
     * on (the default), the device TTS speaks the character/word once its
     * answer is revealed — after a flashcard Check or choice tap, and after a
     * reading-quiz answer — so the learner hears the reading they just
     * recalled. The Reading counterpart of [setAutoNarrate]: speaking only
     * AFTER the answer keeps recognition honest. Persisted. The speaking
     * itself is driven by PracticeScreen off this flag and the revealed glyph.
     */
    fun setReadingAutoSpeak(enabled: Boolean) {
        if (enabled == _uiState.value.readingAutoSpeakEnabled) return
        settingsRepository.setReadingAutoSpeakEnabled(enabled)
        _uiState.update { it.copy(readingAutoSpeakEnabled = enabled) }
    }

    /**
     * Reading-flashcard "Also test meaning" toggle (words only). When on, a word
     * flashcard asks the reading first, then the meaning — in the SAME answer
     * style (Type → type it, Choose → tap it). While matching, the current group
     * of words starts over with or without its meanings. Persisted. Independent
     * of the reading quiz's own session-scoped meaning toggle.
     */
    fun setReadingMeaningPractice(enabled: Boolean) {
        if (enabled == _uiState.value.readingMeaningPractice) return
        settingsRepository.setReadingMeaningPractice(enabled)
        _uiState.update {
            it.copy(
                readingMeaningPractice = enabled,
                readingFlashcard = it.readingFlashcard?.restartMatchGroup(++quizRunSeq, enabled),
            )
        }
    }

    /**
     * Memory-hints (mnemonics) toggle (Options sheet, both modes). When
     * on, the "How to remember" chip and the quiz/flashcard Hint buttons show
     * wherever a kana has a mnemonic. Persisted; display-only for scoring.
     * The chip lives in the paper card's reserved footer strip, so toggling
     * changes the sheet's strip layout — clear the sheet like [setBrushEffect]
     * (strip heights must stay constant under px-stored ink) and drop any
     * pending FREE feedback with it.
     */
    fun setMnemonicsEnabled(enabled: Boolean) {
        _uiState.update { state ->
            if (state.mnemonicsEnabled == enabled) return@update state
            settingsRepository.setMnemonicsEnabled(enabled)
            state.copy(mnemonicsEnabled = enabled).withClearedSheet()
        }
    }

    /**
     * Toggles the "Kanji" reference button. Like [setMnemonicsEnabled] the chip
     * lives in the paper card's reserved footer strip, so clear the sheet on a
     * change (strip heights must stay constant under px-stored ink).
     */
    fun setKanjiHintsEnabled(enabled: Boolean) {
        _uiState.update { state ->
            if (state.kanjiHintsEnabled == enabled) return@update state
            settingsRepository.setKanjiHintsEnabled(enabled)
            state.copy(kanjiHintsEnabled = enabled).withClearedSheet()
        }
    }

    /**
     * Promotes one kana's mnemonic alternate (the "More ways to remember"
     * picker in the mnemonic dialog); a null [keyword] restores the default.
     * Persisted per kana. Display-only, so no sheet clear: the chip and
     * dialog just resolve a different entry from now on.
     */
    fun chooseMnemonic(glyph: String, keyword: String?) {
        val current = _uiState.value.mnemonicChoices
        val updated = if (keyword == null) current - glyph else current + (glyph to keyword)
        if (updated == current) return
        settingsRepository.setMnemonicChoices(updated)
        _uiState.update { it.copy(mnemonicChoices = updated) }
    }

    /**
     * Saves a learner-authored ("Add your own") mnemonic for [glyph] and
     * promotes it to that kana's default. Title/description are trimmed,
     * clamped to [CUSTOM_MNEMONIC_TITLE_MAX]/[CUSTOM_MNEMONIC_STORY_MAX], and
     * the title uppercased (like the built-in keywords). A same-title entry for
     * the glyph is replaced rather than duplicated. No-ops on blank input.
     */
    fun addCustomMnemonic(glyph: String, title: String, description: String) {
        // Collapse ALL whitespace (incl. newlines) in the title: it becomes the
        // promoted mnemonic choice, stored one-per-line as "glyph=TITLE", so an
        // embedded newline (e.g. pasted text — singleLine only blocks the Enter
        // key, not paste) would corrupt that line format.
        val cleanTitle = title.trim().replace(Regex("\\s+"), " ").uppercase().take(CUSTOM_MNEMONIC_TITLE_MAX)
        val cleanStory = description.trim().take(CUSTOM_MNEMONIC_STORY_MAX)
        if (cleanTitle.isBlank() || cleanStory.isBlank()) return
        val entry = KanaMnemonic(keyword = cleanTitle, story = cleanStory)
        val current = _uiState.value.customMnemonics
        val forGlyph = current[glyph].orEmpty().filterNot { it.keyword == cleanTitle } + entry
        val updatedCustoms = current + (glyph to forGlyph)
        // Creating it makes it this kana's default (the shown mnemonic).
        val updatedChoices = _uiState.value.mnemonicChoices + (glyph to cleanTitle)
        settingsRepository.setCustomMnemonics(updatedCustoms)
        settingsRepository.setMnemonicChoices(updatedChoices)
        _uiState.update {
            it.copy(customMnemonics = updatedCustoms, mnemonicChoices = updatedChoices)
        }
    }

    /**
     * Deletes a learner-authored mnemonic. If it was the current default, the
     * choice is cleared so the kana falls back to its built-in default.
     */
    fun deleteCustomMnemonic(glyph: String, title: String) {
        val current = _uiState.value.customMnemonics
        val remaining = current[glyph].orEmpty().filterNot { it.keyword == title }
        val updatedCustoms = if (remaining.isEmpty()) current - glyph else current + (glyph to remaining)
        if (updatedCustoms == current) return
        settingsRepository.setCustomMnemonics(updatedCustoms)
        var choices = _uiState.value.mnemonicChoices
        if (choices[glyph] == title) {
            choices = choices - glyph
            settingsRepository.setMnemonicChoices(choices)
        }
        _uiState.update { it.copy(customMnemonics = updatedCustoms, mnemonicChoices = choices) }
    }

    /**
     * Beginner-mode toggle (opening screen). When on, the kana-concept ⓘ help
     * icons + the "New to kana?" overview are shown; off (default) hides them so
     * the screens stay uncluttered. Persisted; a display preference only.
     */
    fun setBeginnerMode(enabled: Boolean) {
        if (enabled == _uiState.value.beginnerMode) return
        settingsRepository.setBeginnerMode(enabled)
        _uiState.update { it.copy(beginnerMode = enabled) }
    }

    /**
     * Repetition layout: tiles the canvas with span×span copies of the
     * current character/word so several attempts fit on one sheet.
     * Persisted like the grid toggle; unlike it, changing layout clears
     * the sheet (the ghost cells move, so stale ink would misalign) — and
     * with it any pending FREE-practice feedback (submitted flag + score
     * cards), which would otherwise float over the freshly-blanked sheet.
     */
    fun setPracticeLayout(layout: PracticeLayout) {
        _uiState.update { state ->
            if (state.practiceLayout == layout) return@update state
            settingsRepository.setPracticeLayout(layout)
            state.copy(practiceLayout = layout).withClearedSheet()
        }
    }

    // ---- LIBRARY --------------------------------------------------------

    /** Opens the character/word library overlay (any phase; purely visual). */
    fun openLibrary() {
        _uiState.update { it.copy(isLibraryOpen = true) }
    }

    /**
     * Library pick: free practice starting at [character], with the WHOLE
     * deck (learned or not — the library is the explicit escape hatch from
     * the SRS gating) available via Next. Abandons any in-progress session
     * steps; a new session can be started from the COMPLETE summary later.
     */
    fun practiceCharacter(character: HiraganaCharacter) {
        _uiState.update { state ->
            // The library only lists the active script (it is a section
            // switch), so the free deck for a tapped character is that same
            // active-script subset — Next cycles within the current script.
            val deck = state.activeScriptCharacters
            if (deck.isEmpty()) return@update state
            state.practicing(deck, deck.indexOfFirst { it.id == character.id }.coerceAtLeast(0))
        }
    }

    /** Free practice of [characters], starting at [index] on a blank sheet. */
    private fun PracticeUiState.practicing(characters: List<HiraganaCharacter>, index: Int) = copy(
        isLibraryOpen = false,
        phase = SessionPhase.FREE,
        freeCharacters = characters,
        freeWords = emptyList(),
        currentIndex = index,
        gradedCount = 0,
        freeWord = null,
        freeSubmitted = false,
        lastScore = null,
        lastScoredCharacter = null,
        lastWordScores = null,
        lastWordAverage = null,
        canvasClearKey = canvasClearKey + 1,
    )

    // ---- HOME SCREEN WIDGET ---------------------------------------------

    /**
     * A tap on the widget: show [glyph] for writing. Waits for the library to
     * load (also through a failure and Retry). A running quiz asks first. The
     * Library answers for itself, because only it knows about an unsaved set
     * selection. Everything else closes without asking.
     */
    fun requestKana(glyph: String) {
        _uiState.update { it.copy(kanaRequest = KanaRequest(glyph)) }
        val state = _uiState.value
        when {
            state.isLoading || state.errorMessage != null -> Unit
            state.quiz?.stage == QuizStage.RUNNING ->
                _uiState.update { it.copy(kanaRequest = KanaRequest(glyph, askToExitQuiz = true)) }
            state.isLibraryShowing -> Unit
            else -> openRequestedKana()
        }
    }

    /** The learner chose to stay where they are. */
    fun dropKanaRequest() {
        _uiState.update { it.copy(kanaRequest = null) }
    }

    /**
     * Opens the requested kana in Writing free practice, closing whatever was
     * open. Next goes through the usual deck. A kana that has left the scope
     * since the widget was drawn opens alone: never another one in its place.
     */
    fun openRequestedKana() {
        val glyph = _uiState.value.kanaRequest?.glyph ?: return
        val character = _uiState.value.deck.byGlyph[glyph] ?: return dropKanaRequest()
        settingsRepository.setAppMode(AppMode.WRITING)
        _uiState.update { state ->
            val deck = state.activeScriptCharacters
            val index = deck.indexOfFirst { it.id == character.id }
            state.copy(
                kanaRequest = null,
                widgetOpens = state.widgetOpens + 1,
                appMode = AppMode.WRITING,
                quiz = null,
                readingFlashcard = null,
                pendingOpenSetsManager = false,
            ).practicing(if (index >= 0) deck else listOf(character), index.coerceAtLeast(0))
        }
    }

    /**
     * Library pick: free practice of [word] traced whole — one sheet with
     * a cell per kana, graded once per attempt. Mirrors [practiceCharacter]:
     * the whole active-script word list becomes the free queue (positioned at
     * the tapped word), so **Next** cycles through the words just as it cycles
     * the character deck. Same FREE semantics — attempts are recorded with
     * [PracticeSource.FREE], no unlock or scheduling side effects. Falls back
     * to a lone repeating sheet if the word isn't in the active scope.
     */
    fun practiceWord(word: VocabularyWord) {
        _uiState.update { state ->
            val words = state.activeScriptWords
            val start = words.indexOfFirst { it.kana == word.kana }
            state.copy(
                isLibraryOpen = false,
                phase = SessionPhase.FREE,
                freeCharacters = emptyList(),
                // In scope → the whole word list (Next cycles it); otherwise a
                // lone word that just repeats.
                freeWords = if (start >= 0) words else emptyList(),
                currentIndex = if (start >= 0) start else 0,
                gradedCount = 0,
                freeWord = if (start >= 0) words[start] else word,
                freeSubmitted = false,
                lastScore = null,
                lastScoredCharacter = null,
                lastWordScores = null,
                lastWordAverage = null,
                canvasClearKey = state.canvasClearKey + 1,
            )
        }
    }

    // ---- PRACTICE SETS ---------------------------------------------------

    /**
     * Free practice of a saved set (no scoring side effects on SRS, same as
     * [practiceCharacter]/[practiceWord]). A character set becomes the free
     * deck (Next cycles the characters); a word set becomes the free word
     * queue (Next cycles the words). Members that no longer resolve are
     * dropped; an empty resolved set is a no-op.
     */
    fun practiceSet(setId: Long) {
        _uiState.update { state ->
            val set = state.practiceSet(setId) ?: return@update state
            when (set.type) {
                PracticeSetType.CHARACTERS -> {
                    val chars = set.members
                        .mapNotNull { glyph -> state.deck.byGlyph[glyph] }
                    if (chars.isEmpty()) return@update state
                    state.copy(
                        isLibraryOpen = false,
                        phase = SessionPhase.FREE,
                        freeCharacters = chars,
                        freeWords = emptyList(),
                        currentIndex = 0,
                        gradedCount = 0,
                        freeWord = null,
                        freeSubmitted = false,
                        lastScore = null,
                        lastScoredCharacter = null,
                        lastWordScores = null,
                        lastWordAverage = null,
                        canvasClearKey = state.canvasClearKey + 1,
                    )
                }
                PracticeSetType.WORDS -> {
                    val words = set.members
                        .mapNotNull { kana -> state.deck.byKana[kana] }
                    if (words.isEmpty()) return@update state
                    state.copy(
                        isLibraryOpen = false,
                        phase = SessionPhase.FREE,
                        freeCharacters = emptyList(),
                        freeWords = words,
                        currentIndex = 0,
                        gradedCount = 0,
                        freeWord = words.first(),
                        freeSubmitted = false,
                        lastScore = null,
                        lastScoredCharacter = null,
                        lastWordScores = null,
                        lastWordAverage = null,
                        canvasClearKey = state.canvasClearKey + 1,
                    )
                }
            }
        }
    }

    /** Creates and persists a new practice set. No-op on a blank name / empty members. */
    fun savePracticeSet(
        name: String,
        type: PracticeSetType,
        script: Script,
        members: List<String>,
    ) {
        if (name.isBlank() || members.isEmpty()) return
        storage("Couldn’t save the set $name.") {
            practiceSetRepository.createSet(name.trim(), type, script, members)
        }
    }

    fun saveSetDraft(id: Long?, name: String, type: PracticeSetType, script: Script, members: List<String>) {
        if (name.isBlank() || members.isEmpty() || _uiState.value.setSave == SetSave.SAVING) return
        _uiState.update { it.copy(setSave = SetSave.SAVING) }
        viewModelScope.launch {
            try {
                if (id == null) practiceSetRepository.createSet(name.trim(), type, script, members)
                else practiceSetRepository.editSet(id, name.trim(), members)
                _uiState.update { it.copy(setSave = SetSave.SAVED) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Set save failed", e)
                _uiState.update { it.copy(setSave = SetSave.FAILED) }
            }
        }
    }

    fun clearSetSave() {
        _uiState.update { it.copy(setSave = SetSave.IDLE) }
    }

    /**
     * Generates a Word set from the learner's **strong kana**: every word in the
     * active script whose reading units are all kana scored 85+ in BOTH writing
     * (displayed average) and reading (MCQ/typed avg). Great for cementing what you
     * already know without meeting a brand-new kana. Publishes a one-shot
     * [PracticeUiState.transientMessage] with the outcome (created N words, or
     * guidance when nothing qualifies yet).
     */
    fun generateStrongKanaWordSet() {
        val state = _uiState.value
        val threshold = 85
        // A reading unit (single kana OR a yōon composite like きょ, both of
        // which have their own score rows) counts as mastered only when it
        // clears the bar in writing AND reading.
        val mastered = buildSet {
            val glyphs = state.scoreStats.keys + state.readingStats.keys
            for (g in glyphs) {
                val writing = state.scoreStats[g]?.displayAverage
                val reading = state.readingStats[g]?.colorPercent
                if (writing != null && writing >= threshold &&
                    reading != null && reading >= threshold
                ) {
                    add(g)
                }
            }
        }
        val members = StrongKanaWords.select(state.activeScriptWords, mastered).map { it.kana }
        if (members.isEmpty()) {
            _uiState.update {
                it.copy(
                    transientMessage = "No words yet — reach 85+ in both writing and " +
                        "reading on more kana first.",
                )
            }
            return
        }
        val name = "Strong-kana words (${state.activeScript.displayName})"
        storage("Couldn’t create the strong-kana set.") {
            practiceSetRepository.createSet(name, PracticeSetType.WORDS, state.activeScript, members)
            _uiState.update { it.copy(transientMessage = "Created $name · ${members.size} words") }
        }
    }

    fun clearTransientMessage() {
        if (_uiState.value.transientMessage != null) {
            _uiState.update { it.copy(transientMessage = null) }
        }
    }

    /** Replaces a set's members (add/remove while editing). No-op on empty members. */
    fun renamePracticeSet(id: Long, name: String) {
        if (name.isBlank()) return
        storage("Couldn’t rename the set to $name.") { practiceSetRepository.renameSet(id, name.trim()) }
    }

    fun deletePracticeSet(id: Long) {
        storage("Couldn’t delete the set.") { practiceSetRepository.deleteSet(id) }
    }

    // ---- QUIZ ------------------------------------------------------------

    /**
     * "Quiz me!" in the library: opens the quiz setup overlay. [setId] is null
     * for the default active-script character quiz, or a saved set's id to
     * preselect that set as the quiz source (the setup card's source picker
     * lets the learner change it either way).
     */
    fun openQuiz(setId: Long? = null, kind: QuizKind = QuizKind.WRITING) {
        _uiState.update { state ->
            // Only preselect a set that still exists; otherwise fall back to
            // the default source so the picker never starts on a dangling id.
            val source = setId?.takeIf { id -> state.practiceSets.any { it.id == id } }
            val poolSize = state.quizSourceSize(source)
            if (poolSize == 0) return@update state
            state.copy(
                quiz = QuizState(
                    elapsedTime = elapsedTime,
                    requestedCount = 5.coerceAtMost(poolSize),
                    showGrid = state.isGridEnabled,
                    selectedSetId = source,
                    kind = kind,
                    wordSource = state.practiceSet(source)?.type == PracticeSetType.WORDS,
                ),
            )
        }
    }

    /**
     * Setup-screen source picker: switch between the default active-script
     * character quiz ([setId] null) and any saved set. Re-clamps the requested
     * count to the new source's size.
     */
    fun setQuizSource(setId: Long?) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            val poolSize = state.quizSourceSize(setId)
            state.copy(
                quiz = quiz.copy(
                    selectedSetId = setId,
                    wordSource = state.practiceSet(setId)?.type == PracticeSetType.WORDS,
                    requestedCount = quiz.requestedCount.coerceIn(1, poolSize.coerceAtLeast(1)),
                ),
            )
        }
    }

    /** Reading-quiz setup: choose, type or match. */
    fun setReadingAnswerStyle(style: ReadingAnswerStyle) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(readingAnswerStyle = style))
        }
    }

    /** Reading-quiz setup: which way round to ask (see [ReadingDirection]). */
    fun setReadingDirection(direction: ReadingDirection) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(readingDirection = direction))
        }
    }

    /** Reading-quiz setup: also test the English meaning (word sources only). */
    fun setReadingTestMeaning(enabled: Boolean) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(readingTestMeaning = enabled))
        }
    }

    /** Quiz setup (reading + writing): offer the pre-answer Hint button per run. */
    fun setShowHints(enabled: Boolean) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(showHints = enabled))
        }
    }

    /** Writing-quiz setup: play the answer's stroke-order animation after Submit. */
    fun setShowStrokeDemo(enabled: Boolean) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(showStrokeDemo = enabled))
        }
    }

    /** Quiz setup (reading + writing): no clock, a stopwatch or a countdown. */
    fun setTimerMode(mode: QuizTimerMode) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(timerMode = mode))
        }
    }

    /** Quiz setup: the learner's own countdown length. It stays for retakes too. */
    fun setTimeLimit(seconds: Int) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(
                quiz = quiz.copy(
                    userTimeLimitSeconds = seconds.coerceIn(MIN_TIME_LIMIT, MAX_TIME_LIMIT),
                ),
            )
        }
    }

    // --- Countdown. It ends here, not in the composable: a job watches the
    // clock, and every quiz action checks it too, so a late tap adds nothing.

    /** Numbers the quiz runs and Match passes, also across closed ones (see [QuizState.begin]). */
    private var quizRunSeq = 0L
    private var countdownJob: Job? = null

    /** Flags the last seconds of the running countdown and ends that run at zero, no other. */
    private fun watchCountdown() {
        countdownJob?.cancel()
        val runId = _uiState.value.quiz?.takeIf { it.countdownSince != null }?.runId ?: return
        countdownJob = viewModelScope.launch {
            while (true) {
                val quiz = _uiState.value.quiz ?: return@launch
                if (quiz.runId != runId || quiz.countdownSince == null) return@launch
                if (endQuizIfTimeUp()) return@launch
                val left = quiz.timeLeftMillis() ?: return@launch
                if (left <= LAST_SECONDS_MILLIS) {
                    if (!quiz.lastSeconds) {
                        _uiState.update { it.copy(quiz = it.quiz?.copy(lastSeconds = true)) }
                    }
                    delay(left)
                } else {
                    delay(left - LAST_SECONDS_MILLIS)
                }
            }
        }
    }

    /**
     * Opens the summary if the countdown has reached zero. Answered items keep
     * their results and pending scores still arrive. True when the time is up.
     */
    private fun endQuizIfTimeUp(): Boolean {
        if (_uiState.value.quiz?.isTimeUp() != true) return false
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.showingQuiz(
                quiz.stopCountdown().copy(
                    stage = QuizStage.SUMMARY, timedOut = true, revealed = false, submitted = false,
                ),
            )
        }
        return true
    }

    // Why the countdown waits. It goes on only once neither holds any more.
    private var appHidden = false
    private var editingMnemonic = false

    /** The app left the screen: the countdown waits. The stopwatch runs on. */
    fun pauseQuizCountdown() {
        appHidden = true
        holdCountdown()
    }

    /** The app is back: a countdown paused by [pauseQuizCountdown] goes on. */
    fun resumeQuizCountdown() {
        appHidden = false
        releaseCountdown()
    }

    /**
     * The "Add your own" memory hint editor opened or closed. The countdown
     * waits for it, because the summary would discard what the learner typed.
     */
    fun setEditingMnemonic(editing: Boolean) {
        editingMnemonic = editing
        if (editing) holdCountdown() else releaseCountdown()
    }

    private fun holdCountdown() {
        if (endQuizIfTimeUp()) return
        _uiState.update { state ->
            state.copy(quiz = state.quiz?.stopCountdown(paused = true))
        }
    }

    private fun releaseCountdown() {
        if (appHidden || editingMnemonic || _uiState.value.quiz?.countdownPaused != true) return
        _uiState.update { state -> state.copy(quiz = state.quiz?.startCountdown()) }
        watchCountdown()
    }

    /** Moves the quiz to another item or stage: blank canvas, no old feedback. */
    private fun PracticeUiState.showingQuiz(quiz: QuizState) = copy(
        quiz = quiz,
        lastScore = null,
        lastScoredCharacter = null,
        lastWordScores = null,
        lastWordAverage = null,
        canvasClearKey = canvasClearKey + 1,
    )

    /**
     * Records a READING answer for the current item: correct → 100, wrong → 0
     * in [QuizState.results] (the summary reads it), and reveals the item so the
     * running screen shows the answer + audio before Next. Session-only for now;
     * persistent reading stats arrive with the reading_progress table.
     */
    fun readingResult(correct: Boolean) {
        if (endQuizIfTimeUp()) return
        val quiz = _uiState.value.quiz ?: return
        // Re-entry guard, mirroring quizSubmit: without it two near-simultaneous
        // taps (two fingers on adjacent MC options) both persist, double-counting
        // the permanent reading_progress tally for one question.
        if (quiz.stage != QuizStage.RUNNING || quiz.submitted) return
        val item = quiz.current ?: return
        // Special marks are always answered by choice (no romaji to type, and
        // nobody should be asked to type ー), so their result belongs in the
        // multiple-choice tally even if TYPE is the chosen style — mirrors the
        // forced-choice UI in ReadingQuizRunning. True in BOTH reading
        // directions, hence no [ReadingDirection] term here; a reverse answer
        // is recorded against the same item and the same two tallies, since
        // recognising and recalling one kana are two goes at the same item.
        val markStyle = SpecialKana.readingLabel(item.answer) != null
        val typed = quiz.readingAnswerStyle == ReadingAnswerStyle.TYPE && !markStyle
        _uiState.update { state ->
            val q = state.quiz ?: return@update state
            val newStreak = if (correct) q.streak + 1 else 0
            val message = StreakEncouragement.messageFor(newStreak, correct, q.streakMessage)
            state.copy(
                quiz = q.copy(
                    revealed = true,
                    submitted = true,
                    results = q.results + (item.key to if (correct) 100 else 0),
                    submittedKeys = q.submittedKeys + item.key,
                    streak = newStreak,
                    streakMessage = message,
                    everWrong = q.everWrong || !correct,
                ).stopClockIfDone(),
            )
        }
        // Persist the pass/fail into the reading tally (keyed by the glyph/word,
        // split by answer style). Fire-and-forget; the Library tint updates via
        // the readingStats collector.
        val answeredAt = clock.millis()
        storage("Couldn’t save your reading for ${item.answer}.") {
            readingProgressRepository.record(item.answer, typed, correct, answeredAt)
        }
    }

    /**
     * The reading of a word was wrong while its meaning is still to come. The
     * item has no result yet, and the learner can still go back and start it
     * over, but a run with a mistake never sets a best time.
     */
    fun readingMistake() {
        if (endQuizIfTimeUp()) return
        _uiState.update { it.copy(quiz = it.quiz?.copy(everWrong = true)) }
    }

    // --- Match, in the quiz and in practice. The rules live in QuizRules; only the waiting is done here.

    private var matchRefillJob: Job? = null

    /** One tap on the quiz's matching board. Returns what to tell the learner if it completed a try. */
    fun matchTap(side: MatchSide, slot: Int): MatchFeedback? {
        if (endQuizIfTimeUp()) return null
        val before = _uiState.value.quiz?.takeIf { it.stage == QuizStage.RUNNING } ?: return null
        val (quiz, event) = before.tapMatch(side, slot) ?: return null
        _uiState.update { it.copy(quiz = quiz) }
        if (!scheduleMatch(event, quiz.match)) return null
        // An item enters the results once, so it reaches the tally once.
        val answeredAt = clock.millis()
        for (key in quiz.results.keys - before.results.keys) {
            val kana = quiz.items.first { it.key == key }.answer
            val correct = quiz.results[key] == 100
            storage("Couldn’t save your reading for $kana.") {
                readingProgressRepository.record(kana, typed = false, correct = correct, answeredAt = answeredAt)
            }
        }
        return quiz.match?.feedback
    }

    /** The same for the board in flashcard practice, where nothing is recorded. */
    fun flashcardMatchTap(side: MatchSide, slot: Int): MatchFeedback? {
        val (cards, event) = _uiState.value.readingFlashcard?.tapMatch(side, slot, elapsedTime()) ?: return null
        _uiState.update { it.copy(readingFlashcard = cards) }
        return if (scheduleMatch(event, cards.match)) cards.match?.feedback else null
    }

    /** Plans what follows a completed try. False if the tap didn't complete one. */
    private fun scheduleMatch(event: MatchEvent, match: MatchQuiz?): Boolean {
        if (match == null) return false
        when (event) {
            is MatchEvent.Wrong -> updateMatchAfter(MATCH_MARK_MILLIS, match) { state ->
                state.copy(
                    quiz = state.quiz?.let { it.copy(match = it.match?.clearWrong(event)) },
                    readingFlashcard = state.readingFlashcard?.let { it.copy(match = it.match?.clearWrong(event)) },
                )
            }
            is MatchEvent.Matched -> {
                // The last pair always keeps its full time, the others share the limit.
                val limit = match.freeSince?.takeIf { !match.board.isFinished }
                    ?.let { it + MATCH_REFILL_MAX_MILLIS - elapsedTime() } ?: MATCH_MARK_MILLIS
                matchRefillJob?.cancel()
                matchRefillJob = updateMatchAfter(minOf(MATCH_MARK_MILLIS, limit), match) { state ->
                    state.copy(
                        quiz = state.quiz?.continueMatch(),
                        readingFlashcard = state.readingFlashcard
                            ?.continueMatch(++quizRunSeq, state.readingMeaningPractice),
                    )
                }
            }
            else -> return false
        }
        return true
    }

    /** Applies [change] after [millis], unless the round [match] is in has ended or was closed by then. */
    private fun updateMatchAfter(
        millis: Long,
        match: MatchQuiz,
        change: (PracticeUiState) -> PracticeUiState,
    ): Job = viewModelScope.launch {
        delay(millis)
        _uiState.update { state ->
            // Only one of the two is ever open, and a quiz keeps its last board in the summary.
            val now = if (state.quiz != null) state.quiz.takeIf { it.stage == QuizStage.RUNNING }?.match
            else state.readingFlashcard?.match
            if (now?.runId == match.runId && now.roundIndex == match.roundIndex) change(state) else state
        }
        saveBest()
    }

    /** Flashcards: choose, type or match. See [withAnswerStyle] for where each one goes on. */
    fun setFlashcardAnswerStyle(style: ReadingAnswerStyle) {
        _uiState.update {
            it.copy(
                readingFlashcard = it.readingFlashcard
                    ?.withAnswerStyle(style, ++quizRunSeq, it.readingMeaningPractice),
            )
        }
    }

    fun openReadingFlashcardsForCharacter(character: HiraganaCharacter) {
        val state = _uiState.value
        val chars = state.activeScriptCharacters
        if (chars.isEmpty()) return
        val cards = chars.map { ReadingCard(it.character, it.romaji, null) }
        val start = chars.indexOfFirst { it.id == character.id }.coerceAtLeast(0)
        _uiState.update { it.copy(readingFlashcard = state.flashcards(cards, start)) }
    }

    /** Opens the reading flashcard flip over the scoped words, starting at [word]. */
    fun openReadingFlashcardsForWord(word: VocabularyWord) {
        val state = _uiState.value
        val words = ScriptScope.scopedWords(
            state.allWords,
            state.activeScript,
            state.includeDiacritics,
            state.includeYoon,
            state.includeExtended,
        )
        if (words.isEmpty()) return
        val cards = words.map {
            ReadingCard(
                it.kana, state.pronunciationOf(it), it.meaning,
                it.kanji, it.kanjiUsage, it.otherKanjiForms,
            )
        }
        val start = words.indexOfFirst { it.kana == word.kana }.coerceAtLeast(0)
        _uiState.update { it.copy(readingFlashcard = state.flashcards(cards, start)) }
    }

    /**
     * Reading-track counterpart of [practiceSet]: opens the flashcard flip over
     * exactly a saved set's members (a character set → glyph/reading cards, a
     * word set → kana/reading/meaning cards). Members that no longer resolve are
     * dropped; an empty resolved set is a no-op. Flagged [ReadingFlashcardState.fromSet]
     * so closing returns to the Sets tab.
     */
    fun openReadingFlashcardsForSet(setId: Long) {
        val state = _uiState.value
        val set = state.practiceSet(setId) ?: return
        val cards = when (set.type) {
            PracticeSetType.CHARACTERS -> set.members.mapNotNull { glyph ->
                state.deck.byGlyph[glyph]
                    ?.let { ReadingCard(it.character, it.romaji, null) }
            }
            PracticeSetType.WORDS -> set.members.mapNotNull { kana ->
                state.deck.byKana[kana]
                    ?.let {
                        ReadingCard(
                            it.kana, state.pronunciationOf(it), it.meaning,
                            it.kanji, it.kanjiUsage, it.otherKanjiForms,
                        )
                    }
            }
        }
        if (cards.isEmpty()) return
        _uiState.update { it.copy(readingFlashcard = state.flashcards(cards, fromSet = true)) }
    }

    /**
     * Flips the current flashcard to reveal its reading + meaning, and advances
     * the study streak ([correct] is the card's self-check result). Guarded
     * against a double reveal so one answer counts once.
     */
    fun flashcardReveal(correct: Boolean) {
        _uiState.update { s ->
            val fc = s.readingFlashcard ?: return@update s
            if (fc.revealed) return@update s
            val newStreak = if (correct) fc.streak + 1 else 0
            val message = StreakEncouragement.messageFor(newStreak, correct, fc.streakMessage)
            s.copy(readingFlashcard = fc.copy(revealed = true, streak = newStreak, streakMessage = message))
        }
    }

    /**
     * Advances to the next flashcard (wraps), face-down again. Right or wrong
     * both simply move on — flashcards are study, nothing is recorded.
     */
    fun flashcardNext() {
        _uiState.update { s ->
            val fc = s.readingFlashcard ?: return@update s
            val next = if (fc.cards.isEmpty()) 0 else (fc.index + 1) % fc.cards.size
            s.copy(readingFlashcard = fc.copy(index = next, revealed = false, serial = fc.serial + 1))
        }
    }

    /** Closes the flashcard overlay, back to the reading Library. */
    fun closeReadingFlashcards() {
        _uiState.update {
            it.copy(
                readingFlashcard = null,
                // A set-launched flip reopens the Sets tab, like closeQuiz.
                pendingOpenSetsManager = it.readingFlashcard?.fromSet == true,
            )
        }
    }

    /**
     * Back/close/Done from any quiz stage; the library (and phase) underneath
     * resume untouched. A quiz launched from a saved set ([QuizState.selectedSetId]
     * non-null) flags [PracticeUiState.pendingOpenSetsManager] so the library
     * reopens on the Sets tab rather than the browse page.
     */
    fun closeQuiz() {
        _uiState.update {
            val quiz = it.quiz ?: return@update it
            it.copy(
                quiz = null,
                pendingOpenSetsManager = quiz.selectedSetId != null,
                // Drop any lingering feedback (incl. a late async recognition
                // update) so it can't flash on the screen underneath.
                lastScore = null,
                lastScoredCharacter = null,
                lastWordScores = null,
                lastWordAverage = null,
                canvasClearKey = it.canvasClearKey + 1,
            )
        }
    }

    /** Clears the [PracticeUiState.pendingOpenSetsManager] one-shot once the library has selected the Sets tab. */
    fun consumeOpenSetsManager() {
        if (_uiState.value.pendingOpenSetsManager) {
            _uiState.update { it.copy(pendingOpenSetsManager = false) }
        }
    }

    /**
     * Setup-screen count: preset chips, the +/− stepper, and the free-typed
     * number all land here; clamped to what the deck can actually serve.
     */
    fun setQuizCount(count: Int) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            val poolSize = state.quizSourceSize(quiz.selectedSetId)
            state.copy(
                quiz = quiz.copy(
                    requestedCount = count.coerceIn(1, poolSize.coerceAtLeast(1)),
                ),
            )
        }
    }

    /**
     * Quiz-local crosshair-grid toggle (setup switch, changeable mid-quiz
     * too). Deliberately NOT persisted: the quiz's blank-page preference
     * shouldn't clobber the user's normal practice setting.
     */
    fun toggleQuizGrid() {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            state.copy(quiz = quiz.copy(showGrid = !quiz.showGrid))
        }
    }

    /**
     * Builds the quiz deck and starts writing (also "Quiz again" on the
     * summary). For the default source, the active-script characters are
     * shuffled. For a saved set, the set's members (characters OR words) are the
     * pool, resolved to deck entries and shuffled. A Today's 10 quiz gets a new
     * mix instead.
     */
    fun startQuiz() {
        if (_uiState.value.quiz?.todaysTen == true) return startTodaysTen()
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            val pool = buildQuizPool(state, quiz.selectedSetId)
            if (pool.isEmpty() || quiz.pending.isNotEmpty()) return@update state
            val items = pool.take(quiz.requestedCount.coerceIn(1, pool.size))
            state.copy(
                quiz = quiz.begin(
                    ++quizRunSeq,
                    items,
                    state.answerPools(quiz.kind, pool),
                    bestSetup = if (quiz.kind == QuizKind.READING) state.bestSetupOf(quiz, items.size) else null,
                ),
                canvasClearKey = state.canvasClearKey + 1,
            )
        }
        watchCountdown()
    }

    /** Wrong answers for a reading quiz come from its whole source, [pool]. Writing needs none. */
    private fun PracticeUiState.answerPools(kind: QuizKind, pool: List<QuizItem>) =
        if (kind != QuizKind.READING) AnswerPools() else answerPools(
            pool.map { it.answer },
            pool.map { SpecialKana.readingLabel(it.answer) ?: it.prompt },
            pool.mapNotNull { it.subtitle },
        )

    /** The run whose time [saveBest] has dealt with. */
    private var bestSavedFor: Long? = null

    /** On the summary: stores the run's time if it counts, once, and shows how it compares. */
    private fun saveBest() {
        val quiz = _uiState.value.quiz ?: return
        val setup = quiz.bestSetup ?: return
        val millis = quiz.countingMillis ?: return
        if (quiz.runId == bestSavedFor) return
        bestSavedFor = quiz.runId
        val achievedAt = clock.millis()
        storage("Couldn’t save your best time.") {
            val previous = personalBestRepository.record(setup.key, millis, achievedAt)
            _uiState.update { live ->
                if (live.quiz?.runId != quiz.runId) live
                else live.copy(quiz = live.quiz.copy(bestResult = BestResult(millis, previous)))
            }
        }
    }

    // --- Today's 10: a quiz on ten weak or long unpracticed items, without a setup card.

    private var todaysTenJob: Job? = null

    /** What has to stay the same between the tap and the quiz, or the learner has moved on. */
    private data class Place(val mode: AppMode, val tab: Int, val runId: Long?)

    /**
     * Null where Today's 10 can't start: it does in the Library and from its own
     * summary, unless a tap on the widget is about to replace them.
     */
    private val PracticeUiState.todaysTenPlace: Place?
        get() {
            val mode = appMode ?: return null
            if (kanaRequest != null) return null
            val here = if (quiz != null) {
                quiz.todaysTen && quiz.stage == QuizStage.SUMMARY && quiz.pending.isEmpty()
            } else {
                !isLoading && isLibraryShowing
            }
            return if (here) Place(mode, librarySection, quiz?.runId) else null
        }

    /**
     * The Library's "Today's 10", and "Quiz again" on its summary. The mix is
     * worked out on every tap (see [TodaysTen]) and nothing about it is saved.
     * Until the quiz opens, further taps do nothing and leaving cancels it.
     */
    fun startTodaysTen() {
        if (todaysTenJob?.isActive == true) return
        val place = _uiState.value.todaysTenPlace ?: return
        val opening = viewModelScope.launch {
            val dates = lastPracticed(place.mode)
            _uiState.update { if (it.todaysTenPlace == place) it.withTodaysTen(dates) else it }
        }
        todaysTenJob = opening
        viewModelScope.launch {
            _uiState.first { it.todaysTenPlace != place }
            opening.cancel()
        }
    }

    /** Without the dates the mix still knows every score, so a failed read isn't worth an error. */
    private suspend fun lastPracticed(mode: AppMode): Map<String, Long> = try {
        if (mode == AppMode.READING) readingProgressRepository.lastPracticed()
        else practiceRepository.lastPracticed()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No practice dates for Today's 10", e)
        emptyMap()
    }

    private fun PracticeUiState.withTodaysTen(dates: Map<String, Long>): PracticeUiState {
        val words = librarySection == SECTION_WORDS
        val scope: List<QuizItem> =
            if (words) activeScriptWords.map { WordQuizItem(it, prompt = pronunciationOf(it)) }
            else activeScriptCharacters.map { CharQuizItem(it) }
        val kind = if (appMode == AppMode.READING) QuizKind.READING else QuizKind.WRITING
        val now = clock.millis()
        val mix = TodaysTen.pick(scope, TodaysTen.startOfToday(clock), Random.Default) { item ->
            val key = item.answer
            val score = if (kind == QuizKind.READING) readingStats[key]?.colorPercent
            else scoreStats[key]?.displayAverage
            val date = if (quiz != null && key in quiz.askedToday) now else dates[key]
            if (score == null && date == null) null else PracticeRecord(score, date ?: 0L)
        }
        if (mix.isEmpty()) return this
        val setup = quiz ?: QuizState(
            elapsedTime = elapsedTime, showGrid = isGridEnabled, kind = kind, wordSource = words, todaysTen = true,
        )
        return showingQuiz(setup.begin(++quizRunSeq, mix, answerPools(kind, scope)))
    }

    /**
     * From the SUMMARY, restart the quiz with only the items the learner did not
     * answer correctly this round — anything whose result is not a pass (100),
     * i.e. wrong, skipped AND not reached. Reuses the existing [QuizItem] instances (their
     * prompts are already baked in), so it needs no pool rebuild, and resets the
     * per-item state the same way [startQuiz] does. A no-op when nothing was
     * missed. Reading quizzes only (writing has no pass/fail results map).
     */
    fun retryWrong() {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            if (quiz.stage != QuizStage.SUMMARY) return@update state
            if (quiz.kind != QuizKind.READING) return@update state
            val missed = quiz.items.filter { quiz.results[it.key] != 100 }
            if (missed.isEmpty()) return@update state
            state.copy(
                quiz = quiz.begin(++quizRunSeq, missed.shuffled(), retake = true),
                canvasClearKey = state.canvasClearKey + 1,
            )
        }
        watchCountdown()
    }

    /**
     * From the WRITING-quiz SUMMARY, restart the quiz with only the items whose
     * handwriting score this round was strictly below [threshold] (a whole 1..99
     * number, the same scale the summary shows). Reuses the existing [QuizItem]
     * instances (prompts already baked in) and resets the per-item state exactly
     * like [startQuiz]. Incomplete words count too. A skipped or unscored item (no
     * entry in [QuizState.results], e.g. under ScoringMode.OFF) has no score to
     * be "under", so it is excluded. A no-op when nothing qualifies. This is the
     * writing counterpart to the reading quiz's [retryWrong].
     */
    fun retryBelowScore(threshold: Int) {
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            if (quiz.stage != QuizStage.SUMMARY) return@update state
            if (quiz.kind != QuizKind.WRITING || quiz.pending.isNotEmpty()) return@update state
            val below = quiz.items.filter { quiz.needsRetake(it.key, threshold) }
            if (below.isEmpty()) return@update state
            state.copy(
                quiz = quiz.begin(++quizRunSeq, below.shuffled(), retake = true),
                canvasClearKey = state.canvasClearKey + 1,
            )
        }
        watchCountdown()
    }

    /** Resolves the quiz pool as an ordered list of [QuizItem]s for the source. */
    private fun buildQuizPool(
        state: PracticeUiState,
        setId: Long?,
    ): List<QuizItem> {
        val set = state.practiceSet(setId)
        return when {
            set == null ->
                // Default source: active-script characters, shuffled.
                state.activeScriptCharacters.shuffled().map { CharQuizItem(it) }
            set.type == PracticeSetType.CHARACTERS ->
                set.members
                    .mapNotNull { glyph -> state.deck.byGlyph[glyph] }
                    .map { CharQuizItem(it) }
                    .shuffled()
            else ->
                set.members
                    .mapNotNull { kana -> state.deck.byKana[kana] }
                    .map { WordQuizItem(it, prompt = state.pronunciationOf(it)) }
                    .shuffled()
        }
    }

    /**
     * "Submit" — step one of the two-step quiz flow. Scores the ink the learner
     * wrote (records a [PracticeSource.QUIZ] attempt — never touches scheduling;
     * the grade is a neutral placeholder since the Library reads form/fit), then
     * enters the review sub-state: the score headline lands in
     * [QuizState.results], the answer/ghost is revealed, and the feedback card
     * shows. Does NOT advance and does NOT clear the canvas — the user compares
     * their ink to the revealed guide strokes, then taps Next. No-op without ink
     * (the UI calls [quizAdvance] to skip an empty canvas) or if already
     * submitted; double-tap guarded like the other grade paths.
     *
     * A word item is scored per-kana via [gradeWriting] (the same engine
     * as whole-word practice: each kana against its own reference, averaged);
     * [cells] carries the per-kana guide cells the canvas exposed. A single
     * character also uses [gradeWriting]. Either way the headline (the word
     * average, or the character score) lands in [QuizState.results].
     */
    fun quizSubmit(
        session: DrawingSession,
        cellRect: CellRect? = null,
        cells: List<CellRect> = emptyList(),
    ) {
        if (endQuizIfTimeUp()) return
        val quiz = _uiState.value.quiz ?: return
        if (quiz.stage != QuizStage.RUNNING || quiz.submitted) return
        val item = quiz.current ?: return
        if (session.strokes.none { it.points.isNotEmpty() }) return
        if (session === lastGradedSession) return

        submitWriting(item, session, cellRect, cells, quiz)
    }

    /**
     * "Next"/"Finish"/"Skip" — step two (and the empty-canvas skip). Advances to
     * the next character (or SUMMARY on the last), returns to the writing
     * sub-state, and clears the feedback so it doesn't distract on the next
     * character.
     */
    fun quizAdvance() {
        if (endQuizIfTimeUp()) return
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            if (quiz.stage != QuizStage.RUNNING) return@update state
            val finished = quiz.index + 1 >= quiz.items.size
            val left = quiz.current?.key
            val passedOver = if (left == null || left in quiz.submittedKeys) quiz.skippedKeys else quiz.skippedKeys + left
            state.showingQuiz(
                // Only the last item finishes the quiz. A clock its answer
                // stopped keeps that time.
                (if (finished) quiz.stopClock() else quiz).copy(
                    stage = if (finished) QuizStage.SUMMARY else QuizStage.RUNNING,
                    index = if (finished) quiz.index else quiz.index + 1,
                    revealed = false,
                    submitted = false,
                    // An item on screen again is open again, not skipped.
                    skippedKeys = if (finished) passedOver else passedOver - quiz.items[quiz.index + 1].key,
                ),
            )
        }
        saveBest()
    }

    /**
     * "Back" in a quiz: returns to the previous character (blank canvas, writing
     * sub-state). A clock the last answer stopped goes on while anything is
     * still unanswered, so going back for a skipped item isn't free time.
     */
    fun quizBack() {
        if (endQuizIfTimeUp()) return
        _uiState.update { state ->
            val quiz = state.quiz ?: return@update state
            if (quiz.stage != QuizStage.RUNNING || quiz.index == 0) return@update state
            state.showingQuiz(
                quiz.resumeClock().copy(
                    index = quiz.index - 1, revealed = false, submitted = false,
                    skippedKeys = quiz.skippedKeys - quiz.items[quiz.index - 1].key,
                ),
            )
        }
        watchCountdown()
    }

    private fun submitWriting(
        item: QuizItem,
        session: DrawingSession,
        cell: CellRect?,
        cells: List<CellRect>,
        quiz: QuizState?,
    ) {
        lastGradedSession = session
        val attempt = ++scoreAttemptSeq
        val source = if (quiz == null) PracticeSource.FREE else PracticeSource.QUIZ
        val state = _uiState.value
        val mode = state.scoringMode
        val key = item.key
        val snapshot = SubmittedInk(session)
        val boxes = cells.toList()
        val time = clock.millis()
        // Close input synchronously. Next may be tapped before geometry returns.
        _uiState.update { live ->
            if (quiz == null) live.copy(freeSubmitted = true, gradedCount = live.gradedCount + 1)
            else live.copy(
                quiz = quiz.copy(
                    submitted = true, revealed = true, submittedKeys = quiz.submittedKeys + key,
                    pending = quiz.pending + (key to attempt), results = quiz.results - key,
                    incomplete = quiz.incomplete - key,
                ).stopClockIfDone(),
            )
        }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val grade = withContext(scoringDispatcher) {
                gradeWriting(item, snapshot, source, mode, state.deck, cell, boxes, time)
            }
            val headline = grade.score?.headline ?: grade.average
            _uiState.update { live ->
                val current = live.quiz
                val result = if (current != null && current.runId == quiz?.runId && current.pending[key] == attempt) {
                    current.copy(
                        results = if (headline == null) current.results else current.results + (key to headline),
                        incomplete = if (grade.incomplete) current.incomplete + key else current.incomplete,
                        pending = if (grade.geometry == null) current.pending - key else current.pending,
                    )
                } else current
                if (attempt != scoreAttemptSeq || live.canvasClearKey != state.canvasClearKey) {
                    live.copy(quiz = result)
                } else live.copy(
                    quiz = result, lastScore = grade.score, lastScoredCharacter = grade.score?.let { item.answer },
                    lastWordScores = grade.units, lastWordAverage = grade.average,
                    incompleteWord = grade.incomplete,
                )
            }
            if (grade.rows.isNotEmpty()) saveWriting(item, snapshot, mode, grade, attempt, quiz?.runId)
        }
    }

    private fun saveWriting(
        item: QuizItem,
        snapshot: SubmittedInk,
        mode: ScoringMode,
        grade: WritingGrade,
        attempt: Long,
        runId: Long?,
    ) {
        // Saving and recognition overlap. Either can finish first. A failed
        // refinement retries only the UPDATE, never the successful INSERT.
        var rowId: Long? = null
        var changed: Int? = null
        fun persistRefinement() {
            val id = rowId ?: return
            val score = changed ?: return
            storage("Couldn’t save the updated score for ${item.answer}.") {
                practiceRepository.updateHeadline(id, score)
            }
        }
        storage("Couldn’t save your writing for ${item.answer}.") {
            rowId = practiceRepository.recordAttempts(grade.rows).singleOrNull()
            persistRefinement()
        }

        val geometry = grade.geometry ?: return
        val key = item.key
        val strokes = snapshot.strokes.map { stroke ->
            stroke.map { RecognizerStrokePoint(it.x, it.y, it.timestamp) }
        }
        viewModelScope.launch {
            val recognition = try {
                withTimeoutOrNull(2_000L) { handwritingRecognizer.recognize(strokes, item.answer) }
                    ?: RecognitionResult.UNAVAILABLE
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Recognition unavailable", e)
                RecognitionResult.UNAVAILABLE
            }
            val refined = CharacterScore.combine(geometry, recognition, mode)
            _uiState.update { live ->
                val current = live.quiz
                val result = if (current != null && current.runId == runId && current.pending[key] == attempt) {
                    current.copy(results = current.results + (key to refined.headline), pending = current.pending - key)
                } else current
                val visible = attempt == scoreAttemptSeq && live.lastScoredCharacter == item.answer
                live.copy(quiz = result, lastScore = if (visible) refined else live.lastScore)
            }
            if (refined.headline != grade.score?.headline) {
                changed = refined.headline
                persistRefinement()
            }
        }
    }

    private data class DeckLoad(
        val characters: List<HiraganaCharacter>,
        val allWords: List<VocabularyWord>,
    )

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application =
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HiraganaApplication
                PracticeViewModel(
                    characterRepository = application.container.characterRepository,
                    practiceRepository = application.container.practiceRepository,
                    vocabularyRepository = application.container.vocabularyRepository,
                    settingsRepository = application.container.settingsRepository,
                    practiceSetRepository = application.container.practiceSetRepository,
                    readingProgressRepository = application.container.readingProgressRepository,
                    personalBestRepository = application.container.personalBestRepository,
                    handwritingRecognizer = application.container.handwritingRecognizer,
                    ttsPlayer = application.container.ttsPronunciationPlayer,
                    appUpdater = application.container.appUpdater,
                )
            }
        }
    }
}
