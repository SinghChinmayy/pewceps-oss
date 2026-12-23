import assert from 'node:assert/strict'
import { createHash, randomBytes, randomUUID } from 'node:crypto'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { Client, StreamableHTTPClientTransport } from '@modelcontextprotocol/client'
import pg from 'pg'
import { createApp } from '../src/app.js'
import { openDb, type Db } from '../src/db.js'
import { McpAccess } from '../src/access.js'
import { Auth } from '../src/oauth.js'
import { Syncer } from '../src/sync.js'
import { checkinIdle } from '../src/workouts/checkin.js'
import { pushIdle } from '../src/workouts/routine-push.js'

process.env.RETRY_MS = '1'
process.env.TZ = 'UTC'
// A claim from the AI helper waits this long for a job; the real wait is 20 s.
process.env.AI_CLAIM_WAIT_MS = '200'

export const OW_KEY = 'ow-secret-key'
export const HEVY_KEY = 'hevy-secret-key'
export const USER = '11111111-1111-1111-1111-111111111111'

export const day = (ago: number) => new Date(Date.now() - ago * 86_400_000).toISOString().slice(0, 10)
export const at = (ago: number, time = '08:00:00') => `${day(ago)}T${time}Z`

export const src = (app: string, provider = 'health_connect', device = 'phone') => ({
  provider,
  source: app,
  device,
  device_id: null,
  device_type: null,
  device_name: null,
})
export const FITBIT = 'com.fitbit.FitbitMobile'
export const PHONE = 'com.android.healthconnect.phone.abc'
export const FIT = 'com.google.android.apps.fitness'

let n = 0
export const sample = (type: 'weight' | 'steps', ts: string, value: number, source: object, extra: object = {}) => ({
  timestamp: ts,
  zone_offset: '+00:00',
  type,
  value,
  unit: type === 'weight' ? 'kg' : 'count',
  source,
  is_daily_total: type === 'steps' ? false : null,
  window_seconds: null,
  ...extra,
})
export const sleepSession = (start: string, end: string, minutes: number, source: object, extra: object = {}) => ({
  id: `sleep-${++n}`,
  start_time: start,
  end_time: end,
  zone_offset: '+00:00',
  source,
  duration_seconds: minutes * 60,
  sleep_duration_seconds: minutes * 60,
  time_in_bed_seconds: minutes * 60,
  efficiency_percent: null,
  stages: { deep_minutes: 60, light_minutes: minutes - 150, rem_minutes: 90, awake_minutes: 10 },
  is_nap: false,
  ...extra,
})
export const owWorkout = (start: string, end: string, source: object, type = 'running') => ({
  id: `ow-workout-${++n}`,
  type,
  name: null,
  start_time: start,
  end_time: end,
  zone_offset: '+00:00',
  duration_seconds: (Date.parse(end) - Date.parse(start)) / 1000,
  source,
  calories_kcal: 100,
})
/** An exercise as Hevy's GET /v1/exercise_templates lists it. */
export const template = (id: string, title: string, extra: object = {}) => ({
  id,
  title,
  type: 'weight_reps',
  primary_muscle_group: 'chest',
  secondary_muscle_groups: ['triceps'],
  equipment: 'barbell',
  is_custom: false,
  thumbnail_url: null,
  ...extra,
})

/** A Hevy exercise in a workout: `sets` are [reps, weight_kg, type] triples. */
export const doneExercise = (templateId: string, title: string, sets: [number | null, number | null, string?][]) => ({
  index: 0,
  title,
  notes: null,
  exercise_template_id: templateId,
  superset_id: null,
  sets: sets.map(([reps, weight, type], i) => ({ index: i, type: type ?? 'normal', weight_kg: weight, reps, distance_meters: null, duration_seconds: null, rpe: null, custom_metric: null })),
})

export const hevyWorkout = (id: string, start: string, title: string, exercises?: object[]) => ({
  id,
  title,
  description: null,
  start_time: start,
  end_time: new Date(Date.parse(start) + 3600_000).toISOString(),
  updated_at: start,
  created_at: start,
  exercises: exercises ?? [
    {
      index: 0,
      title: 'Bench Press (Barbell)',
      notes: null,
      exercise_template_id: 'X',
      superset_id: null,
      sets: [{ index: 0, type: 'normal', weight_kg: 60, reps: 8, distance_meters: null, duration_seconds: null, rpe: 8, custom_metric: null }],
    },
  ],
})

