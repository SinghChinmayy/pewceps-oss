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

const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 40 }
const DIP = { name: 'Dip', exercise_id: 'D1', sets: 3, reps_min: 8, reps_max: 12 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const THREE = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT] },
]
const plan = (days: object[] = THREE, extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days, ...extra })
const putPlan = (p: object, createdAt = '2026-01-01T00:00:00Z') =>
  h.db.query('insert into workout_plans (version, plan, reason, created_at, written_at) values ($1, $2, $3, $4, $4)', [++versions, JSON.stringify(p), `Version ${versions}`, createdAt])
const CATALOGUE: [string, string, string, string, string][] = [
  ['B1', 'Bench Press (Barbell)', 'weight_reps', 'chest', 'barbell'],
  ['O1', 'Overhead Press', 'weight_reps', 'shoulders', 'barbell'],
  ['D1', 'Dip', 'bodyweight_reps', 'triceps', 'none'],
  ['R1', 'Bent Over Row', 'weight_reps', 'upper_back', 'barbell'],
  ['S1', 'Squat (Barbell)', 'weight_reps', 'quadriceps', 'barbell'],
  ['I1', 'Incline Dumbbell Press', 'weight_reps', 'chest', 'dumbbell'],
  ['M1', 'Chest Press (Machine)', 'weight_reps', 'chest', 'machine'],
  ['F1', 'Cable Fly', 'weight_reps', 'chest', 'machine'],
  ['P1', 'Push Up', 'weight_reps', 'chest', 'none'],
  ['W1', 'Wide Bench Press (Barbell)', 'weight_reps', 'chest', 'barbell'],
]
const putCatalogue = () => Promise.all(CATALOGUE.map(([id, title, type, muscle, equipment]) => h.db.query(`insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment, is_custom) values ($1, $2, $3, $4, '{}', $5, false)`, [id, title, type, muscle, equipment])))
const pain = () => h.get('/api/workouts/pain')
const progress = (week?: string) => h.get(`/api/workouts/progress${week ? `?week=${week}` : ''}`)
const post = (path: string, body: object = {}) => h.call(`/api/workouts/pain${path}`, 'POST', body)
const body = (r: { text: string }) => JSON.parse(r.text)
const push = (id = 'push', start = '2026-01-05T09:00:00Z') =>
  hevyWorkout(id, start, 'Push', [
    doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60], [6, 60]]),
    doneExercise('O1', 'Overhead Press', [[8, 40], [8, 40], [8, 40]]),
    doneExercise('D1', 'Dip', [[8, null], [8, null], [8, null]]),
  ])

const lift = (id: string, start: string, exercises: [string, string, [number | null, number | null, string?][]][], title = 'Push') =>
  hevyWorkout(id, start, title, exercises.map(([tid, name, sets]) => doneExercise(tid, name, sets)))
const SRC = async () => (await h.db.query(`select id from sources where provider = 'hevy'`)).rows[0].id as number
/** The check for a workout, answered like the web form does. */
const check = async (workoutId: string, extra: object = {}) =>
  post('/check', { source_id: await SRC(), workout_id: workoutId, pain: false, soreness: 'none', signs: [], joints: [], ...extra })
const shoulder = (score: number, exercises: string[] = ['B1'], extra: object = {}) => ({ pain: true, joints: [{ joint: 'shoulder', score, exercises, since: 'new', ...extra }] })
const choose = (episode: number, key: string, kind: string, extra: object = {}) => post('/choices', { episode_id: episode, exercise_key: key, kind, ...extra })
const full = () => h.call('/api/workouts/preferences/equipment', 'PUT', { value: 'full_gym' })
const rows = async (table: string) => (await h.db.query(`select * from ${table}`)).rows
const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)

describe('the check after a workout', () => {
  test('asks about the newest workout of the last 48 hours, once; a skip is final; older ones are never asked', async () => {
    now('2026-01-06T10:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push('old', '2026-01-05T09:00:00Z'), push('new', '2026-01-06T08:00:00Z')]
    await h.connect()
    const first = await pain()
    assert.deepEqual([first.hasPlan, first.check.workout.id, first.check.workout.start, first.check.openJoints], [true, 'new', '2026-01-06 08:00', []])
    assert.deepEqual(first.options.joints.map((j: any) => j.id), ['shoulder', 'elbow', 'wrist', 'lower_back', 'hip', 'knee', 'ankle', 'neck', 'other'])
    assert.equal(first.options.signs.length, 6)
    assert.equal((await check('new', { skip: true, pain: undefined, soreness: undefined })).status, 200)
    assert.equal((await pain()).check, null, 'the older workout is not asked after the newer one is skipped')
    assert.equal((await check('new')).status, 200, 'a second answer for the same workout changes nothing')
    const stored = await rows('pain_checks')
    assert.deepEqual([stored.length, stored[0].skipped, stored[0].pain], [1, true, false])
  })

  test('47 and 48 hours are asked, 49 are not', async () => {
    await putPlan(plan())
    h.mock.hevyWorkouts = [push('w', '2026-01-05T12:00:00Z')]
    await h.connect()
    for (const [clock, asked] of [['2026-01-07T11:00:00', true], ['2026-01-07T12:00:00', true], ['2026-01-07T12:01:00', false]] as const) {
      now(clock)
      assert.equal((await pain()).check !== null, asked, clock)
    }
  })

  test('not before the plan starts, nothing without a plan', async () => {
    now('2026-01-05T10:00:00')
    h.mock.hevyWorkouts = [push('w', '2026-01-05T09:00:00Z')]
    await h.connect()
    const none = await pain()
    assert.deepEqual([none.hasPlan, none.check, none.joints, none.advice, none.history], [false, null, [], [], []])
    await putPlan(plan([THREE[0]], { starts_on: '2026-01-06' }))
    assert.equal((await pain()).check, null, 'the workout was the day before the plan started')
  })

  test('the plan start and the 48 hours follow the time zone', async () => {
    await putPlan(plan([THREE[0]]))
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Pacific/Auckland' })
    // Sunday 4 January 12:00 UTC is Monday 5 January 01:00 in Auckland: on the plan's first day.
    h.mock.hevyWorkouts = [push('w', '2026-01-04T12:00:00Z')]
    await h.connect()
    now('2026-01-05T10:00:00')
    const p = await pain()
    assert.deepEqual([p.check.workout.day, p.check.workout.start, p.timeZone], ['2026-01-05', '2026-01-05 01:00', 'Pacific/Auckland'])
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'UTC' })
    assert.equal((await pain()).check, null, 'in UTC it was the day before the plan started')
  })

  test('a workout deleted in Hevy is no longer asked; what the person said stays', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await check('push', shoulder(5))
    await h.db.query(`delete from workouts where ext_id = 'push'`)
    const p = await pain()
    assert.deepEqual([p.check, p.joints.length], [null, 1])
  })

  test('answers are checked: each bad one is refused with a plain message', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    const src = await SRC()
    const ok = { source_id: src, workout_id: 'push', pain: false, soreness: 'none' }
    const hurt = (j: object) => ({ ...ok, pain: true, joints: [{ joint: 'shoulder', score: 5, exercises: ['B1'], since: 'new', ...j }] })
    const cases: [string, object, number, RegExp][] = [
      ['no workout', {}, 400, /The workout must be a whole number/],
      ['workout id', { source_id: src }, 400, /The workout is missing/],
      ['workout id too long', { source_id: src, workout_id: 'x'.repeat(201) }, 400, /The workout is missing/],
      ['unknown workout', { source_id: src, workout_id: 'nope' }, 404, /Workout not found/],
      ['pain', { ...ok, pain: 'no' }, 400, /Say whether you had joint pain/],
      ['soreness', { ...ok, soreness: 'lots' }, 400, /none, some or a lot/],
      ['signs not a list', { ...ok, signs: 'chest' }, 400, /Unknown warning sign/],
      ['unknown sign', { ...ok, signs: ['toothache'] }, 400, /Unknown warning sign/],
      ['pain with no joints', { ...ok, pain: true }, 400, /Pick the joints that hurt/],
      ['joints without pain', { ...ok, joints: [{ joint: 'knee', score: 3 }] }, 400, /only be given with joint pain/],
      ['joints not a list', { ...ok, pain: true, joints: 'knee' }, 400, /Pick the joints that hurt/],
      ['too many joints', { ...ok, pain: true, joints: Array.from({ length: 10 }, () => ({ joint: 'knee', score: 3 })) }, 400, /Pick the joints that hurt/],
      ['unknown joint', hurt({ joint: 'spleen' }), 400, /Unknown joint/],
      ['null joint list item', { ...ok, pain: true, joints: [undefined] }, 400, /Unknown joint/],
      ['joint missing', { ...ok, pain: true, joints: [null] }, 400, /Unknown joint/],
      ['twice', { ...ok, pain: true, joints: [{ joint: 'knee', score: 3, since: 'new' }, { joint: 'knee', score: 4, since: 'new' }] }, 400, /Knee is there twice/],
      ['score 0', hurt({ score: 0 }), 400, /Shoulder pain must be a whole number from 1 to 10/],
      ['score 11', hurt({ score: 11 }), 400, /from 1 to 10/],
      ['score 2.5', hurt({ score: 2.5 }), 400, /from 1 to 10/],
      ['score text', hurt({ score: '5' }), 400, /from 1 to 10/],
      ['exercise not in the workout', hurt({ exercises: ['S1'] }), 400, /Shoulder: that exercise was not in this workout/],
      ['exercises not a list', hurt({ exercises: 'B1' }), 400, /that exercise was not in this workout/],
      ['no since', hurt({ since: undefined }), 400, /new or you have had it a while/],
      ['bad since', hurt({ since: 'yesterday' }), 400, /new or you have had it a while/],
    ]
    for (const [name, b, status, message] of cases) {
      const r = await h.call('/api/workouts/pain/check', 'POST', b)
      assert.equal(r.status, status, `${name}: ${r.text}`)
      assert.match(JSON.parse(r.text).error, message, name)
    }
    assert.equal((await rows('pain_checks')).length, 0, 'nothing was stored')
    assert.equal((await rows('pain_episodes')).length, 0)
  })

  test('a joint with an open pain is not asked "new or a while" again, and the report is added to it', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push(), push('later', '2026-01-07T09:00:00Z')]
    await h.connect()
    await check('push', shoulder(5, ['B1'], { since: 'a_while' }))
    now('2026-01-07T18:00:00')
    assert.deepEqual((await pain()).check.openJoints, ['shoulder'])
    const r = await check('later', shoulder(6, ['O1'], { since: undefined }))
    assert.equal(r.status, 200, r.text)
    const episodes = await rows('pain_episodes')
    assert.deepEqual([episodes.length, episodes[0].since, (await rows('pain_reports')).map((x) => x.score)], [1, 'a_while', [5, 6]])
  })

  test('two joints in one check, and the reports keep their exercises', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    const r = await check('push', { pain: true, joints: [{ joint: 'shoulder', score: 5, exercises: ['B1', 'O1'], since: 'new' }, { joint: 'elbow', score: 2, since: 'new' }] })
    assert.equal(r.status, 200, r.text)
    const p = await pain()
    assert.deepEqual(p.joints.map((j: any) => [j.joint, j.label, j.last.score, j.exercises]), [['shoulder', 'new', 5, ['Bench Press (Barbell)', 'Overhead Press']], ['elbow', 'new', 2, []]])
    assert.deepEqual(p.advice.map((a: any) => [a.joint, a.exercise.name, a.band]).slice(0, 2), [['shoulder', 'Bench Press (Barbell)', 'choose'], ['shoulder', 'Overhead Press', 'choose']])
  })
})

