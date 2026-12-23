package me.chinmaysingh.pewceps.core.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

private const val BatchSize = 200

/**
 * Two-way sync with last-write-wins on `updatedAt`.
 *
 * The databases keep no dirty flags and no tombstones, so the engine remembers, per collection, which
 * ids it has synced and at what `updatedAt` ([CollectionState.known]). Against that memory:
 * a row whose `updatedAt` differs was edited here, an id that vanished was deleted here.
 * Pushing happens before pulling, so an edit made here is never overwritten by an older server copy.
 *
 * That memory is only true for one server database. Before each run the engine checks the server is
 * still the same one, and otherwise forgets it so that everything is sent again.
 */
@Singleton
class SyncEngine @Inject constructor(
    private val collections: @JvmSuppressWildcards Set<SyncCollection>,
    private val participants: @JvmSuppressWildcards Set<SyncParticipant>,
    private val api: SyncApi,
    private val state: SyncStateStore,
    private val clock: Clock,
) {
    constructor(
        collections: Set<SyncCollection>,
        api: SyncApi,
        state: SyncStateStore,
        clock: Clock,
    ) : this(collections, emptySet(), api, state, clock)

    private val lock = Mutex()

    /** Runs every collection and participant. Concurrent calls queue up instead of racing. */
    suspend fun syncAll(): SyncReport = lock.withLock {
        checkServer()
        val collectionReports = collections.sortedBy { it.name }.map { syncOne(it) }
        val participantReports = participants.sortedBy { it.name }.map { it.sync(api) }
        SyncReport(collectionReports + participantReports, clock.millis())
    }

    /**
     * A new id means a fresh database. A pull cursor past [ServerState.lastSeq] means an older one
     * was restored (or the database was replaced before this device ever recorded an id).
     */
    private suspend fun checkServer() {
        val server = api.serverState() ?: return
        val previousId = state.serverId()
        val replaced = (previousId != null && previousId != server.id) ||
            collections.any { state.load(it.name).after > server.lastSeq }
        if (replaced) {
            participants.forEach { it.reset() }
            state.clear()
        }
        state.saveServerId(server.id)
    }

    private suspend fun syncOne(c: SyncCollection): CollectionReport {
        val st = state.load(c.name)
        val known = st.known.toMutableMap()
        val snapshot = c.snapshot().associateBy { it.id }
        var pulled = 0
        var deleted = 0
        var blobsUp = 0
        var blobsDown = 0

        // ---- push ----
        // Upload missing blobs before doc metadata so other devices never observe a photo row without its file.
        if (c.hasBlobs) {
            val onServer = api.blobIds()
            for (id in snapshot.keys) {
                if (id in onServer) continue
                val bytes = c.readBlob(id) ?: continue
                api.putBlob(id, bytes)
                blobsUp++
            }
        }

        val changed = snapshot.values.filter { known[it.id] != it.updatedAt }
        val gone = known.keys - snapshot.keys
        val now = clock.millis()
        val uploads = changed.map { DocUpload(it.id, it.updatedAt, false, it.data) } +
            gone.map { DocUpload(it, now, true, null) }
        val beaten = uploads.chunked(BatchSize).flatMap { api.putDocs(c.name, it) }
        changed.forEach { known[it.id] = it.updatedAt }
        gone.forEach { known.remove(it) }
        val pushed = uploads.size

        // Edits the server rejected as older than its copy: adopt the winner now, because the pull below
        // starts after its seq and would never see it again.
        var stalledAt: Long? = null // lowest seq of a doc whose file is not on the server yet: retried next run
        for (doc in beaten) {
            when (applyDoc(c, doc, snapshot[doc.id], known)) {
                Applied.Pulled -> pulled++
                Applied.Deleted -> deleted++
                Applied.PulledWithBlob -> { pulled++; blobsDown++ }
                Applied.Stalled -> stalledAt = minOf(stalledAt ?: doc.seq, doc.seq)
                Applied.Nothing -> Unit
            }
        }

        // ---- pull ----
        var after = st.after
        while (true) {
            val page = api.pullDocs(c.name, after)
            for (doc in page.docs) {
                when (applyDoc(c, doc, snapshot[doc.id], known)) {
                    Applied.Pulled -> pulled++
                    Applied.Deleted -> deleted++
                    Applied.PulledWithBlob -> { pulled++; blobsDown++ }
                    Applied.Stalled -> stalledAt = minOf(stalledAt ?: doc.seq, doc.seq)
                    Applied.Nothing -> Unit
                }
            }
            page.docs.maxOfOrNull { it.seq }?.let { after = maxOf(after, it) }
            after = maxOf(after, page.nextAfter ?: after)
            if (page.nextAfter == null) break
        }

        val keep = stalledAt?.let { minOf(after, it - 1) } ?: after
        state.save(c.name, CollectionState(keep, known))
        return CollectionReport(c.name, pushed, pulled, deleted, blobsUp, blobsDown)
    }

    private enum class Applied { Pulled, PulledWithBlob, Deleted, Stalled, Nothing }

    /** Applies one server doc against [local]; keeps [known] in step. */
    private suspend fun applyDoc(c: SyncCollection, doc: RemoteDoc, local: LocalDoc?, known: MutableMap<String, Long>): Applied {
        if (doc.deleted) {
            return when {
                local == null -> { known.remove(doc.id); Applied.Nothing }
                local.updatedAt > doc.updatedAt -> { known.remove(doc.id); Applied.Nothing } // edited here after the delete: comes back on the next push
                else -> { c.deleteLocal(doc.id); known.remove(doc.id); Applied.Deleted }
            }
        }
        if (local == null || doc.updatedAt > local.updatedAt) {
            val missingFile = c.hasBlobs && !c.hasLocalBlob(doc.id)
            val blob = if (missingFile) api.getBlob(doc.id) else null
            if (missingFile && blob == null) return Applied.Stalled // the server has the row but not the file yet
            c.applyRemote(doc, blob)
            known[doc.id] = doc.updatedAt
            return if (blob != null) Applied.PulledWithBlob else Applied.Pulled
        }
        if (local.updatedAt == doc.updatedAt) known[doc.id] = doc.updatedAt
        return Applied.Nothing
    }
}
