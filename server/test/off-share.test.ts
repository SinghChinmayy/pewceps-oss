import assert from 'node:assert/strict'
import { createServer, type IncomingHttpHeaders } from 'node:http'
import type { AddressInfo } from 'node:net'
import { after, afterEach, before, beforeEach, describe, test } from 'node:test'
import { offPayload, validBarcode } from '../src/nutrition/off-contribution.js'
import { backoffSeconds, OffSharer, planWrite, num } from '../src/nutrition/off-share.js'
import { harness, mcpConnect, mcpSignIn } from './helpers.js'

// Open Food Facts is never contacted: every request goes to this mock.
type Reply = { status: number; body: unknown; headers?: Record<string, string>; delayMs?: number }
interface Call { method: string; url: string; headers: IncomingHttpHeaders; raw: string }
const mock = {
  product: (_code: string): Reply => ({ status: 404, body: { status: 0 } }),
  write: (_form: URLSearchParams): Reply => ({ status: 200, body: { status: 1, status_verbose: 'fields saved' } }),
  calls: [] as Call[],
  get posts() {
    return this.calls.filter((c) => c.method === 'POST')
  },
  form: (c: Call) => new URLSearchParams(c.raw),
}
const upstream = createServer(async (req, res) => {
  let raw = ''
  for await (const chunk of req) raw += chunk
  mock.calls.push({ method: req.method!, url: req.url!, headers: req.headers, raw })
  const url = new URL(req.url!, 'http://x')
  let reply: Reply = { status: 404, body: {} }
  if (req.method === 'GET' && url.pathname.startsWith('/api/v2/product/')) reply = mock.product(url.pathname.split('/').pop()!.replace('.json', ''))
  else if (req.method === 'POST' && url.pathname === '/cgi/product_jqm2.pl') reply = mock.write(new URLSearchParams(raw))
  if (reply.delayMs) await new Promise((r) => setTimeout(r, reply.delayMs))
  res.writeHead(reply.status, { 'content-type': 'application/json', ...reply.headers })
  res.end(JSON.stringify(reply.body))
})
before(async () => {
  await new Promise<void>((r) => upstream.listen(0, '127.0.0.1', r))
  const base = `http://127.0.0.1:${(upstream.address() as AddressInfo).port}`
  process.env.OFF_WRITE_BASE_URL = base
  process.env.OFF_BASE_URL = base
  process.env.USDA_BASE_URL = base
})
after(() => {
  upstream.close()
  upstream.closeAllConnections()
})

const PASSWORD = 'pw-Secret-9f3k'
const ACCOUNT = { userId: 'pewceps-test', password: PASSWORD }

let h: Awaited<ReturnType<typeof harness>>
let call: Awaited<ReturnType<typeof mcpConnect>>['call']
let client: Awaited<ReturnType<typeof mcpConnect>>['client']
let logged: string[]
const realError = console.error
beforeEach(async () => {
  mock.calls = []
  mock.product = () => ({ status: 404, body: { status: 0 } })
  mock.write = () => ({ status: 200, body: { status: 1, status_verbose: 'fields saved' } })
  logged = []
  console.error = (...a: unknown[]) => void logged.push(a.map(String).join(' '))
  h = await harness()
  ;({ client, call } = await mcpConnect(h, (await mcpSignIn(h)).access))
})
afterEach(async () => {
  console.error = realError
  await client.close()
  await h.close()
})

const stated = (nutrient: string, value: number, unit = nutrient.endsWith('kcal') ? 'kcal' : nutrient.endsWith('_mg') ? 'mg' : 'g') => ({ nutrient, value, unit })
const count = async (table: string, where = 'true') => Number((await h.db.query(`select count(*) from ${table} where ${where}`)).rows[0].count)

/** A valid EAN-13 from 12 digits. */
function ean13(body: string) {
  const sum = [...body].reverse().reduce((s, d, i) => s + Number(d) * (i % 2 === 0 ? 3 : 1), 0)
  return body + ((10 - (sum % 10)) % 10)
}

const label = (n: number, extra: Record<string, unknown> = {}) => ({
  name: `Whey ${n}`,
  brand: 'Acme',
  barcode: ean13(`40000000${String(n).padStart(4, '0')}`),
  kind: 'package_label',
  serving: { quantity: 1, unit: 'scoop', grams: 32 },
  // Per 100 g: energy 375, protein 75, carbs 9.375, fat 4.688, sodium 406.25 mg.
  stated: [stated('energy_kcal', 120), stated('protein_g', 24), stated('carbs_g', 3), stated('fat_g', 1.5), stated('sodium_mg', 130)],
  ...extra,
})

