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

/** The person's today, as a Thursday in the week of Monday 2026-01-05. Only the clock is faked. */
const now = (day: string, time = '10:00:00') => {
  mock.timers.reset()
  mock.timers.enable({ apis: ['Date'], now: Date.parse(`${day}T${time}Z`) })
}

const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
const OHP = { name: 'Overhead Press', exercise_id: 'O1', sets: 3, reps_min: 8, reps_max: 10 }
const ROW = { name: 'Bent Over Row', exercise_id: 'R1', sets: 3, reps_min: 8, reps_max: 10, weight_kg: 50 }
const CURL = { name: 'Biceps Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12 }
const DIP = { name: 'Dip', exercise_id: 'D1', sets: 3, reps_min: 8, reps_max: 12 }
const SQUAT = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 5, reps_max: 5, weight_kg: 100 }
const LUNGE = { name: 'Lunge', exercise_id: 'L1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 20 }
const THREE = [
  { name: 'Push', weekday: 'mon', exercises: [BENCH, OHP, DIP] },
  { name: 'Pull', weekday: 'wed', exercises: [ROW, CURL] },
  { name: 'Legs', weekday: 'fri', exercises: [SQUAT, LUNGE] },
]
const plan = (days: object[] = THREE, extra: object = {}) => ({ title: 'Plan', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days, ...extra })
const putPlan = (p: object, createdAt = '2026-01-01T00:00:00Z') =>
  h.db.query('insert into workout_plans (version, plan, reason, created_at, written_at) values ($1, $2, $3, $4, $4)', [++versions, JSON.stringify(p), `Version ${versions}`, createdAt])
const progress = (week?: string) => h.get(`/api/workouts/progress${week ? `?week=${week}` : ''}`)
const undo = (version: unknown, id: unknown, action = 'undo') => h.call(`/api/workouts/changes/${action}`, 'POST', { version, change_id: id })
const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)
const names = (list: any[]) => list.map((x) => x.exercise.name)

/**
 * Monday's Push has the bench at the top of its range, two sets of the press, no dips, and a squat as extra work, so the
 * squat target moves. (Push is the better match than Legs: the press and the bench are most of its exercises.)
 */
const monday = () =>
  hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [
    doneExercise('B1', 'Bench Press (Barbell)', [[8, 40, 'warmup'], [8, 60], [8, 60], [8, 60]]),
    doneExercise('O1', 'Overhead Press', [[8, null], [8, null]]),
    doneExercise('S1', 'Squat (Barbell)', [[5, 100], [5, 100], [5, 100]]),
  ])

