/**
 * The pain check as the web app uses it: what to show (GET), and the person's answers (POST). The rules are in pain.ts
 * and the stored rows in pain-store.ts. This file reads the rows, the plan and the workouts, puts the rules to work,
 * and checks every answer before it is stored. Advice only: nothing changes until the person chooses.
 */
import type { Db, Queryable } from '../db.js'
import { localStamp, weekOf } from '../views.js'
import { FIELDS, readPreferences } from './preferences.js'
import {
  adviceText, bandOf, checkTarget, exercisesOf, findDue, isJoint, JOINTS, jointLabel, KINDS, noteFor, PAIN_RULES, painNotes, SIGNS, sameExercise, SORENESS, sorenessLine, swapOptions, warningFor, WARNINGS,
  lighten, type Band, type ChoiceKind, type DayOutline, type ExerciseRef, type JointId, type Label, type Note, type Prescription, type Since, type SwapOption, type SwapSource, type WarningLevel,
} from './pain.js'
import { closeEpisode, deletePain, insertChoice, markLongTerm, recordCheck, reportAgain, skipAsk, undoChoice, type EpisodeResult, type JointReport } from './pain-store.js'
import { foldOf, load, type Context, type WorkoutRef } from './progress.js'
import type { StoredPlan } from './plan.js'
import { keyOf, type PlanExercise } from './sets.js'
import { inWeek, isAssisted, isEasier, stepFor, weekNumber } from './targets.js'

/** The answer was wrong: say why in plain words (HTTP 400). */
export class PainBad extends Error {}
/** There is no such workout, episode or choice (HTTP 404). */
export class PainMissing extends Error {}

const SINCE: Since[] = ['new', 'a_while', 'over_3_months']
const dayOf = (ctx: Context) => (ms: number) => localStamp(ms, ctx.tz).slice(0, 10)

interface DueView { week: string; index: number; name: string; date: string | null }
const dueView = (d: DayOutline): DueView => ({ week: d.week, index: d.index, name: d.name, date: d.date })

export interface PainView {
  timeZone: string
  hasPlan: boolean
  /** The workout to ask about, with what the form needs. */
  check: { workout: WorkoutRef; exercises: ExerciseRef[]; openJoints: JointId[] } | null
  warning: { level: WarningLevel; title: string; detail: string; signs: string[]; day: string } | null
  soreness: string | null
  /** The injuries chosen in Preferences, so "Add to injuries" can add to them. */
  injuries: string[]
  options: { joints: { id: JointId; label: string }[]; signs: { id: string; label: string; level: WarningLevel }[]; warnings: typeof WARNINGS }
  /** Joints with an open pain, worst labels first as they are in the joint list. */
  joints: {
    episodeId: number
    joint: JointId
    name: string
    label: Label
    note: Note | null
    from: string
    last: { day: string; score: number }
    exercises: string[]
    /** Offer "Add to injuries in Preferences": long-term, an option there, not chosen yet. */
    canAddInjury: boolean
  }[]
  /** "How is your joint?" */
  asks: { episodeId: number; joint: JointId; name: string; due: DueView; exercises: string[] }[]
  advice: {
    episodeId: number
    joint: JointId
    name: string
    exercise: ExerciseRef
    score: number
    band: Band
    text: string
    kinds: ChoiceKind[]
    /** The day a choice would cover; null when the plan has no more of it. */
    due: DueView | null
    /** What "Go lighter" would be. */
    lighter: Prescription | null
    swaps: SwapOption[]
  }[]
  history: { joint: JointId; name: string; label: Label; episodes: { id: number; label: Label; from: string; to: string | null; reports: { day: string; score: number }[] }[] }[]
}

/** The workout the form is about, as the web app shows workouts. */
const refOf = (ctx: Context, w: { sourceId: number; id: string; title: string | null; day: string; at: number }): WorkoutRef => ({ sourceId: w.sourceId, id: w.id, title: w.title, day: w.day, start: localStamp(w.at, ctx.tz) })

