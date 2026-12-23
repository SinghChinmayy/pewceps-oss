package me.chinmaysingh.pewceps.core.health.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.DeadObjectException
import android.os.RemoteException
import android.os.TransactionTooLargeException
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.GetMedicalDataSourcesRequest
import androidx.health.connect.client.request.ReadMedicalResourcesInitialRequest
import androidx.health.connect.client.request.ReadMedicalResourcesPageRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import me.chinmaysingh.pewceps.core.health.extract.HealthEnumLabels
import me.chinmaysingh.pewceps.core.health.extract.HealthRecordSerializer
import me.chinmaysingh.pewceps.core.health.model.HealthConnectPermissions
import me.chinmaysingh.pewceps.core.health.model.HealthMedicalResourceType
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.reflect.KClass

enum class HealthAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE,
}

data class HealthPermissionState(
    val grantedPermissions: Set<String> = emptySet(),
    val supportedRecordTypes: Set<HealthRecordType> = HealthRecordType.entries.toSet(),
    val historySupported: Boolean = false,
    val backgroundSupported: Boolean = false,
    val medicalSupported: Boolean = false,
) {
    val totalRecordTypes: Int get() = supportedRecordTypes.size
    val grantedRecordTypesCount: Int get() = supportedRecordTypes.count { it.readPermission in grantedPermissions }
    val hasAnyRecordPermission: Boolean get() = grantedRecordTypesCount > 0
    val hasAllRecordPermissions: Boolean get() = grantedRecordTypesCount == totalRecordTypes && totalRecordTypes > 0
    val historyGranted: Boolean get() = HealthConnectPermissions.HISTORY_PERMISSION in grantedPermissions
    val backgroundGranted: Boolean get() = HealthConnectPermissions.BACKGROUND_PERMISSION in grantedPermissions
    val medicalGrantedCount: Int get() = HealthMedicalResourceType.entries.count { it.readPermission in grantedPermissions }
}

data class HealthSyncProgress(
    val currentLabel: String,
    val completedTypes: Int,
    val totalTypes: Int,
    val recordsUpserted: Int,
)

data class HealthImportResult(
    val upsertedRecords: Int,
    val deletedRecords: Int,
    val medicalResourcesImported: Int,
    val daysRecomputed: Int,
    val usedFullHistory: Boolean,
    val errorsByType: Map<String, String> = emptyMap(),
)

interface HealthConnectReader {
    val progress: StateFlow<HealthSyncProgress?>
    fun availability(): HealthAvailability
    fun providerSettingsIntent(): Intent
    suspend fun permissionState(): HealthPermissionState
    suspend fun importData(includeHistory: Boolean): HealthImportResult
}