async function save(input: Record<string, unknown>) {
  const draft = await call('prepare_food', input)
  const done = await call('confirm_save', { draft_id: draft.draft_id })
  return done.saved as { food_id: number; version_id: number; sharing?: string }
}
const enable = () => h.call('/api/connections/off', 'PUT', { ...ACCOUNT, acceptTerms: true, enabled: true })
const rows = async () => (await h.db.query('select * from off_contributions order by id')).rows
const worker = () => new OffSharer(h.db)
const productAt = (extra: Record<string, unknown>): Reply => ({ status: 200, body: { status: 1, product: { product_name: '', brands: '', serving_size: '', nutrition_data_per: '100g', nutriments: {}, ...extra } } })

describe('settings and queueing', () => {
  test('off by default: nothing is queued and the review says nothing about sharing', async () => {
    const input = label(1)
    const draft = await call('prepare_food', input)
    assert.equal(draft.review.will_share, undefined)
    assert.doesNotMatch(draft.next, /Open Food Facts/)
    const done = await call('confirm_save', { draft_id: draft.draft_id })
    assert.equal(done.saved.sharing, 'off')
    assert.equal(await count('off_contributions'), 0)
    assert.deepEqual((await h.get('/api/state')).off, { hasAccount: false, userId: null, enabled: false, termsAccepted: false, paused: false, counts: {} })
  })

  test('enabling needs an account and the terms, accepted once', async () => {
    const put = (body: object) => h.call('/api/connections/off', 'PUT', body)
    assert.equal((await put({ enabled: true, acceptTerms: true })).status, 400)
    assert.equal((await put({ ...ACCOUNT, enabled: true })).status, 400)
    assert.equal((await h.get('/api/state')).off.enabled, false)
    assert.equal((await put({ ...ACCOUNT, enabled: true, acceptTerms: true })).status, 200)
    let off = (await h.get('/api/state')).off
    assert.deepEqual({ ...off, counts: undefined }, { hasAccount: true, userId: 'pewceps-test', enabled: true, termsAccepted: true, paused: false, counts: undefined })
    // Off and on again needs no second tick.
    await put({ enabled: false })
    assert.equal((await put({ enabled: true })).status, 200)
    // A new user name needs its password again.
    assert.equal((await put({ userId: 'someone-else' })).status, 400)
    // The app id is made once and survives.
    const uuid = (await h.db.query("select value->>'appUuid' as u from settings where key = 'off'")).rows[0].u
    await put({ userId: 'someone-else', password: 'x' })
    assert.equal((await h.db.query("select value->>'appUuid' as u from settings where key = 'off'")).rows[0].u, uuid)
    assert.match(uuid, /^[0-9a-f-]{36}$/)
    off = (await h.get('/api/state')).off
    assert.equal(off.userId, 'someone-else')
  })

  test('tiny amounts are published as they are, never as 0', () => {
    assert.deepEqual([0, 0.0004, 0.00000123456, 2.4, 375, 12345.678, 100].map(num), ['0', '0.0004', '0.00000123456', '2.4', '375', '12345.7', '100'])
  })

  test('the payload is a whitelist of public package facts', async () => {
    const input = { ...label(2), aliases: ['whey gold'], serving: { quantity: 1, unit: 'scoop', grams: 32 }, stated: [...label(2).stated, stated('choline_mg', 5), stated('vitamin_d_ug', 400, 'IU')] }
    const leaky = { ...input, note: 'secret note', food_id: 7, client_id: 'c', meal: 'lunch', measures: [1] }
    const payload = offPayload(leaky as never)
    assert.deepEqual(Object.keys(payload).sort(), ['barcode', 'basis', 'brand', 'name', 'nutrients', 'per', 'serving_size'])
    assert.equal(payload.serving_size, '1 scoop (32 g)')
    assert.equal(payload.per, 'serving')
    assert.deepEqual(payload.basis, { quantity: 1, unit: 'scoop', grams: 32 })
    // Stated exactly (units kept); a nutrient Open Food Facts has no name for is left out.
    assert.deepEqual(payload.nutrients, [...label(2).stated, stated('vitamin_d_ug', 400, 'IU')])
    assert.equal(offPayload({ ...label(2), serving: { quantity: 100, unit: 'g', grams: 100 } } as never).per, '100g')

    await enable()
    const saved = await save({ ...input, aliases: ['whey gold'] })
    assert.equal(saved.sharing, 'queued')
    const [row] = await rows()
    assert.deepEqual(Object.keys(row.payload).sort(), ['barcode', 'basis', 'brand', 'name', 'nutrients', 'per', 'serving_size'])
    assert.doesNotMatch(JSON.stringify(row.payload), /whey gold|food_id|client/)
    assert.equal(row.food_id, saved.food_id)
    assert.equal(row.food_version_id, saved.version_id)
    assert.equal(row.status, 'queued')
  })

  test('the saved food survives any trouble with the queue', async () => {
    await enable()
    await h.db.query('alter table off_contributions rename to off_gone')
    const saved = await save(label(3))
    assert.equal(saved.sharing, 'not_eligible')
    assert.equal(await count('foods'), 1)
    assert.equal(await count('food_versions'), 1)
    assert.ok(logged.some((l) => /queue/.test(l)))
    assert.ok(!logged.join('\n').includes(PASSWORD))
  })

  test('a bad check digit, no barcode, or a personal food is not shared', async () => {
    await enable()
    const good = label(4)
    const bad = await call('prepare_food', { ...good, barcode: good.barcode.slice(0, 12) + ((Number(good.barcode[12]) + 1) % 10) })
    assert.equal(bad.review.will_share, undefined)
    assert.equal((await call('confirm_save', { draft_id: bad.draft_id })).saved.sharing, 'not_eligible')
    assert.equal((await save({ ...label(5), barcode: undefined })).sharing, 'not_eligible')
    assert.equal((await save({ ...label(6), kind: 'personal' })).sharing, undefined)
    assert.equal(await count('off_contributions'), 0)
    for (const [code, ok] of [['4006381333931', true], ['96385074', true], ['036000291452', true], ['00012345678905', true], ['4006381333932', false], ['123456789', false], ['abcdefgh', false]] as const) {
      assert.equal(validBarcode(code), ok, code)
    }
  })

  test('the review says it will share, and confirming twice queues once; an update queues its own version', async () => {
    await enable()
    const draft = await call('prepare_food', label(7))
    assert.equal(draft.review.will_share, true)
    assert.match(draft.next, /public/)
    const first = await call('confirm_save', { draft_id: draft.draft_id })
    const again = await call('confirm_save', { draft_id: draft.draft_id })
    assert.equal(again.already_saved, true)
    assert.deepEqual(again.saved, first.saved)
    assert.equal(first.saved.sharing, 'queued')
    assert.equal(await count('off_contributions'), 1)
    // Another app still cannot confirm it.
    const other = await mcpConnect(h, (await mcpSignIn(h, 'Other AI')).access)
    const mine = await call('prepare_food', label(8))
    await assert.rejects(other.call('confirm_save', { draft_id: mine.draft_id }), /another app/)
    await other.client.close()
    assert.equal(await count('off_contributions'), 1)
    const next = await save({ ...label(7), stated: [stated('energy_kcal', 121), stated('protein_g', 24)] })
    assert.equal(next.sharing, 'queued')
    assert.equal(await count('off_contributions'), 2)
    // The version it corrects was not sent yet, so it never goes out.
    assert.deepEqual((await rows()).map((r) => r.status), ['cancelled', 'queued'])
  })

  test('turning sharing off or removing the account cancels what is queued, and nothing is sent', async () => {
    await enable()
    await save(label(9))
    await save(label(10))
    await h.call('/api/connections/off', 'PUT', { enabled: false })
    assert.deepEqual((await rows()).map((r) => r.status), ['cancelled', 'cancelled'])
    await worker().run()
    assert.equal(mock.calls.length, 0)
    await h.call('/api/connections/off', 'PUT', { enabled: true })
    await save(label(11))
    assert.equal((await rows()).at(-1).status, 'queued')
    assert.equal((await h.call('/api/connections/off', 'DELETE')).status, 200)
    assert.equal((await rows()).at(-1).status, 'cancelled')
    const off = (await h.get('/api/state')).off
    assert.equal(off.hasAccount, false)
    assert.equal(off.enabled, false)
    assert.deepEqual(off.counts, { cancelled: 3 })
    await worker().run()
    assert.equal(mock.calls.length, 0)
  })
})

