import { CircleDashedIcon, MinusIcon, TrendingDownIcon, TrendingUpIcon } from "lucide-react"
import { useEffect, useId } from "react"
import { Outcome, useAction } from "@/components/actions"
import { ErrorAlert } from "@/components/common"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { Skeleton } from "@/components/ui/skeleton"
import { api, useApi, type Recovery, type RecoveryPart } from "@/lib/api"

/** The score in words. Never colour alone: the words are always there. */
const LEVELS = { low: "Low for you", normal: "Normal for you", high: "High for you" }

/** What each part did to the score, as an icon and words. */
const EFFECTS = {
  lower: { label: "Lowers it", icon: TrendingDownIcon },
  usual: { label: "As usual", icon: MinusIcon },
  higher: { label: "Raises it", icon: TrendingUpIcon },
  none: { label: "No data", icon: CircleDashedIcon },
}

function Part({ part }: { part: RecoveryPart }) {
  const effect = EFFECTS[part.effect ?? "none"]
  return (
    <li className="flex flex-col gap-1">
      <div className="flex flex-wrap items-center justify-between gap-x-2 gap-y-1">
        <span className="min-w-0 font-medium">{part.label}</span>
        <Badge variant="outline">
          <effect.icon />
          {effect.label}
        </Badge>
      </div>
      <p className="break-words text-muted-foreground">{part.text}</p>
    </li>
  )
}

/**
 * A 0 to 100 score for today from last night's sleep, last night's heart rate and recent lifting, each against the
 * person's own usual, with what moved it. When it is low and a workout can be done today, it asks once whether to make
 * today's workout easier. Nothing changes without a yes, and a yes covers today only.
 */
export function RecoveryCard({ tick, onAnswered }: { tick: number; onAnswered: () => void }) {
  const { data, error, reload } = useApi<Recovery>("/workouts/recovery", 300_000)
  const action = useAction(reload)
  const questionId = useId()
  // The week changed (a new plan, a choice after pain): the question may be gone.
  useEffect(() => {
    if (tick) reload()
  }, [tick, reload])

  if (error && !data) return <ErrorAlert message={error} retry={reload} />
  if (!data) return <Skeleton className="h-32" />
  const { question, answer } = data
  const busy = !!action.busy
  const send = (name: string, path: string, body: object) =>
    action.run(name, async () => {
      await api(path, "POST", body)
      onAnswered()
    })

  return (
    <Card size="sm" role="region" aria-label="Recovery">
      <CardHeader>
        <CardTitle>Recovery</CardTitle>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        {data.score === null ? (
          <p className="text-sm">Not enough data for a score today.</p>
        ) : (
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span className="text-2xl font-semibold tabular-nums">{`${data.score} of 100`}</span>
            <Badge variant="secondary">{LEVELS[data.level!]}</Badge>
          </div>
        )}
        <div className="flex flex-col gap-2 text-sm">
          <h3 className="font-medium">What moved it</h3>
          <ul aria-label="What moved it" className="flex flex-col gap-3">
            {data.parts.map((part) => (
              <Part key={part.id} part={part} />
            ))}
          </ul>
        </div>
        {error && <ErrorAlert message={error} retry={reload} />}
        <Outcome error={action.error} message={action.message} />
        <div aria-live="polite" className="flex flex-col gap-2 text-sm">
          {question && (
            <div role="group" aria-labelledby={questionId} className="flex flex-col gap-2 rounded-lg border bg-muted/40 p-3">
              <p id={questionId}>{`Your recovery looks low today. Make ${question.name} easier? That means ${question.easierWeek ? "" : "about a third fewer sets and "}slightly lighter weights, today only.`}</p>
              <div className="flex flex-wrap gap-2">
                <Button size="sm" disabled={busy} onClick={() => send("easier", "/workouts/recovery/answer", { day: data.day, version: question.version, index: question.index, choice: "easier" })}>
                  Make today easier
                </Button>
                <Button size="sm" variant="outline" disabled={busy} onClick={() => send("keep", "/workouts/recovery/answer", { day: data.day, version: question.version, index: question.index, choice: "keep" })}>
                  Keep it as planned
                </Button>
              </div>
            </div>
          )}
          {answer && (
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span>{answer.choice === "easier" ? "Today's workout is easier." : "You kept today as planned."}</span>
              {answer.canUndo && (
                <Button size="sm" variant="outline" disabled={busy} aria-label="Undo today's answer" onClick={() => send("undo", "/workouts/recovery/undo", { day: data.day })}>
                  Undo
                </Button>
              )}
            </div>
          )}
        </div>
        <p className="text-xs text-muted-foreground">An estimate from your own numbers, not medical advice.</p>
      </CardContent>
    </Card>
  )
}
