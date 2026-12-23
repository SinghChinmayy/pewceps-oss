import { act, cleanup, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test, vi } from "vitest"
import type { Checkin } from "@/lib/api"
import { formatDay } from "@/lib/format"
import { MakePlanDialog, useDraft } from "@/pages/MakePlan"
import { WeeklyCheckin } from "@/pages/WeeklyCheckin"
import { WorkoutPlanner } from "@/pages/WorkoutPlanner"
import { checkinChange, checkinCurrent, checkinView, painData, planner, progress } from "./fixtures"
import { later, mockApi, renderAt, type Reply } from "./helpers"

function Card({ onApplied = () => {} }: { onApplied?: () => void }) {
  const draft = useDraft(() => {})
  return (
    <>
      <WeeklyCheckin draft={draft} onApplied={onApplied} />
      <MakePlanDialog draft={draft} />
    </>
  )
}

/** The card with a check-in view that the test can change: `state.view` is what GET answers. */
function show(initial: Checkin, routes: Parameters<typeof mockApi>[0] = {}, onApplied?: () => void) {
  const state = { view: initial }
  const api = mockApi({ "GET /workouts/checkin": () => ({ body: state.view }), ...routes })
  renderAt(<Card onApplied={onApplied} />)
  return { state, api }
}
const card = () => screen.findByRole("region", { name: "Weekly check-in" })
const SENT = "This sends your plan, how the week went, soreness and pain notes to Claude, made by Anthropic."

describe("off", () => {
  test("says what it does and what it sends, and turns on with one button", async () => {
    const u = userEvent.setup()
    const { state, api } = show(checkinView({ enabled: false }), { "POST /workouts/checkin/enable": () => ({ body: (state.view = checkinView()) }) })
    const c = within(await card())
    expect(c.getByText("Weekly check-in")).toBeTruthy()
    expect(c.getByText("At the end of each training week Pewceps looks at how it went and suggests changes for the next one. You choose what to use.")).toBeTruthy()
    expect(c.getByText(SENT)).toBeTruthy()
    expect(c.queryByRole("button", { name: "Turn off" })).toBeNull()
    expect(c.queryByRole("button", { name: "Check in now" })).toBeNull()
    await u.click(c.getByRole("button", { name: "Turn on" }))
    expect(await c.findByRole("button", { name: "Turn off" })).toBeTruthy()
    expect(api.to("POST", "/workouts/checkin/enable")).toHaveLength(1)
    expect(c.queryByText(SENT)).toBeNull()
  })

  test("there is nothing to show without a plan", async () => {
    show(checkinView({ hasPlan: false, enabled: false }))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Weekly check-in" })).toBeNull())
    expect(screen.queryByText("Weekly check-in")).toBeNull()
    expect(screen.queryByRole("button", { name: "Turn on" })).toBeNull()
  })
})

describe("on and not due", () => {
  test("says when the next one comes, the last decided one, and turns off", async () => {
    const u = userEvent.setup()
    const { state, api } = show(checkinView({ last: { week: "2025-12-29", status: "kept", text: "You kept your plan after your check-in for the week of 29 Dec." } }), {
      "POST /workouts/checkin/disable": () => ({ body: (state.view = checkinView({ enabled: false })) }),
    })
    const c = within(await card())
    expect(c.getByText("Your next check-in comes after your last workout this week, or on Sunday evening.")).toBeTruthy()
    expect(c.getByText("You kept your plan after your check-in for the week of 29 Dec.")).toBeTruthy()
    expect(c.queryByRole("button", { name: "Check in now" })).toBeNull()
    await u.click(c.getByRole("button", { name: "Turn off" }))
    expect(await c.findByRole("button", { name: "Turn on" })).toBeTruthy()
    expect(api.to("POST", "/workouts/checkin/disable")).toHaveLength(1)
  })

  test("says next week when this week gets none, and that none comes when the plan does not run", async () => {
    show(checkinView({ next: "2999-01-07" }))
    expect(await within(await card()).findByText("Your next check-in comes at the end of next week.")).toBeTruthy()
    cleanup()
    show(checkinView({ next: null }))
    expect(await within(await card()).findByText("No check-in is coming up, because your plan has ended or has not started.")).toBeTruthy()
  })

  test("Check in now is there when it can start, and makes the check-in", async () => {
    const u = userEvent.setup()
    const { state, api } = show(checkinView({ canStartNow: true }), {
      "POST /workouts/checkin/now": () => ({ body: (state.view = checkinView({ current: checkinCurrent({ status: "waiting", summary: null, changes: [], startsOn: null }) })) }),
    })
    const c = within(await card())
    await u.click(await c.findByRole("button", { name: "Check in now" }))
    expect(await c.findByText("Looking at your week.")).toBeTruthy()
    expect(api.to("POST", "/workouts/checkin/now")).toHaveLength(1)
    expect(c.queryByRole("button", { name: "Check in now" })).toBeNull()
  })
})

