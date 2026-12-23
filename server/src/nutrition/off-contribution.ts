import type pg from 'pg'
import type { Queryable } from '../db.js'
import { getSetting } from '../settings.js'
import type { FoodInput } from './labels.js'
import { KEYS } from './off.js'
import type { Amount, NutrientKey, Stated } from './nutrients.js'

/** What is public about a package label: nothing else is ever sent to Open Food Facts. */
export interface OffPayload {
  barcode: string
  name: string
  brand?: string
  /** The serving as printed, e.g. "1 scoop (32 g)". */
  serving_size: string
  /** '100g' when the label states 100 g or 100 ml, else the serving. */
  per: '100g' | 'serving'
  basis: Amount
  /** Exactly as stated, with units; only nutrients Open Food Facts has a name for. */
  nutrients: Stated[]
}

export type Sharing = 'queued' | 'off' | 'not_eligible'

/** GS1 check digit of an EAN-8, UPC-A, EAN-13 or GTIN-14. */
export function validBarcode(code: string): boolean {
  if (!/^\d+$/.test(code) || ![8, 12, 13, 14].includes(code.length)) return false
  const digits = [...code].map(Number)
  const check = digits.pop()!
  const sum = digits.reverse().reduce((s, d, i) => s + d * (i % 2 === 0 ? 3 : 1), 0)
  return (10 - (sum % 10)) % 10 === check
}

/** The Open Food Facts field name and unit for a stated nutrient, or null when it has none. */
export function offField(s: Stated): { name: string; unit: string } | null {
  if (s.nutrient === 'energy_kcal') return s.unit === 'kJ' ? { name: 'energy-kj', unit: 'kJ' } : { name: 'energy-kcal', unit: 'kcal' }
  const name = KEYS[s.nutrient as NutrientKey]
  return name ? { name, unit: s.unit === 'ug' ? 'µg' : s.unit } : null
}

const num = (n: number) => String(Math.round(n * 1000) / 1000)

/** The one place that decides what leaves the server: a whitelist, so aliases, notes, measures and ids cannot slip in. */
export function offPayload(input: Pick<FoodInput, 'name' | 'brand' | 'barcode' | 'serving' | 'stated'>): OffPayload {
  const { serving: b } = input
  const unit = b.unit.toLowerCase()
  const extra = unit === 'g' || unit === 'ml' ? '' : b.grams ? ` (${num(b.grams)} g)` : b.ml ? ` (${num(b.ml)} ml)` : ''
  return {
    barcode: String(input.barcode),
    name: input.name,
    ...(input.brand ? { brand: input.brand } : {}),
    serving_size: `${num(b.quantity)} ${b.unit}${extra}`,
    per: b.quantity === 100 && (unit === 'g' || unit === 'ml') ? '100g' : 'serving',
    basis: { quantity: b.quantity, unit: b.unit, ...(b.grams ? { grams: b.grams } : {}), ...(b.ml ? { ml: b.ml } : {}) },
    nutrients: input.stated.filter((s) => offField(s)).map((s) => ({ nutrient: s.nutrient, value: s.value, unit: s.unit })),
  }
}

/** A package label with a real barcode and something Open Food Facts can store. */
export const eligible = (input: FoodInput) =>
  input.kind === 'package_label' && !!input.barcode && validBarcode(input.barcode) && offPayload(input).nutrients.length > 0

export async function sharingEnabled(q: Queryable): Promise<boolean> {
  return (await getSetting(q, 'off'))?.enabled === true
}

/** Whether saving this label would publish it, so the person is told before they confirm. */
export async function willShare(q: Queryable, input: FoodInput): Promise<boolean> {
  return eligible(input) && (await sharingEnabled(q))
}

/**
 * Queues a just-saved label, inside the transaction that saved it. It runs behind a savepoint, so a problem here
 * is undone alone and the food stays saved; nothing is sent from here.
 */
export async function queueContribution(c: pg.PoolClient, saved: { food_id: number; version_id: number }, input: FoodInput): Promise<Sharing> {
  await c.query('savepoint off_queue')
  try {
    let result: Sharing = 'off'
    if (await sharingEnabled(c)) {
      result = 'not_eligible'
      if (eligible(input)) {
        const payload = offPayload(input)
        // A label corrected before it was sent: only the corrected one goes out.
        await c.query(`update off_contributions set status = 'cancelled', updated_at = now() where food_id = $1 and status = 'queued'`, [saved.food_id])
        await c.query(
          `insert into off_contributions (food_id, food_version_id, barcode, payload) values ($1, $2, $3, $4)
           on conflict (food_version_id) do nothing`,
          [saved.food_id, saved.version_id, payload.barcode, JSON.stringify(payload)],
        )
        result = 'queued'
      }
    }
    await c.query('release savepoint off_queue')
    return result
  } catch (e) {
    await c.query('rollback to savepoint off_queue').catch(() => {})
    console.error('Open Food Facts queue:', (e as Error).message)
    return 'not_eligible'
  }
}

/** Sharing was turned off or the account removed: what waits is not sent. */
export async function cancelQueued(q: Queryable): Promise<void> {
  await q.query(`update off_contributions set status = 'cancelled', updated_at = now() where status = 'queued'`)
}
