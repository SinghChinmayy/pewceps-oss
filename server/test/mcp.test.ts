import assert from 'node:assert/strict'
import { createHash, randomBytes } from 'node:crypto'
import { chmod, mkdtemp, readFile, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { Client, StreamableHTTPClientTransport } from '@modelcontextprotocol/client'
import { McpAccess } from '../src/access.js'
import { Auth } from '../src/oauth.js'
import { newestFirst } from '../src/mcp/shared.js'
import { at, day, FITBIT, harness, heart, hevyWorkout, sample, src } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
})
afterEach(async () => {
  await h.close()
})

const REDIRECT = 'https://app.example/callback'

/** The sign-in form ticks every group unless told otherwise. */
const ALL_GROUPS = ['health', 'workouts', 'body', 'nutrition']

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
  assert.equal(res.status, 201)
  return ((await res.json()) as any).client_id as string
}

/** Opens the sign-in page; returns the form's request id and the PKCE verifier. */
async function startSignIn(clientId: string, resource = `${h.mcpBase}/mcp`) {
  const verifier = randomBytes(32).toString('base64url')
  const challenge = createHash('sha256').update(verifier).digest('base64url')
  const q = new URLSearchParams({
    client_id: clientId,
    redirect_uri: REDIRECT,
    response_type: 'code',
    code_challenge: challenge,
    code_challenge_method: 'S256',
    state: 'xyz',
    resource,
  })
  const res = await fetch(`${h.mcpBase}/authorize?${q}`)
  assert.equal(res.status, 200)
  const html = await res.text()
  assert.match(html, /Connect Test AI to Pewceps/)
  const request = /name="request" value="([^"]+)"/.exec(html)![1]
  return { request, verifier }
}

const newCode = async () => JSON.parse((await h.call('/api/mcp/code', 'POST')).text).code as string
const approve = (request: string, code: string, action = 'allow', groups = ALL_GROUPS) => fetch(`${h.mcpBase}/oauth/approve`, form({ request, code, action }, groups))

async function token(body: Record<string, string>) {
  const res = await fetch(`${h.mcpBase}/token`, { ...form(body) })
  return { status: res.status, body: (await res.json()) as any }
}

/** The whole sign-in, as Claude or ChatGPT does it. */
async function signIn(resource?: string) {
  const clientId = await register()
  const { request, verifier } = await startSignIn(clientId, resource)
  const res = await approve(request, await newCode())
  assert.equal(res.status, 302)
  const back = new URL(res.headers.get('location')!)
  assert.equal(back.origin + back.pathname, REDIRECT)
  assert.equal(back.searchParams.get('state'), 'xyz')
  assert.equal(back.searchParams.get('iss'), `${h.mcpBase}/`)
  const t = await token({ grant_type: 'authorization_code', client_id: clientId, code: back.searchParams.get('code')!, code_verifier: verifier, redirect_uri: REDIRECT })
  assert.equal(t.status, 200, JSON.stringify(t.body))
  return { clientId, access: t.body.access_token as string, refresh: t.body.refresh_token as string }
}

/**
 * modern: the 2026-07-28 protocol (server/discover, no handshake); legacy: a 2025-era client with initialize.
 * answer: the app can ask the person questions (elicitation), and this is what the person answers.
 */
async function connectMcp(access: string, era: 'modern' | 'legacy' = 'modern', answer?: (message: string) => boolean | 'cancel') {
  const asked: string[] = []
  const client = new Client(
    { name: 'test', version: '1' },
    {
      versionNegotiation: era === 'modern' ? { mode: { pin: '2026-07-28' } } : { mode: 'legacy' },
      ...(answer ? { capabilities: { elicitation: { form: {} } } } : {}),
    },
  )
  if (answer) {
    client.setRequestHandler('elicitation/create', async (req: any) => {
      asked.push(req.params.message)
      const a = answer(req.params.message)
      return a === 'cancel' ? { action: 'cancel' as const } : { action: 'accept' as const, content: { confirm: a } }
    })
  }
  await client.connect(new StreamableHTTPClientTransport(new URL(`${h.mcpBase}/mcp`), { requestInit: { headers: { authorization: `Bearer ${access}` } } }))
  const call = async (name: string, args: Record<string, unknown> = {}) => {
    const r: any = await client.callTool({ name, arguments: args })
    if (r.isError) throw new Error(r.content[0].text)
    // Apps without structured output read the same object as text.
    assert.deepEqual(JSON.parse(r.content[0].text), r.structuredContent)
    return r.structuredContent
  }
  return { client, call, asked }
}

