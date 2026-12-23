package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One row per site that a complete measurements check-in needs. No rows means the default (weight only). */
@Entity(tableName = "checkin_site")
data class CheckInSiteEntity(@PrimaryKey val site: String)
