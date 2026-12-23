/**
 * The recovery score: a 0 to 100 number for today from last night's sleep, last night's heart rate and recent lifting, each
 * against the person's own usual. Pure functions of plain data (recovery-facts.ts reads the data). The research prefers
 * separate signals to one score, so every part is always listed with its own sentence. This is an estimate for training,
 * never medical advice, and no AI is involved.
 */
import { addDays } from '../views.js'
import { doneKey, shortDay } from './pain.js'
import { byTime, oneRepMax, working, type DoneExercise, type DoneWorkout } from './sets.js'

/** Every number the score uses. Estimates, to be tuned with real use. A part of 70 means "usual for you". */
export const RECOVERY_RULES = {
  usual: 70,
  /** How much each part counts; the weights of the parts that are present are rescaled to add up to 1. */
  weights: { sleep: 40, heart: 30, lifting: 30 },
  /** The usual is the median of the nights in the days before today, and needs this many of them. */
  nights: { baselineDays: 28, needed: 7 },
  /** Points per hour slept more or less than usual. Six hours or less is capped, even for someone who usually sleeps that little. */
  sleep: { perHourMore: 15, perHourLess: 20, shortHours: 6, shortMax: 50, sameMinutes: 15 },
  /** The night's resting heart rate is this percentile of the readings during sleep, from a source that has readings for at least `coverage` of the sleep. */
  heart: { percentile: 0.1, coverage: 0.5, perBpmAbove: 6, perBpmBelow: 4 },
  /** The last `workouts` workouts of the last `recentDays` days, each lift against its own usual from `baselineDays` before. */
  lifting: { workouts: 2, recentDays: 7, baselineDays: 56, baselineNeeded: 3, pairsNeeded: 3, clampPercent: 15, perPercentUp: 4, perPercentDown: 5, maxReps: 12 },
  /** A score needs this many parts, one of them sleep or heart. */
  partsNeeded: 2,
  /** Under `low` is low; from `high` is high. */
  low: 50,
  high: 85,
  /** A part under `lowerBelow` lowers the score, over `higherAbove` raises it, between is as usual. */
  effect: { lowerBelow: 65, higherAbove: 75 },
  /** What "Make today easier" does, for today only: a third fewer sets (none cut again in an easier week) and weights about 5% lower. A weight stays when one step is more than `weightMax` of it (10 to 7.5 kg is not "slightly lighter"). */
  ease: { setsCut: 1 / 3, weightCut: 0.05, weightMax: 0.1 },
}

const R = RECOVERY_RULES

export type PartId = 'sleep' | 'heart' | 'lifting'
export type Effect = 'lower' | 'usual' | 'higher'
export type Level = 'low' | 'normal' | 'high'

export interface Part {
  id: PartId
  label: string
  /** Null when the part could not be worked out. */
  effect: Effect | null
  /** One plain sentence with the real numbers, or why the part is missing. */
  text: string
  /** 0 to 100, 70 is usual; null when missing. */
  value: number | null
}

export interface Recovery {
  /** Null when there are too few parts. */
  score: number | null
  level: Level | null
  /** The part that pulls the score down most first, then the others, and the missing ones last. */
  parts: Part[]
}

export interface RecoveryInput {
  sleep: {
    /** Hours asleep last night; null when there is no night that ended today. */
    hours: number | null
    /** The newest night there is, when last night has none; null when there never was one. */
    latest: string | null
    /** Hours asleep on the baseline nights of the same source as last night. */
    usual: number[]
  }
  heart: {
    /** The resting heart rate of last night (bpm); null when it cannot be told. */
    night: number | null
    /** Why not: no sleep to look in, no readings at all, or readings for too little of it. */
    why: 'sleep' | 'none' | 'little'
    /** The same measure on the baseline nights of the same source. */
    usual: number[]
  }
  lifting: {
    /** How many of the last workouts there are in the last 7 days (at most 2). */
    recent: number
    /** The clamped percent difference of each (exercise, workout) pair that had enough history. */
    percents: number[]
  }
}

const clamp = (n: number) => Math.min(100, Math.max(0, n))

/** A real median: the mean of the two in the middle when there is an even number. */
export function median(values: number[]): number {
  const sorted = [...values].sort((a, b) => a - b)
  const mid = sorted.length >> 1
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2
}

/** "5 h 10 min", "6 h", "45 min": rounded to whole minutes first, so 59.6 minutes is "1 h" and never "1 h 60 min". */
export function duration(hours: number): string {
  const total = Math.round(hours * 60)
  const [h, m] = [Math.floor(total / 60), total % 60]
  return h === 0 ? `${m} min` : m === 0 ? `${h} h` : `${h} h ${m} min`
}

const effectOf = (value: number): Effect => (value < R.effect.lowerBelow ? 'lower' : value > R.effect.higherAbove ? 'higher' : 'usual')
const present = (id: PartId, label: string, text: string, value: number): Part => ({ id, label, effect: effectOf(value), text, value })
const missing = (id: PartId, label: string, text: string): Part => ({ id, label, effect: null, text, value: null })
const needs = (what: string, have: number) => `Needs ${R.nights.needed} nights ${what}to know your usual. It has ${have}.`

function sleepPart({ hours, latest, usual }: RecoveryInput['sleep']): Part {
  const label = 'Sleep'
  if (hours === null) return missing('sleep', label, latest ? `No sleep for last night yet. The last night here is ${shortDay(latest)}.` : 'No sleep recorded yet.')
  if (usual.length < R.nights.needed) return missing('sleep', label, needs('', usual.length))
  const s = R.sleep
  const diff = hours - median(usual)
  const raw = R.usual + (diff >= 0 ? s.perHourMore : s.perHourLess) * diff
  // Short sleep is short sleep, however little the person usually gets.
  const value = clamp(hours <= s.shortHours ? Math.min(raw, s.shortMax) : raw)
  const same = Math.abs(diff) * 60 < s.sameMinutes
  const text = `You slept ${duration(hours)}, ${same ? 'about the same as usual' : `${duration(Math.abs(diff))} ${diff > 0 ? 'more' : 'less'} than usual`}.`
  return present('sleep', label, text, value)
}

