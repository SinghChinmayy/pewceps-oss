import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { addDays } from '../src/views.js'
import { bmiOf, fixedDirection, GOAL_RULES, goalNumbers, liftTrend, losingWeight, muscleChoice, muscleMode, newestWithin, waistChange, weightNow, weightTrend, type DayValue, type LiftDay, type MuscleInput } from '../src/workouts/goal-rules.js'
import { liftDay, muscleFor } from '../src/workouts/goal-facts.js'
import { isRelevant, FIELDS, type Answers } from '../src/workouts/preferences.js'

const TODAY = '2026-12-23'
const ago = (n: number) => addDays(TODAY, -n)
const pts = (...list: [number, number][]): DayValue[] => list.map(([n, value]) => ({ day: ago(n), value })).sort((a, b) => a.day.localeCompare(b.day))
const numbers = (kg: number, answers: Answers = { goal: 'general' }, mode: 'build' | 'keep' = 'keep') => goalNumbers({ today: TODAY, weights: pts([0, kg]), answers, mode })
const lose = (kg: number, answers: Answers, mode: 'build' | 'keep' = 'keep') => numbers(kg, answers, mode).courses!.lose

describe('weight now', () => {
  test('is the median of the days with a value in the last 14 days', () => {
    assert.deepEqual(weightNow(pts([13, 80], [6, 82], [0, 90]), TODAY), { kg: 82, asOf: TODAY, basis: 'median' })
    assert.deepEqual(weightNow(pts([5, 80], [2, 81]), TODAY), { kg: 80.5, asOf: ago(2), basis: 'median' })
    // The 14th day back is out: that value is only the newest one left.
    assert.deepEqual(weightNow(pts([14, 80]), TODAY), { kg: 80, asOf: ago(14), basis: 'latest' })
    assert.equal(weightNow(pts([14, 80], [13, 70]), TODAY)!.kg, 70)
  })
  test('falls back to the newest value of the last 60 days, with its date, and is none after that', () => {
    assert.deepEqual(weightNow(pts([59, 80.04], [30, 79.26], [20, 79]), TODAY), { kg: 79, asOf: ago(20), basis: 'latest' })
    assert.deepEqual(weightNow(pts([59, 80.04]), TODAY), { kg: 80, asOf: ago(59), basis: 'latest' })
    assert.equal(weightNow(pts([60, 80]), TODAY), null)
    assert.equal(weightNow([], TODAY), null)
    assert.equal(weightNow([{ day: addDays(TODAY, 1), value: 80 }], TODAY), null)
  })
})

describe('weight trend', () => {
  test('is kg a week by least squares over the last 28 days', () => {
    assert.equal(weightTrend(pts([14, 81], [10, 80.6], [5, 80.1], [0, 79.6]), TODAY), -0.7)
    // Noise: the line through the points, not the first and the last.
    assert.equal(weightTrend(pts([27, 80], [20, 81], [10, 79], [0, 80]), TODAY), -0.17)
    assert.equal(weightTrend(pts([27, 80], [20, 80], [10, 80], [0, 80]), TODAY), 0)
  })
  test('needs 4 days with a value, spanning 14 days, in the last 28', () => {
    assert.equal(weightTrend(pts([14, 81], [5, 80.1], [0, 79.6]), TODAY), null)
    assert.equal(weightTrend(pts([13, 81], [10, 80.6], [5, 80.1], [0, 79.6]), TODAY), null, 'a span of 13 days')
    assert.notEqual(weightTrend(pts([14, 81], [10, 80.6], [5, 80.1], [0, 79.6]), TODAY), null, 'a span of 14 days')
    assert.equal(weightTrend(pts([40, 90], [30, 85], [14, 81], [10, 80.6], [5, 80.1]), TODAY), null, 'older days do not count')
    assert.equal(weightTrend([], TODAY), null)
  })
})

