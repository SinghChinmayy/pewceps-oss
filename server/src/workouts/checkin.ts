/**
 * The weekly check-in. At the end of a training week code works out what happened and which changes are allowed
 * (checkin-rules.ts); the AI helper only picks from them and writes a summary (checkin-request.ts, checkin-check.ts); the
 * person ticks what to use; code applies it as a new plan version. The AI never writes a plan here, and nothing changes
 * without the person. It is off until the person turns it on, because it sends training data to Claude by itself.
 *
 * One row a week (plan_checkins). While the AI part is open the job in the queue (ai_jobs, ref = the week) is the source of
 * truth for waiting, ready and failed; a check-in made without the AI has its summary in the row. A decision copies the
 * AI's answer into the row and settles the job.
 */
import { transaction, type Db, type Queryable } from '../db.js'
import { getSetting, getTimeZone, setSetting } from '../settings.js'
import { addDays, localStamp, today as localToday, weekOf } from '../views.js'
import { enqueueJob, helperStatus, jobAbout, JobBusy, settleAbout, type Handler } from './ai-jobs.js'
import { checkAnswer, type CheckinResult } from './checkin-check.js'
import { gatherInput, muscleMap, weekFacts } from './checkin-facts.js'
import { applyChosen, limitProblems, type Chosen } from './checkin-plan.js'
import { buildCheckinRequest } from './checkin-request.js'
import { checkin, quietSummary, type Choice, type Option } from './checkin-rules.js'
import { dueWeek, nearlyDone } from './checkin-time.js'
import { DRAFT } from './draft-rules.js'
import { painNotes, shortDay } from './pain.js'
import { supportedWeight } from './plan-check.js'
import { windowStart, type Session } from './plan-facts.js'
import { easierWeeksProblem, StalePlan, writePlan } from './plan.js'
import { readPreferences, savePreference } from './preferences.js'
import { buildWeek, load, withCurrentTargets, type Context } from './progress.js'
import { pushSoon } from './routine-push.js'
import type { PlanExercise } from './sets.js'
import { isAssisted, stepFor, weekNumber } from './targets.js'

/** A refusal the person can read. `status` is the HTTP status. */
export class CheckinError extends Error {
  constructor(message: string, readonly status: 400 | 404 | 409) {
    super(message)
  }
}

export const STALE = 'Your plan changed after this check-in.'
const DECIDED = 'This check-in has already been decided. Reload the page.'
const BUSY = 'Another check-in is still being written. Try again in a moment.'
const STOPPED = 'The check-in was interrupted. Try again.'
const FINISHED = 'Your plan is finished. Make a new plan to keep going.'
const AUTHOR = 'Weekly check-in'
const MAX_REASON = 300
/** An undecided check-in is dropped at the end of the week after its week: this many days after its Monday. */
const EXPIRES_AFTER_DAYS = 14
/** The last decided check-in is mentioned for this many days. */
const LAST_DAYS = 7

type Status = 'waiting' | 'ready' | 'failed' | 'applied' | 'kept' | 'expired'
interface Findings { finished: boolean; lines: string[] }
interface Row {
  week: string
  version: number
  status: Status
  findings: Findings
  options: Option[]
  result: CheckinResult | null
  chosen: Chosen[] | null
  applied_version: number | null
  error: string | null
  decided_at: Date | null
}
const OPEN = ['waiting', 'ready', 'failed']
const COLUMNS = 'week, version, status, findings, options, result, chosen, applied_version, error, decided_at'

const plural = (n: number, one: string) => `${n} ${n === 1 ? one : `${one}s`}`
const rowOf = async (db: Queryable, week: string, lock = false): Promise<Row | undefined> =>
  (await db.query(`select ${COLUMNS} from plan_checkins where week = $1${lock ? ' for update' : ''}`, [week])).rows[0]
/** The open check-in: there is at most one, since a newer week expires the older ones. */
const openRow = async (db: Queryable): Promise<Row | undefined> => (await db.query(`select ${COLUMNS} from plan_checkins where status = any($1) order by week desc limit 1`, [OPEN])).rows[0]

// ---- On or off ----

const settings = (db: Queryable) => getSetting(db, 'checkin')

/** Turns it on from today: weeks before this one are never checked. Turning it on again changes nothing. */
export async function enableCheckin(db: Db): Promise<void> {
  if (!(await settings(db))?.enabled) await setSetting(db, 'checkin', { enabled: true, since: localToday(await getTimeZone(db)) })
}

