import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
import { addDays, today, weekOf } from '../src/views.js'
import { savePlan } from '../src/workouts/plan.js'
import { doneExercise, harness, hevyWorkout, mcpConnect, mcpSignIn } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
let versions = 0
beforeEach(async () => {
  h = await harness()
  versions = 0
})
afterEach(async () => {
  mock.timers.reset()
  await h.close()
})

/** The person's clock. Only Date is faked. */
const now = (stamp: string) => {
  mock.timers.reset()
  mock.timers.enable({ apis: ['Date'], now: Date.parse(`${stamp}Z`) })
}

// Weeks start on Mondays: 5 Jan is week 1 of the plan, 12 Jan week 2.
const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 40 }
const DIP = { name: 'Dip', exercise_id: 'D1', sets: 3, reps_min: 8, reps_max: 12 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const CURL = { name: 'Biceps Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12 }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const LUNGE = { name: 'Lunge', exercise_id: 'L1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 20 }
const V1 = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW, CURL] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] },
]
const V2 = [
  { name: 'Upper', weekday: 'mon', exercises: [{ ...BENCH, weight_kg: 70 }, ROW, OHP] },
  { name: 'Lower', weekday: 'thu', exercises: [SQUAT, LUNGE] },
]
const plan = (days: object[], title: string, extra: object = {}) => ({ title, plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days, ...extra })
/** Plans are written straight to the table so that their creation time and start week can be chosen. */
const putPlan = (p: object, createdAt: string, fromWeek: string | null = null) =>
  h.db.query('insert into workout_plans (version, plan, reason, created_at, written_at, from_week) values ($1, $2, $3, $4, $4, $5)', [++versions, JSON.stringify(p), `Version ${versions}`, createdAt, fromWeek])
const progress = (week?: string) => h.get(`/api/workouts/progress${week ? `?week=${week}` : ''}`)
const undo = (version: unknown, id: unknown, action = 'undo') => h.call(`/api/workouts/changes/${action}`, 'POST', { version, change_id: id })
const SRC = async () => (await h.db.query(`select id from sources where provider = 'hevy'`)).rows[0].id as number

/** Monday's Push has the bench at the top of its range, two sets of the press, and a squat as extra work, so the squat target moves. */
const monday = () =>
  hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [
    doneExercise('B1', 'Bench Press (Barbell)', [[8, 40, 'warmup'], [8, 60], [8, 60], [8, 60]]),
    doneExercise('O1', 'Overhead Press', [[8, null], [8, null]]),
    doneExercise('S1', 'Squat (Barbell)', [[5, 100], [5, 100], [5, 100]]),
  ])

