/** Correcting, extending and deleting a logged meal: prepare, confirm, and Undo. */
import * as z from 'zod'
import { transaction } from '../../db.js'
import { commitDraft, createDraft } from '../../nutrition/drafts.js'
import { commitMealDelete, foodLines, mealTotal, portionText, reviewItem, show, undoMealDelete, UndoError, type MealChangeDraft } from '../../nutrition/meals.js'
import { MEAL_TYPES, resolveMealTime } from '../../nutrition/mealtime.js'
import { ItemInput, snapshot, type ItemSnapshot, type Nutrients } from '../../nutrition/nutrients.js'
import { getMeal, mealsOn, type Meal } from '../../nutrition/store.js'
import { getTimeZone } from '../../settings.js'
import { localStamp, today } from '../../views.js'
import type { ToolContext } from '../server.js'
import { DAY, localInstant, ok, ToolError } from '../shared.js'
import { ITEM, resolveItems } from './items.js'
import { CARD_GUIDE, mealCardMeta } from '../meal-card.js'
import { RESIZE, resizeFoods } from './resize.js'
import { DAY_OUT, ITEM_OUT, NUTRIENT_VALUES, run, TIME, TOTAL_OUT, TYPE } from './meals.js'

const timeOf = (m: { at: string; time_zone: string }) => localStamp(new Date(m.at), m.time_zone).slice(11)

const CANDIDATE = z.object({ id: z.number(), day: z.string(), type: TYPE, time: z.string().describe('Local HH:MM'), foods: z.array(z.string()) })
const MEAL_VIEW = z.object({
  type: TYPE,
  type_inferred: z.boolean(),
  day: z.string(),
  time: z.string().describe('Local HH:MM'),
  time_zone: z.string(),
  note: z.string().nullable(),
  items: z.array(ITEM_OUT),
  total: TOTAL_OUT,
})
const MEAL_REF = z.object({ id: z.number(), revision: z.number(), type: z.string(), day: z.string(), time: z.string().describe('Local HH:MM') })

const OUT = {
  change: {
    status: z.enum(['ask', 'review']),
    questions: z.array(z.string()).optional().describe('Ask the person these, then call again with the answers; nothing was changed'),
    choices: z.array(z.string()).optional(),
    meals: z.array(CANDIDATE).optional().describe('The meals that fit; ask which one, then call again with meal_id'),
    draft_id: z.string().optional(),
    expires_at: z.string().optional(),
    review: z
      .object({
        meal_id: z.number(),
        before: MEAL_VIEW,
        after: MEAL_VIEW,
        changes: z.array(z.string()).describe('Plain lines, one per change'),
        total_change: NUTRIENT_VALUES.describe('The meal total after minus before'),
      })
      .optional(),
    next: z.string().optional(),
  },
  delete: {
    status: z.enum(['ask', 'review']),
    questions: z.array(z.string()).optional(),
    meals: z.array(CANDIDATE).optional(),
    draft_id: z.string().optional(),
    expires_at: z.string().optional(),
    review: z.object({ meal_id: z.number(), day: z.string(), type: TYPE, time: z.string(), foods: z.array(z.string()).describe('Each food with its portion'), total: TOTAL_OUT }).optional(),
    next: z.string().optional(),
  },
  deleted: {
    already_deleted: z.boolean().describe('True when this review was confirmed before'),
    deleted: MEAL_REF.extend({ foods: z.array(z.string()) }),
    day: DAY_OUT,
    undo: z.object({ meal_id: z.number(), until: z.string().describe('Undo works until this instant') }),
  },
  undone: { already_restored: z.boolean(), meal: MEAL_REF, foods: z.array(z.string()), day: DAY_OUT },
}

const FINDERS = {
  meal_id: z.number().int().optional().describe('The meal to use, from get_meals or an earlier question'),
  date: DAY.optional().describe('Find the meal by its date (default today) and type; with meal_id, leave this out'),
  type: TYPE.optional().describe('Find the meal by its type; with meal_id, leave this out'),
}

