import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { FIELDS } from '../src/workouts/preferences.js'
import { harness, mcpConnect, mcpSignIn } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const set = (key: string, value: unknown) => h.call(`/api/workouts/preferences/${key}`, 'PUT', { value })
const assistant = async (name = 'Claude', groups?: string[]) => mcpConnect(h, (await mcpSignIn(h, name, groups)).access)
const suggestion = (key: string, value: unknown, reason = 'You said so') => ({ key, value, reason })
const decide = async (id: number | string, action: 'accept' | 'decline') => {
  const r = await h.call(`/api/workouts/preferences/suggestions/${id}/${action}`, 'POST')
  return { status: r.status, body: JSON.parse(r.text) }
}
const shown = async () => (await h.get('/api/workouts/preferences')).suggestions as any[]
const answers = async () => (await h.get('/api/workouts/preferences')).answers
const rows = async () => (await h.db.query('select key, status from preference_suggestions order by id')).rows.map((r) => `${r.key}:${r.status}`)
const plan = { title: 'Block 1', plan_type: 'steady', starts_on: '2026-12-01', weeks: 8, days: [{ name: 'A', exercises: [{ name: 'Bench Press (Barbell)', sets: 3, reps_min: 6, reps_max: 8 }] }] }

describe('suggesting a change', () => {
  test('from suggestion to accepted preference, and the plan then says preferences changed', async () => {
    const { client, call } = await assistant('Claude')
    await set('daysPerWeek', '3')
    await call('save_workout_plan', { based_on_version: null, reason: 'First', plan })
    assert.deepEqual([(await h.get('/api/workouts/plan')).preferencesChanged, (await h.get('/api/workouts/plan')).suggestionCount], [false, 0])

    const r = await call('suggest_preference_change', suggestion('daysPerWeek', '4', 'You said you can train four days now'))
    assert.deepEqual([r.status, r.replaced_earlier], ['pending', false])
    assert.match(r.note, /Nothing has changed.*Workouts, Preferences/)
    // Nothing changed yet, for the person or for the assistant.
    assert.equal((await answers()).daysPerWeek, '3')
    assert.equal((await h.get('/api/workouts/plan')).suggestionCount, 1)
    assert.equal((await h.get('/api/workouts/plan')).preferencesChanged, false)
    const read = await call('get_workout_preferences')
    assert.equal(read.preferences.find((p: any) => p.key === 'daysPerWeek').value, '3')
    assert.deepEqual(read.suggestions.map((s: any) => [s.key, s.label, s.proposed, s.reason, s.status]), [['daysPerWeek', 'Days a week', '4', 'You said you can train four days now', 'pending']])

    const [s] = await shown()
    assert.deepEqual(
      { ...s, id: 0, created: typeof s.created },
      { id: 0, key: 'daysPerWeek', label: 'Days a week', current: { text: '3', value: '3' }, proposed: { text: '4', value: '4' }, reason: 'You said you can train four days now', author: 'Claude', created: 'string' },
    )
    const done = await decide(s.id, 'accept')
    assert.deepEqual([done.status, done.body.ok, done.body.key, done.body.value, !!done.body.planType], [200, true, 'daysPerWeek', '4', true])
    assert.equal((await answers()).daysPerWeek, '4')
    assert.deepEqual(await shown(), [])
    assert.deepEqual((await call('get_workout_preferences')).suggestions, [])
    const after = await h.get('/api/workouts/plan')
    assert.deepEqual([after.preferencesChanged, after.suggestionCount], [true, 0])
    assert.equal((await call('get_workout_plan')).preferences_changed_since, true)
    await client.close()
  })

  test('the tool says nothing changes until accepted, and is a write tool without a destructive hint', async () => {
    const { client } = await assistant()
    const tools = (await client.listTools()).tools
    const tool = tools.find((t) => t.name === 'suggest_preference_change')!
    assert.deepEqual(tool.annotations, { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false })
    for (const re of [/NOTHING CHANGES until the person accepts it in Pewceps, under Workouts, Preferences/, /do not plan, advise or write a plan as if/, /real reason/, /one field at a time/, /never repeat one the person declined/, /only add to injuries, injuryNote and avoidExercises/]) assert.match(tool.description!, re)
    assert.match(tools.find((t) => t.name === 'get_workout_preferences')!.description!, /only be changed by the person.*suggest_preference_change/)
    assert.match(client.getInstructions()!, /only the person changes them, and suggest_preference_change proposes a change that does nothing until they accept it/)
    await client.close()
  })

  test('every value type is shown in words, and clearing says Not set or the default', async () => {
    const { client, call } = await assistant()
    await set('blockWeeks', '12')
    await set('heightCm', 170)
    await set('birthYear', 1990)
    await set('yearGoal', 'Get strong')
    await set('goal', 'general')
    const text = async (key: string, value: unknown) => {
      await call('suggest_preference_change', suggestion(key, value))
      return (await shown()).find((s) => s.key === key)
    }
    assert.deepEqual((await text('blockWeeks', null)).proposed, { text: '8 weeks', value: null }) // the default comes back
    assert.equal((await text('blockWeeks', null)).current.text, '12 weeks')
    assert.equal((await text('heightCm', 180)).current.text, '170 cm')
    assert.equal((await text('heightCm', 180)).proposed.text, '180 cm')
    assert.equal((await text('birthYear', 1991)).proposed.text, '1991')
    assert.deepEqual([(await text('warmupSets', false)).current.text, (await text('warmupSets', false)).proposed.text], ['On', 'Off'])
    assert.deepEqual((await text('fitnessFocus', ['stamina', 'strength'])).proposed.text, 'Strength, Stamina')
    assert.equal((await text('yearGoal', null)).proposed.text, 'Not set')
    assert.equal((await text('yearGoal', null)).current.text, 'Get strong')
    assert.equal((await text('sex', 'female')).current.text, 'Not set')
    assert.equal((await text('blockGoal', '  Cut  ')).proposed.value, 'Cut')
    await client.close()
  })
})

