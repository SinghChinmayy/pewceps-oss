package me.chinmaysingh.pewceps.core.profile

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ProfileSyncCollectionTest {
    private lateinit var db: ProfileDatabase
    private lateinit var sync: ProfileSyncCollection

    private val fakeVersions = object : SyncVersionTracker {
        private val map = mutableMapOf<String, Pair<String, Long>>()
        override suspend fun stableUpdatedAt(collection: String, id: String, payload: JsonObject): Long {
            val h = payload.toString()
            val prev = map[id]
            if (prev != null && prev.first == h) return prev.second
            val ts = 100L
            map[id] = h to ts
            return ts
        }
        override suspend fun recordRemoteVersion(collection: String, id: String, payload: JsonObject, updatedAt: Long) {
            map[id] = payload.toString() to updatedAt
        }
        override suspend fun removeVersion(collection: String, id: String) {
            map.remove(id)
        }
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), ProfileDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sync = ProfileSyncCollection(db.profileDao(), fakeVersions)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `round-trips profile entity through snapshot, applyRemote, and deleteLocal`() = runTest {
        db.profileDao().upsert(ProfileEntity(PROFILE_ID, "MALE", 8000L, 178.5, WeightUnit.KG.name, LengthUnit.CM.name))
        val doc = sync.snapshot().single()

        sync.deleteLocal(PROFILE_ID)
        assertNull(db.profileDao().get(PROFILE_ID))

        sync.applyRemote(RemoteDoc(doc.id, 1L, doc.updatedAt, false, doc.data), null)
        val restored = db.profileDao().get(PROFILE_ID)!!
        assertEquals(178.5, restored.heightCm)
        assertEquals("MALE", restored.sex)
        assertTrue(sync.snapshot().isNotEmpty())
    }
}
