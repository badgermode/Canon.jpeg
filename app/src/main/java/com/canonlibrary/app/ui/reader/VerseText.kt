package com.canonlibrary.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.canonlibrary.app.R
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.ReadingFont
import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.ui.theme.readingFontFamily

/** Size actually used for verse text (EB Garamond has a small x-height, so it is set a little larger). */
fun effectiveFontSize(settings: ReaderSettings): TextUnit =
    (if (settings.font == ReadingFont.GARAMOND) settings.fontSizeSp * 1.12f else settings.fontSizeSp).sp

fun readingStyle(settings: ReaderSettings, color: Color): TextStyle {
    val size = effectiveFontSize(settings)
    return TextStyle(
        fontFamily = readingFontFamily(settings.font),
        fontSize = size,
        lineHeight = (size.value * settings.lineSpacing).sp,
        // Keep the full line spacing at paragraph edges too, so the separate lines of a
        // poem are spaced exactly like the wrapped lines of prose.
        lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None),
        color = color,
    )
}

private const val NOTE_ICON = "note"
private const val BOOKMARK_ICON = "bookmark"

@Composable
fun VerseItem(
    verse: VerseEntity,
    settings: ReaderSettings,
    highlight: HighlightColor?,
    bookmarked: Boolean,
    noteCount: Int,
    selected: Boolean,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val extras = LocalCanonColors.current
    val scheme = MaterialTheme.colorScheme
    val textColor = scheme.onBackground
    val family = readingFontFamily(settings.font)
    val fontSize = effectiveFontSize(settings)

    // unnumbered paragraphs and stanzas are set apart a little, since no number marks where they begin
    val gap = when {
        verse.printedLabel != null -> 0.dp
        verse.kind == BlockKind.STANZA -> 7.dp
        else -> 4.dp
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = gap)) {
        val heading = verse.heading
        if (settings.showHeadings && heading != null) {
            Text(
                heading,
                style = TextStyle(
                    fontFamily = family,
                    fontSize = (fontSize.value * 0.86f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                    lineHeight = (fontSize.value * 1.25f).sp,
                ),
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 4.dp),
            )
        }
        val background = when {
            selected -> extras.selected
            highlight != null -> extras.highlight.getValue(highlight)
            focused -> extras.selected.copy(alpha = 0.65f)
            else -> Color.Transparent
        }
        val text = remember(verse.id, settings, bookmarked, noteCount, extras) {
            buildVerse(verse, settings, bookmarked, noteCount, extras.verseNumber, extras.muted)
        }
        val inline = remember(fontSize) {
            val ph = Placeholder(width = 0.95.em, height = 0.95.em, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)
            mapOf(
                NOTE_ICON to InlineTextContent(ph) {
                    Box(Modifier.fillMaxSize()) { CIcon(R.drawable.ic_note, "Has a note", Modifier.fillMaxSize(), tint = extras.muted) }
                },
                BOOKMARK_ICON to InlineTextContent(ph) {
                    Box(Modifier.fillMaxSize()) { CIcon(R.drawable.ic_bookmark_filled, "Bookmarked", Modifier.fillMaxSize(), tint = extras.muted) }
                },
            )
        }
        Text(
            text = text,
            inlineContent = inline,
            style = readingStyle(settings, textColor),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(background)
                .clickable(onClick = onClick)
                .semantics { contentDescription = (verse.printedLabel?.let { "Verse $it. " } ?: "") + verse.text }
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
        val tags = verse.tags
        if (settings.showMarkers && tags != null) {
            Text(
                tags,
                style = TextStyle(
                    fontFamily = family,
                    fontSize = (fontSize.value * 0.66f).sp,
                    fontStyle = FontStyle.Italic,
                    color = extras.muted,
                    lineHeight = (fontSize.value * 0.95f).sp,
                ),
                modifier = Modifier.padding(start = 24.dp, end = 6.dp, bottom = 4.dp),
            )
        }
    }
}

/**
 * Builds the verse paragraph(s). Poetry (lines separated by newlines) is set with
 * hanging indents: continuation lines are indented, and a line that wraps on a
 * narrow screen is indented further, so the poem's own line breaks stay visible.
 */
private fun buildVerse(
    verse: VerseEntity,
    settings: ReaderSettings,
    bookmarked: Boolean,
    noteCount: Int,
    numberColor: Color,
    muted: Color,
): AnnotatedString = buildAnnotatedString {
    val lines = verse.text.split('\n')
    val poetic = lines.size > 1
    lines.forEachIndexed { i, line ->
        val indent = when {
            !poetic -> TextIndent()
            i == 0 -> TextIndent(firstLine = 0.sp, restLine = 2.4.em)
            else -> TextIndent(firstLine = 1.2.em, restLine = 2.4.em)
        }
        withStyle(ParagraphStyle(textIndent = indent)) {
            // only a number the document printed is shown; unnumbered blocks have none
            val number = verse.printedLabel
            if (i == 0 && number != null) {
                withStyle(SpanStyle(color = numberColor, fontSize = 0.62.em, baselineShift = BaselineShift(0.32f), fontWeight = FontWeight.Medium, fontFamily = FontFamily.Serif)) {
                    append(number)
                }
                append(" ")
            }
            append(line)
            if (i == lines.lastIndex) {
                val marker = verse.marker
                if (settings.showMarkers && marker != null) {
                    append(" ")
                    withStyle(SpanStyle(color = muted, fontSize = 0.7.em, fontStyle = FontStyle.Italic)) { append(marker.replace(' ', '\u00A0')) }
                }
                if (noteCount > 0) { append(" "); appendInlineContent(NOTE_ICON, "[note]") }
                if (bookmarked) { append(" "); appendInlineContent(BOOKMARK_ICON, "[bookmark]") }
            }
        }
    }
}
