import { useCallback, useEffect, useState } from "react"

export type DataType = "weight" | "steps" | "sleep" | "workouts" | "measurements" | "heart_rate"
export interface Source {
  id: number
  provider: string
  app: string
  name: string
  color: number
  globalEnabled: boolean
}
export interface RankedSource extends Source {
  enabled: boolean
  on: boolean
}
export interface Point {
  day: string
  sourceId: number
  value: number
  deep?: number | null
  light?: number | null
  rem?: number | null
  awake?: number | null
}
export interface TypeData {
  type: DataType
  metric: string | null
  metrics: string[]
  from: string
  to: string
  timeZone: string
  sources: (RankedSource & { count: number; first: string | null; last: string | null })[]
  points: Point[]
}
export interface HomeData {
  today: string
  cards: {
    type: DataType
    hasData: boolean
    latest: { value: number | null; day: string; title: string | null; metric: string | null; source: Source } | null
    trend: { day: string; value: number }[]
  }[]
}
export interface HeartStats {
  min: number
  avg: number
  max: number
}
export interface HeartDay {
  day: string
  today: string
  first: string | null
  timeZone: string
  start: number
  end: number
  bucketMs: number
  sources: (RankedSource & { stats: HeartStats | null })[]
  points: (HeartStats & { t: number; sourceId: number })[]
}
export interface Row {
  day: string
  sourceId: number
  id?: string
  value?: number
  at?: string | null
  end?: string
  nap?: boolean
  title?: string | null
  kind?: string | null
  durationS?: number | null
  calories?: number | null
  distanceM?: number | null
  avgHr?: number | null
  metrics?: Record<string, number>
}
export interface SyncRow {
  type: DataType
  provider: "openwearables" | "hevy"
  lastSuccess: string | null
  lastError: string | null
  count: number
}
export interface State {
  openwearables: { baseUrl: string; userId: string; userName: string } | null
  hevy: { hasKey: true } | null
  /** Sharing confirmed package labels with Open Food Facts; the password never comes back. */
  off: { hasAccount: boolean; userId: string | null; enabled: boolean; termsAccepted: boolean; paused: boolean; counts: Record<string, number> }
  timeZone: string
  syncing: boolean
  sync: SyncRow[]
  sources: Source[]
  preferences: Record<DataType, RankedSource[]>
}
export interface OffContribution {
  id: number
  name: string
  barcode: string
  status: "queued" | "sending" | "sent" | "unchanged" | "conflict" | "failed" | "cancelled"
  error: string | null
  updated: string
}
export interface WorkoutDetail {
  title: string | null
  at: string
  durationS: number | null
  description: string | null
  exercises: {
    title: string
    supersetId: number | null
    notes: string | null
    sets: {
      type: string
      weightKg: number | null
      reps: number | null
      distanceM: number | null
      durationS: number | null
      rpe: number | null
      custom: number | null
    }[]
  }[]
}

export type PreferenceValue = string | number | boolean | string[]
export interface PreferenceField {
  key: string
  label: string
  type: "single" | "multi" | "number" | "text" | "date" | "toggle"
  options?: [value: string, label: string][]
  unit?: string
  min?: number
  max?: number
  help?: string
  required?: boolean
  default?: PreferenceValue
  /** Shown only when the answer to `key` is one of `in`. A list means any of them. */
  showIf?: PreferenceCondition | PreferenceCondition[]
}
export interface PreferenceCondition {
  key: string
  in: PreferenceValue[]
}
/** The plan type the preferences give right now. type is null while goal or experience is missing; the reason says which. */
export interface PlanTypePick {
  type: PlanTypeId | null
  label: string | null
  description: string | null
  reason: string
  chosenBy: "app" | "person" | null
}
/** A change an assistant suggested. Reason and author are the assistant's own words: show them as plain text only. */
export interface PreferenceSuggestion {
  id: number
  key: string
  label: string
  /** What is in force now, in words (and as stored; null when not set). */
  current: { text: string; value: PreferenceValue | null }
  proposed: { text: string; value: PreferenceValue | null }
  reason: string
  author: string | null
  /** ISO time */
  created: string
}
export interface WorkoutPreferences {
  sections: { title: string; fields: PreferenceField[] }[]
  answers: Record<string, PreferenceValue>
  planType: PlanTypePick
  suggestions: PreferenceSuggestion[]
}
export type PlanTypeId = "beginner" | "steady" | "build_up" | "heavy_light" | "blocks"
export interface PlanExercise {
  name: string
  exercise_id?: string
  warmup_sets?: number
  sets: number
  reps_min?: number
  reps_max?: number
  duration_s?: number
  weight_kg?: number
  rpe?: number
  rest_s?: number
  note?: string
}
export interface WorkoutPlan {
  title: string
  plan_type: PlanTypeId
  starts_on: string
  weeks: number
  progression?: string
  /** Weeks of the plan (1 is the first) that are easier: fewer sets at the same weights. Pewceps lowers the sets itself. */
  easier_weeks?: number[]
  days: {
    name: string
    weekday?: string
    exercises: PlanExercise[]
  }[]
}
export interface PlanVersion {
  version: number
  plan: WorkoutPlan
  reason: string
  /** The assistant that wrote it; null when the person went back to an earlier version. */
  author: string | null
  createdAt: string
  /** The Monday this version takes over from the one before; null when it is in force at once. */
  fromWeek: string | null
}
export interface PlannerData {
  /** Newest first; the first one is the current plan. */
  versions: PlanVersion[]
  mismatches: string[]
  preferencesChanged: boolean
  /** Suggested changes to the preferences waiting for the person. */
  suggestionCount: number
  planTypes: Record<PlanTypeId, { label: string; description: string }>
}

