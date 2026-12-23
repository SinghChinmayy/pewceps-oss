import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import {
  at, day, FIT, FITBIT, harness, HEVY_KEY, hevyWorkout, OW_KEY, owWorkout, PHONE, sample, sleepSession, src, USER,
} from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const count = async (table: string) => (await h.db.query(`select count(*)::int n from ${table}`)).rows[0].n
const counts = async () => Promise.all(['weight', 'steps', 'sleep', 'workouts', 'measurements'].map(count))
const view = (type: string, range = 'all') => h.get(`/api/data/${type}?range=${range}`)
const idOf = async (app: string, provider = 'health_connect') =>
  (await h.db.query('select id from sources where app = $1 and provider = $2', [app, provider])).rows[0].id as number
const pointsOf = (v: any, id: number) => v.points.filter((p: any) => p.sourceId === id).map((p: any) => [p.day, p.value])
const card = async (type: string) => (await h.get('/api/home')).cards.find((c: any) => c.type === type)

function seed() {
  const m = h.mock
  for (const ago of [400, 100, 3, 2, 1]) m.samples.push(sample('weight', at(ago), 70 + ago / 100, src(FITBIT)))
  for (const ago of [100, 3, 2, 1]) {
    m.samples.push(sample('steps', at(ago, '09:00:00'), 1000, src(FITBIT)))
    m.samples.push(sample('steps', at(ago, '17:00:00'), 500, src(FITBIT)))
    m.sleep.push(sleepSession(at(ago + 1, '23:00:00'), at(ago, '06:00:00'), 420, src(FITBIT)))
    m.workouts.push(owWorkout(at(ago, '10:00:00'), at(ago, '10:30:00'), src('com.nike.plusgps')))
  }
  m.hevyWorkouts.push(...[100, 3, 2, 1].map((ago) => hevyWorkout(`h${ago}`, at(ago, '18:00:00'), `Push ${ago}`)))
  m.measurements.push({ date: day(2), weight_kg: 69, waist: 80 }, { date: day(100), fat_percent: 18 }, { date: day(200), weight_kg: 72 })
}

