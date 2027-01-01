package com.hive.hiragana.presentation.viewmodels

import com.hive.hiragana.domain.matching.MatchBoard
import com.hive.hiragana.domain.matching.MatchEvent
import com.hive.hiragana.domain.matching.MatchPair
import com.hive.hiragana.domain.matching.MatchSide
import com.hive.hiragana.domain.model.BestResult
import com.hive.hiragana.domain.model.BestSetup
import com.hive.hiragana.domain.model.BestSource
import com.hive.hiragana.domain.model.FinishedRun
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.KanaUnits
import com.hive.hiragana.domain.model.KanjiForm
import com.hive.hiragana.domain.model.KanjiUsage
import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.domain.model.SpecialKana
import com.hive.hiragana.domain.model.StreakEncouragement
import com.hive.hiragana.domain.model.VocabularyWord
import kotlin.random.Random

/** Stage of the library-launched "Quiz me!" overlay. */
enum class QuizStage { SETUP, RUNNING, SUMMARY }

/** Which track a quiz belongs to — Writing (handwriting) or Reading (recall). */
enum class QuizKind { WRITING, READING }

/** How the learner answers a READING quiz or flashcards: item by item, or pairs on a [MatchBoard]. */
enum class ReadingAnswerStyle { CHOICE, TYPE, MATCH }

/**
 * The clock a quiz runs against, picked on the setup card. [STOPWATCH] counts
 * up and only reports the total; [COUNTDOWN] ends the quiz at zero.
 */
enum class QuizTimerMode { OFF, STOPWATCH, COUNTDOWN }

/** Shortest and longest countdown, in seconds. */
internal const val MIN_TIME_LIMIT = 15
internal const val MAX_TIME_LIMIT = 60 * 60

/** How much time is left when the countdown turns red and warns the learner. */
internal const val LAST_SECONDS_MILLIS = 10_000L

/** −/+ move by [TIME_STEP] up to here and by a whole minute above it. */
private const val FINE_STEP_LIMIT = 5 * 60
private const val TIME_STEP = 15

/** The next time limit after one tap on − or +, kept inside the allowed range. */
internal fun stepTimeLimit(seconds: Int, up: Boolean): Int {
    val next = when {
        up && seconds < FINE_STEP_LIMIT -> seconds + TIME_STEP
        up -> seconds + 60
        seconds <= FINE_STEP_LIMIT -> seconds - TIME_STEP
        // A minute less, but never past the point where the steps get finer.
        else -> maxOf(seconds - 60, FINE_STEP_LIMIT)
    }
    return next.coerceIn(MIN_TIME_LIMIT, MAX_TIME_LIMIT)
}

/** The suggested countdown: [items] times [secondsPerItem], rounded up to 15 seconds. */
internal fun suggestedTimeLimit(items: Int, secondsPerItem: Int): Int {
    val steps = (items * secondsPerItem + TIME_STEP - 1) / TIME_STEP
    return (steps * TIME_STEP).coerceIn(MIN_TIME_LIMIT, MAX_TIME_LIMIT)
}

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

/**
 * One reading flashcard: the printed glyph/word on the front, reading + meaning
 * on the back. It is a [QuizItem] so practice can share the matching board.
 */
data class ReadingCard(
    val glyph: String,
    val romaji: String,
    val meaning: String?,
    // The word's kanji spelling, for informative-only reveal; null for
    // single characters and kana-only words.
    override val kanji: String? = null,
    // How often that kanji form is seen (colored tag); null when no kanji.
    override val kanjiUsage: KanjiUsage? = null,
    // Other kanji sharing this reading (homophones); empty for most words.
    override val otherKanjiForms: List<KanjiForm> = emptyList(),
) : QuizItem {
    override val key: String get() = glyph
    override val prompt: String get() = romaji
    override val answer: String get() = glyph
    override val glyphs: List<String> get() = KanaUnits.split(glyph)
    override val subtitle: String? get() = meaning
}

