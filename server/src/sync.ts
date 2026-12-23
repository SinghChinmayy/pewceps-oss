import type pg from 'pg'
import { transaction, type Db, type Queryable } from './db.js'
import * as hevy from './hevy.js'
import * as ow from './ow.js'
import { getSetting, getTimeZone, setSetting, type HevySettings, type OwSettings } from './settings.js'
import { ensureSource } from './sources.js'
import { METRICS, type DataType } from './types.js'
import { refreshCatalogue } from './workouts/exercises.js'
import { checkinSoon } from './workouts/checkin.js'
import { pushSoon } from './workouts/routine-push.js'

export type Provider = 'openwearables' | 'hevy'
export const JOBS: { provider: Provider; type: DataType }[] = [
  { provider: 'openwearables', type: 'weight' },
  { provider: 'openwearables', type: 'steps' },
  { provider: 'openwearables', type: 'sleep' },
  { provider: 'openwearables', type: 'workouts' },
  { provider: 'hevy', type: 'workouts' },
  { provider: 'hevy', type: 'measurements' },
  { provider: 'openwearables', type: 'heart_rate' },
]

const HISTORY_START = '2000-01-01T00:00:00Z'
const WINDOW_DAYS = 7
const DAY_MS = 86_400_000
/** A sample covering nearly a day is that day's total, whether or not it is flagged. */
const DAY_TOTAL_SECONDS = 23 * 3600

type Mode = 'initial' | 'resync' | 'window'

const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null)
const int = (v: unknown): number | null => (num(v) === null ? null : Math.round(v as number))

function time(v: unknown, what: string): string {
  if (typeof v !== 'string' || Number.isNaN(Date.parse(v))) throw new Error(`Unexpected ${what}: missing or bad time`)
  return v
}

/** Offset written in an ISO timestamp, to keep what the upstream sent. */
const offsetOf = (iso: string) => /(Z|[+-]\d{2}:\d{2})$/.exec(iso)?.[1]?.replace('Z', '+00:00') ?? null

/** Calendar date of an instant in its own offset. */
function localDay(iso: string, offset: string | null): string {
  const m = /^([+-])(\d{2}):(\d{2})$/.exec(offset ?? '')
  const shift = m ? (m[1] === '-' ? -1 : 1) * (Number(m[2]) * 60 + Number(m[3])) * 60_000 : 0
  return new Date(Date.parse(iso) + shift).toISOString().slice(0, 10)
}

const providerOf = (item: any) => String(item.source?.provider ?? 'unknown')
const appOf = (item: any) => String(item.source?.source ?? '')
const deviceOf = (item: any) => String(item.source?.device_id ?? item.source?.device ?? '')

function sourceCache(c: pg.PoolClient, type: DataType) {
  const ids = new Map<string, number>()
  return async (provider: string, app: string) => {
    const key = `${provider}\n${app}`
    let id = ids.get(key)
    if (id === undefined) ids.set(key, (id = await ensureSource(c, type, provider, app)))
    return id
  }
}

// ---- Open Wearables ----

interface Window {
  /** null = all history */
  since: { at: string; day: string } | null
  end: string
}

// Open Wearables replaces its own rows: not Hevy's, and not entries logged through MCP.
const NOT_HEVY = `source_id in (select id from sources where provider not in ('hevy', 'pewceps'))`

