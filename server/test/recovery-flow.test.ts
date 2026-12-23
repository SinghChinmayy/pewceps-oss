import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
import { gatherInput } from '../src/workouts/checkin-facts.js'
import { load } from '../src/workouts/progress.js'
import { recoveryInput } from '../src/workouts/recovery-facts.js'
import { pushIdle } from '../src/workouts/routine-push.js'
import { doneExercise, harness, hevyWorkout, mcpConnect, mcpSignIn, template } from './helpers.js'
import { BENCH, kit, plan, ROW, THREE, TODAY } from './recovery-helpers.js'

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

const clock = (stamp: string) => {
  mock.timers.reset()
  mock.timers.enable({ apis: ['Date'], now: Date.parse(`${stamp}Z`) })
}
const recovery = () => h.get('/api/workouts/recovery')
const progress = (week?: string) => h.get(`/api/workouts/progress${week ? `?week=${week}` : ''}`)
const answer = (body: object) => h.call('/api/workouts/recovery/answer', 'POST', body)
const undo = (day: unknown = TODAY) => h.call('/api/workouts/recovery/undo', 'POST', { day })
const yes = (choice = 'easier', over: object = {}) => answer({ day: TODAY, version: 1, index: 1, choice, ...over })
const error = (r: { text: string }) => JSON.parse(r.text).error
const stored = async () => (await h.db.query(`select to_char(day, 'YYYY-MM-DD') as day, version, day_index, choice, score, created_at from recovery_answers order by day`)).rows
/** The Pull day of the week of the 12th. */
const pull = async (week = '2026-01-12') => (await progress(week)).days[1]
const lift = (id: string, start: string, exercises: [string, string, [number | null, number | null, string?][]][], title = 'Pull') => hevyWorkout(id, start, title, exercises.map(([tid, name, sets]) => doneExercise(tid, name, sets)))
const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
const fine = async (today = TODAY) => {
  const s = await k.sources()
  await k.usual(s, today)
  await k.night(s, today, 7, 55)
}
/** A low score, the plan, and the clock on Wednesday morning. */
async function start(p: object = plan(), at = `${TODAY}T10:00:00`) {
  clock(at)
  await k.putPlan(p)
  await k.low(at.slice(0, 10))
}

describe('the question', () => {
  test('is asked when the score is low, nothing was done today and the next workout is today\'s', async () => {
    await start()
    const r = await recovery()
    assert.deepEqual([r.level, r.hasPlan, r.question, r.answer], ['low', true, { version: 1, index: 1, name: 'Pull', easierWeek: false }, null])
  })

  test('a score that is not low switches it off', async () => {
    await fine()
    clock(`${TODAY}T10:00:00`)
    await k.putPlan()
    const normal = await recovery()
    assert.deepEqual([normal.level, normal.question], ['normal', null])
  })

  test('a workout done today (any Hevy workout) switches it off', async () => {
    await start()
    await k.putWorkout(lift('early', `${TODAY}T07:00:00Z`, [['X1', 'Something else', [[10, 20]]]]))
    const r = await recovery()
    assert.deepEqual([r.level, r.question], ['low', null])
  })

  test('a workout of another day does not', async () => {
    await start()
    await k.putWorkout(lift('yesterday', '2026-01-13T07:00:00Z', [['X1', 'Something else', [[10, 20]]]]))
    assert.equal((await recovery()).question?.name, 'Pull')
  })

  test('the next workout tomorrow, or next week, is not asked about', async () => {
    await start(plan(), '2026-01-13T10:00:00')
    const tomorrow = await recovery()
    assert.deepEqual([tomorrow.level, tomorrow.question], ['low', null])
    clock('2026-01-17T10:00:00')
    await k.low('2026-01-17')
    const saturday = await recovery()
    assert.deepEqual([saturday.level, saturday.question], ['low', null], 'every day of this week has passed: the next one is Monday')
  })

  test('a day with no weekday can be done any day: it is asked about, and the dated days come before it', async () => {
    await start(plan([{ name: 'A', exercises: [BENCH] }, { name: 'B', exercises: [ROW] }]))
    assert.deepEqual((await recovery()).question, { version: 1, index: 0, name: 'A', easierWeek: false })
    await h.db.query('delete from workout_plans')
    k.resetVersions()
    await k.putPlan(plan([{ name: 'A', exercises: [BENCH] }, { name: 'B', weekday: 'thu', exercises: [ROW] }]))
    assert.equal((await recovery()).question, null, 'Thursday comes first')
    await h.db.query('delete from workout_plans')
    k.resetVersions()
    await k.putPlan(plan([{ name: 'A', exercises: [BENCH] }, { name: 'B', weekday: 'wed', exercises: [ROW] }]))
    assert.deepEqual((await recovery()).question, { version: 1, index: 1, name: 'B', easierWeek: false }, 'dated today')
  })

  test('no plan, a plan that has not started or has ended: the score, and no question', async () => {
    await start(plan(), `${TODAY}T10:00:00`)
    await h.db.query('delete from workout_plans')
    k.resetVersions()
    const none = await recovery()
    assert.deepEqual([none.hasPlan, none.level, none.question, none.answer], [false, 'low', null, null])
    await k.putPlan(plan(THREE, { starts_on: '2026-02-02' }))
    assert.equal((await recovery()).question, null, 'not started')
    await h.db.query('delete from workout_plans')
    k.resetVersions()
    await k.putPlan(plan(THREE, { weeks: 1 }))
    assert.equal((await recovery()).question, null, 'ended')
  })
})

