import type { DataType } from '../types.js'

/**
 * Groups of tools a connected app can be limited to. The choice is per app and stored as a deny list
 * (oauth_clients.disabled_groups), so a group added later is on for every app until the person switches it off.
 */
export const GROUPS = {
  health: { label: 'Health', description: 'Steps, sleep and heart rate' },
  workouts: { label: 'Workouts', description: 'Workouts and their sets, the exercise list, the workout plan (read and write), how the plan went, workout preferences (read, and suggest changes the person accepts), and short notes on pain the person reported' },
  body: { label: 'Body', description: 'Weight and body measurements, read and log' },
  nutrition: { label: 'Nutrition', description: 'Food and meals, read and log' },
} as const

export type GroupId = keyof typeof GROUPS
export const GROUP_IDS = Object.keys(GROUPS) as GroupId[]
export const isGroup = (v: unknown): v is GroupId => typeof v === 'string' && Object.hasOwn(GROUPS, v)

/** For the private web app: the groups in display order. */
export const GROUP_LIST = GROUP_IDS.map((id) => ({ id, ...GROUPS[id] }))

/** Tools that span groups answer for the allowed groups only; they are filtered inside the tool. */
export type ToolGroup = GroupId | 'shared'

/** Every tool belongs to exactly one group. A tool missing here cannot be registered. */
export const TOOL_GROUPS: Record<string, ToolGroup> = {
  get_overview: 'shared',
  get_daily_values: 'shared',
  get_heart_rate: 'health',
  list_workouts: 'workouts',
  get_workout: 'workouts',
  get_workout_preferences: 'workouts',
  suggest_preference_change: 'workouts',
  get_workout_plan: 'workouts',
  save_workout_plan: 'workouts',
  find_exercises: 'workouts',
  get_plan_progress: 'workouts',
  get_measurements: 'body',
  log_weight: 'body',
  log_measurements: 'body',
  delete_logged_entry: 'body',
  find_food: 'nutrition',
  remember_food_choice: 'nutrition',
  prepare_food: 'nutrition',
  prepare_recipe: 'nutrition',
  confirm_save: 'nutrition',
  list_my_foods: 'nutrition',
  archive_food: 'nutrition',
  set_portion: 'nutrition',
  prepare_meal: 'nutrition',
  revise_meal_review: 'nutrition',
  get_meals: 'nutrition',
  get_day_nutrition: 'nutrition',
  get_sharing_status: 'nutrition',
  prepare_meal_change: 'nutrition',
  prepare_meal_delete: 'nutrition',
  confirm_delete: 'nutrition',
  undo_meal_delete: 'nutrition',
}

export function toolGroup(tool: string): ToolGroup {
  const group = TOOL_GROUPS[tool]
  if (!group || !Object.hasOwn(TOOL_GROUPS, tool)) throw new Error(`Tool ${tool} has no group: add it to TOOL_GROUPS in mcp/groups.ts`)
  return group
}

/** The group each data type belongs to (get_overview cards, get_daily_values types). */
export const DATA_TYPE_GROUP: Record<DataType, GroupId> = {
  weight: 'body',
  measurements: 'body',
  steps: 'health',
  sleep: 'health',
  heart_rate: 'health',
  workouts: 'workouts',
}

/** The groups left on once these are switched off. Names that are not groups are ignored. */
export const allowedGroups = (disabled: readonly unknown[]): ReadonlySet<GroupId> => new Set(GROUP_IDS.filter((g) => !disabled.includes(g)))
