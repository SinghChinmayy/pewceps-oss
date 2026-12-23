import { getJson } from './http.js'

const NAME = 'Open Wearables'

export interface OwConnection { baseUrl: string; apiKey: string }

/** Accepts "host:8000", a trailing slash or a pasted ".../api/v1". */
export function normalizeBaseUrl(input: string): string {
  let s = input.trim()
  if (!/^[a-z]+:\/\//i.test(s)) s = `http://${s}`
  const url = new URL(s)
  if (url.protocol !== 'http:' && url.protocol !== 'https:') throw new Error('Use an http or https URL')
  return (url.origin + url.pathname).replace(/\/+$/, '').replace(/\/api(\/v1)?$/, '')
}

function get(c: OwConnection, path: string, params: Record<string, string>) {
  const url = new URL(`${c.baseUrl}/api/v1${path}`)
  for (const [k, v] of Object.entries(params)) url.searchParams.set(k, v)
  return getJson(NAME, url, { 'X-Open-Wearables-API-Key': c.apiKey })
}

export async function listUsers(c: OwConnection): Promise<{ id: string; name: string }[]> {
  const users: { id: string; name: string }[] = []
  for (let page = 1; ; page++) {
    const body = await get(c, '/users', { page: String(page), limit: '100' })
    if (!Array.isArray(body?.items)) throw new Error(`${NAME} returned an unexpected user list`)
    for (const u of body.items) {
      const full = [u.first_name, u.last_name].filter(Boolean).join(' ')
      users.push({ id: String(u.id), name: full || u.email || u.external_user_id || String(u.id) })
    }
    if (!body.has_next) return users
  }
}

/** Follows cursor pagination of the timeseries and event endpoints. */
export async function* pages(c: OwConnection, path: string, params: Record<string, string>): AsyncGenerator<any[]> {
  let cursor: string | undefined
  for (;;) {
    const body = await get(c, path, { ...params, ...(cursor ? { cursor } : {}) })
    if (!Array.isArray(body?.data) || !body.pagination) throw new Error(`${NAME} returned an unexpected response for ${path}`)
    yield body.data
    if (!body.pagination.has_more) return
    const next = body.pagination.next_cursor
    if (!next || next === cursor) throw new Error(`${NAME} pagination did not advance for ${path}`)
    cursor = next
  }
}
