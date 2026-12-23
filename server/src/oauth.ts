import { createHash, randomBytes, randomInt, randomUUID, timingSafeEqual } from 'node:crypto'
import express, { type Response } from 'express'
// The authorization server comes from the SDK's frozen v1 auth router; v2 itself only checks tokens.
import {
  InvalidGrantError,
  InvalidTokenError,
  type AuthInfo,
  type AuthorizationParams,
  type OAuthRegisteredClientsStore,
  type OAuthServerProvider,
} from '@modelcontextprotocol/server-legacy/auth'
import type { OAuthClientInformationFull, OAuthTokenRevocationRequest, OAuthTokens } from '@modelcontextprotocol/server'
import { clientFromDocument, fetchMetadataDocument, isMetadataUrl } from './cimd.js'
import { transaction, type Db, type Queryable } from './db.js'
import { GROUP_IDS, GROUPS, isGroup, type GroupId } from './mcp/groups.js'

const CODE_MS = 5 * 60_000
const CODE_TRIES = 5
const PENDING_MS = 10 * 60_000
/** How long a fetched client metadata document is trusted before it is read again. */
const DOCUMENT_MS = 60 * 60_000
const ACCESS_S = 60 * 60
const REFRESH_S = 90 * 24 * 60 * 60

const secret = () => randomBytes(32).toString('base64url')
const hash = (t: string) => createHash('sha256').update(t).digest('hex')

/**
 * The one-time code shown in the private web app. Typing it on the public sign-in page proves the person
 * can reach Pewceps on the tailnet. One code at a time; it is gone after use, expiry, or 5 wrong tries.
 */
export class SignInCodes {
  private current: { code: string; expires: number; tries: number } | null = null

  issue(): { code: string; expiresAt: number } {
    const code = String(randomInt(0, 1_000_000)).padStart(6, '0')
    this.current = { code, expires: Date.now() + CODE_MS, tries: 0 }
    return { code, expiresAt: this.current.expires }
  }

  use(input: string): boolean {
    const c = this.current
    if (!c || Date.now() > c.expires) {
      this.current = null
      return false
    }
    const typed = Buffer.from(input.replace(/\s/g, ''))
    if (typed.length === c.code.length && timingSafeEqual(typed, Buffer.from(c.code))) {
      this.current = null
      return true
    }
    if (++c.tries >= CODE_TRIES) this.current = null
    return false
  }
}

interface Pending {
  client: OAuthClientInformationFull
  params: AuthorizationParams
  expires: number
}

interface Grant {
  clientId: string
  challenge: string
  redirectUri: string
  resource?: string
  /** What the person left unticked on the sign-in page; stored for the app only once the code is traded for tokens. */
  disabledGroups: GroupId[]
  expires: number
}

export interface ConnectedApp {
  clientId: string
  name: string
  connectedAt: string
  lastUsedAt: string | null
  disabledGroups: string[]
}

const escape = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`)

function page(title: string, body: string) {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>${escape(title)}</title>
<style>
:root{color-scheme:light dark;font-family:system-ui,sans-serif}
body{margin:0;min-height:100vh;display:grid;place-items:center;padding:1rem;box-sizing:border-box}
main{width:100%;max-width:24rem}main,form{display:flex;flex-direction:column;gap:1rem}
h1{font-size:1.25rem;margin:0}p{margin:0;line-height:1.5;opacity:.85}
label{font-weight:600}
#code{font:inherit;font-size:1.5rem;letter-spacing:.3em;text-align:center;padding:.6rem;border:1px solid #8886;border-radius:.5rem;width:100%;box-sizing:border-box}
fieldset{border:1px solid #8886;border-radius:.5rem;margin:0;padding:.5rem .75rem .75rem;display:flex;flex-direction:column;gap:.5rem}
legend{font-weight:600;padding:0 .25rem}
.group{display:flex;gap:.6rem;align-items:flex-start;font-weight:400}.group input{margin:.25rem 0 0;width:1.1rem;height:1.1rem;flex:none}.group small{display:block;opacity:.75}
.row{display:flex;flex-direction:row-reverse;gap:.5rem}button{font:inherit;flex:1;padding:.7rem;border-radius:.5rem;border:1px solid #8886;background:none;color:inherit;cursor:pointer}
button[value=allow]{background:#2563eb;border-color:#2563eb;color:#fff}
.error{color:#dc2626;font-weight:600}
</style></head><body><main>${body}</main></body></html>`
}

