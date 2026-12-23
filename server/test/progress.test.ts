import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { addDays, today, weekOf } from '../src/views.js'
import { doneExercise, FITBIT, harness, hevyWorkout, mcpConnect, mcpSignIn, owWorkout, src } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
let versions = 0
beforeEach(async () => {
  h = await harness()
  versions = 0
})
afterEach(async () => {
  await h.close()
})

const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const CURL = { name: 'Biceps Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12 }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const plan = (days: object[], extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2025-12-01', weeks: 8, days, ...extra })
const THREE = plan([
  { name: 'Push', weekday: 'mon', exercises: [BENCH, OHP] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW, CURL] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT] },
])

/** Plans are written straight to the table so that their creation time can be chosen. */
const putPlan = (p: object, createdAt = '2025-12-01T00:00:00Z') =>
  h.db.query('insert into workout_plans (version, plan, reason, created_at, written_at) values ($1, $2, $3, $4, $4)', [++versions, JSON.stringify(p), `Version ${versions}`, createdAt])
const progress = (week?: string) => h.get(`/api/workouts/progress${week ? `?week=${week}` : ''}`)
const status = (p: any) => Object.fromEntries(p.days.map((d: any) => [d.name, d.status]))
const timeZone = (tz: string) => h.call('/api/settings/timezone', 'PUT', { timeZone: tz })
const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)