/**
 * Reading-track flashcard study state: a flip through the scoped deck/words.
 * Answers (a tapped option, typed romaji or a matched pair) are checked but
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
    val answerStyle: ReadingAnswerStyle = ReadingAnswerStyle.CHOICE,
    // The board, with one MatchQuiz per pass through the deck. Set exactly
    // while [answerStyle] is MATCH, which has no current card.
    val match: MatchQuiz? = null,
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
    // printed glyph and asks for the reading; answered by multiple choice, by
    // typing romaji or by matching; words optionally also test the English meaning.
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
    // The clock (a per-run setup choice, both quiz kinds). Every time below
    // comes from the injected [elapsedTime].
    val timerMode: QuizTimerMode = QuizTimerMode.OFF,
    // Stopwatch, and a Match quiz without a timer, which is measured unseen:
    // [startedAtMillis] is when the quiz entered RUNNING and [elapsedMillis] is
    // null while it runs and frozen once it stops. Null in other modes.
    val startedAtMillis: Long? = null,
    val elapsedMillis: Long? = null,
    // Countdown: the time the learner set, or null to follow the suggestion.
    val userTimeLimitSeconds: Int? = null,
    // The source holds words, so "Also test meaning" applies.
    val wordSource: Boolean = false,
    // The time left as of [countdownSince], or right now while that is null:
    // on hold ([countdownPaused], see setEditingMnemonic) or stopped for good.
    val remainingMillis: Long? = null,
    val countdownSince: Long? = null,
    val countdownPaused: Boolean = false,
    // The final stretch ([LAST_SECONDS_MILLIS]) has begun. Set by the ViewModel,
    // because the screen's own copy of this state goes stale in the background.
    val lastSeconds: Boolean = false,
    // The countdown reached zero, which is what opened the summary.
    val timedOut: Boolean = false,
    // Items the learner chose to pass over. After a timeout this tells
    // "Skipped" from "Not reached".
    val skippedKeys: Set<String> = emptySet(),
    // The board of a running or finished Match quiz, which has no current
    // item; null for every other quiz.
    val match: MatchQuiz? = null,
    // A Today's 10 quiz: it skips the setup card, and "Quiz again" picks a new mix.
    val todaysTen: Boolean = false,
    // What the Today's 10 runs of this overlay asked so far, by answer. It
    // counts as practiced today, also if nothing was saved about it.
    val askedToday: Set<String> = emptySet(),
    // This run re-asks items of the one before it.
    val retake: Boolean = false,
    // Some answer in this run was wrong, also one that was corrected later.
    val everWrong: Boolean = false,
    // The setup this run was started with, which its best time is stored under.
    val bestSetup: BestSetup? = null,
    // How a run that counts compares to the best before it, once that is saved.
    val bestResult: BestResult? = null,
) {
    val current: QuizItem? get() = items.getOrNull(index)

    internal val isMatch get() = kind == QuizKind.READING && readingAnswerStyle == ReadingAnswerStyle.MATCH

    /** Whether a run with this setup is measured, so that it can set a best time. */
    val isTimedReading: Boolean
        get() = kind == QuizKind.READING && (timerMode != QuizTimerMode.OFF || isMatch)

    /** How long the finished run took; null if nobody measured it. */
    private val runMillis: Long?
        get() = if (timerMode == QuizTimerMode.COUNTDOWN) timeLeftMillis()?.let { timeLimitSeconds * 1000L - it }
        else elapsedMillis

    /** The time this run may set as a best, or null if it doesn't count (see [FinishedRun]). */
    val countingMillis: Long?
        get() = if (stage != QuizStage.SUMMARY || !isTimedReading) null else FinishedRun(
            millis = runMillis, items = items.size, right = items.count { results[it.key] == 100 },
            everWrong = everWrong, timedOut = timedOut, retake = retake, todaysTen = todaysTen,
        ).countingMillis

    private val secondsPerItem: Int
        get() = if (kind == QuizKind.WRITING) {
            20
        } else {
            val answer = when (readingAnswerStyle) {
                ReadingAnswerStyle.CHOICE, ReadingAnswerStyle.MATCH -> 5
                ReadingAnswerStyle.TYPE -> 8
            }
            answer + if (wordSource && readingTestMeaning) 5 else 0
        }

    /** The countdown's length: the learner's own time, else the suggestion for this many items. */
    val timeLimitSeconds: Int
        get() = userTimeLimitSeconds ?: suggestedTimeLimit(
            items = if (stage == QuizStage.SETUP) requestedCount else items.size,
            secondsPerItem = secondsPerItem,
        )

    /** Countdown time left now, never below zero; null without a countdown. */
    fun timeLeftMillis(): Long? = remainingMillis?.let { left ->
        (left - (countdownSince?.let { elapsedTime() - it } ?: 0L)).coerceAtLeast(0L)
    }

    /** The countdown is running and has reached zero. */
    fun isTimeUp() = stage == QuizStage.RUNNING && countdownSince != null && timeLeftMillis() == 0L

    fun startCountdown() =
        if (remainingMillis == null) this
        else copy(countdownSince = elapsedTime(), countdownPaused = false)

    fun stopCountdown(paused: Boolean = false) =
        if (countdownSince == null) this
        else copy(remainingMillis = timeLeftMillis(), countdownSince = null, countdownPaused = paused)

    /** Every item is answered, so there is nothing left to race against. */
    val allAnswered: Boolean get() = items.all { it.key in submittedKeys }

    private fun stopStopwatch() =
        if (elapsedMillis != null) this else copy(elapsedMillis = startedAtMillis?.let { elapsedTime() - it })

    private val isClockRunning: Boolean
        get() = countdownSince != null || (startedAtMillis != null && elapsedMillis == null)

    /** Stops whichever clock there is. A stopped one keeps its time. */
    fun stopClock() = stopCountdown().stopStopwatch()

    /**
     * Stops the clock once the last item is answered, so reading its answer
     * costs no time. A writing quiz's stopwatch runs until the summary.
     */
    fun stopClockIfDone() = when {
        !isLast && !allAnswered -> this
        kind == QuizKind.READING -> stopClock()
        else -> stopCountdown()
    }

    /** Going back: a clock the last answer stopped goes on while anything is unanswered. */
    fun resumeClock() = when {
        isClockRunning || allAnswered -> this
        timerMode == QuizTimerMode.COUNTDOWN -> startCountdown()
        elapsedMillis != null -> copy(startedAtMillis = elapsedTime() - elapsedMillis, elapsedMillis = null)
        else -> this
    }

    /** The countdown ran out before the learner answered or skipped this item. */
    fun notReached(key: String) = timedOut && key !in submittedKeys && key !in skippedKeys

    fun needsRetake(key: String, threshold: Int) =
        key in incomplete || (results[key]?.let { it < threshold } == true)

    /** [runId] must be new for every run, so nothing left over from an old one can touch it. */
    fun begin(
        runId: Long,
        items: List<QuizItem>,
        pools: AnswerPools = options,
        bestSetup: BestSetup? = null,
        retake: Boolean = false,
    ): QuizState {
        val run = copy(
            stage = QuizStage.RUNNING, runId = runId, items = items, options = pools,
            index = 0, revealed = false, submitted = false, results = emptyMap(),
            submittedKeys = emptySet(), skippedKeys = emptySet(),
            pending = emptyMap(), incomplete = emptySet(),
            startedAtMillis = elapsedTime().takeIf {
                timerMode == QuizTimerMode.STOPWATCH || (timerMode == QuizTimerMode.OFF && isMatch)
            },
            elapsedMillis = null, remainingMillis = null, countdownSince = null,
            countdownPaused = false, lastSeconds = false, timedOut = false,
            streak = 0, streakMessage = null, match = null,
            retake = retake, everWrong = false, bestSetup = bestSetup, bestResult = null,
            askedToday = if (todaysTen) askedToday + items.map { it.answer } else askedToday,
        ).withMatchBoard()
        if (timerMode != QuizTimerMode.COUNTDOWN) return run
        return run.copy(remainingMillis = run.timeLimitSeconds * 1000L).startCountdown()
    }

    val isLast: Boolean get() = index >= items.size - 1
}

