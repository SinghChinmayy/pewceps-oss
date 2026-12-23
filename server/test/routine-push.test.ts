import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
import pg from 'pg'
import { openDb } from '../src/db.js'
import { HttpError } from '../src/http.js'
import * as hevy from '../src/hevy.js'
import { MIN_GAP_MS, pushIdle, pushRoutine, pushSoon, type Result } from '../src/workouts/routine-push.js'
import { doneExercise, harness, HEVY_KEY, hevyWorkout, mcpConnect, mcpSignIn, template } from './helpers.js'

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

/** The person's clock; only Date is faked, so every call moves it on explicitly. */
const clock = (stamp: string) => {
  mock.timers.reset()
  mock.timers.enable({ apis: ['Date'], now: Date.parse(`${stamp}Z`) })
}
/** Thursday in the week of Monday 2026-01-05: Monday and Wednesday are missed, Friday's Legs is next. */
const THURSDAY = '2026-01-08T10:00:00'
const later = (seconds: number) => clock(new Date(Date.now() + seconds * 1000).toISOString().slice(0, 19))

const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50, warmup_sets: 1, rest_s: 90, note: 'Pull to the belly' }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const LUNGE = { name: 'Lunge', exercise_id: 'L1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 20 }
const THREE = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] },
]
const plan = (days: object[] = THREE, extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days, ...extra })
const putPlan = (p: object = plan()) =>
  h.db.query('insert into workout_plans (version, plan, reason, created_at, written_at) values ($1, $2, $3, $4, $4)', [++versions, JSON.stringify(p), `Version ${versions}`, '2026-01-01T00:00:00Z'])
const TEMPLATES = [template('B1', 'Bench Press (Barbell)'), template('R1', 'Bent Over Row'), template('S1', 'Squat (Barbell)'), template('L1', 'Lunge')]

/** A person with a plan, their Hevy connected, and the clock on Thursday. The feature is still off. */
async function start(p: object = plan()) {
  clock(THURSDAY)
  h.mock.exercises = TEMPLATES
  // Monday's and Wednesday's workouts are done, so nothing is missed and fitted into Friday.
  h.mock.hevyWorkouts = [
    hevyWorkout('mon', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60], [6, 60]])]),
    hevyWorkout('wed', '2026-01-07T09:00:00Z', 'Pull', [doneExercise('R1', 'Bent Over Row', [[8, 50], [8, 50], [8, 50]])]),
  ]
  await putPlan(p)
  await h.connect()
}

const view = () => h.get('/api/workouts/hevy-routine')
const act = async (name: string) => {
  const r = await h.call(`/api/workouts/hevy-routine/${name}`, 'POST')
  return { status: r.status, body: JSON.parse(r.text) }
}
const on = async () => {
  const r = await act('enable')
  assert.equal(r.status, 200, JSON.stringify(r.body))
  return r.body
}
const ours = () => h.mock.routines.filter((r) => r.title === 'Pewceps: next workout')
const posts = () => h.mock.writes.filter((w) => w.method === 'POST')
const puts = () => h.mock.writes.filter((w) => w.method === 'PUT')
const row = async () => (await h.db.query('select * from hevy_routine')).rows[0]
/** A full sync: the mock's workouts change under the plain window sync, which reads only Hevy's change feed. */
const sync = async () => {
  await h.syncer.run(true)
  await pushIdle(h.db)
}
/** Saves another plan version and goes back to an older one, so the next workout's weights change. */
const changePlan = async (squatKg: number) => {
  await putPlan(plan([THREE[0], THREE[1], { ...THREE[2], exercises: [{ ...SQUAT, weight_kg: squatKg }, LUNGE] }]))
  assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: versions })).status, 200)
  versions++
  await pushIdle(h.db)
}
const OTHERS = () => [
  { id: 'other-1', title: 'My legs', folder_id: null, updated_at: '2025-12-01T00:00:00.000Z', created_at: '2025-12-01T00:00:00.000Z', notes: '', exercises: [] },
  { id: 'other-2', title: 'Pewceps: next workout (mine, old)', folder_id: 3, updated_at: '2025-12-02T00:00:00.000Z', created_at: '2025-12-02T00:00:00.000Z', notes: 'hi', exercises: [] },
]
/** A promise settled from outside, to hold Hevy's answer back while the test does something else. */
const gate = () => {
  let resolve!: () => void
  const promise = new Promise<void>((r) => (resolve = r))
  return { promise, resolve }
}
const FORBIDDEN = /pain|sore|injur|hurt|ache|knee|shoulder|elbow|wrist|back|hip|ankle|neck|joint/i

