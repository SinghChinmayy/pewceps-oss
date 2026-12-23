import type { Queryable } from '../db.js'
import { canonical } from './names.js'
import type { ItemSnapshot, Source } from './nutrients.js'
import { getMeal, type Meal } from './store.js'

const WITHIN_MINUTES = 90
const MIN_OVERLAP = 0.5

type Named = Pick<ItemSnapshot, 'name' | 'source'>

const sameRecord = (a: Source, b: Source) =>
  (a.food_id !== undefined && a.food_id === b.food_id) || (a.dataset !== undefined && a.dataset === b.dataset && a.record_id === b.record_id)

/** The same food: one canonical name, or one source record whatever it was called. */
const sameFood = (a: Named, b: Named) => canonical(a.name) === canonical(b.name) || sameRecord(a.source, b.source)

/** Shared foods over the larger food count, so a side dish added to a meal does not hide it. */
function overlap(a: Named[], b: Named[]): number {
  const shared = a.filter((x) => b.some((y) => sameFood(x, y))).length
  return shared / Math.max(a.length, b.length)
}

export interface Duplicate {
  meal: Meal
  /** The name of the app that logged it, when it is known. */
  app: string | null
}

/**
 * Live meals that look like the one about to be logged: the same day, the same type or within 90 minutes,
 * and at least half of the foods in common. `excludeId` leaves out a meal that is being changed.
 */
export async function likelyDuplicates(db: Queryable, meal: { day: string; at: Date; type: string; items: Named[] }, excludeId?: number): Promise<Duplicate[]> {
  const { rows } = await db.query(
    `select m.id, c.info->>'client_name' as app from meals m left join oauth_clients c on c.client_id = m.logged_by
     where m.day = $1 and m.deleted_at is null and m.id <> $2
       and (m.type = $3 or abs(extract(epoch from (m.at - $4::timestamptz))) <= $5)
     order by m.at, m.id`,
    [meal.day, excludeId ?? 0, meal.type, meal.at, WITHIN_MINUTES * 60],
  )
  const found: Duplicate[] = []
  // One at a time: db may be a transaction's single client.
  for (const r of rows) {
    const other = await getMeal(db, r.id)
    if (other && overlap(meal.items, other.items) >= MIN_OVERLAP) found.push({ meal: other, app: r.app ?? null })
  }
  return found
}
