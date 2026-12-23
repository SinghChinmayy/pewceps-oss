/** Meals: review one, confirm it (confirm_save), read a meal or a whole day. */
import * as z from 'zod'
import { createDraft, openDraft, replaceDraft } from '../../nutrition/drafts.js'
import { duplicateView, mealTotal, reviewItem, summarizeDay, type MealDraft } from '../../nutrition/meals.js'
import { likelyDuplicates } from '../../nutrition/duplicates.js'
import { MEAL_TYPES, MealTimeError, resolveMealTime } from '../../nutrition/mealtime.js'
import { ItemInput, snapshot } from '../../nutrition/nutrients.js'
import { mealsOn } from '../../nutrition/store.js'
import { getTimeZone } from '../../settings.js'
import { localStamp, today } from '../../views.js'
import type { ToolContext } from '../server.js'
import { DAY, localInstant, ok, READ, ToolError } from '../shared.js'
import { guard } from './nutrition.js'
import { ITEM, resolveItems } from './items.js'
import { CARD_GUIDE, mealCardMeta } from '../meal-card.js'
import { RESIZE, resizeFoods } from './resize.js'

export const NUTRIENT_VALUES = z.record(z.string(), z.number())
export const TYPE = z.enum(MEAL_TYPES)
export const TIME = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, 'Use HH:MM, 24-hour')

export const ITEM_OUT = z.object({
  position: z.number().optional().describe('What prepare_meal_change refers to this food by (in get_meals and review output)'),
  name: z.string(),
  portion: z.string().describe('The portion in the person\'s words and its weight or volume, e.g. "1.5 katori (225 g)"'),
  quantity: z.number(),
  unit: z.string(),
  grams: z.number().optional(),
  ml: z.number().optional(),
  portion_estimated: z.boolean(),
  source: z.enum(['Personal', 'Package label', 'INDB', 'USDA', 'Open Food Facts', 'IFCT', 'Estimate']),
  source_name: z.string().describe('The name of the record the nutrients come from'),
  is_estimate: z.boolean().describe('The portion, the nutrients or an ingredient of it is an estimate'),
  nutrients: NUTRIENT_VALUES.describe('Only nutrients the source states; a missing one is unknown, not 0'),
})
export const TOTAL_OUT = z.object({
  nutrients: NUTRIENT_VALUES,
  incomplete: z.array(z.string()).describe('Nutrients some item does not state; the total is "at least" that'),
  has_estimates: z.boolean(),
})
export const DAY_OUT = z.object({
  day: z.string(),
  meals: z.number(),
  nutrients: NUTRIENT_VALUES,
  incomplete: z.array(z.string()).describe('Nutrients some item does not state; the total is "at least" that'),
  has_estimates: z.boolean(),
  estimated_items: z.array(z.string()),
  targets: z.null().describe('No targets are set up yet'),
})

export const DUPLICATE_OUT = z.object({
  meal_id: z.number(),
  type: TYPE,
  time: z.string().describe('Local HH:MM'),
  foods: z.array(z.string()).describe('Each food with its portion'),
  logged_by: z.string().nullable().describe('The app that logged it, when known'),
})

const OUT = {
  prepared: {
    status: z.enum(['ask', 'review']),
    questions: z.array(z.string()).optional().describe('Ask the person these, then call prepare_meal again with the answers; nothing was saved'),
    choices: z.array(z.string()).optional().describe('Offer these when asking what time the meal was'),
    draft_id: z.string().optional(),
    expires_at: z.string().optional(),
    review: z
      .object({
        type: TYPE,
        type_inferred: z.boolean().describe('The meal type is a guess, not what the person said'),
        day: z.string(),
        time: z.string().describe('Local HH:MM'),
        time_inferred: z.boolean().describe('The time is a guess, not what the person said'),
        time_zone: z.string(),
        items: z.array(ITEM_OUT),
        total: TOTAL_OUT,
        note: z.string().nullable(),
        possible_duplicates: z.array(DUPLICATE_OUT).describe('Meals already logged that look like this one; empty when none'),
      })
      .optional(),
    next: z.string().optional(),
  },
  meals: {
    day: z.string(),
    time_zone: z.string(),
    meals: z.array(
      z.object({
        id: z.number(),
        revision: z.number(),
        type: TYPE,
        type_inferred: z.boolean(),
        time: z.string().describe('Local HH:MM'),
        note: z.string().nullable(),
        items: z.array(ITEM_OUT),
        total: TOTAL_OUT,
      }),
    ),
  },
  day: DAY_OUT.shape,
}