/** How often each exercise appears in the person's workouts. */
export function timesDone(ctx: Context): Map<string, number> {
  const counts = new Map<string, number>()
  for (const w of ctx.hevy) for (const id of new Set(w.exercises.flatMap((x) => (x.exerciseId ? [x.exerciseId] : [])))) counts.set(id, (counts.get(id) ?? 0) + 1)
  return counts
}

/** The catalogue as swaps see it. */
export async function swapCatalogue(db: Queryable): Promise<SwapSource[]> {
  return (await db.query('select id, title, type, equipment, primary_muscle from exercises')).rows.map((r) => ({ id: r.id, title: r.title, type: r.type, equipment: r.equipment, primary: r.primary_muscle }))
}

/** A plan entry with where it is: the first one that `match` accepts, in the given day or in any. */
function entryOf(plan: StoredPlan, match: (e: PlanExercise) => boolean, dayIndex?: number) {
  for (const [i, day] of plan.days.entries()) {
    if (dayIndex !== undefined && i !== dayIndex) continue
    const j = day.exercises.findIndex(match)
    if (j >= 0) return { dayIndex: i, j, exercise: day.exercises[j] }
  }
  return null
}

/**
 * The entry in the newest plan, else in the one still in force this week: a newer version that starts next week may drop
 * an exercise that is due again before then. An open pain has this week's version looked up already (resolvePain).
 */
const planEntry = (ctx: Context, match: (e: PlanExercise) => boolean) => entryOf(ctx.current!.plan, match) ?? entryOf(ctx.weekVersions.get(weekOf(ctx.today))!.plan, match)

