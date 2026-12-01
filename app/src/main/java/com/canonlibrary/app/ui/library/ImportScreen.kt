@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.canonlibrary.app.ui.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.db.BlockKind
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.importer.DocumentImporter
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.Severity
import com.canonlibrary.app.importer.analysis.AnalysisReport
import com.canonlibrary.app.importer.analysis.Confidence
import com.canonlibrary.app.importer.analysis.DraftBlock
import com.canonlibrary.app.importer.analysis.DraftSection
import com.canonlibrary.app.importer.analysis.DraftWork
import com.canonlibrary.app.importer.analysis.HeadingPatterns
import com.canonlibrary.app.importer.analysis.ImportDraft
import com.canonlibrary.app.importer.analysis.Numbering
import com.canonlibrary.app.importer.doc.DocFormat
import com.canonlibrary.app.importer.doc.Progress
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.ConfirmDialog
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.components.countOf
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ImportState {
    data object Idle : ImportState
    data class Reading(val fileName: String, val done: Int, val total: Int) : ImportState
    data class Review(
        val fileName: String,
        val format: DocFormat,
        /** Stable identifier for the new collection (from the file's content), so a re-import re-attaches annotations. */
        val id: String,
        val draft: ImportDraft,
        /** The draft as it would be written, with the library's integrity checks applied. */
        val parsed: ParsedCollection,
        /** Earlier versions of the draft, for Undo. */
        val history: List<ImportDraft> = emptyList(),
    ) : ImportState
    data class Failed(val fileName: String?, val message: String, val details: List<String>) : ImportState
    data object Cancelled : ImportState
    data class Saving(val name: String) : ImportState
    /** [summary]: "27 books · 260 chapters · 7,941 verses", "1 work · 42 odes · 505 verses" … */
    data class Done(val collection: CollectionEntity, val summary: String = "") : ImportState
}

/**
 * Types offered in the system file picker. The format itself is recognised from the file's
 * content, so a file a provider labels vaguely (octet-stream) is still read correctly.
 */
val IMPORT_MIME_TYPES = arrayOf(
    "application/pdf", "application/epub+zip", "text/*", "text/plain", "text/markdown", "text/x-markdown",
    "text/html", "application/xhtml+xml", "application/xml", "text/xml", "application/json", "application/rtf", "text/rtf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword",
    "application/vnd.oasis.opendocument.text", "application/octet-stream",
)

/** Section types offered in the correction screen (the analyser may also find others, such as "tractate"). */
private val SECTION_KINDS = listOf(
    "chapter", "ode", "psalm", "hymn", "song", "homily", "sermon", "discourse", "letter", "book", "part", "section",
    "saying", "vision", "mandate", "similitude", "canto", SectionKind.TITLED,
)

private const val MAX_UNDO = 40

class ImportViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state
    private var job: Job? = null
    private val lock = Mutex()

    /** Reads a file chosen with the system file picker. */
    fun load(context: Context, uri: Uri) {
        val name = displayName(context, uri) ?: "document"
        start(name) { progress -> c.documents.read(uri, name, progress) }
    }

    /** Reads a file that is already on the phone (used by tests). */
    fun loadFile(file: File, name: String = file.name) {
        start(name) { progress -> c.documents.readFile(file, name, progress = progress) }
    }

    private fun start(name: String, read: (Progress) -> DocumentImporter.Result) {
        job?.cancel()
        _state.value = ImportState.Reading(name, 0, 0)
        job = viewModelScope.launch {
            try {
                val review = withContext(Dispatchers.Default) {
                    val context = coroutineContext
                    val result = read(
                        Progress { done, total ->
                            context.ensureActive() // a cancelled import stops here
                            _state.update { if (it is ImportState.Reading) ImportState.Reading(name, done, total) else it }
                        },
                    )
                    context.ensureActive()
                    ImportState.Review(name, result.format, result.id, result.draft, result.draft.toParsed(result.id))
                }
                _state.value = review
            } catch (e: CancellationException) {
                _state.value = ImportState.Cancelled
                throw e
            } catch (e: ImportFailure) {
                _state.value = ImportState.Failed(name, e.message ?: "The file could not be imported.", e.details)
            } catch (e: OutOfMemoryError) {
                _state.value = ImportState.Failed(name, "This file is too large to process on this phone.", emptyList())
            } catch (e: Exception) {
                _state.value = ImportState.Failed(name, "The file could not be read.", listOfNotNull(e.message))
            }
        }
    }

    /** Stops reading a file. Nothing has been written at that point, so nothing needs undoing. */
    fun cancel() {
        if (_state.value !is ImportState.Reading) return
        job?.cancel()
        _state.value = ImportState.Cancelled
    }

    /** Applies a correction to the draft (kept for Undo) and re-runs the integrity checks. */
    fun edit(change: (ImportDraft) -> ImportDraft) {
        viewModelScope.launch(Dispatchers.Default) {
            lock.withLock {
                val s = _state.value as? ImportState.Review ?: return@withLock
                val next = runCatching { change(s.draft) }.getOrNull() ?: return@withLock
                if (next == s.draft) return@withLock
                _state.value = s.copy(draft = next, parsed = next.toParsed(s.id), history = (s.history + s.draft).takeLast(MAX_UNDO))
            }
        }
    }

    fun undo() {
        viewModelScope.launch(Dispatchers.Default) {
            lock.withLock {
                val s = _state.value as? ImportState.Review ?: return@withLock
                val previous = s.history.lastOrNull() ?: return@withLock
                _state.value = s.copy(draft = previous, parsed = previous.toParsed(s.id), history = s.history.dropLast(1))
            }
        }
    }

    /** Writes the reviewed text in one database transaction: it is added completely or not at all. */
    fun confirm(name: String, abbreviation: String) {
        viewModelScope.launch {
            val (review, parsed) = lock.withLock {
                val s = _state.value as? ImportState.Review ?: return@launch
                val draft = s.draft.renameCollection(name.trim())
                val parsed = withContext(Dispatchers.Default) { draft.toParsed(s.id, abbreviation.trim().ifBlank { null }) }
                if (!parsed.canImport || name.isBlank()) {
                    _state.value = s.copy(draft = draft, parsed = parsed)
                    return@launch
                }
                _state.value = ImportState.Saving(parsed.meta.name)
                s to parsed
            }
            try {
                val saved = c.writer.write(parsed, review.format.name.lowercase(), review.fileName, review.id)
                _state.value = ImportState.Done(saved, runCatching { c.library.summary(saved) }.getOrDefault(""))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = ImportState.Failed(review.fileName, "The text could not be saved.", listOfNotNull(e.message))
            }
        }
    }

    fun read(collection: CollectionEntity, onReady: (String, Int) -> Unit) {
        viewModelScope.launch {
            val pos = c.library.resolve(collection, null, null, null) ?: return@launch
            c.settings.setPosition(pos)
            onReady(pos.bookName, pos.chapter)
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}

@Composable
fun ImportScreen(container: AppContainer, nav: Nav) {
    val vm: ImportViewModel = viewModel { ImportViewModel(container) }
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    var launched by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        when {
            uri != null -> vm.load(context, uri)
            vm.state.value == ImportState.Idle -> nav.back()
        }
    }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            picker.launch(IMPORT_MIME_TYPES)
        }
    }
    ImportContent(
        state = state,
        onBack = { nav.back() },
        onCancel = vm::cancel,
        onChooseAnother = { picker.launch(IMPORT_MIME_TYPES) },
        onEdit = vm::edit,
        onUndo = vm::undo,
        onConfirm = vm::confirm,
        onRead = { col -> vm.read(col) { b, ch -> nav.reader(col.uid, b, ch) } },
    )
}

