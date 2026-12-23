import pg from 'pg'

// DATE columns are calendar days; keep them as 'YYYY-MM-DD' strings instead of JS Dates.
pg.types.setTypeParser(1082, (v) => v)

export type Db = pg.Pool
export type Queryable = pg.Pool | pg.PoolClient

const SCHEMA = `
create table if not exists settings (key text primary key, value jsonb not null);

create table if not exists sources (
  id serial primary key,
  provider text not null,
  app text not null,
  color int not null,
  global_enabled boolean not null default true,
  unique (provider, app)
);

-- One row per data type a source has ever had data for. position is null until the user orders that type.
create table if not exists source_prefs (
  type text not null,
  source_id int not null references sources(id),
  position int,
  enabled boolean not null default true,
  primary key (type, source_id)
);

create table if not exists sync_state (
  provider text not null,
  type text not null,
  last_attempt timestamptz,
  last_success timestamptz,
  last_error text,
  cursor text,
  full_done boolean not null default false,
  primary key (provider, type)
);

create table if not exists weight (
  source_id int not null references sources(id),
  device text not null default '',
  at timestamptz not null,
  day date,
  zone_offset text,
  kg double precision not null,
  raw jsonb not null,
  primary key (source_id, device, at)
);

create table if not exists steps (
  source_id int not null references sources(id),
  device text not null default '',
  at timestamptz not null,
  day date,
  zone_offset text,
  value double precision not null,
  daily_total boolean not null default false,
  raw jsonb not null,
  primary key (source_id, device, at, daily_total)
);

create table if not exists sleep (
  source_id int not null references sources(id),
  ext_id text not null,
  start_at timestamptz not null,
  end_at timestamptz not null,
  zone_offset text,
  asleep_s int not null,
  in_bed_s int,
  deep_min int,
  light_min int,
  rem_min int,
  awake_min int,
  is_nap boolean not null default false,
  raw jsonb not null,
  primary key (source_id, ext_id)
);

create table if not exists workouts (
  source_id int not null references sources(id),
  ext_id text not null,
  start_at timestamptz not null,
  end_at timestamptz,
  zone_offset text,
  kind text,
  title text,
  duration_s int,
  calories double precision,
  distance_m double precision,
  avg_hr int,
  raw jsonb not null,
  primary key (source_id, ext_id)
);

create table if not exists measurements (
  source_id int not null references sources(id),
  day date not null,
  metrics jsonb not null,
  raw jsonb not null,
  primary key (source_id, day)
);

-- About 20,000 readings a day, so no raw JSON. Rows are only added or corrected, never removed.
create table if not exists heart_rate (
  source_id int not null references sources(id),
  at timestamptz not null,
  device text not null default '',
  bpm real not null,
  primary key (source_id, at)
);

-- What is stored per upstream day and source, so counts and date spans never scan the readings.
create table if not exists heart_rate_days (
  day date not null,
  source_id int not null references sources(id),
  n int not null,
  first_at timestamptz not null,
  last_at timestamptz not null,
  primary key (day, source_id)
);

-- Upstream's own summary of each day as last read. A day is read again only when this changes.
create table if not exists heart_rate_fetched (day date primary key, fingerprint text not null);

-- Apps that registered for the MCP endpoint (OAuth dynamic client registration).
create table if not exists oauth_clients (
  client_id text primary key,
  info jsonb not null,
  created_at timestamptz not null default now(),
  last_used_at timestamptz
);
-- Groups of tools the person switched off for this app (a deny list, so groups added later start on).
alter table oauth_clients add column if not exists disabled_groups text[] not null default '{}';

-- Only a hash of each token is kept, so a database dump cannot be replayed.
create table if not exists oauth_tokens (
  hash text primary key,
  kind text not null check (kind in ('access', 'refresh')),
  client_id text not null references oauth_clients(client_id) on delete cascade,
  resource text,
  expires_at timestamptz not null
);

-- Nutrition. A food is a personal profile, a package label or a recipe; its numbers live in immutable versions.
create table if not exists foods (
  id serial primary key,
  kind text not null check (kind in ('personal', 'package_label', 'recipe')),
  name text not null,
  brand text,
  barcode text,
  -- Other names the person or an assistant uses for it, e.g. 'chapati' for 'Roti'.
  aliases text[] not null default '{}',
  archived_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists food_versions (
  id serial primary key,
  food_id int not null references foods(id),
  facts jsonb not null,
  source jsonb not null,
  -- For a recipe: {servings, cooked_grams, ingredients} as they were when this version was saved.
  recipe jsonb,
  created_at timestamptz not null default now()
);
create index if not exists food_versions_food on food_versions (food_id, id desc);

-- Cache of external rows, and the home of imported ones (INDB). Facts are per 100 g or 100 ml.
create table if not exists catalog_foods (
  dataset text not null check (dataset in ('usda', 'indb', 'ifct', 'off')),
  record_id text not null,
  name text not null,
  aliases text[] not null default '{}',
  facts jsonb not null,
  source jsonb not null,
  -- Amounts such as {quantity: 1, unit: 'tea cup', grams: 210}.
  servings jsonb not null default '[]',
  fetched_at timestamptz not null default now(),
  primary key (dataset, record_id)
);

-- What the person picked when a name was ambiguous, keyed by the canonical name.
create table if not exists food_choices (
  query text not null,
  food_type text not null,
  restaurant boolean not null,
  ref jsonb not null,
  updated_at timestamptz not null default now(),
  primary key (query, food_type, restaurant)
);

-- Measures the person confirmed for one food, e.g. 1 katori of this dal = 160 g. The food is its canonical name.
create table if not exists food_measures (
  food text not null,
  unit text not null,
  grams double precision not null,
  ml double precision,
  primary key (food, unit)
);

-- What a prepare_* tool showed, kept until confirm_save saves exactly that (once) or it expires.
create table if not exists nutrition_drafts (
  id text primary key,
  kind text not null,
  payload jsonb not null,
  -- The OAuth client id of the assistant that prepared it; only that assistant can confirm it.
  client_id text,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null,
  result jsonb,
  done_at timestamptz
);

create table if not exists meals (
  id serial primary key,
  type text not null check (type in ('breakfast', 'lunch', 'dinner', 'snack')),
  type_inferred boolean not null default false,
  at timestamptz not null,
  -- The local calendar day when it was logged; it does not move if the time zone changes.
  day date not null,
  time_zone text not null,
  note text,
  -- The OAuth client id of the assistant that logged it. No foreign key: the client may be deleted later.
  logged_by text,
  revision int not null default 1,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);
create index if not exists meals_day on meals (day) where deleted_at is null;

-- A snapshot of what was eaten. No foreign key to foods, so changing or removing a food never changes a meal.
create table if not exists meal_items (
  id serial primary key,
  meal_id int not null references meals(id) on delete cascade,
  position int not null,
  name text not null,
  portion jsonb not null,
  portion_estimated boolean not null,
  facts jsonb not null,
  source jsonb not null,
  per100 jsonb,
  nutrients jsonb not null,
  unique (meal_id, position)
);

-- Package labels waiting to be shared with Open Food Facts (see nutrition/off-share.ts). The payload holds public package facts only.
create table if not exists off_contributions (
  id serial primary key,
  food_id int not null references foods(id),
  food_version_id int not null unique references food_versions(id),
  barcode text not null,
  payload jsonb not null,
  status text not null default 'queued' check (status in ('queued', 'sending', 'sent', 'unchanged', 'conflict', 'failed', 'cancelled')),
  attempts int not null default 0,
  next_attempt_at timestamptz not null default now(),
  last_error text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists off_contributions_due on off_contributions (status, next_attempt_at);

-- One row per workout preference the person has set; null means cleared. The fields are in workouts/preferences.ts.
create table if not exists workout_preferences (
  key text primary key,
  value jsonb not null,
  updated_at timestamptz not null default now()
);

-- Changes to a workout preference that an assistant suggested. Only the person can accept one (workouts/suggestions.ts).
-- base is the stored answer when it was suggested (JSON null = none): a suggestion whose preference has since changed is stale.
create table if not exists preference_suggestions (
  id int generated always as identity primary key,
  key text not null,
  -- JSON null means "clear the answer".
  value jsonb not null,
  reason text not null,
  -- The assistant's name, as in workout_plans.author.
  author text,
  base jsonb not null,
  status text not null default 'pending' check (status in ('pending', 'accepted', 'declined', 'replaced')),
  created_at timestamptz not null default now(),
  decided_at timestamptz
);
-- One open suggestion per preference: a newer one replaces the older.
create unique index if not exists preference_suggestions_one_pending on preference_suggestions (key) where status = 'pending';

-- Every saved workout plan. The newest version is the current one; rows are never changed.
create table if not exists workout_plans (
  version int primary key,
  plan jsonb not null,
  reason text not null,
  -- The assistant's name when it was saved; null when the person went back to an old version.
  author text,
  created_at timestamptz not null default now(),
  -- When the content was first written; a version made by going back keeps the original time.
  written_at timestamptz not null default now()
);
-- The Monday a version takes over from the one before; null = in force at once. A change accepted on Sunday evening
-- starts next week, so the week that just ended is not judged again. Live databases have the table already.
alter table workout_plans add column if not exists from_week date;

-- Changes of target (and fitted exercises) the person undid. Only undos are stored: the targets themselves are worked
-- out from the plan and the workouts each time (workouts/targets.ts). Redo deletes the row.
create table if not exists plan_undos (
  version int not null references workout_plans (version),
  change_id text not null,
  created_at timestamptz not null default now(),
  primary key (version, change_id)
);

-- Pain and soreness (workouts/pain.ts). Only what the person said and chose is stored; labels, advice and adjusted
-- targets are worked out from these rows and the workouts each time. "Delete pain history" empties all of them.
create table if not exists pain_checks (
  source_id int not null,
  workout_id text not null,
  answered_at timestamptz not null,
  skipped boolean not null default false,
  pain boolean not null default false,
  soreness text check (soreness in ('none', 'some', 'a_lot')),
  warning text check (warning in ('emergency', 'urgent')),
  signs text[] not null default '{}',
  primary key (source_id, workout_id)
);
create table if not exists pain_episodes (
  id int generated always as identity primary key,
  joint text not null,
  opened_at timestamptz not null,
  closed_at timestamptz,
  -- What the person said when it opened: new, "a while", or "a while, over 3 months".
  since text not null default 'new' check (since in ('new', 'a_while', 'over_3_months')),
  -- The person tapped "This is long-term".
  long_term boolean not null default false
);
-- One open episode per joint.
create unique index if not exists pain_one_open on pain_episodes (joint) where closed_at is null;
create table if not exists pain_reports (
  id int generated always as identity primary key,
  episode_id int not null references pain_episodes (id) on delete cascade,
  reported_at timestamptz not null,
  -- 0 is "gone".
  score int not null check (score between 0 and 10),
  -- Which exercises hurt: [{ "key": ..., "name": ... }].
  exercises jsonb not null default '[]',
  -- The check it came from, when it came from one; a warning there stops advice.
  check_source int,
  check_workout text
);
create table if not exists pain_choices (
  id int generated always as identity primary key,
  episode_id int not null references pain_episodes (id) on delete cascade,
  version int not null references workout_plans (version),
  exercise_key text not null,
  exercise_name text not null,
  kind text not null check (kind in ('lighter', 'swap', 'leave_out', 'keep')),
  replacement_id text,
  replacement_name text,
  -- The plan day it covers: the first one not yet done that held the exercise.
  due_week text not null,
  due_day int not null,
  created_at timestamptz not null,
  undone boolean not null default false,
  comeback_undone boolean not null default false
);
-- "Skip" on "How is your joint?" for one due day, so the question does not come back on refresh.
create table if not exists pain_ask_skips (
  episode_id int not null references pain_episodes (id) on delete cascade,
  due_week text not null,
  due_day int not null,
  primary key (episode_id, due_week, due_day)
);
-- One row. After "Delete pain history", workouts started before this moment are not asked about again.
create table if not exists pain_state (
  id boolean primary key default true check (id),
  no_checks_before timestamptz
);

-- The person's answer to "Make today's workout easier?" (workouts/recovery.ts), one per local day. It covers that day of
-- that plan version only and lapses by itself the next day. The score is kept as it was when they answered.
create table if not exists recovery_answers (
  day date primary key,
  version int not null references workout_plans (version),
  day_index int not null,
  choice text not null check (choice in ('easier', 'keep')),
  score int not null,
  created_at timestamptz not null
);

-- Hevy's exercise list (workouts/exercises.ts). Rows are only added or updated, never removed, because plans refer to the ids.
create table if not exists exercises (
  id text primary key,
  title text not null,
  type text,
  primary_muscle text,
  secondary_muscles text[] not null default '{}',
  equipment text,
  is_custom boolean not null default false
);

-- The one routine Pewceps keeps in the person's Hevy account (workouts/routine-push.ts). One row, off until the person
-- turns it on. sent is the last body Hevy accepted (or, in state unclear, the one being created); pending is a PUT that
-- may or may not have been applied. attempt_at is the last write attempt. epoch changes when the Hevy key does, so an
-- answer to a request made with the old key is dropped.
create table if not exists hevy_routine (
  id boolean primary key default true check (id),
  enabled boolean not null default false,
  routine_id text,
  sent jsonb,
  sent_hash text,
  pending jsonb,
  hevy_updated_at text,
  sent_at timestamptz,
  state text not null default 'idle' check (state in ('idle', 'ok', 'edited', 'deleted', 'unclear', 'failed')),
  error text,
  attempt_at timestamptz,
  failed_hash text,
  epoch int not null default 0
);
insert into hevy_routine (id) values (true) on conflict do nothing;

-- The queue of AI jobs (workouts/ai-jobs.ts). The server cannot run the Mac's Claude CLI, so a helper on the Mac asks for
-- work, and sends the answer back. request holds the prompt (health data), so it is cleared when a job is over.
create table if not exists ai_jobs (
  id uuid primary key default gen_random_uuid(),
  kind text not null constraint ai_jobs_kind_check check (kind in ('plan', 'checkin', 'goals')),
  status text not null default 'waiting' check (status in ('waiting', 'running', 'ready', 'failed', 'cancelled', 'accepted', 'discarded')),
  note text not null default '',
  based_on int,
  request jsonb,
  attempt int not null default 1,
  claims int not null default 0,
  claim uuid,
  claimed_at timestamptz,
  result jsonb,
  error text,
  provider text,
  created_at timestamptz not null default now(),
  finished_at timestamptz
);
-- Older databases allow fewer kinds ('plan', or 'plan' and 'checkin'): replace the constraint, once. It is named as Postgres
-- names an inline column check. meta is what a job's check needs from the time of the request (goals); cleared with the request.
alter table ai_jobs add column if not exists ref text;
alter table ai_jobs add column if not exists meta jsonb;
do $$
begin
  if not exists (select 1 from pg_constraint where conrelid = 'ai_jobs'::regclass and conname = 'ai_jobs_kind_check' and pg_get_constraintdef(oid) like '%goals%') then
    alter table ai_jobs drop constraint if exists ai_jobs_kind_check;
    alter table ai_jobs add constraint ai_jobs_kind_check check (kind in ('plan', 'checkin', 'goals'));
  end if;
end
$$;
-- One job of a kind at a time that is waiting, running or waiting for the person.
create unique index if not exists ai_jobs_one_active on ai_jobs (kind) where status in ('waiting', 'running', 'ready');

-- The weekly check-in (workouts/checkin.ts): one row per training week (its Monday). findings and options are worked out by
-- code. While the AI part is open its answer is in the job (ai_jobs, ref = week); a decision copies it into result.
create table if not exists plan_checkins (
  week date primary key,
  version int not null,
  status text not null check (status in ('waiting', 'ready', 'failed', 'applied', 'kept', 'expired')),
  findings jsonb not null,
  options jsonb not null,
  result jsonb,
  chosen jsonb,
  applied_version int,
  error text,
  created_at timestamptz not null default now(),
  decided_at timestamptz
);

create or replace function refuse_update() returns trigger language plpgsql as $$
begin
  raise exception '% rows cannot be updated', tg_table_name;
end
$$;
create or replace trigger meal_items_no_update before update on meal_items for each row execute function refuse_update();
create or replace trigger workout_plans_no_update before update on workout_plans for each row execute function refuse_update();
create or replace trigger food_versions_no_update before update on food_versions for each row execute function refuse_update();
`

export async function openDb(url: string): Promise<Db> {
  const pool = new pg.Pool({ connectionString: url, max: 6 })
  // An idle client losing its connection must not crash the process.
  pool.on('error', (e) => console.error('database connection error:', e.message))
  for (let attempt = 1; ; attempt++) {
    try {
      await pool.query(SCHEMA)
      return pool
    } catch (e) {
      if (attempt >= 30) throw e
      await new Promise((r) => setTimeout(r, 1000))
    }
  }
}

export async function transaction<T>(db: Db, run: (c: pg.PoolClient) => Promise<T>): Promise<T> {
  const client = await db.connect()
  try {
    await client.query('begin')
    const result = await run(client)
    await client.query('commit')
    return result
  } catch (e) {
    await client.query('rollback').catch(() => {})
    throw e
  } finally {
    client.release()
  }
}
