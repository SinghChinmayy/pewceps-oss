import assert from 'node:assert/strict'
import { createHash, randomBytes } from 'node:crypto'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { Client, StreamableHTTPClientTransport } from '@modelcontextprotocol/client'
import { openDb } from '../src/db.js'
import { GROUP_IDS, TOOL_GROUPS, toolGroup } from '../src/mcp/groups.js'
import { buildServer } from '../src/mcp/server.js'
import { at, day, FITBIT, harness, heart, hevyWorkout, owWorkout, sample, sleepSession, src } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const REDIRECT = 'https://app.example/callback'
const ALL = ['health', 'workouts', 'body', 'nutrition']
const without = (...off: string[]) => ALL.filter((g) => !off.includes(g))

const form = (body: Record<string, string>, groups: string[] = []) => ({
  method: 'POST',
  headers: { 'content-type': 'application/x-www-form-urlencoded' },
  body: new URLSearchParams([...Object.entries(body), ...groups.map((g): [string, string] => ['group', g])]).toString(),
  redirect: 'manual' as const,
})

async function register(name = 'Test AI') {
  const res = await fetch(`${h.mcpBase}/register`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ client_name: name, redirect_uris: [REDIRECT], token_endpoint_auth_method: 'none' }),
  })
  return ((await res.json()) as any).client_id as string
}

/** Opens the sign-in page for a client. */
async function open(clientId: string) {
  const verifier = randomBytes(32).toString('base64url')
  const q = new URLSearchParams({
    client_id: clientId,
    redirect_uri: REDIRECT,
    response_type: 'code',
    code_challenge: createHash('sha256').update(verifier).digest('base64url'),
    code_challenge_method: 'S256',
    state: 'xyz',
    resource: `${h.mcpBase}/mcp`,
  })
  const res = await fetch(`${h.mcpBase}/authorize?${q}`)
  const html = await res.text()
  return { res, html, verifier, request: /name="request" value="([^"]+)"/.exec(html)![1] }
}

/** The groups ticked on a sign-in page. */
// A browser sends only what is inside the form.
const inForm = (html: string) => /<form method="post" action="\/oauth\/approve">([\s\S]*?)<\/form>/.exec(html)?.[1] ?? ''
const ticked = (html: string) => [...inForm(html).matchAll(/<input type="checkbox" name="group" value="(\w+)"( checked)?>/g)].filter((m) => m[2]).map((m) => m[1])
const boxes = (html: string) => [...inForm(html).matchAll(/<input type="checkbox" name="group" value="(\w+)"/g)].map((m) => m[1])

const newCode = async () => JSON.parse((await h.call('/api/mcp/code', 'POST')).text).code as string
const disabledOf = async (clientId: string) => (await h.db.query('select disabled_groups from oauth_clients where client_id = $1', [clientId])).rows[0].disabled_groups as string[]

async function exchange(clientId: string, location: string, verifier: string) {
  const res = await fetch(`${h.mcpBase}/token`, {
    ...form({ grant_type: 'authorization_code', client_id: clientId, code: new URL(location).searchParams.get('code')!, code_verifier: verifier, redirect_uri: REDIRECT }),
  })
  assert.equal(res.status, 200)
  const body: any = await res.json()
  return { access: body.access_token as string, refresh: body.refresh_token as string }
}

/** A whole sign-in with these groups ticked. */
async function signIn(groups = ALL, name = 'Test AI', clientId?: string) {
  const id = clientId ?? (await register(name))
  const page = await open(id)
  const res = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: page.request, code: await newCode(), action: 'allow' }, groups))
  assert.equal(res.status, 302)
  return { clientId: id, ...(await exchange(id, res.headers.get('location')!, page.verifier)) }
}

async function connect(access: string, era: 'modern' | 'legacy' = 'modern') {
  const client = new Client({ name: 'test', version: '1' }, { versionNegotiation: era === 'modern' ? { mode: { pin: '2026-07-28' } } : { mode: 'legacy' } })
  await client.connect(new StreamableHTTPClientTransport(new URL(`${h.mcpBase}/mcp`), { requestInit: { headers: { authorization: `Bearer ${access}` } } }))
  const call = async (name: string, args: Record<string, unknown> = {}) => {
    const r: any = await client.callTool({ name, arguments: args })
    if (r.isError) throw new Error(r.content[0].text)
    return r.structuredContent
  }
  const tools = async () => (await client.listTools()).tools.map((t) => t.name)
  return { client, call, tools }
}

