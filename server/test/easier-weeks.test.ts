import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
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

// The plan starts on Monday 2026-01-05: week 1 is 5 Jan, week 2 is 12 Jan, week 3 is 19 Jan (easier), week 4 is 26 Jan.
const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 40 }
const DIP = { name: 'Dip', exercise_id: 'D1', sets: 3, reps_min: 8, reps_max: 12 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const CURL = { name: 'Biceps Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12 }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const LUNGE = { name: 'Lunge', exercise_id: 'L1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 20 }
const THREE = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW, CURL] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] },
]
const plan = (days: object[] = THREE, extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, easier_weeks: [3], days, ...extra })
const putPlan = (p: object, createdAt = '2026-01-01T00:00:00Z') =>
  h.db.query('insert into workout_plans (version, plan, reason, created_at, written_at) values ($1, $2, $3, $4, $4)', [++versions, JSON.stringify(p), `Version ${versions}`, createdAt])
const progress = (week?: string) => h.get(`/api/workouts/progress${week ? `?week=${week}` : ''}`)
const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
const names = (list: any[]) => list.map((x) => x.exercise.name)
const asked = (day: any) => day.exercises.map((e: any) => e.setsAsked)
const bench = (id: string, start: string, sets: [number, number][], title = 'Push') =>
  hevyWorkout(id, start, title, [doneExercise('B1', 'Bench Press (Barbell)', sets)])
/** Replaces the stored Hevy workouts, so a test can change what was done after the first sync. */
async function replaceWorkouts(list: ReturnType<typeof hevyWorkout>[]) {
  const id = await SRC()
  await h.db.query('delete from workouts where source_id = $1', [id])
  for (const w of list) {
    await h.db.query(`insert into workouts (source_id, ext_id, start_at, kind, title, raw) values ($1, $2, $3, 'strength_training', $4, $5)`, [id, w.id, w.start_time, w.title, JSON.stringify({ exercises: w.exercises })])
  }
}
const SRC = async () => (await h.db.query(`select id from sources where provider = 'hevy'`)).rows[0].id as number