describe('off by default', () => {
  test('nothing is written to Hevy, and nothing is even asked of its routines, after syncs and after every change of plan or preferences', async () => {
    await start()
    h.mock.routines = OTHERS()
    const before = JSON.stringify(h.mock.routines)
    h.mock.log.length = 0
    await sync()
    await h.call('/api/sync', 'POST', {})
    await h.syncer.run()
    await putPlan(plan())
    await h.call('/api/workouts/plan/restore', 'POST', { version: 1 })
    assert.equal((await h.call('/api/workouts/preferences/sessionMinutes', 'PUT', { value: '60' })).status, 200)
    await pushIdle(h.db)
    assert.deepEqual(h.mock.writes, [])
    assert.equal(h.mock.log.some((l) => l.includes('/v1/routines')), false)
    assert.equal(JSON.stringify(h.mock.routines), before)
    const v = await view()
    assert.deepEqual([v.enabled, v.state, v.hasKey, v.hasRoutine, v.sentAt, v.error], [false, 'off', true, false, null, null])
    assert.equal(await pushRoutine(h.db), 'off')
    assert.equal(await pushRoutine(h.db, 'replace'), 'off')
  })

  test('the preview shows what would be sent, with the days\' exercises in order', async () => {
    await start()
    const v = await view()
    assert.deepEqual(v.preview, ['Squat (Barbell): 3 × 5 at 100 kg', 'Lunge: 3 × 8–12 at 20 kg'])
    assert.deepEqual([v.skipped, v.title], [[], 'Pewceps: next workout'])
  })

  test('without a Hevy key it cannot be turned on; without a plan neither', async () => {
    clock(THURSDAY)
    const r = await act('enable')
    assert.deepEqual([r.status, r.body.error], [409, 'Connect Hevy in Settings first.'])
    h.mock.exercises = TEMPLATES
    await h.connect()
    const none = await act('enable')
    assert.deepEqual([none.status, none.body.error], [409, 'There is no workout plan yet.'])
    assert.deepEqual([h.mock.writes, (await view()).preview], [[], []])
  })
})

describe('turning it on', () => {
  test('one routine is created in "My Routines", with the next workout, and nothing else in the account is touched', async () => {
    await start()
    h.mock.routines = OTHERS()
    const before = JSON.stringify(h.mock.routines)
    const v = await on()
    assert.deepEqual([v.enabled, v.state, v.error], [true, 'ok', null])
    assert.equal(posts().length, 1)
    assert.equal(h.mock.writes.length, 1, 'one write, nothing else')
    const made = ours()
    assert.equal(made.length, 1)
    assert.equal(made[0].folder_id, null)
    assert.equal(made[0].notes, 'Legs, Friday 9 January\nUpdated by Pewceps. Changes you make here are replaced.')
    assert.deepEqual(made[0].exercises.map((e: any) => [e.exercise_template_id, e.title, e.sets.length]), [['S1', 'Squat (Barbell)', 3], ['L1', 'Lunge', 3]])
    assert.equal(JSON.stringify(h.mock.routines.filter((r) => r.id.startsWith('other'))), before, 'every other routine is byte for byte as it was')
    const r = await row()
    assert.deepEqual([r.state, r.routine_id, r.sent.folder_id, r.sent_hash?.length, r.error], ['ok', made[0].id, null, 64, null])
    assert.equal(r.hevy_updated_at, made[0].updated_at)
    assert.ok(v.sentAt)
    assert.deepEqual([v.hasRoutine, v.preview.length], [true, 2])
  })

  test('turning it on again changes nothing; nothing is sent when nothing changed, on every sync', async () => {
    await start()
    await on()
    assert.equal((await act('enable')).status, 200)
    await sync()
    await sync()
    assert.equal(h.mock.writes.length, 1)
    assert.equal(await pushRoutine(h.db), 'unchanged')
  })

  test('ten pushes at once make exactly one routine', async () => {
    await start()
    await h.db.query('update hevy_routine set enabled = true')
    const results = await Promise.all(Array.from({ length: 10 }, () => pushRoutine(h.db)))
    assert.equal(posts().length, 1)
    assert.equal(ours().length, 1)
    assert.equal(results.filter((r) => r === 'sent').length, 1)
    assert.ok(results.every((r) => ['sent', 'busy', 'unchanged'].includes(r)), results.join())
  })

  test('another process holding the lock makes a push wait; a button says to try again', async () => {
    await start()
    await h.db.query('update hevy_routine set enabled = true')
    const other = new pg.Client({ connectionString: (h.db as any).options.connectionString })
    await other.connect()
    await other.query('select pg_advisory_lock(7203104)')
    try {
      assert.equal(await pushRoutine(h.db), 'busy')
      const r = await act('retry')
      assert.deepEqual([r.status, r.body.error], [409, 'Another update is running. Try again in a moment.'])
      assert.deepEqual(h.mock.writes, [])
    } finally {
      await other.end()
    }
    assert.equal(await pushRoutine(h.db), 'sent')
  })

  test('pushes triggered together share a run, and a failure inside one is logged, never thrown', async () => {
    await start()
    await h.db.query('update hevy_routine set enabled = true')
    for (let i = 0; i < 5; i++) pushSoon(h.db)
    await pushIdle(h.db)
    assert.equal(posts().length, 1)
    const errors: string[] = []
    const log = mock.method(console, 'error', (m: string) => void errors.push(m))
    const broken = { connect: () => Promise.reject(new Error('database is gone')) } as any
    pushSoon(broken)
    await pushIdle(broken)
    log.mock.restore()
    assert.deepEqual(errors, ['hevy routine: database is gone'])
  })

  test('without a key in the settings a push does nothing', async () => {
    await start()
    await h.db.query('update hevy_routine set enabled = true')
    await h.db.query(`delete from settings where key = 'hevy'`)
    assert.equal(await pushRoutine(h.db), 'no key')
    assert.deepEqual(h.mock.writes, [])
  })
})