describe('warning signs', () => {
  test('chest pain shows emergency help at once and no advice; the warning is stored', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    assert.equal((await check('push', { ...shoulder(8), signs: ['chest', 'numbness'] })).status, 200)
    const p = await pain()
    assert.deepEqual([p.warning.level, p.warning.title, p.warning.signs, p.advice, p.asks.length], ['emergency', 'Stop training and get emergency help now', ['Chest pain or pressure', 'Numbness, tingling or weakness'], [], 0])
    assert.match(p.warning.detail, /local emergency number/)
    assert.doesNotMatch(JSON.stringify(p), /999|911|112/, 'no country\'s number is written in')
    const [stored] = await rows('pain_checks')
    assert.deepEqual([stored.warning, stored.signs], ['emergency', ['chest', 'numbness']])
    const refused = await choose(p.joints[0].episodeId, 'B1', 'leave_out')
    assert.deepEqual([refused.status, body(refused).error], [400, 'There is no training advice after a warning sign'])
  })

  test('numbness, a hot joint or no weight on it: urgent advice the same day, with no pain needed', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push(), push('later', '2026-01-06T09:00:00Z')]
    await h.connect()
    await check('push', { signs: ['hot_joint'] })
    const p = await pain()
    assert.deepEqual([p.warning.level, p.warning.title, p.joints], ['urgent', 'Stop this exercise and get urgent medical advice today', []])
    now('2026-01-07T18:00:00')
    assert.equal((await pain()).warning.level, 'urgent', 'still there after 48 hours')
    now('2026-01-07T18:01:00')
    assert.equal((await pain()).warning, null, 'after the 48 hours it is not shown')
  })

  test('breathing and fainting are emergencies too; soreness alone is not a warning', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await check('push', { soreness: 'a_lot', signs: ['breathing'] })
    assert.equal((await pain()).warning.level, 'emergency')
  })
})

describe('soreness', () => {
  test('"a lot" gives one line for 72 hours and never changes the plan; MCP hears of it for 7 days', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    const before = await progress('2026-01-05')
    await check('push', { soreness: 'a_lot' })
    const { call } = await assistant()
    assert.match((await pain()).soreness, /Very sore muscles usually pass within a few days. Train other muscles, or go easier/)
    assert.deepEqual(await progress('2026-01-05'), before)
    now('2026-01-08T18:00:00')
    assert.match((await pain()).soreness, /usually pass/)
    now('2026-01-08T18:01:00')
    assert.equal((await pain()).soreness, null)
    assert.deepEqual((await call('get_workout_preferences')).pain_notes, ['Heavy muscle soreness reported 5 Jan: it usually passes, no plan change needed'])
    now('2026-01-12T10:00:00')
    assert.equal((await call('get_workout_preferences')).pain_notes.length, 1, 'day 7')
    now('2026-01-13T10:00:00')
    assert.deepEqual((await call('get_workout_preferences')).pain_notes, [], 'day 8')
  })

  test('some or no soreness shows nothing', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await check('push', { soreness: 'some' })
    assert.equal((await pain()).soreness, null)
  })
})

