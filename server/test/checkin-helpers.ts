import { mock } from 'node:test'
import type { Db } from '../src/db.js'
import type { Option } from '../src/workouts/checkin-rules.js'
import { seedExercises, seedWorkout, setPreferences, type Done, type Ex } from './draft-helpers.js'

/** The person's clock. Only Date is faked. */
export const now = (iso: string) => {
  mock.timers.reset()
  mock.timers.enable({ apis: ['Date'], now: Date.parse(iso) })
}

export const CATALOGUE: Ex[] = [
  { id: 'B1', title: 'Bench Press (Barbell)', primary: 'chest', secondary: ['triceps'], equipment: 'barbell' },
  { id: 'B2', title: 'Incline Bench Press', primary: 'chest', secondary: ['triceps'], equipment: 'barbell' },
  { id: 'B3', title: 'Close Grip Bench Press', primary: 'chest', secondary: ['triceps'], equipment: 'barbell' },
  { id: 'O1', title: 'Overhead Press', primary: 'shoulders', secondary: ['triceps'], equipment: 'barbell' },
  { id: 'O2', title: 'Dumbbell Shoulder Press', primary: 'shoulders', secondary: [], equipment: 'dumbbell' },
  { id: 'D1', title: 'Dip', primary: 'triceps', secondary: ['chest'], equipment: 'none', type: 'bodyweight_reps' },
  { id: 'D2', title: 'Triceps Pushdown', primary: 'triceps', secondary: [], equipment: 'machine' },
  { id: 'D3', title: 'Assisted Dip', primary: 'triceps', secondary: [], equipment: 'machine', type: 'bodyweight_assisted_reps' },
  { id: 'R1', title: 'Bent Over Row', primary: 'upper_back', secondary: ['biceps'], equipment: 'barbell' },
  { id: 'C1', title: 'Biceps Curl', primary: 'biceps', secondary: [], equipment: 'dumbbell' },
  { id: 'S1', title: 'Squat (Barbell)', primary: 'quadriceps', secondary: ['glutes'], equipment: 'barbell' },
  { id: 'S2', title: 'Hack Squat', primary: 'quadriceps', secondary: [], equipment: 'barbell' },
  { id: 'F1', title: 'Calf Raise', primary: 'calves', secondary: [], equipment: 'machine' },
  { id: 'S3', title: 'Goblet Squat', primary: 'quadriceps', secondary: [], equipment: 'dumbbell' },
  { id: 'L1', title: 'Lunge', primary: 'quadriceps', secondary: [], equipment: 'dumbbell' },
]

const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 40 }
const DIP = { name: 'Dip', exercise_id: 'D1', sets: 3, reps_min: 8, reps_max: 12 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const CURL = { name: 'Biceps Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12, weight_kg: 12 }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const LUNGE = { name: 'Lunge', exercise_id: 'L1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 20 }
export const EXERCISE = { BENCH, OHP, DIP, ROW, CURL, SQUAT, LUNGE }
export const THREE = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW, CURL] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] },
]

/** The plan starts on Monday 2026-01-05: week 1 is 5 Jan, week 2 is 12 Jan, week 3 is 19 Jan. */
export const plan = (days: object[] = THREE, extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days, ...extra })

/** The next plan version, saved at `createdAt`. */
export const putPlan = (db: Db, p: object = plan(), createdAt = '2026-01-01T00:00:00Z') =>
  db.query(`insert into workout_plans (version, plan, reason, created_at, written_at) select coalesce(max(version), 0) + 1, $1, 'Saved', $2, $2 from workout_plans`, [JSON.stringify(p), createdAt])

export const PERSON = { goal: 'general', experience: 'intermediate', daysPerWeek: '3', sessionMinutes: '60', equipment: 'full_gym', birthYear: 1990 }

/** The exercises, the preferences, and a plan. */
export async function setup(db: Db, prefs: Record<string, unknown> = PERSON, p: object = plan()) {
  await seedExercises(db, CATALOGUE)
  await setPreferences(db, prefs)
  await putPlan(db, p)
}

const set = (reps: number, kg: number | null, type?: string): [number, number | null, string?] => (type ? [reps, kg, type] : [reps, kg])
export const sets = (n: number, reps: number, kg: number | null): [number, number | null][] => Array.from({ length: n }, () => set(reps, kg) as [number, number | null])

