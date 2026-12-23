import assert from 'node:assert/strict'
import { createHash, randomBytes } from 'node:crypto'
import { afterEach, beforeEach, describe, test } from 'node:test'
import { clientFromDocument, fetchMetadataDocument, isMetadataUrl, isPublicAddress } from '../src/cimd.js'
import { harness } from './helpers.js'

const ID = 'https://app.example/oauth/client.json'
const REDIRECT = 'https://app.example/callback'
const doc = (extra: object = {}) => ({ client_id: ID, client_name: 'Example AI', redirect_uris: [REDIRECT], ...extra })

describe('client metadata documents: rules', () => {
  test('only plain https URLs with a path name a document', () => {
    for (const ok of [ID, 'https://claude.ai/oauth/mcp-oauth-client-metadata', 'https://x.example:8443/c']) assert.ok(isMetadataUrl(ok), ok)
    for (const bad of [
      'http://app.example/c', 'https://app.example', 'https://app.example/', 'https://app.example/c#x', 'https://u:p@app.example/c',
      'https://app.example/a/../c', 'https://APP.example/c', '3f1c2a4e-uuid', `https://app.example/${'a'.repeat(600)}`,
    ]) assert.ok(!isMetadataUrl(bad), bad)
  })

  test('private, loopback, link-local and tailnet addresses are never fetched', async () => {
    for (const ip of ['127.0.0.1', '10.1.2.3', '100.101.102.103', '172.20.0.1', '192.168.1.10', '169.254.169.254', '0.0.0.0', '::1', 'fd7a:115c:a1e0::1', 'fe80::1', '::ffff:127.0.0.1']) {
      assert.ok(!isPublicAddress(ip), ip)
    }
    for (const ip of ['1.1.1.1', '160.79.104.10', '2606:4700::1111']) assert.ok(isPublicAddress(ip), ip)
    await assert.rejects(fetchMetadataDocument('https://127.0.0.1/c'), /not a public address/)
    await assert.rejects(fetchMetadataDocument('https://[::1]/c'), /not a public address/)
    await assert.rejects(fetchMetadataDocument('https://localhost/c'), /not a public address/)
  })

  test('a document must name itself, list allowed redirects and carry no secret', () => {
    const client = clientFromDocument(ID, doc())
    assert.deepEqual(client, {
      client_id: ID, redirect_uris: [REDIRECT], token_endpoint_auth_method: 'none',
      grant_types: ['authorization_code', 'refresh_token'], response_types: ['code'], client_name: 'Example AI',
    })
    assert.match(clientFromDocument(ID, doc({ client_id: 'https://evil.example/c' })) as string, /does not match/)
    assert.match(clientFromDocument(ID, doc({ redirect_uris: ['javascript:alert(1)'] })) as string, /redirect_uris/)
    assert.match(clientFromDocument(ID, doc({ redirect_uris: ['http://app.example/cb'] })) as string, /redirect_uris/)
    assert.match(clientFromDocument(ID, doc({ token_endpoint_auth_method: 'client_secret_post' })) as string, /not supported/)
    assert.match(clientFromDocument(ID, doc({ token_endpoint_auth_method: 'private_key_jwt', token_endpoint_auth_methods_supported: ['private_key_jwt'] })) as string, /not supported/)
    assert.match(clientFromDocument(ID, doc({ client_secret: 'x' })) as string, /client_secret/)
    // ChatGPT's document: prefers a signed assertion, and can also do without one.
    assert.deepEqual(clientFromDocument(ID, doc({ token_endpoint_auth_method: 'private_key_jwt', token_endpoint_auth_methods_supported: ['none', 'private_key_jwt'] })), client)
    assert.match(clientFromDocument(ID, [1]) as string, /not a JSON object/)
    assert.ok(typeof clientFromDocument(ID, doc({ redirect_uris: ['http://127.0.0.1:3000/cb', 'cursor://cb'] })) === 'object')
  })
})

describe('client metadata documents: sign-in', () => {
  let h: Awaited<ReturnType<typeof harness>>
  let fetched: string[]
  let serve: unknown
  beforeEach(async () => {
    h = await harness()
    fetched = []
    serve = doc()
    h.access.auth.fetchDocument = async (url) => {
      fetched.push(url)
      return serve
    }
  })
  afterEach(async () => {
    await h.close()
  })

  const start = async (redirect = REDIRECT) => {
    const verifier = randomBytes(32).toString('base64url')
    const q = new URLSearchParams({
      client_id: ID, redirect_uri: redirect, response_type: 'code', state: 's', resource: `${h.mcpBase}/mcp`,
      code_challenge: createHash('sha256').update(verifier).digest('base64url'), code_challenge_method: 'S256',
    })
    return { res: await fetch(`${h.mcpBase}/authorize?${q}`, { redirect: 'manual' }), verifier }
  }

  test('an app signs in with its document URL as client_id, without registering', async () => {
    const meta: any = await (await fetch(`${h.mcpBase}/.well-known/oauth-authorization-server`)).json()
    assert.equal(meta.client_id_metadata_document_supported, true)

    const { res, verifier } = await start()
    assert.equal(res.status, 200)
    const html = await res.text()
    assert.match(html, /Connect Example AI to Pewceps/)
    assert.match(html, /Requested by app\.example/)
    const request = /name="request" value="([^"]+)"/.exec(html)![1]
    const code = JSON.parse((await h.call('/api/mcp/code', 'POST')).text).code
    const ok = await fetch(`${h.mcpBase}/oauth/approve`, {
      method: 'POST', redirect: 'manual', headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams([['request', request], ['code', code], ['action', 'allow'], ['group', 'health'], ['group', 'workouts'], ['group', 'body'], ['group', 'nutrition']]).toString(),
    })
    const back = new URL(ok.headers.get('location')!)
    const t = await fetch(`${h.mcpBase}/token`, {
      method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'authorization_code', client_id: ID, code: back.searchParams.get('code')!, code_verifier: verifier, redirect_uri: REDIRECT }).toString(),
    })
    assert.equal(t.status, 200)
    // Read once for the whole sign-in, then cached.
    assert.deepEqual(fetched, [ID])
    assert.deepEqual((await h.get('/api/mcp')).apps.map((a: any) => [a.clientId, a.name]), [[ID, 'Example AI']])

    // After Disconnect the document is read again on the next sign-in.
    await h.call(`/api/mcp/apps/${encodeURIComponent(ID)}`, 'DELETE')
    assert.equal((await start()).res.status, 200)
    assert.equal(fetched.length, 2)
  })

  test('a redirect the document does not list, or a document that fails the rules, is refused', async () => {
    assert.equal((await start('https://evil.example/cb')).res.status, 400)
    h.access.auth.fetchDocument = async () => doc({ client_id: 'https://other.example/c' })
    const other = 'https://app2.example/c'
    const q = new URLSearchParams({ client_id: other, redirect_uri: REDIRECT, response_type: 'code', code_challenge: 'x'.repeat(43), code_challenge_method: 'S256' })
    const res = await fetch(`${h.mcpBase}/authorize?${q}`, { redirect: 'manual' })
    assert.equal(res.status, 400)
    assert.equal(((await res.json()) as any).error, 'invalid_client')
  })
})
