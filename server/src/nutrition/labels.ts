import * as z from 'zod'
import type pg from 'pg'
import type { Queryable } from '../db.js'
import { canonical, normalize } from './names.js'
import { Amount, Facts, NUTRIENTS, Stated, known, per100, type Nutrients, type NutrientKey, type Per100 } from './nutrients.js'
import { queueContribution, type Sharing } from './off-contribution.js'
import { addFoodVersion, saveFoodOn, updateFood } from './store.js'

/** A food that cannot be saved as given; the message is written for the person. */
export class FoodError extends Error {}

export const FoodInput = z.strictObject({
  name: z.string().trim().min(1).max(120),
  brand: z.string().trim().min(1).max(120).optional(),
  barcode: z.string().regex(/^\d{8,14}$/, 'A barcode is 8 to 14 digits').optional(),
  aliases: z.array(z.string().trim().min(1).max(120)).max(20).optional(),
  kind: z.enum(['package_label', 'personal']),
  serving: Amount,
  stated: z.array(Stated).min(1),
})
export type FoodInput = z.output<typeof FoodInput>

/** The nutrients a label is expected to print; one that is missing is named, never filled in. */
const EXPECTED: NutrientKey[] = ['energy_kcal', 'protein_g', 'carbs_g', 'fat_g', 'fiber_g', 'sugar_g', 'saturated_fat_g', 'sodium_mg']

export interface Change {
  nutrient: NutrientKey
  /** null: not stated. */
  from: number | null
  to: number | null
}

export interface Review {
  name: string
  brand?: string
  barcode?: string
  aliases: string[]
  kind: FoodInput['kind']
  serving: Amount
  /** Exactly the values and units as stated. */
  stated: Stated[]
  per100: Per100 | null
  not_on_label: NutrientKey[]
  warnings: string[]
  updates?: { food_id: number; name: string; changes: Change[] }
}

const r2 = (n: number) => Math.round(n * 100) / 100
const digits = (s: string) => s.replace(/\D/g, '').replace(/^0+/, '')

export const factsOf = (input: FoodInput): Facts => Facts.parse({ basis: input.serving, stated: input.stated })

/** Things that look wrong on a label; they are shown to the person and never change a value. */
export function warningsFor(facts: Facts): string[] {
  const n = known(facts)
  const out: string[] = []
  const { energy_kcal: e, protein_g: p, carbs_g: c, fat_g: f } = n
  if (e !== undefined && p !== undefined && c !== undefined && f !== undefined) {
    const calc = 4 * p + 4 * c + 9 * f
    if (Math.abs(e - calc) > 0.2 * calc && Math.abs(e - calc) > 20) {
      out.push(`The energy (${r2(e)} kcal) differs from what protein, carbs and fat add up to (${r2(calc)} kcal). Check the label.`)
    }
  }
  const grams = facts.basis.grams
  if (grams && p !== undefined && c !== undefined && f !== undefined && p + c + f > grams) {
    out.push(`Protein, carbs and fat add up to ${r2(p + c + f)} g, more than the ${grams} g serving.`)
  }
  if (n.sugar_g !== undefined && c !== undefined && n.sugar_g > c) out.push(`Sugars (${r2(n.sugar_g)} g) are more than carbs (${r2(c)} g).`)
  if (n.saturated_fat_g !== undefined && f !== undefined && n.saturated_fat_g > f) {
    out.push(`Saturated fat (${r2(n.saturated_fat_g)} g) is more than fat (${r2(f)} g).`)
  }
  return out
}

export interface OwnFood {
  id: number
  kind: string
  name: string
  brand: string | null
  barcode: string | null
  facts: Facts
}

/** The person's active food this one replaces: same barcode, else the same name, brand and kind. */
export async function findOwn(db: Queryable, f: { kind: string; name: string; brand?: string; barcode?: string }): Promise<OwnFood | null> {
  const { rows } = await db.query(
    `select f.id, f.kind, f.name, f.brand, f.barcode, v.facts
     from foods f join lateral (select facts from food_versions where food_id = f.id order by id desc limit 1) v on true
     where f.archived_at is null order by f.id desc`,
  )
  const own = rows as OwnFood[]
  // A 12-digit UPC and its 13-digit EAN differ only by a leading zero.
  const same = f.barcode && own.find((r) => r.barcode && digits(r.barcode) === digits(f.barcode!))
  if (same) return same
  // With a barcode, the same name still matches a food saved before its barcode was known, never another product's.
  return own.find((r) => !(f.barcode && r.barcode) && r.kind === f.kind && canonical(r.name) === canonical(f.name) && normalize(r.brand ?? '') === normalize(f.brand ?? '')) ?? null
}

