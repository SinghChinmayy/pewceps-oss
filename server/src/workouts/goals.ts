/**
 * "Suggest my goals": the person asks, code works out their weight and the ranges that are reasonable, the AI helper on the
 * Mac picks a target inside them and writes the two goal texts, the server checks it, and nothing is saved until the person
 * accepts (some or all of it). The suggestion lives in the AI job queue (ai-jobs.ts), like a plan draft.
 */
import { transaction, type Db } from '../db.js'
import { getTimeZone } from '../settings.js'
import { today as localToday } from '../views.js'
import { enqueueJob, helperStatus, JobBusy, latestJob, settleJob, type Handler } from './ai-jobs.js'
import { checkGoals, type GoalResult } from './goal-check.js'
import { muscleFor, readBody, sessionLifts } from './goal-facts.js'
import { goalNumbers, weightNow, type GoalNumbers, type MuscleResult } from './goal-rules.js'
import { buildGoalRequest } from './goal-request.js'
import { cleanNote, DraftError } from './make-plan.js'
import { readPainNotes } from './pain-check.js'
import { gatherFacts } from './plan-facts.js'
import { answerOf, FIELDS, readPreferences, savePreference, type Answers, type Value } from './preferences.js'
import { pushSoon } from './routine-push.js'
import { readable } from './suggestions.js'

/** The answers a suggestion is based on. If one changes, the suggestion no longer fits. */
const BASED_ON = ['goal', 'look', 'weightDirection', 'muscleWhileLosing', 'experience', 'heightCm', 'birthYear', 'sex']
export const STALE_GOALS = 'Your answers changed after this was suggested. Ask again.'
const GONE = 'This suggestion has already changed. Reload the page.'

/** What a job keeps from the time of the request, for its check. */
interface GoalMeta { numbers: GoalNumbers; snapshot: Record<string, Value | null>; muscle: MuscleResult }
/** What a ready job holds: the checked answer, and what it was based on. */
interface Stored extends GoalResult { snapshot: GoalMeta['snapshot']; muscle: MuscleResult; notes: string[] }

export const GOALS_HANDLER: Handler = {
  rejected: "The goals did not pass Pewceps' checks:",
  check: async (_db, job, output) => {
    const meta = job.meta as GoalMeta
    const checked = checkGoals(output, meta.numbers, job.request.prompt)
    return checked.ok ? { ok: true, result: { ...checked.result, snapshot: meta.snapshot, muscle: meta.muscle, notes: meta.numbers.notes } satisfies Stored } : checked
  },
}

const snapshotOf = (answers: Answers) => Object.fromEntries(BASED_ON.map((k) => [k, answers[k] ?? null]))
/** The stored snapshot comes back from jsonb with its keys in another order, so each is compared on its own. */
const changed = (snapshot: GoalMeta['snapshot'], answers: Answers) => BASED_ON.some((k) => JSON.stringify(snapshot[k]) !== JSON.stringify(answers[k] ?? null))
const field = (key: string) => FIELDS.find((f) => f.key === key)!

/**
 * Queues a suggestion and returns its id. Refuses (400) until the person says what they train for, and (409) when one is
 * already being made. A suggestion that is ready is replaced, and given to the AI with the note as the one to change.
 */
export async function requestGoals(db: Db, noteInput: unknown): Promise<string> {
  const note = cleanNote(noteInput)
  const facts = await gatherFacts(db)
  if (typeof facts.answers.goal !== 'string') throw new DraftError('Pick what you are training for first.', 400)
  const body = await readBody(db, facts.tz)
  const muscle = muscleFor(facts.answers, facts.today, body, sessionLifts(facts))
  const numbers = goalNumbers({ today: facts.today, weights: body.weights, answers: facts.answers, mode: muscle.mode })
  const latest = await latestJob(db, 'goals')
  const ready = latest?.status === 'ready' ? latest : null
  const request = buildGoalRequest({ facts, note, numbers, muscle: numbers.allowed.includes('lose') ? muscle : null, body, painNotes: await readPainNotes(db), draft: ready && (ready.result as Stored) })
  const meta: GoalMeta = { numbers, snapshot: snapshotOf(facts.answers), muscle }
  try {
    return await enqueueJob(db, 'goals', { note, basedOn: null, request, meta }, ready?.id)
  } catch (e) {
    if (e instanceof JobBusy) throw new DraftError('A suggestion is already being made. Wait for it, or cancel it first.', 409)
    throw e
  }
}

/** A change the person can tick: the field, in words now and as suggested, and the value to save. */
interface Offer { field: string; label: string; now: string; proposed: string; value: Value; reason?: string; with?: string; needs?: string }

