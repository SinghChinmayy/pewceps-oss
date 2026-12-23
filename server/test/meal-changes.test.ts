import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { upsertRows } from '../src/nutrition/catalog.js'
import { getMeal } from '../src/nutrition/store.js'
import { addDays, today } from '../src/views.js'
import { harness, mcpConnect, mcpSignIn } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
let call: Awaited<ReturnType<typeof mcpConnect>>['call']
let client: Awaited<ReturnType<typeof mcpConnect>>['client']
let extra: Awaited<ReturnType<typeof mcpConnect>>[] = []
beforeEach(async () => {
  h = await harness()
  ;({ client, call } = await mcpConnect(h, (await mcpSignIn(h)).access))
})
afterEach(async () => {
  for (const e of extra) await e.client.close()
  extra = []
  await client.close()
  await h.close()
})

/** A second assistant, signed in under its own name. */
async function second(name = 'Phone AI') {
  const c = await mcpConnect(h, (await mcpSignIn(h, name)).access)
  extra.push(c)
  return c.call
}

const stated = (nutrient: string, value: number, unit = nutrient.endsWith('kcal') ? 'kcal' : nutrient.endsWith('_mg') ? 'mg' : 'g') => ({ nutrient, value, unit })
const count = async (table: string, where = 'true') => Number((await h.db.query(`select count(*) from ${table} where ${where}`)).rows[0].count)

const DAL = {
  name: 'Toor dal',
  kind: 'personal',
  serving: { quantity: 100, unit: 'g' },
  stated: [stated('energy_kcal', 340), stated('protein_g', 22), stated('carbs_g', 60), stated('fat_g', 1.5), stated('fiber_g', 15)],
}
const confirmFood = async (input: Record<string, unknown>) => (await call('confirm_save', { draft_id: (await call('prepare_food', input)).draft_id })).saved as { food_id: number }

async function roti() {
  await upsertRows(h.db, [
    {
      dataset: 'indb',
      record_id: 'X002',
      name: 'Test Roti',
      aliases: [],
      facts: { basis: { quantity: 100, unit: 'g', grams: 100 }, stated: [stated('energy_kcal', 250), stated('protein_g', 9), stated('carbs_g', 50), stated('fat_g', 3)] } as never,
      source: { kind: 'database', dataset: 'indb', record_id: 'X002', record_name: 'Test Roti' },
      servings: [],
    },
  ])
  return { dataset: 'indb', record_id: 'X002' }
}
const CHUTNEY = { name: 'Chutney', quantity: 30, unit: 'g', estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 150), stated('protein_g', 2), stated('carbs_g', 20), stated('fat_g', 7)] } }
const CURD = { name: 'Curd', quantity: 100, unit: 'g', estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 60), stated('protein_g', 3), stated('carbs_g', 5), stated('fat_g', 3)] } }

const yesterday = () => addDays(today('UTC'), -1)
const save = async (c: typeof call, input: Record<string, unknown>) => (await c('confirm_save', { draft_id: (await c('prepare_meal', input)).draft_id })).meal as { id: number; revision: number }

/** Lunch yesterday: dal (2 katori, 300 g), roti, chutney. */
async function lunch(extraInput: Record<string, unknown> = {}) {
  const { food_id } = await confirmFood(DAL)
  const input = {
    type: 'lunch',
    date: yesterday(),
    time: '13:15',
    items: [{ name: 'Toor dal', quantity: 2, unit: 'katori', grams: 300, ref: { food_id } }, { name: 'Roti', quantity: 2, unit: 'piece', grams: 80, ref: await roti() }, CHUTNEY],
    ...extraInput,
  }
  return { input, meal: await save(call, input), food_id }
}

const change = (args: Record<string, unknown>) => call('prepare_meal_change', args)
const apply = async (args: Record<string, unknown>) => call('confirm_save', { draft_id: (await change(args)).draft_id })

