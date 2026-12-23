/**
 * Targets that follow the person's training. Nothing adjusted is stored: the target of every planned exercise is worked
 * out each time, by folding the plan version and the Hevy history through fixed rules, oldest workout first. An edit or
 * deletion in Hevy therefore corrects itself. Only the person's undos are stored (plan_undos). No AI is involved.
 */
import { addDays, weekOf } from '../views.js'
import { assignSets, byTime, isSame, keyOf, matchWorkouts, repsAt, working, type DoneSet, type DoneWorkout, type PlanDay, type PlanExercise } from './sets.js'
import type { StoredPlan } from './plan.js'

/** Every number the rules use. They are estimates from the programming research, to be tuned with real use. */
export const RULES = {
  /** A miss twice in a row cuts the weight by this share (rounded down to whole steps), or by `beginnerMissCut` on a beginner plan. */
  missCut: 0.075,
  beginnerMissCut: 0.1,
  missesToCut: 2,
  /** Training lighter than the target twice in a row moves the target down to what was lifted. */
  lighterToDrop: 2,
  /** This many sets (or all planned, if fewer) show the target weight is wrong, even when planned sets were left out. */
  setsToMove: 2,
  /** A weight taken from what was lifted uses the sets within this share of the heaviest good one; lighter ones were build-up sets. */
  realSetShare: 0.8,
  /** A step over this share of the weight is too big a jump (5 to 7.5 kg): reps have to rise `bigStepExtraReps` above the top first. */
  bigStepShare: 0.1,
  bigStepExtraReps: 2,
  /** A step read from the weights the person has used has to be within this range; else it is the equipment's. */
  stepRange: [1, 5] as const,
  defaultStep: 2.5,
  kettlebellStep: 4,
  /** Weights and steps are kept on this grid, so there is no floating-point noise. */
  grid: 0.25,
  /** Timed work: seconds added after a good workout, from which time the longer step applies, and the most (times the planned time). */
  timedStep: 5,
  timedLongStep: 10,
  timedLongFrom: 60,
  timedMaxTimes: 2,
  timedMissCut: 0.1,
  timedGrid: 5,
  /** Strength blocks never raise a weight more than this above the written one. */
  blocksMaxRaise: 0.05,
  /** An easier week (the plan's easier_weeks) asks this share fewer sets at the same weight, reps and time. */
  easierWeekCut: 0.4,
  /** Missed work (missed.ts). */
  missedWork: { restS: 120, setS: 40, warmupS: 60, maxAdditionsWithoutSession: 2, maxAdditionsPerDay: 3 },
}

/** How the reason of a cut after misses starts, so the weekly check-in can tell it from other changes. */
export const MISS_START = 'You fell short of'

const WEEK_MS = 7 * 86_400_000

/** Position in the plan of the week starting on `weekStart` (a Monday): 1 is the week of the plan's start date. */
export const weekNumber = (plan: { starts_on: string }, weekStart: string) => Math.round((Date.parse(weekStart) - Date.parse(weekOf(plan.starts_on))) / WEEK_MS) + 1

/** Whether the plan marks this week (by its number) as an easier one. */
export const isEasier = (plan: StoredPlan, number: number) => plan.easier_weeks?.includes(number) === true

/** The sets asked in an easier week: the planned sets less the easier-week share, at least one. */
export const easierSets = (sets: number) => Math.max(1, Math.round(sets * (1 - RULES.easierWeekCut)))

/** The exercise with the sets asked that week: as written, or with the easier week's lower sets. */
export const inWeek = (e: PlanExercise, easier: boolean): PlanExercise => (easier ? { ...e, sets: easierSets(e.sets) } : e)

export interface Target { weight_kg?: number; reps_min?: number; reps_max?: number; duration_s?: number; reps_goal?: number }
export interface Catalogue { type: string | null; equipment: string | null; primary: string | null; secondary: string[] }
export interface WorkoutKey { sourceId: number; id: string; title: string | null; day: string; at: number }

