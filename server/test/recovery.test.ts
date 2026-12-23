import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
import { addDays } from '../src/views.js'
import { ensureSource } from '../src/sources.js'
import { load } from '../src/workouts/progress.js'
import { recoveryInput } from '../src/workouts/recovery-facts.js'
import { readAnswer, readEased, removeAnswer, saveAnswer } from '../src/workouts/recovery-store.js'
import { FITBIT, harness, PHONE } from './helpers.js'
import { kit, plan, TODAY } from './recovery-helpers.js'

let h: Awaited<ReturnType<typeof harness>>
const k = kit(() => h)
beforeEach(async () => {
  h = await harness()
  k.resetVersions()
})
afterEach(async () => {
  mock.timers.reset()
  await h.close()
})

/** The person's clock. Only Date is faked. */
const clock = (stamp: string) => {
  mock.timers.reset()
  mock.timers.enable({ apis: ['Date'], now: Date.parse(`${stamp}Z`) })
}
const recovery = () => h.get('/api/workouts/recovery')
const part = (r: any, id: string) => r.parts.find((p: any) => p.id === id)
const timeZone = (tz: string) => h.call('/api/settings/timezone', 'PUT', { timeZone: tz })

describe('the score from the data', () => {
  test('last night against the usual of the same source, each part with its own sentence', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = await k.sources()
    await k.usual(s)
    await k.night(s, TODAY, 5 + 10 / 60, 60)
    const r = await recovery()
    assert.deepEqual([r.day, r.score, r.level, r.hasPlan, r.question, r.answer], [TODAY, 36, 'low', false, null, null])
    assert.deepEqual(r.parts.map((p: any) => [p.id, p.label, p.effect, p.value]), [['sleep', 'Sleep', 'lower', 33], ['heart', 'Overnight heart rate', 'lower', 40], ['lifting', 'Recent lifting', null, null]])
    assert.deepEqual(r.parts.map((p: any) => p.text), [
      'You slept 5 h 10 min, 1 h 50 min less than usual.',
      'Your overnight heart rate was 60, 5 higher than usual.',
      'No workout in the last 7 days.',
    ])
  })

  test('fragments of one night are summed, a nap is not a night, and a duplicate record is not counted twice', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = await k.sources()
    await k.usual(s)
    await k.sleep(s.sleep, TODAY, 2.5, { end: '03:00:00' })
    await k.sleep(s.sleep, TODAY, 3, { end: '06:30:00' })
    await k.sleep(s.sleep, TODAY, 1, { end: '02:00:00' })
    await k.sleep(s.sleep, TODAY, 1.5, { end: '15:00:00', nap: true })
    await k.readings(s.heart, `${TODAY}T00:30:00Z`, `${TODAY}T03:00:00Z`, 56)
    await k.readings(s.heart, `${TODAY}T03:30:00Z`, `${TODAY}T06:30:00Z`, 56)
    const r = await recovery()
    assert.equal(part(r, 'sleep').text, 'You slept 5 h 30 min, 1 h 30 min less than usual.')
    assert.equal(part(r, 'heart').text, 'Your overnight heart rate was 56, 1 higher than usual.')
  })

  test('the highest-priority source that has the night wins, and its usual comes from its own nights only', async () => {
    clock(`${TODAY}T10:00:00`)
    const fit = await k.sources()
    const phone = await k.sources(PHONE)
    await k.usual({ sleep: fit.sleep, heart: null })
    await k.night({ sleep: fit.sleep, heart: null }, TODAY, 7, 55)
    for (let i = 1; i <= 5; i++) await k.sleep(phone.sleep, addDays(TODAY, -i), 9)
    await k.sleep(phone.sleep, TODAY, 4)
    assert.equal(part(await recovery(), 'sleep').text, 'You slept 7 h, about the same as usual.', 'Fitbit comes first, and the phone\'s nights are not part of its usual')

    await h.db.query(`update source_prefs set enabled = false where type = 'sleep' and source_id = $1`, [fit.sleep])
    const off = part(await recovery(), 'sleep')
    assert.equal(off.text, 'Needs 7 nights to know your usual. It has 5.', 'with Fitbit off the phone has the night, and only its own five nights')

    await h.db.query(`update source_prefs set enabled = true where type = 'sleep' and source_id = $1`, [fit.sleep])
    await h.db.query('update sources set global_enabled = false where id = $1', [fit.sleep])
    assert.match(part(await recovery(), 'sleep').text, /It has 5\./, 'a source that is off everywhere is ignored too')
  })

  test('7 nights make a usual, 6 do not; only the 28 days before today count', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = { sleep: (await k.sources()).sleep, heart: null }
    await k.night(s, TODAY, 7, 55)
    for (let i = 1; i <= 6; i++) await k.sleep(s.sleep, addDays(TODAY, -i), 7)
    await k.sleep(s.sleep, addDays(TODAY, -29), 7)
    const six = part(await recovery(), 'sleep')
    assert.deepEqual([six.value, six.text], [null, 'Needs 7 nights to know your usual. It has 6.'], '29 days back is too old')
    await k.sleep(s.sleep, addDays(TODAY, -28), 7)
    const seven = part(await recovery(), 'sleep')
    assert.deepEqual([seven.value, seven.text], [70, 'You slept 7 h, about the same as usual.'], '28 days back is in')
  })

  test('a night ending today is last night, one that ended yesterday is not', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = await k.sources()
    assert.equal(part(await recovery(), 'sleep').text, 'No sleep recorded yet.')
    await k.usual(s)
    const r = await recovery()
    assert.equal(part(r, 'sleep').text, 'No sleep for last night yet. The last night here is 13 Jan.')
    assert.equal(part(r, 'sleep').value, null)
    assert.equal(part(r, 'heart').text, 'No sleep for last night yet, so there is no night to read your heart rate in.')
    await k.night(s, TODAY, 7, 55, { end: '23:00:00' })
    assert.match(part(await recovery(), 'sleep').text, /^You slept 7 h/, 'ending late in the day is still today')
  })

  test('the day is the person\'s: a night that ends on the 14th in Auckland ended on the 13th in UTC', async () => {
    clock(`${TODAY}T08:00:00`)
    await timeZone('Pacific/Auckland')
    const s = await k.sources()
    // Every night ends 06:30 in Auckland (NZDT, UTC+13), which is 17:30 UTC the day before.
    for (let i = 0; i <= 28; i++) await k.night(s, addDays(TODAY, -i - 1), 7, 55, { end: '17:30:00' })
    const nz = await recovery()
    assert.deepEqual([nz.day, part(nz, 'sleep').text, part(nz, 'heart').text], [TODAY, 'You slept 7 h, about the same as usual.', 'Your overnight heart rate was 55, about the same as usual.'])
    await timeZone('UTC')
    const utc = await recovery()
    assert.equal(part(utc, 'sleep').text, 'No sleep for last night yet. The last night here is 13 Jan.')
  })
})

