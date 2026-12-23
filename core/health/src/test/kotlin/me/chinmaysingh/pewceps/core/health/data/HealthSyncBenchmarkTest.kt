package me.chinmaysingh.pewceps.core.health.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import me.chinmaysingh.pewceps.core.sync.AuthMode
import me.chinmaysingh.pewceps.core.sync.HealthSyncResult
import me.chinmaysingh.pewceps.core.sync.HttpSyncApi
import me.chinmaysingh.pewceps.core.sync.SyncApi
import me.chinmaysingh.pewceps.core.sync.SyncSettings
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.GZIPOutputStream
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * Opt-in end-to-end throughput benchmark: Room (on-disk SQLite) -> [HealthServerSyncer] -> [HttpSyncApi] (gzip) -> real `server/`.
 *
 * Run with:
 * `PEWCEPS_BENCHMARK_URL=http://127.0.0.1:... PEWCEPS_BENCHMARK_TOKEN=... ./gradlew :core:health:testDebugUnitTest --tests "*.HealthSyncBenchmarkTest"`
 */
@RunWith(RobolectricTestRunner::class)
class HealthSyncBenchmarkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val url = System.getenv("PEWCEPS_BENCHMARK_URL")
    private val token = System.getenv("PEWCEPS_BENCHMARK_TOKEN")

    @Test
    fun `benchmark 50k samples and 500 records from Room through HttpSyncApi to Postgres server`() = runTest(timeout = 2.minutes) {
        assumeNotNull(url, token)

        val dbFile = tempFolder.newFile("bench-health.db")
        val db = Room.databaseBuilder(RuntimeEnvironment.getApplication(), HealthDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.healthDao()
            val ds = PreferenceDataStoreFactory.create { tempFolder.newFile("bench.preferences_pb") }
            val prefs = HealthSyncPreferences(ds)
            val clock = Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC)
            val now = clock.millis()

            val totalRecords = 500
            val samplesPerRecord = 100
            val totalSamples = totalRecords * samplesPerRecord // 50,000 samples

            val seedStartNs = System.nanoTime()
            val records = (0 until totalRecords).map { idx ->
                val startMs = now - (totalRecords - idx) * 600_000L
                val endMs = startMs + 500_000L
                val sampleJson = (0 until samplesPerRecord).joinToString(",") { s ->
                    """{"timeMillis":${startMs + s * 5_000L},"beatsPerMinute":${65 + (s % 45)}}"""
                }
                HealthRecordEntity(
                    id = "bench-hr-$idx",
                    recordType = "heart_rate",
                    category = "vitals",
                    startTimeMillis = startMs,
                    endTimeMillis = endMs,
                    startZoneOffsetSeconds = 19800,
                    endZoneOffsetSeconds = 19800,
                    dataOriginPackage = "com.fitbit.FitbitMobile",
                    recordingMethod = 1,
                    deviceType = 6,
                    deviceManufacturer = "Fitbit",
                    deviceModel = "Fitbit Air",
                    clientRecordId = "client-hr-$idx",
                    clientRecordVersion = 1L,
                    lastModifiedTimeMillis = now,
                    primarySummary = "82 bpm avg ($samplesPerRecord)",
                    primaryValue = 82.0,
                    primaryUnit = "bpm",
                    payloadJson = """{"fields":{"sampleCount":$samplesPerRecord,"samplesTruncated":false,"avgBpm":82.0,"samples":[$sampleJson]},"metadata":{"id":"bench-hr-$idx"}}""",
                    fetchedAtMillis = now,
                    updatedAt = now,
                )
            }
            records.chunked(250).forEach { dao.upsertRecords(it) }

            val samples = ArrayList<HealthSampleEntity>(totalSamples)
            for (idx in 0 until totalRecords) {
                val startMs = now - (totalRecords - idx) * 600_000L
                for (s in 0 until samplesPerRecord) {
                    samples += HealthSampleEntity(
                        recordType = "heart_rate",
                        recordedAtMillis = startMs + s * 5_000L,
                        endTimeMillis = null,
                        value = (65 + (s % 45)).toDouble(),
                        unit = "bpm",
                        sourceId = "bench-hr-$idx",
                        sourceOrigin = "com.fitbit.FitbitMobile",
                        metadataJson = null,
                    )
                }
            }
            samples.chunked(2_000).forEach { dao.upsertSamples(it) }

            val daily = (0 until 30).map { d ->
                DailyHealthEntity(
                    dayIso = Instant.ofEpochMilli(now - d * 86_400_000L).atZone(ZoneOffset.UTC).toLocalDate().toString(),
                    steps = 8_000 + d * 100,
                    distanceMeters = 6_200.0,
                    activeCaloriesKcal = 420.0,
                    totalCaloriesKcal = 2_150.0,
                    restingHrBpm = 58.0,
                    hrAvgBpm = 76.0,
                    updatedAt = now,
                )
            }
            dao.upsertDaily(daily)

            val sleep = (0 until 30).map { d ->
                val endMs = now - d * 86_400_000L
                SleepSessionEntity(
                    id = "bench-slp-$d",
                    startTimeMillis = endMs - 27_000_000L,
                    endTimeMillis = endMs,
                    durationMin = 450,
                    title = null,
                    notes = null,
                    stagesJson = """[{"startTimeMillis":${endMs - 27_000_000L},"endTimeMillis":$endMs,"stage":"DEEP"}]""",
                    sourceOrigin = "com.fitbit.FitbitMobile",
                    deleted = false,
                    updatedAt = now,
                )
            }
            dao.upsertSleep(sleep)

            val exercises = (0 until 30).map { d ->
                val endMs = now - d * 86_400_000L
                ExerciseSessionEntity(
                    id = "bench-ex-$d",
                    startTimeMillis = endMs - 3_600_000L,
                    endTimeMillis = endMs,
                    exerciseType = "RUNNING",
                    title = "Run $d",
                    notes = null,
                    distanceMeters = 5_500.0,
                    activeCaloriesKcal = 410.0,
                    avgHrBpm = 148.0,
                    maxHrBpm = 176.0,
                    segmentCount = 1,
                    lapCount = 5,
                    routePointCount = 120,
                    sourceOrigin = "com.fitbit.FitbitMobile",
                    deleted = false,
                    updatedAt = now,
                )
            }
            dao.upsertExercises(exercises)
            val seedMs = (System.nanoTime() - seedStartNs) / 1_000_000.0

            val settingsRepo = object : SyncSettingsRepository {
                private val s = SyncSettings(authMode = AuthMode.DEVICE_TOKEN, address = url!!, token = token!!)
                override val settings: Flow<SyncSettings> = flowOf(s)
                override suspend fun current() = s
                override suspend fun save(settings: SyncSettings) = Unit
            }

            val realApi = HttpSyncApi(settingsRepo)
            var rawJsonBytes = 0L
            var gzipWireBytes = 0L
            var httpCalls = 0
            val meteredApi = object : SyncApi by realApi {
                override suspend fun putHealth(payload: JsonObject): HealthSyncResult {
                    httpCalls++
                    val raw = payload.toString().toByteArray()
                    rawJsonBytes += raw.size
                    val gzOut = ByteArrayOutputStream()
                    GZIPOutputStream(gzOut).use { it.write(raw) }
                    gzipWireBytes += gzOut.size()
                    return realApi.putHealth(payload)
                }
            }

            val fakeReader = object : HealthConnectReader {
                override val progress = MutableStateFlow<HealthSyncProgress?>(null)
                override fun availability() = HealthAvailability.AVAILABLE
                override fun providerSettingsIntent() = android.content.Intent()
                override suspend fun permissionState() = HealthPermissionState()
                override suspend fun importData(includeHistory: Boolean) = HealthImportResult(0, 0, 0, 0, false)
            }

            val syncer = HealthServerSyncer(fakeReader, dao, prefs, settingsRepo, meteredApi, clock)

            val syncStartNs = System.nanoTime()
            val pushed = syncer.pushOnly()
            val syncMs = (System.nanoTime() - syncStartNs) / 1_000_000.0

            val noopStartNs = System.nanoTime()
            val noopPushed = syncer.pushOnly()
            val noopMs = (System.nanoTime() - noopStartNs) / 1_000_000.0

            assertEquals(totalRecords + totalSamples + 90, pushed)
            assertEquals(0, noopPushed)
            assertEquals(0, dao.observePendingSampleCount().first())
            assertEquals(0, dao.observePendingRecordCount().first())

            val rowsPerSec = pushed / (syncMs / 1000.0)
            val ratio = (1.0 - gzipWireBytes.toDouble() / rawJsonBytes.toDouble()) * 100.0
            println(
                "BENCHMARK_RESULT " +
                    "seedMs=${"%.1f".format(seedMs)} " +
                    "dbSizeMB=${"%.2f".format(dbFile.length() / (1024.0 * 1024.0))} " +
                    "pushedRows=$pushed " +
                    "httpCalls=$httpCalls " +
                    "syncMs=${"%.1f".format(syncMs)} " +
                    "rowsPerSec=${"%.0f".format(rowsPerSec)} " +
                    "rawJsonMB=${"%.2f".format(rawJsonBytes / (1024.0 * 1024.0))} " +
                    "gzipWireMB=${"%.2f".format(gzipWireBytes / (1024.0 * 1024.0))} " +
                    "gzipSavingsPct=${"%.1f".format(ratio)} " +
                    "noopSyncMs=${"%.1f".format(noopMs)}",
            )
        } finally {
            db.close()
        }
    }
}
