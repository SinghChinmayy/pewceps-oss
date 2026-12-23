import { ChevronDownIcon } from "lucide-react"
import { useEffect, useState } from "react"
import { Outcome, useAction } from "@/components/actions"
import { ErrorAlert } from "@/components/common"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible"
import { Label } from "@/components/ui/label"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Skeleton } from "@/components/ui/skeleton"
import { Spinner } from "@/components/ui/spinner"
import { api, useApi, type Checkin, type CheckinCurrent } from "@/lib/api"
import { formatDay } from "@/lib/format"
import { MakePlanButton, type Draft } from "@/pages/MakePlan"

/** What turning it on sends, word for word. */
const WHAT_IS_SENT = "This sends your plan, how the week went, soreness and pain notes to Claude, made by Anthropic."

const FEWER_DAYS = "Your days a week changed. Make a new plan so it fits."

function Findings({ lines }: { lines: string[] }) {
  return (
    <Collapsible className="flex flex-col gap-2">
      <CollapsibleTrigger asChild>
        <Button variant="ghost" size="sm" className="group w-fit">
          How the week went
          <ChevronDownIcon data-icon="inline-end" className="group-data-[state=open]:rotate-180" />
        </Button>
      </CollapsibleTrigger>
      <CollapsibleContent>
        <ul aria-label="How the week went" className="flex list-disc flex-col gap-1 pl-5 text-sm text-muted-foreground">
          {lines.map((line, i) => (
            <li key={i} className="break-words">
              {line}
            </li>
          ))}
        </ul>
      </CollapsibleContent>
    </Collapsible>
  )
}

/** The changes to tick, with Apply and Keep. Mounted fresh for each check-in, so the ticks start again. */
function Changes({ current, busy, apply, keep }: { current: CheckinCurrent; busy: boolean; apply: (chosen: { option: string; choice?: string }[]) => void; keep: () => void }) {
  const [ticked, setTicked] = useState<Record<string, boolean>>(() => Object.fromEntries(current.changes.map((c) => [c.id, true])))
  const [swaps, setSwaps] = useState<Record<string, string>>(() => Object.fromEntries(current.changes.flatMap((c) => (c.choice ? [[c.id, c.choice]] : []))))
  const chosen = current.changes.filter((c) => ticked[c.id])
  return (
    <>
      <ul aria-label="Changes" className="flex flex-col gap-3">
        {current.changes.map((c) => (
          <li key={c.id} className="flex items-start gap-3">
            <input
              id={`change-${c.id}`}
              type="checkbox"
              className="mt-1 size-4 shrink-0 accent-primary"
              checked={!!ticked[c.id]}
              disabled={busy}
              onChange={() => setTicked((t) => ({ ...t, [c.id]: !t[c.id] }))}
            />
            <div className="flex min-w-0 flex-1 flex-col gap-1 text-sm">
              <Label htmlFor={`change-${c.id}`} className="font-medium break-words">
                {c.title}
              </Label>
              {c.choices && (
                <NativeSelect
                  size="sm"
                  className="max-w-full"
                  aria-label={`Exercise to use: ${c.title}`}
                  value={swaps[c.id]}
                  disabled={busy}
                  onChange={(e) => setSwaps((s) => ({ ...s, [c.id]: e.target.value }))}
                >
                  {c.choices.map((o) => (
                    <NativeSelectOption key={o.id} value={o.id}>
                      {o.title}
                    </NativeSelectOption>
                  ))}
                </NativeSelect>
              )}
              <span className="break-words text-muted-foreground">{c.why}</span>
              <span className="break-words text-xs text-muted-foreground">{c.reason}</span>
            </div>
          </li>
        ))}
      </ul>
      {current.startsOn && <p className="text-sm text-muted-foreground">{`Starts Monday, ${formatDay(current.startsOn, false)}.`}</p>}
      <div className="flex flex-wrap gap-2">
        <Button size="sm" disabled={busy || chosen.length === 0} onClick={() => apply(chosen.map((c) => ({ option: c.id, ...(c.choices ? { choice: swaps[c.id] } : {}) })))}>
          {`Apply ${chosen.length} ${chosen.length === 1 ? "change" : "changes"}`}
        </Button>
        <Button size="sm" variant="outline" disabled={busy} onClick={keep}>
          Keep the plan
        </Button>
      </div>
    </>
  )
}

/** When the next check-in comes. `week` is the Monday it is about. */
function nextText(week: string | null) {
  if (!week) return "No check-in is coming up, because your plan has ended or has not started."
  if (week > new Date().toLocaleDateString("en-CA")) return "Your next check-in comes at the end of next week."
  return "Your next check-in comes after your last workout this week, or on Sunday evening."
}