describe('sign-in', () => {
  test('the MCP endpoint refuses calls without a token and points to its OAuth metadata', async () => {
    const res = await fetch(`${h.mcpBase}/mcp`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{}' })
    assert.equal(res.status, 401)
    assert.match(res.headers.get('www-authenticate')!, /resource_metadata="[^"]+\/.well-known\/oauth-protected-resource\/mcp"/)
    const meta: any = await (await fetch(`${h.mcpBase}/.well-known/oauth-protected-resource/mcp`)).json()
    assert.equal(meta.resource, `${h.mcpBase}/mcp`)
    const as: any = await (await fetch(`${h.mcpBase}/.well-known/oauth-authorization-server`)).json()
    assert.ok(as.registration_endpoint && as.authorization_endpoint && as.token_endpoint)
    assert.equal(as.authorization_response_iss_parameter_supported, true)
    // The same documents at the addresses some clients try first.
    assert.deepEqual(await (await fetch(`${h.mcpBase}/.well-known/openid-configuration`)).json(), as)
    assert.equal(((await (await fetch(`${h.mcpBase}/.well-known/oauth-protected-resource`)).json()) as any).resource, `${h.mcpBase}/mcp`)
    // The web app is not on this port.
    assert.equal((await fetch(`${h.mcpBase}/api/state`)).status, 404)
  })

  test('a code from the private web app signs an app in; tokens refresh, and Disconnect signs it out', async () => {
    const { clientId, access, refresh } = await signIn()
    const apps = (await h.get('/api/mcp')).apps
    assert.deepEqual(apps.map((a: any) => [a.clientId, a.name]), [[clientId, 'Test AI']])

    const { client } = await connectMcp(access)
    const tools = (await client.listTools()).tools.map((t) => t.name)
    assert.ok(tools.includes('get_overview') && tools.includes('log_weight'))
    await client.close()

    // Refresh tokens work once.
    const next = await token({ grant_type: 'refresh_token', client_id: clientId, refresh_token: refresh })
    assert.equal(next.status, 200)
    assert.equal((await token({ grant_type: 'refresh_token', client_id: clientId, refresh_token: refresh })).status, 400)

    await h.call(`/api/mcp/apps/${clientId}`, 'DELETE')
    assert.deepEqual((await h.get('/api/mcp')).apps, [])
    const after = await fetch(`${h.mcpBase}/mcp`, { method: 'POST', headers: { authorization: `Bearer ${next.body.access_token}`, 'content-type': 'application/json' }, body: '{}' })
    assert.equal(after.status, 401)
  })

  test('a wrong code is refused, five wrong tries burn the code, and a code works once', async () => {
    const clientId = await register()
    const { request } = await startSignIn(clientId)
    const code = await newCode()
    const wrong = code === '000000' ? '111111' : '000000'
    const res = await approve(request, wrong)
    assert.equal(res.status, 400)
    assert.match(await res.text(), /wrong or expired/)
    for (let i = 0; i < 4; i++) await approve(request, wrong)
    assert.equal((await approve(request, code)).status, 400, 'burned after five wrong tries')

    const fresh = await newCode()
    assert.equal((await approve(request, fresh)).status, 302)
    const again = await startSignIn(clientId)
    assert.equal((await approve(again.request, fresh)).status, 400, 'used codes do not work again')
  })

  test('Cancel sends the app access_denied, and the code from one page cannot be traded with another verifier', async () => {
    const clientId = await register()
    const first = await startSignIn(clientId)
    const res = await approve(first.request, '', 'deny')
    assert.equal(new URL(res.headers.get('location')!).searchParams.get('error'), 'access_denied')

    const { request } = await startSignIn(clientId)
    const ok = await approve(request, await newCode())
    const code = new URL(ok.headers.get('location')!).searchParams.get('code')!
    const t = await token({ grant_type: 'authorization_code', client_id: clientId, code, code_verifier: 'x'.repeat(43), redirect_uri: REDIRECT })
    assert.equal(t.status, 400)
  })
})

describe('tools', () => {
  test('logged weight is its own source, survives syncs, and only it can be deleted', async () => {
    h.mock.samples.push(sample('weight', at(1), 80, src(FITBIT)), sample('weight', at(0, '06:00:00'), 79, src(FITBIT)))
    await h.connect()
    const { access } = await signIn()
    const { client, call } = await connectMcp(access)

    const saved = await call('log_weight', { weight: 170, unit: 'lb', date: day(1) })
    assert.deepEqual(saved, { saved: { kg: 77.11, day: day(1), time: null }, source: 'Pewceps MCP', already_logged: false })
    const now = await call('log_weight', { weight: 78.4 })
    assert.match(now.saved.time, /^\d{2}:\d{2}$/)
    // An app retrying the same call does not log a second weigh-in.
    assert.equal((await call('log_weight', { weight: 78.4 })).already_logged, true)

    await h.syncer.run()
    await h.syncer.run(true)
    const series = await call('get_daily_values', { type: 'weight', all_sources: true })
    const mine = series.rows.filter((r: any) => r.source === 'Pewceps MCP').map((r: any) => [r.day, r.value])
    assert.deepEqual(mine, [[day(1), 77.11], [day(0), 78.4]])
    assert.ok(series.rows.some((r: any) => r.source === 'Fitbit'))
    assert.ok(series.sources_by_priority.some((s: any) => s.name === 'Pewceps MCP'))
    assert.equal(series.unit, 'kg')

    const removed = await call('delete_logged_entry', { type: 'weight', date: day(1) })
    assert.deepEqual(removed, { deleted: 1, what: `77.11 kg on ${day(1)}` })
    const left = (await h.db.query('select kg from weight order by kg')).rows.map((r) => r.kg)
    assert.deepEqual(left, [78.4, 79, 80])

    await assert.rejects(call('log_weight', { weight: 5 }), /outside 20 to 400/)
    await assert.rejects(call('log_weight', { weight: 70, date: day(-2) }), /future/)
    await client.close()
  })

  test('measurements merge per day, read back with units, and one field can be deleted', async () => {
    const { access } = await signIn()
    const { client, call } = await connectMcp(access)
    await call('log_measurements', { date: day(2), measurements: { waist: 82, fat_percent: 18 } })
    const merged = await call('log_measurements', { date: day(2), measurements: { waist: 81, chest_cm: 100 } })
    assert.deepEqual(merged.saved.measurements, { waist: 81, fat_percent: 18, chest_cm: 100 })

    const read = await call('get_measurements')
    assert.deepEqual(read.entries, [{ day: day(2), source: 'Pewceps MCP', metrics: { waist: 81, fat_percent: 18, chest_cm: 100 } }])
    const waist = await call('get_daily_values', { type: 'measurements', metric: 'waist' })
    assert.deepEqual(waist.rows, [{ day: day(2), value: 81, source: 'Pewceps MCP' }])
    assert.equal(waist.unit, 'cm')

    const one = await call('delete_logged_entry', { type: 'measurements', date: day(2), metric: 'waist' })
    assert.deepEqual(one, { deleted: 1, what: `waist 81 on ${day(2)}`, left: { fat_percent: 18, chest_cm: 100 } })
    assert.deepEqual((await call('get_measurements')).entries[0].metrics, { fat_percent: 18, chest_cm: 100 })
    await assert.rejects(call('log_measurements', { measurements: { weight_kg: 80 } }))
    await assert.rejects(call('get_daily_values', { type: 'measurements' }), /Pick a metric/)
    await client.close()
  })

  test('overview, workouts and heart rate read back', async () => {
    h.mock.samples.push(sample('weight', at(1), 80, src(FITBIT)))
    await h.connect()
    const { access } = await signIn()
    const { client, call } = await connectMcp(access)
    const overview = await call('get_overview')
    assert.equal(overview.time_zone, 'UTC')
    assert.deepEqual(overview.latest.find((c: any) => c.type === 'weight'), { type: 'weight', value: 80, unit: 'kg', day: day(1), source: 'Fitbit' })
    assert.deepEqual((await call('list_workouts')).workouts, [])
    assert.deepEqual((await call('get_heart_rate')).buckets, [])
    await client.close()
  })

  test('workouts and heart rate read in local time, with source names', async () => {
    h.mock.hevyWorkouts.push(hevyWorkout('w1', at(1, '18:00:00'), 'Push'))
    h.mock.samples.push(heart(at(2, '08:00:00'), 60, src(FITBIT)), heart(at(2, '08:10:00'), 70, src(FITBIT)))
    await h.connect()
    await h.call('/api/settings/timezone', 'PUT', { timeZone: 'Asia/Kolkata' })
    const { access } = await signIn()
    const { client, call } = await connectMcp(access)

    const { workouts } = await call('list_workouts')
    assert.deepEqual(workouts, [
      {
        source_id: workouts[0].source_id, id: 'w1', source: 'Hevy', day: day(1), start: `${day(1)} 23:30`, title: 'Push', kind: 'strength_training',
        duration_min: 60, calories_kcal: null, distance_km: null, avg_hr_bpm: null, has_sets: true,
      },
    ])
    const detail = await call('get_workout', { source_id: workouts[0].source_id, id: 'w1' })
    assert.equal(detail.start, `${day(1)} 23:30`)
    assert.deepEqual(detail.exercises[0].sets, [{ type: 'normal', weight_kg: 60, reps: 8, distance_m: null, duration_s: null, rpe: 8 }])
    await assert.rejects(call('get_workout', { source_id: workouts[0].source_id, id: 'nope' }), /take both from list_workouts/)

    const hr = await call('get_heart_rate', { day: day(2) })
    assert.equal(hr.time_zone, 'Asia/Kolkata')
    assert.deepEqual(hr.buckets, [{ time: '13:30', min_bpm: 60, avg_bpm: 65, max_bpm: 70 }])
    assert.deepEqual(hr.sources, [{ name: 'Fitbit', on: true, min_bpm: 60, avg_bpm: 65, max_bpm: 70 }])
    await client.close()
  })

  test('tools declare output schemas; the server says it sends no list changes and has an icon', async () => {
    const { access } = await signIn()
    const { client } = await connectMcp(access)
    const { tools } = await client.listTools()
    assert.equal(tools.length, 32)
    assert.ok(tools.every((t) => t.outputSchema && t.annotations && t.title), 'every tool has an output schema, annotations and a title')
    assert.equal(client.getServerCapabilities()?.tools?.listChanged, false)
    const icon = client.getServerVersion()?.icons?.[0]
    assert.equal(icon?.src, `${h.mcpBase}/icon.svg`)
    const res = await fetch(icon!.src)
    assert.equal(res.headers.get('content-type'), 'image/svg+xml; charset=utf-8')
    assert.match(await res.text(), /^<svg/)
    await client.close()
  })

  test('errors: refusals reach the app, other failures only as a ref; the request log names the tool', async () => {
    const { access } = await signIn()
    const { client, call } = await connectMcp(access)
    await assert.rejects(call('get_daily_values', { type: 'weight', from: day(0), to: day(3) }), /is after to/)
    await assert.rejects(call('get_daily_values', { type: 'bogus' }), /Invalid arguments/)

    // A broken setting makes the time zone lookup throw deep inside: the app sees only a ref, never the raw error.
    await h.db.query(`insert into settings (key, value) values ('timezone', '"Not/AZone"') on conflict (key) do update set value = excluded.value`)
    const err = await call('get_overview').catch((e: Error) => e.message)
    assert.match(err, /could not do that right now \(ref [0-9a-f]{8}\)/)
    assert.doesNotMatch(err, /Not\/AZone|RangeError|time zone/i)
    await client.close()

    const calls = (await h.get('/api/mcp')).requests.filter((r: any) => r.tool)
    const failed = calls.find((r: any) => r.tool === 'get_overview')
    assert.equal(failed.outcome, 'failed')
    assert.equal(err.match(/ref ([0-9a-f]{8})/)![1], failed.ref)
    assert.deepEqual(calls.filter((r: any) => r.tool === 'get_daily_values').map((r: any) => r.outcome), ['refused', 'refused'])
  })

  test('apps on the 2025 protocol still work, and the log shows which protocol each call used', async () => {
    const { access } = await signIn()
    for (const era of ['legacy', 'modern'] as const) {
      const { client, call } = await connectMcp(access, era)
      assert.equal((await client.listTools()).tools.length, 32)
      assert.equal((await call('get_overview')).time_zone, 'UTC')
      await client.close()
    }
    const calls = (await h.get('/api/mcp')).requests.filter((r: any) => r.tool === 'get_overview')
    assert.deepEqual(calls.map((r: any) => r.era).sort(), ['legacy', 'modern'])
  })

  test('daily values and heart rate carry the in-chat chart: tool metadata, the page, and source colors', async () => {
    h.mock.samples.push(sample('weight', at(1), 80, src(FITBIT)))
    await h.connect()
    const { access } = await signIn()
    for (const era of ['modern', 'legacy'] as const) {
      const { client } = await connectMcp(access, era)
      const tools = (await client.listTools()).tools
      const charted = tools.filter((t) => (t._meta as any)?.ui?.resourceUri === 'ui://pewceps/chart.html').map((t) => t.name)
      assert.deepEqual(charted.sort(), ['get_daily_values', 'get_heart_rate'])
      const meta: any = tools.find((t) => t.name === 'get_daily_values')!._meta
      assert.equal(meta['openai/outputTemplate'], 'ui://pewceps/chart.html')
      assert.equal(meta['ui/resourceUri'], 'ui://pewceps/chart.html')

      const { contents } = await client.readResource({ uri: 'ui://pewceps/chart.html' })
      assert.equal(contents[0].mimeType, 'text/html;profile=mcp-app')
      const page = (contents[0] as any).text as string
      assert.match(page, /ui\/initialize/)
      assert.match(page, /pewceps\/source-colors/)
      assert.doesNotMatch(page, /<script[^>]+src=|https?:\/\/(?!www\.w3\.org)/, 'nothing loaded from elsewhere')

      const r: any = await client.callTool({ name: 'get_daily_values', arguments: { type: 'weight' } })
      const { rows } = await h.db.query(`select color from sources where app = $1`, [FITBIT])
      // The same color slot the web app uses for this source.
      assert.equal(r._meta['pewceps/source-colors'].Fitbit, rows[0].color)
      await client.close()
    }
  })

  test('a weight far from the latest is confirmed with the person, or refused until confirm is true', async () => {
    const { access } = await signIn()
    const plain = await connectMcp(access)
    await plain.call('log_weight', { weight: 80, date: day(3) })
    // An app that cannot ask gets a refusal that says how to go ahead, and spots pounds sent as kg.
    await assert.rejects(plain.call('log_weight', { weight: 176, date: day(2) }), /120% away from the latest weight, 80 kg.*If it was 176 lb, that is 79.83 kg.*confirm: true/)
    assert.equal((await plain.call('log_weight', { weight: 88.5, date: day(2), confirm: true })).saved.kg, 88.5)
    await plain.client.close()

    let reply: boolean | 'cancel' = false
    const asking = await connectMcp(access, 'modern', () => reply)
    await assert.rejects(asking.call('log_weight', { weight: 60, date: day(1) }), /Not saved: the person did not confirm 60 kg/)
    assert.match(asking.asked[0], /32% away from the latest weight, 88.5 kg on .*Save 60 kg\?/)
    reply = 'cancel'
    await assert.rejects(asking.call('log_weight', { weight: 60, date: day(1) }), /Not saved: the question to confirm 60 kg was dismissed without an answer/)
    reply = true
    assert.equal((await asking.call('log_weight', { weight: 60, date: day(1) })).saved.kg, 60)
    // Close to the latest: nothing to ask.
    await asking.call('log_weight', { weight: 61, date: day(0) })
    assert.equal(asking.asked.length, 3)
    await asking.client.close()

    const outcomes = (await h.get('/api/mcp')).requests.filter((r: any) => r.tool === 'log_weight').map((r: any) => r.outcome)
    assert.ok(outcomes.includes('asked'), JSON.stringify(outcomes))
  })

  test('deleting is confirmed with the person when the app can ask; 2025 apps delete at once', async () => {
    const { access } = await signIn()
    let reply: boolean | 'cancel' = false
    const asking = await connectMcp(access, 'modern', () => reply)
    await asking.call('log_measurements', { date: day(1), measurements: { waist: 80 } })
    const kept = await asking.call('delete_logged_entry', { type: 'measurements', date: day(1) })
    assert.deepEqual(kept, { deleted: 0, what: `nothing: the person chose to keep the ${day(1)} entry (waist 80)` })
    assert.equal(asking.asked[0], `Delete the ${day(1)} entry (waist 80), logged through Pewceps MCP?`)
    // An app running without a person dismisses the question: nothing is deleted, and the result says why.
    reply = 'cancel'
    const dismissed = await asking.call('delete_logged_entry', { type: 'measurements', date: day(1) })
    assert.deepEqual(dismissed, { deleted: 0, what: `nothing: the question to confirm was dismissed without an answer, so the ${day(1)} entry (waist 80) is still there` })
    reply = true
    assert.equal((await asking.call('delete_logged_entry', { type: 'measurements', date: day(1) })).deleted, 1)
    // Nothing there: nothing to ask.
    assert.equal((await asking.call('delete_logged_entry', { type: 'weight', date: day(1) })).deleted, 0)
    assert.equal(asking.asked.length, 3)
    await asking.client.close()

    const legacy = await connectMcp(access, 'legacy')
    await legacy.call('log_weight', { weight: 80, date: day(1) })
    assert.deepEqual(await legacy.call('delete_logged_entry', { type: 'weight', date: day(1) }), { deleted: 1, what: `80 kg on ${day(1)}` })
    await legacy.client.close()
  })

  test('a browser Origin other than ours is refused; no Origin and loopback are fine', async () => {
    const { access } = await signIn()
    const post = (origin?: string) =>
      fetch(`${h.mcpBase}/mcp`, {
        method: 'POST',
        headers: { authorization: `Bearer ${access}`, 'content-type': 'application/json', accept: 'application/json, text/event-stream', ...(origin ? { origin } : {}) },
        body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'initialize', params: { protocolVersion: '2025-11-25', capabilities: {}, clientInfo: { name: 't', version: '1' } } }),
      })
    assert.equal((await post('https://evil.example')).status, 403)
    assert.equal((await post()).status, 200)
    assert.equal((await post('http://localhost:6274')).status, 200)
  })

  test('a token issued for another address is refused', async () => {
    const { access } = await signIn('https://elsewhere.example/mcp')
    const res = await fetch(`${h.mcpBase}/mcp`, { method: 'POST', headers: { authorization: `Bearer ${access}`, 'content-type': 'application/json' }, body: '{}' })
    assert.equal(res.status, 401)
  })
})

