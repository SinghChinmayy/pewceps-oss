import assert from 'node:assert/strict'
import { afterEach, beforeEach, describe, mock, test } from 'node:test'
import { claimJob, claimWait, enqueueJob, finishJob, forgetHelper, helperStatus, JobBusy, latestJob, settleJob, waiters, type Handlers, type JobStatus, type Verdict } from '../src/workouts/ai-jobs.js'
import { queue, REQUEST } from './draft-helpers.js'
import { harness } from './helpers.js'

let h: Awaited<ReturnType<typeof harness>>
beforeEach(async () => {
  h = await harness()
  forgetHelper()
})
afterEach(async () => {
  mock.timers.reset()
  await h.close()
})

const handlersFor = (verdict: Verdict | ((output: unknown) => Verdict | Promise<Verdict>)): Handlers => {
  const handler = { rejected: 'Rejected:', check: async (_db: unknown, _job: unknown, output: unknown) => (typeof verdict === 'function' ? verdict(output) : verdict) }
  return { plan: handler, checkin: handler, goals: handler }
}
const GOOD: Verdict = { ok: true, result: { plan: 'p' } }
const row = async (id: string) => (await h.db.query('select * from ai_jobs where id = $1', [id])).rows[0]
/** A job that is running, with its claim. */
const running = async (request = REQUEST) => {
  const id = await queue(h.db, 'note', request)
  const job = (await claimJob(h.db, 'test'))!
  assert.equal(job.id, id)
  return job
}

describe('claiming', () => {
  test('two helpers asking at once get one job between them', async () => {
    await queue(h.db, 'one')
    const [a, b] = await Promise.all([claimJob(h.db, 'a'), claimJob(h.db, 'b')])
    assert.equal([a, b].filter(Boolean).length, 1)
    const got = (a ?? b)!
    assert.deepEqual([got.system, got.prompt, got.schema], [REQUEST.system, REQUEST.prompt, REQUEST.schema])
    const saved = await row(got.id)
    assert.deepEqual([saved.status, saved.claims, saved.claim, saved.provider === 'a' || saved.provider === 'b'], ['running', 1, got.claim, true])
    assert.equal(await claimJob(h.db, 'c'), null)
  })

  test('only one job of a kind can be waiting, running or ready', async () => {
    const id = await queue(h.db)
    await assert.rejects(queue(h.db), JobBusy)
    const job = (await claimJob(h.db, 'x'))!
    await assert.rejects(queue(h.db), JobBusy)
    await finishJob(h.db, id, job.claim, { output: {} }, handlersFor(GOOD))
    await assert.rejects(queue(h.db), JobBusy, 'a ready draft still blocks')
    // A new request may replace the ready one in the same step; a refusal changes nothing.
    const next = await queue(h.db, 'again', REQUEST, id)
    assert.equal((await row(id)).status, 'discarded')
    assert.equal((await row(next)).status, 'waiting')
    await assert.rejects(queue(h.db, 'x', REQUEST, next), JobBusy)
    assert.equal((await row(next)).status, 'waiting')
    await assert.rejects(enqueueJob({ connect: () => Promise.reject(new Error('db down')) } as never, 'plan', { note: '', basedOn: null, request: REQUEST }), /db down/)
  })

  test('a job whose helper went silent is given out again once, then fails', async () => {
    const id = await queue(h.db)
    const first = (await claimJob(h.db, 'a'))!
    assert.equal(await claimJob(h.db, 'b'), null, 'a fresh claim is left alone')
    await h.db.query(`update ai_jobs set claimed_at = now() - interval '11 minutes'`)
    const second = (await claimJob(h.db, 'b'))!
    assert.deepEqual([second.id, second.claim === first.claim, (await row(id)).claims], [id, false, 2])
    // The first helper's late answer is ignored.
    assert.equal(await finishJob(h.db, id, first.claim, { output: {} }, handlersFor(GOOD)), false)
    assert.equal((await row(id)).status, 'running')

    await h.db.query(`update ai_jobs set claimed_at = now() - interval '11 minutes'`)
    assert.equal(await claimJob(h.db, 'c'), null)
    const failed = await row(id)
    assert.deepEqual([failed.status, failed.error, failed.request, failed.claim], ['failed', 'The AI helper stopped before it finished. Try again.', null, null])
    assert.equal(await finishJob(h.db, id, second.claim, { output: {} }, handlersFor(GOOD)), false)
  })
})

