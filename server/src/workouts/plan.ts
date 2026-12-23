/**
 * The workout plan. Assistants write it over MCP; every save is a new version and the newest one is current, so nothing
 * is ever overwritten and the person can go back.
 */
import * as z from 'zod'
import { transaction, type Db, type Queryable } from '../db.js'
import { getTimeZone } from '../settings.js'
import { addDays, today as localToday, weekOf } from '../views.js'
import { resolveExercises } from './exercises.js'
import { describePick, PLAN_TYPE_IDS, PLAN_TYPES, pickPlanType, type PlanTypeId } from './plan-types.js'
import { answerOf, FIELDS, readPreferences, type Answers } from './preferences.js'
import { countSuggestions } from './suggestions.js'

const DAYS = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'] as const

const exercise = z
  .object({
    name: z.string().trim().min(1).max(100).describe('Hevy\'s exact title, e.g. "Bench Press (Barbell)". Look it up with find_exercises'),
    exercise_id: z.string().trim().min(1).max(100).optional().describe('The id from find_exercises. The server checks it and uses Hevy\'s title as the name'),
    warmup_sets: z.number().int().min(0).max(10).optional(),
    sets: z.number().int().min(1).max(20).describe('Working sets, without warm-ups'),
    reps_min: z.number().int().min(1).max(100).optional(),
    reps_max: z.number().int().min(1).max(100).optional(),
    duration_s: z.number().int().min(1).max(14_400).optional().describe('For timed work instead of reps'),
    weight_kg: z.number().min(0).max(1000).optional(),
    rpe: z.number().min(1).max(10).optional(),
    rest_s: z.number().int().min(0).max(900).optional(),
    note: z.string().trim().max(300).optional(),
  })
  .refine((e) => (e.reps_min !== undefined && e.reps_max !== undefined) !== (e.duration_s !== undefined), 'Give reps_min and reps_max, or duration_s')
  .refine((e) => (e.reps_min === undefined) === (e.reps_max === undefined), 'Give both reps_min and reps_max')
  .refine((e) => e.reps_min === undefined || e.reps_max === undefined || e.reps_min <= e.reps_max, 'reps_min is above reps_max')

const realDay = (v: string) => new Date(`${v}T00:00:00Z`).toJSON()?.startsWith(v) === true

/** The plan's fields. PLAN adds the rules that look at several fields (a refined object cannot be cut with omit). */
export const PLAN_BASE = z.object({
  title: z.string().trim().min(1).max(100),
  plan_type: z.enum(PLAN_TYPE_IDS as [PlanTypeId, ...PlanTypeId[]]).describe('The type from get_workout_preferences (plan_type), unless the person asks for another'),
  starts_on: z.string().regex(/^\d{4}-\d{2}-\d{2}$/, 'Use YYYY-MM-DD').refine(realDay, 'Not a real date').optional().describe('First day of week 1, YYYY-MM-DD. Leave out to start today'),
  weeks: z.number().int().min(1).max(26).describe('How long the plan runs'),
  progression: z.string().trim().max(600).optional().describe('How weight, reps and easier weeks change from week to week'),
  easier_weeks: z
    .array(z.number().int().min(1).max(26))
    .max(13)
    .optional()
    .describe('Week numbers of the plan (1 is the first week) that are easier weeks, at most half of the weeks. Weeks with about 40% fewer sets at the same weight. Pewceps lowers the sets itself: do not write the lower numbers into the plan.'),
  days: z
    .array(
      z.object({
        name: z.string().trim().min(1).max(60).describe('e.g. Push'),
        weekday: z.enum(DAYS).optional(),
        exercises: z.array(exercise).min(1).max(20),
      }),
    )
    .min(1)
    .max(7)
    .refine((days) => {
      const set = days.flatMap((d) => d.weekday ?? [])
      return new Set(set).size === set.length
    }, 'Two days use the same weekday')
    .describe('One training week'),
})