const REVIEW_NEXT =
  'If the app shows this review as a card, the person confirms or edits it there: do not repeat the whole review in text, and do not call confirm_save after the card saved it. Without a card: ' +
  'show the person the meal: for each food its name, portion, calories and macros, and its source; then the meal total, the meal type, the date and the time, ' +
  'marking what is inferred (type_inferred, time_inferred) and what is an estimate. Micronutrients only if asked. Do not give confidence ratings. ' +
  'Only after they say yes to the whole meal, call confirm_save with draft_id. Do not save anything before that.'

const DUPLICATE_NEXT =
  ' possible_duplicates lists meals already logged that look like this one (possibly by another app). Tell the person and offer three choices: use the existing meal (do nothing), log this one separately, or cancel. ' +
  'Call confirm_save with log_separately true only after the person chose to log it separately; never set it on your own.'

/** Domain refusals become readable ToolErrors; MealTimeError is this module's. */
export const run = <T>(f: () => Promise<T>) =>
  guard(async () => {
    try {
      return await f()
    } catch (e) {
      if (e instanceof MealTimeError) throw new ToolError(e.message)
      throw e
    }
  })

/** A meal draft as the review the person sees; the same for prepare_meal and revise_meal_review. */
async function present(db: ToolContext['db'], d: MealDraft, saved: { id: string; expires_at: string }) {
  const shown = d.items.map(snapshot)
  const at = new Date(d.at)
  const duplicates = await likelyDuplicates(db, { day: d.day, at, type: d.type, items: shown })
  const review = {
    type: d.type,
    type_inferred: d.type_inferred,
    day: d.day,
    time: localStamp(at, d.time_zone).slice(11),
    time_inferred: d.time_inferred ?? false,
    time_zone: d.time_zone,
    items: shown.map((i, position) => reviewItem({ ...i, position }, true)),
    total: mealTotal(shown, true),
    note: d.note ?? null,
    possible_duplicates: duplicates.map(duplicateView),
  }
  return ok({ status: 'review' as const, draft_id: saved.id, expires_at: saved.expires_at, review, next: REVIEW_NEXT + (duplicates.length ? DUPLICATE_NEXT : '') })
}

