package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import me.chinmaysingh.pewceps.feature.workouts.data.Equipment
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseDraft
import me.chinmaysingh.pewceps.feature.workouts.data.ExerciseSummary
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import java.util.Locale
import javax.inject.Inject

/**
 * Matches FitNotes exercises against Pewceps' existing library ([ExerciseSummary]) using normalized
 * names, aliases, common FitNotes synonyms/typo fixes, and token-set comparison, falling back to a
 * custom [ExerciseDraft] when no match exists.
 */
class FitNotesExerciseMatcher @Inject constructor() {
    fun matchAll(
        sourceExercises: List<FitNotesExercise>,
        library: List<ExerciseSummary>,
    ): List<FitNotesExerciseMapping> {
        val byExactLower = LinkedHashMap<String, ExerciseSummary>()
        val byNorm = LinkedHashMap<String, ExerciseSummary>()
        val byTokens = LinkedHashMap<Set<String>, ExerciseSummary>()

        for (ex in library) {
            byExactLower.putIfAbsent(ex.name.trim().lowercase(Locale.ROOT), ex)
            val n = normalize(ex.name)
            byNorm.putIfAbsent(n, ex)
            byTokens.putIfAbsent(n.split(' ').filter { it.isNotEmpty() }.toSet(), ex)
            for (alias in ex.aliases) {
                val an = normalize(alias)
                byNorm.putIfAbsent(an, ex)
                byTokens.putIfAbsent(an.split(' ').filter { it.isNotEmpty() }.toSet(), ex)
            }
        }

        return sourceExercises.map { source ->
            val matched = findMatch(source.name, byExactLower, byNorm, byTokens)
            if (matched != null) {
                FitNotesExerciseMapping(
                    source = source,
                    target = ExerciseMappingTarget.Existing(
                        exerciseId = matched.id,
                        exerciseName = matched.name,
                        logType = matched.logType,
                    ),
                    autoMatched = true,
                )
            } else {
                FitNotesExerciseMapping(
                    source = source,
                    target = ExerciseMappingTarget.CreateCustom(buildCustomDraft(source)),
                    autoMatched = false,
                )
            }
        }
    }

    private fun findMatch(
        sourceName: String,
        byExactLower: Map<String, ExerciseSummary>,
        byNorm: Map<String, ExerciseSummary>,
        byTokens: Map<Set<String>, ExerciseSummary>,
    ): ExerciseSummary? {
        val lower = sourceName.trim().lowercase(Locale.ROOT)
        byExactLower[lower]?.let { return it }

        SYNONYM_TARGETS[lower]?.let { targetName ->
            byExactLower[targetName.lowercase(Locale.ROOT)]?.let { return it }
            byNorm[normalize(targetName)]?.let { return it }
        }

        val normalized = normalize(sourceName)
        byNorm[normalized]?.let { return it }

        val variants = listOf(
            normalized.removePrefix("flat ").trim(),
            normalized.removeSuffix(" machine").trim(),
            normalized.replace(Regex("""^(seated|standing|lying)\s+(.*)\s+machine$"""), "$1 $2").trim(),
        )
        for (variant in variants) {
            if (variant.isNotEmpty()) {
                byNorm[variant]?.let { return it }
            }
        }

        val tokens = normalized.split(' ').filter { it.isNotEmpty() }.toSet()
        if (tokens.isNotEmpty()) {
            byTokens[tokens]?.let { return it }
        }
        return null
    }

    private fun buildCustomDraft(source: FitNotesExercise): ExerciseDraft = ExerciseDraft(
        name = source.name.trim(),
        equipment = inferEquipment(source),
        primaryMuscle = inferPrimaryMuscle(source.categoryName),
        logType = source.inferredLogType,
    )