/** Where a sign-in really comes from: the host of a metadata document's URL, else where the app gets sent back. */
function signInFrom(client: OAuthClientInformationFull, redirectUri: string) {
  if (isMetadataUrl(client.client_id)) return `Requested by ${new URL(client.client_id).host}`
  const back = URL.parse(redirectUri)
  return back?.protocol === 'https:' || back?.protocol === 'http:' ? `You will be sent back to ${back.host}` : `You will be sent back to the ${back?.protocol ?? 'app'} app`
}

/** The group tick boxes: plain HTML inside the form, so the page works without JavaScript. A group that is not ticked is not sent. */
function groupBoxes(ticked: ReadonlySet<GroupId>) {
  return `<fieldset><legend>What it can use</legend>
${GROUP_IDS.map(
  (id) => `<label class="group"><input type="checkbox" name="group" value="${id}"${ticked.has(id) ? ' checked' : ''}><span>${escape(GROUPS[id].label)}<small>${escape(GROUPS[id].description)}</small></span></label>`,
).join('\n')}
</fieldset>`
}

/** Allow comes first because Enter in the code box presses the form's first button. */
function signInPage(request: string, app: string, from: string, ticked: ReadonlySet<GroupId>, error = '') {
  return page(
    'Sign in to Pewceps',
    `<h1>Connect ${escape(app)} to Pewceps</h1>
<p><b>${escape(from)}.</b> It will be able to read the groups ticked below, and log weight, body measurements and meals if those are ticked. You can change this later in Pewceps.</p>
<form method="post" action="/oauth/approve">
${groupBoxes(ticked)}
<p>Open Pewceps on your Tailscale network, go to <b>Settings → AI assistants</b>, and tap <b>Get sign-in code</b>.</p>
${error ? `<p class="error" role="alert">${escape(error)}</p>` : ''}
<input type="hidden" name="request" value="${escape(request)}">
<div><p><label for="code">Sign-in code</label></p>
<input id="code" name="code" inputmode="numeric" autocomplete="one-time-code" maxlength="7" autofocus></div>
<div class="row"><button name="action" value="allow">Allow</button><button name="action" value="deny">Cancel</button></div>
</form>`,
  )
}

function sendPage(res: Response, html: string, status = 200) {
  res.set({
    'cache-control': 'no-store',
    'content-security-policy': "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'",
    'x-frame-options': 'DENY',
    'referrer-policy': 'no-referrer',
  })
  res.status(status).type('html').send(html)
}

/** OAuth for the MCP endpoint. Clients and tokens are in Postgres (tokens only as hashes); short-lived steps in memory. */
export class Auth implements OAuthServerProvider {
  readonly codes = new SignInCodes()
  /** The authorization server's issuer, as in its metadata. Set by the MCP app, which knows the public address. */
  issuer: string | null = null
  private pending = new Map<string, Pending>()
  private grants = new Map<string, Grant>()

  constructor(private db: Db) {}

  /** Reads a client metadata document; replaced in tests. */
  fetchDocument: (clientId: string) => Promise<unknown> = fetchMetadataDocument
  private documents = new Map<string, { client: OAuthClientInformationFull; expires: number }>()

  get clientsStore(): OAuthRegisteredClientsStore {
    return {
      getClient: async (id) => {
        if (isMetadataUrl(id)) return this.documentClient(id)
        return (await this.db.query('select info from oauth_clients where client_id = $1', [id])).rows[0]?.info
      },
      registerClient: async (client) => {
        // Anyone can register, so drop registrations that never got a token.
        await this.db.query(
          `delete from oauth_clients c where created_at < now() - interval '1 day'
           and not exists (select 1 from oauth_tokens t where t.client_id = c.client_id)`,
        )
        const full = { client_id: randomUUID(), client_id_issued_at: Math.floor(Date.now() / 1000), ...client } as OAuthClientInformationFull
        await this.db.query('insert into oauth_clients (client_id, info) values ($1, $2)', [full.client_id, full])
        return full
      },
    }
  }

