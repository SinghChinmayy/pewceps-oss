/**
 * What "Make today easier" asks of one exercise, for today only: about a third fewer sets, weights about 5% lower (rounded
 * down to the exercise's step), the same reps and time, and no aim above the lowest rep. Pure, like the rules it belongs to.
 */
import { lighten } from './pain.js'
import { RECOVERY_RULES } from './recovery-rules.js'
import type { PlanExercise } from './sets.js'
import { sameTarget, type Target } from './targets.js'

const clean = (n: number) => Math.round(n * 100) / 100

export interface Eased {
  /** The sets and target as asked before. */
  was: { sets: number; target: Target }
  sets: number
  target: Target
}

/**
 * The exercise as the day asks it (`e.sets` is what the week asks) made easier; null when nothing would change (one set of
 * a weight too small to lower). Assisted work (Hevy's weight is the help) gets more help, rounded up to a step. In an easier week the
 * sets are already cut, so only the weight goes down.
 */
export function easeExercise(e: PlanExercise, target: Target, step: number, assisted: boolean, easierWeek: boolean): Eased | null {
  const { setsCut, weightCut, weightMax } = RECOVERY_RULES.ease
  const sets = easierWeek ? e.sets : Math.max(1, Math.round(e.sets * (1 - setsCut)))
  const eased: Target = { ...target, reps_goal: target.reps_min }
  if (!eased.reps_goal) delete eased.reps_goal
  if (target.weight_kg) {
    const weight = assisted
      ? clean(target.weight_kg + Math.max(step, Math.ceil((target.weight_kg * weightCut) / step - 1e-9) * step))
      : lighten(e, { weight_kg: target.weight_kg }, step, false, weightCut, false).weight_kg!
    if (Math.abs(weight - target.weight_kg) <= target.weight_kg * weightMax + 1e-9) eased.weight_kg = weight
  }
  return sets === e.sets && sameTarget(eased, target) ? null : { was: { sets: e.sets, target }, sets, target: eased }
}
