/**
 * The weekly check-in's own judgement, as pure functions. Code works out what happened (findings, plain sentences with the
 * real numbers) and which changes are allowed (options). The AI only picks from the options, and nothing changes until
 * the person ticks it (checkin.ts). Every number the rules use is in CHECKIN_RULES; like the others they are estimates
 * from the programming research, to be tuned with real use.
 */
import { addDays } from '../views.js'
import { DRAFT } from './draft-rules.js'
import { dayMinutes, weeklyMuscleSets } from './plan-check.js'
import { muscleShares, type MuscleInfo } from './plan-facts.js'
import { PAIN_RULES } from './pain.js'
import type { StoredPlan } from './plan.js'
import type { PlanTypeId } from './plan-types.js'
import type { DoneSet, PlanExercise } from './sets.js'
import { oneRepMax, working } from './sets.js'

export const CHECKIN_RULES = {
  /** Fewer workouts than this share of the planned ones is low attendance. */
  lowAttendance: 0.75,
  /** A stall: the best estimated one-rep max of the last `recentDays` is not above that of the `earlierDays` before, with enough workouts in each. Under `comparable` of it, it is another machine or unit, not a stall. */
  stall: { recentDays: 28, earlierDays: 56, recentWorkouts: 4, earlierWorkouts: 2, comparable: 0.7 },
  /** Heavy and light plans: only sets within the entry's rep range, give or take this many reps, say anything about it. */
  repsAround: 2,
  /** Beginner plans stall after this many weight cuts in the last `stall.recentDays` days. */
  cutsToStall: 2,
  /** Skipped in this many of the last `skippedOf` weeks in which its day was done. */
  skippedOf: 3,
  skippedWeeks: 2,
  /** Bodyweight work moves up this many reps, and never past `maxReps`. */
  moreReps: 2,
  maxReps: 20,
  /** A day runs long when the median of its last `longWorkouts` workouts is this much over the session length. */
  longWorkouts: 3,
  longOver: 0.15,
  /** Sets: one at a time, between 1 and the plan's own limit. */
  minSets: 1,
  maxSets: 20,
  /** Hard sets for one muscle, and how far a day may run over the session length: the same as for a drafted plan. */
  maxHardSets: DRAFT.maxHardSets,
  sessionOver: DRAFT.sessionOver,
  /** No other set for the same main muscle within this many days (except build-up plans). */
  addedWithinDays: 14,
  removePerDay: 3,
  /** An easier week: one in `belowOneIn` of the judged exercises below target, or other signs, at least `signsNeeded` of them. */
  belowOneIn: 3,
  signsNeeded: 2,
  weeksWithoutEasier: 6,
  /** Not when there was an easier week in this many weeks, this one included. */
  easierLookback: 3,
  minDays: 2,
  swapChoices: 5,
  maxOptions: 12,
  maxPicks: 5,
}

export type OptionKind = 'add_set' | 'remove_set' | 'swap' | 'more_reps' | 'easier_week' | 'fewer_days'
export type Value = string | number | boolean
export interface Choice { id: string; title: string }

export interface Option {
  id: string
  kind: OptionKind
  /** Position in the plan, for the kinds that are about one exercise. */
  day?: number
  exercise?: number
  /** The exercise and day in words. */
  name?: string
  dayName?: string
  /** The exercise's main muscle (add_set), so a later check-in can see a set was added for it. */
  muscle?: string | null
  before: Record<string, Value>
  /** Null for a swap: it depends on the choice. */
  after: Record<string, Value> | null
  /** The change in plain words. */
  title: string
  /** Why, in one sentence made by code with the real numbers. */
  why: string
  choices?: Choice[]
  /** A swap because of pain comes before the other swaps. */
  pain?: boolean
}

export interface Exposure {
  day: string
  sets: DoneSet[]
  /** Done in an easier week, lighter, or as a first time back after pain: it says nothing about strength. */
  away: boolean
}

