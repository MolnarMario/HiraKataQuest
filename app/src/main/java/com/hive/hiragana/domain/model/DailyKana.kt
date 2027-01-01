package com.hive.hiragana.domain.model

import java.time.Instant
import java.time.ZoneId
import java.util.Random

/**
 * The home screen widget's kana of the day. It depends only on the local date
 * and the Library scope, so every widget shows the same one and nothing is saved.
 */
object DailyKana {

    /**
     * java.util.Random because its sequence is part of its documentation, unlike
     * kotlin.random's, so an update never reorders the days.
     */
    private const val SHUFFLE_SEED = 46L

    /**
     * The kana [deck] gives on [now]'s date in [zone], or null for an empty deck.
     * The same shuffled order runs round and round, so every kana comes once
     * before any repeats and no kana comes two days running.
     */
    fun pick(deck: List<HiraganaCharacter>, now: Instant, zone: ZoneId): HiraganaCharacter? {
        if (deck.isEmpty()) return null
        val day = now.atZone(zone).toLocalDate().toEpochDay()
        return deck.shuffled(Random(SHUFFLE_SEED))[Math.floorMod(day, deck.size.toLong()).toInt()]
    }

    /** When the next day starts in [zone], also where the clocks change at midnight. */
    fun nextMidnight(now: Instant, zone: ZoneId): Instant =
        now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
}
