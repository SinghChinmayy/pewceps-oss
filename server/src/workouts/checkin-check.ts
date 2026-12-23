/**
 * Checks the AI's answer for a weekly check-in. Everything the AI could fix is a problem, worded so it can act on it, and
 * sent back once. What the person gets is only ever an option made by code, with a summary and reasons the AI wrote.
 */
import * as z from 'zod'
import { PREVIOUS_ANSWER } from './ai-jobs.js'
import { DRAFT } from './draft-rules.js'
import { numbersIn, unknownNumbers } from './numbers.js'
import { CHECKIN_RULES, type Option } from './checkin-rules.js'
import type { Chosen } from './checkin-plan.js'

export const CHECKIN_ANSWER = z.object({
  summary: z.string().trim().min(1).max(500).describe('2 to 4 short, plain sentences to the person about how the week went and what matters next'),
  picks: z
    .array(
      z.object({
        option: z.string().trim().min(1).max(100).describe('The id of an option in OPTIONS'),
        choice: z.string().trim().min(1).max(200).optional().describe("For a swap: one of the option's choices, as written"),
        reason: z.string().trim().min(1).max(200).describe('One short, plain sentence: why this change'),
      }),
    )
    .max(CHECKIN_RULES.maxPicks),
})

/** What the person sees and chooses from: the AI's summary and its picks, with a swap's choice as an exercise id. */
export interface CheckinResult { summary: string; picks: { option: string; choice?: string; reason: string }[] }

export type Checked = { ok: true; result: CheckinResult } | { ok: false; problems: string[] }

/** Zero to five are always fine, in words or digits: they say "a couple of sets", not a fact. */
const FREE = 5

/**
 * The answer against the options. `data` is the prompt that was sent (so a number can be looked up), and `limits` says what
 * the picks together would break, as problems.
 */
export function checkAnswer(output: unknown, options: Option[], data: string, limits: (chosen: Chosen[]) => string[]): Checked {
  const parsed = CHECKIN_ANSWER.safeParse(output)
  if (!parsed.success) return { ok: false, problems: parsed.error.issues.map((i) => `${i.path.join('.') || 'answer'}: ${i.message}`).slice(0, DRAFT.problemsMax) }
  const { summary, picks } = parsed.data
  const problems: string[] = []
  const chosen: Chosen[] = []
  const used: Option[] = []
  picks.forEach((p, k) => {
    const where = `picks.${k}`
    const o = options.find((x) => x.id === p.option)
    if (!o) return void problems.push(`${where}: "${p.option}" is not an option in OPTIONS. Use an id exactly as it is listed.`)
    if (used.includes(o)) problems.push(`${where}: "${o.id}" is picked twice.`)
    const offered = o.choices?.find((c) => c.title === p.choice)
    if (!o.choices && p.choice !== undefined) problems.push(`${where}: ${o.id} has no choices, so leave choice out.`)
    else if (o.choices && p.choice === undefined) problems.push(`${where}: ${o.id} is a swap, so give choice: one of its choices.`)
    else if (o.choices && !offered) problems.push(`${where}: "${p.choice}" is not one of the choices of ${o.id}. Use one of them, written as listed.`)
    used.push(o)
    chosen.push({ option: o.id, choice: offered?.id })
  })

  if (used.some((o) => o.kind === 'easier_week') && used.some((o) => o.kind === 'add_set')) problems.push('Do not pick an easier week together with an option that adds a set.')
  const entries = new Map<string, string[]>()
  for (const o of new Set(used)) if (o.day !== undefined) entries.set(`${o.day}-${o.exercise}`, [...(entries.get(`${o.day}-${o.exercise}`) ?? []), o.id])
  for (const ids of entries.values()) if (ids.length > 1) problems.push(`${ids.join(' and ')} change the same exercise. Pick one of them.`)

  const known = new Set(numbersIn(data.split(`\n${PREVIOUS_ANSWER}`)[0]))
  const texts: [string, string][] = [['summary', summary], ...picks.map((p, k): [string, string] => [`picks.${k}.reason`, p.reason])]
  for (const [where, text] of texts) {
    const odd = unknownNumbers(text, known, FREE)
    if (odd.length) problems.push(`${where}: the numbers ${odd.join(', ')} are not in the data. Use only numbers that are in the message.`)
  }

  if (!problems.length) problems.push(...limits(chosen))
  if (problems.length) return { ok: false, problems: problems.slice(0, DRAFT.problemsMax) }
  return { ok: true, result: { summary, picks: picks.map((p, k) => ({ option: p.option, ...(chosen[k].choice ? { choice: chosen[k].choice } : {}), reason: p.reason })) } }
}
