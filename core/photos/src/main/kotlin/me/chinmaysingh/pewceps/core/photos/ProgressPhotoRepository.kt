package me.chinmaysingh.pewceps.core.photos

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.common.Uuid7
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

interface ProgressPhotoRepository {
    /**
     * Saves [bytes] to disk, then a row. If the row cannot be written the file is removed and the error rethrown.
     * [note] is trimmed and cut to [ProgressPhoto.MaxNoteLength]; blank becomes null. [tiltDeg] is the phone pitch
     * at capture, null when unknown.
     */
    suspend fun add(
        bytes: ByteArray,
        pose: Pose?,
        date: LocalDate? = null,
        note: String? = null,
        tiltDeg: Double? = null,
    ): ProgressPhoto

    /**
     * Copies each of [uris] in, one by one. A failing Uri leaves no file and no row and does not stop
     * the others. [date] defaults to today.
     */
    suspend fun import(uris: List<Uri>, pose: Pose? = null, date: LocalDate? = null): ImportResult

    /** Unknown [id] is ignored. A null [pose] makes the photo unlabelled. */
    suspend fun setPose(id: String, pose: Pose?)

    suspend fun setDate(id: String, date: LocalDate)

    /** Trims, cuts to [ProgressPhoto.MaxNoteLength]; blank clears the note. Unknown [id] is ignored. */
    suspend fun updateNote(id: String, note: String?)

    /** Deletes the row, then the file. Unknown [id] is ignored. */
    suspend fun delete(id: String)

    /** Newest date first, then newest created. */
    fun observeAll(): Flow<List<ProgressPhoto>>

    fun observeByPose(pose: Pose): Flow<List<ProgressPhoto>>

    /**
     * Photos of the [PoseGroup.SKIN] poses dated [from]..[to] (both included), newest date first, then newest created.
     * An empty range ([from] after [to]) is empty.
     */
    fun observeSkinPhotos(from: LocalDate, to: LocalDate): Flow<List<ProgressPhoto>>

    /** The poses that have at least one photo dated [date]; unlabelled photos count for none. */
    fun observePosesOn(date: LocalDate): Flow<Set<Pose>>

    /** The newest photo of exactly [pose] (newest date, then newest created), or null. */
    suspend fun latestForPose(pose: Pose): ProgressPhoto?

    /** The newest photo of exactly [pose] that has a tilt angle (newest date, then newest created), or null. */
    suspend fun newestWithTiltForPose(pose: Pose): ProgressPhoto?

    /** Every photo of exactly [pose], oldest first (oldest date, then oldest created). */
    suspend fun photosForPose(pose: Pose): List<ProgressPhoto>
}

class RoomProgressPhotoRepository @Inject constructor(
    private val dao: ProgressPhotoDao,
    private val store: PhotoStore,
    private val clock: Clock,
) : ProgressPhotoRepository {
    override suspend fun add(bytes: ByteArray, pose: Pose?, date: LocalDate?, note: String?, tiltDeg: Double?): ProgressPhoto =
        persist(store.saveBytes(bytes), pose, date, note, tiltDeg)

    override suspend fun import(uris: List<Uri>, pose: Pose?, date: LocalDate?): ImportResult {
        val added = mutableListOf<ProgressPhoto>()
        val failed = mutableListOf<Uri>()
        for (uri in uris) {
            try {
                added += persist(store.importFrom(uri), pose, date)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed += uri
            }
        }
        return ImportResult(added, failed)
    }

    override suspend fun setPose(id: String, pose: Pose?) = dao.updatePose(id, pose?.key, clock.millis())

    override suspend fun setDate(id: String, date: LocalDate) = dao.updateDate(id, date.toEpochDay(), clock.millis())

    override suspend fun updateNote(id: String, note: String?) =
        dao.updateNote(id, normalizeNote(note), clock.millis())

    override suspend fun delete(id: String) {
        val row = dao.get(id) ?: return
        dao.delete(id)
        store.delete(row.fileName)
    }

    override fun observeAll(): Flow<List<ProgressPhoto>> = dao.observeAll().map { rows -> rows.map { it.toPhoto() } }

    override fun observeByPose(pose: Pose): Flow<List<ProgressPhoto>> =
        dao.observeByPose(pose.key).map { rows -> rows.map { it.toPhoto() } }

    override fun observeSkinPhotos(from: LocalDate, to: LocalDate): Flow<List<ProgressPhoto>> =
        dao.observeInPoses(Pose.of(PoseGroup.SKIN).map { it.key }, from.toEpochDay(), to.toEpochDay())
            .map { rows -> rows.map { it.toPhoto() } }

    override fun observePosesOn(date: LocalDate): Flow<Set<Pose>> =
        dao.observePosesOn(date.toEpochDay()).map { keys -> keys.mapNotNull(Pose::fromKey).toSet() }

    override suspend fun latestForPose(pose: Pose): ProgressPhoto? = dao.latestForPose(pose.key)?.toPhoto()

    override suspend fun newestWithTiltForPose(pose: Pose): ProgressPhoto? =
        dao.newestWithTiltForPose(pose.key)?.toPhoto()

    override suspend fun photosForPose(pose: Pose): List<ProgressPhoto> =
        dao.photosForPose(pose.key).map { it.toPhoto() }

    /** Inserts the row for an already-written [fileName]; if that fails the file is removed. */
    private suspend fun persist(
        fileName: String,
        pose: Pose?,
        date: LocalDate?,
        note: String? = null,
        tiltDeg: Double? = null,
    ): ProgressPhoto {
        val now = clock.millis()
        val entity = ProgressPhotoEntity(
            id = Uuid7.next(now),
            pose = pose?.key,
            date = (date ?: LocalDate.now(clock)).toEpochDay(),
            fileName = fileName,
            createdAt = now,
            updatedAt = now,
            tiltDeg = tiltDeg,
            note = normalizeNote(note),
        )
        try {
            dao.insert(entity)
        } catch (t: Throwable) {
            store.delete(fileName)
            throw t
        }
        return entity.toPhoto()
    }

    /** An unknown pose key (a future version's pose) reads as unlabelled rather than dropping the photo. */
    private fun ProgressPhotoEntity.toPhoto() = ProgressPhoto(
        id = id,
        pose = pose?.let(Pose::fromKey),
        date = LocalDate.ofEpochDay(date),
        file = store.file(fileName),
        createdAt = createdAt,
        tiltDeg = tiltDeg,
        note = note,
    )
}

/** Trims, cuts to [ProgressPhoto.MaxNoteLength], and turns blank into null. */
internal fun normalizeNote(note: String?): String? =
    note?.trim()?.take(ProgressPhoto.MaxNoteLength)?.takeIf { it.isNotBlank() }