describe('fetching', () => {
  test('first sync reads all history through every page; a repeat changes nothing', async () => {
    seed()
    await h.connect()
    const first = await counts()
    assert.deepEqual(first, [5 + 2, 8, 4, 4 + 4, 3])
    assert.ok(h.mock.log.some((u) => u.includes('cursor=2')), 'followed cursors')
    assert.ok(h.mock.log.some((u) => u.includes('/v1/workouts?page=2')), 'followed Hevy pages')
    assert.ok(h.mock.log.every((u) => !u.includes('filter_by_priority')))
    const state = await h.get('/api/state')
    assert.ok(state.sync.every((s: any) => s.lastSuccess && !s.lastError), JSON.stringify(state.sync))

    await h.syncer.run()
    await h.syncer.run(true)
    assert.deepEqual(await counts(), first)
  })

  test('later syncs replace only the last 7 days, and apply Hevy events', async () => {
    seed()
    await h.connect()
    // Upstream changes: a recent day is corrected, a recent sleep removed, old data vanishes.
    h.mock.samples = h.mock.samples.filter((s) => !(s.type === 'weight' && s.timestamp === at(400)))
    h.mock.samples.find((s) => s.type === 'weight' && s.timestamp === at(1)).value = 65
    h.mock.sleep = h.mock.sleep.filter((s) => s.end_time !== at(2, '06:00:00'))
    h.mock.hevyEvents = [
      // Newest first, as Hevy sends them: h3 was updated and later deleted.
      { type: 'deleted', id: 'h3', deleted_at: at(0) },
      { type: 'updated', workout: hevyWorkout('h3', at(3, '18:00:00'), 'Edited then deleted') },
      { type: 'updated', workout: hevyWorkout('h1', at(1, '18:00:00'), 'Renamed') },
    ]
    h.mock.log.length = 0
    await h.syncer.run()

    assert.ok(h.mock.log.some((u) => u.startsWith('/v1/workouts/events?since=')))
    assert.ok(!h.mock.log.some((u) => u.startsWith('/v1/workouts?')))
    const weights = (await h.db.query('select kg from weight order by at')).rows.map((r) => r.kg)
    assert.ok(weights.includes(74), 'history older than the window stays')
    assert.ok(weights.includes(65))
    assert.equal(await count('sleep'), 3)
    const titles = (await h.db.query("select title from workouts where ext_id like 'h%' order by start_at")).rows.map((r) => r.title)
    assert.deepEqual(titles, ['Push 100', 'Push 2', 'Renamed'])
  })

  test('a failed or partial fetch keeps what is stored and records the error', async () => {
    seed()
    await h.connect()
    const before = await counts()
    for (const fail of [
      { match: /types=steps.*resolution=raw/, fromPage: 2, status: 500 },
      { match: /events\/sleep/, fromPage: 2, status: 500 },
      { match: /body_measurements/, fromPage: 2, status: 500 },
      { match: /\/v1\/workouts\?/, fromPage: 2, status: 500 },
    ]) {
      h.mock.fail = fail
      await h.syncer.run(true)
      assert.deepEqual(await counts(), before, String(fail.match))
    }
    const state = await h.get('/api/state')
    assert.match(state.sync.find((s: any) => s.type === 'workouts' && s.provider === 'hevy').lastError, /HTTP 500/)
    assert.equal(state.sync.find((s: any) => s.type === 'weight' && s.provider === 'openwearables').lastError, null)
    h.mock.fail = null
    await h.syncer.run()
    assert.ok((await h.get('/api/state')).sync.every((s: any) => !s.lastError))
  })

  test('re-reading all history never empties the store when the upstream returns nothing', async () => {
    seed()
    await h.connect()
    const before = await counts()
    h.mock.samples = []
    h.mock.sleep = []
    h.mock.workouts = []
    h.mock.hevyWorkouts = []
    await h.syncer.run(true)
    assert.deepEqual(await counts(), before)
    const state = await h.get('/api/state')
    assert.match(state.sync.find((s: any) => s.type === 'sleep').lastError, /kept/)
  })

  test('a malformed item fails the whole job instead of dropping records', async () => {
    seed()
    await h.connect()
    h.mock.sleep[h.mock.sleep.length - 1].start_time = at(1, '00:00:00')
    h.mock.sleep[h.mock.sleep.length - 1].end_time = 'nonsense'
    h.mock.hevyEvents = [{ type: 'surprise' }]
    // The mock filters by end time, so bypass it for the bad record.
    h.mock.hevyWorkouts = [{ title: 'no id' }]
    await h.syncer.run(true)
    assert.equal(await count('workouts'), 8)
  })
})

describe('steps and sleep are never double counted', () => {
  test('device rows, daily totals and sources', async () => {
    h.mock.pageSize = 100
    h.mock.samples.push(
      // Fitbit: two device rows on one day: the larger wins, they are not added.
      sample('steps', at(3, '09:00:00'), 3000, src(FITBIT, 'health_connect', 'phone')),
      sample('steps', at(3, '10:00:00'), 1000, src(FITBIT, 'health_connect', 'phone')),
      sample('steps', at(3, '09:00:00'), 2500, src(FITBIT, 'health_connect', 'watch')),
      // A daily total replaces that device's samples; a day-long window is a total even unflagged.
      sample('steps', at(2, '00:00:00'), 9000, src(FITBIT), { is_daily_total: true }),
      sample('steps', at(2, '09:00:00'), 4000, src(FITBIT)),
      sample('steps', at(1, '00:00:00'), 7000, src(FITBIT), { window_seconds: 86400 }),
      sample('steps', at(1, '09:00:00'), 4000, src(FITBIT)),
      // Another source on the same day is never added.
      sample('steps', at(3, '12:00:00'), 5000, src(PHONE)),
    )
    // OW day aggregates: one for a source that has raw samples (ignored), one for a source that has none.
    const daily = (app: string, value: number, provider: string) =>
      sample('steps', at(3, '00:00:00'), value, src(app, provider), { is_daily_total: null })
    h.mock.daily.push(daily(FITBIT, 99999, 'health_connect'), daily(FIT, 1234, 'google_health'))
    await h.connect()

    const v = await view('steps')
    assert.deepEqual(pointsOf(v, await idOf(FITBIT)), [[day(3), 4000], [day(2), 9000], [day(1), 7000]])
    assert.deepEqual(pointsOf(v, await idOf(PHONE)), [[day(3), 5000]])
    // google_health arrives switched off.
    const cloud = v.sources.find((s: any) => s.provider === 'google_health')
    assert.equal(cloud.on, false)
    assert.equal(cloud.count, 1)
    assert.deepEqual(pointsOf(v, cloud.id), [])
    assert.equal((await card('steps')).latest.value, 7000)

    await h.syncer.run()
    assert.deepEqual((await view('steps')).points, v.points)
  })

  test('overlapping sleep from one app counts once; naps are not part of the night', async () => {
    h.mock.sleep.push(
      sleepSession(at(2, '23:00:00'), at(1, '06:00:00'), 420, src(FITBIT, 'health_connect', 'watch')),
      sleepSession(at(2, '23:10:00'), at(1, '05:50:00'), 390, src(FITBIT, 'health_connect', 'phone')),
      sleepSession(at(1, '13:00:00'), at(1, '14:00:00'), 60, src(FITBIT), { is_nap: true }),
    )
    await h.connect()
    assert.deepEqual(pointsOf(await view('sleep'), await idOf(FITBIT)), [[day(1), 7]])
    assert.equal((await h.get('/api/data/sleep/records')).total, 3)
  })
})

