package com.canonlibrary.app.ui.study

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.ReadingPosition
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.study.StudyStatus
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.PickerStep
import com.canonlibrary.app.ui.components.ReferencePickerDialog
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A Study text on the Study home: installed or not, and where the reader was in it. */
data class StudyEntry(
    val text: StudyTexts.Text,
    val collection: CollectionEntity?,
    val position: ReadingPosition?,
    /** "Genesis 1:1" for the saved place, or the first chapter's name. */
    val reference: String?,
    val preview: String?,
    /** True when [position] is where the reader was; false when it is the text's beginning. */
    val saved: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class StudyHomeViewModel(private val c: AppContainer) : ViewModel() {
    val status: StateFlow<StudyStatus> = c.studyLibrary.status

    private fun entry(text: StudyTexts.Text) =
        combine(c.library.allCollections, c.settings.studyPosition(text.uid), c.studyLibrary.status) { cols, pos, _ ->
            cols.firstOrNull { it.uid == text.uid } to pos
        }.mapLatest { (col, pos) ->
            if (col == null) return@mapLatest StudyEntry(text, null, null, null, null)
            val resolved = c.library.resolve(col, pos?.bookName, pos?.chapter, pos?.verseLabel)
                ?: return@mapLatest StudyEntry(text, col, null, null, null)
            val content = c.library.loadChapter(col, resolved.bookName, resolved.chapter)
            val verse = content?.verses?.firstOrNull { it.label == resolved.verseLabel }
            val reference = when {
                content == null -> "${resolved.bookName} ${resolved.chapter}"
                verse != null -> Refs.block(content.book, content.chapter, verse)
                else -> Refs.sectionReference(content.book, content.chapter)
            }
            val preview = (verse ?: content?.verses?.firstOrNull())?.let { v -> c.study.chapterWords(content!!.chapter.id)[v.id] }
                ?.joinToString(" ") { it.word.original }
            StudyEntry(text, col, resolved, reference, preview, saved = pos != null)
        }

    val entries: StateFlow<List<StudyEntry>> =
        combine(StudyTexts.ALL.map { entry(it) }) { it.toList() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, StudyTexts.ALL.map { StudyEntry(it, null, null, null, null) })

    fun retry() { viewModelScope.launch { c.studyLibrary.installIfNeeded() } }
}

/**
 * The Study home: the interlinear Hebrew Bible and Greek New Testament, each with where you were
 * reading and a passage picker, then search and the sources of the data.
 */
@Composable
fun StudyHomeScreen(container: AppContainer, nav: Nav) {
    val vm: StudyHomeViewModel = viewModel { StudyHomeViewModel(container) }
    val status by vm.status.collectAsState()
    val entries by vm.entries.collectAsState()
    var picking by remember { mutableStateOf<CollectionEntity?>(null) }
    val muted = LocalCanonColors.current.muted

    Scaffold(
        topBar = { CanonTopBar("Study", subtitle = "Hebrew and Greek, word by word", onBack = { nav.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (val s = status) {
                is StudyStatus.Installing -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Preparing the Study texts… ${(s.progress * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = muted)
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                }
                is StudyStatus.Failed -> Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("The Study texts could not be prepared: ${s.message}", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = vm::retry) { Text("Try again") }
                    }
                }
                else -> Unit
            }

            entries.forEach { e ->
                StudyCard(
                    entry = e,
                    onContinue = { p -> nav.reader(p.collectionUid, p.bookName, p.chapter, p.verseLabel) },
                    onPick = { picking = e.collection },
                )
            }

            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                StudyLink(R.drawable.ic_search, "Search", "Words, Strong's numbers, English") {
                    nav.studySearch(StudyTexts.GREEK.uid)
                }
                StudyLink(R.drawable.ic_info, "Sources and licences", null, nav::sources)
            }
            Text(
                "Each verse shows the original words with a transliteration of their dictionary form and an English gloss, and the Berean Standard Bible beneath. Tap a word for its meaning, grammar and other verses; tap the English for bookmarks, notes and highlights.",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            Spacer(Modifier.size(12.dp))
        }
    }

    picking?.let { col ->
        val e = entries.firstOrNull { it.collection?.uid == col.uid }
        ReferencePickerDialog(
            container = container,
            collection = col,
            initialBook = e?.position?.bookName,
            initialChapter = e?.position?.chapter,
            startStep = PickerStep.BOOK,
            onDismiss = { picking = null },
            onPick = { b, ch, v -> nav.reader(col.uid, b, ch, v) },
        )
    }
}

@Composable
private fun StudyCard(entry: StudyEntry, onContinue: (ReadingPosition) -> Unit, onPick: () -> Unit) {
    val muted = LocalCanonColors.current.muted
    val col = entry.collection
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.text.shortName, style = MaterialTheme.typography.headlineSmall)
            Text(
                if (entry.text.rightToLeft) "Genesis to Malachi · Hebrew and Aramaic" else "Matthew to Revelation · Greek",
                style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            if (col == null) {
                Text("Being prepared…", style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = muted)
                return@Column
            }
            entry.reference?.let { SectionLabel(if (entry.saved) "Continue at $it" else "Begin at $it", Modifier.padding(top = 4.dp)) }
            entry.preview?.let {
                Text(
                    it,
                    style = TextStyle(
                        fontFamily = originalFont(entry.text),
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textDirection = if (entry.text.rightToLeft) TextDirection.Rtl else TextDirection.Ltr,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                OutlinedButton(onClick = onPick) { Text("Choose passage") }
                FilledTonalButton(onClick = { entry.position?.let(onContinue) }, enabled = entry.position != null) {
                    CIcon(R.drawable.ic_menu_book, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(Modifier.width(8.dp))
                    Text("Open")
                }
            }
        }
    }
}

@Composable
private fun StudyLink(icon: Int, title: String, detail: String?, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            CIcon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalCanonColors.current.muted) }
            Spacer(Modifier.width(4.dp))
            CIcon(R.drawable.ic_chevron_right, null, Modifier.size(20.dp))
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