async function fetchOw(c: pg.PoolClient, conn: OwSettings, type: DataType, w: Window): Promise<{ deleted: number; inserted: number }> {
  const table = type // weight, steps, sleep, workouts
  const timeColumn = type === 'weight' || type === 'steps' ? 'at' : 'start_at'
  const where =
    w.since === null
      ? NOT_HEVY
      : type === 'steps'
        ? `${NOT_HEVY} and ((day is null and at >= $1) or day >= $2)`
        : `${NOT_HEVY} and ${timeColumn} >= $1`
  const params = w.since === null ? [] : type === 'steps' ? [w.since.at, w.since.day] : [w.since.at]
  const deleted = (await c.query(`delete from ${table} where ${where}`, params)).rowCount ?? 0

  const source = sourceCache(c, type)
  const user = `/users/${encodeURIComponent(conn.userId)}`
  const start = w.since?.at ?? HISTORY_START
  let inserted = 0

  if (type === 'weight' || type === 'steps') {
    const sampled = new Set<number>()
    const query = { types: type, start_time: start, end_time: w.end, resolution: 'raw', limit: '1000' }
    for await (const page of ow.pages(conn, `${user}/timeseries`, query)) {
      for (const s of page) {
        const at = time(s.timestamp, 'sample')
        const value = num(s.value)
        if (value === null) throw new Error('Unexpected sample: no value')
        const sourceId = await source(providerOf(s), appOf(s))
        sampled.add(sourceId)
        if (type === 'weight') {
          await c.query(
            `insert into weight (source_id, device, at, zone_offset, kg, raw) values ($1,$2,$3,$4,$5,$6)
             on conflict (source_id, device, at) do update set kg = excluded.kg, raw = excluded.raw`,
            [sourceId, deviceOf(s), at, s.zone_offset ?? null, value, s],
          )
        } else {
          const daily = s.is_daily_total === true || (num(s.window_seconds) ?? 0) >= DAY_TOTAL_SECONDS
          await c.query(
            `insert into steps (source_id, device, at, zone_offset, value, daily_total, raw) values ($1,$2,$3,$4,$5,$6,$7)
             on conflict (source_id, device, at, daily_total) do update set value = greatest(steps.value, excluded.value), raw = excluded.raw`,
            [sourceId, deviceOf(s), at, s.zone_offset ?? null, value, daily, s],
          )
        }
        inserted++
      }
    }
    if (type === 'steps') {
      // Some providers only store a day's total, which raw reads do not return. Take OW's daily
      // figures for sources that had no raw samples at all, so nothing is counted twice.
      const daily = { types: 'steps', resolution: '1day', limit: '1000', start_time: w.since?.day ?? '2000-01-01', end_time: w.end.slice(0, 10) }
      for await (const page of ow.pages(conn, `${user}/timeseries`, daily)) {
        for (const s of page) {
          const at = time(s.timestamp, 'daily total')
          const value = num(s.value)
          if (value === null) throw new Error('Unexpected daily total: no value')
          const sourceId = await source(providerOf(s), appOf(s))
          if (sampled.has(sourceId)) continue
          const day = localDay(at, s.zone_offset ?? null)
          await c.query(
            `insert into steps (source_id, device, at, day, zone_offset, value, daily_total, raw) values ($1,$2,$3,$4,$5,$6,true,$7)
             on conflict (source_id, device, at, daily_total) do update set value = greatest(steps.value, excluded.value), raw = excluded.raw`,
            [sourceId, deviceOf(s), at, day, s.zone_offset ?? null, value, s],
          )
          inserted++
        }
      }
    }
  } else if (type === 'sleep') {
    const query = { start_date: start, end_date: w.end, include: 'stages', limit: '1000' }
    for await (const page of ow.pages(conn, `${user}/events/sleep`, query)) {
      for (const s of page) {
        const stages = s.stages ?? {}
        const awake = int(stages.awake_minutes)
        const asleep =
          int(s.sleep_duration_seconds) ??
          Math.max(0, (int(s.time_in_bed_seconds) ?? int(s.duration_seconds) ?? 0) - (awake ?? 0) * 60)
        await c.query(
          `insert into sleep (source_id, ext_id, start_at, end_at, zone_offset, asleep_s, in_bed_s, deep_min, light_min, rem_min, awake_min, is_nap, raw)
           values ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13) on conflict (source_id, ext_id) do update set
           start_at = excluded.start_at, end_at = excluded.end_at, asleep_s = excluded.asleep_s, raw = excluded.raw`,
          [
            await source(providerOf(s), appOf(s)), String(s.id), time(s.start_time, 'sleep'), time(s.end_time, 'sleep'),
            s.zone_offset ?? null, asleep, int(s.time_in_bed_seconds), int(stages.deep_minutes), int(stages.light_minutes),
            int(stages.rem_minutes), awake, s.is_nap === true, s,
          ],
        )
        inserted++
      }
    }
  } else {
    const query = { start_date: start, end_date: w.end, limit: '1000' }
    for await (const page of ow.pages(conn, `${user}/events/workouts`, query)) {
      for (const s of page) {
        await c.query(
          `insert into workouts (source_id, ext_id, start_at, end_at, zone_offset, kind, title, duration_s, calories, distance_m, avg_hr, raw)
           values ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12) on conflict (source_id, ext_id) do update set
           start_at = excluded.start_at, end_at = excluded.end_at, raw = excluded.raw`,
          [
            await source(providerOf(s), appOf(s)), String(s.id), time(s.start_time, 'workout'), time(s.end_time, 'workout'),
            s.zone_offset ?? null, s.type ?? null, s.name ?? null, int(s.duration_seconds), num(s.calories_kcal),
            num(s.distance_meters), int(s.avg_heart_rate_bpm), s,
          ],
        )
        inserted++
      }
    }
  }
  return { deleted, inserted }
}

