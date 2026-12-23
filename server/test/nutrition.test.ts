import assert from 'node:assert/strict'
import { after, before, describe, test } from 'node:test'
import { openDb } from '../src/db.js'
import { Amount, AmountError, Facts, ItemInput, snapshot, toCanonical, totals, per100, ratio } from '../src/nutrition/nutrients.js'
import { ConflictError, addFoodVersion, getMeal, latestFood, mealsOn, replaceItems, saveFood, saveMeal, setDeleted } from '../src/nutrition/store.js'
import { harness } from './helpers.js'

const label = { kind: 'package_label' as const }
const scoop = { quantity: 1, unit: 'scoop', grams: 32 }
// Protein and fat stated, fibre left blank on the label, sugar stated as 0.
const powderFacts = {
  basis: scoop,
  stated: [
    { nutrient: 'protein_g', value: 24, unit: 'g' },
    { nutrient: 'sugar_g', value: 0, unit: 'g' },
    { nutrient: 'sodium_mg', value: 0.2, unit: 'g' },
  ],
}
const item = (portion: object, over: object = {}) =>
  ItemInput.parse({ name: 'Whey', portion, facts: powderFacts, source: label, ...over })
const meal = (items: ReturnType<typeof item>[], over: object = {}) =>
  ({ type: 'snack' as const, at: new Date('2026-12-22T08:00:00Z'), day: '2026-12-22', time_zone: 'Asia/Kolkata', items, ...over })

describe('nutrition: pure rules', () => {
  test('a blank nutrient stays absent, a stated 0 stays 0', () => {
    const s = snapshot(item({ quantity: 1, unit: 'scoop' }))
    assert.equal('fiber_g' in s.nutrients, false)
    assert.equal(s.nutrients.sugar_g, 0)
    assert.equal('fiber_g' in s.per100!.nutrients, false)
    assert.equal(s.per100!.nutrients.sugar_g, 0)
    const t = totals([{ nutrients: s.nutrients, estimated: false }])
    assert.equal('fiber_g' in t.nutrients, false)
    assert.deepEqual(t.incomplete, [])
  })

  test('label 1 scoop = 32 g is kept verbatim and per 100 g is right', () => {
    const s = snapshot(item({ quantity: 1, unit: 'scoop' }))
    assert.deepEqual(s.facts.basis, scoop)
    assert.equal(s.per100!.unit, 'g')
    assert.equal(s.per100!.nutrients.protein_g, 75)
    assert.equal(s.per100!.nutrients.sodium_mg, 625)
  })

  test('portions of 48 g and of 1.5 scoops against it', () => {
    const a = snapshot(item({ quantity: 48, unit: 'g' }))
    assert.equal(a.portion.grams, 48)
    assert.equal(a.nutrients.protein_g, 36)
    const b = snapshot(item({ quantity: 1.5, unit: 'scoop' }))
    assert.equal(b.nutrients.protein_g, 36)
    assert.equal(ratio(b.portion, b.facts.basis), 1.5)
  })

  test('an ml portion against a grams-only basis is refused, naming both units', () => {
    const facts = { basis: { quantity: 100, unit: 'g' }, stated: [{ nutrient: 'protein_g', value: 3, unit: 'g' }] }
    assert.throws(
      () => snapshot(ItemInput.parse({ name: 'Milk', portion: { quantity: 200, unit: 'ml' }, facts, source: label })),
      (e) => e instanceof AmountError && /200 ml/.test(e.message) && /100 g/.test(e.message) && /weight|grams/.test(e.message),
    )
  })

  test('units: kJ, IU, bad unit, duplicate nutrient', () => {
    assert.ok(Math.abs(toCanonical({ nutrient: 'energy_kcal', value: 418.4, unit: 'kJ' }) - 100) < 1e-9)
    assert.equal(toCanonical({ nutrient: 'vitamin_d_ug', value: 400, unit: 'IU' }), 10)
    assert.equal(toCanonical({ nutrient: 'sodium_mg', value: 1, unit: 'g' }), 1000)
    const basis = { quantity: 100, unit: 'g' }
    const bad = (stated: object[]) => Facts.safeParse({ basis, stated }).success
    assert.equal(bad([{ nutrient: 'vitamin_a_ug', value: 5, unit: 'IU' }]), false)
    assert.equal(bad([{ nutrient: 'protein_g', value: 5, unit: 'kcal' }]), false)
    assert.equal(bad([{ nutrient: 'energy_kcal', value: 5, unit: 'g' }]), false)
    assert.equal(bad([{ nutrient: 'protein_g', value: 5, unit: 'oz' }]), false)
    assert.equal(bad([{ nutrient: 'protein_g', value: 5, unit: 'g' }, { nutrient: 'protein_g', value: 6, unit: 'g' }]), false)
    assert.equal(bad([]), false)
    assert.equal(bad([{ nutrient: 'protein_g', value: 5, unit: 'g' }]), true)
  })

  test('amounts fill grams and ml and refuse a contradiction', () => {
    assert.equal(Amount.parse({ quantity: 30, unit: 'g' }).grams, 30)
    assert.equal(Amount.parse({ quantity: 250, unit: 'ml' }).ml, 250)
    assert.equal(Amount.safeParse({ quantity: 30, unit: 'g', grams: 31 }).success, false)
    assert.equal(Amount.safeParse({ quantity: 0, unit: 'g' }).success, false)
    assert.equal(per100(Facts.parse({ basis: { quantity: 1, unit: 'cup', ml: 240 }, stated: [{ nutrient: 'fat_g', value: 12, unit: 'g' }] }))!.unit, 'ml')
  })

  test('totals list nutrients some items do not state', () => {
    const a = snapshot(item({ quantity: 32, unit: 'g' }))
    const b = snapshot(item({ quantity: 100, unit: 'g' }, { facts: { basis: { quantity: 100, unit: 'g' }, stated: [{ nutrient: 'fiber_g', value: 2, unit: 'g' }, { nutrient: 'protein_g', value: 1, unit: 'g' }] } }))
    const t = totals([{ nutrients: a.nutrients, estimated: false }, { nutrients: b.nutrients, estimated: true }])
    assert.deepEqual(t.incomplete.sort(), ['fiber_g', 'sodium_mg', 'sugar_g'])
    assert.equal(t.nutrients.protein_g, 25)
    assert.equal(t.has_estimates, true)
  })

  test('a snapshot shares nothing with its input', () => {
    const input = item({ quantity: 1, unit: 'scoop' })
    const s = snapshot(input)
    s.facts.stated[0].value = 999
    s.source.kind = 'estimate'
    assert.equal(input.facts.stated[0].value, 24)
    assert.equal(input.source.kind, 'package_label')
  })
})