export async function painView(db: Db): Promise<PainView> {
  const ctx = await load(db)
  const { pain, resolved, current } = ctx
  const { answers } = await readPreferences(db)
  const day = dayOf(ctx)
  const thisWeek = weekOf(ctx.today)
  const injuries = FIELDS.find((f) => f.key === 'injuries')!
  const chosen = Array.isArray(answers.injuries) ? answers.injuries : []

  const target = current ? checkTarget({ now: ctx.now, workouts: ctx.hevy, startsOn: current.plan.starts_on, checked: pain.checked, noChecksBefore: pain.noChecksBefore }) : null
  const recent = pain.checks.filter((c) => ctx.now - c.at <= PAIN_RULES.askWindowH * 3_600_000)
  const warned = recent.filter((c) => c.warning).at(-1)
  const sore = pain.checks.flatMap((c) => sorenessLine(c, ctx.now) ?? []).at(-1)
  const open = resolved.episodes.filter((s) => s.episode.closedAt === null)
  const names = (s: (typeof open)[number]) => [...new Map(s.episode.reports.flatMap((r) => r.exercises).map((x) => [x.key, x.name])).values()]

  const view: PainView = {
    timeZone: ctx.tz,
    hasPlan: current !== null,
    check: target ? { workout: refOf(ctx, target), exercises: exercisesOf(target), openJoints: open.map((s) => s.episode.joint) } : null,
    warning: warned ? { level: warned.warning!, ...WARNINGS[warned.warning!], signs: warned.signs.map((id) => SIGNS.find((s) => s.id === id)!.label), day: day(warned.at) } : null,
    soreness: sore ?? null,
    injuries: chosen,
    options: { joints: JOINTS.map(([id, label]) => ({ id, label })), signs: SIGNS, warnings: WARNINGS },
    joints: open.map((s) => {
      const last = s.episode.reports[s.episode.reports.length - 1]
      return {
        episodeId: s.episode.id,
        joint: s.episode.joint,
        name: jointLabel(s.episode.joint),
        label: s.label,
        note: noteFor(s.label, s.episode.joint, s.count),
        from: s.episode.reports[0].day,
        last: { day: last.day, score: last.score },
        exercises: names(s),
        canAddInjury: s.label === 'long_term' && injuries.options!.some(([id]) => id === s.episode.joint) && !chosen.includes(s.episode.joint),
      }
    }),
    asks: open.flatMap((s) => (s.asks.ask ? [{ episodeId: s.episode.id, joint: s.episode.joint, name: jointLabel(s.episode.joint), due: dueView(s.asks.ask), exercises: names(s) }] : [])),
    advice: [],
    history: [],
  }

  // Advice for the exercises of each open pain's latest report, until the person has chosen.
  if (current) {
    const catalogue = open.some((s) => bandOf(s.episode.reports.at(-1)!.score) === 'choose') ? await swapCatalogue(db) : []
    const planKeys = new Set(current.plan.days.flatMap((d) => d.exercises.map(keyOf)))
    const counts = timesDone(ctx)
    for (const s of open) {
      const last = s.episode.reports.at(-1)!
      if (last.warned) continue
      const band = bandOf(last.score)
      // Each plan exercise once, however many reports named it.
      const entries = new Map<string, NonNullable<ReturnType<typeof entryOf>>>()
      for (const ref of last.exercises) {
        const found = planEntry(ctx, (e) => sameExercise(ref, keyOf(e), e.name))
        if (found) entries.set(keyOf(found.exercise), found)
      }
      for (const [key, found] of entries) {
        if (pain.choices.some((c) => !c.undone && c.episodeId === s.episode.id && c.key === key && c.at >= last.at)) continue
        const due = band === 'carry_on' ? null : findDue(ctx.outlines, thisWeek, key, found.exercise.name)
        // "Lighter" is worked out on the day it would cover: in the version in force that week, with the sets that week asks.
        const dueVersion = due && ctx.known.get(due.version)!
        const at = dueVersion ? entryOf(dueVersion.plan, (e) => keyOf(e) === key, due.index) : null
        const info = found.exercise.exercise_id === undefined ? undefined : ctx.catalogue.get(found.exercise.exercise_id)
        const original = found.exercise.exercise_id !== undefined && info ? { id: found.exercise.exercise_id, title: found.exercise.name, type: info.type, equipment: info.equipment, primary: info.primary } : null
        view.advice.push({
          episodeId: s.episode.id,
          joint: s.episode.joint,
          name: jointLabel(s.episode.joint),
          exercise: { key, name: found.exercise.name },
          score: last.score,
          band,
          text: adviceText(band, s.episode.joint),
          kinds: due ? KINDS[band] : [],
          due: due ? dueView(due) : null,
          lighter: at && band === 'choose' ? lighten(inWeek(at.exercise, isEasier(dueVersion!.plan, weekNumber(dueVersion!.plan, due!.week))), foldOf(ctx, dueVersion!)[at.dayIndex][at.j].final, stepFor(at.exercise, ctx.hevy, info), isAssisted(info), PAIN_RULES.lighterCut, true) : null,
          swaps: band === 'choose' && due && original ? swapOptions({ original, catalogue, planKeys, avoid: String(answers.avoidExercises ?? ''), equipment: typeof answers.equipment === 'string' ? answers.equipment : undefined, timesDone: counts }) : [],
        })
      }
    }
  }

  for (const [id] of JOINTS) {
    const all = resolved.episodes.filter((s) => s.episode.joint === id)
    if (!all.length) continue
    view.history.push({
      joint: id,
      name: jointLabel(id),
      label: all[all.length - 1].label,
      episodes: all.map((s) => ({
        id: s.episode.id,
        label: s.label,
        from: s.episode.reports[0].day,
        to: s.episode.closedDay,
        reports: s.episode.reports.filter((r) => r.score > 0).map((r) => ({ day: r.day, score: r.score })),
      })),
    })
  }
  return view
}

// ---- The person's answers ----

const int = (v: unknown, min: number, max: number, what: string) => {
  if (typeof v !== 'number' || !Number.isInteger(v) || v < min || v > max) throw new PainBad(`${what} must be a whole number from ${min} to ${max}`)
  return v
}