describe('keeping it up to date', () => {
  test('a changed next workout is sent as an update of the same routine, after reading it; the folder the person chose is kept', async () => {
    await start()
    await on()
    const id = ours()[0].id
    // The person moved it to a folder in Hevy: Hevy changes its time, not its content.
    h.mock.routines[0].folder_id = 7
    h.mock.routines[0].updated_at = '2030-01-01T00:00:00.000Z'
    later(60)
    h.mock.log.length = 0
    await changePlan(110)
    assert.equal(puts().length, 1)
    assert.equal(h.mock.log.filter((l) => l === `/v1/routines/${id}`).length, 2, 'one read, then the write')
    assert.deepEqual([puts()[0].path, puts()[0].body.routine.folder_id], [`/v1/routines/${id}`, 7])
    assert.equal(ours().length, 1)
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)
    assert.equal(ours()[0].folder_id, 7)
    assert.equal(posts().length, 1)
    assert.equal((await row()).state, 'ok')
  })

  test('Hevy\'s noise (float weights, reps and rep_range both set, a list of one) is not mistaken for an edit', async () => {
    await start()
    h.mock.quirks = true
    h.mock.routineAsList = true
    await on()
    h.mock.routines[0].updated_at = '2030-01-01T00:00:00.000Z'
    later(60)
    await changePlan(105)
    assert.deepEqual([puts().length, (await row()).state], [1, 'ok'])
  })

  test('two changes within 30 seconds: the second waits and the next run catches up', async () => {
    await start()
    await on()
    later(5)
    await changePlan(110)
    assert.deepEqual([puts().length, await pushRoutine(h.db)], [0, 'waiting'])
    later(MIN_GAP_MS / 1000)
    assert.equal(await pushRoutine(h.db), 'sent')
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)
    assert.equal(await pushRoutine(h.db), 'unchanged')
  })

  test('a workout done moves "next" on: the sync after it sends the following day', async () => {
    await start()
    await on()
    assert.match(ours()[0].notes, /^Legs, Friday 9 January/)
    clock('2026-01-09T20:00:00')
    h.mock.hevyWorkouts = [hevyWorkout('legs', '2026-01-09T18:00:00Z', 'Legs', [doneExercise('S1', 'Squat (Barbell)', [[5, 100], [5, 100], [5, 100]]), doneExercise('L1', 'Lunge', [[8, 20], [8, 20], [8, 20]])])]
    await sync()
    assert.equal(puts().length, 1)
    assert.match(ours()[0].notes, /^Push, Monday 12 January/)
    assert.deepEqual(ours()[0].exercises.map((e: any) => e.exercise_template_id), ['B1'])
  })

  test('the next workout is the person\'s local day, not UTC\'s', async () => {
    await start()
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Pacific/Auckland' })
    // Friday 20:00 UTC is already Saturday 09:00 in Auckland: Legs is over and Monday's Push is next.
    clock('2026-01-09T20:00:00')
    await on()
    assert.match(ours()[0].notes, /^Push, Monday 12 January/)
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'UTC' })
    later(60)
    await sync()
    assert.match(ours()[0].notes, /^Legs, Friday 9 January/)
  })

  test('when the plan ends, or no day can be sent, the routine is left as it is', async () => {
    await start(plan(THREE, { weeks: 1 }))
    await on()
    const sent = JSON.stringify(ours())
    clock('2026-01-12T10:00:00')
    assert.deepEqual([await pushRoutine(h.db), (await view()).preview], ['nothing', []])
    await putPlan(plan([{ name: 'Odd', weekday: 'fri', exercises: [{ name: 'Sled push', sets: 3, reps_min: 5, reps_max: 5 }] }]))
    clock('2026-01-08T10:00:00')
    later(120)
    const v = await view()
    assert.deepEqual([v.skipped, v.preview], [['Sled push'], []])
    assert.equal(await pushRoutine(h.db), 'nothing')
    assert.equal(h.mock.writes.length, 1)
    assert.equal(JSON.stringify(ours()), sent)
  })

  test('exercises with no Hevy id are left out and named to the person', async () => {
    await start(plan([{ name: 'Legs', weekday: 'fri', exercises: [SQUAT, { name: 'Sled push', sets: 3, reps_min: 5, reps_max: 5 }] }]))
    const v = await on()
    assert.deepEqual([v.skipped, ours()[0].exercises.map((e: any) => e.exercise_template_id)], [['Sled push'], ['S1']])
  })
})

