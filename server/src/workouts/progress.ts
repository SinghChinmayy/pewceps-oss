/**
 * How the plan went: a week's Hevy workouts matched to the plan's days, each done day's exercises judged against the
 * target that was in force that day, the targets for the days to come, and the work that was missed. The matching,
 * judging, targets and fitting are pure functions of plain data (sets.ts, targets.ts, missed.ts), so they can be
 * tested without a database; this file reads the data and puts them together.
 */
import type { Queryable } from '../db.js'
import { getTimeZone } from '../settings.js'
import { addDays, localStamp, today as localToday, weekOf, workoutFromRow } from '../views.js'
import { fitMissed, inOrder, type Dropped, type Fitted } from './missed.js'
import { adjustmentReason, adjustments, lighten, mostCareful, noFacts, PAIN_RULES, resolve, type Adjustment, type DayOutline, type PainFacts, type Prescription, type Resolved } from './pain.js'
import { readPain } from './pain-store.js'
import type { PlanTypeId } from './plan-types.js'
import type { StoredPlan } from './plan.js'
import { FIELDS, isRelevant, readPreferences } from './preferences.js'
import { easeExercise } from './recovery-ease.js'
import { readEased, type RecoveryRow } from './recovery-store.js'
import { assignSets, byTime, keyOf, matchWorkouts, repsAt, WEEKDAYS, working, isSame, type DoneSet, type DoneWorkout, type PlanDay, type PlanExercise } from './sets.js'
import { foldPlan, inWeek, isAssisted, isEasier, sameTarget, stepFor, targetBefore, weekNumber, withTarget, type Catalogue, type Change, type EntryFold, type Target } from './targets.js'

export { matchWorkouts }
export type { DoneExercise, DoneSet, DoneWorkout, PlanDay, PlanExercise } from './sets.js'

export type Status = 'done' | 'missed' | 'upcoming' | 'not_started'

/** A day with no weekday can be done any day of its week, so it is missed only once the week is over. */
export function dayStatus(opts: { done: boolean; weekday?: string; weekStart: string; today: string; startsOn: string }): Status {
  const { weekday, weekStart, today, startsOn } = opts
  const weekEnd = addDays(weekStart, 6)
  if (opts.done) return 'done'
  if (weekEnd < startsOn) return 'not_started'
  const date = weekday ? addDays(weekStart, WEEKDAYS.indexOf(weekday)) : null
  if (date !== null && date < startsOn) return 'not_started'
  return weekEnd < today || (date !== null && date < today) ? 'missed' : 'upcoming'
}

export type Result = 'beat' | 'met' | 'below' | 'skipped'

/**
 * Whether the working sets reached the target. A set counts when it reaches the minimum reps (or time) at the target
 * weight or more; a missing weight counts as 0, and a heavier set counts as the reps it is worth at the target weight. Beat: the planned number of sets reached the top of the range (or went
 * longer) at the target weight, or reached the minimum above the target weight. For assisted exercises Hevy's weight is
 * the help, so less is harder: a set counts at the target weight or less, and beats it with less.
 */
export function judge(planned: PlanExercise, sets: DoneSet[], assisted = false): Result {
  if (!sets.length) return 'skipped'
  const timed = planned.duration_s !== undefined
  const weight = planned.weight_kg
  const amount = (s: DoneSet) => (timed ? s.durationS ?? 0 : assisted ? s.reps ?? 0 : repsAt(s, weight ?? 0))
  // Heavier is harder, except when the weight is help.
  const sign = assisted ? -1 : 1
  const load = (s: DoneSet) => sign * (s.weightKg ?? 0)
  const heavy = (s: DoneSet) => weight === undefined || load(s) >= sign * weight
  const min = timed ? planned.duration_s! : planned.reps_min!
  const enough = (f: (s: DoneSet) => boolean) => sets.filter(f).length >= planned.sets
  if (!enough((s) => amount(s) >= min && heavy(s))) return 'below'
  const top = (s: DoneSet) => (timed ? amount(s) > min : amount(s) >= planned.reps_max!)
  const above = (s: DoneSet) => weight !== undefined && amount(s) >= min && load(s) > sign * weight
  return enough((s) => top(s) && heavy(s)) || enough(above) ? 'beat' : 'met'
}

