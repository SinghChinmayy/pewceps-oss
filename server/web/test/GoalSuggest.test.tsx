import { act, fireEvent, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test, vi } from "vitest"
import type { GoalsView, PreferenceValue } from "@/lib/api"
import { WorkoutPreferences } from "@/pages/WorkoutPreferences"
import { goalJob, goalReady, goalsView, preferences } from "./fixtures"
import { later, mockApi, renderAt, type Handler, type Reply } from "./helpers"

const SENT =
  "Pewceps sends your workout preferences, weight, waist and body fat numbers, current pain notes and a summary of your last 12 weeks of training to Claude, made by Anthropic. Nothing changes until you accept."
const STALE = "Your answers changed after this was suggested. Ask again."

/** The Preferences page, with a goal suggestion the test can change: `state.goals` is what GET /workouts/goals answers. */
async function show(answers: Record<string, PreferenceValue> = { goal: "aesthetics" }, goals: GoalsView = goalsView(), routes: Record<string, Handler> = {}) {
  const state = { goals }
  const api = mockApi({
    "GET /workouts/preferences": { body: preferences(answers) },
    "GET /workouts/goals": () => ({ body: state.goals }),
    ...routes,
  })
  renderAt(<WorkoutPreferences />)
  await screen.findByLabelText(/Training for/)
  return { state, api }
}
// The fields of the form, not the checkboxes of a suggestion that are named after them.
const field = (label: RegExp | string) => screen.getByLabelText(label, { selector: "[id^=pref-]" }) as HTMLInputElement & HTMLSelectElement
const region = () => screen.findByRole("region", { name: "Goal suggestion" })
const button = (name: string) => screen.getByRole("button", { name }) as HTMLButtonElement
const suggestButton = async () => (await screen.findByRole("button", { name: "Suggest my goals" })) as HTMLButtonElement

