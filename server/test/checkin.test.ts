import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
import { openDb } from '../src/db.js'
import { setSetting } from '../src/settings.js'
import { claimJob, enqueueJob, finishJob, forgetHelper } from '../src/workouts/ai-jobs.js'
import { checkinIdle, checkinSoon, runCheckin } from '../src/workouts/checkin.js'
import { JOB_HANDLERS } from '../src/workouts/job-handlers.js'
import { REQUEST, seedWorkout, setPreferences } from './draft-helpers.js'
import { addSet, bench, checkinRow, dip, easierWeek, EXERCISE, fewerDays, lunge, moreReps, now, ohp, option, PERSON, plan, putPlan, removeSet, setup, squat, stalledBench, swap, THREE, week } from './checkin-helpers.js'
import type { Option } from '../src/workouts/checkin-rules.js'
import { harness } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
  forgetHelper()
})
afterEach(async () => {
  mock.timers.reset()
  mock.restoreAll()
  await h.close()
})

const view = () => h.get('/api/workouts/checkin')
const post = async (path: string, body: unknown = {}, headers: Record<string, string> = {}) => {
  const r = await h.call(`/api/workouts/checkin${path}`, 'POST', body, headers)
  return { status: r.status, body: r.text ? JSON.parse(r.text) : null }
}
const rows = async () => (await h.db.query('select * from plan_checkins order by week')).rows
const jobs = async () => (await h.db.query(`select * from ai_jobs where kind = 'checkin' order by created_at`)).rows
const versions = async () => (await h.db.query('select version, plan, reason, author, to_char(from_week, \'YYYY-MM-DD\') as from_week from workout_plans order by version')).rows
const turnOn = () => post('/enable')
/** Runs what a sync would, and waits for it. */
const sync = async () => {
  checkinSoon(h.db)
  await checkinIdle(h.db)
}
/** A person whose bench has stalled and who did all three days of the week of 5 Jan: it is Saturday the 10th. */
async function stalledWeek(at = '2026-01-10T10:00:00Z') {
  await setup(h.db)
  await stalledBench(h.db)
  await week(h.db, '2026-01-05')
  now(at)
}
/** The helper takes the waiting job and answers it. */
const answer = async (output: unknown) => {
  const job = (await claimJob(h.db, 'test'))!
  return { job, accepted: await finishJob(h.db, job.id, job.claim, { output }, JOB_HANDLERS) }
}
const LONG_PUSH = plan([{ name: 'Push', weekday: 'mon', exercises: [{ ...EXERCISE.BENCH, sets: 4 }, { ...EXERCISE.OHP, sets: 4 }, EXERCISE.DIP] }, THREE[1], THREE[2]])
const GOOD = { summary: 'You did 3 of 3 workouts. Your bench is at 60 kg and has not gone up.', picks: [{ option: 'add_set:0-0', reason: 'It has stopped going up.' }] }

describe('losing weight', () => {
  const offered = async (prefs: Record<string, unknown>) => {
    await stalledWeek()
    await setPreferences(h.db, prefs)
    await turnOn()
    await sync()
    return (await rows())[0].options.map((o: any) => o.id)
  }
  test('adding a set is blocked only when the person is losing weight and keeping muscle', async () => {
    assert.deepEqual(await offered({}), ['swap:0-0', 'add_set:0-0'], 'not losing weight: as before')
  })
  test('fat loss with muscle kept: no set is added, with the lift stalled', async () => {
    assert.deepEqual(await offered({ goal: 'fat_loss', muscleWhileLosing: 'keep' }), ['swap:0-0'])
  })
  test('fat loss with muscle built: a set may be added', async () => {
    assert.deepEqual(await offered({ goal: 'fat_loss', muscleWhileLosing: 'build' }), ['swap:0-0', 'add_set:0-0'])
  })
  test('on auto the code decides: keep for a stalled lifter, build for a new one', async () => {
    assert.deepEqual(await offered({ goal: 'fat_loss' }), ['swap:0-0'])
    await h.db.query('delete from plan_checkins')
    await h.db.query(`update ai_jobs set status = 'cancelled', request = null`)
    await setPreferences(h.db, { experience: 'new' })
    await sync()
    assert.deepEqual((await rows())[0].options.map((o: any) => o.id), ['swap:0-0', 'add_set:0-0'])
  })
  test('losing by a look counts, and a stale bodyweight answer under another goal does not', async () => {
    assert.deepEqual(await offered({ goal: 'aesthetics', weightDirection: 'lose', muscleWhileLosing: 'keep' }), ['swap:0-0'])
    await h.db.query('delete from plan_checkins')
    await h.db.query(`update ai_jobs set status = 'cancelled', request = null`)
    await setPreferences(h.db, { goal: 'general' })
    await sync()
    assert.deepEqual((await rows())[0].options.map((o: any) => o.id), ['swap:0-0', 'add_set:0-0'])
  })
})

describe('turning it on and off', () => {
  test('it is off at first: nothing is made, nothing is sent, and the card says so', async () => {
    await stalledWeek()
    const v = await view()
    assert.deepEqual([v.enabled, v.hasPlan, v.current, v.last, v.canStartNow, v.helperOnline], [false, true, null, null, false, false])
    await sync()
    assert.equal((await rows()).length + (await jobs()).length, 0)
    assert.equal((await post('/now')).status, 409)
  })

  test('with no plan there is nothing to show but the fact', async () => {
    const v = await view()
    assert.deepEqual([v.enabled, v.hasPlan, v.next, v.canStartNow], [false, false, null, false])
  })

  test('turning it on remembers the day; turning it on again changes nothing; turning it off keeps it', async () => {
    await stalledWeek()
    assert.equal((await turnOn()).body.enabled, true)
    const stored = async () => (await h.db.query(`select value from settings where key = 'checkin'`)).rows[0].value
    assert.deepEqual(await stored(), { enabled: true, since: '2026-01-10' })
    now('2026-01-12T10:00:00Z')
    await turnOn()
    assert.deepEqual(await stored(), { enabled: true, since: '2026-01-10' })
    assert.equal((await post('/disable')).body.enabled, false)
    assert.deepEqual(await stored(), { enabled: false, since: '2026-01-10' })
    await post('/enable')
    assert.deepEqual(await stored(), { enabled: true, since: '2026-01-12' })
  })

  test('turning it off before it was ever on is fine', async () => {
    assert.equal((await post('/disable')).body.enabled, false)
    assert.equal((await h.db.query(`select 1 from settings where key = 'checkin'`)).rowCount, 0)
  })
})

