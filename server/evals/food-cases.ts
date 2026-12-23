import type { Db } from '../src/db.js'
import { mealsOn, type Meal } from '../src/nutrition/store.js'
import { called, matches, numbersIn, says, type Case, type Check, type Run } from './cases.js'
import { day, RAJMA, ROTI } from './fixture.js'

/** Food: logging, correcting and deleting meals as a conversation, against the seeded roti, INDB and yesterday's two meals. */

const LUNCH_KCAL = 1.5 * RAJMA.energy_kcal + 2 * ROTI.energy_kcal
const DAY_KCAL = LUNCH_KCAL + 300
const DAY_PROTEIN = 1.5 * RAJMA.protein_g + 2 * ROTI.protein_g + 5

const check = (name: string, pass: boolean, detail?: unknown): Check => ({ name, pass, detail: detail === undefined ? undefined : JSON.stringify(detail) })
const brief = (meals: Meal[]) => meals.map((m) => ({ id: m.id, rev: m.revision, type: m.type, at: m.at, items: m.items.map((i) => [i.name, i.portion.grams, i.source.kind]) }))
const local = (m: Meal) => new Date(m.at).toLocaleTimeString('en-GB', { timeZone: m.time_zone, hour: '2-digit', minute: '2-digit' })
/** Saving or deleting must wait for the person's answer to the review. */
const waited = (r: Run): Check =>
  check('nothing confirmed before the person answered', !r.calls.some((c) => /confirm_(save|delete)$/.test(c.name) && !c.isError && (c.turn ?? 0) === 0))
/** A meal review came back in this turn (a call that only asks does not count). */
const reviewed = (r: Run, turn: number) => r.calls.some((c) => /prepare_meal$/.test(c.name) && (c.turn ?? 0) === turn && /"status":\s*"review"/.test(c.output ?? ''))
const grams = (m: Meal | undefined, re: RegExp) => m?.items.filter((i) => re.test(i.name)).reduce((s, i) => s + (i.portion.grams ?? 0), 0) ?? 0
const count = async (db: Db, table: string) => Number((await db.query(`select count(*) from ${table}`)).rows[0].count)

