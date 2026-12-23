package me.chinmaysingh.pewceps.core.health.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.core.sync.SyncException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Periodically reads Health Connect in the background (when `READ_HEALTH_DATA_IN_BACKGROUND` is granted),
 * persists every parameter into `health.db`, and optionally pushes unsynced records to `pewceps-server`.
 */
class HealthSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun reader(): HealthConnectReader
        fun syncer(): HealthServerSyncer
        fun prefs(): HealthSyncPreferences
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val meta = deps.prefs().current()
        val isOneTime = inputData.getBoolean(KEY_ONE_TIME, false)
        if (!isOneTime && !meta.backgroundSyncEnabled) return Result.success()

        val includeHistory = inputData.getBoolean(KEY_INCLUDE_HISTORY, meta.historicFetchEnabled)
        val pushToServer = inputData.getBoolean(KEY_PUSH_TO_SERVER, meta.backgroundServerSyncEnabled)

        return try {
            val perms = deps.reader().permissionState()
            val canReadInContext = perms.hasAnyRecordPermission && (isOneTime || perms.backgroundGranted)
            if (canReadInContext) {
                deps.syncer().importAndSync(
                    includeHistory = includeHistory && perms.historyGranted,
                    pushToServer = pushToServer,
                )
            } else if (pushToServer) {
                deps.syncer().pushOnly()
            }
            Result.success()
        } catch (e: SyncException) {
            deps.prefs().recordError(e.message)
            Result.retry()
        } catch (e: Exception) {
            deps.prefs().recordError(e.message ?: "Background Health Connect sync failed")
            Result.retry()
        }
    }

    companion object {
        const val KEY_ONE_TIME = "one_time"
        const val KEY_INCLUDE_HISTORY = "include_history"
        const val KEY_PUSH_TO_SERVER = "push_to_server"
    }
}

interface HealthSyncScheduler {
    fun reschedule(enabled: Boolean, intervalHours: Int, requireNetworkForServer: Boolean)
    fun triggerImmediate(includeHistory: Boolean, pushToServer: Boolean)
    suspend fun rescheduleIfEnabled()
}

@Singleton
class WorkManagerHealthSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: HealthSyncPreferences,
) : HealthSyncScheduler {
    private val workManager get() = WorkManager.getInstance(context)

    override fun reschedule(enabled: Boolean, intervalHours: Int, requireNetworkForServer: Boolean) {
        if (!enabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .apply {
                if (requireNetworkForServer) setRequiredNetworkType(NetworkType.CONNECTED)
            }
            .build()
        val request = PeriodicWorkRequestBuilder<HealthSyncWorker>(
            intervalHours.toLong().coerceIn(1L, 24L),
            TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    override fun triggerImmediate(includeHistory: Boolean, pushToServer: Boolean) {
        val data = Data.Builder()
            .putBoolean(HealthSyncWorker.KEY_ONE_TIME, true)
            .putBoolean(HealthSyncWorker.KEY_INCLUDE_HISTORY, includeHistory)
            .putBoolean(HealthSyncWorker.KEY_PUSH_TO_SERVER, pushToServer)
            .build()
        val request = OneTimeWorkRequestBuilder<HealthSyncWorker>()
            .setInputData(data)
            .build()
        workManager.enqueueUniqueWork(IMMEDIATE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    override suspend fun rescheduleIfEnabled() {
        val meta = prefs.current()
        reschedule(
            enabled = meta.backgroundSyncEnabled,
            intervalHours = meta.syncIntervalHours,
            requireNetworkForServer = meta.backgroundServerSyncEnabled,
        )
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "health_connect_background_sync"
        private const val IMMEDIATE_WORK_NAME = "health_connect_immediate_sync"
    }
}
