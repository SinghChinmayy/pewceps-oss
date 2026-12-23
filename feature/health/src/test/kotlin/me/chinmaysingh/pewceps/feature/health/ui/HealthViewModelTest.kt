package me.chinmaysingh.pewceps.feature.health.ui

import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.chinmaysingh.pewceps.core.health.data.DailyHealthEntity
import me.chinmaysingh.pewceps.core.health.data.ExerciseSessionEntity
import me.chinmaysingh.pewceps.core.health.data.HealthAvailability
import me.chinmaysingh.pewceps.core.health.data.HealthChangeTokenEntity
import me.chinmaysingh.pewceps.core.health.data.HealthImportResult
import me.chinmaysingh.pewceps.core.health.data.HealthMedicalResourceEntity
import me.chinmaysingh.pewceps.core.health.data.HealthPermissionState
import me.chinmaysingh.pewceps.core.health.data.HealthRecordEntity
import me.chinmaysingh.pewceps.core.health.data.HealthRepository
import me.chinmaysingh.pewceps.core.health.data.HealthSyncMeta
import me.chinmaysingh.pewceps.core.health.data.HealthSyncOutcome
import me.chinmaysingh.pewceps.core.health.data.HealthSyncProgress
import me.chinmaysingh.pewceps.core.health.data.RecordTypeSummaryRow
import me.chinmaysingh.pewceps.core.health.data.SleepSessionEntity
import me.chinmaysingh.pewceps.core.health.model.HealthConnectPermissions
import me.chinmaysingh.pewceps.core.health.model.HealthRecordCategory
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import me.chinmaysingh.pewceps.core.sync.AuthMode
import me.chinmaysingh.pewceps.core.sync.SyncSettings
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HealthMainDispatcherRule : TestWatcher() {
    val dispatcher = UnconfinedTestDispatcher()
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

private class FakeHealthRepository : HealthRepository {
    override val syncProgress: StateFlow<HealthSyncProgress?> = MutableStateFlow(null)
    val metaFlow = MutableStateFlow(HealthSyncMeta())
    override val syncMeta: Flow<HealthSyncMeta> = metaFlow

    var lastIncludeHistory: Boolean? = null
    var lastPushToServer: Boolean? = null
    var rescheduledCount = 0

    override fun availability() = HealthAvailability.AVAILABLE
    override fun providerSettingsIntent() = Intent()
    override suspend fun permissionState() = HealthPermissionState(
        grantedPermissions = setOf(
            HealthRecordType.STEPS.readPermission,
            HealthConnectPermissions.HISTORY_PERMISSION,
            HealthConnectPermissions.BACKGROUND_PERMISSION,
        ),
        historySupported = true,
        backgroundSupported = true,
        medicalSupported = true,
    )

    override fun observeRecentDaily(limit: Int) = flowOf(emptyList<DailyHealthEntity>())
    override fun observeRecentSleep(limit: Int) = flowOf(emptyList<SleepSessionEntity>())
    override fun observeRecentExercises(limit: Int) = flowOf(emptyList<ExerciseSessionEntity>())
    override fun observeRecordTypeSummaries() = flowOf(emptyList<RecordTypeSummaryRow>())
    override fun observeRecordsByType(type: HealthRecordType, limit: Int) = flowOf(emptyList<HealthRecordEntity>())
    override fun observeTotalRecordCount() = flowOf(0)
    override fun observePendingRecordCount() = flowOf(0)
    override fun observeSampleCount() = flowOf(0)
    override fun observePendingSampleCount() = flowOf(0)
    override fun observePendingDailyCount() = flowOf(0)
    override fun observeMedicalResources() = flowOf(emptyList<HealthMedicalResourceEntity>())
    override fun observeMedicalResourceCount() = flowOf(0)
    override fun observeChangeTokens() = flowOf(emptyList<HealthChangeTokenEntity>())

    override suspend fun importAndSync(includeHistory: Boolean, pushToServer: Boolean): HealthSyncOutcome {
        lastIncludeHistory = includeHistory
        lastPushToServer = pushToServer
        return HealthSyncOutcome(
            imported = HealthImportResult(12, 0, 0, 3, usedFullHistory = includeHistory),
            pushedToServer = if (pushToServer) 15 else 0,
        )
    }

    override suspend fun setHistoricFetchEnabled(enabled: Boolean) {
        metaFlow.update { it.copy(historicFetchEnabled = enabled) }
    }

    override suspend fun setBackgroundSyncEnabled(enabled: Boolean) {
        metaFlow.update { it.copy(backgroundSyncEnabled = enabled) }
        rescheduledCount++
    }

    override suspend fun setBackgroundServerSyncEnabled(enabled: Boolean) {
        metaFlow.update { it.copy(backgroundServerSyncEnabled = enabled) }
        rescheduledCount++
    }

    override suspend fun setSyncIntervalHours(hours: Int) {
        metaFlow.update { it.copy(syncIntervalHours = hours) }
        rescheduledCount++
    }

    override suspend fun ensureBackgroundSyncScheduledIfEnabled() {
        rescheduledCount++
    }

    override fun triggerBackgroundSyncNow(includeHistory: Boolean, pushToServer: Boolean) = Unit
}

class HealthViewModelTest {

    @get:Rule
    val mainRule = HealthMainDispatcherRule()

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `toggles, category filters, and full history fetch update state and schedule background sync`() = runTest {
        val repo = FakeHealthRepository()
        val settingsRepo = object : SyncSettingsRepository {
            private val flow = MutableStateFlow(SyncSettings(authMode = AuthMode.TAILSCALE_IDENTITY, address = "mac.ts.net:8787"))
            override val settings: Flow<SyncSettings> = flow
            override suspend fun current() = flow.value
            override suspend fun save(settings: SyncSettings) = Unit
        }

        val vm = HealthViewModel(repo, settingsRepo)
        val job = backgroundScope.launch(mainRule.dispatcher) { vm.state.collect() }
        advanceUntilIdle()

        assertTrue(vm.state.value.loaded)
        assertEquals(41, vm.state.value.recordTypeItems.size)

        vm.setBackgroundSyncEnabled(true)
        vm.setSyncIntervalHours(12)
        advanceUntilIdle()
        assertTrue(vm.state.value.backgroundSyncEnabled)
        assertEquals(12, vm.state.value.syncIntervalHours)
        assertTrue(repo.rescheduledCount >= 2)

        vm.fetchFullHistory()
        advanceUntilIdle()
        assertEquals(true, repo.lastIncludeHistory)
        assertEquals(false, repo.lastPushToServer)
        assertTrue(vm.state.value.message?.contains("Fetched 12 records") == true)

        vm.syncWithServer()
        advanceUntilIdle()
        assertEquals(true, repo.lastPushToServer)
        assertTrue(vm.state.value.message?.contains("synced 15 items to server") == true)

        vm.selectCategory(HealthRecordCategory.VITALS)
        advanceUntilIdle()
        assertEquals(HealthRecordCategory.VITALS, vm.state.value.selectedCategory)

        job.cancel()
    }
}
