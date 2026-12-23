/**
 * What is known about the person for a plan draft: preferences, the exercise list and the last weeks of Hevy training.
 * Read once per request or check. Nothing here is sent as it is; plan-request.ts picks what goes to the AI.
 */
import type { Queryable } from '../db.js'
import { getTimeZone } from '../settings.js'
import { addDays, today as localToday, workoutFromRow } from '../views.js'
import { DRAFT, isMuscle } from './draft-rules.js'
import { findExercises, type FoundExercise } from './exercises.js'
import { describePreferences, readPreferences, type Answers } from './preferences.js'

export interface SessionSet { type: string; weightKg: number | null; reps: number | null; durationS: number | null; rpe: number | null }
export interface Session {
  day: string
  /** Minutes the workout lasted, when Hevy said. */
  minutes: number | null
  exercises: { id: string | null; title: string; sets: SessionSet[] }[]
}

export interface Facts {
  tz: string
  today: string
  answers: Answers
  /** Every exercise in the person's list, with how often it was done. */
  exercises: FoundExercise[]
  byId: Map<string, FoundExercise>
  /** Hevy workouts of the last DRAFT.weeks weeks, oldest first. */
  sessions: Session[]
}

/** The first day of the window: today and the weeks before it. */
export const windowStart = (today: string) => addDays(today, 1 - 7 * DRAFT.weeks)

export async function gatherFacts(db: Queryable): Promise<Facts> {
  const tz = await getTimeZone(db)
  const today = localToday(tz)
  const { rows } = await db.query(
    `select *, to_char(start_at at time zone $1, 'YYYY-MM-DD') as local_day from workouts where source_id in (select id from sources where provider = 'hevy') and start_at >= $2::date::timestamp at time zone $1 order by start_at`,
    [tz, windowStart(today)],
  )
  const sessions = rows.map((r): Session => ({
    day: r.local_day,
    minutes: r.duration_s > 0 ? r.duration_s / 60 : null,
    exercises: workoutFromRow(r).exercises.map((e) => ({
      id: e.templateId,
      title: e.title,
      sets: e.sets.map((s) => ({ type: String(s.type), weightKg: s.weightKg, reps: s.reps, durationS: s.durationS, rpe: s.rpe })),
    })),
  }))
  const { exercises } = await findExercises(db, tz, { limit: Infinity })
  return { tz, today, answers: (await readPreferences(db)).answers, exercises, byId: new Map(exercises.map((e) => [e.id, e])), sessions }
}

/** Labels of the required preferences that are not set. */
export const missingRequired = (answers: Answers) => describePreferences(answers).missing.filter((m) => m.required).map((m) => m.label)

export type MuscleInfo = Pick<FoundExercise, 'primaryMuscle' | 'secondaryMuscles'>

/** The muscles an exercise works and how much each set counts for them: the main muscle fully, the others by DRAFT.secondaryShare. */
export function muscleShares(info: MuscleInfo | undefined): [string, number][] {
  const all: [string | null, number][] = [[info?.primaryMuscle ?? null, 1], ...(info?.secondaryMuscles ?? []).map((m): [string, number] => [m, DRAFT.secondaryShare])]
  return all.filter((x): x is [string, number] => isMuscle(x[0]))
}
