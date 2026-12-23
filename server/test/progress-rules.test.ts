import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { dayStatus, isRealDay, judge, judgeDay, matchWorkouts, type DoneSet, type DoneWorkout, type PlanDay, type PlanExercise } from '../src/workouts/progress.js'

// 2026-01-05 is a Monday.
const set = (reps: number | null, kg: number | null = 60, type = 'normal'): DoneSet => ({ type, weightKg: kg, reps, durationS: null })
const timed = (seconds: number | null, kg: number | null = null): DoneSet => ({ type: 'normal', weightKg: kg, reps: null, durationS: seconds })
const lift = (name: string, extra: Partial<PlanExercise> = {}): PlanExercise => ({ name, sets: 3, reps_min: 6, reps_max: 8, ...extra })
const planDay = (name: string, weekday: string | undefined, ...names: string[]): PlanDay => ({ name, ...(weekday ? { weekday: weekday as 'mon' } : {}), exercises: names.map((n) => lift(n)) })
/** exercises: names, done as one normal set each. */
const done = (id: string, day: string, title: string | null, hour: number, ...names: string[]): DoneWorkout => ({
  sourceId: 1,
  id,
  title,
  day,
  at: Date.parse(`${day}T${String(hour).padStart(2, '0')}:00:00Z`),
  exercises: names.map((n) => ({ exerciseId: null, title: n, sets: [set(8)] })),
})
const byDay = (days: PlanDay[], r: ReturnType<typeof matchWorkouts>) => ({
  matched: Object.fromEntries([...r.matched].map(([i, w]) => [days[i].name, w.id])),
  extras: r.extras.map((w) => w.id),
})

/** Every order of the workouts gives the same answer (the order of the plan's days is part of the plan). */
function permutations<T>(items: T[]): T[][] {
  if (items.length <= 1) return [items]
  return items.flatMap((x, i) => permutations([...items.slice(0, i), ...items.slice(i + 1)]).map((rest) => [x, ...rest]))
}
function same(days: PlanDay[], workouts: DoneWorkout[]) {
  const answers = permutations(workouts).map((w) => JSON.stringify(byDay(days, matchWorkouts(days, w))))
  assert.equal(new Set(answers).size, 1, 'the match depends on the order of the workouts')
  return byDay(days, matchWorkouts(days, workouts))
}