describe("the button", () => {
  test("sits in the Goal card below the title and description, as an outline button", async () => {
    await show()
    const card = (await suggestButton()).closest("[data-slot=card]") as HTMLElement
    expect(within(card).getByText("Goal")).toBeTruthy()
    expect(within(card).getByText("What you are training for and what you aim for.")).toBeTruthy()
    expect((await suggestButton()).getAttribute("data-variant")).toBe("outline")
    // Above the fields.
    expect(card.compareDocumentPosition(field(/Training for/)) & Node.DOCUMENT_POSITION_CONTAINED_BY).toBeTruthy()
    expect((await suggestButton()).compareDocumentPosition(field(/Training for/)) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(screen.getByText("About 12 weeks.")).toBeTruthy()
  })

  test("is off until Training for is set, and says why; choosing one turns it on", async () => {
    const user = userEvent.setup()
    const { state, api } = await show({}, goalsView(null, { canAsk: false, reason: "Pick what you are training for first." }), { "PUT /workouts/preferences/goal": { body: { ok: true, planType: null } } })
    const b = await suggestButton()
    expect(b.disabled).toBe(true)
    expect(screen.getByText("Pick what you are training for first.")).toBeTruthy()
    state.goals = goalsView()
    const before = api.to("GET", "/workouts/goals").length
    await user.selectOptions(field(/Training for/), "general")
    await waitFor(() => expect((screen.getByRole("button", { name: "Suggest my goals" }) as HTMLButtonElement).disabled).toBe(false))
    expect(api.to("GET", "/workouts/goals").length).toBe(before + 1)
    expect(screen.queryByText("Pick what you are training for first.")).toBeNull()
  })

  test("is off while the server says it cannot be asked for, with its reason", async () => {
    await show({ goal: "general" }, goalsView(null, { canAsk: false, reason: "A suggestion is already being made." }))
    expect((await suggestButton()).disabled).toBe(true)
    expect(screen.getByText("A suggestion is already being made.")).toBeTruthy()
  })

  test("says when there is no weight to aim for", async () => {
    await show({ goal: "general" }, goalsView(null, { weight: null }))
    expect(await screen.findByText("There is no weight from the last 60 days, so there will be no weight target.")).toBeTruthy()
  })

  test("shows nothing while the suggestion cannot be read", async () => {
    mockApi({ "GET /workouts/preferences": { body: preferences({ goal: "general" }) }, "GET /workouts/goals": { status: 500, body: { error: "No database" } } })
    renderAt(<WorkoutPreferences />)
    await screen.findByLabelText(/Training for/)
    await waitFor(() => expect(screen.queryByRole("button", { name: "Suggest my goals" })).toBeNull())
  })
})

describe("asking", () => {
  const open = async (goals = goalsView(), routes: Record<string, Handler> = {}) => {
    const s = await show({ goal: "general" }, goals, routes)
    await waitFor(async () => expect((await suggestButton()).disabled).toBe(false))
    await userEvent.click(await suggestButton())
    return { ...s, box: within(await screen.findByRole("dialog")) }
  }

  test("the dialog says what is sent, word for word, and asks for an optional note of at most 500 characters", async () => {
    const { box } = await open()
    expect(box.getByRole("heading", { name: "Suggest my goals" })).toBeTruthy()
    expect(box.getByText(SENT)).toBeTruthy()
    const note = box.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement
    expect(note.maxLength).toBe(500)
    expect(box.getByText("0 of 500")).toBeTruthy()
    await userEvent.type(note, "By 5 March")
    expect(box.getByText("10 of 500")).toBeTruthy()
    expect((box.getByRole("button", { name: "Suggest my goals" }) as HTMLButtonElement).disabled).toBe(false)
  })

  test("sends the trimmed note once, closes, and shows the wait", async () => {
    const { api, state, box } = await open(goalsView(), { "POST /workouts/goals": { body: goalsView(goalJob()) } })
    await userEvent.type(box.getByLabelText("Anything to keep in mind?"), "  By 5 March  ")
    state.goals = goalsView(goalJob({ note: "By 5 March" }))
    await userEvent.click(box.getByRole("button", { name: "Suggest my goals" }))
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(api.to("POST", "/workouts/goals").map((c) => c.body)).toEqual([{ note: "By 5 March" }])
    expect(await region()).toBeTruthy()
    expect(screen.getByText("Working out your goals. This can take a few minutes.")).toBeTruthy()
  })

  test("while sending the buttons wait, and a refusal stays in the dialog", async () => {
    const go = later<Reply>()
    const { box } = await open(goalsView(), { "POST /workouts/goals": () => go.promise })
    await userEvent.click(box.getByRole("button", { name: "Suggest my goals" }))
    await waitFor(() => expect((box.getByRole("button", { name: "Cancel" }) as HTMLButtonElement).disabled).toBe(true))
    expect((box.getByRole("button", { name: "Suggest my goals" }) as HTMLButtonElement).disabled).toBe(true)
    expect((box.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement).disabled).toBe(true)
    go.resolve({ status: 409, body: { error: "A suggestion is already being made. Wait for it, or cancel it first." } })
    expect(await screen.findByText("A suggestion is already being made. Wait for it, or cancel it first.")).toBeTruthy()
    expect(screen.getByRole("dialog")).toBeTruthy()
    await userEvent.click(box.getByRole("button", { name: "Cancel" }))
    expect(screen.queryByRole("dialog")).toBeNull()
  })

  test("Cancel closes without asking, and a new dialog starts empty", async () => {
    const { api, box } = await open()
    await userEvent.type(box.getByLabelText("Anything to keep in mind?"), "something")
    await userEvent.click(box.getByRole("button", { name: "Cancel" }))
    expect(screen.queryByRole("dialog")).toBeNull()
    expect(api.to("POST", "/workouts/goals")).toHaveLength(0)
    await userEvent.click(await suggestButton())
    expect((screen.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement).value).toBe("")
  })
})

describe("waiting", () => {
  test("shows that it is being worked on, with Cancel", async () => {
    const { api, state } = await show({ goal: "general" }, goalsView(goalJob({ status: "running" })), { "POST /workouts/goals/goal-1/cancel": { body: { ok: true } } })
    const box = within(await region())
    expect(box.getByText("Working out your goals. This can take a few minutes.")).toBeTruthy()
    expect(box.getByRole("status")).toBeTruthy()
    state.goals = goalsView()
    await userEvent.click(box.getByRole("button", { name: "Cancel" }))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Goal suggestion" })).toBeNull())
    expect(api.to("POST", "/workouts/goals/goal-1/cancel")).toHaveLength(1)
    expect(await suggestButton()).toBeTruthy()
  })

  test("says so when the helper on the Mac is not running, and when it is fixing the first try", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { state } = await show({ goal: "general" }, goalsView(goalJob(), { helperOnline: false }))
    expect(within(await region()).getByText("Waiting for the AI helper on your Mac. Your goals are suggested once it is running.")).toBeTruthy()
    expect(within(await region()).getByRole("status").querySelector("[role=presentation]")).toBeNull()
    state.goals = goalsView(goalJob({ attempt: 2, status: "running" }))
    await act(() => vi.advanceTimersByTimeAsync(3_100))
    expect(await screen.findByText("Fixing a few things in the suggestion.")).toBeTruthy()
    expect(within(await region()).getByRole("status").querySelector("[role=presentation]")).toBeTruthy()
  })

  test("a failed cancel shows the error and keeps the card", async () => {
    await show({ goal: "general" }, goalsView(goalJob()), { "POST /workouts/goals/goal-1/cancel": { status: 409, body: { error: "This suggestion has already changed. Reload the page." } } })
    await userEvent.click(within(await region()).getByRole("button", { name: "Cancel" }))
    expect(await screen.findByText("This suggestion has already changed. Reload the page.")).toBeTruthy()
    expect(screen.getByRole("region", { name: "Goal suggestion" })).toBeTruthy()
  })

  test("it checks every 3 seconds while working and every 30 otherwise", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { api, state } = await show({ goal: "general" }, goalsView(goalJob()))
    await region()
    const count = () => api.to("GET", "/workouts/goals").length
    const first = count()
    await act(() => vi.advanceTimersByTimeAsync(3_100))
    await waitFor(() => expect(count()).toBe(first + 1))
    state.goals = goalsView(goalReady())
    await act(() => vi.advanceTimersByTimeAsync(3_100))
    await screen.findByText(/You weigh 80 kg/)
    const ready = count()
    await act(() => vi.advanceTimersByTimeAsync(10_000))
    expect(count()).toBe(ready)
    await act(() => vi.advanceTimersByTimeAsync(21_000))
    await waitFor(() => expect(count()).toBe(ready + 1))
  })
})