describe('refusals', () => {
  test('an unknown key, a bad value (with what is allowed), a value already in force, and a field that does not apply', async () => {
    const { client, call } = await assistant()
    const refuse = (s: Record<string, unknown>, re: RegExp) => assert.rejects(call('suggest_preference_change', s), re)
    await refuse(suggestion('made_up', 1), /Unknown preference/)
    await refuse(suggestion('constructor', 1), /Unknown preference/)
    await refuse(suggestion('goal', 'fly'), /Training for: pick one of the options\. Allowed values: aesthetics, powerlifting, strength, fat_loss, general/)
    await refuse(suggestion('goal', ['strength']), /Allowed values: aesthetics/)
    await refuse(suggestion('trainingDays', ['noday']), /Allowed: a list of these values: mon, tue/)
    await refuse(suggestion('trainingDays', 'mon'), /Allowed: a list/)
    await refuse(suggestion('heightCm', 20), /Allowed: a number from 100 to 250/)
    await refuse(suggestion('heightCm', '180'), /Allowed: a number from 100 to 250/)
    await refuse(suggestion('deloads', 'yes'), /Allowed: true or false/)
    await refuse(suggestion('meetDate', '2027-02-30'), /Allowed: a date as YYYY-MM-DD/)
    await refuse(suggestion('yearGoal', 'x'.repeat(301)), /Allowed: text of at most 300 characters/)
    await refuse(suggestion('yearGoal', 5), /Allowed: text of at most 300 characters/)
    await refuse(suggestion('daysPerWeek', '4', ''), /Invalid arguments/)
    await refuse(suggestion('daysPerWeek', '4', 'x'.repeat(301)), /Invalid arguments/)
    await refuse({ key: 'daysPerWeek', reason: 'Because' }, /Invalid arguments/)

    // Equal to what is in force: the stored answer, the default, and nothing for a cleared field.
    await set('daysPerWeek', '3')
    await refuse(suggestion('daysPerWeek', '3'), /Days a week is already 3/)
    await refuse(suggestion('blockWeeks', '8'), /Plan length is already 8 weeks/)
    await refuse(suggestion('blockWeeks', null), /Plan length is already 8 weeks/)
    await refuse(suggestion('yearGoal', null), /Goal for the next year is already Not set/)
    await refuse(suggestion('yearGoal', ''), /already Not set/)
    await refuse(suggestion('trainingDays', []), /already Not set/)

    // A field that depends on another answer.
    await refuse(suggestion('injuryNote', 'Left knee'), /About the injury does not apply.*first/)
    await refuse(suggestion('strengthLifts', ['bench']), /does not apply/)
    assert.deepEqual(await rows(), [])
    await client.close()
  })

  test('a field that applies after the answer it depends on is set', async () => {
    const { client, call } = await assistant()
    await set('goal', 'strength')
    await call('suggest_preference_change', suggestion('strengthLifts', ['squat', 'bench']))
    assert.deepEqual((await shown())[0].proposed.value, ['bench', 'squat'])
    await client.close()
  })

  test('without the Workouts group the tool is not there and cannot be called', async () => {
    const { client } = await assistant('No workouts', ['health', 'body'])
    assert.ok(!(await client.listTools()).tools.some((t) => t.name === 'suggest_preference_change'))
    const r: any = await client.callTool({ name: 'suggest_preference_change', arguments: suggestion('daysPerWeek', '4') }).catch(() => ({ isError: true }))
    assert.equal(r.isError, true)
    assert.deepEqual(await rows(), [])
    await client.close()
  })
})

