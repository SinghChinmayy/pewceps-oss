import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { chmod, mkdtemp, readdir, readFile, rm, writeFile } from 'node:fs/promises'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { after, afterEach, before, beforeEach, describe, test } from 'node:test'
import { claudeArgs, checkedUrl, claudeEnv, classify, ENV_KEYS, MESSAGES, runClaude, runHelper, type ErrorKind } from '../helper/ai-helper.ts'
import { claimJob, forgetHelper } from '../src/workouts/ai-jobs.js'
import { goodAnswer, seedExercises, seedHistory, setPreferences } from './draft-helpers.js'
import { harness } from './helpers.js'

let dir: string
before(async () => {
  dir = await mkdtemp(join(tmpdir(), 'helper-test-'))
})
after(() => rm(dir, { recursive: true, force: true }))

let n = 0
/** A stand-in for the claude command. The body is a bash script; $REC is a folder it may write notes into. */
async function fake(body: string) {
  const rec = join(dir, `rec-${++n}`)
  const path = join(dir, `claude-${n}`)
  await writeFile(path, `#!/bin/bash\nREC="${rec}"\nmkdir -p "$REC"\n${body}\n`)
  await chmod(path, 0o755)
  return { path, rec, read: (name: string) => readFile(join(rec, name), 'utf8') }
}
const OK = (extra = '') => `${extra}\ncat > /dev/null\nprintf '%s' '{"type":"result","is_error":false,"result":"done","structured_output":{"plan":{"title":"T"},"reason":"R"}}'`

const JOB = { system: 'the rules', prompt: 'the data', schema: { type: 'object', properties: { a: { type: 'string' } } } }
const run = (claude: string, extra: Partial<Parameters<typeof runClaude>[1]> = {}, job = JOB) =>
  runClaude(job, { claude, env: { HOME: dir, PATH: process.env.PATH }, signal: new AbortController().signal, ...extra })
const alive = (pid: number) => {
  try {
    process.kill(pid, 0)
    return true
  } catch {
    return false
  }
}
const until = async (check: () => boolean | Promise<boolean>, ms = 3000) => {
  for (const start = Date.now(); Date.now() - start < ms; ) {
    if (await check()) return true
    await new Promise((r) => setTimeout(r, 20))
  }
  return false
}

