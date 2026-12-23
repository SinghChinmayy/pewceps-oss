import * as z from 'zod'
import { transaction, type Db, type Queryable } from '../db.js'
import { DAY } from '../mcp/shared.js'
import { Facts, ItemInput, Source, isEstimate, snapshot, totals, type ItemSnapshot, type Totals } from './nutrients.js'

/** A meal changed since the caller read it, or is gone. */
export class ConflictError extends Error {}

const FOOD_KINDS = ['personal', 'package_label', 'recipe'] as const

export interface NewFood {
  kind: (typeof FOOD_KINDS)[number]
  name: string
  brand?: string
  barcode?: string
  aliases?: string[]
  facts: unknown
  source: unknown
  recipe?: RecipeSnapshot
}

/** What a recipe version keeps of its ingredients, so it can be shown again as it was. */
export interface RecipeSnapshot {
  servings: number
  cooked_grams?: number
  ingredients: ItemSnapshot[]
}

export async function saveFood(db: Db, food: NewFood): Promise<{ food_id: number; version_id: number }> {
  return transaction(db, (c) => saveFoodOn(c, food))
}

/** saveFood on a client that is already in a transaction. */
export async function saveFoodOn(c: Queryable, food: NewFood): Promise<{ food_id: number; version_id: number }> {
  const kind = z.enum(FOOD_KINDS).parse(food.kind)
  const facts = Facts.parse(food.facts)
  const source = Source.parse(food.source)
  const { rows } = await c.query('insert into foods (kind, name, brand, barcode, aliases) values ($1, $2, $3, $4, $5) returning id', [
    kind,
    food.name,
    food.brand ?? null,
    food.barcode ?? null,
    food.aliases ?? [],
  ])
  return { food_id: rows[0].id, version_id: await insertVersion(c, rows[0].id, facts, source, food.recipe) }
}

async function insertVersion(q: Queryable, foodId: number, facts: Facts, source: Source, recipe?: RecipeSnapshot): Promise<number> {
  const { rows } = await q.query('insert into food_versions (food_id, facts, source, recipe) values ($1, $2, $3, $4) returning id', [
    foodId,
    facts,
    source,
    recipe ?? null,
  ])
  return rows[0].id
}

/** A new label or recipe change adds a version; old versions and the meals that used them stay as they were. */
export async function addFoodVersion(db: Queryable, foodId: number, facts: unknown, source: unknown, recipe?: RecipeSnapshot): Promise<number> {
  return insertVersion(db, foodId, Facts.parse(facts), Source.parse(source), recipe)
}

/** A new version may also rename the food or change its brand, barcode and other names; omitted fields stay. */
export async function updateFood(c: Queryable, foodId: number, to: { name: string; brand?: string; barcode?: string; aliases?: string[] }) {
  await c.query(
    'update foods set name = $2, brand = coalesce($3, brand), barcode = coalesce($4, barcode), aliases = coalesce($5, aliases) where id = $1',
    [foodId, to.name, to.brand ?? null, to.barcode ?? null, to.aliases ?? null],
  )
}

export async function latestFood(db: Queryable, foodId: number) {
  const { rows } = await db.query(
    `select f.id, f.kind, f.name, f.brand, f.barcode, f.archived_at, v.id as version_id, v.facts, v.source
     from foods f join food_versions v on v.food_id = f.id
     where f.id = $1 order by v.id desc limit 1`,
    [foodId],
  )
  return (rows[0] as { id: number; kind: string; name: string; brand: string | null; barcode: string | null; archived_at: Date | null; version_id: number; facts: Facts; source: Source } | undefined) ?? null
}

const MealInput = z.strictObject({
  type: z.enum(['breakfast', 'lunch', 'dinner', 'snack']),
  type_inferred: z.boolean().default(false),
  at: z.date(),
  day: DAY,
  time_zone: z.string().min(1),
  note: z.string().optional(),
  logged_by: z.string().optional(),
  items: z.array(ItemInput).min(1),
})

const Items = z.array(ItemInput).min(1)

export interface Meal {
  id: number
  type: string
  type_inferred: boolean
  at: string
  day: string
  time_zone: string
  note: string | null
  logged_by: string | null
  revision: number
  created_at: string
  updated_at: string
  items: (ItemSnapshot & { position: number })[]
  totals: Totals
}

async function insertItems(c: Queryable, mealId: number, items: ItemSnapshot[]) {
  for (const [position, i] of items.entries()) {
    await c.query(
      `insert into meal_items (meal_id, position, name, portion, portion_estimated, facts, source, per100, nutrients)
       values ($1, $2, $3, $4, $5, $6, $7, $8, $9)`,
      [mealId, position, i.name, i.portion, i.portion_estimated, i.facts, i.source, i.per100, i.nutrients],
    )
  }
}

