import { fireEvent, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test } from "vitest"
import type { PlanTypePick, PreferenceValue } from "@/lib/api"
import { WorkoutPreferences } from "@/pages/WorkoutPreferences"
import { later, mockApi, renderAt, type Handler } from "./helpers"
import { pick, preferences, suggestion } from "./fixtures"

const put = (key: string, handler: Handler = { body: { ok: true, planType: pick() } }) => ({ [`PUT /workouts/preferences/${key}`]: handler })

async function open(answers: Record<string, PreferenceValue> = {}, routes: Record<string, Handler> = {}, planType: PlanTypePick = pick()) {
  const api = mockApi({ "GET /workouts/preferences": { body: preferences(answers, planType) }, ...routes })
  renderAt(<WorkoutPreferences />)
  await screen.findByLabelText(/Training for/)
  return api
}
const field = (label: RegExp | string) => screen.getByLabelText(label) as HTMLInputElement & HTMLSelectElement
const noField = (label: RegExp | string) => expect(screen.queryByLabelText(label)).toBeNull()
const bodies = (api: Awaited<ReturnType<typeof open>>, key: string) => api.to("PUT", `/workouts/preferences/${key}`).map((c) => c.body)

describe("loading", () => {
  test("shows a skeleton, then the sections", async () => {
    mockApi({ "GET /workouts/preferences": { body: preferences() } })
    renderAt(<WorkoutPreferences />)
    expect(screen.queryByText("Goal")).toBeNull()
    expect(await screen.findByText("Goal")).toBeTruthy()
    for (const title of ["Plan options", "About you"]) expect(screen.getByText(title)).toBeTruthy()
    expect(screen.getByText(/Your AI assistant follows these/)).toBeTruthy()
    expect(screen.getByText("Weight and body measurements are read from your data.")).toBeTruthy()
  })

  test("an error can be retried", async () => {
    let fail = true
    const api = mockApi({ "GET /workouts/preferences": () => (fail ? { status: 500, body: { error: "No database" } } : { body: preferences() }) })
    renderAt(<WorkoutPreferences />)
    expect(await screen.findByText("No database")).toBeTruthy()
    fail = false
    await userEvent.click(screen.getByRole("button", { name: "Try again" }))
    expect(await screen.findByText("Goal")).toBeTruthy()
    expect(api.to("GET", "/workouts/preferences")).toHaveLength(2)
  })

  test("the saved answers are shown, and what is needed for a plan is marked until answered", async () => {
    await open({ goal: "general", yearGoal: "A 100 kg bench", deloads: false })
    expect(field(/Training for/).value).toBe("general")
    expect(field(/Goal for the next year/).value).toBe("A 100 kg bench")
    expect(field(/Schedule easier weeks/).getAttribute("aria-checked")).toBe("false")
    expect(field(/Plan type/).value).toBe("auto")
    // Only what is still unanswered is marked.
    expect(screen.getAllByText(/needed for a plan/).map((e) => e.parentElement!.textContent)).toEqual([expect.stringContaining("Lifting experience")])
  })
})

describe("fields that depend on others", () => {
  test("appear and go as the answers change, also two levels down", async () => {
    const user = userEvent.setup()
    await open({}, put("goal", { body: { ok: true, planType: pick() } }))
    noField(/Muscles to focus on/)
    noField(/Best squat/)
    await user.selectOptions(field(/Training for/), "aesthetics")
    expect(await screen.findByLabelText(/Muscles to focus on/)).toBeTruthy()
    expect(field(/Muscles to focus on/).value).toBe("auto")
    expect(screen.queryByRole("toolbar", { name: "Bring up" })).toBeNull()
  })

  test("a choice deeper down shows its own fields, and leaving the goal hides them all", async () => {
    const user = userEvent.setup()
    await open({ goal: "aesthetics" }, { ...put("focusBy"), ...put("goal") })
    await user.selectOptions(field(/Muscles to focus on/), "me")
    expect(await screen.findByRole("toolbar", { name: "Bring up" })).toBeTruthy()
    await user.selectOptions(field(/Training for/), "powerlifting")
    await waitFor(() => expect(screen.queryByLabelText(/Muscles to focus on/)).toBeNull())
    expect(screen.queryByRole("toolbar", { name: "Bring up" })).toBeNull()
    expect(screen.getByLabelText(/Best squat/)).toBeTruthy()
    expect(screen.getByText("One rep.")).toBeTruthy()
    expect(screen.getByText("(kg)")).toBeTruthy()
    expect(screen.getByLabelText(/Meet date/)).toBeTruthy()
  })

  test("a field can depend on any of several chosen options", async () => {
    const user = userEvent.setup()
    await open({}, put("injuries"))
    noField(/About the injury/)
    await user.click(within(screen.getByRole("toolbar", { name: "Injuries or sore joints" })).getByRole("button", { name: "Wrist" }))
    expect(await screen.findByLabelText(/About the injury/)).toBeTruthy()
  })

  test("an answer to a hidden field does not bring back what depends on it", async () => {
    await open({ goal: "powerlifting", focusBy: "me" })
    expect(screen.queryByRole("toolbar", { name: "Bring up" })).toBeNull()
    noField(/Muscles to focus on/)
  })
})