describe('making a check-in', () => {
  test('when every day is done it makes one, with findings and options, and queues the AI part', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const [r] = await rows()
    assert.deepEqual([r.week, r.version, r.status, r.findings.finished], ['2026-01-05', 1, 'waiting', false])
    assert.equal(r.findings.lines[0], 'You did 3 of 3 workouts.')
    assert.ok(r.findings.lines.includes('Results this week: 6 beat the target, 1 on target, 0 below target, 0 skipped.'))
    assert.deepEqual(r.options.map((o: any) => o.id), ['swap:0-0', 'add_set:0-0'])
    assert.deepEqual(r.options[0].choices, [{ id: 'B3', title: 'Close Grip Bench Press' }, { id: 'B2', title: 'Incline Bench Press' }])
    const [job] = await jobs()
    assert.deepEqual([job.ref, job.status, job.based_on, job.attempt], ['2026-01-05', 'waiting', 1, 1])
    assert.ok(job.request.prompt.includes('"id":"add_set:0-0"'))
    const v = await view()
    assert.deepEqual([v.current.status, v.current.week, v.current.changes, v.current.summary, v.next], ['waiting', '2026-01-05', [], null, '2026-01-12'])
  })

  test('the request has no birth year, no source ids and no keys', async () => {
    await h.call('/api/connections/hevy', 'PUT', { apiKey: 'hevy-secret-key' })
    await stalledWeek()
    await turnOn()
    await sync()
    const { prompt, system } = (await jobs())[0].request
    assert.ok(prompt.includes('"Age","value":36'))
    for (const bad of ['1990', 'birthYear', 'source_id', 'sourceId', 'hevy-secret-key', 'B1"', 'exercise_id']) assert.equal(`${system}${prompt}`.includes(bad), false, bad)
  })

  test('two syncs at once make one check-in and one job; the second waits for the first, then finds it done', async () => {
    await stalledWeek()
    await turnOn()
    for (let k = 0; k < 4; k++) checkinSoon(h.db)
    await checkinIdle(h.db)
    await Promise.all([runCheckin(h.db), runCheckin(h.db)])
    assert.equal((await rows()).length, 1)
    assert.equal((await jobs()).length, 1)
  })

  test('a sync never fails or waits because of it: a broken check is logged, a slow one is left running', async () => {
    await h.connect()
    await stalledWeek()
    await turnOn()
    const errors = mock.method(console, 'error', () => {})
    await h.db.query('alter table plan_checkins rename to plan_checkins_gone')
    await h.syncer.run()
    await checkinIdle(h.db)
    assert.ok(errors.mock.calls.some((c) => String(c.arguments[0]).startsWith('weekly check-in: ')))
    assert.equal((await h.db.query(`select last_error from sync_state where provider = 'hevy'`)).rows.every((r) => r.last_error === null), true)
    await h.db.query('alter table plan_checkins_gone rename to plan_checkins')

    // A check that is stuck behind a lock does not hold the sync.
    const c = await h.db.connect()
    await c.query('begin')
    await c.query('lock table plan_checkins in access exclusive mode')
    try {
      checkinSoon(h.db)
      const stuck = await Promise.race([checkinIdle(h.db).then(() => 'done'), new Promise((r) => setTimeout(() => r('still running'), 100))])
      assert.equal(stuck, 'still running')
      await h.syncer.run()
    } finally {
      await c.query('rollback')
      c.release()
    }
    await checkinIdle(h.db)
    assert.equal((await rows()).length, 1)
  })

  test('with nothing to pick from it is ready at once, with a summary written by code and no AI', async () => {
    await setup(h.db)
    await week(h.db, '2026-01-05')
    now('2026-01-10T10:00:00Z')
    await turnOn()
    await sync()
    const [r] = await rows()
    assert.deepEqual([r.status, r.options, r.result], ['ready', [], { summary: 'You did 3 of 3 workouts and nothing needs to change. Keep going with the plan.', picks: [] }])
    assert.equal((await jobs()).length, 0)
    const v = await view()
    assert.deepEqual([v.current.status, v.current.changes, v.current.startsOn, v.current.finished], ['ready', [], null, false])
  })
})

/** A check-in row made by hand with a job waiting for it, so what the AI answers can be tried on any options. */
async function waiting(options: Parameters<typeof checkinRow>[1]['options'], week = '2026-01-05') {
  await checkinRow(h.db, { week, options, status: 'waiting' })
  await h.db.query(`update plan_checkins set result = null where week = $1`, [week])
  await enqueueJob(h.db, 'checkin', { note: '', basedOn: 1, request: { ...REQUEST, prompt: 'prompt text 7' }, ref: week })
}

describe('the AI part', () => {
  test('a good answer is ready to read: the summary, the findings, and the change with why and reason', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    assert.equal((await post('/retry')).status, 409, 'nothing failed')
    assert.equal((await answer({ summary: GOOD.summary, picks: [{ option: 'add_set:0-0', reason: 'It has stopped.' }] })).accepted, true)
    const v = await view()
    assert.deepEqual(v.current.changes, [{ id: 'add_set:0-0', kind: 'add_set', title: 'Bench Press (Barbell): 3 → 4 sets', why: 'Bench Press (Barbell) has stopped going up.', reason: 'It has stopped.', choices: null, choice: null }])
    assert.deepEqual([v.current.status, v.current.summary, v.current.startsOn, v.current.finished, v.current.error, v.last], ['ready', GOOD.summary, '2026-01-12', false, null, null])
    assert.ok(v.current.findings.includes('You did 3 of 3 workouts.'))
    assert.equal((await rows())[0].status, 'waiting', 'the job holds the answer until the person decides')
  })

  test('a swap shows its choices and the one the AI chose', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    await answer({ summary: GOOD.summary, picks: [{ option: 'swap:0-0', choice: 'Incline Bench Press', reason: 'A change helps.' }] })
    assert.deepEqual((await view()).current.changes, [
      { id: 'swap:0-0', kind: 'swap', title: 'Swap Bench Press (Barbell) for', why: 'Bench Press (Barbell) has stopped going up.', reason: 'A change helps.', choices: [{ id: 'B3', title: 'Close Grip Bench Press' }, { id: 'B2', title: 'Incline Bench Press' }], choice: 'B2' },
    ])
  })

  test('the helper counts as online once it has asked for work', async () => {
    assert.equal((await view()).helperOnline, false)
    assert.equal((await h.call('/api/ai/claim', 'POST', { provider: 'test' })).status, 200)
    assert.equal((await view()).helperOnline, true)
  })

  test('an answer with problems is sent back once, with the problems; the second one fails the check-in', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const bad = { summary: 'You did 99 workouts.', picks: [{ option: 'nonsense', reason: 'r' }] }
    assert.equal((await answer(bad)).accepted, true)
    const [first] = await jobs()
    assert.deepEqual([first.status, first.attempt], ['waiting', 2])
    assert.ok(first.request.prompt.includes('## PROBLEMS WITH IT'))
    assert.ok(first.request.prompt.includes('picks.0: "nonsense" is not an option in OPTIONS'))
    assert.equal((await view()).current.status, 'waiting')
    await answer(bad)
    const v = await view()
    assert.equal(v.current.status, 'failed')
    assert.match(v.current.error, /^The check-in did not pass Pewceps' checks: picks\.0: "nonsense" is not an option in OPTIONS\./)
  })

  test('a number the second try only repeats from its first answer is still not data', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const wrong = { summary: 'You did 3 of 3 workouts. Bench was 99 kg.', picks: [] }
    await answer(wrong)
    await answer(wrong)
    assert.match((await view()).current.error, /the numbers 99 are not in the data/)
  })

  test('a helper that reports a problem fails the check-in with its words, and Try again queues a new job', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const job = (await claimJob(h.db, 'test'))!
    await finishJob(h.db, job.id, job.claim, { error: 'Claude is not signed in.' }, JOB_HANDLERS)
    let v = await view()
    assert.deepEqual([v.current.status, v.current.error], ['failed', 'Claude is not signed in.'])
    assert.equal((await post('/retry')).status, 200)
    v = await view()
    assert.deepEqual([v.current.status, v.current.error], ['waiting', null])
    assert.deepEqual((await jobs()).map((j) => j.status), ['failed', 'waiting'])
    assert.equal((await rows())[0].status, 'waiting')
    assert.equal((await post('/retry')).status, 409, 'it is waiting now')
    assert.equal((await post('/retry')).body.error, 'There is nothing to try again.')
    // A good answer to the new job.
    assert.equal((await answer(GOOD)).accepted, true)
    assert.equal((await view()).current.status, 'ready')
  })

  test('Try again is refused when the plan changed, or when another check-in job is waiting', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const job = (await claimJob(h.db, 'test'))!
    await finishJob(h.db, job.id, job.claim, { error: 'Broke.' }, JOB_HANDLERS)
    await enqueueJob(h.db, 'checkin', { note: '', basedOn: 1, request: REQUEST, ref: '2025-12-29' })
    const busy = await post('/retry')
    assert.deepEqual([busy.status, busy.body.error], [409, 'Another check-in is still being written. Try again in a moment.'])
    await h.db.query(`update ai_jobs set status = 'cancelled', request = null where ref = '2025-12-29'`)
    await putPlan(h.db, plan(), '2026-01-09T00:00:00Z')
    const stale = await post('/retry')
    assert.deepEqual([stale.status, stale.body.error], [409, 'Your plan changed after this check-in.'])
  })

  test('picks that break the limits together are a problem for the AI, in the words the person would see', async () => {
    await setup(h.db, { ...PERSON, sessionMinutes: '30' }, LONG_PUSH)
    now('2026-01-10T10:00:00Z')
    // Push is 11 sets at 160 seconds: 29 minutes, and 33 are allowed. One more set makes 32, two make 35.
    const options = [addSet(0, 0, 4, 'Bench'), addSet(0, 1, 4, 'Press')]
    await waiting(options)
    const pick = (n: number) => ({ summary: 'It went well.', picks: options.slice(0, n).map((o) => ({ option: o.id, reason: 'A reason.' })) })
    assert.equal((await answer(pick(2))).accepted, true)
    const [job] = await jobs()
    assert.equal(job.attempt, 2)
    assert.ok(job.request.prompt.includes('Together these make Monday too long (about 35 minutes, you have 30). Untick one.'), job.request.prompt)
    assert.equal((await answer(pick(1))).accepted, true)
    assert.equal((await jobs())[0].status, 'ready')
  })

  test('a plan that changed since is not held to its limits: Apply says so', async () => {
    await setup(h.db, { ...PERSON, sessionMinutes: '30' }, LONG_PUSH)
    now('2026-01-10T10:00:00Z')
    const options = [addSet(0, 0, 4), addSet(0, 1, 4)]
    await waiting(options)
    await putPlan(h.db, plan(), '2026-01-09T00:00:00Z')
    assert.equal((await answer({ summary: 'It went well.', picks: options.map((o) => ({ option: o.id, reason: 'A reason.' })) })).accepted, true)
    assert.equal((await jobs())[0].status, 'ready')
  })
})