describe('what is written', () => {
  test('a product Open Food Facts does not know gets everything, in a form body that holds the password and not the URL', async () => {
    await enable()
    const input = label(20)
    await save(input)
    await worker().run()
    assert.equal(mock.posts.length, 1)
    const post = mock.posts[0]
    assert.equal(post.url, '/cgi/product_jqm2.pl')
    assert.match(post.headers['content-type']!, /application\/x-www-form-urlencoded/)
    assert.equal(post.headers.authorization, undefined)
    const f = mock.form(post)
    assert.equal(f.get('code'), input.barcode)
    assert.equal(f.get('user_id'), ACCOUNT.userId)
    assert.equal(f.get('password'), PASSWORD)
    assert.equal(f.get('app_name'), 'Pewceps')
    assert.ok(f.get('app_version') && f.get('app_uuid') && f.get('comment'))
    assert.equal(f.get('product_name'), 'Whey 20')
    assert.equal(f.get('brands'), 'Acme')
    assert.equal(f.get('serving_size'), '1 scoop (32 g)')
    assert.equal(f.get('nutrition_data_per'), 'serving')
    assert.equal(f.get('nutriment_proteins'), '24')
    assert.equal(f.get('nutriment_proteins_unit'), 'g')
    assert.equal(f.get('nutriment_energy-kcal'), '120')
    assert.equal(f.get('nutriment_energy-kcal_unit'), 'kcal')
    assert.equal(f.get('nutriment_sodium'), '130')
    assert.equal(f.get('nutriment_sodium_unit'), 'mg')
    assert.ok(!f.has('image') && !f.has('imgupload_front'))
    for (const c of mock.calls) assert.ok(!c.url.includes(PASSWORD) && !c.url.includes('password'), c.url)
    assert.equal((await rows())[0].status, 'sent')
  })

  test('only what is missing is filled: a name, brand or nutrient already there is never touched', async () => {
    await enable()
    const input = label(21)
    mock.product = () => productAt({ product_name: 'Their name', brands: 'Their brand', nutriments: { 'energy-kcal_100g': 375, proteins_100g: 74 } })
    await save(input)
    await worker().run()
    const f = mock.form(mock.posts[0])
    assert.equal(f.get('product_name'), null)
    assert.equal(f.get('brands'), null)
    assert.equal(f.get('nutriment_energy-kcal'), null)
    assert.equal(f.get('nutriment_proteins'), null)
    // Converted to Open Food Facts' basis (per 100 g) through the serving's 32 g.
    assert.equal(f.get('nutrition_data_per'), '100g')
    assert.equal(f.get('nutriment_carbohydrates'), '9.375')
    assert.equal(f.get('nutriment_fat'), '4.6875')
    assert.equal(f.get('nutriment_sodium'), '406.25')
    assert.equal(f.get('nutriment_sodium_unit'), 'mg')
    assert.equal(f.get('serving_size'), '1 scoop (32 g)')
    assert.equal((await rows())[0].status, 'sent')
  })

  test('a different value there is a conflict: nothing is sent and the nutrients are named', async () => {
    await enable()
    mock.product = () => productAt({ product_name: 'X', brands: 'Y', nutriments: { 'energy-kcal_100g': 375, proteins_100g: 50, sodium_100g: 0.2 } })
    await save(label(22))
    await worker().run()
    assert.equal(mock.posts.length, 0)
    const [row] = await rows()
    assert.equal(row.status, 'conflict')
    assert.match(row.last_error, /protein, sodium/)
    assert.match(row.last_error, /Nothing was sent/)
  })

  test('everything already there is unchanged', async () => {
    await enable()
    mock.product = () =>
      productAt({
        product_name: 'Whey',
        brands: 'Acme',
        serving_size: '32 g',
        nutriments: { 'energy-kcal_100g': 375, proteins_100g: 75, carbohydrates_100g: 9.38, fat_100g: 4.69, sodium_100g: 0.40625 },
      })
    await save(label(23))
    await worker().run()
    assert.equal(mock.posts.length, 0)
    assert.equal((await rows())[0].status, 'unchanged')
  })

  test('another basis is converted only through grams or ml, else it is a conflict', async () => {
    // Open Food Facts keeps this product per serving of 50 g: our 32 g scoop becomes 50 g worth.
    const product = (productAt({ product_name: 'X', brands: 'Y', serving_size: '50 g', serving_quantity: 50, nutrition_data_per: 'serving', nutriments: { proteins_100g: 75 } }).body as any).product
    const plan = planWrite(offPayload(label(24) as never), product)
    assert.equal(plan.action, 'send')
    if (plan.action === 'send') {
      assert.equal(plan.fields.nutrition_data_per, 'serving')
      assert.equal(plan.fields.nutriment_carbohydrates, '4.6875')
    }
    // No weight for the scoop: it cannot be compared with what they have.
    const noWeight = offPayload({ ...label(25), serving: { quantity: 1, unit: 'scoop' } } as never)
    assert.equal(planWrite(noWeight, product).action, 'conflict')
    // Their basis is per serving but without its weight.
    const unknown = { ...product, serving_quantity: undefined }
    assert.equal(planWrite(offPayload(label(26) as never), unknown).action, 'conflict')
  })
})

