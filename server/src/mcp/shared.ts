import { acceptedContent, inputRequired, inputResponse, type InputRequiredResult, type ServerContext } from '@modelcontextprotocol/server'
import type { Queryable } from '../db.js'
import { allSources } from '../sources.js'
import { addDays, today } from '../views.js'
import * as z from 'zod'
import type { ToolOutcome } from '../access.js'

/**
 * What every MCP tool module shares: the refusal type, the result shape, paging, ranges and the sentences that
 * the server instructions and several tool descriptions repeat (kept here once so they cannot drift).
 */

export const DAY = z.string().regex(/^\d{4}-\d{2}-\d{2}$/, 'Use YYYY-MM-DD')

/** Said in the server instructions and in every write tool. */
export const MCP_SOURCE_NAME = 'Pewceps MCP'
export const UNITS = 'Units: *_kg in kg, fat_percent in %, every other field in cm (abdomen, waist, hips, thighs and calves too).'
export const metricUnit = (m: string) => (m.endsWith('_kg') ? 'kg' : m === 'fat_percent' ? '%' : 'cm')

/** Annotations for a tool that only reads Pewceps data. */
export const READ = { readOnlyHint: true, openWorldHint: false }

/** A refusal written for the person: its message reaches the app word for word. Any other error does not. */
export class ToolError extends Error {}

/** What one MCP request did, for the request log. Filled in by the tool wrapper. */
export interface CallNote {
  /** modern: the 2026-07-28 protocol; legacy: 2025-era clients, served the old stateless way. */
  era?: 'modern' | 'legacy'
  tool?: string
  outcome?: ToolOutcome
  ref?: string
}

/** The result of a read or write: the same object as JSON text (for apps without structured output) and as structured content. */
export function ok<T extends Record<string, unknown>>(value: T) {
  return { content: [{ type: 'text' as const, text: JSON.stringify(value) }], structuredContent: value }
}

/** The instant a local date and time is in the time zone. */
export async function localInstant(db: Queryable, day: string, time: string, tz: string): Promise<Date> {
  const { rows } = await db.query(`select ($1::date + $2::time) at time zone $3 as at`, [day, time, tz])
  return rows[0].at
}

export const round = (n: number | null | undefined, places = 2) => (n == null ? null : Math.round(n * 10 ** places) / 10 ** places)

/**
 * Keeps at most max rows of a newest-first list, never splitting a day. `more.to` is the day to pass as `to`
 * to get the older rows.
 */
export function newestFirst<T extends { day: string }>(rows: T[], max: number): { rows: T[]; more?: { to: string; note: string } } {
  if (rows.length <= max) return { rows }
  let kept = rows.slice(0, max)
  const cut = rows[max].day
  let to = cut
  if (kept[0].day === cut) to = addDays(cut, -1)
  else kept = kept.filter((r) => r.day !== cut)
  const note = kept[0].day === cut ? `${cut} has more rows than fit; older days follow from to=${to}.` : `Older rows left out; call again with to=${to}.`
  return { rows: kept, more: { to, note } }
}

/** `more` in an output schema: present when older rows were left out. */
export const more = z.object({ to: z.string(), note: z.string() }).optional().describe('Present when older rows were left out')

export async function sourceLookup(db: Queryable) {
  const all = await allSources(db)
  return (id: number) => all.find((s) => s.id === id) ?? { id, name: `source ${id}`, provider: '' }
}

/** The date range a read tool covers; the last `days` days unless asked. */
export function span(tz: string, days: number, from?: string, to?: string) {
  const end = to ?? today(tz)
  const start = from ?? addDays(end, 1 - days)
  if (start > end) throw new ToolError(`from (${start}) is after to (${end})`)
  return { from: start, to: end }
}

const YES_NO = z.object({ confirm: z.boolean().describe('Yes to go ahead') })

/**
 * Whether this app can be asked a question mid-call: only a 2026-07-28 request whose app declared (form)
 * elicitation. A 2025-era request is served statelessly, with no way back to the app, and the spec forbids asking an
 * app that did not declare it.
 */
export function canAsk(ctx: ServerContext): boolean {
  const envelope = ctx.mcpReq.envelope as Record<string, { elicitation?: Record<string, unknown> } | undefined> | undefined
  const elicitation = envelope?.['io.modelcontextprotocol/clientCapabilities']?.elicitation
  // An empty elicitation object means form mode, as it did before modes existed.
  return !!elicitation && (!!elicitation.form || Object.keys(elicitation).length === 0)
}

/**
 * A yes/no question to the person, by returning input_required; the app asks and calls the tool again with the
 * answer. Returns 'yes', 'no' (declined, or answered no), or 'dismissed' (cancelled with no answer, as an app that
 * runs without a person does), else the result to return now. The answer comes from the app, so it carries no more
 * trust than a confirm argument would.
 */
export function confirm(ctx: ServerContext, key: string, message: string): 'yes' | 'no' | 'dismissed' | InputRequiredResult {
  const answer = inputResponse(ctx.mcpReq.inputResponses, key)
  if (answer.kind === 'elicit') {
    if (answer.action === 'cancel') return 'dismissed'
    return answer.action === 'accept' && acceptedContent(ctx.mcpReq.inputResponses, key, YES_NO)?.confirm === true ? 'yes' : 'no'
  }
  return inputRequired({ inputRequests: { [key]: inputRequired.elicit({ message, requestedSchema: YES_NO }) } })
}
