package me.chinmaysingh.pewceps.core.common.reminder

import java.time.DayOfWeek
import kotlinx.coroutines.flow.Flow

/** Persists reminder configs per kind and keeps the schedule in sync. */
interface ReminderRepository {
    /** Config for [kind]; falls back to the registered default or [ReminderConfig.Default] until saved. */
    fun observe(kind: String): Flow<ReminderConfig>

    suspend fun get(kind: String): ReminderConfig

    /** Persists [config] and reschedules [kind]. */
    suspend fun save(kind: String, config: ReminderConfig)

    /** Re-enqueues every known reminder kind. Call on app start and after reboot. */
    suspend fun rescheduleAll()
}

/** Schedules local notifications. Each enabled day gets its own next occurrence. */
interface ReminderScheduler {
    /** Replaces any existing schedule for [kind]. Cancels it when [config] is disabled or has no days. */
    fun schedule(kind: String, config: ReminderConfig)

    fun cancel(kind: String)

    /** Enqueues the next occurrence of a single [day] (used after a reminder fires). */
    fun scheduleDay(kind: String, day: DayOfWeek, config: ReminderConfig)
}

/** Optional check run before posting a notification so a reminder stays quiet when today is already logged. */
fun interface ReminderSuppressor {
    suspend fun shouldSkipToday(): Boolean
}
