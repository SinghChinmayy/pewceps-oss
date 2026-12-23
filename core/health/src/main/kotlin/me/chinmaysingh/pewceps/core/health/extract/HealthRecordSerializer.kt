package me.chinmaysingh.pewceps.core.health.extract

import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalBodyTemperatureRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CervicalMucusRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.IntermenstrualBleedingRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.MenstruationFlowRecord
import androidx.health.connect.client.records.MenstruationPeriodRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OvulationTestRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PlannedExerciseSessionRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SexualActivityRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

data class ExtractedSample(
    val recordType: String,
    val recordedAtMillis: Long,
    val endTimeMillis: Long?,
    val value: Double,
    val unit: String,
    val sourceId: String,
    val sourceOrigin: String?,
    val metadataJson: String?,
)

data class ExtractedHealthRecord(
    val id: String,
    val recordType: HealthRecordType,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val startZoneOffsetSeconds: Int?,
    val endZoneOffsetSeconds: Int?,
    val dataOriginPackage: String,
    val recordingMethod: Int,
    val deviceType: Int?,
    val deviceManufacturer: String?,
    val deviceModel: String?,
    val clientRecordId: String?,
    val clientRecordVersion: Long,
    val lastModifiedTimeMillis: Long,
    val primarySummary: String,
    val primaryValue: Double?,
    val primaryUnit: String?,
    val payloadJson: String,
    val samples: List<ExtractedSample>,
)

private const val MAX_INLINE_JSON_SAMPLES = 500

/**
 * Converts any Health Connect [Record] into a lossless [ExtractedHealthRecord] carrying every field,
 * nested sample/stage/lap/segment/route/goal/target, and full [Metadata].
 */
@OptIn(ExperimentalMindfulnessSessionApi::class)
object HealthRecordSerializer {

    private data class Timing(
        val startMillis: Long,
        val endMillis: Long,
        val startOffset: Int?,
        val endOffset: Int?,
    )

    private fun instantTiming(time: Instant, offset: ZoneOffset?): Timing {
        val ms = time.toEpochMilli()
        val off = offset?.totalSeconds
        return Timing(ms, ms, off, off)
    }

    private fun intervalTiming(start: Instant, startOff: ZoneOffset?, end: Instant, endOff: ZoneOffset?): Timing =
        Timing(start.toEpochMilli(), end.toEpochMilli(), startOff?.totalSeconds, endOff?.totalSeconds)

    private fun extractTiming(record: Record): Timing? = when (record) {
        is BasalBodyTemperatureRecord -> instantTiming(record.time, record.zoneOffset)
        is BasalMetabolicRateRecord -> instantTiming(record.time, record.zoneOffset)
        is BloodGlucoseRecord -> instantTiming(record.time, record.zoneOffset)
        is BloodPressureRecord -> instantTiming(record.time, record.zoneOffset)
        is BodyFatRecord -> instantTiming(record.time, record.zoneOffset)
        is BodyTemperatureRecord -> instantTiming(record.time, record.zoneOffset)
        is BodyWaterMassRecord -> instantTiming(record.time, record.zoneOffset)
        is BoneMassRecord -> instantTiming(record.time, record.zoneOffset)
        is CervicalMucusRecord -> instantTiming(record.time, record.zoneOffset)
        is HeartRateVariabilityRmssdRecord -> instantTiming(record.time, record.zoneOffset)
        is HeightRecord -> instantTiming(record.time, record.zoneOffset)
        is IntermenstrualBleedingRecord -> instantTiming(record.time, record.zoneOffset)
        is LeanBodyMassRecord -> instantTiming(record.time, record.zoneOffset)
        is MenstruationFlowRecord -> instantTiming(record.time, record.zoneOffset)
        is OvulationTestRecord -> instantTiming(record.time, record.zoneOffset)
        is OxygenSaturationRecord -> instantTiming(record.time, record.zoneOffset)
        is RespiratoryRateRecord -> instantTiming(record.time, record.zoneOffset)
        is RestingHeartRateRecord -> instantTiming(record.time, record.zoneOffset)
        is SexualActivityRecord -> instantTiming(record.time, record.zoneOffset)
        is Vo2MaxRecord -> instantTiming(record.time, record.zoneOffset)
        is WeightRecord -> instantTiming(record.time, record.zoneOffset)

        is ActiveCaloriesBurnedRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is CyclingPedalingCadenceRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is DistanceRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is ElevationGainedRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is ExerciseSessionRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is FloorsClimbedRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is HeartRateRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is HydrationRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is MenstruationPeriodRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is MindfulnessSessionRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is NutritionRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is PlannedExerciseSessionRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is PowerRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is SkinTemperatureRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is SleepSessionRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is SpeedRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is StepsCadenceRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is StepsRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is TotalCaloriesBurnedRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        is WheelchairPushesRecord -> intervalTiming(record.startTime, record.startZoneOffset, record.endTime, record.endZoneOffset)
        else -> null
    }

