package com.canonlibrary.app.widget

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.db.CanonDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class DailyVerseTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val zone = ZoneId.of("Europe/London")
    private var now: Instant = LocalDateTime.of(2026, 12, 1, 9, 0).atZone(zone).toInstant()
    private val clock = { Clock.fixed(now, zone) }

    @Test fun oneVersePerLocalDayThatSurvivesARestart() = runBlocking {
        val db = CanonDatabase.inMemory(context)
        val dir = Files.createTempDirectory("dv").toFile()
        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val c1 = TestEnv.container(context, clock, db, dir, scope1)
        c1.start().join()
        val first = c1.dailyVerse.ensureToday()!!
        assertEquals("2026-12-01", first.date)
        assertEquals(com.canonlibrary.app.data.LibraryTest.EVANGELION, first.collectionUid)
        // later the same day: unchanged
        now = LocalDateTime.of(2026, 12, 1, 23, 59).atZone(zone).toInstant()
        assertEquals(first, c1.dailyVerse.ensureToday())

        // "restart": a new process reading the same stored files
        // wait until the first process's settings files are released before the second opens them
        runBlocking { scope1.coroutineContext[Job]!!.cancelAndJoin() }
        val c2 = TestEnv.container(context, clock, db, dir, CoroutineScope(Dispatchers.IO + SupervisorJob()))
        assertEquals(first, c2.dailyVerse.flow.first())
        assertEquals(first, c2.dailyVerse.ensureToday())

        // just after midnight (local time): a new day's verse
        now = LocalDateTime.of(2026, 12, 2, 0, 1).atZone(zone).toInstant()
        val second = c2.dailyVerse.ensureToday()!!
        assertEquals("2026-12-02", second.date)
        assertEquals(second, c2.dailyVerse.flow.first())

        // across a week, the verse is not stuck on one choice
        val seen = mutableSetOf(first.reference, second.reference)
        for (d in 3..9) {
            now = LocalDateTime.of(2026, 12, d, 8, 0).atZone(zone).toInstant()
            seen += c2.dailyVerse.ensureToday()!!.reference
        }
        assertTrue(seen.size >= 5)
    }

    @Test fun switchingCollectionKeepsTheDaysReference() = runBlocking {
        val c = TestEnv.container(context, clock)
        c.start().join()
        val ev = c.dailyVerse.ensureToday()!!
        // a second copy of the Evangelion (same references) — the day's reference is kept
        val evangelion = c.library.collection(com.canonlibrary.app.data.LibraryTest.EVANGELION)!!
        val copy = c.writer.write(
            com.canonlibrary.app.importer.JsonImporter.parse(c.exporter.export(evangelion.id)),
            com.canonlibrary.app.data.db.SourceType.JSON, "copy.json", preferredUid = "evangelion-copy",
        )
        c.settings.setCurrentCollection(copy.uid)
        val same = c.dailyVerse.ensureToday()!!
        assertEquals(copy.uid, same.collectionUid)
        assertEquals(ev.reference, same.reference)
        assertEquals(ev.date, same.date)
        // a collection without that book (Letters): a verse from Letters instead
        c.settings.setCurrentCollection(com.canonlibrary.app.data.LibraryTest.LETTERS)
        val letter = c.dailyVerse.ensureToday()!!
        assertEquals(com.canonlibrary.app.data.LibraryTest.LETTERS, letter.collectionUid)
        assertNotEquals("Evangelion", letter.bookName)
    }

    @Test fun manualRefreshPicksAnotherVerseForToday() = runBlocking {
        val c = TestEnv.container(context, clock)
        c.start().join()
        val a = c.dailyVerse.ensureToday()!!
        val b = c.dailyVerse.refresh()!!
        assertEquals(a.date, b.date)
        assertNotEquals(a.reference, b.reference)
        assertEquals(b, c.dailyVerse.ensureToday()) // the refreshed verse is kept for the rest of the day
    }
}
