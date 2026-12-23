import type { Queryable } from './db.js'

export interface OwSettings { baseUrl: string; apiKey: string; userId: string; userName: string }
export interface HevySettings { apiKey: string }
/** The USDA FoodData Central key; without one the shared DEMO_KEY is used. */
export interface UsdaSettings { apiKey: string }
/** The public MCP side, edited in Settings → AI assistants. */
export interface McpSettings { publicUrl?: string; tunnelToken?: string; tunnelOn?: boolean }
/** The person's own katori, in millilitres; it differs from home to home. */
export interface PortionSettings { katoriMl?: number }
/**
 * Sharing confirmed package labels with Open Food Facts: one shared Pewceps account, off by default.
 * pausedAt is set when Open Food Facts refused the account; the queue waits until the account is changed.
 */
export interface OffSettings { enabled: boolean; userId: string; password: string; appUuid: string; termsAcceptedAt?: string; pausedAt?: string }
/** The weekly check-in: off until the person turns it on; `since` is the local day they did, so older weeks are not checked. */
export interface CheckinSettings { enabled: boolean; since: string }
interface Settings { ow: OwSettings; hevy: HevySettings; usda: UsdaSettings; timezone: string; heartRateUser: string; mcp: McpSettings; portions: PortionSettings; off: OffSettings; checkin: CheckinSettings }

export async function getSetting<K extends keyof Settings>(db: Queryable, key: K): Promise<Settings[K] | null> {
  const r = await db.query('select value from settings where key = $1', [key])
  return r.rows[0]?.value ?? null
}

export async function setSetting<K extends keyof Settings>(db: Queryable, key: K, value: Settings[K]) {
  await db.query(
    'insert into settings (key, value) values ($1, $2) on conflict (key) do update set value = excluded.value',
    [key, JSON.stringify(value)],
  )
}

export const deleteSetting = (db: Queryable, key: keyof Settings) => db.query('delete from settings where key = $1', [key])

export const machineTimeZone = () => process.env.TZ || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'

export const getTimeZone = async (db: Queryable) => (await getSetting(db, 'timezone')) ?? machineTimeZone()

export async function isTimeZone(db: Queryable, tz: string): Promise<boolean> {
  try {
    new Intl.DateTimeFormat('en-US', { timeZone: tz })
    await db.query('select now() at time zone $1', [tz])
    // Postgres reads unknown-looking strings as POSIX offsets; accept only names it lists.
    const r = await db.query('select 1 from pg_timezone_names where name = $1', [tz])
    return r.rowCount === 1
  } catch {
    return false
  }
}
