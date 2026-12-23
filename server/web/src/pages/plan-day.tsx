import { CircleCheckIcon, MinusIcon, MoveRightIcon, TrendingDownIcon, TrendingUpIcon } from "lucide-react"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table"
import type { DoneSet, ExerciseProgress, ExerciseResult, FittedExercise, PainAdjustment, PlanTarget, TargetChange, WorkoutPlan } from "@/lib/api"
import { formatDay } from "@/lib/format"

/** How a plan day is drawn: its exercises with targets, results, and the changes made to them. Shared by the Planner and the plan draft. */

export type Exercise = WorkoutPlan["days"][number]["exercises"][number]

export const WEEKDAYS: Record<string, string> = {
  mon: "Monday",
  tue: "Tuesday",
  wed: "Wednesday",
  thu: "Thursday",
  fri: "Friday",
  sat: "Saturday",
  sun: "Sunday",
}

const time = (s: number) => (s < 60 ? `${s} s` : s % 60 ? `${Math.floor(s / 60)} min ${s % 60} s` : `${s / 60} min`)

function target(e: Exercise) {
  const amount = e.duration_s != null ? time(e.duration_s) : e.reps_min === e.reps_max ? `${e.reps_min}` : `${e.reps_min}–${e.reps_max}`
  return [`${e.sets} × ${amount}`, e.weight_kg != null && `${e.weight_kg} kg`, e.rpe != null && `RPE ${e.rpe}`].filter(Boolean).map((part) => String(part).replaceAll(" ", "\u00a0")).join(" · ")
}

const extras = (e: Exercise) =>
  [e.warmup_sets ? `${e.warmup_sets} warm-up ${e.warmup_sets === 1 ? "set" : "sets"}` : null, e.rest_s ? `Rest ${time(e.rest_s)}` : null, e.note]
    .filter(Boolean)
    .join(" · ")

/** Each result as words and an icon, so it never depends on colour. */
const RESULTS: Record<ExerciseResult, { label: string; icon: typeof CircleCheckIcon }> = {
  beat: { label: "Beat target", icon: TrendingUpIcon },
  met: { label: "On target", icon: CircleCheckIcon },
  below: { label: "Below target", icon: TrendingDownIcon },
  skipped: { label: "Skipped", icon: MinusIcon },
}

const PAIN_BADGES: Record<PainAdjustment["kind"], string> = { lighter: "Lighter", swap: "Swapped", leave_out: "Left out", comeback: "First time back" }

const nbsp = (text: string) => text.replaceAll(" ", "\u00a0")

function setText(s: DoneSet) {
  if (s.durationS != null) return nbsp(`${time(s.durationS)}${s.weightKg != null ? ` · ${s.weightKg} kg` : ""}`)
  return nbsp(s.weightKg != null ? `${s.reps ?? 0} × ${s.weightKg} kg` : `${s.reps ?? 0} reps`)
}

export const done = (sets: DoneSet[]) => (sets.length ? sets.map(setText).join(", ") : "no working sets")

export interface Row {
  exercise: Exercise
  /** The sets the week asks, when it is not the plan's (an easier week). */
  setsAsked?: number
  /** What is in force, when it can differ from the plan as written. */
  target?: PlanTarget
  /** Null until the day is done. */
  result: ExerciseResult | null
  sets: DoneSet[]
  change?: TargetChange | null
  undone?: TargetChange | null
  note?: string | null
  /** A change for this day after pain: what the person chose, or the first time back. */
  pain?: PainAdjustment | null
  /** Missed work that was moved into this day. */
  moved?: FittedExercise
  /** The day was made easier: what this exercise was before. `setsAsked` and `target` are the easier numbers. */
  eased?: ExerciseProgress["eased"]
}

export interface Actions {
  /** Id of the request in flight; every button waits for it, so nothing is sent twice. */
  busy: string
  undo: (id: string) => void
  redo: (id: string) => void
  /** Undo what was chosen after pain, or only its first time back. */
  undoPain: (adjustment: PainAdjustment) => void
}

/** "Easier weeks: 6", "Easier weeks: 4 and 8", "Easier weeks: 2, 4 and 6"; null when the plan has none. */
export function easierWeeks(plan: { easier_weeks?: number[] }): string | null {
  const weeks = plan.easier_weeks
  if (!weeks?.length) return null
  return `Easier weeks: ${weeks.length === 1 ? weeks[0] : `${weeks.slice(0, -1).join(", ")} and ${weeks[weeks.length - 1]}`}`
}

/** The exercise with a target's numbers in it. */
const inForce = (e: Exercise, t: PlanTarget | undefined): Exercise => (t ? { ...e, weight_kg: t.weight_kg, reps_min: t.reps_min, reps_max: t.reps_max, duration_s: t.duration_s } : e)