export async function saveMeal(db: Db, input: z.input<typeof MealInput>): Promise<Meal> {
  return transaction(db, (c) => saveMealOn(c, input))
}

/** saveMeal on a client that is already in a transaction, such as confirming a draft. */
export async function saveMealOn(c: Queryable, input: z.input<typeof MealInput>): Promise<Meal> {
  const m = MealInput.parse(input)
  // Snapshots first: an amount that cannot be compared refuses before anything is written.
  const items = m.items.map(snapshot)
  const { rows } = await c.query(
    `insert into meals (type, type_inferred, at, day, time_zone, note, logged_by)
     values ($1, $2, $3, $4, $5, $6, $7) returning id`,
    [m.type, m.type_inferred, m.at, m.day, m.time_zone, m.note ?? null, m.logged_by ?? null],
  )
  await insertItems(c, rows[0].id, items)
  return (await getMeal(c, rows[0].id))!
}

/** What a correction may change in a meal; a field left out stays as it is (note null clears it). */
export interface MealPatch {
  items?: ItemSnapshot[]
  type?: string
  type_inferred?: boolean
  at?: Date
  day?: string
  time_zone?: string
  note?: string | null
}

/** Updates a meal on a client that is already in a transaction, if nobody changed it since `revision`. */
export async function updateMealOn(c: Queryable, mealId: number, revision: number, patch: MealPatch): Promise<Meal> {
  const { rows } = await c.query('select * from meals where id = $1 for update', [mealId])
  const m = rows[0]
  if (!m || m.deleted_at) throw new ConflictError('That meal no longer exists.')
  if (m.revision !== revision) throw new ConflictError('That meal changed since it was read.')
  if (patch.items) {
    await c.query('delete from meal_items where meal_id = $1', [mealId])
    await insertItems(c, mealId, patch.items)
  }
  await c.query(
    `update meals set type = $2, type_inferred = $3, at = $4, day = $5, time_zone = $6, note = $7, revision = revision + 1, updated_at = now() where id = $1`,
    [
      mealId,
      patch.type ?? m.type,
      patch.type_inferred ?? m.type_inferred,
      patch.at ?? m.at,
      patch.day ?? m.day,
      patch.time_zone ?? m.time_zone,
      patch.note === undefined ? m.note : patch.note,
    ],
  )
  return (await getMeal(c, mealId))!
}

/** Replaces all items of a meal if nobody changed it since `revision`. */
export async function replaceItems(db: Db, mealId: number, revision: number, input: z.input<typeof Items>): Promise<Meal> {
  const items = Items.parse(input).map(snapshot)
  return transaction(db, (c) => updateMealOn(c, mealId, revision, { items }))
}

export async function getMeal(db: Queryable, id: number): Promise<Meal | null> {
  const { rows } = await db.query('select * from meals where id = $1 and deleted_at is null', [id])
  const m = rows[0]
  if (!m) return null
  const { rows: itemRows } = await db.query('select * from meal_items where meal_id = $1 order by position', [id])
  const items = itemRows.map((r) => ({
    position: r.position as number,
    name: r.name,
    portion: r.portion,
    portion_estimated: r.portion_estimated,
    facts: r.facts,
    source: r.source,
    per100: r.per100,
    nutrients: r.nutrients,
  }))
  return {
    id: m.id,
    type: m.type,
    type_inferred: m.type_inferred,
    at: m.at.toISOString(),
    day: m.day,
    time_zone: m.time_zone,
    note: m.note,
    logged_by: m.logged_by,
    revision: m.revision,
    created_at: m.created_at.toISOString(),
    updated_at: m.updated_at.toISOString(),
    items,
    totals: totals(items.map((i) => ({ nutrients: i.nutrients, estimated: isEstimate(i) }))),
  }
}

export async function mealsOn(db: Queryable, day: string): Promise<Meal[]> {
  const { rows } = await db.query('select id from meals where day = $1 and deleted_at is null order by at, id', [day])
  const meals: Meal[] = []
  // One at a time: db may be a transaction's single client.
  for (const r of rows) {
    const meal = await getMeal(db, r.id)
    if (meal) meals.push(meal)
  }
  return meals
}

/** Delete and Undo only flip deleted_at, so a restored meal is exactly what it was. False when nothing changed. */
export async function setDeleted(db: Queryable, id: number, deleted: boolean): Promise<boolean> {
  const { rowCount } = await db.query(
    deleted
      ? 'update meals set deleted_at = now() where id = $1 and deleted_at is null'
      : 'update meals set deleted_at = null where id = $1 and deleted_at is not null',
    [id],
  )
  return (rowCount ?? 0) > 0
}