export interface ExerciseResult { exercise: PlanExercise; result: Result; sets: DoneSet[] }
export interface AddedExercise { name: string; sets: DoneSet[] }

/**
 * Each planned exercise of a done day against what was done, judged against `targets` (what was in force that day;
 * the plan as written by default). An exercise that appears twice, in the plan or in the workout, has its sets
 * combined in order and handed to the planned entries in turn (the last takes what is left).
 */
export function judgeDay(
  day: PlanDay,
  workout: DoneWorkout,
  targets: PlanExercise[] = day.exercises,
  assisted: (e: PlanExercise) => boolean = () => false,
): { exercises: ExerciseResult[]; added: AddedExercise[] } {
  const { sets, added } = assignSets(day, workout)
  return { exercises: day.exercises.map((exercise, j) => ({ exercise, result: judge(targets[j], sets[j], assisted(exercise)), sets: sets[j] })), added }
}

export const isRealDay = (v: string) => /^\d{4}-\d{2}-\d{2}$/.test(v) && new Date(`${v}T00:00:00Z`).toJSON()?.startsWith(v) === true

export interface WorkoutRef { sourceId: number; id: string; title: string | null; day: string; start: string }
/** A change of target, with the workout that caused it. */
export type ChangeView = Omit<Change, 'workout'> & { workout: WorkoutRef }

export interface ExerciseProgress {
  /** As the plan writes it. */
  exercise: PlanExercise
  /** The sets the week asks: `exercise.sets`, or fewer in an easier week. */
  setsAsked: number
  /** In force: before the workout for a done day, now for any other. */
  target: Target
  /** Null unless the day is done. */
  result: Result | null
  sets: DoneSet[]
  /** Upcoming days: the last change still in effect, when the target differs from the plan. */
  change: ChangeView | null
  /** Upcoming days: the newest change, when the person undid it and no later one has followed. */
  undone: ChangeView | null
  /** Something to tell the person that is not a change. */
  note: string | null
  /** Upcoming days: what the person chose after pain, or the first time back, for this day only. */
  pain: PainAdjustment | null
  /** The day was made easier (recovery): what this exercise was before, while `setsAsked` and `target` hold the easier numbers. Null when nothing about it changed. */
  eased: { sets: number; target: Target } | null
}

/** One day's change after pain: the person's choice, or a little lighter the first time back. Nothing else in the plan moves. */
export interface PainAdjustment {
  kind: Adjustment['kind']
  /** The person has not said the pain is gone. */
  open: boolean
  choiceId: number
  reason: string
  /** The numbers for the day; null when the exercise is left out or swapped. */
  prescription: Prescription | null
  replacement: { id: string; name: string } | null
}

export interface DayProgress {
  index: number
  name: string
  weekday: string | null
  date: string | null
  status: Status
  workout: WorkoutRef | null
  exercises: ExerciseProgress[]
  added: AddedExercise[]
  /** Missed work from earlier this week that fits in this day. */
  fitted: Fitted[]
  /** The person chose "make today easier" for this day, and it still stands: today, or the workout was done under it. */
  eased: boolean
}

export interface NextWorkout { week: string; index: number; name: string; date: string | null }

export interface WeekProgress {
  from: string
  to: string
  today: string
  timeZone: string
  /** The plan version in force that week. */
  version: number | null
  savedAt: string | null
  title: string | null
  planType: PlanTypeId | null
  startsOn: string | null
  /** Position in the plan; null before it starts. */
  week: number | null
  weeks: number | null
  /** The week is after the plan's last week. */
  ended: boolean
  /** An easier week of the plan: fewer sets at the same weights. */
  easier: boolean
  done: number
  /** Days that could have been done: everything not "not started". */
  planned: number
  days: DayProgress[]
  extras: WorkoutRef[]
  /** Missed work from this week that did not fit anywhere (this week only). */
  dropped: Dropped[]
  /** The first upcoming day, in this week or the next; null when the plan has ended or nothing is left. */
  next: NextWorkout | null
}

