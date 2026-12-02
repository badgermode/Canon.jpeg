package com.canonlibrary.app.ui.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.study.StudyKeys
import com.canonlibrary.app.study.StudySearchKind
import com.canonlibrary.app.study.StudySearchResults
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.StudySearchRoute
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.EmptyState
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.theme.LocalCanonColors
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
class StudySearchViewModel(private val c: AppContainer, route: StudySearchRoute) : ViewModel() {
    val query = MutableStateFlow(route.query)

    /** The text searched; a Strong's number picks the text it belongs to. */
    val text = MutableStateFlow(StudyTexts.of(route.collectionUid) ?: StudyTexts.GREEK)

    val results: StateFlow<StudySearchResults?> = combine(query.debounce(250), text) { q, t -> q to t }
        .mapLatest { (q, t) ->
            if (q.isBlank()) return@mapLatest null
            val target = StudyKeys.strong(q)?.let { StudyTexts.forStrong(it) } ?: t
            val col = c.library.collection(target.uid) ?: return@mapLatest null
            c.study.search(target, col.id, q)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

/**
 * Search in a Study text: by Strong's number ("G3056"), by Hebrew or Greek word (accents and vowel
 * points ignored), or by English and transliteration. Matching dictionary entries are listed first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudySearchScreen(container: AppContainer, nav: Nav, route: StudySearchRoute) {
    val vm: StudySearchViewModel = viewModel { StudySearchViewModel(container, route) }
    val query by vm.query.collectAsState()
    val text by vm.text.collectAsState()
    val results by vm.results.collectAsState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val extras = LocalCanonColors.current
    LaunchedEffect(Unit) { if (route.query.isEmpty()) focus.requestFocus() }

    Scaffold(
        topBar = { CanonTopBar("Search", subtitle = "Study · ${text.shortName}", onBack = { nav.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                singleLine = true,
                placeholder = { Text("Word, Strong's number or English") },
                leadingIcon = { CIcon(R.drawable.ic_search, null, Modifier.size(20.dp)) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { CIcon(R.drawable.ic_close, "Clear") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyTexts.ALL.forEach { t ->
                    FilterChip(selected = text == t, onClick = { vm.text.value = t }, label = { Text(t.shortName) })
                }
            }
            val r = results
            when {
                query.isBlank() -> EmptyState(
                    "Search the ${text.shortName}",
                    "Type a Strong's number (G3056, H430), a ${if (text.rightToLeft) "Hebrew" else "Greek"} word (accents and vowel points are ignored), " +
                        "a transliteration (logos, elohim), or English words from the Berean Standard Bible.",
                )
                r == null -> Unit
                r.hits.isEmpty() && r.words.isEmpty() -> EmptyState("Nothing found", "Try fewer or different words, or the other text.")
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (r.words.isNotEmpty()) {
                        item(key = "words") {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SectionLabel(if (r.kind == StudySearchKind.STRONG) "Word" else "Words")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    r.words.forEach { e ->
                                        val t = StudyTexts.forStrong(e.key) ?: text
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier.clickable(enabled = r.kind != StudySearchKind.STRONG) { vm.query.value = e.key },
                                        ) {
                                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                                Text(e.lemma, style = TextStyle(fontFamily = originalFont(t), fontSize = 20.sp, textDirection = if (t.rightToLeft) TextDirection.Rtl else TextDirection.Ltr))
                                                Text("${e.transliteration} · ${e.key}", style = MaterialTheme.typography.labelMedium, color = extras.muted)
                                                if (r.kind == StudySearchKind.STRONG) {
                                                    Text(e.definition, style = MaterialTheme.typography.bodyMedium)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "count") {
                        Text(
                            when {
                                r.hits.isEmpty() -> "No verses"
                                r.total > r.hits.size -> "${"%,d".format(r.total)} verses · showing the first ${r.hits.size}"
                                else -> "${"%,d".format(r.total)} ${if (r.total == 1) "verse" else "verses"}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = extras.muted,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    items(r.hits, key = { it.verse.verse.id }) { h ->
                        val v = h.verse
                        val t = StudyTexts.of(v.collectionUid) ?: text
                        Surface(onClick = { nav.reader(v.collectionUid, v.bookName, v.chapterNumber, v.verse.label) }, color = MaterialTheme.colorScheme.background) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(Refs.block(v), style = MaterialTheme.typography.labelLarge, color = extras.verseNumber)
                                if (h.matched.isNotEmpty()) {
                                    Text(
                                        h.matched.joinToString("   ") { "${it.original} ${displayGloss(it.gloss)}" },
                                        style = TextStyle(fontFamily = originalFont(t), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val english = v.verse.text.replace('\n', ' ')
                                val q = r.englishQuery
                                Text(
                                    if (english.isEmpty()) buildAnnotatedString { withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = extras.muted)) { append("Not in the text of the Berean Standard Bible.") } }
                                    else if (q == null) buildAnnotatedString { append(english) }
                                    else buildAnnotatedString {
                                        var pos = 0
                                        for (m in findMatchRanges(english, q)) {
                                            if (m.first > pos) append(english.substring(pos, m.first))
                                            withStyle(SpanStyle(background = extras.highlight.values.elementAt(1), fontWeight = FontWeight.SemiBold)) { append(english.substring(m.first, m.last + 1)) }
                                            pos = m.last + 1
                                        }
                                        if (pos < english.length) append(english.substring(pos))
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 4,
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
