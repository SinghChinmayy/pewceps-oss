/** Workout sessions from every source, one Hevy workout with its sets, and the workout preferences and plan. */
import * as z from 'zod'
import { getTimeZone } from '../../settings.js'
import { localStamp, records, today, workoutDetail } from '../../views.js'
import { findExercises, UnknownExercises } from '../../workouts/exercises.js'
import { currentPick, currentPlan, PLAN, planMismatches, savePlan, StalePlan } from '../../workouts/plan.js'
import { pushSoon } from '../../workouts/routine-push.js'
import { describePreferences, readPreferences } from '../../workouts/preferences.js'
import { readPainNotes } from '../../workouts/pain-check.js'
import { Refused, suggest, suggestionNotes } from '../../workouts/suggestions.js'
import { currentTargets, isRealDay, progressView } from '../../workouts/progress.js'
import type { ToolContext } from '../server.js'
import { DAY, more, newestFirst, ok, READ, round, sourceLookup, span, ToolError } from '../shared.js'

/** The progress data is camelCase inside the server; assistants get snake_case like every other tool. */
const snakeKeys = (v: unknown): unknown =>
  Array.isArray(v)
    ? v.map(snakeKeys)
    : v && typeof v === 'object'
      ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k.replace(/[A-Z]/g, (c) => `_${c.toLowerCase()}`), snakeKeys(x)]))
      : v

/** The name the connected app registered with, as the plan history and suggestions show it. */
async function clientName(db: ToolContext['db'], ctx: { http?: { authInfo?: { clientId?: string } } }): Promise<string | null> {
  const clientId = ctx.http?.authInfo?.clientId
  const app = clientId ? await db.query(`select info->>'client_name' as name from oauth_clients where client_id = $1`, [clientId]) : null
  return app?.rows[0]?.name ?? null
}

const doneSet = z.object({ type: z.string(), weight_kg: z.number().nullable(), reps: z.number().nullable(), duration_s: z.number().nullable() })
const workoutRef = z.object({ source_id: z.number(), id: z.string(), title: z.string().nullable(), day: z.string(), start: z.string().describe('Local YYYY-MM-DD HH:MM') })

const target = z
  .object({
    weight_kg: z.number().optional(),
    reps_min: z.number().optional(),
    reps_max: z.number().optional(),
    duration_s: z.number().optional(),
    reps_goal: z.number().optional().describe('The reps to aim for within the range'),
  })
  .describe('A target as numbers; what is not there does not apply')
const dayRef = z.object({ index: z.number(), name: z.string(), weekday: z.string().nullable(), date: z.string().nullable() })
const change = z.object({
  id: z.string(),
  exercise: z.string(),
  from: target,
  to: target,
  reason: z.string().describe('One sentence for the person, with the real numbers'),
  workout: workoutRef.describe('The workout that caused it'),
  undone: z.boolean(),
})