/** Everything a request reads once, so every week and fold in it sees the same data. */
export interface Context {
  tz: string
  today: string
  /** Every Hevy workout. */
  hevy: DoneWorkout[]
  catalogue: Map<string, Catalogue>
  undone: Map<number, Set<string>>
  priority: string[]
  sessionMinutes: number | null
  folds: Map<number, EntryFold[][]>
  now: number
  /** The newest plan version: what the person sees as the plan. A week uses the version in force that week (`inForce`). */
  current: Version | null
  /** The version in force by week (a Monday), looked up once. */
  weekVersions: Map<string, Version | undefined>
  /** Every version looked up so far, by number. */
  known: Map<number, Version>
  pain: PainFacts
  /** Every day of the weeks the pain rules look at (empty when nothing is stored). */
  outlines: DayOutline[]
  resolved: Resolved
  /** Adjustments in force, by `week|index|key`. */
  adjust: Map<string, Adjustment[]>
  /** "Make it easier" answers that matter: today's, and those with a workout done under them. */
  eased: { row: RecoveryRow; workout: DoneWorkout | null }[]
  /** `${source}|${workout}` of the workouts done under an easier answer: they count for nothing in any fold. */
  easedWorkouts: Set<string>
}

export interface Version {
  version: number
  plan: StoredPlan
  created_at: Date
  /** The Monday it takes over from the version before; null when it was in force at once. */
  from_week: string | null
}

const VERSION = `select version, plan, created_at, to_char(from_week, 'YYYY-MM-DD') as from_week from workout_plans`

export async function load(db: Queryable): Promise<Context> {
  const tz = await getTimeZone(db)
  const { rows } = await db.query(
    `select *, to_char(start_at at time zone $1, 'YYYY-MM-DD') as local_day from workouts
     where source_id in (select id from sources where provider = 'hevy') order by start_at`,
    [tz],
  )
  const hevy = rows.map((r): DoneWorkout => ({
    sourceId: r.source_id,
    id: r.ext_id,
    title: r.title,
    day: r.local_day,
    at: r.start_at.getTime(),
    exercises: workoutFromRow(r).exercises.map((e) => ({
      exerciseId: e.templateId,
      title: e.title,
      sets: e.sets.map((s) => ({ type: String(s.type), weightKg: s.weightKg, reps: s.reps, durationS: s.durationS })),
    })),
  }))
  const catalogue = new Map<string, Catalogue>(
    (await db.query('select id, type, equipment, primary_muscle, secondary_muscles from exercises')).rows.map((r) => [
      r.id,
      { type: r.type, equipment: r.equipment, primary: r.primary_muscle, secondary: r.secondary_muscles },
    ]),
  )
  const undone = new Map<number, Set<string>>()
  for (const r of (await db.query('select version, change_id from plan_undos')).rows) undone.set(r.version, (undone.get(r.version) ?? new Set()).add(r.change_id))
  const { answers } = await readPreferences(db)
  const field = (key: string) => FIELDS.find((f) => f.key === key)!
  const priority = isRelevant(field('priorityMuscles'), answers) ? (answers.priorityMuscles as string[] | undefined) ?? [] : []
  const minutes = Number(answers.sessionMinutes)
  const today = localToday(tz)
  const current = (await db.query(`${VERSION} order by version desc limit 1`)).rows[0] as Version | undefined
  const ctx: Context = {
    tz, today, hevy, catalogue, undone, priority, sessionMinutes: minutes > 0 ? minutes : null, folds: new Map(),
    now: Date.now(), current: current ?? null, weekVersions: new Map(), known: new Map(current ? [[current.version, current]] : []), pain: noFacts(), outlines: [], resolved: { episodes: [], usages: [], skips: new Map() }, adjust: new Map(), eased: [], easedWorkouts: new Set(),
  }
  ctx.pain = await readPain(db, tz)
  await resolvePain(db, ctx)
  await resolveEased(db, ctx)
  return ctx
}

