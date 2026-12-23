/** The checks for every kind of AI job: what the helper's answer has to pass before the person sees it. */
import type { Handlers } from './ai-jobs.js'
import { CHECKIN_HANDLER } from './checkin.js'
import { GOALS_HANDLER } from './goals.js'
import { PLAN_HANDLER } from './make-plan.js'

export const JOB_HANDLERS: Handlers = { plan: PLAN_HANDLER, checkin: CHECKIN_HANDLER, goals: GOALS_HANDLER }
