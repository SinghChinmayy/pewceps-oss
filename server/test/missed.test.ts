import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { fitMissed, inOrder, seconds, type MissedDay, type MissedInput } from '../src/workouts/missed.js'
import type { PlanExercise } from '../src/workouts/sets.js'
import { written } from '../src/workouts/targets.js'

// The week of Monday 2026-01-05. Every exercise is 3 sets with the default rest: 3 x (120 + 40) s = 8 minutes.
const WEEK = '2026-01-05'
const ex = (name: string, extra: Partial<PlanExercise> = {}): PlanExercise => ({ name, exercise_id: name, sets: 3, reps_min: 8, reps_max: 12, ...extra })
const DATES: Record<string, string> = { mon: '2026-01-05', tue: '2026-01-06', wed: '2026-01-07', thu: '2026-01-08', fri: '2026-01-09' }
type Row = string | [string, { skipped?: boolean } & Partial<PlanExercise>]
const day = (index: number, name: string, weekday: string | null, status: MissedDay['status'], ...rows: Row[]): MissedDay => ({
  index, name, weekday, date: weekday ? DATES[weekday] : null, status,
  exercises: rows.map((r) => {
    const [n, { skipped = false, ...rest }] = typeof r === 'string' ? [r, {}] : r
    const planned = ex(n, rest)
    return { planned, sets: planned.sets, target: written(planned), skipped }
  }),
})
const input = (days: MissedDay[], extra: Partial<MissedInput> = {}): MissedInput => ({
  weekStart: WEEK, days, trained: () => false, priority: [], musclesOf: () => [], sessionMinutes: null, removed: new Set(), ...extra,
})
const names = (m: ReturnType<typeof fitMissed>) => ({
  fitted: Object.fromEntries([...m.fitted].map(([i, list]) => [i, list.map((f) => f.exercise.name)])),
  dropped: m.dropped.map((d) => d.exercise.name),
})

describe('estimating a session', () => {
  test('sets times rest plus a set, or the hold when timed, plus warm-up sets', () => {
    assert.equal(seconds(ex('A'), written(ex('A'))), 3 * (120 + 40))
    assert.equal(seconds(ex('A', { rest_s: 60, warmup_sets: 2 }), written(ex('A'))), 3 * (60 + 40) + 2 * 60)
    assert.equal(seconds(ex('A', { rest_s: 0 }), written(ex('A'))), 3 * 40, 'no rest is no rest, not the default')
    const plank = ex('Plank', { reps_min: undefined, reps_max: undefined, duration_s: 60, sets: 2, rest_s: 30 })
    assert.equal(seconds(plank, written(plank)), 2 * (30 + 60))
    // The sets asked that week decide the count: an easier week takes less time.
    assert.equal(seconds(ex('A', { warmup_sets: 1 }), written(ex('A')), 2), 2 * (120 + 40) + 60)
    // The current target decides the hold, not the plan as written.
    assert.equal(seconds(plank, { duration_s: 90 }), 2 * (30 + 90))
  })

  test('days go in date order, the ones that fit any weekday last', () => {
    const d = (index: number, weekday: string | null) => day(index, 'x', weekday, 'upcoming')
    assert.deepEqual([d(0, null), d(1, 'fri'), d(2, 'mon'), d(3, null), d(4, 'mon')].sort(inOrder).map((x) => x.index), [2, 4, 1, 0, 3])
  })
})