const apply = (chosen: unknown, week = '2026-01-05') => post(`/${week}/apply`, { chosen })
const keep = (week = '2026-01-05') => post(`/${week}/keep`)
const planOf = async (version: number) => (await versions()).find((v) => v.version === version)!
const NAMED = [addSet(0, 0, 3, 'Bench Press (Barbell)'), removeSet(1, 1, 2, 'Biceps Curl'), moreReps(0, 2, 'Dip', [8, 12])]
/** The person's plan and a check-in that is ready to decide, on Saturday 10 Jan. */
async function ready(options: Option[], plan_: object = plan(), extra: Partial<Parameters<typeof checkinRow>[1]> = {}) {
  await setup(h.db, PERSON, plan_)
  now('2026-01-10T10:00:00Z')
  await checkinRow(h.db, { options, ...extra })
}

describe('applying', () => {
  test('a set more: a new version from next Monday, written by the check-in, with its reason; the check-in is applied', async () => {
    await ready([NAMED[0]])
    assert.equal((await view()).current.startsOn, '2026-01-12')
    const r = await apply([{ option: 'add_set:0-0' }])
    assert.deepEqual([r.status, r.body], [200, { ok: true }])
    const [v1, v2] = await versions()
    assert.deepEqual([v2.version, v2.author, v2.from_week, v2.reason], [2, 'Weekly check-in', '2026-01-12', 'Weekly check-in: Bench Press (Barbell): 3 → 4 sets.'])
    assert.equal(v2.plan.days[0].exercises[0].sets, 4)
    v2.plan.days[0].exercises[0].sets = 3
    assert.deepEqual(v2.plan, v1.plan, 'nothing else changed, not even the start date')
    const [row_] = await rows()
    assert.deepEqual([row_.status, row_.chosen, row_.applied_version, row_.result.summary, row_.decided_at !== null], ['applied', [{ option: 'add_set:0-0' }], 2, 'A good week.', true])
    const v = await view()
    assert.deepEqual([v.current, v.last], [null, { week: '2026-01-05', status: 'applied', text: 'You used 1 change from your check-in for the week of 5 Jan.' }])
  })

  test('every kind of change: sets, reps, and a swap that keeps sets, reps and rest, drops the note, and gets a weight only from recent sets', async () => {
    const base = plan([
      { name: 'Push', weekday: 'mon', exercises: [EXERCISE.BENCH, { ...EXERCISE.OHP, note: 'Squeeze', rest_s: 90 }, EXERCISE.DIP] },
      { name: 'Pull', weekday: 'wed', exercises: [{ ...EXERCISE.ROW, rest_s: 60 }, EXERCISE.CURL] },
      { name: 'Legs', weekday: 'fri', exercises: [EXERCISE.SQUAT, { ...EXERCISE.LUNGE, rest_s: 75 }] },
    ])
    const options = [
      ...NAMED,
      swap(0, 1, 'Overhead Press', [{ id: 'O2', title: 'Dumbbell Shoulder Press' }]),
      swap(1, 0, 'Bent Over Row', [{ id: 'D3', title: 'Assisted Dip' }]),
      swap(2, 1, 'Lunge', [{ id: 'S2', title: 'Hack Squat' }]),
    ]
    await ready(options, base)
    await seedWorkout(h.db, '2026-01-03T08:00:00Z', [{ id: 'O2', title: 'Dumbbell Shoulder Press', sets: [[10, 25], [10, 25], [10, 25]] }])
    await seedWorkout(h.db, '2026-01-03T09:00:00Z', [{ id: 'D3', title: 'Assisted Dip', sets: [[10, 30], [10, 30]] }])
    assert.equal((await apply(options.map((o) => ({ option: o.id })))).status, 200)
    const v2 = await planOf(2)
    assert.deepEqual(v2.plan.days[0].exercises, [
      { ...EXERCISE.BENCH, sets: 4 },
      { name: 'Dumbbell Shoulder Press', exercise_id: 'O2', sets: 3, reps_min: 8, reps_max: 10, rest_s: 90, weight_kg: 25 },
      { ...EXERCISE.DIP, reps_min: 10, reps_max: 14 },
    ])
    assert.deepEqual(v2.plan.days[1].exercises, [{ name: 'Assisted Dip', exercise_id: 'D3', sets: 3, reps_min: 8, reps_max: 10, rest_s: 60 }, { ...EXERCISE.CURL, sets: 1 }])
    assert.deepEqual(v2.plan.days[2].exercises[1], { name: 'Hack Squat', exercise_id: 'S2', sets: 3, reps_min: 8, reps_max: 10, rest_s: 75 })
    assert.equal(v2.reason.length <= 300, true)
    assert.ok(v2.reason.includes('Swap Overhead Press for Dumbbell Shoulder Press'))
  })

  test('only the changes that are ticked are made, and the check-in remembers which', async () => {
    await ready(NAMED)
    assert.equal((await apply([{ option: 'more_reps:0-2' }, { option: 'add_set:0-0' }])).status, 200)
    const v2 = await planOf(2)
    assert.deepEqual([v2.plan.days[0].exercises[0].sets, v2.plan.days[0].exercises[2].reps_max, v2.plan.days[1].exercises[1].sets], [4, 14, 2])
    assert.deepEqual((await rows())[0].chosen, [{ option: 'more_reps:0-2' }, { option: 'add_set:0-0' }])
    assert.equal((await view()).last.text, 'You used 2 changes from your check-in for the week of 5 Jan.')
  })

  test('a swap may use another choice than the AI picked, and the AI\'s own is used when none is given', async () => {
    const choices = [{ id: 'S2', title: 'Hack Squat' }, { id: 'B2', title: 'Incline Bench Press' }]
    await ready([swap(2, 1, 'Lunge', choices)])
    assert.equal((await apply([{ option: 'swap:2-1', choice: 'B2' }])).status, 200)
    assert.equal((await planOf(2)).plan.days[2].exercises[1].name, 'Incline Bench Press')
    assert.deepEqual((await rows())[0].chosen, [{ option: 'swap:2-1', choice: 'B2' }])
    await h.db.query('delete from plan_checkins')
    await putPlan(h.db, plan(), '2026-01-09T00:00:00Z')
    await checkinRow(h.db, { version: 3, options: [swap(2, 1, 'Lunge', choices)] })
    assert.equal((await apply([{ option: 'swap:2-1' }])).status, 200)
    assert.equal((await planOf(4)).plan.days[2].exercises[1].name, 'Hack Squat')
  })

  test('fewer days changes the preference only: no new version, and the plan page says the plan no longer fits', async () => {
    await ready([fewerDays(2)])
    assert.equal((await apply([{ option: 'fewer_days' }])).status, 200)
    assert.equal((await versions()).length, 1)
    const [r] = await rows()
    assert.deepEqual([r.status, r.applied_version], ['applied', null])
    const prefs = await h.get('/api/workouts/preferences')
    assert.equal(prefs.answers.daysPerWeek, '2')
    const planPage = await h.get('/api/workouts/plan')
    assert.deepEqual([planPage.preferencesChanged, planPage.mismatches], [true, ['The plan has 3 training days; the preference is 2.']])
  })

  test('fewer days with other changes makes the version and changes the preference', async () => {
    await ready([NAMED[0], fewerDays(2)])
    assert.equal((await apply([{ option: 'fewer_days' }, { option: 'add_set:0-0' }])).status, 200)
    assert.equal((await versions()).length, 2)
    assert.equal((await h.get('/api/workouts/preferences')).answers.daysPerWeek, '2')
  })

  test('a long list of changes gets a short reason', async () => {
    const long = Array.from({ length: 4 }, (_, k) => ({ ...addSet(0, k % 3, 3), id: `add_set:${k % 3}-0`, day: k % 3, exercise: 0, title: `${'A very long title '.repeat(7)}${k}` }))
    await ready(long.slice(0, 3))
    await apply(long.slice(0, 3).map((o) => ({ option: o.id })))
    assert.equal((await planOf(2)).reason, 'Weekly check-in: 3 changes.')
  })
})