describe('targets in the week', () => {
  test('a done day is judged against the target of that day, an upcoming day shows the target now with its change', async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday(), hevyWorkout('push2', '2026-01-12T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[6, 62.5], [6, 62.5], [6, 62.5]])])]
    await h.connect()

    const p = await progress('2026-01-05')
    const [push, pull, legs] = p.days
    assert.deepEqual([push.status, pull.status, legs.status], ['done', 'missed', 'upcoming'])
    // The bench is shown as written, with the target in force that day.
    assert.deepEqual(push.exercises[0].exercise, BENCH)
    assert.deepEqual(push.exercises[0].target, { weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 6 })
    assert.equal(push.exercises[0].result, 'beat')
    assert.deepEqual([push.exercises[0].change, push.exercises[0].undone, push.exercises[0].note], [null, null, null], 'done days show no changes')
    assert.deepEqual([push.exercises[2].result, push.exercises[2].target], ['skipped', { reps_min: 8, reps_max: 12, reps_goal: 8 }])

    // The squat was trained as extra work in Monday's workout, so Friday's target moved.
    const squat = legs.exercises[0]
    assert.deepEqual(squat.exercise, SQUAT)
    assert.deepEqual(legs.exercises[1].target, { weight_kg: 20, reps_min: 8, reps_max: 12, reps_goal: 8 }, 'no workouts, no change')
    assert.deepEqual(squat.target, { weight_kg: 102.5, reps_min: 5, reps_max: 5, reps_goal: 5 })
    assert.equal(squat.change.id, `d2-e0-${push.workout.sourceId}-push`)
    assert.deepEqual([squat.change.from.weight_kg, squat.change.to.weight_kg, squat.change.undone], [100, 102.5, false])
    assert.equal(squat.change.reason, 'You did 3 sets of 5 at 100 kg on 5 Jan, so go up to 102.5 kg.')
    assert.deepEqual(squat.change.workout, push.workout)
    assert.deepEqual([squat.undone, squat.note, squat.result, squat.sets], [null, null, null, []])

    // Next week Monday's bench shows its change: the top of the range last Monday. Bench on 12 Jan is 62.5 kg.
    const next = await progress('2026-01-12')
    const bench = next.days[0]
    assert.equal(bench.status, 'done')
    assert.deepEqual(bench.exercises[0].target, { weight_kg: 62.5, reps_min: 6, reps_max: 8, reps_goal: 6 }, 'judged against the raised target')
    assert.equal(bench.exercises[0].result, 'met', '6 reps at 62.5 kg met the raised target; the plan as written would call it beat')
  })

  test('results use the target of that day, so a lighter day is below once the target has moved up', async () => {
    now('2026-01-30')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }]))
    h.mock.hevyWorkouts = [
      hevyWorkout('a', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60], [8, 60], [8, 60]])]),
      hevyWorkout('b', '2026-01-12T09:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60], [8, 60], [8, 60]])]),
    ]
    await h.connect()
    assert.equal((await progress('2026-01-05')).days[0].exercises[0].result, 'beat')
    const second = (await progress('2026-01-12')).days[0].exercises[0]
    assert.deepEqual([second.target.weight_kg, second.result], [62.5, 'below'])
  })

  test('a workout deleted or changed in Hevy corrects the targets with no undo needed', async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    assert.equal((await progress('2026-01-05')).days[2].exercises[0].target.weight_kg, 102.5)
    await h.db.query(`update workouts set raw = jsonb_set(raw, '{exercises,2,sets}', '[{"type":"normal","weight_kg":100,"reps":4}]') where ext_id = 'push'`)
    assert.equal((await progress('2026-01-05')).days[2].exercises[0].target.weight_kg, 100)
    await h.db.query(`delete from workouts where ext_id = 'push'`)
    const p = await progress('2026-01-05')
    assert.deepEqual([p.days[0].status, p.days[2].exercises[0].change], ['missed', null])
  })

  test('a new plan version starts again from what it writes, counting workouts after it was saved', async () => {
    now('2026-01-08')
    await putPlan(plan())
    await putPlan(plan(), '2026-01-06T00:00:00Z')
    h.mock.hevyWorkouts = [monday(), hevyWorkout('thu', '2026-01-07T09:00:00Z', 'Legs', [doneExercise('S1', 'Squat (Barbell)', [[5, 100], [5, 100], [5, 100]])])]
    await h.connect()
    const p = await progress('2026-01-12')
    assert.equal(p.version, 2)
    // Only Wednesday's squat counts for version 2: one step up from what it writes, not two.
    const squat = p.days[2].exercises[0]
    assert.deepEqual([squat.target.weight_kg, squat.change.from.weight_kg, squat.change.workout.id], [102.5, 100, 'thu'])
  })

  test('the time zone decides which workouts are from the plan start and which week they are in', async () => {
    now('2026-01-30')
    await putPlan(plan([{ name: 'Push', weekday: 'mon', exercises: [BENCH] }]))
    h.mock.hevyWorkouts = [hevyWorkout('early', '2026-01-04T12:00:00Z', 'Push', [doneExercise('B1', 'Bench Press (Barbell)', [[8, 60], [8, 60], [8, 60]])])]
    await h.connect()
    // Sunday evening in UTC, so before the plan starts: not counted.
    assert.equal((await progress('2026-01-05')).days[0].exercises[0].target.weight_kg, 60)
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Pacific/Auckland' })
    // Monday 01:00 in Auckland: counted, and the next target is a step up.
    const p = await progress('2026-01-05')
    assert.deepEqual([p.days[0].status, p.days[0].exercises[0].result, p.days[0].workout.day], ['done', 'beat', '2026-01-05'])
    assert.equal((await progress('2026-01-12')).days[0].exercises[0].target.weight_kg, 62.5)
  })

  test('assisted exercises are judged on less help being harder, from the catalogue', async () => {
    now('2026-01-30')
    const assisted = { name: 'Assisted Pull Up', exercise_id: 'A1', sets: 3, reps_min: 6, reps_max: 10, weight_kg: 30 }
    await putPlan(plan([{ name: 'Pull', weekday: 'mon', exercises: [assisted] }]))
    await h.db.query(`insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment, is_custom) values ('A1', 'Assisted Pull Up', 'bodyweight_assisted_reps', 'lats', '{}', 'machine', false)`)
    h.mock.hevyWorkouts = [
      hevyWorkout('a', '2026-01-05T09:00:00Z', 'Pull', [doneExercise('A1', 'Assisted Pull Up', [[6, 25], [6, 25], [6, 25]])]),
      hevyWorkout('b', '2026-01-12T09:00:00Z', 'Pull', [doneExercise('A1', 'Assisted Pull Up', [[6, 35], [6, 35], [6, 35]])]),
    ]
    await h.connect()
    assert.equal((await progress('2026-01-05')).days[0].exercises[0].result, 'beat', '25 kg of help beats 30 kg')
    const second = (await progress('2026-01-12')).days[0].exercises[0]
    assert.deepEqual([second.result, second.target.weight_kg], ['below', 30], '35 kg of help is not at the target, and the weight never moves')
  })
})