export const heart = (ts: string, value: number, source: object, offset = '+00:00') => ({
  timestamp: ts,
  zone_offset: offset,
  type: 'heart_rate',
  value,
  unit: 'bpm',
  source,
})

/** Per local day and source, as Open Wearables summarizes heart rate. */
function heartSummaries(samples: any[]) {
  const groups = new Map<string, any[]>()
  for (const s of samples.filter((s) => s.type === 'heart_rate')) {
    const day = s.timestamp.slice(0, 10)
    const key = `${day} ${s.source.provider} ${s.source.source}`
    groups.set(key, [...(groups.get(key) ?? []), s])
  }
  return [...groups.values()].map((group) => {
    const values = group.map((s) => s.value)
    const start = `${group[0].timestamp.slice(0, 10)}T00:00:00Z`
    const avg = values.reduce((a, b) => a + b, 0) / values.length
    return {
      ...group[0],
      timestamp: start,
      period_end: new Date(Date.parse(start) + 86_400_000).toISOString(),
      value: avg,
      stats: { avg, min: Math.min(...values), max: Math.max(...values), count: values.length },
    }
  })
}

/** A routine request that goes wrong: Hevy refuses it, or the connection drops before or after Hevy did the work. */
export interface RoutineFault { method: string; status?: number; body?: unknown; drop?: 'before' | 'after'; hold?: Promise<unknown>; times?: number }

