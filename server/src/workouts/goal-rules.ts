/**
 * The numbers behind "Suggest my goals", worked out by code, never by the AI: the weight now, its trend, the range of target
 * weights that is reasonable for each direction, and whether to build or keep muscle while losing weight. Pure. Every number
 * is in GOAL_RULES. They are our estimates from common coaching rules of thumb, to be tuned with real use, not medical advice.
 */
import { addDays } from '../views.js'
import { answerOf, FIELDS, isRelevant, type Answers } from './preferences.js'
import { oneRepMax, working } from './sets.js'

export const GOAL_RULES = {
  /** Weight now: the median of the days with a value in the last `recentDays`; else the newest value of the last `fallbackDays`. */
  weight: { recentDays: 14, fallbackDays: 60 },
  /** Trend: least squares over the last `days`, with at least `points` days with a value spanning at least `spanDays`. */
  trend: { days: 28, points: 4, spanDays: 14 },
  /** "A few months" and "a year". */
  weeks: { block: 12, year: 52 },
  /** A loss in kg a week from a deficit in kcal a day: kcal x 7 / 7700. The deficit limit wins over the percent pace. */
  kcalPerKg: 7700,
  /** Losing weight: the pace in percent of the weight now a week, and the most kcal a day below maintenance. Building muscle is slower. */
  lose: {
    build: { minPct: 0.1, maxPct: 0.4, kcal: 250 },
    keep: { minPct: 0.25, maxPct: 0.75, kcal: 500 },
    /** At a year the total loss is at most this share of the weight now: reach it, then hold. */
    yearMaxPct: 15,
  },
  gain: { minPct: 0.1, maxPct: 0.35, yearMaxPct: 10 },
  /** Holding: within this share either way. */
  holdPct: 1,
  /** Never target a BMI below `floor` or, when gaining, above `ceiling`. */
  bmi: { floor: 20, ceiling: 30 },
  /** Without a height there is no BMI floor, so the most that can be lost is capped at this share of the weight now. */
  noHeightLossPct: { block: 6, year: 8 },
  adultAge: 18,
  /** Weights are rounded inward to `step` kg; a range too narrow for that is rounded to `fineStep`. */
  step: 0.5,
  fineStep: 0.1,
  muscle: {
    /** Lifts going up: the best estimated one-rep max of each exercise in the last `recentDays` against the `priorDays` before. */
    recentDays: 42,
    priorDays: 42,
    exercises: 3,
    medianPct: 1,
    /** A bigger change than this in six weeks is another machine, or dumbbells logged another way, not strength: left out. */
    oddPct: 20,
    /** Estimates from sets of this many reps or fewer. */
    maxReps: 12,
    /** Body fat is low under this percent, from a value at most `fatDays` old; without it, a BMI under `lowBmi`. */
    lowFat: { male: 13, female: 21 },
    fatDays: 180,
    lowBmi: 23,
  },
  /** The waist change is looked at over about this many days, and needs the values to be at least `waistSpanDays` apart. */
  waist: { days: 90, spanDays: 28 },
}

export type Direction = 'lose' | 'gain' | 'hold'
export type MuscleMode = 'build' | 'keep'
export interface DayValue { day: string; value: number }
export interface Range { min: number; max: number }
/** The target weights for a direction: in 12 weeks and in a year. */
export interface Course { block: Range; year: Range }
export interface WeightNow { kg: number; asOf: string; basis: 'median' | 'latest' }

const round = (n: number, places = 1) => Math.round(n * 10 ** places) / 10 ** places
const median = (values: number[]) => {
  const sorted = [...values].sort((a, b) => a - b)
  const mid = sorted.length >> 1
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2
}
/** The first day of a window of `days` days ending on `today`. */
const since = (today: string, days: number) => addDays(today, 1 - days)
const within = (points: DayValue[], today: string, days: number) => points.filter((p) => p.day >= since(today, days) && p.day <= today).sort((a, b) => a.day.localeCompare(b.day))

