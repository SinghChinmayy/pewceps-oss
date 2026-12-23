import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Db } from './db.js'
import { createMcpApp } from './mcp/app.js'
import { GROUP_LIST } from './mcp/groups.js'
import type { Auth } from './oauth.js'
import { getSetting, setSetting, type McpSettings } from './settings.js'
import { Tunnel, tunnelIdOf } from './tunnel.js'

export class BadSetting extends Error {}

/**
 * How a tool call went: ran, asked the person something first (it is called again with the answer), refused with a
 * message for the person (bad input, not found), or failed on the server.
 */
export type ToolOutcome = 'ok' | 'asked' | 'refused' | 'failed'

export interface RequestLine {
  at: string
  method: string
  path: string
  status: number
  ms: number
  clientId: string | null
  agent: string
  /** Which protocol the app spoke: modern (2026-07-28) or legacy (2025). */
  era: 'modern' | 'legacy' | null
  /** The tool a tools/call request ran, with its outcome and, for a server failure, the ref in the server log. */
  tool: string | null
  outcome: ToolOutcome | null
  ref: string | null
}

export interface Check {
  name: string
  ok: boolean
  detail: string
}

const MAX_REQUESTS = 50

/** A public address: https (or http on this machine), no path, query or fragment. */
export function parsePublicUrl(value: string): URL {
  let url: URL
  try {
    url = new URL(value.trim())
  } catch {
    throw new BadSetting('Enter a full address, like https://mcp.example.com')
  }
  const local = url.hostname === 'localhost' || url.hostname === '127.0.0.1'
  if (url.protocol !== 'https:' && !(local && url.protocol === 'http:')) throw new BadSetting('The address must start with https://')
  if (url.pathname !== '/' || url.search || url.hash) throw new BadSetting('Give the address without a path, like https://mcp.example.com')
  return url
}

/**
 * Everything about the public MCP side that can change while the server runs: its address, the Cloudflare
 * Tunnel, and the request log. Settings live in the database; MCP_PUBLIC_URL is only the default.
 */
export class McpAccess {
  readonly tunnel: Tunnel
  private requests: RequestLine[] = []
  private app: ReturnType<typeof createMcpApp>
  private publicUrl: URL
  private settings: McpSettings = {}

  constructor(
    private db: Db,
    readonly auth: Auth,
    private port: number,
    private envUrl?: string,
  ) {
    this.tunnel = new Tunnel(`http://127.0.0.1:${port}`)
    this.publicUrl = this.resolveUrl()
    this.app = this.build()
  }

  /** Reads the settings and starts the tunnel if it was on. */
  async init() {
    this.settings = (await getSetting(this.db, 'mcp')) ?? {}
    this.rebuild()
    if (this.settings.tunnelOn && this.settings.tunnelToken) this.tunnel.start(this.settings.tunnelToken)
  }

  close() {
    this.tunnel.stop()
    void this.app.locals.closeMcp?.()
  }

  /** The request handler for the MCP port. It follows address changes without a restart. */
  handler = (req: IncomingMessage, res: ServerResponse) => this.app(req, res)

  get mcpUrl() {
    return new URL('/mcp', this.publicUrl).href
  }

  private urlFrom(): 'settings' | 'env' | 'default' {
    return this.settings.publicUrl ? 'settings' : this.envUrl ? 'env' : 'default'
  }

  private resolveUrl() {
    return new URL(this.settings.publicUrl || this.envUrl || `http://localhost:${this.port}`)
  }

  private build() {
    return createMcpApp(this.db, this.auth, this.publicUrl, (line) => {
      this.requests.push(line)
      if (this.requests.length > MAX_REQUESTS) this.requests.shift()
    })
  }

  private rebuild() {
    const next = this.resolveUrl()
    if (next.href === this.publicUrl.href) return
    this.publicUrl = next
    void this.app.locals.closeMcp?.()
    this.app = this.build()
  }