describe('missed work', () => {
  const missed = day(0, 'Push', 'mon', 'missed', 'Bench', 'Press', 'Dip')
  const upcoming = day(1, 'Pull', 'fri', 'upcoming', 'Row')

  test('exercises of a missed day go to the first upcoming day with room, each with its own target', () => {
    const m = fitMissed(input([missed, upcoming]))
    assert.deepEqual(names(m), { fitted: { 1: ['Bench', 'Press'] }, dropped: ['Dip'] })
    assert.deepEqual(m.fitted.get(1)![0], {
      id: 'fit-2026-01-05-Bench', exercise: ex('Bench'), setsAsked: 3, target: written(ex('Bench')),
      fromDay: { index: 0, name: 'Push', weekday: 'mon', date: '2026-01-05' }, reason: 'You missed Push on Monday. It fits in here.',
    })
    assert.deepEqual(m.dropped, [{ id: 'fit-2026-01-05-Dip', exercise: ex('Dip'), fromDay: { index: 0, name: 'Push', weekday: 'mon', date: '2026-01-05' }, reason: 'The days left this week already have extra exercises.', removed: false }])
  })

  test('with no session length, at most two go to a day, the rest to the next day with room', () => {
    const days = [missed, day(1, 'Pull', 'wed', 'upcoming', 'Row'), day(2, 'Legs', 'fri', 'upcoming', 'Squat')]
    assert.deepEqual(names(fitMissed(input(days))), { fitted: { 1: ['Bench', 'Press'], 2: ['Dip'] }, dropped: [] })
  })

  test('with a session length the day, additions included, must fit it, and never more than three are added', () => {
    // Row is 8 minutes: with 25 minutes there is room for two 8-minute exercises (24), not a third.
    assert.deepEqual(names(fitMissed(input([missed, upcoming], { sessionMinutes: 25 }))), { fitted: { 1: ['Bench', 'Press'] }, dropped: ['Dip'] })
    const none = fitMissed(input([missed, upcoming], { sessionMinutes: 25 }))
    assert.equal(none.dropped[0].reason, 'It does not fit in the 25-minute sessions on the days left this week.')
    // Exactly full is fine.
    assert.deepEqual(names(fitMissed(input([missed, upcoming], { sessionMinutes: 24 }))).fitted, { 1: ['Bench', 'Press'] })
    // A long session does not lift the limit of three.
    const four = day(0, 'Big', 'mon', 'missed', 'A', 'B', 'C', 'D')
    assert.deepEqual(names(fitMissed(input([four, upcoming], { sessionMinutes: 300 }))), { fitted: { 1: ['A', 'B', 'C'] }, dropped: ['D'] })
    const m = fitMissed(input([four, upcoming], { sessionMinutes: 300 }))
    assert.equal(m.dropped[0].reason, 'The days left this week already have extra exercises.')
  })

  test('long sessions hold more: 90 minutes stop at the third exercise, 180 do not', () => {
    // Nine 8-minute exercises are 72 minutes; each extra one is 8 more. 90 fits two (88), 180 fits the three that may be added.
    const full = day(1, 'Long', 'wed', 'upcoming', ...Array.from({ length: 9 }, (_, i) => `L${i}`))
    const three = day(0, 'Big', 'mon', 'missed', 'A', 'B', 'C')
    assert.deepEqual(names(fitMissed(input([three, full], { sessionMinutes: 90 }))), { fitted: { 1: ['A', 'B'] }, dropped: ['C'] })
    assert.deepEqual(names(fitMissed(input([three, full], { sessionMinutes: 180 }))), { fitted: { 1: ['A', 'B', 'C'] }, dropped: [] })
  })

  test('in an easier week the fewer sets asked decide what fits, and the fitted exercise says the sets asked', () => {
    const fewer = (d: MissedDay): MissedDay => ({ ...d, exercises: d.exercises.map((x) => ({ ...x, sets: 2 })) })
    // As written, 25 minutes hold Row and two more: Dip does not fit. With 2 sets each (about 5 minutes) all three fit.
    assert.deepEqual(names(fitMissed(input([missed, upcoming], { sessionMinutes: 25 }))).dropped, ['Dip'])
    const m = fitMissed(input([fewer(missed), fewer(upcoming)], { sessionMinutes: 25 }))
    assert.deepEqual(names(m), { fitted: { 1: ['Bench', 'Press', 'Dip'] }, dropped: [] })
    assert.deepEqual(m.fitted.get(1)!.map((f) => [f.setsAsked, f.exercise.sets]), [[2, 3], [2, 3], [2, 3]], 'the exercise stays as written')
    // 6 minutes hold the day's own Row (2 sets, about 5 minutes) and nothing else.
    assert.deepEqual(names(fitMissed(input([fewer(missed), fewer(upcoming)], { sessionMinutes: 6 }))).dropped, ['Bench', 'Press', 'Dip'])
  })

  test('a day already over the session length takes nothing; the next day may', () => {
    const long = day(3, 'Long', 'wed', 'upcoming', ...Array.from({ length: 9 }, (_, i) => `L${i}`))
    assert.deepEqual(names(fitMissed(input([missed, long, upcoming], { sessionMinutes: 60 }))), { fitted: { 1: ['Bench', 'Press', 'Dip'] }, dropped: [] })
  })

  test('a day with no weekday comes after the dated days', () => {
    const any = day(3, 'Any', null, 'upcoming', 'Row')
    assert.deepEqual(names(fitMissed(input([missed, any, upcoming]))).fitted, { 1: ['Bench', 'Press'], 3: ['Dip'] })
  })

  test('no days left: everything is dropped, with why', () => {
    const m = fitMissed(input([missed, day(1, 'Pull', 'wed', 'done', 'Row')]))
    assert.deepEqual(names(m), { fitted: {}, dropped: ['Bench', 'Press', 'Dip'] })
    assert.ok(m.dropped.every((d) => d.reason === 'There is no workout day left this week.' && !d.removed))
    assert.deepEqual(names(fitMissed(input([]))), { fitted: {}, dropped: [] })
  })

  test('an exercise skipped in a done day is a candidate; one done is not', () => {
    const done = day(0, 'Push', 'mon', 'done', 'Bench', ['Press', { skipped: true }], ['Dip', { skipped: false }])
    const m = fitMissed(input([done, upcoming]))
    assert.deepEqual(names(m), { fitted: { 1: ['Press'] }, dropped: [] })
    assert.equal(m.fitted.get(1)![0].reason, 'You skipped it in Push on Monday. It fits in here.')
  })

  test('reasons name the day without a weekday plainly', () => {
    const any = day(0, 'Anytime', null, 'done', ['Press', { skipped: true }])
    assert.equal(fitMissed(input([any, upcoming])).fitted.get(1)![0].reason, 'You skipped it in Anytime. It fits in here.')
    const gone = day(0, 'Anytime', null, 'missed', 'Press')
    assert.equal(fitMissed(input([gone, upcoming])).fitted.get(1)![0].reason, 'You missed Anytime. It fits in here.')
  })

  test('not candidates: already trained this week (in any workout), already on an upcoming day, not started days', () => {
    const days = [day(0, 'Push', 'mon', 'missed', 'Bench', 'Press', 'Dip'), day(1, 'Pull', 'fri', 'upcoming', 'Row', 'Dip'), day(2, 'Later', 'tue', 'not_started', 'Curl')]
    const m = fitMissed(input(days, { trained: (e) => e.name === 'Bench' }))
    assert.deepEqual(names(m), { fitted: { 1: ['Press'] }, dropped: [] })
  })

  test('the same exercise missed on two days is moved once', () => {
    const days = [day(0, 'Push', 'mon', 'missed', 'Bench'), day(3, 'Push 2', 'tue', 'missed', 'Bench'), upcoming]
    const m = fitMissed(input(days))
    assert.deepEqual(names(m).fitted, { 1: ['Bench'] })
    assert.equal(m.fitted.get(1)![0].fromDay.index, 0, 'from the older day')
  })

  test('order: priority muscles first, then the position in the day, then the older day', () => {
    const days = [
      day(0, 'Push', 'mon', 'missed', 'Bench', 'Fly', 'Dip'),
      day(1, 'Pull', 'tue', 'missed', 'Row', 'Curl', 'Face pull'),
      day(2, 'Legs', 'wed', 'missed', 'Squat', 'Calf raise'),
      day(3, 'Later', 'fri', 'upcoming', 'Plank'),
    ]
    const muscles: Record<string, string[]> = { 'Calf raise': ['calves'], Curl: ['biceps', 'forearms'], Fly: ['chest'] }
    const order = (priority: string[]) => fitMissed(input(days, { priority, musclesOf: (e) => muscles[e.name] ?? [], sessionMinutes: 300 }))
    assert.deepEqual([...order([]).fitted.get(3)!.map((f) => f.exercise.name), ...order([]).dropped.map((d) => d.exercise.name)], ['Bench', 'Row', 'Squat', 'Fly', 'Curl', 'Calf raise', 'Dip', 'Face pull'], 'position, then the older day; main lifts first')
    const mine = order(['biceps', 'calves'])
    assert.deepEqual([...mine.fitted.get(3)!.map((f) => f.exercise.name), ...mine.dropped.map((d) => d.exercise.name)], ['Curl', 'Calf raise', 'Bench', 'Row', 'Squat', 'Fly', 'Dip', 'Face pull'])
    assert.deepEqual(order(['chest']).fitted.get(3)!.map((f) => f.exercise.name), ['Fly', 'Bench', 'Row'])
  })

  test('removed exercises are listed as removed and do not take room', () => {
    const m = fitMissed(input([missed, upcoming], { removed: new Set(['fit-2026-01-05-Bench']) }))
    assert.deepEqual(names(m), { fitted: { 1: ['Press', 'Dip'] }, dropped: ['Bench'] })
    assert.deepEqual([m.dropped[0].id, m.dropped[0].reason, m.dropped[0].removed], ['fit-2026-01-05-Bench', 'You removed it.', true])
  })

  test('the current target is carried, and sets, rest and timed holds set the size', () => {
    const plank = day(0, 'Core', 'mon', 'missed', ['Plank', { reps_min: undefined, reps_max: undefined, duration_s: 600, sets: 3, rest_s: 0 }])
    plank.exercises[0].target = { duration_s: 600 }
    // 3 x 600 s = 30 minutes.
    assert.deepEqual(names(fitMissed(input([plank, upcoming], { sessionMinutes: 30 }))).dropped, ['Plank'], 'with the day\'s own 8 minutes it does not fit')
    assert.deepEqual(names(fitMissed(input([plank, day(1, 'Pull', 'fri', 'upcoming', 'Row')], { sessionMinutes: 38 }))).fitted, { 1: ['Plank'] })
    assert.deepEqual(fitMissed(input([plank, upcoming], { sessionMinutes: 90 })).fitted.get(1)![0].target, { duration_s: 600 })
  })
})

