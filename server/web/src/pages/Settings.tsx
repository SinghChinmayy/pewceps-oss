import { ArrowLeftIcon, RefreshCwIcon } from "lucide-react"
import { useState } from "react"
import { Link, useSearchParams } from "react-router"
import { Outcome, useAction } from "@/components/actions"
import { Dot, ErrorAlert, Nothing } from "@/components/common"
import { AiAssistants } from "@/pages/AiAssistants"
import { PriorityList } from "@/components/priority"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Field, FieldGroup, FieldLabel } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Skeleton } from "@/components/ui/skeleton"
import { Spinner } from "@/components/ui/spinner"
import { Switch } from "@/components/ui/switch"
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs"
import { api, useApi, type DataType, type OffContribution, type State } from "@/lib/api"
import { formatStamp, TITLES } from "@/lib/format"

const TYPES = Object.keys(TITLES) as DataType[]

function OpenWearables({ state, reload }: { state: State; reload: () => void }) {
  const saved = state.openwearables
  const [baseUrl, setBaseUrl] = useState(saved?.baseUrl ?? "")
  const [apiKey, setApiKey] = useState("")
  const [users, setUsers] = useState<{ id: string; name: string }[] | null>(null)
  const [userId, setUserId] = useState(saved?.userId ?? "")
  const { busy, error, message, run } = useAction(reload)
  const list = users ?? (saved ? [{ id: saved.userId, name: saved.userName }] : [])

  const test = () =>
    run("test", async () => {
      setUsers(null)
      const res = await api<{ users: { id: string; name: string }[] }>("/connections/openwearables/test", "POST", { baseUrl, apiKey })
      setUsers(res.users)
      setUserId((id) => (res.users.some((u) => u.id === id) ? id : (res.users[0]?.id ?? "")))
      return res.users.length ? "Connected. Pick a user and save." : "Connected, but this server has no users yet."
    })
  const save = () =>
    run("save", async () => {
      await api("/connections/openwearables", "PUT", { baseUrl, apiKey, userId })
      setApiKey("")
      return "Saved. Syncing now."
    })
  const disconnect = () =>
    run("disconnect", async () => {
      await api("/connections/openwearables", "DELETE")
      setUsers(null)
      return "Disconnected. Stored data is kept."
    })

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          Open Wearables
          <Badge variant={saved ? "secondary" : "outline"}>{saved ? "Connected" : "Not connected"}</Badge>
        </CardTitle>
        <CardDescription>Weight, steps, sleep, exercise sessions and heart rate.</CardDescription>
      </CardHeader>
      <CardContent>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            void test()
          }}
        >
          <FieldGroup>
            <Field>
              <FieldLabel htmlFor="ow-url">Server URL</FieldLabel>
              <Input id="ow-url" inputMode="url" placeholder="http://home:8000" value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)} />
            </Field>
            <Field>
              <FieldLabel htmlFor="ow-key">API key</FieldLabel>
              <Input
                id="ow-key"
                type="password"
                autoComplete="off"
                placeholder={saved ? "Saved. Leave empty to keep it." : ""}
                value={apiKey}
                onChange={(e) => setApiKey(e.target.value)}
              />
            </Field>
            {list.length > 0 && (
              <Field>
                <FieldLabel htmlFor="ow-user">User</FieldLabel>
                <NativeSelect id="ow-user" value={userId} onChange={(e) => setUserId(e.target.value)}>
                  {list.map((u) => (
                    <NativeSelectOption key={u.id} value={u.id}>
                      {u.name}
                    </NativeSelectOption>
                  ))}
                </NativeSelect>
              </Field>
            )}
            <Outcome error={error} message={message} />
            <div className="flex flex-wrap gap-2">
              <Button type="submit" variant="outline" disabled={!!busy || !baseUrl}>
                {busy === "test" && <Spinner data-icon="inline-start" />}
                Test
              </Button>
              <Button type="button" onClick={save} disabled={!!busy || !baseUrl || !userId}>
                {busy === "save" && <Spinner data-icon="inline-start" />}
                Save
              </Button>
              {saved && (
                <Button type="button" variant="ghost" onClick={disconnect} disabled={!!busy}>
                  Disconnect
                </Button>
              )}
            </div>
          </FieldGroup>
        </form>
      </CardContent>
    </Card>
  )
}