/** The workouts of a week matched to the days of a plan, as the week view matches them. */
const matchedIn = (ctx: Context, plan: StoredPlan, weekStart: string) =>
  matchWorkouts(plan.days, ctx.hevy.filter((w) => w.day >= weekStart && w.day <= addDays(weekStart, 6) && w.day >= plan.starts_on)).matched

/** A plan version by its number, looked up once per request. Every answer refers to a version that exists. */
async function versionNumbered(db: Queryable, ctx: Context, number: number): Promise<Version> {
  if (!ctx.known.has(number)) ctx.known.set(number, (await db.query(`${VERSION} where version = $1`, [number])).rows[0])
  return ctx.known.get(number)!
}

/**
 * The workout done under an answer: the one matched to the plan day it was about (in the version the person answered for) in
 * its week, on its day, started at or after the answer. A later plan version does not undo it: the workout was still asked less.
 */
export async function workoutUnder(db: Queryable, ctx: Context, row: RecoveryRow): Promise<DoneWorkout | null> {
  if (!ctx.hevy.some((w) => w.day === row.day && w.at >= row.at)) return null
  const found = matchedIn(ctx, (await versionNumbered(db, ctx, row.version)).plan, weekOf(row.day)).get(row.index)
  return found && found.day === row.day && found.at >= row.at ? found : null
}

/** Reads the "make it easier" answers that still matter: today's, and every one a workout was done under. */
async function resolveEased(db: Queryable, ctx: Context) {
  for (const row of await readEased(db)) {
    const workout = await workoutUnder(db, ctx, row)
    if (workout || row.day === ctx.today) ctx.eased.push({ row, workout })
  }
  ctx.easedWorkouts = new Set(ctx.eased.flatMap((e) => (e.workout ? [`${e.workout.sourceId}|${e.workout.id}`] : [])))
}

const MAX_WEEKS_BACK = 12

/** The pain rules need the plan's days for the weeks they cover: from the oldest open pain or choice to next week. */
async function resolvePain(db: Queryable, ctx: Context) {
  const { pain, today } = ctx
  const open = pain.episodes.filter((e) => e.closedAt === null).map((e) => weekOf(e.reports[e.reports.length - 1].day))
  const due = pain.choices.filter((c) => !c.undone).map((c) => c.dueWeek)
  const thisWeek = weekOf(today)
  if (open.length + due.length > 0) {
    const from = [...open, ...due].sort()[0]
    const first = from < addDays(thisWeek, -7 * MAX_WEEKS_BACK) ? addDays(thisWeek, -7 * MAX_WEEKS_BACK) : from
    for (let week = first; week <= addDays(thisWeek, 7); week = addDays(week, 7)) ctx.outlines.push(...(await outlineWeek(db, ctx, week)))
  }
  ctx.resolved = resolve(pain, { now: ctx.now, today, workouts: ctx.hevy, days: ctx.outlines })
  ctx.adjust = adjustments(ctx.resolved)
}

/** The days of one week as the pain rules see them: their status, matched workout and exercises. Nothing for a week the plan does not cover. */
async function outlineWeek(db: Queryable, ctx: Context, weekStart: string): Promise<DayOutline[]> {
  const version = await versionInForce(db, ctx, weekStart)
  if (!version) return []
  const plan = version.plan
  if (weekNumber(plan, weekStart) > plan.weeks) return []
  const all = ctx.hevy.filter((w) => w.day >= weekStart && w.day <= addDays(weekStart, 6) && w.day >= plan.starts_on)
  const { matched } = matchWorkouts(plan.days, all)
  return plan.days.map((day, index): DayOutline => {
    const workout = matched.get(index)
    return {
      week: weekStart,
      index,
      name: day.name,
      date: day.weekday ? addDays(weekStart, WEEKDAYS.indexOf(day.weekday)) : null,
      status: dayStatus({ done: !!workout, weekday: day.weekday, weekStart, today: ctx.today, startsOn: plan.starts_on }),
      at: workout?.at ?? null,
      workoutDay: workout?.day ?? null,
      version: version.version,
      exercises: day.exercises.map((e) => ({ key: keyOf(e), name: e.name })),
    }
  })
}

