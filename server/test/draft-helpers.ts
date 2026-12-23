import type { Db } from '../src/db.js'
import { enqueueJob, type JobRequest } from '../src/workouts/ai-jobs.js'
import { savePreference } from '../src/workouts/preferences.js'

export interface Ex { id: string; title: string; primary?: string | null; secondary?: string[]; equipment?: string | null; type?: string }

export const EXERCISES: Ex[] = [
  { id: 'tpl-B1', title: 'Bench Press (Barbell)', primary: 'chest', secondary: ['triceps', 'shoulders'], equipment: 'barbell' },
  { id: 'tpl-R1', title: 'Bent Over Row', primary: 'upper_back', secondary: ['biceps'], equipment: 'barbell' },
  { id: 'tpl-S1', title: 'Squat (Barbell)', primary: 'quadriceps', secondary: ['glutes'], equipment: 'barbell' },
  { id: 'tpl-D1', title: 'Dumbbell Curl', primary: 'biceps', secondary: [], equipment: 'dumbbell' },
  { id: 'tpl-P1', title: 'Push Up', primary: 'chest', secondary: ['triceps'], equipment: 'none' },
  { id: 'tpl-A1', title: 'Assisted Pull Up', primary: 'lats', secondary: ['biceps'], equipment: 'machine', type: 'bodyweight_assisted_reps' },
  { id: 'tpl-C1', title: 'Treadmill', primary: 'cardio', secondary: [], equipment: 'machine' },
  { id: 'tpl-L1', title: 'Lunge', primary: 'quadriceps', secondary: [], equipment: null },
]

export const PREFERENCES: Record<string, unknown> = {
  goal: 'general',
  experience: 'intermediate',
  daysPerWeek: '3',
  sessionMinutes: '60',
  equipment: 'full_gym',
}

export async function setPreferences(db: Db, values: Record<string, unknown> = PREFERENCES) {
  for (const [key, value] of Object.entries(values)) await savePreference(db, key, value)
}

export async function seedExercises(db: Db, list: Ex[] = EXERCISES) {
  for (const e of list) {
    await db.query(
      'insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment) values ($1, $2, $3, $4, $5, $6) on conflict (id) do nothing',
      [e.id, e.title, e.type ?? 'weight_reps', e.primary === undefined ? 'chest' : e.primary, e.secondary ?? [], e.equipment === undefined ? 'barbell' : e.equipment],
    )
  }
}

type Set = [reps: number | null, weight: number | null, type?: string, rpe?: number | null, seconds?: number | null]
export interface Done { id: string | null; title: string; sets: Set[] }

let counter = 0
/** A Hevy workout straight into the table: `start` is an ISO time. */
export async function seedWorkout(db: Db, start: string, exercises: Done[], minutes: number | null = 60, title = 'Workout') {
  const sources = await db.query(`insert into sources (provider, app, color) values ('hevy', 'hevy', 0) on conflict (provider, app) do update set color = 0 returning id`)
  const raw = {
    exercises: exercises.map((e) => ({
      title: e.title,
      exercise_template_id: e.id,
      sets: e.sets.map(([reps, weight, type, rpe, seconds]) => ({ type: type ?? 'normal', weight_kg: weight, reps, rpe: rpe ?? null, duration_seconds: seconds ?? null })),
    })),
  }
  await db.query('insert into workouts (source_id, ext_id, start_at, duration_s, title, kind, raw) values ($1, $2, $3, $4, $5, $6, $7)', [
    sources.rows[0].id,
    `w${++counter}`,
    start,
    minutes === null ? null : minutes * 60,
    title,
    'strength',
    JSON.stringify(raw),
  ])
}

export const daysAgo = (n: number, time = '08:00:00') => new Date(Date.now() - n * 86_400_000).toISOString().slice(0, 10) + `T${time}Z`

/** Three weeks of training: bench and rows with weights, squats, curls with dumbbells. */
export async function seedHistory(db: Db) {
  for (const ago of [2, 5, 9, 12, 16]) {
    await seedWorkout(db, daysAgo(ago), [
      { id: 'tpl-B1', title: 'Bench Press (Barbell)', sets: [[8, 20, 'warmup'], [8, 60, 'normal', 8], [8, 60], [7, 60, 'normal', 9]] },
      { id: 'tpl-R1', title: 'Bent Over Row', sets: [[8, 50], [8, 50]] },
    ])
  }
  await seedWorkout(db, daysAgo(7), [
    { id: 'tpl-S1', title: 'Squat (Barbell)', sets: [[5, 100], [5, 100], [5, 100], [5, 60, 'dropset']] },
    { id: 'tpl-P1', title: 'Push Up', sets: [[15, null], [12, null]] },
    { id: 'tpl-C1', title: 'Treadmill', sets: [[null, null, 'normal', null, 600]] },
  ])
}

export const REQUEST: JobRequest = { system: 'system text', prompt: 'prompt text', schema: { type: 'object' } }
export const queue = (db: Db, note = '', request: JobRequest = REQUEST, replacing?: string) => enqueueJob(db, 'plan', { note, basedOn: null, request }, replacing)

/** A plan answer the checks accept for the standard person (see PREFERENCES and seedHistory). */
export const goodAnswer = () => ({
  reason: 'You train three days a week for about an hour, so each day has a few lifts.',
  plan: {
    title: 'Steady 8 weeks',
    plan_type: 'steady',
    weeks: 8,
    progression: 'Add a rep each week, then weight.',
    days: [
      { name: 'Day 1', exercises: [{ name: 'Bench Press (Barbell)', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60, warmup_sets: 1, rpe: 8 }, { name: 'Bent Over Row', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }] },
      { name: 'Day 2', exercises: [{ name: 'Squat (Barbell)', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }, { name: 'Dumbbell Curl', sets: 3, reps_min: 10, reps_max: 12 }] },
      { name: 'Day 3', exercises: [{ name: 'Push Up', sets: 3, reps_min: 10, reps_max: 15 }, { name: 'Lunge', sets: 3, reps_min: 8, reps_max: 12 }] },
    ],
  },
})
