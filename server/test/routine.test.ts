import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import type { DayProgress } from '../src/workouts/progress.js'
import { buildRoutine, canonicalRoutine, hashOf, ROUTINE_TITLE, sameRoutine } from '../src/workouts/routine.js'
import type { Catalogue, Target } from '../src/workouts/targets.js'

type Pain = DayProgress['exercises'][number]['pain']
type Eased = DayProgress['exercises'][number]['eased']
const entry = (exercise: object, target: Target, pain: Pain = null, setsAsked = (exercise as { sets: number }).sets, eased: Eased = null) => ({ exercise, setsAsked, target, pain, eased }) as unknown as DayProgress['exercises'][number]
const dayOf = (exercises: ReturnType<typeof entry>[], extra: Partial<DayProgress> = {}, fitted: unknown[] = []) =>
  ({ index: 0, name: 'Push', date: '2026-01-05', exercises, fitted, ...extra }) as unknown as DayProgress
const info = (type: string | null): Catalogue => ({ type, equipment: null, primary: null, secondary: [] })
const NONE = new Map<string, Catalogue>()

const BENCH = { name: 'Bench Press (Barbell)', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60, warmup_sets: 2, rest_s: 120, note: 'Slow down' }
const BENCH_TARGET = { weight_kg: 62.5, reps_min: 6, reps_max: 8, reps_goal: 8 }

