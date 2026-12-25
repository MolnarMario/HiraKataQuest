package com.hive.hiragana.presentation.viewmodels

import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.KanaUnits
import com.hive.hiragana.domain.model.KanjiForm
import com.hive.hiragana.domain.model.KanjiUsage
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.domain.model.VocabularyWord

/** Stage of the library-launched "Quiz me!" overlay. */
enum class QuizStage { SETUP, RUNNING, SUMMARY }

/** Which track a quiz belongs to — Writing (handwriting) or Reading (recall). */
enum class QuizKind { WRITING, READING }

/** How the learner answers a READING quiz item. */
enum class ReadingAnswerStyle { CHOICE, TYPE }

/**
 * Which way round a READING quiz asks its items.
 *
 * [KANA_TO_ROMAJI] is recognition (the original behaviour): the printed glyph or
 * word is the prompt and the learner supplies its reading. [ROMAJI_TO_KANA]
 * inverts it into recall: the reading is the prompt and the learner supplies the
 * kana, either by picking it or by typing it with a Japanese keyboard.
 *
 * The two directions share one [QuizItem] — its `answer` is always the kana and
 * its `prompt` always the reading — so only the UI and the typed-answer matcher
 * differ ([RomajiMatch] forward, [KanaAnswerMatch] reverse). Both record into the
 * same per-item reading tallies.
 */
enum class ReadingDirection { KANA_TO_ROMAJI, ROMAJI_TO_KANA }

/** One reading flashcard: the printed glyph/word on the front, reading + meaning on the back. */
data class ReadingCard(
    val glyph: String,
    val romaji: String,
    val meaning: String?,
    // The word's kanji spelling, for informative-only reveal; null for
    // single characters and kana-only words.
    val kanji: String? = null,
    // How often that kanji form is seen (colored tag); null when no kanji.
    val kanjiUsage: KanjiUsage? = null,
    // Other kanji sharing this reading (homophones); empty for most words.
    val otherKanjiForms: List<KanjiForm> = emptyList(),
)

/**
 * Reading-track flashcard study state: a flip through the scoped deck/words.
 * Answers (a multiple-choice tap or typed romaji) are checked on the card but
 * NOT recorded — pure study, so it does not feed the reading quiz percentages.
 * Transient (like [QuizState]); not carried across rebuilds.
 */
data class ReadingFlashcardState(
    val cards: List<ReadingCard>,
    val index: Int = 0,
    val revealed: Boolean = false,
    // Monotonic counter bumped on every advance. The screen keys its per-card
    // answer state on THIS, not [index]: a 1-card deck's index wraps 0→0 on
    // Next, so an index-keyed remember would never reset and the card would
    // re-reveal forever off its stale answer. The serial always changes.
    val serial: Int = 0,
    // Launched from a saved set (vs a single browse item): closing should
    // reopen the Library on the Sets tab rather than the browse page, mirroring
    // the quiz-from-set round-trip (see closeReadingFlashcards / closeQuiz).
    val fromSet: Boolean = false,
    val options: AnswerPools = AnswerPools(),
    // Correct-answer streak + the encouragement line for the latest answer (null
    // before the first answer). Study is not recorded, but a good run is still
    // rewarded. See [StreakEncouragement].
    val streak: Int = 0,
    val streakMessage: String? = null,
) {
    val current: ReadingCard? get() = cards.getOrNull(index)
}

/**
 * One item a quiz walks through: either a single character or a whole word.
 * The RUNNING screen only reads the interface ([prompt] shown from memory,
 * [answer] revealed on Submit, [glyphs] laid out on the canvas), so it renders
 * both uniformly; the ViewModel branches on the concrete type only to pick the
 * scoring path (single-character vs per-kana word scoring). [key] identifies
 * the item in [QuizState.results].
 */
sealed interface QuizItem {
    val key: String
    val prompt: String
    val answer: String
    val glyphs: List<String>
    val subtitle: String?

    /** The word's kanji spelling, if any — informative-only (never a char). */
    val kanji: String?

    /** How often the [kanji] form is seen (colored tag); null when no kanji. */
    val kanjiUsage: KanjiUsage?

    /** Other kanji sharing this reading (homophones); empty for most words. */
    val otherKanjiForms: List<KanjiForm>
}

data class CharQuizItem(val character: HiraganaCharacter) : QuizItem {
    override val key: String get() = character.id
    override val prompt: String get() = character.romaji
    override val answer: String get() = character.character
    override val glyphs: List<String> get() = listOf(character.character)
    override val subtitle: String? get() = null
    override val kanji: String? get() = null
    override val kanjiUsage: KanjiUsage? get() = null
    override val otherKanjiForms: List<KanjiForm> get() = emptyList()
}

data class WordQuizItem(
    val word: VocabularyWord,
    override val prompt: String,
) : QuizItem {
    override val key: String get() = word.kana
    override val answer: String get() = word.kana
    override val glyphs: List<String> get() = KanaUnits.split(word.kana)
    override val subtitle: String get() = word.meaning
    override val kanji: String? get() = word.kanji
    override val kanjiUsage: KanjiUsage? get() = word.kanjiUsage
    override val otherKanjiForms: List<KanjiForm> get() = word.otherKanjiForms
}

