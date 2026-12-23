import { cleanup, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test, vi } from "vitest"
import type { DroppedExercise, FittedExercise, PainAdjustment, PlanTarget, TargetChange, WeekProgress } from "@/lib/api"
import { formatDay } from "@/lib/format"
import { WorkoutPlanner } from "@/pages/WorkoutPlanner"
import { bench, curl, ex, hold, painData, plank, planner, progress, row, set, version, written } from "./fixtures"
import { later, mockApi, renderAt } from "./helpers"

const days = (from: string, to: string) => `${formatDay(from, false)} – ${formatDay(to, false)}`
const show = (routes: Parameters<typeof mockApi>[0], openPreferences = vi.fn()) => {
  // The pain section asks for its own data; most tests have nothing to say about it.
  const api = mockApi({ "GET /workouts/plan": { body: planner() }, "GET /workouts/progress": { body: progress() }, "GET /workouts/pain": { body: painData() }, ...routes })
  renderAt(<WorkoutPlanner openPreferences={openPreferences} />)
  return { api, openPreferences }
}
const card = (title: string | RegExp) => {
  const hit = [...document.querySelectorAll("[data-slot=card-title]")].find((t) => (typeof title === "string" ? t.textContent === title : title.test(t.textContent ?? "")))
  if (!hit) throw new Error(`No card titled ${title}`)
  return hit.closest("[data-slot=card]") as HTMLElement
}
const counts = () => screen.getByText(/workouts? done|No workouts planned/).textContent

describe("with no plan", () => {
  test("says so and points to preferences and to connecting an assistant", async () => {
    const { openPreferences } = show({ "GET /workouts/plan": { body: planner([]) } })
    expect(await screen.findByText("No plan yet")).toBeTruthy()
    await userEvent.click(screen.getByRole("button", { name: "Open preferences" }))
    expect(openPreferences).toHaveBeenCalledOnce()
    expect(screen.getByRole("link", { name: "Connect an assistant" }).getAttribute("href")).toBe("/settings?tab=ai")
    expect(screen.queryByText("Previous")).toBeNull()
  })

  test("shows a skeleton while it loads, then an error that can be retried", async () => {
    let fail = true
    const { api } = show({ "GET /workouts/plan": () => (fail ? { status: 500, body: { error: "Database is down" } } : { body: planner() }) })
    expect(screen.queryByText("Spring plan")).toBeNull()
    expect(await screen.findByText("Database is down")).toBeTruthy()
    fail = false
    await userEvent.click(screen.getByRole("button", { name: "Try again" }))
    expect(await screen.findByText("Spring plan")).toBeTruthy()
    expect(api.to("GET", "/workouts/plan")).toHaveLength(2)
  })

  test("a network failure says the server cannot be reached", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("offline")))
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    expect(await screen.findByText("Can't reach the Pewceps server")).toBeTruthy()
  })
})

describe("the plan", () => {
  test("shows its title, type with its description, reason, progression and start date", async () => {
    show({})
    await screen.findByText("Spring plan")
    const c = card("Spring plan")
    expect(within(c).getByText("Steady.")).toBeTruthy()
    expect(within(c).getByText("The same plan every week.")).toBeTruthy()
    expect(within(c).getByText("Reason 1")).toBeTruthy()
    expect(within(c).getByText("Add a rep each week, then weight.")).toBeTruthy()
    expect(within(c).getByText(`Starts ${formatDay("2026-01-05", false)}.`)).toBeTruthy()
    expect(within(c).getByText(/Version 1 · 8 weeks · Saved .* by Claude/)).toBeTruthy()
    expect(screen.queryByText("This plan may need an update")).toBeNull()
  })

  test("a one-week plan, a version made by going back, and a plan without progression read correctly", async () => {
    show({ "GET /workouts/plan": { body: planner([version(3, { author: null }, { weeks: 1, progression: undefined })]) } })
    await screen.findByText("Spring plan")
    const c = card("Spring plan")
    const about = await within(c).findByText(/Version 3 · 1 week · Saved /)
    expect(about.textContent).not.toContain(" by ")
    expect(within(c).queryByText("Add a rep each week, then weight.")).toBeNull()
  })

  test("warns when preferences changed or the plan departs from them", async () => {
    show({ "GET /workouts/plan": { body: planner([version(1)], { preferencesChanged: true, mismatches: ["The plan has 2 training days; the preference is 3."] }) } })
    const alert = await screen.findByRole("alert")
    expect(within(alert).getByText("This plan may need an update")).toBeTruthy()
    expect(within(alert).getByText("Your preferences changed after it was written.")).toBeTruthy()
    expect(within(alert).getByText("The plan has 2 training days; the preference is 3.")).toBeTruthy()
    expect(within(alert).getByText("Ask your AI assistant to update it.")).toBeTruthy()
  })

  test("a mismatch alone is enough for the warning", async () => {
    show({ "GET /workouts/plan": { body: planner([version(1)], { mismatches: ["The plan is Steady; the preferences give Strength blocks."] }) } })
    const alert = await screen.findByRole("alert")
    expect(within(alert).queryByText("Your preferences changed after it was written.")).toBeNull()
    expect(within(alert).getByText(/preferences give Strength blocks/)).toBeTruthy()
  })
})

