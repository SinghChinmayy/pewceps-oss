package me.chinmaysingh.pewceps.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DataStoreSyncState @Inject constructor(
    @SyncStore private val store: DataStore<Preferences>,
) : SyncStateStore {
    private fun key(collection: String) = stringPreferencesKey("state.$collection")

    override suspend fun load(collection: String): CollectionState {
        val raw = store.data.first()[key(collection)] ?: return CollectionState()
        return runCatching {
            val o = Json.parseToJsonElement(raw).jsonObject
            CollectionState(
                after = o["after"]!!.jsonPrimitive.long,
                known = o["known"]!!.jsonObject.mapValues { it.value.jsonPrimitive.long },
            )
        }.getOrDefault(CollectionState())
    }

    override suspend fun save(collection: String, state: CollectionState) {
        val json: JsonObject = buildJsonObject {
            put("after", JsonPrimitive(state.after))
            put("known", JsonObject(state.known.mapValues { JsonPrimitive(it.value) }))
        }
        store.edit { it[key(collection)] = json.toString() }
    }

    override suspend fun serverId(): String? = store.data.first()[stringPreferencesKey("server.id")]

    override suspend fun saveServerId(id: String) {
        store.edit { it[stringPreferencesKey("server.id")] = id }
    }

    override suspend fun clear() {
        store.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith("state.") }.forEach { prefs.remove(it) }
        }
    }
}
