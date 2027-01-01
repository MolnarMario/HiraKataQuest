package com.hive.hiragana.domain.model

import java.time.Clock
import java.time.LocalDate
import kotlin.random.Random

/**
 * What is known about one practiced item. [score] is the number the Library
 * shows, null if it was practiced without one. [lastPracticed] is in epoch
 * millis; 0 means at an unknown time, which counts as the longest ago.
 */
data class PracticeRecord(val score: Int?, val lastPracticed: Long)

/** Picks the items of a Today's 10 quiz: weak ones first, then long unpracticed and new ones. */
object TodaysTen {

    const val SIZE = 10

    /** At most this many are picked for their low score. */
    private const val MAX_WEAK = 5

    /** The start of the current day in the phone's time zone. */
    fun startOfToday(clock: Clock): Long =
        LocalDate.now(clock).atStartOfDay(clock.zone).toInstant().toEpochMilli()

    /**
     * Up to [SIZE] of [items], which come in study order, shuffled.
     * [recordOf] gives null for an item never practiced. Sorting is stable, so
     * ties keep the study order.
     */
    fun <T> pick(
        items: List<T>,
        startOfToday: Long,
        random: Random,
        recordOf: (T) -> PracticeRecord?,
    ): List<T> {
        val (practiced, new) = items.map { it to recordOf(it) }.partition { it.second != null }
        val known = practiced.map { (item, record) -> item to record!! }
        val (today, before) = known.partition { it.second.lastPracticed >= startOfToday }
        // Practiced without a score ranks after every scored item.
        fun lowestFirst(list: List<Pair<T, PracticeRecord>>) =
            list.sortedBy { it.second.score ?: Int.MAX_VALUE }.map { it.first }

        val weak = lowestFirst(before.filter { it.second.score != null }).take(MAX_WEAK)
        val longAgo = before.sortedBy { it.second.lastPracticed }.map { it.first }
        // An item that qualifies twice keeps its first place.
        return (weak + longAgo + new.map { it.first } + lowestFirst(today))
            .distinct().take(SIZE).shuffled(random)
    }
}