/**
 * The weekly check-in: off until the person turns it on. Pewceps looks at the week, the AI helper picks from the changes it
 * allows, and nothing changes until the person ticks them. Checked every 3 seconds while it is being written, else every 30.
 */
export function WeeklyCheckin({ draft, onApplied }: { draft: Draft; onApplied: () => void }) {
  const [waiting, setWaiting] = useState(false)
  const { data, error, reload } = useApi<Checkin>("/workouts/checkin", waiting ? 3_000 : 30_000)
  const action = useAction(reload)
  useEffect(() => setWaiting(data?.current?.status === "waiting"), [data])

  if (error && !data) return <ErrorAlert message={error} retry={reload} />
  if (!data) return <Skeleton className="h-24" />
  if (!data.hasPlan) return null
  const busy = !!action.busy
  const { current } = data
  const send = (name: string, then?: () => void) =>
    action.run(name, async () => {
      await api(`/workouts/checkin/${name}`, "POST")
      then?.()
    })
  const decide = (what: "apply" | "keep", body?: unknown, message?: string) =>
    action.run(what, async () => {
      await api(`/workouts/checkin/${current!.week}/${what}`, "POST", body)
      if (what === "apply") onApplied()
      return message
    })

  const intro = (
    <>
      {!data.enabled && !current && (
        <>
          <p className="text-sm">At the end of each training week Pewceps looks at how it went and suggests changes for the next one. You choose what to use.</p>
          <p className="text-sm text-muted-foreground">{WHAT_IS_SENT}</p>
        </>
      )}
      {data.enabled && !current && <p className="text-sm">{nextText(data.next)}</p>}
    </>
  )

  let body = null
  if (current?.status === "waiting") {
    body = (
      <div className="flex items-center gap-2 text-sm" role="status">
        {data.helperOnline && <Spinner role="presentation" aria-hidden />}
        <span>{data.helperOnline ? "Looking at your week." : "Waiting for the AI helper on your Mac."}</span>
      </div>
    )
  } else if (current?.status === "failed") {
    body = (
      <>
        <p className="text-sm" role="status">
          {current.error}
        </p>
        <div className="flex flex-wrap gap-2">
          <Button size="sm" disabled={busy} onClick={() => send("retry")}>
            Try again
          </Button>
          <Button size="sm" variant="outline" disabled={busy} onClick={() => decide("keep")}>
            Keep the plan
          </Button>
        </div>
      </>
    )
  } else if (current) {
    body = (
      <>
        <p className="text-sm" role="status">
          {current.summary}
        </p>
        <Findings lines={current.findings} />
        {current.changes.length > 0 ? (
          <Changes
            key={current.week}
            current={current}
            busy={busy}
            apply={(chosen) => decide("apply", { chosen }, current.changes.some((c) => c.kind === "fewer_days" && chosen.some((x) => x.option === c.id)) ? FEWER_DAYS : undefined)}
            keep={() => decide("keep")}
          />
        ) : (
          <div className="flex flex-wrap gap-2">
            {current.finished && <MakePlanButton draft={draft} label="Make a new plan" />}
            <Button size="sm" variant={current.finished ? "outline" : "default"} disabled={busy} onClick={() => decide("keep")}>
              Done
            </Button>
          </div>
        )}
      </>
    )
  }

  return (
    <Card size="sm" role="region" aria-label="Weekly check-in">
      <CardHeader>
        <CardTitle>Weekly check-in</CardTitle>
        {current?.status === "ready" && <CardDescription>{`The week of ${formatDay(current.week, false)}`}</CardDescription>}
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        {error && <ErrorAlert message={error} retry={reload} />}
        {intro}
        {body}
        {data.last && !current && <p className="text-sm text-muted-foreground">{data.last.text}</p>}
        <div aria-live="polite">
          <Outcome error={action.error} message={action.message} />
        </div>
        <div className="flex flex-wrap gap-2">
          {!data.enabled && (
            <Button size="sm" disabled={busy} onClick={() => send("enable")}>
              Turn on
            </Button>
          )}
          {data.enabled && data.canStartNow && !current && (
            <Button size="sm" variant="outline" disabled={busy} onClick={() => send("now")}>
              Check in now
            </Button>
          )}
          {data.enabled && (
            <Button size="sm" variant="ghost" disabled={busy} onClick={() => send("disable")}>
              Turn off
            </Button>
          )}
        </div>
      </CardContent>
    </Card>
  )
}