const OUT = {
  workouts: {
    from: z.string(),
    to: z.string(),
    time_zone: z.string(),
    workouts: z.array(
      z.object({
        source_id: z.number(),
        id: z.string(),
        source: z.string(),
        day: z.string(),
        start: z.string().describe('Local YYYY-MM-DD HH:MM'),
        title: z.string().nullable(),
        kind: z.string().nullable(),
        duration_min: z.number().nullable(),
        calories_kcal: z.number().nullable(),
        distance_km: z.number().nullable(),
        avg_hr_bpm: z.number().nullable(),
        has_sets: z.boolean(),
      }),
    ),
    more,
  },
  workout: {
    source: z.string(),
    title: z.string().nullable(),
    day: z.string(),
    start: z.string(),
    duration_min: z.number().nullable(),
    description: z.string().nullable(),
    exercises: z.array(
      z.object({
        title: z.string(),
        superset_id: z.union([z.number(), z.string()]).nullable(),
        notes: z.string().nullable(),
        sets: z.array(
          z.object({
            type: z.string(),
            weight_kg: z.number().nullable(),
            reps: z.number().nullable(),
            distance_m: z.number().nullable(),
            duration_s: z.number().nullable(),
            rpe: z.number().nullable(),
          }),
        ),
      }),
    ),
  },
  preferences: {
    preferences: z.array(
      z.object({
        section: z.string(),
        key: z.string(),
        label: z.string(),
        value: z.union([z.string(), z.number(), z.boolean(), z.array(z.string())]),
        unit: z.string().nullable(),
        is_default: z.boolean().describe('Not chosen by the person'),
      }),
    ),
    missing: z.array(z.object({ key: z.string(), label: z.string(), required: z.boolean() })).describe('Not answered yet'),
    last_changed: z.string().nullable(),
    suggestions: z
      .array(
        z.object({
          key: z.string(),
          label: z.string(),
          proposed: z.string().describe('The suggested answer in words; "Not set" means clear it'),
          reason: z.string(),
          status: z.enum(['pending', 'declined']).describe('pending: waiting for the person. declined: they said no; do not suggest it again'),
          date: z.string().describe('When it was suggested (pending) or declined, YYYY-MM-DD'),
        }),
      )
      .describe('Suggested changes still waiting for the person, and those they declined in the last 30 days'),
    pain_notes: z.array(z.string()).describe('Short, dated notes on pain the person reported lately and where it stands. Plan around current pain; once a pain has ended, plan normally. Empty when there is none'),
    plan_type: z
      .object({
        type: z.string().nullable().describe('null when it cannot be picked yet; the reason says what is missing'),
        label: z.string().nullable(),
        reason: z.string(),
        chosen_by: z.enum(['app', 'person']).nullable(),
        guide: z.string().nullable().describe('How to write a plan of this type'),
      })
      .describe('The type of plan to write: the person\'s choice, or the one the app picked. Use it as plan_type in save_workout_plan'),
  },
  exercises: {
    exercises: z.array(
      z.object({
        id: z.string().describe('The exercise_id for save_workout_plan'),
        title: z.string(),
        primary_muscle: z.string().nullable(),
        secondary_muscles: z.array(z.string()),
        equipment: z.string().nullable(),
        type: z.string().nullable(),
        is_custom: z.boolean(),
        times_done: z.number().describe('Workouts in Hevy that include it'),
        last_done: z.string().nullable(),
      }),
    ),
    total_matches: z.number(),
    note: z.string().nullable(),
  },
  progress: {
    from: z.string().describe('Monday of the week'),
    to: z.string().describe('Sunday of the week'),
    today: z.string(),
    time_zone: z.string(),
    version: z.number().nullable().describe('The plan version in force that week; null when there is no plan'),
    saved_at: z.string().nullable(),
    title: z.string().nullable(),
    plan_type: z.string().nullable(),
    starts_on: z.string().nullable(),
    week: z.number().nullable().describe('Week of the plan; null before it starts'),
    weeks: z.number().nullable(),
    ended: z.boolean().describe('The week is after the plan\'s last week'),
    easier: z.boolean().describe('An easier week of the plan: about 40% fewer sets at the same weights. Pewceps lowers the sets itself; sets_asked has the lower numbers'),
    done: z.number().describe('Plan days done'),
    planned: z.number().describe('Plan days that could have been done (not "not_started")'),
    days: z.array(
      z.object({
        index: z.number(),
        name: z.string(),
        weekday: z.string().nullable(),
        date: z.string().nullable(),
        status: z.enum(['done', 'missed', 'upcoming', 'not_started']),
        workout: workoutRef.nullable().describe('The Hevy workout matched to this day'),
        eased: z.boolean().describe('The person made this day easier for today: fewer sets and slightly lighter weights, today only. sets_asked and target already show it'),
        exercises: z.array(
          z.object({
            exercise: z.record(z.string(), z.unknown()).describe('The planned exercise, as written'),
            sets_asked: z.number().describe('The working sets the week asks: the same as in the plan, or fewer in an easier week. Done days are judged against this'),
            target: target.describe('The target in force: before the workout for a done day, the current one for the others'),
            result: z.enum(['beat', 'met', 'below', 'skipped']).nullable().describe('null unless the day is done; judged against target, not the plan as written'),
            sets: z.array(doneSet).describe('The working sets done (no warm-up or drop sets)'),
            change: change.nullable().describe('Upcoming days: the last change of target still in effect, when the target differs from the plan'),
            undone: change.nullable().describe('Upcoming days: the newest change, if the person undid it'),
            note: z.string().nullable(),
            eased: z.object({ sets: z.number(), target }).nullable().describe('When the day was made easier: what this exercise was before (sets and target). null when nothing about it changed'),
          }),
        ),
        added: z.array(z.object({ name: z.string(), sets: z.array(doneSet) })).describe('Exercises done that were not in the plan'),
        fitted: z
          .array(z.object({ id: z.string(), exercise: z.record(z.string(), z.unknown()), sets_asked: z.number(), target, from_day: dayRef, reason: z.string() }))
          .describe('Upcoming days: exercises missed earlier this week that were moved here'),
      }),
    ),
    extras: z.array(workoutRef).describe('Workouts that week that match no plan day'),
    dropped: z
      .array(z.object({ id: z.string(), exercise: z.record(z.string(), z.unknown()), from_day: dayRef, reason: z.string(), removed: z.boolean() }))
      .describe('This week only: missed exercises that did not fit in the days left (or that the person removed), with why. They do not carry over'),
    next: z
      .object({ week: z.string().describe('Monday of its week'), index: z.number(), name: z.string(), date: z.string().nullable() })
      .nullable()
      .describe('The next workout: the first upcoming day, in this week or the next; null when the plan has ended or nothing is left'),
  },
  plan: {
    version: z.number().nullable().describe('null when there is no plan yet'),
    // The stored plan was checked when it was saved, so the output schema does not repeat the rules.
    plan: z.record(z.string(), z.unknown()).nullable().describe('Same shape as in save_workout_plan'),
    saved: z.string().nullable(),
    preferences_changed_since: z.boolean().describe('The person changed preferences after this plan was written'),
    mismatches: z.array(z.string()).describe('Where the plan departs from the preferences'),
    history: z.array(z.object({ version: z.number(), saved: z.string(), reason: z.string(), author: z.string().nullable() })).describe('Newest first, with why each version was made'),
    pain_notes: z.array(z.string()).describe('Short, dated notes on pain the person reported lately and where it stands. Plan around current pain; once a pain has ended, plan normally. Empty when there is none'),
    current_targets: z
      .array(z.object({ day_index: z.number(), day: z.string(), exercise_index: z.number(), exercise: z.string(), written: target, current: target }))
      .describe('Only where the target in force differs from what the plan writes: weight, reps or time that moved with the person\'s training'),
  },
  saved: { version: z.number(), mismatches: z.array(z.string()).describe('Where the plan departs from the preferences; tell the person') },
}