describe('the version in force', () => {
  test('a version that starts next week leaves this week to the one before it, and next week to itself', async () => {
    // Sunday evening: the plan was accepted, to start tomorrow.
    now('2026-01-11T21:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan(V2, 'v2'), '2026-01-11T20:30:00Z', '2026-01-12')
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    const week = await progress('2026-01-05')
    assert.deepEqual([week.version, week.title, week.days.map((d: any) => d.name)], [1, 'v1', ['Push', 'Pull', 'Legs']])
    assert.deepEqual(week.days.map((d: any) => [d.status, d.exercises.map((e: any) => e.result)]), [['done', ['beat', 'below', 'skipped']], ['missed', [null, null]], ['missed', [null, null]]], 'the week that ended is judged by the old version')
    const next = await progress('2026-01-12')
    assert.deepEqual([next.version, next.title, next.days.map((d: any) => d.name), next.week], [2, 'v2', ['Upper', 'Lower'], 2])
    assert.deepEqual(next.next, { week: '2026-01-12', index: 0, name: 'Upper', date: '2026-01-12' })
    // The next workout is the new version's, in the week that starts tomorrow: the plan the person sees is the newest.
    assert.deepEqual((await progress()).next, { week: '2026-01-12', index: 0, name: 'Upper', date: '2026-01-12' })
    assert.equal((await h.get('/api/workouts/plan')).versions[0].version, 2)
    assert.deepEqual((await h.get('/api/workouts/hevy-routine')).preview, [
      'Bench Press (Barbell): 3 × 6–8 at 70 kg', 'Bent Over Row: 3 × 8–10 at 50 kg', 'Overhead Press: 3 × 8–10 at 40 kg',
    ])
  })

  test('the same version with no start week is in force at once, also for the week that just ended', async () => {
    now('2026-01-11T21:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan(V2, 'v2'), '2026-01-11T20:30:00Z')
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    assert.deepEqual([(await progress('2026-01-05')).title, (await progress('2026-01-12')).title], ['v2', 'v2'])
  })

  test('a start week that has come is in force: the version of the week is the newest that has taken over', async () => {
    now('2026-01-14T10:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan(V2, 'v2'), '2026-01-07T10:00:00Z', '2026-01-12')
    await h.connect()
    assert.deepEqual([(await progress('2026-01-05')).title, (await progress('2026-01-12')).title, (await progress('2026-01-19')).title, (await progress('2026-03-02')).title], ['v1', 'v2', 'v2', 'v2'])
  })

  test('two versions with the same start week: the newest wins', async () => {
    now('2026-01-08T10:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan(V2, 'v2'), '2026-01-07T10:00:00Z', '2026-01-12')
    await putPlan(plan(V1, 'v3'), '2026-01-08T09:00:00Z', '2026-01-12')
    await h.connect()
    assert.deepEqual([(await progress('2026-01-05')).title, (await progress('2026-01-12')).title], ['v1', 'v3'])
  })

  test('a version made after a week ended is never in force for it, and the first version covers the weeks before it', async () => {
    now('2026-01-20T10:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-08T00:00:00Z', '2026-01-12')
    await putPlan(plan(V2, 'v2'), '2026-01-19T10:00:00Z')
    await h.connect()
    // v1 starts on the 12th but is the first ever made, so it also covers the weeks before; v2 is too late for the 12th.
    assert.deepEqual([(await progress('2026-01-05')).title, (await progress('2026-01-12')).title, (await progress('2026-01-19')).title], ['v1', 'v1', 'v2'])
  })

  test('going back to a version is in force at once, also when the newest version starts next week', async () => {
    // Saved and restored now, so the dates are relative to the real clock (the database stamps the time itself).
    const thisWeek = weekOf(today('UTC'))
    const nextWeek = addDays(thisWeek, 7)
    const start = addDays(thisWeek, -14)
    await putPlan(plan(V1, 'v1', { starts_on: start }), '2000-01-01T00:00:00Z')
    await putPlan(plan(V2, 'v2', { starts_on: start }), new Date(Date.now() - 3600_000).toISOString(), nextWeek)
    assert.deepEqual([(await progress(thisWeek)).title, (await progress(nextWeek)).title], ['v1', 'v2'])
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 1 })).status, 200)
    const rows = (await h.db.query(`select version, to_char(from_week, 'YYYY-MM-DD') as from_week from workout_plans order by version`)).rows
    assert.deepEqual(rows, [{ version: 1, from_week: null }, { version: 2, from_week: nextWeek }, { version: 3, from_week: null }])
    const [now1, next1] = [await progress(thisWeek), await progress(nextWeek)]
    assert.deepEqual([now1.version, now1.title, next1.version, next1.title], [3, 'v1', 3, 'v1'], 'the restored version is in force at once, this week and after')
    // Restoring the version that starts next week does not start it next week.
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 2 })).status, 200)
    assert.deepEqual([(await progress(thisWeek)).title, (await progress(nextWeek)).title], ['v2', 'v2'])
  })

  test('saving through savePlan with a start week keeps this week with the old version', async () => {
    const thisWeek = weekOf(today('UTC'))
    const nextWeek = addDays(thisWeek, 7)
    const start = addDays(thisWeek, -14)
    await putPlan(plan(V1, 'v1', { starts_on: start }), '2000-01-01T00:00:00Z')
    await savePlan(h.db, 1, plan(V2, 'v2', { starts_on: start }) as never, 'Next week', 'Claude', nextWeek)
    assert.deepEqual([(await progress(thisWeek)).version, (await progress(nextWeek)).version], [1, 2])
    assert.deepEqual((await h.get('/api/workouts/plan')).versions.map((v: any) => [v.version, v.fromWeek]), [[2, nextWeek], [1, null]])
    // A save with no start week is in force at once.
    await savePlan(h.db, 2, plan(V1, 'v3', { starts_on: start }) as never, 'Now', 'Claude')
    assert.deepEqual([(await progress(thisWeek)).version, (await progress(nextWeek)).version], [3, 3])
  })
})

