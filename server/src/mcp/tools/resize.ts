/** Resizing the portion of foods in a meal under review or already logged: shared by prepare_meal_change and revise_meal_review. */
import * as z from 'zod'
import type { Queryable } from '../../db.js'
import { portionText } from '../../nutrition/meals.js'
import { ItemInput } from '../../nutrition/nutrients.js'
import { resolvePortion } from '../../nutrition/portions.js'
import { ToolError } from '../shared.js'

/** A new quantity for the food at a position; it keeps its own facts and source, only the portion is rescaled. */
export const RESIZE = z.strictObject({
  position: z.number().int().min(0),
  quantity: z.number().positive(),
  unit: z.string().trim().min(1).max(40),
  grams: z.number().positive().optional(),
  ml: z.number().positive().optional(),
  estimated: z.boolean().optional().describe('True when the new quantity (or its weight) is a guess'),
  katori_unknown: z.boolean().optional().describe('True only after the person was asked how big their katori is and does not know; then your own grams (with estimated true) are accepted'),
})
export type Resize = z.output<typeof RESIZE>

type Food = Pick<ItemInput, 'name' | 'portion' | 'portion_estimated' | 'facts' | 'source'>

/**
 * The foods after the resizes and removals, one line per change, and the questions that stop a resize (a quantity that
 * cannot be sized). Each food is `foods[i]` with its `position`; `make` builds a food of the caller's kind from a new item.
 */
export async function resizeFoods<T extends Food>(
  db: Queryable,
  foods: (T & { position: number })[],
  change: Resize[] | undefined,
  remove: number[] | undefined,
  make: (i: ItemInput) => T,
): Promise<{ items: T[]; lines: string[]; questions: string[] }> {
  const positions = new Set(foods.map((i) => i.position))
  const changed = new Map<number, Resize>()
  for (const c of change ?? []) {
    if (!positions.has(c.position)) throw new ToolError(`This meal has no food at position ${c.position}; positions are ${[...positions].join(', ')}.`)
    if (changed.has(c.position)) throw new ToolError(`Position ${c.position} is in change twice.`)
    changed.set(c.position, c)
  }
  const removed = new Set(remove ?? [])
  for (const p of removed) {
    if (!positions.has(p)) throw new ToolError(`This meal has no food at position ${p}; positions are ${[...positions].join(', ')}.`)
    if (changed.has(p)) throw new ToolError(`Position ${p} is in both change and remove. Pick one.`)
  }

  const questions: string[] = []
  const lines: string[] = []
  const items: T[] = []
  for (const old of foods) {
    const { position, ...kept } = old
    if (removed.has(position)) {
      lines.push(`Removed: ${old.name}, ${portionText(old.portion)}`)
      continue
    }
    const c = changed.get(position)
    if (!c) {
      items.push(kept as unknown as T)
      continue
    }
    // Its own stored facts and source, never the food's current version; its old portion is the serving that "3 katori" scales from.
    // Scaled from a guess it is still a guess; a weight or volume the person now gives is not.
    const estimated = c.estimated ?? (c.grams === undefined && c.ml === undefined && old.portion_estimated)
    const r = await resolvePortion(db, { name: old.name, quantity: c.quantity, unit: c.unit, grams: c.grams, ml: c.ml, estimated, katori_unknown: c.katori_unknown }, { facts: old.facts, servings: [old.portion] })
    if ('ask' in r) {
      questions.push(r.ask)
      continue
    }
    const next = make(ItemInput.parse({ name: old.name, portion: r.portion, portion_estimated: r.estimated, facts: old.facts, source: old.source }))
    if (portionText(next.portion) === portionText(old.portion) && next.portion_estimated === old.portion_estimated) items.push(kept as unknown as T)
    else {
      items.push(next)
      lines.push(`${old.name}: ${portionText(old.portion)} → ${portionText(next.portion)}`)
    }
  }
  return { items, lines, questions }
}
