import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { openDb } from '../src/db.js'
import { addDays, today, weekOf } from '../src/views.js'
import { BadFromWeek, savePlan, StalePlan } from '../src/workouts/plan.js'
import { PLAN_TYPES } from '../src/workouts/plan-types.js'
import { FIELDS, isRelevant, type Answers } from '../src/workouts/preferences.js'
import { harness, mcpConnect, mcpSignIn } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const set = (key: string, value: unknown) => h.call(`/api/workouts/preferences/${key}`, 'PUT', { value })
const plan = (days = 1, extra: object = {}) => ({
  title: 'Block 1',
  plan_type: 'steady',
  starts_on: '2026-12-01',
  weeks: 8,
  days: Array.from({ length: days }, (_, i) => ({
    name: `Day ${i + 1}`,
    exercises: [{ name: 'Bench Press (Barbell)', sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60 }],
  })),
  ...extra,
})
const assistant = async () => mcpConnect(h, (await mcpSignIn(h, 'Claude')).access)

describe('workout preferences', () => {
  test('every field is well formed: options, ranges, defaults and earlier controlling fields', () => {
    assert.equal(new Set(FIELDS.map((f) => f.key)).size, FIELDS.length)
    for (const [i, f] of FIELDS.entries()) {
      if (f.type === 'single' || f.type === 'multi') assert.ok(f.options?.length, f.key)
      if (f.type === 'number') assert.ok(f.min !== undefined && f.max !== undefined, f.key)
      if (f.type === 'single' && f.default !== undefined) assert.ok(f.options!.some(([v]) => v === f.default), f.key)
      for (const c of [f.showIf ?? []].flat()) assert.ok(FIELDS.slice(0, i).some((p) => p.key === c.key), f.key)
    }
  })

  test('fields save one by one, clear with null, and refuse what they do not allow', async () => {
    assert.deepEqual((await h.get('/api/workouts/preferences')).answers, {})
    for (const [key, value] of [['goal', 'strength'], ['trainingDays', ['fri', 'mon', 'mon']], ['heightCm', 180.5], ['deloads', false], ['meetDate', '2027-03-01'], ['yearGoal', ' 100 kg bench ']] as const) {
      assert.equal((await set(key, value)).status, 200, key)
    }
    assert.deepEqual((await h.get('/api/workouts/preferences')).answers, {
      goal: 'strength', trainingDays: ['mon', 'fri'], heightCm: 180.5, deloads: false, meetDate: '2027-03-01', yearGoal: '100 kg bench',
    })
    for (const [key, value] of [['goal', 'fly'], ['goal', ['strength']], ['trainingDays', 'mon'], ['trainingDays', ['noday']], ['heightCm', 20], ['heightCm', '180'], ['deloads', 'yes'], ['meetDate', '2027-02-30'], ['yearGoal', 'x'.repeat(301)], ['made_up', 1], ['constructor', 1], ['goal', undefined]] as const) {
      assert.equal((await set(key, value)).status, 400, `${key} ${value}`)
    }
    await set('goal', null)
    await set('trainingDays', [])
    await set('yearGoal', '  \t ') // text that is only spaces is a cleared answer
    const { answers } = await h.get('/api/workouts/preferences')
    assert.ok(!('goal' in answers) && !('trainingDays' in answers) && !('yearGoal' in answers) && answers.heightCm === 180.5)
  })

  test('session lengths go up to 3 hours, with the long ones in hours', async () => {
    const field = (await h.get('/api/workouts/preferences')).sections.flatMap((s: any) => s.fields).find((f: any) => f.key === 'sessionMinutes')
    assert.deepEqual(field.options.map(([v]: string[]) => v), ['30', '45', '60', '75', '90', '105', '120', '150', '180'])
    assert.deepEqual(field.options.map(([, l]: string[]) => l).slice(4), ['90 min', '105 min', '2 hours', '2 h 30 min', '3 hours'])
    await set('sessionMinutes', '180')
    assert.equal((await h.get('/api/workouts/preferences')).answers.sessionMinutes, '180')
    assert.equal((await set('sessionMinutes', '200')).status, 400)
  })

  test('an assistant reads the relevant ones in words, sees what is missing, and has no way to change them', async () => {
    await set('goal', 'strength')
    await set('strengthLifts', ['bench'])
    await set('look', 'v_taper') // from another goal: kept, not sent
    const { client, call } = await assistant()
    const r = await call('get_workout_preferences')
    const of = (key: string) => r.preferences.find((p: any) => p.key === key)
    assert.deepEqual(of('goal'), { section: 'Goal', key: 'goal', label: 'Training for', value: 'Strength', unit: null, is_default: false })
    assert.deepEqual(of('strengthLifts').value, ['Bench press'])
    assert.deepEqual([of('blockWeeks').value, of('blockWeeks').is_default], ['8 weeks', true])
    assert.equal(of('look'), undefined)
    assert.ok(!r.missing.some((m: any) => m.key === 'look' || m.key === 'injuryNote'))
    assert.deepEqual(r.missing.filter((m: any) => m.required).map((m: any) => m.key), ['daysPerWeek', 'sessionMinutes', 'equipment', 'experience'])
    assert.match(r.last_changed, /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/)
    // The only other preference tool proposes a change; it saves nothing until the person accepts (test/suggestions.test.ts).
    assert.deepEqual((await client.listTools()).tools.map((t) => t.name).filter((n) => /preference/.test(n)), ['get_workout_preferences', 'suggest_preference_change'])
    await call('suggest_preference_change', { key: 'goal', value: 'general', reason: 'Test' })
    assert.equal((await h.get('/api/workouts/preferences')).answers.goal, 'strength')
    await client.close()
  })
})

