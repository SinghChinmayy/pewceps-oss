import { ArrowLeftIcon, ChevronLeftIcon, ChevronRightIcon } from "lucide-react"
import { useMemo, useState } from "react"
import { Link, useSearchParams } from "react-router"
import { CartesianGrid, Line, LineChart, XAxis, YAxis } from "recharts"
import { Dot, ErrorAlert, Nothing } from "@/components/common"
import { PriorityButton } from "@/components/priority"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { ChartContainer, ChartTooltip, ChartTooltipContent, type ChartConfig } from "@/components/ui/chart"
import { Input } from "@/components/ui/input"
import { Skeleton } from "@/components/ui/skeleton"
import { useApi, type HeartDay } from "@/lib/api"
import { color, formatDay, formatTime } from "@/lib/format"

const HOUR = 3_600_000

const shift = (day: string, by: number) => {
  const d = new Date(`${day}T00:00:00Z`)
  d.setUTCDate(d.getUTCDate() + by)
  return d.toISOString().slice(0, 10)
}

type ChartRow = { t: number } & Record<string, number>

function DayChart({ data, sources, className = "h-64" }: { data: HeartDay; sources: HeartDay["sources"]; className?: string }) {
  const config: ChartConfig = Object.fromEntries(sources.map((s) => [`s${s.id}`, { label: s.name, color: color(s.color) }]))
  // One row per minute of the day, so time without readings stays a gap.
  const rows = useMemo(() => {
    const out: ChartRow[] = []
    for (let t = data.start; t < data.end; t += data.bucketMs) out.push({ t })
    for (const p of data.points) {
      const row = out[Math.round((p.t - data.start) / data.bucketMs)]
      if (!row) continue
      row[`s${p.sourceId}`] = p.avg
      row[`min${p.sourceId}`] = p.min
      row[`max${p.sourceId}`] = p.max
    }
    return out
  }, [data])
  const ticks = []
  for (let t = data.start; t <= data.end; t += 4 * HOUR) ticks.push(t)

  return (
    <ChartContainer config={config} className={`aspect-auto w-full ${className}`}>
      <LineChart accessibilityLayer data={rows}>
        <CartesianGrid vertical={false} />
        <XAxis
          dataKey="t"
          type="number"
          domain={[data.start, data.end]}
          ticks={ticks}
          tickLine={false}
          axisLine={false}
          tickMargin={8}
          minTickGap={16}
          tickFormatter={(t: number) => formatTime(new Date(t).toISOString(), data.timeZone)}
        />
        <YAxis
          width={32}
          tickLine={false}
          axisLine={false}
          allowDecimals={false}
          domain={[(min: number) => Math.floor(min / 10) * 10, (max: number) => Math.ceil(max / 10) * 10]}
        />
        <ChartTooltip
          content={
            <ChartTooltipContent
              labelFormatter={(_, payload) => {
                const t = payload?.[0]?.payload?.t as number | undefined
                return t === undefined ? "" : formatTime(new Date(t).toISOString(), data.timeZone)
              }}
              formatter={(value, name, item) => {
                const id = String(name).slice(1)
                const row = item.payload as ChartRow
                return (
                  <div className="flex w-full justify-between gap-3">
                    <span className="text-muted-foreground">{config[String(name)]?.label}</span>
                    <span className="font-medium tabular-nums">
                      {Number(value)} bpm ({row[`min${id}`]}–{row[`max${id}`]})
                    </span>
                  </div>
                )
              }}
            />
          }
        />
        {/* Highest priority is drawn last, so it stays visible where sources agree. */}
        {[...sources].reverse().map((s) => (
          <Line
            key={s.id}
            dataKey={`s${s.id}`}
            stroke={`var(--color-s${s.id})`}
            strokeWidth={1.5}
            // Only a minute with empty neighbours needs a dot; a line cannot show it.
            dot={({ key, cx, cy, index }) => {
              const alone = rows[index]?.[`s${s.id}`] !== undefined &&
                rows[index - 1]?.[`s${s.id}`] === undefined && rows[index + 1]?.[`s${s.id}`] === undefined
              return alone && cx != null && cy != null ? <circle key={key} cx={cx} cy={cy} r={1.5} fill={color(s.color)} /> : <g key={key} />
            }}
            isAnimationActive={false}
          />
        ))}
      </LineChart>
    </ChartContainer>
  )
}

export function HeartRate() {
  const [params, setParams] = useSearchParams()
  const picked = params.get("day") ?? ""
  const { data, error, loading, reload } = useApi<HeartDay>(`/heart-rate${picked ? `?day=${encodeURIComponent(picked)}` : ""}`, 60_000)
  const day = data?.day ?? picked
  const go = (next: string) => setParams(next ? { day: next } : {}, { replace: true })
  const [hidden, setHidden] = useState<number[]>([])
  const withPoints = data?.sources.filter((s) => s.on && s.stats) ?? []
  const shown = withPoints.filter((s) => !hidden.includes(s.id))

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Button asChild variant="ghost" size="icon" aria-label="Back to home">
            <Link to="/">
              <ArrowLeftIcon />
            </Link>
          </Button>
          <h1 className="text-xl font-semibold">Heart rate</h1>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="outline"
            size="icon"
            aria-label="Previous day"
            disabled={!day || !data?.first || day <= data.first}
            onClick={() => go(shift(day, -1))}
          >
            <ChevronLeftIcon />
          </Button>
          <Input
            type="date"
            aria-label="Day"
            className="w-40"
            value={day}
            min={data?.first ?? undefined}
            max={data?.today}
            onChange={(e) => go(e.target.value)}
          />
          <Button
            variant="outline"
            size="icon"
            aria-label="Next day"
            disabled={!day || !data || day >= data.today}
            onClick={() => go(shift(day, 1))}
          >
            <ChevronRightIcon />
          </Button>
          {data && data.sources.length > 0 && <PriorityButton type="heart_rate" sources={data.sources} onChange={reload} />}
        </div>
      </div>

      {error && <ErrorAlert message={error} retry={reload} />}
      {loading && <Skeleton className="h-96" />}

      {data && data.sources.length === 0 && (
        <Nothing
          title="No heart rate yet"
          text="It appears after Open Wearables has been synced. A long history is imported newest day first and takes a while."
        >
          <Button asChild variant="outline">
            <Link to="/settings?tab=sync">Open settings</Link>
          </Button>
        </Nothing>
      )}
      {data && data.sources.length > 0 && withPoints.length === 0 && (
        <Nothing
          title={`No heart rate on ${formatDay(data.day)}`}
          text={data.sources.every((s) => !s.on) ? "All sources are switched off." : "No source that is switched on has readings for this day."}
        >
          {picked && (
            <Button variant="outline" onClick={() => go("")}>
              Show the latest day
            </Button>
          )}
        </Nothing>
      )}

      {data && withPoints.length > 0 && (
        <>
          <Card>
            <CardHeader>
              <CardTitle>All sources</CardTitle>
              <CardDescription>bpm, {formatDay(data.day)}</CardDescription>
            </CardHeader>
            <CardContent className="flex flex-col gap-3">
              <DayChart data={data} sources={shown} />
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
                <CardDescription className="tabular-nums">
                  Min {s.stats!.min} · Average {s.stats!.avg} · Max {s.stats!.max}
                </CardDescription>
              </CardHeader>
              <CardContent>
                <DayChart data={data} sources={[s]} className="h-40" />
              </CardContent>
            </Card>
          ))}
        </>
      )}
    </div>
  )
}
