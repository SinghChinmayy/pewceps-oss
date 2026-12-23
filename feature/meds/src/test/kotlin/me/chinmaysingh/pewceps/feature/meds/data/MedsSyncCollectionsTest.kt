package me.chinmaysingh.pewceps.feature.meds.data

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class MedsSyncCollectionsTest {
    private lateinit var db: MedsDatabase

    private val fakeVersions = object : SyncVersionTracker {
        private val map = mutableMapOf<String, Long>()
        override suspend fun stableUpdatedAt(collection: String, id: String, payload: JsonObject) = map.getOrPut("$collection:$id") { 500L }
        override suspend fun recordRemoteVersion(collection: String, id: String, payload: JsonObject, updatedAt: Long) { map["$collection:$id"] = updatedAt }
        override suspend fun removeVersion(collection: String, id: String) { map.remove("$collection:$id") }
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MedsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `round-trips custom ingredients, items with plans, and dose logs`() = runTest {
        val dao = db.medsDao()
        val ingSync = MedsIngredientSyncCollection(dao, fakeVersions)
        val itemSync = MedsItemSyncCollection(dao)
        val logSync = MedsLogSyncCollection(dao)

        dao.upsertIngredient(IngredientEntity("ing-1", "Creatine", "", "g", null, null, custom = true, catalogVersion = 0))
        dao.savePlanEntry(
            ItemEntity("item-1", "Creatine Mono", "SUPPLEMENT", "POWDER", "", 5.0, "g", 100L, 200L),
            ItemPlanEntity("item-1", 20800L, true, "DAILY", 127, 1, 20800L, null),
            listOf(DosePlanEntity("item-1", 20800L, 0, "MORNING", null, 480, 5.0, "g", false)),
            listOf(ItemContentEntity("item-1", 20800L, "ing-1", 5.0, "g")),
        )
        dao.saveLog(
            DoseLogEntity("log-1", 20801L, "item-1", 0, "TAKEN", 5.0, "g", 900L, 900L),
            listOf(LogIngredientEntity("log-1", "ing-1", 5.0, "g")),
        )

        val ingDoc = ingSync.snapshot().single()
        val itemDoc = itemSync.snapshot().single()
        val logDoc = logSync.snapshot().single()

        logSync.deleteLocal("log-1")
        itemSync.deleteLocal("item-1")
        ingSync.deleteLocal("ing-1")
        assertTrue(dao.allItems().isEmpty())

        ingSync.applyRemote(RemoteDoc(ingDoc.id, 1L, ingDoc.updatedAt, false, ingDoc.data), null)
        itemSync.applyRemote(RemoteDoc(itemDoc.id, 2L, itemDoc.updatedAt, false, itemDoc.data), null)
        logSync.applyRemote(RemoteDoc(logDoc.id, 3L, logDoc.updatedAt, false, logDoc.data), null)

        assertEquals("Creatine", dao.customIngredients().single().name)
        assertEquals(1, dao.getDosePlans("item-1", 20800L).size)
        assertEquals(5.0, dao.getLogIngredients("log-1").single().amount)
    }
}
