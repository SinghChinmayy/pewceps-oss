import { ArrowRightIcon, ChevronDownIcon, ChevronLeftIcon, ChevronRightIcon, CircleCheckIcon, CircleDashedIcon, CircleXIcon, ClockIcon } from "lucide-react"
import { useEffect, useState } from "react"
import { Link } from "react-router"
import { Outcome, useAction } from "@/components/actions"
import { ErrorAlert, Nothing } from "@/components/common"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible"
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog"
import { Skeleton } from "@/components/ui/skeleton"
import { api, useApi, type DayStatus, type PainAdjustment, type PlannerData, type PlanVersion, type WeekProgress, type WorkoutRef } from "@/lib/api"
import { formatDay, formatStamp } from "@/lib/format"
import { HevyRoutineCard } from "@/pages/HevyRoutine"
import { DraftCard, MakePlanButton, MakePlanDialog, MissingNote, useDraft } from "@/pages/MakePlan"
import { PainSection } from "@/pages/PainCheck"
import { RecoveryCard } from "@/pages/Recovery"
import { WeeklyCheckin } from "@/pages/WeeklyCheckin"
import { DayTable, dayTitle, done, easierWeeks, type Actions, type Row } from "@/pages/plan-day"

const STATUSES: Record<DayStatus, { label: string; icon: typeof CircleCheckIcon; variant: "default" | "destructive" | "outline" | "secondary" }> = {
  done: { label: "Done", icon: CircleCheckIcon, variant: "default" },
  missed: { label: "Missed", icon: CircleXIcon, variant: "destructive" },
  upcoming: { label: "Upcoming", icon: ClockIcon, variant: "outline" },
  not_started: { label: "Not started", icon: CircleDashedIcon, variant: "secondary" },
}

const weeksOf = (n: number) => `${n} ${n === 1 ? "week" : "weeks"}`

const about = (v: PlanVersion) => [`Version ${v.version}`, weeksOf(v.plan.weeks), `Saved ${formatStamp(v.createdAt)}${v.author ? ` by ${v.author}` : ""}`].join(" · ")

function VersionDialog({ version, onClose, onRestored }: { version: PlanVersion; onClose: () => void; onRestored: () => void }) {
  const { busy, error, message, run } = useAction(() => {})
  const restore = () =>
    run("restore", async () => {
      await api("/workouts/plan/restore", "POST", { version: version.version })
      onRestored()
      onClose()
    })
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-h-[85svh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{version.plan.title}</DialogTitle>
          <DialogDescription>{about(version)}</DialogDescription>
        </DialogHeader>
        <p className="text-sm">{version.reason}</p>
        {version.plan.progression && <p className="text-sm text-muted-foreground">{version.plan.progression}</p>}
        {easierWeeks(version.plan) && <p className="text-sm text-muted-foreground">{easierWeeks(version.plan)}</p>}
        {version.plan.days.map((day, i) => (
          <section key={i} className="flex flex-col gap-1">
            <h3 className="font-medium">{dayTitle(day)}</h3>
            <DayTable rows={day.exercises.map((exercise) => ({ exercise, result: null, sets: [] }))} />
          </section>
        ))}
        <Outcome error={error} message={message} />
        <Button onClick={restore} disabled={!!busy}>
          Go back to this version
        </Button>
      </DialogContent>
    </Dialog>
  )
}

const when = (w: WorkoutRef) => `${formatDay(w.day, false)}, ${w.start.slice(11)}`

function weekName(p: WeekProgress) {
  if (p.ended) return `After the plan's last week (${weeksOf(p.weeks!)})`
  if (p.week === null) return `The plan starts ${formatDay(p.startsOn!, false)}`
  return `Week ${p.week} of ${p.weeks}`
}

const counts = (p: WeekProgress) => (p.planned === 0 ? "No workouts planned this week" : `${p.done} of ${p.planned} ${p.planned === 1 ? "workout" : "workouts"} done`)