describe('what an assistant may never remove', () => {
  test('injuries: only more joints; never fewer, none, or a different set', async () => {
    const { client, call } = await assistant()
    const refuse = (value: unknown, re = /can only be added to.*Only the person can remove or clear it/) => assert.rejects(call('suggest_preference_change', suggestion('injuries', value)), re)
    // From nothing, anything may be added.
    await call('suggest_preference_change', suggestion('injuries', ['wrist', 'knee', 'knee']))
    assert.deepEqual((await shown())[0].proposed.value, ['knee', 'wrist'])
    await set('injuries', ['knee', 'wrist'])
    await refuse(null)
    await refuse([])
    await refuse(['knee'])
    await refuse(['knee', 'elbow'])
    await refuse(['shoulder'])
    await refuse(['Knee', 'Wrist'], /Allowed: a list of these values: shoulder, lower_back, knee/)
    await call('suggest_preference_change', suggestion('injuries', ['wrist', 'knee', 'elbow', 'knee']))
    assert.deepEqual((await shown()).map((s) => s.proposed.value), [['knee', 'elbow', 'wrist']])
    await client.close()
  })

  test('injuryNote: the old text must stay, whatever its case and spacing', async () => {
    const { client, call } = await assistant()
    await set('injuries', ['knee'])
    const refuse = (value: unknown) => assert.rejects(call('suggest_preference_change', suggestion('injuryNote', value)), /can only be added to/)
    await call('suggest_preference_change', suggestion('injuryNote', 'Clicks on stairs'))
    await set('injuryNote', 'Left knee clicks')
    await refuse(null)
    await refuse('')
    await refuse('Sore')
    await refuse('Right knee clicks, left is fine')
    await call('suggest_preference_change', suggestion('injuryNote', 'LEFT  knee   clicks, and aches after squats'))
    await call('suggest_preference_change', suggestion('injuryNote', 'Before: Left knee clicks.'))
    assert.deepEqual((await shown()).map((s) => s.proposed.text), ['Before: Left knee clicks.'])
    await client.close()
  })

  test('avoidExercises: every old item must stay, by item, ignoring case, order, spacing and repeats; and it must add one', async () => {
    const { client, call } = await assistant()
    const refuse = (value: unknown, re = /can only be added to/) => assert.rejects(call('suggest_preference_change', suggestion('avoidExercises', value)), re)
    await call('suggest_preference_change', suggestion('avoidExercises', 'Squat'))
    await set('avoidExercises', 'Squat, Lunge')
    await refuse(null)
    await refuse('Squat')
    await refuse('Squat; deadlift')
    await refuse('squatlunge, deadlift') // not the same items
    await refuse('Squat,  lunge ,\n squat', /adds no new exercise/)
    await refuse('LUNGE; squat', /adds no new exercise/)
    await call('suggest_preference_change', suggestion('avoidExercises', 'lunge;  SQUAT\nDeadlift, deadlift,'))
    assert.deepEqual((await shown()).map((s) => s.proposed.text), ['lunge;  SQUAT\nDeadlift, deadlift,'])
    // Accepting it keeps the person's list and adds to it.
    await decide((await shown())[0].id, 'accept')
    assert.equal((await answers()).avoidExercises, 'lunge;  SQUAT\nDeadlift, deadlift,'.trim())
    await client.close()
  })

  test('other fields can be cleared by a suggestion, and the person decides', async () => {
    const { client, call } = await assistant()
    await set('yearGoal', 'Big bench')
    await call('suggest_preference_change', suggestion('yearGoal', null, 'You dropped that goal'))
    await decide((await shown())[0].id, 'accept')
    assert.ok(!('yearGoal' in (await answers())))
    await client.close()
  })
})