describe('when the new version starts', () => {
  const easier = (number: number) => easierWeek(number)
  const easierWeeksOf = async (version: number) => (await planOf(version)).plan.easier_weeks

  test('a check-in for this week starts next Monday, and an easier week is marked there', async () => {
    await ready([easier(2), NAMED[0]])
    await apply([{ option: 'easier_week' }])
    const v2 = await planOf(2)
    assert.deepEqual([v2.from_week, v2.plan.easier_weeks], ['2026-01-12', [2]])
  })

  test('decided in the next week: from that Monday when none of its days is done, else from the Monday after', async () => {
    await setup(h.db)
    await checkinRow(h.db, { options: [easier(2)] })
    now('2026-01-14T10:00:00Z')
    assert.equal((await view()).current.startsOn, '2026-01-12', 'Wednesday, nothing done this week')
    await apply([{ option: 'easier_week' }])
    assert.deepEqual([(await planOf(2)).from_week, await easierWeeksOf(2)], ['2026-01-12', [2]])

    await h.db.query('delete from plan_checkins')
    await checkinRow(h.db, { version: 2, options: [easier(3)] })
    await seedWorkout(h.db, '2026-01-12T08:00:00Z', [bench(), ohp(), dip()])
    now('2026-01-15T10:00:00Z')
    assert.equal((await view()).current.startsOn, '2026-01-19', 'Monday was done')
    await apply([{ option: 'easier_week' }])
    assert.deepEqual([(await planOf(3)).from_week, await easierWeeksOf(3)], ['2026-01-19', [2, 3]])
  })

  test('an easier week past the end of the plan is refused, and so is one more than half of the weeks', async () => {
    await setup(h.db)
    now('2026-02-28T10:00:00Z')
    await checkinRow(h.db, { week: '2026-02-23', options: [easier(9)] })
    const past = await apply([{ option: 'easier_week' }], '2026-02-23')
    assert.deepEqual([past.status, past.body.error], [409, 'Your plan ends before that week, so it has no week to make easier.'])
    await h.db.query('delete from plan_checkins')
    await h.db.query('delete from workout_plans')
      await putPlan(h.db, plan(THREE, { easier_weeks: [1, 2, 3, 4] }))
    now('2026-02-21T10:00:00Z')
    await checkinRow(h.db, { week: '2026-02-16', options: [easier(8)] })
    const many = await apply([{ option: 'easier_week' }], '2026-02-16')
    assert.deepEqual([many.status, many.body.error], [409, 'Your plan cannot have another easier week: it names more than half of the 8 weeks.'])
    assert.equal((await versions()).length, 1)
  })
})

describe('applying safely', () => {
  test('twice at once makes one version; then a second Apply or Keep is refused', async () => {
    await ready([NAMED[0]])
    const both = await Promise.all([apply([{ option: 'add_set:0-0' }]), apply([{ option: 'add_set:0-0' }])])
    assert.deepEqual(both.map((r) => r.status).sort(), [200, 409])
    assert.equal((await versions()).length, 2)
    const again = await apply([{ option: 'add_set:0-0' }])
    assert.deepEqual([again.status, again.body.error], [409, 'This check-in has already been decided. Reload the page.'])
    assert.equal((await keep()).status, 409)
    assert.equal((await versions()).length, 2)
  })

  test('after Keep, Apply is refused; Keep twice is refused; nothing changes', async () => {
    await ready([NAMED[0]])
    assert.equal((await keep()).status, 200)
    assert.equal((await keep()).status, 409)
    assert.equal((await apply([{ option: 'add_set:0-0' }])).status, 409)
    const [r] = await rows()
    assert.deepEqual([r.status, r.result.summary, (await versions()).length], ['kept', 'A good week.', 1])
    assert.deepEqual((await view()).last, { week: '2026-01-05', status: 'kept', text: 'You kept your plan after your check-in for the week of 5 Jan.' })
  })

  test('a plan that changed after the check-in is refused, and nothing is written', async () => {
    await ready([NAMED[0]])
    await putPlan(h.db, plan(), '2026-01-09T00:00:00Z')
    const r = await apply([{ option: 'add_set:0-0' }])
    assert.deepEqual([r.status, r.body.error], [409, 'Your plan changed after this check-in.'])
    assert.deepEqual([(await versions()).length, (await rows())[0].status], [2, 'ready'])
  })

  test('a plan saved while it is applied: the version is not written, and it says why', async () => {
    await ready([NAMED[0]])
    const c = await h.db.connect()
    await c.query('begin')
    await c.query('lock table workout_plans in exclusive mode')
    const going = apply([{ option: 'add_set:0-0' }])
    for (let k = 0; k < 100; k++) {
      if ((await c.query(`select 1 from pg_stat_activity where wait_event_type = 'Lock' and query like 'lock table workout_plans%'`)).rowCount) break
      await new Promise((r) => setTimeout(r, 30))
    }
    await c.query(`insert into workout_plans (version, plan, reason, created_at, written_at) values (2, $1, 'Saved', now(), now())`, [JSON.stringify(plan())])
    await c.query('commit')
    c.release()
    const r = await going
    assert.deepEqual([r.status, r.body.error], [409, 'Your plan changed after this check-in.'])
    assert.deepEqual([(await versions()).length, (await rows())[0].status], [2, 'ready'])
  })

  test('changes that break the limits together are refused, naming the day or the muscle, and nothing is written', async () => {
    await setup(h.db, { ...PERSON, sessionMinutes: '30' }, LONG_PUSH)
    now('2026-01-10T10:00:00Z')
    await checkinRow(h.db, { options: [addSet(0, 0, 4, 'Bench'), addSet(0, 1, 4, 'Press')] })
    const both = await apply([{ option: 'add_set:0-0' }, { option: 'add_set:0-1' }])
    assert.deepEqual([both.status, both.body.error], [400, 'Together these make Monday too long (about 35 minutes, you have 30). Untick one.'])
    assert.deepEqual([(await versions()).length, (await rows())[0].status], [1, 'ready'])
    assert.equal((await apply([{ option: 'add_set:0-0' }])).status, 200, 'one fits')
  })

  test('twenty hard sets are allowed, twenty-one are not', async () => {
    // Bench 10 and Incline 9: chest 19. A set more on one makes 20; on both 21. The day is long enough to hold them.
    const chest = plan([{ name: 'Push', weekday: 'mon', exercises: [{ ...EXERCISE.BENCH, sets: 10 }, { name: 'Incline Bench Press', exercise_id: 'B2', sets: 9, reps_min: 6, reps_max: 8 }] }, THREE[1], THREE[2]])
    await setup(h.db, { ...PERSON, sessionMinutes: '90' }, chest)
    now('2026-01-10T10:00:00Z')
    await checkinRow(h.db, { options: [addSet(0, 0, 10, 'Bench'), addSet(0, 1, 9, 'Incline')] })
    const both = await apply([{ option: 'add_set:0-0' }, { option: 'add_set:0-1' }])
    assert.deepEqual([both.status, both.body.error], [400, 'Together these give chest too many sets (21 a week, the most is 20). Untick one.'])
    assert.equal((await apply([{ option: 'add_set:0-1' }])).status, 200)
  })

  test('if the preference cannot be saved, the version is rolled back with it', async () => {
    await ready([NAMED[0], fewerDays(9)])
    const r = await apply([{ option: 'add_set:0-0' }, { option: 'fewer_days' }])
    assert.deepEqual([r.status, r.body.error], [400, 'Days a week: pick one of the options'])
    assert.deepEqual([(await versions()).length, (await rows())[0].status, (await h.get('/api/workouts/preferences')).answers.daysPerWeek], [1, 'ready', '3'])
  })

  test('what is ticked is checked: something chosen, one of the AI\'s picks, once, with an offered choice', async () => {
    const choices = [{ id: 'S2', title: 'Hack Squat' }]
    await ready([...NAMED, swap(2, 1, 'Lunge', choices)], plan(), { picks: [{ option: 'add_set:0-0' }, { option: 'swap:2-1', choice: 'S2' }] })
    const bad = async (chosen: unknown) => {
      const r = await apply(chosen)
      assert.equal(r.status, 400, JSON.stringify(chosen))
      return r.body.error
    }
    assert.equal(await bad(undefined), 'Choose at least one change, or keep the plan.')
    assert.equal(await bad([]), 'Choose at least one change, or keep the plan.')
    assert.equal(await bad('add_set:0-0'), 'Choose at least one change, or keep the plan.')
    assert.equal(await bad([{ option: 'nope' }]), 'That change is not part of this check-in.')
    assert.equal(await bad([null]), 'That change is not part of this check-in.')
    assert.equal(await bad([{ option: 'remove_set:1-1' }]), 'That change is not part of this check-in.', 'the AI did not pick it')
    assert.equal(await bad([{ option: 'add_set:0-0' }, { option: 'add_set:0-0' }]), 'You chose a change twice.')
    assert.equal(await bad([{ option: 'swap:2-1', choice: 'B2' }]), 'That exercise is not one of the choices.')
    assert.equal(await bad([{ option: 'add_set:0-0', choice: 'S2' }]), 'Bench Press (Barbell): 3 → 4 sets has nothing to choose.')
    assert.deepEqual([(await versions()).length, (await rows())[0].status], [1, 'ready'])
  })

  test('a check-in that is not there, or a week that is not a Monday, is not found', async () => {
    await ready([NAMED[0]])
    for (const week of ['2026-01-12', '2026-01-06', 'nonsense', '2026-02-30']) {
      for (const [name, r] of [['apply', await apply([{ option: 'add_set:0-0' }], week)], ['keep', await keep(week)]] as const) assert.equal(r.status, 404, `${name} ${week}`)
    }
    assert.equal((await keep('2026-01-12')).body.error, 'Check-in not found.')
  })
})

