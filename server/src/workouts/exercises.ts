/**
 * Hevy's exercise list, kept in the exercises table so a plan can name exercises by id, and so assistants can look
 * exercises up. Plans refer to the ids, so rows are never deleted.
 */
import type { Db, Queryable } from '../db.js'
import * as hevy from '../hevy.js'
import type { Plan } from './plan.js'

const HOUR_MS = 3600_000
const DAY_MS = 24 * HOUR_MS

/** The refresh is tracked like a sync job, so a new Hevy account starts it again (Syncer.connectionChanged). */
const STATE = `provider = 'hevy' and type = 'exercises'`
const HEVY_WORKOUTS = `source_id in (select id from sources where provider = 'hevy')`

/** Whether a stored Hevy workout uses an exercise id the list does not have. */
const unknownIdInHistory = async (db: Queryable) =>
  (
    await db.query(
      `select 1 from workouts w, jsonb_path_query(w.raw, '$.exercises[*].exercise_template_id') t
       where w.${HEVY_WORKOUTS} and jsonb_typeof(t) = 'string'
         and not exists (select 1 from exercises x where x.id = t #>> '{}') limit 1`,
    )
  ).rowCount === 1

const text = (v: unknown) => (typeof v === 'string' ? v : null)

/**
 * Reads the list from Hevy when it is due: over 24 hours old, a full re-read of workouts, or a stored workout uses an
 * id we lack. Apart from a full re-read, at most once an hour, so a failing Hevy or an id it never lists cannot cause
 * a request on every sync. Throws when Hevy fails; the caller must not let that fail the workout sync.
 */
export async function refreshCatalogue(db: Db, apiKey: string, full: boolean, checkStale: () => void): Promise<void> {
  const { rows } = await db.query(`select last_success, last_attempt from sync_state where ${STATE}`)
  const age = (at: Date | null | undefined) => (at ? Date.now() - at.getTime() : Infinity)
  const triedLately = age(rows[0]?.last_attempt) < HOUR_MS
  if (!full && (triedLately || (age(rows[0]?.last_success) < DAY_MS && !(await unknownIdInHistory(db))))) return

  await db.query(
    `insert into sync_state (provider, type, last_attempt) values ('hevy', 'exercises', now())
     on conflict (provider, type) do update set last_attempt = now()`,
  )
  const { items, missing } = await hevy.listAll(apiKey, '/v1/exercise_templates', 'exercise_templates', {}, 100)
  if (missing) return
  const list = new Map<string, Record<string, unknown>>()
  for (const x of items) {
    if (typeof x?.id !== 'string' || !x.id || typeof x.title !== 'string') throw new Error('Unexpected Hevy exercise: no id or title')
    list.set(x.id, {
      id: x.id,
      title: x.title,
      type: text(x.type),
      primary_muscle: text(x.primary_muscle_group),
      secondary_muscles: Array.isArray(x.secondary_muscle_groups) ? x.secondary_muscle_groups.filter((m: unknown) => typeof m === 'string') : [],
      equipment: text(x.equipment),
      is_custom: x.is_custom === true,
    })
  }
  // The connection may have changed while Hevy was answering; then this is another person's list.
  checkStale()
  await db.query(
    `insert into exercises (id, title, type, primary_muscle, secondary_muscles, equipment, is_custom)
     select id, title, type, primary_muscle, secondary_muscles, equipment, is_custom
     from jsonb_to_recordset($1::jsonb) as x(id text, title text, type text, primary_muscle text, secondary_muscles text[], equipment text, is_custom boolean)
     on conflict (id) do update set title = excluded.title, type = excluded.type, primary_muscle = excluded.primary_muscle,
       secondary_muscles = excluded.secondary_muscles, equipment = excluded.equipment, is_custom = excluded.is_custom`,
    [JSON.stringify([...list.values()])],
  )
  await db.query(`update sync_state set last_success = now(), last_error = null where ${STATE}`)
}

const words = (s: string) => s.toLowerCase().match(/[a-z0-9]+/g) ?? []

/** Up to three titles that share the most words with the name. */
function similar(name: string, titles: string[]): string[] {
  const want = new Set(words(name))
  return titles
    .map((title) => {
      const have = new Set(words(title))
      const shared = [...want].filter((w) => have.has(w)).length
      return { title, score: shared / (want.size + have.size - shared) }
    })
    .filter((t) => t.score > 0)
    .sort((a, b) => b.score - a.score || a.title.localeCompare(b.title))
    .slice(0, 3)
    .map((t) => t.title)
}