describe('matching workouts to plan days', () => {
  test('a workout belongs to a day when it has at least a third of the day\'s distinct exercises', () => {
    const days = [planDay('A', 'mon', 'Bench', 'Row', 'Squat')]
    assert.deepEqual(same(days, [done('w', '2026-01-05', null, 9, 'Bench')]).matched, { A: 'w' }, '1 of 3')
    assert.deepEqual(same([planDay('A', 'mon', 'Bench', 'Row', 'Squat', 'Curl')], [done('w', '2026-01-05', null, 9, 'Bench')]), { matched: {}, extras: ['w'] }, '1 of 4')
    assert.deepEqual(same([planDay('A', 'mon', 'Bench', 'Row', 'Squat', 'Curl')], [done('w', '2026-01-05', null, 9, 'Bench', 'Row')]).matched, { A: 'w' }, '2 of 4')
    assert.deepEqual(same(days, [done('w', '2026-01-05', null, 9, 'Curl')]), { matched: {}, extras: ['w'] })
    assert.deepEqual(same(days, []), { matched: {}, extras: [] })
  })

  test('a day listing one exercise twice counts it once', () => {
    const days = [planDay('A', 'mon', 'Bench', 'Bench', 'Row', 'Squat')]
    assert.deepEqual(same(days, [done('w', '2026-01-05', null, 9, 'Row')]).matched, { A: 'w' }, '1 of 3 distinct')
  })

  test('exercises match by Hevy id when the plan has one, else by name ignoring case', () => {
    const days: PlanDay[] = [{ name: 'A', weekday: 'mon', exercises: [lift('Bench Press (Barbell)', { exercise_id: 'B1' })] }, planDay('B', 'tue', 'Squat (Barbell)')]
    const w1: DoneWorkout = { ...done('w1', '2026-01-05', null, 9), exercises: [{ exerciseId: 'B1', title: 'Renamed in Hevy', sets: [set(8)] }] }
    const w2: DoneWorkout = { ...done('w2', '2026-01-06', null, 9), exercises: [{ exerciseId: 'other', title: 'SQUAT (barbell)', sets: [set(8)] }] }
    const w3: DoneWorkout = { ...done('w3', '2026-01-07', null, 9), exercises: [{ exerciseId: 'other', title: 'Bench Press (Barbell)', sets: [set(8)] }] }
    assert.deepEqual(same(days, [w1, w2, w3]), { matched: { A: 'w1', B: 'w2' }, extras: ['w3'] }, 'the title alone does not match an exercise that has an id')
  })

  test('the better match wins; one workout per day and one day per workout', () => {
    const days = [planDay('Push', 'mon', 'Bench', 'Press', 'Dip'), planDay('Pull', 'wed', 'Row', 'Curl', 'Pulldown')]
    const pull = done('pull', '2026-01-05', null, 9, 'Row', 'Curl', 'Pulldown')
    const pushish = done('push', '2026-01-07', null, 9, 'Bench', 'Row')
    // "pull" is on Monday, closer to Push, but matches Pull completely.
    assert.deepEqual(same(days, [pull, pushish]), { matched: { Pull: 'pull', Push: 'push' }, extras: [] })
    // Two workouts for one day: the fuller one, and the other is extra.
    assert.deepEqual(same([planDay('Push', 'mon', 'Bench', 'Press', 'Dip')], [done('a', '2026-01-05', null, 9, 'Bench'), done('b', '2026-01-05', null, 18, 'Bench', 'Press')]), { matched: { Push: 'b' }, extras: ['a'] })
    // Two days for one workout.
    assert.deepEqual(same([planDay('A', 'mon', 'Bench'), planDay('B', 'tue', 'Bench')], [done('w', '2026-01-05', null, 9, 'Bench')]), { matched: { A: 'w' }, extras: [] })
  })

  test('a tie goes to the closest weekday', () => {
    const days = [planDay('A', 'mon', 'Bench'), planDay('B', 'thu', 'Bench')]
    assert.deepEqual(same(days, [done('w', '2026-01-08', null, 9, 'Bench')]).matched, { B: 'w' })
    assert.deepEqual(same(days, [done('w', '2026-01-06', null, 9, 'Bench')]).matched, { A: 'w' })
    // The same from the workouts' side: one day, two workouts.
    assert.deepEqual(same([planDay('A', 'wed', 'Bench')], [done('far', '2026-01-05', null, 9, 'Bench'), done('near', '2026-01-07', null, 9, 'Bench')]), { matched: { A: 'near' }, extras: ['far'] })
    // A day with no weekday is further away than any weekday.
    assert.deepEqual(same([planDay('Any', undefined, 'Bench'), planDay('Fri', 'fri', 'Bench')], [done('w', '2026-01-05', null, 9, 'Bench')]).matched, { Fri: 'w' })
  })

  test('then the workout titled like the day, ignoring case; then the earlier one', () => {
    const days = [planDay('Push', undefined, 'Bench')]
    assert.deepEqual(same(days, [done('plain', '2026-01-05', 'Morning', 7, 'Bench'), done('named', '2026-01-05', ' push ', 18, 'Bench')]), { matched: { Push: 'named' }, extras: ['plain'] })
    assert.deepEqual(same(days, [done('late', '2026-01-05', null, 18, 'Bench'), done('early', '2026-01-05', null, 7, 'Bench')]), { matched: { Push: 'early' }, extras: ['late'] })
    // Two days, equal in everything but the day name.
    const both = [planDay('Push', undefined, 'Bench'), planDay('Pull', undefined, 'Bench')]
    assert.deepEqual(same(both, [done('w', '2026-01-05', 'Pull', 7, 'Bench')]).matched, { Pull: 'w' })
  })

  test('an exact tie is settled by the order of the plan days, then source and id, so the order of the workouts never matters', () => {
    const days = [planDay('A', undefined, 'Bench'), planDay('B', undefined, 'Bench')]
    const first = done('a', '2026-01-05', null, 7, 'Bench')
    const second = { ...done('b', '2026-01-05', null, 7, 'Bench'), sourceId: 2 }
    const third = { ...done('c', '2026-01-05', null, 7, 'Bench'), sourceId: 2 }
    assert.deepEqual(same(days, [first, second]), { matched: { A: 'a', B: 'b' }, extras: [] })
    assert.deepEqual(same([planDay('A', undefined, 'Bench')], [second, third]), { matched: { A: 'b' }, extras: ['c'] })
    // Extras come back in time order, then by source and id.
    const x = done('x', '2026-01-05', null, 9, 'Other')
    const y = { ...done('y', '2026-01-05', null, 9, 'Other'), sourceId: 3 }
    const z = done('z', '2026-01-05', null, 5, 'Other')
    assert.deepEqual(matchWorkouts([], [y, x, z]).extras.map((w) => w.id), ['z', 'x', 'y'])
    assert.deepEqual(matchWorkouts([], [x, { ...x, id: 'w' }]).extras.map((w) => w.id), ['w', 'x'])
  })
})

