package com.canonlibrary.app.ui

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.OpenVerseRequest
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.LibrarySort
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.JsonImporter
import com.canonlibrary.app.ui.theme.CanonTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onRoot
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.file.Files

/**
 * Test I: the library order. Dragging a text to a new place is stored in the database and is
 * still there after the app restarts; new imports go to the end without disturbing it; the
 * alphabetical and recently-added views never overwrite it unless the user asks; the works of a
 * collection can be reordered too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class LibraryOrderTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "order-test.db"
    private val dir = Files.createTempDirectory("order-test").toFile()

    private fun openDb() = Room.databaseBuilder(context, CanonDatabase::class.java, dbName).addMigrations(*CanonDatabase.MIGRATIONS).build()

    private val scopes = ArrayList<CoroutineScope>()

    /** A container on a database file and settings files that survive it, like the app across restarts. */
    private fun container(db: CanonDatabase = openDb()): AppContainer {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        return TestEnv.container(context, db = db, dir = dir, scope = scope)
    }

    /** Ends a container as the app's process would end: database closed, settings files released. */
    private fun shutDown(c: AppContainer) = runBlocking {
        c.scope.coroutineContext[Job]?.cancelAndJoin()
        c.db.close()
        scopes.forEach { it.coroutineContext[Job]?.cancelAndJoin() }
        scopes.clear()
    }

    @After fun cleanUp() { context.deleteDatabase(dbName) }

    private fun await(what: String, timeout: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (condition()) return
            if (System.currentTimeMillis() > end) {
                println("Timed out waiting for $what. Screen:\n" + compose.onRoot().printToString(maxDepth = 25).take(5000))
                throw AssertionError("Timed out waiting for $what")
            }
            Thread.sleep(20)
        }
    }

    private fun names(c: AppContainer) = runBlocking { c.orderedCollections.first().map { it.name } }

    @Test fun dragReordersAndTheOrderSurvivesARestart() {
        val c = container()
        runBlocking { c.start().join() }
        val before = names(c)
        assertTrue(before.size >= 3)
        var showing by mutableStateOf(true)
        compose.setContent {
            if (showing) {
                val settings by c.settings.readerSettings.collectAsState(ReaderSettings())
                CanonTheme(settings.themeMode) { CanonRoot(c, MutableStateFlow<OpenVerseRequest?>(null)) {} }
            }
        }
        await("the home screen") { compose.onAllNodes(hasText("Library")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Library").performScrollTo().performClick()
        await("the library's drag handles") { compose.onAllNodes(hasContentDescription("Drag to reorder ${before[0]}")).fetchSemanticsNodes().isNotEmpty() }

        // drag the first text down past the next one by its handle
        compose.onNodeWithContentDescription("Drag to reorder ${before[0]}", useUnmergedTree = true).performTouchInput {
            down(center)
            repeat(40) { moveBy(Offset(0f, 8f)) }
            up()
        }
        await("the new order to be saved") { names(c) != before }
        val dragged = names(c)
        assertEquals(before.toSet(), dragged.toSet())
        assertNotEquals(before[0], dragged[0])
        assertTrue("the dragged text moved down", dragged.indexOf(before[0]) > 0)

        // long-press anywhere on a text and drag it: the last text moves up
        val last = dragged.last()
        compose.onNodeWithContentDescription("Drag to reorder $last").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            repeat(40) { moveBy(Offset(0f, -8f)) }
            up()
        }
        await("the second order to be saved") { names(c) != dragged }
        val after = names(c)
        assertTrue("the long-pressed text moved up", after.indexOf(last) < dragged.indexOf(last))

        // restart: the app closes, and a new container on the same database and settings shows the same order
        showing = false
        await("the screen to close") { true }
        shutDown(c)
        val restarted = container()
        assertEquals(after, names(restarted))
        shutDown(restarted)
    }

    @Test fun importsAppendAndSortModesKeepTheCustomOrder() = runBlocking {
        val c = container()
        c.start().join()
        val installed = c.library.collections()
        // put the texts in a custom order: reversed
        val custom = installed.reversed()
        c.library.reorderCollections(custom.map { it.id })
        assertEquals(custom.map { it.name }, names(c))

        // a new import goes to the end; the others keep their places
        val json = """{"format":"canon-collection","formatVersion":2,"collection":{"id":"test-new","name":"A New Text"},
            "books":[{"name":"Sayings","chapters":[{"number":1,"verses":[{"number":"1","text":"Blessed are the poor."}]}]}]}"""
        c.writer.write(JsonImporter.parse(json), SourceType.JSON, "new.json", "test-new")
        assertEquals(custom.map { it.name } + "A New Text", names(c))

        // alphabetical and recently added only change the view
        c.settings.setLibrarySort(LibrarySort.ALPHABETICAL)
        val alphabetical = names(c)
        assertEquals(alphabetical.sortedWith(String.CASE_INSENSITIVE_ORDER), alphabetical)
        c.settings.setLibrarySort(LibrarySort.RECENT)
        assertEquals("A New Text", names(c).first())
        c.settings.setLibrarySort(LibrarySort.CUSTOM)
        assertEquals(custom.map { it.name } + "A New Text", names(c))

        // the order and the sort mode survive a restart
        c.settings.setLibrarySort(LibrarySort.ALPHABETICAL)
        shutDown(c)
        val restarted = container()
        assertEquals(LibrarySort.ALPHABETICAL, restarted.settings.librarySort.first())
        restarted.settings.setLibrarySort(LibrarySort.CUSTOM)
        assertEquals(custom.map { it.name } + "A New Text", names(restarted))

        // only when asked does an automatic order replace the custom one
        restarted.settings.setLibrarySort(LibrarySort.ALPHABETICAL)
        val shown = restarted.orderedCollections.first()
        restarted.library.reorderCollections(shown.map { it.id })
        restarted.settings.setLibrarySort(LibrarySort.CUSTOM)
        assertEquals(alphabetical, names(restarted))
        shutDown(restarted)
    }

    @Test fun worksInsideACollectionCanBeReordered() = runBlocking {
        val c = container()
        c.start().join()
        val bsb = c.library.collections().first { it.uid == com.canonlibrary.app.data.LibraryTest.BSB }
        val books = c.library.books(bsb.id)
        val jude = books.first { it.name == "Jude" }
        val verse = c.library.findVerse(bsb.id, "Jude", 1, "3")!!
        c.annotations.toggleBookmark(Refs.ref(bsb.uid, bsb.name, verse))

        // Jude first, then the rest in their order
        c.library.reorderBooks(bsb, listOf(jude.id) + books.filter { it.id != jude.id }.map { it.id })
        val reordered = c.library.books(bsb.id)
        assertEquals("Jude", reordered.first().name)
        assertEquals(books.filter { it.id != jude.id }.map { it.name }, reordered.drop(1).map { it.name })
        // positions are renumbered without gaps: reading on from Jude leads into Matthew
        val judeContent = c.library.loadChapter(bsb, "Jude", 1)!!
        assertEquals(null, judeContent.previous)
        assertEquals("Matthew 1", judeContent.next?.title)
        assertEquals(0, judeContent.verses.first().seq)
        val count = bsb.verseCount
        assertEquals("Revelation", c.library.verseBySeq(bsb.id, count - 1)!!.bookName)
        // the bookmark is unchanged and sorts with the new order
        val bookmark = c.annotations.bookmarks().first().single().value.ref
        assertEquals("Jude 1:3", Refs.annotation(bookmark))
        assertEquals(0, bookmark.bookOrdinal)
        assertEquals(2, bookmark.verseSeq)
        shutDown(c)
    }
}
