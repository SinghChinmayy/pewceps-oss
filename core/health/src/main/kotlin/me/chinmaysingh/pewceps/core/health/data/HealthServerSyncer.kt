package me.chinmaysingh.pewceps.core.health.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import me.chinmaysingh.pewceps.core.sync.CollectionReport
import me.chinmaysingh.pewceps.core.sync.SyncApi
import me.chinmaysingh.pewceps.core.sync.SyncParticipant
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

private const val EntityBatch = 200
private const val SampleBatch = 2000
private const val RecordBatch = 200
private const val SqlBindChunk = 400

data class HealthSyncOutcome(
    val imported: HealthImportResult,
    val pushedToServer: Int,
)

@Singleton
class HealthServerSyncer @Inject constructor(
    private val reader: HealthConnectReader,
    private val dao: HealthDao,
    private val prefs: HealthSyncPreferences,
    private val syncSettings: SyncSettingsRepository,
    private val api: SyncApi,
    private val clock: Clock,
) : SyncParticipant {

    override val name: String = "health_connect"
    private val lock = Mutex()

    /** Called by `SyncEngine.syncAll()` (Settings "Sync now"). */
    override suspend fun sync(api: SyncApi): CollectionReport = lock.withLock {
        val perms = reader.permissionState()
        val meta = prefs.current()
        if (perms.hasAnyRecordPermission || perms.medicalGrantedCount > 0) {
            val res = reader.importData(includeHistory = meta.historicFetchEnabled)
            prefs.recordImport(
                timestampMillis = clock.millis(),
                historic = res.usedFullHistory,
                summary = formatImportSummary(res),
            )
        }
        val pushed = pushUnsyncedLocked(api)
        CollectionReport(name = name, pushed = pushed, pulled = 0, deleted = 0, blobsUp = 0, blobsDown = 0)
    }

    override suspend fun reset() = lock.withLock { dao.unmarkAllSynced() }

    /** Imports from Health Connect into Room (`health.db`), and optionally pushes unsynced rows to server. */
    suspend fun importAndSync(includeHistory: Boolean, pushToServer: Boolean): HealthSyncOutcome = lock.withLock {
        val imported = reader.importData(includeHistory = includeHistory)
        prefs.recordImport(
            timestampMillis = clock.millis(),
            historic = imported.usedFullHistory,
            summary = formatImportSummary(imported),
        )
        var pushed = 0
        if (pushToServer && syncSettings.current().isConfigured) {
            pushed = pushUnsyncedLocked(api)
        }
        HealthSyncOutcome(imported = imported, pushedToServer = pushed)
    }

    /** Only pushes already-imported Room rows to the server (without requiring foreground HC read). */
    suspend fun pushOnly(): Int = lock.withLock {
        if (!syncSettings.current().isConfigured) return 0
        pushUnsyncedLocked(api)
    }

    private suspend fun pushUnsyncedLocked(syncApi: SyncApi): Int {
        var totalPushed = 0
        val syncedAt = clock.millis()

        while (true) {
            val daily = dao.unsyncedDaily(EntityBatch)
            val sleep = dao.unsyncedSleep(EntityBatch)
            val exercises = dao.unsyncedExercises(EntityBatch)
            val samples = dao.unsyncedSamplesWithRowId(SampleBatch)
            val deletedSampleIds = dao.pendingDeletedSampleIds(EntityBatch)
            val records = daoUnsyncedRecords(RecordBatch)
            val medical = daoUnsyncedMedical(RecordBatch)

            if (daily.isEmpty() &&
                sleep.isEmpty() &&
                exercises.isEmpty() &&
                samples.isEmpty() &&
                deletedSampleIds.isEmpty() &&
                records.isEmpty() &&
                medical.isEmpty()
            ) {
                break
            }

            val validSamples = samples.filter { it.value.isFinite() }
            val payload = buildJsonObject {
                if (daily.isNotEmpty()) put("daily", JsonArray(daily.map { it.toJson() }))
                if (sleep.isNotEmpty()) put("sleep", JsonArray(sleep.map { it.toJson() }))
                if (exercises.isNotEmpty()) put("exercises", JsonArray(exercises.map { it.toJson() }))
                if (validSamples.isNotEmpty()) put("samples", JsonArray(validSamples.map { it.toJson() }))
                if (deletedSampleIds.isNotEmpty()) {
                    put("deleteSampleIds", JsonArray(deletedSampleIds.map(::JsonPrimitive)))
                    put("deleteRecordIds", JsonArray(deletedSampleIds.map(::JsonPrimitive)))
                }
                if (records.isNotEmpty()) put("records", JsonArray(records.map { it.toJson() }))
                if (medical.isNotEmpty()) put("medicalResources", JsonArray(medical.map { it.toJson() }))
            }

            syncApi.putHealth(payload)

            if (daily.isNotEmpty()) dao.markDailySynced(daily.map { it.dayIso }, syncedAt)
            if (sleep.isNotEmpty()) dao.markSleepSynced(sleep.map { it.id }, syncedAt)
            if (exercises.isNotEmpty()) dao.markExercisesSynced(exercises.map { it.id }, syncedAt)
            if (samples.isNotEmpty()) {
                samples.map { it.rowId }.chunked(SqlBindChunk).forEach { chunk ->
                    dao.markSamplesSyncedByRowIds(chunk, syncedAt)
                }
            }
            if (records.isNotEmpty()) daoMarkRecordsSynced(records.map { it.id }, syncedAt)
            if (medical.isNotEmpty()) daoMarkMedicalSynced(medical.map { it.id }, syncedAt)
            if (deletedSampleIds.isNotEmpty()) dao.clearDeletedSampleIds(deletedSampleIds)

            totalPushed += daily.size + sleep.size + exercises.size + samples.size + records.size + medical.size + deletedSampleIds.size
        }

        prefs.recordServerSync(syncedAt)
        return totalPushed
    }

    private suspend fun daoUnsyncedRecords(limit: Int): List<HealthRecordEntity> =
        dao.unsyncedRecords(limit)

    private suspend fun daoUnsyncedMedical(limit: Int): List<HealthMedicalResourceEntity> =
        dao.unsyncedMedicalResources(limit)

    private suspend fun daoMarkRecordsSynced(ids: List<String>, syncedAt: Long) =
        dao.markRecordsSynced(ids, syncedAt)

    private suspend fun daoMarkMedicalSynced(ids: List<String>, syncedAt: Long) =
        dao.markMedicalResourcesSynced(ids, syncedAt)

    private fun formatImportSummary(res: HealthImportResult): String = buildString {
        append("Fetched ${res.upsertedRecords} records")
        if (res.deletedRecords > 0) append(", removed ${res.deletedRecords}")
        if (res.medicalResourcesImported > 0) append(", ${res.medicalResourcesImported} medical")
        if (res.usedFullHistory) append(" (full history)")
    }

    private fun DailyHealthEntity.toJson(): JsonObject = buildJsonObject {
        put("day", JsonPrimitive(dayIso))
        putNullable("steps", steps)
        putNullable("distanceMeters", distanceMeters)
        putNullable("activeCaloriesKcal", activeCaloriesKcal)
        putNullable("totalCaloriesKcal", totalCaloriesKcal)
        putNullable("restingHrBpm", restingHrBpm)
        putNullable("hrvRmssdMs", hrvRmssdMs)
        putNullable("spo2Pct", spo2Pct)
        putNullable("respiratoryRateRpm", respiratoryRateRpm)
        putNullable("skinTempDeltaC", skinTempDeltaC)
        putNullable("sleepDurationMin", sleepDurationMin)
        putNullable("weightKg", weightKg)
        putNullable("sourceOrigin", sourceOrigin)
        put("updatedAt", JsonPrimitive(updatedAt))
    }

    private fun SleepSessionEntity.toJson(): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("startTimeMillis", JsonPrimitive(startTimeMillis))
        put("endTimeMillis", JsonPrimitive(endTimeMillis))
        put("durationMin", JsonPrimitive(durationMin))
        putNullable("title", title)
        putNullable("notes", notes)
        put("stages", runCatching { Json.parseToJsonElement(stagesJson) }.getOrElse { JsonArray(emptyList()) })
        putNullable("sourceOrigin", sourceOrigin)
        put("deleted", JsonPrimitive(deleted))
        put("updatedAt", JsonPrimitive(updatedAt))
    }

    private fun ExerciseSessionEntity.toJson(): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("startTimeMillis", JsonPrimitive(startTimeMillis))
        put("endTimeMillis", JsonPrimitive(endTimeMillis))
        put("exerciseType", JsonPrimitive(exerciseType))
        putNullable("title", title)
        putNullable("notes", notes)
        putNullable("distanceMeters", distanceMeters)
        putNullable("activeCaloriesKcal", activeCaloriesKcal)
        putNullable("avgHrBpm", avgHrBpm)
        putNullable("maxHrBpm", maxHrBpm)
        putNullable("sourceOrigin", sourceOrigin)
        put("deleted", JsonPrimitive(deleted))
        put("updatedAt", JsonPrimitive(updatedAt))
    }

    private fun HealthSampleSyncRow.toJson(): JsonObject = buildJsonObject {
        put("recordType", JsonPrimitive(recordType))
        put("recordedAtMillis", JsonPrimitive(recordedAtMillis))
        putNullable("endTimeMillis", endTimeMillis)
        put("value", JsonPrimitive(value))
        put("unit", JsonPrimitive(unit))
        put("sourceId", JsonPrimitive(sourceId))
        putNullable("sourceOrigin", sourceOrigin)
        put("metadata", metadataJson?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } ?: JsonNull)
    }

    private fun HealthRecordEntity.toJson(): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("recordType", JsonPrimitive(recordType))
        put("category", JsonPrimitive(category))
        put("startTimeMillis", JsonPrimitive(startTimeMillis))
        put("endTimeMillis", JsonPrimitive(endTimeMillis))
        putNullable("startZoneOffsetSeconds", startZoneOffsetSeconds)
        putNullable("endZoneOffsetSeconds", endZoneOffsetSeconds)
        put("dataOriginPackage", JsonPrimitive(dataOriginPackage))
        put("recordingMethod", JsonPrimitive(recordingMethod))
        putNullable("deviceType", deviceType)
        putNullable("deviceManufacturer", deviceManufacturer)
        putNullable("deviceModel", deviceModel)
        putNullable("clientRecordId", clientRecordId)
        put("clientRecordVersion", JsonPrimitive(clientRecordVersion))
        put("lastModifiedTimeMillis", JsonPrimitive(lastModifiedTimeMillis))
        put("primarySummary", JsonPrimitive(primarySummary))
        putNullable("primaryValue", primaryValue)
        putNullable("primaryUnit", primaryUnit)
        put("payload", runCatching { Json.parseToJsonElement(payloadJson) }.getOrElse { JsonPrimitive(payloadJson) })
        put("updatedAt", JsonPrimitive(updatedAt))
    }

    private fun HealthMedicalResourceEntity.toJson(): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("medicalResourceType", JsonPrimitive(medicalResourceType))
        put("medicalResourceTypeLabel", JsonPrimitive(medicalResourceTypeLabel))
        put("dataSourceId", JsonPrimitive(dataSourceId))
        putNullable("dataSourceName", dataSourceName)
        putNullable("dataSourcePackage", dataSourcePackage)
        put("fhirVersion", JsonPrimitive(fhirVersion))
        put("fhirResourceType", JsonPrimitive(fhirResourceType))
        put("fhirResourceTypeLabel", JsonPrimitive(fhirResourceTypeLabel))
        put("fhirResourceId", JsonPrimitive(fhirResourceId))
        put("fhirJson", runCatching { Json.parseToJsonElement(fhirJson) }.getOrElse { JsonPrimitive(fhirJson) })
        put("updatedAt", JsonPrimitive(updatedAt))
    }

    private fun JsonObjectBuilder.putNullable(key: String, value: Number?) {
        put(key, value?.let(::JsonPrimitive) ?: JsonNull)
    }

    private fun JsonObjectBuilder.putNullable(key: String, value: String?) {
        put(key, value?.let(::JsonPrimitive) ?: JsonNull)
    }
}
