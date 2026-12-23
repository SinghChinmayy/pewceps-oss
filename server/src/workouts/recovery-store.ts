/**
 * The database side of the recovery answer: one row per local day (recovery_answers). The score and its facts are never
 * stored, only what the person chose and the score they saw. Kept apart from the facts reader so that progress.ts, which
 * every week view uses, does not depend on it.
 */
import type { Queryable } from '../db.js'

export type RecoveryChoice = 'easier' | 'keep'

export interface RecoveryRow {
  /** The person's local day it covers. */
  day: string
  version: number
  index: number
  choice: RecoveryChoice
  score: number
  at: number
}

const COLUMNS = `to_char(day, 'YYYY-MM-DD') as day, version, day_index, choice, score, created_at`
const toRow = (r: any): RecoveryRow => ({ day: r.day, version: r.version, index: r.day_index, choice: r.choice, score: r.score, at: r.created_at.getTime() })

/** Every "make it easier" answer: the only ones that can change a week. A day that was not done under one is ignored by the week view. */
export async function readEased(db: Queryable): Promise<RecoveryRow[]> {
  return (await db.query(`select ${COLUMNS} from recovery_answers where choice = 'easier' order by day`)).rows.map(toRow)
}

export async function readAnswer(db: Queryable, day: string): Promise<RecoveryRow | null> {
  const row = (await db.query(`select ${COLUMNS} from recovery_answers where day = $1`, [day])).rows[0]
  return row ? toRow(row) : null
}

/**
 * Stores the answer for the day, replacing a row made for another plan version or day (the plan changed in between). A row for
 * the same version and day is left as it is, so two answers at once end up with the first one. Returns the row that stands.
 */
export async function saveAnswer(db: Queryable, row: Omit<RecoveryRow, 'at'>, now: Date): Promise<RecoveryRow> {
  const { rows } = await db.query(
    `insert into recovery_answers (day, version, day_index, choice, score, created_at) values ($1, $2, $3, $4, $5, $6)
     on conflict (day) do update set version = excluded.version, day_index = excluded.day_index, choice = excluded.choice, score = excluded.score, created_at = excluded.created_at
       where recovery_answers.version <> excluded.version or recovery_answers.day_index <> excluded.day_index
     returning ${COLUMNS}`,
    [row.day, row.version, row.index, row.choice, row.score, now],
  )
  return rows[0] ? toRow(rows[0]) : (await readAnswer(db, row.day))!
}

/** Removes the answer of the day, but only the one that was read: a newer answer is left alone. */
export async function removeAnswer(db: Queryable, row: RecoveryRow): Promise<void> {
  await db.query('delete from recovery_answers where day = $1 and created_at = $2', [row.day, new Date(row.at)])
}
