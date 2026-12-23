/**
 * Reads what the weekly check-in needs: the week views, the Hevy history and the pain notes, as plain data for the rules in
 * checkin-rules.ts and checkin-time.ts. Nothing is decided here.
 */
import type { Queryable } from '../db.js'
import { addDays, localStamp, weekOf } from '../views.js'
import { CHECKIN_RULES, type CheckinInput, type EntryFacts, type Exposure, type Option } from './checkin-rules.js'
import { isOver, type WeekFacts } from './checkin-time.js'
import { jointLabel, sameExercise, swapOptions, type Label } from './pain.js'
import { swapCatalogue, timesDone } from './pain-check.js'
import { liftDay, muscleNow } from './goal-facts.js'
import { readPreferences } from './preferences.js'
import { buildWeek, foldOf, withCurrentTargets, type Context, type Version } from './progress.js'
import { isSame, keyOf } from './sets.js'
import { isEasier, MISS_START, weekNumber } from './targets.js'

const HISTORY_WEEKS = 8
const SECONDS_IN_MINUTE = 60

const LABEL_WORDS: Record<Label, string> = { new: 'new', ongoing: 'ongoing', returning: 'returning', long_term: 'long-term', gone: 'gone', unknown: 'unknown' }

/** What the time rules need to know about a week. The plan covers it only when the newest version is the one in force. */
export async function weekFacts(db: Queryable, ctx: Context, week: string): Promise<WeekFacts> {
  // There is a plan version, so every week has a view.
  const view = (await buildWeek(db, ctx, week))!
  return { week, covered: view.version === ctx.current!.version && view.week !== null && !view.ended, days: view.days.map((d) => d.status) }
}

/** The muscles of every exercise in the catalogue, for counting hard sets. */
export const muscleMap = (ctx: Context) => new Map([...ctx.catalogue].map(([id, c]) => [id, { primaryMuscle: c.primary, secondaryMuscles: c.secondary }]))