describe("being written", () => {
  test("with the helper on: looking at the week, with a spinner and a status", async () => {
    show(checkinView({ current: checkinCurrent({ status: "waiting", summary: null, changes: [], startsOn: null }) }))
    const c = within(await card())
    const status = await c.findByRole("status")
    expect(status.textContent).toBe("Looking at your week.")
    expect(c.getByRole("button", { name: "Turn off" })).toBeTruthy()
    expect(status.querySelector("[role=presentation]")).not.toBeNull()
  })

  test("with the helper off it says so, and checks again every 3 seconds, then every 30 when it is ready", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { state, api } = show(checkinView({ helperOnline: false, current: checkinCurrent({ status: "waiting", summary: null, changes: [], startsOn: null }) }))
    const c = within(await card())
    expect(await c.findByText("Waiting for the AI helper on your Mac.")).toBeTruthy()
    expect(c.getByRole("status").querySelector("[role=presentation]")).toBeNull()
    const calls = () => api.to("GET", "/workouts/checkin").length
    const before = calls()
    await act(async () => void (await vi.advanceTimersByTimeAsync(3_100)))
    expect(calls()).toBeGreaterThan(before)
    state.view = checkinView({ current: checkinCurrent() })
    await act(async () => void (await vi.advanceTimersByTimeAsync(3_100)))
    expect(await c.findByText("Starts Monday,", { exact: false })).toBeTruthy()
    const ready = calls()
    await act(async () => void (await vi.advanceTimersByTimeAsync(10_000)))
    expect(calls()).toBe(ready)
    await act(async () => void (await vi.advanceTimersByTimeAsync(21_000)))
    expect(calls()).toBeGreaterThan(ready)
  })
})

describe("failed", () => {
  const failed = () => checkinView({ current: checkinCurrent({ status: "failed", error: "Claude is not signed in on this Mac.", summary: null, changes: [], startsOn: null }) })

  test("shows why, tries again, or keeps the plan", async () => {
    const u = userEvent.setup()
    const { state, api } = show(failed(), {
      "POST /workouts/checkin/retry": () => ({ body: (state.view = checkinView({ current: checkinCurrent({ status: "waiting", summary: null, changes: [], startsOn: null }) })) }),
    })
    const c = within(await card())
    expect(await c.findByText("Claude is not signed in on this Mac.")).toBeTruthy()
    await u.click(c.getByRole("button", { name: "Try again" }))
    expect(await c.findByText("Looking at your week.")).toBeTruthy()
    expect(api.to("POST", "/workouts/checkin/retry")).toHaveLength(1)
  })

  test("Keep the plan decides it", async () => {
    const u = userEvent.setup()
    const { state, api } = show(failed(), {
      "POST /workouts/checkin/2026-01-05/keep": () => ({ body: (state.view = checkinView({ last: { week: "2026-01-05", status: "kept", text: "You kept your plan after your check-in for the week of 5 Jan." } })) && { ok: true } }),
    })
    const c = within(await card())
    await u.click(await c.findByRole("button", { name: "Keep the plan" }))
    expect(await c.findByText("You kept your plan after your check-in for the week of 5 Jan.")).toBeTruthy()
    expect(api.to("POST", "/workouts/checkin/2026-01-05/keep")).toHaveLength(1)
  })

  test("a refusal is shown, and the buttons can be used again", async () => {
    const u = userEvent.setup()
    let refuse = true
    show(failed(), { "POST /workouts/checkin/retry": () => (refuse ? { status: 409, body: { error: "Your plan changed after this check-in." } } : { body: failed() }) })
    const c = within(await card())
    await u.click(await c.findByRole("button", { name: "Try again" }))
    expect(await c.findByText("Your plan changed after this check-in.")).toBeTruthy()
    expect((c.getByRole("button", { name: "Try again" }) as HTMLButtonElement).disabled).toBe(false)
    refuse = false
    await u.click(c.getByRole("button", { name: "Try again" }))
    await waitFor(() => expect(c.queryByText("Your plan changed after this check-in.")).toBeNull())
  })
})