describe('what the week looked like', () => {
  /** Three weeks of the plan with a stalled bench, a skipped press, dips at the top, long pushes, soreness and a sore knee. */
  async function busyThree() {
    await setup(h.db)
    for (const day of ['2025-11-17', '2025-12-01', '2025-12-29']) await seedWorkout(h.db, `${day}T08:00:00Z`, [bench()], 60, 'Push')
    for (const monday of ['2026-01-05', '2026-01-12', '2026-01-19']) await week(h.db, monday, { push: [bench(), dip(12)], minutes: 80 })
    await h.db.query(`update workouts set duration_s = 3600 where title <> 'push'`)
    now('2026-01-23T20:00:00Z')
    const legs = (await h.db.query(`select source_id, ext_id from workouts where title = 'legs' order by start_at desc limit 1`)).rows[0]
    const sore = await h.call('/api/workouts/pain/check', 'POST', { source_id: legs.source_id, workout_id: legs.ext_id, pain: true, soreness: 'a_lot', joints: [{ joint: 'knee', score: 5, exercises: ['S1'], since: 'new' }] })
    assert.equal(sore.status, 200, sore.text)
    now('2026-01-24T10:00:00Z')
  }

  test('findings and options come from the plan, the history and the pain notes, most important first', async () => {
    await busyThree()
    await turnOn()
    await sync()
    const [r] = await rows()
    assert.equal(r.week, '2026-01-19')
    assert.deepEqual(r.options.map((o: any) => o.id), ['easier_week', 'swap:2-0', 'remove_set:0-2', 'remove_set:0-1', 'remove_set:0-0', 'swap:0-0', 'swap:0-1', 'swap:0-2', 'more_reps:0-2'])
    const f: string[] = r.findings.lines
    for (const line of [
      'You did 3 of 3 workouts.',
      'The week before, you did 3 of 3 workouts.',
      'Bench Press (Barbell): your best estimated one-rep max is 76 kg over the last 4 weeks, not above 76 kg before.',
      'Overhead Press: you skipped it in 3 of the last 3 weeks you did Push.',
      'Dip: you reached 12 reps or more on every set, the top of its range.',
      'Your muscles were very sore after a workout this week.',
      'Knee pain, new, 5 out of 10 (Squat (Barbell)).',
      'Push took about 80 minutes, and you have 60.',
      'It is 3 weeks since the plan started.',
    ]) assert.ok(f.includes(line), `${line}\n${f.join('\n')}`)
    const o = Object.fromEntries(r.options.map((x: any) => [x.id, x]))
    // The weights rose after each week, so the bench and others that stayed put were below target: a third of the judged.
    assert.equal(o['easier_week'].why, '3 of 6 exercises below target, your muscles were very sore and you have a pain that is still there, so an easier week fits.')
    assert.deepEqual(o['swap:2-0'].choices, [{ id: 'S3', title: 'Goblet Squat' }, { id: 'S2', title: 'Hack Squat' }])
    assert.equal(o['swap:2-0'].why, 'You have a pain of 5 out of 10 on Squat (Barbell).')
    assert.deepEqual(o['swap:0-1'].choices, [{ id: 'O2', title: 'Dumbbell Shoulder Press' }])
    assert.deepEqual(o['swap:0-2'].choices.map((c: any) => c.title), ['Assisted Dip', 'Triceps Pushdown'], 'any kind of work for a bodyweight exercise at the top')
    assert.deepEqual(o['swap:0-0'].choices.map((c: any) => c.title), ['Close Grip Bench Press', 'Incline Bench Press'])
    assert.deepEqual([o['more_reps:0-2'].before, o['more_reps:0-2'].after], [{ reps_min: 8, reps_max: 12 }, { reps_min: 10, reps_max: 14 }])
  })

  test('a version made by last week\'s check-in does not hide what was skipped or ran long before it', async () => {
    await busyThree()
    // Another day order and an extra day: the days are found by name.
    await putPlan(h.db, plan([THREE[2], THREE[0], THREE[1], { name: 'Arms', exercises: [EXERCISE.CURL] }]), '2026-01-18T20:00:00Z')
    await turnOn()
    now('2026-01-25T19:00:00Z')
    await sync()
    const [r] = await rows()
    assert.equal(r.version, 2)
    for (const line of ['Overhead Press: you skipped it in 3 of the last 3 weeks you did Push.', 'Push took about 80 minutes, and you have 60.']) assert.ok(r.findings.lines.includes(line), r.findings.lines.join('|'))
  })

  test('nothing is added while soreness is a lot, and the sore knee is in the notes the AI gets', async () => {
    await busyThree()
    await turnOn()
    await sync()
    const { prompt } = (await jobs())[0].request
    assert.equal(prompt.includes('add_set'), false)
    assert.match(prompt, /## PAIN NOTES\n\[".*[Kk]nee/)
  })

  test('a beginner plan stalls after two weight cuts in 4 weeks, not by strength', async () => {
    await setup(h.db, { ...PERSON, daysPerWeek: '2', experience: 'new' }, plan([{ name: 'Push', weekday: 'mon', exercises: [EXERCISE.BENCH] }], { plan_type: 'beginner' }))
    for (const monday of ['2026-01-05', '2026-01-12', '2026-01-19', '2026-01-26']) await seedWorkout(h.db, `${monday}T08:00:00Z`, [bench(3, 4, monday < '2026-01-19' ? 60 : 55)], 60, 'push')
    now('2026-01-31T10:00:00Z')
    await turnOn()
    await h.db.query(`update settings set value = '{"enabled": true, "since": "2026-01-05"}' where key = 'checkin'`)
    await sync()
    const [r] = await rows()
    assert.equal(r.week, '2026-01-26')
    assert.deepEqual(r.options.map((o: any) => o.id), ['swap:0-0'])
    assert.ok(r.findings.lines.includes('Bench Press (Barbell): your weight went down 2 times after missed workouts in the last 4 weeks.'), r.findings.lines.join('|'))
  })

  test('weight cuts are counted across plan versions, each only while it was in force', async () => {
    const beginner = (kg: number) => plan([{ name: 'Push', weekday: 'mon', exercises: [{ ...EXERCISE.BENCH, weight_kg: kg }] }], { plan_type: 'beginner' })
    await setup(h.db, { ...PERSON, daysPerWeek: '2', experience: 'new' }, beginner(60))
    // Two misses at 60 under version 1. The two at 55 are split over versions 2 and 3, so neither counts them as a cut.
    for (const monday of ['2026-01-05', '2026-01-12', '2026-01-19', '2026-01-26']) await seedWorkout(h.db, `${monday}T08:00:00Z`, [bench(3, 4, monday < '2026-01-19' ? 60 : 55)], 60, 'push')
    await putPlan(h.db, beginner(55), '2026-01-18T20:00:00Z')
    // One accepted at the end, for next week, has taken nothing over yet; but then no check-in is due, so it starts this week.
    await putPlan(h.db, beginner(50), '2026-01-26T07:00:00Z')
    await h.db.query(`alter table workout_plans disable trigger user`)
    await h.db.query(`update workout_plans set from_week = '2026-01-26' where version = 3`)
    await h.db.query(`alter table workout_plans enable trigger user`)
    now('2026-01-31T10:00:00Z')
    await turnOn()
    await sync()
    assert.equal((await rows())[0].findings.lines.some((l: string) => l.includes('went down')), false)
    // Without version 3, the second cut is version 2's.
    await h.db.query(`alter table workout_plans disable trigger user`)
    await h.db.query(`delete from workout_plans where version = 3`)
    await h.db.query(`delete from plan_checkins`)
    await sync()
    assert.ok((await rows())[0].findings.lines.includes('Bench Press (Barbell): your weight went down 2 times after missed workouts in the last 4 weeks.'), (await rows())[0].findings.lines.join('|'))
  })

  test('a set added for a muscle in the last 14 days stops another for it: 14 days back is in, 15 is out', async () => {
    const decided = async (at: string) => {
      await h.db.query('delete from plan_checkins where week = $1', ['2025-12-29'])
      await h.db.query(`insert into plan_checkins (week, version, status, findings, options, chosen, decided_at) values ('2025-12-29', 1, 'applied', '{"finished":false,"lines":[]}', $1, '[{"option":"add_set:0-2"}]', $2)`, [JSON.stringify([addSet(0, 2, 3, 'Press')]), at])
    }
    await stalledWeek()
    await turnOn()
    const ids = async () => {
      await h.db.query(`delete from plan_checkins where week = '2026-01-05'`)
      await h.db.query(`delete from ai_jobs`)
      await runCheckin(h.db)
      return (await rows()).find((r) => r.week === '2026-01-05').options.map((o: any) => o.id)
    }
    // The set was added for chest ('add_set' of the helper says chest); the stalled bench is chest.
    await decided('2025-12-27T00:00:00Z')
    assert.deepEqual(await ids(), ['swap:0-0'], '14 days ago: Saturday the 10th, the 27th')
    await decided('2025-12-26T23:59:00Z')
    assert.deepEqual(await ids(), ['swap:0-0', 'add_set:0-0'], 'a minute earlier it is out')
  })
})

describe('when it is made', () => {
  const weeks = async () => (await rows()).map((r) => r.week)
  const at = async (iso: string) => {
    now(iso)
    await sync()
  }

  test('a time zone far from UTC decides Sunday 18:00 by the person\'s clock', async () => {
    await setup(h.db)
    await setSetting(h.db, 'timezone', 'Pacific/Kiritimati')
    await week(h.db, '2026-01-05', { skip: ['legs'] })
    now('2026-01-05T00:00:00Z')
    await turnOn()
    await at('2026-01-11T03:59:00Z')
    assert.deepEqual(await weeks(), [], '17:59 on Sunday there, and Saturday evening in UTC')
    await at('2026-01-11T04:00:00Z')
    assert.deepEqual(await weeks(), ['2026-01-05'])
  })

  test('a day with no weekday waits for Sunday evening', async () => {
    await setup(h.db, PERSON, plan([THREE[0], THREE[1], { name: 'Anytime', exercises: [EXERCISE.SQUAT, EXERCISE.LUNGE] }]))
    await week(h.db, '2026-01-05', { skip: ['legs'] })
    now('2026-01-05T08:00:00Z')
    await turnOn()
    await at('2026-01-10T20:00:00Z')
    await at('2026-01-11T17:59:00Z')
    assert.deepEqual(await weeks(), [])
    await at('2026-01-11T18:00:00Z')
    assert.deepEqual(await weeks(), ['2026-01-05'])
  })

  test('Saturday with every day done is due; a plan that started mid-week counts only its own days', async () => {
    await setup(h.db, PERSON, plan(THREE, { starts_on: '2026-01-07' }))
    await week(h.db, '2026-01-05', { skip: ['legs'] })
    now('2026-01-05T08:00:00Z')
    await turnOn()
    await at('2026-01-09T07:00:00Z')
    assert.deepEqual(await weeks(), [], 'Friday morning: the legs day is still to do')
    await seedWorkout(h.db, '2026-01-09T08:00:00Z', [squat(), lunge()], 60, 'legs')
    await at('2026-01-09T20:00:00Z')
    assert.deepEqual(await weeks(), ['2026-01-05'])
    assert.equal((await rows())[0].findings.lines[0], 'You did 2 of 2 workouts.')
  })

  test('last week is caught up on Monday to Wednesday, not from Thursday, and not before it was turned on', async () => {
    await setup(h.db)
    await week(h.db, '2026-01-05', { skip: ['legs'] })
    now('2026-01-06T08:00:00Z')
    await turnOn()
    await at('2026-01-11T12:00:00Z')
    assert.deepEqual(await weeks(), [], 'Sunday at noon: not yet')
    await at('2026-01-15T08:00:00Z')
    assert.deepEqual(await weeks(), [], 'Thursday: too late')
    await at('2026-01-14T23:59:00Z')
    assert.deepEqual(await weeks(), ['2026-01-05'], 'Wednesday: the server was off over the weekend')
  })

  test('on Monday: the week before the feature was turned on is not checked', async () => {
    await setup(h.db)
    await week(h.db, '2026-01-05')
    now('2026-01-12T08:00:00Z')
    await turnOn()
    await at('2026-01-12T10:00:00Z')
    assert.deepEqual(await weeks(), [])
  })

  test('the plan\'s last week says the plan is finished, with no AI; so does an ended plan caught up on Monday', async () => {
    await setup(h.db, PERSON, plan(THREE, { weeks: 2 }))
    await week(h.db, '2026-01-05')
    await week(h.db, '2026-01-12')
    now('2026-01-05T08:00:00Z')
    await turnOn()
    await at('2026-01-10T10:00:00Z')
    assert.equal((await rows())[0].findings.finished, false, 'week 1 of 2')
    await keep('2026-01-05')
    await at('2026-01-17T10:00:00Z')
    const [, last] = await rows()
    assert.deepEqual([last.week, last.status, last.options, last.findings.finished], ['2026-01-12', 'ready', [], true])
    assert.equal(last.result.summary, 'You did 3 of 3 workouts in the last week. Your plan is finished. Make a new plan to keep going.')
    assert.equal((await jobs()).length, 0)
    const v = await view()
    assert.deepEqual([v.current.finished, v.current.status, v.current.changes], [true, 'ready', []])
    assert.equal((await keep('2026-01-12')).status, 200)

    await h.db.query(`delete from plan_checkins where week = '2026-01-12'`)
    await at('2026-01-19T08:00:00Z')
    assert.deepEqual((await rows()).map((r) => [r.week, r.findings.finished]), [['2026-01-05', false], ['2026-01-12', true]])
    await at('2026-01-26T08:00:00Z')
    assert.equal((await rows()).length, 2, 'the plan has ended: nothing newer to check')
  })

  test('with no plan, or when the newest plan is not the one in force that week, nothing is made', async () => {
    await turnOn()
    await at('2026-01-10T10:00:00Z')
    assert.deepEqual(await weeks(), [])
    await setup(h.db)
    await week(h.db, '2026-01-05')
    now('2026-01-10T10:00:00Z')
    // A newer version that starts next week: this week still runs the version before it.
    await h.db.query(`insert into workout_plans (version, plan, reason, created_at, written_at, from_week) values (2, $1, 'Later', '2026-01-09T00:00:00Z', '2026-01-09T00:00:00Z', '2026-01-12')`, [JSON.stringify(plan())])
    await at('2026-01-10T11:00:00Z')
    assert.deepEqual(await weeks(), [])
  })
})

describe('its life', () => {
  test('a check-in nobody decided is dropped at the end of the week after its week, and its job with it', async () => {
    await setup(h.db)
    now('2026-01-18T10:00:00Z')
    await waiting([addSet(0, 0, 3)])
    assert.equal((await view()).current.status, 'waiting')
    now('2026-01-19T00:00:00Z')
    const v = await view()
    assert.equal(v.current, null)
    assert.deepEqual([(await rows())[0].status, (await jobs())[0].status], ['expired', 'cancelled'])
  })

  test('a new week\'s check-in expires the one still open, and the queue takes the new job', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    await answer(GOOD)
    assert.equal((await view()).current.status, 'ready')
    await week(h.db, '2026-01-12')
    now('2026-01-17T10:00:00Z')
    await sync()
    const all = await rows()
    assert.deepEqual(all.map((r) => [r.week, r.status === 'expired' ? 'expired' : 'open']), [['2026-01-05', 'expired'], ['2026-01-12', 'open']])
    assert.deepEqual((await jobs()).map((j) => [j.ref, j.status]), [['2026-01-05', 'cancelled'], ['2026-01-12', 'waiting']])
    assert.equal((await view()).current.week, '2026-01-12')
    assert.equal((await apply([{ option: 'add_set:0-0' }])).status, 409, 'the old one can no longer be applied')
  })

  test('turning it off stops a check-in that is waiting or being written, and leaves one that is ready', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const job = (await claimJob(h.db, 'test'))!
    assert.equal((await post('/disable')).status, 200)
    assert.deepEqual([(await rows())[0].status, (await jobs())[0].status], ['expired', 'cancelled'])
    assert.equal(await finishJob(h.db, job.id, job.claim, { output: GOOD }, JOB_HANDLERS), false, 'a late answer is ignored')
    assert.equal((await view()).current, null)

    await h.db.query('delete from plan_checkins')
    await h.db.query('delete from ai_jobs')
    await turnOn()
    await sync()
    await answer(GOOD)
    await post('/disable')
    const v = await view()
    assert.deepEqual([v.enabled, v.current.status], [false, 'ready'])
    assert.equal((await apply([{ option: 'add_set:0-0' }])).status, 200, 'it can still be decided')
  })

  test('Keep the plan settles the job: a ready answer, or a failed one', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    await answer(GOOD)
    assert.equal((await keep()).status, 200)
    assert.deepEqual([(await rows())[0].status, (await jobs())[0].status, (await rows())[0].result.picks.length], ['kept', 'discarded', 1])
    await h.db.query('delete from plan_checkins')
    await runCheckin(h.db)
    const job = (await claimJob(h.db, 'test'))!
    await finishJob(h.db, job.id, job.claim, { error: 'Broke.' }, JOB_HANDLERS)
    assert.equal((await keep()).status, 200)
    assert.deepEqual([(await rows())[0].status, (await rows())[0].result, (await jobs())[1].status], ['kept', null, 'discarded'])
  })

  test('Keep while it is being written is refused', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    const r = await keep()
    assert.deepEqual([r.status, r.body.error], [409, 'This check-in has already been decided. Reload the page.'])
  })

  test('a plan draft and a check-in can wait together, and the helper is given the older job first', async () => {
    await stalledWeek()
    await turnOn()
    await sync()
    await enqueueJob(h.db, 'plan', { note: 'later', basedOn: null, request: REQUEST })
    assert.deepEqual((await claimJob(h.db, 'a'))!.prompt.includes('add_set'), true, 'the check-in is older')
    assert.equal((await claimJob(h.db, 'b'))!.prompt, REQUEST.prompt)
    assert.equal(await claimJob(h.db, 'c'), null)

    await h.db.query('delete from plan_checkins')
    await h.db.query('delete from ai_jobs')
    await enqueueJob(h.db, 'plan', { note: 'first', basedOn: null, request: REQUEST })
    await runCheckin(h.db)
    assert.equal((await claimJob(h.db, 'a'))!.prompt, REQUEST.prompt)
    assert.ok((await claimJob(h.db, 'b'))!.prompt.includes('add_set'))
  })

  test('a check-in job already waiting for another week leaves this one failed, with Try again', async () => {
    await stalledWeek()
    await turnOn()
    await enqueueJob(h.db, 'checkin', { note: '', basedOn: 1, request: REQUEST, ref: '2025-12-29' })
    await sync()
    const v = await view()
    assert.deepEqual([v.current.status, v.current.error], ['failed', 'Another check-in is still being written. Try again in a moment.'])
    assert.equal((await post('/retry')).status, 409)
    await h.db.query(`update ai_jobs set status = 'cancelled', request = null`)
    assert.equal((await post('/retry')).status, 200)
    assert.equal((await view()).current.status, 'waiting')
  })
})

