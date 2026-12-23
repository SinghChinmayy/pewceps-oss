import type pg from 'pg'
import { localStamp } from '../views.js'
import type { MealType } from './mealtime.js'
import { isEstimate, NUTRIENTS, snapshot, totals, type ItemInput, type ItemSnapshot, type NutrientKey, type Nutrients, type Source } from './nutrients.js'
import { DraftError } from './drafts.js'
import { likelyDuplicates, type Duplicate } from './duplicates.js'
import { ConflictError, getMeal, mealsOn, saveMealOn, setDeleted, updateMealOn, type Meal } from './store.js'

/** What a reviewed meal keeps until it is confirmed: full-precision items, the instant and the day, exactly as shown. */
export interface MealDraft {
  type: MealType
  type_inferred: boolean
  at: string
  day: string
  time_zone: string
  /** The time is a guess, not what the person said; only for showing the review again. */
  time_inferred?: boolean
  note?: string
  logged_by?: string
  items: ItemInput[]
}

/** What a day or meal shows unless the person asks for everything. */
export const MACROS: NutrientKey[] = ['energy_kcal', 'protein_g', 'carbs_g', 'fat_g', 'fiber_g']

/** For showing only: whole numbers from 100, one decimal from 10, two from 1, three below. */
const sensible = (v: number) => {
  const places = v >= 100 ? 0 : v >= 10 ? 1 : v >= 1 ? 2 : 3
  return Math.round(v * 10 ** places) / 10 ** places
}

export function show(n: Nutrients, only?: NutrientKey[]): Nutrients {
  const out: Nutrients = {}
  for (const k of Object.keys(NUTRIENTS) as NutrientKey[]) if (n[k] !== undefined && (!only || only.includes(k))) out[k] = sensible(n[k]!)
  return out
}

const SOURCE_LABELS = { indb: 'INDB', usda: 'USDA', off: 'Open Food Facts', ifct: 'IFCT' } as const
export function sourceLabel(s: Source) {
  if (s.kind === 'personal') return 'Personal' as const
  if (s.kind === 'package_label') return 'Package label' as const
  if (s.kind === 'database') return SOURCE_LABELS[s.dataset!]
  return 'Estimate' as const
}

const num = (n: number) => String(Math.round(n * 100) / 100)

/** '1.5 katori (225 g)': the person's words first, then what they weigh or hold. */
export function portionText(p: ItemSnapshot['portion']): string {
  const own = p.unit.toLowerCase() === 'g' || p.unit.toLowerCase() === 'ml'
  const extra = [p.grams ? `${num(p.grams)} g` : '', p.ml ? `${num(p.ml)} ml` : ''].filter(Boolean)
  return own || !extra.length ? `${num(p.quantity)} ${p.unit}` : `${num(p.quantity)} ${p.unit} (${extra.join(', ')})`
}

/** `position` is what a correction refers to a food by. */
export function reviewItem(i: ItemSnapshot & { position?: number }, full: boolean) {
  const p = i.portion
  return {
    ...(i.position !== undefined ? { position: i.position } : {}),
    name: i.name,
    portion: portionText(p),
    quantity: p.quantity,
    unit: p.unit,
    ...(p.grams ? { grams: Number(num(p.grams)) } : {}),
    ...(p.ml ? { ml: Number(num(p.ml)) } : {}),
    portion_estimated: i.portion_estimated,
    source: sourceLabel(i.source),
    source_name: i.source.record_name ?? i.name,
    is_estimate: isEstimate(i),
    nutrients: show(i.nutrients, full ? undefined : MACROS),
  }
}

export const mealTotal = (items: ItemSnapshot[], full: boolean) => {
  const t = totals(items.map((i) => ({ nutrients: i.nutrients, estimated: isEstimate(i) })))
  return { nutrients: show(t.nutrients, full ? undefined : MACROS), incomplete: t.incomplete.filter((k) => full || MACROS.includes(k)).sort(), has_estimates: t.has_estimates }
}

/** A day's intake. Items are counted across meals, so a nutrient is incomplete when any item lacks it. */
export function summarizeDay(meals: Meal[], day: string, full: boolean) {
  const items = meals.flatMap((m) => m.items)
  const t = totals(items.map((i) => ({ nutrients: i.nutrients, estimated: isEstimate(i) })))
  const only = full ? undefined : MACROS
  return {
    day,
    meals: meals.length,
    nutrients: show(t.nutrients, only),
    incomplete: t.incomplete.filter((k) => !only || only.includes(k)).sort(),
    has_estimates: t.has_estimates,
    estimated_items: [...new Set(items.filter(isEstimate).map((i) => i.name))],
    // No targets are set up yet.
    targets: null,
  }
}

const timeOf = (m: { at: string; time_zone: string }) => localStamp(new Date(m.at), m.time_zone).slice(11)
const cap = (t: string) => t[0].toUpperCase() + t.slice(1)

/** 'Toor dal: 150 g' per food, for telling meals apart. */
export const foodLines = (items: ItemSnapshot[]) => items.map((i) => `${i.name}: ${portionText(i.portion)}`)