describe('missed work and the next workout', () => {
  test('missed exercises move into the next day with room, the rest are dropped with why, and next is that day', async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    const p = await progress()
    const legs = p.days[2]
    // Pull (Wednesday) was missed and Dip was skipped on Monday. Two fit; no session length means two at most.
    assert.deepEqual(names(legs.fitted), ['Bent Over Row', 'Biceps Curl'])
    assert.deepEqual(legs.fitted[0], {
      id: 'fit-2026-01-05-R1', exercise: ROW, setsAsked: ROW.sets, target: { weight_kg: 50, reps_min: 8, reps_max: 10, reps_goal: 8 },
      fromDay: { index: 1, name: 'Pull', weekday: 'wed', date: '2026-01-07' }, reason: 'You missed Pull on Wednesday. It fits in here.',
    })
    assert.equal(legs.fitted[1].reason, 'You missed Pull on Wednesday. It fits in here.')
    assert.deepEqual(p.dropped.map((d: any) => [d.exercise.name, d.reason, d.removed]), [['Dip', 'The days left this week already have extra exercises.', false]])
    assert.deepEqual([p.days[0].fitted, p.days[1].fitted], [[], []])
    assert.deepEqual(p.next, { week: '2026-01-05', index: 2, name: 'Legs', date: '2026-01-09' })
    // Other weeks have no fitted work and no dropped list, but the same next workout.
    const later = await progress('2026-01-12')
    assert.deepEqual([later.dropped, later.days.flatMap((d: any) => d.fitted), later.next], [[], [], p.next])
  })

  test('exercises trained in any workout this week, even an extra one, are not moved; warm-ups do not count', async () => {
    now('2026-01-08')
    const FACE = { name: 'Face Pull', exercise_id: 'F1', sets: 3, reps_min: 12, reps_max: 15 }
    const SHRUG = { name: 'Shrug', exercise_id: 'H1', sets: 3, reps_min: 10, reps_max: 12 }
    await putPlan(plan([{ name: 'Pull', weekday: 'wed', exercises: [ROW, CURL, FACE, SHRUG] }, { name: 'Legs', weekday: 'fri', exercises: [SQUAT] }]))
    // One exercise of four is under a third of the day, so neither workout belongs to Pull: both are extras.
    h.mock.hevyWorkouts = [
      hevyWorkout('arms', '2026-01-06T18:00:00Z', 'Arms', [doneExercise('C1', 'Biceps Curl', [[12, 10]])]),
      hevyWorkout('warm', '2026-01-06T07:00:00Z', 'Warm', [doneExercise('R1', 'Bent Over Row', [[8, 20, 'warmup']])]),
    ]
    await h.connect()
    const p = await progress()
    assert.deepEqual(p.extras.map((w: any) => w.id), ['warm', 'arms'])
    assert.deepEqual(names(p.days[1].fitted), ['Bent Over Row', 'Face Pull'], 'the curl was done, the row only warmed up')
    assert.deepEqual(p.dropped.map((d: any) => d.exercise.name), ['Shrug'])
  })

  test('removing a fitted exercise lists it as removed and frees the room; putting it back restores it', async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    assert.equal((await undo(1, 'fit-2026-01-05-R1')).status, 200)
    assert.equal((await undo(1, 'fit-2026-01-05-R1')).status, 200, 'twice is the same as once')
    const p = await progress()
    assert.deepEqual(names(p.days[2].fitted), ['Biceps Curl', 'Dip'])
    assert.equal(p.days[2].fitted[1].reason, 'You skipped it in Push on Monday. It fits in here.')
    assert.deepEqual(p.dropped.map((d: any) => [d.id, d.exercise.name, d.reason, d.removed]), [['fit-2026-01-05-R1', 'Bent Over Row', 'You removed it.', true]])
    // A removed one can be put back, and a fitted one can be removed again.
    assert.equal((await undo(1, 'fit-2026-01-05-R1', 'redo')).status, 200)
    assert.deepEqual(names((await progress()).days[2].fitted), ['Bent Over Row', 'Biceps Curl'])
    assert.equal((await undo(1, 'fit-2026-01-05-R1', 'redo')).status, 200, 'redo twice is fine too')
    // Another week or version does not know it.
    await putPlan(plan(), '2026-01-06T00:00:00Z')
    assert.equal((await undo(1, 'fit-2026-01-05-R1')).status, 404, 'version 1 is no longer the plan in force this week')
    assert.equal((await undo(2, 'fit-2026-01-05-R1')).status, 200)
  })

  test('priority muscles first when the preference applies, and the session length decides what fits', async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    for (const [id, muscle] of [['C1', 'biceps'], ['R1', 'lats'], ['D1', 'triceps']]) {
      await h.db.query(`insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment, is_custom) values ($1, $1, 'weight_reps', $2, '{}', 'barbell', false)`, [id, muscle])
    }
    const save = (key: string, value: unknown) => h.call(`/api/workouts/preferences/${key}`, 'PUT', { value })
    await save('priorityMuscles', ['triceps'])
    // The preference is saved but does not apply to this goal.
    await save('goal', 'strength')
    assert.deepEqual(names((await progress()).days[2].fitted), ['Bent Over Row', 'Biceps Curl'])
    await save('goal', 'aesthetics')
    await save('focusBy', 'me')
    assert.deepEqual(names((await progress()).days[2].fitted), ['Dip', 'Bent Over Row'], 'triceps first, though the dip was last in its day')
    // Legs is 16 minutes (the squat and the lunge). In 30 minutes the dip (8) fits, the row (8) would make 32, the curl (about 5) fits.
    await save('sessionMinutes', '30')
    const p = await progress()
    assert.deepEqual(names(p.days[2].fitted), ['Dip', 'Biceps Curl'])
    assert.deepEqual(p.dropped.map((d: any) => [d.exercise.name, d.reason]), [['Bent Over Row', 'It does not fit in the 30-minute sessions on the days left this week.']])
    // A longer session has room for all three, which is also the most a day takes.
    await save('sessionMinutes', '45')
    const roomy = await progress()
    assert.deepEqual([names(roomy.days[2].fitted), roomy.dropped], [['Dip', 'Bent Over Row', 'Biceps Curl'], []])
  })

  test('a plan without exercise ids (Hevy not connected when it was saved) still gets targets and missed work, matched by name', async () => {
    now('2026-01-08')
    const bare = ({ exercise_id: _, ...e }: Record<string, unknown>) => e
    await putPlan(plan([
      { name: 'Push', weekday: 'mon', exercises: [bare(BENCH)] },
      { name: 'Pull', weekday: 'wed', exercises: [bare(ROW)] },
      { name: 'Legs', weekday: 'fri', exercises: [bare(SQUAT)] },
    ]))
    h.mock.hevyWorkouts = [hevyWorkout('push', '2026-01-05T09:00:00Z', 'Push', [doneExercise('B1', 'bench press (barbell)', [[8, 60], [8, 60], [8, 60]])])]
    await h.connect()
    // Focus muscles are asked for but none is chosen yet, and the exercises have no muscles on record anyway.
    await h.call('/api/workouts/preferences/goal', 'PUT', { value: 'aesthetics' })
    await h.call('/api/workouts/preferences/focusBy', 'PUT', { value: 'me' })
    const p = await progress('2026-01-05')
    assert.deepEqual(names(p.days[2].fitted), ['Bent Over Row'])
    assert.equal(p.days[2].fitted[0].id, 'fit-2026-01-05-bent over row')
    assert.equal((await progress('2026-01-12')).days[0].exercises[0].target.weight_kg, 62.5)
    assert.equal((await undo(1, 'fit-2026-01-05-bent over row')).status, 200)
  })

  test('with no days left this week, the missed work is dropped, and next is in the following week', async () => {
    now('2026-01-10')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    const p = await progress()
    assert.deepEqual(p.days.map((d: any) => d.status), ['done', 'missed', 'missed'])
    assert.deepEqual(p.dropped.map((d: any) => [d.exercise.name, d.reason]), [
      ['Bent Over Row', 'There is no workout day left this week.'], ['Biceps Curl', 'There is no workout day left this week.'], ['Lunge', 'There is no workout day left this week.'], ['Dip', 'There is no workout day left this week.'],
    ])
    assert.deepEqual(p.next, { week: '2026-01-12', index: 0, name: 'Push', date: '2026-01-12' })
  })

  test('next: a day with no weekday, the plan not started, the plan over, and no plan', async () => {
    await putPlan(plan([{ name: 'Whenever', exercises: [BENCH] }, { name: 'Legs', weekday: 'fri', exercises: [SQUAT] }]))
    now('2026-01-06')
    assert.deepEqual((await progress()).next, { week: '2026-01-05', index: 1, name: 'Legs', date: '2026-01-09' }, 'dated days first')
    // The week before the plan starts has nothing to do; the next week does. Two weeks before, neither does.
    now('2025-12-31')
    assert.deepEqual((await progress()).next, { week: '2026-01-05', index: 1, name: 'Legs', date: '2026-01-09' })
    now('2025-12-10')
    assert.equal((await progress()).next, null)
    // Saturday, Legs done and Whenever not yet: a day with no weekday can still be done on Sunday.
    now('2026-01-10')
    await h.connect()
    const { id } = (await h.db.query(`insert into sources (provider, app, color) values ('hevy', 'hevy', 0) on conflict (provider, app) do update set app = 'hevy' returning id`)).rows[0]
    const add = (ext: string, at: string, exercise: string, title: string) =>
      h.db.query(`insert into workouts (source_id, ext_id, start_at, kind, title, raw) values ($1, $2, $3, 'strength_training', 'x', $4)`, [id, ext, at, JSON.stringify({ exercises: [{ title, exercise_template_id: exercise, sets: [{ type: 'normal', weight_kg: 60, reps: 8 }] }] })])
    await add('s', '2026-01-09T08:00:00Z', 'S1', 'Squat (Barbell)')
    assert.deepEqual((await progress()).next, { week: '2026-01-05', index: 0, name: 'Whenever', date: null })
    // Both done: the next week's first day.
    await add('b', '2026-01-10T08:00:00Z', 'B1', 'Bench Press (Barbell)')
    assert.deepEqual((await progress()).next, { week: '2026-01-12', index: 1, name: 'Legs', date: '2026-01-16' })
    // Past the last week the plan has ended.
    now('2026-03-09')
    const over = await progress()
    assert.deepEqual([over.ended, over.next], [true, null])
    // The last Sunday of the plan: a day with no weekday is still open, then the plan is over.
    now('2026-03-01')
    assert.equal((await progress()).next.name, 'Whenever')
    now('2026-03-02')
    assert.equal((await progress()).next, null)
  })

  test('with no plan there is no next workout', async () => {
    const p = await progress()
    assert.deepEqual([p.next, p.dropped, p.days], [null, [], []])
  })
})