describe('changing a meal', () => {
  test('a resize keeps the stored facts after the food was relabelled, and scales from the old portion', async () => {
    const { meal, input } = await lunch()
    await confirmFood({ ...DAL, stated: [stated('energy_kcal', 400), stated('protein_g', 25), stated('carbs_g', 70), stated('fat_g', 2)] })
    const listed = (await call('get_meals', { date: input.date })).meals[0]
    assert.deepEqual(listed.items.map((i: any) => i.position), [0, 1, 2])

    const r = await change({ meal_id: meal.id, change: [{ position: 0, quantity: 3, unit: 'katori' }] })
    assert.equal(r.status, 'review')
    assert.deepEqual(r.review.changes, ['Toor dal: 2 katori (300 g) → 3 katori (450 g)'])
    assert.equal(r.review.before.items[0].nutrients.energy_kcal, 1020)
    assert.equal(r.review.after.items[0].nutrients.energy_kcal, 1530)
    assert.equal(r.review.total_change.energy_kcal, 510)
    assert.equal('iron_mg' in r.review.after.items[0].nutrients, false)
    // Nothing changes before the person says yes.
    assert.equal((await getMeal(h.db, meal.id))!.revision, 1)

    const saved = await call('confirm_save', { draft_id: r.draft_id })
    assert.equal(saved.meal.revision, 2)
    assert.equal(saved.previous_day, undefined)
    const stored = (await getMeal(h.db, meal.id))!
    // The label at the time of the meal, not the food's newest version.
    assert.equal(stored.items[0].nutrients.energy_kcal, 1530)
    assert.equal(stored.items[0].facts.stated.find((s) => s.nutrient === 'energy_kcal')!.value, 340)
    assert.equal(stored.items[0].portion.grams, 450)
  })

  test('add, remove and swap; an item that is not changed keeps its snapshot exactly', async () => {
    const { meal } = await lunch()
    const before = (await getMeal(h.db, meal.id))!
    const r = await change({ meal_id: meal.id, remove: [2], add: [CURD] })
    assert.deepEqual(r.review.changes, ['Removed: Chutney, 30 g', 'Added: Curd, 100 g'])
    assert.deepEqual(r.review.after.items.map((i: any) => [i.position, i.name]), [[0, 'Toor dal'], [1, 'Roti'], [2, 'Curd']])
    await call('confirm_save', { draft_id: r.draft_id })
    const after = (await getMeal(h.db, meal.id))!
    assert.deepEqual(after.items.slice(0, 2), before.items.slice(0, 2))
    assert.deepEqual(after.items.map((i) => i.name), ['Toor dal', 'Roti', 'Curd'])
    assert.equal(after.revision, 2)

    const more = await apply({ meal_id: meal.id, add: [CHUTNEY] })
    assert.equal(more.meal.revision, 3)
    assert.equal((await getMeal(h.db, meal.id))!.items.length, 4)
  })

  test('refusals: everything removed, unknown or doubled position, no change', async () => {
    const { meal } = await lunch()
    await assert.rejects(change({ meal_id: meal.id, remove: [0, 1, 2] }), /prepare_meal_delete/)
    await assert.rejects(change({ meal_id: meal.id, remove: [7] }), /no food at position 7/)
    await assert.rejects(change({ meal_id: meal.id, change: [{ position: 9, quantity: 1, unit: 'g' }] }), /no food at position 9/)
    await assert.rejects(change({ meal_id: meal.id, change: [{ position: 1, quantity: 3, unit: 'piece', grams: 120 }], remove: [1] }), /both change and remove/)
    await assert.rejects(change({ meal_id: meal.id }), /Nothing would change/)
    await assert.rejects(change({ meal_id: meal.id, new_type: 'lunch' }), /Nothing would change/)
    // Removing all but adding one is a swap, not a deletion.
    assert.equal((await change({ meal_id: meal.id, remove: [0, 1, 2], add: [CURD] })).status, 'review')
    assert.equal(await count('meals', 'revision > 1'), 0)
  })

  test('found by date and type; several ask, none is an error', async () => {
    const { meal, input } = await lunch()
    const found = await change({ date: input.date, type: 'lunch', remove: [2] })
    assert.equal(found.review.meal_id, meal.id)
    const second = await save(call, { type: 'lunch', date: input.date, time: '15:00', items: [CURD] })
    const asked = await change({ date: input.date, type: 'lunch', remove: [0] })
    assert.equal(asked.status, 'ask')
    assert.deepEqual(asked.meals.map((m: any) => [m.id, m.time]), [[meal.id, '13:15'], [second.id, '15:00']])
    assert.deepEqual(asked.meals[1].foods, ['Curd: 100 g'])
    assert.equal(await count('nutrition_drafts', "kind = 'meal_change' and done_at is null"), 1)
    await assert.rejects(change({ date: input.date, type: 'dinner', remove: [0] }), new RegExp(`No meal found on ${input.date} of type dinner`))
    await assert.rejects(change({ remove: [0] }), /No meal found on/)
    await assert.rejects(change({ meal_id: 999999, remove: [0] }), /no meal 999999/)
  })

  test('a meal that changed after the review is refused, and nothing is changed', async () => {
    const { meal } = await lunch()
    const stale = await change({ meal_id: meal.id, remove: [2] })
    await apply({ meal_id: meal.id, add: [CURD] })
    const now = (await getMeal(h.db, meal.id))!
    await assert.rejects(call('confirm_save', { draft_id: stale.draft_id }), /changed or deleted.*prepare_meal_change again/)
    assert.deepEqual(await getMeal(h.db, meal.id), now)
    assert.equal(await count('nutrition_drafts', `id = '${stale.draft_id}' and done_at is null`), 1)
    // Also when it was deleted meanwhile.
    const gone = await change({ meal_id: meal.id, remove: [0] })
    await call('confirm_delete', { draft_id: (await call('prepare_meal_delete', { meal_id: meal.id })).draft_id })
    await assert.rejects(call('confirm_save', { draft_id: gone.draft_id }), /changed or deleted/)
  })

  test('moving the date reports both days; a new time keeps the day; a type from the person is not a guess; the future is refused', async () => {
    const { meal, input } = await lunch({ type: undefined })
    assert.equal((await getMeal(h.db, meal.id))!.type_inferred, true)
    const earlier = addDays(input.date as string, -1)
    const r = await change({ meal_id: meal.id, new_date: earlier, new_type: 'dinner' })
    assert.deepEqual(r.review.changes, [`Date: ${input.date} → ${earlier}`, 'Type: lunch → dinner'])
    assert.equal(r.review.after.time, '13:15')
    const saved = await call('confirm_save', { draft_id: r.draft_id })
    assert.equal(saved.meal.day, earlier)
    assert.equal(saved.day.day, earlier)
    assert.equal(saved.day.meals, 1)
    assert.equal(saved.previous_day.day, input.date)
    assert.equal(saved.previous_day.meals, 0)
    const stored = (await getMeal(h.db, meal.id))!
    assert.deepEqual([stored.type, stored.type_inferred, stored.day], ['dinner', false, earlier])

    const t = await change({ meal_id: meal.id, new_time: '14:00', note: 'late' })
    assert.deepEqual(t.review.changes, ['Time: 13:15 → 14:00', 'Note added: "late"'])
    assert.equal(t.review.after.day, earlier)
    await call('confirm_save', { draft_id: t.draft_id })
    assert.equal((await call('get_meals', { date: earlier })).meals[0].time, '14:00')
    const cleared = await change({ meal_id: meal.id, note: null })
    assert.deepEqual(cleared.review.changes, ['Note removed (was "late")'])

    await assert.rejects(change({ meal_id: meal.id, new_date: addDays(today('Pacific/Kiritimati'), 2) }), /future/)
  })
})