export function upstream() {
  const state = {
    samples: [] as any[],
    daily: [] as any[],
    sleep: [] as any[],
    workouts: [] as any[],
    hevyWorkouts: [] as any[],
    hevyEvents: [] as any[],
    exercises: [] as any[],
    measurements: [] as any[],
    pageSize: 2,
    /** Fail requests whose URL matches, from the given page on. */
    fail: null as null | { match: RegExp; fromPage: number; status: number },
    log: [] as string[],
    /** Called with the path of each request, before it is answered. */
    onRequest: null as null | ((path: string) => void),
    /** Hevy routines, as Hevy returns them. The tests add other people's routines here; ours is made by a POST. */
    routines: [] as any[],
    /** Every request that is not a read, in order: what a real Hevy account would have had changed. */
    writes: [] as { method: string; path: string; body: any }[],
    /** Fails the next matching routine request (once unless `times`): refuses with a status, or drops the connection before or after doing the work. */
    faults: [] as RoutineFault[],
    /** Free accounts: POST is refused with routine-limit-exceeded at this many routines. */
    routineLimit: null as number | null,
    /** Return routines the way Hevy sometimes does: float noise in weights, and reps and rep_range both set. */
    quirks: false,
    /** GET /v1/routines/:id answers with a list of one. */
    routineAsList: false,
    /** Keys besides HEVY_KEY that Hevy accepts: another account. */
    otherKeys: [] as string[],
  }
  let last = 0
  /** Strictly increasing, so two writes in the same millisecond (or with a frozen clock) still get different times. */
  const stamp = () => new Date((last = Math.max(Date.now(), last + 1))).toISOString()
  const asHevy = ({ notes: _, ...r }: any) => {
    // Hevy keeps a routine's notes but its answers do not have them.
    if (!state.quirks) return r
    const noisy = (v: number | null) => (v === null ? null : v + 1e-9)
    return {
      ...r,
      exercises: r.exercises.map((e: any) => ({
        ...e,
        sets: e.sets.map((x: any) => ({
          ...x,
          weight_kg: noisy(x.weight_kg),
          reps: x.rep_range && x.rep_range.start !== x.rep_range.end ? x.rep_range.start : x.reps,
          rep_range: x.rep_range ?? (x.reps === null ? null : { start: x.reps, end: x.reps }),
        })),
      })),
    }
  }
  /** What Hevy stores for a routine body: ids, indexes, exercise titles and times it adds itself. */
  const store = (input: any, id: string, createdAt: string, updatedAt: string) => ({
    id,
    title: input.title,
    folder_id: input.folder_id ?? null,
    updated_at: updatedAt,
    created_at: createdAt,
    notes: input.notes ?? '',
    exercises: input.exercises.map((e: any, i: number) => ({
      index: i,
      title: state.exercises.find((t) => t.id === e.exercise_template_id)?.title ?? 'Exercise',
      rest_seconds: e.rest_seconds ?? null,
      notes: (e.pinned_notes ?? []).map((n: any) => n.content).join('\n') || null,
      pinned_notes: (e.pinned_notes ?? []).map((n: any) => ({ id: randomUUID(), content: n.content, created_at: updatedAt })),
      exercise_template_id: e.exercise_template_id,
      superset_id: e.superset_id ?? null,
      sets: e.sets.map((x: any, j: number) => ({
        index: j,
        type: x.type,
        weight_kg: x.weight_kg ?? null,
        reps: x.reps ?? null,
        rep_range: x.rep_range ?? null,
        distance_meters: x.distance_meters ?? null,
        duration_seconds: x.duration_seconds ?? null,
        custom_metric: x.custom_metric ?? null,
      })),
    })),
  })

  /** /v1/routines: made and kept like Hevy does, with the faults the tests ask for. */
  async function routines(req: import('node:http').IncomingMessage, res: import('node:http').ServerResponse, path: string, page: number, write: { body: any } | null) {
    const chunks: Buffer[] = []
    for await (const chunk of req) chunks.push(chunk as Buffer)
    const raw = Buffer.concat(chunks).toString()
    const input = raw ? JSON.parse(raw)?.routine : undefined
    if (write) write.body = raw ? JSON.parse(raw) : undefined
    const method = req.method!
    const send = (status: number, body: unknown) => {
      res.writeHead(status, { 'content-type': 'application/json' })
      res.end(JSON.stringify(body))
    }
    const at = state.faults.findIndex((f) => f.method === method)
    const fault = at >= 0 ? state.faults[at] : undefined
    if (fault && (fault.times = (fault.times ?? 1) - 1) <= 0) state.faults.splice(at, 1)
    if (fault?.hold) await fault.hold
    if (fault?.drop === 'before') return void req.socket.destroy()
    if (fault?.status) return send(fault.status, fault.body ?? {})

    const id = decodeURIComponent(path.slice('/v1/routines'.length + 1))
    const done = (status: number, body: unknown) => (fault?.drop === 'after' ? void req.socket.destroy() : send(status, body))
    if (method === 'GET' && id === '') {
      const size = state.pageSize
      const count = Math.ceil(state.routines.length / size)
      return send(200, { page, page_count: count, routines: state.routines.slice((page - 1) * size, page * size).map(asHevy) })
    }
    if (method === 'GET') {
      const found = state.routines.find((r) => r.id === id)
      return found ? send(200, { routine: state.routineAsList ? [asHevy(found)] : asHevy(found) }) : send(404, { error: 'Routine not found' })
    }
    if (!input || typeof input.title !== 'string' || !Array.isArray(input.exercises)) return send(400, { error: 'Invalid request body' })
    if (method === 'POST') {
      if (state.routineLimit !== null && state.routines.length >= state.routineLimit) {
        return send(403, { error: 'routine-limit-exceeded', message: 'Free accounts are limited to 4 routines.' })
      }
      const now = stamp()
      const made = store(input, randomUUID(), now, now)
      state.routines.push(made)
      return done(201, { routine: asHevy(made) })
    }
    const at2 = state.routines.findIndex((r) => r.id === id)
    if (at2 < 0) return send(404, { error: "Routine doesn't exist or doesn't belong to the user" })
    const old = state.routines[at2]
    state.routines[at2] = store(input, id, old.created_at, stamp())
    done(200, { routine: asHevy(state.routines[at2]) })
  }

  const server = createServer((req, res) => {
    const url = new URL(req.url!, 'http://x')
    state.log.push(url.pathname + url.search)
    state.onRequest?.(url.pathname)
    const write = req.method !== 'GET' && url.pathname.startsWith('/v1/') ? { method: req.method!, path: url.pathname, body: undefined as any } : null
    if (write) state.writes.push(write)
    const q = url.searchParams
    const send = (status: number, body: unknown) => {
      res.writeHead(status, { 'content-type': 'application/json' })
      res.end(JSON.stringify(body))
    }
    const hevy = url.pathname.startsWith('/v1/')
    if (hevy ? req.headers['api-key'] !== HEVY_KEY && !state.otherKeys.includes(String(req.headers['api-key'])) : req.headers['x-open-wearables-api-key'] !== OW_KEY) {
      return send(401, { detail: 'bad key' })
    }
    const page = hevy ? Number(q.get('page') ?? 1) : Number(q.get('cursor') ?? 0) + 1
    if (state.fail && state.fail.match.test(url.pathname + url.search) && page >= state.fail.fromPage) {
      return send(state.fail.status, { detail: 'boom' })
    }

    if (hevy) {
      if (url.pathname === '/v1/routines' || url.pathname.startsWith('/v1/routines/')) return void routines(req, res, url.pathname, page, write)
      const paged = (key: string, all: any[]) => {
        const size = state.pageSize
        const count = Math.ceil(all.length / size)
        if (page > Math.max(count, 1)) return send(404, { error: 'Page not found' })
        send(200, { page, page_count: count, [key]: all.slice((page - 1) * size, page * size) })
      }
      if (url.pathname === '/v1/user/info') return send(200, { data: { id: 'u', name: 'Test Lifter' } })
      if (url.pathname === '/v1/workouts') return paged('workouts', state.hevyWorkouts)
      if (url.pathname === '/v1/exercise_templates') return paged('exercise_templates', state.exercises)
      if (url.pathname === '/v1/workouts/events') return paged('events', state.hevyEvents)
      if (url.pathname === '/v1/body_measurements') return paged('body_measurements', state.measurements)
      return send(404, {})
    }

    if (url.pathname === '/api/v1/users') {
      return send(200, { items: [{ id: USER, first_name: 'Test', last_name: 'User' }], total: 1, page: 1, limit: 100, pages: 1, has_next: false, has_prev: false })
    }
    // Cursor paging and date filtering as Open Wearables does them: start inclusive, end exclusive.
    const cursorPage = (items: any[]) => {
      const offset = (page - 1) * state.pageSize
      const more = offset + state.pageSize < items.length
      send(200, {
        data: items.slice(offset, offset + state.pageSize),
        pagination: { has_more: more, next_cursor: more ? String(page) : null, previous_cursor: null, total_count: items.length },
        metadata: {},
      })
    }
    const ms = (v: string) => Date.parse(v)
    if (url.pathname.endsWith('/timeseries')) {
      const start = ms(q.get('start_time')!)
      const end = ms(q.get('end_time')!) + (q.get('end_time')!.length === 10 ? 86_400_000 : 0)
      let pool = q.get('resolution') === '1day' ? state.daily : state.samples
      if (q.get('types') === 'heart_rate' && q.get('resolution') === '1day') pool = heartSummaries(state.samples)
      return cursorPage(pool.filter((s) => s.type === q.get('types') && ms(s.timestamp) >= start && ms(s.timestamp) < end))
    }
    const events = url.pathname.endsWith('/events/sleep') ? state.sleep : url.pathname.endsWith('/events/workouts') ? state.workouts : null
    if (events) {
      const start = ms(q.get('start_date')!)
      const end = ms(q.get('end_date')!)
      return cursorPage(events.filter((e) => ms(e.start_time) >= start && ms(e.end_time) < end))
    }
    send(404, {})
  })
  return { state, server }
}