describe('Check in now', () => {
  test('is offered when it is on, at most one day is still to come, and the week has none; and makes it', async () => {
    await setup(h.db)
    await stalledBench(h.db)
    now('2026-01-07T20:00:00Z')
    assert.equal((await post('/now')).status, 409, 'off')
    await turnOn()
    assert.equal((await view()).canStartNow, false, 'nothing done yet')
    assert.equal((await post('/now')).body.error, 'There is no check-in to start now: it needs at most one workout left in your week, and there is one check-in a week.')
    await week(h.db, '2026-01-05', { skip: ['pull', 'legs'] })
    assert.deepEqual([(await view()).canStartNow, (await post('/now')).status], [false, 409], 'two days are still to come')
    now('2026-01-08T20:00:00Z')
    const v = await view()
    assert.deepEqual([v.canStartNow, v.current], [true, null], 'Wednesday was missed, only Friday is to come')
    const r = await post('/now')
    assert.equal(r.status, 200)
    assert.deepEqual([r.body.current.week, r.body.current.status, r.body.canStartNow], ['2026-01-05', 'waiting', false])
    assert.equal((await post('/now')).status, 409, 'one a week')
    const [row_] = await rows()
    assert.equal(row_.findings.lines[0], 'You did 1 of 2 workouts.', 'Friday is not missed yet')
  })

  test('is not offered before the plan starts, or after it ends', async () => {
    await setup(h.db)
    await turnOn()
    for (const when of ['2026-01-03T10:00:00Z', '2026-03-10T10:00:00Z']) {
      now(when)
      assert.deepEqual([(await view()).canStartNow, (await post('/now')).status], [false, 409], when)
    }
  })
})

