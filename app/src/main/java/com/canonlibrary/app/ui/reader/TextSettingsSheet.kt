package com.canonlibrary.app.ui.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.ui.settings.ReadingControls
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.ui.components.SectionLabel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextSettingsSheet(container: AppContainer, settings: ReaderSettings, study: Boolean = false, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            if (study) StudyControls(container)
            ReadingControls(container, settings, showTheme = true)
        }
    }
}

/** The Study reader's one setting: which lines show under each original word. */
@Composable
private fun StudyControls(container: AppContainer) {
    val display by container.settings.studyDisplay.collectAsState(initial = SettingsRepository.StudyDisplay())
    val scope = rememberCoroutineScope()
    SectionLabel("Under each word")
    ToggleRow("Transliteration", display.transliteration) { v -> scope.launch { container.settings.setStudyShowTransliteration(v) } }
    ToggleRow("English gloss", display.gloss) { v -> scope.launch { container.settings.setStudyShowGloss(v) } }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 12.dp))
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
