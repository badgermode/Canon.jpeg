package com.canonlibrary.app.ui.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.StudyWordEntity
import com.canonlibrary.app.data.db.VerseEntity
import com.canonlibrary.app.data.db.VerseWithContext
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.study.StudyWord
import com.canonlibrary.app.study.WordDetail
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.reader.VerseItem
import com.canonlibrary.app.ui.reader.effectiveFontSize
import com.canonlibrary.app.ui.theme.Garamond
import com.canonlibrary.app.ui.theme.HebrewSerif
import com.canonlibrary.app.ui.theme.LocalCanonColors

/** What the reader needs to show a section of a Study text. */
data class StudyView(
    val text: StudyTexts.Text,
    val words: Map<Long, List<StudyWord>>,
    val display: SettingsRepository.StudyDisplay,
    val onWord: (StudyWordEntity) -> Unit,
)

fun originalFont(text: StudyTexts.Text): FontFamily = if (text.rightToLeft) HebrewSerif else Garamond

/** Where the original words of a study text come from, for the note on a verse without any. */
private fun originalSource(text: StudyTexts.Text) =
    if (text.rightToLeft) "the Westminster Leningrad Codex" else "the SBL Greek New Testament"

/**
 * One block of a Study text: the original words as stacks (word, transliteration, English gloss;
 * Hebrew rows run right to left), and the full BSB verse beneath, which carries the verse number,
 * highlight, bookmark and note marks and opens the usual verse actions.
 */
