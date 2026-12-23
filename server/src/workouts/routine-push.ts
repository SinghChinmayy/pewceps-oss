/**
 * Keeps one routine in the person's Hevy account up to date with the next workout. This is the only code that ever
 * writes to Hevy, and it does nothing until the person turns it on (hevy_routine.enabled).
 *
 * The rules that keep someone's Hevy account safe:
 * - Only the routine this feature created is ever changed, by the id it stored. Nothing else in the account is touched.
 * - A create is never retried by itself. If it may or may not have happened (timeout, network error, 5xx), the next run
 *   looks for the routine and takes it only if it is certainly ours; otherwise the person decides.
 * - Before each change the routine is read: if the person edited it in Hevy, it is left alone until they say replace it.
 * - A routine deleted in Hevy is not brought back unless the person asks.
 * - One run at a time across processes (an advisory lock), and at least 30 seconds between automatic writes.
 */
import type pg from 'pg'
import type { Db, Queryable } from '../db.js'
import * as hevy from '../hevy.js'
import { HttpError } from '../http.js'
import { getSetting } from '../settings.js'
import { nextDay } from './progress.js'
import { buildRoutine, hashOf, ROUTINE_TITLE, sameRoutine, type RoutineBody } from './routine.js'

/** Any number; every process uses the same one. */
const LOCK = 7_203_104
export const MIN_GAP_MS = 30_000

export type State = 'idle' | 'ok' | 'edited' | 'deleted' | 'unclear' | 'failed'
/** auto: after a sync or a change. The others are a button the person pressed. */
type Mode = 'auto' | 'retry' | 'replace' | 'recreate'
export type Result = 'off' | 'busy' | 'no key' | 'blocked' | 'nothing' | 'unchanged' | 'waiting' | 'sent' | 'adopted' | 'unclear' | 'later' | 'failed' | 'edited' | 'deleted' | 'reset'

/** The request does not fit the state the routine is in: HTTP 409. */
export class RoutineConflict extends Error {}

interface Row {
  enabled: boolean
  routine_id: string | null
  sent: (RoutineBody & { folder_id: number | null }) | null
  sent_hash: string | null
  pending: (RoutineBody & { folder_id: number | null }) | null
  hevy_updated_at: string | null
  sent_at: Date | null
  state: State
  error: string | null
  attempt_at: Date | null
  failed_hash: string | null
  epoch: number
}

const readRow = async (db: Queryable): Promise<Row> => (await db.query('select * from hevy_routine')).rows[0]

/** The Hevy key changed while this run was going: whatever it learned belongs to another account. */
class Reset extends Error {}

/** Writes to the row only while it is the same generation, so an answer to a request made with an old Hevy key is dropped. */
async function save(c: Queryable, row: Row, patch: Record<string, unknown>): Promise<void> {
  const cols = Object.keys(patch)
  const set = cols.map((k, i) => `${k} = $${i + 2}`).join(', ')
  const values = cols.map((k) => (patch[k] !== null && typeof patch[k] === 'object' && !(patch[k] instanceof Date) ? JSON.stringify(patch[k]) : patch[k]))
  if ((await c.query(`update hevy_routine set ${set} where epoch = $1`, [row.epoch, ...values])).rowCount !== 1) throw new Reset()
}

// ---- What went wrong ----

const KEY_TEXT = 'Hevy did not accept the API key. Check it in Settings.'
const LIMIT_TEXT = 'Your Hevy account is at its routine limit. Delete one in Hevy or upgrade, then press Try again.'

interface Problem { kind: 'gone' | 'key' | 'limit' | 'rejected' | 'later'; status: number; text: string }

/** Hevy's own words, made safe to show: no markup, no control characters, never the key, 200 characters at most. */
const tidy = (text: string, key: string) => text.replaceAll(key, '…').replace(/<[^>]*>/g, ' ').replace(/[\x00-\x1f\x7f]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 200)

