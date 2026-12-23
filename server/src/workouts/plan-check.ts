/**
 * Checks an AI answer for a plan draft. Everything the AI could fix is a problem, worded so it can act on it and sent
 * back once. What the server can fix itself (a weight on an exercise with no recent weight) is fixed and noted for the
 * person. The numbers are in draft-rules.ts.
 */
import type { Queryable } from '../db.js'
import { DRAFT, DRAFT_ANSWER, equipmentAllowed } from './draft-rules.js'
import { resolveExercises, UnknownExercises } from './exercises.js'
import { seconds } from './missed.js'
import { muscleShares, type Facts, type MuscleInfo, type Session } from './plan-facts.js'
import { planMismatches, tidyWeeks, type Plan } from './plan.js'
import { answerOf, FIELDS } from './preferences.js'
import { isAssisted, written } from './targets.js'
import { working } from './sets.js'

export type Checked = { ok: true; result: { plan: Plan; reason: string; notes: string[] } } | { ok: false; problems: string[] }

const kg = (n: number) => `${Math.round(n * 100) / 100} kg`
const toggle = (facts: Facts, key: string) => answerOf(FIELDS.find((f) => f.key === key)!, facts.answers)

/** Muscle volume of a plan week: hard sets of the muscles each exercise works. */
export function weeklyMuscleSets(plan: Plan, byId: ReadonlyMap<string, MuscleInfo>): Map<string, number> {
  const total = new Map<string, number>()
  for (const e of plan.days.flatMap((d) => d.exercises)) {
    for (const [muscle, share] of muscleShares(byId.get(e.exercise_id!))) total.set(muscle, (total.get(muscle) ?? 0) + e.sets * share)
  }
  return total
}

/** How long a day takes by Pewceps' estimate, in minutes. */
export const dayMinutes = (day: Plan['days'][number]) => Math.round(day.exercises.reduce((sum, e) => sum + seconds(e, written(e)), 0) / 60)

/** The heaviest weight the best recent set supports at `reps` (Epley), rounded down to half a kilo; null with no weighted set. */
export function supportedWeight(sessions: Session[], id: string, reps: number): number | null {
  let best = 0
  for (const s of sessions) {
    for (const e of s.exercises.filter((x) => x.id === id)) {
      for (const set of working(e.sets)) {
        if (set.weightKg && set.reps) best = Math.max(best, (set.weightKg * (1 + set.reps / 30)) / (1 + reps / 30))
      }
    }
  }
  return best > 0 ? Math.floor(best * 2) / 2 : null
}

/** Whether the person has a weighted working set of the exercise in the last weeks. */
const hasWeight = (facts: Facts, id: string) => supportedWeight(facts.sessions, id, 1) !== null

export async function checkDraft(db: Queryable, facts: Facts, output: unknown): Promise<Checked> {
  const parsed = DRAFT_ANSWER.safeParse(output)
  if (!parsed.success) {
    const found = parsed.error.issues.map((i) => `${i.path.join('.') || 'answer'}: ${i.message}`)
    return { ok: false, problems: found.slice(0, DRAFT.problemsMax) }
  }
  const { reason } = parsed.data
  let plan: Plan
  try {
    plan = tidyWeeks(await resolveExercises(db, parsed.data.plan))
  } catch (e) {
    if (!(e instanceof UnknownExercises)) throw e
    return { ok: false, problems: [`${e.what} Use the exact title from EXERCISE LIST.`] }
  }

  const problems = planMismatches(plan, facts.answers, facts.today)
  const exercises = plan.days.flatMap((d) => d.exercises.map((e) => ({ day: d.name, e })))
  const equipment = facts.answers.equipment
  const blocked = exercises.filter(({ e }) => !equipmentAllowed(equipment, facts.byId.get(e.exercise_id!)?.equipment ?? null))
  if (blocked.length) problems.push(`These exercises need equipment the person does not have: ${blocked.map(({ e }) => e.name).join(', ')}. The equipment preference is ${String(equipment)}.`)
  if (toggle(facts, 'warmupSets') === false) {
    const warm = exercises.filter(({ e }) => e.warmup_sets)
    if (warm.length) problems.push(`The person turned warm-up sets off. Remove warmup_sets from: ${warm.map(({ e }) => e.name).join(', ')}.`)
  }
  if (toggle(facts, 'trackEffort') === false) {
    const effort = exercises.filter(({ e }) => e.rpe !== undefined)
    if (effort.length) problems.push(`The person turned effort targets off. Remove rpe from: ${effort.map(({ e }) => e.name).join(', ')}.`)
  }

  for (const [muscle, sets] of weeklyMuscleSets(plan, facts.byId)) {
    if (sets > DRAFT.maxHardSets) problems.push(`${muscle} gets ${sets} hard sets a week. The most allowed is ${DRAFT.maxHardSets}. Remove sets or exercises that work ${muscle}.`)
  }

  const limit = Number(facts.answers.sessionMinutes)
  for (const day of plan.days) {
    const minutes = dayMinutes(day)
    if (minutes > limit * (1 + DRAFT.sessionOver)) {
      problems.push(`${day.name} takes about ${minutes} minutes by Pewceps' estimate. The session length is ${limit} minutes and up to ${Math.floor(limit * (1 + DRAFT.sessionOver))} is allowed. Remove sets or exercises.`)
    }
  }

  // A weight with no recent weighted set behind it is dropped (and the person told); one that is too heavy is a problem.
  const notes: string[] = []
  const days = plan.days.map((d) => ({
    ...d,
    exercises: d.exercises.map((e) => {
      const id = e.exercise_id!
      if (e.weight_kg === undefined) return e
      if (!hasWeight(facts, id)) {
        notes.push(`No recent weight for ${e.name}, so pick a comfortable one the first time.`)
        const { weight_kg: _, ...without } = e
        return without
      }
      const info = facts.byId.get(id)!
      const assisted = isAssisted({ type: info.type, equipment: info.equipment, primary: info.primaryMuscle, secondary: info.secondaryMuscles })
      const supported = assisted || e.reps_min === undefined ? null : supportedWeight(facts.sessions, id, e.reps_min)
      if (supported !== null && e.weight_kg > supported * (1 + DRAFT.weightOver)) {
        problems.push(`${e.name}: ${kg(e.weight_kg)} is too heavy for ${e.reps_min} reps. The person's best set in the last ${DRAFT.weeks} weeks supports about ${kg(supported)}.`)
      }
      return e
    }),
  }))

  if (problems.length) return { ok: false, problems: problems.slice(0, DRAFT.problemsMax) }
  return { ok: true, result: { plan: { ...plan, days }, reason, notes } }
}
