import type { GoalJob, GoalsView, Checkin, CheckinChange, CheckinCurrent, DraftJob, PlanDraft, PreferenceSuggestion, DoneSet, ExerciseProgress, PainData, PlanExercise, PlannerData, PlanTarget, PlanTypePick, PlanVersion, WeekProgress, WorkoutPlan, WorkoutPreferences } from "@/lib/api"

export const bench: PlanExercise = { name: "Bench Press (Barbell)", exercise_id: "B1", sets: 3, reps_min: 6, reps_max: 8, weight_kg: 60, rpe: 8, warmup_sets: 2, rest_s: 120, note: "Pause on the chest" }
export const row: PlanExercise = { name: "Bent Over Row", sets: 3, reps_min: 8, reps_max: 8 }
export const plank: PlanExercise = { name: "Plank", sets: 2, duration_s: 90 }
export const hold: PlanExercise = { name: "Wall sit", sets: 1, duration_s: 45, warmup_sets: 1, rest_s: 30 }
export const curl: PlanExercise = { name: "Biceps Curl", sets: 1, reps_min: 10, reps_max: 12 }

export const plan = (extra: Partial<WorkoutPlan> = {}): WorkoutPlan => ({
  title: "Spring plan",
  plan_type: "steady",
  starts_on: "2026-01-05",
  weeks: 8,
  progression: "Add a rep each week, then weight.",
  days: [
    { name: "Push", weekday: "mon", exercises: [bench, plank] },
    { name: "Pull", weekday: "wed", exercises: [row, curl] },
    { name: "Anytime", exercises: [curl] },
  ],
  ...extra,
})

export const version = (n: number, extra: Partial<PlanVersion> = {}, p: Partial<WorkoutPlan> = {}): PlanVersion => ({
  version: n,
  plan: plan(p),
  reason: `Reason ${n}`,
  author: "Claude",
  createdAt: "2026-01-04T10:00:00Z",
  fromWeek: null,
  ...extra,
})

export const planTypes: PlannerData["planTypes"] = {
  beginner: { label: "Beginner", description: "Simple full-body workouts." },
  steady: { label: "Steady", description: "The same plan every week." },
  build_up: { label: "Build-up weeks", description: "Add sets, then an easier week." },
  heavy_light: { label: "Heavy and light days", description: "Twice a week, heavy and light." },
  blocks: { label: "Strength blocks", description: "Volume, heavy, peak." },
}

export const planner = (versions: PlanVersion[] = [version(1)], extra: Partial<PlannerData> = {}): PlannerData => ({ versions, mismatches: [], preferencesChanged: false, suggestionCount: 0, planTypes, ...extra })

/** The target a plan writes. */
export const written = (e: PlanExercise): PlanTarget => Object.fromEntries(Object.entries({ weight_kg: e.weight_kg, reps_min: e.reps_min, reps_max: e.reps_max, duration_s: e.duration_s, reps_goal: e.reps_min }).filter(([, v]) => v !== undefined))

/** An exercise of a day as the week view returns it: on its written target, with no change, unless said otherwise. */
export const ex = (exercise: PlanExercise, result: ExerciseProgress["result"] = null, sets: DoneSet[] = [], extra: Partial<ExerciseProgress> = {}): ExerciseProgress => ({
  exercise,
  setsAsked: exercise.sets,
  target: written(exercise),
  result,
  sets,
  change: null,
  undone: null,
  note: null,
  pain: null,
  eased: null,
  ...extra,
})

export const set = (reps: number | null, weightKg: number | null = null, durationS: number | null = null): DoneSet => ({ type: "normal", weightKg, reps, durationS })

