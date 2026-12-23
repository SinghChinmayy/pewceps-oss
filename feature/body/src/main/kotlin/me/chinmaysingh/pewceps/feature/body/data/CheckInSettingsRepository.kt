package me.chinmaysingh.pewceps.feature.body.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

interface CheckInSettingsRepository {
    /** The sites a complete measurements check-in needs. Never empty: the default is weight only. */
    fun observeRequiredSites(): Flow<Set<Site>>

    /** An empty [sites] is rejected with [SaveResult.Invalid] and nothing is written. */
    suspend fun setRequiredSites(sites: Set<Site>): SaveResult
}

val DefaultCheckInSites: Set<Site> = setOf(Site.WEIGHT)

class RoomCheckInSettingsRepository @Inject constructor(
    private val dao: CheckInSettingsDao,
) : CheckInSettingsRepository {
    override fun observeRequiredSites(): Flow<Set<Site>> = dao.observeAll().map { rows ->
        rows.mapNotNull { Site.fromKey(it.site) }.toSet().ifEmpty { DefaultCheckInSites }
    }

    override suspend fun setRequiredSites(sites: Set<Site>): SaveResult {
        if (sites.isEmpty()) return SaveResult.Invalid(emptySet())
        dao.replaceAll(sites.map { CheckInSiteEntity(it.key) })
        return SaveResult.Ok
    }
}
