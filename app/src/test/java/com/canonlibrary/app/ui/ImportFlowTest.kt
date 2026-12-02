package com.canonlibrary.app.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.importer.analysis.Numbering
import com.canonlibrary.app.ui.library.ImportState
import com.canonlibrary.app.ui.library.ImportViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * The import flow in the view model: reading in the background with progress, cancelling,
 * failing, correcting the structure (with undo) and saving. A cancelled or failed import leaves
 * nothing in the library.
 */
@RunWith(AndroidJUnit4::class)
class ImportFlowTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var c: AppContainer

    @Before fun setUp() {
        c = TestEnv.container(context)
    }

    private fun await(what: String, timeout: Long = 60_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(10)
        }
    }

    private fun count() = runBlocking { c.library.collections().size }

    @Test fun cancellingStopsReadingAndAddsNothing() {
        val vm = ImportViewModel(c)
        // a long PDF (40 pages and more), so that reading is still going on when it is cancelled
        vm.loadFile(TestEnv.resource("pdf/true-testament-v7.6-print-with-greek.pdf"))
        await("progress") { (vm.state.value as? ImportState.Reading)?.done?.let { it > 0 } == true }
        val progress = vm.state.value as ImportState.Reading
        assertTrue(progress.total > progress.done)
        vm.cancel()
        assertEquals(ImportState.Cancelled, vm.state.value)
        Thread.sleep(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(ImportState.Cancelled, vm.state.value)
        assertEquals(0, count())
    }

    @Test fun aDamagedFileFailsWithAnExplanationAndAddsNothing() {
        val vm = ImportViewModel(c)
        val f = File.createTempFile("broken", ".epub").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(200) { (it * 7).toByte() }) }
        vm.loadFile(f, "broken.epub")
        await("the failure") { vm.state.value is ImportState.Failed }
        val failed = vm.state.value as ImportState.Failed
        assertTrue(failed.message, failed.message.isNotBlank())
        assertEquals(0, count())
    }

    @Test fun correctionsWithUndoThenSave() {
        val vm = ImportViewModel(c)
        vm.loadFile(TestEnv.resource("pdf/Odes_of_Solomon.pdf"))
        await("the preview") { vm.state.value is ImportState.Review }
        val review = { vm.state.value as ImportState.Review }
        assertEquals(42, review().draft.sectionCount)

        // rename a section, switch to paragraphs, then undo the switch
        vm.edit { it.renameSection(0, 0, "Ode 1. The Crown") }
        await("the rename") { review().history.size == 1 }
        assertEquals("The Crown", review().draft.works[0].sections[0].title)
        vm.edit { it.setNumbering(0, Numbering.PARAGRAPHS) }
        await("paragraphs") { review().draft.works[0].numbering == Numbering.PARAGRAPHS }
        assertEquals(0, review().draft.numberedCount)
        vm.undo()
        await("undo") { review().draft.works[0].numbering == Numbering.VERSES }
        assertEquals(503, review().draft.numberedCount)
        assertEquals("The Crown", review().draft.works[0].sections[0].title)

        // merge two sections, and undo
        vm.edit { it.mergeWithNext(0, 0) }
        await("merge") { review().draft.sectionCount == 41 }
        vm.undo()
        await("undo merge") { review().draft.sectionCount == 42 }

        vm.confirm("Odes of Solomon (Harris)", "OdesSol")
        await("saving") { vm.state.value is ImportState.Done }
        val saved = (vm.state.value as ImportState.Done).collection
        assertEquals("Odes of Solomon (Harris)", saved.name)
        assertEquals("OdesSol", saved.abbreviation)
        assertEquals("pdf", saved.sourceType)
        assertEquals(42, saved.chapterCount)
        assertEquals(505, saved.verseCount)
        runBlocking {
            val ch = c.library.chapters(c.library.books(saved.id).single().id).first()
            assertEquals("The Crown", ch.title)
        }
        assertEquals(1, count())
    }
}
