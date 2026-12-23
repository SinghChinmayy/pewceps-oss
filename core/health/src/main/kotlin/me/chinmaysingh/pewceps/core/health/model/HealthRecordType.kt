package me.chinmaysingh.pewceps.core.health.model

import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.permission.HealthPermission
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
import androidx.health.connect.client.records.MedicalResource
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
import kotlin.reflect.KClass

enum class HealthRecordCategory(val key: String, val label: String) {
    ACTIVITY("activity", "Activity"),
    VITALS("vitals", "Vitals"),
    BODY("body", "Body"),
    SLEEP("sleep", "Sleep & Mindfulness"),
    NUTRITION("nutrition", "Nutrition"),
    CYCLE("cycle", "Cycle"),
    MEDICAL("medical", "Medical"),
}

/**
 * Exhaustive catalog of all 41 concrete Health Connect `Record` types in `connect-client:1.1.0`.
 */
@OptIn(ExperimentalMindfulnessSessionApi::class)
enum class HealthRecordType(
    val key: String,
    val displayName: String,
    val category: HealthRecordCategory,
    val recordClass: KClass<out Record>,
    val requiredFeature: Int? = null,
) {
    // Activity & Fitness (14)
    STEPS("steps", "Steps", HealthRecordCategory.ACTIVITY, StepsRecord::class),
    DISTANCE("distance", "Distance", HealthRecordCategory.ACTIVITY, DistanceRecord::class),
    ACTIVE_CALORIES_BURNED("active_calories_burned", "Active calories burned", HealthRecordCategory.ACTIVITY, ActiveCaloriesBurnedRecord::class),
    TOTAL_CALORIES_BURNED("total_calories_burned", "Total calories burned", HealthRecordCategory.ACTIVITY, TotalCaloriesBurnedRecord::class),
    ELEVATION_GAINED("elevation_gained", "Elevation gained", HealthRecordCategory.ACTIVITY, ElevationGainedRecord::class),
    FLOORS_CLIMBED("floors_climbed", "Floors climbed", HealthRecordCategory.ACTIVITY, FloorsClimbedRecord::class),
    WHEELCHAIR_PUSHES("wheelchair_pushes", "Wheelchair pushes", HealthRecordCategory.ACTIVITY, WheelchairPushesRecord::class),
    EXERCISE_SESSION("exercise_session", "Exercise sessions", HealthRecordCategory.ACTIVITY, ExerciseSessionRecord::class),
    PLANNED_EXERCISE_SESSION(
        key = "planned_exercise_session",
        displayName = "Planned workouts",
        category = HealthRecordCategory.ACTIVITY,
        recordClass = PlannedExerciseSessionRecord::class,
        requiredFeature = HealthConnectFeatures.FEATURE_PLANNED_EXERCISE,
    ),
    POWER("power", "Power", HealthRecordCategory.ACTIVITY, PowerRecord::class),
    SPEED("speed", "Speed", HealthRecordCategory.ACTIVITY, SpeedRecord::class),
    STEPS_CADENCE("steps_cadence", "Steps cadence", HealthRecordCategory.ACTIVITY, StepsCadenceRecord::class),
    CYCLING_PEDALING_CADENCE("cycling_pedaling_cadence", "Cycling cadence", HealthRecordCategory.ACTIVITY, CyclingPedalingCadenceRecord::class),
    VO2_MAX("vo2_max", "VO₂ max", HealthRecordCategory.ACTIVITY, Vo2MaxRecord::class),

    // Vitals (10)
    HEART_RATE("heart_rate", "Heart rate", HealthRecordCategory.VITALS, HeartRateRecord::class),
    RESTING_HEART_RATE("resting_heart_rate", "Resting heart rate", HealthRecordCategory.VITALS, RestingHeartRateRecord::class),
    HEART_RATE_VARIABILITY_RMSSD("heart_rate_variability_rmssd", "HRV (RMSSD)", HealthRecordCategory.VITALS, HeartRateVariabilityRmssdRecord::class),
    OXYGEN_SATURATION("oxygen_saturation", "Oxygen saturation (SpO₂)", HealthRecordCategory.VITALS, OxygenSaturationRecord::class),
    RESPIRATORY_RATE("respiratory_rate", "Respiratory rate", HealthRecordCategory.VITALS, RespiratoryRateRecord::class),
    BLOOD_PRESSURE("blood_pressure", "Blood pressure", HealthRecordCategory.VITALS, BloodPressureRecord::class),
    BLOOD_GLUCOSE("blood_glucose", "Blood glucose", HealthRecordCategory.VITALS, BloodGlucoseRecord::class),
    BODY_TEMPERATURE("body_temperature", "Body temperature", HealthRecordCategory.VITALS, BodyTemperatureRecord::class),
    BASAL_BODY_TEMPERATURE("basal_body_temperature", "Basal body temperature", HealthRecordCategory.VITALS, BasalBodyTemperatureRecord::class),
    SKIN_TEMPERATURE(
        key = "skin_temperature",
        displayName = "Skin temperature",
        category = HealthRecordCategory.VITALS,
        recordClass = SkinTemperatureRecord::class,
        requiredFeature = HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE,
    ),

    // Body Measurements (7)
    WEIGHT("weight", "Weight", HealthRecordCategory.BODY, WeightRecord::class),
    HEIGHT("height", "Height", HealthRecordCategory.BODY, HeightRecord::class),
    BODY_FAT("body_fat", "Body fat", HealthRecordCategory.BODY, BodyFatRecord::class),
    LEAN_BODY_MASS("lean_body_mass", "Lean body mass", HealthRecordCategory.BODY, LeanBodyMassRecord::class),
    BONE_MASS("bone_mass", "Bone mass", HealthRecordCategory.BODY, BoneMassRecord::class),
    BODY_WATER_MASS("body_water_mass", "Body water mass", HealthRecordCategory.BODY, BodyWaterMassRecord::class),
    BASAL_METABOLIC_RATE("basal_metabolic_rate", "Basal metabolic rate", HealthRecordCategory.BODY, BasalMetabolicRateRecord::class),

    // Sleep & Mindfulness (2)
    SLEEP_SESSION("sleep_session", "Sleep sessions", HealthRecordCategory.SLEEP, SleepSessionRecord::class),
    MINDFULNESS_SESSION(
        key = "mindfulness_session",
        displayName = "Mindfulness sessions",
        category = HealthRecordCategory.SLEEP,
        recordClass = MindfulnessSessionRecord::class,
        requiredFeature = HealthConnectFeatures.FEATURE_MINDFULNESS_SESSION,
    ),

    // Nutrition & Hydration (2)
    NUTRITION("nutrition", "Nutrition", HealthRecordCategory.NUTRITION, NutritionRecord::class),
    HYDRATION("hydration", "Hydration", HealthRecordCategory.NUTRITION, HydrationRecord::class),

    // Cycle & Reproductive Health (6)
    CERVICAL_MUCUS("cervical_mucus", "Cervical mucus", HealthRecordCategory.CYCLE, CervicalMucusRecord::class),
    INTERMENSTRUAL_BLEEDING("intermenstrual_bleeding", "Intermenstrual bleeding", HealthRecordCategory.CYCLE, IntermenstrualBleedingRecord::class),
    MENSTRUATION_FLOW("menstruation_flow", "Menstruation flow", HealthRecordCategory.CYCLE, MenstruationFlowRecord::class),
    MENSTRUATION_PERIOD("menstruation_period", "Menstruation periods", HealthRecordCategory.CYCLE, MenstruationPeriodRecord::class),
    OVULATION_TEST("ovulation_test", "Ovulation tests", HealthRecordCategory.CYCLE, OvulationTestRecord::class),
    SEXUAL_ACTIVITY("sexual_activity", "Sexual activity", HealthRecordCategory.CYCLE, SexualActivityRecord::class),
    ;

    val readPermission: String get() = HealthPermission.getReadPermission(recordClass)

    companion object {
        private val byKey = entries.associateBy { it.key }
        private val byClass = entries.associateBy { it.recordClass }

        fun fromKey(key: String): HealthRecordType? = byKey[key]

        fun fromRecord(record: Record): HealthRecordType? = byClass[record::class]
    }
}

