import { useRef, useState } from "react"
import { ErrorAlert } from "@/components/common"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel, FieldTitle } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select"
import { Skeleton } from "@/components/ui/skeleton"
import { Switch } from "@/components/ui/switch"
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group"
import { Button } from "@/components/ui/button"
import { GoalSuggest } from "@/pages/GoalSuggest"
import { api, useApi, type PlanTypePick, type PreferenceField, type PreferenceSuggestion, type PreferenceValue, type WorkoutPreferences as Data } from "@/lib/api"

type Answers = Data["answers"]

function shown(field: PreferenceField, all: PreferenceField[], answers: Answers): boolean {
  if (!field.showIf) return true
  // A list means any of them. The controlling field must show itself too: a stale answer under another goal shows nothing.
  return [field.showIf].flat().some((c) => {
    const parent = all.find((f) => f.key === c.key)!
    const value = answers[parent.key] ?? parent.default
    return shown(parent, all, answers) && (Array.isArray(value) ? value : [value]).some((v) => v !== undefined && c.in.includes(v))
  })
}

/** One field. It saves itself: choices at once, typed values when the box is left or Enter is pressed. */
function Preference({
  field,
  saved,
  begin,
  onSaved,
}: {
  field: PreferenceField
  saved?: PreferenceValue
  /** Numbers each save in the order it was made. */
  begin: () => number
  onSaved: (value: PreferenceValue | null, planType: PlanTypePick, order: number) => void
}) {
  const [value, setValue] = useState<PreferenceValue | undefined>(saved ?? field.default)
  const [error, setError] = useState("")
  const [note, setNote] = useState("")
  const id = `pref-${field.key}`

  const typed = field.type === "text" || field.type === "number" || field.type === "date"
  // Quick changes are sent one after another, so the last one is what stays stored.
  const queue = useRef<Promise<void>>(Promise.resolve())
  const latest = useRef(0)
  const stored = useRef(saved)

  function save(next: PreferenceValue | null) {
    const turn = ++latest.current
    const order = begin()
    setValue(next ?? field.default)
    setError("")
    setNote("Saving")
    queue.current = queue.current.then(async () => {
      try {
        const { planType } = await api<{ planType: PlanTypePick }>(`/workouts/preferences/${field.key}`, "PUT", { value: next })
        stored.current = next ?? undefined
        onSaved(next, planType, order)
        if (turn === latest.current) setNote("Saved")
      } catch (e) {
        if (turn !== latest.current) return
        setNote("")
        setError((e as Error).message)
        // A choice goes back to what is stored; typed text stays so it can be corrected.
        if (!typed) setValue(stored.current ?? field.default)
      }
    })
  }

  const label = (
    <span className="flex w-full items-baseline justify-between gap-2">
      <span>
        {field.label}
        {field.unit && <span className="font-normal text-muted-foreground"> ({field.unit})</span>}
        {field.required && value === undefined && <span className="font-normal text-muted-foreground"> · needed for a plan</span>}
      </span>
      <span role="status" className="text-xs font-normal text-muted-foreground">
        {note}
      </span>
    </span>
  )
  const below = (
    <>
      {field.help && <FieldDescription>{field.help}</FieldDescription>}
      {error && <FieldError>{error}</FieldError>}
    </>
  )

  if (field.type === "toggle") {
    return (
      <Field orientation="horizontal">
        <FieldLabel htmlFor={id} className="flex-1">
          {label}
        </FieldLabel>
        <Switch id={id} checked={value === true} onCheckedChange={(v) => save(v)} />
        {error && <FieldError>{error}</FieldError>}
      </Field>
    )
  }
  if (field.type === "multi") {
    return (
      <Field data-invalid={!!error}>
        <FieldTitle className="w-full">{label}</FieldTitle>
        <ToggleGroup
          type="multiple"
          variant="outline"
          size="sm"
          aria-label={field.label}
          className="w-full flex-wrap"
          value={(value as string[] | undefined) ?? []}
          onValueChange={(v) => save(v.length ? v : null)}
        >
          {field.options!.map(([v, text]) => (
            <ToggleGroupItem key={v} value={v}>
              {text}
            </ToggleGroupItem>
          ))}
        </ToggleGroup>
        {below}
      </Field>
    )
  }
  return (
    <Field data-invalid={!!error}>
      <FieldLabel htmlFor={id} className="w-full">
        {label}
      </FieldLabel>
      {field.type === "single" ? (
        <NativeSelect id={id} className="w-full" value={String(value ?? "")} onChange={(e) => save(e.target.value || null)}>
          {field.default === undefined && <NativeSelectOption value="">Not set</NativeSelectOption>}
          {field.options!.map(([v, text]) => (
            <NativeSelectOption key={v} value={v}>
              {text}
            </NativeSelectOption>
          ))}
        </NativeSelect>
      ) : (
        <Input
          id={id}
          type={field.type}
          step={field.type === "number" ? "any" : undefined}
          maxLength={field.type === "text" ? 300 : undefined}
          aria-invalid={!!error}
          defaultValue={saved === undefined ? "" : String(saved)}
          onKeyDown={(e) => e.key === "Enter" && e.currentTarget.blur()}
          onBlur={(e) => {
            const text = e.target.value.trim()
            // The browser reports an unfinished number or date as empty; that must not clear the saved one.
            if (e.target.validity.badInput) return setError(`Enter a valid ${field.type}`)
            const next = text === "" ? null : field.type === "number" ? Number(text) : text
            if (next !== (saved ?? null)) save(next)
            else setError("")
          }}
        />
      )}
      {below}
    </Field>
  )
}

