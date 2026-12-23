package me.chinmaysingh.pewceps.feature.skincare.data

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class SkincareSyncCollectionsTest {
    private lateinit var db: SkincareDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SkincareDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `round-trips skincare products, usage logs, and check-ins`() = runTest {
        val dao = db.skincareDao()
        val prodSync = SkincareProductSyncCollection(dao)
        val logSync = SkincareLogSyncCollection(dao)
        val ciSync = SkincareCheckInSyncCollection(dao)

        dao.saveProduct(
            ProductEntity("prod-1", "SPF 50", "SUNSCREEN", true, false, 127, 20800L, 100L, 200L),
            ProductPlanEntity("prod-1", 20800L, true, false, 127),
        )
        dao.upsertUsageLog(UsageLogEntity(20801L, "morning", "prod-1", "USED", 300L))
        dao.upsertCheckIn(CheckInEntity(20801L, "evening", "GOOD", "", "clear", 400L))

        val pDoc = prodSync.snapshot().single()
        val lDoc = logSync.snapshot().single()
        val cDoc = ciSync.snapshot().single()

        ciSync.deleteLocal(cDoc.id)
        logSync.deleteLocal(lDoc.id)
        prodSync.deleteLocal(pDoc.id)
        assertTrue(dao.allProductsIncludingArchived().isEmpty())

        prodSync.applyRemote(RemoteDoc(pDoc.id, 1L, pDoc.updatedAt, false, pDoc.data), null)
        logSync.applyRemote(RemoteDoc(lDoc.id, 2L, lDoc.updatedAt, false, lDoc.data), null)
        ciSync.applyRemote(RemoteDoc(cDoc.id, 3L, cDoc.updatedAt, false, cDoc.data), null)

        assertEquals("SPF 50", dao.getProduct("prod-1")?.name)
        assertEquals("USED", dao.allUsageLogs().single().status)
        assertEquals("clear", dao.allCheckIns().single().note)
    }
}