/** Hevy's error text out of its JSON answer, or the start of whatever else it sent. */
function said(detail: string): string {
  try {
    const body = JSON.parse(detail)
    return String(body?.error ?? body?.message ?? '')
  } catch {
    return detail
  }
}

function problem(e: unknown, key: string): Problem {
  const status = e instanceof HttpError ? e.status : 0
  const detail = e instanceof HttpError ? e.detail : ''
  const text = tidy(said(detail), key) || `Hevy answered HTTP ${status}`
  if (status === 404) return { kind: 'gone', status, text }
  if (status === 401) return { kind: 'key', status, text: KEY_TEXT }
  if (status === 403 && detail.includes('routine-limit-exceeded')) return { kind: 'limit', status, text: LIMIT_TEXT }
  // Nothing answered, or Hevy is busy or broken: not the person's doing and not final.
  if (status === 0 || status === 429 || status >= 500) return { kind: 'later', status, text }
  return { kind: 'rejected', status, text }
}

/** Only a body Hevy refused for its content is not retried as it is; the others wait for the person's button. */
const failure = (p: Problem, hash: string) => ({
  state: 'failed',
  error: p.kind === 'key' || p.kind === 'limit' ? p.text : `Hevy refused it: ${p.text}`,
  failed_hash: p.kind === 'rejected' ? hash : null,
})

// ---- One run ----

/** What each state allows. `gated` is a failure: automatic runs wait, the person's Try again goes on. */
function route(row: Row, mode: Mode): 'create' | 'update' | 'force' | 'gated' | 'lookup' | 'skip' | 'conflict' {
  const s = row.state
  if (mode === 'replace') return s === 'edited' ? 'force' : 'conflict'
  if (mode === 'recreate') return s === 'deleted' || s === 'unclear' ? 'create' : 'conflict'
  if (mode === 'retry') return s === 'unclear' ? 'lookup' : s === 'failed' ? 'gated' : 'conflict'
  if (s === 'unclear') return 'lookup'
  if (s === 'idle') return 'create'
  if (s === 'ok') return 'update'
  return s === 'failed' ? 'gated' : 'skip'
}

const CONFLICT: Record<Exclude<Mode, 'auto'>, string> = {
  retry: 'There is nothing to try again.',
  replace: 'The routine has not been changed in Hevy, so there is nothing to replace.',
  recreate: 'There is no missing routine to create again.',
}

const now = () => new Date(Date.now())

async function locked(c: pg.PoolClient, mode: Mode): Promise<Result> {
  const row = await readRow(c)
  if (!row.enabled) return 'off'
  const key = (await getSetting(c, 'hevy'))?.apiKey
  if (!key) return 'no key'
  const step = route(row, mode)
  if (step === 'conflict') throw new RoutineConflict(CONFLICT[mode as Exclude<Mode, 'auto'>])
  if (step === 'skip') return 'blocked'
  if (step === 'lookup') return lookup(c, row, key)

  const next = await nextDay(c)
  const built = next && buildRoutine(next.day, next.catalogue)
  // The plan ended, or has no day left, or nothing in the day can be sent: leave the routine as it is.
  if (!built?.body) return 'nothing'
  const hash = hashOf(built.body)
  if (mode === 'auto') {
    if (step === 'update' && hash === row.sent_hash) return 'unchanged'
    if (step === 'gated' && (row.failed_hash === null || row.failed_hash === hash)) return 'blocked'
    if (row.attempt_at !== null && Date.now() - row.attempt_at.getTime() < MIN_GAP_MS) return 'waiting'
  }
  return row.routine_id === null ? create(c, row, key, built.body, hash) : update(c, row, key, built.body, hash, step === 'force')
}

/** A call to Hevy: its answer, or what went wrong. Only Hevy's own errors are caught here, never ours. */
async function toHevy<T>(key: string, call: () => Promise<T>): Promise<{ ok: T } | { bad: Problem }> {
  try {
    return { ok: await call() }
  } catch (e) {
    return { bad: problem(e, key) }
  }
}