/** The answer to "How did it feel?" for the workout asked about, or its skip. A second answer for the same workout changes nothing. */
export async function submitCheck(db: Db, body: any): Promise<void> {
  const sourceId = int(body.source_id, 1, 2 ** 31 - 1, 'The workout')
  const workoutId = typeof body.workout_id === 'string' ? body.workout_id : ''
  if (!workoutId || workoutId.length > 200) throw new PainBad('The workout is missing')
  const ctx = await load(db)
  const workout = ctx.hevy.find((w) => w.sourceId === sourceId && w.id === workoutId)
  if (!workout) throw new PainMissing('Workout not found')
  const now = new Date()

  if (body.skip === true) {
    await recordCheck(db, { sourceId, workoutId, skipped: true, pain: false, soreness: null, warning: null, signs: [], joints: [] }, now)
    return
  }
  if (typeof body.pain !== 'boolean') throw new PainBad('Say whether you had joint pain')
  if (!SORENESS.includes(body.soreness)) throw new PainBad('Say how sore your muscles are: none, some or a lot')
  const signs: unknown = body.signs ?? []
  if (!Array.isArray(signs) || !signs.every((s) => SIGNS.some((x) => x.id === s))) throw new PainBad('Unknown warning sign')
  const given: unknown = body.joints ?? []
  if (!Array.isArray(given) || given.length > JOINTS.length || (given.length > 0) !== body.pain) throw new PainBad(body.pain ? 'Pick the joints that hurt' : 'Joints can only be given with joint pain')

  const hurt = exercisesOf(workout)
  const openJoints = new Set(ctx.resolved.episodes.filter((s) => s.episode.closedAt === null).map((s) => s.episode.joint))
  const joints: JointReport[] = []
  for (const j of given) {
    if (!isJoint(j?.joint)) throw new PainBad('Unknown joint')
    if (joints.some((x) => x.joint === j.joint)) throw new PainBad(`${jointLabel(j.joint)} is there twice`)
    const name = jointLabel(j.joint)
    const score = int(j.score, 1, PAIN_RULES.scoreMax, `${name} pain`)
    const keys: unknown = j.exercises ?? []
    if (!Array.isArray(keys) || !keys.every((k) => hurt.some((h) => h.key === k))) throw new PainBad(`${name}: that exercise was not in this workout`)
    // Whether it is new is asked only when the joint has no open pain.
    if (!openJoints.has(j.joint) && !SINCE.includes(j.since)) throw new PainBad(`${name}: say whether it is new or you have had it a while`)
    joints.push({ joint: j.joint, score, exercises: hurt.filter((h) => keys.includes(h.key)), since: openJoints.has(j.joint) ? 'new' : j.since })
  }
  await recordCheck(db, { sourceId, workoutId, skipped: false, pain: body.pain, soreness: body.soreness, warning: warningFor(signs as string[]), signs: signs as string[], joints }, now)
}

async function episodeOf(ctx: Context, id: unknown) {
  const s = ctx.resolved.episodes.find((x) => x.episode.id === id)
  if (!s) throw new PainMissing('Pain not found')
  return s
}
/** Turns what the store says about an episode into the answer for the person. */
function must(result: EpisodeResult | 'ok') {
  if (result === 'missing') throw new PainMissing('Pain not found')
  if (result === 'closed') throw new PainBad('That pain has already ended')
}
const episodeId = (v: string) => (/^\d{1,9}$/.test(v) ? Number(v) : 0)

/** "Still sore" (with a score) or "Skip" on "How is your joint?". Skip with no question showing changes nothing. */
export async function answerEpisode(db: Db, id: string, body: any): Promise<void> {
  const s = await episodeOf(await load(db), episodeId(id))
  if (body.answer === 'skip') {
    if (s.asks.ask) await skipAsk(db, s.episode.id, s.asks.ask.week, s.asks.ask.index)
    return
  }
  if (body.answer !== 'sore') throw new PainBad('Answer with still sore, or skip')
  const score = int(body.score, 1, PAIN_RULES.scoreMax, 'The pain score')
  // Advice comes again for every exercise that was named before.
  const exercises = [...new Map(s.episode.reports.flatMap((r) => r.exercises).map((x) => [x.key, x])).values()]
  must(await reportAgain(db, s.episode.id, score, exercises, new Date()))
}