/** One week of the plan: the days with how each went, and workouts that were not part of the plan. */
function Week({ current, tick, onPainChanged }: { current: PlanVersion; tick: number; onPainChanged: () => void }) {
  // null is this week. Other weeks are named by their Monday, taken from the week on screen.
  const [week, setWeek] = useState<string | null>(null)
  const { data: p, error, reload } = useApi<WeekProgress>(week ? `/workouts/progress?week=${week}` : "/workouts/progress", 30_000)
  const action = useAction(reload)
  // A choice made in the pain section changes the days shown here.
  useEffect(() => {
    if (tick) reload()
  }, [tick, reload])
  // Undo, redo and remove are one request each, always about the plan version shown, and only one at a time.
  const send = (kind: "undo" | "redo", id: string) =>
    action.run(id, async () => {
      await api(`/workouts/changes/${kind}`, "POST", { version: p!.version, change_id: id })
    })
  const undoPain = (a: PainAdjustment) =>
    action.run(`pain-${a.choiceId}`, async () => {
      await api(`/workouts/pain/choices/${a.choiceId}/undo`, "POST", { part: a.kind === "comeback" ? "comeback" : "choice" })
      onPainChanged()
    })
  const actions: Actions = { busy: action.busy, undo: (id) => send("undo", id), redo: (id) => send("redo", id), undoPain }
  const step = (days: number) => p && setWeek(addDays(p.from, days))
  // While another week loads there is no data, so the buttons are off and a quick second click cannot skip a week.
  const first = !p || p.week === null || p.week <= 1
  const last = !p || p.ended || (p.week !== null && p.week >= p.weeks!)

  return (
    <>
      <Card size="sm">
        <CardContent className="flex flex-col gap-3">
          <div className="flex items-center justify-between gap-2">
            <Button variant="outline" size="sm" disabled={first} onClick={() => step(-7)}>
              <ChevronLeftIcon data-icon="inline-start" />
              Previous
            </Button>
            <div className="min-w-0 flex-1 text-center text-sm">
              <div className="font-medium">{p ? `${formatDay(p.from, false)} – ${formatDay(p.to, false)}` : "Loading week"}</div>
              {p && <div className="text-muted-foreground">{weekName(p)}</div>}
            </div>
            <Button variant="outline" size="sm" disabled={last} onClick={() => step(7)}>
              Next
              <ChevronRightIcon data-icon="inline-end" />
            </Button>
          </div>
          <div className="flex items-center justify-between gap-2 text-sm">
            <span role="status">{p && counts(p)}</span>
            {week !== null && (
              <Button variant="ghost" size="sm" onClick={() => setWeek(null)}>
                This week
              </Button>
            )}
          </div>
        </CardContent>
      </Card>
      {error && <ErrorAlert message={error} retry={reload} />}
      <Outcome error={action.error} message={action.message} />
      {!p && !error && <Skeleton className="h-60" />}
      {p?.next && p.next.week !== p.from && (
        <Card size="sm">
          <CardContent className="flex flex-wrap items-center justify-between gap-2 text-sm">
            <span>{`Next workout: ${p.next.name}, ${p.next.date ? formatDay(p.next.date, false) : `any day in the week of ${formatDay(p.next.week, false)}`}`}</span>
            <Button variant="outline" size="sm" onClick={() => setWeek(p.next!.week === mondayOf(p.today) ? null : p.next!.week)}>
              Go to that week
            </Button>
          </CardContent>
        </Card>
      )}
      {p?.easier && <p className="text-sm">Easier week: fewer sets, same weights.</p>}
      {p && p.version !== current.version && p.version !== null && (
        <p className="text-sm text-muted-foreground">
          Showing version {p.version}, the plan in force that week{p.savedAt ? ` (saved ${formatStamp(p.savedAt)})` : ""}.
        </p>
      )}
      {p?.days.map((day) => {
        const status = STATUSES[day.status]
        return (
          <Card key={day.index} size="sm">
            <CardHeader>
              <CardTitle>{dayTitle(day)}</CardTitle>
              <CardDescription className="flex flex-wrap items-center gap-x-2 gap-y-1">
                <Badge variant={status.variant}>
                  <status.icon />
                  {status.label}
                </Badge>
                {p.next?.week === p.from && p.next.index === day.index && (
                  <Badge variant="secondary">
                    <ArrowRightIcon />
                    Next workout
                  </Badge>
                )}
                {day.workout && <span>{day.workout.title ? `${day.workout.title}, ` : ""}{when(day.workout)}</span>}
              </CardDescription>
            </CardHeader>
            <CardContent className="flex flex-col gap-2">
              <DayTable rows={[...day.exercises, ...day.fitted.map((f): Row => ({ exercise: f.exercise, setsAsked: f.setsAsked, target: f.target, result: null, sets: [], moved: f }))]} actions={actions} />
              {day.added.length > 0 && (
                <div className="text-sm">
                  <div className="font-medium">Also did</div>
                  <ul className="text-muted-foreground">
                    {day.added.map((a, i) => (
                      <li key={i}>
                        {a.name}: {done(a.sets)}
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </CardContent>
          </Card>
        )
      })}
      {p && p.dropped.length > 0 && (
        <Card size="sm">
          <CardHeader>
            <CardTitle>Left out this week</CardTitle>
            <CardDescription>These were missed and are not in the days left. They do not carry over to next week.</CardDescription>
          </CardHeader>
          <CardContent>
            <ul className="flex flex-col gap-3 text-sm">
              {p.dropped.map((d) => (
                <li key={d.id} className="flex flex-wrap items-start justify-between gap-2">
                  <div className="min-w-0 flex-1">
                    <div className="font-medium">{d.exercise.name}</div>
                    <div className="text-muted-foreground">{d.reason}</div>
                  </div>
                  {d.removed && (
                    <Button variant="outline" size="sm" disabled={!!action.busy} aria-label={`Put back ${d.exercise.name}`} onClick={() => actions.redo(d.id)}>
                      Put back
                    </Button>
                  )}
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}
      {p && p.extras.length > 0 && (
        <Card size="sm">
          <CardHeader>
            <CardTitle>Other workouts this week</CardTitle>
            <CardDescription>These did not match a day of the plan.</CardDescription>
          </CardHeader>
          <CardContent>
            <ul className="flex flex-col gap-1 text-sm">
              {p.extras.map((w) => (
                <li key={`${w.sourceId}-${w.id}`}>
                  {w.title ?? "Workout"} <span className="text-muted-foreground">· {when(w)}</span>
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}
    </>
  )
}

/** Today's date on this device, as a calendar day (YYYY-MM-DD). */
const localDay = () => new Date().toLocaleDateString("en-CA")

/** The Monday of the week a calendar day is in. */
const mondayOf = (day: string) => addDays(day, -((new Date(`${day}T00:00:00Z`).getUTCDay() + 6) % 7))

/** The date a number of days from a calendar day (a plain date, so UTC keeps it from shifting). */
function addDays(day: string, n: number) {
  const d = new Date(`${day}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + n)
  return d.toISOString().slice(0, 10)
}

export function WorkoutPlanner({ openPreferences }: { openPreferences: () => void }) {
  const { data, error, loading, reload } = useApi<PlannerData>("/workouts/plan", 30_000)
  const [open, setOpen] = useState<PlanVersion | null>(null)
  // Each half asks the other to reload when something it shows has changed.
  const [painTick, setPainTick] = useState(0)
  const [weekTick, setWeekTick] = useState(0)
  // Using a draft makes a new plan version: the plan, the week and the routine all change.
  const draft = useDraft(() => {
    reload()
    setWeekTick((t) => t + 1)
  })
  const [current, ...earlier] = data?.versions ?? []
  const type = current && data?.planTypes[current.plan.plan_type]

  return (
    <div className="flex flex-col gap-4">
      {error && <ErrorAlert message={error} retry={reload} />}
      {loading && <Skeleton className="h-80" />}
      {data && data.suggestionCount > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border bg-muted/40 p-3 text-sm">
          <span>{data.suggestionCount === 1 ? "1 suggested change to your preferences" : `${data.suggestionCount} suggested changes to your preferences`}</span>
          <Button size="sm" variant="outline" onClick={openPreferences}>
            Review suggestions
          </Button>
        </div>
      )}
      {draft.error && !error && <ErrorAlert message={draft.error} retry={draft.reload} />}
      {data && <DraftCard draft={draft} planTypes={data.planTypes} hasPlan={!!current} />}
      {data && !current && (
        <Nothing
          title="No plan yet"
          text="Pewceps can write one from your preferences and your training history. Or ask your connected AI assistant to make one. The plan appears here."
        >
          <div className="flex flex-col items-center gap-2">
            <div className="flex flex-wrap justify-center gap-2">
              <MakePlanButton draft={draft} label="Make my plan" />
              <Button variant="outline" onClick={openPreferences}>
                Open preferences
              </Button>
              <Button asChild variant="outline">
                <Link to="/settings?tab=ai">Connect an assistant</Link>
              </Button>
            </div>
            <MissingNote draft={draft} openPreferences={openPreferences} />
          </div>
        </Nothing>
      )}
      {data && current && (
        <>
          <PainSection tick={painTick} onChanged={() => setWeekTick((t) => t + 1)} />
          {/* An applied check-in makes a new plan version (or changes a preference): the plan, the week and the routine all change. */}
          <WeeklyCheckin
            draft={draft}
            onApplied={() => {
              reload()
              setWeekTick((t) => t + 1)
            }}
          />
          {(data.preferencesChanged || data.mismatches.length > 0) && (
            <Alert>
              <AlertTitle>This plan may need an update</AlertTitle>
              <AlertDescription>
                {data.preferencesChanged && <p>Your preferences changed after it was written.</p>}
                {data.mismatches.map((m) => (
                  <p key={m}>{m}</p>
                ))}
                <p>Ask your AI assistant to update it.</p>
                <div className="mt-2">
                  <MakePlanButton draft={draft} label="Make a new plan" variant="outline" />
                </div>
              </AlertDescription>
            </Alert>
          )}
          <Card>
            <CardHeader>
              <CardTitle>{current.plan.title}</CardTitle>
              <CardDescription>{about(current)}</CardDescription>
            </CardHeader>
            <CardContent className="flex flex-col gap-2 text-sm">
              {type && (
                <p>
                  <span className="font-medium">{type.label}.</span> <span className="text-muted-foreground">{type.description}</span>
                </p>
              )}
              <p>{current.reason}</p>
              {current.plan.progression && <p className="text-muted-foreground">{current.plan.progression}</p>}
              {easierWeeks(current.plan) && <p className="text-muted-foreground">{easierWeeks(current.plan)}</p>}
              <p className="text-muted-foreground">Starts {formatDay(current.plan.starts_on, false)}.</p>
              {current.fromWeek && current.fromWeek > localDay() && (
                <p className="text-muted-foreground">{`These changes start Monday, ${formatDay(current.fromWeek, false)}. This week keeps the version before it.`}</p>
              )}
              <div className="flex flex-col items-start gap-2">
                <MakePlanButton draft={draft} label="Make a new plan" variant="outline" />
                <MissingNote draft={draft} openPreferences={openPreferences} />
              </div>
            </CardContent>
          </Card>
          <HevyRoutineCard tick={painTick + weekTick} />
          {/* An answer changes today's workout: the week, the routine and the pain section all read it. */}
          <RecoveryCard
            tick={weekTick}
            onAnswered={() => {
              setWeekTick((t) => t + 1)
              setPainTick((t) => t + 1)
            }}
          />
          <Week key={current.version} current={current} tick={weekTick} onPainChanged={() => setPainTick((t) => t + 1)} />
          {earlier.length > 0 && (
            <Collapsible className="flex flex-col gap-3">
              <CollapsibleTrigger asChild>
                <Button variant="outline" className="group justify-between">
                  Earlier versions
                  <ChevronDownIcon data-icon="inline-end" className="group-data-[state=open]:rotate-180" />
                </Button>
              </CollapsibleTrigger>
              <CollapsibleContent>
                <ul className="flex flex-col divide-y">
                  {earlier.map((v) => (
                    <li key={v.version} className="flex items-center justify-between gap-3 py-3">
                      <div className="flex min-w-0 flex-col gap-1 text-sm">
                        <span>{v.reason}</span>
                        <span className="text-muted-foreground">{about(v)}</span>
                      </div>
                      <Button variant="outline" size="sm" aria-label={`View version ${v.version}`} onClick={() => setOpen(v)}>
                        View
                      </Button>
                    </li>
                  ))}
                </ul>
              </CollapsibleContent>
            </Collapsible>
          )}
        </>
      )}
      {open && <VersionDialog version={open} onClose={() => setOpen(null)} onRestored={reload} />}
      <MakePlanDialog draft={draft} />
    </div>
  )
}
