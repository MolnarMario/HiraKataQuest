package com.hive.hiragana.domain.model

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodaysTenTest {

    private val today = 1_000_000L

    private fun pick(items: List<String>, records: Map<String, PracticeRecord> = emptyMap(), seed: Int = 1) =
        TodaysTen.pick(items, today, Random(seed)) { records[it] }

    private fun items(count: Int) = List(count) { "k$it" }

    @Test
    fun `a new learner gets the first ten, shuffled`() {
        val mix = pick(items(46))
        assertEquals(items(10).toSet(), mix.toSet())
        assertEquals(10, mix.size)
        assertNotEquals(items(10), mix)
        assertNotEquals(mix, pick(items(46), seed = 2))
    }

    @Test
    fun `few items all come once and none gives none`() {
        val records = mapOf("k0" to PracticeRecord(20, 5), "k1" to PracticeRecord(null, today))
        assertEquals(items(3).toSet(), pick(items(3), records).toSet())
        assertEquals(3, pick(items(3), records).size)
        assertTrue(pick(emptyList()).isEmpty())
    }

    @Test
    fun `five weak ones, then the longest unpracticed`() {
        // k0..k5 are the weakest but recent, k6..k19 are strong and older.
        val records = items(20).mapIndexed { i, key ->
            key to if (i < 6) PracticeRecord(10 + i, today - 1) else PracticeRecord(90, 1000L - i)
        }.toMap()
        val expected = (0..4) + (15..19)
        assertEquals(expected.map { "k$it" }.toSet(), pick(items(30), records).toSet())
    }

    @Test
    fun `practiced without a score is never weak but can be long ago`() {
        val records = mapOf("k20" to PracticeRecord(null, 1), "k21" to PracticeRecord(80, today - 1))
        assertEquals((items(8) + "k20" + "k21").toSet(), pick(items(30), records).toSet())
    }

    @Test
    fun `an unknown date counts as the longest ago`() {
        val records = items(20).associateWith { PracticeRecord(50, if (it == "k19") 0 else 100) }
        // Ties keep the study order, in the scores and in the dates.
        assertEquals((items(9) + "k19").toSet(), pick(items(20), records).toSet())
    }

    @Test
    fun `new items come before the ones practiced today`() {
        val records = items(12).associateWith { PracticeRecord(0, today) }
        assertEquals((12..21).map { "k$it" }.toSet(), pick(items(30), records).toSet())
        // Three new ones left, then the lowest scores of today.
        val some = items(12).mapIndexed { i, key -> key to PracticeRecord(100 - i, today + i) }.toMap()
        assertEquals((5..14).map { "k$it" }.toSet(), pick(items(15), some).toSet())
    }

    @Test
    fun `all practiced today repeats the lowest scores, in study order when tied`() {
        val tied = items(15).associateWith { PracticeRecord(70, today) }
        assertEquals(items(10).toSet(), pick(items(15), tied).toSet())
        val unscored = tied + ("k0" to PracticeRecord(null, today)) + ("k14" to PracticeRecord(1, today))
        assertEquals((items(10) - "k0" + "k14").toSet(), pick(items(15), unscored).toSet())
    }

    @Test
    fun `today starts at local midnight`() {
        val now = Instant.parse("2027-01-01T03:30:00Z")
        fun start(zone: String) = TodaysTen.startOfToday(Clock.fixed(now, ZoneId.of(zone)))
        assertEquals(Instant.parse("2026-12-31T05:00:00Z").toEpochMilli(), start("America/New_York"))
        assertEquals(Instant.parse("2026-12-31T15:00:00Z").toEpochMilli(), start("Asia/Tokyo"))
    }
}
