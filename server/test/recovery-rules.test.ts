import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { easeExercise } from '../src/workouts/recovery-ease.js'
import { duration, liftingFacts, median, RECOVERY_RULES, recovery, type RecoveryInput } from '../src/workouts/recovery-rules.js'
import type { DoneExercise, DoneSet, DoneWorkout, PlanExercise } from '../src/workouts/sets.js'

const nights = (hours: number, n = 7) => Array.from({ length: n }, () => hours)
/** Everything at the person's usual: 7 hours, a heart rate of 55, and lifting as usual. */
const usual = (over: { sleep?: Partial<RecoveryInput['sleep']>; heart?: Partial<RecoveryInput['heart']>; lifting?: Partial<RecoveryInput['lifting']> } = {}): RecoveryInput => ({
  sleep: { hours: 7, latest: null, usual: nights(7), ...over.sleep },
  heart: { night: 55, why: 'none', usual: nights(55), ...over.heart },
  lifting: { recent: 2, percents: [0, 0, 0], ...over.lifting },
})
const part = (r: ReturnType<typeof recovery>, id: string) => r.parts.find((p) => p.id === id)!

describe('the parts', () => {
  test('everything at the usual is 70, "usual", and a normal score', () => {
    const r = recovery(usual())
    assert.deepEqual(r.parts.map((p) => [p.id, p.value, p.effect]), [['sleep', 70, 'usual'], ['heart', 70, 'usual'], ['lifting', 70, 'usual']])
    assert.deepEqual([r.score, r.level], [70, 'normal'])
    assert.deepEqual(r.parts.map((p) => p.text), [
      'You slept 7 h, about the same as usual.',
      'Your overnight heart rate was 55, about the same as usual.',
      'Your last 2 workouts were about the same as usual.',
    ])
  })

  test('sleep: 15 points per hour more, 20 per hour less, between 0 and 100', () => {
    const sleep = (hours: number, usualHours = 7) => part(recovery(usual({ sleep: { hours, usual: nights(usualHours) } })), 'sleep')
    assert.equal(sleep(8).value, 85)
    assert.equal(sleep(7.5).value, 77.5)
    assert.equal(sleep(6.5).value, 60)
    assert.equal(sleep(12).value, 100)
    assert.equal(sleep(2).value, 0)
    assert.equal(sleep(7.0001).value! > 70, true, 'just more than usual')
    assert.equal(sleep(6.9999).value! < 70, true, 'just less than usual')
  })

  test('sleep: six hours or less is at most 50, also for someone who usually sleeps that little; more than six is not capped', () => {
    const sleep = (hours: number, usualHours: number) => part(recovery(usual({ sleep: { hours, usual: nights(usualHours) } })), 'sleep').value
    assert.equal(sleep(6, 6), 50, 'usual for them, still short')
    assert.equal(sleep(5.5, 5), 50)
    assert.equal(sleep(6, 7), 50, 'the cap is not below what the rule gives')
    assert.equal(sleep(5.5, 7), 40)
    assert.equal(sleep(6.0001, 6), 70.0015, 'just past six hours')
    assert.equal(sleep(6.5, 5), 92.5)
  })

  test('sleep: the sentence says the hours and the difference; under 15 minutes is "about the same"', () => {
    const text = (hours: number, usualHours = 7) => part(recovery(usual({ sleep: { hours, usual: nights(usualHours) } })), 'sleep').text
    assert.equal(text(5 + 10 / 60), 'You slept 5 h 10 min, 1 h 50 min less than usual.')
    assert.equal(text(8.5), 'You slept 8 h 30 min, 1 h 30 min more than usual.')
    assert.equal(text(7.25), 'You slept 7 h 15 min, 15 min more than usual.', '15 minutes is the first that is not "the same"')
    assert.equal(text(7.2), 'You slept 7 h 12 min, about the same as usual.')
    assert.equal(text(6.8), 'You slept 6 h 48 min, about the same as usual.')
    assert.equal(text(0.5, 1), 'You slept 30 min, 30 min less than usual.')
  })

  test('minutes are rounded before they are split, so there is never "1 h 60 min"', () => {
    assert.equal(duration(59.6 / 60), '1 h')
    assert.equal(duration(2 + 59.6 / 60), '3 h')
    assert.equal(duration(2 + 59.4 / 60), '2 h 59 min')
    assert.equal(duration(5 / 60), '5 min')
    assert.equal(duration(6), '6 h')
    assert.equal(part(recovery(usual({ sleep: { hours: 7 + 59.6 / 60, usual: nights(6) } })), 'sleep').text, 'You slept 8 h, 2 h more than usual.')
  })

  test('the usual is a real median: the middle of an even number of nights is the mean of the two', () => {
    assert.equal(median([3, 1, 2]), 2)
    assert.equal(median([4, 1, 3, 2]), 2.5)
    const r = recovery(usual({ sleep: { hours: 7, usual: [6, 6, 6, 8, 8, 8, 7, 7] } }))
    assert.equal(part(r, 'sleep').value, 70, 'the usual is 7')
  })

  test('sleep: it needs 7 nights to know the usual, and says how many it has', () => {
    const six = recovery(usual({ sleep: { usual: nights(7, 6) } }))
    assert.deepEqual([part(six, 'sleep').value, part(six, 'sleep').effect, part(six, 'sleep').text], [null, null, 'Needs 7 nights to know your usual. It has 6.'])
    assert.equal(part(recovery(usual({ sleep: { usual: nights(7, 7) } })), 'sleep').value, 70)
    assert.equal(part(recovery(usual({ sleep: { usual: [] } })), 'sleep').text, 'Needs 7 nights to know your usual. It has 0.')
  })

  test('sleep: no night that ended today says which night there is', () => {
    const late = part(recovery(usual({ sleep: { hours: null, latest: '2026-12-19' } })), 'sleep')
    assert.deepEqual([late.value, late.text], [null, 'No sleep for last night yet. The last night here is 19 Dec.'])
    assert.equal(part(recovery(usual({ sleep: { hours: null, latest: null } })), 'sleep').text, 'No sleep recorded yet.')
  })

  test('heart: 6 points per bpm above, 4 per bpm below, between 0 and 100', () => {
    const heart = (night: number) => part(recovery(usual({ heart: { night } })), 'heart').value
    assert.equal(heart(60), 40)
    assert.equal(heart(50), 90)
    assert.equal(heart(53.75), 75)
    assert.equal(heart(90), 0)
    assert.equal(heart(20), 100)
    assert.equal(heart(55.0001)! < 70, true)
    assert.equal(heart(54.9999)! > 70, true)
  })

  test('heart: the sentence has the rate and the rounded difference; 0 is "about the same"', () => {
    const text = (night: number, usualBpm = 55) => part(recovery(usual({ heart: { night, usual: nights(usualBpm) } })), 'heart').text
    assert.equal(text(57.4, 52), 'Your overnight heart rate was 57, 5 higher than usual.')
    assert.equal(text(52, 55), 'Your overnight heart rate was 52, 3 lower than usual.')
    assert.equal(text(55.4), 'Your overnight heart rate was 55, about the same as usual.')
    assert.equal(text(54.6), 'Your overnight heart rate was 55, about the same as usual.')
    assert.equal(text(55.6), 'Your overnight heart rate was 56, 1 higher than usual.')
  })

  test('heart: each reason it is missing, and 7 nights of its own to know the usual', () => {
    const why = (w: 'sleep' | 'none' | 'little') => part(recovery(usual({ heart: { night: null, why: w } })), 'heart').text
    assert.equal(why('sleep'), 'No sleep for last night yet, so there is no night to read your heart rate in.')
    assert.equal(why('none'), 'No heart-rate data for last night.')
    assert.equal(why('little'), 'Too little heart-rate data for last night. It needs readings for 50% of your sleep.')
    assert.equal(part(recovery(usual({ heart: { usual: nights(55, 6) } })), 'heart').text, 'Needs 7 nights of heart rate to know your usual. It has 6.')
    assert.equal(part(recovery(usual({ heart: { usual: nights(55, 7) } })), 'heart').value, 70)
  })

  test('lifting: 4 points per percent up, 5 per percent down, the median of the pairs', () => {
    const lifting = (percents: number[], recent = 2) => part(recovery(usual({ lifting: { recent, percents } })), 'lifting')
    assert.equal(lifting([-3, -3, -3]).value, 55)
    assert.equal(lifting([3, 3, 3]).value, 82)
    assert.equal(lifting([0, 0, 0]).value, 70)
    assert.equal(lifting([15, 15, 15]).value, 100, 'clamped at the top: 70 + 60 is 130')
    assert.equal(lifting([-15, -15, -15]).value, 0, 'clamped at the bottom: 70 - 75 is -5')
    assert.equal(lifting([-10, 1, 40]).value, 74, 'the median, not the mean: 1 percent')
    assert.equal(lifting([1, 2, 3, 4]).value, 80, 'an even number: the mean of the two in the middle, 2.5')
    assert.equal(lifting([-3, -3, -3]).text, 'Your last 2 workouts were 3% below your usual.')
    assert.equal(lifting([2, 2, 2], 1).text, 'Your last workout was 2% above your usual.')
    assert.equal(lifting([0.4, 0.4, 0.4]).text, 'Your last 2 workouts were about the same as usual.', 'the rounded difference is 0')
    assert.equal(lifting([-0.4, -0.4, -0.4]).text, 'Your last 2 workouts were about the same as usual.')
  })

  test('lifting: no workout, and too little history, say so', () => {
    const none = part(recovery(usual({ lifting: { recent: 0, percents: [] } })), 'lifting')
    assert.deepEqual([none.value, none.text], [null, 'No workout in the last 7 days.'])
    const few = part(recovery(usual({ lifting: { recent: 2, percents: [1, 2] } })), 'lifting')
    assert.deepEqual([few.value, few.text], [null, 'Too little lifting history to compare. Needs 3 exercises with 3 earlier workouts each. It has 2.'])
    assert.equal(part(recovery(usual({ lifting: { recent: 2, percents: [1, 2, 3] } })), 'lifting').value! > 70, true)
  })

  test('the effect: under 65 lowers, 65 to 75 is usual, over 75 raises', () => {
    const effect = (percent: number) => part(recovery(usual({ lifting: { percents: [percent, percent, percent] } })), 'lifting')
    assert.deepEqual([effect(-1.02).value! < 65, effect(-1.02).effect], [true, 'lower'])
    assert.deepEqual([effect(-1).value, effect(-1).effect], [65, 'usual'])
    assert.deepEqual([effect(1.25).value, effect(1.25).effect], [75, 'usual'])
    assert.deepEqual([effect(1.26).value! > 75, effect(1.26).effect], [true, 'higher'])
  })
})