export interface EntryFacts {
  /** This week's result when its day was done. */
  result: 'beat' | 'met' | 'below' | 'skipped' | null
  exposures: Exposure[]
  /** Weight cuts after misses in the last `stall.recentDays` days. */
  cuts: number
  /** Of the last weeks, in how many its day was done and it was skipped. */
  skipped: number
  /** Bodyweight work at the top of its range. */
  atTop: boolean
  /** The worst open pain naming it (out of 10), 0 for none. */
  pain: number
  /** Other exercises for the same muscle, at most `swapChoices`; with `sameType` false, of any kind of work. */
  choices: (sameType: boolean) => Choice[]
}

export interface PainFact { joint: string; label: string; score: number; names: string[] }

export interface CheckinInput {
  plan: StoredPlan
  today: string
  /** The checked week's place in the plan (1 is its first). */
  number: number
  /** Losing weight and keeping muscle: no sets are added. */
  keepMuscle: boolean
  sessionMinutes: number | null
  priority: string[]
  /** The Days a week preference, when there is one. */
  daysPerWeek: number | null
  attendance: { done: number; planned: number }
  /** The week before, when the plan covered it. */
  before: { done: number; planned: number } | null
  /** [day][exercise], in the plan's order. */
  entries: EntryFacts[][]
  /** The minutes of the last workouts of each day, newest first. */
  lengths: number[][]
  soreALot: boolean
  pains: PainFact[]
  byId: ReadonlyMap<string, MuscleInfo>
  /** The main muscles a set was added for in check-ins applied lately. */
  recentAdds: string[]
}