describe('an easier week in the week view', () => {
  test('asks the lower sets at the same weight, reps and time; the plan as written stays; other weeks are as before', async () => {
    now('2026-01-20T10:00:00')
    await putPlan(plan())
    await h.connect()
    const normal = await progress('2026-01-12')
    assert.deepEqual([normal.easier, normal.week, asked(normal.days[0]), asked(normal.days[1])], [false, 2, [3, 3, 3], [3, 2]])
    const easier = await progress('2026-01-19')
    assert.deepEqual([easier.easier, easier.week, easier.version], [true, 3, 1])
    // 3 sets of 60 kg become 2; 2 become 1; the numbers of the exercise itself and its target are untouched.
    assert.deepEqual([asked(easier.days[0]), asked(easier.days[1]), asked(easier.days[2])], [[2, 2, 2], [2, 1], [2, 2]])
    assert.deepEqual(easier.days[0].exercises.map((e: any) => e.exercise.sets), [3, 3, 3])
    assert.deepEqual(easier.days[0].exercises[0].exercise, BENCH)
    assert.deepEqual(easier.days[0].exercises[0].target, { weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 6 })
    assert.equal((await progress('2026-01-26')).easier, false)
    assert.deepEqual((await h.get('/api/workouts/plan')).versions[0].plan.days[0].exercises[0], BENCH, 'nothing is written back to the plan')
  })

  test('the sets are rounded to the nearest whole set, and are never fewer than one', async () => {
    now('2026-01-20T10:00:00')
    const sets = (n: number) => ({ name: `Move ${n}`, exercise_id: `M${n}`, sets: n, reps_min: 8, reps_max: 10 })
    await putPlan(plan([{ name: 'Day', exercises: [1, 2, 3, 4, 5, 6, 8, 10, 20].map(sets) }]))
    assert.deepEqual(asked((await progress('2026-01-19')).days[0]), [1, 1, 2, 2, 3, 4, 5, 6, 12])
    assert.deepEqual(asked((await progress('2026-01-12')).days[0]), [1, 2, 3, 4, 5, 6, 8, 10, 20])
  })

  test('a plan from before easier weeks has none, and its progress is the same as with easier weeks that are far away', async () => {
    now('2026-01-20T10:00:00')
    h.mock.hevyWorkouts = [
      bench('a', '2026-01-05T09:00:00Z', [[8, 60], [8, 60], [8, 60]]),
      bench('b', '2026-01-12T09:00:00Z', [[6, 62.5], [6, 62.5], [5, 62.5]]),
    ]
    await h.connect()
    const { easier_weeks: _, ...old } = plan()
    await putPlan(old)
    assert.ok(!('easier_weeks' in (await h.db.query('select plan from workout_plans')).rows[0].plan))
    const before = await Promise.all(['2026-01-05', '2026-01-12', '2026-01-19', '2026-01-26'].map(progress))
    assert.ok(before.every((p) => p.easier === false && p.days.every((d: any) => d.exercises.every((e: any) => e.setsAsked === e.exercise.sets))))
    assert.equal(before[2].days[0].exercises[0].target.weight_kg, 62.5, 'week 3 is an ordinary week and the first workout moved the target')
    // The same plan with an easier week that none of these weeks is: byte for byte the same.
    await h.db.query('delete from workout_plans')
    versions = 0
    await putPlan(plan(THREE, { easier_weeks: [8] }))
    assert.equal(JSON.stringify(await Promise.all(['2026-01-05', '2026-01-12', '2026-01-19', '2026-01-26'].map(progress))), JSON.stringify(before))
  })

  test('assistants see the same: easier, and the sets asked next to the plan as written', async () => {
    now('2026-01-20T10:00:00')
    await putPlan(plan())
    await h.connect()
    const { client, call } = await assistant()
    const r = await call('get_plan_progress', { week: '2026-01-19' })
    assert.equal(r.easier, true)
    assert.deepEqual(r.days[1].exercises.map((e: any) => [e.exercise.sets, e.sets_asked]), [[3, 2], [2, 1]])
    assert.equal((await call('get_plan_progress', { week: '2026-01-12' })).easier, false)
    const tool = (await client.listTools()).tools.find((t) => t.name === 'get_plan_progress')!
    assert.match(tool.description!, /easier week of the plan \(easier is true\) each exercise asks sets_asked sets/)
    await client.close()
  })
})

describe('judging an easier week', () => {
  test('the lower sets are the ask: two sets done is done in full there, and below in an ordinary week', async () => {
    now('2026-01-28T10:00:00')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }], { easier_weeks: [3] }))
    h.mock.hevyWorkouts = [
      bench('ordinary', '2026-01-12T09:00:00Z', [[8, 60], [8, 60]]),
      bench('easy', '2026-01-19T09:00:00Z', [[8, 60], [8, 60]]),
      bench('one', '2026-01-26T09:00:00Z', [[8, 60]]),
    ]
    await h.connect()
    const result = async (week: string) => (await progress(week)).days[0].exercises[0].result
    assert.equal(await result('2026-01-12'), 'below', 'two sets of three in an ordinary week')
    assert.equal(await result('2026-01-19'), 'beat', 'two sets of two: the top of the range, all sets')
    const easy = (await progress('2026-01-19')).days[0]
    assert.deepEqual([easy.status, easy.exercises[0].sets.length, easy.exercises[0].setsAsked], ['done', 2, 2])
    assert.equal(await result('2026-01-26'), 'below')
  })

  test('met, below and skipped are judged at the lower sets, with the weight and reps as they were', async () => {
    now('2026-01-24T10:00:00')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] }]))
    h.mock.hevyWorkouts = [
      hevyWorkout('w', '2026-01-19T09:00:00Z', 'Push', [
        doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60]]),
        doneExercise('O1', 'Overhead Press', [[8, 35], [8, 35]]),
      ]),
    ]
    await h.connect()
    const [b, o, d] = (await progress('2026-01-19')).days[0].exercises
    assert.deepEqual([b.result, o.result, d.result], ['met', 'below', 'skipped'])
    assert.deepEqual([b.target.weight_kg, o.target.weight_kg], [60, 40], 'the same weights')
  })

  test('a day done in an easier week is done: it is not missed and nothing is fitted for it', async () => {
    now('2026-01-24T10:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [
      hevyWorkout('push', '2026-01-19T09:00:00Z', 'Push', [
        doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60]]),
        doneExercise('O1', 'Overhead Press', [[8, 40], [8, 40]]),
        doneExercise('D1', 'Dip', [[8, null], [8, null]]),
      ]),
    ]
    await h.connect()
    const p = await progress('2026-01-19')
    assert.deepEqual(p.days[0].exercises.map((e: any) => e.result), ['met', 'met', 'met'])
    assert.deepEqual(p.days.map((d: any) => d.status), ['done', 'missed', 'missed'])
  })
})

