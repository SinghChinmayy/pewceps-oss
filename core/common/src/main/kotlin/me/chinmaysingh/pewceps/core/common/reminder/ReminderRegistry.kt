package me.chinmaysingh.pewceps.core.common.reminder

import javax.inject.Inject
import javax.inject.Singleton

/** Per-kind notification copy contributed via Hilt multibindings. */
@Singleton
class ReminderCopies @Inject constructor(
    private val copies: Map<String, @JvmSuppressWildcards ReminderCopy>,
) {
    fun forKind(kind: String): ReminderCopy =
        copies[kind] ?: ReminderCopy(title = "Check-in", text = "Time for your check-in.")
}

/** Per-kind default schedule contributed via Hilt multibindings. */
@Singleton
class ReminderDefaults @Inject constructor(
    private val defaults: Map<String, @JvmSuppressWildcards ReminderConfig>,
) {
    fun forKind(kind: String): ReminderConfig = defaults[kind] ?: ReminderConfig.Default

    fun kinds(): Set<String> = defaults.keys
}

/** Per-kind quiet checks run in [ReminderWorker] before posting a notification. */
@Singleton
class ReminderSuppressions @Inject constructor(
    private val suppressors: Map<String, @JvmSuppressWildcards ReminderSuppressor>,
) {
    suspend fun shouldSkipToday(kind: String): Boolean = suppressors[kind]?.shouldSkipToday() ?: false
}