export function registerWorkoutTools({ db, register, allowed }: ToolContext) {
  register(
    'list_workouts',
    {
      title: 'Workouts',
      description:
        'Workout sessions, newest first, from every source. The same session can appear twice (for example from Hevy and from a watch). ' +
        'Sessions with has_sets have exercises and sets: pass source_id and id to get_workout. Defaults to the last 30 days.',
      inputSchema: z.object({
        from: DAY.optional(),
        to: DAY.optional(),
        limit: z.number().int().min(1).max(200).optional().describe('Default 50'),
      }),
      outputSchema: z.object(OUT.workouts),
      annotations: READ,
    },
    async ({ from, to, limit }) => {
      const tz = await getTimeZone(db)
      const range = span(tz, 30, from, to)
      const source = await sourceLookup(db)
      const rows = (await records(db, 'workouts', tz))
        .filter((r) => r.day >= range.from && r.day <= range.to)
        .map((r) => {
          const s = source(r.sourceId)
          return {
            source_id: r.sourceId,
            id: String(r.id),
            source: s.name,
            day: r.day,
            start: localStamp(r.at as Date, tz),
            title: (r.title as string | null) ?? null,
            kind: (r.kind as string | null) ?? null,
            duration_min: round(r.durationS == null ? null : (r.durationS as number) / 60, 0),
            calories_kcal: round(r.calories as number | null, 0),
            distance_km: round(r.distanceM == null ? null : (r.distanceM as number) / 1000),
            // A workout's heart rate comes from a wearable: it is heart-rate data, so it is left out when Health is off.
            avg_hr_bpm: allowed.has('health') ? ((r.avgHr as number | null) ?? null) : null,
            has_sets: s.provider === 'hevy',
          }
        })
      const cut = newestFirst(rows, limit ?? 50)
      return ok({ ...range, time_zone: tz, workouts: cut.rows, ...(cut.more ? { more: cut.more } : {}) })
    },
  )


  register(
    'get_workout',
    {
      title: 'Workout detail',
      description: 'One workout with its exercises and sets (weight in kg, reps, RPE). source_id and id come from list_workouts.',
      inputSchema: z.object({ source_id: z.number().int(), id: z.string() }),
      outputSchema: z.object(OUT.workout),
      annotations: READ,
    },
    async ({ source_id, id }) => {
      const detail = await workoutDetail(db, source_id, id)
      if (!detail) throw new ToolError('No workout with that source_id and id; take both from list_workouts.')
      const tz = await getTimeZone(db)
      return ok({
        source: (await sourceLookup(db))(source_id).name,
        title: detail.title ?? null,
        day: localStamp(detail.at, tz).slice(0, 10),
        start: localStamp(detail.at, tz),
        duration_min: round(detail.durationS == null ? null : detail.durationS / 60, 0),
        description: detail.description,
        exercises: detail.exercises.map((e) => ({
          title: e.title,
          superset_id: e.supersetId,
          notes: e.notes,
          sets: e.sets.map((s) => ({ type: String(s.type), weight_kg: s.weightKg, reps: s.reps, distance_m: s.distanceM, duration_s: s.durationS, rpe: s.rpe })),
        })),
      })
    },
  )

  register(
    'get_workout_preferences',
    {
      title: 'Workout preferences',
      description:
        'The fixed choices the person made for their training: goal, schedule, limits and plan options. Read this before planning or advising on training. ' +
        'They can only be changed by the person, in Pewceps under Workouts, Preferences: if a required one is missing, ask them to fill it in there. ' +
        'To propose a change, use suggest_preference_change; suggestions lists the ones still waiting for the person and the ones they declined lately (do not repeat those). ' +
        'plan_type is the kind of plan to write, with a guide on how to write it. pain_notes says where any pain the person reported stands: plan around it while it is current.',
      inputSchema: z.object({}),
      outputSchema: z.object(OUT.preferences),
      annotations: READ,
    },
    async () => {
      const { answers, updatedAt } = await readPreferences(db)
      const pick = await currentPick(db)
      return ok({
        ...describePreferences(answers),
        last_changed: updatedAt && localStamp(updatedAt, await getTimeZone(db)),
        suggestions: await suggestionNotes(db, answers, await getTimeZone(db)),
        pain_notes: await readPainNotes(db),
        plan_type: { type: pick.type, label: pick.label, reason: pick.reason, chosen_by: pick.chosenBy, guide: pick.guide },
      })
    },
  )

  register(
    'suggest_preference_change',
    {
      title: 'Suggest a preference change',
      description:
        'Suggests a change to one workout preference. NOTHING CHANGES until the person accepts it in Pewceps, under Workouts, Preferences; they can also decline it. ' +
        'Until then the old answer stands: do not plan, advise or write a plan as if the change were accepted, and tell the person where to accept it. ' +
        'Suggest only with a real reason from the person\'s own words or from their training (say which), one field at a time, and never repeat one the person declined (see suggestions in get_workout_preferences). ' +
        'key and value are as in get_workout_preferences: options as their values, lists as arrays, numbers as numbers; value null suggests clearing the answer. ' +
        'You can only add to injuries, injuryNote and avoidExercises, never remove or clear them: only the person does that. A newer suggestion for the same key replaces the older one, and at most 10 can wait at once.',
      inputSchema: z.object({
        key: z.string().max(50).describe('The preference key from get_workout_preferences, e.g. daysPerWeek'),
        value: z.union([z.string().max(1000), z.number(), z.boolean(), z.array(z.string().max(100)).max(30), z.null()]).describe('The suggested answer; null clears it'),
        reason: z.string().trim().min(1).max(300).describe('Why, in one sentence for the person, with what they said or the numbers from their training'),
      }),
      outputSchema: z.object({
        status: z.literal('pending'),
        replaced_earlier: z.boolean().describe('An older suggestion for this key was replaced'),
        note: z.string(),
      }),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async ({ key, value, reason }, ctx) => {
      try {
        const { replaced } = await suggest(db, { key, value, reason }, await clientName(db, ctx))
        return ok({
          status: 'pending' as const,
          replaced_earlier: replaced,
          note: 'Saved as a suggestion. Nothing has changed: the person must accept it in Pewceps under Workouts, Preferences. Keep using the current answer until then.',
        })
      } catch (e) {
        if (e instanceof Refused) throw new ToolError(e.message)
        throw e
      }
    },
  )

  register(
    'get_workout_plan',
    {
      title: 'Workout plan',
      description:
        'The current workout plan, whether preferences changed since it was written, and why each earlier version was made. ' +
        'current_targets lists where the targets in force have moved from what the plan writes, because of how the person trained: start a new plan from those. pain_notes lists any current pain.',
      inputSchema: z.object({}),
      outputSchema: z.object(OUT.plan),
      annotations: READ,
    },
    async () => {
      const { versions, mismatches, preferencesChanged } = await currentPlan(db)
      const tz = await getTimeZone(db)
      const current = versions[0]
      return ok({
        current_targets: snakeKeys(await currentTargets(db)),
        pain_notes: await readPainNotes(db),
        version: current?.version ?? null,
        plan: current?.plan ?? null,
        saved: current ? localStamp(current.createdAt, tz) : null,
        preferences_changed_since: preferencesChanged,
        mismatches,
        history: versions.map((v) => ({ version: v.version, saved: localStamp(v.createdAt, tz), reason: v.reason, author: v.author })),
      })
    },
  )

  register(
    'save_workout_plan',
    {
      title: 'Save workout plan',
      description:
        'Saves the whole workout plan as a new version, which becomes the current one; earlier versions are kept. Show the plan or the change to the person and call this only after they agree. ' +
        'To change a plan, take it from get_workout_plan, edit it and send all of it. Set plan_type from get_workout_preferences, write it by that type\'s guide, ' +
        'and name every exercise by its Hevy title or exercise_id from find_exercises: the server refuses exercises it does not know. starts_on is the first day of week 1 (default today). ' +
        'Start the weights, reps and times from current_targets in get_workout_plan, not from the old plan as written: a new version resets every target to what it writes, so the person would lose what they have earned. Only the person can undo a change of target, in the app. ' +
        'Respect pain_notes from get_workout_plan: plan around pain that is current, and do not avoid an exercise once its pain has ended.',
      inputSchema: z.object({
        based_on_version: z.number().int().nullable().describe('The version from get_workout_plan this was made from; null when there is no plan yet'),
        reason: z.string().trim().min(1).max(300).describe('Why this version was made, in one sentence, e.g. "Bench stalled for 4 sessions, so one more set"'),
        plan: PLAN,
      }),
      outputSchema: z.object(OUT.saved),
      annotations: { readOnlyHint: false, destructiveHint: false, idempotentHint: false, openWorldHint: false },
    },
    async ({ based_on_version, reason, plan }, ctx) => {
      try {
        const saved = await savePlan(db, based_on_version, plan, reason, await clientName(db, ctx))
        // A new plan can change the next workout; only if the person turned the Hevy routine on does this send anything.
        pushSoon(db)
        return ok({ version: saved.version, mismatches: planMismatches(plan, (await readPreferences(db)).answers, today(await getTimeZone(db))) })
      } catch (e) {
        if (e instanceof UnknownExercises) throw new ToolError(e.message)
        if (!(e instanceof StalePlan)) throw e
        throw new ToolError(
          e.current === null
            ? 'There is no plan yet: pass based_on_version null.'
            : `The current plan is version ${e.current}, not ${based_on_version ?? 'none'}. Read it with get_workout_plan, redo the change on it and save again.`,
        )
      }
    },
  )

  register(
    'find_exercises',
    {
      title: 'Find exercises',
      description:
        'Looks up exercises in the person\'s Hevy exercise list, to get the exact title and id a plan needs. query matches words in any order, ignoring case ("bench barbell"). ' +
        'muscle is a Hevy muscle group such as chest, lats, upper_back, shoulders, biceps, triceps, quadriceps, hamstrings, glutes, calves, abdominals; equipment is barbell, dumbbell, kettlebell, machine (cables too), plate, resistance_band, suspension, other or none. ' +
        'Exercises the person already does come first, with how often and when they last did them. Use these in save_workout_plan.',
      inputSchema: z.object({
        query: z.string().max(100).optional(),
        muscle: z.string().max(50).optional().describe('Primary or secondary muscle group'),
        equipment: z.string().max(50).optional(),
        limit: z.number().int().min(1).max(100).optional().describe('Default 20'),
      }),
      outputSchema: z.object(OUT.exercises),
      annotations: READ,
    },
    async ({ query, muscle, equipment, limit }) => {
      const found = await findExercises(db, await getTimeZone(db), { query, muscle, equipment, limit: limit ?? 20 })
      return ok({
        exercises: found.exercises.map((e) => ({
          id: e.id,
          title: e.title,
          primary_muscle: e.primaryMuscle,
          secondary_muscles: e.secondaryMuscles,
          equipment: e.equipment,
          type: e.type,
          is_custom: e.isCustom,
          times_done: e.timesDone,
          last_done: e.lastDone,
        })),
        total_matches: found.total,
        note: found.listSize ? null : 'The exercise list is empty: Hevy is not connected or has not synced yet. A plan is then saved with the names as written.',
      })
    },
  )

  register(
    'get_plan_progress',
    {
      title: 'Plan progress',
      description:
        'How a week went against the workout plan: each plan day is done, missed, upcoming or not_started, matched to a Hevy workout, and each exercise of a done day is beat, met, below or skipped against its target, with the working sets done. ' +
        'Each exercise has its target in force (a done day is judged against the target of that day, not the plan as written); upcoming days show the last change of target, with the reason. ' +
        'In an easier week of the plan (easier is true) each exercise asks sets_asked sets, fewer than the plan writes, at the same weight; workouts in that week change no target. ' +
        'A day the person made easier for today (eased is true) asks fewer sets and slightly lighter weights; it never changes the plan. ' +
        'This week, exercises missed earlier are moved into days with room (fitted) or listed as dropped with why, and next is the next workout. ' +
        'Also exercises added and workouts that match no day. Defaults to this week; pass week as any date in the week (Monday to Sunday). Uses the plan version in force that week. Assistants cannot undo a change; the person can in the app.',
      inputSchema: z.object({ week: DAY.optional() }),
      outputSchema: z.object(OUT.progress),
      annotations: READ,
    },
    async ({ week }) => {
      if (week && !isRealDay(week)) throw new ToolError(`${week} is not a real date; use YYYY-MM-DD.`)
      // What hurt, and the changes made for it, are the person's: assistants get the short pain notes instead.
      const view = await progressView(db, week)
      return ok(snakeKeys({ ...view, days: view.days.map((d) => ({ ...d, exercises: d.exercises.map(({ pain: _, ...e }) => e) })) }) as Record<string, unknown>)
    },
  )
}