describe('the other body numbers', () => {
  test('the newest value in a window, and the waist change', () => {
    assert.deepEqual(newestWithin(pts([10, 1], [200, 2]), TODAY, 180), { day: ago(10), value: 1 })
    assert.equal(newestWithin(pts([200, 2]), TODAY, 180), null)
    assert.deepEqual(newestWithin(pts([179, 2]), TODAY, 180), { day: ago(179), value: 2 })
    assert.equal(newestWithin(pts([180, 2]), TODAY, 180), null)
    assert.deepEqual(waistChange(pts([89, 90], [40, 89], [2, 87.5]), TODAY), { from: { day: ago(89), value: 90 }, to: { day: ago(2), value: 87.5 }, change: -2.5 })
    assert.equal(waistChange(pts([90, 90], [2, 87.5]), TODAY), null, 'the first is out of the 90 days, and one is not a change')
    assert.equal(waistChange(pts([27, 90], [0, 87.5]), TODAY), null, 'less than 28 days apart')
    assert.notEqual(waistChange(pts([28, 90], [0, 87.5]), TODAY), null)
    assert.equal(waistChange([], TODAY), null)
    assert.equal(bmiOf(80, 175), 26.1)
  })
})

describe('the ranges', () => {
  test('lose, keep muscle: 0.25% to 0.75% a week and at most 500 kcal a day below, for a middle person', () => {
    // 80 kg: the top is 0.45 kg a week (500 x 7 / 7700) and not 0.6, so at most 5.45 kg in 12 weeks; the least is 0.2 x 12.
    assert.deepEqual(lose(80, { goal: 'general', heightCm: 175 }), { block: { min: 75, max: 77.5 }, year: { min: 68, max: 77.5 } })
  })
  test('lose, build muscle: 0.1% to 0.4% a week and at most 250 kcal a day below', () => {
    // 80 kg: 0.32 a week by percent, 0.23 by calories: 2.73 kg in 12 weeks at most, 0.96 at least. At a year: 15% is 12 kg.
    assert.deepEqual(lose(80, { goal: 'general', heightCm: 175 }, 'build'), { block: { min: 77.5, max: 79 }, year: { min: 68.5, max: 79 } })
  })
  test('a light person is held by the percent pace, and by the cap on loss without a height', () => {
    // 60 kg keep: 0.45 a week by percent (5.4 kg), but without a height at most 6% (3.6 kg) in 12 weeks and 8% (4.8 kg) in a year.
    assert.deepEqual(lose(60, { goal: 'general' }), { block: { min: 56.5, max: 58 }, year: { min: 55.5, max: 58 } })
    assert.deepEqual(lose(60, { goal: 'general' }, 'build'), { block: { min: 57.5, max: 59 }, year: { min: 55.5, max: 59 } })
  })
  test('a very heavy person: the calorie limit wins over the percent pace, so the range does not empty', () => {
    // 200 kg keep: 0.75% is 1.5 a week, the limit is 0.4545. The bottom pace (0.5) is above it too, so both are the limit:
    // one weight, 194.545, which is no 0.1 value, so the tenth on the side of the weight now.
    assert.deepEqual(lose(200, { goal: 'general' })!.block, { min: 194.6, max: 194.6 })
    assert.deepEqual(lose(200, { goal: 'general' }, 'build')!.block, { min: 197.5, max: 197.5 })
    // The loss at a year is up to 52 weeks of the limit (23.6 kg), but at most 15% (30 kg) and the 8% of no height (16 kg).
    assert.deepEqual(lose(200, { goal: 'general' })!.year, { min: 184, max: 194.5 })
    assert.deepEqual(lose(200, { goal: 'general', heightCm: 160 }, 'build')!.year, { min: 188.5, max: 197.5 })
  })
  test('over weights and both modes a range is never empty, reversed, past the pace limits or off the grid', () => {
    for (const mode of ['build', 'keep'] as const) {
      for (const heightCm of [undefined, 150, 175, 200]) {
        for (let kg = 30; kg <= 300; kg += 0.7) {
          const n = numbers(Math.round(kg * 10) / 10, heightCm ? { goal: 'general', heightCm } : { goal: 'general' }, mode)
          const w = n.weight!.kg
          for (const [name, course] of Object.entries(n.courses!)) {
            if (!course) continue
            for (const r of [course.block, course.year]) {
              assert.ok(r.min <= r.max, `${name} ${w} ${mode}`)
              assert.ok(Math.abs(r.min * 10 - Math.round(r.min * 10)) < 1e-6 && Math.abs(r.max * 10 - Math.round(r.max * 10)) < 1e-6, 'tenths')
            }
            if (name === 'lose') {
              assert.ok(course.block.max < w && course.year.max < w, `${w} loses something`)
              // Calorie limit: the loss in 12 weeks is at most kcal x 7 / 7700 x 12, with a tenth for rounding.
              assert.ok(w - course.block.min <= (GOAL_RULES.lose[mode].kcal * 7 * 12) / GOAL_RULES.kcalPerKg + 0.1, `${w} ${mode} deficit`)
              assert.ok(course.year.min <= course.block.min)
            }
            if (name === 'gain') assert.ok(course.block.min > w && course.year.max >= course.block.max)
          }
        }
      }
    }
  })
  test('the floor (BMI 20) cuts part of the range, or all of it, and says so', () => {
    // 70 kg at 175 cm: the floor is 61.25 kg, so 8.75 kg room. The year (keep: 10.5 kg by 15%) is cut, the 12 weeks (5.45) not.
    assert.deepEqual(lose(70, { goal: 'general', heightCm: 175 }), { block: { min: 65, max: 67.5 }, year: { min: 61.5, max: 67.5 } })
    // 65 kg: room 3.75 kg, so the 12 weeks are cut as well (from 5.45 to 3.75); the least is 1.95.
    assert.deepEqual(lose(65, { goal: 'general', heightCm: 175 }), { block: { min: 61.5, max: 63 }, year: { min: 61.5, max: 63 } })
    // 62 kg: room 0.75 kg is less than the least (1.86).
    const n = numbers(62, { goal: 'general', heightCm: 175 })
    assert.equal(n.courses!.lose, null)
    assert.equal(n.reasons.lose, 'At your height, losing more is not a good idea.')
    assert.deepEqual(n.allowed, ['gain', 'hold'])
  })
  test('without a height the loss is capped (6% in 12 weeks, 8% in a year) and a note says adding it helps', () => {
    assert.ok(numbers(80).notes.includes('Adding your height in Preferences makes these ranges better.'))
    assert.ok(!numbers(80, { goal: 'general', heightCm: 175 }).notes.some((x) => x.includes('height')))
    // 100 kg keep: 6% is 6 kg (the limit gives 5.45), 8% is 8 kg.
    assert.deepEqual(lose(100, { goal: 'general' })!.year, { min: 92, max: 97 })
  })
  test('gain: 0.1% to 0.35% a week for 12 weeks, a year at most 10%, and never past BMI 30', () => {
    assert.deepEqual(numbers(80).courses!.gain, { block: { min: 81, max: 83 }, year: { min: 81, max: 88 } })
    // 88 kg at 175 cm: the ceiling is 91.875, so 3.875 kg room: the year is cut (8.8), the 12 weeks (3.7) not.
    assert.deepEqual(numbers(88, { goal: 'general', heightCm: 175 }).courses!.gain, { block: { min: 89.5, max: 91.5 }, year: { min: 89.5, max: 91.5 } })
    // A range left with no tenth of a kilo (BMI 30 at 150.06 cm is 67.554 kg, and 66.7 kg gains at least 0.8): the one next to it, on the side of the weight now.
    assert.deepEqual(numbers(66.7, { goal: 'general', heightCm: 150.06 }).courses!.gain!.block, { min: 67.5, max: 67.5 })
    const over = numbers(92, { goal: 'general', heightCm: 175 })
    assert.equal(over.courses!.gain, null)
    assert.equal(over.reasons.gain, 'At your height, gaining more is not a good idea.')
    assert.deepEqual(over.allowed, ['lose', 'hold'])
    // 90 kg at 175 cm: 1.875 kg room is less than the least gain of 1.08? No: it fits.
    assert.notEqual(numbers(90, { goal: 'general', heightCm: 175 }).courses!.gain, null)
    // 91 kg: 0.875 kg room, below the least of 1.09.
    assert.equal(numbers(91, { goal: 'general', heightCm: 175 }).courses!.gain, null)
  })
  test('hold: within 1% either way, rounded inward', () => {
    assert.deepEqual(numbers(80).courses!.hold, { block: { min: 79.5, max: 80.5 }, year: { min: 79.5, max: 80.5 } })
    // 10.2 kg: 10.098 to 10.302 holds no half kilo, so the range is in tenths. 33 kg holds only 33.
    assert.deepEqual(numbers(10.2).courses!.hold.block, { min: 10.1, max: 10.3 })
    assert.deepEqual(numbers(33).courses!.hold.block, { min: 33, max: 33 })
  })
  test('under 18 only holding is offered, even when the person fixed another direction', () => {
    const young = (answers: Answers) => numbers(60, { birthYear: 2010, ...answers })
    assert.deepEqual(young({ goal: 'general' }).allowed, ['hold'])
    assert.deepEqual(young({ goal: 'fat_loss' }).allowed, ['hold'])
    assert.deepEqual([young({ goal: 'general' }).courses!.lose, young({ goal: 'general' }).courses!.gain], [null, null])
    assert.ok(young({ goal: 'general' }).notes.includes('You may be under 18, so only holding your weight is suggested.'))
    assert.ok(!young({ goal: 'fat_loss' }).notes.includes('Adding your height in Preferences makes these ranges better.'))
    // Only the year is known: someone who turns 18 this year may still be 17.
    assert.deepEqual(numbers(60, { goal: 'general', birthYear: 2008 }).allowed, ['hold'])
    assert.deepEqual(numbers(60, { goal: 'general', birthYear: 2007 }).allowed, ['lose', 'gain', 'hold'])
    assert.deepEqual(goalNumbers({ today: TODAY, weights: [], answers: { goal: 'general', birthYear: 2010 }, mode: 'keep' }).allowed, ['hold'])
  })
  test('open: the planner may pick any direction that is available', () => {
    assert.deepEqual(numbers(80).allowed, ['lose', 'gain', 'hold'])
    assert.equal(numbers(80).fixed, null)
  })
  test('what the person fixed is the only direction, unless it is not available: then holding, with the reason', () => {
    assert.deepEqual(numbers(80, { goal: 'fat_loss' }).allowed, ['lose'])
    assert.deepEqual(numbers(80, { goal: 'aesthetics', weightDirection: 'gain' }).allowed, ['gain'])
    assert.deepEqual(numbers(80, { goal: 'aesthetics', weightDirection: 'hold' }).allowed, ['hold'])
    const thin = numbers(62, { goal: 'fat_loss', heightCm: 175 })
    assert.deepEqual([thin.fixed, thin.allowed], ['lose', ['hold']])
    assert.ok(thin.notes.includes('At your height, losing more is not a good idea.'))
    // Gaining with a fixed gain and a weight too high: the same.
    const high = numbers(92, { goal: 'aesthetics', weightDirection: 'gain', heightCm: 175 })
    assert.deepEqual(high.allowed, ['hold'])
    assert.ok(high.notes.includes('At your height, gaining more is not a good idea.'))
  })
  test('with no weight there are no ranges, a note, and every direction an adult may have', () => {
    const none = goalNumbers({ today: TODAY, weights: pts([61, 80]), answers: { goal: 'general' }, mode: 'keep' })
    assert.deepEqual([none.weight, none.courses, none.trend, none.allowed], [null, null, null, ['lose', 'gain', 'hold']])
    assert.deepEqual(none.notes, ['There is no weight from the last 60 days, so no weight target is set.'])
    assert.deepEqual(goalNumbers({ today: TODAY, weights: [], answers: { goal: 'fat_loss' }, mode: 'keep' }).allowed, ['lose'])
  })
  test('an old weight says its date, and the dates of the horizons are 12 and 52 weeks on', () => {
    const old = goalNumbers({ today: TODAY, weights: pts([30, 80]), answers: { goal: 'general' }, mode: 'keep' })
    assert.ok(old.notes.includes(`Your newest weight is from ${ago(30)}.`))
    assert.deepEqual([old.blockDate, old.yearDate], [addDays(TODAY, 84), addDays(TODAY, 364)])
    assert.equal(numbers(80).trend, null)
  })
})

