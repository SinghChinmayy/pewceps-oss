import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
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

const stated = (nutrient: string, value: number, unit = nutrient.endsWith('kcal') ? 'kcal' : 'g') => ({ nutrient, value, unit })
const estimate = (name: string, quantity: number, unit: string, kcal: number, extra: Record<string, unknown> = {}) => ({
  name,
  quantity,
  unit,
  ...extra,
  estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', kcal), stated('protein_g', 5), stated('carbs_g', 20), stated('fat_g', 2)] },
})
const yesterday = () => addDays(today('UTC'), -1)
const meal = () => ({
  type_hint: 'lunch',
  date: yesterday(),
  time: '13:15',
  items: [estimate('Dal', 1, 'katori', 100, { grams: 150 }), estimate('Rice', 100, 'g', 130), estimate('Curd', 100, 'g', 60)],
})
const count = async (table: string, where = 'true') => Number((await h.db.query(`select count(*) from ${table} where ${where}`)).rows[0].count)

describe('revise_meal_review', () => {
  test('resizes a food, and the new review replaces the old: only the latest can be confirmed', async () => {
    const first = await call('prepare_meal', meal())
    assert.deepEqual(first.review.items.map((i: any) => i.position), [0, 1, 2])
    const r = await call('revise_meal_review', { draft_id: first.draft_id, change: [{ position: 0, quantity: 2, unit: 'katori' }] })
    assert.equal(r.status, 'review')
    assert.notEqual(r.draft_id, first.draft_id)
    // The food keeps its own facts; its old portion (1 katori = 150 g) is the serving.
    assert.equal(r.review.items[0].portion, '2 katori (300 g)')
    assert.equal(r.review.items[0].nutrients.energy_kcal, 300)
    assert.deepEqual(r.review.items[1], first.review.items[1])
    assert.equal(r.review.total.nutrients.energy_kcal, 490)
    // The same shape as prepare_meal's output.
    assert.deepEqual(Object.keys(r).sort(), Object.keys(first).sort())
    assert.deepEqual(Object.keys(r.review).sort(), Object.keys(first.review).sort())
    assert.deepEqual([r.review.type, r.review.type_inferred, r.review.time, r.review.time_inferred], ['lunch', true, '13:15', false])

    await assert.rejects(call('confirm_save', { draft_id: first.draft_id }), /unknown or has expired/)
    assert.equal(await count('nutrition_drafts', `id = '${first.draft_id}'`), 0)
    assert.equal(await count('meals'), 0)
    const saved = await call('confirm_save', { draft_id: r.draft_id })
    const stored = (await getMeal(h.db, saved.meal.id))!
    assert.equal(stored.items[0].portion.grams, 300)
    assert.equal(stored.items.length, 3)
  })

  test('removes foods, sets type, time and note; a new type is no longer a guess', async () => {
    const first = await call('prepare_meal', { ...meal(), note: 'office' })
    const r = await call('revise_meal_review', { draft_id: first.draft_id, remove: [1], type: 'dinner', time: '20:00', note: null })
    assert.deepEqual(r.review.items.map((i: any) => [i.position, i.name]), [[0, 'Dal'], [1, 'Curd']])
    assert.deepEqual([r.review.type, r.review.type_inferred, r.review.time, r.review.day, r.review.note], ['dinner', false, '20:00', yesterday(), null])
    const again = await call('revise_meal_review', { draft_id: r.draft_id, date: addDays(yesterday(), -1), note: 'late' })
    assert.deepEqual([again.review.day, again.review.time, again.review.type, again.review.note], [addDays(yesterday(), -1), '20:00', 'dinner', 'late'])
    const saved = await call('confirm_save', { draft_id: again.draft_id })
    assert.equal(saved.day.meals, 1)
    const stored = (await getMeal(h.db, saved.meal.id))!
    assert.deepEqual([stored.items.length, stored.note, stored.type_inferred, stored.day], [2, 'late', false, addDays(yesterday(), -1)])
  })

  test('an ask or an error leaves the old review confirmable', async () => {
    const first = await call('prepare_meal', meal())
    // A cup of dal has no known weight.
    const asked = await call('revise_meal_review', { draft_id: first.draft_id, change: [{ position: 0, quantity: 1, unit: 'cup' }] })
    assert.equal(asked.status, 'ask')
    assert.equal(asked.draft_id, undefined)
    await assert.rejects(call('revise_meal_review', { draft_id: first.draft_id, remove: [0, 1, 2] }), /every food/)
    await assert.rejects(call('revise_meal_review', { draft_id: first.draft_id, change: [{ position: 7, quantity: 1, unit: 'g' }] }), /no food at position 7/)
    await assert.rejects(call('revise_meal_review', { draft_id: first.draft_id, time: '13:15' }), /Nothing would change/)
    assert.equal(await count('nutrition_drafts', 'done_at is null'), 1)
    assert.equal((await call('confirm_save', { draft_id: first.draft_id })).already_saved, false)
  })

  test('an amount scaled from a guess is still a guess, until the person gives the weight', async () => {
    const guess = { name: 'Sabzi', quantity: 1, unit: 'katori', grams: 120, estimated: true, katori_unknown: true, estimate: { basis: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 90)] } }
    const first = await call('prepare_meal', { items: [guess] })
    const scaled = await call('revise_meal_review', { draft_id: first.draft_id, change: [{ position: 0, quantity: 2, unit: 'katori' }] })
    assert.deepEqual([scaled.review.items[0].grams, scaled.review.items[0].portion_estimated], [240, true])
    const weighed = await call('revise_meal_review', { draft_id: scaled.draft_id, change: [{ position: 0, quantity: 2, unit: 'katori', grams: 260 }] })
    assert.deepEqual([weighed.review.items[0].grams, weighed.review.items[0].portion_estimated], [260, false])
  })

  test('refuses another app, a saved review and an unknown one, readably', async () => {
    const first = await call('prepare_meal', meal())
    const other = await mcpConnect(h, (await mcpSignIn(h, 'Phone AI')).access)
    extra.push(other)
    await assert.rejects(other.call('revise_meal_review', { draft_id: first.draft_id, remove: [0] }), /prepared by another app/)
    await assert.rejects(call('revise_meal_review', { draft_id: 'nope', remove: [0] }), /unknown or has expired/)
    await call('confirm_save', { draft_id: first.draft_id })
    await assert.rejects(call('revise_meal_review', { draft_id: first.draft_id, remove: [0] }), /already saved/)
    const food = await call('prepare_food', { name: 'Ladoo', kind: 'personal', serving: { quantity: 100, unit: 'g' }, stated: [stated('energy_kcal', 400), stated('protein_g', 5), stated('carbs_g', 50), stated('fat_g', 20)] })
    await assert.rejects(call('revise_meal_review', { draft_id: food.draft_id, remove: [0] }), /kind \(food\)/)
  })
})