function heartPart({ night, why, usual }: RecoveryInput['heart']): Part {
  const label = 'Overnight heart rate'
  if (night === null) {
    const reasons = { sleep: 'No sleep for last night yet, so there is no night to read your heart rate in.', none: 'No heart-rate data for last night.', little: `Too little heart-rate data for last night. It needs readings for ${R.heart.coverage * 100}% of your sleep.` }
    return missing('heart', label, reasons[why])
  }
  if (usual.length < R.nights.needed) return missing('heart', label, needs('of heart rate ', usual.length))
  const h = R.heart
  const diff = night - median(usual)
  const value = clamp(R.usual - (diff > 0 ? h.perBpmAbove : h.perBpmBelow) * diff)
  const bpm = Math.round(diff)
  return present('heart', label, `Your overnight heart rate was ${Math.round(night)}, ${bpm === 0 ? 'about the same as usual' : `${Math.abs(bpm)} ${bpm > 0 ? 'higher' : 'lower'} than usual`}.`, value)
}

function liftingPart({ recent, percents }: RecoveryInput['lifting']): Part {
  const label = 'Recent lifting'
  const l = R.lifting
  if (recent === 0) return missing('lifting', label, `No workout in the last ${l.recentDays} days.`)
  if (percents.length < l.pairsNeeded) {
    return missing('lifting', label, `Too little lifting history to compare. Needs ${l.pairsNeeded} exercises with ${l.baselineNeeded} earlier workouts each. It has ${percents.length}.`)
  }
  const percent = median(percents)
  const value = clamp(R.usual + (percent > 0 ? l.perPercentUp : l.perPercentDown) * percent)
  const whole = Math.round(percent)
  const last = recent === 1 ? 'Your last workout was' : `Your last ${recent} workouts were`
  return present('lifting', label, `${last} ${whole === 0 ? 'about the same as usual' : `${Math.abs(whole)}% ${whole > 0 ? 'above' : 'below'} your usual`}.`, value)
}

/** The score, its level and the parts, from the facts of one day. */
export function recovery(input: RecoveryInput): Recovery {
  const all = [sleepPart(input.sleep), heartPart(input.heart), liftingPart(input.lifting)]
  const have = all.filter((p) => p.value !== null)
  // Lifting alone says nothing about today.
  const enough = have.length >= R.partsNeeded && have.some((p) => p.id !== 'lifting')
  const weight = (p: Part) => R.weights[p.id]
  const total = have.reduce((n, p) => n + weight(p), 0)
  const score = enough ? Math.round(have.reduce((n, p) => n + weight(p) * p.value!, 0) / total) : null
  // What pulls the score down most comes first; the sort is stable, so ties keep the order sleep, heart, lifting.
  const pull = (p: Part) => weight(p) * (R.usual - p.value!)
  const parts = [...have.sort((a, b) => pull(b) - pull(a)), ...all.filter((p) => p.value === null)]
  return { score, level: score === null ? null : score < R.low ? 'low' : score >= R.high ? 'high' : 'normal', parts }
}

// ---- Lifting ----

export interface LiftingFacts {
  /** The Hevy workouts of the last 63 days before `day`, any order. */
  workouts: DoneWorkout[]
  /** Today: workouts on it or after it are never looked at. */
  day: string
  /** This exercise of this workout says nothing about strength: an easier week, lighter or first time back after pain, or made easier here. */
  left: (w: DoneWorkout, x: DoneExercise) => boolean
  assisted: (x: DoneExercise) => boolean
}

/** The best estimated one-rep max (Epley) of each exercise of a workout: working sets with weight and reps, not timed, 12 reps or fewer. */
function bests(w: DoneWorkout, { left, assisted }: LiftingFacts): Map<string, number> {
  const out = new Map<string, number>()
  for (const x of w.exercises) {
    if (left(w, x) || assisted(x)) continue
    for (const s of working(x.sets)) {
      if (!s.weightKg || !s.reps || s.durationS !== null || s.reps > R.lifting.maxReps) continue
      out.set(doneKey(x), Math.max(out.get(doneKey(x)) ?? 0, oneRepMax(s.weightKg, s.reps)))
    }
  }
  return out
}

/**
 * How the last two workouts of the last 7 days compare with the person's usual: for each exercise in them, its best one-rep
 * max against the median of its best in each workout of the 56 days before that workout (at least 3), as a percent clamped
 * to 15 either way.
 */
export function liftingFacts(facts: LiftingFacts): RecoveryInput['lifting'] {
  const l = R.lifting
  const first = addDays(facts.day, -l.recentDays)
  const recent = facts.workouts.filter((w) => w.day >= first && w.day < facts.day).sort(byTime).slice(-l.workouts)
  const percents: number[] = []
  for (const w of recent) {
    const earlier = facts.workouts.filter((o) => byTime(o, w) < 0 && o.day >= addDays(w.day, -l.baselineDays)).map((o) => bests(o, facts))
    for (const [key, best] of bests(w, facts)) {
      const usual = earlier.flatMap((b) => b.get(key) ?? [])
      if (usual.length < l.baselineNeeded) continue
      const base = median(usual)
      percents.push(Math.max(-l.clampPercent, Math.min(l.clampPercent, ((best - base) / base) * 100)))
    }
  }
  return { recent: recent.length, percents }
}
