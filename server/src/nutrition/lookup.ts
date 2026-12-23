import type { Db, Queryable } from '../db.js'
import { getSetting } from '../settings.js'
import { upsertRows, type CatalogRow, type Dataset } from './catalog.js'
import { canonical, english, normalize } from './names.js'
import { latestFood } from './store.js'
import { per100, type Amount, type Facts, type Per100, type Source } from './nutrients.js'
import { productByBarcode, searchOff, validBarcode } from './off.js'
import { searchUsda, usdaPhrase } from './usda.js'

export type FoodType = 'packaged' | 'indian_dish' | 'indian_ingredient' | 'other'
export type Ref = { food_id: number } | { dataset: Dataset; record_id: string }

export interface Candidate {
  ref: Ref
  name: string
  brand?: string
  facts: Facts
  per100: Per100 | null
  source: Source
  servings: Amount[]
}

export interface Query {
  name: string
  food_type: FoodType
  barcode?: string
  brand?: string
  /** Restaurant food is never answered from the person's own home recipes and profiles. */
  restaurant?: boolean
  state?: 'raw' | 'cooked'
}

export interface Lookup {
  status: 'match' | 'choose' | 'none'
  match?: Candidate
  /** The match is a choice the person made before. */
  remembered?: boolean
  candidates: Candidate[]
  /** Datasets that errored or timed out; their cached rows were used if any matched. */
  failed: Dataset[]
}

// ---- rows to candidates ----

interface OwnRow {
  id: number
  kind: string
  name: string
  brand: string | null
  barcode: string | null
  aliases?: string[]
  version_id: number
  facts: Facts
  /** The version's own source; only its includes_estimates is carried into the candidate. */
  source?: Source
}

function ownCandidate(r: OwnRow): Candidate {
  const basis = r.facts.basis
  return {
    ref: { food_id: r.id },
    name: r.name,
    ...(r.brand ? { brand: r.brand } : {}),
    facts: r.facts,
    per100: per100(r.facts),
    source: {
      kind: r.kind === 'package_label' ? 'package_label' : 'personal',
      food_id: r.id,
      food_version_id: r.version_id,
      record_name: r.name,
      ...(r.brand ? { brand: r.brand } : {}),
      ...(r.barcode ? { barcode: r.barcode } : {}),
      ...(r.source?.includes_estimates ? { includes_estimates: true } : {}),
    },
    // '1 scoop = 32 g' is a serving; a plain 100 g basis is not.
    servings: basis.unit === 'g' || basis.unit === 'ml' ? [] : [basis],
  }
}

type Hit = Candidate & { aliases: string[] }

function catalogHit(r: CatalogRow): Hit {
  return {
    ref: { dataset: r.dataset, record_id: r.record_id },
    name: r.name,
    ...(r.source.brand ? { brand: r.source.brand } : {}),
    aliases: r.aliases,
    facts: r.facts,
    per100: per100(r.facts),
    source: r.source,
    servings: r.servings,
  }
}

const candidate = ({ ref, name, brand, facts, per100, source, servings }: Candidate): Candidate => ({
  ref,
  name,
  ...(brand ? { brand } : {}),
  facts,
  per100,
  source,
  servings,
})

export async function byRef(db: Queryable, ref: Ref): Promise<Candidate | null> {
  if ('food_id' in ref) {
    const f = await latestFood(db, ref.food_id)
    return f && !f.archived_at ? ownCandidate(f) : null
  }
  const { rows } = await db.query('select * from catalog_foods where dataset = $1 and record_id = $2', [ref.dataset, ref.record_id])
  return rows[0] ? candidate(catalogHit(rows[0])) : null
}

// ---- matching words ----

const STOP = new Set(['a', 'an', 'the', 'of', 'and', 'with', 'in', 'for', 'to'])
// Words that do not make it another dish.
const FILLER = new Set([...STOP, 'curry', 'sabzi', 'sabji', 'subji', 'ka', 'ki', 'ke', 'aur'])
const COOKED = new Set(['cooked', 'boiled', 'fried', 'roasted', 'baked', 'steamed', 'stewed', 'grilled', 'braised', 'broiled', 'microwaved'])
const RAW = new Set(['raw', 'uncooked'])

/** A crude singular: potatoes and potato, peas and pea meet. */
function stem(w: string): string {
  if (w.length > 4 && w.endsWith('ies')) return w.slice(0, -3) + 'y'
  if (w.length > 4 && w.endsWith('oes')) return w.slice(0, -2)
  if (w.length > 3 && w.endsWith('s') && !/(ss|us|is)$/.test(w)) return w.slice(0, -1)
  return w
}
const words = (text: string) => normalize(text).split(' ').filter(Boolean).map(stem)
const significant = (text: string) => words(text).filter((w) => !STOP.has(w))
const hasPhrase = (haystack: string, needle: string) => ` ${normalize(haystack)} `.includes(` ${normalize(needle)} `)

