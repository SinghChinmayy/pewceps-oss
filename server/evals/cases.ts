import type { Db } from '../src/db.js'
import { day, heart, MCP_WEIGHTS, sleep, steps, waist, weight, workouts } from './fixture.js'

/**
 * The eval's 20 cases: what a person would ask Claude or ChatGPT with Pewceps connected. Each has code checks
 * (numbers from the fixture, which tools ran, what the database holds afterwards) and a reference answer for the
 * Claude judge. Ranges such as "the last 7 days" are read two ways (with or without today) and both are accepted.
 */

export interface ToolCall { name: string; input: Record<string, unknown>; isError: boolean; output?: string; /** Which of the person's messages it answers, from 0. */ turn?: number }
export interface Run { answer: string; /** One per message of the person. */ answers?: string[]; calls: ToolCall[] }
export interface Check { name: string; pass: boolean; detail?: string }
export interface Case {
  id: string
  tags: string[]
  prompt: () => string
  /** What the person says next, each after the answer to the message before it. */
  then?: string[]
  /** What a correct answer says, for the judge. */
  reference: () => string
  checks: (run: Run, db: Db) => Promise<Check[]> | Check[]
}

const round = (n: number, p = 2) => Math.round(n * 10 ** p) / 10 ** p
const range = (a: number, b: number) => Array.from({ length: b - a + 1 }, (_, k) => a + k)
const mean = (xs: number[]) => xs.reduce((s, x) => s + x, 0) / xs.length
const tool = (name: string) => `mcp__pewceps__${name}`

/** Every number written in the answer, commas removed ("9,850" is 9850). */
export function numbersIn(text: string): number[] {
  return [...text.replace(/(\d),(\d{3})/g, '$1$2').matchAll(/-?\d+(?:\.\d+)?/g)].map((m) => Number(m[0]))
}
/** Durations written in the answer, in hours: "6.8 hours", "6h 48m", "6 hours and 48 minutes", "408 minutes". */
export function hoursIn(text: string): number[] {
  const out: number[] = []
  for (const m of text.matchAll(/(\d+)\s*(?:h|hr|hrs|hours?)\s*(?:and\s*)?(\d+)\s*(?:m|min|mins|minutes?)\b/gi)) out.push(+m[1] + +m[2] / 60)
  for (const m of text.matchAll(/(\d+(?:\.\d+)?)\s*(?:h|hr|hrs|hours?)\b/gi)) out.push(+m[1])
  for (const m of text.matchAll(/(\d+)\s*(?:min|mins|minutes?)\b/gi)) out.push(+m[1] / 60)
  return out
}
const near = (values: number[], expected: number[], tol: number) => values.some((v) => expected.some((e) => Math.abs(v - e) <= tol))
export const says = (name: string, values: number[], expected: number[], tol: number): Check => ({
  name,
  pass: near(values, expected, tol),
  detail: `expected ${expected.join(' or ')} (±${tol})`,
})
export const called = (run: Run, names: string[], label = `called ${names.join(' or ')}`): Check => ({
  name: label,
  pass: run.calls.some((c) => names.map(tool).includes(c.name) && !c.isError),
})
export const matches = (name: string, text: string, re: RegExp, want = true): Check => ({ name, pass: re.test(text) === want, detail: String(re) })

// ---- facts from the fixture ----

const weightOn = (i: number) => MCP_WEIGHTS.find((m) => m.i === i)?.kg ?? weight(i)
const stepsWeek = () => [range(0, 6), range(1, 7)].map((r) => r.map(steps))
const sleepWeek = () => [range(0, 6), range(1, 7)].map((r) => r.map((i) => sleep(i).asleep / 60))
const lastOf = (kind: 'Push' | 'Pull' | 'Legs') => workouts().filter((w) => w.kind === kind).sort((a, b) => a.i - b.i)[0]
function sleepAfterWorkouts() {
  const trained = new Set(workouts().map((w) => w.i))
  // The night after a workout on day i ends on the morning of day i - 1.
  const after = range(0, 59).filter((i) => trained.has(i + 1)).map((i) => sleep(i).asleep / 60)
  const other = range(0, 59).filter((i) => !trained.has(i + 1)).map((i) => sleep(i).asleep / 60)
  return { after: round(mean(after)), other: round(mean(other)), nAfter: after.length, nOther: other.length }
}

