/**
 * The next workout as one Hevy routine, and how to tell whether Hevy's copy still is what we sent. Pure: no database and
 * no network, so every rule here is tested on plain data (routine-push.ts does the sending).
 *
 * Nothing about pain, soreness, sleep, heart rate or any health reason ever goes into a routine. An exercise changed after
 * pain, or made easier for today, says only "Lighter today", and one left out is simply not there.
 */
import { createHash } from 'node:crypto'
import type { DayProgress } from './progress.js'
import type { PlanExercise } from './sets.js'
import type { Catalogue, Target } from './targets.js'

export const ROUTINE_TITLE = 'Pewceps: next workout'
const FOOTER = 'Updated by Pewceps. Changes you make here are replaced.'

export interface SetBody {
  type: 'warmup' | 'normal'
  weight_kg: number | null
  reps: number | null
  duration_seconds: number | null
  rep_range: { start: number; end: number } | null
}
export interface ExerciseBody {
  exercise_template_id: string
  superset_id: null
  rest_seconds: number | null
  pinned_notes: { content: string }[]
  sets: SetBody[]
}
export interface RoutineBody { title: string; notes: string; exercises: ExerciseBody[] }

export interface Built {
  /** Null when nothing can be sent. */
  body: RoutineBody | null
  /** Exercises of the day that have no Hevy id, so they cannot be in a routine. */
  skipped: string[]
  /** What the body says, one line per exercise, for the person to read. */
  preview: string[]
}

/** Hevy's exercise types that take no weight: sending one would be refused or ignored. */
const NO_WEIGHT = new Set(['reps_only', 'bodyweight_reps', 'duration'])

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']
const WEEKDAY_NAMES = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday']

/** "Monday 5 January" from a calendar day; a plain date, so UTC keeps it from shifting. */
function longDate(day: string): string {
  const d = new Date(`${day}T00:00:00Z`)
  return `${WEEKDAY_NAMES[d.getUTCDay()]} ${d.getUTCDate()} ${MONTHS[d.getUTCMonth()]}`
}

interface Item {
  exercise: PlanExercise
  /** The sets asked that week: fewer than the plan's in an easier week. */
  sets: number
  target: Target
  pain: DayProgress['exercises'][number]['pain']
  /** Made easier for today: the target and sets already are the easier ones. */
  eased: boolean
}

const minutes = (s: number) => (s < 60 ? `${s} s` : s % 60 ? `${Math.floor(s / 60)} min ${s % 60} s` : `${s / 60} min`)

function describe(name: string, e: ExerciseBody): string {
  const [first] = e.sets.filter((s) => s.type === 'normal')
  const warm = e.sets.length - e.sets.filter((s) => s.type === 'normal').length
  const amount = first.duration_seconds !== null ? minutes(first.duration_seconds) : first.rep_range ? `${first.rep_range.start}–${first.rep_range.end}` : String(first.reps)
  const parts = [
    `${e.sets.length - warm} × ${amount}${first.weight_kg !== null ? ` at ${first.weight_kg} kg` : ''}`,
    warm > 0 && `${warm} warm-up ${warm === 1 ? 'set' : 'sets'}`,
    e.rest_seconds !== null && `rest ${minutes(e.rest_seconds)}`,
    ...e.pinned_notes.map((n) => n.content.replaceAll('\n', ' ')),
  ]
  return `${name}: ${parts.filter(Boolean).join(' · ')}`
}