/** The plan type the preferences give, and why. It follows the answers, so it is announced when it changes. */
function PlanTypeNote({ pick }: { pick: PlanTypePick }) {
  return (
    <div className="flex flex-col gap-1 rounded-lg border bg-muted/40 p-3 text-sm" aria-live="polite">
      <p className="font-medium">Plan type: {pick.label ?? "not picked yet"}</p>
      {pick.description && <p className="text-muted-foreground">{pick.description}</p>}
      <p>{pick.reason}</p>
    </div>
  )
}

const dateOf = (iso: string) => new Date(iso).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" })
// Reason and author come from an assistant: plain text, wrapped wherever needed so a long word cannot widen the page.
const wrap = "min-w-0 [overflow-wrap:anywhere]"

/** What assistants suggested. Nothing changes until the person accepts; one decision is sent at a time. */
function Suggestions({
  items,
  begin,
  onDone,
  onFailed,
}: {
  items: PreferenceSuggestion[]
  begin: () => number
  onDone: (s: PreferenceSuggestion, accepted: { value: PreferenceValue | null; planType: PlanTypePick; order: number } | null) => void
  onFailed: () => void
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState("")

  async function decide(s: PreferenceSuggestion, action: "accept" | "decline") {
    setBusy(true)
    setError("")
    const order = begin()
    try {
      const r = await api<{ value: PreferenceValue | null; planType: PlanTypePick }>(`/workouts/preferences/suggestions/${s.id}/${action}`, "POST")
      onDone(s, action === "accept" ? { value: r.value, planType: r.planType, order } : null)
    } catch (e) {
      setError(`${s.label}: ${(e as Error).message}`)
      // The list may be out of date (the answer changed meanwhile): fetch it again, without touching the form.
      onFailed()
    } finally {
      setBusy(false)
    }
  }

  if (!items.length && !error) return null
  return (
    <Card>
      <CardHeader>
        <CardTitle>Suggested changes</CardTitle>
        <CardDescription>Your AI assistant suggested these. Nothing changes until you accept it.</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        {error && (
          <p role="alert" className={`text-sm text-destructive ${wrap}`}>
            {error}
          </p>
        )}
        {items.map((s) => (
          <div key={s.id} className="flex flex-col gap-2 rounded-lg border p-3 text-sm">
            <p className={`font-medium ${wrap}`}>{s.label}</p>
            <p className={wrap}>
              <span className="text-muted-foreground">Now: </span>
              {s.current.text}
            </p>
            <p className={wrap}>
              <span className="text-muted-foreground">Suggested: </span>
              {s.proposed.text}
            </p>
            <p className={wrap}>{s.reason}</p>
            <p className={`text-xs text-muted-foreground ${wrap}`}>
              Suggested by {s.author ?? "your AI assistant"} on {dateOf(s.created)}
            </p>
            <div className="flex flex-wrap gap-2">
              <Button size="sm" disabled={busy} aria-label={`Accept change to ${s.label}`} onClick={() => decide(s, "accept")}>
                Accept
              </Button>
              <Button size="sm" variant="outline" disabled={busy} aria-label={`Decline change to ${s.label}`} onClick={() => decide(s, "decline")}>
                Decline
              </Button>
            </div>
          </div>
        ))}
      </CardContent>
    </Card>
  )
}

export function WorkoutPreferences() {
  const { data, error, loading, reload } = useApi<Data>("/workouts/preferences")
  const [changed, setChanged] = useState<Record<string, PreferenceValue | null>>({})
  // Saves can finish out of order across fields; the pick from the newest save that has finished wins.
  const [latest, setLatest] = useState<{ order: number; pick: PlanTypePick } | null>(null)
  // Suggestions decided here, and fields to redraw because accepting a suggestion changed them.
  const [decided, setDecided] = useState<number[]>([])
  const [redrawn, setRedrawn] = useState<Record<string, number>>({})
  const started = useRef(0)
  if (loading) return <Skeleton className="h-80" />
  // Without data and not loading, the request failed.
  if (!data) return <ErrorAlert message={error!} retry={reload} />

  const answers = Object.fromEntries(Object.entries({ ...data.answers, ...changed }).filter(([, v]) => v !== null)) as Answers
  const all = data.sections.flatMap((s) => s.fields)
  return (
    <div className="mx-auto flex w-full max-w-2xl flex-col gap-4">
      <Suggestions
        // One the person changed the field of meanwhile is out of date, as the server counts it.
        items={data.suggestions.filter((s) => !decided.includes(s.id) && !(s.key in changed))}
        begin={() => ++started.current}
        onFailed={reload}
        onDone={(s, accepted) => {
          setDecided((d) => [...d, s.id])
          if (!accepted) return
          setChanged((c) => ({ ...c, [s.key]: accepted.value }))
          setLatest((l) => (l && l.order > accepted.order ? l : { order: accepted.order, pick: accepted.planType }))
          // Only this field is drawn again, so text typed in the others stays.
          setRedrawn((r) => ({ ...r, [s.key]: (r[s.key] ?? 0) + 1 }))
        }}
      />
      <p className="text-sm text-muted-foreground">
        Your AI assistant follows these when it makes or changes your plan. Only you can change them, and changes save as you make them.
      </p>
      {data.sections.map((section) => (
        <Card key={section.title}>
          <CardHeader>
            <CardTitle>{section.title}</CardTitle>
            {section.title === "Goal" && <CardDescription>What you are training for and what you aim for.</CardDescription>}
            {section.title === "About you" && <CardDescription>Weight and body measurements are read from your data.</CardDescription>}
          </CardHeader>
          <CardContent className="flex flex-col gap-4">
            {section.title === "Goal" && (
              <GoalSuggest
                goal={answers.goal}
                onUsed={(values) => {
                  setChanged((c) => ({ ...c, ...values }))
                  // Only the fields saved are drawn again, so text typed in the others stays.
                  setRedrawn((r) => ({ ...r, ...Object.fromEntries(Object.keys(values).map((k) => [k, (r[k] ?? 0) + 1])) }))
                }}
              />
            )}
            {section.title === "Plan options" && <PlanTypeNote pick={latest?.pick ?? data.planType} />}
            <FieldGroup>
              {section.fields
                .filter((f) => shown(f, all, answers))
                .map((f) => (
                  <Preference
                    key={`${f.key}:${redrawn[f.key] ?? 0}`}
                    field={f}
                    saved={answers[f.key]}
                    begin={() => ++started.current}
                    onSaved={(value, pick, order) => {
                      setChanged((c) => ({ ...c, [f.key]: value }))
                      setLatest((l) => (l && l.order > order ? l : { order, pick }))
                    }}
                  />
                ))}
            </FieldGroup>
          </CardContent>
        </Card>
      ))}
    </div>
  )
}
