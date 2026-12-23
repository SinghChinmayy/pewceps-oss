import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { DRAFT, draftSchema, equipmentAllowed } from '../src/workouts/draft-rules.js'
import { checkDraft } from '../src/workouts/plan-check.js'
import { gatherFacts } from '../src/workouts/plan-facts.js'
import { PLAN_TYPE_IDS } from '../src/workouts/plan-types.js'
import { daysAgo, goodAnswer, seedExercises, seedHistory, seedWorkout, setPreferences } from './draft-helpers.js'
import { harness } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
  await seedExercises(h.db)
  await setPreferences(h.db)
  await seedHistory(h.db)
})
afterEach(async () => {
  await h.close()
})

const check = async (output: unknown) => checkDraft(h.db, await gatherFacts(h.db), output)
const problems = async (output: unknown) => {
  const r = await check(output)
  assert.equal(r.ok, false, JSON.stringify(r))
  return (r as { problems: string[] }).problems
}
/** The good answer with one exercise of its first day changed. */
const withFirst = (change: object, day = 0) => {
  const a = goodAnswer()
  a.plan.days[day].exercises[0] = { ...a.plan.days[day].exercises[0], ...change } as never
  return a
}

describe('a good answer', () => {
  test('passes, with Hevy titles, ids and no start date', async () => {
    const r = await check(goodAnswer())
    assert.equal(r.ok, true, JSON.stringify(r))
    if (!r.ok) return
    assert.deepEqual(r.result.notes, [])
    assert.equal(r.result.reason, goodAnswer().reason)
    assert.ok(!('starts_on' in r.result.plan))
    assert.deepEqual(r.result.plan.days[0].exercises.map((e) => [e.name, e.exercise_id]), [['Bench Press (Barbell)', 'tpl-B1'], ['Bent Over Row', 'tpl-R1']])
  })

  test('each of the five plan types has one the checks accept', async () => {
    const people: Record<string, Record<string, unknown>> = {
      beginner: { experience: 'new' },
      steady: { goal: 'aesthetics' },
      build_up: { planType: 'build_up' },
      heavy_light: { goal: 'strength' },
      blocks: { goal: 'powerlifting', experience: 'advanced', blockWeeks: '8' },
    }
    assert.deepEqual(Object.keys(people).sort(), [...PLAN_TYPE_IDS].sort())
    for (const [type, extra] of Object.entries(people)) {
      await setPreferences(h.db, { goal: 'general', experience: 'intermediate', planType: 'auto', blockWeeks: '8', ...extra })
      const answer = goodAnswer()
      answer.plan.plan_type = type as never
      const r = await check(answer)
      assert.equal(r.ok, true, `${type}: ${JSON.stringify(r)}`)
    }
  })

  test('a weight on an exercise with no recent weight is taken out and noted, never a problem', async () => {
    const answer = withFirst({ name: 'Dumbbell Curl', weight_kg: 20 })
    const r = await check(answer)
    assert.equal(r.ok, true, JSON.stringify(r))
    if (!r.ok) return
    assert.deepEqual(r.result.notes, ['No recent weight for Dumbbell Curl, so pick a comfortable one the first time.'])
    assert.ok(!('weight_kg' in r.result.plan.days[0].exercises[0]))
    // Bodyweight sets in the history are not a weight either.
    const push = withFirst({ name: 'Push Up', weight_kg: 10 })
    assert.deepEqual(((await check(push)) as { result: { notes: string[] } }).result.notes, ['No recent weight for Push Up, so pick a comfortable one the first time.'])
  })

  test('weights an exercise has history for stay, timed ones and assisted ones are not held to the rep formula', async () => {
    await seedWorkout(h.db, daysAgo(3), [{ id: 'tpl-A1', title: 'Assisted Pull Up', sets: [[8, 30]] }])
    assert.equal((await check(withFirst({ name: 'Assisted Pull Up', weight_kg: 90, reps_min: 8, reps_max: 10 }))).ok, true)
    assert.equal((await check(withFirst({ weight_kg: 300, reps_min: undefined, reps_max: undefined, duration_s: 30 }))).ok, true)
    assert.equal((await check(withFirst({ weight_kg: 0 }))).ok, true)
  })
})