describe("ready", () => {
  test("with no changes: the summary, how the week went on request, and Done", async () => {
    const u = userEvent.setup()
    const { state, api } = show(checkinView({ current: checkinCurrent({ changes: [], startsOn: null, summary: "You did 4 of 4 workouts and nothing needs to change. Keep going with the plan." }) }), {
      "POST /workouts/checkin/2026-01-05/keep": () => ({ body: (state.view = checkinView({})) && { ok: true } }),
    })
    const c = within(await card())
    expect(await c.findByText("You did 4 of 4 workouts and nothing needs to change. Keep going with the plan.")).toBeTruthy()
    expect(c.getByText(`The week of ${formatDay("2026-01-05", false)}`)).toBeTruthy()
    expect(c.queryByRole("list", { name: "Changes" })).toBeNull()
    expect(c.queryByText(/Starts Monday/)).toBeNull()
    expect(c.queryByRole("button", { name: "Make a new plan" })).toBeNull()
    await u.click(c.getByRole("button", { name: "How the week went" }))
    const list = within(await c.findByRole("list", { name: "How the week went" }))
    expect(list.getAllByRole("listitem").map((li) => li.textContent)).toEqual(["You did 3 of 3 workouts.", "Lat Pulldown: your best estimated one-rep max is 80 kg."])
    await u.click(c.getByRole("button", { name: "Done" }))
    await waitFor(() => expect(api.to("POST", "/workouts/checkin/2026-01-05/keep")).toHaveLength(1))
    await waitFor(() => expect(c.queryByRole("button", { name: "Done" })).toBeNull())
  })

  test("a finished plan says so and offers a new plan, or Done", async () => {
    const u = userEvent.setup()
    show(checkinView({ current: checkinCurrent({ finished: true, changes: [], startsOn: null, summary: "You did 3 of 3 workouts in the last week. Your plan is finished. Make a new plan to keep going." }) }))
    const c = within(await card())
    expect(await c.findByText(/Your plan is finished\. Make a new plan to keep going\./)).toBeTruthy()
    expect(c.getByRole("button", { name: "Done" }).getAttribute("data-variant")).toBe("outline")
    const make = (await c.findByRole("button", { name: "Make a new plan" })) as HTMLButtonElement
    await waitFor(() => expect(make.disabled).toBe(false))
    await u.click(make)
    expect(await screen.findByRole("dialog")).toBeTruthy()
  })

  test("with changes: one ticked row each, the code's why, the AI's reason, and the start", async () => {
    show(checkinView({ current: checkinCurrent({ changes: [checkinChange(), checkinChange({ id: "easier_week", kind: "easier_week", title: "Make next week easier: fewer sets, same weights", why: "Your muscles were very sore.", reason: "A lighter week helps." })] }) }))
    const c = within(await card())
    const list = within(await c.findByRole("list", { name: "Changes" }))
    const rows = list.getAllByRole("listitem")
    expect(rows).toHaveLength(2)
    const first = within(rows[0])
    const box = first.getByRole("checkbox", { name: "Lat Pulldown: 3 → 4 sets" }) as HTMLInputElement
    expect(box.checked).toBe(true)
    expect(first.getByText("Lat Pulldown has stopped going up.")).toBeTruthy()
    expect(first.getByText("It has been flat for a month.").className).toContain("text-muted-foreground")
    expect(within(rows[1]).getByRole("checkbox", { name: "Make next week easier: fewer sets, same weights" })).toBeTruthy()
    expect(c.getByText(`Starts Monday, ${formatDay("2026-01-12", false)}.`)).toBeTruthy()
    expect(c.getByRole("button", { name: "Apply 2 changes" })).toBeTruthy()
    expect(c.getByRole("button", { name: "Keep the plan" })).toBeTruthy()
  })

  test("Apply counts what is ticked, is off at none, and sends the ticked ones only", async () => {
    const u = userEvent.setup()
    const onApplied = vi.fn()
    const changes = [checkinChange(), checkinChange({ id: "remove_set:1-1", kind: "remove_set", title: "Curl: 2 → 1 set" }), checkinChange({ id: "more_reps:0-2", kind: "more_reps", title: "Dip: 8–12 → 10–14 reps" })]
    const { state, api } = show(checkinView({ current: checkinCurrent({ changes }) }), {
      "POST /workouts/checkin/2026-01-05/apply": () => ({ body: (state.view = checkinView({ last: { week: "2026-01-05", status: "applied", text: "You used 2 changes from your check-in for the week of 5 Jan." } })) && { ok: true } }),
    }, onApplied)
    const c = within(await card())
    const apply = async (name: string) => (await c.findByRole("button", { name })) as HTMLButtonElement
    await u.click(c.getByRole("checkbox", { name: "Curl: 2 → 1 set" }))
    expect((await apply("Apply 2 changes")).disabled).toBe(false)
    await u.click(c.getByRole("checkbox", { name: "Dip: 8–12 → 10–14 reps" }))
    expect((await apply("Apply 1 change")).disabled).toBe(false)
    await u.click(c.getByRole("checkbox", { name: "Lat Pulldown: 3 → 4 sets" }))
    expect((await apply("Apply 0 changes")).disabled).toBe(true)
    await u.click(c.getByRole("checkbox", { name: "Dip: 8–12 → 10–14 reps" }))
    await u.click(c.getByRole("checkbox", { name: "Lat Pulldown: 3 → 4 sets" }))
    await u.click(await apply("Apply 2 changes"))
    expect(await c.findByText("You used 2 changes from your check-in for the week of 5 Jan.")).toBeTruthy()
    expect(api.to("POST", "/workouts/checkin/2026-01-05/apply").map((x) => x.body)).toEqual([{ chosen: [{ option: "add_set:0-0" }, { option: "more_reps:0-2" }] }])
    expect(onApplied).toHaveBeenCalledOnce()
  })

  test("a swap shows its choices with the AI's chosen, and sends the one picked", async () => {
    const u = userEvent.setup()
    const choices = [{ id: "H1", title: "Hip Thrust (Barbell)" }, { id: "H2", title: "Glute Bridge" }]
    const { api } = show(checkinView({ current: checkinCurrent({ changes: [checkinChange({ id: "swap:0-0", kind: "swap", title: "Swap Hip Thrust for", choices, choice: "H1" })] }) }), {
      "POST /workouts/checkin/2026-01-05/apply": () => ({ body: { ok: true } }),
    })
    const c = within(await card())
    const select = (await c.findByRole("combobox", { name: "Exercise to use: Swap Hip Thrust for" })) as HTMLSelectElement
    expect(select.value).toBe("H1")
    expect(within(select).getAllByRole("option").map((o) => o.textContent)).toEqual(["Hip Thrust (Barbell)", "Glute Bridge"])
    expect(c.getByRole("checkbox", { name: "Swap Hip Thrust for" })).toBeTruthy()
    await u.selectOptions(select, "H2")
    await u.click(c.getByRole("button", { name: "Apply 1 change" }))
    await waitFor(() => expect(api.to("POST", "/workouts/checkin/2026-01-05/apply")).toHaveLength(1))
    expect(api.to("POST", "/workouts/checkin/2026-01-05/apply")[0].body).toEqual({ chosen: [{ option: "swap:0-0", choice: "H2" }] })
  })

  test("fewer days says the plan has to be made again", async () => {
    const u = userEvent.setup()
    show(checkinView({ current: checkinCurrent({ changes: [checkinChange({ id: "fewer_days", kind: "fewer_days", title: "Train 3 days a week instead of 4" })] }) }), {
      "POST /workouts/checkin/2026-01-05/apply": () => ({ body: { ok: true } }),
    })
    const c = within(await card())
    await u.click(await c.findByRole("button", { name: "Apply 1 change" }))
    expect(await c.findByText("Your days a week changed. Make a new plan so it fits.")).toBeTruthy()
  })

  test("Keep the plan changes nothing; every button waits while a request is on its way", async () => {
    const u = userEvent.setup()
    const go = later<Reply>()
    const { api } = show(checkinView({ current: checkinCurrent() }), { "POST /workouts/checkin/2026-01-05/keep": () => go.promise })
    const c = within(await card())
    await u.click(await c.findByRole("button", { name: "Keep the plan" }))
    await waitFor(() => expect((c.getByRole("button", { name: "Keep the plan" }) as HTMLButtonElement).disabled).toBe(true))
    expect((c.getByRole("button", { name: "Apply 1 change" }) as HTMLButtonElement).disabled).toBe(true)
    expect((c.getByRole("button", { name: "Turn off" }) as HTMLButtonElement).disabled).toBe(true)
    expect((c.getByRole("checkbox", { name: "Lat Pulldown: 3 → 4 sets" }) as HTMLInputElement).disabled).toBe(true)
    go.resolve({ body: { ok: true } })
    await waitFor(() => expect((c.getByRole("button", { name: "Keep the plan" }) as HTMLButtonElement).disabled).toBe(false))
    expect(api.to("POST", "/workouts/checkin/2026-01-05/keep")).toHaveLength(1)
  })

  test("a refused Apply is shown and leaves the ticks as they were", async () => {
    const u = userEvent.setup()
    show(checkinView({ current: checkinCurrent({ changes: [checkinChange(), checkinChange({ id: "remove_set:1-1", title: "Curl: 2 → 1 set" })] }) }), {
      "POST /workouts/checkin/2026-01-05/apply": { status: 400, body: { error: "Together these make Monday too long. Untick one." } },
    })
    const c = within(await card())
    await u.click(await c.findByRole("checkbox", { name: "Curl: 2 → 1 set" }))
    await u.click(c.getByRole("button", { name: "Apply 1 change" }))
    expect(await c.findByText("Together these make Monday too long. Untick one.")).toBeTruthy()
    expect((c.getByRole("checkbox", { name: "Curl: 2 → 1 set" }) as HTMLInputElement).checked).toBe(false)
    expect((c.getByRole("button", { name: "Apply 1 change" }) as HTMLButtonElement).disabled).toBe(false)
  })
})

