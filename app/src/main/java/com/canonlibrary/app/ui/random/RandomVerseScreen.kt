package com.canonlibrary.app.ui.random

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.R
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.Refs
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.VerseWithContext
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.reader.effectiveFontSize
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.ui.theme.readingFontFamily
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RandomVerseViewModel(private val c: AppContainer) : ViewModel() {
    val verse = MutableStateFlow<Pair<CollectionEntity, VerseWithContext>?>(null)
    val settings = c.settings.readerSettings.stateIn(viewModelScope, SharingStarted.Eagerly, ReaderSettings())

    /** Picks a uniformly random verse from the whole of the selected collection. */
    fun next() {
        viewModelScope.launch {
            val uid = c.settings.currentCollectionUid.first()
            val col = uid?.let { c.library.collection(it) } ?: c.library.collections().firstOrNull() ?: return@launch
            val v = c.library.randomVerse(col.id) ?: return@launch
            verse.value = col to v
        }
    }
}

@Composable
fun RandomVerseScreen(container: AppContainer, nav: Nav) {
    val vm: RandomVerseViewModel = viewModel { RandomVerseViewModel(container) }
    val current by vm.verse.collectAsState()
    val settings by vm.settings.collectAsState()
    LaunchedEffect(Unit) { if (vm.verse.value == null) vm.next() }

    Scaffold(
        topBar = { CanonTopBar("Random verse", subtitle = current?.first?.name, onBack = { nav.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val pair = current
            if (pair != null) {
                val (col, v) = pair
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        SectionLabel(col.name)
                        val size = effectiveFontSize(settings).value * 1.1f
                        Text(
                            v.verse.text,
                            style = TextStyle(
                                fontFamily = readingFontFamily(settings.font),
                                fontSize = size.sp,
                                lineHeight = (size * settings.lineSpacing).sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                        )
                        Text(
                            "— ${Refs.verse(v)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = LocalCanonColors.current.verseNumber,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { nav.reader(col.uid, v.bookName, v.chapterNumber, v.verse.label) }, modifier = Modifier.weight(1f)) {
                        CIcon(R.drawable.ic_menu_book, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Read in context")
                    }
                    FilledTonalButton(onClick = vm::next, modifier = Modifier.weight(1f)) {
                        CIcon(R.drawable.ic_shuffle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(8.dp))
                        Text("Another")
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
