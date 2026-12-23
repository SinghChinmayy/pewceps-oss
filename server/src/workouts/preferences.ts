/**
 * The person's workout preferences: a fixed list of typed fields, set only in the private web app. Assistants read
 * them over MCP and cannot change them. The web page draws the form from FIELDS, so a new field is one entry here.
 */
import type { Queryable } from '../db.js'

export type FieldType = 'single' | 'multi' | 'number' | 'text' | 'date' | 'toggle'
export type Value = string | number | boolean | string[]

export interface Field {
  key: string
  label: string
  type: FieldType
  options?: [value: string, label: string][]
  unit?: string
  min?: number
  max?: number
  help?: string
  /** A plan cannot be good without it, so assistants are told when it is missing. */
  required?: boolean
  default?: Value
  /** Only relevant when the answer to `key` is one of `in`. The controlling field comes earlier in the list. A list means any of them. */
  showIf?: Condition | Condition[]
}
export interface Condition { key: string; in: Value[] }

export interface Section { title: string; fields: Field[] }

export class BadPreference extends Error {}

const MUSCLES: [string, string][] = [
  ['chest', 'Chest'], ['lats', 'Lats'], ['upper_back', 'Upper back'], ['shoulders', 'Shoulders'],
  ['biceps', 'Biceps'], ['triceps', 'Triceps'], ['quadriceps', 'Quads'], ['hamstrings', 'Hamstrings'],
  ['glutes', 'Glutes'], ['calves', 'Calves'], ['abdominals', 'Abs'],
]
const JOINTS: [string, string][] = [['shoulder', 'Shoulder'], ['lower_back', 'Lower back'], ['knee', 'Knee'], ['elbow', 'Elbow'], ['wrist', 'Wrist']]

const SESSION_LABELS: Record<string, string> = { '120': '2 hours', '150': '2 h 30 min', '180': '3 hours' }
const goalIs = (goal: string): Condition => ({ key: 'goal', in: [goal] })
const kg = (key: string, label: string, showIf: Field['showIf'], help?: string): Field => ({ key, label, type: 'number', unit: 'kg', min: 1, max: 500, showIf, help })

