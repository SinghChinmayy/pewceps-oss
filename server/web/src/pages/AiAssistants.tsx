import { CheckIcon, ChevronDownIcon, CopyIcon, XIcon } from "lucide-react"
import { useEffect, useState, type ReactNode } from "react"
import { Outcome, useAction } from "@/components/actions"
import { ErrorAlert, Nothing } from "@/components/common"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible"
import { Field, FieldDescription, FieldGroup, FieldLabel } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { Skeleton } from "@/components/ui/skeleton"
import { Spinner } from "@/components/ui/spinner"
import { Switch } from "@/components/ui/switch"
import { api, useApi, type McpAccess, type McpCheck } from "@/lib/api"
import { formatStamp } from "@/lib/format"

/** Seconds left until a time, ticking once a second. */
function useSecondsLeft(until: number | null) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    if (!until) return
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [until])
  return until ? Math.max(0, Math.round((until - now) / 1000)) : 0
}

function CopyField({ id, label, value }: { id: string; label: string; value: string }) {
  const [copied, setCopied] = useState(false)
  return (
    <Field>
      <FieldLabel htmlFor={id}>{label}</FieldLabel>
      <div className="flex gap-2">
        <Input id={id} readOnly value={value} onFocus={(e) => e.target.select()} />
        <Button
          type="button"
          variant="outline"
          size="icon"
          aria-label={`Copy ${label.toLowerCase()}`}
          onClick={() => void navigator.clipboard.writeText(value).then(() => setCopied(true))}
        >
          {copied ? <CheckIcon /> : <CopyIcon />}
        </Button>
      </div>
    </Field>
  )
}

const TUNNEL_TEXT: Record<McpAccess["tunnel"]["state"], string> = {
  off: "Off",
  starting: "Connecting",
  connected: "Connected",
  error: "Problem",
}

function PublicAccess({ data, reload }: { data: McpAccess; reload: () => void }) {
  const { busy, error, message, run } = useAction(reload)
  const [checks, setChecks] = useState<McpCheck[] | null>(null)
  const t = data.tunnel
  const toggle = (tunnelOn: boolean) =>
    run("toggle", async () => {
      setChecks(null)
      await api("/mcp/settings", "PUT", { tunnelOn })
      return tunnelOn ? "Starting the tunnel." : "Public access is off. Connected apps can't reach Pewceps until it's back on."
    })
  const check = () =>
    run("check", async () => {
      setChecks((await api<{ checks: McpCheck[] }>("/mcp/check", "POST")).checks)
    })

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          Public access
          <Badge variant={t.state === "connected" ? "secondary" : t.state === "error" ? "destructive" : "outline"}>{TUNNEL_TEXT[t.state]}</Badge>
        </CardTitle>
        <CardDescription>
          Claude and ChatGPT reach Pewceps from the internet through a Cloudflare Tunnel. Only the MCP endpoint and its sign-in page are
          public; this web app stays on your Tailscale network.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        <CopyField id="mcp-url" label="Connector address" value={data.url} />
        {!data.isPublic && (
          <span className="text-sm text-muted-foreground">This address only works on this machine. Set a public address below.</span>
        )}
        <div className="flex items-center gap-3">
          <div className="flex min-w-0 flex-1 flex-col">
            <span className="font-medium">Public through Cloudflare Tunnel</span>
            <span className="text-sm text-muted-foreground">
              {!t.hasToken
                ? "Save a tunnel token below first."
                : t.state === "connected"
                  ? `${t.connections} ${t.connections === 1 ? "connection" : "connections"} to Cloudflare since ${formatStamp(t.connectedSince!)}`
                  : t.state === "starting"
                    ? "Connecting to Cloudflare"
                    : t.state === "error"
                      ? "Not connected"
                      : "Off"}
            </span>
          </div>
          <Switch aria-label="Public through Cloudflare Tunnel" checked={t.on} disabled={!t.hasToken || !!busy} onCheckedChange={toggle} />
        </div>
        {t.lastError && <span className="text-sm break-words text-destructive">Last error: {t.lastError}</span>}
        <div>
          <Button type="button" variant="outline" onClick={check} disabled={!!busy}>
            {busy === "check" && <Spinner data-icon="inline-start" />}
            Check from the internet
          </Button>
        </div>
        {checks && (
          <ul className="flex flex-col gap-2">
            {checks.map((c) => (
              <li key={c.name} className="flex items-start gap-2 text-sm">
                {c.ok ? <CheckIcon className="size-4 shrink-0 text-primary" /> : <XIcon className="size-4 shrink-0 text-destructive" />}
                <span className="font-medium">{c.name}</span>
                <span className="min-w-0 break-words text-muted-foreground">{c.detail}</span>
              </li>
            ))}
          </ul>
        )}
        <Outcome error={error} message={message} />
      </CardContent>
    </Card>
  )
}