/** The routine for a day of the plan: its exercises in order, then the missed work fitted into it. */
export function buildRoutine(day: DayProgress, catalogue: ReadonlyMap<string, Catalogue>): Built {
  const items: Item[] = [
    ...day.exercises.map((x): Item => ({ exercise: x.exercise, sets: x.setsAsked, target: x.target, pain: x.pain, eased: x.eased !== null })),
    ...day.fitted.map((f): Item => ({ exercise: f.exercise, sets: f.setsAsked, target: f.target, pain: null, eased: false })),
  ]
  const exercises: ExerciseBody[] = []
  const preview: string[] = []
  const skipped: string[] = []
  for (const { exercise: e, sets, target, pain, eased } of items) {
    if (pain?.kind === 'leave_out') continue
    const swapped = pain?.kind === 'swap' ? pain.replacement : null
    const id = swapped ? swapped.id : e.exercise_id
    if (id === undefined) {
      skipped.push(e.name)
      continue
    }
    // The numbers the pain rules ask for that day, else the target in force.
    const prescribed = pain?.prescription ?? null
    const t: Target = prescribed ?? target
    const weight = swapped || NO_WEIGHT.has(catalogue.get(id)?.type ?? '') ? null : (t.weight_kg ?? null)
    const normal: SetBody =
      t.duration_s !== undefined
        ? { type: 'normal', weight_kg: weight, reps: null, duration_seconds: t.duration_s, rep_range: null }
        : t.reps_min === t.reps_max
          ? { type: 'normal', weight_kg: weight, reps: t.reps_min!, duration_seconds: null, rep_range: null }
          : { type: 'normal', weight_kg: weight, reps: null, duration_seconds: null, rep_range: { start: t.reps_min!, end: t.reps_max! } }
    const warmup: SetBody = { type: 'warmup', weight_kg: null, reps: null, duration_seconds: null, rep_range: null }
    const aim = target.reps_goal !== undefined && target.reps_goal > target.reps_min! ? `Aim for ${target.reps_goal} reps` : null
    const note = pain ? (prescribed ? 'Lighter today' : null) : eased ? 'Lighter today' : [e.note, aim].filter(Boolean).join('\n')
    const body: ExerciseBody = {
      exercise_template_id: id,
      superset_id: null,
      rest_seconds: e.rest_s ?? null,
      pinned_notes: note ? [{ content: note }] : [],
      sets: [
        ...Array.from({ length: e.warmup_sets ?? 0 }, () => warmup),
        ...Array.from({ length: prescribed?.sets ?? sets }, () => normal),
      ],
    }
    exercises.push(body)
    preview.push(describe(swapped ? swapped.name : e.name, body))
  }
  if (exercises.length === 0) return { body: null, skipped, preview }
  const notes = [day.date ? `${day.name}, ${longDate(day.date)}` : day.name, FOOTER].join('\n')
  return { body: { title: ROUTINE_TITLE, notes, exercises }, skipped, preview }
}

export const hashOf = (body: RoutineBody) => createHash('sha256').update(JSON.stringify(body)).digest('hex')

// ---- Comparing with what Hevy holds ----

const num = (v: unknown): number | null => (v === null || v === undefined ? null : Math.round(Number(v) * 100) / 100)

/** One set as Hevy may return it: weights with float noise or null, reps and rep_range both present, extra fields. */
function canonicalSet(s: any) {
  const start = num(s.rep_range?.start)
  const end = num(s.rep_range?.end)
  const range = start !== null && end !== null && start !== end ? { start, end } : null
  // A range whose ends meet is a single number of reps; a real range wins over a reps value beside it.
  const reps = range ? null : (start ?? num(s.reps))
  return {
    type: String(s.type),
    weight: num(s.weight_kg),
    reps,
    range,
    duration: num(s.duration_seconds),
    distance: num(s.distance_meters),
    custom: num(s.custom_metric),
  }
}

/** Notes as a list: pinned notes if Hevy sent them, else the single deprecated note. */
const notesOf = (e: any): string[] => (Array.isArray(e.pinned_notes) ? e.pinned_notes.map((n: any) => String(n.content)) : e.notes ? [String(e.notes)] : [])

/**
 * What matters in a routine, in one shape for ours and Hevy's: no ids, indexes, titles of exercises, folders or times.
 * Nor the routine's own notes: Hevy takes them but does not send them back, so they can never be compared.
 */
export function canonicalRoutine(r: any) {
  return {
    title: String(r.title ?? ''),
    exercises: (r.exercises ?? []).map((e: any) => ({
      id: String(e.exercise_template_id),
      rest: num(e.rest_seconds),
      notes: notesOf(e),
      superset: num(e.superset_id),
      sets: (e.sets ?? []).map(canonicalSet),
    })),
  }
}

export const sameRoutine = (a: unknown, b: unknown) => JSON.stringify(canonicalRoutine(a)) === JSON.stringify(canonicalRoutine(b))