describe('undo and redo', () => {
  const seed = async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    const squat = async () => (await progress()).days[2].exercises[0]
    return { id: (await squat()).change.id as string, squat }
  }

  test('undo puts the target back and keeps the change to redo; redo brings it back; both can be repeated', async () => {
    const { id, squat } = await seed()
    for (let i = 0; i < 2; i++) assert.deepEqual(await h.call('/api/workouts/changes/undo', 'POST', { version: 1, change_id: id }), { status: 200, text: '{"ok":true}' })
    let e = await squat()
    assert.deepEqual([e.target.weight_kg, e.change, e.undone.id, e.undone.undone, e.undone.to.weight_kg, e.undone.from.weight_kg], [100, null, id, true, 102.5, 100])
    for (let i = 0; i < 2; i++) assert.equal((await undo(1, id, 'redo')).status, 200)
    e = await squat()
    assert.deepEqual([e.target.weight_kg, e.change.id, e.undone], [102.5, id, null])
    assert.equal((await h.db.query('select count(*)::int as n from plan_undos')).rows[0].n, 0, 'redo leaves nothing behind')
    await undo(1, id)
    assert.deepEqual((await h.db.query('select version, change_id from plan_undos')).rows, [{ version: 1, change_id: id }])
  })

  test('a change that a later one followed is no longer offered for redo, though redo still works', async () => {
    now('2026-01-30')
    await putPlan(plan([{ name: 'Legs', exercises: [SQUAT] }, { name: 'Any', weekday: 'mon', exercises: [BENCH] }]))
    h.mock.hevyWorkouts = ['2026-01-05', '2026-01-12'].map((d, i) => hevyWorkout(`s${i}`, `${d}T09:00:00Z`, 'Legs', [doneExercise('S1', 'Squat (Barbell)', [[5, 100 + 2.5 * i], [5, 100 + 2.5 * i], [5, 100 + 2.5 * i]])]))
    await h.connect()
    const sourceId = (await progress('2026-01-05')).days[0].workout.sourceId
    const entry = async () => (await progress('2026-01-26')).days[0].exercises[0]
    assert.deepEqual([(await entry()).change.id, (await entry()).change.to.weight_kg], [`d0-e0-${sourceId}-s1`, 105])
    // Undo the first: the second workout (102.5) moves the target up from 100 on its own, and the first is not offered back.
    assert.equal((await undo(1, `d0-e0-${sourceId}-s0`)).status, 200)
    assert.deepEqual([(await entry()).change.id, (await entry()).change.from.weight_kg, (await entry()).undone], [`d0-e0-${sourceId}-s1`, 100, null])
    // Undo the last as well: the newest change is the one offered back, and the target is what the plan writes.
    assert.equal((await undo(1, `d0-e0-${sourceId}-s1`)).status, 200)
    const both = await entry()
    assert.deepEqual([both.change, both.undone.id, both.target.weight_kg], [null, `d0-e0-${sourceId}-s1`, 100])
    assert.equal((await undo(1, `d0-e0-${sourceId}-s0`, 'redo')).status, 200, 'redo of an earlier one still works')
  })

  test('refuses what is not a real change of that version: 400 for bad input, 404 for the rest', async () => {
    const { id } = await seed()
    for (const action of ['undo', 'redo']) {
      for (const [version, change] of [['1', id], [0, id], [-1, id], [1.5, id], [2 ** 31, id], [null, id], [undefined, id], [1, ''], [1, 5], [1, null], [1, undefined], [1, 'x'.repeat(201)], [1, ['a']]] as const) {
        assert.equal((await undo(version, change, action)).status, 400, `${action} ${version} ${String(change).slice(0, 8)}`)
      }
      const bare = await h.call(`/api/workouts/changes/${action}`, 'POST')
      assert.equal(bare.status, 400)
      assert.match(JSON.parse(bare.text).error, /version/)
      assert.match(JSON.parse((await undo(1, '', action)).text).error, /change/)
      for (const [version, change] of [[1, 'd9-e9-1-nope'], [2, id], [999, id], [1, 'fit-2026-01-05-nothing'], [1, `${id} `]] as const) {
        const r = await undo(version, change, action)
        assert.deepEqual([r.status, JSON.parse(r.text)], [404, { error: 'Change not found' }], `${action} ${version} ${change}`)
      }
    }
    assert.equal((await h.db.query('select count(*)::int as n from plan_undos')).rows[0].n, 0)
  })

  test('an undo of an older version is kept for that version, and a new version is not affected', async () => {
    const { id } = await seed()
    await putPlan(plan(), '2026-01-06T00:00:00Z')
    assert.equal((await undo(1, id)).status, 200, 'it is still a real change of version 1')
    assert.equal((await progress()).days[2].exercises[0].change, null, 'version 2 never counted that workout')
  })
})

