import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { PREVIOUS_ANSWER } from '../src/workouts/ai-jobs.js'
import { checkGoals, goalSchema } from '../src/workouts/goal-check.js'
import { goalNumbers } from '../src/workouts/goal-rules.js'
import type { Answers } from '../src/workouts/preferences.js'

const TODAY = '2026-12-23'
const DATA = `## TODAY
{"today":"2026-12-23","twelve_weeks_on":"2027-03-17","one_year_on":"2027-12-22"}

## WEIGHT
{"kg":80,"as_of":"2026-12-23","basis":"newest value","trend_kg_per_week":null}

## TRAINING HISTORY: EXERCISES
["Bench Press (Barbell)",3,"2026-12-20",["60x8"]]`

const numbers = (kg: number | null, answers: Answers = { goal: 'general', heightCm: 175 }) =>
  goalNumbers({ today: TODAY, weights: kg === null ? [] : [{ day: TODAY, value: kg }], answers, mode: 'keep' })
// 80 kg keep at 175 cm: lose 12 weeks 75 to 77.5, year 68 to 77.5; gain 81 to 83, year 81 to 88; hold 79.5 to 80.5.
const N = numbers(80)

const good = (over: Record<string, unknown> = {}) => ({
  direction: 'lose',
  block_weight_kg: 76,
  year_weight_kg: 72,
  block_goal: 'Get to 76 kg by 17 March while keeping bench at 60 kg x 8',
  year_goal: 'Reach 72 kg by December, then hold it',
  why: 'You are 80 kg now. Going to 76 kg in 12 weeks is about 0.3 kg a week.',
  ...over,
})
/** An answer for these targets, with texts that use only them. */
const to = (direction: string, block: number, year: number, over: Record<string, unknown> = {}) =>
  good({ direction, block_weight_kg: block, year_weight_kg: year, block_goal: `Get to ${block} kg by 17 March`, year_goal: `Reach ${year} kg by December`, why: `You are 80 kg now.`, ...over })
const problems = (output: unknown, n = N, data = DATA) => {
  const r = checkGoals(output, n, data)
  assert.equal(r.ok, false, JSON.stringify(output))
  return r.ok ? [] : r.problems
}
const ok = (output: unknown, n = N, data = DATA) => {
  const r = checkGoals(output, n, data)
  assert.deepEqual(r.ok ? [] : r.problems, [])
  return r.ok ? r.result : null
}

describe('a good answer', () => {
  test('lose, gain, hold and no weight are accepted, as the person sees them', () => {
    assert.deepEqual(ok(good()), {
      direction: 'lose', blockWeightKg: 76, yearWeightKg: 72,
      blockGoal: 'Get to 76 kg by 17 March while keeping bench at 60 kg x 8', yearGoal: 'Reach 72 kg by December, then hold it',
      why: 'You are 80 kg now. Going to 76 kg in 12 weeks is about 0.3 kg a week.',
    })
    ok(good({ direction: 'gain', block_weight_kg: 82, year_weight_kg: 85, block_goal: 'Get to 82 kg by 17 March', year_goal: 'Reach 85 kg by December', why: 'Up 2 kg in 12 weeks is 0.2 kg a week. Then 3 kg more.' }))
    ok(good({ direction: 'hold', block_weight_kg: 80, year_weight_kg: 80.5, block_goal: 'Stay near 80 kg', year_goal: 'Stay at 80 kg', why: 'You are 80 kg now.' }))
    const none = numbers(null)
    ok(good({ block_weight_kg: null, year_weight_kg: null, block_goal: 'Train 3 times a week for 12 weeks', year_goal: 'Keep bench at 60 kg x 8', why: 'There is no weight yet, so the goals are about training.' }), none)
  })
  test('the schema has no $schema and names the fields', () => {
    const s = goalSchema() as { $schema?: string; required: string[]; properties: Record<string, unknown> }
    assert.equal(s.$schema, undefined)
    assert.deepEqual(Object.keys(s.properties), ['direction', 'block_weight_kg', 'year_weight_kg', 'block_goal', 'year_goal', 'why'])
    assert.equal(s.required.length, 6)
  })
})