describe('targets and an easier week', () => {
  const week1 = bench('w1', '2026-01-05T09:00:00Z', [[6, 60], [6, 60], [6, 60]])
  const target = async (week: string) => (await progress(week)).days[0].exercises[0].target

  test('a workout in an easier week changes no target, however heavy; the next ordinary week carries on from before', async () => {
    now('2026-02-05T10:00:00')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }]))
    h.mock.hevyWorkouts = [week1, bench('w3', '2026-01-19T09:00:00Z', [[8, 80], [8, 80]])]
    await h.connect()
    assert.deepEqual(await target('2026-01-26'), { weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 7 }, 'as after week 1 alone')
    assert.equal((await progress('2026-01-26')).days[0].change, undefined)
    // The same workout in an ordinary week moves the target to 80 kg.
    await h.db.query('delete from workout_plans')
    versions = 0
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }], { easier_weeks: [8] }))
    assert.equal((await target('2026-01-26')).weight_kg, 80)
  })

  test('two poor workouts in easier weeks are not two misses, and light work is not training lighter', async () => {
    now('2026-02-12T10:00:00')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }], { easier_weeks: [3, 4] }))
    h.mock.hevyWorkouts = [week1, bench('w3', '2026-01-19T09:00:00Z', [[3, 60], [3, 60]]), bench('w4', '2026-01-26T09:00:00Z', [[3, 60], [3, 60]])]
    await h.connect()
    assert.deepEqual(await target('2026-02-02'), { weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 7 })
    await h.db.query('delete from workout_plans')
    versions = 0
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }], { easier_weeks: [8] }))
    assert.equal((await target('2026-02-02')).weight_kg, 57.5, 'in ordinary weeks the same two workouts cut the weight')
    await replaceWorkouts([week1, bench('w3', '2026-01-19T09:00:00Z', [[8, 50], [8, 50]]), bench('w4', '2026-01-26T09:00:00Z', [[8, 50], [8, 50]])])
    assert.equal((await target('2026-02-02')).weight_kg, 50, 'and lighter work twice moves it down')
  })

  test('heavy and light days both leave the easier week out', async () => {
    now('2026-02-05T10:00:00')
    const squat = (id: string, start: string, title: string, reps: number, kg: number) => hevyWorkout(id, start, title, [doneExercise('S1', 'Squat (Barbell)', [[reps, kg], [reps, kg], [reps, kg]])])
    const heavy = { ...SQUAT, reps_min: 3, reps_max: 5 }
    const light = { ...SQUAT, reps_min: 8, reps_max: 12, weight_kg: 70 }
    await putPlan(plan([{ name: 'Heavy', weekday: 'mon', exercises: [heavy] }, { name: 'Light', weekday: 'thu', exercises: [light] }], { plan_type: 'heavy_light' }))
    h.mock.hevyWorkouts = [
      squat('h1', '2026-01-05T09:00:00Z', 'Heavy', 5, 100), squat('l1', '2026-01-08T09:00:00Z', 'Light', 12, 70),
      squat('h3', '2026-01-19T09:00:00Z', 'Heavy', 5, 150), squat('l3', '2026-01-22T09:00:00Z', 'Light', 12, 120),
    ]
    await h.connect()
    const p = await progress('2026-01-26')
    assert.deepEqual([p.days[0].exercises[0].target.weight_kg, p.days[1].exercises[0].target.weight_kg], [102.5, 72.5])
  })

  test('the week follows the person\'s clock: Sunday night is the end of the easier week, wherever it is Monday', async () => {
    now('2026-02-05T10:00:00')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }]))
    // Sunday 25 Jan 21:00 in Los Angeles, which is Monday 26 Jan 05:00 in UTC.
    h.mock.hevyWorkouts = [week1, bench('late', '2026-01-26T05:00:00Z', [[8, 80], [8, 80], [8, 80]])]
    await h.connect()
    assert.equal((await target('2026-02-02')).weight_kg, 82.5, 'UTC: a Monday workout of week 4, so it counts (top of the range at 80 kg: a step up)')
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'America/Los_Angeles' })
    const p = await progress('2026-01-19')
    assert.deepEqual([p.days[0].status, p.days[0].workout?.day], ['done', '2026-01-25'], 'Sunday of week 3')
    assert.equal((await target('2026-02-02')).weight_kg, 60, 'Los Angeles: Sunday of the easier week, so it counts for nothing')
    // And a Monday morning workout there is week 4 again.
    await replaceWorkouts([week1, bench('mon', '2026-01-26T17:00:00Z', [[8, 80], [8, 80], [8, 80]])])
    assert.equal((await target('2026-02-02')).weight_kg, 82.5)
    // The other end: the Sunday before the easier week is still an ordinary week.
    await replaceWorkouts([week1, bench('before', '2026-01-19T05:00:00Z', [[8, 80], [8, 80], [8, 80]])])
    assert.equal((await target('2026-02-02')).weight_kg, 82.5, 'Sunday 18 Jan 21:00 in Los Angeles is week 2')
  })
})

