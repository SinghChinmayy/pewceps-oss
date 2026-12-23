import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { dueWeek, hasStarted, isOver, nearlyDone, type DueInput, type WeekFacts } from '../src/workouts/checkin-time.js'

// 2026-01-05 is a Monday: the week of 5 Jan runs to Sunday 11 Jan, the week of 12 Jan to Sunday 18 Jan.
const W1 = '2026-01-05'
const W2 = '2026-01-12'
type Day = WeekFacts['days'][number]
const week = (start: string, days: Day[], covered = true): WeekFacts => ({ week: start, covered, days })
const NONE = week(W1, ['upcoming', 'upcoming', 'upcoming'], false)

/** The input on `today` at `time`, for the week of 5 Jan. */
const on = (today: string, time: string, days: Day[], extra: Partial<DueInput> = {}): DueInput => ({
  today,
  time,
  since: W1,
  thisWeek: week(W1, days),
  lastWeek: week('2025-12-29', ['not_started', 'not_started', 'not_started'], false),
  existing: [],
  ...extra,
})
const due = (i: DueInput) => dueWeek(i)

describe('this week', () => {
  test('is due when every day that could be done is done: Saturday, with the last workout done', () => {
    assert.deepEqual(due(on('2026-01-10', '09:00', ['done', 'done', 'done'])), { week: W1, catchUp: false })
  })

  test('is not due on Saturday when a day is still to do, and not before anything was done or missed', () => {
    assert.equal(due(on('2026-01-10', '23:59', ['done', 'done', 'upcoming'])), null)
    assert.equal(due(on('2026-01-06', '09:00', ['upcoming', 'upcoming', 'upcoming'])), null)
    assert.equal(due(on('2026-01-11', '19:00', ['upcoming', 'upcoming', 'not_started'])), null, 'Sunday evening, but nothing done or missed yet')
  })

  test('on Sunday it is due from 18:00, not at 17:59', () => {
    const days: Day[] = ['done', 'missed', 'upcoming']
    assert.equal(due(on('2026-01-11', '17:59', days)), null)
    assert.deepEqual(due(on('2026-01-11', '18:00', days)), { week: W1, catchUp: false })
    assert.deepEqual(due(on('2026-01-11', '23:59', days)), { week: W1, catchUp: false })
    assert.equal(due(on('2026-01-10', '18:00', days)), null, 'Saturday evening is not Sunday evening')
  })

  test('a day with no weekday stays upcoming until the week is over, so Sunday 18:00 decides', () => {
    const days: Day[] = ['done', 'done', 'upcoming']
    assert.equal(due(on('2026-01-11', '12:00', days)), null)
    assert.deepEqual(due(on('2026-01-11', '18:30', days)), { week: W1, catchUp: false })
  })

  test('days before the plan started do not count: a plan that started mid-week is done when its own days are', () => {
    assert.deepEqual(due(on('2026-01-08', '20:00', ['not_started', 'done', 'done'])), { week: W1, catchUp: false })
    assert.equal(due(on('2026-01-08', '20:00', ['not_started', 'done', 'upcoming'])), null)
    assert.equal(due(on('2026-01-08', '20:00', ['not_started', 'not_started', 'not_started'])), null)
  })

  test('a week the plan does not cover, or that has a check-in, or that came before it was turned on, is not due', () => {
    assert.equal(due(on('2026-01-10', '09:00', ['done', 'done', 'done'], { thisWeek: week(W1, ['done', 'done', 'done'], false) })), null)
    assert.equal(due(on('2026-01-10', '09:00', ['done', 'done', 'done'], { existing: [W1] })), null)
    assert.equal(due(on('2026-01-10', '09:00', ['done', 'done', 'done'], { since: W2 })), null)
    assert.deepEqual(due(on('2026-01-10', '09:00', ['done', 'done', 'done'], { since: W1 })), { week: W1, catchUp: false }, 'the week it was turned on counts')
  })

  test('a week that was missed entirely is checked on Sunday evening', () => {
    assert.deepEqual(due(on('2026-01-11', '18:00', ['missed', 'missed', 'missed'])), { week: W1, catchUp: false })
  })
})

describe('catching up', () => {
  const last = week(W1, ['done', 'missed', 'done'])
  const catchUp = (today: string, extra: Partial<DueInput> = {}): DueInput => ({
    today,
    time: '08:00',
    since: W1,
    thisWeek: week(W2, ['upcoming', 'upcoming', 'upcoming']),
    lastWeek: last,
    existing: [],
    ...extra,
  })

  test('last week is checked on Monday to Wednesday when it has no check-in', () => {
    for (const day of ['2026-01-12', '2026-01-13', '2026-01-14']) assert.deepEqual(due(catchUp(day)), { week: W1, catchUp: true }, day)
  })

  test('not from Thursday: never older than that', () => {
    for (const day of ['2026-01-15', '2026-01-18']) assert.equal(due(catchUp(day)), null, day)
  })

  test('not when last week has one, when it was not covered, or when it came before the feature was turned on', () => {
    assert.equal(due(catchUp('2026-01-12', { existing: [W1] })), null)
    assert.equal(due(catchUp('2026-01-12', { lastWeek: week(W1, ['done', 'missed', 'done'], false) })), null)
    assert.equal(due(catchUp('2026-01-12', { since: W2 })), null)
    assert.equal(due(catchUp('2026-01-12', { lastWeek: week(W1, ['not_started', 'not_started', 'upcoming']) })), null, 'nothing was done or missed')
  })

  test('not when a check-in for a later week exists: that one is the newest', () => {
    assert.equal(due(catchUp('2026-01-13', { existing: [W2] })), null)
  })

  test('this week comes first when both are due', () => {
    assert.deepEqual(due(catchUp('2026-01-12', { thisWeek: week(W2, ['done', 'done', 'done']) })), { week: W2, catchUp: false })
  })
})

describe('what counts as started', () => {
  test('a done or missed day', () => {
    assert.equal(hasStarted(NONE), false)
    assert.equal(hasStarted(week(W1, ['upcoming', 'missed'])), true)
    assert.equal(hasStarted(week(W1, ['done'])), true)
  })
})

describe('the end of the week', () => {
  test('it is over on Sunday from 18:00, and in any later week', () => {
    assert.deepEqual([isOver(W1, '2026-01-10', '23:00'), isOver(W1, '2026-01-11', '17:59'), isOver(W1, '2026-01-11', '18:00'), isOver(W1, '2026-01-12', '00:00')], [false, false, true, true])
  })

  test('it is nearly done with a day done and at most one to come', () => {
    assert.equal(nearlyDone(week(W1, ['done', 'missed', 'upcoming'])), true)
    assert.equal(nearlyDone(week(W1, ['done', 'upcoming', 'upcoming'])), false)
    assert.equal(nearlyDone(week(W1, ['missed', 'missed', 'upcoming'])), false)
    assert.equal(nearlyDone(week(W1, ['done', 'done', 'done'], false)), false)
  })
})
