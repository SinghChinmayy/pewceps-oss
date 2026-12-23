import { randomUUID } from 'node:crypto'
import express, { type ErrorRequestHandler } from 'express'
import { existsSync } from 'node:fs'
import { join } from 'node:path'
import { transaction, type Db } from './db.js'
import * as hevy from './hevy.js'
import { HttpError } from './http.js'
import { cancelQueued } from './nutrition/off-contribution.js'
import { GROUP_IDS, isGroup } from './mcp/groups.js'
import { BadSetting, type McpAccess } from './access.js'
import * as ow from './ow.js'
import { deleteSetting, getSetting, getTimeZone, isTimeZone, setSetting, type OffSettings } from './settings.js'
import { allSources, isOn, rankedSources } from './sources.js'
import { JOBS, type Provider, type Syncer } from './sync.js'
import { DATA_TYPES, isDataType } from './types.js'
import { claimWait, finishJob } from './workouts/ai-jobs.js'
import { acceptDraft, cancelDraft, discardDraft, DraftError, draftView, requestDraft } from './workouts/make-plan.js'
import { applyCheckin, checkinNow, checkinView, CheckinError, disableCheckin, enableCheckin, keepCheckin, retryCheckin } from './workouts/checkin.js'
import { acceptGoals, cancelGoals, discardGoals, goalsView, requestGoals } from './workouts/goals.js'
import { JOB_HANDLERS } from './workouts/job-handlers.js'
import { answerEpisode, choose, deletePainHistory, episodeGone, episodeLongTerm, painView, PainBad, PainMissing, submitCheck, undoPainChoice } from './workouts/pain-check.js'
import { currentPick, currentPlan, restorePlan } from './workouts/plan.js'
import { act, disableRoutine, enableRoutine, pushSoon, resetRoutine, RoutineConflict, routineView } from './workouts/routine-push.js'
import { isRealDay, progressView, setUndone } from './workouts/progress.js'
import { answerRecovery, RecoveryConflict, recoveryView, undoRecovery } from './workouts/recovery.js'
import { BadPreference, readPreferences, savePreference, SECTIONS } from './workouts/preferences.js'
import { decide, DecisionError, pendingSuggestions } from './workouts/suggestions.js'
import { heartRateView, homeView, RANGES, records, typeView, weekOf, workoutDetail } from './views.js'

class BadRequest extends Error {}

const text = (v: unknown) => (typeof v === 'string' ? v.trim() : '')

/** A pasted key with spaces or odd characters would make fetch quote it in an error message. */
function key(v: unknown): string {
  const k = text(v)
  if (k && !/^[\x21-\x7e]+$/.test(k)) throw new BadRequest('That API key has spaces or unusual characters')
  return k
}