export const SECTIONS: Section[] = [
  {
    title: 'Goal',
    fields: [
      { key: 'goal', label: 'Training for', type: 'single', required: true, options: [['aesthetics', 'Size and looks'], ['powerlifting', 'Powerlifting'], ['strength', 'Strength'], ['fat_loss', 'Fat loss'], ['general', 'General fitness']] },

      { key: 'look', label: 'Look', type: 'single', showIf: goalIs('aesthetics'), options: [['v_taper', 'V-taper'], ['balanced', 'Balanced'], ['bigger', 'Bigger all over'], ['lean', 'Lean and defined']] },
      { key: 'focusBy', label: 'Muscles to focus on', type: 'single', default: 'auto', showIf: goalIs('aesthetics'), options: [['auto', 'Let the planner pick'], ['me', "I'll choose"]] },
      { key: 'priorityMuscles', label: 'Bring up', type: 'multi', showIf: { key: 'focusBy', in: ['me'] }, options: MUSCLES },
      { key: 'maintainMuscles', label: 'Only maintain', type: 'multi', showIf: { key: 'focusBy', in: ['me'] }, options: MUSCLES },
      { key: 'weightDirection', label: 'Bodyweight', type: 'single', default: 'auto', showIf: goalIs('aesthetics'), options: [['auto', 'Let the planner pick'], ['gain', 'Gain'], ['hold', 'Hold'], ['lose', 'Lose']] },
      kg('lookWeightKg', 'Target bodyweight', { key: 'weightDirection', in: ['gain', 'lose'] }),
      { key: 'muscleWhileLosing', label: 'Muscle while losing weight', type: 'single', default: 'auto', showIf: [goalIs('fat_loss'), { key: 'weightDirection', in: ['lose'] }], help: 'Building is slower weight loss. Keeping allows a faster pace.', options: [['auto', 'Let the planner pick'], ['build', 'Build muscle'], ['keep', 'Keep muscle']] },

      kg('squatMax', 'Best squat', goalIs('powerlifting'), 'One rep.'),
      kg('benchMax', 'Best bench press', goalIs('powerlifting'), 'One rep.'),
      kg('deadliftMax', 'Best deadlift', goalIs('powerlifting'), 'One rep.'),
      kg('squatTarget', 'Squat target', goalIs('powerlifting')),
      kg('benchTarget', 'Bench press target', goalIs('powerlifting')),
      kg('deadliftTarget', 'Deadlift target', goalIs('powerlifting')),
      { key: 'meetDate', label: 'Meet date', type: 'date', showIf: goalIs('powerlifting'), help: 'Leave empty if there is no meet.' },

      { key: 'strengthLifts', label: 'Lifts to get stronger at', type: 'multi', showIf: goalIs('strength'), options: [['bench', 'Bench press'], ['incline', 'Incline press'], ['ohp', 'Overhead press'], ['squat', 'Squat'], ['deadlift', 'Deadlift'], ['row', 'Row'], ['pulldown', 'Pull-up or pulldown']] },

      kg('targetWeightKg', 'Target bodyweight', goalIs('fat_loss')),
      { key: 'cardioDays', label: 'Cardio days a week', type: 'number', min: 0, max: 7, showIf: goalIs('fat_loss') },

      { key: 'fitnessFocus', label: 'What matters most', type: 'multi', showIf: goalIs('general'), options: [['strength', 'Strength'], ['muscle', 'Muscle'], ['stamina', 'Stamina'], ['mobility', 'Mobility'], ['habit', 'Building the habit']] },

      { key: 'yearGoal', label: 'Goal for the next year', type: 'text' },
      { key: 'blockGoal', label: 'Goal for the next few months', type: 'text', help: 'About 12 weeks.' },
    ],
  },
  {
    title: 'Schedule',
    fields: [
      { key: 'daysPerWeek', label: 'Days a week', type: 'single', required: true, options: ['2', '3', '4', '5', '6'].map((n) => [n, n]) },
      { key: 'trainingDays', label: 'Usual training days', type: 'multi', options: [['mon', 'Mon'], ['tue', 'Tue'], ['wed', 'Wed'], ['thu', 'Thu'], ['fri', 'Fri'], ['sat', 'Sat'], ['sun', 'Sun']] },
      { key: 'sessionMinutes', label: 'Time per session', type: 'single', required: true, options: ['30', '45', '60', '75', '90', '105', '120', '150', '180'].map((n) => [n, SESSION_LABELS[n] ?? `${n} min`]) },
    ],
  },
  {
    title: 'Limits',
    fields: [
      { key: 'equipment', label: 'Equipment', type: 'single', required: true, options: [['full_gym', 'Full gym'], ['dumbbells', 'Dumbbells and bench'], ['bodyweight', 'Bodyweight only']] },
      { key: 'injuries', label: 'Injuries or sore joints', type: 'multi', options: JOINTS },
      { key: 'injuryNote', label: 'About the injury', type: 'text', showIf: { key: 'injuries', in: JOINTS.map(([v]) => v) } },
      { key: 'avoidExercises', label: 'Exercises to avoid', type: 'text' },
    ],
  },
  {
    title: 'Plan options',
    fields: [
      // The names are those in PLAN_TYPES (plan-types.ts); a test keeps them in step.
      { key: 'planType', label: 'Plan type', type: 'single', default: 'auto', options: [['auto', 'Let the app pick'], ['beginner', 'Beginner'], ['steady', 'Steady'], ['build_up', 'Build-up weeks'], ['heavy_light', 'Heavy and light days'], ['blocks', 'Strength blocks']] },
      { key: 'split', label: 'Split', type: 'single', default: 'auto', options: [['auto', 'Let the planner pick'], ['ppl', 'Push, pull, legs'], ['upper_lower', 'Upper, lower'], ['full_body', 'Full body']] },
      { key: 'blockWeeks', label: 'Plan length', type: 'single', default: '8', options: ['4', '6', '8', '12'].map((n) => [n, `${n} weeks`]) },
      { key: 'warmupSets', label: 'Include warm-up sets', type: 'toggle', default: true },
      { key: 'deloads', label: 'Schedule easier weeks', type: 'toggle', default: true },
      { key: 'trackEffort', label: 'Use effort targets (RPE)', type: 'toggle', default: true },
    ],
  },
  {
    title: 'About you',
    fields: [
      { key: 'experience', label: 'Lifting experience', type: 'single', required: true, options: [['new', 'Under 1 year'], ['intermediate', '1 to 3 years'], ['advanced', 'Over 3 years']] },
      { key: 'sex', label: 'Sex', type: 'single', options: [['male', 'Male'], ['female', 'Female']] },
      { key: 'birthYear', label: 'Birth year', type: 'number', min: 1920, max: 2015 },
      { key: 'heightCm', label: 'Height', type: 'number', unit: 'cm', min: 100, max: 250 },
    ],
  },
]

