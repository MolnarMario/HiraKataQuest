package com.hive.hiragana.drawing.replay

import com.hive.hiragana.domain.model.KanaUnits
import com.hive.hiragana.domain.model.StrokeDefinition
import com.hive.hiragana.domain.model.StrokeFrame
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.domain.scoring.GeometryScorer
import com.hive.hiragana.domain.scoring.Pt
import com.hive.hiragana.drawing.stroke.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class WritingReplayTest {

    private val cell = CellRect(40f, 20f, 900f)

    // --- lining up ----------------------------------------------------------

    @Test
    fun `a clean trace lands on the correct strokes without any drift`() {
        for ((glyph, strokes) in deck) {
            val replay = replay(glyph, trace(strokes))
            assertEquals(glyph, strokes.size, replay.strokes.size)
            replay.strokes.forEachIndexed { i, stroke ->
                assertNear(glyph, strokes[i].points.first().let { Pt(it.x, it.y) }, stroke.points.first())
                assertNear(glyph, strokes[i].points.last().let { Pt(it.x, it.y) }, stroke.points.last())
            }
            assertEquals(glyph, "No strokes drifted", replay.announcement)
        }
    }

    @Test
    fun `a small shifted copy is scaled up and moved onto the character`() {
        val strokes = deck.getValue("き")
        val small = trace(strokes) { Pt(it.x * 0.35f + 60f, it.y * 0.35f + 5f) }
        val replay = replay("き", small)
        assertEquals("No strokes drifted", replay.announcement)
        assertNear("き", strokes[0].points[0].let { Pt(it.x, it.y) }, replay.strokes[0].points[0])
        // The slide starts exactly where the learner wrote.
        val place = replay.places.single()!!
        assertEquals(0.35f, place.scale, 0.001f)
        val landed = replay.strokes[2].points.last()
        val written = small[2].last()
        assertEquals((written.x - cell.left) / cell.size * REPLAY_BOX, landed.x * place.scale + place.dx, 0.01f)
        assertEquals((written.y - cell.top) / cell.size * REPLAY_BOX, landed.y * place.scale + place.dy, 0.01f)
    }

    @Test
    fun `lining up is the form score's own normalization`() {
        val strokes = deck.getValue("あ")
        val ink = trace(strokes) { Pt(it.x * 0.5f + it.y * 0.1f, it.y * 0.7f + 9f) }
        val fromInk = GeometryScorer.normalizeToUnitSquare(ink.map { s -> s.map { Pt(it.x, it.y) } })
        val fromReplay = GeometryScorer.unitSquare(strokes.map { s -> s.points.map { Pt(it.x, it.y) } })!!
        replay("あ", ink).strokes.forEachIndexed { i, stroke ->
            val end = fromReplay.apply(stroke.points.last())
            assertEquals(fromInk[i].last().x, end.x, 0.001f)
            assertEquals(fromInk[i].last().y, end.y, 0.001f)
        }
    }

    @Test
    fun `a lone dot only moves`() {
        val replay = replay("い", listOf(listOf(StrokePoint(100f, 100f, 1f, 5L))))
        assertEquals(1f, replay.places.single()!!.scale, 0f)
        assertEquals(2, replay.strokes.size)
        assertTrue(replay.strokes[0].points.single().let { it.x.isFinite() && it.y.isFinite() })
        assertEquals(1f, replay.strokes[0].correctShare(1f), 0f)
        assertTrue(replay.strokes[1].isMissing)
    }

    // --- drift ---------------------------------------------------------------

    @Test
    fun `a slightly unsteady hand stays clean and a bent stroke doesn't`() {
        val random = Random(4)
        var steady = 0
        var all = 0
        var caught = 0
        var bends = 0
        for ((glyph, strokes) in deck) {
            val unsteady = strokes.map { stroke ->
                val dx = random.nextFloat() * 3f - 1.5f
                val dy = random.nextFloat() * 3f - 1.5f
                val phase = random.nextFloat() * 6f
                stroke.points.mapIndexed { i, p ->
                    val wave = 1.5f * sin(phase + 6f * i / stroke.points.size)
                    Pt(p.x + dx + wave, p.y + dy - wave)
                }
            }
            val replay = replay(glyph, ink(unsteady))
            all += replay.strokes.size
            steady += replay.strokes.count { !it.hasDrift }

            strokes.forEachIndexed { i, stroke ->
                val from = stroke.points.first()
                val to = stroke.points.last()
                val length = hypot(to.x - from.x, to.y - from.y)
                if (length < 30f) return@forEachIndexed
                val bent = strokes.map { s -> s.points.map { Pt(it.x, it.y) } }.toMutableList()
                bent[i] = bent[i].mapIndexed { k, p ->
                    val bow = 16f * sin(PI.toFloat() * k / (stroke.points.size - 1))
                    Pt(p.x - (to.y - from.y) / length * bow, p.y + (to.x - from.x) / length * bow)
                }
                bends++
                if (replay(glyph, ink(bent)).strokes[i].hasDrift) caught++
            }
        }
        assertTrue("$steady of $all unsteady strokes are clean", steady >= all * 0.98)
        assertTrue("$caught of $bends bent strokes are caught", caught >= bends * 0.95)
    }

    @Test
    fun `only the bent part of a stroke drifts`() {
        // A cross, so the bend doesn't change the size of the whole drawing.
        val stem = listOf(Pt(54f, 10f), Pt(54f, 99f))
        val cross = listOf(definition(1, Pt(10f, 50f), Pt(99f, 50f)), definition(2, *stem.toTypedArray()))
        val bent = ink(listOf(listOf(Pt(10f, 50f), Pt(50f, 50f), Pt(70f, 62f), Pt(90f, 50f), Pt(99f, 50f)), stem))
        val stroke = WritingReplay.build(bent, listOf("十"), listOf(cell), listOf(cross))!!.strokes.first()
        val drifted = stroke.points.filterIndexed { i, _ -> stroke.drifted[i] }.map { it.x }
        assertTrue(drifted.min() > 50f && drifted.max() < 90f)
        assertFalse(stroke.drifted.first())
        assertFalse(stroke.drifted.last())
    }

    @Test
    fun `a surplus stroke is all drift and has no correct stroke`() {
        val strokes = deck.getValue("い")
        val extra = trace(strokes) + ink(listOf(listOf(Pt(50f, 40f), Pt(60f, 50f))))
        val replay = replay("い", extra)
        val last = replay.strokes.last()
        assertNull(last.correct)
        assertTrue(last.drifted.all { it })
        assertEquals("Strokes that drifted: 3", replay.announcement)
    }

    @Test
    fun `missing strokes come last in red alone`() {
        // き without its last stroke; the three others keep their number.
        val replay = replay("き", trace(deck.getValue("き")).dropLast(1))
        val last = replay.strokes.last()
        assertTrue(last.isMissing)
        assertNotNull(last.correct)
        assertEquals(4, last.number)
        assertTrue(replay.announcement, replay.announcement.endsWith("Missing strokes: 4"))
    }

    @Test
    fun `swapped strokes both drift`() {
        val swapped = trace(deck.getValue("い")).reversed()
        assertEquals("Strokes that drifted: 1, 2", replay("い", swapped).announcement)
    }

    // --- timing ---------------------------------------------------------------

    @Test
    fun `strokes keep the learner's speed within limits`() {
        val strokes = deck.getValue("き")
        val times = listOf(40L, 800L, 9_000L, 1_200L)
        val replay = replay("き", trace(strokes).mapIndexed { i, s -> s.lasting(times[i]) })
        assertEquals(listOf(250f, 800f, 1_500f, 1_200f), replay.strokes.map { it.durationMillis })
        assertEquals(listOf(700f, 1_250f, 2_350f, 4_150f), replay.strokes.map { it.startMillis })
        assertEquals(5_350f, replay.totalMillis, 0.1f)
    }

    @Test
    fun `a pause within a stroke is replayed and the correct stroke waits too`() {
        val line = listOf(definition(1, Pt(10f, 50f), Pt(90f, 50f)))
        fun at(x: Float, time: Long) = StrokePoint(cell.left + x / 109f * 900f, 400f, 1f, time)
        val paused = listOf(at(10f, 0), at(50f, 100), at(50f, 900), at(90f, 1_000))
        val stroke = WritingReplay.build(listOf(paused), listOf("ー"), listOf(cell), listOf(line))!!.strokes.single()
        assertEquals(0.25f, stroke.correctShare(0.05f), 0.01f)
        assertEquals(0.5f, stroke.correctShare(0.5f), 0.01f)
        assertEquals(1f, stroke.correctShare(1f), 0f)
    }

    @Test
    fun `a very long word fits twelve seconds with everything shortened evenly`() {
        val glyphs = KanaUnits.split("よろしくおねがいします")
        val written = glyphs.flatMapIndexed { i, glyph ->
            // The last kana is left out, so its strokes are missing ones.
            if (i == glyphs.lastIndex) emptyList()
            else trace(deck.getValue(glyph), square(i)).map { it.lasting(1_500) }
        }
        val replay = word(glyphs, written)
        assertEquals(REPLAY_MAX_MILLIS, replay.totalMillis, 0.5f)
        val learner = replay.strokes.filter { !it.isMissing }
        assertEquals(1, learner.map { Math.round(it.durationMillis * 10) }.distinct().size)
        val pace = learner[0].durationMillis / 1_500f
        replay.strokes.zipWithNext { a, b ->
            assertEquals(300f * pace, b.startMillis - a.startMillis - a.durationMillis, 0.1f)
        }
        assertEquals(700f, replay.strokes.first().startMillis, 0f)
        assertTrue(replay.strokes.takeLast(2).all { it.isMissing && it.square == glyphs.lastIndex })
        assertNull(replay.places.last())
    }

    @Test
    fun `squares play one by one in the order they were started`() {
        val i = trace(deck.getValue("い"), square(0))
        val ko = trace(deck.getValue("こ"), square(1))
        // こ first, then い with a late addition to こ in between.
        val replay = word(listOf("い", "こ"), listOf(ko[0], i[0], ko[1], i[1]))
        assertEquals(listOf(1, 1, 0, 0), replay.strokes.map { it.square })
        assertEquals("No strokes drifted", replay.announcement)
    }

    // --- announcement ---------------------------------------------------------

    @Test
    fun `a word names the kana`() {
        val glyphs = listOf("い", "き")
        val ink = trace(deck.getValue("い"), square(0)).reversed() + trace(deck.getValue("き"), square(1)).dropLast(1)
        val said = word(glyphs, ink).announcement
        assertTrue(said, said.startsWith("Strokes that drifted: い: 1, 2"))
        assertTrue(said, said.endsWith(". Missing strokes: き: 4"))
    }

    @Test
    fun `a kana that occurs twice is told apart by its square`() {
        val ko = deck.getValue("こ")
        val ink = trace(ko, square(0)) + trace(ko, square(1)).reversed()
        assertEquals("Strokes that drifted: こ in square 2: 1, 2", word(listOf("こ", "こ"), ink).announcement)
        assertEquals(
            "Missing strokes: こ in square 2: 1, 2",
            word(listOf("こ", "こ"), trace(ko, square(0))).announcement,
        )
    }

    // --- refusing -------------------------------------------------------------

    @Test
    fun `nothing plays without ink, timing or matching squares`() {
        val i = deck.getValue("い")
        assertNull(WritingReplay.build(emptyList(), listOf("い"), listOf(cell), listOf(i)))
        assertNull(WritingReplay.build(trace(i), listOf("い"), listOf(cell), listOf(emptyList())))
        assertNull(WritingReplay.build(trace(i), listOf("い"), emptyList(), listOf(i)))
    }

    // --- helpers ----------------------------------------------------------------

    private fun replay(glyph: String, ink: List<List<StrokePoint>>) =
        WritingReplay.build(ink, listOf(glyph), listOf(cell), listOf(deck.getValue(glyph)))!!

    private fun square(index: Int) = CellRect(100f * (index % 4), 100f * (index / 4), 90f)

    private fun word(glyphs: List<String>, ink: List<List<StrokePoint>>) =
        WritingReplay.build(ink, glyphs, glyphs.indices.map(::square), glyphs.map(deck::getValue))!!

    private fun trace(strokes: List<StrokeDefinition>, into: CellRect = cell, place: (Pt) -> Pt = { it }) =
        ink(strokes.map { s -> s.points.map { place(Pt(it.x, it.y)) } }, into)

    /** Viewbox points as canvas ink, one every 16 ms. */
    private fun ink(strokes: List<List<Pt>>, into: CellRect = cell) = strokes.map { stroke ->
        stroke.mapIndexed { i, p ->
            StrokePoint(into.left + p.x / 109f * into.size, into.top + p.y / 109f * into.size, 1f, 1_000L + i * 16)
        }
    }

    private fun List<StrokePoint>.lasting(millis: Long) =
        mapIndexed { i, p -> p.copy(timestamp = 1_000L + millis * i / lastIndex) }

    private fun definition(order: Int, vararg points: Pt) =
        StrokeDefinition(order, points.mapIndexed { i, p -> StrokeFrame(p.x, p.y, i * 300L) })

    private fun assertNear(what: String, expected: Pt, actual: Pt) =
        assertTrue("$what: $expected but was $actual", hypot(expected.x - actual.x, expected.y - actual.y) < 0.05f)

    private companion object {
        /** The shipped stroke timing of every kana. org.json is only a stub in unit tests. */
        val deck: Map<String, List<StrokeDefinition>> by lazy {
            val glyph = Regex("\"character\":\\s*\"([^\"]+)\"")
            val order = Regex("\"order\":\\s*(\\d+)")
            val point = Regex("\"x\":\\s*([\\d.-]+),\\s*\"y\":\\s*([\\d.-]+),\\s*\"time\":\\s*(\\d+)")
            listOf("hiragana", "katakana").flatMap { File("src/main/assets/$it").listFiles()!!.toList() }
                .map { it.readText() }
                .filter { "\"strokeAnimations\"" in it }
                .associate { text ->
                    val strokes = text.substringAfter("\"strokeAnimations\"").split(Regex("(?=\"order\")")).drop(1)
                    glyph.find(text)!!.groupValues[1] to strokes.map { part ->
                        StrokeDefinition(
                            order.find(part)!!.groupValues[1].toInt(),
                            point.findAll(part).map {
                                val (x, y, time) = it.destructured
                                StrokeFrame(x.toFloat(), y.toFloat(), time.toLong())
                            }.toList(),
                        )
                    }
                }.also { check(it.size == 249) { "${it.size} kana" } }
        }
    }
}
