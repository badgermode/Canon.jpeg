package com.canonlibrary.app.ui.search

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.SearchResults
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.EmptyState
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.util.SearchQuery
import com.canonlibrary.app.util.findMatchRanges
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")

    val collection: StateFlow<CollectionEntity?> = combine(c.library.collections, c.settings.currentCollectionUid) { cols, uid ->
        cols.firstOrNull { it.uid == uid } ?: cols.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Search every text in the library (in library order) instead of only the one being read. */
    val allTexts: StateFlow<Boolean> = c.settings.searchAllTexts.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val results: StateFlow<SearchResults?> = combine(query.debounce(250), collection, allTexts) { q, col, all -> Triple(q, col, all) }
        .mapLatest { (q, col, all) ->
            when {
                q.isBlank() -> null
                all -> c.library.search(null, SearchQuery.parse(q))
                col == null -> null
                else -> c.library.search(col.id, SearchQuery.parse(q))
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setAllTexts(v: Boolean) { viewModelScope.launch { c.settings.setSearchAllTexts(v) } }
}

@Composable
fun SearchScreen(container: AppContainer, nav: Nav) {
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val query by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val collection by vm.collection.collectAsState()
    val allTexts by vm.allTexts.collectAsState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }

    Scaffold(
        topBar = { CanonTopBar("Search", subtitle = if (allTexts) "All texts" else collection?.name, onBack = { nav.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                singleLine = true,
                placeholder = { Text("Word or phrase") },
                leadingIcon = { CIcon(R.drawable.ic_search, null, Modifier.size(20.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { CIcon(R.drawable.ic_close, "Clear") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !allTexts,
                    onClick = { vm.setAllTexts(false) },
                    label = { Text(collection?.name ?: "This text", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.weight(1f, fill = false),
                )
                FilterChip(selected = allTexts, onClick = { vm.setAllTexts(true) }, label = { Text("All texts") })
            }
            val r = results
            when {
                query.isBlank() -> EmptyState(
                    "Search ${if (allTexts) "all texts" else collection?.name ?: "the library"}",
                    "All the words you type must appear in the same verse or paragraph. Put a phrase in \"quotes\" to find it exactly. Accents and punctuation are ignored.",
                )
                r == null -> Unit
                r.verses.isEmpty() -> EmptyState("Nothing found", "Try fewer or different words" + if (allTexts) "." else ", or search all texts.")
                else -> {
                    Text(
                        if (r.total > r.verses.size) "${"%,d".format(r.total)} results · showing the first ${r.verses.size}"
                        else "${r.total} ${if (r.total == 1) "result" else "results"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = LocalCanonColors.current.muted,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    val highlightColor = LocalCanonColors.current.highlight.values.elementAt(1)
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(r.verses, key = { it.verse.id }) { v ->
                            Surface(
                                onClick = { nav.reader(v.collectionUid, v.bookName, v.chapterNumber, v.verse.label) },
                                color = MaterialTheme.colorScheme.background,
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(Refs.block(v), style = MaterialTheme.typography.labelLarge, color = LocalCanonColors.current.verseNumber)
                                    if (allTexts) Text(v.collectionName, style = MaterialTheme.typography.labelSmall, color = LocalCanonColors.current.muted)
                                    Text(
                                        highlighted(v.verse.text.replace('\n', ' '), r.query, highlightColor),
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 6,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(horizontal = 20.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun highlighted(text: String, query: SearchQuery, color: androidx.compose.ui.graphics.Color): AnnotatedString {
    val ranges = findMatchRanges(text, query)
    return buildAnnotatedString {
        var pos = 0
        for (r in ranges) {
            if (r.first > pos) append(text.substring(pos, r.first))
            withStyle(SpanStyle(background = color, fontWeight = FontWeight.SemiBold)) { append(text.substring(r.first, r.last + 1)) }
            pos = r.last + 1
        }
        if (pos < text.length) append(text.substring(pos))
    }
}
