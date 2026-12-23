package me.chinmaysingh.pewceps.core.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class RoomSyncStateStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var db: SyncDatabase
    private lateinit var store: RoomSyncStateStore
    private val clock = Clock.fixed(Instant.ofEpochMilli(100_000L), ZoneOffset.UTC)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SyncDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `migrates legacy DataStore state into Room once and persists atomic updates`() = runTest {
        val ds = PreferenceDataStoreFactory.create { tmp.newFile("sync.preferences_pb") }
        ds.edit {
            it[stringPreferencesKey("state.measurements")] = """{"after":42,"known":{"m1":100,"m2":200}}"""
        }
        store = RoomSyncStateStore(db.syncStateDao(), ds, clock)

        val migrated = store.load("measurements")
        assertEquals(42L, migrated.after)
        assertEquals(mapOf("m1" to 100L, "m2" to 200L), migrated.known)
        assertNull(ds.data.first()[stringPreferencesKey("state.measurements")])

        store.save("measurements", CollectionState(after = 55L, known = mapOf("m1" to 150L, "m3" to 300L)))
        val reloaded = store.load("measurements")
        assertEquals(55L, reloaded.after)
        assertEquals(mapOf("m1" to 150L, "m3" to 300L), reloaded.known)

        store.clear()
        assertEquals(CollectionState(), store.load("measurements"))
    }
}
