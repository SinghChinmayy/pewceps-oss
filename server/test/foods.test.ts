import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import type { AddressInfo } from 'node:net'
import { after, afterEach, before, beforeEach, describe, test } from 'node:test'
import { byRef } from '../src/nutrition/lookup.js'
import { resolvePortion } from '../src/nutrition/portions.js'
import { getMeal, saveMeal } from '../src/nutrition/store.js'
import { harness, mcpConnect, mcpSignIn } from './helpers.js'

// The food databases are never reached: lookups that fall through to them hit this empty server.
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

/** Prepares and confirms a food; returns the saved ids. */
async function saveFood(input: Record<string, unknown>) {
  const draft = await call('prepare_food', input)
  return (await call('confirm_save', { draft_id: draft.draft_id })).saved as { food_id: number; version_id: number }
}

const SCOOP = {
  name: 'Whey Gold',
  brand: 'Acme',
  barcode: '0123456789012',
  kind: 'package_label',
  serving: { quantity: 1, unit: 'scoop', grams: 32 },
  stated: [stated('energy_kcal', 120), stated('protein_g', 24), stated('carbs_g', 3), stated('fat_g', 1.5), stated('sodium_mg', 130)],
}

const DAL = {
  name: 'Toor dal',
  kind: 'personal',
  serving: { quantity: 100, unit: 'g' },
  stated: [stated('energy_kcal', 340), stated('protein_g', 22), stated('carbs_g', 60), stated('fat_g', 1.5), stated('fiber_g', 15), stated('iron_mg', 7)],
}
const OIL = {
  name: 'Sunflower oil',
  kind: 'personal',
  serving: { quantity: 100, unit: 'g' },
  stated: [stated('energy_kcal', 900), stated('protein_g', 0), stated('carbs_g', 0), stated('fat_g', 100)],
}

