/**
 * Reads what the goal rules need: weight, waist and body fat as the app shows them (one value a day, from the source with
 * the highest priority), and the lifts of the last weeks. The rules themselves are in goal-rules.ts.
 */
import type { Queryable } from '../db.js'
import { dailyPoints, winners } from '../views.js'
import { rankedSources } from '../sources.js'
import type { DataType } from '../types.js'
import { bmiOf, GOAL_RULES, liftTrend, losingWeight, muscleChoice, muscleMode, newestWithin, weightNow, type DayValue, type LiftDay, type LiftExercise, type MuscleResult } from './goal-rules.js'
import type { Facts } from './plan-facts.js'
import type { Answers } from './preferences.js'

export interface Body { weights: DayValue[]; waist: DayValue[]; fat: DayValue[] }

async function best(db: Queryable, type: DataType, tz: string, metric?: string): Promise<DayValue[]> {
  const points = winners(await dailyPoints(db, type, tz, metric), await rankedSources(db, type))
  return points.map((p) => ({ day: p.day, value: p.value }))
}

/** One value a day, oldest first. Priority is the person's, per data type (weight is its own type, the rest are measurements). */
export async function readBody(db: Queryable, tz: string): Promise<Body> {
  return { weights: await best(db, 'weight', tz), waist: await best(db, 'measurements', tz, 'waist'), fat: await best(db, 'measurements', tz, 'fat_percent') }
}

/** A day's exercises in the shape the lift rules use. `typeOf` gives an exercise's Hevy type, to leave out assisted ones. */
export function liftDay(day: string, exercises: { id: string | null; title: string; sets: LiftExercise['sets'] }[], typeOf: (id: string) => string | null | undefined): LiftDay {
  return { day, exercises: exercises.map((e) => ({ key: e.id ?? e.title.toLowerCase(), assisted: e.id !== null && typeOf(e.id)?.startsWith('bodyweight_assisted') === true, sets: e.sets })) }
}

/** The lifts of the Hevy workouts a plan draft looks at. */
export const sessionLifts = (facts: Facts): LiftDay[] => facts.sessions.map((s) => liftDay(s.day, s.exercises, (id) => facts.byId.get(id)?.type))

/** Build or keep muscle while losing weight, for these answers, body numbers and lifts. */
export function muscleFor(answers: Answers, today: string, body: Body, lifts: LiftDay[]): MuscleResult {
  const kg = weightNow(body.weights, today)?.kg
  const cm = typeof answers.heightCm === 'number' ? answers.heightCm : null
  return muscleMode({
    choice: muscleChoice(answers),
    experience: typeof answers.experience === 'string' ? answers.experience : undefined,
    sex: typeof answers.sex === 'string' ? answers.sex : undefined,
    lifts: liftTrend(lifts, today),
    fat: newestWithin(body.fat, today, GOAL_RULES.muscle.fatDays),
    bmi: kg !== undefined && cm !== null ? bmiOf(kg, cm) : null,
  })
}

/** The muscle mode of a person who is losing weight; null when they are not. */
export async function muscleNow(db: Queryable, answers: Answers, today: string, tz: string, lifts: () => LiftDay[]): Promise<MuscleResult | null> {
  return losingWeight(answers) ? muscleFor(answers, today, await readBody(db, tz), lifts()) : null
}