// ---- Heart rate ----

const BATCH = 5000

interface HeartDay { day: string; from: number; to: number; parts: string[] }

/** The days upstream has heart rate for, newest first. One cheap request covers all history. */
async function heartDays(conn: OwSettings, user: string): Promise<HeartDay[]> {
  const days = new Map<string, HeartDay>()
  const end = new Date(Date.now() + 2 * DAY_MS).toISOString().slice(0, 10)
  const query = { types: 'heart_rate', resolution: '1day', limit: '1000', start_time: HISTORY_START.slice(0, 10), end_time: end }
  for await (const page of ow.pages(conn, `${user}/timeseries`, query)) {
    for (const s of page) {
      const at = time(s.timestamp, 'daily summary')
      const from = Date.parse(at)
      const to = s.period_end ? Date.parse(time(s.period_end, 'daily summary')) : from + DAY_MS
      const day = localDay(at, s.zone_offset ?? offsetOf(at))
      let d = days.get(day)
      if (!d) days.set(day, (d = { day, from, to, parts: [] }))
      d.from = Math.min(d.from, from)
      d.to = Math.max(d.to, to)
      const { count, avg, min, max } = s.stats ?? {}
      d.parts.push(JSON.stringify([providerOf(s), appOf(s), deviceOf(s), count, avg ?? s.value, min, max]))
    }
  }
  return [...days.values()].sort((a, b) => b.day.localeCompare(a.day))
}

/**
 * Reads heart rate one day at a time, committing each, so a long import resumes where it stopped.
 * Only days whose upstream summary changed are read, which also catches data that arrives late.
 */