export function registerMealTools({ db, register }: ToolContext) {
  register(
    'prepare_meal',
    {
      title: 'Review a meal',
      description:
        'Shows a meal for the person to check before it is saved. One meal per call: if one message holds several meals (breakfast and dinner), call once per meal and get one confirmation each. ' +
        'Use find_food first for each food and pass its ref on the item; give your own estimate (estimate) only when nothing fits, and say so. ' +
        'For restaurant food, call find_food with restaurant true, and do not offer to save restaurant dishes as reusable foods. ' +
        'When the amount comes from a photo, set estimated true and give grams, and let the person confirm or edit it. ' +
        'Never guess the size of a katori: leave grams out, and the person is asked once; save the answer with set_portion. ' +
        'Once its size is known (katori_ml), do not ask the person what a katori of a food weighs: estimate grams from that size and set estimated true. ' +
        'If a photo shows several people or portions and it is unclear whose plate it is, ask. Photos are never sent here; you read them in the chat. ' +
        'Infer raw or cooked from context and ask only if it is unclear. Ask about oil, ghee, sugar or toppings only when leaving them out would change the result much. ' +
        'Include drinks with calories; plain water only when asked. ' +
        'type is the meal the person named; type_hint is your guess from context (used over the clock, shown as inferred). date (YYYY-MM-DD) and time (HH:MM, local) only when the person gave them; otherwise leave them out. ' +
        'Nothing is saved. If a portion or the time needs asking, the result is status "ask" with questions (and choices for the time): ask the person, then call again with the answers. ' +
        'Otherwise you get a review and a draft_id. Show the person each food with its name, portion, calories and macros per food and its source, the meal total, the meal type, the date and the time, ' +
        'with inferred parts marked and estimates marked as such; full micronutrients only on request; no confidence ratings. Call confirm_save only after the person says yes to the whole meal. ' +
        'If possible_duplicates is not empty, a similar meal is already logged: offer to use the existing one (do nothing), log this one separately, or cancel. ' +
        CARD_GUIDE +
        'To correct or extend a meal that is already logged, use prepare_meal_change instead of logging it again.',
      _meta: mealCardMeta,
      inputSchema: z.object({
        items: z.array(ITEM).min(1).max(40),
        type: TYPE.optional().describe('The meal the person named'),
        type_hint: TYPE.optional().describe('Your guess from context, when the person did not name it'),
        date: DAY.optional().describe('YYYY-MM-DD, only if the person gave a day; never in the future'),
        time: TIME.optional().describe('HH:MM, 24-hour, local, only if the person gave a time'),
        note: z.string().trim().min(1).max(500).optional(),
      }),
      outputSchema: z.object(OUT.prepared),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async ({ items, type, type_hint, date, time, note }, ctx) =>
      run(async () => {
        const tz = await getTimeZone(db)
        const when = resolveMealTime({ type, type_hint, date, time, now: new Date(), tz })
        const resolved = await resolveItems(db, items)
        const questions = [...('ask' in when ? [when.ask] : []), ...resolved.questions]
        if (questions.length) return ok({ status: 'ask' as const, questions, ...('ask' in when ? { choices: when.choices } : {}) })
        if ('ask' in when) throw new Error('unreachable')

        const at = await localInstant(db, when.day, when.time, tz)
        const parsed = resolved.items.map((i) => ItemInput.parse(i))
        // An amount that cannot be compared refuses here, before a draft is stored.
        parsed.forEach(snapshot)
        const clientId = ctx.http?.authInfo?.clientId ?? null
        const draft: MealDraft = {
          type: when.type,
          type_inferred: when.type_inferred,
          at: at.toISOString(),
          day: when.day,
          time_zone: tz,
          time_inferred: when.time_inferred,
          ...(note ? { note } : {}),
          ...(clientId ? { logged_by: clientId } : {}),
          items: parsed,
        }
        return present(db, draft, await createDraft(db, 'meal', draft, clientId))
      }),
  )

  register(
    'revise_meal_review',
    {
      title: 'Correct a meal review',
      description:
        'Changes a review from prepare_meal that is not saved yet: the portion of a food (change, by position from the review: its new quantity and unit, the food keeps its own values and source, only the portion is rescaled), ' +
        'remove foods (remove, positions), the meal type, the date, the time (HH:MM local, never in the future) or the note (null removes it). Only what you pass changes. ' +
        'Use it for the person\'s text corrections while they review, instead of preparing the meal again. Adding or swapping a food still means calling prepare_meal again with all the foods. ' +
        'You get a new review with a NEW draft_id, shaped like prepare_meal\'s; the old draft_id can no longer be confirmed, so confirm only the latest one. ' +
        'If a portion or the time needs asking you get status "ask" and the old review stays valid. Removing every food is refused: prepare_meal again, or drop the review. ' +
        CARD_GUIDE +
        'Nothing is saved: call confirm_save only after the person says yes to the whole revised meal.',
      inputSchema: z.object({
        draft_id: z.string().min(1).describe('The draft_id of the review to change'),
        change: z.array(RESIZE).min(1).optional(),
        remove: z.array(z.number().int().min(0)).min(1).optional(),
        type: TYPE.optional().describe('What the person says the meal was'),
        date: DAY.optional().describe('YYYY-MM-DD; never in the future'),
        time: TIME.optional().describe('HH:MM, 24-hour, local'),
        note: z.string().trim().min(1).max(500).nullable().optional().describe('null removes the note'),
      }),
      outputSchema: z.object(OUT.prepared),
      _meta: mealCardMeta,
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async ({ draft_id, change, remove, type, date, time, note }, ctx) =>
      run(async () => {
        const clientId = ctx.http?.authInfo?.clientId ?? null
        const old = await openDraft<MealDraft>(db, draft_id, 'meal', clientId)
        const resized = await resizeFoods(db, old.items.map((i, position) => ({ ...i, position })), change, remove, (i) => i)
        const { items, lines, questions } = resized

        const tz = old.time_zone
        const cur = localStamp(new Date(old.at), tz)
        let at = new Date(old.at)
        let day = old.day
        let time_inferred = old.time_inferred ?? false
        let choices: string[] | undefined
        if (date || time) {
          const when = resolveMealTime({ type: type ?? old.type, date: date ?? cur.slice(0, 10), time: time ?? cur.slice(11), now: new Date(), tz })
          if ('ask' in when) {
            questions.push(when.ask)
            choices = when.choices
          } else if (when.day !== old.day || when.time !== cur.slice(11)) {
            at = await localInstant(db, when.day, when.time, tz)
            day = when.day
            if (time) time_inferred = false
            if (when.day !== old.day) lines.push(`Date: ${old.day} → ${when.day}`)
            if (when.time !== cur.slice(11)) lines.push(`Time: ${cur.slice(11)} → ${when.time}`)
          }
        }
        if (questions.length) return ok({ status: 'ask' as const, questions, ...(choices ? { choices } : {}) })

        if (!items.length) throw new ToolError('That would remove every food. Prepare the meal again with the foods the person wants, or drop this review.')
        if (type && (type !== old.type || old.type_inferred)) lines.push(`Type: ${old.type} → ${type}`)
        const newNote = note === undefined ? old.note : (note ?? undefined)
        if (newNote !== old.note) lines.push('Note')
        if (!lines.length) throw new ToolError('Nothing would change: the review already is as asked. Check the positions, quantities and times in it.')

        const { note: _n, ...rest } = old
        const draft: MealDraft = {
          ...rest,
          type: type ?? old.type,
          // A type the person gave is no longer a guess.
          type_inferred: type ? false : old.type_inferred,
          at: at.toISOString(),
          day,
          time_inferred,
          ...(newNote ? { note: newNote } : {}),
          items,
        }
        return present(db, draft, await replaceDraft(db, draft_id, 'meal', draft, clientId))
      }),
  )

  register(
    'get_meals',
    {
      title: 'Meals of a day',
      description:
        'The meals logged on a day (default today) in time order, each with its id, revision, type, time, note, foods (each with its position) and meal total. ' +
        'Foods show calories, protein, carbs, fat and fibre; full true shows every nutrient. A nutrient that is missing is unknown, not 0. Optional type keeps one kind of meal.',
      inputSchema: z.object({ date: DAY.optional(), type: TYPE.optional(), full: z.boolean().optional().describe('All nutrients, not only the macros') }),
      outputSchema: z.object(OUT.meals),
      annotations: READ,
    },
    async ({ date, type, full }) => {
      const tz = await getTimeZone(db)
      const day = date ?? today(tz)
      const meals = (await mealsOn(db, day)).filter((m) => !type || m.type === type)
      return ok({
        day,
        time_zone: tz,
        meals: meals.map((m) => ({
          id: m.id,
          revision: m.revision,
          type: m.type as (typeof MEAL_TYPES)[number],
          type_inferred: m.type_inferred,
          time: localStamp(new Date(m.at), m.time_zone).slice(11),
          note: m.note,
          items: m.items.map((i) => reviewItem(i, !!full)),
          total: mealTotal(m.items, !!full),
        })),
      })
    },
  )

  register(
    'get_day_nutrition',
    {
      title: 'Nutrition of a day',
      description:
        'What the person ate on a day (default today), added up across its meals: energy, protein, carbs, fat and fibre, or every nutrient with full true. ' +
        'Totals include estimates: say so when has_estimates is true (estimated_items names them). A nutrient listed in incomplete is a lower bound: say "at least". ' +
        'No targets are set up yet (targets is null): show intake only and do not invent a target. A day without meals has meals 0 and no nutrients, not zeros.',
      inputSchema: z.object({ date: DAY.optional(), full: z.boolean().optional().describe('All nutrients, not only the macros') }),
      outputSchema: z.object(OUT.day),
      annotations: READ,
    },
    async ({ date, full }) => {
      const day = date ?? today(await getTimeZone(db))
      return ok(summarizeDay(await mealsOn(db, day), day, !!full))
    },
  )
}
