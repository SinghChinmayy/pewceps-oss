import { act, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { useState } from "react"
import { describe, expect, test, vi } from "vitest"
import type { Recovery, RecoveryPart } from "@/lib/api"
import { RecoveryCard } from "@/pages/Recovery"
import { later, mockApi, renderAt, type Reply } from "./helpers"

const parts = (): RecoveryPart[] => [
  { id: "sleep", label: "Sleep", effect: "lower", text: "You slept 5 h 10 min, 1 h 50 min less than usual.", value: 33 },
  { id: "heart", label: "Overnight heart rate", effect: "usual", text: "Your overnight heart rate was 55, about the same as usual.", value: 70 },
  { id: "lifting", label: "Recent lifting", effect: "higher", text: "Your last 2 workouts were 4% above your usual.", value: 86 },
]
const recovery = (extra: Partial<Recovery> = {}): Recovery => ({ day: "2026-01-14", score: 72, level: "normal", parts: parts(), question: null, answer: null, hasPlan: true, ...extra })
const QUESTION = { version: 3, index: 1, name: "Pull", easierWeek: false }
const low = (extra: Partial<Recovery> = {}) => recovery({ score: 41, level: "low", question: QUESTION, ...extra })
/** The card as the Planner holds it: "Week changed" is the Planner's tick going up. */
function Page({ onAnswered }: { onAnswered: () => void }) {
  const [tick, setTick] = useState(0)
  return (
    <>
      <button onClick={() => setTick((t) => t + 1)}>Week changed</button>
      <RecoveryCard tick={tick} onAnswered={onAnswered} />
    </>
  )
}
const show = (initial: Recovery, routes: Parameters<typeof mockApi>[0] = {}, onAnswered = vi.fn()) => {
  const api = mockApi({ "GET /workouts/recovery": { body: initial }, ...routes })
  renderAt(<Page onAnswered={onAnswered} />)
  return { api, onAnswered }
}
const card = () => screen.findByRole("region", { name: "Recovery" })

describe("the score", () => {
  test("shows a skeleton first, then the score in numbers and words, and what moved it", async () => {
    show(recovery())
    expect(screen.queryByRole("region", { name: "Recovery" })).toBeNull()
    const c = within(await card())
    expect(c.getByText("Recovery")).toBeTruthy()
    expect(c.getByText("72 of 100")).toBeTruthy()
    expect(c.getByText("Normal for you")).toBeTruthy()
    const items = within(c.getByRole("list", { name: "What moved it" })).getAllByRole("listitem")
    expect(items.map((li) => li.textContent)).toEqual([
      "SleepLowers itYou slept 5 h 10 min, 1 h 50 min less than usual.",
      "Overnight heart rateAs usualYour overnight heart rate was 55, about the same as usual.",
      "Recent liftingRaises itYour last 2 workouts were 4% above your usual.",
    ])
    expect(c.getByText("An estimate from your own numbers, not medical advice.")).toBeTruthy()
    expect(c.queryByRole("group")).toBeNull()
  })

  test("low and high are words too", async () => {
    show(recovery({ score: 41, level: "low" }))
    expect(await screen.findByText("Low for you")).toBeTruthy()
    expect(screen.getByText("41 of 100")).toBeTruthy()
    show(recovery({ score: 90, level: "high" }))
    await waitFor(() => expect(screen.getAllByText("High for you")).toHaveLength(1))
  })

  test("every effect is an icon with words, never colour alone, and a part with no data says so", async () => {
    const missing: RecoveryPart = { id: "heart", label: "Overnight heart rate", effect: null, text: "No heart-rate data for last night.", value: null }
    show(recovery({ parts: [...parts().filter((p) => p.id !== "heart"), missing] }))
    const c = within(await card())
    for (const word of ["Lowers it", "Raises it", "No data"]) expect(c.getByText(word).closest("[data-slot=badge]")!.querySelector("svg"), word).toBeTruthy()
    expect(c.getByText("No heart-rate data for last night.")).toBeTruthy()
  })

  test("with no score it says so, and still lists the parts", async () => {
    show(recovery({ score: null, level: null, parts: [{ id: "sleep", label: "Sleep", effect: null, text: "No sleep for last night yet. The last night here is 13 Jan.", value: null }] }))
    const c = within(await card())
    expect(c.getByText("Not enough data for a score today.")).toBeTruthy()
    expect(c.queryByText(/of 100/)).toBeNull()
    expect(c.getByText("No sleep for last night yet. The last night here is 13 Jan.")).toBeTruthy()
    expect(c.getByText("No data")).toBeTruthy()
  })

  test("text that is long wraps, and nothing is a fixed wide box", async () => {
    show(recovery())
    const c = await card()
    for (const p of c.querySelectorAll("li p")) expect(p.className).toContain("break-words")
    expect(c.querySelector("[class*='min-w-[']")).toBeNull()
    expect(c.querySelector("[class*=' w-[']")).toBeNull()
    for (const row of c.querySelectorAll("li > div, [data-slot=card-content] > div")) expect(row.className).toMatch(/flex-wrap|flex-col/)
  })
})

describe("the question", () => {
  test("is a labelled group with two plain choices, and nothing is sent until one is pressed", async () => {
    const { api } = show(low())
    const group = within(await screen.findByRole("group", { name: /^Your recovery looks low today/ }))
    expect(group.getByText("Your recovery looks low today. Make Pull easier? That means about a third fewer sets and slightly lighter weights, today only.")).toBeTruthy()
    expect(group.getAllByRole("button").map((b) => b.textContent)).toEqual(["Make today easier", "Keep it as planned"])
    expect(api.to("POST", "/workouts/recovery/answer")).toHaveLength(0)
    expect(screen.getByRole("group").parentElement!.getAttribute("aria-live")).toBe("polite")
  })

  test("does not promise fewer sets in an easier week, where they are fewer already", async () => {
    show(low({ question: { ...QUESTION, easierWeek: true } }))
    expect(await screen.findByText("Your recovery looks low today. Make Pull easier? That means slightly lighter weights, today only.")).toBeTruthy()
  })

  test("a yes sends the day, the version and the plan day, then tells the page", async () => {
    const user = userEvent.setup()
    let current = low()
    const { api, onAnswered } = show(low(), {
      "GET /workouts/recovery": () => ({ body: current }),
      "POST /workouts/recovery/answer": () => {
        current = recovery({ score: 41, level: "low", answer: { choice: "easier", name: "Pull", canUndo: true } })
        return { body: { ok: true } }
      },
    })
    await user.click(await screen.findByRole("button", { name: "Make today easier" }))
    expect(api.to("POST", "/workouts/recovery/answer").map((c) => c.body)).toEqual([{ day: "2026-01-14", version: 3, index: 1, choice: "easier" }])
    expect(await screen.findByText("Today's workout is easier.")).toBeTruthy()
    expect(screen.queryByRole("group")).toBeNull()
    expect(onAnswered).toHaveBeenCalledOnce()
  })

  test("keeping it as planned says so", async () => {
    const user = userEvent.setup()
    let current = low()
    const { api } = show(low(), {
      "GET /workouts/recovery": () => ({ body: current }),
      "POST /workouts/recovery/answer": () => {
        current = recovery({ answer: { choice: "keep", name: "Pull", canUndo: true } })
        return { body: { ok: true } }
      },
    })
    await user.click(await screen.findByRole("button", { name: "Keep it as planned" }))
    expect(api.to("POST", "/workouts/recovery/answer")[0].body.choice).toBe("keep")
    expect(await screen.findByText("You kept today as planned.")).toBeTruthy()
  })

  test("while an answer is on its way neither button can be pressed again", async () => {
    const user = userEvent.setup()
    const go = later<Reply>()
    const { api } = show(low(), { "POST /workouts/recovery/answer": () => go.promise })
    await user.click(await screen.findByRole("button", { name: "Make today easier" }))
    await waitFor(() => expect((screen.getByRole("button", { name: "Keep it as planned" }) as HTMLButtonElement).disabled).toBe(true))
    expect((screen.getByRole("button", { name: "Make today easier" }) as HTMLButtonElement).disabled).toBe(true)
    await user.click(screen.getByRole("button", { name: "Make today easier" }))
    go.resolve({ body: { ok: true } })
    await waitFor(() => expect((screen.getByRole("button", { name: "Keep it as planned" }) as HTMLButtonElement).disabled).toBe(false))
    expect(api.to("POST", "/workouts/recovery/answer")).toHaveLength(1)
  })

  test("a refusal is shown in words, the card reloads, and the page is not told", async () => {
    const user = userEvent.setup()
    let current = low()
    const { api, onAnswered } = show(low(), {
      "GET /workouts/recovery": () => ({ body: current }),
      "POST /workouts/recovery/answer": () => {
        current = recovery()
        return { status: 409, body: { error: "This question is no longer current." } }
      },
    })
    await user.click(await screen.findByRole("button", { name: "Keep it as planned" }))
    expect(await screen.findByText("This question is no longer current.")).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole("group")).toBeNull())
    expect(api.to("GET", "/workouts/recovery")).toHaveLength(2)
    expect(onAnswered).not.toHaveBeenCalled()
  })

  test("can be answered with the keyboard", async () => {
    const user = userEvent.setup()
    const { api } = show(low())
    await screen.findByRole("group")
    await user.tab()
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Week changed" }))
    await user.tab()
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Make today easier" }))
    await user.tab()
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Keep it as planned" }))
    await user.keyboard("{Enter}")
    await waitFor(() => expect(api.to("POST", "/workouts/recovery/answer")).toHaveLength(1))
  })
})

