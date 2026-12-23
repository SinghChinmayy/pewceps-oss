import { screen, waitFor } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test } from "vitest"
import { Workouts } from "@/pages/Workouts"
import { planner, preferences, progress, suggestion } from "./fixtures"
import { mockApi, renderAt } from "./helpers"

const routes = {
  "GET /data/workouts": { body: { type: "workouts", metric: null, metrics: [], from: "2026-01-01", to: "2026-01-31", timeZone: "UTC", sources: [], points: [] } },
  "GET /workouts/plan": { body: planner([]) },
  "GET /workouts/progress": { body: progress() },
  "GET /workouts/preferences": { body: preferences() },
}
const tab = (name: string) => screen.getByRole("tab", { name })
const where = () => screen.getByTestId("where").textContent

describe("Workouts", () => {
  test("opens on History, with a way back home", async () => {
    mockApi(routes)
    renderAt(<Workouts />, "/workouts")
    expect(screen.getByRole("heading", { name: "Workouts" })).toBeTruthy()
    expect(screen.getByRole("link", { name: "Back to home" }).getAttribute("href")).toBe("/")
    expect(tab("History").getAttribute("aria-selected")).toBe("true")
    expect(await screen.findByText("No data yet")).toBeTruthy()
    expect(screen.queryByText("No plan yet")).toBeNull()
  })

  test("the tabs switch between History, Planner and Preferences, and the address follows", async () => {
    const user = userEvent.setup()
    mockApi(routes)
    renderAt(<Workouts />, "/workouts")
    await user.click(tab("Planner"))
    expect(await screen.findByText("No plan yet")).toBeTruthy()
    expect(where()).toBe("/workouts?tab=planner")
    expect(tab("Planner").getAttribute("aria-selected")).toBe("true")
    await user.click(tab("Preferences"))
    expect(await screen.findByText("Plan options")).toBeTruthy()
    expect(where()).toBe("/workouts?tab=preferences")
    await user.click(tab("History"))
    expect(await screen.findByText("No data yet")).toBeTruthy()
    expect(where()).toBe("/workouts?tab=history")
  })

  test("a link to a tab opens it", async () => {
    mockApi(routes)
    renderAt(<Workouts />, "/workouts?tab=preferences")
    expect(await screen.findByText("Plan options")).toBeTruthy()
    expect(tab("Preferences").getAttribute("aria-selected")).toBe("true")
  })

  test("Open preferences on the empty Planner goes to the Preferences tab", async () => {
    const user = userEvent.setup()
    mockApi(routes)
    renderAt(<Workouts />, "/workouts?tab=planner")
    await user.click(await screen.findByRole("button", { name: "Open preferences" }))
    await waitFor(() => expect(tab("Preferences").getAttribute("aria-selected")).toBe("true"))
    expect(await screen.findByText("Plan options")).toBeTruthy()
  })

  test("Review suggestions on the Planner goes to the Preferences tab, which shows them", async () => {
    const user = userEvent.setup()
    mockApi({ ...routes, "GET /workouts/plan": { body: planner(undefined, { suggestionCount: 1 }) }, "GET /workouts/preferences": { body: preferences({}, undefined, [suggestion()]) } })
    renderAt(<Workouts />, "/workouts?tab=planner")
    await user.click(await screen.findByRole("button", { name: "Review suggestions" }))
    await waitFor(() => expect(tab("Preferences").getAttribute("aria-selected")).toBe("true"))
    expect(await screen.findByText("Suggested changes")).toBeTruthy()
  })
})
