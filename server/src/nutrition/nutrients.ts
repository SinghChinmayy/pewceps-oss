import * as z from 'zod'

/** Every nutrient the app tracks. The key carries the unit, and values are always stored in it. */
export const NUTRIENTS = {
  energy_kcal: { unit: 'kcal', label: 'Energy' },
  protein_g: { unit: 'g', label: 'Protein' },
  carbs_g: { unit: 'g', label: 'Carbohydrate' },
  fat_g: { unit: 'g', label: 'Fat' },
  fiber_g: { unit: 'g', label: 'Fibre' },
  sugar_g: { unit: 'g', label: 'Sugars' },
  added_sugar_g: { unit: 'g', label: 'Added sugars' },
  saturated_fat_g: { unit: 'g', label: 'Saturated fat' },
  trans_fat_g: { unit: 'g', label: 'Trans fat' },
  monounsaturated_fat_g: { unit: 'g', label: 'Monounsaturated fat' },
  polyunsaturated_fat_g: { unit: 'g', label: 'Polyunsaturated fat' },
  omega3_g: { unit: 'g', label: 'Omega-3' },
  cholesterol_mg: { unit: 'mg', label: 'Cholesterol' },
  sodium_mg: { unit: 'mg', label: 'Sodium' },
  potassium_mg: { unit: 'mg', label: 'Potassium' },
  calcium_mg: { unit: 'mg', label: 'Calcium' },
  iron_mg: { unit: 'mg', label: 'Iron' },
  magnesium_mg: { unit: 'mg', label: 'Magnesium' },
  phosphorus_mg: { unit: 'mg', label: 'Phosphorus' },
  zinc_mg: { unit: 'mg', label: 'Zinc' },
  copper_mg: { unit: 'mg', label: 'Copper' },
  manganese_mg: { unit: 'mg', label: 'Manganese' },
  selenium_ug: { unit: 'ug', label: 'Selenium' },
  iodine_ug: { unit: 'ug', label: 'Iodine' },
  chromium_ug: { unit: 'ug', label: 'Chromium' },
  molybdenum_ug: { unit: 'ug', label: 'Molybdenum' },
  chloride_mg: { unit: 'mg', label: 'Chloride' },
  vitamin_a_ug: { unit: 'ug', label: 'Vitamin A' },
  vitamin_c_mg: { unit: 'mg', label: 'Vitamin C' },
  vitamin_d_ug: { unit: 'ug', label: 'Vitamin D' },
  vitamin_e_mg: { unit: 'mg', label: 'Vitamin E' },
  vitamin_k_ug: { unit: 'ug', label: 'Vitamin K' },
  thiamin_mg: { unit: 'mg', label: 'Thiamin (B1)' },
  riboflavin_mg: { unit: 'mg', label: 'Riboflavin (B2)' },
  niacin_mg: { unit: 'mg', label: 'Niacin (B3)' },
  pantothenic_acid_mg: { unit: 'mg', label: 'Pantothenic acid (B5)' },
  vitamin_b6_mg: { unit: 'mg', label: 'Vitamin B6' },
  biotin_ug: { unit: 'ug', label: 'Biotin (B7)' },
  folate_ug: { unit: 'ug', label: 'Folate (B9)' },
  vitamin_b12_ug: { unit: 'ug', label: 'Vitamin B12' },
  choline_mg: { unit: 'mg', label: 'Choline' },
  caffeine_mg: { unit: 'mg', label: 'Caffeine' },
  alcohol_g: { unit: 'g', label: 'Alcohol' },
} as const satisfies Record<string, { unit: 'kcal' | 'g' | 'mg' | 'ug'; label: string }>

export type NutrientKey = keyof typeof NUTRIENTS
/** A nutrient that is not stated is absent from the object: never 0, never null. */
export type Nutrients = Partial<Record<NutrientKey, number>>

const KEYS = Object.keys(NUTRIENTS) as NutrientKey[]

const positive = z.number().finite().positive()

const AMOUNT_TOLERANCE = 1e-9