  /**
   * An app whose client_id is the URL of its metadata document (CIMD). The document is read at most once an hour,
   * and kept as a client row so its tokens and the connected-apps list work like any other app's.
   */
  private async documentClient(clientId: string): Promise<OAuthClientInformationFull | undefined> {
    let client: OAuthClientInformationFull | string
    const held = this.documents.get(clientId)
    if (held && held.expires > Date.now()) client = held.client
    else {
      try {
        client = clientFromDocument(clientId, await this.fetchDocument(clientId))
      } catch (e) {
        client = (e as Error).message
      }
      if (typeof client === 'string') {
        console.warn(`oauth: client metadata document ${new URL(clientId).host} refused: ${client}`)
        return undefined
      }
      if (this.documents.size > 100) this.documents.clear()
      this.documents.set(clientId, { client, expires: Date.now() + DOCUMENT_MS })
    }
    // Written on every lookup, not only after a fetch: the row can be gone (Disconnect, the stale-registration sweep)
    // while the document is still cached, and tokens need it.
    await this.db.query(
      'insert into oauth_clients (client_id, info) values ($1, $2) on conflict (client_id) do update set info = excluded.info',
      [clientId, client],
    )
    return client
  }

  private prune() {
    const now = Date.now()
    for (const [k, v] of this.pending) if (v.expires < now) this.pending.delete(k)
    for (const [k, v] of this.grants) if (v.expires < now) this.grants.delete(k)
  }

  async authorize(client: OAuthClientInformationFull, params: AuthorizationParams, res: Response): Promise<void> {
    this.prune()
    const current = await this.disabledGroups(client.client_id)
    const request = secret()
    this.pending.set(request, { client, params, expires: Date.now() + PENDING_MS })
    // An app signing in again starts from what it has now; a new app has everything ticked.
    const ticked = new Set(GROUP_IDS.filter((g) => !current.includes(g)))
    sendPage(res, signInPage(request, client.client_name || 'An app', signInFrom(client, params.redirectUri), ticked))
  }

  /** The sign-in form posts here. */
  router() {
    const router = express.Router()
    router.post('/oauth/approve', express.urlencoded({ extended: false, limit: '4kb' }), (req, res) => {
      const request = String(req.body?.request ?? '')
      const p = this.pending.get(request)
      if (!p || p.expires < Date.now()) {
        this.pending.delete(request)
        return sendPage(res, page('Sign-in expired', '<h1>This sign-in expired</h1><p>Go back to the app and connect again.</p>'), 400)
      }
      const back = new URL(p.params.redirectUri)
      if (p.params.state !== undefined) back.searchParams.set('state', p.params.state)
      // RFC 9207: tells the app which server answered, so a mix-up with another sign-in is caught.
      if (this.issuer) back.searchParams.set('iss', this.issuer)
      if (req.body?.action !== 'allow') {
        this.pending.delete(request)
        back.searchParams.set('error', 'access_denied')
        return res.redirect(302, back.href)
      }
      // A box that is not sent is off, and a value that is not a group is ignored.
      const sent: unknown[] = [req.body?.group ?? []].flat()
      const ticked = new Set(GROUP_IDS.filter((g) => sent.includes(g)))
      const again = (error: string) => sendPage(res, signInPage(request, p.client.client_name || 'An app', signInFrom(p.client, p.params.redirectUri), ticked, error), 400)
      // Checked before the code is spent, so a form that cannot be accepted does not burn it.
      if (!ticked.size) return again('Tick at least one group, or press Cancel.')
      if (!this.codes.use(String(req.body?.code ?? ''))) return again('That code is wrong or expired. Get a new one in Pewceps.')
      this.pending.delete(request)
      const code = secret()
      this.grants.set(code, {
        clientId: p.client.client_id,
        challenge: p.params.codeChallenge,
        redirectUri: p.params.redirectUri,
        resource: p.params.resource?.href,
        disabledGroups: GROUP_IDS.filter((g) => !ticked.has(g)),
        expires: Date.now() + CODE_MS,
      })
      back.searchParams.set('code', code)
      res.redirect(302, back.href)
    })
    return router
  }

  private grant(client: OAuthClientInformationFull, code: string): Grant {
    const g = this.grants.get(code)
    if (!g || g.expires < Date.now() || g.clientId !== client.client_id) throw new InvalidGrantError('Invalid or expired authorization code')
    return g
  }

  async challengeForAuthorizationCode(client: OAuthClientInformationFull, code: string): Promise<string> {
    return this.grant(client, code).challenge
  }

