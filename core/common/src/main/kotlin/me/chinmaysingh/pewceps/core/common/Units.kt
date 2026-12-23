package me.chinmaysingh.pewceps.core.common

/** Exact definitions. Storage is always SI (kg, cm); convert only on input and display. */
const val KG_PER_LB = 0.45359237
const val CM_PER_IN = 2.54

enum class WeightUnit { KG, LB }

enum class LengthUnit { CM, IN }

fun WeightUnit.fromKg(kg: Double): Double = when (this) {
    WeightUnit.KG -> kg
    WeightUnit.LB -> kg / KG_PER_LB
}

fun WeightUnit.toKg(value: Double): Double = when (this) {
    WeightUnit.KG -> value
    WeightUnit.LB -> value * KG_PER_LB
}

fun LengthUnit.fromCm(cm: Double): Double = when (this) {
    LengthUnit.CM -> cm
    LengthUnit.IN -> cm / CM_PER_IN
}

fun LengthUnit.toCm(value: Double): Double = when (this) {
    LengthUnit.CM -> value
    LengthUnit.IN -> value * CM_PER_IN
}