export const progress = (extra: Partial<WeekProgress> = {}): WeekProgress => ({
  from: "2026-01-05",
  to: "2026-01-11",
  today: "2026-01-07",
  timeZone: "UTC",
  version: 1,
  savedAt: "2026-01-04T10:00:00Z",
  title: "Spring plan",
  planType: "steady",
  startsOn: "2026-01-05",
  week: 1,
  weeks: 8,
  ended: false,
  easier: false,
  done: 0,
  planned: 3,
  days: [
    { index: 0, name: "Push", weekday: "mon", date: "2026-01-05", status: "missed", workout: null, exercises: [ex(bench)], added: [], fitted: [], eased: false },
    { index: 1, name: "Pull", weekday: "wed", date: "2026-01-07", status: "upcoming", workout: null, exercises: [ex(row)], added: [], fitted: [], eased: false },
    { index: 2, name: "Anytime", weekday: null, date: null, status: "upcoming", workout: null, exercises: [ex(curl)], added: [], fitted: [], eased: false },
  ],
  extras: [],
  dropped: [],
  next: null,
  ...extra,
})

export const pick = (extra: Partial<PlanTypePick> = {}): PlanTypePick => ({ type: "steady", label: "Steady", description: "The same plan every week.", reason: "You are training for general fitness.", chosenBy: "app", ...extra })

export const preferences = (answers: WorkoutPreferences["answers"] = {}, planType: PlanTypePick = pick(), suggestions: WorkoutPreferences["suggestions"] = []): WorkoutPreferences => ({
  suggestions,
  sections: [
    {
      title: "Goal",
      fields: [
        { key: "goal", label: "Training for", type: "single", required: true, options: [["aesthetics", "Size and looks"], ["powerlifting", "Powerlifting"], ["fat_loss", "Fat loss"], ["strength", "Strength"], ["general", "General fitness"]] },
        { key: "focusBy", label: "Muscles to focus on", type: "single", default: "auto", showIf: { key: "goal", in: ["aesthetics"] }, options: [["auto", "Let the planner pick"], ["me", "I'll choose"]] },
        { key: "priorityMuscles", label: "Bring up", type: "multi", showIf: { key: "focusBy", in: ["me"] }, options: [["chest", "Chest"], ["lats", "Lats"]] },
        { key: "weightDirection", label: "Bodyweight", type: "single", default: "auto", showIf: { key: "goal", in: ["aesthetics"] }, options: [["auto", "Let the planner pick"], ["gain", "Gain"], ["hold", "Hold"], ["lose", "Lose"]] },
        { key: "lookWeightKg", label: "Target bodyweight", type: "number", unit: "kg", min: 1, max: 500, showIf: { key: "weightDirection", in: ["gain", "lose"] } },
        { key: "muscleWhileLosing", label: "Muscle while losing weight", type: "single", default: "auto", help: "Building is slower weight loss. Keeping allows a faster pace.", showIf: [{ key: "goal", in: ["fat_loss"] }, { key: "weightDirection", in: ["lose"] }], options: [["auto", "Let the planner pick"], ["build", "Build muscle"], ["keep", "Keep muscle"]] },
        { key: "squatMax", label: "Best squat", type: "number", unit: "kg", min: 1, max: 500, help: "One rep.", showIf: { key: "goal", in: ["powerlifting"] } },
        { key: "meetDate", label: "Meet date", type: "date", showIf: { key: "goal", in: ["powerlifting"] } },
        { key: "yearGoal", label: "Goal for the next year", type: "text" },
        { key: "blockGoal", label: "Goal for the next few months", type: "text", help: "About 12 weeks." },
      ],
    },
    {
      title: "Limits",
      fields: [
        { key: "injuries", label: "Injuries or sore joints", type: "multi", options: [["knee", "Knee"], ["wrist", "Wrist"]] },
        { key: "injuryNote", label: "About the injury", type: "text", showIf: { key: "injuries", in: ["knee", "wrist"] } },
      ],
    },
    {
      title: "Plan options",
      fields: [
        { key: "planType", label: "Plan type", type: "single", default: "auto", options: [["auto", "Let the app pick"], ["steady", "Steady"], ["heavy_light", "Heavy and light days"]] },
        { key: "deloads", label: "Schedule easier weeks", type: "toggle", default: true },
      ],
    },
    { title: "About you", fields: [{ key: "experience", label: "Lifting experience", type: "single", required: true, options: [["new", "Under 1 year"], ["advanced", "Over 3 years"]] }] },
  ],
  answers,
  planType,
})

