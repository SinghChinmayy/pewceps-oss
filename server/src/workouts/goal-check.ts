/**
 * Checks the AI's answer for "Suggest my goals". Everything the AI could fix is a problem, worded so it can act on it, and
 * sent back once. The numbers it may use are the ones in the data it was sent, its own targets, and amounts worked out from
 * them. Lift numbers in a text are held to the numbers in the data too: whether a number is a lift target cannot be told
 * simply, so none may be invented.
 */
import * as z from 'zod'
import { PREVIOUS_ANSWER } from './ai-jobs.js'
import { DRAFT, schemaFor } from './draft-rules.js'
import { GOAL_RULES, type Direction, type GoalNumbers, type Range } from './goal-rules.js'
import { numbersIn, unknownNumbers } from './numbers.js'

export const GOAL_TEXT_MAX = 200
export const GOAL_WHY_MAX = 500
/** Small numbers (up to a dozen) say "a couple of", not a fact. */
const FREE = 12

export const GOAL_ANSWER = z.object({
  direction: z.enum(['lose', 'gain', 'hold']).describe('One of the allowed directions in RANGES'),
  block_weight_kg: z.number().min(1).max(500).nullable().describe('Target weight in 12 weeks, inside its range; null when there is no weight'),
  year_weight_kg: z.number().min(1).max(500).nullable().describe('Target weight in a year, inside its range; null when there is no weight'),
  block_goal: z.string().trim().min(1).max(GOAL_TEXT_MAX).describe('The goal for the next 12 weeks: concrete and measurable'),
  year_goal: z.string().trim().min(1).max(GOAL_TEXT_MAX).describe('The goal for the next year: concrete and measurable'),
  why: z.string().trim().min(1).max(GOAL_WHY_MAX).describe('2 to 4 short plain sentences to the person, with their real numbers and the weekly pace'),
})
export const goalSchema = () => schemaFor(GOAL_ANSWER)

export interface GoalResult { direction: Direction; blockWeightKg: number | null; yearWeightKg: number | null; blockGoal: string; yearGoal: string; why: string }
export type Checked = { ok: true; result: GoalResult } | { ok: false; problems: string[] }

/** Words about food and eating: no advice of that kind is given. */
const EATING = /\b(calor\w*|kcal|diet\w*|fasting|fasted|starv\w*|macros?|carbs?|carbohydrates?|protein|eat|eats|eating|food|foods|meals?|cleanse|detox)\b/i

const decimals = (n: number) => [Math.round(n * 100) / 100, Math.round(n * 10) / 10, Math.round(n)]

/** The targets, the amounts between the weight now and them, and the weekly pace of each. */
function derived(now: number, block: number, year: number): number[] {
  const weeks = GOAL_RULES.weeks
  const [b, y, between] = [Math.abs(now - block), Math.abs(now - year), Math.abs(year - block)]
  return [block, year, b, y, between, b / weeks.block, y / weeks.year, between / (weeks.year - weeks.block)].flatMap(decimals)
}

const inside = (v: number, r: Range) => v >= r.min && v <= r.max

/**
 * The answer against the numbers Pewceps worked out. `data` is the prompt that was sent, so a number in a text can be looked up.
 */
export function checkGoals(output: unknown, numbers: GoalNumbers, data: string): Checked {
  const parsed = GOAL_ANSWER.safeParse(output)
  if (!parsed.success) return { ok: false, problems: parsed.error.issues.map((i) => `${i.path.join('.') || 'answer'}: ${i.message}`).slice(0, DRAFT.problemsMax) }
  const a = parsed.data
  const problems: string[] = []
  const now = numbers.weight?.kg ?? null

  if (!numbers.allowed.includes(a.direction)) {
    problems.push(`direction: "${a.direction}" is not allowed. Use ${numbers.allowed.map((d) => `"${d}"`).join(' or ')}${numbers.fixed ? ' (the person fixed their direction)' : ''}.`)
  }
  const course = numbers.courses?.[a.direction]
  const targets: [string, number | null, Range | undefined, string][] = [
    ['block_weight_kg', a.block_weight_kg, course?.block, '12 weeks'],
    ['year_weight_kg', a.year_weight_kg, course?.year, 'a year'],
  ]
  for (const [name, value, range, when] of targets) {
    if (now === null) {
      if (value !== null) problems.push(`${name}: there is no weight, so use null.`)
    } else if (value === null) problems.push(`${name}: give a weight in kg.`)
    else if (range && !inside(value, range)) problems.push(`${name}: ${value} kg is outside the range for ${a.direction} in ${when}, ${range.min} to ${range.max} kg.`)
  }
  if (a.block_weight_kg !== null && a.year_weight_kg !== null && (a.direction === 'lose' ? a.year_weight_kg > a.block_weight_kg : a.direction === 'gain' && a.year_weight_kg < a.block_weight_kg)) {
    problems.push(`year_weight_kg: for ${a.direction} the year target must not be ${a.direction === 'lose' ? 'above' : 'below'} the 12-week target.`)
  }

  const known = new Set(numbersIn(data.split(`\n${PREVIOUS_ANSWER}`)[0]))
  if (now !== null && a.block_weight_kg !== null && a.year_weight_kg !== null) for (const n of derived(now, a.block_weight_kg, a.year_weight_kg)) known.add(n)
  for (const [where, text] of [['block_goal', a.block_goal], ['year_goal', a.year_goal], ['why', a.why]] as const) {
    if (/[\x00-\x1f\x7f]/.test(text)) problems.push(`${where}: use plain text on one line.`)
    const word = text.match(EATING)?.[0]
    if (word) problems.push(`${where}: do not write about food, eating, calories or diets ("${word}").`)
    const odd = unknownNumbers(text, known, FREE)
    if (odd.length) problems.push(`${where}: the numbers ${odd.join(', ')} are not in the data. Use only numbers from the message, your targets, the change to a target, the weekly pace, dates and numbers up to ${FREE}.`)
  }

  if (problems.length) return { ok: false, problems: problems.slice(0, DRAFT.problemsMax) }
  return { ok: true, result: { direction: a.direction, blockWeightKg: a.block_weight_kg, yearWeightKg: a.year_weight_kg, blockGoal: a.block_goal, yearGoal: a.year_goal, why: a.why } }
}
