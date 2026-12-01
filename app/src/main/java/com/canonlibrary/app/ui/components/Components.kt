package com.canonlibrary.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.db.BookEntity
import com.canonlibrary.app.data.db.ChapterEntity
import com.canonlibrary.app.data.db.VerseKey
import com.canonlibrary.app.data.db.SectionKind
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.ui.theme.SmallCapsLabel

@Composable
fun CIcon(@DrawableRes id: Int, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(painterResource(id), contentDescription = contentDescription, modifier = modifier, tint = tint)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CanonTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = {
            Column(
                modifier = if (onTitleClick != null) Modifier.clickable(onClick = onTitleClick) else Modifier,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onTitleClick != null) CIcon(R.drawable.ic_expand_more, "Choose", Modifier.size(20.dp))
                }
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = LocalCanonColors.current.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { CIcon(R.drawable.ic_arrow_back, "Back") }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
        ),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = SmallCapsLabel,
        color = LocalCanonColors.current.muted,
        modifier = modifier,
    )
}

@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = LocalCanonColors.current.muted, textAlign = TextAlign.Center)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun CollectionPickerDialog(
    collections: List<CollectionEntity>,
    currentUid: String?,
    onPick: (CollectionEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Translation or collection") },
        text = {
            LazyColumn {
                items(collections, key = { it.uid }) { c ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(c); onDismiss() }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = c.uid == currentUid, onClick = { onPick(c); onDismiss() })
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(c.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${countOf(c.bookCount, "book")} · ${countOf(c.verseCount, "verse")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalCanonColors.current.muted,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

enum class PickerStep { BOOK, CHAPTER, VERSE }

/**
 * Work → section → verse picker. Bible-like texts keep Book › Chapter › Verse with the
 * numbers exactly as the collection has them (Psalm 3, 4, 5 … or verse 25a). Works with
 * named sections list the sections by name (Ode 1, Introduction, Book II › Chapter 3), and
 * an unnumbered section offers its paragraphs by position and opening words instead of
 * verse numbers.
 */
@Composable
fun ReferencePickerDialog(
    container: AppContainer,
    collection: CollectionEntity,
    initialBook: String?,
    initialChapter: Int?,
    startStep: PickerStep,
    onDismiss: () -> Unit,
    onPick: (book: String, chapter: Int, verse: String?) -> Unit,
    chooseVerse: Boolean = true,
) {
    var step by rememberSaveable { mutableStateOf(startStep) }
    var bookName by rememberSaveable { mutableStateOf(initialBook) }
    var chapterNumber by rememberSaveable { mutableStateOf(initialChapter) }

    val books by produceState<List<BookEntity>>(emptyList(), collection.id) {
        value = container.library.books(collection.id)
    }
    val book = books.firstOrNull { it.name.equals(bookName, ignoreCase = true) } ?: books.firstOrNull()
    val chapters by produceState<List<ChapterEntity>>(emptyList(), book?.id) {
        value = book?.let { container.library.chapters(it.id) } ?: emptyList()
    }
    val chapter = chapters.firstOrNull { it.number == chapterNumber }
    val blocks by produceState<List<VerseKey>>(emptyList(), chapter?.id) {
        value = chapter?.let { container.library.verseKeys(it.id) } ?: emptyList()
    }
    val named = chapters.any { it.label != null || it.kind != null }
    val sectionNoun = when {
        !named -> book?.chapterLabel ?: "Chapter"
        else -> chapters.map { it.kind }.distinct().singleOrNull()?.let { k -> Refs.noun(k).takeIf { k != SectionKind.TEXT } } ?: "Section"
    }
    val numberedBlocks = blocks.filter { it.printedLabel != null }
    val byNumber = numberedBlocks.isNotEmpty() && numberedBlocks.size * 2 >= blocks.size
    val blockNoun = if (byNumber || blocks.isEmpty()) "Verse" else Refs.blockNoun(blocks.first().kind)
    fun shortName(c: ChapterEntity) = if (c.label == null && c.kind == null) "${c.number}" else Refs.section(book?.name ?: "", book?.chapterLabel, c.number, c.label, c.kind, c.numbered)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Crumb(if (named) "Work" else "Book", step == PickerStep.BOOK) { step = PickerStep.BOOK }
                Text(" › ", color = LocalCanonColors.current.muted)
                Crumb(book?.let { if (step == PickerStep.BOOK) sectionNoun else it.abbreviation ?: it.name } ?: sectionNoun, step == PickerStep.CHAPTER) {
                    if (book != null) step = PickerStep.CHAPTER
                }
                if (chooseVerse) {
                    Text(" › ", color = LocalCanonColors.current.muted)
                    Crumb(chapter?.let { if (step == PickerStep.VERSE) blockNoun else shortName(it) } ?: blockNoun, step == PickerStep.VERSE) {
                        if (chapter != null) step = PickerStep.VERSE
                    }
                }
            }
        },
        text = {
            Box(Modifier.heightIn(min = 200.dp, max = 460.dp)) {
                when (step) {
                    PickerStep.BOOK -> LazyColumn {
                        items(books, key = { it.id }) { b ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    bookName = b.name
                                    chapterNumber = null
                                    step = PickerStep.CHAPTER
                                }.padding(vertical = 12.dp, horizontal = 4.dp),
                            ) {
                                Text(
                                    b.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (b.name == book?.name) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                Text(
                                    listOfNotNull(b.author?.let { "by $it" }, countOf(b.chapterCount, (b.chapterLabel ?: "chapter").lowercase()))
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalCanonColors.current.muted,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    PickerStep.CHAPTER -> if (!named) {
                        NumberGrid(chapters.map { it.number.toString() to it.number.toString() }, chapterNumber?.toString()) { picked ->
                            val n = picked.toInt()
                            chapterNumber = n
                            if (chooseVerse) step = PickerStep.VERSE else book?.let { onPick(it.name, n, null); onDismiss() }
                        }
                    } else {
                        LazyColumn {
                            items(chapters, key = { it.id }) { c ->
                                Column(
                                    Modifier.fillMaxWidth().clickable {
                                        chapterNumber = c.number
                                        if (chooseVerse && c.verseCount > 0) step = PickerStep.VERSE
                                        else book?.let { onPick(it.name, c.number, null); onDismiss() }
                                    }.padding(start = (4 + c.level * 16).dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                ) {
                                    Text(
                                        shortName(c),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (c.number == chapterNumber) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    c.title?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalCanonColors.current.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                    PickerStep.VERSE -> Column {
                        val word = book?.let { b -> chapter?.let { Refs.sectionWord(b, it) } } ?: "chapter"
                        TextButton(onClick = {
                            val b = book ?: return@TextButton
                            val c = chapter ?: return@TextButton
                            onPick(b.name, c.number, null); onDismiss()
                        }) { Text("Open the whole $word") }
                        when {
                            blocks.isEmpty() -> Text(
                                "This $word has no text in this collection.",
                                color = LocalCanonColors.current.muted,
                                modifier = Modifier.padding(8.dp),
                            )
                            byNumber -> NumberGrid(numberedBlocks.map { it.label to it.printedLabel!! }, null) { key ->
                                val b = book ?: return@NumberGrid
                                val c = chapter ?: return@NumberGrid
                                onPick(b.name, c.number, key); onDismiss()
                            }
                            else -> LazyColumn {
                                items(blocks, key = { it.label }) { v ->
                                    Column(
                                        Modifier.fillMaxWidth().clickable {
                                            val b = book ?: return@clickable
                                            val c = chapter ?: return@clickable
                                            onPick(b.name, c.number, v.label); onDismiss()
                                        }.padding(vertical = 8.dp, horizontal = 4.dp),
                                    ) {
                                        Text(
                                            v.printedLabel?.let { "Verse $it" } ?: "${Refs.blockNoun(v.kind)} ${Refs.blockPosition(v.label)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = LocalCanonColors.current.verseNumber,
                                        )
                                        Text(v.preview.replace('\n', ' '), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Crumb(text: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = if (active) MaterialTheme.colorScheme.onSurface else LocalCanonColors.current.muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp).widthIn(max = 140.dp),
    )
}

/** A grid of numbers; each entry is (key, number as shown), so a number printed twice stays two separate choices. */
@Composable
private fun NumberGrid(entries: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit) {
    LazyVerticalGrid(columns = GridCells.Adaptive(56.dp), contentPadding = PaddingValues(4.dp)) {
        items(entries, key = { it.first }) { (key, shown) ->
            Surface(
                onClick = { onPick(key) },
                shape = RoundedCornerShape(10.dp),
                color = if (key == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.padding(4.dp).aspectRatio(1.15f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(shown, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** A tappable selector field (label above, value below) used on the home screen. */
@Composable
fun SelectorField(label: String, value: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = LocalCanonColors.current.muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    value,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(2.dp))
                CIcon(R.drawable.ic_expand_more, null, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun rememberFlag(initial: Boolean = false) = remember { mutableStateOf(initial) }

/** "1 book", "11 books", "1,521 verses". */
fun countOf(n: Int, singular: String, plural: String = singular + "s") = "${"%,d".format(n)} ${if (n == 1) singular else plural}"
