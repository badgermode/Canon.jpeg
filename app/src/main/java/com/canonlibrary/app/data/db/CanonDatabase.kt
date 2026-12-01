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
    ],
    version = 2,
    exportSchema = true,
)
abstract class CanonDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun annotationDao(): AnnotationDao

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

        val MIGRATIONS = arrayOf(MIGRATION_1_2)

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