/** Turns it off, and stops a check-in that is waiting or being written. One that is ready stays for the person to decide. */
export async function disableCheckin(db: Db): Promise<void> {
  const on = await settings(db)
  if (on) await setSetting(db, 'checkin', { ...on, enabled: false })
  for (const { week } of (await db.query(`select week from plan_checkins where status = 'waiting'`)).rows) {
    const job = await jobAbout(db, 'checkin', week)
    if (job?.status === 'waiting' || job?.status === 'running') {
      await settleAbout(db, 'checkin', week, ['waiting', 'running'], 'cancelled')
      await db.query(`update plan_checkins set status = 'expired', decided_at = now() where week = $1 and status = 'waiting'`, [week])
    }
  }
}

// ---- What a row says now ----

interface Live { status: 'waiting' | 'ready' | 'failed'; result: CheckinResult | null; error: string | null }

/** An open row as it is now. */
async function live(db: Queryable, row: Row): Promise<Live> {
  if (row.status !== 'waiting') return { status: row.status as Live['status'], result: row.result, error: row.error }
  const job = await jobAbout(db, 'checkin', row.week)
  if (job?.status === 'ready') return { status: 'ready', result: job.result, error: null }
  // No job: the server stopped between making the row and queueing it. Failed offers "Try again"; waiting would never end.
  if (!job) return { status: 'failed', result: null, error: STOPPED }
  return job.status === 'failed' ? { status: 'failed', result: null, error: job.error } : { status: 'waiting', result: null, error: null }
}

/** Drops check-ins nobody decided in time. */
export async function expireStale(db: Queryable, today: string): Promise<void> {
  const { rows } = await db.query(`update plan_checkins set status = 'expired', decided_at = now() where status = any($1) and week <= $2 returning week`, [OPEN, addDays(today, -EXPIRES_AFTER_DAYS)])
  for (const { week } of rows) await settleAbout(db, 'checkin', week, ['waiting', 'running', 'ready'], 'cancelled')
}

// ---- Making one ----

/** Puts the AI part in the queue. False when another check-in job is active. */
async function queue(db: Db, ctx: Context, week: string, findings: string[], options: Option[]): Promise<boolean> {
  const request = buildCheckinRequest({
    today: ctx.today,
    answers: (await readPreferences(db)).answers,
    plan: withCurrentTargets(ctx, ctx.current!),
    findings,
    options,
    painNotes: painNotes(ctx.resolved, ctx.pain.checks, ctx.today, (ms) => localStamp(ms, ctx.tz).slice(0, 10)),
  })
  try {
    await enqueueJob(db, 'checkin', { note: '', basedOn: ctx.current!.version, request, ref: week })
    return true
  } catch (e) {
    if (e instanceof JobBusy) return false
    throw e
  }
}

/**
 * Makes the check-in of `week`, which the newest plan covers. Older open ones expire. False when the week has one already
 * (two syncs at once, or a button pressed twice). With nothing to pick from, or at the plan's last week, it is ready at once
 * and no AI is asked.
 */
async function create(db: Db, ctx: Context, week: string): Promise<boolean> {
  const input = await gatherInput(db, ctx, week)
  const found = checkin(input)
  const finished = input.number === input.plan.weeks
  const options = finished ? [] : found.options
  const asks = options.length > 0
  const did = `You did ${input.attendance.done} of ${plural(input.attendance.planned, 'workout')} in the last week.`
  const summary = finished ? `${did} ${FINISHED}` : quietSummary(input.attendance)

  const made = await transaction(db, async (c) => {
    const old = await c.query(`update plan_checkins set status = 'expired', decided_at = now() where week < $1 and status = any($2) returning week`, [week, OPEN])
    for (const r of old.rows) await settleAbout(c, 'checkin', r.week, ['waiting', 'running', 'ready'], 'cancelled')
    const row = [week, ctx.current!.version, asks ? 'waiting' : 'ready', JSON.stringify({ finished, lines: found.findings }), JSON.stringify(options), asks ? null : JSON.stringify({ summary, picks: [] })]
    return (await c.query(`insert into plan_checkins (week, version, status, findings, options, result) values ($1, $2, $3, $4, $5, $6) on conflict (week) do nothing`, row)).rowCount === 1
  })
  if (made && asks && !(await queue(db, ctx, week, found.findings, options))) {
    await db.query(`update plan_checkins set status = 'failed', error = $2 where week = $1`, [week, BUSY])
  }
  return made
}

