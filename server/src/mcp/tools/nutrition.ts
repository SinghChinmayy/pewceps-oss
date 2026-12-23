/** Food: look it up, review and save personal foods, package labels and recipes, and the portion sizes they need. */
import * as z from 'zod'
import { commitMeal, commitMealChange } from '../../nutrition/meals.js'
import { commitDraft, createDraft, DraftError } from '../../nutrition/drafts.js'
import { commitFood, FoodError, FoodInput, reviewFood } from '../../nutrition/labels.js'
import { byRef, findFood, rememberChoice, type Candidate, type Ref } from '../../nutrition/lookup.js'
import { normalize } from '../../nutrition/names.js'
import { AmountError, Facts, known, unitKey, type NutrientKey, type Source } from '../../nutrition/nutrients.js'
import { KATORI_ML, setKatoriMl, setMeasure } from '../../nutrition/portions.js'
import { sharingEnabled, willShare } from '../../nutrition/off-contribution.js'
import { commitRecipe, RecipeError, reviewRecipe } from '../../nutrition/recipes.js'
import type { ToolContext } from '../server.js'
import { getSetting } from '../../settings.js'
import { ITEM, REF, resolveItems } from './items.js'
import { ok, READ, round, ToolError } from '../shared.js'

const FOOD_TYPE = z.enum(['packaged', 'indian_dish', 'indian_ingredient', 'other'])
const STATE = z.enum(['raw', 'cooked'])

const AMOUNT_OUT = z.object({ quantity: z.number(), unit: z.string(), grams: z.number().optional(), ml: z.number().optional() })
const NUTRIENT_VALUES = z.record(z.string(), z.number())
const PER100_OUT = z.object({ unit: z.enum(['g', 'ml']), nutrients: NUTRIENT_VALUES }).nullable()
const CHANGES = z.object({ food_id: z.number(), name: z.string(), changes: z.array(z.object({ nutrient: z.string(), from: z.number().nullable(), to: z.number().nullable() })).describe('null: not stated') }).optional()

const WRITE = { readOnlyHint: false, destructiveHint: false, idempotentHint: true, openWorldHint: false }