describe('the score', () => {
  test('a weighted mean of the parts there are: 40, 30 and 30, rescaled when one is missing', () => {
    const r = recovery(usual({ sleep: { hours: 8 }, heart: { night: 60 }, lifting: { percents: [3, 3, 3] } }))
    // sleep 85, heart 40, lifting 82: (40 x 85 + 30 x 40 + 30 x 82) / 100
    assert.equal(r.score, Math.round((40 * 85 + 30 * 40 + 30 * 82) / 100))
    const noSleep = recovery(usual({ sleep: { hours: null }, heart: { night: 60 } }))
    assert.equal(noSleep.score, Math.round((30 * 40 + 30 * 70) / 60), 'heart and lifting, each half')
    const noHeart = recovery(usual({ sleep: { hours: 8 }, heart: { night: null } }))
    assert.equal(noHeart.score, Math.round((40 * 85 + 30 * 70) / 70))
    const noLifting = recovery(usual({ sleep: { hours: 8 }, heart: { night: 60 }, lifting: { recent: 0 } }))
    assert.equal(noLifting.score, Math.round((40 * 85 + 30 * 40) / 70))
  })

  test('it needs two parts, and one of them sleep or heart: lifting alone says nothing about today', () => {
    const only = (...keep: string[]) =>
      recovery({
        sleep: keep.includes('sleep') ? usual().sleep : { hours: null, latest: null, usual: [] },
        heart: keep.includes('heart') ? usual().heart : { night: null, why: 'none', usual: [] },
        lifting: keep.includes('lifting') ? usual().lifting : { recent: 0, percents: [] },
      })
    assert.deepEqual([only('sleep').score, only('sleep').level], [null, null])
    assert.equal(only('heart').score, null)
    assert.equal(only('lifting').score, null)
    assert.equal(only().score, null)
    for (const pair of [['sleep', 'heart'], ['sleep', 'lifting'], ['heart', 'lifting']]) assert.equal(only(...pair).score, 70, pair.join(' and '))
    assert.deepEqual(only('lifting').parts.map((p) => p.id), ['lifting', 'sleep', 'heart'], 'the parts are listed even with no score, the missing ones last')
  })

  test('49 is low, 50 is normal, 84 is normal, 85 is high', () => {
    // Sleep and lifting at the same part: the score is that part.
    const at = (hoursLess: number, percent: number) => recovery({ sleep: { hours: 8 - hoursLess, latest: null, usual: nights(8) }, heart: { night: null, why: 'none', usual: [] }, lifting: { recent: 2, percents: [percent, percent, percent] } })
    assert.deepEqual([at(1, -4).score, at(1, -4).level], [50, 'normal'])
    assert.deepEqual([at(1.05, -4.2).score, at(1.05, -4.2).level], [49, 'low'])
    const high = (hoursMore: number, percent: number) => recovery({ sleep: { hours: 7 + hoursMore, latest: null, usual: nights(7) }, heart: { night: null, why: 'none', usual: [] }, lifting: { recent: 2, percents: [percent, percent, percent] } })
    assert.deepEqual([high(1, 3.75).score, high(1, 3.75).level], [85, 'high'])
    assert.deepEqual([high(14 / 15, 3.5).score, high(14 / 15, 3.5).level], [84, 'normal'])
    assert.equal(RECOVERY_RULES.low, 50)
  })

  test('the part that pulls the score down most is first, the ones that raise it last, the missing ones after them', () => {
    // sleep 60 (pulls 40 x 10), heart 40 (30 x 30), lifting 82 (raises)
    const all = recovery(usual({ sleep: { hours: 6.5 }, heart: { night: 60 }, lifting: { percents: [3, 3, 3] } }))
    assert.deepEqual(all.parts.map((p) => p.id), ['heart', 'sleep', 'lifting'])
    const noSleep = recovery(usual({ sleep: { hours: null }, heart: { night: 60 }, lifting: { percents: [3, 3, 3] } }))
    assert.deepEqual(noSleep.parts.map((p) => p.id), ['heart', 'lifting', 'sleep'])
    assert.deepEqual(recovery(usual()).parts.map((p) => p.id), ['sleep', 'heart', 'lifting'], 'ties keep this order')
    assert.deepEqual(recovery(usual({ sleep: { hours: null }, heart: { night: null }, lifting: { recent: 0 } })).parts.map((p) => p.id), ['sleep', 'heart', 'lifting'])
  })
})