/** The check-in the lane makes, if one is due: for this week, or last week when it was missed early in this one. */
export async function runCheckin(db: Db): Promise<void> {
  const on = await settings(db)
  if (!on?.enabled) return
  const ctx = await load(db)
  await expireStale(db, ctx.today)
  if (!ctx.current) return
  const thisWeek = weekOf(ctx.today)
  const due = dueWeek({
    today: ctx.today,
    time: localStamp(ctx.now, ctx.tz).slice(11),
    since: weekOf(on.since),
    thisWeek: await weekFacts(db, ctx, thisWeek),
    lastWeek: await weekFacts(db, ctx, addDays(thisWeek, -7)),
    existing: (await db.query('select week from plan_checkins')).rows.map((r) => r.week),
  })
  if (due) await create(db, ctx, due.week)
}

interface Lane { running: Promise<void> | null; again: boolean }
const lanes = new WeakMap<Db, Lane>()

/**
 * After a Hevy workout sync. Returns at once and never fails: a slow AI queue or a broken check must not hold up, or fail,
 * the sync. Calls made while a run is going share one more run, so two syncs at once make one check-in.
 */
export function checkinSoon(db: Db): void {
  const lane = lanes.get(db) ?? { running: null, again: false }
  lanes.set(db, lane)
  if (lane.running) {
    lane.again = true
    return
  }
  lane.running = (async () => {
    do {
      lane.again = false
      try {
        await runCheckin(db)
      } catch (e) {
        console.error(`weekly check-in: ${(e as Error).message.slice(0, 200)}`)
      }
    } while (lane.again)
  })().finally(() => {
    lane.running = null
  })
}

/** Resolves when no run started by checkinSoon is going (tests and shutdown). */
export async function checkinIdle(db: Db): Promise<void> {
  while (lanes.get(db)?.running) await lanes.get(db)!.running
}

/** Whether "Check in now" would work: this week is nearly done and has no check-in yet. */
async function canStart(db: Queryable, ctx: Context): Promise<boolean> {
  const week = weekOf(ctx.today)
  const facts = ctx.current ? await weekFacts(db, ctx, week) : null
  return !!facts && nearlyDone(facts) && !(await rowOf(db, week))
}

/** "Check in now". */
export async function checkinNow(db: Db): Promise<void> {
  if (!(await settings(db))?.enabled) throw new CheckinError('Turn on the weekly check-in first.', 409)
  const ctx = await load(db)
  if (!(await canStart(db, ctx)) || !(await create(db, ctx, weekOf(ctx.today)))) throw new CheckinError('There is no check-in to start now: it needs at most one workout left in your week, and there is one check-in a week.', 409)
}

/** "Try again" after the AI part failed: a new job from the same findings and options. */
export async function retryCheckin(db: Db): Promise<void> {
  const row = await openRow(db)
  if (!row || (await live(db, row)).status !== 'failed') throw new CheckinError('There is nothing to try again.', 409)
  const ctx = await load(db)
  if (ctx.current?.version !== row.version) throw new CheckinError(STALE, 409)
  if (!(await queue(db, ctx, row.week, row.findings.lines, row.options))) throw new CheckinError(BUSY, 409)
  await db.query(`update plan_checkins set status = 'waiting', error = null where week = $1`, [row.week])
}

// ---- What the person decides ----

/** The Monday the new plan version takes over: next week, or this week when the check-in is decided late and no day of it is done yet. */
export async function startsOn(db: Queryable, ctx: Context, week: string): Promise<string> {
  const thisWeek = weekOf(ctx.today)
  if (week === thisWeek) return addDays(thisWeek, 7)
  return (await buildWeek(db, ctx, thisWeek))!.days.some((d) => d.status === 'done') ? addDays(thisWeek, 7) : thisWeek
}

