package com.hive.hiragana.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Transaction
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// The same aggregate is used for v7 backfill, per-key refresh and parity tests.
// A legacy row has no headline, so it still contributes its form score.
internal const val SCORES = """
        SELECT character AS character,
               COUNT(*) AS attempts,
               AVG(form_score) AS avgForm,
               MAX(form_score) AS bestForm,
               AVG(fit_score) AS avgFit,
               MAX(fit_score) AS bestFit,
               AVG(COALESCE(headline_score, form_score)) AS avgDisplayed,
               MAX(COALESCE(headline_score, form_score)) AS bestDisplayed
        FROM practice_history
        WHERE form_score IS NOT NULL
"""
internal const val REFRESH = "INSERT OR REPLACE INTO score_stats " + SCORES

@Dao
abstract class PracticeAttemptDao {
    @Insert
    protected abstract suspend fun insert(rows: List<PracticeAttemptEntity>): List<Long>

    @Query(REFRESH + " AND character = :key GROUP BY character")
    protected abstract suspend fun refresh(key: String)

    @Transaction
    open suspend fun record(rows: List<PracticeAttemptEntity>): List<Long> {
        val ids = insert(rows)
        rows.filter { it.formScore != null }.map { it.character }.distinct().forEach { refresh(it) }
        return ids
    }

    @Query("SELECT * FROM practice_history ORDER BY created_at DESC")
    abstract fun observeAll(): Flow<List<PracticeAttemptEntity>>

    @Query("SELECT character AS `key`, MAX(created_at) AS at FROM practice_history GROUP BY character")
    abstract suspend fun lastPracticed(): List<LastPracticed>

    @Query("UPDATE practice_history SET headline_score = :headline WHERE id = :id")
    protected abstract suspend fun changeHeadline(id: Long, headline: Float)

    @Query("SELECT character FROM practice_history WHERE id = :id")
    protected abstract suspend fun keyOf(id: Long): String

    @Transaction
    open suspend fun updateHeadline(id: Long, headline: Float) {
        changeHeadline(id, headline)
        refresh(keyOf(id))
    }

    @Query("SELECT * FROM score_stats")
    abstract fun observeScoreStats(): Flow<List<CharacterScoreStats>>

    @Query(SCORES + " GROUP BY character")
    abstract suspend fun aggregateHistory(): List<CharacterScoreStats>
}

@Entity(tableName = "score_stats")
data class CharacterScoreStats(
    @PrimaryKey val character: String,
    val attempts: Int,
    val avgForm: Float?,
    val bestForm: Float?,
    val avgFit: Float?,
    val bestFit: Float?,
    val avgDisplayed: Float?,
    val bestDisplayed: Float?,
)
