package me.chinmaysingh.pewceps.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ACID Room-backed sync state store (`sync_state.db`), replacing full-file DataStore JSON rewrites.
 * Migrates any pre-existing `DataStore` `state.<collection>` entries on first load.
 */
@Singleton
class RoomSyncStateStore @Inject constructor(
    private val dao: SyncStateDao,
    @SyncStore private val legacyStore: DataStore<Preferences>,
    private val clock: Clock,
) : SyncStateStore {
    private fun legacyKey(collection: String) = stringPreferencesKey("state.$collection")

    override suspend fun load(collection: String): CollectionState {
        val cursor = dao.getCursor(collection)
        val knownRows = dao.knownFor(collection)
        if (cursor != null || knownRows.isNotEmpty()) {
            return CollectionState(
                after = cursor?.afterSeq ?: 0L,
                known = knownRows.associate { it.id to it.updatedAt },
            )
        }

        // One-time migration from legacy DataStore state.<collection> JSON.
        val raw = legacyStore.data.first()[legacyKey(collection)] ?: return CollectionState()
        val migrated = runCatching {
            val o = Json.parseToJsonElement(raw).jsonObject
            CollectionState(
                after = o["after"]!!.jsonPrimitive.long,
                known = o["known"]!!.jsonObject.mapValues { it.value.jsonPrimitive.long },
            )
        }.getOrDefault(CollectionState())
        dao.saveCollectionState(
            collection = collection,
            afterSeq = migrated.after,
            known = migrated.known,
            nowMillis = clock.millis(),
        )
        legacyStore.edit { it.remove(legacyKey(collection)) }
        return migrated
    }

    override suspend fun save(collection: String, state: CollectionState) {
        dao.saveCollectionState(
            collection = collection,
            afterSeq = state.after,
            known = state.known,
            nowMillis = clock.millis(),
        )
    }

    override suspend fun serverId(): String? = legacyStore.data.first()[SERVER_ID]

    override suspend fun saveServerId(id: String) {
        legacyStore.edit { it[SERVER_ID] = id }
    }

    override suspend fun clear() {
        dao.clearAll()
        legacyStore.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith("state.") }.forEach { prefs.remove(it) }
        }
    }

    private companion object {
        val SERVER_ID = stringPreferencesKey("server.id")
    }
}