export const bench = (n = 3, reps = 8, kg = 60): Done => ({ id: 'B1', title: 'Bench Press (Barbell)', sets: sets(n, reps, kg) })
export const ohp = (reps = 10, kg = 40): Done => ({ id: 'O1', title: 'Overhead Press', sets: sets(3, reps, kg) })
export const dip = (reps = 10): Done => ({ id: 'D1', title: 'Dip', sets: sets(3, reps, null) })
export const row = (): Done => ({ id: 'R1', title: 'Bent Over Row', sets: sets(3, 10, 50) })
export const curl = (): Done => ({ id: 'C1', title: 'Biceps Curl', sets: sets(2, 12, 12) })
export const squat = (): Done => ({ id: 'S1', title: 'Squat (Barbell)', sets: sets(3, 5, 100) })
export const lunge = (): Done => ({ id: 'L1', title: 'Lunge', sets: sets(3, 10, 20) })

/** A week of the three days, on the given Monday (YYYY-MM-DD), each as its own workout. `skip` leaves a day out. */
export async function week(db: Db, monday: string, over: { push?: Done[]; pull?: Done[]; legs?: Done[]; skip?: ('push' | 'pull' | 'legs')[]; minutes?: number } = {}) {
  const at = (add: number) => new Date(Date.parse(`${monday}T08:00:00Z`) + add * 86_400_000).toISOString()
  const days = { push: [at(0), over.push ?? [bench(), ohp(), dip()]], pull: [at(2), over.pull ?? [row(), curl()]], legs: [at(4), over.legs ?? [squat(), lunge()]] } as const
  for (const [name, [start, exercises]] of Object.entries(days)) if (!over.skip?.includes(name as 'push')) await seedWorkout(db, start as string, exercises as Done[], over.minutes ?? 60, name)
}

/** Bench at the same weight for 4 workouts in the last 4 weeks before 11 Jan and 2 before that: stalled on 10 Jan. */
export async function stalledBench(db: Db) {
  for (const day of ['2025-11-17', '2025-12-01', '2025-12-15', '2025-12-22', '2025-12-29']) await seedWorkout(db, `${day}T08:00:00Z`, [bench()], 60, 'Push')
}

/** A row of plan_checkins made by hand, so what Apply does can be tested for any option. `ready` rows hold the AI's answer. */
export async function checkinRow(db: Db, over: { week?: string; version?: number; status?: string; options: Option[]; picks?: { option: string; choice?: string; reason?: string }[]; findings?: string[]; finished?: boolean; summary?: string }) {
  const picks = (over.picks ?? over.options.map((o) => ({ option: o.id, ...(o.choices ? { choice: o.choices[0].id } : {}) }))).map((p) => ({ reason: 'A reason.', ...p }))
  await db.query(`insert into plan_checkins (week, version, status, findings, options, result) values ($1, $2, $3, $4, $5, $6)`, [
    over.week ?? '2026-01-05',
    over.version ?? 1,
    over.status ?? 'ready',
    JSON.stringify({ finished: over.finished ?? false, lines: over.findings ?? ['You did 3 of 3 workouts.'] }),
    JSON.stringify(over.options),
    JSON.stringify({ summary: over.summary ?? 'A good week.', picks }),
  ])
}

export const option = (id: string, over: Partial<Option> = {}): Option => {
  const [kind, at] = id.split(':')
  const [day, exercise] = at ? at.split('-').map(Number) : [undefined, undefined]
  return { id, kind: kind as Option['kind'], day, exercise, before: {}, after: null, title: id, why: 'Because.', ...over }
}

export const addSet = (day: number, exercise: number, from: number, name = 'Exercise'): Option =>
  option(`add_set:${day}-${exercise}`, { name, before: { sets: from }, after: { sets: from + 1 }, title: `${name}: ${from} → ${from + 1} sets`, muscle: 'chest' })
export const removeSet = (day: number, exercise: number, from: number, name = 'Exercise'): Option =>
  option(`remove_set:${day}-${exercise}`, { name, before: { sets: from }, after: { sets: from - 1 }, title: `${name}: ${from} → ${from - 1} set` })
export const swap = (day: number, exercise: number, name: string, choices: { id: string; title: string }[]): Option =>
  option(`swap:${day}-${exercise}`, { name, before: { exercise: name }, after: null, title: `Swap ${name} for`, choices })
export const moreReps = (day: number, exercise: number, name: string, from: [number, number]): Option =>
  option(`more_reps:${day}-${exercise}`, { name, before: { reps_min: from[0], reps_max: from[1] }, after: { reps_min: from[0] + 2, reps_max: from[1] + 2 }, title: `${name}: more reps` })
export const easierWeek = (number: number): Option => option('easier_week', { before: { week: number, easier: false }, after: { week: number, easier: true }, title: 'Make next week easier: fewer sets, same weights' })
export const fewerDays = (to: number, from = 3): Option => option('fewer_days', { before: { days: from }, after: { days: to }, title: `Train ${to} days a week instead of ${from}` })