describe('problems the AI is sent', () => {
  test('an answer that does not fit the schema lists what is wrong, at most a dozen', async () => {
    assert.deepEqual(await problems('not an object'), ['answer: Invalid input: expected object, received string'])
    const a = withFirst({ sets: 0 })
    assert.match((await problems(a)).join('\n'), /plan\.days\.0\.exercises\.0\.sets: /)
    const wrecked = { reason: '', plan: { title: '', plan_type: 'x', weeks: 0, days: Array.from({ length: 7 }, () => ({ name: '', exercises: [{ name: '', sets: 0 }] })) } }
    const list = await problems(wrecked)
    assert.equal(list.length, DRAFT.problemsMax)
  })

  test('an exercise that is not in the list is named with likely matches, and the hint fits this case', async () => {
    const [p] = await problems(withFirst({ name: 'Bench Pres Barbell' }))
    assert.match(p, /Not in the person's exercise list: "Bench Pres Barbell"/)
    assert.match(p, /Use the exact title from EXERCISE LIST\.$/)
    assert.ok(!p.includes('find_exercises'))
    // A database failure is not a problem with the answer.
    await assert.rejects(checkDraft({ query: () => Promise.reject(new Error('db down')) } as never, await gatherFacts(h.db), goodAnswer()), /db down/)
  })

  test('each fixed preference the plan departs from', async () => {
    const set = (values: Record<string, unknown>) => setPreferences(h.db, { ...Object.fromEntries(Object.entries(values)) })
    await set({ blockWeeks: '12', trainingDays: ['mon', 'wed', 'fri'] })
    const answer = goodAnswer()
    answer.plan.plan_type = 'beginner' as never
    answer.plan.days.pop()
    answer.plan.days[0] = { ...answer.plan.days[0], weekday: 'tue' } as never
    const list = await problems(answer)
    assert.deepEqual(list.map((p) => p.split(';')[0].split('.')[0]), [
      'The plan is Beginner',
      'The plan runs 8 weeks',
      'The plan has 2 training days',
      'Not a usual training day: Tue',
    ])
  })

  test('easier weeks: sorted in the checked plan, refused when they do not fit the plan, and a problem when the preference is off', async () => {
    const withWeeks = (easier_weeks: number[]) => {
      const a = goodAnswer()
      return { ...a, plan: { ...a.plan, easier_weeks } }
    }
    const ok = await check(withWeeks([8, 4]))
    assert.equal(ok.ok, true, JSON.stringify(ok))
    assert.deepEqual(ok.ok && ok.result.plan.easier_weeks, [4, 8])
    const none = await check(withWeeks([]))
    assert.equal(none.ok && 'easier_weeks' in none.result.plan, false, 'an empty list is no list')
    assert.deepEqual(await problems(withWeeks([4, 4])), ['plan.easier_weeks: names a week twice'])
    assert.deepEqual(await problems(withWeeks([9])), ['plan.easier_weeks: names a week after the last one (the plan has 8)'])
    assert.deepEqual(await problems(withWeeks([1, 2, 3, 4, 5])), ['plan.easier_weeks: names more than half of the 8 weeks'])
    await setPreferences(h.db, { deloads: false })
    assert.deepEqual(await problems(withWeeks([4, 8])), ['The plan has easier weeks; the preference is not to schedule them.'])
    assert.equal((await check(withWeeks([]))).ok, true)
    assert.equal((await check(goodAnswer())).ok, true)
    assert.ok(JSON.stringify(draftSchema()).includes('easier_weeks'), 'the AI is told about the field')
  })

  test('equipment the preference does not allow', async () => {
    await setPreferences(h.db, { equipment: 'bodyweight' })
    let [p] = await problems(goodAnswer())
    assert.match(p, /^These exercises need equipment the person does not have: Bench Press \(Barbell\), Bent Over Row, Squat \(Barbell\), Dumbbell Curl\. The equipment preference is bodyweight\.$/)
    // Dumbbells allow dumbbell, no equipment, and exercises that list none.
    await setPreferences(h.db, { equipment: 'dumbbells' })
    ;[p] = await problems(goodAnswer())
    assert.match(p, /: Bench Press \(Barbell\), Bent Over Row, Squat \(Barbell\)\./)
    assert.equal(equipmentAllowed('full_gym', 'barbell'), true)
    assert.equal(equipmentAllowed('dumbbells', null), true)
    assert.equal(equipmentAllowed('bodyweight', 'dumbbell'), false)
    assert.equal(equipmentAllowed(undefined, 'barbell'), true)
  })

  test('warm-up sets when they are off, and effort targets when they are off', async () => {
    await setPreferences(h.db, { warmupSets: false })
    assert.deepEqual(await problems(goodAnswer()), ['The person turned warm-up sets off. Remove warmup_sets from: Bench Press (Barbell).'])
    await setPreferences(h.db, { warmupSets: true, trackEffort: false })
    assert.deepEqual(await problems(goodAnswer()), ['The person turned effort targets off. Remove rpe from: Bench Press (Barbell).'])
    await setPreferences(h.db, { trackEffort: true })
    assert.equal((await check(goodAnswer())).ok, true)
  })

  test('more than 20 hard sets a week for a muscle, counting secondary muscles by half', async () => {
    // Chest: 12 bench sets (1 each) + 12 push-up sets = 24. Triceps: half of 24 = 12, fine.
    const a = goodAnswer()
    a.plan.days[0].exercises = [{ name: 'Bench Press (Barbell)', sets: 12, reps_min: 6, reps_max: 8 }] as never
    a.plan.days[2].exercises = [{ name: 'Push Up', sets: 12, reps_min: 6, reps_max: 8 }] as never
    const list = await problems(a)
    assert.ok(list.includes('chest gets 24 hard sets a week. The most allowed is 20. Remove sets or exercises that work chest.'), list.join('|'))
    assert.ok(!list.some((p) => p.startsWith('triceps')))
    // 20 is allowed, and cardio is not a muscle.
    a.plan.days[2].exercises = [{ name: 'Push Up', sets: 8, reps_min: 6, reps_max: 8 }, { name: 'Treadmill', sets: 20, duration_s: 60 }] as never
    assert.ok(!(await problems(a)).some((p) => p.startsWith('chest') || p.startsWith('cardio')))
  })

  test('a day that runs more than 10% over the session length, with the numbers', async () => {
    await setPreferences(h.db, { sessionMinutes: '30' })
    const a = goodAnswer()
    // 4 exercises x 4 sets x (120 + 40) s is 43 minutes; 30 + 10% allows 33.
    a.plan.days[0].exercises = [0, 1, 2, 3].map((i) => ({ name: ['Bench Press (Barbell)', 'Bent Over Row', 'Dumbbell Curl', 'Lunge'][i], sets: 4, reps_min: 8, reps_max: 10 })) as never
    assert.deepEqual(await problems(a), ["Day 1 takes about 43 minutes by Pewceps' estimate. The session length is 30 minutes and up to 33 is allowed. Remove sets or exercises."])
    // Short rests make it fit, warm-up sets included: 4 x (4 x 70 + 60) s is 23 minutes.
    for (const e of a.plan.days[0].exercises as object[]) Object.assign(e, { rest_s: 30, warmup_sets: 1 })
    assert.equal((await check(a)).ok, true)
    // The same day with long rests is over the limit again.
    for (const e of a.plan.days[0].exercises as object[]) Object.assign(e, { rest_s: 300 })
    assert.match((await problems(a))[0], /^Day 1 takes about 95 minutes/)
  })

  test('long sessions: a 2-hour day with long rests passes, and the weekly set cap still holds at 3 hours', async () => {
    const long = (extra: object = {}) => {
      const a = goodAnswer()
      // 4 sets of 5 exercises: 4 x (300 + 40) s on four of them and 4 x (240 + 40) s on the last is about 109 minutes.
      a.plan.days[0].exercises = ['Bench Press (Barbell)', 'Bent Over Row', 'Dumbbell Curl', 'Lunge', 'Squat (Barbell)'].map((name, i) => ({ name, sets: 4, reps_min: 5, reps_max: 8, rest_s: i === 4 ? 240 : 300, ...extra })) as never
      return a
    }
    await setPreferences(h.db, { sessionMinutes: '120' })
    assert.equal((await check(long())).ok, true)
    assert.match((await problems((await setPreferences(h.db, { sessionMinutes: '60' }), long())))[0], /^Day 1 takes about 109 minutes .* The session length is 60 minutes and up to 66 is allowed/)
    await setPreferences(h.db, { sessionMinutes: '180' })
    assert.equal((await check(long())).ok, true)
    // The longest rest the plan accepts (900 s) fits the schema; a day of it is over the limit.
    const over = long({ rest_s: 900, sets: 3 })
    assert.match((await problems(over))[0], /^Day 1 takes about 235 minutes .* The session length is 180 minutes and up to 198 is allowed/)
    // 24 chest sets are refused at 180 minutes just as at 60.
    const many = goodAnswer()
    many.plan.days[0].exercises = [{ name: 'Bench Press (Barbell)', sets: 12, reps_min: 6, reps_max: 8 }] as never
    many.plan.days[2].exercises = [{ name: 'Push Up', sets: 12, reps_min: 6, reps_max: 8 }] as never
    assert.ok((await problems(many)).includes('chest gets 24 hard sets a week. The most allowed is 20. Remove sets or exercises that work chest.'))
  })

  test('a weight above what the best recent set supports, with the number they can do', async () => {
    // Best set: 60 kg for 8. At 6 reps that supports 63.33 kg, so 63 is shown and 66 is within 5%.
    const [p] = await problems(withFirst({ weight_kg: 100 }))
    assert.equal(p, 'Bench Press (Barbell): 100 kg is too heavy for 6 reps. The person\'s best set in the last 12 weeks supports about 63 kg.')
    assert.equal((await check(withFirst({ weight_kg: 66 }))).ok, true)
    assert.equal((await check(withFirst({ weight_kg: 67 }))).ok, false)
    // Old sets do not count.
    await h.db.query(`update workouts set start_at = start_at - interval '200 days'`)
    const r = await check(withFirst({ weight_kg: 100 }))
    assert.equal(r.ok, true)
    assert.match((r as { result: { notes: string[] } }).result.notes[0], /^No recent weight for Bench Press/)
  })

  test('problems from every check come together, in order', async () => {
    await setPreferences(h.db, { warmupSets: false, sessionMinutes: '30' })
    const a = withFirst({ sets: 20, weight_kg: 200 })
    const list = await problems(a)
    const starts = [/^The person turned warm-up sets off/, /^chest gets 23 hard sets/, /^Day 1 takes about/, /^Bench Press \(Barbell\): 200 kg is too heavy/]
    assert.equal(list.length, starts.length, list.join('|'))
    for (const [i, start] of starts.entries()) assert.match(list[i], start)
  })
})

describe('what the AI is asked for', () => {
  test('the schema has the plan without a start date, and no hint to call a tool', () => {
    const schema = draftSchema() as any
    // The real CLI refuses a schema with $schema in it.
    assert.ok(!('$schema' in schema))
    assert.deepEqual(Object.keys(schema.properties).sort(), ['plan', 'reason'])
    assert.ok(!('starts_on' in schema.properties.plan.properties))
    assert.equal(schema.properties.reason.maxLength, DRAFT.reasonMax)
    assert.ok(!JSON.stringify(schema).includes('find_exercises'))
    assert.ok(!JSON.stringify(schema).includes('save_workout_plan'))
  })
})