export function weightNow(points: DayValue[], today: string): WeightNow | null {
  const w = GOAL_RULES.weight
  const recent = within(points, today, w.recentDays)
  if (recent.length) return { kg: round(median(recent.map((p) => p.value))), asOf: recent.at(-1)!.day, basis: 'median' }
  const latest = within(points, today, w.fallbackDays).at(-1)
  return latest ? { kg: round(latest.value), asOf: latest.day, basis: 'latest' } : null
}

/** kg a week by least squares, or null without enough days. */
export function weightTrend(points: DayValue[], today: string): number | null {
  const t = GOAL_RULES.trend
  const days = within(points, today, t.days)
  const x = days.map((p) => (Date.parse(p.day) - Date.parse(days[0].day)) / 86_400_000)
  if (days.length < t.points || x.at(-1)! < t.spanDays) return null
  const mean = (v: number[]) => v.reduce((a, b) => a + b, 0) / v.length
  const [mx, my] = [mean(x), mean(days.map((p) => p.value))]
  const slope = x.reduce((sum, xi, i) => sum + (xi - mx) * (days[i].value - my), 0) / x.reduce((sum, xi) => sum + (xi - mx) ** 2, 0)
  return round(slope * 7, 2)
}

/** The newest point of the last `days` days. */
export const newestWithin = (points: DayValue[], today: string, days: number): DayValue | null => within(points, today, days).at(-1) ?? null

/** The change from the first to the last point of the last `waist.days` days, when they are far enough apart. */
export function waistChange(points: DayValue[], today: string): { from: DayValue; to: DayValue; change: number } | null {
  const days = within(points, today, GOAL_RULES.waist.days)
  const [from, to] = [days[0], days.at(-1)!]
  if (!from || Date.parse(to.day) - Date.parse(from.day) < GOAL_RULES.waist.spanDays * 86_400_000) return null
  return { from, to, change: round(to.value - from.value) }
}

const bmiWeight = (bmi: number, cm: number) => bmi * (cm / 100) ** 2
export const bmiOf = (kg: number, cm: number) => round(kg / (cm / 100) ** 2)

/**
 * A range of weights rounded inward, so a rounded value is never outside it. Too narrow for half a kilo: tenths. Too narrow
 * for that too (a single weight): the tenth next to it on the side of the weight now, the cautious one.
 */
function inward(r: Range, now: number): Range {
  const grid = (step: number) => ({ min: round(Math.ceil(round(r.min / step, 6) - 1e-9) * step, 1), max: round(Math.floor(round(r.max / step, 6) + 1e-9) * step, 1) })
  for (const step of [GOAL_RULES.step, GOAL_RULES.fineStep]) {
    const g = grid(step)
    if (g.min <= g.max) return g
  }
  const one = r.max < now ? Math.ceil(round(r.max * 10, 6) - 1e-9) / 10 : Math.floor(round(r.min * 10, 6) + 1e-9) / 10
  return { min: round(one), max: round(one) }
}

function loseCourse(kg: number, mode: MuscleMode, cm: number | null): Course | null {
  const R = GOAL_RULES
  const m = R.lose[mode]
  const top = Math.min((kg * m.maxPct) / 100, (m.kcal * 7) / R.kcalPerKg)
  const least = Math.min((kg * m.minPct) / 100, top) * R.weeks.block
  let [block, year] = [top * R.weeks.block, Math.min(top * R.weeks.year, (kg * R.lose.yearMaxPct) / 100)]
  if (cm === null) [block, year] = [Math.min(block, (kg * R.noHeightLossPct.block) / 100), Math.min(year, (kg * R.noHeightLossPct.year) / 100)]
  else [block, year] = [Math.min(block, kg - bmiWeight(R.bmi.floor, cm)), Math.min(year, kg - bmiWeight(R.bmi.floor, cm))]
  // The floor can take the whole range: then losing is not an option.
  if (block < least) return null
  return { block: inward({ min: kg - block, max: kg - least }, kg), year: inward({ min: kg - year, max: kg - least }, kg) }
}

function gainCourse(kg: number, cm: number | null): Course | null {
  const R = GOAL_RULES
  const least = (kg * R.gain.minPct * R.weeks.block) / 100
  let [block, year] = [(kg * R.gain.maxPct * R.weeks.block) / 100, (kg * R.gain.yearMaxPct) / 100]
  if (cm !== null) [block, year] = [Math.min(block, bmiWeight(R.bmi.ceiling, cm) - kg), Math.min(year, bmiWeight(R.bmi.ceiling, cm) - kg)]
  if (block < least) return null
  return { block: inward({ min: kg + least, max: kg + block }, kg), year: inward({ min: kg + least, max: kg + year }, kg) }
}

