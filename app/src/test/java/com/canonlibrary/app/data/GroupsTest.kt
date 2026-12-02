package com.canonlibrary.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.TestEnv
import com.canonlibrary.app.data.LibraryTest.Companion.BSB
import com.canonlibrary.app.data.LibraryTest.Companion.EVANGELION
import com.canonlibrary.app.data.LibraryTest.Companion.LETTERS
import com.canonlibrary.app.data.LibraryTest.Companion.PSALTER
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The user's own collections of texts (1.3.2). */
@RunWith(AndroidJUnit4::class)
class GroupsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var c: AppContainer

    @Before fun setUp() {
        c = TestEnv.withLibrary(context)
        // start from no collections: the default one ("Marcionite texts") is tested in DefaultCollectionTest
        runBlocking { c.textGroups.first().forEach { c.groups.delete(it.id) } }
    }

    private fun groups() = runBlocking { c.textGroups.first() }
    private fun names(g: TextGroup) = g.texts.map { it.name }

    @Test fun makeRenameChangeAndDeleteACollection() = runBlocking {
        val tt = c.groups.create("  True Testament ", listOf(LETTERS, EVANGELION))
        assertEquals("True Testament", tt.name)
        val g = groups().single()
        // texts are listed in the library's order, not the order they were ticked
        val libraryOrder = c.orderedCollections.first().map { it.uid }
        assertEquals(libraryOrder.filter { it in setOf(EVANGELION, LETTERS) }, g.texts.map { it.uid })

        c.groups.rename(g.id, "The True Testament")
        c.groups.setTexts(g.id, listOf(EVANGELION, LETTERS, PSALTER))
        val edited = groups().single()
        assertEquals("The True Testament", edited.name)
        assertEquals(setOf(EVANGELION, LETTERS, PSALTER), edited.memberUids)

        // a second collection; a text can be in several
        c.groups.create("Bibles", listOf(BSB, EVANGELION))
        assertEquals(listOf("The True Testament", "Bibles"), groups().map { it.name })

        // deleting a collection leaves its texts in the library
        c.groups.delete(edited.id)
        assertEquals(listOf("Bibles"), groups().map { it.name })
        assertEquals(4, c.library.collections().size)
    }

    @Test fun aTextsCollectionsCanBeChosenFromTheText() = runBlocking {
        val a = c.groups.create("A", emptyList())
        val b = c.groups.create("B", listOf(BSB))
        c.groups.setGroupsOf(EVANGELION, setOf(a.id, b.id))
        assertEquals(setOf(EVANGELION), groups().first { it.name == "A" }.memberUids)
        assertEquals(setOf(BSB, EVANGELION), groups().first { it.name == "B" }.memberUids)
        c.groups.setGroupsOf(EVANGELION, setOf(b.id))
        assertEquals(emptyList<String>(), names(groups().first { it.name == "A" }))
        assertEquals(setOf(BSB, EVANGELION), groups().first { it.name == "B" }.memberUids)
    }

    @Test fun aRemovedTextLeavesTheCollectionAndComesBackWhenReinstalled() = runBlocking {
        c.groups.create("True Testament", listOf(EVANGELION, LETTERS))
        val letters = c.library.collection(LETTERS)!!
        c.library.deleteCollection(letters.id)
        val g = groups().single()
        assertEquals(listOf("Evangelion"), names(g))
        assertTrue(LETTERS in g.memberUids)
        // reinstalling the built-in text (same identifier) puts it back in the collection
        val asset = c.bundled.available().first { it.id == LETTERS }.asset
        c.bundled.install(asset)
        assertEquals(setOf("Evangelion", "Letters"), names(groups().single()).toSet())
    }

    @Test fun collectionsFollowTheLibraryOrderAndItsSortModes() = runBlocking {
        c.groups.create("All", listOf(BSB, PSALTER, EVANGELION, LETTERS))
        c.settings.setLibrarySort(LibrarySort.ALPHABETICAL)
        val alphabetical = names(groups().single())
        assertEquals(alphabetical.sortedWith(String.CASE_INSENSITIVE_ORDER), alphabetical)
        c.settings.setLibrarySort(LibrarySort.CUSTOM)
        val custom = c.library.collections().reversed().map { it.id }
        c.library.reorderCollections(custom)
        assertEquals(c.orderedCollections.first().map { it.name }, names(groups().single()))
    }
}