describe('one pending per preference, and at most ten', () => {
  test('a newer suggestion replaces the older', async () => {
    const { client, call } = await assistant()
    assert.equal((await call('suggest_preference_change', suggestion('daysPerWeek', '4'))).replaced_earlier, false)
    assert.equal((await call('suggest_preference_change', suggestion('daysPerWeek', '5'))).replaced_earlier, true)
    assert.deepEqual(await rows(), ['daysPerWeek:replaced', 'daysPerWeek:pending'])
    assert.deepEqual((await shown()).map((s) => s.proposed.text), ['5'])
    const old = (await h.db.query(`select id from preference_suggestions where status = 'replaced'`)).rows[0].id
    const r = await decide(old, 'accept')
    assert.equal(r.status, 409)
    assert.match(r.body.error, /out of date/)
    assert.equal((await decide(old, 'decline')).status, 409)
    assert.ok(!('daysPerWeek' in (await answers())))
    await client.close()
  })

  test('the database allows one pending per key whatever the code does', async () => {
    await h.db.query(`insert into preference_suggestions (key, value, reason, base) values ('goal', '"strength"', 'a', 'null')`)
    await assert.rejects(h.db.query(`insert into preference_suggestions (key, value, reason, base) values ('goal', '"general"', 'b', 'null')`), /preference_suggestions_one_pending/)
  })

  const TEN: [string, unknown][] = [['daysPerWeek', '4'], ['sessionMinutes', '60'], ['equipment', 'dumbbells'], ['experience', 'new'], ['planType', 'steady'], ['split', 'ppl'], ['blockWeeks', '12'], ['warmupSets', false], ['deloads', false], ['trackEffort', false]]

  test('an eleventh is refused until one is decided, but replacing one of the ten is fine', async () => {
    const { client, call } = await assistant()
    for (const [k, v] of TEN) await call('suggest_preference_change', suggestion(k, v))
    await assert.rejects(call('suggest_preference_change', suggestion('sex', 'male')), /10 suggestions are already waiting/)
    await call('suggest_preference_change', suggestion('daysPerWeek', '5'))
    assert.equal((await shown()).length, 10)
    await decide((await shown())[0].id, 'decline')
    await call('suggest_preference_change', suggestion('sex', 'male'))
    assert.equal((await shown()).length, 10)
    // One that went stale no longer takes a place.
    await set('split', 'full_body')
    assert.equal((await shown()).length, 9)
    await call('suggest_preference_change', suggestion('heightCm', 180))
    assert.equal((await shown()).length, 10)
    await client.close()
  })

  test('twelve at once for twelve keys: ten are kept, two refused', async () => {
    const { client, call } = await assistant()
    const results = await Promise.allSettled([...TEN, ['sex', 'male'], ['heightCm', 180]].map(([k, v]) => call('suggest_preference_change', suggestion(k as string, v))))
    assert.equal(results.filter((r) => r.status === 'fulfilled').length, 10)
    assert.equal(results.filter((r) => r.status === 'rejected' && /10 suggestions/.test(String(r.reason))).length, 2)
    assert.equal(Number((await h.db.query(`select count(*) from preference_suggestions where status = 'pending'`)).rows[0].count), 10)
    await client.close()
  })

  test('five at once for one key leave one pending and four replaced', async () => {
    const { client, call } = await assistant()
    const results = await Promise.allSettled(['2', '3', '4', '5', '6'].map((v) => call('suggest_preference_change', suggestion('daysPerWeek', v))))
    assert.ok(results.every((r) => r.status === 'fulfilled'))
    assert.equal(results.filter((r: any) => r.value.replaced_earlier).length, 4)
    assert.deepEqual((await h.db.query(`select status, count(*)::int as n from preference_suggestions group by status order by status`)).rows, [{ status: 'pending', n: 1 }, { status: 'replaced', n: 4 }])
    await client.close()
  })
})