describe('source priority and switches', () => {
  test('defaults, ordering, per-type and global switches, new sources', async () => {
    for (const [app, value] of [[FIT, 3], [PHONE, 2], [FITBIT, 1]] as const) {
      h.mock.samples.push(sample('steps', at(1, `0${value}:00:00`), value * 100, src(app)))
    }
    h.mock.samples.push(sample('weight', at(2), 70, src(FITBIT)))
    h.mock.measurements.push({ date: day(2), weight_kg: 69 })
    h.mock.hevyWorkouts.push(hevyWorkout('a', at(1, '18:00:00'), 'Legs'))
    h.mock.workouts.push(owWorkout(at(1, '18:00:00'), at(1, '19:00:00'), src(FITBIT)))
    await h.connect()

    const names = async (type: string) => (await h.get('/api/state')).preferences[type].map((s: any) => s.name)
    const latest = async (type: string) => (await card(type)).latest
    assert.deepEqual(await names('steps'), ['Fitbit', 'Phone', 'Google Fit'])
    assert.deepEqual(await names('weight'), ['Hevy', 'Fitbit'])
    assert.equal((await latest('weight')).value, 69)
    assert.equal((await latest('steps')).value, 100)
    assert.equal((await latest('workouts')).title, 'Legs')
    assert.deepEqual((await card('workouts')).trend.at(-1).value + (await card('workouts')).trend.at(-2).value, 1, 'one session, not two')

    const [fitbit, phone, fit] = [await idOf(FITBIT), await idOf(PHONE), await idOf(FIT)]
    const put = (path: string, body: unknown) => h.call(path, 'PUT', body)
    assert.equal((await put('/api/preferences/steps', { order: [fit, fitbit, phone] })).status, 200)
    assert.equal((await latest('steps')).value, 300)
    await put('/api/preferences/steps', { enabled: { id: fit, value: false } })
    assert.equal((await latest('steps')).value, 100)
    await put(`/api/sources/${fitbit}`, { globalEnabled: false })
    assert.equal((await latest('steps')).value, 200)
    assert.equal((await latest('weight')).source.name, 'Hevy')
    await put(`/api/sources/${fitbit}`, { globalEnabled: true })
    const steps = (await h.get('/api/state')).preferences.steps
    assert.deepEqual(steps.map((s: any) => [s.name, s.enabled]), [['Google Fit', false], ['Fitbit', true], ['Phone', true]])

    h.mock.samples.push(sample('steps', at(0, '00:00:01'), 900, src('com.example.new')))
    await h.syncer.run()
    assert.deepEqual(await names('steps'), ['Google Fit', 'Fitbit', 'Phone', 'com.example.new'])
    assert.equal((await put('/api/preferences/steps', { order: [fit] })).status, 400)
  })
})

