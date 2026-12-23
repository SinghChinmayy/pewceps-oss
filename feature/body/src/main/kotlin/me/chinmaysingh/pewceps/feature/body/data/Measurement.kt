package me.chinmaysingh.pewceps.feature.body.data

import java.time.LocalDate

/** One value for one site on one day, in SI (kg, percent, cm). A day can hold several entries of a site. */
data class Measurement(
    val id: String,
    val site: Site,
    val date: LocalDate,
    val valueSi: Double,
    /** Epoch millis when the entry was saved. Of two entries on one day, the larger is the newer. */
    val createdAt: Long = 0L,
)

data class SiteSummary(
    val site: Site,
    val latest: Measurement?,
    val previous: Measurement?,
) {
    /** latest − previous, or null when either is missing. */
    val deltaSi: Double?
        get() = if (latest != null && previous != null) latest.valueSi - previous.valueSi else null
}

sealed interface SaveResult {
    data object Ok : SaveResult

    data class Invalid(val sites: Set<Site>) : SaveResult
}
