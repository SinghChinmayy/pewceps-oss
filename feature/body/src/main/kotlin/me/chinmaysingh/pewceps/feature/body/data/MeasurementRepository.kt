package me.chinmaysingh.pewceps.feature.body.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.chinmaysingh.pewceps.core.common.Uuid7
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

interface MeasurementRepository {
    /** One entry per [Site], in enum order, even when a site has no values. */
    fun observeOverview(): Flow<List<SiteSummary>>

    /** Every entry of [site], newest day first and newest first within a day. */
    fun observeHistory(site: Site): Flow<List<Measurement>>

    /** Every entry of every site, newest day first and newest first within a day. */
    fun observeAll(): Flow<List<Measurement>>

    /** The newest entry per site on [date]. */
    fun observeDay(date: LocalDate): Flow<Map<Site, Measurement>>

    /** Latest value per site strictly before [date], for field hints. */
    suspend fun lastBefore(date: LocalDate): Map<Site, Measurement>

    /** Adds one new entry per site; earlier entries of that day stay. All-or-nothing: any out-of-range value returns [SaveResult.Invalid] and nothing is written. */
    suspend fun save(date: LocalDate, valuesSi: Map<Site, Double>): SaveResult

    /** Unknown [id] or out-of-range [valueSi] returns [SaveResult.Invalid]; nothing is written. */
    suspend fun updateValue(id: String, valueSi: Double): SaveResult

    suspend fun delete(id: String)
}

class RoomMeasurementRepository @Inject constructor(
    private val dao: MeasurementDao,
    private val clock: Clock,
) : MeasurementRepository {
    override fun observeOverview(): Flow<List<SiteSummary>> = dao.observeLatestTwoPerSite().map { rows ->
        val bySite = rows.mapNotNull { it.toMeasurement() }.groupBy { it.site }
        Site.entries.map { site ->
            // Rows arrive newest first per site.
            val entries = bySite[site].orEmpty()
            SiteSummary(site = site, latest = entries.getOrNull(0), previous = entries.getOrNull(1))
        }
    }

    override fun observeHistory(site: Site): Flow<List<Measurement>> =
        dao.observeSite(site.key).map { rows -> rows.mapNotNull { it.toMeasurement() } }

    override fun observeAll(): Flow<List<Measurement>> =
        dao.observeAll().map { rows -> rows.mapNotNull { it.toMeasurement() } }

    override fun observeDay(date: LocalDate): Flow<Map<Site, Measurement>> =
        dao.observeDay(date.toEpochDay()).map { rows -> rows.mapNotNull { it.toMeasurement() }.associateBy { it.site } }

    override suspend fun lastBefore(date: LocalDate): Map<Site, Measurement> =
        dao.lastBefore(date.toEpochDay()).mapNotNull { it.toMeasurement() }.associateBy { it.site }

    override suspend fun save(date: LocalDate, valuesSi: Map<Site, Double>): SaveResult {
        val invalid = valuesSi.filter { (site, value) -> !site.isValid(value) }.keys
        if (invalid.isNotEmpty()) return SaveResult.Invalid(invalid)
        val now = clock.millis()
        dao.insertAll(
            rows = valuesSi.map { (site, value) -> NewValue(site.key, value) },
            epochDay = date.toEpochDay(),
            now = now,
            newId = { Uuid7.next(now) },
        )
        return SaveResult.Ok
    }

    override suspend fun updateValue(id: String, valueSi: Double): SaveResult {
        val site = dao.get(id)?.let { Site.fromKey(it.site) } ?: return SaveResult.Invalid(emptySet())
        if (!site.isValid(valueSi)) return SaveResult.Invalid(setOf(site))
        dao.updateValue(id, valueSi, clock.millis())
        return SaveResult.Ok
    }

    override suspend fun delete(id: String) = dao.delete(id)
}
