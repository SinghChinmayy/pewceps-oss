import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { today } from '../src/views.js'
import { refreshCatalogue } from '../src/workouts/exercises.js'
import { at, day, doneExercise, harness, HEVY_KEY, hevyWorkout, mcpConnect, mcpSignIn, template } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const LIST = () => [
  template('B1', 'Bench Press (Barbell)'),
  template('B2', 'Bench Press (Dumbbell)', { equipment: 'dumbbell' }),
  template('B3', 'Incline Bench Press (Barbell)', { primary_muscle_group: 'chest', secondary_muscle_groups: ['shoulders', 'triceps'] }),
  template('S1', 'Squat (Barbell)', { primary_muscle_group: 'quadriceps', secondary_muscle_groups: ['glutes', 'hamstrings'] }),
  template('R1', 'Bent Over Row (Barbell)', { primary_muscle_group: 'upper_back', secondary_muscle_groups: ['lats', 'biceps'] }),
  template('L1', 'Lat Pulldown (Cable)', { primary_muscle_group: 'lats', equipment: 'machine', secondary_muscle_groups: [] }),
  template('P1', 'Pull Up', { primary_muscle_group: 'lats', equipment: 'none', type: 'reps_only' }),
  template('C1', 'My Special Lift', { is_custom: true, type: null, equipment: null, primary_muscle_group: null, secondary_muscle_groups: undefined }),
]
const rows = async () => (await h.db.query('select * from exercises order by id')).rows
const state = async () => (await h.db.query(`select * from sync_state where provider = 'hevy' and type = 'exercises'`)).rows[0]
const asked = () => h.mock.log.filter((u) => u.startsWith('/v1/exercise_templates'))
const ago = (interval: string) => h.db.query(`update sync_state set last_success = now() - $1::interval, last_attempt = now() - $1::interval where provider = 'hevy' and type = 'exercises'`, [interval])

/** Collects what the server logs as errors. */
function logged() {
  const lines: string[] = []
  const original = console.error
  console.error = (...args: unknown[]) => void lines.push(args.join(' '))
  return { lines, stop: () => void (console.error = original) }
}