/** What is wrong with the plan's easier weeks, in words; null when they are fine. */
export function easierWeeksProblem(plan: { weeks: number; easier_weeks?: number[] }): string | null {
  const list = plan.easier_weeks ?? []
  if (new Set(list).size !== list.length) return 'names a week twice'
  if (list.some((w) => w > plan.weeks)) return `names a week after the last one (the plan has ${plan.weeks})`
  if (list.length > Math.floor(plan.weeks / 2)) return `names more than half of the ${plan.weeks} weeks`
  return null
}
/** Zod's refine for the above, on the plan or on any object with these two fields. */
export const withEasierWeeks = <T extends z.ZodType<{ weeks: number; easier_weeks?: number[] }>>(schema: T) =>
  schema.superRefine((plan, ctx) => {
    const problem = easierWeeksProblem(plan)
    if (problem) ctx.addIssue({ code: 'custom', message: problem, path: ['easier_weeks'] })
  })

export const PLAN = withEasierWeeks(PLAN_BASE)
export type Plan = z.infer<typeof PLAN_BASE>
/** As stored: the start date is always filled in. */
export type StoredPlan = Plan & { starts_on: string }

export interface PlanVersion {
  version: number
  plan: StoredPlan
  reason: string
  author: string | null
  createdAt: Date
  writtenAt: Date
  /** The Monday this version takes over from the one before; null when it is in force at once. */
  fromWeek: string | null
}

/** Someone saved a newer version than the one this change was based on. */
export class StalePlan extends Error {
  constructor(readonly current: number | null) {
    super('The plan changed')
  }
}

/** The columns of a version; from_week as text, since a date column would come back as a Date at local midnight. */
const VERSION_COLUMNS = `version, plan, reason, author, created_at, written_at, to_char(from_week, 'YYYY-MM-DD') as from_week`

const toVersion = (r: any): PlanVersion => ({ version: r.version, plan: r.plan, reason: r.reason, author: r.author, createdAt: r.created_at, writtenAt: r.written_at, fromWeek: r.from_week })

/** Newest first; the first one is the newest plan the person sees (a version that starts next week may still wait). */
export async function planVersions(db: Queryable, limit = 20): Promise<PlanVersion[]> {
  return (await db.query(`select ${VERSION_COLUMNS} from workout_plans order by version desc limit $1`, [limit])).rows.map(toVersion)
}

/** A version cannot start in the past, or more than a week ahead. */
export class BadFromWeek extends Error {}

/** The weeks must be sorted and the empty list is no list, so a stored plan has one form. */
export const tidyWeeks = <T extends { easier_weeks?: number[] }>(plan: T): T => {
  const { easier_weeks: weeks, ...rest } = plan
  return weeks?.length ? { ...rest, easier_weeks: [...weeks].sort((a, b) => a - b) } as T : (rest as T)
}

/**
 * Writes a version inside the caller's transaction. The plan must be ready to store (exercises checked, start date set).
 * `fromWeek` is the Monday it takes over (this week or next, null for at once). Throws StalePlan when the newest
 * version is not `basedOn`, and BadFromWeek for a week that is not allowed.
 */
export async function writePlan(c: Queryable, basedOn: number | null, plan: StoredPlan, reason: string, author: string | null, fromWeek: string | null = null): Promise<PlanVersion> {
  if (fromWeek !== null) {
    const thisWeek = weekOf(localToday(await getTimeZone(c)))
    if (weekOf(fromWeek) !== fromWeek) throw new BadFromWeek('A plan can only take over from a Monday.')
    if (fromWeek < thisWeek) throw new BadFromWeek('A plan cannot take over from a week that has begun already.')
    if (fromWeek > addDays(thisWeek, 7)) throw new BadFromWeek('A plan cannot take over later than next week.')
  }
  // One writer at a time, so two assistants cannot both build on the same version.
  await c.query('lock table workout_plans in exclusive mode')
  const current = (await planVersions(c, 1))[0]?.version ?? null
  if (current !== basedOn) throw new StalePlan(current)
  const { rows } = await c.query(
    `insert into workout_plans (version, plan, reason, author, from_week) values ($1, $2, $3, $4, $5) returning ${VERSION_COLUMNS}`,
    [(current ?? 0) + 1, JSON.stringify(plan), reason, author, fromWeek],
  )
  return toVersion(rows[0])
}

