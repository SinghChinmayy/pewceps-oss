import { Bar, BarChart, CartesianGrid, Line, LineChart, XAxis, YAxis } from "recharts"
import { ChartContainer, ChartTooltip, ChartTooltipContent, type ChartConfig } from "@/components/ui/chart"
import type { DataType, Point, RankedSource } from "@/lib/api"
import { color, days, formatDay, formatMonth, formatValue } from "@/lib/format"

const isLong = (from: string, to: string) => Date.parse(to) - Date.parse(from) > 370 * 86_400_000

interface Props {
  type: DataType
  metric: string | null
  from: string
  to: string
  points: Point[]
  sources: RankedSource[]
}

/** One row per day (per week for workouts), so gaps in the data stay visible on the axis. */
function rows(type: DataType, from: string, to: string, points: Point[]) {
  const byDay = new Map<string, Record<string, number | string>>(
    days(from, to, type === "workouts" ? 7 : 1).map((day) => [day, { day }]),
  )
  for (const p of points) {
    const row = byDay.get(p.day)
    if (row) row[`s${p.sourceId}`] = p.value
  }
  return [...byDay.values()]
}

const axes = (type: DataType, longRange: boolean) => (
  <>
    <CartesianGrid vertical={false} />
    <XAxis
      dataKey="day"
      tickLine={false}
      axisLine={false}
      tickMargin={8}
      minTickGap={32}
      tickFormatter={(d: string) => (longRange ? formatMonth(d) : formatDay(d, false))}
    />
    <YAxis
      width={40}
      tickLine={false}
      axisLine={false}
      allowDecimals={type !== "workouts" && type !== "steps"}
      // Weight and body measurements move in a narrow band, so zero would flatten them.
      domain={
        type === "weight" || type === "measurements"
          ? [(min: number) => Math.floor(min - 0.5), (max: number) => Math.ceil(max + 0.5)]
          : [0, "auto"]
      }
      tickFormatter={(v: number) =>
        v.toLocaleString(undefined, { notation: v >= 10000 ? "compact" : "standard", maximumFractionDigits: 1 })
      }
    />
  </>
)

function tooltip(type: DataType, metric: string | null, config: ChartConfig) {
  return (
    <ChartTooltip
      content={
        <ChartTooltipContent
          labelFormatter={(_, payload) => {
            const day = payload?.[0]?.payload?.day as string | undefined
            return day ? `${type === "workouts" ? "Week of " : ""}${formatDay(day)}` : ""
          }}
          formatter={(value, name) => (
            <div className="flex w-full justify-between gap-3">
              <span className="text-muted-foreground">{config[String(name)]?.label}</span>
              <span className="font-medium tabular-nums">
                {type !== "workouts"
                  ? formatValue(type, Number(value), metric)
                  : Number(value).toLocaleString()}
              </span>
            </div>
          )}
        />
      }
    />
  )
}

export function MainChart({ type, metric, from, to, points, sources }: Props) {
  const config: ChartConfig = Object.fromEntries(sources.map((s) => [`s${s.id}`, { label: s.name, color: color(s.color) }]))
  const data = rows(type, from, to, points)
  return (
    <ChartContainer config={config} className="aspect-auto h-64 w-full">
      <LineChart accessibilityLayer data={data}>
        {axes(type, isLong(from, to))}
        {tooltip(type, metric, config)}
        {sources.map((s) => (
          <Line
            key={s.id}
            dataKey={`s${s.id}`}
            stroke={`var(--color-s${s.id})`}
            strokeWidth={2}
            // Dots keep isolated readings visible; dense series do without.
            dot={points.filter((p) => p.sourceId === s.id).length <= 60 ? { r: 2.5, fill: `var(--color-s${s.id})` } : false}
            connectNulls
            isAnimationActive={false}
          />
        ))}
      </LineChart>
    </ChartContainer>
  )
}

const STAGES = [
  { key: "deep", label: "Deep", opacity: 1 },
  { key: "rem", label: "REM", opacity: 0.7 },
  { key: "light", label: "Light", opacity: 0.45 },
  { key: "other", label: "Asleep", opacity: 0.25 },
] as const

export function SourceChart({ type, metric, from, to, points, source }: Omit<Props, "sources"> & { source: RankedSource }) {
  const own = points.filter((p) => p.sourceId === source.id)
  const staged = type === "sleep" && own.some((p) => p.deep != null || p.rem != null || p.light != null)

  if (staged) {
    const config: ChartConfig = Object.fromEntries(STAGES.map((s) => [s.key, { label: s.label, color: color(source.color) }]))
    const byDay = new Map(own.map((p) => [p.day, p]))
    const data = days(from, to).map((day) => {
      const p = byDay.get(day)
      if (!p) return { day }
      const known = (p.deep ?? 0) + (p.rem ?? 0) + (p.light ?? 0)
      return { day, deep: p.deep, rem: p.rem, light: p.light, other: Math.max(0, p.value - known) || null }
    })
    return (
      <div className="flex flex-col gap-2">
        <ChartContainer config={config} className="aspect-auto h-40 w-full">
          <BarChart accessibilityLayer data={data}>
            {axes(type, isLong(from, to))}
            {tooltip(type, metric, config)}
            {STAGES.map((s) => (
              <Bar key={s.key} dataKey={s.key} stackId="sleep" fill={color(source.color)} fillOpacity={s.opacity} isAnimationActive={false} />
            ))}
          </BarChart>
        </ChartContainer>
        <div className="flex flex-wrap gap-3 text-xs text-muted-foreground">
          {STAGES.map((s) => (
            <span key={s.key} className="flex items-center gap-1.5">
              <span className="size-2 rounded-sm" style={{ background: color(source.color), opacity: s.opacity }} />
              {s.label}
            </span>
          ))}
        </div>
      </div>
    )
  }

  const key = `s${source.id}`
  const config: ChartConfig = { [key]: { label: source.name, color: color(source.color) } }
  const data = rows(type, from, to, own)
  const line = type === "weight" || type === "measurements"
  return (
    <ChartContainer config={config} className="aspect-auto h-40 w-full">
      {line ? (
        <LineChart accessibilityLayer data={data}>
          {axes(type, isLong(from, to))}
          {tooltip(type, metric, config)}
          <Line
            dataKey={key}
            stroke={`var(--color-${key})`}
            strokeWidth={2}
            dot={own.length <= 60 ? { r: 2.5, fill: `var(--color-${key})` } : false}
            connectNulls
            isAnimationActive={false}
          />
        </LineChart>
      ) : (
        <BarChart accessibilityLayer data={data}>
          {axes(type, isLong(from, to))}
          {tooltip(type, metric, config)}
          <Bar dataKey={key} fill={`var(--color-${key})`} radius={2} isAnimationActive={false} />
        </BarChart>
      )}
    </ChartContainer>
  )
}