describe('running the CLI', () => {
  test('the argument list is exactly the fixed one, the prompt goes in on stdin, and only the three texts come from the job', async () => {
    const c = await fake(`printf '%s\\0' "$@" > "$REC/args"\ncat > "$REC/stdin"\nprintf '%s' '{"is_error":false,"result":"x","structured_output":{"ok":1}}'`)
    const r = await run(c.path)
    assert.deepEqual(r, { ok: true, output: { ok: 1 } })
    const args = (await c.read('args')).split('\0').slice(0, -1)
    assert.deepEqual(args, ['-p', '--model', 'sonnet', '--tools', '', '--strict-mcp-config', '--setting-sources', '', '--no-session-persistence', '--output-format', 'json', '--system-prompt', 'the rules', '--json-schema', JSON.stringify(JOB.schema)])
    assert.deepEqual(claudeArgs('s', { x: 1 }).slice(-4), ['--system-prompt', 's', '--json-schema', '{"x":1}'])
    assert.equal(await c.read('stdin'), 'the data')
  })

  test('the environment is only what the CLI needs, so an API key never reaches it', async () => {
    const c = await fake(`env > "$REC/env"\n${OK()}`)
    process.env.ANTHROPIC_API_KEY = 'sk-secret'
    try {
      await run(c.path, { env: { ...process.env, HOME: '/home/x', USER: 'u', LOGNAME: 'l', PATH: process.env.PATH, LANG: 'en_GB.UTF-8', TMPDIR: '/tmp/x', SECRET: 'no' } })
    } finally {
      delete process.env.ANTHROPIC_API_KEY
    }
    const names = (await c.read('env')).split('\n').filter(Boolean).map((l) => l.split('=')[0])
    // bash adds a few of its own, and Node adds its coverage folder to every child while coverage is measured.
    assert.deepEqual(names.filter((k) => !['PWD', 'SHLVL', '_', 'OLDPWD', 'NODE_V8_COVERAGE'].includes(k)).sort(), [...ENV_KEYS].sort())
    assert.ok(!(await c.read('env')).includes('sk-secret'))
    assert.deepEqual(claudeEnv({ HOME: 'h', PATH: undefined, OTHER: 'x' }), { HOME: 'h' })
  })

  test('it runs in a fresh empty folder that is removed afterwards', async () => {
    const c = await fake(`pwd -P > "$REC/cwd"\nls -A | wc -l > "$REC/count"\n${OK()}`)
    const before = (await readdir(tmpdir())).filter((f) => f.startsWith('pewceps-ai-'))
    await run(c.path)
    const cwd = (await c.read('cwd')).trim()
    assert.match(cwd, /pewceps-ai-/)
    assert.equal((await c.read('count')).trim(), '0')
    await assert.rejects(readdir(cwd))
    assert.deepEqual((await readdir(tmpdir())).filter((f) => f.startsWith('pewceps-ai-')), before)
  })

  test('each failure becomes one short plain message, and nothing the CLI printed is passed on', async () => {
    const cases: [string, string, ErrorKind][] = [
      ['an error flag with a login hint', `cat > /dev/null\nprintf '%s' '{"is_error":true,"result":"Invalid API key · Please run /login SECRET-HEALTH-DATA"}'\nexit 1`, 'not_signed_in'],
      ['a login hint on stderr only', `cat > /dev/null\necho 'Not logged in SECRET-HEALTH-DATA' >&2\nexit 1`, 'not_signed_in'],
      ['the usage limit', `cat > /dev/null\nprintf '%s' '{"is_error":true,"result":"Claude AI usage limit reached|1700000000 SECRET-HEALTH-DATA"}'\nexit 1`, 'usage_limit'],
      ['an error flag with exit 0', `cat > /dev/null\nprintf '%s' '{"is_error":true,"result":"boom SECRET-HEALTH-DATA","structured_output":{"a":1}}'`, 'general'],
      ['a crash with words on stderr', `cat > /dev/null\necho 'SECRET-HEALTH-DATA' >&2\nexit 3`, 'general'],
      ['output that is not JSON', `cat > /dev/null\necho 'SECRET-HEALTH-DATA'`, 'general'],
      ['a list instead of an object', `cat > /dev/null\nprintf '%s' '{"is_error":false,"structured_output":[1]}'`, 'general'],
      ['no structured output', `cat > /dev/null\nprintf '%s' '{"is_error":false,"result":"SECRET-HEALTH-DATA"}'`, 'general'],
      ['a good answer but a bad exit', `cat > /dev/null\nprintf '%s' '{"is_error":false,"structured_output":{"a":1}}'\nexit 2`, 'general'],
    ]
    for (const [name, body, kind] of cases) {
      const r = await run((await fake(body)).path)
      assert.equal(r.ok, false, name)
      if (!r.ok) {
        assert.deepEqual([r.kind, r.message], [kind, MESSAGES[kind]], name)
        assert.ok(!r.message.includes('SECRET'), name)
      }
    }
    assert.equal(MESSAGES.not_signed_in, 'Claude on this Mac is not signed in. Open Terminal, run claude and sign in.')
    assert.equal(classify('fine'), 'general')
  })

  test('a CLI that is not there, or cannot be started', async () => {
    const missing = await run(join(dir, 'no-such-claude'))
    assert.deepEqual(missing, { ok: false, kind: 'not_installed', message: MESSAGES.not_installed })
    const plain = join(dir, 'not-executable')
    await writeFile(plain, '#!/bin/bash\n')
    await chmod(plain, 0o644)
    assert.deepEqual(await run(plain), { ok: false, kind: 'general', message: MESSAGES.general })
  })

  test('a CLI that exits without reading a large prompt is a failure, not a crash', async () => {
    const c = await fake('exit 1')
    const r = await run(c.path, {}, { ...JOB, prompt: 'x'.repeat(8_000_000) })
    assert.equal(r.ok, false)
  })

  test('output over the limit stops the CLI, also when it keeps writing', async () => {
    // It ignores the request to stop and writes more, so the second chunk arrives after the stop.
    const c = await fake(`trap '' TERM\necho $$ > "$REC/pid"\ncat > /dev/null\nhead -c 5000 /dev/zero | tr '\\0' 'a'\nsleep 0.3\nhead -c 5000 /dev/zero | tr '\\0' 'a'\nsleep 30`)
    const r = await run(c.path, { maxBytes: 1000, killAfterMs: 500 })
    assert.deepEqual(r, { ok: false, kind: 'too_big', message: MESSAGES.too_big })
    assert.ok(await until(async () => !alive(Number((await c.read('pid')).trim()))))
  })

  test('a CLI that takes too long is stopped, and one that ignores the request is killed', async () => {
    const slow = await fake(`echo $$ > "$REC/pid"\nexec sleep 30`)
    const started = Date.now()
    // A new script can take a moment to start on a Mac, so the limit is not tiny.
    assert.deepEqual(await run(slow.path, { timeoutMs: 1500 }), { ok: false, kind: 'timeout', message: MESSAGES.timeout })
    assert.ok(Date.now() - started < 5000)
    assert.ok(await until(async () => !alive(Number((await slow.read('pid')).trim()))))

    const stubborn = await fake(`trap '' TERM\necho $$ > "$REC/pid"\nwhile true; do sleep 0.05; done`)
    assert.deepEqual(await run(stubborn.path, { timeoutMs: 1500, killAfterMs: 150 }), { ok: false, kind: 'timeout', message: MESSAGES.timeout })
    assert.ok(await until(async () => !alive(Number((await stubborn.read('pid')).trim()))))
  })

  test('stopping the helper kills the CLI at once', async () => {
    const slow = await fake(`echo $$ > "$REC/pid"\nexec sleep 30`)
    const stop = new AbortController()
    const running = run(slow.path, { signal: stop.signal })
    assert.ok(await until(() => readFile(join(slow.rec, 'pid')).then(() => true, () => false)))
    stop.abort()
    assert.deepEqual(await running, { ok: false, kind: 'stopped', message: MESSAGES.stopped })
    assert.ok(await until(async () => !alive(Number((await slow.read('pid')).trim()))))
  })
})

