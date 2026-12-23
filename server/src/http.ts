export class HttpError extends Error {
  status: number
  /** The start of the answer's body, for callers that must tell one refusal from another. Never part of `message`. */
  detail: string
  constructor(status: number, message: string, detail = '') {
    super(message)
    this.status = status
    this.detail = detail
  }
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))

export interface RequestOptions {
  /** Sent as JSON, with POST unless `method` says otherwise. */
  body?: unknown
  method?: 'POST' | 'PUT'
  timeoutMs?: number
  /** Attempts after the first for a network error or 429/5xx; callers waiting on a person use fewer. */
  retries?: number
}

/** GET (or POST with a body) JSON from an upstream API. Errors never contain request headers, so keys cannot leak into logs. */
export async function getJson(service: string, url: URL, headers: Record<string, string>, opts: RequestOptions = {}): Promise<any> {
  const retries = opts.retries ?? 3
  const backoff = Number(process.env.RETRY_MS ?? 1000)
  for (let attempt = 0; ; attempt++) {
    let res: Response
    try {
      // redirect: 'error' keeps the API key header from following a redirect to another host.
      res = await fetch(url, {
        method: opts.body === undefined ? 'GET' : (opts.method ?? 'POST'),
        headers: opts.body === undefined ? headers : { ...headers, 'content-type': 'application/json' },
        body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
        redirect: 'error',
        signal: AbortSignal.timeout(opts.timeoutMs ?? 60_000),
      })
    } catch (e) {
      if (attempt < Math.min(2, retries)) {
        await sleep(backoff * (attempt + 1))
        continue
      }
      const cause = (e as Error & { cause?: Error }).cause?.message ?? (e as Error).message
      throw new HttpError(0, `Could not reach ${service} at ${url.origin}: ${cause}`)
    }
    if (res.ok) {
      try {
        return await res.json()
      } catch {
        throw new HttpError(res.status, `${service} did not return JSON. Check the URL.`)
      }
    }
    if ((res.status === 429 || res.status >= 500) && attempt < retries) {
      const after = Number(res.headers.get('retry-after'))
      await sleep(after > 0 ? Math.min(after, 60) * 1000 : backoff * (attempt + 1))
      continue
    }
    // Cut early: an error page can be large, and only the first words are ever shown.
    const detail = (await res.text().catch(() => '')).slice(0, 500)
    const hint = res.status === 401 || res.status === 403 ? ' (check the API key)' : ''
    throw new HttpError(res.status, `${service} answered HTTP ${res.status}${hint} for ${url.pathname}`, detail)
  }
}
