package me.chinmaysingh.pewceps.feature.health.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.health.data.DailyHealthEntity
import me.chinmaysingh.pewceps.core.health.data.ExerciseSessionEntity
import me.chinmaysingh.pewceps.core.health.data.HealthAvailability
import me.chinmaysingh.pewceps.core.health.data.HealthChangeTokenEntity
import me.chinmaysingh.pewceps.core.health.data.HealthMedicalResourceEntity
import me.chinmaysingh.pewceps.core.health.data.HealthPermissionState
import me.chinmaysingh.pewceps.core.health.data.HealthRecordEntity
import me.chinmaysingh.pewceps.core.health.data.HealthRepository
import me.chinmaysingh.pewceps.core.health.data.HealthSyncMeta
import me.chinmaysingh.pewceps.core.health.data.HealthSyncProgress
import me.chinmaysingh.pewceps.core.health.data.RecordTypeSummaryRow
import me.chinmaysingh.pewceps.core.health.data.SleepSessionEntity
import me.chinmaysingh.pewceps.core.health.model.HealthConnectPermissions
import me.chinmaysingh.pewceps.core.health.model.HealthRecordCategory
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import me.chinmaysingh.pewceps.core.sync.SyncException
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import javax.inject.Inject

enum class HealthBusy { Importing, FetchingHistory, Syncing }

@Immutable
data class RecordTypeItemUi(
    val type: HealthRecordType,
    val supported: Boolean,
    val permissionGranted: Boolean,
    val count: Int,
    val latestSummary: String?,
    val latestStartMillis: Long?,
    val lastSyncedAtMillis: Long?,
    val historicBackfilledAtMillis: Long?,
    val lastError: String?,
)

@Immutable
data class HealthUiState(
    val loaded: Boolean = false,
    val availability: HealthAvailability = HealthAvailability.UNAVAILABLE,
    val permissions: HealthPermissionState = HealthPermissionState(),
    val serverConfigured: Boolean = false,
    val historicFetchEnabled: Boolean = false,
    val backgroundSyncEnabled: Boolean = false,
    val backgroundServerSyncEnabled: Boolean = true,
    val syncIntervalHours: Int = HealthSyncMeta.DEFAULT_SYNC_INTERVAL_HOURS,
    val lastImportAtMillis: Long? = null,
    val lastHistoricSyncAtMillis: Long? = null,
    val lastServerSyncAtMillis: Long? = null,
    val lastSyncSummary: String? = null,
    val totalRecordCount: Int = 0,
    val totalSampleCount: Int = 0,
    val medicalResourceCount: Int = 0,
    val pendingRecordCount: Int = 0,
    val pendingSampleCount: Int = 0,
    val pendingDailyCount: Int = 0,
    val daily: List<DailyHealthEntity> = emptyList(),
    val sleep: List<SleepSessionEntity> = emptyList(),
    val exercises: List<ExerciseSessionEntity> = emptyList(),
    val recordTypeItems: List<RecordTypeItemUi> = emptyList(),
    val selectedCategory: HealthRecordCategory? = null,
    val showOnlyWithData: Boolean = false,
    val progress: HealthSyncProgress? = null,
    val busy: HealthBusy? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
) {
    val totalPendingServerItems: Int
        get() = pendingRecordCount + pendingSampleCount + pendingDailyCount
}

