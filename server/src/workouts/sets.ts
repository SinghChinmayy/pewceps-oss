/**
 * What a plan day and a Hevy workout have in common: the shapes of done sets, which sets count, and which workout
 * belongs to which plan day. Pure, so progress, targets and missed work all use the same answers.
 */
import type { PlanTypeId } from './plan-types.js'
import type { StoredPlan } from './plan.js'

export type PlanDay = StoredPlan['days'][number]
export type PlanExercise = PlanDay['exercises'][number]
export type { PlanTypeId }

export const WEEKDAYS = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun']

export interface DoneSet { type: string; weightKg: number | null; reps: number | null; durationS: number | null }
export interface DoneExercise { exerciseId: string | null; title: string; sets: DoneSet[] }
export interface DoneWorkout { sourceId: number; id: string; title: string | null; day: string; at: number; exercises: DoneExercise[] }

/** Monday is 0. */
export const weekdayIndex = (day: string) => (new Date(`${day}T00:00:00Z`).getUTCDay() + 6) % 7

/** What identifies an exercise in a plan: its Hevy id, else its name. */
export const keyOf = (e: PlanExercise) => e.exercise_id ?? e.name.toLowerCase()
export const isSame = (planned: PlanExercise, done: DoneExercise) =>
  planned.exercise_id !== undefined ? done.exerciseId === planned.exercise_id : done.title.toLowerCase() === planned.name.toLowerCase()

/** Warm-up and drop sets say nothing about the target. */
export const working = <T extends DoneSet>(sets: T[]): T[] => sets.filter((s) => s.type !== 'warmup' && s.type !== 'dropset')

/** A set as an estimated one-rep max, by the Epley formula. */
export const oneRepMax = (kg: number, reps: number) => kg * (1 + reps / 30)

/**
 * The reps a set is worth at a lighter weight, by the Epley formula: 30 kg for 6 is as hard as 25 kg for 13. At its own
 * weight, or a heavier one, it is just its reps.
 */
export function repsAt(s: DoneSet, weight: number): number {
  const [kg, reps] = [s.weightKg ?? 0, s.reps ?? 0]
  if (!reps || !weight || kg <= weight) return reps
  return Math.floor(((kg * (1 + reps / 30)) / weight - 1) * 30 + 1e-9)
}

/** Oldest first: by time, then source and id, so the order of the input never matters. */
export const byTime = (a: DoneWorkout, b: DoneWorkout) => a.at - b.at || a.sourceId - b.sourceId || a.id.localeCompare(b.id)

/** How many of the day's distinct exercises the workout has. */
function share(day: PlanDay, workout: DoneWorkout) {
  const keys = new Map(day.exercises.map((e) => [keyOf(e), e]))
  return { hit: [...keys.values()].filter((e) => workout.exercises.some((d) => isSame(e, d))).length, total: keys.size }
}

/**
 * One workout per plan day and one day per workout, best match first. Ties go to the closest weekday, then the workout
 * titled like the day, then the earlier workout; the last two keys only make the result independent of input order.
 */
export function matchWorkouts(days: PlanDay[], workouts: DoneWorkout[]): { matched: Map<number, DoneWorkout>; extras: DoneWorkout[] } {
  const pairs = workouts.flatMap((workout) =>
    days.flatMap((day, index) => {
      const { hit, total } = share(day, workout)
      // A workout belongs to a day when it has at least a third of the day's exercises.
      if (hit * 3 < total) return []
      const apart = day.weekday ? Math.abs(weekdayIndex(workout.day) - WEEKDAYS.indexOf(day.weekday)) : WEEKDAYS.length
      const named = workout.title?.trim().toLowerCase() === day.name.toLowerCase() ? 0 : 1
      return [{ workout, index, hit, total, apart, named }]
    }),
  )
  pairs.sort(
    (a, b) =>
      b.hit * a.total - a.hit * b.total ||
      a.apart - b.apart ||
      a.named - b.named ||
      a.workout.at - b.workout.at ||
      a.index - b.index ||
      a.workout.sourceId - b.workout.sourceId ||
      a.workout.id.localeCompare(b.workout.id),
  )
  const matched = new Map<number, DoneWorkout>()
  const used = new Set<DoneWorkout>()
  for (const { workout, index } of pairs) {
    if (matched.has(index) || used.has(workout)) continue
    matched.set(index, workout)
    used.add(workout)
  }
  return { matched, extras: workouts.filter((w) => !used.has(w)).sort(byTime) }
}

/**
 * The working sets of a workout handed to each planned entry of a day. An exercise that appears twice, in the plan or
 * in the workout, has its sets combined in order and handed to the planned entries in turn (the last takes what is
 * left). Exercises the day does not plan come back as `added`.
 */
export function assignSets(day: PlanDay, workout: DoneWorkout): { sets: DoneSet[][]; added: { name: string; sets: DoneSet[] }[] } {
  const planned = new Map(day.exercises.map((e) => [keyOf(e), e]))
  const pool = new Map([...planned.keys()].map((k) => [k, [] as DoneSet[]]))
  const added: { name: string; sets: DoneSet[] }[] = []
  for (const done of workout.exercises) {
    const key = [...planned].find(([, e]) => isSame(e, done))?.[0]
    if (key === undefined) added.push({ name: done.title, sets: working(done.sets) })
    else pool.get(key)!.push(...working(done.sets))
  }
  const entries = new Map([...planned.keys()].map((k) => [k, day.exercises.filter((e) => keyOf(e) === k).length]))
  const sets = day.exercises.map((e) => {
    const key = keyOf(e)
    const left = entries.get(key)! - 1
    entries.set(key, left)
    return left === 0 ? pool.get(key)!.splice(0) : pool.get(key)!.splice(0, e.sets)
  })
  return { sets, added }
}