describe('episodes and their labels', () => {
  const setup = async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    await putCatalogue()
    await full()
    h.mock.hevyWorkouts = [push(), push('wed', '2026-01-07T17:00:00Z')]
    await h.connect()
    await check('push', shoulder(5))
    return (await pain()).joints[0].episodeId as number
  }

  test('new, then ongoing from the report 14 days later: "still sore" adds to the same episode', async () => {
    const id = await setup()
    now('2026-01-18T18:00:00')
    assert.equal((await pain()).joints[0].label, 'new', 'time alone does not move it')
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'sore', score: 4 })).status, 200)
    const j = (await pain()).joints[0]
    assert.deepEqual([j.label, j.note, j.last, j.canAddInjury], ['new', null, { day: '2026-01-18', score: 4 }, false], '13 days after the first report')
    now('2026-01-19T18:00:00')
    await post(`/episodes/${id}/answer`, { answer: 'sore', score: 4 })
    const later = (await pain()).joints[0]
    assert.deepEqual([later.label, later.note.text, later.note.link], ['ongoing', 'This shoulder pain has lasted a while. Think about seeing a doctor or a physiotherapist about it.', undefined])
    assert.equal((await rows('pain_episodes')).length, 1)
  })

  test('long-term by tapping it: offers "Add to injuries in Preferences" only when that joint is an option there and not chosen', async () => {
    const id = await setup()
    assert.equal((await post(`/episodes/${id}/long-term`)).status, 200)
    assert.equal((await post(`/episodes/${id}/long-term`)).status, 200, 'twice is the same as once')
    let j = (await pain()).joints[0]
    assert.deepEqual([j.label, j.canAddInjury, j.note.text], ['long_term', true, 'This shoulder pain is long-term. Think about seeing a doctor or a physiotherapist if you have not.'])
    // The button saves through Preferences: it is never automatic.
    assert.equal((await pain()).injuries.length, 0)
    await h.call('/api/workouts/preferences/injuries', 'PUT', { value: ['shoulder', 'knee'] })
    j = (await pain()).joints[0]
    assert.deepEqual([j.canAddInjury, (await pain()).injuries], [false, ['shoulder', 'knee']])
  })

  test('a joint Preferences has no option for is never offered', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await check('push', { pain: true, joints: [{ joint: 'hip', score: 5, exercises: [], since: 'over_3_months' }] })
    const j = (await pain()).joints[0]
    assert.deepEqual([j.label, j.canAddInjury], ['long_term', false])
  })

  test('"a while" for over 3 months is long-term; "a while" alone is ongoing', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await check('push', { pain: true, joints: [{ joint: 'knee', score: 5, exercises: [], since: 'a_while' }, { joint: 'wrist', score: 5, exercises: [], since: 'over_3_months' }] })
    assert.deepEqual((await pain()).joints.map((j: any) => [j.joint, j.label]), [['knee', 'ongoing'], ['wrist', 'long_term']])
  })

  test('reports more than 90 days apart make it long-term', async () => {
    const id = await setup()
    now('2026-04-05T18:00:00')
    await post(`/episodes/${id}/answer`, { answer: 'sore', score: 4 })
    assert.equal((await pain()).joints[0].label, 'ongoing', '90 days')
    now('2026-04-06T18:00:00')
    await post(`/episodes/${id}/answer`, { answer: 'sore', score: 4 })
    assert.equal((await pain()).joints[0].label, 'long_term', '91 days')
  })

  test('"Pain is gone" closes it, twice is fine, and the history keeps it; a new report opens a new episode', async () => {
    const id = await setup()
    now('2026-01-07T09:00:00')
    assert.equal((await post(`/episodes/${id}/gone`)).status, 200)
    assert.equal((await post(`/episodes/${id}/gone`)).status, 200)
    const p = await pain()
    assert.deepEqual([p.joints, p.advice, p.history[0].label, p.history[0].episodes[0]], [[], [], 'gone', { id, label: 'gone', from: '2026-01-05', to: '2026-01-07', reports: [{ day: '2026-01-05', score: 5 }] }])
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'sore', score: 3 })).status, 400)
    assert.equal((await post(`/episodes/${id}/long-term`)).status, 400)
    now('2026-01-07T18:00:00')
    await check('wed', shoulder(3))
    assert.equal((await rows('pain_episodes')).length, 2)
    assert.equal((await pain()).history[0].episodes.length, 2)
  })

  /** Reports the shoulder on each day, saying it is gone before the next one. */
  const episodesOn = async (days: string[]) => {
    now('2026-01-05T18:00:00')
    await putPlan(plan([THREE[0]], { weeks: 20 }))
    h.mock.hevyWorkouts = days.map((d, i) => push(`w${i}`, `${d}T09:00:00Z`))
    await h.connect()
    for (const [i, d] of days.entries()) {
      now(`${d}T18:00:00`)
      await check(`w${i}`, shoulder(4, []))
      if (i < days.length - 1) await post(`/episodes/${(await pain()).joints[0].episodeId}/gone`)
    }
    return (await pain()).joints[0]
  }

  test('returning: 3 separate episodes in 42 days, with the NHS sentence and link', async () => {
    const j = await episodesOn(['2026-01-05', '2026-01-19', '2026-02-16'])
    assert.equal(j.label, 'returning')
    assert.deepEqual(j.note, {
      text: "You've reported shoulder pain 3 times in 6 weeks. The NHS advises seeing a GP if joint pain keeps coming back. This is not a diagnosis.",
      link: { phrase: 'NHS advises', href: 'https://www.nhs.uk/symptoms/joint-pain/' },
    })
  })

  test('43 days is not returning', async () => {
    const j = await episodesOn(['2026-01-05', '2026-01-19', '2026-02-17'])
    assert.deepEqual([j.label, j.note], ['new', null])
  })
})

/** More workouts arriving after the clock has moved on. */
const add = async (...w: ReturnType<typeof push>[]) => {
  h.mock.hevyWorkouts.push(...w)
  await h.syncer.run(true)
}
/** A fresh week of Monday pushes: the plan, the catalogue and the shoulder reported on the bench after Monday 5 January. */
const sore = async (score = 5, exercises = ['B1'], p: object = plan(), first = push()) => {
  now('2026-01-05T18:00:00')
  await putPlan(p)
  await putCatalogue()
  h.mock.hevyWorkouts = [first]
  await h.connect()
  await full()
  await check('push', shoulder(score, exercises))
  return (await pain()).joints[0].episodeId as number
}
const dayOf = (p: any, index: number) => p.days[index]
const benchOn = (p: any, index = 0) => dayOf(p, index).exercises[0]

describe('advice by score', () => {
  test('1 to 3 carry on, 4 to 6 choose, 7 and more leave it out; the choices offered follow', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    await putCatalogue()
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await full()
    const joints = [['shoulder', 3], ['hip', 4], ['wrist', 6], ['elbow', 7], ['neck', 10]]
    await check('push', { pain: true, joints: joints.map(([joint, score]) => ({ joint, score, exercises: ['B1'], since: 'new' })) })
    const p = await pain()
    const by = Object.fromEntries(p.advice.map((a: any) => [a.joint, a]))
    assert.deepEqual(joints.map(([j]) => [by[j as string].band, by[j as string].kinds]), [
      ['carry_on', []], ['choose', ['lighter', 'swap', 'keep']], ['choose', ['lighter', 'swap', 'keep']], ['leave_out', ['leave_out', 'keep']], ['leave_out', ['leave_out', 'keep']],
    ])
    assert.match(by.shoulder.text, /Mild shoulder pain. Carry on as planned/)
    assert.match(by.wrist.text, /Nothing changes until you choose: go lighter, swap it, or keep it as planned/)
    assert.match(by.neck.text, /Leaving it out next time is the careful choice. Consider seeing a doctor or a physiotherapist/)
    assert.deepEqual([by.hip.lighter.weight_kg, by.elbow.lighter, by.elbow.swaps, by.hip.due.date], [47.5, null, [], '2026-01-12'])
    const id = (j: string) => by[j].episodeId
    const refused = [
      [await choose(id('shoulder'), 'B1', 'keep'), /There is nothing to choose at this score/],
      [await choose(id('elbow'), 'B1', 'lighter'), /That choice is not offered at this score/],
      [await choose(id('elbow'), 'B1', 'swap', { replacement_id: 'I1' }), /not offered/],
      [await choose(id('hip'), 'B1', 'leave_out'), /not offered/],
    ] as const
    for (const [r, message] of refused) {
      assert.equal(r.status, 400)
      assert.match(body(r).error, message)
    }
    assert.equal((await rows('pain_choices')).length, 0)
  })

  test('an exercise the plan has no more of has advice but nothing to choose', async () => {
    const id = await sore(5, ['B1'], plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] }], { weeks: 1 }))
    const a = (await pain()).advice[0]
    assert.deepEqual([a.due, a.kinds, a.lighter, a.swaps], [null, [], null, []])
    const r = await choose(id, 'B1', 'lighter')
    assert.deepEqual([r.status, body(r).error], [400, 'This exercise is not due again in your plan, so there is nothing to change'])
  })

  test('an exercise not in the current plan has no advice', async () => {
    const id = await sore(5, ['S1'], plan(), lift('push', '2026-01-05T09:00:00Z', [['B1', 'Bench Press (Barbell)', [[6, 60]]], ['O1', 'Overhead Press', [[8, 40]]], ['D1', 'Dip', [[8, null]]], ['S1', 'Squat (Barbell)', [[5, 100]]]]))
    await putPlan(plan([THREE[0]]))
    assert.equal((await pain()).advice.length, 0, 'a new plan version without it')
    void id
  })
})