describe('package labels and personal foods', () => {
  test('a scoop label keeps its exact values, derives per 100 g, and leaves blanks blank', async () => {
    const draft = await call('prepare_food', SCOOP)
    assert.deepEqual(draft.review.stated, SCOOP.stated)
    assert.deepEqual(draft.review.serving, { quantity: 1, unit: 'scoop', grams: 32 })
    assert.deepEqual(draft.review.per100, { unit: 'g', nutrients: { energy_kcal: 375, protein_g: 75, carbs_g: 9.375, fat_g: 4.688, sodium_mg: 406.25 } })
    assert.deepEqual(draft.review.not_on_label, ['fiber_g', 'sugar_g', 'saturated_fat_g'])
    assert.deepEqual(draft.review.warnings, [])
    // Nothing is saved by a review.
    assert.equal(await count('foods'), 0)
    assert.equal(await count('food_versions'), 0)

    const saved = await call('confirm_save', { draft_id: draft.draft_id })
    assert.equal(saved.already_saved, false)
    assert.equal(saved.saved.created, true)
    const version = (await h.db.query('select facts, source from food_versions')).rows[0]
    assert.deepEqual(version.facts.stated, SCOOP.stated)
    assert.ok(!version.facts.stated.some((s: any) => s.nutrient === 'fiber_g'), 'fibre was not printed, so it is absent')

    const found = await call('find_food', { name: 'Whey Gold', food_type: 'packaged' })
    assert.equal(found.status, 'match')
    assert.equal(found.candidates[0].source, 'Package label')
    assert.deepEqual(found.candidates[0].per100, { unit: 'g', energy_kcal: 375, protein_g: 75, carbs_g: 9.4, fat_g: 4.7 })
    assert.deepEqual(found.candidates[0].servings, [{ quantity: 1, unit: 'scoop', grams: 32 }])
  })

  test('warnings point at suspicious labels and never change a value', async () => {
    const odd = {
      name: 'Odd bar',
      kind: 'package_label',
      serving: { quantity: 1, unit: 'bar', grams: 10 },
      stated: [stated('energy_kcal', 400), stated('protein_g', 10), stated('carbs_g', 10), stated('fat_g', 5), stated('sugar_g', 20), stated('saturated_fat_g', 8)],
    }
    const { review } = await call('prepare_food', odd)
    assert.equal(review.warnings.length, 4)
    assert.match(review.warnings.join('\n'), /energy.*400.*125/i)
    assert.match(review.warnings.join('\n'), /add up to 25 g, more than the 10 g/)
    assert.match(review.warnings.join('\n'), /Sugars.*more than carbs/)
    assert.match(review.warnings.join('\n'), /Saturated fat.*more than fat/)
    assert.deepEqual(review.stated, odd.stated)
    // A small gap is rounding, not a warning.
    const fine = await call('prepare_food', { ...odd, name: 'Fine bar', serving: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 130), stated('protein_g', 10), stated('carbs_g', 10), stated('fat_g', 5)] })
    assert.deepEqual(fine.review.warnings, [])
  })

  test('confirming twice saves once; another app\'s draft and an expired draft are refused', async () => {
    const draft = await call('prepare_food', SCOOP)
    const first = await call('confirm_save', { draft_id: draft.draft_id })
    const again = await call('confirm_save', { draft_id: draft.draft_id })
    assert.equal(again.already_saved, true)
    assert.deepEqual(again.saved, first.saved)
    assert.equal(await count('foods'), 1)
    assert.equal(await count('food_versions'), 1)

    const other = await mcpConnect(h, (await mcpSignIn(h, 'Other AI')).access)
    const mine = await call('prepare_food', { ...SCOOP, name: 'Another', barcode: undefined })
    await assert.rejects(other.call('confirm_save', { draft_id: mine.draft_id }), /another app/)
    await assert.rejects(other.call('confirm_save', { draft_id: draft.draft_id }), /another app/)
    assert.equal(await count('foods'), 1)
    await other.client.close()

    await h.db.query("update nutrition_drafts set expires_at = now() - interval '1 minute' where id = $1", [mine.draft_id])
    await assert.rejects(call('confirm_save', { draft_id: mine.draft_id }), /unknown or has expired/)
    await assert.rejects(call('confirm_save', { draft_id: 'nope' }), /unknown or has expired/)
    // A new draft clears the expired ones.
    await call('prepare_food', DAL)
    assert.equal(await count('nutrition_drafts', `id = '${mine.draft_id}'`), 0)
    assert.equal(await count('foods'), 1)
  })

  test('a new formulation adds a version, and a meal saved earlier does not change', async () => {
    const { food_id } = await saveFood(SCOOP)
    const before = (await byRef(h.db, { food_id }))!
    const meal = await saveMeal(h.db, {
      type: 'snack',
      at: new Date(),
      day: '2026-12-22',
      time_zone: 'UTC',
      items: [{ name: 'Whey Gold', portion: { quantity: 2, unit: 'scoop' }, facts: before.facts, source: before.source }],
    })
    assert.equal(meal.items[0].nutrients.protein_g, 48)

    // The same barcode without its leading zero, new numbers and a new name.
    const next = { ...SCOOP, name: 'Whey Gold 2', barcode: '123456789012', stated: [stated('energy_kcal', 130), stated('protein_g', 26), stated('carbs_g', 3), stated('fat_g', 1.5)] }
    const draft = await call('prepare_food', next)
    assert.equal(draft.review.updates.food_id, food_id)
    assert.deepEqual(
      draft.review.updates.changes.map((c: any) => [c.nutrient, c.from, c.to]),
      [['energy_kcal', 375, 406.25], ['protein_g', 75, 81.25], ['sodium_mg', 406.25, null]],
    )
    const saved = await call('confirm_save', { draft_id: draft.draft_id })
    assert.deepEqual([saved.saved.food_id, saved.saved.created], [food_id, false])
    assert.equal(await count('foods'), 1)
    assert.equal(await count('food_versions'), 2)

    assert.deepEqual(await getMeal(h.db, meal.id), meal)
    const now = await call('find_food', { name: 'Whey Gold 2', food_type: 'packaged' })
    assert.equal(now.candidates[0].per100.protein_g, 81.3)
    // With no barcode, the same name, brand and kind is the same food too.
    const byName = await call('prepare_food', { ...next, barcode: undefined })
    assert.equal(byName.review.updates.food_id, food_id)
    assert.deepEqual(byName.review.updates.changes, [])
    assert.equal((await call('prepare_food', { ...next, barcode: undefined, brand: 'Other' })).review.updates, undefined)
  })

  test('a relabel says what goes blank, a barcode learned later joins the same food, and kJ lists as kcal', async () => {
    const { barcode, ...plain } = SCOOP
    const first = await saveFood({ ...plain, stated: [stated('energy_kcal', 502, 'kJ'), stated('protein_g', 24), stated('sodium_mg', 130)] })
    assert.equal((await call('list_my_foods')).foods[0].macros.energy_kcal, 119.98)
    const again = await call('prepare_food', { ...SCOOP, stated: [stated('energy_kcal', 502, 'kJ'), stated('protein_g', 24)] })
    assert.equal(again.review.updates.food_id, first.food_id)
    assert.deepEqual(again.review.updates.changes, [{ nutrient: 'sodium_mg', from: 406.25, to: null }])
    assert.equal((await call('confirm_save', { draft_id: again.draft_id })).saved.food_id, first.food_id)
    assert.equal(await count('foods'), 1)
    // A second product with the same name and another barcode is another food.
    assert.equal((await call('prepare_food', { ...SCOOP, barcode: '99999999' })).review.updates, undefined)
  })

  test('two servings of a recipe with no cooked weight, and an update keeps its other names', async () => {
    const recipe = { name: 'Dal', servings: 4, ingredients: [{ name: 'Oil', quantity: 20, unit: 'g', estimate: { basis: { quantity: 100, unit: 'g' }, stated: OIL.stated } }] }
    const save = async (r: Record<string, unknown>) => (await call('confirm_save', { draft_id: (await call('prepare_recipe', r)).draft_id })).saved
    const { food_id } = await save({ ...recipe, aliases: ['Varan'] })
    assert.equal((await save(recipe)).food_id, food_id)
    assert.deepEqual((await h.db.query('select aliases from foods where id = $1', [food_id])).rows[0].aliases, ['Varan'])
    const food = (await byRef(h.db, { food_id }))!
    const r = await resolvePortion(h.db, { name: 'Dal', quantity: 2, unit: 'servings' }, food)
    assert.ok('portion' in r)
    const meal = await saveMeal(h.db, { type: 'lunch', at: new Date(), day: '2026-12-22', time_zone: 'UTC', items: [{ name: 'Dal', portion: r.portion, facts: food.facts, source: food.source }] })
    assert.equal(Math.round(meal.totals.nutrients.energy_kcal!), 90)
  })

  test('archiving hides a food from lookups and lists, and leaves meals alone', async () => {
    const { food_id } = await saveFood(DAL)
    assert.equal((await call('find_food', { name: 'Toor dal', food_type: 'indian_ingredient' })).status, 'match')
    assert.deepEqual((await call('list_my_foods', { query: 'toor' })).foods.map((f: any) => [f.id, f.name, f.kind]), [[food_id, 'Toor dal', 'personal']])
    const meal = await saveMeal(h.db, {
      type: 'lunch',
      at: new Date(),
      day: '2026-12-22',
      time_zone: 'UTC',
      items: [{ name: 'Toor dal', portion: { quantity: 50, unit: 'g' }, facts: (await byRef(h.db, { food_id }))!.facts, source: { kind: 'personal' } }],
    })

    assert.deepEqual((await call('archive_food', { food_id })).archived, { food_id, name: 'Toor dal' })
    assert.equal((await call('find_food', { name: 'Toor dal', food_type: 'indian_ingredient' })).status, 'none')
    assert.deepEqual((await call('list_my_foods')).foods, [])
    assert.equal((await getMeal(h.db, meal.id))!.items[0].nutrients.energy_kcal, 170)
    await assert.rejects(call('archive_food', { food_id: 9999 }), /no food 9999/)
  })

  test('a remembered choice is kept, and the tool list still has the earlier tools', async () => {
    const { food_id } = await saveFood(DAL)
    await call('remember_food_choice', { name: 'arhar dal', food_type: 'indian_ingredient', ref: { food_id } })
    const found = await call('find_food', { name: 'arhar dal', food_type: 'indian_ingredient' })
    assert.deepEqual([found.status, found.remembered], ['match', true])
    await assert.rejects(call('remember_food_choice', { name: 'x', food_type: 'other', ref: { food_id: 999 } }), /does not exist/)

    const names = (await client.listTools()).tools.map((t) => t.name)
    for (const old of ['get_overview', 'get_daily_values', 'get_heart_rate', 'log_weight', 'get_measurements', 'log_measurements', 'delete_logged_entry']) assert.ok(names.includes(old), old)
    for (const added of ['find_food', 'remember_food_choice', 'prepare_food', 'prepare_recipe', 'confirm_save', 'list_my_foods', 'archive_food', 'set_portion']) assert.ok(names.includes(added), added)
  })
})

