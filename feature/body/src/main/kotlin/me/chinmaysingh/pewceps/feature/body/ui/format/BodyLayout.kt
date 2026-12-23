package me.chinmaysingh.pewceps.feature.body.ui.format

import me.chinmaysingh.pewceps.feature.body.data.Site

/** The four groups of sites, in display order. */
enum class SiteGroup(val key: String, val title: String, val spokenName: String) {
    WEIGHT_AND_BODY_FAT("weight_body_fat", "Weight and body fat", "weight and body fat"),
    TORSO("torso", "Torso", "torso"),
    ARMS("arms", "Arms", "arms"),
    LEGS("legs", "Legs", "legs"),
}

/** One row on the overview and the log sheet: a single site, or a left/right pair. */
data class BodyRow(
    val key: String,
    val name: String,
    val group: SiteGroup,
    val sites: List<Site>,
) {
    val isPair: Boolean get() = sites.size == 2
}

val Site.group: SiteGroup
    get() = when (this) {
        Site.WEIGHT, Site.BODY_FAT -> SiteGroup.WEIGHT_AND_BODY_FAT
        Site.NECK, Site.SHOULDER, Site.CHEST, Site.WAIST, Site.HIP -> SiteGroup.TORSO
        Site.BICEPS_LEFT, Site.BICEPS_RIGHT, Site.FOREARM_LEFT, Site.FOREARM_RIGHT -> SiteGroup.ARMS
        Site.THIGH_LEFT, Site.THIGH_RIGHT, Site.CALF_LEFT, Site.CALF_RIGHT -> SiteGroup.LEGS
    }

/** "Left" or "Right" for a pair site, null for a single site. */
val Site.sideName: String?
    get() = when (this) {
        Site.BICEPS_LEFT, Site.FOREARM_LEFT, Site.THIGH_LEFT, Site.CALF_LEFT -> "Left"
        Site.BICEPS_RIGHT, Site.FOREARM_RIGHT, Site.THIGH_RIGHT, Site.CALF_RIGHT -> "Right"
        else -> null
    }

/** "Weight", "Body fat", ..., and for a pair site the pair name ("Biceps"). */
val Site.rowName: String
    get() = when (this) {
        Site.WEIGHT -> "Weight"
        Site.BODY_FAT -> "Body fat"
        Site.NECK -> "Neck"
        Site.SHOULDER -> "Shoulder"
        Site.CHEST -> "Chest"
        Site.WAIST -> "Waist"
        Site.HIP -> "Hip"
        Site.BICEPS_LEFT, Site.BICEPS_RIGHT -> "Biceps"
        Site.FOREARM_LEFT, Site.FOREARM_RIGHT -> "Forearm"
        Site.THIGH_LEFT, Site.THIGH_RIGHT -> "Thigh"
        Site.CALF_LEFT, Site.CALF_RIGHT -> "Calf"
    }

/** Lower-case name used in sentences: "weight", "left biceps". */
val Site.sentenceName: String
    get() = if (sideName != null) "${sideName!!.lowercase()} ${rowName.lowercase()}" else rowName.lowercase()

/** "Left biceps" / "Weight": sentence case, for row labels in the edit sheet. */
val Site.fullName: String
    get() = sentenceName.replaceFirstChar { it.uppercase() }

/** The 11 rows in display order (15 sites; four of the rows are pairs). */
val bodyRows: List<BodyRow> = buildList {
    val used = mutableSetOf<Site>()
    for (site in Site.entries) {
        if (site in used) continue
        val sites = if (site.sideName == "Left") {
            listOf(site, Site.entries[site.ordinal + 1])
        } else {
            listOf(site)
        }
        used += sites
        val key = if (sites.size == 2) site.key.substringBefore('_') else site.key
        add(BodyRow(key = key, name = site.rowName, group = site.group, sites = sites))
    }
}

val bodyRowsByGroup: Map<SiteGroup, List<BodyRow>> = bodyRows.groupBy { it.group }