/**
 * Exercises are checked against Hevy's list first (throws UnknownExercises), and a missing start date becomes today.
 * With `fromWeek` the version keeps the one before in force until that Monday.
 */
export async function savePlan(db: Db, basedOn: number | null, input: Plan, reason: string, author: string | null, fromWeek: string | null = null): Promise<PlanVersion> {
  const plan: StoredPlan = tidyWeeks({ ...(await resolveExercises(db, input)), starts_on: input.starts_on ?? localToday(await getTimeZone(db)) })
  return transaction(db, (c) => writePlan(c, basedOn, plan, reason, author, fromWeek))
}

/** Makes an old version current again, as a new version in force at once (it never keeps the old version's from_week). Returns false if there is no such version. */
export async function restorePlan(db: Db, version: number): Promise<boolean> {
  return transaction(db, async (c) => {
    await c.query('lock table workout_plans in exclusive mode')
    // written_at is kept: the plan's content is as old as it was, so later preference changes are still noticed.
    const { rowCount } = await c.query(
      `insert into workout_plans (version, plan, reason, author, written_at)
       select (select max(version) from workout_plans) + 1, plan, 'Went back to version ' || version, null, written_at
       from workout_plans where version = $1`,
      [version],
    )
    return rowCount === 1
  })
}

/**
 * Where a plan departs from the fixed preferences. Only what can be checked without judgement. The easier weeks line is for
 * a plan someone has just written (a draft, or a save): a week made easier at the weekly check-in is what the person wants.
 */
export function planMismatches(plan: Plan, answers: Answers, today: string, easierWeeks = true): string[] {
  const out: string[] = []
  const picked = pickPlanType(answers, today)
  if (picked.type && plan.plan_type !== picked.type) out.push(`The plan is ${PLAN_TYPES[plan.plan_type].label}; the preferences give ${PLAN_TYPES[picked.type].label}.`)
  const length = answers.blockWeeks
  if (length && plan.weeks !== Number(length)) out.push(`The plan runs ${plan.weeks} weeks; the preference is ${length}.`)
  const wanted = answers.daysPerWeek
  if (wanted && plan.days.length !== Number(wanted)) out.push(`The plan has ${plan.days.length} training days; the preference is ${wanted}.`)
  if (easierWeeks && answerOf(FIELDS.find((f) => f.key === 'deloads')!, answers) === false && plan.easier_weeks?.length) out.push('The plan has easier weeks; the preference is not to schedule them.')
  const usual = answers.trainingDays
  if (Array.isArray(usual)) {
    const label = (d: string) => FIELDS.find((f) => f.key === 'trainingDays')!.options!.find(([v]) => v === d)![1]
    const other = plan.days.flatMap((d) => (d.weekday && !usual.includes(d.weekday) ? [label(d.weekday)] : []))
    if (other.length) out.push(`Not a usual training day: ${other.join(', ')}.`)
  }
  return out
}

/** The current plan with what the person or an assistant should know about it. */
export async function currentPlan(db: Queryable) {
  const versions = await planVersions(db)
  const { answers, updatedAt } = await readPreferences(db)
  const current = versions[0]
  return {
    versions,
    planTypes: Object.fromEntries(PLAN_TYPE_IDS.map((id) => [id, { label: PLAN_TYPES[id].label, description: PLAN_TYPES[id].description }])),
    mismatches: current ? planMismatches(current.plan, answers, localToday(await getTimeZone(db)), false) : [],
    preferencesChanged: !!current && !!updatedAt && updatedAt > current.writtenAt,
    suggestionCount: await countSuggestions(db, answers),
  }
}

/** The plan type the preferences give right now, in words. */
export async function currentPick(db: Queryable) {
  return describePick(pickPlanType((await readPreferences(db)).answers, localToday(await getTimeZone(db))))
}