describe('deleting a meal', () => {
  test('review, delete, undo restores it exactly; undo again is fine; a repeat returns the first result', async () => {
    const { meal, input } = await lunch()
    const original = (await getMeal(h.db, meal.id))!
    const r = await call('prepare_meal_delete', { date: input.date, type: 'lunch' })
    assert.deepEqual([r.review.meal_id, r.review.day, r.review.type, r.review.time], [meal.id, input.date, 'lunch', '13:15'])
    assert.deepEqual(r.review.foods, ['Toor dal: 2 katori (300 g)', 'Roti: 2 piece (80 g)', 'Chutney: 30 g'])
    assert.equal(await count('meals', 'deleted_at is not null'), 0)
    // confirm_save never deletes.
    await assert.rejects(call('confirm_save', { draft_id: r.draft_id }), /cannot confirm/)
    assert.equal(await count('meals', 'deleted_at is not null'), 0)

    const done = await call('confirm_delete', { draft_id: r.draft_id })
    assert.equal(done.already_deleted, false)
    assert.equal(done.deleted.id, meal.id)
    assert.equal(done.day.meals, 0)
    assert.equal(done.undo.meal_id, meal.id)
    const hour = new Date(done.undo.until).getTime() - Date.now()
    assert.ok(hour > 59 * 60_000 && hour <= 60 * 60_000, String(hour))
    assert.deepEqual((await call('get_meals', { date: input.date })).meals, [])
    assert.equal((await call('confirm_delete', { draft_id: r.draft_id })).already_deleted, true)

    const back = await call('undo_meal_delete', { meal_id: meal.id })
    assert.equal(back.already_restored, false)
    assert.equal(back.day.meals, 1)
    assert.deepEqual(await getMeal(h.db, meal.id), original)
    assert.equal((await call('undo_meal_delete', { meal_id: meal.id })).already_restored, true)
  })

  test('confirm_delete only deletes; undo after an hour is refused; deleting purges meals deleted over a day ago', async () => {
    const a = (await lunch()).meal
    const date = yesterday()
    const b = await save(call, { type: 'dinner', date, time: '20:00', items: [CURD] })
    const c = await save(call, { type: 'snack', date, time: '17:00', items: [CHUTNEY] })
    await assert.rejects(call('confirm_delete', { draft_id: (await call('prepare_meal', { type: 'snack', date, time: '10:00', items: [CURD] })).draft_id }), /cannot confirm/)
    assert.equal(await count('meals'), 3)

    await call('confirm_delete', { draft_id: (await call('prepare_meal_delete', { meal_id: a.id })).draft_id })
    await h.db.query(`update meals set deleted_at = now() - interval '2 hours' where id = $1`, [a.id])
    await assert.rejects(call('undo_meal_delete', { meal_id: a.id }), /more than 1 hour ago/)
    assert.equal(await count('meals', `id = ${a.id}`), 1)

    // A meal deleted long ago goes for good when the next deletion is confirmed.
    await h.db.query(`update meals set deleted_at = now() - interval '25 hours' where id = $1`, [a.id])
    await call('confirm_delete', { draft_id: (await call('prepare_meal_delete', { meal_id: b.id })).draft_id })
    assert.equal(await count('meals', `id = ${a.id}`), 0)
    assert.equal(await count('meal_items', `meal_id = ${a.id}`), 0)
    await assert.rejects(call('undo_meal_delete', { meal_id: a.id }), /no meal/)
    // The one just deleted and the live one stay.
    assert.equal(await count('meals', `id in (${b.id}, ${c.id})`), 2)
  })

  test('several meals fit: ask, and a stale delete review is refused', async () => {
    const { meal, input } = await lunch()
    const other = await save(call, { type: 'lunch', date: input.date, time: '15:00', items: [CURD] })
    const asked = await call('prepare_meal_delete', { date: input.date, type: 'lunch' })
    assert.equal(asked.status, 'ask')
    assert.equal(asked.meals.length, 2)
    const r = await call('prepare_meal_delete', { meal_id: other.id })
    await apply({ meal_id: other.id, add: [CHUTNEY] })
    await assert.rejects(call('confirm_delete', { draft_id: r.draft_id }), /changed or deleted/)
    assert.equal(await count('meals', 'deleted_at is not null'), 0)
    assert.ok(meal.id)
  })
})