describe('buildRoutine', () => {
  test('exercises in day order, with warm-ups, the target in force, rest and a note that says what to aim for', () => {
    const plank = { name: 'Plank', exercise_id: 'P1', sets: 2, duration_s: 45, weight_kg: 5 }
    const built = buildRoutine(dayOf([entry(BENCH, BENCH_TARGET), entry(plank, { duration_s: 60, weight_kg: 5 })]), NONE)
    const body = built.body!
    assert.equal(body.title, ROUTINE_TITLE)
    assert.equal(body.notes, 'Push, Monday 5 January\nUpdated by Pewceps. Changes you make here are replaced.')
    assert.deepEqual(body.exercises.map((e) => e.exercise_template_id), ['B1', 'P1'])
    const [bench, timed] = body.exercises
    assert.deepEqual(bench.sets.map((s) => s.type), ['warmup', 'warmup', 'normal', 'normal', 'normal'])
    assert.deepEqual(bench.sets[0], { type: 'warmup', weight_kg: null, reps: null, duration_seconds: null, rep_range: null })
    assert.deepEqual(bench.sets[2], { type: 'normal', weight_kg: 62.5, reps: null, duration_seconds: null, rep_range: { start: 6, end: 8 } })
    assert.equal(bench.rest_seconds, 120)
    assert.deepEqual(bench.pinned_notes, [{ content: 'Slow down\nAim for 8 reps' }])
    assert.deepEqual(timed.sets, [
      { type: 'normal', weight_kg: 5, reps: null, duration_seconds: 60, rep_range: null },
      { type: 'normal', weight_kg: 5, reps: null, duration_seconds: 60, rep_range: null },
    ])
    assert.deepEqual([timed.rest_seconds, timed.pinned_notes], [null, []])
    assert.deepEqual(built.preview, [
      'Bench Press (Barbell): 3 × 6–8 at 62.5 kg · 2 warm-up sets · rest 2 min · Slow down Aim for 8 reps',
      'Plank: 2 × 1 min at 5 kg',
    ])
    assert.deepEqual(built.skipped, [])
  })

  test('a single number of reps is reps, not a range; no goal above the minimum means no "aim" note; a day with no date names only the day', () => {
    const squat = { name: 'Squat', exercise_id: 'S1', sets: 1, reps_min: 5, reps_max: 5, warmup_sets: 1, rest_s: 45 }
    const row = { name: 'Row', exercise_id: 'R1', sets: 1, reps_min: 8, reps_max: 10, rest_s: 90 }
    const built = buildRoutine(dayOf([entry(squat, { reps_min: 5, reps_max: 5, reps_goal: 5 }), entry(row, { reps_min: 8, reps_max: 10 })], { date: null }), NONE)
    assert.equal(built.body!.notes, 'Push\nUpdated by Pewceps. Changes you make here are replaced.')
    const [a, b] = built.body!.exercises
    assert.deepEqual(a.sets[1], { type: 'normal', weight_kg: null, reps: 5, duration_seconds: null, rep_range: null })
    assert.deepEqual([a.pinned_notes, b.pinned_notes], [[], []])
    assert.deepEqual(built.preview, ['Squat: 1 × 5 · 1 warm-up set · rest 45 s', 'Row: 1 × 8–10 · rest 1 min 30 s'])
  })

  test('an easier week sends the sets asked, with the warm-ups as they are; the preview shows them', () => {
    const curl = { name: 'Curl', exercise_id: 'C1', sets: 4, reps_min: 10, reps_max: 12 }
    const built = buildRoutine(dayOf([entry(BENCH, BENCH_TARGET, null, 2)], {}, [{ exercise: curl, setsAsked: 2, target: { reps_min: 10, reps_max: 12, reps_goal: 10 } }]), NONE)
    const [bench, fitted] = built.body!.exercises
    assert.deepEqual(bench.sets.map((s) => s.type), ['warmup', 'warmup', 'normal', 'normal'])
    assert.equal(fitted.sets.length, 2)
    assert.deepEqual(built.preview, [
      'Bench Press (Barbell): 2 × 6–8 at 62.5 kg · 2 warm-up sets · rest 2 min · Slow down Aim for 8 reps',
      'Curl: 2 × 10–12',
    ])
  })

  test('the sets after pain come from the pain change (made from the sets asked), not from the sets asked', () => {
    const lighter = { kind: 'lighter', open: true, choiceId: 1, reason: 'x', prescription: { sets: 1, weight_kg: 50, reps_min: 6, reps_max: 8 }, replacement: null } as unknown as Pain
    const built = buildRoutine(dayOf([entry(BENCH, BENCH_TARGET, lighter, 2)]), NONE)
    assert.equal(built.body!.exercises[0].sets.filter((s) => s.type === 'normal').length, 1)
  })

  test('missed work fitted into the day comes after the day\'s own exercises', () => {
    const curl = { name: 'Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12 }
    const built = buildRoutine(dayOf([entry(BENCH, BENCH_TARGET)], {}, [{ exercise: curl, setsAsked: curl.sets, target: { reps_min: 10, reps_max: 12, reps_goal: 10 } }]), NONE)
    assert.deepEqual(built.body!.exercises.map((e) => e.exercise_template_id), ['B1', 'C1'])
  })

  test('an exercise with no Hevy id is skipped and named; with nothing left there is no body', () => {
    const odd = { name: 'Sled push', sets: 3, reps_min: 5, reps_max: 5 }
    const some = buildRoutine(dayOf([entry(odd, { reps_min: 5, reps_max: 5 }), entry(BENCH, BENCH_TARGET)]), NONE)
    assert.deepEqual([some.skipped, some.body!.exercises.length], [['Sled push'], 1])
    const none = buildRoutine(dayOf([entry(odd, { reps_min: 5, reps_max: 5 })]), NONE)
    assert.deepEqual(none, { body: null, skipped: ['Sled push'], preview: [] })
  })

  test('weight is left out for exercises that take none, and kept when Hevy\'s type is unknown or not stated', () => {
    const e = (id: string) => entry({ name: id, exercise_id: id, sets: 1, reps_min: 10, reps_max: 10 }, { weight_kg: 10, reps_min: 10, reps_max: 10 })
    const catalogue = new Map([['U', info('reps_only')], ['D', info('duration')], ['W', info('weight_reps')], ['N', info(null)]])
    const built = buildRoutine(dayOf([e('U'), e('D'), e('W'), e('N'), e('Z')]), catalogue)
    assert.deepEqual(built.body!.exercises.map((x) => x.sets[0].weight_kg), [null, null, 10, 10, 10])
  })

  describe('made easier for today', () => {
    test('says only "Lighter today", with the sets and weights of the day; an exercise that did not change keeps its note; missed work has none', () => {
      const eased = { sets: 3, target: BENCH_TARGET }
      const curl = { name: 'Curl', exercise_id: 'C1', sets: 2, reps_min: 10, reps_max: 12, note: 'Slow' }
      const built = buildRoutine(dayOf([entry(BENCH, { weight_kg: 57.5, reps_min: 6, reps_max: 8, reps_goal: 6 }, null, 2, eased), entry(curl, { reps_min: 10, reps_max: 12, reps_goal: 10 })], {}, [{ exercise: curl, setsAsked: 2, target: { reps_min: 10, reps_max: 12 } }]), NONE)
      const [bench, kept, fitted] = built.body!.exercises
      assert.deepEqual(bench.sets.filter((s) => s.type === 'normal').map((s) => s.weight_kg), [57.5, 57.5])
      assert.deepEqual(bench.pinned_notes, [{ content: 'Lighter today' }], 'no aim, no note of the plan, no reason')
      assert.deepEqual([kept.pinned_notes, fitted.pinned_notes], [[{ content: 'Slow' }], [{ content: 'Slow' }]])
      assert.deepEqual(built.preview[0], 'Bench Press (Barbell): 2 × 6–8 at 57.5 kg · 2 warm-up sets · rest 2 min · Lighter today')
      assert.doesNotMatch(JSON.stringify(built), /recover|sleep|heart|score|tired|rest day/i)
    })
  })

  describe('after pain', () => {
    const adjustment = (kind: 'lighter' | 'swap' | 'leave_out' | 'comeback', extra: object = {}) =>
      ({ kind, open: true, choiceId: 1, reason: 'The knee hurts', prescription: null, replacement: null, ...extra }) as unknown as Pain

    test('left out is not in the routine; swapped is the replacement with no weight and no note; lighter says only "Lighter today"', () => {
      const day = dayOf([
        entry(BENCH, BENCH_TARGET, adjustment('leave_out')),
        entry({ name: 'Leg Press', exercise_id: 'L1', sets: 3, reps_min: 10, reps_max: 12, weight_kg: 100, note: 'Knee tracks over toes' }, { weight_kg: 100, reps_min: 10, reps_max: 12, reps_goal: 12 }, adjustment('swap', { replacement: { id: 'L2', name: 'Leg Extension' } })),
        entry({ name: 'Squat', exercise_id: 'S1', sets: 4, reps_min: 5, reps_max: 5, weight_kg: 100, warmup_sets: 1, note: 'Shoulder blades together' }, { weight_kg: 100, reps_min: 5, reps_max: 5, reps_goal: 5 }, adjustment('lighter', { prescription: { sets: 3, weight_kg: 90, reps_min: 5, reps_max: 5 } })),
        entry({ name: 'Plank', exercise_id: 'P1', sets: 2, duration_s: 60 }, { duration_s: 60 }, adjustment('comeback', { open: false, prescription: { sets: 2, duration_s: 50 } })),
      ])
      const built = buildRoutine(day, NONE)
      const [swap, lighter, comeback] = built.body!.exercises
      assert.deepEqual(swap.exercise_template_id, 'L2')
      assert.deepEqual([swap.sets[0].weight_kg, swap.pinned_notes], [null, []])
      assert.deepEqual(lighter.sets.map((s) => [s.type, s.weight_kg]), [['warmup', null], ['normal', 90], ['normal', 90], ['normal', 90]])
      assert.deepEqual(lighter.pinned_notes, [{ content: 'Lighter today' }])
      assert.deepEqual(comeback.sets[0].duration_seconds, 50)
      assert.deepEqual(comeback.pinned_notes, [{ content: 'Lighter today' }])
      assert.deepEqual(built.preview, ['Leg Extension: 3 × 10–12', 'Squat: 3 × 5 at 90 kg · 1 warm-up set · Lighter today', 'Plank: 2 × 50 s · Lighter today'])
      // Nothing in what is sent or shown says why.
      assert.doesNotMatch(JSON.stringify(built), /pain|sore|injur|hurt|knee|shoulder/i)
    })
  })
})

describe('comparing with what Hevy holds', () => {
  const ours = () => buildRoutine(dayOf([entry(BENCH, BENCH_TARGET)]), NONE).body!

  test('Hevy\'s additions do not make a difference: indexes, exercise titles, ids of notes, extra null fields, a new time', () => {
    const body = ours()
    const hevy = {
      id: 'r1', folder_id: 12, updated_at: 'x', created_at: 'y', title: body.title, notes: `${body.notes}\n`,
      exercises: body.exercises.map((e, i) => ({
        ...e, index: i, title: 'Bench Press (Barbell)', notes: 'ignored when pinned notes exist',
        pinned_notes: e.pinned_notes.map((n) => ({ id: 'u', content: n.content, created_at: 'z' })),
        sets: e.sets.map((s, j) => ({ ...s, index: j, distance_meters: null, custom_metric: null })),
      })),
    }
    assert.ok(sameRoutine(hevy, body))
    assert.equal(hashOf(body), hashOf(ours()), 'the hash is the same for the same routine')
  })

  test('float noise in weights, null weights, and reps and rep_range both present are tolerated', () => {
    const body = ours()
    const noisy = canonicalRoutine({ ...body, exercises: body.exercises.map((e) => ({ ...e, sets: e.sets.map((s) => ({ ...s, weight_kg: s.weight_kg === null ? null : s.weight_kg + 1e-9, reps: s.rep_range ? s.rep_range.start : s.reps })) })) })
    assert.deepEqual(noisy, canonicalRoutine(body))
    const single = { exercises: [{ exercise_template_id: 'A', sets: [{ type: 'normal', weight_kg: 5, reps: 5 }] }] }
    const both = { exercises: [{ exercise_template_id: 'A', sets: [{ type: 'normal', weight_kg: 5.0000001, reps: 5, rep_range: { start: 5, end: 5 } }] }] }
    assert.ok(sameRoutine(single, both), 'a range whose ends meet is the same number of reps')
  })

  test('real differences are seen: weight, reps, a range, rest, notes, a set added, an exercise swapped, the title of the routine', () => {
    const body = ours()
    const change = (f: (r: any) => void) => {
      const copy = JSON.parse(JSON.stringify(body))
      f(copy)
      return sameRoutine(copy, body)
    }
    assert.equal(change((r) => (r.exercises[0].sets[2].weight_kg = 65)), false)
    assert.equal(change((r) => (r.exercises[0].sets[2].rep_range.end = 9)), false)
    assert.equal(change((r) => ((r.exercises[0].sets[2].rep_range = null), (r.exercises[0].sets[2].reps = 6))), false)
    assert.equal(change((r) => (r.exercises[0].rest_seconds = 60)), false)
    assert.equal(change((r) => (r.exercises[0].pinned_notes = [])), false)
    assert.equal(change((r) => r.exercises[0].sets.pop()), false)
    assert.equal(change((r) => (r.exercises[0].exercise_template_id = 'B2')), false)
    assert.equal(change((r) => (r.title = 'Mine')), false)
    assert.equal(change((r) => delete r.notes), true, 'Hevy never sends the routine\'s own notes back')
    assert.equal(change((r) => (r.exercises[0].sets[2].distance_meters = 100)), false)
  })

  test('sparse routines do not throw: nothing at all, the deprecated single note, a range with one end', () => {
    assert.deepEqual(canonicalRoutine({}), { title: '', exercises: [] })
    const old = canonicalRoutine({ exercises: [{ exercise_template_id: 'A', notes: 'One note' }, { exercise_template_id: 'B', notes: null }] })
    assert.deepEqual(old.exercises.map((e: { notes: string[]; sets: unknown[] }) => [e.notes, e.sets]), [[['One note'], []], [[], []]])
    const half = canonicalRoutine({ exercises: [{ exercise_template_id: 'A', sets: [{ type: 'normal', rep_range: { start: 8, end: null }, reps: null }] }] })
    assert.equal(half.exercises[0].sets[0].reps, 8)
  })
})
