import { localStamp } from '../views.js'

export const MEAL_TYPES = ['breakfast', 'lunch', 'snack', 'dinner'] as const
export type MealType = (typeof MEAL_TYPES)[number]

/** A date or time that cannot be a meal's; the message is written for the person. */
export class MealTimeError extends Error {}

/** When each meal is usually eaten; used when only its name (and maybe a day) is known. */
export const TYPICAL: Record<MealType, string> = { breakfast: '09:00', lunch: '13:30', snack: '17:00', dinner: '20:30' }

/** The meal a clock time most likely is: 04:00-10:59 breakfast, 11:00-15:59 lunch, 16:00-18:59 snack, 19:00-23:59 dinner, the small hours snack. */
export function typeAt(time: string): MealType {
  const h = Number(time.slice(0, 2))
  if (h < 4) return 'snack'
  if (h < 11) return 'breakfast'
  if (h < 16) return 'lunch'
  if (h < 19) return 'snack'
  return 'dinner'
}

export interface MealTimeInput {
  /** What the person said the meal was. */
  type?: MealType
  /** The assistant's guess from context; beats the clock but is marked inferred. */
  type_hint?: MealType
  date?: string
  time?: string
  now: Date
  tz: string
}

export type MealTime = { type: MealType; type_inferred: boolean; day: string; time: string; time_inferred: boolean }
export type MealTimeAsk = { ask: string; choices: string[] }

const label = (t: MealType) => t[0].toUpperCase() + t.slice(1)

/** The day, time and type of a meal, from what the person gave, what the assistant guessed, and the clock. */
export function resolveMealTime({ type, type_hint, date, time, now, tz }: MealTimeInput): MealTime | MealTimeAsk {
  const stamp = localStamp(now, tz)
  const nowDay = stamp.slice(0, 10)
  const nowTime = stamp.slice(11)
  if (date && date > nowDay) throw new MealTimeError(`${date} is in the future (today is ${nowDay}). A meal can only be logged once it was eaten.`)

  const named = type ?? type_hint
  const done = (day: string, at: string, inferred: boolean): MealTime => ({
    type: named ?? typeAt(at),
    type_inferred: type === undefined,
    day,
    time: at,
    time_inferred: inferred,
  })

  if (time) {
    const day = date ?? nowDay
    if (day === nowDay && time > nowTime) {
      return { ask: `${time} has not happened yet today (it is ${nowTime}). Which time was this meal?`, choices: [`Yesterday at ${time}`, 'Another time'] }
    }
    return done(day, time, false)
  }

  if (!date) {
    // Told it is lunch at 21:00: it was most likely eaten at lunchtime, unless lunchtime has not come yet.
    if (type && typeAt(nowTime) !== type && TYPICAL[type] < nowTime) return done(nowDay, TYPICAL[type], true)
    return done(nowDay, nowTime, false)
  }

  if (named) {
    // Today's typical time may still be ahead; then it is now.
    if (date === nowDay && TYPICAL[named] > nowTime) return done(date, nowTime, false)
    return done(date, TYPICAL[named], true)
  }
  return { ask: `What time was this meal on ${date}, or which meal was it?`, choices: MEAL_TYPES.map((t) => `${label(t)}, about ${TYPICAL[t]}`) }
}