describe('choices', () => {
  test('a lighter choice shows on the next due day only, with the numbers, and can be undone', async () => {
    const id = await sore()
    assert.equal(benchOn(await progress('2026-01-12')).pain, null, 'nothing changes until the person chooses')
    const first = await choose(id, 'B1', 'lighter')
    assert.equal(first.status, 200, first.text)
    const again = await choose(id, 'B1', 'lighter')
    assert.deepEqual([body(again).id, (await rows('pain_choices')).length], [body(first).id, 1], 'a second click is the same choice')
    const other = await choose(id, 'B1', 'keep')
    assert.deepEqual([other.status, body(other).error], [400, 'You already chose for this exercise. Undo that first to choose again'])

    const week = await progress('2026-01-12')
    assert.deepEqual(benchOn(week).pain, { kind: 'lighter', open: true, choiceId: body(first).id, reason: 'Lighter because of your shoulder pain', prescription: { sets: 3, weight_kg: 47.5, reps_min: 6, reps_max: 8 }, replacement: null })
    assert.deepEqual([benchOn(week).target.weight_kg, week.days[0].exercises[1].pain], [60, null], 'the target is unchanged; nothing else in the plan moves')
    assert.equal(benchOn(await progress('2026-01-19')).pain, null, 'it covers only the next time')
    assert.equal(benchOn(await progress('2026-01-05')).pain, null, 'and not the day just done')
    assert.deepEqual((await pain()).advice, [], 'chosen: the advice is gone')
    const row = (await rows('pain_choices'))[0]
    assert.deepEqual([row.version, row.exercise_key, row.kind, row.due_week, row.due_day], [1, 'B1', 'lighter', '2026-01-12', 0])

    assert.equal((await post(`/choices/${row.id}/undo`)).status, 200)
    assert.equal((await post(`/choices/${row.id}/undo`, { part: 'choice' })).status, 200, 'undoing twice is the same as once')
    assert.equal(benchOn(await progress('2026-01-12')).pain, null)
    assert.equal((await pain()).advice.length, 1, 'the advice is back')
    assert.equal((await choose(id, 'B1', 'keep')).status, 200)
  })

  test('swap: one of the suggested exercises, shown instead on that day; no weight', async () => {
    const id = await sore()
    const p = await pain()
    assert.equal((await choose(id, 'B1', 'swap')).status, 400)
    assert.equal((await choose(id, 'B1', 'swap', { replacement_id: 'T1' })).status, 400, 'not a suggestion')
    assert.equal((await choose(id, 'B1', 'swap', { replacement_id: p.advice[0].swaps[0].id })).status, 200)
    const adj = benchOn(await progress('2026-01-12')).pain
    assert.deepEqual([adj.kind, adj.replacement, adj.prescription, adj.reason], ['swap', { id: 'F1', name: 'Cable Fly' }, null, 'Swapped because of your shoulder pain. Pick a weight that does not hurt'])
  })

  test('a swap for an exercise Hevy does not list has nothing to swap to', async () => {
    const id = await sore()
    await h.db.query(`delete from exercises where id = 'B1'`)
    const r = await choose(id, 'B1', 'swap', { replacement_id: 'I1' })
    assert.deepEqual([r.status, body(r).error], [400, 'Pick one of the suggested exercises to swap in'])
    assert.deepEqual((await pain()).advice[0].swaps, [])
  })

  test('leave it out: "Left out" on that day; "keep as planned" changes nothing', async () => {
    const id = await sore(8)
    assert.equal((await choose(id, 'B1', 'leave_out')).status, 200)
    assert.deepEqual([benchOn(await progress('2026-01-12')).pain.kind, benchOn(await progress('2026-01-12')).pain.prescription], ['leave_out', null])
    const row = (await rows('pain_choices'))[0]
    await post(`/choices/${row.id}/undo`)
    assert.equal((await choose(id, 'B1', 'keep')).status, 200)
    assert.equal(benchOn(await progress('2026-01-12')).pain, null)
  })

  test('choices are checked', async () => {
    const id = await sore()
    const cases: [string, object, number, RegExp][] = [
      ['no pain', { exercise_key: 'B1', kind: 'keep' }, 400, /The pain must be a whole number/],
      ['unknown pain', { episode_id: 999, exercise_key: 'B1', kind: 'keep' }, 404, /Pain not found/],
      ['kind', { episode_id: id, exercise_key: 'B1', kind: 'sulk' }, 400, /not offered at this score/],
      ['no key', { episode_id: id, kind: 'keep' }, 400, /not part of this report/],
      ['other exercise', { episode_id: id, exercise_key: 'R1', kind: 'keep' }, 400, /not part of this report or not in your plan/],
      ['unknown exercise', { episode_id: id, exercise_key: 'zzz', kind: 'keep' }, 400, /not part of this report or not in your plan/],
    ]
    for (const [name, b, status, message] of cases) {
      const r = await post('/choices', b)
      assert.equal(r.status, status, `${name}: ${r.text}`)
      assert.match(body(r).error, message, name)
    }
    await post(`/episodes/${id}/gone`)
    assert.deepEqual([(await choose(id, 'B1', 'keep')).status, body(await choose(id, 'B1', 'keep')).error], [400, 'That pain has already ended'])
  })

  test('undoing needs a real choice and a real part', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    const [row] = await rows('pain_choices')
    for (const [path, b, status] of [['/choices/999/undo', {}, 404], ['/choices/abc/undo', {}, 404], [`/choices/${row.id}/undo`, { part: 'both' }, 400]] as const) {
      assert.equal((await post(path, b)).status, status, path)
    }
    assert.equal((await post(`/choices/${row.id}/undo`, { part: 'comeback' })).status, 200)
    assert.equal(benchOn(await progress('2026-01-12')).pain.kind, 'lighter', 'only the first time back was undone')
  })
})

const SQ = (sets: number, reps: number, kg: number) => ({ name: 'Squat (Barbell)', exercise_id: 'S1', sets, reps_min: reps, reps_max: reps, weight_kg: kg })
const workoutOf = (id: string, start: string, exercises: [string, string, [number | null, number | null, string?][]][], title = 'Push') => lift(id, start, exercises, title)
const BENCH_SETS = (kg: number, reps = 6): [string, string, [number, number][]] => ['B1', 'Bench Press (Barbell)', [[reps, kg], [reps, kg], [reps, kg]]]
const REST_OF_PUSH: [string, string, [number, number | null][]][] = [['O1', 'Overhead Press', [[8, 40], [8, 40], [8, 40]]], ['D1', 'Dip', [[8, null], [8, null], [8, null]]]]

