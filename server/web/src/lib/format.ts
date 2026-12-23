import type { DataType } from "@/lib/api"

export const TITLES: Record<DataType, string> = {
  weight: "Weight",
  steps: "Steps",
  sleep: "Sleep",
  workouts: "Workouts",
  measurements: "Measurements",
  heart_rate: "Heart rate",
}

export const pathOf = (type: DataType) => `/${type.replace("_", "-")}`

export const color = (index: number) => `var(--chart-${(index % 10) + 1})`

export const metricName = (m: string) => {
  const words = m.replace(/_(kg|cm)$/, "").replace("fat_percent", "body_fat").replaceAll("_", " ")
  return words.charAt(0).toUpperCase() + words.slice(1)
}

export const metricUnit = (m: string) => (m.endsWith("_kg") ? "kg" : m === "fat_percent" ? "%" : "cm")

export const withUnit = (value: number, metric: string) => {
  const unit = metricUnit(metric)
  return `${round(value)}${unit === "%" ? "" : " "}${unit}`
}

const round = (n: number, digits = 1) => n.toLocaleString(undefined, { maximumFractionDigits: digits })

export function duration(seconds: number) {
  const minutes = Math.round(seconds / 60)
  const h = Math.floor(minutes / 60)
  return h ? `${h}h ${minutes % 60}m` : `${minutes}m`
}

export function formatValue(type: DataType, value: number, metric?: string | null) {
  if (type === "weight") return `${round(value)} kg`
  if (type === "steps") return round(value, 0)
  if (type === "heart_rate") return `${round(value, 0)} bpm`
  if (type === "sleep") return duration(value * 3600)
  if (type === "measurements") return withUnit(value, metric ?? "")
  return `${round(value, 0)} ${value === 1 ? "session" : "sessions"}`
}

/** Calendar days are plain dates, so they are formatted as UTC to avoid shifting. */
export const formatDay = (day: string, year = true) =>
  new Date(`${day}T00:00:00Z`).toLocaleDateString(undefined, {
    day: "numeric",
    month: "short",
    year: year ? "numeric" : undefined,
    timeZone: "UTC",
  })

export const formatMonth = (day: string) =>
  `${new Date(`${day}T00:00:00Z`).toLocaleDateString(undefined, { month: "short", timeZone: "UTC" })} ’${day.slice(2, 4)}`

export const formatTime = (iso: string, timeZone: string) =>
  new Date(iso).toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit", timeZone })

export const formatStamp = (iso: string) =>
  new Date(iso).toLocaleString(undefined, { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" })

export function days(from: string, to: string, step = 1) {
  const out: string[] = []
  const d = new Date(`${from}T00:00:00Z`)
  if (step === 7) d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7))
  for (; d.toISOString().slice(0, 10) <= to; d.setUTCDate(d.getUTCDate() + step)) out.push(d.toISOString().slice(0, 10))
  return out
}