describe('waiting for a job', () => {
  test('gives a waiting job at once and notes the helper', async () => {
    assert.deepEqual(helperStatus(), { online: false, provider: null })
    const id = await queue(h.db)
    const job = await claimWait(h.db, 'mac', 5000, new AbortController().signal)
    assert.equal(job?.id, id)
    assert.deepEqual(helperStatus(), { online: true, provider: 'mac' })
    assert.equal(waiters(), 0)
  })

  test('wakes when a job is queued, and runs out of time without one', async () => {
    const started = Date.now()
    assert.equal(await claimWait(h.db, 'mac', 60, new AbortController().signal), null)
    assert.ok(Date.now() - started >= 50)
    assert.equal(waiters(), 0)

    const waiting = claimWait(h.db, 'mac', 5000, new AbortController().signal)
    await new Promise((r) => setTimeout(r, 30))
    assert.equal(waiters(), 1)
    const id = await queue(h.db)
    assert.equal((await waiting)?.id, id)
    assert.equal(waiters(), 0)
  })

  test('a job queued while the first look is still going is seen too', async () => {
    let gate!: () => void
    const held = new Promise<void>((r) => (gate = r))
    let once = true
    // The first claim finds nothing, then stays on the line while a job is queued behind it.
    const slow = {
      query: async (sql: string, params?: unknown[]) => {
        const r = await h.db.query(sql, params)
        if (once && sql.includes("set status = 'running'")) {
          once = false
          await held
        }
        return r
      },
    }
    const waiting = claimWait(slow as never, 'mac', 5000, new AbortController().signal)
    await new Promise((r) => setTimeout(r, 30))
    const id = await queue(h.db)
    gate()
    assert.equal((await waiting)?.id, id)
    assert.equal(waiters(), 0)
  })

  test('stops at once when the helper goes away, and frees what it held', async () => {
    const gone = new AbortController()
    const waiting = claimWait(h.db, 'mac', 60_000, gone.signal)
    await new Promise((r) => setTimeout(r, 20))
    assert.equal(waiters(), 1)
    gone.abort()
    assert.equal(await waiting, null)
    assert.equal(waiters(), 0)
    // Already gone before it starts.
    const before = new AbortController()
    before.abort()
    assert.equal(await claimWait(h.db, 'mac', 60_000, before.signal), null)
    assert.equal(waiters(), 0)
  })

  test('a job taken just as the helper left goes back to waiting', async () => {
    const id = await queue(h.db)
    let gate!: () => void
    const held = new Promise<void>((r) => (gate = r))
    const slow = {
      query: async (sql: string, params?: unknown[]) => {
        const r = await h.db.query(sql, params)
        if (sql.includes("set status = 'running'")) await held
        return r
      },
    }
    const gone = new AbortController()
    const waiting = claimWait(slow as never, 'mac', 60_000, gone.signal)
    await new Promise((r) => setTimeout(r, 30))
    gone.abort()
    assert.equal(await waiting, null)
    gate()
    await new Promise((r) => setTimeout(r, 100))
    const back = await row(id)
    assert.deepEqual([back.status, back.claims, back.claim], ['waiting', 0, null])
    assert.equal(waiters(), 0)
  })

  test('and when nothing was taken, there is nothing to give back', async () => {
    let gate!: () => void
    const held = new Promise<void>((r) => (gate = r))
    const slow = {
      query: async (sql: string, params?: unknown[]) => {
        const r = await h.db.query(sql, params)
        if (sql.includes("set status = 'running'")) await held
        return r
      },
    }
    const gone = new AbortController()
    const waiting = claimWait(slow as never, 'mac', 60_000, gone.signal)
    await new Promise((r) => setTimeout(r, 30))
    gone.abort()
    gate()
    assert.equal(await waiting, null)
    await new Promise((r) => setTimeout(r, 30))
    assert.equal(waiters(), 0)
  })

  test('a database error is passed on and nothing is left listening', async () => {
    const broken = { query: () => Promise.reject(new Error('db down')) }
    await assert.rejects(claimWait(broken as never, 'mac', 5000, new AbortController().signal), /db down/)
    assert.equal(waiters(), 0)
  })

  test('the helper is online for a minute after its last claim', async () => {
    mock.timers.enable({ apis: ['Date'], now: Date.now() })
    await claimWait(h.db, 'mac', 0, new AbortController().signal)
    mock.timers.tick(59_000)
    assert.equal(helperStatus().online, true)
    mock.timers.tick(2_000)
    assert.deepEqual(helperStatus(), { online: false, provider: null })
  })
})