// --- Match: the two-column board, shared by the reading quiz and flashcard practice.

/** With meanings, words are matched in groups of up to this many. */
private const val MATCH_GROUP_MAX = 10

/** One round on the board: [items] go with their readings, or with their English [meaning]s. */
data class MatchRound(val items: List<QuizItem>, val meaning: Boolean)

/** What the latest try says above the board. [kana] is what a right pair spells, null after a wrong one. */
data class MatchFeedback(val text: String, val kana: String? = null)

/** The [rounds] of a Match quiz, or of one pass in practice, and the [board] of the current one. */
data class MatchQuiz(
    val runId: Long,
    val rounds: List<MatchRound>,
    val board: MatchBoard,
    val roundIndex: Int = 0,
    /** Null until the first try of a round; the screen then says what to do. */
    val feedback: MatchFeedback? = null,
    /** When the first slot since the last refill came free. */
    val freeSince: Long? = null,
) {
    val round: MatchRound get() = rounds[roundIndex]
    val isLastRound: Boolean get() = roundIndex == rounds.lastIndex

    internal fun clearWrong(event: MatchEvent.Wrong) = copy(board = board.clearWrong(event))

    // A word with a meaning counts as two pairs.
    val matchedPairs: Int get() = rounds.take(roundIndex).sumOf { it.items.size } + board.matchedCount
    val totalPairs: Int get() = rounds.sumOf { it.items.size }
}

