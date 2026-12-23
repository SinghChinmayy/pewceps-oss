/**
 * The AI helper: asks the Pewceps server for AI jobs, runs them with the signed-in Claude CLI on this Mac, and sends the
 * answer back. The server builds the prompt and checks the answer; this only carries them. No dependencies, and nothing
 * from src/: it runs directly with Node's type stripping, so only erasable TypeScript is used.
 *
 * Only the system text, the prompt and the schema come from the server. The CLI gets a fixed argument list, no tools, a
 * fresh empty folder, and only the few environment variables it needs (so no API key: it uses the CLI's own sign-in).
 * Prompts and answers hold health data, so they are never logged and never sent anywhere but to the CLI and the server.
 */
import { spawn } from 'node:child_process'
import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export interface Job { id: string; claim: string; system: string; prompt: string; schema: unknown }
export type ErrorKind = 'not_installed' | 'not_signed_in' | 'usage_limit' | 'timeout' | 'too_big' | 'stopped' | 'general'
export type Outcome = { ok: true; output: Record<string, unknown> } | { ok: false; kind: ErrorKind; message: string }

/** What the person is told. Plain, one line, no raw output. */
export const MESSAGES: Record<ErrorKind, string> = {
  not_installed: 'Claude is not installed on this Mac. Install Claude Code, then try again.',
  not_signed_in: 'Claude on this Mac is not signed in. Open Terminal, run claude and sign in.',
  usage_limit: 'Claude has reached its usage limit. Try again later.',
  timeout: 'Claude took too long to answer. Try again.',
  too_big: 'Claude gave an answer that was too long. Try again.',
  stopped: 'The AI helper was stopped.',
  general: 'Claude could not finish this. Try again.',
}

export const TIMEOUT_MS = 5 * 60_000
export const KILL_AFTER_MS = 5_000
export const MAX_OUTPUT = 2 * 1024 * 1024
/** The only variables the CLI gets. */
export const ENV_KEYS = ['HOME', 'USER', 'LOGNAME', 'PATH', 'LANG', 'TMPDIR']

/** The CLI's arguments. Fixed apart from the two texts: no tools, no settings, no saved session, one JSON answer. */
export const claudeArgs = (system: string, schema: unknown): string[] => [
  '-p', '--model', 'sonnet', '--tools', '', '--strict-mcp-config', '--setting-sources', '', '--no-session-persistence',
  '--output-format', 'json', '--system-prompt', system, '--json-schema', JSON.stringify(schema),
]

export const claudeEnv = (env: Record<string, string | undefined>): Record<string, string> =>
  Object.fromEntries(ENV_KEYS.flatMap((k) => (env[k] === undefined ? [] : [[k, env[k]]])))

const SIGNED_OUT = /not logged in|please run \/login|invalid api key|authentication|oauth|credentials|sign in|log in/i
const LIMIT = /usage limit|limit reached|rate limit|quota|too many requests|\b429\b/i

/** What a failed run was about, from the CLI's own words (read here, never sent on). */
export const classify = (text: string): ErrorKind => (SIGNED_OUT.test(text) ? 'not_signed_in' : LIMIT.test(text) ? 'usage_limit' : 'general')

const fail = (kind: ErrorKind): Outcome => ({ ok: false, kind, message: MESSAGES[kind] })
const isObject = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v)

/** Success is exit 0, no error flag, and an object as structured output. */
export function parseRun(code: number | null, stdout: string, stderr: string): Outcome {
  let json: unknown = null
  try {
    json = JSON.parse(stdout)
  } catch {
    json = null
  }
  const said = isObject(json) && typeof json.result === 'string' ? json.result : ''
  if (code === 0 && isObject(json) && json.is_error !== true && isObject(json.structured_output)) return { ok: true, output: json.structured_output }
  return fail(classify(`${said}\n${stderr}`))
}

export interface RunOptions {
  claude: string
  env: Record<string, string | undefined>
  signal: AbortSignal
  timeoutMs?: number
  killAfterMs?: number
  maxBytes?: number
}

/** Runs one job in a fresh empty folder, which is removed afterwards. */
export async function runClaude(job: Pick<Job, 'system' | 'prompt' | 'schema'>, o: RunOptions): Promise<Outcome> {
  const cwd = await mkdtemp(join(tmpdir(), 'pewceps-ai-'))
  try {
    return await run(job, cwd, o)
  } finally {
    await rm(cwd, { recursive: true, force: true })
  }
}

