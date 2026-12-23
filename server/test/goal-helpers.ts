import type { Db } from '../src/db.js'
import { ensureSource } from '../src/sources.js'
import { claimJob, finishJob } from '../src/workouts/ai-jobs.js'
import { JOB_HANDLERS } from '../src/workouts/job-handlers.js'
import { day } from './helpers.js'

/** A weight `ago` days back, from a source (the Pewceps MCP one by default; Hevy ranks above it). */
export async function seedWeight(db: Db, ago: number, kg: number, provider = 'pewceps', app = 'mcp') {
  const source = await ensureSource(db, 'weight', provider, app)
  await db.query('insert into weight (source_id, at, day, kg, raw) values ($1, $2, $3, $4, $5) on conflict do nothing', [source, `${day(ago)}T07:00:00Z`, day(ago), kg, '{}'])
  return source
}

/** A body measurement `ago` days back, e.g. { waist: 90, fat_percent: 18 }. */
export async function seedMeasure(db: Db, ago: number, metrics: Record<string, number>, provider = 'hevy', app = 'hevy') {
  const source = await ensureSource(db, 'measurements', provider, app)
  await db.query('insert into measurements (source_id, day, metrics, raw) values ($1, $2, $3, $4)', [source, day(ago), JSON.stringify(metrics), '{}'])
  return source
}

/** The AI helper takes the newest waiting job and answers it. */
export async function answerJob(db: Db, output: unknown) {
  const job = (await claimJob(db, 'test'))!
  return { job, accepted: await finishJob(db, job.id, job.claim, { output }, JOB_HANDLERS) }
}