describe("saving", () => {
  test("a choice is saved at once, and says so", async () => {
    const user = userEvent.setup()
    const api = await open({}, put("goal"))
    await user.selectOptions(field(/Training for/), "general")
    expect(await screen.findByText("Saved")).toBeTruthy()
    expect(bodies(api, "goal")).toEqual([{ value: "general" }])
    expect(field(/Training for/).value).toBe("general")
    expect(screen.getAllByText(/needed for a plan/)).toHaveLength(1)
  })

  test("Not set clears it", async () => {
    const user = userEvent.setup()
    const api = await open({ goal: "general" }, put("goal"))
    await user.selectOptions(field(/Training for/), "")
    await screen.findByText("Saved")
    expect(bodies(api, "goal")).toEqual([{ value: null }])
    expect(field(/Training for/).value).toBe("")
    expect(screen.getAllByText(/needed for a plan/)).toHaveLength(2)
  })

  test("a field with a default has no Not set, and shows the default", async () => {
    await open()
    expect([...field(/Plan type/).options].map((o) => o.text)).toEqual(["Let the app pick", "Steady", "Heavy and light days"])
    expect(field(/Plan type/).value).toBe("auto")
    expect([...field(/Training for/).options][0].text).toBe("Not set")
  })

  test("a switch saves true or false", async () => {
    const user = userEvent.setup()
    const api = await open({}, put("deloads"))
    expect(field(/Schedule easier weeks/).getAttribute("aria-checked")).toBe("true")
    await user.click(field(/Schedule easier weeks/))
    await screen.findByText("Saved")
    await user.click(field(/Schedule easier weeks/))
    await waitFor(() => expect(bodies(api, "deloads")).toEqual([{ value: false }, { value: true }]))
    expect(field(/Schedule easier weeks/).getAttribute("aria-checked")).toBe("true")
  })

  test("several choices are saved as a list, and none as cleared", async () => {
    const user = userEvent.setup()
    const api = await open({ goal: "aesthetics", focusBy: "me" }, put("priorityMuscles"))
    const group = screen.getByRole("toolbar", { name: "Bring up" })
    await user.click(within(group).getByRole("button", { name: "Chest" }))
    await user.click(within(group).getByRole("button", { name: "Lats" }))
    await user.click(within(group).getByRole("button", { name: "Chest" }))
    await user.click(within(group).getByRole("button", { name: "Lats" }))
    await waitFor(() => expect(bodies(api, "priorityMuscles")).toEqual([{ value: ["chest"] }, { value: ["chest", "lats"] }, { value: ["lats"] }, { value: null }]))
    expect(within(group).getByRole("button", { name: "Chest" }).getAttribute("aria-pressed")).toBe("false")
  })

  test("a number is saved when the box is left, as a number; the same value is not sent again", async () => {
    const user = userEvent.setup()
    const api = await open({ goal: "powerlifting" }, put("squatMax"))
    const box = field(/Best squat/)
    await user.type(box, "182.5")
    expect(api.to("PUT", "/workouts/preferences/squatMax")).toHaveLength(0)
    await user.tab()
    await screen.findByText("Saved")
    expect(bodies(api, "squatMax")).toEqual([{ value: 182.5 }])
    await user.click(box)
    await user.tab()
    expect(bodies(api, "squatMax")).toHaveLength(1)
  })

  test("Enter saves, and emptying the box clears the answer", async () => {
    const user = userEvent.setup()
    const api = await open({ goal: "powerlifting", squatMax: 100 }, put("squatMax"))
    const box = field(/Best squat/)
    expect(box.value).toBe("100")
    await user.clear(box)
    await user.type(box, "{Enter}")
    await waitFor(() => expect(bodies(api, "squatMax")).toEqual([{ value: null }]))
  })

  test("a number box holding something unfinished says so and keeps the saved answer", async () => {
    const api = await open({ goal: "powerlifting", squatMax: 100 }, put("squatMax"))
    const box = field(/Best squat/)
    Object.defineProperty(box, "validity", { value: { badInput: true }, configurable: true })
    fireEvent.change(box, { target: { value: "" } })
    fireEvent.blur(box)
    expect(await screen.findByText("Enter a valid number")).toBeTruthy()
    expect(api.to("PUT", "/workouts/preferences/squatMax")).toHaveLength(0)
    Object.defineProperty(box, "validity", { value: { badInput: false }, configurable: true })
    fireEvent.blur(box)
    await waitFor(() => expect(screen.queryByText("Enter a valid number")).toBeNull())
  })

  test("a date and a text are saved when left, text trimmed", async () => {
    const user = userEvent.setup()
    const api = await open({ goal: "powerlifting" }, { ...put("meetDate"), ...put("yearGoal") })
    fireEvent.change(field(/Meet date/), { target: { value: "2027-03-01" } })
    fireEvent.blur(field(/Meet date/))
    await waitFor(() => expect(bodies(api, "meetDate")).toEqual([{ value: "2027-03-01" }]))
    const text = field(/Goal for the next year/)
    expect(text.maxLength).toBe(300)
    await user.type(text, "  A 100 kg bench  ")
    await user.tab()
    await waitFor(() => expect(bodies(api, "yearGoal")).toEqual([{ value: "A 100 kg bench" }]))
  })
})

