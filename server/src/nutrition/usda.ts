import { getJson } from '../http.js'
import type { CatalogRow } from './catalog.js'
import { Amount, Facts, toCanonical, type NutrientKey, type Stated } from './nutrients.js'
import { english } from './names.js'

const base = () => process.env.USDA_BASE_URL || 'https://api.nal.usda.gov'

/** FoodData Central nutrient ids; the first one with a usable value wins. */
const IDS: Partial<Record<NutrientKey, number[]>> = {
  energy_kcal: [1008, 2048, 2047],
  protein_g: [1003],
  fat_g: [1004],
  carbs_g: [1005],
  fiber_g: [1079],
  sugar_g: [2000, 1063],
  added_sugar_g: [1235],
  saturated_fat_g: [1258],
  trans_fat_g: [1257],
  monounsaturated_fat_g: [1292],
  polyunsaturated_fat_g: [1293],
  cholesterol_mg: [1253],
  sodium_mg: [1093],
  potassium_mg: [1092],
  calcium_mg: [1087],
  iron_mg: [1089],
  magnesium_mg: [1090],
  phosphorus_mg: [1091],
  zinc_mg: [1095],
  copper_mg: [1098],
  manganese_mg: [1101],
  selenium_ug: [1103],
  iodine_ug: [1100],
  vitamin_a_ug: [1106],
  vitamin_c_mg: [1162],
  vitamin_d_ug: [1114],
  vitamin_e_mg: [1109],
  vitamin_k_ug: [1185],
  thiamin_mg: [1165],
  riboflavin_mg: [1166],
  niacin_mg: [1167],
  pantothenic_acid_mg: [1170],
  vitamin_b6_mg: [1175],
  biotin_ug: [1176],
  folate_ug: [1177],
  vitamin_b12_ug: [1178],
  choline_mg: [1180],
  caffeine_mg: [1057],
  alcohol_g: [1018],
}

const UNITS: Record<string, Stated['unit']> = { G: 'g', MG: 'mg', UG: 'ug', MCG: 'ug', 'µG': 'ug', KCAL: 'kcal', KJ: 'kJ', IU: 'IU' }

/** Per 100 g, in the units USDA states. A value whose unit cannot become the nutrient's own unit is left out. */
export function mapNutrients(list: any[]): Stated[] {
  const byId = new Map<number, any>()
  for (const n of Array.isArray(list) ? list : []) byId.set(Number(n?.nutrientId ?? n?.nutrient?.id), n)
  const stated: Stated[] = []
  for (const [nutrient, ids] of Object.entries(IDS) as [NutrientKey, number[]][]) {
    for (const id of ids) {
      const n = byId.get(id)
      const value = n?.value ?? n?.amount
      const unit = UNITS[String(n?.unitName ?? n?.nutrient?.unitName ?? '').toUpperCase()]
      if (typeof value !== 'number' || !Number.isFinite(value) || value < 0 || !unit) continue
      const s: Stated = { nutrient, value, unit }
      try {
        toCanonical(s)
      } catch {
        continue
      }
      stated.push(s)
      break
    }
  }
  return stated
}

function servingsOf(food: any): Amount[] {
  const out: Amount[] = []
  const add = (quantity: unknown, unit: unknown, grams: unknown) => {
    const a = Amount.safeParse({ quantity, unit: typeof unit === 'string' ? unit.trim() : unit, grams })
    if (a.success) out.push(a.data)
  }
  for (const m of food.foodMeasures ?? []) {
    // "1 cup, chopped": the number first, the rest is the unit.
    const hit = /^(\d+(?:\.\d+)?)\s+(.+)$/.exec(String(m?.disseminationText ?? ''))
    if (hit) add(Number(hit[1]), hit[2], m.gramWeight)
  }
  for (const p of food.foodPortions ?? []) {
    const unit = p?.modifier || p?.measureUnit?.name
    if (unit && unit !== 'undetermined') add(p.amount ?? 1, unit, p.gramWeight)
  }
  return out
}

/** Foundation, SR Legacy and Survey (FNDDS) foods matching the phrase. The key goes in a header, never the URL. */
export async function searchUsda(apiKey: string, phrase: string): Promise<CatalogRow[]> {
  const body = await getJson('USDA FoodData Central', new URL(base() + '/fdc/v1/foods/search'), { 'X-Api-Key': apiKey }, {
    body: { query: phrase, dataType: ['Foundation', 'SR Legacy', 'Survey (FNDDS)'], pageSize: 15 },
    timeoutMs: 10_000,
    retries: 1,
  })
  if (!Array.isArray(body?.foods)) throw new Error('USDA FoodData Central returned an unexpected response')
  const retrieved_at = new Date().toISOString()
  const rows: CatalogRow[] = []
  for (const f of body.foods) {
    const stated = mapNutrients(f.foodNutrients)
    if (!f.fdcId || !f.description || stated.length === 0) continue
    rows.push({
      dataset: 'usda',
      record_id: String(f.fdcId),
      name: String(f.description),
      aliases: [],
      facts: Facts.parse({ basis: { quantity: 100, unit: 'g', grams: 100 }, stated }),
      source: {
        kind: 'database',
        dataset: 'usda',
        record_id: String(f.fdcId),
        record_name: String(f.description),
        version: f.dataType ? String(f.dataType) : undefined,
        url: `https://fdc.nal.usda.gov/food-details/${f.fdcId}/nutrients`,
        retrieved_at,
      },
      servings: servingsOf(f),
    })
  }
  return rows
}

/** The phrase USDA is searched with: the English name, plus the state so raw and cooked rank apart. */
export const usdaPhrase = (name: string, state?: 'raw' | 'cooked') => [english(name), state].filter(Boolean).join(' ')
