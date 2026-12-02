package com.canonlibrary.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.LibraryTest.Companion.EVANGELION
import com.canonlibrary.app.data.LibraryTest.Companion.LETTERS
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.JsonImporter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The collection the app makes for the user (1.3.2): "Marcionite texts", holding Evangelion and Letters. */
@RunWith(AndroidJUnit4::class)
class DefaultCollectionTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun aNewInstallationHasMarcioniteTexts() = runBlocking {
        val c = TestEnv.withLibrary(context)
        val g = c.textGroups.first().single()
        assertEquals("Marcionite texts", g.name)
        assertEquals("g-marcionite-texts", g.uid)
        assertEquals(setOf(EVANGELION, LETTERS), g.memberUids)
        // in the library's order
        val order = c.orderedCollections.first().map { it.uid }
        assertEquals(order.filter { it == EVANGELION || it == LETTERS }, g.texts.map { it.uid })
    }

    @Test fun itIsMadeOnceAndChangesAreKept() = runBlocking {
        val c = TestEnv.withLibrary(context)
        val g = c.textGroups.first().single()
        c.groups.rename(g.id, "True Testament")
        c.start().join() // the next start
        assertEquals(listOf("True Testament"), c.textGroups.first().map { it.name })
        // deleted, it does not come back
        c.groups.delete(g.id)
        c.start().join()
        assertEquals(emptyList<TextGroup>(), c.textGroups.first())
    }

    @Test fun anUpdateFromAnEarlierVersionGetsItToo() = runBlocking {
        // an installation from before 1.3.2: the texts are there, no collection was ever made
        val c = TestEnv.container(context)
        for (name in listOf("true-testament-evangelion.json", "true-testament-letters.json")) {
            val parsed = JsonImporter.parse(context.assets.open("library/$name").bufferedReader().use { it.readText() })
            c.writer.write(parsed, SourceType.BUNDLED, parsed.meta.source, parsed.meta.id)
            c.settings.markBundledOffered(parsed.meta.id!!)
        }
        assertTrue(c.textGroups.first().isEmpty())
        c.start().join()
        val g = c.textGroups.first().single()
        assertEquals("Marcionite texts", g.name)
        assertEquals(listOf("Evangelion", "Letters"), g.texts.map { it.name })
    }

    @Test fun withNeitherTextInstalledItWaitsUntilOneIs() = runBlocking {
        val c = TestEnv.withLibrary(context)
        // simulate an installation where both texts had been removed before the collection was offered
        val fresh = TestEnv.container(context)
        assertEquals(0, fresh.bundled.installDefaultGroups(fresh.groups))
        assertTrue(fresh.textGroups.first().isEmpty())
        assertTrue(EVANGELION in c.textGroups.first().single().memberUids)
    }
}