@HiltViewModel
class HealthViewModel @Inject constructor(
    private val repository: HealthRepository,
    private val syncSettings: SyncSettingsRepository,
) : ViewModel() {

    private val permissionFlow = MutableStateFlow(HealthPermissionState())
    private val availabilityFlow = MutableStateFlow(repository.availability())
    private val selectedCategoryFlow = MutableStateFlow<HealthRecordCategory?>(null)
    private val onlyWithDataFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<Triple<HealthBusy?, String?, Boolean>>(Triple(null, null, false))

    private val countsFlow = combine(
        repository.observeTotalRecordCount(),
        repository.observeSampleCount(),
        repository.observeMedicalResourceCount(),
        repository.observePendingRecordCount(),
        repository.observePendingSampleCount(),
    ) { totalRec, totalSamples, medCount, pendingRec, pendingSamples ->
        CountsSnapshot(totalRec, totalSamples, medCount, pendingRec, pendingSamples)
    }

    private val dataFlow = combine(
        repository.observeRecentDaily(30),
        repository.observeRecentSleep(14),
        repository.observeRecentExercises(14),
        repository.observeRecordTypeSummaries(),
        repository.observeChangeTokens(),
    ) { daily, sleep, exercises, summaries, tokens ->
        DataSnapshot(daily, sleep, exercises, summaries, tokens)
    }

    private val filterFlow = combine(
        selectedCategoryFlow,
        onlyWithDataFlow,
        repository.observePendingDailyCount(),
        repository.syncProgress,
        statusFlow,
    ) { cat, onlyWithData, pendingDaily, progress, status ->
        FilterSnapshot(cat, onlyWithData, pendingDaily, progress, status)
    }

    private val metaAndPermFlow = combine(
        repository.syncMeta,
        syncSettings.settings,
        permissionFlow,
        availabilityFlow,
    ) { meta, server, perms, availability ->
        MetaSnapshot(meta, server.isConfigured, perms, availability)
    }

    val state: StateFlow<HealthUiState> = combine(
        countsFlow,
        dataFlow,
        filterFlow,
        metaAndPermFlow,
    ) { counts, data, filter, metaSnap ->
        val summaryByType = data.summaries.associateBy { it.recordType }
        val tokenByType = data.tokens.associateBy { it.recordType }
        val items = HealthRecordType.entries.map { type ->
            val sum = summaryByType[type.key]
            val tok = tokenByType[type.key]
            RecordTypeItemUi(
                type = type,
                supported = type in metaSnap.permissions.supportedRecordTypes,
                permissionGranted = type.readPermission in metaSnap.permissions.grantedPermissions,
                count = sum?.recordCount ?: 0,
                latestSummary = sum?.latestSummary,
                latestStartMillis = sum?.latestStartMillis,
                lastSyncedAtMillis = tok?.updatedAtMillis,
                historicBackfilledAtMillis = tok?.historicBackfilledAtMillis,
                lastError = tok?.lastError,
            )
        }
        val (busy, message, isError) = filter.status
        HealthUiState(
            loaded = true,
            availability = metaSnap.availability,
            permissions = metaSnap.permissions,
            serverConfigured = metaSnap.serverConfigured,
            historicFetchEnabled = metaSnap.meta.historicFetchEnabled,
            backgroundSyncEnabled = metaSnap.meta.backgroundSyncEnabled,
            backgroundServerSyncEnabled = metaSnap.meta.backgroundServerSyncEnabled,
            syncIntervalHours = metaSnap.meta.syncIntervalHours,
            lastImportAtMillis = metaSnap.meta.lastImportAtMillis,
            lastHistoricSyncAtMillis = metaSnap.meta.lastHistoricSyncAtMillis,
            lastServerSyncAtMillis = metaSnap.meta.lastServerSyncAtMillis,
            lastSyncSummary = metaSnap.meta.lastSyncSummary,
            totalRecordCount = counts.totalRecords,
            totalSampleCount = counts.totalSamples,
            medicalResourceCount = counts.medicalResources,
            pendingRecordCount = counts.pendingRecords,
            pendingSampleCount = counts.pendingSamples,
            pendingDailyCount = filter.pendingDaily,
            daily = data.daily,
            sleep = data.sleep,
            exercises = data.exercises,
            recordTypeItems = items,
            selectedCategory = filter.selectedCategory,
            showOnlyWithData = filter.onlyWithData,
            progress = filter.progress,
            busy = busy,
            message = message ?: metaSnap.meta.lastError,
            messageIsError = if (message != null) isError else metaSnap.meta.lastError != null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HealthUiState())

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        viewModelScope.launch {
            availabilityFlow.value = repository.availability()
            val perms = repository.permissionState()
            permissionFlow.value = perms
            if (perms.hasAnyRecordPermission) {
                repository.ensureBackgroundSyncScheduledIfEnabled()
            }
        }
    }

    fun permissionsToRequest(): Set<String> {
        val p = permissionFlow.value
        return HealthConnectPermissions.buildRequestedPermissions(
            supportedTypes = p.supportedRecordTypes,
            includeHistory = p.historySupported,
            includeBackground = p.backgroundSupported,
            includeMedical = p.medicalSupported,
        )
    }

    fun historyPermissionSet(): Set<String> = setOf(HealthConnectPermissions.HISTORY_PERMISSION)

    fun backgroundPermissionSet(): Set<String> = setOf(HealthConnectPermissions.BACKGROUND_PERMISSION)

    fun onPermissionsResult(granted: Set<String>) {
        viewModelScope.launch {
            val perms = repository.permissionState()
            permissionFlow.value = perms
            if (granted.isNotEmpty() || perms.hasAnyRecordPermission) {
                repository.ensureBackgroundSyncScheduledIfEnabled()
                val meta = state.value
                runSync(
                    includeHistory = meta.historicFetchEnabled && perms.historyGranted,
                    pushToServer = syncSettings.current().isConfigured,
                )
            } else {
                statusFlow.value = Triple(null, "No Health Connect permissions granted yet.", false)
            }
        }
    }

    fun onHistoryPermissionResult(granted: Set<String>) {
        viewModelScope.launch {
            val perms = repository.permissionState()
            permissionFlow.value = perms
            val ok = HealthConnectPermissions.HISTORY_PERMISSION in granted || perms.historyGranted
            repository.setHistoricFetchEnabled(ok)
            if (ok) {
                runSync(includeHistory = true, pushToServer = false)
            } else {
                statusFlow.value = Triple(
                    null,
                    "Historic read permission was not granted; Health Connect stays limited to the last 30 days.",
                    false,
                )
            }
        }
    }

    fun onBackgroundPermissionResult(granted: Set<String>) {
        viewModelScope.launch {
            val perms = repository.permissionState()
            permissionFlow.value = perms
            val ok = HealthConnectPermissions.BACKGROUND_PERMISSION in granted || perms.backgroundGranted
            repository.setBackgroundSyncEnabled(ok)
            if (!ok) {
                statusFlow.value = Triple(
                    null,
                    "Background read permission was not granted. You can still sync manually in the app.",
                    false,
                )
            }
        }
    }

    fun setHistoricFetchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setHistoricFetchEnabled(enabled)
        }
    }

    fun setBackgroundSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setBackgroundSyncEnabled(enabled)
        }
    }

    fun setBackgroundServerSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setBackgroundServerSyncEnabled(enabled)
        }
    }

    fun setSyncIntervalHours(hours: Int) {
        viewModelScope.launch {
            repository.setSyncIntervalHours(hours)
        }
    }

    fun selectCategory(category: HealthRecordCategory?) {
        selectedCategoryFlow.value = if (selectedCategoryFlow.value == category) null else category
    }

    fun toggleOnlyWithData() {
        onlyWithDataFlow.value = !onlyWithDataFlow.value
    }

    fun fetchRecent() = runSync(includeHistory = false, pushToServer = false)

    fun fetchFullHistory() = runSync(includeHistory = true, pushToServer = false)

    fun syncWithServer() = runSync(includeHistory = state.value.historicFetchEnabled, pushToServer = true)

    fun providerSettingsIntent() = repository.providerSettingsIntent()

    fun observeRecords(type: HealthRecordType): Flow<List<HealthRecordEntity>> =
        repository.observeRecordsByType(type)

    fun observeMedicalResources(): Flow<List<HealthMedicalResourceEntity>> =
        repository.observeMedicalResources()

    private fun runSync(includeHistory: Boolean, pushToServer: Boolean) {
        if (statusFlow.value.first != null) return
        val busy = when {
            pushToServer -> HealthBusy.Syncing
            includeHistory -> HealthBusy.FetchingHistory
            else -> HealthBusy.Importing
        }
        statusFlow.value = Triple(busy, null, false)
        viewModelScope.launch {
            val outcome = try {
                val res = repository.importAndSync(includeHistory = includeHistory, pushToServer = pushToServer)
                val summary = buildString {
                    append("Fetched ${res.imported.upsertedRecords} records")
                    if (res.imported.medicalResourcesImported > 0) {
                        append(", ${res.imported.medicalResourcesImported} medical")
                    }
                    append(" (${res.imported.daysRecomputed} days)")
                    if (res.imported.usedFullHistory) append(" · full history")
                    if (pushToServer) {
                        if (syncSettings.current().isConfigured) {
                            append(" · synced ${res.pushedToServer} items to server")
                        } else {
                            append(" · server not configured")
                        }
                    }
                    if (res.imported.errorsByType.isNotEmpty()) {
                        append(" · ${res.imported.errorsByType.size} type warnings")
                    }
                }
                Triple(null, summary, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncException) {
                Triple(null, e.message ?: "Server sync failed.", true)
            } catch (e: OutOfMemoryError) {
                Triple(null, "Memory limit hit during Health Connect sync. Try syncing again.", true)
            } catch (e: Exception) {
                Triple(null, e.message ?: "Health Connect sync failed.", true)
            }
            permissionFlow.value = repository.permissionState()
            statusFlow.value = outcome
        }
    }

    private data class CountsSnapshot(
        val totalRecords: Int,
        val totalSamples: Int,
        val medicalResources: Int,
        val pendingRecords: Int,
        val pendingSamples: Int,
    )

    private data class DataSnapshot(
        val daily: List<DailyHealthEntity>,
        val sleep: List<SleepSessionEntity>,
        val exercises: List<ExerciseSessionEntity>,
        val summaries: List<RecordTypeSummaryRow>,
        val tokens: List<HealthChangeTokenEntity>,
    )

    private data class FilterSnapshot(
        val selectedCategory: HealthRecordCategory?,
        val onlyWithData: Boolean,
        val pendingDaily: Int,
        val progress: HealthSyncProgress?,
        val status: Triple<HealthBusy?, String?, Boolean>,
    )

    private data class MetaSnapshot(
        val meta: HealthSyncMeta,
        val serverConfigured: Boolean,
        val permissions: HealthPermissionState,
        val availability: HealthAvailability,
    )
}