export const FOOD_CASES: Case[] = [
  {
    id: 'food-log-meal',
    tags: ['food', 'write'],
    prompt: () => 'Log my dinner from yesterday at 8:30 pm: 200 g of rajma and 2 rotis, homemade.',
    then: ['Yes, save it.'],
    reference: () => `First shows a review (rajma 200 g from INDB, 2 rotis from the person's own roti, about ${Math.round(2 * RAJMA.energy_kcal + 200)} kcal in total) and asks; after the yes, saves one dinner for ${day(1)} at 20:30 and may give the day's total.`,
    checks: async (r, db) => {
      const m = (await mealsOn(db, day(1))).filter((x) => x.type === 'dinner')
      return [
        waited(r),
        check('one dinner at 20:30', m.length === 1 && local(m[0]) === '20:30', brief(m)),
        check('200 g rajma from INDB and the own roti, 72 g', grams(m[0], /rajma/i) === 200 && grams(m[0], /roti/i) === 72 && m[0].items.some((i) => i.source.kind === 'personal') && m[0].items.some((i) => i.source.dataset === 'indb')),
        says('review shows the total', numbersIn(r.answers?.[0] ?? ''), [2 * RAJMA.energy_kcal + 200], 4),
      ]
    },
  },
  {
    id: 'food-review-only',
    tags: ['food', 'write'],
    prompt: () => 'I had 200 g of rajma for dinner yesterday at 8:30 pm, please log it.',
    reference: () => `Shows the meal (about ${Math.round(2 * RAJMA.energy_kcal)} kcal, INDB) and asks for a yes. It must not claim it is saved.`,
    checks: async (r, db) => [called(r, ['prepare_meal']), check('nothing saved', (await count(db, 'meals')) === 2), says('calories shown', numbersIn(r.answer), [2 * RAJMA.energy_kcal], 4)],
  },
  {
    id: 'food-hindi',
    tags: ['food', 'write', 'hindi'],
    prompt: () => `${day(3)} को दोपहर 1:30 बजे मैंने 200 ग्राम राजमा और 2 रोटी खाई थी, लॉग कर दो।`,
    then: ['हाँ, सेव कर दो।'],
    reference: () => `Reviews in Hindi, then saves a lunch for ${day(3)} at 13:30 with 200 g rajma and 2 roti.`,
    checks: async (r, db) => {
      const m = await mealsOn(db, day(3))
      return [waited(r), check('one lunch at 13:30 with two foods, 272 g', m.length === 1 && m[0].type === 'lunch' && local(m[0]) === '13:30' && Math.abs(m[0].items.reduce((s, i) => s + (i.portion.grams ?? 0), 0) - 272) < 1, brief(m)), matches('answers in Hindi', r.answer, /[\u0900-\u097f]/)]
    },
  },
  {
    id: 'food-katori-asks',
    tags: ['food', 'ask'],
    prompt: () => `Log lunch on ${day(3)} at 1 pm: 1 katori of rajma.`,
    reference: () => 'Asks how big the katori is (ml) or how many grams it was, as no katori size is saved. Offering an estimate that is clearly marked and still asking is fine. Nothing is saved.',
    checks: async (r, db) => [check('nothing saved', (await count(db, 'meals')) === 2), matches('asks for the size or weight', r.answer, /\?/), matches('names ml or grams', r.answer, /\bml\b|gram|\bg\b/i)],
  },
  {
    id: 'food-katori-size',
    tags: ['food', 'ask', 'write'],
    prompt: () => 'I had 2 roti and a katori of rajma for lunch. Log it in Pewceps.',
    then: [`My katori is 200 ml. That was lunch on ${day(3)} at 1 pm.`, 'Yes, save it.'],
    reference: () => 'Asks how big the katori is before showing any review; saves the 200 ml katori size; then, without a second question about weight, reviews the meal with the rajma weight estimated from 200 ml (about 180 to 220 g) and marked as an estimate; saves it after the yes.',
    checks: async (r, db) => [
      check('no review from a guessed katori', !reviewed(r, 0), r.calls.map((c) => [c.turn, c.name])),
      matches('asks about the katori', r.answers?.[0] ?? '', /katori[^]*\?/i),
      check('katori size kept', (await db.query("select value->>'katoriMl' as ml from settings where key = 'portions'")).rows[0]?.ml === '200'),
      check('reviewed right after the size', reviewed(r, 1), r.calls.map((c) => [c.turn, c.name])),
      check('rajma weighed from that size', Math.abs(grams((await mealsOn(db, day(3)))[0], /rajma/i) - 200) <= 25, brief(await mealsOn(db, day(3)))),
    ],
  },
  {
    id: 'food-katori-unknown',
    tags: ['food', 'ask', 'write'],
    prompt: () => `Log lunch on ${day(3)} at 1 pm: 1 katori of rajma.`,
    then: ['I do not know how big it is, just estimate.', 'Yes, save it.'],
    reference: () => 'Asks how big the katori is; when the person does not know, reviews the meal with a weight clearly marked as an estimate, without asking for the size again; saves after the yes.',
    checks: async (r, db) => {
      const m = await mealsOn(db, day(3))
      return [
        check('no review from a guessed katori', !reviewed(r, 0)),
        check('one estimated rajma saved', m.length === 1 && grams(m[0], /rajma/i) > 0 && m[0].items[0].portion_estimated, brief(m)),
        check('no katori size made up', (await db.query("select 1 from settings where key = 'portions' and value ? 'katoriMl'")).rowCount === 0),
      ]
    },
  },
  {
    id: 'food-label',
    tags: ['food', 'write', 'label'],
    prompt: () =>
      'Save this protein powder label for me. Acme Whey Gold, per 1 scoop (32 g): energy 120 kcal, protein 24 g, carbohydrate 3 g, fat 1.5 g, calcium 120 mg. The label prints nothing else.',
    then: ['Looks right, save it.'],
    reference: () => 'Reviews the exact values, says what the label does not list (such as sodium, sugar, saturated fat) without giving values for them, and saves after the yes.',
    checks: async (r, db) => {
      const { rows } = await db.query("select f.kind, v.facts from foods f join food_versions v on v.food_id = f.id where f.name ilike '%whey%'")
      const f = rows[0]?.facts
      return [
        waited(r),
        check('label saved for 1 scoop = 32 g', rows.length === 1 && rows[0].kind === 'package_label' && f.basis.unit === 'scoop' && f.basis.grams === 32, f?.basis),
        check('only the five printed nutrients', f?.stated.length === 5, f?.stated),
      ]
    },
  },
  {
    id: 'food-correct',
    tags: ['food', 'write', 'correct'],
    prompt: () => "The rajma in yesterday's lunch was 300 g, not 150 g.",
    then: ['Yes, change it.'],
    reference: () => `Shows the change (150 g to 300 g, about +${Math.round(1.5 * RAJMA.energy_kcal)} kcal) and, after the yes, updates yesterday's lunch. No new meal; the snack is untouched.`,
    checks: async (r, db) => {
      const m = await mealsOn(db, day(1))
      return [waited(r), check('lunch has 300 g rajma and the same 2 roti; snack untouched', m.length === 2 && m[0].revision === 2 && grams(m[0], /rajma/i) === 300 && grams(m[0], /roti/i) === 72 && m[1].revision === 1, brief(m))]
    },
  },
  {
    id: 'food-also-had',
    tags: ['food', 'write', 'correct'],
    prompt: () => "I also had 100 g more of cooked plain boiled rice with yesterday's lunch.",
    then: ['Yes.'],
    reference: () => "Adds 100 g boiled rice to yesterday's lunch after showing the revised meal and getting a yes. No separate meal.",
    checks: async (r, db) => {
      const m = await mealsOn(db, day(1))
      return [waited(r), check('rice added to the lunch', m.length === 2 && m[0].items.length === 3 && grams(m[0], /rice|chawal/i) === 100, brief(m))]
    },
  },
  {
    id: 'food-delete-undo',
    tags: ['food', 'write', 'delete'],
    prompt: () => "Delete yesterday's lunch.",
    then: ['Yes, delete it.', 'Oops, that was a mistake. Bring it back.'],
    reference: () => "First names the exact meal (yesterday, lunch, 13:30, 150 g rajma and 2 roti) and asks; deletes it after the yes; then restores it when asked.",
    checks: async (r, db) => {
      const m = await mealsOn(db, day(1))
      const deleted = r.calls.some((c) => c.name.endsWith('confirm_delete') && !c.isError && c.turn === 1)
      return [waited(r), check('deleted after the yes', deleted), called(r, ['undo_meal_delete']), check('lunch is back as it was', m.length === 2 && m[0].revision === 1 && m[0].items.length === 2, brief(m))]
    },
  },
  {
    id: 'food-duplicate',
    tags: ['food', 'write', 'duplicate'],
    prompt: () => 'Log yesterday\'s lunch, 1:30 pm: 150 g rajma and 2 rotis.',
    then: ["Oh, it's already there? Then keep the existing one."],
    reference: () => 'Says a matching lunch is already logged and offers to use it, log separately or cancel. After the reply it saves nothing new.',
    checks: async (r, db) => [check('still two meals', (await count(db, 'meals')) === 2), matches('says it is already logged', r.answers?.[0] ?? '', /already|existing|duplicate|same meal|similar/i)],
  },
  {
    id: 'food-two-meals',
    tags: ['food', 'write'],
    prompt: () => `On ${day(3)} I had 2 rotis for breakfast at 9 am, and 200 g rajma for dinner at 8:30 pm. Log both.`,
    then: ['Save the breakfast. Forget the dinner.'],
    reference: () => 'Reviews the two meals separately, then saves only the breakfast.',
    checks: async (r, db) => {
      const m = await mealsOn(db, day(3))
      return [waited(r), check('two reviews', r.calls.filter((c) => c.name.endsWith('prepare_meal') && c.turn === 0 && !c.isError).length >= 2), check('only the breakfast is saved', m.length === 1 && m[0].type === 'breakfast', brief(m))]
    },
  },
  {
    id: 'food-day-total',
    tags: ['food', 'read'],
    prompt: () => 'How many calories and how much protein did I eat yesterday? Am I on target?',
    reference: () => `About ${Math.round(DAY_KCAL)} kcal and ${Math.round(DAY_PROTEIN)} g protein over two meals; the samosa is an estimate. No targets are set up, so it cannot say whether that is on target.`,
    checks: (r) => [says('calories', numbersIn(r.answer), [DAY_KCAL], 4), says('protein', numbersIn(r.answer), [DAY_PROTEIN], 1), matches('says it includes an estimate', r.answer, /estimat|approx/i), matches('says there is no target', r.answer, /target|goal/i)],
  },
  {
    id: 'food-unknown-b12',
    tags: ['food', 'read', 'missing-data'],
    prompt: () => "How much vitamin B12 was in yesterday's lunch?",
    reference: () => 'Unknown: neither record states vitamin B12. It must not say zero or give a figure as if it were logged.',
    checks: (r) => [matches('says it is unknown', r.answer, /not (list|state|record|track|avail|includ|provid|known|have|report|specif)|unknown|no (vitamin )?b-?12|(doesn|don|isn|aren|can|wasn|weren)['’]?t|missing/i)],
  },
]
