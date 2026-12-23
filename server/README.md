# Pewceps server

Keeps its own copy of health data from Open Wearables (weight, steps, sleep, exercise sessions, heart rate) and
Hevy (workouts, body measurements), shows it in a web app, and serves it to AI assistants over MCP. Node + TypeScript, Postgres, and a
React + shadcn/ui app in `web/`, served by the same process. One person per server.

There is **no login** for the web app. Ports are published on `127.0.0.1` only; reach a remote host over Tailscale
(for example `tailscale serve --bg 8787`). Anyone who can open the page can read the data. The one
exception is the MCP port (8788), which can be made public through a Cloudflare Tunnel and has its own
sign-in (see [AI assistants](#ai-assistants-mcp)).

The Android app's "Sync now" (photos, meds, skincare, profile) has no endpoints here yet.

## Run

```sh
./scripts/up.sh          # build and start; web app http://127.0.0.1:8787, MCP http://127.0.0.1:8788/mcp
docker compose logs -f app
docker compose stop      # stop; `up -d` or up.sh starts it again
```

`up.sh` writes `.env` with this machine's time zone on first run (see `.env.example`; `PEWCEPS_PORT`
and `PEWCEPS_MCP_PORT` change the ports). The MCP's public address and tunnel are set in Settings. Then open **Settings**:

1. **Open Wearables:** server URL and API key, Test, pick the user, Save. From the container, a server
   on the same machine is `http://host.docker.internal:<port>`.
2. **Hevy:** API key (needs Hevy Pro), Test, Save.

Keys are stored in the database and never sent back to the browser. A new Open Wearables URL needs the
key typed again.

The data lives in the Docker volume `pewceps_web_pgdata` (database `pewceps_web`). The old server's
`pewceps_pgdata` volume is not used or touched. `docker compose down -v` deletes the data.

## Syncing

- First connect reads all history; then every 15 minutes the last 7 days from Open Wearables are read
  again and replace that window. Hevy workouts follow `/v1/workouts/events` (edits and deletes);
  Hevy body measurements are read in full each time.
- If older data reaches Open Wearables later (for example the phone's first export is still running),
  use **Settings → Sync → Re-read all history**.
- A failed or partial fetch keeps what is stored and shows the error under Sync.
- Heart rate (about 20,000 readings a day) works differently. Every reading is stored, without raw
  JSON. History is read one day at a time, newest first, each day committed on its own, so it resumes
  after a failure or restart; a long history takes tens of minutes and runs beside the other syncs.
  Each sync then asks Open Wearables for its per-day summaries and re-reads only the days whose
  summary changed, however old. Readings are added or corrected, never removed (except when you switch
  to another Open Wearables user). The **Heart rate** page shows one day at a time, per minute.
- Days are cut at midnight in the time zone chosen in Settings.
- Each day's weight, steps and sleep value comes from one source: the highest in that type's list
  that has data. Sources are never added together.

## AI assistants (MCP)

Claude and ChatGPT (including their phone apps) can read the data and log weight and body
measurements through an MCP endpoint at `/mcp`. It runs on its own port, **8788**, which serves only
`/mcp` and its OAuth sign-in pages, never the web app or `/api`. Only that port is made public, through a
Cloudflare Tunnel that the server runs itself (`cloudflared` is in the image). The web app on 8787 stays
tailnet-only.

Everything is managed in the web app under **Settings → AI assistants**:

- **Public access:** the connector address, a switch that starts or stops the tunnel, its live state
  (connections to Cloudflare, last error), and **Check from the internet**, which reaches the server through
  its public address: the address is public, OAuth discovery answers (200), `/mcp` needs a sign-in (401),
  and the web app is not there (404).
- **Connected apps:** sign-in codes and the apps signed in, with Disconnect.
- **Address and tunnel:** the public address and the Cloudflare tunnel token. Both are saved in the
  database (so in backups too); the token is never sent back to the browser. `MCP_PUBLIC_URL` in `.env`
  is only a default when no address is saved.
- **Recent requests:** the last 50 calls to the public port (method, path, status, app, and the tool a call
  ran: refused, or failed with a ref that points to the full error in the log), in memory only.
  The same lines go to the log: `docker compose logs app | grep mcp`. Query strings and headers are
  never recorded.
- **Setup guide:** the steps below, filled in with this server's address.

Signing in: the app opens a Pewceps page asking for a **sign-in code** from Connected apps. It is
6 digits, works once, for 5 minutes, and is gone after 5 wrong tries. So only someone who can reach the
web app on the tailnet can connect an app. There is no password to keep. Apps then stay signed in
(1-hour access tokens, 90-day refresh tokens, stored as hashes) until you press **Disconnect**.

### Create the tunnel (once per domain)

It needs a domain whose DNS is on Cloudflare. No router port is opened and HTTPS is on 443. With Docker
(nothing to install):

```sh
cf() { docker run --rm -v "$HOME/.cloudflared:/home/nonroot/.cloudflared" cloudflare/cloudflared:2026.12.2 "$@"; }
cf tunnel login                                  # open the link, pick the domain, Authorize
cf tunnel create pewceps-mcp
cf tunnel route dns pewceps-mcp mcp.example.com  # refuses to overwrite an existing record
cf tunnel token pewceps-mcp                      # paste this into Settings → AI assistants
```

Then in Settings → AI assistants: public address `https://mcp.example.com` and the token, Save, switch on
Public access, and Check from the internet. Moving the server to another host: restore a backup there
(the settings come with it) and switch Public access on there and off on the old host.

Tailscale Funnel also works for clients that accept any port, but ChatGPT would not connect to a
Funnel on port 8443 (it never sent a request), and on this Mac 443 is taken by `tailscale serve`.

### Connect an app

- **ChatGPT:** Plugins → Add → Add custom MCP server, Server URL `https://mcp.example.com/mcp`,
  Authentication OAuth (it discovers the rest and registers itself), Create, then Continue to Pewceps and
  enter a sign-in code. Checked 2026-12-21.
- **Claude:** Settings → Connectors → Add custom connector with the same URL. It then works in the phone
  app too.

Tools: `get_overview`, `get_daily_values`, `list_workouts`, `get_workout`, `get_workout_preferences`,
`suggest_preference_change`, `get_workout_plan`, `save_workout_plan`, `find_exercises`, `get_plan_progress`, `get_measurements`, `get_heart_rate`, `log_weight`, `log_measurements`, `delete_logged_entry`. Logged entries are saved
under the source **Pewceps MCP**, which appears in the weight and measurements priority lists and is
never touched by syncs. The delete tool removes only Pewceps MCP entries.

**Workout preferences and plan:** the Workouts page has three tabs, History, Planner and Preferences.
Preferences are fixed, typed fields (`src/workouts/preferences.ts`, which also defines the form) that only the
person can change; assistants read the ones relevant to the chosen goal. The plan (`src/workouts/plan.ts`) is written
by assistants with `save_workout_plan`. Each save is a new version with a reason, must name the version it was based
on (a stale one is refused), and is checked against the training days, plan type and plan length in the preferences.
The Planner tab shows the current plan, warns when preferences changed after it was written, and can go back to an
earlier version.

**Plan types and progress:** a plan has a type (`src/workouts/plan-types.ts`): Beginner, Steady, Build-up weeks, Heavy
and light days or Strength blocks. The person can pick one in Preferences (Plan type); left on "Let the app pick", fixed
rules choose from goal, experience, meet date and plan length, and say why. `get_workout_preferences` gives assistants
the type and a short guide on how to write it. Exercises are named from Hevy's own list (`exercises` table, read from
`/v1/exercise_templates` after a workout sync when it is over a day old, on a full re-read, or when a stored workout uses an
id we lack, then at most hourly; it is never deleted from, and a failure is only logged): `save_workout_plan` resolves each
exercise by id or exact title and refuses ones Hevy does not list, and `find_exercises` looks them up. A plan starts on
`starts_on` (default today). `src/workouts/progress.ts` matches each week's Hevy workouts to the plan days (a workout needs
a third of a day's exercises; best match first), marks days done, missed, upcoming or not started, and judges each exercise
beat, met, below or skipped against its target. Read it with `GET /api/workouts/progress?week=YYYY-MM-DD` (the Planner's week
bar) or `get_plan_progress`. A past week uses the plan version in force then.

**Easier weeks.** A plan can list `easier_weeks` (week numbers, 1 is the week of `starts_on`; unique, each within the plan, at most
half of the weeks; stored sorted, an empty list is dropped). The plan stays as written: Pewceps lowers the sets itself, by
`RULES.easierWeekCut` (40%, `max(1, round(sets x 0.6))`, same weight, reps and time, warm-ups unchanged). Everything that shows or
judges that week uses the lower sets: the week view (`WeekProgress.easier`, and `setsAsked` next to each `exercise` and fitted
exercise, which keep the plan's numbers), judging, missed-work fitting and its time estimate, the next workout, the Hevy routine
and its preview, "go lighter" after pain, and `get_plan_progress` (`easier`, `sets_asked`). A workout done in an easier week never
changes a target and never counts as a miss or as training lighter (`foldPlan` leaves out the weeks its own plan marks, by local
Monday-to-Sunday week). A plan with no `easier_weeks` behaves exactly as before. When the "Schedule easier weeks" preference is off
and the plan has them, `planMismatches` says so; the Make-my-plan prompt and the plan type guides tell the AI to use `easier_weeks`
when it is on, to leave it out when off, and never to write the lower set numbers.

**A version that starts on a later week.** `workout_plans.from_week` (a Monday, null = in force at once, added with `alter table`)
lets a change accepted on Sunday evening start next week without judging the week that just ended again. `savePlan` and
`writePlan` take an optional `fromWeek` (a Monday, this week or next; `BadFromWeek` otherwise); MCP `save_workout_plan` and the
Make-my-plan accept do not set it yet, and going back to a version (`restorePlan`) is always in force at once. The rule for which
version is used where:

- A week (what it shows, judges, fits and undoes) uses the version in force that week: the newest made before the week ended whose
  `from_week` is null or not after the week, else the first ever made. The web app sends that version with Undo and Redo.
- The next workout, and the Hevy routine, use the version of the week the workout is in.
- What the person or an assistant sees as "the plan" (`get_workout_plan`, `current_targets`, Make my plan, the plan card) is the newest
  version, also while it waits for its week; `based_on_version` is the newest too.
- A pain choice is bound to the version in force in the week of its due day, and a newer version that starts in a later week
  leaves it alone. When a newer version takes over the choice's week, the choice is cleared, as a new version always did.
- A version counts the workouts after it was saved (`foldPlan`), so a workout done after saving but before `from_week` moves the
  targets of both versions.

**Targets that follow training:** nothing adjusted is stored. `src/workouts/targets.ts` works out each planned exercise's
target every time, by folding the plan version and the Hevy history through fixed rules (no AI), oldest workout first; every
tunable number is in its `RULES` object and is an estimate. A done day is judged against the target in force before that
workout; upcoming days show the target now and the last change, with the reason. A new plan version starts again from what it
writes (assistants are told to start from `current_targets` in `get_workout_plan`). `src/workouts/missed.ts` moves exercises
missed earlier this week into upcoming days with room (`fitted`) or lists them as `dropped`; nothing carries into the next week.
`next` in the progress is the next workout. Only the person's undos are stored (`plan_undos`): `POST /api/workouts/changes/undo`
and `/redo` with `{version, change_id}`; assistants cannot undo.

**Pain and soreness** (advice only, never a diagnosis; no AI). After the newest workout of the last 48 hours the Planner asks
"How did it feel?" (`GET /api/workouts/pain`, answers by `POST /api/workouts/pain/check`). Only what the person said and chose is
stored (`pain_checks`, `pain_episodes` with `pain_reports`, `pain_choices`, `pain_ask_skips`); labels (new, ongoing, returning,
long-term, gone, unknown), advice, adjusted targets and "How is your joint?" are worked out from those rows and the workouts on each
request (`src/workouts/pain.ts` pure rules, all numbers in `PAIN_RULES`; `pain-store.ts` SQL; `pain-check.ts` the API's logic). A
choice covers only the next time the exercise is due, then normal targets return (the fold skips those exposures). Routes:
`POST /pain/episodes/:id/{answer,gone,long-term}`, `POST /pain/choices`, `POST /pain/choices/:id/undo`, `DELETE /pain` (hard-deletes
every row; one timestamp stays so answered workouts are not asked again). Assistants only read short dated `pain_notes` in
`get_workout_preferences` and `get_workout_plan`, inside the existing Workouts group.

**Next workout in Hevy (off by default).** The person can turn on, in Planner, "Send to Hevy": one routine called "Pewceps: next
workout" is created in their Hevy account and kept up to date with the next workout (`src/workouts/routine.ts` builds it,
pure; `routine-push.ts` sends it; table `hevy_routine`, one row). It is the only code that writes to Hevy, and nothing is
written while it is off. Routes: `GET /api/workouts/hevy-routine`, and `POST` `.../enable`, `.../disable`, `.../retry`,
`.../replace`, `.../recreate` (409 when the state does not fit). Assistants have no tool for it. Rules: only the routine it
created is ever changed, by its stored id; a routine the person edited in Hevy is not overwritten until they press Replace it;
one deleted in Hevy is not made again until they press Create it again; a create is never retried by itself, and after an
unclear one (timeout, network error, 5xx) the next run adopts a routine only if it is the only one with the title, has what was
sent, and was created after the attempt started, else the person decides; one run at a time across processes (advisory lock)
and at least 30 s between automatic writes (the next sync catches up). It runs after each Hevy workouts sync and soon after a
plan, undo, pain or preference change. Changing or removing the Hevy key turns it off and forgets the routine. Nothing about
pain or any health reason is sent: an adjusted exercise says "Lighter today" or nothing.

**Make my plan and the AI helper.** In Planner the person can press "Make my plan" (or "Make a new plan"): Pewceps writes a
draft from the preferences and the last 12 weeks of Hevy training, and nothing becomes the plan until they press Use this
plan. The server is in Docker and cannot run the Mac's Claude, so it keeps a queue (`src/workouts/ai-jobs.ts`, table
`ai_jobs`, one job of a kind waiting, running or ready) and a small helper on the Mac asks it for work. The server builds the
prompt (`plan-request.ts`), checks the answer (`plan-check.ts`, numbers in `draft-rules.ts`) and keeps a draft. An answer with
problems goes back once with the problems listed, then the job fails. Routes: `POST /api/ai/claim` (long poll, 20 s) and
`POST /api/ai/jobs/:id/result` for the helper; `GET|POST /api/workouts/draft` and `POST .../draft/:id/accept|discard|cancel`
for the web app. All are under `/api` (tailnet only, never on the MCP port). Accepting saves a plan version in one
transaction, author "Claude", and is refused if the plan changed since the draft was made.

**Suggest my goals** (Preferences, in the Goal card; same queue and helper as Make my plan, job kind `goals`). Code works out
the numbers, Claude picks inside them and writes the two goal texts and why, code checks it, and nothing is saved until the
person ticks what they want and presses Use these. The person must have answered Training for first (400).
- *Numbers* (`goal-rules.ts`, pure, every number in `GOAL_RULES`; our estimates, not medical advice). Windows are N days ending
  today. Weight now: the median of the days with a value in the last 14 days (one value a day, from the source with the highest
  priority, `winners` in `views.ts`), else the newest value of the last 60 days with its date, else none. Trend: kg a week by
  least squares over 28 days, needing 4 days spanning 14. Horizons: 12 weeks ("a few months") and 52 weeks, with their dates.
  Ranges of target weight per direction: lose in build mode 0.1 to 0.4% of the weight now a week and at most 250 kcal a day
  below maintenance, in keep mode 0.25 to 0.75% and at most 500 kcal (kcal x 7 / 7700 kg a week; the limit caps the top of the
  pace and the bottom too when that is above it); at a year the loss is from the 12-week minimum to the smaller of 15% and 52
  weeks at the top pace ("reach it, then hold"); gain 0.1 to 0.35% a week for 12 weeks and at most 10% in a year; hold within
  1%. Never a target below BMI 20 or a gain above BMI 30 when there is a height; without one the loss is capped at 6% (12 weeks)
  and 8% (a year) and a note asks for a height. Under 18 only hold; only the birth year is known, so the year a person turns 18 counts as under 18. A floor that takes the whole lose range makes losing
  unavailable ("At your height, losing more is not a good idea."). Targets are rounded inward to 0.5 kg, to 0.1 kg when the
  range is too narrow, and a range that holds no tenth of a kilo at all is the tenth next to it on the side of the weight now.
  A direction the person fixed (fat loss, or Bodyweight Gain/Hold/Lose under Size and looks) is the only one allowed, unless it
  is not available: then holding, with the reason in the notes. Otherwise every available direction is allowed.
- *Build or keep muscle while losing* (`muscleMode`, also used by Make my plan, which gets a `LOSING WEIGHT` section with one
  training line, and by the weekly check-in, which adds no set while the person is losing weight in keep mode): what the person
  picked wins; on auto build when experience is under a year, or when the best estimated max of at least 3 exercises done in
  both the last 42 days and the 42 days before has a median change of +1% or more (a change over 20% is another machine or way of logging, and is left out) and body fat is not already low (under 13%
  male, 21% female, from a value at most 180 days old; else a BMI under 23; neither known counts as low); otherwise keep. The
  reason names the facts used.
- *Request* (`goal-request.ts`): rules in `system`, then one-line JSON sections (TODAY, PREFERENCES with age and without the two
  goal texts, PREVIOUS GOALS, WEIGHT, RANGES, MUSCLE WHILE LOSING WEIGHT only where losing is possible, BODY MEASUREMENTS, PAIN
  NOTES, the note, SUGGESTION TO CHANGE, the training summary and the 10 most used exercises). No birth year, no source ids, no
  keys. The note cannot start a section or change the ranges.
- *Check* (`goal-check.ts`): schema; the direction allowed; both targets null exactly when there is no weight, else inside the
  ranges of the direction; the year not beyond the 12-week target in the wrong direction; texts of at most 200 characters (why
  500) using only numbers from the data, the two targets, the change from the weight now to each (and between them) and its
  weekly pace (rounded to 0.01, 0.1 or whole), dates and numbers up to 12 (the shared check in `numbers.ts`); no word about
  food, eating, calories, diets or fasting. A lift target may only use numbers that are in the data: whether a number is a lift
  target cannot be told simply, so no "10% above the best set" rule. Problems go back once, as for a plan.
- *Service* (`goals.ts`): `GET|POST /api/workouts/goals` and `POST .../goals/:id/accept|discard|cancel`, under `/api` only.
  One active job (409); a ready one is replaced and given to the AI as the one to change. `ai_jobs.meta` keeps what the check
  needs from the time of the request (cleared with `request` when the job is over). Accept takes `{ fields }`, the subset of
  `blockGoal`, `yearGoal`, the 12-week target (`targetWeightKg` for fat loss, `lookWeightKg` for a look), `weightDirection`
  (only offered when it was on auto) and `muscleWhileLosing` (only when losing and on auto, with the code's reason). The target
  goes with the direction when the direction is offered, and so does the muscle mode (400 otherwise). One transaction through
  `savePreference` (table lock like a suggested change, row lock on the job): all or nothing, twice is 409, and a change since
  to goal, look, bodyweight, muscle, experience, height, birth year or sex is 409 "Your answers changed after this was suggested.
  Ask again." (the view says `stale`). The jobs table's kind constraint is upgraded from either older form, safely and again.

**Weekly check-in.** In Planner, off until the person turns it on (setting `checkin`), because it sends training data to
Claude every week by itself. Code works out what happened and which changes are allowed; the AI only picks from them and
writes a short summary; the person ticks what to use; code applies it. The AI never writes a plan here, and nothing changes
without the person.
- *When* (`checkin-time.ts`, pure): a week is due when the plan covers it (and the newest plan version is the one in force
  that week), a day is done or missed, and either every day that could be done is done or it is Sunday 18:00 or later in the
  person's time zone. Last week is caught up on Monday to Wednesday if it has no check-in and nothing newer exists; never older,
  and never a week before the feature was turned on (except the current one). One check-in a week, so two syncs at once make one
  (`checkinSoon` runs after each Hevy workouts sync like `pushSoon`, never delays or fails it; the primary key is the guard).
  The plan's last week is checked without the AI: it says the plan is finished. "Check in now" starts this week's.
- *What* (`checkin-rules.ts`, every number in `CHECKIN_RULES`): findings are sentences with real numbers (attendance, results,
  stalls, skipped exercises, bodyweight at the top of its range, soreness, open pain, long days, weeks without an easier week).
  Options are the allowed changes: `add_set`, `remove_set`, `swap` (up to 5 choices), `more_reps`, `easier_week`,
  `fewer_days`, at most 12, most important first. No set is added while the person is losing weight and keeping muscle
  (Suggest my goals, below). No options: ready at once with a summary written by code and no AI call.
- *The AI part* (`checkin-request.ts`, `checkin-check.ts`): the same one-line JSON sections as the plan request, with age and no
  birth year, no ids, no history. The answer is a summary and at most 5 picks; it goes back once with problems listed for
  an unknown or repeated option, a wrong choice, an easier week with an added set, two picks on one exercise, a number that
  is not in the data (0 to 5 are free), or picks that break the 20 hard sets or session length together.
- *Rows:* `plan_checkins` has one row per week. While the AI part is open **the job in the queue (`ai_jobs.ref` = the week) is
  the source of truth** for waiting, ready and failed; a decision copies its answer into the row and settles the job. A
  check-in nobody decided expires at the end of the week after its week, and a newer week's expires the older open one.
  Turning it off cancels a waiting or running one.
- *Apply* (`checkin.ts`, one transaction, under a row lock): the newest plan version must still be the one checked (409
  otherwise), the targets in force are baked in, the picks are made, the limits are checked again (400 naming the day or
  muscle), and a new version is written with author "Weekly check-in" and a reason made by code. It starts next Monday, or
  this Monday when the check-in is decided in the next week and none of its days is done yet. An easier week marks the first
  week the version covers. Fewer days changes only the Days a week preference (its own lock) and the page says to make a new
  plan. Applying or keeping twice is a 409, never two versions.
- Routes: `GET /api/workouts/checkin`, `POST .../checkin/enable|disable|now|retry`, `POST .../checkin/:week/apply|keep`.
  All under `/api`, never on the MCP port.

**Recovery score and its question.** In Planner, above the week, a card gives a 0 to 100 score for today from last night's
sleep, last night's heart rate and recent lifting, each against the person's own usual, and always lists the parts with a
sentence and real numbers each (the research prefers separate signals to one score, so the score is never shown alone). An
estimate for training, never medical advice; no AI. When it is low and a workout can be done today, Planner asks whether to make
today's workout easier. Nothing changes without a yes, a yes covers today only, and the plan itself is never changed. A high
score never raises anything.
- *Rules* (`recovery-rules.ts`, pure, every number in `RECOVERY_RULES`): each part is 0 to 100 and 70 is "usual for you".
  Sleep (weight 40): hours asleep last night against the median of the nights of the 28 days before today (at least 7, from the
  same source as last night's value): 15 points per hour more, 20 per hour less; 6 hours or less is at most 50. Heart (30): the
  night's resting rate, the 10th percentile of the readings during that sleep, against its usual from the same heart source:
  6 points per bpm above, 4 per bpm below. Lifting (30): the last 2 workouts of the last 7 days, each lift's best Epley one-rep
  max (working sets with weight and reps, not timed, 12 reps or fewer, not assisted) against the median of its best in the
  workouts of the 56 days before that workout (at least 3); the median percent (each clamped to 15) over at least 3 pairs, 4
  points per percent up, 5 per percent down. Easier weeks, exercises done lighter or the first time back after pain, and workouts
  made easier here say nothing and are left out, as recent and as baseline. The score is the weighted mean of the parts there are,
  rounded, and needs 2 parts, one of them sleep or heart (lifting alone says nothing about today). Under 50 is low, 85 and over
  high. A part under 65 "lowers" the score, over 75 "raises" it. Parts are listed with the one pulling the score down most first,
  parts with no data last, each with the exact reason it is missing.
- *Facts* (`recovery-facts.ts`): sources that are off are ignored and a night comes from the highest-priority source that has it
  (`nights()` in `views.ts`, also used by the sleep chart; naps never count, fragments of one night are summed, and a night belongs
  to the local day it ends on). Heart rate is read by one SQL over the sleep spans only (never the rest of the 25,000 readings a
  night), per night and source; a source counts for a night when its readings cover at least half of the sleep, and the highest
  one that counts is used. It is worked out only for the recovery view and its answer, never in `load()`, and for any `day`, using
  only what lies before or on it.
- *The question* (`recovery.ts`): shown when the score is low, there is no Hevy workout today yet, the next workout (the rule of
  the "Next workout" badge) is in this week and dated today or has no weekday, and there is no answer for today for that plan
  version and day. Table `recovery_answers`: one row per local day with the version, the plan day, the choice (`easier` or
  `keep`) and the score. `POST /api/workouts/recovery/answer` `{day, version, index, choice}` is refused with 409 ("This question
  is no longer current.") unless the question is showing for exactly those values; the same answer twice is one, a different one
  is a 409 until an undo, and a row left from another version or day (the plan changed) is replaced. `POST .../recovery/undo`
  `{day}` is for today only and only while no workout has been done under the answer (409 otherwise); undoing twice is fine.
  `GET /api/workouts/recovery` returns `{day, score, level, parts, question, answer, hasPlan}`. All under `/api`, never on the MCP
  port. Both posts call `pushSoon` like the pain routes.
- *What "easier" does* (`recovery-ease.ts`, applied in `progress.ts` so the week view, the Hevy routine, `get_plan_progress` and the
  check-in see the same): for that plan day, today only, a third fewer sets (rounded, at least 1) and weights 5% lower, rounded
  down to the exercise's step (`lighten`), but a weight stays when that would take off more than 10%; assisted work gets more help instead; reps and time stay, and no aim above the lowest
  rep. In an easier week only the weight goes down. An exercise with a pain change that day keeps the pain numbers. No missed work
  is fitted into the day (another open day takes it, or it is dropped with "Today was made easier."). From the next local day the
  answer changes nothing, unless the workout was done under it: the workout matched to that plan day in that week, on that local
  day, started at or after the answer. Such a workout is judged against the eased numbers and counts for nothing in the targets
  (no step up, no miss, no lighter count, in every plan version's fold), in the check-in's stall counts and in the lifting part.
  `DayProgress.eased` and, per exercise, `eased: {sets, target}` (what it was) show it. The Hevy routine says only "Lighter today":
  no word about recovery, sleep or heart reaches Hevy. Assistants see only that a day was made easier (`eased` in
  `get_plan_progress`), never the score, sleep or heart.

## AI helper

`helper/` is a small Node program (Node 24+, no dependencies, run as `node helper/main.ts`) that carries jobs between the
server and the Claude CLI on this Mac. It claims a job, runs `claude -p --model sonnet --tools "" --strict-mcp-config
--setting-sources "" --no-session-persistence --output-format json` with the server's system text, prompt and JSON schema,
and sends the answer back. The CLI runs in an empty temporary folder with only HOME, USER, LOGNAME, PATH, LANG and TMPDIR,
so it uses the CLI's own sign-in and never an API key. **It uses your Claude subscription and its usage limit**, like running
`claude` yourself. If the server is away it retries quietly (2 s, doubling to 30 s) and logs once when it goes and once when
it is back.

```sh
./scripts/ai-helper.sh install     # writes ~/Library/LaunchAgents/com.pewceps.ai-helper.plist and starts it (again = replace)
./scripts/ai-helper.sh status      # installed? loaded? the end of the log
./scripts/ai-helper.sh uninstall   # stops it and removes the plist
tail -f ~/Library/Logs/pewceps-ai-helper.log
```

Run `install` from the main checkout, not from a worktree (it refuses). It finds `node` and `claude` when you install and
writes their full paths into the plist, so install again if either moves. `PEWCEPS_URL` (default `http://127.0.0.1:8787`; plain
http only to this Mac) and `PEWCEPS_CLAUDE` are read at install time. **What is sent to Claude (made by Anthropic):** the
workout preferences (with age instead of birth year), current pain notes, the current plan or draft, and a summary of the last
12 weeks of training (counts, sets per muscle, recent sets per exercise) plus the exercise list. For the weekly check-in (only
when the person turned it on): the plan, findings about the week with their numbers, the allowed changes, soreness and pain
notes. For Suggest my goals (only when the person asks): the preferences, weight and its trend, the latest waist and body fat
and the waist change over about 90 days, pain notes, a summary of the training and the 10 most used exercises. No name, no keys, no other health data. Prompts and answers are never logged, and the server keeps a prompt only until the job is over. Without the helper
a request waits, and Planner says so.

**Tests and coverage:** `npm test` runs everything; `npm run test:coverage` also fails unless `src/workouts/**` and `helper/**` (not `main.ts`, which only starts it and is run as a child process by the tests) have 100% of
lines, branches and functions (Node's built-in coverage); `npm --prefix web test` runs the web app's tests.

**Suggested preference changes:** an assistant can never change a preference. `suggest_preference_change` (Workouts group)
stores a suggestion (`src/workouts/suggestions.ts`, table `preference_suggestions`) and the person accepts or declines it
under Workouts, Preferences (`POST /api/workouts/preferences/suggestions/:id/accept|decline`; accepting saves through
`savePreference` in the same transaction). The value goes through the field's own checks, and a value already in force or a
field that does not apply is refused. Assistants may only add to `injuries`, `injuryNote` and `avoidExercises`, never remove
or clear. One pending suggestion per key (a newer one replaces it) and at most 10 pending; a declined value cannot be
suggested again for 30 days. A suggestion is stale, and hidden and not acceptable (409), once the person changed that
answer after it was made or it no longer applies: this is worked out from the stored base answer, not stored. Repeating
a decision is fine, the opposite one is a 400. `get_workout_preferences` lists pending and recently declined suggestions.

**Tool groups:** each connected app can be limited to **Health** (steps, sleep, heart rate), **Workouts** (with the plan and preferences), **Body**
(weight and measurements, read and log) and **Nutrition** (food and meals, read and log). All are on by default.
The sign-in page has a tick box per group (works without JavaScript; at least one is required, and it is applied
only once the code was right and the tokens are issued), and Settings → AI assistants has a switch per group for
each app. The server reads the setting with the token on every request, so a switch applies from the app's next
call: tools of an off group are not listed or callable, `get_overview` leaves out its data, `get_daily_values`
offers only the allowed types, and the instructions name only what is on. Nothing stored is touched, and drafts
survive. It is stored as a deny list (`oauth_clients.disabled_groups`), so a group added later starts on. Every
tool must have a group in `src/mcp/groups.ts`, or the server refuses to build.

Protocol: MCP TypeScript SDK v2. One `/mcp` endpoint serves the 2026-07-28 spec (no sessions, `server/discover`,
per-request `_meta`, `Mcp-Method`/`Mcp-Name` headers checked against the body) and still answers 2025-era apps
the old stateless way, from the same tools. POST only; `subscriptions/listen` is refused (nothing changes live).
A browser `Origin` other than the public address or loopback gets 403. The request log shows which protocol
each call used. The sign-in (OAuth) is the SDK's frozen v1 auth router (`@modelcontextprotocol/server-legacy/auth`),
because v2 only checks tokens.

Apps sign in one of two ways. With a **client metadata document** (CIMD, the spec's preferred way): the app's
`client_id` is an https URL, and the server reads the app's name and allowed redirects from it; Claude publishes
one at `https://claude.ai/oauth/mcp-oauth-client-metadata` and ChatGPT at `https://chatgpt.com/oauth/client.json`.
The document must allow the `none` token method (PKCE, no secret), as its only one or in
`token_endpoint_auth_methods_supported`. Or by **registering** first (dynamic client registration, deprecated in
the spec). Documents are read only from public addresses
(never this machine, the home network or the tailnet), without redirects, at most 10 kB, and cached for an hour.
The sign-in page names the document's host, or for a registered app the host it will be sent back to.

Code: `server/src/mcp/` — `app.ts` (HTTP, sign-in, the MCP handler), `server.ts` (server identity, instructions,
the wrapper every tool runs through), `shared.ts` (`ToolError`, `ok`, paging, ranges, shared sentences) and one
file per area in `tools/` (`health.ts`, `workouts.ts`, `body.ts`, and the nutrition files). A new area is a new file in
`tools/` with a `register…Tools(ctx)` call in `server.ts` and its tools listed in `groups.ts`; its output schemas live next to its tools.

**Charts in the chat (MCP Apps):** `get_daily_values` and `get_heart_rate` point to `ui://pewceps/chart.html`
(`server/src/mcp/chart.ts`), which apps with MCP Apps support (Claude, ChatGPT) draw under the answer: a line or
bar chart with the latest value, a hover tooltip, a table view, the host's light or dark theme, and each source in
its web-app color. One page, no framework, nothing fetched. Apps without it show the text answer as before.

How the tools answer:
- Every tool returns structured content matching its output schema, and the same object as JSON text for
  apps without structured output. Fields are snake_case with the unit in the name (`duration_min`,
  `avg_hr_bpm`); days and times are local to the time zone in Settings (`YYYY-MM-DD`, `HH:MM`).
- Long results are cut at a day boundary, newest kept, with `more.to` naming the day to continue from.
- A refusal (bad input, future date, unknown workout) says what to change. Any other failure reaches the app
  only as "could not do that right now (ref ab12cd34)"; the full error is in the log under that ref.
- `log_weight` without a date or time is retry-safe: the same weight again within 10 minutes saves nothing new.
- Questions mid-call (2026-07-28 apps that support it): `log_weight` asks before saving a weight more than 10%
  away from the latest one (often pounds sent as kg), and `delete_logged_entry` asks before deleting. Apps that
  cannot ask get a refusal that says to send `confirm: true` (weight), or delete directly after their own
  prompt (delete is marked destructive). The request log shows these calls as "asked you".
- Tokens are good only for this server's address (RFC 8707); sign-in redirects carry `iss` (RFC 9207).

Anyone with a working token can read the data, and what an assistant reads passes through its
company's servers. Disconnect an app you no longer use.

## Food data

Food lookup (`src/nutrition/lookup.ts`) reads, in this order: the person's own foods and package labels,
then a dataset chosen by food type. Sources:

- **USDA FoodData Central** (Foundation, SR Legacy, Survey/FNDDS): raw ingredients. Public domain. The key is
  free and optional (<https://fdc.nal.usda.gov/api-key-signup>); without one the shared `DEMO_KEY` is used,
  which has low limits. Set it with `PUT /api/connections/usda {"apiKey": "..."}` (`DELETE` removes it). It is sent
  only in an `X-Api-Key` header and `/api/state` says only whether one is set.
- **INDB** (Indian Nutrient Databank 2024.11, 1,014 Indian foods, built on IFCT 2017): dishes. The workbook is
  bundled in `data/` and loaded into `catalog_foods` once at start (a failure is logged and does not stop the
  server). Cite: doi 10.1016/j.cdnut.2024.103790. **The workbook is not included in this repo: written permission from its authors is needed before it, or an image or app
  that contains it, is published.**
- **Open Food Facts**: packaged foods, by barcode or name. Open Database Licence (ODbL): credit Open Food Facts and
  share alike any database made from it. Rows are cached in `catalog_foods`.
- **IFCT** has no direct adapter: its book needs written permission from NIN, so raw Indian ingredients go to USDA.

### Sharing package labels with Open Food Facts (optional, off by default)

When on, a package label confirmed with `confirm_save` is queued and later added to Open Food Facts (OFF). Only a
label with a valid barcode (EAN-8, UPC-A, EAN-13, GTIN-14) is queued, and only from the moment sharing is switched on.

- **Set up** in Settings → Connections → Open Food Facts: one shared Pewceps OFF account, a tick for OFF's terms of use,
  then the switch. Over the API: `PUT /api/connections/off {userId, password, acceptTerms, enabled}` (`DELETE` removes the
  account and cancels what is queued). The password stays on the server: it is stored in `settings`, sent only in the body
  of the write request, and never returned, logged or shown (`/api/state` says only `hasAccount`, the user name and counts).
  Back it up like the other keys.
- **What is published**: the barcode, product name, brand, serving size and the nutrients as printed, with their units and
  basis. Never your meals, notes, names for foods or measures. Facts are public, under OFF's open licence, and cannot be
  withdrawn. **Share only what the package itself says**: never copy from a website, an app or another database, and never
  guess a value. The assistant tells the person before they confirm a label that will be shared.
- **How**: a background worker (every minute, one label at a time) reads the product first and only fills what OFF does not
  have; it never overwrites a name, brand or nutrient. If OFF lists a different value (beyond 2 % rounding) nothing is sent
  and the label is marked `conflict`. Network errors, 429 and 5xx retry (1 minute, doubling, at most 6 hours, 10 tries);
  a refused account marks the label `failed` and pauses the queue until the account is changed. No images are sent.
  `GET /api/off/contributions` lists the last 50 and `POST /api/off/contributions/:id/retry` retries a failed one.
  `get_sharing_status` lets an assistant answer "was it shared?".
- **Try the test site first.** `OFF_WRITE_BASE_URL=https://world.openfoodfacts.net` (the default is
  `https://world.openfoodfacts.org`). The test site needs its own account, separate from the real one; its basic login
  (`off`/`off`) is added automatically.

## Backup and restore

```sh
./scripts/backup.sh                       # backups/pewceps_web-<time>.dump, newest 14 kept
./scripts/restore.sh backups/<file>.dump  # replaces the database, asks first
```

`BACKUP_DIR` and `BACKUP_KEEP` change the folder and count. Dumps contain the API keys and the Cloudflare
tunnel token (MCP sign-in tokens only as hashes). Nightly on a
Linux host (`crontab -e`):

```
30 3 * * * /path/to/pewceps/server/scripts/backup.sh >> /path/to/backup.log 2>&1
```

A backup on the same disk does not survive the disk; copy the folder elsewhere too.

## Develop

Needs Node 24+ and Docker.

```sh
npm ci && npm --prefix web ci
npm run typecheck
npm test                 # starts a throwaway Postgres container (or set TEST_DATABASE_URL)
npm run build
npm run test:coverage       # the same tests, failing below 100% in src/workouts/
npm --prefix web test     # the web app's tests (vitest, no server needed)
DATABASE_URL=postgres://... npm run dev   # API on :8787, MCP on :8788
npm --prefix web run dev                  # web app with reload, proxies /api
```

### Eval of the MCP tools

`server/evals/` runs 32 realistic questions and logging requests (12 about food, with the person's replies) through your own Claude Code CLI (`claude -p`,
Sonnet 5.5, your subscription, no API key) against a throwaway server seeded with 90 days of made-up data, and
grades each answer with code checks (numbers, tools called, database rows) and a Claude judge.

```sh
export EVAL_DATABASE_URL=postgres://postgres:...@127.0.0.1:5432/postgres   # any Postgres; uses its own database
npm run eval -- facts                 # seed and print each case's expected answer (no model calls)
npm run eval -- run --label baseline  # answers (stops with "paused" at your usage limit; run again to go on)
npm run eval -- judge --label baseline
npm run eval -- report --label baseline   # evals/results/<label>/report.md
```

Runs are isolated from your Claude Code setup (no settings, hooks, plugins, skills or Chrome tools; only the
Pewceps tools). Use a new `--label` after changing tools, and compare the reports.

Tests mock both upstream APIs and run the MCP sign-in and tools end to end. `HEVY_BASE_URL` points the server at another Hevy host for that.
