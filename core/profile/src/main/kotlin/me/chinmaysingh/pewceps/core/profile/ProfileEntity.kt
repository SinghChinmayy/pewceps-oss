package me.chinmaysingh.pewceps.core.profile

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import java.time.LocalDate

@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val sex: String?,
    @ColumnInfo(name = "birth_date") val birthDate: Long?,
    @ColumnInfo(name = "height_cm") val heightCm: Double?,
    @ColumnInfo(name = "weight_unit") val weightUnit: String,
    @ColumnInfo(name = "length_unit") val lengthUnit: String,
)

internal const val PROFILE_ID = "me"

internal fun ProfileEntity.toProfile() = Profile(
    sex = sex?.let { runCatching { Sex.valueOf(it) }.getOrNull() },
    birthDate = birthDate?.let(LocalDate::ofEpochDay),
    heightCm = heightCm,
    weightUnit = runCatching { WeightUnit.valueOf(weightUnit) }.getOrDefault(WeightUnit.KG),
    lengthUnit = runCatching { LengthUnit.valueOf(lengthUnit) }.getOrDefault(LengthUnit.CM),
)

internal fun Profile.toEntity() = ProfileEntity(
    id = PROFILE_ID,
    sex = sex?.name,
    birthDate = birthDate?.toEpochDay(),
    heightCm = heightCm,
    weightUnit = weightUnit.name,
    lengthUnit = lengthUnit.name,
)
