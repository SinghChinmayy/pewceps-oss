import type { Queryable } from './db.js'
import type { DataType } from './types.js'

export interface Source {
  id: number
  provider: string
  app: string
  name: string
  color: number
  globalEnabled: boolean
}
export interface RankedSource extends Source {
  /** The per-type switch. */
  enabled: boolean
}

const NAMES: Record<string, string> = {
  'com.fitbit.FitbitMobile': 'Fitbit',
  'com.hevy': 'Hevy (Health Connect)',
  'com.google.android.apps.fitness': 'Google Fit',
  'com.fitnow.loseit': 'Lose It!',
  'com.nike.plusgps': 'Nike Run Club',
}

/** Entries logged through the MCP endpoint. Syncs never delete them. */
export const MCP_SOURCE = { provider: 'pewceps', app: 'mcp' } as const

export function sourceName(provider: string, app: string): string {
  if (provider === 'hevy') return 'Hevy'
  if (provider === MCP_SOURCE.provider) return 'Pewceps MCP'
  const known = NAMES[app] ?? (app.startsWith('com.android.healthconnect.phone') ? 'Phone' : app)
  if (provider === 'google_health') return `Google Health cloud${known ? `: ${known}` : ''}`
  return known || provider
}

/** Lower comes first until the user orders a data type. */
export function defaultRank(type: DataType, s: { provider: string; app: string }): number {
  const fitbit = s.app === 'com.fitbit.FitbitMobile'
  const cloud = s.provider === 'google_health'
  let order: boolean[] = []
  if (type === 'weight' || type === 'measurements') order = [s.provider === 'hevy', s.provider === MCP_SOURCE.provider]
  if (type === 'steps') order = [fitbit && !cloud, s.app.startsWith('com.android.healthconnect.phone') && !cloud]
  if (type === 'sleep' || type === 'heart_rate') order = [fitbit && !cloud]
  if (type === 'workouts') order = [s.provider === 'hevy', fitbit && !cloud, s.app === 'com.nike.plusgps' && !cloud]
  const i = order.indexOf(true)
  return i < 0 ? order.length : i
}

export async function ensureSource(db: Queryable, type: DataType, provider: string, app: string): Promise<number> {
  const find = () => db.query('select id from sources where provider = $1 and app = $2', [provider, app])
  let { rows } = await find()
  if (!rows.length) {
    // The color is fixed at creation, so a source looks the same everywhere and for good.
    await db.query(
      `insert into sources (provider, app, color, global_enabled)
       values ($1, $2, (select count(*) % 10 from sources), $3) on conflict (provider, app) do nothing`,
      [provider, app, provider !== 'google_health'],
    )
    rows = (await find()).rows
  }
  await db.query('insert into source_prefs (type, source_id) values ($1, $2) on conflict do nothing', [type, rows[0].id])
  return rows[0].id
}

const toSource = (r: any): Source => ({
  id: r.id,
  provider: r.provider,
  app: r.app,
  name: sourceName(r.provider, r.app),
  color: r.color,
  globalEnabled: r.global_enabled,
})

export async function allSources(db: Queryable): Promise<Source[]> {
  const { rows } = await db.query('select * from sources order by id')
  return rows.map(toSource)
}

/** Sources that have data of a type, highest priority first. */
export async function rankedSources(db: Queryable, type: DataType): Promise<RankedSource[]> {
  const { rows } = await db.query(
    `select s.*, p.position, p.enabled from source_prefs p join sources s on s.id = p.source_id
     where p.type = $1 order by s.id`,
    [type],
  )
  // Once ordered by the user, sources seen later have no position and go to the bottom.
  const custom = rows.some((r) => r.position !== null)
  const rank = (r: any) => (custom ? (r.position ?? Number.MAX_SAFE_INTEGER) : defaultRank(type, r))
  return rows.sort((a, b) => rank(a) - rank(b) || a.id - b.id).map((r) => ({ ...toSource(r), enabled: r.enabled }))
}

export const isOn = (s: RankedSource) => s.enabled && s.globalEnabled