describe('retries and the queue', () => {
  test('server trouble retries with a doubling backoff, then sends', async () => {
    await enable()
    const replies: Reply[] = [{ status: 503, body: {} }, { status: 429, body: {} }, { status: 200, body: { status: 1 } }]
    mock.write = () => replies.shift()!
    await save(label(30))
    const wait = async () => Number((await h.db.query('select extract(epoch from next_attempt_at - now()) as s from off_contributions')).rows[0].s)
    await worker().run()
    let [row] = await rows()
    assert.equal(row.status, 'queued')
    assert.equal(row.attempts, 1)
    assert.match(row.last_error, /503/)
    assert.ok((await wait()) > 50 && (await wait()) <= 60)
    // Not due yet: nothing is sent.
    await worker().run()
    assert.equal(mock.posts.length, 1)
    await h.db.query('update off_contributions set next_attempt_at = now()')
    await worker().run()
    ;[row] = await rows()
    assert.equal(row.attempts, 2)
    assert.ok((await wait()) > 110 && (await wait()) <= 120)
    await h.db.query('update off_contributions set next_attempt_at = now()')
    await worker().run()
    ;[row] = await rows()
    assert.deepEqual([row.status, row.attempts, row.last_error], ['sent', 3, null])
    assert.deepEqual([1, 2, 3, 4, 9, 10].map(backoffSeconds), [60, 120, 240, 480, 15360, 21600])
  })

  test('ten tries and it is failed; Retry puts it back', async () => {
    await enable()
    mock.write = () => ({ status: 500, body: {} })
    await save(label(31))
    for (let i = 0; i < 10; i++) {
      await h.db.query('update off_contributions set next_attempt_at = now()')
      await worker().run()
    }
    const [row] = await rows()
    assert.equal(row.status, 'failed')
    assert.equal(row.attempts, 10)
    assert.match(row.last_error, /Gave up after 10/)
    assert.equal(mock.posts.length, 10)
    const list = (await h.get('/api/off/contributions')).contributions
    assert.deepEqual(Object.keys(list[0]).sort(), ['barcode', 'error', 'id', 'name', 'status', 'updated'])
    assert.equal(list[0].name, 'Whey 31')
    assert.equal((await h.call(`/api/off/contributions/${row.id}/retry`, 'POST')).status, 200)
    assert.equal((await h.call(`/api/off/contributions/${row.id}/retry`, 'POST')).status, 400)
    assert.equal((await h.call('/api/off/contributions/9999/retry', 'POST')).status, 404)
    mock.write = () => ({ status: 200, body: { status: 1 } })
    await worker().run()
    assert.equal((await rows())[0].status, 'sent')
  })

  test('a refused account pauses the queue until the account is changed', async () => {
    await enable()
    mock.write = () => ({ status: 401, body: {} })
    await save(label(32))
    await save(label(33))
    await worker().run()
    let all = await rows()
    assert.deepEqual(all.map((r) => r.status), ['failed', 'queued'])
    assert.match(all[0].last_error, /refused the account/)
    assert.equal(mock.posts.length, 1)
    assert.equal((await h.get('/api/state')).off.paused, true)
    // Paused: later runs send nothing.
    mock.write = () => ({ status: 200, body: { status: 1 } })
    await worker().run()
    assert.equal(mock.posts.length, 1)
    // A new password un-pauses it; the failed one waits for Retry.
    await h.call('/api/connections/off', 'PUT', { password: 'new-password-1' })
    assert.equal((await h.get('/api/state')).off.paused, false)
    await worker().run()
    all = await rows()
    assert.deepEqual(all.map((r) => r.status), ['failed', 'sent'])
    // The same for a 200 that says the login is wrong.
    mock.write = () => ({ status: 200, body: { status: 0, status_verbose: 'no user or invalid password' } })
    await save(label(34))
    await worker().run()
    assert.equal((await rows())[2].status, 'failed')
    assert.equal((await h.get('/api/state')).off.paused, true)
  })

  test('other client errors fail that label only; redirects are refused', async () => {
    await enable()
    mock.write = () => ({ status: 400, body: {} })
    await save(label(35))
    await worker().run()
    assert.equal((await rows())[0].status, 'failed')
    assert.equal((await h.get('/api/state')).off.paused, false)
    mock.write = () => ({ status: 302, body: {}, headers: { location: 'http://127.0.0.1:1/elsewhere' } })
    await save(label(36))
    await worker().run()
    const r = (await rows())[1]
    assert.equal(r.status, 'failed')
    assert.match(r.last_error, /redirect/)
    assert.equal(mock.calls.filter((c) => c.url.includes('elsewhere')).length, 0)
    mock.write = () => ({ status: 200, body: { status: 0, status_verbose: 'bad field' } })
    await save(label(37))
    await worker().run()
    assert.equal((await rows())[2].status, 'failed')
  })

  test('two workers at once send a label once; a label stuck sending is requeued after ten minutes', async () => {
    await enable()
    mock.write = () => ({ status: 200, body: { status: 1 }, delayMs: 150 })
    for (const n of [40, 41, 42]) await save(label(n))
    await Promise.all([worker().run(), worker().run()])
    assert.equal(mock.posts.length, 3)
    assert.deepEqual(new Set(mock.posts.map((p) => mock.form(p).get('code'))).size, 3)
    assert.deepEqual((await rows()).map((r) => [r.status, r.attempts]), [['sent', 1], ['sent', 1], ['sent', 1]])

    await save(label(43))
    await h.db.query("update off_contributions set status = 'sending', updated_at = now() - interval '5 minutes' where id = (select max(id) from off_contributions)")
    await worker().run()
    assert.equal(mock.posts.length, 3)
    await h.db.query("update off_contributions set updated_at = now() - interval '11 minutes' where status = 'sending'")
    await worker().run()
    assert.equal(mock.posts.length, 4)
    assert.equal((await rows()).at(-1).status, 'sent')
  })

  test('the password is nowhere but the stored account and the write body', async () => {
    await enable()
    mock.write = () => ({ status: 200, body: { status: 0, status_verbose: `rejected for ${PASSWORD}` } })
    await save(label(50))
    await worker().run()
    mock.write = () => ({ status: 500, body: { echo: PASSWORD } })
    await save(label(51))
    await worker().run()
    const seen = [
      JSON.stringify(await h.get('/api/state')),
      JSON.stringify(await h.get('/api/off/contributions')),
      JSON.stringify((await h.db.query('select * from off_contributions')).rows),
      JSON.stringify(await call('get_sharing_status')),
      logged.join('\n'),
      ...mock.calls.map((c) => c.url),
    ].join('\n')
    assert.ok(!seen.includes(PASSWORD))
    assert.ok(logged.length > 0)
    assert.equal(mock.form(mock.posts[0]).get('password'), PASSWORD)
    // The mock saw the password only in POST bodies.
    assert.ok(mock.calls.every((c) => c.method === 'POST' || !c.raw.includes(PASSWORD)))
  })
})