@Composable
fun StudyVerseItem(
    verse: VerseEntity,
    study: StudyView,
    settings: ReaderSettings,
    highlight: HighlightColor?,
    bookmarked: Boolean,
    noteCount: Int,
    selected: Boolean,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val words = study.words[verse.id]
    val muted = LocalCanonColors.current.muted
    val base = effectiveFontSize(settings).value
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        if (words.isNullOrEmpty()) {
            Text(
                "No ${if (study.text.rightToLeft) "Hebrew" else "Greek"} words: ${originalSource(study.text)} has no counterpart to this verse.",
                style = TextStyle(fontSize = (base * 0.66f).sp, fontStyle = FontStyle.Italic, color = muted),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        } else {
            InterlinearRow(words, study, settings)
        }
        // the 17 verses the BSB leaves out of its text keep their number and say so
        val shown = if (verse.text.isEmpty()) verse.copy(text = "Not in the text of the Berean Standard Bible.") else verse
        VerseItem(
            verse = shown,
            settings = settings,
            highlight = highlight,
            bookmarked = bookmarked,
            noteCount = noteCount,
            selected = selected,
            focused = focused,
            onClick = onClick,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterlinearRow(words: List<StudyWord>, study: StudyView, settings: ReaderSettings) {
    val direction = if (study.text.rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            words.forEach { WordStack(it, study, settings) }
        }
    }
}

@Composable
private fun WordStack(w: StudyWord, study: StudyView, settings: ReaderSettings) {
    val extras = LocalCanonColors.current
    val base = effectiveFontSize(settings).value
    val word = w.word
    val gloss = displayGloss(word.gloss)
    val description = listOfNotNull(word.original, w.transliteration.takeIf { study.display.transliteration }, gloss.takeIf { study.display.gloss })
        .joinToString(", ")
    Column(
        Modifier.clip(RoundedCornerShape(6.dp))
            .clickable(onClickLabel = "Show the meaning of ${word.original}") { study.onWord(word) }
            .semantics { contentDescription = description }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            word.original,
            style = TextStyle(
                fontFamily = originalFont(study.text),
                fontSize = (base * if (study.text.rightToLeft) 1.3f else 1.2f).sp,
                color = MaterialTheme.colorScheme.onBackground,
                textDirection = if (study.text.rightToLeft) TextDirection.Rtl else TextDirection.Ltr,
            ),
        )
        if (study.display.transliteration && w.transliteration != null) {
            Text(
                w.transliteration,
                style = TextStyle(fontSize = (base * 0.62f).sp, fontStyle = FontStyle.Italic, color = extras.muted, textDirection = TextDirection.Ltr),
            )
        }
        if (study.display.gloss) {
            // glosses not aligned with this verse (the word's usual rendering, or by rule) are set apart
            val aligned = word.glossKind.isEmpty()
            Text(
                gloss,
                style = TextStyle(
                    fontSize = (base * 0.66f).sp,
                    fontStyle = if (aligned) FontStyle.Normal else FontStyle.Italic,
                    color = if (aligned) MaterialTheme.colorScheme.onSurfaceVariant else extras.muted,
                    textAlign = TextAlign.Center,
                    textDirection = TextDirection.Ltr,
                ),
                modifier = Modifier.widthIn(max = 120.dp),
            )
        }
    }
}

/** "in-the-beginning" → "in the beginning". */
fun displayGloss(gloss: String) = gloss.replace('-', ' ')

fun isNumberedStrong(key: String) = key.length > 1 && key.drop(1).all { it.isDigit() }

/** "H7225" → "Strong's H7225"; the Hebrew prefixes ("Hb", "Hd" …) have no Strong's number. */
fun strongLabel(key: String): String =
    if (isNumberedStrong(key)) "Strong's $key" else "Prefix or particle (no Strong's number)"

/**
 * The longer definition of a word: its dictionary form, transliteration and pronunciation, Strong's
 * number, grammar in plain words, Strong's definition and origin, how the BSB translates it, and the
 * other verses where it occurs.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WordSheet(
    detail: WordDetail,
    text: StudyTexts.Text,
    onDismiss: () -> Unit,
    onOpenVerse: (VerseWithContext) -> Unit,
    onShowAll: (String) -> Unit,
) {
    val extras = LocalCanonColors.current
    val word = detail.word.word
    val entry = detail.entry
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                word.original,
                style = TextStyle(fontFamily = originalFont(text), fontSize = 34.sp, color = MaterialTheme.colorScheme.onSurface),
            )
            if (entry != null) {
                val headword = word.lemma ?: entry.lemma
                Text(
                    listOf(headword, entry.transliteration, entry.pronunciation.takeIf { it.isNotBlank() }?.let { "($it)" })
                        .filterNotNull().joinToString("  ·  "),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(strongLabel(word.strong), style = MaterialTheme.typography.labelLarge, color = extras.verseNumber)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SectionLabel("In this verse")
                Text(displayGloss(word.gloss), style = MaterialTheme.typography.bodyLarge)
                when (word.glossKind) {
                    "l" -> Text("No direct match in this verse's English: shown with the word's most common rendering in the BSB.", style = MaterialTheme.typography.bodySmall, color = extras.muted)
                    "r" -> Text("Gloss given by rule, not matched to a word of this verse's English.", style = MaterialTheme.typography.bodySmall, color = extras.muted)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SectionLabel("Grammar" + (detail.grammar.language?.let { " · $it" } ?: ""))
                Text(detail.grammar.text.ifEmpty { "—" }, style = MaterialTheme.typography.bodyLarge)
                Text(word.morph, style = MaterialTheme.typography.labelSmall, color = extras.muted)
            }
            if (entry != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SectionLabel("Meaning")
                    Text(entry.definition, style = MaterialTheme.typography.bodyLarge)
                    if (entry.origin.isNotBlank()) {
                        Text("Origin: ${entry.origin}", style = MaterialTheme.typography.bodySmall, color = extras.muted)
                    }
                }
            }
            if (detail.renderings.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Translated in the BSB as")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detail.renderings.forEach { (r, n) ->
                            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
                                    Text(r, style = MaterialTheme.typography.bodyMedium)
                                    if (n != null) Text("  $n", style = MaterialTheme.typography.bodyMedium, color = extras.muted)
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel(
                "Verses with this word · ${"%,d".format(detail.verseCount)}" +
                    if (detail.occurrences != detail.verseCount) " (${"%,d".format(detail.occurrences)} times)" else "",
            )
            detail.verses.forEach { v ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onOpenVerse(v) }.padding(vertical = 6.dp),
                ) {
                    Text(Refs.block(v), style = MaterialTheme.typography.labelLarge, color = extras.verseNumber)
                    Text(
                        v.verse.text.ifEmpty { "Not in the text of the Berean Standard Bible." },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (detail.verseCount > detail.verses.size && isNumberedStrong(word.strong)) {
                TextButton(onClick = { onShowAll(word.strong) }) { Text("Show all ${"%,d".format(detail.verseCount)} verses") }
            }
        }
    }
}
