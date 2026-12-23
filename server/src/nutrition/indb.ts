// The Indian Nutrient Databank (INDB), 1,014 Indian foods per 100 g, built on IFCT 2017.
// Cite: the INDB paper, Current Developments in Nutrition 2024, doi 10.1016/j.cdnut.2024.103790. The workbook is bundled in this private repo (server/data). Written
// permission from its authors is being obtained and must be in hand before the repo, an image or the
// app is published.
//
// There is no direct IFCT adapter: the IFCT 2017 book needs written permission from NIN, so raw Indian
// ingredients go to USDA for now.
import { unzipSync, strFromU8 } from 'fflate'
import { readFileSync } from 'node:fs'
import { transaction, type Db } from '../db.js'
import { upsertRows, type CatalogRow } from './catalog.js'
import { Amount, Facts, type NutrientKey, type Stated } from './nutrients.js'

export const INDB_VERSION = 'INDB 2024.11'
const FILE = new URL('../../data/INDB_2024.11.xlsx', import.meta.url)

/** Columns are per 100 g. `zero` says a 0 cannot be told from blank, so it counts as unknown. */
const COLUMNS: { header: string; nutrient: NutrientKey; unit: Stated['unit']; zero: 'unknown' | 'value' }[] = [
  { header: 'energy_kcal', nutrient: 'energy_kcal', unit: 'kcal', zero: 'value' },
  { header: 'carb_g', nutrient: 'carbs_g', unit: 'g', zero: 'value' },
  { header: 'protein_g', nutrient: 'protein_g', unit: 'g', zero: 'value' },
  { header: 'fat_g', nutrient: 'fat_g', unit: 'g', zero: 'value' },
  { header: 'freesugar_g', nutrient: 'sugar_g', unit: 'g', zero: 'value' },
  { header: 'fibre_g', nutrient: 'fiber_g', unit: 'g', zero: 'value' },
  { header: 'sfa_mg', nutrient: 'saturated_fat_g', unit: 'mg', zero: 'value' },
  { header: 'mufa_mg', nutrient: 'monounsaturated_fat_g', unit: 'mg', zero: 'value' },
  { header: 'pufa_mg', nutrient: 'polyunsaturated_fat_g', unit: 'mg', zero: 'value' },
  { header: 'cholesterol_mg', nutrient: 'cholesterol_mg', unit: 'mg', zero: 'value' },
  { header: 'calcium_mg', nutrient: 'calcium_mg', unit: 'mg', zero: 'unknown' },
  { header: 'phosphorus_mg', nutrient: 'phosphorus_mg', unit: 'mg', zero: 'unknown' },
  { header: 'magnesium_mg', nutrient: 'magnesium_mg', unit: 'mg', zero: 'unknown' },
  { header: 'sodium_mg', nutrient: 'sodium_mg', unit: 'mg', zero: 'unknown' },
  { header: 'potassium_mg', nutrient: 'potassium_mg', unit: 'mg', zero: 'unknown' },
  { header: 'iron_mg', nutrient: 'iron_mg', unit: 'mg', zero: 'unknown' },
  { header: 'copper_mg', nutrient: 'copper_mg', unit: 'mg', zero: 'unknown' },
  { header: 'selenium_ug', nutrient: 'selenium_ug', unit: 'ug', zero: 'unknown' },
  { header: 'manganese_mg', nutrient: 'manganese_mg', unit: 'mg', zero: 'unknown' },
  { header: 'zinc_mg', nutrient: 'zinc_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vita_ug', nutrient: 'vitamin_a_ug', unit: 'ug', zero: 'unknown' },
  { header: 'vite_mg', nutrient: 'vitamin_e_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vitk1_ug', nutrient: 'vitamin_k_ug', unit: 'ug', zero: 'unknown' },
  { header: 'vitb1_mg', nutrient: 'thiamin_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vitb2_mg', nutrient: 'riboflavin_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vitb3_mg', nutrient: 'niacin_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vitb5_mg', nutrient: 'pantothenic_acid_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vitb6_mg', nutrient: 'vitamin_b6_mg', unit: 'mg', zero: 'unknown' },
  { header: 'vitb7_ug', nutrient: 'biotin_ug', unit: 'ug', zero: 'unknown' },
  { header: 'vitb9_ug', nutrient: 'folate_ug', unit: 'ug', zero: 'unknown' },
  { header: 'vitc_mg', nutrient: 'vitamin_c_mg', unit: 'mg', zero: 'unknown' },
  // chromium and molybdenum are skipped: the sheet's units for them are implausible.
]

const ENTITIES: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }
const unescapeXml = (s: string) =>
  s.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (m, e: string) =>
    e[0] === '#' ? String.fromCodePoint(e[1]!.toLowerCase() === 'x' ? parseInt(e.slice(2), 16) : Number(e.slice(1))) : (ENTITIES[e] ?? m),
  )
const textOf = (xml: string) => unescapeXml([...xml.matchAll(/<t\b[^>]*>([\s\S]*?)<\/t>/g)].map((m) => m[1]).join(''))