/** access: the public MCP side, for Settings → AI assistants. */
export function createApp(db: Db, syncer: Syncer, webDir?: string, access?: McpAccess) {
  const app = express()
  app.disable('x-powered-by')
  app.use(express.json({ limit: '100kb' }))

  // No login: refuse cross-site writes. A JSON content type forces a preflight, and we send no CORS headers.
  app.use('/api', (req, res, next) => {
    res.set('cache-control', 'no-store')
    if (req.method === 'GET' || req.method === 'HEAD') return next()
    const origin = req.get('origin')
    const sameOrigin = !origin || URL.parse(origin)?.host === req.get('host')
    if (!sameOrigin || !req.is('application/json')) return void res.status(403).json({ error: 'Cross-site request refused' })
    next()
  })

  app.get('/api/health', async (_req, res) => {
    await db.query('select 1')
    res.json({ ok: true })
  })

  // ---- connections. Keys go in and never come back out. ----

  /** The key to use: the one typed, or the stored one only for the URL it was saved with. */
  async function owConnection(body: any) {
    const stored = await getSetting(db, 'ow')
    let baseUrl: string
    try {
      baseUrl = ow.normalizeBaseUrl(text(body?.baseUrl))
    } catch {
      throw new BadRequest('Enter a valid Open Wearables URL')
    }
    let apiKey = key(body?.apiKey)
    if (!apiKey && stored?.baseUrl === baseUrl) apiKey = stored.apiKey
    if (!apiKey) throw new BadRequest(stored ? 'Enter the API key again for a new URL' : 'Enter the API key')
    return { baseUrl, apiKey }
  }

  app.post('/api/connections/openwearables/test', async (req, res) => {
    res.json({ users: await ow.listUsers(await owConnection(req.body)) })
  })

  app.put('/api/connections/openwearables', async (req, res) => {
    const conn = await owConnection(req.body)
    const userId = text(req.body?.userId)
    const user = (await ow.listUsers(conn)).find((u) => u.id === userId)
    if (!user) throw new BadRequest('Pick a user from the list')
    const before = await getSetting(db, 'ow')
    await setSetting(db, 'ow', { ...conn, userId, userName: user.name })
    await syncer.connectionChanged('openwearables', before?.userId !== userId)
    void syncer.run()
    res.json({ ok: true })
  })

  app.post('/api/connections/hevy/test', async (req, res) => {
    const apiKey = key(req.body?.apiKey) || (await getSetting(db, 'hevy'))?.apiKey
    if (!apiKey) throw new BadRequest('Enter the API key')
    res.json({ name: await hevy.userName(apiKey) })
  })

  app.put('/api/connections/hevy', async (req, res) => {
    const apiKey = key(req.body?.apiKey)
    if (!apiKey) throw new BadRequest('Enter the API key')
    await hevy.userName(apiKey)
    const before = await getSetting(db, 'hevy')
    await setSetting(db, 'hevy', { apiKey })
    // Another key may be another Hevy account, where the routine we made does not exist.
    if (before?.apiKey !== apiKey) await resetRoutine(db)
    await syncer.connectionChanged('hevy', before?.apiKey !== apiKey)
    void syncer.run()
    res.json({ ok: true })
  })

  // The USDA key is private: it is never returned, not even as a flag beyond `connected`.
  app.put('/api/connections/usda', async (req, res) => {
    const apiKey = key(req.body?.apiKey)
    if (!apiKey) throw new BadRequest('Enter the API key')
    await setSetting(db, 'usda', { apiKey })
    res.json({ ok: true })
  })

  app.delete('/api/connections/usda', async (_req, res) => {
    await deleteSetting(db, 'usda')
    res.json({ ok: true })
  })

  // ---- Open Food Facts sharing. The password goes in and never comes back out; nothing here is on the MCP port. ----

  const noAccount = (appUuid: string, termsAcceptedAt?: string): OffSettings => ({ enabled: false, userId: '', password: '', appUuid, ...(termsAcceptedAt ? { termsAcceptedAt } : {}) })

  app.put('/api/connections/off', async (req, res) => {
    const body = req.body ?? {}
    const before = (await getSetting(db, 'off')) ?? noAccount(randomUUID())
    let { userId, password, enabled, termsAcceptedAt, pausedAt } = before
    if (body.userId !== undefined) {
      const id = text(body.userId)
      if (!id || id.length > 100 || /[\s\x00-\x1f]/.test(id)) throw new BadRequest('Enter the Open Food Facts user name')
      if (id !== userId && typeof body.password !== 'string') throw new BadRequest('Enter the password again for a new user name')
      if (id !== userId) pausedAt = undefined
      userId = id
    }
    if (body.password !== undefined) {
      if (typeof body.password !== 'string' || !body.password || body.password.length > 200) throw new BadRequest('Enter the Open Food Facts password')
      password = body.password
      pausedAt = undefined
    }
    if (body.acceptTerms === true && !termsAcceptedAt) termsAcceptedAt = new Date().toISOString()
    if (body.enabled !== undefined) {
      if (typeof body.enabled !== 'boolean') throw new BadRequest('enabled must be true or false')
      if (body.enabled && (!userId || !password)) throw new BadRequest('Add the Open Food Facts account first')
      if (body.enabled && !termsAcceptedAt) throw new BadRequest('Accept the Open Food Facts terms of use first')
      enabled = body.enabled
    }
    await setSetting(db, 'off', { enabled, userId, password, appUuid: before.appUuid, ...(termsAcceptedAt ? { termsAcceptedAt } : {}), ...(pausedAt ? { pausedAt } : {}) })
    if (!enabled) await cancelQueued(db)
    res.json({ ok: true })
  })

  // Removes the account and stops sharing; the app id and the accepted terms stay.
  app.delete('/api/connections/off', async (_req, res) => {
    const before = await getSetting(db, 'off')
    if (before) await setSetting(db, 'off', noAccount(before.appUuid, before.termsAcceptedAt))
    await cancelQueued(db)
    res.json({ ok: true })
  })

  app.get('/api/off/contributions', async (_req, res) => {
    const { rows } = await db.query(
      `select id, payload->>'name' as name, barcode, status, last_error, updated_at from off_contributions order by id desc limit 50`,
    )
    res.json({
      contributions: rows.map((r) => ({ id: r.id, name: r.name, barcode: r.barcode, status: r.status, error: r.last_error, updated: r.updated_at.toISOString() })),
    })
  })

  app.post('/api/off/contributions/:id/retry', async (req, res) => {
    const id = Number(req.params.id)
    if (!Number.isInteger(id)) return void res.status(404).json({ error: 'Not found' })
    const { rows } = await db.query(
      `update off_contributions set status = 'queued', attempts = 0, next_attempt_at = now(), last_error = null, updated_at = now()
       where id = $1 and status = 'failed' returning id`,
      [id],
    )
    if (rows[0]) return void res.json({ ok: true })
    const known = await db.query('select 1 from off_contributions where id = $1', [id])
    if (!known.rowCount) return void res.status(404).json({ error: 'Not found' })
    throw new BadRequest('Only a failed contribution can be retried')
  })

  app.delete('/api/connections/:provider', async (req, res) => {
    const provider = req.params.provider as Provider
    if (provider !== 'hevy' && provider !== 'openwearables') throw new BadRequest('Unknown connection')
    await deleteSetting(db, provider === 'hevy' ? 'hevy' : 'ow')
    if (provider === 'hevy') await resetRoutine(db)
    await syncer.connectionChanged(provider, false)
    res.json({ ok: true })
  })

  // ---- settings, sync, sources ----

  /** Never the password. */
  async function offState() {
    const account = await getSetting(db, 'off')
    const counts: Record<string, number> = {}
    for (const r of (await db.query('select status, count(*)::int as n from off_contributions group by status')).rows) counts[r.status] = r.n
    return {
      hasAccount: Boolean(account?.userId && account.password),
      userId: account?.userId || null,
      enabled: account?.enabled === true,
      termsAccepted: Boolean(account?.termsAcceptedAt),
      paused: Boolean(account?.pausedAt),
      counts,
    }
  }

  app.get('/api/state', async (_req, res) => {
    const owSettings = await getSetting(db, 'ow')
    const hevySettings = await getSetting(db, 'hevy')
    const states = (await db.query('select * from sync_state')).rows
    const sync = []
    for (const type of DATA_TYPES) {
      // Hevy body weight arrives with the measurements job.
      const jobs = type === 'weight'
        ? [{ provider: 'openwearables' as const, type: 'weight' as const }, { provider: 'hevy' as const, type: 'measurements' as const }]
        : JOBS.filter((j) => j.type === type)
      for (const job of jobs) {
        if (job.provider === 'hevy' ? !hevySettings : !owSettings) continue
        const s = states.find((r) => r.provider === job.provider && r.type === job.type)
        // Heart rate has millions of readings and this is polled, so it is counted from its day summary.
        const [table, amount] = type === 'heart_rate' ? ['heart_rate_days', 'coalesce(sum(t.n), 0)'] : [type, 'count(*)']
        const count = await db.query(
          `select ${amount}::int as n from ${table} t join sources s on s.id = t.source_id
           where ${job.provider === 'hevy' ? "s.provider = 'hevy'" : "s.provider not in ('hevy', 'pewceps')"}`,
        )
        sync.push({
          type,
          provider: job.provider,
          lastSuccess: s?.last_success ?? null,
          lastError: s?.last_error ?? null,
          count: count.rows[0].n,
        })
      }
    }
    const preferences: Record<string, unknown> = {}
    for (const type of DATA_TYPES) preferences[type] = (await rankedSources(db, type)).map((s) => ({ ...s, on: isOn(s) }))
    res.json({
      openwearables: owSettings && {
        baseUrl: owSettings.baseUrl,
        userId: owSettings.userId,
        userName: owSettings.userName,
        hasKey: true,
      },
      hevy: hevySettings && { hasKey: true },
      usda: { connected: Boolean(await getSetting(db, 'usda')) },
      off: await offState(),
      timeZone: await getTimeZone(db),
      syncing: syncer.running,
      sync,
      sources: await allSources(db),
      preferences,
    })
  })

  app.post('/api/sync', (req, res) => {
    void syncer.run(req.body?.full === true)
    res.status(202).json({ ok: true })
  })

  app.put('/api/settings/timezone', async (req, res) => {
    const tz = text(req.body?.timeZone)
    if (!(await isTimeZone(db, tz))) throw new BadRequest('Unknown time zone')
    await setSetting(db, 'timezone', tz)
    res.json({ ok: true })
  })

  app.put('/api/sources/:id', async (req, res) => {
    if (typeof req.body?.globalEnabled !== 'boolean') throw new BadRequest('globalEnabled must be true or false')
    await db.query('update sources set global_enabled = $2 where id = $1', [Number(req.params.id) | 0, req.body.globalEnabled])
    res.json({ ok: true })
  })

  app.put('/api/preferences/:type', async (req, res) => {
    const { type } = req.params
    if (!isDataType(type)) throw new BadRequest('Unknown data type')
    const { order, enabled } = req.body ?? {}
    await transaction(db, async (c) => {
      if (Array.isArray(order)) {
        const known = (await rankedSources(c, type)).map((s) => s.id)
        if (order.length !== known.length || !known.every((id) => order.includes(id))) {
          throw new BadRequest('The source list changed; reload and try again')
        }
        for (const [position, id] of order.entries()) {
          await c.query('update source_prefs set position = $3 where type = $1 and source_id = $2', [type, id, position])
        }
      }
      if (enabled && Number.isInteger(enabled.id) && typeof enabled.value === 'boolean') {
        await c.query('update source_prefs set enabled = $3 where type = $1 and source_id = $2', [type, enabled.id, enabled.value])
      }
    })
    res.json({ ok: true })
  })

  // ---- AI assistants (MCP). Codes and the app list are shown only here, on the tailnet. ----

  const mcp = () => {
    if (!access) throw new BadRequest('The MCP endpoint is off')
    return access
  }

  app.get('/api/mcp', async (_req, res) => {
    res.json(access ? await access.status() : null)
  })

  app.post('/api/mcp/code', (_req, res) => {
    res.json(mcp().auth.codes.issue())
  })

  app.delete('/api/mcp/apps/:clientId', async (req, res) => {
    await mcp().auth.disconnect(req.params.clientId)
    res.json({ ok: true })
  })

  // Which groups of tools an app may use. Takes effect on the app's next request; stored data is untouched.
  app.put('/api/mcp/apps/:clientId/groups', async (req, res) => {
    const auth = mcp().auth
    const names = req.body?.disabled
    if (!Array.isArray(names) || !names.every((n) => typeof n === 'string')) throw new BadRequest('disabled must be a list of group names')
    const unknown = names.filter((n) => !isGroup(n))
    if (unknown.length) throw new BadRequest(`Unknown group: ${unknown.join(', ')}`)
    const disabled = GROUP_IDS.filter((g) => names.includes(g))
    if (disabled.length === GROUP_IDS.length) throw new BadRequest('An app needs at least one group. To cut it off completely, use Disconnect.')
    if (!(await auth.setDisabledGroups(req.params.clientId, disabled))) return void res.status(404).json({ error: 'App not found' })
    res.json({ ok: true })
  })

  app.put('/api/mcp/settings', async (req, res) => {
    const { publicUrl, tunnelToken, tunnelOn } = req.body ?? {}
    await mcp().update({ publicUrl, tunnelToken, tunnelOn })
    res.json({ ok: true })
  })

  app.post('/api/mcp/check', async (_req, res) => {
    res.json({ checks: await mcp().check() })
  })

  // ---- views ----

  app.get('/api/home', async (_req, res) => res.json(await homeView(db)))

  app.get('/api/heart-rate', async (req, res) => {
    const day = text(req.query.day)
    const valid = /^[12]\d{3}-\d{2}-\d{2}$/.test(day) && new Date(`${day}T00:00:00Z`).toJSON()?.startsWith(day)
    if (day && !valid) throw new BadRequest('Unknown day')
    res.json(await heartRateView(db, day || undefined))
  })

  app.get('/api/data/:type', async (req, res) => {
    const { type } = req.params
    const range = text(req.query.range) || '90d'
    if (!isDataType(type) || type === 'heart_rate' || !(range in RANGES)) throw new BadRequest('Unknown data type or range')
    res.json(await typeView(db, type, range, text(req.query.metric)))
  })

  app.get('/api/data/:type/records', async (req, res) => {
    const { type } = req.params
    if (!isDataType(type) || type === 'heart_rate') throw new BadRequest('Unknown data type')
    const offset = Math.max(0, Number(req.query.offset) || 0)
    const all = await records(db, type, await getTimeZone(db))
    res.json({ total: all.length, rows: all.slice(offset, offset + 50) })
  })

  app.get('/api/workouts/:sourceId/:id', async (req, res) => {
    const detail = await workoutDetail(db, Number(req.params.sourceId) | 0, req.params.id)
    if (!detail) return void res.status(404).json({ error: 'Workout not found' })
    res.json(detail)
  })

  // ---- workout preferences and plan. Preferences change only here; plans are written by assistants over MCP. ----

  /** The picked plan type, without the writing guide that only assistants need. */
  const pickView = async () => {
    const { guide: _, ...pick } = await currentPick(db)
    return pick
  }

  app.get('/api/workouts/preferences', async (_req, res) => {
    const { answers } = await readPreferences(db)
    res.json({ sections: SECTIONS, answers, planType: await pickView(), suggestions: await pendingSuggestions(db, answers) })
  })

  // The person decides on what an assistant suggested. Accepting is the only way a suggestion changes a preference.
  // (Not the same path shape as PUT /preferences/:key: this is a POST with two more segments.)
  for (const [action, accept] of [['accept', true], ['decline', false]] as const) {
    app.post(`/api/workouts/preferences/suggestions/:id/${action}`, async (req, res) => {
      const id = Number(req.params.id)
      if (!Number.isInteger(id) || id < 1 || id > 2 ** 31 - 1) throw new BadRequest('Unknown suggestion')
      const { key, value } = await decide(db, id, accept)
      if (accept) pushSoon(db)
      res.json({ ok: true, key, value, planType: await pickView() })
    })
  }

  // The answer carries the plan type the preferences give now, because most fields can change it.
  app.put('/api/workouts/preferences/:key', async (req, res) => {
    if (req.body?.value === undefined) throw new BadRequest('value is missing')
    await savePreference(db, req.params.key, req.body.value)
    pushSoon(db)
    res.json({ ok: true, planType: await pickView() })
  })

  app.get('/api/workouts/plan', async (_req, res) => res.json(await currentPlan(db)))

  app.get('/api/workouts/progress', async (req, res) => {
    const week = text(req.query.week)
    if (week && !isRealDay(week)) throw new BadRequest('Use a date like 2026-12-21 for week')
    res.json(await progressView(db, week || undefined))
  })

  app.post('/api/workouts/plan/restore', async (req, res) => {
    const version = req.body?.version
    if (!Number.isInteger(version) || version < 1 || version > 2 ** 31 - 1) throw new BadRequest('Unknown version')
    if (!(await restorePlan(db, version))) return void res.status(404).json({ error: 'Version not found' })
    pushSoon(db)
    res.json({ ok: true })
  })

  // Undo and redo are the same request with the opposite effect, and either can be repeated safely.
  for (const [action, undone] of [['undo', true], ['redo', false]] as const) {
    app.post(`/api/workouts/changes/${action}`, async (req, res) => {
      const { version, change_id: id } = req.body ?? {}
      if (!Number.isInteger(version) || version < 1 || version > 2 ** 31 - 1) throw new BadRequest('Unknown version')
      if (typeof id !== 'string' || !id || id.length > 200) throw new BadRequest('Unknown change')
      if (!(await setUndone(db, version, id, undone))) return void res.status(404).json({ error: 'Change not found' })
      pushSoon(db)
      res.json({ ok: true })
    })
  }

  // ---- pain and soreness: advice only. Checks, answers and choices are the person's; deleting removes all of it. ----

  app.get('/api/workouts/pain', async (_req, res) => res.json(await painView(db)))
  app.post('/api/workouts/pain/check', async (req, res) => {
    await submitCheck(db, req.body ?? {})
    pushSoon(db)
    res.json({ ok: true })
  })
  app.post('/api/workouts/pain/episodes/:id/answer', async (req, res) => {
    await answerEpisode(db, req.params.id, req.body ?? {})
    pushSoon(db)
    res.json({ ok: true })
  })
  app.post('/api/workouts/pain/episodes/:id/gone', async (req, res) => {
    await episodeGone(db, req.params.id)
    pushSoon(db)
    res.json({ ok: true })
  })
  app.post('/api/workouts/pain/episodes/:id/long-term', async (req, res) => {
    await episodeLongTerm(db, req.params.id)
    pushSoon(db)
    res.json({ ok: true })
  })
  app.post('/api/workouts/pain/choices', async (req, res) => {
    const id = await choose(db, req.body ?? {})
    pushSoon(db)
    res.json({ ok: true, id })
  })
  app.post('/api/workouts/pain/choices/:id/undo', async (req, res) => {
    await undoPainChoice(db, req.params.id, req.body?.part)
    pushSoon(db)
    res.json({ ok: true })
  })
  app.delete('/api/workouts/pain', async (_req, res) => {
    await deletePainHistory(db)
    pushSoon(db)
    res.json({ ok: true })
  })

  // ---- recovery: a score for today and one question. A yes covers today only; nothing on the MCP port reads or answers it. ----

  /** The day in the body is the person's local day, a real calendar day. */
  const recoveryDay = (v: unknown) => {
    if (typeof v !== 'string' || !isRealDay(v)) throw new BadRequest('Use a date like 2026-12-21 for day')
    return v
  }
  app.get('/api/workouts/recovery', async (_req, res) => res.json(await recoveryView(db)))
  app.post('/api/workouts/recovery/answer', async (req, res) => {
    const { version, index, choice } = req.body ?? {}
    const day = recoveryDay(req.body?.day)
    if (!Number.isInteger(version) || version < 1 || version > 2 ** 31 - 1) throw new BadRequest('Unknown plan version')
    if (!Number.isInteger(index) || index < 0 || index > 99) throw new BadRequest('Unknown plan day')
    if (choice !== 'easier' && choice !== 'keep') throw new BadRequest('Answer with easier or keep')
    await answerRecovery(db, { day, version, index, choice })
    pushSoon(db)
    res.json({ ok: true })
  })
  app.post('/api/workouts/recovery/undo', async (req, res) => {
    await undoRecovery(db, recoveryDay(req.body?.day))
    pushSoon(db)
    res.json({ ok: true })
  })

  // ---- The next workout as one routine in Hevy. Off until the person turns it on here; nothing on the MCP port can. ----

  app.get('/api/workouts/hevy-routine', async (_req, res) => res.json(await routineView(db)))
  const doing: [string, () => Promise<unknown>][] = [
    ['enable', () => enableRoutine(db)],
    ['disable', () => disableRoutine(db)],
    ['retry', () => act(db, 'retry')],
    ['replace', () => act(db, 'replace')],
    ['recreate', () => act(db, 'recreate')],
  ]
  for (const [name, run] of doing) {
    app.post(`/api/workouts/hevy-routine/${name}`, async (_req, res) => {
      await run()
      res.json(await routineView(db))
    })
  }

  // ---- "Make my plan". The helper on the Mac asks for AI jobs here; the person reviews the draft. ----

  const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v)
  /** An id in the path that is not a uuid is a draft that does not exist. */
  const draftId = (v: string) => {
    if (!uuid(v)) throw new DraftError('Draft not found', 404)
    return v
  }

  // The helper waits here for work (a long poll). Its answer comes back on the next route.
  app.post('/api/ai/claim', async (req, res) => {
    const provider = text(req.body?.provider)
    if (!provider || provider.length > 50) throw new BadRequest('provider is missing')
    const gone = new AbortController()
    res.on('close', () => gone.abort())
    const job = await claimWait(db, provider, Number(process.env.AI_CLAIM_WAIT_MS ?? 20_000), gone.signal)
    res.json({ job })
  })

  app.post('/api/ai/jobs/:id/result', async (req, res) => {
    if (!uuid(req.params.id)) return void res.status(404).json({ error: 'Not found' })
    const { claim, output, error } = req.body ?? {}
    if (!uuid(claim)) throw new BadRequest('claim is missing')
    const isOutput = output !== null && typeof output === 'object' && !Array.isArray(output)
    if (typeof error !== 'string' && !isOutput) throw new BadRequest('Send output (an object) or error (text)')
    const accepted = await finishJob(db, req.params.id, claim, typeof error === 'string' ? { error } : { output }, JOB_HANDLERS)
    res.json({ accepted })
  })

  app.get('/api/workouts/draft', async (_req, res) => res.json(await draftView(db)))
  app.post('/api/workouts/draft', async (req, res) => {
    await requestDraft(db, req.body?.note)
    res.json(await draftView(db))
  })
  app.post('/api/workouts/draft/:id/accept', async (req, res) => {
    await acceptDraft(db, draftId(req.params.id))
    res.json({ ok: true })
  })
  app.post('/api/workouts/draft/:id/discard', async (req, res) => {
    await discardDraft(db, draftId(req.params.id))
    res.json({ ok: true })
  })
  app.post('/api/workouts/draft/:id/cancel', async (req, res) => {
    await cancelDraft(db, draftId(req.params.id))
    res.json({ ok: true })
  })

  // "Suggest my goals": the same queue and helper. Only the person accepts, and only here.
  app.get('/api/workouts/goals', async (_req, res) => res.json(await goalsView(db)))
  app.post('/api/workouts/goals', async (req, res) => {
    await requestGoals(db, req.body?.note)
    res.json(await goalsView(db))
  })
  app.post('/api/workouts/goals/:id/accept', async (req, res) => {
    await acceptGoals(db, draftId(req.params.id), req.body)
    res.json({ ok: true })
  })
  app.post('/api/workouts/goals/:id/discard', async (req, res) => {
    await discardGoals(db, draftId(req.params.id))
    res.json({ ok: true })
  })
  app.post('/api/workouts/goals/:id/cancel', async (req, res) => {
    await cancelGoals(db, draftId(req.params.id))
    res.json({ ok: true })
  })

  // ---- The weekly check-in. Off until the person turns it on here; nothing on the MCP port can. ----

  app.get('/api/workouts/checkin', async (_req, res) => res.json(await checkinView(db)))
  for (const [name, run] of [['enable', enableCheckin], ['disable', disableCheckin], ['now', checkinNow], ['retry', retryCheckin]] as const) {
    app.post(`/api/workouts/checkin/${name}`, async (_req, res) => {
      await run(db)
      res.json(await checkinView(db))
    })
  }
  /** The week in the path is the Monday of a check-in; anything else is a check-in that does not exist. */
  const checkinWeek = (v: string) => {
    if (!isRealDay(v) || weekOf(v) !== v) throw new CheckinError('Check-in not found.', 404)
    return v
  }
  app.post('/api/workouts/checkin/:week/apply', async (req, res) => {
    await applyCheckin(db, checkinWeek(req.params.week), req.body?.chosen)
    res.json({ ok: true })
  })
  app.post('/api/workouts/checkin/:week/keep', async (req, res) => {
    await keepCheckin(db, checkinWeek(req.params.week))
    res.json({ ok: true })
  })

  app.use('/api', (_req, res) => void res.status(404).json({ error: 'Not found' }))

  if (webDir && existsSync(webDir)) {
    app.use(express.static(webDir))
    app.get('/{*path}', (_req, res) => res.sendFile(join(webDir, 'index.html')))
  }

  const onError: ErrorRequestHandler = (err, req, res, _next) => {
    if (err instanceof BadRequest || err instanceof BadPreference || err instanceof BadSetting || err instanceof PainBad) return void res.status(400).json({ error: err.message })
    if (err instanceof DecisionError || err instanceof DraftError || err instanceof CheckinError) return void res.status(err.status).json({ error: err.message })
    if (err instanceof RoutineConflict || err instanceof RecoveryConflict) return void res.status(409).json({ error: err.message })
    if (err instanceof PainMissing) return void res.status(404).json({ error: err.message })
    if (err instanceof HttpError) return void res.status(502).json({ error: err.message })
    // Body parser errors quote the request body, which can hold a key: do not log them.
    if (err.type) return void res.status(err.status ?? 400).json({ error: 'Bad request' })
    console.error(`${req.method} ${req.path}: ${err.message}`)
    res.status(500).json({ error: 'Something went wrong on the server' })
  }
  app.use(onError)
  return app
}
