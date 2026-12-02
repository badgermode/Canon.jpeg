package com.canonlibrary.app.ui

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.OpenVerseRequest
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.ThemeMode
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.ui.theme.CanonTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Test K: the Study tab in the real UI, on the real Study data: the Study home, Genesis 1 in Hebrew
 * (right to left), the word sheet, Psalm 3's title, Daniel's Aramaic, John 1 in Greek with a bookmark,
 * John 8:1 without Greek, and search by Strong's number. Screenshots go to app/build/screenshots.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class StudyUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var c: AppContainer
    private val requests = MutableStateFlow<OpenVerseRequest?>(null)

    @Before fun setUp() {
        c = TestEnv.withLibrary(context)
        runBlocking { c.studyLibrary.installIfNeeded() }
    }

    @Composable
    private fun Host() {
        val settings by c.settings.readerSettings.collectAsState(ReaderSettings())
        CanonTheme(settings.themeMode) { CanonRoot(c, requests) { requests.value = null } }
    }

    private fun await(timeout: Long = 15_000, what: String = "condition", condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (condition()) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(25)
        }
    }

    private fun waitForText(text: String, substring: Boolean = false, timeout: Long = 15_000) {
        try {
            await(timeout, "\"$text\"") {
                compose.onAllNodes(hasText(text, substring = substring, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            println("Timed out waiting for \"$text\". Screen:\n" + compose.onRoot().printToString(maxDepth = 30).take(6000))
            throw e
        }
    }

    private fun waitForDescription(text: String) = await(what = "description \"$text\"") {
        compose.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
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

    private fun open(uid: String, book: String, chapter: Int, verse: String? = null) {
        requests.value = OpenVerseRequest(uid, book, chapter, verse)
    }

    @Test fun studyJourney() {
        compose.setContent { Host() }
        waitForText("Continue reading")
        val mainText = runBlocking { c.settings.currentCollectionUid.first() }
        val mainPosition = runBlocking { c.settings.position.first() }

        // the home screen's Study link opens the Study home with both texts
        openFromHome("Study", "Greek New Testament")
        waitForText("Begin at Genesis 1")
        shot("30-study-home")

        // Genesis 1 in Hebrew, word by word, with the BSB beneath
        compose.onAllNodes(hasText("Open")).onFirst().performClick()
        waitForText("In the beginning God created the heavens and the earth.", substring = true)
        waitForDescription("בְּרֵאשִׁית, rêʼshîyth, in the beginning")
        shot("31-study-genesis-1")

        // tap a word: its meaning, grammar, BSB renderings and other verses
        compose.onAllNodes(hasContentDescription("אֱלֹהִים", substring = true)).onFirst().performClick()
        waitForText("Strong's H430")
        waitForText("Noun, masculine, plural, absolute")
        waitForText("Translated in the BSB as")
        shot("32-study-word-sheet")
        // a verse in the sheet opens there (and closes the sheet)
        compose.onAllNodes(hasText("Genesis 1:2")).onFirst().performScrollTo().performClick()
        waitForText("Now the earth was formless and void", substring = true)

        // Psalm 3: the title is a block of its own, with its Hebrew words, and no verse number
        open(StudyTexts.HEBREW.uid, "Psalms", 3)
        waitForText("A Psalm of David, when he fled from his son Absalom", substring = true)
        waitForDescription("מִזְמוֹר")
        shot("33-study-psalm-3-title")

        // Daniel 2:4: the words after "Aramaic" are Aramaic
        open(StudyTexts.HEBREW.uid, "Daniel", 2, "4")
        waitForText("Then the astrologers answered the king in Aramaic", substring = true)
        waitForDescription("מַלְכָּא")
        compose.onAllNodes(hasContentDescription("מַלְכָּא", substring = true)).onFirst().performClick()
        waitForText("Grammar · Aramaic")
        shot("34-study-daniel-aramaic")
        // the Aramaic word for "king" first occurs in Ezra's Aramaic letters; that verse opens from the sheet
        compose.onAllNodes(hasText("Ezra 4:", substring = true)).onFirst().performScrollTo().performClick()
        waitForText("Ezra 4", substring = true)

        // John 1 in Greek; bookmark verse 1 through the usual verse actions
        open(StudyTexts.GREEK.uid, "John", 1)
        waitForText("In the beginning was the Word, and the Word was with God, and the Word was God.", substring = true)
        waitForDescription("λόγος,, lógos, word")
        shot("35-study-john-1")
        compose.onNodeWithContentDescription("Verse 1. In the beginning was the Word", substring = true).performClick()
        waitForText("Add note")
        compose.onNodeWithText("Bookmark").performClick()
        await(what = "bookmark") { runBlocking { c.annotations.bookmarks().first() }.any { it.ref.collectionUid == StudyTexts.GREEK.uid } }
        val bookmark = runBlocking { c.annotations.bookmarks().first() }.single { it.ref.collectionUid == StudyTexts.GREEK.uid }
        assertFalse(bookmark.orphaned)
        assertEquals("John", bookmark.ref.bookName)
        assertEquals("1", bookmark.ref.verseLabel)

        // John 8:1 is in the BSB but not in the SBL Greek text
        open(StudyTexts.GREEK.uid, "John", 8, "1")
        waitForText("No Greek words", substring = true)
        shot("36-study-john-8-no-greek")

        // search by Strong's number from the Study reader
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithText("Word, Strong's number or English").performTextInput("G3056")
        waitForText("318 verses")
        waitForText("Matthew 5:32") // the first verse with λόγος, in reading order
        shot("37-study-search-strong")

        // reading in Study changed neither the main reader's text nor its position
        assertEquals(mainText, runBlocking { c.settings.currentCollectionUid.first() })
        assertEquals(mainPosition, runBlocking { c.settings.position.first() })
        assertTrue(runBlocking { c.settings.studyPosition(StudyTexts.GREEK.uid).first() }?.bookName == "John")
    }

    @Test fun studyInDarkThemeAndSources() {
        runBlocking { c.settings.setThemeMode(ThemeMode.DARK) }
        compose.setContent { Host() }
        waitForText("Continue reading")
        open(StudyTexts.HEBREW.uid, "Genesis", 1)
        waitForText("In the beginning God created the heavens and the earth.", substring = true)
        shot("38-study-genesis-dark")
        // the Study home lists the sources; the screen credits every layer of the data
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Continue reading")
        openFromHome("Study", "Sources and licences")
        compose.onNodeWithText("Sources and licences").performScrollTo().performClick()
        waitForText("Open Scriptures Hebrew Bible", substring = true)
        waitForText("MorphGNT", substring = true)
        waitForText("Bíblia Interlinear", substring = true)
        shot("39-sources-and-licences")
    }
}