const OUT = {
  find: {
    status: z.enum(['match', 'choose', 'none']),
    remembered: z.boolean().describe('The first candidate is a choice the person made before'),
    failed: z.array(z.string()).describe('Food databases that could not be reached; their saved copies were used if any matched'),
    candidates: z.array(
      z.object({
        ref: REF,
        name: z.string(),
        brand: z.string().optional(),
        source: z.enum(['Your food', 'Package label', 'INDB', 'USDA', 'Open Food Facts', 'IFCT']),
        per100: z.object({ unit: z.enum(['g', 'ml']), energy_kcal: z.number().optional(), protein_g: z.number().optional(), carbs_g: z.number().optional(), fat_g: z.number().optional(), fiber_g: z.number().optional() }).nullable(),
        servings: z.array(AMOUNT_OUT).describe('Serving sizes this record lists, e.g. 1 bowl = 150 g'),
      }),
    ),
    katori_ml: z.number().optional().describe('The size of the person\'s katori, once they gave it; base any estimate of a katori\'s weight on it'),
  },
  remembered: { remembered: z.object({ name: z.string(), ref: REF }) },
  food: {
    status: z.literal('review'),
    draft_id: z.string(),
    expires_at: z.string(),
    review: z.object({
      name: z.string(),
      brand: z.string().optional(),
      barcode: z.string().optional(),
      aliases: z.array(z.string()),
      kind: z.enum(['package_label', 'personal']),
      serving: AMOUNT_OUT,
      stated: z.array(z.object({ nutrient: z.string(), value: z.number(), unit: z.string() })).describe('Exactly the values and units given'),
      per100: PER100_OUT,
      not_on_label: z.array(z.string()).describe('Usual nutrients that were not given; they stay blank, never 0'),
      warnings: z.array(z.string()),
      updates: CHANGES,
      will_share: z.boolean().optional().describe('True when saving will publish this label\'s product facts on Open Food Facts'),
    }),
    next: z.string(),
  },
  recipe: {
    status: z.enum(['ask', 'review']),
    questions: z.array(z.string()).optional().describe('Ask the person these, then call prepare_recipe again with the answers'),
    draft_id: z.string().optional(),
    expires_at: z.string().optional(),
    review: z
      .object({
        name: z.string(),
        aliases: z.array(z.string()),
        servings: z.number(),
        cooked_grams: z.number().optional(),
        ingredients: z.array(z.object({ name: z.string(), portion: AMOUNT_OUT, estimated: z.boolean(), nutrients: NUTRIENT_VALUES })),
        total: NUTRIENT_VALUES,
        per_serving: NUTRIENT_VALUES,
        per100: PER100_OUT,
        incomplete: z.array(z.string()).describe('Nutrients some ingredients do not state; left out of the recipe'),
        includes_estimates: z.boolean(),
        updates: CHANGES,
      })
      .optional(),
    next: z.string().optional(),
  },
  saved: {
    already_saved: z.boolean().describe('True when this review was confirmed before, so nothing new was saved'),
    saved: z.object({ food_id: z.number(), version_id: z.number(), created: z.boolean().describe('False when a new version of an existing food was added'), name: z.string(), sharing: z.enum(['queued', 'off', 'not_eligible']).optional().describe('A package label: queued to be shared with Open Food Facts, sharing is off, or this label cannot be shared (no valid barcode)') }).optional().describe('A food or recipe that was saved'),
    meal: z.object({ id: z.number(), revision: z.number(), type: z.string(), day: z.string(), time: z.string().describe('Local HH:MM') }).optional().describe('A meal that was saved or changed'),
    day: z.object({ day: z.string(), meals: z.number(), nutrients: NUTRIENT_VALUES, incomplete: z.array(z.string()), has_estimates: z.boolean(), estimated_items: z.array(z.string()), targets: z.null() }).optional().describe('That day so far, with the saved meal in it'),
    previous_day: z.object({ day: z.string(), meals: z.number(), nutrients: NUTRIENT_VALUES, incomplete: z.array(z.string()), has_estimates: z.boolean(), estimated_items: z.array(z.string()), targets: z.null() }).optional().describe('When a change moved the meal to another day: the day it left, as it is now'),
  },
  foods: {
    foods: z.array(
      z.object({
        id: z.number(),
        name: z.string(),
        brand: z.string().optional(),
        kind: z.enum(['personal', 'package_label', 'recipe']),
        basis: AMOUNT_OUT,
        macros: NUTRIENT_VALUES.describe('Energy, protein, carbs, fat and fibre for the basis, where stated'),
        updated: z.string(),
      }),
    ),
  },
  sharing: {
    enabled: z.boolean().describe('Whether confirmed package labels are shared with Open Food Facts'),
    paused: z.boolean().describe('True when Open Food Facts refused the account, so nothing is sent until it is changed in Settings'),
    contributions: z.array(
      z.object({
        food_id: z.number(),
        name: z.string(),
        barcode: z.string(),
        status: z.enum(['queued', 'sending', 'sent', 'unchanged', 'conflict', 'failed', 'cancelled']),
        error: z.string().optional(),
        updated: z.string(),
      }),
    ),
  },
  archived: { archived: z.object({ food_id: z.number(), name: z.string() }) },
  portion: {
    saved: z.enum(['katori', 'measure']),
    katori_ml: z.number().optional(),
    measure: z.object({ food: z.string(), unit: z.string(), grams: z.number(), ml: z.number().optional() }).optional(),
  },
}

const LABELS: Record<string, string> = { indb: 'INDB', usda: 'USDA', off: 'Open Food Facts', ifct: 'IFCT' }
function sourceLabel(s: Source) {
  if (s.kind === 'package_label') return 'Package label' as const
  if (s.kind === 'database') return LABELS[s.dataset!] as 'INDB' | 'USDA' | 'Open Food Facts' | 'IFCT'
  return 'Your food' as const
}