describe('portions', () => {
  const katori = (name: string, ref: object, extra: object = {}) => ({ name: 'Test', servings: 1, ingredients: [{ name, quantity: 1, unit: 'katori', ref, ...extra }] })

  test('a katori asks for its size, then a food with only grams asks for its weight, until it is confirmed', async () => {
    const { food_id } = await saveFood(DAL)
    const asked = await call('prepare_recipe', katori('toor dal', { food_id }))
    assert.equal(asked.status, 'ask')
    assert.match(asked.questions[0], /katori in ml/)
    assert.equal(await count('nutrition_drafts', "kind = 'recipe'"), 0)

    await assert.rejects(call('set_portion', { katori_ml: 5 }), /between 20 and 1000/)
    assert.equal((await call('set_portion', { katori_ml: 150 })).katori_ml, 150)
    const weight = await call('prepare_recipe', katori('toor dal', { food_id }))
    assert.equal(weight.status, 'ask')
    assert.match(weight.questions[0], /grams is 1 katori of toor dal.*estimate/)
    assert.equal(await count('foods'), 1)

    // An estimate from the person is accepted and flagged as one.
    const guessed = await call('prepare_recipe', katori('toor dal', { food_id }, { grams: 140, estimated: true }))
    assert.equal(guessed.review.includes_estimates, true)
    assert.equal(guessed.review.ingredients[0].estimated, true)

    assert.deepEqual((await call('set_portion', { food: 'Arhar dal', unit: 'katoris', grams: 160, ml: 150 })).measure, { food: 'Arhar dal', unit: 'katori', grams: 160, ml: 150 })
    const ok = await call('prepare_recipe', katori('toor dal', { food_id }))
    assert.deepEqual(ok.review.ingredients[0].portion, { quantity: 1, unit: 'katori', grams: 160, ml: 150 })
    assert.equal(ok.review.total.energy_kcal, 544)
  })

  test('a roti is counted by a serving called chapati; a piece is never a bowl', async () => {
    const facts = { basis: { quantity: 100, unit: 'g', grams: 100 }, stated: [{ nutrient: 'energy_kcal' as const, value: 200, unit: 'kcal' as const }] }
    const size = (name: string, unit: string, serving: string) => resolvePortion(h.db, { name, quantity: 2, unit }, { facts, servings: [{ quantity: 1, unit: serving, grams: 36 }] })
    for (const unit of ['roti', 'rotis', 'pieces', 'chapati']) assert.deepEqual(await size('Roti', unit, 'chapati'), { portion: { quantity: 2, unit, grams: 72 }, estimated: false })
    assert.ok('ask' in (await size('Rajma', 'piece', 'bowl')))
  })

  test('two foods give different grams for the same katori, each from its own density; a basis with ml needs none', async () => {
    await call('set_portion', { katori_ml: 150 })
    const dal = await saveFood(DAL)
    const oil = await saveFood(OIL)
    // Each food's own cup or spoon says how heavy it is by volume; nothing is shared between foods.
    await call('set_portion', { food: 'toor dal', unit: 'cup', grams: 200, ml: 240 })
    await call('set_portion', { food: 'sunflower oil', unit: 'tbsp', grams: 14, ml: 15 })
    const soup = await saveFood({ name: 'Soup powder', kind: 'personal', serving: { quantity: 1, unit: 'cup', grams: 200, ml: 240 }, stated: [stated('energy_kcal', 200), stated('protein_g', 10), stated('carbs_g', 30), stated('fat_g', 4)] })
    const { review } = await call('prepare_recipe', {
      name: 'Mix',
      servings: 2,
      ingredients: [
        { name: 'toor dal', quantity: 1, unit: 'katori', ref: { food_id: dal.food_id } },
        { name: 'sunflower oil', quantity: 1, unit: 'katori', ref: { food_id: oil.food_id } },
        { name: 'soup powder', quantity: 1, unit: 'katori', ref: { food_id: soup.food_id } },
        { name: 'sunflower oil', quantity: 2, unit: 'tbsp', ref: { food_id: oil.food_id } },
      ],
    })
    assert.deepEqual(review.ingredients.map((i: any) => i.portion), [
      { quantity: 1, unit: 'katori', ml: 150, grams: 125 },
      { quantity: 1, unit: 'katori', ml: 150, grams: 140 },
      { quantity: 1, unit: 'katori', ml: 150 },
      { quantity: 2, unit: 'tbsp', grams: 28, ml: 30 },
    ])
    // Dal 125 g = 425 kcal, oil 140 g = 1260, soup 150/240 of a cup = 125, oil 28 g = 252.
    assert.equal(review.total.energy_kcal, 425 + 1260 + 125 + 252)
  })
})

