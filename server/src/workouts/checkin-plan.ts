/**
 * What choosing options does to a plan, and whether the result still fits the limits. Pure: the check of the AI's answer
 * and the person's Apply use the same functions, so they cannot disagree.
 */
import { dayMinutes, weeklyMuscleSets } from './plan-check.js'
import type { MuscleInfo } from './plan-facts.js'
import { CHECKIN_RULES, type Choice, type Option } from './checkin-rules.js'
import { tidyWeeks, type StoredPlan } from './plan.js'
import type { PlanExercise } from './sets.js'

/** An option the person (or the AI) chose; `choice` is the id of the exercise to swap in. */
export interface Chosen { option: string; choice?: string }

const NAMES: Record<string, string> = { mon: 'Monday', tue: 'Tuesday', wed: 'Wednesday', thu: 'Thursday', fri: 'Friday', sat: 'Saturday', sun: 'Sunday' }
/** A day as the person knows it: its weekday, else its name. */
export const dayWord = (day: { name: string; weekday?: string }) => (day.weekday ? NAMES[day.weekday] : day.name)

/** The exercise that takes the place of another: its sets, reps (or time) and rest, and no note. The weight comes from `weight`. */
export function swappedIn(old: PlanExercise, choice: Choice, weight: (e: PlanExercise) => number | undefined): PlanExercise {
  const entry: PlanExercise = { name: choice.title, exercise_id: choice.id, sets: old.sets, reps_min: old.reps_min, reps_max: old.reps_max, duration_s: old.duration_s, rest_s: old.rest_s }
  const kg = weight(entry)
  const clean = Object.fromEntries(Object.entries(entry).filter(([, v]) => v !== undefined)) as PlanExercise
  return kg === undefined ? clean : { ...clean, weight_kg: kg }
}

/**
 * The plan with the chosen options made. `weekNumber` is the first week the plan then covers: an easier week is marked
 * there. A fewer-days option changes a preference, not the plan.
 */
export function applyChosen(plan: StoredPlan, options: Option[], chosen: Chosen[], weekNumber: number, weight: (e: PlanExercise) => number | undefined): StoredPlan {
  const days = plan.days.map((d) => ({ ...d, exercises: [...d.exercises] }))
  let easier = plan.easier_weeks
  for (const pick of chosen) {
    const o = options.find((x) => x.id === pick.option)!
    if (o.kind === 'easier_week') easier = [...(easier ?? []), weekNumber]
    if (o.day === undefined) continue
    const list = days[o.day].exercises
    const e = list[o.exercise!]
    if (o.kind === 'add_set' || o.kind === 'remove_set') list[o.exercise!] = { ...e, sets: o.after!.sets as number }
    if (o.kind === 'more_reps') list[o.exercise!] = { ...e, reps_min: o.after!.reps_min as number, reps_max: o.after!.reps_max as number }
    if (o.kind === 'swap') list[o.exercise!] = swappedIn(e, o.choices!.find((c) => c.id === pick.choice)!, weight)
  }
  return tidyWeeks({ ...plan, days, easier_weeks: easier })
}

/**
 * What the changes together break that the plan did not break before: a muscle past its weekly hard sets, or a day past the
 * session length. Written for the person; the AI gets the same words.
 */
export function limitProblems(before: StoredPlan, after: StoredPlan, byId: ReadonlyMap<string, MuscleInfo>, sessionMinutes: number | null, sessionOver: number): string[] {
  const problems: string[] = []
  const [was, now] = [weeklyMuscleSets(before, byId), weeklyMuscleSets(after, byId)]
  for (const [muscle, sets] of now) {
    const earlier = was.get(muscle) ?? 0
    if (sets > CHECKIN_RULES.maxHardSets && sets > earlier) problems.push(`Together these give ${muscle.replaceAll('_', ' ')} too many sets (${sets} a week, the most is ${CHECKIN_RULES.maxHardSets}). Untick one.`)
  }
  if (sessionMinutes !== null) {
    after.days.forEach((day, i) => {
      const minutes = dayMinutes(day)
      if (minutes > Math.round(sessionMinutes * (1 + sessionOver) * 1e6) / 1e6 && minutes > dayMinutes(before.days[i])) problems.push(`Together these make ${dayWord(day)} too long (about ${minutes} minutes, you have ${sessionMinutes}). Untick one.`)
    })
  }
  return problems
}
