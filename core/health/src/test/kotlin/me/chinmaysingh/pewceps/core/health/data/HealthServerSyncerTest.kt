package me.chinmaysingh.pewceps.core.health.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import me.chinmaysingh.pewceps.core.sync.AuthMode
import me.chinmaysingh.pewceps.core.sync.DocUpload
import me.chinmaysingh.pewceps.core.sync.HealthSyncResult
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.RemotePage
import me.chinmaysingh.pewceps.core.sync.SyncApi
import me.chinmaysingh.pewceps.core.sync.SyncSettings
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class HealthServerSyncerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: HealthDatabase
    private lateinit var dao: HealthDao
    private lateinit var prefs: HealthSyncPreferences

    private val clock = Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), HealthDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.healthDao()
        val ds = PreferenceDataStoreFactory.create { tempFolder.newFile("health.preferences_pb") }
        prefs = HealthSyncPreferences(ds)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `importAndSync pushes records, samples, daily, sleep, exercises, medical, and deletes then clears queue`() = runTest {
        val now = clock.millis()
        val fakeReader = object : HealthConnectReader {
            override val progress = kotlinx.coroutines.flow.MutableStateFlow<HealthSyncProgress?>(null)
            override fun availability() = HealthAvailability.AVAILABLE
            override fun providerSettingsIntent() = android.content.Intent()
            override suspend fun permissionState() = HealthPermissionState(
                grantedPermissions = setOf("android.permission.health.READ_STEPS", "android.permission.health.READ_HEALTH_DATA_HISTORY"),
                historySupported = true,
                backgroundSupported = true,
            )

            override suspend fun importData(includeHistory: Boolean): HealthImportResult {
                dao.upsertRecords(
                    listOf(
                        HealthRecordEntity(
                            id = "rec-steps-1",
                            recordType = "steps",
                            category = "activity",
                            startTimeMillis = now - 60_000,
                            endTimeMillis = now,
                            startZoneOffsetSeconds = 0,
                            endZoneOffsetSeconds = 0,
                            dataOriginPackage = "com.google.android.apps.fitness",
                            recordingMethod = 2,
                            deviceType = 1,
                            deviceManufacturer = "Google",
                            deviceModel = "Pixel Watch",
                            clientRecordId = null,
                            clientRecordVersion = 1L,
                            lastModifiedTimeMillis = now,
                            primarySummary = "1200 steps",
                            primaryValue = 1200.0,
                            primaryUnit = "count",
                            payloadJson = """{"fields":{"count":1200}}""",
                            fetchedAtMillis = now,
                            updatedAt = now,
                        ),
                    ),
                )
                dao.upsertSamples(
                    listOf(
                        HealthSampleEntity("steps", now - 60_000, now, 1200.0, "count", "rec-steps-1", "com.google.android.apps.fitness", null),
                    ),
                )
                dao.upsertDaily(listOf(DailyHealthEntity(dayIso = "2026-12-16", steps = 1200, updatedAt = now)))
                dao.upsertSleep(listOf(SleepSessionEntity("slp-1", now - 28_800_000, now, 480, null, null, "[]", "fit", false, now)))
                dao.upsertExercises(listOf(ExerciseSessionEntity("ex-1", now - 3_600_000, now, "RUNNING", "Run", null, 5000.0, 400.0, 150.0, 175.0, 1, 2, 10, "fit", false, now)))
                dao.upsertMedicalResources(listOf(HealthMedicalResourceEntity("med-1", 1, "Vaccines", "src-1", "Clinic", "pkg", "4.0.1", 1, "IMMUNIZATION", "imm-1", """{"resourceType":"Immunization"}""", now, now)))
                dao.queueDeletedSampleIds(listOf(PendingSampleDeleteEntity("gone-1", now)))
                return HealthImportResult(1, 1, 1, 1, usedFullHistory = includeHistory)
            }
        }

        val capturedPayloads = mutableListOf<JsonObject>()
        val fakeApi = object : SyncApi {
            override suspend fun pair(address: String, code: String, deviceName: String) = ""
            override suspend fun ping() {}
            override suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc> = emptyList()
            override suspend fun pullDocs(collection: String, after: Long) = RemotePage(emptyList(), null)
            override suspend fun blobIds(): Set<String> = emptySet()
            override suspend fun putBlob(id: String, bytes: ByteArray) = Unit
            override suspend fun getBlob(id: String): ByteArray? = null
            override suspend fun putHealth(payload: JsonObject): HealthSyncResult {
                capturedPayloads += payload
                return HealthSyncResult(1, 1, 1, 1, 1, 1, 1, 1)
            }
        }

        val settingsRepo = object : SyncSettingsRepository {
            private val flow = MutableStateFlow(SyncSettings(authMode = AuthMode.TAILSCALE_IDENTITY, address = "mac.ts.net:8787"))
            override val settings: Flow<SyncSettings> = flow
            override suspend fun current() = flow.value
            override suspend fun save(settings: SyncSettings) = Unit
        }

        val syncer = HealthServerSyncer(fakeReader, dao, prefs, settingsRepo, fakeApi, clock)
        val outcome = syncer.importAndSync(includeHistory = true, pushToServer = true)

        assertTrue(outcome.imported.usedFullHistory)
        assertEquals(1, capturedPayloads.size)
        val payload = capturedPayloads.single()
        assertEquals(1, payload["daily"]!!.jsonArray.size)
        assertEquals(1, payload["sleep"]!!.jsonArray.size)
        assertEquals(1, payload["exercises"]!!.jsonArray.size)
        assertEquals(1, payload["samples"]!!.jsonArray.size)
        assertEquals(1, payload["records"]!!.jsonArray.size)
        assertEquals(1, payload["medicalResources"]!!.jsonArray.size)
        assertEquals(1, payload["deleteRecordIds"]!!.jsonArray.size)
        assertEquals(0, dao.observePendingRecordCount().first())
        assertEquals(0, dao.observePendingSampleCount().first())
        assertEquals(0, syncer.pushOnly())

        // A replaced server database: every stored row goes out again.
        syncer.reset()
        assertEquals(6, syncer.pushOnly())
    }

    @Test
    fun `preferences persist historic and background sync options`() = runTest {
        assertFalse(prefs.current().historicFetchEnabled)
        assertFalse(prefs.current().backgroundSyncEnabled)
        assertTrue(prefs.current().backgroundServerSyncEnabled)
        assertEquals(6, prefs.current().syncIntervalHours)

        prefs.setHistoricFetchEnabled(true)
        prefs.setBackgroundSyncEnabled(true)
        prefs.setBackgroundServerSyncEnabled(false)
        prefs.setSyncIntervalHours(12)

        val updated = prefs.current()
        assertTrue(updated.historicFetchEnabled)
        assertTrue(updated.backgroundSyncEnabled)
        assertFalse(updated.backgroundServerSyncEnabled)
        assertEquals(12, updated.syncIntervalHours)
    }

    @Test
    fun `pushOnly syncs multi-batch samples sharing the same sourceId without dropping rows and SQL aggregates match`() = runTest {
        val t0 = clock.millis()
        val samples = (0 until 2_300).map { i ->
            HealthSampleEntity(
                recordType = "heart_rate",
                recordedAtMillis = t0 + i * 1_000L,
                endTimeMillis = null,
                value = (60 + (i % 41)).toDouble(),
                unit = "bpm",
                sourceId = "hr-rec-big",
                sourceOrigin = "com.fitbit.FitbitMobile",
                metadataJson = null,
            )
        }
        samples.chunked(500).forEach { dao.upsertSamples(it) }

        val stats = dao.sampleStatsInRangeForOrigin("heart_rate", "com.fitbit.FitbitMobile", t0, t0 + 3_000_000L)!!
        assertEquals(2_300, stats.sampleCount)
        assertEquals(60.0, stats.minValue!!, 0.001)
        assertEquals(100.0, stats.maxValue!!, 0.001)

        var totalSamplesSent = 0
        val fakeReader = object : HealthConnectReader {
            override val progress = MutableStateFlow<HealthSyncProgress?>(null)
            override fun availability() = HealthAvailability.AVAILABLE
            override fun providerSettingsIntent() = android.content.Intent()
            override suspend fun permissionState() = HealthPermissionState()
            override suspend fun importData(includeHistory: Boolean) = HealthImportResult(0, 0, 0, 0, false)
        }
        val fakeApi = object : SyncApi {
            override suspend fun pair(address: String, code: String, deviceName: String) = ""
            override suspend fun ping() {}
            override suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc> = emptyList()
            override suspend fun pullDocs(collection: String, after: Long) = RemotePage(emptyList(), null)
            override suspend fun blobIds(): Set<String> = emptySet()
            override suspend fun putBlob(id: String, bytes: ByteArray) = Unit
            override suspend fun getBlob(id: String): ByteArray? = null
            override suspend fun putHealth(payload: JsonObject): HealthSyncResult {
                val n = payload["samples"]?.jsonArray?.size ?: 0
                totalSamplesSent += n
                return HealthSyncResult(0, 0, 0, n, 0, 0, 0, 0)
            }
        }
        val settingsRepo = object : SyncSettingsRepository {
            private val flow = MutableStateFlow(SyncSettings(authMode = AuthMode.TAILSCALE_IDENTITY, address = "mac.ts.net:8787"))
            override val settings: Flow<SyncSettings> = flow
            override suspend fun current() = flow.value
            override suspend fun save(settings: SyncSettings) = Unit
        }

        val syncer = HealthServerSyncer(fakeReader, dao, prefs, settingsRepo, fakeApi, clock)
        val pushed = syncer.pushOnly()
        assertEquals(2_300, pushed)
        assertEquals(2_300, totalSamplesSent)
        assertEquals(0, dao.observePendingSampleCount().first())
    }
}
