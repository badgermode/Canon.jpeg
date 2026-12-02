package com.canonlibrary.app.ui.study

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canonlibrary.app.R
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.theme.LocalCanonColors

/** One credited source: what it supplies, where it comes from, under which licence. */
private data class Source(val layer: String, val source: String, val licence: String)

private val studySources = listOf(
    Source("Hebrew and Aramaic text, morphology", "Open Scriptures Hebrew Bible (morphhb), on the Westminster Leningrad Codex", "CC BY 4.0 (the Westminster Leningrad Codex is in the public domain)"),
    Source("Greek text", "SBL Greek New Testament, © 2010 Society of Biblical Literature and Logos Bible Software", "CC BY 4.0"),
    Source("Greek morphology and lemmas", "MorphGNT, J. K. Tauber", "CC BY-SA 3.0"),
    Source("English verses", "Berean Standard Bible", "Public domain"),
    Source("Word glosses (aligned with the BSB) and BSB rendering counts", "Bíblia Interlinear project (github.com/josafams/biblia-interlinear)", "CC BY-SA 4.0"),
    Source("Lexicon: transliteration, pronunciation, origin, definition", "James Strong's dictionary, Open Scriptures digital edition, via Bíblia Interlinear", "CC BY-SA"),
)

private val textSources = listOf(
    Source("Evangelion and Letters", "True Testament, Seventh Edition (v7.6), © 2026 True Testament Publishing", "CC BY-NC-ND 4.0"),
    Source("The Marcionite Psalter", "Compiled from the World English Bible", "Public domain"),
    Source("Berean Standard Bible New Testament", "Berean Standard Bible", "Public domain"),
)

private val otherSources = listOf(
    Source("EB Garamond font", "Georg Duffner", "SIL Open Font License 1.1"),
    Source("Noto Serif Hebrew font (Hebrew in Study)", "The Noto Project Authors", "SIL Open Font License 1.1"),
    Source("Icons", "Material Symbols, Google", "Apache License 2.0"),
    Source("PDF reading", "PdfBox-Android", "Apache License 2.0"),
)

/** Sources and licences: every text, dataset, font and library in the app, credited. */
@Composable
fun SourcesScreen(nav: Nav) {
    val muted = LocalCanonColors.current.muted
    Scaffold(
        topBar = { CanonTopBar("Sources and licences", onBack = { nav.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionLabel("Study: Hebrew Bible and Greek New Testament")
            studySources.forEach { SourceRow(it) }
            Text(
                "The word glosses were aligned with the Berean Standard Bible by the Bíblia Interlinear project, partly by machine; they are not part of the BSB. " +
                    "Glosses shown in italics are the word's most common BSB rendering, or were given by rule, rather than matched to the verse. " +
                    "The transliteration under each word is that of its dictionary form. " +
                    "Because the glosses and the lexicon are under CC BY-SA, the Study data stays under CC BY-SA 4.0 if it is shared, with the credits above. " +
                    "The data was assembled from the Bíblia Interlinear export by tools/study-data in the app's source.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel("Built-in texts")
            textSources.forEach { SourceRow(it) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel("Fonts and software")
            otherSources.forEach { SourceRow(it) }
            LicenceText("EB Garamond: SIL Open Font License", "licenses/EB-Garamond-OFL.txt")
            LicenceText("Noto Serif Hebrew: SIL Open Font License", "licenses/Noto-Serif-Hebrew-OFL.txt")
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SourceRow(s: Source) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(s.layer, style = MaterialTheme.typography.titleMedium)
        Text(s.source, style = MaterialTheme.typography.bodyMedium)
        Text(s.licence, style = MaterialTheme.typography.labelMedium, color = LocalCanonColors.current.verseNumber)
    }
}

/** A licence's full text, from the app's assets, shown on request. */
@Composable
private fun LicenceText(title: String, asset: String) {
    val context = LocalContext.current
    var open by rememberSaveable(asset) { mutableStateOf(false) }
    val text = remember(asset, open) {
        if (!open) "" else runCatching { context.assets.open(asset).bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                CIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, if (open) "Hide the licence" else "Show the licence", Modifier.size(20.dp))
            }
            if (open) {
                Spacer(Modifier.height(8.dp))
                Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp))
            }
        }
    }
}