describe('when the person changes the routine in Hevy', () => {
  /** The person edited the squat weight in Hevy. */
  const edit = () => {
    h.mock.routines[0].exercises[0].sets[0].weight_kg = 120
    h.mock.routines[0].updated_at = '2030-01-01T00:00:00.000Z'
  }

  test('it is not overwritten: the state says edited, the message is plain, later runs leave it alone', async () => {
    await start()
    await on()
    edit()
    later(60)
    await changePlan(110)
    const v = await view()
    assert.deepEqual([v.state, puts().length], ['edited', 0])
    assert.equal(v.error, 'You changed this routine in Hevy. Pewceps will not overwrite your changes unless you say so.')
    later(60)
    await sync()
    assert.equal(puts().length, 0)
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 120)
  })

  test('"Replace it" sends once, then the routine is Pewceps\' again; pressing it again does not fit', async () => {
    await start()
    await on()
    edit()
    later(60)
    await changePlan(110)
    const r = await act('replace')
    assert.deepEqual([r.status, r.body.state], [200, 'ok'])
    assert.equal(puts().length, 1)
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)
    const again = await act('replace')
    assert.deepEqual([again.status, again.body.error], [409, 'The routine has not been changed in Hevy, so there is nothing to replace.'])
    assert.equal(puts().length, 1)
  })

  test('a time that differs with the same content, even after Hevy\'s own changes, is not an edit', async () => {
    await start()
    await on()
    h.mock.routines[0].updated_at = '2030-01-01T00:00:00.000Z'
    later(60)
    await changePlan(110)
    assert.deepEqual([puts().length, (await row()).state], [1, 'ok'])
  })

  test('deleted in Hevy: it is not made again by itself; "Create it again" makes one new routine', async () => {
    await start()
    await on()
    h.mock.routines = []
    later(60)
    await changePlan(110)
    const v = await view()
    assert.deepEqual([v.state, v.hasRoutine, posts().length], ['deleted', false, 1])
    assert.equal(v.error, 'You deleted this routine in Hevy. Pewceps will not create it again unless you say so.')
    later(60)
    await sync()
    assert.equal(posts().length, 1)
    const r = await act('recreate')
    assert.deepEqual([r.status, r.body.state, posts().length, ours().length], [200, 'ok', 2, 1])
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)
    assert.equal((await act('recreate')).status, 409)
  })

  test('a 404 on the update itself, after a clean read, also means deleted', async () => {
    await start()
    await on()
    later(60)
    h.mock.faults.push({ method: 'PUT', status: 404, body: { error: 'gone' } })
    await changePlan(110)
    assert.equal((await view()).state, 'deleted')
  })
})

describe('a create that may or may not have happened', () => {
  const unclear = async () => {
    await start()
    h.mock.routines = OTHERS()
  }

  test('Hevy made it but the answer was lost: the next run finds it and takes it; no second routine, no second POST', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', drop: 'after' })
    const v = await on()
    assert.deepEqual([v.state, v.error, v.hasRoutine, posts().length, ours().length], ['unclear', 'We could not tell whether Hevy created it.', false, 1, 1])
    // Sync after sync does not create anything either; it looks, and finds.
    later(60)
    await sync()
    const after = await view()
    assert.deepEqual([after.state, posts().length, ours().length, after.hasRoutine], ['ok', 1, 1, true])
    assert.equal((await row()).routine_id, ours()[0].id)
    assert.equal(h.mock.writes.length, 1)
  })

  test('the same, after a restart: a new process with a new connection finds it', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', drop: 'after' })
    await on()
    const fresh = await openDb((h.db as any).options.connectionString)
    try {
      assert.equal(await pushRoutine(fresh), 'adopted')
      assert.equal(await pushRoutine(fresh), 'unchanged')
    } finally {
      await fresh.end()
    }
    assert.deepEqual([posts().length, ours().length], [1, 1])
  })

  test('the note is written down before anything is sent: a crash at that moment leaves "unclear", never a second create', async () => {
    await unclear()
    await h.db.query('update hevy_routine set enabled = true')
    const hold = gate()
    h.mock.faults.push({ method: 'POST', hold: hold.promise, drop: 'before' })
    const running = pushRoutine(h.db)
    for (let i = 0; i < 200 && posts().length === 0; i++) await new Promise((r) => setTimeout(r, 10))
    const mid = await row()
    assert.deepEqual([mid.state, mid.routine_id, mid.sent.title, mid.sent_hash.length], ['unclear', null, 'Pewceps: next workout', 64])
    assert.ok(mid.attempt_at)
    hold.resolve()
    assert.equal(await running, 'unclear')
    assert.equal(ours().length, 0)
  })

  test('Hevy did not make it: the run that looks finds nothing and asks; "Check again" still asks; "Create it" makes it', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', drop: 'before' })
    assert.equal((await on()).state, 'unclear')
    later(60)
    const again = await act('retry')
    assert.deepEqual([again.status, again.body.state, ours().length, posts().length], [200, 'unclear', 0, 1])
    const made = await act('recreate')
    assert.deepEqual([made.status, made.body.state, ours().length, posts().length], [200, 'ok', 1, 2])
  })

  test('a routine that was there before is never taken, even with our title and our content', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', drop: 'before' })
    await on()
    const sent = (await row()).sent
    // Same title, same content as what we tried to send, but made before the attempt started.
    const old = { ...JSON.parse(JSON.stringify(sent)), id: 'old', created_at: '2020-01-01T00:00:00.000Z', updated_at: '2020-01-01T00:00:00.000Z' }
    h.mock.routines.push(old)
    later(60)
    assert.equal(await pushRoutine(h.db), 'unclear')
    assert.equal((await row()).routine_id, null)
  })

  test('two routines with our title, or one with other content, are not taken either', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', drop: 'after' })
    await on()
    later(60)
    const first = h.mock.routines.find((r) => r.title === 'Pewceps: next workout')
    h.mock.routines.push({ ...JSON.parse(JSON.stringify(first)), id: 'twin' })
    assert.equal(await pushRoutine(h.db), 'unclear')
    h.mock.routines = h.mock.routines.filter((r) => r.id !== 'twin')
    const rest = first.exercises[0].rest_seconds
    first.exercises[0].rest_seconds = 999
    assert.equal(await pushRoutine(h.db), 'unclear')
    first.exercises[0].rest_seconds = rest
    assert.equal(await pushRoutine(h.db), 'adopted')
  })

  test('if Hevy cannot even list routines the state stays unclear', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', status: 502 })
    await on()
    h.mock.fail = { match: /^\/v1\/routines\?/, fromPage: 1, status: 500 }
    later(60)
    assert.equal(await pushRoutine(h.db), 'later')
    assert.equal((await view()).state, 'unclear')
  })

  test('a timeout or 5xx on the first create is unclear; an answer without a routine in it is too', async () => {
    await unclear()
    h.mock.faults.push({ method: 'POST', status: 503 })
    assert.equal((await on()).state, 'unclear')
    await h.db.query(`update hevy_routine set state = 'idle', routine_id = null`)
    h.mock.faults.push({ method: 'POST', status: 201, body: {} })
    later(60)
    assert.equal(await pushRoutine(h.db), 'unclear')
  })
})