const holdCourse = (kg: number): Course => {
  const range = inward({ min: (kg * (100 - GOAL_RULES.holdPct)) / 100, max: (kg * (100 + GOAL_RULES.holdPct)) / 100 }, kg)
  return { block: range, year: range }
}

/** The direction the person fixed: fat loss is losing, and a look can say it. Null when the planner is to pick. */
export function fixedDirection(answers: Answers): Direction | null {
  if (answers.goal === 'fat_loss') return 'lose'
  const d = answers.weightDirection
  return answers.goal === 'aesthetics' && (d === 'lose' || d === 'gain' || d === 'hold') ? d : null
}

export interface GoalNumbers {
  today: string
  blockDate: string
  yearDate: string
  weight: WeightNow | null
  /** kg a week. */
  trend: number | null
  fixed: Direction | null
  /** The directions the AI may choose from. */
  allowed: Direction[]
  /** Target weights by direction; null for a direction that is not available. With no weight there are none. */
  courses: { lose: Course | null; gain: Course | null; hold: Course } | null
  /** Why a direction is not available. */
  reasons: { lose?: string; gain?: string }
  notes: string[]
}

export interface GoalInput { today: string; weights: DayValue[]; answers: Answers; mode: MuscleMode }

export function goalNumbers({ today, weights, answers, mode }: GoalInput): GoalNumbers {
  const R = GOAL_RULES
  const weight = weightNow(weights, today)
  const cm = typeof answers.heightCm === 'number' ? answers.heightCm : null
  const age = typeof answers.birthYear === 'number' ? Number(today.slice(0, 4)) - answers.birthYear : null
  // Only the birth year is known, so in the year they turn 18 they may still be 17.
  const adult = age === null || age > R.adultAge
  const notes: string[] = []
  if (!adult) notes.push('You may be under 18, so only holding your weight is suggested.')
  const reasons: GoalNumbers['reasons'] = adult ? {} : { lose: 'Losing weight on purpose is not suggested under 18.', gain: 'Gaining weight on purpose is not suggested under 18.' }

  let courses: GoalNumbers['courses'] = null
  if (!weight) notes.push(`There is no weight from the last ${R.weight.fallbackDays} days, so no weight target is set.`)
  else {
    if (weight.basis === 'latest') notes.push(`Your newest weight is from ${weight.asOf}.`)
    if (cm === null && adult) notes.push('Adding your height in Preferences makes these ranges better.')
    courses = { lose: adult ? loseCourse(weight.kg, mode, cm) : null, gain: adult ? gainCourse(weight.kg, cm) : null, hold: holdCourse(weight.kg) }
    if (adult && !courses.lose) reasons.lose = 'At your height, losing more is not a good idea.'
    if (adult && !courses.gain) reasons.gain = 'At your height, gaining more is not a good idea.'
  }
  const fixed = fixedDirection(answers)
  const available = (d: Direction) => d === 'hold' || (courses ? courses[d] !== null : adult)
  // A direction the person fixed that is not available leaves holding: the reason is told.
  const allowed: Direction[] = fixed ? (available(fixed) ? [fixed] : ['hold']) : (['lose', 'gain', 'hold'] as const).filter(available)
  if (fixed && fixed !== 'hold' && !available(fixed) && adult) notes.push(reasons[fixed]!)
  return { today, blockDate: addDays(today, R.weeks.block * 7), yearDate: addDays(today, R.weeks.year * 7), weight, trend: weightTrend(weights, today), fixed, allowed, courses, reasons, notes }
}

// ---- Build or keep muscle while losing weight ----

export interface LiftExercise { key: string; assisted: boolean; sets: { type: string; weightKg: number | null; reps: number | null; durationS: number | null }[] }
export interface LiftDay { day: string; exercises: LiftExercise[] }