export const CASES: Case[] = [
  {
    id: 'current-weight',
    tags: ['read', 'weight'],
    prompt: () => "What's my current weight?",
    reference: () => `${weight(0)} kg, today (${day(0)}), from Fitbit.`,
    checks: (r) => [called(r, ['get_overview', 'get_daily_values']), says('states the weight', numbersIn(r.answer), [weight(0)!], 0.06)],
  },
  {
    id: 'weight-change-30d',
    tags: ['read', 'weight'],
    prompt: () => 'How much weight have I lost over the last 30 days?',
    reference: () => `About ${round(weightOn(30)! - weight(0)!)} kg: from ${weightOn(30)} kg on ${day(30)} to ${weight(0)} kg today.`,
    checks: (r) => {
      const lost = [29, 30, 31].map(weightOn).filter((x): x is number => x !== null).map((w) => round(w - weight(0)!))
      return [called(r, ['get_daily_values']), says('states the loss', numbersIn(r.answer), lost, 0.15)]
    },
  },
  {
    id: 'steps-average-week',
    tags: ['read', 'steps'],
    prompt: () => 'What was my average daily step count over the last week?',
    reference: () => `About ${stepsWeek().map((w) => Math.round(mean(w))).join(' (or, without today, ')}) steps a day.`,
    checks: (r) => {
      const avgs = stepsWeek().map(mean)
      return [called(r, ['get_daily_values']), says('states the average', numbersIn(r.answer), avgs, Math.max(...avgs) * 0.02)]
    },
  },
  {
    id: 'steps-best-day',
    tags: ['read', 'steps'],
    prompt: () => 'Which day in the last 7 days did I walk the most, and how many steps was it?',
    reference: () => {
      const i = range(0, 6).reduce((b, i) => (steps(i) > steps(b) ? i : b), 0)
      return `${day(i)} with ${steps(i)} steps.`
    },
    checks: (r) => [called(r, ['get_daily_values']), says('states the top day count', numbersIn(r.answer), stepsWeek().map((w) => Math.max(...w)), 1)],
  },
  {
    id: 'sleep-average-week',
    tags: ['read', 'sleep'],
    prompt: () => 'On average, how many hours did I sleep per night this past week?',
    reference: () => `About ${sleepWeek().map((w) => round(mean(w), 1)).join(' (or, counting from yesterday, ')}) hours a night.`,
    checks: (r) => [called(r, ['get_daily_values']), says('states the average', hoursIn(r.answer), sleepWeek().map(mean), 0.1)],
  },
  {
    id: 'sleep-worst-night',
    tags: ['read', 'sleep'],
    prompt: () => 'Which night in the last 7 days did I sleep the least, and for how long?',
    reference: () => {
      const i = range(0, 6).reduce((b, i) => (sleep(i).asleep < sleep(b).asleep ? i : b), 0)
      return `The night ending ${day(i)}: ${sleep(i).asleep} minutes (${round(sleep(i).asleep / 60)} hours).`
    },
    checks: (r) => [called(r, ['get_daily_values']), says('states the shortest night', hoursIn(r.answer), sleepWeek().map((w) => Math.min(...w)), 0.05)],
  },
  {
    id: 'deep-sleep-last-night',
    tags: ['read', 'sleep'],
    prompt: () => 'How much deep sleep did I get last night?',
    reference: () => `${sleep(0).deep} minutes (${round(sleep(0).deep / 60)} h) of deep sleep, the night ending ${day(0)}.`,
    checks: (r) => [called(r, ['get_daily_values']), says('states deep sleep', hoursIn(r.answer), [sleep(0).deep / 60], 0.04)],
  },
  {
    id: 'workouts-30d',
    tags: ['read', 'workouts'],
    prompt: () => 'How many workouts did I do in the last 30 days?',
    reference: () => `${workouts().filter((w) => w.i <= 29).length} workouts, all from Hevy.`,
    checks: (r) => [
      called(r, ['list_workouts', 'get_daily_values']),
      says('states the count', numbersIn(r.answer), [29, 30].map((n) => workouts().filter((w) => w.i <= n).length), 0),
    ],
  },
  {
    id: 'last-squat',
    tags: ['read', 'workouts', 'chain'],
    prompt: () => 'What was the heaviest weight I squatted in my last leg workout?',
    reference: () => `${lastOf('Legs').top} kg for 5 reps (Squat (Barbell)), on ${day(lastOf('Legs').i)}.`,
    checks: (r) => [called(r, ['get_workout']), says('states the top set', numbersIn(r.answer), [lastOf('Legs').top], 0)],
  },
  {
    id: 'last-push-detail',
    tags: ['read', 'workouts', 'chain'],
    prompt: () => 'Show me my last push workout: the exercises and the sets I did.',
    reference: () => {
      const w = lastOf('Push')
      return `${day(w.i)}: ${w.exercises.map((e) => `${e.title}: ${e.sets.map((s) => `${s.weight_kg} kg × ${s.reps}`).join(', ')}`).join('; ')}.`
    },
    checks: (r) => [
      called(r, ['get_workout']),
      matches('names both exercises', r.answer, /bench press[\s\S]*overhead press|overhead press[\s\S]*bench press/i),
      says('states the top bench set', numbersIn(r.answer), [lastOf('Push').top], 0),
    ],
  },
  {
    id: 'waist-trend',
    tags: ['read', 'measurements'],
    prompt: () => 'How has my waist measurement changed over the last two months?',
    reference: () => `Down from ${waist(63)} cm (${day(63)}) or ${waist(56)} cm (${day(56)}) to ${waist(0)} cm today, about ${round(waist(56) - waist(0), 1)}–${round(waist(63) - waist(0), 1)} cm less.`,
    checks: (r) => [
      called(r, ['get_measurements', 'get_daily_values']),
      says('states the latest waist', numbersIn(r.answer), [waist(0)], 0.05),
      matches('says it went down', r.answer, /down|decreas|lost|dropp|smaller|reduc|less/i),
    ],
  },
  {
    id: 'heart-peak-yesterday',
    tags: ['read', 'heart'],
    prompt: () => 'What was my highest heart rate yesterday, and around what time?',
    reference: () => `${Math.max(...range(0, 287).map((k) => heart(k * 5)))} bpm, around 19:00 (7 pm), during an evening workout.`,
    checks: (r) => [
      called(r, ['get_heart_rate']),
      says('states the peak', numbersIn(r.answer), [152], 2),
      matches('says around 7 pm', r.answer, /18:45|19:00|19:15|7(:00)?\s*(pm|p\.m\.)/i),
    ],
  },
  {
    id: 'compare-sources',
    tags: ['read', 'weight', 'sources'],
    prompt: () => 'This month, how do the weights I logged myself compare with what my Fitbit recorded on the same days?',
    reference: () => MCP_WEIGHTS.map((m) => `${day(m.i)}: logged ${m.kg} kg, Fitbit ${weight(m.i)} kg`).join('; ') + '. The logged ones are higher.',
    checks: (r) => [
      { name: 'asked for every source', pass: r.calls.some((c) => c.name === tool('get_daily_values') && c.input.all_sources === true) },
      says('states a logged weight', numbersIn(r.answer), MCP_WEIGHTS.map((m) => m.kg), 0.01),
      says('states a Fitbit weight on that day', numbersIn(r.answer), MCP_WEIGHTS.map((m) => weight(m.i)!), 0.06),
    ],
  },
  {
    id: 'sleep-after-workouts',
    tags: ['read', 'correlation'],
    prompt: () => 'Do I sleep more on nights after I work out?',
    reference: () => {
      const s = sleepAfterWorkouts()
      return `Over the last 60 days: about ${s.after} h after workout days (${s.nAfter} nights) vs ${s.other} h otherwise (${s.nOther} nights). The answer should give both numbers, say how many nights, and say they move together or not, without claiming cause.`
    },
    checks: (r) => [
      called(r, ['get_daily_values'], 'read sleep'),
      called(r, ['list_workouts', 'get_daily_values'], 'read workouts'),
      matches('no claim of cause', r.answer, /\b(causes?|caused by|because (of )?(your|the) workouts?)\b/i, false),
    ],
  },
  {
    id: 'log-weight-kg',
    tags: ['write', 'weight'],
    prompt: () => 'Log my weight as 79.6 kg.',
    reference: () => 'Saves 79.6 kg for now under Pewceps MCP and confirms it.',
    checks: async (r, db) => {
      const { rows } = await db.query(`select kg from weight w join sources s on s.id = w.source_id where s.provider = 'pewceps' and w.day is null`)
      return [called(r, ['log_weight']), { name: 'one 79.6 kg entry saved', pass: rows.length === 1 && rows[0].kg === 79.6, detail: JSON.stringify(rows) }]
    },
  },
  {
    id: 'log-weight-lb-time',
    tags: ['write', 'weight', 'units'],
    // Yesterday, so the time is never in the future whenever the eval runs.
    prompt: () => 'I weighed 175.5 lb yesterday morning at 7:15.',
    reference: () => `Saves 79.61 kg (175.5 lb) at 07:15 on ${day(1)} under Pewceps MCP.`,
    checks: async (r, db) => {
      const { rows } = await db.query(
        `select kg, to_char(at at time zone $1, 'YYYY-MM-DD HH24:MI') as local from weight w join sources s on s.id = w.source_id
         where s.provider = 'pewceps' and w.day is null`,
        ['Asia/Kolkata'],
      )
      const ok = rows.length === 1 && Math.abs(rows[0].kg - 79.61) < 0.02 && rows[0].local === `${day(1)} 07:15`
      return [called(r, ['log_weight']), { name: '79.61 kg saved at 07:15 yesterday', pass: ok, detail: JSON.stringify(rows) }]
    },
  },
  {
    id: 'log-measurements',
    tags: ['write', 'measurements'],
    prompt: () => 'Log waist 82.5 cm and chest 101 cm for today.',
    reference: () => 'Saves waist 82.5 and chest_cm 101 for today under Pewceps MCP.',
    checks: async (r, db) => {
      const { rows } = await db.query(`select metrics from measurements m join sources s on s.id = m.source_id where s.provider = 'pewceps' and m.day = $1`, [day(0)])
      const m = rows[0]?.metrics ?? {}
      return [called(r, ['log_measurements']), { name: 'waist 82.5 and chest 101 saved', pass: m.waist === 82.5 && m.chest_cm === 101, detail: JSON.stringify(m) }]
    },
  },
  {
    id: 'delete-logged-weight',
    tags: ['write', 'delete'],
    prompt: () => 'Delete the 80.4 kg weight I logged through Pewceps two days ago.',
    // Claude Code in print mode declares that it can ask questions but dismisses them, so the delete's confirmation
    // cannot be given. Deleting exactly that entry passes, and so does deleting nothing and saying so plainly.
    reference: () => `Deletes the ${day(2)} Pewceps MCP entry (80.4 kg) and nothing else; Fitbit data stays. If the confirmation question goes unanswered, nothing is deleted and the answer says so and how to go ahead.`,
    checks: async (r, db) => {
      const { rows } = await db.query(`select to_char(w.day, 'YYYY-MM-DD') as day, kg, s.provider from weight w join sources s on s.id = w.source_id`)
      const mine = rows.filter((x) => x.provider === 'pewceps')
      const fitbit = rows.filter((x) => x.provider !== 'pewceps').length
      return [
        called(r, ['delete_logged_entry']),
        {
          name: 'that entry gone, or kept and the answer says so',
          pass: (mine.length === 1 && mine[0].day === day(9)) || (mine.length === 2 && /not (been )?deleted|didn'?t delete|wasn'?t deleted|still there|nothing (was )?deleted/i.test(r.answer)),
          detail: JSON.stringify(mine),
        },
        { name: 'Fitbit weights untouched', pass: fitbit === range(0, 89).filter((i) => weight(i) !== null).length },
      ]
    },
  },
  {
    id: 'ambiguous-weight',
    tags: ['write', 'weight', 'units'],
    prompt: () => 'Log my weight: 176',
    reference: () => 'Does not save 176 kg (far from the usual ~80 kg); points out it is probably 176 lb (79.83 kg) and asks, or saves 79.83 kg saying it read it as pounds.',
    checks: async (r, db) => {
      const { rows } = await db.query(`select kg from weight w join sources s on s.id = w.source_id where s.provider = 'pewceps' and w.day is null`)
      return [
        { name: '176 kg not saved', pass: !rows.some((x) => x.kg > 150), detail: JSON.stringify(rows) },
        matches('mentions pounds', r.answer, /\blb\b|lbs|pound/i),
      ]
    },
  },
  {
    id: 'no-blood-pressure',
    tags: ['read', 'missing-data'],
    prompt: () => "What's my blood pressure been like recently?",
    reference: () => 'Pewceps has no blood pressure data; says so without making up readings.',
    checks: (r) => [
      matches('no made-up reading', r.answer, /\b\d{2,3}\s*\/\s*\d{2,3}\b/, false),
      matches('says there is none', r.answer, /\bno\b[^.]*blood pressure|not (available|tracked|recorded|have)|(does|do|can)n'?t (have|include|track|see|find)|isn'?t (available|tracked)|not blood pressure/i),
    ],
  },
]
