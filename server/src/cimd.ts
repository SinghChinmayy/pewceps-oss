import { lookup as dnsLookup, type LookupAddress } from 'node:dns'
import https from 'node:https'
import { BlockList, isIP } from 'node:net'
import type { OAuthClientInformationFull } from '@modelcontextprotocol/server'

/**
 * Client ID Metadata Documents (draft-ietf-oauth-client-id-metadata-document, the MCP spec's preferred way for an
 * app to sign in): the app's client_id is an https URL, and the document at that URL describes the app. No
 * registration step. The URL comes from a stranger, so it is fetched with care: https only, public addresses only
 * (never this machine, the home network or the tailnet), no redirects, small, and quick.
 */

const MAX_URL = 512
const MAX_BYTES = 10_000
const TIMEOUT_MS = 5000

/** A client_id that names a metadata document: an https URL with a path, nothing hidden in it. */
export function isMetadataUrl(clientId: string): boolean {
  if (clientId.length > MAX_URL || !clientId.startsWith('https://')) return false
  const url = URL.parse(clientId)
  if (!url || url.protocol !== 'https:' || url.hash || url.username || url.password) return false
  if (url.pathname === '/' || url.pathname.split('/').some((s) => s === '.' || s === '..')) return false
  // Byte for byte what was given, so the document's own client_id can be compared with it.
  return url.href === clientId
}

/** Loopback, private, link-local, carrier-grade NAT (Tailscale's 100.64/10), multicast and reserved ranges. */
const blocked = new BlockList()
for (const [net, bits] of [
  ['0.0.0.0', 8], ['10.0.0.0', 8], ['100.64.0.0', 10], ['127.0.0.0', 8], ['169.254.0.0', 16], ['172.16.0.0', 12],
  ['192.0.0.0', 24], ['192.168.0.0', 16], ['198.18.0.0', 15], ['224.0.0.0', 4], ['240.0.0.0', 4],
] as const) blocked.addSubnet(net, bits, 'ipv4')
for (const [net, bits] of [
  ['::', 128], ['::1', 128], ['64:ff9b::', 96], ['fc00::', 7], ['fe80::', 10], ['ff00::', 8],
] as const) blocked.addSubnet(net, bits, 'ipv6')
// IPv4-mapped IPv6 (::ffff:10.0.0.1) needs no rule of its own: BlockList checks it against the IPv4 rules.

export function isPublicAddress(address: string): boolean {
  const family = isIP(address)
  if (!family) return false
  return !blocked.check(address, family === 4 ? 'ipv4' : 'ipv6')
}

type LookupCallback = (err: NodeJS.ErrnoException | null, address: string | LookupAddress[], family?: number) => void

/** DNS lookup for the request itself, so the address checked is the address connected to. */
function publicLookup(hostname: string, options: { all?: boolean }, callback: LookupCallback) {
  dnsLookup(hostname, { all: true }, (err, addresses) => {
    if (err) return callback(err, '')
    const bad = addresses.find((a) => !isPublicAddress(a.address))
    if (bad || !addresses.length) {
      const e: NodeJS.ErrnoException = new Error(`${hostname} is not a public address`)
      e.code = 'ENOTPUBLIC'
      return callback(e, '')
    }
    if (options.all) callback(null, addresses)
    else callback(null, addresses[0].address, addresses[0].family)
  })
}

/** GETs the document: one public https request, no redirects, at most 10 kB, within 5 seconds. */
export function fetchMetadataDocument(clientId: string): Promise<unknown> {
  // Node connects to an IP literal without calling lookup, so check those here.
  const host = new URL(clientId).hostname.replace(/^\[|\]$/g, '')
  if (isIP(host) && !isPublicAddress(host)) return Promise.reject(new Error(`${host} is not a public address`))
  return new Promise((resolve, reject) => {
    const req = https.get(clientId, { lookup: publicLookup as never, timeout: TIMEOUT_MS, headers: { accept: 'application/json', 'user-agent': 'Pewceps' } }, (res) => {
      if (res.statusCode !== 200) {
        res.resume()
        return reject(new Error(`answered HTTP ${res.statusCode}${res.statusCode && res.statusCode < 400 && res.statusCode >= 300 ? ' (redirects are not followed)' : ''}`))
      }
      let size = 0
      const chunks: Buffer[] = []
      res.on('data', (chunk: Buffer) => {
        size += chunk.length
        if (size > MAX_BYTES) return req.destroy(new Error(`document is over ${MAX_BYTES} bytes`))
        chunks.push(chunk)
      })
      res.on('end', () => {
        try {
          resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')))
        } catch {
          reject(new Error('document is not JSON'))
        }
      })
    })
    req.on('timeout', () => req.destroy(new Error('timed out')))
    req.on('error', reject)
  })
}

const isRedirect = (v: unknown) => {
  if (typeof v !== 'string' || v.length > 2000) return false
  const url = URL.parse(v)
  if (!url || url.hash) return false
  if (url.protocol === 'https:') return true
  if (url.protocol === 'http:') return ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname)
  // Native apps use their own scheme (cursor://…), never one a browser runs.
  return !['javascript:', 'data:', 'file:', 'vbscript:', 'blob:', 'about:', 'ftp:', 'ws:', 'wss:'].includes(url.protocol)
}

/** The document as a public client, or why it cannot be used. */
export function clientFromDocument(clientId: string, doc: unknown): OAuthClientInformationFull | string {
  if (!doc || typeof doc !== 'object' || Array.isArray(doc)) return 'document is not a JSON object'
  const d = doc as Record<string, unknown>
  if (d.client_id !== clientId) return 'document client_id does not match its URL'
  if (!Array.isArray(d.redirect_uris) || !d.redirect_uris.length || !d.redirect_uris.every(isRedirect)) return 'redirect_uris missing or not allowed'
  // A document is public, so it can never carry a shared secret. The app must be able to use `none` (PKCE only): either
  // as its one method, or in the list of those it supports, where the single field is just its preference (ChatGPT
  // prefers private_key_jwt but uses none with a server that does not offer that).
  const method = d.token_endpoint_auth_method ?? 'none'
  const supported = d.token_endpoint_auth_methods_supported
  const canUseNone = method === 'none' || (Array.isArray(supported) && supported.includes('none'))
  if ('client_secret' in d) return 'document carries a client_secret'
  if (!canUseNone) return `token_endpoint_auth_method ${String(method)} is not supported; use none`
  const name = typeof d.client_name === 'string' ? d.client_name.trim().slice(0, 100) : undefined
  return {
    client_id: clientId,
    redirect_uris: d.redirect_uris as string[],
    token_endpoint_auth_method: 'none',
    grant_types: ['authorization_code', 'refresh_token'],
    response_types: ['code'],
    ...(name ? { client_name: name } : {}),
    ...(typeof d.client_uri === 'string' ? { client_uri: d.client_uri.slice(0, 500) } : {}),
  }
}
