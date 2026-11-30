package com.canonlibrary.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    version = 1,
    exportSchema = true,
)
abstract class CanonDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun annotationDao(): AnnotationDao

    companion object {
        const val NAME = "canon.db"

        fun create(context: Context): CanonDatabase =
            Room.databaseBuilder(context.applicationContext, CanonDatabase::class.java, NAME)
                // Never fall back to a destructive migration: user notes live here.
                .build()

        fun inMemory(context: Context): CanonDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, CanonDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