export interface Change {
  /** Made from the plan day, the exercise and the workout, so it is the same every time it is worked out. */
  id: string
  exercise: string
  from: Target
  to: Target
  reason: string
  workout: WorkoutKey
  /** The person undid it: the target stays as it was before. */
  undone: boolean
}

export interface EntryFold {
  initial: Target
  final: Target
  /** Something to tell the person that is not a change. */
  note: string | null
  /** The target after each workout that counted, oldest first. */
  steps: { workout: DoneWorkout; after: Target }[]
  changes: Change[]
}

const defined = <T extends object>(o: T): T => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined)) as T

/** The target as the plan writes it. */
export const written = (e: PlanExercise): Target => defined({ weight_kg: e.weight_kg, reps_min: e.reps_min, reps_max: e.reps_max, duration_s: e.duration_s, reps_goal: e.reps_min })

const FIELDS = ['weight_kg', 'reps_min', 'reps_max', 'duration_s', 'reps_goal'] as const
export const sameTarget = (a: Target, b: Target) => FIELDS.every((f) => a[f] === b[f])

/** The entry as the plan writes it, with this target's numbers in it. */
export const withTarget = (e: PlanExercise, t: Target): PlanExercise => defined({ ...e, weight_kg: t.weight_kg, reps_min: t.reps_min, reps_max: t.reps_max, duration_s: t.duration_s })

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
const on = (day: string) => `${Number(day.slice(8))} ${MONTHS[Number(day.slice(5, 7)) - 1]}`
const clean = (n: number) => Math.round(n * 100) / 100
const kg = (s: DoneSet) => s.weightKg ?? 0
const reps = (s: DoneSet) => s.reps ?? 0
const secs = (s: DoneSet) => s.durationS ?? 0
const heaviest = (values: number[], n: number) => [...values].sort((a, b) => b - a)[n - 1]
const kgText = (w: number) => `${clean(w)} kg`
const setsOf = (n: number) => `${n} ${n === 1 ? 'set' : 'sets'}`

/** "3 sets of 8–10 at 60 kg": the n best amounts, with the weight when there is one. */
function did(amounts: number[], unit: string, weight?: number) {
  const lo = Math.min(...amounts)
  const hi = Math.max(...amounts)
  return `${setsOf(amounts.length)} of ${lo === hi ? lo : `${lo}–${hi}`}${unit}${weight ? ` at ${kgText(weight)}` : ''}`
}

/** "3 sets of 12 at 60 kg", or each set when their weights differ, so the sentence only says what was really done. */
function didSets(sets: DoneSet[]) {
  const same = sets.every((s) => kg(s) === kg(sets[0]))
  return same ? did(sets.map(reps), '', kg(sets[0])) : sets.map((s) => `${kgText(kg(s))} × ${reps(s)}`).join(', ')
}

/** The heaviest sets, at most n, without the build-up sets far below them. */
function realSets(sets: DoneSet[], n: number) {
  const sorted = [...sets].sort((a, b) => kg(b) - kg(a))
  return sorted.filter((s) => kg(s) >= kg(sorted[0]) * RULES.realSetShare).slice(0, n)
}

interface State { target: Target; misses: number; lighter: number; note: string | null }
interface Next extends State { reason: string }

/** What one exposure needs to know about its entry. */
interface Entry {
  planned: PlanExercise
  /** The weight and step grid of this exercise. */
  step: number
  assisted: boolean
  planType: string
}

const stay = (st: State, extra: Partial<State> = {}): Next => ({ ...st, reason: '', ...extra })

