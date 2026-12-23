import { loadIndb } from '../src/nutrition/indb.js'
import { byRef } from '../src/nutrition/lookup.js'
import { saveFood, saveMeal } from '../src/nutrition/store.js'
import type { Db } from '../src/db.js'
import { setSetting } from '../src/settings.js'
import { ensureSource, MCP_SOURCE } from '../src/sources.js'

/**
 * Made-up health data for the eval: 90 days ending today, in one time zone, fully deterministic. Day i is i days
 * before today. The functions below are both what is stored and what the checks expect, so an expected answer can
 * never drift from the data.
 */

export const TZ = 'Asia/Kolkata'
const OFFSET = '+05:30'
const FITBIT = 'com.fitbit.FitbitMobile'
const round = (n: number, p = 2) => Math.round(n * 10 ** p) / 10 ** p

/** YYYY-MM-DD of day i in the time zone. */
export function day(i: number, now = new Date()): string {
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: TZ }).format(now)
  const d = new Date(`${today}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() - i)
  return d.toISOString().slice(0, 10)
}
const at = (i: number, time: string) => `${day(i)}T${time}${OFFSET}`

// ---- the data ----

/** Fitbit weight, kg; no weigh-in on days where i % 7 === 3. Drifts down about 4 kg over 90 days. */
export const weight = (i: number): number | null => (i % 7 === 3 ? null : round(80 + i * 0.045 + (((i * 37) % 7) - 3) * 0.06))
/** Weights logged earlier through Pewceps MCP (date-only entries). */
export const MCP_WEIGHTS = [{ i: 2, kg: 80.4 }, { i: 9, kg: 80.9 }]
/** Fitbit daily step totals. */
export const steps = (i: number) => 6000 + ((i * 53) % 11) * 450 + (i % 7 === 5 ? 4000 : 0)
/** The night that ended on the morning of day i, in minutes. */
export function sleep(i: number) {
  const asleep = 380 + ((i * 29) % 9) * 12
  const deep = 60 + ((i * 7) % 25)
  return { asleep, deep, rem: 90, awake: 20, light: asleep - deep - 90 }
}
/** Hevy workouts: Push, Pull, Legs in turn, on days with i % 7 in {1, 3, 5}, for the last 60 days. */
export function workouts() {
  const days = Array.from({ length: 61 }, (_, i) => 60 - i).filter((i) => [1, 3, 5].includes(i % 7))
  return days.map((i, n) => {
    const kind = (['Push', 'Pull', 'Legs'] as const)[n % 3]
    const step = Math.floor((60 - i) / 7) * 2.5
    const top = { Push: 70 + step, Pull: 130 + step, Legs: 100 + step }[kind]
    const main = { Push: 'Bench Press (Barbell)', Pull: 'Deadlift (Barbell)', Legs: 'Squat (Barbell)' }[kind]
    const second = { Push: 'Overhead Press (Barbell)', Pull: 'Pull Up', Legs: 'Romanian Deadlift (Barbell)' }[kind]
    const exercises = [
      { title: main, sets: [top - 20, top - 10, top].map((w, s) => ({ index: s, type: s === 0 ? 'warmup' : 'normal', weight_kg: w, reps: [10, 6, 5][s], rpe: s === 2 ? 8.5 : null })) },
      { title: second, sets: [0, 1, 2].map((s) => ({ index: s, type: 'normal', weight_kg: kind === 'Pull' ? 0 : round(top * 0.6, 1), reps: 8, rpe: null })) },
    ]
    return { i, id: `hevy-${day(i)}`, kind, title: `${kind} day`, top, main, exercises }
  })
}
/** Hevy body measurements every 7 days for 63 days: waist down from 86 cm, chest steady. */
export const waist = (i: number) => round(86 - ((63 - i) / 7) * 0.3, 1)
export const MEASURE_DAYS = Array.from({ length: 10 }, (_, k) => 63 - k * 7)
/** Yesterday's heart rate every 5 minutes: resting overnight, higher in the day, a workout peak at 19:00. */
export function heart(minute: number) {
  if (minute >= 18 * 60 + 30 && minute < 19 * 60 + 30) return Math.round(152 - Math.abs(minute - 19 * 60) * 1.1)
  return minute >= 8 * 60 && minute < 22 * 60 ? 76 + ((minute / 5) % 7) : 58 + ((minute / 5) % 4)
}

/** Replaces all health data with the fixture. Sign-in data (oauth tables) is kept. */
export async function seed(db: Db) {
  await seedFood(db)
  await db.query('truncate weight, steps, sleep, workouts, measurements, heart_rate, heart_rate_days, heart_rate_fetched, source_prefs, sources restart identity cascade')
  await setSetting(db, 'timezone', TZ)
  const fitbit = async (type: Parameters<typeof ensureSource>[1]) => ensureSource(db, type, 'health_connect', FITBIT)
  const hevy = async (type: Parameters<typeof ensureSource>[1]) => ensureSource(db, type, 'hevy', 'hevy')

  const w = await fitbit('weight')
  const mcp = await ensureSource(db, 'weight', MCP_SOURCE.provider, MCP_SOURCE.app)
  const st = await fitbit('steps')
  const sl = await fitbit('sleep')
  const hr = await fitbit('heart_rate')
  const wo = await hevy('workouts')
  const me = await hevy('measurements')

  for (let i = 0; i < 90; i++) {
    const kg = weight(i)
    if (kg !== null) await db.query('insert into weight (source_id, at, zone_offset, kg, raw) values ($1, $2, $3, $4, $5)', [w, at(i, '07:30:00'), OFFSET, kg, {}])
    await db.query('insert into steps (source_id, at, day, zone_offset, value, daily_total, raw) values ($1, $2, $3, $4, $5, true, $6)', [st, at(i, '23:59:00'), day(i), OFFSET, steps(i), {}])
    const s = sleep(i)
    const end = new Date(at(i, '06:45:00'))
    const start = new Date(end.getTime() - (s.asleep + s.awake) * 60_000)
    await db.query(
      `insert into sleep (source_id, ext_id, start_at, end_at, zone_offset, asleep_s, in_bed_s, deep_min, light_min, rem_min, awake_min, is_nap, raw)
       values ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, false, $12)`,
      [sl, `sleep-${day(i)}`, start, end, OFFSET, s.asleep * 60, (s.asleep + s.awake) * 60, s.deep, s.light, s.rem, s.awake, {}],
    )
  }
  for (const m of MCP_WEIGHTS) {
    await db.query('insert into weight (source_id, at, day, kg, raw) values ($1, $2, $3, $4, $5)', [mcp, `${day(m.i)}T12:00:00Z`, day(m.i), m.kg, { logged_via: 'mcp' }])
  }
  for (const x of workouts()) {
    const start = at(x.i, '18:30:00')
    const end = new Date(new Date(start).getTime() + 62 * 60_000).toISOString()
    const raw = { id: x.id, title: x.title, start_time: start, end_time: end, exercises: x.exercises.map((e, n) => ({ index: n, ...e, notes: null, superset_id: null })) }
    await db.query(
      `insert into workouts (source_id, ext_id, start_at, end_at, zone_offset, kind, title, duration_s, raw) values ($1, $2, $3, $4, $5, 'strength_training', $6, $7, $8)`,
      [wo, x.id, start, end, OFFSET, x.title, 62 * 60, raw],
    )
  }
  for (const i of MEASURE_DAYS) {
    await db.query('insert into measurements (source_id, day, metrics, raw) values ($1, $2, $3, $4)', [me, day(i), { waist: waist(i), chest_cm: 100 }, {}])
  }
  for (let minute = 0; minute < 1440; minute += 5) {
    const t = new Date(new Date(at(1, '00:00:00')).getTime() + minute * 60_000)
    await db.query('insert into heart_rate (source_id, at, bpm) values ($1, $2, $3)', [hr, t, heart(minute)])
  }
  await db.query(
    `insert into heart_rate_days (day, source_id, n, first_at, last_at) select $1, source_id, count(*), min(at), max(at) from heart_rate group by source_id`,
    [day(1)],
  )
}

/** 1 roti = 36 g: the person's own, so it must win over INDB's. */
export const ROTI = { energy_kcal: 100, protein_g: 3, carbs_g: 18, fat_g: 2.5 }
/** INDB 'Kidney bean curry (Rajmah curry)', per 100 g, rounded. */
export const RAJMA = { energy_kcal: 143.9, protein_g: 6 }
export const RAJMA_REF = { dataset: 'indb' as const, record_id: 'ASC165' }

/** The person's own roti, and two meals yesterday: lunch 13:30 (150 g rajma, 2 roti) and a 17:00 snack (an estimated samosa). */
async function seedFood(db: Db) {
  await db.query('truncate foods, food_versions, meals, meal_items, nutrition_drafts, food_measures, food_choices restart identity cascade')
  await db.query("delete from settings where key = 'portions'")
  await loadIndb(db)
  const facts = (basis: object, n: Record<string, number>) => ({ basis, stated: Object.entries(n).map(([nutrient, value]) => ({ nutrient, value, unit: nutrient.endsWith('kcal') ? 'kcal' : 'g' })) }) as any
  const { food_id } = await saveFood(db, { kind: 'personal', name: 'Roti', facts: facts({ quantity: 1, unit: 'roti', grams: 36 }, ROTI), source: { kind: 'personal' } })
  const roti = (await byRef(db, { food_id }))!
  const rajma = (await byRef(db, RAJMA_REF))!
  await saveMeal(db, {
    type: 'lunch', at: new Date(at(1, '13:30:00')), day: day(1), time_zone: TZ,
    items: [
      { name: 'Rajma', portion: { quantity: 150, unit: 'g' }, facts: rajma.facts, source: rajma.source },
      { name: 'Roti', portion: { quantity: 2, unit: 'roti', grams: 72 }, facts: roti.facts, source: roti.source },
    ],
  })
  await saveMeal(db, {
    type: 'snack', at: new Date(at(1, '17:00:00')), day: day(1), time_zone: TZ,
    items: [{ name: 'Samosa', portion: { quantity: 1, unit: 'piece', grams: 100 }, portion_estimated: true, facts: facts({ quantity: 100, unit: 'g' }, { energy_kcal: 300, protein_g: 5, carbs_g: 32, fat_g: 17 }), source: { kind: 'estimate' } }],
  })
}