/** The name says the opposite of the state asked for. */
function wrongState(name: string, state: Query['state']): boolean {
  if (!state) return false
  const own = words(name)
  const raw = own.some((w) => RAW.has(w))
  const cooked = own.some((w) => COOKED.has(w))
  return state === 'raw' ? cooked && !raw : raw && !cooked
}

interface Light {
  name: string
  aliases: string[]
  brand?: string | null
}

/** Hits that contain every wanted word, fewest extra words first. Names say raw or cooked; aliases do not count for that. */
function rank<T extends Light>(items: T[], want: string[], q: Query, brand?: string): (T & { extra: number })[] {
  const need = new Set(want)
  const out: (T & { extra: number })[] = []
  for (const item of items) {
    const own = words(item.name)
    // Canonical forms too, so 'chapati' finds 'Wheat roti' and an alias in Hindi finds an English query.
    const pool = new Set([...own, ...words(canonical(item.name)), ...item.aliases.flatMap((a) => [...words(a), ...words(canonical(a))]), ...(item.brand ? words(item.brand) : [])])
    if (![...need].every((w) => pool.has(w))) continue
    if (brand && !(item.brand && (hasPhrase(item.brand, brand) || hasPhrase(brand, item.brand)))) continue
    if (wrongState(item.name, q.state)) continue
    // 'Potato parantha/paratha (Aloo ka paratha)' is several names of one dish; the one closest to the query counts.
    const names = [item.name, ...item.name.split(/[()/]/), ...item.aliases].map((n) => new Set(words(canonical(n))))
    const extras = names.filter((n) => [...need].every((w) => n.has(w))).map((n) => [...n].filter((w) => !need.has(w) && !FILLER.has(w)).length)
    out.push({ ...item, extra: extras.length ? Math.min(...extras) : new Set(own.filter((w) => !need.has(w))).size })
  }
  return out.sort((a, b) => a.extra - b.extra)
}

/** True when choosing between the two would change the log: energy off by >15% and >25 kcal, or protein, carbs or fat by >5 g. */
export function differ(a: Per100 | null, b: Per100 | null): boolean {
  if (!a || !b || a.unit !== b.unit) return true
  const ea = a.nutrients.energy_kcal
  const eb = b.nutrients.energy_kcal
  // A value missing on one side is only worth a question for energy.
  if ((ea === undefined) !== (eb === undefined)) return true
  if (ea !== undefined && eb !== undefined) {
    const d = Math.abs(ea - eb)
    if (d > 0.15 * Math.max(ea, eb) && d > 25) return true
  }
  for (const k of ['protein_g', 'carbs_g', 'fat_g'] as const) {
    const x = a.nutrients[k]
    const y = b.nutrients[k]
    if (x !== undefined && y !== undefined && Math.abs(x - y) > 5) return true
  }
  return false
}

function decide(list: (Candidate & { extra?: number })[], failed: Dataset[]): Lookup {
  const [best, ...rest] = list
  if (!best) return { status: 'none', candidates: [], failed }
  // Rivals: own foods match equally; dataset hits count when about as specific as the best.
  // An exact name is only rivalled by another exact name.
  const rivals = rest.filter((h) => h.extra === undefined || best.extra === undefined || h.extra <= (best.extra === 0 ? 0 : best.extra + 1))
  const candidates = list.slice(0, 5).map(candidate)
  // An INDB name with more words in it is another dish (toor dal is not toor dal with spinach). USDA names are
  // descriptions, so there extra words are normal.
  const otherDish = !!best.extra && best.source.dataset === 'indb'
  if (otherDish || rivals.some((r) => differ(best.per100, r.per100))) return { status: 'choose', candidates, failed }
  return { status: 'match', match: candidates[0], candidates, failed }
}

// ---- own foods ----

// A 12-digit UPC and its 13-digit EAN differ only by a leading zero, so leading zeros do not count.
async function ownRows(db: Queryable, barcode?: string): Promise<(OwnRow & { aliases: string[] })[]> {
  const { rows } = await db.query(
    `select f.id, f.kind, f.name, f.brand, f.barcode, f.aliases, v.id as version_id, v.facts, v.source
     from foods f join lateral (select id, facts, source from food_versions where food_id = f.id order by id desc limit 1) v on true
     where f.archived_at is null and ($1::text is null or ltrim(regexp_replace(coalesce(f.barcode, ''), '\\D', '', 'g'), '0') = ltrim($1, '0'))
     order by f.id desc`,
    [barcode ?? null],
  )
  return rows
}

async function ownMatches(db: Queryable, q: Query): Promise<Candidate[]> {
  const want = canonical(q.name)
  const label = (r: OwnRow) => r.kind === 'package_label'
  const rows = (await ownRows(db)).filter((r) => (label(r) || !q.restaurant) && !wrongState(r.name, q.state) && (!q.brand || (r.brand && (hasPhrase(r.brand, q.brand) || hasPhrase(q.brand, r.brand)))))
  const exact = rows.filter((r) => [r.name, ...r.aliases].some((n) => canonical(n) === want))
  if (exact.length) return exact.map(ownCandidate)
  if (q.food_type !== 'packaged' && !q.brand) return []
  // A label is looked for by what is on it: every word of the query, in any order.
  const need = significant(want)
  if (!need.length) return []
  return rows
    .filter((r) => label(r) && need.every((w) => new Set([...words(r.name), ...r.aliases.flatMap(words)]).has(w)))
    .map(ownCandidate)
}