async function syncHeartRate(db: Db, conn: OwSettings, full: boolean, checkStale: () => void) {
  const user = `/users/${encodeURIComponent(conn.userId)}`
  if (full) await db.query('delete from heart_rate_fetched')
  const owner = await getSetting(db, 'heartRateUser')
  // Another person's readings are dropped only once the new user's data has been read.
  let replace = owner !== null && owner !== conn.userId
  const takeOver = async (c: pg.PoolClient) => {
    if (replace) {
      await c.query('delete from heart_rate')
      await c.query('delete from heart_rate_days')
      await c.query('delete from heart_rate_fetched')
    }
    await setSetting(c, 'heartRateUser', conn.userId)
  }

  const days = await heartDays(conn, user)
  const { rows } = await db.query('select day, fingerprint from heart_rate_fetched')
  const fetched = new Map<string, string>(replace ? [] : rows.map((r) => [r.day, r.fingerprint]))

  for (const { day, from, to, parts } of days) {
    checkStale()
    const fingerprint = parts.sort().join()
    if (fetched.get(day) === fingerprint) continue
    // The whole day is fetched before anything is written, so no transaction waits on the network.
    const readings = new Map<string, { provider: string; app: string; device: string; at: string; bpm: number }>()
    const query = {
      types: 'heart_rate', resolution: 'raw', limit: '1000',
      start_time: new Date(from).toISOString(), end_time: new Date(to).toISOString(),
    }
    for await (const page of ow.pages(conn, `${user}/timeseries`, query)) {
      checkStale()
      for (const s of page) {
        const at = time(s.timestamp, 'heart rate sample')
        const bpm = num(s.value)
        if (bpm === null) throw new Error('Unexpected heart rate sample: no value')
        const provider = providerOf(s)
        const app = appOf(s)
        readings.set(`${provider}\n${app}\n${Date.parse(at)}`, { provider, app, device: deviceOf(s), at, bpm })
      }
    }
    // A listed day with no readings is left to be tried again.
    if (!readings.size) continue
    await transaction(db, async (c) => {
      await takeOver(c)
      const source = sourceCache(c, 'heart_rate')
      const all = [...readings.values()]
      for (let i = 0; i < all.length; i += BATCH) {
        const batch = all.slice(i, i + BATCH)
        const ids: number[] = []
        for (const r of batch) ids.push(await source(r.provider, r.app))
        await c.query(
          `insert into heart_rate (source_id, at, device, bpm)
           select * from unnest($1::int[], $2::timestamptz[], $3::text[], $4::real[])
           on conflict (source_id, at) do update set device = excluded.device, bpm = excluded.bpm
           where (heart_rate.device, heart_rate.bpm) is distinct from (excluded.device, excluded.bpm)`,
          [ids, batch.map((r) => r.at), batch.map((r) => r.device), batch.map((r) => r.bpm)],
        )
      }
      await c.query('delete from heart_rate_days where day = $1', [day])
      await c.query(
        `insert into heart_rate_days (day, source_id, n, first_at, last_at)
         select $1, source_id, count(*), min(at), max(at) from heart_rate
         where source_id in (select source_id from source_prefs where type = 'heart_rate') and at >= $2 and at < $3
         group by source_id`,
        [day, query.start_time, query.end_time],
      )
      await c.query(
        `insert into heart_rate_fetched (day, fingerprint) values ($1, $2)
         on conflict (day) do update set fingerprint = excluded.fingerprint`,
        [day, fingerprint],
      )
      checkStale()
    })
    replace = false
  }
  // The new user has no heart rate at all.
  if (replace) await transaction(db, takeOver)
}

// ---- Hevy ----

async function upsertHevyWorkout(c: pg.PoolClient, sourceId: number, w: any) {
  if (!w?.id) throw new Error('Unexpected Hevy workout: no id')
  const start = time(w.start_time, 'Hevy workout')
  const end = typeof w.end_time === 'string' && !Number.isNaN(Date.parse(w.end_time)) ? w.end_time : null
  const duration = end ? Math.max(0, Math.round((Date.parse(end) - Date.parse(start)) / 1000)) : null
  await c.query(
    `insert into workouts (source_id, ext_id, start_at, end_at, zone_offset, kind, title, duration_s, raw)
     values ($1,$2,$3,$4,$5,'strength_training',$6,$7,$8) on conflict (source_id, ext_id) do update set
     start_at = excluded.start_at, end_at = excluded.end_at, zone_offset = excluded.zone_offset,
     title = excluded.title, duration_s = excluded.duration_s, raw = excluded.raw`,
    [sourceId, String(w.id), start, end, offsetOf(start), w.title ?? null, duration, w],
  )
}

const HEVY_ONLY = `source_id in (select id from sources where provider = 'hevy')`
const KEPT = 'returned no data, so the stored records were kept'

