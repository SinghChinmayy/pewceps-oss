import { act, cleanup, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test, vi } from "vitest"
import type { PlanDraft } from "@/lib/api"
import { WorkoutPlanner } from "@/pages/WorkoutPlanner"
import { draftJob, draftView, painData, planner, progress, readyJob } from "./fixtures"
import { later, mockApi, renderAt, type Reply } from "./helpers"

const SENT =
  "Pewceps sends your workout preferences, current pain notes, plan and a summary of your last 12 weeks of training to Claude, made by Anthropic. Nothing changes until you accept the plan."

/** The Planner with a draft that the test can change: `state.draft` is what GET /workouts/draft answers. */
function show(initial: PlanDraft, plan = planner(), routes: Parameters<typeof mockApi>[0] | ((state: { draft: PlanDraft }) => Parameters<typeof mockApi>[0]) = {}) {
  const state = { draft: initial }
  const openPreferences = vi.fn()
  const api = mockApi({
    "GET /workouts/plan": { body: plan },
    "GET /workouts/progress": { body: progress() },
    "GET /workouts/pain": { body: painData() },
    "GET /workouts/draft": () => ({ body: state.draft }),
    ...(typeof routes === "function" ? routes(state) : routes),
  })
  renderAt(<WorkoutPlanner openPreferences={openPreferences} />)
  return { state, api, openPreferences }
}
const region = () => screen.findByRole("region", { name: "Plan draft" })
const dialog = () => screen.findByRole("dialog")

describe("with no plan", () => {
  test("Make my plan is the main button, beside Open preferences and Connect an assistant", async () => {
    const { openPreferences } = show(draftView(), planner([]))
    expect(await screen.findByText("No plan yet")).toBeTruthy()
    expect(screen.getByText(/Pewceps can write one from your preferences and your training history\. Or ask your connected AI assistant/)).toBeTruthy()
    const main = (await screen.findByRole("button", { name: "Make my plan" })) as HTMLButtonElement
    await waitFor(() => expect(main.disabled).toBe(false))
    expect(main.getAttribute("data-variant")).toBe("default")
    await userEvent.click(screen.getByRole("button", { name: "Open preferences" }))
    expect(openPreferences).toHaveBeenCalledOnce()
    expect(screen.getByRole("link", { name: "Connect an assistant" }).getAttribute("href")).toBe("/settings?tab=ai")
    expect(screen.queryByRole("region", { name: "Plan draft" })).toBeNull()
  })

  test("with preferences missing the button is off, they are named, and a link goes to Preferences", async () => {
    const { openPreferences } = show(draftView(null, { missing: ["Days a week", "Time per session"] }), planner([]))
    const main = (await screen.findByRole("button", { name: "Make my plan" })) as HTMLButtonElement
    await screen.findByText(/Days a week, Time per session\./)
    expect(main.disabled).toBe(true)
    await userEvent.click(screen.getByRole("button", { name: "Preferences" }))
    expect(openPreferences).toHaveBeenCalledOnce()
  })

  test("the button waits for the server's answer before it can be used", async () => {
    const go = later<Reply>()
    show(draftView(), planner([]), { "GET /workouts/draft": () => go.promise })
    const main = (await screen.findByRole("button", { name: "Make my plan" })) as HTMLButtonElement
    expect(main.disabled).toBe(true)
    go.resolve({ body: draftView() })
    await waitFor(() => expect(main.disabled).toBe(false))
  })
})