/**
 * Without meanings one round holds every item. With them, groups of nearly
 * equal size are matched to their readings first and then to their meanings.
 */
internal fun matchRounds(items: List<QuizItem>, withMeanings: Boolean): List<MatchRound> {
    if (!withMeanings) return listOf(MatchRound(items, meaning = false))
    val groups = (items.size + MATCH_GROUP_MAX - 1) / MATCH_GROUP_MAX
    fun start(group: Int) = (group * items.size + groups - 1) / groups
    return (0 until groups).flatMap { group ->
        val words = items.subList(start(group), start(group + 1))
        listOf(MatchRound(words, meaning = false), MatchRound(words, meaning = true))
    }
}

/** A board for the round at [roundIndex]. [runId] must be new, so nothing waiting for an older board touches it. */
private fun startMatch(
    runId: Long,
    rounds: List<MatchRound>,
    pools: AnswerPools,
    reverse: Boolean,
    roundIndex: Int = 0,
) = MatchQuiz(runId, rounds, matchBoard(rounds[roundIndex], pools, reverse), roundIndex)

/** The kana stand on the left, or with [reverse] the readings, also in the meaning round. */
private fun matchBoard(round: MatchRound, pools: AnswerPools, reverse: Boolean): MatchBoard {
    val pairs = round.items.map { item ->
        val (prompt, answer) =
            if (reverse) item.recallPrompt to item.answer else item.answer to item.recallPrompt
        MatchPair(item.key, prompt, if (round.meaning) item.subtitle.orEmpty() else answer)
    }
    // The pools hold plain readings, so "wi" could stand next to "wi · combination".
    val ownReadings = round.items.flatMapTo(mutableSetOf()) { listOf(it.prompt, it.recallPrompt) }
    val pool = when {
        round.meaning -> pools.meanings
        reverse -> pools.glyphs
        else -> pools.readings
    }
    return MatchBoard.create(pairs, pool.filter { it !in ownReadings }, Random.Default)
}

private data class MatchTap(val match: MatchQuiz, val streak: Int, val event: MatchEvent)

/** One tap on the board, with the line above it and the new [streak]. Scoring is up to the caller. */
private fun MatchQuiz.tap(side: MatchSide, slot: Int, streak: Int, now: Long): MatchTap {
    val (board, event) = board.tap(side, slot)
    val tapped = copy(board = board)
    return when (event) {
        is MatchEvent.Wrong ->
            MatchTap(tapped.copy(feedback = MatchFeedback("Not a match, try again")), streak = 0, event)
        is MatchEvent.Matched -> {
            val clean = if (event.missedBefore) streak else streak + 1
            val text = if (event.missedBefore) "Matched!"
            else StreakEncouragement.messageFor(clean, correct = true, previous = feedback?.text)
            val kana = round.items.first { it.key == event.key }.answer
            MatchTap(
                tapped.copy(feedback = MatchFeedback(text, kana), freeSince = freeSince ?: now),
                clean,
                event,
            )
        }
        else -> MatchTap(tapped, streak, event)
    }
}