describe('the direction the person fixed', () => {
  test('fat loss is losing, a look can fix any, and a stale answer under another goal is nothing', () => {
    assert.equal(fixedDirection({ goal: 'fat_loss' }), 'lose')
    assert.equal(fixedDirection({ goal: 'fat_loss', weightDirection: 'gain' }), 'lose')
    for (const d of ['gain', 'hold', 'lose'] as const) assert.equal(fixedDirection({ goal: 'aesthetics', weightDirection: d }), d)
    assert.equal(fixedDirection({ goal: 'aesthetics', weightDirection: 'auto' }), null)
    assert.equal(fixedDirection({ goal: 'aesthetics' }), null)
    assert.equal(fixedDirection({ goal: 'strength', weightDirection: 'lose' }), null)
    assert.equal(fixedDirection({}), null)
  })
  test('losing weight is when "Muscle while losing weight" applies, and the choice is auto when it does not', () => {
    assert.equal(losingWeight({ goal: 'fat_loss' }), true)
    assert.equal(losingWeight({ goal: 'aesthetics', weightDirection: 'lose' }), true)
    assert.equal(losingWeight({ goal: 'aesthetics', weightDirection: 'gain' }), false)
    assert.equal(losingWeight({ goal: 'aesthetics' }), false)
    assert.equal(losingWeight({ goal: 'strength', weightDirection: 'lose' }), false, 'a stale answer')
    assert.equal(muscleChoice({ goal: 'fat_loss' }), 'auto')
    assert.equal(muscleChoice({ goal: 'fat_loss', muscleWhileLosing: 'keep' }), 'keep')
    assert.equal(muscleChoice({ goal: 'strength', muscleWhileLosing: 'keep' }), 'auto')
    assert.equal(muscleChoice({ goal: 'aesthetics', weightDirection: 'lose', muscleWhileLosing: 'build' }), 'build')
    const field = FIELDS.find((f) => f.key === 'muscleWhileLosing')!
    assert.equal(isRelevant(field, { goal: 'aesthetics', weightDirection: 'lose' }), true)
  })
})

