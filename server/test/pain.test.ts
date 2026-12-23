import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import {
  adjustmentReason, adjustments, adviceText, askState, bandOf, checkTarget, dayDiff, dayId, doneKey, episodesInWindow, exercisesOf, findDue, isJoint, jointWord, KINDS, labelOf, lighten, mostCareful, nextDay, noFacts,
  noteFor, NHS_JOINT_PAIN, PAIN_RULES, painNotes, resolve, sameExercise, shortDay, sorenessLine, swapOptions, trained, usageOf, warningFor,
  type Choice, type DayOutline, type Episode, type Label, type Since, type World,
} from '../src/workouts/pain.js'
import type { DoneWorkout, PlanExercise } from '../src/workouts/sets.js'

const HOUR = 3_600_000
const at = (day: string, time = '12:00:00') => Date.parse(`${day}T${time}Z`)
const plus = (day: string, n: number) => new Date(Date.parse(`${day}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10)

/** An episode of the shoulder: reports are [day, score]. */
let nextId = 1
function ep(reports: [string, number][], extra: Partial<Episode> = {}): Episode {
  return {
    id: nextId++, joint: 'shoulder', since: 'new', longTerm: false, closedAt: null, closedDay: null,
    reports: reports.map(([day, score]) => ({ at: at(day), day, score, exercises: [{ key: 'B1', name: 'Bench Press (Barbell)' }], warned: false })),
    ...extra,
  }
}
const closed = (reports: [string, number][], day: string, extra: Partial<Episode> = {}) => ep([...reports, [day, 0]], { closedAt: at(day), closedDay: day, ...extra })

describe('labels', () => {
  const label = (e: Episode, all: Episode[] = [e], unanswered = false) => labelOf(e, all, unanswered)

  test('new until a report says more: time alone never moves a label up', () => {
    assert.equal(label(ep([['2026-01-01', 5]])), 'new')
    // The same single report, whatever "today" is: nothing in the rules reads the clock.
    assert.equal(labelOf(ep([['2025-01-01', 5]]), [], false), 'new')
  })

  test('ongoing: a report at least 14 days after the first (13 is still new)', () => {
    assert.equal(label(ep([['2026-01-01', 5], ['2026-01-14', 4]])), 'new')
    assert.equal(label(ep([['2026-01-01', 5], ['2026-01-15', 4]])), 'ongoing')
    assert.equal(label(ep([['2026-01-01', 5], ['2026-01-10', 4], ['2026-03-01', 1]], { since: 'new' })), 'ongoing')
  })

  test('"a while" without over 3 months counts as ongoing at once', () => {
    assert.equal(label(ep([['2026-01-01', 5]], { since: 'a_while' })), 'ongoing')
  })

  test('long-term: over 3 months confirmed, tapped, or reports more than 90 days apart (90 is not)', () => {
    const cases: [string, Episode, Label][] = [
      ['over 3 months', ep([['2026-01-01', 5]], { since: 'over_3_months' }), 'long_term'],
      ['tapped', ep([['2026-01-01', 5]], { longTerm: true }), 'long_term'],
      ['90 days', ep([['2026-01-01', 5], ['2026-04-01', 5]]), 'ongoing'],
      ['91 days', ep([['2026-01-01', 5], ['2026-04-02', 5]]), 'long_term'],
    ]
    for (const [name, e, want] of cases) assert.equal(label(e), want, name)
    assert.equal(dayDiff('2026-01-01', '2026-04-01'), 90)
  })

  test('returning: 3 separate episodes of one joint started within 42 days (43 is not); the count includes later ones', () => {
    const first = closed([['2026-01-01', 4]], '2026-01-03')
    const second = closed([['2026-01-20', 4]], '2026-01-22')
    const third = ep([['2026-02-12', 4]])
    const all = [first, second, third]
    assert.equal(dayDiff('2026-01-01', '2026-02-12'), 42)
    assert.deepEqual([label(third, all), episodesInWindow(third, all)], ['returning', 3])
    const late = ep([['2026-02-13', 4]])
    assert.deepEqual([label(late, [first, second, late]), episodesInWindow(late, [first, second, late])], ['new', 2])
    // A fourth keeps the count going; another joint is not counted.
    const fourth = ep([['2026-02-20', 4]])
    assert.equal(episodesInWindow(fourth, [...all, fourth]), 3, 'the first is 50 days before the fourth: only the second, third and fourth are within 42 days')
    const knee = ep([['2026-01-10', 4]], { joint: 'knee' })
    assert.equal(episodesInWindow(third, [first, knee, second, third]), 3)
    assert.equal(episodesInWindow(second, [first, second, third]), 2, 'a later episode is not part of an earlier one')
  })

  test('gone, unknown, long-term, returning, ongoing, new: the first that applies', () => {
    const base = [['2026-01-01', 5], ['2026-02-01', 5]] as [string, number][]
    const a = closed([['2026-01-01', 4]], '2026-01-03')
    const b = closed([['2026-01-20', 4]], '2026-01-22')
    const all = (e: Episode) => [a, b, e]
    const everything = ep(base, { since: 'over_3_months', longTerm: true })
    assert.equal(label(everything, all(everything), true), 'unknown', 'unknown beats long-term')
    assert.equal(label(everything, all(everything)), 'long_term')
    const returning = ep([['2026-02-01', 5], ['2026-02-20', 5]], { since: 'a_while' })
    assert.equal(label(returning, all(returning)), 'returning', 'returning beats ongoing')
    assert.equal(label({ ...everything, closedAt: at('2026-02-02'), closedDay: '2026-02-02' }, all(everything), true), 'gone', 'gone beats everything')
  })
})

describe('notes', () => {
  test('ongoing and long-term suggest a professional; returning says exactly what the person asked, with the link on "NHS advises"', () => {
    assert.match(noteFor('ongoing', 'knee', 1)!.text, /knee pain has lasted a while.*doctor or a physiotherapist/)
    assert.match(noteFor('long_term', 'lower_back', 1)!.text, /lower back pain is long-term/)
    const r = noteFor('returning', 'lower_back', 3)!
    assert.equal(r.text, "You've reported lower back pain 3 times in 6 weeks. The NHS advises seeing a GP if joint pain keeps coming back. This is not a diagnosis.")
    assert.deepEqual(r.link, { phrase: 'NHS advises', href: 'https://www.nhs.uk/symptoms/joint-pain/' })
    assert.equal(NHS_JOINT_PAIN, r.link!.href)
    assert.match(noteFor('returning', 'other', 4)!.text, /other joint pain 4 times/)
    for (const l of ['new', 'gone', 'unknown'] as Label[]) assert.equal(noteFor(l, 'knee', 1), null)
  })

  test('nothing names a condition', () => {
    const all = [...(['ongoing', 'long_term', 'returning'] as Label[]).map((l) => noteFor(l, 'knee', 3)!.text), ...(['carry_on', 'choose', 'leave_out'] as const).map((b) => adviceText(b, 'knee'))]
    for (const t of all) assert.doesNotMatch(t, /arthritis|tendin|bursitis|sprain|tear|fracture|strain|injur/i, t)
  })
})

describe('warnings, scores, joints', () => {
  test('the most serious sign decides; unknown signs are ignored', () => {
    const cases: [string[], string | null][] = [
      [[], null], [['nonsense'], null], [['numbness'], 'urgent'], [['hot_joint', 'no_weight'], 'urgent'], [['chest'], 'emergency'], [['breathing'], 'emergency'], [['fainting'], 'emergency'], [['numbness', 'chest'], 'emergency'],
    ]
    for (const [signs, want] of cases) assert.equal(warningFor(signs), want, signs.join())
  })

  test('the bands: 3 and 4, 6 and 7', () => {
    for (const [score, band] of [[1, 'carry_on'], [3, 'carry_on'], [4, 'choose'], [6, 'choose'], [7, 'leave_out'], [10, 'leave_out']] as const) assert.equal(bandOf(score), band, String(score))
    assert.deepEqual(KINDS, { carry_on: [], choose: ['lighter', 'swap', 'keep'], leave_out: ['leave_out', 'keep'] })
  })

  test('joints and their words', () => {
    assert.deepEqual([isJoint('knee'), isJoint('spleen'), isJoint(3), jointWord('lower_back'), jointWord('other')], [true, false, false, 'lower back', 'other joint'])
  })

  test('the most careful choice wins', () => {
    assert.equal(mostCareful([{ kind: 'lighter' }, { kind: 'keep' }, { kind: 'leave_out' }, { kind: 'swap' }])!.kind, 'leave_out')
    assert.equal(mostCareful([{ kind: 'lighter' }, { kind: 'swap' }])!.kind, 'swap')
    assert.equal(mostCareful([{ kind: 'comeback' }, { kind: 'lighter' }])!.kind, 'lighter')
    assert.equal(mostCareful([{ kind: 'keep' }, { kind: 'comeback' }])!.kind, 'comeback')
    assert.equal(mostCareful([]), undefined)
  })
})

describe('go lighter and coming back', () => {
  const bench: PlanExercise = { name: 'Bench', exercise_id: 'B1', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }
  const cut = (e: PlanExercise, t: object, step: number, assisted = false, share: number = PAIN_RULES.lighterCut, drop = true) => lighten(e, { reps_min: e.reps_min, reps_max: e.reps_max, ...t }, step, assisted, share, drop)

  test('weighted: 20% off, rounded down to the step, at least one step, never 0, reps unchanged', () => {
    const cases: [number, number, number][] = [
      [60, 2.5, 47.5], [61, 2.5, 47.5], [100, 5, 80], [20, 2.5, 15], [12.5, 2.5, 10], [10, 4, 8], [7.5, 2.5, 5], [5, 2.5, 5 /* 4 rounds down to 2.5? no: 2.5 is a step, 4 -> 2.5 */],
    ]
    for (const [kg, step, want] of cases.slice(0, -1)) assert.deepEqual(cut(bench, { weight_kg: kg }, step), { sets: 3, weight_kg: want, reps_min: 6, reps_max: 8 }, `${kg} by ${step}`)
    assert.equal(cut(bench, { weight_kg: 5 }, 2.5).weight_kg, 2.5)
  })

  test('a weight too small to cut also drops a set, once, and never below one', () => {
    assert.deepEqual(cut(bench, { weight_kg: 2.5 }, 2.5), { sets: 2, weight_kg: 2.5, reps_min: 6, reps_max: 8 })
    assert.equal(cut({ ...bench, sets: 1 }, { weight_kg: 2.5 }, 2.5).sets, 1)
  })

  test('no weight or assisted: one set fewer, at least one; coming back leaves the sets', () => {
    const body = { name: 'Dip', sets: 3, reps_min: 8, reps_max: 12 }
    assert.deepEqual(cut(body, {}, 2.5), { sets: 2, reps_min: 8, reps_max: 12 })
    assert.equal(cut({ ...body, sets: 1 }, {}, 2.5).sets, 1)
    assert.deepEqual(cut(body, {}, 2.5, false, PAIN_RULES.comebackCut, false), { sets: 3, reps_min: 8, reps_max: 12 })
    // Assisted: the weight is the help, and less help is harder, so it stays.
    assert.deepEqual(cut(bench, { weight_kg: 30 }, 2.5, true), { sets: 2, weight_kg: 30, reps_min: 6, reps_max: 8 })
    // A weight of 0 is no weight.
    assert.deepEqual(cut(body, { weight_kg: 0 }, 2.5), { sets: 2, weight_kg: 0, reps_min: 8, reps_max: 12 })
  })

  test('timed: 20% off on a 5 s grid, at least 5 s, never more than it was', () => {
    const plank: PlanExercise = { name: 'Plank', sets: 2, duration_s: 90 }
    const timed = (d: number, share = PAIN_RULES.lighterCut) => lighten(plank, { duration_s: d }, 2.5, false, share, true)
    assert.deepEqual(timed(90), { sets: 2, duration_s: 70 })
    assert.equal(timed(60).duration_s, 45)
    assert.equal(timed(6).duration_s, 5)
    assert.equal(timed(5).duration_s, 5)
    assert.equal(timed(90, PAIN_RULES.comebackCut).duration_s, 80)
    // Weighted holds change only their time.
    assert.deepEqual(lighten(plank, { duration_s: 90, weight_kg: 10 }, 2.5, false, 0.2, true), { sets: 2, duration_s: 70 })
  })

  test('coming back is 10%, with the same rounding', () => {
    assert.equal(cut(bench, { weight_kg: 60 }, 2.5, false, PAIN_RULES.comebackCut, false).weight_kg, 52.5)
    assert.equal(cut(bench, { weight_kg: 20 }, 2.5, false, PAIN_RULES.comebackCut, false).weight_kg, 17.5)
    assert.deepEqual(cut(bench, { weight_kg: 2.5 }, 2.5, false, PAIN_RULES.comebackCut, false), { sets: 3, weight_kg: 2.5, reps_min: 6, reps_max: 8 })
  })
})

describe('swaps', () => {
  const original = { id: 'B1', title: 'Bench Press (Barbell)', type: 'weight_reps', equipment: 'barbell', primary: 'chest' }
  const item = (id: string, title: string, equipment: string | null, extra: object = {}) => ({ id, title, type: 'weight_reps', equipment, primary: 'chest', ...extra })
  const catalogue = [
    original, item('I1', 'Incline Dumbbell Press', 'dumbbell'), item('M1', 'Chest Press (Machine)', 'machine'), item('P1', 'Push Up', 'none'), item('F1', 'Cable Fly', 'machine'),
    item('W1', 'Wide Barbell Press', 'barbell'), item('T1', 'Tricep Pushdown', 'machine', { primary: 'triceps' }), item('X1', 'Chest Hold', 'none', { type: 'duration' }), item('N1', 'Unknown Gear Press', null),
  ]
  const run = (extra: Partial<Parameters<typeof swapOptions>[0]> = {}) =>
    swapOptions({ original, catalogue, planKeys: new Set(['B1']), avoid: '', equipment: 'full_gym', timesDone: new Map(), ...extra }).map((o) => o.title)

  test('same main muscle and kind of work; at most three; most often done first, then by title', () => {
    assert.deepEqual(run(), ['Cable Fly', 'Chest Press (Machine)', 'Incline Dumbbell Press'])
    assert.deepEqual(run({ timesDone: new Map([['P1', 9], ['W1', 4], ['M1', 4]]) }), ['Push Up', 'Chest Press (Machine)', 'Wide Barbell Press'])
    assert.equal(run().length, PAIN_RULES.swapOptions)
  })

  test('only equipment the person has', () => {
    assert.deepEqual(run({ equipment: 'dumbbells' }), ['Incline Dumbbell Press', 'Push Up'])
    assert.deepEqual(run({ equipment: 'bodyweight' }), ['Push Up'])
    // Not said: what they use for this exercise, or none.
    assert.deepEqual(run({ equipment: undefined }), ['Push Up', 'Wide Barbell Press'])
  })

  test('not in the plan (by id or by name) and not among the exercises to avoid; short words in that text are ignored', () => {
    assert.deepEqual(run({ planKeys: new Set(['B1', 'F1', 'chest press (machine)']) }), ['Incline Dumbbell Press', 'Push Up', 'Unknown Gear Press'])
    assert.deepEqual(run({ avoid: 'Push, cable; Incline\nxx' }), ['Chest Press (Machine)', 'Unknown Gear Press', 'Wide Barbell Press'])
    assert.deepEqual(run({ avoid: 'up, a' }), ['Cable Fly', 'Chest Press (Machine)', 'Incline Dumbbell Press'])
  })

  test('nothing when the exercise has no main muscle', () => {
    assert.deepEqual(run({ original: { ...original, primary: null } }), [])
  })
})

const workout = (id: string, start: number, keys: string[], extra: Partial<DoneWorkout> = {}): DoneWorkout => ({
  sourceId: 1, id, title: id, day: new Date(start).toISOString().slice(0, 10), at: start,
  exercises: keys.map((k) => ({ exerciseId: k, title: `Exercise ${k}`, sets: [{ type: 'normal', weightKg: 20, reps: 8, durationS: null }] })), ...extra,
})

describe('which workout to ask about', () => {
  const now = at('2026-01-07', '12:00:00')
  const w = (id: string, hoursAgo: number, extra: Partial<DoneWorkout> = {}) => workout(id, now - hoursAgo * HOUR, ['B1'], extra)
  const target = (workouts: DoneWorkout[], extra: Partial<Parameters<typeof checkTarget>[0]> = {}) =>
    checkTarget({ now, workouts, startsOn: '2026-01-01', checked: new Set(), noChecksBefore: null, ...extra })?.id ?? null

  test('47, 48 and 49 hours: asked up to 48 hours after the start', () => {
    for (const [hours, want] of [[1, 'a'], [47, 'a'], [48, 'a'], [49, null]] as const) assert.equal(target([w('a', hours)]), want, `${hours} h`)
  })

  test('only the newest; older unanswered ones are never asked', () => {
    assert.equal(target([w('old', 40), w('new', 3)]), 'new')
    assert.equal(target([w('old', 40), w('new', 3)], { checked: new Set(['1|new']) }), null)
    assert.equal(target([w('old', 40), w('new', 3)], { checked: new Set(['1|old']) }), 'new')
  })

  test('not before the plan starts, and not before the history was deleted', () => {
    assert.equal(target([w('a', 3)], { startsOn: '2026-01-07' }), 'a')
    assert.equal(target([w('a', 3)], { startsOn: '2026-01-08' }), null)
    assert.equal(target([w('a', 3)], { noChecksBefore: now - 3 * HOUR }), null, 'started when it was deleted')
    assert.equal(target([w('a', 3)], { noChecksBefore: now - 4 * HOUR }), 'a')
    assert.equal(target([]), null)
  })

  test('the exercises of a workout, once each, by id or by title', () => {
    const mixed: DoneWorkout = {
      ...w('m', 1),
      exercises: [
        { exerciseId: 'B1', title: 'Bench', sets: [] }, { exerciseId: 'B1', title: 'Bench', sets: [] }, { exerciseId: null, title: 'Plank', sets: [] },
      ],
    }
    assert.deepEqual(exercisesOf(mixed), [{ key: 'B1', name: 'Bench' }, { key: 'plank', name: 'Plank' }])
    assert.deepEqual(mixed.exercises.map(doneKey), ['B1', 'B1', 'plank'])
  })

  test('trained: working sets only; a key matches by id or title', () => {
    const x: DoneWorkout = { ...w('x', 1), exercises: [{ exerciseId: 'B1', title: 'Bench', sets: [{ type: 'warmup', weightKg: 20, reps: 5, durationS: null }] }, { exerciseId: null, title: 'Plank', sets: [{ type: 'normal', weightKg: null, reps: null, durationS: 30 }] }] }
    assert.deepEqual([trained(x, 'B1', 'Bench'), trained(x, 'plank', 'Plank'), trained(x, 'zzz', 'Plank'), trained(x, 'zzz', 'Nothing')], [false, true, true, false])
    assert.deepEqual([sameExercise({ key: 'B1', name: 'Bench' }, 'B1', 'x'), sameExercise({ key: 'q', name: 'Bench' }, 'z', 'bench'), sameExercise({ key: 'q', name: 'Bench' }, 'z', 'row')], [true, true, false])
  })
})

// ---- days, asks and choices ----

const W1 = '2026-01-05'
const W2 = '2026-01-12'
let n = 0
function day(week: string, index: number, status: DayOutline['status'], extra: Partial<DayOutline> = {}): DayOutline {
  const date = extra.date === undefined ? plus(week, index * 2) : extra.date
  return { week, index, name: `Day ${index}`, date, status, at: status === 'done' ? at(date ?? week, '09:00:00') : null, workoutDay: status === 'done' ? date ?? week : null, version: 1, exercises: [{ key: 'B1', name: 'Bench' }], ...extra, ...(extra.date === undefined ? { date } : {}) }
}
void n

describe('finding the due day and the next workout', () => {
  test('the first day not yet done with the exercise: this week before next, dated days before any-day ones', () => {
    const days = [day(W2, 0, 'upcoming'), day(W1, 2, 'upcoming'), day(W1, 1, 'upcoming', { date: null }), day(W1, 0, 'done'), day(W1, 3, 'missed'), day(W1, 4, 'upcoming', { exercises: [{ key: 'R1', name: 'Row' }] })]
    assert.deepEqual([findDue(days, W1, 'B1', 'Bench')!.index, findDue(days, W1, 'B1', 'Bench')!.week], [2, W1])
    assert.equal(findDue(days.filter((d) => d.index !== 2), W1, 'B1', 'Bench')!.index, 1, 'the any-day workout is next')
    assert.deepEqual(findDue(days.filter((d) => d.week === W2), W1, 'B1', 'Bench')!.week, W2)
    assert.equal(findDue(days, W1, 'zzz', 'Nothing'), null)
    // Ties: the same date by index, any-day workouts by index, whichever way round they arrive.
    const tied = [day(W1, 3, 'upcoming', { date: null }), day(W1, 1, 'upcoming', { date: null }), day(W1, 2, 'upcoming', { date: '2026-01-07' }), day(W1, 0, 'upcoming', { date: '2026-01-07' })]
    for (const list of [tied, [...tied].reverse()]) assert.deepEqual([nextDay(list, W1)!.index, findDue(list.filter((d) => d.date === null), W1, 'B1', 'Bench')!.index], [0, 1])
    assert.equal(nextDay(days, W1)!.index, 2)
    assert.equal(nextDay(days.filter((d) => d.week === W2), W1)!.week, W2)
    assert.equal(nextDay(days.filter((d) => d.status !== 'upcoming'), W1), null)
    // Two later weeks: the earlier one first, then by date.
    const far = [day('2026-01-26', 0, 'upcoming'), day(W2, 1, 'upcoming'), day(W2, 0, 'upcoming')]
    assert.deepEqual([findDue(far, W1, 'B1', 'Bench')!.index, findDue(far, W1, 'B1', 'Bench')!.week, nextDay(far, W1)!.week], [0, W2, W2])
  })
})

describe('"How is your joint?"', () => {
  const next = (days: DayOutline[]) => nextDay(days, W1)
  const state = (e: Episode, days: DayOutline[], today = '2026-01-05', skipped: string[] = []) => askState(e, days, { today, nextId: next(days) && dayId(next(days)!), skipped: new Set(skipped) })

  test('asked when an affected exercise is due within 2 days, or is the next workout; not for other exercises', () => {
    const e = ep([['2026-01-03', 5]])
    const wed = day(W1, 1, 'upcoming', { date: '2026-01-07' })
    const fri = day(W1, 2, 'upcoming', { date: '2026-01-09' })
    assert.equal(state(e, [wed, fri]).ask!.index, 1, 'Wednesday is 2 days away')
    // Friday is 4 days away but is the next workout once Wednesday is gone.
    assert.equal(state(e, [fri]).ask!.index, 2)
    assert.equal(state(e, [fri, day(W1, 3, 'upcoming', { date: '2026-01-08' })], '2026-01-05').ask!.index, 3)
    assert.equal(state(e, [wed, fri], '2026-01-04').ask!.index, 1, 'Wednesday is 3 days away but is the next workout')
    // Friday is neither within 2 days nor the next workout while Wednesday (with other exercises) is still to do.
    const other = day(W1, 1, 'upcoming', { date: '2026-01-07', exercises: [{ key: 'R1', name: 'Row' }] })
    assert.equal(state(e, [other, fri], '2026-01-05').ask, null)
  })

  test('a day that holds none of the affected exercises is not a question', () => {
    const e = ep([['2026-01-03', 5]])
    assert.equal(state(e, [day(W1, 1, 'upcoming', { date: '2026-01-06', exercises: [{ key: 'R1', name: 'Row' }] })]).ask, null)
  })

  test('an any-day workout is asked only when it is the next workout', () => {
    const e = ep([['2026-01-03', 5]])
    const any = day(W1, 1, 'upcoming', { date: null })
    assert.equal(state(e, [any]).ask!.index, 1)
    assert.equal(state(e, [any, day(W1, 2, 'upcoming', { date: '2026-01-06' })]).ask!.index, 2)
    // A dated workout comes before an any-day one, so it is the next workout, and the any-day one is not asked.
    assert.equal(state(e, [day(W1, 0, 'upcoming', { date: '2026-01-20' }), any]).ask!.index, 0)
  })

  test('with no exercise named, any next workout is the chance to ask', () => {
    const e = ep([['2026-01-03', 5]])
    e.reports[0].exercises = []
    assert.equal(state(e, [day(W1, 1, 'upcoming', { exercises: [{ key: 'R1', name: 'Row' }] })]).ask!.index, 1)
  })

  test('skipped for that day: not asked again, and not counted until it passes', () => {
    const e = ep([['2026-01-03', 5]])
    const days = [day(W1, 1, 'upcoming', { date: '2026-01-06' })]
    assert.equal(state(e, days, '2026-01-05', [`${W1}|1`]).ask, null)
    assert.equal(state(e, days, '2026-01-05', [`${W1}|1`]).passed, 0)
    assert.equal(state(e, days, '2026-01-05', [`${W1}|9`]).ask!.index, 1)
  })

  test('not on the day it was reported, however soon the exercise is due', () => {
    const days = [day(W1, 1, 'upcoming', { date: '2026-01-06' })]
    assert.equal(state(ep([['2026-01-05', 5]]), days, '2026-01-05').ask, null)
    assert.equal(state(ep([['2026-01-05', 5]]), days, '2026-01-06').ask!.index, 1)
  })

  test('each due day since the last report that went by is an unanswered question; two make it unknown and asking stops', () => {
    const e = ep([['2026-01-05', 5]])
    const one = day(W1, 1, 'missed', { date: '2026-01-07' })
    const two = day(W1, 2, 'done', { date: '2026-01-09' })
    const upcoming = day(W2, 0, 'upcoming', { date: '2026-01-12' })
    assert.deepEqual([state(e, [one, upcoming], '2026-01-11').passed, state(e, [one, upcoming], '2026-01-11').unanswered, state(e, [one, upcoming], '2026-01-11').ask!.index], [1, false, 0])
    const s = state(e, [one, two, upcoming], '2026-01-11')
    assert.deepEqual([s.passed, s.unanswered, s.ask], [2, true, null])
    // A report made later starts the count again.
    const again = ep([['2026-01-05', 5], ['2026-01-08', 4]])
    assert.equal(state(again, [one, two, upcoming], '2026-01-11').passed, 1, 'only Friday came after the report')
  })

  test('a day done before the report, or missed on or before the report day, was not a question', () => {
    const e = ep([['2026-01-09', 5]])
    assert.equal(state(e, [day(W1, 0, 'done', { date: '2026-01-05' }), day(W1, 2, 'missed', { date: '2026-01-09' }), day(W1, 3, 'not_started')], '2026-01-11').passed, 0)
    // The report is made at noon: a workout done in the morning of the same day came first.
    assert.equal(state(e, [day(W1, 2, 'done', { date: '2026-01-09' })], '2026-01-11').passed, 0)
    assert.equal(state(e, [day(W1, 2, 'done', { date: '2026-01-10' })], '2026-01-11').passed, 1)
    // A day with no weekday is missed at the end of its week.
    assert.equal(state(e, [day(W1, 1, 'missed', { date: null })], '2026-01-12').passed, 1)
    assert.equal(state(ep([['2026-01-12', 4]]), [day(W1, 1, 'missed', { date: null })], '2026-01-13').passed, 0)
  })

  test('a closed pain is never asked', () => {
    const g = closed([['2026-01-05', 5]], '2026-01-06')
    const r = resolve({ ...noFacts(), episodes: [g] }, { now: at('2026-01-06'), today: '2026-01-06', workouts: [], days: [day(W1, 1, 'upcoming', { date: '2026-01-07' })] })
    assert.deepEqual([r.episodes[0].asks.ask, r.episodes[0].label], [null, 'gone'])
  })
})

describe('choices: in force, used up, back again', () => {
  const choice = (extra: Partial<Choice> = {}): Choice => ({
    id: 1, episodeId: 1, version: 1, key: 'B1', name: 'Bench', kind: 'lighter', replacement: null, dueWeek: W2, dueIndex: 0, at: at('2026-01-05', '18:00:00'), undone: false, comebackUndone: false, ...extra,
  })
  const episode = (reports: [string, number][] = [['2026-01-05', 5]], extra: Partial<Episode> = {}) => ({ ...ep(reports, extra), id: 1 })
  const world = (days: DayOutline[], workouts: DoneWorkout[] = [], extra: Partial<World> = {}): World => ({ now: at('2026-01-11'), today: '2026-01-11', workouts, days, ...extra })
  const due = (status: DayOutline['status'] = 'upcoming', extra: Partial<DayOutline> = {}) => day(W2, 0, status, { date: '2026-01-12', ...extra })
  const bench = (id: string, start: string) => workout(id, at(start, '09:00:00'), ['B1'])

  test('in force while its due day is still to do and nothing after the choice had the exercise', () => {
    const u = usageOf(choice(), episode(), world([due()]))
    assert.deepEqual([u.inForce, u.day?.index, u.comeback, u.skips], [true, 0, null, []])
  })

  test('used up by the first workout after it with the exercise: that exposure does not count; a workout before the choice does not use it up', () => {
    const before = bench('before', '2026-01-05')
    const used = bench('used', '2026-01-12')
    const u = usageOf(choice(), episode(), world([due('done', { at: used.at })], [before, used]))
    assert.deepEqual([u.inForce, u.skips.map((s) => [s.workout.id, s.kind])], [false, [['used', 'lighter']]])
    assert.equal(usageOf(choice(), episode(), world([due()], [before])).inForce, true)
  })

  test('used up by an extra workout before the due day', () => {
    const extra = bench('extra', '2026-01-08')
    const u = usageOf(choice(), episode(), world([due()], [extra]))
    assert.deepEqual([u.inForce, u.skips.map((s) => s.workout.id)], [false, ['extra']])
  })

  test('used up when its due day went by done without the exercise, or missed: nothing to skip, and the next exposure is the first time back', () => {
    const other = workout('other', at('2026-01-12', '09:00:00'), ['R1'])
    const later = bench('later', '2026-01-19')
    const upcoming = day('2026-01-19', 0, 'upcoming', { date: '2026-01-19' })
    const done = usageOf(choice(), episode(), world([due('done', { at: other.at }), upcoming], [other], { today: '2026-01-13' }))
    assert.deepEqual([done.inForce, done.skips, done.comeback?.week], [false, [], '2026-01-19'])
    const missed = usageOf(choice(), episode(), world([due('missed'), upcoming], [], { today: '2026-01-13' }))
    assert.deepEqual([missed.inForce, missed.comeback?.week], [false, '2026-01-19'])
    // The workout after the pass is the first time back, and does not count.
    const back = usageOf(choice(), episode(), world([due('missed'), day('2026-01-19', 0, 'done', { date: '2026-01-19' })], [later], { today: '2026-01-20' }))
    assert.deepEqual([back.comeback, back.skips.map((s) => [s.workout.id, s.kind])], [null, [['later', 'comeback']]])
    // A workout on the day itself, or on a day before it was missed, is not "after".
    const sameDay = usageOf(choice(), episode(), world([due('missed')], [bench('same', '2026-01-12')], { today: '2026-01-14' }))
    assert.deepEqual(sameDay.skips.map((s) => s.kind), ['lighter'], 'a workout on the missed day is the one that used it up')
  })

  test('a workout in the week the day was missed but after its date is the first time back', () => {
    const late = bench('late', '2026-01-14')
    const u = usageOf(choice(), episode(), world([due('missed')], [late], { today: '2026-01-15' }))
    assert.deepEqual(u.skips.map((s) => [s.workout.id, s.kind]), [['late', 'comeback']])
  })

  test('a day with no weekday that was missed ends at the end of its week; a day the plan no longer has is over', () => {
    const anyDay = day(W2, 0, 'missed', { date: null })
    const u = usageOf(choice(), episode(), world([anyDay], [bench('in', '2026-01-18'), bench('out', '2026-01-19')], { today: '2026-01-20' }))
    assert.deepEqual(u.skips.map((s) => [s.workout.id, s.kind]), [['in', 'lighter'], ['out', 'comeback']])
    const gone = usageOf(choice(), episode(), world([], [bench('x', '2026-01-19')], { today: '2026-01-20' }))
    assert.deepEqual(gone.skips.map((s) => [s.workout.id, s.kind]), [['x', 'comeback']], 'the week of a day that is not in the outline ends on Sunday')
  })

  test('the first time back: the second workout with the exercise after a lighter one; then normal', () => {
    const first = bench('first', '2026-01-12')
    const second = bench('second', '2026-01-19')
    const third = bench('third', '2026-01-26')
    const days = [due('done', { at: first.at })]
    const u = usageOf(choice(), episode(), world(days, [first, second, third], { today: '2026-01-27' }))
    assert.deepEqual(u.skips.map((s) => [s.workout.id, s.kind]), [['first', 'lighter'], ['second', 'comeback']])
    assert.equal(u.comeback, null)
    // Before the second workout, it is due on the next upcoming day with the exercise.
    const next = day('2026-01-19', 0, 'upcoming', { date: '2026-01-19' })
    assert.equal(usageOf(choice(), episode(), world([...days, next], [first])).comeback?.week, '2026-01-19')
  })

  test('gone before it was used: the exercise is back at once, a little lighter, on the day it would have been away', () => {
    const over = (day: string) => episode([['2026-01-05', 5]], { closedAt: at(day), closedDay: day })
    for (const kind of ['leave_out', 'swap', 'lighter'] as const) {
      const c = choice({ kind, replacement: kind === 'swap' ? { id: 'F1', name: 'Fly' } : null })
      const u = usageOf(c, over('2026-01-07'), world([due()]))
      assert.deepEqual([u.inForce, u.comeback?.week, u.skips], [false, W2, []], kind)
      // Trained on that day: the first time back, not the lighter day.
      const back = bench('back', '2026-01-12')
      assert.deepEqual(usageOf(c, over('2026-01-07'), world([due('done', { at: back.at })], [back])).skips.map((s) => [s.workout.id, s.kind]), [['back', 'comeback']], kind)
      // The day went by without it: still to come back.
      const next = day('2026-01-19', 0, 'upcoming', { date: '2026-01-19' })
      assert.equal(usageOf(c, over('2026-01-07'), world([due('missed'), next], [], { today: '2026-01-13' })).comeback?.week, '2026-01-19', kind)
    }
    // Gone only after the lighter day was done: that day still counts as the lighter one.
    const used = bench('used', '2026-01-12')
    assert.deepEqual(usageOf(choice(), over('2026-01-14'), world([due('done', { at: used.at })], [used])).skips.map((s) => s.kind), ['lighter'])
    // Gone after a day that was missed, or done without it, changes nothing about when it was used up.
    const row = workout('row', at('2026-01-12', '09:00:00'), ['R1'])
    const late = bench('late', '2026-01-13')
    for (const d of [due('missed'), due('done', { at: row.at })]) assert.deepEqual(usageOf(choice(), over('2026-01-14'), world([d], [row, late])).skips.map((s) => [s.workout.id, s.kind]), [['late', 'comeback']])
  })

  test('no first time back when the person chose again before it, or undid it; "still sore" alone keeps it', () => {
    const first = bench('first', '2026-01-12')
    const second = bench('second', '2026-01-19')
    const days = [due('done', { at: first.at })]
    const w = world(days, [first, second], { today: '2026-01-20' })
    const sore = episode([['2026-01-05', 5], ['2026-01-14', 5]])
    const again = (day: string) => choice({ id: 2, kind: 'keep', at: at(day) })
    assert.deepEqual(usageOf(choice(), sore, w).skips.map((s) => s.kind), ['lighter', 'comeback'])
    assert.deepEqual(usageOf(choice(), sore, w, again('2026-01-14')).skips.map((s) => s.kind), ['lighter'])
    assert.deepEqual(usageOf(choice(), sore, w, again('2026-01-20')).skips.map((s) => s.kind), ['lighter', 'comeback'], 'a choice made after it does not change the past')
    assert.deepEqual(usageOf(choice(), sore, world([...days, day('2026-01-19', 0, 'upcoming', { date: '2026-01-19' })], [first], { today: '2026-01-15' }), again('2026-01-14')).comeback, null)
    assert.deepEqual(usageOf(choice({ comebackUndone: true }), episode(), w).skips.map((s) => s.kind), ['lighter'])
    for (const c of [choice({ undone: true }), choice({ kind: 'keep' })]) {
      const u = usageOf(c, episode(), w)
      assert.deepEqual([u.inForce, u.skips, u.comeback], [false, [], null])
    }
  })

  test('a swap is used up by the replacement, and the original is the first time back after it', () => {
    const swap = choice({ kind: 'swap', replacement: { id: 'I1', name: 'Incline' } })
    const incline = workout('incline', at('2026-01-12', '09:00:00'), ['I1'])
    const benchLater = bench('bench', '2026-01-19')
    const u = usageOf(swap, episode(), world([due('done', { at: incline.at })], [incline, benchLater], { today: '2026-01-20' }))
    assert.deepEqual(u.skips.map((s) => [s.workout.id, s.kind]), [['bench', 'comeback']], 'the replacement day skips nothing in the original\'s targets')
    // Doing the original anyway uses it up, and does not count.
    const both = usageOf(swap, episode(), world([due('done', { at: benchLater.at })], [benchLater], { today: '2026-01-20' }))
    assert.deepEqual(both.skips.map((s) => s.kind), ['lighter'])
    // Not yet done: in force.
    assert.equal(usageOf(swap, episode(), world([due()])).inForce, true)
  })

  test('a newer plan clears what is shown, but the exposures made under the old one still do not count in it', () => {
    const used = bench('used', '2026-01-12')
    const w = world([day(W2, 0, 'upcoming', { version: 2 })], [used], { today: '2026-01-13' })
    const u = usageOf(choice(), episode(), w)
    assert.deepEqual([u.inForce, u.comeback, u.skips.map((s) => s.kind)], [false, null, ['lighter']])
    const resolved = resolve({ ...noFacts(), episodes: [episode()], choices: [choice()] }, w)
    assert.deepEqual([...resolved.skips.keys()], [1])
    assert.equal(adjustments(resolved).size, 0)
  })
})

describe('adjustments and notes', () => {
  test('in force and first-time-back adjustments are listed by day and exercise, with reasons', () => {
    const e = { ...ep([['2026-01-05', 5]]), id: 1 }
    const days = [day(W2, 0, 'upcoming', { date: '2026-01-12' }), day('2026-01-19', 0, 'upcoming', { date: '2026-01-19' })]
    const lighter: Choice = { id: 1, episodeId: 1, version: 1, key: 'B1', name: 'Bench', kind: 'lighter', replacement: null, dueWeek: W2, dueIndex: 0, at: at('2026-01-05'), undone: false, comebackUndone: false }
    const used: Choice = { ...lighter, id: 2, dueWeek: W1, dueIndex: 9 }
    const r = resolve({ ...noFacts(), episodes: [e], choices: [lighter, used] }, { now: at('2026-01-06'), today: '2026-01-06', workouts: [], days })
    const adj = adjustments(r)
    assert.deepEqual([...adj.keys()], [`${W2}|0|B1`])
    assert.deepEqual(adj.get(`${W2}|0|B1`)!.map((a) => a.kind).sort(), ['comeback', 'lighter'])
    assert.deepEqual([adjustmentReason({ kind: 'comeback', joint: 'shoulder', open: false }), adjustmentReason({ kind: 'comeback', joint: 'shoulder', open: true }), adjustmentReason({ kind: 'lighter', joint: 'lower_back', open: true }), adjustmentReason({ kind: 'leave_out', joint: 'knee', open: true })], ['First time back after shoulder pain', 'A little lighter, because you have not said your shoulder pain is gone', 'Lighter because of your lower back pain', 'Left out because of your knee pain'])
    assert.match(adjustmentReason({ kind: 'swap', joint: 'wrist', open: true }), /^Swapped because of your wrist pain\. Pick a weight that does not hurt$/)
  })

  const world: World = { now: at('2026-01-20'), today: '2026-01-20', workouts: [], days: [] }
  const notes = (episodes: Episode[], checks: Parameters<typeof painNotes>[1] = [], today = '2026-01-20') =>
    painNotes(resolve({ ...noFacts(), episodes }, { ...world, today }), checks, today, (ms) => new Date(ms).toISOString().slice(0, 10))

  test('open: dated, with the score and label; ended: for 14 days only; unknown: ask the person', () => {
    assert.deepEqual(notes([ep([['2025-12-20', 5]])]), ['Shoulder pain reported 20 Dec (5/10), ongoing: plan around it'].map((t) => t.replace('ongoing', 'new')))
    const ended = closed([['2026-01-01', 5]], '2026-01-06')
    assert.deepEqual(notes([ended], [], '2026-01-20'), ['Shoulder pain ended 6 Jan: plan normally'])
    assert.deepEqual(notes([ended], [], '2026-01-21'), [])
    assert.deepEqual(notes([ep([['2026-01-01', 5]], { since: 'a_while' })]), ['Shoulder pain reported 1 Jan (5/10), ongoing: plan around it'])
    assert.deepEqual(notes([ep([['2026-01-01', 5]], { longTerm: true })]), ['Shoulder pain reported 1 Jan (5/10), long-term: plan around it'])
    const unknown = ep([['2026-01-01', 6]])
    const days = [day(W1, 0, 'missed', { date: '2026-01-05' }), day(W1, 1, 'missed', { date: '2026-01-07' })]
    const r = resolve({ ...noFacts(), episodes: [unknown] }, { ...world, days })
    assert.deepEqual(painNotes(r, [], '2026-01-20', () => ''), ['Shoulder pain (6/10) not confirmed since 1 Jan: ask the person'])
  })

  test('a returning joint says so, also for two weeks after it ends', () => {
    const a = closed([['2026-01-01', 4]], '2026-01-03')
    const b = closed([['2026-01-10', 4]], '2026-01-12')
    const c = ep([['2026-01-18', 4]])
    assert.deepEqual(notes([a, b, c]), ['Shoulder pain reported 18 Jan (4/10), returning, it has come back 3 times in 6 weeks: plan around it'])
    const d = { ...c, closedAt: at('2026-01-19'), closedDay: '2026-01-19' }
    assert.deepEqual(notes([a, b, d]), ['Shoulder pain ended 19 Jan, it has come back 3 times in 6 weeks: plan normally'])
  })

  test('history is not given: only the latest episode of each joint; joints in list order; soreness for 7 days', () => {
    const knee = ep([['2026-01-10', 3]], { joint: 'knee' })
    const old = closed([['2025-11-01', 8]], '2025-11-05')
    const newer = ep([['2026-01-19', 2]])
    const text = notes([old, knee, newer], [
      { sourceId: 1, workoutId: 'w', at: at('2026-01-13'), skipped: false, soreness: 'a_lot', warning: 'emergency', signs: ['chest'] },
      { sourceId: 1, workoutId: 'x', at: at('2026-01-12'), skipped: false, soreness: 'a_lot', warning: null, signs: [] },
      { sourceId: 1, workoutId: 'y', at: at('2026-01-19'), skipped: false, soreness: 'some', warning: null, signs: [] },
    ])
    assert.deepEqual(text, ['Shoulder pain reported 19 Jan (2/10), new: plan around it', 'Knee pain reported 10 Jan (3/10), new: plan around it', 'Heavy muscle soreness reported 13 Jan: it usually passes, no plan change needed'])
    assert.doesNotMatch(text.join(), /chest|emergency|8\/10|Nov/)
    assert.equal(shortDay('2026-12-03'), '3 Dec')
  })

  test('soreness advice lasts 72 hours', () => {
    const c = { at: at('2026-01-05', '12:00:00'), soreness: 'a_lot' as const }
    assert.match(sorenessLine(c, c.at + 72 * HOUR)!, /Very sore muscles usually pass/)
    assert.equal(sorenessLine(c, c.at + 72 * HOUR + 1), null)
    assert.equal(sorenessLine({ ...c, soreness: 'some' }, c.at), null)
    assert.equal(sorenessLine({ ...c, soreness: null }, c.at), null)
  })
})

describe('the rules are in one place', () => {
  test('PAIN_RULES holds the numbers the spec gives', () => {
    assert.deepEqual(
      [PAIN_RULES.askWindowH, PAIN_RULES.carryOnTo, PAIN_RULES.leaveOutFrom, PAIN_RULES.lighterCut, PAIN_RULES.comebackCut, PAIN_RULES.swapOptions, PAIN_RULES.ongoingDays, PAIN_RULES.returningEpisodes, PAIN_RULES.returningDays, PAIN_RULES.longTermDays, PAIN_RULES.askAheadDays, PAIN_RULES.maxAsks, PAIN_RULES.sorenessAdviceH, PAIN_RULES.sorenessDays, PAIN_RULES.endedNoteDays],
      [48, 3, 7, 0.2, 0.1, 3, 14, 3, 42, 90, 2, 2, 72, 7, 14],
    )
  })
})

export type { Since }
