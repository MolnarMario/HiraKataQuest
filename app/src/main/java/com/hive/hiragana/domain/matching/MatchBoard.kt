package com.hive.hiragana.domain.matching

import kotlin.random.Random

/** One thing to match: [left] is the prompt and [right] its answer. [key] is unique in a round. */
data class MatchPair(val key: String, val left: String, val right: String)

enum class MatchSide { LEFT, RIGHT }

enum class MatchTileState { EMPTY, NORMAL, SELECTED, MATCHED, WRONG }

/**
 * What one slot shows. [id] is new for every tile that arrives, so a view can
 * tell a new tile from one that only changed state.
 */
data class MatchTile(
    val id: Int,
    val text: String,
    val state: MatchTileState,
    // The pair this tile stands for; null for a wrong answer and an empty slot.
    internal val key: String? = null,
) {
    /** Still in play: neither gone, nor matched and about to go. */
    internal val isOpen: Boolean
        get() = state != MatchTileState.EMPTY && state != MatchTileState.MATCHED
}

/** What a tap did. */
sealed interface MatchEvent {
    /** The slot is empty, or its tile is already marked matched or wrong. */
    data object Ignored : MatchEvent
    data object Selected : MatchEvent
    data object Cleared : MatchEvent

    /** [key] is the item of the left tile; [missedBefore] if it had a wrong try this round. */
    data class Matched(val key: String, val missedBefore: Boolean) : MatchEvent

    /** [key] is the item of the LEFT tile. Pass this event to [MatchBoard.clearWrong] later. */
    data class Wrong(val key: String, val leftSlot: Int, val rightSlot: Int) : MatchEvent
}

data class MatchStep(val board: MatchBoard, val event: MatchEvent)

/**
 * One round of the two-column matching board: up to [MAX_PROMPTS] prompts on
 * the left, and on the right their answers plus an extra one. Immutable, with
 * no clock of its own: the caller decides when to [refill] and [clearWrong].
 *
 * The extra answer belongs to the next prompt in line. A refill therefore
 * brings that prompt in (its answer is already up) together with the answer of
 * the one after it, so two tiles that arrive for one pair never belong together.
 * Once nobody is left in line the extra is a wrong answer.
 *
 * Items whose texts repeat something on the board wait while another item can
 * come first. If only such items are left in line, a wrong answer takes over as
 * the extra and their answers arrive one refill ahead of their prompts, which
 * leaves a left slot empty for a turn.
 *
 * Either copy of a repeated text is accepted. This relies on one side having
 * no repeats, which the kana side never has.
 */