/** One or more plan exercises are not in the list. The message is written for the assistant that sent the plan; `what` is the part that holds for any writer. */
export class UnknownExercises extends Error {
  constructor(readonly what: string) {
    super(`${what} Look them up with find_exercises and use the exact title or the exercise_id.`)
  }
}

/**
 * Gives every exercise of a plan its Hevy id and Hevy's title: by exercise_id, else by exact title ignoring case.
 * With no list yet (Hevy not connected) the plan is kept as written, without ids.
 */
export async function resolveExercises(db: Queryable, plan: Plan): Promise<Plan> {
  const { rows } = await db.query('select id, title from exercises')
  if (!rows.length) {
    return { ...plan, days: plan.days.map((d) => ({ ...d, exercises: d.exercises.map(({ exercise_id: _, ...e }) => e) })) }
  }
  const byId = new Map<string, string>(rows.map((r) => [r.id, r.title]))
  const byTitle = new Map<string, string>()
  for (const r of rows) if (!byTitle.has(r.title.toLowerCase())) byTitle.set(r.title.toLowerCase(), r.id)

  const unknown = new Set<string>()
  const days = plan.days.map((d) => ({
    ...d,
    exercises: d.exercises.map((e) => {
      const id = e.exercise_id !== undefined && byId.has(e.exercise_id) ? e.exercise_id : byTitle.get(e.name.toLowerCase())
      if (id === undefined) unknown.add(e.name)
      return { ...e, exercise_id: id, name: id === undefined ? e.name : byId.get(id)! }
    }),
  }))
  if (unknown.size) {
    const titles = rows.map((r) => r.title as string)
    const each = [...unknown].map((name) => {
      const near = similar(name, titles)
      return `"${name}"${near.length ? ` (similar: ${near.map((t) => `"${t}"`).join(', ')})` : ''}`
    })
    throw new UnknownExercises(`Not in the person's exercise list: ${each.join('; ')}.`)
  }
  return { ...plan, days: days as Plan['days'] }
}

export interface FoundExercise {
  id: string
  title: string
  type: string | null
  primaryMuscle: string | null
  secondaryMuscles: string[]
  equipment: string | null
  isCustom: boolean
  timesDone: number
  lastDone: string | null
}

const norm = (s: string) => s.trim().toLowerCase().replaceAll(' ', '_')

/**
 * Exercises from the list. Every word of the query must appear in the title, in any order, ignoring case. Exercises the
 * person already does come first (most often done first), then the rest by title.
 */
export async function findExercises(
  db: Queryable,
  tz: string,
  { query, muscle, equipment, limit }: { query?: string; muscle?: string; equipment?: string; limit: number },
): Promise<{ exercises: FoundExercise[]; total: number; listSize: number }> {
  const done = new Map<string, { n: number; last: string }>()
  const history = await db.query(
    `select t #>> '{}' as id, count(distinct (w.source_id, w.ext_id))::int as n, to_char(max(w.start_at) at time zone $1, 'YYYY-MM-DD') as last
     from workouts w, jsonb_path_query(w.raw, '$.exercises[*].exercise_template_id') t
     where w.${HEVY_WORKOUTS} and jsonb_typeof(t) = 'string' group by 1`,
    [tz],
  )
  for (const r of history.rows) done.set(r.id, { n: r.n, last: r.last })

  const all = (await db.query('select * from exercises')).rows
  const need = words(query ?? '')
  const matches = all
    .filter((r) => {
      const title = r.title.toLowerCase()
      return (
        need.every((w) => title.includes(w)) &&
        (!muscle || [r.primary_muscle, ...r.secondary_muscles].some((m) => m && norm(m) === norm(muscle))) &&
        (!equipment || (r.equipment && norm(r.equipment) === norm(equipment)))
      )
    })
    .map((r): FoundExercise => ({
      id: r.id,
      title: r.title,
      type: r.type,
      primaryMuscle: r.primary_muscle,
      secondaryMuscles: r.secondary_muscles,
      equipment: r.equipment,
      isCustom: r.is_custom,
      timesDone: done.get(r.id)?.n ?? 0,
      lastDone: done.get(r.id)?.last ?? null,
    }))
    .sort((a, b) => b.timesDone - a.timesDone || a.title.localeCompare(b.title))
  return { exercises: matches.slice(0, limit), total: matches.length, listSize: all.length }
}
