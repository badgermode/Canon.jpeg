package com.canonlibrary.app.ui.annotations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.VerseRefColumns
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.NoteEditorRoute
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.ConfirmDialog
import com.canonlibrary.app.ui.theme.LocalCanonColors
import kotlinx.coroutines.launch

/** Write or edit a note on one verse. Notes can be as long as you like and have several paragraphs. */
@Composable
fun NoteEditorScreen(container: AppContainer, nav: Nav, route: NoteEditorRoute) {
    var ref by remember { mutableStateOf<VerseRefColumns?>(null) }
    var body by rememberSaveable { mutableStateOf<String?>(null) }
    var original by remember { mutableStateOf("") }
    var noteUid by rememberSaveable { mutableStateOf(route.noteUid) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(route) {
        val uid = route.noteUid
        if (uid != null) {
            val n = container.annotations.note(uid)
            if (n == null) { missing = true; return@LaunchedEffect }
            ref = n.ref
            original = n.body
            if (body == null) body = n.body
        } else {
            val col = container.library.collection(route.collectionUid)
            val v = col?.let { container.library.findVerse(it.id, route.book, route.chapter, route.verse) }
            if (col == null || v == null) { missing = true; return@LaunchedEffect }
            ref = VerseRefColumns(col.uid, col.name, v.bookName, v.bookOrdinal, v.chapterNumber, v.verse.label, v.verse.seq, v.verse.text)
            if (body == null) body = ""
        }
        focus.requestFocus()
    }

    val text = body ?: ""
    val dirty = text != original
    fun save() {
        val r = ref ?: return
        val body = text.trim()
        val uid = noteUid
        original = text
        // The write runs in the app-wide scope, so it completes even though the editor closes at once.
        container.scope.launch {
            if (body.isBlank()) uid?.let { container.annotations.deleteNote(it) }
            else container.annotations.saveNote(uid, r, body)
        }
        nav.back()
    }
    BackHandler(enabled = dirty) { confirmDiscard = true }

    Scaffold(
        topBar = {
            CanonTopBar(
                title = if (route.noteUid == null) "New note" else "Note",
                subtitle = ref?.let { "${Refs.verse(it.bookName, it.chapter, it.verseLabel)} · ${it.collectionName}" },
                onBack = { if (dirty) confirmDiscard = true else nav.back() },
                actions = {
                    if (noteUid != null) IconButton(onClick = { confirmDelete = true }) { CIcon(R.drawable.ic_delete, "Delete note") }
                    IconButton(onClick = ::save, enabled = ref != null) { CIcon(R.drawable.ic_check, "Save note", tint = MaterialTheme.colorScheme.primary) }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())) {
            if (missing) {
                Text("This verse or note could not be found.", modifier = Modifier.padding(20.dp))
                return@Column
            }
            ref?.let {
                Text(
                    it.verseText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = LocalCanonColors.current.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            TextField(
                value = text,
                onValueChange = { body = it },
                placeholder = { Text("Write your note…") },
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).focusRequester(focus),
            )
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete note?",
            text = "This note will be deleted.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                val uid = noteUid
                original = text
                container.scope.launch { uid?.let { container.annotations.deleteNote(it) } }
                nav.back()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (confirmDiscard) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Save changes?") },
            text = { Text("You have unsaved changes to this note.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { confirmDiscard = false; save() }) { Text("Save") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDiscard = false; nav.back() }) { Text("Discard") } },
        )
    }
}
