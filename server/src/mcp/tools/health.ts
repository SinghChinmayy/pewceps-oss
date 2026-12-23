/** Overview, one value per day for any type, and a day of heart rate. */
import * as z from 'zod'
import { getTimeZone } from '../../settings.js'
import { isOn, rankedSources } from '../../sources.js'
import { METRICS } from '../../types.js'
import { dailyPoints, heartRateView, homeView, localStamp, measurementMetrics, winners } from '../../views.js'
import { CHART_META, chartToolMeta } from '../chart.js'
import { DATA_TYPE_GROUP } from '../groups.js'
import type { ToolContext } from '../server.js'
import { DAY, metricUnit, more, newestFirst, ok, READ, round, sourceLookup, span, ToolError, UNITS } from '../shared.js'

const sourceOn = z.object({ name: z.string(), on: z.boolean() })

/** A result the in-chat chart draws, with each source's color slot (as in the web app) for the chart only. */
function charted<T extends Record<string, unknown>>(value: T, sources: { name: string; color: number }[]) {
  return { ...ok(value), _meta: { [CHART_META]: Object.fromEntries(sources.map((s) => [s.name, s.color])) } }
}

const OUT = {
  overview: {
    today: z.string(),
    time_zone: z.string(),
    latest: z.array(
      z.object({
        type: z.string(),
        value: z.number().nullable(),
        unit: z.string(),
        day: z.string().optional(),
        source: z.string().optional(),
        title: z.string().optional(),
        metric: z.string().optional(),
      }),
    ),
  },
  daily: {
    type: z.string(),
    metric: z.string().nullable(),
    unit: z.string(),
    from: z.string(),
    to: z.string(),
    time_zone: z.string(),
    sources_by_priority: z.array(sourceOn),
    rows: z.array(
      z.object({
        day: z.string(),
        value: z.number(),
        source: z.string(),
        deep_h: z.number().nullable().optional(),
        light_h: z.number().nullable().optional(),
        rem_h: z.number().nullable().optional(),
        awake_h: z.number().nullable().optional(),
      }),
    ),
    more,
  },
  heart: {
    day: z.string(),
    time_zone: z.string(),
    first_day_with_data: z.string().nullable(),
    sources: z.array(z.object({ name: z.string(), on: z.boolean(), min_bpm: z.number(), avg_bpm: z.number(), max_bpm: z.number() })),
    buckets_from: z.string().nullable(),
    buckets: z.array(z.object({ time: z.string().describe('Local HH:MM, start of the 15 minutes'), min_bpm: z.number(), avg_bpm: z.number(), max_bpm: z.number() })),
  },
}

/** The types get_daily_values reads, each with how its description names it. */
const DAILY_TYPES = {
  weight: 'weight (kg)',
  steps: 'steps',
  sleep: 'sleep (hours asleep, with deep/light/rem/awake hours)',
  workouts: 'workouts (sessions that day)',
  measurements: 'one body measurement',
} as const
type DailyType = keyof typeof DAILY_TYPES