describe('plan progress', () => {
  test('matches the week\'s Hevy workouts to the plan days and judges each exercise', async () => {
    await putPlan(THREE)
    h.mock.hevyWorkouts = [
      hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [
        doneExercise('B1', 'Bench Press (Barbell)', [[8, 20, 'warmup'], [8, 60], [8, 60], [8, 60], [12, 40, 'dropset']]),
        doneExercise('O1', 'Overhead Press', [[8, 30], [8, 30], [6, 30]]),
        doneExercise('D1', 'Dip', [[10, null]]),
      ]),
      hevyWorkout('pull', '2026-01-07T18:00:00Z', 'Whatever', [doneExercise('R1', 'Bent Over Row', [[8, 50], [8, 50], [8, 50]])]),
      hevyWorkout('stroll', '2026-01-08T07:00:00Z', 'Walk', [doneExercise('W1', 'Walking', [[1, null]])]),
    ]
    // A watch workout the same week is not a Hevy workout and never matches or counts as extra.
    h.mock.workouts = [owWorkout('2026-01-06T07:00:00Z', '2026-01-06T08:00:00Z', src(FITBIT, 'fitbit'))]
    await h.connect()

    const p = await progress('2026-01-07') // any day of the week
    assert.deepEqual([p.from, p.to, p.version, p.week, p.weeks, p.ended, p.done, p.planned, p.planType, p.title, p.startsOn], ['2026-01-05', '2026-01-11', 1, 6, 8, false, 2, 3, 'steady', 'Plan', '2025-12-01'])
    assert.deepEqual(status(p), { Push: 'done', Pull: 'done', Legs: 'missed' })
    assert.deepEqual(p.days.map((d: any) => [d.weekday, d.date]), [['mon', '2026-01-05'], ['wed', '2026-01-07'], ['fri', '2026-01-09']])

    const [push, pull, legs] = p.days
    assert.deepEqual(push.workout, { sourceId: push.workout.sourceId, id: 'push', title: 'Push', day: '2026-01-05', start: '2026-01-05 09:00' })
    assert.deepEqual(push.exercises.map((e: any) => [e.exercise.name, e.result, e.sets.length]), [['Bench Press (Barbell)', 'beat', 3], ['Overhead Press', 'below', 3]])
    assert.deepEqual(push.exercises[0].sets, [{ type: 'normal', weightKg: 60, reps: 8, durationS: null }, { type: 'normal', weightKg: 60, reps: 8, durationS: null }, { type: 'normal', weightKg: 60, reps: 8, durationS: null }])
    assert.deepEqual(push.added, [{ name: 'Dip', sets: [{ type: 'normal', weightKg: null, reps: 10, durationS: null }] }])
    assert.deepEqual(pull.exercises.map((e: any) => [e.exercise.name, e.result]), [['Bent Over Row', 'met'], ['Biceps Curl', 'skipped']], 'a title other than the day name still matches by exercises')
    assert.deepEqual([legs.workout, legs.added, legs.exercises.map((e: any) => [e.result, e.sets])], [null, [], [[null, []]]], 'an undone day only lists its planned exercises')
    assert.deepEqual(p.extras.map((w: any) => [w.id, w.title, w.day, w.start]), [['stroll', 'Walk', '2026-01-08', '2026-01-08 07:00']])

    // Monday and Sunday both give the same week; other weeks have nothing done.
    assert.deepEqual(await progress('2026-01-05'), p)
    assert.deepEqual(await progress('2026-01-11'), p)
    const other = await progress('2026-01-12')
    assert.deepEqual([other.week, other.done, other.planned, other.extras], [7, 0, 3, []])
  })

  test('without a week it is this week, in the person\'s time zone, and days not yet reached are upcoming', async () => {
    const days = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'].map((weekday) => ({ name: weekday, weekday, exercises: [BENCH] }))
    for (const tz of ['UTC', 'Pacific/Auckland', 'Pacific/Pago_Pago']) {
      await h.db.query('delete from workout_plans')
      await timeZone(tz)
      const now = today(tz)
      await putPlan(plan(days, { starts_on: addDays(weekOf(now), -7), weeks: 4 }))
      const p = await progress()
      assert.deepEqual([p.from, p.to, p.today, p.timeZone, p.week, p.weeks], [weekOf(now), addDays(weekOf(now), 6), now, tz, 2, 4], tz)
      const index = (new Date(`${now}T00:00:00Z`).getUTCDay() + 6) % 7
      assert.deepEqual(p.days.map((d: any) => d.status), p.days.map((_: any, i: number) => (i < index ? 'missed' : 'upcoming')), tz)
      assert.deepEqual([p.done, p.planned], [0, 7])
      assert.deepEqual(await h.get('/api/workouts/progress?week='), p, 'an empty week is this week')
    }
  })

  test('with no plan there is an empty week, not an error', async () => {
    const p = await progress('2026-01-07')
    assert.deepEqual(p, {
      from: '2026-01-05', to: '2026-01-11', today: today('UTC'), timeZone: 'UTC', version: null, savedAt: null, title: null, planType: null, startsOn: null,
      week: null, weeks: null, ended: false, easier: false, done: 0, planned: 0, days: [], extras: [], dropped: [], next: null,
    })
  })

  test('bad weeks are refused', async () => {
    for (const bad of ['today', '2026-02-30', '2026-1-1', '2026-12-22T10:00', '26-12-22', 'x'.repeat(50)]) {
      const r = await h.call(`/api/workouts/progress?week=${encodeURIComponent(bad)}`)
      assert.equal(r.status, 400, bad)
      assert.match(JSON.parse(r.text).error, /date/)
    }
  })

  test('a week runs Monday to Sunday on the local clock, not UTC', async () => {
    await putPlan(plan(['A', 'B', 'C', 'D'].map((name) => ({ name, exercises: [BENCH] }))))
    const bench = [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]])]
    h.mock.hevyWorkouts = [
      hevyWorkout('before', '2026-01-04T10:59:00Z', 'x', bench), // Sunday 23:59 in Auckland
      hevyWorkout('first', '2026-01-04T11:00:00Z', 'x', bench), // Monday 00:00 in Auckland, still Sunday in UTC
      hevyWorkout('evening', '2026-01-05T03:00:00Z', 'x', bench), // Monday in UTC and Auckland, Sunday evening in Los Angeles
      hevyWorkout('last', '2026-01-11T10:59:00Z', 'x', bench), // Sunday 23:59 in Auckland
      hevyWorkout('after', '2026-01-11T11:00:00Z', 'x', bench), // the next Monday 00:00 in Auckland, still Sunday in UTC
    ]
    await h.connect()
    const ids = (p: any) => [...p.days.flatMap((d: any) => (d.workout ? [d.workout.id] : [])), ...p.extras.map((w: any) => w.id)].sort()
    assert.deepEqual(ids(await progress('2026-01-05')), ['after', 'evening', 'last'], 'UTC')
    await timeZone('Pacific/Auckland')
    const nz = await progress('2026-01-05')
    assert.deepEqual(ids(nz), ['evening', 'first', 'last'])
    assert.deepEqual(nz.days.map((d: any) => d.workout?.day), ['2026-01-05', '2026-01-05', '2026-01-11', undefined], 'local days, the earliest workout first')
    assert.deepEqual(ids(await progress('2026-01-12')), ['after'])
    assert.deepEqual(ids(await progress('2025-12-29')), ['before'])
    await timeZone('America/Los_Angeles')
    assert.deepEqual(ids(await progress('2026-01-05')), ['after', 'last'], 'Monday 00:00 in Los Angeles is 08:00Z')
    assert.deepEqual(ids(await progress('2025-12-29')), ['before', 'evening', 'first'])
  })

  test('the version in force is the newest made before the week ended, else the first', async () => {
    await timeZone('Pacific/Auckland')
    const day = (title: string) => plan([{ name: 'Only', exercises: [BENCH] }], { title })
    await putPlan(day('v1'), '2025-12-20T00:00:00Z')
    await putPlan(day('v2'), '2026-01-11T10:59:00Z') // Sunday 23:59 in Auckland, the last minute of the week of the 5th
    await putPlan(day('v3'), '2026-01-11T11:00:00Z') // Monday 00:00 there
    const at = async (week: string) => (await progress(week)).title
    assert.equal(await at('2025-12-01'), 'v1', 'before any version: the first one')
    assert.equal(await at('2025-12-29'), 'v1')
    assert.equal(await at('2026-01-05'), 'v2', 'made during the week: it applies to all of it')
    assert.equal(await at('2026-01-12'), 'v3')
    assert.equal(await at('2026-03-02'), 'v3')
    assert.deepEqual((await progress('2026-01-05')).version, 2)
    // The same instants read in UTC: v3 already exists on the 11th at 11:00Z, so the week of the 5th (ending at 00:00Z on the 12th) has it.
    await timeZone('UTC')
    assert.equal(await at('2026-01-05'), 'v3')
    assert.equal(await at('2025-12-29'), 'v1')
  })

  test('a plan changed mid-week applies to the whole week, including days before the change', async () => {
    await putPlan(plan([{ name: 'Old', weekday: 'mon', exercises: [BENCH] }]), '2025-12-01T00:00:00Z')
    await putPlan(plan([{ name: 'New', weekday: 'tue', exercises: [BENCH] }]), '2026-01-07T12:00:00Z')
    h.mock.hevyWorkouts = [hevyWorkout('mon', '2026-01-05T09:00:00Z', 'x', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60], [8, 60], [8, 60]])])]
    await h.connect()
    const p = await progress('2026-01-05')
    assert.deepEqual([p.version, status(p), p.days[0].workout.id], [2, { New: 'done' }, 'mon'])
    assert.equal((await progress('2025-12-29')).version, 1)
  })

  test('a plan that starts later: days before the start are not started and do not count', async () => {
    const days = [{ name: 'Mon', weekday: 'mon' }, { name: 'Wed', weekday: 'wed' }, { name: 'Fri', weekday: 'fri' }, { name: 'Any' }].map((d) => ({ ...d, exercises: [BENCH] }))
    await putPlan(plan(days, { starts_on: '2026-01-07', weeks: 2 }))
    const before = await progress('2025-12-29')
    assert.deepEqual(status(before), { Mon: 'not_started', Wed: 'not_started', Fri: 'not_started', Any: 'not_started' }, 'the whole week is before the start')
    assert.deepEqual([before.week, before.ended, before.done, before.planned], [null, false, 0, 0])

    const first = await progress('2026-01-05')
    assert.deepEqual(status(first), { Mon: 'not_started', Wed: 'missed', Fri: 'missed', Any: 'missed' })
    assert.deepEqual([first.week, first.planned], [1, 3])
    assert.deepEqual([(await progress('2026-01-12')).week, (await progress('2026-01-12')).ended], [2, false])
    const after = await progress('2026-01-19')
    assert.deepEqual([after.week, after.weeks, after.ended], [3, 2, true], 'a week after the last one')
    assert.deepEqual([(await progress('2026-01-26')).week, (await progress('2026-01-26')).ended], [4, true])
  })

  test('training from before the plan started is extra, not a done day, however alike it looks', async () => {
    await putPlan(plan([{ name: 'Mon', weekday: 'mon', exercises: [BENCH] }, { name: 'Any', exercises: [OHP] }], { starts_on: '2026-01-07' }))
    const bench = (id: string, start: string) => hevyWorkout(id, start, 'Mon', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60], [8, 60], [8, 60]])])
    const press = (id: string, start: string) => hevyWorkout(id, start, 'Any', [doneExercise('O1', 'Overhead Press', [[8, 30], [8, 30], [8, 30]])])
    h.mock.hevyWorkouts = [press('early', '2026-01-06T09:00:00Z'), bench('mon', '2026-01-05T09:00:00Z'), press('first-day', '2026-01-07T09:00:00Z'), bench('last-year', '2025-12-29T09:00:00Z')]
    await h.connect()
    const first = await progress('2026-01-05')
    assert.deepEqual([status(first), first.done, first.planned], [{ Mon: 'not_started', Any: 'done' }, 1, 1])
    assert.equal(first.days[1].workout.id, 'first-day')
    assert.deepEqual(first.extras.map((w: any) => w.id), ['mon', 'early'])
    const before = await progress('2025-12-29')
    assert.deepEqual([status(before), before.done, before.planned, before.extras.map((w: any) => w.id)], [{ Mon: 'not_started', Any: 'not_started' }, 0, 0, ['last-year']])
  })

  test('stored workouts with an odd shape are listed as extra, never an error', async () => {
    await putPlan(THREE)
    await h.connect()
    const { id } = (await h.db.query(`insert into sources (provider, app, color) values ('hevy', 'hevy', 0) on conflict (provider, app) do update set app = 'hevy' returning id`)).rows[0]
    const raws: Record<string, unknown> = { bare: {}, text: { exercises: 'none' }, holes: { exercises: [null, {}, { title: 'Bench Press (Barbell)', sets: 'x' }, { exercise_template_id: 7, sets: [null, { weight_kg: 1 }] }] } }
    for (const [ext, raw] of Object.entries(raws)) {
      await h.db.query(`insert into workouts (source_id, ext_id, start_at, kind, title, raw) values ($1, $2, '2026-01-06T10:00:00Z', 'strength_training', null, $3)`, [id, ext, JSON.stringify(raw)])
    }
    const p = await progress('2026-01-05')
    assert.deepEqual(p.extras.map((w: any) => w.id), ['bare', 'holes', 'text'])
    assert.equal(p.done, 0)
  })
})