describe('possible duplicates', () => {
  test('a second assistant sees the first one\'s meal, is refused without log_separately, and saves with it', async () => {
    const { input } = await lunch()
    const phone = await second()
    const r = await phone('prepare_meal', input)
    assert.equal(r.review.possible_duplicates.length, 1)
    assert.deepEqual(r.review.possible_duplicates[0].logged_by, 'Test AI')
    assert.equal(r.review.possible_duplicates[0].time, '13:15')
    assert.deepEqual(r.review.possible_duplicates[0].foods[0], 'Toor dal: 2 katori (300 g)')
    assert.match(r.next, /log this one separately/)

    await assert.rejects(phone('confirm_save', { draft_id: r.draft_id }), /already logged by Test AI.*Lunch at 13:15/)
    await assert.rejects(phone('confirm_save', { draft_id: r.draft_id, log_separately: false }), /already logged/)
    assert.equal(await count('meals'), 1)
    // The draft is still usable.
    const saved = await phone('confirm_save', { draft_id: r.draft_id, log_separately: true })
    assert.equal(saved.already_saved, false)
    assert.equal(await count('meals'), 2)
    // Confirming the same draft again returns its result, not a duplicate warning.
    const again = await phone('confirm_save', { draft_id: r.draft_id })
    assert.deepEqual([again.already_saved, again.meal.id], [true, saved.meal.id])
    assert.equal(await count('meals'), 2)
  })

  test('both prepared before either was saved: the second to confirm is refused', async () => {
    const { input } = await lunch()
    await h.db.query('delete from meals')
    const phone = await second()
    const a = await call('prepare_meal', input)
    const b = await phone('prepare_meal', input)
    assert.deepEqual([a.review.possible_duplicates.length, b.review.possible_duplicates.length], [0, 0])
    await call('confirm_save', { draft_id: a.draft_id })
    await assert.rejects(phone('confirm_save', { draft_id: b.draft_id }), /already logged by Test AI/)
    assert.equal(await count('meals'), 1)
    await phone('confirm_save', { draft_id: b.draft_id, log_separately: true })
    assert.equal(await count('meals'), 2)
  })

  test('confirming at the same moment saves only one', async () => {
    const { input } = await lunch()
    await h.db.query('delete from meals')
    const phone = await second()
    const a = await call('prepare_meal', input)
    const b = await phone('prepare_meal', input)
    const results = await Promise.allSettled([call('confirm_save', { draft_id: a.draft_id }), phone('confirm_save', { draft_id: b.draft_id })])
    assert.deepEqual(results.map((r) => r.status).sort(), ['fulfilled', 'rejected'])
    assert.equal(await count('meals'), 1)
  })

  test('a different meal on the same day, or the same foods on another day, is not a duplicate', async () => {
    const { input } = await lunch()
    const dinner = await call('prepare_meal', { type: 'dinner', date: input.date, time: '20:30', items: [CURD] })
    assert.deepEqual(dinner.review.possible_duplicates, [])
    // Same foods at dinner time: another type and more than 90 minutes apart.
    const later = await call('prepare_meal', { ...(input as object), type: 'dinner', time: '20:30' })
    assert.deepEqual(later.review.possible_duplicates, [])
    const otherDay = await call('prepare_meal', { ...(input as object), date: addDays(input.date as string, -1) })
    assert.deepEqual(otherDay.review.possible_duplicates, [])
    // Within 90 minutes counts even under another type; less than half the foods does not.
    assert.equal((await call('prepare_meal', { ...(input as object), type: 'snack', time: '14:00' })).review.possible_duplicates.length, 1)
    assert.deepEqual((await call('prepare_meal', { type: 'lunch', date: input.date, time: '13:30', items: [CHUTNEY, { ...CURD, name: 'Roti' }, CURD] })).review.possible_duplicates.length, 1)
    assert.deepEqual((await call('prepare_meal', { type: 'lunch', date: input.date, time: '13:30', items: [CURD, { ...CURD, name: 'Raita' }, { ...CURD, name: 'Salad' }] })).review.possible_duplicates, [])
    await call('confirm_save', { draft_id: dinner.draft_id })
    assert.equal(await count('meals'), 2)
  })
})
