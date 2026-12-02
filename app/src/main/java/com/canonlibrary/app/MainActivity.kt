package com.canonlibrary.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import com.canonlibrary.app.data.ReaderSettings
import com.canonlibrary.app.ui.CanonRoot
import com.canonlibrary.app.ui.theme.CanonTheme
import com.canonlibrary.app.ui.theme.isDarkTheme
import com.canonlibrary.app.widget.DailyVerseScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** A request to open a specific verse (from the widget). */
data class OpenVerseRequest(val collectionUid: String?, val book: String, val chapter: Int, val verse: String?, val nonce: Long = System.nanoTime())

class MainActivity : ComponentActivity() {

    private val openRequests = MutableStateFlow<OpenVerseRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        val container = appContainer
        setContent {
            val settings by container.settings.readerSettings.collectAsState(initial = ReaderSettings())
            val dark = isDarkTheme(settings.themeMode, isSystemInDarkTheme())
            LaunchedEffect(dark) {
                val bg = if (dark) 0xFF1B1916.toInt() else 0xFFF4EDE1.toInt()
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, bg),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, bg),
                )
            }
            CanonTheme(settings.themeMode) {
                CanonRoot(container = container, openRequests = openRequests, onRequestHandled = { openRequests.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Opening the app is a reliable moment to make sure the widget shows today's verse.
        lifecycleScope.launch { DailyVerseScheduler.refreshNow(this@MainActivity) }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != ACTION_OPEN_VERSE) return
        val book = intent.getStringExtra(EXTRA_BOOK) ?: return
        openRequests.value = OpenVerseRequest(
            collectionUid = intent.getStringExtra(EXTRA_COLLECTION),
            book = book,
            chapter = intent.getIntExtra(EXTRA_CHAPTER, 1),
            verse = intent.getStringExtra(EXTRA_VERSE),
        )
    }

    companion object {
        const val ACTION_OPEN_VERSE = "com.canonlibrary.app.OPEN_VERSE"
        const val EXTRA_COLLECTION = "collection"
        const val EXTRA_BOOK = "book"
        const val EXTRA_CHAPTER = "chapter"
        const val EXTRA_VERSE = "verse"
    }
}
