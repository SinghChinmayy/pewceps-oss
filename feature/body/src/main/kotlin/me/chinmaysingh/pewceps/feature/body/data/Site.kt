package me.chinmaysingh.pewceps.feature.body.data

enum class SiteKind { MASS, PERCENT, LENGTH }

/**
 * A place on the body that gets measured. [key] is the stable storage string, never the ordinal.
 * [range] is the valid span in SI (kg, percent, cm). Declaration order is display order.
 */
enum class Site(val key: String, val kind: SiteKind, val range: ClosedFloatingPointRange<Double>) {
    WEIGHT("weight", SiteKind.MASS, 20.0..400.0),
    BODY_FAT("body_fat", SiteKind.PERCENT, 2.0..70.0),
    NECK("neck", SiteKind.LENGTH, 10.0..250.0),
    SHOULDER("shoulder", SiteKind.LENGTH, 10.0..250.0),
    CHEST("chest", SiteKind.LENGTH, 10.0..250.0),
    WAIST("waist", SiteKind.LENGTH, 10.0..250.0),
    HIP("hip", SiteKind.LENGTH, 10.0..250.0),
    BICEPS_LEFT("biceps_left", SiteKind.LENGTH, 10.0..250.0),
    BICEPS_RIGHT("biceps_right", SiteKind.LENGTH, 10.0..250.0),
    FOREARM_LEFT("forearm_left", SiteKind.LENGTH, 10.0..250.0),
    FOREARM_RIGHT("forearm_right", SiteKind.LENGTH, 10.0..250.0),
    THIGH_LEFT("thigh_left", SiteKind.LENGTH, 10.0..250.0),
    THIGH_RIGHT("thigh_right", SiteKind.LENGTH, 10.0..250.0),
    CALF_LEFT("calf_left", SiteKind.LENGTH, 10.0..250.0),
    CALF_RIGHT("calf_right", SiteKind.LENGTH, 10.0..250.0),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun fromKey(key: String): Site? = byKey[key]
    }
}

fun Site.isValid(valueSi: Double): Boolean = valueSi in range