type Cell = string | number
/** Rows of cells by column letter. Blank cells are simply absent, so nothing shifts. */
function readSheet(xlsx: Uint8Array): Map<string, Cell>[] {
  const wanted = new Set(['xl/worksheets/sheet1.xml', 'xl/sharedStrings.xml'])
  const files = unzipSync(xlsx, { filter: (f) => wanted.has(f.name) })
  const sheet = files['xl/worksheets/sheet1.xml']
  if (!sheet) throw new Error('Not an INDB workbook: no sheet1')
  const strings = files['xl/sharedStrings.xml']
    ? [...strFromU8(files['xl/sharedStrings.xml']).matchAll(/<si\b[^>]*>([\s\S]*?)<\/si>/g)].map((m) => textOf(m[1]!))
    : []
  const rows: Map<string, Cell>[] = []
  for (const row of strFromU8(sheet).matchAll(/<row\b[^>]*>([\s\S]*?)<\/row>/g)) {
    const cells = new Map<string, Cell>()
    for (const c of row[1]!.matchAll(/<c\b([^>]*?)(?:\/>|>([\s\S]*?)<\/c>)/g)) {
      const ref = /\br="([A-Z]+)\d+"/.exec(c[1]!)?.[1]
      const type = /\bt="(\w+)"/.exec(c[1]!)?.[1]
      const inner = c[2] ?? ''
      const v = /<v>([\s\S]*?)<\/v>/.exec(inner)?.[1]
      if (!ref) continue
      if (type === 's' && v !== undefined) cells.set(ref, strings[Number(v)] ?? '')
      else if (type === 'inlineStr') cells.set(ref, textOf(inner))
      else if (type === 'str' && v !== undefined) cells.set(ref, unescapeXml(v))
      else if (v !== undefined && v !== '' && (type === undefined || type === 'n')) cells.set(ref, Number(v))
    }
    rows.push(cells)
  }
  return rows
}

function nutrients(get: (header: string) => number | undefined): Stated[] {
  const stated: Stated[] = []
  const add = (nutrient: NutrientKey, unit: Stated['unit'], value: number | undefined, zero: 'unknown' | 'value') => {
    if (value === undefined || !Number.isFinite(value) || value < 0 || (zero === 'unknown' && value === 0)) return
    stated.push({ nutrient, value, unit })
  }
  for (const c of COLUMNS) add(c.nutrient, c.unit, get(c.header), c.zero)
  // D2 and D3 are two forms of one vitamin: the total is known only when both are given.
  const d2 = get('vitd2_ug')
  const d3 = get('vitd3_ug')
  if (d2 !== undefined && d3 !== undefined) add('vitamin_d_ug', 'ug', d2 + d3, 'unknown')
  return stated
}

/** Each row of the INDB workbook as a catalog row. Rows with no usable number are skipped. */
export function parseIndb(xlsx: Uint8Array): CatalogRow[] {
  const [head, ...data] = readSheet(xlsx)
  const columns = new Map<string, string>()
  for (const [col, v] of head ?? []) if (typeof v === 'string') columns.set(v.trim().toLowerCase(), col)
  if (!columns.has('food_code') || !columns.has('food_name')) throw new Error('Not an INDB workbook: food_code and food_name columns are missing')
  const rows: CatalogRow[] = []
  for (const cells of data) {
    const num = (h: string) => {
      const v = cells.get(columns.get(h) ?? '')
      return typeof v === 'number' ? v : undefined
    }
    const str = (h: string) => {
      const v = cells.get(columns.get(h) ?? '')
      return typeof v === 'string' ? v.trim() : ''
    }
    const code = str('food_code')
    const name = str('food_name')
    const stated = nutrients(num)
    if (!code || !name || stated.length === 0) continue
    // "Hot tea (Garam Chai)" is also found as "garam chai".
    const aliases = [...name.matchAll(/\(([^)]+)\)/g)].map((m) => m[1]!.trim()).filter(Boolean)
    const servings: Amount[] = []
    const unit = str('servings_unit')
    const energy = num('energy_kcal')
    const serving = num('unit_serving_energy_kcal')
    if (unit && energy && serving && energy > 0 && serving > 0) {
      const a = Amount.safeParse({ quantity: 1, unit, grams: Math.round((100 * serving) / energy * 10) / 10 })
      if (a.success) servings.push(a.data)
    }
    rows.push({
      dataset: 'indb',
      record_id: code,
      name,
      aliases,
      facts: Facts.parse({ basis: { quantity: 100, unit: 'g', grams: 100 }, stated }),
      source: { kind: 'database', dataset: 'indb', record_id: code, record_name: name, version: INDB_VERSION },
      servings,
    })
  }
  return rows
}

/** Puts the bundled workbook into catalog_foods once per version. Returns how many rows it loaded (0 when it was already there). */
export async function loadIndb(db: Db, file: URL = FILE): Promise<number> {
  const have = await db.query("select 1 from catalog_foods where dataset = 'indb' and source->>'version' = $1 limit 1", [INDB_VERSION])
  if (have.rowCount) return 0
  const rows = parseIndb(readFileSync(file))
  await transaction(db, async (c) => {
    await upsertRows(c, rows)
    await c.query("delete from catalog_foods where dataset = 'indb' and not (record_id = any($1))", [rows.map((r) => r.record_id)])
  })
  return rows.length
}
