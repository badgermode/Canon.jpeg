package com.canonlibrary.app.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.data.ThemeMode
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.ui.library.GroupEditorDialog
import com.canonlibrary.app.ui.theme.CanonTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The dialog that makes or edits a collection (1.3.2): a name, and the texts ticked in it.
 *
 * Runs on Robolectric's default screen: with a phone's display configuration (Pixel 5 or 7), a text
 * field inside a dialog window never lets Robolectric become idle (any such dialog, the Library's
 * Rename dialog included), which is a quirk of the test environment rather than of the app.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionDialogTest {
    @get:Rule val compose = createComposeRule()

    private fun text(id: Long, uid: String, name: String) = CollectionEntity(
        id = id, uid = uid, name = name, abbreviation = null, language = "en", edition = null, description = null,
        sourceName = null, sourceType = "bundled", importedAt = 1, bookCount = 1, chapterCount = 1, verseCount = 1,
    )

    private val texts = listOf(text(1, "bsb", "New Testament (BSB)"), text(2, "ev", "Evangelion"), text(3, "lt", "Letters"))

    @Test fun nameAndTicksAreSavedAndDuplicateNamesRefused() {
        var saved: Pair<String, List<String>>? = null
        compose.setContent {
            CanonTheme(ThemeMode.LIGHT) {
                GroupEditorDialog(
                    title = "New collection", confirmLabel = "Make collection", initialName = "", texts = texts,
                    initiallySelected = emptySet(), takenNames = setOf("bible"),
                    onConfirm = { name, uids -> saved = name to uids }, onDismiss = {},
                )
            }
        }
        // nothing to save until it has a name, and not a name already used
        compose.onNodeWithText("Make collection").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Bible")
        compose.onNodeWithText("You already have a collection with this name.").assertExists()
        compose.onNodeWithText("Make collection").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("  True Testament ")
        compose.onNodeWithText("Make collection").assertIsEnabled()
        // tick two texts (in any order: they are saved in the list's order)
        compose.onNodeWithText("Letters").performClick()
        compose.onNodeWithText("Evangelion").performClick()
        compose.mainClock.advanceTimeBy(500) // let the check marks finish drawing
        compose.onRoot().captureRoboImage("build/screenshots/24-new-collection.png")
        compose.onNodeWithText("Make collection").performClick()
        assertEquals("True Testament" to listOf("ev", "lt"), saved)
    }

    @Test fun editingStartsFromTheCollection() {
        var saved: Pair<String, List<String>>? = null
        compose.setContent {
            CanonTheme(ThemeMode.LIGHT) {
                GroupEditorDialog(
                    title = "Edit collection", confirmLabel = "Save", initialName = "True Testament", texts = texts,
                    initiallySelected = setOf("ev", "lt"), takenNames = emptySet(),
                    onConfirm = { name, uids -> saved = name to uids }, onDismiss = {},
                )
            }
        }
        compose.onNode(hasText("True Testament") and hasSetTextAction()).assertExists()
        compose.onNodeWithText("Letters").performClick() // untick
        compose.onNodeWithText("Save").performClick()
        assertEquals("True Testament" to listOf("ev"), saved)
    }
}