describe('the plan page and the sync', () => {
  test('a plan page with an easier week from a check-in has no complaint, even with easier weeks switched off', async () => {
    await ready([easierWeek(2)])
    await h.get('/api/workouts/preferences')
    await h.call('/api/workouts/preferences/deloads', 'PUT', { value: false })
    await apply([{ option: 'easier_week' }])
    assert.deepEqual((await h.get('/api/workouts/plan')).mismatches, [])
  })

  test('the checks are not on the public MCP port, and a page from another site is refused', async () => {
    await ready([NAMED[0]])
    for (const path of ['/api/workouts/checkin', '/api/workouts/checkin/enable', '/api/workouts/checkin/2026-01-05/apply', '/api/workouts/checkin/2026-01-05/keep']) {
      const r = await fetch(h.mcpBase + path, { method: path.endsWith('checkin') ? 'GET' : 'POST', headers: { 'content-type': 'application/json' }, body: path.endsWith('checkin') ? undefined : '{}' })
      assert.equal(r.status, 404, path)
      if (path.endsWith('checkin')) continue
      assert.equal((await post(path.replace('/api/workouts/checkin', ''), {}, { origin: 'https://evil.example' })).status, 403, path)
    }
    assert.equal((await rows())[0].status, 'ready')
  })
})