describe('the address', () => {
  test('plain http is only for this Mac', () => {
    for (const ok of ['http://127.0.0.1:8787', 'http://localhost:8787/', 'http://[::1]:8787', 'http://127.1.2.3', 'https://pewceps.example.com/x']) assert.doesNotThrow(() => checkedUrl(ok), ok)
    assert.equal(checkedUrl('http://127.0.0.1:8787/some/path'), 'http://127.0.0.1:8787')
    for (const bad of ['http://192.168.1.5:8787', 'http://pewceps.example.com', 'http://100.64.0.1:8787', 'ftp://127.0.0.1', 'not a url', '']) assert.throws(() => checkedUrl(bad), Error, bad)
    assert.throws(() => checkedUrl('http://192.168.1.5'), /plain http to another host/)
  })
})

/** A stand-in for the Pewceps server: `claims` answers each claim in turn (then waits), results are recorded. */
function fakeServer(claims: (n: number) => unknown, onResult?: (body: any) => number) {
  const state = { claims: 0, results: [] as any[], open: new Set<import('node:http').ServerResponse>() }
  const server: Server = createServer((req, res) => {
    let body = ''
    req.on('data', (c) => (body += c))
    req.on('end', () => {
      if (req.url === '/api/ai/claim') {
        const answer = claims(++state.claims)
        if (answer === 'hold') {
          state.open.add(res)
          res.on('close', () => state.open.delete(res))
          return
        }
        if (typeof answer === 'number') return void res.writeHead(answer).end('{}')
        return void res.writeHead(200, { 'content-type': 'application/json' }).end(JSON.stringify(answer))
      }
      const parsed = JSON.parse(body)
      state.results.push({ url: req.url, ...parsed })
      res.writeHead(onResult?.(parsed) ?? 200, { 'content-type': 'application/json' }).end('{"accepted":true}')
    })
  })
  const start = (port = 0) => new Promise<string>((r) => server.listen(port, '127.0.0.1', () => r(`http://127.0.0.1:${(server.address() as AddressInfo).port}`)))
  const stop = () => {
    server.closeAllConnections()
    return new Promise<void>((r) => server.close(() => r()))
  }
  return { state, start, stop }
}
const job = (id = 'job-1') => ({ job: { id, claim: `claim-${id}`, ...JOB } })

