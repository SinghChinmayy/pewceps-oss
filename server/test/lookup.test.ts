import assert from 'node:assert/strict'
import { createServer, type IncomingHttpHeaders } from 'node:http'
import type { AddressInfo } from 'node:net'
import { readFileSync, writeFileSync, mkdtempSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { strToU8, zipSync } from 'fflate'
import { after, before, beforeEach, describe, test } from 'node:test'
import { upsertRows } from '../src/nutrition/catalog.js'
import { INDB_VERSION, loadIndb, parseIndb } from '../src/nutrition/indb.js'
import { findFood, rememberChoice, byRef, differ, type Query } from '../src/nutrition/lookup.js'
import { canonical, english, normalize } from '../src/nutrition/names.js'
import { mapNutriments } from '../src/nutrition/off.js'
import { saveFood } from '../src/nutrition/store.js'
import { mapNutrients } from '../src/nutrition/usda.js'
import { harness } from './helpers.js'

// ---- a tiny made-up INDB workbook (the real one is only read in the bundled-file test) ----

const colName = (i: number) => String.fromCharCode(65 + i)
const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;')

function workbook(header: string[], rows: Record<string, string | number | undefined>[]): Uint8Array {
  const strings: string[] = []
  const sst = (s: string) => {
    if (!strings.includes(s)) strings.push(s)
    return strings.indexOf(s)
  }
  const cell = (ref: string, v: string | number | undefined) =>
    v === undefined ? `<c r="${ref}" s="1"/>` : typeof v === 'string' ? `<c r="${ref}" t="s"><v>${sst(v)}</v></c>` : `<c r="${ref}"><v>${v}</v></c>`
  const sheetRows = [Object.fromEntries(header.map((h) => [h, h])), ...rows].map(
    (r, i) => `<row r="${i + 1}">${header.map((h, c) => cell(`${colName(c)}${i + 1}`, r[h])).join('')}</row>`,
  )
  const sheet = `<worksheet><sheetData>${sheetRows.join('')}</sheetData></worksheet>`
  const sharedStrings = `<sst>${strings.map((s) => `<si><t>${esc(s)}</t></si>`).join('')}</sst>`
  return zipSync({ 'xl/worksheets/sheet1.xml': strToU8(sheet), 'xl/sharedStrings.xml': strToU8(sharedStrings) })
}

const HEADER = ['food_code', 'food_name', 'primarysource', 'energy_kcal', 'carb_g', 'protein_g', 'fat_g', 'calcium_mg', 'vitd2_ug', 'vitd3_ug', 'vitc_mg', 'servings_unit', 'unit_serving_energy_kcal']
const ROWS = [
  // carb_g is blank in the middle of the row: protein must still be 5. Zero calcium is unknown, zero fat is stated.
  { food_code: 'X001', food_name: 'Test Dal (Test Tadka)', primarysource: 'made up', energy_kcal: 100, carb_g: undefined, protein_g: 5, fat_g: 0, calcium_mg: 0, vitd2_ug: 1, vitd3_ug: undefined, vitc_mg: 10, servings_unit: 'bowl', unit_serving_energy_kcal: 150 },
  { food_code: 'X002', food_name: 'Test Roti (Test Chapati)', primarysource: 'made up', energy_kcal: 250, carb_g: 50, protein_g: 9, fat_g: 3, calcium_mg: 20, vitd2_ug: 0.5, vitd3_ug: 0.25, vitc_mg: 0, servings_unit: undefined, unit_serving_energy_kcal: undefined },
  { food_code: 'X003', food_name: 'Test Dal & Rice', primarysource: 'made up', energy_kcal: 120, carb_g: 20, protein_g: 4, fat_g: 2, calcium_mg: undefined, vitd2_ug: undefined, vitd3_ug: undefined, vitc_mg: undefined, servings_unit: undefined, unit_serving_energy_kcal: undefined },
]

const tmp = mkdtempSync(join(tmpdir(), 'pewceps-indb-'))
const writeWorkbook = (name: string, rows = ROWS) => {
  const file = join(tmp, name)
  writeFileSync(file, workbook(HEADER, rows))
  return pathToFileURL(file)
}

// ---- mock USDA and Open Food Facts ----

type Reply = { status: number; body: unknown }
const mock = {
  usda: (_body: any): Reply => ({ status: 200, body: { foods: [] } }),
  offProduct: (_code: string): Reply => ({ status: 404, body: { status: 0 } }),
  offSearch: (_terms: string): Reply => ({ status: 200, body: { products: [] } }),
  calls: [] as { method: string; url: string; headers: IncomingHttpHeaders; body?: any }[],
}
const server = createServer(async (req, res) => {
  let raw = ''
  for await (const chunk of req) raw += chunk
  const url = new URL(req.url!, 'http://x')
  mock.calls.push({ method: req.method!, url: req.url!, headers: req.headers, body: raw ? JSON.parse(raw) : undefined })
  let reply: Reply = { status: 404, body: {} }
  if (url.pathname === '/fdc/v1/foods/search') reply = mock.usda(JSON.parse(raw))
  else if (url.pathname.startsWith('/api/v2/product/')) reply = mock.offProduct(url.pathname.split('/').pop()!.replace('.json', ''))
  else if (url.pathname === '/cgi/search.pl') reply = mock.offSearch(url.searchParams.get('search_terms')!)
  res.writeHead(reply.status, { 'content-type': 'application/json' })
  res.end(JSON.stringify(reply.body))
})

const UNITS: Record<number, string> = { 1008: 'KCAL', 2048: 'KCAL', 1003: 'G', 1004: 'G', 1005: 'G', 1079: 'G', 1063: 'G', 1093: 'MG', 1106: 'UG', 1162: 'MG' }
const usdaFood = (fdcId: number, description: string, nutrients: Record<number, number>, extra: object = {}) => ({
  fdcId,
  description,
  dataType: 'SR Legacy',
  foodNutrients: Object.entries(nutrients).map(([id, value]) => ({ nutrientId: Number(id), unitName: UNITS[Number(id)] ?? 'G', value })),
  ...extra,
})
const usdaCalls = () => mock.calls.filter((c) => c.url.startsWith('/fdc/'))

const dish = (name: string, over: Partial<Query> = {}): Query => ({ name, food_type: 'indian_dish', ...over })
const ingredient = (name: string, over: Partial<Query> = {}): Query => ({ name, food_type: 'indian_ingredient', ...over })

describe('food names', () => {
  test('spellings, English and Devanagari share one canonical name', () => {
    for (const n of ['arhar dal', 'Toor Dal', 'tur', 'pigeon peas', 'तूर', 'अरहर', 'अरहर दाल']) assert.equal(canonical(n), 'toor dal', n)
    for (const n of ['chapati', 'Phulka', 'ROTI', 'रोटी']) assert.equal(canonical(n), 'roti', n)
    assert.equal(canonical('मूंगफली'), canonical('groundnut'))
  })

  test('patta gobi is the cabbage, a lone gobi is the cauliflower, a lone dal is nothing', () => {
    assert.equal(canonical('Patta Gobi'), 'patta gobi')
    assert.equal(canonical('पत्ता गोभी'), 'patta gobi')
    assert.equal(canonical('gobi'), 'gobi')
    assert.equal(canonical('phool gobi aloo'), 'gobi aloo')
    assert.equal(canonical('dal'), 'dal')
    assert.equal(canonical('yellow dal fry'), 'yellow dal fry')
  })

  test('roti is not atta, and a replacement is not matched again', () => {
    assert.notEqual(canonical('roti'), canonical('atta'))
    assert.equal(canonical(canonical('arhar dal')), 'toor dal')
  })

  test('normalize drops Latin accents and nuktas but keeps vowel signs', () => {
    assert.equal(normalize('  Café-Au_Lait!! '), 'cafe au lait')
    assert.equal(normalize('तूर'), 'तूर')
    assert.notEqual(normalize('तूर'), normalize('तर'))
    assert.equal(normalize('ज़ीरा'), normalize('जीरा'))
    assert.equal(normalize('Ｒｉｃｅ'), 'rice')
  })

  test('english gives the USDA phrase and keeps unknown words', () => {
    assert.equal(english('arhar dal'), 'pigeon peas')
    assert.equal(english('Aloo Gobi'), 'potatoes cauliflower')
    assert.equal(english('patta gobi'), 'cabbage')
  })
})

describe('food mappings', () => {
  test('USDA: fallbacks, blank stays absent, unconvertible unit skipped', () => {
    const stated = mapNutrients([
      { nutrientId: 2048, unitName: 'KCAL', value: 120 },
      { nutrientId: 1003, unitName: 'G', value: 0 },
      { nutrientId: 1063, unitName: 'G', value: 3 },
      { nutrientId: 1106, unitName: 'IU', value: 500 },
      { nutrientId: 1093, unitName: 'MG', value: null },
      { nutrientId: 1162, unitName: 'MG' },
    ])
    assert.deepEqual(stated, [
      { nutrient: 'energy_kcal', value: 120, unit: 'kcal' },
      { nutrient: 'protein_g', value: 0, unit: 'g' },
      { nutrient: 'sugar_g', value: 3, unit: 'g' },
    ])
  })

  test('Open Food Facts: only as-sold _100g keys, in grams, kJ as a fallback', () => {
    const stated = mapNutriments({
      'energy-kj_100g': 418.4,
      proteins_100g: 5,
      proteins_prepared_100g: 99,
      fiber_100g: '',
      sugars_100g: 0,
      sodium_100g: 0.2,
      'vitamin-c_100g': 0.00005,
      nutriments_estimated: { proteins_100g: 77 },
    })
    const by = Object.fromEntries(stated.map((s) => [s.nutrient, s]))
    assert.deepEqual(by.energy_kcal, { nutrient: 'energy_kcal', value: 418.4, unit: 'kJ' })
    assert.equal(by.protein_g!.value, 5)
    assert.equal(by.sugar_g!.value, 0)
    assert.equal('fiber_g' in by, false)
    assert.equal(by.sodium_mg!.unit, 'g')
  })

  test('INDB: a blank cell does not shift columns; zero minerals are unknown; vitamin D needs both forms', () => {
    const [dal, roti, rice] = parseIndb(workbook(HEADER, ROWS))
    const stated = (r: typeof dal) => Object.fromEntries(r!.facts.stated.map((s) => [s.nutrient, s.value]))
    assert.deepEqual(stated(dal), { energy_kcal: 100, protein_g: 5, fat_g: 0, vitamin_c_mg: 10 })
    assert.deepEqual(dal!.aliases, ['Test Tadka'])
    assert.deepEqual(dal!.servings, [{ quantity: 1, unit: 'bowl', grams: 150 }])
    assert.equal(stated(roti).vitamin_d_ug, 0.75)
    assert.equal(stated(roti).calcium_mg, 20)
    assert.equal('vitamin_c_mg' in stated(roti), false)
    assert.equal(rice!.name, 'Test Dal & Rice')
    assert.deepEqual(rice!.servings, [])
    assert.equal(dal!.source.version, INDB_VERSION)
  })

  test('differ: energy by 15% and 25 kcal, macros by 5 g, a missing energy counts', () => {
    const p = (n: object, unit: 'g' | 'ml' = 'g') => ({ unit, nutrients: n })
    assert.equal(differ(p({ energy_kcal: 100, protein_g: 5 }), p({ energy_kcal: 110, protein_g: 8 })), false)
    assert.equal(differ(p({ energy_kcal: 100 }), p({ energy_kcal: 130 })), true)
    assert.equal(differ(p({ energy_kcal: 10 }), p({ energy_kcal: 20 })), false)
    assert.equal(differ(p({ energy_kcal: 100, fat_g: 1 }), p({ energy_kcal: 100, fat_g: 7 })), true)
    assert.equal(differ(p({ energy_kcal: 100 }), p({ protein_g: 1 })), true)
    assert.equal(differ(p({ protein_g: 1 }), p({ protein_g: 2 })), false)
    assert.equal(differ(p({ energy_kcal: 100 }, 'ml'), p({ energy_kcal: 100 })), true)
  })
})

describe('food lookup', () => {
  let h: Awaited<ReturnType<typeof harness>>
  before(async () => {
    h = await harness()
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve))
    const base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`
    process.env.USDA_BASE_URL = base
    process.env.OFF_BASE_URL = base
  })
  after(async () => {
    server.close()
    server.closeAllConnections()
    await h.close()
  })
  beforeEach(async () => {
    await h.db.query('truncate catalog_foods, food_choices, foods cascade')
    await h.db.query("delete from settings where key = 'usda'")
    mock.calls.length = 0
    mock.usda = () => ({ status: 200, body: { foods: [] } })
    mock.offProduct = () => ({ status: 404, body: { status: 0 } })
    mock.offSearch = () => ({ status: 200, body: { products: [] } })
  })

  const roti = (name = 'Roti') => ({
    kind: 'personal' as const,
    name,
    facts: { basis: { quantity: 1, unit: 'roti', grams: 40 }, stated: [{ nutrient: 'energy_kcal' as const, value: 110, unit: 'kcal' as const }] },
    source: { kind: 'personal' as const },
  })

  test('indian_ingredient goes to USDA with the English phrase, and the rows are cached', async () => {
    mock.usda = () => ({
      status: 200,
      body: { foods: [usdaFood(1, 'Pigeon peas (red gram), mature seeds, raw', { 1008: 343, 1003: 21.7, 1004: 1.5, 1005: 62.8 }, { foodMeasures: [{ disseminationText: '1 cup', gramWeight: 205 }] })] },
    })
    const r = await findFood(h.db, ingredient('Arhar Dal', { state: 'raw' }))
    assert.equal(r.status, 'match')
    assert.equal(r.match!.name, 'Pigeon peas (red gram), mature seeds, raw')
    assert.equal(r.match!.per100!.nutrients.energy_kcal, 343)
    assert.equal('fiber_g' in r.match!.per100!.nutrients, false)
    assert.deepEqual(r.match!.servings, [{ quantity: 1, unit: 'cup', grams: 205 }])
    assert.deepEqual(r.match!.source.dataset, 'usda')
    const call = usdaCalls()[0]!
    assert.equal(call.body.query, 'pigeon peas raw')
    assert.deepEqual(call.body.dataType, ['Foundation', 'SR Legacy', 'Survey (FNDDS)'])
    assert.equal(call.body.pageSize, 15)
    assert.equal((await h.db.query("select count(*)::int as n from catalog_foods where dataset = 'usda'")).rows[0].n, 1)
    assert.equal((await byRef(h.db, r.match!.ref))!.name, r.match!.name)
  })

  test('other goes to USDA too; packaged goes to Open Food Facts and never falls back', async () => {
    mock.usda = () => ({ status: 200, body: { foods: [usdaFood(2, 'Bread, whole-wheat', { 1008: 250 })] } })
    assert.equal((await findFood(h.db, { name: 'whole wheat bread', food_type: 'other' })).status, 'match')
    mock.calls.length = 0
    const r = await findFood(h.db, { name: 'Maggi Noodles', food_type: 'packaged' })
    assert.equal(r.status, 'none')
    assert.equal(usdaCalls().length, 0)
    assert.match(mock.calls[0]!.url, /^\/cgi\/search\.pl\?/)
    assert.equal(mock.calls[0]!.headers['user-agent'], 'Pewceps/0.3 (self-hosted server)')
  })

  test('packaged: Open Food Facts by name, per 100 ml for a drink, serving added, brand must agree', async () => {
    const product = (code: string, name: string, brands: string) => ({
      code,
      product_name: name,
      brands,
      serving_size: '250 ml',
      serving_quantity: 250,
      nutriments: { 'energy-kcal_100g': 42, sugars_100g: 10.6, fiber_100g: '' },
    })
    mock.offSearch = () => ({ status: 200, body: { products: [product('5449000000996', 'Cola Classic', 'Fizz Co'), product('4000000000001', 'Cola Classic', 'Other Co')] } })
    const r = await findFood(h.db, { name: 'cola classic', food_type: 'packaged', brand: 'Fizz Co' })
    assert.equal(r.status, 'match')
    assert.equal(r.candidates.length, 1)
    assert.equal(r.match!.per100!.unit, 'ml')
    assert.equal(r.match!.per100!.nutrients.sugar_g, 10.6)
    assert.equal('fiber_g' in r.match!.per100!.nutrients, false)
    assert.deepEqual(r.match!.servings, [{ quantity: 1, unit: 'serving', ml: 250 }])
    assert.equal(r.match!.source.barcode, '5449000000996')
  })

  test('indian_dish reads INDB first and asks USDA only when INDB has nothing', async () => {
    await loadIndb(h.db, writeWorkbook('routing.xlsx'))
    const r = await findFood(h.db, dish('test tadka'))
    assert.equal(r.status, 'match')
    assert.equal(r.match!.name, 'Test Dal (Test Tadka)')
    assert.equal(usdaCalls().length, 0)
    mock.usda = () => ({ status: 200, body: { foods: [usdaFood(3, 'Soup, tomato', { 1008: 40 })] } })
    const s = await findFood(h.db, dish('tomato soup'))
    assert.equal(s.status, 'match')
    assert.equal(s.match!.source.dataset, 'usda')
    assert.equal(usdaCalls().length, 1)
  })

  test('a personal roti beats INDB at home and is skipped for a restaurant', async () => {
    await loadIndb(h.db, writeWorkbook('personal.xlsx'))
    const { food_id } = await saveFood(h.db, roti())
    const home = await findFood(h.db, dish('Chapati'))
    assert.equal(home.status, 'match')
    assert.deepEqual(home.match!.ref, { food_id })
    assert.equal(home.match!.source.kind, 'personal')
    const out = await findFood(h.db, dish('Chapati', { restaurant: true }))
    assert.equal(out.candidates[0]!.source.dataset, 'indb')
    assert.ok(out.candidates.every((c) => c.source.kind !== 'personal'))
  })

  test('own foods are found by alias, and a brand must agree', async () => {
    const { food_id } = await saveFood(h.db, roti('Maa ka dal'))
    await h.db.query('update foods set aliases = $1 where id = $2', [['Mom Dal'], food_id])
    assert.deepEqual((await findFood(h.db, dish('mom dal'))).match!.ref, { food_id })
    const label = await saveFood(h.db, { ...roti('Whey'), kind: 'package_label', brand: 'Acme' })
    assert.deepEqual((await findFood(h.db, { name: 'whey', food_type: 'packaged', brand: 'acme' })).match!.ref, { food_id: label.food_id })
    assert.equal((await findFood(h.db, { name: 'whey', food_type: 'packaged', brand: 'Other' })).status, 'none')
  })

  test('two own foods that differ are a choice; ones that do not are a match', async () => {
    await saveFood(h.db, roti('Roti'))
    const thick = await saveFood(h.db, { ...roti('Chapati'), facts: { basis: { quantity: 100, unit: 'g', grams: 100 }, stated: [{ nutrient: 'energy_kcal', value: 400, unit: 'kcal' }] } })
    const r = await findFood(h.db, dish('roti'))
    assert.equal(r.status, 'choose')
    assert.equal(r.candidates.length, 2)
    assert.equal(r.match, undefined)
    assert.ok(r.candidates.some((c) => 'food_id' in c.ref && c.ref.food_id === thick.food_id))
  })

  test('a material difference is a choice; a remembered choice is then used without asking USDA', async () => {
    mock.usda = () => ({
      status: 200,
      body: { foods: [usdaFood(10, 'Bananas, raw', { 1008: 89, 1003: 1.1, 1005: 22.8, 1004: 0.3 }), usdaFood(11, 'Bananas, dried', { 1008: 346, 1003: 3.9, 1005: 88, 1004: 1.8 })] },
    })
    const q = ingredient('Kela')
    const r = await findFood(h.db, q)
    assert.equal(r.status, 'choose')
    assert.equal(r.candidates.length, 2)
    await assert.rejects(rememberChoice(h.db, q, { food_id: 99999 }))
    await rememberChoice(h.db, q, r.candidates[0]!.ref)
    mock.calls.length = 0
    const again = await findFood(h.db, ingredient('banana'))
    assert.equal(again.status, 'match')
    assert.equal(again.remembered, true)
    assert.equal(again.match!.name, 'Bananas, raw')
    assert.equal(mock.calls.length, 0)
    // The choice is per type and place.
    assert.equal((await findFood(h.db, ingredient('banana', { restaurant: true }))).status, 'choose')
  })

  test('a remembered choice does not answer for another state or brand', async () => {
    mock.usda = () => ({ status: 200, body: { foods: [usdaFood(20, 'Rice, raw', { 1008: 360, 1005: 79 }), usdaFood(21, 'Rice, cooked', { 1008: 130, 1005: 28 })] } })
    await findFood(h.db, ingredient('rice'))
    await rememberChoice(h.db, ingredient('rice', { state: 'raw' }), { dataset: 'usda', record_id: '20' })
    assert.equal((await findFood(h.db, ingredient('chawal', { state: 'raw' }))).remembered, true)
    const cooked = await findFood(h.db, ingredient('rice', { state: 'cooked' }))
    assert.equal(cooked.remembered, undefined)
    assert.equal(cooked.match!.name, 'Rice, cooked')
  })

  test('small differences are a match, with the others still listed', async () => {
    mock.usda = () => ({
      status: 200,
      body: { foods: [usdaFood(20, 'Apples, raw, with skin', { 1008: 52, 1003: 0.3, 1005: 13.8, 1004: 0.2 }), usdaFood(21, 'Apples, raw, without skin', { 1008: 48, 1003: 0.3, 1005: 13, 1004: 0.2 })] },
    })
    const r = await findFood(h.db, ingredient('seb'))
    assert.equal(r.status, 'match')
    assert.equal(r.candidates.length, 2)
  })

  test('raw and cooked are rivals until a state is given', async () => {
    mock.usda = () => ({
      status: 200,
      body: { foods: [usdaFood(30, 'Rice, white, raw', { 1008: 365, 1003: 7, 1005: 80, 1004: 0.7 }), usdaFood(31, 'Rice, white, cooked', { 1008: 130, 1003: 2.7, 1005: 28, 1004: 0.3 })] },
    })
    assert.equal((await findFood(h.db, ingredient('chawal'))).status, 'choose')
    const raw = await findFood(h.db, ingredient('chawal', { state: 'raw' }))
    assert.equal(raw.status, 'match')
    assert.equal(raw.match!.name, 'Rice, white, raw')
    assert.equal(raw.candidates.length, 1)
    assert.equal((await findFood(h.db, ingredient('chawal', { state: 'cooked' }))).match!.name, 'Rice, white, cooked')
  })

  test('hits that lack a query word are none', async () => {
    mock.usda = () => ({ status: 200, body: { foods: [usdaFood(40, 'Beef, ground', { 1008: 250 })] } })
    assert.equal((await findFood(h.db, ingredient('paneer'))).status, 'none')
  })

  test('a barcode that is not found is none and is never searched by name', async () => {
    const r = await findFood(h.db, { name: 'Cola Classic', food_type: 'packaged', barcode: '5449000000996' })
    assert.equal(r.status, 'none')
    assert.deepEqual(r.failed, [])
    assert.equal(mock.calls.some((c) => c.url.startsWith('/cgi/')), false)
    assert.equal((await findFood(h.db, { name: 'x', food_type: 'packaged', barcode: '12' })).status, 'none')
    mock.offProduct = (code) => ({ status: 200, body: { status: 1, product: { code, product_name: 'Cola Classic', nutriments: { 'energy-kcal_100g': 42 } } } })
    const hit = await findFood(h.db, { name: 'whatever', food_type: 'packaged', barcode: '5449000000996' })
    assert.equal(hit.status, 'match')
    assert.equal(hit.match!.name, 'Cola Classic')
  })

  test('a barcode in the own foods is answered from them', async () => {
    const { food_id } = await saveFood(h.db, { ...roti('Whey'), kind: 'package_label', barcode: '8901234567890' })
    const r = await findFood(h.db, { name: 'Whey', food_type: 'packaged', barcode: '8901234567890' })
    assert.deepEqual(r.match!.ref, { food_id })
    assert.equal(r.match!.source.kind, 'package_label')
    assert.equal(mock.calls.length, 0)
  })

  test('an upstream failure goes in failed, never throws, and cached rows are used', async () => {
    mock.usda = () => ({ status: 200, body: { foods: [usdaFood(50, 'Spinach, raw', { 1008: 23 })] } })
    assert.equal((await findFood(h.db, ingredient('palak'))).status, 'match')
    mock.usda = () => ({ status: 500, body: { message: 'boom' } })
    const cached = await findFood(h.db, ingredient('palak'))
    assert.deepEqual(cached.failed, ['usda'])
    assert.equal(cached.status, 'match')
    assert.equal(cached.match!.name, 'Spinach, raw')
    const none = await findFood(h.db, ingredient('karela'))
    assert.deepEqual(none.failed, ['usda'])
    assert.equal(none.status, 'none')
    const off = await (async () => {
      mock.offSearch = () => ({ status: 503, body: {} })
      return findFood(h.db, { name: 'Maggi', food_type: 'packaged' })
    })()
    assert.deepEqual(off.failed, ['off'])
  })

  test('the USDA key is sent only in a header and never shown by /api/state', async () => {
    await findFood(h.db, ingredient('palak'))
    assert.equal(usdaCalls()[0]!.headers['x-api-key'], 'DEMO_KEY')
    assert.equal(JSON.parse((await h.call('/api/state')).text).usda.connected, false)

    const put = await h.call('/api/connections/usda', 'PUT', { apiKey: 'usda-secret-key' })
    assert.equal(put.status, 200)
    assert.equal(put.text.includes('usda-secret-key'), false)
    mock.calls.length = 0
    await findFood(h.db, ingredient('palak'))
    const call = usdaCalls()[0]!
    assert.equal(call.headers['x-api-key'], 'usda-secret-key')
    assert.equal(call.url.includes('usda-secret-key'), false)
    const state = await h.call('/api/state')
    assert.equal(state.text.includes('usda-secret-key'), false)
    assert.equal(JSON.parse(state.text).usda.connected, true)
    assert.equal((await h.call('/api/connections/usda', 'PUT', { apiKey: 'has spaces' })).status, 400)

    assert.equal((await h.call('/api/connections/usda', 'DELETE')).status, 200)
    assert.equal(JSON.parse((await h.call('/api/state')).text).usda.connected, false)
  })
})

describe('INDB loading', () => {
  let h: Awaited<ReturnType<typeof harness>>
  before(async () => { h = await harness() })
  after(async () => { await h.close() })
  const count = async () => (await h.db.query("select count(*)::int as n from catalog_foods where dataset = 'indb'")).rows[0].n as number

  test('loads once per version, removes rows that left the file, and an import updates in place', async () => {
    await h.db.query(
      "insert into catalog_foods (dataset, record_id, name, facts, source) values ('indb', 'OLD', 'Old food', '{}', $1)",
      [JSON.stringify({ kind: 'database', dataset: 'indb', record_id: 'OLD', version: 'INDB 2000.01' })],
    )
    assert.equal(await loadIndb(h.db, writeWorkbook('once.xlsx')), 3)
    assert.equal(await count(), 3)
    assert.equal(await loadIndb(h.db, writeWorkbook('twice.xlsx', [])), 0)
    assert.equal(await count(), 3)

    // Importing again with a changed row updates it rather than adding one.
    const changed = parseIndb(workbook(HEADER, [{ ...ROWS[0]!, food_name: 'Test Dal v2', energy_kcal: 111 }]))
    await upsertRows(h.db, changed)
    assert.equal(await count(), 3)
    const row = (await h.db.query("select name, facts from catalog_foods where record_id = 'X001'")).rows[0]
    assert.equal(row.name, 'Test Dal v2')
    assert.equal(row.facts.stated.find((s: any) => s.nutrient === 'energy_kcal').value, 111)
  })

  test('real INDB names: an exact dish wins, a dish with more in it is asked about', async () => {
    await h.db.query("delete from catalog_foods where dataset = 'indb'")
    await loadIndb(h.db)
    const find = (name: string) => findFood(h.db, { name, food_type: 'indian_dish' })
    for (const [name, want] of [
      ['roti', 'Chapati/Roti'],
      ['plain dosa', 'Plain dosa'],
      ['rajma', 'Kidney bean curry (Rajmah curry)'],
      ['छोले', 'Chickpeas curry (Safed channa curry)'],
      ['jeera rice', 'Cumin pulao (Jeera/Zeera pulao)'],
    ] as const) {
      const r = await find(name)
      assert.equal(r.status, 'match', name)
      assert.equal(r.match!.name, want)
    }
    // Only 'Arhar with spinach' has toor dal in it, and that is not plain toor dal.
    assert.equal((await find('toor dal')).status, 'choose')
  })

  test('the bundled workbook parses to about 1,014 foods and a second load does nothing', async () => {
    const bundled = new URL('../data/INDB_2024.11.xlsx', import.meta.url)
    const parsed = parseIndb(readFileSync(bundled))
    assert.ok(parsed.length >= 1000 && parsed.length <= 1030, `${parsed.length} rows`)
    assert.equal(new Set(parsed.map((r) => r.record_id)).size, parsed.length)
    await h.db.query("delete from catalog_foods where dataset = 'indb'")
    assert.equal(await loadIndb(h.db), parsed.length)
    assert.equal(await count(), parsed.length)
    assert.equal(await loadIndb(h.db), 0)
    const chai = (await h.db.query("select * from catalog_foods where dataset = 'indb' and 'Garam Chai' = any(aliases)")).rows[0]
    assert.ok(chai)
    assert.ok(chai.servings.length >= 1)
  })
})