async function syncHevyWorkouts(c: pg.PoolClient, key: string, mode: Mode, cursor: string | null) {
  // Taken before fetching, with an hour of overlap for clock differences; re-applying events is harmless.
  const next = new Date(Date.now() - 3600_000).toISOString()
  const sourceId = () => ensureSource(c, 'workouts', 'hevy', 'hevy')
  if (mode === 'window' && cursor) {
    const { items } = await hevy.listAll(key, '/v1/workouts/events', 'events', { since: cursor })
    // Newest first from Hevy; apply oldest first so the latest event wins.
    for (const event of items.reverse()) {
      if (event.type === 'deleted' && event.id) {
        await c.query(`delete from workouts where ${HEVY_ONLY} and ext_id = $1`, [String(event.id)])
      } else if (event.type === 'updated') {
        await upsertHevyWorkout(c, await sourceId(), event.workout)
      } else throw new Error(`Unexpected Hevy workout event: ${String(event.type)}`)
    }
  } else {
    const { items, missing } = await hevy.listAll(key, '/v1/workouts', 'workouts')
    if (!missing) {
      const deleted = (await c.query(`delete from workouts where ${HEVY_ONLY}`)).rowCount ?? 0
      if (mode === 'resync' && deleted > 0 && items.length === 0) throw new Error(`Hevy ${KEPT}`)
    }
    if (items.length) {
      const id = await sourceId()
      for (const w of items) await upsertHevyWorkout(c, id, w)
    }
  }
  return next
}

/** Measurements have no change feed, so every sync reads them all and replaces them. */
async function syncHevyMeasurements(c: pg.PoolClient, key: string) {
  const { items, missing } = await hevy.listAll(key, '/v1/body_measurements', 'body_measurements')
  if (missing) return
  await c.query(`delete from measurements where ${HEVY_ONLY}`)
  await c.query(`delete from weight where ${HEVY_ONLY}`)
  for (const m of items) {
    const day = typeof m?.date === 'string' ? m.date.slice(0, 10) : ''
    if (!/^\d{4}-\d{2}-\d{2}$/.test(day)) throw new Error('Unexpected Hevy body measurement: no date')
    const metrics: Record<string, number> = {}
    for (const k of METRICS) {
      const v = num(m[k])
      if (v !== null) metrics[k] = v
    }
    const id = await ensureSource(c, 'measurements', 'hevy', 'hevy')
    await c.query(
      `insert into measurements (source_id, day, metrics, raw) values ($1,$2,$3,$4)
       on conflict (source_id, day) do update set metrics = excluded.metrics, raw = excluded.raw`,
      [id, day, metrics, m],
    )
    if (metrics.weight_kg !== undefined) {
      await ensureSource(c, 'weight', 'hevy', 'hevy')
      await c.query(
        `insert into weight (source_id, at, day, kg, raw) values ($1,$2,$3,$4,$5)
         on conflict (source_id, device, at) do update set kg = excluded.kg, raw = excluded.raw`,
        [id, `${day}T12:00:00Z`, day, metrics.weight_kg, m],
      )
    }
  }
}

// ---- Runner ----

class Stale extends Error {}

/** One run at a time; a request made meanwhile queues one more. */
class Lane {
  current: Promise<void> | null = null
  private queued: { full: boolean } | null = null
  private work: (full: boolean) => Promise<void>

  constructor(work: (full: boolean) => Promise<void>) {
    this.work = work
  }

  run(full: boolean): Promise<void> {
    if (this.current) {
      this.queued = { full: full || (this.queued?.full ?? false) }
      return this.current
    }
    this.current = (async () => {
      let next: { full: boolean } | null = { full }
      while (next) {
        await this.work(next.full)
        next = this.queued
        this.queued = null
      }
    })().finally(() => {
      this.current = null
    })
    return this.current
  }
}

export class Syncer {
  private db: Db
  private generations: Record<Provider, number> = { openwearables: 0, hevy: 0 }
  private main = new Lane((full) => this.pass(JOBS.filter((j) => j.type !== 'heart_rate'), full))
  // Heart rate history takes many minutes, so it has its own lane and does not hold up the rest.
  private heart = new Lane(async (full) => {
    await this.main.current
    await this.pass(JOBS.filter((j) => j.type === 'heart_rate'), full)
  })

  constructor(db: Db) {
    this.db = db
  }

  get running() {
    return this.main.current !== null || this.heart.current !== null
  }

  /** Call when a connection changes: results already being fetched with the old one are discarded. */
  async connectionChanged(provider: Provider, newAccount: boolean) {
    this.generations[provider]++
    if (newAccount) {
      await this.db.query(
        'update sync_state set full_done = false, cursor = null, last_success = null, last_error = null where provider = $1',
        [provider],
      )
    }
  }