/** Timed work: more time after a good workout, less after two misses. */
function timed(st: State, sets: DoneSet[], e: Entry, day: string): Next {
  const { target: t } = st
  const time = t.duration_s!
  const N = e.planned.sets
  const heavy = (s: DoneSet) => t.weight_kg === undefined || kg(s) >= t.weight_kg
  const good = sets.filter((s) => heavy(s) && secs(s) >= time)
  if (good.length >= N) {
    const best = good.map(secs).sort((a, b) => b - a).slice(0, N)
    const next = Math.min(e.planned.duration_s! * RULES.timedMaxTimes, time + (time >= RULES.timedLongFrom ? RULES.timedLongStep : RULES.timedStep))
    if (next <= time) return stay(st, { misses: 0, lighter: 0, note: null })
    return {
      target: { ...t, duration_s: next }, misses: 0, lighter: 0, note: null,
      reason: `You did ${did(best, ' s')} on ${on(day)}, so go up to ${next} s.`,
    }
  }
  if (!sets.some((s) => heavy(s) && secs(s) < time)) return stay(st)
  const misses = st.misses + 1
  if (misses < RULES.missesToCut) return stay(st, { misses, lighter: 0 })
  const cut = Math.max(RULES.timedGrid, Math.floor((time * (1 - RULES.timedMissCut)) / RULES.timedGrid) * RULES.timedGrid)
  return {
    target: { ...t, duration_s: Math.min(cut, time) }, misses: 0, lighter: 0, note: null,
    reason: `${MISS_START} ${time} s in ${RULES.missesToCut} workouts in a row (latest ${on(day)}), so go down to ${Math.min(cut, time)} s.`,
  }
}

/** Reps only: bodyweight work, or assisted work where Hevy's weight is the help and the weight is never changed. */
function repsOnly(st: State, sets: DoneSet[], e: Entry, day: string): Next {
  const { target: t } = st
  const [min, max] = [t.reps_min!, t.reps_max!]
  const N = e.planned.sets
  // Assisted: less help is harder, so the target weight is the most help allowed.
  const ok = (s: DoneSet) => !e.assisted || t.weight_kg === undefined || kg(s) <= t.weight_kg
  const good = sets.filter((s) => ok(s) && reps(s) >= min)
  if (good.length >= N) {
    const best = good.map(reps).sort((a, b) => b - a).slice(0, N)
    const goal = Math.min(max, best[N - 1] + 1)
    const note = best[N - 1] >= max ? `You did ${max} or more reps on all ${setsOf(N)} on ${on(day)}. Your weekly check-in can make this exercise harder.` : null
    if (goal === t.reps_goal) return stay(st, { misses: 0, lighter: 0, note })
    return { target: { ...t, reps_goal: goal }, misses: 0, lighter: 0, note, reason: `You did ${did(best, '')} on ${on(day)}, so aim for ${goal} reps next time.` }
  }
  if (!sets.some((s) => ok(s) && reps(s) < min)) return stay(st)
  const misses = st.misses + 1
  if (misses < RULES.missesToCut) return stay(st, { misses, lighter: 0 })
  // Nothing to cut: the aim goes back to the bottom of the range.
  if (t.reps_goal === min) return stay(st, { misses: 0, lighter: 0 })
  return {
    target: { ...t, reps_goal: min }, misses: 0, lighter: 0, note: null,
    reason: `${MISS_START} ${min} reps in ${RULES.missesToCut} workouts in a row (latest ${on(day)}), so aim for ${min} reps again.`,
  }
}

/** The weight cut after two misses: a share of it, in whole steps, at least one, and never to 0. Null when nothing can be cut. */
function cut(weight: number, e: Entry): number | null {
  if (weight - e.step <= 0) return null
  const share = e.planType === 'beginner' ? RULES.beginnerMissCut : RULES.missCut
  const steps = Math.max(1, Math.floor((weight * share) / e.step + 1e-9))
  return clean(weight - steps * e.step)
}