/** The newest plan draft (GET /workouts/draft). Pewceps writes it with the AI helper on the Mac; nothing is the plan until it is used. */
export interface DraftJob {
  id: string
  status: "waiting" | "running" | "ready" | "failed"
  /** 2 when the first try had problems and is being written again. */
  attempt: number
  note: string
  createdAt: string
  error: string | null
  /** Set when ready. The start date is chosen when it is used. */
  plan: Omit<WorkoutPlan, "starts_on"> | null
  reason: string | null
  notes: string[]
  /** Where the draft departs from the preferences now. */
  mismatches: string[]
}
export interface PlanDraft {
  helperOnline: boolean
  /** Required preferences that are not set yet. */
  missing: string[]
  job: DraftJob | null
}

/** A change the person can tick in a goal suggestion. Pairs: `with` joins a row to another (the target weight to the direction), `needs` makes it count only with that one. */
export interface GoalProposal {
  field: string
  label: string
  /** In words. */
  now: string
  proposed: string
  value: PreferenceValue
  /** Why, from Pewceps' own numbers (the muscle mode). */
  reason?: string
  with?: string
  needs?: string
}
export interface GoalJob {
  id: string
  status: "waiting" | "running" | "ready" | "failed"
  /** 2 when the first try had problems and is being written again. */
  attempt: number
  note: string
  createdAt: string
  error: string | null
  direction: "lose" | "gain" | "hold" | null
  why: string | null
  /** Things to know, such as that there is no weight or no height. */
  notes: string[]
  /** An answer it was based on changed: it no longer fits. */
  stale: boolean
  proposals: GoalProposal[]
}
/** The newest goal suggestion (GET /workouts/goals). Nothing is saved until the person ticks it and accepts. */
export interface GoalsView {
  helperOnline: boolean
  canAsk: boolean
  /** Why it cannot be asked for, when it cannot. */
  reason: string | null
  weight: { kg: number; date: string } | null
  job: GoalJob | null
}

/** One change of a weekly check-in: what code allows, and why the AI picked it. */
export interface CheckinChange {
  id: string
  kind: "add_set" | "remove_set" | "swap" | "more_reps" | "easier_week" | "fewer_days"
  /** In plain words. A swap ends with "for": the exercise comes from `choices`. */
  title: string
  /** Why, by code, with the real numbers. */
  why: string
  /** Why, by the AI. */
  reason: string
  choices: { id: string; title: string }[] | null
  /** The exercise the AI chose for a swap. */
  choice: string | null
}
export interface CheckinCurrent {
  /** The Monday of the week it is about. */
  week: string
  status: "waiting" | "ready" | "failed"
  /** The plan's last week was checked: no changes, make a new plan. */
  finished: boolean
  error: string | null
  summary: string | null
  findings: string[]
  /** The AI's picks, when ready. */
  changes: CheckinChange[]
  /** The Monday the changes would start. */
  startsOn: string | null
}
/** GET /workouts/checkin: the weekly check-in. Off until the person turns it on. */
export interface Checkin {
  enabled: boolean
  hasPlan: boolean
  helperOnline: boolean
  next: string | null
  canStartNow: boolean
  current: CheckinCurrent | null
  /** The last decided one of the past 7 days, as one line. */
  last: { week: string; status: "applied" | "kept"; text: string } | null
}

