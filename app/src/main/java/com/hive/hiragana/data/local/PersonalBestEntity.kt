package com.hive.hiragana.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.hive.hiragana.domain.model.BestResult
import kotlinx.coroutines.flow.Flow

/** The best time of one quiz setup (`BestSetup.key`). */
@Entity(tableName = "personal_bests")
data class PersonalBestEntity(
    @PrimaryKey val setup: String,
    val millis: Long,
    val achievedAt: Long,
)

@Dao
abstract class PersonalBestDao {
    @Query("SELECT * FROM personal_bests")
    abstract fun observeAll(): Flow<List<PersonalBestEntity>>

    @Query("SELECT millis FROM personal_bests WHERE setup = :setup")
    protected abstract suspend fun millisOf(setup: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun put(row: PersonalBestEntity)

    /** Replaces only a slower time. Returns the best from before. */
    @Transaction
    open suspend fun record(row: PersonalBestEntity): Long? {
        val previous = millisOf(row.setup)
        if (BestResult.beats(row.millis, previous)) put(row)
        return previous
    }
}
