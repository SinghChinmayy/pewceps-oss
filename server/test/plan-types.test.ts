import assert from 'node:assert/strict'
import { describe, test } from 'node:test'
import { describePick, PLAN_TYPE_IDS, PLAN_TYPES, pickPlanType, type PlanTypePick } from '../src/workouts/plan-types.js'
import { FIELDS, type Answers } from '../src/workouts/preferences.js'

const TODAY = '2026-12-22'
const pick = (answers: Answers) => pickPlanType(answers, TODAY)
const type = (answers: Answers) => pick(answers).type

describe('plan types', () => {
  test('there are five, each with a label, a sentence for the person and a guide for an assistant', () => {
    assert.deepEqual(PLAN_TYPE_IDS, ['beginner', 'steady', 'build_up', 'heavy_light', 'blocks'])
    assert.deepEqual(PLAN_TYPE_IDS.map((id) => PLAN_TYPES[id].label), ['Beginner', 'Steady', 'Build-up weeks', 'Heavy and light days', 'Strength blocks'])
    for (const id of PLAN_TYPE_IDS) {
      const t = PLAN_TYPES[id]
      assert.match(t.description, /^[A-Z][^.]*\.$/, `${id} description is one sentence`)
      assert.ok(t.guide.length > 80 && t.guide.length < 700, `${id} guide is short but useful`)
    }
  })

  test('the preference field lists the same types, in the same words, after "Let the app pick"', () => {
    const field = FIELDS.find((f) => f.key === 'planType')!
    assert.equal(field.type, 'single')
    assert.equal(field.default, 'auto')
    assert.deepEqual(field.options, [['auto', 'Let the app pick'], ...PLAN_TYPE_IDS.map((id) => [id, PLAN_TYPES[id].label])])
    // It is the first field of Plan options, and lifting experience is needed for a plan.
    assert.equal(FIELDS[FIELDS.findIndex((f) => f.key === 'split') - 1].key, 'planType')
    assert.equal(FIELDS.find((f) => f.key === 'experience')!.required, true)
  })
})