/** Everything the rules need for the check-in of `week`, which must be covered by the newest plan (see weekFacts). */
export async function gatherInput(db: Queryable, ctx: Context, week: string): Promise<CheckinInput> {
  const version = ctx.current!
  const plan = withCurrentTargets(ctx, version)
  const folds = foldOf(ctx, version)
  const { answers } = await readPreferences(db)
  const { today, tz } = ctx

  // The checked week and the weeks before it, newest first.
  const views: NonNullable<Awaited<ReturnType<typeof buildWeek>>>[] = []
  for (let k = 0; k < HISTORY_WEEKS; k++) views.push((await buildWeek(db, ctx, addDays(week, -7 * k)))!)
  const now = views[0]
  const before = views[1].planned > 0 ? { done: views[1].done, planned: views[1].planned } : null

  // Hevy history of the last 12 weeks, and which workouts say nothing about strength.
  const from = addDays(today, 1 - CHECKIN_RULES.stall.recentDays - CHECKIN_RULES.stall.earlierDays)
  const skips = new Set([...ctx.resolved.skips.values()].flatMap((m) => [...m.keys()]))
  const history = ctx.hevy.filter((w) => w.day >= from && w.day <= today)
  const split = addDays(today, 1 - CHECKIN_RULES.stall.recentDays)
  const open = ctx.resolved.episodes.filter((s) => s.episode.closedAt === null).map((s) => ({ s, last: s.episode.reports.at(-1)! }))

  const catalogue = await swapCatalogue(db)
  const planKeys = new Set(plan.days.flatMap((d) => d.exercises.map(keyOf)))
  const counts = timesDone(ctx)

  // Every applied check-in makes a new version, so in weeks under another version the day is found by its name.
  const pastDays = (i: number) => views.flatMap((v) => (v.version === version.version ? v.days[i] : v.days.find((d) => d.name === plan.days[i].name)) ?? [])

  const known = [...ctx.known.values()]
  /** Whether a newer version than `v` had taken over by the time of the workout. */
  const newer = (v: Version, w: { day: string; at: number }) => known.some((o) => o.version > v.version && (o.from_week === null ? o.created_at.getTime() <= w.at : o.from_week <= w.day))

  const entries = plan.days.map((day, i) =>
    day.exercises.map((e, j): EntryFacts => {
      const exposures = history.flatMap((w): Exposure[] => {
        const sets = w.exercises.filter((x) => isSame(e, x)).flatMap((x) => x.sets)
        return sets.length ? [{ day: w.day, sets, away: isEasier(plan, weekNumber(plan, weekOf(w.day))) || skips.has(`${keyOf(e)}|${w.sourceId}|${w.id}`) || ctx.easedWorkouts.has(`${w.sourceId}|${w.id}`) }] : []
      })
      const results = pastDays(i).slice(0, CHECKIN_RULES.skippedOf).map((d) => ({ done: d.status === 'done', x: d.exercises.find((x) => keyOf(x.exercise) === keyOf(e)) }))
      // The cuts of each version until a newer one took over: an older version goes on counting after that.
      const cuts = known.flatMap((v) =>
        foldOf(ctx, v)
          .flatMap((d, a) => (v.version === version.version ? a === i : v.plan.days[a].name === day.name) ? d.filter((_, b) => keyOf(v.plan.days[a].exercises[b]) === keyOf(e)) : [])
          .flatMap((f) => f.changes)
          .filter((c) => !c.undone && c.reason.startsWith(MISS_START) && c.workout.day >= split && !newer(v, c.workout)),
      )
      const info = e.exercise_id === undefined ? undefined : ctx.catalogue.get(e.exercise_id)
      const original = e.exercise_id !== undefined && info ? { id: e.exercise_id, title: e.name, type: info.type, equipment: info.equipment, primary: info.primary } : null
      return {
        // A day made easier was asked less, so meeting it is no reason to add work, and missing it none to cut.
        result: now.days[i].eased ? null : now.days[i].exercises[j].result,
        exposures,
        cuts: cuts.length,
        skipped: results.filter((r) => r.done && r.x?.result === 'skipped' && r.x.note === null).length,
        atTop: folds[i][j].note !== null && e.duration_s === undefined,
        pain: Math.max(0, ...open.filter(({ last }) => last.exercises.some((ref) => sameExercise(ref, keyOf(e), e.name))).map(({ last }) => last.score)),
        choices: (sameType) =>
          original
            ? swapOptions({ original, catalogue, planKeys, avoid: String(answers.avoidExercises ?? ''), equipment: typeof answers.equipment === 'string' ? answers.equipment : undefined, timesDone: counts, limit: CHECKIN_RULES.swapChoices, sameType }).map(({ id, title }) => ({ id, title }))
            : [],
      }
    }),
  )

  // How long the last workouts of each day took.
  const minutes = new Map<string, number>()
  const { rows } = await db.query(
    `select source_id, ext_id, duration_s from workouts where source_id in (select id from sources where provider = 'hevy') and duration_s > 0 and start_at >= $1::date::timestamp at time zone $2`,
    [addDays(week, -7 * HISTORY_WEEKS), tz],
  )
  for (const r of rows) minutes.set(`${r.source_id}|${r.ext_id}`, r.duration_s / SECONDS_IN_MINUTE)
  const lengths = plan.days.map((_, i) =>
    pastDays(i).flatMap((d) => (d.workout ? [minutes.get(`${d.workout.sourceId}|${d.workout.id}`)] : [])).filter((m): m is number => m !== undefined).slice(0, CHECKIN_RULES.longWorkouts),
  )

  // Losing weight while keeping muscle holds the weights and the sets: no set is added.
  const muscle = await muscleNow(db, answers, today, tz, () => ctx.hevy.map((w) => liftDay(w.day, w.exercises.map((x) => ({ id: x.exerciseId, title: x.title, sets: x.sets })), (id) => ctx.catalogue.get(id)?.type)))
  const last = addDays(week, 6)
  const added = (await db.query(`select options, chosen from plan_checkins where status = 'applied' and decided_at >= $1::date::timestamp at time zone $2`, [addDays(today, -CHECKIN_RULES.addedWithinDays), tz])).rows
  return {
    plan,
    today,
    number: weekNumber(plan, week),
    keepMuscle: muscle?.mode === 'keep',
    sessionMinutes: ctx.sessionMinutes,
    priority: ctx.priority,
    daysPerWeek: Number(answers.daysPerWeek) > 0 ? Number(answers.daysPerWeek) : null,
    // Days still to come are not missed; on Sunday evening they are.
    attendance: { done: now.done, planned: now.planned - (isOver(week, today, localStamp(ctx.now, tz).slice(11)) ? 0 : now.days.filter((d) => d.status === 'upcoming').length) },
    before,
    entries,
    lengths,
    soreALot: ctx.pain.checks.some((c) => c.soreness === 'a_lot' && localStamp(c.at, tz).slice(0, 10) >= week && localStamp(c.at, tz).slice(0, 10) <= last),
    pains: open.map(({ s, last: report }) => ({ joint: jointLabel(s.episode.joint), label: LABEL_WORDS[s.label], score: report.score, names: report.exercises.map((x) => x.name) })),
    byId: muscleMap(ctx),
    recentAdds: added.flatMap((r) => (r.options as Option[]).filter((o) => o.kind === 'add_set' && (r.chosen as { option: string }[]).some((c) => c.option === o.id)).map((o) => o.muscle ?? '')),
  }
}