describe('Hevy says no', () => {
  const POST_FAULT = (status: number, body: unknown) => h.mock.faults.push({ method: 'POST', status, body })

  test('403 routine-limit-exceeded: a plain message, no retry by itself, and "Try again" works once there is room', async () => {
    await start()
    h.mock.routines = OTHERS()
    h.mock.routineLimit = 2
    const v = await on()
    assert.deepEqual([v.state, v.error], ['failed', 'Your Hevy account is at its routine limit. Delete one in Hevy or upgrade, then press Try again.'])
    later(60)
    await sync()
    await changePlan(110)
    assert.equal(posts().length, 1, 'not retried by itself, not even with a new plan')
    h.mock.routineLimit = null
    const r = await act('retry')
    assert.deepEqual([r.status, r.body.state, posts().length, ours().length], [200, 'ok', 2, 1])
    assert.equal((await act('retry')).status, 409)
  })

  test('401: tells the person to check the key', async () => {
    await start()
    POST_FAULT(401, { error: 'Unauthorized' })
    const v = await on()
    assert.deepEqual([v.state, v.error], ['failed', 'Hevy did not accept the API key. Check it in Settings.'])
    later(60)
    await sync()
    assert.equal(posts().length, 1)
  })

  test('400: Hevy\'s words, cleaned and cut to 200 characters, never the key; the same body is not sent again, a different one is', async () => {
    await start()
    POST_FAULT(400, { error: `Invalid <b>routine</b>\u0000 ${HEVY_KEY} ${'x'.repeat(300)}` })
    const v = await on()
    assert.equal(v.state, 'failed')
    assert.ok(v.error.startsWith('Hevy refused it: Invalid routine …'), v.error)
    assert.ok(v.error.length <= 'Hevy refused it: '.length + 200)
    assert.doesNotMatch(JSON.stringify(v), new RegExp(HEVY_KEY))
    assert.doesNotMatch(v.error, /[\x00-\x1f<>]/)
    later(60)
    await sync()
    assert.equal(posts().length, 1, 'the same body is not sent again')
    assert.deepEqual((await row()).sent, null)
    await changePlan(110)
    assert.equal(posts().length, 2, 'a different body is')
    assert.equal((await view()).state, 'ok')
  })

  test('400 without a message says the status; a refusal that is not "limit" says what Hevy said; Try again repeats it', async () => {
    await start()
    POST_FAULT(400, '')
    assert.equal((await on()).error, 'Hevy refused it: Hevy answered HTTP 400')
    later(60)
    POST_FAULT(403, { error: 'forbidden' })
    const r = await act('retry')
    assert.equal(r.body.error, 'Hevy refused it: forbidden')
  })

  test('429 on create: nothing was made, so it is as if nothing happened and the next run creates it', async () => {
    await start()
    POST_FAULT(429, {})
    const v = await on()
    assert.deepEqual([v.state, v.error, ours().length], ['idle', null, 0])
    assert.equal(await pushRoutine(h.db), 'waiting')
    later(60)
    assert.equal(await pushRoutine(h.db), 'sent')
  })

  test('on an update: busy or broken Hevy keeps the state and the next sync tries again; 400 and 401 fail; a failed update is retried only by the person or with a different body', async () => {
    await start()
    await on()
    later(60)
    h.mock.faults.push({ method: 'PUT', status: 429 })
    await changePlan(110)
    assert.deepEqual([(await row()).state, puts().length], ['ok', 1])
    later(60)
    h.mock.fail = { match: /^\/v1\/routines\/[^?]+$/, fromPage: 1, status: 500 }
    assert.equal(await pushRoutine(h.db), 'later')
    h.mock.fail = null
    later(60)
    assert.equal(await pushRoutine(h.db), 'sent', 'the next run catches up')
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)

    later(60)
    h.mock.faults.push({ method: 'PUT', status: 400, body: { error: 'bad set' } })
    await changePlan(115)
    const failed = await view()
    assert.deepEqual([failed.state, failed.error], ['failed', 'Hevy refused it: bad set'])
    later(60)
    assert.equal(await pushRoutine(h.db), 'blocked')
    h.mock.faults.push({ method: 'PUT', status: 401, body: {} })
    const retried = await act('retry')
    assert.deepEqual([retried.body.state, retried.body.error], ['failed', 'Hevy did not accept the API key. Check it in Settings.'])
    later(60)
    assert.equal(await pushRoutine(h.db), 'blocked')
    const ok = await act('retry')
    assert.deepEqual([ok.body.state, ours()[0].exercises[0].sets[0].weight_kg], ['ok', 115])
    assert.equal((await row()).failed_hash, null)
  })

  test('a failed update with a different body is tried again by the next run', async () => {
    await start()
    await on()
    later(60)
    h.mock.faults.push({ method: 'PUT', status: 400, body: { error: 'bad set' } })
    await changePlan(110)
    assert.equal((await view()).state, 'failed')
    later(60)
    await changePlan(120)
    assert.deepEqual([(await view()).state, ours()[0].exercises[0].sets[0].weight_kg], ['ok', 120])
  })

  test('an update that timed out after Hevy applied it is not taken for the person\'s edit; the next run sends it again', async () => {
    await start()
    await on()
    later(60)
    h.mock.faults.push({ method: 'PUT', drop: 'after' })
    await changePlan(110)
    const r = await row()
    assert.deepEqual([r.state, r.pending.exercises[0].sets[0].weight_kg, ours()[0].exercises[0].sets[0].weight_kg], ['ok', 110, 110])
    later(60)
    assert.equal(await pushRoutine(h.db), 'sent')
    const done = await row()
    assert.deepEqual([done.state, done.pending, puts().length], ['ok', null, 2])
  })

  test('a timeout on the update when Hevy did not apply it: the same, nothing lost', async () => {
    await start()
    await on()
    later(60)
    h.mock.faults.push({ method: 'PUT', drop: 'before' })
    await changePlan(110)
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 100)
    later(60)
    assert.equal(await pushRoutine(h.db), 'sent')
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)
  })
})

