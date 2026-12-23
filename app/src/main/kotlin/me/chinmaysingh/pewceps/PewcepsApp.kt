package me.chinmaysingh.pewceps

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository
import me.chinmaysingh.pewceps.core.common.reminder.ensureReminderChannel
import me.chinmaysingh.pewceps.core.health.data.HealthRepository
import javax.inject.Inject

@HiltAndroidApp
class PewcepsApp : Application() {
    @Inject lateinit var reminders: ReminderRepository
    @Inject lateinit var healthRepository: HealthRepository

    override fun onCreate() {
        super.onCreate()
        ensureReminderChannel(this)
        // Re-queue the reminders on every start: queued work can be lost to a force stop or a data clear.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            reminders.rescheduleAll()
            healthRepository.ensureBackgroundSyncScheduledIfEnabled()
        }
    }
}