describe("problems", () => {
  test("a check-in that cannot be read says so with Try again, and reads on when it works", async () => {
    const u = userEvent.setup()
    let fail = true
    mockApi({ "GET /workouts/checkin": () => (fail ? { status: 500, body: { error: "The server broke." } } : { body: checkinView() }) })
    renderAt(<Card />)
    expect(await screen.findByText("The server broke.")).toBeTruthy()
    fail = false
    await u.click(screen.getByRole("button", { name: "Try again" }))
    expect(await card()).toBeTruthy()
  })

  test("a later failure to read keeps what is shown and says so", async () => {
    const u = userEvent.setup()
    let fail = false
    mockApi({ "GET /workouts/checkin": () => (fail ? { status: 500, body: { error: "Can't read it now." } } : { body: checkinView() }), "POST /workouts/checkin/disable": { body: { ok: true } } })
    renderAt(<Card />)
    const c = within(await card())
    fail = true
    await u.click(c.getByRole("button", { name: "Turn off" }))
    expect(await c.findByText("Can't read it now.")).toBeTruthy()
    expect(c.getByText("Your next check-in comes after your last workout this week, or on Sunday evening.")).toBeTruthy()
  })

  test("what is announced: the outcome in a polite live region, the status as a status", async () => {
    show(checkinView({ current: checkinCurrent({ status: "waiting", summary: null, changes: [], startsOn: null }) }))
    const c = await card()
    expect(c.querySelector("[aria-live=polite]")).not.toBeNull()
    expect(within(c).getByRole("status")).toBeTruthy()
  })
})

