import { useEffect, useRef, useState, type ReactNode } from "react"
import { Outcome, useAction } from "@/components/actions"
import { NoteDialog } from "@/components/note-dialog"
import { Button } from "@/components/ui/button"
import { Spinner } from "@/components/ui/spinner"
import { api, useApi, type GoalProposal, type GoalsView, type PreferenceValue } from "@/lib/api"

/** What is sent, word for word. */
const WHAT_IS_SENT =
  "Pewceps sends your workout preferences, weight, waist and body fat numbers, current pain notes and a summary of your last 12 weeks of training to Claude, made by Anthropic. Nothing changes until you accept."
const STALE = "Your answers changed after this was suggested. Ask again."
// The AI's words and the person's own: wrapped anywhere, so a long word cannot widen the page.
const wrap = "min-w-0 [overflow-wrap:anywhere]"

/** How the dialog was opened: a first request, the same note again, or changes to a suggestion. */
type Ask = { mode: "new" | "again" | "changes"; note: string }

/** One row to tick. A target weight joins the direction it goes with. */
interface Row {
  key: string
  label: string
  now: string
  proposed: string
  reason?: string
  /** The fields saved when it is ticked. */
  fields: string[]
  /** The row that has to be ticked too. */
  needs?: string
}

function rowsOf(proposals: GoalProposal[]): Row[] {
  return proposals
    .filter((p) => !p.with)
    .map((p) => {
      const joined = proposals.find((x) => x.with === p.field)
      return {
        key: p.field,
        label: p.label,
        now: p.now,
        proposed: joined ? `${p.proposed}, ${joined.label.toLowerCase()} ${joined.proposed}` : p.proposed,
        reason: p.reason,
        fields: joined ? [p.field, joined.field] : [p.field],
        needs: p.needs,
      }
    })
}

/** A suggestion that is ready: the why, and one row to tick for each change. */
function Ready({ view, ask, reload, onUsed }: { view: GoalsView; ask: (mode: Ask["mode"], note?: string) => void; reload: () => void; onUsed: (values: Record<string, PreferenceValue>) => void }) {
  const job = view.job!
  const rows = rowsOf(job.proposals)
  const [ticked, setTicked] = useState<string[]>(rows.map((r) => r.key))
  const action = useAction(reload)
  const busy = !!action.busy
  const post = (what: string, then?: () => void) =>
    action.run(what, async () => {
      await api(`/workouts/goals/${job.id}/${what}`, "POST", what === "accept" ? { fields: rows.filter((r) => ticked.includes(r.key)).flatMap((r) => r.fields) } : undefined)
      then?.()
    })
  const use = () =>
    post("accept", () => onUsed(Object.fromEntries(job.proposals.filter((p) => rows.some((r) => ticked.includes(r.key) && r.fields.includes(p.field))).map((p) => [p.field, p.value]))))
  const toggle = (row: Row) =>
    // Unticking one takes off the rows that go with it.
    setTicked((t) => (t.includes(row.key) ? t.filter((k) => k !== row.key && rows.find((r) => r.key === k)?.needs !== row.key) : [...t, row.key]))
  const stale = job.stale || action.error === STALE

  if (stale) {
    return (
      <div className="flex flex-col gap-3">
        <p className="text-sm" role="status">
          {STALE}
        </p>
        <div className="flex flex-wrap gap-2">
          <Button size="sm" disabled={busy || !view.canAsk} onClick={() => ask("again", job.note)}>
            Ask again
          </Button>
          <Button size="sm" variant="outline" disabled={busy} onClick={() => post("discard")}>
            Dismiss
          </Button>
        </div>
      </div>
    )
  }
  return (
    <div className="flex flex-col gap-3 text-sm">
      <p role="status" className={wrap}>
        {job.why}
      </p>
      {job.notes.length > 0 && (
        <ul aria-label="Notes" className="flex list-disc flex-col gap-1 pl-5 text-muted-foreground">
          {job.notes.map((n) => (
            <li key={n} className={wrap}>
              {n}
            </li>
          ))}
        </ul>
      )}
      <ul aria-label="Changes" className="flex flex-col gap-2">
        {rows.map((r) => {
          const off = r.needs !== undefined && !ticked.includes(r.needs)
          return (
            <li key={r.key}>
              <label className={`flex items-start gap-3 rounded-lg border p-3 ${off ? "opacity-60" : ""}`}>
                <input type="checkbox" className="mt-1 size-4 shrink-0 accent-primary" checked={ticked.includes(r.key)} disabled={busy || off} onChange={() => toggle(r)} />
                <span className="flex min-w-0 flex-col gap-1">
                  <span className="font-medium">{r.label}</span>
                  <span className={wrap}>
                    <span className="text-muted-foreground">Now: </span>
                    {r.now}
                  </span>
                  <span className={wrap}>
                    <span className="text-muted-foreground">Suggested: </span>
                    {r.proposed}
                  </span>
                  {r.reason && <span className={`text-muted-foreground ${wrap}`}>{r.reason}</span>}
                </span>
              </label>
            </li>
          )
        })}
      </ul>
      <p className="text-xs text-muted-foreground">A suggestion from your own numbers, not medical advice.</p>
      <Outcome error={action.error} message="" />
      <div className="flex flex-wrap gap-2">
        <Button size="sm" disabled={busy || ticked.length === 0} onClick={use}>
          {`Use these (${ticked.length})`}
        </Button>
        <Button size="sm" variant="outline" disabled={busy || !view.canAsk} onClick={() => ask("changes")}>
          Ask for changes
        </Button>
        <Button size="sm" variant="outline" disabled={busy} onClick={() => post("discard")}>
          Dismiss
        </Button>
      </div>
    </div>
  )
}