export const Amount = z
  .strictObject({
    quantity: positive,
    unit: z.string().trim().min(1).max(40),
    grams: positive.optional(),
    ml: positive.optional(),
  })
  .transform((a, ctx) => {
    // 100 g is already a weight, so the weight is never asked for again.
    const u = a.unit.toLowerCase()
    const field = u === 'g' ? 'grams' : u === 'ml' ? 'ml' : null
    if (!field) return a
    const given = a[field]
    if (given !== undefined && Math.abs(given - a.quantity) > AMOUNT_TOLERANCE * a.quantity) {
      ctx.issues.push({ code: 'custom', message: `${a.quantity} ${a.unit} contradicts ${field}=${given}`, input: a })
      return z.NEVER
    }
    return { ...a, [field]: a.quantity }
  })
export type Amount = z.output<typeof Amount>

const STATED_UNITS = ['kcal', 'kJ', 'g', 'mg', 'ug', 'IU'] as const
export const Stated = z.strictObject({
  nutrient: z.enum(KEYS),
  value: z.number().finite().min(0),
  unit: z.enum(STATED_UNITS),
})
export type Stated = z.infer<typeof Stated>

const MASS_IN_UG = { g: 1e6, mg: 1e3, ug: 1 } as const

/** Why a stated unit cannot be turned into the nutrient's own unit, or null when it can. */
function unitProblem(nutrient: NutrientKey, unit: Stated['unit']): string | null {
  const target = NUTRIENTS[nutrient].unit
  if (unit === 'IU') {
    // Vitamin A and E depend on the form (retinol, beta-carotene, natural or synthetic), so only D has one factor.
    return nutrient === 'vitamin_d_ug' ? null : `${nutrient} cannot be converted from IU; give it in ${target}`
  }
  const energy = unit === 'kcal' || unit === 'kJ'
  if (energy !== (target === 'kcal')) return `${nutrient} is in ${target}, not ${unit}`
  return null
}

/** The value in the nutrient's own unit. */
export function toCanonical(stated: Stated): number {
  const problem = unitProblem(stated.nutrient, stated.unit)
  if (problem) throw new Error(problem)
  const { value, unit, nutrient } = stated
  if (unit === 'IU') return value / 40
  if (unit === 'kcal') return value
  if (unit === 'kJ') return value / 4.184
  return (value * MASS_IN_UG[unit]) / MASS_IN_UG[NUTRIENTS[nutrient].unit as 'g' | 'mg' | 'ug']
}

export const Facts = z
  .strictObject({ basis: Amount, stated: z.array(Stated).min(1) })
  .superRefine((f, ctx) => {
    const seen = new Set<string>()
    f.stated.forEach((s, i) => {
      if (seen.has(s.nutrient)) ctx.addIssue({ code: 'custom', message: `${s.nutrient} is stated twice`, path: ['stated', i] })
      seen.add(s.nutrient)
      const problem = unitProblem(s.nutrient, s.unit)
      if (problem) ctx.addIssue({ code: 'custom', message: problem, path: ['stated', i, 'unit'] })
    })
  })
export type Facts = z.output<typeof Facts>

export const Source = z
  .strictObject({
    kind: z.enum(['personal', 'package_label', 'database', 'estimate']),
    dataset: z.enum(['usda', 'indb', 'ifct', 'off']).optional(),
    record_id: z.string().min(1).optional(),
    record_name: z.string().optional(),
    brand: z.string().optional(),
    barcode: z.string().optional(),
    version: z.string().optional(),
    url: z.string().optional(),
    retrieved_at: z.iso.datetime({ offset: true }).optional(),
    food_id: z.number().int().optional(),
    food_version_id: z.number().int().optional(),
    /** A recipe whose ingredients include an estimate: the estimate is in its numbers too. */
    includes_estimates: z.boolean().optional(),
  })
  .superRefine((s, ctx) => {
    if (s.kind === 'database') {
      if (!s.dataset) ctx.addIssue({ code: 'custom', message: 'A database source needs a dataset', path: ['dataset'] })
      if (!s.record_id) ctx.addIssue({ code: 'custom', message: 'A database source needs a record_id', path: ['record_id'] })
    } else if (s.dataset) {
      ctx.addIssue({ code: 'custom', message: `A ${s.kind} source has no dataset`, path: ['dataset'] })
    }
  })
export type Source = z.infer<typeof Source>

