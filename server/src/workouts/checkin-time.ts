/**
 * When a weekly check-in is due. A pure function of what the week view says, the local time and the rows already made, so
 * every rule can be tested with plain data. Weeks are Monday to Sunday in the person's time zone.
 */
import { addDays } from '../views.js'
import { weekdayIndex } from './sets.js'

export const CHECKIN_TIME = {
  /** On Sunday from this time (local, 24 hour clock) the week is checked even if some days were not done. */
  sundayFrom: '18:00',
  /** A week with no check-in is caught up on Monday to Wednesday (0 is Monday): the server may have been off. */
  catchUpThrough: 2,
}

export interface WeekFacts {
  /** The Monday. */
  week: string
  /** The plan covers the week, and the newest plan is the one in force that week. */
  covered: boolean
  /** The status of each day of the plan that week. */
  days: ('done' | 'missed' | 'upcoming' | 'not_started')[]
}

export interface DueInput {
  today: string
  /** Local clock, "HH:MM". */
  time: string
  /** The Monday of the week the person turned the check-in on: nothing older is checked. */
  since: string
  thisWeek: WeekFacts
  lastWeek: WeekFacts
  /** The Mondays that have a check-in already. */
  existing: string[]
}

/** The week has begun for the plan: a day was done or missed. */
export const hasStarted = (w: WeekFacts) => w.days.some((d) => d === 'done' || d === 'missed')

/** The week's days are over for the check-in: it is a past week, or Sunday evening. */
export const isOver = (week: string, today: string, time: string) => today > addDays(week, 6) || (today === addDays(week, 6) && time >= CHECKIN_TIME.sundayFrom)

/** "Check in now" is offered near the end of the week, since a week has one check-in: at most one day is still to come. */
export const nearlyDone = (w: WeekFacts) => w.covered && w.days.includes('done') && w.days.filter((d) => d === 'upcoming').length <= 1

/** Every day that could be done is done. */
const allDone = (w: WeekFacts) => w.days.filter((d) => d !== 'not_started').every((d) => d === 'done')

/** The Monday of the week to check now and whether it is a catch-up, or null. At most one week is due at a time. */
export function dueWeek(i: DueInput): { week: string; catchUp: boolean } | null {
  const can = (w: WeekFacts) => w.covered && w.week >= i.since && !i.existing.includes(w.week) && hasStarted(w)
  if (can(i.thisWeek) && (allDone(i.thisWeek) || isOver(i.thisWeek.week, i.today, i.time))) return { week: i.thisWeek.week, catchUp: false }
  // Last week, still without one, early in this week. Not when this week has one already: that one came later.
  const early = weekdayIndex(i.today) <= CHECKIN_TIME.catchUpThrough
  if (early && can(i.lastWeek) && !i.existing.some((w) => w > i.lastWeek.week)) return { week: i.lastWeek.week, catchUp: true }
  return null
}