/** The import flow's screens (progress, failure, review and corrections, done), separate from the file picker. */
@Composable
fun ImportContent(
    state: ImportState,
    onBack: () -> Unit,
    onConfirm: (String, String) -> Unit,
    onRead: (CollectionEntity) -> Unit,
    onCancel: () -> Unit = {},
    onChooseAnother: () -> Unit = {},
    onEdit: ((ImportDraft) -> ImportDraft) -> Unit = {},
    onUndo: () -> Unit = {},
) {
    var editWork by rememberSaveable { mutableIntStateOf(-1) }
    var editSection by rememberSaveable { mutableIntStateOf(-1) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val review = state as? ImportState.Review
    // the title fields belong to the file being reviewed: a new file starts from its own detected title
    var name by rememberSaveable(review?.fileName, review?.id) { mutableStateOf(review?.draft?.name ?: "") }
    var abbr by rememberSaveable(review?.fileName, review?.id) { mutableStateOf("") }
    var checked by rememberSaveable(review?.fileName, review?.id) { mutableStateOf(false) }

    if (review != null && editWork >= 0) {
        SectionEditor(
            review, editWork, editSection,
            onOpen = { w, s -> editWork = w; editSection = s },
            onClose = { editWork = -1; editSection = -1 },
            onEdit = onEdit,
            onUndo = onUndo,
        )
        return
    }
    // corrections are lost when leaving the review, so ask first
    BackHandler(enabled = review != null && review.history.isNotEmpty()) { confirmDiscard = true }

    Scaffold(
        topBar = {
            CanonTopBar(
                "Import",
                subtitle = when (state) {
                    is ImportState.Review -> "${state.fileName} · ${state.format.label}"
                    is ImportState.Reading -> state.fileName
                    else -> null
                },
                onBack = { if (review != null && review.history.isNotEmpty()) confirmDiscard = true else onBack() },
                actions = {
                    if (review != null && review.history.isNotEmpty()) IconButton(onClick = onUndo) { CIcon(R.drawable.ic_undo, "Undo") }
                },
            )
        },
        bottomBar = {
            if (review != null) {
                ReviewActions(
                    review, name, checked,
                    onChecked = { checked = it },
                    onCancel = { if (review.history.isNotEmpty()) confirmDiscard = true else onBack() },
                    onConfirm = { onConfirm(name, abbr) },
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                ImportState.Idle -> Unit
                is ImportState.Reading -> Centered {
                    Text("Reading ${s.fileName}", style = MaterialTheme.typography.titleMedium)
                    if (s.total > 0) {
                        LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                        Text(
                            if (s.fileName.endsWith(".pdf", ignoreCase = true)) "Page ${s.done} of ${s.total}" else "${s.done} of ${s.total}",
                            color = LocalCanonColors.current.muted,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Recognising the structure…", color = LocalCanonColors.current.muted)
                    }
                    Text("Everything is processed on this phone.", style = MaterialTheme.typography.bodySmall, color = LocalCanonColors.current.muted)
                    OutlinedButton(onClick = onCancel) { Text("Cancel") }
                }
                is ImportState.Failed -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CIcon(R.drawable.ic_warning, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Text("Not imported", style = MaterialTheme.typography.titleLarge)
                    }
                    s.fileName?.let { Text(it, color = LocalCanonColors.current.muted) }
                    Text(s.message, style = MaterialTheme.typography.bodyLarge)
                    s.details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = LocalCanonColors.current.muted) }
                    Text("Nothing was added to your library.", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onChooseAnother) { Text("Choose another file") }
                    OutlinedButton(onClick = onBack) { Text("Back to Library") }
                }
                ImportState.Cancelled -> Centered {
                    Text("Import cancelled", style = MaterialTheme.typography.titleLarge)
                    Text("Nothing was added to your library.", color = LocalCanonColors.current.muted)
                    Button(onClick = onChooseAnother, modifier = Modifier.fillMaxWidth()) { Text("Choose another file") }
                    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back to Library") }
                }
                is ImportState.Review -> ReviewList(
                    s, name, abbr,
                    onName = { name = it },
                    onAbbreviation = { abbr = it },
                    onOpenSection = { w, sec -> editWork = w; editSection = sec },
                    onEdit = onEdit,
                )
                is ImportState.Saving -> Centered {
                    Text("Adding ${s.name} to your library…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is ImportState.Done -> Centered {
                    CIcon(R.drawable.ic_check_circle, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.secondary)
                    Text("${s.collection.name} was added", style = MaterialTheme.typography.titleLarge)
                    Text(
                        s.summary.ifBlank {
                            "${countOf(s.collection.bookCount, "work")} · ${countOf(s.collection.chapterCount, "section")} · " +
                                countOf(s.collection.verseCount, "verse or paragraph", "verses and paragraphs")
                        } + ". The original file is no longer needed.",
                        color = LocalCanonColors.current.muted,
                    )
                    Button(onClick = { onRead(s.collection) }, modifier = Modifier.fillMaxWidth()) { Text("Read now") }
                    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back to Library") }
                }
            }
        }
    }
    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard this import?",
            text = "Your corrections will be lost. Nothing has been added to your library.",
            confirmLabel = "Discard",
            destructive = true,
            onConfirm = { confirmDiscard = false; onBack() },
            onDismiss = { confirmDiscard = false },
        )
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

// ---- review -------------------------------------------------------------------------------------

@Composable
private fun ReviewActions(s: ImportState.Review, name: String, checked: Boolean, onChecked: (Boolean) -> Unit, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val low = s.draft.report.confidence == Confidence.LOW
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (low) {
                Row(Modifier.fillMaxWidth().clickable { onChecked(!checked) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = onChecked)
                    Text("I have checked the works and sections", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = onConfirm,
                    enabled = s.parsed.canImport && name.isNotBlank() && (!low || checked),
                    modifier = Modifier.weight(1f),
                ) { Text("Import") }
            }
        }
    }
}

