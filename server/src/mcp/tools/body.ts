/** Body measurements and weight: read, log under the "Pewceps MCP" source, and delete what was logged here. */
import * as z from 'zod'
import type { Queryable } from '../../db.js'
import { getTimeZone } from '../../settings.js'
import { ensureSource, MCP_SOURCE } from '../../sources.js'
import { METRICS } from '../../types.js'
import { localStamp, records, today } from '../../views.js'
import type { ToolContext } from '../server.js'
import { canAsk, confirm, DAY, localInstant, MCP_SOURCE_NAME, more, newestFirst, ok, READ, sourceLookup, span, ToolError, UNITS } from '../shared.js'

const LB = 0.45359237
/** A weight further than this share from the latest one is asked about before it is saved. */
const FAR = 0.1
/** A retried log_weight within this many minutes, with the same weight, is the same weigh-in. */
const RETRY_MINUTES = 10

/** Hevy's measurement fields minus weight, which has its own tool. Fields without a unit suffix are cm. */
const LOGGABLE = METRICS.filter((m) => m !== 'weight_kg')

const metrics = z.record(z.string(), z.number())

const mcpSourceId = (db: Queryable, type: 'weight' | 'measurements') => ensureSource(db, type, MCP_SOURCE.provider, MCP_SOURCE.app)

const OUT = {
  measurements: {
    from: z.string(),
    to: z.string(),
    entries: z.array(z.object({ day: z.string(), source: z.string(), metrics })),
    more,
  },
  weightSaved: {
    saved: z.object({ kg: z.number(), day: z.string(), time: z.string().nullable().describe('Local HH:MM; null when logged for the whole day') }),
    source: z.string(),
    already_logged: z.boolean().describe('True when the same weigh-in was already saved moments ago, so nothing new was added'),
  },
  measurementsSaved: { saved: z.object({ day: z.string(), measurements: metrics }), source: z.string() },
  deleted: { deleted: z.number().describe('How many entries or fields were removed'), what: z.string(), left: metrics.nullable().optional() },
}