const CHANGE_NEXT =
  'If the app shows this review as a card, the person confirms there: do not repeat it in text or call confirm_save after the card saved it. Without a card: show the person the changes (changes), the meal before and after, and the change in the total. Only after they say yes, call confirm_save with draft_id. Do not change anything before that. ' +
  'If confirm_save says the meal changed meanwhile, call prepare_meal_change again.'
const DELETE_NEXT =
  'If the app shows this review as a card, the person deletes or cancels there: do not repeat it in text or call confirm_delete after the card did. Without a card: show the person exactly which meal this is: the date, the type, the time and each food with its portion. Offer two choices: Cancel or Delete. ' +
  'Only if they choose Delete, call confirm_delete with draft_id (confirm_save cannot delete). After it, tell them it is deleted and offer Undo (undo_meal_delete with the meal id), which works for one hour.'

/** The one meal a person means, by id or by date and type; several fit means asking which. */
async function findMeal(db: ToolContext['db'], q: { meal_id?: number; date?: string; type?: string }): Promise<{ meal: Meal } | { candidates: Meal[]; ask: string }> {
  if (q.meal_id !== undefined) {
    if (q.date || q.type) throw new ToolError('Give meal_id, or date and type, not both.')
    const meal = await getMeal(db, q.meal_id)
    if (!meal) throw new ToolError(`There is no meal ${q.meal_id} (it may be deleted). Look it up with get_meals.`)
    return { meal }
  }
  const day = q.date ?? today(await getTimeZone(db))
  const meals = (await mealsOn(db, day)).filter((m) => !q.type || m.type === q.type)
  if (!meals.length) throw new ToolError(`No meal found on ${day}${q.type ? ` of type ${q.type}` : ''}. Check with get_meals, and the date and type the person means.`)
  if (meals.length > 1) return { candidates: meals, ask: `Several meals fit (${day}${q.type ? `, ${q.type}` : ''}). Which one is it? Ask the person, then call again with its meal_id.` }
  return { meal: meals[0] }
}

const candidate = (m: Meal) => ({ id: m.id, day: m.day, type: m.type as (typeof MEAL_TYPES)[number], time: timeOf(m), foods: foodLines(m.items) })

const view = (m: { type: string; type_inferred: boolean; day: string; at: string; time_zone: string; note: string | null; items: ItemSnapshot[] }, full: boolean) => ({
  type: m.type as (typeof MEAL_TYPES)[number],
  type_inferred: m.type_inferred,
  day: m.day,
  time: timeOf(m),
  time_zone: m.time_zone,
  note: m.note,
  items: m.items.map((i, position) => reviewItem({ ...i, position }, full)),
  total: mealTotal(m.items, full),
})

/** Signed difference of two totals, rounded for showing. */
function delta(after: Nutrients, before: Nutrients, only: boolean): Nutrients {
  const keys = new Set([...Object.keys(after), ...Object.keys(before)]) as Set<keyof Nutrients>
  const diff: Nutrients = {}
  for (const k of keys) diff[k] = Math.abs((after[k] ?? 0) - (before[k] ?? 0))
  const shown = show(diff, only ? ['energy_kcal', 'protein_g', 'carbs_g', 'fat_g', 'fiber_g'] : undefined)
  for (const k of Object.keys(shown) as (keyof Nutrients)[]) if ((after[k] ?? 0) < (before[k] ?? 0)) shown[k] = -shown[k]!
  return shown
}

