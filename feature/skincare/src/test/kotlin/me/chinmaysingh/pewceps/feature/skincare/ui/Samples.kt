package me.chinmaysingh.pewceps.feature.skincare.ui

import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.Category
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Product
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY

val EveryDay: Set<DayOfWeek> = DayOfWeek.entries.toSet()
val Both = setOf(Period.MORNING, Period.EVENING)

// Added out of order on purpose: the routine must sort by step.
val Moisturizer = Product("m", "Moisturizer", Category.MOISTURIZER, Both, EveryDay, Today.minusDays(30))
val FaceWash = Product("w", "Gentle face wash", Category.CLEANSER, Both, EveryDay, Today.minusDays(30))
val Retinol = Product("r", "Retinol cream", Category.TREATMENT, setOf(Period.EVENING), setOf(MONDAY, WEDNESDAY, FRIDAY), Today.minusDays(30))
val Sunscreen = Product("s", "SPF 50", Category.SUNSCREEN, setOf(Period.MORNING), EveryDay, Today.minusDays(30))
val EyeCream = Product("e", "Eye cream", Category.EYE_CARE, setOf(Period.EVENING), EveryDay, Today.minusDays(30))

val SampleProducts = listOf(Moisturizer, Retinol, FaceWash, Sunscreen, EyeCream)