/** The plan with the targets in force in place of the numbers as written: where the person is now. */
export function withCurrentTargets(ctx: Context, version: Version): StoredPlan {
  const folds = foldOf(ctx, version)
  return { ...version.plan, days: version.plan.days.map((d, i) => ({ ...d, exercises: d.exercises.map((e, j) => withTarget(e, folds[i][j].final)) })) }
}

/** The targets of a plan version, worked out once per request. */
export function foldOf(ctx: Context, v: Version): EntryFold[][] {
  if (!ctx.folds.has(v.version)) {
    const skip = new Set(ctx.resolved.skips.get(v.version)?.keys())
    ctx.folds.set(v.version, foldPlan({ plan: v.plan, version: v.version, createdAt: v.created_at.getTime(), workouts: ctx.hevy, catalogue: ctx.catalogue, undone: ctx.undone.get(v.version) ?? new Set(), skip, eased: ctx.easedWorkouts }))
  }
  return ctx.folds.get(v.version)!
}

/**
 * The version a week uses: the newest one made before the week ended that has taken over by then (no from_week, or a
 * from_week up to this week), else the first one ever made. A version that starts next week leaves this week to the one
 * before it, so a change accepted on Sunday evening does not re-judge the week that just ended.
 */
export async function versionInForce(db: Queryable, ctx: Context, weekStart: string): Promise<Version | undefined> {
  if (!ctx.weekVersions.has(weekStart)) {
    const before = await db.query(`${VERSION} where created_at < $1::date::timestamp at time zone $2 and (from_week is null or from_week <= $3::date) order by version desc limit 1`, [addDays(weekStart, 7), ctx.tz, weekStart])
    const found: Version | undefined = before.rows[0] ?? (await db.query(`${VERSION} order by version limit 1`)).rows[0]
    ctx.weekVersions.set(weekStart, found)
    if (found) ctx.known.set(found.version, found)
  }
  return ctx.weekVersions.get(weekStart)
}

const ref = (tz: string) => (w: { sourceId: number; id: string; title: string | null; day: string; at: number }): WorkoutRef => ({ sourceId: w.sourceId, id: w.id, title: w.title, day: w.day, start: localStamp(w.at, tz) })

/** The exercise (with the sets asked that week) cut by a share, with the step and assistance the fold uses for it. For a day done already, the step is the one known before that workout. */
function lightened(ctx: Context, e: PlanExercise, target: Target, cut: number, dropSet: boolean, before?: DoneWorkout): Prescription {
  const info = e.exercise_id === undefined ? undefined : ctx.catalogue.get(e.exercise_id)
  const history = before ? ctx.hevy.filter((w) => byTime(w, before) < 0) : ctx.hevy
  return lighten(e, target, stepFor(e, history, info), isAssisted(info), cut, dropSet)
}

/** What "make today easier" asks of an exercise (as the week asks it, with the target in force). For a day done already, the step is the one known before that workout. */
function easedNumbers(ctx: Context, e: PlanExercise, target: Target, easierWeek: boolean, before?: DoneWorkout) {
  const info = e.exercise_id === undefined ? undefined : ctx.catalogue.get(e.exercise_id)
  const history = before ? ctx.hevy.filter((w) => byTime(w, before) < 0) : ctx.hevy
  return easeExercise(e, target, stepFor(e, history, info), isAssisted(info), easierWeek)
}

/** The pain change in force on this day for this exercise, if any. The most careful one wins when several cover it. */
function painAdjustment(ctx: Context, weekStart: string, index: number, e: PlanExercise, target: Target): PainAdjustment | null {
  const found = mostCareful(ctx.adjust.get(`${weekStart}|${index}|${keyOf(e)}`) ?? [])
  if (!found) return null
  const numbers = found.kind === 'lighter' ? lightened(ctx, e, target, PAIN_RULES.lighterCut, true) : found.kind === 'comeback' ? lightened(ctx, e, target, PAIN_RULES.comebackCut, false) : null
  return { kind: found.kind, open: found.open, choiceId: found.choiceId, reason: adjustmentReason(found), prescription: numbers, replacement: found.kind === 'swap' ? found.replacement : null }
}

