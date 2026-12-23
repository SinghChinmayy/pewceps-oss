import { readFileSync } from 'node:fs'
import type { Db } from '../db.js'
import { getSetting, type OffSettings } from '../settings.js'
import { Facts, NUTRIENTS, per100, toCanonical, type Nutrients } from './nutrients.js'
import { mapNutriments } from './off.js'
import { offField, type OffPayload } from './off-contribution.js'

/*
 * Sends queued package labels to Open Food Facts, one at a time, from the background (never inside a request).
 * It only fills what Open Food Facts does not have; a different value there is a conflict and nothing is sent.
 * Try it against the test site first (OFF_WRITE_BASE_URL=https://world.openfoodfacts.net, its own account).
 */

const MAX_ATTEMPTS = 10
const BACKOFF_SECONDS = { first: 60, max: 6 * 3600 }
const STUCK_MINUTES = 10
const ROUNDING = 0.02
// Below this a difference is rounding on the label, whatever the size of the value.
const ABSOLUTE = 0.05
const FIELDS = 'product_name,brands,serving_size,serving_quantity,nutrition_data_per,nutriments'

const base = () => (process.env.OFF_WRITE_BASE_URL || 'https://world.openfoodfacts.org').replace(/\/+$/, '')

const appVersion = (() => {
  try {
    return String(JSON.parse(readFileSync(new URL('../../package.json', import.meta.url), 'utf8')).version)
  } catch {
    return 'dev'
  }
})()

/** retry: try again later; auth: the account is refused, so the queue pauses; fail: this one will not work. */
class OffError extends Error {
  kind: 'retry' | 'auth' | 'fail'
  constructor(kind: OffError['kind'], message: string) {
    super(message)
    this.kind = kind
  }
}

export type Plan = { action: 'send'; fields: Record<string, string> } | { action: 'unchanged' } | { action: 'conflict'; message: string }

const text = (v: unknown) => (typeof v === 'string' ? v.trim() : '')
/** Six significant digits and never an exponent: rounding to decimals would publish a small vitamin amount as 0. */
export const num = (n: number) => (n === 0 ? '0' : n.toFixed(Math.min(20, Math.max(0, 5 - Math.floor(Math.log10(Math.abs(n)))))).replace(/(\.\d*?)0+$/, '$1').replace(/\.$/, ''))
const norm = (s: string) => s.toLowerCase().replace(/\s+/g, '')

/** What to write for this product, given what Open Food Facts already has (null: it does not know the barcode). */
export function planWrite(payload: OffPayload, product: any | null): Plan {
  const has = {
    name: text(product?.product_name),
    brands: text(product?.brands),
    servingSize: text(product?.serving_size),
    servingQuantity: Number(product?.serving_quantity) > 0 ? Number(product.serving_quantity) : null,
    per: product?.nutrition_data_per === 'serving' ? ('serving' as const) : ('100g' as const),
  }
  const there: Nutrients = {}
  for (const s of mapNutriments(product?.nutriments)) there[s.nutrient] = toCanonical(s)
  const facts = Facts.parse({ basis: payload.basis, stated: payload.nutrients })
  const ours = per100(facts)
  const weight = payload.basis.grams ?? payload.basis.ml
  const hasNutrition = Object.keys(there).length > 0

  const fields: Record<string, string> = {}
  if (!has.name) fields.product_name = payload.name
  if (payload.brand && !has.brands) fields.brands = payload.brand
  if (!has.servingSize) fields.serving_size = payload.serving_size

  const missing = payload.nutrients.filter((s) => there[s.nutrient] === undefined)
  let per: OffPayload['per'] = payload.per
  let factor = 1
  if (hasNutrition) {
    if (!ours || !weight) return { action: 'conflict', message: 'Open Food Facts already has nutrition for this product, and the label’s serving has no weight or volume to compare with. Nothing was sent.' }
    const differ = payload.nutrients.filter((s) => {
      const a = ours.nutrients[s.nutrient]!
      const b = there[s.nutrient]
      return b !== undefined && Math.abs(a - b) > Math.max(ROUNDING * Math.max(Math.abs(a), Math.abs(b)), ABSOLUTE)
    })
    if (differ.length) return { action: 'conflict', message: `Open Food Facts already lists different values for ${differ.map((s) => NUTRIENTS[s.nutrient].label.toLowerCase()).join(', ')}. Nothing was sent.` }
    per = has.per
    if (per === '100g') factor = 100 / weight
    else if (has.servingQuantity) factor = has.servingQuantity / weight
    else if (missing.length) return { action: 'conflict', message: 'Open Food Facts keeps this product’s nutrition per serving without the serving’s weight, so the values cannot be added. Nothing was sent.' }
  } else if (per === 'serving' && has.servingSize && norm(has.servingSize) !== norm(payload.serving_size)) {
    // Another serving is already on record there; the label is sent per 100 g instead of replacing it.
    if (!ours || !weight) return { action: 'conflict', message: 'Open Food Facts lists a different serving size, and this label’s serving has no weight or volume to convert. Nothing was sent.' }
    per = '100g'
    factor = 100 / weight
  }
  if (missing.length) {
    fields.nutrition_data_per = per
    for (const s of missing) {
      const f = offField(s)!
      fields[`nutriment_${f.name}`] = num(s.value * factor)
      fields[`nutriment_${f.name}_unit`] = f.unit
    }
  }
  return Object.keys(fields).length ? { action: 'send', fields } : { action: 'unchanged' }
}

