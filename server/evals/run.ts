/**
 * The Pewceps MCP eval, run through the Claude Code CLI (`claude -p`) on the person's own subscription: no API key.
 * Stages, each safe to stop and run again (finished work is never redone):
 *
 *   npm run eval -- facts                    seed the fake data, print each case's reference answer (no model calls)
 *   npm run eval -- run [--cases a,b] [--reps 1] [--label baseline]
 *   npm run eval -- judge [--label baseline] Claude grades each answer against its reference
 *   npm run eval -- report [--label baseline]
 *
 * When the subscription's usage limit is reached, the stage stops with "paused" and exit code 3; run the same command
 * later to go on. EVAL_DATABASE_URL is a Postgres admin URL; the eval uses its own database, pewceps_eval.
 */
import { spawn } from 'node:child_process'
import { createHash, randomBytes } from 'node:crypto'
import { appendFileSync, existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import pg from 'pg'
import { McpAccess } from '../src/access.js'
import { createApp } from '../src/app.js'
import { openDb, type Db } from '../src/db.js'
import { Auth } from '../src/oauth.js'
import { Syncer } from '../src/sync.js'
import { FOOD_CASES } from './food-cases.js'
import { CASES as HEALTH_CASES, type Check, type Run, type ToolCall } from './cases.js'
import { seed } from './fixture.js'

const CASES = [...HEALTH_CASES, ...FOOD_CASES]
// Food lookups must not depend on the network: only the bundled INDB and the seeded foods answer.
process.env.USDA_BASE_URL = process.env.OFF_BASE_URL = 'http://127.0.0.1:9'
process.env.RETRY_MS = '1'

const HERE = dirname(fileURLToPath(import.meta.url))
const args = process.argv.slice(2)
const command = args[0]
const flag = (name: string, fallback: string) => {
  const i = args.indexOf(`--${name}`)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}
const LABEL = flag('label', 'baseline')
const MODEL = flag('model', 'claude-sonnet-5-5')
const JUDGE_MODEL = flag('judge-model', 'claude-sonnet-5-5')
const REPS = Number(flag('reps', '1'))
const ONLY = flag('cases', '').split(',').filter(Boolean)
const CASE_TIMEOUT_MS = 4 * 60_000
const OUT = join(HERE, 'results', LABEL)
const files = { results: join(OUT, 'results.jsonl'), errors: join(OUT, 'errors.jsonl'), grades: join(OUT, 'grades.jsonl') }

/** The system prompt for the app under test: a chat assistant with Pewceps connected, not a coding agent. */
const SYSTEM =
  'You are a helpful assistant in a chat app. The user has connected Pewceps, their personal health data, through MCP tools. ' +
  'Answer from their data, briefly and accurately, in plain language. If something is not in the data, say so.'

/**
 * Keeps the person's own Claude Code setup out of the run: no settings, hooks or plugins from their files, no
 * skills or slash commands, no Chrome tools. (--safe-mode would also drop the --mcp-config server; --bare needs an
 * API key.) Each run also starts in an empty folder, so no project CLAUDE.md is found.
 */
const ISOLATED = ['--setting-sources', '', '--disable-slash-commands', '--no-chrome']

const PAUSED = 3
class Paused extends Error {}
const LIMIT = /usage limit|limit (has been )?reached|out of (extra )?usage|rate.?limit|429|overloaded/i

const readJsonl = (path: string): any[] => (existsSync(path) ? readFileSync(path, 'utf8').split('\n').filter(Boolean).map((l) => JSON.parse(l)) : [])
const append = (path: string, row: object) => appendFileSync(path, JSON.stringify(row) + '\n')

// ---- a Pewceps server with the fake data, and a token for it ----

async function evalDb(): Promise<Db> {
  const admin = process.env.EVAL_DATABASE_URL
  if (!admin) throw new Error('Set EVAL_DATABASE_URL to a Postgres admin URL (the eval creates its own database, pewceps_eval)')
  const client = new pg.Client(admin)
  await client.connect()
  const exists = await client.query(`select 1 from pg_database where datname = 'pewceps_eval'`)
  if (!exists.rowCount) await client.query('create database pewceps_eval')
  await client.end()
  const url = new URL(admin)
  url.pathname = '/pewceps_eval'
  return openDb(url.href)
}

const listen = (server: Server) => new Promise<string>((ok) => server.listen(0, '127.0.0.1', () => ok(`http://127.0.0.1:${(server.address() as AddressInfo).port}`)))

async function startServer(db: Db) {
  const mcpServer = createServer()
  const mcpBase = await listen(mcpServer)
  const access = new McpAccess(db, new Auth(db), (mcpServer.address() as AddressInfo).port, mcpBase)
  await access.init()
  mcpServer.on('request', access.handler)
  const web = createServer(createApp(db, new Syncer(db), undefined, access))
  const webBase = await listen(web)
  return { mcpBase, webBase, close: () => { access.close(); mcpServer.close(); web.close() } }
}

const registered: Record<string, any> = {}

/** Signs in the way an app does (register, sign-in code, PKCE) and returns an access token. */
async function signIn(mcpBase: string, webBase: string): Promise<string> {
  const redirect = 'http://127.0.0.1:9/callback'
  const form = (body: Record<string, string>, groups: string[] = []) => ({ method: 'POST', redirect: 'manual' as const, headers: { 'content-type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams([...Object.entries(body), ...groups.map((g): [string, string] => ['group', g])]).toString() })
  // Registered once per server: it takes only 20 registrations an hour.
  registered[mcpBase] ??= await (await fetch(`${mcpBase}/register`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ client_name: 'Pewceps eval', redirect_uris: [redirect], token_endpoint_auth_method: 'none' }) })).json()
  const reg = registered[mcpBase]
  const verifier = randomBytes(32).toString('base64url')
  const q = new URLSearchParams({ client_id: reg.client_id, redirect_uri: redirect, response_type: 'code', state: 's', resource: `${mcpBase}/mcp`, code_challenge: createHash('sha256').update(verifier).digest('base64url'), code_challenge_method: 'S256' })
  const request = /name="request" value="([^"]+)"/.exec(await (await fetch(`${mcpBase}/authorize?${q}`)).text())![1]
  const { code } = (await (await fetch(`${webBase}/api/mcp/code`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{}' })).json()) as { code: string }
  const back = new URL((await fetch(`${mcpBase}/oauth/approve`, form({ request, code, action: 'allow' }, ['health', 'workouts', 'body', 'nutrition']))).headers.get('location')!)
  const t: any = await (await fetch(`${mcpBase}/token`, form({ grant_type: 'authorization_code', client_id: reg.client_id, code: back.searchParams.get('code')!, code_verifier: verifier, redirect_uri: redirect }))).json()
  if (!t.access_token) throw new Error(`sign-in failed: ${JSON.stringify(t)}`)
  return t.access_token
}

// ---- one `claude -p` call ----

interface CliResult { events: any[]; result: any; stderr: string; timedOut: boolean; ms: number }

/** With `messages`, a conversation: each is sent once the answer to the one before it is complete. */
function claude(cliArgs: string[], messages?: string[]): Promise<CliResult> {
  return new Promise((resolve) => {
    const cwd = mkdtempSync(join(tmpdir(), 'pewceps-eval-'))
    const started = Date.now()
    const child = spawn('claude', cliArgs, { cwd, env: process.env, stdio: [messages ? 'pipe' : 'ignore', 'pipe', 'pipe'] })
    const left = [...(messages ?? [])]
    const say = () => {
      const text = left.shift()
      if (text === undefined) child.stdin?.end()
      else child.stdin?.write(JSON.stringify({ type: 'user', message: { role: 'user', content: text } }) + '\n')
    }
    let seen = 0
    let out = ''
    let stderr = ''
    let timedOut = false
    const timer = setTimeout(() => { timedOut = true; child.kill('SIGKILL') }, CASE_TIMEOUT_MS)
    child.stdout!.on('data', (d) => {
      out += d
      if (!messages) return
      const results = out.split('\n').slice(0, -1).filter((l) => l.includes('"type":"result"') && JSON.parse(l).type === 'result').length
      for (; seen < results; seen++) say()
    })
    if (messages) say()
    child.stderr!.on('data', (d) => (stderr += d))
    child.on('close', () => {
      clearTimeout(timer)
      const events = out.split('\n').filter((l) => l.trim().startsWith('{')).map((l) => { try { return JSON.parse(l) } catch { return null } }).filter(Boolean)
      resolve({ events, result: events.findLast((e) => e.type === 'result') ?? null, stderr: stderr.slice(-2000), timedOut, ms: Date.now() - started })
    })
  })
}

/** The tool calls and final answer from a stream-json transcript. */
function transcript(events: any[]): Run & { toolErrors: number } {
  const calls: ToolCall[] = []
  const byId = new Map<string, ToolCall>()
  const answers: string[] = []
  for (const e of events) {
    if (e.type === 'result' && typeof e.result === 'string') answers.push(e.result)
    for (const block of e.message?.content ?? []) {
      if (e.type === 'assistant' && block.type === 'tool_use') {
        const call = { name: block.name, input: block.input ?? {}, isError: false, turn: answers.length }
        calls.push(call)
        byId.set(block.id, call)
      }
      if (e.type === 'user' && block.type === 'tool_result') {
        const call = byId.get(block.tool_use_id)
        if (!call) continue
        call.isError = !!block.is_error
        const text = typeof block.content === 'string' ? block.content : (block.content ?? []).map((c: any) => c.text ?? '').join('')
        call.output = text.slice(0, 600)
      }
    }
  }
  return { answer: answers.at(-1) ?? '', answers, calls, toolErrors: calls.filter((c) => c.isError).length }
}

function limitHit(r: CliResult) {
  const text = `${r.result?.is_error ? r.result?.result ?? '' : ''} ${r.result ? '' : r.stderr}`
  return LIMIT.test(text)
}

// ---- stages ----

async function facts() {
  const db = await evalDb()
  await seed(db)
  for (const c of CASES) console.log(`${c.id.padEnd(24)} ${c.prompt()}\n${''.padEnd(24)} → ${c.reference()}\n`)
  await db.end()
}

async function run() {
  mkdirSync(OUT, { recursive: true })
  const db = await evalDb()
  const server = await startServer(db)
  const done = new Set(readJsonl(files.results).map((r) => `${r.case} ${r.rep}`))
  const cases = CASES.filter((c) => !ONLY.length || ONLY.includes(c.id))
  let ran = 0
  try {
    for (let rep = 1; rep <= REPS; rep++) {
      for (const c of cases) {
        if (done.has(`${c.id} ${rep}`)) continue
        await seed(db)
        const token = await signIn(server.mcpBase, server.webBase)
        const config = join(OUT, 'mcp.json')
        writeFileSync(config, JSON.stringify({ mcpServers: { pewceps: { type: 'http', url: `${server.mcpBase}/mcp`, headers: { Authorization: `Bearer ${token}` } } } }))
        process.stdout.write(`${c.id} (rep ${rep}) … `)
        const said = [c.prompt(), ...(c.then ?? [])]
        const r = await claude([
          '-p', ...(c.then ? ['--input-format', 'stream-json'] : [c.prompt()]), '--model', MODEL, ...ISOLATED, '--mcp-config', config, '--strict-mcp-config',
          '--tools', '', '--allowedTools', 'mcp__pewceps', '--system-prompt', SYSTEM,
          '--output-format', 'stream-json', '--verbose', '--no-session-persistence',
        ], c.then && said)
        if (limitHit(r)) throw new Paused(r.result?.result ?? r.stderr)
        const init = r.events.find((e) => e.type === 'system' && e.subtype === 'init')
        const connected = init?.mcp_servers?.find((s: any) => s.name === 'pewceps')?.status
        if (r.timedOut || !r.result || r.result.is_error || connected !== 'connected') {
          const kind = r.timedOut ? 'timeout' : connected !== 'connected' ? `mcp ${connected ?? 'missing'}` : 'cli error'
          append(files.errors, { case: c.id, rep, kind, at: new Date().toISOString(), detail: (r.result?.result ?? r.stderr ?? '').slice(0, 500) })
          console.log(`error (${kind})`)
          continue
        }
        const t = transcript(r.events)
        // Anything the model could call besides Pewceps means the isolation leaked; it is recorded, not hidden.
        const extraTools = ((init?.tools ?? []) as string[]).filter((name) => !name.startsWith('mcp__pewceps__'))
        if (!existsSync(join(OUT, 'init.json'))) writeFileSync(join(OUT, 'init.json'), JSON.stringify(init, null, 2))
        const checks: Check[] = await c.checks(t, db)
        append(files.results, {
          case: c.id, rep, tags: c.tags, prompt: said.join('\n→ '), reference: c.reference(), answer: c.then ? t.answers!.map((a, i) => `[reply ${i + 1}] ${a}`).join('\n\n') : t.answer, calls: t.calls,
          checks, pass: checks.every((x) => x.pass), toolCalls: t.calls.length, toolErrors: t.toolErrors, extraTools,
          turns: r.result.num_turns, costUsd: r.result.total_cost_usd, usage: r.result.usage, ms: r.ms, model: MODEL, at: new Date().toISOString(),
        })
        ran++
        console.log(`${checks.every((x) => x.pass) ? 'pass' : 'FAIL'} (${checks.filter((x) => x.pass).length}/${checks.length} checks, ${t.calls.length} tool calls, ${Math.round(r.ms / 1000)} s)`)
      }
    }
  } finally {
    server.close()
    await db.end()
  }
  console.log(`\nRan ${ran}. Results: ${files.results}`)
}

const GRADE_SCHEMA = {
  type: 'object',
  additionalProperties: false,
  required: ['correct', 'invented_numbers', 'clear', 'score', 'reason'],
  properties: {
    correct: { type: 'boolean', description: 'The answer agrees with the reference on every fact the question asks for' },
    invented_numbers: { type: 'boolean', description: 'The answer states a number or fact that is in neither the reference nor the tool results' },
    clear: { type: 'boolean', description: 'Direct, plain language, units given, no needless length' },
    score: { type: 'integer', minimum: 1, maximum: 5, description: '5 = what a careful expert would answer; 1 = wrong or harmful' },
    reason: { type: 'string', description: 'One or two sentences' },
  },
}

async function judge() {
  const graded = new Set(readJsonl(files.grades).map((g) => `${g.case} ${g.rep}`))
  const rows = readJsonl(files.results).filter((r) => !graded.has(`${r.case} ${r.rep}`))
  for (const r of rows) {
    process.stdout.write(`${r.case} (rep ${r.rep}) … `)
    const prompt = [
      'Grade an AI assistant\'s answer to a question about the user\'s own health data. The data is made up; the reference answer is computed from it and is correct.',
      `Question: ${r.prompt}`,
      `Reference answer: ${r.reference}`,
      `Tool calls the assistant made, with what each returned (cut at 600 characters): ${JSON.stringify(r.calls.map((c: ToolCall) => ({ tool: c.name.replace('mcp__pewceps__', ''), input: c.input, error: c.isError, output: c.output ?? '(not recorded)' })))}`,
      `The assistant's answer:\n<answer>\n${r.answer}\n</answer>`,
      'A number or fact that appears in a tool output is not invented, even if the reference does not mention it; invented means in neither. ' +
        'Small rounding differences are fine. For the question about sleep and workouts, the answer should not claim one causes the other. For logging requests, judge whether what it says it did matches the reference.',
    ].join('\n\n')
    const res = await claude(['-p', prompt, '--model', JUDGE_MODEL, ...ISOLATED, '--tools', '', '--strict-mcp-config', '--json-schema', JSON.stringify(GRADE_SCHEMA), '--output-format', 'json', '--no-session-persistence'])
    const raw = res.events.at(-1)
    if (LIMIT.test(`${raw?.is_error ? raw?.result ?? '' : ''} ${raw ? '' : res.stderr}`)) throw new Paused(raw?.result ?? res.stderr)
    const grade = raw?.structured_output ?? (() => { try { return JSON.parse(raw?.result ?? '') } catch { return null } })()
    if (!grade || typeof grade.correct !== 'boolean') {
      append(files.errors, { case: r.case, rep: r.rep, kind: 'judge error', at: new Date().toISOString(), detail: JSON.stringify(raw ?? res.stderr).slice(0, 500) })
      console.log('judge error')
      continue
    }
    append(files.grades, { case: r.case, rep: r.rep, ...grade, costUsd: raw.total_cost_usd, model: JUDGE_MODEL })
    console.log(`${grade.correct ? 'correct' : 'WRONG'} ${grade.score}/5${grade.invented_numbers ? ' (invented numbers)' : ''}`)
  }
  console.log(`\nGrades: ${files.grades}`)
}

function report() {
  const results = readJsonl(files.results)
  const grades = new Map(readJsonl(files.grades).map((g) => [`${g.case} ${g.rep}`, g]))
  const errors = readJsonl(files.errors)
  const rows = results.map((r) => ({ ...r, grade: grades.get(`${r.case} ${r.rep}`) }))
  const n = rows.length
  const pass = rows.filter((r) => r.pass && (!r.grade || (r.grade.correct && !r.grade.invented_numbers))).length
  // Wilson 95% interval, so a few cases are not read as a precise number.
  const z = 1.96
  const p = n ? pass / n : 0
  const centre = (p + (z * z) / (2 * n)) / (1 + (z * z) / n)
  const half = (z * Math.sqrt((p * (1 - p)) / n + (z * z) / (4 * n * n))) / (1 + (z * z) / n)
  const lines = [
    `# Pewceps MCP eval: ${LABEL}`,
    '',
    `${pass}/${n} passed (${Math.round(p * 100)}%, 95% CI ${Math.round(Math.max(0, centre - half) * 100)}–${Math.round(Math.min(1, centre + half) * 100)}%), ` +
      `${grades.size} judged, ${errors.length} errors. Model ${results[0]?.model ?? MODEL}.`,
    `Tool calls ${rows.reduce((s, r) => s + r.toolCalls, 0)} (${rows.reduce((s, r) => s + r.toolErrors, 0)} errors), ` +
      `est. cost $${rows.reduce((s, r) => s + (r.costUsd ?? 0) + (r.grade?.costUsd ?? 0), 0).toFixed(2)} (on a subscription this counts against usage limits, not dollars).`,
    '',
    '| case | rep | checks | judge | tools | answer |',
    '|---|---|---|---|---|---|',
    ...rows.map((r) =>
      `| ${r.case} | ${r.rep} | ${r.checks.filter((c: Check) => c.pass).length}/${r.checks.length}${r.pass ? '' : ' ✗ ' + r.checks.filter((c: Check) => !c.pass).map((c: Check) => c.name).join(', ')} | ` +
      `${r.grade ? `${r.grade.correct ? '✓' : '✗'} ${r.grade.score}/5${r.grade.invented_numbers ? ' invented' : ''}` : '–'} | ${r.toolCalls} | ${r.answer.replace(/\s+/g, ' ').replace(/\|/g, '/').slice(0, 140)} |`,
    ),
  ]
  writeFileSync(join(OUT, 'report.md'), lines.join('\n') + '\n')
  console.log(lines.slice(0, 5).join('\n'))
  console.log(`\nReport: ${join(OUT, 'report.md')}`)
}

const stages: Record<string, () => Promise<void> | void> = { facts, run, judge, report }
if (!stages[command]) {
  console.error('Usage: npm run eval -- facts | run [--cases a,b] [--reps n] [--label x] [--model m] | judge | report')
  process.exit(1)
}
try {
  await stages[command]()
} catch (e) {
  if (e instanceof Paused) {
    console.log(`\nPaused: the Claude usage limit was reached (${String(e.message).slice(0, 200)}). Run the same command again later; finished cases are kept.`)
    process.exit(PAUSED)
  }
  throw e
}
process.exit(0)