function run(job: Pick<Job, 'system' | 'prompt' | 'schema'>, cwd: string, o: RunOptions): Promise<Outcome> {
  const { timeoutMs = TIMEOUT_MS, killAfterMs = KILL_AFTER_MS, maxBytes = MAX_OUTPUT } = o
  return new Promise((resolve) => {
    const child = spawn(o.claude, claudeArgs(job.system, job.schema), { cwd, env: claudeEnv(o.env), stdio: ['pipe', 'pipe', 'pipe'] })
    const out: Buffer[] = []
    let size = 0
    let stderr = ''
    // Set when this code stopped the process: the result is then that reason, whatever the process printed.
    let stoppedFor: ErrorKind | null = null
    let timers: NodeJS.Timeout[] = []
    const end = (outcome: Outcome) => {
      for (const t of timers) clearTimeout(t)
      timers = []
      o.signal.removeEventListener('abort', onAbort)
      resolve(outcome)
    }
    // Asks the process to stop, then makes sure. The result is given when it has gone.
    const stop = (kind: ErrorKind) => {
      if (stoppedFor) return
      stoppedFor = kind
      child.kill('SIGTERM')
      timers.push(setTimeout(() => child.kill('SIGKILL'), killAfterMs))
    }
    const onAbort = () => {
      child.kill('SIGKILL')
      end(fail('stopped'))
    }
    timers.push(setTimeout(() => stop('timeout'), timeoutMs))
    o.signal.addEventListener('abort', onAbort)

    // The CLI may exit without reading the prompt: that is the exit's business, not a crash here.
    child.stdin.on('error', () => {})
    child.stdin.end(job.prompt)
    child.stdout.on('data', (chunk: Buffer) => {
      size += chunk.length
      if (size > maxBytes) stop('too_big')
      else out.push(chunk)
    })
    child.stderr.on('data', (chunk: Buffer) => {
      stderr = (stderr + chunk.toString()).slice(0, 8192)
    })
    child.on('error', (e: NodeJS.ErrnoException) => end(fail(e.code === 'ENOENT' ? 'not_installed' : 'general')))
    child.on('exit', () => {
      if (stoppedFor) end(fail(stoppedFor))
    })
    child.on('close', (code) => {
      if (!stoppedFor) end(parseRun(code, Buffer.concat(out).toString(), stderr))
    })
  })
}

// ---- Talking to the server ----

/** Plain http only to this Mac: anywhere else the prompts and plans would cross the network unprotected. */
export function checkedUrl(url: string): string {
  const u = URL.parse(url)
  if (!u || (u.protocol !== 'http:' && u.protocol !== 'https:')) throw new Error(`PEWCEPS_URL is not a web address: ${url}`)
  const loopback = u.hostname === 'localhost' || u.hostname === '[::1]' || /^127(\.\d{1,3}){3}$/.test(u.hostname)
  if (u.protocol === 'http:' && !loopback) throw new Error('PEWCEPS_URL uses plain http to another host. Use https, or an address on this Mac.')
  return u.origin
}

async function post(base: string, path: string, body: unknown, signal: AbortSignal, timeoutMs: number): Promise<any> {
  const res = await fetch(base + path, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body),
    signal: AbortSignal.any([signal, AbortSignal.timeout(timeoutMs)]),
  })
  if (!res.ok) throw new Error(`The server answered ${res.status}`)
  return res.json()
}

/** The job in a claim answer, or null; anything else is a server that is not behaving. */
function readJob(body: unknown): Job | null {
  const job = isObject(body) ? body.job : undefined
  if (job === null) return null
  if (!isObject(job) || typeof job.id !== 'string' || typeof job.claim !== 'string' || typeof job.system !== 'string' || typeof job.prompt !== 'string') throw new Error('The server sent a job this helper does not understand')
  return { id: job.id, claim: job.claim, system: job.system, prompt: job.prompt, schema: job.schema }
}

/** Resolves after `ms`, or at once when the signal fires (it is not called once the signal has fired). */
const sleep = (ms: number, signal: AbortSignal) =>
  new Promise<void>((resolve) => {
    const done = () => {
      clearTimeout(timer)
      signal.removeEventListener('abort', done)
      resolve()
    }
    const timer = setTimeout(done, ms)
    signal.addEventListener('abort', done)
  })

export interface HelperOptions extends Omit<RunOptions, 'signal'> {
  url: string
  provider: string
  signal: AbortSignal
  log: (line: string) => void
  /** Wait between tries while the server is away: first and longest. */
  retryMs?: [number, number]
  /** How long a claim may take to answer (the server waits up to 20 s for a job). */
  claimTimeoutMs?: number
}

/** Claims, runs and answers jobs until the signal fires. Never throws once the address is accepted. */
export async function runHelper(o: HelperOptions): Promise<void> {
  const base = checkedUrl(o.url)
  const [first, longest] = o.retryMs ?? [2_000, 30_000]
  let away = false
  let wait = first
  const lost = async () => {
    // Stopping on purpose is not the server's fault.
    if (o.signal.aborted) return
    // Said once, so a server that is down for a night does not fill the log.
    if (!away) o.log('The Pewceps server is not answering. Trying again quietly.')
    away = true
    await sleep(wait, o.signal)
    wait = Math.min(wait * 2, longest)
  }
  const back = () => {
    if (away) o.log('The Pewceps server is back.')
    away = false
    wait = first
  }

  while (!o.signal.aborted) {
    let job: Job | null
    try {
      job = readJob(await post(base, '/api/ai/claim', { provider: o.provider }, o.signal, o.claimTimeoutMs ?? 60_000))
    } catch {
      await lost()
      continue
    }
    back()
    if (!job) continue

    const started = Date.now()
    const outcome = await runClaude(job, o)
    o.log(`Job ${job.id}: ${outcome.ok ? 'done' : outcome.kind} after ${Math.round((Date.now() - started) / 1000)} s`)
    if (o.signal.aborted) break
    try {
      await post(base, `/api/ai/jobs/${job.id}/result`, { claim: job.claim, ...(outcome.ok ? { output: outcome.output } : { error: outcome.message }) }, o.signal, 30_000)
    } catch {
      // The server keeps the job as running until its time is up, then offers it again.
      await lost()
    }
  }
}
