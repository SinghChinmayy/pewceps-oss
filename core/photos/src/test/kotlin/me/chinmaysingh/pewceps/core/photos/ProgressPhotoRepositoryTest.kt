package me.chinmaysingh.pewceps.core.photos

import android.net.Uri
import androidx.room.Room
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.PhotosDatabase
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A clock the test moves by hand, so rows get distinct created_at values. */
private class TickClock(var millis: Long) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = Instant.ofEpochMilli(millis)
}

@RunWith(RobolectricTestRunner::class)
class ProgressPhotoRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val d1 = LocalDate.of(2026, 12, 10)
    private val d2 = LocalDate.of(2026, 12, 11)
    private val today = LocalDate.of(2026, 12, 12)

    private lateinit var database: PhotosDatabase
    private lateinit var dir: File
    private lateinit var store: PhotoStore
    private lateinit var clock: TickClock
    private lateinit var repository: RoomProgressPhotoRepository

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(app, PhotosDatabase::class.java).allowMainThreadQueries().build()
        dir = File(tmp.root, "progress_photos")
        clock = TickClock(Instant.parse("2026-12-12T08:00:00Z").toEpochMilli())
        store = FilePhotoStore(dir, app.contentResolver, clock)
        repository = RoomProgressPhotoRepository(database.progressPhotoDao(), store, clock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun add(pose: Pose?, date: LocalDate): ProgressPhoto {
        clock.millis += 1000
        return repository.add(byteArrayOf(1, 2, 3), pose, date)
    }

    private fun sourceFile(name: String) = tmp.newFile(name).also { it.writeBytes(byteArrayOf(9, 9)) }

    @Test
    fun `add writes the file and the row`() = runTest {
        val photo = add(Pose.FRONT, d1)

        assertEquals(Pose.FRONT, photo.pose)
        assertEquals(d1, photo.date)
        assertTrue(photo.file.exists())
        assertEquals(listOf(photo), repository.observeAll().first())
    }

    @Test
    fun `add without a date uses today`() = runTest {
        assertEquals(today, repository.add(byteArrayOf(1), Pose.BACK).date)
    }

    @Test
    fun `observeAll is newest date first then newest created`() = runTest {
        val oldDay = add(Pose.FRONT, d1)
        val newDayFirst = add(Pose.FRONT, d2)
        val newDaySecond = add(Pose.BACK, d2)

        assertEquals(listOf(newDaySecond, newDayFirst, oldDay).map { it.id }, repository.observeAll().first().map { it.id })
    }

    @Test
    fun `many photos of one pose on one day are all kept`() = runTest {
        repeat(3) { add(Pose.FRONT, d1) }

        val all = repository.observeAll().first()
        assertEquals(3, all.size)
        assertEquals(3, all.map { it.id }.toSet().size)
        assertEquals(3, all.map { it.file.name }.toSet().size)
    }

    @Test
    fun `a photo can be unlabelled`() = runTest {
        val photo = add(null, d1)

        assertNull(repository.observeAll().first().single().pose)
        assertEquals(photo.id, repository.observeAll().first().single().id)
    }

    @Test
    fun `setPose labels, relabels and unlabels`() = runTest {
        val photo = add(null, d1)

        repository.setPose(photo.id, Pose.ABS)
        assertEquals(Pose.ABS, repository.observeAll().first().single().pose)

        repository.setPose(photo.id, Pose.QUADS)
        assertEquals(Pose.QUADS, repository.observeAll().first().single().pose)

        repository.setPose(photo.id, null)
        assertNull(repository.observeAll().first().single().pose)
    }

    @Test
    fun `setDate moves the photo in the ordering`() = runTest {
        val a = add(Pose.FRONT, d1)
        val b = add(Pose.FRONT, d2)
        assertEquals(listOf(b.id, a.id), repository.observeAll().first().map { it.id })

        repository.setDate(a.id, today)

        val all = repository.observeAll().first()
        assertEquals(listOf(a.id, b.id), all.map { it.id })
        assertEquals(today, all.first().date)
    }

    @Test
    fun `delete removes the row and the file`() = runTest {
        val keep = add(Pose.FRONT, d1)
        val gone = add(Pose.BACK, d1)

        repository.delete(gone.id)

        assertEquals(listOf(keep.id), repository.observeAll().first().map { it.id })
        assertFalse(gone.file.exists())
        assertTrue(keep.file.exists())
        repository.delete(gone.id)
    }

    @Test
    fun `add that cannot write the row removes the file and rethrows`() = runTest {
        val failing = object : ProgressPhotoDao by database.progressPhotoDao() {
            override suspend fun insert(entity: ProgressPhotoEntity) = throw IllegalStateException("db down")
        }
        val repo = RoomProgressPhotoRepository(failing, store, clock)

        assertFailsWith<IllegalStateException> { repo.add(byteArrayOf(1), Pose.FRONT, d1) }

        assertEquals(emptyList(), dir.list()?.toList().orEmpty())
        assertEquals(emptyList(), repository.observeAll().first())
    }

    @Test
    fun `import adds every readable uri`() = runTest {
        val uris = listOf(sourceFile("a.jpg"), sourceFile("b.jpg")).map { Uri.fromFile(it) }

        val result = repository.import(uris, Pose.FRONT, d1)

        assertEquals(2, result.added.size)
        assertEquals(emptyList(), result.failed)
        assertEquals(setOf(Pose.FRONT), result.added.map { it.pose }.toSet())
        assertTrue(result.added.all { it.file.exists() && it.date == d1 })
        assertEquals(2, repository.observeAll().first().size)
    }

    @Test
    fun `import without pose or date is unlabelled and dated today`() = runTest {
        val photo = repository.import(listOf(Uri.fromFile(sourceFile("a.jpg")))).added.single()

        assertNull(photo.pose)
        assertEquals(today, photo.date)
    }

    @Test
    fun `import failure leaves no row and no file and the others still land`() = runTest {
        val good = Uri.fromFile(sourceFile("good.jpg"))
        val bad = Uri.fromFile(File(tmp.root, "missing.jpg"))

        val result = repository.import(listOf(bad, good))

        assertEquals(listOf(bad), result.failed)
        assertEquals(1, result.added.size)
        assertEquals(1, repository.observeAll().first().size)
        assertEquals(1, dir.list()!!.size)
    }

    @Test
    fun `import where the row insert fails leaves no file`() = runTest {
        val failing = object : ProgressPhotoDao by database.progressPhotoDao() {
            override suspend fun insert(entity: ProgressPhotoEntity) = throw IOException("db down")
        }
        val repo = RoomProgressPhotoRepository(failing, store, clock)
        val uri = Uri.fromFile(sourceFile("a.jpg"))

        val result = repo.import(listOf(uri))

        assertEquals(listOf(uri), result.failed)
        assertEquals(emptyList(), dir.list()?.toList().orEmpty())
    }

    @Test
    fun `observeByPose only returns that pose`() = runTest {
        val front = add(Pose.FRONT, d1)
        add(Pose.BACK, d1)
        add(null, d1)

        repository.observeByPose(Pose.FRONT).test {
            assertEquals(listOf(front.id), awaitItem().map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `observeSkinPhotos returns only skin poses in range newest first`() = runTest {
        val before = add(Pose.FACE_FRONT, d1.minusDays(1))
        val oldInRange = add(Pose.FACE_LEFT, d1)
        add(Pose.FRONT, d1)
        add(null, d1)
        val newFirst = add(Pose.FACE_FRONT, d2)
        val newSecond = add(Pose.FACE_RIGHT, d2)
        val after = add(Pose.FACE_FRONT, d2.plusDays(1))

        repository.observeSkinPhotos(d1, d2).test {
            assertEquals(listOf(newSecond.id, newFirst.id, oldInRange.id), awaitItem().map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(before.id), repository.observeSkinPhotos(d1.minusDays(1), d1.minusDays(1)).first().map { it.id })
        assertEquals(listOf(after.id), repository.observeSkinPhotos(d2.plusDays(1), d2.plusDays(1)).first().map { it.id })
    }

    @Test
    fun `observeSkinPhotos includes both edge days and is empty for a reversed range`() = runTest {
        val a = add(Pose.FACE_FRONT, d1)
        val b = add(Pose.FACE_FRONT, d2)

        assertEquals(setOf(a.id, b.id), repository.observeSkinPhotos(d1, d2).first().map { it.id }.toSet())
        assertEquals(emptyList(), repository.observeSkinPhotos(d2, d1).first())
    }

    @Test
    fun `observeSkinPhotos follows later changes`() = runTest {
        repository.observeSkinPhotos(d1, d2).test {
            assertEquals(emptyList(), awaitItem())
            val photo = add(Pose.FACE_FRONT, d1)
            assertEquals(listOf(photo.id), awaitItem().map { it.id })
            repository.setPose(photo.id, Pose.FRONT)
            assertEquals(emptyList(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `observePosesOn lists each pose once for that day and skips unlabelled`() = runTest {
        add(Pose.FRONT, d1)
        add(Pose.FRONT, d1)
        add(Pose.BACK, d1)
        add(null, d1)
        add(Pose.ABS, d2)

        repository.observePosesOn(d1).test {
            assertEquals(setOf(Pose.FRONT, Pose.BACK), awaitItem())
            val side = add(Pose.SIDE_LEFT, d1)
            assertEquals(setOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT), awaitItem())
            repository.delete(side.id)
            assertEquals(setOf(Pose.FRONT, Pose.BACK), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(emptySet(), repository.observePosesOn(today).first())
    }

    @Test
    fun `latestForPose picks the newest of that exact pose`() = runTest {
        add(Pose.FRONT, d1)
        val newestFront = add(Pose.FRONT, d2)
        add(Pose.BACK, today)
        add(null, today)

        assertEquals(newestFront.id, repository.latestForPose(Pose.FRONT)?.id)
        assertNull(repository.latestForPose(Pose.ABS))
    }

    @Test
    fun `latestForPose breaks a date tie by newest created`() = runTest {
        add(Pose.FRONT, d1)
        val later = add(Pose.FRONT, d1)

        assertEquals(later.id, repository.latestForPose(Pose.FRONT)?.id)
    }

    @Test
    fun `a missing file on disk does not break observers`() = runTest {
        val photo = add(Pose.FRONT, d1)
        photo.file.delete()

        val seen = repository.observeAll().first().single()
        assertEquals(photo.id, seen.id)
        assertFalse(seen.file.exists())
        assertEquals(photo.id, repository.latestForPose(Pose.FRONT)?.id)
    }

    @Test
    fun `a row with an unknown pose key shows as unlabelled`() = runTest {
        database.progressPhotoDao().insert(ProgressPhotoEntity("id1", "legacy_pose", d1.toEpochDay(), "x.jpg", 1, 1))

        assertNull(repository.observeAll().first().single().pose)
    }

    @Test
    fun `add saves the note and the tilt and reads them back`() = runTest {
        clock.millis += 1000
        val saved = repository.add(byteArrayOf(1), Pose.FRONT, d1, note = "after lunch", tiltDeg = -3.4)

        assertEquals("after lunch", saved.note)
        assertEquals(-3.4, saved.tiltDeg)
        val read = repository.observeAll().first().single()
        assertEquals("after lunch", read.note)
        assertEquals(-3.4, read.tiltDeg)
    }

    @Test
    fun `add without a note or tilt leaves both null`() = runTest {
        val photo = add(Pose.FRONT, d1)

        assertNull(photo.note)
        assertNull(photo.tiltDeg)
    }

    @Test
    fun `add trims the note`() = runTest {
        assertEquals("tight", repository.add(byteArrayOf(1), Pose.FRONT, d1, note = "  tight \n").note)
    }

    @Test
    fun `add turns a blank note into null`() = runTest {
        assertNull(repository.add(byteArrayOf(1), Pose.FRONT, d1, note = " \n  ").note)
        assertNull(repository.observeAll().first().single().note)
    }

    @Test
    fun `add cuts a note to 200 characters`() = runTest {
        val saved = repository.add(byteArrayOf(1), Pose.FRONT, d1, note = "x".repeat(250))

        assertEquals(200, saved.note?.length)
        assertEquals(200, repository.observeAll().first().single().note?.length)
    }

    @Test
    fun `updateNote sets, replaces and clears a note`() = runTest {
        val photo = add(Pose.FRONT, d1)

        repository.updateNote(photo.id, "felt strong")
        assertEquals("felt strong", repository.observeAll().first().single().note)

        repository.updateNote(photo.id, "  new one ")
        assertEquals("new one", repository.observeAll().first().single().note)

        repository.updateNote(photo.id, "   ")
        assertNull(repository.observeAll().first().single().note)
    }

    @Test
    fun `updateNote cuts to 200 characters and ignores an unknown id`() = runTest {
        val photo = add(Pose.FRONT, d1)

        repository.updateNote(photo.id, "y".repeat(300))
        repository.updateNote("nope", "ignored")

        assertEquals(200, repository.observeAll().first().single().note?.length)
        assertEquals(1, repository.observeAll().first().size)
    }

    @Test
    fun `updateNote bumps updated_at but not the order`() = runTest {
        val a = add(Pose.FRONT, d1)
        val b = add(Pose.FRONT, d1)
        clock.millis += 5000

        repository.updateNote(a.id, "later edit")

        assertEquals(listOf(b.id, a.id), repository.observeAll().first().map { it.id })
        assertEquals(clock.millis, database.progressPhotoDao().get(a.id)?.updatedAt)
    }

    private suspend fun addTilted(pose: Pose?, date: LocalDate, tilt: Double?): ProgressPhoto {
        clock.millis += 1000
        return repository.add(byteArrayOf(1), pose, date, tiltDeg = tilt)
    }

    @Test
    fun `newestWithTiltForPose skips photos without an angle`() = runTest {
        addTilted(Pose.FRONT, d1, 2.0)
        val withTilt = addTilted(Pose.FRONT, d1, -1.5)
        addTilted(Pose.FRONT, d2, null)

        assertEquals(withTilt.id, repository.newestWithTiltForPose(Pose.FRONT)?.id)
        assertEquals(-1.5, repository.newestWithTiltForPose(Pose.FRONT)?.tiltDeg)
    }

    @Test
    fun `newestWithTiltForPose takes the newest date and ignores other poses`() = runTest {
        addTilted(Pose.FRONT, d1, 1.0)
        val newest = addTilted(Pose.FRONT, d2, 4.0)
        addTilted(Pose.BACK, today, 9.0)
        addTilted(null, today, 9.0)

        assertEquals(newest.id, repository.newestWithTiltForPose(Pose.FRONT)?.id)
    }

    @Test
    fun `newestWithTiltForPose is null with no angle at all`() = runTest {
        addTilted(Pose.FRONT, d1, null)

        assertNull(repository.newestWithTiltForPose(Pose.FRONT))
        assertNull(repository.newestWithTiltForPose(Pose.ABS))
    }

    @Test
    fun `newestWithTiltForPose accepts a zero angle`() = runTest {
        val flat = addTilted(Pose.FRONT, d1, 0.0)

        assertEquals(flat.id, repository.newestWithTiltForPose(Pose.FRONT)?.id)
    }

    @Test
    fun `photosForPose lists exactly that pose oldest first`() = runTest {
        val newer = add(Pose.FRONT, d2)
        val older = add(Pose.FRONT, d1)
        add(Pose.BACK, d1)
        add(null, d1)

        assertEquals(listOf(older.id, newer.id), repository.photosForPose(Pose.FRONT).map { it.id })
        assertEquals(emptyList(), repository.photosForPose(Pose.ABS))
    }

    @Test
    fun `photosForPose breaks a date tie by oldest created`() = runTest {
        val first = add(Pose.FRONT, d1)
        val second = add(Pose.FRONT, d1)

        assertEquals(listOf(first.id, second.id), repository.photosForPose(Pose.FRONT).map { it.id })
    }
}