export const FIELDS = SECTIONS.flatMap((s) => s.fields)
export type Answers = Record<string, Value>

/** The answer in force: what was saved, else the field's default. */
export const answerOf = (f: Field, answers: Answers): Value | undefined => answers[f.key] ?? f.default

export function isRelevant(f: Field, answers: Answers): boolean {
  if (!f.showIf) return true
  // The controlling field must apply itself: a stale answer under another goal shows nothing.
  return [f.showIf].flat().some((c) => {
    const parent = FIELDS.find((p) => p.key === c.key)!
    const value = answerOf(parent, answers)
    return isRelevant(parent, answers) && (Array.isArray(value) ? value : [value]).some((v) => v !== undefined && c.in.includes(v))
  })
}

/** A value ready to store, or null when the field is cleared. Throws BadPreference for anything the field does not allow. */
export function cleanValue(key: string, value: unknown): Value | null {
  const f = FIELDS.find((x) => x.key === key)
  if (!f) throw new BadPreference('Unknown preference')
  if (value === null || value === '' || (Array.isArray(value) && !value.length)) return null
  const bad = (why: string) => new BadPreference(`${f.label}: ${why}`)
  switch (f.type) {
    case 'single':
      if (!f.options!.some(([v]) => v === value)) throw bad('pick one of the options')
      return value as string
    case 'multi':
      if (!Array.isArray(value) || !value.every((v) => f.options!.some(([o]) => o === v))) throw bad('pick from the options')
      return f.options!.map(([v]) => v).filter((v) => value.includes(v))
    case 'number':
      if (typeof value !== 'number' || !Number.isFinite(value) || value < f.min! || value > f.max!) throw bad(`enter a number from ${f.min} to ${f.max}`)
      return value
    case 'toggle':
      if (typeof value !== 'boolean') throw bad('must be on or off')
      return value
    case 'date':
      if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value) || !new Date(`${value}T00:00:00Z`).toJSON()?.startsWith(value)) throw bad('enter a valid date')
      return value
    case 'text': {
      if (typeof value !== 'string' || value.length > 300 || value.includes('\0')) throw bad('use at most 300 characters')
      return value.trim() || null
    }
  }
}

export async function readPreferences(db: Queryable): Promise<{ answers: Answers; updatedAt: Date | null }> {
  const { rows } = await db.query('select key, value, updated_at from workout_preferences')
  const answers: Answers = {}
  let updatedAt: Date | null = null
  for (const r of rows) {
    if (!updatedAt || r.updated_at > updatedAt) updatedAt = r.updated_at
    // Rows of a field that was removed or changed in code are ignored. cleanValue refuses with nothing but BadPreference.
    try {
      const value = cleanValue(r.key, r.value)
      if (value !== null) answers[r.key] = value
    } catch {
      continue
    }
  }
  return { answers, updatedAt }
}

/** Saves one field. A cleared field keeps its row, so the change still has a time. */
export async function savePreference(db: Queryable, key: string, value: unknown) {
  await db.query(
    `insert into workout_preferences (key, value) values ($1, $2)
     on conflict (key) do update set value = excluded.value, updated_at = now()
     where workout_preferences.value is distinct from excluded.value`,
    [key, JSON.stringify(cleanValue(key, value))],
  )
}

/** The relevant preferences in words, for an assistant. */
export function describePreferences(answers: Answers) {
  const relevant = SECTIONS.flatMap((s) => s.fields.map((f) => ({ section: s.title, f }))).filter(({ f }) => isRelevant(f, answers))
  const label = (f: Field, v: string) => f.options?.find(([o]) => o === v)?.[1] ?? v
  const preferences = []
  const missing = []
  for (const { section, f } of relevant) {
    const value = answerOf(f, answers)
    if (value === undefined) {
      missing.push({ key: f.key, label: f.label, required: f.required === true })
      continue
    }
    preferences.push({
      section,
      key: f.key,
      label: f.label,
      value: Array.isArray(value) ? value.map((v) => label(f, v)) : typeof value === 'string' ? label(f, value) : value,
      unit: f.unit ?? null,
      is_default: answers[f.key] === undefined,
    })
  }
  return { preferences, missing }
}