/** What accepting can save, from what is suggested and the answers now. Order is the order they are saved and shown. */
function offers(r: Stored, answers: Answers): Offer[] {
  const out: Offer[] = []
  const offer = (key: string, value: Value, extra: Partial<Offer> = {}) => {
    const f = field(key)
    out.push({ field: key, label: f.label, now: readable(f, answerOf(f, answers)), proposed: readable(f, value), value, ...extra })
  }
  const goal = answers.goal
  const auto = goal === 'aesthetics' && (answers.weightDirection ?? 'auto') === 'auto'
  if (auto) offer('weightDirection', r.direction)
  const weightKey = goal === 'fat_loss' && r.direction === 'lose' ? 'targetWeightKg' : goal === 'aesthetics' && (r.direction === 'lose' || r.direction === 'gain') ? 'lookWeightKg' : null
  if (weightKey && r.blockWeightKg !== null) offer(weightKey, r.blockWeightKg, auto ? { with: 'weightDirection' } : {})
  if (r.direction === 'lose' && (goal === 'fat_loss' || goal === 'aesthetics') && (answers.muscleWhileLosing ?? 'auto') === 'auto') {
    offer('muscleWhileLosing', r.muscle.mode, { reason: r.muscle.reason, ...(auto ? { needs: 'weightDirection' } : {}) })
  }
  offer('blockGoal', r.blockGoal)
  offer('yearGoal', r.yearGoal)
  return out
}

const NEEDS = (a: Offer, b: Offer) => `${a.label} goes with ${b.label}. Pick both.`

/** Saves the ticked changes in one transaction, if the answers are still those the suggestion was made for. */
export async function acceptGoals(db: Db, id: string, body: unknown): Promise<void> {
  const fields = (body as { fields?: unknown } | null)?.fields
  if (!Array.isArray(fields) || !fields.every((f) => typeof f === 'string')) throw new DraftError('Say which changes to use.', 400)
  if (!fields.length) throw new DraftError('Pick at least one change.', 400)
  await transaction(db, async (c) => {
    // The person may be saving a preference right now: wait for that, then judge what is really stored.
    await c.query('lock table workout_preferences in share row exclusive mode')
    const job = (await c.query(`select status, result from ai_jobs where id = $1 and kind = 'goals' for update`, [id])).rows[0]
    if (job?.status !== 'ready') throw new DraftError('This suggestion is no longer waiting for you.', 409)
    const { answers } = await readPreferences(c)
    if (changed(job.result.snapshot, answers)) throw new DraftError(STALE_GOALS, 409)
    const all = offers(job.result, answers)
    const ticked = all.filter((o) => fields.includes(o.field))
    if (ticked.length !== new Set(fields).size) throw new DraftError('One of those changes is not part of this suggestion.', 400)
    for (const o of ticked) {
      for (const other of [o.with, o.needs]) {
        const partner = all.find((x) => x.field === other)
        if (partner && !ticked.includes(partner)) throw new DraftError(NEEDS(o, partner), 400)
      }
    }
    for (const o of ticked) await savePreference(c, o.field, o.value)
    await settleJob(c, id, 'goals', ['ready'], 'accepted')
  })
  pushSoon(db)
}

/** Drops a suggestion that is ready or failed. */
export async function discardGoals(db: Db, id: string): Promise<void> {
  if (!(await settleJob(db, id, 'goals', ['ready', 'failed'], 'discarded'))) throw new DraftError(GONE, 409)
}

/** Stops a suggestion that is waiting or being made. */
export async function cancelGoals(db: Db, id: string): Promise<void> {
  if (!(await settleJob(db, id, 'goals', ['waiting', 'running'], 'cancelled'))) throw new DraftError(GONE, 409)
}

/** What Preferences shows: whether the helper runs, whether a suggestion can be asked for, the weight, and the newest suggestion. */
export async function goalsView(db: Db) {
  const { answers } = await readPreferences(db)
  const job = await latestJob(db, 'goals')
  const tz = await getTimeZone(db)
  const weight = weightNow((await readBody(db, tz)).weights, localToday(tz))
  const active = job?.status === 'waiting' || job?.status === 'running'
  const reason = typeof answers.goal !== 'string' ? 'Pick what you are training for first.' : active ? 'A suggestion is already being made.' : null
  const done: Stored | null = job?.status === 'ready' ? job.result : null
  const stale = done !== null && changed(done.snapshot, answers)
  return {
    helperOnline: helperStatus().online,
    canAsk: reason === null,
    reason,
    weight: weight && { kg: weight.kg, date: weight.asOf },
    job: job && {
      id: job.id,
      status: job.status,
      attempt: job.attempt,
      note: job.note,
      createdAt: job.created_at.toISOString(),
      error: job.error,
      direction: done && done.direction,
      why: done && done.why,
      notes: done ? done.notes : [],
      stale,
      proposals: done && !stale ? offers(done, answers) : [],
    },
  }
}