@Singleton
class AndroidHealthConnectReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: HealthDao,
    private val clock: Clock,
) : HealthConnectReader {

    private val _progress = MutableStateFlow<HealthSyncProgress?>(null)
    override val progress: StateFlow<HealthSyncProgress?> = _progress.asStateFlow()

    override fun availability(): HealthAvailability = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
        else -> HealthAvailability.UNAVAILABLE
    }

    override fun providerSettingsIntent(): Intent {
        val packageName = "com.google.android.apps.healthdata"
        return if (availability() == HealthAvailability.UPDATE_REQUIRED) {
            Intent(Intent.ACTION_VIEW).apply {
                setPackage("com.android.vending")
                data = Uri.parse("market://details?id=$packageName&url=healthconnect%3A%2F%2Fonboarding")
                putExtra("overlay", true)
                putExtra("callerId", context.packageName)
            }
        } else {
            Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
        }
    }

    private fun clientOrNull(): HealthConnectClient? =
        if (availability() == HealthAvailability.AVAILABLE) HealthConnectClient.getOrCreate(context) else null

    @OptIn(ExperimentalPersonalHealthRecordApi::class)
    override suspend fun permissionState(): HealthPermissionState {
        val client = clientOrNull() ?: return HealthPermissionState()
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        val supportedTypes = HealthRecordType.entries.filterTo(linkedSetOf()) { type ->
            val feature = type.requiredFeature ?: return@filterTo true
            runCatching {
                client.features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            }.getOrDefault(false)
        }
        val historySupported = isFeatureAvailable(client, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)
        val backgroundSupported = isFeatureAvailable(client, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)
        val medicalSupported = isFeatureAvailable(client, HealthConnectFeatures.FEATURE_PERSONAL_HEALTH_RECORD)
        return HealthPermissionState(
            grantedPermissions = granted,
            supportedRecordTypes = supportedTypes,
            historySupported = historySupported,
            backgroundSupported = backgroundSupported,
            medicalSupported = medicalSupported,
        )
    }

    private fun isFeatureAvailable(client: HealthConnectClient, feature: Int): Boolean =
        runCatching {
            client.features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)

    override suspend fun importData(includeHistory: Boolean): HealthImportResult = withContext(Dispatchers.IO) {
        val client = clientOrNull() ?: return@withContext HealthImportResult(0, 0, 0, 0, usedFullHistory = false)
        val perms = permissionState()
        if (!perms.hasAnyRecordPermission && perms.medicalGrantedCount == 0) {
            return@withContext HealthImportResult(0, 0, 0, 0, usedFullHistory = false)
        }

        val zone = ZoneId.systemDefault()
        val now = clock.instant()
        val nowMillis = now.toEpochMilli()
        val useFullHistory = includeHistory && perms.historyGranted
        val backfillStart = if (useFullHistory) Instant.EPOCH else now.minus(Duration.ofDays(DEFAULT_LOOKBACK_DAYS))

        // Sync high-frequency HR/metrics before ExerciseSessionRecord so exercise HR enrichment queries populated Room data.
        val typesToSync = perms.supportedRecordTypes
            .filter { it.readPermission in perms.grantedPermissions }
            .sortedBy { if (it == HealthRecordType.EXERCISE_SESSION) 1 else 0 }

        val affectedDays = mutableSetOf<LocalDate>()
        var upsertedCount = 0
        var deletedCount = 0
        val errorsByType = linkedMapOf<String, String>()

        try {
            typesToSync.forEachIndexed { index, type ->
                _progress.value = HealthSyncProgress(
                    currentLabel = type.displayName,
                    completedTypes = index,
                    totalTypes = typesToSync.size,
                    recordsUpserted = upsertedCount,
                )

                val existingState = dao.getChangeToken(type.key)
                val forceFullRead = includeHistory && perms.historyGranted && existingState?.historicBackfilledAtMillis == null
                val pageSize = pageSizeFor(type)

                try {
                    val finalToken: String = if (!forceFullRead && existingState?.token != null) {
                        readChangesStreaming(
                            client = client,
                            type = type.recordClass,
                            initialToken = existingState.token,
                            backfillStart = backfillStart,
                            now = now,
                            pageSize = pageSize,
                        ) { upserts, removedIds, intermediateToken ->
                            upsertedCount += upserts.size
                            deletedCount += removedIds.size
                            val tokenRow = if (intermediateToken != null) {
                                HealthChangeTokenEntity(
                                    recordType = type.key,
                                    token = intermediateToken,
                                    updatedAtMillis = nowMillis,
                                    historicBackfilledAtMillis = existingState.historicBackfilledAtMillis,
                                    lastError = null,
                                )
                            } else {
                                null
                            }
                            persistPage(
                                client = client,
                                records = upserts,
                                deletedIds = removedIds,
                                zone = zone,
                                nowMillis = nowMillis,
                                affectedDays = affectedDays,
                                tokenEntity = tokenRow,
                            )
                            _progress.value = HealthSyncProgress(
                                currentLabel = type.displayName,
                                completedTypes = index,
                                totalTypes = typesToSync.size,
                                recordsUpserted = upsertedCount,
                            )
                        }
                    } else {
                        val freshToken = withRetry {
                            client.getChangesToken(ChangesTokenRequest(recordTypes = setOf(type.recordClass)))
                        }
                        readAllInRangeStreaming(
                            client = client,
                            type = type.recordClass,
                            start = backfillStart,
                            end = now,
                            pageSize = pageSize,
                        ) { pageRecords ->
                            upsertedCount += pageRecords.size
                            persistPage(
                                client = client,
                                records = pageRecords,
                                deletedIds = emptyList(),
                                zone = zone,
                                nowMillis = nowMillis,
                                affectedDays = affectedDays,
                                tokenEntity = null,
                            )
                            _progress.value = HealthSyncProgress(
                                currentLabel = type.displayName,
                                completedTypes = index,
                                totalTypes = typesToSync.size,
                                recordsUpserted = upsertedCount,
                            )
                        }
                        freshToken
                    }

                    dao.saveChangeToken(
                        HealthChangeTokenEntity(
                            recordType = type.key,
                            token = finalToken,
                            updatedAtMillis = nowMillis,
                            historicBackfilledAtMillis = if (useFullHistory) nowMillis else existingState?.historicBackfilledAtMillis,
                            lastError = null,
                        ),
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    val msg = err.message ?: err::class.simpleName ?: "Read failed"
                    errorsByType[type.key] = msg
                    dao.saveChangeToken(
                        HealthChangeTokenEntity(
                            recordType = type.key,
                            token = existingState?.token,
                            updatedAtMillis = nowMillis,
                            historicBackfilledAtMillis = existingState?.historicBackfilledAtMillis,
                            lastError = msg,
                        ),
                    )
                }
            }

            val medicalCount = if (perms.medicalSupported && perms.medicalGrantedCount > 0) {
                importMedicalResources(client, perms.grantedPermissions, nowMillis)
            } else {
                0
            }

            val today = LocalDate.now(clock.withZone(zone))
            affectedDays += today
            affectedDays += today.minusDays(1)

            val sortedDays = affectedDays.sorted()
            sortedDays.chunked(30).forEach { chunk ->
                val dailyChunk = chunk.map { day -> buildDailyEntity(client, perms.grantedPermissions, day, zone, nowMillis) }
                dao.upsertDaily(dailyChunk)
            }

            return@withContext HealthImportResult(
                upsertedRecords = upsertedCount,
                deletedRecords = deletedCount,
                medicalResourcesImported = medicalCount,
                daysRecomputed = sortedDays.size,
                usedFullHistory = useFullHistory,
                errorsByType = errorsByType,
            )
        } finally {
            _progress.value = null
        }
    }

    private suspend fun persistPage(
        client: HealthConnectClient,
        records: List<Record>,
        deletedIds: List<String>,
        zone: ZoneId,
        nowMillis: Long,
        affectedDays: MutableSet<LocalDate>,
        tokenEntity: HealthChangeTokenEntity?,
    ) {
        if (records.isEmpty() && deletedIds.isEmpty() && tokenEntity == null) return

        val recordEntities = ArrayList<HealthRecordEntity>(records.size)
        val sampleEntities = ArrayList<HealthSampleEntity>(records.size)
        val sleepEntities = ArrayList<SleepSessionEntity>()
        val exerciseEntities = ArrayList<ExerciseSessionEntity>()

        for (r in records) {
            val extracted = HealthRecordSerializer.extract(r) ?: continue
            markDays(Instant.ofEpochMilli(extracted.startTimeMillis), Instant.ofEpochMilli(extracted.endTimeMillis), zone, affectedDays)
            recordEntities += HealthRecordEntity(
                id = extracted.id,
                recordType = extracted.recordType.key,
                category = extracted.recordType.category.key,
                startTimeMillis = extracted.startTimeMillis,
                endTimeMillis = extracted.endTimeMillis,
                startZoneOffsetSeconds = extracted.startZoneOffsetSeconds,
                endZoneOffsetSeconds = extracted.endZoneOffsetSeconds,
                dataOriginPackage = extracted.dataOriginPackage,
                recordingMethod = extracted.recordingMethod,
                deviceType = extracted.deviceType,
                deviceManufacturer = extracted.deviceManufacturer,
                deviceModel = extracted.deviceModel,
                clientRecordId = extracted.clientRecordId,
                clientRecordVersion = extracted.clientRecordVersion,
                lastModifiedTimeMillis = extracted.lastModifiedTimeMillis,
                primarySummary = extracted.primarySummary,
                primaryValue = extracted.primaryValue,
                primaryUnit = extracted.primaryUnit,
                payloadJson = extracted.payloadJson,
                fetchedAtMillis = nowMillis,
                updatedAt = nowMillis,
                syncedAt = null,
            )
            for (s in extracted.samples) {
                sampleEntities += HealthSampleEntity(
                    recordType = s.recordType,
                    recordedAtMillis = s.recordedAtMillis,
                    endTimeMillis = s.endTimeMillis,
                    value = s.value,
                    unit = s.unit,
                    sourceId = s.sourceId,
                    sourceOrigin = s.sourceOrigin,
                    metadataJson = s.metadataJson,
                    syncedAt = null,
                )
            }
            when (r) {
                is SleepSessionRecord -> sleepEntities += toSleepEntity(r, extracted.id, nowMillis)
                is ExerciseSessionRecord -> exerciseEntities += enrichExerciseSession(client, r, nowMillis)
            }
        }

        if (deletedIds.isNotEmpty()) {
            applyDeletions(deletedIds, zone, nowMillis, affectedDays)
        }
        dao.flushIngestedPage(
            records = recordEntities,
            samples = sampleEntities,
            sleep = sleepEntities,
            exercises = exerciseEntities,
            changeToken = tokenEntity,
        )
    }

    private suspend fun readChangesStreaming(
        client: HealthConnectClient,
        type: KClass<out Record>,
        initialToken: String,
        backfillStart: Instant,
        now: Instant,
        pageSize: Int,
        onPage: suspend (upserts: List<Record>, deletes: List<String>, nextToken: String?) -> Unit,
    ): String {
        var token = initialToken
        while (true) {
            val response = try {
                withRetry { client.getChanges(token) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (!isBinderOrMemoryOverflow(err)) throw err
                val freshToken = withRetry {
                    client.getChangesToken(ChangesTokenRequest(recordTypes = setOf(type)))
                }
                readAllInRangeStreaming(client, type, backfillStart, now, pageSize) { records ->
                    onPage(records, emptyList(), null)
                }
                return freshToken
            }
            if (response.changesTokenExpired) {
                val freshToken = withRetry {
                    client.getChangesToken(ChangesTokenRequest(recordTypes = setOf(type)))
                }
                readAllInRangeStreaming(client, type, backfillStart, now, pageSize) { records ->
                    onPage(records, emptyList(), null)
                }
                return freshToken
            }
            val upserts = ArrayList<Record>()
            val deletes = ArrayList<String>()
            for (change in response.changes) {
                when (change) {
                    is UpsertionChange -> upserts += change.record
                    is DeletionChange -> deletes += change.recordId
                }
            }
            token = response.nextChangesToken
            onPage(upserts, deletes, token)
            if (!response.hasMore) break
        }
        return token
    }

    private suspend fun <T : Record> readAllInRangeStreaming(
        client: HealthConnectClient,
        type: KClass<T>,
        start: Instant,
        end: Instant,
        pageSize: Int,
        onPage: suspend (List<T>) -> Unit,
    ) {
        if (!end.isAfter(start)) return
        var pageToken: String? = null
        try {
            while (true) {
                val response = withRetry {
                    client.readRecords(
                        ReadRecordsRequest(
                            recordType = type,
                            timeRangeFilter = TimeRangeFilter.between(start, end),
                            ascendingOrder = true,
                            pageSize = pageSize,
                            pageToken = pageToken,
                        ),
                    )
                }
                if (response.records.isNotEmpty()) {
                    onPage(response.records)
                }
                pageToken = response.pageToken
                if (pageToken == null) break
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (!isBinderOrMemoryOverflow(err)) throw err
            val spanMillis = end.toEpochMilli() - start.toEpochMilli()
            if (spanMillis > MIN_BISECT_WINDOW_MILLIS) {
                val mid = Instant.ofEpochMilli(start.toEpochMilli() + spanMillis / 2)
                readAllInRangeStreaming(client, type, start, mid, pageSize, onPage)
                readAllInRangeStreaming(client, type, mid, end, pageSize, onPage)
            } else if (pageSize > MIN_BISECT_PAGE_SIZE) {
                val smaller = (pageSize / 4).coerceAtLeast(MIN_BISECT_PAGE_SIZE)
                readAllInRangeStreaming(client, type, start, end, smaller, onPage)
            } else {
                throw err
            }
        }
    }

    private suspend fun <T> withRetry(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (isBinderOrMemoryOverflow(err) || attempt >= MAX_IPC_RETRIES || !isTransientQuotaOrIpcError(err)) {
                    throw err
                }
                val backoffMs = 500L shl attempt
                attempt++
                delay(backoffMs)
            }
        }
    }

    private fun isBinderOrMemoryOverflow(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is TransactionTooLargeException || cur is OutOfMemoryError) return true
            val msg = cur.message.orEmpty()
            if (msg.contains("TransactionTooLarge", ignoreCase = true) ||
                msg.contains("binder", ignoreCase = true) && msg.contains("large", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun isTransientQuotaOrIpcError(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is DeadObjectException || cur is RemoteException) return true
            val msg = cur.message.orEmpty()
            if (msg.contains("rate", ignoreCase = true) ||
                msg.contains("quota", ignoreCase = true) ||
                msg.contains("throttl", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun pageSizeFor(type: HealthRecordType): Int = when (type) {
        HealthRecordType.HEART_RATE,
        HealthRecordType.POWER,
        HealthRecordType.SPEED,
        HealthRecordType.STEPS_CADENCE,
        HealthRecordType.CYCLING_PEDALING_CADENCE,
        HealthRecordType.SKIN_TEMPERATURE,
        HealthRecordType.EXERCISE_SESSION,
        HealthRecordType.PLANNED_EXERCISE_SESSION,
        -> HEAVY_RECORD_PAGE_SIZE
        else -> DEFAULT_RECORD_PAGE_SIZE
    }

    @OptIn(ExperimentalPersonalHealthRecordApi::class)
    private suspend fun importMedicalResources(
        client: HealthConnectClient,
        granted: Set<String>,
        nowMillis: Long,
    ): Int {
        val sourcesById = runCatching {
            client.getMedicalDataSources(GetMedicalDataSourcesRequest(emptyList())).associateBy { it.id }
        }.getOrDefault(emptyMap())

        var totalImported = 0
        for (medType in HealthMedicalResourceType.entries) {
            if (medType.readPermission !in granted) continue
            runCatching {
                var pageToken: String? = null
                while (true) {
                    val req = if (pageToken == null) {
                        ReadMedicalResourcesInitialRequest(medType.resourceType, emptySet(), 100)
                    } else {
                        ReadMedicalResourcesPageRequest(pageToken, 100)
                    }
                    val resp = withRetry { client.readMedicalResources(req) }
                    val pageRows = resp.medicalResources.map { res ->
                        val src = sourcesById[res.dataSourceId]
                        val id = "${res.id.dataSourceId}:${res.id.fhirResourceType}:${res.id.fhirResourceId}"
                        HealthMedicalResourceEntity(
                            id = id,
                            medicalResourceType = res.type,
                            medicalResourceTypeLabel = medType.displayName,
                            dataSourceId = res.dataSourceId,
                            dataSourceName = src?.displayName,
                            dataSourcePackage = src?.packageName,
                            fhirVersion = "${res.fhirVersion.major}.${res.fhirVersion.minor}.${res.fhirVersion.patch}",
                            fhirResourceType = res.fhirResource.type,
                            fhirResourceTypeLabel = HealthEnumLabels.fhirResourceType(res.fhirResource.type),
                            fhirResourceId = res.fhirResource.id,
                            fhirJson = res.fhirResource.data,
                            fetchedAtMillis = nowMillis,
                            updatedAt = nowMillis,
                            syncedAt = null,
                        )
                    }
                    if (pageRows.isNotEmpty()) {
                        dao.upsertMedicalResources(pageRows)
                        totalImported += pageRows.size
                    }
                    pageToken = resp.nextPageToken
                    if (pageToken == null) break
                }
            }
        }
        return totalImported
    }

    private fun toSleepEntity(record: SleepSessionRecord, id: String, nowMillis: Long): SleepSessionEntity {
        val durationMin = Duration.between(record.startTime, record.endTime).toMinutes().toInt().coerceAtLeast(0)
        val stagesJson = JsonArray(
            record.stages.map { st ->
                buildJsonObject {
                    put("startTimeMillis", JsonPrimitive(st.startTime.toEpochMilli()))
                    put("endTimeMillis", JsonPrimitive(st.endTime.toEpochMilli()))
                    put("stage", JsonPrimitive(HealthEnumLabels.sleepStage(st.stage)))
                }
            },
        ).toString()
        return SleepSessionEntity(
            id = id,
            startTimeMillis = record.startTime.toEpochMilli(),
            endTimeMillis = record.endTime.toEpochMilli(),
            durationMin = durationMin,
            title = record.title,
            notes = record.notes,
            stagesJson = stagesJson,
            sourceOrigin = record.metadata.dataOrigin.packageName,
            deleted = false,
            updatedAt = nowMillis,
        )
    }

    private suspend fun enrichExerciseSession(
        client: HealthConnectClient,
        record: ExerciseSessionRecord,
        nowMillis: Long,
    ): ExerciseSessionEntity {
        val startMillis = record.startTime.toEpochMilli()
        val endMillis = record.endTime.toEpochMilli()
        val origin = record.metadata.dataOrigin.packageName
        val id = record.metadata.id.ifBlank {
            "${HealthRecordType.EXERCISE_SESSION.key}:$startMillis:$endMillis:$origin"
        }

        val hrStats = dao.sampleStatsInRangeForOrigin(HealthRecordType.HEART_RATE.key, origin, startMillis, endMillis)
        val avgHr = hrStats?.takeIf { it.sampleCount > 0 }?.avgValue
        val maxHr = hrStats?.takeIf { it.sampleCount > 0 }?.maxValue

        val agg = runCatching {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(DistanceRecord.DISTANCE_TOTAL, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(record.startTime, record.endTime),
                ),
            )
        }.getOrNull()

        val routeCount = when (val route = record.exerciseRouteResult) {
            is ExerciseRouteResult.Data -> route.exerciseRoute.route.size
            else -> 0
        }

        return ExerciseSessionEntity(
            id = id,
            startTimeMillis = startMillis,
            endTimeMillis = endMillis,
            exerciseType = HealthEnumLabels.exerciseType(record.exerciseType),
            title = record.title,
            notes = record.notes,
            distanceMeters = agg?.get(DistanceRecord.DISTANCE_TOTAL)?.inMeters,
            activeCaloriesKcal = agg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories,
            avgHrBpm = avgHr,
            maxHrBpm = maxHr,
            segmentCount = record.segments.size,
            lapCount = record.laps.size,
            routePointCount = routeCount,
            sourceOrigin = origin,
            deleted = false,
            updatedAt = nowMillis,
        )
    }

    private suspend fun applyDeletions(
        deletedIds: List<String>,
        zone: ZoneId,
        nowMillis: Long,
        affectedDays: MutableSet<LocalDate>,
    ) {
        val sleepDeletes = mutableListOf<SleepSessionEntity>()
        val exDeletes = mutableListOf<ExerciseSessionEntity>()

        deletedIds.chunked(500).forEach { chunk ->
            dao.getRecordsByIds(chunk).forEach { rec ->
                markDays(Instant.ofEpochMilli(rec.startTimeMillis), Instant.ofEpochMilli(rec.endTimeMillis), zone, affectedDays)
            }
            dao.deleteRecordsByIds(chunk)

            for (id in chunk) {
                val sleep = dao.getSleep(id)
                if (sleep != null && !sleep.deleted) {
                    markDays(Instant.ofEpochMilli(sleep.startTimeMillis), Instant.ofEpochMilli(sleep.endTimeMillis), zone, affectedDays)
                    sleepDeletes += sleep.copy(deleted = true, updatedAt = nowMillis, syncedAt = null)
                }
                val ex = dao.getExercise(id)
                if (ex != null && !ex.deleted) {
                    markDays(Instant.ofEpochMilli(ex.startTimeMillis), Instant.ofEpochMilli(ex.endTimeMillis), zone, affectedDays)
                    exDeletes += ex.copy(deleted = true, updatedAt = nowMillis, syncedAt = null)
                }
            }

            dao.samplesBySourceIds(chunk).forEach { s ->
                affectedDays += Instant.ofEpochMilli(s.recordedAtMillis).atZone(zone).toLocalDate()
            }
            dao.deleteSamplesBySourceIds(chunk)
            dao.queueDeletedSampleIds(chunk.map { PendingSampleDeleteEntity(it, nowMillis) })
        }

        if (sleepDeletes.isNotEmpty()) dao.upsertSleep(sleepDeletes)
        if (exDeletes.isNotEmpty()) dao.upsertExercises(exDeletes)
    }

    @OptIn(androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi::class)
    private suspend fun buildDailyEntity(
        client: HealthConnectClient,
        granted: Set<String>,
        day: LocalDate,
        zone: ZoneId,
        nowMillis: Long,
    ): DailyHealthEntity {
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        val startMillis = start.toEpochMilli()
        val endMillis = end.toEpochMilli() - 1

        val metrics = mutableSetOf<AggregateMetric<*>>()
        if (HealthRecordType.STEPS.readPermission in granted) metrics += StepsRecord.COUNT_TOTAL
        if (HealthRecordType.DISTANCE.readPermission in granted) metrics += DistanceRecord.DISTANCE_TOTAL
        if (HealthRecordType.ACTIVE_CALORIES_BURNED.readPermission in granted) metrics += ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
        if (HealthRecordType.TOTAL_CALORIES_BURNED.readPermission in granted) metrics += TotalCaloriesBurnedRecord.ENERGY_TOTAL
        if (HealthRecordType.BASAL_METABOLIC_RATE.readPermission in granted) metrics += BasalMetabolicRateRecord.BASAL_CALORIES_TOTAL
        if (HealthRecordType.ELEVATION_GAINED.readPermission in granted) metrics += ElevationGainedRecord.ELEVATION_GAINED_TOTAL
        if (HealthRecordType.FLOORS_CLIMBED.readPermission in granted) metrics += FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL
        if (HealthRecordType.WHEELCHAIR_PUSHES.readPermission in granted) metrics += WheelchairPushesRecord.COUNT_TOTAL
        if (HealthRecordType.EXERCISE_SESSION.readPermission in granted) metrics += ExerciseSessionRecord.EXERCISE_DURATION_TOTAL
        if (HealthRecordType.SLEEP_SESSION.readPermission in granted) metrics += SleepSessionRecord.SLEEP_DURATION_TOTAL
        if (HealthRecordType.MINDFULNESS_SESSION.readPermission in granted) metrics += MindfulnessSessionRecord.MINDFULNESS_DURATION_TOTAL
        if (HealthRecordType.HYDRATION.readPermission in granted) metrics += HydrationRecord.VOLUME_TOTAL
        if (HealthRecordType.NUTRITION.readPermission in granted) {
            metrics += NutritionRecord.ENERGY_TOTAL
            metrics += NutritionRecord.PROTEIN_TOTAL
            metrics += NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL
            metrics += NutritionRecord.TOTAL_FAT_TOTAL
        }
        if (HealthRecordType.RESTING_HEART_RATE.readPermission in granted) metrics += RestingHeartRateRecord.BPM_AVG
        if (HealthRecordType.HEART_RATE.readPermission in granted) {
            metrics += HeartRateRecord.BPM_AVG
            metrics += HeartRateRecord.BPM_MIN
            metrics += HeartRateRecord.BPM_MAX
        }

        val agg = if (metrics.isNotEmpty()) {
            runCatching {
                client.aggregate(AggregateRequest(metrics = metrics, timeRangeFilter = TimeRangeFilter.between(start, end)))
            }.getOrNull()
        } else {
            null
        }

        val restingFromSamples = dao.sampleStatsInRange(HealthRecordType.RESTING_HEART_RATE.key, startMillis, endMillis)?.avgValue
        val hrStats = dao.sampleStatsInRange(HealthRecordType.HEART_RATE.key, startMillis, endMillis)
        val hrv = dao.sampleStatsInRange(HealthRecordType.HEART_RATE_VARIABILITY_RMSSD.key, startMillis, endMillis)?.avgValue
        val spo2 = dao.sampleStatsInRange(HealthRecordType.OXYGEN_SATURATION.key, startMillis, endMillis)?.avgValue
        val resp = dao.sampleStatsInRange(HealthRecordType.RESPIRATORY_RATE.key, startMillis, endMillis)?.avgValue
        val skinTemp = dao.sampleStatsInRange(HealthRecordType.SKIN_TEMPERATURE.key, startMillis, endMillis)?.avgValue
        val weight = dao.latestSampleValueInRange(HealthRecordType.WEIGHT.key, startMillis, endMillis)
        val bodyFat = dao.latestSampleValueInRange(HealthRecordType.BODY_FAT.key, startMillis, endMillis)

        return DailyHealthEntity(
            dayIso = day.toString(),
            steps = agg?.get(StepsRecord.COUNT_TOTAL)?.toInt(),
            distanceMeters = agg?.get(DistanceRecord.DISTANCE_TOTAL)?.inMeters,
            activeCaloriesKcal = agg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories,
            totalCaloriesKcal = agg?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories,
            basalCaloriesKcal = agg?.get(BasalMetabolicRateRecord.BASAL_CALORIES_TOTAL)?.inKilocalories,
            elevationGainedMeters = agg?.get(ElevationGainedRecord.ELEVATION_GAINED_TOTAL)?.inMeters,
            floorsClimbed = agg?.get(FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL),
            wheelchairPushes = agg?.get(WheelchairPushesRecord.COUNT_TOTAL)?.toInt(),
            exerciseDurationMin = agg?.get(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)?.toMinutes()?.toInt(),
            sleepDurationMin = agg?.get(SleepSessionRecord.SLEEP_DURATION_TOTAL)?.toMinutes()?.toInt(),
            mindfulnessDurationMin = agg?.get(MindfulnessSessionRecord.MINDFULNESS_DURATION_TOTAL)?.toMinutes()?.toInt(),
            hydrationMl = agg?.get(HydrationRecord.VOLUME_TOTAL)?.inMilliliters,
            nutritionCaloriesKcal = agg?.get(NutritionRecord.ENERGY_TOTAL)?.inKilocalories,
            nutritionProteinGrams = agg?.get(NutritionRecord.PROTEIN_TOTAL)?.inGrams,
            nutritionCarbsGrams = agg?.get(NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL)?.inGrams,
            nutritionFatGrams = agg?.get(NutritionRecord.TOTAL_FAT_TOTAL)?.inGrams,
            restingHrBpm = agg?.get(RestingHeartRateRecord.BPM_AVG)?.toDouble() ?: restingFromSamples,
            hrAvgBpm = agg?.get(HeartRateRecord.BPM_AVG)?.toDouble() ?: hrStats?.avgValue,
            hrMinBpm = agg?.get(HeartRateRecord.BPM_MIN)?.toDouble() ?: hrStats?.minValue,
            hrMaxBpm = agg?.get(HeartRateRecord.BPM_MAX)?.toDouble() ?: hrStats?.maxValue,
            hrvRmssdMs = hrv,
            spo2Pct = spo2,
            respiratoryRateRpm = resp,
            skinTempDeltaC = skinTemp,
            weightKg = weight,
            bodyFatPct = bodyFat,
            sourceOrigin = null,
            updatedAt = nowMillis,
        )
    }

    private fun markDays(start: Instant, end: Instant, zone: ZoneId, out: MutableSet<LocalDate>) {
        var cur = start.atZone(zone).toLocalDate()
        val last = end.atZone(zone).toLocalDate()
        while (!cur.isAfter(last)) {
            out += cur
            cur = cur.plusDays(1)
        }
    }

    companion object {
        private const val DEFAULT_LOOKBACK_DAYS = 30L
        private const val DEFAULT_RECORD_PAGE_SIZE = 500
        private const val HEAVY_RECORD_PAGE_SIZE = 100
        private const val MIN_BISECT_WINDOW_MILLIS = 15 * 60_000L
        private const val MIN_BISECT_PAGE_SIZE = 10
        private const val MAX_IPC_RETRIES = 3
    }
}