function ConnectApp({ data, reload }: { data: McpAccess; reload: () => void }) {
  const [code, setCode] = useState<{ code: string; expiresAt: number } | null>(null)
  const left = useSecondsLeft(code?.expiresAt ?? null)
  const { busy, error, message, run } = useAction(reload)
  const live = code && left > 0
  const getCode = () => run("code", async () => setCode(await api<{ code: string; expiresAt: number }>("/mcp/code", "POST")))
  const setGroup = (app: McpAccess["apps"][number], group: McpAccess["groups"][number], on: boolean) =>
    run(`group ${app.clientId} ${group.id}`, async () => {
      const disabled = on ? app.disabledGroups.filter((g) => g !== group.id) : [...app.disabledGroups, group.id]
      await api(`/mcp/apps/${encodeURIComponent(app.clientId)}/groups`, "PUT", { disabled })
      return `${group.label} is ${on ? "on" : "off"} for ${app.name}. It applies from the app's next request.`
    })
  const disconnect = (app: McpAccess["apps"][number]) =>
    run(`disconnect ${app.clientId}`, async () => {
      await api(`/mcp/apps/${encodeURIComponent(app.clientId)}`, "DELETE")
      return `${app.name} is signed out.`
    })

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          Connected apps
          <Badge variant={data.apps.length ? "secondary" : "outline"}>{data.apps.length || "None"}</Badge>
        </CardTitle>
        <CardDescription>
          When an app shows the Pewceps sign-in page, enter a code from here. It works once, for 5 minutes. Each app can be limited to some
          groups of tools; switching one off applies from the app's next request and keeps your data.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        {live ? (
          <div className="flex flex-col items-start gap-1 rounded-lg border p-3">
            <span className="text-sm text-muted-foreground">Sign-in code</span>
            <span className="font-mono text-3xl font-semibold tracking-[0.3em] tabular-nums">{code.code}</span>
            <span className="text-sm text-muted-foreground tabular-nums">
              Works once, for {Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}
            </span>
          </div>
        ) : (
          <div>
            <Button type="button" onClick={getCode} disabled={!!busy}>
              {busy === "code" && <Spinner data-icon="inline-start" />}
              {code ? "Get a new sign-in code" : "Get sign-in code"}
            </Button>
          </div>
        )}
        <Outcome error={error} message={message} />
        {data.apps.length > 0 && (
          <ul className="flex flex-col divide-y">
            {data.apps.map((app) => (
              <li key={app.clientId} className="flex flex-col gap-3 py-3">
                <div className="flex items-center gap-2">
                  <div className="flex min-w-0 flex-1 flex-col">
                    <span className="truncate font-medium">{app.name}</span>
                    <span className="text-sm text-muted-foreground">
                      {app.lastUsedAt ? `Last used ${formatStamp(app.lastUsedAt)}` : `Connected ${formatStamp(app.connectedAt)}`}
                    </span>
                  </div>
                  <Button type="button" variant="ghost" onClick={() => disconnect(app)} disabled={!!busy}>
                    Disconnect
                  </Button>
                </div>
                <div className="flex flex-col gap-2">
                  {data.groups.map((g) => (
                    <div key={g.id} className="flex items-center gap-3">
                      <div className="flex min-w-0 flex-1 flex-col">
                        <span className="text-sm font-medium">{g.label}</span>
                        <span className="text-sm text-muted-foreground">{g.description}</span>
                      </div>
                      <Switch
                        aria-label={`${g.label} for ${app.name}`}
                        checked={!app.disabledGroups.includes(g.id)}
                        disabled={!!busy}
                        onCheckedChange={(on) => setGroup(app, g, on)}
                      />
                    </div>
                  ))}
                </div>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}

function AccessSettings({ data, reload }: { data: McpAccess; reload: () => void }) {
  const [publicUrl, setPublicUrl] = useState(data.urlFrom === "settings" ? data.publicUrl : "")
  const [token, setToken] = useState("")
  const { busy, error, message, run } = useAction(reload)
  const t = data.tunnel
  const save = () =>
    run("save", async () => {
      await api("/mcp/settings", "PUT", { publicUrl, ...(token ? { tunnelToken: token } : {}) })
      setToken("")
      return t.on && token ? "Saved. The tunnel restarts with the new token." : "Saved."
    })
  const removeToken = () =>
    run("remove", async () => {
      await api("/mcp/settings", "PUT", { tunnelToken: "" })
      return "Token removed. Public access is off."
    })

  return (
    <Card>
      <CardHeader>
        <CardTitle>Address and tunnel</CardTitle>
        <CardDescription>Kept in the database (and in backups). The token never comes back to this page.</CardDescription>
      </CardHeader>
      <CardContent>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            void save()
          }}
        >
          <FieldGroup>
            <Field>
              <FieldLabel htmlFor="mcp-public">Public address</FieldLabel>
              <Input
                id="mcp-public"
                inputMode="url"
                placeholder={data.urlFrom === "env" ? data.publicUrl : "https://mcp.example.com"}
                value={publicUrl}
                onChange={(e) => setPublicUrl(e.target.value)}
              />
              <FieldDescription>
                The hostname the tunnel serves. {data.urlFrom === "env" && "Empty uses MCP_PUBLIC_URL from .env."}
              </FieldDescription>
            </Field>
            <Field>
              <FieldLabel htmlFor="mcp-token">Cloudflare tunnel token</FieldLabel>
              <Input
                id="mcp-token"
                type="password"
                autoComplete="off"
                placeholder={t.hasToken ? `Saved (tunnel ${t.tunnelId?.slice(0, 8)}…). Paste a new one to replace it.` : "eyJh…"}
                value={token}
                onChange={(e) => setToken(e.target.value)}
              />
              <FieldDescription>From: cloudflared tunnel token &lt;name&gt; (see the guide below).</FieldDescription>
            </Field>
            <Outcome error={error} message={message} />
            <div className="flex flex-wrap gap-2">
              <Button type="submit" disabled={!!busy}>
                {busy === "save" && <Spinner data-icon="inline-start" />}
                Save
              </Button>
              {t.hasToken && (
                <Button type="button" variant="ghost" onClick={removeToken} disabled={!!busy}>
                  Remove token
                </Button>
              )}
            </div>
          </FieldGroup>
        </form>
      </CardContent>
    </Card>
  )
}

function Requests({ data }: { data: McpAccess }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Recent requests</CardTitle>
        <CardDescription>The last 50 calls to the public side, newest first, with the tool each call ran. Kept in memory only; paths without query strings.</CardDescription>
      </CardHeader>
      <CardContent>
        {data.requests.length === 0 ? (
          <span className="text-sm text-muted-foreground">None since the server started.</span>
        ) : (
          <ul className="flex flex-col divide-y">
            {data.requests.map((r, i) => (
              <li key={`${r.at} ${i}`} className="flex flex-wrap items-baseline gap-x-2 gap-y-0.5 py-2 text-sm">
                <span className="text-muted-foreground tabular-nums">{new Date(r.at).toLocaleTimeString()}</span>
                <span className="font-mono">
                  {r.method} {r.path}
                </span>
                <Badge variant={r.status < 400 ? "secondary" : r.status === 401 ? "outline" : "destructive"}>{r.status}</Badge>
                {r.tool && <span className="font-mono">{r.tool}</span>}
                {r.outcome === "asked" && <Badge variant="outline">asked you</Badge>}
                {r.outcome === "refused" && <Badge variant="outline">refused</Badge>}
                {r.outcome === "failed" && <Badge variant="destructive">failed{r.ref ? ` · ref ${r.ref}` : ""}</Badge>}
                <span className="min-w-0 truncate text-muted-foreground">{r.app ?? r.agent}</span>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}

function Step({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Collapsible className="border-b last:border-b-0">
      <CollapsibleTrigger className="group flex w-full items-center justify-between py-3 text-left font-medium">
        {title}
        <ChevronDownIcon className="size-4 transition-transform group-data-[state=open]:rotate-180" />
      </CollapsibleTrigger>
      <CollapsibleContent className="flex flex-col gap-2 pb-3 text-sm text-muted-foreground">{children}</CollapsibleContent>
    </Collapsible>
  )
}

function Code({ children }: { children: string }) {
  return <pre className="overflow-x-auto rounded-md bg-muted p-3 font-mono text-xs text-foreground">{children}</pre>
}

function Guide({ data }: { data: McpAccess }) {
  const host = data.isPublic ? new URL(data.publicUrl).hostname : "mcp.example.com"
  return (
    <Card>
      <CardHeader>
        <CardTitle>Setup guide</CardTitle>
        <CardDescription>Filled in with this server's address.</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col">
        <Step title="1. Create a Cloudflare Tunnel (once per domain)">
          <span>Needs a domain whose DNS is on Cloudflare. Run on any machine with Docker; nothing to install.</span>
          <Code>{`cf() { docker run --rm -v "$HOME/.cloudflared:/home/nonroot/.cloudflared" cloudflare/cloudflared:2026.12.2 "$@"; }
cf tunnel login                              # open the link, pick the domain, Authorize
cf tunnel create pewceps-mcp
cf tunnel route dns pewceps-mcp ${host}
cf tunnel token pewceps-mcp                  # prints the token`}</Code>
          <span>
            Paste the token and <span className="font-mono">https://{host}</span> under Address and tunnel, Save, then switch on Public
            access and press Check from the internet. All four checks should pass.
          </span>
        </Step>
        <Step title="2. Connect ChatGPT">
          <span>Plugins → Add → Add custom MCP server.</span>
          <span>
            Server URL <span className="font-mono">{data.url}</span>, Authentication OAuth. It finds the rest and registers itself.
          </span>
          <span>Tick the risk notice, Create, then Continue to Pewceps and enter a sign-in code from Connected apps.</span>
        </Step>
        <Step title="3. Connect Claude">
          <span>Settings → Connectors → Add custom connector, with the URL {data.url}.</span>
          <span>Connect, then enter a sign-in code when the Pewceps page opens. It then works in the Claude phone app too.</span>
        </Step>
        <Step title="Moving the server to another machine">
          <span>
            The address, token and connected apps are in the database, so restoring a backup on the new machine brings them along. The tunnel
            and DNS stay as they are; switch Public access on there and off here.
          </span>
        </Step>
      </CardContent>
    </Card>
  )
}

export function AiAssistants() {
  const { data, error, reload } = useApi<McpAccess | null>("/mcp", 5000)
  if (error && data === undefined) return <ErrorAlert message={error} retry={reload} />
  if (data === undefined) return <Skeleton className="h-80" />
  if (data === null) return <Nothing title="MCP is off" text="This server was started without the MCP endpoint." />
  return (
    <>
      <PublicAccess data={data} reload={reload} />
      <ConnectApp data={data} reload={reload} />
      <AccessSettings data={data} reload={reload} />
      <Requests data={data} />
      <Guide data={data} />
    </>
  )
}
