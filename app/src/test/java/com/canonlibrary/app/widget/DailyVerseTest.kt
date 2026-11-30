package com.canonlibrary.app.widget

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.db.CanonDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        assertEquals("true-testament-v7.6-en", first.collectionUid)
        // later the same day: unchanged
        now = LocalDateTime.of(2026, 12, 1, 23, 59).atZone(zone).toInstant()
        assertEquals(first, c1.dailyVerse.ensureToday())

        // "restart": a new process reading the same stored files
        scope1.cancel()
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
        val en = c.dailyVerse.ensureToday()!!
        c.settings.setCurrentCollection("true-testament-v7.6-grc")
        val gr = c.dailyVerse.ensureToday()!!
        assertEquals("true-testament-v7.6-grc", gr.collectionUid)
        assertEquals(en.reference, gr.reference)
        assertNotEquals(en.text, gr.text)
        assertEquals(en.date, gr.date)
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