@Composable
private fun ReviewList(
    s: ImportState.Review,
    name: String,
    abbr: String,
    onName: (String) -> Unit,
    onAbbreviation: (String) -> Unit,
    onOpenSection: (Int, Int) -> Unit,
    onEdit: ((ImportDraft) -> ImportDraft) -> Unit,
) {
    val draft = s.draft
    val parsed = s.parsed
    val muted = LocalCanonColors.current.muted
    var renamingWork by remember { mutableStateOf<Int?>(null) }
    val errors = parsed.warnings.filter { it.severity == Severity.ERROR }
    val warnings = parsed.warnings.filter { it.severity == Severity.WARNING }
    val infos = parsed.warnings.filter { it.severity == Severity.INFO }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = onName, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = abbr, onValueChange = onAbbreviation, label = { Text("Abbreviation (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                draft.edition?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = muted) }
                ConfidenceCard(draft.report)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Works", draft.works.size.toString(), Modifier.weight(1f))
                    Stat("Sections", draft.sectionCount.toString(), Modifier.weight(1f))
                    Stat("Blocks", "%,d".format(draft.blockCount), Modifier.weight(1f))
                }
                Text(
                    if (draft.numberedCount > 0) "Verse numbers found: ${"%,d".format(draft.numberedCount)} of ${"%,d".format(draft.blockCount)} blocks are numbered verses; the others are paragraphs without numbers."
                    else "No verse numbers: the text is kept as its own paragraphs and stanzas, and none are numbered.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
                if (errors.isNotEmpty()) IssueBox("This text cannot be imported until these problems are fixed", errors.map { it.toString() }, error = true, startOpen = true)
                if (warnings.isNotEmpty()) IssueBox(countOf(warnings.size, "point") + " to check", warnings.map { it.toString() }, error = false, startOpen = warnings.size <= 5)
                if (infos.isNotEmpty()) IssueBox(countOf(infos.size, "note"), infos.map { it.toString() }, error = false, startOpen = false)
                Text(
                    "Tap a section to rename it, change its type or level, split or merge it, or correct where verses and paragraphs begin.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
        draft.works.forEachIndexed { wi, work ->
            item(key = "w$wi") {
                WorkHeader(
                    work, wi,
                    onRename = { renamingWork = wi },
                    onJoinPrevious = { onEdit { it.joinWithPreviousWork(wi) } },
                    onNumbering = { mode -> onEdit { it.setNumbering(wi, mode) } },
                )
            }
            itemsIndexed(work.sections, key = { si, _ -> "w$wi-s$si" }) { si, sec ->
                SectionRow(sec, si, onClick = { onOpenSection(wi, si) })
            }
        }
        item(key = "foot") {
            Text(
                "Importing adds a new, separate collection. Existing texts, bookmarks, notes and highlights are not changed.",
                style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = muted,
                modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
            )
        }
    }

    renamingWork?.let { wi ->
        TextDialog(
            title = "Rename work",
            initial = draft.works.getOrNull(wi)?.name ?: "",
            confirmLabel = "Rename",
            onConfirm = { n -> onEdit { it.renameWork(wi, n.trim()) } },
            onDismiss = { renamingWork = null },
        )
    }
}

@Composable
private fun ConfidenceCard(report: AnalysisReport) {
    val (title, color) = when (report.confidence) {
        Confidence.HIGH -> "Structure recognised with high confidence" to MaterialTheme.colorScheme.surfaceContainerLow
        Confidence.MEDIUM -> "Structure recognised with medium confidence: please check it" to MaterialTheme.colorScheme.secondaryContainer
        Confidence.LOW -> "Low confidence: please review the structure before importing" to MaterialTheme.colorScheme.errorContainer
    }
    var open by remember { mutableStateOf(report.confidence != Confidence.HIGH) }
    Surface(shape = RoundedCornerShape(12.dp), color = color, modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.clickable { open = !open }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CIcon(if (report.confidence == Confidence.HIGH) R.drawable.ic_check_circle else R.drawable.ic_info, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                CIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, null, Modifier.size(18.dp))
            }
            Text(report.structure, style = MaterialTheme.typography.bodyMedium)
            if (open) report.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun WorkHeader(
    work: DraftWork,
    index: Int,
    onRename: () -> Unit,
    onJoinPrevious: () -> Unit,
    onNumbering: (Numbering) -> Unit,
) {
    val muted = LocalCanonColors.current.muted
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("Work ${index + 1}")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(work.name, style = MaterialTheme.typography.titleLarge)
                work.author?.let { Text("by $it", style = MaterialTheme.typography.bodyMedium, color = muted) }
            }
            IconButton(onClick = onRename) { CIcon(R.drawable.ic_edit, "Rename ${work.name}") }
            if (index > 0) {
                Box {
                    IconButton(onClick = { menu = true }) { CIcon(R.drawable.ic_more_vert, "More for ${work.name}") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Join with the work before") },
                            leadingIcon = { CIcon(R.drawable.ic_call_merge, null) },
                            onClick = { menu = false; onJoinPrevious() },
                        )
                    }
                }
            }
        }
        val blocks = work.sections.sumOf { it.blocks.size }
        Text("${countOf(work.sections.size, "section")} · ${countOf(blocks, "block")}", style = MaterialTheme.typography.bodySmall, color = muted)
        work.intro?.let {
            Text("Introduction: ${it.replace('\n', ' ')}", style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = work.numbering == Numbering.VERSES,
                onClick = { onNumbering(Numbering.VERSES) },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) { Text("Numbered verses") }
            SegmentedButton(
                selected = work.numbering == Numbering.PARAGRAPHS,
                onClick = { onNumbering(Numbering.PARAGRAPHS) },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) { Text("Paragraphs") }
        }
        Text(
            when {
                work.versesDetected && work.numbering == Numbering.VERSES -> "The document prints verse numbers, so each number begins a verse."
                work.versesDetected -> "The document prints verse numbers, but they are left in the text and the paragraphs are used instead."
                work.numbering == Numbering.VERSES -> "Few or no verse numbers were found: text is divided only where a number is printed."
                else -> "No verse numbers were found, so the document's paragraphs and stanzas are kept, without numbers."
            },
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
    }
}