describe("asking", () => {
  const open = async (initial = draftView(), plan = planner([])) => {
    const s = show(initial, plan)
    const button = await screen.findByRole("button", { name: plan.versions.length ? "Make a new plan" : "Make my plan" })
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false))
    await userEvent.click(button)
    return { ...s, box: within(await dialog()) }
  }

  test("the dialog says what is sent and asks for an optional note of 500 characters at most", async () => {
    const { api, box } = await open()
    expect(box.getByRole("heading", { name: "Make my plan" })).toBeTruthy()
    expect(box.getByText(SENT)).toBeTruthy()
    const note = box.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement
    expect(note.maxLength).toBe(500)
    expect(box.getByText("0 of 500")).toBeTruthy()
    await userEvent.type(note, "No squats")
    expect(box.getByText("9 of 500")).toBeTruthy()
    expect((box.getByRole("button", { name: "Make my plan" }) as HTMLButtonElement).disabled).toBe(false)
    await userEvent.click(box.getByRole("button", { name: "Cancel" }))
    expect(screen.queryByRole("dialog")).toBeNull()
    expect(api.to("POST", "/workouts/draft")).toHaveLength(0)
  })

  test("Make my plan sends the trimmed note once, closes, and shows the card", async () => {
    const go = later<Reply>()
    const state = { draft: draftView() }
    const api = mockApi({
      "GET /workouts/plan": { body: planner([]) },
      "GET /workouts/progress": { body: progress() },
      "GET /workouts/pain": { body: painData() },
      "GET /workouts/draft": () => ({ body: state.draft }),
      "POST /workouts/draft": async () => {
        await go.promise
        state.draft = draftView(draftJob({ note: "Short days" }))
        return { body: state.draft }
      },
    })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    const button = await screen.findByRole("button", { name: "Make my plan" })
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false))
    await userEvent.click(button)
    const box = within(await dialog())
    await userEvent.type(box.getByLabelText("Anything to keep in mind?"), "  Short days  ")
    await userEvent.click(box.getByRole("button", { name: "Make my plan" }))
    // While it is on its way nothing can be pressed or closed.
    await waitFor(() => expect((box.getByRole("button", { name: "Make my plan" }) as HTMLButtonElement).disabled).toBe(true))
    expect((box.getByRole("button", { name: "Cancel" }) as HTMLButtonElement).disabled).toBe(true)
    await userEvent.keyboard("{Escape}")
    expect(screen.queryByRole("dialog")).not.toBeNull()
    go.resolve({})
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(await region()).toBeTruthy()
    expect(api.to("POST", "/workouts/draft").map((c) => c.body)).toEqual([{ note: "Short days" }])
  })

  test("a refusal stays in the dialog, and the dialog can be used again", async () => {
    let refuse = true
    const state = { draft: draftView() }
    mockApi({
      "GET /workouts/plan": { body: planner([]) },
      "GET /workouts/progress": { body: progress() },
      "GET /workouts/pain": { body: painData() },
      "GET /workouts/draft": () => ({ body: state.draft }),
      "POST /workouts/draft": () => {
        if (refuse) return { status: 400, body: { error: "Connect Hevy first, so Pewceps knows your exercises. Then try again." } }
        state.draft = draftView(draftJob())
        return { body: state.draft }
      },
    })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    const button = await screen.findByRole("button", { name: "Make my plan" })
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false))
    await userEvent.click(button)
    const box = within(await dialog())
    await userEvent.click(box.getByRole("button", { name: "Make my plan" }))
    expect(await box.findByText("Connect Hevy first, so Pewceps knows your exercises. Then try again.")).toBeTruthy()
    expect((box.getByRole("button", { name: "Make my plan" }) as HTMLButtonElement).disabled).toBe(false)
    refuse = false
    await userEvent.click(box.getByRole("button", { name: "Make my plan" }))
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(await region()).toBeTruthy()
  })

  test("it works by keyboard: Enter opens it, typing goes in the note, Escape closes", async () => {
    show(draftView(), planner([]))
    const button = await screen.findByRole("button", { name: "Make my plan" })
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false))
    button.focus()
    await userEvent.keyboard("{Enter}")
    const note = (await within(await dialog()).findByLabelText("Anything to keep in mind?")) as HTMLTextAreaElement
    expect(document.activeElement).toBe(note)
    await userEvent.keyboard("light")
    expect(note.value).toBe("light")
    await userEvent.keyboard("{Escape}")
    expect(screen.queryByRole("dialog")).toBeNull()
  })

  test("with a plan, Make a new plan is an outline button on the plan card and in the warning", async () => {
    show(draftView(), planner([{ ...planner().versions[0] }], { preferencesChanged: true }))
    await screen.findByText("This plan may need an update")
    const buttons = await screen.findAllByRole("button", { name: "Make a new plan" })
    expect(buttons).toHaveLength(2)
    for (const b of buttons) expect(b.getAttribute("data-variant")).toBe("outline")
    const alert = screen.getByRole("alert")
    expect(within(alert).getByRole("button", { name: "Make a new plan" })).toBeTruthy()
    expect(within(alert).getByText("Ask your AI assistant to update it.")).toBeTruthy()
    await waitFor(() => expect((buttons[0] as HTMLButtonElement).disabled).toBe(false))
    await userEvent.click(within(alert).getByRole("button", { name: "Make a new plan" }))
    expect(within(await dialog()).getByRole("heading", { name: "Make my plan" })).toBeTruthy()
  })

  test("it is off while a draft is being written", async () => {
    show(draftView(draftJob()))
    await screen.findByRole("region", { name: "Plan draft" })
    for (const b of screen.getAllByRole("button", { name: "Make a new plan" })) expect((b as HTMLButtonElement).disabled).toBe(true)
  })

  test("it is off when preferences are missing, and they are named under the plan", async () => {
    show(draftView(null, { missing: ["Equipment"] }))
    await screen.findByText(/Equipment\./)
    for (const b of screen.getAllByRole("button", { name: "Make a new plan" })) expect((b as HTMLButtonElement).disabled).toBe(true)
  })
})

