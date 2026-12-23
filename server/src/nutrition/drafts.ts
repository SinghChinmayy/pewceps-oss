import { randomBytes } from 'node:crypto'
import type pg from 'pg'
import { transaction, type Db, type Queryable } from '../db.js'

/** A draft that cannot be confirmed; the message is written for the person. */
export class DraftError extends Error {}

const LIFETIME_HOURS = 24

/** What saves a draft of one kind, on the transaction that also marks the draft done. */
export type Handlers = Record<string, (c: pg.PoolClient, payload: any) => Promise<unknown>>

async function insertDraft(q: Queryable, kind: string, payload: unknown, clientId: string | null): Promise<{ id: string; expires_at: string }> {
  const id = randomBytes(18).toString('base64url')
  const { rows } = await q.query(
    `insert into nutrition_drafts (id, kind, payload, client_id, expires_at)
     values ($1, $2, $3, $4, now() + make_interval(hours => $5)) returning expires_at`,
    [id, kind, JSON.stringify(payload), clientId, LIFETIME_HOURS],
  )
  return { id, expires_at: rows[0].expires_at.toISOString() }
}

/** Stores what a prepare_* tool showed, so confirm_save saves exactly that. */
export async function createDraft(db: Db, kind: string, payload: unknown, clientId: string | null): Promise<{ id: string; expires_at: string }> {
  // Expired drafts are of no use to anyone, so each new one clears them.
  await db.query('delete from nutrition_drafts where expires_at < now()')
  return insertDraft(db, kind, payload, clientId)
}

/** An unsaved draft of one kind that this client prepared; anything else is a refusal written for the person. */
export async function openDraft<T>(db: Queryable, id: string, kind: string, clientId: string | null): Promise<T> {
  const { rows } = await db.query('select kind, payload, client_id, done_at, expires_at < now() as expired from nutrition_drafts where id = $1', [id])
  return checkOpen(rows[0], kind, clientId)
}

function checkOpen(d: any, kind: string, clientId: string | null) {
  if (!d || d.expired) throw new DraftError('That review is unknown or has expired (they last 24 hours). Prepare it again and show it to the person.')
  if (d.client_id !== clientId) throw new DraftError('That review was prepared by another app, so it cannot be changed from here. Prepare it again.')
  if (d.done_at) throw new DraftError('That review was already saved, so it cannot be changed. To correct the saved meal, use prepare_meal_change.')
  if (d.kind !== kind) throw new DraftError(`That review is of a kind (${d.kind}) that this tool cannot change.`)
  return d.payload
}

/** Replaces an unsaved draft by a new one in one step, so only the latest can be confirmed. */
export async function replaceDraft(db: Db, oldId: string, kind: string, payload: unknown, clientId: string | null): Promise<{ id: string; expires_at: string }> {
  return transaction(db, async (c) => {
    const { rows } = await c.query('select kind, payload, client_id, done_at, expires_at < now() as expired from nutrition_drafts where id = $1 for update', [oldId])
    checkOpen(rows[0], kind, clientId)
    await c.query('delete from nutrition_drafts where id = $1', [oldId])
    return insertDraft(c, kind, payload, clientId)
  })
}

/** Saves a draft once; confirming it again returns the first result. */
export async function commitDraft(db: Db, id: string, clientId: string | null, handlers: Handlers): Promise<{ result: unknown; already_saved: boolean }> {
  return transaction(db, async (c) => {
    const { rows } = await c.query('select kind, payload, client_id, result, done_at, expires_at < now() as expired from nutrition_drafts where id = $1 for update', [id])
    const d = rows[0]
    if (!d || d.expired) throw new DraftError('That review is unknown or has expired (they last 24 hours). Prepare it again and show it to the person.')
    // Another assistant's draft is not this one's to save, even with its id.
    if (d.client_id !== clientId) throw new DraftError('That review was prepared by another app, so it cannot be saved from here. Prepare it again.')
    if (d.done_at) return { result: d.result, already_saved: true }
    const handler = handlers[d.kind]
    if (!handler) throw new DraftError(`That review is of a kind (${d.kind}) that this tool cannot confirm.`)
    const result = (await handler(c, d.payload)) ?? null
    await c.query('update nutrition_drafts set result = $2, done_at = now() where id = $1', [id, JSON.stringify(result)])
    return { result, already_saved: false }
  })
}
