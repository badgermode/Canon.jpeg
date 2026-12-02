package com.canonlibrary.app

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.canonlibrary.app.data.db.CanonDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.Clock

/** Plain Application used by Robolectric tests, so the real app start-up does not run. */
class TestApplication : Application()

/** Builds an isolated AppContainer: in-memory database and fresh DataStore files. */
object TestEnv {
    fun container(
        context: Context,
        clock: () -> Clock = { Clock.systemDefaultZone() },
        db: CanonDatabase = CanonDatabase.inMemory(context),
        dir: File = Files.createTempDirectory("canon-test").toFile(),
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        installStudy: Boolean = false,
    ): AppContainer {
        val settings = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "settings.preferences_pb") }
        val daily = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "daily.preferences_pb") }
        return AppContainer(context, db, settings, daily, clock, installStudyOnStart = installStudy)
    }

    /** A container with the three built-in texts installed (as on first launch). */
    fun withLibrary(context: Context, clock: () -> Clock = { Clock.systemDefaultZone() }): AppContainer {
        val c = container(context, clock)
        runBlocking { c.start().join() }
        check(c.startupError.value == null) { "startup failed: ${c.startupError.value}" }
        return c
    }

    fun resource(path: String): File {
        val url = TestEnv::class.java.classLoader!!.getResource(path) ?: error("missing test resource $path")
        return File(url.toURI())
    }
}