  async update(patch: { publicUrl?: unknown; tunnelToken?: unknown; tunnelOn?: unknown }) {
    const next: McpSettings = { ...this.settings }
    if (patch.publicUrl !== undefined) {
      const text = typeof patch.publicUrl === 'string' ? patch.publicUrl.trim() : ''
      next.publicUrl = text ? parsePublicUrl(text).origin : undefined
    }
    if (patch.tunnelToken !== undefined) {
      const token = typeof patch.tunnelToken === 'string' ? patch.tunnelToken.trim() : ''
      if (token && !tunnelIdOf(token)) throw new BadSetting('That is not a Cloudflare tunnel token (from: cloudflared tunnel token <name>)')
      next.tunnelToken = token || undefined
      if (!token) next.tunnelOn = false
    }
    if (patch.tunnelOn !== undefined) {
      if (typeof patch.tunnelOn !== 'boolean') throw new BadSetting('tunnelOn must be true or false')
      if (patch.tunnelOn && !next.tunnelToken) throw new BadSetting('Save a tunnel token first')
      next.tunnelOn = patch.tunnelOn
    }
    const tokenChanged = next.tunnelToken !== this.settings.tunnelToken
    const onChanged = next.tunnelOn !== this.settings.tunnelOn
    this.settings = next
    await setSetting(this.db, 'mcp', next)
    this.rebuild()
    if (tokenChanged || onChanged) {
      if (next.tunnelOn && next.tunnelToken) this.tunnel.start(next.tunnelToken)
      else this.tunnel.stop()
    }
  }

  /** What the AI assistants tab shows. The token itself never leaves the server. */
  async status() {
    const apps = await this.auth.apps()
    const names = new Map(apps.map((a) => [a.clientId, a.name]))
    const token = this.settings.tunnelToken
    return {
      url: this.mcpUrl,
      publicUrl: this.publicUrl.origin,
      urlFrom: this.urlFrom(),
      isPublic: !['localhost', '127.0.0.1'].includes(this.publicUrl.hostname),
      tunnel: { hasToken: !!token, tunnelId: token ? tunnelIdOf(token) : null, on: !!this.settings.tunnelOn, ...this.tunnel.current },
      apps,
      groups: GROUP_LIST,
      requests: [...this.requests].reverse().map(({ clientId, ...r }) => ({ ...r, app: clientId ? (names.get(clientId) ?? 'Signed-out app') : null })),
    }
  }

  /** Reaches the server through its public address, as Claude or ChatGPT would. */
  async check(): Promise<Check[]> {
    const origin = this.publicUrl.origin
    const local = ['localhost', '127.0.0.1'].includes(this.publicUrl.hostname)
    const where: Check = local
      ? { name: 'Public address', ok: false, detail: `${origin} is this machine only. Set a public address.` }
      : { name: 'Public address', ok: true, detail: origin }
    const get = async (path: string, init?: RequestInit) => {
      try {
        const headers = { 'user-agent': 'pewceps-check', ...(init?.headers as Record<string, string>) }
        const res = await fetch(origin + path, { ...init, headers, redirect: 'manual', signal: AbortSignal.timeout(10_000) })
        return { status: res.status, body: await res.text() }
      } catch (e) {
        const cause = (e as Error & { cause?: Error }).cause?.message ?? (e as Error).message
        return { status: 0, body: cause }
      }
    }
    const meta = await get('/.well-known/oauth-authorization-server')
    let issuer: string | null = null
    try {
      issuer = JSON.parse(meta.body).issuer
    } catch {}
    const mcp = await get('/mcp', { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{}' })
    const web = await get('/api/state')
    const seen = (r: { status: number; body: string }) => (r.status ? `HTTP ${r.status}` : `no answer: ${r.body}`)
    return [
      where,
      {
        name: 'Apps can find the sign-in',
        ok: meta.status === 200 && issuer === `${origin}/`,
        detail: meta.status === 200 && issuer !== `${origin}/` ? `Answered for ${issuer}, not this address` : seen(meta),
      },
      { name: 'MCP needs a sign-in', ok: mcp.status === 401, detail: seen(mcp) },
      { name: 'Web app is not public', ok: web.status === 404, detail: seen(web) },
    ]
  }
}