@Composable
private fun SectionRow(sec: DraftSection, index: Int, onClick: () -> Unit) {
    val muted = LocalCanonColors.current.muted
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (sec.level * 16).dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(sec.displayName(index), style = MaterialTheme.typography.bodyLarge)
                Text(blockSummary(sec) + (sec.page?.let { " · page $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = muted)
                sec.blocks.firstOrNull()?.let { b ->
                    Text(
                        (b.printed?.let { "$it " } ?: "") + b.text.replace('\n', ' '),
                        style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            KindTag(sec.kind)
            CIcon(R.drawable.ic_chevron_right, null, Modifier.size(20.dp))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private fun kindName(kind: String): String = when (kind) {
    SectionKind.TITLED -> "Titled"
    SectionKind.TEXT -> "Text"
    else -> HeadingPatterns.noun(kind)
}

@Composable
private fun KindTag(kind: String) {
    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(kindName(kind), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

private fun blockSummary(sec: DraftSection): String {
    val numbered = sec.blocks.count { it.printed != null }
    val stanzas = sec.blocks.count { it.printed == null && it.kind == BlockKind.STANZA }
    val paragraphs = sec.blocks.size - numbered - stanzas
    val parts = buildList {
        if (numbered > 0) add(countOf(numbered, "verse"))
        if (paragraphs > 0) add(countOf(paragraphs, "paragraph"))
        if (stanzas > 0) add(countOf(stanzas, "stanza"))
    }
    return parts.joinToString(" · ").ifEmpty { "Heading only" }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelSmall, color = LocalCanonColors.current.muted)
        }
    }
}

@Composable
private fun IssueBox(title: String, lines: List<String>, error: Boolean, startOpen: Boolean) {
    var open by remember { mutableStateOf(startOpen) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.clickable { open = !open }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CIcon(if (error) R.drawable.ic_warning else R.drawable.ic_info, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                CIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, null, Modifier.size(18.dp))
            }
            if (open) {
                lines.take(200).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                if (lines.size > 200) Text("… and ${lines.size - 200} more", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ---- section corrections -----------------------------------------------------------------------

@Composable
private fun SectionEditor(
    s: ImportState.Review,
    w: Int,
    si: Int,
    onOpen: (Int, Int) -> Unit,
    onClose: () -> Unit,
    onEdit: ((ImportDraft) -> ImportDraft) -> Unit,
    onUndo: () -> Unit,
) {
    val works = s.draft.works
    val work = works.getOrNull(w)
    val sec = work?.sections?.getOrNull(si)
    if (work == null || sec == null) {
        // the section was merged away or removed (or Undo changed the structure): go back to the overview
        LaunchedEffect(w, si, s.draft) { onClose() }
        return
    }
    BackHandler(onBack = onClose)
    val muted = LocalCanonColors.current.muted
    var renaming by remember { mutableStateOf(false) }
    var kindMenu by remember { mutableStateOf(false) }
    var pendingKind by remember { mutableStateOf<String?>(null) }
    var splittingBlock by remember { mutableStateOf<Int?>(null) }
    var newSectionAt by remember { mutableStateOf<Int?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    val previous = if (si > 0) w to si - 1 else (w - 1 downTo 0).firstOrNull { works[it].sections.isNotEmpty() }?.let { it to works[it].sections.lastIndex }
    val next = if (si < work.sections.lastIndex) w to si + 1 else (w + 1..works.lastIndex).firstOrNull { works[it].sections.isNotEmpty() }?.let { it to 0 }
    val numberedSection = sec.blocks.any { it.printed != null }

    Scaffold(
        topBar = {
            CanonTopBar(
                sec.displayName(si),
                subtitle = work.name,
                onBack = onClose,
                actions = {
                    if (s.history.isNotEmpty()) IconButton(onClick = onUndo) { CIcon(R.drawable.ic_undo, "Undo") }
                    IconButton(onClick = { previous?.let { onOpen(it.first, it.second) } }, enabled = previous != null) {
                        CIcon(R.drawable.ic_chevron_left, "Previous section")
                    }
                    IconButton(onClick = { next?.let { onOpen(it.first, it.second) } }, enabled = next != null) {
                        CIcon(R.drawable.ic_chevron_right, "Next section")
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
            item(key = "controls") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        sec.label?.let { "Heading as printed: “${it.trim()}”" } ?: "This section had no printed heading.",
                        style = MaterialTheme.typography.bodyMedium, color = muted,
                    )
                    Text(blockSummary(sec) + (sec.page?.let { " · from page $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = muted)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Type", style = MaterialTheme.typography.labelLarge)
                        Box {
                            OutlinedButton(onClick = { kindMenu = true }) {
                                Text(kindName(sec.kind))
                                CIcon(R.drawable.ic_expand_more, null, Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                                (SECTION_KINDS + sec.kind).distinct().filter { it != SectionKind.TEXT }.forEach { k ->
                                    DropdownMenuItem(text = { Text(kindName(k)) }, onClick = {
                                        kindMenu = false
                                        if (k != sec.kind) {
                                            if (work.sections.count { it.kind == sec.kind } > 1) pendingKind = k
                                            else onEdit { it.setSectionKind(w, si, k) }
                                        }
                                    })
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("Level ${sec.level + 1}", style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = { onEdit { it.setLevel(w, si, sec.level - 1) } }, enabled = sec.level > 0) {
                            CIcon(R.drawable.ic_format_indent_decrease, "Move up a level")
                        }
                        IconButton(onClick = { onEdit { it.setLevel(w, si, sec.level + 1) } }, enabled = sec.level < 4) {
                            CIcon(R.drawable.ic_format_indent_increase, "Move down a level (nest under the section before)")
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(onClick = { renaming = true }) {
                            CIcon(R.drawable.ic_edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Rename")
                        }
                        OutlinedButton(onClick = { onEdit { it.mergeWithNext(w, si) } }, enabled = si < work.sections.lastIndex) {
                            CIcon(R.drawable.ic_call_merge, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Merge with next")
                        }
                        OutlinedButton(onClick = { onEdit { it.startWorkAt(w, si) }; onClose() }, enabled = si > 0) {
                            Text("Start a new work here")
                        }
                        OutlinedButton(onClick = { confirmRemove = true }) {
                            CIcon(R.drawable.ic_delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Remove")
                        }
                    }
                    Text(
                        "Use a block's menu to join it with the next block, split it where a verse or paragraph really begins, or start a new section there.",
                        style = MaterialTheme.typography.bodySmall, color = muted,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            itemsIndexed(sec.blocks, key = { bi, b -> "b$bi-${b.key}" }) { bi, b ->
                BlockRow(
                    b,
                    showNumber = numberedSection,
                    canJoin = bi < sec.blocks.lastIndex,
                    canStartSection = bi > 0,
                    onJoin = { onEdit { it.mergeBlocks(w, si, bi) } },
                    onSplit = { splittingBlock = bi },
                    onStartSection = { newSectionAt = bi },
                )
            }
            item(key = "end") { Spacer(Modifier.height(32.dp)) }
        }
    }

    if (renaming) {
        TextDialog(
            title = "Rename section",
            initial = sec.label?.trim() ?: sec.displayName(si),
            confirmLabel = "Rename",
            hint = "Write the heading as it should appear, for example “Ode 5”, “Chapter V” or “The Prologue”. A numbered heading keeps its number.",
            onConfirm = { label -> onEdit { it.renameSection(w, si, label.trim()) } },
            onDismiss = { renaming = false },
        )
    }
    pendingKind?.let { k ->
        val same = work.sections.count { it.kind == sec.kind }
        AlertDialog(
            onDismissRequest = { pendingKind = null },
            title = { Text("Change to ${kindName(k)}") },
            text = { Text("${countOf(same, "section")} of this work are of type ${kindName(sec.kind)}. Change all of them, or only this one?") },
            confirmButton = { TextButton(onClick = { onEdit { it.setSectionKind(w, si, k, sameKind = true) }; pendingKind = null }) { Text("All $same") } },
            dismissButton = { TextButton(onClick = { onEdit { it.setSectionKind(w, si, k) }; pendingKind = null }) { Text("Only this one") } },
        )
    }
    splittingBlock?.let { bi ->
        val text = sec.blocks.getOrNull(bi)?.text
        if (text == null) splittingBlock = null else SplitBlockDialog(
            text,
            onSplit = { at -> onEdit { it.splitBlock(w, si, bi, at) } },
            onDismiss = { splittingBlock = null },
        )
    }
    newSectionAt?.let { bi ->
        TextDialog(
            title = "Start a new section here",
            initial = sec.number?.let { n -> if (sec.kind != SectionKind.TITLED && sec.kind != SectionKind.TEXT) "${kindName(sec.kind)} ${n + 1}" else "" } ?: "",
            confirmLabel = "Start section",
            hint = "The heading of the new section. It begins with the block you chose; the blocks before it stay where they are.",
            onConfirm = { label -> onEdit { it.splitSection(w, si, bi, label.trim()) } },
            onDismiss = { newSectionAt = null },
        )
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = "Remove ${sec.displayName(si)}?",
            text = "Its ${blockSummary(sec).lowercase()} will not be imported. Use this for a table of contents or other matter that is not part of the text. Undo brings it back.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = { confirmRemove = false; onEdit { it.removeSection(w, si) }; onClose() },
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun BlockRow(
    b: DraftBlock,
    showNumber: Boolean,
    canJoin: Boolean,
    canStartSection: Boolean,
    onJoin: () -> Unit,
    onSplit: () -> Unit,
    onStartSection: () -> Unit,
) {
    val muted = LocalCanonColors.current.muted
    var menu by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        b.heading?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = muted) }
        Row(verticalAlignment = Alignment.Top) {
            if (showNumber) {
                Text(
                    b.printed ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.width(34.dp).padding(top = 2.dp),
                )
            }
            Column(Modifier.weight(1f).clickable { expanded = !expanded }) {
                Text(
                    b.text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 6,
                    overflow = TextOverflow.Ellipsis,
                )
                val tags = buildList {
                    if (b.printed == null) add(if (b.kind == BlockKind.STANZA) "stanza" else "paragraph")
                    if (b.notes.isNotEmpty()) add(countOf(b.notes.size, "footnote"))
                    b.page?.let { add("page $it") }
                }
                Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            Box {
                IconButton(onClick = { menu = true }) { CIcon(R.drawable.ic_more_vert, "Correct this block") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Join with the next block") },
                        leadingIcon = { CIcon(R.drawable.ic_call_merge, null) },
                        enabled = canJoin,
                        onClick = { menu = false; onJoin() },
                    )
                    DropdownMenuItem(
                        text = { Text("Split this block…") },
                        leadingIcon = { CIcon(R.drawable.ic_call_split, null) },
                        onClick = { menu = false; onSplit() },
                    )
                    DropdownMenuItem(
                        text = { Text("Start a new section here…") },
                        leadingIcon = { CIcon(R.drawable.ic_add, null) },
                        enabled = canStartSection,
                        onClick = { menu = false; onStartSection() },
                    )
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun SplitBlockDialog(text: String, onSplit: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember(text) { mutableStateOf(TextFieldValue(text, selection = TextRange(0))) }
    val at = value.selection.start
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split block") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Tap in the text where the new block should begin. If a verse number is printed there, it becomes the new verse's number.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.copy(text = text) }, // read-only: only the cursor moves
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSplit(at); onDismiss() }, enabled = at in 1 until text.length) { Text("Split here") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TextDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text); onDismiss() }, enabled = text.isNotBlank()) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
