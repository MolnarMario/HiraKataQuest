package com.hive.hiragana.domain.matching

import com.hive.hiragana.domain.matching.MatchSide.LEFT
import com.hive.hiragana.domain.matching.MatchSide.RIGHT
import com.hive.hiragana.domain.matching.MatchTileState.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MatchBoardTest {
    private val outside = List(8) { "x$it" }

    private fun pairs(count: Int) = List(count) { MatchPair("k$it", "L$it", "R$it") }

    private fun List<MatchTile>.live() = filter { it.state != EMPTY && it.state != MATCHED }

    private fun newTiles(before: List<MatchTile>, after: List<MatchTile>) =
        after.live().filter { new -> before.none { it.id == new.id } }

    private fun List<MatchPair>.fit(left: String, right: String) = any { it.left == left && it.right == right }

    private fun MatchBoard.slotOf(side: MatchSide, text: String) =
        tiles(side).indexOfFirst { it.text == text && it.state == NORMAL }

    private fun MatchBoard.play(left: String, right: String): MatchStep =
        tap(LEFT, slotOf(LEFT, left)).board.let { it.tap(RIGHT, it.slotOf(RIGHT, right)) }

    private fun MatchBoard.hasExtra(pairs: List<MatchPair>) =
        right.live().any { answer -> left.live().none { pairs.fit(it.text, answer.text) } }

    private fun assertAnswersVisible(board: MatchBoard, pairs: List<MatchPair>) =
        board.left.live().forEach { prompt ->
            assertTrue("No answer for $prompt", board.right.live().any { pairs.fit(prompt.text, it.text) })
        }

    /** Plays a whole round in random order and returns the matched keys. */
    private fun playThrough(
        pairs: List<MatchPair>,
        random: Random,
        wrong: List<String> = outside,
        maxBeforeRefill: Int = 3,
        check: (before: MatchBoard, after: MatchBoard, cleared: Int) -> Unit = { _, _, _ -> },
    ): List<String> {
        var board = MatchBoard.create(pairs, wrong, random)
        val matched = mutableListOf<String>()
        assertAnswersVisible(board, pairs)
        while (!board.isFinished) {
            var cleared = 0
            repeat(random.nextInt(1, maxBeforeRefill + 1)) {
                val prompt = board.left.live().randomOrNull(random) ?: return@repeat
                val answer = board.right.live().first { pairs.fit(prompt.text, it.text) }
                val step = board.play(prompt.text, answer.text)
                matched += (step.event as MatchEvent.Matched).key
                board = step.board
                cleared++
                assertAnswersVisible(board, pairs)
                assertEquals(matched.size, board.matchedCount)
            }
            val before = board
            board = board.refill(random)
            assertAnswersVisible(board, pairs)
            check(before, board, cleared)
        }
        return matched
    }

    @Test
    fun `rounds of every size finish and match each pair once`() {
        for (count in listOf(1, 2, 3, 5, 6, 100)) for (seed in 0 until 60) {
            val pairs = pairs(count)
            val board = MatchBoard.create(pairs, outside, Random(seed))
            assertEquals(minOf(5, count), board.left.size)
            assertEquals(maxOf(3, minOf(5, count) + 1), board.right.size)
            assertTrue(board.hasExtra(pairs))

            val matched = playThrough(pairs, Random(seed)) { _, after, _ ->
                if (!after.isFinished) assertTrue(after.hasExtra(pairs))
            }
            assertEquals(pairs.map { it.key }, matched.sortedBy { it.drop(1).toInt() })
        }
    }

    @Test
    fun `a refill fills the free slots and moves nothing else`() {
        for (seed in 0 until 100) playThrough(pairs(20), Random(seed)) { before, after, cleared ->
            for (side in MatchSide.entries) before.tiles(side).zip(after.tiles(side)) { old, new ->
                if (old.state != MATCHED && old.state != EMPTY) assertEquals(old, new)
            }
            val inLine = 20 - before.matchedCount - before.left.live().size
            assertEquals(minOf(5, before.left.live().size + inLine), after.left.live().size)
            val newLeft = newTiles(before.left, after.left)
            val newRight = newTiles(before.right, after.right)
            if (cleared == 1) assertFalse(newLeft.any { l -> newRight.any { pairs(20).fit(l.text, it.text) } })
        }
    }

    @Test
    fun `two free slots are filled in either order`() {
        fun orders(side: MatchSide) = (0 until 100).map { seed ->
            // One start, many refills.
            var board = MatchBoard.create(pairs(20), outside, Random(1))
            val old = board.tiles(side).map { it.id }
            repeat(2) {
                val prompt = board.left.live().first().text
                board = board.play(prompt, prompt.replace('L', 'R')).board
            }
            board.refill(Random(seed)).tiles(side).filter { it.id !in old }.map { it.text }
        }.toSet()
        for (side in MatchSide.entries) {
            val seen = orders(side)
            assertEquals(2, seen.size)
            assertEquals(seen.first(), seen.last().reversed())
        }
    }

    @Test
    fun `the columns start in unrelated orders`() {
        val same = (0 until 300).count { seed ->
            val board = MatchBoard.create(pairs(5), outside, Random(seed))
            val answers = board.right.map { it.text }.filter { it.startsWith("R") }
            board.left.map { it.text.drop(1) } == answers.map { it.drop(1) }
        }
        // Chance alone lines all five up once in 120 rounds.
        assertTrue("$same of 300", same < 15)
        assertTrue((0 until 50).map { MatchBoard.create(pairs(5), outside, Random(it)).left.first().text }.toSet().size == 5)
    }

    @Test
    fun `taps select, move, clear and are ignored on marked tiles`() {
        val start = MatchBoard.create(pairs(3), outside, Random(0))
        var step = start.tap(RIGHT, 0)
        assertEquals(MatchEvent.Selected, step.event)
        step = step.board.tap(RIGHT, 1)
        assertEquals(MatchEvent.Selected, step.event)
        assertEquals(listOf(NORMAL, SELECTED, NORMAL, NORMAL), step.board.right.map { it.state })
        step = step.board.tap(RIGHT, 1)
        assertEquals(MatchEvent.Cleared, step.event)
        assertEquals(start, step.board)
        assertEquals(MatchEvent.Ignored, start.tap(LEFT, 9).event)

        // The answer can be tapped first.
        val right = start.slotOf(RIGHT, "R1")
        val left = start.slotOf(LEFT, "L1")
        step = start.tap(RIGHT, right).board.tap(LEFT, left)
        assertEquals(MatchEvent.Matched("k1", missedBefore = false), step.event)
        assertEquals(MATCHED, step.board.left[left].state)
        assertEquals(MatchEvent.Ignored, step.board.tap(RIGHT, right).event)
        assertSame(step.board, step.board.tap(LEFT, left).board)
        val refilled = step.board.refill(Random(0))
        assertEquals(EMPTY, refilled.left[left].state)
        assertEquals(MatchEvent.Ignored, refilled.tap(LEFT, left).event)
    }

    @Test
    fun `a wrong pair counts against the left item only`() {
        val start = MatchBoard.create(pairs(5), outside, Random(0))
        val first = start.play("L1", "R2")
        val wrong = first.event as MatchEvent.Wrong
        assertEquals("k1", wrong.key)
        assertEquals(setOf("k1"), first.board.missedKeys)
        assertEquals(MatchEvent.Ignored, first.board.tap(LEFT, wrong.leftSlot).event)
        assertEquals(MatchEvent.Ignored, first.board.tap(RIGHT, wrong.rightSlot).event)

        // A second miss keeps its own mark when the first one is cleared.
        val second = first.board.play("L3", "R4")
        val board = second.board.clearWrong(wrong)
        assertEquals(1, board.left.count { it.state == WRONG })
        assertEquals(1, board.right.count { it.state == WRONG })
        val clean = board.clearWrong(second.event as MatchEvent.Wrong)

        assertEquals(MatchEvent.Matched("k2", missedBefore = false), clean.play("L2", "R2").event)
        assertEquals(MatchEvent.Matched("k1", missedBefore = true), clean.play("L1", "R1").event)
    }

    @Test
    fun `equal answers wait for each other while other items can come first`() {
        val pairs = pairs(12).map { if (it.key == "k1" || it.key == "k3") it.copy(right = "same") else it }
        for (seed in 0 until 100) {
            val random = Random(seed)
            var board = MatchBoard.create(pairs, outside, random)
            // The first of the two goes early, so the other never has to join it.
            var next: String? = "L1"
            while (!board.isFinished) {
                assertTrue(board.right.live().count { it.text == "same" } <= 1)
                assertTrue(board.hasExtra(pairs))
                val prompt = next ?: board.left.live().random(random).text
                next = null
                board = board.play(prompt, pairs.first { it.left == prompt }.right).board.refill(random)
            }
        }
    }

    @Test
    fun `equal texts that meet are accepted either way`() {
        // Equal answers (two words that mean "everyone"), then equal prompts (two kana read "ji").
        val answers = pairs(3).map { if (it.key != "k2") it.copy(right = "same") else it }
        val start = MatchBoard.create(answers, outside, Random(0))
        val slots = start.right.indices.filter { start.right[it].text == "same" }
        for (slot in slots) {
            val step = start.tap(LEFT, start.slotOf(LEFT, "L0")).board.tap(RIGHT, slot)
            assertEquals(MatchEvent.Matched("k0", missedBefore = false), step.event)
            assertEquals(MatchEvent.Matched("k1", missedBefore = false), step.board.play("L1", "same").event)
        }

        val prompts = pairs(3).map { if (it.key != "k2") it.copy(left = "same") else it }
        val board = MatchBoard.create(prompts, outside, Random(0))
        for (first in listOf("R0", "R1")) {
            val step = board.play("same", first)
            assertTrue(step.event is MatchEvent.Matched)
            val last = step.board.refill(Random(0)).play("same", if (first == "R0") "R1" else "R0")
            assertTrue(last.event is MatchEvent.Matched)
            assertNotEquals(step.event, last.event)
        }
    }

    @Test
    fun `rounds full of repeats keep every rule and finish`() {
        for (count in listOf(2, 5, 6, 7, 9, 14)) for (groups in 1..3) for (seed in 0 until 40) {
            val equalAnswers = pairs(count).mapIndexed { i, pair -> pair.copy(right = "R${i % groups}") }
            val equalPrompts = pairs(count).mapIndexed { i, pair -> pair.copy(left = "L${i % groups}") }
            for (pairs in listOf(equalAnswers, equalPrompts)) {
                val matched = playThrough(pairs, Random(seed)) { before, after, cleared ->
                    if (!after.isFinished) assertTrue(after.hasExtra(pairs))
                    val newLeft = newTiles(before.left, after.left)
                    val newRight = newTiles(before.right, after.right)
                    if (cleared == 1 && before.left.live().isNotEmpty()) {
                        assertFalse(newLeft.any { l -> newRight.any { it.key == l.key } })
                    }
                }
                assertEquals(pairs.map { it.key }.toSet(), matched.toSet())
                assertEquals(count, matched.size)
                // Without anything to fall back on it must still finish.
                assertEquals(count, playThrough(pairs, Random(seed), wrong = emptyList()).size)
            }
        }
    }

    @Test
    fun `two words with one meaning never arrive as a pair`() {
        for (count in 6..9) for (seed in 0 until 100) {
            val pairs = pairs(count).map { if (it.key == "k0" || it.key == "k5") it.copy(right = "same") else it }
            playThrough(pairs, Random(seed)) { before, after, cleared ->
                if (!after.isFinished) assertTrue(after.hasExtra(pairs))
                val newLeft = newTiles(before.left, after.left)
                val newRight = newTiles(before.right, after.right)
                if (cleared == 1 && before.left.live().isNotEmpty()) {
                    assertFalse(newLeft.any { l -> newRight.any { pairs.fit(l.text, it.text) } })
                }
            }
        }
    }

    @Test
    fun `a wrong answer never fits anything on the board or in line`() {
        val pairs = pairs(7)
        val wrong = pairs.map { it.right } + "wi" + "x"
        for (seed in 0 until 100) {
            var board = MatchBoard.create(pairs, wrong, Random(seed), avoid = setOf("wi"))
            var sawWrong = false
            while (!board.isFinished) {
                assertEquals(board.right.live().size, board.right.live().map { it.text }.toSet().size)
                assertTrue(board.right.none { it.text == "wi" })
                sawWrong = sawWrong || board.right.any { it.text == "x" }
                val prompt = board.left.live().first().text
                board = board.play(prompt, prompt.replace('L', 'R')).board.refill(Random(seed))
            }
            assertTrue(sawWrong)
        }
    }

    @Test
    fun `without outside answers the longest matched one comes back`() {
        for (seed in 0 until 100) {
            val pairs = pairs(6)
            var board = MatchBoard.create(pairs, emptyList(), Random(seed))
            assertEquals(6, board.right.size)
            board = board.play("L0", "R0").board.play("L1", "R1").board.refill(Random(seed))
            assertTrue(board.hasExtra(pairs))
            assertTrue(board.right.live().any { it.text == "R0" })
            assertTrue(board.right.live().none { it.text == "R1" })
        }
        // Five or fewer start with only their own answers.
        val five = MatchBoard.create(pairs(5), emptyList(), Random(0))
        assertEquals(5, five.right.size)
        assertTrue(five.play("L0", "R0").board.refill(Random(0)).hasExtra(pairs(5)))
        assertEquals(1, MatchBoard.create(pairs(1), emptyList(), Random(0)).right.size)
    }
}