export function registerBodyTools({ db, register }: ToolContext) {
  register(
    'get_measurements',
    {
      title: 'Body measurements',
      description: `Every body measurement entry, newest first, with all fields measured that day and the source. ${UNITS} Defaults to the last 90 days.`,
      inputSchema: z.object({ from: DAY.optional(), to: DAY.optional() }),
      outputSchema: z.object(OUT.measurements),
      annotations: READ,
    },
    async ({ from, to }) => {
      const tz = await getTimeZone(db)
      const range = span(tz, 90, from, to)
      const source = await sourceLookup(db)
      const rows = (await records(db, 'measurements', tz))
        .filter((r) => r.day >= range.from && r.day <= range.to)
        .map((r) => ({ day: r.day, source: source(r.sourceId).name, metrics: r.metrics as Record<string, number> }))
      const cut = newestFirst(rows, 500)
      return ok({ ...range, entries: cut.rows, ...(cut.more ? { more: cut.more } : {}) })
    },
  )

  register(
    'log_weight',
    {
      title: 'Log weight',
      description:
        `Saves a body weight under the source "${MCP_SOURCE_NAME}". Without date and time it is logged now. With only a date it counts for that ` +
        'whole day, and logging that date again replaces it. Time is local to the user\'s time zone. Sending the same weight again within ' +
        `${RETRY_MINUTES} minutes saves nothing new. A weight more than 10% away from the latest one is first confirmed with the ` +
        'person, or refused until confirm is true; it is often pounds sent as kg.',
      inputSchema: z.object({
        weight: z.number().positive(),
        unit: z.enum(['kg', 'lb']).optional().describe('Default kg'),
        date: DAY.optional().describe('YYYY-MM-DD; default today'),
        time: z.string().regex(/^\d{2}:\d{2}$/, 'Use HH:MM').optional().describe('HH:MM, 24-hour'),
        confirm: z.boolean().optional().describe('True when the person confirmed a weight more than 10% away from the latest one'),
      }),
      outputSchema: z.object(OUT.weightSaved),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false },
    },
    async ({ weight, unit, date, time, confirm: confirmed }, ctx) => {
      const kg = Math.round((unit === 'lb' ? weight * LB : weight) * 100) / 100
      if (kg < 20 || kg > 400) throw new ToolError(`${kg} kg is outside 20 to 400 kg; check the number and unit`)
      const tz = await getTimeZone(db)
      const now = today(tz)
      if (date && date > now) throw new ToolError(`${date} is in the future (today is ${now})`)
      let at: Date | string = new Date()
      let day: string | null = null
      if (time) at = await localInstant(db, date ?? now, time, tz)
      else if (date) [at, day] = [`${date}T12:00:00Z`, date]
      if (at instanceof Date && at.getTime() > Date.now() + 60_000) throw new ToolError('That time is in the future')
      const id = await mcpSourceId(db, 'weight')
      const saved = (row: { day: string; at: Date }, already: boolean) =>
        ok({ saved: { kg, day: row.day, time: day ? null : localStamp(row.at, tz).slice(11) }, source: MCP_SOURCE_NAME, already_logged: already })

      if (!date && !time) {
        // An app that retries a call it thinks failed must not log a second weigh-in.
        const { rows } = await db.query(
          `select to_char((at at time zone $3)::date, 'YYYY-MM-DD') as day, at from weight
           where source_id = $1 and day is null and kg = $2 and at > now() - make_interval(mins => $4) order by at desc limit 1`,
          [id, kg, tz, RETRY_MINUTES],
        )
        if (rows.length) return saved(rows[0], true)
      }

      // A weight far from the latest one is usually a slip (pounds as kg, a missing digit): ask before saving it.
      const { rows: [latest] } = await db.query(
        `select kg, to_char(coalesce(day, (at at time zone $1)::date), 'YYYY-MM-DD') as day from weight order by 2 desc, at desc limit 1`,
        [tz],
      )
      if (latest && Math.abs(kg - latest.kg) / latest.kg > FAR && !confirmed) {
        const asLb = Math.round(weight * LB * 100) / 100
        const lb = !unit && Math.abs(asLb - latest.kg) / latest.kg <= FAR ? ` If it was ${weight} lb, that is ${asLb} kg.` : ''
        const far = `${kg} kg is ${Math.round((Math.abs(kg - latest.kg) / latest.kg) * 100)}% away from the latest weight, ${latest.kg} kg on ${latest.day}.${lb}`
        if (!canAsk(ctx)) throw new ToolError(`${far} Nothing saved. If ${kg} kg is right, call again with confirm: true.`)
        const answer = confirm(ctx, 'confirm_weight', `${far} Save ${kg} kg?`)
        if (typeof answer !== 'string') return answer
        if (answer === 'dismissed') throw new ToolError(`Not saved: the question to confirm ${kg} kg was dismissed without an answer. ${far} Ask the person, then call again with confirm: true.`)
        if (answer === 'no') throw new ToolError(`Not saved: the person did not confirm ${kg} kg. ${far}`)
      }

      const { rows } = await db.query(
        `insert into weight (source_id, at, day, kg, raw) values ($1, $2, $3, $4, $5)
         on conflict (source_id, device, at) do update set kg = excluded.kg, raw = excluded.raw
         returning to_char(coalesce(day, (at at time zone $6)::date), 'YYYY-MM-DD') as day, at`,
        [id, at, day, kg, { logged_via: 'mcp', weight, unit: unit ?? 'kg' }, tz],
      )
      return saved(rows[0], false)
    },
  )

  register(
    'log_measurements',
    {
      title: 'Log body measurements',
      description:
        `Saves body measurements for a day under the source "${MCP_SOURCE_NAME}". Fields given are added to that day's entry; fields already ` +
        `there and not given are kept. Use log_weight for weight. ${UNITS}`,
      inputSchema: z.object({
        date: DAY.optional().describe('YYYY-MM-DD; default today'),
        measurements: z
          .object(Object.fromEntries(LOGGABLE.map((m) => [m, z.number().positive().optional()])) as Record<(typeof LOGGABLE)[number], z.ZodOptional<z.ZodNumber>>)
          .strict(),
      }),
      outputSchema: z.object(OUT.measurementsSaved),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false },
    },
    async ({ date, measurements }) => {
      const given = Object.fromEntries(Object.entries(measurements).filter(([, v]) => v !== undefined))
      if (!Object.keys(given).length) throw new ToolError('Give at least one measurement')
      if (given.fat_percent !== undefined && given.fat_percent > 75) throw new ToolError('fat_percent is a percentage, 0 to 75')
      const tz = await getTimeZone(db)
      const now = today(tz)
      const day = date ?? now
      if (day > now) throw new ToolError(`${day} is in the future (today is ${now})`)
      const id = await mcpSourceId(db, 'measurements')
      const { rows } = await db.query(
        `insert into measurements (source_id, day, metrics, raw) values ($1, $2, $3, $4)
         on conflict (source_id, day) do update set metrics = measurements.metrics || excluded.metrics, raw = excluded.raw
         returning metrics`,
        [id, day, given, { logged_via: 'mcp' }],
      )
      return ok({ saved: { day, measurements: rows[0].metrics }, source: MCP_SOURCE_NAME })
    },
  )

  register(
    'delete_logged_entry',
    {
      title: 'Delete a logged entry',
      description:
        `Deletes weight or measurements that were logged through this MCP on a day (source "${MCP_SOURCE_NAME}" only; data from Hevy or ` +
        'wearables is never touched). For measurements, pass metric to delete one field instead of the whole entry.',
      inputSchema: z.object({
        type: z.enum(['weight', 'measurements']),
        date: DAY,
        metric: z.enum(LOGGABLE).optional(),
      }),
      outputSchema: z.object(OUT.deleted),
      annotations: { readOnlyHint: false, destructiveHint: true, idempotentHint: true, openWorldHint: false },
    },
    async ({ type, date, metric }, ctx) => {
      const source = `source_id in (select id from sources where provider = '${MCP_SOURCE.provider}' and app = '${MCP_SOURCE.app}')`
      const tz = await getTimeZone(db)

      // What would go, in words, so the person can be asked first (apps that cannot ask still show their own
      // prompt, since this tool is marked destructive).
      let what: string | null = null
      if (type === 'weight') {
        const { rows } = await db.query(`select kg, at, day from weight where ${source} and coalesce(day, (at at time zone $2)::date) = $1::date order by at`, [date, tz])
        if (rows.length) what = `${rows.map((r) => `${r.kg} kg${r.day ? '' : ` at ${localStamp(r.at, tz).slice(11)}`}`).join(', ')} on ${date}`
      } else {
        const { rows } = await db.query(`select metrics from measurements where ${source} and day = $1`, [date])
        const held = rows[0]?.metrics as Record<string, number> | undefined
        if (held && !metric) what = `the ${date} entry (${Object.entries(held).map(([k, v]) => `${k} ${v}`).join(', ')})`
        else if (held && metric && metric in held) what = `${metric} ${held[metric]} on ${date}`
      }
      if (!what) return ok({ deleted: 0, what: `no ${type === 'weight' ? 'weight' : (metric ?? 'measurements')} logged through ${MCP_SOURCE_NAME} on ${date}` })
      if (canAsk(ctx)) {
        const answer = confirm(ctx, 'confirm_delete', `Delete ${what}, logged through ${MCP_SOURCE_NAME}?`)
        if (typeof answer !== 'string') return answer
        if (answer === 'dismissed') return ok({ deleted: 0, what: `nothing: the question to confirm was dismissed without an answer, so ${what} is still there` })
        if (answer === 'no') return ok({ deleted: 0, what: `nothing: the person chose to keep ${what}` })
      }

      if (type === 'weight') {
        const { rowCount } = await db.query(`delete from weight where ${source} and coalesce(day, (at at time zone $2)::date) = $1::date`, [date, tz])
        return ok({ deleted: rowCount ?? 0, what })
      }
      if (!metric) {
        const { rowCount } = await db.query(`delete from measurements where ${source} and day = $1`, [date])
        return ok({ deleted: rowCount ?? 0, what })
      }
      const { rows } = await db.query(
        `update measurements set metrics = metrics - $2 where ${source} and day = $1 and metrics ? $2 returning metrics`,
        [date, metric],
      )
      await db.query(`delete from measurements where ${source} and day = $1 and metrics = '{}'::jsonb`, [date])
      return ok({ deleted: rows.length, what, left: rows[0]?.metrics ?? null })
    },
  )
}