describe('the Hevy key', () => {
  test('removing or changing it turns the feature off and forgets the routine; the old routine is not touched', async () => {
    await start()
    await on()
    const id = ours()[0].id
    const before = JSON.stringify(ours())
    const epoch = (await row()).epoch
    // The same key again changes nothing.
    assert.equal((await h.call('/api/connections/hevy', 'PUT', { apiKey: HEVY_KEY })).status, 200)
    assert.deepEqual([(await view()).enabled, (await row()).routine_id], [true, id])
    h.mock.otherKeys.push('another-account-key')
    assert.equal((await h.call('/api/connections/hevy', 'PUT', { apiKey: 'another-account-key' })).status, 200)
    const r = await row()
    assert.deepEqual([r.enabled, r.routine_id, r.sent, r.sent_hash, r.state, r.epoch], [false, null, null, null, 'idle', epoch + 1])
    assert.equal(JSON.stringify(ours()), before)
    assert.equal(h.mock.writes.length, 1)
    // Turned on again with the new key, it makes its own routine.
    later(60)
    await on()
    assert.equal(posts().length, 2)
    await h.call('/api/connections/hevy', 'DELETE')
    assert.deepEqual([(await row()).enabled, (await row()).routine_id], [false, null])
    await h.call('/api/connections/openwearables', 'DELETE')
    assert.equal((await row()).epoch, epoch + 2, 'another connection does not touch it')
  })

  test('a key changed while a create is on its way: the answer is dropped and nothing of the old account is remembered', async () => {
    await start()
    const hold = gate()
    h.mock.faults.push({ method: 'POST', hold: hold.promise })
    await h.db.query('update hevy_routine set enabled = true')
    const running = pushRoutine(h.db)
    for (let i = 0; i < 100 && posts().length === 0; i++) await new Promise((r) => setTimeout(r, 10))
    h.mock.otherKeys.push('another-account-key')
    await h.call('/api/connections/hevy', 'PUT', { apiKey: 'another-account-key' })
    hold.resolve()
    assert.equal(await running, 'reset')
    const r = await row()
    assert.deepEqual([r.enabled, r.routine_id, r.sent, r.state], [false, null, null, 'idle'])
  })

  test('the same while an update is on its way, or at the moment the note is written down', async () => {
    await start()
    await on()
    later(60)
    const hold = gate()
    h.mock.faults.push({ method: 'GET', hold: hold.promise })
    await putPlan(plan([THREE[0], THREE[1], { ...THREE[2], exercises: [{ ...SQUAT, weight_kg: 90 }, LUNGE] }]))
    const running = pushRoutine(h.db)
    for (let i = 0; i < 200 && !h.mock.log.some((l) => l.startsWith('/v1/routines/')); i++) await new Promise((r) => setTimeout(r, 10))
    await h.db.query('update hevy_routine set epoch = epoch + 1')
    hold.resolve()
    assert.equal(await running, 'reset')
    assert.equal(puts().length, 0)
  })

  test('and during the update itself', async () => {
    await start()
    await on()
    later(60)
    const hold = gate()
    h.mock.faults.push({ method: 'PUT', hold: hold.promise })
    await putPlan(plan([THREE[0], THREE[1], { ...THREE[2], exercises: [{ ...SQUAT, weight_kg: 90 }, LUNGE] }]))
    const running = pushRoutine(h.db)
    for (let i = 0; i < 200 && puts().length === 0; i++) await new Promise((r) => setTimeout(r, 10))
    await h.db.query('update hevy_routine set epoch = epoch + 1')
    hold.resolve()
    assert.equal(await running, 'reset')
  })

  test('and when it changes between reading the row and writing the first note', async () => {
    await start()
    await h.db.query('update hevy_routine set enabled = true')
    // A client whose first write to the row finds the key changed.
    const racing = {
      connect: async () => {
        const c = await h.db.connect()
        const query = c.query.bind(c) as (...a: unknown[]) => Promise<unknown>
        c.query = (async (text: unknown, ...rest: unknown[]) => {
          if (typeof text === 'string' && text.startsWith('update hevy_routine set state')) await h.db.query('update hevy_routine set epoch = epoch + 1')
          return query(text, ...rest)
        }) as typeof c.query
        return c
      },
    } as unknown as typeof h.db
    assert.equal(await pushRoutine(racing), 'reset')
    assert.deepEqual(h.mock.writes, [])
  })
})

