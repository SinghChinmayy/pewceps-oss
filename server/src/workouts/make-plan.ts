/**
 * "Make my plan": the person asks, the AI helper on the Mac writes a draft, the server checks it, and nothing becomes the
 * plan until the person accepts. The draft lives in the AI job queue (ai-jobs.ts); this file knows what a plan job is.
 */
import { transaction, type Db } from '../db.js'
import { getTimeZone } from '../settings.js'
import { today as localToday } from '../views.js'
import { enqueueJob, helperStatus, JobBusy, latestJob, settleJob, type Handler } from './ai-jobs.js'
import { DRAFT } from './draft-rules.js'
import { muscleNow, sessionLifts } from './goal-facts.js'
import { checkDraft } from './plan-check.js'
import { gatherFacts, missingRequired } from './plan-facts.js'
import { buildRequest } from './plan-request.js'
import { pickPlanType } from './plan-types.js'
import { planMismatches, StalePlan, writePlan, type StoredPlan } from './plan.js'
import { readPainNotes } from './pain-check.js'
import { readPreferences } from './preferences.js'
import { load, withCurrentTargets } from './progress.js'
import { pushSoon } from './routine-push.js'

/** A refusal the person can read. `status` is the HTTP status. */
export class DraftError extends Error {
  constructor(message: string, readonly status: 400 | 404 | 409) {
    super(message)
  }
}

export const STALE = 'Your plan changed after this draft was made. Make a new one.'
const AUTHOR = 'Claude'

/** The checks for an answer to a plan job. */
export const PLAN_HANDLER: Handler = {
  rejected: "The plan did not pass Pewceps' checks:",
  check: async (db, _job, output) => {
    const checked = await checkDraft(db, await gatherFacts(db), output)
    return checked.ok ? { ok: true, result: checked.result } : checked
  },
}

/** The note, trimmed. Empty when there is none. */
export function cleanNote(note: unknown): string {
  if (note === undefined || note === null) return ''
  if (typeof note !== 'string') throw new DraftError('The note must be text.', 400)
  const text = note.trim()
  if (text.length > DRAFT.noteMax) throw new DraftError(`The note can have at most ${DRAFT.noteMax} characters.`, 400)
  return text
}

/**
 * Queues a draft and returns its id. Refuses (400) when the preferences or the exercise list are not ready, and (409) when
 * a draft is already being written. A draft that is ready is replaced, and given to the AI with the note as the one to change.
 */
export async function requestDraft(db: Db, noteInput: unknown): Promise<string> {
  const note = cleanNote(noteInput)
  const facts = await gatherFacts(db)
  const missing = missingRequired(facts.answers)
  if (missing.length) throw new DraftError(`Fill in these preferences first: ${missing.join(', ')}.`, 400)
  if (!facts.exercises.length) throw new DraftError('Connect Hevy first, so Pewceps knows your exercises. Then try again.', 400)

  // The goal and the experience are required, so a plan type can always be picked here.
  const pick = pickPlanType(facts.answers, facts.today)
  const planType = pick.type!
  const ctx = await load(db)
  const version = ctx.current
  const ready = await latestJob(db, 'plan')
  const draft = ready?.status === 'ready' ? ready : null
  const request = buildRequest({
    facts,
    note,
    planType,
    pickReason: pick.reason,
    painNotes: await readPainNotes(db),
    muscle: await muscleNow(db, facts.answers, facts.today, facts.tz, () => sessionLifts(facts)),
    current: version && withCurrentTargets(ctx, version),
    draft: draft && { plan: draft.result.plan, reason: draft.result.reason },
  })
  try {
    return await enqueueJob(db, 'plan', { note, basedOn: version?.version ?? null, request }, draft?.id)
  } catch (e) {
    if (e instanceof JobBusy) throw new DraftError('A plan is already being written. Wait for it, or cancel it first.', 409)
    throw e
  }
}

/** Saves a ready draft as the next plan version, in one transaction: a double click makes one version. */
export async function acceptDraft(db: Db, id: string): Promise<void> {
  await transaction(db, async (c) => {
    const { rows } = await c.query(`select status, based_on, result from ai_jobs where id = $1 and kind = 'plan' for update`, [id])
    const job = rows[0]
    if (job?.status !== 'ready') throw new DraftError('This draft is no longer waiting for you.', 409)
    const plan: StoredPlan = { ...job.result.plan, starts_on: localToday(await getTimeZone(c)) }
    try {
      await writePlan(c, job.based_on, plan, job.result.reason, AUTHOR)
    } catch (e) {
      // The transaction ends here, so the draft stays ready and can still be read.
      throw e instanceof StalePlan ? new DraftError(STALE, 409) : e
    }
    await settleJob(c, id, 'plan', ['ready'], 'accepted')
  })
  pushSoon(db)
}

const GONE = 'This draft has already changed. Reload the page.'

/** Drops a draft that is ready or failed. */
export async function discardDraft(db: Db, id: string): Promise<void> {
  if (!(await settleJob(db, id, 'plan', ['ready', 'failed'], 'discarded'))) throw new DraftError(GONE, 409)
}

/** Stops a draft that is waiting or being written. */
export async function cancelDraft(db: Db, id: string): Promise<void> {
  if (!(await settleJob(db, id, 'plan', ['waiting', 'running'], 'cancelled'))) throw new DraftError(GONE, 409)
}

/** What the Planner shows: whether the helper runs, what is missing, and the newest draft. */
export async function draftView(db: Db) {
  const { answers } = await readPreferences(db)
  const job = await latestJob(db, 'plan')
  const done = job?.status === 'ready' ? job.result : null
  const today = localToday(await getTimeZone(db))
  return {
    helperOnline: helperStatus().online,
    missing: missingRequired(answers),
    job: job && {
      id: job.id,
      status: job.status,
      attempt: job.attempt,
      note: job.note,
      createdAt: job.created_at.toISOString(),
      error: job.error,
      plan: done && done.plan,
      reason: done && done.reason,
      notes: done ? done.notes : [],
      // Worked out now, so a preference changed after the draft was made shows.
      mismatches: done ? planMismatches(done.plan, answers, today) : [],
    },
  }
}