describe('the goal fields about weight', () => {
  const field = (key: string) => FIELDS.find((f) => f.key === key)!
  const shown = (key: string, answers: Answers) => isRelevant(field(key), answers)

  test('target bodyweight follows the direction, right after it; muscle while losing weight follows fat loss or losing', () => {
    const keys = FIELDS.map((f) => f.key)
    assert.deepEqual(keys.slice(keys.indexOf('weightDirection'), keys.indexOf('weightDirection') + 3), ['weightDirection', 'lookWeightKg', 'muscleWhileLosing'])
    assert.deepEqual([field('lookWeightKg').label, field('lookWeightKg').unit, field('lookWeightKg').type], ['Target bodyweight', 'kg', 'number'])
    const m = field('muscleWhileLosing')
    assert.deepEqual([m.label, m.default, m.help, m.options], ['Muscle while losing weight', 'auto', 'Building is slower weight loss. Keeping allows a faster pace.', [['auto', 'Let the planner pick'], ['build', 'Build muscle'], ['keep', 'Keep muscle']]])
    assert.equal(field('blockGoal').help, 'About 12 weeks.')
    for (const [answers, look, muscle] of [
      [{ goal: 'aesthetics', weightDirection: 'lose' }, true, true],
      [{ goal: 'aesthetics', weightDirection: 'gain' }, true, false],
      [{ goal: 'aesthetics', weightDirection: 'hold' }, false, false],
      [{ goal: 'aesthetics', weightDirection: 'auto' }, false, false],
      [{ goal: 'aesthetics' }, false, false],
      [{ goal: 'fat_loss' }, false, true],
      [{ goal: 'fat_loss', weightDirection: 'gain' }, false, true],
      // A stale bodyweight answer under another goal shows neither, and a stale choice shows nothing of its own.
      [{ goal: 'strength', weightDirection: 'lose' }, false, false],
      [{ goal: 'general', weightDirection: 'gain', muscleWhileLosing: 'keep' }, false, false],
      [{}, false, false],
    ] as [Answers, boolean, boolean][]) {
      assert.equal(shown('lookWeightKg', answers), look, `look ${JSON.stringify(answers)}`)
      assert.equal(shown('muscleWhileLosing', answers), muscle, `muscle ${JSON.stringify(answers)}`)
    }
  })

  test('saves and refuses like any field, and an assistant reads them only when they apply', async () => {
    assert.equal((await set('muscleWhileLosing', 'keep')).status, 200)
    assert.equal((await set('muscleWhileLosing', 'maybe')).status, 400)
    assert.equal((await set('lookWeightKg', 76.5)).status, 200)
    assert.equal((await set('lookWeightKg', 0)).status, 400)
    assert.equal((await set('lookWeightKg', 501)).status, 400)
    await set('goal', 'general')
    const { client, call } = await assistant()
    const keys = async () => (await call('get_workout_preferences')).preferences.map((p: any) => p.key)
    assert.ok(!(await keys()).includes('muscleWhileLosing') && !(await keys()).includes('lookWeightKg'))
    await assert.rejects(call('suggest_preference_change', { key: 'muscleWhileLosing', value: 'build', reason: 'Test' }), /does not apply to the person's current answers/)
    await set('goal', 'fat_loss')
    const read = (await call('get_workout_preferences')).preferences.find((p: any) => p.key === 'muscleWhileLosing')
    assert.deepEqual([read.label, read.value, read.is_default], ['Muscle while losing weight', 'Keep muscle', false])
    await set('muscleWhileLosing', null)
    assert.deepEqual((await call('get_workout_preferences')).preferences.find((p: any) => p.key === 'muscleWhileLosing').value, 'Let the planner pick')
    await client.close()
  })
})

describe('the plan type in preferences', () => {
  test('is offered as a field, defaults to the app\'s pick, and refuses anything else', async () => {
    const { sections } = await h.get('/api/workouts/preferences')
    const field = sections.flatMap((s: any) => s.fields).find((f: any) => f.key === 'planType')
    assert.equal(field.default, 'auto')
    assert.equal(sections.find((s: any) => s.title === 'Plan options').fields[0].key, 'planType')
    assert.equal((await set('planType', 'blocks')).status, 200)
    assert.equal((await set('planType', 'p90x')).status, 400)
    assert.equal((await set('planType', ['blocks'])).status, 400)
    assert.equal((await h.get('/api/workouts/preferences')).answers.planType, 'blocks')
  })

  test('the pick comes with the preferences and again with every save, so the page can show it', async () => {
    const first = await h.get('/api/workouts/preferences')
    assert.deepEqual(first.planType, { type: null, label: null, description: null, reason: 'Set your goal and your lifting experience and the app will pick a plan type.', chosenBy: null })
    assert.ok(!('guide' in first.planType), 'the guide is for assistants')
    const saved = async (key: string, value: unknown) => JSON.parse((await set(key, value)).text).planType
    assert.equal((await saved('goal', 'strength')).reason, 'Set your lifting experience and the app will pick a plan type.')
    const strength = await saved('experience', 'advanced')
    assert.deepEqual([strength.type, strength.label, strength.chosenBy], ['heavy_light', 'Heavy and light days', 'app'])
    assert.equal((await saved('experience', 'new')).type, 'beginner')
    assert.equal((await saved('goal', 'powerlifting')).type, 'beginner')
    assert.equal((await saved('experience', 'advanced')).type, 'blocks')
    assert.equal((await saved('blockWeeks', '4')).type, 'heavy_light')
    assert.equal((await saved('blockWeeks', '8')).type, 'blocks')
    // A meet date counts only for powerlifting, and a past one counts for nothing.
    assert.equal((await saved('experience', 'intermediate')).type, 'heavy_light')
    assert.equal((await saved('meetDate', '2999-01-01')).type, 'blocks')
    assert.equal((await saved('meetDate', '2000-01-01')).type, 'heavy_light')
    await set('meetDate', '2999-01-01')
    assert.equal((await saved('goal', 'general')).type, 'steady')
    const chosen = await saved('planType', 'build_up')
    assert.deepEqual([chosen.type, chosen.chosenBy, chosen.reason], ['build_up', 'person', 'You chose Build-up weeks.'])
    assert.equal((await saved('planType', 'auto')).type, 'steady')
    assert.equal((await saved('planType', null)).type, 'steady', 'cleared is the same as auto')
    assert.deepEqual((await h.get('/api/workouts/preferences')).planType, await saved('goal', 'general'))
    assert.equal((await set('goal', 'fly')).status, 400)
  })

  test('assistants get the pick with the guide for writing it', async () => {
    const { client, call } = await assistant()
    const none = (await call('get_workout_preferences')).plan_type
    assert.deepEqual(none, { type: null, label: null, reason: 'Set your goal and your lifting experience and the app will pick a plan type.', chosen_by: null, guide: null })
    await set('goal', 'powerlifting')
    await set('experience', 'advanced')
    const r = await call('get_workout_preferences')
    assert.deepEqual(r.plan_type, {
      type: 'blocks',
      label: 'Strength blocks',
      reason: 'You are an experienced lifter training for powerlifting. Strength blocks build volume, then heavy work, then a peak.',
      chosen_by: 'app',
      guide: PLAN_TYPES.blocks.guide,
    })
    assert.ok(!r.missing.some((m: any) => m.key === 'experience'))
    assert.ok(r.preferences.some((p: any) => p.key === 'planType' && p.is_default && p.value === 'Let the app pick'))
    await set('planType', 'steady')
    const chosen = (await call('get_workout_preferences')).plan_type
    assert.deepEqual([chosen.type, chosen.chosen_by, chosen.guide], ['steady', 'person', PLAN_TYPES.steady.guide])
    assert.match(client.getInstructions() ?? '', /plan_type.*get_plan_progress.*Name exercises with find_exercises/)
    await client.close()
  })
})

describe('preferences that depend on others', () => {
  test('a multiple-choice answer can show a field, and free text is described as written', async () => {
    const { client, call } = await assistant()
    const keys = async () => (await call('get_workout_preferences')).preferences.map((p: any) => p.key)
    const missing = async () => (await call('get_workout_preferences')).missing.map((m: any) => m.key)
    assert.ok(!(await missing()).includes('injuryNote'))
    await set('injuries', ['knee', 'wrist'])
    assert.ok((await missing()).includes('injuryNote'), 'asked about the injury once one is named')
    await set('injuryNote', 'Left knee, after a run')
    await set('yearGoal', 'A 100 kg bench')
    await set('equipment', 'dumbbells')
    const r = await call('get_workout_preferences')
    const of = (key: string) => r.preferences.find((p: any) => p.key === key).value
    assert.deepEqual([of('injuries'), of('injuryNote'), of('yearGoal'), of('equipment')], [['Knee', 'Wrist'], 'Left knee, after a run', 'A 100 kg bench', 'Dumbbells and bench'])
    await set('injuries', null)
    assert.ok(!(await keys()).includes('injuryNote'))
    await client.close()
  })

  test('a stored answer for a field that no longer exists is ignored', async () => {
    await h.db.query(`insert into workout_preferences (key, value) values ('retired', '"x"'), ('goal', '"strength"')`)
    assert.deepEqual((await h.get('/api/workouts/preferences')).answers, { goal: 'strength' })
  })
})

describe('workout plan', () => {
  test('saves versions with reasons and the assistant\'s name; a stale base is refused', async () => {
    const { client, call } = await assistant()
    const empty = await call('get_workout_plan')
    assert.deepEqual([empty.version, empty.plan, empty.history], [null, null, []])
    await assert.rejects(call('save_workout_plan', { based_on_version: 4, reason: 'x', plan: plan() }), /There is no plan yet/)
    assert.equal((await call('save_workout_plan', { based_on_version: null, reason: 'First plan', plan: plan() })).version, 1)
    await assert.rejects(call('save_workout_plan', { based_on_version: null, reason: 'x', plan: plan() }), /version 1, not none/)
    assert.equal((await call('save_workout_plan', { based_on_version: 1, reason: 'More volume', plan: plan(2) })).version, 2)
    await assert.rejects(call('save_workout_plan', { based_on_version: 1, reason: 'x', plan: plan() }), /version 2, not 1/)

    const now = await call('get_workout_plan')
    assert.deepEqual([now.version, now.plan], [2, plan(2)])
    assert.deepEqual(now.history.map((v: any) => [v.version, v.reason, v.author]), [[2, 'More volume', 'Claude'], [1, 'First plan', 'Claude']])
    assert.deepEqual((await h.get('/api/workouts/plan')).versions.map((v: any) => v.version), [2, 1])
    await client.close()
  })

  test('of two saves at once on the same version, one wins', async () => {
    const { client, call } = await assistant()
    const save = () => call('save_workout_plan', { based_on_version: null, reason: 'x', plan: plan() })
    const results = await Promise.allSettled([save(), save(), save()])
    assert.equal(results.filter((r) => r.status === 'fulfilled').length, 1)
    assert.equal((await h.get('/api/workouts/plan')).versions.length, 1)
    await client.close()
  })

  test('refuses malformed plans', async () => {
    const { client, call } = await assistant()
    const withExercise = (e: object) => plan(1, { days: [{ name: 'A', exercises: [{ name: 'Row', sets: 3, ...e }] }] })
    const bad = [
      withExercise({}), withExercise({ reps_min: 5 }), withExercise({ reps_min: 9, reps_max: 5 }), withExercise({ reps_min: 5, reps_max: 5, duration_s: 30 }), withExercise({ reps_min: 5, duration_s: 30 }),
      plan(0), plan(8), plan(1, { weeks: 0 }),
      plan(1, { days: ['A', 'B'].map((name) => ({ name, weekday: 'mon', exercises: plan().days[0].exercises })) }),
    ]
    for (const p of bad) await assert.rejects(call('save_workout_plan', { based_on_version: null, reason: 'x', plan: p }), JSON.stringify(p))
    assert.equal((await call('save_workout_plan', { based_on_version: null, reason: 'Timed', plan: withExercise({ duration_s: 45 }) })).version, 1)
    await client.close()
  })

  test('flags a plan that departs from the preferences, or that they changed after', async () => {
    await set('daysPerWeek', '3')
    await set('trainingDays', ['mon', 'wed', 'fri'])
    const { client, call } = await assistant()
    const p = plan(2)
    Object.assign(p.days[0], { weekday: 'tue' })
    const saved = await call('save_workout_plan', { based_on_version: null, reason: 'First', plan: p })
    assert.deepEqual(saved.mismatches, ['The plan has 2 training days; the preference is 3.', 'Not a usual training day: Tue.'])
    assert.equal((await call('get_workout_plan')).preferences_changed_since, false)
    // Saving the same value again is not a change.
    await set('daysPerWeek', '3')
    assert.equal((await call('get_workout_plan')).preferences_changed_since, false)
    await set('daysPerWeek', '2')
    const after = await h.get('/api/workouts/plan')
    assert.deepEqual([after.preferencesChanged, after.mismatches], [true, ['Not a usual training day: Tue.']])
    await client.close()
  })

  test('going back adds a new version and still notices older preference changes', async () => {
    const { client, call } = await assistant()
    await call('save_workout_plan', { based_on_version: null, reason: 'First', plan: plan(1) })
    await set('daysPerWeek', '2')
    await call('save_workout_plan', { based_on_version: 1, reason: 'Second', plan: plan(2) })
    assert.equal((await h.get('/api/workouts/plan')).preferencesChanged, false)
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 1 })).status, 200)
    const now = await h.get('/api/workouts/plan')
    assert.deepEqual([now.versions[0].version, now.versions[0].reason, now.versions[0].author, now.versions[0].plan], [3, 'Went back to version 1', null, plan(1)])
    assert.equal(now.preferencesChanged, true)
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 9 })).status, 404)
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: '1' })).status, 400)
    await client.close()
  })

  test('neither preferences nor plan is served on the public port', async () => {
    for (const path of ['preferences', 'plan']) assert.equal((await fetch(`${h.mcpBase}/api/workouts/${path}`)).status, 404)
  })
})

