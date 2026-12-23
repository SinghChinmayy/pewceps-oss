import { useState } from "react"
import { Dot, ErrorAlert } from "@/components/common"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog"
import { Skeleton } from "@/components/ui/skeleton"
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table"
import { useApi, type DataType, type Row, type TypeData, type WorkoutDetail } from "@/lib/api"
import { duration, formatDay, formatStamp, formatTime, formatValue, metricName, withUnit } from "@/lib/format"

const PAGE = 50

function cell(type: DataType, row: Row, timeZone: string) {
  if (type === "measurements") {
    return Object.entries(row.metrics ?? {})
      .map(([k, v]) => `${metricName(k)} ${withUnit(v, k)}`)
      .join(", ")
  }
  if (type === "workouts") {
    return [
      row.durationS != null && duration(row.durationS),
      row.distanceM != null && row.distanceM > 0 && `${(row.distanceM / 1000).toFixed(2)} km`,
      row.calories != null && `${Math.round(row.calories)} kcal`,
      row.avgHr != null && `${row.avgHr} bpm`,
    ]
      .filter(Boolean)
      .join(" · ")
  }
  const value = formatValue(type, row.value ?? 0)
  if (type === "sleep" && row.at && row.end) {
    return `${value} (${formatTime(row.at, timeZone)}–${formatTime(row.end, timeZone)})`
  }
  return value
}

function WorkoutDialog({ row, onClose }: { row: Row; onClose: () => void }) {
  const { data, error, reload } = useApi<WorkoutDetail>(`/workouts/${row.sourceId}/${encodeURIComponent(row.id!)}`)
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-h-[85svh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{row.title || "Workout"}</DialogTitle>
          <DialogDescription>
            {row.at && formatStamp(row.at)}
            {row.durationS != null && ` · ${duration(row.durationS)}`}
          </DialogDescription>
        </DialogHeader>
        {error && <ErrorAlert message={error} retry={reload} />}
        {!data && !error && <Skeleton className="h-40" />}
        {data?.description && <p className="text-sm">{data.description}</p>}
        {data && data.exercises.length === 0 && <p className="text-sm text-muted-foreground">No exercises recorded.</p>}
        {data?.exercises.map((exercise, i) => (
          <section key={i} className="flex flex-col gap-1">
            <h3 className="flex flex-wrap items-center gap-2 font-medium">
              {exercise.title}
              {exercise.supersetId != null && <Badge variant="secondary">Superset {exercise.supersetId + 1}</Badge>}
            </h3>
            {exercise.notes && <p className="text-sm text-muted-foreground">{exercise.notes}</p>}
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Set</TableHead>
                  <TableHead>Result</TableHead>
                  <TableHead className="text-right">RPE</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {exercise.sets.map((set, n) => (
                  <TableRow key={n}>
                    <TableCell>
                      {n + 1}
                      {set.type !== "normal" && <span className="text-muted-foreground"> {set.type}</span>}
                    </TableCell>
                    <TableCell className="tabular-nums">
                      {[
                        set.weightKg != null && `${set.weightKg} kg`,
                        set.reps != null && `${set.reps} reps`,
                        set.distanceM != null && `${set.distanceM} m`,
                        set.durationS != null && duration(set.durationS),
                        set.custom != null && `${set.custom}`,
                      ]
                        .filter(Boolean)
                        .join(" × ") || "—"}
                    </TableCell>
                    <TableCell className="text-right">{set.rpe ?? ""}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </section>
        ))}
      </DialogContent>
    </Dialog>
  )
}

export function Records({ data }: { data: TypeData }) {
  const { type, sources, timeZone } = data
  const [page, setPage] = useState(0)
  const [open, setOpen] = useState<Row | null>(null)
  const { data: records, error, reload } = useApi<{ total: number; rows: Row[] }>(
    `/data/${type}/records?offset=${page * PAGE}`,
  )
  const byId = new Map(sources.map((s) => [s.id, s]))
  const unit = type === "steps" ? "days" : "records"

  return (
    <div className="flex flex-col gap-4">
      <ul className="flex flex-col gap-1 text-sm">
        {sources.map((s) => (
          <li key={s.id} className="flex flex-wrap items-center gap-x-2">
            <Dot index={s.color} />
            <span className="font-medium">{s.name}</span>
            <span className="text-muted-foreground">
              {s.count} {unit}
              {s.first && s.last && ` · ${formatDay(s.first)} to ${formatDay(s.last)}`}
              {!s.on && " · switched off"}
            </span>
          </li>
        ))}
      </ul>
      {error && <ErrorAlert message={error} retry={reload} />}
      {!records && !error && <Skeleton className="h-40" />}
      {records && (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Date</TableHead>
              <TableHead className="hidden sm:table-cell">Source</TableHead>
              <TableHead>{type === "workouts" ? "Workout" : "Value"}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {records.rows.map((row, i) => {
              const source = byId.get(row.sourceId)
              const detail = type === "workouts" && source?.provider === "hevy"
              return (
                <TableRow key={i}>
                  <TableCell className="align-top">
                    {formatDay(row.day)}
                    {/* Phones have no room for a third column, so the source sits under the date. */}
                    <span className="flex items-center gap-2 text-muted-foreground sm:hidden">
                      {source && <Dot index={source.color} />}
                      {source?.name}
                    </span>
                  </TableCell>
                  <TableCell className="hidden align-top sm:table-cell">
                    <span className="flex items-center gap-2">
                      {source && <Dot index={source.color} />}
                      {source?.name}
                    </span>
                  </TableCell>
                  <TableCell className="whitespace-normal">
                    {type === "workouts" && (
                      <div className="font-medium">
                        {detail ? (
                          <Button variant="link" className="h-auto p-0 text-left whitespace-normal" onClick={() => setOpen(row)}>
                            {row.title || "Workout"}
                          </Button>
                        ) : (
                          <span className="capitalize">{row.title || row.kind?.replaceAll("_", " ") || "Workout"}</span>
                        )}
                      </div>
                    )}
                    <span className="tabular-nums">{cell(type, row, timeZone)}</span>
                    {row.nap && <Badge variant="secondary">Nap</Badge>}
                  </TableCell>
                </TableRow>
              )
            })}
          </TableBody>
        </Table>
      )}
      {records && records.total > PAGE && (
        <div className="flex items-center justify-between gap-2 text-sm text-muted-foreground">
          <Button variant="outline" size="sm" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Newer
          </Button>
          {page * PAGE + 1}–{Math.min(records.total, (page + 1) * PAGE)} of {records.total}
          <Button variant="outline" size="sm" disabled={(page + 1) * PAGE >= records.total} onClick={() => setPage(page + 1)}>
            Older
          </Button>
        </div>
      )}
      {open && <WorkoutDialog row={open} onClose={() => setOpen(null)} />}
    </div>
  )
}
