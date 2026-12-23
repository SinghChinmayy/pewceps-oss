import { ensureSource } from '../src/sources.js'
import { addDays } from '../src/views.js'
import type { harness } from './helpers.js'
import { FITBIT, hevyWorkout } from './helpers.js'

/** What the recovery tests share: the data of nights, a clock, and plans with a Wednesday in the middle of the week. */
export type Harness = Awaited<ReturnType<typeof harness>>

/** A Wednesday in week 2 of the plans below, which start on Monday 2026-01-05. */
export const TODAY = '2026-01-14'

export const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
export const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 40 }
export const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
export const CURL = { name: 'Biceps Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12 }
export const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
export const THREE = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW, CURL] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT] },
]
export const plan = (days: object[] = THREE, extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days, ...extra })

export function kit(get: () => Harness) {
  let versions = 0
  let ids = 0
  const db = () => get().db

  const putPlan = (p: object = plan(), createdAt = '2026-01-01T00:00:00Z') =>
    db().query('insert into workout_plans (version, plan, reason, created_at, written_at) values ($1, $2, $3, $4, $4)', [++versions, JSON.stringify(p), `Version ${versions}`, createdAt])

  const hevySource = async () => (await db().query(`insert into sources (provider, app, color) values ('hevy', 'hevy', 0) on conflict (provider, app) do update set app = 'hevy' returning id`)).rows[0].id as number

  /** A stored Hevy workout, written straight to the table (a sync would read the same). */
  async function putWorkout(w: ReturnType<typeof hevyWorkout>) {
    await db().query(
      `insert into workouts (source_id, ext_id, start_at, kind, title, raw) values ($1, $2, $3, 'strength_training', $4, $5)
       on conflict (source_id, ext_id) do update set start_at = excluded.start_at, title = excluded.title, raw = excluded.raw`,
      [await hevySource(), w.id, w.start_time, w.title, JSON.stringify({ exercises: w.exercises })],
    )
  }

  /** The sources that have sleep and heart rate: Fitbit, and optionally the phone. */
  async function sources(app = FITBIT) {
    const sleep = await ensureSource(db(), 'sleep', 'health_connect', app)
    const heart = await ensureSource(db(), 'heart_rate', 'health_connect', app)
    return { sleep, heart }
  }

  /** Sleep that ends on a day (06:30 UTC unless said), `hours` long. */
  async function sleep(source: number, endDay: string, hours: number, o: { end?: string; nap?: boolean } = {}) {
    const end = Date.parse(`${endDay}T${o.end ?? '06:30:00'}Z`)
    await db().query(`insert into sleep (source_id, ext_id, start_at, end_at, asleep_s, is_nap, raw) values ($1, $2, $3, $4, $5, $6, '{}')`, [
      source, `s${++ids}`, new Date(end - hours * 3_600_000), new Date(end), Math.round(hours * 3600), o.nap ?? false,
    ])
  }

  /** One reading a minute from `from` up to `to`. */
  const readings = (source: number, from: Date | string, to: Date | string, bpm: number) =>
    db().query(
      `insert into heart_rate (source_id, at, bpm) select $1, g, $4 from generate_series($2::timestamptz, $3::timestamptz - interval '1 minute', interval '1 minute') g on conflict do nothing`,
      [source, new Date(from), new Date(to), bpm],
    )

  /** A night: the sleep, and a reading every minute of it. */
  async function night(s: { sleep: number; heart: number | null }, endDay: string, hours: number, bpm: number, o: { end?: string } = {}) {
    await sleep(s.sleep, endDay, hours, o)
    if (s.heart !== null) {
      const end = Date.parse(`${endDay}T${o.end ?? '06:30:00'}Z`)
      await readings(s.heart, new Date(end - hours * 3_600_000), new Date(end), bpm)
    }
  }

  /** The `n` nights before `today`, as usual: 7 hours and 55 bpm. */
  async function usual(s: { sleep: number; heart: number | null }, today = TODAY, n = 28, hours = 7, bpm = 55) {
    for (let i = 1; i <= n; i++) await night(s, addDays(today, -i), hours, bpm)
  }

  /** Usual nights, and a bad last night: 4 hours and a heart rate of 70. Its score is low. */
  async function low(today = TODAY) {
    const s = await sources()
    await usual(s, today)
    await night(s, today, 4, 70)
    return s
  }

  return { putPlan, putWorkout, hevySource, sources, sleep, readings, night, usual, low, resetVersions: () => (versions = 0), versions: () => versions }
}