/** "Pain is gone", at any time. Ending it twice is the same as once. */
export async function episodeGone(db: Db, id: string): Promise<void> {
  must(await closeEpisode(db, episodeId(id), new Date()))
}

export async function episodeLongTerm(db: Db, id: string): Promise<void> {
  must(await markLongTerm(db, episodeId(id)))
}

/** The person's choice for one exercise of the latest report. It covers only the next time the exercise is due. */
export async function choose(db: Db, body: any): Promise<number> {
  const ctx = await load(db)
  const s = await episodeOf(ctx, int(body.episode_id, 1, 2 ** 31 - 1, 'The pain'))
  const { episode } = s
  must(episode.closedAt === null ? 'ok' : 'closed')
  const last = episode.reports.at(-1)!
  const band = bandOf(last.score)
  if (last.warned) throw new PainBad('There is no training advice after a warning sign')
  const kind: ChoiceKind = body.kind
  if (!KINDS[band].includes(kind)) throw new PainBad(band === 'carry_on' ? 'There is nothing to choose at this score' : 'That choice is not offered at this score')
  const key = typeof body.exercise_key === 'string' ? body.exercise_key : ''
  if (!ctx.current) throw new PainBad('There is no plan, so there is nothing to change')
  const found = planEntry(ctx, (e) => keyOf(e) === key)
  if (!found || !last.exercises.some((x) => sameExercise(x, key, found.exercise.name))) throw new PainBad('That exercise is not part of this report or not in your plan')
  const due = findDue(ctx.outlines, weekOf(ctx.today), key, found.exercise.name)
  if (!due) throw new PainBad('This exercise is not due again in your plan, so there is nothing to change')

  let replacement: { id: string; name: string } | null = null
  if (kind === 'swap') {
    const info = found.exercise.exercise_id === undefined ? undefined : ctx.catalogue.get(found.exercise.exercise_id)
    const answers = (await readPreferences(db)).answers
    const options = info
      ? swapOptions({
          original: { id: found.exercise.exercise_id!, title: found.exercise.name, type: info.type, equipment: info.equipment, primary: info.primary },
          catalogue: await swapCatalogue(db),
          planKeys: new Set(ctx.current!.plan.days.flatMap((d) => d.exercises.map(keyOf))),
          avoid: String(answers.avoidExercises ?? ''),
          equipment: typeof answers.equipment === 'string' ? answers.equipment : undefined,
          timesDone: timesDone(ctx),
        })
      : []
    const picked = options.find((o) => o.id === body.replacement_id)
    if (!picked) throw new PainBad('Pick one of the suggested exercises to swap in')
    replacement = { id: picked.id, name: picked.title }
  }

  // The same click twice is the same choice; a different one waits for an undo.
  const existing = ctx.pain.choices.find((c) => !c.undone && c.episodeId === episode.id && c.key === key && c.at >= last.at)
  if (existing) {
    if (existing.kind === kind && existing.replacement?.id === replacement?.id) return existing.id
    throw new PainBad('You already chose for this exercise. Undo that first to choose again')
  }
  return insertChoice(db, { episodeId: episode.id, version: due.version, key, name: found.exercise.name, kind, replacement, dueWeek: due.week, dueIndex: due.index }, new Date())
}

/** Undo a choice, or only the first time back after it. Undoing twice is the same as once. */
export async function undoPainChoice(db: Db, id: string, part: unknown): Promise<void> {
  if (part !== undefined && part !== 'choice' && part !== 'comeback') throw new PainBad('Undo the choice or the first time back')
  if (!(await undoChoice(db, episodeId(id), part ?? 'choice'))) throw new PainMissing('Choice not found')
}

export async function deletePainHistory(db: Db): Promise<void> {
  await deletePain(db, new Date())
}

/** Short, dated, current notes for assistants. No history, no warnings. */
export async function readPainNotes(db: Db): Promise<string[]> {
  const ctx = await load(db)
  return painNotes(ctx.resolved, ctx.pain.checks, ctx.today, dayOf(ctx))
}
