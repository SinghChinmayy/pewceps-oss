package me.chinmaysingh.pewceps.core.sync

import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks stable edit timestamps for Room tables that do not carry their own `updated_at` column
 * (e.g., `profile`, `workout`, `exercise`, `ingredient`), so unchanged rows keep a stable `updatedAt`
 * across syncs while local edits get a fresh timestamp for last-write-wins.
 */
interface SyncVersionTracker {
    suspend fun stableUpdatedAt(collection: String, id: String, payload: JsonObject): Long

    suspend fun recordRemoteVersion(collection: String, id: String, payload: JsonObject, updatedAt: Long)

    suspend fun removeVersion(collection: String, id: String)
}

@Singleton
class RoomSyncVersionTracker @Inject constructor(
    private val dao: SyncStateDao,
    private val clock: Clock,
) : SyncVersionTracker {
    override suspend fun stableUpdatedAt(collection: String, id: String, payload: JsonObject): Long {
        val hash = hashPayload(payload)
        val existing = dao.getContentVersion(collection, id)
        if (existing != null && existing.contentHash == hash) return existing.updatedAt
        val now = clock.millis()
        dao.upsertContentVersion(SyncContentVersionEntity(collection, id, hash, now))
        return now
    }

    override suspend fun recordRemoteVersion(collection: String, id: String, payload: JsonObject, updatedAt: Long) {
        dao.upsertContentVersion(SyncContentVersionEntity(collection, id, hashPayload(payload), updatedAt))
    }

    override suspend fun removeVersion(collection: String, id: String) {
        dao.deleteContentVersion(collection, id)
    }

    private fun hashPayload(payload: JsonObject): String =
        MessageDigest.getInstance("SHA-256")
            .digest(payload.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
}