describe("the week bar", () => {
  test("shows the dates, the week of the plan and how many workouts are done", async () => {
    show({ "GET /workouts/progress": { body: progress({ week: 2, done: 2, planned: 3, from: "2026-01-12", to: "2026-01-18" }) } })
    expect(await screen.findByText("Week 2 of 8")).toBeTruthy()
    expect(screen.getByText(days("2026-01-12", "2026-01-18"))).toBeTruthy()
    expect(counts()).toBe("2 of 3 workouts done")
  })

  test("says workout in the singular, and when none is planned", async () => {
    show({ "GET /workouts/progress": { body: progress({ done: 1, planned: 1 }) } })
    expect((await screen.findByText(/workouts? done/)).textContent).toBe("1 of 1 workout done")
  })

  test("a week before the plan starts says when it starts and plans nothing", async () => {
    show({ "GET /workouts/progress": { body: progress({ week: null, planned: 0, startsOn: "2026-02-02" }) } })
    expect(await screen.findByText(`The plan starts ${formatDay("2026-02-02", false)}`)).toBeTruthy()
    expect(counts()).toBe("No workouts planned this week")
  })

  test("a week after the last one says so", async () => {
    show({ "GET /workouts/progress": { body: progress({ week: 11, weeks: 8, ended: true }) } })
    expect(await screen.findByText("After the plan's last week (8 weeks)")).toBeTruthy()
    expect((screen.getByRole("button", { name: /Next/ }) as HTMLButtonElement).disabled).toBe(true)
    expect((screen.getByRole("button", { name: /Previous/ }) as HTMLButtonElement).disabled).toBe(false)
  })

  test("buttons step a week from the week on screen, and they are off while it loads", async () => {
    const user = userEvent.setup()
    const weeks: Record<string, ReturnType<typeof progress>> = {
      "2026-01-12": progress({ from: "2026-01-12", to: "2026-01-18", week: 2 }),
      "2026-01-19": progress({ from: "2026-01-19", to: "2026-01-25", week: 3 }),
      "2026-01-05": progress({ week: 1 }),
    }
    const gate = later()
    const api = mockApi({
      "GET /workouts/plan": { body: planner() },
      "GET /workouts/progress": { body: progress({ from: "2026-01-12", to: "2026-01-18", week: 2 }) },
      "GET /workouts/progress?week=2026-01-19": () => gate.promise,
      "GET /workouts/progress?week=2026-01-05": { body: weeks["2026-01-05"] },
    })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await screen.findByText("Week 2 of 8")
    const next = () => screen.getByRole("button", { name: /Next/ }) as HTMLButtonElement
    const previous = () => screen.getByRole("button", { name: /Previous/ }) as HTMLButtonElement

    // Two quick clicks on Next: the first starts the load and turns the buttons off, so only one week is asked for.
    await user.dblClick(next())
    expect(api.to("GET", "/workouts/progress").map((c) => c.path)).toEqual(["/workouts/progress", "/workouts/progress?week=2026-01-19"])
    expect(next().disabled && previous().disabled).toBe(true)
    expect(screen.getByText("Loading week")).toBeTruthy()
    gate.resolve({ body: weeks["2026-01-19"] })
    expect(await screen.findByText("Week 3 of 8")).toBeTruthy()
    expect(screen.getByText(days("2026-01-19", "2026-01-25"))).toBeTruthy()

    // Back to this week, which is what the page opened on.
    await user.click(screen.getByRole("button", { name: "This week" }))
    await screen.findByText("Week 2 of 8")
    expect(screen.queryByRole("button", { name: "This week" })).toBeNull()
    // Previous steps to the Monday before the one on screen.
    await user.click(previous())
    await waitFor(() => expect(api.to("GET", "/workouts/progress").at(-1)!.path).toBe("/workouts/progress?week=2026-01-05"))
    expect(await screen.findByText("Week 1 of 8")).toBeTruthy()
    // Week 1 is the first: nothing before it.
    expect(previous().disabled).toBe(true)
    expect(next().disabled).toBe(false)
  })

  test("Next stops at the plan's last week, and Previous is off before the plan starts", async () => {
    show({ "GET /workouts/progress": { body: progress({ week: 8, weeks: 8 }) } })
    await screen.findByText("Week 8 of 8")
    expect((screen.getByRole("button", { name: /Next/ }) as HTMLButtonElement).disabled).toBe(true)
  })

  test("before the plan starts there is nothing earlier, but later weeks can be visited", async () => {
    show({ "GET /workouts/progress": { body: progress({ week: null, planned: 0 }) } })
    await screen.findByText(/The plan starts/)
    expect((screen.getByRole("button", { name: /Previous/ }) as HTMLButtonElement).disabled).toBe(true)
    expect((screen.getByRole("button", { name: /Next/ }) as HTMLButtonElement).disabled).toBe(false)
  })

  test("a week that fails to load says why, offers a retry, and This week gets out of it", async () => {
    const user = userEvent.setup()
    let fail = true
    const { api } = show({
      "GET /workouts/progress": { body: progress({ week: 2, from: "2026-01-12", to: "2026-01-18" }) },
      "GET /workouts/progress?week=2026-01-19": () => (fail ? { status: 500, body: { error: "Hevy data is unreadable" } } : { body: progress({ week: 3, from: "2026-01-19", to: "2026-01-25" }) }),
    })
    await screen.findByText("Week 2 of 8")
    await user.click(screen.getByRole("button", { name: /Next/ }))
    expect(await screen.findByText("Hevy data is unreadable")).toBeTruthy()
    expect(screen.queryByText("Week 3 of 8")).toBeNull()
    fail = false
    await user.click(screen.getByRole("button", { name: "Try again" }))
    expect(await screen.findByText("Week 3 of 8")).toBeTruthy()
    expect(api.to("GET", "/workouts/progress")).toHaveLength(3)
  })

  test("a past week shows the plan version that was in force then", async () => {
    const user = userEvent.setup()
    const old = progress({ week: 1, version: 1, savedAt: "2025-12-20T09:00:00Z", from: "2026-01-05", to: "2026-01-11" })
    show({
      "GET /workouts/plan": { body: planner([version(2), version(1)]) },
      "GET /workouts/progress": { body: progress({ week: 2, version: 2, from: "2026-01-12", to: "2026-01-18" }) },
      "GET /workouts/progress?week=2026-01-05": { body: old },
    })
    await screen.findByText("Week 2 of 8")
    expect(screen.queryByText(/the plan in force that week/)).toBeNull()
    await user.click(screen.getByRole("button", { name: /Previous/ }))
    expect(await screen.findByText(/Showing version 1, the plan in force that week \(saved .*\)\./)).toBeTruthy()
  })

  test("the note names the version even when no save time is known", async () => {
    show({
      "GET /workouts/plan": { body: planner([version(2)]) },
      "GET /workouts/progress": { body: progress({ version: 1, savedAt: null }) },
    })
    expect(await screen.findByText("Showing version 1, the plan in force that week.")).toBeTruthy()
  })
})

