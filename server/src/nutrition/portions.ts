import type { Queryable } from '../db.js'
import { getSetting, setSetting } from '../settings.js'
import { canonical } from './names.js'
import { Amount, ratio, unitKey, type Facts } from './nutrients.js'

const OZ_G = 28.3495
const WEIGHT_G: Record<string, number> = { g: 1, kg: 1000, oz: OZ_G }
const ML: Record<string, number> = { ml: 1, l: 1000 }
// Household volumes; a katori is the person's own, from settings.
const HOUSEHOLD_ML: Record<string, number> = { cup: 240, tbsp: 15, tablespoon: 15, tsp: 5, teaspoon: 5 }

export const KATORI_ML = { min: 20, max: 1000 }

export async function setKatoriMl(db: Queryable, ml: number) {
  if (!(ml >= KATORI_ML.min && ml <= KATORI_ML.max)) throw new RangeError(`A katori is between ${KATORI_ML.min} and ${KATORI_ML.max} ml`)
  await setSetting(db, 'portions', { ...(await getSetting(db, 'portions')), katoriMl: ml })
}

export async function setMeasure(db: Queryable, food: string, unit: string, grams: number, ml?: number) {
  await db.query(
    `insert into food_measures (food, unit, grams, ml) values ($1, $2, $3, $4)
     on conflict (food, unit) do update set grams = excluded.grams, ml = excluded.ml`,
    [canonical(food), unitKey(unit), grams, ml ?? null],
  )
}

export interface PortionRequest {
  name: string
  quantity: number
  unit: string
  grams?: number
  ml?: number
  estimated?: boolean
  /** The person was asked for their katori's size and does not know it. */
  katori_unknown?: boolean
}

/** The part of a candidate food that decides what a portion weighs. */
export interface PortionBasis {
  facts: Facts
  servings: Amount[]
}

export type Resolved = { portion: Amount; estimated: boolean } | { ask: string }

/**
 * Turns "1.5 katori of dal" into an amount that can be compared with the food's basis. The person's own words
 * stay in the portion (quantity and unit) next to the grams or ml. A volume becomes a weight only through this
 * food's own density, never one density for all foods; without it the person is asked.
 */
export async function resolvePortion(db: Queryable, req: PortionRequest, food: PortionBasis): Promise<Resolved> {
  const { name, quantity, unit } = req
  const u = unitKey(unit)
  const estimated = req.estimated ?? false
  const basis = food.facts.basis
  const askWeight = (): Resolved => ({
    ask: `How many grams is ${quantity} ${unit} of ${name}? If you are not sure, an estimate is fine; say that it is an estimate.`,
  })
  const done = (p: { grams?: number; ml?: number }): Promise<Resolved> => finish({ portion: Amount.parse({ quantity, unit, ...p }), estimated })

  const same = (listed: string) => sameUnit(listed, u, name)
  // Measures of this food: its own basis, what the person confirmed, then the serving sizes the source lists.
  const known = async () => scaled(basis, same, quantity) ?? (await measure(db, name, u, quantity)) ?? food.servings.map((s) => scaled(s, same, quantity)).find((s) => s)
  const katoriMl = async () => (await getSetting(db, 'portions'))?.katoriMl
  const askKatori = (): Resolved => ({
    ask: `How big is your katori in ml? (Once I know, I will use it for every katori.) Or tell me how many grams ${quantity} katori of ${name} is. If you do not know, say so and I will estimate.`,
  })

  if (req.grams !== undefined || req.ml !== undefined) {
    // Katoris differ a lot between homes, so an assistant's guess does not replace asking the person once.
    if (u === 'katori' && estimated && !req.katori_unknown && !(await known()) && !(await katoriMl())) return askKatori()
    return done({ grams: req.grams, ml: req.ml })
  }

  if (u in WEIGHT_G) return done({ grams: quantity * WEIGHT_G[u] })
  if (u in ML) return done({ ml: quantity * ML[u] })

  const own = await known()
  if (own) return done(own)

  if (u === 'katori') {
    const katori = await katoriMl()
    if (!katori) return askKatori()
    return done({ ml: quantity * katori })
  }
  if (u in HOUSEHOLD_ML) return done({ ml: quantity * HOUSEHOLD_ML[u] })
  return askWeight()

  /** A portion with a weight or a volume still has to meet the basis; this food's own density bridges the two. */
  async function finish(r: Resolved): Promise<Resolved> {
    if ('ask' in r || ratio(r.portion, basis) !== null) return r
    const density = await gramsPerMl(db, name, food)
    const p = r.portion
    if (p.ml && !p.grams && basis.grams && density) return { ...r, portion: { ...p, grams: p.ml * density } }
    if (p.grams && !p.ml && basis.ml && density) return { ...r, portion: { ...p, ml: p.grams / density } }
    if (p.ml && !p.grams) return askWeight()
    if (p.grams && !p.ml) return { ask: `How many ml is ${quantity} ${unit} of ${name}? If you are not sure, an estimate is fine; say that it is an estimate.` }
    return askWeight()
  }
}

/** Grams per ml from a basis, serving or confirmed measure of this very food that states both, or null. */
async function gramsPerMl(db: Queryable, name: string, food: PortionBasis): Promise<number | null> {
  const { rows } = await db.query('select grams, ml from food_measures where food = $1 and ml is not null', [canonical(name)])
  const both = [food.facts.basis, ...food.servings, ...rows].find((a) => a.grams && a.ml)
  return both ? both.grams / both.ml : null
}

const PIECE = new Set(['piece', 'pc', 'pcs', 'no', 'nos', 'whole', 'unit'])

/**
 * The unit a source lists and the one the person used are the same measure: '2 roti' and '2 pieces' of roti are both
 * counted by a serving called 'chapati'. A piece only stands for a serving named after the food itself, never a bowl.
 */
function sameUnit(listed: string, used: string, food: string): boolean {
  if (unitKey(listed) === used || canonical(unitKey(listed)) === canonical(used)) return true
  return PIECE.has(used) && ` ${canonical(food)} `.includes(` ${canonical(unitKey(listed))} `)
}

function scaled(a: Amount, same: (unit: string) => boolean, quantity: number): { grams?: number; ml?: number } | null {
  if (!same(a.unit)) return null
  const f = quantity / a.quantity
  return { ...(a.grams ? { grams: a.grams * f } : {}), ...(a.ml ? { ml: a.ml * f } : {}) }
}

async function measure(db: Queryable, name: string, u: string, quantity: number) {
  const { rows } = await db.query('select grams, ml from food_measures where food = $1 and unit = $2', [canonical(name), u])
  return rows[0] ? { grams: rows[0].grams * quantity, ...(rows[0].ml != null ? { ml: rows[0].ml * quantity } : {}) } : null
}