describe('what is sent to Hevy', () => {
  test('nothing in any request says pain, soreness or a joint, also after pain changed the next workout', async () => {
    clock('2026-01-05T18:00:00')
    h.mock.exercises = TEMPLATES
    const days = [
      { name: 'Push', weekday: 'mon', exercises: [BENCH, { ...ROW, note: 'Shoulder blades back' }] },
      { name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] },
    ]
    await putPlan(plan(days))
    await h.db.query(`insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment, is_custom) values ('B1', 'Bench Press (Barbell)', 'weight_reps', 'chest', '{}', 'barbell', false), ('R1', 'Bent Over Row', 'weight_reps', 'upper_back', '{}', 'barbell', false) on conflict do nothing`)
    h.mock.hevyWorkouts = [hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[6, 60], [6, 60], [6, 60]]), doneExercise('R1', 'Bent Over Row', [[8, 50], [8, 50], [8, 50]])])]
    await h.connect()
    const src = (await h.db.query(`select id from sources where provider = 'hevy'`)).rows[0].id
    const checked = await h.call('/api/workouts/pain/check', 'POST', { source_id: src, workout_id: 'push', pain: true, soreness: 'a_lot', signs: [], joints: [{ joint: 'shoulder', score: 5, exercises: ['B1'], since: 'new' }, { joint: 'elbow', score: 8, exercises: ['R1'], since: 'new' }] })
    assert.equal(checked.status, 200, checked.text)
    const episodes = (await h.get('/api/workouts/pain')).joints
    const episodeOf = (joint: string) => episodes.find((j: any) => j.joint === joint).episodeId as number
    assert.deepEqual([h.mock.writes, h.mock.log.some((l) => l.includes('/v1/routines'))], [[], false], 'off: pain checks write nothing')
    const lighter = await h.call('/api/workouts/pain/choices', 'POST', { episode_id: episodeOf('shoulder'), exercise_key: 'B1', kind: 'lighter' })
    assert.equal(lighter.status, 200, lighter.text)
    const left = await h.call('/api/workouts/pain/choices', 'POST', { episode_id: episodeOf('elbow'), exercise_key: 'R1', kind: 'leave_out' })
    assert.equal(left.status, 200, left.text)
    clock('2026-01-11T10:00:00')
    const v = await on()
    assert.equal(v.state, 'ok')
    const body = JSON.stringify(h.mock.writes)
    assert.match(body, /Lighter today/)
    assert.doesNotMatch(body, FORBIDDEN)
    assert.deepEqual(ours()[0].exercises.map((e: any) => e.exercise_template_id), ['B1'])
    assert.ok(ours()[0].exercises[0].sets[0].weight_kg < 60)
    assert.doesNotMatch(JSON.stringify(v), /pain|sore|injur/i)
  })

  test('no request body, in any test above or here, carries the key', async () => {
    await start()
    await on()
    assert.doesNotMatch(JSON.stringify(h.mock.writes), new RegExp(HEVY_KEY))
    assert.doesNotMatch(JSON.stringify(await view()), new RegExp(HEVY_KEY))
  })
})