describe('the heart rate of the night', () => {
  test('a source counts for a night when its readings cover half of the sleep; readings outside the sleep are never used', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = await k.sources()
    await k.usual(s)
    await k.sleep(s.sleep, TODAY, 7)
    const start = Date.parse(`${TODAY}T06:30:00Z`) - 7 * 3_600_000
    const minutes = (n: number) => new Date(start + n * 60_000)
    await k.readings(s.heart, minutes(0), minutes(167), 70)
    assert.equal(part(await recovery(), 'heart').text, 'Too little heart-rate data for last night. It needs readings for 50% of your sleep.', '167 of 420 minutes')
    await k.readings(s.heart, minutes(167), minutes(210), 70)
    assert.equal(part(await recovery(), 'heart').text, 'Your overnight heart rate was 70, 15 higher than usual.', '210 of 420 minutes is half')
    // A busy day and an evening run are not the night.
    await k.readings(s.heart, `${TODAY}T08:00:00Z`, `${TODAY}T20:00:00Z`, 150)
    await k.readings(s.heart, minutes(-120), minutes(0), 160)
    assert.equal(part(await recovery(), 'heart').value, 0)
    assert.equal(part(await recovery(), 'heart').text, 'Your overnight heart rate was 70, 15 higher than usual.')
  })

  test('with no readings at all it says so; with too few it falls to the next source, whose own nights are the usual', async () => {
    clock(`${TODAY}T10:00:00`)
    const fit = await k.sources()
    const phone = await k.sources(PHONE)
    await k.usual(fit)
    await k.sleep(fit.sleep, TODAY, 7)
    assert.equal(part(await recovery(), 'heart').text, 'No heart-rate data for last night.')
    const start = Date.parse(`${TODAY}T06:30:00Z`) - 7 * 3_600_000
    await k.readings(fit.heart, new Date(start), new Date(start + 100 * 60_000), 80)
    assert.match(part(await recovery(), 'heart').text, /^Too little/)
    // The phone has the whole night, and 28 nights of its own at 50.
    for (let i = 1; i <= 28; i++) {
      const end = Date.parse(`${addDays(TODAY, -i)}T06:30:00Z`)
      await k.readings(phone.heart, new Date(end - 7 * 3_600_000), new Date(end), 50)
    }
    await k.readings(phone.heart, new Date(start), `${TODAY}T06:30:00Z`, 52)
    assert.equal(part(await recovery(), 'heart').text, 'Your overnight heart rate was 52, 2 higher than usual.', 'Fitbit\'s 55 is not the usual of the phone')
    // A source that is off is not asked.
    await h.db.query(`update source_prefs set enabled = false where type = 'heart_rate' and source_id = $1`, [phone.heart])
    assert.match(part(await recovery(), 'heart').text, /^Too little/)
  })

  test('the resting rate is the 10th percentile of the night, not the average', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = await k.sources()
    await k.usual(s)
    await k.sleep(s.sleep, TODAY, 7)
    const start = Date.parse(`${TODAY}T06:30:00Z`) - 7 * 3_600_000
    // 63 minutes at 50, 357 at 80: the 10th percentile is 50, the average 75.5.
    await k.readings(s.heart, new Date(start), new Date(start + 63 * 60_000), 50)
    await k.readings(s.heart, new Date(start + 63 * 60_000), `${TODAY}T06:30:00Z`, 80)
    assert.equal(part(await recovery(), 'heart').text, 'Your overnight heart rate was 50, 5 lower than usual.')
  })
})

