package com.canonlibrary.app.backup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReadingFont
import com.canonlibrary.app.data.ReadingPosition
import com.canonlibrary.app.data.ThemeMode
import com.canonlibrary.app.data.db.VerseRefColumns
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun backupRestoresIntoAFreshInstallAndIsIdempotent() = runBlocking {
        val a = TestEnv.withLibrary(context)
        val en = a.library.collection(com.canonlibrary.app.data.LibraryTest.LETTERS)!!
        val v = a.library.findVerse(en.id, "Romans", 8, "3")!!
        val ref = VerseRefColumns(en.uid, en.name, v.bookName, v.bookOrdinal, v.chapterNumber, v.verse.label, v.verse.seq, v.verse.text)
        a.annotations.toggleBookmark(ref)
        a.annotations.setHighlight(ref, HighlightColor.BROWN)
        a.annotations.saveNote(null, ref, "Line one.\n\nLine two — with “quotes”.")
        a.settings.setThemeMode(ThemeMode.DARK)
        a.settings.setFontSize(23f)
        a.settings.setFont(ReadingFont.GARAMOND)
        a.settings.setPosition(ReadingPosition(en.uid, "Romans", 8, "3"))
        val json = a.backup.createBackup()

        // a brand-new installation (fresh database and preferences)
        val b = TestEnv.withLibrary(context)
        val summary = b.backup.restore(b.backup.read(json))
        assertEquals(1, summary.bookmarks); assertEquals(1, summary.notes); assertEquals(1, summary.highlights)
        val ann = b.annotations.chapterAnnotations(en.uid, "Romans", 8).first()
        assertEquals(setOf("3"), ann.bookmarks)
        assertEquals(HighlightColor.BROWN, ann.highlights["3"])
        assertEquals("Line one.\n\nLine two — with “quotes”.", ann.notes["3"]!!.single().body)
        val s = b.settings.readerSettings.first()
        assertEquals(ThemeMode.DARK, s.themeMode); assertEquals(23f, s.fontSizeSp); assertEquals(ReadingFont.GARAMOND, s.font)
        assertEquals(ReadingPosition(en.uid, "Romans", 8, "3"), b.settings.position.first())

        // restoring again adds nothing
        val again = b.backup.restore(b.backup.read(json))
        assertEquals(0, again.bookmarks); assertEquals(0, again.notes); assertEquals(0, again.highlights)
        assertEquals(1, b.annotations.bookmarks().first().size)
        assertEquals(1, b.annotations.notes().first().size)
    }

    /** Collections (1.3.2) travel with a backup: restored once, matched by identifier, never duplicated. */
    @Test fun collectionsAreBackedUpAndRestoredOnce() = runBlocking {
        val a = TestEnv.withLibrary(context)
        val ev = com.canonlibrary.app.data.LibraryTest.EVANGELION
        val lt = com.canonlibrary.app.data.LibraryTest.LETTERS
        a.groups.create("True Testament", listOf(ev, lt))
        val json = a.backup.createBackup()
        assertTrue(json.contains("\"collections\""))

        val b = TestEnv.withLibrary(context)
        val summary = b.backup.restore(b.backup.read(json))
        assertEquals(1, summary.collections)
        // the default "Marcionite texts" is on both installations and merges by identifier: only one is new
        assertEquals(listOf("Marcionite texts", "True Testament"), b.textGroups.first().map { it.name })
        val restored = b.textGroups.first().first { it.name == "True Testament" }
        assertEquals("True Testament", restored.name)
        assertEquals(setOf(ev, lt), restored.memberUids)

        // again: nothing new; a collection that lost a text gets it back, and keeps its own name
        b.groups.rename(restored.id, "TT")
        b.groups.setTexts(restored.id, listOf(ev))
        val again = b.backup.restore(b.backup.read(json))
        assertEquals(0, again.collections)
        val merged = b.textGroups.first().first { it.uid == restored.uid }
        assertEquals("TT", merged.name)
        assertEquals(setOf(ev, lt), merged.memberUids)

        // a backup made before 1.3.2 has no collections and still restores
        val old = json.replace(Regex(",\\s*\"collections\"\\s*:\\s*\\[[\\s\\S]*\\]\\s*\\}\\s*$"), "\n}")
        assertTrue(!old.contains("\"collections\""))
        assertEquals(0, b.backup.restore(b.backup.read(old)).collections)
    }

    @Test fun rejectsFilesThatAreNotBackups() {
        val c = TestEnv.container(context)
        for (bad in listOf("not json", """{"format":"canon-collection","books":[]}""", """{"format":"canon-backup","formatVersion":9,"exportedAt":"x","app":"x"}""")) {
            try {
                c.backup.read(bad); fail("accepted $bad")
            } catch (e: BackupException) {
                assertTrue(e.message!!.isNotBlank())
            }
        }
    }
}
