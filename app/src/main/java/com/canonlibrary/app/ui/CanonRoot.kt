package com.canonlibrary.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.canonlibrary.app.AppContainer
import com.canonlibrary.app.OpenVerseRequest
import com.canonlibrary.app.ui.annotations.BookmarksScreen
import com.canonlibrary.app.ui.annotations.HighlightsScreen
import com.canonlibrary.app.ui.annotations.NoteEditorScreen
import com.canonlibrary.app.ui.annotations.NotesScreen
import com.canonlibrary.app.ui.home.HomeScreen
import com.canonlibrary.app.ui.library.ImportScreen
import com.canonlibrary.app.ui.library.LibraryScreen
import com.canonlibrary.app.ui.random.RandomVerseScreen
import com.canonlibrary.app.ui.reader.ReaderScreen
import com.canonlibrary.app.ui.search.SearchScreen
import com.canonlibrary.app.ui.settings.SettingsScreen
import com.canonlibrary.app.study.StudyTexts
import com.canonlibrary.app.ui.study.SourcesScreen
import com.canonlibrary.app.ui.study.StudyHomeScreen
import com.canonlibrary.app.ui.study.StudySearchScreen
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable data class ReaderRoute(val collectionUid: String, val book: String, val chapter: Int, val verse: String? = null)
@Serializable object SearchRoute
@Serializable object RandomRoute
@Serializable object BookmarksRoute
@Serializable object NotesRoute
@Serializable object HighlightsRoute
@Serializable data class NoteEditorRoute(
    val noteUid: String? = null,
    val collectionUid: String = "",
    val book: String = "",
    val chapter: Int = 0,
    val verse: String = "",
)
@Serializable object LibraryRoute
@Serializable object ImportRoute
@Serializable object SettingsRoute
@Serializable object StudyHomeRoute
@Serializable data class StudySearchRoute(val collectionUid: String, val query: String = "")
@Serializable object SourcesRoute

/** Navigation actions shared by the screens. */
class Nav(private val controller: NavHostController) {
    fun back() = controller.popBackStack()
    fun reader(collectionUid: String, book: String, chapter: Int, verse: String? = null) {
        // A Study text opens above the Study home when that is on the stack, so Back returns there.
        val study = StudyTexts.isStudy(collectionUid) && controller.currentBackStack.value.any { it.destination.hasRoute<StudyHomeRoute>() }
        controller.navigate(ReaderRoute(collectionUid, book, chapter, verse)) {
            // Keep a single reader on the stack.
            if (study) popUpTo<StudyHomeRoute> { inclusive = false } else popUpTo(HomeRoute) { inclusive = false }
            launchSingleTop = true
        }
    }
    fun study() = controller.navigate(StudyHomeRoute) { launchSingleTop = true }
    fun studySearch(collectionUid: String, query: String = "") = controller.navigate(StudySearchRoute(collectionUid, query))
    fun sources() = controller.navigate(SourcesRoute) { launchSingleTop = true }
    fun search() = controller.navigate(SearchRoute) { launchSingleTop = true }
    fun random() = controller.navigate(RandomRoute) { launchSingleTop = true }
    fun bookmarks() = controller.navigate(BookmarksRoute) { launchSingleTop = true }
    fun notes() = controller.navigate(NotesRoute) { launchSingleTop = true }
    fun highlights() = controller.navigate(HighlightsRoute) { launchSingleTop = true }
    fun library() = controller.navigate(LibraryRoute) { launchSingleTop = true }
    fun import() = controller.navigate(ImportRoute) { launchSingleTop = true }
    fun settings() = controller.navigate(SettingsRoute) { launchSingleTop = true }
    fun editNote(uid: String) = controller.navigate(NoteEditorRoute(noteUid = uid))
    fun newNote(collectionUid: String, book: String, chapter: Int, verse: String) =
        controller.navigate(NoteEditorRoute(null, collectionUid, book, chapter, verse))
}

@Composable
fun CanonRoot(container: AppContainer, openRequests: StateFlow<OpenVerseRequest?>, onRequestHandled: () -> Unit) {
    val ready by container.ready.collectAsState()
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        if (!ready) {
            PreparingLibrary()
            return@Surface
        }
        val controller = rememberNavController()
        val nav = Nav(controller)
        val request by openRequests.collectAsState()
        LaunchedEffect(request) {
            val r = request ?: return@LaunchedEffect
            val uid = r.collectionUid ?: container.settings.currentCollectionUid.first() ?: return@LaunchedEffect
            nav.reader(uid, r.book, r.chapter, r.verse)
            onRequestHandled()
        }
        NavHost(navController = controller, startDestination = HomeRoute) {
            composable<HomeRoute> { HomeScreen(container, nav) }
            composable<ReaderRoute> { entry -> ReaderScreen(container, nav, entry.toRoute()) }
            composable<SearchRoute> { SearchScreen(container, nav) }
            composable<RandomRoute> { RandomVerseScreen(container, nav) }
            composable<BookmarksRoute> { BookmarksScreen(container, nav) }
            composable<NotesRoute> { NotesScreen(container, nav) }
            composable<HighlightsRoute> { HighlightsScreen(container, nav) }
            composable<NoteEditorRoute> { entry -> NoteEditorScreen(container, nav, entry.toRoute()) }
            composable<LibraryRoute> { LibraryScreen(container, nav) }
            composable<ImportRoute> { ImportScreen(container, nav) }
            composable<SettingsRoute> { SettingsScreen(container, nav) }
            composable<StudyHomeRoute> { StudyHomeScreen(container, nav) }
            composable<StudySearchRoute> { entry -> StudySearchScreen(container, nav, entry.toRoute()) }
            composable<SourcesRoute> { SourcesScreen(nav) }
        }
    }
}

@Composable
private fun PreparingLibrary() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(strokeWidth = 2.dp)
            Text(
                "Preparing your library…",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}