describe("while it is written", () => {
  test("says it is writing, with a Cancel that stops it", async () => {
    const { api } = show(draftView(draftJob({ status: "running" })), planner([]), (state) => ({
      "POST /workouts/draft/job-1/cancel": () => ((state.draft = draftView()), { body: { ok: true } }),
    }))
    const card = within(await region())
    expect(card.getByRole("status").textContent).toBe("Writing your plan. This can take a few minutes.")
    await userEvent.click(card.getByRole("button", { name: "Cancel" }))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Plan draft" })).toBeNull())
    expect(api.to("POST", "/workouts/draft/job-1/cancel")).toHaveLength(1)
  })

  test("waiting with the helper online is the same, a second attempt says it is fixing things", async () => {
    show(draftView(draftJob({ status: "waiting" })), planner([]))
    expect((await within(await region()).findByRole("status")).textContent).toBe("Writing your plan. This can take a few minutes.")
    show(draftView(draftJob({ status: "running", attempt: 2 })), planner([]))
    expect(await screen.findByText("Fixing a few things in the plan.")).toBeTruthy()
  })

  test("waiting with the helper offline says so", async () => {
    show(draftView(draftJob({ status: "waiting" }), { helperOnline: false }), planner([]))
    const card = within(await region())
    expect(card.getByRole("status").textContent).toBe("Waiting for the AI helper on your Mac. Your plan is written once it is running.")
    expect(card.getByRole("button", { name: "Cancel" })).toBeTruthy()
  })

  test("a failed cancel shows the error and keeps the card", async () => {
    show(draftView(draftJob()), planner([]), { "POST /workouts/draft/job-1/cancel": { status: 409, body: { error: "This draft has already changed. Reload the page." } } })
    await userEvent.click(within(await region()).getByRole("button", { name: "Cancel" }))
    expect(await screen.findByText("This draft has already changed. Reload the page.")).toBeTruthy()
    expect(screen.getByRole("region", { name: "Plan draft" })).toBeTruthy()
  })

  test("it checks every 3 seconds while writing and every 30 when ready", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { api, state } = show(draftView(draftJob()), planner([]))
    await screen.findByRole("region", { name: "Plan draft" })
    const count = () => api.to("GET", "/workouts/draft").length
    const first = count()
    await act(() => vi.advanceTimersByTimeAsync(3_100))
    await waitFor(() => expect(count()).toBe(first + 1))
    state.draft = draftView(readyJob())
    await act(() => vi.advanceTimersByTimeAsync(3_100))
    await screen.findByText("Draft plan")
    const ready = count()
    // Ready is not waited for: the next look is 30 seconds on.
    await act(() => vi.advanceTimersByTimeAsync(10_000))
    expect(count()).toBe(ready)
    await act(() => vi.advanceTimersByTimeAsync(21_000))
    await waitFor(() => expect(count()).toBe(ready + 1))
  })
})