/** Per 100 g or ml when both have it, else per one of the basis; nothing when the two cannot be compared. */
export function changes(before: Facts, after: Facts): Change[] {
  const a = side(before)
  const b = side(after)
  if (a.unit !== b.unit) return []
  const out: Change[] = []
  for (const k of Object.keys(NUTRIENTS) as NutrientKey[]) {
    const from = a.nutrients[k]
    const to = b.nutrients[k]
    const [f, t] = [from === undefined ? null : r2(from), to === undefined ? null : r2(to)]
    // A nutrient the new label no longer states is a change too: it goes blank.
    if (f !== t) out.push({ nutrient: k, from: f, to: t })
  }
  return out
}

function side(f: Facts): { unit: string; nutrients: Nutrients } {
  const p = per100(f)
  if (p) return { unit: `100 ${p.unit}`, nutrients: p.nutrients }
  const each = Object.entries(known(f)).map(([n, v]) => [n, v / f.basis.quantity])
  return { unit: `1 ${f.basis.unit.toLowerCase()}`, nutrients: Object.fromEntries(each) }
}

export function roundPer100(p: Per100 | null): Per100 | null {
  if (!p) return null
  return { unit: p.unit, nutrients: Object.fromEntries(Object.entries(p.nutrients).map(([k, v]) => [k, Math.round(v * 1000) / 1000])) }
}

/** What a food draft keeps: the input as reviewed and the food it updates, if any. */
export interface FoodDraft {
  input: FoodInput
  update_food_id: number | null
}

export async function reviewFood(db: Queryable, input: FoodInput): Promise<{ review: Review; draft: FoodDraft }> {
  const facts = factsOf(input)
  const present = new Set(input.stated.map((s) => s.nutrient))
  const existing = await findOwn(db, input)
  const review: Review = {
    name: input.name,
    ...(input.brand ? { brand: input.brand } : {}),
    ...(input.barcode ? { barcode: input.barcode } : {}),
    aliases: input.aliases ?? [],
    kind: input.kind,
    serving: input.serving,
    stated: input.stated,
    per100: roundPer100(per100(facts)),
    not_on_label: EXPECTED.filter((k) => !present.has(k)),
    warnings: warningsFor(facts),
    ...(existing ? { updates: { food_id: existing.id, name: existing.name, changes: changes(existing.facts, facts) } } : {}),
  }
  return { review, draft: { input, update_food_id: existing?.id ?? null } }
}

export const foodSource = (input: FoodInput) => ({
  kind: input.kind,
  record_name: input.name,
  ...(input.brand ? { brand: input.brand } : {}),
  ...(input.barcode ? { barcode: input.barcode } : {}),
})

/** Saves a reviewed food: a new food, or a new version of the one it updates (old meals keep their own copy). */
export async function commitFood(c: pg.PoolClient, draft: FoodDraft) {
  const { input } = draft
  const facts = factsOf(input)
  const source = foodSource(input)
  let saved: { food_id: number; version_id: number; created: boolean; name: string }
  if (draft.update_food_id !== null) {
    const { rowCount } = await c.query('select 1 from foods where id = $1 and archived_at is null', [draft.update_food_id])
    if (!rowCount) throw new FoodError('The food this would update was archived since the review. Prepare it again.')
    const version_id = await addFoodVersion(c, draft.update_food_id, facts, source)
    await updateFood(c, draft.update_food_id, { name: input.name, brand: input.brand, barcode: input.barcode, aliases: input.aliases })
    saved = { food_id: draft.update_food_id, version_id, created: false, name: input.name }
  } else {
    saved = { ...(await saveFoodOn(c, { kind: input.kind, name: input.name, brand: input.brand, barcode: input.barcode, aliases: input.aliases, facts, source })), created: true, name: input.name }
  }
  // After the food is saved; a problem queueing it is undone alone and never fails the save.
  const sharing: Sharing | undefined = input.kind === 'package_label' ? await queueContribution(c, saved, input) : undefined
  return { ...saved, ...(sharing ? { sharing } : {}) }
}