describe('time zone', () => {
  test('days are cut at local midnight and follow a changed setting', async () => {
    // 20:00 UTC is 01:30 the next day in India.
    h.mock.samples.push(sample('steps', at(5, '20:00:00'), 100, src(FITBIT)), sample('steps', at(4, '02:00:00'), 50, src(FITBIT)))
    h.mock.samples.push(sample('weight', at(5, '20:00:00'), 70, src(FITBIT), { zone_offset: '+05:30' }))
    h.mock.hevyWorkouts.push(hevyWorkout('tz', at(5, '20:00:00'), 'Late'))
    h.mock.measurements.push({ date: day(9), waist: 80 })
    await h.connect()
    const days = async (type: string) => (await view(type)).points.map((p: any) => [p.day, p.value])
    assert.deepEqual(await days('steps'), [[day(5), 100], [day(4), 50]])

    assert.equal((await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Mars/Base' })).status, 400)
    assert.equal((await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Asia/Calcutta' })).status, 200)
    assert.deepEqual(await days('steps'), [[day(4), 150]])
    assert.deepEqual(await days('weight'), [[day(4), 70]])
    assert.equal((await h.get('/api/data/workouts/records')).rows[0].day, day(4))
    // Date-only records are calendar days and never move.
    assert.equal((await h.get('/api/data/measurements/records')).rows[0].day, day(9))
    assert.equal((await h.db.query('select zone_offset from weight')).rows[0].zone_offset, '+05:30')
  })
})

describe('connections and safety', () => {
  test('keys never come back; a new URL needs the key again; cross-site writes are refused', async () => {
    seed()
    await h.connect()
    for (const path of ['/api/state', '/api/home', '/api/data/weight', '/api/data/weight/records']) {
      const { text } = await h.call(path)
      assert.ok(!text.includes(OW_KEY) && !text.includes(HEVY_KEY), path)
    }
    const test = (body: unknown) => h.call('/api/connections/openwearables/test', 'POST', body)
    assert.equal((await test({ baseUrl: `${h.mockUrl}/api/v1/` })).status, 200)
    h.mock.log.length = 0
    const moved = await test({ baseUrl: 'http://127.0.0.1:1' })
    assert.equal(moved.status, 400)
    assert.match(moved.text, /again/)
    const bad = await test({ baseUrl: h.mockUrl, apiKey: 'wrong' })
    assert.equal(bad.status, 502)
    assert.match(bad.text, /401/)
    assert.equal((await h.call('/api/connections/hevy/test', 'POST', {})).status, 200)

    const odd = await test({ baseUrl: h.mockUrl, apiKey: 'sk-line\nbreak' })
    assert.equal(odd.status, 400)
    assert.ok(!odd.text.includes('sk-line'))

    // Every source keeps its own color, however often it is seen again.
    await h.syncer.run(true)
    const colors = (await h.get('/api/state')).sources.map((s: any) => s.color)
    assert.deepEqual(colors, colors.map((_: number, i: number) => i))

    assert.equal((await h.call('/api/sync', 'POST', {}, { origin: 'http://evil.example' })).status, 403)
    assert.equal((await h.call('/api/sync', 'POST', {}, { 'content-type': 'text/plain' })).status, 403)
    const broken = await fetch(`${(await h.get('/api/state')).openwearables.baseUrl}/nothing`)
    assert.equal(broken.status, 401)
  })

  test('workout detail, ranges, disconnect and switching the user', async () => {
    seed()
    await h.connect()
    const hevy = await idOf('hevy', 'hevy')
    const detail = await h.get(`/api/workouts/${hevy}/h1`)
    assert.equal(detail.exercises[0].sets[0].weightKg, 60)
    assert.equal((await h.call(`/api/workouts/${hevy}/none`)).status, 404)
    assert.ok((await view('weight', '30d')).points.every((p: any) => p.day >= day(29)))
    const metrics = await h.get('/api/data/measurements?range=all&metric=fat_percent')
    assert.deepEqual(metrics.metrics, ['weight_kg', 'fat_percent', 'waist'])
    assert.equal(metrics.points[0].value, 18)
    const weeks = (await view('workouts', '30d')).points.filter((p: any) => p.sourceId === hevy)
    assert.equal(weeks.reduce((n: number, p: any) => n + p.value, 0), 3)

    await h.call('/api/connections/hevy', 'DELETE')
    assert.equal(await count('measurements'), 3, 'disconnecting keeps data')

    // Another Open Wearables user: the next sync replaces the previous user's records.
    await h.db.query(`update settings set value = jsonb_set(value, '{userId}', '"someone-else"') where key = 'ow'`)
    h.mock.sleep = []
    await h.call('/api/connections/openwearables', 'PUT', { baseUrl: h.mockUrl, apiKey: OW_KEY, userId: USER })
    await h.syncer.run()
    assert.equal(await count('sleep'), 0)
  })
})