describe('the schema', () => {
  test('is a problem each, worded with the field', () => {
    assert.match(problems(null).join(' '), /answer/)
    assert.ok(problems({}).some((p) => p.startsWith('direction:')))
    assert.ok(problems(good({ direction: 'shrink' })).some((p) => p.startsWith('direction:')))
    assert.ok(problems(good({ block_goal: 'x'.repeat(201) })).some((p) => p.startsWith('block_goal:')))
    assert.ok(problems(good({ why: 'x'.repeat(501) })).some((p) => p.startsWith('why:')))
    assert.ok(problems(good({ year_goal: '  ' })).some((p) => p.startsWith('year_goal:')))
    assert.ok(problems(good({ block_weight_kg: '76' })).some((p) => p.startsWith('block_weight_kg:')))
    ok(good({ block_goal: 'x'.repeat(200), why: 'y'.repeat(500) }))
  })
})

describe('the direction', () => {
  test('must be one that is allowed, and says so when the person fixed it', () => {
    const none = numbers(62, { goal: 'general', heightCm: 175 })
    assert.deepEqual(problems(good(), none), ['direction: "lose" is not allowed. Use "gain" or "hold".'])
    const fixed = numbers(80, { goal: 'aesthetics', weightDirection: 'gain', heightCm: 175 })
    assert.equal(problems(good(), fixed)[0], 'direction: "lose" is not allowed. Use "gain" (the person fixed their direction).')
    assert.equal(problems(good({ direction: 'hold' }), fixed)[0], 'direction: "hold" is not allowed. Use "gain" (the person fixed their direction).')
  })
})

describe('the target weights', () => {
  test('are inside the range of the direction, at the ends and not past them', () => {
    for (const w of [75, 77.5]) ok(to('lose', w, 70))
    for (const w of [68, 75]) ok(to('lose', 75, w))
    assert.deepEqual(problems(to('lose', 74.9, 70)), ['block_weight_kg: 74.9 kg is outside the range for lose in 12 weeks, 75 to 77.5 kg.'])
    assert.deepEqual(problems(to('lose', 77.6, 70)), ['block_weight_kg: 77.6 kg is outside the range for lose in 12 weeks, 75 to 77.5 kg.'])
    assert.deepEqual(problems(to('lose', 76, 67.9)), ['year_weight_kg: 67.9 kg is outside the range for lose in a year, 68 to 77.5 kg.'])
    // The range of the other direction is not the range of this one.
    assert.ok(problems(to('gain', 76, 72))[0].startsWith('block_weight_kg: 76 kg is outside the range for gain'))
  })
  test('are both null exactly when there is no weight', () => {
    const none = numbers(null)
    const text = { block_goal: 'Train 3 times a week', year_goal: 'Keep bench at 60 kg x 8', why: 'Train.' }
    assert.deepEqual(problems(good({ ...text, direction: 'lose' }), none), ['block_weight_kg: there is no weight, so use null.', 'year_weight_kg: there is no weight, so use null.'])
    assert.deepEqual(problems(good({ ...text, block_weight_kg: null }), N), ['block_weight_kg: give a weight in kg.'])
    assert.deepEqual(problems(good({ ...text, block_weight_kg: null, year_weight_kg: null }), N), ['block_weight_kg: give a weight in kg.', 'year_weight_kg: give a weight in kg.'])
  })
  test('the year is not beyond the 12 weeks in the wrong direction', () => {
    ok(to('lose', 76, 76))
    assert.deepEqual(problems(to('lose', 75, 76)), ['year_weight_kg: for lose the year target must not be above the 12-week target.'])
    ok(to('gain', 82, 82))
    ok(to('gain', 82, 85))
    assert.deepEqual(problems(to('gain', 83, 82)), ['year_weight_kg: for gain the year target must not be below the 12-week target.'])
    ok(to('hold', 80.5, 79.5))
    ok(to('hold', 79.5, 80.5))
  })
})