    fun extract(record: Record): ExtractedHealthRecord? {
        val type = HealthRecordType.fromRecord(record) ?: return null
        val metadata = record.metadata
        val timing = extractTiming(record) ?: return null
        val startMillis = timing.startMillis
        val endMillis = timing.endMillis
        val startOffset = timing.startOffset
        val endOffset = timing.endOffset

        val resolvedId = metadata.id.ifBlank {
            "${type.key}:$startMillis:$endMillis:${metadata.dataOrigin.packageName}"
        }.take(128)
        val origin = metadata.dataOrigin.packageName

        val details = extractDetails(record, type, resolvedId, origin, startMillis, endMillis)
        val payload = buildJsonObject {
            put("id", JsonPrimitive(resolvedId))
            put("recordType", JsonPrimitive(type.key))
            put("category", JsonPrimitive(type.category.key))
            put("startTimeMillis", JsonPrimitive(startMillis))
            put("endTimeMillis", JsonPrimitive(endMillis))
            putOpt("startZoneOffsetSeconds", startOffset)
            putOpt("endZoneOffsetSeconds", endOffset)
            put("metadata", serializeMetadata(metadata))
            put("fields", details.fields)
        }

        return ExtractedHealthRecord(
            id = resolvedId,
            recordType = type,
            startTimeMillis = startMillis,
            endTimeMillis = endMillis,
            startZoneOffsetSeconds = startOffset,
            endZoneOffsetSeconds = endOffset,
            dataOriginPackage = origin,
            recordingMethod = metadata.recordingMethod,
            deviceType = metadata.device?.type,
            deviceManufacturer = metadata.device?.manufacturer,
            deviceModel = metadata.device?.model,
            clientRecordId = metadata.clientRecordId,
            clientRecordVersion = metadata.clientRecordVersion,
            lastModifiedTimeMillis = metadata.lastModifiedTime.toEpochMilli(),
            primarySummary = details.summary,
            primaryValue = details.primaryValue,
            primaryUnit = details.primaryUnit,
            payloadJson = payload.toString(),
            samples = details.samples,
        )
    }

    private data class RecordDetails(
        val summary: String,
        val primaryValue: Double?,
        val primaryUnit: String?,
        val fields: JsonObject,
        val samples: List<ExtractedSample>,
    )

    private fun extractDetails(
        record: Record,
        type: HealthRecordType,
        id: String,
        origin: String,
        startMillis: Long,
        endMillis: Long,
    ): RecordDetails = when (record) {
        is StepsRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.count.toDouble(),
            unit = "count",
            summary = "${record.count} steps",
            fields = buildJsonObject { put("count", JsonPrimitive(record.count)) },
        )

