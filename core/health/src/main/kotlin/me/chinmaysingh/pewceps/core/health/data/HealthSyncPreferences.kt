package me.chinmaysingh.pewceps.core.health.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class HealthStore

data class HealthSyncMeta(
    val historicFetchEnabled: Boolean = false,
    val backgroundSyncEnabled: Boolean = false,
    val backgroundServerSyncEnabled: Boolean = true,
    val syncIntervalHours: Int = DEFAULT_SYNC_INTERVAL_HOURS,
    val lastImportAtMillis: Long? = null,
    val lastHistoricSyncAtMillis: Long? = null,
    val lastServerSyncAtMillis: Long? = null,
    val lastSyncSummary: String? = null,
    val lastError: String? = null,
) {
    companion object {
        const val DEFAULT_SYNC_INTERVAL_HOURS = 6
        val SUPPORTED_INTERVAL_HOURS = listOf(1, 4, 6, 12, 24)
    }
}

@Singleton
class HealthSyncPreferences @Inject constructor(
    @HealthStore private val store: DataStore<Preferences>,
) {
    private object Keys {
        val historicFetch = booleanPreferencesKey("historic_fetch_enabled")
        val backgroundSync = booleanPreferencesKey("background_sync_enabled")
        val backgroundServerSync = booleanPreferencesKey("background_server_sync_enabled")
        val syncIntervalHours = intPreferencesKey("sync_interval_hours")
        val lastImport = longPreferencesKey("last_import_at")
        val lastHistoricSync = longPreferencesKey("last_historic_sync_at")
        val lastServerSync = longPreferencesKey("last_server_sync_at")
        val lastSummary = stringPreferencesKey("last_sync_summary")
        val lastError = stringPreferencesKey("last_error")
    }

    val meta: Flow<HealthSyncMeta> = store.data.map { prefs ->
        HealthSyncMeta(
            historicFetchEnabled = prefs[Keys.historicFetch] ?: false,
            backgroundSyncEnabled = prefs[Keys.backgroundSync] ?: false,
            backgroundServerSyncEnabled = prefs[Keys.backgroundServerSync] ?: true,
            syncIntervalHours = prefs[Keys.syncIntervalHours] ?: HealthSyncMeta.DEFAULT_SYNC_INTERVAL_HOURS,
            lastImportAtMillis = prefs[Keys.lastImport],
            lastHistoricSyncAtMillis = prefs[Keys.lastHistoricSync],
            lastServerSyncAtMillis = prefs[Keys.lastServerSync],
            lastSyncSummary = prefs[Keys.lastSummary],
            lastError = prefs[Keys.lastError],
        )
    }.distinctUntilChanged()

    suspend fun current(): HealthSyncMeta = meta.first()

    suspend fun setHistoricFetchEnabled(enabled: Boolean) {
        store.edit { it[Keys.historicFetch] = enabled }
    }

    suspend fun setBackgroundSyncEnabled(enabled: Boolean) {
        store.edit { it[Keys.backgroundSync] = enabled }
    }

    suspend fun setBackgroundServerSyncEnabled(enabled: Boolean) {
        store.edit { it[Keys.backgroundServerSync] = enabled }
    }

    suspend fun setSyncIntervalHours(hours: Int) {
        val clamped = hours.coerceIn(1, 24)
        store.edit { it[Keys.syncIntervalHours] = clamped }
    }

    suspend fun recordImport(timestampMillis: Long, historic: Boolean, summary: String) {
        store.edit {
            it[Keys.lastImport] = timestampMillis
            if (historic) it[Keys.lastHistoricSync] = timestampMillis
            it[Keys.lastSummary] = summary
            it.remove(Keys.lastError)
        }
    }

    suspend fun recordServerSync(timestampMillis: Long) {
        store.edit {
            it[Keys.lastServerSync] = timestampMillis
            it.remove(Keys.lastError)
        }
    }

    suspend fun recordError(message: String?) {
        store.edit {
            if (message == null) it.remove(Keys.lastError) else it[Keys.lastError] = message
        }
    }
}
