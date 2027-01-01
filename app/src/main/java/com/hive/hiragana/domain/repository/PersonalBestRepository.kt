package com.hive.hiragana.domain.repository

import kotlinx.coroutines.flow.Flow

/** The best time per quiz setup, keyed by `BestSetup.key`. */
interface PersonalBestRepository {

    /** Every best time in millis by its setup. */
    fun observe(): Flow<Map<String, Long>>

    /**
     * Stores [millis] if [setup] has no time yet or a slower one. Returns the
     * best from before, or null if there was none.
     */
    suspend fun record(setup: String, millis: Long, achievedAt: Long): Long?
}