describe('answering', () => {
  test('a yes stores the day, the plan day and the score; the question goes and the answer shows', async () => {
    await start()
    const r = await yes('easier')
    assert.equal(r.status, 200, r.text)
    assert.deepEqual((await stored()).map((x) => [x.day, x.version, x.day_index, x.choice, x.score, x.created_at.toISOString()]), [[TODAY, 1, 1, 'easier', 6, `${TODAY}T10:00:00.000Z`]])
    assert.deepEqual(await h.get('/api/workouts/recovery').then((v) => [v.question, v.answer]), [null, { choice: 'easier', name: 'Pull', canUndo: true }])
  })

  test('"keep it as planned" changes nothing at all', async () => {
    await start()
    const before = JSON.stringify([await progress(), await h.get('/api/workouts/plan')])
    assert.equal((await yes('keep')).status, 200)
    assert.equal(JSON.stringify([await progress(), await h.get('/api/workouts/plan')]), before)
    assert.deepEqual((await recovery()).answer, { choice: 'keep', name: 'Pull', canUndo: true })
    assert.equal((await recovery()).question, null, 'and it is not asked again')
  })

  test('the same answer twice is one; a different one waits for an undo', async () => {
    await start()
    assert.equal((await yes('easier')).status, 200)
    assert.equal((await yes('easier')).status, 200)
    assert.equal((await stored()).length, 1)
    const other = await yes('keep')
    assert.deepEqual([other.status, error(other)], [409, 'You already answered. Undo that first to answer again.'])
    assert.equal((await stored())[0].choice, 'easier')
    assert.equal((await undo()).status, 200)
    assert.equal((await yes('keep')).status, 200)
    assert.equal((await stored())[0].choice, 'keep')
  })

  test('two answers at once end up as the first one; two of the same are fine', async () => {
    await start()
    const both = await Promise.all([yes('easier'), yes('keep')])
    assert.deepEqual(both.map((r) => r.status).sort(), [200, 409])
    assert.equal((await stored()).length, 1)
    assert.equal((await undo()).status, 200)
    assert.deepEqual((await Promise.all([yes('keep'), yes('keep')])).map((r) => r.status), [200, 200])
    assert.equal((await stored()).length, 1)
  })

  test('input is checked: 400 for what cannot be right', async () => {
    await start()
    const bad: object[] = [
      { day: 'today' }, { day: '2026-02-30' }, { day: 5 }, { version: 'one' }, { version: 0 }, { version: 1.5 }, { version: 2 ** 31 }, { index: -1 }, { index: 100 }, { index: '1' }, { index: 1.5 },
      { choice: 'maybe' }, { choice: undefined }, { choice: ['easier'] },
    ]
    for (const over of bad) {
      const r = await yes('easier', over)
      assert.equal(r.status, 400, JSON.stringify(over))
    }
    assert.equal((await h.call('/api/workouts/recovery/answer', 'POST', undefined)).status, 400)
    assert.equal((await h.call('/api/workouts/recovery/undo', 'POST', {})).status, 400)
    assert.equal((await undo('not a day')).status, 400)
    assert.equal((await stored()).length, 0)
  })

  test('409 unless the question is showing for exactly these values', async () => {
    await start()
    const refused = async (over: object, text = 'This question is no longer current.') => {
      const r = await yes('easier', over)
      assert.deepEqual([r.status, error(r)], [409, text], JSON.stringify(over))
    }
    await refused({ day: '2026-01-13' })
    await refused({ day: '2026-01-15' })
    await refused({ version: 2 })
    await refused({ index: 0 })
    await refused({ index: 2 })
    assert.equal((await stored()).length, 0)
    // The score came back up while the page was open.
    await h.db.query('delete from sleep where end_at >= $1', [`${TODAY}T00:00:00Z`])
    await k.night(await k.sources(), TODAY, 7, 55)
    await refused({})
    // A workout was done meanwhile.
    await h.db.query('delete from sleep where end_at >= $1', [`${TODAY}T00:00:00Z`])
    await h.db.query('delete from heart_rate where at >= $1', [`${TODAY}T00:00:00Z`])
    await k.night(await k.sources(), TODAY, 4, 70)
    assert.equal((await recovery()).question?.name, 'Pull')
    await k.putWorkout(lift('done', `${TODAY}T09:00:00Z`, [['R1', 'Bent Over Row', [[8, 50]]]]))
    await refused({})
    assert.equal((await stored()).length, 0)
  })

  test('a plan that changed in between: the old answer is about days that are gone, and a new one replaces it', async () => {
    await start()
    await yes('easier')
    // A new version made today: Pull moves to the first place.
    await k.putPlan(plan([THREE[1], THREE[0], THREE[2]]), `${TODAY}T09:30:00Z`)
    const r = await recovery()
    assert.deepEqual([r.question, r.answer], [{ version: 2, index: 0, name: 'Pull', easierWeek: false }, null])
    assert.equal((await progress()).days[0].eased, false, 'the answer for version 1 changes nothing in version 2')
    const old = await yes('easier')
    assert.equal(old.status, 409, 'the old values')
    assert.equal((await yes('keep', { version: 2, index: 0 })).status, 200)
    assert.deepEqual((await stored()).map((x) => [x.version, x.day_index, x.choice]), [[2, 0, 'keep']], 'replaced, not added')
    assert.deepEqual((await recovery()).answer, { choice: 'keep', name: 'Pull', canUndo: true })
    // The same version with the day moved to another place, answered again.
    await k.putPlan(plan([THREE[0], THREE[2], THREE[1]]), `${TODAY}T09:40:00Z`)
    assert.deepEqual((await recovery()).question, { version: 3, index: 2, name: 'Pull', easierWeek: false })
    assert.equal((await yes('easier', { version: 3, index: 2 })).status, 200)
    assert.deepEqual((await stored()).map((x) => [x.version, x.day_index]), [[3, 2]])
  })

  test('undo: today only, until a workout is done under it; twice is once; the question comes back', async () => {
    await start()
    await yes('easier')
    assert.equal((await undo()).status, 200)
    assert.deepEqual([(await stored()).length, (await recovery()).question?.name, (await recovery()).answer], [0, 'Pull', null])
    assert.equal((await undo()).status, 200, 'with nothing to undo')
    await yes('easier')
    for (const day of ['2026-01-13', '2026-01-15']) {
      const r = await undo(day)
      assert.deepEqual([r.status, error(r)], [409, "Only today's answer can be undone."])
    }
    assert.equal((await stored()).length, 1)
    // A workout started after the answer, for that day: the answer stays.
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(lift('done', `${TODAY}T11:00:00Z`, [['R1', 'Bent Over Row', [[8, 47.5], [8, 47.5]]], ['C1', 'Biceps Curl', [[10, null]]]]))
    const late = await undo()
    assert.deepEqual([late.status, error(late)], [409, 'You already did this workout, so the answer stays.'])
    assert.equal((await stored()).length, 1)
    assert.deepEqual((await recovery()).answer, { choice: 'easier', name: 'Pull', canUndo: false })
  })

  test('a workout from before the answer is not done under it: the answer can be undone', async () => {
    await start()
    await h.db.query(`insert into recovery_answers (day, version, day_index, choice, score, created_at) values ($1, 1, 1, 'easier', 6, $2)`, [TODAY, `${TODAY}T10:00:00Z`])
    await k.putWorkout(lift('before', `${TODAY}T09:00:00Z`, [['R1', 'Bent Over Row', [[8, 50]]], ['C1', 'Biceps Curl', [[10, null]]]]))
    assert.equal((await recovery()).answer!.canUndo, true)
    assert.equal((await undo()).status, 200)
    assert.equal((await stored()).length, 0)
  })

  test('the Hevy routine is asked to update after an answer and after an undo', async () => {
    clock(`${TODAY}T10:00:00`)
    h.mock.exercises = [template('B1', 'Bench Press (Barbell)'), template('R1', 'Bent Over Row'), template('C1', 'Biceps Curl'), template('S1', 'Squat (Barbell)')]
    await k.putPlan()
    await h.connect()
    await k.low()
    assert.equal((await h.call('/api/workouts/hevy-routine/enable', 'POST')).status, 200)
    const body = () => h.mock.routines.find((r: any) => r.title === 'Pewceps: next workout')
    const sets = () => body().exercises.map((e: any) => [e.exercise_template_id, e.sets.length, e.sets[0].weight_kg, e.pinned_notes.map((n: any) => n.content)])
    // Monday's bench was missed and is fitted into today.
    const normal = [['R1', 3, 50, []], ['C1', 2, null, []], ['B1', 3, 60, []]]
    assert.deepEqual(sets(), normal)
    const writes = h.mock.writes.length
    // MIN_GAP_MS between automatic writes: the clock moves past it.
    clock(`${TODAY}T10:05:00`)
    assert.equal((await yes('easier')).status, 200)
    await pushIdle(h.db)
    assert.deepEqual(sets(), [['R1', 2, 47.5, ['Lighter today']], ['C1', 1, null, ['Lighter today']]], 'and no more missed work in an easier day')
    assert.equal(h.mock.writes.length, writes + 1)
    // Nothing about why: no word about recovery, sleep, heart or a score reaches Hevy.
    assert.doesNotMatch(JSON.stringify(h.mock.writes), /sleep|heart|recover|score|tired|fatigue|rested/i)
    clock(`${TODAY}T10:10:00`)
    assert.equal((await undo()).status, 200)
    await pushIdle(h.db)
    assert.deepEqual(sets(), normal)
    clock(`${TODAY}T10:15:00`)
    assert.equal((await yes('keep')).status, 200)
    await pushIdle(h.db)
    assert.deepEqual(sets(), normal, 'keep changes nothing')
  })
})