describe("the days", () => {
  const ALL = progress({
    done: 2,
    planned: 3,
    days: [
      {
        index: 0,
        name: "Push",
        weekday: "mon",
        date: "2026-01-05",
        status: "done",
        workout: { sourceId: 1, id: "w1", title: "Push day", day: "2026-01-05", start: "2026-01-05 09:30" },
        exercises: [
          ex(bench, "beat", [set(8, 60), set(8, 60), set(8, 62.5)]),
          ex(plank, "below", [set(null, null, 60), set(null, 10, 75)]),
        ],
        added: [{ name: "Dips", sets: [set(10)] }, { name: "Lat raise", sets: [] }],
        fitted: [],
        eased: false,
      },
      {
        index: 1,
        name: "Pull",
        weekday: "wed",
        date: "2026-01-07",
        status: "done",
        workout: { sourceId: 1, id: "w2", title: null, day: "2026-01-07", start: "2026-01-07 18:00" },
        exercises: [
          ex(row, "met", [set(8, 50), set(null, null), set(8, 50)]),
          ex(curl, "skipped", []),
        ],
        added: [],
        fitted: [],
        eased: false,
      },
      { index: 2, name: "Legs", weekday: "fri", date: "2026-01-09", status: "upcoming", workout: null, exercises: [ex(curl, null, [])], added: [], fitted: [], eased: false },
      { index: 3, name: "Rest of week", weekday: null, date: null, status: "missed", workout: null, exercises: [ex(curl, null, [])], added: [], fitted: [], eased: false },
      { index: 4, name: "Next block", weekday: "sat", date: "2026-01-10", status: "not_started", workout: null, exercises: [ex(curl, null, [])], added: [], fitted: [], eased: false },
    ],
    extras: [
      { sourceId: 1, id: "e1", title: "Run", day: "2026-01-08", start: "2026-01-08 07:00" },
      { sourceId: 2, id: "e2", title: null, day: "2026-01-06", start: "2026-01-06 12:15" },
    ],
  })

  test("each day has a status in words, with the weekday and date in its title", async () => {
    show({ "GET /workouts/progress": { body: ALL } })
    await screen.findByText("Week 1 of 8")
    const status = (title: string) => within(card(title)).getByText(/^(Done|Missed|Upcoming|Not started)$/).textContent
    expect(status(`Monday ${formatDay("2026-01-05", false)}: Push`)).toBe("Done")
    expect(status(`Wednesday ${formatDay("2026-01-07", false)}: Pull`)).toBe("Done")
    expect(status(`Friday ${formatDay("2026-01-09", false)}: Legs`)).toBe("Upcoming")
    expect(status("Rest of week")).toBe("Missed")
    expect(status(`Saturday ${formatDay("2026-01-10", false)}: Next block`)).toBe("Not started")
  })

  test("a done day names its workout, and each exercise says how it went with the sets done", async () => {
    show({ "GET /workouts/progress": { body: ALL } })
    await screen.findByText("Week 1 of 8")
    const push = card(/Push$/)
    expect(within(push).getByText(`Push day, ${formatDay("2026-01-05", false)}, 09:30`)).toBeTruthy()
    const benchRow = within(push).getByText("Bench Press (Barbell)").closest("tr")!
    expect(within(benchRow).getByText("Beat target")).toBeTruthy()
    expect(within(benchRow).getByText("3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(benchRow).getByText("Did 8 × 60 kg, 8 × 60 kg, 8 × 62.5 kg")).toBeTruthy()
    const plankRow = within(push).getByText("Plank").closest("tr")!
    expect(within(plankRow).getByText("Below target")).toBeTruthy()
    expect(within(plankRow).getByText("Did 1 min, 1 min 15 s · 10 kg")).toBeTruthy()
    expect(within(push).getByText("Also did")).toBeTruthy()
    expect(within(push).getByText("Dips: 10 reps")).toBeTruthy()
    expect(within(push).getByText("Lat raise: no working sets")).toBeTruthy()

    const pull = card(/Pull$/)
    expect(within(pull).getByText(`${formatDay("2026-01-07", false)}, 18:00`)).toBeTruthy()
    const rowRow = within(pull).getByText("Bent Over Row").closest("tr")!
    expect(within(rowRow).getByText("On target")).toBeTruthy()
    expect(within(rowRow).getByText("Did 8 × 50 kg, 0 reps, 8 × 50 kg")).toBeTruthy()
    const curlRow = within(pull).getByText("Biceps Curl").closest("tr")!
    expect(within(curlRow).getByText("Skipped")).toBeTruthy()
    expect(within(curlRow).getByText("Did no working sets")).toBeTruthy()
  })

  test("short times, one warm-up set and a set with weight but no reps read plainly", async () => {
    const day = { index: 0, name: "Core", weekday: null, date: null, status: "done" as const, workout: null, added: [], fitted: [], eased: false }
    show({ "GET /workouts/progress": { body: progress({ days: [{ ...day, exercises: [ex(hold, "met", [set(null, 20), set(null, null, 45)])] }] }) } })
    await screen.findByText("Week 1 of 8")
    expect(screen.getByText("1 warm-up set · Rest 30 s")).toBeTruthy()
    expect(screen.getByText("1 × 45 s")).toBeTruthy()
    expect(screen.getByText("Did 0 × 20 kg, 45 s")).toBeTruthy()
  })

  test("days not done show only their targets, with no result", async () => {
    show({ "GET /workouts/progress": { body: ALL } })
    await screen.findByText("Week 1 of 8")
    for (const c of [card(/Legs$/), card("Rest of week"), card(/Next block$/)]) {
      expect(within(c).queryByText(/target$/)).toBeNull()
      expect(within(c).queryByText(/^Did /)).toBeNull()
      expect(within(c).queryByText("Also did")).toBeNull()
      expect(within(c).getByText("1 × 10–12")).toBeTruthy()
    }
  })

  test("a result is words with an icon, never colour alone", async () => {
    show({ "GET /workouts/progress": { body: ALL } })
    await screen.findByText("Week 1 of 8")
    for (const word of ["Beat target", "On target", "Below target", "Skipped", "Done", "Upcoming", "Missed", "Not started"]) {
      const badge = screen.getAllByText(word)[0].closest("[data-slot=badge]")!
      expect(badge.querySelector("svg"), word).toBeTruthy()
    }
  })

  test("workouts that match no day are listed under the days", async () => {
    show({ "GET /workouts/progress": { body: ALL } })
    const extras = (await screen.findByText("Other workouts this week")).closest("[data-slot=card]") as HTMLElement
    expect(within(extras).getByText("These did not match a day of the plan.")).toBeTruthy()
    expect(extras.textContent).toContain(`Run · ${formatDay("2026-01-08", false)}, 07:00`)
    expect(extras.textContent).toContain(`Workout · ${formatDay("2026-01-06", false)}, 12:15`)
    // They come after the day cards.
    const html = document.body.innerHTML
    expect(html.indexOf("Other workouts this week")).toBeGreaterThan(html.indexOf("Rest of week"))
  })

  test("no extras, no extras card", async () => {
    show({})
    await screen.findByText("Week 1 of 8")
    expect(screen.queryByText("Other workouts this week")).toBeNull()
  })

  test("nothing in it makes the page wider than a phone", async () => {
    show({ "GET /workouts/progress": { body: ALL } })
    await screen.findByText("Week 1 of 8")
    // jsdom does no layout, so check what causes overflow: tables may wrap their text and nothing is a fixed wide box.
    for (const cell of document.querySelectorAll("td")) expect(cell.className).toContain("whitespace-normal")
    expect(document.querySelector("[class*='min-w-[']")).toBeNull()
    expect(document.querySelector("[class*=' w-[']")).toBeNull()
  })
})

describe("earlier versions", () => {
  const two = () => ({ "GET /workouts/plan": { body: planner([version(2), version(1, {}, { title: "Old plan", days: [{ name: "Old day", weekday: "tue", exercises: [bench] }] })]) } })

  test("are listed, opened and restored with one click, then the plan reloads", async () => {
    const user = userEvent.setup()
    let restored = false
    const api = mockApi({
      "GET /workouts/plan": () => ({ body: restored ? planner([version(3, { reason: "Went back to version 1", author: null }), version(2), version(1)]) : planner([version(2), version(1, {}, { title: "Old plan", days: [{ name: "Old day", weekday: "tue", exercises: [bench] }] })]) }),
      "GET /workouts/progress": { body: progress() },
      "POST /workouts/plan/restore": () => {
        restored = true
        return { body: { ok: true } }
      },
    })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await user.click(await screen.findByRole("button", { name: "Earlier versions" }))
    await user.click(screen.getByRole("button", { name: "View version 1" }))
    const dialog = await screen.findByRole("dialog")
    expect(within(dialog).getByText("Old plan")).toBeTruthy()
    expect(within(dialog).getByText("Tuesday: Old day")).toBeTruthy()
    expect(within(dialog).getByText("Bench Press (Barbell)")).toBeTruthy()
    expect(within(dialog).getByText("Reason 1")).toBeTruthy()
    expect(within(dialog).getByText("Add a rep each week, then weight.")).toBeTruthy()
    await user.click(within(dialog).getByRole("button", { name: "Go back to this version" }))
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(api.to("POST", "/workouts/plan/restore")[0].body).toEqual({ version: 1 })
    expect(await screen.findByText("Went back to version 1")).toBeTruthy()
  })

  test("a failed restore keeps the dialog open and says why", async () => {
    const user = userEvent.setup()
    show({ ...two(), "POST /workouts/plan/restore": { status: 404, body: { error: "Version not found" } } })
    await user.click(await screen.findByRole("button", { name: "Earlier versions" }))
    await user.click(screen.getByRole("button", { name: "View version 1" }))
    const dialog = await screen.findByRole("dialog")
    await user.click(within(dialog).getByRole("button", { name: "Go back to this version" }))
    expect(await within(dialog).findByText("Version not found")).toBeTruthy()
    expect(screen.getByRole("dialog")).toBeTruthy()
  })

  test("a quick second click does not restore twice", async () => {
    const user = userEvent.setup()
    const gate = later()
    const { api } = show({ ...two(), "POST /workouts/plan/restore": () => gate.promise })
    await user.click(await screen.findByRole("button", { name: "Earlier versions" }))
    await user.click(screen.getByRole("button", { name: "View version 1" }))
    const dialog = await screen.findByRole("dialog")
    await user.dblClick(within(dialog).getByRole("button", { name: "Go back to this version" }))
    expect(api.to("POST", "/workouts/plan/restore")).toHaveLength(1)
    gate.resolve({ body: { ok: true } })
  })

  test("closing the dialog leaves the plan as it was", async () => {
    const user = userEvent.setup()
    show(two())
    await user.click(await screen.findByRole("button", { name: "Earlier versions" }))
    await user.click(screen.getByRole("button", { name: "View version 1" }))
    await screen.findByRole("dialog")
    await user.keyboard("{Escape}")
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(screen.getByText("Spring plan")).toBeTruthy()
  })

  test("with one version there is no list", async () => {
    show({})
    await screen.findByText("Spring plan")
    expect(screen.queryByRole("button", { name: "Earlier versions" })).toBeNull()
  })
})

describe("keeping up", () => {
  test("the plan and the week reload on their own", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const api = mockApi({ "GET /workouts/plan": { body: planner() }, "GET /workouts/progress": { body: progress() } })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await screen.findByText("Week 1 of 8")
    await vi.advanceTimersByTimeAsync(31_000)
    await waitFor(() => expect(api.to("GET", "/workouts/plan").length).toBeGreaterThan(1))
    await waitFor(() => expect(api.to("GET", "/workouts/progress").length).toBeGreaterThan(1))
  })

  test("a new plan version starts again from this week", async () => {
    const user = userEvent.setup()
    let latest = 1
    mockApi({
      "GET /workouts/plan": () => ({ body: planner([version(latest)]) }),
      "GET /workouts/progress": () => ({ body: progress({ week: 2, from: "2026-01-12", to: "2026-01-18", version: latest }) }),
      "GET /workouts/progress?week=2026-01-19": { body: progress({ week: 3, from: "2026-01-19", to: "2026-01-25" }) },
    })
    vi.useFakeTimers({ shouldAdvanceTime: true })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await screen.findByText("Week 2 of 8")
    await user.click(screen.getByRole("button", { name: /Next/ }))
    await screen.findByText("Week 3 of 8")
    latest = 2
    await vi.advanceTimersByTimeAsync(31_000)
    expect(await screen.findByText("Week 2 of 8")).toBeTruthy()
    expect(screen.queryByRole("button", { name: "This week" })).toBeNull()
  })
})

describe("targets that follow the training", () => {
  const WORKOUT = { sourceId: 1, id: "w1", title: "Push", day: "2026-01-05", start: "2026-01-05 09:00" }
  const raised: PlanTarget = { weight_kg: 62.5, reps_min: 6, reps_max: 8, reps_goal: 6 }
  const change = (extra: Partial<TargetChange> = {}): TargetChange => ({
    id: "d1-e0-1-w1",
    exercise: "Bent Over Row",
    from: written(bench),
    to: raised,
    reason: "You did 3 sets of 8 at 60 kg on 5 Jan, so go up to 62.5 kg.",
    workout: WORKOUT,
    undone: false,
    ...extra,
  })
  /** The week with Pull (index 1) upcoming and its exercise as given. */
  const week = (row_: ReturnType<typeof ex>, extra: Partial<WeekProgress> = {}) => {
    const base = progress()
    return progress({ days: base.days.map((d) => (d.index === 1 ? { ...d, exercises: [row_] } : d)), ...extra })
  }
  const pull = () => card(/Pull$/)

  test("an upcoming exercise shows the target in force, and the reps to aim for only when above the minimum", async () => {
    show({ "GET /workouts/progress": { body: week(ex(bench, null, [], { target: { ...raised, reps_goal: 7 } })) } })
    await screen.findByText("Week 1 of 8")
    expect(within(pull()).getByText("3 × 6–8 · 62.5 kg · RPE 8")).toBeTruthy()
    expect(within(pull()).getByText("Aim for 7 reps")).toBeTruthy()
    // At the minimum there is nothing to aim for beyond the range; a done day shows what was in force, with no aim.
    expect(within(card(/Push$/)).queryByText(/Aim for/)).toBeNull()
  })

  test("no aim for a target in force without reps, or on a done day", async () => {
    const done = progress({ days: [{ ...progress().days[1], status: "done", exercises: [ex(bench, "met", [set(8, 60)], { target: { ...raised, reps_goal: 7 } })] }] })
    show({ "GET /workouts/progress": { body: done } })
    await screen.findByText("Week 1 of 8")
    expect(screen.queryByText(/Aim for/)).toBeNull()
    expect(screen.getByText("3 × 6–8 · 62.5 kg · RPE 8")).toBeTruthy()
  })

  test("a change shows what it was, why, and an Undo that names the exercise", async () => {
    const user = userEvent.setup()
    const undone = week(ex(bench, null, [], { target: written(bench), undone: change({ undone: true }) }))
    let state = week(ex(bench, null, [], { target: raised, change: change() }))
    const { api } = show({
      "GET /workouts/progress": () => ({ body: state }),
      "POST /workouts/changes/undo": () => {
        state = undone
        return { body: { ok: true } }
      },
    })
    await screen.findByText("Week 1 of 8")
    expect(within(pull()).getByText("Was 3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(pull()).getByText("You did 3 sets of 8 at 60 kg on 5 Jan, so go up to 62.5 kg.")).toBeTruthy()
    await user.click(screen.getByRole("button", { name: "Undo change to Bench Press (Barbell)" }))
    expect(api.to("POST", "/workouts/changes/undo")[0].body).toEqual({ version: 1, change_id: "d1-e0-1-w1" })
    // The week reloads: the target is back, and the change can be redone.
    expect(await within(pull()).findByText("You undid this change: You did 3 sets of 8 at 60 kg on 5 Jan, so go up to 62.5 kg.")).toBeTruthy()
    expect(within(pull()).queryByText(/^Was /)).toBeNull()
    expect(within(pull()).queryByRole("button", { name: /^Undo/ })).toBeNull()
    expect(screen.getByRole("button", { name: "Redo change to Bench Press (Barbell)" })).toBeTruthy()
  })

  test("Redo sends a redo and the change is back", async () => {
    const user = userEvent.setup()
    let state = week(ex(bench, null, [], { target: written(bench), undone: change({ undone: true }) }))
    const { api } = show({
      "GET /workouts/progress": () => ({ body: state }),
      "POST /workouts/changes/redo": () => {
        state = week(ex(bench, null, [], { target: raised, change: change() }))
        return { body: { ok: true } }
      },
    })
    await user.click(await screen.findByRole("button", { name: "Redo change to Bench Press (Barbell)" }))
    expect(api.to("POST", "/workouts/changes/redo")[0].body).toEqual({ version: 1, change_id: "d1-e0-1-w1" })
    expect(await screen.findByRole("button", { name: "Undo change to Bench Press (Barbell)" })).toBeTruthy()
  })

  test("a change that only moved the reps to aim for does not say what it was", async () => {
    const goal = change({ from: written(bench), to: { ...written(bench), reps_goal: 7 }, reason: "You did 3 sets of 6, so aim for 7 reps next time." })
    show({ "GET /workouts/progress": { body: week(ex(bench, null, [], { target: { ...written(bench), reps_goal: 7 }, change: goal })) } })
    await screen.findByText("Week 1 of 8")
    expect(within(pull()).getByText("You did 3 sets of 6, so aim for 7 reps next time.")).toBeTruthy()
    expect(within(pull()).queryByText(/^Was /)).toBeNull()
    expect(within(pull()).getByText("Aim for 7 reps")).toBeTruthy()
  })

  test("a note that is not a change is shown", async () => {
    show({ "GET /workouts/progress": { body: week(ex(curl, null, [], { note: "Your weekly check-in can make this harder." })) } })
    expect(await screen.findByText("Your weekly check-in can make this harder.")).toBeTruthy()
  })

  test("while a request is in flight no button sends another, a double click sends one, and a failure says why", async () => {
    const user = userEvent.setup()
    const gate = later()
    let fail = false
    const both = progress({
      days: progress().days.map((d) => (d.index === 1 ? { ...d, exercises: [ex(bench, null, [], { target: raised, change: change() }), ex(curl, null, [], { undone: change({ id: "d1-e1-1-w1", exercise: "Biceps Curl", undone: true }) })] } : d)),
    })
    const { api } = show({
      "GET /workouts/progress": { body: both },
      "POST /workouts/changes/undo": () => (fail ? { status: 404, body: { error: "Change not found" } } : gate.promise),
      "POST /workouts/changes/redo": { body: { ok: true } },
    })
    await screen.findByText("Week 1 of 8")
    await user.dblClick(screen.getByRole("button", { name: "Undo change to Bench Press (Barbell)" }))
    expect(api.to("POST", "/workouts/changes/undo")).toHaveLength(1)
    expect((screen.getByRole("button", { name: "Redo change to Biceps Curl" }) as HTMLButtonElement).disabled).toBe(true)
    await user.click(screen.getByRole("button", { name: "Redo change to Biceps Curl" }))
    expect(api.to("POST", "/workouts/changes/redo")).toHaveLength(0)
    fail = true
    gate.resolve({ body: { ok: true } })
    await waitFor(() => expect((screen.getByRole("button", { name: "Redo change to Biceps Curl" }) as HTMLButtonElement).disabled).toBe(false))
    // The next try fails: the reason is on the page, and the buttons work again.
    await user.click(screen.getByRole("button", { name: "Undo change to Bench Press (Barbell)" }))
    expect(await screen.findByText("Change not found")).toBeTruthy()
    expect((screen.getByRole("button", { name: "Undo change to Bench Press (Barbell)" }) as HTMLButtonElement).disabled).toBe(false)
  })

  const fitted = (extra: Partial<FittedExercise> = {}): FittedExercise => ({
    id: "fit-2026-01-05-Row",
    exercise: row,
    setsAsked: row.sets,
    target: written(row),
    fromDay: { index: 0, name: "Push", weekday: "wed", date: "2026-01-07" },
    reason: "You missed Pull on Wednesday. It fits in here.",
    ...extra,
  })
  const withFitted = (...list: FittedExercise[]) => progress({ days: progress().days.map((d) => (d.index === 2 ? { ...d, fitted: list } : d)) })

  test("missed work that fits is in the day's table, marked as moved, with why and a Remove that names it", async () => {
    const user = userEvent.setup()
    const { api } = show({ "GET /workouts/progress": { body: withFitted(fitted(), fitted({ id: "fit-2", exercise: curl, target: written(curl), fromDay: { index: 1, name: "Anytime", weekday: null, date: null } })) } })
    await screen.findByText("Week 1 of 8")
    const day = card(/Anytime$/)
    const moved = within(day).getByText("Bent Over Row").closest("tr")!
    expect(within(moved).getByText("Moved from Wednesday")).toBeTruthy()
    expect(within(moved).getByText("You missed Pull on Wednesday. It fits in here.")).toBeTruthy()
    expect(within(moved).getByText("3 × 8")).toBeTruthy()
    expect(within(day).getByText("Moved from Anytime")).toBeTruthy()
    await user.click(within(moved).getByRole("button", { name: "Remove Bent Over Row from this day" }))
    expect(api.to("POST", "/workouts/changes/undo")[0].body).toEqual({ version: 1, change_id: "fit-2026-01-05-Row" })
  })

  test("what was left out is listed under the days with why; a removed one can be put back", async () => {
    const user = userEvent.setup()
    const dropped = (extra: Partial<DroppedExercise>): DroppedExercise => ({ id: "x", exercise: curl, fromDay: { index: 1, name: "Pull", weekday: "wed", date: "2026-01-07" }, reason: "r", removed: false, ...extra })
    const { api } = show({
      "GET /workouts/progress": {
        body: progress({ dropped: [dropped({ id: "a", reason: "There is no workout day left this week." }), dropped({ id: "b", exercise: row, reason: "You removed it.", removed: true })] }),
      },
    })
    const left = (await screen.findByText("Left out this week")).closest("[data-slot=card]") as HTMLElement
    expect(within(left).getByText(/do not carry over to next week/)).toBeTruthy()
    expect(within(left).getByText("There is no workout day left this week.")).toBeTruthy()
    expect(within(left).getByText("Biceps Curl")).toBeTruthy()
    expect(within(left).queryByRole("button", { name: "Put back Biceps Curl" })).toBeNull()
    await user.click(within(left).getByRole("button", { name: "Put back Bent Over Row" }))
    expect(api.to("POST", "/workouts/changes/redo")[0].body).toEqual({ version: 1, change_id: "b" })
    expect(document.body.innerHTML.indexOf("Left out this week")).toBeGreaterThan(document.body.innerHTML.indexOf("Anytime"))
  })

  test("no card for what was left out when nothing was", async () => {
    show({})
    await screen.findByText("Week 1 of 8")
    expect(screen.queryByText("Left out this week")).toBeNull()
  })

  test("the day of the next workout says so, in words with an icon", async () => {
    show({ "GET /workouts/progress": { body: progress({ next: { week: "2026-01-05", index: 1, name: "Pull", date: "2026-01-07" } }) } })
    await screen.findByText("Week 1 of 8")
    const badge = within(pull()).getByText("Next workout").closest("[data-slot=badge]")!
    expect(badge.querySelector("svg")).toBeTruthy()
    expect(screen.getAllByText("Next workout")).toHaveLength(1)
    expect(screen.queryByRole("button", { name: "Go to that week" })).toBeNull()
  })

  test("a next workout in another week is one line with its date and a button to that week", async () => {
    const user = userEvent.setup()
    const { api } = show({
      "GET /workouts/progress": { body: progress({ next: { week: "2026-01-12", index: 0, name: "Push", date: "2026-01-12" } }) },
      "GET /workouts/progress?week=2026-01-12": { body: progress({ from: "2026-01-12", to: "2026-01-18", week: 2, next: { week: "2026-01-12", index: 0, name: "Push", date: "2026-01-12" } }) },
    })
    expect(await screen.findByText(`Next workout: Push, ${formatDay("2026-01-12", false)}`)).toBeTruthy()
    expect(screen.queryByText("Next workout")).toBeNull()
    await user.click(screen.getByRole("button", { name: "Go to that week" }))
    expect(await screen.findByText("Week 2 of 8")).toBeTruthy()
    expect(api.to("GET", "/workouts/progress").at(-1)!.path).toBe("/workouts/progress?week=2026-01-12")
    // There, it is the badge on its day and the line is gone.
    expect(within(card(/Push$/)).getByText("Next workout")).toBeTruthy()
    expect(screen.queryByRole("button", { name: "Go to that week" })).toBeNull()
  })

  test("a next workout with no weekday names the week; from another week the button goes back to this week", async () => {
    const user = userEvent.setup()
    const here = progress({ next: { week: "2026-01-05", index: 2, name: "Anytime", date: null } })
    const there = progress({ from: "2026-01-12", to: "2026-01-18", week: 2, next: here.next })
    const { api } = show({ "GET /workouts/progress": { body: here }, "GET /workouts/progress?week=2026-01-12": { body: there } })
    await screen.findByText("Week 1 of 8")
    await user.click(screen.getByRole("button", { name: /Next/ }))
    expect(await screen.findByText(`Next workout: Anytime, any day in the week of ${formatDay("2026-01-05", false)}`)).toBeTruthy()
    await user.click(screen.getByRole("button", { name: "Go to that week" }))
    expect(await screen.findByText("Week 1 of 8")).toBeTruthy()
    expect(api.to("GET", "/workouts/progress").at(-1)!.path).toBe("/workouts/progress")
    expect(within(card(/Anytime$/)).getByText("Next workout")).toBeTruthy()
  })

  test("a Sunday is in the week that began six days before, so the button there goes back to this week", async () => {
    const user = userEvent.setup()
    const next = { week: "2026-01-12", index: 0, name: "Push", date: "2026-01-12" }
    const { api } = show({
      "GET /workouts/progress": { body: progress({ today: "2026-01-11", next }) },
      "GET /workouts/progress?week=2026-01-12": { body: progress({ today: "2026-01-11", from: "2026-01-12", to: "2026-01-18", week: 2, next: { ...next, week: "2026-01-05" } }) },
    })
    await user.click(await screen.findByRole("button", { name: "Go to that week" }))
    expect(await screen.findByText("Week 2 of 8")).toBeTruthy()
    await user.click(screen.getByRole("button", { name: "Go to that week" }))
    expect(await screen.findByText("Week 1 of 8")).toBeTruthy()
    expect(api.to("GET", "/workouts/progress").map((c) => c.path)).toEqual(["/workouts/progress", "/workouts/progress?week=2026-01-12", "/workouts/progress"])
  })

  test("with all of it on the page nothing is a fixed width, and every button is named for what it does", async () => {
    const all = progress({
      next: { week: "2026-01-12", index: 0, name: "Push", date: "2026-01-12" },
      days: progress().days.map((d) => (d.index === 1 ? { ...d, exercises: [ex(bench, null, [], { target: raised, change: change() })] } : d.index === 2 ? { ...d, fitted: [fitted()] } : d)),
      dropped: [{ id: "x", exercise: curl, fromDay: { index: 0, name: "Push", weekday: null, date: null }, reason: "You removed it.", removed: true }],
    })
    show({ "GET /workouts/progress": { body: all } })
    await screen.findByText("Week 1 of 8")
    for (const cell of document.querySelectorAll("td")) expect(cell.className).toContain("whitespace-normal")
    expect(document.querySelector("[class*='min-w-[']")).toBeNull()
    expect(document.querySelector("[class*=' w-[']")).toBeNull()
    const names = screen.getAllByRole("button").map((b) => b.getAttribute("aria-label") ?? b.textContent)
    expect(names).toEqual(expect.arrayContaining(["Undo change to Bench Press (Barbell)", "Remove Bent Over Row from this day", "Put back Biceps Curl", "Go to that week"]))
    for (const name of ["Undo", "Remove", "Put back", "Redo"]) expect(names).not.toContain(name)
  })
})

describe("suggested changes to the preferences", () => {
  test("a line with the number and a button to Preferences, when there are any", async () => {
    const { openPreferences } = show({ "GET /workouts/plan": { body: planner([version(1)], { suggestionCount: 3 }) } })
    expect(await screen.findByText("3 suggested changes to your preferences")).toBeTruthy()
    await userEvent.click(screen.getByRole("button", { name: "Review suggestions" }))
    expect(openPreferences).toHaveBeenCalledOnce()
  })

  test("one is said in the singular, and it shows without a plan too", async () => {
    show({ "GET /workouts/plan": { body: planner([], { suggestionCount: 1 }) } })
    expect(await screen.findByText("1 suggested change to your preferences")).toBeTruthy()
    expect(screen.getByText("No plan yet")).toBeTruthy()
  })

  test("nothing is said when there are none", async () => {
    show({})
    await screen.findByText("Spring plan")
    expect(screen.queryByText(/suggested change/)).toBeNull()
    expect(screen.queryByRole("button", { name: "Review suggestions" })).toBeNull()
  })
})

describe("easier weeks", () => {
  const easier = (setsFor: (e: typeof bench) => number = () => 2) => {
    const p = progress({ easier: true })
    p.days[1].exercises = [ex(bench, null, [], { setsAsked: setsFor(bench) })]
    return p
  }
  const pull = () => card(/Pull$/)

  test("the week says so in one line, and the table asks the lower sets with the same weight, reps and RPE", async () => {
    show({ "GET /workouts/progress": { body: easier() } })
    await screen.findByText("Week 1 of 8")
    expect(screen.getAllByText("Easier week: fewer sets, same weights.")).toHaveLength(1)
    expect(within(pull()).getByText("2 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(pull()).queryByText(/3 × 6–8/)).toBeNull()
    // The days that were not changed keep the plan's sets.
    expect(within(card(/Monday .*Push$/)).getByText("3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
  })

  test("an ordinary week has no such line and shows the plan's sets", async () => {
    show({})
    await screen.findByText("Week 1 of 8")
    expect(screen.queryByText(/Easier week/)).toBeNull()
    expect(within(card(/Monday .*Push$/)).getByText("3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
  })

  test("missed work moved into an easier week has the lower sets too", async () => {
    const p = easier()
    p.days[2].fitted = [{ id: "fit-1", exercise: row, setsAsked: 2, target: written(row), fromDay: { index: 1, name: "Pull", weekday: "wed", date: "2026-01-07" }, reason: "You missed Pull on Wednesday. It fits in here." }]
    show({ "GET /workouts/progress": { body: p } })
    await screen.findByText("Week 1 of 8")
    const moved = within(card(/Anytime$/)).getByText("Bent Over Row").closest("tr")!
    expect(within(moved).getByText("2 × 8")).toBeTruthy()
  })

  test("a change says what it was at the lower sets, so only the numbers that moved are named", async () => {
    const p = easier()
    const raised: PlanTarget = { weight_kg: 62.5, reps_min: 6, reps_max: 8, reps_goal: 6 }
    p.days[1].exercises = [ex(bench, null, [], { setsAsked: 2, target: raised, change: { id: "c1", exercise: "Bench Press (Barbell)", from: written(bench), to: raised, reason: "You did 3 sets of 8 at 60 kg on 5 Jan, so go up to 62.5 kg.", workout: { sourceId: 1, id: "w1", title: "Push", day: "2026-01-05", start: "2026-01-05 09:00" }, undone: false } })]
    show({ "GET /workouts/progress": { body: p } })
    await screen.findByText("Week 1 of 8")
    expect(within(pull()).getByText("Was 2 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(pull()).getByText("2 × 6–8 · 62.5 kg · RPE 8")).toBeTruthy()
    // A change that moved nothing but the sets would say nothing about "was".
    const same = easier()
    same.days[1].exercises = [ex(bench, null, [], { setsAsked: 2, change: { id: "c2", exercise: "Bench Press (Barbell)", from: written(bench), to: { ...written(bench), reps_goal: 7 }, reason: "Aim higher.", workout: { sourceId: 1, id: "w1", title: "Push", day: "2026-01-05", start: "2026-01-05 09:00" }, undone: false } })]
    cleanup()
    show({ "GET /workouts/progress": { body: same } })
    await screen.findByText("Aim higher.")
    expect(within(pull()).queryByText(/^Was /)).toBeNull()
  })

  test("a lighter day after pain says what it was at the lower sets", async () => {
    const p = easier()
    const adjust: PainAdjustment = { kind: "lighter", open: true, choiceId: 9, reason: "Lighter because of your shoulder pain", prescription: { sets: 2, weight_kg: 47.5, reps_min: 6, reps_max: 8 }, replacement: null }
    p.days[1].exercises = [ex(bench, null, [], { setsAsked: 2, pain: adjust })]
    show({ "GET /workouts/progress": { body: p } })
    await screen.findByText("Week 1 of 8")
    expect(within(pull()).getByText("Was 2 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(pull()).getAllByText(/2 × 6–8 · 47.5 kg/).length).toBeGreaterThan(0)
  })

  test("the plan card, the version dialog and the draft list the easier weeks, in words", async () => {
    const user = userEvent.setup()
    show({ "GET /workouts/plan": { body: planner([version(2, {}, { easier_weeks: [4, 8] }), version(1, {}, { easier_weeks: [6] })]) } })
    await screen.findByText("Spring plan")
    expect(within(card("Spring plan")).getByText("Easier weeks: 4 and 8")).toBeTruthy()
    await user.click(screen.getByRole("button", { name: "Earlier versions" }))
    await user.click(screen.getByRole("button", { name: "View version 1" }))
    expect(within(await screen.findByRole("dialog")).getByText("Easier weeks: 6")).toBeTruthy()
  })

  test("a plan with none says nothing about them", async () => {
    show({ "GET /workouts/plan": { body: planner([version(2), version(1, {}, { easier_weeks: [] })]) } })
    await screen.findByText("Spring plan")
    expect(screen.queryByText(/Easier weeks:/)).toBeNull()
  })
})

describe("a version that starts later", () => {
  const plus = (days: number) => {
    const d = new Date()
    d.setDate(d.getDate() + days)
    return d.toLocaleDateString("en-CA")
  }

  test("the plan card says when it starts and that this week keeps the version before it", async () => {
    show({ "GET /workouts/plan": { body: planner([version(2, { fromWeek: plus(5) }), version(1)]) } })
    await screen.findByText("Spring plan")
    expect(within(card("Spring plan")).getByText(`These changes start Monday, ${formatDay(plus(5), false)}. This week keeps the version before it.`)).toBeTruthy()
  })

  test("nothing is said when it has no start week, or the date is today or has gone by", async () => {
    for (const fromWeek of [null, plus(0), plus(-7)]) {
      cleanup()
      show({ "GET /workouts/plan": { body: planner([version(2, { fromWeek }), version(1)]) } })
      await screen.findByText("Spring plan")
      expect(screen.queryByText(/This week keeps the version before it/)).toBeNull()
    }
  })
})

describe("recovery", () => {
  const QUESTION = { version: 1, index: 1, name: "Pull" }
  const lowRecovery = { day: "2026-01-07", score: 41, level: "low", parts: [], question: QUESTION, answer: null, hasPlan: true }
  const pull = () => card(/Pull$/)

  test("is one card directly above the week, after Send to Hevy; with no plan it is not there", async () => {
    show({ "GET /workouts/recovery": { body: lowRecovery } })
    await screen.findByText("Week 1 of 8")
    const titles = [...document.querySelectorAll("[data-slot=card-title]")].map((t) => t.textContent)
    expect(titles.filter((t) => t === "Recovery")).toHaveLength(1)
    expect(titles.indexOf("Recovery")).toBe(titles.indexOf("Send to Hevy") + 1)
    // The week navigation card has no title; it is the next card.
    const recoveryCard = card("Recovery")
    expect(recoveryCard.nextElementSibling!.textContent).toContain("Previous")
    cleanup()
    const none = mockApi({ "GET /workouts/plan": { body: planner([]) } })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await screen.findByText("No plan yet")
    expect(none.to("GET", "/workouts/recovery")).toHaveLength(0)
    expect(screen.queryByText("Recovery")).toBeNull()
  })

  test("an answer reloads the week, the routine card and the pain section", async () => {
    const user = userEvent.setup()
    let answered = false
    const { api } = show({
      "GET /workouts/recovery": () => ({ body: answered ? { ...lowRecovery, question: null, answer: { choice: "easier", name: "Pull", canUndo: true } } : lowRecovery }),
      "POST /workouts/recovery/answer": () => {
        answered = true
        return { body: { ok: true } }
      },
    })
    await screen.findByText("Week 1 of 8")
    const before = { week: api.to("GET", "/workouts/progress").length, routine: api.to("GET", "/workouts/hevy-routine").length, pain: api.to("GET", "/workouts/pain").length }
    await user.click(await screen.findByRole("button", { name: "Make today easier" }))
    expect(await screen.findByText("Today's workout is easier.")).toBeTruthy()
    await waitFor(() => expect(api.to("GET", "/workouts/progress").length).toBeGreaterThan(before.week))
    await waitFor(() => expect(api.to("GET", "/workouts/hevy-routine").length).toBeGreaterThan(before.routine))
    await waitFor(() => expect(api.to("GET", "/workouts/pain").length).toBeGreaterThan(before.pain))
  })

  test("an exercise made easier says so, with what it was; the change of target is not shown that day", async () => {
    const p = progress()
    const eased = { sets: 3, target: written(bench) }
    const target: PlanTarget = { weight_kg: 55, reps_min: 6, reps_max: 8, reps_goal: 6 }
    const change: TargetChange = { id: "c1", exercise: "Bench Press (Barbell)", from: { ...written(bench), weight_kg: 57.5 }, to: written(bench), reason: "You did 3 sets of 8 at 57.5 kg, so go up to 60 kg.", workout: { sourceId: 1, id: "w1", title: "Push", day: "2026-01-05", start: "2026-01-05 09:00" }, undone: false }
    p.days[1].exercises = [ex(bench, null, [], { setsAsked: 2, target, eased, change }), ex(curl)]
    p.days[1].eased = true
    show({ "GET /workouts/progress": { body: p } })
    await screen.findByText("Week 1 of 8")
    const benchRow = within(pull()).getByText("Bench Press (Barbell)").closest("tr")!
    expect(within(benchRow).getByText("Easier today")).toBeTruthy()
    expect(within(benchRow).getByText("Was 3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(benchRow).getByText("2 × 6–8 · 55 kg · RPE 8")).toBeTruthy()
    expect(within(benchRow).queryByRole("button", { name: /Undo change/ })).toBeNull()
    expect(within(benchRow).queryByText("You did 3 sets of 8 at 57.5 kg, so go up to 60 kg.")).toBeNull()
    // An exercise of the day that did not change says nothing.
    expect(within(within(pull()).getByText("Biceps Curl").closest("tr")!).queryByText(/Easier today|Made easier/)).toBeNull()
    // The same change on another day keeps its Was and Undo.
    const other = progress()
    other.days[1].exercises = [ex(bench, null, [], { setsAsked: 3, target: written(bench), change })]
    cleanup()
    show({ "GET /workouts/progress": { body: other } })
    await screen.findByText("Week 1 of 8")
    expect(within(pull()).getByRole("button", { name: "Undo change to Bench Press (Barbell)" })).toBeTruthy()
  })

  test("a day that was done made easier says made easier, with the numbers it was judged against", async () => {
    const p = progress()
    const target: PlanTarget = { weight_kg: 55, reps_min: 6, reps_max: 8, reps_goal: 6 }
    p.days[1] = { ...p.days[1], status: "done", eased: true, exercises: [ex(bench, "met", [set(8, 55), set(8, 55)], { setsAsked: 2, target, eased: { sets: 3, target: written(bench) } })] }
    show({ "GET /workouts/progress": { body: p } })
    await screen.findByText("Week 1 of 8")
    const benchRow = within(pull()).getByText("Bench Press (Barbell)").closest("tr")!
    expect(within(benchRow).getByText("Made easier")).toBeTruthy()
    expect(within(benchRow).queryByText("Easier today")).toBeNull()
    expect(within(benchRow).getByText("Was 3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(within(benchRow).getByText("On target")).toBeTruthy()
  })
})