describe('plan progress for assistants', () => {
  test('get_plan_progress gives the same data in snake_case, for any day of the week', async () => {
    await putPlan(THREE)
    h.mock.hevyWorkouts = [hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60], [8, 60], [8, 60]])])]
    await h.connect()
    const { client, call } = await assistant()
    const r = await call('get_plan_progress', { week: '2026-01-08' })
    const api = await progress('2026-01-08')
    const snake = (v: any): any =>
      Array.isArray(v) ? v.map(snake) : v && typeof v === 'object' ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k.replace(/[A-Z]/g, (c) => `_${c.toLowerCase()}`), snake(x)])) : v
    // Assistants get the same data but for what hurt and what was chosen after pain: they get short notes instead.
    const withoutPain = (v: any) => ({ ...v, days: v.days.map((d: any) => ({ ...d, exercises: d.exercises.map(({ pain, ...e }: any) => (assert.equal(pain, null), e)) })) })
    assert.deepEqual(r, snake(withoutPain(api)))
    assert.deepEqual([r.version, r.week, r.weeks, r.done, r.planned, r.plan_type, r.saved_at, r.time_zone], [1, 6, 8, 1, 3, 'steady', r.saved_at, 'UTC'])
    assert.deepEqual(r.days[0].workout, { source_id: r.days[0].workout.source_id, id: 'push', title: 'Push', day: '2026-01-05', start: '2026-01-05 09:00' })
    assert.deepEqual(r.days[0].exercises[0].exercise, BENCH)
    assert.equal(r.days[0].exercises[0].result, 'beat')
    assert.deepEqual(r.days[0].exercises[0].sets[0], { type: 'normal', weight_kg: 60, reps: 8, duration_s: null })
    assert.ok(!/"[a-z]+[A-Z]\w*":/.test(JSON.stringify(r)), 'no camelCase keys')
    // This week by default, and an empty answer with no plan on a week before it.
    assert.equal((await call('get_plan_progress')).from, weekOf(today('UTC')))
    await h.db.query('delete from workout_plans')
    assert.deepEqual([(await call('get_plan_progress', { week: '2026-01-08' })).version, (await call('get_plan_progress', { week: '2026-01-08' })).days], [null, []])
    await client.close()
  })

  test('bad weeks are refused with what to change', async () => {
    const { client, call } = await assistant()
    await assert.rejects(call('get_plan_progress', { week: '2026-02-30' }), /not a real date/)
    await assert.rejects(call('get_plan_progress', { week: 'Monday' }), /Invalid arguments/)
    await client.close()
  })
})
