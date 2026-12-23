package me.chinmaysingh.pewceps.core.common.reminder

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One unique one-time work per (kind, day), delayed to the next occurrence. The worker
 * re-enqueues its own day after firing. No exact-alarm permission needed; delivery can
 * slip a few minutes under Doze.
 */
@Singleton
class WorkManagerReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : ReminderScheduler {

    private val workManager get() = WorkManager.getInstance(context)

    override fun schedule(kind: String, config: ReminderConfig) {
        cancel(kind)
        if (!config.enabled || config.days.isEmpty()) return
        config.days.forEach { scheduleDay(kind, it, config) }
    }

    override fun cancel(kind: String) {
        DayOfWeek.entries.forEach { workManager.cancelUniqueWork(workName(kind, it)) }
    }

    override fun scheduleDay(kind: String, day: DayOfWeek, config: ReminderConfig) {
        val now = ZonedDateTime.now()
        val delay = Duration.between(now, nextFireTime(day, config.time, now))
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
            .setInputData(
                Data.Builder()
                    .putString(ReminderWorker.KEY_KIND, kind)
                    .putString(ReminderWorker.KEY_DAY, day.name)
                    .build(),
            )
            .build()
        workManager.enqueueUniqueWork(workName(kind, day), ExistingWorkPolicy.REPLACE, request)
    }

    private fun workName(kind: String, day: DayOfWeek) = "reminder.$kind.${day.name}"
}
