import type { Queryable } from './db.js'
import { getTimeZone } from './settings.js'
import { isOn, rankedSources, type RankedSource } from './sources.js'
import { DATA_TYPES, METRICS, type DataType } from './types.js'

export interface Point {
  day: string
  sourceId: number
  value: number
  deep?: number | null
  light?: number | null
  rem?: number | null
  awake?: number | null
}

export const RANGES: Record<string, number | null> = { '30d': 30, '90d': 90, '1y': 365, all: null }

export const today = (tz: string) => new Intl.DateTimeFormat('en-CA', { timeZone: tz }).format(new Date())

const stampFormats = new Map<string, Intl.DateTimeFormat>()

/** 'YYYY-MM-DD HH:MM' on the clock of the time zone. */
export function localStamp(at: Date | number, tz: string): string {
  let format = stampFormats.get(tz)
  if (!format) {
    const parts = { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' } as const
    format = new Intl.DateTimeFormat('sv-SE', { timeZone: tz, ...parts })
    stampFormats.set(tz, format)
  }
  return format.format(at)
}

export function addDays(day: string, n: number): string {
  const d = new Date(`${day}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + n)
  return d.toISOString().slice(0, 10)
}

/** Monday of the day's week. */
export const weekOf = (day: string) => addDays(day, -((new Date(`${day}T00:00:00Z`).getUTCDay() + 6) % 7))

interface Span { start: number; end: number; size: number }

/** Keeps the largest of overlapping records, so one app with two device rows is not counted twice. */
export function withoutOverlaps<T>(items: T[], span: (t: T) => Span): T[] {
  const kept: { item: T; span: Span }[] = []
  for (const item of [...items].sort((a, b) => span(b).size - span(a).size)) {
    const s = span(item)
    if (!kept.some((k) => s.start < k.span.end && k.span.start < s.end)) kept.push({ item, span: s })
  }
  return kept.map((k) => k.item)
}

function groupBy<T>(items: T[], key: (t: T) => string): T[][] {
  const groups = new Map<string, T[]>()
  for (const item of items) {
    const k = key(item)
    const group = groups.get(k)
    if (group) group.push(item)
    else groups.set(k, [item])
  }
  return [...groups.values()]
}

async function sleepRows(db: Queryable, tz: string) {
  const { rows } = await db.query(
    `select source_id, start_at, end_at, asleep_s, deep_min, light_min, rem_min, awake_min, is_nap,
     to_char((end_at at time zone $1)::date, 'YYYY-MM-DD') as local_day from sleep order by end_at desc`,
    [tz],
  )
  return rows
}

/** One source's sleep on one local day: the day the sleep ends on. */
export interface Night {
  day: string
  sourceId: number
  /** The sleep rows kept: no naps, and of overlapping records only the largest, so a night is never counted twice. */
  kept: any[]
  asleepS: number
}

/** Every source's nights, newest sleep first. A night with fragments (a wake-up in the middle) is one night. */
export async function nights(db: Queryable, tz: string): Promise<Night[]> {
  const rows = (await sleepRows(db, tz)).filter((r) => !r.is_nap)
  return groupBy(rows, (r) => `${r.source_id} ${r.local_day}`).map((group) => {
    const kept = withoutOverlaps(group, (r) => ({ start: r.start_at.getTime(), end: r.end_at.getTime(), size: r.asleep_s }))
    return { day: group[0].local_day, sourceId: group[0].source_id, kept, asleepS: kept.reduce((n, r) => n + r.asleep_s, 0) }
  })
}

async function workoutRows(db: Queryable, tz: string) {
  const { rows } = await db.query(
    `select source_id, ext_id, start_at, end_at, zone_offset, kind, title, duration_s, calories, distance_m, avg_hr,
     to_char((start_at at time zone $1)::date, 'YYYY-MM-DD') as local_day from workouts order by start_at desc`,
    [tz],
  )
  return rows
}

const workoutSpan = (w: any): Span => {
  const start = w.start_at.getTime()
  const end = w.end_at?.getTime() ?? start + (w.duration_s ?? 0) * 1000
  return { start, end: Math.max(end, start + 1), size: end - start }
}

/** One value per source per day, oldest first. For workouts the value is that day's session count. */
export async function dailyPoints(db: Queryable, type: DataType, tz: string, metric = 'weight_kg'): Promise<Point[]> {
  let points: Point[]
  if (type === 'weight') {
    const { rows } = await db.query(
      `select source_id, to_char(coalesce(day, (at at time zone $1)::date), 'YYYY-MM-DD') as local_day,
       (array_agg(kg order by at desc))[1] as value from weight group by 1, 2`,
      [tz],
    )
    points = rows.map((r) => ({ day: r.local_day, sourceId: r.source_id, value: r.value }))
  } else if (type === 'steps') {
    // Per device: a stated daily total replaces that day's samples. Per app: the largest device, never the sum.
    const { rows } = await db.query(
      `select source_id, to_char(local_day, 'YYYY-MM-DD') as local_day, max(total) as value from (
         select source_id, device, coalesce(day, (at at time zone $1)::date) as local_day,
           coalesce(max(value) filter (where daily_total), sum(value) filter (where not daily_total)) as total
         from steps group by 1, 2, 3
       ) d group by 1, 2`,
      [tz],
    )
    points = rows.map((r) => ({ day: r.local_day, sourceId: r.source_id, value: Math.round(r.value) }))
  } else if (type === 'sleep') {
    points = (await nights(db, tz)).map(({ day, sourceId, kept, asleepS }) => {
      const sum = (k: string) => (kept.some((r) => r[k] !== null) ? kept.reduce((n, r) => n + (r[k] ?? 0), 0) : null)
      const hours = (m: number | null) => (m === null ? null : m / 60)
      return {
        day,
        sourceId,
        value: asleepS / 3600,
        deep: hours(sum('deep_min')),
        light: hours(sum('light_min')),
        rem: hours(sum('rem_min')),
        awake: hours(sum('awake_min')),
      }
    })
  } else if (type === 'workouts') {
    points = groupBy(await workoutRows(db, tz), (r) => `${r.source_id} ${r.local_day}`).map((group) => ({
      day: group[0].local_day,
      sourceId: group[0].source_id,
      value: withoutOverlaps(group, workoutSpan).length,
    }))
  } else {
    const { rows } = await db.query(
      `select source_id, to_char(day, 'YYYY-MM-DD') as local_day, (metrics->>$1)::float8 as value
       from measurements where metrics ? $1`,
      [metric],
    )
    points = rows.map((r) => ({ day: r.local_day, sourceId: r.source_id, value: r.value }))
  }
  return points.sort((a, b) => a.day.localeCompare(b.day) || a.sourceId - b.sourceId)
}

/** One point per day from the highest-priority source that is on and has data that day. */
export function winners(points: Point[], ranked: RankedSource[]): Point[] {
  const rank = new Map(ranked.filter(isOn).map((s, i) => [s.id, i]))
  const best = new Map<string, Point>()
  for (const p of points) {
    const r = rank.get(p.sourceId)
    if (r === undefined) continue
    const held = best.get(p.day)
    if (!held || r < rank.get(held.sourceId)!) best.set(p.day, p)
  }
  return [...best.values()].sort((a, b) => a.day.localeCompare(b.day))
}

/** Sessions per week per source, with empty weeks filled so the chart shows gaps as zero. */
export function weekly(points: Point[], from: string | null, to: string): Point[] {
  const out: Point[] = []
  for (const group of groupBy(points, (p) => String(p.sourceId))) {
    const counts = new Map<string, number>()
    for (const p of group) counts.set(weekOf(p.day), (counts.get(weekOf(p.day)) ?? 0) + p.value)
    const first = weekOf(from ?? group[0].day)
    for (let week = first; week <= to; week = addDays(week, 7)) {
      out.push({ day: week, sourceId: group[0].sourceId, value: counts.get(week) ?? 0 })
    }
  }
  return out
}

export async function measurementMetrics(db: Queryable): Promise<string[]> {
  const { rows } = await db.query('select distinct jsonb_object_keys(metrics) as k from measurements')
  const held = new Set(rows.map((r) => r.k))
  return METRICS.filter((m) => held.has(m))
}

export async function typeView(db: Queryable, type: DataType, range: string, metric?: string) {
  const tz = await getTimeZone(db)
  const ranked = await rankedSources(db, type)
  const metrics = type === 'measurements' ? await measurementMetrics(db) : []
  const chosen = metric && metrics.includes(metric) ? metric : (metrics.find((m) => m !== 'weight_kg') ?? metrics[0])
  const all = await dailyPoints(db, type, tz, chosen)
  const end = today(tz)
  const days = RANGES[range]
  const from = days ? addDays(end, 1 - days) : null

  const onIds = new Set(ranked.filter(isOn).map((s) => s.id))
  let points = all.filter((p) => onIds.has(p.sourceId) && (!from || p.day >= from))
  if (type === 'workouts') points = weekly(points, from, end)

  const stats = await recordStats(db, type, tz)
  return {
    type,
    metric: chosen ?? null,
    metrics,
    from: from ?? points.reduce((a, p) => (p.day < a ? p.day : a), end),
    to: end,
    timeZone: tz,
    sources: ranked.map((s) => ({ ...s, on: isOn(s), ...(stats.get(s.id) ?? { count: 0, first: null, last: null }) })),
    points,
  }
}

interface Stat { count: number; first: string; last: string }

async function recordStats(db: Queryable, type: DataType, tz: string): Promise<Map<number, Stat>> {
  const out = new Map<number, Stat>()
  const add = (sourceId: number, day: string) => {
    const s = out.get(sourceId)
    if (!s) out.set(sourceId, { count: 1, first: day, last: day })
    else {
      s.count++
      if (day < s.first) s.first = day
      if (day > s.last) s.last = day
    }
  }
  for (const r of await records(db, type, tz)) add(r.sourceId, r.day)
  return out
}

export interface Row {
  day: string
  sourceId: number
  [field: string]: unknown
}

/** What the record table lists, newest first. */
export async function records(db: Queryable, type: DataType, tz: string): Promise<Row[]> {
  if (type === 'weight') {
    const { rows } = await db.query(
      `select source_id, kg, zone_offset, day is not null as date_only, at,
       to_char(coalesce(day, (at at time zone $1)::date), 'YYYY-MM-DD') as local_day from weight order by local_day desc, at desc`,
      [tz],
    )
    return rows.map((r) => ({ day: r.local_day, sourceId: r.source_id, value: r.kg, at: r.date_only ? null : r.at }))
  }
  if (type === 'steps') {
    return (await dailyPoints(db, type, tz)).reverse() as unknown as Row[]
  }
  if (type === 'sleep') {
    return (await sleepRows(db, tz)).map((r) => ({
      day: r.local_day,
      sourceId: r.source_id,
      value: r.asleep_s / 3600,
      at: r.start_at,
      end: r.end_at,
      nap: r.is_nap,
    }))
  }
  if (type === 'workouts') {
    return (await workoutRows(db, tz)).map((r) => ({
      day: r.local_day,
      sourceId: r.source_id,
      id: r.ext_id,
      at: r.start_at,
      title: r.title,
      kind: r.kind,
      durationS: r.duration_s,
      calories: r.calories,
      distanceM: r.distance_m,
      avgHr: r.avg_hr,
    }))
  }
  const { rows } = await db.query(
    `select source_id, to_char(day, 'YYYY-MM-DD') as local_day, metrics from measurements order by day desc`,
  )
  return rows.map((r) => ({ day: r.local_day, sourceId: r.source_id, metrics: r.metrics }))
}

const MINUTE_MS = 60_000

/** The instants a calendar day starts and ends in the time zone. */
async function dayBounds(db: Queryable, day: string, tz: string): Promise<[Date, Date]> {
  const { rows } = await db.query(
    `select ($1::date::timestamp at time zone $2) as start, (($1::date + 1)::timestamp at time zone $2) as "end"`,
    [day, tz],
  )
  return [rows[0].start, rows[0].end]
}

/** First and last day each source has readings for, from the per-day summary. */
async function heartSpans(db: Queryable, tz: string): Promise<Map<number, { first: string; last: string }>> {
  const { rows } = await db.query(
    `select source_id, to_char(min(first_at) at time zone $1, 'YYYY-MM-DD') as first,
     to_char(max(last_at) at time zone $1, 'YYYY-MM-DD') as last from heart_rate_days group by source_id`,
    [tz],
  )
  return new Map(rows.map((r) => [r.source_id, { first: r.first, last: r.last }]))
}

/** Lowest, average and highest reading per source and bucket of the day. Sources are never combined. */
async function heartBuckets(db: Queryable, ids: number[], start: Date, end: Date, minutes: number) {
  const { rows } = await db.query(
    `select source_id, floor(extract(epoch from at) / $4)::float8 * $4 * 1000 as t,
     min(bpm)::float8 as min, avg(bpm)::float8 as avg, max(bpm)::float8 as max
     from heart_rate where source_id = any($1) and at >= $2 and at < $3 group by 1, 2 order by 2, 1`,
    [ids, start, end, minutes * 60],
  )
  return rows.map((r) => ({ t: r.t as number, sourceId: r.source_id as number, min: Math.round(r.min), avg: Math.round(r.avg), max: Math.round(r.max) }))
}

async function heartStats(db: Queryable, ids: number[], start: Date, end: Date) {
  const { rows } = await db.query(
    `select source_id, min(bpm)::float8 as min, avg(bpm)::float8 as avg, max(bpm)::float8 as max
     from heart_rate where source_id = any($1) and at >= $2 and at < $3 group by 1`,
    [ids, start, end],
  )
  return new Map(rows.map((r) => [r.source_id as number, { min: Math.round(r.min), avg: Math.round(r.avg), max: Math.round(r.max) }]))
}

/** One day's heart rate per minute. Without a day, the latest one that a source in use has. */
export async function heartRateView(db: Queryable, wanted?: string) {
  const tz = await getTimeZone(db)
  const ranked = await rankedSources(db, 'heart_rate')
  const spans = await heartSpans(db, tz)
  const used = ranked.filter((s) => isOn(s) && spans.has(s.id))
  const ids = used.map((s) => s.id)
  const todayIs = today(tz)
  const first = used.map((s) => spans.get(s.id)!.first).sort()[0] ?? null
  const day = wanted ?? used.map((s) => spans.get(s.id)!.last).sort().at(-1) ?? todayIs
  const [start, end] = await dayBounds(db, day, tz)
  const stats = await heartStats(db, ids, start, end)
  return {
    day,
    today: todayIs,
    first,
    timeZone: tz,
    start: start.getTime(),
    end: end.getTime(),
    bucketMs: MINUTE_MS,
    sources: ranked.map((s) => ({ ...s, on: isOn(s), stats: stats.get(s.id) ?? null })),
    points: await heartBuckets(db, ids, start, end, 1),
  }
}

/** Home shows the latest day's average, from the highest source that has that day, with its shape. */
async function heartCard(db: Queryable, tz: string, ranked: RankedSource[]) {
  const spans = await heartSpans(db, tz)
  const used = ranked.filter((s) => isOn(s) && spans.has(s.id))
  const day = used.map((s) => spans.get(s.id)!.last).sort().at(-1)
  const source = used.find((s) => spans.get(s.id)!.last === day)
  if (!day || !source) return { latest: null, trend: [] }
  const [start, end] = await dayBounds(db, day, tz)
  const stats = (await heartStats(db, [source.id], start, end)).get(source.id)
  const trend = (await heartBuckets(db, [source.id], start, end, 15)).map((p) => ({ day: new Date(p.t).toISOString(), value: p.avg }))
  return { latest: { value: stats?.avg ?? null, day, title: null, metric: null, source }, trend }
}

export async function homeView(db: Queryable) {
  const tz = await getTimeZone(db)
  const end = today(tz)
  const cards = []
  for (const type of DATA_TYPES) {
    const ranked = await rankedSources(db, type)
    if (type === 'heart_rate') {
      cards.push({ type, ...(await heartCard(db, tz, ranked)), hasData: ranked.length > 0 })
      continue
    }
    let metric: string | undefined
    if (type === 'measurements') {
      // Weight has its own card, so prefer any other measurement taken most recently.
      const { rows } = await db.query('select metrics from measurements order by day desc')
      const keys = rows.flatMap((r) => METRICS.filter((m) => m in r.metrics))
      metric = keys.find((m) => m !== 'weight_kg') ?? keys[0]
    }
    const best = winners(await dailyPoints(db, type, tz, metric), ranked)
    const last = best.at(-1)
    const source = last && ranked.find((s) => s.id === last.sourceId)
    let trend = best.filter((p) => p.day >= addDays(end, -29)).map((p) => ({ day: p.day, value: p.value }))
    let title: string | null = null
    let value = last?.value ?? null
    if (type === 'workouts' && last) {
      const recent = best.filter((p) => p.day >= weekOf(addDays(end, -7 * 7)))
      trend = weekly(recent.map((p) => ({ ...p, sourceId: 0 })), addDays(end, -7 * 7), end)
      const latest = (await workoutRows(db, tz)).find((w) => w.local_day === last.day && w.source_id === last.sourceId)
      title = latest?.title || latest?.kind?.replaceAll('_', ' ') || 'Workout'
      value = latest?.duration_s ?? null
    }
    cards.push({
      type,
      latest: last && source ? { value, day: last.day, title, metric: metric ?? null, source } : null,
      trend,
      hasData: ranked.length > 0,
    })
  }
  return { cards, today: end }
}

/** A stored workout row as exercises and sets. Tolerant: Hevy's shape is only partly guaranteed. */
export function workoutFromRow(w: any) {
  const list = (v: unknown): any[] => (Array.isArray(v) ? v : [])
  return {
    title: w.title,
    at: w.start_at,
    durationS: w.duration_s,
    description: w.raw?.description ?? null,
    exercises: list(w.raw?.exercises).map((e) => ({
      title: String(e?.title ?? 'Exercise'),
      templateId: typeof e?.exercise_template_id === 'string' ? e.exercise_template_id : null,
      supersetId: e?.superset_id ?? e?.supersets_id ?? null,
      notes: list(e?.pinned_notes).map((n) => n?.content).filter(Boolean).join('\n') || e?.notes || null,
      sets: list(e?.sets).map((s) => ({
        type: s?.type ?? s?.set_type ?? 'normal',
        weightKg: s?.weight_kg ?? null,
        reps: s?.reps ?? null,
        distanceM: s?.distance_meters ?? null,
        durationS: s?.duration_seconds ?? null,
        rpe: s?.rpe ?? null,
        custom: s?.custom_metric ?? null,
      })),
    })),
  }
}

export async function workoutDetail(db: Queryable, sourceId: number, id: string) {
  const { rows } = await db.query('select * from workouts where source_id = $1 and ext_id = $2', [sourceId, id])
  return rows[0] ? workoutFromRow(rows[0]) : null
}