describe('day status', () => {
  const base = { weekStart: '2026-01-05', startsOn: '2025-12-01' }
  const status = (today: string, weekday?: string, extra: object = {}) => dayStatus({ done: false, weekday, today, ...base, ...extra })

  test('a matched day is done, whatever the date', () => {
    assert.equal(dayStatus({ done: true, weekday: 'mon', today: '2026-01-03', ...base }), 'done')
    assert.equal(dayStatus({ done: true, today: '2026-02-01', weekStart: '2026-01-05', startsOn: '2026-03-01' }), 'done')
  })

  test('a weekday before today is missed; today and later are upcoming', () => {
    assert.equal(status('2026-01-07', 'tue'), 'missed')
    assert.equal(status('2026-01-07', 'wed'), 'upcoming', 'today is not over')
    assert.equal(status('2026-01-07', 'thu'), 'upcoming')
    assert.equal(status('2026-01-04', 'mon'), 'upcoming', 'a later week')
  })

  test('a day without a weekday is missed only once the week is over', () => {
    assert.equal(status('2026-01-10'), 'upcoming')
    assert.equal(status('2026-01-11'), 'upcoming', 'Sunday is the last day')
    assert.equal(status('2026-01-12'), 'missed')
    assert.equal(status('2026-01-12', 'sun'), 'missed', 'the week is over')
    assert.equal(status('2026-01-11', 'sun'), 'upcoming')
  })

  test('before the start date: not started', () => {
    const late = { startsOn: '2026-01-07' }
    assert.equal(status('2026-01-12', 'mon', late), 'not_started')
    assert.equal(status('2026-01-12', 'tue', late), 'not_started')
    assert.equal(status('2026-01-12', 'wed', late), 'missed', 'the start day counts')
    assert.equal(status('2026-01-05', 'wed', late), 'upcoming')
    assert.equal(status('2026-01-12', undefined, late), 'missed', 'a day without a weekday, in the week the plan starts')
    assert.equal(status('2026-01-05', undefined, late), 'upcoming')
    // A week that ends before the start: every day, with or without a weekday.
    assert.equal(status('2026-01-05', undefined, { startsOn: '2026-01-12' }), 'not_started')
    assert.equal(status('2026-01-05', 'sun', { startsOn: '2026-01-12' }), 'not_started')
    assert.equal(status('2026-01-11', 'sun', { startsOn: '2026-01-11' }), 'upcoming', 'starts on the last day')
  })
})

describe('judging an exercise', () => {
  const target = lift('Bench', { weight_kg: 60 }) // 3 x 6-8 at 60 kg

  test('no working sets: skipped', () => {
    assert.equal(judge(target, []), 'skipped')
  })

  test('met: the planned number of sets reach the minimum reps at the target weight or more', () => {
    assert.equal(judge(target, [set(6), set(6), set(7)]), 'met')
    assert.equal(judge(target, [set(6, 60), set(6, 62.5), set(7, 60), set(3, 60)]), 'met', 'extra weak sets do not matter')
    assert.equal(judge(target, [set(6), set(6)]), 'below', 'too few sets')
    assert.equal(judge(target, [set(6), set(6), set(5)]), 'below', 'a set under the minimum reps')
    assert.equal(judge(target, [set(8, 57.5), set(8, 57.5), set(8, 57.5)]), 'below', 'lighter than the target')
  })

  test('beat: the planned sets reach the top of the range at the target weight, or the minimum above it', () => {
    assert.equal(judge(target, [set(8), set(8), set(8)]), 'beat')
    assert.equal(judge(target, [set(9, 62.5), set(8, 60), set(8, 60)]), 'beat')
    assert.equal(judge(target, [set(8), set(8), set(7)]), 'met', 'one set short of the top')
    assert.equal(judge(target, [set(6, 62.5), set(6, 62.5), set(6, 62.5)]), 'beat', 'minimum reps, heavier')
    assert.equal(judge(target, [set(6, 62.5), set(6, 62.5), set(6, 60)]), 'met', 'one set at the target weight only')
    assert.equal(judge(target, [set(5, 65), set(8, 65), set(8, 65)]), 'beat', '5 at 65 kg is worth 7 at 60 kg')
    assert.equal(judge(target, [set(3, 62.5), set(8, 65), set(8, 65)]), 'below', '3 at 62.5 kg is worth 4 at 60 kg')
  })

  test('a missing weight counts as 0 kg', () => {
    assert.equal(judge(target, [set(8, null), set(8, null), set(8, null)]), 'below')
    assert.equal(judge(lift('Bench', { weight_kg: 0 }), [set(8, null), set(8, null), set(8, null)]), 'beat', 'a target of 0 kg: bodyweight')
    assert.equal(judge(lift('Pull-up', { weight_kg: 0 }), [set(6, 5), set(6, 5), set(6, 5)]), 'beat', 'weighted, above the 0 kg target')
    assert.equal(judge(lift('Pull-up', { weight_kg: 0 }), [set(6, null), set(6, null), set(6, null)]), 'met')
  })

  test('with no weight target only the reps count, and missing reps count as 0', () => {
    const free = lift('Pull-up')
    assert.equal(judge(free, [set(6, null), set(7, null), set(6, 20)]), 'met')
    assert.equal(judge(free, [set(8, null), set(9, null), set(8, 20)]), 'beat')
    assert.equal(judge(free, [set(8, null), set(8, null), set(5, null)]), 'below')
    assert.equal(judge(free, [set(null, 50), set(6), set(6)]), 'below', 'a set with no reps does not count')
  })

  test('timed exercises: at least the time is met, longer is beat', () => {
    const plank = { name: 'Plank', sets: 2, duration_s: 60 } satisfies PlanExercise
    assert.equal(judge(plank, [timed(60), timed(60)]), 'met')
    assert.equal(judge(plank, [timed(61), timed(75)]), 'beat')
    assert.equal(judge(plank, [timed(61), timed(60)]), 'met')
    assert.equal(judge(plank, [timed(59), timed(90)]), 'below')
    assert.equal(judge(plank, [timed(null), timed(90)]), 'below')
    const loaded = { ...plank, weight_kg: 10 }
    assert.equal(judge(loaded, [timed(60, 10), timed(60, 10)]), 'met')
    assert.equal(judge(loaded, [timed(90, 10), timed(90, null)]), 'below')
    assert.equal(judge(loaded, [timed(60, 12.5), timed(60, 12.5)]), 'beat', 'the time, heavier')
  })
})