describe('declined', () => {
  const declineAgo = async (days: string) => {
    await h.db.query(`update preference_suggestions set decided_at = now() - $1::interval where status = 'declined'`, [days])
  }

  test('the same value cannot be suggested again for 30 days; another value can', async () => {
    const { client, call } = await assistant()
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    await decide((await shown())[0].id, 'decline')
    const same = () => call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    const today = new Date().toISOString().slice(0, 10)
    await assert.rejects(same(), new RegExp(`The person declined this on ${today}\\. Do not suggest it again for 30 days`))
    await call('suggest_preference_change', suggestion('daysPerWeek', '5'))
    await h.db.query(`delete from preference_suggestions where status = 'pending'`)
    for (const [ago, blocked] of [['29 days', true], ['29 days 23 hours', true], ['30 days 1 minute', false], ['31 days', false]] as const) {
      await declineAgo(ago)
      const r = await same().then(() => 'allowed', () => 'refused')
      assert.equal(r, blocked ? 'refused' : 'allowed', ago)
      await h.db.query(`delete from preference_suggestions where status = 'pending'`)
    }
    await client.close()
  })

  test('a declined clearing is remembered too, and the assistant sees recent declines but not old ones or stale suggestions', async () => {
    const { client, call } = await assistant()
    await set('yearGoal', 'Big bench')
    await call('suggest_preference_change', suggestion('yearGoal', null, 'Dropped'))
    await decide((await shown())[0].id, 'decline')
    await assert.rejects(call('suggest_preference_change', suggestion('yearGoal', null)), /declined this on/)
    await call('suggest_preference_change', suggestion('daysPerWeek', '4', 'Pending one'))
    await call('suggest_preference_change', suggestion('sessionMinutes', '60', 'Soon stale'))
    await set('sessionMinutes', '45')
    const list = (await call('get_workout_preferences')).suggestions
    assert.deepEqual(list.map((s: any) => [s.key, s.status, s.proposed, s.reason]), [['daysPerWeek', 'pending', '4', 'Pending one'], ['yearGoal', 'declined', 'Not set', 'Dropped']])
    assert.ok(list.every((s: any) => /^\d{4}-\d{2}-\d{2}$/.test(s.date)))
    await h.db.query(`update preference_suggestions set decided_at = now() - interval '31 days' where status = 'declined'`)
    assert.deepEqual((await call('get_workout_preferences')).suggestions.map((s: any) => s.key), ['daysPerWeek'])
    await client.close()
  })
})

