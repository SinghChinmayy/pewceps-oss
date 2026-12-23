package me.chinmaysingh.pewceps.core.health.data

import android.content.Intent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import javax.inject.Inject
import javax.inject.Singleton

/** Public API of `:core:health` for `:feature:health`, `:feature:body`, `:feature:workouts`, `:feature:meds`, and `:feature:insights`. */
interface HealthRepository {
    val syncProgress: StateFlow<HealthSyncProgress?>
    val syncMeta: Flow<HealthSyncMeta>

    fun availability(): HealthAvailability
    fun providerSettingsIntent(): Intent
    suspend fun permissionState(): HealthPermissionState

    fun observeRecentDaily(limit: Int = 30): Flow<List<DailyHealthEntity>>
    fun observeRecentSleep(limit: Int = 14): Flow<List<SleepSessionEntity>>
    fun observeRecentExercises(limit: Int = 14): Flow<List<ExerciseSessionEntity>>
    fun observeRecordTypeSummaries(): Flow<List<RecordTypeSummaryRow>>
    fun observeRecordsByType(type: HealthRecordType, limit: Int = 200): Flow<List<HealthRecordEntity>>
    fun observeTotalRecordCount(): Flow<Int>
    fun observePendingRecordCount(): Flow<Int>
    fun observeSampleCount(): Flow<Int>
    fun observePendingSampleCount(): Flow<Int>
    fun observePendingDailyCount(): Flow<Int>
    fun observeMedicalResources(): Flow<List<HealthMedicalResourceEntity>>
    fun observeMedicalResourceCount(): Flow<Int>
    fun observeChangeTokens(): Flow<List<HealthChangeTokenEntity>>

    suspend fun importAndSync(includeHistory: Boolean, pushToServer: Boolean): HealthSyncOutcome
    suspend fun setHistoricFetchEnabled(enabled: Boolean)
    suspend fun setBackgroundSyncEnabled(enabled: Boolean)
    suspend fun setBackgroundServerSyncEnabled(enabled: Boolean)
    suspend fun setSyncIntervalHours(hours: Int)
    suspend fun ensureBackgroundSyncScheduledIfEnabled()
    fun triggerBackgroundSyncNow(includeHistory: Boolean, pushToServer: Boolean)
}

@Singleton
class RoomHealthRepository @Inject constructor(
    private val reader: HealthConnectReader,
    private val dao: HealthDao,
    private val prefs: HealthSyncPreferences,
    private val syncer: HealthServerSyncer,
    private val scheduler: HealthSyncScheduler,
) : HealthRepository {
    override val syncProgress: StateFlow<HealthSyncProgress?> = reader.progress
    override val syncMeta: Flow<HealthSyncMeta> = prefs.meta

    override fun availability(): HealthAvailability = reader.availability()
    override fun providerSettingsIntent(): Intent = reader.providerSettingsIntent()
    override suspend fun permissionState(): HealthPermissionState = reader.permissionState()

    override fun observeRecentDaily(limit: Int): Flow<List<DailyHealthEntity>> = dao.observeRecentDaily(limit)
    override fun observeRecentSleep(limit: Int): Flow<List<SleepSessionEntity>> = dao.observeRecentSleep(limit)
    override fun observeRecentExercises(limit: Int): Flow<List<ExerciseSessionEntity>> = dao.observeRecentExercises(limit)
    override fun observeRecordTypeSummaries(): Flow<List<RecordTypeSummaryRow>> = dao.observeRecordTypeSummaries()
    override fun observeRecordsByType(type: HealthRecordType, limit: Int): Flow<List<HealthRecordEntity>> =
        dao.observeRecordsByType(type.key, limit)
    override fun observeTotalRecordCount(): Flow<Int> = dao.observeTotalRecordCount()
    override fun observePendingRecordCount(): Flow<Int> = dao.observePendingRecordCount()
    override fun observeSampleCount(): Flow<Int> = dao.observeSampleCount()
    override fun observePendingSampleCount(): Flow<Int> = dao.observePendingSampleCount()
    override fun observePendingDailyCount(): Flow<Int> = dao.observePendingDailyCount()
    override fun observeMedicalResources(): Flow<List<HealthMedicalResourceEntity>> = dao.observeMedicalResources()
    override fun observeMedicalResourceCount(): Flow<Int> = dao.observeMedicalResourceCount()
    override fun observeChangeTokens(): Flow<List<HealthChangeTokenEntity>> = dao.observeChangeTokens()

    override suspend fun importAndSync(includeHistory: Boolean, pushToServer: Boolean): HealthSyncOutcome =
        syncer.importAndSync(includeHistory = includeHistory, pushToServer = pushToServer)

    override suspend fun setHistoricFetchEnabled(enabled: Boolean) {
        prefs.setHistoricFetchEnabled(enabled)
    }

    override suspend fun setBackgroundSyncEnabled(enabled: Boolean) {
        prefs.setBackgroundSyncEnabled(enabled)
        scheduler.rescheduleIfEnabled()
    }

    override suspend fun setBackgroundServerSyncEnabled(enabled: Boolean) {
        prefs.setBackgroundServerSyncEnabled(enabled)
        scheduler.rescheduleIfEnabled()
    }

    override suspend fun setSyncIntervalHours(hours: Int) {
        prefs.setSyncIntervalHours(hours)
        scheduler.rescheduleIfEnabled()
    }

    override suspend fun ensureBackgroundSyncScheduledIfEnabled() {
        scheduler.rescheduleIfEnabled()
    }

    override fun triggerBackgroundSyncNow(includeHistory: Boolean, pushToServer: Boolean) {
        scheduler.triggerImmediate(includeHistory = includeHistory, pushToServer = pushToServer)
    }
}
