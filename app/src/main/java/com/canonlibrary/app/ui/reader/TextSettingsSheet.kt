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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextSettingsSheet(container: AppContainer, settings: ReaderSettings, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            ReadingControls(container, settings, showTheme = true)
        }
    }
}
