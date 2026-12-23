package me.chinmaysingh.pewceps.core.sync

import kotlinx.serialization.json.JsonObject

/** The server's sync endpoints. Implementations throw [SyncException] with a message fit for the screen. */
interface SyncApi {
    /** Exchanges a one-time pairing QR code at [address] for a per-device bearer token. */
    suspend fun pair(address: String, code: String, deviceName: String): String

    /** Checks address and token (or Tailscale identity). Returns normally when accepted. */
    suspend fun ping()

    /** Null when the server is too old to say. */
    suspend fun serverState(): ServerState? = null

    /** Returns the server's copies that beat an uploaded doc on `updatedAt`; the caller adopts them. */
    suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc>

    suspend fun pullDocs(collection: String, after: Long): RemotePage

    /** Ids of photo blobs the server already holds. */
    suspend fun blobIds(): Set<String>

    suspend fun putBlob(id: String, bytes: ByteArray)

    /** The blob, or null when the server has none under [id]. */
    suspend fun getBlob(id: String): ByteArray?

    /** Batch-upserts Health Connect daily rollups, sleep, exercise sessions, raw samples, and full records. */
    suspend fun putHealth(payload: JsonObject): HealthSyncResult
}

data class DocUpload(val id: String, val updatedAt: Long, val deleted: Boolean, val data: JsonObject?)
