import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import type { AddressInfo } from 'node:net'
import { after, afterEach, before, beforeEach, describe, test } from 'node:test'
import { upsertRows } from '../src/nutrition/catalog.js'
import { show } from '../src/nutrition/meals.js'
import { getMeal } from '../src/nutrition/store.js'
import { addDays, today } from '../src/views.js'
import { harness, mcpConnect, mcpSignIn } from './helpers.js'

// The food databases are never reached.
const upstream = createServer((_req, res) => {
  res.writeHead(200, { 'content-type': 'application/json' })
  res.end(JSON.stringify({ foods: [], products: [] }))
})
before(async () => {
  await new Promise<void>((r) => upstream.listen(0, '127.0.0.1', r))
  const base = `http://127.0.0.1:${(upstream.address() as AddressInfo).port}`
  process.env.USDA_BASE_URL = base
  process.env.OFF_BASE_URL = base
})
after(() => {
  upstream.close()
  upstream.closeAllConnections()
})

let h: Awaited<ReturnType<typeof harness>>
let call: Awaited<ReturnType<typeof mcpConnect>>['call']
let client: Awaited<ReturnType<typeof mcpConnect>>['client']
beforeEach(async () => {
  h = await harness()
  ;({ client, call } = await mcpConnect(h, (await mcpSignIn(h)).access))
})
afterEach(async () => {
  await client.close()
  await h.close()
})

const stated = (nutrient: string, value: number, unit = nutrient.endsWith('kcal') ? 'kcal' : nutrient.endsWith('_mg') ? 'mg' : 'g') => ({ nutrient, value, unit })
const count = async (table: string, where = 'true') => Number((await h.db.query(`select count(*) from ${table} where ${where}`)).rows[0].count)

const DAL = {
  name: 'Toor dal',
  kind: 'personal',
  serving: { quantity: 100, unit: 'g' },
  stated: [stated('energy_kcal', 340), stated('protein_g', 22), stated('carbs_g', 60), stated('fat_g', 1.5), stated('fiber_g', 15), stated('iron_mg', 7)],
}
const confirmFood = async (input: Record<string, unknown>) => (await call('confirm_save', { draft_id: (await call('prepare_food', input)).draft_id })).saved as { food_id: number }

/** An INDB-like row: per 100 g, no fibre, with calcium. */
async function roti() {
  await upsertRows(h.db, [
    {
      dataset: 'indb',
      record_id: 'X002',
      name: 'Test Roti',
      aliases: [],
      facts: { basis: { quantity: 100, unit: 'g', grams: 100 }, stated: [stated('energy_kcal', 250), stated('protein_g', 9), stated('carbs_g', 50), stated('fat_g', 3), stated('calcium_mg', 20)] } as never,
      source: { kind: 'database', dataset: 'indb', record_id: 'X002', record_name: 'Test Roti (Test Chapati)' },
      servings: [],
    },
  ])
  return { dataset: 'indb', record_id: 'X002' }
}
const CHUTNEY = { name: 'Chutney', quantity: 30, unit: 'g', estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 150), stated('protein_g', 2), stated('carbs_g', 20), stated('fat_g', 7)] } }

const yesterday = () => addDays(today('UTC'), -1)
const lunch = async () => {
  const { food_id } = await confirmFood(DAL)
  return {
    type: 'lunch',
    date: yesterday(),
    time: '13:15',
    items: [{ name: 'Toor dal', quantity: 150, unit: 'g', ref: { food_id } }, { name: 'Roti', quantity: 2, unit: 'piece', grams: 80, ref: await roti() }, CHUTNEY],
  }
}