/** Why an exercise is missing from a done day, when the person chose that after pain; null when it was simply skipped. */
function awayNote(ctx: Context, version: number, weekStart: string, index: number, e: PlanExercise, workout: DoneWorkout): string | null {
  const choice = mostCareful(ctx.pain.choices.filter((c) => {
    const closed = ctx.pain.episodes.find((x) => x.id === c.episodeId)!.closedAt
    return !c.undone && c.version === version && c.dueWeek === weekStart && c.dueIndex === index && c.key === keyOf(e) && (closed === null || closed > workout.at)
  }))
  if (choice?.kind === 'leave_out') return 'You left it out because of pain.'
  return choice?.kind === 'swap' ? `You swapped it for ${choice.replacement!.name} because of pain.` : null
}

/**
 * The week from `weekStart` (a Monday) against the plan in force that week, or null when there is no plan. Weeks and days
 * are local to the person's time zone.
 */
export async function buildWeek(db: Queryable, ctx: Context, weekStart: string): Promise<Omit<WeekProgress, 'next'> | null> {
  const { tz, today } = ctx
  const version = await versionInForce(db, ctx, weekStart)
  if (!version) return null
  const plan = version.plan
  const number = weekNumber(plan, weekStart)
  const easier = isEasier(plan, number)
  const folds = foldOf(ctx, version)
  const all = ctx.hevy.filter((w) => w.day >= weekStart && w.day <= addDays(weekStart, 6))
  // Training from before the plan started was not done for the plan, however alike it looks.
  const { matched, extras: unmatched } = matchWorkouts(plan.days, all.filter((w) => w.day >= plan.starts_on))
  const extras = [...all.filter((w) => w.day < plan.starts_on).sort((a, b) => a.at - b.at), ...unmatched]
  const toRef = ref(tz)
  const painSkips = ctx.resolved.skips.get(version.version)
  const view = (c: Change): ChangeView => ({ ...c, workout: toRef(c.workout) })
  const assisted = (e: PlanExercise) => isAssisted(e.exercise_id === undefined ? undefined : ctx.catalogue.get(e.exercise_id))

  const days = plan.days.map((day, index): DayProgress => {
    // In an easier week every exercise is asked with fewer sets; the plan as written stays as it is.
    const week = day.exercises.map((e) => inWeek(e, easier))
    const workout = matched.get(index)
    const status = dayStatus({ done: !!workout, weekday: day.weekday, weekStart, today, startsOn: plan.starts_on })
    const targets = day.exercises.map((_, j) => (workout ? targetBefore(folds[index][j], workout) : folds[index][j].final))
    // A day done after pain is judged against what was asked of it: a little lighter, not the full target.
    const eased = day.exercises.map((e) => (workout ? painSkips?.get(`${keyOf(e)}|${workout.sourceId}|${workout.id}`) : undefined))
    const pains = day.exercises.map((_, j) => (status === 'upcoming' ? painAdjustment(ctx, weekStart, index, week[j], targets[j]) : null))
    // "Make today easier": today only, or the workout was done under it. An exercise changed after pain keeps the pain numbers.
    const answer = ctx.eased.find((a) => weekOf(a.row.day) === weekStart && a.row.version === version.version && a.row.index === index)
    const easedDay = !!answer && (workout ? answer.workout?.sourceId === workout.sourceId && answer.workout.id === workout.id : status === 'upcoming')
    const lowered = day.exercises.map((_, j) => (easedDay && !eased[j] && !pains[j] ? easedNumbers(ctx, week[j], targets[j], easier, workout) : null))
    const asked = day.exercises.map((_, j) => {
      const kind = eased[j]
      const planned = withTarget(week[j], targets[j])
      if (lowered[j]) return { ...planned, sets: lowered[j].sets, weight_kg: lowered[j].target.weight_kg }
      return kind ? { ...planned, ...lightened(ctx, week[j], targets[j], kind === 'lighter' ? PAIN_RULES.lighterCut : PAIN_RULES.comebackCut, kind === 'lighter', workout) } : planned
    })
    const judged = workout ? judgeDay({ ...day, exercises: week }, workout, asked, assisted) : null
    const exercises = day.exercises.map((exercise, j): ExerciseProgress => {
      const fold = folds[index][j]
      const upcoming = status === 'upcoming'
      const done = judged?.exercises[j]
      const newest = fold.changes.at(-1)
      return {
        exercise,
        setsAsked: lowered[j]?.sets ?? week[j].sets,
        target: eased[j] ? { ...targets[j], weight_kg: asked[j].weight_kg, duration_s: asked[j].duration_s } : lowered[j]?.target ?? targets[j],
        result: done ? done.result : null,
        sets: done ? done.sets : [],
        change: upcoming && !sameTarget(fold.final, fold.initial) ? view(fold.changes.filter((c) => !c.undone).at(-1)!) : null,
        undone: upcoming && newest?.undone ? view(newest) : null,
        note: upcoming ? fold.note : eased[j] ? 'Lighter than usual because of pain. It does not count against your targets.' : workout && done!.result === 'skipped' ? awayNote(ctx, version.version, weekStart, index, exercise, workout) : null,
        pain: pains[j],
        eased: lowered[j] ? { sets: lowered[j].was.sets, target: lowered[j].was.target } : null,
      }
    })
    return {
      index,
      name: day.name,
      weekday: day.weekday ?? null,
      date: day.weekday ? addDays(weekStart, WEEKDAYS.indexOf(day.weekday)) : null,
      status,
      workout: workout ? toRef(workout) : null,
      exercises,
      added: judged?.added ?? [],
      fitted: [],
      eased: easedDay,
    }
  })

  const ended = number > plan.weeks
  const week = number >= 1 ? number : null
  // Only this week can still be trained, so only this week gets missed work moved into it.
  let dropped: Dropped[] = []
  if (week !== null && !ended && weekStart === weekOf(today)) {
    const fit = fitMissed({
      weekStart,
      // Easier covers its own day only: work skipped on it moves on with the numbers it had before.
      days: days.map((d) => ({ ...d, exercises: d.exercises.map((x) => ({ planned: x.exercise, sets: x.eased?.sets ?? x.setsAsked, target: x.eased?.target ?? x.target, skipped: x.result === 'skipped' })) })),
      trained: (e) => all.some((w) => w.exercises.some((x) => isSame(e, x) && working(x.sets).length > 0)),
      priority: ctx.priority,
      musclesOf: (e) => {
        const info = e.exercise_id === undefined ? undefined : ctx.catalogue.get(e.exercise_id)
        return info ? [info.primary, ...info.secondary].filter((m): m is string => m !== null) : []
      },
      sessionMinutes: ctx.sessionMinutes,
      removed: ctx.undone.get(version.version) ?? new Set(),
      // Work left out or swapped after pain, or done lighter, is not missed work to fit in somewhere else.
      excluded: new Set(ctx.pain.choices.filter((c) => c.version === version.version && c.dueWeek === weekStart && !c.undone && c.kind !== 'keep').map((c) => `${c.dueIndex}|${c.key}`)),
    })
    for (const d of days) d.fitted = fit.fitted.get(d.index) ?? []
    dropped = fit.dropped
  }
  return {
    from: weekStart,
    to: addDays(weekStart, 6),
    today,
    timeZone: tz,
    version: version.version,
    savedAt: version.created_at.toISOString(),
    title: plan.title,
    planType: plan.plan_type,
    startsOn: plan.starts_on,
    week,
    weeks: plan.weeks,
    ended,
    easier,
    done: days.filter((d) => d.status === 'done').length,
    planned: days.filter((d) => d.status !== 'not_started').length,
    days,
    extras: extras.map(toRef),
    dropped,
  }
}

