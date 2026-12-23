import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { checkin, quietSummary, stall, weeksWithoutEasier, type CheckinInput, type EntryFacts, type Exposure, type Option } from '../src/workouts/checkin-rules.js'
import type { StoredPlan } from '../src/workouts/plan.js'
import type { PlanExercise } from '../src/workouts/sets.js'

const TODAY = '2026-03-01'
const day = (ago: number) => new Date(Date.parse(`${TODAY}T00:00:00Z`) - ago * 86_400_000).toISOString().slice(0, 10)

const BENCH: PlanExercise = { name: 'Bench Press', exercise_id: 'B', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const PUSHUP: PlanExercise = { name: 'Push Up', exercise_id: 'P', sets: 3, reps_min: 10, reps_max: 15 }
const ROW: PlanExercise = { name: 'Row', exercise_id: 'R', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const CURL: PlanExercise = { name: 'Curl', exercise_id: 'C', sets: 2, reps_min: 10, reps_max: 12 }
const SQUAT: PlanExercise = { name: 'Squat', exercise_id: 'S', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const LUNGE: PlanExercise = { name: 'Lunge', exercise_id: 'L', sets: 3, reps_min: 8, reps_max: 12 }
const BY_ID = new Map([
  ['B', { primaryMuscle: 'chest', secondaryMuscles: ['triceps'] }],
  ['P', { primaryMuscle: 'chest', secondaryMuscles: ['triceps'] }],
  ['R', { primaryMuscle: 'upper_back', secondaryMuscles: ['biceps'] }],
  ['C', { primaryMuscle: 'biceps', secondaryMuscles: [] }],
  ['S', { primaryMuscle: 'quadriceps', secondaryMuscles: ['glutes'] }],
  ['L', { primaryMuscle: 'quadriceps', secondaryMuscles: [] }],
])

const plan = (extra: Partial<StoredPlan> = {}, days = [[BENCH, PUSHUP], [ROW, CURL], [SQUAT, LUNGE]]): StoredPlan => ({
  title: 'Plan',
  plan_type: 'steady',
  starts_on: '2026-01-05',
  weeks: 8,
  days: days.map((exercises, i) => ({ name: ['Push', 'Pull', 'Legs', 'Arms'][i], weekday: (['mon', 'wed', 'fri', 'sat'] as const)[i], exercises })),
  ...extra,
})
const facts = (over: Partial<EntryFacts> = {}): EntryFacts => ({ result: null, exposures: [], cuts: 0, skipped: 0, atTop: false, pain: 0, choices: () => [], ...over })

/** The input for a plan with an entry's facts changed by position, e.g. `{ '0-0': { atTop: true } }`. */
function input(over: Partial<CheckinInput> = {}, at: Record<string, Partial<EntryFacts>> = {}): CheckinInput {
  const p = over.plan ?? plan()
  return {
    plan: p,
    today: TODAY,
    number: 3,
    keepMuscle: false,
    sessionMinutes: 90,
    priority: [],
    daysPerWeek: 3,
    attendance: { done: 3, planned: 3 },
    before: null,
    entries: p.days.map((d, i) => d.exercises.map((_, j) => facts(at[`${i}-${j}`]))),
    lengths: p.days.map(() => []),
    soreALot: false,
    pains: [],
    byId: BY_ID,
    recentAdds: [],
    ...over,
  }
}
const ids = (options: Option[]) => options.map((o) => o.id)
const kinds = (i: CheckinInput) => ids(checkin(i).options)

/** Four workouts in the last four weeks that did not beat the two before. */
function stalled(kg = 100, reps = 5): Exposure[] {
  const set = (w: number, r: number) => [{ type: 'normal', weightKg: w, reps: r, durationS: null }]
  return [
    ...[1, 8, 15, 22].map((ago) => ({ day: day(ago), sets: set(kg, reps), away: false })),
    ...[35, 49].map((ago) => ({ day: day(ago), sets: set(kg, reps), away: false })),
  ]
}

describe('findings about the week', () => {
  test('say how many workouts were done, this week and last, in the singular when there is one', () => {
    let f = checkin(input()).findings
    assert.equal(f[0], 'You did 3 of 3 workouts.')
    assert.equal(f.includes('Repeat this week as it is.'), false)
    f = checkin(input({ attendance: { done: 1, planned: 1 }, before: { done: 2, planned: 4 } })).findings
    assert.deepEqual(f.slice(0, 2), ['You did 1 of 1 workout.', 'The week before, you did 2 of 4 workouts.'])
  })

  test('low attendance is under 75%: 3 of 4 is fine, 2 of 3 is low and says to repeat the week', () => {
    assert.equal(checkin(input({ attendance: { done: 3, planned: 4 } })).findings.includes('Repeat this week as it is.'), false)
    assert.equal(checkin(input({ attendance: { done: 2, planned: 3 } })).findings.includes('Repeat this week as it is.'), true)
    assert.equal(checkin(input({ attendance: { done: 74, planned: 100 } })).findings.includes('Repeat this week as it is.'), true)
    assert.equal(checkin(input({ attendance: { done: 75, planned: 100 } })).findings.includes('Repeat this week as it is.'), false)
  })

  test('count how the exercises went against the targets, and say nothing when none was judged', () => {
    const results = ['beat', 'met', 'met', 'below', 'skipped'] as const
    const at = Object.fromEntries(results.map((result, k) => [`${[0, 0, 1, 1, 2][k]}-${[0, 1, 0, 1, 0][k]}`, { result }]))
    assert.ok(checkin(input({}, at)).findings.includes('Results this week: 1 beat the target, 2 on target, 1 below target, 1 skipped.'))
    assert.equal(checkin(input()).findings.some((f) => f.startsWith('Results')), false)
  })

  test('say how many weeks it is since the last easier week, or since the plan started', () => {
    assert.ok(checkin(input({ number: 5 })).findings.includes('It is 5 weeks since the plan started.'))
    assert.ok(checkin(input({ number: 5, plan: plan({ easier_weeks: [3, 7] }) })).findings.includes('It is 2 weeks since your last easier week.'))
    assert.ok(checkin(input({ number: 4, plan: plan({ easier_weeks: [3] }) })).findings.includes('It is 1 week since your last easier week.'))
    assert.equal(weeksWithoutEasier(plan({ easier_weeks: [3] }), 3), 0)
  })

  test('say about soreness and open pain, with the joint, how it is, the score and the exercises', () => {
    const f = checkin(input({ soreALot: true, pains: [{ joint: 'Knee', label: 'ongoing', score: 5, names: ['Squat'] }, { joint: 'Lower back', label: 'new', score: 2, names: [] }] })).findings
    assert.ok(f.includes('Your muscles were very sore after a workout this week.'))
    assert.ok(f.includes('Knee pain, ongoing, 5 out of 10 (Squat).'))
    assert.ok(f.includes('Lower back pain, new, 2 out of 10.'))
  })

  test('days run long when the median of the last 3 workouts is over the session length by more than 15%', () => {
    const long = (m: number[]) => checkin(input({ sessionMinutes: 60, lengths: [m, [], []] })).findings.find((f) => f.includes('minutes'))
    assert.equal(long([69, 69, 69]), undefined, '15% over is not more than 15%')
    assert.equal(long([70, 60, 60]), undefined, 'the median is 60')
    assert.equal(long([70, 70, 40]), 'Push took about 70 minutes, and you have 60.')
    assert.equal(long([80, 80]), undefined, 'two workouts are not three')
    assert.equal(checkin(input({ sessionMinutes: null, lengths: [[90, 90, 90], [], []] })).findings.some((f) => f.includes('minutes')), false, 'no session length, no limit')
  })

  test('name a muscle over its weekly hard sets', () => {
    const big = plan({}, [[{ ...BENCH, sets: 12 }, { ...PUSHUP, sets: 9 }], [ROW], [SQUAT]])
    assert.ok(checkin(input({ plan: big })).findings.includes('chest gets 21 hard sets a week. The most we use is 20.'))
    const ok = plan({}, [[{ ...BENCH, sets: 12 }, { ...PUSHUP, sets: 8 }], [ROW], [SQUAT]])
    assert.equal(checkin(input({ plan: ok })).findings.some((f) => f.includes('hard sets')), false)
  })
})

describe('a stall', () => {
  const sets = (kg: number, reps: number, extra: object = {}) => [{ type: 'normal', weightKg: kg, reps, durationS: null, ...extra }]
  const at = (ago: number, s = sets(100, 5), away = false): Exposure => ({ day: day(ago), sets: s, away })
  const find = (e: Exposure[], heavyLight = false, entry = BENCH) => stall(e, TODAY, entry, heavyLight)

  test('a drop past 30% is another machine or unit, not a stall', () => {
    const days = (kg: number, list: string[]): Exposure[] => list.map((day) => ({ day, away: false, sets: [{ type: 'normal', weightKg: kg, reps: 8, durationS: null }] }))
    const back = (n: number) => new Date(Date.parse(`${TODAY}T00:00:00Z`) - n * 86_400_000).toISOString().slice(0, 10)
    const at = (kg: number) => [...days(100, [back(40), back(50)]), ...days(kg, [back(1), back(5), back(9), back(13)])]
    assert.ok(find(at(70)))
    assert.equal(find(at(69)), null)
  })

  test('is the best one-rep max of the last 28 days not above the 56 days before, with 4 and 2 workouts', () => {
    assert.deepEqual(find(stalled()), { recent: 116.7, earlier: 116.7 })
    assert.deepEqual(find([...stalled(), at(2, sets(100, 4))]), { recent: 116.7, earlier: 116.7 }, 'lower is still a stall')
    assert.equal(find([...stalled(), at(3, sets(101, 5))]), null, 'any more than before is progress')
    assert.equal(find(stalled().slice(1)), null, 'three workouts in the last 4 weeks are too few')
    assert.equal(find(stalled().slice(0, 5)), null, 'one workout before is too few')
  })

  test('counts 28 days back from today and the 56 before them, to the day', () => {
    const base = [at(1), at(8), at(15), at(22), at(35), at(49)]
    assert.notEqual(find([...base.slice(0, 3), at(27), ...base.slice(4)]), null, '27 days ago is in the last 28 days')
    assert.equal(find([...base.slice(0, 3), at(28), ...base.slice(4)]), null, '28 days ago is before them: 3 recent left')
    assert.notEqual(find([...base.slice(0, 5), at(83)]), null, '83 days ago still counts')
    assert.equal(find([...base.slice(0, 5), at(84)]), null, '84 days ago does not')
  })

  test('leaves out workouts that say nothing: easier weeks, lighter and first time back, warm-ups, unweighted and timed sets', () => {
    const away = stalled().map((e, k) => (k === 0 ? { ...e, away: true } : e))
    assert.equal(find(away), null, 'one workout left out leaves 3')
    const warm = stalled().map((e, k) => (k === 0 ? { ...e, sets: sets(100, 5, { type: 'warmup' }) } : e))
    assert.equal(find(warm), null)
    for (const bad of [sets(0, 5), [{ type: 'normal', weightKg: 100, reps: null, durationS: null }], sets(100, 5, { durationS: 30 })]) {
      assert.equal(find(stalled().map((e, k) => (k === 0 ? { ...e, sets: bad } : e))), null)
    }
  })

  test('on a heavy and light plan only sets within the reps of the entry, give or take 2, count', () => {
    // Bench is 6 to 8 reps: 4 to 10 count.
    const ex = (reps: number) => stalled(100, reps)
    assert.notEqual(find(ex(4), true), null)
    assert.notEqual(find(ex(10), true), null)
    assert.equal(find(ex(3), true), null)
    assert.equal(find(ex(11), true), null)
    assert.notEqual(find(ex(11), false), null, 'not on other plans')
  })

  test('a plan entry without reps never counts on a heavy and light plan', () => {
    assert.equal(find(stalled(), true, { name: 'Plank', sets: 2, duration_s: 60 }), null)
  })
})

describe('options', () => {
  const stuck = (key: string) => ({ [key]: { exposures: stalled() } })

  test('add a set: a stalled exercise on a steady or heavy and light plan, not on others', () => {
    for (const type of ['steady', 'heavy_light'] as const) assert.ok(kinds(input({ plan: plan({ plan_type: type }) }, stuck('0-0'))).includes('add_set:0-0'), type)
    const option = checkin(input({}, stuck('0-0'))).options.find((o) => o.id === 'add_set:0-0')!
    assert.deepEqual([option.before, option.after, option.title, option.muscle], [{ sets: 3 }, { sets: 4 }, 'Bench Press: 3 → 4 sets', 'chest'])
    assert.equal(option.why, 'Bench Press has stopped going up.')
    for (const type of ['beginner', 'blocks'] as const) assert.equal(kinds(input({ plan: plan({ plan_type: type }) }, stuck('0-0'))).some((k) => k.startsWith('add_set')), false, type)
    assert.equal(kinds(input({}, { '0-0': { exposures: stalled().slice(1) } })).some((k) => k.startsWith('add_set')), false, 'not stalled')
  })

  test('add a set on a build-up plan: an exercise that was on target or beaten this week', () => {
    const p = plan({ plan_type: 'build_up' })
    for (const result of ['met', 'beat'] as const) assert.ok(kinds(input({ plan: p }, { '0-0': { result } })).includes('add_set:0-0'), result)
    const option = checkin(input({ plan: p }, { '0-0': { result: 'met' } })).options[0]
    assert.equal(option.why, 'You reached the target on Bench Press this week.')
    for (const result of ['below', 'skipped', null] as const) assert.equal(kinds(input({ plan: p }, { '0-0': { result } })).length, 0, String(result))
    assert.equal(kinds(input({ plan: p }, { '0-0': { exposures: stalled() } })).length, 0, 'a stall alone is not enough there')
  })

  test('never when attendance is low, soreness is a lot, weight is lost keeping muscle, or next week is easier', () => {
    const base = (over: Partial<CheckinInput>) => kinds(input(over, stuck('0-0'))).some((k) => k.startsWith('add_set'))
    assert.equal(base({}), true)
    assert.equal(base({ attendance: { done: 2, planned: 3 } }), false)
    assert.equal(base({ attendance: { done: 3, planned: 4 } }), true, '75% is not low')
    assert.equal(base({ soreALot: true }), false)
    assert.equal(base({ keepMuscle: true }), false)
    assert.equal(base({ plan: plan({ easier_weeks: [4] }) }), false, 'week 4 is next')
    assert.equal(base({ plan: plan({ easier_weeks: [5] }) }), true)
  })

  test('never for an exercise with open pain, or with 20 sets already', () => {
    assert.equal(kinds(input({}, { '0-0': { exposures: stalled(), pain: 1 } })).includes('add_set:0-0'), false)
    // An exercise the catalogue does not know has no muscle, so only its own 20 sets stop it.
    const odd = (sets: number) => plan({}, [[{ name: 'Odd', exercise_id: 'Z', sets, reps_min: 5, reps_max: 5 }], [ROW], [SQUAT]])
    assert.equal(kinds(input({ plan: odd(19) }, stuck('0-0'))).includes('add_set:0-0'), true)
    assert.equal(kinds(input({ plan: odd(20) }, stuck('0-0'))).includes('add_set:0-0'), false)
  })

  test('never when the muscle would pass 20 hard sets: 20 is allowed, 21 is not', () => {
    // Push up counts 3 for chest and 1.5 for triceps; bench adds 1 and .5 more.
    const chest = (n: number) => plan({}, [[BENCH, { ...PUSHUP, sets: n }], [ROW], [SQUAT]])
    assert.equal(kinds(input({ plan: chest(16) }, stuck('0-0'))).includes('add_set:0-0'), true, '3 + 16 + 1 = 20')
    assert.equal(kinds(input({ plan: chest(17) }, stuck('0-0'))).includes('add_set:0-0'), false, '21')
    // A secondary muscle counts half: triceps at 20 would pass with half a set more.
    const triceps = plan({}, [[BENCH, { name: 'Dip', exercise_id: 'T', sets: 3, reps_min: 8, reps_max: 12 }], [ROW], [SQUAT]])
    const by = new Map([...BY_ID, ['T', { primaryMuscle: 'triceps', secondaryMuscles: [] }]])
    assert.equal(kinds(input({ plan: triceps, byId: by }, stuck('0-0'))).includes('add_set:0-0'), true)
    const dips = (sets: number) => plan({}, [[BENCH, { name: 'Dip', exercise_id: 'T', sets, reps_min: 8, reps_max: 12 }], [ROW], [SQUAT]])
    assert.equal(kinds(input({ plan: dips(18), byId: by }, stuck('0-0'))).includes('add_set:0-0'), true, 'triceps 1.5 + 18 + .5 = 20')
    assert.equal(kinds(input({ plan: dips(19), byId: by }, stuck('0-0'))).includes('add_set:0-0'), false, 'triceps 1.5 + 19 + .5 = 21')
  })

  test('never when the day would pass the session length by more than 10%', () => {
    // Bench with 3 sets of 120 s rest + 40 s: 8 min; the day has Push Up too. One more set adds 160 s.
    const day0 = (e: PlanExercise[]) => plan({}, [e, [ROW], [SQUAT]])
    const p = day0([{ ...BENCH, rest_s: 60 }, { ...PUSHUP, sets: 5, rest_s: 60 }])
    // 3 × 100 + 5 × 100 = 800 s = 13.3 min; with one more set 900 s = 15 min.
    assert.equal(kinds(input({ plan: p, sessionMinutes: 14 }, stuck('0-0'))).includes('add_set:0-0'), true, '15 minutes is under 14 and 10%, which is 15.4')
    assert.equal(kinds(input({ plan: p, sessionMinutes: 13 }, stuck('0-0'))).includes('add_set:0-0'), false, '15 is over 13 and 10%, which is 14.3')
    assert.equal(kinds(input({ plan: p, sessionMinutes: null }, stuck('0-0'))).includes('add_set:0-0'), true, 'no session length, no limit')
    // A day of 62 minutes with long rests (6 x 340 s and 5 x 340 s) passes 60 and 10% when a set is added, and is nothing at 3 hours.
    const long = day0([{ ...BENCH, sets: 6, rest_s: 300 }, { ...PUSHUP, sets: 5, rest_s: 300 }])
    assert.equal(kinds(input({ plan: long, sessionMinutes: 60 }, stuck('0-0'))).includes('add_set:0-0'), false)
    assert.equal(kinds(input({ plan: long, sessionMinutes: 180 }, stuck('0-0'))).includes('add_set:0-0'), true)
  })

  test('never a second set for the same main muscle within 14 days, except on a build-up plan', () => {
    assert.equal(kinds(input({ recentAdds: ['chest'] }, stuck('0-0'))).includes('add_set:0-0'), false)
    assert.equal(kinds(input({ recentAdds: ['biceps'] }, stuck('0-0'))).includes('add_set:0-0'), true)
    assert.equal(kinds(input({ plan: plan({ plan_type: 'build_up' }), recentAdds: ['chest'] }, { '0-0': { result: 'met' } })).includes('add_set:0-0'), true)
  })

  test('remove a set from the last exercises of a day that runs long, at most 3, never down to 0, never priority muscles', () => {
    const p = plan({}, [[BENCH, PUSHUP, ROW, CURL, { ...LUNGE, sets: 1 }], [ROW], [SQUAT]])
    const long = { sessionMinutes: 60, lengths: [[80, 80, 80], [], []] }
    assert.deepEqual(ids(checkin(input({ plan: p, ...long })).options), ['remove_set:0-3', 'remove_set:0-2', 'remove_set:0-1'], 'the last first; Lunge has one set')
    assert.deepEqual(ids(checkin(input({ plan: p, ...long, priority: ['biceps', 'chest'] })).options), ['remove_set:0-2'], 'Curl (biceps) and the chest exercises are priority')
    assert.equal(checkin(input({ plan: p, sessionMinutes: 60, lengths: [[69, 69, 69], [], []] })).options.length, 0)
    const option = checkin(input({ plan: p, ...long })).options[0]
    assert.deepEqual([option.before, option.after, option.title, option.why], [{ sets: 2 }, { sets: 1 }, 'Curl: 2 → 1 set', 'Push took about 80 minutes and you have 60. One set less saves time.'])
  })

  test('remove a set from an exercise whose muscle is over 20 hard sets', () => {
    const p = plan({}, [[{ ...BENCH, sets: 12 }, { ...PUSHUP, sets: 9 }], [ROW], [SQUAT]])
    const o = checkin(input({ plan: p })).options
    assert.deepEqual(ids(o), ['remove_set:0-1', 'remove_set:0-0'])
    assert.equal(o[0].why, 'chest gets 21 hard sets a week. The most we use is 20.')
    assert.deepEqual(ids(checkin(input({ plan: p, priority: ['chest'] })).options), [])
  })

  test('swap: a stalled exercise, one skipped in 2 of the last 3 weeks, or one with a pain of 4 or more, when there are choices', () => {
    const choices = [{ id: 'X1', title: 'Cable Fly' }, { id: 'X2', title: 'Incline Press' }]
    const give = { choices: () => choices }
    const swap = (over: Partial<EntryFacts>) => checkin(input({}, { '0-0': { ...give, ...over } })).options.filter((o) => o.kind === 'swap')
    assert.equal(swap({}).length, 0, 'nothing wrong')
    assert.equal(swap({ skipped: 1 }).length, 0)
    assert.equal(swap({ pain: 3 }).length, 0)
    const [s] = swap({ skipped: 2 })
    assert.deepEqual([s.id, s.title, s.before, s.after, s.choices, s.why], ['swap:0-0', 'Swap Bench Press for', { exercise: 'Bench Press' }, null, choices, 'You skipped Bench Press in 2 of the last 3 weeks.'])
    assert.equal(swap({ exposures: stalled() })[0].why, 'Bench Press has stopped going up.')
    assert.equal(swap({ pain: 4 })[0].why, 'You have a pain of 4 out of 10 on Bench Press.')
    assert.equal(swap({ pain: 4 })[0].pain, true)
    assert.equal(swap({ pain: 4, skipped: 3 }).length, 1, 'one swap for an exercise')
    assert.equal(checkin(input({}, { '0-0': { skipped: 3 } })).options.length, 0, 'no choices, no swap')
  })

  test('swap for a bodyweight exercise at the top of its range asks for any kind of work, and the others for the same kind', () => {
    const seen: boolean[] = []
    const choices = (sameType: boolean) => (seen.push(sameType), [{ id: 'X1', title: 'Dip' }])
    checkin(input({}, { '0-0': { skipped: 2, choices }, '0-1': { atTop: true, choices } }))
    assert.deepEqual(seen, [true, false], 'in the order of the entries')
  })

  test('swap a beginner plan exercise after two weight cuts, not after one', () => {
    const p = plan({ plan_type: 'beginner' })
    const choices = () => [{ id: 'X1', title: 'Cable Fly' }]
    assert.equal(kinds(input({ plan: p }, { '0-0': { cuts: 1, choices } })).length, 0)
    const o = checkin(input({ plan: p }, { '0-0': { cuts: 2, choices } }))
    assert.deepEqual(ids(o.options), ['swap:0-0'])
    assert.ok(o.findings.includes('Bench Press: your weight went down 2 times after missed workouts in the last 4 weeks.'))
  })

  test('findings about a stall, a skipped exercise and the top of the range', () => {
    const f = checkin(input({}, { '0-0': { exposures: stalled(), skipped: 2 }, '0-1': { atTop: true } })).findings
    assert.ok(f.includes('Bench Press: your best estimated one-rep max is 116.7 kg over the last 4 weeks, not above 116.7 kg before.'))
    assert.ok(f.includes('Bench Press: you skipped it in 2 of the last 3 weeks you did Push.'))
    assert.ok(f.includes('Push Up: you reached 15 reps or more on every set, the top of its range.'))
  })

  test('more reps: bodyweight at the top of its range, up 2, to at most 20', () => {
    const run = (max: number) => checkin(input({ plan: plan({}, [[BENCH, { ...PUSHUP, reps_min: max - 4, reps_max: max }], [ROW], [SQUAT]]) }, { '0-1': { atTop: true } })).options.filter((o) => o.kind === 'more_reps')
    const [o] = run(15)
    assert.deepEqual([o.id, o.before, o.after, o.title, o.why], ['more_reps:0-1', { reps_min: 11, reps_max: 15 }, { reps_min: 13, reps_max: 17 }, 'Push Up: 11–15 → 13–17 reps', 'You reached 15 reps or more on every set of Push Up.'])
    assert.equal(run(18).length, 1, '18 + 2 = 20 is allowed')
    assert.equal(run(19).length, 0, '21 is not')
    assert.equal(kinds(input()).includes('more_reps:0-1'), false, 'not at the top')
  })

  describe('an easier week', () => {
    const signs = { soreALot: true, pains: [{ joint: 'Knee', label: 'new', score: 2, names: [] }] }
    const easier = (over: Partial<CheckinInput> = {}, at: Record<string, Partial<EntryFacts>> = {}) => checkin(input(over, at)).options.find((o) => o.id === 'easier_week')

    test('needs at least 2 signs: a third of the judged exercises below target, soreness, open pain, 6 weeks without one', () => {
      assert.equal(easier({ soreALot: true }), undefined, 'one sign')
      assert.equal(easier({ pains: signs.pains }), undefined)
      const o = easier(signs)!
      assert.deepEqual([o.before, o.after, o.title], [{ week: 4, easier: false }, { week: 4, easier: true }, 'Make next week easier: fewer sets, same weights'])
      assert.equal(o.why, 'Your muscles were very sore and you have a pain that is still there, so an easier week fits.')
      assert.ok(easier({ soreALot: true, number: 6 }), '6 weeks without an easier one is a sign')
      assert.equal(easier({ soreALot: true, number: 5 }), undefined, '5 is not')
      assert.equal(easier({ soreALot: true, number: 6, plan: plan({ easier_weeks: [1] }) }), undefined, '5 weeks since week 1')
      assert.ok(easier({ soreALot: true, number: 7, plan: plan({ easier_weeks: [1] }) }))
    })

    test('a third of the judged exercises below target: 2 of 6 counts, 1 of 6 does not, and skipped ones are not judged', () => {
      const below = (n: number, skipped = 0) => Object.fromEntries([...Array(6).keys()].map((k) => [`${Math.floor(k / 2)}-${k % 2}`, { result: k < n ? 'below' : k < n + skipped ? 'skipped' : 'met' }])) as Record<string, Partial<EntryFacts>>
      assert.ok(easier({ soreALot: true }, below(2)))
      assert.equal(easier({ soreALot: true }, below(1)), undefined)
      assert.ok(easier({ soreALot: true }, below(1, 3)), '1 of 3 judged')
      assert.equal(easier({ soreALot: true }, below(1, 2)), undefined, '1 of 4 judged')
      assert.equal(easier({}, below(6)), undefined, 'a sign alone is one')
      assert.equal(easier({}, below(0, 6)), undefined, 'nothing judged')
      assert.match(easier({ soreALot: true }, below(2))!.why, /^2 of 6 exercises below target and your muscles were very sore, so/)
      assert.match(easier({ soreALot: true, number: 6, pains: signs.pains }, below(3))!.why, /^3 of 6 exercises below target, your muscles were very sore, you have a pain that is still there and it is 6 weeks since an easier week, so/)
    })

    test('never on a beginner plan, in the last week, before an easier week, or within 3 weeks of one; low attendance does not count', () => {
      assert.equal(easier({ ...signs, plan: plan({ plan_type: 'beginner' }) }), undefined)
      assert.equal(easier({ ...signs, number: 8 }), undefined, 'week 9 would not exist')
      assert.ok(easier({ ...signs, number: 7 }))
      assert.equal(easier({ ...signs, plan: plan({ easier_weeks: [4] }) }), undefined, 'next week is easier already')
      assert.equal(easier({ ...signs, plan: plan({ easier_weeks: [3] }) }), undefined, 'this week is')
      assert.equal(easier({ ...signs, plan: plan({ easier_weeks: [2] }) }), undefined, 'two weeks ago is within the last 3')
      assert.ok(easier({ ...signs, number: 4, plan: plan({ easier_weeks: [1] }) }), 'week 1 is out of the last 3 weeks (2 to 4)')
      assert.equal(easier({ ...signs, number: 4, plan: plan({ easier_weeks: [2] }) }), undefined)
      assert.equal(easier({ attendance: { done: 1, planned: 3 }, soreALot: false }), undefined, 'low attendance is no sign')
      assert.equal(easier({ attendance: { done: 1, planned: 3 }, soreALot: true }), undefined)
    })
  })

  describe('fewer days', () => {
    const run = (over: Partial<CheckinInput>) => checkin(input({ daysPerWeek: 4, attendance: { done: 2, planned: 4 }, before: { done: 1, planned: 4 }, ...over })).options.find((o) => o.kind === 'fewer_days')

    test('when attendance was low two weeks in a row: to the days that were done, at least 2, lower than now', () => {
      const o = run({})!
      assert.deepEqual([o.id, o.before, o.after, o.title], ['fewer_days', { days: 4 }, { days: 2 }, 'Train 2 days a week instead of 4'])
      assert.equal(o.why, 'You did 2 of 4 workouts this week and 1 of 4 workouts the week before.')
      assert.equal(run({ attendance: { done: 0, planned: 4 } })!.after!.days, 2, 'never under 2')
      assert.equal(run({ attendance: { done: 2, planned: 4 }, before: { done: 1, planned: 1 }, daysPerWeek: 6 }), undefined, 'last week was 100%')
      assert.equal(run({ daysPerWeek: 5, attendance: { done: 3, planned: 5 }, before: { done: 3, planned: 5 } })!.after!.days, 3, 'the most done in the two weeks')
      assert.equal(run({ daysPerWeek: 2 }), undefined, 'not lower than now')
    })

    test('not when only this week was low, or last week is not known, or this week was fine; without a preference the plan days count', () => {
      assert.equal(run({ before: { done: 4, planned: 4 } }), undefined)
      assert.equal(run({ before: null }), undefined)
      assert.equal(run({ attendance: { done: 3, planned: 4 } }), undefined)
      const o = run({ daysPerWeek: null, attendance: { done: 1, planned: 3 }, before: { done: 1, planned: 3 } })!
      assert.deepEqual([o.before, o.after], [{ days: 3 }, { days: 2 }])
    })
  })
})

describe('the list', () => {
  test('is ordered: easier week, swap for pain, fewer days, remove sets, other swaps, more reps, add sets', () => {
    const choices = () => [{ id: 'X1', title: 'Cable Fly' }]
    const at = { '0-0': { pain: 5, choices }, '0-1': { atTop: true }, '1-0': { skipped: 2, choices } }
    const i = input({ attendance: { done: 2, planned: 4 }, before: { done: 1, planned: 4 }, daysPerWeek: 4, soreALot: true, pains: [{ joint: 'Knee', label: 'new', score: 5, names: [] }], sessionMinutes: 60, lengths: [[80, 80, 80], [], []], plan: plan({}, [[BENCH, PUSHUP], [ROW, CURL], [SQUAT, LUNGE]]) }, at)
    assert.deepEqual(kinds(i), ['easier_week', 'swap:0-0', 'fewer_days', 'remove_set:0-1', 'remove_set:0-0', 'swap:1-0', 'more_reps:0-1'])
    // Add sets come last (low attendance and soreness stop them above).
    const j = input({ plan: plan({ plan_type: 'build_up' }) }, { '0-0': { result: 'met' }, '0-1': { atTop: true }, '1-0': { skipped: 2, choices } })
    assert.deepEqual(kinds(j), ['swap:1-0', 'more_reps:0-1', 'add_set:0-0'])
  })

  test('has at most 12 options, the most important first', () => {
    const small = (e: PlanExercise) => ({ ...e, sets: 2 })
    const day = [small(ROW), small(CURL), small(SQUAT), small(LUNGE), small(BENCH)]
    const p = plan({}, [day, day, day, day])
    const options = checkin(input({ plan: p, sessionMinutes: 60, lengths: p.days.map(() => [80, 80, 80]) }, { '0-0': { pain: 4, choices: () => [{ id: 'X1', title: 'Cable Fly' }] } })).options
    assert.equal(options.length, 12)
    assert.equal(options[0].id, 'swap:0-0')
    assert.equal(options.at(-1)!.id, 'remove_set:3-3', 'the last remove of the last day did not fit')
  })

  test('says nothing is needed in a sentence', () => {
    assert.equal(quietSummary({ done: 4, planned: 4 }), 'You did 4 of 4 workouts and nothing needs to change. Keep going with the plan.')
    assert.equal(quietSummary({ done: 2, planned: 4 }), 'You did 2 of 4 workouts. Repeat this week as it is.')
    assert.equal(checkin(input()).options.length, 0)
  })
})