describe('missed work in an easier week', () => {
  const sessionMinutes = (value: string) => h.call('/api/workouts/preferences/sessionMinutes', 'PUT', { value })

  test('is fitted with the lower sets, so more of it fits in the session length, and it says the sets asked', async () => {
    now('2026-01-22T10:00:00')
    await sessionMinutes('30')
    await putPlan(plan())
    await h.connect()
    const p = await progress('2026-01-19')
    assert.deepEqual(p.days.map((d: any) => d.status), ['missed', 'missed', 'upcoming'])
    assert.deepEqual(names(p.days[2].fitted), ['Bench Press (Barbell)', 'Bent Over Row', 'Overhead Press'])
    assert.deepEqual(p.days[2].fitted.map((f: any) => [f.exercise.sets, f.setsAsked]), [[3, 2], [3, 2], [3, 2]])
    assert.deepEqual(p.dropped.map((d: any) => [d.exercise.name, d.reason]), [
      ['Biceps Curl', 'The days left this week already have extra exercises.'],
      ['Dip', 'The days left this week already have extra exercises.'],
    ])
    // The same week as an ordinary week fits less: 3 sets take half as long again.
    await h.db.query('delete from workout_plans')
    versions = 0
    await putPlan(plan(THREE, { easier_weeks: [8] }))
    const ordinary = await progress('2026-01-19')
    assert.deepEqual(names(ordinary.days[2].fitted), ['Bench Press (Barbell)', 'Biceps Curl'])
    assert.deepEqual(ordinary.days[2].fitted.map((f: any) => f.setsAsked), [3, 2])
  })

  test('the next workout is the easier day, and the Hevy routine preview shows the lower sets by itself', async () => {
    now('2026-01-22T10:00:00')
    await sessionMinutes('30')
    await putPlan(plan())
    await h.connect()
    const p = await progress('2026-01-19')
    assert.deepEqual(p.next, { week: '2026-01-19', index: 2, name: 'Legs', date: '2026-01-23' })
    const routine = await h.get('/api/workouts/hevy-routine')
    assert.deepEqual(routine.preview.slice(0, 2), ['Squat (Barbell): 2 × 5 at 100 kg', 'Lunge: 2 × 8–12 at 20 kg'])
    assert.ok(routine.preview.includes('Bench Press (Barbell): 2 × 6–8 at 60 kg'), 'the fitted exercises too')
    // On Saturday nothing is left of the easier week: the next workout is Monday's, in an ordinary week with 3 sets.
    now('2026-01-24T10:00:00')
    assert.deepEqual((await progress()).next, { week: '2026-01-26', index: 0, name: 'Push', date: '2026-01-26' })
    assert.equal((await h.get('/api/workouts/hevy-routine')).preview[0], 'Bench Press (Barbell): 3 × 6–8 at 60 kg')
  })
})