describe("when it failed", () => {
  const failed = (extra = {}) => draftView(draftJob({ status: "failed", error: "Claude on this Mac is not signed in. Open Terminal, run claude and sign in.", note: "short days", ...extra }))

  test("shows the error, Try again with the old note, and Dismiss", async () => {
    const { api } = show(failed(), planner([]), (state) => ({
      "POST /workouts/draft/job-1/discard": () => ((state.draft = draftView()), { body: { ok: true } }),
    }))
    const card = within(await region())
    expect(card.getByText("Claude on this Mac is not signed in. Open Terminal, run claude and sign in.")).toBeTruthy()
    await userEvent.click(card.getByRole("button", { name: "Try again" }))
    const box = within(await dialog())
    expect((box.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement).value).toBe("short days")
    await userEvent.click(box.getByRole("button", { name: "Cancel" }))
    await userEvent.click(card.getByRole("button", { name: "Dismiss" }))
    await waitFor(() => expect(api.to("POST", "/workouts/draft/job-1/discard")).toHaveLength(1))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Plan draft" })).toBeNull())
  })

  test("Try again is off while preferences are missing", async () => {
    show(draftView(failed().job, { missing: ["Equipment"] }), planner([]))
    const card = within(await region())
    expect((card.getByRole("button", { name: "Try again" }) as HTMLButtonElement).disabled).toBe(true)
  })
})

