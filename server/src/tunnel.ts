import { spawn, type ChildProcess } from 'node:child_process'
import { createInterface } from 'node:readline'

export type TunnelState = 'off' | 'starting' | 'connected' | 'error'

export interface TunnelStatus {
  state: TunnelState
  /** Open connections to Cloudflare's edge; cloudflared normally keeps 4. */
  connections: number
  connectedSince: string | null
  lastError: string | null
}

/** The tunnel id inside a token (base64 JSON with a = account, t = tunnel, s = secret), or null if it is not one. */
export function tunnelIdOf(token: string): string | null {
  try {
    const t = JSON.parse(Buffer.from(token, 'base64').toString('utf8'))
    return typeof t?.a === 'string' && typeof t?.t === 'string' && typeof t?.s === 'string' ? t.t : null
  } catch {
    return null
  }
}

/** One line of cloudflared's log without its timestamp, short enough to show. */
const clean = (line: string) => line.replace(/^\S+Z\s+/, '').replace(/^(ERR|WRN)\s+/, '').slice(0, 300)

/**
 * Runs cloudflared as a child process, forwarding the tunnel to the MCP port. Restarts it with backoff
 * while it should be on. The token goes in the environment, never on the command line.
 */
export class Tunnel {
  private status: TunnelStatus = { state: 'off', connections: 0, connectedSince: null, lastError: null }
  private child: ChildProcess | null = null
  private token: string | null = null
  private retry: NodeJS.Timeout | undefined
  private failures = 0

  constructor(
    private origin: string,
    private bin = process.env.CLOUDFLARED_BIN || 'cloudflared',
  ) {}

  get current(): TunnelStatus {
    return { ...this.status }
  }

  start(token: string) {
    this.stop()
    this.token = token
    this.failures = 0
    this.launch()
  }

  stop() {
    this.token = null
    clearTimeout(this.retry)
    const child = this.child
    this.child = null
    child?.kill('SIGTERM')
    this.status = { state: 'off', connections: 0, connectedSince: null, lastError: null }
  }

  private launch() {
    if (!this.token) return
    this.status = { ...this.status, state: 'starting', connections: 0, connectedSince: null }
    const child = spawn(this.bin, ['tunnel', '--no-autoupdate', 'run', '--url', this.origin], {
      env: { PATH: process.env.PATH ?? '', HOME: process.env.HOME ?? '/tmp', TUNNEL_TOKEN: this.token },
      stdio: ['ignore', 'ignore', 'pipe'],
    })
    this.child = child

    createInterface({ input: child.stderr! }).on('line', (line) => {
      if (this.child !== child) return
      if (/Registered tunnel connection/.test(line)) {
        this.failures = 0
        this.status = {
          state: 'connected',
          connections: this.status.connections + 1,
          connectedSince: this.status.connectedSince ?? new Date().toISOString(),
          lastError: null,
        }
      } else if (/Unregistered tunnel connection|Connection terminated/.test(line)) {
        const connections = Math.max(0, this.status.connections - 1)
        this.status = { ...this.status, connections, state: connections ? 'connected' : 'starting' }
      } else if (/\sERR\s/.test(line)) {
        this.status = { ...this.status, lastError: clean(line) }
      }
    })

    child.on('error', (e) => {
      if (this.child !== child) return
      // Usually ENOENT: no cloudflared binary. Retrying will not help.
      this.child = null
      this.token = null
      this.status = { state: 'error', connections: 0, connectedSince: null, lastError: `cloudflared could not start: ${e.message}` }
    })

    child.on('exit', (code) => {
      if (this.child !== child) return
      this.child = null
      const delay = Math.min(60_000, 2000 * 2 ** this.failures++)
      this.status = {
        state: 'error',
        connections: 0,
        connectedSince: null,
        lastError: this.status.lastError ?? `cloudflared stopped (exit ${code}); retrying in ${delay / 1000} s`,
      }
      this.retry = setTimeout(() => this.launch(), delay)
    })
  }
}