describe("when saving fails", () => {
  test("a choice goes back to what is stored, and the reason is shown", async () => {
    const user = userEvent.setup()
    const api = await open({ goal: "general" }, put("goal", { status: 400, body: { error: "Training for: pick one of the options" } }))
    await user.selectOptions(field(/Training for/), "aesthetics")
    expect(await screen.findByText("Training for: pick one of the options")).toBeTruthy()
    await waitFor(() => expect(field(/Training for/).value).toBe("general"))
    expect(screen.queryByText("Saved")).toBeNull()
    expect(bodies(api, "goal")).toHaveLength(1)
    // The next try clears the message.
    await user.selectOptions(field(/Training for/), "aesthetics")
    await waitFor(() => expect(bodies(api, "goal")).toHaveLength(2))
  })

  test("typed text stays so it can be corrected", async () => {
    const user = userEvent.setup()
    await open({}, put("yearGoal", { status: 400, body: { error: "Goal for the next year: use at most 300 characters" } }))
    const text = field(/Goal for the next year/)
    await user.type(text, "Too long")
    await user.tab()
    expect(await screen.findByText(/use at most 300 characters/)).toBeTruthy()
    expect(text.value).toBe("Too long")
    expect(text.getAttribute("aria-invalid")).toBe("true")
  })

  test("a switch and a list that fail go back too, and say why", async () => {
    const user = userEvent.setup()
    await open({ goal: "aesthetics", focusBy: "me" }, { ...put("deloads", { status: 500, body: { error: "Something went wrong on the server" } }), ...put("priorityMuscles", { status: 400, body: { error: "Bring up: pick from the options" } }) })
    await user.click(field(/Schedule easier weeks/))
    expect(await screen.findByText("Something went wrong on the server")).toBeTruthy()
    await waitFor(() => expect(field(/Schedule easier weeks/).getAttribute("aria-checked")).toBe("true"))
    await user.click(within(screen.getByRole("toolbar", { name: "Bring up" })).getByRole("button", { name: "Chest" }))
    expect(await screen.findByText("Bring up: pick from the options")).toBeTruthy()
    await waitFor(() => expect(within(screen.getByRole("toolbar", { name: "Bring up" })).getByRole("button", { name: "Chest" }).getAttribute("aria-pressed")).toBe("false"))
  })
})

