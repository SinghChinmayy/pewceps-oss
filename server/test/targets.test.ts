import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import type { StoredPlan } from '../src/workouts/plan.js'
import type { DoneSet, DoneWorkout, PlanExercise } from '../src/workouts/sets.js'
import { easierSets, foldPlan, inWeek, isAssisted, isEasier, RULES, sameTarget, stepFor, targetBefore, weekNumber, withTarget, written, type Catalogue, type EntryFold, type Target } from '../src/workouts/targets.js'

// Day 0 is 2026-01-01 (a Thursday). Sessions are two days apart, so a plan of 26 weeks holds all the tests.
const START = '2026-01-01'
const dayN = (n: number) => new Date(Date.parse(`${START}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10)
const done = (reps: number | null, kg: number | null, type = 'normal'): DoneSet => ({ type, weightKg: kg, reps, durationS: null })
const hold = (s: number | null, kg: number | null = null): DoneSet => ({ type: 'normal', weightKg: kg, reps: null, durationS: s })
/** `x(3, 8, 60)`: three sets of 8 reps at 60 kg. */
const x = (n: number, reps: number | null, kg: number | null = null, type = 'normal') => Array.from({ length: n }, () => done(reps, kg, type))
const BENCH: PlanExercise = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 60 }

const workout = (i: number, sets: DoneSet[], extra: Partial<DoneWorkout> = {}, exerciseId: string | null = 'B1', title = 'Bench Press (Barbell)'): DoneWorkout => ({
  sourceId: 1,
  id: `w${i}`,
  title: 'Day',
  day: dayN(i * 2),
  at: Date.parse(`${dayN(i * 2)}T09:00:00Z`),
  exercises: [{ exerciseId, title, sets }],
  ...extra,
})
/** Before the plan starts, so it only tells the step: weights 57.5 and 60 are 2.5 apart. */
const PRIOR = workout(-100, [done(8, 57.5), done(8, 60)], { id: 'prior', day: '2025-11-01', at: Date.parse('2025-11-01T09:00:00Z') })

const planOf = (entry: PlanExercise, type: StoredPlan['plan_type'] = 'steady', more: PlanExercise[] = []): StoredPlan => ({
  title: 'T', plan_type: type, starts_on: START, weeks: 26, days: [{ name: 'A', weekday: 'thu', exercises: [entry, ...more] }],
})
interface Options { order?: (l: DoneWorkout[]) => DoneWorkout[]; type?: StoredPlan['plan_type']; catalogue?: [string, Partial<Catalogue>][]; undone?: string[]; prior?: DoneWorkout[]; version?: number; createdAt?: number; extra?: DoneWorkout[] }
function run(entry: PlanExercise, sessions: DoneSet[][], o: Options = {}): EntryFold {
  return foldPlan({
    plan: planOf(entry, o.type),
    version: o.version ?? 1,
    createdAt: o.createdAt ?? 0,
    workouts: (o.order ?? ((l) => l))([...(o.prior ?? [{ ...PRIOR, exercises: [{ ...PRIOR.exercises[0], exerciseId: entry.exercise_id ?? null, title: entry.name }] }]), ...sessions.map((s, i) => workout(i, s, {}, entry.exercise_id ?? null, entry.name)), ...(o.extra ?? [])]),
    catalogue: new Map((o.catalogue ?? []).map(([id, c]) => [id, { type: null, equipment: null, primary: null, secondary: [], ...c }])),
    undone: new Set(o.undone ?? []),
  })[0][0]
}
/** Weight and reps goal after each session. */
const trail = (f: EntryFold) => f.steps.map((s) => [s.after.weight_kg, s.after.reps_goal])
/** Each number is the only weight of its own workout; a list is one workout's sets. */
const stepFrom = (history: (number | number[])[], extra: Partial<Catalogue> = {}, e: PlanExercise = BENCH) =>
  stepFor(e, history.map((w, i) => workout(i, [w].flat().map((v) => done(8, v)))), { type: null, equipment: null, primary: null, secondary: [], ...extra })

describe('what counts as a workout for the plan', () => {
  test('warm-up and drop sets do not count, and an exercise with no working set is no exposure', () => {
    const f = run(BENCH, [[...x(3, 8, 60, 'warmup'), ...x(2, 8, 60, 'dropset')], [...x(3, 8, 60), ...x(1, 12, 100, 'dropset'), ...x(1, 12, 100, 'warmup')]])
    assert.equal(f.steps.length, 1)
    assert.deepEqual(trail(f), [[60, 9]])
  })

  test('a workout without the exercise is no exposure; one with only the entry\'s title still counts when the plan has no id', () => {
    const noId = { ...BENCH, exercise_id: undefined }
    const f = foldPlan({ plan: planOf(noId), version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(), workouts: [workout(0, x(3, 8, 60), {}, null, 'bench press (barbell)'), workout(1, x(3, 8, 60), {}, 'B1', 'Squat')] })[0][0]
    assert.equal(f.steps.length, 1)
  })

  test('version 1 counts from the start date; a later version only workouts after it was saved', () => {
    const before = workout(-1, x(3, 12, 60), { day: '2025-12-31', at: Date.parse('2025-12-31T09:00:00Z') })
    const sessions = [x(3, 8, 60), x(3, 8, 60), x(3, 8, 60)]
    assert.deepEqual(trail(run(BENCH, sessions, { extra: [before] })), [[60, 9], [60, 9], [60, 9]], 'a workout before the start date is not counted')
    // Saved at the end of day 2 (session 1 is on day 2): sessions 0 and 1 are before it.
    const saved = Date.parse(`${dayN(2)}T23:00:00Z`)
    const second = run(BENCH, sessions, { version: 2, createdAt: saved })
    assert.equal(second.steps.length, 1)
    assert.deepEqual([second.initial, second.final.reps_goal], [written(BENCH), 9])
    // The first version counts them all, whatever the time of saving.
    assert.equal(run(BENCH, sessions, { createdAt: Date.parse('2030-01-01T00:00:00Z') }).steps.length, 3)
    // A version saved after every workout starts clean.
    const clean = run(BENCH, sessions, { version: 3, createdAt: Date.parse('2030-01-01T00:00:00Z') })
    assert.deepEqual([clean.steps.length, clean.changes.length, clean.final], [0, 0, written(BENCH)])
  })

  test('a plan that has ended changes nothing: the workouts after its last week are not counted', () => {
    // 2026-01-01 is in the week of Monday 2025-12-29; two weeks end on 2026-01-12.
    const f = foldPlan({
      plan: { ...planOf(BENCH), weeks: 2 }, version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(),
      workouts: [workout(0, x(3, 8, 60)), workout(5, x(3, 8, 60), { day: '2026-01-11', at: Date.parse('2026-01-11T09:00:00Z') }), workout(6, x(3, 8, 60), { day: '2026-01-12', at: Date.parse('2026-01-12T09:00:00Z') })],
    })[0][0]
    assert.deepEqual(f.steps.map((s) => s.workout.id), ['w0', 'w5'])
  })
})

describe('weighted work', () => {
  const cases: [string, Partial<PlanExercise>, DoneSet[][], [number | undefined, number | undefined][]][] = [
    ['met: aim one rep above the lowest of the best sets', {}, [x(3, 8, 60), [done(10, 60), done(9, 60), done(8, 60)]], [[60, 9], [60, 9]]],
    ['met, but short of the top: capped at the top of the range', {}, [[done(12, 60), done(12, 60), done(11, 60)]], [[60, 12]]],
    ['extra weak sets do not matter', {}, [[done(9, 60), done(9, 60), done(9, 60), done(3, 60)]], [[60, 10]]],
    ['the top of the range on all sets: add a step, start the reps again', {}, [x(3, 12, 60)], [[62.5, 8]]],
    ['a heavier set than needed does not hurt the top of the range', {}, [[done(12, 60), done(14, 60), done(15, 62.5)]], [[62.5, 8]]],
    ['light build-up sets marked normal are never punished', {}, [[done(5, 40), done(5, 50), ...x(3, 8, 60)]], [[60, 9]]],
    ['build-up sets and too few working sets: nothing is missed, nothing changes', {}, [[done(5, 40), done(5, 50), done(8, 60), done(8, 60)], [done(5, 40), done(5, 50), done(8, 60), done(8, 60)]], [[60, 8], [60, 8]]],
    ['moved up: the Nth heaviest weight above the target at the minimum reps', {}, [x(3, 8, 65)], [[65, 9]]],
    ['moved up takes the weight the Nth best set reached', {}, [[done(8, 70), done(8, 65), done(8, 65), done(8, 62.5)]], [[65, 9]]],
    ['moved up and the top of the range: one combined change', {}, [x(3, 12, 65)], [[67.5, 8]]],
    ['not enough sets above the target to move up', {}, [[done(8, 65), done(8, 65), done(8, 60)]], [[60, 9]]],
    ['a beginner adds a step as soon as the sets are met', { name: 'Bench Press (Barbell)' }, [x(3, 8, 60)], [[62.5, 8]]],
  ]
  for (const [label, entry, sessions, expected] of cases) {
    test(label, () => {
      const beginner = label.startsWith('a beginner')
      assert.deepEqual(trail(run({ ...BENCH, ...entry }, sessions, { type: beginner ? 'beginner' : 'steady' })), expected)
    })
  }

  test('fewer sets than planned, all above the target: the target was too light, so it follows', () => {
    const f = run(BENCH, [[done(12, 40), done(8, 70), done(9, 65)]])
    assert.deepEqual(trail(f), [[65, 8]])
    assert.equal(f.changes[0].reason, 'You did 70 kg × 8, 65 kg × 9 on 1 Jan, above your 60 kg target, so the target is now 65 kg.')
    assert.deepEqual(trail(run(BENCH, [[done(8, 70)]])), [[60, 8]], 'one set is not enough')
    assert.deepEqual(trail(run({ ...BENCH, sets: 1 }, [[done(8, 70)]])), [[70, 9]], 'unless one is planned')
    assert.deepEqual(trail(run({ ...BENCH, weight_kg: 40 }, [x(2, 8, 60)], { type: 'blocks' })), [[40, 8]], 'no whole step fits under the ceiling of a block')
  })

  test('a heavier set with fewer reps counts as the reps it is worth at the target weight', () => {
    // 70 kg for 6 is worth 12 at 60 kg.
    const f = run(BENCH, [[done(12, 60), done(12, 60), done(6, 70)]])
    assert.deepEqual(trail(f), [[62.5, 8]])
    assert.equal(f.changes[0].reason, 'You did 60 kg × 12, 60 kg × 12, 70 kg × 6 on 1 Jan, so go up to 62.5 kg.')
    // 65 kg for 3 is worth 5 at 60 kg: still short, so with two sets of 8 it is not three good sets.
    assert.deepEqual(trail(run(BENCH, [[done(8, 60), done(8, 60), done(3, 65)]])), [[60, 8]])
  })

  test('each change has an id from the day, exercise and workout, the numbers, a reason with them, and the workout', () => {
    const f = run(BENCH, [x(3, 8, 60), x(3, 12, 60)])
    assert.deepEqual(f.changes.map((c) => [c.id, c.exercise, c.from, c.to, c.undone]), [
      ['d0-e0-1-w0', 'Bench Press (Barbell)', { weight_kg: 60, reps_min: 8, reps_max: 12, reps_goal: 8 }, { weight_kg: 60, reps_min: 8, reps_max: 12, reps_goal: 9 }, false],
      ['d0-e0-1-w1', 'Bench Press (Barbell)', { weight_kg: 60, reps_min: 8, reps_max: 12, reps_goal: 9 }, { weight_kg: 62.5, reps_min: 8, reps_max: 12, reps_goal: 8 }, false],
    ])
    assert.equal(f.changes[0].reason, 'You did 3 sets of 8 at 60 kg on 1 Jan, so aim for 9 reps next time.')
    assert.equal(f.changes[1].reason, 'You did 3 sets of 12 at 60 kg on 3 Jan, so go up to 62.5 kg.')
    assert.deepEqual(f.changes[1].workout, { sourceId: 1, id: 'w1', title: 'Day', day: '2026-01-03', at: Date.parse('2026-01-03T09:00:00Z') })
    assert.deepEqual(f.final, f.changes[1].to)
    assert.equal(run(BENCH, [[...x(2, 8, 60), done(10, 60)]]).changes[0].reason, 'You did 3 sets of 8–10 at 60 kg on 1 Jan, so aim for 9 reps next time.')
    assert.equal(run({ ...BENCH, sets: 1 }, [x(1, 8, 60)]).changes[0].reason, 'You did 1 set of 8 at 60 kg on 1 Jan, so aim for 9 reps next time.')
    assert.equal(run(BENCH, [x(3, 8, 65)]).changes[0].reason, 'You did 3 sets of 8 at 65 kg on 1 Jan, above your 60 kg target, so the target is now 65 kg.')
  })

  test('a repeat is not a change: the same sets again move nothing', () => {
    const f = run(BENCH, [x(2, 8, 60), x(2, 8, 60)])
    assert.deepEqual(f.changes, [])
    assert.deepEqual(trail(f), [[60, 8], [60, 8]])
  })

  test('big steps: 5 kg to 7.5 kg needs two more reps than the top first', () => {
    const small = { ...BENCH, weight_kg: 5 }
    const f = run(small, [x(3, 12, 5), x(3, 13, 5), x(3, 14, 5), x(3, 8, 7.5)], { prior: [workout(-1, [done(8, 5), done(8, 7.5)], { day: '2025-11-01', at: 1 })] })
    assert.deepEqual(trail(f), [[5, 13], [5, 14], [7.5, 8], [7.5, 9]])
    assert.equal(f.changes[2].reason, 'You did 3 sets of 14 at 5 kg on 5 Jan, so go up to 7.5 kg.')
    // A beginner does not add a step when it is a big one.
    assert.deepEqual(trail(run(small, [x(3, 8, 5)], { type: 'beginner' })), [[5, 9]])
  })

  test('odd stacks: the step is the smallest gap between the weights used', () => {
    const stack: PlanExercise = { name: 'Machine Press', exercise_id: 'M1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 100 }
    const history = [95.5, 100, 104.5].map((w, i) => workout(-1 - i, [done(8, w)], { day: '2025-11-01', at: 1 + i }, 'M1', 'Machine Press'))
    const f = foldPlan({ plan: planOf(stack), version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(), workouts: [...history, workout(0, x(3, 12, 100), {}, 'M1', 'Machine Press')] })[0][0]
    assert.equal(f.final.weight_kg, 104.5)
    // 19 kg to 23.5 kg: 4.5 kg is over a tenth of 19, so the reps go past the top first.
    const light: PlanExercise = { ...stack, weight_kg: 19 }
    const two = [19, 23.5].map((w, i) => workout(-1 - i, [done(8, w)], { day: '2025-11-01', at: 1 + i }, 'M1', 'Machine Press'))
    const g = foldPlan({ plan: planOf(light), version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(), workouts: [...two, workout(0, x(3, 14, 19), {}, 'M1', 'Machine Press')] })[0][0]
    assert.equal(g.final.weight_kg, 23.5)
  })

  test('two misses in a row cut the weight; one miss repeats', () => {
    const f = run(BENCH, [x(3, 6, 60), x(3, 6, 60)])
    assert.deepEqual(trail(f), [[60, 8], [57.5, 8]])
    assert.equal(f.changes[0].reason, 'You fell short of 8 reps at 60 kg in 2 workouts in a row (latest 3 Jan), so go down to 57.5 kg.')
    // The count starts again after a cut.
    assert.deepEqual(trail(run(BENCH, [x(3, 6, 60), x(3, 6, 60), x(3, 6, 57.5)])).map((t) => t[0]), [60, 57.5, 57.5])
    // Some sets fine and some not still counts as a miss: the planned number did not reach the minimum.
    assert.deepEqual(trail(run(BENCH, [[done(8, 60), done(8, 60), done(5, 60)], x(3, 6, 60)])).map((t) => t[0]), [60, 57.5])
  })

  test('an incomplete workout in between neither counts nor resets', () => {
    const incomplete = [done(8, 60), done(8, 60)]
    assert.deepEqual(trail(run(BENCH, [x(3, 6, 60), incomplete, x(3, 6, 60)])).map((t) => t[0]), [60, 60, 57.5])
  })

  test('a met workout between two misses resets the count', () => {
    assert.deepEqual(trail(run(BENCH, [x(3, 6, 60), x(3, 8, 60), x(3, 6, 60)])).map((t) => t[0]), [60, 60, 60])
  })

  test('the cut is a share of the weight rounded down to whole steps, at least one step, never to 0', () => {
    const cut = (weight: number, type: StoredPlan['plan_type'] = 'steady') => run({ ...BENCH, weight_kg: weight }, [x(3, 6, weight), x(3, 6, weight)], { type, prior: [workout(-1, [done(8, weight), done(8, weight + 2.5)], { day: '2025-11-01', at: 1 })] }).final.weight_kg
    assert.equal(cut(100), 92.5, '7.5 kg is three steps')
    assert.equal(cut(60), 57.5, '4.5 kg is one step and a bit')
    assert.equal(cut(20), 17.5, 'at least one step')
    assert.equal(cut(60, 'beginner'), 55, 'a beginner drops 10%: 6 kg is two steps')
    assert.equal(cut(5), 2.5)
    assert.equal(cut(2.5), 2.5, 'nothing can be cut: a step would reach 0')
    assert.equal(cut(1), 1)
  })

  test('lighter twice in a row moves the target down; once repeats', () => {
    const f = run(BENCH, [x(3, 8, 55), x(3, 8, 55)])
    assert.deepEqual(trail(f), [[60, 8], [55, 8]])
    assert.equal(f.changes[0].reason, 'You trained lighter than 60 kg in 2 workouts in a row (latest 3 Jan: 3 sets of 8 at 55 kg), so the target is now 55 kg.')
    // The Nth heaviest of the lighter sets.
    assert.equal(run(BENCH, [[done(8, 57.5), done(8, 55), done(8, 50), done(8, 45)], [done(8, 57.5), done(8, 55), done(8, 50), done(8, 45)]]).final.weight_kg, 50)
  })

  test('two lighter sets are enough, one is not; build-up sets, zero weights and too few reps do not count', () => {
    assert.deepEqual(trail(run(BENCH, [x(2, 8, 55), x(2, 8, 55)])).map((t) => t[0]), [60, 55])
    assert.deepEqual(trail(run(BENCH, [x(1, 8, 55), x(1, 8, 55)])).map((t) => t[0]), [60, 60])
    assert.equal(run(BENCH, [x(2, 8, 55), [done(12, 30), ...x(2, 8, 55)]]).final.weight_kg, 55, 'not the 30 kg build-up set')
    assert.deepEqual(trail(run(BENCH, [x(3, 8, null), x(3, 8, null)])).map((t) => t[0]), [60, 60])
    assert.deepEqual(trail(run(BENCH, [x(3, 5, 55), x(3, 5, 55)])).map((t) => t[0]), [60, 60], 'too few reps is not lighter work')
  })

  test('lighter and missed are counted apart, each in a row', () => {
    assert.deepEqual(trail(run(BENCH, [x(3, 8, 55), x(3, 6, 60), x(3, 8, 55)])).map((t) => t[0]), [60, 60, 60])
    assert.deepEqual(trail(run(BENCH, [x(3, 6, 60), x(3, 8, 55), x(3, 6, 60)])).map((t) => t[0]), [60, 60, 60])
    // An incomplete one in between counts for neither.
    assert.deepEqual(trail(run(BENCH, [x(3, 8, 55), x(2, 8, 60), x(3, 8, 55)])).map((t) => t[0]), [60, 60, 55])
  })
})

describe('no target weight', () => {
  const free: PlanExercise = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 8, reps_max: 12 }

  test('the first workout with weights sets it: the lightest of the heaviest sets that reached the minimum', () => {
    const f = run(free, [[done(8, 60), done(8, 55), done(8, 50), done(5, 70)]])
    assert.equal(f.final.weight_kg, 50)
    assert.equal(f.changes[0].reason, 'Set from your last workout: 60 kg × 8, 55 kg × 8, 50 kg × 8 on 1 Jan.')
    // Then the weight is judged like any other.
    assert.deepEqual(trail(run(free, [x(3, 8, 50), x(3, 12, 50)])), [[50, 8], [52.5, 8]])
  })

  test('build-up sets and sets with too few reps do not set the weight, and one good set is enough', () => {
    // As really logged: 15 kg to warm up, two sets of 25, and a try at 30.
    assert.equal(run(free, [[done(12, 15), done(8, 25), done(8, 25), done(3, 30)]]).final.weight_kg, 25)
    assert.equal(run(free, [[done(8, 60), done(8, null), done(8, null)]]).final.weight_kg, 60)
  })

  test('it waits while no set with weight reaches the minimum reps', () => {
    assert.deepEqual(run(free, [x(3, 5, 60)]).changes, [])
    assert.equal(run(free, [x(3, 5, 60), x(3, 8, 50)]).final.weight_kg, 50, 'the next workout can still set it')
  })
})

describe('bodyweight', () => {
  const pullUp: PlanExercise = { name: 'Pull Up', exercise_id: 'P1', sets: 3, reps_min: 6, reps_max: 10 }

  test('reps only: aim one above the lowest of the best sets, up to the top of the range', () => {
    const f = run(pullUp, [x(3, 6, null), x(3, 9, null), x(3, 10, null)])
    assert.deepEqual(trail(f), [[undefined, 7], [undefined, 10], [undefined, 10]])
    assert.equal(f.changes[0].reason, 'You did 3 sets of 6 on 1 Jan, so aim for 7 reps next time.')
  })

  test('at the top of the range it stays and says the weekly check-in can make it harder; any other result clears that', () => {
    const f = run(pullUp, [x(3, 10, null)])
    assert.equal(f.final.weight_kg, undefined)
    assert.match(f.note!, /You did 10 or more reps on all 3 sets on 1 Jan\. .*weekly check-in.*harder/)
    assert.equal(run(pullUp, [x(3, 10, null), x(3, 7, null)]).note, null)
    assert.equal(run(pullUp, [x(3, 8, null)]).note, null)
    // Already at the goal there is nothing to change, but the note stays.
    const again = run(pullUp, [x(3, 10, null), x(3, 10, null)])
    assert.equal(again.changes.length, 1)
    assert.match(again.note!, /harder/)
  })

  test('two misses in a row bring the aim back to the bottom of the range; at the bottom nothing changes', () => {
    assert.deepEqual(trail(run(pullUp, [x(3, 8, null), x(3, 4, null), x(3, 4, null)])), [[undefined, 9], [undefined, 9], [undefined, 6]])
    assert.deepEqual(run(pullUp, [x(3, 4, null), x(3, 4, null)]).changes, [])
    assert.deepEqual(trail(run(pullUp, [x(3, 8, null), x(3, 4, null), x(2, 8, null), x(3, 4, null)])).map((t) => t[1]), [9, 9, 9, 6])
    // Sets that are not enough but not short either change nothing.
    assert.deepEqual(run(pullUp, [x(2, 8, null)]).changes, [])
  })
})

describe('assisted exercises', () => {
  const assisted: PlanExercise = { name: 'Assisted Pull Up', exercise_id: 'A1', sets: 3, reps_min: 6, reps_max: 10, weight_kg: 30 }
  const type = { catalogue: [['A1', { type: 'bodyweight_assisted_reps' }]] as [string, Partial<Catalogue>][] }

  test('the weight is help, so it is never changed, however the sets went', () => {
    const f = run(assisted, [x(3, 10, 20), x(3, 10, 40), x(3, 6, 30), x(3, 4, 30), x(3, 4, 30)], type)
    assert.deepEqual(f.steps.map((s) => s.after.weight_kg), [30, 30, 30, 30, 30])
    assert.deepEqual(trail(f).map((t) => t[1]), [10, 10, 7, 7, 6])
    assert.match(run(assisted, [x(3, 10, 20)], type).note!, /harder/)
  })

  test('more help than the target does not count as reaching it; less does', () => {
    assert.deepEqual(run(assisted, [x(3, 8, 35)], type).changes, [], 'at 35 kg of help: not at target, not short')
    assert.deepEqual(trail(run(assisted, [x(3, 8, 25)], type)), [[30, 9]])
    assert.deepEqual(trail(run(assisted, [x(3, 8, null)], type)), [[30, 9]], 'no help at all')
    assert.deepEqual(trail(run(assisted, [x(3, 4, 30), x(3, 4, 30)], type)).map((t) => t[1]), [6, 6])
  })

  test('with no help target it is plain reps', () => {
    assert.deepEqual(trail(run({ ...assisted, weight_kg: undefined }, [x(3, 8, 35)], type)), [[undefined, 9]])
  })

  test('only a catalogue type that starts with bodyweight_assisted counts', () => {
    assert.deepEqual([undefined, { type: null }, { type: 'weight_reps' }, { type: 'bodyweight_assisted' }, { type: 'bodyweight_assisted_reps' }].map((c) => isAssisted(c && { type: c.type, equipment: null, primary: null, secondary: [] })), [false, false, false, true, true])
  })
})

describe('timed work', () => {
  const plank: PlanExercise = { name: 'Plank', exercise_id: 'K1', sets: 2, duration_s: 30 }

  test('time goes up 5 s, 10 s from a minute, and at most to twice the planned time', () => {
    const f = run(plank, [[hold(30), hold(40)], [hold(35), hold(35)], [hold(40), hold(40)], [hold(45), hold(45)], [hold(50), hold(50)], [hold(55), hold(55)], [hold(60), hold(60)], [hold(70), hold(70)]])
    assert.deepEqual(f.steps.map((s) => s.after.duration_s), [35, 40, 45, 50, 55, 60, 60, 60])
    assert.equal(f.changes[0].reason, 'You did 2 sets of 30–40 s on 1 Jan, so go up to 35 s.')
    // 60 s planned: +10 s from the start.
    assert.deepEqual(run({ ...plank, duration_s: 60 }, [[hold(60), hold(60)], [hold(70), hold(70)]]).steps.map((s) => s.after.duration_s), [70, 80])
  })

  test('two misses cut it by a tenth, on a grid of 5 s; one repeats', () => {
    assert.deepEqual(run(plank, [[hold(20), hold(20)], [hold(20), hold(20)]]).steps.map((s) => s.after.duration_s), [30, 25])
    assert.equal(run(plank, [[hold(20), hold(20)], [hold(20), hold(20)]]).changes[0].reason, 'You fell short of 30 s in 2 workouts in a row (latest 3 Jan), so go down to 25 s.')
    assert.deepEqual(run({ ...plank, duration_s: 100 }, [[hold(20), hold(20)], [hold(20), hold(20)]]).steps.map((s) => s.after.duration_s), [100, 90])
    assert.deepEqual(run({ ...plank, duration_s: 5 }, [[hold(2), hold(2)], [hold(2), hold(2)]]).steps.map((s) => s.after.duration_s), [5, 5], 'nothing left to cut')
    assert.deepEqual(run(plank, [[hold(20), hold(20)], [hold(35)], [hold(20), hold(20)]]).steps.map((s) => s.after.duration_s), [30, 30, 25])
  })

  test('sets with no time or too few do not count; a loaded hold needs the weight too', () => {
    assert.deepEqual(run(plank, [[hold(30)]]).changes, [], 'one set of two')
    const loaded = { ...plank, weight_kg: 10 }
    assert.deepEqual(run(loaded, [[hold(30, 5), hold(30, 5)]]).changes, [], 'too light is not short either')
    assert.equal(run(loaded, [[hold(30, 10), hold(30, 12.5)]]).final.duration_s, 35)
    assert.equal(run(loaded, [[hold(30, 10), hold(30, 12.5)]]).final.weight_kg, 10, 'never the weight')
    assert.deepEqual(run(loaded, [[hold(20, 10), hold(20, 10)], [hold(20, 10), hold(20, 10)]]).steps.map((s) => s.after.duration_s), [30, 25])
  })
})

describe('plan types', () => {
  test('blocks never raise the weight more than 5% above the written one', () => {
    const f = run(BENCH, [x(3, 12, 60), x(3, 12, 62.5), x(3, 12, 63), x(3, 12, 63)], { type: 'blocks' })
    assert.deepEqual(trail(f), [[62.5, 8], [62.5, 12], [63, 8], [63, 12]], 'the ceiling is 63 kg, and another whole step would pass it')
    assert.equal(f.changes[1].reason, 'You did 3 sets of 12 at 62.5 kg on 3 Jan, so aim for 12 reps next time.')
    // A strong workout does not jump the ceiling either: it goes up by the whole steps that fit. And an unweighted plan has no ceiling.
    assert.equal(run(BENCH, [x(3, 8, 80)], { type: 'blocks' }).final.weight_kg, 62.5)
    assert.equal(run(BENCH, [x(3, 8, 80)]).final.weight_kg, 80)
    assert.equal(run({ ...BENCH, weight_kg: undefined }, [x(3, 8, 80)], { type: 'blocks' }).final.weight_kg, 80)
    // 62.5 kg written: the ceiling is 65.625, kept on the 0.25 kg grid.
    assert.equal(run({ ...BENCH, weight_kg: 62.5 }, [x(3, 12, 62.5), x(3, 12, 65), x(3, 12, 65.5)], { type: 'blocks' }).final.weight_kg, 65.5)
  })

  test('a beginner plan cuts 10% after two misses and adds a step when the sets are met', () => {
    assert.deepEqual(trail(run(BENCH, [x(3, 8, 60), x(3, 8, 62.5)], { type: 'beginner' })), [[62.5, 8], [65, 8]])
  })
})

describe('the same exercise on several days', () => {
  const heavy: PlanExercise = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 3, reps_max: 5, weight_kg: 100 }
  const light: PlanExercise = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 70 }
  const squat = (i: number, sets: DoneSet[], dayIndex: number, title: string): DoneWorkout => ({
    ...workout(i, sets, { title }, 'S1', 'Squat (Barbell)'), day: dayN(dayIndex), at: Date.parse(`${dayN(dayIndex)}T09:00:00Z`),
  })
  // Weeks start on a Monday: day 4 is Monday 2026-01-05 and day 7 is Thursday the 8th.
  const two = (type: StoredPlan['plan_type'], a = heavy, b = light): StoredPlan => ({
    title: 'T', plan_type: type, starts_on: '2026-01-05', weeks: 8,
    days: [{ name: 'Heavy', weekday: 'mon', exercises: [a] }, { name: 'Light', weekday: 'thu', exercises: [b] }],
  })
  const fold = (plan: StoredPlan, workouts: DoneWorkout[]) => foldPlan({ plan, version: 1, createdAt: 0, workouts, catalogue: new Map(), undone: new Set() })

  test('each day\'s entry counts only the workouts matched to its own day, so heavy and light progress apart', () => {
    for (const type of ['heavy_light', 'steady'] as const) {
      const f = fold(two(type), [
        squat(0, x(3, 5, 100), 4, 'Heavy'), squat(1, x(3, 12, 70), 7, 'Light'),
        squat(2, x(3, 5, 102.5), 11, 'Heavy'), squat(3, x(3, 12, 72.5), 14, 'Light'),
      ])
      assert.deepEqual([f[0][0].final.weight_kg, f[1][0].final.weight_kg], [105, 75], type)
      assert.deepEqual(f[0][0].steps.map((s) => s.workout.id), ['w0', 'w2'])
      assert.deepEqual(f[1][0].steps.map((s) => s.workout.id), ['w1', 'w3'])
    }
  })

  test('heavy and light days are kept apart even when both are written alike', () => {
    const same = fold(two('heavy_light', heavy, { ...heavy }), [squat(0, x(3, 5, 100), 4, 'Heavy'), squat(1, x(3, 5, 100), 7, 'Light')])
    assert.deepEqual([same[0][0].steps.length, same[1][0].steps.length], [1, 1])
  })

  test('when the entries are written alike, every workout counts for each, extras included', () => {
    const f = fold(two('steady', heavy, { ...heavy }), [squat(0, x(3, 5, 100), 4, 'Heavy'), { ...squat(1, x(3, 5, 102.5), 9, 'Walk'), title: 'Something else' }])
    assert.deepEqual([f[0][0].steps.length, f[1][0].steps.length], [2, 2])
    assert.deepEqual(f[0][0].final, f[1][0].final)
    // A different exercise on another day is none of its business.
    const other = fold(two('steady', heavy, { ...light, exercise_id: 'S2', name: 'Front Squat' }), [squat(0, x(3, 5, 100), 4, 'Heavy')])
    assert.deepEqual([other[0][0].steps.length, other[1][0].steps.length], [1, 0])
  })

  test('the same exercise twice in one day, written differently, takes the sets in turn', () => {
    const plan: StoredPlan = { title: 'T', plan_type: 'steady', starts_on: '2026-01-05', weeks: 8, days: [{ name: 'Heavy', weekday: 'mon', exercises: [{ ...heavy, sets: 2 }, { ...light, sets: 2, weight_kg: 60 }] }] }
    const f = fold(plan, [squat(0, [...x(2, 5, 100), ...x(2, 12, 60)], 4, 'Heavy')])
    assert.deepEqual([f[0][0].final.weight_kg, f[0][1].final.weight_kg], [102.5, 62.5])
  })
})

describe('easier weeks', () => {
  // The plan starts on Thursday 2026-01-01, so week 1 is 29 Dec to 4 Jan, week 2 is 5 to 11 Jan and week 3 is 12 to 18 Jan.
  // Session i is on day 2i: sessions 0 and 1 are in week 1, 2 to 5 in week 2, 6 and 7 in week 3.
  const easierPlan = (weeks: number[] | undefined, type: StoredPlan['plan_type'] = 'steady'): StoredPlan => ({ ...planOf(BENCH, type), ...(weeks ? { easier_weeks: weeks } : {}) })
  const fold = (plan: StoredPlan, sessions: DoneSet[][], skip: number[] = []) =>
    foldPlan({ plan, version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(), workouts: [PRIOR, ...sessions.flatMap((s, i) => (skip.includes(i) ? [] : [workout(i, s)]))] })[0][0]
  const good = x(3, 8, 60)
  const poor = x(3, 3, 60)
  const lighter = x(3, 10, 50)
  const heavier = x(3, 12, 80)

  test('the sets asked are the planned sets less 40%, rounded, and at least one; the share is one of the rules', () => {
    assert.equal(RULES.easierWeekCut, 0.4)
    assert.deepEqual([1, 2, 3, 4, 5, 6, 8, 10, 20].map(easierSets), [1, 1, 2, 2, 3, 4, 5, 6, 12])
    const same = inWeek(BENCH, false)
    assert.equal(same, BENCH, 'a normal week is the entry itself')
    assert.deepEqual(inWeek(BENCH, true), { ...BENCH, sets: 2 })
  })

  test('the week number counts from the week of the start date, and only the plan\'s list makes a week easier', () => {
    const plan = easierPlan([2, 4])
    assert.deepEqual(['2025-12-22', '2025-12-29', '2026-01-05', '2026-01-12', '2026-01-19'].map((w) => weekNumber(plan, w)), [0, 1, 2, 3, 4])
    assert.deepEqual([1, 2, 3, 4, 5].map((n) => isEasier(plan, n)), [false, true, false, true, false])
    assert.deepEqual([1, 2].map((n) => isEasier(easierPlan(undefined), n)), [false, false], 'a plan written before easier weeks has none')
  })

  test('workouts of an easier week change nothing, however they went: not a step up, a miss, lighter work or heavier work', () => {
    const reference = fold(easierPlan(undefined), [good, good, poor, poor, poor, poor, good, good], [2, 3, 4, 5])
    for (const week of [[good, good, good, good], [poor, poor, poor, poor], [lighter, lighter, lighter, lighter], [heavier, heavier, heavier, heavier], [good, poor, lighter, heavier]]) {
      const f = fold(easierPlan([2]), [good, good, ...week, good, good])
      assert.deepEqual(f.steps.map((s) => s.workout.id), ['w0', 'w1', 'w6', 'w7'])
      assert.deepEqual([f.final, f.changes.map((c) => c.id)], [reference.final, reference.changes.map((c) => c.id)])
    }
  })

  test('the workout after an easier week carries on from before it', () => {
    const f = fold(easierPlan([2]), [good, good, heavier, heavier, heavier, heavier, good])
    // 8 reps on all sets aim for 9 next time; the heavy workouts of the easier week did not move the weight.
    assert.deepEqual(f.steps.map((s) => [s.workout.id, s.after.weight_kg, s.after.reps_goal]), [['w0', 60, 9], ['w1', 60, 9], ['w6', 60, 9]])
  })

  test('without the plan\'s mark the same workouts do count', () => {
    const f = fold(easierPlan(undefined), [good, good, heavier, heavier, heavier, heavier, good])
    assert.equal(f.steps.length, 7)
    assert.ok(f.final.weight_kg! > 60)
  })

  test('the week is Monday to Sunday on the local days of the workouts: Sunday night is the end of the easier week', () => {
    const sunday = workout(50, heavier, { id: 'sun', day: '2026-01-11', at: Date.parse('2026-01-12T05:00:00Z') }) // Sunday night in Los Angeles
    const monday = workout(51, heavier, { id: 'mon', day: '2026-01-12', at: Date.parse('2026-01-12T08:30:00Z') })
    const f = foldPlan({ plan: easierPlan([2]), version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(), workouts: [PRIOR, sunday, monday] })[0][0]
    assert.deepEqual(f.steps.map((s) => s.workout.id), ['mon'], 'Sunday is week 2, Monday starts week 3')
  })

  test('split entries (heavy and light days, or the same exercise written differently) leave the easier week out too', () => {
    const heavy: PlanExercise = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 3, reps_max: 5, weight_kg: 100 }
    const light: PlanExercise = { name: 'Squat (Barbell)', exercise_id: 'S1', sets: 3, reps_min: 8, reps_max: 12, weight_kg: 70 }
    const squat = (i: number, sets: DoneSet[], dayIndex: number, title: string): DoneWorkout => ({
      ...workout(i, sets, { title }, 'S1', 'Squat (Barbell)'), day: dayN(dayIndex), at: Date.parse(`${dayN(dayIndex)}T09:00:00Z`),
    })
    // Week 1 starts on Monday 2026-01-05 (day 4); day 11 is in week 2 (the easier week) and day 18 in week 3.
    for (const type of ['heavy_light', 'steady'] as const) {
      const plan: StoredPlan = {
        title: 'T', plan_type: type, starts_on: '2026-01-05', weeks: 8, easier_weeks: [2],
        days: [{ name: 'Heavy', weekday: 'mon', exercises: [heavy] }, { name: 'Light', weekday: 'thu', exercises: [light] }],
      }
      const f = foldPlan({
        plan, version: 1, createdAt: 0, catalogue: new Map(), undone: new Set(),
        workouts: [squat(0, x(3, 5, 100), 4, 'Heavy'), squat(1, x(3, 12, 70), 7, 'Light'), squat(2, x(3, 5, 150), 11, 'Heavy'), squat(3, x(3, 12, 100), 14, 'Light'), squat(4, x(3, 5, 102.5), 18, 'Heavy'), squat(5, x(3, 12, 72.5), 21, 'Light')],
      })
      assert.deepEqual([f[0][0].steps.map((s) => s.workout.id), f[1][0].steps.map((s) => s.workout.id)], [['w0', 'w4'], ['w1', 'w5']], type)
      assert.deepEqual([f[0][0].final.weight_kg, f[1][0].final.weight_kg], [105, 75], type)
    }
  })

  test('each version leaves out the easier weeks of its own plan', () => {
    // Version 2 (saved on day 9, in week 2) has no easier week: it counts the workouts after it was saved, in week 2 as well.
    const workouts = [PRIOR, workout(0, good), workout(1, good), workout(5, heavier), workout(6, heavier)]
    const mine = (plan: StoredPlan, version: number, createdAt: number) => foldPlan({ plan, version, createdAt, catalogue: new Map(), undone: new Set(), workouts })[0][0]
    const saved = Date.parse(`${dayN(9)}T00:00:00Z`)
    assert.deepEqual(mine(easierPlan([2]), 2, saved).steps.map((s) => s.workout.id), ['w6'], 'week 2 is easier in this version: w5 (day 10) is out, w6 is in week 3')
    assert.deepEqual(mine(easierPlan(undefined), 2, saved).steps.map((s) => s.workout.id), ['w5', 'w6'])
  })
})

describe('edits in Hevy, undo and order', () => {
  test('a workout edited or deleted in Hevy corrects the targets', () => {
    const sessions = [x(3, 12, 60), x(3, 12, 62.5)]
    assert.equal(run(BENCH, sessions).final.weight_kg, 65)
    assert.equal(run(BENCH, [sessions[0]]).final.weight_kg, 62.5, 'the second workout was deleted')
    assert.equal(run(BENCH, [sessions[0], x(3, 8, 62.5)]).final.weight_kg, 62.5, 'the second was edited down: moved up, not top')
    assert.deepEqual(run(BENCH, [[], sessions[1]]).steps.length, 1, 'the first has no sets left')
  })

  test('undoing a change keeps the target from before it, and the later workouts carry on from there', () => {
    const sessions = [x(3, 12, 60), x(3, 12, 62.5), x(3, 12, 65)]
    const all = run(BENCH, sessions)
    assert.deepEqual(all.changes.map((c) => c.to.weight_kg), [62.5, 65, 67.5])
    const middle = run(BENCH, sessions, { undone: ['d0-e0-1-w1'] })
    // w1 is undone: the target stays 62.5 after it, w2 (12 reps at 65) moves up to 65 and then to 67.5.
    assert.deepEqual(middle.changes.map((c) => [c.id, c.undone, c.from.weight_kg, c.to.weight_kg]), [
      ['d0-e0-1-w0', false, 60, 62.5], ['d0-e0-1-w1', true, 62.5, 65], ['d0-e0-1-w2', false, 62.5, 67.5],
    ])
    assert.equal(middle.final.weight_kg, 67.5)
    assert.deepEqual(middle.steps.map((s) => s.after.weight_kg), [62.5, 62.5, 67.5])
    // Undoing the first: the later workouts, at heavier weights, move the target up on their own.
    const first = run(BENCH, sessions, { undone: ['d0-e0-1-w0'] })
    assert.deepEqual(first.changes.map((c) => c.undone), [true, false, false])
    assert.equal(first.steps[0].after.weight_kg, 60)
    // Undoing the last leaves the one before.
    assert.equal(run(BENCH, sessions, { undone: ['d0-e0-1-w2'] }).final.weight_kg, 65)
    // An id that is not a change does nothing.
    assert.deepEqual(run(BENCH, sessions, { undone: ['nope'] }).changes, all.changes)
  })

  test('the order the workouts come in changes nothing', () => {
    const sessions = [x(3, 12, 60), x(3, 8, 62.5), x(3, 6, 62.5), x(3, 6, 62.5), x(3, 12, 62.5)]
    const base = [PRIOR, ...sessions.map((s, i) => workout(i, s)), workout(9, x(3, 12, 65), { day: dayN(2), at: Date.parse(`${dayN(2)}T09:00:00Z`) })]
    const answer = (list: DoneWorkout[]) => JSON.stringify(foldPlan({ plan: planOf(BENCH), version: 1, createdAt: 0, workouts: list, catalogue: new Map(), undone: new Set() }))
    const expected = answer(base)
    for (const shuffled of [[...base].reverse(), [base[3], base[0], base[6], base[1], base[5], base[2], base[4]], [...base].sort((a, b) => a.id.localeCompare(b.id))]) assert.equal(answer(shuffled), expected)
    // Workouts at the same moment are told apart by source and id.
    const tie = [workout(0, x(3, 12, 60)), { ...workout(0, x(3, 12, 62.5)), id: 'a' }, { ...workout(0, x(3, 12, 65)), sourceId: 0 }]
    assert.equal(answer([...tie].reverse()), answer(tie))
  })

  test('targetBefore is the target after the last workout before the given one', () => {
    const f = run(BENCH, [x(3, 12, 60), x(3, 12, 62.5)])
    assert.deepEqual([workout(0, []), workout(1, []), workout(2, [])].map((w) => targetBefore(f, w).weight_kg), [60, 62.5, 65])
    // A workout between the two sees the first one's result.
    assert.equal(targetBefore(f, workout(0, [], { at: workout(0, []).at + 1 })).weight_kg, 62.5)
  })

  test('written, sameTarget and withTarget', () => {
    assert.deepEqual(written(BENCH), { weight_kg: 60, reps_min: 8, reps_max: 12, reps_goal: 8 })
    assert.deepEqual(written({ name: 'Plank', sets: 2, duration_s: 30 }), { duration_s: 30 })
    assert.equal(sameTarget(written(BENCH), written(BENCH)), true)
    assert.equal(sameTarget(written(BENCH), { ...written(BENCH), reps_goal: 9 }), false)
    assert.deepEqual(withTarget(BENCH, { weight_kg: 65, reps_min: 8, reps_max: 12, reps_goal: 9 }), { ...BENCH, weight_kg: 65 })
    assert.equal(withTarget(BENCH, { duration_s: 30 }).weight_kg, undefined)
  })
})

describe('the step', () => {
  test('the smallest gap between distinct weights used, when it is between 1 and 5 kg', () => {
    assert.equal(stepFrom([20, 22.5, 25, 30]), 2.5)
    assert.equal(stepFrom([20, 21]), 1)
    assert.equal(stepFrom([20, 25]), 5)
    assert.equal(stepFrom([20, 30]), 2.5, 'over 5 kg says nothing about the smallest step')
    assert.equal(stepFrom([19, 23.5, 28]), 4.5)
    assert.equal(stepFrom([20, 21.1]), 1, 'on the 0.25 grid')
    assert.equal(stepFrom([20, 21.4]), 1.25, 'rounded down, never past the next weight')
    assert.equal(stepFrom([20, 20, 20]), RULES.defaultStep, 'one weight: no gap')
    assert.equal(stepFrom([]), RULES.defaultStep)
  })

  test('build-up sets in one workout do not make the step bigger, but can show a smaller one', () => {
    assert.equal(stepFrom([[40, 50, 60]]), 2.5)
    assert.equal(stepFrom([[50, 55, 60], [50, 55, 60]]), 2.5)
    assert.equal(stepFrom([[50, 55, 60], [55, 60, 65]]), 5, 'the top sets went from 60 to 65')
    assert.equal(stepFrom([[20, 22], [30]]), 2)
  })

  test('otherwise by equipment: kettlebells 4 kg, everything else 2.5 kg', () => {
    assert.equal(stepFrom([20, 20.5]), 2.5, 'under 1 kg is noise or microplates, not a step')
    assert.equal(stepFrom([10, 25]), 2.5, 'too far apart')
    assert.equal(stepFrom([10, 25], { equipment: 'kettlebell' }), 4)
    assert.equal(stepFrom([20, 22], { equipment: 'kettlebell' }), 2, 'what was used wins')
    assert.equal(stepFrom([], { equipment: 'barbell' }), 2.5)
  })

  test('null and zero weights, warm-ups and other exercises are ignored', () => {
    const history = [workout(0, [done(8, null), done(8, 0), done(8, 20), done(8, 25, 'warmup'), done(8, 21.5, 'dropset')], {}, 'B1'), workout(1, [done(8, 24)], {}, 'B1')]
    history.push(workout(2, [done(8, 21)], {}, 'X1', 'Other'))
    assert.equal(stepFor(BENCH, history, undefined), 4)
  })

  test('floating-point noise is cleaned: 62.5 and 60.1 are not 2.3999999 apart', () => {
    assert.equal(stepFrom([60.1, 62.6]), 2.5)
    assert.equal(stepFrom([60.1, 62.5]), 2.25)
  })
})

describe('whatever the history, the targets stay sane (seeded random histories)', () => {
  /** A small seeded generator, so a failure can be replayed. */
  function random(seed: number) {
    let a = seed
    return () => {
      a = (a + 0x6d2b79f5) | 0
      let t = Math.imul(a ^ (a >>> 15), 1 | a)
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296
    }
  }
  const types = ['beginner', 'steady', 'build_up', 'heavy_light', 'blocks'] as const

  test('finite, positive, on a grid, and never moving further than the rules allow in one workout', () => {
    for (let seed = 1; seed <= 300; seed++) {
      const r = random(seed)
      const pick = <T,>(list: readonly T[]) => list[Math.floor(r() * list.length)]
      const int = (lo: number, hi: number) => lo + Math.floor(r() * (hi - lo + 1))
      const kind = pick(['weighted', 'weighted', 'free', 'bodyweight', 'assisted', 'timed'] as const)
      const min = int(1, 12)
      const planned: PlanExercise = {
        name: 'X', exercise_id: 'X1', sets: int(1, 5),
        ...(kind === 'timed' ? { duration_s: int(5, 120) } : { reps_min: min, reps_max: min + int(0, 6) }),
        ...(kind === 'weighted' || kind === 'assisted' ? { weight_kg: int(1, 600) / 4 } : {}),
      }
      const base = planned.weight_kg ?? int(4, 300) / 4
      const sessions = Array.from({ length: int(1, 14) }, () =>
        Array.from({ length: int(1, 7) }, (): DoneSet => {
          const type = pick(['normal', 'normal', 'normal', 'normal', 'warmup', 'dropset'])
          const weight = kind === 'bodyweight' ? (r() < 0.2 ? int(1, 40) / 4 : null) : r() < 0.1 ? null : Math.max(0.25, base + (int(-12, 12) * 2.5) / 2)
          return { type, weightKg: weight, reps: r() < 0.05 ? null : int(0, 20), durationS: kind === 'timed' ? (r() < 0.05 ? null : int(0, 200)) : null }
        }),
      )
      const planType = pick(types)
      const opts: Options = { type: planType, catalogue: [['X1', { type: kind === 'assisted' ? 'bodyweight_assisted_reps' : 'weight_reps', equipment: pick(['barbell', 'kettlebell']) }]], prior: r() < 0.5 ? [PRIOR] : [] }
      const f = run(planned, sessions, opts)
      const label = `seed ${seed} (${kind}, ${planType})`
      const used = sessions.flat().map((s) => s.weightKg ?? 0)
      let before: Target = f.initial
      for (const [i, { after }] of f.steps.entries()) {
        for (const v of Object.values(after)) assert.ok(Number.isFinite(v) && v > 0, `${label}: ${JSON.stringify(after)}`)
        if (after.weight_kg !== undefined) {
          assert.equal(after.weight_kg % 0.25, 0, `${label}: ${after.weight_kg} is off the 0.25 kg grid`)
          // Up: at most to the heaviest set done (or the weight there was) plus one step of at most 5 kg; or down.
          const heaviest = Math.max(before.weight_kg ?? 0, ...f.steps[i].workout.exercises[0].sets.map((s) => s.weightKg ?? 0))
          assert.ok(after.weight_kg <= heaviest + 5, `${label}: ${before.weight_kg} to ${after.weight_kg}`)
          if (kind === 'assisted' || kind === 'timed') assert.equal(after.weight_kg, before.weight_kg, `${label}: the weight must not change`)
          if (planType === 'blocks' && planned.weight_kg !== undefined && after.weight_kg > before.weight_kg!) assert.ok(after.weight_kg <= planned.weight_kg * 1.05, `${label}: over the blocks ceiling`)
        }
        if (after.reps_goal !== undefined) assert.ok(after.reps_goal >= planned.reps_min! && after.reps_goal <= planned.reps_max! + RULES.bigStepExtraReps, `${label}: goal ${after.reps_goal}`)
        if (after.duration_s !== undefined) {
          assert.ok(after.duration_s <= Math.max(planned.duration_s! * RULES.timedMaxTimes, before.duration_s!) && after.duration_s <= before.duration_s! + RULES.timedLongStep, `${label}: time ${before.duration_s} to ${after.duration_s}`)
          assert.ok(after.duration_s >= Math.min(5, planned.duration_s!), `${label}: time ${after.duration_s}`)
        }
        before = after
      }
      assert.ok(used.every((w) => w >= 0))
      assert.equal(f.changes.every((c) => !sameTarget(c.from, c.to) && c.reason.length > 0), true, label)
      // The order of the input never matters.
      const shuffled = run(planned, sessions, { ...opts, order: (l) => l.map((w) => [r(), w] as const).sort((a, b) => a[0] - b[0]).map(([, w]) => w) })
      assert.equal(JSON.stringify(shuffled), JSON.stringify(f), label)
    }
  })
})