describe('review and confirm', () => {
  test('personal food, catalog row and estimate: review shows everything, saves nothing, confirm stores what was reviewed', async () => {
    const meal = await lunch()
    const r = await call('prepare_meal', { ...meal, note: 'office lunch' })
    assert.equal(r.status, 'review')
    assert.equal(await count('meals'), 0)
    assert.equal(await count('meal_items'), 0)

    const v = r.review
    assert.deepEqual([v.type, v.type_inferred, v.day, v.time, v.time_inferred, v.note], ['lunch', false, meal.date, '13:15', false, 'office lunch'])
    assert.deepEqual(v.items.map((i: any) => [i.name, i.portion, i.source, i.source_name, i.is_estimate]), [
      ['Toor dal', '150 g', 'Personal', 'Toor dal', false],
      ['Roti', '2 piece (80 g)', 'INDB', 'Test Roti (Test Chapati)', false],
      ['Chutney', '30 g', 'Estimate', 'Chutney', true],
    ])
    assert.deepEqual(v.items[0].nutrients, { energy_kcal: 510, protein_g: 33, carbs_g: 90, fat_g: 2.25, fiber_g: 22.5, iron_mg: 10.5 })
    // Not stated is not shown, never 0.
    assert.deepEqual(v.items[1].nutrients, { energy_kcal: 200, protein_g: 7.2, carbs_g: 40, fat_g: 2.4, calcium_mg: 16 })
    assert.equal('fiber_g' in v.items[1].nutrients, false)
    assert.equal(v.total.nutrients.energy_kcal, 755)
    assert.deepEqual(v.total.incomplete, ['calcium_mg', 'fiber_g', 'iron_mg'])
    assert.equal(v.total.has_estimates, true)

    const saved = await call('confirm_save', { draft_id: r.draft_id })
    assert.equal(saved.already_saved, false)
    assert.deepEqual(saved.meal, { id: saved.meal.id, revision: 1, type: 'lunch', day: meal.date, time: '13:15' })
    assert.equal(saved.day.meals, 1)
    assert.equal(saved.day.nutrients.energy_kcal, 755)

    // What is stored is what was shown.
    const stored = (await getMeal(h.db, saved.meal.id))!
    assert.deepEqual(stored.items.map((i) => show(i.nutrients)), v.items.map((i: any) => i.nutrients))
    assert.equal(stored.note, 'office lunch')
    assert.equal(stored.type_inferred, false)
    assert.equal('fiber_g' in stored.items[1].nutrients, false)
    assert.equal(stored.items[2].source.kind, 'estimate')
    const { meals } = await call('get_meals', { date: meal.date, full: true })
    assert.deepEqual(meals[0].items.map((i: any) => i.nutrients), v.items.map((i: any) => i.nutrients))
    assert.deepEqual(meals[0].total, v.total)
  })

  test('confirming twice saves one meal', async () => {
    const r = await call('prepare_meal', await lunch())
    const first = await call('confirm_save', { draft_id: r.draft_id })
    const again = await call('confirm_save', { draft_id: r.draft_id })
    assert.equal(again.already_saved, true)
    assert.equal(again.meal.id, first.meal.id)
    assert.equal(await count('meals'), 1)
    assert.equal(await count('meal_items'), 3)
  })

  test('two meals are two drafts; confirming one leaves the other unsaved', async () => {
    const meal = await lunch()
    const a = await call('prepare_meal', meal)
    const b = await call('prepare_meal', { ...meal, type: 'dinner', time: '20:00', items: meal.items.slice(0, 1) })
    assert.notEqual(a.draft_id, b.draft_id)
    await call('confirm_save', { draft_id: a.draft_id })
    assert.equal(await count('meals'), 1)
    assert.equal(await count('nutrition_drafts', 'done_at is null'), 1)
    await call('confirm_save', { draft_id: b.draft_id })
    assert.equal(await count('meals'), 2)
    const { meals } = await call('get_meals', { date: meal.date })
    assert.deepEqual(meals.map((m: any) => [m.type, m.time]), [['lunch', '13:15'], ['dinner', '20:00']])
    assert.deepEqual((await call('get_meals', { date: meal.date, type: 'dinner' })).meals.map((m: any) => m.type), ['dinner'])
  })

  test('a food relabelled after the review does not change what was reviewed', async () => {
    const meal = await lunch()
    const r = await call('prepare_meal', meal)
    // Same food, new label: a new version with different numbers.
    await confirmFood({ ...DAL, stated: [stated('energy_kcal', 400), stated('protein_g', 25), stated('carbs_g', 70), stated('fat_g', 2)] })
    const saved = await call('confirm_save', { draft_id: r.draft_id })
    const stored = (await getMeal(h.db, saved.meal.id))!
    assert.equal(stored.items[0].nutrients.energy_kcal, 510)
    assert.equal(stored.items[0].nutrients.iron_mg, 10.5)
    // A new review uses the new label.
    assert.equal((await call('prepare_meal', meal)).review.items[0].nutrients.energy_kcal, 600)
  })

  test('the app that prepared and confirmed is stored as logged_by', async () => {
    const r = await call('prepare_meal', await lunch())
    const draftOwner = (await h.db.query('select client_id from nutrition_drafts where id = $1', [r.draft_id])).rows[0].client_id
    const saved = await call('confirm_save', { draft_id: r.draft_id })
    assert.ok(draftOwner)
    assert.equal((await h.db.query('select logged_by from meals where id = $1', [saved.meal.id])).rows[0].logged_by, draftOwner)
  })
})