/** Every call, in one throwaway connection, so a change shows on the next request. */
async function toolsOf(access: string, era: 'modern' | 'legacy' = 'modern') {
  const { client, tools } = await connect(access, era)
  try {
    return await tools()
  } finally {
    await client.close()
  }
}

const HEALTH = ['get_heart_rate']
const WORKOUTS = ['list_workouts', 'get_workout', 'get_workout_preferences', 'suggest_preference_change', 'get_workout_plan', 'save_workout_plan', 'find_exercises', 'get_plan_progress']
const BODY = ['get_measurements', 'log_weight', 'log_measurements', 'delete_logged_entry']
const NUTRITION = ['find_food', 'prepare_food', 'prepare_meal', 'confirm_save', 'get_meals', 'get_day_nutrition', 'confirm_delete', 'undo_meal_delete']

describe('tool groups', () => {
  test('a group left unticked at sign-in is neither listed nor callable, in both protocol eras; the rest works', async () => {
    const { access } = await signIn(without('nutrition', 'body'))
    for (const era of ['modern', 'legacy'] as const) {
      const { client, call, tools } = await connect(access, era)
      const names = await tools()
      for (const t of [...NUTRITION, ...BODY]) assert.ok(!names.includes(t), `${era}: ${t} is listed`)
      for (const t of [...HEALTH, ...WORKOUTS, 'get_overview', 'get_daily_values']) assert.ok(names.includes(t), `${era}: ${t} missing`)
      // Called by name anyway: refused, and nothing happens.
      for (const t of ['log_weight', 'prepare_meal', 'confirm_save']) {
        const r: any = await client.callTool({ name: t, arguments: { weight: 80, draft_id: 'x' } }).catch(() => ({ isError: true }))
        assert.equal(r.isError, true, `${era}: ${t} ran`)
      }
      assert.deepEqual((await call('list_workouts')).workouts, [])
      // The instructions name only what is on, and the meal card is not offered.
      const text = client.getInstructions() ?? ''
      assert.match(text, /steps/)
      assert.match(text, /workouts/)
      assert.doesNotMatch(text, /weight|measurements|Food|Meals|meal/)
      const resources = (await client.listResources()).resources.map((r) => r.uri)
      assert.deepEqual(resources, ['ui://pewceps/chart.html'])
      await client.close()
    }
    assert.equal(Number((await h.db.query('select count(*) from weight')).rows[0].count), 0)
  })

  test('the full set lists every tool, its instructions name every area, and both resources are offered', async () => {
    const { access } = await signIn()
    const { client, tools } = await connect(access)
    const names = await tools()
    assert.equal(names.length, Object.keys(TOOL_GROUPS).length)
    const text = client.getInstructions() ?? ''
    for (const word of ['weight', 'steps', 'sleep', 'workouts', 'heart rate', 'Food', 'Meals']) assert.match(text, new RegExp(word))
    assert.deepEqual((await client.listResources()).resources.map((r) => r.uri).sort(), ['ui://pewceps/chart.html', 'ui://pewceps/meal-card.html'])
    await client.close()
  })

  test('every registered tool has a group, and a tool without one cannot be registered', async () => {
    const { access } = await signIn()
    assert.deepEqual((await toolsOf(access)).sort(), Object.keys(TOOL_GROUPS).sort())
    for (const g of Object.values(TOOL_GROUPS)) assert.ok(g === 'shared' || GROUP_IDS.includes(g))
    assert.throws(() => toolGroup('made_up_tool'), /no group/)
    assert.throws(() => toolGroup('constructor'), /no group/)
    const held = TOOL_GROUPS.get_heart_rate
    delete TOOL_GROUPS.get_heart_rate
    try {
      assert.throws(() => buildServer(h.db, {}, 'http://x/icon.svg'), /get_heart_rate has no group/)
      // Also for an app that has that tool's group off.
      assert.throws(() => buildServer(h.db, {}, 'http://x/icon.svg', new Set(['nutrition'])), /get_heart_rate has no group/)
    } finally {
      TOOL_GROUPS.get_heart_rate = held
    }
  })

  test('switching a group off in Pewceps holds from the same token\'s next request, and on restores it', async () => {
    const { clientId, access } = await signIn()
    const { client, call, tools } = await connect(access)
    assert.ok((await tools()).includes('prepare_meal'))

    const off = await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: ['nutrition', 'health'] })
    assert.equal(off.status, 200)
    const names = await tools()
    assert.ok(!names.includes('prepare_meal') && !names.includes('get_heart_rate') && names.includes('log_weight'))
    await assert.rejects(call('prepare_meal', { type: 'lunch', items: [] }))
    assert.deepEqual((await h.get('/api/mcp')).apps[0].disabledGroups, ['health', 'nutrition'])

    await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: [] })
    const back = await tools()
    assert.deepEqual(back.sort(), Object.keys(TOOL_GROUPS).sort())
    assert.deepEqual((await h.get('/api/mcp')).apps[0].disabledGroups, [])
    await client.close()
  })

  test('turning a group off keeps its data', async () => {
    h.mock.samples.push(sample('weight', at(1), 80, src(FITBIT)))
    await h.connect()
    const { clientId, access } = await signIn()
    const { client, call } = await connect(access)
    await call('log_weight', { weight: 79 })
    const before = (await h.db.query('select count(*) from weight')).rows[0].count
    await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: ['body'] })
    assert.ok(!(await toolsOf(access)).includes('log_weight'))
    assert.equal((await h.db.query('select count(*) from weight')).rows[0].count, before)
    await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: [] })
    assert.equal((await call('get_daily_values', { type: 'weight' })).rows.at(-1).value, 79)
    await client.close()
  })

  test('the setting survives a token refresh', async () => {
    const { clientId, refresh } = await signIn(without('workouts'))
    const res = await fetch(`${h.mcpBase}/token`, form({ grant_type: 'refresh_token', client_id: clientId, refresh_token: refresh }))
    assert.equal(res.status, 200)
    const next = ((await res.json()) as any).access_token as string
    const names = await toolsOf(next)
    assert.ok(!names.includes('list_workouts') && names.includes('get_heart_rate'))
  })

  test('the private API: unknown group 400, unknown app 404, all off 400, bad body 400; apps and labels are listed', async () => {
    const { clientId } = await signIn()
    const put = (id: string, body: unknown) => h.call(`/api/mcp/apps/${id}/groups`, 'PUT', body)
    assert.equal((await put(clientId, { disabled: ['nutrition', 'lunch'] })).status, 400)
    assert.equal((await put(clientId, { disabled: 'nutrition' })).status, 400)
    assert.equal((await put(clientId, {})).status, 400)
    assert.equal((await put(clientId, { disabled: [1] })).status, 400)
    const all = await put(clientId, { disabled: ALL })
    assert.equal(all.status, 400)
    assert.match(JSON.parse(all.text).error, /Disconnect/)
    assert.equal((await put('no-such-app', { disabled: ['health'] })).status, 404)
    assert.deepEqual(await disabledOf(clientId), [], 'nothing was stored by a refused call')

    assert.equal((await put(clientId, { disabled: ['body', 'body'] })).status, 200)
    assert.deepEqual(await disabledOf(clientId), ['body'])
    const status = await h.get('/api/mcp')
    assert.deepEqual(status.apps[0].disabledGroups, ['body'])
    assert.deepEqual(status.groups.map((g: any) => g.id), ALL)
    assert.ok(status.groups.every((g: any) => g.label && g.description))
  })

  test('the group route and the app list are not on the public port', async () => {
    const { clientId } = await signIn()
    const res = await fetch(`${h.mcpBase}/api/mcp/apps/${clientId}/groups`, { method: 'PUT', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ disabled: ['health'] }) })
    assert.equal(res.status, 404)
    assert.equal((await fetch(`${h.mcpBase}/api/mcp`)).status, 404)
    assert.deepEqual(await disabledOf(clientId), [])
  })

  test('two apps are independent', async () => {
    const a = await signIn(ALL, 'App A')
    const b = await signIn(ALL, 'App B')
    await h.call(`/api/mcp/apps/${a.clientId}/groups`, 'PUT', { disabled: ['nutrition'] })
    assert.ok(!(await toolsOf(a.access)).includes('prepare_meal'))
    assert.ok((await toolsOf(b.access)).includes('prepare_meal'))
    await h.call(`/api/mcp/apps/${b.clientId}/groups`, 'PUT', { disabled: ['workouts'] })
    assert.ok((await toolsOf(a.access)).includes('list_workouts'))
    assert.ok(!(await toolsOf(b.access)).includes('list_workouts'))
  })
})

