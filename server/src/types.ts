export const DATA_TYPES = ['weight', 'steps', 'sleep', 'workouts', 'measurements', 'heart_rate'] as const
export type DataType = (typeof DATA_TYPES)[number]
export const isDataType = (v: unknown): v is DataType => DATA_TYPES.includes(v as DataType)

/** Hevy's official body-measurement fields. */
export const METRICS = [
  'weight_kg', 'lean_mass_kg', 'fat_percent', 'neck_cm', 'shoulder_cm', 'chest_cm',
  'left_bicep_cm', 'right_bicep_cm', 'left_forearm_cm', 'right_forearm_cm',
  'abdomen', 'waist', 'hips', 'left_thigh', 'right_thigh', 'left_calf', 'right_calf',
] as const