    private fun inferEquipment(source: FitNotesExercise): List<Equipment> {
        val lower = source.name.lowercase(Locale.ROOT)
        return when {
            source.inferredLogType == LogType.DISTANCE_DURATION -> listOf(Equipment.CARDIO_MACHINE)
            "dumbbell" in lower || "dumbell" in lower || "dumbel" in lower || " db " in " $lower " -> listOf(Equipment.DUMBBELL)
            "ez bar" in lower || "ez-bar" in lower -> listOf(Equipment.EZ_BAR)
            "barbell" in lower || " bb " in " $lower " -> listOf(Equipment.BARBELL)
            "kettlebell" in lower -> listOf(Equipment.KETTLEBELL)
            "cable" in lower -> listOf(Equipment.CABLE)
            "machine" in lower || "pec dec" in lower -> listOf(Equipment.MACHINE)
            "band" in lower -> listOf(Equipment.BAND)
            "pull-up" in lower || "pullup" in lower || "pull up" in lower -> listOf(Equipment.PULL_UP_BAR)
            source.inferredLogType == LogType.BODYWEIGHT_REPS -> listOf(Equipment.BODYWEIGHT)
            else -> listOf(Equipment.OTHER)
        }
    }

    private fun inferPrimaryMuscle(categoryName: String): Muscle? = when (categoryName.trim().lowercase(Locale.ROOT)) {
        "chest" -> Muscle.CHEST
        "shoulders" -> Muscle.SHOULDERS
        "back" -> Muscle.UPPER_BACK
        "biceps" -> Muscle.BICEPS
        "triceps" -> Muscle.TRICEPS
        "forearms" -> Muscle.FOREARMS
        "arms" -> Muscle.BICEPS
        "legs" -> Muscle.QUADS
        "abs", "core" -> Muscle.ABS
        else -> null
    }

    internal companion object {
        private val REPLACEMENTS = listOf(
            "dumbell" to "dumbbell",
            "dumbel" to "dumbbell",
            "squarts" to "squat",
            "squats" to "squat",
            "pullups" to "pull up",
            "pullup" to "pull up",
            "pushups" to "push up",
            "pushup" to "push up",
            "pressdown" to "pushdown",
            "pectorial" to "pectoral",
            "triceps" to "tricep",
            "biceps" to "bicep",
            "1 arm" to "one arm",
            "single arm" to "one arm",
            "ez bar" to "ez-bar",
            "curls" to "curl",
            "extensions" to "extension",
            "kickbacks" to "kickback",
            "raises" to "raise",
            "flyes" to "fly",
            "flies" to "fly",
        )

        private val SYNONYM_TARGETS = mapOf(
            "incline dumbbell bench press" to "Incline Dumbbell Press",
            "pec dec" to "Pec Deck",
            "deadlift" to "Barbell Deadlift",
            "reverse pec deck" to "Machine Reverse Fly",
            "barbell rdl" to "Romanian Deadlift",
            "dumbell db rdl" to "Dumbbell Romanian Deadlift",
            "dumbbell rdl" to "Dumbbell Romanian Deadlift",
            "assisted pullups" to "Assisted Pull Ups",
            "straight-arm cable pushdown" to "Straight-Arm Pulldown",
            "alternating dumbel curls" to "Dumbbell Alternate Bicep Curl",
            "dumbell walking lunges" to "Walking Lunge",
            "overhead press" to "Barbell Overhead Press",
            "diamond pushups" to "Diamond Push Ups",
            "stiff-legged deadlift" to "Stiff-Legged Barbell Deadlift",
            "abductors" to "Machine Hip Abduction",
            "dumbbell curl" to "Dumbbell Bicep Curl",
            "running (treadmill)" to "Treadmill Running",
            "cable tricep pressdown" to "Cable Tricep Pushdown",
            "preacher curl / bicep curl machine" to "Machine Preacher Curl",
            "t bar row (chest supported)" to "Lying T-Bar Row",
        )

        fun normalize(name: String): String {
            var s = name.lowercase(Locale.ROOT).trim()
            s = s.replace(Regex("""\bpec dec\b"""), "pec deck")
            s = s.replace(Regex("""\bdb\b"""), "dumbbell")
            s = s.replace(Regex("""\bbb\b"""), "barbell")
            for ((from, to) in REPLACEMENTS) {
                s = s.replace(from, to)
            }
            s = s.replace(Regex("""[^a-z0-9]+"""), " ")
            return s.trim().replace(Regex("""\s+"""), " ")
        }
    }
}