describe("the answer", () => {
  test("is shown with Undo while it can be undone, and Undo sends the day", async () => {
    const user = userEvent.setup()
    let current = recovery({ score: 41, level: "low", answer: { choice: "easier", name: "Pull", canUndo: true } })
    const { api, onAnswered } = show(current, {
      "GET /workouts/recovery": () => ({ body: current }),
      "POST /workouts/recovery/undo": () => {
        current = low()
        return { body: { ok: true } }
      },
    })
    expect(await screen.findByText("Today's workout is easier.")).toBeTruthy()
    await user.click(screen.getByRole("button", { name: "Undo today's answer" }))
    expect(api.to("POST", "/workouts/recovery/undo").map((c) => c.body)).toEqual([{ day: "2026-01-14" }])
    expect(await screen.findByRole("group")).toBeTruthy()
    expect(onAnswered).toHaveBeenCalledOnce()
  })

  test("has no Undo once the workout was done", async () => {
    show(recovery({ answer: { choice: "easier", name: "Pull", canUndo: false } }))
    expect(await screen.findByText("Today's workout is easier.")).toBeTruthy()
    expect(screen.queryByRole("button", { name: /Undo/ })).toBeNull()
  })

  test("a refused undo says why", async () => {
    const user = userEvent.setup()
    show(recovery({ answer: { choice: "keep", name: "Pull", canUndo: true } }), { "POST /workouts/recovery/undo": { status: 409, body: { error: "You already did this workout, so the answer stays." } } })
    await user.click(await screen.findByRole("button", { name: "Undo today's answer" }))
    expect(await screen.findByText("You already did this workout, so the answer stays.")).toBeTruthy()
  })
})

