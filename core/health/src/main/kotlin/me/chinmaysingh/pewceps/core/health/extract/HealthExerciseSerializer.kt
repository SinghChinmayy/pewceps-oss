package me.chinmaysingh.pewceps.core.health.extract

import androidx.health.connect.client.records.ExerciseCompletionGoal
import androidx.health.connect.client.records.ExerciseLap
import androidx.health.connect.client.records.ExercisePerformanceTarget
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.PlannedExerciseBlock
import androidx.health.connect.client.records.PlannedExerciseSessionRecord
import androidx.health.connect.client.records.PlannedExerciseStep
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.Duration

internal fun serializeExerciseSessionFields(record: ExerciseSessionRecord): JsonObject = buildJsonObject {
    put("exerciseType", JsonPrimitive(record.exerciseType))
    put("exerciseTypeLabel", JsonPrimitive(HealthEnumLabels.exerciseType(record.exerciseType)))
    putOpt("title", record.title)
    putOpt("notes", record.notes)
    putOpt("plannedExerciseSessionId", record.plannedExerciseSessionId)
    put("durationMillis", JsonPrimitive(Duration.between(record.startTime, record.endTime).toMillis()))
    put("segments", record.segments.toJsonArray(::serializeSegment))
    put("laps", record.laps.toJsonArray(::serializeLap))

    when (val route = record.exerciseRouteResult) {
        is ExerciseRouteResult.Data -> {
            val locs = route.exerciseRoute.route
            put("exerciseRouteStatus", JsonPrimitive("data"))
            put("routePointCount", JsonPrimitive(locs.size))
            put("routeTruncated", JsonPrimitive(locs.size > 2_000))
            put(
                "exerciseRouteLocations",
                locs.toBoundedJsonArray(2_000) { loc ->
                    buildJsonObject {
                        put("timeMillis", JsonPrimitive(loc.time.toEpochMilli()))
                        put("latitude", JsonPrimitive(loc.latitude))
                        put("longitude", JsonPrimitive(loc.longitude))
                        putOpt("horizontalAccuracyMeters", loc.horizontalAccuracy?.inMeters)
                        putOpt("verticalAccuracyMeters", loc.verticalAccuracy?.inMeters)
                        putOpt("altitudeMeters", loc.altitude?.inMeters)
                    }
                },
            )
        }
        is ExerciseRouteResult.ConsentRequired -> {
            put("exerciseRouteStatus", JsonPrimitive("consent_required"))
            put("exerciseRouteLocations", JsonArray(emptyList()))
        }
        is ExerciseRouteResult.NoData -> {
            put("exerciseRouteStatus", JsonPrimitive("no_data"))
            put("exerciseRouteLocations", JsonArray(emptyList()))
        }
        else -> {
            put("exerciseRouteStatus", JsonPrimitive("unknown"))
            put("exerciseRouteLocations", JsonArray(emptyList()))
        }
    }
}

internal fun serializePlannedExerciseFields(record: PlannedExerciseSessionRecord): JsonObject = buildJsonObject {
    put("exerciseType", JsonPrimitive(record.exerciseType))
    put("exerciseTypeLabel", JsonPrimitive(HealthEnumLabels.exerciseType(record.exerciseType)))
    putOpt("title", record.title)
    putOpt("notes", record.notes)
    putOpt("completedExerciseSessionId", record.completedExerciseSessionId)
    put("hasExplicitTime", JsonPrimitive(record.hasExplicitTime))
    put("blocks", record.blocks.toJsonArray(::serializePlannedBlock))
}

private fun serializeSegment(seg: ExerciseSegment): JsonObject = buildJsonObject {
    put("startTimeMillis", JsonPrimitive(seg.startTime.toEpochMilli()))
    put("endTimeMillis", JsonPrimitive(seg.endTime.toEpochMilli()))
    put("segmentType", JsonPrimitive(seg.segmentType))
    put("segmentTypeLabel", JsonPrimitive(HealthEnumLabels.exerciseSegmentType(seg.segmentType)))
    put("repetitions", JsonPrimitive(seg.repetitions))
}

private fun serializeLap(lap: ExerciseLap): JsonObject = buildJsonObject {
    put("startTimeMillis", JsonPrimitive(lap.startTime.toEpochMilli()))
    put("endTimeMillis", JsonPrimitive(lap.endTime.toEpochMilli()))
    putOpt("lengthMeters", lap.length?.inMeters)
}

private fun serializePlannedBlock(block: PlannedExerciseBlock): JsonObject = buildJsonObject {
    put("repetitions", JsonPrimitive(block.repetitions))
    putOpt("description", block.description)
    put("steps", block.steps.toJsonArray(::serializePlannedStep))
}

