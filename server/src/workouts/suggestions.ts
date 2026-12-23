/**
 * Suggested changes to a workout preference. An assistant can propose one and only the person can accept it: nothing
 * here writes a preference except `decide`, called from the private web app. A suggestion is stale, and no longer shown or
 * acceptable, once the person changed that preference themselves (its stored base no longer matches) or it stopped
 * being relevant. Staleness is worked out each time, never stored.
 */
import { transaction, type Db, type Queryable } from '../db.js'
import { getTimeZone } from '../settings.js'
import { localStamp } from '../views.js'
import { answerOf, cleanValue, FIELDS, isRelevant, readPreferences, savePreference, type Answers, type Field, type Value } from './preferences.js'

export const MAX_PENDING = 10
export const DECLINED_DAYS = 30
const DAY_MS = 86_400_000

/** A refusal written for the assistant. */
export class Refused extends Error {}
/** A refusal for the person's decision; status is the HTTP status. */
export class DecisionError extends Error {
  constructor(readonly status: 400 | 404 | 409, message: string) {
    super(message)
  }
}

/** Assistants may only add to these, never remove or clear: a lost injury or avoided exercise could hurt. */
const ADD_ONLY = new Set(['injuries', 'injuryNote', 'avoidExercises'])

const same = (a: unknown, b: unknown) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null)
const field = (key: string) => FIELDS.find((f) => f.key === key)
const norm = (s: string) => s.toLowerCase().replace(/\s+/g, ' ').trim()
/** The items of a comma, semicolon or line separated list, ignoring case, spacing, order and repeats. */
const items = (s: string) => new Set(s.split(/[,;\n]+/).map(norm).filter(Boolean))

/** A value in words for the person. An empty answer is "Not set". */
export function readable(f: Field, v: Value | null | undefined): string {
  if (v === null || v === undefined) return 'Not set'
  const label = (x: string) => f.options?.find(([o]) => o === x)?.[1] ?? x
  if (Array.isArray(v)) return v.map(label).join(', ')
  if (typeof v === 'boolean') return v ? 'On' : 'Off'
  if (typeof v === 'string') return label(v)
  return f.unit ? `${v} ${f.unit}` : String(v)
}

function allowed(f: Field): string {
  switch (f.type) {
    case 'single':
      return `Allowed values: ${f.options!.map(([v]) => v).join(', ')}.`
    case 'multi':
      return `Allowed: a list of these values: ${f.options!.map(([v]) => v).join(', ')}.`
    case 'number':
      return `Allowed: a number from ${f.min} to ${f.max}.`
    case 'toggle':
      return 'Allowed: true or false.'
    case 'date':
      return 'Allowed: a date as YYYY-MM-DD.'
    case 'text':
      return 'Allowed: text of at most 300 characters.'
  }
}

/** Why this change would remove something from an add-only field, or null when it only adds. */
function removes(f: Field, current: Value | undefined, next: Value | null): string | null {
  if (!ADD_ONLY.has(f.key) || current === undefined) return null
  const rule = `${f.label} can only be added to by a suggestion: keep everything already there. Only the person can remove or clear it.`
  if (next === null) return rule
  if (Array.isArray(current)) return current.every((v) => (next as string[]).includes(v)) ? null : rule
  if (f.key === 'injuryNote') return norm(next as string).includes(norm(current as string)) ? null : rule
  const have = items(next as string)
  if (![...items(current as string)].every((i) => have.has(i))) return rule
  return have.size === items(current as string).size ? `${f.label}: that adds no new exercise.` : null
}

interface Row { id: number; key: string; value: Value | null; reason: string; author: string | null; base: Value | null; status: string; created_at: Date; decided_at: Date | null }

/** Still worth showing: the field exists and applies, and the person has not changed it since. */
function live(r: Row, answers: Answers): boolean {
  const f = field(r.key)
  return !!f && isRelevant(f, answers) && same(answers[r.key], r.base)
}

/**
 * Saves a suggestion as pending; a pending one for the same preference is marked replaced. Throws Refused.
 * Returns whether an older one was replaced.
 */
