package com.canonlibrary.app.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.glance.testing.unit.hasContentDescription
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetCardTest {
    private val sample = DailyVerse(
        date = "2026-12-01",
        collectionUid = "marcionite-psalter-1",
        collectionName = "The Marcionite Psalter",
        bookName = "Core Psalms",
        chapter = 23,
        verseLabel = "1",
        reference = "Core Psalms 23:1",
        text = "The LORD is my shepherd;\nI shall lack nothing.",
    )

    @Test fun cardShowsVerseReferenceAndRefresh() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        setAppWidgetSize(DpSize(320.dp, 170.dp))
        provideComposable { DailyVerseCard(sample) }
        onNode(hasText("The LORD is my shepherd;\nI shall lack nothing.")).assertExists()
        onNode(hasText("— Core Psalms 23:1")).assertExists()
        onNode(hasText("The Marcionite Psalter")).assertExists()
        onNode(hasContentDescription("New verse")).assertExists()
    }

    @Test fun fittingShrinksLongVersesAndKeepsShortOnesLarge() {
        val (shortSize, _) = fitText("Jesus wept.", 304f, 70f)
        val long = "Whoever listens to you listens to me. Whoever rejects you rejects me. And whoever rejects me rejects the one who sent me."
        val (longSize, lines) = fitText(long, 304f, 70f)
        org.junit.Assert.assertTrue(shortSize > longSize)
        org.junit.Assert.assertTrue(lines >= 3)
        org.junit.Assert.assertTrue(longSize >= 12f)
    }

    @Test fun cardBeforeLibraryIsReady() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        setAppWidgetSize(DpSize(250.dp, 110.dp))
        provideComposable { DailyVerseCard(null) }
        onNode(hasText("Open Gospel to prepare your library.")).assertExists()
    }
}