// ---- Lifting ----

const DAY = '2026-03-02'
const at = (day: string) => Date.parse(`${day}T09:00:00Z`)
const addDay = (day: string, n: number) => new Date(Date.parse(`${day}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10)
const set = (reps: number | null, weightKg: number | null, type = 'normal', durationS: number | null = null): DoneSet => ({ type, weightKg, reps, durationS })
const lift = (id: string, ago: number, exercises: [string, DoneSet[]][]): DoneWorkout => {
  const day = addDay(DAY, -ago)
  return { sourceId: 1, id, title: id, day, at: at(day), exercises: exercises.map(([k, sets]): DoneExercise => ({ exerciseId: k, title: k, sets })) }
}
const NOTHING = { left: () => false, assisted: () => false }
const percents = (workouts: DoneWorkout[], extra: Partial<Parameters<typeof liftingFacts>[0]> = {}) => liftingFacts({ workouts, day: DAY, ...NOTHING, ...extra })
/** Six earlier workouts of three lifts at 100 kg for 5, a week apart, then two recent ones. */
const history = () => [60, 53, 46, 39, 32, 25].map((ago, i) => lift(`old${i}`, ago, [['A', [set(5, 100)]], ['B', [set(5, 100)]], ['C', [set(5, 100)]]]))
const near = (a: number, b: number) => assert.ok(Math.abs(a - b) < 1e-9, `${a} is not ${b}`)

describe('lifting against the person\'s usual', () => {
  test('the last two workouts of the last 7 days, each lift against the median of its best in the 56 days before', () => {
    const recent = [lift('r1', 5, [['A', [set(5, 105)]], ['B', [set(5, 100)]], ['C', [set(5, 95)]]]), lift('r2', 2, [['A', [set(5, 110)]]])]
    const r = percents([...history(), ...recent])
    assert.equal(r.recent, 2)
    // r1: A +5%, B 0%, C -5%; r2: A +10% (earlier workouts are the six old ones and r1's A at 105: the median is still 100).
    assert.equal(r.percents.length, 4)
    near(r.percents[0], 5)
    near(r.percents[1], 0)
    near(r.percents[2], -5)
    near(r.percents[3], 10)
  })

  test('a lift needs 3 earlier workouts to be compared; with 2, or with some further than 56 days back, it is not', () => {
    const two = [lift('o1', 20, [['A', [set(5, 100)]]]), lift('o2', 10, [['A', [set(5, 100)]]]), lift('r', 3, [['A', [set(5, 110)]]])]
    assert.deepEqual(percents(two), { recent: 1, percents: [] })
    const old = lift('o0', 57 + 3, [['A', [set(5, 100)]]])
    assert.deepEqual(percents([old, ...two]).percents, [], '57 days before the recent workout is outside the 56')
    const edge = lift('o0', 56 + 3, [['A', [set(5, 100)]]])
    assert.equal(percents([edge, ...two]).percents.length, 1, 'exactly 56 days before the recent workout counts')
  })

  test('a percent is at most 15 either way', () => {
    const r = percents([...history(), lift('up', 3, [['A', [set(5, 200)]]]), lift('down', 1, [['B', [set(5, 20)]]])])
    assert.deepEqual(r.percents.map(Math.round), [15, -15])
  })

  test('only working sets with weight and reps, not timed, of 12 reps or fewer, not assisted', () => {
    const base = history()
    const best = (sets: DoneSet[], extra: Partial<Parameters<typeof liftingFacts>[0]> = {}) => percents([...base, lift('r', 2, [['A', sets]])], extra).percents
    near(best([set(5, 105)])[0], 5)
    assert.deepEqual(best([set(5, 150, 'warmup'), set(5, 150, 'dropset')]), [], 'warm-up and drop sets are not counted')
    assert.deepEqual(best([set(13, 100), set(20, 50)]), [], '13 reps or more say nothing about strength')
    near(best([set(12, 90)])[0], (126 / (100 * (1 + 5 / 30)) - 1) * 100)
    assert.deepEqual(best([set(null, 100), set(5, null), set(0, 100), set(5, 0)]), [], 'no reps or no weight')
    assert.deepEqual(best([set(5, 100, 'normal', 30)]), [], 'timed')
    assert.deepEqual(best([set(5, 105)], { assisted: (x) => x.exerciseId === 'A' }), [], 'assisted')
    near(best([set(5, 120, 'warmup'), set(5, 105)])[0], 5)
  })

  test('a lift done in two places of one workout is one lift with the best of both', () => {
    const two = lift('r', 2, [['A', [set(5, 100)]], ['A', [set(5, 105)]]])
    assert.equal(percents([...history(), two]).percents.length, 1)
    near(percents([...history(), two]).percents[0], 5)
  })

  test('a workout today or later is never looked at, and one more than 7 days ago is only history', () => {
    const base = history()
    assert.deepEqual(percents([...base, lift('today', 0, [['A', [set(5, 130)]]])]), { recent: 0, percents: [] })
    assert.deepEqual(percents([...base, lift('later', -2, [['A', [set(5, 130)]]])]), { recent: 0, percents: [] })
    assert.deepEqual(percents([...base, lift('week', 7, [['A', [set(5, 130)]]])]).recent, 1, '7 days before is still in the last 7 days')
    assert.deepEqual(percents([...base, lift('old', 8, [['A', [set(5, 130)]]])]).recent, 0)
    const older = percents([...base, lift('old', 8, [['A', [set(5, 130)]]]), lift('r', 1, [['A', [set(5, 100)]]])])
    assert.deepEqual([older.recent, older.percents.length], [1, 1], 'the workout 8 days ago is part of the usual')
    // Nothing in the last 7 days.
    assert.deepEqual(percents(base), { recent: 0, percents: [] })
    assert.deepEqual(percents([]), { recent: 0, percents: [] })
  })

  test('only the last two workouts count', () => {
    const r = percents([...history(), lift('a', 6, [['A', [set(5, 105)]]]), lift('b', 4, [['A', [set(5, 105)]]]), lift('c', 2, [['A', [set(5, 105)]]])])
    assert.equal(r.recent, 2)
    assert.equal(r.percents.length, 2)
  })

  test('what says nothing is left out, as recent and as baseline', () => {
    const base = history()
    const r = lift('r', 2, [['A', [set(5, 105)]]])
    assert.equal(percents([...base, r]).percents.length, 1)
    assert.deepEqual(percents([...base, r], { left: (w) => w.id === 'r' }).percents, [], 'the recent one')
    assert.deepEqual(percents([...base, r], { left: (w, x) => w.id === 'r' && x.exerciseId === 'A' }).percents, [])
    assert.deepEqual(percents([...base, r], { left: (w) => ['old0', 'old1', 'old2', 'old3'].includes(w.id) }).percents, [], 'baseline workouts: 2 are left, not enough')
    assert.equal(percents([...base, r], { left: (w) => ['old0', 'old1', 'old2'].includes(w.id) }).percents.length, 1, '3 are left')
    assert.equal(percents([...base, r], { left: (_, x) => x.exerciseId === 'B' }).percents.length, 1, 'another exercise')
  })
})

// ---- What easier asks ----

describe('making an exercise easier', () => {
  const ex = (extra: Partial<PlanExercise> = {}): PlanExercise => ({ name: 'Bench', exercise_id: 'B1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 60, ...extra })
  const target = { weight_kg: 60, reps_min: 8, reps_max: 10, reps_goal: 9 }

  test('weighted: a third fewer sets, 5% lighter rounded down to the step, reps stay, no aim above the lowest rep', () => {
    const e = easeExercise(ex(), target, 2.5, false, false)!
    assert.deepEqual(e.sets, 2)
    assert.deepEqual(e.target, { weight_kg: 55, reps_min: 8, reps_max: 10, reps_goal: 8 })
    assert.deepEqual(e.was, { sets: 3, target })
  })

  test('the sets are a third fewer, rounded, at least one', () => {
    const sets = (n: number) => easeExercise(ex({ sets: n }), target, 2.5, false, false)!.sets
    assert.deepEqual([1, 2, 3, 4, 5, 6, 9].map(sets), [1, 1, 2, 3, 3, 4, 6])
  })

  test('a weight goes down at least one step, but stays when that would take off more than a tenth', () => {
    const weight = (w: number, step: number) => easeExercise(ex({ sets: 1 }), { ...target, weight_kg: w }, step, false, false)?.target.weight_kg
    assert.equal(weight(2.5, 2.5), 2.5, 'the smallest weight stays')
    assert.equal(weight(10, 2.5), 10, 'a quarter less is not slightly lighter')
    assert.equal(weight(22.5, 2.5), 22.5, 'just over a tenth')
    assert.equal(weight(25, 2.5), 22.5, 'exactly a tenth')
    assert.equal(weight(30, 5), 30)
    assert.equal(weight(20, 1), 19)
    assert.equal(weight(100, 1.25), 95)
    assert.equal(weight(61, 2.5), 57.5)
  })

  test('with one set and the smallest weight, only the aim can change; with no aim above the lowest rep nothing does', () => {
    const smallest = { weight_kg: 2.5, reps_min: 8, reps_max: 10, reps_goal: 8 }
    assert.equal(easeExercise(ex({ sets: 1, weight_kg: 2.5 }), smallest, 2.5, false, false), null)
    const aim = easeExercise(ex({ sets: 1, weight_kg: 2.5 }), { ...smallest, reps_goal: 10 }, 2.5, false, false)!
    assert.deepEqual([aim.sets, aim.target.reps_goal, aim.target.weight_kg], [1, 8, 2.5])
  })

  test('bodyweight work keeps no weight: only the sets go down; timed work keeps its time', () => {
    const body = easeExercise(ex({ weight_kg: undefined }), { reps_min: 8, reps_max: 10, reps_goal: 8 }, 2.5, false, false)!
    assert.deepEqual([body.sets, body.target], [2, { reps_min: 8, reps_max: 10, reps_goal: 8 }])
    const plank = easeExercise(ex({ weight_kg: undefined, reps_min: undefined, reps_max: undefined, duration_s: 60 }), { duration_s: 90 }, 2.5, false, false)!
    assert.deepEqual([plank.sets, plank.target], [2, { duration_s: 90 }], 'no reps, so no aim either')
    const loaded = easeExercise(ex({ reps_min: undefined, reps_max: undefined, duration_s: 60, weight_kg: 40 }), { duration_s: 60, weight_kg: 40 }, 2.5, false, false)!
    assert.deepEqual(loaded.target, { duration_s: 60, weight_kg: 37.5 })
  })

  test('assisted work gets more help, rounded up to a step, unless a step is more than a tenth of it', () => {
    const e = easeExercise(ex({ sets: 3, weight_kg: 30 }), { ...target, weight_kg: 30 }, 2.5, true, false)!
    assert.deepEqual([e.sets, e.target.weight_kg], [2, 32.5])
    assert.equal(easeExercise(ex({ weight_kg: 100 }), { ...target, weight_kg: 100 }, 2.5, true, false)!.target.weight_kg, 105)
    assert.equal(easeExercise(ex({ weight_kg: 20 }), { ...target, weight_kg: 20 }, 5, true, false)!.target.weight_kg, 20)
    assert.equal(easeExercise(ex({ weight_kg: undefined }), { reps_min: 8, reps_max: 10, reps_goal: 9 }, 2.5, true, false)!.target.weight_kg, undefined)
  })

  test('in an easier week the sets are already cut: only the weight goes down', () => {
    const e = easeExercise(ex({ sets: 2 }), target, 2.5, false, true)!
    assert.deepEqual([e.sets, e.was.sets, e.target.weight_kg], [2, 2, 55])
    assert.equal(easeExercise(ex({ sets: 2, weight_kg: undefined }), { reps_min: 8, reps_max: 10, reps_goal: 8 }, 2.5, false, true), null, 'nothing left to lower')
  })
})