        is DistanceRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.distance.inMeters,
            unit = "m",
            summary = if (record.distance.inMeters >= 1000) "${formatDecimal(record.distance.inKilometers, 2)} km" else "${record.distance.inMeters.roundToInt()} m",
            fields = buildJsonObject {
                put("distanceMeters", JsonPrimitive(record.distance.inMeters))
                put("distanceKilometers", JsonPrimitive(record.distance.inKilometers))
            },
        )

        is ActiveCaloriesBurnedRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.energy.inKilocalories,
            unit = "kcal",
            summary = "${record.energy.inKilocalories.roundToInt()} kcal",
            fields = buildJsonObject {
                put("energyKilocalories", JsonPrimitive(record.energy.inKilocalories))
                put("energyJoules", JsonPrimitive(record.energy.inJoules))
            },
        )

        is TotalCaloriesBurnedRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.energy.inKilocalories,
            unit = "kcal",
            summary = "${record.energy.inKilocalories.roundToInt()} kcal",
            fields = buildJsonObject {
                put("energyKilocalories", JsonPrimitive(record.energy.inKilocalories))
                put("energyJoules", JsonPrimitive(record.energy.inJoules))
            },
        )

        is ElevationGainedRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.elevation.inMeters,
            unit = "m",
            summary = "${formatDecimal(record.elevation.inMeters, 1)} m",
            fields = buildJsonObject { put("elevationMeters", JsonPrimitive(record.elevation.inMeters)) },
        )

        is FloorsClimbedRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.floors,
            unit = "floors",
            summary = "${formatDecimal(record.floors, 1)} floors",
            fields = buildJsonObject { put("floors", JsonPrimitive(record.floors)) },
        )

        is WheelchairPushesRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.count.toDouble(),
            unit = "count",
            summary = "${record.count} pushes",
            fields = buildJsonObject { put("count", JsonPrimitive(record.count)) },
        )

        is ExerciseSessionRecord -> {
            val fields = serializeExerciseSessionFields(record)
            val label = HealthEnumLabels.exerciseType(record.exerciseType)
                .lowercase().replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
            val duration = formatDurationShort(Duration.between(record.startTime, record.endTime))
            val summary = buildString {
                append(record.title?.takeIf { it.isNotBlank() } ?: label)
                append(" · ")
                append(duration)
                if (record.segments.isNotEmpty()) append(" · ${record.segments.size} segments")
            }
            RecordDetails(
                summary = summary,
                primaryValue = Duration.between(record.startTime, record.endTime).toMinutes().toDouble(),
                primaryUnit = "min",
                fields = fields,
                samples = emptyList(),
            )
        }

        is PlannedExerciseSessionRecord -> {
            val fields = serializePlannedExerciseFields(record)
            val label = HealthEnumLabels.exerciseType(record.exerciseType)
                .lowercase().replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
            val summary = "${record.title?.takeIf { it.isNotBlank() } ?: label} · ${record.blocks.size} blocks"
            RecordDetails(
                summary = summary,
                primaryValue = record.blocks.size.toDouble(),
                primaryUnit = "blocks",
                fields = fields,
                samples = listOf(
                    ExtractedSample(type.key, startMillis, endMillis, record.blocks.size.toDouble(), "blocks", id, origin, fields.toString()),
                ),
            )
        }

        is PowerRecord -> {
            val watts = record.samples.map { it.power.inWatts }
            val fields = buildJsonObject {
                put("sampleCount", JsonPrimitive(record.samples.size))
                put("samplesTruncated", JsonPrimitive(record.samples.size > MAX_INLINE_JSON_SAMPLES))
                putOpt("avgWatts", watts.takeIf { it.isNotEmpty() }?.average())
                putOpt("maxWatts", watts.maxOrNull())
                put(
                    "samples",
                    record.samples.toBoundedJsonArray(MAX_INLINE_JSON_SAMPLES) { s ->
                        buildJsonObject {
                            put("timeMillis", JsonPrimitive(s.time.toEpochMilli()))
                            put("watts", JsonPrimitive(s.power.inWatts))
                        }
                    },
                )
            }
            val avg = watts.takeIf { it.isNotEmpty() }?.average()
            RecordDetails(
                summary = if (avg != null) "${avg.roundToInt()} W avg (${record.samples.size} samples)" else "${record.samples.size} samples",
                primaryValue = avg,
                primaryUnit = "W",
                fields = fields,
                samples = record.samples.map { s ->
                    ExtractedSample(type.key, s.time.toEpochMilli(), null, s.power.inWatts, "W", id, origin, null)
                },
            )
        }

        is SpeedRecord -> {
            val speeds = record.samples.map { it.speed.inMetersPerSecond }
            val fields = buildJsonObject {
                put("sampleCount", JsonPrimitive(record.samples.size))
                put("samplesTruncated", JsonPrimitive(record.samples.size > MAX_INLINE_JSON_SAMPLES))
                putOpt("avgMetersPerSecond", speeds.takeIf { it.isNotEmpty() }?.average())
                putOpt("maxMetersPerSecond", speeds.maxOrNull())
                put(
                    "samples",
                    record.samples.toBoundedJsonArray(MAX_INLINE_JSON_SAMPLES) { s ->
                        buildJsonObject {
                            put("timeMillis", JsonPrimitive(s.time.toEpochMilli()))
                            put("metersPerSecond", JsonPrimitive(s.speed.inMetersPerSecond))
                            put("kilometersPerHour", JsonPrimitive(s.speed.inKilometersPerHour))
                        }
                    },
                )
            }
            val avg = speeds.takeIf { it.isNotEmpty() }?.average()
            RecordDetails(
                summary = if (avg != null) "${formatDecimal(avg * 3.6, 1)} km/h avg (${record.samples.size})" else "${record.samples.size} samples",
                primaryValue = avg,
                primaryUnit = "m/s",
                fields = fields,
                samples = record.samples.map { s ->
                    ExtractedSample(type.key, s.time.toEpochMilli(), null, s.speed.inMetersPerSecond, "m/s", id, origin, null)
                },
            )
        }

        is StepsCadenceRecord -> {
            val rates = record.samples.map { it.rate }
            val fields = buildJsonObject {
                put("sampleCount", JsonPrimitive(record.samples.size))
                put("samplesTruncated", JsonPrimitive(record.samples.size > MAX_INLINE_JSON_SAMPLES))
                putOpt("avgRate", rates.takeIf { it.isNotEmpty() }?.average())
                put(
                    "samples",
                    record.samples.toBoundedJsonArray(MAX_INLINE_JSON_SAMPLES) { s ->
                        buildJsonObject {
                            put("timeMillis", JsonPrimitive(s.time.toEpochMilli()))
                            put("rateStepsPerMin", JsonPrimitive(s.rate))
                        }
                    },
                )
            }
            val avg = rates.takeIf { it.isNotEmpty() }?.average()
            RecordDetails(
                summary = if (avg != null) "${avg.roundToInt()} spm (${record.samples.size} samples)" else "${record.samples.size} samples",
                primaryValue = avg,
                primaryUnit = "spm",
                fields = fields,
                samples = record.samples.map { s ->
                    ExtractedSample(type.key, s.time.toEpochMilli(), null, s.rate, "spm", id, origin, null)
                },
            )
        }

        is CyclingPedalingCadenceRecord -> {
            val rpms = record.samples.map { it.revolutionsPerMinute }
            val fields = buildJsonObject {
                put("sampleCount", JsonPrimitive(record.samples.size))
                put("samplesTruncated", JsonPrimitive(record.samples.size > MAX_INLINE_JSON_SAMPLES))
                putOpt("avgRpm", rpms.takeIf { it.isNotEmpty() }?.average())
                put(
                    "samples",
                    record.samples.toBoundedJsonArray(MAX_INLINE_JSON_SAMPLES) { s ->
                        buildJsonObject {
                            put("timeMillis", JsonPrimitive(s.time.toEpochMilli()))
                            put("revolutionsPerMinute", JsonPrimitive(s.revolutionsPerMinute))
                        }
                    },
                )
            }
            val avg = rpms.takeIf { it.isNotEmpty() }?.average()
            RecordDetails(
                summary = if (avg != null) "${avg.roundToInt()} rpm (${record.samples.size} samples)" else "${record.samples.size} samples",
                primaryValue = avg,
                primaryUnit = "rpm",
                fields = fields,
                samples = record.samples.map { s ->
                    ExtractedSample(type.key, s.time.toEpochMilli(), null, s.revolutionsPerMinute, "rpm", id, origin, null)
                },
            )
        }

        is Vo2MaxRecord -> {
            val methodLabel = HealthEnumLabels.vo2MaxMeasurementMethod(record.measurementMethod)
            val fields = buildJsonObject {
                put("vo2MillilitersPerMinuteKilogram", JsonPrimitive(record.vo2MillilitersPerMinuteKilogram))
                put("measurementMethod", JsonPrimitive(record.measurementMethod))
                put("measurementMethodLabel", JsonPrimitive(methodLabel))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.vo2MillilitersPerMinuteKilogram,
                unit = "mL/kg/min",
                summary = "${formatDecimal(record.vo2MillilitersPerMinuteKilogram, 1)} mL/kg/min",
                fields = fields,
            )
        }

        is HeartRateRecord -> {
            val bpms = record.samples.map { it.beatsPerMinute }
            val fields = buildJsonObject {
                put("sampleCount", JsonPrimitive(record.samples.size))
                put("samplesTruncated", JsonPrimitive(record.samples.size > MAX_INLINE_JSON_SAMPLES))
                putOpt("minBpm", bpms.minOrNull())
                putOpt("maxBpm", bpms.maxOrNull())
                putOpt("avgBpm", bpms.takeIf { it.isNotEmpty() }?.average())
                put(
                    "samples",
                    record.samples.toBoundedJsonArray(MAX_INLINE_JSON_SAMPLES) { s ->
                        buildJsonObject {
                            put("timeMillis", JsonPrimitive(s.time.toEpochMilli()))
                            put("beatsPerMinute", JsonPrimitive(s.beatsPerMinute))
                        }
                    },
                )
            }
            val avg = bpms.takeIf { it.isNotEmpty() }?.average()
            RecordDetails(
                summary = if (avg != null) "${avg.roundToInt()} bpm avg (${record.samples.size})" else "${record.samples.size} samples",
                primaryValue = avg,
                primaryUnit = "bpm",
                fields = fields,
                samples = record.samples.map { s ->
                    ExtractedSample(type.key, s.time.toEpochMilli(), null, s.beatsPerMinute.toDouble(), "bpm", id, origin, null)
                },
            )
        }

        is RestingHeartRateRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.beatsPerMinute.toDouble(),
            unit = "bpm",
            summary = "${record.beatsPerMinute} bpm",
            fields = buildJsonObject { put("beatsPerMinute", JsonPrimitive(record.beatsPerMinute)) },
        )

        is HeartRateVariabilityRmssdRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.heartRateVariabilityMillis,
            unit = "ms",
            summary = "${formatDecimal(record.heartRateVariabilityMillis, 1)} ms",
            fields = buildJsonObject { put("heartRateVariabilityMillis", JsonPrimitive(record.heartRateVariabilityMillis)) },
        )

        is OxygenSaturationRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.percentage.value,
            unit = "%",
            summary = "${formatDecimal(record.percentage.value, 1)}%",
            fields = buildJsonObject { put("percentage", JsonPrimitive(record.percentage.value)) },
        )

        is RespiratoryRateRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.rate,
            unit = "rpm",
            summary = "${formatDecimal(record.rate, 1)} rpm",
            fields = buildJsonObject { put("rateBreathsPerMin", JsonPrimitive(record.rate)) },
        )

        is BloodPressureRecord -> {
            val fields = buildJsonObject {
                put("systolicMmHg", JsonPrimitive(record.systolic.inMillimetersOfMercury))
                put("diastolicMmHg", JsonPrimitive(record.diastolic.inMillimetersOfMercury))
                put("bodyPosition", JsonPrimitive(record.bodyPosition))
                put("bodyPositionLabel", JsonPrimitive(HealthEnumLabels.bloodPressureBodyPosition(record.bodyPosition)))
                put("measurementLocation", JsonPrimitive(record.measurementLocation))
                put("measurementLocationLabel", JsonPrimitive(HealthEnumLabels.bloodPressureMeasurementLocation(record.measurementLocation)))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.systolic.inMillimetersOfMercury,
                unit = "mmHg",
                summary = "${record.systolic.inMillimetersOfMercury.roundToInt()}/${record.diastolic.inMillimetersOfMercury.roundToInt()} mmHg",
                fields = fields,
            )
        }

        is BloodGlucoseRecord -> {
            val fields = buildJsonObject {
                put("levelMmolPerL", JsonPrimitive(record.level.inMillimolesPerLiter))
                put("levelMgPerDl", JsonPrimitive(record.level.inMilligramsPerDeciliter))
                put("specimenSource", JsonPrimitive(record.specimenSource))
                put("specimenSourceLabel", JsonPrimitive(HealthEnumLabels.bloodGlucoseSpecimenSource(record.specimenSource)))
                put("mealType", JsonPrimitive(record.mealType))
                put("mealTypeLabel", JsonPrimitive(HealthEnumLabels.mealType(record.mealType)))
                put("relationToMeal", JsonPrimitive(record.relationToMeal))
                put("relationToMealLabel", JsonPrimitive(HealthEnumLabels.bloodGlucoseRelationToMeal(record.relationToMeal)))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.level.inMilligramsPerDeciliter,
                unit = "mg/dL",
                summary = "${record.level.inMilligramsPerDeciliter.roundToInt()} mg/dL",
                fields = fields,
            )
        }

        is BodyTemperatureRecord -> {
            val fields = buildJsonObject {
                put("temperatureCelsius", JsonPrimitive(record.temperature.inCelsius))
                put("temperatureFahrenheit", JsonPrimitive(record.temperature.inFahrenheit))
                put("measurementLocation", JsonPrimitive(record.measurementLocation))
                put("measurementLocationLabel", JsonPrimitive(HealthEnumLabels.bodyTemperatureLocation(record.measurementLocation)))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.temperature.inCelsius,
                unit = "degC",
                summary = "${formatDecimal(record.temperature.inCelsius, 1)} °C",
                fields = fields,
            )
        }

        is BasalBodyTemperatureRecord -> {
            val fields = buildJsonObject {
                put("temperatureCelsius", JsonPrimitive(record.temperature.inCelsius))
                put("temperatureFahrenheit", JsonPrimitive(record.temperature.inFahrenheit))
                put("measurementLocation", JsonPrimitive(record.measurementLocation))
                put("measurementLocationLabel", JsonPrimitive(HealthEnumLabels.bodyTemperatureLocation(record.measurementLocation)))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.temperature.inCelsius,
                unit = "degC",
                summary = "${formatDecimal(record.temperature.inCelsius, 2)} °C",
                fields = fields,
            )
        }

        is SkinTemperatureRecord -> {
            val locLabel = HealthEnumLabels.skinTemperatureLocation(record.measurementLocation)
            val baselineC = record.baseline?.inCelsius
            val fields = buildJsonObject {
                putOpt("baselineCelsius", baselineC)
                put("measurementLocation", JsonPrimitive(record.measurementLocation))
                put("measurementLocationLabel", JsonPrimitive(locLabel))
                put(
                    "deltas",
                    record.deltas.toJsonArray { d ->
                        buildJsonObject {
                            put("timeMillis", JsonPrimitive(d.time.toEpochMilli()))
                            put("deltaCelsius", JsonPrimitive(d.delta.inCelsius))
                        }
                    },
                )
            }
            val avgDelta = record.deltas.takeIf { it.isNotEmpty() }?.map { it.delta.inCelsius }?.average()
            val meta = buildJsonObject {
                putOpt("baselineCelsius", baselineC)
                put("measurementLocationLabel", JsonPrimitive(locLabel))
            }.toString()
            RecordDetails(
                summary = if (avgDelta != null) "${formatDecimal(avgDelta, 2)} °C delta (${record.deltas.size})" else "${record.deltas.size} deltas",
                primaryValue = avgDelta,
                primaryUnit = "degC_delta",
                fields = fields,
                samples = record.deltas.map { d ->
                    ExtractedSample(type.key, d.time.toEpochMilli(), null, d.delta.inCelsius, "degC_delta", id, origin, meta)
                },
            )
        }

        is WeightRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.weight.inKilograms,
            unit = "kg",
            summary = "${formatDecimal(record.weight.inKilograms, 1)} kg",
            fields = buildJsonObject {
                put("weightKilograms", JsonPrimitive(record.weight.inKilograms))
                put("weightPounds", JsonPrimitive(record.weight.inPounds))
            },
        )

        is HeightRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.height.inMeters,
            unit = "m",
            summary = "${(record.height.inMeters * 100).roundToInt()} cm",
            fields = buildJsonObject { put("heightMeters", JsonPrimitive(record.height.inMeters)) },
        )

        is BodyFatRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.percentage.value,
            unit = "%",
            summary = "${formatDecimal(record.percentage.value, 1)}%",
            fields = buildJsonObject { put("percentage", JsonPrimitive(record.percentage.value)) },
        )

        is LeanBodyMassRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.mass.inKilograms,
            unit = "kg",
            summary = "${formatDecimal(record.mass.inKilograms, 1)} kg",
            fields = buildJsonObject { put("massKilograms", JsonPrimitive(record.mass.inKilograms)) },
        )

        is BoneMassRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.mass.inKilograms,
            unit = "kg",
            summary = "${formatDecimal(record.mass.inKilograms, 2)} kg",
            fields = buildJsonObject { put("massKilograms", JsonPrimitive(record.mass.inKilograms)) },
        )

        is BodyWaterMassRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.mass.inKilograms,
            unit = "kg",
            summary = "${formatDecimal(record.mass.inKilograms, 1)} kg",
            fields = buildJsonObject { put("massKilograms", JsonPrimitive(record.mass.inKilograms)) },
        )

        is BasalMetabolicRateRecord -> scalar(
            type, id, origin, startMillis, null,
            value = record.basalMetabolicRate.inKilocaloriesPerDay,
            unit = "kcal/day",
            summary = "${record.basalMetabolicRate.inKilocaloriesPerDay.roundToInt()} kcal/day",
            fields = buildJsonObject {
                put("kilocaloriesPerDay", JsonPrimitive(record.basalMetabolicRate.inKilocaloriesPerDay))
                put("watts", JsonPrimitive(record.basalMetabolicRate.inWatts))
            },
        )

        is SleepSessionRecord -> {
            val fields = buildJsonObject {
                putOpt("title", record.title)
                putOpt("notes", record.notes)
                put("durationMillis", JsonPrimitive(Duration.between(record.startTime, record.endTime).toMillis()))
                put(
                    "stages",
                    record.stages.toJsonArray { st ->
                        buildJsonObject {
                            put("startTimeMillis", JsonPrimitive(st.startTime.toEpochMilli()))
                            put("endTimeMillis", JsonPrimitive(st.endTime.toEpochMilli()))
                            put("stage", JsonPrimitive(st.stage))
                            put("stageLabel", JsonPrimitive(HealthEnumLabels.sleepStage(st.stage)))
                        }
                    },
                )
            }
            val duration = formatDurationShort(Duration.between(record.startTime, record.endTime))
            val summary = if (record.stages.isEmpty()) duration else "$duration · ${record.stages.size} stages"
            RecordDetails(
                summary = summary,
                primaryValue = Duration.between(record.startTime, record.endTime).toMinutes().toDouble(),
                primaryUnit = "min",
                fields = fields,
                samples = emptyList(),
            )
        }

        is MindfulnessSessionRecord -> {
            val sessionLabel = HealthEnumLabels.mindfulnessSessionType(record.mindfulnessSessionType)
            val duration = Duration.between(record.startTime, record.endTime)
            val fields = buildJsonObject {
                put("mindfulnessSessionType", JsonPrimitive(record.mindfulnessSessionType))
                put("mindfulnessSessionTypeLabel", JsonPrimitive(sessionLabel))
                putOpt("title", record.title)
                putOpt("notes", record.notes)
                put("durationMillis", JsonPrimitive(duration.toMillis()))
            }
            scalar(
                type, id, origin, startMillis, endMillis,
                value = duration.toMinutes().toDouble(),
                unit = "min",
                summary = "${record.title?.takeIf { it.isNotBlank() } ?: sessionLabel} · ${formatDurationShort(duration)}",
                fields = fields,
            )
        }

        is NutritionRecord -> {
            val fields = serializeNutritionFields(record)
            val kcal = record.energy?.inKilocalories
            val name = record.name?.takeIf { it.isNotBlank() }
                ?: HealthEnumLabels.mealType(record.mealType).lowercase().replaceFirstChar { it.uppercaseChar() }
            val summary = buildString {
                append(name)
                if (kcal != null) append(" · ${kcal.roundToInt()} kcal")
                record.protein?.inGrams?.let { append(" · ${it.roundToInt()}g P") }
            }
            scalar(
                type, id, origin, startMillis, endMillis,
                value = kcal ?: 0.0,
                unit = if (kcal != null) "kcal" else "entry",
                summary = summary,
                fields = fields,
            )
        }

        is HydrationRecord -> scalar(
            type, id, origin, startMillis, endMillis,
            value = record.volume.inMilliliters,
            unit = "mL",
            summary = "${record.volume.inMilliliters.roundToInt()} mL",
            fields = buildJsonObject {
                put("volumeMilliliters", JsonPrimitive(record.volume.inMilliliters))
                put("volumeLiters", JsonPrimitive(record.volume.inLiters))
            },
        )

        is CervicalMucusRecord -> {
            val appearanceLabel = HealthEnumLabels.cervicalMucusAppearance(record.appearance)
            val sensationLabel = HealthEnumLabels.cervicalMucusSensation(record.sensation)
            val fields = buildJsonObject {
                put("appearance", JsonPrimitive(record.appearance))
                put("appearanceLabel", JsonPrimitive(appearanceLabel))
                put("sensation", JsonPrimitive(record.sensation))
                put("sensationLabel", JsonPrimitive(sensationLabel))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.appearance.toDouble(),
                unit = "code",
                summary = "$appearanceLabel · $sensationLabel",
                fields = fields,
            )
        }

        is IntermenstrualBleedingRecord -> scalar(
            type, id, origin, startMillis, null,
            value = 1.0,
            unit = "event",
            summary = "Logged event",
            fields = buildJsonObject { put("logged", JsonPrimitive(true)) },
        )

        is MenstruationFlowRecord -> {
            val flowLabel = HealthEnumLabels.menstruationFlow(record.flow)
            val fields = buildJsonObject {
                put("flow", JsonPrimitive(record.flow))
                put("flowLabel", JsonPrimitive(flowLabel))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.flow.toDouble(),
                unit = "code",
                summary = flowLabel,
                fields = fields,
            )
        }

        is MenstruationPeriodRecord -> {
            val days = Duration.between(record.startTime, record.endTime).toHours() / 24.0
            val fields = buildJsonObject {
                put("durationMillis", JsonPrimitive(Duration.between(record.startTime, record.endTime).toMillis()))
            }
            scalar(
                type, id, origin, startMillis, endMillis,
                value = days,
                unit = "days",
                summary = "${formatDecimal(days, 1)} days",
                fields = fields,
            )
        }

        is OvulationTestRecord -> {
            val resultLabel = HealthEnumLabels.ovulationTestResult(record.result)
            val fields = buildJsonObject {
                put("result", JsonPrimitive(record.result))
                put("resultLabel", JsonPrimitive(resultLabel))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.result.toDouble(),
                unit = "code",
                summary = resultLabel,
                fields = fields,
            )
        }

        is SexualActivityRecord -> {
            val protectionLabel = HealthEnumLabels.sexualActivityProtection(record.protectionUsed)
            val fields = buildJsonObject {
                put("protectionUsed", JsonPrimitive(record.protectionUsed))
                put("protectionUsedLabel", JsonPrimitive(protectionLabel))
            }
            scalar(
                type, id, origin, startMillis, null,
                value = record.protectionUsed.toDouble(),
                unit = "code",
                summary = protectionLabel,
                fields = fields,
            )
        }

        else -> RecordDetails(
            summary = type.displayName,
            primaryValue = null,
            primaryUnit = null,
            fields = buildJsonObject { },
            samples = emptyList(),
        )
    }

    private fun scalar(
        type: HealthRecordType,
        id: String,
        origin: String,
        startMillis: Long,
        endMillis: Long?,
        value: Double,
        unit: String,
        summary: String,
        fields: JsonObject,
    ): RecordDetails = RecordDetails(
        summary = summary,
        primaryValue = value,
        primaryUnit = unit,
        fields = fields,
        samples = listOf(
            ExtractedSample(
                recordType = type.key,
                recordedAtMillis = startMillis,
                endTimeMillis = endMillis,
                value = value,
                unit = unit,
                sourceId = id,
                sourceOrigin = origin,
                metadataJson = fields.toString(),
            ),
        ),
    )
}