describe('asking', () => {
  const katori = (extra: object = {}) => ({ type: 'lunch', date: yesterday(), time: '13:00', items: [{ name: 'Toor dal', quantity: 1.5, unit: 'katori', ...extra }] })

  test('a katori asks for its size, then the weight, and a guessed weight is marked; nothing is saved meanwhile', async () => {
    const { food_id } = await confirmFood(DAL)
    const ref = { food_id }
    const asked = await call('prepare_meal', katori({ ref }))
    assert.equal(asked.status, 'ask')
    assert.match(asked.questions[0], /katori in ml/)
    assert.equal(await count('nutrition_drafts', "kind = 'meal'"), 0)
    await call('set_portion', { katori_ml: 150 })
    assert.match((await call('prepare_meal', katori({ ref }))).questions[0], /grams is 1.5 katori of Toor dal/)
    const guessed = await call('prepare_meal', katori({ ref, grams: 225, estimated: true }))
    assert.equal(guessed.review.items[0].portion, '1.5 katori (225 g)')
    assert.equal(guessed.review.items[0].portion_estimated, true)
    assert.equal(guessed.review.items[0].is_estimate, true)
    assert.equal(guessed.review.total.has_estimates, true)
    assert.equal(await count('meals'), 0)
  })

  test('a guessed weight does not stand in for the katori size, until the person says they do not know it', async () => {
    const { food_id } = await confirmFood(DAL)
    const guess = { ref: { food_id }, grams: 225, estimated: true }
    const asked = await call('prepare_meal', katori(guess))
    assert.equal(asked.status, 'ask')
    assert.match(asked.questions[0], /katori in ml.*do not know/)
    assert.equal(await count('nutrition_drafts', "kind = 'meal'"), 0)
    const find = () => call('find_food', { name: 'Toor dal', food_type: 'indian_ingredient' })
    assert.equal((await find()).katori_ml, undefined)

    const unknown = await call('prepare_meal', katori({ ...guess, katori_unknown: true }))
    assert.deepEqual([unknown.review.items[0].portion, unknown.review.items[0].portion_estimated], ['1.5 katori (225 g)', true])
    // A weight the person states is not a guess, and other units are not asked about.
    assert.equal((await call('prepare_meal', katori({ ref: { food_id }, grams: 210 }))).review.items[0].portion_estimated, false)
    assert.equal((await call('prepare_meal', katori({ ...guess, unit: 'bowl' }))).status, 'review')

    await call('set_portion', { katori_ml: 150 })
    assert.equal((await find()).katori_ml, 150)
    assert.equal((await call('prepare_meal', katori(guess))).status, 'review')
  })

  test('a date without a time or a meal type asks with choices; a future time and a future date do not pass', async () => {
    const { food_id } = await confirmFood(DAL)
    const items = [{ name: 'Toor dal', quantity: 100, unit: 'g', ref: { food_id } }]
    const asked = await call('prepare_meal', { items, date: yesterday() })
    assert.equal(asked.status, 'ask')
    assert.equal(asked.choices[0], 'Breakfast, about 09:00')
    assert.equal(await count('nutrition_drafts', "kind = 'meal'"), 0)
    // The time question and a portion question come together.
    const both = await call('prepare_meal', { items: [{ ...items[0], unit: 'katori' }], date: yesterday() })
    assert.equal(both.questions.length, 2)
    await assert.rejects(call('prepare_meal', { items, date: addDays(today('Pacific/Kiritimati'), 2) }), /future/)
  })
})

