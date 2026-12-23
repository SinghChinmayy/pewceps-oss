import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { chmod, cp, mkdir, mkdtemp, realpath, rm, symlink, writeFile } from 'node:fs/promises'
import { existsSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { after, before, describe, test } from 'node:test'

const SCRIPT = join(import.meta.dirname, '..', 'scripts', 'ai-helper.sh')
const HELPER = join(import.meta.dirname, '..', 'helper')

let root: string
before(async () => {
  root = await mkdtemp(join(tmpdir(), 'helper-script-'))
})
after(() => rm(root, { recursive: true, force: true }))

/** A copy of the server folder's script and helper where `home` is the person's home, with node and a stand-in claude on PATH. */
async function setup(name: string, where = 'checkout') {
  const home = join(root, name)
  const server = join(home, where, 'server')
  await mkdir(join(server, 'scripts'), { recursive: true })
  await cp(SCRIPT, join(server, 'scripts', 'ai-helper.sh'))
  await cp(HELPER, join(server, 'helper'), { recursive: true })
  const bin = join(home, 'bin')
  await mkdir(bin, { recursive: true })
  await symlink(process.execPath, join(bin, 'node'))
  const claude = join(bin, 'claude')
  await writeFile(claude, '#!/bin/sh\n')
  await chmod(claude, 0o755)
  const agents = join(home, 'agents')
  const run = (action: string, env: Record<string, string | undefined> = {}) => {
    const r = spawnSync('bash', [join(server, 'scripts', 'ai-helper.sh'), action], {
      env: { HOME: home, PATH: `${bin}:/usr/bin:/bin`, PEWCEPS_AGENT_DIR: agents, ...env } as Record<string, string>,
      encoding: 'utf8',
    })
    return { code: r.status, out: r.stdout, err: r.stderr }
  }
  return { home, server, bin, claude, agents, plist: join(agents, 'com.pewceps.ai-helper.plist'), run }
}

const plutil = (args: string[]) => spawnSync('plutil', args, { encoding: 'utf8' })

describe('ai-helper.sh', () => {
  test('is valid bash', () => {
    const r = spawnSync('bash', ['-n', SCRIPT], { encoding: 'utf8' })
    assert.equal(r.status, 0, r.stderr)
  })

  test('install writes a valid plist with the service settings and absolute paths, and loads nothing', async () => {
    const s = await setup('ok')
    const r = s.run('install')
    assert.equal(r.code, 0, r.err)
    assert.match(r.out, /not loaded/)
    assert.equal(plutil(['-lint', s.plist]).status, 0)
    const get = (key: string) => plutil(['-extract', key, 'raw', '-o', '-', s.plist]).stdout.trim()
    assert.equal(get('Label'), 'com.pewceps.ai-helper')
    assert.equal(get('RunAtLoad'), 'true')
    assert.equal(get('KeepAlive'), 'true')
    assert.equal(get('ThrottleInterval'), '30')
    assert.equal(get('ProgramArguments.0'), join(s.bin, 'node'))
    assert.equal(get('ProgramArguments.1'), join(await realpath(s.server), 'helper', 'main.ts'))
    assert.equal(get('EnvironmentVariables.PEWCEPS_CLAUDE'), s.claude)
    assert.equal(get('EnvironmentVariables.PEWCEPS_URL'), 'http://127.0.0.1:8787')
    assert.match(get('EnvironmentVariables.PATH'), new RegExp(`^${s.bin}:`))
    assert.equal(get('StandardOutPath'), join(s.home, 'Library/Logs/pewceps-ai-helper.log'))
    assert.equal(get('StandardErrorPath'), get('StandardOutPath'))
    // Running it again replaces the file.
    assert.equal(s.run('install', { PEWCEPS_URL: 'https://pewceps.example.com' }).code, 0)
    assert.equal(plutil(['-extract', 'EnvironmentVariables.PEWCEPS_URL', 'raw', '-o', '-', s.plist]).stdout.trim(), 'https://pewceps.example.com')
  })

  test('paths with markup characters are escaped', async () => {
    const s = await setup('a&b<c>')
    const custom = join(s.bin, 'claude & <co>')
    await writeFile(custom, '#!/bin/sh\n')
    await chmod(custom, 0o755)
    const r = s.run('install', { PEWCEPS_CLAUDE: custom })
    assert.equal(r.code, 0, r.err)
    assert.equal(plutil(['-lint', s.plist]).status, 0)
    assert.equal(plutil(['-extract', 'EnvironmentVariables.PEWCEPS_CLAUDE', 'raw', '-o', '-', s.plist]).stdout.trim(), custom)
  })

  test('refuses to install from a worktree', async () => {
    const s = await setup('wt', '.t3/worktrees/pewceps/feat-x')
    const r = s.run('install')
    assert.equal(r.code, 1)
    assert.match(r.err, /not from a worktree/)
    assert.ok(!existsSync(s.plist))
  })

  test('refuses without node 24, without node, or without claude', async () => {
    const old = await setup('old-node')
    await rm(join(old.bin, 'node'))
    await writeFile(join(old.bin, 'node'), '#!/bin/sh\necho 20\n')
    await chmod(join(old.bin, 'node'), 0o755)
    let r = old.run('install')
    assert.deepEqual([r.code, /Node 24 or newer is needed \(found 20/.test(r.err)], [1, true])

    const none = await setup('no-node')
    await rm(join(none.bin, 'node'))
    r = none.run('install')
    assert.deepEqual([r.code, /node was not found/.test(r.err)], [1, true])

    const bare = await setup('no-claude')
    await rm(bare.claude)
    r = bare.run('install')
    assert.deepEqual([r.code, /claude was not found/.test(r.err)], [1, true])
    r = bare.run('install', { PEWCEPS_CLAUDE: join(bare.bin, 'nothing-here') })
    assert.equal(r.code, 1)
    assert.ok(!existsSync(bare.plist))
  })

  test('status and uninstall, and an unknown action', async () => {
    const s = await setup('life')
    assert.match(s.run('status').out, /Not installed\.\nLoaded: no/)
    s.run('install')
    await mkdir(join(s.home, 'Library/Logs'), { recursive: true })
    await writeFile(join(s.home, 'Library/Logs/pewceps-ai-helper.log'), 'line one\nline two\n')
    const status = s.run('status').out
    assert.match(status, /Installed: .*com\.pewceps\.ai-helper\.plist\nLoaded: no\nLast lines of .*\nline one\nline two/)
    assert.match(s.run('uninstall').out, /Removed\./)
    assert.ok(!existsSync(s.plist))
    assert.equal(s.run('uninstall').code, 0, 'removing what is not there is fine')
    const bad = s.run('start')
    assert.deepEqual([bad.code, /usage: ai-helper.sh install\|uninstall\|status/.test(bad.err)], [1, true])
    assert.equal(s.run('').code, 1)
  })
})
