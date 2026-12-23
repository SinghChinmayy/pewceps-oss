import { getJson, HttpError } from './http.js'

const base = () => process.env.HEVY_BASE_URL || 'https://api.hevyapp.com'

function get(apiKey: string, path: string, params: Record<string, string> = {}) {
  const url = new URL(base() + path)
  for (const [k, v] of Object.entries(params)) url.searchParams.set(k, v)
  return getJson('Hevy', url, { 'api-key': apiKey })
}

export async function userName(apiKey: string): Promise<string> {
  const body = await get(apiKey, '/v1/user/info')
  return String(body?.data?.name ?? body?.data?.username ?? 'connected')
}

export interface Listing {
  items: any[]
  /** Hevy answered 404 to the first page: possibly "nothing there", so never a reason to delete. */
  missing: boolean
}

/** pageSize is 10 for workouts and measurements; the exercise list allows 100. */
export async function listAll(apiKey: string, path: string, listKey: string, params: Record<string, string> = {}, pageSize = 10): Promise<Listing> {
  const items: any[] = []
  for (let page = 1; ; page++) {
    let body: any
    try {
      body = await get(apiKey, path, { ...params, page: String(page), pageSize: String(pageSize) })
    } catch (e) {
      if (page === 1 && e instanceof HttpError && e.status === 404) return { items, missing: true }
      throw e
    }
    const list = body?.[listKey]
    if (!Array.isArray(list) || typeof body.page_count !== 'number') {
      throw new Error(`Hevy returned an unexpected response for ${path}`)
    }
    items.push(...list)
    if (page >= body.page_count) return { items, missing: false }
  }
}

// ---- Routines ----
// Routines are the only thing Pewceps ever writes to Hevy, and only from workouts/routine-push.ts.

/** Writes are never retried here: a retried POST could make a second routine. The caller decides what an unclear answer means. */
const WRITE_TIMEOUT_MS = 20_000

/** Hevy has answered with the routine itself, or (in some versions) a list of one. */
const unwrap = (body: any): any => (Array.isArray(body?.routine) ? body.routine[0] : body?.routine)

function routineFrom(body: any): any {
  const routine = unwrap(body)
  if (typeof routine?.id !== 'string' || typeof routine.updated_at !== 'string') throw new Error('Hevy returned an unexpected routine')
  return routine
}

/** Every routine in the account, newest page first as Hevy lists them. */
export const listRoutines = (apiKey: string) => listAll(apiKey, '/v1/routines', 'routines')

/** One routine, or null when Hevy says there is none (deleted in Hevy, or never ours). */
export async function getRoutine(apiKey: string, id: string): Promise<any | null> {
  try {
    return routineFrom(await get(apiKey, `/v1/routines/${encodeURIComponent(id)}`))
  } catch (e) {
    if (e instanceof HttpError && e.status === 404) return null
    throw e
  }
}

const write = (apiKey: string, method: 'POST' | 'PUT', path: string, routine: unknown) =>
  getJson('Hevy', new URL(base() + path), { 'api-key': apiKey }, { body: { routine }, method, retries: 0, timeoutMs: WRITE_TIMEOUT_MS }).then(routineFrom)

export const createRoutine = (apiKey: string, routine: unknown) => write(apiKey, 'POST', '/v1/routines', routine)

export const updateRoutine = (apiKey: string, id: string, routine: unknown) => write(apiKey, 'PUT', `/v1/routines/${encodeURIComponent(id)}`, routine)
