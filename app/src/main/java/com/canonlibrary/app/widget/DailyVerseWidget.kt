package com.canonlibrary.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontStyle
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.ColorFilter
import com.canonlibrary.app.MainActivity
import com.canonlibrary.app.R
import com.canonlibrary.app.appContainer
import kotlinx.coroutines.flow.first

/** Home-screen card showing the verse of the day. */
class DailyVerseWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.appContainer
        container.ready.first { it }
        val initial = runCatching { container.dailyVerse.ensureToday() }.getOrNull()
        provideContent {
            val verse by container.dailyVerse.flow.collectAsState(initial)
            DailyVerseCard(verse)
        }
    }

    companion object {

        fun openIntent(context: Context, verse: DailyVerse?): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_VERSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (verse != null) {
                    putExtra(MainActivity.EXTRA_COLLECTION, verse.collectionUid)
                    putExtra(MainActivity.EXTRA_BOOK, verse.bookName)
                    putExtra(MainActivity.EXTRA_CHAPTER, verse.chapter)
                    putExtra(MainActivity.EXTRA_VERSE, verse.verseLabel)
                }
            }
    }

}

private val Ink = ColorProvider(day = Color(0xFF2B2622), night = Color(0xFFEAE2D3))
private val Muted = ColorProvider(day = Color(0xFF7A6A58), night = Color(0xFFB4A58F))
private val Accent = ColorProvider(day = Color(0xFF7A5A3C), night = Color(0xFFC9A77F))

/** The widget's card: today's verse, its reference, and a small refresh button. */
@Composable
fun DailyVerseCard(verse: DailyVerse?) {
    run {
        val context = LocalContext.current
        val size = LocalSize.current
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(R.drawable.widget_background))
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .clickable(actionStartActivity(DailyVerseWidget.openIntent(context, verse))),
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "GOSPEL  ·  DAILY VERSE",
                    style = TextStyle(color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Serif),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Image(
                    provider = ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "New verse",
                    colorFilter = ColorFilter.tint(Muted),
                    modifier = GlanceModifier.size(22.dp).padding(2.dp)
                        .clickable(actionRunCallback<RefreshDailyVerseAction>())
                        .semantics { contentDescription = "New verse" },
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            if (verse == null) {
                Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.CenterStart) {
                    Text(
                        text = "Open Gospel to prepare your library.",
                        style = TextStyle(color = Ink, fontSize = 15.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
                    )
                }
                return@Column
            }
            // In small sizes the collection name is left out to give the verse more room.
            val compact = size.height.value < 140f
            val textWidth = (size.width.value - 36f).coerceAtLeast(80f)
            val textHeight = (size.height.value - if (compact) 76f else 90f).coerceAtLeast(20f)
            val (fontSize, maxLines) = fitText(verse.text, textWidth, textHeight)
            Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.CenterStart) {
                Text(
                    text = verse.text,
                    maxLines = maxLines,
                    style = TextStyle(color = Ink, fontSize = fontSize.sp, fontFamily = FontFamily.Serif),
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            Text(
                text = "— ${verse.reference}",
                maxLines = 1,
                style = TextStyle(color = Accent, fontSize = 12.sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.End),
                modifier = GlanceModifier.fillMaxWidth(),
            )
            if (!compact) Text(
                text = verse.collectionName,
                maxLines = 1,
                style = TextStyle(color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, textAlign = TextAlign.End),
                modifier = GlanceModifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Chooses the largest font size (12–21sp) at which the whole verse should fit in the
 * space available, so the complete verse is shown whenever it reasonably can be.
 * Returns the size and the number of lines that fit (longer text ends with "…").
 */
internal fun fitText(text: String, width: Float, height: Float): Pair<Float, Int> {
    val lineHeight = 1.3f
    val averageCharWidth = 0.5f // in ems, for a serif text face
    var size = 21f
    while (size > 12f) {
        val perLine = (width / (size * averageCharWidth)).coerceAtLeast(8f)
        val needed = text.split('\n').sumOf { line -> kotlin.math.ceil(line.length.coerceAtLeast(1) * 1.08f / perLine).toInt() }
        val available = (height / (size * lineHeight)).toInt()
        if (needed <= available) break
        size -= 0.5f
    }
    size = size.coerceAtLeast(12f)
    return size to (height / (size * lineHeight)).toInt().coerceAtLeast(1)
}

/** The widget's refresh button: picks a new verse for today. */
class RefreshDailyVerseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val container = context.appContainer
        container.ready.first { it }
        container.dailyVerse.refresh()
        DailyVerseWidget().updateAll(context)
    }
}

class DailyVerseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyVerseWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        DailyVerseScheduler.schedule(context)
    }
}