/** Weighted work, the main case. */
function weighted(st: State, sets: DoneSet[], e: Entry, day: string): Next {
  const { target: t } = st
  const [W, min, max] = [t.weight_kg!, t.reps_min!, t.reps_max!]
  const N = e.planned.sets
  const reached = sets.filter((s) => reps(s) >= min)
  // Blocks: the written weight is a ceiling (plus a little), however strong the workout was.
  const ceiling = e.planType === 'blocks' && e.planned.weight_kg !== undefined ? Math.floor((e.planned.weight_kg * (1 + RULES.blocksMaxRaise)) / RULES.grid) * RULES.grid : Infinity
  // Over the ceiling, the most whole steps that fit under it, so the weight is one the person can load.
  const lift = (w: number) => (w <= ceiling ? w : clean(W + Math.max(0, Math.floor((ceiling - W) / e.step)) * e.step))

  // 1. Moved up: enough sets reached the minimum above the target weight.
  const above = reached.filter((s) => kg(s) > W)
  const moved = above.length >= N ? clean(heaviest(above.map(kg), N)) : null
  const w = moved ?? W
  // A heavier set with fewer reps counts as the reps it is worth at this weight.
  const good = sets.filter((s) => kg(s) >= w && repsAt(s, w) >= min)
  if (good.length >= N) {
    const best = [...good].sort((a, b) => repsAt(b, w) - repsAt(a, w)).slice(0, N)
    const lowest = repsAt(best[N - 1], w)
    // A step over a tenth of the weight is a big jump: the reps rise past the top first.
    const big = e.step > RULES.bigStepShare * w
    const top = max + (big ? RULES.bigStepExtraReps : 0)
    const base = moved === null ? W : lift(moved)
    // 2. Top of the range at this weight: add a step. 3. Met: aim one rep higher; a beginner adds a step already.
    const raise = lowest >= top || (e.planType === 'beginner' && moved === null && !big)
    const weight = raise ? Math.max(base, lift(clean(base + e.step))) : base
    // A new weight starts again at the bottom of the range, unless it was only the weight the person already lifted.
    const goal = raise && weight > W ? min : Math.min(top, lowest + 1)
    const did_ = `You did ${didSets(best)} on ${on(day)}`
    let reason = ''
    if (weight > W && raise) reason = `${did_}, so go up to ${kgText(weight)}.`
    else if (weight > W) reason = `${did_}, above your ${kgText(W)} target, so the target is now ${kgText(weight)}.`
    else if (goal !== t.reps_goal) reason = `${did_}, so aim for ${goal} reps next time.`
    return { target: { ...t, weight_kg: weight, reps_goal: goal }, misses: 0, lighter: 0, note: null, reason }
  }

  // Sets were left out, but the ones done were all above the target: it is too light, whatever the number of sets.
  const few = Math.min(N, RULES.setsToMove)
  if (above.length >= few) {
    const best = [...above].sort((a, b) => kg(b) - kg(a)).slice(0, few)
    const weight = lift(clean(kg(best[few - 1])))
    if (weight > W) {
      const reason = `You did ${didSets(best)} on ${on(day)}, above your ${kgText(W)} target, so the target is now ${kgText(weight)}.`
      return { target: { ...t, weight_kg: weight, reps_goal: min }, misses: 0, lighter: 0, note: null, reason }
    }
  }

  // 4. Missed: short on reps at the target weight, with nothing lighter to blame.
  const failed = sets.filter((s) => kg(s) >= W && kg(s) < W + e.step && repsAt(s, W) < min)
  if (failed.length) {
    const misses = st.misses + 1
    if (misses < RULES.missesToCut) return stay(st, { misses, lighter: 0 })
    const lower = cut(W, e)
    if (lower === null) return stay(st, { misses: 0, lighter: 0 })
    return {
      target: { ...t, weight_kg: lower, reps_goal: min }, misses: 0, lighter: 0, note: null,
      reason: `${MISS_START} ${min} reps at ${kgText(W)} in ${RULES.missesToCut} workouts in a row (latest ${on(day)}), so go down to ${kgText(lower)}.`,
    }
  }

  // 5. Lighter: nothing at the target weight, but good sets below it.
  const lighter = reached.filter((s) => kg(s) > 0 && kg(s) < W)
  if (!sets.some((s) => kg(s) >= W) && lighter.length >= few) {
    const count = st.lighter + 1
    if (count < RULES.lighterToDrop) return stay(st, { lighter: count, misses: 0 })
    const best = realSets(lighter, N)
    const to = clean(kg(best[best.length - 1]))
    return {
      target: { ...t, weight_kg: to, reps_goal: min }, misses: 0, lighter: 0, note: null,
      reason: `You trained lighter than ${kgText(W)} in ${RULES.lighterToDrop} workouts in a row (latest ${on(day)}: ${didSets(best)}), so the target is now ${kgText(to)}.`,
    }
  }
  // 6. Incomplete: repeat, and count nothing.
  return stay(st)
}