describe('after a choice: used up, and back at normal', () => {
  test('the pain ends two days later: the exercise that was left out is back on its next day, a little lighter', async () => {
    const id = await sore(8)
    await choose(id, 'B1', 'leave_out')
    assert.equal(benchOn(await progress('2026-01-12')).pain.kind, 'leave_out')
    now('2026-01-07T10:00:00')
    assert.equal((await post(`/episodes/${id}/gone`)).status, 200)
    const b = benchOn(await progress('2026-01-12'))
    assert.deepEqual([b.pain.kind, b.pain.reason, b.pain.prescription.weight_kg], ['comeback', 'First time back after shoulder pain', 52.5])
  })

  test('a day done without an exercise says when that was the person\'s choice after pain', async () => {
    const id = await sore(8)
    const without = () => add(workoutOf('push2', '2026-01-12T09:00:00Z', REST_OF_PUSH))
    await choose(id, 'B1', 'leave_out')
    now('2026-01-12T18:00:00')
    await without()
    const b = benchOn(await progress('2026-01-12'))
    assert.deepEqual([b.result, b.note], ['skipped', 'You left it out because of pain.'])
    now('2026-01-13T18:00:00')
    await post(`/episodes/${id}/gone`)
    assert.equal(benchOn(await progress('2026-01-12')).note, 'You left it out because of pain.', 'also once the pain is gone')
    await post(`/choices/${(await rows('pain_choices'))[0].id}/undo`)
    assert.equal(benchOn(await progress('2026-01-12')).note, null)
  })

  test('a swapped exercise is named on the done day', async () => {
    const id = await sore()
    await choose(id, 'B1', 'swap', { replacement_id: 'F1' })
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [['F1', 'Cable Fly', [[8, 20], [8, 20], [8, 20]]], ...REST_OF_PUSH]))
    assert.equal(benchOn(await progress('2026-01-12')).note, 'You swapped it for Cable Fly because of pain.')
  })

  test('lighter, then the first time back, then normal: neither workout counts as training lighter', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')

    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    const week = await progress('2026-01-12')
    assert.equal(benchOn(week).result, 'met', 'judged against the lighter day it was asked to be, not against 60 kg')
    assert.equal(benchOn(week).pain, null, 'a done day shows no change')
    const back = benchOn(await progress('2026-01-19'))
    assert.deepEqual([back.target, back.pain.kind, back.pain.reason, back.pain.prescription], [{ weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 7 }, 'comeback', 'A little lighter, because you have not said your shoulder pain is gone', { sets: 3, weight_kg: 52.5, reps_min: 6, reps_max: 8 }])

    // Asked "How is your shoulder?" before it comes round again: gone.
    now('2026-01-17T10:00:00')
    const ask = (await pain()).asks[0]
    assert.deepEqual([ask.joint, ask.due.date, ask.exercises], ['shoulder', '2026-01-19', ['Bench Press (Barbell)']])
    assert.equal((await post(`/episodes/${ask.episodeId}/gone`)).status, 200)
    assert.equal((await pain()).asks.length, 0)
    assert.equal(benchOn(await progress('2026-01-19')).pain.reason, 'First time back after shoulder pain')
    assert.equal(benchOn(await progress('2026-01-12')).target.weight_kg, 47.5, 'the done day shows what was asked of it')
    assert.match(benchOn(await progress('2026-01-12')).note, /^Lighter than usual because of pain/)

    now('2026-01-19T18:00:00')
    await add(workoutOf('push3', '2026-01-19T09:00:00Z', [BENCH_SETS(52.5), ...REST_OF_PUSH]))
    assert.equal(benchOn(await progress('2026-01-19')).result, 'met')
    const normal = benchOn(await progress('2026-01-26'))
    assert.deepEqual([normal.target, normal.pain, normal.change.workout.id], [{ weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 7 }, null, 'push'], 'two lighter workouts in a row did not move the target; the last change is still the first workout\'s')
  })

  test('the same two workouts without a choice do move the target down: the choice is what keeps them out', async () => {
    await sore()
    now('2026-01-19T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]), workoutOf('push3', '2026-01-19T09:00:00Z', [BENCH_SETS(52.5), ...REST_OF_PUSH]))
    const t = benchOn(await progress('2026-01-26'))
    assert.equal(t.target.weight_kg, 52.5)
    assert.match(t.change.reason, /trained lighter than 60 kg in 2 workouts in a row/)
  })

  test('a due day that passes done without the exercise, or missed, ends the choice; the exercise is not fitted in elsewhere', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    now('2026-01-13T10:00:00')
    const week = await progress('2026-01-12')
    assert.equal(week.days[0].status, 'missed')
    const names = week.days.flatMap((d: any) => d.fitted.map((f: any) => f.exercise.name))
    assert.deepEqual(names.sort(), ['Dip', 'Overhead Press'], 'the bench was made lighter by choice, not missed')
    assert.deepEqual(week.dropped, [])
    // Next time it is due it is the first time back, at 10% less; the person is also asked first.
    assert.deepEqual([benchOn(await progress('2026-01-19')).pain.kind, benchOn(await progress('2026-01-19')).pain.prescription.weight_kg], ['comeback', 52.5])
    // Undoing the choice makes it ordinary missed work again.
    await post(`/choices/${(await rows('pain_choices'))[0].id}/undo`)
    const again = await progress('2026-01-12')
    assert.ok(again.days.flatMap((d: any) => d.fitted.map((f: any) => f.exercise.name)).includes('Bench Press (Barbell)'))
  })

  test('left out or swapped work done without it is not fitted in elsewhere; undo makes it missed work again', async () => {
    const id = await sore(8, ['O1'])
    await choose(id, 'O1', 'leave_out')
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(60), ['D1', 'Dip', [[8, null], [8, null], [8, null]]]]))
    const fitted = async () => (await progress('2026-01-12')).days.flatMap((d: any) => d.fitted.map((f: any) => f.exercise.name))
    assert.deepEqual(await fitted(), [])
    await post(`/choices/${(await rows('pain_choices'))[0].id}/undo`)
    assert.deepEqual(await fitted(), ['Overhead Press'])
  })

  test('a swap is used up by the replacement; the original is the first time back after it', async () => {
    const id = await sore()
    const swaps = (await pain()).advice[0].swaps
    assert.equal(swaps[0].id, 'F1')
    await choose(id, 'B1', 'swap', { replacement_id: 'F1' })
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [['F1', 'Cable Fly', [[10, 20], [10, 20], [10, 20]]], ...REST_OF_PUSH]))
    const names = (await progress('2026-01-12')).days.flatMap((d: any) => d.fitted.map((f: any) => f.exercise.name))
    assert.deepEqual(names, [], 'the swapped exercise is not missed work')
    assert.equal(benchOn(await progress('2026-01-19')).pain.kind, 'comeback')
  })

  test('"still sore" after the choice: advice again, and until the person chooses it stays a little lighter', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    now('2026-01-17T10:00:00')
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'sore', score: 6 })).status, 200)
    const p = await pain()
    assert.deepEqual([p.advice.map((a: any) => a.exercise.name), benchOn(await progress('2026-01-19')).pain.prescription.weight_kg], [['Bench Press (Barbell)'], 52.5])
    assert.equal((await choose(id, 'B1', 'keep')).status, 200)
    assert.equal(benchOn(await progress('2026-01-19')).pain, null, 'keep as planned is respected')
    assert.deepEqual(p.joints[0].last, { day: '2026-01-17', score: 6 })
  })

  test('the first time back can be undone; it is then an ordinary workout', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    const adj = benchOn(await progress('2026-01-19')).pain
    assert.equal((await post(`/choices/${adj.choiceId}/undo`, { part: 'comeback' })).status, 200)
    assert.equal(benchOn(await progress('2026-01-19')).pain, null)
  })

  test('a workout deleted or changed in Hevy puts the choice back in force', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    assert.equal(benchOn(await progress('2026-01-19')).pain.kind, 'comeback')
    await h.db.query(`delete from workouts where ext_id = 'push2'`)
    now('2026-01-12T08:00:00')
    assert.equal(benchOn(await progress('2026-01-12')).pain.kind, 'lighter')
    assert.equal(benchOn(await progress('2026-01-19')).pain, null)
    // Edited so that the bench was only warmed up: the same.
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    await h.db.query(`update workouts set raw = jsonb_set(raw, '{exercises,0,sets}', '[{"type":"warmup","weight_kg":47.5,"reps":6}]') where ext_id = 'push2'`)
    // The day was done without the bench: that also ends the choice, and the bench is not fitted in elsewhere.
    const week = await progress('2026-01-12')
    assert.deepEqual([week.days[0].status, benchOn(week).result, week.days.flatMap((d: any) => d.fitted)], ['done', 'skipped', []])
    assert.equal(benchOn(await progress('2026-01-19')).pain.kind, 'comeback')
  })

  test('a new plan version clears the choice, and its targets are plain', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    await putPlan(plan(), '2026-01-06T00:00:00Z')
    assert.equal(benchOn(await progress('2026-01-12')).pain, null)
    assert.deepEqual((await pain()).advice, [], 'the advice is chosen: nothing more to ask')
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    assert.equal(benchOn(await progress('2026-01-12')).result, 'below', 'the old choice no longer excuses the lighter day')
    assert.equal(benchOn(await progress('2026-01-19')).pain, null)
  })

  test('an older version\'s week still skips the exposures made under its choice', async () => {
    const id = await sore()
    await choose(id, 'B1', 'lighter')
    now('2026-01-20T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]), workoutOf('push1b', '2026-01-13T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]))
    const before = benchOn(await progress('2026-01-19'))
    await putPlan(plan(), '2026-02-01T00:00:00Z')
    const old = benchOn(await progress('2026-01-19'))
    assert.deepEqual([old.target.weight_kg, old.pain], [60, null])
    assert.deepEqual(old.target, before.target)
  })
})