@ConsistentCopyVisibility
data class MatchBoard private constructor(
    val left: List<MatchTile>,
    val right: List<MatchTile>,
    /** Items that had at least one wrong try. */
    val missedKeys: Set<String>,
    // Every pair not matched yet, on the board or in line.
    private val open: Map<String, MatchPair>,
    // Keys whose prompt is not on the board yet, in order.
    private val waiting: List<String>,
    // In the order they were matched.
    private val finished: List<MatchPair>,
    // Answers from outside the round, in the order to use them.
    private val wrongAnswers: List<String>,
    private val avoid: Set<String>,
    private val nextId: Int,
) {
    val matchedCount: Int get() = finished.size
    val isFinished: Boolean get() = open.isEmpty()

    fun tiles(side: MatchSide): List<MatchTile> = if (side == MatchSide.LEFT) left else right

    fun tap(side: MatchSide, slot: Int): MatchStep {
        val tile = tiles(side).getOrNull(slot)
        if (tile?.state == MatchTileState.SELECTED) {
            return MatchStep(withState(side, slot, MatchTileState.NORMAL), MatchEvent.Cleared)
        }
        if (tile?.state != MatchTileState.NORMAL) return MatchStep(this, MatchEvent.Ignored)

        val other = if (side == MatchSide.LEFT) MatchSide.RIGHT else MatchSide.LEFT
        val otherSlot = tiles(other).indexOfFirst { it.state == MatchTileState.SELECTED }
        if (otherSlot >= 0) {
            return if (side == MatchSide.LEFT) tryPair(slot, otherSlot) else tryPair(otherSlot, slot)
        }
        val previous = tiles(side).indexOfFirst { it.state == MatchTileState.SELECTED }
        val cleared = if (previous >= 0) withState(side, previous, MatchTileState.NORMAL) else this
        return MatchStep(cleared.withState(side, slot, MatchTileState.SELECTED), MatchEvent.Selected)
    }

    private fun tryPair(leftSlot: Int, rightSlot: Int): MatchStep {
        val prompt = open.getValue(left[leftSlot].key!!)
        val owner = right[rightSlot].key?.let(open::getValue)
        if (owner == null || (prompt.right != owner.right && prompt.left != owner.left)) {
            val board = withState(MatchSide.LEFT, leftSlot, MatchTileState.WRONG)
                .withState(MatchSide.RIGHT, rightSlot, MatchTileState.WRONG)
                .copy(missedKeys = missedKeys + prompt.key)
            return MatchStep(board, MatchEvent.Wrong(prompt.key, leftSlot, rightSlot))
        }
        // With a repeated text the tapped answer may be another item's own. The
        // two trade answers, so that item can still be matched with the one left.
        val stillOpen = open - prompt.key
        val board = copy(
            open = if (owner.key == prompt.key) stillOpen
            else stillOpen + (owner.key to owner.copy(right = prompt.right)),
            finished = finished + prompt.copy(right = owner.right),
            right = right.mapIndexed { slot, tile ->
                when {
                    slot == rightSlot -> tile.copy(key = prompt.key)
                    tile.isOpen && tile.key == prompt.key -> tile.copy(key = owner.key)
                    else -> tile
                }
            },
        ).withState(MatchSide.LEFT, leftSlot, MatchTileState.MATCHED)
            .withState(MatchSide.RIGHT, rightSlot, MatchTileState.MATCHED)
        return MatchStep(board, MatchEvent.Matched(prompt.key, prompt.key in missedKeys))
    }

    /** Takes the red mark off the pair of one wrong try. */
    fun clearWrong(event: MatchEvent.Wrong): MatchBoard {
        fun List<MatchTile>.clear(slot: Int) = mapIndexed { i, tile ->
            if (i == slot && tile.state == MatchTileState.WRONG) tile.copy(state = MatchTileState.NORMAL) else tile
        }
        return copy(left = left.clear(event.leftSlot), right = right.clear(event.rightSlot))
    }

    /**
     * Takes the matched tiles off the board and puts waiting items into the free
     * slots, at random within their column. No other tile moves.
     */
    fun refill(random: Random): MatchBoard {
        val cleared = left.count { it.state == MatchTileState.MATCHED }
        if (cleared == 0) return this

        val keptRight = right.filter { it.isOpen }
        val filling = Filling(
            prompts = left.filter { it.isOpen }.map { open.getValue(it.key!!) },
            answers = keptRight.map { Answer(it.text, it.key) },
        )
        var freeLeft = left.size - filling.prompts.size

        // First the prompts whose answer is already up.
        for (key in waiting.filter { key -> keptRight.any { it.key == key } }.take(freeLeft)) {
            filling.addPrompt(open.getValue(key))
            freeLeft--
        }
        // Several free pairs also take whole new pairs, all but one, so the
        // newcomers are never one pair alone. An empty board has to take one.
        val whole = if (filling.prompts.isEmpty()) maxOf(1, cleared - 1) else cleared - 1
        repeat(minOf(whole, freeLeft, right.size - filling.answers.size)) {
            val pair = filling.nextInLine() ?: return@repeat
            filling.addPrompt(pair)
            filling.addAnswer(pair)
        }
        filling.addExtras(right.size)
        if (filling.prompts.isNotEmpty() && filling.answers.size < right.size && !filling.hasExtra()) {
            filling.addWrongAnswer()
        }

        var id = nextId
        val newLeft = left.fill(filling.newPrompts.map { Answer(it.left, it.key) }, random) { id++ }
        val newRight = right.fill(filling.newAnswers, random) { id++ }
        return copy(left = newLeft, right = newRight, waiting = filling.line.map { it.key }, nextId = id)
    }

    private fun List<MatchTile>.fill(
        newcomers: List<Answer>,
        random: Random,
        newId: () -> Int,
    ): List<MatchTile> {
        val result = map { if (it.isOpen) it else EmptyTile }.toMutableList()
        val free = result.indices.filter { !result[it].isOpen }.shuffled(random)
        newcomers.zip(free) { tile, slot -> result[slot] = tile.toTile(newId()) }
        return result
    }

    private fun withState(side: MatchSide, slot: Int, state: MatchTileState): MatchBoard {
        val changed = tiles(side).mapIndexed { i, tile -> if (i == slot) tile.copy(state = state) else tile }
        return if (side == MatchSide.LEFT) copy(left = changed) else copy(right = changed)
    }

    /** A tile's text and the item it stands for (none for a wrong answer). */
    private data class Answer(val text: String, val key: String?) {
        fun toTile(id: Int) = MatchTile(id, text, MatchTileState.NORMAL, key)
    }

    /** The board's content while tiles are being added, before they get their slots. */
    private inner class Filling(prompts: List<MatchPair>, answers: List<Answer>) {
        val prompts = prompts.toMutableList()
        val answers = answers.toMutableList()
        val line = waiting.map(open::getValue).toMutableList()
        val newPrompts = mutableListOf<MatchPair>()
        val newAnswers = mutableListOf<Answer>()

        fun addPrompt(pair: MatchPair) {
            prompts += pair
            newPrompts += pair
            line -= pair
        }

        fun addAnswer(pair: MatchPair) = add(Answer(pair.right, pair.key))

        private fun add(answer: Answer) {
            answers += answer
            newAnswers += answer
        }

        private fun repeats(pair: MatchPair) = prompts.any { it.left == pair.left || it.right == pair.right }

        private fun unseen() = line.filter { pair -> answers.none { it.key == pair.key } }

        /** The first in line that repeats no text on the board, else simply the first. */
        fun nextInLine(): MatchPair? = unseen().let { line -> line.firstOrNull { !repeats(it) } ?: line.firstOrNull() }

        /** Whether some answer belongs to none of the prompts. */
        fun hasExtra() = answers.any { answer ->
            val owner = answer.key?.let(open::getValue)
            owner == null || !repeats(owner)
        }

        /** Fills the right column up to [size] with the answers of the next in line. */
        fun addExtras(size: Int) {
            while (answers.size < size) {
                val next = nextInLine() ?: return
                if (repeats(next) && !hasExtra() && addWrongAnswer()) continue
                addAnswer(next)
            }
        }

        fun addWrongAnswer(): Boolean {
            val onBoard = answers.map { it.text } + prompts.map { it.left }
            // From outside the round first, else the answer matched longest ago,
            // unless its prompt's text is still to be matched with another answer.
            val reusable = finished.filter { old -> open.values.none { it.left == old.left } }.map { it.right }
            val text = (wrongAnswers + reusable).firstOrNull { text ->
                text !in avoid && text !in onBoard && open.values.none { it.right == text }
            } ?: return false
            add(Answer(text, key = null))
            return true
        }
    }

    companion object {
        const val MAX_PROMPTS = 5
        private const val MIN_ANSWERS = 3
        private val EmptyTile = MatchTile(id = -1, text = "", state = MatchTileState.EMPTY)

        /**
         * A new round over [pairs], in their order. [wrongAnswers] may be the
         * whole source: the round's own answers are left out. [avoid] lists
         * texts that must never be the wrong answer because a learner could
         * argue they fit ("wi" next to "wi · combination").
         *
         * The right column has one slot more than the left and at least
         * [MIN_ANSWERS], or fewer when there are no wrong answers to fill them.
         */
        fun create(
            pairs: List<MatchPair>,
            wrongAnswers: List<String>,
            random: Random,
            avoid: Set<String> = emptySet(),
        ): MatchBoard {
            val open = pairs.associateBy { it.key }
            require(open.size == pairs.size) { "Every pair needs its own key" }
            val ownAnswers = pairs.mapTo(mutableSetOf()) { it.right }
            val empty = MatchBoard(
                left = emptyList(),
                right = emptyList(),
                missedKeys = emptySet(),
                open = open,
                waiting = pairs.map { it.key },
                finished = emptyList(),
                wrongAnswers = wrongAnswers.distinct().filter { it !in ownAnswers }.shuffled(random),
                avoid = avoid,
                nextId = 0,
            )
            if (pairs.isEmpty()) return empty

            val filling = empty.Filling(emptyList(), emptyList())
            repeat(minOf(MAX_PROMPTS, pairs.size)) {
                val pair = filling.nextInLine()!!
                filling.addPrompt(pair)
                filling.addAnswer(pair)
            }
            val size = maxOf(MIN_ANSWERS, filling.prompts.size + 1)
            filling.addExtras(size)
            while (filling.answers.size < size && filling.addWrongAnswer()) Unit

            var id = 0
            return empty.copy(
                left = filling.prompts.shuffled(random).map { Answer(it.left, it.key).toTile(id++) },
                right = filling.answers.shuffled(random).map { it.toTile(id++) },
                waiting = filling.line.map { it.key },
                nextId = id,
            )
        }
    }
}