describe("failed", () => {
  const failed = goalJob({ status: "failed", note: "By 5 March", error: "The goals did not pass Pewceps' checks: direction is not allowed." })
  test("shows the error, and Try again asks with the same note", async () => {
    const { api, state } = await show({ goal: "general" }, goalsView(failed), { "POST /workouts/goals": { body: {} } })
    const box = within(await region())
    expect(box.getByText("The goals could not be suggested")).toBeTruthy()
    expect(box.getByText(/did not pass Pewceps' checks/)).toBeTruthy()
    await userEvent.click(box.getByRole("button", { name: "Try again" }))
    const dialog = within(await screen.findByRole("dialog"))
    expect((dialog.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement).value).toBe("By 5 March")
    state.goals = goalsView(goalJob())
    await userEvent.click(dialog.getByRole("button", { name: "Suggest my goals" }))
    await waitFor(() => expect(api.to("POST", "/workouts/goals").map((c) => c.body)).toEqual([{ note: "By 5 March" }]))
  })

  test("Dismiss drops it, and a failure of that shows the error", async () => {
    let ok = false
    const { api, state } = await show({ goal: "general" }, goalsView(failed), { "POST /workouts/goals/goal-1/discard": () => (ok ? { body: { ok: true } } : { status: 409, body: { error: "This suggestion has already changed. Reload the page." } }) })
    await userEvent.click(within(await region()).getByRole("button", { name: "Dismiss" }))
    expect(await screen.findByText("This suggestion has already changed. Reload the page.")).toBeTruthy()
    ok = true
    state.goals = goalsView()
    await userEvent.click(button("Dismiss"))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Goal suggestion" })).toBeNull())
    expect(api.to("POST", "/workouts/goals/goal-1/discard")).toHaveLength(2)
  })

  test("Try again is off while it cannot be asked for", async () => {
    await show({ goal: "general" }, goalsView(failed, { canAsk: false, reason: "Pick what you are training for first." }))
    expect((within(await region()).getByRole("button", { name: "Try again" }) as HTMLButtonElement).disabled).toBe(true)
  })
})

describe("ready", () => {
  const rows = async () => within(await screen.findByRole("list", { name: "Changes" })).getAllByRole("listitem")
  const box = async () => within(await region())

  test("shows why, then a row for each change, all ticked: now and suggested, the target joined to its direction", async () => {
    await show({ goal: "aesthetics" }, goalsView(goalReady({ notes: ["Adding your height in Preferences makes these ranges better."] })))
    const b = await box()
    expect(b.getByText("You weigh 80 kg. Going to 77.5 kg in 12 weeks is about 0.2 kg a week.").getAttribute("role")).toBe("status")
    expect(b.getByRole("list", { name: "Notes" }).textContent).toBe("Adding your height in Preferences makes these ranges better.")
    const list = await rows()
    expect(list).toHaveLength(4)
    expect(list.map((r) => within(r).getByRole("checkbox").getAttribute("type"))).toEqual(["checkbox", "checkbox", "checkbox", "checkbox"])
    expect(list.every((r) => (within(r).getByRole("checkbox") as HTMLInputElement).checked)).toBe(true)
    expect(list[0].textContent).toBe("BodybodyweightNow: Let the planner pickSuggested: Lose, target bodyweight 77.5 kg".replace("BodybodyweightNow", "BodyweightNow"))
    expect(list[1].textContent).toContain("Muscle while losing weightNow: Let the planner pickSuggested: Keep muscle")
    expect(list[1].textContent).toContain("Keeping muscle is the safer aim")
    expect(list[2].textContent).toBe("Goal for the next few monthsNow: Not setSuggested: Get to 77.5 kg by 17 March")
    expect(b.getByText("A suggestion from your own numbers, not medical advice.")).toBeTruthy()
    expect(b.getByRole("button", { name: "Use these (4)" })).toBeTruthy()
    for (const name of ["Ask for changes", "Dismiss"]) expect(b.getByRole("button", { name })).toBeTruthy()
  })

  test("unticking the direction takes off what needs it, and Use these counts the rows; at none it is off", async () => {
    const user = userEvent.setup()
    await show({ goal: "aesthetics" }, goalsView(goalReady()))
    const list = await rows()
    const tick = (i: number) => within(list[i]).getByRole("checkbox") as HTMLInputElement
    await user.click(tick(0))
    expect([tick(0).checked, tick(1).checked, tick(1).disabled, tick(2).checked, tick(3).checked]).toEqual([false, false, true, true, true])
    expect(button("Use these (2)")).toBeTruthy()
    // The muscle row cannot be ticked while the direction is off; ticking the direction frees it, still off.
    await user.click(tick(1))
    expect(tick(1).checked).toBe(false)
    await user.click(tick(0))
    expect([tick(0).checked, tick(1).checked, tick(1).disabled]).toEqual([true, false, false])
    await user.click(tick(1))
    expect(button("Use these (4)")).toBeTruthy()
    for (const i of [0, 2, 3]) await user.click(tick(i))
    expect(button("Use these (0)").disabled).toBe(true)
    expect(tick(1).checked).toBe(false)
  })

  test("Use these sends the ticked fields once, and the page shows them at once, keeping text typed in other fields", async () => {
    const user = userEvent.setup()
    const go = later<Reply>()
    const { api, state } = await show({ goal: "aesthetics" }, goalsView(goalReady()), { "POST /workouts/goals/goal-1/accept": () => go.promise })
    const list = await rows()
    await user.click(within(list[3]).getByRole("checkbox"))
    // Typed, not yet left: no blur, so it is not saved and must survive.
    fireEvent.change(field(/Goal for the next year/), { target: { value: "Half-written goal" } })
    expect(field(/Bodyweight/).value).toBe("auto")
    expect(screen.queryByLabelText(/Target bodyweight/)).toBeNull()
    state.goals = goalsView()
    await user.click(button("Use these (3)"))
    // While it is sent, every button waits.
    await waitFor(() => expect(button("Dismiss").disabled).toBe(true))
    for (const name of ["Use these (3)", "Ask for changes"]) expect(button(name).disabled).toBe(true)
    expect(within(list[0]).getByRole("checkbox").hasAttribute("disabled")).toBe(true)
    go.resolve({ body: { ok: true } })
    await waitFor(() => expect(field(/Bodyweight/).value).toBe("lose"))
    expect(api.to("POST", "/workouts/goals/goal-1/accept").map((c) => c.body)).toEqual([{ fields: ["weightDirection", "lookWeightKg", "muscleWhileLosing", "blockGoal"] }])
    expect(field(/Target bodyweight/).value).toBe("77.5")
    expect(field(/Muscle while losing weight/).value).toBe("keep")
    expect(field(/Goal for the next few months/).value).toBe("Get to 77.5 kg by 17 March")
    expect(field(/Goal for the next year/).value).toBe("Half-written goal")
    expect(api.to("PUT", "/workouts/preferences/yearGoal")).toHaveLength(0)
    await waitFor(() => expect(screen.queryByRole("region", { name: "Goal suggestion" })).toBeNull())
  })

  test("a failure keeps the rows and shows the error", async () => {
    const { state } = await show({ goal: "aesthetics" }, goalsView(goalReady()), { "POST /workouts/goals/goal-1/accept": { status: 400, body: { error: "Target bodyweight: enter a number from 1 to 500" } } })
    await rows()
    await userEvent.click(button("Use these (4)"))
    expect(await screen.findByText("Target bodyweight: enter a number from 1 to 500")).toBeTruthy()
    expect(await rows()).toHaveLength(4)
    expect(field(/Bodyweight/).value).toBe("auto")
    expect(state.goals.job!.status).toBe("ready")
  })

  test("a field being edited while the suggestion arrives is not touched", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { state } = await show({ goal: "aesthetics" }, goalsView(goalJob()))
    await region()
    fireEvent.change(field(/Goal for the next few months/), { target: { value: "My own words" } })
    state.goals = goalsView(goalReady())
    await act(() => vi.advanceTimersByTimeAsync(3_100))
    await screen.findByRole("list", { name: "Changes" })
    expect(field(/Goal for the next few months/).value).toBe("My own words")
    expect(field(/Bodyweight/).value).toBe("auto")
  })

  test("Ask for changes needs a note, and sends it", async () => {
    const user = userEvent.setup()
    const { api, state } = await show({ goal: "aesthetics" }, goalsView(goalReady()), { "POST /workouts/goals": { body: {} } })
    await rows()
    await user.click(button("Ask for changes"))
    const dialog = within(await screen.findByRole("dialog"))
    expect(dialog.getByRole("heading", { name: "Ask for changes" })).toBeTruthy()
    expect(dialog.getByText(SENT)).toBeTruthy()
    const send = dialog.getByRole("button", { name: "Suggest my goals" }) as HTMLButtonElement
    expect(send.disabled).toBe(true)
    await user.type(dialog.getByLabelText("What should change?"), "A bit slower")
    expect(send.disabled).toBe(false)
    state.goals = goalsView(goalJob({ note: "A bit slower" }))
    await user.click(send)
    await waitFor(() => expect(api.to("POST", "/workouts/goals").map((c) => c.body)).toEqual([{ note: "A bit slower" }]))
    await screen.findByText("Working out your goals. This can take a few minutes.")
  })

  test("Dismiss drops it", async () => {
    const { api, state } = await show({ goal: "aesthetics" }, goalsView(goalReady()), { "POST /workouts/goals/goal-1/discard": { body: { ok: true } } })
    await rows()
    state.goals = goalsView()
    await userEvent.click(button("Dismiss"))
    await waitFor(() => expect(screen.queryByRole("region", { name: "Goal suggestion" })).toBeNull())
    expect(api.to("POST", "/workouts/goals/goal-1/discard")).toHaveLength(1)
  })

  test("Ask for changes is off while it cannot be asked for", async () => {
    await show({ goal: "aesthetics" }, goalsView(goalReady(), { canAsk: false, reason: "x" }))
    await rows()
    expect(button("Ask for changes").disabled).toBe(true)
  })

  test("a rowless suggestion (no changes to tick) cannot be used", async () => {
    await show({ goal: "aesthetics" }, goalsView(goalReady({ proposals: [] })))
    await screen.findByRole("list", { name: "Changes" })
    expect(button("Use these (0)").disabled).toBe(true)
  })

  test("long text wraps, and the buttons wrap, so nothing runs off a 375 px screen", async () => {
    const long = "A".repeat(200)
    await show({ goal: "aesthetics" }, goalsView(goalReady({ why: long, proposals: [{ field: "blockGoal", label: "Goal for the next few months", now: "Not set", proposed: long, value: long }] })))
    const text = await screen.findByText(long, { selector: "p" })
    expect(text.className).toContain("[overflow-wrap:anywhere]")
    expect(text.className).toContain("min-w-0")
    const proposed = screen.getAllByText(long).find((e) => e.tagName === "SPAN")!
    expect(proposed.className).toContain("[overflow-wrap:anywhere]")
    expect(button("Dismiss").parentElement!.className).toContain("flex-wrap")
  })
})

describe("answers that changed", () => {
  test("a suggestion made for other answers cannot be used: the text, Ask again with the same note, and Dismiss", async () => {
    const { api, state } = await show({ goal: "aesthetics" }, goalsView(goalReady({ stale: true, proposals: [], note: "By 5 March" })), { "POST /workouts/goals": { body: {} }, "POST /workouts/goals/goal-1/discard": { body: { ok: true } } })
    const b = within(await region())
    expect(b.getByText(STALE).getAttribute("role")).toBe("status")
    expect(b.queryByRole("button", { name: /Use these/ })).toBeNull()
    await userEvent.click(b.getByRole("button", { name: "Ask again" }))
    const dialog = within(await screen.findByRole("dialog"))
    expect((dialog.getByLabelText("Anything to keep in mind?") as HTMLTextAreaElement).value).toBe("By 5 March")
    state.goals = goalsView(goalJob())
    await userEvent.click(dialog.getByRole("button", { name: "Suggest my goals" }))
    await waitFor(() => expect(api.to("POST", "/workouts/goals")).toHaveLength(1))
  })

  test("the server refusing a use shows the same text with Ask again, even before the view knows", async () => {
    const { state } = await show({ goal: "aesthetics" }, goalsView(goalReady()), { "POST /workouts/goals/goal-1/accept": { status: 409, body: { error: STALE } } })
    await screen.findByRole("list", { name: "Changes" })
    await userEvent.click(button("Use these (4)"))
    expect(await screen.findByText(STALE)).toBeTruthy()
    expect(screen.getByRole("button", { name: "Ask again" })).toBeTruthy()
    expect(screen.queryByRole("button", { name: /Use these/ })).toBeNull()
    expect(state.goals.job!.stale).toBe(false)
  })

  test("Dismiss from there, and Ask again is off while it cannot be asked for", async () => {
    const { api, state } = await show({ goal: "aesthetics" }, goalsView(goalReady({ stale: true, proposals: [] }), { canAsk: false, reason: "x" }), { "POST /workouts/goals/goal-1/discard": { body: { ok: true } } })
    expect((within(await region()).getByRole("button", { name: "Ask again" }) as HTMLButtonElement).disabled).toBe(true)
    state.goals = goalsView()
    await userEvent.click(button("Dismiss"))
    await waitFor(() => expect(api.to("POST", "/workouts/goals/goal-1/discard")).toHaveLength(1))
  })
})

describe("the fields about weight", () => {
  test("Bodyweight shows for a look, the target for gain or lose, and Muscle while losing weight for fat loss or losing; a stale answer under another goal shows none", async () => {
    const user = userEvent.setup()
    await show({ goal: "aesthetics", weightDirection: "lose" }, goalsView(), { "PUT /workouts/preferences/weightDirection": { body: { ok: true, planType: null } }, "PUT /workouts/preferences/goal": { body: { ok: true, planType: null } } })
    expect(field(/Target bodyweight/)).toBeTruthy()
    expect(field(/Muscle while losing weight/).value).toBe("auto")
    expect(screen.getByText("Building is slower weight loss. Keeping allows a faster pace.")).toBeTruthy()
    await user.selectOptions(field(/Bodyweight/), "gain")
    await waitFor(() => expect(screen.queryByLabelText(/Muscle while losing weight/)).toBeNull())
    expect(screen.getByLabelText(/Target bodyweight/)).toBeTruthy()
    await user.selectOptions(field(/Bodyweight/), "hold")
    await waitFor(() => expect(screen.queryByLabelText(/Target bodyweight/)).toBeNull())
    await user.selectOptions(field(/Bodyweight/), "lose")
    await screen.findByLabelText(/Muscle while losing weight/)
    await user.selectOptions(field(/Training for/), "fat_loss")
    await waitFor(() => expect(screen.queryByLabelText(/Bodyweight$/)).toBeNull())
    expect(screen.getByLabelText(/Muscle while losing weight/)).toBeTruthy()
    // The answer for Bodyweight is still lose, but another goal does not show it or what depends on it.
    await user.selectOptions(field(/Training for/), "strength")
    await waitFor(() => expect(screen.queryByLabelText(/Muscle while losing weight/)).toBeNull())
    expect(screen.queryByLabelText(/Target bodyweight/)).toBeNull()
  })
})