describe('which day a choice covers', () => {
  test('the same exercise on two days: only the first not yet done', async () => {
    const two = plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }, { name: 'Upper', weekday: 'thu', exercises: [BENCH] }])
    const id = await sore(5, ['B1'], two, lift('push', '2026-01-05T09:00:00Z', [BENCH_SETS(60)]))
    await choose(id, 'B1', 'lighter')
    const week = await progress('2026-01-05')
    assert.deepEqual([benchOn(week, 0).pain, benchOn(week, 1).pain.kind, benchOn(week, 1).pain.prescription.weight_kg], [null, 'lighter', 47.5])
    assert.deepEqual([benchOn(await progress('2026-01-12'), 0).pain, benchOn(await progress('2026-01-12'), 1).pain], [null, null])
    // Thursday done: used up. Monday after it is the first time back, Thursday after that is normal.
    now('2026-01-08T18:00:00')
    await add(lift('upper', '2026-01-08T09:00:00Z', [BENCH_SETS(47.5)], 'Upper'))
    const next = await progress('2026-01-12')
    assert.deepEqual([benchOn(next, 0).pain.kind, benchOn(next, 1).pain], ['comeback', null])
  })

  test('heavy and light days: a lighter choice is a fifth off that day\'s own target', async () => {
    const hl = plan([{ name: 'Heavy', weekday: 'mon', exercises: [SQ(5, 3, 100)] }, { name: 'Light', weekday: 'thu', exercises: [SQ(3, 8, 70)] }], { plan_type: 'heavy_light' })
    now('2026-01-05T18:00:00')
    await putPlan(hl)
    await putCatalogue()
    h.mock.hevyWorkouts = [lift('heavy', '2026-01-05T09:00:00Z', [['S1', 'Squat (Barbell)', Array.from({ length: 5 }, () => [3, 100] as [number, number])]], 'Heavy')]
    await h.connect()
    await check('heavy', { pain: true, joints: [{ joint: 'knee', score: 5, exercises: ['S1'], since: 'new' }] })
    const advice = (await pain()).advice[0]
    assert.deepEqual([advice.due.name, advice.lighter], ['Light', { sets: 3, weight_kg: 55, reps_min: 8, reps_max: 8 }])
    await choose(advice.episodeId, 'S1', 'lighter')
    const week = await progress('2026-01-05')
    assert.deepEqual([benchOn(week, 0).pain, benchOn(week, 1).pain.prescription], [null, { sets: 3, weight_kg: 55, reps_min: 8, reps_max: 8 }])
  })

  test('several joints on one exercise: the most careful choice wins', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    await putCatalogue()
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await full()
    await check('push', { pain: true, joints: [{ joint: 'shoulder', score: 5, exercises: ['B1'], since: 'new' }, { joint: 'elbow', score: 8, exercises: ['B1'], since: 'new' }, { joint: 'wrist', score: 5, exercises: ['B1'], since: 'new' }] })
    const advice = (await pain()).advice
    assert.deepEqual(advice.map((a: any) => a.joint), ['shoulder', 'elbow', 'wrist'])
    const [s, e, w] = advice.map((a: any) => a.episodeId)
    await choose(s, 'B1', 'lighter')
    assert.equal(benchOn(await progress('2026-01-12')).pain.kind, 'lighter')
    await choose(w, 'B1', 'swap', { replacement_id: 'I1' })
    assert.equal(benchOn(await progress('2026-01-12')).pain.kind, 'swap')
    await choose(e, 'B1', 'leave_out')
    const adj = benchOn(await progress('2026-01-12')).pain
    assert.deepEqual([adj.kind, adj.reason], ['leave_out', 'Left out because of your elbow pain'])
    // Two lighter choices are one cut, not two.
    await post(`/choices/${(await rows('pain_choices')).find((c) => c.kind === 'leave_out').id}/undo`)
    await post(`/choices/${(await rows('pain_choices')).find((c) => c.kind === 'swap').id}/undo`)
    await choose(e, 'B1', 'keep')
    assert.equal(benchOn(await progress('2026-01-12')).pain.prescription.weight_kg, 47.5)
  })
})

describe('"How is your joint?" before it comes round again', () => {
  const asked = async () => (await pain()).asks

  test('asked when an affected exercise is due within 2 days; skip is final for that day; two unanswered make it unknown', async () => {
    const id = await sore()
    now('2026-01-08T10:00:00')
    assert.deepEqual(await asked(), [], 'the next workout is legs, and the bench is 4 days away')
    now('2026-01-10T10:00:00')
    const [ask] = await asked()
    assert.deepEqual([ask.episodeId, ask.name, ask.due], [id, 'Shoulder', { week: '2026-01-12', index: 0, name: 'Push', date: '2026-01-12' }])
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'skip' })).status, 200)
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'skip' })).status, 200, 'skipping when nothing is asked changes nothing')
    assert.deepEqual(await asked(), [])
    assert.equal((await rows('pain_ask_skips')).length, 1)
    // Monday went by with no workout: the first question was not answered. The second is for the Monday after.
    now('2026-01-13T10:00:00')
    assert.deepEqual([await asked(), (await pain()).joints[0].label], [[], 'new'])
    now('2026-01-17T10:00:00')
    assert.equal((await asked())[0].due.date, '2026-01-19')
    await post(`/episodes/${id}/answer`, { answer: 'skip' })
    assert.deepEqual([await asked(), (await rows('pain_ask_skips')).length], [[], 2])
    now('2026-01-20T10:00:00')
    const p = await pain()
    assert.deepEqual([p.asks, p.joints[0].label, p.joints[0].note], [[], 'unknown', null])
    now('2026-02-20T10:00:00')
    assert.deepEqual([await asked(), (await pain()).joints[0].label], [[], 'unknown'], 'asking stops, and time alone does not change the label')
    const { call } = await assistant()
    assert.deepEqual((await call('get_workout_preferences')).pain_notes, ['Shoulder pain (5/10) not confirmed since 5 Jan: ask the person'])
    // "Pain is gone" works on an unknown pain.
    assert.equal((await post(`/episodes/${id}/gone`)).status, 200)
    assert.equal((await pain()).joints.length, 0)
  })

  test('a day done without an answer counts too; a new report starts the count again', async () => {
    const id = await sore()
    now('2026-01-12T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(60), ...REST_OF_PUSH]))
    now('2026-01-20T10:00:00')
    assert.equal((await pain()).joints[0].label, 'unknown', 'Monday 12 done and Monday 19 missed, neither answered')
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'sore', score: 4 })).status, 200)
    const p = await pain()
    assert.deepEqual([p.joints[0].label, p.joints[0].last, p.advice.map((a: any) => a.exercise.name)], ['ongoing', { day: '2026-01-20', score: 4 }, ['Bench Press (Barbell)']])
  })

  test('"still sore" on a question: the score is checked and advice comes again for the exercises that hurt', async () => {
    const id = await sore(5, ['B1', 'O1'])
    await choose(id, 'B1', 'keep')
    now('2026-01-10T10:00:00')
    for (const b of [{ answer: 'sore' }, { answer: 'sore', score: 0 }, { answer: 'sore', score: 11 }, { answer: 'sore', score: 'a lot' }, { answer: 'maybe' }, {}]) {
      assert.equal((await post(`/episodes/${id}/answer`, b)).status, 400, JSON.stringify(b))
    }
    assert.equal((await post('/episodes/999/answer', { answer: 'skip' })).status, 404)
    assert.equal((await post('/episodes/abc/gone')).status, 404)
    assert.equal((await post('/episodes/0/long-term')).status, 404)
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'sore', score: 8 })).status, 200)
    const p = await pain()
    assert.deepEqual(p.advice.map((a: any) => [a.exercise.name, a.band, a.kinds]), [['Bench Press (Barbell)', 'leave_out', ['leave_out', 'keep']], ['Overhead Press', 'leave_out', ['leave_out', 'keep']]])
    assert.equal((await rows('pain_reports')).at(-1).exercises.length, 2)
    await post(`/episodes/${id}/gone`)
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'skip' })).status, 200, 'skipping a question that is not asked changes nothing')
    assert.equal((await post(`/episodes/${id}/answer`, { answer: 'sore', score: 3 })).status, 400, 'ended')
  })
})