describe('easier weeks in the plan', () => {
  const stored = async (version: number) => (await h.db.query('select plan from workout_plans where version = $1', [version])).rows[0].plan
  const save = (call: any, p: object, based: number | null = null) => call('save_workout_plan', { based_on_version: based, reason: 'Easier weeks', plan: p })

  test('are saved sorted, an empty list is no list, and a plan from before has none', async () => {
    const { client, call } = await assistant()
    await save(call, plan(1))
    assert.ok(!('easier_weeks' in (await stored(1))), 'a plan with none stores no field')
    await save(call, plan(1, { easier_weeks: [8, 4] }), 1)
    assert.deepEqual((await stored(2)).easier_weeks, [4, 8])
    await save(call, plan(1, { easier_weeks: [] }), 2)
    assert.ok(!('easier_weeks' in (await stored(3))))
    assert.deepEqual((await call('get_workout_plan')).plan, plan(1))
    await client.close()
  })

  test('are refused when repeated, outside the plan, or more than half of the weeks', async () => {
    const { client, call } = await assistant()
    const refused = [[3, 3], [9], [0], [-1], [2.5], [1, 2, 3, 4, 5], [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14]]
    for (const easier_weeks of refused) await assert.rejects(save(call, plan(1, { easier_weeks })), JSON.stringify(easier_weeks))
    await assert.rejects(save(call, plan(1, { easier_weeks: [3, 3] })), /names a week twice/)
    await assert.rejects(save(call, plan(1, { easier_weeks: [9] })), /after the last one \(the plan has 8\)/)
    await assert.rejects(save(call, plan(1, { easier_weeks: [1, 2, 3, 4, 5] })), /names more than half of the 8 weeks/)
    assert.equal((await save(call, plan(1, { easier_weeks: [1, 2, 3, 4] }))).version, 1, 'exactly half is allowed')
    assert.equal((await save(call, plan(1, { weeks: 1, easier_weeks: [] }), 1)).version, 2)
    await assert.rejects(save(call, plan(1, { weeks: 1, easier_weeks: [1] }), 2), /names more than half of the 1 weeks/)
    await client.close()
  })

  test('the tool describes them for assistants: lowered by Pewceps, never written into the plan', async () => {
    const { client } = await assistant()
    const tool = (await client.listTools()).tools.find((t) => t.name === 'save_workout_plan')!
    const field = (tool.inputSchema as any).properties.plan.properties.easier_weeks
    assert.match(field.description, /Weeks with about 40% fewer sets at the same weight\. Pewceps lowers the sets itself: do not write the lower numbers into the plan\./)
    await client.close()
  })

  test('a saved plan departs from the preferences when it has easier weeks they switch off; the plan page does not say so', async () => {
    const { client, call } = await assistant()
    const withEasier = plan(1, { easier_weeks: [4, 8] })
    const on = await save(call, withEasier)
    assert.deepEqual(on.mismatches, [], 'on by default')
    await set('deloads', true)
    assert.deepEqual((await h.get('/api/workouts/plan')).mismatches, [])
    await set('deloads', false)
    const line = 'The plan has easier weeks; the preference is not to schedule them.'
    // An easier week can be what the person asked for at a weekly check-in, so the plan page does not complain about it.
    assert.deepEqual((await h.get('/api/workouts/plan')).mismatches, [])
    assert.deepEqual((await save(call, withEasier, 1)).mismatches, [line])
    assert.deepEqual((await save(call, plan(1), 2)).mismatches, [], 'none, and off: fine')
    assert.deepEqual((await save(call, plan(1, { easier_weeks: [] }), 3)).mismatches, [])
    await client.close()
  })

  test('the guides tell assistants to use easier_weeks and never to write the lower sets', () => {
    for (const id of ['steady', 'build_up', 'blocks'] as const) assert.match(PLAN_TYPES[id].guide, /easier_weeks/, id)
    for (const id of ['steady', 'build_up'] as const) assert.match(PLAN_TYPES[id].guide, /write the normal sets in days/, id)
    assert.match(PLAN_TYPES.build_up.guide, /last week of each block is an easier week/)
    assert.match(PLAN_TYPES.build_up.guide, /\[4, 8\]/)
    assert.match(PLAN_TYPES.beginner.guide, /No scheduled easier weeks/)
    assert.doesNotMatch(PLAN_TYPES.beginner.guide + PLAN_TYPES.heavy_light.guide, /easier_weeks/)
  })
})