  /** Runs a sync, or queues one more if a sync is already running. Resolves when the work is done. */
  run(full = false): Promise<void> {
    const main = this.main.run(full)
    return Promise.all([main, this.heart.run(full)]).then(() => {})
  }

  private async pass(jobs: typeof JOBS, full: boolean) {
    for (const job of jobs) {
      try {
        await this.job(job.provider, job.type, full)
      } catch (e) {
        console.error(`sync ${job.provider}/${job.type}: could not record the result: ${(e as Error).message}`)
      }
    }
  }

  private async refreshExercises(apiKey: string, full: boolean, checkStale: () => void) {
    try {
      await refreshCatalogue(this.db, apiKey, full, checkStale)
    } catch (e) {
      // Hevy errors name the URL and status, never the key.
      if (!(e instanceof Stale)) console.error(`sync hevy/exercises failed: ${(e as Error).message.slice(0, 500)}`)
    }
  }

  private async job(provider: Provider, type: DataType, full: boolean) {
    const generation = this.generations[provider]
    const conn = provider === 'hevy' ? await getSetting(this.db, 'hevy') : await getSetting(this.db, 'ow')
    if (!conn) return
    const { rows } = await this.db.query(
      `insert into sync_state (provider, type, last_attempt) values ($1, $2, now())
       on conflict (provider, type) do update set last_attempt = now() returning full_done, cursor`,
      [provider, type],
    )
    const mode: Mode = !rows[0].full_done ? 'initial' : full ? 'resync' : 'window'
    const checkStale = () => {
      if (generation !== this.generations[provider]) throw new Stale()
    }
    const succeeded = (c: Queryable, cursor: string | null) =>
      c.query(
        'update sync_state set last_success = now(), last_error = null, full_done = true, cursor = $3 where provider = $1 and type = $2',
        [provider, type, cursor],
      )
    try {
      if (type === 'heart_rate') {
        await syncHeartRate(this.db, conn as OwSettings, full, checkStale)
        checkStale()
        await succeeded(this.db, null)
        return
      }
      await transaction(this.db, async (c) => {
        let cursor: string | null = null
        if (provider === 'hevy') {
          const { apiKey } = conn
          if (type === 'workouts') cursor = await syncHevyWorkouts(c, apiKey, mode, rows[0].cursor)
          else await syncHevyMeasurements(c, apiKey)
        } else {
          const tz = await getTimeZone(c)
          let since: Window['since'] = null
          if (mode === 'window') {
            const r = await c.query(
              `select d::date::text as day, (d::date::timestamp at time zone $1) as at
               from (select (now() at time zone $1)::date - $2::int as d) x`,
              [tz, WINDOW_DAYS],
            )
            since = { day: r.rows[0].day, at: r.rows[0].at.toISOString() }
          }
          const end = new Date(Date.now() + 2 * DAY_MS).toISOString()
          const { deleted, inserted } = await fetchOw(c, conn as OwSettings, type, { since, end })
          if (mode === 'resync' && deleted > 0 && inserted === 0) throw new Error(`Open Wearables ${KEPT}`)
        }
        checkStale()
        await succeeded(c, cursor)
      })
      // After the commit and on its own: the exercise list must never fail or undo the workout sync.
      if (provider === 'hevy' && type === 'workouts') {
        await this.refreshExercises((conn as HevySettings).apiKey, mode !== 'window', checkStale)
        // A done workout moves "next" on. Does nothing unless the person turned the Hevy routine on; never delays the sync.
        pushSoon(this.db)
        // The end of a training week is seen in the synced workouts. Does nothing until the person turns it on; never delays the sync.
        checkinSoon(this.db)
      }
    } catch (e) {
      if (e instanceof Stale || generation !== this.generations[provider]) return
      const message = (e as Error).message.slice(0, 500)
      console.error(`sync ${provider}/${type} failed: ${message}`)
      await this.db.query('update sync_state set last_error = $3 where provider = $1 and type = $2', [provider, type, message])
    }
  }
}