describe('what "easier" does to the day', () => {
  const exercises = (d: any) => d.exercises.map((e: any) => [e.exercise.name, e.setsAsked, e.target.weight_kg ?? null, e.eased ? [e.eased.sets, e.eased.target.weight_kg ?? null] : null])

  test('fewer sets, a little lighter, today only; the plan is not touched', async () => {
    await start()
    const before = await pull()
    assert.deepEqual([before.eased, exercises(before)], [false, [['Bent Over Row', 3, 50, null], ['Biceps Curl', 2, null, null]]])
    const plan1 = JSON.stringify((await h.get('/api/workouts/plan')).versions)
    await yes('easier')
    const day = await pull()
    assert.equal(day.eased, true)
    assert.deepEqual(exercises(day), [['Bent Over Row', 2, 47.5, [3, 50]], ['Biceps Curl', 1, null, [2, null]]])
    assert.deepEqual(day.exercises[0].target, { weight_kg: 47.5, reps_min: 8, reps_max: 10, reps_goal: 8 }, 'reps stay, and no aim above the lowest rep')
    assert.deepEqual(day.exercises[0].eased.target, { weight_kg: 50, reps_min: 8, reps_max: 10, reps_goal: 8 })
    assert.deepEqual(day.exercises[0].exercise, ROW, 'the plan as written')
    assert.equal(JSON.stringify((await h.get('/api/workouts/plan')).versions), plan1)
    // Other days of the week, and the same day of the next week, are as before.
    const week = await progress('2026-01-12')
    assert.deepEqual(week.days.map((d: any) => d.eased), [false, true, false])
    assert.deepEqual((await progress('2026-01-19')).days.map((d: any) => d.eased), [false, false, false])
    assert.equal(week.days[1].exercises[0].change, null)
  })

  test('it lapses by itself: from the next local day it changes nothing', async () => {
    await start()
    await yes('easier')
    clock('2026-01-15T00:00:30')
    const thursday = await pull()
    assert.deepEqual([thursday.status, thursday.eased, exercises(thursday)], ['missed', false, [['Bent Over Row', 3, 50, null], ['Biceps Curl', 2, null, null]]])
    assert.equal((await recovery()).answer, null, 'the answer was about yesterday')
    clock('2026-01-21T08:00:00')
    assert.deepEqual((await progress('2026-01-19')).days.map((d: any) => d.eased), [false, false, false])
  })

  test('each kind of exercise: weighted, bodyweight, timed, assisted, one set, the smallest weight', async () => {
    const dip = { name: 'Dip', exercise_id: 'D1', sets: 3, reps_min: 8, reps_max: 12 }
    const plank = { name: 'Plank', exercise_id: 'P1', sets: 3, duration_s: 60 }
    const assisted = { name: 'Assisted Pull Up', exercise_id: 'A1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 30 }
    const curl = { name: 'Curl', exercise_id: 'C2', sets: 1, reps_min: 10, reps_max: 12, weight_kg: 10 }
    const raise = { name: 'Lateral Raise', exercise_id: 'L1', sets: 1, reps_min: 10, reps_max: 12, weight_kg: 2.5 }
    const sled = { name: 'Sled Push', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 80 }
    await start(plan([{ name: 'Pull', weekday: 'wed', exercises: [ROW, dip, plank, assisted, curl, raise, sled] }]))
    await h.db.query(`insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment, is_custom) values ('A1', 'Assisted Pull Up', 'bodyweight_assisted_reps', 'lats', '{}', 'machine', false)`)
    assert.equal((await yes('easier', { index: 0 })).status, 200)
    const day = (await progress('2026-01-12')).days[0]
    assert.deepEqual(exercises(day), [
      ['Bent Over Row', 2, 47.5, [3, 50]],
      ['Dip', 2, null, [3, null]],
      ['Plank', 2, null, [3, null]],
      ['Assisted Pull Up', 2, 32.5, [3, 30]],
      ['Curl', 1, 10, null],
      ['Lateral Raise', 1, 2.5, null],
      ['Sled Push', 2, 75, [3, 80]],
    ])
    assert.equal(day.exercises[2].target.duration_s, 60, 'the time stays')
    assert.deepEqual(day.exercises[1].target, { reps_min: 8, reps_max: 12, reps_goal: 8 })
    assert.equal(day.exercises[5].target.reps_goal, 10)
  })

  test('in an easier week the sets are already cut: only the weight goes down', async () => {
    await start(plan(THREE, { easier_weeks: [2] }))
    const before = exercises(await pull())
    assert.deepEqual(before, [['Bent Over Row', 2, 50, null], ['Biceps Curl', 1, null, null]])
    assert.equal((await recovery()).question.easierWeek, true, 'the question does not promise fewer sets')
    await yes('easier')
    assert.deepEqual(exercises(await pull()), [['Bent Over Row', 2, 47.5, [2, 50]], ['Biceps Curl', 1, null, null]])
  })

  test('an exercise changed after pain keeps the pain numbers, with nothing on top', async () => {
    clock('2026-01-08T10:00:00')
    await k.putPlan()
    await k.putWorkout(lift('pull0', '2026-01-07T09:00:00Z', [['R1', 'Bent Over Row', [[8, 50], [8, 50], [8, 50]]], ['C1', 'Biceps Curl', [[10, null], [10, null]]]]))
    const src = await k.hevySource()
    const check = await h.call('/api/workouts/pain/check', 'POST', { source_id: src, workout_id: 'pull0', pain: true, soreness: 'none', signs: [], joints: [{ joint: 'shoulder', score: 5, exercises: ['R1'], since: 'new' }] })
    assert.equal(check.status, 200, check.text)
    const chosen = await h.call('/api/workouts/pain/choices', 'POST', { episode_id: 1, exercise_key: 'R1', kind: 'lighter' })
    assert.equal(chosen.status, 200, chosen.text)
    await k.low(TODAY)
    clock(`${TODAY}T10:00:00`)
    assert.equal((await yes('easier')).status, 200)
    const day = await pull()
    assert.deepEqual([day.eased, day.exercises[0].pain.kind, day.exercises[0].pain.prescription, day.exercises[0].eased], [true, 'lighter', { sets: 3, weight_kg: 40, reps_min: 8, reps_max: 10 }, null])
    assert.deepEqual([day.exercises[0].setsAsked, day.exercises[0].target.weight_kg], [3, 50], 'the pain numbers are drawn from the day, not from a lower ask')
    assert.deepEqual(day.exercises[1].eased, { sets: 2, target: { reps_min: 10, reps_max: 12, reps_goal: 11 } }, 'another exercise of the day is eased')
    assert.equal(day.exercises[1].setsAsked, 1)
  })

  test('no missed work is fitted into the day; the next day takes it, or it is dropped and says why', async () => {
    // Wednesday: Monday's bench was missed. Friday is open, so it goes there.
    await start()
    await yes('easier')
    const wed = await progress('2026-01-12')
    assert.deepEqual([wed.days[1].fitted.length, wed.days[2].fitted.map((f: any) => f.exercise.name)], [0, ['Bench Press (Barbell)']])
    // Friday: nothing is open but the easier day.
    await h.db.query('delete from recovery_answers')
    await k.low('2026-01-16')
    clock('2026-01-16T10:00:00')
    const open = await progress('2026-01-12')
    assert.deepEqual(open.days[2].fitted.map((f: any) => f.exercise.name), ['Bench Press (Barbell)', 'Bent Over Row'], 'not eased: it takes the missed work')
    assert.equal((await yes('easier', { day: '2026-01-16', index: 2 })).status, 200)
    const fri = await progress('2026-01-12')
    assert.deepEqual([fri.days[2].eased, fri.days[2].fitted.length], [true, 0])
    assert.deepEqual(fri.dropped.map((d: any) => [d.exercise.name, d.reason]), [['Bench Press (Barbell)', 'Today was made easier.'], ['Bent Over Row', 'Today was made easier.'], ['Biceps Curl', 'Today was made easier.']])
    // Undoing it gives the work back to the day.
    assert.equal((await undo('2026-01-16')).status, 200)
    assert.equal((await progress('2026-01-12')).days[2].fitted.length, 2)
  })
})

describe('a workout done under it', () => {
  const done = (id: string, at: string, row: [number, number][] = [[8, 47.5], [8, 47.5]]) => lift(id, at, [['R1', 'Bent Over Row', row], ['C1', 'Biceps Curl', [[10, null]]]])
  const last = () => lift('last', '2026-01-07T09:00:00Z', [['R1', 'Bent Over Row', [[8, 47.5], [8, 47.5], [8, 47.5]]], ['C1', 'Biceps Curl', [[10, null], [10, null]]]])

  test('is judged against the eased numbers, and counts for nothing in the targets', async () => {
    await start()
    await k.putWorkout(last())
    await yes('easier')
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(done('w2', `${TODAY}T11:00:00Z`))
    const day = await pull()
    assert.deepEqual([day.status, day.eased, day.workout.id], ['done', true, 'w2'])
    assert.deepEqual(day.exercises.map((e: any) => [e.result, e.setsAsked, e.target.weight_kg ?? null, e.eased !== null]), [['met', 2, 47.5, true], ['met', 1, null, true]])
    // Trained lighter than 50 in two workouts in a row would have moved the target down; this one does not count, so it has not.
    const next = (await progress('2026-01-19')).days[1].exercises[0]
    assert.equal(next.target.weight_kg, 50)
    assert.equal(next.change, null)
  })

  test('work skipped in it moves on with the numbers it had before, not the easier ones', async () => {
    await start()
    await yes('easier')
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(lift('w2', `${TODAY}T11:00:00Z`, [['C1', 'Biceps Curl', [[10, null]]]]))
    const friday = (await progress('2026-01-12')).days[2]
    const row = friday.fitted.find((f: any) => f.exercise.name === 'Bent Over Row')
    assert.deepEqual([row.setsAsked, row.target.weight_kg], [3, 50])
  })

  test('the check-in does not count its results: it was asked less', async () => {
    await start()
    await yes('easier')
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(done('w2', `${TODAY}T11:00:00Z`))
    const results = async () => (await gatherInput(h.db, await load(h.db), '2026-01-12')).entries[1].map((f) => f.result)
    assert.deepEqual(await results(), [null, null])
    await h.db.query('delete from recovery_answers')
    assert.deepEqual(await results(), ['below', 'below'], 'without the answer it counts')
  })

  test('a workout started before the answer counts as normal', async () => {
    await start()
    await k.putWorkout(last())
    await h.db.query(`insert into recovery_answers (day, version, day_index, choice, score, created_at) values ($1, 1, 1, 'easier', 6, $2)`, [TODAY, `${TODAY}T10:00:00Z`])
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(done('w2', `${TODAY}T09:00:00Z`))
    const day = await pull()
    assert.deepEqual([day.eased, day.exercises[0].result, day.exercises[0].setsAsked, day.exercises[0].eased], [false, 'below', 3, null])
    const next = (await progress('2026-01-19')).days[1].exercises[0]
    assert.equal(next.target.weight_kg, 47.5, 'two lighter workouts in a row: the target follows')
    assert.match(next.change.reason, /trained lighter than 50 kg in 2 workouts/)
  })

  test('another day\'s workout, or the workout of another day, is not under it', async () => {
    await start()
    await yes('easier')
    clock(`${TODAY}T12:00:00`)
    // A workout that matches no plan day, and a Pull workout of the day after.
    await k.putWorkout(lift('odd', `${TODAY}T11:00:00Z`, [['X1', 'Something else', [[10, 20]]]]))
    assert.equal((await pull()).eased, true, 'it is still an upcoming day today')
    assert.equal((await pull()).status, 'upcoming')
    clock('2026-01-15T09:00:00')
    await k.putWorkout(done('thu', '2026-01-15T08:00:00Z'))
    const thursday = await pull()
    assert.deepEqual([thursday.status, thursday.eased], ['done', false], 'done the next day: not made easier')
    assert.deepEqual(thursday.exercises.map((e: any) => e.eased), [null, null])
  })

  test('the check-in does not take it for a sign that a lift stalled', async () => {
    await start()
    await k.putWorkout(last())
    await yes('easier')
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(done('w2', `${TODAY}T11:00:00Z`))
    const exposures = async () => {
      const ctx = await load(h.db)
      const input = await gatherInput(h.db, ctx, '2026-01-12')
      return input.entries[1][0].exposures.map((x) => [x.day, x.away])
    }
    assert.deepEqual(await exposures(), [['2026-01-07', false], [TODAY, true]])
    await h.db.query('delete from recovery_answers')
    assert.deepEqual(await exposures(), [['2026-01-07', false], [TODAY, false]], 'without the answer it counts')
  })

  test('every version\'s fold skips it, not only the one it was made in', async () => {
    await start()
    await k.putWorkout(last())
    await yes('easier')
    clock(`${TODAY}T12:00:00`)
    await k.putWorkout(done('w2', `${TODAY}T11:00:00Z`))
    // A newer version of the same plan, made after the first workout: it counts workouts after it was saved.
    await k.putPlan(plan(), '2026-01-08T00:00:00Z')
    const week = await progress('2026-01-19')
    assert.equal(week.version, 2)
    assert.equal(week.days[1].exercises[0].target.weight_kg, 50)
    assert.equal(week.days[1].exercises[0].change, null)
    const ctx = await load(h.db)
    assert.equal(ctx.easedWorkouts.size, 1)
    assert.equal(ctx.eased.length, 1)
  })
})

describe('the lifting part reads the Hevy history', () => {
  /** Four lifts; the last one has no Hevy id, so it is known by its title. */
  const lifts = (id: string, day: string, kg: [number, number, number] = [100, 50, 80]) =>
    hevyWorkout(id, `${day}T09:00:00Z`, 'Push', [
      ...[['B1', 'Bench Press (Barbell)', kg[0]], ['O1', 'Overhead Press', kg[1]], ['R1', 'Bent Over Row', kg[2]]].map(([tid, name, w]) => doneExercise(tid as string, name as string, [[5, w as number]])),
      { index: 3, title: 'Mystery lift', exercise_template_id: null, sets: [{ type: 'normal', weight_kg: 30, reps: 5 }] },
    ])
  const pairs = async () => (await recoveryInput(h.db, await load(h.db), TODAY)).lifting
  const history = async () => {
    for (const [id, day] of [['a', '2025-12-15'], ['b', '2025-12-22'], ['c', '2025-12-29'], ['r1', '2026-01-08'], ['r2', '2026-01-12']]) await k.putWorkout(lifts(id, day))
  }

  test('the last two workouts of the last 7 days, each lift against the three before it', async () => {
    clock(`${TODAY}T10:00:00`)
    await k.putPlan()
    await history()
    assert.deepEqual(await pairs(), { recent: 2, percents: Array(8).fill(0) }, 'four lifts in each of the two')
    const text = part(await recovery(), 'lifting').text
    assert.equal(text, 'Your last 2 workouts were about the same as usual.')
  })

  const part = (r: any, id: string) => r.parts.find((p: any) => p.id === id)

  test('an easier week of the plan says nothing about strength', async () => {
    clock(`${TODAY}T10:00:00`)
    await k.putPlan(plan(THREE, { easier_weeks: [2] }))
    await history()
    assert.deepEqual(await pairs(), { recent: 2, percents: [0, 0, 0, 0] }, 'the workout of the 12th is in week 2')
  })

  test('a workout made easier by this answer is left out', async () => {
    clock(`${TODAY}T10:00:00`)
    await k.putPlan()
    await history()
    await h.db.query(`insert into recovery_answers (day, version, day_index, choice, score, created_at) values ('2026-01-12', 1, 0, 'easier', 30, '2026-01-12T06:00:00Z')`)
    assert.equal((await pairs()).percents.length, 4)
    await h.db.query(`update recovery_answers set choice = 'keep'`)
    assert.equal((await pairs()).percents.length, 8, 'a "keep" changes nothing')
  })

  test('an exercise done lighter after pain, or the first time back, is left out', async () => {
    clock(`${TODAY}T10:00:00`)
    await k.putPlan()
    await history()
    const { rows } = await h.db.query(`insert into pain_episodes (joint, opened_at) values ('shoulder', '2026-01-05T10:00:00Z') returning id`)
    await h.db.query(`insert into pain_reports (episode_id, reported_at, score, exercises) values ($1, '2026-01-05T10:00:00Z', 5, '[{"key":"B1","name":"Bench Press (Barbell)"}]')`, [rows[0].id])
    await h.db.query(
      `insert into pain_choices (episode_id, version, exercise_key, exercise_name, kind, due_week, due_day, created_at) values ($1, 1, 'B1', 'Bench Press (Barbell)', 'lighter', '2026-01-12', 0, '2026-01-10T10:00:00Z')`,
      [rows[0].id],
    )
    // The workout of the 12th is the one the choice covered: its bench says nothing; its other lifts do.
    assert.equal((await pairs()).percents.length, 7)
  })
})

describe('what assistants and other ports see', () => {
  test('assistants may see that the day was made easier, never the score, sleep or heart', async () => {
    await start()
    await yes('easier')
    const { client, call } = await assistant()
    const r = await call('get_plan_progress', { week: '2026-01-12' })
    assert.deepEqual(r.days.map((d: any) => d.eased), [false, true, false])
    assert.deepEqual(r.days[1].exercises.map((e: any) => [e.sets_asked, e.target.weight_kg ?? null, e.eased]), [[2, 47.5, { sets: 3, target: { weight_kg: 50, reps_min: 8, reps_max: 10, reps_goal: 8 } }], [1, null, { sets: 2, target: { reps_min: 10, reps_max: 12, reps_goal: 10 } }]])
    assert.equal(r.days[0].exercises[0].eased, null)
    assert.doesNotMatch(JSON.stringify(r), /sleep|heart|recover|score|choice/i)
    const tools = (await client.listTools()).tools
    assert.match(tools.find((t) => t.name === 'get_plan_progress')!.description!, /A day the person made easier for today \(eased is true\) asks fewer sets and slightly lighter weights; it never changes the plan\./)
    assert.deepEqual(tools.map((t) => t.name).filter((n) => /recover|score|sleep_|answer/i.test(n)), [], 'there is no tool for it')
    await client.close()
  })

  test('the MCP port does not serve it', async () => {
    assert.equal((await fetch(`${h.mcpBase}/api/workouts/recovery`)).status, 404)
    assert.equal((await fetch(`${h.mcpBase}/api/workouts/recovery/answer`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{}' })).status, 404)
  })
})