describe('a version that starts on a later week', () => {
  const thisWeek = () => weekOf(today('UTC'))
  const input = (extra: object = {}) => plan(1, { starts_on: addDays(thisWeek(), -14), ...extra }) as any
  const fromWeekOf = async (version: number) => (await h.db.query(`select to_char(from_week, 'YYYY-MM-DD') as w from workout_plans where version = $1`, [version])).rows[0].w

  test('is stored with the version, shown in the plan, and is null when not given', async () => {
    const first = await savePlan(h.db, null, input(), 'First', null)
    assert.equal(first.fromWeek, null)
    const next = addDays(thisWeek(), 7)
    const second = await savePlan(h.db, 1, input(), 'Second', 'Claude', next)
    assert.equal(second.fromWeek, next)
    assert.deepEqual([await fromWeekOf(1), await fromWeekOf(2)], [null, next])
    assert.deepEqual((await h.get('/api/workouts/plan')).versions.map((v: any) => v.fromWeek), [next, null])
    // This week's Monday is allowed too.
    assert.equal((await savePlan(h.db, 2, input(), 'Third', null, thisWeek())).fromWeek, thisWeek())
  })

  test('has to be a Monday, this week or next', async () => {
    const refused = async (from: string, message: RegExp) => {
      await assert.rejects(savePlan(h.db, null, input(), 'x', null, from), (e: unknown) => e instanceof BadFromWeek && message.test((e as Error).message), from)
    }
    await refused(addDays(thisWeek(), 1), /Monday/)
    await refused(addDays(thisWeek(), -7), /begun already/)
    await refused(addDays(thisWeek(), 14), /later than next week/)
    assert.equal((await h.db.query('select 1 from workout_plans')).rowCount, 0, 'nothing was saved')
    // The time zone decides which Monday is this week: Auckland is a day ahead of Los Angeles.
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Pacific/Auckland' })
    const nz = weekOf(today('Pacific/Auckland'))
    assert.equal((await savePlan(h.db, null, input(), 'NZ', null, addDays(nz, 7))).fromWeek, addDays(nz, 7))
    await assert.rejects(savePlan(h.db, 1, input(), 'x', null, addDays(nz, 14)), BadFromWeek)
  })

  test('a stale base still wins over the date, and the date is checked before anything is locked', async () => {
    await savePlan(h.db, null, input(), 'First', null)
    await assert.rejects(savePlan(h.db, null, input(), 'x', null, addDays(thisWeek(), 7)), StalePlan)
    await assert.rejects(savePlan(h.db, 1, input(), 'x', null, addDays(thisWeek(), 3)), BadFromWeek)
  })

  test('going back to a version is in force at once, whatever the start of the version it copies', async () => {
    await savePlan(h.db, null, input(), 'First', null)
    await savePlan(h.db, 1, input({ title: 'Later' }), 'Second', null, addDays(thisWeek(), 7))
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 2 })).status, 200)
    assert.equal((await h.call('/api/workouts/plan/restore', 'POST', { version: 1 })).status, 200)
    assert.deepEqual(await Promise.all([1, 2, 3, 4].map(fromWeekOf)), [null, addDays(thisWeek(), 7), null, null])
  })

  test('the column is added to a database that has the table without it, keeping its rows', async () => {
    await savePlan(h.db, null, input(), 'First', null)
    await savePlan(h.db, 1, input(), 'Second', null, addDays(thisWeek(), 7))
    await h.db.query('alter table workout_plans drop column from_week')
    const url = (h.db as any).options.connectionString as string
    const reopened = await openDb(url)
    try {
      const { rows } = await reopened.query('select version, from_week from workout_plans order by version')
      assert.deepEqual(rows, [{ version: 1, from_week: null }, { version: 2, from_week: null }], 'old rows are in force at once')
    } finally {
      await reopened.end()
    }
    // A second start changes nothing.
    await savePlan(h.db, 2, input(), 'Third', null, addDays(thisWeek(), 7))
    await openDb(url).then((d) => d.end())
    assert.equal(await fromWeekOf(3), addDays(thisWeek(), 7))
  })
})
