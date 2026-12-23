package me.chinmaysingh.pewceps.feature.body.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(
    tableName = "measurement",
    // Not unique: a site can be logged several times a day. The newest by created_at is that day's value.
    indices = [Index(value = ["site", "date"])],
)
data class MeasurementEntity(
    @PrimaryKey val id: String,
    val site: String,
    /** Epoch day. */
    val date: Long,
    val value: Double,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

internal fun MeasurementEntity.toMeasurement(): Measurement? = Site.fromKey(site)?.let { known ->
    Measurement(id = id, site = known, date = LocalDate.ofEpochDay(date), valueSi = value, createdAt = createdAt)
}
