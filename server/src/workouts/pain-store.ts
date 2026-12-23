/**
 * The database side of pain and soreness. Only what the person said and chose is stored: checks, episodes with their
 * reports, and choices. Everything else (labels, advice, adjusted targets) is worked out by pain.ts each time.
 * Times are passed in, never taken from the database clock, so the rules see the same "now" as the caller.
 */
import { transaction, type Db, type Queryable } from '../db.js'
import { localStamp } from '../views.js'
import { noFacts, type Choice, type ChoiceKind, type Episode, type ExerciseRef, type JointId, type PainFacts, type Since, type Soreness, type WarningLevel } from './pain.js'

const localDay = (at: Date, tz: string) => localStamp(at, tz).slice(0, 10)

/** Everything stored about pain, as plain data. */
export async function readPain(db: Queryable, tz: string): Promise<PainFacts> {
  const facts = noFacts()
  const episodes = (await db.query('select * from pain_episodes order by id')).rows
  const reports = (await db.query('select * from pain_reports order by reported_at, id')).rows
  facts.episodes = episodes.map((e): Episode => ({
    id: e.id,
    joint: e.joint,
    since: e.since,
    longTerm: e.long_term,
    closedAt: e.closed_at ? e.closed_at.getTime() : null,
    closedDay: e.closed_at ? localDay(e.closed_at, tz) : null,
    reports: reports
      .filter((r) => r.episode_id === e.id)
      .map((r) => ({ at: r.reported_at.getTime(), day: localDay(r.reported_at, tz), score: r.score, exercises: r.exercises as ExerciseRef[], warned: false })),
  }))
  const checks = (await db.query('select * from pain_checks order by answered_at')).rows
  facts.checks = checks.map((c) => ({ sourceId: c.source_id, workoutId: c.workout_id, at: c.answered_at.getTime(), skipped: c.skipped, soreness: c.soreness, warning: c.warning, signs: c.signs }))
  facts.checked = new Set(checks.map((c) => `${c.source_id}|${c.workout_id}`))
  // A report from a check with a warning sign gets no training advice.
  const warned = new Set(checks.filter((c) => c.warning).map((c) => `${c.source_id}|${c.workout_id}`))
  for (const r of reports) {
    if (r.check_source === null || !warned.has(`${r.check_source}|${r.check_workout}`)) continue
    const report = facts.episodes.find((e) => e.id === r.episode_id)!.reports.find((x) => x.at === r.reported_at.getTime())!
    report.warned = true
  }
  facts.choices = (await db.query('select * from pain_choices order by id')).rows.map((c): Choice => ({
    id: c.id,
    episodeId: c.episode_id,
    version: c.version,
    key: c.exercise_key,
    name: c.exercise_name,
    kind: c.kind,
    replacement: c.replacement_id ? { id: c.replacement_id, name: c.replacement_name } : null,
    dueWeek: c.due_week,
    dueIndex: c.due_day,
    at: c.created_at.getTime(),
    undone: c.undone,
    comebackUndone: c.comeback_undone,
  }))
  for (const s of (await db.query('select * from pain_ask_skips')).rows) facts.skippedAsks.set(s.episode_id, (facts.skippedAsks.get(s.episode_id) ?? new Set()).add(`${s.due_week}|${s.due_day}`))
  const state = (await db.query('select no_checks_before from pain_state')).rows[0]
  facts.noChecksBefore = state?.no_checks_before ? state.no_checks_before.getTime() : null
  return facts
}

export interface JointReport { joint: JointId; score: number; exercises: ExerciseRef[]; since: Since }
export interface CheckInput {
  sourceId: number
  workoutId: string
  skipped: boolean
  pain: boolean
  soreness: Soreness | null
  warning: WarningLevel | null
  signs: string[]
  joints: JointReport[]
}

/**
 * Adds a report to the joint's open episode, or opens one. Two requests at once end up in one episode: the unique index
 * allows one open episode per joint.
 */
async function addReport(c: Queryable, joint: JointId, score: number, exercises: ExerciseRef[], since: Since, now: Date, from: { source: number; workout: string }): Promise<number> {
  await c.query('insert into pain_episodes (joint, opened_at, since) values ($1, $2, $3) on conflict (joint) where closed_at is null do nothing', [joint, now, since])
  const id = (await c.query('select id from pain_episodes where joint = $1 and closed_at is null', [joint])).rows[0].id as number
  await c.query('insert into pain_reports (episode_id, reported_at, score, exercises, check_source, check_workout) values ($1, $2, $3, $4, $5, $6)', [
    id, now, score, JSON.stringify(exercises), from.source, from.workout,
  ])
  return id
}

