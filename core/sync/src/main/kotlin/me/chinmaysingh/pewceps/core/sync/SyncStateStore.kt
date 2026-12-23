package me.chinmaysingh.pewceps.core.sync

/**
 * [after] is the last server `seq` pulled. [known] maps each synced id to the `updatedAt` it had when
 * it last matched the server.
 */
data class CollectionState(val after: Long = 0L, val known: Map<String, Long> = emptyMap())

interface SyncStateStore {
    suspend fun load(collection: String): CollectionState

    suspend fun save(collection: String, state: CollectionState)

    /** The [ServerState.id] the saved state belongs to, or null when none was recorded. */
    suspend fun serverId(): String?

    suspend fun saveServerId(id: String)

    /**
     * Forget what was sent and pulled, e.g. when pointing the app at a different server. The server id
     * stays, so the next run can tell a new address for the same database from a different database.
     */
    suspend fun clear()
}

@javax.inject.Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SyncStore
