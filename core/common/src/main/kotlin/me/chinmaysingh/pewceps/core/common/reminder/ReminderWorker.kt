package me.chinmaysingh.pewceps.core.common.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.DayOfWeek

/** Fires one reminder, then queues the same weekday for next week. Stays quiet if a suppressor skips today. */
class ReminderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun repository(): ReminderRepository
        fun scheduler(): ReminderScheduler
        fun copies(): ReminderCopies
        fun suppressions(): ReminderSuppressions
    }

    override suspend fun doWork(): Result {
        val kind = inputData.getString(KEY_KIND) ?: return Result.failure()
        val day = inputData.getString(KEY_DAY)
            ?.let { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }
            ?: return Result.failure()
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val config = deps.repository().get(kind)
        if (!config.enabled || day !in config.days) return Result.success()
        if (!deps.suppressions().shouldSkipToday(kind)) {
            postReminderNotification(applicationContext, kind, deps.copies().forKind(kind))
        }
        deps.scheduler().scheduleDay(kind, day, config)
        return Result.success()
    }

    companion object {
        const val KEY_KIND = "kind"
        const val KEY_DAY = "day"
    }
}