describe('nutrition: storage', () => {
  let h: Awaited<ReturnType<typeof harness>>
  before(async () => { h = await harness() })
  after(async () => { await h.close() })

  test('a stored row keeps absent nutrients absent', async () => {
    const m = await saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' })]))
    const { rows } = await h.db.query('select nutrients, per100 from meal_items where meal_id = $1', [m.id])
    assert.equal('fiber_g' in rows[0].nutrients, false)
    assert.equal(rows[0].nutrients.sugar_g, 0)
    assert.equal('fiber_g' in rows[0].per100.nutrients, false)
    assert.equal('fiber_g' in m.totals.nutrients, false)
  })

  test('a new food version, even deleting the food, leaves an old meal as it was', async () => {
    const { food_id, version_id } = await saveFood(h.db, { kind: 'package_label', name: 'Whey', facts: powderFacts, source: label })
    const m = await saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' }, { source: { ...label, food_id, food_version_id: version_id } })]))
    const before = await getMeal(h.db, m.id)
    const v2 = await addFoodVersion(h.db, food_id, { ...powderFacts, stated: [{ nutrient: 'protein_g', value: 20, unit: 'g' }] }, label)
    assert.ok(v2 > version_id)
    assert.equal((await latestFood(h.db, food_id))!.version_id, v2)
    assert.deepEqual(await getMeal(h.db, m.id), before)
    await h.db.query('delete from food_versions')
    await h.db.query('delete from foods')
    assert.deepEqual(await getMeal(h.db, m.id), before)
  })

  test('meal_items and food_versions cannot be updated', async () => {
    const m = await saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' })]))
    await assert.rejects(h.db.query("update meal_items set name = 'x' where meal_id = $1", [m.id]), /cannot be updated/)
    const { version_id } = await saveFood(h.db, { kind: 'personal', name: 'Rice', facts: powderFacts, source: { kind: 'personal' } })
    await assert.rejects(h.db.query("update food_versions set facts = '{}' where id = $1", [version_id]), /cannot be updated/)
  })

  test('replaceItems: revision conflict, bad item changes nothing, success bumps revision', async () => {
    const m = await saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' })]))
    const before = await getMeal(h.db, m.id)
    await assert.rejects(replaceItems(h.db, m.id, 99, [item({ quantity: 2, unit: 'scoop' })]), ConflictError)
    await assert.rejects(replaceItems(h.db, 999999, 1, [item({ quantity: 2, unit: 'scoop' })]), ConflictError)
    await assert.rejects(replaceItems(h.db, m.id, m.revision, [item({ quantity: 2, unit: 'scoop' }), item({ quantity: 5, unit: 'ml' })]), AmountError)
    await assert.rejects(replaceItems(h.db, m.id, m.revision, [{ name: 'bad' } as never]))
    assert.deepEqual(await getMeal(h.db, m.id), before)
    const after = await replaceItems(h.db, m.id, m.revision, [item({ quantity: 2, unit: 'scoop' })])
    assert.equal(after.revision, m.revision + 1)
    assert.equal(after.items[0].nutrients.protein_g, 48)
    await setDeleted(h.db, m.id, true)
    await assert.rejects(replaceItems(h.db, m.id, after.revision, [item({ quantity: 1, unit: 'scoop' })]), ConflictError)
  })

  test('saveMeal needs an item and writes nothing when one is bad', async () => {
    const day = '2031-01-01'
    await assert.rejects(saveMeal(h.db, meal([], { day })))
    await assert.rejects(saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' }), item({ quantity: 5, unit: 'ml' })], { day })), AmountError)
    assert.deepEqual(await mealsOn(h.db, day), [])
  })

  test('delete then restore is exact', async () => {
    const day = '2030-05-05'
    const m = await saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' })], { day }))
    const before = await getMeal(h.db, m.id)
    assert.equal(await setDeleted(h.db, m.id, true), true)
    assert.equal(await getMeal(h.db, m.id), null)
    assert.deepEqual(await mealsOn(h.db, day), [])
    assert.equal(await setDeleted(h.db, m.id, true), false)
    assert.equal(await setDeleted(h.db, m.id, false), true)
    assert.deepEqual(await getMeal(h.db, m.id), before)
    assert.deepEqual(await mealsOn(h.db, day), [before])
  })

  test('openDb twice on the same database works', async () => {
    const url = (h.db as unknown as { options: { connectionString: string } }).options.connectionString
    const again = await openDb(url)
    await again.end()
    const m = await saveMeal(h.db, meal([item({ quantity: 1, unit: 'scoop' })]))
    assert.ok(await getMeal(h.db, m.id))
  })
})
