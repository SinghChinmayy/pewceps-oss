/** Starts the AI helper. Settings come from the environment: PEWCEPS_URL (default http://127.0.0.1:8787) and PEWCEPS_CLAUDE (default: claude on PATH). */
import { runHelper } from './ai-helper.ts'

const stop = new AbortController()
for (const signal of ['SIGTERM', 'SIGINT'] as const) process.once(signal, () => stop.abort())

const log = (line: string) => console.log(`${new Date().toISOString()} ${line}`)
try {
  log('AI helper started.')
  await runHelper({ url: process.env.PEWCEPS_URL ?? 'http://127.0.0.1:8787', provider: 'claude-cli', claude: process.env.PEWCEPS_CLAUDE ?? 'claude', env: process.env, signal: stop.signal, log })
  log('AI helper stopped.')
} catch (e) {
  console.error((e as Error).message)
  process.exitCode = 1
}
// Open connections must not keep it alive after a stop.
process.exit()
