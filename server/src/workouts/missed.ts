/**
 * Work that was planned this week but not done, fitted into the days that are left. Pure: the caller gives the week's
 * days with their targets, what was trained, and the person's limits. Nothing carries over into the next week.
 */
import { RULES, type Target } from './targets.js'
import { keyOf, type PlanExercise } from './sets.js'

export interface DayRef { index: number; name: string; weekday: string | null; date: string | null }
export interface MissedDay extends DayRef {
  status: 'done' | 'missed' | 'upcoming' | 'not_started'
  /** `sets` is what the week asks: the planned sets, or fewer in an easier week. */
  exercises: { planned: PlanExercise; sets: number; target: Target; skipped: boolean }[]
  /** The person made this day easier: it takes no more work than it has. */
  eased?: boolean
}
export interface Fitted {
  id: string
  exercise: PlanExercise
  /** The sets asked that week: fewer than `exercise.sets` in an easier week. */
  setsAsked: number
  target: Target
  fromDay: DayRef
  reason: string
}
export interface Dropped { id: string; exercise: PlanExercise; fromDay: DayRef; reason: string; removed: boolean }

export interface MissedInput {
  weekStart: string
  days: MissedDay[]
  /** Whether the exercise has a working set in any Hevy workout this week. */
  trained: (e: PlanExercise) => boolean
  /** Muscles to bring up, empty unless the preference applies. */
  priority: string[]
  musclesOf: (e: PlanExercise) => string[]
  sessionMinutes: number | null
  /** Ids of fitted exercises the person removed. */
  removed: ReadonlySet<string>
  /** `${day index}|${exercise key}` of work left out, swapped or made lighter after pain: never fitted in elsewhere. */
  excluded?: ReadonlySet<string>
}

const NAMES: Record<string, string> = { mon: 'Monday', tue: 'Tuesday', wed: 'Wednesday', thu: 'Thursday', fri: 'Friday', sat: 'Saturday', sun: 'Sunday' }
const onDay = (d: DayRef) => (d.weekday ? ` on ${NAMES[d.weekday]}` : '')

/** About how long an exercise takes, in seconds: its sets (`sets`, as asked that week) with rest, and its warm-up sets. */
export function seconds(e: PlanExercise, target: Target, sets: number = e.sets): number {
  const m = RULES.missedWork
  return sets * ((e.rest_s ?? m.restS) + (target.duration_s ?? m.setS)) + (e.warmup_sets ?? 0) * m.warmupS
}

/** Date order, with the days that can be done any day of the week last. */
export const inOrder = (a: DayRef, b: DayRef) => (a.date ?? '9999').localeCompare(b.date ?? '9999') || a.index - b.index

export function fitMissed(input: MissedInput): { fitted: Map<number, Fitted[]>; dropped: Dropped[] } {
  const { days, weekStart } = input
  const upcoming = days.filter((d) => d.status === 'upcoming').sort(inOrder)
  const harder = upcoming.filter((d) => !d.eased)
  const remaining = new Set(upcoming.flatMap((d) => d.exercises.map((x) => keyOf(x.planned))))

  const candidates = days
    .flatMap((day) => day.exercises.map((x, position) => ({ day, x, position, key: keyOf(x.planned) })))
    .filter((c) => c.day.status === 'missed' || (c.day.status === 'done' && c.x.skipped))
    .filter((c) => !input.trained(c.x.planned) && !remaining.has(c.key) && !input.excluded?.has(`${c.day.index}|${c.key}`))
    .map((c) => ({ ...c, wanted: input.musclesOf(c.x.planned).some((m) => input.priority.includes(m)) ? 0 : 1 }))
    .sort((a, b) => a.wanted - b.wanted || a.position - b.position || inOrder(a.day, b.day))
    .filter((c, i, all) => all.findIndex((o) => o.key === c.key) === i)

  const m = RULES.missedWork
  const cap = input.sessionMinutes === null ? m.maxAdditionsWithoutSession : m.maxAdditionsPerDay
  const limit = input.sessionMinutes === null ? Infinity : input.sessionMinutes * 60
  const load = new Map(upcoming.map((d) => [d.index, d.exercises.reduce((sum, x) => sum + seconds(x.planned, x.target, x.sets), 0)]))
  const added = new Map(upcoming.map((d) => [d.index, 0]))
  const fitted = new Map<number, Fitted[]>()
  const dropped: Dropped[] = []

  for (const { day, x, key } of candidates) {
    const id = `fit-${weekStart}-${key}`
    const fromDay = { index: day.index, name: day.name, weekday: day.weekday, date: day.date }
    if (input.removed.has(id)) {
      dropped.push({ id, exercise: x.planned, fromDay, reason: 'You removed it.', removed: true })
      continue
    }
    const need = seconds(x.planned, x.target, x.sets)
    // Why a day cannot take it: it has its share of extras already, or the session would run over. An easier day takes none.
    const full = (d: DayRef) => (added.get(d.index)! >= cap ? 'cap' : load.get(d.index)! + need > limit ? 'time' : '')
    const open = harder.find((d) => full(d) === '')
    if (!open) {
      const why = harder.map(full)
      const reason = !upcoming.length
        ? 'There is no workout day left this week.'
        : !harder.length
          ? 'Today was made easier.'
          : why.includes('time')
            ? `It does not fit in the ${input.sessionMinutes}-minute sessions on the days left this week.`
            : 'The days left this week already have extra exercises.'
      dropped.push({ id, exercise: x.planned, fromDay, reason, removed: false })
      continue
    }
    load.set(open.index, load.get(open.index)! + need)
    added.set(open.index, added.get(open.index)! + 1)
    const why = day.status === 'missed' ? `You missed ${day.name}${onDay(day)}.` : `You skipped it in ${day.name}${onDay(day)}.`
    fitted.set(open.index, [...(fitted.get(open.index) ?? []), { id, exercise: x.planned, setsAsked: x.sets, target: x.target, fromDay, reason: `${why} It fits in here.` }])
  }
  return { fitted, dropped }
}