describe('the assistants', () => {
  test('a saved plan sends the new next workout when it is on; there is no tool for any of it', async () => {
    // A plan saved over MCP is stamped with the real time, so this test runs on the real calendar: a plan with every weekday.
    const today = new Date().toISOString().slice(0, 10)
    const every = (kg: number) => ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'].map((weekday) => ({ name: 'Legs', weekday, exercises: [{ ...SQUAT, weight_kg: kg }] }))
    h.mock.exercises = TEMPLATES
    await putPlan(plan(every(100), { starts_on: today }))
    await h.connect()
    await on()
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 100)
    await h.db.query(`update hevy_routine set attempt_at = attempt_at - interval '2 minutes'`)
    const { client, call } = await mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
    const tools = (await client.listTools()).tools.map((t) => t.name)
    assert.deepEqual(tools.filter((t) => /routine|hevy|enable/i.test(t)), [])
    assert.match(client.getInstructions() ?? '', /Pewceps: next workout/)
    const saved = await call('save_workout_plan', {
      based_on_version: 1,
      reason: 'More squats',
      plan: { title: 'Plan', plan_type: 'steady', starts_on: today, weeks: 8, days: every(110) },
    })
    assert.equal(saved.version, 2)
    await pushIdle(h.db)
    assert.equal(puts().length, 1)
    assert.equal(ours()[0].exercises[0].sets[0].weight_kg, 110)
  })
})

describe('the requests', () => {
  test('retry, replace and recreate say 409 when they do not fit; enable and disable can be repeated', async () => {
    await start()
    await on()
    for (const name of ['retry', 'replace', 'recreate']) assert.equal((await act(name)).status, 409, name)
    const off = await act('disable')
    assert.deepEqual([off.status, off.body.state, off.body.enabled, off.body.hasRoutine], [200, 'off', false, true])
    assert.equal((await act('disable')).status, 200)
    later(60)
    await sync()
    await changePlan(120)
    assert.equal(puts().length, 0, 'off again means no writes')
    const again = await on()
    assert.deepEqual([again.state, puts().length], ['ok', 1])
    assert.equal(posts().length, 1, 'the routine made before is the one kept up to date')
  })

  test('without a next workout a button that fits the state still does not write', async () => {
    await start(plan(THREE, { weeks: 1 }))
    await h.db.query(`update hevy_routine set enabled = true, state = 'deleted'`)
    clock('2026-01-12T10:00:00')
    assert.equal(await pushRoutine(h.db, 'recreate'), 'nothing')
    assert.deepEqual(h.mock.writes, [])
  })
})

describe('Hevy routines on the wire', () => {
  test('lists, reads, creates and updates; a missing routine is null; an odd answer is an error', async () => {
    const key = HEVY_KEY
    const body = { title: 'T', folder_id: null, notes: '', exercises: [] }
    const made = await hevy.createRoutine(key, body)
    assert.equal((await hevy.listRoutines(key)).items.length, 1)
    assert.equal((await hevy.getRoutine(key, made.id)).title, 'T')
    assert.equal((await hevy.updateRoutine(key, made.id, { ...body, title: 'U' })).title, 'U')
    assert.equal(await hevy.getRoutine(key, 'nope'), null)
    h.mock.faults.push({ method: 'GET', status: 500, times: 4 })
    await assert.rejects(hevy.getRoutine(key, made.id), (e: unknown) => e instanceof HttpError && e.status === 500)
    h.mock.faults.push({ method: 'POST', status: 400, body: { error: 'Invalid' } })
    await assert.rejects(hevy.createRoutine(key, body), (e: unknown) => e instanceof HttpError && e.status === 400 && e.detail.includes('Invalid') && !e.message.includes('Invalid'))
    h.mock.faults.push({ method: 'POST', status: 200, body: { routine: { id: 5 } } })
    await assert.rejects(hevy.createRoutine(key, body), /unexpected routine/)
    // A write is never repeated: one request, even when Hevy says 500.
    const writes = h.mock.writes.length
    h.mock.faults.push({ method: 'POST', status: 500 })
    await assert.rejects(hevy.createRoutine(key, body))
    assert.equal(h.mock.writes.length, writes + 1)
    h.mock.faults.push({ method: 'PUT', drop: 'before' })
    await assert.rejects(hevy.updateRoutine(key, made.id, body), (e: unknown) => e instanceof HttpError && e.status === 0)
    assert.equal(h.mock.writes.length, writes + 2)
    assert.equal((await h.get('/api/health')).ok, true)
  })
})

export type { Result }