describe('judging an assisted exercise', () => {
  // Hevy's weight is the help: 30 kg of help is the target, and less help is harder.
  const target = lift('Assisted pull-up', { weight_kg: 30 })

  test('a set counts at the target help or less; more help does not', () => {
    assert.equal(judge(target, [set(6, 30), set(6, 25), set(7, null)], true), 'met')
    assert.equal(judge(target, [set(6, 35), set(6, 30), set(6, 30)], true), 'below', 'one set had more help')
    assert.equal(judge(target, [set(6, 30), set(6, 30), set(6, 30)]), 'met', 'without the flag the same sets are as before')
    assert.equal(judge(target, [set(6, 25), set(6, 25), set(6, 25)]), 'below', 'less help is not heavier when the weight is a load')
  })

  test('less help than the target beats it, and the top of the range does too', () => {
    assert.equal(judge(target, [set(6, 25), set(6, 25), set(6, 20)], true), 'beat')
    assert.equal(judge(target, [set(6, 25), set(6, 25), set(6, 30)], true), 'met')
    assert.equal(judge(target, [set(8, 30), set(8, 30), set(8, 30)], true), 'beat')
    assert.equal(judge(lift('Assisted dip'), [set(8, 40), set(8, 40), set(8, 40)], true), 'beat', 'no help target: any help counts')
    assert.equal(judge(lift('Assisted dip'), [set(6, 40), set(6, 40), set(6, 40)], true), 'met')
  })

  test('a judged day takes the target of that day and whether each exercise is assisted', () => {
    const day: PlanDay = { name: 'A', exercises: [target, lift('Bench', { weight_kg: 60 })] }
    const w: DoneWorkout = { ...done('w', '2026-01-05', null, 9), exercises: [{ exerciseId: null, title: 'Assisted pull-up', sets: [set(6, 25), set(6, 25), set(6, 25)] }, { exerciseId: null, title: 'Bench', sets: [set(6, 62.5), set(6, 62.5), set(6, 62.5)] }] }
    assert.deepEqual(judgeDay(day, w).exercises.map((e) => e.result), ['below', 'beat'])
    assert.deepEqual(judgeDay(day, w, day.exercises, (e) => e.name.startsWith('Assisted')).exercises.map((e) => e.result), ['beat', 'beat'])
    // Judged against what was in force that day, not the plan as written.
    const raised = [target, lift('Bench', { weight_kg: 65 })]
    assert.deepEqual(judgeDay(day, w, raised, (e) => e.name.startsWith('Assisted')).exercises.map((e) => e.result), ['beat', 'below'])
    assert.deepEqual(judgeDay(day, w, raised).exercises.map((e) => e.exercise), day.exercises, 'the exercise is still as written')
  })
})