describe('the loop', () => {
  let stop: AbortController
  let logs: string[]
  beforeEach(() => {
    stop = new AbortController()
    logs = []
  })
  afterEach(() => stop.abort())
  const start = (url: string, claude: string, extra: object = {}) =>
    runHelper({ url, provider: 'test-helper', claude, env: { PATH: process.env.PATH }, signal: stop.signal, log: (l) => logs.push(l), retryMs: [20, 80], ...extra })

  test('claims, runs and answers jobs one after the other', async () => {
    const c = await fake(OK())
    const s = fakeServer((n) => (n <= 2 ? job(`j${n}`) : n === 3 ? { job: null } : 'hold'))
    const url = await s.start()
    // No retry times given: the real ones, which are not needed while the server answers.
    const done = start(url, c.path, { retryMs: undefined })
    assert.ok(await until(() => s.state.results.length === 2))
    assert.deepEqual(s.state.results.map((r) => [r.url, r.claim, r.output]), [
      ['/api/ai/jobs/j1/result', 'claim-j1', { plan: { title: 'T' }, reason: 'R' }],
      ['/api/ai/jobs/j2/result', 'claim-j2', { plan: { title: 'T' }, reason: 'R' }],
    ])
    assert.ok(await until(() => s.state.claims >= 4), 'after an empty answer it asks again')
    stop.abort()
    await done
    await s.stop()
    // Only the ids and how long it took are logged, never a prompt or an answer.
    assert.equal(logs.length, 2)
    assert.match(logs[0], /^Job j1: done after \d+ s$/)
  })

  test('a failure is sent as a plain error, and logged only by its kind', async () => {
    const c = await fake(`cat > /dev/null\necho 'SECRET-HEALTH-DATA' >&2\nprintf '%s' '{"is_error":true,"result":"Please run /login SECRET-HEALTH-DATA"}'\nexit 1`)
    const s = fakeServer((n) => (n === 1 ? job() : 'hold'))
    const done = start(await s.start(), c.path)
    assert.ok(await until(() => s.state.results.length === 1))
    stop.abort()
    await done
    await s.stop()
    assert.deepEqual(s.state.results[0], { url: '/api/ai/jobs/job-1/result', claim: 'claim-job-1', error: MESSAGES.not_signed_in })
    assert.ok(logs.every((l) => !l.includes('SECRET')))
    assert.match(logs[0], /^Job job-1: not_signed_in after \d+ s$/)
  })

  test('the server away, then back: logged once each, retried quietly', async () => {
    const c = await fake(OK())
    // Find a free port, leave it unused for a while, then serve on it.
    const probe = fakeServer(() => 'hold')
    const url = await probe.start()
    const port = Number(new URL(url).port)
    await probe.stop()
    const done = start(url, c.path, { claimTimeoutMs: 300 })
    await new Promise((r) => setTimeout(r, 400))
    assert.deepEqual(logs, ['The Pewceps server is not answering. Trying again quietly.'])
    const s = fakeServer((n) => (n === 1 ? 500 : n === 2 ? job() : 'hold'))
    await s.start(port)
    assert.ok(await until(() => s.state.results.length === 1))
    assert.deepEqual(logs.filter((l) => l.startsWith('The Pewceps')), ['The Pewceps server is not answering. Trying again quietly.', 'The Pewceps server is back.'])
    stop.abort()
    await done
    await s.stop()
  })

  test('a server that never answers, or sends something odd, counts as away', async () => {
    const c = await fake(OK())
    for (const odd of ['{}', '5', '{"job":{"id":1}}', 'not json']) {
      logs = []
      const server = createServer((_req, res) => void res.writeHead(200).end(odd))
      await new Promise<void>((r) => server.listen(0, '127.0.0.1', r))
      const local = new AbortController()
      const running = runHelper({ url: `http://127.0.0.1:${(server.address() as AddressInfo).port}`, provider: 'p', claude: c.path, env: {}, signal: local.signal, log: (l) => logs.push(l), retryMs: [20, 40] })
      assert.ok(await until(() => logs.length > 0), odd)
      local.abort()
      await running
      server.closeAllConnections()
      server.close()
      assert.deepEqual(logs, ['The Pewceps server is not answering. Trying again quietly.'], odd)
    }
    const hang = fakeServer(() => 'hold')
    const url = await hang.start()
    logs = []
    const done = start(url, c.path, { claimTimeoutMs: 50 })
    assert.ok(await until(() => logs.length > 0))
    stop.abort()
    await done
    await hang.stop()
  })

  test('an answer the server cannot take is dropped quietly and the helper goes on', async () => {
    const c = await fake(OK())
    const s = fakeServer((n) => (n === 1 ? job('a') : n === 2 ? job('b') : 'hold'), (body) => (body.claim === 'claim-a' ? 500 : 200))
    const done = start(await s.start(), c.path)
    assert.ok(await until(() => s.state.results.length === 2))
    assert.deepEqual(s.state.results.map((r) => r.url), ['/api/ai/jobs/a/result', '/api/ai/jobs/b/result'])
    assert.equal(logs.filter((l) => l.includes('not answering')).length, 1)
    stop.abort()
    await done
    await s.stop()
  })

  test('refuses plain http to another host before doing anything', async () => {
    await assert.rejects(start('http://192.168.1.9:8787', 'claude'), /plain http/)
  })

  test('stopping while a job runs kills the CLI and sends nothing', async () => {
    const c = await fake(`echo $$ > "$REC/pid"\nexec sleep 30`)
    const s = fakeServer((n) => (n === 1 ? job() : 'hold'))
    const done = start(await s.start(), c.path)
    assert.ok(await until(() => readFile(join(c.rec, 'pid')).then(() => true, () => false)))
    const began = Date.now()
    stop.abort()
    await done
    assert.ok(Date.now() - began < 2000)
    assert.ok(await until(async () => !alive(Number((await c.read('pid')).trim()))))
    assert.deepEqual(s.state.results, [])
    await s.stop()
  })
})