describe('history and delete', () => {
  test('the history lists each joint with its label, dates and scores', async () => {
    const id = await sore(6)
    now('2026-01-08T10:00:00')
    await post(`/episodes/${id}/answer`, { answer: 'sore', score: 4 })
    now('2026-01-09T10:00:00')
    await post(`/episodes/${id}/gone`)
    const [h1] = (await pain()).history
    assert.deepEqual(h1, { joint: 'shoulder', name: 'Shoulder', label: 'gone', episodes: [{ id, label: 'gone', from: '2026-01-05', to: '2026-01-09', reports: [{ day: '2026-01-05', score: 6 }, { day: '2026-01-08', score: 4 }] }] })
  })

  test('deleting removes every pain and soreness row, so targets are the plain fold again; answered workouts are not asked again', async () => {
    const id = await sore()
    await h.call('/api/workouts/preferences/injuries', 'PUT', { value: ['knee'] })
    await choose(id, 'B1', 'lighter')
    now('2026-01-19T18:00:00')
    await add(workoutOf('push2', '2026-01-12T09:00:00Z', [BENCH_SETS(47.5), ...REST_OF_PUSH]), workoutOf('push3', '2026-01-19T09:00:00Z', [BENCH_SETS(52.5), ...REST_OF_PUSH]))
    await check('push2', { soreness: 'a_lot' })
    await post(`/episodes/${id}/gone`)
    assert.equal(benchOn(await progress('2026-01-26')).target.weight_kg, 60)
    assert.equal((await pain()).check.workout.id, 'push3')

    assert.equal((await h.call('/api/workouts/pain', 'DELETE')).status, 200)
    assert.equal((await h.call('/api/workouts/pain', 'DELETE')).status, 200, 'twice is the same as once')
    for (const t of ['pain_checks', 'pain_episodes', 'pain_reports', 'pain_choices', 'pain_ask_skips']) assert.equal((await rows(t)).length, 0, t)
    assert.equal(benchOn(await progress('2026-01-26')).target.weight_kg, 52.5, 'what the plain fold says: two lighter workouts')
    const p = await pain()
    assert.deepEqual([p.check, p.joints, p.history, p.advice, p.soreness, p.warning], [null, [], [], [], null, null], 'push3 had no answer, but started before the deletion')
    assert.deepEqual((await h.get('/api/workouts/preferences')).answers.injuries, ['knee'], 'injuries in Preferences are untouched')
    // A workout after the deletion is asked about as usual.
    now('2026-01-21T09:00:00')
    await add(workoutOf('push4', '2026-01-21T08:00:00Z', [BENCH_SETS(60), ...REST_OF_PUSH]))
    assert.equal((await pain()).check.workout.id, 'push4')
  })
})

describe('what assistants see', () => {
  test('short dated notes in both reads; a pain that ended for 14 days; a returning joint says so; no history, no warnings', async () => {
    const id = await sore(5)
    const { client, call } = await assistant()
    const both = async () => {
      const [a, b] = [(await call('get_workout_preferences')).pain_notes, (await call('get_workout_plan')).pain_notes]
      assert.deepEqual(a, b)
      return a
    }
    assert.deepEqual(await both(), ['Shoulder pain reported 5 Jan (5/10), new: plan around it'])
    now('2026-01-19T18:00:00')
    await post(`/episodes/${id}/answer`, { answer: 'sore', score: 7 })
    assert.deepEqual(await both(), ['Shoulder pain reported 19 Jan (7/10), ongoing: plan around it'])
    assert.equal((await post(`/episodes/${id}/gone`)).status, 200)
    assert.deepEqual(await both(), ['Shoulder pain ended 19 Jan: plan normally'])
    now('2026-02-02T18:00:00')
    assert.deepEqual(await both(), ['Shoulder pain ended 19 Jan: plan normally'], '14 days after')
    now('2026-02-03T18:00:00')
    assert.deepEqual(await both(), [], 'then nothing')
    // The preferences read says what the notes are for; the save says to respect them.
    const tools = (await client.listTools()).tools
    assert.equal(tools.length, 32, 'only suggest_preference_change was added')
    const save = tools.find((t) => t.name === 'save_workout_plan')!.description!
    assert.match(save, /Respect pain_notes from get_workout_plan: plan around pain that is current, and do not avoid an exercise once its pain has ended/)
    for (const name of ['get_workout_preferences', 'get_workout_plan']) assert.match(tools.find((t) => t.name === name)!.description!, /pain_notes/)
    const progressOut = await call('get_plan_progress', { week: '2026-01-12' })
    assert.doesNotMatch(JSON.stringify(progressOut), /"pain"/, 'what hurt, and what was chosen, are not in the progress an assistant reads')
    await client.close()
  })

  test('a returning joint is flagged in the note, and the warning is never given', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan([THREE[0]], { weeks: 20 }))
    h.mock.hevyWorkouts = ['2026-01-05', '2026-01-19', '2026-02-16'].map((d, i) => push(`w${i}`, `${d}T09:00:00Z`))
    await h.connect()
    const { call } = await assistant()
    for (const [i, d] of ['2026-01-05', '2026-01-19', '2026-02-16'].entries()) {
      now(`${d}T18:00:00`)
      await check(`w${i}`, { ...shoulder(4, []), signs: i === 2 ? ['chest'] : [] })
      if (i < 2) await post(`/episodes/${(await pain()).joints[0].episodeId}/gone`)
    }
    const notes = (await call('get_workout_plan')).pain_notes
    assert.deepEqual(notes, ['Shoulder pain reported 16 Feb (4/10), returning, it has come back 3 times in 6 weeks: plan around it'])
    assert.doesNotMatch(JSON.stringify(notes), /chest|emergency|warning/i)
  })

  test('pain notes travel only with the workouts tools: an app without that group never sees them', async () => {
    await sore()
    const { access } = await mcpSignIn(h, 'No workouts', ['health', 'body', 'nutrition'])
    const { client, call } = await mcpConnect(h, access)
    const names = (await client.listTools()).tools.map((t) => t.name)
    assert.ok(!names.includes('get_workout_plan') && !names.includes('get_workout_preferences'))
    await assert.rejects(call('get_workout_plan'))
    await client.close()
  })
})