/** The very first write, or the person's "Create it". Written down before it is sent, so a crash still leaves a trace. */
async function create(c: Queryable, row: Row, key: string, body: RoutineBody, hash: string): Promise<Result> {
  const payload = { ...body, folder_id: null }
  const ahead = { state: 'unclear', error: null, sent: payload, sent_hash: hash, pending: null, attempt_at: now(), routine_id: null, hevy_updated_at: null, failed_hash: null }
  await save(c, row, ahead)
  const made = await toHevy(key, () => hevy.createRoutine(key, payload))
  if ('bad' in made) {
    const p = made.bad
    // Hevy may have made it, so the state stays "unclear" until a later run looks.
    if (p.kind === 'later' && p.status !== 429) return 'unclear'
    // Refused before anything was made: as if nothing had happened (429), or a failure the person sees.
    const undone = { sent: null, sent_hash: null }
    if (p.kind === 'later') {
      await save(c, row, { ...undone, state: 'idle' })
      return 'later'
    }
    await save(c, row, { ...undone, ...failure(p, hash) })
    return 'failed'
  }
  const done = { state: 'ok', routine_id: made.ok.id, hevy_updated_at: made.ok.updated_at, sent_at: now(), error: null }
  await save(c, row, done)
  return 'sent'
}

/** After an unclear create: take a routine from the list only if it is certainly the one we made. Reads only. */
async function lookup(c: Queryable, row: Row, key: string): Promise<Result> {
  const listed = await toHevy(key, () => hevy.listRoutines(key))
  if ('bad' in listed) return 'later'
  const same = listed.ok.items.filter((r) => r.title === ROUTINE_TITLE)
  // Exactly one, with what we sent, made after we started: anything else could be someone else's.
  const ours = same.length === 1 && sameRoutine(same[0], row.sent) && Date.parse(same[0].created_at) >= row.attempt_at!.getTime() ? same[0] : null
  if (!ours) return 'unclear'
  const adopted = { state: 'ok', routine_id: ours.id, hevy_updated_at: ours.updated_at, sent_at: now(), error: null }
  await save(c, row, adopted)
  return 'adopted'
}

/** Hevy would not do it: gone (404), busy or silent (try at the next sync, state kept), or refused (the person sees why). */
async function stop(c: Queryable, row: Row, p: Problem, hash: string): Promise<Result> {
  if (p.kind === 'later') return 'later'
  const gone = p.kind === 'gone'
  await save(c, row, gone ? { state: 'deleted', routine_id: null, error: null } : failure(p, hash))
  return gone ? 'deleted' : 'failed'
}

async function update(c: Queryable, row: Row, key: string, body: RoutineBody, hash: string, force: boolean): Promise<Result> {
  const id = row.routine_id!
  const found = await toHevy(key, () => hevy.getRoutine(key, id))
  if ('bad' in found) return stop(c, row, found.bad, hash)
  const got = found.ok
  if (got === null) return stop(c, row, { kind: 'gone', status: 404, text: '' }, hash)
  // Same time and Hevy adds its own fields, so only a different time AND different content means a person edited it.
  // A request that timed out may have been applied: its body counts as ours too.
  const edited = got.updated_at !== row.hevy_updated_at && !sameRoutine(got, row.sent) && (row.pending === null || !sameRoutine(got, row.pending))
  if (edited && !force) {
    await save(c, row, { state: 'edited', error: null })
    return 'edited'
  }
  // The folder is wherever the person put it.
  const payload = { ...body, folder_id: got.folder_id ?? null }
  await save(c, row, { pending: payload, attempt_at: now() })
  const made = await toHevy(key, () => hevy.updateRoutine(key, id, payload))
  if ('bad' in made) return stop(c, row, made.bad, hash)
  const done = { state: 'ok', sent: payload, sent_hash: hash, pending: null, hevy_updated_at: made.ok.updated_at, sent_at: now(), error: null, failed_hash: null }
  await save(c, row, done)
  return 'sent'
}

