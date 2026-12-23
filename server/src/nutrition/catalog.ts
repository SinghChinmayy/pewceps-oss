import type { Queryable } from '../db.js'
import type { Amount, Facts, Source } from './nutrients.js'

export type Dataset = 'usda' | 'indb' | 'ifct' | 'off'

/** One row of catalog_foods: an external record, always per 100 g or 100 ml. */
export interface CatalogRow {
  dataset: Dataset
  record_id: string
  name: string
  aliases: string[]
  facts: Facts
  source: Source
  servings: Amount[]
}

export async function upsertRows(db: Queryable, rows: CatalogRow[]) {
  for (const r of rows) {
    await db.query(
      `insert into catalog_foods (dataset, record_id, name, aliases, facts, source, servings)
       values ($1, $2, $3, $4, $5, $6, $7)
       on conflict (dataset, record_id) do update
       set name = excluded.name, aliases = excluded.aliases, facts = excluded.facts, source = excluded.source,
           servings = excluded.servings, fetched_at = now()`,
      [r.dataset, r.record_id, r.name, r.aliases, r.facts, r.source, JSON.stringify(r.servings)],
    )
  }
}