export async function suggest(db: Db, input: { key: string; value: unknown; reason: string }, author: string | null, now = new Date()): Promise<{ replaced: boolean }> {
  const f = field(input.key)
  if (!f) throw new Refused('Unknown preference: take the key from get_workout_preferences.')
  let value: Value | null
  try {
    value = cleanValue(f.key, input.value)
  } catch (e) {
    throw new Refused(`${(e as Error).message}. ${allowed(f)}`)
  }
  const tz = await getTimeZone(db)
  return transaction(db, async (c) => {
    // One writer at a time, so two calls cannot both pass the checks and exceed the limit.
    await c.query('lock table preference_suggestions in exclusive mode')
    const { answers } = await readPreferences(c)
    if (!isRelevant(f, answers)) throw new Refused(`${f.label} does not apply to the person's current answers, so they cannot see it. Suggest a change to the answer it depends on first.`)
    const current = answerOf(f, answers)
    // The value the field would have: clearing a field with a default gives the default.
    if (same(value ?? f.default, current)) throw new Refused(`${f.label} is already ${readable(f, current)}. Suggest a different value.`)
    const refusal = removes(f, answers[f.key], value)
    if (refusal) throw new Refused(refusal)
    const declined = (
      await c.query<{ decided_at: Date }>(
        `select decided_at from preference_suggestions where key = $1 and value = $2::jsonb and status = 'declined' and decided_at > $3 order by decided_at desc limit 1`,
        [f.key, JSON.stringify(value), new Date(now.getTime() - DECLINED_DAYS * DAY_MS)],
      )
    ).rows[0]
    if (declined) throw new Refused(`The person declined this on ${localStamp(declined.decided_at, tz).slice(0, 10)}. Do not suggest it again for ${DECLINED_DAYS} days.`)
    const pending = (await c.query<Row>(`select * from preference_suggestions where status = 'pending'`)).rows
    if (pending.filter((r) => r.key !== f.key && live(r, answers)).length >= MAX_PENDING) {
      throw new Refused(`${MAX_PENDING} suggestions are already waiting for the person. Suggest more after they have decided on some.`)
    }
    const replaced = await c.query(`update preference_suggestions set status = 'replaced', decided_at = $2 where key = $1 and status = 'pending'`, [f.key, now])
    await c.query(
      'insert into preference_suggestions (key, value, reason, author, base, created_at) values ($1, $2, $3, $4, $5, $6)',
      [f.key, JSON.stringify(value), input.reason, author, JSON.stringify(answers[f.key] ?? null), now],
    )
    return { replaced: replaced.rowCount === 1 }
  })
}

/** The pending suggestions that are still valid, oldest first, for the person to decide on. */
export async function pendingSuggestions(db: Queryable, answers: Answers) {
  const rows = (await db.query<Row>(`select * from preference_suggestions where status = 'pending' order by created_at, id`)).rows
  return rows.filter((r) => live(r, answers)).map((r) => {
    const f = field(r.key)!
    return {
      id: r.id,
      key: r.key,
      label: f.label,
      current: { text: readable(f, answerOf(f, answers)), value: answers[r.key] ?? null },
      proposed: { text: readable(f, r.value ?? f.default), value: r.value },
      reason: r.reason,
      author: r.author,
      created: r.created_at.toISOString(),
    }
  })
}

/** For an assistant: what waits for the person and what they declined lately, so it does not repeat itself. */
export async function suggestionNotes(db: Queryable, answers: Answers, tz: string, now = new Date()) {
  const { rows } = await db.query<Row>(
    `select * from preference_suggestions where status = 'pending' or (status = 'declined' and decided_at > $1) order by coalesce(decided_at, created_at) desc, id desc`,
    [new Date(now.getTime() - DECLINED_DAYS * DAY_MS)],
  )
  return rows.flatMap((r) => {
    const f = field(r.key)
    if (!f || (r.status === 'pending' && !live(r, answers))) return []
    const at = r.status === 'pending' ? r.created_at : r.decided_at!
    return [{ key: r.key, label: f.label, proposed: readable(f, r.value ?? f.default), reason: r.reason, status: r.status as 'pending' | 'declined', date: localStamp(at, tz).slice(0, 10) }]
  })
}

/** How many suggestions wait for the person. */
export async function countSuggestions(db: Queryable, answers: Answers): Promise<number> {
  return (await pendingSuggestions(db, answers)).length
}

/**
 * The person's decision. Accepting saves the preference in the same transaction. Deciding the same way twice is fine;
 * deciding the other way, or on a stale suggestion, is refused (DecisionError).
 */
export async function decide(db: Db, id: number, accept: boolean, now = new Date()): Promise<{ key: string; value: Value | null }> {
  return transaction(db, async (c) => {
    const r = (await c.query<Row>('select * from preference_suggestions where id = $1 for update', [id])).rows[0]
    if (!r) throw new DecisionError(404, 'Suggestion not found')
    const status = accept ? 'accepted' : 'declined'
    if (r.status === status) return { key: r.key, value: r.value }
    if (r.status === 'accepted' || r.status === 'declined') throw new DecisionError(400, `You already ${r.status} this suggestion.`)
    const stale = new DecisionError(409, 'This suggestion is out of date: the preference changed after it was made, so nothing was changed.')
    // The person may be saving the same preference right now: wait for that, then judge what is really stored.
    if (accept) await c.query('lock table workout_preferences in share row exclusive mode')
    if (r.status === 'replaced' || !live(r, (await readPreferences(c)).answers)) throw stale
    if (accept) await savePreference(c, r.key, r.value)
    await c.query('update preference_suggestions set status = $2, decided_at = $3 where id = $1', [id, status, now])
    return { key: r.key, value: r.value }
  })
}