describe('the answer', () => {
  test('a good answer is kept as the result and the claim is spent', async () => {
    const job = await running()
    assert.equal(await finishJob(h.db, job.id, job.claim, { output: { a: 1 } }, handlersFor((o) => ({ ok: true, result: { got: o } }))), true)
    const saved = await row(job.id)
    assert.deepEqual([saved.status, saved.result, saved.claim, saved.error, saved.finished_at !== null], ['ready', { got: { a: 1 } }, null, null, true])
    assert.equal(await finishJob(h.db, job.id, job.claim, { output: {} }, handlersFor(GOOD)), false, 'a second answer is ignored')
  })

  test('an answer with the wrong claim, or for another job, changes nothing', async () => {
    const job = await running()
    for (const [id, claim] of [[job.id, '00000000-0000-4000-8000-000000000000'], ['00000000-0000-4000-8000-000000000000', job.claim]]) {
      assert.equal(await finishJob(h.db, id, claim, { output: {} }, handlersFor(GOOD)), false)
      assert.equal(await finishJob(h.db, id, claim, { error: 'x' }, handlersFor(GOOD)), false)
    }
    assert.equal((await row(job.id)).status, 'running')
  })

  test('an error fails the job with one short plain line', async () => {
    for (const [given, shown] of [
      ['Claude on this Mac is not signed in.\nOpen Terminal\t\x07 now', 'Claude on this Mac is not signed in. Open Terminal now'],
      ['x'.repeat(1000), 'x'.repeat(300)],
      ['   ', 'The AI helper reported a problem.'],
      [42, '42'],
    ] as const) {
      const job = await running()
      assert.equal(await finishJob(h.db, job.id, job.claim, { error: given }, handlersFor(GOOD)), true)
      const saved = await row(job.id)
      assert.deepEqual([saved.status, saved.error, saved.request, saved.claim], ['failed', shown, null, null])
      await settleJob(h.db, job.id, 'plan', ['failed'], 'discarded')
    }
  })

  test('problems are sent back once, with the first answer and the list in the prompt', async () => {
    const job = await running({ system: 'sys', prompt: 'original prompt', schema: { s: 1 } })
    const answer = { plan: 'first try' }
    assert.equal(await finishJob(h.db, job.id, job.claim, { output: answer }, handlersFor({ ok: false, problems: ['Chest has 24 sets.', 'Day 2 is too long.'] })), true)
    const again = await row(job.id)
    assert.deepEqual([again.status, again.attempt, again.claims, again.claim, again.claimed_at], ['waiting', 2, 0, null, null])
    assert.equal(again.request.system, 'sys')
    assert.deepEqual(again.request.schema, { s: 1 })
    assert.match(again.request.prompt, /^original prompt\n/)
    assert.match(again.request.prompt, /YOUR PREVIOUS ANSWER[^\n]*\n\{"plan":"first try"\}/)
    assert.match(again.request.prompt, /PROBLEMS WITH IT[^\n]*\n- Chest has 24 sets\.\n- Day 2 is too long\./)
    // The helper gets the longer prompt.
    const next = (await claimJob(h.db, 'again'))!
    assert.equal(next.prompt, again.request.prompt)

    // The second time the job fails, with at most three problems, and the prompt is not kept.
    const four = ['One.', 'Two.', 'Three.', 'Four.']
    assert.equal(await finishJob(h.db, job.id, next.claim, { output: answer }, handlersFor({ ok: false, problems: four })), true)
    const failed = await row(job.id)
    assert.deepEqual([failed.status, failed.error, failed.request], ['failed', 'Rejected: One. Two. Three.', null])
  })

  test('a long first answer is cut in the retry prompt, and a missing one is shown as null', async () => {
    const big = await running()
    await finishJob(h.db, big.id, big.claim, { output: { text: 'y'.repeat(30_000) } }, handlersFor({ ok: false, problems: ['Bad.'] }))
    const prompt = (await row(big.id)).request.prompt as string
    assert.ok(prompt.length < 21_000 && prompt.includes('…(cut)'))
    await settleJob(h.db, big.id, 'plan', ['waiting'], 'cancelled')

    const none = await running()
    await finishJob(h.db, none.id, none.claim, { output: undefined }, handlersFor({ ok: false, problems: ['Bad.'] }))
    assert.match((await row(none.id)).request.prompt, /YOUR PREVIOUS ANSWER[^\n]*\nnull\n/)
  })

  test('an answer that arrives after the job was cancelled never lands', async () => {
    const job = await running()
    assert.equal(await settleJob(h.db, job.id, 'plan', ['waiting', 'running'], 'cancelled'), true)
    assert.equal(await finishJob(h.db, job.id, job.claim, { output: {} }, handlersFor(GOOD)), false)
    assert.equal(await finishJob(h.db, job.id, job.claim, { error: 'late' }, handlersFor(GOOD)), false)
    const saved = await row(job.id)
    assert.deepEqual([saved.status, saved.result, saved.request, saved.error], ['cancelled', null, null, null])
  })

  test('cancelling while the answer is being checked wins in every case', async () => {
    const cases: [string, Verdict][] = [['good', GOOD], ['problems', { ok: false, problems: ['Bad.'] }]]
    for (const [name, verdict] of cases) {
      const job = await running()
      const cancelDuring = handlersFor(async () => {
        await settleJob(h.db, job.id, 'plan', ['running'], 'cancelled')
        return verdict
      })
      assert.equal(await finishJob(h.db, job.id, job.claim, { output: {} }, cancelDuring), false, name)
      const saved = await row(job.id)
      assert.deepEqual([saved.status, saved.result, saved.request], ['cancelled', null, null], name)
    }
    // The same for the second, final failure.
    const job = await running()
    await h.db.query(`update ai_jobs set attempt = 2 where id = $1`, [job.id])
    const cancelDuring = handlersFor(async () => {
      await settleJob(h.db, job.id, 'plan', ['running'], 'cancelled')
      return { ok: false, problems: ['Bad.'] }
    })
    assert.equal(await finishJob(h.db, job.id, job.claim, { output: {} }, cancelDuring), false)
    assert.equal((await row(job.id)).status, 'cancelled')
  })
})