export type DayStatus = "done" | "missed" | "upcoming" | "not_started"
export type ExerciseResult = "beat" | "met" | "below" | "skipped"
export interface DoneSet {
  type: string
  weightKg: number | null
  reps: number | null
  durationS: number | null
}
export interface WorkoutRef {
  sourceId: number
  id: string
  title: string | null
  day: string
  /** Local YYYY-MM-DD HH:MM */
  start: string
}
/** A target in numbers; what is missing does not apply. */
export interface PlanTarget {
  weight_kg?: number
  reps_min?: number
  reps_max?: number
  duration_s?: number
  /** The reps to aim for within the range. */
  reps_goal?: number
}
/** A change of target made by the rules after a workout, which the person can undo. */
export interface TargetChange {
  id: string
  exercise: string
  from: PlanTarget
  to: PlanTarget
  /** One sentence with the real numbers. */
  reason: string
  workout: WorkoutRef
  undone: boolean
}
export interface DayRef {
  index: number
  name: string
  weekday: string | null
  date: string | null
}
/** Work missed earlier this week that was moved into an upcoming day. */
export interface FittedExercise {
  id: string
  exercise: PlanExercise
  /** The sets that week asks: fewer than the plan writes in an easier week. */
  setsAsked: number
  target: PlanTarget
  fromDay: DayRef
  reason: string
}
/** Missed work that did not fit, or that the person removed. */
export interface DroppedExercise {
  id: string
  exercise: PlanExercise
  fromDay: DayRef
  reason: string
  removed: boolean
}
export interface ExerciseProgress {
  /** As the plan writes it. */
  exercise: PlanExercise
  /** The sets that week asks: the plan's, or fewer in an easier week. */
  setsAsked: number
  /** In force: before the workout for a done day, now for the others. */
  target: PlanTarget
  result: ExerciseResult | null
  sets: DoneSet[]
  /** Upcoming days: the last change still in effect. */
  change: TargetChange | null
  /** Upcoming days: the newest change, when the person undid it. */
  undone: TargetChange | null
  note: string | null
  /** Upcoming days: what was chosen after pain, or the first time back, for this day only. */
  pain: PainAdjustment | null
  /** The day was made easier: what this exercise was before. `setsAsked` and `target` are already the easier numbers. Null when nothing about it changed. */
  eased: { sets: number; target: PlanTarget } | null
}
/** A change for one day after pain. The person can undo it. */
export interface PainAdjustment {
  kind: "lighter" | "swap" | "leave_out" | "comeback"
  /** The person has not said the pain is gone. */
  open: boolean
  choiceId: number
  reason: string
  /** The numbers for the day; null when the exercise is left out or swapped. */
  prescription: { sets: number; weight_kg?: number; reps_min?: number; reps_max?: number; duration_s?: number } | null
  replacement: { id: string; name: string } | null
}
export interface NextWorkout {
  /** Monday of its week. */
  week: string
  index: number
  name: string
  date: string | null
}

/** How one week went against the plan version in force that week (GET /workouts/progress). */
export interface WeekProgress {
  from: string
  to: string
  today: string
  timeZone: string
  version: number | null
  savedAt: string | null
  title: string | null
  planType: PlanTypeId | null
  startsOn: string | null
  /** Null before the plan starts. */
  week: number | null
  weeks: number | null
  ended: boolean
  /** An easier week of the plan: fewer sets at the same weights. */
  easier: boolean
  done: number
  planned: number
  days: {
    index: number
    name: string
    weekday: string | null
    date: string | null
    status: DayStatus
    workout: WorkoutRef | null
    exercises: ExerciseProgress[]
    added: { name: string; sets: DoneSet[] }[]
    fitted: FittedExercise[]
    /** The person made this day easier (recovery), and it still stands. */
    eased: boolean
  }[]
  extras: WorkoutRef[]
  /** This week only: missed work that did not fit in the days left. */
  dropped: DroppedExercise[]
  /** The first upcoming day, in this week or the next; null when none. */
  next: NextWorkout | null
}

/** The next workout kept as one routine in the person's Hevy (GET /workouts/hevy-routine). */
export type RoutineState = "off" | "idle" | "ok" | "edited" | "deleted" | "unclear" | "failed"
export interface HevyRoutine {
  enabled: boolean
  state: RoutineState
  title: string
  sentAt: string | null
  /** Exercises of the day that have no Hevy exercise, so they are not in the routine. */
  skipped: string[]
  /** What the person needs to know in a problem state. */
  error: string | null
  hasKey: boolean
  /** The routine is in the person's Hevy account, also while this is off. */
  hasRoutine: boolean
  /** What is, or would be, sent: one line per exercise. */
  preview: string[]
}

export interface McpCheck {
  name: string
  ok: boolean
  detail: string
}
export interface McpAccess {
  /** Where apps connect. */
  url: string
  publicUrl: string
  /** Where the address comes from: saved in Settings, MCP_PUBLIC_URL, or this machine only. */
  urlFrom: "settings" | "env" | "default"
  isPublic: boolean
  tunnel: {
    hasToken: boolean
    tunnelId: string | null
    on: boolean
    state: "off" | "starting" | "connected" | "error"
    connections: number
    connectedSince: string | null
    lastError: string | null
  }
  apps: { clientId: string; name: string; connectedAt: string; lastUsedAt: string | null; disabledGroups: string[] }[]
  /** The groups of tools an app can be limited to. */
  groups: { id: string; label: string; description: string }[]
  requests: { at: string; method: string; path: string; status: number; ms: number; app: string | null; agent: string; era: "modern" | "legacy" | null; tool: string | null; outcome: "ok" | "asked" | "refused" | "failed" | null; ref: string | null }[]
}