describe('the exercise list from Hevy', () => {
  test('is read after the first workout sync, 100 to a page, and stored with its muscles and equipment', async () => {
    h.mock.exercises = LIST()
    await h.connect()
    assert.deepEqual(asked(), ['/v1/exercise_templates?page=1&pageSize=100', '/v1/exercise_templates?page=2&pageSize=100', '/v1/exercise_templates?page=3&pageSize=100', '/v1/exercise_templates?page=4&pageSize=100'])
    const all = await rows()
    assert.equal(all.length, 8)
    assert.deepEqual(all.find((r) => r.id === 'S1'), {
      id: 'S1', title: 'Squat (Barbell)', type: 'weight_reps', primary_muscle: 'quadriceps', secondary_muscles: ['glutes', 'hamstrings'], equipment: 'barbell', is_custom: false,
    })
    assert.deepEqual(all.find((r) => r.id === 'C1'), { id: 'C1', title: 'My Special Lift', type: null, primary_muscle: null, secondary_muscles: [], equipment: null, is_custom: true })
    assert.ok((await state()).last_success, 'the refresh is recorded')
    // Other lists still go 10 at a time.
    assert.ok(h.mock.log.some((u) => u.startsWith('/v1/workouts?') && u.endsWith('pageSize=10')))
  })

  test('is not read again by an ordinary sync while it is fresh and every id in the history is known', async () => {
    h.mock.exercises = LIST()
    h.mock.hevyWorkouts = [hevyWorkout('w', at(1), 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]])])]
    await h.connect()
    h.mock.log.length = 0
    await h.syncer.run()
    assert.deepEqual(asked(), [])
  })

  test('is read again when a stored workout uses an id it lacks, at most once an hour', async () => {
    h.mock.exercises = LIST()
    h.mock.hevyWorkouts = [hevyWorkout('w', at(1), 'Push')] // uses the exercise id "X"
    await h.connect()
    assert.equal(asked().length, 4)
    h.mock.log.length = 0
    await h.syncer.run()
    assert.deepEqual(asked(), [], 'it was tried a moment ago')

    await ago('2 hours')
    // Fresh (under a day): so this read is only for the unknown id.
    await h.db.query(`update sync_state set last_success = now() where provider = 'hevy' and type = 'exercises'`)
    h.mock.exercises = [...LIST(), template('X', 'Cable Fly')]
    await h.syncer.run()
    assert.equal(asked().length, 5)
    assert.equal((await rows()).find((r) => r.id === 'X')?.title, 'Cable Fly')
    h.mock.log.length = 0
    await ago('2 hours')
    await h.db.query(`update sync_state set last_success = now() where provider = 'hevy' and type = 'exercises'`)
    await h.syncer.run()
    assert.deepEqual(asked(), [], 'every id is known now')
  })

  test('is read again after a day, but not within an hour of the last try', async () => {
    h.mock.exercises = LIST()
    h.mock.hevyWorkouts = [hevyWorkout('w', at(1), 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]])])]
    await h.connect()
    h.mock.log.length = 0
    await h.db.query(`update sync_state set last_success = now() - interval '25 hours' where provider = 'hevy' and type = 'exercises'`)
    await h.syncer.run()
    assert.deepEqual(asked(), [], 'the last try was minutes ago')
    await ago('25 hours')
    await h.syncer.run()
    assert.equal(asked().length, 4)
    assert.ok(Date.now() - (await state()).last_success.getTime() < 60_000)
    h.mock.log.length = 0
    await ago('23 hours')
    await h.syncer.run()
    assert.deepEqual(asked(), [], 'under a day old')
  })

  test('is read again on a full re-read of workouts, even right after the last try', async () => {
    h.mock.exercises = LIST()
    h.mock.hevyWorkouts = [hevyWorkout('w', at(1), 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]])])]
    await h.connect()
    h.mock.log.length = 0
    h.mock.exercises = LIST().map((e) => (e.id === 'B1' ? { ...e, title: 'Bench Press (Barbell) v2', secondary_muscle_groups: ['triceps', 'shoulders'] } : e))
    await h.syncer.run(true)
    assert.equal(asked().length, 4)
    const b1 = (await rows()).find((r) => r.id === 'B1')!
    assert.deepEqual([b1.title, b1.secondary_muscles], ['Bench Press (Barbell) v2', ['triceps', 'shoulders']], 'updated in place')
  })

  test('never deletes: an exercise Hevy stops listing stays, because plans refer to it', async () => {
    h.mock.exercises = LIST()
    await h.connect()
    h.mock.exercises = LIST().slice(0, 2)
    await h.syncer.run(true)
    assert.equal((await rows()).length, 8)
  })

  test('a failing Hevy list does not fail or undo the workout sync, and the log never holds the key', async () => {
    h.mock.hevyWorkouts = [hevyWorkout('w', at(1), 'Push')]
    h.mock.exercises = LIST()
    h.mock.fail = { match: /exercise_templates/, fromPage: 2, status: 500 }
    const log = logged()
    try {
      await h.connect()
    } finally {
      log.stop()
    }
    assert.deepEqual(await rows(), [], 'a partial list is not stored')
    const hevy = (await h.db.query(`select last_success, last_error from sync_state where provider = 'hevy' and type = 'workouts'`)).rows[0]
    assert.ok(hevy.last_success && hevy.last_error === null, 'the workout sync succeeded')
    assert.equal((await h.db.query(`select count(*)::int as n from workouts where ext_id = 'w'`)).rows[0].n, 1)
    const mine = log.lines.filter((l) => l.includes('exercises'))
    assert.equal(mine.length, 1)
    assert.match(mine[0], /^sync hevy\/exercises failed: Hevy answered HTTP 500 for \/v1\/exercise_templates/)
    assert.ok(log.lines.every((l) => !l.includes(HEVY_KEY)))
    assert.equal((await state()).last_success, null, 'a failure is not a success, so it is tried again after an hour')
    assert.ok((await state()).last_attempt)

    // An hour later, with Hevy back, the next sync fills it in.
    h.mock.fail = null
    await ago('2 hours')
    await h.syncer.run()
    assert.equal((await rows()).length, 8)
  })

  test('an unreadable list is refused whole and logged', async () => {
    h.mock.exercises = [template('A', 'Fine'), { title: 'No id' }]
    const log = logged()
    try {
      await h.connect()
    } finally {
      log.stop()
    }
    assert.deepEqual(await rows(), [])
    assert.ok(log.lines.some((l) => l.includes('Unexpected Hevy exercise: no id or title')))
    h.mock.exercises = [template('A', 'Fine'), template('', 'Empty id')]
    const again = logged()
    try {
      await h.syncer.run(true)
    } finally {
      again.stop()
    }
    assert.deepEqual(await rows(), [])
    h.mock.exercises = [template('A', 'Fine'), { id: 'B', title: 7 }]
    const third = logged()
    try {
      await h.syncer.run(true)
    } finally {
      third.stop()
    }
    assert.deepEqual(await rows(), [])
  })

  test('Hevy having no list at all (404) is not an error and stores nothing', async () => {
    h.mock.exercises = LIST()
    h.mock.fail = { match: /exercise_templates/, fromPage: 1, status: 404 }
    const log = logged()
    try {
      await h.connect()
    } finally {
      log.stop()
    }
    assert.deepEqual(await rows(), [])
    assert.deepEqual(log.lines.filter((l) => l.includes('exercises')), [])
  })

  test('an answer that arrives after the connection changed is dropped without a trace', async () => {
    h.mock.exercises = LIST()
    h.mock.onRequest = (path) => {
      if (path === '/v1/exercise_templates') void h.syncer.connectionChanged('hevy', false)
    }
    const log = logged()
    try {
      await h.connect()
    } finally {
      log.stop()
    }
    assert.deepEqual(await rows(), [])
    assert.deepEqual(log.lines.filter((l) => l.includes('exercises')), [])
    // Called directly, the stale check decides before anything is written.
    h.mock.onRequest = null
    await assert.rejects(refreshCatalogue(h.db, HEVY_KEY, true, () => { throw new Error('stale') }), /stale/)
    assert.deepEqual(await rows(), [])
    await refreshCatalogue(h.db, HEVY_KEY, true, () => {})
    assert.equal((await rows()).length, 8)
  })

  test('without Hevy there is nothing to read, and a new Hevy account starts again', async () => {
    assert.deepEqual(await rows(), [])
    h.mock.exercises = LIST()
    await h.connect()
    await h.syncer.connectionChanged('hevy', true)
    assert.equal((await state()).last_success, null)
  })
})