/** The first day still to do, in date order with the days that fit any weekday last, in this week or else the next. */
export async function nextWorkout(db: Queryable, ctx: Context, shown: Omit<WeekProgress, 'next'>): Promise<NextWorkout | null> {
  const first = (p: Omit<WeekProgress, 'next'>) => (p.ended ? undefined : p.days.filter((d) => d.status === 'upcoming').sort(inOrder)[0])
  const thisWeek = weekOf(ctx.today)
  const laterWeek = addDays(thisWeek, 7)
  // There is a plan, since a week of it is on screen, so both weeks exist.
  const now = first(shown.from === thisWeek ? shown : (await buildWeek(db, ctx, thisWeek))!)
  if (now) return { week: thisWeek, index: now.index, name: now.name, date: now.date }
  const later = first((await buildWeek(db, ctx, laterWeek))!)
  return later ? { week: laterWeek, index: later.index, name: later.name, date: later.date } : null
}

/** The week from `weekStart` against the plan in force then, or null when there is no plan. */
export async function weekProgress(db: Queryable, weekStart: string): Promise<WeekProgress | null> {
  const ctx = await load(db)
  const week = await buildWeek(db, ctx, weekStart)
  return week && { ...week, next: await nextWorkout(db, ctx, week) }
}

/** The next workout's day (with the targets and pain changes in force) and the catalogue, for sending it to Hevy. Null when there is none. */
export async function nextDay(db: Queryable): Promise<{ day: DayProgress; catalogue: Map<string, Catalogue> } | null> {
  const ctx = await load(db)
  const shown = await buildWeek(db, ctx, weekOf(ctx.today))
  const next = shown && (await nextWorkout(db, ctx, shown))
  if (!next) return null
  const week = next.week === shown.from ? shown : (await buildWeek(db, ctx, next.week))!
  return { day: week.days[next.index], catalogue: ctx.catalogue }
}