describe("on the Planner", () => {
  const planner_ = (view: Checkin) =>
    mockApi({
      "GET /workouts/plan": { body: planner() },
      "GET /workouts/progress": { body: progress() },
      "GET /workouts/pain": { body: painData() },
      "GET /workouts/checkin": { body: view },
      "POST /workouts/checkin/2026-01-05/apply": { body: { ok: true } },
    })

  test("sits between the pain section and the week, and an applied check-in reloads the plan and the week", async () => {
    const u = userEvent.setup()
    const api = planner_(checkinView({ current: checkinCurrent() }))
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    const region = await card()
    const titles = [...document.querySelectorAll("[data-slot=card-title]")].map((t) => t.textContent)
    expect(titles.indexOf("Weekly check-in")).toBeGreaterThan(-1)
    expect(titles.indexOf("Weekly check-in")).toBeLessThan(titles.indexOf("Spring plan"))
    const plans = api.to("GET", "/workouts/plan").length
    const weeks = api.to("GET", "/workouts/progress").length
    await u.click(within(region).getByRole("button", { name: "Apply 1 change" }))
    await waitFor(() => expect(api.to("GET", "/workouts/plan").length).toBeGreaterThan(plans))
    await waitFor(() => expect(api.to("GET", "/workouts/progress").length).toBeGreaterThan(weeks))
  })
})
