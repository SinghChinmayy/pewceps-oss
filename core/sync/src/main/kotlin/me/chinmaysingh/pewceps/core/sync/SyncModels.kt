package me.chinmaysingh.pewceps.core.sync

import kotlinx.serialization.json.JsonObject

/** A row as this device holds it. [updatedAt] is epoch millis and decides last-write-wins. */
data class LocalDoc(val id: String, val updatedAt: Long, val data: JsonObject)

/** A row as the server holds it. A [deleted] doc is a tombstone and has no [data]. */
data class RemoteDoc(val id: String, val seq: Long, val updatedAt: Long, val deleted: Boolean, val data: JsonObject?)

/**
 * Which server database is answering. [id] changes when the database is created afresh;
 * [lastSeq] is the highest `seq` it has handed out, so it only goes down after a restore.
 */
data class ServerState(val id: String, val lastSeq: Long)

class RemotePage(val docs: List<RemoteDoc>, val nextAfter: Long?)

/**
 * One kind of data that syncs (measurements, photos). A feature module implements this over its own
 * database and contributes it with `@Binds @IntoSet`; `:core:sync` never sees a DAO.
 */
interface SyncCollection {
    /** The server collection name: `measurements` or `photos`. */
    val name: String

    /** Every row on this device. */
    suspend fun snapshot(): List<LocalDoc>

    /** Inserts or overwrites the row. [blob] is the file bytes when [hasBlobs] and the file is missing here. */
    suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?)

    suspend fun deleteLocal(id: String)

    /** True when each doc owns a file that travels as a blob (photos). */
    val hasBlobs: Boolean get() = false

    /** The file bytes for [id], or null when the file is missing on this device. */
    suspend fun readBlob(id: String): ByteArray? = null

    /** False when the doc exists here but its file does not, so the blob must be downloaded. */
    suspend fun hasLocalBlob(id: String): Boolean = true
}

/** What the last run of one collection did. */
data class CollectionReport(val name: String, val pushed: Int, val pulled: Int, val deleted: Int, val blobsUp: Int, val blobsDown: Int)

data class SyncReport(val collections: List<CollectionReport>, val finishedAt: Long) {
    val summary: String
        get() {
            val up = collections.sumOf { it.pushed + it.blobsUp }
            val down = collections.sumOf { it.pulled + it.blobsDown }
            val gone = collections.sumOf { it.deleted }
            return if (up + down + gone == 0) "Up to date" else "Sent $up, received $down, removed $gone"
        }
}

/** A failure the person can act on. The message is shown as is. */
class SyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class HealthSyncResult(
    val daily: Int,
    val sleep: Int,
    val exercises: Int,
    val samples: Int,
    val deletedSamples: Int,
    val records: Int = 0,
    val medicalResources: Int = 0,
    val deletedRecords: Int = 0,
)

/**
 * Optional post-collection sync participant (e.g. Health Connect batch sync into typed server tables).
 * Features bind implementations with `@Binds @IntoSet` so `:core:sync` never depends on feature modules.
 */
interface SyncParticipant {
    val name: String
    suspend fun sync(api: SyncApi): CollectionReport

    /** The server database was replaced or rolled back: forget what was already sent. */
    suspend fun reset() {}
}
