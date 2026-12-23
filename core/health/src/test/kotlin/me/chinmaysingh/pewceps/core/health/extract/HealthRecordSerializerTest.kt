package me.chinmaysingh.pewceps.core.health.extract

import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyTemperatureMeasurementLocation
import androidx.health.connect.client.records.ExerciseCompletionGoal
import androidx.health.connect.client.records.ExerciseLap
import androidx.health.connect.client.records.ExercisePerformanceTarget
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.PlannedExerciseBlock
import androidx.health.connect.client.records.PlannedExerciseSessionRecord
import androidx.health.connect.client.records.PlannedExerciseStep
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.BloodGlucose
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import androidx.health.connect.client.units.TemperatureDelta
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import me.chinmaysingh.pewceps.core.health.model.HealthConnectPermissions
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HealthRecordSerializerTest {

    private fun testMetadata(id: String = "rec-1"): Metadata = Metadata.autoRecorded(
        device = Device(type = Device.TYPE_WATCH, manufacturer = "Google", model = "Pixel Watch 3"),
        clientRecordId = "client-$id",
        clientRecordVersion = 7L,
    )

    @Test
    fun `catalog covers all 41 concrete Health Connect record types with unique keys and permissions`() {
        assertEquals(41, HealthRecordType.entries.size)
        assertEquals(41, HealthRecordType.entries.map { it.key }.toSet().size)
        assertEquals(41, HealthRecordType.entries.map { it.recordClass }.toSet().size)
        assertTrue(HealthConnectPermissions.allRecordReadPermissions.size >= 38)
        assertEquals(12, HealthConnectPermissions.medicalReadPermissions.size)
    }

    @Test
    fun `extracts full metadata and fields for Steps, BloodPressure, BloodGlucose, SkinTemp`() {
        val t0 = Instant.parse("2026-12-15T08:00:00Z")
        val t1 = Instant.parse("2026-12-15T08:30:00Z")

        val steps = StepsRecord(t0, ZoneOffset.UTC, t1, ZoneOffset.UTC, 2450L, testMetadata("steps-1"))
        val extractedSteps = HealthRecordSerializer.extract(steps)!!
        assertTrue(extractedSteps.id.startsWith("steps:"))
        assertEquals("client-steps-1", extractedSteps.clientRecordId)
        assertEquals(7L, extractedSteps.clientRecordVersion)
        assertEquals(2450.0, extractedSteps.primaryValue)
        assertEquals("Google", extractedSteps.deviceManufacturer)
        assertEquals("Pixel Watch 3", extractedSteps.deviceModel)
        val stepsJson = Json.parseToJsonElement(extractedSteps.payloadJson).jsonObject
        assertEquals(2450L, stepsJson["fields"]!!.jsonObject["count"]!!.jsonPrimitive.long)
        assertEquals("AUTOMATICALLY_RECORDED", stepsJson["metadata"]!!.jsonObject["recordingMethodLabel"]!!.jsonPrimitive.content)
        assertEquals("WATCH", stepsJson["metadata"]!!.jsonObject["device"]!!.jsonObject["typeLabel"]!!.jsonPrimitive.content)

        val bp = BloodPressureRecord(
            time = t0,
            zoneOffset = ZoneOffset.UTC,
            systolic = Pressure.millimetersOfMercury(118.0),
            diastolic = Pressure.millimetersOfMercury(76.0),
            bodyPosition = BloodPressureRecord.BODY_POSITION_SITTING_DOWN,
            measurementLocation = BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_UPPER_ARM,
            metadata = testMetadata("bp-1"),
        )
        val bpJson = Json.parseToJsonElement(HealthRecordSerializer.extract(bp)!!.payloadJson).jsonObject
        val bpFields = bpJson["fields"]!!.jsonObject
        assertEquals(118.0, bpFields["systolicMmHg"]!!.jsonPrimitive.double)
        assertEquals(76.0, bpFields["diastolicMmHg"]!!.jsonPrimitive.double)
        assertEquals("SITTING_DOWN", bpFields["bodyPositionLabel"]!!.jsonPrimitive.content)
        assertEquals("LEFT_UPPER_ARM", bpFields["measurementLocationLabel"]!!.jsonPrimitive.content)

        val glucose = BloodGlucoseRecord(
            time = t0,
            zoneOffset = ZoneOffset.UTC,
            level = BloodGlucose.milligramsPerDeciliter(92.0),
            specimenSource = BloodGlucoseRecord.SPECIMEN_SOURCE_CAPILLARY_BLOOD,
            mealType = MealType.MEAL_TYPE_BREAKFAST,
            relationToMeal = BloodGlucoseRecord.RELATION_TO_MEAL_FASTING,
            metadata = testMetadata("bg-1"),
        )
        val bgJson = Json.parseToJsonElement(HealthRecordSerializer.extract(glucose)!!.payloadJson).jsonObject
        assertEquals("FASTING", bgJson["fields"]!!.jsonObject["relationToMealLabel"]!!.jsonPrimitive.content)
        assertEquals("BREAKFAST", bgJson["fields"]!!.jsonObject["mealTypeLabel"]!!.jsonPrimitive.content)

        val skin = SkinTemperatureRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t1,
            endZoneOffset = ZoneOffset.UTC,
            deltas = listOf(SkinTemperatureRecord.Delta(t0.plusSeconds(60), TemperatureDelta.celsius(-0.25))),
            baseline = Temperature.celsius(33.4),
            measurementLocation = SkinTemperatureRecord.MEASUREMENT_LOCATION_WRIST,
            metadata = testMetadata("skin-1"),
        )
        val extractedSkin = HealthRecordSerializer.extract(skin)!!
        assertEquals(1, extractedSkin.samples.size)
        assertEquals(-0.25, extractedSkin.samples.single().value, 0.001)
    }

    @OptIn(ExperimentalMindfulnessSessionApi::class)
    @Test
    fun `extracts ExerciseSession segments, laps, GPS route, Sleep stages, PlannedExercise, Nutrition, and Mindfulness`() {
        val t0 = Instant.parse("2026-12-15T06:00:00Z")
        val t1 = Instant.parse("2026-12-15T07:00:00Z")

        val ex = ExerciseSessionRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t1,
            endZoneOffset = ZoneOffset.UTC,
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            title = "Morning Run",
            notes = "Easy pace",
            segments = listOf(ExerciseSegment(t0, t0.plusMinutes(30), ExerciseSegment.EXERCISE_SEGMENT_TYPE_RUNNING, 0)),
            laps = listOf(ExerciseLap(t0, t0.plusMinutes(15), Length.kilometers(2.0))),
            exerciseRoute = ExerciseRoute(listOf(ExerciseRoute.Location(t0, 12.9716, 77.5946, Length.meters(4.0), Length.meters(6.0), Length.meters(920.0)))),
            plannedExerciseSessionId = "plan-1",
            metadata = testMetadata("ex-1"),
        )
        val exJson = Json.parseToJsonElement(HealthRecordSerializer.extract(ex)!!.payloadJson).jsonObject["fields"]!!.jsonObject
        assertEquals("RUNNING", exJson["exerciseTypeLabel"]!!.jsonPrimitive.content)
        assertEquals("plan-1", exJson["plannedExerciseSessionId"]!!.jsonPrimitive.content)
        assertEquals(1, exJson["segments"]!!.jsonArray.size)
        assertEquals(1, exJson["laps"]!!.jsonArray.size)
        assertEquals("data", exJson["exerciseRouteStatus"]!!.jsonPrimitive.content)
        assertEquals(12.9716, exJson["exerciseRouteLocations"]!!.jsonArray.single().jsonObject["latitude"]!!.jsonPrimitive.double)

        val sleep = SleepSessionRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t1,
            endZoneOffset = ZoneOffset.UTC,
            title = "Night sleep",
            notes = "Rested",
            stages = listOf(SleepSessionRecord.Stage(t0, t1, SleepSessionRecord.STAGE_TYPE_DEEP)),
            metadata = testMetadata("sl-1"),
        )
        val sleepJson = Json.parseToJsonElement(HealthRecordSerializer.extract(sleep)!!.payloadJson).jsonObject["fields"]!!.jsonObject
        assertEquals("DEEP", sleepJson["stages"]!!.jsonArray.single().jsonObject["stageLabel"]!!.jsonPrimitive.content)

        val planned = PlannedExerciseSessionRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t1,
            endZoneOffset = ZoneOffset.UTC,
            metadata = testMetadata("pl-1"),
            blocks = listOf(
                PlannedExerciseBlock(
                    repetitions = 3,
                    description = "Main sets",
                    steps = listOf(
                        PlannedExerciseStep(
                            exerciseType = ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS,
                            exercisePhase = PlannedExerciseStep.EXERCISE_PHASE_ACTIVE,
                            completionGoal = ExerciseCompletionGoal.RepetitionsGoal(8),
                            performanceTargets = listOf(ExercisePerformanceTarget.WeightTarget(Mass.kilograms(80.0))),
                            description = "Bench",
                        ),
                    ),
                ),
            ),
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            title = "Upper A",
            notes = null,
        )
        val plJson = Json.parseToJsonElement(HealthRecordSerializer.extract(planned)!!.payloadJson).jsonObject["fields"]!!.jsonObject
        assertEquals("Upper A", plJson["title"]!!.jsonPrimitive.content)
        assertEquals(3, plJson["blocks"]!!.jsonArray.single().jsonObject["repetitions"]!!.jsonPrimitive.int)

        val nutrition = NutritionRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t1,
            endZoneOffset = ZoneOffset.UTC,
            metadata = testMetadata("nut-1"),
            energy = Energy.kilocalories(620.0),
            protein = Mass.grams(45.0),
            caffeine = Mass.milligrams(150.0),
            vitaminD = Mass.micrograms(25.0),
            name = "Pre-workout + Shake",
            mealType = MealType.MEAL_TYPE_SNACK,
        )
        val nutJson = Json.parseToJsonElement(HealthRecordSerializer.extract(nutrition)!!.payloadJson).jsonObject["fields"]!!.jsonObject
        assertEquals(620.0, nutJson["energyKcal"]!!.jsonPrimitive.double)
        assertEquals(45.0, nutJson["proteinGrams"]!!.jsonPrimitive.double)
        assertEquals(0.15, nutJson["caffeineGrams"]!!.jsonPrimitive.double, 0.0001)

        val hr = HeartRateRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t1,
            endZoneOffset = ZoneOffset.UTC,
            samples = listOf(HeartRateRecord.Sample(t0, 64L), HeartRateRecord.Sample(t0.plusSeconds(60), 140L)),
            metadata = testMetadata("hr-1"),
        )
        val extractedHr = HealthRecordSerializer.extract(hr)!!
        assertEquals(2, extractedHr.samples.size)
        assertNotNull(extractedHr.primaryValue)

        val mind = MindfulnessSessionRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t0.plus(Duration.ofMinutes(15)),
            endZoneOffset = ZoneOffset.UTC,
            metadata = testMetadata("mind-1"),
            mindfulnessSessionType = MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_BREATHING,
            title = "Box breathing",
            notes = null,
        )
        val mindJson = Json.parseToJsonElement(HealthRecordSerializer.extract(mind)!!.payloadJson).jsonObject["fields"]!!.jsonObject
        assertEquals("BREATHING", mindJson["mindfulnessSessionTypeLabel"]!!.jsonPrimitive.content)
        assertEquals(BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_WRIST, 9)
    }

    @Test
    fun `bounds inline payloadJson samples while preserving all extracted samples`() {
        val t0 = Instant.parse("2026-12-15T00:00:00Z")
        val samples = (0 until 2_500).map { i ->
            HeartRateRecord.Sample(t0.plusSeconds(i.toLong() * 5), (60 + (i % 40)).toLong())
        }
        val hr = HeartRateRecord(
            startTime = t0,
            startZoneOffset = ZoneOffset.UTC,
            endTime = t0.plusSeconds(2_500L * 5),
            endZoneOffset = ZoneOffset.UTC,
            samples = samples,
            metadata = testMetadata("hr-dense"),
        )
        val extracted = HealthRecordSerializer.extract(hr)!!
        assertEquals(2_500, extracted.samples.size)
        val fields = Json.parseToJsonElement(extracted.payloadJson).jsonObject["fields"]!!.jsonObject
        assertEquals(2_500, fields["sampleCount"]!!.jsonPrimitive.int)
        assertTrue(fields["samplesTruncated"]!!.jsonPrimitive.content == "true")
        assertTrue(fields["samples"]!!.jsonArray.size <= 500)
    }

    private fun Instant.plusMinutes(minutes: Long): Instant = plusSeconds(minutes * 60)
}