function Hevy({ state, reload }: { state: State; reload: () => void }) {
  const saved = state.hevy
  const [apiKey, setApiKey] = useState("")
  const { busy, error, message, run } = useAction(reload)
  const test = () =>
    run("test", async () => {
      const res = await api<{ name: string }>("/connections/hevy/test", "POST", { apiKey })
      return `Connected as ${res.name}.`
    })
  const save = () =>
    run("save", async () => {
      await api("/connections/hevy", "PUT", { apiKey })
      setApiKey("")
      return "Saved. Syncing now."
    })
  const disconnect = () =>
    run("disconnect", async () => {
      await api("/connections/hevy", "DELETE")
      return "Disconnected. Stored data is kept."
    })
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          Hevy
          <Badge variant={saved ? "secondary" : "outline"}>{saved ? "Connected" : "Not connected"}</Badge>
        </CardTitle>
        <CardDescription>Workouts with sets, and body measurements. Needs Hevy Pro.</CardDescription>
      </CardHeader>
      <CardContent>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            void test()
          }}
        >
          <FieldGroup>
            <Field>
              <FieldLabel htmlFor="hevy-key">API key</FieldLabel>
              <Input
                id="hevy-key"
                type="password"
                autoComplete="off"
                placeholder={saved ? "Saved. Enter a new one to replace it." : "From hevy.com/settings?developer"}
                value={apiKey}
                onChange={(e) => setApiKey(e.target.value)}
              />
            </Field>
            <Outcome error={error} message={message} />
            <div className="flex flex-wrap gap-2">
              <Button type="submit" variant="outline" disabled={!!busy || (!apiKey && !saved)}>
                {busy === "test" && <Spinner data-icon="inline-start" />}
                Test
              </Button>
              <Button type="button" onClick={save} disabled={!!busy || !apiKey}>
                {busy === "save" && <Spinner data-icon="inline-start" />}
                Save
              </Button>
              {saved && (
                <Button type="button" variant="ghost" onClick={disconnect} disabled={!!busy}>
                  Disconnect
                </Button>
              )}
            </div>
          </FieldGroup>
        </form>
      </CardContent>
    </Card>
  )
}

const OFF_STATUS: Record<OffContribution["status"], string> = {
  queued: "Waiting",
  sending: "Sending",
  sent: "Shared",
  unchanged: "Already there",
  conflict: "Different values",
  failed: "Failed",
  cancelled: "Cancelled",
}