describe('build or keep muscle', () => {
  const input = (over: Partial<MuscleInput> = {}): MuscleInput => ({ choice: 'auto', experience: 'intermediate', sex: 'male', lifts: { exercises: 5, medianPct: 3 }, fat: { day: '2026-12-01', value: 18 }, bmi: 25, ...over })
  test('what the person picked wins over everything', () => {
    assert.deepEqual(muscleMode(input({ choice: 'keep', experience: 'new' })), { mode: 'keep', reason: 'You picked keep muscle.', chosen: true })
    assert.deepEqual(muscleMode(input({ choice: 'build', lifts: { exercises: 0, medianPct: 0 } })), { mode: 'build', reason: 'You picked build muscle.', chosen: true })
  })
  test('build for someone who has lifted under a year', () => {
    const r = muscleMode(input({ experience: 'new', lifts: { exercises: 0, medianPct: 0 }, fat: null, bmi: null, sex: undefined }))
    assert.deepEqual([r.mode, r.chosen], ['build', false])
    assert.match(r.reason, /under a year/)
  })
  test('build when the lifts go up and body fat is not low, and the reason names the facts', () => {
    const r = muscleMode(input())
    assert.equal(r.mode, 'build')
    assert.match(r.reason, /your best sets on 5 exercises are about 3% higher than in the 6 weeks before/)
    assert.match(r.reason, /and your body fat is 18% on 2026-12-01, which is not low, so building muscle is realistic\.$/)
  })
  test('lifts going up is at least 3 exercises and a median of +1%, exactly', () => {
    assert.equal(muscleMode(input({ lifts: { exercises: 3, medianPct: 1 } })).mode, 'build')
    assert.equal(muscleMode(input({ lifts: { exercises: 2, medianPct: 5 } })).mode, 'keep')
    assert.match(muscleMode(input({ lifts: { exercises: 2, medianPct: 5 } })).reason, /too few exercises can be compared with the 6 weeks before/)
    const said = (medianPct: number) => muscleMode(input({ lifts: { exercises: 4, medianPct } })).reason
    assert.match(said(2), /your best sets on 4 exercises are about 2% higher than in the 6 weeks before/)
    assert.match(said(-5.4), /are about 5.4% lower than in the 6 weeks before/)
    assert.match(said(0), /are the same as in the 6 weeks before/)
    const flat = muscleMode(input({ lifts: { exercises: 4, medianPct: 0.9 } }))
    assert.equal(flat.mode, 'keep')
    assert.match(flat.reason, /not clearly going up \(your best sets on 4 exercises are about 0.9% higher/)
  })
  test('body fat is low under 13% for a man and 21% for a woman, from a value at most as new as the rules say', () => {
    const fat = (value: number, sex: string) => muscleMode(input({ fat: { day: '2026-12-01', value }, sex }))
    assert.equal(fat(12.9, 'male').mode, 'keep')
    assert.equal(fat(13, 'male').mode, 'build')
    assert.equal(fat(20.9, 'female').mode, 'keep')
    assert.equal(fat(21, 'female').mode, 'build')
    assert.match(fat(12.9, 'male').reason, /^Keeping muscle is the safer aim: your lifts are going up \(.*\) but your body fat is 12.9% on 2026-12-01, which is low\.$/)
  })
  test('without a usable body fat or a sex it is the BMI: low under 23', () => {
    assert.equal(muscleMode(input({ fat: null, bmi: 22.9 })).mode, 'keep')
    assert.equal(muscleMode(input({ fat: null, bmi: 23 })).mode, 'build')
    assert.equal(muscleMode(input({ sex: undefined, bmi: 22 })).mode, 'keep')
    assert.equal(muscleMode(input({ sex: 'other', bmi: 24 })).mode, 'build')
    assert.match(muscleMode(input({ fat: null, bmi: 22 })).reason, /but your BMI is 22, which is low\.$/)
    assert.match(muscleMode(input({ fat: null, bmi: 25 })).reason, /and your BMI is 25, which is not low, so building/)
  })
  test('with neither body fat nor BMI it counts as low, so keep, and the reason says what is missing', () => {
    const r = muscleMode(input({ fat: null, bmi: null }))
    assert.equal(r.mode, 'keep')
    assert.match(r.reason, /but neither body fat nor your height and weight are known, so it counts as low\.$/)
  })
})

describe('lifts going up', () => {
  const day = (n: number, ...exercises: [string, [number | null, number | null, string?][], boolean?][]): LiftDay => ({
    day: ago(n),
    exercises: exercises.map(([key, sets, assisted]) => ({ key, assisted: assisted === true, sets: sets.map(([reps, weightKg, type]) => ({ type: type ?? 'normal', weightKg, reps, durationS: null })) })),
  })
  test('compares the best estimated max of the last 42 days with the 42 days before, for exercises done in both', () => {
    const days = [
      day(60, ['bench', [[8, 60]]], ['squat', [[5, 100]]], ['row', [[8, 50]]], ['only-before', [[8, 20]]]),
      day(50, ['bench', [[8, 50]]]),
      day(10, ['bench', [[8, 63]]], ['squat', [[5, 105]]], ['row', [[8, 50]]], ['only-now', [[8, 20]]]),
    ]
    // bench +5%, squat +5%, row 0%: median +5%; exercises in one window only are left out.
    assert.deepEqual(liftTrend(days, TODAY), { exercises: 3, medianPct: 5 })
    // Even count: the middle two are averaged (+5% and 0%).
    assert.deepEqual(liftTrend(days.slice(0, 3).map((d) => ({ ...d, exercises: d.exercises.filter((e) => e.key !== 'squat') })), TODAY), { exercises: 2, medianPct: 2.5 })
  })
  test('the windows are 42 days each, today included', () => {
    const edge = (recent: number, prior: number) => liftTrend([day(prior, ['a', [[10, 60]]]), day(recent, ['a', [[10, 66]]])], TODAY)
    assert.equal(edge(41, 42).exercises, 1)
    assert.equal(edge(42, 43).exercises, 0, 'day 42 is in the older window')
    assert.equal(edge(0, 83).exercises, 1)
    assert.equal(edge(0, 84).exercises, 0)
    assert.equal(edge(41, 42).medianPct, 10)
    // More than 20% in six weeks, either way, is another machine or another way of logging, not strength.
    const from100 = (kg: number) => liftTrend([day(50, ['a', [[10, 100]]]), day(5, ['a', [[10, kg]]])], TODAY)
    assert.deepEqual([120, 121, 80, 79].map((kg) => from100(kg).exercises), [1, 0, 1, 0])
  })
  test('warm-up and drop sets, timed sets, sets over 12 reps, no weight and assisted exercises say nothing', () => {
    const base = day(60, ['a', [[8, 60]]], ['b', [[8, 60]]], ['c', [[8, 60]]], ['d', [[8, 60]]], ['e', [[8, 60]]], ['f', [[8, 60]]], ['g', [[8, 60]], true])
    const now = day(
      5,
      ['a', [[8, 100, 'warmup']]],
      ['b', [[8, 100, 'dropset']]],
      ['c', [[13, 100]]],
      ['d', [[8, null]]],
      ['e', [[null, 100]]],
      ['f', [[8, 66]]],
      ['g', [[8, 100]], true],
    )
    now.exercises[0].sets.push({ type: 'normal', weightKg: 100, reps: 8, durationS: 30 })
    assert.deepEqual(liftTrend([base, now], TODAY), { exercises: 1, medianPct: 10 })
    assert.deepEqual(liftTrend([], TODAY), { exercises: 0, medianPct: 0 })
  })
})

describe('the lifts and body numbers as the rules read them', () => {
  const sets = [{ type: 'normal', weightKg: 60, reps: 8, durationS: null }]
  test('an exercise is told by its id, else its title; an assisted one by its type', () => {
    const types: Record<string, string | null> = { A: 'bodyweight_assisted_reps', B: 'weight_reps', C: null }
    const d = liftDay(TODAY, [{ id: 'A', title: 'Assisted Pull Up', sets }, { id: 'B', title: 'Bench', sets }, { id: 'C', title: 'Odd', sets }, { id: 'Z', title: 'Not in the list', sets }, { id: null, title: 'My Own Lift', sets }], (id) => types[id])
    assert.deepEqual(d.exercises.map((e) => [e.key, e.assisted]), [['A', true], ['B', false], ['C', false], ['Z', false], ['my own lift', false]])
  })
  test('a person with no answers and no data is a keeper: neither body fat nor BMI is known', () => {
    const r = muscleFor({}, TODAY, { weights: [], waist: [], fat: [] }, [])
    assert.deepEqual([r.mode, r.chosen], ['keep', false])
    assert.match(r.reason, /^Keeping muscle is the safer aim: your lifts are not clearly going up \(too few exercises.*\), and neither body fat nor your height and weight are known, so it counts as low\.$/)
  })
  test('body fat older than 180 days is not used, and BMI needs both a weight and a height', () => {
    const body = (fatAgo: number) => ({ weights: pts([1, 80]), waist: [], fat: pts([fatAgo, 18]) })
    const answers = { goal: 'fat_loss', sex: 'male', experience: 'advanced', heightCm: 180 }
    assert.match(muscleFor(answers, TODAY, body(179), []).reason, /and your body fat is 18% on .*, which is not low\.$/)
    // 80 kg at 180 cm is BMI 24.7: not low, so the old fat is not what the reason names.
    assert.match(muscleFor(answers, TODAY, body(200), []).reason, /and your BMI is 24.7, which is not low\.$/)
    assert.match(muscleFor({ goal: 'fat_loss', sex: 'male', experience: 'advanced' }, TODAY, body(200), []).reason, /neither body fat nor your height and weight are known/)
  })
})
