package me.chinmaysingh.pewceps.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The token sits in app-private storage as plain text. Fine for a self-hosted server on your own tailnet. */
@Singleton
class DataStoreSyncSettings @Inject constructor(
    @SyncStore private val store: DataStore<Preferences>,
    private val state: SyncStateStore,
) : SyncSettingsRepository {
    override val settings: Flow<SyncSettings> = store.data.map { it.toSettings() }.distinctUntilChanged()

    override suspend fun current(): SyncSettings = settings.first()

    override suspend fun save(settings: SyncSettings) {
        val before = current()
        store.edit {
            it[METHOD] = settings.method.key
            it[AUTH_MODE] = settings.authMode.key
            it[ADDRESS] = settings.address.trim()
            it[TOKEN] = settings.token.trim()
        }
        // A different server has different seq numbers and its own copy of the data.
        if (before.baseUrl != settings.copy(address = settings.address.trim()).baseUrl) state.clear()
    }

    private fun Preferences.toSettings() = SyncSettings(
        method = ConnectionMethod.fromKey(this[METHOD]),
        authMode = AuthMode.fromKey(this[AUTH_MODE]),
        address = this[ADDRESS].orEmpty(),
        token = this[TOKEN].orEmpty(),
    )

    private companion object {
        val METHOD = stringPreferencesKey("connection.method")
        val AUTH_MODE = stringPreferencesKey("connection.auth_mode")
        val ADDRESS = stringPreferencesKey("connection.address")
        val TOKEN = stringPreferencesKey("connection.token")
    }
}
