package me.chinmaysingh.pewceps.core.common.reminder

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.time.DayOfWeek
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Singleton
class DataStoreReminderRepository @Inject constructor(
    @ReminderStore private val store: DataStore<Preferences>,
    private val scheduler: ReminderScheduler,
    private val defaults: ReminderDefaults = ReminderDefaults(emptyMap()),
) : ReminderRepository {

    override fun observe(kind: String): Flow<ReminderConfig> =
        store.data.map { it.toConfig(kind) }.distinctUntilChanged()

    override suspend fun get(kind: String): ReminderConfig = observe(kind).first()

    override suspend fun save(kind: String, config: ReminderConfig) {
        store.edit { prefs ->
            prefs[daysKey(kind)] = config.days.map { it.name }.toSet()
            prefs[timeKey(kind)] = config.time.toString()
            prefs[enabledKey(kind)] = config.enabled
        }
        scheduler.schedule(kind, config)
    }

    override suspend fun rescheduleAll() {
        val prefs = store.data.first()
        val savedKinds = prefs.asMap().keys
            .map { it.name }
            .filter { it.startsWith(PREFIX) && it.endsWith(ENABLED_SUFFIX) }
            .map { it.removePrefix(PREFIX).removeSuffix(ENABLED_SUFFIX) }
        (defaults.kinds() + savedKinds).forEach { kind ->
            scheduler.schedule(kind, prefs.toConfig(kind))
        }
    }

    private fun Preferences.toConfig(kind: String): ReminderConfig {
        val default = defaults.forKind(kind)
        val days = this[daysKey(kind)]
            ?.mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
        return ReminderConfig(
            days = days ?: default.days,
            time = this[timeKey(kind)]
                ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                ?: default.time,
            enabled = this[enabledKey(kind)] ?: default.enabled,
        )
    }

    private companion object {
        const val PREFIX = "reminder."
        const val ENABLED_SUFFIX = ".enabled"
        fun daysKey(kind: String) = stringSetPreferencesKey("$PREFIX$kind.days")
        fun timeKey(kind: String) = stringPreferencesKey("$PREFIX$kind.time")
        fun enabledKey(kind: String) = booleanPreferencesKey("$PREFIX$kind$ENABLED_SUFFIX")
    }
}
