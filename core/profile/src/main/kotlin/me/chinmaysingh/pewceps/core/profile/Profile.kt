package me.chinmaysingh.pewceps.core.profile

import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import java.time.LocalDate

enum class Sex { MALE, FEMALE }

/** Who Chinmay is and how he wants numbers shown. Height is stored in cm, whatever the unit setting. */
data class Profile(
    val sex: Sex? = null,
    val birthDate: LocalDate? = null,
    val heightCm: Double? = null,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val lengthUnit: LengthUnit = LengthUnit.CM,
)