describe('naming exercises in a plan', () => {
  const lift = (name: string, extra: object = {}) => ({ name, sets: 3, reps_min: 6, reps_max: 8, ...extra })
  const plan = (...days: object[][]) => ({
    title: 'Plan',
    plan_type: 'steady',
    weeks: 8,
    days: days.map((exercises, i) => ({ name: `Day ${i + 1}`, exercises })),
  })
  const save = (call: any, p: object, basedOn: number | null = null) => call('save_workout_plan', { based_on_version: basedOn, reason: 'Test', plan: p })
  const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
  const stored = async (call: any) => (await call('get_workout_plan')).plan

  test('resolved by id, else by exact title ignoring case, and saved with Hevy\'s id and title', async () => {
    h.mock.exercises = LIST()
    await h.connect()
    const { client, call } = await assistant()
    await save(call, plan([lift('anything at all', { exercise_id: 'S1' }), lift('bench press (barbell)'), lift('Pull Up', { exercise_id: 'nope' }), lift('PULL UP')]))
    const saved = await stored(call)
    assert.deepEqual(saved.days[0].exercises.map((e: any) => [e.name, e.exercise_id]), [['Squat (Barbell)', 'S1'], ['Bench Press (Barbell)', 'B1'], ['Pull Up', 'P1'], ['Pull Up', 'P1']])
    assert.deepEqual(saved.days[0].exercises[0], { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 6, reps_max: 8 }, 'everything else is kept')
    await client.close()
  })

  test('an unknown exercise is refused with similar titles and find_exercises; all unknowns are named at once', async () => {
    h.mock.exercises = LIST()
    await h.connect()
    const { client, call } = await assistant()
    let message = ''
    await call('save_workout_plan', { based_on_version: null, reason: 'x', plan: plan([lift('Bench Press'), lift('Squat (Barbell)')], [lift('Squat'), lift('Xyzzy'), lift('Bench Press'), lift('bench press (smith)')]) }).catch((e: Error) => (message = e.message))
    assert.match(message, /^Not in the person's exercise list: /)
    assert.match(message, /"Bench Press" \(similar: "Bench Press \(Barbell\)", "Bench Press \(Dumbbell\)", "Incline Bench Press \(Barbell\)"\)/)
    assert.match(message, /"Squat" \(similar: "Squat \(Barbell\)"\)/)
    assert.match(message, /"Xyzzy"(;|\.)/, 'nothing similar')
    assert.match(message, /"bench press \(smith\)" \(similar: "Bench Press \(Barbell\)", "Bench Press \(Dumbbell\)", "Incline Bench Press \(Barbell\)"\)/, 'at most three')
    assert.equal(message.match(/"Bench Press" \(/g)!.length, 1, 'named once although used twice')
    assert.match(message, /find_exercises/)
    assert.equal((await call('get_workout_plan')).version, null, 'nothing was saved')
    await client.close()
  })

  test('with no exercise list (Hevy not connected) the plan is kept as written, without ids', async () => {
    const { client, call } = await assistant()
    await save(call, plan([lift('Bench Press', { exercise_id: 'B1' }), lift('Anything')]))
    assert.deepEqual((await stored(call)).days[0].exercises.map((e: any) => Object.keys(e).sort()), [['name', 'reps_max', 'reps_min', 'sets'], ['name', 'reps_max', 'reps_min', 'sets']])
    await client.close()
  })

  test('a version made by going back keeps its ids', async () => {
    h.mock.exercises = LIST()
    await h.connect()
    const { client, call } = await assistant()
    await save(call, plan([lift('Pull Up')]))
    await save(call, plan([lift('Squat (Barbell)')]), 1)
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 1 })).status, 200)
    assert.deepEqual((await stored(call)).days[0].exercises[0].exercise_id, 'P1')
    await client.close()
  })

  test('the plan type is required and must be one of the five', async () => {
    const { client, call } = await assistant()
    const { plan_type: _, ...without } = plan([lift('Pull Up')])
    await assert.rejects(save(call, without), /Invalid arguments/)
    await assert.rejects(save(call, { ...plan([lift('Pull Up')]), plan_type: 'p90x' }), /Invalid arguments/)
    for (const [i, id] of ['beginner', 'steady', 'build_up', 'heavy_light', 'blocks'].entries()) await save(call, { ...plan([lift('Pull Up')]), plan_type: id }, i || null)
    assert.equal((await stored(call)).plan_type, 'blocks')
    await client.close()
  })

  test('the start date is a real date, and today in the person\'s time zone when left out', async () => {
    const { client, call } = await assistant()
    await save(call, { ...plan([lift('Pull Up')]), starts_on: '2027-02-01' })
    assert.equal((await stored(call)).starts_on, '2027-02-01')
    for (const bad of ['2027-02-30', '2027-2-1', 'tomorrow', '2027-13-01', '']) {
      await assert.rejects(save(call, { ...plan([lift('Pull Up')]), starts_on: bad }, 1), /Invalid arguments/, bad)
    }
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Pacific/Kiritimati' }) // UTC+14: a day ahead for ten hours a day
    await save(call, plan([lift('Pull Up')]), 1)
    assert.equal((await stored(call)).starts_on, today('Pacific/Kiritimati'))
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Pacific/Pago_Pago' })
    await save(call, plan([lift('Pull Up')]), 2)
    assert.equal((await stored(call)).starts_on, today('Pacific/Pago_Pago'))
    assert.deepEqual((await h.get('/api/workouts/plan')).versions.map((v: any) => v.plan.starts_on).slice(0, 1), [today('Pacific/Pago_Pago')])
    await client.close()
  })

  test('mismatches also name a plan type or length that differs from the preferences', async () => {
    const put = (key: string, value: unknown) => h.call(`/api/workouts/preferences/${key}`, 'PUT', { value })
    const { client, call } = await assistant()
    // Nothing to compare with yet.
    assert.deepEqual((await save(call, { ...plan([lift('Pull Up')]), weeks: 6 })).mismatches, [])
    await put('goal', 'strength')
    await put('experience', 'advanced')
    await put('blockWeeks', '12')
    const r = await save(call, plan([lift('Pull Up')]), 1)
    assert.deepEqual(r.mismatches, ['The plan is Steady; the preferences give Heavy and light days.', 'The plan runs 8 weeks; the preference is 12.'])
    assert.deepEqual((await h.get('/api/workouts/plan')).mismatches, r.mismatches)
    const fine = await save(call, { ...plan([lift('Pull Up')]), plan_type: 'heavy_light', weeks: 12 }, 2)
    assert.deepEqual(fine.mismatches, [])
    await put('planType', 'blocks')
    assert.deepEqual((await h.get('/api/workouts/plan')).mismatches, ['The plan is Heavy and light days; the preferences give Strength blocks.'])
    await client.close()
  })

  test('the plan API names the types for the web app, without the writing guides', async () => {
    const { planTypes } = await h.get('/api/workouts/plan')
    assert.deepEqual(Object.keys(planTypes), ['beginner', 'steady', 'build_up', 'heavy_light', 'blocks'])
    assert.deepEqual(Object.keys(planTypes.steady), ['label', 'description'])
  })
})