/** A target with no weight: take it from the workout when the sets have weight, else it is bodyweight work. */
function evaluate(st: State, sets: DoneSet[], e: Entry, day: string): Next {
  const { target: t } = st
  if (t.duration_s !== undefined) return timed(st, sets, e, day)
  if (e.assisted || (t.weight_kg === undefined && !sets.some((s) => kg(s) > 0))) return repsOnly(st, sets, e, day)
  if (t.weight_kg !== undefined) return weighted(st, sets, e, day)
  // Too few reps everywhere: wait for the next workout.
  const best = realSets(sets.filter((s) => kg(s) > 0 && reps(s) >= t.reps_min!), e.planned.sets)
  if (!best.length) return stay(st)
  return {
    target: { ...t, weight_kg: clean(kg(best[best.length - 1])) }, misses: 0, lighter: 0, note: null,
    reason: `Set from your last workout: ${didSets(best)} on ${on(day)}.`,
  }
}

/** The smallest gap between distinct weights, within the sensible range; null when there is none. */
function smallestGap(weights: number[]): number | null {
  const used = [...new Set(weights.filter((v) => v > 0).map(clean))].sort((a, b) => a - b)
  const [low, high] = RULES.stepRange
  const gap = Math.min(...used.slice(1).map((v, i) => clean(v - used[i])))
  // Rounded down, so a step never asks for slightly more than the next weight on the rack.
  return gap >= low && gap <= high ? Math.floor(gap / RULES.grid) * RULES.grid : null
}

/**
 * The smallest weight jump for an exercise. Any small gap between weights used shows that jump exists. A gap bigger than
 * the equipment's usual step counts only between the heaviest sets of different workouts (a coarse machine stack):
 * build-up sets of 50, 55 and 60 kg in one workout do not mean the weight can only go up by 5.
 */
export function stepFor(planned: PlanExercise, history: DoneWorkout[], info: Catalogue | undefined): number {
  const usual = info?.equipment === 'kettlebell' ? RULES.kettlebellStep : RULES.defaultStep
  const sessions = history.map((w) => w.exercises.filter((x) => isSame(planned, x)).flatMap((x) => working(x.sets).map(kg)))
  const any = smallestGap(sessions.flat())
  if (any !== null && any <= usual) return any
  return smallestGap(sessions.map((weights) => Math.max(0, ...weights))) ?? usual
}

export const isAssisted = (info: Catalogue | undefined) => info?.type?.startsWith('bodyweight_assisted') === true

export interface FoldInput {
  plan: StoredPlan
  version: number
  /** When the version was saved (ms). */
  createdAt: number
  /** Every Hevy workout, any order. */
  workouts: DoneWorkout[]
  catalogue: ReadonlyMap<string, Catalogue>
  /** Ids of changes the person undid. */
  undone: ReadonlySet<string>
  /** `${exercise key}|${source}|${workout}` of exposures made under a pain choice (lighter, left out, first time back): they count for nothing. */
  skip?: ReadonlySet<string>
  /** `${source}|${workout}` of workouts done under "make today easier": they count for nothing, like the pain skips, for every exercise. */
  eased?: ReadonlySet<string>
}

const differs = (a: PlanExercise, b: PlanExercise) => a.reps_min !== b.reps_min || a.reps_max !== b.reps_max || a.weight_kg !== b.weight_kg || a.duration_s !== b.duration_s