/** The week containing `day` (default: today), also when there is no plan, so callers always get one shape. */
export async function progressView(db: Queryable, day?: string): Promise<WeekProgress> {
  const tz = await getTimeZone(db)
  const weekStart = weekOf(day ?? localToday(tz))
  return (
    (await weekProgress(db, weekStart)) ?? {
      from: weekStart, to: addDays(weekStart, 6), today: localToday(tz), timeZone: tz, version: null, savedAt: null, title: null,
      planType: null, startsOn: null, week: null, weeks: null, ended: false, easier: false, done: 0, planned: 0, days: [], extras: [], dropped: [], next: null,
    }
  )
}

/**
 * Where the newest plan's targets differ from what it writes, for assistants that are about to change the plan. The
 * newest version is the plan they read, also when it starts next week.
 */
export async function currentTargets(db: Queryable) {
  const ctx = await load(db)
  const version = ctx.current
  if (!version) return []
  const folds = foldOf(ctx, version)
  return version.plan.days.flatMap((day, dayIndex) =>
    day.exercises.flatMap((exercise, exerciseIndex) => {
      const f = folds[dayIndex][exerciseIndex]
      return sameTarget(f.final, f.initial) ? [] : [{ dayIndex, day: day.name, exerciseIndex, exercise: exercise.name, written: f.initial, current: f.final }]
    }),
  )
}

/**
 * Every id of this version the person can undo or redo: the target changes the rules make (undone ones included) and
 * the missed work fitted into, or removed from, this week (when this version is the one in force this week; the week
 * view sends the version of the week on screen). Null when there is no such version.
 */
async function changeIds(db: Queryable, version: number): Promise<Set<string> | null> {
  const found = (await db.query(`${VERSION} where version = $1`, [version])).rows[0] as Version | undefined
  if (!found) return null
  const ctx = await load(db)
  const ids = new Set(foldOf(ctx, found).flat().flatMap((f) => f.changes.map((c) => c.id)))
  const now = (await buildWeek(db, ctx, weekOf(ctx.today)))!
  if (now.version === version) {
    for (const d of now.days) for (const f of d.fitted) ids.add(f.id)
    for (const d of now.dropped) if (d.removed) ids.add(d.id)
  }
  return ids
}

/** Undoes or redoes a change. False when this version has no such change now. Doing either twice is the same as once. */
export async function setUndone(db: Queryable, version: number, changeId: string, undone: boolean): Promise<boolean> {
  if (!(await changeIds(db, version))?.has(changeId)) return false
  await db.query(
    undone ? 'insert into plan_undos (version, change_id) values ($1, $2) on conflict do nothing' : 'delete from plan_undos where version = $1 and change_id = $2',
    [version, changeId],
  )
  return true
}