describe('find_exercises', () => {
  const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
  const titles = (r: any) => r.exercises.map((e: any) => e.title)

  async function setup() {
    h.mock.exercises = LIST()
    h.mock.hevyWorkouts = [
      hevyWorkout('a', at(5, '10:00:00'), 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]]), doneExercise('S1', 'Squat (Barbell)', [[5, 100]])]),
      hevyWorkout('b', at(2, '23:30:00'), 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]]), doneExercise('B1', 'Bench Press (Barbell)', [[8, 60]]), doneExercise('P1', 'Pull Up', [[8, null]])]),
      hevyWorkout('c', at(3), 'Other', [doneExercise('P1', 'Pull Up', [[8, null]]), doneExercise('GONE', 'Deleted in Hevy', [[8, null]])]),
    ]
    await h.connect()
    return assistant()
  }

  test('matches words in any order, ignoring case', async () => {
    const { client, call } = await setup()
    assert.deepEqual(titles(await call('find_exercises', { query: 'barbell BENCH' })), ['Bench Press (Barbell)', 'Incline Bench Press (Barbell)'])
    assert.deepEqual(titles(await call('find_exercises', { query: 'press bench' })), ['Bench Press (Barbell)', 'Bench Press (Dumbbell)', 'Incline Bench Press (Barbell)'])
    assert.deepEqual(titles(await call('find_exercises', { query: 'bench ' })), ['Bench Press (Barbell)', 'Bench Press (Dumbbell)', 'Incline Bench Press (Barbell)'])
    assert.deepEqual(titles(await call('find_exercises', { query: 'nothing like this' })), [])
    assert.equal((await call('find_exercises', { query: '()' })).total_matches, 8, 'a query with no words matches everything')
    await client.close()
  })

  test('filters by muscle (primary or secondary) and by equipment', async () => {
    const { client, call } = await setup()
    assert.deepEqual(titles(await call('find_exercises', { muscle: 'lats' })), ['Pull Up', 'Bent Over Row (Barbell)', 'Lat Pulldown (Cable)'])
    assert.deepEqual(titles(await call('find_exercises', { muscle: 'Upper Back' })), ['Bent Over Row (Barbell)'])
    assert.deepEqual(titles(await call('find_exercises', { muscle: 'glutes' })), ['Squat (Barbell)'])
    assert.deepEqual(titles(await call('find_exercises', { equipment: 'Machine' })), ['Lat Pulldown (Cable)'])
    assert.deepEqual(titles(await call('find_exercises', { equipment: 'barbell', muscle: 'chest', query: 'incline' })), ['Incline Bench Press (Barbell)'])
    assert.deepEqual(titles(await call('find_exercises', { equipment: 'kettlebell' })), [])
    await client.close()
  })

  test('the exercises the person already does come first, most often done first, then by title', async () => {
    const { client, call } = await setup()
    const all = await call('find_exercises', {})
    assert.deepEqual(titles(all), ['Bench Press (Barbell)', 'Pull Up', 'Squat (Barbell)', 'Bench Press (Dumbbell)', 'Bent Over Row (Barbell)', 'Incline Bench Press (Barbell)', 'Lat Pulldown (Cable)', 'My Special Lift'])
    assert.deepEqual(all.exercises.map((e: any) => e.times_done), [2, 2, 1, 0, 0, 0, 0, 0], 'workouts, not sets or repeats inside one')
    assert.deepEqual(all.exercises.slice(0, 3).map((e: any) => e.last_done), [day(2), day(2), day(5)])
    assert.deepEqual(all.exercises[3].last_done, null)
    assert.deepEqual(all.exercises[0], {
      id: 'B1', title: 'Bench Press (Barbell)', primary_muscle: 'chest', secondary_muscles: ['triceps'], equipment: 'barbell', type: 'weight_reps', is_custom: false, times_done: 2, last_done: day(2),
    })
    assert.deepEqual([all.exercises[7].is_custom, all.exercises[7].primary_muscle, all.exercises[7].equipment, all.exercises[7].type], [true, null, null, null])
    await client.close()
  })

  test('last_done is a local day', async () => {
    const { client, call } = await setup()
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Asia/Kolkata' }) // 23:30 UTC is 05:00 the next day
    assert.equal((await call('find_exercises', { query: 'bench barbell' })).exercises[0].last_done, day(1))
    await client.close()
  })

  test('limit cuts the list and total_matches says how many there were', async () => {
    const { client, call } = await setup()
    const r = await call('find_exercises', { limit: 2 })
    assert.deepEqual([r.exercises.length, r.total_matches, r.note], [2, 8, null])
    assert.equal((await call('find_exercises', {})).exercises.length, 8, 'the default is 20')
    await assert.rejects(call('find_exercises', { limit: 0 }), /Invalid arguments/)
    await assert.rejects(call('find_exercises', { limit: 101 }), /Invalid arguments/)
    await client.close()
  })

  test('with no list it says so', async () => {
    const { client, call } = await assistant()
    const r = await call('find_exercises', { query: 'bench' })
    assert.deepEqual([r.exercises, r.total_matches], [[], 0])
    assert.match(r.note, /exercise list is empty: Hevy is not connected/)
    await client.close()
  })
})
