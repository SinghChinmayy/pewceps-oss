import { screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { useState } from "react"
import { describe, expect, test } from "vitest"
import type { HevyRoutine, RoutineState } from "@/lib/api"
import { formatStamp } from "@/lib/format"
import { HevyRoutineCard } from "@/pages/HevyRoutine"
import { WorkoutPlanner } from "@/pages/WorkoutPlanner"
import { painData, planner, progress } from "./fixtures"
import { later, mockApi, renderAt, type Reply } from "./helpers"

const routine = (extra: Partial<HevyRoutine> = {}): HevyRoutine => ({
  enabled: false,
  state: "off",
  title: "Pewceps: next workout",
  sentAt: null,
  skipped: [],
  error: null,
  hasKey: true,
  hasRoutine: false,
  preview: ["Squat (Barbell): 3 × 5 at 100 kg", "Lunge: 3 × 8–12 at 20 kg"],
  ...extra,
})
const sent = (state: RoutineState, extra: Partial<HevyRoutine> = {}) => routine({ enabled: true, state, sentAt: "2026-01-08T10:00:00.000Z", ...extra })
const show = (initial: HevyRoutine, routes: Parameters<typeof mockApi>[0] = {}) => {
  const api = mockApi({ "GET /workouts/hevy-routine": { body: initial }, ...routes })
  renderAt(<HevyRoutineCard tick={0} />)
  return api
}
const card = () => screen.findByRole("region", { name: "Send to Hevy" })
const THE_STATEMENT =
  "Pewceps will create one routine in your Hevy account called 'Pewceps: next workout' and keep it up to date. It never changes your other routines. Hevy does not let apps delete routines, so if you turn this off you can delete it in Hevy."

describe("off", () => {
  test("explains itself, shows what would be sent, and asks before doing anything", async () => {
    const u = userEvent.setup()
    const api = show(routine(), { "POST /workouts/hevy-routine/enable": { body: sent("ok") } })
    const c = within(await card())
    expect(c.getByText("Keep your next workout in Hevy as one routine, ready to start in the app.")).toBeTruthy()
    expect(within(c.getByRole("list", { name: "What is sent" })).getAllByRole("listitem").map((li) => li.textContent)).toEqual(["Squat (Barbell): 3 × 5 at 100 kg", "Lunge: 3 × 8–12 at 20 kg"])
    expect(c.queryByText(/Connect Hevy/)).toBeNull()
    expect(c.queryByRole("button", { name: "Turn off" })).toBeNull()
    await u.click(c.getByRole("button", { name: "Turn on" }))
    // Nothing is sent yet: the dialog says exactly what will happen.
    const dialog = within(await screen.findByRole("dialog", { name: "Send your next workout to Hevy?" }))
    expect(dialog.getByText(THE_STATEMENT)).toBeTruthy()
    expect(api.to("POST", "/workouts/hevy-routine/enable")).toHaveLength(0)
    await u.click(dialog.getByRole("button", { name: "Cancel" }))
    expect(screen.queryByRole("dialog")).toBeNull()
    expect(api.to("POST", "/workouts/hevy-routine/enable")).toHaveLength(0)
  })

  test("Turn on in the dialog sends one request, closes the dialog, and shows the result", async () => {
    const u = userEvent.setup()
    let current = routine()
    const go = later<Reply>()
    const api = show(routine(), {
      "GET /workouts/hevy-routine": () => ({ body: current }),
      "POST /workouts/hevy-routine/enable": async () => {
        const reply = await go.promise
        current = sent("ok")
        return reply
      },
    })
    await u.click(within(await card()).getByRole("button", { name: "Turn on" }))
    const dialog = within(await screen.findByRole("dialog"))
    await u.click(dialog.getByRole("button", { name: "Turn on" }))
    // While it is on its way nothing can be pressed again.
    await waitFor(() => expect((dialog.getByRole("button", { name: "Turn on" }) as HTMLButtonElement).disabled).toBe(true))
    expect((dialog.getByRole("button", { name: "Cancel" }) as HTMLButtonElement).disabled).toBe(true)
    await u.keyboard("{Escape}")
    expect(screen.queryByRole("dialog")).not.toBeNull()
    go.resolve({ body: current })
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(await screen.findByText(`Sent to Hevy ${formatStamp("2026-01-08T10:00:00.000Z")}`)).toBeTruthy()
    expect(api.to("POST", "/workouts/hevy-routine/enable")).toHaveLength(1)
    expect(screen.getByRole("button", { name: "Turn off" })).toBeTruthy()
  })

  test("the dialog closes with Escape when nothing is on its way", async () => {
    const u = userEvent.setup()
    show(routine())
    await u.click(within(await card()).getByRole("button", { name: "Turn on" }))
    await screen.findByRole("dialog")
    await u.keyboard("{Escape}")
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
  })

  test("a refusal is shown in the dialog, which stays open", async () => {
    const u = userEvent.setup()
    show(routine(), { "POST /workouts/hevy-routine/enable": { status: 409, body: { error: "There is no workout plan yet." } } })
    await u.click(within(await card()).getByRole("button", { name: "Turn on" }))
    const dialog = within(await screen.findByRole("dialog"))
    await u.click(dialog.getByRole("button", { name: "Turn on" }))
    expect(await dialog.findByText("There is no workout plan yet.")).toBeTruthy()
    expect(screen.getByRole("dialog")).toBeTruthy()
    await u.click(dialog.getByRole("button", { name: "Cancel" }))
    // Back on the card the same refusal is still shown once the dialog is gone.
    expect(within(await card()).queryByText("There is no workout plan yet.")).not.toBeNull()
  })

  test("without a Hevy key it says to connect Hevy in Settings and cannot be turned on", async () => {
    show(routine({ hasKey: false }))
    const c = within(await card())
    expect(c.getByRole("link", { name: "Settings" }).getAttribute("href")).toBe("/settings")
    expect(c.getByText(/to send your next workout there/)).toBeTruthy()
    expect((c.getByRole("button", { name: "Turn on" }) as HTMLButtonElement).disabled).toBe(true)
  })

  test("says when there is nothing to send, and which exercises are left out because they are not Hevy exercises", async () => {
    show(routine({ preview: [], skipped: ["Sled push", "Farmer walk"] }))
    const c = within(await card())
    expect(c.getByText("There is no workout to send right now.")).toBeTruthy()
    expect(c.getByText("Not included, because they are not Hevy exercises: Sled push, Farmer walk.")).toBeTruthy()
    expect(c.queryByRole("list", { name: "What is sent" })).toBeNull()
  })

  test("after turning it off, says the routine is still in Hevy and can be deleted there", async () => {
    show(routine({ hasRoutine: true }))
    expect(within(await card()).getByText("The routine is still in your Hevy. You can delete it there.")).toBeTruthy()
  })
})

describe("on", () => {
  test("sent: the time, what is in it, and Turn off, which turns it off", async () => {
    const u = userEvent.setup()
    let current = sent("ok", { hasRoutine: true })
    const api = show(current, { "GET /workouts/hevy-routine": () => ({ body: current }), "POST /workouts/hevy-routine/disable": () => ((current = routine({ hasRoutine: true })), { body: current }) })
    const c = within(await card())
    expect(c.getByText(`Sent to Hevy ${formatStamp("2026-01-08T10:00:00.000Z")}`)).toBeTruthy()
    expect(c.getByRole("list", { name: "What is sent" })).toBeTruthy()
    expect(c.queryByRole("button", { name: "Replace it" })).toBeNull()
    await u.click(c.getByRole("button", { name: "Turn off" }))
    expect(await screen.findByText("Keep your next workout in Hevy as one routine, ready to start in the app.")).toBeTruthy()
    expect(api.to("POST", "/workouts/hevy-routine/disable")).toHaveLength(1)
    expect(screen.getByText("The routine is still in your Hevy. You can delete it there.")).toBeTruthy()
  })

  test("turned on but not sent yet", async () => {
    show(sent("idle", { sentAt: null }))
    expect(within(await card()).getByText("Turned on. The routine is sent at the next sync.")).toBeTruthy()
  })

  const problems: [RoutineState, string, string[], string][] = [
    ["edited", "You changed this routine in Hevy. Pewceps will not overwrite your changes unless you say so.", ["Replace it"], "replace"],
    ["deleted", "You deleted this routine in Hevy. Pewceps will not create it again unless you say so.", ["Create it again"], "recreate"],
    ["unclear", "We could not tell whether Hevy created it.", ["Check again", "Create it"], "retry"],
    ["failed", "Your Hevy account is at its routine limit. Delete one in Hevy or upgrade, then press Try again.", ["Try again"], "retry"],
  ]
  test.each(problems)("%s: the message and its buttons", async (state, message, buttons, path) => {
    const u = userEvent.setup()
    let current = sent(state, { error: message })
    const api = show(current, { "GET /workouts/hevy-routine": () => ({ body: current }), [`POST /workouts/hevy-routine/${path}`]: () => ((current = sent("ok")), { body: current }) })
    const c = within(await card())
    expect(c.getByText(message)).toBeTruthy()
    expect(c.getByText("The routine in Hevy needs your attention.")).toBeTruthy()
    expect(c.getAllByRole("button").map((b) => b.textContent)).toEqual([...buttons, "Turn off"])
    await u.click(c.getByRole("button", { name: buttons[0] }))
    await waitFor(() => expect(api.to("POST", `/workouts/hevy-routine/${path}`)).toHaveLength(1))
    expect(await screen.findByText(/^Sent to Hevy/)).toBeTruthy()
  })

  test("a failure message is shown as an alert", async () => {
    show(sent("failed", { error: "Hevy did not accept the API key. Check it in Settings." }))
    const c = within(await card())
    expect(c.getByRole("alert").textContent).toContain("Hevy did not accept the API key.")
  })

  test("Create it, the second button of the unclear state, creates; two clicks cannot send two requests", async () => {
    const u = userEvent.setup()
    const go = later<Reply>()
    const api = show(sent("unclear", { error: "We could not tell whether Hevy created it." }), { "POST /workouts/hevy-routine/recreate": () => go.promise })
    const c = within(await card())
    await u.click(c.getByRole("button", { name: "Create it" }))
    await waitFor(() => expect((c.getByRole("button", { name: "Check again" }) as HTMLButtonElement).disabled).toBe(true))
    expect((c.getByRole("button", { name: "Turn off" }) as HTMLButtonElement).disabled).toBe(true)
    await u.click(c.getByRole("button", { name: "Create it" }))
    go.resolve({ body: sent("ok") })
    await waitFor(() => expect(c.getByRole("button", { name: "Turn off" })).toBeTruthy())
    expect(api.to("POST", "/workouts/hevy-routine/recreate")).toHaveLength(1)
  })

  test("a refusal from the server is shown on the card, and the buttons come back", async () => {
    const u = userEvent.setup()
    show(sent("edited", { error: "You changed this routine in Hevy." }), { "POST /workouts/hevy-routine/replace": { status: 409, body: { error: "The routine has not been changed in Hevy, so there is nothing to replace." } } })
    const c = within(await card())
    await u.click(c.getByRole("button", { name: "Replace it" }))
    expect(await c.findByText("The routine has not been changed in Hevy, so there is nothing to replace.")).toBeTruthy()
    expect((c.getByRole("button", { name: "Replace it" }) as HTMLButtonElement).disabled).toBe(false)
  })
})

describe("loading and failing", () => {
  test("a skeleton, then the card", async () => {
    const go = later<Reply>()
    mockApi({ "GET /workouts/hevy-routine": () => go.promise })
    renderAt(<HevyRoutineCard tick={0} />)
    expect(screen.queryByRole("region", { name: "Send to Hevy" })).toBeNull()
    go.resolve({ body: routine() })
    expect(await card()).toBeTruthy()
  })

  test("an error can be retried", async () => {
    const u = userEvent.setup()
    let fail = true
    const api = show(routine(), { "GET /workouts/hevy-routine": () => (fail ? { status: 500, body: { error: "Database is down" } } : { body: routine() }) })
    expect(await screen.findByText("Database is down")).toBeTruthy()
    fail = false
    await u.click(screen.getByRole("button", { name: "Try again" }))
    expect(await card()).toBeTruthy()
    expect(api.to("GET", "/workouts/hevy-routine")).toHaveLength(2)
  })

  test("it reloads when something else on the page changed the next workout", async () => {
    const u = userEvent.setup()
    const api = mockApi({ "GET /workouts/hevy-routine": { body: routine() } })
    function Page() {
      const [tick, setTick] = useState(0)
      return (
        <>
          <button onClick={() => setTick((t) => t + 1)}>Something changed</button>
          <HevyRoutineCard tick={tick} />
        </>
      )
    }
    renderAt(<Page />)
    await card()
    expect(api.to("GET", "/workouts/hevy-routine")).toHaveLength(1)
    await u.click(screen.getByRole("button", { name: "Something changed" }))
    await waitFor(() => expect(api.to("GET", "/workouts/hevy-routine")).toHaveLength(2))
  })
})

describe("in the Planner", () => {
  test("is there when there is a plan, and not when there is none", async () => {
    mockApi({ "GET /workouts/plan": { body: planner() }, "GET /workouts/progress": { body: progress() }, "GET /workouts/pain": { body: painData() }, "GET /workouts/hevy-routine": { body: routine() } })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    expect(await card()).toBeTruthy()
    // It sits with the week, below the plan's description.
    expect((await screen.findByText("Spring plan")).compareDocumentPosition(await card()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  test("no plan, no card, and no request about it", async () => {
    const api = mockApi({ "GET /workouts/plan": { body: planner([]) } })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await screen.findByText("No plan yet")
    expect(screen.queryByRole("region", { name: "Send to Hevy" })).toBeNull()
    expect(api.to("GET", "/workouts/hevy-routine")).toHaveLength(0)
  })
})