describe('sign-in page', () => {
  test('a new app has every group ticked, and the page works without scripts', async () => {
    const page = await open(await register())
    assert.deepEqual(boxes(page.html), ALL)
    assert.deepEqual(ticked(page.html), ALL)
    assert.doesNotMatch(page.html, /<script/i)
    assert.match(page.res.headers.get('content-security-policy')!, /default-src 'none'/)
    assert.match(page.html, /<form method="post" action="\/oauth\/approve">/)
    assert.match(page.html, /meals/)
  })

  test('signing in again ticks what the app has now', async () => {
    const { clientId } = await signIn(without('health', 'nutrition'))
    assert.deepEqual(ticked((await open(clientId)).html), without('health', 'nutrition'))
    await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: ['body'] })
    assert.deepEqual(ticked((await open(clientId)).html), without('body'))
  })

  test('a wrong code keeps the ticks and stores nothing; the right code stores them once tokens are issued', async () => {
    const clientId = await register()
    const page = await open(clientId)
    const code = await newCode()
    const wrong = code === '000000' ? '111111' : '000000'
    const bad = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: page.request, code: wrong, action: 'allow' }, ['workouts', 'body']))
    assert.equal(bad.status, 400)
    const html = await bad.text()
    assert.match(html, /wrong or expired/)
    assert.deepEqual(ticked(html), ['workouts', 'body'])
    assert.deepEqual(await disabledOf(clientId), [])

    const ok = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: page.request, code, action: 'allow' }, ['workouts', 'body']))
    assert.equal(ok.status, 302)
    assert.deepEqual(await disabledOf(clientId), [], 'applied with the tokens, not with the approval')
    const { access } = await exchange(clientId, ok.headers.get('location')!, page.verifier)
    assert.deepEqual(await disabledOf(clientId), ['health', 'nutrition'])
    const names = await toolsOf(access)
    assert.ok(names.includes('list_workouts') && !names.includes('get_heart_rate'))
  })

  test('no group ticked is refused without spending the code; Cancel needs none', async () => {
    const clientId = await register()
    const page = await open(clientId)
    const code = await newCode()
    const none = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: page.request, code, action: 'allow' }))
    assert.equal(none.status, 400)
    assert.match(await none.text(), /at least one group/)
    const ok = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: page.request, code, action: 'allow' }, ['body']))
    assert.equal(ok.status, 302, 'the same code still works')
    const cancel = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: (await open(clientId)).request, code: '', action: 'deny' }))
    assert.equal(new URL(cancel.headers.get('location')!).searchParams.get('error'), 'access_denied')
  })

  test('unknown values in the form are ignored, and a box that is not sent means off', async () => {
    const { clientId } = await signIn(['health', 'bogus', '__proto__', 'nutrition'])
    assert.deepEqual(await disabledOf(clientId), ['workouts', 'body'])
    const page = await open(clientId)
    const res = await fetch(`${h.mcpBase}/oauth/approve`, form({ request: page.request, code: await newCode(), action: 'allow' }, ['bogus']))
    assert.equal(res.status, 400, 'only unknown values is the same as none')
    assert.deepEqual(await disabledOf(clientId), ['workouts', 'body'], 'a refused form changes nothing')
  })

  test('an app name is still HTML-escaped', async () => {
    const page = await open(await register('<img src=x onerror=alert(1)> & "co"'))
    assert.doesNotMatch(page.html, /<img/)
    assert.match(page.html, /&#60;img src=x onerror=alert\(1\)&#62; &#38; &#34;co&#34;/)
    assert.deepEqual(ticked(page.html), ALL)
  })

  test('an app with a metadata document keeps its setting when the document is read again', async () => {
    const id = 'https://app.example/oauth/client.json'
    h.access.auth.fetchDocument = async () => ({ client_id: id, client_name: 'Example AI', redirect_uris: [REDIRECT] })
    const first = await signIn(without('nutrition'), 'ignored', id)
    assert.deepEqual(await disabledOf(id), ['nutrition'])
    // A fresh read of the document (the cache is per Auth, so a new one stands for an hour later) writes the row again.
    const again = new (h.access.auth.constructor as any)(h.db)
    again.fetchDocument = h.access.auth.fetchDocument
    await again.clientsStore.getClient(id)
    assert.deepEqual(await disabledOf(id), ['nutrition'])
    assert.ok(!(await toolsOf(first.access)).includes('prepare_meal'))
  })
})

