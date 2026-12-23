/**
 * What a drafted plan is checked against, and what the AI is asked for. Every number the checks and the prompt use is
 * in DRAFT, so they cannot drift apart. They are estimates from the programming research, to be tuned with real use.
 */
import * as z from 'zod'
import { PLAN_BASE, withEasierWeeks } from './plan.js'

export const DRAFT = {
  /** Training history sent to the AI and used to check weights: this many weeks back from today. */
  weeks: 12,
  /** The weeks the muscle volume is averaged over. */
  volumeWeeks: 4,
  /** Hard sets a week for one muscle: a main muscle counts 1 per set, a secondary one half. */
  maxHardSets: 20,
  secondaryShare: 0.5,
  /** A day may run this share over the session length before it is a problem. */
  sessionOver: 0.1,
  /** A weight may be this share above what the best recent set supports (Epley). */
  weightOver: 0.05,
  /** Exercises with their recent sets in the prompt, most used first. */
  historyExercises: 60,
  recentSessions: 3,
  noteMax: 500,
  reasonMax: 300,
  /** Problems listed to the AI, so a broken answer cannot make a huge prompt. */
  problemsMax: 12,
}

/** Not muscles: they say nothing about volume. */
export const isMuscle = (m: string | null): m is string => m !== null && !['cardio', 'full_body', 'other'].includes(m)

/** Hevy's equipment names that each preference allows. A missing name means no equipment. */
const EQUIPMENT: Record<string, string[]> = { full_gym: [], dumbbells: ['dumbbell', 'none'], bodyweight: ['none'] }

/** Whether the equipment preference allows an exercise that uses `equipment` (full gym allows everything). */
export function equipmentAllowed(preference: unknown, equipment: string | null): boolean {
  const allowed = EQUIPMENT[String(preference)]
  return !allowed?.length || allowed.includes(equipment ?? 'none')
}

/** What the AI answers: a plan without its start date (the person's accept sets that), and why it fits them. */
export const DRAFT_ANSWER = z.object({
  plan: withEasierWeeks(PLAN_BASE.omit({ starts_on: true })),
  reason: z.string().trim().min(1).max(DRAFT.reasonMax).describe("1 or 2 plain sentences to the person: why this plan fits them, using their real numbers"),
})
export type DraftAnswer = z.infer<typeof DRAFT_ANSWER>

/** Descriptions that tell an assistant to call a tool mean nothing to the AI helper, which has none. */
const toolHint = /find_exercises|get_workout_preferences|save_workout_plan/

function plain(node: unknown): unknown {
  if (Array.isArray(node)) return node.map(plain)
  if (node === null || typeof node !== 'object') return node
  return Object.fromEntries(
    Object.entries(node)
      .filter(([k, v]) => !(k === 'description' && typeof v === 'string' && toolHint.test(v)))
      .map(([k, v]) => [k, plain(v)]),
  )
}

/** The JSON Schema the helper gives the CLI. Without `$schema`: the CLI refuses a schema that names its dialect. */
export function schemaFor(answer: z.ZodType) {
  const { $schema: _, ...schema } = z.toJSONSchema(answer)
  return plain(schema)
}

export const draftSchema = () => schemaFor(DRAFT_ANSWER)