export const JOINT_OPTIONS = [["shoulder", "Shoulder"], ["elbow", "Elbow"], ["wrist", "Wrist"], ["lower_back", "Lower back"], ["hip", "Hip"], ["knee", "Knee"], ["ankle", "Ankle"], ["neck", "Neck"], ["other", "Other joint"]] as const
/** What GET /workouts/pain gives with nothing asked and nothing open. */
export const painData = (extra: Partial<PainData> = {}): PainData => ({
  timeZone: "UTC",
  hasPlan: true,
  check: null,
  warning: null,
  soreness: null,
  injuries: [],
  options: {
    joints: JOINT_OPTIONS.map(([id, label]) => ({ id, label })),
    signs: [
      { id: "chest", label: "Chest pain or pressure", level: "emergency" },
      { id: "breathing", label: "Trouble breathing that is not settling", level: "emergency" },
      { id: "fainting", label: "Fainting, or feeling about to faint", level: "emergency" },
      { id: "numbness", label: "Numbness, tingling or weakness", level: "urgent" },
      { id: "hot_joint", label: "A hot, very swollen joint", level: "urgent" },
      { id: "no_weight", label: "Cannot put weight on it", level: "urgent" },
    ],
    warnings: {
      emergency: { title: "Stop training and get emergency help now", detail: "Call your local emergency number, or go to the nearest emergency department." },
      urgent: { title: "Stop this exercise and get urgent medical advice today", detail: "Contact a doctor, an urgent care service or your local health advice line today. Do not train through it." },
    },
  },
  joints: [],
  asks: [],
  advice: [],
  history: [],
  ...extra,
})
export const toCheck = (openJoints: PainData["options"]["joints"][number]["id"][] = []): NonNullable<PainData["check"]> => ({
  workout: { sourceId: 7, id: "w1", title: "Push", day: "2026-01-05", start: "2026-01-05 09:00" },
  exercises: [{ key: "B1", name: "Bench Press (Barbell)" }, { key: "O1", name: "Overhead Press" }],
  openJoints,
})
export const openJoint = (extra: Partial<PainData["joints"][number]> = {}): PainData["joints"][number] => ({
  episodeId: 3, joint: "shoulder", name: "Shoulder", label: "new", note: null, from: "2026-01-05", last: { day: "2026-01-05", score: 5 }, exercises: ["Bench Press (Barbell)"], canAddInjury: false, ...extra,
})
export const adviceItem = (extra: Partial<PainData["advice"][number]> = {}): PainData["advice"][number] => ({
  episodeId: 3, joint: "shoulder", name: "Shoulder", exercise: { key: "B1", name: "Bench Press (Barbell)" }, score: 5, band: "choose", text: "Your shoulder hurt on this exercise.", kinds: ["lighter", "swap", "keep"],
  due: { week: "2026-01-12", index: 0, name: "Push", date: "2026-01-12" }, lighter: { sets: 3, weight_kg: 47.5, reps_min: 6, reps_max: 8 }, swaps: [{ id: "I1", title: "Incline Dumbbell Press", equipment: "dumbbell" }, { id: "F1", title: "Cable Fly", equipment: "machine" }], ...extra,
})

/** A suggested change as the preferences endpoint returns it. */
export const suggestion = (extra: Partial<PreferenceSuggestion> = {}): PreferenceSuggestion => ({
  id: 1,
  key: "goal",
  label: "Training for",
  current: { text: "General fitness", value: "general" },
  proposed: { text: "Powerlifting", value: "powerlifting" },
  reason: "You said you want to compete",
  author: "Claude",
  created: "2026-12-20T10:00:00Z",
  ...extra,
})