export function registerHealthTools({ db, register, allowed }: ToolContext) {
  register(
    'get_overview',
    {
      title: 'Health overview',
      description: 'Latest value of every data type with its day and source, plus today\'s date and the time zone. Start here.',
      outputSchema: z.object(OUT.overview),
      annotations: READ,
    },
    async () => {
      const tz = await getTimeZone(db)
      const home = await homeView(db)
      const units: Record<string, string> = { weight: 'kg', steps: 'steps', sleep: 'hours asleep', workouts: 'minutes (latest workout)', heart_rate: 'bpm (day average)' }
      return ok({
        today: home.today,
        time_zone: tz,
        // Cards of a switched-off group are left out whole: no value, day, source or count.
        latest: home.cards.filter((c) => allowed.has(DATA_TYPE_GROUP[c.type])).map((c) => {
          const unit = c.type === 'measurements' ? (c.latest?.metric ? metricUnit(c.latest.metric) : 'cm') : units[c.type]
          if (!c.latest) return { type: c.type, value: null, unit }
          const value = c.type === 'workouts' ? round(c.latest.value == null ? null : c.latest.value / 60, 0) : round(c.latest.value)
          return {
            type: c.type,
            value,
            unit,
            day: c.latest.day,
            source: c.latest.source.name,
            ...(c.latest.title ? { title: c.latest.title } : {}),
            ...(c.latest.metric ? { metric: c.latest.metric } : {}),
          }
        }),
      })
    },
  )


  // Only the types of the groups this app may use; with none left the tool is not offered.
  const types = (Object.keys(DAILY_TYPES) as DailyType[]).filter((t) => allowed.has(DATA_TYPE_GROUP[t]))
  const named = types.map((t) => DAILY_TYPES[t])
  if (types.length) register(
    'get_daily_values',
    {
      title: 'Daily values',
      description:
        `One value per day for ${named.length > 1 ? `${named.slice(0, -1).join(', ')} or ${named.at(-1)}` : named[0]}. By default each day comes from the highest-priority source that is switched on; set all_sources to ` +
        'compare sources. Defaults to the last 30 days; at most 1000 rows, newest kept, and `more` says how to get older ones.',
      inputSchema: z.object({
        // Advertises only the allowed types. Every type still validates, so a switched-off one reaches the handler and is refused there in words.
        type: z.enum(['weight', 'steps', 'sleep', 'workouts', 'measurements']).meta({ enum: types }),
        from: DAY.optional().describe('First day, YYYY-MM-DD'),
        to: DAY.optional().describe('Last day, YYYY-MM-DD; defaults to today'),
        metric: z.enum(METRICS).optional().describe(`For measurements: which field. ${UNITS}`),
        all_sources: z.boolean().optional().describe('Every source\'s value per day instead of one per day'),
      }),
      outputSchema: z.object(OUT.daily),
      annotations: READ,
      _meta: chartToolMeta,
    },
    async ({ type, from, to, metric, all_sources }) => {
      if (!allowed.has(DATA_TYPE_GROUP[type])) throw new ToolError(`${type} is switched off for this app in Pewceps settings, so it cannot be read.`)
      const tz = await getTimeZone(db)
      if (type === 'measurements' && !metric) {
        throw new ToolError(`Pick a metric. Measured so far: ${(await measurementMetrics(db)).join(', ') || 'none'}`)
      }
      const range = span(tz, 30, from, to)
      const ranked = await rankedSources(db, type)
      let points = await dailyPoints(db, type, tz, metric)
      points = all_sources ? points.filter((p) => ranked.some((s) => s.id === p.sourceId)) : winners(points, ranked)
      const source = await sourceLookup(db)
      const rows = points
        .filter((p) => p.day >= range.from && p.day <= range.to)
        .map((p) => ({
          day: p.day,
          value: type === 'steps' || type === 'workouts' ? p.value : round(p.value)!,
          source: source(p.sourceId).name,
          ...(type === 'sleep' ? { deep_h: round(p.deep), light_h: round(p.light), rem_h: round(p.rem), awake_h: round(p.awake) } : {}),
        }))
      const cut = newestFirst(rows.reverse(), 1000)
      const unit = { weight: 'kg', steps: 'steps', sleep: 'hours asleep', workouts: 'sessions', measurements: metricUnit(metric ?? '') }[type]
      return charted({
        type,
        metric: metric ?? null,
        unit,
        ...range,
        time_zone: tz,
        sources_by_priority: ranked.map((s) => ({ name: s.name, on: isOn(s) })),
        rows: cut.rows.reverse(),
        ...(cut.more ? { more: cut.more } : {}),
      }, ranked)
    },
  )


  register(
    'get_heart_rate',
    {
      title: 'Heart rate for a day',
      description:
        'One day\'s heart rate: lowest, average and highest bpm per source, and 15-minute buckets in local time from the ' +
        'highest-priority source that has readings. Without a day, the latest day with data.',
      inputSchema: z.object({ day: DAY.optional() }),
      outputSchema: z.object(OUT.heart),
      annotations: READ,
      _meta: chartToolMeta,
    },
    async ({ day }) => {
      const view = await heartRateView(db, day)
      const main = view.sources.find((s) => s.on && s.stats)
      const size = 15 * 60_000
      const buckets = new Map<number, { min: number; max: number; sum: number; n: number }>()
      for (const p of view.points) {
        if (p.sourceId !== main?.id) continue
        const t = Math.floor(p.t / size) * size
        const b = buckets.get(t) ?? { min: Infinity, max: -Infinity, sum: 0, n: 0 }
        buckets.set(t, { min: Math.min(b.min, p.min), max: Math.max(b.max, p.max), sum: b.sum + p.avg, n: b.n + 1 })
      }
      return charted({
        day: view.day,
        time_zone: view.timeZone,
        first_day_with_data: view.first,
        sources: view.sources.flatMap((s) => (s.stats ? [{ name: s.name, on: s.on, min_bpm: s.stats.min, avg_bpm: s.stats.avg, max_bpm: s.stats.max }] : [])),
        buckets_from: main?.name ?? null,
        buckets: [...buckets].map(([t, b]) => ({ time: localStamp(t, view.timeZone).slice(11), min_bpm: b.min, avg_bpm: Math.round(b.sum / b.n), max_bpm: b.max })),
      }, view.sources)
    },
  )

}
