import { screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { describe, expect, test, vi } from "vitest"
import type { PainAdjustment, PainData } from "@/lib/api"
import { formatDay } from "@/lib/format"
import { PainSection, prescriptionText } from "@/pages/PainCheck"
import { WorkoutPlanner } from "@/pages/WorkoutPlanner"
import { adviceItem, bench, ex, openJoint, painData, planner, progress, toCheck } from "./fixtures"
import { later, mockApi, renderAt } from "./helpers"

/** Every write the section can make, answered with success unless a test says otherwise. */
const OK = Object.fromEntries(
  ["POST /workouts/pain/check", "POST /workouts/pain/episodes/3/answer", "POST /workouts/pain/episodes/3/gone", "POST /workouts/pain/episodes/3/long-term", "POST /workouts/pain/choices", "PUT /workouts/preferences/injuries", "POST /workouts/pain/choices/9/undo", "POST /workouts/pain/choices/4/undo", "DELETE /workouts/pain"].map((r) => [r, { body: { ok: true } }]),
)
const day = (d: string) => formatDay(d, false)
const show = (pain: PainData | (() => ReturnType<typeof painData>), routes: Parameters<typeof mockApi>[0] = {}) => {
  const api = mockApi({ "GET /workouts/pain": { body: typeof pain === "function" ? undefined : pain }, ...OK, ...routes })
  const changed = vi.fn()
  const view = renderAt(<PainSection tick={0} onChanged={changed} />)
  return { api, changed, view }
}
const user = () => userEvent.setup()
const radio = (name: string) => screen.getByRole("radio", { name }) as HTMLInputElement
const box = (name: string | RegExp) => screen.getByRole("checkbox", { name }) as HTMLInputElement
const posted = (api: ReturnType<typeof mockApi>, path: string) => api.to("POST", path).map((c) => c.body)

describe("what shows", () => {
  test("nothing while loading, or when there is no plan; a failed load can be retried", async () => {
    let fail = true
    const { api, view } = show(painData(), { "GET /workouts/pain": () => (fail ? { status: 500, body: { error: "Database is down" } } : { body: painData({ hasPlan: false }) }) })
    expect(view.container.querySelector("section")).toBeNull()
    expect(await screen.findByText("Database is down")).toBeTruthy()
    fail = false
    await user().click(screen.getByRole("button", { name: "Try again" }))
    await waitFor(() => expect(api.to("GET", "/workouts/pain")).toHaveLength(2))
    await waitFor(() => expect(screen.queryByText("Database is down")).toBeNull())
    expect(screen.queryByRole("region", { name: "Pain and soreness" })).toBeNull()
  })

  test("with a plan and nothing to say, only the history is there, collapsed", async () => {
    show(painData())
    expect(await screen.findByRole("button", { name: /Pain history/ })).toBeTruthy()
    expect(screen.queryByText("How did it feel?")).toBeNull()
    expect(screen.queryByText("No joint pain reported.")).toBeNull()
  })

  test("a warning from the server stays on screen; heavy soreness gets one line", async () => {
    show(painData({ warning: { level: "emergency", title: "Stop training and get emergency help now", detail: "Call your local emergency number.", signs: ["Chest pain or pressure"], day: "2026-01-05" }, soreness: "Very sore muscles usually pass." }))
    const alert = (await screen.findByText("Stop training and get emergency help now")).closest("[role=alert]") as HTMLElement
    expect(within(alert).getByText("You said: Chest pain or pressure.")).toBeTruthy()
    expect(screen.getByText("Very sore muscles usually pass.")).toBeTruthy()
  })

  test("a warning with no signs listed has no 'You said' line", async () => {
    show(painData({ warning: { level: "urgent", title: "Stop this exercise and get urgent medical advice today", detail: "Contact a doctor.", signs: [], day: "2026-01-05" } }))
    const alert = await screen.findByRole("alert")
    expect(within(alert).queryByText(/You said/)).toBeNull()
  })
})

describe("how did it feel?", () => {
  const form = async (openJoints: Parameters<typeof toCheck>[0] = []) => {
    const ctx = show(painData({ check: toCheck(openJoints) }))
    await screen.findByText("How did it feel?")
    return ctx
  }

  test("is about the workout, says it is advice, and can be skipped; a skip is sent and the page reloads", async () => {
    const { api, changed } = await form()
    expect(screen.getByText(`About your workout: Push, ${day("2026-01-05")}. This is advice, not a diagnosis. You can skip it.`)).toBeTruthy()
    await user().click(screen.getByRole("button", { name: "Skip" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/check")).toEqual([{ source_id: 7, workout_id: "w1", skip: true }]))
    await waitFor(() => expect(changed).toHaveBeenCalled())
    expect(api.to("GET", "/workouts/pain")).toHaveLength(2)
  })

  test("a workout with no title is named by its day alone", async () => {
    show(painData({ check: { ...toCheck(), workout: { ...toCheck().workout, title: null } } }))
    expect(await screen.findByText(`About your workout: ${day("2026-01-05")}. This is advice, not a diagnosis. You can skip it.`)).toBeTruthy()
  })

  test("no joint pain: needs both answers, then sends them", async () => {
    const u = user()
    const { api } = await form()
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Say whether you had joint pain")).toBeTruthy()
    await u.click(radio("No"))
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Say how sore your muscles are")).toBeTruthy()
    expect(posted(api, "/workouts/pain/check")).toEqual([])
    await u.click(radio("A lot"))
    await u.click(screen.getByRole("button", { name: "Save" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/check")).toEqual([{ source_id: 7, workout_id: "w1", pain: false, soreness: "a_lot", signs: [], joints: [] }]))
  })

  test("joint pain: pick joints, score each, say which exercises hurt and whether it is new; every gap is named", async () => {
    const u = user()
    const { api } = await form()
    await u.click(radio("Yes"))
    await u.click(radio("Some"))
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Pick the joints that hurt")).toBeTruthy()

    await u.click(box("Shoulder"))
    await u.click(box("Knee"))
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Shoulder: give a score from 1 to 10")).toBeTruthy()
    await u.type(screen.getByLabelText("Shoulder pain, 1 (mild) to 10 (worst)"), "11")
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Shoulder: give a score from 1 to 10")).toBeTruthy()
    await u.clear(screen.getByLabelText("Shoulder pain, 1 (mild) to 10 (worst)"))
    await u.type(screen.getByLabelText("Shoulder pain, 1 (mild) to 10 (worst)"), "5")
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Shoulder: say whether it is new or you have had it a while")).toBeTruthy()

    const shoulder = within(screen.getByRole("group", { name: "Shoulder" }))
    const knee = within(screen.getByRole("group", { name: "Knee" }))
    await u.click(shoulder.getByRole("radio", { name: "A while" }))
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Shoulder: say whether it has been more than 3 months")).toBeTruthy()
    await u.click(shoulder.getByRole("radio", { name: "Yes" }))
    // Shoulder is complete; the knee is the next gap.
    await u.click(screen.getByRole("button", { name: "Save" }))
    expect(screen.getByText("Knee: give a score from 1 to 10")).toBeTruthy()
    await u.type(screen.getByLabelText("Knee pain, 1 (mild) to 10 (worst)"), "3")
    await u.click(knee.getByRole("radio", { name: "New" }))
    await u.click(shoulder.getByRole("checkbox", { name: "Bench Press (Barbell)" }))
    await u.click(shoulder.getByRole("checkbox", { name: "Overhead Press" }))
    await u.click(shoulder.getByRole("checkbox", { name: "Overhead Press" }))
    await u.click(screen.getByRole("button", { name: "Save" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/check")).toHaveLength(1))
    expect(posted(api, "/workouts/pain/check")[0]).toEqual({
      source_id: 7, workout_id: "w1", pain: true, soreness: "some", signs: [],
      joints: [{ joint: "shoulder", score: 5, exercises: ["B1"], since: "over_3_months" }, { joint: "knee", score: 3, exercises: [], since: "new" }],
    })
  })

  test("a while but under 3 months is sent as a while; changing back to new forgets the 3 months; unticking a joint removes it; No forgets the joints", async () => {
    const u = user()
    const { api } = await form()
    await u.click(radio("Yes"))
    await u.click(radio("None"))
    await u.click(box("Hip"))
    await u.type(screen.getByLabelText("Hip pain, 1 (mild) to 10 (worst)"), "2")
    const hip = within(screen.getByRole("group", { name: "Hip" }))
    await u.click(hip.getByRole("radio", { name: "A while" }))
    await u.click(hip.getByRole("radio", { name: "No" }))
    await u.click(hip.getByRole("radio", { name: "New" }))
    expect(hip.queryByText("Has it been more than 3 months?")).toBeNull()
    await u.click(hip.getByRole("radio", { name: "A while" }))
    expect((hip.getByRole("radio", { name: "No" }) as HTMLInputElement).checked).toBe(false)
    await u.click(hip.getByRole("radio", { name: "No" }))
    await u.click(box("Neck"))
    await u.click(box("Neck"))
    expect(screen.queryByRole("group", { name: "Neck" })).toBeNull()
    await u.click(screen.getByRole("button", { name: "Save" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/check")).toHaveLength(1))
    expect(posted(api, "/workouts/pain/check")[0].joints).toEqual([{ joint: "hip", score: 2, exercises: [], since: "a_while" }])
  })

  test("a joint that already has an open pain is not asked whether it is new", async () => {
    const u = user()
    const { api } = await form(["shoulder"])
    await u.click(radio("Yes"))
    await u.click(radio("None"))
    await u.click(box("Shoulder"))
    expect(screen.queryByText("Is this new, or have you had it a while?")).toBeNull()
    await u.type(screen.getByLabelText("Shoulder pain, 1 (mild) to 10 (worst)"), "4")
    await u.click(screen.getByRole("button", { name: "Save" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/check")).toHaveLength(1))
    expect(posted(api, "/workouts/pain/check")[0].joints).toEqual([{ joint: "shoulder", score: 4, exercises: [], since: undefined }])
    // Saying No afterwards forgets the joints.
    await u.click(radio("No"))
    expect(screen.queryByRole("group", { name: "Shoulder" })).toBeNull()
  })

  test("a warning sign shows its message at once, before saving; the worst one wins; unticking removes it", async () => {
    const u = user()
    const { api } = await form()
    expect(screen.queryByRole("alert")).toBeNull()
    await u.click(box("Numbness, tingling or weakness"))
    let alert = screen.getByRole("alert")
    expect(within(alert).getByText("Stop this exercise and get urgent medical advice today")).toBeTruthy()
    expect(within(alert).getByText("You said: Numbness, tingling or weakness.")).toBeTruthy()
    await u.click(box("Chest pain or pressure"))
    alert = screen.getByRole("alert")
    expect(within(alert).getByText("Stop training and get emergency help now")).toBeTruthy()
    expect(within(alert).getByText(/local emergency number/)).toBeTruthy()
    expect(alert.getAttribute("data-level")).toBe("emergency")
    await u.click(box("Chest pain or pressure"))
    await u.click(box("Numbness, tingling or weakness"))
    expect(screen.queryByRole("alert")).toBeNull()
    // The signs are sent with the check.
    await u.click(box("Cannot put weight on it"))
    await u.click(radio("No"))
    await u.click(radio("None"))
    await u.click(screen.getByRole("button", { name: "Save" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/check")[0]).toMatchObject({ signs: ["no_weight"] }))
  })

  test("a refusal from the server is shown, and nothing can be sent twice while it works", async () => {
    const u = user()
    const hold = later()
    show(painData({ check: toCheck() }), { "POST /workouts/pain/check": () => hold.promise })
    await screen.findByText("How did it feel?")
    await u.click(radio("No"))
    await u.click(radio("None"))
    await u.click(screen.getByRole("button", { name: "Save" }))
    await waitFor(() => expect((screen.getByRole("button", { name: "Save" }) as HTMLButtonElement).disabled).toBe(true))
    expect((screen.getByRole("button", { name: "Skip" }) as HTMLButtonElement).disabled).toBe(true)
    hold.resolve({ status: 400, body: { error: "Shoulder pain must be a whole number from 1 to 10" } })
    expect(await screen.findByText("Shoulder pain must be a whole number from 1 to 10")).toBeTruthy()
    await waitFor(() => expect((screen.getByRole("button", { name: "Save" }) as HTMLButtonElement).disabled).toBe(false))
  })
})

describe("open pains", () => {
  test("each joint shows its label, dates and score; the returning note links to the NHS and says it is not a diagnosis", async () => {
    const note = { text: "You've reported shoulder pain 3 times in 6 weeks. The NHS advises seeing a GP if joint pain keeps coming back. This is not a diagnosis.", link: { phrase: "NHS advises", href: "https://www.nhs.uk/symptoms/joint-pain/" } }
    show(painData({ joints: [openJoint({ label: "returning", note }), openJoint({ episodeId: 4, joint: "knee", name: "Knee", label: "ongoing", note: { text: "This knee pain has lasted a while." } }), openJoint({ episodeId: 5, joint: "hip", name: "Hip", label: "unknown", last: { day: "2026-01-06", score: 4 } })] }))
    const returning = (await screen.findByText("Shoulder pain")).closest("[data-slot=card]") as HTMLElement
    expect(within(returning).getByText("Returning")).toBeTruthy()
    expect(within(returning).getByText(`Since ${day("2026-01-05")}. Last reported 5/10 on ${day("2026-01-05")}.`)).toBeTruthy()
    const link = within(returning).getByRole("link", { name: "NHS advises" })
    expect(link.getAttribute("href")).toBe("https://www.nhs.uk/symptoms/joint-pain/")
    expect([link.getAttribute("target"), link.getAttribute("rel")]).toEqual(["_blank", "noopener noreferrer"])
    expect(returning.textContent).toContain("You've reported shoulder pain 3 times in 6 weeks. The NHS advises seeing a GP if joint pain keeps coming back. This is not a diagnosis.")
    const knee = screen.getByText("Knee pain").closest("[data-slot=card]") as HTMLElement
    expect(within(knee).getByText("This knee pain has lasted a while.")).toBeTruthy()
    expect(within(knee).queryByRole("link")).toBeNull()
    const hip = screen.getByText("Hip pain").closest("[data-slot=card]") as HTMLElement
    expect(within(hip).getByText("Not confirmed")).toBeTruthy()
    expect(within(hip).getByText(`Not confirmed since ${day("2026-01-06")}. Is it still there?`)).toBeTruthy()
  })

  test("a note whose link phrase is missing is shown as plain text", async () => {
    show(painData({ joints: [openJoint({ note: { text: "Plain words.", link: { phrase: "NHS advises", href: "https://example.org" } } })] }))
    expect(await screen.findByText("Plain words.")).toBeTruthy()
    expect(screen.queryByRole("link")).toBeNull()
  })

  test("Pain is gone, This is long-term and Add to injuries each do one thing and reload; long-term hides its own button", async () => {
    const u = user()
    const { api, changed } = show(painData({ injuries: ["knee"], joints: [openJoint({ canAddInjury: true })] }))
    await u.click(await screen.findByRole("button", { name: "Add to injuries in Preferences" }))
    await waitFor(() => expect(api.to("PUT", "/workouts/preferences/injuries").map((c) => c.body)).toEqual([{ value: ["knee", "shoulder"] }]))
    await u.click(screen.getByRole("button", { name: "This shoulder pain is long-term" }))
    await waitFor(() => expect(api.to("POST", "/workouts/pain/episodes/3/long-term")).toHaveLength(1))
    await u.click(screen.getByRole("button", { name: "Pain is gone: shoulder" }))
    await waitFor(() => expect(api.to("POST", "/workouts/pain/episodes/3/gone")).toHaveLength(1))
    expect(changed).toHaveBeenCalledTimes(3)
  })

  test("a long-term pain has no long-term button and no Add button when it is not offered", async () => {
    show(painData({ joints: [openJoint({ label: "long_term", note: { text: "This shoulder pain is long-term." } })] }))
    await screen.findByText("Shoulder pain")
    expect(screen.queryByRole("button", { name: /long-term/ })).toBeNull()
    expect(screen.queryByRole("button", { name: "Add to injuries in Preferences" })).toBeNull()
    expect(screen.getByRole("button", { name: /Pain is gone/ })).toBeTruthy()
  })

  test("buttons wait while one request is running, and a failure is shown", async () => {
    const u = user()
    const hold = later()
    show(painData({ joints: [openJoint()] }), { "POST /workouts/pain/episodes/3/gone": () => hold.promise })
    await u.click(await screen.findByRole("button", { name: "Pain is gone: shoulder" }))
    await waitFor(() => expect((screen.getByRole("button", { name: "Pain is gone: shoulder" }) as HTMLButtonElement).disabled).toBe(true))
    expect((screen.getByRole("button", { name: "This shoulder pain is long-term" }) as HTMLButtonElement).disabled).toBe(true)
    hold.resolve({ status: 404, body: { error: "Pain not found" } })
    expect(await screen.findByText("Pain not found")).toBeTruthy()
  })
})

describe("how is your joint?", () => {
  const ask = { episodeId: 3, joint: "shoulder" as const, name: "Shoulder", due: { week: "2026-01-12", index: 0, name: "Push", date: "2026-01-12" }, exercises: ["Bench Press (Barbell)", "Overhead Press"] }

  test("says what is coming and offers Gone, Still sore and Skip", async () => {
    const u = user()
    const { api } = show(painData({ asks: [ask] }))
    expect(await screen.findByText("How is your shoulder?")).toBeTruthy()
    expect(screen.getByText(`Bench Press (Barbell), Overhead Press comes up on ${day("2026-01-12")} (Push).`)).toBeTruthy()
    await u.click(screen.getByRole("button", { name: "Skip the question about your shoulder" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/episodes/3/answer")).toEqual([{ answer: "skip" }]))
    await u.click(screen.getByRole("button", { name: "Shoulder pain is gone" }))
    await waitFor(() => expect(api.to("POST", "/workouts/pain/episodes/3/gone")).toHaveLength(1))
  })

  test("an any-day workout with no exercise named is described as soon", async () => {
    show(painData({ asks: [{ ...ask, exercises: [], due: { ...ask.due, date: null } }] }))
    expect(await screen.findByText("Your next workout is soon (Push).")).toBeTruthy()
  })

  test("Still sore asks for a score from 1 to 10 and sends it", async () => {
    const u = user()
    const { api } = show(painData({ asks: [ask] }))
    await u.click(await screen.findByRole("button", { name: "Still sore" }))
    const score = screen.getByLabelText("Shoulder pain now, 1 (mild) to 10 (worst)")
    for (const bad of ["", "0", "11", "2.5"]) {
      await u.clear(score)
      if (bad) await u.type(score, bad)
      await u.click(screen.getByRole("button", { name: "Send" }))
      expect(screen.getByText("Give a score from 1 to 10")).toBeTruthy()
    }
    expect(posted(api, "/workouts/pain/episodes/3/answer")).toEqual([])
    await u.clear(score)
    await u.type(score, "6")
    await u.click(screen.getByRole("button", { name: "Send" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/episodes/3/answer")).toEqual([{ answer: "sore", score: 6 }]))
    await waitFor(() => expect(screen.queryByText("Give a score from 1 to 10")).toBeNull())
  })
})

describe("advice", () => {
  const advice = (extra: Partial<PainData["advice"][number]> = {}) => show(painData({ advice: [adviceItem(extra)] }), {})

  test("4 to 6: go lighter shows the numbers, swap lists suggestions, keep as planned; each sends the choice", async () => {
    const u = user()
    const { api, changed } = advice()
    expect(await screen.findByText("Bench Press (Barbell): shoulder pain 5/10")).toBeTruthy()
    expect(screen.getByText("Next time: 3 × 6–8 · 47.5 kg")).toBeTruthy()
    expect(screen.getByText("Swap it for one that does not hurt:")).toBeTruthy()
    await u.click(screen.getByRole("button", { name: "Go lighter" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/choices")).toEqual([{ episode_id: 3, exercise_key: "B1", kind: "lighter" }]))
    await u.click(screen.getByRole("button", { name: "Swap to Cable Fly" }))
    await u.click(screen.getByRole("button", { name: "Keep as planned" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/choices")).toHaveLength(3))
    expect(posted(api, "/workouts/pain/choices")[1]).toEqual({ episode_id: 3, exercise_key: "B1", kind: "swap", replacement_id: "F1" })
    expect(posted(api, "/workouts/pain/choices")[2]).toEqual({ episode_id: 3, exercise_key: "B1", kind: "keep" })
    expect(changed).toHaveBeenCalledTimes(3)
    expect(screen.queryByRole("button", { name: /Leave it out/ })).toBeNull()
  })

  test("7 and more: leave it out is the advice, keep as planned is the other choice", async () => {
    const u = user()
    const { api } = advice({ band: "leave_out", score: 8, kinds: ["leave_out", "keep"], lighter: null, swaps: [], text: "Leaving it out next time is the careful choice. Consider seeing a doctor or a physiotherapist." })
    expect(await screen.findByText(/Consider seeing a doctor or a physiotherapist/)).toBeTruthy()
    expect(screen.queryByRole("button", { name: "Go lighter" })).toBeNull()
    expect(screen.queryByText(/Swap it for/)).toBeNull()
    await u.click(screen.getByRole("button", { name: "Leave it out next time" }))
    await waitFor(() => expect(posted(api, "/workouts/pain/choices")).toEqual([{ episode_id: 3, exercise_key: "B1", kind: "leave_out" }]))
  })

  test("1 to 3: carry on, with nothing to choose", async () => {
    advice({ band: "carry_on", score: 2, kinds: [], lighter: null, swaps: [], due: null, text: "Mild shoulder pain. Carry on as planned and see how it feels." })
    expect(await screen.findByText("Mild shoulder pain. Carry on as planned and see how it feels.")).toBeTruthy()
    expect(screen.queryByRole("button", { name: /Keep as planned|Go lighter|Leave it out/ })).toBeNull()
    expect(screen.queryByText(/not due again/)).toBeNull()
  })

  test("an exercise that is not due again has nothing to choose; a swap with no suggestions says so", async () => {
    advice({ due: null, kinds: [], lighter: null, swaps: [] })
    expect(await screen.findByText("This exercise is not due again in your plan, so there is nothing to change.")).toBeTruthy()
    expect(screen.queryByRole("button", { name: "Go lighter" })).toBeNull()
  })

  test("no suggestion to swap to; no numbers for a lighter choice without them", async () => {
    advice({ swaps: [], lighter: null })
    expect(await screen.findByText("No swap found for this exercise.")).toBeTruthy()
    expect(screen.queryByText(/Next time:/)).toBeNull()
  })

  test("a refused choice is shown", async () => {
    const u = user()
    show(painData({ advice: [adviceItem()] }), { "POST /workouts/pain/choices": { status: 400, body: { error: "You already chose for this exercise. Undo that first to choose again" } } })
    await u.click(await screen.findByRole("button", { name: "Go lighter" }))
    expect(await screen.findByText("You already chose for this exercise. Undo that first to choose again")).toBeTruthy()
  })

  test("the numbers read well for timed work, a single rep count, and no weight", () => {
    expect(prescriptionText({ sets: 2, duration_s: 70 })).toBe("2 × 70 s")
    expect(prescriptionText({ sets: 3, reps_min: 8, reps_max: 8, weight_kg: 20 })).toBe("3 × 8 · 20 kg")
    expect(prescriptionText({ sets: 2, reps_min: 8, reps_max: 12 })).toBe("2 × 8–12")
  })
})

describe("history and delete", () => {
  const history: PainData["history"] = [
    { joint: "shoulder", name: "Shoulder", label: "gone", episodes: [{ id: 1, label: "gone", from: "2026-01-05", to: "2026-01-09", reports: [{ day: "2026-01-05", score: 6 }, { day: "2026-01-08", score: 4 }] }, { id: 2, label: "new", from: "2026-02-01", to: null, reports: [] }] },
  ]

  test("collapsed until opened; lists joints with label, dates and scores", async () => {
    const u = user()
    show(painData({ history }))
    expect(screen.queryByText("Delete pain history")).toBeNull()
    await u.click(await screen.findByRole("button", { name: /Pain history/ }))
    expect(screen.getByText(`${day("2026-01-05")} to ${day("2026-01-09")} (gone): 6/10 on ${day("2026-01-05")}, 4/10 on ${day("2026-01-08")}`)).toBeTruthy()
    expect(screen.getByText(`${day("2026-02-01")} to now (new): no scores`)).toBeTruthy()
  })

  test("with nothing reported it says so, and delete is still there", async () => {
    const u = user()
    show(painData())
    await u.click(await screen.findByRole("button", { name: /Pain history/ }))
    expect(screen.getByText("No joint pain reported.")).toBeTruthy()
    expect(screen.getByRole("button", { name: "Delete pain history" })).toBeTruthy()
  })

  test("delete asks first; cancel keeps everything; confirming deletes and closes", async () => {
    const u = user()
    const { api, changed } = show(painData({ history }), { "DELETE /workouts/pain": { body: { ok: true } } })
    await u.click(await screen.findByRole("button", { name: /Pain history/ }))
    await u.click(screen.getByRole("button", { name: "Delete pain history" }))
    const dialog = await screen.findByRole("dialog")
    expect(within(dialog).getByText("Delete pain history?")).toBeTruthy()
    expect(within(dialog).getByText(/Injuries in Preferences stay as they are\. It cannot be undone\./)).toBeTruthy()
    await u.click(within(dialog).getByRole("button", { name: "Cancel" }))
    expect(screen.queryByRole("dialog")).toBeNull()
    expect(api.to("DELETE", "/workouts/pain")).toHaveLength(0)
    await u.click(screen.getByRole("button", { name: "Delete pain history" }))
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Delete everything" }))
    await waitFor(() => expect(api.to("DELETE", "/workouts/pain")).toHaveLength(1))
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
    expect(changed).toHaveBeenCalled()
  })

  test("a failed delete keeps the dialog open and says why; Escape closes it", async () => {
    const u = user()
    show(painData({ history }), { "DELETE /workouts/pain": { status: 500, body: { error: "Something went wrong on the server" } } })
    await u.click(await screen.findByRole("button", { name: /Pain history/ }))
    await u.click(screen.getByRole("button", { name: "Delete pain history" }))
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Delete everything" }))
    expect(await within(screen.getByRole("dialog")).findByText("Something went wrong on the server")).toBeTruthy()
    await u.keyboard("{Escape}")
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull())
  })
})

describe("in the Planner", () => {
  const pain = (extra: Partial<PainAdjustment> = {}): PainAdjustment => ({
    kind: "lighter", open: true, choiceId: 9, reason: "Lighter because of your shoulder pain", prescription: { sets: 3, weight_kg: 47.5, reps_min: 6, reps_max: 8 }, replacement: null, ...extra,
  })
  const week = (adjust: PainAdjustment | null) => {
    const p = progress()
    p.days[1].exercises = [ex(bench, null, [], { pain: adjust })]
    return p
  }
  const planner_ = (adjust: PainAdjustment | null, pains: PainData = painData(), extra: Parameters<typeof mockApi>[0] = {}) => {
    const api = mockApi({ "GET /workouts/plan": { body: planner() }, "GET /workouts/progress": { body: week(adjust) }, "GET /workouts/pain": { body: pains }, ...OK, ...extra })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    return api
  }
  const row = async () => (await screen.findAllByText("Bench Press (Barbell)"))[1].closest("tr") as HTMLElement

  test("the pain section is at the top, above the plan", async () => {
    planner_(null, painData({ check: toCheck() }))
    const title = await screen.findByText("How did it feel?")
    const plan = await screen.findByText("Spring plan")
    expect(title.compareDocumentPosition(plan) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  test("no plan: no pain section", async () => {
    mockApi({ "GET /workouts/plan": { body: planner([]) } })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    await screen.findByText("No plan yet")
    expect(screen.queryByRole("region", { name: "Pain and soreness" })).toBeNull()
  })

  test("a lighter choice shows the numbers for that day, what it was, why, and Undo", async () => {
    const u = user()
    const api = planner_(pain())
    const r = within(await row())
    expect(r.getByText("Lighter")).toBeTruthy()
    expect(r.getAllByText(/3 × 6–8 · 47.5 kg/).length).toBeGreaterThan(0)
    expect(r.getByText("Was 3 × 6–8 · 60 kg · RPE 8")).toBeTruthy()
    expect(r.getByText("Lighter because of your shoulder pain.")).toBeTruthy()
    await u.click(r.getByRole("button", { name: "Undo pain change to Bench Press (Barbell)" }))
    await waitFor(() => expect(api.to("POST", "/workouts/pain/choices/9/undo").map((c) => c.body)).toEqual([{ part: "choice" }]))
    // Both halves of the page reload: the week and the pain section.
    await waitFor(() => expect(api.to("GET", "/workouts/pain").length).toBeGreaterThan(1))
    expect(api.to("GET", "/workouts/progress").length).toBeGreaterThan(1)
  })

  test("a choice made in the pain section reloads the week, so the day shows it", async () => {
    const u = user()
    const api = planner_(null, painData({ advice: [adviceItem()] }))
    await u.click(await screen.findByRole("button", { name: "Go lighter" }))
    await waitFor(() => expect(api.to("GET", "/workouts/progress").length).toBeGreaterThan(1))
  })

  test("the first time back is undone as such", async () => {
    const u = user()
    const api = planner_(pain({ kind: "comeback", open: false, choiceId: 4, reason: "First time back after shoulder pain" }))
    const r = within(await row())
    expect(r.getByText("First time back")).toBeTruthy()
    await u.click(r.getByRole("button", { name: /Undo pain change/ }))
    await waitFor(() => expect(api.to("POST", "/workouts/pain/choices/4/undo").map((c) => c.body)).toEqual([{ part: "comeback" }]))
  })

  test("while the pain has not been said to be gone, it is called lighter, not a first time back", async () => {
    planner_(pain({ kind: "comeback", open: true }))
    const r = within(await row())
    expect(r.getByText("Lighter")).toBeTruthy()
    expect(r.queryByText("First time back")).toBeNull()
  })

  test("a swap names the replacement and drops the weight; a left-out exercise says Left out", async () => {
    const swap = planner_(pain({ kind: "swap", prescription: null, replacement: { id: "F1", name: "Cable Fly" }, reason: "Swapped because of your shoulder pain. Pick a weight that does not hurt" }))
    const r = within(await row())
    expect(r.getByText("Swapped")).toBeTruthy()
    expect(r.getByText("Do Cable Fly instead")).toBeTruthy()
    expect(r.getByText("Swapped because of your shoulder pain. Pick a weight that does not hurt.")).toBeTruthy()
    expect(r.queryByText(/60 kg/)).toBeNull()
    expect(swap.to("GET", "/workouts/pain").length).toBeGreaterThan(0)
  })

  test("left out: the target says so", async () => {
    planner_(pain({ kind: "leave_out", prescription: null, reason: "Left out because of your shoulder pain" }))
    const r = within(await row())
    expect(r.getByText("Left out", { selector: "[data-slot=badge]" })).toBeTruthy()
    expect(r.getAllByText("Left out").length).toBe(2)
    expect(r.queryByText(/\d kg/)).toBeNull()
    expect(r.queryByText(/^Was /)).toBeNull()
  })

  test("a day shown without actions (an older version) has no Undo", async () => {
    // The version dialog lists the plan as written: no pain rows at all.
    planner_(null)
    const r = within(await row())
    expect(r.queryByText("Undo")).toBeNull()
  })

  test("a change after pain hides the aim-for-reps line, which belongs to the plain target", async () => {
    const p = week(pain())
    p.days[1].exercises[0].target = { weight_kg: 60, reps_min: 6, reps_max: 8, reps_goal: 7 }
    mockApi({ "GET /workouts/plan": { body: planner() }, "GET /workouts/progress": { body: p }, "GET /workouts/pain": { body: painData() } })
    renderAt(<WorkoutPlanner openPreferences={() => {}} />)
    const r = within(await row())
    expect(r.queryByText("Aim for 7 reps")).toBeNull()
  })
})
