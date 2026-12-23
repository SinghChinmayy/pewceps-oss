package me.chinmaysingh.pewceps.core.sync

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class RoomSyncVersionTrackerTest {
    private lateinit var db: SyncDatabase
    private var nowMillis = 1_000L
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SyncDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `keeps timestamp stable for identical payload and updates when content changes`() = runTest {
        val tracker = RoomSyncVersionTracker(db.syncStateDao(), clock)
        val v1 = JsonObject(mapOf("heightCm" to JsonPrimitive(175.0)))
        assertEquals(1_000L, tracker.stableUpdatedAt("profile", "me", v1))

        nowMillis = 2_000L
        assertEquals(1_000L, tracker.stableUpdatedAt("profile", "me", v1))

        val v2 = JsonObject(mapOf("heightCm" to JsonPrimitive(176.0)))
        assertEquals(2_000L, tracker.stableUpdatedAt("profile", "me", v2))

        tracker.recordRemoteVersion("profile", "me", v2, 5_000L)
        nowMillis = 9_000L
        assertEquals(5_000L, tracker.stableUpdatedAt("profile", "me", v2))
    }
}