describe('the meal card', () => {
  test('the resource is listed with the MCP Apps type and the meal tools point at it', async () => {
    const { resources } = await client.listResources()
    const card = resources.find((r) => r.uri === 'ui://pewceps/meal-card.html')!
    assert.equal(card.mimeType, 'text/html;profile=mcp-app')
    const { contents } = await client.readResource({ uri: card.uri })
    assert.equal(contents[0].mimeType, 'text/html;profile=mcp-app')

    const tools = (await client.listTools()).tools
    const carded = tools.filter((t) => (t._meta as any)?.ui?.resourceUri === card.uri).map((t) => t.name)
    assert.deepEqual(carded.sort(), ['prepare_meal', 'prepare_meal_change', 'prepare_meal_delete', 'revise_meal_review'])
    for (const t of tools.filter((t) => carded.includes(t.name))) {
      const meta: any = t._meta
      assert.equal(meta['ui/resourceUri'], card.uri)
      assert.equal(meta['openai/outputTemplate'], card.uri)
      assert.equal(meta['openai/widgetAccessible'], true)
      assert.match(t.description!, /card/)
    }
  })

  test('the page loads nothing, writes no markup from data, and its script parses', async () => {
    const page = ((await client.readResource({ uri: 'ui://pewceps/meal-card.html' })).contents[0] as any).text as string
    assert.doesNotMatch(page, /innerHTML|outerHTML|insertAdjacentHTML|document\.write/)
    assert.doesNotMatch(page, /<script[^>]+src=|https?:\/\/|<link|@import|url\(|fetch\(|XMLHttpRequest|eval\(/)
    for (const word of ['ui/initialize', 'tools/call', 'ui/update-model-context', 'revise_meal_review', 'confirm_save', 'confirm_delete', 'undo_meal_delete', 'serverTools']) assert.match(page, new RegExp(word))
    assert.doesNotMatch(page, /confidence/i)
    const script = page.match(/<script>([\s\S]*)<\/script>/)![1]
    assert.doesNotThrow(() => new Function(script))
  })
})