export function DayTable({ rows, actions }: { rows: Row[]; actions?: Actions }) {
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>Exercise</TableHead>
          <TableHead className="text-right">Target</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {rows.map(({ exercise, setsAsked, target: now, result, sets, change, undone, note, moved, pain, eased }, i) => {
          // An easier week asks fewer sets than the plan writes, at the same weight, reps and time.
          const asked = (x: Exercise): Exercise => (setsAsked === undefined ? x : { ...x, sets: setsAsked })
          const planned = asked(inForce(exercise, now))
          // After pain: the numbers asked for that day, or no weight for a swap.
          const e: Exercise = pain?.prescription ? { ...planned, ...pain.prescription } : pain?.kind === "swap" ? { ...planned, weight_kg: undefined } : planned
          const r = result ? RESULTS[result] : null
          // A change that only moved the reps to aim for leaves the numbers as they were: say nothing about "was".
          const was = change && target(asked(inForce(exercise, change.from))) !== target(e) ? target(asked(inForce(exercise, change.from))) : null
          const aim = !result && now?.reps_goal !== undefined && now.reps_min !== undefined && now.reps_goal > now.reps_min ? now.reps_goal : null
          return (
            <TableRow key={i}>
              <TableCell className="align-top whitespace-normal">
                <div className="font-medium">{e.name}</div>
                <div className="text-muted-foreground">{extras(e)}</div>
                {moved && (
                  <Badge variant="secondary" className="mt-1">
                    <MoveRightIcon />
                    {`Moved from ${moved.fromDay.weekday ? WEEKDAYS[moved.fromDay.weekday] : moved.fromDay.name}`}
                  </Badge>
                )}
                {r && (
                  <Badge variant="outline" className="mt-1">
                    <r.icon />
                    {r.label}
                  </Badge>
                )}
                {pain && (
                  <div className="mt-1 flex flex-col items-start gap-1 text-sm">
                    <Badge variant="secondary">{pain.kind === "comeback" && pain.open ? "Lighter" : PAIN_BADGES[pain.kind]}</Badge>
                    {pain.replacement && <span className="font-medium">{`Do ${pain.replacement.name} instead`}</span>}
                    {pain.prescription && <span>{`Was ${target(planned)}`}</span>}
                    <span className="text-muted-foreground">{`${pain.reason}.`}</span>
                    {actions && (
                      <Button variant="outline" size="sm" disabled={!!actions.busy} aria-label={`Undo pain change to ${e.name}`} onClick={() => actions.undoPain(pain)}>
                        Undo
                      </Button>
                    )}
                  </div>
                )}
                {eased && (
                  <div className="mt-1 flex flex-col items-start gap-1 text-sm">
                    <Badge variant="secondary">{r ? "Made easier" : "Easier today"}</Badge>
                    <span>{`Was ${target({ ...inForce(exercise, eased.target), sets: eased.sets })}`}</span>
                  </div>
                )}
                {aim !== null && !pain && <div className="mt-1 text-sm font-medium">{`Aim for ${aim} reps`}</div>}
                {note && <div className="mt-1 text-sm text-muted-foreground">{note}</div>}
                {moved && actions && (
                  <div className="mt-1 flex flex-col items-start gap-1 text-sm">
                    <span className="text-muted-foreground">{moved.reason}</span>
                    <Button variant="outline" size="sm" disabled={!!actions.busy} aria-label={`Remove ${e.name} from this day`} onClick={() => actions.undo(moved.id)}>
                      Remove
                    </Button>
                  </div>
                )}
                {change && actions && !eased && (
                  <div className="mt-1 flex flex-col items-start gap-1 text-sm">
                    {was && <span>{`Was ${was}`}</span>}
                    <span className="text-muted-foreground">{change.reason}</span>
                    <Button variant="outline" size="sm" disabled={!!actions.busy} aria-label={`Undo change to ${e.name}`} onClick={() => actions.undo(change.id)}>
                      Undo
                    </Button>
                  </div>
                )}
                {undone && actions && (
                  <div className="mt-1 flex flex-col items-start gap-1 text-sm">
                    <span className="text-muted-foreground">{`You undid this change: ${undone.reason}`}</span>
                    <Button variant="outline" size="sm" disabled={!!actions.busy} aria-label={`Redo change to ${e.name}`} onClick={() => actions.redo(undone.id)}>
                      Redo
                    </Button>
                  </div>
                )}
              </TableCell>
              <TableCell className="min-w-28 text-right align-top whitespace-normal tabular-nums">
                <div>{pain?.kind === "leave_out" ? "Left out" : target(e)}</div>
                {r && <div className="text-muted-foreground">Did {done(sets)}</div>}
              </TableCell>
            </TableRow>
          )
        })}
      </TableBody>
    </Table>
  )
}

export const dayTitle = (day: { name: string; weekday?: string | null; date?: string | null }) =>
  day.weekday ? `${WEEKDAYS[day.weekday]}${day.date ? ` ${formatDay(day.date, false)}` : ""}: ${day.name}` : day.name
