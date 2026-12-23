/**
 * Pain and soreness: the rules, as pure functions of plain data. The database holds only what the person said and
 * chose (pain-store.ts); labels, advice, adjusted targets and notes are worked out from it each time. This is advice
 * for training, never a diagnosis: no condition is ever named, and no AI is involved.
 */
import { addDays } from '../views.js'
import type { Status } from './progress.js'
import { byTime, working, type DoneExercise, type DoneWorkout, type PlanExercise } from './sets.js'
import { RULES, type Target } from './targets.js'

/** Every number the pain rules use. Estimates from the research, to be tuned with real use. */
export const PAIN_RULES = {
  /** A workout is asked about only in this many hours after it started. */
  askWindowH: 48,
  /** Scores up to this carry on; above it the person chooses; from `leaveOutFrom` the advice is to leave it out. */
  carryOnTo: 3,
  leaveOutFrom: 7,
  scoreMax: 10,
  /** "Go lighter" cuts the target by this share; the first time back after pain cuts it by `comebackCut`. */
  lighterCut: 0.2,
  comebackCut: 0.1,
  /** Swap suggestions. */
  swapOptions: 3,
  /** Ongoing: still open and a report this many days after the first. */
  ongoingDays: 14,
  /** Returning: this many separate episodes of one joint that started within `returningDays`. */
  returningEpisodes: 3,
  returningDays: 42,
  /** Long-term: reports over this many days apart. */
  longTermDays: 90,
  /** "How is your joint?" comes when an affected exercise is due within this many days. */
  askAheadDays: 2,
  /** At most this many unanswered questions since the last report; then the pain is "unknown" and asking stops. */
  maxAsks: 2,
  /** Soreness advice shows for this many hours, and nothing derived from soreness lasts longer than this many days. */
  sorenessAdviceH: 72,
  sorenessDays: 7,
  /** Assistants are told a pain has ended for this many days. */
  endedNoteDays: 14,
}

const HOUR_MS = 3_600_000
const clean = (n: number) => Math.round(n * 100) / 100

// ---- Joints and warning signs ----

export const JOINTS = [
  ['shoulder', 'Shoulder'], ['elbow', 'Elbow'], ['wrist', 'Wrist'], ['lower_back', 'Lower back'], ['hip', 'Hip'],
  ['knee', 'Knee'], ['ankle', 'Ankle'], ['neck', 'Neck'], ['other', 'Other joint'],
] as const
export type JointId = (typeof JOINTS)[number][0]
export const JOINT_IDS = JOINTS.map(([id]) => id) as JointId[]
export const isJoint = (v: unknown): v is JointId => typeof v === 'string' && (JOINT_IDS as string[]).includes(v)
export const jointLabel = (id: JointId) => JOINTS.find(([j]) => j === id)![1]
/** In a sentence: "lower back", "other joint". */
export const jointWord = (id: JointId) => jointLabel(id).toLowerCase()

export type WarningLevel = 'emergency' | 'urgent'
export const SIGNS: { id: string; label: string; level: WarningLevel }[] = [
  { id: 'chest', label: 'Chest pain or pressure', level: 'emergency' },
  { id: 'breathing', label: 'Trouble breathing that is not settling', level: 'emergency' },
  { id: 'fainting', label: 'Fainting, or feeling about to faint', level: 'emergency' },
  { id: 'numbness', label: 'Numbness, tingling or weakness', level: 'urgent' },
  { id: 'hot_joint', label: 'A hot, very swollen joint', level: 'urgent' },
  { id: 'no_weight', label: 'Cannot put weight on it', level: 'urgent' },
]
export const WARNINGS: Record<WarningLevel, { title: string; detail: string }> = {
  emergency: { title: 'Stop training and get emergency help now', detail: 'Call your local emergency number, or go to the nearest emergency department.' },
  urgent: { title: 'Stop this exercise and get urgent medical advice today', detail: 'Contact a doctor, an urgent care service or your local health advice line today. Do not train through it.' },
}

/** The most serious warning among the signs; null when there are none. */
export function warningFor(signs: string[]): WarningLevel | null {
  const levels = signs.map((s) => SIGNS.find((x) => x.id === s)?.level)
  return levels.includes('emergency') ? 'emergency' : levels.includes('urgent') ? 'urgent' : null
}

