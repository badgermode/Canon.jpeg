package com.canonlibrary.app.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.CanonDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Test H: a 1.2.0 database (schema version 1) upgrades to 1.3.0 (version 2) with every text,
 * bookmark, note and highlight intact, the library in the order 1.2.0 showed it (by name),
 * and the old verse labels still shown as the verse numbers.
 *
 * Reading positions, preferences and widget settings live in DataStore files, not in the
 * database, so the migration does not touch them; [com.canonlibrary.app.data.UpgradeTest]
 * covers the built-in texts' upgrade path.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), CanonDatabase::class.java)

    @After fun cleanUp() { context.deleteDatabase(name) }

    private fun seedVersion1() {
        helper.createDatabase(name, 1).apply {
            // three texts, imported at different times, names in mixed case
            execSQL("INSERT INTO collections (id, uid, name, abbreviation, language, edition, description, sourceName, sourceType, importedAt, bookCount, chapterCount, verseCount) VALUES (1, 'bsb', 'Berean Standard Bible', 'BSB', 'en', NULL, NULL, 'bsb.pdf', 'bundled', 300, 1, 1, 3)")
            execSQL("INSERT INTO collections (id, uid, name, abbreviation, language, edition, description, sourceName, sourceType, importedAt, bookCount, chapterCount, verseCount) VALUES (2, 'pdf-1', 'Apostolic Fathers', NULL, 'en', NULL, NULL, 'fathers.pdf', 'pdf', 100, 0, 0, 0)")
            execSQL("INSERT INTO collections (id, uid, name, abbreviation, language, edition, description, sourceName, sourceType, importedAt, bookCount, chapterCount, verseCount) VALUES (3, 'json-1', 'apocrypha', NULL, 'en', NULL, NULL, 'apocrypha.json', 'json', 200, 0, 0, 0)")
            execSQL("INSERT INTO books (id, collectionId, ordinal, name, abbreviation, chapterLabel, intro, chapterCount, verseCount) VALUES (1, 1, 0, 'John', 'John', NULL, NULL, 1, 3)")
            execSQL("INSERT INTO chapters (id, collectionId, bookId, ordinal, seq, number, title, intro, summary, verseCount) VALUES (1, 1, 1, 0, 0, 3, NULL, NULL, NULL, 3)")
            execSQL("INSERT INTO verses (id, collectionId, bookId, chapterId, seq, ordinal, number, label, text, heading, marker, tags, searchText) VALUES (1, 1, 1, 1, 0, 0, 16, '16', 'For God so loved the world…', 'For God So Loved the World', NULL, NULL, 'for god so loved the world')")
            execSQL("INSERT INTO verses (id, collectionId, bookId, chapterId, seq, ordinal, number, label, text, heading, marker, tags, searchText) VALUES (2, 1, 1, 1, 1, 1, 17, '17', 'For God did not send His Son…', NULL, NULL, NULL, 'for god did not send his son')")
            execSQL("INSERT INTO verses (id, collectionId, bookId, chapterId, seq, ordinal, number, label, text, heading, marker, tags, searchText) VALUES (3, 1, 1, 1, 2, 2, 18, '18a', 'Whoever believes in Him…', NULL, NULL, NULL, 'whoever believes in him')")
            execSQL("INSERT INTO bookmarks (id, uid, createdAt, collectionUid, collectionName, bookName, bookOrdinal, chapter, verseLabel, verseSeq, verseText) VALUES (1, 'b1', 10, 'bsb', 'Berean Standard Bible', 'John', 0, 3, '16', 0, 'For God so loved the world…')")
            execSQL("INSERT INTO notes (id, uid, body, createdAt, updatedAt, collectionUid, collectionName, bookName, bookOrdinal, chapter, verseLabel, verseSeq, verseText) VALUES (1, 'n1', 'Love first', 11, 12, 'bsb', 'Berean Standard Bible', 'John', 0, 3, '17', 1, 'For God did not send His Son…')")
            execSQL("INSERT INTO highlights (id, uid, color, createdAt, updatedAt, collectionUid, collectionName, bookName, bookOrdinal, chapter, verseLabel, verseSeq, verseText) VALUES (1, 'h1', 'amber', 13, 13, 'bsb', 'Berean Standard Bible', 'John', 0, 3, '18a', 2, 'Whoever believes in Him…')")
            // an annotation on a text that has since been removed must survive too
            execSQL("INSERT INTO bookmarks (id, uid, createdAt, collectionUid, collectionName, bookName, bookOrdinal, chapter, verseLabel, verseSeq, verseText) VALUES (2, 'b2', 14, 'gone', 'Old Edition', 'Romans', 5, 8, '28', 900, 'And we know…')")
            close()
        }
    }

    /** 1.3.1 (schema 2) → 1.3.2 (schema 3): two new, empty tables for the user's collections; nothing else changes. */
    @Test fun version2To3AddsCollectionsAndKeepsEverything() {
        seedVersion1()
        helper.runMigrationsAndValidate(name, 2, true, CanonDatabase.MIGRATION_1_2).close()
        val db = helper.runMigrationsAndValidate(name, 3, true, CanonDatabase.MIGRATION_2_3)
        db.query("SELECT COUNT(*) FROM text_groups").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM text_group_members").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM verses").use { c -> c.moveToFirst(); assertEquals(3, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
        db.query("SELECT id FROM collections ORDER BY sortOrder").use { c ->
            val order = ArrayList<Long>()
            while (c.moveToNext()) order += c.getLong(0)
            assertEquals(listOf(3L, 2L, 1L), order)
        }
        db.close()
        // and the app's own code can make a collection in the upgraded database
        val room = Room.databaseBuilder(context, CanonDatabase::class.java, name).addMigrations(*CanonDatabase.MIGRATIONS).allowMainThreadQueries().build()
        try {
            runBlocking {
                val groups = GroupRepository(room)
                groups.create("Mine", listOf("bsb", "gone"))
                val g = groups.groups(LibraryRepository(room).collections).first().single()
                assertEquals(listOf("Berean Standard Bible"), g.texts.map { it.name }) // "gone" is not installed
                assertEquals(setOf("bsb", "gone"), g.memberUids)
            }
        } finally {
            room.close()
        }
    }

    /** 1.3.2 → 1.4.0: the Study tables are added, empty; texts, annotations and collections are untouched. */
    @Test fun version3To4AddsStudyTablesAndKeepsEverything() {
        seedVersion1()
        helper.runMigrationsAndValidate(name, 2, true, CanonDatabase.MIGRATION_1_2).close()
        helper.runMigrationsAndValidate(name, 3, true, CanonDatabase.MIGRATION_2_3).apply {
            execSQL("INSERT INTO text_groups (uid, name, sortOrder, createdAt) VALUES ('g1', 'Mine', 0, 1)")
            execSQL("INSERT INTO text_group_members (groupId, collectionUid, addedAt) VALUES (1, 'bsb', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, CanonDatabase.MIGRATION_3_4)
        db.query("SELECT COUNT(*) FROM study_words").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM lexicon").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM verses").use { c -> c.moveToFirst(); assertEquals(3, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM text_group_members").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT id FROM collections ORDER BY sortOrder").use { c ->
            val order = ArrayList<Long>()
            while (c.moveToNext()) order += c.getLong(0)
            assertEquals(listOf(3L, 2L, 1L), order)
        }
        db.close()
        // the whole chain, from 1.2.0, opens with the app's own migrations
        val room = Room.databaseBuilder(context, CanonDatabase::class.java, name).addMigrations(*CanonDatabase.MIGRATIONS).allowMainThreadQueries().build()
        try {
            runBlocking { assertEquals(0, room.studyDao().countLexicon()) }
        } finally {
            room.close()
        }
    }

    @Test fun version1To2KeepsTextsAnnotationsAndOrder() {
        seedVersion1()
        val db = helper.runMigrationsAndValidate(name, 2, true, *CanonDatabase.MIGRATIONS)

        // the library order 1.2.0 showed (by name, ignoring case) becomes the stored custom order
        db.query("SELECT id, sortOrder FROM collections ORDER BY sortOrder").use { c ->
            val order = ArrayList<Long>()
            while (c.moveToNext()) order += c.getLong(0)
            assertEquals(listOf(3L, 2L, 1L), order) // apocrypha, Apostolic Fathers, Berean Standard Bible
        }
        // old verse labels are the printed numbers; every block is a verse; chapters are plain numbered chapters
        db.query("SELECT label, printedLabel, kind FROM verses ORDER BY seq").use { c ->
            val rows = ArrayList<Triple<String, String?, String>>()
            while (c.moveToNext()) rows += Triple(c.getString(0), c.getString(1), c.getString(2))
            assertEquals(listOf(Triple("16", "16", BlockKind.VERSE), Triple("17", "17", BlockKind.VERSE), Triple("18a", "18a", BlockKind.VERSE)), rows)
        }
        db.query("SELECT label, kind, level, numbered FROM chapters").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0)); assertTrue(c.isNull(1)); assertEquals(0, c.getInt(2)); assertEquals(1, c.getInt(3))
        }
        db.query("SELECT COUNT(*) FROM bookmarks").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
        db.close()

        // the app's own code reads the upgraded database
        val room = Room.databaseBuilder(context, CanonDatabase::class.java, name).addMigrations(*CanonDatabase.MIGRATIONS).allowMainThreadQueries().build()
        try {
            runBlocking {
                val library = LibraryRepository(room)
                assertEquals(listOf("apocrypha", "Apostolic Fathers", "Berean Standard Bible"), library.collections().map { it.name })
                val bsb = library.collection("bsb")!!
                val john = library.loadChapter(bsb, "John", 3)!!
                assertEquals(listOf("16", "17", "18a"), john.verses.map { it.printedLabel })
                assertEquals("John 3:18a", Refs.block(john.book, john.chapter, john.verses[2]))
                assertEquals("For God So Loved the World", john.verses[0].heading)

                val annotations = AnnotationRepository(room, library)
                val bookmarks = annotations.bookmarks().first()
                assertEquals(setOf("John 3:16", "Romans 8:28"), bookmarks.map { Refs.annotation(it.value.ref) }.toSet())
                assertNull(bookmarks.first { it.value.uid == "b1" }.value.ref.sectionLabel)
                val note = annotations.notes().first().single().value
                assertEquals("Love first", note.body)
                assertEquals("John 3:17", Refs.annotation(note.ref))
                val highlight = annotations.highlights().first().single().value
                assertEquals("amber", highlight.color)
                assertEquals("John 3:18a", Refs.annotation(highlight.ref))
                // the reader still finds them by their verse
                val inChapter = annotations.chapterAnnotations("bsb", "John", 3).first()
                assertEquals(setOf("16"), inChapter.bookmarks)
                assertEquals(HighlightColor.of("amber"), inChapter.highlights["18a"])
                assertEquals(1, inChapter.notes["17"]?.size)
            }
        } finally {
            room.close()
        }
    }
}