describe('judging a done day', () => {
  const sets = (...s: DoneSet[]) => s
  const workout = (...exercises: [string, string | null, DoneSet[]][]): DoneWorkout => ({
    ...done('w', '2026-01-05', null, 9),
    exercises: exercises.map(([title, exerciseId, s]) => ({ exerciseId, title, sets: s })),
  })

  test('each exercise is judged on its working sets; warm-up and drop sets are left out', () => {
    const day: PlanDay = { name: 'A', exercises: [lift('Bench', { weight_kg: 60 }), lift('Row'), lift('Curl')] }
    const r = judgeDay(
      day,
      workout(
        ['Bench', null, sets(set(8, 20, 'warmup'), set(8), set(8), set(8), set(12, 40, 'dropset'))],
        ['row', null, sets(set(6), set(6), set(4))],
        ['Dips', null, sets(set(10, 0), set(10, 0, 'warmup'))],
        ['Lat raise', null, sets(set(12, 8, 'warmup'))],
      ),
    )
    assert.deepEqual(r.exercises.map((e) => [e.exercise.name, e.result, e.sets.length]), [['Bench', 'beat', 3], ['Row', 'below', 3], ['Curl', 'skipped', 0]])
    assert.deepEqual(r.added, [{ name: 'Dips', sets: [set(10, 0)] }, { name: 'Lat raise', sets: [] }])
  })

  test('an exercise done twice in the workout has its sets combined in order', () => {
    const day: PlanDay = { name: 'A', exercises: [lift('Bench', { weight_kg: 60 })] }
    const r = judgeDay(day, workout(['Bench', null, sets(set(8), set(8))], ['Squat', null, sets(set(5))], ['Bench', null, sets(set(8), set(5))]))
    assert.deepEqual(r.exercises[0].sets, [set(8), set(8), set(8), set(5)], 'a single planned entry takes all of them')
    assert.equal(r.exercises[0].result, 'beat')
    assert.deepEqual(r.added.map((a) => a.name), ['Squat'])
  })

  test('an exercise planned twice gets its sets in turn, the last one taking what is left', () => {
    const day: PlanDay = { name: 'A', exercises: [lift('Bench', { sets: 2, weight_kg: 60 }), lift('Row'), lift('bench', { sets: 2, reps_min: 10, reps_max: 12, weight_kg: 50 })] }
    const r = judgeDay(day, workout(['Bench', null, sets(set(8), set(8), set(12, 50), set(12, 50), set(12, 50))], ['Row', null, sets(set(8), set(8), set(8))]))
    assert.deepEqual(r.exercises.map((e) => [e.exercise.name, e.sets.length, e.result]), [['Bench', 2, 'beat'], ['Row', 3, 'beat'], ['bench', 3, 'beat']])
    // Too few sets for both entries: the first is served first.
    const short = judgeDay(day, workout(['Bench', null, sets(set(8), set(8), set(12, 50))]))
    assert.deepEqual(short.exercises.map((e) => [e.sets.length, e.result]), [[2, 'beat'], [0, 'skipped'], [1, 'below']])
  })

  test('the plan\'s exercise id decides, falling back to the name; the first planned entry that fits takes an exercise', () => {
    const day: PlanDay = { name: 'A', exercises: [lift('Bench Press (Barbell)', { exercise_id: 'B1' }), lift('Bench press (barbell)')] }
    const r = judgeDay(day, workout(['Anything', 'B1', sets(set(8), set(8), set(8))], ['bench PRESS (barbell)', 'B2', sets(set(6), set(6), set(6))]))
    assert.deepEqual(r.exercises.map((e) => [e.result, e.sets.length]), [['beat', 3], ['met', 3]])
    assert.deepEqual(r.added, [])
    // Both keys would take it; the first in the plan wins and the other is skipped.
    const both = judgeDay(day, workout(['Bench Press (Barbell)', 'B1', sets(set(8), set(8), set(8))]))
    assert.deepEqual(both.exercises.map((e) => e.result), ['beat', 'skipped'])
  })
})

describe('dates', () => {
  test('isRealDay accepts only calendar dates', () => {
    for (const ok of ['2026-12-22', '2024-02-29', '2000-01-01']) assert.equal(isRealDay(ok), true, ok)
    for (const bad of ['', 'today', '2026-12-32', '2026-02-30', '2025-02-29', '26-12-22', '2026-1-1', '2026-12-22T00:00:00Z', '2026-13-01']) assert.equal(isRealDay(bad), false, bad)
  })
})
