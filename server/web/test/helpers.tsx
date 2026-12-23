import { render, type RenderResult } from "@testing-library/react"
import type { ReactElement } from "react"
import { MemoryRouter, useLocation } from "react-router"
import { vi } from "vitest"

export interface Call {
  method: string
  /** Path and query, without /api. */
  path: string
  body?: any
}
export interface Reply {
  status?: number
  body?: unknown
}
export type Handler = Reply | ((call: Call) => Reply | Promise<Reply>)

/**
 * Replaces fetch, the only thing the pages talk to. A route is "METHOD /path": the path with its query is tried first,
 * then the path alone. Every call is recorded; a call with no route fails the test.
 */
export function mockApi(given: Record<string, Handler>) {
  // The Planner always shows the Hevy routine card; a test that is not about it gets one that is off and has no key.
  // Likewise the plan draft: none, with nothing missing, and the goal suggestion: none, and it can be asked for.
  // The weekly check-in is off, with nothing to show. Recovery is normal, with nothing to ask.
  const routes: Record<string, Handler> = { "GET /workouts/recovery": { body: { day: "2026-01-07", score: 72, level: "normal", parts: [], question: null, answer: null, hasPlan: true } }, "GET /workouts/checkin": { body: { enabled: false, hasPlan: true, helperOnline: true, next: null, canStartNow: false, current: null, last: null } }, "GET /workouts/draft": { body: { helperOnline: true, missing: [], job: null } }, "GET /workouts/goals": { body: { helperOnline: true, canAsk: true, reason: null, weight: { kg: 80, date: "2026-01-05" }, job: null } }, "GET /workouts/hevy-routine": { body: { enabled: false, state: "off", title: "Pewceps: next workout", sentAt: null, skipped: [], error: null, hasKey: false, hasRoutine: false, preview: [] } }, ...given }
  const calls: Call[] = []
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const full = String(input).replace(/^\/api/, "")
    const method = init?.method ?? "GET"
    const call: Call = { method, path: full, body: init?.body ? JSON.parse(String(init.body)) : undefined }
    calls.push(call)
    const handler = routes[`${method} ${full}`] ?? routes[`${method} ${full.split("?")[0]}`]
    if (!handler) throw new Error(`No mock for ${method} ${full}`)
    const reply = typeof handler === "function" ? await handler(call) : handler
    return new Response(JSON.stringify(reply.body ?? { ok: true }), { status: reply.status ?? 200, headers: { "content-type": "application/json" } })
  })
  vi.stubGlobal("fetch", fetchMock)
  return {
    calls,
    /** Calls to a path (query ignored), in order. */
    to: (method: string, path: string) => calls.filter((c) => c.method === method && c.path.split("?")[0] === path),
  }
}

/** A promise settled from outside, to hold a reply back. */
export function later<T = Reply>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => (resolve = r))
  return { promise, resolve }
}

function Where() {
  const { pathname, search } = useLocation()
  return <output data-testid="where">{pathname + search}</output>
}

export function renderAt(ui: ReactElement, url = "/"): RenderResult {
  return render(
    <MemoryRouter initialEntries={[url]}>
      {ui}
      <Where />
    </MemoryRouter>,
  )
}