describe('an older database', () => {
  test('whose job queue allows only plan jobs is upgraded, and again without harm', async () => {
    const url = (h.db as unknown as { options: { connectionString: string } }).options.connectionString
    await h.db.query('alter table ai_jobs drop constraint ai_jobs_kind_check')
    await h.db.query(`alter table ai_jobs add constraint ai_jobs_kind_check check (kind in ('plan'))`)
    await h.db.query('alter table ai_jobs drop column ref')
    await assert.rejects(h.db.query(`insert into ai_jobs (kind) values ('checkin')`), /ai_jobs_kind_check/)
    for (let round = 0; round < 2; round++) {
      const db = await openDb(url)
      await db.end()
    }
    const def = (await h.db.query(`select pg_get_constraintdef(oid) as def from pg_constraint where conname = 'ai_jobs_kind_check'`)).rows
    assert.equal(def.length, 1)
    assert.match(def[0].def, /plan.*checkin/)
    await h.db.query(`insert into ai_jobs (kind, ref) values ('checkin', '2026-01-05')`)
    assert.equal((await h.db.query(`select count(*)::int as n from ai_jobs where kind = 'checkin'`)).rows[0].n, 1)
  })
})

describe('what the data does not have', () => {
  test('a check-in row whose job was never queued offers Try again, instead of waiting for ever', async () => {
    await setup(h.db)
    now('2026-01-10T10:00:00Z')
    await checkinRow(h.db, { status: 'waiting', options: [addSet(0, 0, 3)] })
    await h.db.query(`update plan_checkins set result = null`)
    const { current } = await view()
    assert.deepEqual([current.status, current.error], ['failed', 'The check-in was interrupted. Try again.'])
    await post('/enable')
    assert.equal((await post('/disable')).status, 200)
    assert.equal((await rows())[0].status, 'waiting', 'nothing to cancel')
    assert.equal((await post('/retry')).status, 200)
    assert.equal((await view()).current.status, 'waiting')
  })

  test('with no goal, days a week or equipment in the preferences it still works', async () => {
    await setup(h.db, { sessionMinutes: '60' })
    await stalledBench(h.db)
    await week(h.db, '2026-01-05')
    now('2026-01-10T10:00:00Z')
    await turnOn()
    await sync()
    assert.deepEqual((await rows())[0].options.map((o: any) => o.id), ['swap:0-0', 'add_set:0-0'])
  })

  test('an exercise with no Hevy id, or one Hevy does not list, can be skipped but has nothing to swap to', async () => {
    const extra = [{ name: 'Cable Crossover', sets: 3, reps_min: 10, reps_max: 12 }, { name: 'Mystery', exercise_id: 'ZZ', sets: 3, reps_min: 10, reps_max: 12 }]
    await setup(h.db, PERSON, plan([{ ...THREE[0], exercises: [...THREE[0].exercises, ...extra] }, THREE[1], THREE[2]]))
    await week(h.db, '2026-01-05')
    await week(h.db, '2026-01-12')
    now('2026-01-17T10:00:00Z')
    await turnOn()
    await h.db.query(`update settings set value = '{"enabled": true, "since": "2026-01-05"}' where key = 'checkin'`)
    await sync()
    const [r] = await rows()
    assert.equal(r.week, '2026-01-12')
    assert.ok(r.findings.lines.includes('Cable Crossover: you skipped it in 2 of the last 3 weeks you did Push.'))
    assert.ok(r.findings.lines.includes('Mystery: you skipped it in 2 of the last 3 weeks you did Push.'))
    assert.deepEqual(r.options, [], 'nothing to pick from')
  })

  test('a set added for an exercise with no known muscle does not stop one for another', async () => {
    await stalledWeek()
    await turnOn()
    await h.db.query(`insert into plan_checkins (week, version, status, findings, options, chosen, decided_at) values ('2025-12-29', 1, 'applied', '{"finished":false,"lines":[]}', $1, '[{"option":"add_set:0-0"}]', now())`, [JSON.stringify([option('add_set:0-0', { name: 'Odd' })])])
    await sync()
    assert.deepEqual((await rows())[1].options.map((o: any) => o.id), ['swap:0-0', 'add_set:0-0'])
  })

  test('a limit broken on a day with no weekday names the day', async () => {
    const anytime = plan([{ name: 'Push', exercises: [{ ...EXERCISE.BENCH, sets: 4 }, { ...EXERCISE.OHP, sets: 4 }, EXERCISE.DIP] }, THREE[1], THREE[2]])
    await setup(h.db, { ...PERSON, sessionMinutes: '30' }, anytime)
    now('2026-01-10T10:00:00Z')
    await checkinRow(h.db, { options: [addSet(0, 0, 4, 'Bench'), addSet(0, 1, 4, 'Press')] })
    assert.equal((await apply([{ option: 'add_set:0-0' }, { option: 'add_set:0-1' }])).body.error, 'Together these make Push too long (about 35 minutes, you have 30). Untick one.')
  })

  test('a swap that brings a muscle the plan did not train, and a weight too small to load, are fine', async () => {
    await ready([swap(2, 1, 'Lunge', [{ id: 'F1', title: 'Calf Raise' }]), swap(1, 1, 'Biceps Curl', [{ id: 'S3', title: 'Goblet Squat' }])])
    await seedWorkout(h.db, '2026-01-03T08:00:00Z', [{ id: 'S3', title: 'Goblet Squat', sets: [[8, 1], [8, 1]] }])
    assert.equal((await apply([{ option: 'swap:2-1' }, { option: 'swap:1-1' }])).status, 200)
    const v2 = await planOf(2)
    assert.deepEqual([v2.plan.days[2].exercises[1].name, v2.plan.days[1].exercises[1]], ['Calf Raise', { name: 'Goblet Squat', exercise_id: 'S3', sets: 2, reps_min: 10, reps_max: 12 }])
  })

  test('a write that fails after the checks leaves no version and the check-in ready', async () => {
    await ready([NAMED[0]])
    await h.db.query(`create function boom() returns trigger language plpgsql as $$ begin raise exception 'boom'; end $$`)
    await h.db.query(`create trigger boom before insert on workout_plans for each row execute function boom()`)
    mock.method(console, 'error', () => {})
    const r = await apply([{ option: 'add_set:0-0' }])
    assert.equal(r.status, 500)
    assert.deepEqual([(await versions()).length, (await rows())[0].status, (await rows())[0].chosen], [1, 'ready', null])
  })

  test('a job queue that is broken fails the run, which the sync only logs', async () => {
    await stalledWeek()
    await turnOn()
    await h.db.query('alter table ai_jobs rename to ai_jobs_gone')
    mock.method(console, 'error', () => {})
    await assert.rejects(runCheckin(h.db), /ai_jobs/)
    await h.db.query('alter table ai_jobs_gone rename to ai_jobs')
  })

  test('work done lighter after a pain choice does not count in a stall', async () => {
    await setup(h.db)
    for (const day of ['2025-11-17', '2025-12-01', '2025-12-15', '2025-12-22', '2025-12-29']) await seedWorkout(h.db, `${day}T08:00:00Z`, [squat()], 60, 'legs')
    await week(h.db, '2026-01-05')
    now('2026-01-09T20:00:00Z')
    const legs = (await h.db.query(`select source_id, ext_id from workouts where title = 'legs' order by start_at desc limit 1`)).rows[0]
    const sore = await h.call('/api/workouts/pain/check', 'POST', { source_id: legs.source_id, workout_id: legs.ext_id, pain: true, soreness: 'none', joints: [{ joint: 'knee', score: 5, exercises: ['S1'], since: 'new' }] })
    assert.equal(sore.status, 200, sore.text)
    const episode = (await h.get('/api/workouts/pain')).joints[0].episodeId
    assert.equal((await h.call('/api/workouts/pain/choices', 'POST', { episode_id: episode, exercise_key: 'S1', kind: 'lighter' })).status, 200)
    await week(h.db, '2026-01-12', { legs: [{ id: 'S1', title: 'Squat (Barbell)', sets: [[5, 80], [5, 80], [5, 80]] }, lunge()] })
    now('2026-01-17T10:00:00Z')
    await turnOn()
    await sync()
    const stalledLine = (list: any[]) => list.find((r) => r.week === '2026-01-12').findings.lines.some((l: string) => l.startsWith('Squat (Barbell): your best estimated'))
    assert.equal(stalledLine(await rows()), false, 'the lighter workout is left out: 3 workouts, not 4')
    await h.db.query('update pain_choices set undone = true')
    await h.db.query('delete from plan_checkins')
    await h.db.query('delete from ai_jobs')
    await sync()
    assert.equal(stalledLine(await rows()), true, 'counted when it was not done under a choice')
  })
})