describe('picking a plan type', () => {
  test('without a goal or experience it says which one is missing', () => {
    assert.deepEqual(pick({}), { type: null, reason: 'Set your goal and your lifting experience and the app will pick a plan type.' })
    assert.deepEqual(pick({ experience: 'advanced' }), { type: null, reason: 'Set your goal and the app will pick a plan type.' })
    assert.deepEqual(pick({ goal: 'strength' }), { type: null, reason: 'Set your lifting experience and the app will pick a plan type.' })
    assert.equal(type({ planType: 'auto', goal: 'strength' }), null)
  })

  test('someone new to lifting gets Beginner, whatever the goal', () => {
    for (const goal of ['aesthetics', 'strength', 'powerlifting', 'fat_loss', 'general']) {
      const p = pick({ goal, experience: 'new' })
      assert.deepEqual([p.type, (p as any).chosenBy], ['beginner', 'app'], goal)
      assert.match(p.reason, /under a year/)
    }
  })

  test('size, fat loss and general fitness get Steady, with the goal in the reason', () => {
    for (const [goal, words] of [['aesthetics', 'size and looks'], ['fat_loss', 'fat loss'], ['general', 'general fitness']]) {
      for (const experience of ['intermediate', 'advanced']) {
        const p = pick({ goal, experience })
        assert.equal(p.type, 'steady', `${goal} ${experience}`)
        assert.ok(p.reason.includes(words), p.reason)
      }
    }
  })

  test('strength gets heavy and light days', () => {
    for (const experience of ['intermediate', 'advanced']) assert.equal(type({ goal: 'strength', experience }), 'heavy_light')
    assert.match(pick({ goal: 'strength', experience: 'advanced' }).reason, /strength/)
  })

  test('powerlifting: blocks for an advanced lifter, or when a meet is today or later; otherwise heavy and light', () => {
    const lifting = { goal: 'powerlifting', experience: 'intermediate' }
    assert.equal(type({ ...lifting, experience: 'advanced' }), 'blocks')
    assert.match(pick({ ...lifting, experience: 'advanced' }).reason, /experienced lifter/)
    assert.equal(type(lifting), 'heavy_light')
    assert.match(pick(lifting).reason, /no meet coming up/)
    assert.equal(type({ ...lifting, meetDate: '2027-03-01' }), 'blocks')
    assert.match(pick({ ...lifting, meetDate: '2027-03-01' }).reason, /meet is on 2027-03-01/)
    assert.equal(type({ ...lifting, meetDate: TODAY }), 'blocks', 'the meet is today')
    assert.equal(type({ ...lifting, meetDate: '2026-12-21' }), 'heavy_light', 'the meet was yesterday')
    assert.match(pick({ ...lifting, meetDate: '2026-12-21' }).reason, /no meet coming up/)
    assert.equal(type({ ...lifting, experience: 'advanced', meetDate: '2020-01-01' }), 'blocks', 'advanced does not need a meet')
  })

  test('a meet date saved under another goal is ignored', () => {
    assert.equal(type({ goal: 'strength', experience: 'intermediate', meetDate: '2027-03-01' }), 'heavy_light')
    assert.equal(type({ goal: 'general', experience: 'advanced', meetDate: '2027-03-01' }), 'steady')
  })

  test('blocks need 8 weeks: the default is 8, shorter falls back to heavy and light with a reason', () => {
    const meet = { goal: 'powerlifting', experience: 'intermediate', meetDate: '2027-03-01' }
    assert.equal(type({ ...meet, blockWeeks: '8' }), 'blocks')
    assert.equal(type({ ...meet, blockWeeks: '12' }), 'blocks')
    for (const blockWeeks of ['4', '6']) {
      const p = pick({ ...meet, blockWeeks })
      assert.equal(p.type, 'heavy_light')
      assert.match(p.reason, new RegExp(`at least 8 weeks and your plan length is ${blockWeeks}, so heavy and light days are used instead`))
    }
    const advanced = pick({ goal: 'powerlifting', experience: 'advanced', blockWeeks: '4' })
    assert.deepEqual([advanced.type, (advanced as any).chosenBy], ['heavy_light', 'app'])
    // Short plans do not stop other types.
    assert.equal(type({ goal: 'aesthetics', experience: 'advanced', blockWeeks: '4' }), 'steady')
  })

  test('the person\'s own choice always wins, even over what the rules would say', () => {
    for (const id of PLAN_TYPE_IDS) {
      const p = pick({ planType: id, goal: 'strength', experience: 'new' })
      assert.deepEqual(p, { type: id, reason: `You chose ${PLAN_TYPES[id].label}.`, chosenBy: 'person' })
    }
    // It works before goal and experience are known.
    assert.equal(type({ planType: 'steady' }), 'steady')
    assert.equal(type({ planType: 'blocks', blockWeeks: '12' }), 'blocks')
    assert.equal(pick({ planType: 'blocks', blockWeeks: '12' }).reason, 'You chose Strength blocks.')
  })

  test('a chosen block plan under 8 weeks is kept, and the reason says so', () => {
    const p = pick({ planType: 'blocks', blockWeeks: '6' })
    assert.deepEqual([p.type, (p as any).chosenBy], ['blocks', 'person'])
    assert.equal(p.reason, 'You chose Strength blocks. Your plan length is 6 weeks and blocks work best with 8 or more.')
    assert.equal(pick({ planType: 'steady', blockWeeks: '4' }).reason, 'You chose Steady.')
  })

  test('describePick gives the words for the person and the guide for an assistant', () => {
    const p: PlanTypePick = pick({ goal: 'strength', experience: 'advanced' })
    assert.deepEqual(describePick(p), {
      type: 'heavy_light',
      label: 'Heavy and light days',
      description: PLAN_TYPES.heavy_light.description,
      guide: PLAN_TYPES.heavy_light.guide,
      reason: p.reason,
      chosenBy: 'app',
    })
    assert.deepEqual(describePick(pick({})), { type: null, label: null, description: null, guide: null, reason: pick({}).reason, chosenBy: null })
  })
})
