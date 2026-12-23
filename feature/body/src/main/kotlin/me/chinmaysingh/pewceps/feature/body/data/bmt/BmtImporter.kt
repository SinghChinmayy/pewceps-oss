package me.chinmaysingh.pewceps.feature.body.data.bmt

import kotlinx.coroutines.flow.first
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.SaveResult
import me.chinmaysingh.pewceps.feature.body.data.Site
import java.time.LocalDate
import javax.inject.Inject

/**
 * Inspects parsed BMT data against existing measurements and writes imported values via
 * [MeasurementRepository] and [ProfileRepository] without altering existing app logic.
 */
class BmtImporter @Inject constructor(
    private val measurements: MeasurementRepository,
    private val profiles: ProfileRepository,
) {
    suspend fun inspect(export: BmtExport): BmtImportPlan {
        val existing = mutableMapOf<Pair<Site, LocalDate>, MutableList<Measurement>>()
        val sitesInExport = export.entries.mapTo(mutableSetOf()) { it.site }
        for (site in sitesInExport) {
            val history = measurements.observeHistory(site).first()
            for (row in history) {
                existing.getOrPut(row.site to row.date) { mutableListOf() } += row
            }
        }

        val profile = profiles.profile.first()
        val fillSex = export.profileSex?.takeIf { profile.sex == null }
        val fillHeightCm = export.profileHeightCm?.takeIf { profile.heightCm == null }

        return BmtImportPlan(
            export = export,
            existing = existing,
            fillSex = fillSex,
            fillHeightCm = fillHeightCm,
        )
    }

    suspend fun import(
        plan: BmtImportPlan,
        overwriteExisting: Boolean,
        fillMissingProfile: Boolean,
    ): BmtImportResult {
        var skippedExisting = 0
        var importedCount = 0
        val toInsert = mutableListOf<BmtEntry>()
        for (entry in plan.export.entries) {
            val sameDay = plan.existing[entry.site to entry.date].orEmpty()
            when {
                // Re-importing the same file must not add a second copy of a value.
                sameDay.any { it.valueSi == entry.valueSi } -> skippedExisting++
                sameDay.isEmpty() -> toInsert += entry
                !overwriteExisting -> skippedExisting++
                // Same-day entries are kept, so overwrite edits the newest one instead of adding another.
                else -> {
                    val newest = sameDay.maxBy { it.createdAt }
                    if (measurements.updateValue(newest.id, entry.valueSi) == SaveResult.Ok) importedCount++
                }
            }
        }

        val byDate = toInsert.groupBy { it.date }.toSortedMap()
        for ((date, dayEntries) in byDate) {
            val valuesSi = dayEntries.associate { it.site to it.valueSi }
            if (measurements.save(date, valuesSi) == SaveResult.Ok) {
                importedCount += valuesSi.size
            }
        }

        var updatedSex: Sex? = null
        var updatedHeightCm: Double? = null
        if (fillMissingProfile && plan.hasProfileUpdates) {
            profiles.update { current ->
                val sexToApply = plan.fillSex.takeIf { current.sex == null }
                val heightToApply = plan.fillHeightCm.takeIf { current.heightCm == null }
                updatedSex = sexToApply
                updatedHeightCm = heightToApply
                current.copy(
                    sex = current.sex ?: sexToApply,
                    heightCm = current.heightCm ?: heightToApply,
                )
            }
        }

        return BmtImportResult(
            importedCount = importedCount,
            skippedExistingCount = skippedExisting,
            unmappedRowCount = plan.export.unmappedRowCount,
            invalidRowCount = plan.export.invalidRowCount,
            updatedSex = updatedSex,
            updatedHeightCm = updatedHeightCm,
        )
    }
}