describe("quick changes", () => {
  test("are sent one after another, so the last one is what stays stored", async () => {
    const user = userEvent.setup()
    const first = later()
    const order: string[] = []
    const api = await open(
      {},
      put("goal", ({ body }) => {
        order.push(body.value)
        return body.value === "aesthetics" ? first.promise : { body: { ok: true, planType: pick() } }
      }),
    )
    await user.selectOptions(field(/Training for/), "aesthetics")
    await user.selectOptions(field(/Training for/), "general")
    // The second waits for the first: nothing is sent out of order.
    expect(order).toEqual(["aesthetics"])
    first.resolve({ body: { ok: true, planType: pick() } })
    await waitFor(() => expect(order).toEqual(["aesthetics", "general"]))
    expect(await screen.findByText("Saved")).toBeTruthy()
    expect(field(/Training for/).value).toBe("general")
    expect(bodies(api, "goal")).toEqual([{ value: "aesthetics" }, { value: "general" }])
  })

  test("an earlier save failing says nothing once a later one has been made", async () => {
    const user = userEvent.setup()
    const first = later()
    await open(
      { goal: "general" },
      put("goal", ({ body }) => (body.value === "aesthetics" ? first.promise : { body: { ok: true, planType: pick() } })),
    )
    await user.selectOptions(field(/Training for/), "aesthetics")
    await user.selectOptions(field(/Training for/), "powerlifting")
    first.resolve({ status: 400, body: { error: "Old failure" } })
    expect(await screen.findByText("Saved")).toBeTruthy()
    expect(screen.queryByText("Old failure")).toBeNull()
    expect(field(/Training for/).value).toBe("powerlifting")
  })

  test("a failing last save goes back to what the earlier one stored", async () => {
    const user = userEvent.setup()
    await open(
      { goal: "general" },
      put("goal", ({ body }) => (body.value === "aesthetics" ? { body: { ok: true, planType: pick() } } : { status: 400, body: { error: "Nope" } })),
    )
    await user.selectOptions(field(/Training for/), "aesthetics")
    await user.selectOptions(field(/Training for/), "powerlifting")
    expect(await screen.findByText("Nope")).toBeTruthy()
    await waitFor(() => expect(field(/Training for/).value).toBe("aesthetics"))
  })
})