function compact(c: Candidate) {
  const n = c.per100?.nutrients ?? {}
  const pick = (k: 'energy_kcal' | 'protein_g' | 'carbs_g' | 'fat_g' | 'fiber_g', places: number) => (n[k] === undefined ? {} : { [k]: round(n[k], places) })
  return {
    ref: c.ref,
    name: c.name,
    ...(c.brand ? { brand: c.brand } : {}),
    source: sourceLabel(c.source),
    per100: c.per100 ? { unit: c.per100.unit, ...pick('energy_kcal', 0), ...pick('protein_g', 1), ...pick('carbs_g', 1), ...pick('fat_g', 1), ...pick('fiber_g', 1) } : null,
    servings: c.servings,
  }
}

/** Domain refusals become readable ToolErrors; anything else is a bug and stays one. */
export async function guard<T>(run: () => Promise<T>): Promise<T> {
  try {
    return await run()
  } catch (e) {
    if (e instanceof z.ZodError) throw new ToolError(z.prettifyError(e))
    if (e instanceof AmountError || e instanceof FoodError || e instanceof RecipeError || e instanceof DraftError) throw new ToolError(e.message)
    throw e
  }
}

const REVIEW_NEXT =
  'Show the person every value, the nutrients the label does not list, and every warning (and what it would change, if it updates a food). ' +
  'Only after they say yes, call confirm_save with draft_id. Do not save anything before that.'

const SHARE_NEXT =
  ' This label is set to be shared: when saved, its product facts (name, brand, barcode, serving and nutrients) are published on Open Food Facts, are public and cannot be withdrawn. Tell the person this before they confirm. Their meals, notes and names for foods are never shared.'