export const ItemInput = z.strictObject({
  name: z.string().trim().min(1),
  portion: Amount,
  portion_estimated: z.boolean().default(false),
  facts: Facts,
  source: Source,
})
export type ItemInput = z.output<typeof ItemInput>

/** The nutrients the source states, in canonical units, for its own basis. */
export function known(facts: Facts): Nutrients {
  const out: Nutrients = {}
  for (const s of facts.stated) out[s.nutrient] = toCanonical(s)
  return out
}

/** Unit names compare lowercase and singular: 'Katoris' and 'katori' are one unit. */
export function unitKey(unit: string): string {
  const u = unit.trim().toLowerCase()
  if (u.length > 3 && u.endsWith('ies')) return u.slice(0, -3) + 'y'
  if (/(ch|sh|ss|x)es$/.test(u)) return u.slice(0, -2)
  if (u.length > 2 && u.endsWith('s') && !u.endsWith('ss')) return u.slice(0, -1)
  return u
}

/** How many of the basis the portion is, or null when the two amounts cannot be compared. */
export function ratio(portion: Amount, basis: Amount): number | null {
  if (portion.grams && basis.grams) return portion.grams / basis.grams
  if (portion.ml && basis.ml) return portion.ml / basis.ml
  if (unitKey(portion.unit) === unitKey(basis.unit)) return portion.quantity / basis.quantity
  return null
}

export function scale(nutrients: Nutrients, factor: number): Nutrients {
  const out: Nutrients = {}
  for (const k of Object.keys(nutrients) as NutrientKey[]) out[k] = nutrients[k]! * factor
  return out
}

export interface Per100 {
  unit: 'g' | 'ml'
  nutrients: Nutrients
}

/** Per 100 g (preferred) or per 100 ml; null when the basis has neither. */
export function per100(facts: Facts): Per100 | null {
  const { grams, ml } = facts.basis
  if (grams) return { unit: 'g', nutrients: scale(known(facts), 100 / grams) }
  if (ml) return { unit: 'ml', nutrients: scale(known(facts), 100 / ml) }
  return null
}

/** Raised when a portion cannot be compared with a basis; the message is written for the person. */
export class AmountError extends Error {}

export interface ItemSnapshot {
  name: string
  portion: Amount
  portion_estimated: boolean
  facts: Facts
  source: Source
  per100: Per100 | null
  nutrients: Nutrients
}

/** Everything a logged item keeps, copied so that it shares nothing with the food it came from. */
export function snapshot(input: ItemInput): ItemSnapshot {
  const copy = structuredClone(input)
  const r = ratio(copy.portion, copy.facts.basis)
  if (r === null) {
    const p = copy.portion
    const b = copy.facts.basis
    throw new AmountError(
      `${copy.name}: cannot compare ${p.quantity} ${p.unit} with the ${b.quantity} ${b.unit} the nutrients are stated for. ` +
        `Give the weight in grams or the volume in ml of ${p.quantity} ${p.unit}.`,
    )
  }
  return {
    name: copy.name,
    portion: copy.portion,
    portion_estimated: copy.portion_estimated,
    facts: copy.facts,
    source: copy.source,
    per100: per100(copy.facts),
    nutrients: scale(known(copy.facts), r),
  }
}

export interface Totals {
  nutrients: Nutrients
  /** Nutrients that some items state and others do not, so the sum is a lower bound. */
  incomplete: NutrientKey[]
  has_estimates: boolean
}

/** An item counts as an estimate when its portion, its source or an ingredient of it is one. */
export const isEstimate = (i: { portion_estimated: boolean; source: Source }) =>
  i.portion_estimated || i.source.kind === 'estimate' || i.source.includes_estimates === true

export function totals(items: { nutrients: Nutrients; estimated: boolean }[]): Totals {
  const sum: Nutrients = {}
  const counts: Partial<Record<NutrientKey, number>> = {}
  for (const item of items) {
    for (const k of Object.keys(item.nutrients) as NutrientKey[]) {
      sum[k] = (sum[k] ?? 0) + item.nutrients[k]!
      counts[k] = (counts[k] ?? 0) + 1
    }
  }
  const incomplete = (Object.keys(counts) as NutrientKey[]).filter((k) => counts[k]! < items.length)
  return { nutrients: sum, incomplete, has_estimates: items.some((i) => i.estimated) }
}
