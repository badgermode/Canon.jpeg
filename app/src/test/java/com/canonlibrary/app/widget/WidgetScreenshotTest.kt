package com.canonlibrary.app.widget

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the real widget card through RemoteViews (as a launcher does) and saves pictures of it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xxhdpi")
class WidgetScreenshotTest {
    private class Preview(private val verse: DailyVerse) : GlanceAppWidget() {
        override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent { DailyVerseCard(verse) }
    }

    private val verse = DailyVerse(
        date = "2026-12-01", collectionUid = "true-testament-v7.6-evangelion", collectionName = "Evangelion",
        bookName = "Evangelion", chapter = 6, verseLabel = "28",
        reference = "Evangelion 6:28",
        text = "Whoever listens to you listens to me. Whoever rejects you rejects me. And whoever rejects me rejects the one who sent me.",
    )

    @OptIn(ExperimentalGlanceApi::class)
    private fun render(context: Context, name: String, wDp: Int, hDp: Int) {
        val rv = runBlocking { Preview(verse).compose(context, size = DpSize(wDp.dp, hDp.dp)) }
        val parent = FrameLayout(context)
        val view = rv.apply(context, parent)
        val density = context.resources.displayMetrics.density
        val w = (wDp * density).toInt(); val h = (hDp * density).toInt()
        val frame = FrameLayout(context).apply {
            setBackgroundColor(if (name.contains("dark")) 0xFF0E0E0E.toInt() else 0xFFB9C3B0.toInt())
            setPadding(40, 40, 40, 40)
            addView(view, FrameLayout.LayoutParams(w, h))
        }
        frame.measure(View.MeasureSpec.makeMeasureSpec(w + 80, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h + 80, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, w + 80, h + 80)
        // Draw for real (Robolectric native graphics) and save as PNG.
        val bmp = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        frame.draw(Canvas(bmp))
        val out = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        check(out.length() > 1000) { "widget image was not written" }
    }

    @Test fun widgetLight() = render(ApplicationProvider.getApplicationContext(), "12-widget", 340, 170)

    @Test fun widgetSmall() = render(ApplicationProvider.getApplicationContext(), "14-widget-small", 260, 120)

    @Test fun widgetDark() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val cfg = Configuration(base.resources.configuration).apply { uiMode = Configuration.UI_MODE_NIGHT_YES or (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) }
        render(base.createConfigurationContext(cfg), "13-widget-dark", 340, 170)
    }
}
