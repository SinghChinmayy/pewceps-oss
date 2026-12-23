package me.chinmaysingh.pewceps.core.health.extract

import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyTemperatureMeasurementLocation
import androidx.health.connect.client.records.CervicalMucusRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FhirResource
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.MenstruationFlowRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.OvulationTestRecord
import androidx.health.connect.client.records.PlannedExerciseStep
import androidx.health.connect.client.records.SexualActivityRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata

/** Maps Health Connect integer enum codes to stable human-readable labels. */
object HealthEnumLabels {

    fun recordingMethod(code: Int): String = when (code) {
        Metadata.RECORDING_METHOD_ACTIVELY_RECORDED -> "ACTIVELY_RECORDED"
        Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED -> "AUTOMATICALLY_RECORDED"
        Metadata.RECORDING_METHOD_MANUAL_ENTRY -> "MANUAL_ENTRY"
        Metadata.RECORDING_METHOD_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun deviceType(code: Int): String = when (code) {
        Device.TYPE_WATCH -> "WATCH"
        Device.TYPE_PHONE -> "PHONE"
        Device.TYPE_SCALE -> "SCALE"
        Device.TYPE_RING -> "RING"
        Device.TYPE_HEAD_MOUNTED -> "HEAD_MOUNTED"
        Device.TYPE_FITNESS_BAND -> "FITNESS_BAND"
        Device.TYPE_CHEST_STRAP -> "CHEST_STRAP"
        Device.TYPE_SMART_DISPLAY -> "SMART_DISPLAY"
        Device.TYPE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun mealType(code: Int): String = when (code) {
        MealType.MEAL_TYPE_BREAKFAST -> "BREAKFAST"
        MealType.MEAL_TYPE_LUNCH -> "LUNCH"
        MealType.MEAL_TYPE_DINNER -> "DINNER"
        MealType.MEAL_TYPE_SNACK -> "SNACK"
        MealType.MEAL_TYPE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun bloodGlucoseSpecimenSource(code: Int): String = when (code) {
        BloodGlucoseRecord.SPECIMEN_SOURCE_INTERSTITIAL_FLUID -> "INTERSTITIAL_FLUID"
        BloodGlucoseRecord.SPECIMEN_SOURCE_CAPILLARY_BLOOD -> "CAPILLARY_BLOOD"
        BloodGlucoseRecord.SPECIMEN_SOURCE_PLASMA -> "PLASMA"
        BloodGlucoseRecord.SPECIMEN_SOURCE_SERUM -> "SERUM"
        BloodGlucoseRecord.SPECIMEN_SOURCE_TEARS -> "TEARS"
        BloodGlucoseRecord.SPECIMEN_SOURCE_WHOLE_BLOOD -> "WHOLE_BLOOD"
        BloodGlucoseRecord.SPECIMEN_SOURCE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun bloodGlucoseRelationToMeal(code: Int): String = when (code) {
        BloodGlucoseRecord.RELATION_TO_MEAL_GENERAL -> "GENERAL"
        BloodGlucoseRecord.RELATION_TO_MEAL_FASTING -> "FASTING"
        BloodGlucoseRecord.RELATION_TO_MEAL_BEFORE_MEAL -> "BEFORE_MEAL"
        BloodGlucoseRecord.RELATION_TO_MEAL_AFTER_MEAL -> "AFTER_MEAL"
        BloodGlucoseRecord.RELATION_TO_MEAL_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun bloodPressureBodyPosition(code: Int): String = when (code) {
        BloodPressureRecord.BODY_POSITION_STANDING_UP -> "STANDING_UP"
        BloodPressureRecord.BODY_POSITION_SITTING_DOWN -> "SITTING_DOWN"
        BloodPressureRecord.BODY_POSITION_LYING_DOWN -> "LYING_DOWN"
        BloodPressureRecord.BODY_POSITION_RECLINING -> "RECLINING"
        BloodPressureRecord.BODY_POSITION_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun bloodPressureMeasurementLocation(code: Int): String = when (code) {
        BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_WRIST -> "LEFT_WRIST"
        BloodPressureRecord.MEASUREMENT_LOCATION_RIGHT_WRIST -> "RIGHT_WRIST"
        BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_UPPER_ARM -> "LEFT_UPPER_ARM"
        BloodPressureRecord.MEASUREMENT_LOCATION_RIGHT_UPPER_ARM -> "RIGHT_UPPER_ARM"
        BloodPressureRecord.MEASUREMENT_LOCATION_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun bodyTemperatureLocation(code: Int): String = when (code) {
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_ARMPIT -> "ARMPIT"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_FINGER -> "FINGER"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_FOREHEAD -> "FOREHEAD"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_MOUTH -> "MOUTH"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_RECTUM -> "RECTUM"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_TEMPORAL_ARTERY -> "TEMPORAL_ARTERY"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_TOE -> "TOE"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_EAR -> "EAR"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_WRIST -> "WRIST"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_VAGINA -> "VAGINA"
        BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun skinTemperatureLocation(code: Int): String = when (code) {
        SkinTemperatureRecord.MEASUREMENT_LOCATION_FINGER -> "FINGER"
        SkinTemperatureRecord.MEASUREMENT_LOCATION_TOE -> "TOE"
        SkinTemperatureRecord.MEASUREMENT_LOCATION_WRIST -> "WRIST"
        SkinTemperatureRecord.MEASUREMENT_LOCATION_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun sleepStage(code: Int): String = when (code) {
        SleepSessionRecord.STAGE_TYPE_AWAKE -> "AWAKE"
        SleepSessionRecord.STAGE_TYPE_SLEEPING -> "SLEEPING"
        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> "OUT_OF_BED"
        SleepSessionRecord.STAGE_TYPE_LIGHT -> "LIGHT"
        SleepSessionRecord.STAGE_TYPE_DEEP -> "DEEP"
        SleepSessionRecord.STAGE_TYPE_REM -> "REM"
        SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> "AWAKE_IN_BED"
        SleepSessionRecord.STAGE_TYPE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    @OptIn(ExperimentalMindfulnessSessionApi::class)
    fun mindfulnessSessionType(code: Int): String = when (code) {
        MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_MEDITATION -> "MEDITATION"
        MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_BREATHING -> "BREATHING"
        MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_MUSIC -> "MUSIC"
        MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_MOVEMENT -> "MOVEMENT"
        MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_UNGUIDED -> "UNGUIDED"
        MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun vo2MaxMeasurementMethod(code: Int): String = when (code) {
        Vo2MaxRecord.MEASUREMENT_METHOD_METABOLIC_CART -> "METABOLIC_CART"
        Vo2MaxRecord.MEASUREMENT_METHOD_HEART_RATE_RATIO -> "HEART_RATE_RATIO"
        Vo2MaxRecord.MEASUREMENT_METHOD_COOPER_TEST -> "COOPER_TEST"
        Vo2MaxRecord.MEASUREMENT_METHOD_MULTISTAGE_FITNESS_TEST -> "MULTISTAGE_FITNESS_TEST"
        Vo2MaxRecord.MEASUREMENT_METHOD_ROCKPORT_FITNESS_TEST -> "ROCKPORT_FITNESS_TEST"
        Vo2MaxRecord.MEASUREMENT_METHOD_OTHER -> "OTHER"
        else -> "OTHER_$code"
    }

    fun cervicalMucusAppearance(code: Int): String = when (code) {
        CervicalMucusRecord.APPEARANCE_DRY -> "DRY"
        CervicalMucusRecord.APPEARANCE_STICKY -> "STICKY"
        CervicalMucusRecord.APPEARANCE_CREAMY -> "CREAMY"
        CervicalMucusRecord.APPEARANCE_WATERY -> "WATERY"
        CervicalMucusRecord.APPEARANCE_EGG_WHITE -> "EGG_WHITE"
        CervicalMucusRecord.APPEARANCE_UNUSUAL -> "UNUSUAL"
        CervicalMucusRecord.APPEARANCE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun cervicalMucusSensation(code: Int): String = when (code) {
        CervicalMucusRecord.SENSATION_LIGHT -> "LIGHT"
        CervicalMucusRecord.SENSATION_MEDIUM -> "MEDIUM"
        CervicalMucusRecord.SENSATION_HEAVY -> "HEAVY"
        CervicalMucusRecord.SENSATION_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun menstruationFlow(code: Int): String = when (code) {
        MenstruationFlowRecord.FLOW_LIGHT -> "LIGHT"
        MenstruationFlowRecord.FLOW_MEDIUM -> "MEDIUM"
        MenstruationFlowRecord.FLOW_HEAVY -> "HEAVY"
        MenstruationFlowRecord.FLOW_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun ovulationTestResult(code: Int): String = when (code) {
        OvulationTestRecord.RESULT_POSITIVE -> "POSITIVE"
        OvulationTestRecord.RESULT_HIGH -> "HIGH"
        OvulationTestRecord.RESULT_NEGATIVE -> "NEGATIVE"
        OvulationTestRecord.RESULT_INCONCLUSIVE -> "INCONCLUSIVE"
        else -> "UNKNOWN_$code"
    }

    fun sexualActivityProtection(code: Int): String = when (code) {
        SexualActivityRecord.PROTECTION_USED_PROTECTED -> "PROTECTED"
        SexualActivityRecord.PROTECTION_USED_UNPROTECTED -> "UNPROTECTED"
        SexualActivityRecord.PROTECTION_USED_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    fun plannedExercisePhase(code: Int): String = when (code) {
        PlannedExerciseStep.EXERCISE_PHASE_WARMUP -> "WARMUP"
        PlannedExerciseStep.EXERCISE_PHASE_REST -> "REST"
        PlannedExerciseStep.EXERCISE_PHASE_ACTIVE -> "ACTIVE"
        PlannedExerciseStep.EXERCISE_PHASE_COOLDOWN -> "COOLDOWN"
        PlannedExerciseStep.EXERCISE_PHASE_RECOVERY -> "RECOVERY"
        PlannedExerciseStep.EXERCISE_PHASE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN_$code"
    }

    @OptIn(ExperimentalPersonalHealthRecordApi::class)
    fun fhirResourceType(code: Int): String = when (code) {
        FhirResource.FHIR_RESOURCE_TYPE_IMMUNIZATION -> "IMMUNIZATION"
        FhirResource.FHIR_RESOURCE_TYPE_ALLERGY_INTOLERANCE -> "ALLERGY_INTOLERANCE"
        FhirResource.FHIR_RESOURCE_TYPE_OBSERVATION -> "OBSERVATION"
        FhirResource.FHIR_RESOURCE_TYPE_CONDITION -> "CONDITION"
        FhirResource.FHIR_RESOURCE_TYPE_PROCEDURE -> "PROCEDURE"
        FhirResource.FHIR_RESOURCE_TYPE_MEDICATION -> "MEDICATION"
        FhirResource.FHIR_RESOURCE_TYPE_MEDICATION_REQUEST -> "MEDICATION_REQUEST"
        FhirResource.FHIR_RESOURCE_TYPE_MEDICATION_STATEMENT -> "MEDICATION_STATEMENT"
        FhirResource.FHIR_RESOURCE_TYPE_PATIENT -> "PATIENT"
        FhirResource.FHIR_RESOURCE_TYPE_PRACTITIONER -> "PRACTITIONER"
        FhirResource.FHIR_RESOURCE_TYPE_PRACTITIONER_ROLE -> "PRACTITIONER_ROLE"
        FhirResource.FHIR_RESOURCE_TYPE_ENCOUNTER -> "ENCOUNTER"
        FhirResource.FHIR_RESOURCE_TYPE_LOCATION -> "LOCATION"
        FhirResource.FHIR_RESOURCE_TYPE_ORGANIZATION -> "ORGANIZATION"
        else -> "FHIR_TYPE_$code"
    }

    fun exerciseType(code: Int): String = EXERCISE_TYPE_LABELS[code] ?: "EXERCISE_$code"

    fun exerciseSegmentType(code: Int): String = EXERCISE_SEGMENT_LABELS[code] ?: "SEGMENT_$code"

    private val EXERCISE_TYPE_LABELS = mapOf(
        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT to "OTHER_WORKOUT",
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON to "BADMINTON",
        ExerciseSessionRecord.EXERCISE_TYPE_BASEBALL to "BASEBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL to "BASKETBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING to "BIKING",
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY to "BIKING_STATIONARY",
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP to "BOOT_CAMP",
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING to "BOXING",
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS to "CALISTHENICS",
        ExerciseSessionRecord.EXERCISE_TYPE_CRICKET to "CRICKET",
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING to "DANCING",
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL to "ELLIPTICAL",
        ExerciseSessionRecord.EXERCISE_TYPE_EXERCISE_CLASS to "EXERCISE_CLASS",
        ExerciseSessionRecord.EXERCISE_TYPE_FENCING to "FENCING",
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN to "FOOTBALL_AMERICAN",
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AUSTRALIAN to "FOOTBALL_AUSTRALIAN",
        ExerciseSessionRecord.EXERCISE_TYPE_FRISBEE_DISC to "FRISBEE_DISC",
        ExerciseSessionRecord.EXERCISE_TYPE_GOLF to "GOLF",
        ExerciseSessionRecord.EXERCISE_TYPE_GUIDED_BREATHING to "GUIDED_BREATHING",
        ExerciseSessionRecord.EXERCISE_TYPE_GYMNASTICS to "GYMNASTICS",
        ExerciseSessionRecord.EXERCISE_TYPE_HANDBALL to "HANDBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to "HIGH_INTENSITY_INTERVAL_TRAINING",
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING to "HIKING",
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_HOCKEY to "ICE_HOCKEY",
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING to "ICE_SKATING",
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS to "MARTIAL_ARTS",
        ExerciseSessionRecord.EXERCISE_TYPE_PADDLING to "PADDLING",
        ExerciseSessionRecord.EXERCISE_TYPE_PARAGLIDING to "PARAGLIDING",
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES to "PILATES",
        ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL to "RACQUETBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING to "ROCK_CLIMBING",
        ExerciseSessionRecord.EXERCISE_TYPE_ROLLER_HOCKEY to "ROLLER_HOCKEY",
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING to "ROWING",
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE to "ROWING_MACHINE",
        ExerciseSessionRecord.EXERCISE_TYPE_RUGBY to "RUGBY",
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING to "RUNNING",
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL to "RUNNING_TREADMILL",
        ExerciseSessionRecord.EXERCISE_TYPE_SAILING to "SAILING",
        ExerciseSessionRecord.EXERCISE_TYPE_SCUBA_DIVING to "SCUBA_DIVING",
        ExerciseSessionRecord.EXERCISE_TYPE_SKATING to "SKATING",
        ExerciseSessionRecord.EXERCISE_TYPE_SKIING to "SKIING",
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING to "SNOWBOARDING",
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING to "SNOWSHOEING",
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER to "SOCCER",
        ExerciseSessionRecord.EXERCISE_TYPE_SOFTBALL to "SOFTBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_SQUASH to "SQUASH",
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING to "STAIR_CLIMBING",
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE to "STAIR_CLIMBING_MACHINE",
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING to "STRENGTH_TRAINING",
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING to "STRETCHING",
        ExerciseSessionRecord.EXERCISE_TYPE_SURFING to "SURFING",
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER to "SWIMMING_OPEN_WATER",
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL to "SWIMMING_POOL",
        ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS to "TABLE_TENNIS",
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS to "TENNIS",
        ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL to "VOLLEYBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING to "WALKING",
        ExerciseSessionRecord.EXERCISE_TYPE_WATER_POLO to "WATER_POLO",
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING to "WEIGHTLIFTING",
        ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR to "WHEELCHAIR",
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA to "YOGA",
    )

    private val EXERCISE_SEGMENT_LABELS = mapOf(
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_UNKNOWN to "UNKNOWN",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_ARM_CURL to "ARM_CURL",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BACK_EXTENSION to "BACK_EXTENSION",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BALL_SLAM to "BALL_SLAM",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BARBELL_SHOULDER_PRESS to "BARBELL_SHOULDER_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS to "BENCH_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_SIT_UP to "BENCH_SIT_UP",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BIKING to "BIKING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BIKING_STATIONARY to "BIKING_STATIONARY",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BURPEE to "BURPEE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_CRUNCH to "CRUNCH",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DEADLIFT to "DEADLIFT",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DOUBLE_ARM_TRICEPS_EXTENSION to "DOUBLE_ARM_TRICEPS_EXTENSION",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_CURL_LEFT_ARM to "DUMBBELL_CURL_LEFT_ARM",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_CURL_RIGHT_ARM to "DUMBBELL_CURL_RIGHT_ARM",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_FRONT_RAISE to "DUMBBELL_FRONT_RAISE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_LATERAL_RAISE to "DUMBBELL_LATERAL_RAISE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_ROW to "DUMBBELL_ROW",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_TRICEPS_EXTENSION_LEFT_ARM to "DUMBBELL_TRICEPS_EXTENSION_LEFT_ARM",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_TRICEPS_EXTENSION_RIGHT_ARM to "DUMBBELL_TRICEPS_EXTENSION_RIGHT_ARM",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DUMBBELL_TRICEPS_EXTENSION_TWO_ARM to "DUMBBELL_TRICEPS_EXTENSION_TWO_ARM",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_ELLIPTICAL to "ELLIPTICAL",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_FORWARD_TWIST to "FORWARD_TWIST",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_FRONT_RAISE to "FRONT_RAISE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to "HIGH_INTENSITY_INTERVAL_TRAINING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_HIP_THRUST to "HIP_THRUST",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_HULA_HOOP to "HULA_HOOP",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_JUMPING_JACK to "JUMPING_JACK",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_JUMP_ROPE to "JUMP_ROPE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_KETTLEBELL_SWING to "KETTLEBELL_SWING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LATERAL_RAISE to "LATERAL_RAISE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN to "LAT_PULL_DOWN",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_CURL to "LEG_CURL",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_EXTENSION to "LEG_EXTENSION",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS to "LEG_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_RAISE to "LEG_RAISE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LUNGE to "LUNGE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_MOUNTAIN_CLIMBER to "MOUNTAIN_CLIMBER",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_OTHER_WORKOUT to "OTHER_WORKOUT",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE to "PAUSE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PILATES to "PILATES",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PLANK to "PLANK",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PULL_UP to "PULL_UP",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PUNCH to "PUNCH",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_REST to "REST",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_ROWING_MACHINE to "ROWING_MACHINE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_RUNNING to "RUNNING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_RUNNING_TREADMILL to "RUNNING_TREADMILL",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS to "SHOULDER_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SINGLE_ARM_TRICEPS_EXTENSION to "SINGLE_ARM_TRICEPS_EXTENSION",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SIT_UP to "SIT_UP",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SQUAT to "SQUAT",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_STAIR_CLIMBING to "STAIR_CLIMBING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_STAIR_CLIMBING_MACHINE to "STAIR_CLIMBING_MACHINE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_STRETCHING to "STRETCHING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_BACKSTROKE to "SWIMMING_BACKSTROKE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_BREASTSTROKE to "SWIMMING_BREASTSTROKE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_BUTTERFLY to "SWIMMING_BUTTERFLY",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_FREESTYLE to "SWIMMING_FREESTYLE",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_MIXED to "SWIMMING_MIXED",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_OPEN_WATER to "SWIMMING_OPEN_WATER",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_OTHER to "SWIMMING_OTHER",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SWIMMING_POOL to "SWIMMING_POOL",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_UPPER_TWIST to "UPPER_TWIST",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_WALKING to "WALKING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_WEIGHTLIFTING to "WEIGHTLIFTING",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_WHEELCHAIR to "WHEELCHAIR",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_YOGA to "YOGA",
    )
}
