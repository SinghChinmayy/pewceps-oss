package me.chinmaysingh.pewceps.feature.body.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.SaveResult
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.data.SiteSummary
import me.chinmaysingh.pewceps.feature.body.data.isValid
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Saturday 12 Dec 2026. */
val TestClock: Clock = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC)
val Today: LocalDate = LocalDate.of(2026, 12, 12)

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    val dispatcher = UnconfinedTestDispatcher()

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

class FakeProfileRepository(initial: Profile = Profile()) : ProfileRepository {
    private val state = MutableStateFlow(initial)
    override val profile: Flow<Profile> = state
    val current: Profile get() = state.value
    var updates = 0
        private set

    override suspend fun update(transform: (Profile) -> Profile) {
        updates++
        state.update(transform)
    }

    fun set(profile: Profile) {
        state.value = profile
    }
}

/** In-memory repository with the same rules as the Room one: several entries per site and day, the newest is the day's value, SI values. */
class FakeMeasurementRepository(seed: List<Measurement> = emptyList()) : MeasurementRepository {
    private val rows = MutableStateFlow(seed)
    private var nextId = seed.size

    /** Every call of [save] in order, with the values it was given. */
    val saves = mutableListOf<Pair<LocalDate, Map<Site, Double>>>()
    val updates = mutableListOf<Pair<String, Double>>()
    val deletes = mutableListOf<String>()

    /** How many times [observeOverview] was collected. */
    var overviewSubscriptions = 0
        private set

    /** When set, the next collection of [observeOverview] throws it. */
    var overviewFailure: Throwable? = null

    /** When set, [save] throws it. */
    var saveFailure: Throwable? = null

    /** When set, [delete] throws it. */
    var deleteFailure: Throwable? = null

    val all: List<Measurement> get() = rows.value
    val snapshot: StateFlow<List<Measurement>> = rows.asStateFlow()

    fun entry(site: Site, date: LocalDate, valueSi: Double): Measurement =
        Measurement(id = "m${nextId}", site = site, date = date, valueSi = valueSi, createdAt = nextId++.toLong()).also { added ->
            rows.update { it + added }
        }

    private fun newestFirst(list: List<Measurement>) =
        list.sortedWith(compareByDescending<Measurement> { it.date }.thenByDescending { it.createdAt })

    override fun observeOverview(): Flow<List<SiteSummary>> = rows
        .map { list ->
            Site.entries.map { site ->
                val entries = newestFirst(list.filter { it.site == site }).distinctBy { it.date }
                SiteSummary(site, entries.getOrNull(0), entries.getOrNull(1))
            }
        }
        .onStart {
            overviewSubscriptions++
            overviewFailure?.let { failure ->
                overviewFailure = null
                throw failure
            }
        }

    override fun observeHistory(site: Site): Flow<List<Measurement>> =
        rows.map { list -> newestFirst(list.filter { it.site == site }) }

    override fun observeAll(): Flow<List<Measurement>> = rows.map(::newestFirst)

    override fun observeDay(date: LocalDate): Flow<Map<Site, Measurement>> =
        rows.map { list -> list.filter { it.date == date }.sortedBy { it.createdAt }.associateBy { it.site } }

    override suspend fun lastBefore(date: LocalDate): Map<Site, Measurement> =
        rows.value.filter { it.date < date }
            .groupBy { it.site }
            .mapValues { (_, entries) -> newestFirst(entries).first() }

    override suspend fun save(date: LocalDate, valuesSi: Map<Site, Double>): SaveResult {
        saves += date to valuesSi
        saveFailure?.let { throw it }
        val invalid = valuesSi.filter { (site, value) -> !site.isValid(value) }.keys
        if (invalid.isNotEmpty()) return SaveResult.Invalid(invalid)
        valuesSi.forEach { (site, value) ->
            rows.update { list -> list + Measurement("m${nextId}", site, date, value, createdAt = nextId++.toLong()) }
        }
        return SaveResult.Ok
    }

    override suspend fun updateValue(id: String, valueSi: Double): SaveResult {
        updates += id to valueSi
        val entry = rows.value.firstOrNull { it.id == id } ?: return SaveResult.Invalid(emptySet())
        if (!entry.site.isValid(valueSi)) return SaveResult.Invalid(setOf(entry.site))
        rows.update { list -> list.map { if (it.id == id) it.copy(valueSi = valueSi) else it } }
        return SaveResult.Ok
    }

    override suspend fun delete(id: String) {
        deletes += id
        deleteFailure?.let { throw it }
        rows.update { list -> list.filterNot { it.id == id } }
    }
}

/** In-memory reminders; saving records the config instead of scheduling anything. */
class FakeReminderRepository : me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository {
    private val defaults = me.chinmaysingh.pewceps.feature.body.reminder.ReminderKind.entries.associate {
        it.key to it.default
    }
    private val state = MutableStateFlow(defaults)

    override fun observe(kind: String): Flow<me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig> =
        state.map { it[kind] ?: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig.Default }

    override suspend fun get(kind: String) =
        state.value[kind] ?: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig.Default

    override suspend fun save(kind: String, config: me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig) {
        state.update { it + (kind to config) }
    }

    override suspend fun rescheduleAll() = Unit
}
