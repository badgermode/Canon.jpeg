package com.canonlibrary.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.BuildConfig
import com.canonlibrary.app.R
import com.canonlibrary.app.backup.BackupException
import com.canonlibrary.app.backup.BackupFile
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.data.ReadingFont
import com.canonlibrary.app.data.ThemeMode
import com.canonlibrary.app.ui.Nav
import com.canonlibrary.app.ui.components.CIcon
import com.canonlibrary.app.ui.components.CanonTopBar
import com.canonlibrary.app.ui.components.SectionLabel
import com.canonlibrary.app.ui.reader.readingStyle
import com.canonlibrary.app.ui.theme.LocalCanonColors
import com.canonlibrary.app.widget.DailyVerseScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SettingsScreen(container: AppContainer, nav: Nav) {
    val settings by container.settings.readerSettings.collectAsState(initial = ReaderSettings())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingRestore by remember { mutableStateOf<BackupFile?>(null) }
    val muted = LocalCanonColors.current.muted

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                val json = container.backup.createBackup()
                writeText(context, uri, json)
                "Backup saved."
            } catch (e: Exception) {
                "Backup failed: ${e.message}"
            }
            snackbar.showSnackbar(msg)
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }
                    ?: throw BackupException("The file could not be opened.")
                pendingRestore = container.backup.read(text)
            } catch (e: BackupException) {
                snackbar.showSnackbar(e.message ?: "Not a backup file.")
            } catch (e: Exception) {
                snackbar.showSnackbar("The file could not be read.")
            }
        }
    }

    Scaffold(
        topBar = { CanonTopBar("Settings", onBack = { nav.back() }) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionLabel("Reading")
            ReadingControls(container, settings, showTheme = true)
            SettingSwitch("Show section headings", settings.showHeadings) { scope.launch { container.settings.setShowHeadings(it) } }
            SettingSwitch("Show verse references and marks", settings.showMarkers) { scope.launch { container.settings.setShowMarkers(it) } }
            Text(
                "References and marks are extras some texts print with each verse, such as “[Lk. 3:1] (A)” and doctrine notes.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel("Your data")
            Text(
                "Everything is stored only on this phone. A backup file contains your bookmarks, notes, highlights, collections, reading position and preferences (not the texts themselves). Keep a copy somewhere safe; restoring merges it with what is already here.",
                style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("gospel-backup-${LocalDate.now()}.json") }, modifier = Modifier.weight(1f)) {
                    CIcon(R.drawable.ic_backup, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Back up")
                }
                OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, modifier = Modifier.weight(1f)) {
                    CIcon(R.drawable.ic_restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Restore")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionLabel("About")
            Text("Gospel ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Text(
                "A private library of sacred texts. Works entirely offline: no account, no advertising, no analytics, no tracking. The app has no permission to use the internet.",
                style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            Text(
                "Built-in texts: Evangelion and Letters, from True Testament, Seventh Edition (v7.6), © 2026 True Testament Publishing, CC BY-NC-ND 4.0; The Marcionite Psalter, compiled from the World English Bible. " +
                    "EB Garamond font: SIL Open Font License 1.1. Icons: Material Symbols, Apache License 2.0. PDF reading: PdfBox-Android, Apache License 2.0.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            TextButton(onClick = nav::sources) { Text("Sources and licences") }
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingRestore?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup?") },
            text = {
                Text(
                    "From ${file.exportedAt.take(10)}: ${file.bookmarks.size} bookmarks, ${file.notes.size} notes, ${file.highlights.size} highlights" +
                        (if (file.preferences.isNotEmpty()) " and your preferences" else "") +
                        ". These are merged with your current data; nothing is deleted.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    scope.launch {
                        val r = container.backup.restore(file)
                        container.ensureCurrentCollection()
                        DailyVerseScheduler.refreshNow(context)
                        snackbar.showSnackbar(
                            "Restored ${r.bookmarks} bookmarks, ${r.notes} notes and ${r.highlights} highlights" +
                                (if (r.collections > 0) ", and ${r.collections} ${if (r.collections == 1) "collection" else "collections"}." else "."),
                        )
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }
}

private suspend fun writeText(context: Context, uri: Uri, text: String) = withContext(Dispatchers.IO) {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Could not open the file")
}

/** Theme, font, size and spacing controls with a live preview; shared by Settings and the reader. */
@Composable
fun ReadingControls(container: AppContainer, settings: ReaderSettings, showTheme: Boolean) {
    val scope = rememberCoroutineScope()
    val muted = LocalCanonColors.current.muted
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showTheme) {
            Text("Appearance", style = MaterialTheme.typography.bodyMedium, color = muted)
            Segmented(
                options = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
                selected = settings.themeMode,
            ) { scope.launch { container.settings.setThemeMode(it) } }
        }
        Text("Font", style = MaterialTheme.typography.bodyMedium, color = muted)
        Segmented(
            options = listOf(ReadingFont.SERIF to "Serif", ReadingFont.GARAMOND to "Garamond", ReadingFont.SANS to "Sans"),
            selected = settings.font,
        ) { scope.launch { container.settings.setFont(it) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Text size", style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.width(96.dp))
            Slider(
                value = settings.fontSizeSp,
                onValueChange = { v -> scope.launch { container.settings.setFontSize(v) } },
                valueRange = ReaderSettings.MIN_FONT..ReaderSettings.MAX_FONT,
                steps = (ReaderSettings.MAX_FONT - ReaderSettings.MIN_FONT).toInt() - 1,
                modifier = Modifier.weight(1f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Line spacing", style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.width(96.dp))
            Slider(
                value = settings.lineSpacing,
                onValueChange = { v -> scope.launch { container.settings.setLineSpacing((v * 20).toInt() / 20f) } },
                valueRange = ReaderSettings.MIN_SPACING..ReaderSettings.MAX_SPACING,
                modifier = Modifier.weight(1f),
            )
        }
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Text(
                "In the beginning was the Word, and the reader sat quietly with the page.",
                style = readingStyle(settings, MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = {},
            ) { Text(label) }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