describe('paging', () => {
  test('newestFirst keeps whole days and says where to continue', () => {
    const rows = ['05', '04', '04', '03', '02'].map((d, i) => ({ day: `2026-01-${d}`, i }))
    assert.deepEqual(newestFirst(rows, 9), { rows })
    // The cut would split the 4th: it is left out, and the next call starts there.
    assert.deepEqual(newestFirst(rows, 2), { rows: [rows[0]], more: { to: '2026-01-04', note: 'Older rows left out; call again with to=2026-01-04.' } })
    assert.deepEqual(newestFirst(rows, 3).rows, rows.slice(0, 3))
    assert.equal(newestFirst(rows, 3).more?.to, '2026-01-03')
    // One day bigger than the limit is kept, cut, and named.
    const big = newestFirst([rows[1], rows[2], rows[3]], 1)
    assert.deepEqual(big.rows, [rows[1]])
    assert.equal(big.more?.to, '2026-01-03')
  })
})

describe('public access settings', () => {
  const token = (t = 'tunnel-1') => Buffer.from(JSON.stringify({ a: 'acct', t, s: 'secret' })).toString('base64')

  test('the address and tunnel token are checked, kept in the database, and the token never comes back', async () => {
    const put = (body: object) => h.call('/api/mcp/settings', 'PUT', body)
    assert.equal((await put({ publicUrl: 'http://mcp.example.com' })).status, 400)
    assert.equal((await put({ publicUrl: 'https://mcp.example.com/mcp' })).status, 400)
    assert.equal((await put({ tunnelToken: 'not-a-token' })).status, 400)
    assert.equal((await put({ tunnelOn: true })).status, 400, 'no token yet')

    assert.equal((await put({ publicUrl: 'https://mcp.example.com', tunnelToken: token() })).status, 200)
    const s = await h.get('/api/mcp')
    assert.equal(s.url, 'https://mcp.example.com/mcp')
    assert.equal(s.urlFrom, 'settings')
    assert.deepEqual([s.tunnel.hasToken, s.tunnel.tunnelId, s.tunnel.on, s.tunnel.state], [true, 'tunnel-1', false, 'off'])
    assert.ok(!JSON.stringify(s).includes('secret'))
    // The public side follows the new address at once.
    const meta: any = await (await fetch(`${h.mcpBase}/.well-known/oauth-authorization-server`)).json()
    assert.equal(meta.issuer, 'https://mcp.example.com/')

    await put({ publicUrl: '' })
    assert.equal((await h.get('/api/mcp')).urlFrom, 'env')
  })

  test('the tunnel runs cloudflared with the token, reports its connections, and stops', async () => {
    const dir = await mkdtemp(join(tmpdir(), 'cf-'))
    const bin = join(dir, 'cloudflared')
    // A stand-in that logs like cloudflared and records what it was given.
    await writeFile(bin, `#!/bin/sh\necho "$TUNNEL_TOKEN $*" > "${dir}/args"\necho "2026-01-01T00:00:00Z INF Registered tunnel connection connIndex=0" >&2\necho "2026-01-01T00:00:00Z INF Registered tunnel connection connIndex=1" >&2\nexec sleep 30\n`)
    await chmod(bin, 0o755)
    process.env.CLOUDFLARED_BIN = bin
    try {
      const fresh = new McpAccess(h.db, new Auth(h.db), 1, undefined)
      await fresh.update({ tunnelToken: token('t2'), tunnelOn: true })
      for (let i = 0; i < 50 && fresh.tunnel.current.connections < 2; i++) await new Promise((r) => setTimeout(r, 20))
      assert.equal(fresh.tunnel.current.state, 'connected')
      assert.equal(fresh.tunnel.current.connections, 2)
      assert.equal((await readFile(join(dir, 'args'), 'utf8')).trim(), `${token('t2')} tunnel --no-autoupdate run --url http://127.0.0.1:1`)
      await fresh.update({ tunnelOn: false })
      assert.equal(fresh.tunnel.current.state, 'off')

      // A missing binary is reported, not retried.
      process.env.CLOUDFLARED_BIN = join(dir, 'missing')
      const broken = new McpAccess(h.db, new Auth(h.db), 1, undefined)
      await broken.update({ tunnelToken: token(), tunnelOn: true })
      for (let i = 0; i < 50 && broken.tunnel.current.state !== 'error'; i++) await new Promise((r) => setTimeout(r, 20))
      assert.match(broken.tunnel.current.lastError!, /could not start/)
      broken.close()
      fresh.close()
    } finally {
      delete process.env.CLOUDFLARED_BIN
    }
  })

  test('requests are listed with the app that made them, and the checks reach the server through its address', async () => {
    const { access } = await signIn()
    const { client } = await connectMcp(access)
    await client.listTools()
    await client.close()
    const s = await h.get('/api/mcp')
    const mine = s.requests.filter((r: any) => r.path === '/mcp' && r.status === 200)
    assert.ok(mine.length > 0 && mine.every((r: any) => r.app === 'Test AI'), JSON.stringify(s.requests.slice(0, 3)))
    assert.ok(s.requests.every((r: any) => !r.path.includes('?')))

    const { checks } = JSON.parse((await h.call('/api/mcp/check', 'POST')).text)
    assert.deepEqual(checks.map((c: any) => [c.name, c.ok]), [
      ['Public address', false],
      ['Apps can find the sign-in', true],
      ['MCP needs a sign-in', true],
      ['Web app is not public', true],
    ])
  })
})