describe("keeping up", () => {
  test("it reloads every 5 minutes", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const { api } = show(recovery())
    await card()
    await act(async () => void (await vi.advanceTimersByTimeAsync(299_000)))
    expect(api.to("GET", "/workouts/recovery")).toHaveLength(1)
    await act(async () => void (await vi.advanceTimersByTimeAsync(2_000)))
    await waitFor(() => expect(api.to("GET", "/workouts/recovery")).toHaveLength(2))
  })

  test("it reloads when the week changes", async () => {
    const { api } = show(recovery())
    await card()
    await userEvent.click(screen.getByRole("button", { name: "Week changed" }))
    await waitFor(() => expect(api.to("GET", "/workouts/recovery")).toHaveLength(2))
  })

  test("an error with nothing to show can be retried; an error after that keeps the card", async () => {
    const user = userEvent.setup()
    let fail = true
    const { api } = show(recovery(), { "GET /workouts/recovery": () => (fail ? { status: 500, body: { error: "Database is down" } } : { body: recovery() }) })
    expect(await screen.findByText("Database is down")).toBeTruthy()
    expect(screen.queryByRole("region", { name: "Recovery" })).toBeNull()
    fail = false
    await user.click(screen.getByRole("button", { name: "Try again" }))
    await card()
    expect(api.to("GET", "/workouts/recovery")).toHaveLength(2)
    fail = true
    await user.click(screen.getByRole("button", { name: "Week changed" }))
    expect(await screen.findByText("Database is down")).toBeTruthy()
    expect(screen.getByRole("region", { name: "Recovery" })).toBeTruthy()
    expect(screen.getByText("72 of 100")).toBeTruthy()
  })
})
