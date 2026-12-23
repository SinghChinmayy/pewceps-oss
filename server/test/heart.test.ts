import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { at, day, FITBIT, harness, heart, OW_KEY, PHONE, src, USER } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const count = async () => (await h.db.query('select count(*)::int n from heart_rate')).rows[0].n
const view = (d?: string) => h.get(`/api/heart-rate${d ? `?day=${d}` : ''}`)
const state = async () => (await h.get('/api/state')).sync.find((s: any) => s.type === 'heart_rate')
/** The days whose readings were requested since the log was cleared. */
const daysRead = () => [
  ...new Set(
    h.mock.log
      .filter((u) => u.includes('types=heart_rate') && u.includes('resolution=raw'))
      .map((u) => new URL(u, 'http://x').searchParams.get('start_time')!.slice(0, 10)),
  ),
]
const fitbit = src(FITBIT)

/** Three readings on each of the days, `ago` days back. */
function seed(...agos: number[]) {
  for (const ago of agos) {
    for (const [time, bpm] of [['08:00:00', 60], ['08:00:30', 70], ['09:00:00', 110]] as const) {
      h.mock.samples.push(heart(at(ago, time), bpm + ago, fitbit))
    }
  }
}

describe('heart rate', () => {
  test('imports all history once; a repeat reads and adds nothing', async () => {
    seed(400, 30, 2, 1)
    await h.connect()
    assert.equal(await count(), 12)
    assert.deepEqual(daysRead(), [day(1), day(2), day(30), day(400)], 'newest first')
    assert.equal((await state()).count, 12)
    assert.ok((await state()).lastSuccess)

    h.mock.log.length = 0
    await h.syncer.run()
    assert.deepEqual(daysRead(), [])
    assert.equal(await count(), 12)

    await h.syncer.run(true)
    assert.equal(daysRead().length, 4, 're-read all history covers heart rate')
    assert.equal(await count(), 12)
  })

  test('later syncs read only changed days, including late and corrected data', async () => {
    seed(30, 5, 1)
    await h.connect()
    h.mock.log.length = 0
    h.mock.samples.push(heart(at(5, '20:00:00'), 90, fitbit))
    h.mock.samples.find((s) => s.timestamp === at(30, '08:00:00')).value = 55
    await h.syncer.run()
    assert.deepEqual(daysRead(), [day(5), day(30)])
    assert.equal(await count(), 10)
    assert.equal((await view(day(30))).sources[0].stats.min, 55)
  })

  test('a failed import keeps the finished days and resumes with the rest', async () => {
    seed(3, 2, 1)
    h.mock.fail = { match: new RegExp(`types=heart_rate&resolution=raw.*start_time=${day(2)}`), fromPage: 2, status: 500 }
    await h.connect()
    assert.equal(await count(), 3, 'the newest day is committed, the half-read one is not')
    assert.match((await state()).lastError, /HTTP 500/)

    h.mock.fail = null
    h.mock.log.length = 0
    await h.syncer.run()
    assert.deepEqual(daysRead(), [day(2), day(3)])
    assert.equal(await count(), 9)
    assert.equal((await state()).lastError, null)
  })

  test('nothing stored is removed by a failed or empty re-read', async () => {
    seed(2, 1)
    await h.connect()
    h.mock.fail = { match: /types=heart_rate/, fromPage: 1, status: 500 }
    await h.syncer.run(true)
    assert.equal(await count(), 6)
    h.mock.fail = null
    h.mock.samples = []
    await h.syncer.run(true)
    assert.equal(await count(), 6)
  })

  test('another user replaces the readings, but only after their data was read', async () => {
    seed(2, 1)
    await h.connect()
    await h.db.query(`update settings set value = '"someone-else"' where key = 'heartRateUser'`)
    h.mock.samples = [heart(at(1, '10:00:00'), 80, fitbit)]
    h.mock.fail = { match: /types=heart_rate&resolution=raw/, fromPage: 1, status: 500 }
    await h.syncer.run()
    assert.equal(await count(), 6)
    h.mock.fail = null
    await h.call('/api/connections/openwearables', 'PUT', { baseUrl: h.mockUrl, apiKey: OW_KEY, userId: USER })
    await h.syncer.run()
    assert.equal(await count(), 1)
  })

  test('the day view is per minute, per source, with priority and switches', async () => {
    seed(3, 2)
    h.mock.samples.push(heart(at(2, '08:00:10'), 200, src(PHONE)), heart(at(2, '08:00:00'), 40, src('google_health_api', 'google_health')))
    await h.connect()
    const v = await view()
    assert.equal(v.day, day(2))
    assert.equal(v.first, day(3))
    assert.deepEqual(v.sources.map((s: any) => [s.name, s.on]), [['Fitbit', true], ['Phone', true], ['Google Health cloud: google_health_api', false]])
    const [fit, phone, cloud] = v.sources
    assert.deepEqual(fit.stats, { min: 62, avg: 82, max: 112 })
    assert.deepEqual(phone.stats, { min: 200, avg: 200, max: 200 })
    assert.equal(cloud.stats, null, 'switched off')
    const at8 = Date.parse(at(2))
    assert.deepEqual(v.points.filter((p: any) => p.t === at8), [
      { t: at8, sourceId: fit.id, min: 62, avg: 67, max: 72 },
      { t: at8, sourceId: phone.id, min: 200, avg: 200, max: 200 },
    ])
    assert.equal(v.points.length, 3)

    const card = async () => (await h.get('/api/home')).cards.find((c: any) => c.type === 'heart_rate')
    assert.equal((await card()).latest.value, 82)
    await h.call('/api/preferences/heart_rate', 'PUT', { order: [phone.id, fit.id, cloud.id] })
    assert.equal((await card()).latest.value, 200)
    await h.call('/api/preferences/heart_rate', 'PUT', { enabled: { id: phone.id, value: false } })
    assert.equal((await view()).points.length, 2)
    await h.call(`/api/sources/${fit.id}`, 'PUT', { globalEnabled: false })
    assert.equal((await view()).points.length, 0)
    assert.equal((await card()).latest, null)

    assert.equal((await h.call('/api/heart-rate?day=2026-02-31')).status, 400)
    assert.equal((await h.call('/api/heart-rate?day=yesterday')).status, 400)
    assert.equal((await h.call('/api/data/heart_rate')).status, 400)
    assert.equal((await h.call('/api/data/heart_rate/records')).status, 400)
  })

  test('days follow the time zone in settings', async () => {
    // 20:00 UTC is 01:30 the next day in India.
    h.mock.samples.push(heart(at(3, '20:00:00'), 70, fitbit, '+05:30'))
    await h.connect()
    assert.equal((await view()).day, day(3))
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Asia/Calcutta' })
    const v = await view()
    assert.equal(v.day, day(2))
    assert.equal(v.points.length, 1)
    assert.equal(v.end - v.start, 86_400_000)
    assert.equal((await view(day(3))).points.length, 0)
  })
})