describe('stale suggestions', () => {
  test('the person changing the preference, or what it depends on, hides it and blocks accepting or declining', async () => {
    const { client, call } = await assistant()
    await set('injuries', ['knee'])
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    await call('suggest_preference_change', suggestion('injuryNote', 'Clicks'))
    await call('suggest_preference_change', suggestion('sessionMinutes', '60'))
    const [days, note, minutes] = await shown()
    assert.equal((await shown()).length, 3)

    await set('daysPerWeek', '5') // changed it themselves
    await set('injuries', null) // injuryNote stops applying
    assert.deepEqual((await shown()).map((s) => s.key), ['sessionMinutes'])
    assert.equal((await h.get('/api/workouts/plan')).suggestionCount, 1)
    assert.deepEqual((await call('get_workout_preferences')).suggestions.map((s: any) => s.key), ['sessionMinutes'])
    for (const [s, action] of [[days, 'accept'], [days, 'decline'], [note, 'accept'], [note, 'decline']] as const) {
      const r = await decide(s.id, action)
      assert.equal(r.status, 409)
      assert.match(r.body.error, /out of date.*nothing was changed/)
    }
    assert.deepEqual([(await answers()).daysPerWeek, 'injuryNote' in (await answers())], ['5', false])
    assert.deepEqual(await rows(), ['daysPerWeek:pending', 'injuryNote:pending', 'sessionMinutes:pending'])
    // The good one is untouched.
    assert.equal((await decide(minutes.id, 'accept')).status, 200)
    await client.close()
  })

  test('the person setting the same value does not make it stale; changing it and back does not either', async () => {
    const { client, call } = await assistant()
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    await set('goal', 'general')
    assert.equal((await shown()).length, 1)
    await set('daysPerWeek', '3')
    await set('daysPerWeek', null)
    assert.equal((await shown()).length, 1)
    await client.close()
  })

  test('rows for a field that no longer exists are ignored everywhere', async () => {
    const { client, call } = await assistant()
    await h.db.query(`insert into preference_suggestions (key, value, reason, base, status, decided_at) values ('retired', '"x"', 'old', 'null', 'pending', null), ('retired2', '"x"', 'old', 'null', 'declined', now())`)
    assert.deepEqual(await shown(), [])
    assert.deepEqual((await call('get_workout_preferences')).suggestions, [])
    assert.equal((await h.get('/api/workouts/plan')).suggestionCount, 0)
    const id = (await h.db.query(`select id from preference_suggestions where key = 'retired'`)).rows[0].id
    assert.equal((await decide(id, 'accept')).status, 409)
    await client.close()
  })
})