/** What follows the latest matches: new tiles or the next round, or null after the last one. */
private fun MatchQuiz.next(pools: AnswerPools, reverse: Boolean): MatchQuiz? = when {
    !board.isFinished -> copy(board = board.refill(Random.Default), freeSince = null)
    isLastRound -> null
    else -> startMatch(runId, rounds, pools, reverse, roundIndex + 1)
}

private fun QuizState.withMatchBoard(): QuizState {
    if (!isMatch) return this
    val rounds = matchRounds(items, withMeanings = readingTestMeaning && items.all { it.subtitle != null })
    return copy(match = startMatch(runId, rounds, options, matchReverse))
}

private val QuizState.matchReverse get() = readingDirection == ReadingDirection.ROMAJI_TO_KANA

/**
 * One tap on the matching board, or null without one. An item is wrong from
 * its first miss on, and right once all its pairs were matched without one, so
 * its first entry in [QuizState.results] is final. The last pair stops the clock.
 */
internal fun QuizState.tapMatch(side: MatchSide, slot: Int): Pair<QuizState, MatchEvent>? {
    val (match, streak, event) = (match ?: return null).tap(side, slot, streak, elapsedTime())
    val tapped = copy(match = match, streak = streak)
    val scored = when (event) {
        is MatchEvent.Wrong -> tapped.copy(
            results = results + (event.key to 0),
            submittedKeys = submittedKeys + event.key,
            everWrong = true,
        )
        is MatchEvent.Matched -> {
            // With meanings, a word is only done in its second round.
            val done = (match.round.meaning || match.rounds.size == 1) && event.key !in results
            val matched = tapped.copy(
                results = if (done) results + (event.key to 100) else results,
                submittedKeys = if (done) submittedKeys + event.key else submittedKeys,
            )
            if (!match.board.isFinished || !match.isLastRound) matched
            else matched.stopClock()
        }
        else -> tapped
    }
    return scored to event
}

/** What follows the latest matches; after the last round that is the summary. */
internal fun QuizState.continueMatch(): QuizState {
    val next = (match ?: return this).next(options, matchReverse)
    return if (next != null) copy(match = next) else copy(stage = QuizStage.SUMMARY)
}

// --- Match in flashcard practice: endless passes through the deck, never scored.

/**
 * Puts up a board for one pass over [order]. It starts with the group that
 * holds the card [from]; the groups before it count as matched already.
 */
private fun ReadingFlashcardState.matchPass(
    runId: Long,
    order: List<QuizItem>,
    testMeaning: Boolean,
    from: String = order.first().key,
): ReadingFlashcardState {
    val groups = matchRounds(order, withMeanings = true)
    val group = groups.indexOfFirst { round -> round.items.any { it.key == from } }
    if (testMeaning && order.all { it.subtitle != null }) {
        return copy(match = startMatch(runId, groups, options, reverse = false, group))
    }
    // Without meanings the rest of the pass is one round, however long.
    val done = groups.take(group).filterNot { it.meaning }.flatMap { it.items }
    val rounds = listOf(done, order.drop(done.size)).filter { it.isNotEmpty() }
        .map { MatchRound(it, meaning = false) }
    return copy(match = startMatch(runId, rounds, options, reverse = false, rounds.lastIndex))
}

/** All the cards of this pass, in its order. */
private val MatchQuiz.pass: List<QuizItem> get() = rounds.filterNot { it.meaning }.flatMap { it.items }