describe("a ready draft", () => {
  const ready = (extra = {}) => draftView(readyJob({ notes: ["No recent weight for Plank, so pick a comfortable one the first time."], mismatches: ["The plan has 3 training days; the preference is 4."], ...extra }))

  test("shows what was written, day by day, without being the plan yet", async () => {
    show(ready(), planner([]))
    const card = within(await region())
    expect(card.getByText("Draft plan")).toBeTruthy()
    expect(card.getByText("Steady.")).toBeTruthy()
    expect(card.getByText("Three days fit your 60 minutes.")).toBeTruthy()
    expect(card.getByText("Add a rep each week, then weight.")).toBeTruthy()
    expect(within(card.getByRole("list", { name: "Notes" })).getByText(/No recent weight for Plank/)).toBeTruthy()
    expect(card.getByText("This draft differs from your preferences")).toBeTruthy()
    expect(card.getByText("The plan has 3 training days; the preference is 4.")).toBeTruthy()
    expect(card.getAllByRole("heading", { level: 3 }).map((h) => h.textContent)).toEqual(["Monday: Push", "Wednesday: Pull", "Anytime"])
    expect(card.getAllByRole("table")).toHaveLength(3)
    expect(card.getByText("Bench Press (Barbell)")).toBeTruthy()
    expect(card.getByText("It is not your plan until you use it.", { exact: false })).toBeTruthy()
    // With no plan there is nothing to replace.
    expect(card.queryByText(/replaces your current plan/)).toBeNull()
    for (const name of ["Use this plan", "Ask for changes", "Discard"]) expect(card.getByRole("button", { name })).toBeTruthy()
  })

  test("the length is in weeks, or one week", async () => {
    show(draftView(readyJob()), planner([]))
    expect(await screen.findByText(/^Draft plan, 6 weeks\./)).toBeTruthy()
    show(draftView(readyJob({ plan: { ...readyJob().plan!, weeks: 1 } })), planner([]))
    expect((await screen.findAllByText(/^Draft plan, 1 week\./)).length).toBeGreaterThan(0)
  })

  test("a draft lists its easier weeks in words, and says nothing when it has none", async () => {
    show(draftView(readyJob({ plan: { ...readyJob().plan!, easier_weeks: [3, 6, 9] } })), planner([]))
    expect(await screen.findByText("Easier weeks: 3, 6 and 9")).toBeTruthy()
    cleanup()
    show(draftView(readyJob()), planner([]))
    await screen.findByText(/^Draft plan, 6 weeks\./)
    expect(screen.queryByText(/Easier weeks:/)).toBeNull()
  })

  test("with a plan it says plainly that using it replaces the current one and earlier versions are kept", async () => {
    show(draftView(readyJob()))
    const card = within(await region())
    expect(card.getByText("Using this plan replaces your current plan. Earlier versions are kept, and you can go back to one.")).toBeTruthy()
    expect(card.queryByText("This draft differs from your preferences")).toBeNull()
    expect(card.queryByRole("list", { name: "Notes" })).toBeNull()
  })

  test("Use this plan sends one request, then the plan, the week and the routine are read again", async () => {
    const go = later<Reply>()
    const { api, state } = show(draftView(readyJob()), planner(), { "POST /workouts/draft/job-1/accept": () => go.promise })
    const card = within(await region())
    await screen.findByText("Spring plan")
    const reads = () => ["/workouts/plan", "/workouts/progress", "/workouts/hevy-routine"].map((p) => api.to("GET", p).length)
    const before = reads()
    await userEvent.click(card.getByRole("button", { name: "Use this plan" }))
    for (const name of ["Use this plan", "Ask for changes", "Discard"]) expect((card.getByRole("button", { name }) as HTMLButtonElement).disabled).toBe(true)
    state.draft = draftView()
    go.resolve({ body: { ok: true } })
    await waitFor(() => expect(screen.queryByRole("region", { name: "Plan draft" })).toBeNull())
    await waitFor(() => reads().forEach((n, i) => expect(n).toBeGreaterThan(before[i])))
    expect(api.to("POST", "/workouts/draft/job-1/accept")).toHaveLength(1)
  })

  test("a plan that changed since is refused, and the draft stays to read", async () => {
    show(draftView(readyJob()), planner(), { "POST /workouts/draft/job-1/accept": { status: 409, body: { error: "Your plan changed after this draft was made. Make a new one." } } })
    const card = within(await region())
    await userEvent.click(card.getByRole("button", { name: "Use this plan" }))
    expect(await card.findByText("Your plan changed after this draft was made. Make a new one.")).toBeTruthy()
    expect(card.getByText("Draft plan")).toBeTruthy()
    expect((card.getByRole("button", { name: "Use this plan" }) as HTMLButtonElement).disabled).toBe(false)
  })

  test("Ask for changes needs a note, and sends it", async () => {
    const { api, state } = show(draftView(readyJob()), planner(), {
      "POST /workouts/draft": () => ({ body: draftView(draftJob({ note: "Drop the plank" })) }),
    })
    const card = within(await region())
    await waitFor(() => expect((card.getByRole("button", { name: "Ask for changes" }) as HTMLButtonElement).disabled).toBe(false))
    await userEvent.click(card.getByRole("button", { name: "Ask for changes" }))
    const box = within(await dialog())
    expect(box.getByRole("heading", { name: "Ask for changes" })).toBeTruthy()
    expect(box.getByText(SENT)).toBeTruthy()
    const note = box.getByLabelText("What should change?") as HTMLTextAreaElement
    expect(note.value).toBe("")
    const send = box.getByRole("button", { name: "Make my plan" }) as HTMLButtonElement
    expect(send.disabled).toBe(true)
    await userEvent.type(note, "   ")
    expect(send.disabled).toBe(true)
    await userEvent.type(note, "Drop the plank")
    expect(send.disabled).toBe(false)
    state.draft = draftView(draftJob({ note: "Drop the plank" }))
    await userEvent.click(send)
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(api.to("POST", "/workouts/draft").map((c) => c.body)).toEqual([{ note: "Drop the plank" }])
    expect(await screen.findByText("Writing your plan. This can take a few minutes.")).toBeTruthy()
  })

  test("Discard drops it", async () => {
    const { api } = show(draftView(readyJob()), planner(), (state) => ({
      "POST /workouts/draft/job-1/discard": () => ((state.draft = draftView()), { body: { ok: true } }),
    }))
    const card = within(await region())
    await userEvent.click(card.getByRole("button", { name: "Discard" }))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Plan draft" })).toBeNull())
    expect(api.to("POST", "/workouts/draft/job-1/discard")).toHaveLength(1)
  })

  test("every button can be reached and used with the keyboard", async () => {
    const { api } = show(draftView(readyJob()), planner())
    const card = within(await region())
    const discard = card.getByRole("button", { name: "Discard" })
    discard.focus()
    await userEvent.keyboard("{Enter}")
    await waitFor(() => expect(api.to("POST", "/workouts/draft/job-1/discard")).toHaveLength(1))
  })
})

describe("the draft cannot be loaded", () => {
  test("shows an error with Try again, while the plan itself still shows", async () => {
    let fail = true
    show(draftView(), planner(), { "GET /workouts/draft": () => (fail ? { status: 500, body: { error: "Draft is down" } } : { body: draftView() }) })
    expect(await screen.findByText("Draft is down")).toBeTruthy()
    expect(screen.getByText("Spring plan")).toBeTruthy()
    fail = false
    await userEvent.click(screen.getAllByRole("button", { name: "Try again" })[0])
    await waitFor(() => expect(screen.queryByText("Draft is down")).toBeNull())
  })
})