describe('a lifter with 27 workouts', () => {
  /** Nine weeks of Monday push, Wednesday pull and Friday legs. Build-up sets are logged as normal; some weeks have fewer sets than planned. */
  const season = () => {
    const out: ReturnType<typeof push>[] = []
    for (let w = 0; w < 9; w++) {
      const monday = new Date(Date.parse('2026-01-05T09:00:00Z') + w * 7 * 86_400_000)
      const at = (n: number) => new Date(monday.getTime() + n * 86_400_000).toISOString()
      const bench = 60 + 2.5 * w
      const squat = 100 + 2.5 * w
      // Week 3 squat: two sets only, with two build-up sets logged as normal.
      const squatSets: [number, number][] = [[5, 60], [5, 80], ...Array.from({ length: w === 3 ? 2 : 3 }, () => [5, squat] as [number, number])]
      out.push(
        workoutOf(`push${w}`, at(0), [['B1', 'Bench Press (Barbell)', [[8, 40], [5, 50], [8, bench], [8, bench], [8, bench]]], ['O1', 'Overhead Press', [[8, 40], [8, 40], [8, 40]]], ['D1', 'Dip', [[10, null], [10, null], [10, null]]]]),
        workoutOf(`pull${w}`, at(2), [['R1', 'Bent Over Row', [[10, 50], [10, 50], [10, 50]]]], 'Pull'),
        workoutOf(`legs${w}`, at(4), [['S1', 'Squat (Barbell)', squatSets]], 'Legs'),
      )
    }
    return out
  }
  const plan27 = () => plan(THREE.map((d) => (d.name === 'Push' ? { ...d, exercises: [{ ...BENCH, reps_min: 6, reps_max: 8 }, OHP, DIP] } : d)), { weeks: 12 })

  test('only the newest workout is asked about; the lighter weight is a fifth off the real target, in whole steps', async () => {
    now('2026-03-06T19:00:00')
    await putPlan(plan27())
    await putCatalogue()
    h.mock.hevyWorkouts = season()
    assert.equal(h.mock.hevyWorkouts.length, 27)
    await h.connect()
    await full()
    const p = await pain()
    assert.equal(p.check.workout.id, 'legs8')
    await check('legs8', { pain: true, joints: [{ joint: 'knee', score: 5, exercises: ['S1'], since: 'new' }] })
    const week = await progress('2026-03-09')
    const squat = week.days[2].exercises[0]
    assert.ok(squat.target.weight_kg > 100, `the squat moved up with training: ${squat.target.weight_kg}`)
    const advice = (await pain()).advice[0]
    assert.equal(advice.lighter.weight_kg, Math.floor((squat.target.weight_kg * 0.8) / 2.5 + 1e-9) * 2.5)
    assert.deepEqual([advice.due.date, advice.lighter.sets, advice.lighter.reps_min], ['2026-03-13', 3, 5])
    await choose(advice.episodeId, 'S1', 'lighter')
    const shown = (await progress('2026-03-09')).days[2].exercises[0]
    assert.deepEqual([shown.pain.prescription.weight_kg, shown.target.weight_kg], [advice.lighter.weight_kg, squat.target.weight_kg])
    // The build-up sets logged as normal did not change the other exercises' targets.
    assert.deepEqual((await progress('2026-03-09')).days[0].exercises.map((e: any) => e.pain), [null, null, null])
    const history = (await rows('pain_checks')).length
    assert.equal(history, 1, 'older workouts were never asked about')
  })
})

describe('plans that are not tidy', () => {
  test('without an equipment preference, a swap may use what the exercise needs or no equipment', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    await putCatalogue()
    h.mock.hevyWorkouts = [push()]
    await h.connect()
    await check('push', shoulder(5))
    const [advice] = (await pain()).advice
    assert.deepEqual(advice.swaps.map((x: any) => x.title), ['Push Up', 'Wide Bench Press (Barbell)'])
    assert.equal((await choose(advice.episodeId, 'B1', 'swap', { replacement_id: 'P1' })).status, 200)
    assert.equal(benchOn(await progress('2026-01-12')).pain.replacement.name, 'Push Up')
  })

  test('swaps follow the exercises to avoid; the same swap twice is one choice, another swap waits for an undo; a missing plan refuses', async () => {
    const id = await sore()
    await h.call('/api/workouts/preferences/avoidExercises', 'PUT', { value: 'cable, push up' })
    assert.deepEqual((await pain()).advice[0].swaps.map((x: any) => x.title), ['Chest Press (Machine)', 'Incline Dumbbell Press', 'Wide Bench Press (Barbell)'])
    const first = await choose(id, 'B1', 'swap', { replacement_id: 'I1' })
    assert.equal(body(await choose(id, 'B1', 'swap', { replacement_id: 'I1' })).id, body(first).id)
    const other = await choose(id, 'B1', 'swap', { replacement_id: 'M1' })
    assert.deepEqual([other.status, body(other).error], [400, 'You already chose for this exercise. Undo that first to choose again'])
    await post(`/choices/${body(first).id}/undo`)
    assert.equal((await choose(id, 'B1', 'swap', { replacement_id: 'M1' })).status, 200)
    await h.db.query('delete from pain_choices')
    await h.db.query('delete from workout_plans')
    const gone = await choose(id, 'B1', 'keep')
    assert.deepEqual([gone.status, body(gone).error], [400, 'There is no plan, so there is nothing to change'])
    const p = await pain()
    assert.deepEqual([p.hasPlan, p.advice, p.check], [false, [], null])
  })

  test('an exercise the plan names without a Hevy id: matched by name, timed work shortened on the 5 s grid', async () => {
    const PLANK = { name: 'Plank', sets: 2, duration_s: 90 }
    now('2026-01-05T18:00:00')
    await putPlan(plan([{ name: 'Core', weekday: 'mon', exercises: [PLANK] }]))
    h.mock.hevyWorkouts = [hevyWorkout('core', '2026-01-05T09:00:00Z', 'Core', [{ ...doneExercise('', 'Plank', [[null, null]]), exercise_template_id: null, sets: [{ index: 0, type: 'normal', weight_kg: null, reps: null, distance_meters: null, duration_seconds: 90, rpe: null, custom_metric: null }, { index: 1, type: 'normal', weight_kg: null, reps: null, distance_meters: null, duration_seconds: 90, rpe: null, custom_metric: null }] }])]
    await h.connect()
    assert.equal((await check('core', { pain: true, joints: [{ joint: 'lower_back', score: 5, exercises: ['plank'], since: 'new' }] })).status, 200)
    const advice = (await pain()).advice[0]
    assert.deepEqual([advice.exercise, advice.lighter, advice.swaps], [{ key: 'plank', name: 'Plank' }, { sets: 2, duration_s: 80 }, []])
    const swap = await choose(advice.episodeId, 'plank', 'swap', { replacement_id: 'P1' })
    assert.deepEqual([swap.status, body(swap).error], [400, 'Pick one of the suggested exercises to swap in'])
    assert.equal((await choose(advice.episodeId, 'plank', 'lighter')).status, 200)
    assert.deepEqual(benchOn(await progress('2026-01-12')).pain.prescription, { sets: 2, duration_s: 80 })
    now('2026-01-12T18:00:00')
    await add(hevyWorkout('core2', '2026-01-12T09:00:00Z', 'Core', [{ ...doneExercise('', 'Plank', [[null, null]]), exercise_template_id: null }]))
    assert.equal(benchOn(await progress('2026-01-19')).pain.kind, 'comeback')
  })

  test('a day that can be done any day of the week is asked when it is the next workout', async () => {
    const anyDay = plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }, { name: 'Extra push', exercises: [BENCH] }])
    await sore(5, ['B1'], anyDay, lift('push', '2026-01-05T09:00:00Z', [BENCH_SETS(60)]))
    const advice = (await pain()).advice[0]
    assert.deepEqual([advice.due.name, advice.due.date], ['Extra push', null])
    now('2026-01-06T10:00:00')
    assert.deepEqual((await pain()).asks.map((a: any) => [a.due.name, a.due.date]), [['Extra push', null]])
  })

  test('with no exercise named, the next workout is the chance to ask', async () => {
    await sore(5, [])
    now('2026-01-06T10:00:00')
    const p = await pain()
    assert.deepEqual([p.advice, p.asks.map((a: any) => [a.exercises, a.due.name])], [[], [[[], 'Pull']]])
    // Every workout day that goes by unanswered is a question that was not answered.
    now('2026-01-10T10:00:00')
    assert.deepEqual([(await pain()).asks, (await pain()).joints[0].label], [[], 'unknown'])
  })

  test('a pain open for many weeks is unknown without anyone asking', async () => {
    await sore(5, ['B1'], plan(THREE, { weeks: 40 }))
    now('2026-06-01T10:00:00')
    const p = await pain()
    assert.deepEqual([p.joints[0].label, p.asks], ['unknown', []])
  })
})

describe('the store, directly', () => {
  test('a report added to a pain that has ended or never existed is refused by the store itself', async () => {
    const id = await sore()
    await post(`/episodes/${id}/gone`)
    const { reportAgain } = await import('../src/workouts/pain-store.js')
    assert.deepEqual([await reportAgain(h.db, id, 3, [], new Date()), await reportAgain(h.db, 999, 3, [], new Date())], ['closed', 'missing'])
  })

  test('two requests for the same joint at once end up in one episode', async () => {
    now('2026-01-05T18:00:00')
    await putPlan(plan())
    h.mock.hevyWorkouts = [push(), push('b', '2026-01-05T10:00:00Z')]
    await h.connect()
    const [a, b] = await Promise.all([check('push', shoulder(5)), check('b', shoulder(4))])
    assert.deepEqual([a.status, b.status, (await rows('pain_episodes')).length, (await rows('pain_reports')).length], [200, 200, 1, 2])
  })
})