describe('what each version counts', () => {
  test('a workout done after saving but before the start week moves the targets of both versions', async () => {
    now('2026-01-09T10:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan([{ name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] }], 'v2'), '2026-01-04T00:00:00Z', '2026-01-12')
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    const squat = (week: any) => week.days.find((d: any) => d.name === 'Legs').exercises[0]
    // Monday's squat is after v2 was saved, in the week the old version is still in force: both start from 102.5 kg.
    assert.equal(squat(await progress('2026-01-05')).target.weight_kg, 102.5)
    assert.equal(squat(await progress('2026-01-12')).target.weight_kg, 102.5)
  })
})

describe('what assistants read', () => {
  test('the plan is the newest version with its own targets, also when it starts next week; the week is the one in force', async () => {
    now('2026-01-09T10:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan([{ name: 'Pull', weekday: 'wed', exercises: [ROW] }], 'v2'), '2026-01-07T12:00:00Z', '2026-01-12')
    h.mock.hevyWorkouts = [hevyWorkout('wed', '2026-01-07T18:00:00Z', 'Pull', [doneExercise('R1', 'Bent Over Row', [[10, 50], [10, 50], [10, 50]])])]
    await h.connect()
    const { client, call } = await mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
    const read = await call('get_workout_plan')
    assert.deepEqual([read.version, read.plan.title, read.history.map((v: any) => v.version)], [2, 'v2', [2, 1]])
    assert.deepEqual(read.current_targets.map((t: any) => [t.day, t.exercise, t.written.weight_kg, t.current.weight_kg]), [['Pull', 'Bent Over Row', 50, 52.5]])
    assert.deepEqual([(await call('get_plan_progress')).version, (await call('get_plan_progress', { week: '2026-01-12' })).version], [1, 2])
    await client.close()
  })
})

describe('undo and redo', () => {
  /** Friday 9 Jan. v2 was saved on Wednesday to start next week. With `wednesday`, Wednesday's pull was done (a row at the top of its range). */
  async function setUp(wednesday: boolean) {
    now('2026-01-09T10:00:00')
    await putPlan(plan(V1, 'v1'), '2026-01-01T00:00:00Z')
    await putPlan(plan([{ name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] }, { name: 'Pull', weekday: 'wed', exercises: [ROW] }], 'v2'), '2026-01-07T12:00:00Z', '2026-01-12')
    h.mock.hevyWorkouts = [
      monday(),
      ...(wednesday ? [hevyWorkout('wed', '2026-01-07T18:00:00Z', 'Pull', [doneExercise('R1', 'Bent Over Row', [[10, 50], [10, 50], [10, 50]])])] : []),
    ]
    await h.connect()
  }

  test('a change in this week\'s days is undone through the version this week uses; the version of next week does not have it', async () => {
    await setUp(true)
    const src = await SRC()
    const week = await progress('2026-01-05')
    const squat = week.days[2].exercises[0]
    assert.deepEqual([week.version, squat.change.id, squat.target.weight_kg], [1, `d2-e0-${src}-push`, 102.5])
    assert.equal((await undo(2, squat.change.id)).status, 404, 'version 2 did not count Monday\'s workout')
    assert.equal((await undo(1, squat.change.id)).status, 200)
    const undone = (await progress('2026-01-05')).days[2].exercises[0]
    assert.deepEqual([undone.target.weight_kg, undone.undone.id], [100, squat.change.id])
    assert.equal((await undo(1, squat.change.id, 'redo')).status, 200)
    assert.equal((await progress('2026-01-05')).days[2].exercises[0].target.weight_kg, 102.5)
  })

  test('a change in next week\'s days is undone through the version that week uses, and this week keeps its own', async () => {
    await setUp(true)
    const src = await SRC()
    const next = await progress('2026-01-12')
    const row = next.days[1].exercises[0]
    assert.deepEqual([next.version, row.target.weight_kg, row.change.id], [2, 52.5, `d1-e0-${src}-wed`])
    // Version 1 holds a change with the same id (its own fold counts the same workout), but next week does not use it.
    assert.equal((await undo(1, row.change.id)).status, 200)
    assert.equal((await progress('2026-01-12')).days[1].exercises[0].target.weight_kg, 52.5)
    assert.equal((await undo(1, row.change.id, 'redo')).status, 200)
    assert.equal((await undo(2, row.change.id)).status, 200)
    assert.equal((await progress('2026-01-12')).days[1].exercises[0].target.weight_kg, 50)
    assert.equal((await progress('2026-01-05')).days[2].exercises[0].target.weight_kg, 102.5, 'this week is not touched')
    assert.equal((await undo(2, row.change.id, 'redo')).status, 200)
    assert.equal((await progress('2026-01-12')).days[1].exercises[0].target.weight_kg, 52.5)
  })

  test('missed work fitted into this week is removed and put back through this week\'s version only', async () => {
    await setUp(false)
    const week = await progress('2026-01-05')
    // Wednesday's pull was missed and Friday is left: the row and the curl fit in.
    assert.deepEqual(week.days[2].fitted.map((f: any) => f.id), ['fit-2026-01-05-R1', 'fit-2026-01-05-C1'])
    assert.equal((await undo(2, 'fit-2026-01-05-R1')).status, 404, 'version 2 is not the version of this week')
    assert.equal((await undo(1, 'fit-2026-01-05-R1')).status, 200)
    assert.deepEqual((await progress('2026-01-05')).dropped.map((d: any) => [d.id, d.removed]), [['fit-2026-01-05-R1', true]])
    assert.equal((await undo(1, 'fit-2026-01-05-R1', 'redo')).status, 200)
    const back = await progress('2026-01-05')
    assert.deepEqual(back.days[2].fitted.map((f: any) => f.id), ['fit-2026-01-05-R1', 'fit-2026-01-05-C1'])
    assert.deepEqual(back.dropped.map((d: any) => [d.id, d.removed]), [['fit-2026-01-05-D1', false]], 'only the dip, skipped on Monday, does not fit')
  })
})

describe('pain and a version that starts next week', () => {
  const put = (path: string, body: object = {}) => h.call(`/api/workouts/pain${path}`, 'POST', body)
  const FRIDAY_BENCH = { name: 'Push B', weekday: 'fri', exercises: [{ ...BENCH, sets: 2 }] }
  const OLD = [{ name: 'Push', weekday: 'mon', exercises: [BENCH, DIP] }, FRIDAY_BENCH]
  const NEW = [{ name: 'Upper', weekday: 'mon', exercises: [{ ...BENCH, weight_kg: 70 }, DIP] }, { name: 'Upper B', weekday: 'fri', exercises: [{ ...BENCH, weight_kg: 70, sets: 2 }] }]

  /** Wednesday 7 Jan: Monday's push hurt the shoulder (bench, score 5). The old version is in force this week. */
  async function hurt(createNew: 'before' | 'after' | 'none', fromWeek: string | null = '2026-01-12') {
    now('2026-01-07T10:00:00')
    await putPlan(plan(OLD, 'old'), '2026-01-01T00:00:00Z')
    if (createNew === 'before') await putPlan(plan(NEW, 'new'), '2026-01-06T12:00:00Z', fromWeek)
    h.mock.hevyWorkouts = [hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60], [6, 60]]), doneExercise('D1', 'Dip', [[8, null], [8, null], [8, null]])])]
    await h.connect()
    await h.call('/api/workouts/preferences/equipment', 'PUT', { value: 'full_gym' })
    const joints = [{ joint: 'shoulder', score: 5, exercises: ['B1'], since: 'new' }]
    assert.equal((await put('/check', { source_id: await SRC(), workout_id: 'push', pain: true, soreness: 'none', signs: [], joints })).status, 200)
  }
  const choice = async () => (await h.db.query('select version, due_week, due_day as due_index, kind from pain_choices')).rows
  const friday = async () => (await progress('2026-01-05')).days[1].exercises[0]

  test('a choice for a day this week is bound to this week\'s version, and a newer version that starts next week leaves it alone', async () => {
    await hurt('none')
    const due = (await h.get('/api/workouts/pain')).advice[0].due
    assert.deepEqual([due.week, due.name], ['2026-01-05', 'Push B'])
    assert.equal((await put('/choices', { episode_id: 1, exercise_key: 'B1', kind: 'lighter' })).status, 200)
    assert.deepEqual((await choice()).map((c: any) => [c.version, c.due_index]), [[1, 1]])
    assert.deepEqual([(await friday()).pain.kind, (await friday()).pain.prescription.weight_kg], ['lighter', 47.5])
    // The person accepts a new plan on Wednesday evening, to start next week.
    now('2026-01-07T19:00:00')
    await putPlan(plan(NEW, 'new'), '2026-01-07T19:00:00Z', '2026-01-12')
    assert.equal((await progress('2026-01-05')).version, 1)
    assert.deepEqual([(await friday()).pain.kind, (await friday()).pain.prescription.weight_kg, (await friday()).pain.choiceId], ['lighter', 47.5, 1], 'still there')
    assert.equal((await progress('2026-01-12')).days[1].exercises[0].pain, null, 'and nothing leaks into next week')
    const view = await h.get('/api/workouts/pain')
    assert.deepEqual([view.joints.length, view.advice.length], [1, 0], 'the choice was made, so no advice is asked again')
  })

  test('an exercise that next week\'s version drops still gets advice while it is due this week', async () => {
    await hurt('none')
    await putPlan(plan([{ name: 'Lower', weekday: 'mon', exercises: [SQUAT] }], 'no bench'), '2026-01-07T09:00:00Z', '2026-01-12')
    const { advice } = await h.get('/api/workouts/pain')
    assert.deepEqual(advice.map((a: any) => [a.due.week, a.due.name, a.lighter.weight_kg]), [['2026-01-05', 'Push B', 47.5]])
    assert.equal((await put('/choices', { episode_id: 1, exercise_key: 'B1', kind: 'lighter' })).status, 200)
    assert.deepEqual((await choice()).map((c: any) => [c.version, c.due_index]), [[1, 1]])
    assert.equal((await friday()).pain.kind, 'lighter')
  })

  test('the same choice is cleared by a version that starts at once, as it always was', async () => {
    await hurt('none')
    await put('/choices', { episode_id: 1, exercise_key: 'B1', kind: 'lighter' })
    now('2026-01-07T19:00:00')
    await putPlan(plan(NEW, 'new'), '2026-01-07T19:00:00Z')
    const day = (await progress('2026-01-05')).days
    assert.deepEqual([(await progress('2026-01-05')).version, day[1].exercises[0].pain], [2, null])
  })

  test('a choice for a day next week is bound to the version in force that week, and shows there', async () => {
    await hurt('before')
    // On Saturday this week's Friday has gone by, so the bench is next due on Monday, a day of the new version (70 kg).
    now('2026-01-10T10:00:00')
    const later = (await h.get('/api/workouts/pain')).advice[0]
    assert.deepEqual([later.due, later.lighter], [{ week: '2026-01-12', index: 0, name: 'Upper', date: '2026-01-12' }, { sets: 3, weight_kg: 55, reps_min: 6, reps_max: 8 }], 'the new version\'s bench is 70 kg, so lighter is 55 kg')
    assert.equal((await put('/choices', { episode_id: 1, exercise_key: 'B1', kind: 'lighter' })).status, 200)
    assert.deepEqual((await choice()).map((c: any) => [c.version, c.due_week, c.due_index]), [[2, '2026-01-12', 0]])
    const monday2 = (await progress('2026-01-12')).days[0].exercises[0]
    assert.deepEqual([monday2.pain.kind, monday2.pain.prescription.weight_kg], ['lighter', 55])
    assert.equal((await progress('2026-01-05')).days[1].exercises[0].pain, null)
  })

  test('a choice for a day in a week a newer version takes over is cleared, as a new version always cleared it', async () => {
    now('2026-01-10T10:00:00')
    await putPlan(plan(OLD, 'old'), '2026-01-01T00:00:00Z')
    h.mock.hevyWorkouts = [
      hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60], [6, 60]])]),
      hevyWorkout('fri', '2026-01-09T09:00:00Z', 'Push B', [doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60]])]),
    ]
    await h.connect()
    await h.call('/api/workouts/preferences/equipment', 'PUT', { value: 'full_gym' })
    const joints = [{ joint: 'shoulder', score: 5, exercises: ['B1'], since: 'new' }]
    assert.equal((await put('/check', { source_id: await SRC(), workout_id: 'fri', pain: true, soreness: 'none', signs: [], joints })).status, 200)
    assert.equal((await put('/choices', { episode_id: 1, exercise_key: 'B1', kind: 'lighter' })).status, 200)
    assert.deepEqual((await choice()).map((c: any) => [c.version, c.due_week, c.due_index]), [[1, '2026-01-12', 0]])
    assert.equal((await progress('2026-01-12')).days[0].exercises[0].pain.kind, 'lighter')
    // The new version takes over next week: its Monday is not the day the choice was made for.
    await putPlan(plan(NEW, 'new'), '2026-01-10T11:00:00Z', '2026-01-12')
    const next = await progress('2026-01-12')
    assert.deepEqual([next.version, next.days[0].exercises[0].pain], [2, null])
  })

  test('a first time back after pain shows in the version that week uses', async () => {
    await hurt('none')
    await put('/choices', { episode_id: 1, exercise_key: 'B1', kind: 'lighter' })
    await put('/episodes/1/gone')
    const day = (await progress('2026-01-05')).days[1].exercises[0]
    assert.equal(day.pain.kind, 'comeback')
    now('2026-01-07T19:00:00')
    await putPlan(plan(NEW, 'new'), '2026-01-07T19:00:00Z', '2026-01-12')
    assert.equal((await progress('2026-01-05')).days[1].exercises[0].pain.kind, 'comeback', 'this week still belongs to the old version')
  })
})