describe('pain and an easier week', () => {
  const put = (path: string, body: object = {}) => h.call(`/api/workouts/pain${path}`, 'POST', body)
  const advice = async (key: string) => (await h.get('/api/workouts/pain')).advice.find((a: any) => a.exercise.key === key)

  /** Monday 12 Jan: the push day is done and the dip hurt (score 5). The Push day of 19 Jan is the next one. */
  async function hurt(easier: number[]) {
    now('2026-01-14T10:00:00')
    await putPlan(plan(THREE, { easier_weeks: easier }))
    h.mock.hevyWorkouts = [
      hevyWorkout('push', '2026-01-12T09:00:00Z', 'Push', [
        doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60], [6, 60]]),
        doneExercise('O1', 'Overhead Press', [[8, 40], [8, 40], [8, 40]]),
        doneExercise('D1', 'Dip', [[8, null], [8, null], [8, null]]),
      ]),
    ]
    await h.connect()
    await h.call('/api/workouts/preferences/equipment', 'PUT', { value: 'full_gym' })
    const joints = [{ joint: 'shoulder', score: 5, exercises: ['B1', 'D1'], since: 'new' }]
    const r = await put('/check', { source_id: await SRC(), workout_id: 'push', pain: true, soreness: 'none', signs: [], joints })
    assert.equal(r.status, 200, r.text)
  }

  test('"go lighter" starts from the lower sets of the week it covers', async () => {
    await hurt([3])
    assert.deepEqual((await advice('D1')).due, { week: '2026-01-19', index: 0, name: 'Push', date: '2026-01-19' })
    // The dip has no weight, so lighter is one set fewer: from the 2 sets of the easier week, not from 3.
    assert.equal((await advice('D1')).lighter.sets, 1)
    // The bench has a weight, so lighter is a lighter weight with all the sets asked: 2, not 3.
    assert.deepEqual([(await advice('B1')).lighter.sets, (await advice('B1')).lighter.weight_kg], [2, 47.5])
    const r = await put('/choices', { episode_id: 1, exercise_key: 'D1', kind: 'lighter' })
    assert.equal(r.status, 200, r.text)
    const day = (await progress('2026-01-19')).days[0]
    const dip = day.exercises[2]
    assert.deepEqual([dip.setsAsked, dip.pain.kind, dip.pain.prescription.sets], [2, 'lighter', 1])
  })

  test('in an ordinary week it starts from the planned sets', async () => {
    await hurt([4])
    assert.equal((await advice('D1')).lighter.sets, 2)
    assert.deepEqual([(await advice('B1')).lighter.sets, (await advice('B1')).lighter.weight_kg], [3, 47.5])
    await put('/choices', { episode_id: 1, exercise_key: 'D1', kind: 'lighter' })
    const dip = (await progress('2026-01-19')).days[0].exercises[2]
    assert.deepEqual([dip.setsAsked, dip.pain.prescription.sets], [3, 2])
  })

  test('a workout done lighter after pain in an easier week is judged against the lower sets and counts for nothing', async () => {
    await hurt([3])
    await put('/choices', { episode_id: 1, exercise_key: 'D1', kind: 'lighter' })
    now('2026-01-20T12:00:00')
    await replaceWorkouts([...h.mock.hevyWorkouts, hevyWorkout('next', '2026-01-19T09:00:00Z', 'Push', [
      doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60]]),
      doneExercise('O1', 'Overhead Press', [[8, 40], [8, 40]]),
      doneExercise('D1', 'Dip', [[8, null]]),
    ])])
    const day = (await progress('2026-01-19')).days[0]
    assert.deepEqual(day.exercises.map((e: any) => e.result), ['met', 'met', 'met'])
    assert.equal(day.exercises[2].note, 'Lighter than usual because of pain. It does not count against your targets.')
  })
})
