package me.chinmaysingh.pewceps.feature.photos.ui

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import me.chinmaysingh.pewceps.core.photos.CheckInSettings
import me.chinmaysingh.pewceps.core.photos.ImportResult
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.photos.ProgressPhotoRepository
import java.io.File
import java.time.LocalDate

/** In-memory [ProgressPhotoRepository] with the same ordering as the Room one. */
class FakePhotoRepository(seed: List<ProgressPhoto> = emptyList()) : ProgressPhotoRepository {
    private val rows = MutableStateFlow(seed)
    private var tick = seed.size.toLong()

    val all: List<ProgressPhoto> get() = rows.value

    /** Uri strings whose import fails. */
    val failingUris = mutableSetOf<String>()

    /** Every `import` call: the Uri and the date it was given. */
    val imports = mutableListOf<Pair<Uri, LocalDate?>>()
    val deletes = mutableListOf<String>()

    /** When set, [setPose] and [setDate] throw it. */
    var writeFailure: Throwable? = null

    /** When set, [add] throws it. */
    var addFailure: Throwable? = null

    /** When set, [add] waits for it before writing, so a test can act while a save is in flight. */
    var addGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** When set, [latestForPose] throws it. */
    var latestFailure: Throwable? = null

    /** When set, [delete] throws it. */
    var deleteFailure: Throwable? = null

    /** [deleteFailure] only starts after this many deletes went through. */
    var deleteFailureAfter = 0

    /** When set, [delete] waits for it first, so a test can act while a delete is in flight. */
    var deleteGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** When set, the next collection of [observeAll] throws it once. */
    var observeFailure: Throwable? = null

    var observeSubscriptions = 0
        private set

    fun photo(
        pose: Pose?,
        date: LocalDate,
        id: String = "p${tick + 1}",
        note: String? = null,
        tiltDeg: Double? = null,
    ): ProgressPhoto {
        tick++
        return ProgressPhoto(id, pose, date, File("/fake/$id.jpg"), createdAt = tick, tiltDeg = tiltDeg, note = note)
            .also { added -> rows.update { it + added } }
    }

    fun get(id: String): ProgressPhoto? = rows.value.firstOrNull { it.id == id }

    /** Every `add` call, as given (note and angle included). */
    val adds = mutableListOf<AddCall>()

    data class AddCall(val pose: Pose?, val date: LocalDate?, val note: String?, val tiltDeg: Double?)

    override suspend fun add(bytes: ByteArray, pose: Pose?, date: LocalDate?, note: String?, tiltDeg: Double?): ProgressPhoto {
        addGate?.await()
        addFailure?.let { throw it }
        adds += AddCall(pose, date, note, tiltDeg)
        return photo(pose, date ?: LocalDate.of(2026, 12, 12), note = note, tiltDeg = tiltDeg)
    }

    override suspend fun import(uris: List<Uri>, pose: Pose?, date: LocalDate?): ImportResult {
        val added = mutableListOf<ProgressPhoto>()
        val failed = mutableListOf<Uri>()
        for (uri in uris) {
            imports += uri to date
            if (uri.toString() in failingUris) failed += uri else added += photo(pose, date ?: LocalDate.of(2026, 12, 12))
        }
        return ImportResult(added, failed)
    }

    override suspend fun setPose(id: String, pose: Pose?) {
        writeFailure?.let { throw it }
        rows.update { list -> list.map { if (it.id == id) it.copy(pose = pose) else it } }
    }

    override suspend fun setDate(id: String, date: LocalDate) {
        writeFailure?.let { throw it }
        rows.update { list -> list.map { if (it.id == id) it.copy(date = date) else it } }
    }

    override suspend fun updateNote(id: String, note: String?) {
        writeFailure?.let { throw it }
        val clean = note?.trim()?.take(ProgressPhoto.MaxNoteLength)?.takeIf { it.isNotBlank() }
        rows.update { list -> list.map { if (it.id == id) it.copy(note = clean) else it } }
    }

    override suspend fun delete(id: String) {
        deleteGate?.await()
        deletes += id
        if (deletes.size > deleteFailureAfter) deleteFailure?.let { throw it }
        rows.update { list -> list.filterNot { it.id == id } }
    }

    private fun List<ProgressPhoto>.newestFirst() = sortedWith(compareByDescending<ProgressPhoto> { it.date }.thenByDescending { it.createdAt })

    override fun observeAll(): Flow<List<ProgressPhoto>> = rows.map { it.newestFirst() }.onStart {
        observeSubscriptions++
        observeFailure?.let { failure ->
            observeFailure = null
            throw failure
        }
    }

    override fun observeByPose(pose: Pose): Flow<List<ProgressPhoto>> =
        rows.map { list -> list.filter { it.pose == pose }.newestFirst() }

    override fun observeSkinPhotos(from: LocalDate, to: LocalDate): Flow<List<ProgressPhoto>> =
        rows.map { list ->
            list.filter { it.pose?.group == PoseGroup.SKIN && it.date >= from && it.date <= to }.newestFirst()
        }

    override fun observePosesOn(date: LocalDate): Flow<Set<Pose>> =
        rows.map { list -> list.filter { it.date == date }.mapNotNullTo(mutableSetOf()) { it.pose } }

    override suspend fun newestWithTiltForPose(pose: Pose): ProgressPhoto? =
        rows.value.filter { it.pose == pose && it.tiltDeg != null }.newestFirst().firstOrNull()

    override suspend fun photosForPose(pose: Pose): List<ProgressPhoto> =
        rows.value.filter { it.pose == pose }.newestFirst().reversed()

    override suspend fun latestForPose(pose: Pose): ProgressPhoto? =
        latestFailure?.let { throw it } ?: rows.value.filter { it.pose == pose }.newestFirst().firstOrNull()
}

/** In-memory [CheckInSettings]. Same rules as the Room one: no empty set, body poses only. */
class FakeCheckInSettings(initial: List<Pose> = CheckInSettings.DefaultBodyPoses) : CheckInSettings {
    private val poses = MutableStateFlow(initial)

    /** Every accepted `setBodyPoses` call, in order. */
    val saves = mutableListOf<Set<Pose>>()

    /** When set, `setBodyPoses` throws it. */
    var saveFailure: Throwable? = null

    override fun observeBodyPoses(): Flow<List<Pose>> = poses

    override suspend fun setBodyPoses(poses: Set<Pose>) {
        require(poses.isNotEmpty() && poses.all { it.group == PoseGroup.BODY })
        saveFailure?.let { throw it }
        saves += poses
        this.poses.value = Pose.entries.filter { it in poses }
    }
}

/** Dates by Uri string; anything else has no date. */
class FakeDateReader(private val dates: Map<String, LocalDate> = emptyMap()) : PhotoDateReader {
    override suspend fun dateTaken(uri: Uri): LocalDate? = dates[uri.toString()]
}

/** In-memory [ReminderRepository] for ViewModel tests. */
class FakePhotosReminderRepository : me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository {
    private val configs = MutableStateFlow<Map<String, me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig>>(emptyMap())
    var saveFailure: Throwable? = null

    override fun observe(kind: String): Flow<me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig> =
        configs.map { it[kind] ?: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig.Default }

    override suspend fun get(kind: String) =
        configs.value[kind] ?: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig.Default

    override suspend fun save(kind: String, config: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig) {
        saveFailure?.let { throw it }
        configs.update { it + (kind to config) }
    }

    override suspend fun rescheduleAll() = Unit
}