describe('an easier day takes no missed work', () => {
  const missed = day(0, 'Push', 'mon', 'missed', 'Bench', 'Press')
  const easy = { ...day(1, 'Pull', 'wed', 'upcoming', 'Row'), eased: true }
  const open = day(2, 'Legs', 'fri', 'upcoming', 'Squat')

  test('it goes to the next day that is not easier', () => {
    assert.deepEqual(names(fitMissed(input([missed, easy, open]))), { fitted: { 2: ['Bench', 'Press'] }, dropped: [] })
    assert.deepEqual(names(fitMissed(input([missed, { ...easy, eased: false }, open]))), { fitted: { 1: ['Bench', 'Press'] }, dropped: [] }, 'a day that is not eased takes it, first in date order')
  })

  test('with no other day it is dropped, and says why', () => {
    const m = fitMissed(input([missed, easy]))
    assert.deepEqual(names(m), { fitted: {}, dropped: ['Bench', 'Press'] })
    assert.deepEqual([...new Set(m.dropped.map((d) => d.reason))], ['Today was made easier.'])
  })

  test('the reasons for the other days are as before when a day is easier', () => {
    const tight = input([missed, easy, open], { sessionMinutes: 10 })
    assert.equal(fitMissed(tight).dropped.at(-1)!.reason, 'It does not fit in the 10-minute sessions on the days left this week.')
    const full = fitMissed(input([missed, easy, open, day(3, 'Core', 'sat', 'upcoming', 'Plank')]))
    assert.deepEqual(names(full), { fitted: { 2: ['Bench', 'Press'] }, dropped: [] })
    assert.equal(fitMissed(input([day(0, 'Push', 'mon', 'missed', 'A', 'B', 'C', 'D'), easy, open])).dropped.at(-1)!.reason, 'The days left this week already have extra exercises.')
  })
})
