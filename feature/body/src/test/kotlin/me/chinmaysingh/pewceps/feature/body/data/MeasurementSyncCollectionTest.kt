package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class MeasurementSyncCollectionTest {
    private lateinit var database: BodyDatabase
    private lateinit var sync: MeasurementSyncCollection

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BodyDatabase::class.java)
            .allowMainThreadQueries().build()
        sync = MeasurementSyncCollection(database.measurementDao())
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a local row survives a snapshot to remote round trip unchanged`() = runTest {
        val dao = database.measurementDao()
        val row = MeasurementEntity("m1", Site.WEIGHT.key, 20_800, 79.8, createdAt = 111, updatedAt = 222)
        dao.insert(row)
        val doc = sync.snapshot().single()
        assertEquals(222, doc.updatedAt)

        dao.delete("m1")
        sync.applyRemote(RemoteDoc("m1", seq = 1, updatedAt = doc.updatedAt, deleted = false, data = doc.data), blob = null)
        assertEquals(row, dao.get("m1"))
    }

    @Test
    fun `applying a newer remote doc overwrites the row and a remote delete removes it`() = runTest {
        val dao = database.measurementDao()
        dao.insert(MeasurementEntity("m1", Site.WEIGHT.key, 20_800, 80.0, 1, 1))
        val data = JsonObject(
            mapOf(
                "site" to JsonPrimitive(Site.WEIGHT.key), "date" to JsonPrimitive(20_801),
                "value" to JsonPrimitive(81.5), "createdAt" to JsonPrimitive(1),
            ),
        )
        sync.applyRemote(RemoteDoc("m1", 2, updatedAt = 50, deleted = false, data = data), null)
        assertEquals(81.5, dao.get("m1")!!.value)
        assertEquals(50, dao.get("m1")!!.updatedAt)
        sync.deleteLocal("m1")
        assertNull(dao.get("m1"))
    }
}