export async function api<T = unknown>(path: string, method = "GET", body?: unknown): Promise<T> {
  let res: Response
  try {
    res = await fetch(`/api${path}`, {
      method,
      headers: method === "GET" ? undefined : { "content-type": "application/json" },
      body: method === "GET" ? undefined : JSON.stringify(body ?? {}),
    })
  } catch {
    throw new Error("Can't reach the Pewceps server")
  }
  const data = await res.json().catch(() => null)
  if (!res.ok || data === null) throw new Error(data?.error ?? `Request failed (HTTP ${res.status})`)
  return data as T
}

/** GET with loading and error state. Data is kept while the same path reloads. */
export function useApi<T>(path: string, pollMs?: number) {
  const [result, setResult] = useState<{ path: string; data?: T; error?: string }>({ path })
  const [tick, setTick] = useState(0)
  const reload = useCallback(() => setTick((t) => t + 1), [])
  useEffect(() => {
    let live = true
    api<T>(path).then(
      (data) => live && setResult({ path, data }),
      (e: Error) => live && setResult((r) => ({ path, data: r.path === path ? r.data : undefined, error: e.message })),
    )
    return () => {
      live = false
    }
  }, [path, tick])
  useEffect(() => {
    if (!pollMs) return
    const timer = setInterval(reload, pollMs)
    return () => clearInterval(timer)
  }, [pollMs, reload])
  const current = result.path === path ? result : undefined
  return { data: current?.data, error: current?.error, loading: !current?.data && !current?.error, reload }
}

export type JointId = "shoulder" | "elbow" | "wrist" | "lower_back" | "hip" | "knee" | "ankle" | "neck" | "other"
export type PainLabel = "new" | "ongoing" | "returning" | "long_term" | "gone" | "unknown"
export type PainChoiceKind = "lighter" | "swap" | "leave_out" | "keep"
export interface ExerciseRef {
  key: string
  name: string
}
export interface PainDue {
  week: string
  index: number
  name: string
  date: string | null
}
/** GET /workouts/pain: the check to ask, what is open, advice to choose from, and the history. */
export interface PainData {
  timeZone: string
  hasPlan: boolean
  check: { workout: WorkoutRef; exercises: ExerciseRef[]; openJoints: JointId[] } | null
  warning: { level: "emergency" | "urgent"; title: string; detail: string; signs: string[]; day: string } | null
  soreness: string | null
  /** The injuries chosen in Preferences. */
  injuries: string[]
  options: { joints: { id: JointId; label: string }[]; signs: { id: string; label: string; level: "emergency" | "urgent" }[]; warnings: Record<"emergency" | "urgent", { title: string; detail: string }> }
  joints: {
    episodeId: number
    joint: JointId
    name: string
    label: PainLabel
    note: { text: string; link?: { phrase: string; href: string } } | null
    from: string
    last: { day: string; score: number }
    exercises: string[]
    canAddInjury: boolean
  }[]
  asks: { episodeId: number; joint: JointId; name: string; due: PainDue; exercises: string[] }[]
  advice: {
    episodeId: number
    joint: JointId
    name: string
    exercise: ExerciseRef
    score: number
    band: "carry_on" | "choose" | "leave_out"
    text: string
    kinds: PainChoiceKind[]
    due: PainDue | null
    lighter: { sets: number; weight_kg?: number; reps_min?: number; reps_max?: number; duration_s?: number } | null
    swaps: { id: string; title: string; equipment: string | null }[]
  }[]
  history: { joint: JointId; name: string; label: PainLabel; episodes: { id: number; label: PainLabel; from: string; to: string | null; reports: { day: string; score: number }[] }[] }[]
}

/** One part of the recovery score. Its text has the real numbers, or says why there is no number. */
export interface RecoveryPart {
  id: "sleep" | "heart" | "lifting"
  label: string
  /** Null when the part could not be worked out. */
  effect: "lower" | "usual" | "higher" | null
  text: string
  value: number | null
}
/** GET /workouts/recovery: a 0 to 100 score for today with what moved it, and the question when the score is low. */
export interface Recovery {
  /** The person's local day. */
  day: string
  score: number | null
  level: "low" | "normal" | "high" | null
  /** What pulls the score down most first; parts with no data last. */
  parts: RecoveryPart[]
  question: { version: number; index: number; name: string; easierWeek: boolean } | null
  answer: { choice: "easier" | "keep"; name: string; canUndo: boolean } | null
  hasPlan: boolean
}
