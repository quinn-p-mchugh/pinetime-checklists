package net.quinnmchugh.checklists.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import net.quinnmchugh.checklists.ChecklistApp
import net.quinnmchugh.checklists.core.ListState
import net.quinnmchugh.checklists.core.ResetSchedule

/** Receives messages from the watch, even while the app is closed. */
class WatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = Gadgetbridge.parse(intent) ?: return
        runInBackground(context) { onMessage(message) }
    }
}

/** Clears lists at their reset time. */
class ResetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runInBackground(context) { refresh() }
}

/** Looks for changes that other apps made to the files. */
class RefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        ChecklistApp.of(applicationContext).sync.refresh()
        return Result.success()
    }
}

/** Arranges work for times when the app is closed. */
object BackgroundWork {
    /** The shortest interval that Android allows. */
    private const val REFRESH_MINUTES = 15L
    private const val REFRESH_NAME = "refresh"

    /** Checks the files regularly. Calling this again changes nothing. */
    fun scheduleRefresh(context: Context) {
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(REFRESH_MINUTES, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(REFRESH_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Wakes the app shortly after the next list clears. Replaces the time set before. */
    fun scheduleReset(context: Context, lists: List<ListState>) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ResetReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val now = LocalDateTime.now()
        val next = lists.mapNotNull { it.resetTime }.minOfOrNull { ResetSchedule.nextReset(it, now) }
        if (next == null) {
            alarms.cancel(intent)
            return
        }
        val time = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
    }
}

/** Keeps the app alive until the action ends, because Android may stop it when onReceive() returns. */
private fun BroadcastReceiver.runInBackground(context: Context, action: suspend ChecklistSync.() -> Unit) {
    val app = ChecklistApp.of(context)
    val pending = goAsync()
    app.scope.launch {
        try {
            app.sync.action()
        } finally {
            pending.finish()
        }
    }
}
