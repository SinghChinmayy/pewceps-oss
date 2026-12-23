import { ArrowLeftIcon, ChevronDownIcon } from "lucide-react"
import { useState } from "react"
import { Link, useSearchParams } from "react-router"
import { MainChart, SourceChart } from "@/components/charts"
import { Dot, ErrorAlert, Nothing } from "@/components/common"
import { PriorityButton } from "@/components/priority"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Skeleton } from "@/components/ui/skeleton"
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group"
import { useApi, type DataType, type TypeData } from "@/lib/api"
import { metricName, metricUnit, TITLES } from "@/lib/format"
import { Records } from "@/pages/Records"

const RANGES = [
  ["30d", "30d"],
  ["90d", "90d"],
  ["1y", "1y"],
  ["all", "All"],
]

const UNITS: Record<DataType, string> = {
  weight: "kg",
  steps: "Steps per day",
  sleep: "Hours asleep per night",
  workouts: "Sessions per week",
  measurements: "",
  heart_rate: "bpm",
}

/** embedded: shown under a page that has its own heading (Workouts → History). */
export function TypePage({ type, embedded = false }: { type: DataType; embedded?: boolean }) {
  const [params, setParams] = useSearchParams()
  const range = params.get("range") ?? "90d"
  const metric = params.get("metric") ?? ""
  const [hidden, setHidden] = useState<number[]>([])
  const { data, error, loading, reload } = useApi<TypeData>(
    `/data/${type}?range=${range}&metric=${encodeURIComponent(metric)}`,
    60_000,
  )
  const set = (key: string, value: string) =>
    setParams(
      (p) => {
        p.set(key, value)
        return p
      },
      { replace: true },
    )

  const on = data?.sources.filter((s) => s.on) ?? []
  const withPoints = on.filter((s) => data!.points.some((p) => p.sourceId === s.id && (type !== "workouts" || p.value > 0)))
  const shown = withPoints.filter((s) => !hidden.includes(s.id))
  const unit = data?.type === "measurements" && data.metric ? `${metricName(data.metric)} (${metricUnit(data.metric)})` : UNITS[type]

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        {!embedded && (
          <div className="flex items-center gap-2">
            <Button asChild variant="ghost" size="icon" aria-label="Back to home">
              <Link to="/">
                <ArrowLeftIcon />
              </Link>
            </Button>
            <h1 className="text-xl font-semibold">{TITLES[type]}</h1>
          </div>
        )}
        <div className="flex flex-wrap items-center gap-2">
          {data && data.metrics.length > 0 && (
            <NativeSelect aria-label="Body measurement" value={data.metric ?? ""} onChange={(e) => set("metric", e.target.value)}>
              {data.metrics.map((m) => (
                <NativeSelectOption key={m} value={m}>
                  {metricName(m)}
                </NativeSelectOption>
              ))}
            </NativeSelect>
          )}
          <ToggleGroup type="single" variant="outline" spacing={0} value={range} onValueChange={(v) => v && set("range", v)}>
            {RANGES.map(([value, label]) => (
              <ToggleGroupItem key={value} value={value}>
                {label}
              </ToggleGroupItem>
            ))}
          </ToggleGroup>
          {data && data.sources.length > 0 && <PriorityButton type={type} sources={data.sources} onChange={reload} />}
        </div>
      </div>

      {error && <ErrorAlert message={error} retry={reload} />}
      {loading && <Skeleton className="h-80" />}

      {data && data.sources.length === 0 && (
        <Nothing title="No data yet" text="Data appears here after a connected source has been synced.">
          <Button asChild variant="outline">
            <Link to="/settings">Open settings</Link>
          </Button>
        </Nothing>
      )}
      {data && data.sources.length > 0 && withPoints.length === 0 && (
        <Nothing
          title="Nothing to show"
          text={on.length === 0 ? "All sources are switched off in settings." : "No data in this range. Try a longer one."}
        />
      )}

      {data && withPoints.length > 0 && (
        <>
          <Card>
            <CardHeader>
              <CardTitle>All sources</CardTitle>
              <CardDescription>{unit}</CardDescription>
            </CardHeader>
            <CardContent className="flex flex-col gap-3">
              <MainChart {...data} sources={shown} />
              <div className="flex flex-wrap gap-2">
                {withPoints.map((s) => (
                  <Button
                    key={s.id}
                    variant={hidden.includes(s.id) ? "ghost" : "secondary"}
                    size="sm"
                    aria-pressed={!hidden.includes(s.id)}
                    onClick={() => setHidden((h) => (h.includes(s.id) ? h.filter((i) => i !== s.id) : [...h, s.id]))}
                  >
                    <Dot index={s.color} />
                    {s.name}
                  </Button>
                ))}
              </div>
            </CardContent>
          </Card>
          {withPoints.map((s) => (
            <Card key={s.id} size="sm">
              <CardHeader>
                <CardTitle className="flex items-center gap-2">
                  <Dot index={s.color} />
                  {s.name}
                </CardTitle>
              </CardHeader>
              <CardContent>
                <SourceChart {...data} source={s} />
              </CardContent>
            </Card>
          ))}
        </>
      )}

      {data && data.sources.length > 0 && (
        <Collapsible className="flex flex-col gap-3">
          <CollapsibleTrigger asChild>
            <Button variant="outline" className="group justify-between">
              Records and sources
              <ChevronDownIcon data-icon="inline-end" className="group-data-[state=open]:rotate-180" />
            </Button>
          </CollapsibleTrigger>
          <CollapsibleContent>
            <Records data={data} />
          </CollapsibleContent>
        </Collapsible>
      )}
    </div>
  )
}