/**
 * "Suggest my goals", inside the Goal card: the button and the dialog that asks, then the suggestion as it is being made,
 * failed, or ready to tick. `goal` is what the person trains for now (the button waits for it). `onUsed` gets the values saved.
 */
export function GoalSuggest({ goal, onUsed }: { goal: PreferenceValue | undefined; onUsed: (values: Record<string, PreferenceValue>) => void }) {
  const [active, setActive] = useState(false)
  // While a suggestion is being made it is checked every 3 seconds, else every 30.
  const { data, reload } = useApi<GoalsView>("/workouts/goals", active ? 3_000 : 30_000)
  const [asking, setAsking] = useState<Ask | null>(null)
  const action = useAction(reload)
  const job = data?.job
  useEffect(() => setActive(job?.status === "waiting" || job?.status === "running"), [job?.status])
  // What the person trains for decides whether they can ask, so look again when it changes.
  const seen = useRef(goal)
  useEffect(() => {
    if (seen.current === goal) return
    seen.current = goal
    reload()
  }, [goal, reload])
  const ask = (mode: Ask["mode"], note = "") => setAsking({ mode, note })
  const busy = !!action.busy
  if (!data) return null

  const reason = goal === undefined ? "Pick what you are training for first." : data.reason
  const dialog = asking && (
    <NoteDialog
      title={asking.mode === "changes" ? "Ask for changes" : "Suggest my goals"}
      sent={WHAT_IS_SENT}
      label={asking.mode === "changes" ? "What should change?" : "Anything to keep in mind?"}
      submit="Suggest my goals"
      initial={asking.note}
      required={asking.mode === "changes"}
      id="goals"
      send={(note) => api("/workouts/goals", "POST", { note })}
      close={() => setAsking(null)}
      after={reload}
    />
  )
  const post = (what: string) => action.run(what, () => api(`/workouts/goals/${job!.id}/${what}`, "POST"))
  const frame = (children: ReactNode) => (
    <div role="region" aria-label="Goal suggestion" className="flex flex-col gap-3 rounded-lg border bg-muted/40 p-3">
      {children}
    </div>
  )

  let body: ReactNode
  if (!job) {
    body = (
      <div className="flex flex-col gap-2">
        <div>
          <Button variant="outline" disabled={reason !== null} onClick={() => ask("new")}>
            Suggest my goals
          </Button>
        </div>
        {reason !== null && <p className="text-sm text-muted-foreground">{reason}</p>}
        {reason === null && data.weight === null && <p className="text-sm text-muted-foreground">There is no weight from the last 60 days, so there will be no weight target.</p>}
      </div>
    )
  } else if (job.status === "waiting" || job.status === "running") {
    const offline = job.status === "waiting" && !data.helperOnline
    const text = offline
      ? "Waiting for the AI helper on your Mac. Your goals are suggested once it is running."
      : job.attempt === 2
        ? "Fixing a few things in the suggestion."
        : "Working out your goals. This can take a few minutes."
    body = frame(
      <>
        <div className="flex items-center gap-2 text-sm" role="status">
          {!offline && <Spinner role="presentation" aria-hidden />}
          <span>{text}</span>
        </div>
        <Outcome error={action.error} message="" />
        <div>
          <Button variant="outline" size="sm" disabled={busy} onClick={() => post("cancel")}>
            Cancel
          </Button>
        </div>
      </>,
    )
  } else if (job.status === "failed") {
    body = frame(
      <>
        <p className="text-sm font-medium">The goals could not be suggested</p>
        <p className={`text-sm ${wrap}`} role="status">
          {job.error}
        </p>
        <Outcome error={action.error} message="" />
        <div className="flex flex-wrap gap-2">
          <Button size="sm" disabled={busy || !data.canAsk} onClick={() => ask("again", job.note)}>
            Try again
          </Button>
          <Button size="sm" variant="outline" disabled={busy} onClick={() => post("discard")}>
            Dismiss
          </Button>
        </div>
      </>,
    )
  } else {
    body = frame(<Ready key={`${job.id} ${job.stale}`} view={data} ask={ask} reload={reload} onUsed={onUsed} />)
  }
  return (
    <>
      {body}
      {dialog}
    </>
  )
}