/** A meal as a short line for the person to recognise it by. */
export const mealLine = (m: Meal) => `${cap(m.type)} at ${timeOf(m)} on ${m.day}: ${foodLines(m.items).join(', ')}`

export const duplicateView = (d: Duplicate) => ({ meal_id: d.meal.id, type: d.meal.type, time: timeOf(d.meal), foods: foodLines(d.meal.items), logged_by: d.app })

const mealRef = (m: Meal) => ({ id: m.id, revision: m.revision, type: m.type, day: m.day, time: timeOf(m) })

/** Saves a reviewed meal exactly as shown, and returns it with the day's summary. */
export async function commitMeal(c: pg.PoolClient, { time_inferred: _, ...d }: MealDraft, logSeparately = false) {
  // Meals of a day are saved one at a time, so two assistants confirming at once cannot both pass the check below.
  await c.query('select pg_advisory_xact_lock(hashtext($1))', [`meals:${d.day}`])
  if (!logSeparately) {
    const [dup] = await likelyDuplicates(c, { day: d.day, at: new Date(d.at), type: d.type, items: d.items.map(snapshot) })
    if (dup) {
      throw new DraftError(
        `Nothing was saved: this looks like a meal that is already logged${dup.app ? ` by ${dup.app}` : ''}: ${mealLine(dup.meal)} (meal ${dup.meal.id}). ` +
          'Ask the person: use the existing meal (do nothing), log this one separately, or cancel. ' +
          'Only if they choose to log it separately, call confirm_save again with log_separately true; the review is still valid.',
      )
    }
  }
  const meal = await saveMealOn(c, { ...d, at: new Date(d.at) })
  return { meal: mealRef(meal), day: summarizeDay(await mealsOn(c, meal.day), meal.day, false) }
}

/** The whole new state of a meal as reviewed, and the revision it was prepared from. */
export interface MealChangeDraft {
  meal_id: number
  revision: number
  type: MealType
  type_inferred: boolean
  at: string
  day: string
  time_zone: string
  note: string | null
  items: ItemSnapshot[]
}

const CHANGED = 'That meal was changed or deleted after this review, so nothing was saved. Call prepare_meal_change again to see it as it is now.'

export async function commitMealChange(c: pg.PoolClient, d: MealChangeDraft) {
  const before = await getMeal(c, d.meal_id)
  try {
    const meal = await updateMealOn(c, d.meal_id, d.revision, { items: d.items, type: d.type, type_inferred: d.type_inferred, at: new Date(d.at), day: d.day, time_zone: d.time_zone, note: d.note })
    return {
      meal: mealRef(meal),
      day: summarizeDay(await mealsOn(c, meal.day), meal.day, false),
      ...(before && before.day !== meal.day ? { previous_day: summarizeDay(await mealsOn(c, before.day), before.day, false) } : {}),
    }
  } catch (e) {
    if (e instanceof ConflictError) throw new DraftError(CHANGED)
    throw e
  }
}

export const UNDO_HOURS = 1
/** Meals deleted longer ago than this are gone for good. */
export const PURGE_HOURS = 24

export async function commitMealDelete(c: pg.PoolClient, d: { meal_id: number; revision: number }) {
  // Locked first, so a change saved at the same moment is seen and not deleted unread.
  await c.query('select 1 from meals where id = $1 for update', [d.meal_id])
  const meal = await getMeal(c, d.meal_id)
  if (!meal || meal.revision !== d.revision) throw new DraftError(CHANGED.replace('prepare_meal_change', 'prepare_meal_delete'))
  await setDeleted(c, meal.id, true)
  // The person asked for these to go, so they do not linger past the Undo window.
  await c.query(`delete from meals where deleted_at < now() - make_interval(hours => $1)`, [PURGE_HOURS])
  const { rows } = await c.query(`select deleted_at + make_interval(hours => $2) as until from meals where id = $1`, [meal.id, UNDO_HOURS])
  return {
    deleted: { ...mealRef(meal), foods: foodLines(meal.items) },
    day: summarizeDay(await mealsOn(c, meal.day), meal.day, false),
    undo: { meal_id: meal.id, until: (rows[0].until as Date).toISOString() },
  }
}

export class UndoError extends Error {}

/** Brings a deleted meal back exactly as it was; a meal that is already back is fine. */
export async function undoMealDelete(c: pg.PoolClient, id: number) {
  const { rows } = await c.query('select deleted_at, deleted_at < now() - make_interval(hours => $2) as late from meals where id = $1 for update', [id, UNDO_HOURS])
  const m = rows[0]
  if (!m) throw new UndoError(`There is no meal ${id}; it may have been removed for good. Log it again if the person wants it.`)
  if (m.deleted_at && m.late) throw new UndoError(`Meal ${id} was deleted more than ${UNDO_HOURS} hour ago, so it cannot be restored. Log it again if the person wants it.`)
  const already = !m.deleted_at
  if (!already) await setDeleted(c, id, false)
  const meal = (await getMeal(c, id))!
  return { already_restored: already, meal: mealRef(meal), foods: foodLines(meal.items), day: summarizeDay(await mealsOn(c, meal.day), meal.day, false) }
}
