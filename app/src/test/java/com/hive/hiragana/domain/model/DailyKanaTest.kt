package com.hive.hiragana.domain.model

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyKanaTest {

    /** The shipped kana, in study order like the app's own deck. */
    private val shipped: List<HiraganaCharacter> = Script.entries.flatMap { script ->
        File("src/main/assets/${script.key}").listFiles()!!
            .map { it.readText() }
            .filter { "\"character\":" in it && "\"frequency\":" in it }
            .map { json ->
                fun field(name: String) =
                    Regex("\"$name\"\\s*:\\s*\"?([^\",]+)").find(json)!!.groupValues[1].trim()
                HiraganaCharacter(
                    character = field("character"), romaji = field("romaji"),
                    frequency = field("frequency").toInt(), svgPath = "", strokeImage = "",
                    strokes = emptyList(), script = script,
                )
            }
    }.sortedBy { it.frequency }

    private val firstDay = LocalDate.of(2027, 1, 1)

    private fun noon(date: LocalDate): Instant = date.atTime(12, 0).toInstant(ZoneOffset.UTC)

    private fun days(deck: List<HiraganaCharacter>, count: Int): List<String> =
        List(count) { DailyKana.pick(deck, noon(firstDay.plusDays(it.toLong())), ZoneOffset.UTC)!!.character }

    @Test
    fun `in every scope each kana comes once before any repeats, never two days running`() {
        assertEquals(249, shipped.size)
        val flags = listOf(false, true)
        for (script in Script.entries) for (voiced in flags) for (yoon in flags) for (extended in flags) {
            val deck = ScriptScope.scopedCharacters(shipped, script, voiced, yoon, extended)
            val shown = days(deck, deck.size * 3)
            // Any stretch as long as the deck, also one across two rounds.
            for (stretch in shown.windowed(deck.size)) {
                assertEquals(deck.map { it.character }.toSet(), stretch.toSet())
            }
            shown.zipWithNext { today, tomorrow -> assertNotEquals(today, tomorrow) }
        }
    }

    @Test
    fun `the order is shuffled, not the study order`() {
        val deck = ScriptScope.scopedCharacters(shipped, Script.HIRAGANA, false, false, false)
        val order = deck.map { it.character }
        val neighbors = days(deck, deck.size).zipWithNext().count { (a, b) -> order.indexOf(b) == order.indexOf(a) + 1 }
        assertTrue("$neighbors kana follow their neighbor", neighbors < 6)
    }

    /** Pinned: an update that reorders the days would repeat or skip kana. */
    @Test
    fun `the days keep their kana across app versions`() {
        val deck = ScriptScope.scopedCharacters(shipped, Script.HIRAGANA, false, false, false)
        assertEquals(listOf("を", "の", "や", "り", "る"), days(deck, 5))
    }

    @Test
    fun `the date is the local one and dates before 1970 work`() {
        val deck = ScriptScope.scopedCharacters(shipped, Script.KATAKANA, false, false, false)
        val instant = Instant.parse("2027-03-10T11:30:00Z")
        // Already the 11th in Kiritimati, still the 10th in Honolulu.
        assertEquals(
            DailyKana.pick(deck, noon(LocalDate.of(2027, 3, 11)), ZoneOffset.UTC),
            DailyKana.pick(deck, instant, ZoneId.of("Pacific/Kiritimati")),
        )
        assertEquals(
            DailyKana.pick(deck, noon(LocalDate.of(2027, 3, 10)), ZoneOffset.UTC),
            DailyKana.pick(deck, instant, ZoneId.of("Pacific/Honolulu")),
        )
        assertTrue(DailyKana.pick(deck, noon(LocalDate.of(1969, 6, 1)), ZoneOffset.UTC) in deck)
    }

    @Test
    fun `an empty deck has no kana and a deck of one always the same`() {
        assertNull(DailyKana.pick(emptyList(), noon(firstDay), ZoneOffset.UTC))
        assertEquals(1, days(shipped.take(1), 5).distinct().size)
    }

    @Test
    fun `the next midnight is the local one, also when the clocks change`() {
        fun next(now: String, zone: String) = DailyKana.nextMidnight(Instant.parse(now), ZoneId.of(zone)).toString()
        assertEquals("2027-01-01T15:00:00Z", next("2027-01-01T10:00:00Z", "Asia/Tokyo"))
        assertEquals("2027-01-02T15:00:00Z", next("2027-01-01T15:00:00Z", "Asia/Tokyo"))
        // Spring forward in Berlin: the 28th has 23 hours.
        assertEquals("2027-03-28T22:00:00Z", next("2027-03-28T00:00:00Z", "Europe/Berlin"))
        // Cairo skips midnight itself on 30 April 2027, so that day starts at 01:00.
        assertEquals("2027-04-29T22:00:00Z", next("2027-04-29T12:00:00Z", "Africa/Cairo"))
    }
}