const listen = (s: Server) =>
  new Promise<string>((resolve) => s.listen(0, '127.0.0.1', () => resolve(`http://127.0.0.1:${(s.address() as AddressInfo).port}`)))

export async function harness() {
  const adminUrl = process.env.TEST_DATABASE_URL
  if (!adminUrl) throw new Error('TEST_DATABASE_URL is not set (use npm test)')
  const name = `t_${process.pid}_${Date.now()}_${++n}`
  const admin = new pg.Client(adminUrl)
  await admin.connect()
  await admin.query(`create database ${name}`)
  const url = new URL(adminUrl)
  url.pathname = `/${name}`
  const db: Db = await openDb(url.href)
  const mock = upstream()
  const mockUrl = await listen(mock.server)
  process.env.HEVY_BASE_URL = mockUrl
  const syncer = new Syncer(db)
  // The MCP app needs its own address before it is built, so listen first and attach it after.
  const mcpServer = createServer()
  const mcpBase = await listen(mcpServer)
  const access = new McpAccess(db, new Auth(db), (mcpServer.address() as AddressInfo).port, mcpBase)
  await access.init()
  mcpServer.on('request', access.handler)
  const server = createServer(createApp(db, syncer, undefined, access))
  const base = await listen(server)

  async function call(path: string, method = 'GET', body?: unknown, headers: Record<string, string> = {}) {
    const res = await fetch(base + path, {
      method,
      headers: { ...(method === 'GET' ? {} : { 'content-type': 'application/json' }), ...headers },
      body: method === 'GET' ? undefined : JSON.stringify(body ?? {}),
    })
    return { status: res.status, text: await res.text() }
  }
  const get = async (path: string) => JSON.parse((await call(path)).text)

  async function connect() {
    await call('/api/connections/openwearables', 'PUT', { baseUrl: mockUrl, apiKey: OW_KEY, userId: USER })
    await call('/api/connections/hevy', 'PUT', { apiKey: HEVY_KEY })
    await syncer.run()
  }

  async function close() {
    access.close()
    await syncer.run()
    await pushIdle(db)
    await checkinIdle(db)
    for (const s of [server, mcpServer]) {
      s.close()
      s.closeAllConnections()
    }
    mock.server.close()
    mock.server.closeAllConnections()
    await db.end()
    await admin.query(`drop database ${name} with (force)`)
    await admin.end()
  }

  return { db, base, mock: mock.state, mockUrl, mcpBase, access, syncer, call, get, connect, close }
}