export const draftJob = (extra: Partial<DraftJob> = {}): DraftJob => ({
  id: "job-1",
  status: "waiting",
  attempt: 1,
  note: "",
  createdAt: "2026-01-07T10:00:00Z",
  error: null,
  plan: null,
  reason: null,
  notes: [],
  mismatches: [],
  ...extra,
})
/** A draft that is ready: the same plan as the current one with another title and no start date. */
export const readyJob = (extra: Partial<DraftJob> = {}): DraftJob => {
  const { starts_on: _, ...draftPlan } = plan({ title: "Draft plan", weeks: 6 })
  return draftJob({ status: "ready", plan: draftPlan, reason: "Three days fit your 60 minutes.", ...extra })
}
export const draftView = (job: DraftJob | null = null, extra: Partial<PlanDraft> = {}): PlanDraft => ({ helperOnline: true, missing: [], job, ...extra })

export const checkinChange = (extra: Partial<CheckinChange> = {}): CheckinChange => ({
  id: "add_set:0-0",
  kind: "add_set",
  title: "Lat Pulldown: 3 → 4 sets",
  why: "Lat Pulldown has stopped going up.",
  reason: "It has been flat for a month.",
  choices: null,
  choice: null,
  ...extra,
})
export const checkinCurrent = (extra: Partial<CheckinCurrent> = {}): CheckinCurrent => ({
  week: "2026-01-05",
  status: "ready",
  finished: false,
  error: null,
  summary: "You did 3 of 3 workouts. Your lat pulldown has not gone up.",
  findings: ["You did 3 of 3 workouts.", "Lat Pulldown: your best estimated one-rep max is 80 kg."],
  changes: [checkinChange()],
  startsOn: "2026-01-12",
  ...extra,
})
export const checkinView = (extra: Partial<Checkin> = {}): Checkin => ({ enabled: true, hasPlan: true, helperOnline: true, next: "2026-01-05", canStartNow: false, current: null, last: null, ...extra })

/** A goal suggestion as GET /workouts/goals gives it. Waiting unless said otherwise. */
export const goalJob = (extra: Partial<GoalJob> = {}): GoalJob => ({ id: "goal-1", status: "waiting", attempt: 1, note: "", createdAt: "2026-01-07T10:00:00Z", error: null, direction: null, why: null, notes: [], stale: false, proposals: [], ...extra })
/** A suggestion that is ready: the direction and the target as one pair, the muscle mode that needs the direction, and the two texts. */
export const goalReady = (extra: Partial<GoalJob> = {}): GoalJob =>
  goalJob({
    status: "ready",
    direction: "lose",
    why: "You weigh 80 kg. Going to 77.5 kg in 12 weeks is about 0.2 kg a week.",
    proposals: [
      { field: "weightDirection", label: "Bodyweight", now: "Let the planner pick", proposed: "Lose", value: "lose" },
      { field: "lookWeightKg", label: "Target bodyweight", now: "Not set", proposed: "77.5 kg", value: 77.5, with: "weightDirection" },
      { field: "muscleWhileLosing", label: "Muscle while losing weight", now: "Let the planner pick", proposed: "Keep muscle", value: "keep", reason: "Keeping muscle is the safer aim: your lifts are not clearly going up.", needs: "weightDirection" },
      { field: "blockGoal", label: "Goal for the next few months", now: "Not set", proposed: "Get to 77.5 kg by 17 March", value: "Get to 77.5 kg by 17 March" },
      { field: "yearGoal", label: "Goal for the next year", now: "Not set", proposed: "Reach 72 kg by December", value: "Reach 72 kg by December" },
    ],
    ...extra,
  })
export const goalsView = (job: GoalJob | null = null, extra: Partial<GoalsView> = {}): GoalsView => ({ helperOnline: true, canAsk: true, reason: null, weight: { kg: 80, date: "2026-01-05" }, job, ...extra })