  async exchangeAuthorizationCode(client: OAuthClientInformationFull, code: string, _verifier?: string, redirectUri?: string): Promise<OAuthTokens> {
    const g = this.grant(client, code)
    this.grants.delete(code)
    if (redirectUri !== undefined && redirectUri !== g.redirectUri) throw new InvalidGrantError('redirect_uri does not match')
    // The choice is stored together with the tokens, so a sign-in that fails leaves the app's setting as it was.
    return transaction(this.db, async (c) => {
      await c.query('update oauth_clients set disabled_groups = $2 where client_id = $1', [client.client_id, g.disabledGroups])
      return this.issue(client.client_id, g.resource ?? null, c)
    })
  }

  async exchangeRefreshToken(client: OAuthClientInformationFull, refreshToken: string): Promise<OAuthTokens> {
    // Single use: the old refresh token is gone once a new pair is issued.
    const { rows } = await this.db.query(
      `delete from oauth_tokens where hash = $1 and kind = 'refresh' and client_id = $2 and expires_at > now() returning resource`,
      [hash(refreshToken), client.client_id],
    )
    if (!rows.length) throw new InvalidGrantError('Invalid or expired refresh token')
    return this.issue(client.client_id, rows[0].resource)
  }

  private async issue(clientId: string, resource: string | null, db: Queryable = this.db): Promise<OAuthTokens> {
    await db.query('delete from oauth_tokens where expires_at < now()')
    const access = secret()
    const refresh = secret()
    await db.query(
      `insert into oauth_tokens (hash, kind, client_id, resource, expires_at) values
       ($1, 'access', $3, $5, now() + make_interval(secs => $6)), ($2, 'refresh', $3, $5, now() + make_interval(secs => $4))`,
      [hash(access), hash(refresh), clientId, REFRESH_S, resource, ACCESS_S],
    )
    return { access_token: access, token_type: 'bearer', expires_in: ACCESS_S, refresh_token: refresh }
  }

  async verifyAccessToken(token: string): Promise<AuthInfo> {
    const { rows } = await this.db.query(
      `select t.client_id, t.resource, extract(epoch from t.expires_at)::float8 as expires, c.disabled_groups from oauth_tokens t
       join oauth_clients c on c.client_id = t.client_id where t.hash = $1 and t.kind = 'access' and t.expires_at > now()`,
      [hash(token)],
    )
    const t = rows[0]
    if (!t) throw new InvalidTokenError('Invalid or expired token')
    await this.db.query('update oauth_clients set last_used_at = now() where client_id = $1', [t.client_id])
    // Read with the token on every request, so a switch turned off in Pewceps holds for the app's very next call.
    return {
      token,
      clientId: t.client_id,
      scopes: [],
      expiresAt: Math.floor(t.expires),
      resource: t.resource ? new URL(t.resource) : undefined,
      extra: { disabledGroups: t.disabled_groups as string[] },
    }
  }

  async revokeToken(client: OAuthClientInformationFull, request: OAuthTokenRevocationRequest): Promise<void> {
    await this.db.query('delete from oauth_tokens where hash = $1 and client_id = $2', [hash(request.token), client.client_id])
  }

  /** Apps holding a refresh token that still works. */
  async apps(): Promise<ConnectedApp[]> {
    const { rows } = await this.db.query(
      `select client_id, info->>'client_name' as name, created_at, last_used_at, disabled_groups from oauth_clients c
       where exists (select 1 from oauth_tokens t where t.client_id = c.client_id and t.kind = 'refresh' and t.expires_at > now())
       order by created_at`,
    )
    return rows.map((r) => ({ clientId: r.client_id, name: r.name || 'Unnamed app', connectedAt: r.created_at, lastUsedAt: r.last_used_at, disabledGroups: r.disabled_groups }))
  }

  /** The groups switched off for an app; none for an app that has no row yet. */
  async disabledGroups(clientId: string): Promise<GroupId[]> {
    const { rows } = await this.db.query('select disabled_groups from oauth_clients where client_id = $1', [clientId])
    return (rows[0]?.disabled_groups ?? []).filter(isGroup)
  }

  /** Switches groups off for an app, effective on its next request. False when there is no such app. */
  async setDisabledGroups(clientId: string, disabled: GroupId[]): Promise<boolean> {
    const { rowCount } = await this.db.query('update oauth_clients set disabled_groups = $2 where client_id = $1', [clientId, disabled])
    return rowCount === 1
  }

  /** Signs the app out at once: its registration and every token go. */
  async disconnect(clientId: string): Promise<void> {
    this.documents.delete(clientId)
    await this.db.query('delete from oauth_clients where client_id = $1', [clientId])
  }
}