describe('the texts', () => {
  test('use only numbers from the data, the targets, amounts from them, dates and numbers up to 12', () => {
    ok(good({ why: 'You are 12 kg from a dozen. Lose 4 kg, which is 4.0 or 0.33 or 0.3 kg a week; then 4 kg more at 0.1 kg a week, 8 kg in all, 0.15 a week over the year.' }))
    // 80 is the weight now: in the data only as the range, but it is the number the check derives amounts from.
    const odd = problems(good({ why: 'You can lose 13 kg and 99 kg.', block_goal: 'Bench 62.5 kg x 8', year_goal: 'Reach 70 kg' }))
    assert.deepEqual(odd, [
      'block_goal: the numbers 62.5 are not in the data. Use only numbers from the message, your targets, the change to a target, the weekly pace, dates and numbers up to 12.',
      'year_goal: the numbers 70 are not in the data. Use only numbers from the message, your targets, the change to a target, the weekly pace, dates and numbers up to 12.',
      'why: the numbers 13, 99 are not in the data. Use only numbers from the message, your targets, the change to a target, the weekly pace, dates and numbers up to 12.',
    ])
    // Words count as numbers.
    assert.ok(problems(good({ why: 'About thirteen weeks.' }))[0].includes('13'))
    ok(good({ why: 'About twelve weeks.' }))
  })
  test('dates, the pace and the total are not rejected', () => {
    ok(good({ block_goal: 'Get to 76 kg by 17 March 2027', year_goal: 'Be at 72 kg on 22 December 2027, 8 kg down', why: 'It is 4 kg in 12 weeks: 0.33 kg a week, or 0.3, or about 0 per day.' }))
  })
  test('numbers in the earlier answer, sent back with the problems, are not data', () => {
    const data = `${DATA}\n${PREVIOUS_ANSWER}\n{"why":"You can lose 31 kg"}\n## PROBLEMS WITH IT\n- x`
    assert.ok(problems(good({ why: 'You can lose 31 kg' }), N, data)[0].includes('31'))
  })
  test('without a weight nothing is derived', () => {
    const none = numbers(null)
    const r = problems(good({ block_weight_kg: null, year_weight_kg: null, block_goal: 'Train', year_goal: 'Train', why: 'Lose 4 kg of the 80 kg.' }), none, 'no numbers here')
    assert.deepEqual(r.length, 1)
    assert.match(r[0], /^why: the numbers 80 are not in the data/)
  })
  test('no word about food, eating, calories, diets or fasting', () => {
    for (const word of ['calories', 'kcal', 'a diet', 'fasting', 'eat less', 'eating', 'dieting', 'macros', 'carbs', 'protein', 'a meal plan', 'starving', 'a detox']) {
      assert.ok(problems(good({ why: `Try ${word} to get there.` }))[0].startsWith('why: do not write about food'), word)
    }
    const p = problems(good({ block_goal: 'Cut calories', year_goal: 'No diet' }))
    assert.deepEqual(p, ['block_goal: do not write about food, eating, calories or diets ("calories").', 'year_goal: do not write about food, eating, calories or diets ("diet").'])
    // Fast progress, a cut and a meet are fine.
    ok(good({ why: 'A fast start, a steady cut and a good meet. Loses fat.' }))
  })
  test('plain text on one line', () => {
    assert.deepEqual(problems(good({ block_goal: 'Get to 76 kg\nthen stop' })), ['block_goal: use plain text on one line.'])
  })
  test('at most 12 problems are sent', () => {
    const many = good({ block_goal: 'a 51 b 52 c', year_goal: 'x', why: 'y', block_weight_kg: 1, year_weight_kg: 1 })
    assert.ok(problems(many).length <= 12)
  })
})
