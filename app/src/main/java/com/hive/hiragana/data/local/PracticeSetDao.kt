package com.hive.hiragana.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.OnConflictStrategy
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Independent of the set foreign keys so deleting a set keeps its marker. */
@Entity(tableName = "seeded_sets")
data class SeedMarker(@PrimaryKey val seedId: String)

data class StarterSet(val seedId: String, val set: PracticeSetEntity, val members: List<String>)

@Dao
interface PracticeSetDao {

    @Transaction
    @Query("SELECT * FROM practice_sets ORDER BY createdAt DESC")
    fun observeSetsWithItems(): Flow<List<PracticeSetWithItems>>

    @Insert
    suspend fun insertSet(set: PracticeSetEntity): Long

    @Insert
    suspend fun insertItems(items: List<PracticeSetItemEntity>)

    @Query("DELETE FROM practice_set_items WHERE setId = :setId")
    suspend fun deleteItems(setId: Long)

    @Query("UPDATE practice_sets SET name = :name, updatedAt = :updatedAt WHERE id = :setId")
    suspend fun renameSet(setId: Long, name: String, updatedAt: Long)

    @Query("DELETE FROM practice_sets WHERE id = :setId")
    suspend fun deleteSet(setId: Long)

    /** Insert a set header plus its ordered members in one transaction. */
    @Transaction
    suspend fun createSet(set: PracticeSetEntity, values: List<String>): Long {
        val id = insertSet(set)
        insertItems(values.toItemEntities(id))
        return id
    }

    @Transaction
    suspend fun edit(setId: Long, name: String, values: List<String>, updatedAt: Long) {
        renameSet(setId, name, updatedAt)
        deleteItems(setId)
        insertItems(values.toItemEntities(setId))
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mark(marker: SeedMarker): Long

    @Transaction
    @Query("SELECT * FROM practice_sets WHERE script = :script AND type = :type AND name = :name")
    suspend fun candidates(script: String, type: String, name: String): List<PracticeSetWithItems>

    // A prior release may have crashed after inserting only some defaults.
    // Adopt an exact legacy match. Never treat another script or a custom
    // set with the same name as that default. Markers outlive user deletions.
    @Transaction
    suspend fun seed(defaults: List<StarterSet>) {
        defaults.forEach { (seedId, set, members) ->
            if (mark(SeedMarker(seedId)) == -1L) return@forEach
            val existing = candidates(set.script, set.type, set.name)
            if (existing.none { row -> row.items.sortedBy { it.position }.map { it.value } == members }) {
                createSet(set, members)
            }
        }
    }
}

private fun List<String>.toItemEntities(setId: Long): List<PracticeSetItemEntity> =
    mapIndexed { index, value ->
        PracticeSetItemEntity(setId = setId, value = value, position = index)
    }