describe('as a program (helper/main.ts)', () => {
  const main = (env: Record<string, string>) => {
    // Node's coverage merges what a child writes into the parent's numbers by file name, and a file run as it is (here) and one run through tsx (in the tests above) cannot be merged. So the child is not measured.
    const child = spawn(process.execPath, ['helper/main.ts'], { env: { ...process.env, NODE_V8_COVERAGE: '', ...env }, stdio: ['ignore', 'pipe', 'pipe'] })
    let out = ''
    let err = ''
    child.stdout.on('data', (c) => (out += c))
    child.stderr.on('data', (c) => (err += c))
    const exited = new Promise<{ code: number | null; signal: string | null }>((r) => child.on('exit', (code, signal) => r({ code, signal })))
    return { child, exited, out: () => out, err: () => err }
  }

  test('SIGTERM while waiting for a job ends it within two seconds', async () => {
    const s = fakeServer(() => 'hold')
    const url = await s.start()
    const p = main({ PEWCEPS_URL: url })
    assert.ok(await until(() => s.state.claims === 1))
    const began = Date.now()
    p.child.kill('SIGTERM')
    const r = await p.exited
    assert.ok(Date.now() - began < 2000, `took ${Date.now() - began} ms`)
    assert.equal(r.code, 0)
    assert.match(p.out(), /AI helper started\./)
    assert.match(p.out(), /AI helper stopped\./)
    await s.stop()
  })

  test('SIGTERM while Claude is running kills Claude too', async () => {
    const c = await fake(`echo $$ > "$REC/pid"\nexec sleep 30`)
    const s = fakeServer((n) => (n === 1 ? job() : 'hold'))
    const p = main({ PEWCEPS_URL: await s.start(), PEWCEPS_CLAUDE: c.path })
    assert.ok(await until(() => readFile(join(c.rec, 'pid')).then(() => true, () => false)))
    const began = Date.now()
    p.child.kill('SIGTERM')
    await p.exited
    assert.ok(Date.now() - began < 2000)
    assert.ok(await until(async () => !alive(Number((await c.read('pid')).trim()))))
    await s.stop()
  })

  test('it will not start with plain http to another host', async () => {
    const p = main({ PEWCEPS_URL: 'http://192.168.1.9:8787' })
    const r = await p.exited
    assert.equal(r.code, 1)
    assert.match(p.err(), /plain http to another host/)
  })
})

