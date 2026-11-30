package com.canonlibrary.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.canonlibrary.app.appContainer
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Keeps the widget's verse in step with the calendar.
 *
 * Android does not guarantee that background work runs at an exact time (the
 * phone may be dozing), so three things work together:
 *  - a one-off job just after local midnight,
 *  - an hourly safety-net job that checks the date,
 *  - a refresh whenever the app is opened, the phone restarts, or the clock or
 *    time zone changes.
 * Whatever runs first after the date changes picks the new day's verse; the
 * others then find it already chosen.
 */
object DailyVerseScheduler {
    private const val PERIODIC = "daily-verse-hourly"
    private const val MIDNIGHT = "daily-verse-midnight"
    private const val NOW = "daily-verse-now"

    private fun workManager(context: Context): WorkManager? = try {
        WorkManager.getInstance(context)
    } catch (e: IllegalStateException) {
        null // not initialised (only happens in tests)
    }

    fun schedule(context: Context) {
        val wm = workManager(context) ?: return
        wm.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyVerseWorker>(1, TimeUnit.HOURS).build(),
        )
        scheduleMidnight(context, replace = false)
    }

    fun scheduleMidnight(context: Context, replace: Boolean) {
        val now = ZonedDateTime.now()
        val next = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusMinutes(1)
        val request = OneTimeWorkRequestBuilder<DailyVerseWorker>()
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .build()
        (workManager(context) ?: return).enqueueUniqueWork(
            MIDNIGHT,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Re-checks the date and redraws the widget soon (used when the app opens). */
    fun refreshNow(context: Context) {
        (workManager(context) ?: return).enqueueUniqueWork(
            NOW,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DailyVerseWorker>().build(),
        )
    }
}

class DailyVerseWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready.first { it }
        container.dailyVerse.ensureToday()
        val ids = GlanceAppWidgetManager(applicationContext).getGlanceIds(DailyVerseWidget::class.java)
        if (ids.isNotEmpty()) DailyVerseWidget().updateAll(applicationContext)
        // Make sure tomorrow's midnight job exists (KEEP leaves a pending one alone).
        DailyVerseScheduler.scheduleMidnight(applicationContext, replace = false)
        return Result.success()
    }
}

/** Reboot, app update, and clock / time-zone changes can all change "today". */
class SystemEventsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            -> {
                DailyVerseScheduler.schedule(context)
                DailyVerseScheduler.scheduleMidnight(context, replace = true)
                DailyVerseScheduler.refreshNow(context)
            }
        }
    }
}