/** Stores a check with its reports in one go. False when the workout already has a check (a second click changes nothing). */
export async function recordCheck(db: Db, input: CheckInput, now: Date): Promise<boolean> {
  return transaction(db, async (c) => {
    const { rowCount } = await c.query(
      `insert into pain_checks (source_id, workout_id, answered_at, skipped, pain, soreness, warning, signs) values ($1, $2, $3, $4, $5, $6, $7, $8)
       on conflict do nothing`,
      [input.sourceId, input.workoutId, now, input.skipped, input.pain, input.soreness, input.warning, input.signs],
    )
    if (rowCount === 0) return false
    for (const j of input.joints) await addReport(c, j.joint, j.score, j.exercises, j.since, now, { source: input.sourceId, workout: input.workoutId })
    return true
  })
}

export type EpisodeResult = 'ok' | 'missing' | 'closed'

/** "Still sore" on an open episode: one more report. */
export async function reportAgain(db: Db, episodeId: number, score: number, exercises: ExerciseRef[], now: Date): Promise<EpisodeResult> {
  return transaction(db, async (c) => {
    const e = (await c.query('select closed_at from pain_episodes where id = $1 for update', [episodeId])).rows[0]
    if (!e) return 'missing'
    if (e.closed_at) return 'closed'
    await c.query('insert into pain_reports (episode_id, reported_at, score, exercises) values ($1, $2, $3, $4)', [episodeId, now, score, JSON.stringify(exercises)])
    return 'ok'
  })
}

/** "Pain is gone": closes the episode with a report of 0. Already closed is fine: the same click twice changes nothing. */
export async function closeEpisode(db: Db, episodeId: number, now: Date): Promise<'ok' | 'missing'> {
  return transaction(db, async (c) => {
    const e = (await c.query('select closed_at from pain_episodes where id = $1 for update', [episodeId])).rows[0]
    if (!e) return 'missing'
    if (!e.closed_at) {
      await c.query('update pain_episodes set closed_at = $2 where id = $1', [episodeId, now])
      await c.query('insert into pain_reports (episode_id, reported_at, score, exercises) values ($1, $2, 0, $3)', [episodeId, now, '[]'])
    }
    return 'ok'
  })
}

export async function markLongTerm(db: Db, episodeId: number): Promise<EpisodeResult> {
  const e = (await db.query('update pain_episodes set long_term = true where id = $1 and closed_at is null returning id', [episodeId])).rowCount
  if (e) return 'ok'
  return (await db.query('select 1 from pain_episodes where id = $1', [episodeId])).rowCount ? 'closed' : 'missing'
}

export interface ChoiceInput {
  episodeId: number
  version: number
  key: string
  name: string
  kind: ChoiceKind
  replacement: { id: string; name: string } | null
  dueWeek: string
  dueIndex: number
}

export async function insertChoice(db: Db, input: ChoiceInput, now: Date): Promise<number> {
  const { rows } = await db.query(
    `insert into pain_choices (episode_id, version, exercise_key, exercise_name, kind, replacement_id, replacement_name, due_week, due_day, created_at)
     values ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) returning id`,
    [input.episodeId, input.version, input.key, input.name, input.kind, input.replacement?.id ?? null, input.replacement?.name ?? null, input.dueWeek, input.dueIndex, now],
  )
  return rows[0].id
}

/** Undoes a choice (the person gets the advice again), or only its first time back. False when there is no such choice. */
export async function undoChoice(db: Db, id: number, part: 'choice' | 'comeback'): Promise<boolean> {
  const column = part === 'choice' ? 'undone' : 'comeback_undone'
  return Boolean((await db.query(`update pain_choices set ${column} = true where id = $1`, [id])).rowCount)
}

export async function skipAsk(db: Db, episodeId: number, week: string, index: number): Promise<void> {
  await db.query('insert into pain_ask_skips (episode_id, due_week, due_day) values ($1, $2, $3) on conflict do nothing', [episodeId, week, index])
}

/**
 * Deletes every pain and soreness row. The checks go with them, so workouts the person already answered would be asked
 * again: one timestamp is kept instead, and workouts that started before it are not asked about.
 */
export async function deletePain(db: Db, now: Date): Promise<void> {
  await transaction(db, async (c) => {
    for (const table of ['pain_ask_skips', 'pain_choices', 'pain_reports', 'pain_episodes', 'pain_checks']) await c.query(`delete from ${table}`)
    await c.query('insert into pain_state (id, no_checks_before) values (true, $1) on conflict (id) do update set no_checks_before = excluded.no_checks_before', [now])
  })
}