// ---- datasets ----

const usdaKey = async (db: Queryable) => (await getSetting(db, 'usda'))?.apiKey ?? 'DEMO_KEY'

async function cached(db: Queryable, dataset: Dataset, want: string[], q: Query, brand?: string) {
  const { rows } = await db.query("select record_id, name, aliases, source->>'brand' as brand from catalog_foods where dataset = $1", [dataset])
  const top = rank(rows as (Light & { record_id: string })[], want, q, brand).slice(0, 8)
  if (!top.length) return []
  const full = await db.query('select * from catalog_foods where dataset = $1 and record_id = any($2)', [dataset, top.map((t) => t.record_id)])
  const by = new Map(full.rows.map((r) => [r.record_id as string, r]))
  return top.map((t) => ({ ...catalogHit(by.get(t.record_id)), extra: t.extra }))
}

async function searchDataset(db: Db, dataset: 'usda' | 'off' | 'indb', q: Query, failed: Dataset[]) {
  const brand = dataset === 'off' ? q.brand : undefined
  const want = significant(dataset === 'indb' ? canonical(q.name) : dataset === 'usda' ? english(q.name) : q.name)
  if (!want.length) return []
  if (dataset !== 'indb') {
    let rows: CatalogRow[] | undefined
    try {
      rows = dataset === 'usda' ? await searchUsda(await usdaKey(db), usdaPhrase(q.name, q.state)) : await searchOff([q.name, q.brand].filter(Boolean).join(' '))
    } catch {
      failed.push(dataset)
    }
    if (rows) {
      await upsertRows(db, rows)
      return rank(rows.map(catalogHit), want, q, brand)
    }
  }
  return cached(db, dataset, want, q, brand)
}

async function byBarcode(db: Db, barcode: string, failed: Dataset[]): Promise<Lookup> {
  if (!validBarcode(barcode)) return { status: 'none', candidates: [], failed }
  const own = await ownRows(db, barcode)
  if (own[0]) return decide([ownCandidate(own[0])], failed)
  let row: CatalogRow | null = null
  try {
    row = await productByBarcode(barcode)
    if (row) await upsertRows(db, [row])
  } catch {
    failed.push('off')
    const hit = await byRef(db, { dataset: 'off', record_id: barcode })
    return decide(hit ? [hit] : [], failed)
  }
  return decide(row ? [candidate(catalogHit(row))] : [], failed)
}

/** What a remembered choice is kept under. Brand and state are part of it: a choice of raw rice must not answer for cooked rice. */
const choiceKey = (q: Pick<Query, 'name' | 'brand' | 'state'>) => [canonical(q.name), normalize(q.brand ?? ''), q.state ?? ''].join('|')

/**
 * Order: barcode; a remembered choice; the person's own foods; then datasets by food type.
 * A packaged food never falls back to a generic record, and a barcode never falls back to its name.
 */
export async function findFood(db: Db, q: Query): Promise<Lookup> {
  const failed: Dataset[] = []
  if (q.barcode) return byBarcode(db, q.barcode, failed)

  const remembered = await db.query('select ref from food_choices where query = $1 and food_type = $2 and restaurant = $3', [choiceKey(q), q.food_type, q.restaurant ?? false])
  if (remembered.rows[0]) {
    const c = await byRef(db, remembered.rows[0].ref)
    if (c) return { status: 'match', match: c, remembered: true, candidates: [c], failed }
  }

  const own = await ownMatches(db, q)
  if (own.length) return decide(own, failed)

  if (q.food_type === 'packaged') return decide(await searchDataset(db, 'off', q, failed), failed)
  if (q.food_type === 'indian_dish') {
    const indb = await searchDataset(db, 'indb', q, failed)
    return decide(indb.length ? indb : await searchDataset(db, 'usda', q, failed), failed)
  }
  // IFCT has no adapter (its book needs written permission from NIN), so raw Indian ingredients go to USDA.
  return decide(await searchDataset(db, 'usda', q, failed), failed)
}

/** Remembers which food the person picked for this name, type and place, for next time. */
export async function rememberChoice(db: Queryable, q: Pick<Query, 'name' | 'food_type' | 'restaurant' | 'brand' | 'state'>, ref: Ref) {
  if (!(await byRef(db, ref))) throw new Error('That food does not exist, so it cannot be remembered')
  await db.query(
    `insert into food_choices (query, food_type, restaurant, ref) values ($1, $2, $3, $4)
     on conflict (query, food_type, restaurant) do update set ref = excluded.ref, updated_at = now()`,
    [choiceKey(q), q.food_type, q.restaurant ?? false, JSON.stringify(ref)],
  )
}