describe('assistants and ports', () => {
  test('get_sharing_status tells the assistant, for all labels or one food', async () => {
    assert.deepEqual(await call('get_sharing_status'), { enabled: false, paused: false, contributions: [] })
    await enable()
    const a = await save(label(60))
    await save(label(61))
    await worker().run()
    const all = await call('get_sharing_status')
    assert.equal(all.enabled, true)
    assert.deepEqual(all.contributions.map((c: any) => [c.name, c.status]), [['Whey 61', 'sent'], ['Whey 60', 'sent']])
    const one = await call('get_sharing_status', { food_id: a.food_id })
    assert.deepEqual(one.contributions.map((c: any) => c.name), ['Whey 60'])
    assert.ok(!JSON.stringify(all).includes(ACCOUNT.userId))
  })

  test('the sharing routes exist on the private port only', async () => {
    for (const [method, path] of [['GET', '/api/off/contributions'], ['PUT', '/api/connections/off'], ['DELETE', '/api/connections/off'], ['POST', '/api/off/contributions/1/retry'], ['GET', '/api/state']] as const) {
      const res = await fetch(h.mcpBase + path, { method, headers: { 'content-type': 'application/json' }, body: method === 'GET' ? undefined : '{}' })
      assert.equal(res.status, 404, `${method} ${path}`)
      await res.arrayBuffer()
    }
    assert.equal((await h.call('/api/off/contributions')).status, 200)
  })
})