const REDIRECT = 'https://app.example/callback'

/** Signs a new app in the way Claude or ChatGPT does (register, authorize with a code from the web app, trade the code). */
export async function mcpSignIn(h: Pick<Awaited<ReturnType<typeof harness>>, 'mcpBase' | 'call'>, name = 'Test AI', groups = ['health', 'workouts', 'body', 'nutrition']) {
  const form = (body: Record<string, string>, ticked: string[] = []) => ({
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams([...Object.entries(body), ...ticked.map((g): [string, string] => ['group', g])]).toString(),
    redirect: 'manual' as const,
  })
  const reg = await fetch(`${h.mcpBase}/register`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ client_name: name, redirect_uris: [REDIRECT], token_endpoint_auth_method: 'none' }),
  })
  const clientId = ((await reg.json()) as any).client_id as string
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
  const page = await (await fetch(`${h.mcpBase}/authorize?${q}`)).text()
  // A browser sends only what is inside the form, so every field posted below must be there.
  const inForm = /<form method="post" action="\/oauth\/approve">([\s\S]*?)<\/form>/.exec(page)?.[1] ?? ''
  for (const f of ['name="code"', 'value="allow"', ...groups.map((g) => `name="group" value="${g}"`)]) if (!inForm.includes(f)) throw new Error(`the sign-in form has no ${f}`)
  const request = /name="request" value="([^"]+)"/.exec(inForm)![1]
  const code = JSON.parse((await h.call('/api/mcp/code', 'POST')).text).code as string
  const back = await fetch(`${h.mcpBase}/oauth/approve`, form({ request, code, action: 'allow' }, groups))
  const t = await fetch(`${h.mcpBase}/token`, form({
    grant_type: 'authorization_code',
    client_id: clientId,
    code: new URL(back.headers.get('location')!).searchParams.get('code')!,
    code_verifier: verifier,
    redirect_uri: REDIRECT,
  }))
  return { clientId, access: ((await t.json()) as any).access_token as string }
}

/** An MCP client on the 2026-07-28 protocol; `call` returns the structured result or rejects with the refusal text. */
export async function mcpConnect(h: { mcpBase: string }, access: string) {
  const client = new Client({ name: 'test', version: '1' }, { versionNegotiation: { mode: { pin: '2026-07-28' } } })
  await client.connect(new StreamableHTTPClientTransport(new URL(`${h.mcpBase}/mcp`), { requestInit: { headers: { authorization: `Bearer ${access}` } } }))
  const call = async (name: string, args: Record<string, unknown> = {}) => {
    const r: any = await client.callTool({ name, arguments: args })
    if (r.isError) throw new Error(r.content[0].text)
    assert.deepEqual(JSON.parse(r.content[0].text), r.structuredContent)
    return r.structuredContent
  }
  return { client, call }
}
