package me.chinmaysingh.pewceps.feature.meds.domain

/** Units offered in the unit picker, in this order. Custom units are saved separately. */
val BuiltInUnits: List<String> = listOf("tablet", "capsule", "scoop", "drop", "mL", "g", "mg", "mcg", "IU")

private val MicrogramsPer = mapOf("mcg" to 1.0, "mg" to 1_000.0, "g" to 1_000_000.0)

/**
 * [amount] in micrograms, or null when the unit has no mass (capsule, scoop) or is IU without the ingredient's
 * factor. [iuMcg] is micrograms per IU for that ingredient (vitamin D3: 0.025).
 */
fun toMicrograms(amount: Double, unit: String, iuMcg: Double?): Double? = when {
    unit == "IU" -> iuMcg?.let { amount * it }
    else -> MicrogramsPer[unit]?.let { amount * it }
}

/** An ingredient amount: per serving in an item's contents, or actually taken in a log. */
data class ContentAmount(val ingredientId: String, val amount: Double, val unit: String)

/**
 * What a dose delivered: each ingredient scaled by taken ÷ serving. No [takenAmount], or no serving size, counts as
 * one serving. Half a scoop of a 200 mg caffeine pre-workout gives 100 mg.
 */
fun ingredientsTaken(contents: List<ContentAmount>, servingAmount: Double, takenAmount: Double?): List<ContentAmount> {
    if (takenAmount == null || servingAmount <= 0.0) return contents
    val factor = takenAmount / servingAmount
    return contents.map { it.copy(amount = it.amount * factor) }
}