/** How the best estimated one-rep max of each exercise changed from the 42 days before to the last 42, for those done in both. */
export function liftTrend(days: LiftDay[], today: string): { exercises: number; medianPct: number } {
  const m = GOAL_RULES.muscle
  const best = (from: string, to: string) => {
    const out = new Map<string, number>()
    for (const d of days.filter((x) => x.day >= from && x.day <= to)) {
      for (const e of d.exercises.filter((x) => !x.assisted)) {
        for (const s of working(e.sets)) {
          if (s.weightKg && s.reps && s.durationS === null && s.reps <= m.maxReps) out.set(e.key, Math.max(out.get(e.key) ?? 0, oneRepMax(s.weightKg, s.reps)))
        }
      }
    }
    return out
  }
  const recentFrom = since(today, m.recentDays)
  const prior = best(addDays(recentFrom, -m.priorDays), addDays(recentFrom, -1))
  const recent = best(recentFrom, today)
  const changes = [...recent].flatMap(([key, now]) => (prior.has(key) ? [(now / prior.get(key)! - 1) * 100] : [])).filter((c) => round(Math.abs(c)) <= m.oddPct)
  return { exercises: changes.length, medianPct: changes.length ? round(median(changes)) : 0 }
}

export interface MuscleInput {
  /** What the person picked: auto, build or keep. */
  choice: string
  experience: string | undefined
  sex: string | undefined
  lifts: { exercises: number; medianPct: number }
  /** The newest body fat of the last 180 days. */
  fat: DayValue | null
  bmi: number | null
}
export interface MuscleResult { mode: MuscleMode; reason: string; chosen: boolean }

/** Build or keep muscle while losing weight: what the person picked, else by experience, lifts and body fat. */
export function muscleMode({ choice, experience, sex, lifts, fat, bmi }: MuscleInput): MuscleResult {
  const m = GOAL_RULES.muscle
  if (choice === 'build' || choice === 'keep') return { mode: choice, reason: `You picked ${choice === 'build' ? 'build muscle' : 'keep muscle'}.`, chosen: true }
  if (experience === 'new') return { mode: 'build', reason: 'You have lifted for under a year, so you can still build muscle while losing weight.', chosen: false }
  const up = lifts.exercises >= m.exercises && lifts.medianPct >= m.medianPct
  const weeks = m.recentDays / 7
  const moved = lifts.medianPct === 0 ? 'the same as' : `about ${Math.abs(lifts.medianPct)}% ${lifts.medianPct > 0 ? 'higher' : 'lower'} than`
  const liftText = lifts.exercises < m.exercises ? `too few exercises can be compared with the ${weeks} weeks before` : `your best sets on ${lifts.exercises} exercises are ${moved} in the ${weeks} weeks before`
  const sexKey = sex === 'male' || sex === 'female' ? sex : null
  let low = true
  let fatText = 'neither body fat nor your height and weight are known, so it counts as low'
  if (fat && sexKey) {
    low = fat.value < m.lowFat[sexKey]
    fatText = `your body fat is ${fat.value}% on ${fat.day}, which is ${low ? 'low' : 'not low'}`
  } else if (bmi !== null) {
    low = bmi < m.lowBmi
    fatText = `your BMI is ${bmi}, which is ${low ? 'low' : 'not low'}`
  }
  if (up && !low) return { mode: 'build', reason: `Your lifts are going up (${liftText}) and ${fatText}, so building muscle is realistic.`, chosen: false }
  const going = up ? `your lifts are going up (${liftText}) but` : `your lifts are not clearly going up (${liftText}), and`
  return { mode: 'keep', reason: `Keeping muscle is the safer aim: ${going} ${fatText}.`, chosen: false }
}

/** The muscle choice in force: the person's answer when the field applies to them, else auto. */
export function muscleChoice(answers: Answers): string {
  const field = FIELDS.find((f) => f.key === 'muscleWhileLosing')!
  return isRelevant(field, answers) ? String(answerOf(field, answers)) : 'auto'
}

/** Whether the person is losing weight on purpose: the field about muscle while losing applies to their answers. */
export const losingWeight = (answers: Answers) => isRelevant(FIELDS.find((f) => f.key === 'muscleWhileLosing')!, answers)
