/**
 * The kinds of plan the app offers, and the fixed rules that pick one from the person's preferences. Evidence and
 * numbers: docs/research/2026-12-22-workout-programming.md. Preferences list the same names in the planType field
 * (preferences.ts cannot import this file: it would be a cycle), and a test keeps the two in step.
 */
import { FIELDS, isRelevant, type Answers } from './preferences.js'

export const PLAN_TYPES = {
  beginner: {
    label: 'Beginner',
    description: 'Simple full-body workouts where you add a little weight almost every session.',
    guide:
      'Full-body sessions, about 3 days a week, 8–12 reps (about 5–8 on the main lifts for strength or powerlifting), 6–8 hard sets per muscle a week. Add weight to each lift nearly every session. ' +
      'No scheduled easier weeks. After two misses in a row on a lift, cut its weight 5–10% and build up again. Say in progression that Steady is the next step once progress slows.',
  },
  steady: {
    label: 'Steady',
    description: 'The same plan every week, where you add reps and then weight, with no phases to follow.',
    guide:
      'No phases: the same structure every week. Double progression: add reps within the range, then add weight once the top of the range is reached at 1–3 reps in reserve. ' +
      '10–12 hard sets per muscle a week for an intermediate lifter, 12–14 for an advanced one, never above 20. ' +
      'Easier weeks only when the person has them switched on: list one after every 4–6 hard weeks in easier_weeks (for example [5] or [5, 10]). Pewceps lowers the sets in those weeks by about 40% itself, so write the normal sets in days. When they are off, leave easier_weeks out.',
  },
  build_up: {
    label: 'Build-up weeks',
    description: 'Each week adds a set or two for a few weeks, then an easier week lets you recover before you build again.',
    guide:
      'Blocks of 4–6 weeks. Hard sets per muscle rise by 1–2 each week, then the last week of each block is an easier week and the next block starts a little higher. ' +
      'Make weeks a multiple of the block length and write the week-by-week set changes in progression. Keep within 10–20 hard sets per muscle. ' +
      'List the easier weeks in easier_weeks (for 8 weeks in blocks of 4 that is [4, 8]). Pewceps lowers their sets by about 40% itself at the same weight, so write the normal sets in days, never the lower numbers. ' +
      'When the person has easier weeks switched off, still build the blocks but leave easier_weeks out.',
  },
  heavy_light: {
    label: 'Heavy and light days',
    description: 'Each main lift is trained twice a week, once heavy with fewer reps and once lighter with more reps.',
    guide:
      'Each main lift twice a week: a heavy day (3–6 reps, 2–4 reps in reserve) and a lighter, higher-rep day (8–12 reps). Progress each day type separately, so name the days "Heavy …" and "Light …". ' +
      'With 2 training days use full-body sessions. Give every day a weekday.',
  },
  blocks: {
    label: 'Strength blocks',
    description: 'Training moves from more sets, to heavier weights, to a peak for a test day or meet.',
    guide:
      'Needs at least 8 weeks. Phases: volume first (more sets, moderate weight), then heavy (fewer sets, heavier weight), then a peak or taper just before the test or meet date. ' +
      'State the phases and their weeks in progression. When the person has easier weeks switched on, list one every 4–6 weeks and before the peak in easier_weeks (Pewceps lowers their sets by about 40% itself, so write the normal sets in days); when they are off, leave easier_weeks out. Weight only goes up within limits, with no surprises in the peak.',
  },
} as const

export type PlanTypeId = keyof typeof PLAN_TYPES
export const PLAN_TYPE_IDS = Object.keys(PLAN_TYPES) as PlanTypeId[]

export type PlanTypePick =
  | { type: PlanTypeId; reason: string; chosenBy: 'app' | 'person' }
  | { type: null; reason: string }

/** Blocks need room for three phases. */
export const MIN_BLOCK_WEEKS = 8

const GOAL_WORDS: Record<string, string> = { aesthetics: 'size and looks', fat_loss: 'fat loss', general: 'general fitness' }
const MEET = FIELDS.find((f) => f.key === 'meetDate')!

/**
 * The plan type for these preferences. Pure: `today` is the person's local date (YYYY-MM-DD).
 * The person's own choice always wins; otherwise fixed rules pick from experience, goal and meet date.
 */
export function pickPlanType(answers: Answers, today: string): PlanTypePick {
  const weeks = Number(answers.blockWeeks ?? 8)
  const short = weeks < MIN_BLOCK_WEEKS
  const chosen = answers.planType
  if (typeof chosen === 'string' && chosen !== 'auto') {
    const type = chosen as PlanTypeId
    const note = type === 'blocks' && short ? ` Your plan length is ${weeks} weeks and blocks work best with ${MIN_BLOCK_WEEKS} or more.` : ''
    return { type, reason: `You chose ${PLAN_TYPES[type].label}.${note}`, chosenBy: 'person' }
  }

  const { goal, experience } = answers
  const missing = [!goal && 'your goal', !experience && 'your lifting experience'].filter(Boolean)
  if (missing.length) return { type: null, reason: `Set ${missing.join(' and ')} and the app will pick a plan type.` }

  const app = (type: PlanTypeId, reason: string): PlanTypePick => ({ type, reason, chosenBy: 'app' })
  // A meet date only counts for powerlifting; one saved under another goal is ignored.
  const meet = isRelevant(MEET, answers) ? (answers.meetDate as string | undefined) : undefined
  const ahead = meet !== undefined && meet >= today
  if (experience === 'new') return app('beginner', 'You have lifted for under a year, so a beginner plan that adds weight a little at a time suits you best.')
  if (goal === 'strength') return app('heavy_light', 'You are training for strength. Heavy and light days let you practise each lift often while getting stronger.')
  if (goal !== 'powerlifting') {
    return app('steady', `You are training for ${GOAL_WORDS[goal as string]}. A steady plan where you add reps, then weight, works well for that and has no phases to follow.`)
  }

  if (experience === 'advanced' || ahead) {
    const why = experience === 'advanced' ? 'You are an experienced lifter training for powerlifting.' : `You are training for powerlifting and your meet is on ${meet}.`
    if (short) {
      return app('heavy_light', `${why} Strength blocks need at least ${MIN_BLOCK_WEEKS} weeks and your plan length is ${weeks}, so heavy and light days are used instead.`)
    }
    return app('blocks', `${why} Strength blocks build volume, then heavy work, then a peak.`)
  }
  return app('heavy_light', 'You are training for powerlifting with no meet coming up. Heavy and light days suit you until you set a meet date.')
}

/** What the web app and assistants show about the pick. */
export function describePick(pick: PlanTypePick) {
  if (pick.type === null) return { type: null, label: null, description: null, guide: null, reason: pick.reason, chosenBy: null }
  const t = PLAN_TYPES[pick.type]
  return { type: pick.type, label: t.label, description: t.description, guide: t.guide, reason: pick.reason, chosenBy: pick.chosenBy }
}