describe('what the person sees and does', () => {
  test('a running job whose helper went silent shows as waiting, so the page can say the helper is away', async () => {
    await queue(h.db)
    await claimJob(h.db, 'x')
    assert.equal((await latestJob(h.db, 'plan'))?.status, 'running')
    await h.db.query(`update ai_jobs set claimed_at = now() - interval '11 minutes'`)
    assert.equal((await latestJob(h.db, 'plan'))?.status, 'waiting')
  })

  test('every final state clears the prompt, and the ones the person closes clear the result too', async () => {
    const finals: [JobStatus[], 'cancelled' | 'discarded' | 'accepted', string][] = [
      [['waiting'], 'cancelled', 'waiting'],
      [['ready'], 'discarded', 'ready'],
      [['ready'], 'accepted', 'ready'],
    ]
    for (const [from, to, start] of finals) {
      const job = await running()
      if (start === 'ready') await finishJob(h.db, job.id, job.claim, { output: {} }, handlersFor(GOOD))
      else await h.db.query(`update ai_jobs set status = 'waiting', claim = null where id = $1`, [job.id])
      assert.equal(await settleJob(h.db, job.id, 'plan', ['failed'], to), false, 'a state it is not in')
      assert.equal(await settleJob(h.db, job.id, 'plan', from, to), true)
      const saved = await row(job.id)
      assert.deepEqual([saved.status, saved.request, saved.result, saved.claim, saved.finished_at !== null], [to, null, null, null, true])
    }
  })

  test('the newest job is shown only while the person still has something to do about it', async () => {
    assert.equal(await latestJob(h.db, 'plan'), null)
    const first = await queue(h.db, 'first')
    assert.deepEqual((await latestJob(h.db, 'plan'))?.status, 'waiting')
    const job = (await claimJob(h.db, 'x'))!
    await finishJob(h.db, first, job.claim, { error: 'Broke' }, handlersFor(GOOD))
    const failed = await latestJob(h.db, 'plan')
    assert.deepEqual([failed?.status, failed?.error, failed?.note], ['failed', 'Broke', 'first'])
    // A newer job hides the failed one, and when that is closed the older failure does not come back.
    await queue(h.db, 'second')
    assert.equal((await latestJob(h.db, 'plan'))?.note, 'second')
    const j2 = (await claimJob(h.db, 'x'))!
    await finishJob(h.db, j2.id, j2.claim, { output: {} }, handlersFor(GOOD))
    await settleJob(h.db, j2.id, 'plan', ['ready'], 'accepted')
    assert.equal(await latestJob(h.db, 'plan'), null)
  })
})
