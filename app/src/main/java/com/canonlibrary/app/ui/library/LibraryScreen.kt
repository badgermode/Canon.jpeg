package com.canonlibrary.app.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.OrphanGroup
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.SourceType
import com.canonlibrary.app.importer.BundledLibrary
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.CollectionPickerDialog
import com.canonlibrary.app.ui.components.ConfirmDialog
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.components.countOf
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    val collections = c.library.collections.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val currentUid = c.settings.currentCollectionUid.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val orphans = c.annotations.orphanGroups().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    suspend fun bundled(): List<BundledLibrary.Bundled> = c.bundled.available()

    fun select(col: CollectionEntity) {
        viewModelScope.launch {
            val pos = c.settings.position.first()
            val resolved = c.library.resolve(col, pos?.bookName, pos?.chapter, pos?.verseLabel)
            if (resolved != null) c.settings.setPosition(resolved) else c.settings.setCurrentCollection(col.uid)
        }
    }

    fun remove(col: CollectionEntity) {
        viewModelScope.launch {
            c.library.deleteCollection(col.id)
            c.ensureCurrentCollection()
            messages.emit("${col.name} was removed. Its annotations were kept.")
        }
    }

    fun rename(col: CollectionEntity, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            c.db.libraryDao().renameCollection(col.id, name.trim())
            c.annotations.renameCollectionIn(col.uid, name.trim())
        }
    }

    fun export(context: android.content.Context, col: CollectionEntity, uri: Uri) {
        viewModelScope.launch {
            try {
                val json = c.exporter.export(col.id)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) }
                        ?: error("Could not open the file for writing")
                }
                messages.emit("${col.name} was exported.")
            } catch (e: Exception) {
                messages.emit("Export failed: ${e.message}")
            }
        }
    }

    fun installBundled(b: BundledLibrary.Bundled) {
        viewModelScope.launch {
            try {
                c.bundled.install(b.asset)
                c.ensureCurrentCollection()
                messages.emit("${b.name} was installed.")
            } catch (e: Exception) {
                messages.emit("Could not install ${b.name}: ${e.message}")
            }
        }
    }

    fun moveOrphans(group: OrphanGroup, target: CollectionEntity) {
        viewModelScope.launch {
            c.annotations.moveAnnotations(group.collectionUid, target)
            messages.emit("Annotations moved to ${target.name}.")
        }
    }
}

@Composable
fun LibraryScreen(container: AppContainer, nav: Nav) {
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val collections by vm.collections.collectAsState()
    val currentUid by vm.currentUid.collectAsState()
    val orphans by vm.orphans.collectAsState()
    val bundled by produceState<List<BundledLibrary.Bundled>>(emptyList(), collections) { value = vm.bundled() }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var toRemove by remember { mutableStateOf<CollectionEntity?>(null) }
    var toRename by remember { mutableStateOf<CollectionEntity?>(null) }
    var toExport by remember { mutableStateOf<CollectionEntity?>(null) }
    var moving by remember { mutableStateOf<OrphanGroup?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val col = toExport
        if (uri != null && col != null) vm.export(context, col, uri)
        toExport = null
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val muted = LocalCanonColors.current.muted
    val missingBundled = bundled.filter { b -> collections.none { it.uid == b.id } }

    Scaffold(
        topBar = { CanonTopBar("Library", onBack = { nav.back() }) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
            item { SectionLabel("Installed texts", Modifier.padding(vertical = 8.dp)) }
            items(collections, key = { it.uid }) { col ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { vm.select(col) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = col.uid == currentUid, onClick = { vm.select(col) })
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(col.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${countOf(col.bookCount, "book")} · ${countOf(col.chapterCount, "chapter")} · ${countOf(col.verseCount, "verse")}",
                            style = MaterialTheme.typography.bodySmall, color = muted,
                        )
                        Text(sourceLine(col), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { CIcon(R.drawable.ic_more_vert, "More for ${col.name}") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Export as JSON") }, leadingIcon = { CIcon(R.drawable.ic_download, null) }, onClick = {
                                menu = false; toExport = col; exportLauncher.launch(col.name.replace(Regex("[^A-Za-z0-9 ._-]"), "") + ".json")
                            })
                            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { CIcon(R.drawable.ic_edit, null) }, onClick = { menu = false; toRename = col })
                            DropdownMenuItem(text = { Text("Remove…") }, leadingIcon = { CIcon(R.drawable.ic_delete, null) }, onClick = { menu = false; toRemove = col })
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            item {
                Spacer(Modifier.height(20.dp))
                SectionLabel("Add a text")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { nav.import("pdf") }, modifier = Modifier.weight(1f)) {
                        CIcon(R.drawable.ic_pdf, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(8.dp)); Text("Import PDF")
                    }
                    FilledTonalButton(onClick = { nav.import("json") }, modifier = Modifier.weight(1f)) {
                        CIcon(R.drawable.ic_data_object, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(8.dp)); Text("Import JSON")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Files are read entirely on this phone, and you review what was found before anything is added. " +
                        "PDFs need selectable text (not scanned images). For texts that do not convert well from PDF, use the JSON format described in the README.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
            if (missingBundled.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(24.dp))
                    SectionLabel("Built-in texts not installed")
                }
                items(missingBundled, key = { "b-" + it.id }) { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(b.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { vm.installBundled(b) }) { Text("Install") }
                    }
                }
            }
            if (orphans.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(24.dp))
                    SectionLabel("Annotations from removed texts")
                    Text(
                        "These bookmarks, notes and highlights belong to texts that are no longer installed. They are kept, and you can move them onto another text (for example a newer edition).",
                        style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                items(orphans, key = { "o-" + it.collectionUid }) { g ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.collectionName, style = MaterialTheme.typography.bodyLarge)
                            Text("${g.count} ${if (g.count == 1) "annotation" else "annotations"}", style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                        OutlinedButton(onClick = { moving = g }, enabled = collections.isNotEmpty()) { Text("Move to…") }
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }

    toRemove?.let { col ->
        ConfirmDialog(
            title = "Remove ${col.name}?",
            text = "Its text will be deleted from this phone. Your bookmarks, notes and highlights are kept and can be moved to another text later." +
                if (col.sourceType == SourceType.BUNDLED) " You can reinstall this built-in text at any time." else " To read it again you will need to import it again.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = { vm.remove(col) },
            onDismiss = { toRemove = null },
        )
    }
    toRename?.let { col ->
        var name by remember(col.uid) { mutableStateOf(col.name) }
        AlertDialog(
            onDismissRequest = { toRename = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(col, name); toRename = null }, enabled = name.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { toRename = null }) { Text("Cancel") } },
        )
    }
    moving?.let { g ->
        CollectionPickerDialog(collections, null, onPick = { vm.moveOrphans(g, it) }, onDismiss = { moving = null })
    }
}

private fun sourceLine(c: CollectionEntity): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(c.importedAt))
    return when (c.sourceType) {
        SourceType.BUNDLED -> "Built-in · ${c.sourceName ?: ""}".trimEnd(' ', '·')
        SourceType.PDF -> "Imported from PDF ${c.sourceName ?: ""} · $date"
        else -> "Imported from JSON ${c.sourceName ?: ""} · $date"
    }
}
