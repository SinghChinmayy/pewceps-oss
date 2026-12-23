import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { MealTimeError, resolveMealTime, typeAt } from '../src/nutrition/mealtime.js'

const tz = 'Asia/Kolkata'
// 14:30 on 2026-12-22 in Kolkata; and 00:30 the same day, which is still 21 Dec in UTC.
const afternoon = new Date('2026-12-22T09:00:00Z')
const night = new Date('2026-12-21T19:00:00Z')
const at = (now: Date, input: Record<string, string> = {}) => resolveMealTime({ now, tz, ...input } as never)

describe('meal type by the clock', () => {
  test('window edges', () => {
    const edges: [string, string][] = [['00:00', 'snack'], ['03:59', 'snack'], ['04:00', 'breakfast'], ['10:59', 'breakfast'], ['11:00', 'lunch'], ['15:59', 'lunch'], ['16:00', 'snack'], ['18:59', 'snack'], ['19:00', 'dinner'], ['23:59', 'dinner']]
    for (const [time, type] of edges) assert.equal(typeAt(time), type, time)
  })
})

describe('resolveMealTime', () => {
  test('nothing given is now, typed by the clock and marked inferred', () => {
    assert.deepEqual(at(afternoon), { type: 'lunch', type_inferred: true, day: '2026-12-22', time: '14:30', time_inferred: false })
  })

  test('the local day, not the UTC day, even just after midnight', () => {
    assert.deepEqual(at(night), { type: 'snack', type_inferred: true, day: '2026-12-22', time: '00:30', time_inferred: false })
    assert.equal((at(night, { type: 'dinner' }) as any).time, '00:30')
  })

  test('a named meal far from now takes its typical time if that is past, else now', () => {
    assert.deepEqual(at(afternoon, { type: 'breakfast' }), { type: 'breakfast', type_inferred: false, day: '2026-12-22', time: '09:00', time_inferred: true })
    assert.deepEqual(at(afternoon, { type: 'dinner' }), { type: 'dinner', type_inferred: false, day: '2026-12-22', time: '14:30', time_inferred: false })
    assert.equal((at(afternoon, { type: 'lunch' }) as any).time, '14:30')
  })

  test('a hint beats the clock for the type, is marked inferred, and does not move the time', () => {
    assert.deepEqual(at(afternoon, { type_hint: 'breakfast' }), { type: 'breakfast', type_inferred: true, day: '2026-12-22', time: '14:30', time_inferred: false })
    assert.equal((at(afternoon, { type: 'dinner', type_hint: 'breakfast' }) as any).type, 'dinner')
  })

  test('a date without a time uses the typical time of the type or hint, or asks', () => {
    assert.deepEqual(at(afternoon, { date: '2026-12-20', type: 'lunch' }), { type: 'lunch', type_inferred: false, day: '2026-12-20', time: '13:30', time_inferred: true })
    assert.deepEqual(at(afternoon, { date: '2026-12-20', type_hint: 'dinner' }), { type: 'dinner', type_inferred: true, day: '2026-12-20', time: '20:30', time_inferred: true })
    // Today, with a typical time still ahead: now.
    assert.deepEqual(at(afternoon, { date: '2026-12-22', type: 'snack' }), { type: 'snack', type_inferred: false, day: '2026-12-22', time: '14:30', time_inferred: false })
    const ask = at(afternoon, { date: '2026-12-20' }) as any
    assert.deepEqual(ask.choices, ['Breakfast, about 09:00', 'Lunch, about 13:30', 'Snack, about 17:00', 'Dinner, about 20:30'])
    assert.match(ask.ask, /2026-12-20/)
  })

  test('a time without a date is today, typed by that time; a time still ahead today asks', () => {
    assert.deepEqual(at(afternoon, { time: '08:15' }), { type: 'breakfast', type_inferred: true, day: '2026-12-22', time: '08:15', time_inferred: false })
    // The person's type beats the clock.
    assert.equal((at(afternoon, { time: '08:15', type: 'lunch' }) as any).type, 'lunch')
    const ask = at(afternoon, { time: '18:00' }) as any
    assert.deepEqual(ask.choices, ['Yesterday at 18:00', 'Another time'])
    assert.deepEqual(at(afternoon, { time: '14:30' }), { type: 'lunch', type_inferred: true, day: '2026-12-22', time: '14:30', time_inferred: false })
  })

  test('a date and a time are taken as given; a future date is refused', () => {
    assert.deepEqual(at(afternoon, { date: '2026-12-21', time: '23:10' }), { type: 'dinner', type_inferred: true, day: '2026-12-21', time: '23:10', time_inferred: false })
    assert.throws(() => at(afternoon, { date: '2026-12-23' }), MealTimeError)
    // 23 Dec in UTC has not come in Kolkata either way; 22 Dec has come there but not in UTC yet.
    assert.equal((at(night, { date: '2026-12-22', time: '00:10' }) as any).day, '2026-12-22')
  })
})
