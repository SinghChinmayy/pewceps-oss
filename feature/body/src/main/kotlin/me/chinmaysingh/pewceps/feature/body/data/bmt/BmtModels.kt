package me.chinmaysingh.pewceps.feature.body.data.bmt

import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.Site
import java.time.LocalDate

/** One valid measurement row parsed from a BMT CSV export, normalized to SI (kg, percent, cm). */
data class BmtEntry(
    val site: Site,
    val date: LocalDate,
    val valueSi: Double,
)

/** Parsed contents of a Body Measurement Tracker (BMT) CSV export. */
data class BmtExport(
    val fileName: String,
    val entries: List<BmtEntry>,
    val profileSex: Sex? = null,
    val profileHeightCm: Double? = null,
    val unmappedNames: List<String> = emptyList(),
    val unmappedRowCount: Int = 0,
    val invalidRowCount: Int = 0,
) {
    val startDate: LocalDate? get() = entries.minOfOrNull { it.date }
    val endDate: LocalDate? get() = entries.maxOfOrNull { it.date }
    val distinctDates: Int get() = entries.mapTo(mutableSetOf()) { it.date }.size
    val countBySite: Map<Site, Int> get() = entries.groupingBy { it.site }.eachCount()
}

/** Pre-import inspection against existing Pewceps data and profile. */
data class BmtImportPlan(
    val export: BmtExport,
    val existing: Map<Pair<Site, LocalDate>, List<Measurement>>,
    val fillSex: Sex?,
    val fillHeightCm: Double?,
) {
    val existingKeys: Set<Pair<Site, LocalDate>> get() = existing.keys
    val totalCount: Int get() = export.entries.size
    val conflictCount: Int get() = export.entries.count { (it.site to it.date) in existingKeys }
    val newCount: Int get() = totalCount - conflictCount
    val hasProfileUpdates: Boolean get() = fillSex != null || fillHeightCm != null
}

/** Result of writing a [BmtImportPlan] into Pewceps. */
data class BmtImportResult(
    val importedCount: Int,
    val skippedExistingCount: Int,
    val unmappedRowCount: Int,
    val invalidRowCount: Int,
    val updatedSex: Sex?,
    val updatedHeightCm: Double?,
)

sealed class BmtParseException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NotBmtFile(cause: Throwable? = null) :
        BmtParseException("Selected file is not a valid Body Measurement Tracker CSV export.", cause)

    class EmptyExport :
        BmtParseException("No supported measurements were found in this BMT export.")
}
