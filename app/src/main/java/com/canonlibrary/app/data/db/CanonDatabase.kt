package com.canonlibrary.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CollectionEntity::class,
        BookEntity::class,
        ChapterEntity::class,
        VerseEntity::class,
        CommentaryEntity::class,
        BookmarkEntity::class,
        NoteEntity::class,
        HighlightEntity::class,
        TextGroupEntity::class,
        TextGroupMemberEntity::class,
        StudyWordEntity::class,
        LexiconEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class CanonDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun groupDao(): GroupDao
    abstract fun studyDao(): StudyDao

    companion object {
        const val NAME = "canon.db"

        /**
         * 1.2.0 (schema 1) → 1.3.0 (schema 2): flexible text structure and library order.
         *
         * Only columns are added; nothing is dropped, rebuilt or rewritten except the two
         * values that must be filled in for existing rows:
         *  - every existing verse is a printed verse, so its visible number is its label;
         *  - the custom library order starts as the order 1.2.0 showed (by name, then by
         *    date imported).
         * Every existing book, chapter, verse, bookmark, note and highlight therefore
         * keeps its key and reads exactly as before.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE collections ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE collections SET sortOrder = (
                        SELECT COUNT(*) FROM collections c2
                        WHERE c2.name < collections.name COLLATE NOCASE
                           OR (c2.name = collections.name COLLATE NOCASE AND
                               (c2.importedAt < collections.importedAt OR
                                (c2.importedAt = collections.importedAt AND c2.id < collections.id)))
                    )
                    """.trimIndent(),
                )
                db.execSQL("ALTER TABLE books ADD COLUMN author TEXT")
                db.execSQL("ALTER TABLE chapters ADD COLUMN label TEXT")
                db.execSQL("ALTER TABLE chapters ADD COLUMN kind TEXT")
                db.execSQL("ALTER TABLE chapters ADD COLUMN level INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chapters ADD COLUMN numbered INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE chapters ADD COLUMN page INTEGER")
                db.execSQL("ALTER TABLE verses ADD COLUMN kind TEXT NOT NULL DEFAULT 'verse'")
                db.execSQL("ALTER TABLE verses ADD COLUMN printedLabel TEXT")
                db.execSQL("ALTER TABLE verses ADD COLUMN page INTEGER")
                db.execSQL("UPDATE verses SET printedLabel = label")
                for (table in listOf("bookmarks", "notes", "highlights")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN sectionLabel TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN blockLabel TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN blockKind TEXT")
                }
            }
        }

        /**
         * 1.3.1 (schema 2) → 1.3.2 (schema 3): the user's own collections of texts. Two new,
         * empty tables are created; nothing that exists is changed.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `text_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uid` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_text_groups_uid` ON `text_groups` (`uid`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `text_group_members` (`groupId` INTEGER NOT NULL, `collectionUid` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`groupId`, `collectionUid`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_text_group_members_collectionUid` ON `text_group_members` (`collectionUid`)")
            }
        }

        /**
         * 1.3.2 (schema 3) → 1.4.0 (schema 4): the Study texts' words and the Strong's lexicon. Two new,
         * empty tables are created (they are filled from the bundled files on the next start); nothing
         * that exists is changed.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                STUDY_TABLES_SQL.forEach(db::execSQL)
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun create(context: Context): CanonDatabase =
            Room.databaseBuilder(context.applicationContext, CanonDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                // Never fall back to a destructive migration: user notes live here.
                .build()

        fun inMemory(context: Context): CanonDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, CanonDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}

/** The tables added by schema 4, exactly as Room creates them (see app/schemas/…/4.json). */
internal val STUDY_TABLES_SQL = listOf(
    "CREATE TABLE IF NOT EXISTS `study_words` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `collectionId` INTEGER NOT NULL, `verseId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `original` TEXT NOT NULL, `strong` TEXT NOT NULL, `gloss` TEXT NOT NULL, `morph` TEXT NOT NULL, `glossKind` TEXT NOT NULL, `lemma` TEXT, `searchKey` TEXT NOT NULL)",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_study_words_verseId_position` ON `study_words` (`verseId`, `position`)",
    "CREATE INDEX IF NOT EXISTS `index_study_words_strong` ON `study_words` (`strong`)",
    "CREATE INDEX IF NOT EXISTS `index_study_words_collectionId` ON `study_words` (`collectionId`)",
    "CREATE TABLE IF NOT EXISTS `lexicon` (`key` TEXT NOT NULL, `lemma` TEXT NOT NULL, `transliteration` TEXT NOT NULL, `pronunciation` TEXT NOT NULL, `origin` TEXT NOT NULL, `definition` TEXT NOT NULL, `renderings` TEXT NOT NULL, `lemmaKey` TEXT NOT NULL, `transliterationKey` TEXT NOT NULL, PRIMARY KEY(`key`))",
)