describe("the plan type shown under Plan options", () => {
  test("is what the app picked, with its description and why", async () => {
    await open({}, {}, pick({ type: "heavy_light", label: "Heavy and light days", description: "Each lift twice a week.", reason: "You are training for strength.", chosenBy: "app" }))
    const note = screen.getByText("Plan type: Heavy and light days").closest("div")!
    expect(within(note).getByText("Each lift twice a week.")).toBeTruthy()
    expect(within(note).getByText("You are training for strength.")).toBeTruthy()
    // It sits at the top of Plan options, above the Plan type field itself.
    const options = note.closest("[data-slot=card]")!
    expect(options.textContent?.startsWith("Plan options")).toBe(true)
    expect(note.compareDocumentPosition(field(/Plan type/)) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(screen.getAllByText(/^Plan type:/)).toHaveLength(1)
  })

  test("says what is missing while nothing can be picked", async () => {
    await open({}, {}, pick({ type: null, label: null, description: null, chosenBy: null, reason: "Set your goal and your lifting experience and the app will pick a plan type." }))
    expect(screen.getByText("Plan type: not picked yet")).toBeTruthy()
    expect(screen.getByText(/Set your goal and your lifting experience/)).toBeTruthy()
  })

  test("follows each save, and not a save that failed", async () => {
    const user = userEvent.setup()
    await open(
      {},
      {
        ...put("goal", { body: { ok: true, planType: pick({ type: "heavy_light", label: "Heavy and light days", reason: "You are training for strength." }) } }),
        ...put("planType", { status: 400, body: { error: "Plan type: pick one of the options" } }),
      },
      pick({ type: null, label: null, description: null, chosenBy: null, reason: "Set your goal and the app will pick a plan type." }),
    )
    expect(screen.getByText("Plan type: not picked yet")).toBeTruthy()
    await user.selectOptions(field(/Training for/), "general")
    expect(await screen.findByText("Plan type: Heavy and light days")).toBeTruthy()
    expect(screen.getByText("You are training for strength.")).toBeTruthy()
    await user.selectOptions(field(/Plan type/), "steady")
    expect(await screen.findByText("Plan type: pick one of the options")).toBeTruthy()
    expect(screen.getByText("Plan type: Heavy and light days")).toBeTruthy()
  })

  test("the newest save decides when answers arrive out of order", async () => {
    const user = userEvent.setup()
    const slow = later()
    await open(
      {},
      {
        ...put("goal", () => slow.promise),
        ...put("experience", { body: { ok: true, planType: pick({ type: "beginner", label: "Beginner", reason: "You have lifted for under a year." }) } }),
      },
    )
    await user.selectOptions(field(/Training for/), "general")
    await user.selectOptions(field(/Lifting experience/), "new")
    expect(await screen.findByText("Plan type: Beginner")).toBeTruthy()
    // The older save is answered last, with what was true before the newer one.
    slow.resolve({ body: { ok: true, planType: pick({ type: "steady", label: "Steady", reason: "Older answer." }) } })
    await waitFor(() => expect(screen.getAllByText("Saved").length).toBeGreaterThan(0))
    expect(screen.getByText("Plan type: Beginner")).toBeTruthy()
    expect(screen.queryByText("Older answer.")).toBeNull()
  })

  test("a person's own choice reads as theirs", async () => {
    const user = userEvent.setup()
    await open({}, put("planType", { body: { ok: true, planType: pick({ type: "heavy_light", label: "Heavy and light days", chosenBy: "person", reason: "You chose Heavy and light days." }) } }))
    await user.selectOptions(field(/Plan type/), "heavy_light")
    expect(await screen.findByText("You chose Heavy and light days.")).toBeTruthy()
  })
})

describe("suggested changes", () => {
  const decision = (id: number, action: "accept" | "decline", handler: Handler) => ({ [`POST /workouts/preferences/suggestions/${id}/${action}`]: handler })
  const accepted = (key: string, value: PreferenceValue | null, planType: PlanTypePick = pick()) => ({ body: { ok: true, key, value, planType } })
  const show = async (suggestions: ReturnType<typeof suggestion>[], answers: Record<string, PreferenceValue> = { goal: "general" }, routes: Record<string, Handler> = {}) => {
    const api = mockApi({ "GET /workouts/preferences": { body: preferences(answers, pick(), suggestions) }, ...routes })
    renderAt(<WorkoutPreferences />)
    await screen.findByText("Goal")
    return api
  }
  // The buttons are named for their field too, so a field is the labelled thing that is not a button.
  const field = (label: RegExp) => screen.getAllByLabelText(label).find((e) => e.tagName !== "BUTTON") as HTMLInputElement & HTMLSelectElement
  const buttons = (label: string) => [screen.getByRole("button", { name: `Accept change to ${label}` }), screen.getByRole("button", { name: `Decline change to ${label}` })]

  test("there is no card when nothing is suggested", async () => {
    await show([])
    expect(screen.queryByText("Suggested changes")).toBeNull()
  })

  test("a card at the top shows the field, now and suggested in words, the reason, who and when, and buttons named for the field", async () => {
    await show([suggestion({ created: "2026-12-20T10:00:00Z" })])
    const card = screen.getByText("Suggested changes").closest("[data-slot=card]") as HTMLElement
    expect(card.parentElement!.firstElementChild).toBe(card)
    expect(within(card).getByText("Training for")).toBeTruthy()
    expect(card.textContent).toContain("Now: General fitness")
    expect(card.textContent).toContain("Suggested: Powerlifting")
    expect(within(card).getByText("You said you want to compete")).toBeTruthy()
    expect(card.textContent).toContain(`Suggested by Claude on ${new Date("2026-12-20T10:00:00Z").toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" })}`)
    expect(within(card).getByText(/Nothing changes until you accept it/)).toBeTruthy()
    const [accept, decline] = buttons("Training for")
    expect(accept.textContent).toBe("Accept")
    expect(decline.textContent).toBe("Decline")
  })

  test("an unknown assistant is named plainly", async () => {
    await show([suggestion({ author: null })])
    expect(screen.getByText(/Suggested by your AI assistant on/)).toBeTruthy()
  })

  test("the reason and the name are plain text, wrapped, however long", async () => {
    const long = "W".repeat(300)
    const html = '<img src=x onerror=alert(1)> <b>bold</b>'
    await show([suggestion({ reason: `${html} ${long}`, author: html })])
    const card = screen.getByText("Suggested changes").closest("[data-slot=card]") as HTMLElement
    expect(card.querySelector("img, b")).toBeNull()
    const reason = within(card).getByText(`${html} ${long}`)
    expect(reason.className).toContain("[overflow-wrap:anywhere]")
    expect(reason.className).toContain("min-w-0")
    expect(within(card).getByText(`Suggested by ${html} on`, { exact: false }).className).toContain("[overflow-wrap:anywhere]")
    for (const p of card.querySelectorAll("p")) expect(p.className).toContain("[overflow-wrap:anywhere]")
  })

  test("accepting sends one request, shows the new value below, and keeps what was typed in other fields", async () => {
    const user = userEvent.setup()
    const api = await show(
      [suggestion(), suggestion({ id: 2, key: "goal", proposed: { text: "Size and looks", value: "aesthetics" } })],
      { goal: "general" },
      decision(1, "accept", accepted("goal", "powerlifting", pick({ type: "heavy_light", label: "Heavy and light days", reason: "You are training for strength." }))),
    )
    expect(field(/Training for/).value).toBe("general")
    // Typed, not yet left: no blur, so it is not saved and must survive.
    fireEvent.change(field(/Goal for the next year/), { target: { value: "Half-written goal" } })
    await user.click(screen.getAllByRole("button", { name: "Accept change to Training for" })[0])
    await waitFor(() => expect(field(/Training for/).value).toBe("powerlifting"))
    expect(api.to("POST", "/workouts/preferences/suggestions/1/accept")).toHaveLength(1)
    expect(api.to("PUT", "/workouts/preferences/goal")).toHaveLength(0)
    expect(field(/Goal for the next year/).value).toBe("Half-written goal")
    expect(api.to("PUT", "/workouts/preferences/yearGoal")).toHaveLength(0)
    // The other suggestion for the same field is out of date now, and the pick follows.
    expect(screen.queryByText("Suggested changes")).toBeNull()
    expect(screen.getByText("Plan type: Heavy and light days")).toBeTruthy()
    // It shows the field's own fields, as if the person had chosen it.
    expect(screen.getByLabelText(/Best squat/)).toBeTruthy()
  })

  test("accepting a clearing shows Not set", async () => {
    const user = userEvent.setup()
    await show([suggestion({ proposed: { text: "Not set", value: null } })], { goal: "general" }, decision(1, "accept", accepted("goal", null)))
    await user.click(buttons("Training for")[0])
    await waitFor(() => expect(field(/Training for/).value).toBe(""))
    expect(screen.queryByText("Suggested changes")).toBeNull()
  })

  test("declining sends one request, removes it, and changes nothing below", async () => {
    const user = userEvent.setup()
    const api = await show([suggestion(), suggestion({ id: 2, key: "yearGoal", label: "Goal for the next year", current: { text: "Not set", value: null }, proposed: { text: "Big bench", value: "Big bench" } })], { goal: "general" }, decision(1, "decline", { body: { ok: true } }))
    await user.click(buttons("Training for")[1])
    await waitFor(() => expect(screen.queryByRole("button", { name: "Decline change to Training for" })).toBeNull())
    expect(api.to("POST", "/workouts/preferences/suggestions/1/decline")).toHaveLength(1)
    expect(field(/Training for/).value).toBe("general")
    expect(api.calls.filter((c) => c.method === "PUT")).toHaveLength(0)
    expect(screen.getByText("Suggested changes")).toBeTruthy()
    expect(screen.getByRole("button", { name: "Accept change to Goal for the next year" })).toBeTruthy()
  })

  test("a refusal is shown, the list is fetched again, and the form is untouched", async () => {
    const user = userEvent.setup()
    let calls = 0
    const api = mockApi({
      "GET /workouts/preferences": () => ({ body: preferences({ goal: "general" }, pick(), ++calls === 1 ? [suggestion()] : []) }),
      ...decision(1, "accept", { status: 409, body: { error: "This suggestion is out of date: the preference changed after it was made, so nothing was changed." } }),
    })
    renderAt(<WorkoutPreferences />)
    await screen.findByText("Goal")
    fireEvent.change(field(/Goal for the next year/), { target: { value: "Keep me" } })
    await user.click(buttons("Training for")[0])
    expect((await screen.findByRole("alert")).textContent).toBe("Training for: This suggestion is out of date: the preference changed after it was made, so nothing was changed.")
    await waitFor(() => expect(api.to("GET", "/workouts/preferences")).toHaveLength(2))
    expect(screen.queryByRole("button", { name: "Accept change to Training for" })).toBeNull()
    expect(field(/Goal for the next year/).value).toBe("Keep me")
    expect(field(/Training for/).value).toBe("general")
  })

  test("when the server cannot be reached the message says so and the buttons work again", async () => {
    const user = userEvent.setup()
    await show([suggestion()], { goal: "general" }, decision(1, "decline", { status: 500, body: { error: "Something went wrong on the server" } }))
    await user.click(buttons("Training for")[1])
    expect((await screen.findByRole("alert")).textContent).toBe("Training for: Something went wrong on the server")
    await waitFor(() => expect((buttons("Training for")[1] as HTMLButtonElement).disabled).toBe(false))
    // The next try clears the message.
    mockApi({ "GET /workouts/preferences": { body: preferences({ goal: "general" }, pick(), [suggestion()]) }, ...decision(1, "decline", { body: { ok: true } }) })
    await user.click(buttons("Training for")[1])
    await waitFor(() => expect(screen.queryByRole("alert")).toBeNull())
  })

  test("while one is sent, a second click sends nothing, and every button waits", async () => {
    const user = userEvent.setup()
    const slow = later()
    const api = await show([suggestion(), suggestion({ id: 2, key: "yearGoal", label: "Goal for the next year", proposed: { text: "x", value: "x" } })], { goal: "general" }, decision(1, "accept", () => slow.promise))
    const [accept] = buttons("Training for")
    await user.click(accept)
    await waitFor(() => expect((accept as HTMLButtonElement).disabled).toBe(true))
    expect((screen.getByRole("button", { name: "Decline change to Goal for the next year" }) as HTMLButtonElement).disabled).toBe(true)
    // Clicking again, here or on the other suggestion, sends nothing.
    await user.dblClick(accept)
    await user.click(screen.getByRole("button", { name: "Accept change to Goal for the next year" }))
    expect(api.calls.filter((c) => c.method === "POST")).toHaveLength(1)
    slow.resolve(accepted("goal", "powerlifting"))
    await waitFor(() => expect(field(/Training for/).value).toBe("powerlifting"))
    expect((screen.getByRole("button", { name: "Accept change to Goal for the next year" }) as HTMLButtonElement).disabled).toBe(false)
  })

  test("the plan type of a save made after the accept started is not overwritten by the accept's answer", async () => {
    const user = userEvent.setup()
    const slow = later()
    await show(
      [suggestion({ key: "experience", label: "Lifting experience", proposed: { text: "Under 1 year", value: "new" } })],
      {},
      {
        ...decision(1, "accept", () => slow.promise),
        ...put("goal", { body: { ok: true, planType: pick({ type: "beginner", label: "Beginner", reason: "Newer." }) } }),
      },
    )
    await user.click(buttons("Lifting experience")[0])
    await user.selectOptions(field(/Training for/), "general")
    expect(await screen.findByText("Plan type: Beginner")).toBeTruthy()
    slow.resolve(accepted("experience", "new", pick({ type: "steady", label: "Steady", reason: "Older." })))
    await waitFor(() => expect(field(/Lifting experience/).value).toBe("new"))
    expect(screen.getByText("Plan type: Beginner")).toBeTruthy()
  })

  test("a suggestion for a field the person then changed themselves goes away", async () => {
    const user = userEvent.setup()
    await show([suggestion()], { goal: "general" }, put("goal"))
    await user.selectOptions(field(/Training for/), "aesthetics")
    await waitFor(() => expect(screen.queryByText("Suggested changes")).toBeNull())
  })
})
