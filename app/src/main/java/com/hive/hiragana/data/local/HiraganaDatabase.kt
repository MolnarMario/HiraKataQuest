package com.hive.hiragana.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room setup for the app. v2 (Phase 3, docs/PHASE3-DESIGN.md §5) adds the
 * spaced-repetition and vocabulary tables alongside the renamed practice
 * history table; [MIGRATION_1_2] upgrades a v1 database in place. v3
 * (handwriting quality scoring, docs/PHASE4-DESIGN.md) adds three nullable
 * score columns to practice_history; [MIGRATION_2_3] upgrades in place. v4
 * adds the two practice-set tables (user-curated lists); [MIGRATION_3_4]
 * upgrades in place, purely additively.
 */
@Database(
    entities = [
        PracticeAttemptEntity::class,
        ReviewCardEntity::class,
        CharacterProgressEntity::class,
        VocabularyProgressEntity::class,
        PracticeSetEntity::class,
        PracticeSetItemEntity::class,
        ReadingProgressEntity::class,
        CharacterScoreStats::class,
        SeedMarker::class,
        PersonalBestEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
abstract class HiraganaDatabase : RoomDatabase() {

    abstract fun practiceAttemptDao(): PracticeAttemptDao
    abstract fun reviewCardDao(): ReviewCardDao
    abstract fun characterProgressDao(): CharacterProgressDao
    abstract fun vocabularyProgressDao(): VocabularyProgressDao
    abstract fun practiceSetDao(): PracticeSetDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun personalBestDao(): PersonalBestDao

    companion object {
        /**
         * v1 -> v2: renames `practice_attempts` to `practice_history` and
         * adds its `source` column, then creates the three Phase 3 tables.
         * Additive + one rename, no destructive fallback (docs/PHASE3-DESIGN.md §5).
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE practice_attempts RENAME TO practice_history")
                db.execSQL(
                    "ALTER TABLE practice_history ADD COLUMN source TEXT NOT NULL DEFAULT 'FREE'"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `review_cards` (
                        `characterId` TEXT NOT NULL,
                        `repetitions` INTEGER NOT NULL,
                        `intervalDays` INTEGER NOT NULL,
                        `easeFactor` REAL NOT NULL,
                        `nextReviewDate` INTEGER NOT NULL,
                        PRIMARY KEY(`characterId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `character_progress` (
                        `characterId` TEXT NOT NULL,
                        `introducedAt` INTEGER NOT NULL,
                        `totalTraces` INTEGER NOT NULL,
                        PRIMARY KEY(`characterId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vocabulary_progress` (
                        `kana` TEXT NOT NULL,
                        `unlockedAt` INTEGER NOT NULL,
                        `timesPracticed` INTEGER NOT NULL,
                        `lastPracticedAt` INTEGER,
                        PRIMARY KEY(`kana`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v2 -> v3: adds three nullable REAL score columns to
         * practice_history (handwriting quality scoring, docs/PHASE4-DESIGN.md).
         * Purely additive; nullable so all existing rows read back as
         * "unscored" with no default needed.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE practice_history ADD COLUMN form_score REAL")
                db.execSQL("ALTER TABLE practice_history ADD COLUMN fit_score REAL")
                db.execSQL("ALTER TABLE practice_history ADD COLUMN recognition_score REAL")
            }
        }

        /**
         * v3 -> v4: adds the two practice-set tables (user-curated character/
         * word lists — the practice-sets feature). Purely additive; existing
         * data is untouched.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `practice_sets` (
                        `id` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                        `name` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `script` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `practice_set_items` (
                        `itemId` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                        `setId` INTEGER NOT NULL,
                        `value` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        FOREIGN KEY(`setId`) REFERENCES `practice_sets`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_practice_set_items_setId` " +
                        "ON `practice_set_items` (`setId`)"
                )
            }
        }

        /**
         * v4 -> v5: adds the `reading_progress` table (per-item reading-quiz
         * accuracy for the Reading track). Purely additive; existing data is
         * untouched. Column names match [ReadingProgressEntity] exactly.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_progress` (
                        `itemKey` TEXT NOT NULL,
                        `mcqAttempts` INTEGER NOT NULL,
                        `mcqCorrect` INTEGER NOT NULL,
                        `typeAttempts` INTEGER NOT NULL,
                        `typeCorrect` INTEGER NOT NULL,
                        PRIMARY KEY(`itemKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * v5 -> v6: adds `updatedAt` to `practice_sets` (last created-or-edited
         * time, backing the Sets tab's newest/oldest sort). Purely
         * additive; existing sets seed it from `createdAt` so they keep a
         * sensible recency until first edited. The `DEFAULT 0` matches the
         * entity's `@ColumnInfo(defaultValue = "0")`.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE practice_sets ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL("UPDATE practice_sets SET updatedAt = createdAt")
            }
        }

        /**
         * v6 -> v7: adds `headline_score` to `practice_history` — the number
         * the learner was actually shown for an attempt, so the Library can
         * report the same figure as the feedback card did instead of
         * re-deriving one from the raw dials (they disagreed: an attempt
         * displayed as 65 contributed 88 to the Library).
         *
         * Purely additive, and deliberately left NULL for existing rows: those
         * predate the 2026-08-02 scoring rework, so their dials are on the old
         * scale. The null IS the cutover marker — readers fall back to
         * `form_score` for them, which keeps every historic attempt counted
         * without pretending it was measured the new way.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE practice_history ADD COLUMN headline_score REAL")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX index_practice_history_character ON practice_history(character)")
                db.execSQL(
                    """CREATE TABLE score_stats (
                        character TEXT NOT NULL PRIMARY KEY, attempts INTEGER NOT NULL,
                        avgForm REAL, bestForm REAL, avgFit REAL, bestFit REAL,
                        avgDisplayed REAL, bestDisplayed REAL
                    )""",
                )
                db.execSQL(REFRESH + " GROUP BY character")
                db.execSQL("CREATE TABLE seeded_sets (seedId TEXT NOT NULL PRIMARY KEY)")
            }
        }

        /**
         * v8 -> v9: when each item was last answered in a reading quiz, for
         * Today's 10, and the best time per quiz setup. Existing tallies keep
         * 0, which means answered at an unknown time.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reading_progress ADD COLUMN lastAnsweredAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """CREATE TABLE personal_bests (
                        setup TEXT NOT NULL PRIMARY KEY, millis INTEGER NOT NULL, achievedAt INTEGER NOT NULL
                    )""",
                )
            }
        }

        fun build(context: Context, name: String = "hiragana-practice.db"): HiraganaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                HiraganaDatabase::class.java,
                name,
            )
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                    MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                )
                .build()
    }
}
