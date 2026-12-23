import { createServer } from 'node:http'
import { fileURLToPath } from 'node:url'
import { createApp } from './app.js'
import { openDb } from './db.js'
import { loadIndb } from './nutrition/indb.js'
import { OffSharer } from './nutrition/off-share.js'
import { McpAccess } from './access.js'
import { Auth } from './oauth.js'
import { Syncer } from './sync.js'

const port = Number(process.env.PORT ?? 8787)
// Loopback by default; the container overrides this and publishes on the host's loopback only.
const host = process.env.HOST ?? '127.0.0.1'
const url = process.env.DATABASE_URL
if (!url) throw new Error('DATABASE_URL is not set')

const db = await openDb(url)
// Food data is a convenience: if the bundled workbook cannot be loaded the server still starts.
await loadIndb(db).then((n) => n && console.log(`Loaded ${n} INDB foods`), (e) => console.error('INDB load failed:', e instanceof Error ? e.message : e))
const syncer = new Syncer(db)
const webDir = fileURLToPath(new URL('../web/dist', import.meta.url))

// The MCP endpoint has its own port so that only it can be made public (Cloudflare Tunnel, set up in Settings).
const mcpPort = Number(process.env.MCP_PORT ?? 8788)
const access = new McpAccess(db, new Auth(db), mcpPort, process.env.MCP_PUBLIC_URL || undefined)
await access.init()

const server = createApp(db, syncer, webDir, access).listen(port, host, () => console.log(`Pewceps on http://${host}:${port}`))
const mcpServer = createServer(access.handler).listen(mcpPort, host, () => console.log(`MCP on http://${host}:${mcpPort}, public ${access.mcpUrl}`))

const sharer = new OffSharer(db)
sharer.start()

const interval = setInterval(() => void syncer.run(), Number(process.env.SYNC_MINUTES ?? 15) * 60_000)
void syncer.run()

for (const signal of ['SIGINT', 'SIGTERM'] as const) {
  process.once(signal, () => {
    clearInterval(interval)
    access.close()
    for (const s of [server, mcpServer]) {
      s.close()
      s.closeAllConnections()
    }
    void sharer.stop().finally(() => db.end()).finally(() => process.exit(0))
  })
}