/** The first card of the pass that is not fully matched; null when the pass is done. */
private fun MatchQuiz.firstOpenKey(): String? {
    // Every card of the group still has its meaning to go.
    if (!round.meaning && rounds.getOrNull(roundIndex + 1)?.meaning == true) return round.items.first().key
    val open = round.items.firstOrNull { board.isOpen(it.key) }
    return (open ?: rounds.getOrNull(roundIndex + 1)?.items?.first())?.key
}

/**
 * Changes how the cards are answered. Match starts a pass at the current card;
 * leaving it goes to the first card not fully matched. Both need a new
 * [ReadingFlashcardState.serial], so no old answer shows up on a card.
 */
internal fun ReadingFlashcardState.withAnswerStyle(
    style: ReadingAnswerStyle,
    runId: Long,
    testMeaning: Boolean,
): ReadingFlashcardState {
    val match = match
    return when {
        style == answerStyle -> this
        style == ReadingAnswerStyle.MATCH ->
            copy(answerStyle = style, revealed = false, serial = serial + 1)
                .matchPass(runId, cards.drop(index) + cards.take(index), testMeaning)
        match == null -> copy(answerStyle = style)
        else -> {
            val key = match.firstOpenKey() ?: match.pass.first().key
            copy(
                answerStyle = style,
                match = null,
                index = cards.indexOfFirst { it.key == key },
                serial = serial + 1,
            )
        }
    }
}

/** "Test meaning" changed: the current group starts over, and the groups before it stay matched. */
internal fun ReadingFlashcardState.restartMatchGroup(runId: Long, testMeaning: Boolean): ReadingFlashcardState {
    val match = match ?: return this
    val open = match.firstOpenKey() ?: return matchPass(runId, cards.shuffled(), testMeaning)
    return matchPass(runId, match.pass, testMeaning, from = open)
}

internal fun ReadingFlashcardState.tapMatch(
    side: MatchSide,
    slot: Int,
    now: Long,
): Pair<ReadingFlashcardState, MatchEvent>? {
    val (match, streak, event) = (match ?: return null).tap(side, slot, streak, now)
    return copy(match = match, streak = streak) to event
}

/** What follows the latest matches; after the last round that is a new, shuffled pass. */
internal fun ReadingFlashcardState.continueMatch(runId: Long, testMeaning: Boolean): ReadingFlashcardState {
    val next = (match ?: return this).next(options, reverse = false)
    return if (next != null) copy(match = next) else matchPass(runId, cards.shuffled(), testMeaning)
}

/** Preserve the actual reading for typed answers and add cues only to recall prompts. */
val QuizItem.recallPrompt: String
    get() = when (answer) {
        "ヰ", "ヱ" -> "$prompt · historical kana"
        "ヲ", "ヂ", "ヅ" -> "$prompt · single kana"
        "ウォ", "ディ", "ドゥ", "ウィ", "ウェ" -> "$prompt · combination"
        else -> SpecialKana.readingLabel(answer) ?: prompt
    }

/** The setup a best time of [quiz] belongs to, for a run over [items] items. */
internal fun PracticeUiState.bestSetupOf(quiz: QuizState, items: Int = quiz.requestedCount): BestSetup {
    val set = practiceSet(quiz.selectedSetId)
    return BestSetup(
        words = set?.type == PracticeSetType.WORDS,
        answer = quiz.readingAnswerStyle.name.lowercase(),
        reverse = quiz.readingDirection == ReadingDirection.ROMAJI_TO_KANA,
        testMeaning = quiz.readingTestMeaning,
        script = set?.script ?: activeScript,
        items = items,
        source = if (set != null) BestSource.SavedSet(set.id, set.members)
        else BestSource.Scope(includeDiacritics, includeYoon, includeExtended),
    )
}

/**
 * The best time to show beside [quiz]: on the setup card the one of exactly
 * that setup, and on the summary the one of the setup the run began with.
 */
internal fun PracticeUiState.bestTimeFor(quiz: QuizState): Long? {
    if (!quiz.isTimedReading || quiz.stage == QuizStage.RUNNING) return null
    val setup = if (quiz.stage == QuizStage.SETUP) bestSetupOf(quiz) else quiz.bestSetup
    return setup?.let { personalBests[it.key] }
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