/** Personal Health Record (FHIR) categories supported by Health Connect 1.1.0+. */
@OptIn(ExperimentalPersonalHealthRecordApi::class)
enum class HealthMedicalResourceType(
    val key: String,
    val displayName: String,
    val resourceType: Int,
    val readPermission: String,
) {
    VACCINES("medical_vaccines", "Vaccines", MedicalResource.MEDICAL_RESOURCE_TYPE_VACCINES, HealthPermission.PERMISSION_READ_MEDICAL_DATA_VACCINES),
    ALLERGIES_INTOLERANCES("medical_allergies", "Allergies & intolerances", MedicalResource.MEDICAL_RESOURCE_TYPE_ALLERGIES_INTOLERANCES, HealthPermission.PERMISSION_READ_MEDICAL_DATA_ALLERGIES_INTOLERANCES),
    PREGNANCY("medical_pregnancy", "Pregnancy", MedicalResource.MEDICAL_RESOURCE_TYPE_PREGNANCY, HealthPermission.PERMISSION_READ_MEDICAL_DATA_PREGNANCY),
    SOCIAL_HISTORY("medical_social_history", "Social history", MedicalResource.MEDICAL_RESOURCE_TYPE_SOCIAL_HISTORY, HealthPermission.PERMISSION_READ_MEDICAL_DATA_SOCIAL_HISTORY),
    VITAL_SIGNS("medical_vital_signs", "Clinical vital signs", MedicalResource.MEDICAL_RESOURCE_TYPE_VITAL_SIGNS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_VITAL_SIGNS),
    LABORATORY_RESULTS("medical_lab_results", "Lab results", MedicalResource.MEDICAL_RESOURCE_TYPE_LABORATORY_RESULTS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_LABORATORY_RESULTS),
    CONDITIONS("medical_conditions", "Conditions", MedicalResource.MEDICAL_RESOURCE_TYPE_CONDITIONS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_CONDITIONS),
    PROCEDURES("medical_procedures", "Procedures", MedicalResource.MEDICAL_RESOURCE_TYPE_PROCEDURES, HealthPermission.PERMISSION_READ_MEDICAL_DATA_PROCEDURES),
    MEDICATIONS("medical_medications", "Medications", MedicalResource.MEDICAL_RESOURCE_TYPE_MEDICATIONS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_MEDICATIONS),
    PERSONAL_DETAILS("medical_personal_details", "Personal details", MedicalResource.MEDICAL_RESOURCE_TYPE_PERSONAL_DETAILS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_PERSONAL_DETAILS),
    PRACTITIONER_DETAILS("medical_practitioners", "Practitioners", MedicalResource.MEDICAL_RESOURCE_TYPE_PRACTITIONER_DETAILS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_PRACTITIONER_DETAILS),
    VISITS("medical_visits", "Visits", MedicalResource.MEDICAL_RESOURCE_TYPE_VISITS, HealthPermission.PERMISSION_READ_MEDICAL_DATA_VISITS),
    ;

    companion object {
        private val byType = entries.associateBy { it.resourceType }

        fun fromType(type: Int): HealthMedicalResourceType? = byType[type]
    }
}

@OptIn(ExperimentalPersonalHealthRecordApi::class)
object HealthConnectPermissions {
    const val HISTORY_PERMISSION: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    const val BACKGROUND_PERMISSION: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    val allRecordReadPermissions: Set<String> = HealthRecordType.entries
        .mapTo(linkedSetOf()) { it.readPermission }

    val medicalReadPermissions: Set<String> = HealthMedicalResourceType.entries
        .mapTo(linkedSetOf()) { it.readPermission }

    fun buildRequestedPermissions(
        supportedTypes: Collection<HealthRecordType>,
        includeHistory: Boolean,
        includeBackground: Boolean,
        includeMedical: Boolean,
    ): Set<String> = buildSet {
        supportedTypes.forEach { add(it.readPermission) }
        if (includeHistory) add(HISTORY_PERMISSION)
        if (includeBackground) add(BACKGROUND_PERMISSION)
        if (includeMedical) addAll(medicalReadPermissions)
    }
}
