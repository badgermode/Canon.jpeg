package com.canonlibrary.app.ui.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.ImportFailure
import com.canonlibrary.app.importer.JsonImporter
import com.canonlibrary.app.importer.ParsedCollection
import com.canonlibrary.app.importer.Severity
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.components.countOf
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

const val KIND_PDF = "pdf"
const val KIND_JSON = "json"

sealed interface ImportState {
    data object Idle : ImportState
    data class Reading(val fileName: String, val done: Int, val total: Int) : ImportState
    data class Review(val fileName: String, val kind: String, val parsed: ParsedCollection, val preferredUid: String?) : ImportState
    data class Failed(val fileName: String?, val message: String, val details: List<String>) : ImportState
    data class Saving(val name: String) : ImportState
    data class Done(val collection: CollectionEntity) : ImportState
}

class ImportViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state

    fun load(context: Context, uri: Uri, kind: String) {
        val name = displayName(context, uri) ?: if (kind == KIND_PDF) "document.pdf" else "text.json"
        _state.value = ImportState.Reading(name, 0, 0)
        viewModelScope.launch {
            try {
                val review = withContext(Dispatchers.Default) {
                    if (kind == KIND_PDF) {
                        val r = c.pdfImporter.parse(uri, name) { done, total -> _state.value = ImportState.Reading(name, done, total) }
                        ImportState.Review(name, kind, r.parsed, r.fingerprint)
                    } else {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw ImportFailure("The selected file could not be opened.")
                        val text = bytes.toString(Charsets.UTF_8)
                        val parsed = JsonImporter.parse(text, fallbackName = name.substringBeforeLast('.'))
                        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
                        ImportState.Review(name, kind, parsed, parsed.meta.id ?: "json-$hash")
                    }
                }
                _state.value = review
            } catch (e: ImportFailure) {
                _state.value = ImportState.Failed(name, e.message ?: "The file could not be imported.", e.details)
            } catch (e: OutOfMemoryError) {
                _state.value = ImportState.Failed(name, "This file is too large to process on this phone.", emptyList())
            } catch (e: Exception) {
                _state.value = ImportState.Failed(name, "The file could not be read.", listOfNotNull(e.message))
            }
        }
    }

    fun confirm(name: String, abbreviation: String) {
        val review = _state.value as? ImportState.Review ?: return
        val parsed = review.parsed.copy(meta = review.parsed.meta.copy(name = name.trim(), abbreviation = abbreviation.trim().ifBlank { null }))
        if (!parsed.canImport || name.isBlank()) return
        _state.value = ImportState.Saving(name)
        viewModelScope.launch {
            try {
                val type = if (review.kind == KIND_PDF) SourceType.PDF else SourceType.JSON
                val saved = c.writer.write(parsed, type, review.fileName, review.preferredUid)
                _state.value = ImportState.Done(saved)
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
fun ImportScreen(container: AppContainer, nav: Nav, kind: String) {
    val vm: ImportViewModel = viewModel { ImportViewModel(container) }
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    var launched by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) nav.back() else vm.load(context, uri, kind)
    }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            picker.launch(if (kind == KIND_PDF) arrayOf("application/pdf") else arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
    }

    ImportContent(
        kind = kind,
        state = state,
        onBack = { nav.back() },
        onConfirm = vm::confirm,
        onRead = { col -> vm.read(col) { b, ch -> nav.reader(col.uid, b, ch) } },
    )
}

/** The import flow's screens (progress, failure, review, done), separate from the file picker. */
@Composable
fun ImportContent(
    kind: String,
    state: ImportState,
    onBack: () -> Unit,
    onConfirm: (String, String) -> Unit,
    onRead: (CollectionEntity) -> Unit,
) {
    Scaffold(
        topBar = { CanonTopBar(if (kind == KIND_PDF) "Import PDF" else "Import JSON", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                ImportState.Idle -> Unit
                is ImportState.Reading -> Centered {
                    Text("Reading ${s.fileName}", style = MaterialTheme.typography.titleMedium)
                    if (s.total > 0) {
                        LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                        Text("Page ${s.done} of ${s.total}", color = LocalCanonColors.current.muted)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text("Everything is processed on this phone.", style = MaterialTheme.typography.bodySmall, color = LocalCanonColors.current.muted)
                }
                is ImportState.Failed -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CIcon(R.drawable.ic_warning, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Text("Not imported", style = MaterialTheme.typography.titleLarge)
                    }
                    s.fileName?.let { Text(it, color = LocalCanonColors.current.muted) }
                    Text(s.message, style = MaterialTheme.typography.bodyLarge)
                    s.details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = LocalCanonColors.current.muted) }
                    Text("Nothing was added to your library.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onBack) { Text("Back to Library") }
                }
                is ImportState.Review -> ReviewContent(s, onCancel = onBack, onConfirm = onConfirm)
                is ImportState.Saving -> Centered {
                    Text("Adding ${s.name} to your library…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is ImportState.Done -> Centered {
                    CIcon(R.drawable.ic_check_circle, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.secondary)
                    Text("${s.collection.name} was added", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${countOf(s.collection.bookCount, "book")} · ${countOf(s.collection.chapterCount, "chapter")} · ${countOf(s.collection.verseCount, "verse")}. The original file is no longer needed.",
                        color = LocalCanonColors.current.muted,
                    )
                    Button(onClick = { onRead(s.collection) }, modifier = Modifier.fillMaxWidth()) { Text("Read now") }
                    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back to Library") }
                }
            }
        }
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

@Composable
private fun ReviewContent(s: ImportState.Review, onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
    val parsed = s.parsed
    var name by rememberSaveable { mutableStateOf(parsed.meta.name) }
    var abbr by rememberSaveable { mutableStateOf(parsed.meta.abbreviation ?: "") }
    val errors = parsed.warnings.filter { it.severity == Severity.ERROR }
    val warnings = parsed.warnings.filter { it.severity == Severity.WARNING }
    val infos = parsed.warnings.filter { it.severity == Severity.INFO }
    val muted = LocalCanonColors.current.muted

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(s.fileName, color = muted, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = abbr, onValueChange = { abbr = it }, label = { Text("Abbreviation (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Books", parsed.books.size.toString(), Modifier.weight(1f))
            Stat("Chapters", parsed.chapterCount.toString(), Modifier.weight(1f))
            Stat("Verses", "%,d".format(parsed.verseCount), Modifier.weight(1f))
        }
        if (errors.isNotEmpty()) {
            IssueBox("This text cannot be imported until these problems are fixed", errors.map { it.toString() }, error = true, startOpen = true)
        }
        if (warnings.isNotEmpty()) IssueBox("${warnings.size} ${if (warnings.size == 1) "warning" else "warnings"} to check", warnings.map { it.toString() }, error = false, startOpen = warnings.size <= 5)
        if (infos.isNotEmpty()) IssueBox("${infos.size} notes", infos.map { it.toString() }, error = false, startOpen = false)

        SectionLabel("Books found")
        parsed.books.forEach { b ->
            var open by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().animateContentSize().clickable { open = !open }.padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${b.chapters.size} ch · ${b.chapters.sumOf { it.verses.size }} v", color = muted, style = MaterialTheme.typography.bodySmall)
                    CIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, null, Modifier.size(18.dp))
                }
                if (open) {
                    b.chapters.forEach { ch ->
                        val first = ch.verses.firstOrNull()
                        Text(
                            "${b.chapterLabel ?: "Chapter"} ${ch.number}: ${countOf(ch.verses.size, "verse")}" +
                                (first?.let { " — ${it.label} ${it.text.replace('\n', ' ')}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Text(
            "Importing adds a new, separate collection. Existing texts, bookmarks, notes and highlights are not changed.",
            style = MaterialTheme.typography.bodySmall,
            fontStyle = FontStyle.Italic,
            color = muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(onClick = { onConfirm(name, abbr) }, enabled = parsed.canImport && name.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Import") }
        }
        Spacer(Modifier.height(24.dp))
    }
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