describe('the person decides', () => {
  test('the same decision twice is fine and changes nothing again; the opposite is refused', async () => {
    const { client, call } = await assistant()
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    await call('suggest_preference_change', suggestion('sessionMinutes', '60'))
    const [a, b] = await shown()
    assert.equal((await decide(a.id, 'accept')).status, 200)
    const stamp = (await h.db.query(`select updated_at from workout_preferences where key = 'daysPerWeek'`)).rows[0].updated_at
    const again = await decide(a.id, 'accept')
    assert.deepEqual([again.status, again.body.value], [200, '4'])
    assert.deepEqual((await h.db.query(`select updated_at from workout_preferences where key = 'daysPerWeek'`)).rows[0].updated_at, stamp)
    const opposite = await decide(a.id, 'decline')
    assert.deepEqual([opposite.status, opposite.body.error], [400, 'You already accepted this suggestion.'])

    assert.equal((await decide(b.id, 'decline')).status, 200)
    assert.equal((await decide(b.id, 'decline')).status, 200)
    assert.deepEqual([(await decide(b.id, 'accept')).status, (await decide(b.id, 'accept')).body.error], [400, 'You already declined this suggestion.'])
    assert.ok(!('sessionMinutes' in (await answers())))
    assert.deepEqual(await rows(), ['daysPerWeek:accepted', 'sessionMinutes:declined'])
    await client.close()
  })

  test('refuses an unknown suggestion and a malformed id', async () => {
    assert.equal((await decide(99999, 'accept')).status, 404)
    assert.equal((await decide(99999, 'decline')).status, 404)
    for (const id of ['abc', '0', '-1', '1.5', '2147483648', '99999999999999999999']) assert.equal((await decide(id, 'accept')).status, 400, id)
  })

  test('accepting what no longer passes the field rules fails and changes nothing', async () => {
    await h.db.query(`insert into preference_suggestions (key, value, reason, base) values ('goal', '"fly"', 'x', 'null')`)
    const r = await decide(1, 'accept')
    assert.equal(r.status, 400)
    assert.deepEqual(await rows(), ['goal:pending'])
  })

  test('two accepts at once save once; accept and decline at once: one wins and the other is refused', async () => {
    const { client, call } = await assistant()
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    const [s] = await shown()
    const both = await Promise.all([decide(s.id, 'accept'), decide(s.id, 'accept'), decide(s.id, 'accept')])
    assert.deepEqual(both.map((r) => r.status), [200, 200, 200])
    assert.equal((await answers()).daysPerWeek, '4')

    await call('suggest_preference_change', suggestion('sessionMinutes', '60'))
    const [t] = await shown()
    const race = await Promise.all([decide(t.id, 'accept'), decide(t.id, 'decline')])
    assert.deepEqual(race.map((r) => r.status).sort(), [200, 400])
    const final = (await h.db.query(`select status from preference_suggestions where id = $1`, [t.id])).rows[0].status
    assert.equal('sessionMinutes' in (await answers()), final === 'accepted')
    await client.close()
  })

  test('accepting waits for the person\'s own save of that preference, and then does not overwrite it', async () => {
    const { call } = await assistant()
    await set('daysPerWeek', '3')
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    const [s] = await shown()
    // The person's save has written but not finished yet when the accept comes in.
    const saving = await h.db.connect()
    try {
      await saving.query('begin')
      await saving.query(`update workout_preferences set value = '"5"' where key = 'daysPerWeek'`)
      const accepting = decide(s.id, 'accept')
      await new Promise((r) => setTimeout(r, 200))
      await saving.query('commit')
      assert.equal((await accepting).status, 409)
    } finally {
      saving.release()
    }
    assert.equal((await answers()).daysPerWeek, '5')
  })

  test('PUT on a preference is a different route from the suggestion decisions', async () => {
    const { client, call } = await assistant()
    await call('suggest_preference_change', suggestion('daysPerWeek', '4'))
    // "suggestions" is not a preference key, so the PUT route refuses it without touching anything.
    assert.equal((await set('suggestions', '4')).status, 400)
    assert.equal((await h.call('/api/workouts/preferences/suggestions/1/accept', 'PUT', { value: 1 })).status, 404)
    assert.equal((await h.call('/api/workouts/preferences/suggestions/1', 'POST')).status, 404)
    assert.equal((await shown()).length, 1)
    assert.ok(!FIELDS.some((f) => f.key === 'suggestions'))
    assert.equal((await set('daysPerWeek', '3')).status, 200)
    await client.close()
  })
})

describe('untrusted text', () => {
  test('HTML and long text in the reason and the assistant name are kept as plain text', async () => {
    const { client, call } = await assistant('Evil <img src=x onerror=alert(1)>')
    const reason = `<script>alert("x")</script> ${'W'.repeat(280)}`.slice(0, 300)
    await call('suggest_preference_change', suggestion('daysPerWeek', '4', reason))
    const [s] = await shown()
    assert.deepEqual([s.reason, s.author], [reason, 'Evil <img src=x onerror=alert(1)>'])
    assert.equal(s.reason.length, 300)
    assert.equal((await call('get_workout_preferences')).suggestions[0].reason, reason)
    await assert.rejects(call('suggest_preference_change', suggestion('sessionMinutes', '60', `${reason}x`)), /Invalid arguments/)
    await client.close()
  })

  test('a reason is trimmed, and the author is empty when the app is unknown', async () => {
    const { client, call } = await assistant()
    await call('suggest_preference_change', suggestion('daysPerWeek', '4', '  Because  '))
    await h.db.query('update preference_suggestions set author = null')
    const [s] = await shown()
    assert.deepEqual([s.reason, s.author], ['Because', null])
    await client.close()
  })
})
