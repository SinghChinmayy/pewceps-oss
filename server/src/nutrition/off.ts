import { getJson, HttpError } from '../http.js'
import type { CatalogRow } from './catalog.js'
import { Facts, toCanonical, type NutrientKey, type Stated } from './nutrients.js'

const base = () => process.env.OFF_BASE_URL || 'https://world.openfoodfacts.org'
// Open Food Facts asks every client to say who it is.
const HEADERS = { 'User-Agent': 'Pewceps/0.3 (self-hosted server)' }
const FIELDS = 'code,product_name,generic_name,brands,nutriments,serving_size,serving_quantity,product_quantity_unit'

/** `<name>_100g` keys, which Open Food Facts always gives in grams (energy: kcal and kJ keys). */
export const KEYS: Partial<Record<NutrientKey, string>> = {
  protein_g: 'proteins',
  carbs_g: 'carbohydrates',
  fat_g: 'fat',
  fiber_g: 'fiber',
  sugar_g: 'sugars',
  added_sugar_g: 'added-sugars',
  saturated_fat_g: 'saturated-fat',
  trans_fat_g: 'trans-fat',
  monounsaturated_fat_g: 'monounsaturated-fat',
  polyunsaturated_fat_g: 'polyunsaturated-fat',
  omega3_g: 'omega-3-fat',
  cholesterol_mg: 'cholesterol',
  sodium_mg: 'sodium',
  potassium_mg: 'potassium',
  calcium_mg: 'calcium',
  iron_mg: 'iron',
  magnesium_mg: 'magnesium',
  phosphorus_mg: 'phosphorus',
  zinc_mg: 'zinc',
  copper_mg: 'copper',
  manganese_mg: 'manganese',
  selenium_ug: 'selenium',
  iodine_ug: 'iodine',
  chromium_ug: 'chromium',
  molybdenum_ug: 'molybdenum',
  chloride_mg: 'chloride',
  vitamin_a_ug: 'vitamin-a',
  vitamin_c_mg: 'vitamin-c',
  vitamin_d_ug: 'vitamin-d',
  vitamin_e_mg: 'vitamin-e',
  vitamin_k_ug: 'vitamin-k',
  thiamin_mg: 'vitamin-b1',
  riboflavin_mg: 'vitamin-b2',
  niacin_mg: 'vitamin-pp',
  pantothenic_acid_mg: 'pantothenic-acid',
  vitamin_b6_mg: 'vitamin-b6',
  biotin_ug: 'biotin',
  folate_ug: 'vitamin-b9',
  vitamin_b12_ug: 'vitamin-b12',
  caffeine_mg: 'caffeine',
  // alcohol_100g is % vol, not grams, so it is left out.
}

const number = (v: unknown) => (v === '' || v === null || v === undefined ? NaN : Number(v))

export function mapNutriments(n: any): Stated[] {
  const stated: Stated[] = []
  const take = (nutrient: NutrientKey, value: number, unit: Stated['unit']) => {
    if (!Number.isFinite(value) || value < 0) return false
    const s: Stated = { nutrient, value, unit }
    try {
      toCanonical(s)
    } catch {
      return false
    }
    stated.push(s)
    return true
  }
  if (n && typeof n === 'object') {
    // Only the as-sold per-100 keys: `*_prepared_*` is for the made-up dish and nutriments_estimated is a guess.
    if (!take('energy_kcal', number(n['energy-kcal_100g']), 'kcal')) take('energy_kcal', number(n['energy-kj_100g']), 'kJ')
    for (const [nutrient, key] of Object.entries(KEYS) as [NutrientKey, string][]) take(nutrient, number(n[`${key}_100g`]), 'g')
  }
  return stated
}

/** Per 100 ml for drinks, else per 100 g. */
const isLiquid = (p: any) => /\d\s*(?:ml|l)\b/i.test(String(p.serving_size ?? '')) || /^(?:ml|l)$/i.test(String(p.product_quantity_unit ?? '').trim())

function toRow(p: any): CatalogRow | null {
  const code = String(p?.code ?? '')
  const name = String(p?.product_name || p?.generic_name || '').trim()
  const stated = mapNutriments(p?.nutriments)
  if (!code || !name || stated.length === 0) return null
  const liquid = isLiquid(p)
  const brand = String(p.brands ?? '').split(',')[0]?.trim() || undefined
  const serving = Number(p.serving_quantity)
  return {
    dataset: 'off',
    record_id: code,
    name,
    aliases: [],
    facts: Facts.parse({
      basis: liquid ? { quantity: 100, unit: 'ml', ml: 100 } : { quantity: 100, unit: 'g', grams: 100 },
      stated,
    }),
    source: {
      kind: 'database',
      dataset: 'off',
      record_id: code,
      record_name: name,
      brand,
      barcode: /^\d{8,14}$/.test(code) ? code : undefined,
      url: `https://world.openfoodfacts.org/product/${code}`,
      retrieved_at: new Date().toISOString(),
    },
    servings:
      serving > 0 && Number.isFinite(serving)
        ? [liquid ? { quantity: 1, unit: 'serving', ml: serving } : { quantity: 1, unit: 'serving', grams: serving }]
        : [],
  }
}

export const validBarcode = (code: string) => /^\d{8,14}$/.test(code)

/** The product with this barcode, or null when Open Food Facts does not know it (which is not a failure). */
export async function productByBarcode(barcode: string): Promise<CatalogRow | null> {
  if (!validBarcode(barcode)) throw new Error('A barcode is 8 to 14 digits')
  const url = new URL(`${base()}/api/v2/product/${barcode}.json`)
  url.searchParams.set('fields', FIELDS)
  let body: any
  try {
    body = await getJson('Open Food Facts', url, HEADERS, { timeoutMs: 10_000, retries: 1 })
  } catch (e) {
    if (e instanceof HttpError && e.status === 404) return null
    throw e
  }
  return body?.status === 0 || !body?.product ? null : toRow({ ...body.product, code: body.product.code ?? barcode })
}

export async function searchOff(terms: string): Promise<CatalogRow[]> {
  const url = new URL(base() + '/cgi/search.pl')
  url.searchParams.set('search_terms', terms)
  url.searchParams.set('json', '1')
  url.searchParams.set('page_size', '10')
  url.searchParams.set('fields', FIELDS)
  const body = await getJson('Open Food Facts', url, HEADERS, { timeoutMs: 10_000, retries: 1 })
  if (!Array.isArray(body?.products)) throw new Error('Open Food Facts returned an unexpected response')
  return body.products.map(toRow).filter((r: CatalogRow | null): r is CatalogRow => r !== null)
}