/** One request to Open Food Facts; the answer is JSON, or an OffError that says whether to try again. Errors never carry the request body. */
async function offFetch(path: string, init: { method: 'GET' | 'POST'; body?: string }): Promise<{ status: number; json: any }> {
  const url = new URL(base() + path)
  const headers: Record<string, string> = { 'user-agent': `Pewceps/${appVersion} (self-hosted server)` }
  // The Open Food Facts test site sits behind a fixed basic login.
  if (url.hostname === 'world.openfoodfacts.net') headers.authorization = `Basic ${Buffer.from('off:off').toString('base64')}`
  if (init.body !== undefined) headers['content-type'] = 'application/x-www-form-urlencoded'
  let res: Response
  try {
    res = await fetch(url, { method: init.method, headers, body: init.body, redirect: 'manual', signal: AbortSignal.timeout(20_000) })
  } catch (e) {
    const cause = (e as Error & { cause?: Error }).cause?.message ?? (e as Error).message
    throw new OffError('retry', `Could not reach Open Food Facts at ${url.origin}: ${cause}`)
  }
  if (res.status >= 300 && res.status < 400) {
    await res.body?.cancel()
    throw new OffError('fail', 'Open Food Facts answered with a redirect, which is refused.')
  }
  if (res.status === 401 || res.status === 403) {
    await res.body?.cancel()
    throw new OffError('auth', 'Open Food Facts refused the account. Check the user name and password in Settings.')
  }
  if (res.status === 404 && init.method === 'GET') {
    await res.body?.cancel()
    return { status: 404, json: null }
  }
  if (res.status === 429 || res.status >= 500) {
    await res.body?.cancel()
    throw new OffError('retry', `Open Food Facts answered HTTP ${res.status}.`)
  }
  if (!res.ok) {
    await res.body?.cancel()
    throw new OffError('fail', `Open Food Facts answered HTTP ${res.status}.`)
  }
  try {
    return { status: res.status, json: await res.json() }
  } catch {
    throw new OffError('retry', 'Open Food Facts did not return JSON.')
  }
}

const productByCode = async (code: string) => {
  const { json } = await offFetch(`/api/v2/product/${encodeURIComponent(code)}.json?fields=${FIELDS}`, { method: 'GET' })
  return json?.status === 0 || !json?.product ? null : json.product
}

async function write(row: Row, account: OffSettings, fields: Record<string, string>): Promise<void> {
  const body = new URLSearchParams({
    code: row.barcode,
    user_id: account.userId,
    password: account.password,
    app_name: 'Pewceps',
    app_version: appVersion,
    app_uuid: account.appUuid,
    comment: 'Added from the package label with Pewceps',
    ...fields,
  })
  const { json } = await offFetch('/cgi/product_jqm2.pl', { method: 'POST', body: body.toString() })
  if (Number(json?.status) === 1) return
  const said = text(json?.status_verbose ?? json?.error).slice(0, 200)
  if (/password|user|credential|sign|log ?in|auth/i.test(said)) throw new OffError('auth', 'Open Food Facts refused the account. Check the user name and password in Settings.')
  throw new OffError('fail', `Open Food Facts did not accept it${said ? `: ${said}` : ''}.`)
}