/** Runs once, if no other run (in any process) is going. Never throws for what Hevy does; a button that does not fit throws RoutineConflict. */
export async function pushRoutine(db: Db, mode: Mode = 'auto'): Promise<Result> {
  const c = await db.connect()
  try {
    if (!(await c.query('select pg_try_advisory_lock($1)', [LOCK])).rows[0].pg_try_advisory_lock) return 'busy'
    try {
      return await locked(c, mode)
    } catch (e) {
      if (e instanceof Reset) return 'reset'
      throw e
    } finally {
      await c.query('select pg_advisory_unlock($1)', [LOCK])
    }
  } finally {
    c.release()
  }
}

// ---- Triggers ----

interface Lane { running: Promise<void> | null; again: boolean }
const lanes = new WeakMap<Db, Lane>()

/**
 * After a sync or a change that alters the next workout. Returns at once and never fails: a slow or broken Hevy must not
 * hold up, or fail, whatever caused it. Calls made while a run is going share one more run.
 */
export function pushSoon(db: Db): void {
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
        await pushRoutine(db)
      } catch (e) {
        // Hevy errors name the URL and status, never the key.
        console.error(`hevy routine: ${(e as Error).message.slice(0, 200)}`)
      }
    } while (lane.again)
  })().finally(() => {
    lane.running = null
  })
}

/** Resolves when no push started by pushSoon is running (tests and shutdown). */
export async function pushIdle(db: Db): Promise<void> {
  while (lanes.get(db)?.running) await lanes.get(db)!.running
}

// ---- What the person does ----

/** Turns the feature on and sends the first routine. */
export async function enableRoutine(db: Db): Promise<void> {
  if (!(await getSetting(db, 'hevy'))) throw new RoutineConflict('Connect Hevy in Settings first.')
  if (!(await db.query('select 1 from workout_plans limit 1')).rowCount) throw new RoutineConflict('There is no workout plan yet.')
  await db.query('update hevy_routine set enabled = true')
  await pushRoutine(db)
}

/** Turns it off. The routine stays in Hevy (apps cannot delete routines); its id is kept in case it is turned on again. */
export async function disableRoutine(db: Db): Promise<void> {
  await db.query('update hevy_routine set enabled = false')
}

/** The person pressed a button: run it now and wait for the answer. */
export async function act(db: Db, mode: Mode): Promise<Result> {
  const result = await pushRoutine(db, mode)
  if (result === 'busy') throw new RoutineConflict('Another update is running. Try again in a moment.')
  return result
}

/** The Hevy key changed or was removed: it may be another account, so forget the routine and turn off. */
export async function resetRoutine(db: Queryable): Promise<void> {
  await db.query(
    `update hevy_routine set enabled = false, routine_id = null, sent = null, sent_hash = null, pending = null, hevy_updated_at = null,
     sent_at = null, state = 'idle', error = null, attempt_at = null, failed_hash = null, epoch = epoch + 1`,
  )
}

// ---- What Planner shows ----

const MESSAGES: Partial<Record<State, string>> = {
  edited: 'You changed this routine in Hevy. Pewceps will not overwrite your changes unless you say so.',
  deleted: 'You deleted this routine in Hevy. Pewceps will not create it again unless you say so.',
  unclear: 'We could not tell whether Hevy created it.',
}

export async function routineView(db: Queryable) {
  const row = await readRow(db)
  const next = await nextDay(db)
  const built = next && buildRoutine(next.day, next.catalogue)
  return {
    enabled: row.enabled,
    state: row.enabled ? row.state : ('off' as const),
    title: ROUTINE_TITLE,
    sentAt: row.sent_at?.toISOString() ?? null,
    skipped: built?.skipped ?? [],
    error: MESSAGES[row.state] ?? row.error,
    hasKey: (await getSetting(db, 'hevy')) !== null,
    /** The routine is in the person's Hevy account (and stays there when this is off). */
    hasRoutine: row.routine_id !== null,
    preview: built?.preview ?? [],
  }
}