/** What the person ticked, checked against the picks of the AI: any of them, once each, and a swap's choice one of its choices. */
function cleanChosen(given: unknown, row: Row, picks: CheckinResult['picks']): Chosen[] {
  if (!Array.isArray(given) || !given.length) throw new CheckinError('Choose at least one change, or keep the plan.', 400)
  const chosen = given.map((g): Chosen => {
    const pick = picks.find((p) => p.option === g?.option)
    if (!pick) throw new CheckinError('That change is not part of this check-in.', 400)
    const option = row.options.find((o) => o.id === pick.option)!
    if (!option.choices && g.choice !== undefined) throw new CheckinError(`${option.title} has nothing to choose.`, 400)
    const choice = option.choices ? (g.choice ?? pick.choice) : undefined
    if (option.choices && !option.choices.some((c) => c.id === choice)) throw new CheckinError('That exercise is not one of the choices.', 400)
    return { option: option.id, choice }
  })
  if (new Set(chosen.map((c) => c.option)).size !== chosen.length) throw new CheckinError('You chose a change twice.', 400)
  return chosen
}

const optionOf = (row: Row, id: string) => row.options.find((o) => o.id === id)!

/** The words for the version's reason, at most 300 characters. */
function reasonOf(row: Row, chosen: Chosen[]): string {
  const said = chosen.map((c) => {
    const o = optionOf(row, c.option)
    return o.kind === 'swap' ? `${o.title} ${o.choices!.find((x) => x.id === c.choice)!.title}` : o.title
  })
  const text = `Weekly check-in: ${said.join('; ')}.`
  return text.length <= MAX_REASON ? text : `Weekly check-in: ${plural(chosen.length, 'change')}.`
}

/** A weight for a swapped-in exercise only when the person's recent sets support one: at its smallest reps, in whole steps. */
function weightFor(ctx: Context, sessions: Session[], e: PlanExercise): number | undefined {
  const info = ctx.catalogue.get(e.exercise_id!)
  const best = e.reps_min === undefined || isAssisted(info) ? null : supportedWeight(sessions, e.exercise_id!, e.reps_min)
  if (best === null) return undefined
  const step = stepFor(e, ctx.hevy, info)
  const kg = Math.round(Math.floor(best / step + 1e-9) * step * 100) / 100
  return kg > 0 ? kg : undefined
}

/** The last weeks of Hevy history as the plan checks see it. */
const history = (ctx: Context): Session[] =>
  ctx.hevy
    .filter((w) => w.day >= windowStart(ctx.today))
    .map((w) => ({ day: w.day, minutes: null, exercises: w.exercises.map((x) => ({ id: x.exerciseId, title: x.title, sets: x.sets.map((s) => ({ ...s, rpe: null })) })) }))

/**
 * Applies the ticked changes in one transaction: a new plan version (from next week, or from this one when the check-in is
 * decided late and nothing of this week is done), and for fewer days the preference. Twice is refused, so never two versions.
 */
export async function applyCheckin(db: Db, week: string, given: unknown): Promise<void> {
  await transaction(db, async (c) => {
    const row = await rowOf(c, week, true)
    if (!row) throw new CheckinError('Check-in not found.', 404)
    const state = await live(c, row)
    if (state.status !== 'ready') throw new CheckinError(DECIDED, 409)
    const chosen = cleanChosen(given, row, state.result!.picks)
    const ctx = await load(c)
    const newest = ctx.current
    if (newest?.version !== row.version) throw new CheckinError(STALE, 409)

    const start = await startsOn(c, ctx, week)
    const base = withCurrentTargets(ctx, newest)
    const number = weekNumber(base, start)
    const marks = chosen.some((x) => x.option === 'easier_week')
    if (marks && number > base.weeks) throw new CheckinError('Your plan ends before that week, so it has no week to make easier.', 409)
    const sessions = history(ctx)
    const plan = applyChosen(base, row.options, chosen, number, (e) => weightFor(ctx, sessions, e))
    const problem = marks ? easierWeeksProblem(plan) : null
    if (problem) throw new CheckinError(`Your plan cannot have another easier week: it ${problem}.`, 409)
    const broke = limitProblems(base, plan, muscleMap(ctx), ctx.sessionMinutes, DRAFT.sessionOver)
    if (broke.length) throw new CheckinError(broke.join(' '), 400)

    const kinds = chosen.map((x) => optionOf(row, x.option))
    let version: number | null = null
    if (kinds.some((o) => o.kind !== 'fewer_days')) {
      try {
        version = (await writePlan(c, newest.version, plan, reasonOf(row, chosen), AUTHOR, start)).version
      } catch (e) {
        throw e instanceof StalePlan ? new CheckinError(STALE, 409) : e
      }
    }
    const fewer = kinds.find((o) => o.kind === 'fewer_days')
    if (fewer) {
      // The same lock the person's own save of a suggestion takes.
      await c.query('lock table workout_preferences in share row exclusive mode')
      await savePreference(c, 'daysPerWeek', String(fewer.after!.days))
    }
    await c.query(`update plan_checkins set status = 'applied', chosen = $2, result = $3, applied_version = $4, decided_at = now() where week = $1`, [week, JSON.stringify(chosen), JSON.stringify(state.result), version])
    await settleAbout(c, 'checkin', week, ['ready'], 'discarded')
  })
  pushSoon(db)
}