describe('type and time', () => {
  const dal = async () => [{ name: 'Toor dal', quantity: 100, unit: 'g', ref: { food_id: (await confirmFood(DAL)).food_id } }]

  test('type from the time, a hint over the clock, and what the person said over both', async () => {
    const items = await dal()
    const date = yesterday()
    const clock = (await call('prepare_meal', { items, date, time: '08:15' })).review
    assert.deepEqual([clock.type, clock.type_inferred, clock.time, clock.time_inferred], ['breakfast', true, '08:15', false])
    const hint = (await call('prepare_meal', { items, date, time: '08:15', type_hint: 'snack' })).review
    assert.deepEqual([hint.type, hint.type_inferred], ['snack', true])
    const said = (await call('prepare_meal', { items, date, time: '08:15', type: 'dinner', type_hint: 'snack' })).review
    assert.deepEqual([said.type, said.type_inferred], ['dinner', false])
    // A day and a name, no time: its typical time, marked as a guess.
    const typical = (await call('prepare_meal', { items, date, type: 'lunch' })).review
    assert.deepEqual([typical.time, typical.time_inferred, typical.type_inferred], ['13:30', true, false])
    const saved = await call('confirm_save', { draft_id: (await call('prepare_meal', { items, date, type_hint: 'dinner' })).draft_id })
    assert.equal((await getMeal(h.db, saved.meal.id))!.type_inferred, true)
    assert.equal(saved.meal.time, '20:30')
  })

  test('in Asia/Kolkata a 00:30 meal is on the local day, which is the day before in UTC', async () => {
    assert.equal((await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Asia/Kolkata' })).status, 200)
    const items = await dal()
    const date = addDays(today('Asia/Kolkata'), -1)
    const r = await call('prepare_meal', { items, date, time: '00:30' })
    assert.deepEqual([r.review.day, r.review.time, r.review.time_zone, r.review.type], [date, '00:30', 'Asia/Kolkata', 'snack'])
    const saved = await call('confirm_save', { draft_id: r.draft_id })
    assert.equal(saved.meal.day, date)
    assert.equal(saved.meal.time, '00:30')
    const row = (await h.db.query('select at, day, time_zone from meals')).rows[0]
    assert.equal(row.day, date)
    assert.equal(row.at.toISOString(), `${addDays(date, -1)}T19:00:00.000Z`)
    assert.equal((await call('get_meals', { date })).meals[0].time, '00:30')
    assert.equal((await call('get_day_nutrition', { date })).meals, 1)
    // The setting changing later does not move the meal.
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'America/New_York' })
    assert.equal((await call('get_meals', { date })).meals[0].time, '00:30')
  })
})

describe('the day', () => {
  test('totals count items across meals: incomplete, estimates, and what the person asked to see', async () => {
    const meal = await lunch()
    await call('confirm_save', { draft_id: (await call('prepare_meal', meal)).draft_id })
    // The second meal states fibre for its only item; a nutrient is incomplete if any item lacks it, not any meal.
    await call('confirm_save', { draft_id: (await call('prepare_meal', { type: 'dinner', date: meal.date, time: '20:00', items: meal.items.slice(0, 1) })).draft_id })
    const d = await call('get_day_nutrition', { date: meal.date })
    assert.equal(d.meals, 2)
    assert.deepEqual(d.nutrients, { energy_kcal: 1265, protein_g: 73.8, carbs_g: 226, fat_g: 9, fiber_g: 45 })
    assert.deepEqual(d.incomplete, ['fiber_g'])
    assert.equal(d.has_estimates, true)
    assert.deepEqual(d.estimated_items, ['Chutney'])
    assert.equal(d.targets, null)
    const full = await call('get_day_nutrition', { date: meal.date, full: true })
    assert.deepEqual(full.incomplete, ['calcium_mg', 'fiber_g', 'iron_mg'])
    assert.equal(full.nutrients.iron_mg, 21)
    // Macros only by default in the meal list too.
    const { meals } = await call('get_meals', { date: meal.date })
    assert.equal('iron_mg' in meals[0].items[0].nutrients, false)
  })

  test('a day without meals has none and no nutrients, not zeros', async () => {
    const d = await call('get_day_nutrition', { date: '2020-01-01' })
    assert.deepEqual(d, { day: '2020-01-01', meals: 0, nutrients: {}, incomplete: [], has_estimates: false, estimated_items: [], targets: null })
    assert.deepEqual((await call('get_meals', { date: '2020-01-01' })).meals, [])
  })

  test('the tools are listed', async () => {
    const names = (await client.listTools()).tools.map((t) => t.name)
    for (const t of ['prepare_meal', 'get_meals', 'get_day_nutrition', 'confirm_save']) assert.ok(names.includes(t), t)
  })
})