const round = (n: number) => Math.round(n * 10) / 10
const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`
const words = (id: string) => id.replaceAll('_', ' ')
/** "a and b", "a, b and c": two or more. */
const list = (items: string[]) => `${items.slice(0, -1).join(', ')} and ${items.at(-1)}`
const median = (values: number[]) => [...values].sort((a, b) => a - b)[values.length >> 1]
const low = (a: { done: number; planned: number }) => a.done < CHECKIN_RULES.lowAttendance * a.planned

/** A workout's best set as a one-rep max by the Epley formula; null with no weighted set with reps. */
function bestOneRepMax(e: Exposure, entry: PlanExercise, heavyLight: boolean): number | null {
  const around = CHECKIN_RULES.repsAround
  const inRange = (reps: number) => !heavyLight || (reps >= (entry.reps_min ?? 0) - around && reps <= (entry.reps_max ?? 0) + around)
  const values = working(e.sets).flatMap((s) => (s.weightKg && s.reps && s.durationS === null && inRange(s.reps) ? [oneRepMax(s.weightKg, s.reps)] : []))
  return values.length ? Math.max(...values) : null
}

/**
 * Whether a lift has stopped going up: the best estimated one-rep max of the last 28 days is not above the best of the 56
 * days before that, with at least 4 workouts in the first and 2 in the second. Workouts that say nothing about strength
 * are left out. Null when it is not stalled; else the two numbers.
 */
export function stall(exposures: Exposure[], today: string, entry: PlanExercise, heavyLight: boolean): { recent: number; earlier: number } | null {
  const s = CHECKIN_RULES.stall
  const split = addDays(today, 1 - s.recentDays)
  const from = addDays(split, -s.earlierDays)
  const counted = exposures.filter((e) => !e.away && e.day >= from && e.day <= today).flatMap((e) => {
    const best = bestOneRepMax(e, entry, heavyLight)
    return best === null ? [] : [{ day: e.day, best }]
  })
  const recent = counted.filter((e) => e.day >= split)
  const earlier = counted.filter((e) => e.day < split)
  if (recent.length < s.recentWorkouts || earlier.length < s.earlierWorkouts) return null
  const [now, before] = [Math.max(...recent.map((e) => e.best)), Math.max(...earlier.map((e) => e.best))]
  return now <= before && now >= before * s.comparable ? { recent: round(now), earlier: round(before) } : null
}

/** How far into the plan the last easier week was: weeks since it, or since the plan started. */
export const weeksWithoutEasier = (plan: StoredPlan, number: number) => number - Math.max(0, ...(plan.easier_weeks ?? []).filter((w) => w <= number))

/** The most minutes a day may take: the session length and a share more. Rounded, so 60 minutes and 15% is 69 and not 68.999. */
const sessionLimit = (minutes: number | null, over: number) => (minutes === null ? Infinity : Math.round(minutes * (1 + over) * 1e6) / 1e6)

const rank = (o: Option) => (o.kind === 'easier_week' ? 0 : o.kind === 'swap' && o.pain ? 1 : o.kind === 'fewer_days' ? 2 : o.kind === 'remove_set' ? 3 : o.kind === 'swap' ? 4 : o.kind === 'more_reps' ? 5 : 6)

/** The findings (sentences) and the options (allowed changes) for the week. */
export function checkin(input: CheckinInput): { findings: string[]; options: Option[] } {
  const { plan, entries, attendance, before } = input
  const planType: PlanTypeId = plan.plan_type
  const beginner = planType === 'beginner'
  const heavyLight = planType === 'heavy_light'
  const lowNow = low(attendance)
  const lowTwice = lowNow && before !== null && low(before)
  const findings: string[] = []
  const options: Option[] = []
  const at = (i: number, j: number) => ({ day: plan.days[i], e: plan.days[i].exercises[j], f: entries[i][j] })

  // ---- Findings that are about the week ----
  findings.push(`You did ${attendance.done} of ${plural(attendance.planned, 'workout')}.`)
  if (before) findings.push(`The week before, you did ${before.done} of ${plural(before.planned, 'workout')}.`)
  if (lowNow) findings.push('Repeat this week as it is.')
  const results = entries.flat().map((f) => f.result)
  const count = (r: string) => results.filter((x) => x === r).length
  const judged = count('beat') + count('met') + count('below')
  if (judged + count('skipped') > 0) {
    findings.push(`Results this week: ${count('beat')} beat the target, ${count('met')} on target, ${count('below')} below target, ${count('skipped')} skipped.`)
  }

  // ---- Per exercise ----
  const found = plan.days.map((day, i) => day.exercises.map((e, j) => (beginner ? null : stall(entries[i][j].exposures, input.today, e, heavyLight))))
  const stalled = entries.map((day, i) => day.map((f, j) => found[i][j] !== null || (beginner && f.cuts >= CHECKIN_RULES.cutsToStall)))
  plan.days.forEach((day, i) =>
    day.exercises.forEach((e, j) => {
      const f = entries[i][j]
      const stuck = found[i][j]
      if (beginner && stalled[i][j]) findings.push(`${e.name}: your weight went down ${f.cuts} times after missed workouts in the last ${CHECKIN_RULES.stall.recentDays / 7} weeks.`)
      if (stuck) findings.push(`${e.name}: your best estimated one-rep max is ${stuck.recent} kg over the last ${CHECKIN_RULES.stall.recentDays / 7} weeks, not above ${stuck.earlier} kg before.`)
      if (f.skipped >= CHECKIN_RULES.skippedWeeks) findings.push(`${e.name}: you skipped it in ${f.skipped} of the last ${CHECKIN_RULES.skippedOf} weeks you did ${day.name}.`)
      if (f.atTop) findings.push(`${e.name}: you reached ${e.reps_max} reps or more on every set, the top of its range.`)
    }),
  )
  if (input.soreALot) findings.push('Your muscles were very sore after a workout this week.')
  for (const p of input.pains) findings.push(`${p.joint} pain, ${p.label}, ${p.score} out of ${PAIN_RULES.scoreMax}${p.names.length ? ` (${p.names.join(', ')})` : ''}.`)
  const limit = input.sessionMinutes
  const long = plan.days.map((_, i) => {
    const lengths = input.lengths[i]
    const m = lengths.length === CHECKIN_RULES.longWorkouts ? median(lengths) : null
    return m !== null && m > sessionLimit(limit, CHECKIN_RULES.longOver) ? Math.round(m) : null
  })
  plan.days.forEach((day, i) => long[i] !== null && findings.push(`${day.name} took about ${long[i]} minutes, and you have ${limit}.`))
  const totals = weeklyMuscleSets(plan, input.byId)
  const over = new Set([...totals].filter(([, n]) => n > CHECKIN_RULES.maxHardSets).map(([m]) => m))
  for (const m of over) findings.push(`${words(m)} gets ${round(totals.get(m)!)} hard sets a week. The most we use is ${CHECKIN_RULES.maxHardSets}.`)
  const since = weeksWithoutEasier(plan, input.number)
  const lastEasier = (plan.easier_weeks ?? []).some((w) => w <= input.number)
  findings.push(`It is ${plural(since, 'week')} since ${lastEasier ? 'your last easier week' : 'the plan started'}.`)

  // ---- Options ----
  const nextNumber = input.number + 1
  const nextEasier = (plan.easier_weeks ?? []).includes(nextNumber)

  const signs = [
    judged > 0 && count('below') * CHECKIN_RULES.belowOneIn >= judged && `${count('below')} of ${plural(judged, 'exercise')} below target`,
    input.soreALot && 'your muscles were very sore',
    input.pains.length > 0 && 'you have a pain that is still there',
    since >= CHECKIN_RULES.weeksWithoutEasier && `it is ${since} weeks since an easier week`,
  ].filter((s): s is string => s !== false)
  const recentEasier = (plan.easier_weeks ?? []).some((w) => w > input.number - CHECKIN_RULES.easierLookback && w <= input.number)
  if (!beginner && nextNumber <= plan.weeks && !nextEasier && !recentEasier && signs.length >= CHECKIN_RULES.signsNeeded) {
    options.push({
      id: 'easier_week',
      kind: 'easier_week',
      before: { week: nextNumber, easier: false },
      after: { week: nextNumber, easier: true },
      title: 'Make next week easier: fewer sets, same weights',
      why: `${list(signs)}, so an easier week fits.`.replace(/^./, (c) => c.toUpperCase()),
    })
  }

  const now = input.daysPerWeek ?? plan.days.length
  const fit = Math.max(CHECKIN_RULES.minDays, attendance.done, before?.done ?? 0)
  if (lowTwice && fit < now) {
    options.push({
      id: 'fewer_days',
      kind: 'fewer_days',
      before: { days: now },
      after: { days: fit },
      title: `Train ${fit} days a week instead of ${now}`,
      why: `You did ${attendance.done} of ${plural(attendance.planned, 'workout')} this week and ${before!.done} of ${plural(before!.planned, 'workout')} the week before.`,
    })
  }

  const primary = (e: PlanExercise) => input.byId.get(e.exercise_id!)?.primaryMuscle ?? null
  const isPriority = (e: PlanExercise) => input.priority.includes(primary(e) ?? '')
  plan.days.forEach((day, i) => {
    // The last exercises of the day first, and never the muscles the person wants to bring up.
    const cut = day.exercises
      .map((_, j) => j)
      .reverse()
      .filter((j) => day.exercises[j].sets > CHECKIN_RULES.minSets && !isPriority(day.exercises[j]) && (long[i] !== null || over.has(primary(day.exercises[j]) ?? '')))
      .slice(0, CHECKIN_RULES.removePerDay)
    for (const j of cut) {
      const { e } = at(i, j)
      const why = long[i] !== null ? `${day.name} took about ${long[i]} minutes and you have ${limit}. One set less saves time.` : `${words(primary(e)!)} gets ${round(totals.get(primary(e)!)!)} hard sets a week. The most we use is ${CHECKIN_RULES.maxHardSets}.`
      options.push({ id: `remove_set:${i}-${j}`, kind: 'remove_set', day: i, exercise: j, name: e.name, dayName: day.name, before: { sets: e.sets }, after: { sets: e.sets - 1 }, title: `${e.name}: ${e.sets} → ${plural(e.sets - 1, 'set')}`, why })
    }
  })

  plan.days.forEach((day, i) =>
    day.exercises.forEach((e, j) => {
      const { f } = at(i, j)
      const reason = f.pain >= 4 ? 'pain' : stalled[i][j] ? 'stalled' : f.skipped >= CHECKIN_RULES.skippedWeeks ? 'skipped' : f.atTop ? 'top' : null
      if (reason === null) return
      const choices = f.choices(reason !== 'top')
      if (!choices.length) return
      const why = {
        pain: `You have a pain of ${f.pain} out of ${PAIN_RULES.scoreMax} on ${e.name}.`,
        stalled: `${e.name} has stopped going up.`,
        skipped: `You skipped ${e.name} in ${f.skipped} of the last ${CHECKIN_RULES.skippedOf} weeks.`,
        top: `You reached the top of the reps on ${e.name}.`,
      }[reason]
      options.push({ id: `swap:${i}-${j}`, kind: 'swap', day: i, exercise: j, name: e.name, dayName: day.name, before: { exercise: e.name }, after: null, title: `Swap ${e.name} for`, why, choices, pain: reason === 'pain' })
    }),
  )

  plan.days.forEach((day, i) =>
    day.exercises.forEach((e, j) => {
      if (!entries[i][j].atTop || e.reps_max! + CHECKIN_RULES.moreReps > CHECKIN_RULES.maxReps) return
      const [min, max] = [e.reps_min!, e.reps_max!]
      const to = [min + CHECKIN_RULES.moreReps, max + CHECKIN_RULES.moreReps]
      options.push({
        id: `more_reps:${i}-${j}`, kind: 'more_reps', day: i, exercise: j, name: e.name, dayName: day.name,
        before: { reps_min: min, reps_max: max }, after: { reps_min: to[0], reps_max: to[1] },
        title: `${e.name}: ${min}–${max} → ${to[0]}–${to[1]} reps`,
        why: `You reached ${max} reps or more on every set of ${e.name}.`,
      })
    }),
  )

  const addable = ['steady', 'heavy_light', 'build_up'].includes(planType) && !lowNow && !input.soreALot && !nextEasier && !input.keepMuscle
  if (addable) {
    plan.days.forEach((day, i) =>
      day.exercises.forEach((e, j) => {
        const { f } = at(i, j)
        const reason = planType === 'build_up' ? (f.result === 'met' || f.result === 'beat' ? 'built' : null) : stalled[i][j] ? 'stalled' : null
        if (reason === null || f.pain > 0 || e.sets >= CHECKIN_RULES.maxSets) return
        const muscles = muscleShares(input.byId.get(e.exercise_id!))
        if (muscles.some(([m, share]) => totals.get(m)! + share > CHECKIN_RULES.maxHardSets)) return
        const bigger = { ...day, exercises: day.exercises.map((x, k) => (k === j ? { ...x, sets: x.sets + 1 } : x)) }
        if (dayMinutes(bigger) > sessionLimit(limit, CHECKIN_RULES.sessionOver)) return
        const muscle = primary(e)
        if (planType !== 'build_up' && input.recentAdds.includes(muscle ?? '')) return
        options.push({
          id: `add_set:${i}-${j}`, kind: 'add_set', day: i, exercise: j, name: e.name, dayName: day.name, muscle,
          before: { sets: e.sets }, after: { sets: e.sets + 1 }, title: `${e.name}: ${e.sets} → ${plural(e.sets + 1, 'set')}`,
          why: reason === 'built' ? `You reached the target on ${e.name} this week.` : `${e.name} has stopped going up.`,
        })
      }),
    )
  }

  return { findings, options: options.map((o, k) => ({ o, k })).sort((a, b) => rank(a.o) - rank(b.o) || a.k - b.k).map(({ o }) => o).slice(0, CHECKIN_RULES.maxOptions) }
}

/** The summary when there is nothing to pick from, so no AI is asked. */
export function quietSummary(a: { done: number; planned: number }): string {
  const did = `${a.done} of ${plural(a.planned, 'workout')}`
  return low(a) ? `You did ${did}. Repeat this week as it is.` : `You did ${did} and nothing needs to change. Keep going with the plan.`
}