export function registerNutritionTools({ db, register }: ToolContext) {
  register(
    'find_food',
    {
      title: 'Find a food',
      description:
        'Looks a food up: the person\'s own foods and package labels first, then food databases. Pick food_type by what the person ate: ' +
        '"packaged" for a product with a brand or barcode (give barcode when you have it); "indian_dish" for a cooked Indian dish (dal tadka, aloo paratha); ' +
        '"indian_ingredient" for a raw or plain Indian ingredient (atta, toor dal, paneer); "other" for any other food or ingredient. ' +
        'Set restaurant true for food eaten out, so home recipes are not used. Give state (raw or cooked) when it matters. ' +
        'Result status: "match" means the first candidate is the food, use its ref. "choose" means several records differ in a way that changes the log: ' +
        'ask the person which one, then call remember_food_choice so it is not asked again. "none" means nothing was found: estimate only then, ' +
        'and label every nutrient you give as an estimate. Never mix the nutrients of two records for one food; one item uses one record. ' +
        'Candidates show a short summary per 100 g or ml; nutrients that a record does not state are left out of it, not zero.',
      inputSchema: z.object({
        name: z.string().trim().min(1).describe('The food as the person said it, e.g. "dal tadka" or "Amul butter"'),
        food_type: FOOD_TYPE,
        barcode: z.string().optional().describe('The barcode digits; with one, only that product is looked up'),
        brand: z.string().optional(),
        restaurant: z.boolean().optional().describe('True for restaurant or takeaway food'),
        state: STATE.optional(),
      }),
      outputSchema: z.object(OUT.find),
      annotations: { readOnlyHint: true, openWorldHint: true },
    },
    async (q) => {
      const r = await findFood(db, q)
      const katori = (await getSetting(db, 'portions'))?.katoriMl
      return ok({ status: r.status, remembered: !!r.remembered, failed: r.failed, candidates: r.candidates.map(compact), ...(katori ? { katori_ml: katori } : {}) })
    },
  )

  register(
    'remember_food_choice',
    {
      title: 'Remember a food choice',
      description:
        'Call this after the person picked one of the candidates from find_food, so the same name gives that food next time. ' +
        'Send the same name, food_type, restaurant, brand and state as the find_food call, and the chosen candidate\'s ref.',
      inputSchema: z.object({
        name: z.string().trim().min(1),
        food_type: FOOD_TYPE,
        restaurant: z.boolean().optional(),
        brand: z.string().optional(),
        state: STATE.optional(),
        ref: REF,
      }),
      outputSchema: z.object(OUT.remembered),
      annotations: WRITE,
    },
    async ({ ref, ...q }) => {
      if (!(await byRef(db, ref as Ref))) throw new ToolError('That food does not exist (or was archived), so it cannot be remembered. Use a ref from find_food.')
      await rememberChoice(db, q, ref as Ref)
      return ok({ remembered: { name: q.name, ref } })
    },
  )

  register(
    'prepare_food',
    {
      title: 'Review a package label or personal food',
      description:
        'For a food from a package label or a personal food. You read the photo or text in the chat; images are never sent here. ' +
        'Give the serving the values are for (e.g. quantity 1, unit "scoop", grams 32; or 100 g) and every nutrient as printed, with its unit. ' +
        'Leave out what the label does not print and never write 0 for it; only a printed 0 is 0. Not for restaurant dishes. ' +
        'Nothing is saved: you get a review (exact values, per 100 g, which usual nutrients are not on the label, warnings, and what it updates if the person already has this food) and a draft_id. ' +
        'If the review has will_share true, saving also publishes this label\'s product facts on Open Food Facts: tell the person before they confirm. Otherwise say nothing about sharing. ' +
        'Show it to the person, then call confirm_save only after they say yes.',
      inputSchema: FoodInput,
      outputSchema: z.object(OUT.food),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async (input, ctx) =>
      guard(async () => {
        const { review, draft } = await reviewFood(db, input)
        const share = await willShare(db, input)
        const saved = await createDraft(db, 'food', draft, ctx.http?.authInfo?.clientId ?? null)
        return ok({ status: 'review' as const, draft_id: saved.id, expires_at: saved.expires_at, review: { ...review, ...(share ? { will_share: true } : {}) }, next: REVIEW_NEXT + (share ? SHARE_NEXT : '') })
      }),
  )

  register(
    'prepare_recipe',
    {
      title: 'Review a recipe',
      description:
        'For a home recipe. List every ingredient with the quantity and unit the person used (g, cup, katori, piece ...) and exactly one of: ' +
        'ref (a record from find_food) or estimate (your own numbers, only when no record fits and after telling the person). ' +
        'Give servings, and cooked_grams only if the finished dish was weighed (raw weights are not cooked weight). ' +
        'If a portion needs asking (a katori size, the weight of a piece) the result is status "ask" with questions: ask the person, then call again with grams or ml filled in. Nothing is saved. ' +
        'Otherwise you get a review with a draft_id: nutrients that some ingredient does not state are listed as incomplete and left out. ' +
        'Show it to the person, then call confirm_save only after they say yes. An ingredient without energy, protein, carbs and fat is refused.',
      inputSchema: z.object({
        name: z.string().trim().min(1),
        aliases: z.array(z.string().trim().min(1)).optional(),
        servings: z.number().positive(),
        cooked_grams: z.number().positive().optional(),
        ingredients: z.array(ITEM).min(1).max(60),
      }),
      outputSchema: z.object(OUT.recipe),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async ({ name, aliases, servings, cooked_grams, ingredients }, ctx) =>
      guard(async () => {
        const { items, questions } = await resolveItems(db, ingredients)
        if (questions.length) return ok({ status: 'ask' as const, questions })
        const { review, draft } = await reviewRecipe(db, { name, aliases, servings, cooked_grams, ingredients: items })
        const saved = await createDraft(db, 'recipe', draft, ctx.http?.authInfo?.clientId ?? null)
        return ok({ status: 'review' as const, draft_id: saved.id, expires_at: saved.expires_at, review, next: REVIEW_NEXT })
      }),
  )

  register(
    'confirm_save',
    {
      title: 'Save a reviewed food, recipe, meal or meal change',
      description:
        'Saves exactly what prepare_food, prepare_recipe, prepare_meal or prepare_meal_change showed (a meal returns the saved meal and the day so far, and previous_day when a change moved it to another day). It never deletes: deletions use confirm_delete. Call it only after the person said yes to that review; never to "see what happens". If the meal card already saved it, do not call it again. ' +
        'A saved package label has sharing: "queued" (it will be sent to Open Food Facts later), "off" or "not_eligible". Safe to call again: a draft is saved once, and calling it again returns the first result with already_saved true. ' +
        'A draft lasts 24 hours and only the app that prepared it can save it. A food that matches one the person already has gets a new version; meals logged earlier keep the values they were logged with. ' +
        'If a similar meal is already logged (maybe by another app), a new meal is not saved and you get a refusal naming it: offer the person to use the existing meal, log separately, or cancel; ' +
        'only after they chose to log separately, call again with log_separately true. Never set log_separately on your own. A meal change fails with a message if the meal changed or was deleted since the review: prepare it again.',
      inputSchema: z.object({ draft_id: z.string().min(1), log_separately: z.boolean().optional().describe('Only after the person chose to log this meal separately from a similar one already logged') }),
      outputSchema: z.object(OUT.saved),
      annotations: WRITE,
    },
    async ({ draft_id, log_separately }, ctx) =>
      guard(async () => {
        const done = await commitDraft(db, draft_id, ctx.http?.authInfo?.clientId ?? null, {
          food: (c, payload) => commitFood(c, payload),
          recipe: (c, payload) => commitRecipe(c, payload),
          meal: (c, payload) => commitMeal(c, payload, log_separately === true),
          meal_change: (c, payload) => commitMealChange(c, payload),
        })
        const r = done.result as { meal?: unknown; day?: unknown; previous_day?: unknown; food_id?: number }
        if (r.meal) return ok({ already_saved: done.already_saved, meal: r.meal as never, day: r.day as never, ...(r.previous_day ? { previous_day: r.previous_day as never } : {}) })
        return ok({ already_saved: done.already_saved, saved: r as { food_id: number; version_id: number; created: boolean; name: string; sharing?: 'queued' | 'off' | 'not_eligible' } })
      }),
  )

  register(
    'list_my_foods',
    {
      title: 'My foods',
      description: 'The person\'s own foods (personal foods, package labels, recipes), newest first, not archived ones. query keeps those whose name, brand or other names contain all its words.',
      inputSchema: z.object({ query: z.string().optional() }),
      outputSchema: z.object(OUT.foods),
      annotations: READ,
    },
    async ({ query }) => {
      const { rows } = await db.query(
        `select f.id, f.name, f.brand, f.kind, f.aliases, v.facts, v.created_at
         from foods f join lateral (select facts, created_at from food_versions where food_id = f.id order by id desc limit 1) v on true
         where f.archived_at is null order by f.id desc`,
      )
      const want = normalize(query ?? '').split(' ').filter(Boolean)
      const foods = rows
        .filter((r) => {
          const hay = ` ${normalize([r.name, r.brand ?? '', ...r.aliases].join(' '))} `
          return want.every((w) => hay.includes(w))
        })
        .slice(0, 100)
        .map((r) => {
          const facts = Facts.parse(r.facts)
          const macros: Record<string, number> = {}
          const n = known(facts)
          for (const k of ['energy_kcal', 'protein_g', 'carbs_g', 'fat_g', 'fiber_g'] satisfies NutrientKey[]) if (n[k] !== undefined) macros[k] = round(n[k], 2)!
          return { id: r.id, name: r.name, ...(r.brand ? { brand: r.brand } : {}), kind: r.kind, basis: facts.basis, macros, updated: r.created_at.toISOString() }
        })
      return ok({ foods })
    },
  )

  register(
    'get_sharing_status',
    {
      title: 'Sharing with Open Food Facts',
      description:
        'Whether the package labels the person confirms are shared with Open Food Facts, and what happened to the ones already queued (the last 20, or those of one food). ' +
        'Status: queued (waiting or retrying), sent, unchanged (Open Food Facts already had it), conflict (it lists different values, so nothing was sent), failed (error says why), cancelled. ' +
        'Only for answering the person when they ask; sharing is off unless they switched it on in Settings.',
      inputSchema: z.object({ food_id: z.number().int().optional() }),
      outputSchema: z.object(OUT.sharing),
      annotations: READ,
    },
    async ({ food_id }) => {
      const account = await getSetting(db, 'off')
      const { rows } = await db.query(
        `select food_id, payload->>'name' as name, barcode, status, last_error, updated_at from off_contributions
         where ($1::int is null or food_id = $1) order by id desc limit 20`,
        [food_id ?? null],
      )
      return ok({
        enabled: await sharingEnabled(db),
        paused: Boolean(account?.pausedAt),
        contributions: rows.map((r) => ({ food_id: r.food_id, name: r.name, barcode: r.barcode, status: r.status, ...(r.last_error ? { error: r.last_error } : {}), updated: r.updated_at.toISOString() })),
      })
    },
  )

  register(
    'archive_food',
    {
      title: 'Archive a food',
      description:
        'Hides one of the person\'s foods from lookups and lists. Meals already logged keep their values. Ask the person first.',
      inputSchema: z.object({ food_id: z.number().int() }),
      outputSchema: z.object(OUT.archived),
      annotations: { readOnlyHint: false, destructiveHint: true, idempotentHint: true, openWorldHint: false },
    },
    async ({ food_id }) => {
      const { rows } = await db.query('update foods set archived_at = now() where id = $1 and archived_at is null returning name', [food_id])
      if (rows[0]) return ok({ archived: { food_id, name: rows[0].name as string } })
      const gone = await db.query('select name from foods where id = $1', [food_id])
      if (gone.rows[0]) return ok({ archived: { food_id, name: gone.rows[0].name as string } })
      throw new ToolError(`There is no food ${food_id}. Use an id from list_my_foods.`)
    },
  )

  register(
    'set_portion',
    {
      title: 'Save a portion size',
      description:
        `Saves the size of the person's katori (katori_ml, ${KATORI_ML.min} to ${KATORI_ML.max} ml), used for every food. ` +
        'Or saves a measure the person confirmed for one food (food, unit, grams, ml if known), e.g. 1 katori of dal = 160 g; it wins over the general katori size for that food. ' +
        'Give either katori_ml, or food with unit and grams.',
      inputSchema: z.object({
        katori_ml: z.number().optional(),
        food: z.string().trim().min(1).optional(),
        unit: z.string().trim().min(1).max(40).optional(),
        grams: z.number().positive().optional(),
        ml: z.number().positive().optional(),
      }),
      outputSchema: z.object(OUT.portion),
      annotations: WRITE,
    },
    async ({ katori_ml, food, unit, grams, ml }) => {
      if (katori_ml !== undefined) {
        if (food || unit || grams || ml) throw new ToolError('Give either katori_ml or a food measure, not both.')
        if (!(katori_ml >= KATORI_ML.min && katori_ml <= KATORI_ML.max)) throw new ToolError(`A katori is between ${KATORI_ML.min} and ${KATORI_ML.max} ml; ${katori_ml} ml looks wrong.`)
        await setKatoriMl(db, katori_ml)
        return ok({ saved: 'katori' as const, katori_ml })
      }
      if (!food || !unit || grams === undefined) throw new ToolError('Give katori_ml, or food with unit and grams.')
      await setMeasure(db, food, unit, grams, ml)
      return ok({ saved: 'measure' as const, measure: { food, unit: unitKey(unit), grams, ...(ml ? { ml } : {}) } })
    },
  )
}
