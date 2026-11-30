package com.canonlibrary.app

import android.app.Application
import com.canonlibrary.app.widget.DailyVerseScheduler

class CanonApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.start()
        DailyVerseScheduler.schedule(this)
    }
}

val android.content.Context.appContainer: AppContainer
    get() = (applicationContext as CanonApp).container
