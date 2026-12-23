import { useEffect, useState } from "react"
import { Link } from "react-router"
import { Outcome, useAction } from "@/components/actions"
import { ErrorAlert } from "@/components/common"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog"
import { Skeleton } from "@/components/ui/skeleton"
import { api, useApi, type HevyRoutine, type RoutineState } from "@/lib/api"
import { formatStamp } from "@/lib/format"

/** What turning it on does, word for word; the server's own rules are in workouts/routine-push.ts. */
const WHAT_HAPPENS =
  "Pewceps will create one routine in your Hevy account called 'Pewceps: next workout' and keep it up to date. It never changes your other routines. Hevy does not let apps delete routines, so if you turn this off you can delete it in Hevy."

/** The button that answers each problem, and the request behind it. */
const FIXES: Partial<Record<RoutineState, { label: string; path: string }[]>> = {
  edited: [{ label: "Replace it", path: "replace" }],
  deleted: [{ label: "Create it again", path: "recreate" }],
  unclear: [
    { label: "Check again", path: "retry" },
    { label: "Create it", path: "recreate" },
  ],
  failed: [{ label: "Try again", path: "retry" }],
}

function Preview({ lines }: { lines: string[] }) {
  return (
    <ul aria-label="What is sent" className="flex list-disc flex-col gap-1 pl-5 text-sm text-muted-foreground">
      {lines.map((line, i) => (
        <li key={i} className="break-words">
          {line}
        </li>
      ))}
    </ul>
  )
}

/** Keeps the next workout in Hevy as one routine. Off until the person turns it on here. */
export function HevyRoutineCard({ tick }: { tick: number }) {
  const { data, error, reload } = useApi<HevyRoutine>("/workouts/hevy-routine", 30_000)
  const action = useAction(reload)
  const [asking, setAsking] = useState(false)
  // A choice made elsewhere on the page can change the next workout.
  useEffect(() => {
    if (tick) reload()
  }, [tick, reload])

  // Every button is one request about the routine, and only one at a time.
  const send = (name: string, then?: () => void) =>
    action.run(name, async () => {
      await api(`/workouts/hevy-routine/${name}`, "POST")
      then?.()
    })
  const busy = !!action.busy

  if (error) return <ErrorAlert message={error} retry={reload} />
  if (!data) return <Skeleton className="h-24" />
  const fixes = FIXES[data.state] ?? []

  return (
    <>
      <Card size="sm" role="region" aria-label="Send to Hevy">
        <CardHeader>
          <CardTitle>Send to Hevy</CardTitle>
          <CardDescription>
            {data.enabled
              ? data.state === "ok"
                ? `Sent to Hevy ${formatStamp(data.sentAt!)}`
                : data.state === "idle"
                  ? "Turned on. The routine is sent at the next sync."
                  : "The routine in Hevy needs your attention."
              : "Keep your next workout in Hevy as one routine, ready to start in the app."}
          </CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          {data.error && data.enabled && (
            <Alert variant={data.state === "failed" ? "destructive" : "default"}>
              <AlertDescription>{data.error}</AlertDescription>
            </Alert>
          )}
          {data.preview.length > 0 ? <Preview lines={data.preview} /> : <p className="text-sm text-muted-foreground">There is no workout to send right now.</p>}
          {data.skipped.length > 0 && <p className="text-sm text-muted-foreground">{`Not included, because they are not Hevy exercises: ${data.skipped.join(", ")}.`}</p>}
          {!data.enabled && data.hasRoutine && <p className="text-sm text-muted-foreground">The routine is still in your Hevy. You can delete it there.</p>}
          {!data.enabled && !data.hasKey && (
            <p className="text-sm">
              Connect Hevy in <Link to="/settings" className="underline">Settings</Link> to send your next workout there.
            </p>
          )}
          {!asking && <Outcome error={action.error} message={action.message} />}
          <div className="flex flex-wrap gap-2">
            {!data.enabled && (
              <Button size="sm" disabled={busy || !data.hasKey} onClick={() => setAsking(true)}>
                Turn on
              </Button>
            )}
            {data.enabled &&
              fixes.map((fix) => (
                <Button key={fix.path} size="sm" disabled={busy} onClick={() => send(fix.path)}>
                  {fix.label}
                </Button>
              ))}
            {data.enabled && (
              <Button size="sm" variant="outline" disabled={busy} onClick={() => send("disable")}>
                Turn off
              </Button>
            )}
          </div>
        </CardContent>
      </Card>
      {asking && (
        <Dialog open onOpenChange={(open) => !open && !busy && setAsking(false)}>
          <DialogContent>
            <DialogHeader>
              <DialogTitle>Send your next workout to Hevy?</DialogTitle>
              <DialogDescription>{WHAT_HAPPENS}</DialogDescription>
            </DialogHeader>
            <Outcome error={action.error} message="" />
            <DialogFooter>
              <Button variant="outline" disabled={busy} onClick={() => setAsking(false)}>
                Cancel
              </Button>
              <Button disabled={busy} onClick={() => send("enable", () => setAsking(false))}>
                Turn on
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
    </>
  )
}