export function registerMealChangeTools({ db, register }: ToolContext) {
  register(
    'prepare_meal_change',
    {
      title: 'Review a change to a logged meal',
      description:
        'Shows a correction or addition to a meal that is already logged, for the person to check before it is saved. Nothing is changed yet. ' +
        'Corrections go by date and meal type (date default today, type), or by meal_id from get_meals: NOT simply the latest log. ' +
        'If several meals fit you get status "ask" with the candidates; and if it is unclear which meal "also had X" belongs to, ask the person before calling. ' +
        'add: foods to add, like prepare_meal items (use find_food first). change: new quantity and unit for a food by its position (from get_meals); it keeps that food\'s own stored values and source, only the portion is rescaled. ' +
        'remove: positions of foods to take out. Swapping a food is remove plus add. Removing every food is refused: that is a deletion (prepare_meal_delete). ' +
        'new_type, new_date, new_time (HH:MM local, never in the future) change the meal\'s type, day or time; a new date alone keeps the time, a new time alone keeps the day. note sets the note, null clears it. ' +
        'You get a review with before, after, changes and total_change, and a draft_id. Foods show macros; full true shows all nutrients. ' +
        CARD_GUIDE +
        'Call confirm_save only after the person says yes.',
      _meta: mealCardMeta,
      inputSchema: z.object({
        ...FINDERS,
        add: z.array(ITEM).min(1).max(40).optional(),
        change: z.array(RESIZE).min(1).optional(),
        remove: z.array(z.number().int().min(0)).min(1).optional(),
        new_type: TYPE.optional().describe('What the person says the meal was'),
        new_date: DAY.optional().describe('Move the meal to this day; never in the future'),
        new_time: TIME.optional().describe('Move the meal to this local time'),
        note: z.string().trim().min(1).max(500).nullable().optional().describe('null removes the note'),
        full: z.boolean().optional().describe('All nutrients in before and after, not only the macros'),
      }),
      outputSchema: z.object(OUT.change),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async (a, ctx) =>
      run(async () => {
        const found = await findMeal(db, a)
        if ('ask' in found) return ok({ status: 'ask' as const, questions: [found.ask], meals: found.candidates.map(candidate) })
        const meal = found.meal
        const full = !!a.full

        const resized = await resizeFoods(db, meal.items, a.change, a.remove, snapshot)
        const { items, lines } = resized
        const questions: string[] = resized.questions
        if (a.add) {
          const r = await resolveItems(db, a.add)
          questions.push(...r.questions)
          for (const i of r.items) {
            const s = snapshot(ItemInput.parse(i))
            items.push(s)
            lines.push(`Added: ${s.name}, ${portionText(s.portion)}`)
          }
        }

        // When and what kind: only what the person gave; the rest stays.
        const tz = meal.time_zone
        const cur = localStamp(new Date(meal.at), tz)
        let at = new Date(meal.at)
        let day = meal.day
        let choices: string[] | undefined
        if (a.new_date || a.new_time) {
          const when = resolveMealTime({ date: a.new_date ?? cur.slice(0, 10), time: a.new_time ?? cur.slice(11), now: new Date(), tz })
          if ('ask' in when) {
            questions.push(when.ask)
            choices = when.choices
          } else if (when.day !== meal.day || when.time !== cur.slice(11)) {
            at = await localInstant(db, when.day, when.time, tz)
            day = when.day
            if (when.day !== meal.day) lines.push(`Date: ${meal.day} → ${when.day}`)
            if (when.time !== cur.slice(11)) lines.push(`Time: ${cur.slice(11)} → ${when.time}`)
          }
        }
        if (questions.length) return ok({ status: 'ask' as const, questions, ...(choices ? { choices } : {}) })

        if (!items.length) throw new ToolError('That would remove every food, which is deleting the meal. Use prepare_meal_delete for that, or add a food to replace them.')
        const type = a.new_type ?? (meal.type as (typeof MEAL_TYPES)[number])
        if (type !== meal.type) lines.push(`Type: ${meal.type} → ${type}`)
        const note = a.note === undefined ? meal.note : a.note
        if (note !== meal.note) lines.push(note === null ? `Note removed (was "${meal.note}")` : meal.note === null ? `Note added: "${note}"` : `Note: "${meal.note}" → "${note}"`)
        if (!lines.length) throw new ToolError('Nothing would change: the meal already is as asked. Check the positions, quantities and times with get_meals.')

        const draft: MealChangeDraft = {
          meal_id: meal.id,
          revision: meal.revision,
          type,
          // A type the person gave is no longer a guess.
          type_inferred: a.new_type ? false : meal.type_inferred,
          at: at.toISOString(),
          day,
          time_zone: tz,
          note,
          items,
        }
        const saved = await createDraft(db, 'meal_change', draft, ctx.http?.authInfo?.clientId ?? null)
        const after = view(draft, full)
        const before = view(meal, full)
        // Totals are shown rounded; the difference is taken from unrounded sums.
        const diff = delta(sum(items), sum(meal.items), !full)
        return ok({
          status: 'review' as const,
          draft_id: saved.id,
          expires_at: saved.expires_at,
          review: { meal_id: meal.id, before, after, changes: lines, total_change: diff },
          next: CHANGE_NEXT,
        })
      }),
  )

  register(
    'prepare_meal_delete',
    {
      title: 'Review deleting a logged meal',
      description:
        'Shows which meal would be deleted, for the person to confirm. Nothing is deleted yet. Find it by meal_id (from get_meals) or by date (default today) and type, not simply the latest log; ' +
        'if several fit you get status "ask" with the candidates: ask the person which one. ' +
        'Show the person the exact date, type, time and each food with its portion, and offer Cancel or Delete. Only if they choose Delete, call confirm_delete with draft_id. ' +
        'After deleting, offer Undo (undo_meal_delete), which works for one hour. ' +
        CARD_GUIDE,
      _meta: mealCardMeta,
      inputSchema: z.object(FINDERS),
      outputSchema: z.object(OUT.delete),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async (a, ctx) =>
      run(async () => {
        const found = await findMeal(db, a)
        if ('ask' in found) return ok({ status: 'ask' as const, questions: [found.ask], meals: found.candidates.map(candidate) })
        const m = found.meal
        const saved = await createDraft(db, 'meal_delete', { meal_id: m.id, revision: m.revision }, ctx.http?.authInfo?.clientId ?? null)
        return ok({
          status: 'review' as const,
          draft_id: saved.id,
          expires_at: saved.expires_at,
          review: { meal_id: m.id, day: m.day, type: m.type as (typeof MEAL_TYPES)[number], time: timeOf(m), foods: foodLines(m.items), total: mealTotal(m.items, false) },
          next: DELETE_NEXT,
        })
      }),
  )

  register(
    'confirm_delete',
    {
      title: 'Delete a reviewed meal',
      description:
        'Deletes the meal that prepare_meal_delete showed. Call it only after the person chose Delete (not Cancel) on that review. It deletes nothing else and only works for deletion reviews. ' +
        'Safe to call again: a draft is used once and calling it again returns the first result. The result has undo: offer the person Undo (undo_meal_delete), valid for one hour. ' +
        'Meals deleted more than 24 hours ago are removed for good.',
      inputSchema: z.object({ draft_id: z.string().min(1) }),
      outputSchema: z.object(OUT.deleted),
      annotations: { readOnlyHint: false, destructiveHint: true, idempotentHint: true, openWorldHint: false },
    },
    async ({ draft_id }, ctx) =>
      run(async () => {
        const done = await commitDraft(db, draft_id, ctx.http?.authInfo?.clientId ?? null, { meal_delete: (c, payload) => commitMealDelete(c, payload) })
        return ok({ already_deleted: done.already_saved, ...(done.result as Omit<z.output<z.ZodObject<typeof OUT.deleted>>, 'already_deleted'>) })
      }),
  )

  register(
    'undo_meal_delete',
    {
      title: 'Undo a meal deletion',
      description:
        'Brings back a meal deleted with confirm_delete, exactly as it was. Works for one hour after deleting; later it refuses, and the meal would have to be logged again. ' +
        'Safe to call for a meal that is already back. Call it when the person asks to undo, with the meal id from the delete result.',
      inputSchema: z.object({ meal_id: z.number().int() }),
      outputSchema: z.object(OUT.undone),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false },
    },
    async ({ meal_id }) =>
      run(async () => {
        try {
          return ok(await transaction(db, (c) => undoMealDelete(c, meal_id)))
        } catch (e) {
          if (e instanceof UndoError) throw new ToolError(e.message)
          throw e
        }
      }),
  )
}

/** Unrounded sum of what the items state. */
function sum(items: ItemSnapshot[]): Nutrients {
  const out: Nutrients = {}
  for (const i of items) for (const [k, v] of Object.entries(i.nutrients)) out[k as keyof Nutrients] = (out[k as keyof Nutrients] ?? 0) + v
  return out
}
