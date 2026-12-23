/** The item a person ate or put in a recipe, as the assistant sends it, and how it becomes a priced portion. */
import * as z from 'zod'
import type { Queryable } from '../../db.js'
import { byRef, type Ref } from '../../nutrition/lookup.js'
import { Amount, Facts, Stated, type ItemInput, type Source } from '../../nutrition/nutrients.js'
import { resolvePortion } from '../../nutrition/portions.js'
import { ToolError } from '../shared.js'

export const REF = z.union([
  z.strictObject({ food_id: z.number().int() }),
  z.strictObject({ dataset: z.enum(['usda', 'indb', 'ifct', 'off']), record_id: z.string().min(1) }),
])

/** One ingredient of a recipe or one food of a meal. */
export const ITEM = z
  .strictObject({
    name: z.string().trim().min(1).describe('The food, e.g. "toor dal"'),
    quantity: z.number().positive(),
    unit: z.string().trim().min(1).max(40).describe('The unit the person used: g, kg, ml, cup, tbsp, katori, piece ...'),
    grams: z.number().positive().optional().describe('The weight of this quantity, when known. Leave it out for a katori unless the person said it'),
    ml: z.number().positive().optional().describe('The volume of this quantity, when known'),
    estimated: z.boolean().optional().describe('True when the quantity (or its weight) is a guess'),
    katori_unknown: z.boolean().optional().describe('True only after the person was asked how big their katori is and does not know; then your own grams (with estimated true) are accepted'),
    ref: REF.optional().describe('The food record to use, from find_food'),
    estimate: z.strictObject({ basis: Amount, stated: z.array(Stated).min(1) }).optional().describe('Your own estimate of the nutrients, when no record fits; use this only after saying so to the person'),
  })
  .refine((i) => (i.ref === undefined) !== (i.estimate === undefined), { message: 'Give exactly one of ref and estimate for each item' })

/** Looks each item's record up and sizes its portion; what cannot be sized comes back as questions for the person. */
export async function resolveItems(db: Queryable, input: z.output<typeof ITEM>[]): Promise<{ items: z.input<typeof ItemInput>[]; questions: string[] }> {
  const questions: string[] = []
  const items: z.input<typeof ItemInput>[] = []
  for (const it of input) {
    const food =
      it.ref !== undefined
        ? await byRef(db, it.ref as Ref)
        : { facts: Facts.parse(it.estimate), servings: [] as Amount[], source: { kind: 'estimate' } as Source }
    if (!food) throw new ToolError(`${it.name}: that food record does not exist (or was archived). Look it up again with find_food.`)
    const r = await resolvePortion(db, it, food)
    if ('ask' in r) {
      questions.push(r.ask)
      continue
    }
    items.push({ name: it.name, portion: r.portion, portion_estimated: r.estimated, facts: food.facts, source: food.source })
  }
  return { items, questions }
}
