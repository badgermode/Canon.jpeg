package com.canonlibrary.app.ui

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasScrollAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.OpenVerseRequest
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.ReadingPosition
import com.canonlibrary.app.data.ThemeMode
import com.canonlibrary.app.ui.library.ImportContent
import com.canonlibrary.app.ui.library.ImportState
import com.canonlibrary.app.ui.library.ImportViewModel
import com.canonlibrary.app.ui.theme.CanonTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf

/**
 * Drives the real UI (same root as MainActivity) on a real database with the
 * built-in library, checking behaviour and saving screenshots to
 * app/build/screenshots (with -Proborazzi.test.record=true).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class AppUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var c: AppContainer
    private val requests = MutableStateFlow<OpenVerseRequest?>(null)

    @Before fun setUp() {
        c = TestEnv.withLibrary(context)
    }

    @Composable
    private fun Host() {
        val settings by c.settings.readerSettings.collectAsState(ReaderSettings())
        CanonTheme(settings.themeMode) { CanonRoot(c, requests) { requests.value = null } }
    }

    /**
     * Waits for a condition while letting the app run. Under Robolectric the main
     * looper only runs when drained explicitly, so results that background work
     * posts back to the main thread (database reads, PDF parsing) are processed here.
     */
    private fun await(timeout: Long = 10_000, what: String = "condition", condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (condition()) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(25)
        }
    }

    private fun waitForText(text: String, substring: Boolean = false, timeout: Long = 10_000) {
        try {
            await(timeout, "\"$text\"") {
                compose.onAllNodes(hasText(text, substring = substring, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            println("Timed out waiting for \"$text\". Screen:\n" + compose.onRoot().printToString(maxDepth = 30).take(6000))
            throw AssertionError("Timed out waiting for \"$text\"", e)
        }
    }

    /**
     * Opens a link near the bottom of the home screen. The screen can still be filling in (the
     * collections, the continue-reading preview), which moves the link after it was scrolled to, so the
     * tap is repeated until [expect] appears.
     */
    private fun openFromHome(link: String, expect: String) {
        repeat(3) { attempt ->
            val stillHome = compose.onAllNodes(hasText(link)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasText(expect, substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
            if (stillHome) compose.onNodeWithText(link).performScrollTo().performClick()
            try {
                waitForText(expect, substring = true, timeout = 5_000)
                return
            } catch (e: AssertionError) {
                if (attempt == 2) throw e
            }
        }
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/screenshots/$name.png")

    @Test fun readingJourney() {
        compose.setContent { Host() }
        waitForText("Continue reading")
        waitForText("Evangelion 1", substring = true)
        shot("01-home")

        compose.onNodeWithText("Continue").performClick()
        waitForText("It was the fifteenth year of Tiberius Caesar", substring = true)
        shot("02-reader-true-testament")

        // select a verse: the actions appear
        compose.onNodeWithContentDescription("Verse 2.", substring = true).performClick()
        waitForText("Add note")
        shot("03-verse-actions")
        compose.onNodeWithText("Bookmark").performClick()
        await(5_000) { runBlocking { c.annotations.bookmarks().first().size == 1 } }
        compose.onNodeWithContentDescription("Olive highlight").performClick()
        await(5_000) { runBlocking { c.annotations.highlights().first().size == 1 } }
        val bm = runBlocking { c.annotations.bookmarks().first().single() }
        assertEquals("Evangelion", bm.ref.bookName); assertEquals(1, bm.ref.chapter); assertEquals("2", bm.ref.verseLabel)
        assertEquals(HighlightColor.OLIVE.key, runBlocking { c.annotations.highlights().first().single().value.color })

        // write a note
        compose.onNodeWithText("Add note").performClick()
        waitForText("New note")
        compose.onNodeWithText("Write your note…").performTextInput("He comes down into Galilee.\n\nNot born there.")
        compose.onNodeWithContentDescription("Save note").performClick()
        await(5_000) { runBlocking { c.annotations.notes().first().size == 1 } }
        assertEquals("He comes down into Galilee.\n\nNot born there.", runBlocking { c.annotations.notes().first().single().value.body })
        waitForText("Chapter 1", substring = true)
        shot("04-reader-with-annotations")

        // reading position follows the selected verse
        assertEquals(ReadingPosition(com.canonlibrary.app.data.LibraryTest.EVANGELION, "Evangelion", 1, "2"), runBlocking { c.settings.position.first() })

        // next chapter
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Evangelion 2"))
        compose.onNodeWithText("Evangelion 2").performClick()
        waitForText("Chapter 2", substring = true)
        await(5_000) { runBlocking { c.settings.position.first()?.chapter == 2 } }
    }

    @Test fun widgetLinkOpensPsalmAndPoetryLayout() {
        compose.setContent { Host() }
        waitForText("Continue reading")
        requests.value = OpenVerseRequest("marcionite-psalter-1", "Core Psalms", 23, "4")
        waitForText("Even though I walk through the valley", substring = true)
        waitForText("Psalm 23")
        shot("05-reader-psalter")
        assertEquals(ReadingPosition("marcionite-psalter-1", "Core Psalms", 23, "4"), runBlocking { c.settings.position.first() })
    }

    @Test fun bsbNewTestamentWithPoetryHeadingsAndFootnotes() {
        compose.setContent { Host() }
        waitForText("Continue reading")
        requests.value = OpenVerseRequest(com.canonlibrary.app.data.LibraryTest.BSB, "Matthew", 5, "3")
        waitForText("Blessed are the poor in spirit", substring = true)
        waitForText("Matthew 5")
        waitForText("The Beatitudes", substring = true)
        shot("15-reader-bsb")
        // a verse's footnotes appear in its panel
        compose.onNodeWithContentDescription("Verse 5.", substring = true).performClick()
        waitForText("Footnotes")
        waitForText("exercise strength under", substring = true)
        shot("16-bsb-footnotes")
        assertEquals(ReadingPosition(com.canonlibrary.app.data.LibraryTest.BSB, "Matthew", 5, "5"), runBlocking { c.settings.position.first() })
    }

    @Test fun searchRandomLibraryAndSettings() {
        compose.setContent { Host() }
        waitForText("Continue reading")
        compose.onNodeWithText("Search").performClick()
        compose.onNodeWithText("Word or phrase").performTextInput("doctor")
        waitForText("Evangelion 2:26")
        shot("06-search")
        compose.onNodeWithText("Evangelion 2:26").performClick()
        waitForText("People who are healthy don’t need a doctor", substring = true)
        compose.onNodeWithContentDescription("Back").performClick()

        waitForText("Random verse")
        compose.onNodeWithText("Random verse").performClick()
        waitForText("Read in context")
        shot("07-random-verse")
        compose.onNodeWithContentDescription("Back").performClick()

        waitForText("Library")
        openFromHome("Library", "Installed texts")
        waitForText("The Marcionite Psalter")
        shot("08-library")
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("Your data", substring = true)
        shot("09-settings")
        runBlocking { c.settings.setThemeMode(ThemeMode.DARK) }
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Continue reading")
        compose.onNodeWithText("Continue").performClick()
        // the search result opened Evangelion 2:26, so that is where reading continues
        waitForText("People who are healthy don’t need a doctor", substring = true)
        shot("10-reader-dark")
    }

    @Test fun readingPositionSurvivesARestart() {
        runBlocking { c.settings.setPosition(ReadingPosition(com.canonlibrary.app.data.LibraryTest.LETTERS, "Romans", 8, "3")) }
        compose.setContent { Host() }
        waitForText("Continue reading")
        waitForText("Romans 8:3")
        compose.onNodeWithText("Continue").performClick()
        // reopens Romans 8 scrolled to the saved verse
        waitForText("For what the Law could not do", substring = true)
        waitForText("Romans 8")
    }

    @Test fun importReviewForTheSuppliedPsalterPdf() {
        val vm = ImportViewModel(c)
        val file = TestEnv.resource("pdf/Marcionite_Psalter-1.pdf")
        vm.load(context, Uri.fromFile(file))
        compose.setContent {
            val state by vm.state.collectAsState()
            CanonTheme(ThemeMode.LIGHT) {
                ImportContent(state, onBack = {}, onConfirm = vm::confirm, onRead = {}, onEdit = vm::edit, onUndo = vm::undo)
            }
        }
        try {
            await(60_000) { vm.state.value is ImportState.Review || vm.state.value is ImportState.Failed }
        } catch (e: Throwable) {
            throw AssertionError("import state stuck at ${vm.state.value}", e)
        }
        assertTrue(vm.state.value.toString(), vm.state.value is ImportState.Review)
        waitForText("Sections")
        waitForText("Structure recognised", substring = true)
        shot("11-import-review")
        compose.onNode(hasText("Import") and hasClickAction()).performClick()
        await(15_000) { vm.state.value is ImportState.Done }
        val saved = (vm.state.value as ImportState.Done).collection
        assertEquals(766, saved.verseCount)
        assertTrue(runBlocking { c.library.collections().size } == 5) // added alongside the built-in copy
    }

    /** The Odes of Solomon through the import preview: confidence, works and sections, and one section's blocks. */
    @Test fun odesImportPreview() {
        val vm = ImportViewModel(c)
        vm.loadFile(TestEnv.resource("pdf/Odes_of_Solomon.pdf"))
        compose.setContent {
            val state by vm.state.collectAsState()
            CanonTheme(ThemeMode.LIGHT) {
                ImportContent(state, onBack = {}, onConfirm = vm::confirm, onRead = {}, onEdit = vm::edit, onUndo = vm::undo)
            }
        }
        await(60_000) { vm.state.value is ImportState.Review }
        waitForText("Structure recognised", substring = true)
        waitForText("The Odes of Solomon")
        shot("17-import-odes")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Ode 5"))
        compose.onNodeWithText("Ode 5").performClick()
        waitForText("Heading as printed", substring = true)
        shot("18-import-section")
    }

    /** An imported work with named sections: the reader's heading, verse numbers as printed, and the section picker. */
    @Test fun readingAnImportedOde() {
        val r = c.documents.readFile(TestEnv.resource("pdf/Odes_of_Solomon.pdf"), "Odes_of_Solomon.pdf")
        val saved = runBlocking { c.writer.write(r.draft.toParsed(r.id), "pdf", "Odes_of_Solomon.pdf", r.id) }
        compose.setContent { Host() }
        waitForText("Continue reading")
        requests.value = OpenVerseRequest(saved.uid, "The Odes of Solomon", 1, null)
        waitForText("The Lord is on my head like a crown", substring = true)
        waitForText("Ode 1")
        shot("19-reader-odes")
        compose.onNodeWithContentDescription("Choose").performClick()
        waitForText("Work", substring = false)
        waitForText("Ode 2")
        shot("20-picker-odes")
    }

    @Test fun libraryWithItsOrder() {
        compose.setContent { Host() }
        waitForText("Library")
        openFromHome("Library", "Long-press a text")
        waitForText("27 books · 260 chapters", substring = true)
        shot("21-library-order")
    }

    /** 1.3.2: collections are listed on the home screen; one opens to show its texts, and a text opens on a tap. */
    @Test fun collectionsOnTheHomeScreenOpenTheirTexts() {
        // "Marcionite texts" is made on installation; the user adds "Bible"
        runBlocking { c.groups.create("Bible", listOf(com.canonlibrary.app.data.LibraryTest.BSB)) }
        compose.setContent { Host() }
        waitForText("Marcionite texts")
        waitForText("2 texts")
        waitForText("1 text")
        compose.onNodeWithText("Marcionite texts").performClick()
        waitForText("Letters")
        shot("22-home-collections")
        compose.onNode(hasText("Letters") and hasClickAction()).performClick()
        waitForText("Galatians 1", substring = true)
        assertEquals(com.canonlibrary.app.data.LibraryTest.LETTERS, runBlocking { c.settings.position.first() }!!.collectionUid)
    }

    /** 1.3.2: the Library lists the collections with their texts, under the installed texts. */
    @Test fun theLibraryListsTheCollections() {
        compose.setContent { Host() }
        waitForText("Library")
        openFromHome("Library", "Installed texts")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("New collection"))
        waitForText("Evangelion · Letters")
        shot("23-library-collections")
    }

}