data class QuizState(
    val elapsedTime: () -> Long = android.os.SystemClock::elapsedRealtime,
    val runId: Long = 0L,
    val pending: Map<String, Long> = emptyMap(),
    val incomplete: Set<String> = emptySet(),
    val options: AnswerPools = AnswerPools(),
    val stage: QuizStage = QuizStage.SETUP,
    val requestedCount: Int = 5,
    val showGrid: Boolean = true,
    val items: List<QuizItem> = emptyList(),
    val index: Int = 0,
    val revealed: Boolean = false,
    // Two-step per item: false = writing (ghost off, no feedback, button
    // "Submit"); true = the item has been submitted and is being reviewed
    // (ghost revealed, feedback shown, button "Next"). Reset on advance/back.
    val submitted: Boolean = false,
    val results: Map<String, Int> = emptyMap(),
    // Item keys the learner actually wrote+submitted, regardless of whether a
    // score was produced — distinguishes a written-but-unscored item (e.g.
    // ScoringMode.OFF, so no headline lands in [results]) from a genuine skip.
    val submittedKeys: Set<String> = emptySet(),
    // Which source the quiz draws from: null = the active-script character
    // scope (the original behaviour); otherwise a saved practice set's id.
    val selectedSetId: Long? = null,
    // Reading-quiz configuration (ignored by writing quizzes). READING shows the
    // printed glyph and asks for the reading; answered by multiple choice or by
    // typing romaji; words optionally also test the English meaning.
    val kind: QuizKind = QuizKind.WRITING,
    val readingAnswerStyle: ReadingAnswerStyle = ReadingAnswerStyle.CHOICE,
    // Which way round the reading quiz asks: see [ReadingDirection]. The default
    // is the original kana-to-reading direction, so an unchanged setup card runs
    // exactly the quiz it always did.
    val readingDirection: ReadingDirection = ReadingDirection.KANA_TO_ROMAJI,
    val readingTestMeaning: Boolean = false,
    // Whether the pre-answer "Hint" (mnemonic) button is offered DURING an item
    // (reading OR writing quiz) — a per-quiz setup choice, so a learner can test
    // cold. The post-answer reveal's mnemonic chip is independent of this
    // (always shown when memory hints are on). Default true keeps prior behaviour.
    val showHints: Boolean = true,
    // Writing-quiz setup: after Submit, play the answer's stroke-order ANIMATION
    // in the header corner (the same demo free practice uses). Default on; a
    // learner who finds it distracting can turn it off. Ignored by the reading
    // quiz (which has no canvas).
    val showStrokeDemo: Boolean = true,
    // Reading-quiz correct-answer streak + the encouragement line for the latest
    // answer (null before the first answer). See [StreakEncouragement].
    val streak: Int = 0,
    val streakMessage: String? = null,
    // Optional total stopwatch (a per-run setup toggle, both quiz kinds).
    // [startedAtMillis] is captured (from the injected clock) when the quiz
    // enters RUNNING; [elapsedMillis] is frozen when it reaches SUMMARY (the
    // total the summary shows). Both null when the timer is off.
    val timerEnabled: Boolean = false,
    val startedAtMillis: Long? = null,
    val elapsedMillis: Long? = null,
) {
    val current: QuizItem? get() = items.getOrNull(index)

    fun needsRetake(key: String, threshold: Int) =
        key in incomplete || (results[key]?.let { it < threshold } == true)

    fun begin(items: List<QuizItem>, pools: AnswerPools = options) = copy(
        stage = QuizStage.RUNNING, runId = runId + 1, items = items, options = pools,
        index = 0, revealed = false, submitted = false, results = emptyMap(),
        submittedKeys = emptySet(), pending = emptyMap(), incomplete = emptySet(),
        startedAtMillis = if (timerEnabled) elapsedTime() else null, elapsedMillis = null,
        streak = 0, streakMessage = null,
    )

    val isLast: Boolean get() = index >= items.size - 1
}

/** Preserve the actual reading for typed answers and add cues only to recall prompts. */
val QuizItem.recallPrompt: String
    get() = when (answer) {
        "ヰ", "ヱ" -> "$prompt · historical kana"
        "ヲ", "ヂ", "ヅ" -> "$prompt · single kana"
        "ウォ", "ディ", "ドゥ", "ウィ", "ウェ" -> "$prompt · combination"
        else -> SpecialKana.readingLabel(answer) ?: prompt
    }

data class AnswerPools(
    val glyphs: List<String> = emptyList(),
    val readings: List<String> = emptyList(),
    val meanings: List<String> = emptyList(),
)

// Keep the source intact across sampling and retakes. Fall back only for a
// question with no distinct distractor, within the same script and item type.
internal fun PracticeUiState.answerPools(
    glyphs: List<String>, readings: List<String>, meanings: List<String>,
): AnswerPools {
    fun options(values: List<String>, fallback: () -> List<String>): List<String> {
        val unique = values.distinct()
        return if (unique.size == 1) (unique + fallback()).distinct() else unique
    }
    val words by lazy { activeScriptWords }
    val kana by lazy { activeScriptCharacters }
    return AnswerPools(
        options(glyphs) {
            if (meanings.isEmpty()) kana.map { it.character } else words.map { it.kana }
        },
        options(readings) {
            if (meanings.isEmpty()) kana.map { SpecialKana.readingLabel(it.character) ?: it.romaji }
            else words.map { pronunciationOf(it) }
        },
        options(meanings) { words.map { it.meaning } },
    )
}

internal fun PracticeUiState.flashcards(cards: List<ReadingCard>, start: Int = 0, fromSet: Boolean = false) =
    ReadingFlashcardState(
        cards, start, fromSet = fromSet,
        options = answerPools(
            emptyList(), cards.map { SpecialKana.readingLabel(it.glyph) ?: it.romaji },
            cards.mapNotNull { it.meaning },
        ),
    )
