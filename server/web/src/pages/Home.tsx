import { Link } from "react-router"
import { Line, LineChart, YAxis } from "recharts"
import { ErrorAlert, Nothing, SourceBadge } from "@/components/common"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { ChartContainer } from "@/components/ui/chart"
import { Skeleton } from "@/components/ui/skeleton"
import { useApi, type HomeData, type State } from "@/lib/api"
import { color, duration, formatDay, formatValue, metricName, pathOf, TITLES } from "@/lib/format"

function CardBody({ card }: { card: HomeData["cards"][number] }) {
  const { latest, trend, type } = card
  if (!latest) {
    return <CardDescription>{card.hasData ? "All sources are switched off" : "No data yet"}</CardDescription>
  }
  const value =
    type === "workouts"
      ? latest.title
      : latest.value === null
        ? "—"
        : formatValue(type, latest.value, latest.metric)
  const note = [
    type === "measurements" && latest.metric ? metricName(latest.metric) : null,
    type === "heart_rate" ? "Daily average" : null,
    type === "workouts" && latest.value !== null ? duration(latest.value) : null,
    formatDay(latest.day),
  ]
    .filter(Boolean)
    .join(" · ")
  return (
    <>
      <div className="flex min-w-0 flex-col gap-1">
        <span className="truncate text-2xl font-semibold tabular-nums">{value}</span>
        <CardDescription>{note}</CardDescription>
      </div>
      <div className="flex items-end justify-between gap-3">
        <SourceBadge source={latest.source} />
        {trend.length > 1 && (
          <ChartContainer
            config={{ value: { label: TITLES[type], color: color(latest.source.color) } }}
            className="aspect-auto h-10 w-28 shrink-0"
            initialDimension={{ width: 112, height: 40 }}
          >
            <LineChart data={trend} margin={{ top: 2, bottom: 2, left: 2, right: 2 }}>
              <YAxis hide domain={["dataMin", "dataMax"]} />
              <Line dataKey="value" stroke="var(--color-value)" strokeWidth={1.5} dot={false} isAnimationActive={false} />
            </LineChart>
          </ChartContainer>
        )}
      </div>
    </>
  )
}

export function Home({ state }: { state?: State }) {
  const { data, error, loading, reload } = useApi<HomeData>("/home", 30_000)
  const unconnected = state && !state.openwearables && !state.hevy
  const empty = data && data.cards.every((c) => !c.hasData)

  if (loading) {
    return (
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {[0, 1, 2, 3, 4, 5].map((i) => (
          <Skeleton key={i} className="h-40" />
        ))}
      </div>
    )
  }
  return (
    <div className="flex flex-col gap-4">
      {error && <ErrorAlert message={error} retry={reload} />}
      {unconnected && empty ? (
        <Nothing title="Nothing connected yet" text="Connect Open Wearables and Hevy to start collecting data.">
          <Button asChild>
            <Link to="/settings">Open settings</Link>
          </Button>
        </Nothing>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {data?.cards.map((card) => (
            <Link key={card.type} to={pathOf(card.type)} className="rounded-xl outline-offset-2">
              <Card className="h-full transition-colors hover:bg-muted/50">
                <CardHeader>
                  <CardTitle>{TITLES[card.type]}</CardTitle>
                </CardHeader>
                <CardContent className="flex flex-1 flex-col justify-between gap-3">
                  <CardBody card={card} />
                </CardContent>
              </Card>
            </Link>
          ))}
        </div>
      )}
    </div>
  )
}
