import { useEffect, useState } from "react"
import { Outcome, useAction } from "@/components/actions"
import { NoteDialog } from "@/components/note-dialog"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Spinner } from "@/components/ui/spinner"
import { api, useApi, type PlanDraft, type PlannerData } from "@/lib/api"
import { DayTable, dayTitle, easierWeeks } from "@/pages/plan-day"

/** What is sent, word for word. */
const WHAT_IS_SENT =
  "Pewceps sends your workout preferences, current pain notes, plan and a summary of your last 12 weeks of training to Claude, made by Anthropic. Nothing changes until you accept the plan."

/** How the dialog was opened: a first request, the same note again after a failure, or changes to a draft. */
type Ask = { mode: "new" | "again" | "changes"; note: string }

const isActive = (d: PlanDraft | undefined) => d?.job?.status === "waiting" || d?.job?.status === "running"

/** The plan draft: what the server says about it, and the dialog that asks for one. One per page, shared by every button. */
export function useDraft(onAccepted: () => void) {
  const [active, setActive] = useState(false)
  // While a draft is being written it is checked every 3 seconds, else every 30.
  const { data, error, reload } = useApi<PlanDraft>("/workouts/draft", active ? 3_000 : 30_000)
  const [asking, setAsking] = useState<Ask | null>(null)
  useEffect(() => setActive(isActive(data)), [data])
  return {
    data,
    error,
    reload,
    onAccepted,
    asking,
    ask: (mode: Ask["mode"], note = "") => setAsking({ mode, note }),
    close: () => setAsking(null),
    /** A request can be made: the required preferences are in, and no draft is being written. */
    canAsk: !!data && data.missing.length === 0 && !isActive(data),
  }
}
export type Draft = ReturnType<typeof useDraft>

/** Names what is missing, with a way to Preferences. Nothing when nothing is missing. */
export function MissingNote({ draft, openPreferences }: { draft: Draft; openPreferences: () => void }) {
  const missing = draft.data?.missing ?? []
  if (!missing.length) return null
  return (
    <p className="text-sm text-muted-foreground">
      Fill in these in{" "}
      <Button variant="link" className="h-auto p-0" onClick={openPreferences}>
        Preferences
      </Button>{" "}
      first: {missing.join(", ")}.
    </p>
  )
}

/** The button that opens the dialog. */
export function MakePlanButton({ draft, label, variant = "default" }: { draft: Draft; label: string; variant?: "default" | "outline" }) {
  return (
    <Button variant={variant} disabled={!draft.canAsk} onClick={() => draft.ask("new")}>
      {label}
    </Button>
  )
}

function AskDialog({ draft, ask }: { draft: Draft; ask: Ask }) {
  const changes = ask.mode === "changes"
  return (
    <NoteDialog
      title={changes ? "Ask for changes" : "Make my plan"}
      sent={WHAT_IS_SENT}
      label={changes ? "What should change?" : "Anything to keep in mind?"}
      submit="Make my plan"
      initial={ask.note}
      required={changes}
      id="draft"
      send={(note) => api("/workouts/draft", "POST", { note })}
      close={draft.close}
      after={draft.reload}
    />
  )
}

/** Open while `draft.asking` is set; mounted fresh each time, so it starts with its own note and no old error. */
export function MakePlanDialog({ draft }: { draft: Draft }) {
  return draft.asking ? <AskDialog draft={draft} ask={draft.asking} /> : null
}

/** The one card for the draft: being written, failed, or ready to read. Nothing when there is none. */
export function DraftCard({ draft, planTypes, hasPlan }: { draft: Draft; planTypes: PlannerData["planTypes"] | undefined; hasPlan: boolean }) {
  const action = useAction(draft.reload)
  const job = draft.data?.job
  if (!job) return null
  const busy = !!action.busy
  const post = (what: string, then?: () => void) =>
    action.run(what, async () => {
      await api(`/workouts/draft/${job.id}/${what}`, "POST")
      then?.()
    })
  const plan = job.plan
  const type = plan && planTypes?.[plan.plan_type]

  if (job.status === "waiting" || job.status === "running") {
    const offline = job.status === "waiting" && !draft.data!.helperOnline
    const text = offline
      ? "Waiting for the AI helper on your Mac. Your plan is written once it is running."
      : job.attempt === 2
        ? "Fixing a few things in the plan."
        : "Writing your plan. This can take a few minutes."
    return (
      <Card size="sm" role="region" aria-label="Plan draft">
        <CardContent className="flex flex-col gap-3">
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
        </CardContent>
      </Card>
    )
  }

  if (job.status === "failed") {
    return (
      <Card size="sm" role="region" aria-label="Plan draft">
        <CardHeader>
          <CardTitle>The plan could not be written</CardTitle>
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          <p className="text-sm" role="status">
            {job.error}
          </p>
          <Outcome error={action.error} message="" />
          <div className="flex flex-wrap gap-2">
            <Button size="sm" disabled={busy || !draft.canAsk} onClick={() => draft.ask("again", job.note)}>
              Try again
            </Button>
            <Button size="sm" variant="outline" disabled={busy} onClick={() => post("discard")}>
              Dismiss
            </Button>
          </div>
        </CardContent>
      </Card>
    )
  }

  const days = plan!.days
  return (
    <Card role="region" aria-label="Plan draft">
      <CardHeader>
        <CardTitle>{plan!.title}</CardTitle>
        <CardDescription role="status">{`Draft plan, ${plan!.weeks} ${plan!.weeks === 1 ? "week" : "weeks"}. It is not your plan until you use it.`}</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 text-sm">
        {type && (
          <p>
            <span className="font-medium">{type.label}.</span> <span className="text-muted-foreground">{type.description}</span>
          </p>
        )}
        <p>{job.reason}</p>
        {plan!.progression && <p className="text-muted-foreground">{plan!.progression}</p>}
        {easierWeeks(plan!) && <p className="text-muted-foreground">{easierWeeks(plan!)}</p>}
        {job.notes.length > 0 && (
          <ul aria-label="Notes" className="flex list-disc flex-col gap-1 pl-5">
            {job.notes.map((n) => (
              <li key={n}>{n}</li>
            ))}
          </ul>
        )}
        {job.mismatches.length > 0 && (
          <Alert>
            <AlertTitle>This draft differs from your preferences</AlertTitle>
            <AlertDescription>
              {job.mismatches.map((m) => (
                <p key={m}>{m}</p>
              ))}
            </AlertDescription>
          </Alert>
        )}
        {days.map((day, i) => (
          <section key={i} className="flex flex-col gap-1">
            <h3 className="font-medium">{dayTitle(day)}</h3>
            <DayTable rows={day.exercises.map((exercise) => ({ exercise, result: null, sets: [] }))} />
          </section>
        ))}
        {hasPlan && <p className="text-muted-foreground">Using this plan replaces your current plan. Earlier versions are kept, and you can go back to one.</p>}
        <Outcome error={action.error} message="" />
        <div className="flex flex-wrap gap-2">
          <Button disabled={busy} onClick={() => post("accept", draft.onAccepted)}>
            Use this plan
          </Button>
          <Button variant="outline" disabled={busy || !draft.canAsk} onClick={() => draft.ask("changes")}>
            Ask for changes
          </Button>
          <Button variant="outline" disabled={busy} onClick={() => post("discard")}>
            Discard
          </Button>
        </div>
      </CardContent>
    </Card>
  )
}
