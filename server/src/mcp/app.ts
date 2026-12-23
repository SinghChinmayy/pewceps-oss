import express, { type ErrorRequestHandler } from 'express'
import { createMcpHandler, type McpRequestContext } from '@modelcontextprotocol/server'
import { toNodeHandler } from '@modelcontextprotocol/node'
import {
  createOAuthMetadata,
  getOAuthProtectedResourceMetadataUrl,
  InvalidTokenError,
  mcpAuthRouter,
  requireBearerAuth,
  type AuthInfo,
} from '@modelcontextprotocol/server-legacy/auth'
import type { Db } from '../db.js'
import type { RequestLine } from '../access.js'
import { ICON_SVG } from '../icon.js'
import type { Auth } from '../oauth.js'
import { allowedGroups } from './groups.js'
import { buildServer } from './server.js'
import type { CallNote } from './shared.js'

/**
 * The public side: OAuth and /mcp only, on its own port. The Cloudflare Tunnel exposes this port alone;
 * the web app and /api stay on the tailnet.
 */
export function createMcpApp(db: Db, auth: Auth, publicUrl: URL, onRequest?: (line: RequestLine) => void) {
  const app = express()
  app.disable('x-powered-by')
  // The tunnel (cloudflared) is the one proxy in front; the last X-Forwarded-For hop is the caller, for rate limits.
  app.set('trust proxy', 1)
  const mcpUrl = new URL('/mcp', publicUrl)
  const issuer = new URL(publicUrl.origin)
  const iconUrl = new URL('/icon.svg', publicUrl).href
  // Sign-in redirects carry iss (RFC 9207), which must match the metadata's issuer exactly.
  auth.issuer = issuer.href

  // One line per request on the public port: no query strings or headers, which can carry codes and tokens.
  app.use((req, res, next) => {
    const start = Date.now()
    const note: CallNote = {}
    res.locals.note = note
    res.on('finish', () => {
      const line: RequestLine = {
        at: new Date(start).toISOString(),
        method: req.method,
        path: req.originalUrl.split('?')[0].slice(0, 200),
        status: res.statusCode,
        ms: Date.now() - start,
        clientId: (req as { auth?: { clientId?: string } }).auth?.clientId ?? null,
        agent: (req.get('user-agent') ?? '').slice(0, 60),
        era: note.era ?? null,
        tool: note.tool ?? null,
        outcome: note.outcome ?? null,
        ref: note.ref ?? null,
      }
      const tool = line.tool ? ` ${line.tool} ${line.outcome}${line.ref ? ` ref ${line.ref}` : ''}` : ''
      console.log(`mcp ${line.method} ${line.path} ${line.status} ${line.ms}ms${line.era ? ` ${line.era}` : ''}${tool} ${line.agent}`)
      onRequest?.(line)
    })
    next()
  })

  app.get('/icon.svg', (_req, res) => void res.set({ 'cache-control': 'public, max-age=86400', 'access-control-allow-origin': '*' }).type('image/svg+xml').send(ICON_SVG))

  // The SDK's metadata plus the iss and CIMD flags. Served before the SDK router so this copy wins; some clients also look
  // at the OpenID address.
  const asMetadata = {
    ...createOAuthMetadata({ provider: auth, issuerUrl: issuer }),
    authorization_response_iss_parameter_supported: true,
    // Apps may sign in with the URL of their metadata document as client_id, without registering (CIMD).
    client_id_metadata_document_supported: true,
  }
  const sendMetadata = (_req: express.Request, res: express.Response) => void res.set('access-control-allow-origin', '*').json(asMetadata)
  app.get('/.well-known/oauth-authorization-server', sendMetadata)
  app.get('/.well-known/openid-configuration', sendMetadata)

  app.use(
    mcpAuthRouter({
      provider: auth,
      issuerUrl: issuer,
      resourceServerUrl: mcpUrl,
      resourceName: 'Pewceps',
      // Apps stay connected until disconnected in Settings.
      clientRegistrationOptions: { clientSecretExpirySeconds: 0 },
    }),
  )
  app.use(auth.router())

  // Some clients look for the resource metadata at the root resource path; give them the same document.
  const resourceMetadata = { resource: mcpUrl.href, authorization_servers: [asMetadata.issuer], resource_name: 'Pewceps' }
  app.get('/.well-known/oauth-protected-resource', (_req, res) => void res.set('access-control-allow-origin', '*').json(resourceMetadata))

  // A token is good only for this server (RFC 8707): one issued for another address is refused.
  const ours = new Set([mcpUrl.href, issuer.href, publicUrl.origin])
  const verifier = {
    async verifyAccessToken(token: string) {
      const info = await auth.verifyAccessToken(token)
      if (info.resource && !ours.has(info.resource.href)) throw new InvalidTokenError('This token was issued for another address')
      return info
    },
  }
  const bearer = requireBearerAuth({ verifier, resourceMetadataUrl: getOAuthProtectedResourceMetadataUrl(mcpUrl) })

  // One handler serves both protocol eras from the same factory: 2026-07-28 requests (no sessions, per-request
  // _meta) and 2025-era requests, each answered by a fresh server. Nothing is kept between requests.
  const handler = createMcpHandler(
    (ctx: McpRequestContext) => {
      const note = (ctx.authInfo?.extra?.note as CallNote | undefined) ?? {}
      note.era = ctx.era
      // The groups switched off for this app, read with its token on this request (see Auth.verifyAccessToken).
      const disabled = ctx.authInfo?.extra?.disabledGroups
      // Never serve everything because the list went missing.
      if (!Array.isArray(disabled)) throw new Error('The request carries no tool groups')
      return buildServer(db, note, iconUrl, allowedGroups(disabled))
    },
    {
      // Nothing to subscribe to: listChanged is false, and a held-open stream would only break on every restart.
      maxSubscriptions: 0,
      onerror: (e) => console.error(`mcp handler: ${JSON.stringify(e.message)}`),
    },
  )
  const node = toNodeHandler(handler, { onerror: (e) => console.error(`mcp adapter: ${JSON.stringify(e.message)}`) })
  app.locals.closeMcp = () => handler.close()

  // The spec requires refusing a browser Origin that is not ours (DNS rebinding). Apps call from their own servers
  // and send no Origin; a local tool such as the MCP Inspector runs on loopback.
  const originOk = (origin: string | undefined) => {
    if (!origin) return true
    const url = URL.parse(origin)
    return !!url && (url.origin === publicUrl.origin || ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname))
  }
  app.use('/mcp', (req, res, next) => {
    if (originOk(req.get('origin'))) return next()
    res.status(403).json({ jsonrpc: '2.0', error: { code: -32000, message: 'Origin not allowed' }, id: null })
  })

  app.post('/mcp', bearer, express.json({ limit: '1mb' }), async (req, res) => {
    const note = res.locals.note as CallNote
    // A call the SDK refuses before the tool runs (bad arguments, unknown tool) still shows its name in the log.
    if (req.body?.method === 'tools/call' && typeof req.body.params?.name === 'string') {
      Object.assign(note, { tool: req.body.params.name.slice(0, 64), outcome: 'refused' })
    }
    // The note rides along with the checked token, the SDK's pass-through slot for app data.
    const r = req as express.Request & { auth?: AuthInfo }
    r.auth = { ...r.auth!, extra: { ...r.auth!.extra, note } }
    await node(r, res, req.body)
  })
  app.all('/mcp', bearer, (_req, res) => {
    res.status(405).set('allow', 'POST').json({ jsonrpc: '2.0', error: { code: -32000, message: 'Method not allowed' }, id: null })
  })
  app.use((_req, res) => void res.status(404).json({ error: 'Not found' }))

  const onError: ErrorRequestHandler = (err, req, res, _next) => {
    if (err.type) return void res.status(err.status ?? 400).json({ error: 'Bad request' })
    console.error(`mcp ${req.method} ${req.path}: ${err.message}`)
    if (!res.headersSent) res.status(500).json({ error: 'Something went wrong on the server' })
  }
  app.use(onError)
  return app
}