describe('recipes', () => {
  const dalRef = async () => ({ food_id: (await saveFood(DAL)).food_id })
  const oilRef = async () => ({ food_id: (await saveFood(OIL)).food_id })

  test('totals and per serving are exact, and a nutrient not every ingredient states is left out', async () => {
    const recipe = { name: 'Dal tadka', aliases: ['tadka dal'], servings: 4, ingredients: [
      { name: 'toor dal', quantity: 200, unit: 'g', ref: await dalRef() },
      { name: 'oil', quantity: 10, unit: 'g', ref: await oilRef() },
    ] }
    const { review, draft_id } = await call('prepare_recipe', recipe)
    assert.deepEqual(review.total, { energy_kcal: 770, protein_g: 44, carbs_g: 120, fat_g: 13 })
    assert.deepEqual(review.per_serving, { energy_kcal: 192.5, protein_g: 11, carbs_g: 30, fat_g: 3.25 })
    assert.deepEqual([...review.incomplete].sort(), ['fiber_g', 'iron_mg'])
    assert.equal(review.per100, null, 'raw weights are not cooked weight, so no per 100 g')
    assert.equal(await count('foods', "kind = 'recipe'"), 0)

    const saved = await call('confirm_save', { draft_id })
    const row = (await h.db.query('select v.facts, v.recipe, f.kind, f.aliases from food_versions v join foods f on f.id = v.food_id where f.id = $1', [saved.saved.food_id])).rows[0]
    assert.deepEqual([row.kind, row.aliases], ['recipe', ['tadka dal']])
    assert.deepEqual(row.facts.basis, { quantity: 4, unit: 'serving' })
    assert.deepEqual(row.facts.stated.map((s: any) => s.nutrient), ['energy_kcal', 'protein_g', 'carbs_g', 'fat_g'])
    assert.equal(row.recipe.servings, 4)
    assert.deepEqual(row.recipe.ingredients.map((i: any) => [i.name, i.nutrients.energy_kcal]), [['toor dal', 680], ['oil', 90]])

    // One serving of it, by hand: 1 serving of 4 is 192.5 kcal.
    const own = (await byRef(h.db, { food_id: saved.saved.food_id }))!
    const meal = await saveMeal(h.db, { type: 'dinner', at: new Date(), day: '2026-12-22', time_zone: 'UTC', items: [{ name: 'Dal tadka', portion: { quantity: 1, unit: 'serving' }, facts: own.facts, source: own.source }] })
    assert.equal(meal.items[0].nutrients.energy_kcal, 192.5)
  })

  test('a cooked weight gives per 100 g', async () => {
    const { review } = await call('prepare_recipe', { name: 'Dal', servings: 4, cooked_grams: 800, ingredients: [{ name: 'toor dal', quantity: 200, unit: 'g', ref: await dalRef() }] })
    assert.equal(review.per100.unit, 'g')
    assert.equal(review.per100.nutrients.energy_kcal, 85)
    assert.equal(review.per100.nutrients.protein_g, 5.5)
  })

  test('an ingredient without a macro is refused by name, and nothing is saved', async () => {
    const bad = { name: 'Mystery powder', quantity: 10, unit: 'g', estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 100)] } }
    await assert.rejects(call('prepare_recipe', { name: 'R', servings: 1, ingredients: [bad] }), /Mystery powder does not state protein, carbohydrate, fat/)
    await assert.rejects(call('prepare_recipe', { name: 'R', servings: 1, ingredients: [{ ...bad, ref: { food_id: 1 } }] }), /exactly one of ref and estimate/i)
    assert.equal(await count('nutrition_drafts'), 0)
  })

  test('an estimated ingredient marks the recipe, and a meal of it, as an estimate', async () => {
    const guess = { name: 'Ghee (guess)', quantity: 1, unit: 'tbsp', grams: 14, estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 900), stated('protein_g', 0), stated('carbs_g', 0), stated('fat_g', 100)] } }
    const sure = { name: 'toor dal', quantity: 100, unit: 'g', ref: await dalRef() }
    const estimated = await call('prepare_recipe', { name: 'Guessy dal', servings: 2, ingredients: [sure, guess] })
    assert.equal(estimated.review.includes_estimates, true)
    const exact = await call('prepare_recipe', { name: 'Plain dal', servings: 2, ingredients: [sure] })
    assert.equal(exact.review.includes_estimates, false)
    const ids = [(await call('confirm_save', { draft_id: estimated.draft_id })).saved.food_id, (await call('confirm_save', { draft_id: exact.draft_id })).saved.food_id]

    const meals = []
    for (const food_id of ids) {
      // The candidate lookup carries the flag from the saved version's source.
      const found = await call('find_food', { name: food_id === ids[0] ? 'Guessy dal' : 'Plain dal', food_type: 'indian_dish' })
      assert.equal(found.candidates[0].ref.food_id, food_id)
      const own = (await byRef(h.db, { food_id }))!
      meals.push(await saveMeal(h.db, { type: 'lunch', at: new Date(), day: '2026-12-22', time_zone: 'UTC', items: [{ name: own.name, portion: { quantity: 1, unit: 'serving' }, facts: own.facts, source: own.source }] }))
    }
    assert.deepEqual(meals.map((m) => m.totals.has_estimates), [true, false])
    assert.equal(meals[0].items[0].source.includes_estimates, true)
  })
})