/** Which workout belongs to which plan day, week by week, as the week view matches them. */
function matchAll(plan: StoredPlan, workouts: DoneWorkout[]): Map<DoneWorkout, number> {
  const weeks = new Map<string, DoneWorkout[]>()
  for (const w of workouts.filter((x) => x.day >= plan.starts_on)) weeks.set(weekOf(w.day), [...(weeks.get(weekOf(w.day)) ?? []), w])
  return new Map([...weeks.values()].flatMap((week) => [...matchWorkouts(plan.days, week).matched].map(([index, w]) => [w, index] as const)))
}

/**
 * The target of every planned exercise, as `[day][exercise]`. A version counts the workouts after it was saved (the
 * first one, those from its start date), because a new version states new targets; a plan that has ended changes nothing.
 * A version that starts on a later week (`from_week`) counts the same way, from when it was saved: a workout done after
 * saving but before that week, while the older version is still in force, moves the targets of both versions. That is
 * right: the person did the work, and the newer version should start from where they are.
 */
export function foldPlan({ plan, version, createdAt, workouts, catalogue, undone, skip, eased }: FoldInput): EntryFold[][] {
  const ordered = [...workouts].sort(byTime)
  const end = addDays(weekOf(plan.starts_on), 7 * plan.weeks)
  // A workout of an easier week says nothing about the targets: no step up, no miss and no lighter work, whatever was done.
  // Nor does a workout done under "make today easier": it was asked less than the target.
  const counted = ordered.filter((w) => w.day >= plan.starts_on && w.day < end && (version === 1 || w.at > createdAt) && !isEasier(plan, weekNumber(plan, weekOf(w.day))) && !eased?.has(`${w.sourceId}|${w.id}`))
  const all = plan.days.flatMap((d, i) => d.exercises.map((e, j) => ({ e, i, j })))
  // The same exercise written with different targets, or heavy and light days, needs each workout given to its own day.
  const split = (e: PlanExercise) => plan.plan_type === 'heavy_light' || all.some((o) => keyOf(o.e) === keyOf(e) && differs(o.e, e))
  const own = all.some(({ e }) => split(e)) ? matchAll(plan, ordered) : null

  return plan.days.map((day: PlanDay, i) =>
    day.exercises.map((planned, j): EntryFold => {
      const info = planned.exercise_id === undefined ? undefined : catalogue.get(planned.exercise_id)
      const e: Entry = { planned, step: stepFor(planned, ordered, info), assisted: isAssisted(info), planType: plan.plan_type }
      const matched = split(planned)
      const exposures = counted.flatMap((workout) => {
        if (matched && own!.get(workout) !== i) return []
        // Trained lighter, or after time away, because of pain: not a miss and not a sign of training lighter.
        if (skip?.has(`${keyOf(planned)}|${workout.sourceId}|${workout.id}`)) return []
        const sets = matched ? assignSets(day, workout).sets[j] : working(workout.exercises.filter((x) => isSame(planned, x)).flatMap((x) => x.sets))
        return sets.length ? [{ workout, sets }] : []
      })

      const initial = written(planned)
      let state: State = { target: initial, misses: 0, lighter: 0, note: null }
      const steps: EntryFold['steps'] = []
      const changes: Change[] = []
      for (const { workout, sets } of exposures) {
        const next = evaluate(state, sets, e, workout.day)
        if (!sameTarget(next.target, state.target)) {
          const id = `d${i}-e${j}-${workout.sourceId}-${workout.id}`
          const isUndone = undone.has(id)
          changes.push({ id, exercise: planned.name, from: state.target, to: next.target, reason: next.reason, workout: { sourceId: workout.sourceId, id: workout.id, title: workout.title, day: workout.day, at: workout.at }, undone: isUndone })
          // An undone change leaves the target where it was; the workout still counts for the rest.
          if (isUndone) next.target = state.target
        }
        state = next
        steps.push({ workout, after: state.target })
      }
      return { initial, final: state.target, note: state.note, steps, changes }
    }),
  )
}

/** The target in force just before a workout: after the last counted workout that came before it. */
export function targetBefore(fold: EntryFold, workout: DoneWorkout): Target {
  const before = fold.steps.filter((s) => byTime(s.workout, workout) < 0)
  return before.length ? before[before.length - 1].after : fold.initial
}