function OpenFoodFacts({ state, reload }: { state: State; reload: () => void }) {
  const off = state.off
  const list = useApi<{ contributions: OffContribution[] }>("/off/contributions")
  const [userId, setUserId] = useState(off.userId ?? "")
  const [password, setPassword] = useState("")
  const [terms, setTerms] = useState(false)
  const { busy, error, message, run } = useAction(() => {
    reload()
    list.reload()
  })
  const accepted = off.termsAccepted || terms
  const save = () =>
    run("save", async () => {
      await api("/connections/off", "PUT", { userId, password: password || undefined, acceptTerms: terms || undefined })
      setPassword("")
      return "Saved."
    })
  const share = (enabled: boolean) =>
    run("share", async () => {
      await api("/connections/off", "PUT", { enabled, acceptTerms: terms || undefined })
    })
  const remove = () =>
    run("remove", async () => {
      await api("/connections/off", "DELETE")
      setUserId("")
      return "Account removed. Sharing is off."
    })
  const retry = (id: number) => run(`retry-${id}`, async () => void (await api(`/off/contributions/${id}/retry`, "POST")))
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          Open Food Facts
          <Badge variant={off.enabled ? "secondary" : "outline"}>{off.enabled ? "Sharing" : "Off"}</Badge>
        </CardTitle>
        <CardDescription>
          Product facts you confirm are published on Open Food Facts under its open licence. They are public and cannot be withdrawn. Your meals, notes and names
          for foods are never shared.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            void save()
          }}
        >
          <FieldGroup>
            <p className="text-sm text-muted-foreground">
              Use an Open Food Facts account.{" "}
              <a className="underline" href="https://world.openfoodfacts.org/cgi/oidc_signin.pl" target="_blank" rel="noreferrer">
                Log in or sign up
              </a>
              , then enter its user name and password here.
            </p>
            <Field>
              <FieldLabel htmlFor="off-user">User name</FieldLabel>
              <Input id="off-user" autoComplete="off" value={userId} onChange={(e) => setUserId(e.target.value)} />
            </Field>
            <Field>
              <FieldLabel htmlFor="off-password">Password</FieldLabel>
              <Input
                id="off-password"
                type="password"
                autoComplete="off"
                placeholder={off.hasAccount ? "Saved. Leave empty to keep it." : ""}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            </Field>
            {off.termsAccepted ? (
              <p className="text-sm text-muted-foreground">Terms of use accepted.</p>
            ) : (
              <label className="flex items-start gap-2 text-sm">
                <input type="checkbox" className="mt-1 accent-primary" checked={terms} onChange={(e) => setTerms(e.target.checked)} />
                <span>
                  I accept the Open Food Facts{" "}
                  <a className="underline" href="https://world.openfoodfacts.org/terms-of-use" target="_blank" rel="noreferrer">
                    terms of use
                  </a>
                  .
                </span>
              </label>
            )}
            <Field orientation="horizontal">
              <FieldLabel htmlFor="off-share">Share package labels I confirm</FieldLabel>
              <Switch id="off-share" checked={off.enabled} disabled={!!busy || !off.hasAccount || !accepted} onCheckedChange={share} />
            </Field>
            {off.paused && <p className="text-sm text-destructive">Open Food Facts refused this account, so nothing is sent. Save the right user name and password to continue.</p>}
            <Outcome error={error} message={message} />
            <div className="flex flex-wrap gap-2">
              <Button type="submit" disabled={!!busy || !userId || (!password && !off.hasAccount) || (!off.hasAccount && !accepted)}>
                {busy === "save" && <Spinner data-icon="inline-start" />}
                Save
              </Button>
              {off.hasAccount && (
                <Button type="button" variant="ghost" onClick={remove} disabled={!!busy}>
                  Remove account
                </Button>
              )}
            </div>
          </FieldGroup>
        </form>
        {!!list.data?.contributions.length && (
          <ul className="mt-4 flex flex-col divide-y">
            {list.data.contributions.slice(0, 8).map((c) => (
              <li key={c.id} className="flex flex-col gap-1 py-3">
                <div className="flex flex-wrap items-baseline justify-between gap-2">
                  <span className="min-w-0 truncate font-medium">{c.name}</span>
                  <span className="flex items-center gap-2 text-sm">
                    {OFF_STATUS[c.status]}
                    {c.status === "failed" && (
                      <Button size="sm" variant="outline" onClick={() => retry(c.id)} disabled={!!busy}>
                        Retry
                      </Button>
                    )}
                  </span>
                </div>
                <span className="text-sm text-muted-foreground tabular-nums">
                  {c.barcode} · {formatStamp(c.updated)}
                </span>
                {c.error && <span className="text-sm break-words text-muted-foreground">{c.error}</span>}
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}

function TimeZone({ state, reload }: { state: State; reload: () => void }) {
  const { busy, error, message, run } = useAction(reload)
  const zones = Intl.supportedValuesOf("timeZone")
  if (!zones.includes(state.timeZone)) zones.unshift(state.timeZone)
  return (
    <Card>
      <CardHeader>
        <CardTitle>Time zone</CardTitle>
        <CardDescription>Days start and end at midnight here.</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        <NativeSelect
          aria-label="Time zone"
          value={state.timeZone}
          disabled={!!busy}
          onChange={(e) =>
            run("save", async () => {
              await api("/settings/timezone", "PUT", { timeZone: e.target.value })
              return "Saved."
            })
          }
        >
          {zones.map((z) => (
            <NativeSelectOption key={z} value={z}>
              {z}
            </NativeSelectOption>
          ))}
        </NativeSelect>
        <Outcome error={error} message={message} />
      </CardContent>
    </Card>
  )
}

const PROVIDERS = { openwearables: "Open Wearables", hevy: "Hevy" }

function SyncStatus({ state, reload }: { state: State; reload: () => void }) {
  const { busy, error, message, run } = useAction(reload)
  const sync = (full: boolean) => run("sync", async () => void (await api("/sync", "POST", { full })))
  if (!state.openwearables && !state.hevy) {
    return <Nothing title="Nothing to sync" text="Connect a source first." />
  }
  return (
    <Card>
      <CardHeader>
        <CardTitle>Sync</CardTitle>
        <CardDescription>
          Runs every 15 minutes and re-reads the last 7 days (heart rate: the days that changed). Re-read all history if older data arrived late.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => sync(false)} disabled={state.syncing || !!busy}>
            {state.syncing ? <Spinner data-icon="inline-start" /> : <RefreshCwIcon data-icon="inline-start" />}
            {state.syncing ? "Syncing" : "Sync now"}
          </Button>
          <Button variant="outline" onClick={() => sync(true)} disabled={state.syncing || !!busy}>
            Re-read all history
          </Button>
        </div>
        <Outcome error={error} message={message} />
        <ul className="flex flex-col divide-y">
          {state.sync.map((row) => (
            <li key={`${row.type} ${row.provider}`} className="flex flex-col gap-1 py-3">
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <span className="font-medium">
                  {TITLES[row.type]} <span className="font-normal text-muted-foreground">from {PROVIDERS[row.provider]}</span>
                </span>
                <span className="text-sm tabular-nums">{row.count.toLocaleString()} records</span>
              </div>
              <span className="text-sm text-muted-foreground">
                {row.lastSuccess ? `Last success ${formatStamp(row.lastSuccess)}` : "Not synced yet"}
              </span>
              {row.lastError && <span className="text-sm break-words text-destructive">Last error: {row.lastError}</span>}
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  )
}

function Sources({ state, reload }: { state: State; reload: () => void }) {
  const { busy, error, message, run } = useAction(reload)
  const [type, setType] = useState<DataType>("weight")
  if (!state.sources.length) {
    return <Nothing title="No sources yet" text="Sources appear after the first sync." />
  }
  return (
    <div className="flex flex-col gap-4">
      <Outcome error={error} message={message} />
      <Card>
        <CardHeader>
          <CardTitle>Priority</CardTitle>
          <CardDescription>Drag to reorder. Each day's value comes from the highest source that has data. Sources are never added together.</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          <NativeSelect aria-label="Data type" value={type} onChange={(e) => setType(e.target.value as DataType)}>
            {TYPES.map((t) => (
              <NativeSelectOption key={t} value={t}>
                {TITLES[t]}
              </NativeSelectOption>
            ))}
          </NativeSelect>
          <PriorityList key={type} type={type} sources={state.preferences[type]} onChange={reload} />
        </CardContent>
      </Card>
      <Card>
        <CardHeader>
          <CardTitle>All sources</CardTitle>
          <CardDescription>Switching one off hides it everywhere and keeps the choices above.</CardDescription>
        </CardHeader>
        <CardContent>
          <ul className="flex flex-col divide-y">
            {state.sources.map((s) => (
              <li key={s.id} className="flex items-center gap-2 py-3">
                <Dot index={s.color} />
                <span className="min-w-0 flex-1 truncate">{s.name}</span>
                <Switch
                  aria-label={`Use ${s.name}`}
                  checked={s.globalEnabled}
                  disabled={!!busy}
                  onCheckedChange={(globalEnabled) =>
                    run("save", async () => void (await api(`/sources/${s.id}`, "PUT", { globalEnabled })))
                  }
                />
              </li>
            ))}
          </ul>
        </CardContent>
      </Card>
    </div>
  )
}

export function Settings({ state, error, reload }: { state?: State; error?: string; reload: () => void }) {
  const [params, setParams] = useSearchParams()
  return (
    <div className="mx-auto flex w-full max-w-2xl flex-col gap-4">
      <div className="flex items-center gap-2">
        <Button asChild variant="ghost" size="icon" aria-label="Back to home">
          <Link to="/">
            <ArrowLeftIcon />
          </Link>
        </Button>
        <h1 className="text-xl font-semibold">Settings</h1>
      </div>
      {error && <ErrorAlert message={error} retry={reload} />}
      {!state && !error && <Skeleton className="h-80" />}
      {state && (
        <Tabs value={params.get("tab") ?? "connections"} onValueChange={(tab) => setParams({ tab }, { replace: true })}>
          <TabsList className="w-full">
            <TabsTrigger value="connections">Connections</TabsTrigger>
            <TabsTrigger value="sources">Sources</TabsTrigger>
            <TabsTrigger value="sync">Sync</TabsTrigger>
            <TabsTrigger value="ai">AI assistants</TabsTrigger>
          </TabsList>
          <TabsContent value="connections" className="flex flex-col gap-4">
            <OpenWearables state={state} reload={reload} />
            <Hevy state={state} reload={reload} />
            <OpenFoodFacts state={state} reload={reload} />
            <TimeZone state={state} reload={reload} />
          </TabsContent>
          <TabsContent value="sources">
            <Sources state={state} reload={reload} />
          </TabsContent>
          <TabsContent value="sync">
            <SyncStatus state={state} reload={reload} />
          </TabsContent>
          <TabsContent value="ai" className="flex flex-col gap-4">
            <AiAssistants />
          </TabsContent>
        </Tabs>
      )}
    </div>
  )
}