export type Soreness = 'none' | 'some' | 'a_lot'
export const SORENESS: Soreness[] = ['none', 'some', 'a_lot']

// ---- Episodes ----

export interface ExerciseRef { key: string; name: string }
export interface Report {
  at: number
  /** Local day of `at`. */
  day: string
  /** 0 is "gone". */
  score: number
  exercises: ExerciseRef[]
  /** Its check had a warning sign: no training advice for it. */
  warned: boolean
}
export type Since = 'new' | 'a_while' | 'over_3_months'
export interface Episode {
  id: number
  joint: JointId
  since: Since
  /** The person tapped "This is long-term". */
  longTerm: boolean
  closedAt: number | null
  closedDay: string | null
  /** Oldest first; never empty. */
  reports: Report[]
}

export type Label = 'new' | 'ongoing' | 'returning' | 'long_term' | 'gone' | 'unknown'

/** Whole days from one calendar day to another. */
export const dayDiff = (from: string, to: string) => Math.round((Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 86_400_000)
const startOf = (e: Episode) => e.reports[0].day
const lastOf = (e: Episode) => e.reports[e.reports.length - 1]

/** The episodes of this joint up to this one that started within the returning window: this one counts. */
export function episodesInWindow(e: Episode, all: Episode[]): number {
  return all.filter((o) => o.joint === e.joint && o.id <= e.id && dayDiff(startOf(o), startOf(e)) <= PAIN_RULES.returningDays).length
}

/**
 * The label of an episode. Only reports and the person's answers move it: time alone never does. When several apply,
 * the first of: gone, unknown, long-term, returning, ongoing, new. "A while" without "over 3 months" counts as ongoing,
 * the careful reading of pain the person has had for some time.
 */
export function labelOf(e: Episode, all: Episode[], unanswered: boolean): Label {
  if (e.closedAt !== null) return 'gone'
  if (unanswered) return 'unknown'
  if (e.longTerm || e.since === 'over_3_months' || dayDiff(startOf(e), lastOf(e).day) > PAIN_RULES.longTermDays) return 'long_term'
  if (episodesInWindow(e, all) >= PAIN_RULES.returningEpisodes) return 'returning'
  if (e.since === 'a_while' || dayDiff(startOf(e), lastOf(e).day) >= PAIN_RULES.ongoingDays) return 'ongoing'
  return 'new'
}

export const NHS_JOINT_PAIN = 'https://www.nhs.uk/symptoms/joint-pain/'

export interface Note { text: string; link?: { phrase: string; href: string } }

/** What to tell the person about a label. The count in the returning note is ours, never credited to the NHS. */
export function noteFor(label: Label, joint: JointId, count: number): Note | null {
  if (label === 'ongoing') return { text: `This ${jointWord(joint)} pain has lasted a while. Think about seeing a doctor or a physiotherapist about it.` }
  if (label === 'returning') {
    return {
      text: `You've reported ${jointWord(joint)} pain ${count} times in 6 weeks. The NHS advises seeing a GP if joint pain keeps coming back. This is not a diagnosis.`,
      link: { phrase: 'NHS advises', href: NHS_JOINT_PAIN },
    }
  }
  if (label === 'long_term') return { text: `This ${jointWord(joint)} pain is long-term. Think about seeing a doctor or a physiotherapist if you have not.` }
  return null
}

// ---- Advice ----

export type Band = 'carry_on' | 'choose' | 'leave_out'
export const bandOf = (score: number): Band => (score <= PAIN_RULES.carryOnTo ? 'carry_on' : score >= PAIN_RULES.leaveOutFrom ? 'leave_out' : 'choose')

export type ChoiceKind = 'lighter' | 'swap' | 'leave_out' | 'keep'
/** What a band allows, in the order shown. */
export const KINDS: Record<Band, ChoiceKind[]> = { carry_on: [], choose: ['lighter', 'swap', 'keep'], leave_out: ['leave_out', 'keep'] }
/** More careful first: when several choices cover one exercise, the most careful wins. */
const CAUTION: Record<ChoiceKind | 'comeback', number> = { leave_out: 4, swap: 3, lighter: 2, comeback: 1, keep: 0 }
export const mostCareful = <T extends { kind: ChoiceKind | 'comeback' }>(list: T[]): T | undefined => [...list].sort((a, b) => CAUTION[b.kind] - CAUTION[a.kind])[0]

export function adviceText(band: Band, joint: JointId): string {
  const word = jointWord(joint)
  if (band === 'carry_on') return `Mild ${word} pain. Carry on as planned and see how it feels.`
  if (band === 'choose') return `Your ${word} hurt on this exercise. Nothing changes until you choose: go lighter, swap it, or keep it as planned.`
  return `Your ${word} hurt a lot on this exercise. Leaving it out next time is the careful choice. Consider seeing a doctor or a physiotherapist. Nothing changes until you choose.`
}

/** What an exercise is on one day: the sets and the numbers to aim for. */
export interface Prescription { sets: number; weight_kg?: number; reps_min?: number; reps_max?: number; duration_s?: number }

/**
 * The exercise with its target cut by a share. Weighted work: the weight, rounded down to the exercise's step, at least
 * one step and never 0, with the reps as they are. Timed work: the time, on a 5 s grid. Work with no weight, or assisted
 * (where less help is harder): one set fewer when `dropSet`, else as it is. A weight too small to cut also drops a set.
 */
export function lighten(e: PlanExercise, t: Target, step: number, assisted: boolean, cut: number, dropSet: boolean): Prescription {
  const fewer = dropSet && e.sets > 1 ? e.sets - 1 : e.sets
  const base: Prescription = { sets: e.sets }
  if (t.reps_min !== undefined) base.reps_min = t.reps_min
  if (t.reps_max !== undefined) base.reps_max = t.reps_max
  if (t.duration_s !== undefined) {
    const grid = RULES.timedGrid
    return { ...base, duration_s: Math.min(t.duration_s, Math.max(grid, Math.floor((t.duration_s * (1 - cut)) / grid + 1e-9) * grid)) }
  }
  if (assisted || !t.weight_kg) return t.weight_kg === undefined ? { ...base, sets: fewer } : { ...base, weight_kg: t.weight_kg, sets: fewer }
  const weight = Math.min(t.weight_kg, clean(Math.max(step, Math.floor((t.weight_kg * (1 - cut)) / step + 1e-9) * step)))
  return { ...base, weight_kg: weight, sets: weight < t.weight_kg ? e.sets : fewer }
}

// ---- Swaps ----

export interface SwapSource { id: string; title: string; type: string | null; equipment: string | null; primary: string | null }
export interface SwapOption { id: string; title: string; equipment: string | null }

/** Hevy equipment the person has, by their equipment preference; null when they have not said (then whatever they use now). */
const EQUIPMENT: Record<string, string[] | null> = { full_gym: null, dumbbells: ['dumbbell', 'none'], bodyweight: ['none'] }

/**
 * Up to three catalogue exercises with the same main muscle and kind of work and equipment the person has, that are not
 * in the plan and not among the exercises to avoid. The ones they do most often come first.
 */
export function swapOptions(opts: {
  original: SwapSource
  catalogue: SwapSource[]
  planKeys: ReadonlySet<string>
  /** The "Exercises to avoid" text. */
  avoid: string
  equipment: string | undefined
  timesDone: ReadonlyMap<string, number>
  /** How many to give; the pain advice gives PAIN_RULES.swapOptions. */
  limit?: number
  /** False: any kind of work for the same muscle (a bodyweight exercise at the top of its range moves on to weights). */
  sameType?: boolean
}): SwapOption[] {
  const { original, catalogue, planKeys, avoid, equipment, timesDone, limit = PAIN_RULES.swapOptions, sameType = true } = opts
  const have = equipment === undefined ? undefined : EQUIPMENT[equipment]
  const allowed = (e: string | null) => (have === undefined ? e === original.equipment || e === 'none' : have === null || (e !== null && have.includes(e)))
  const avoided = avoid.toLowerCase().split(/[,;\n]/).map((s) => s.trim()).filter((s) => s.length >= 3)
  return catalogue
    .filter((c) => c.id !== original.id && original.primary !== null && c.primary === original.primary && (!sameType || c.type === original.type) && allowed(c.equipment))
    .filter((c) => !planKeys.has(c.id) && !planKeys.has(c.title.toLowerCase()) && !avoided.some((a) => c.title.toLowerCase().includes(a)))
    .sort((a, b) => (timesDone.get(b.id) ?? 0) - (timesDone.get(a.id) ?? 0) || a.title.localeCompare(b.title))
    .slice(0, limit)
    .map((c) => ({ id: c.id, title: c.title, equipment: c.equipment }))
}

// ---- Which workout to ask about ----

/** An exercise of a workout: its Hevy id, else its lower-case title. */
export const doneKey = (x: DoneExercise) => x.exerciseId ?? x.title.toLowerCase()
const named = (x: DoneExercise, key: string, name: string) => x.exerciseId === key || x.title.toLowerCase() === key || x.title.toLowerCase() === name.toLowerCase()
/** Whether a workout has working sets of an exercise. */
export const trained = (w: DoneWorkout, key: string, name: string) => w.exercises.some((x) => named(x, key, name) && working(x.sets).length > 0)
/** A report's exercise and a plan entry are the same: by id, or by name. */
export const sameExercise = (ref: ExerciseRef, key: string, name: string) => ref.key === key || ref.name.toLowerCase() === name.toLowerCase()

/** The exercises of a workout the person can say hurt, once each. */
export function exercisesOf(w: DoneWorkout): ExerciseRef[] {
  const seen = new Map<string, ExerciseRef>()
  for (const x of w.exercises) if (!seen.has(doneKey(x))) seen.set(doneKey(x), { key: doneKey(x), name: x.title })
  return [...seen.values()]
}

/**
 * The one workout to ask about: the newest that started in the last 48 hours and on or after the plan's start, unless
 * the person has answered or skipped it. Older ones are never asked, and neither are those before the history was deleted.
 */
export function checkTarget(opts: { now: number; workouts: DoneWorkout[]; startsOn: string; checked: ReadonlySet<string>; noChecksBefore: number | null }): DoneWorkout | null {
  const { now, workouts, startsOn, checked, noChecksBefore } = opts
  const fresh = workouts.filter((w) => now - w.at <= PAIN_RULES.askWindowH * HOUR_MS && w.day >= startsOn && (noChecksBefore === null || w.at > noChecksBefore))
  const newest = [...fresh].sort(byTime).at(-1)
  return newest && !checked.has(`${newest.sourceId}|${newest.id}`) ? newest : null
}

// ---- Plan days, as the pain rules see them ----

export interface DayOutline {
  /** Monday of its week. */
  week: string
  index: number
  name: string
  date: string | null
  status: Status
  /** The matched workout's start (ms) and local day. */
  at: number | null
  workoutDay: string | null
  /** The plan version in force that week. */
  version: number
  exercises: ExerciseRef[]
}
export const dayId = (d: { week: string; index: number }) => `${d.week}|${d.index}`
const dayEnd = (d: { week: string; date: string | null }) => d.date ?? addDays(d.week, 6)
/** Date order, with the days that can be done any day of the week last. */
const inOrder = (a: DayOutline, b: DayOutline) => (a.date ?? '9999').localeCompare(b.date ?? '9999') || a.index - b.index
const has = (d: DayOutline, key: string, name: string) => d.exercises.some((x) => sameExercise(x, key, name))

/** The first day not yet done that holds the exercise, this week before next. Null when there is none. */
export function findDue(days: DayOutline[], thisWeek: string, key: string, name: string): DayOutline | null {
  const upcoming = days.filter((d) => d.status === 'upcoming' && has(d, key, name))
  return [...upcoming.filter((d) => d.week === thisWeek).sort(inOrder), ...upcoming.filter((d) => d.week !== thisWeek).sort((a, b) => a.week.localeCompare(b.week) || inOrder(a, b))][0] ?? null
}

// ---- Asking "How is your joint?" ----

export interface AskState {
  /** Due days since the last report that went by with no answer. */
  passed: number
  /** The question to show now: the due day it is about. */
  ask: DayOutline | null
  unanswered: boolean
}

/**
 * Worked out from the days, never stored (except a "Skip"). The affected exercises are those named in any report. A day
 * with one, done or missed since the last report, was a question that went unanswered. The next one is asked when it is
 * due within two days or is the next workout, from the day after the last report, unless skipped. After two unanswered the pain is unknown and nobody asks.
 */
export function askState(ep: Episode, days: DayOutline[], opts: { today: string; nextId: string | null; skipped: ReadonlySet<string> }): AskState {
  const last = lastOf(ep)
  const affected = new Map(ep.reports.flatMap((r) => r.exercises).map((x) => [x.key, x]))
  // With no exercise named, any workout is the next chance to ask.
  const relevant = (d: DayOutline) => affected.size === 0 || [...affected.values()].some((x) => d.exercises.some((y) => sameExercise(x, y.key, y.name)))
  const passed = days.filter((d) => relevant(d) && (d.status === 'done' ? d.at! > last.at : d.status === 'missed' && dayEnd(d) > last.day)).length
  const unanswered = passed >= PAIN_RULES.maxAsks
  const soon = addDays(opts.today, PAIN_RULES.askAheadDays)
  const ask = unanswered || last.day >= opts.today
    ? null
    : days
        .filter((d) => d.status === 'upcoming' && relevant(d) && !opts.skipped.has(dayId(d)) && ((d.date !== null && d.date <= soon) || dayId(d) === opts.nextId))
        .sort(inOrder)[0] ?? null
  return { passed, ask, unanswered }
}

// ---- Choices and when they are used up ----

export interface Choice {
  id: number
  episodeId: number
  version: number
  key: string
  name: string
  kind: ChoiceKind
  replacement: { id: string; name: string } | null
  dueWeek: string
  dueIndex: number
  at: number
  undone: boolean
  comebackUndone: boolean
}

export interface World {
  now: number
  today: string
  /** Every Hevy workout, oldest first. */
  workouts: DoneWorkout[]
  /** Every day of the weeks that matter, this week and next included, each of the version in force that week. */
  days: DayOutline[]
}

export type Exposure = 'lighter' | 'comeback'

export interface Usage {
  choice: Choice
  /** In force now, on its due day; or a first time back that is due; or nothing to show. */
  inForce: boolean
  /** The day the lighter, swap or leave-out shows on. */
  day: DayOutline | null
  /** The first time back shows on this day. */
  comeback: DayOutline | null
  /** Workouts whose exercise must not count in the targets, with why. */
  skips: { workout: DoneWorkout; kind: Exposure }[]
}

/**
 * When a choice is used up and what comes after. A choice covers only the next time the exercise is due. It is used up
 * by the first workout after it that has the exercise (or, for a swap, the replacement), or when its due day goes by,
 * done or missed, or when the person says the pain is gone: a pain that ended never keeps an exercise away. Then the
 * next exposure is a little lighter, unless the person chose again before it (`later`: their next choice for this
 * exercise and pain), and after that normal targets return. Neither exposure counts in the targets.
 */
export function usageOf(c: Choice, ep: Episode, world: World, later?: Choice): Usage {
  const none: Usage = { choice: c, inForce: false, day: null, comeback: null, skips: [] }
  if (c.undone || c.kind === 'keep') return none
  // A newer plan version clears what is shown (its days are not this choice's), but the exposures made under this choice
  // still do not count in its own version.
  const after = world.workouts.filter((w) => w.at > c.at)
  const first = (key: string, name: string) => after.find((w) => trained(w, key, name))
  const original = first(c.key, c.name)
  const swapped = c.replacement ? first(c.replacement.id, c.replacement.name) : undefined
  const byWorkout = [original, swapped].filter((w): w is DoneWorkout => w !== undefined).sort(byTime)[0]
  const due = world.days.find((d) => d.week === c.dueWeek && d.index === c.dueIndex && d.version === c.version)
  const over = !due || due.status !== 'upcoming'
  // When the due day went by: the matched workout's start, or the end of its date.
  const passedAt = due?.status === 'done' ? due.at! : null
  const passedDay = passedAt === null ? (due ? dayEnd(due) : addDays(c.dueWeek, 6)) : null
  const workoutFirst = byWorkout !== undefined && (!over || (passedAt !== null ? byWorkout.at <= passedAt : byWorkout.day <= passedDay!))
  // Said to be gone before the choice was used: the next time is already the first time back.
  const ended =
    ep.closedAt !== null && (byWorkout === undefined || byWorkout.at > ep.closedAt) && (!over || (passedAt !== null ? passedAt > ep.closedAt : passedDay! >= ep.closedDay!))
  if (!ended && !workoutFirst && !over) return { ...none, inForce: true, day: due! }

  const skips: Usage['skips'] = []
  if (!ended && workoutFirst && original === byWorkout) skips.push({ workout: byWorkout, kind: 'lighter' })
  const usedAt = ended ? ep.closedAt : workoutFirst ? byWorkout.at : passedAt
  const isLater = (w: DoneWorkout) => (usedAt !== null ? w.at > usedAt : w.day > passedDay!)
  const back = world.workouts.find((w) => isLater(w) && trained(w, c.key, c.name))
  // "Still sore" alone changes nothing here: until the person chooses again, the careful default stays.
  if (c.comebackUndone || (later && (!back || later.at < back.at))) return { ...none, skips }
  if (back) return { ...none, skips: [...skips, { workout: back, kind: 'comeback' }] }
  return { ...none, skips, comeback: findDue(world.days.filter((d) => d.version === c.version), weekStartOf(world.today), c.key, c.name) }
}

const weekStartOf = (day: string) => addDays(day, -((new Date(`${day}T00:00:00Z`).getUTCDay() + 6) % 7))

// ---- Everything together ----

export interface PainFacts {
  episodes: Episode[]
  choices: Choice[]
  /** The due days (`week|index`) whose question the person dismissed, by episode. */
  skippedAsks: Map<number, Set<string>>
  /** `${source}|${workout}` of every check, answered or skipped. */
  checked: Set<string>
  checks: { sourceId: number; workoutId: string; at: number; skipped: boolean; soreness: Soreness | null; warning: WarningLevel | null; signs: string[] }[]
  noChecksBefore: number | null
}
export const noFacts = (): PainFacts => ({ episodes: [], choices: [], skippedAsks: new Map(), checked: new Set(), checks: [], noChecksBefore: null })

export interface EpisodeState { episode: Episode; label: Label; count: number; asks: AskState }

export interface Resolved {
  episodes: EpisodeState[]
  usages: Usage[]
  /** Exposures that do not count in the targets: `${key}|${source}|${workout}` by plan version. */
  skips: Map<number, Map<string, Exposure>>
}

/** The next workout: the first upcoming day this week, else next week. */
export function nextDay(days: DayOutline[], thisWeek: string): DayOutline | null {
  const upcoming = days.filter((d) => d.status === 'upcoming')
  return [...upcoming.filter((d) => d.week === thisWeek).sort(inOrder), ...upcoming.filter((d) => d.week !== thisWeek).sort((a, b) => a.week.localeCompare(b.week) || inOrder(a, b))][0] ?? null
}

export function resolve(facts: PainFacts, world: World): Resolved {
  const week = weekStartOf(world.today)
  const next = nextDay(world.days, week)
  const episodes = facts.episodes.map((episode): EpisodeState => {
    const asks = episode.closedAt === null ? askState(episode, world.days, { today: world.today, nextId: next && dayId(next), skipped: facts.skippedAsks.get(episode.id) ?? new Set() }) : { passed: 0, ask: null, unanswered: false }
    return { episode, label: labelOf(episode, facts.episodes, asks.unanswered), count: episodesInWindow(episode, facts.episodes), asks }
  })
  const usages = facts.choices.map((c) => {
    const later = facts.choices.find((o) => !o.undone && o.episodeId === c.episodeId && o.key === c.key && o.id > c.id)
    return usageOf(c, facts.episodes.find((e) => e.id === c.episodeId)!, world, later)
  })
  const skips = new Map<number, Map<string, Exposure>>()
  for (const u of usages) {
    for (const s of u.skips) {
      const forVersion = skips.get(u.choice.version) ?? new Map<string, Exposure>()
      forVersion.set(`${u.choice.key}|${s.workout.sourceId}|${s.workout.id}`, s.kind)
      skips.set(u.choice.version, forVersion)
    }
  }
  return { episodes, usages, skips }
}

// ---- What the person and the plan see ----

export interface Adjustment { kind: 'lighter' | 'swap' | 'leave_out' | 'comeback'; choiceId: number; episodeId: number; joint: JointId; replacement: { id: string; name: string } | null; /** The person has not said the pain is gone. */ open: boolean }

/** The adjustments in force on days, by `week|index|key`; the most careful one per exercise is picked by the caller. */
export function adjustments(r: Resolved): Map<string, Adjustment[]> {
  const out = new Map<string, Adjustment[]>()
  const add = (day: DayOutline, a: Adjustment, key: string) => out.set(`${dayId(day)}|${key}`, [...(out.get(`${dayId(day)}|${key}`) ?? []), a])
  for (const u of r.usages) {
    const { joint, closedAt } = r.episodes.find((e) => e.episode.id === u.choice.episodeId)!.episode
    const base = { choiceId: u.choice.id, episodeId: u.choice.episodeId, joint, replacement: u.choice.replacement, open: closedAt === null }
    if (u.inForce) add(u.day!, { ...base, kind: u.choice.kind as Adjustment['kind'] }, u.choice.key)
    if (u.comeback) add(u.comeback, { ...base, kind: 'comeback' }, u.choice.key)
  }
  return out
}

export function adjustmentReason(a: Pick<Adjustment, 'kind' | 'joint' | 'open'>): string {
  const word = jointWord(a.joint)
  if (a.kind === 'comeback' && a.open) return `A little lighter, because you have not said your ${word} pain is gone`
  if (a.kind === 'comeback') return `First time back after ${word} pain`
  if (a.kind === 'lighter') return `Lighter because of your ${word} pain`
  if (a.kind === 'swap') return `Swapped because of your ${word} pain. Pick a weight that does not hurt`
  return `Left out because of your ${word} pain`
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
export const shortDay = (day: string) => `${Number(day.slice(8))} ${MONTHS[Number(day.slice(5, 7)) - 1]}`

/**
 * The short, dated notes an assistant gets: current only, no history and no warnings. A pain that ended is mentioned for
 * two weeks, and one nobody has confirmed lately says so. Heavy soreness is mentioned for a week.
 */
export function painNotes(r: Resolved, checks: PainFacts['checks'], today: string, tz: (ms: number) => string): string[] {
  const notes: string[] = []
  const latest = new Map<JointId, EpisodeState>()
  for (const s of r.episodes) latest.set(s.episode.joint, s)
  for (const [id] of JOINTS) {
    const s = latest.get(id)
    if (!s) continue
    const { episode: e } = s
    const joint = jointLabel(id)
    const last = lastOf(e)
    const again = s.count >= PAIN_RULES.returningEpisodes ? `, it has come back ${s.count} times in 6 weeks` : ''
    if (s.label === 'gone') {
      if (dayDiff(e.closedDay!, today) <= PAIN_RULES.endedNoteDays) notes.push(`${joint} pain ended ${shortDay(e.closedDay!)}${again}: plan normally`)
    } else if (s.label === 'unknown') {
      notes.push(`${joint} pain (${last.score}/10) not confirmed since ${shortDay(last.day)}: ask the person`)
    } else {
      notes.push(`${joint} pain reported ${shortDay(last.day)} (${last.score}/10), ${s.label.replace('_', '-')}${again}: plan around it`)
    }
  }
  for (const c of checks) {
    if (c.soreness === 'a_lot' && dayDiff(tz(c.at), today) <= PAIN_RULES.sorenessDays) notes.push(`Heavy muscle soreness reported ${shortDay(tz(c.at))}: it usually passes, no plan change needed`)
  }
  return notes
}

/** One line for very sore muscles, for 72 hours after the check. */
export const sorenessLine = (c: { at: number; soreness: Soreness | null }, now: number): string | null =>
  c.soreness === 'a_lot' && now - c.at <= PAIN_RULES.sorenessAdviceH * HOUR_MS
    ? 'Very sore muscles usually pass within a few days. Train other muscles, or go easier, if it still hurts.'
    : null