describe('against the real server', () => {
  let h: Awaited<ReturnType<typeof harness>>
  beforeEach(async () => {
    h = await harness()
    forgetHelper()
    await seedExercises(h.db)
    await setPreferences(h.db)
    await seedHistory(h.db)
  })
  afterEach(async () => {
    await h.close()
  })

  const helperWith = async (body: string) => {
    const c = await fake(body)
    const stop = new AbortController()
    const done = runHelper({ url: h.base, provider: 'test-helper', claude: c.path, env: { PATH: process.env.PATH }, signal: stop.signal, log: () => {}, retryMs: [20, 40] })
    return { c, end: async () => (stop.abort(), done) }
  }
  const asked = async () => (await h.call('/api/workouts/draft', 'POST', { note: '' })).status
  const state = async () => (await h.get('/api/workouts/draft')) as any

  test('a draft is written, checked and shown, and the helper is seen as online', async () => {
    const answer = JSON.stringify({ is_error: false, result: 'x', structured_output: goodAnswer() })
    const helper = await helperWith(`cat > "$REC/prompt"\nprintf '%s' '${answer}'`)
    assert.equal(await asked(), 200)
    assert.ok(await until(async () => (await state()).job?.status === 'ready'))
    const v = await state()
    assert.deepEqual([v.helperOnline, v.job.plan.title, v.job.mismatches], [true, 'Steady 8 weeks', []])
    assert.match(await helper.c.read('prompt'), /^## TODAY\n/)
    await helper.end()
  })

  test('a CLI that is not signed in fails the draft with the plain message', async () => {
    const helper = await helperWith(`cat > /dev/null\necho 'Not logged in' >&2\nexit 1`)
    assert.equal(await asked(), 200)
    assert.ok(await until(async () => (await state()).job?.status === 'failed'))
    assert.equal((await state()).job.error, 'Claude on this Mac is not signed in. Open Terminal, run claude and sign in.')
    await helper.end()
  })

  test('a first answer with a problem is sent back, and the second is used', async () => {
    const bad = goodAnswer()
    bad.plan.plan_type = 'beginner' as never
    const answers = [bad, goodAnswer()].map((a) => JSON.stringify({ is_error: false, result: 'x', structured_output: a }))
    const helper = await helperWith(`cat > "$REC/in-$(date +%s%N)"\nif [ -e "$REC/second" ]; then printf '%s' '${answers[1]}'; else touch "$REC/second"; printf '%s' '${answers[0]}'; fi`)
    assert.equal(await asked(), 200)
    assert.ok(await until(async () => (await state()).job?.status === 'ready'))
    assert.equal((await state()).job.attempt, 2)
    const prompts = await Promise.all((await readdir(helper.c.rec)).filter((f) => f.startsWith('in-')).map((f) => helper.c.read(f)))
    assert.equal(prompts.length, 2)
    assert.ok(prompts.some((p) => p.includes('PROBLEMS WITH IT')))
    await helper.end()
  })

  test('a job that nobody has claimed is still waiting when the helper is away', async () => {
    assert.equal(await asked(), 200)
    const v = await state()
    assert.deepEqual([v.job.status, v.helperOnline], ['waiting', false])
    assert.ok(await claimJob(h.db, 'x'))
  })
})
