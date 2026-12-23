/**
 * Reads what the recovery score needs, as plain data for recovery-rules.ts: last night's sleep and the nights before it, the
 * heart rate during those nights, and the Hevy workouts of the last two months. It follows the rest of the app: sources that
 * are off are ignored, and a night comes from the highest-priority source that has it. Nothing here is part of `load()`,
 * because every page poll uses that; only the recovery view and its answer read it.
 */
import type { Queryable } from '../db.js'
import { isOn, rankedSources } from '../sources.js'
import { addDays, nights, weekOf, type Night } from '../views.js'
import { doneKey } from './pain.js'
import { versionInForce, type Context } from './progress.js'
import { liftingFacts, RECOVERY_RULES, type RecoveryInput } from './recovery-rules.js'
import { isAssisted, isEasier, weekNumber } from './targets.js'

const R = RECOVERY_RULES

/** The night's heart rate readings from one source: its resting rate, and how many minutes of the night have a reading. */
interface HeartNight { resting: number; minutes: number }

/**
 * One SQL over the sleep spans of the nights asked about, never over the rest of the readings (about 25,000 a night; the index
 * is source and time). Per night and source: the resting rate (a low percentile of the readings) and the minutes with a reading.
 */
async function heartNights(db: Queryable, spans: Map<string, Night>, sources: number[]): Promise<Map<number, Map<string, HeartNight>>> {
  const out = new Map<number, Map<string, HeartNight>>()
  const list = [...spans].flatMap(([day, n]) => n.kept.map((r) => ({ day, start: r.start_at as Date, end: r.end_at as Date })))
  if (!list.length || !sources.length) return out
  const { rows } = await db.query(
    `select s.day, h.source_id, percentile_cont($5::float8) within group (order by h.bpm) as resting, count(distinct date_trunc('minute', h.at))::int as minutes
     from unnest($1::text[], $2::timestamptz[], $3::timestamptz[]) as s(day, start_at, end_at)
     join heart_rate h on h.source_id = any($4::int[]) and h.at >= s.start_at and h.at < s.end_at
     group by s.day, h.source_id`,
    [list.map((s) => s.day), list.map((s) => s.start.toISOString()), list.map((s) => s.end.toISOString()), sources, R.heart.percentile],
  )
  for (const r of rows) out.set(r.source_id, (out.get(r.source_id) ?? new Map()).set(r.day, { resting: r.resting, minutes: r.minutes }))
  return out
}

/** The minutes a night's kept sleep records cover. */
const spanMinutes = (n: Night) => n.kept.reduce((sum, r) => sum + (r.end_at.getTime() - r.start_at.getTime()) / 60_000, 0)

/** The facts for the recovery score of `day`. Only what lies before or on that day is used. */
export async function recoveryInput(db: Queryable, ctx: Context, day: string): Promise<RecoveryInput> {
  const first = addDays(day, -R.nights.baselineDays)
  const rank = new Map((await rankedSources(db, 'sleep')).filter(isOn).map((s, i) => [s.id, i]))
  const kept = (await nights(db, ctx.tz)).filter((n) => rank.has(n.sourceId) && n.day <= day)
  kept.sort((a, b) => rank.get(a.sourceId)! - rank.get(b.sourceId)!)

  // Sleep: last night is the night that ended today, from the highest source that has it; its usual is the same source's nights.
  const last = kept.find((n) => n.day === day)
  const newest = kept.reduce<string | null>((m, n) => (m === null || n.day > m ? n.day : m), null)
  const before = (n: Night) => n.day >= first && n.day < day
  const sleep = {
    hours: last ? last.asleepS / 3600 : null,
    latest: newest,
    usual: last ? kept.filter((n) => n.sourceId === last.sourceId && before(n)).map((n) => n.asleepS / 3600) : [],
  }

  // Heart: read inside the sleep of each day (from the highest source that has that day), by the highest heart source that
  // has readings for at least half of last night; its usual is the same source's nights.
  const spans = new Map<string, Night>()
  for (const n of kept) if (n.day >= first && !spans.has(n.day)) spans.set(n.day, n)
  const heartSources = (await rankedSources(db, 'heart_rate')).filter(isOn).map((s) => s.id)
  const readings = await heartNights(db, spans, heartSources)
  const counts = (source: number, d: string) => {
    const night = readings.get(source)?.get(d)
    return night !== undefined && night.minutes >= R.heart.coverage * spanMinutes(spans.get(d)!) ? night : null
  }
  const source = heartSources.find((s) => counts(s, day) !== null)
  const heard = heartSources.some((s) => readings.get(s)?.has(day))
  const heart: RecoveryInput['heart'] = {
    night: source === undefined ? null : counts(source, day)!.resting,
    why: !last ? 'sleep' : heard ? 'little' : 'none',
    usual: source === undefined ? [] : [...spans.keys()].filter((d) => d >= first && d < day && counts(source, d) !== null).map((d) => counts(source, d)!.resting),
  }

  // Lifting: the Hevy workouts of the last 7 days against the 56 days before each. Workouts that say nothing about strength are left out.
  const weeks = new Map<string, boolean>()
  const workouts = ctx.hevy.filter((w) => w.day >= addDays(day, -(R.lifting.recentDays + R.lifting.baselineDays)) && w.day < day)
  for (const w of workouts) {
    const week = weekOf(w.day)
    if (!weeks.has(week)) {
      const version = await versionInForce(db, ctx, week)
      weeks.set(week, version !== undefined && isEasier(version.plan, weekNumber(version.plan, week)))
    }
  }
  const skips = new Set([...ctx.resolved.skips.values()].flatMap((m) => [...m.keys()]))
  const lifting = liftingFacts({
    workouts,
    day,
    left: (w, x) => weeks.get(weekOf(w.day))! || ctx.easedWorkouts.has(`${w.sourceId}|${w.id}`) || skips.has(`${doneKey(x)}|${w.sourceId}|${w.id}`),
    assisted: (x) => isAssisted(x.exerciseId === null ? undefined : ctx.catalogue.get(x.exerciseId)),
  })
  return { sleep, heart, lifting }
}