describe('a past day', () => {
  test('uses only what lies before or on that day', async () => {
    clock(`${TODAY}T10:00:00`)
    const s = await k.sources()
    await k.usual(s)
    await k.night(s, TODAY, 4, 70)
    const lift = (id: string, start: string) => k.putWorkout({ id, title: id, start_time: start, exercises: [] } as any)
    await lift('before', '2026-01-08T09:00:00Z')
    await lift('after', '2026-01-12T09:00:00Z')
    const ctx = await load(h.db)
    const past = await recoveryInput(h.db, ctx, '2026-01-10')
    assert.deepEqual([past.sleep.hours, past.sleep.usual.length, past.heart.night, past.heart.usual.length], [7, 24, 55, 24], 'the nights of the 11th to the 14th are not part of it')
    assert.deepEqual(past.lifting.recent, 1, 'the workout of the 12th is later')
    const now = await recoveryInput(h.db, ctx, TODAY)
    assert.deepEqual([now.sleep.hours, now.sleep.usual.length, now.heart.night, now.lifting.recent], [4, 28, 70, 2])
    // A day before any data has no night at all, and says which is the first it knows of.
    const none = await recoveryInput(h.db, ctx, '2025-12-01')
    assert.deepEqual([none.sleep, none.heart.why], [{ hours: null, latest: null, usual: [] }, 'sleep'])
  })
})

describe('with no heart-rate source at all', () => {
  test('there is sleep and a reason for the missing heart rate, and no readings are asked for', async () => {
    clock(`${TODAY}T10:00:00`)
    const sleep = await ensureSource(h.db, 'sleep', 'health_connect', FITBIT)
    await k.usual({ sleep, heart: null })
    await k.sleep(sleep, TODAY, 7)
    const r = await recovery()
    assert.deepEqual([part(r, 'sleep').value, part(r, 'heart').text], [70, 'No heart-rate data for last night.'])
  })
})

describe('the stored answer', () => {
  test('one row a day: the first of two for the same plan day stands, another plan day replaces it, and removing is by the row that was read', async () => {
    await k.putPlan()
    await k.putPlan(plan(), '2026-01-02T00:00:00Z')
    const now = new Date('2026-01-14T10:00:00Z')
    const first = await saveAnswer(h.db, { day: TODAY, version: 1, index: 1, choice: 'easier', score: 30 }, now)
    const second = await saveAnswer(h.db, { day: TODAY, version: 1, index: 1, choice: 'keep', score: 31 }, new Date(now.getTime() + 1000))
    assert.deepEqual(second, first, 'the row that stands is returned, the new one is not stored')
    assert.deepEqual(await readEased(h.db), [first])
    const moved = await saveAnswer(h.db, { day: TODAY, version: 2, index: 1, choice: 'keep', score: 31 }, new Date(now.getTime() + 2000))
    assert.deepEqual([moved.version, moved.choice, moved.score], [2, 'keep', 31])
    assert.deepEqual(await readEased(h.db), [], 'only "easier" answers are read for the week')
    await removeAnswer(h.db, first)
    assert.deepEqual(await readAnswer(h.db, TODAY), moved, 'a row that is not the one that was read stays')
    await removeAnswer(h.db, moved)
    assert.equal(await readAnswer(h.db, TODAY), null)
  })
})
