package me.chinmaysingh.pewceps.core.photos

import androidx.room.Room
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class PhotoSyncCollectionTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var database: PhotosDatabase
    private lateinit var store: PhotoStore
    private lateinit var sync: PhotoSyncCollection

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(app, PhotosDatabase::class.java).allowMainThreadQueries().build()
        store = FilePhotoStore(File(tmp.root, "progress_photos"), app.contentResolver, Clock.systemUTC())
        sync = PhotoSyncCollection(database.progressPhotoDao(), store)
    }

    @After
    fun tearDown() = database.close()

    private suspend fun seed(id: String, bytes: ByteArray) {
        database.progressPhotoDao().insert(
            ProgressPhotoEntity(id, Pose.entries.first().key, 20_800, store.saveBytes(bytes), 1, 2, tiltDeg = 3.5, note = "front"),
        )
    }

    @Test
    fun `metadata and file travel together and arrive intact on a fresh device`() = runTest {
        seed("p1", byteArrayOf(1, 2, 3))
        val doc = sync.snapshot().single()
        val bytes = sync.readBlob("p1")!!
        assertEquals(listOf<Byte>(1, 2, 3), bytes.toList())

        // "Other device": a second, empty database and store.
        sync.deleteLocal("p1")
        assertNull(database.progressPhotoDao().get("p1"))
        assertFalse(sync.hasLocalBlob("p1"))
        sync.applyRemote(RemoteDoc("p1", 1, doc.updatedAt, false, doc.data), bytes)

        val row = database.progressPhotoDao().get("p1")!!
        assertEquals(3.5, row.tiltDeg)
        assertEquals("front", row.note)
        assertEquals(2, row.updatedAt)
        assertTrue(sync.hasLocalBlob("p1"))
        assertEquals(listOf<Byte>(1, 2, 3), sync.readBlob("p1")!!.toList())
    }

    @Test
    fun `a metadata-only update keeps the existing file`() = runTest {
        seed("p1", byteArrayOf(7))
        val before = database.progressPhotoDao().get("p1")!!.fileName
        val doc = sync.snapshot().single()
        sync.applyRemote(RemoteDoc("p1", 2, updatedAt = 99, deleted = false, data = doc.data), blob = null)
        val after = database.progressPhotoDao().get("p1")!!
        assertEquals(before, after.fileName)
        assertEquals(99, after.updatedAt)
    }

    @Test
    fun `deleting removes the file from disk too`() = runTest {
        seed("p1", byteArrayOf(7))
        val file = store.file(database.progressPhotoDao().get("p1")!!.fileName)
        assertTrue(file.exists())
        sync.deleteLocal("p1")
        assertFalse(file.exists())
    }
}