interface Row {
  id: number
  barcode: string
  payload: OffPayload
  attempts: number
}

/** Seconds to wait after this many tries: a minute, doubling, at most six hours. */
export const backoffSeconds = (attempts: number) => Math.min(BACKOFF_SECONDS.first * 2 ** (attempts - 1), BACKOFF_SECONDS.max)

export class OffSharer {
  private timer?: NodeJS.Timeout
  private current?: Promise<void>
  private stopped = false

  constructor(private db: Db) {}

  start(everyMs = 60_000) {
    this.timer = setInterval(() => void this.run(), everyMs)
    void this.run()
  }

  /** Stops the timer and waits for what is being sent. */
  async stop() {
    this.stopped = true
    clearInterval(this.timer)
    await this.current
  }

  /** Sends what is due. Two runs at once are harmless: a row is claimed by one of them only. */
  run(): Promise<void> {
    if (this.current) return this.current
    const done = this.loop()
      .catch((e) => console.error('Open Food Facts sharing:', (e as Error).message))
      .finally(() => {
        this.current = undefined
      })
    this.current = done
    return done
  }

  private async loop() {
    // A row left 'sending' by a crash goes back in the queue.
    await this.db.query(`update off_contributions set status = 'queued', updated_at = now() where status = 'sending' and updated_at < now() - make_interval(mins => $1)`, [STUCK_MINUTES])
    while (!this.stopped) {
      const account = await getSetting(this.db, 'off')
      if (!account?.enabled || !account.userId || !account.password || account.pausedAt) return
      const row = await this.claim()
      if (!row) return
      if (!(await this.process(row, account))) return
    }
  }

  /** The oldest due row, taken so that no other worker takes it; only while sharing is on. */
  private async claim(): Promise<Row | null> {
    const { rows } = await this.db.query(
      `update off_contributions set status = 'sending', attempts = attempts + 1, updated_at = now()
       where id = (select id from off_contributions where status = 'queued' and next_attempt_at <= now()
                   and exists (select 1 from settings where key = 'off' and value->>'enabled' = 'true')
                   order by id for update skip locked limit 1)
       returning id, barcode, payload, attempts`,
    )
    return rows[0] ?? null
  }

  /** False when the queue should stop for now. */
  private async process(row: Row, account: OffSettings): Promise<boolean> {
    try {
      const plan = planWrite(row.payload, await productByCode(row.barcode))
      if (plan.action === 'send') {
        await write(row, account, plan.fields)
        await this.finish(row, 'sent', null)
      } else if (plan.action === 'unchanged') {
        await this.finish(row, 'unchanged', null)
      } else {
        await this.finish(row, 'conflict', plan.message)
      }
      return true
    } catch (e) {
      const err = e instanceof OffError ? e : new OffError('retry', `Unexpected problem: ${(e as Error).message}`)
      const message = err.message.split(account.password).join('***')
      console.error(`Open Food Facts sharing (${row.barcode}): ${message}`)
      if (err.kind === 'auth') {
        await this.finish(row, 'failed', message)
        // The queue waits until the account is changed in Settings.
        await this.db.query(`update settings set value = value || jsonb_build_object('pausedAt', $1::text) where key = 'off'`, [new Date().toISOString()])
        return false
      }
      if (err.kind === 'fail') await this.finish(row, 'failed', message)
      else if (row.attempts >= MAX_ATTEMPTS) await this.finish(row, 'failed', `Gave up after ${MAX_ATTEMPTS} tries. ${message}`)
      else {
        await this.db.query(
          `update off_contributions set status = 'queued', last_error = $2, next_attempt_at = now() + make_interval(secs => $3), updated_at = now() where id = $1`,
          [row.id, message, backoffSeconds(row.attempts)],
        )
      }
      return true
    }
  }

  private finish(row: Row, status: string, error: string | null) {
    return this.db.query(`update off_contributions set status = $2, last_error = $3, updated_at = now() where id = $1`, [row.id, status, error])
  }
}
