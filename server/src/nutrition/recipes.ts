import * as z from 'zod'
import type pg from 'pg'
import type { Queryable } from '../db.js'
import { changes, findOwn, roundPer100, type Change } from './labels.js'
import {
  Facts,
  ItemInput,
  NUTRIENTS,
  isEstimate,
  per100,
  scale,
  snapshot,
  totals,
  type ItemSnapshot,
  type NutrientKey,
  type Nutrients,
  type Per100,
  type Source,
} from './nutrients.js'
import { addFoodVersion, saveFoodOn, updateFood, type RecipeSnapshot } from './store.js'

/** A recipe that cannot be saved as given; the message is written for the person. */
export class RecipeError extends Error {}

export const RecipeInput = z.strictObject({
  name: z.string().trim().min(1).max(120),
  aliases: z.array(z.string().trim().min(1).max(120)).max(20).optional(),
  ingredients: z.array(ItemInput).min(1).max(60),
  servings: z.number().finite().positive(),
  cooked_grams: z.number().finite().positive().optional(),
})
export type RecipeInput = z.input<typeof RecipeInput>

/** Without these four an ingredient makes the whole recipe's numbers untrustworthy. */
const MACROS: NutrientKey[] = ['energy_kcal', 'protein_g', 'carbs_g', 'fat_g']

export interface RecipeReview {
  name: string
  aliases: string[]
  servings: number
  cooked_grams?: number
  ingredients: { name: string; portion: ItemSnapshot['portion']; estimated: boolean; nutrients: Nutrients }[]
  /** For the whole recipe, then for one serving; only nutrients that every ingredient states. */
  total: Nutrients
  per_serving: Nutrients
  per100: Per100 | null
  /** Nutrients that some ingredients state and others do not: left out, never summed as if complete. */
  incomplete: NutrientKey[]
  includes_estimates: boolean
  updates?: { food_id: number; name: string; changes: Change[] }
}

export interface RecipeDraft {
  name: string
  aliases: string[]
  facts: Facts
  source: Source
  recipe: RecipeSnapshot
  update_food_id: number | null
}

/** For showing only; the draft keeps full precision. */
const rounded = (n: Nutrients): Nutrients => Object.fromEntries(Object.entries(n).map(([k, v]) => [k, Math.round(v * 1000) / 1000]))
const r6 = (n: number) => Math.round(n * 1e6) / 1e6

export async function reviewRecipe(db: Queryable, input: RecipeInput): Promise<{ review: RecipeReview; draft: RecipeDraft }> {
  const r = RecipeInput.parse(input)
  const items = r.ingredients.map(snapshot)
  for (const i of items) {
    const missing = MACROS.filter((k) => i.nutrients[k] === undefined)
    if (missing.length) {
      throw new RecipeError(
        `${i.name} does not state ${missing.map((k) => NUTRIENTS[k].label.toLowerCase()).join(', ')}, so the recipe would be wrong. ` +
          'Use another record for it, or an estimate that states energy, protein, carbs and fat.',
      )
    }
  }
  const sum = totals(items.map((i) => ({ nutrients: i.nutrients, estimated: isEstimate(i) })))
  const total: Nutrients = {}
  for (const k of Object.keys(sum.nutrients) as NutrientKey[]) if (!sum.incomplete.includes(k)) total[k] = r6(sum.nutrients[k]!)
  const includes = sum.has_estimates

  // The stated values are for all the servings; one serving is a share of them.
  const facts = Facts.parse({
    basis: { quantity: r.servings, unit: 'serving', ...(r.cooked_grams ? { grams: r.cooked_grams } : {}) },
    stated: (Object.keys(total) as NutrientKey[]).map((k) => ({ nutrient: k, value: total[k]!, unit: NUTRIENTS[k].unit })),
  })
  const source: Source = { kind: 'personal', record_name: r.name, ...(includes ? { includes_estimates: true } : {}) }
  const existing = await findOwn(db, { kind: 'recipe', name: r.name })
  const recipe: RecipeSnapshot = { servings: r.servings, ...(r.cooked_grams ? { cooked_grams: r.cooked_grams } : {}), ingredients: items }
  const aliases = r.aliases ?? []
  const review: RecipeReview = {
    name: r.name,
    aliases,
    servings: r.servings,
    ...(r.cooked_grams ? { cooked_grams: r.cooked_grams } : {}),
    ingredients: items.map((i) => ({ name: i.name, portion: i.portion, estimated: isEstimate(i), nutrients: rounded(Object.fromEntries(MACROS.map((k) => [k, i.nutrients[k]!]))) })),
    total: rounded(total),
    per_serving: rounded(scale(total, 1 / r.servings)),
    per100: roundPer100(per100(facts)),
    incomplete: sum.incomplete,
    includes_estimates: includes,
    ...(existing ? { updates: { food_id: existing.id, name: existing.name, changes: changes(existing.facts, facts) } } : {}),
  }
  return { review, draft: { name: r.name, aliases, facts, source, recipe, update_food_id: existing?.id ?? null } }
}

/** Saves a reviewed recipe as a food with its ingredients kept in the version. */
export async function commitRecipe(c: pg.PoolClient, d: RecipeDraft) {
  if (d.update_food_id !== null) {
    const { rowCount } = await c.query('select 1 from foods where id = $1 and archived_at is null', [d.update_food_id])
    if (!rowCount) throw new RecipeError('The recipe this would update was archived since the review. Prepare it again.')
    const version_id = await addFoodVersion(c, d.update_food_id, d.facts, d.source, d.recipe)
    await updateFood(c, d.update_food_id, { name: d.name, aliases: d.aliases.length ? d.aliases : undefined })
    return { food_id: d.update_food_id, version_id, created: false, name: d.name }
  }
  const saved = await saveFoodOn(c, { kind: 'recipe', name: d.name, aliases: d.aliases, facts: d.facts, source: d.source, recipe: d.recipe })
  return { ...saved, created: true, name: d.name }
}
