/**
 * The recovery card as the web app uses it: the score with its parts (GET), the question "Make today's workout easier?" and the
 * person's answer (POST). The rules are in recovery-rules.ts, the readings in recovery-facts.ts, and what "easier" does to the
 * day in progress.ts (it is a plain row, so the week, the Hevy routine, assistants and the check-in all see the same).
 * Nothing changes without an explicit yes, a yes covers today only, and it never changes the plan.
 */
import type { Queryable } from '../db.js'
import { weekOf } from '../views.js'
import { buildWeek, load, nextWorkout, workoutUnder, type Context } from './progress.js'
import { recoveryInput } from './recovery-facts.js'
import { recovery, type Level, type Part } from './recovery-rules.js'
import { readAnswer, removeAnswer, saveAnswer, type RecoveryChoice, type RecoveryRow } from './recovery-store.js'

/** The request does not fit what the card shows now (HTTP 409). */
export class RecoveryConflict extends Error {}

export interface RecoveryView {
  /** The person's local day it is about. */
  day: string
  score: number | null
  level: Level | null
  parts: Part[]
  /** The plan day to ask about; null when nothing is to be asked. In an easier week the sets are already fewer, so only the weights go down. */
  question: { version: number; index: number; name: string; easierWeek: boolean } | null
  /** What the person chose today for the plan day they are on. */
  answer: { choice: RecoveryChoice; name: string; canUndo: boolean } | null
  hasPlan: boolean
}

/** The score of today and what to ask. The score is worked out for `ctx.today`; the answer is checked against the same state. */
async function state(db: Queryable, ctx: Context): Promise<{ view: RecoveryView; mine: RecoveryRow | null }> {
  const day = ctx.today
  const result = recovery(await recoveryInput(db, ctx, day))
  const view: RecoveryView = { day, score: result.score, level: result.level, parts: result.parts.map((p) => ({ ...p, value: p.value === null ? null : Math.round(p.value) })), question: null, answer: null, hasPlan: ctx.current !== null }
  if (!ctx.current) return { view, mine: null }

  // A plan means a version, so this week has a view.
  const shown = (await buildWeek(db, ctx, weekOf(day)))!
  const next = await nextWorkout(db, ctx, shown)
  const row = await readAnswer(db, day)
  const mine = row !== null && row.version === shown.version && row.index < shown.days.length
  if (mine) view.answer = { choice: row.choice, name: shown.days[row.index].name, canUndo: (await workoutUnder(db, ctx, row)) === null }

  // The next workout has to be today's: dated today, or one that can be done any day of this week.
  const today = next !== null && next.week === shown.from && (next.date === day || next.date === null)
  const answered = mine && row.index === next?.index
  if (result.level === 'low' && today && !answered && !ctx.hevy.some((w) => w.day === day)) view.question = { version: shown.version!, index: next.index, name: next.name, easierWeek: shown.easier }
  return { view, mine: mine ? row : null }
}

export async function recoveryView(db: Queryable): Promise<RecoveryView> {
  return (await state(db, await load(db))).view
}

export interface Answer { day: string; version: number; index: number; choice: RecoveryChoice }

const NOT_CURRENT = 'This question is no longer current.'

/**
 * The person's answer. The question has to be showing for exactly these values. The same answer twice is one answer, a
 * different one waits for an undo, and an answer left from another plan version or day (the plan changed in between) is replaced.
 */
export async function answerRecovery(db: Queryable, { day, version, index, choice }: Answer): Promise<void> {
  const ctx = await load(db)
  if (day !== ctx.today) throw new RecoveryConflict(NOT_CURRENT)
  const { view, mine } = await state(db, ctx)
  // The answer that stands for this plan day: the same one again is fine, another one is not.
  const stands = (row: RecoveryRow) => {
    if (row.choice !== choice) throw new RecoveryConflict('You already answered. Undo that first to answer again.')
  }
  if (mine?.version === version && mine.index === index) return stands(mine)
  if (view.question?.version !== version || view.question.index !== index) throw new RecoveryConflict(NOT_CURRENT)
  // Two answers at once: the first one stands.
  stands(await saveAnswer(db, { day, version, index, choice, score: view.score! }, new Date()))
}

/** Takes today's answer back, so the question shows again. Only today's, and only while no workout was done under it. Twice is once. */
export async function undoRecovery(db: Queryable, day: string): Promise<void> {
  const ctx = await load(db)
  if (day !== ctx.today) throw new RecoveryConflict("Only today's answer can be undone.")
  const row = await readAnswer(db, day)
  if (!row) return
  if (await workoutUnder(db, ctx, row)) throw new RecoveryConflict('You already did this workout, so the answer stays.')
  await removeAnswer(db, row)
}