private fun serializePlannedStep(step: PlannedExerciseStep): JsonObject = buildJsonObject {
    put("exerciseType", JsonPrimitive(step.exerciseType))
    put("exerciseTypeLabel", JsonPrimitive(HealthEnumLabels.exerciseType(step.exerciseType)))
    put("exercisePhase", JsonPrimitive(step.exercisePhase))
    put("exercisePhaseLabel", JsonPrimitive(HealthEnumLabels.plannedExercisePhase(step.exercisePhase)))
    putOpt("description", step.description)
    put("completionGoal", serializeGoal(step.completionGoal))
    put("performanceTargets", step.performanceTargets.toJsonArray(::serializeTarget))
}

private fun serializeGoal(goal: ExerciseCompletionGoal): JsonObject = buildJsonObject {
    when (goal) {
        is ExerciseCompletionGoal.DistanceGoal -> {
            put("type", JsonPrimitive("distance"))
            put("distanceMeters", JsonPrimitive(goal.distance.inMeters))
        }
        is ExerciseCompletionGoal.DurationGoal -> {
            put("type", JsonPrimitive("duration"))
            put("durationMillis", JsonPrimitive(goal.duration.toMillis()))
        }
        is ExerciseCompletionGoal.DistanceAndDurationGoal -> {
            put("type", JsonPrimitive("distance_and_duration"))
            put("distanceMeters", JsonPrimitive(goal.distance.inMeters))
            put("durationMillis", JsonPrimitive(goal.duration.toMillis()))
        }
        is ExerciseCompletionGoal.StepsGoal -> {
            put("type", JsonPrimitive("steps"))
            put("steps", JsonPrimitive(goal.steps))
        }
        is ExerciseCompletionGoal.RepetitionsGoal -> {
            put("type", JsonPrimitive("repetitions"))
            put("repetitions", JsonPrimitive(goal.repetitions))
        }
        is ExerciseCompletionGoal.ActiveCaloriesBurnedGoal -> {
            put("type", JsonPrimitive("active_calories"))
            put("activeCaloriesKcal", JsonPrimitive(goal.activeCalories.inKilocalories))
        }
        is ExerciseCompletionGoal.TotalCaloriesBurnedGoal -> {
            put("type", JsonPrimitive("total_calories"))
            put("totalCaloriesKcal", JsonPrimitive(goal.totalCalories.inKilocalories))
        }
        is ExerciseCompletionGoal.ManualCompletion -> {
            put("type", JsonPrimitive("manual"))
        }
        else -> {
            put("type", JsonPrimitive("unknown"))
        }
    }
}

private fun serializeTarget(target: ExercisePerformanceTarget): JsonObject = buildJsonObject {
    when (target) {
        is ExercisePerformanceTarget.HeartRateTarget -> {
            put("type", JsonPrimitive("heart_rate"))
            put("minBpm", JsonPrimitive(target.minHeartRate))
            put("maxBpm", JsonPrimitive(target.maxHeartRate))
        }
        is ExercisePerformanceTarget.PowerTarget -> {
            put("type", JsonPrimitive("power"))
            put("minWatts", JsonPrimitive(target.minPower.inWatts))
            put("maxWatts", JsonPrimitive(target.maxPower.inWatts))
        }
        is ExercisePerformanceTarget.SpeedTarget -> {
            put("type", JsonPrimitive("speed"))
            put("minMetersPerSecond", JsonPrimitive(target.minSpeed.inMetersPerSecond))
            put("maxMetersPerSecond", JsonPrimitive(target.maxSpeed.inMetersPerSecond))
        }
        is ExercisePerformanceTarget.CadenceTarget -> {
            put("type", JsonPrimitive("cadence"))
            put("minCadence", JsonPrimitive(target.minCadence))
            put("maxCadence", JsonPrimitive(target.maxCadence))
        }
        is ExercisePerformanceTarget.WeightTarget -> {
            put("type", JsonPrimitive("weight"))
            put("massKg", JsonPrimitive(target.mass.inKilograms))
        }
        is ExercisePerformanceTarget.RateOfPerceivedExertionTarget -> {
            put("type", JsonPrimitive("rpe"))
            put("rpe", JsonPrimitive(target.rpe))
        }
        is ExercisePerformanceTarget.AmrapTarget -> {
            put("type", JsonPrimitive("amrap"))
        }
        else -> {
            put("type", JsonPrimitive("unknown"))
        }
    }
}
