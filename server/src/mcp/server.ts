import { randomBytes } from 'node:crypto'
import { isInputRequiredResult, McpServer } from '@modelcontextprotocol/server'
import type { Db } from '../db.js'
import { CHART_HTML, CHART_MIME, CHART_URI, chartToolMeta } from './chart.js'
import { GROUP_IDS, toolGroup, type GroupId } from './groups.js'
import { MEAL_CARD_HTML, MEAL_CARD_URI, mealCardMeta } from './meal-card.js'
import { MCP_SOURCE_NAME, ToolError, type CallNote } from './shared.js'
import { registerBodyTools } from './tools/body.js'
import { registerMealChangeTools } from './tools/meal-changes.js'
import { registerMealTools } from './tools/meals.js'
import { registerNutritionTools } from './tools/nutrition.js'
import { registerHealthTools } from './tools/health.js'
import { registerWorkoutTools } from './tools/workouts.js'

/** What a tools module gets: the database, the wrapped registerTool, and the groups this app may use. */
export interface ToolContext {
  db: Db
  register: McpServer['registerTool']
  allowed: ReadonlySet<GroupId>
}

/** What the server tells an app up front. Only the areas this app may use are named. */
function instructions(allowed: ReadonlySet<GroupId>) {
  const on = (g: GroupId) => allowed.has(g)
  const data = [
    on('body') && 'weight',
    on('health') && 'steps',
    on('health') && 'sleep',
    on('workouts') && 'workouts (Hevy, with sets)',
    on('body') && 'body measurements',
    on('health') && 'heart rate',
  ].filter((x): x is string => !!x)
  const list = data.length > 1 ? `${data.slice(0, -1).join(', ')} and ${data.at(-1)}` : data[0]
  const parts = [
    list ? `Pewceps holds one person's health data: ${list}, collected from several sources.` : "Pewceps holds one person's food and meals.",
    (data.length > 0) && "Each day's value comes from the highest-priority source that has data, never a sum.",
    "Days are calendar days and times are local to the user's time zone (get_overview shows it).",
    on('body') && `Weight and body measurements can be logged; they are saved under the source "${MCP_SOURCE_NAME}".`,
    on('workouts') &&
      'Training plans: before planning or changing training, read get_workout_preferences (fixed choices the person made, and the plan_type to write by; follow them; only the person changes them, and suggest_preference_change proposes a change that does nothing until they accept it in Pewceps, so keep planning by the current answers), get_workout_plan (with pain_notes: plan around pain that is current, plan normally once it has ended), get_plan_progress (how the plan went) and recent workouts. Name exercises with find_exercises. save_workout_plan saves a new version once the person has agreed to it. If the person turned it on in Pewceps, the next workout is sent to their Hevy as one routine, "Pewceps: next workout", and kept up to date; there is no tool for it, so do not change that routine in Hevy.',
    on('nutrition') &&
      'Food: find_food looks a food up, prepare_food and prepare_recipe only show a review, and nothing is saved until the person says yes and confirm_save is called.',
    on('nutrition') &&
      'Meals: prepare_meal shows one meal for review and confirm_save logs it (a similar meal already logged is shown as a possible duplicate); revise_meal_review corrects an unsaved review (portions, removing foods, type, time, note) and gives a new draft_id; apps that can show a card draw the review as one the person confirms there; get_meals and get_day_nutrition read what was eaten (totals include estimates and may be lower bounds).',
    on('nutrition') &&
      'A logged meal is corrected with prepare_meal_change (by date and meal type, then confirm_save) and deleted with prepare_meal_delete then confirm_delete; undo_meal_delete brings it back for an hour.',
  ]
  return parts.filter(Boolean).join(' ')
}

/** One MCP server for one request, with the tools of the groups this app may use. */
export function buildServer(db: Db, note: CallNote, iconUrl: string, allowed: ReadonlySet<GroupId> = new Set(GROUP_IDS)) {
  const server = new McpServer(
    { name: 'pewceps', title: 'Pewceps', version: '0.2.0', icons: [{ src: iconUrl, mimeType: 'image/svg+xml', sizes: ['any'] }] },
    {
      // Stateless, with no stream to send it on, so the tool list never announces changes.
      capabilities: { tools: { listChanged: false }, resources: { listChanged: false } },
      instructions: instructions(allowed),
    },
  )

  // Which resources a registered tool points to; a resource is only offered when one of them is.
  const used = { chart: false, card: false }
  // Every tool runs through here: it must have a group and be allowed for this app, the request log learns which tool ran
  // and how it went, and only ToolError text reaches the app.
  const register = ((name: string, config: unknown, handler: (...args: unknown[]) => Promise<unknown>) => {
    // Throws (at build) when the tool has no group, whether or not this app may use it.
    const group = toolGroup(name)
    // A tool of a switched-off group is neither listed nor callable.
    if (group !== 'shared' && !allowed.has(group)) return undefined
    const meta = (config as { _meta?: unknown })._meta
    if (meta === chartToolMeta) used.chart = true
    if (meta === mealCardMeta) used.card = true
    return server.registerTool(name, config as never, (async (...args: unknown[]) => {
      note.tool = name
      try {
        const result = await handler(...args)
        // input_required: the tool asked the person something and will be called again with the answer.
        note.outcome = isInputRequiredResult(result) ? 'asked' : 'ok'
        return result
      } catch (e) {
        if (e instanceof ToolError) {
          note.outcome = 'refused'
          throw e
        }
        const ref = randomBytes(4).toString('hex')
        Object.assign(note, { outcome: 'failed', ref })
        console.error(`mcp tool ${name} failed, ref ${ref}:`, e)
        throw new Error(`Pewceps could not do that right now (ref ${ref}). Try again; if it keeps failing, the ref is in the server log.`)
      }
    }) as never)
  }) as unknown as typeof server.registerTool

  const ctx: ToolContext = { db, register, allowed }
  registerHealthTools(ctx)
  registerWorkoutTools(ctx)
  registerBodyTools(ctx)
  registerNutritionTools(ctx)
  registerMealTools(ctx)
  registerMealChangeTools(ctx)

  // The chart apps with MCP Apps support draw for get_daily_values and get_heart_rate; others ignore it.
  if (used.chart) server.registerResource(
    'chart',
    CHART_URI,
    { title: 'Pewceps chart', description: 'Draws daily values or a day of heart rate from the tool result.', mimeType: CHART_MIME },
    async (uri) => ({ contents: [{ uri: uri.href, mimeType: CHART_MIME, text: CHART_HTML, _meta: { ui: { prefersBorder: true } } }] }),
  )

  // The card apps with MCP Apps support draw for the meal review tools; others ignore it and the text flow works as before.
  if (used.card) server.registerResource(
    'meal-card',
    MEAL_CARD_URI,
    { title: 'Pewceps meal card', description: 'A meal, a change to a meal or a deletion for the person to check, with the buttons to confirm it.', mimeType: CHART_MIME },
    async (uri) => ({ contents: [{ uri: uri.href, mimeType: CHART_MIME, text: MEAL_CARD_HTML, _meta: { ui: { prefersBorder: true } } }] }),
  )
  return server
}
