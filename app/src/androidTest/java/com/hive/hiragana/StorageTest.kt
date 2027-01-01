package com.hive.hiragana

import com.hive.hiragana.data.assets.HiraganaAssetDataSource
import com.hive.hiragana.domain.model.Script
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.hive.hiragana.data.local.StarterSet
import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.hive.hiragana.data.local.HiraganaDatabase
import com.hive.hiragana.data.local.LastPracticed
import com.hive.hiragana.data.local.PersonalBestEntity
import com.hive.hiragana.data.local.PracticeAttemptEntity
import com.hive.hiragana.data.local.PracticeSetEntity
import com.hive.hiragana.data.local.ReadingProgressEntity
import com.hive.hiragana.data.repository.RoomPracticeSetRepository
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StorageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    @get:Rule val helper = MigrationTestHelper(instrumentation, HiraganaDatabase::class.java)

    private inline fun HiraganaDatabase.use(block: (HiraganaDatabase) -> Unit) {
        try {
            block(this)
        } finally {
            close()
        }
    }

    @Test
    fun generatedCatalogPreservesEveryCharacterAndFrame() = runBlocking {
        val data = HiraganaAssetDataSource(context.assets)
        val catalog = withContext(Dispatchers.IO) { Script.entries.flatMap { data.loadCatalog(it) } }
        val files = withContext(Dispatchers.IO) {
            Script.entries.flatMap { data.loadCharactersForScript(it) }
        }
        assertEquals(files, catalog)
        assertTrue(catalog.all { it.strokeAnimations.isNotEmpty() })
    }

    @Test
    fun upgradeEachVersionAndPreserveRows() = runBlocking {
        for (version in 1..8) {
            val name = "upgrade-$version.db"
            context.deleteDatabase(name)
            if (version == 1) {
                // v1 predates schema export.
                context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { sql ->
                    sql.execSQL("""CREATE TABLE practice_attempts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, character TEXT NOT NULL,
                        romaji TEXT NOT NULL, grade TEXT NOT NULL, stroke_count INTEGER NOT NULL,
                        duration_ms INTEGER NOT NULL, created_at INTEGER NOT NULL)""")
                    sql.execSQL("INSERT INTO practice_attempts VALUES (1,'て','te','OKAY',1,20,1)")
                    sql.version = 1
                }
            } else {
                helper.createDatabase(name, version).apply {
                    execSQL("""INSERT INTO practice_history
                        (character,romaji,grade,stroke_count,duration_ms,created_at)
                        VALUES ('て','te','GOOD',1,20,1)""")
                    if (version >= 3) execSQL("UPDATE practice_history SET form_score=60")
                    if (version >= 4) {
                        execSQL("""INSERT INTO practice_sets(id,name,type,script,createdAt)
                            VALUES(1,'Set','CHARACTERS','hiragana',3)""")
                        execSQL("INSERT INTO practice_set_items VALUES (1,1,'い',1),(2,1,'あ',0)")
                    }
                    if (version >= 5) execSQL("INSERT INTO reading_progress VALUES ('て',4,3,2,1)")
                    if (version >= 8) {
                        // Older versions get these two from the migration to v8.
                        execSQL("INSERT INTO score_stats VALUES ('て',1,60,60,NULL,NULL,60,60)")
                        execSQL("INSERT INTO seeded_sets VALUES ('hiragana/a')")
                    }
                    close()
                }
            }
            HiraganaDatabase.build(context, name).use { db ->
                val dao = db.practiceAttemptDao()
                assertEquals("て", dao.observeAll().first().single().character)
                val stats = dao.observeScoreStats().first()
                if (version >= 3) assertEquals(60f, stats.single().avgDisplayed)
                else assertTrue(stats.isEmpty())
                val reading = db.readingProgressDao()
                if (version >= 5) assertEquals(
                    ReadingProgressEntity("て", 4, 3, 2, 1, lastAnsweredAt = 0), reading.observeAll().first().single(),
                )
                reading.record("て", typed = false, correct = true, answeredAt = 77)
                assertEquals(listOf(LastPracticed("て", 77)), reading.lastPracticed())
                assertEquals(listOf(LastPracticed("て", 1)), dao.lastPracticed())
                assertNull(db.personalBestDao().record(PersonalBestEntity("setup", 41_000, 1)))
                if (version >= 4) {
                    val sets = RoomPracticeSetRepository(db.practiceSetDao())
                    assertEquals(listOf("あ", "い"), sets.observeSets().first().single().members)
                    sets.deleteSet(1)
                    db.openHelper.readableDatabase.query("SELECT * FROM practice_set_items").use {
                        assertEquals(0, it.count)
                    }
                }
            }
        }
    }

    private fun row(key: String, score: Float?) = PracticeAttemptEntity(
        character = key, romaji = key, grade = "GOOD", strokeCount = 1,
        durationMs = 20, createdAt = 1, formScore = score,
    )

    @Test
    fun aggregatesMatchAfterConcurrentBatchesDecreasedBestAndReopen() = runBlocking {
        val name = "scores.db"
        context.deleteDatabase(name)
        HiraganaDatabase.build(context, name).use { db ->
            val dao = db.practiceAttemptDao()
            val ids = dao.record(listOf(row("て", 60f), row("て", 90f), row("て", null)))
            assertEquals(75f, dao.observeScoreStats().first().single().avgDisplayed)
            dao.updateHeadline(ids[1], 40f)
            assertEquals(60f, dao.observeScoreStats().first().single().bestDisplayed)
            coroutineScope {
                repeat(12) { launch { dao.record(listOf(row("あ", 40f), row("て", 20f))) } }
            }
            assertEquals(dao.aggregateHistory().toSet(), dao.observeScoreStats().first().toSet())
        }
        HiraganaDatabase.build(context, name).use { db ->
            val dao = db.practiceAttemptDao()
            assertEquals(dao.aggregateHistory().toSet(), dao.observeScoreStats().first().toSet())
        }
    }

    @Test
    fun aBestTimeIsOnlyReplacedByAFasterOne() = runBlocking {
        val name = "bests.db"
        context.deleteDatabase(name)
        HiraganaDatabase.build(context, name).use { db ->
            val dao = db.personalBestDao()
            assertNull(dao.record(PersonalBestEntity("a", 41_000, 1)))
            assertEquals(41_000L, dao.record(PersonalBestEntity("a", 41_000, 2)))
            assertEquals(41_000L, dao.record(PersonalBestEntity("a", 50_000, 3)))
            assertNull(dao.record(PersonalBestEntity("b", 9_000, 4)))
            assertEquals(41_000L, dao.record(PersonalBestEntity("a", 40_999, 5)))
            assertEquals(
                setOf(PersonalBestEntity("a", 40_999, 5), PersonalBestEntity("b", 9_000, 4)),
                dao.observeAll().first().toSet(),
            )
        }
    }

    @Test
    fun anAnswerWritesItsTallyAndDateTogether() = runBlocking {
        val name = "answers.db"
        context.deleteDatabase(name)
        HiraganaDatabase.build(context, name).use { db ->
            val dao = db.readingProgressDao()
            dao.record("て", typed = true, correct = true, answeredAt = 50)
            // A save that was retried late adds its answer but not an older date.
            dao.record("て", typed = false, correct = false, answeredAt = 40)
            val row = ReadingProgressEntity("て", 1, 0, 1, 1, lastAnsweredAt = 50)
            assertEquals(row, dao.observeAll().first().single())
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER stop_read AFTER UPDATE ON reading_progress BEGIN SELECT RAISE(ABORT,'stop'); END",
            )
            assertTrue(runCatching { dao.record("て", typed = true, correct = true, answeredAt = 90) }.isFailure)
            assertTrue(runCatching { dao.record("あ", typed = true, correct = true, answeredAt = 90) }.isFailure)
            assertEquals(row, dao.observeAll().first().single())
        }
    }

    @Test
    fun failuresRollbackAnswersEditsAndSeedMarkers() = runBlocking {
        val name = "rollback.db"
        context.deleteDatabase(name)
        HiraganaDatabase.build(context, name).use { db ->
            val dao = db.practiceAttemptDao()
            val sets = db.practiceSetDao()
            val sql = db.openHelper.writableDatabase
            sql.execSQL("""CREATE TRIGGER stop_score BEFORE INSERT ON score_stats
                WHEN NEW.character='い' BEGIN SELECT RAISE(ABORT,'stop'); END""")
            assertTrue(runCatching { dao.record(listOf(row("あ", 90f), row("い", 70f))) }.isFailure)
            assertTrue(dao.observeAll().first().isEmpty())
            assertTrue(dao.observeScoreStats().first().isEmpty())
            val vowels = PracticeSetEntity(name = "Vowels", script = "hiragana", type = "CHARACTERS", createdAt = 1)
            val id = sets.createSet(vowels, listOf("あ"))
            sql.execSQL("""CREATE TRIGGER stop_item BEFORE INSERT ON practice_set_items
                WHEN NEW.value='イ' BEGIN SELECT RAISE(ABORT,'stop'); END""")
            assertTrue(runCatching { sets.edit(id, "changed", listOf("ア", "イ"), 2) }.isFailure)
            val original = sets.observeSetsWithItems().first().single()
            assertEquals("Vowels", original.set.name)
            assertEquals("あ", original.items.single().value)
            val defaults = listOf(
                StarterSet("hiragana/a", vowels, listOf("あ")),
                StarterSet("katakana/a", vowels.copy(script = "katakana"), listOf("ア", "イ")),
            )
            assertTrue(runCatching { sets.seed(defaults) }.isFailure)
            sql.execSQL("DROP TRIGGER stop_item")
            sets.seed(defaults)
            assertEquals(2, sets.observeSetsWithItems().first().size)
            sets.deleteSet(id)
            sets.seed(defaults)
            assertEquals("katakana", sets.observeSetsWithItems().first().single().set.script)
            sql.execSQL("""CREATE TRIGGER stop_read BEFORE UPDATE ON reading_progress
                BEGIN SELECT RAISE(ABORT,'stop'); END""")
            assertTrue(runCatching { db.readingProgressDao().record("て", true, true, 1) }.isFailure)
            assertTrue(db.readingProgressDao().observeAll().first().isEmpty())
        }
    }
}