describe('what assistants see', () => {
  test('get_plan_progress carries the targets, changes, fitted and dropped work and next in snake_case; get_workout_plan lists where targets moved', async () => {
    now('2026-01-08')
    await putPlan(plan())
    h.mock.hevyWorkouts = [monday()]
    await h.connect()
    const { client, call } = await assistant()
    const r = await call('get_plan_progress')
    const squat = r.days[2].exercises[0]
    assert.deepEqual(squat.target, { weight_kg: 102.5, reps_min: 5, reps_max: 5, reps_goal: 5 })
    assert.deepEqual([squat.change.from.weight_kg, squat.change.to.weight_kg, squat.change.workout.source_id, squat.change.workout.id, squat.undone, squat.note], [100, 102.5, r.days[0].workout.source_id, 'push', null, null])
    assert.deepEqual(r.days[2].fitted.map((f: any) => [f.id, f.exercise.name, f.from_day, f.reason]), [
      ['fit-2026-01-05-R1', 'Bent Over Row', { index: 1, name: 'Pull', weekday: 'wed', date: '2026-01-07' }, 'You missed Pull on Wednesday. It fits in here.'],
      ['fit-2026-01-05-C1', 'Biceps Curl', { index: 1, name: 'Pull', weekday: 'wed', date: '2026-01-07' }, 'You missed Pull on Wednesday. It fits in here.'],
    ])
    assert.deepEqual(r.dropped.map((d: any) => [d.exercise.name, d.removed]), [['Dip', false]])
    assert.deepEqual(r.next, { week: '2026-01-05', index: 2, name: 'Legs', date: '2026-01-09' })
    assert.ok(!/"[a-z]+[A-Z]\w*":/.test(JSON.stringify(r)), 'no camelCase keys')

    const p = await call('get_workout_plan')
    assert.deepEqual(p.current_targets, [
      { day_index: 0, day: 'Push', exercise_index: 0, exercise: 'Bench Press (Barbell)', written: { weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 6 }, current: { weight_kg: 62.5, reps_min: 6, reps_max: 8, reps_goal: 6 } },
      { day_index: 2, day: 'Legs', exercise_index: 0, exercise: 'Squat (Barbell)', written: { weight_kg: 100, reps_min: 5, reps_max: 5, reps_goal: 5 }, current: { weight_kg: 102.5, reps_min: 5, reps_max: 5, reps_goal: 5 } },
    ])
    // The person's undo counts: the squat is back to what the plan writes.
    await undo(1, squat.change.id)
    assert.deepEqual((await call('get_workout_plan')).current_targets.map((t: any) => t.exercise), ['Bench Press (Barbell)'])
    // Assistants cannot undo, and the description tells them to start from the current targets.
    const tools = (await client.listTools()).tools
    assert.deepEqual(tools.map((t: any) => t.name).filter((n: string) => /undo|redo/.test(n)), ['undo_meal_delete'], 'only the meal one')
    assert.match(tools.find((t: any) => t.name === 'save_workout_plan')!.description!, /current_targets.*a new version resets every target/)
    await h.db.query('delete from plan_undos')
    await h.db.query('delete from workout_plans')
    assert.deepEqual((await call('get_workout_plan')).current_targets, [])
    await client.close()
  })
})