describe('existing apps', () => {
  test('a client row from before the column exists keeps everything, and its token still works', async () => {
    const { clientId, access } = await signIn()
    await h.db.query('alter table oauth_clients drop column disabled_groups')
    // Start-up runs the schema again on the live database.
    const url = (h.db as any).options.connectionString as string
    const reopened = await openDb(url)
    try {
      assert.deepEqual((await reopened.query('select disabled_groups from oauth_clients where client_id = $1', [clientId])).rows[0].disabled_groups, [])
      // And a second start changes nothing.
      await reopened.query(`update oauth_clients set disabled_groups = '{body}' where client_id = $1`, [clientId])
    } finally {
      await reopened.end()
    }
    await openDb(url).then((d) => d.end())
    assert.deepEqual(await disabledOf(clientId), ['body'])
    await h.db.query(`update oauth_clients set disabled_groups = '{}' where client_id = $1`, [clientId])
    assert.equal((await toolsOf(access)).length, Object.keys(TOOL_GROUPS).length)
  })
})

describe('shared tools leak nothing from a switched-off group', () => {
  async function seed() {
    h.mock.samples.push(
      sample('weight', at(1), 80, src(FITBIT)),
      sample('steps', at(1), 9000, src(FITBIT)),
      heart(at(1, '08:00:00'), 61, src(FITBIT)),
      heart(at(1, '08:10:00'), 71, src(FITBIT)),
    )
    h.mock.sleep.push(sleepSession(at(2, '23:00:00'), at(1, '06:00:00'), 420, src(FITBIT)))
    h.mock.hevyWorkouts.push(hevyWorkout('w1', at(1, '18:00:00'), 'Push day'))
    h.mock.workouts.push({ ...owWorkout(at(1, '07:00:00'), at(1, '07:30:00'), src(FITBIT)), avg_heart_rate_bpm: 140 })
    h.mock.measurements.push({ date: day(2), waist: 80 })
    await h.connect()
  }

  test('overview and daily values with the data present', async () => {
    await seed()
    // Sanity: everything is there when everything is on.
    const full = await connect((await signIn(ALL, 'Full')).access)
    const all = JSON.stringify(await full.call('get_overview'))
    for (const w of ['weight', 'steps', 'sleep', 'workouts', 'heart_rate', 'measurements', 'Push day']) assert.match(all, new RegExp(w), `${w} should be there with all groups on`)
    await full.client.close()

    const cases: { on: string[]; types: string[]; expect: RegExp; absent: RegExp }[] = [
      { on: ['workouts', 'nutrition'], types: ['workouts'], expect: /Push day/, absent: /weight|steps|sleep|heart_rate|measurements|waist|Fitbit|FITBIT|9000|deep|rem_h/ },
      { on: ['health'], types: ['steps', 'sleep'], expect: /steps/, absent: /weight|workouts|measurements|waist|Push|Hevy|Pewceps MCP|kg|minutes \(latest/ },
      { on: ['body'], types: ['weight', 'measurements'], expect: /weight/, absent: /steps|sleep|heart_rate|workouts|Push|9000|bpm|hours asleep/ },
    ]
    for (const c of cases) {
      const { access } = await signIn(c.on, `On ${c.on.join('+')}`)
      const { client, call, tools } = await connect(access)
      const overview = JSON.stringify(await call('get_overview'))
      assert.match(overview, c.expect, c.on.join('+'))
      assert.doesNotMatch(overview, c.absent, `overview with ${c.on.join('+')}: ${overview}`)

      const spec = (await client.listTools()).tools.find((t) => t.name === 'get_daily_values')!
      assert.deepEqual((spec.inputSchema as any).properties.type.enum, c.types)
      assert.doesNotMatch(spec.description ?? '', c.on.includes('workouts') ? /weight|steps|sleep|measurement/ : c.on.includes('health') ? /weight|workouts|measurement/ : /steps|sleep|workouts/)
      for (const type of ['weight', 'steps', 'sleep', 'workouts', 'measurements']) {
        const args = { type, ...(type === 'measurements' ? { metric: 'waist' } : {}), all_sources: true, from: day(30) }
        if (c.types.includes(type)) {
          const rows = JSON.stringify(await call('get_daily_values', args))
          assert.doesNotMatch(rows, /heart_rate|Push day/, `${type} rows`)
        } else {
          await assert.rejects(call('get_daily_values', args), /is switched off for this app in Pewceps settings/, `${type} with ${c.on.join('+')}`)
        }
      }
      assert.ok((await tools()).includes('get_overview'))
      await client.close()
    }
  })

  test('get_daily_values is not offered when none of its types is allowed', async () => {
    const { access } = await signIn(['nutrition'])
    const names = await toolsOf(access)
    assert.ok(!names.includes('get_daily_values') && names.includes('get_overview') && names.includes('prepare_meal'))
    for (const t of [...HEALTH, ...WORKOUTS, ...BODY]) assert.ok(!names.includes(t))
    const { client, call } = await connect(access)
    assert.deepEqual((await call('get_overview')).latest, [])
    assert.deepEqual((await client.listResources()).resources.map((r) => r.uri), ['ui://pewceps/meal-card.html'])
    assert.doesNotMatch(client.getInstructions() ?? '', /weight|steps|workouts|Hevy|heart/)
    await client.close()
  })

  test('a workout\'s heart rate is left out when Health is off', async () => {
    await seed()
    const withHealth = await connect((await signIn(['health', 'workouts'], 'A')).access)
    const kept = (await withHealth.call('list_workouts')).workouts.map((w: any) => w.avg_hr_bpm)
    assert.ok(kept.includes(140), JSON.stringify(kept))
    await withHealth.client.close()
    const without = await connect((await signIn(['workouts'], 'B')).access)
    const left = (await without.call('list_workouts')).workouts
    assert.ok(left.length > 0 && left.every((w: any) => w.avg_hr_bpm === null), JSON.stringify(left))
    assert.doesNotMatch(JSON.stringify(left), /140/)
    await without.client.close()
  })
})

describe('drafts', () => {
  test('a meal prepared before nutrition was switched off cannot be confirmed, and can again once it is back', async () => {
    const { clientId, access } = await signIn()
    const { client, call } = await connect(access)
    const meal = { type: 'lunch', date: day(1), time: '13:00', items: [{ name: 'Chutney', quantity: 30, unit: 'g', estimate: { basis: { quantity: 100, unit: 'g' }, stated: [{ nutrient: 'energy_kcal', value: 150, unit: 'kcal' }] } }] }
    const draft = (await call('prepare_meal', meal)).draft_id as string
    assert.ok(draft)

    await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: ['nutrition'] })
    await assert.rejects(call('confirm_save', { draft_id: draft }))
    assert.ok(!(await toolsOf(access)).includes('confirm_save'))
    assert.equal(Number((await h.db.query('select count(*) from meals')).rows[0].count), 0)

    await h.call(`/api/mcp/apps/${clientId}/groups`, 'PUT', { disabled: [] })
    assert.equal((await call('confirm_save', { draft_id: draft })).already_saved, false)
    assert.equal(Number((await h.db.query('select count(*) from meals')).rows[0].count), 1)
    await client.close()
  })
})