/** "Keep the plan" (or "Done"): nothing changes. */
export async function keepCheckin(db: Db, week: string): Promise<void> {
  await transaction(db, async (c) => {
    const row = await rowOf(c, week, true)
    if (!row) throw new CheckinError('Check-in not found.', 404)
    const state = await live(c, row)
    if (state.status !== 'ready' && state.status !== 'failed') throw new CheckinError(DECIDED, 409)
    await c.query(`update plan_checkins set status = 'kept', result = $2, decided_at = now() where week = $1`, [week, JSON.stringify(state.result)])
    await settleAbout(c, 'checkin', week, ['ready', 'failed'], 'discarded')
  })
}

// ---- What the card shows ----

interface Change { id: string; kind: Option['kind']; title: string; why: string; reason: string; choices: Choice[] | null; choice: string | null }

export async function checkinView(db: Db) {
  const tz = await getTimeZone(db)
  await expireStale(db, localToday(tz))
  const on = await settings(db)
  const ctx = await load(db)
  const row = await openRow(db)
  const state = row && (await live(db, row))
  const done = (await db.query(`select ${COLUMNS} from plan_checkins where status in ('applied', 'kept') and decided_at >= now() - make_interval(days => $1) order by decided_at desc limit 1`, [LAST_DAYS])).rows[0] as Row | undefined
  const picks = state?.status === 'ready' ? state.result!.picks : []
  const week = weekOf(ctx.today)
  // This week, unless it had its check-in or keeps the version before a new one; then next week.
  let next: string | null = null
  for (const w of ctx.current ? [week, addDays(week, 7)] : []) if (next === null && (await weekFacts(db, ctx, w)).covered && !(await rowOf(db, w))) next = w
  return {
    enabled: on?.enabled === true,
    hasPlan: ctx.current !== null,
    helperOnline: helperStatus().online,
    /** The Monday of the week the next check-in is about: this week or the next, null when the plan covers neither. */
    next,
    canStartNow: on?.enabled === true && (await canStart(db, ctx)),
    current:
      row && state
        ? {
            week: row.week,
            status: state.status,
            finished: row.findings.finished,
            error: state.error,
            summary: state.result?.summary ?? null,
            findings: row.findings.lines,
            changes: picks.map((p): Change => {
              const o = optionOf(row, p.option)
              return { id: o.id, kind: o.kind, title: o.title, why: o.why, reason: p.reason, choices: o.choices ?? null, choice: p.choice ?? null }
            }),
            startsOn: state.status === 'ready' && picks.length > 0 ? await startsOn(db, ctx, row.week) : null,
          }
        : null,
    last: done
      ? {
          week: done.week,
          status: done.status as 'applied' | 'kept',
          text: done.status === 'applied' ? `You used ${plural(done.chosen!.length, 'change')} from your check-in for the week of ${shortDay(done.week)}.` : `You kept your plan after your check-in for the week of ${shortDay(done.week)}.`,
        }
      : null,
  }
}

// ---- The AI's answer ----

/** The checks for an answer to a check-in job. */
export const CHECKIN_HANDLER: Handler = {
  rejected: "The check-in did not pass Pewceps' checks:",
  check: async (db, job, output) => {
    const row = (await rowOf(db, job.ref!))!
    const ctx = await load(db)
    // A plan that changed since makes the check-in stale; Apply says so, so the answer is not held to its limits.
    const limits = (chosen: Chosen[]) => {
      const base = ctx.current?.version === row.version ? withCurrentTargets(ctx, ctx.current) : null
      return base ? limitProblems(base, applyChosen(base, row.options, chosen, weekNumber(base, row.week) + 1, () => undefined), muscleMap(ctx), ctx.sessionMinutes, DRAFT.sessionOver) : []
    }
    const verdict = checkAnswer(output, row.options, job.request.prompt, limits)
    return verdict.ok ? { ok: true, result: verdict.result } : verdict
  },
}
