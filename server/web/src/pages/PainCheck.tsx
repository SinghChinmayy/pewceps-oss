import { AlertTriangleIcon, ChevronDownIcon, HeartPulseIcon } from "lucide-react"
import { useEffect, useState, type ReactNode } from "react"
import { Outcome, useAction } from "@/components/actions"
import { ErrorAlert } from "@/components/common"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible"
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog"
import { FieldError, FieldLegend, FieldSet } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { api, useApi, type JointId, type PainChoiceKind, type PainData, type PainLabel } from "@/lib/api"
import { formatDay } from "@/lib/format"

type Prescription = NonNullable<PainData["advice"][number]["lighter"]>
type Sign = PainData["options"]["signs"][number]

const LABELS: Record<PainLabel, string> = { new: "New", ongoing: "Ongoing", returning: "Returning", long_term: "Long-term", gone: "Gone", unknown: "Not confirmed" }

/** "3 × 6–8 · 47.5 kg": what an exercise asks for on a day. */
export function prescriptionText(p: Prescription): string {
  const amount = p.duration_s != null ? `${p.duration_s} s` : p.reps_min === p.reps_max ? `${p.reps_min}` : `${p.reps_min}–${p.reps_max}`
  return [`${p.sets} × ${amount}`, p.weight_kg != null && `${p.weight_kg} kg`].filter(Boolean).join(" · ")
}

const dayText = (day: string) => formatDay(day, false)

function Pick({ type, name, checked, onChange, children }: { type: "radio" | "checkbox"; name: string; checked: boolean; onChange: () => void; children: ReactNode }) {
  return (
    <Label className="flex items-center gap-2 font-normal">
      <input type={type} name={name} checked={checked} onChange={onChange} className="size-4 accent-primary" />
      {children}
    </Label>
  )
}

interface JointForm {
  score: string
  exercises: string[]
  since: "" | "new" | "a_while"
  over3: "" | "yes" | "no"
}

const toggle = (list: string[], v: string) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v])

/** A warning sign shows its message at once, before anything is sent. */
function Warning({ level, title, detail, signs }: { level: "emergency" | "urgent"; title: string; detail: string; signs: string[] }) {
  return (
    <Alert variant="destructive" role="alert" data-level={level}>
      <AlertTriangleIcon />
      <AlertTitle>{title}</AlertTitle>
      <AlertDescription>
        <p>{detail}</p>
        {signs.length > 0 && <p>{`You said: ${signs.join("; ")}.`}</p>}
      </AlertDescription>
    </Alert>
  )
}

/** "How did it feel?" for the newest workout. Skip is stored too, so it is never asked again. */
function CheckForm({ data, busy, run }: { data: PainData; busy: string; run: (name: string, fn: () => Promise<void>) => void }) {
  const check = data.check!
  const [pain, setPain] = useState<boolean | null>(null)
  const [soreness, setSoreness] = useState("")
  const [joints, setJoints] = useState<Partial<Record<JointId, JointForm>>>({})
  const [signs, setSigns] = useState<string[]>([])
  const [error, setError] = useState("")

  const ticked = data.options.signs.filter((s) => signs.includes(s.id))
  const emergency = ticked.some((s) => s.level === "emergency")
  const level: "emergency" | "urgent" | null = emergency ? "emergency" : ticked.length ? "urgent" : null
  const warning = level ? { level, ...data.options.warnings[level] } : null
  const open = new Set(check.openJoints)
  const update = (id: JointId, patch: Partial<JointForm>) => setJoints((j) => ({ ...j, [id]: { ...j[id]!, ...patch } }))
  const when = `${check.workout.title ? `${check.workout.title}, ` : ""}${dayText(check.workout.day)}`

  function send() {
    const chosen = Object.entries(joints) as [JointId, JointForm][]
    if (pain === null) return setError("Say whether you had joint pain")
    if (!soreness) return setError("Say how sore your muscles are")
    if (pain && !chosen.length) return setError("Pick the joints that hurt")
    for (const [id, j] of chosen) {
      const name = data.options.joints.find((o) => o.id === id)!.label
      const score = Number(j.score)
      if (!Number.isInteger(score) || score < 1 || score > 10) return setError(`${name}: give a score from 1 to 10`)
      if (!open.has(id) && !j.since) return setError(`${name}: say whether it is new or you have had it a while`)
      if (!open.has(id) && j.since === "a_while" && !j.over3) return setError(`${name}: say whether it has been more than 3 months`)
    }
    setError("")
    run("check", async () => {
      await api("/workouts/pain/check", "POST", {
        source_id: check.workout.sourceId,
        workout_id: check.workout.id,
        pain,
        soreness,
        signs,
        joints: pain
          ? chosen.map(([joint, j]) => ({ joint, score: Number(j.score), exercises: j.exercises, since: open.has(joint) ? undefined : j.since === "a_while" && j.over3 === "yes" ? "over_3_months" : j.since }))
          : [],
      })
    })
  }

  return (
    <Card size="sm">
      <CardHeader>
        <CardTitle>How did it feel?</CardTitle>
        <CardDescription>{`About your workout: ${when}. This is advice, not a diagnosis. You can skip it.`}</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        <FieldSet>
          <FieldLegend variant="label">Joint pain</FieldLegend>
          <div className="flex gap-4">
            <Pick type="radio" name="pain" checked={pain === false} onChange={() => { setPain(false); setJoints({}) }}>No</Pick>
            <Pick type="radio" name="pain" checked={pain === true} onChange={() => setPain(true)}>Yes</Pick>
          </div>
        </FieldSet>
        {pain && (
          <FieldSet>
            <FieldLegend variant="label">Which joints?</FieldLegend>
            <div className="flex flex-wrap gap-x-4 gap-y-2">
              {data.options.joints.map((o) => (
                <Pick
                  key={o.id}
                  type="checkbox"
                  name="joint"
                  checked={!!joints[o.id]}
                  onChange={() => setJoints(({ [o.id]: here, ...rest }) => (here ? rest : { ...rest, [o.id]: { score: "", exercises: [], since: "", over3: "" } }))}
                >
                  {o.label}
                </Pick>
              ))}
            </div>
          </FieldSet>
        )}
        {(Object.entries(joints) as [JointId, JointForm][]).map(([id, j]) => {
          const name = data.options.joints.find((o) => o.id === id)!.label
          return (
            <fieldset key={id} className="flex flex-col gap-3 rounded-lg border p-3">
              <legend className="px-1 text-sm font-medium">{name}</legend>
              <div className="flex flex-col gap-1.5">
                <Label htmlFor={`score-${id}`}>{`${name} pain, 1 (mild) to 10 (worst)`}</Label>
                <Input id={`score-${id}`} type="number" inputMode="numeric" min={1} max={10} className="w-24" value={j.score} onChange={(e) => update(id, { score: e.target.value })} />
              </div>
              <FieldSet>
                <FieldLegend variant="label">Which exercises hurt? Leave empty if none.</FieldLegend>
                <div className="flex flex-col gap-1.5">
                  {check.exercises.map((x) => (
                    <Pick key={x.key} type="checkbox" name={`ex-${id}`} checked={j.exercises.includes(x.key)} onChange={() => update(id, { exercises: toggle(j.exercises, x.key) })}>
                      {x.name}
                    </Pick>
                  ))}
                </div>
              </FieldSet>
              {!open.has(id) && (
                <FieldSet>
                  <FieldLegend variant="label">Is this new, or have you had it a while?</FieldLegend>
                  <div className="flex gap-4">
                    <Pick type="radio" name={`since-${id}`} checked={j.since === "new"} onChange={() => update(id, { since: "new", over3: "" })}>New</Pick>
                    <Pick type="radio" name={`since-${id}`} checked={j.since === "a_while"} onChange={() => update(id, { since: "a_while" })}>A while</Pick>
                  </div>
                  {j.since === "a_while" && (
                    <FieldSet>
                      <FieldLegend variant="label">Has it been more than 3 months?</FieldLegend>
                      <div className="flex gap-4">
                        <Pick type="radio" name={`over3-${id}`} checked={j.over3 === "yes"} onChange={() => update(id, { over3: "yes" })}>Yes</Pick>
                        <Pick type="radio" name={`over3-${id}`} checked={j.over3 === "no"} onChange={() => update(id, { over3: "no" })}>No</Pick>
                      </div>
                    </FieldSet>
                  )}
                </FieldSet>
              )}
            </fieldset>
          )
        })}
        <FieldSet>
          <FieldLegend variant="label">Sore muscles</FieldLegend>
          <div className="flex flex-wrap gap-4">
            {[["none", "None"], ["some", "Some"], ["a_lot", "A lot"]].map(([v, text]) => (
              <Pick key={v} type="radio" name="soreness" checked={soreness === v} onChange={() => setSoreness(v)}>{text}</Pick>
            ))}
          </div>
        </FieldSet>
        <FieldSet>
          <FieldLegend variant="label">Any of these?</FieldLegend>
          <div className="flex flex-col gap-1.5">
            {data.options.signs.map((s: Sign) => (
              <Pick key={s.id} type="checkbox" name="sign" checked={signs.includes(s.id)} onChange={() => setSigns(toggle(signs, s.id))}>{s.label}</Pick>
            ))}
          </div>
        </FieldSet>
        {warning && <Warning {...warning} signs={ticked.map((s) => s.label)} />}
        {error && <FieldError>{error}</FieldError>}
        <div className="flex flex-wrap gap-2">
          <Button disabled={!!busy} onClick={send}>Save</Button>
          <Button variant="outline" disabled={!!busy} onClick={() => run("skip", async () => void (await api("/workouts/pain/check", "POST", { source_id: check.workout.sourceId, workout_id: check.workout.id, skip: true })))}>
            Skip
          </Button>
        </div>
      </CardContent>
    </Card>
  )
}

/** The returning note names the NHS as the source of its advice only, with a link; the count is ours. */
function NoteText({ note }: { note: NonNullable<PainData["joints"][number]["note"]> }) {
  const { text, link } = note
  const at = link ? text.indexOf(link.phrase) : -1
  if (!link || at < 0) return <p>{text}</p>
  return (
    <p>
      {text.slice(0, at)}
      <a href={link.href} target="_blank" rel="noopener noreferrer" className="underline underline-offset-2">
        {link.phrase}
      </a>
      {text.slice(at + link.phrase.length)}
    </p>
  )
}

function AskCard({ ask, busy, run }: { ask: PainData["asks"][number]; busy: string; run: (name: string, fn: () => Promise<void>) => void }) {
  const [sore, setSore] = useState(false)
  const [score, setScore] = useState("")
  const [error, setError] = useState("")
  const id = `ask-${ask.episodeId}`
  const answer = (body: object) => run(id, async () => void (await api(`/workouts/pain/episodes/${ask.episodeId}/answer`, "POST", body)))
  const send = () => {
    const n = Number(score)
    if (!Number.isInteger(n) || n < 1 || n > 10) return setError("Give a score from 1 to 10")
    setError("")
    answer({ answer: "sore", score: n })
  }
  return (
    <Card size="sm">
      <CardHeader>
        <CardTitle>{`How is your ${ask.name.toLowerCase()}?`}</CardTitle>
        <CardDescription>{`${ask.exercises.length ? `${ask.exercises.join(", ")} comes up` : "Your next workout is"} ${ask.due.date ? `on ${dayText(ask.due.date)}` : "soon"} (${ask.due.name}).`}</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">
        {sore && (
          <div className="flex flex-col gap-1.5">
            <Label htmlFor={`${id}-score`}>{`${ask.name} pain now, 1 (mild) to 10 (worst)`}</Label>
            <div className="flex gap-2">
              <Input id={`${id}-score`} type="number" inputMode="numeric" min={1} max={10} className="w-24" value={score} onChange={(e) => setScore(e.target.value)} />
              <Button disabled={!!busy} onClick={send}>Send</Button>
            </div>
            {error && <FieldError>{error}</FieldError>}
          </div>
        )}
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" disabled={!!busy} aria-label={`${ask.name} pain is gone`} onClick={() => run(id, async () => void (await api(`/workouts/pain/episodes/${ask.episodeId}/gone`, "POST")))}>Gone</Button>
          <Button variant="outline" disabled={!!busy} aria-expanded={sore} onClick={() => setSore(true)}>Still sore</Button>
          <Button variant="ghost" disabled={!!busy} aria-label={`Skip the question about your ${ask.name.toLowerCase()}`} onClick={() => answer({ answer: "skip" })}>Skip</Button>
        </div>
      </CardContent>
    </Card>
  )
}

function Advice({ item, busy, choose }: { item: PainData["advice"][number]; busy: string; choose: (name: string, body: object) => void }) {
  const pick = (kind: PainChoiceKind, extra: object = {}) => choose(`choice-${item.episodeId}-${item.exercise.key}`, { episode_id: item.episodeId, exercise_key: item.exercise.key, kind, ...extra })
  return (
    <Card size="sm">
      <CardHeader>
        <CardTitle>{`${item.exercise.name}: ${item.name.toLowerCase()} pain ${item.score}/10`}</CardTitle>
        <CardDescription>{item.text}</CardDescription>
      </CardHeader>
      {item.band !== "carry_on" && (
        <CardContent className="flex flex-col gap-3">
          {!item.due && <p className="text-sm text-muted-foreground">This exercise is not due again in your plan, so there is nothing to change.</p>}
          {item.kinds.includes("lighter") && (
            <div className="flex flex-col items-start gap-1">
              <Button variant="outline" size="sm" disabled={!!busy} onClick={() => pick("lighter")}>Go lighter</Button>
              {item.lighter && <span className="text-sm text-muted-foreground">{`Next time: ${prescriptionText(item.lighter)}`}</span>}
            </div>
          )}
          {item.kinds.includes("swap") && (
            <div className="flex flex-col items-start gap-1">
              <span className="text-sm">{item.swaps.length ? "Swap it for one that does not hurt:" : "No swap found for this exercise."}</span>
              {item.swaps.map((s) => (
                <Button key={s.id} variant="outline" size="sm" className="h-auto max-w-full whitespace-normal py-1 text-left" disabled={!!busy} aria-label={`Swap to ${s.title}`} onClick={() => pick("swap", { replacement_id: s.id })}>
                  {`Swap to ${s.title}`}
                </Button>
              ))}
            </div>
          )}
          {item.kinds.includes("leave_out") && (
            <Button variant="outline" size="sm" className="self-start" disabled={!!busy} onClick={() => pick("leave_out")}>Leave it out next time</Button>
          )}
          {item.kinds.includes("keep") && (
            <Button variant="ghost" size="sm" className="self-start" disabled={!!busy} onClick={() => pick("keep")}>Keep as planned</Button>
          )}
        </CardContent>
      )}
    </Card>
  )
}

/**
 * The pain check at the top of the Planner: the check for the newest workout, open pains with their labels, the
 * question before an exercise comes round again, advice to choose from, and the history with its delete button.
 */
export function PainSection({ tick, onChanged }: { tick: number; onChanged: () => void }) {
  const { data, error, reload } = useApi<PainData>("/workouts/pain", 30_000)
  const action = useAction(() => {
    reload()
    onChanged()
  })
  const [deleting, setDeleting] = useState(false)
  useEffect(() => {
    if (tick) reload()
  }, [tick, reload])

  if (error && !data) return <ErrorAlert message={error} retry={reload} />
  if (!data || !data.hasPlan) return null
  const { busy, run } = action
  const act = (name: string, fn: () => Promise<void>) => run(name, fn)
  const post = (path: string, body?: object) => async () => void (await api(path, "POST", body))
  const addInjury = (joint: JointId) => async () => void (await api("/workouts/preferences/injuries", "PUT", { value: [...data.injuries, joint] }))

  return (
    <section aria-label="Pain and soreness" className="flex flex-col gap-3">
      {data.warning && <Warning level={data.warning.level} title={data.warning.title} detail={data.warning.detail} signs={data.warning.signs} />}
      {!deleting && <Outcome error={action.error} message={action.message} />}
      {data.check && <CheckForm key={`${data.check.workout.sourceId}-${data.check.workout.id}`} data={data} busy={busy} run={act} />}
      {data.soreness && (
        <Alert>
          <HeartPulseIcon />
          <AlertDescription>{data.soreness}</AlertDescription>
        </Alert>
      )}
      {data.joints.map((j) => (
        <Card key={j.episodeId} size="sm">
          <CardHeader>
            <CardTitle>{`${j.name} pain`}</CardTitle>
            <CardDescription className="flex flex-wrap items-center gap-x-2 gap-y-1">
              <Badge variant="outline">{LABELS[j.label]}</Badge>
              <span>{`Since ${dayText(j.from)}. Last reported ${j.last.score}/10 on ${dayText(j.last.day)}.`}</span>
            </CardDescription>
          </CardHeader>
          <CardContent className="flex flex-col gap-2 text-sm">
            {j.label === "unknown" && <p>{`Not confirmed since ${dayText(j.last.day)}. Is it still there?`}</p>}
            {j.note && <NoteText note={j.note} />}
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" size="sm" disabled={!!busy} aria-label={`Pain is gone: ${j.name.toLowerCase()}`} onClick={() => act(`gone-${j.episodeId}`, post(`/workouts/pain/episodes/${j.episodeId}/gone`))}>
                Pain is gone
              </Button>
              {j.label !== "long_term" && (
                <Button variant="outline" size="sm" disabled={!!busy} aria-label={`This ${j.name.toLowerCase()} pain is long-term`} onClick={() => act(`long-${j.episodeId}`, post(`/workouts/pain/episodes/${j.episodeId}/long-term`))}>
                  This is long-term
                </Button>
              )}
              {j.canAddInjury && (
                <Button variant="outline" size="sm" disabled={!!busy} onClick={() => act(`injury-${j.episodeId}`, addInjury(j.joint))}>
                  Add to injuries in Preferences
                </Button>
              )}
            </div>
          </CardContent>
        </Card>
      ))}
      {data.asks.map((a) => (
        <AskCard key={a.episodeId} ask={a} busy={busy} run={act} />
      ))}
      {data.advice.map((a) => (
        <Advice key={`${a.episodeId}-${a.exercise.key}`} item={a} busy={busy} choose={(name, body) => act(name, post("/workouts/pain/choices", body))} />
      ))}
      <Collapsible className="flex flex-col gap-2">
        <CollapsibleTrigger asChild>
          <Button variant="outline" className="group justify-between">
            Pain history
            <ChevronDownIcon data-icon="inline-end" className="group-data-[state=open]:rotate-180" />
          </Button>
        </CollapsibleTrigger>
        <CollapsibleContent className="flex flex-col gap-3 text-sm">
          {data.history.length === 0 && <p className="text-muted-foreground">No joint pain reported.</p>}
          {data.history.map((h) => (
            <div key={h.joint} className="flex flex-col gap-1">
              <div className="flex items-center gap-2 font-medium">
                {h.name}
                <Badge variant="outline">{LABELS[h.label]}</Badge>
              </div>
              <ul className="text-muted-foreground">
                {h.episodes.map((e) => (
                  <li key={e.id}>{`${dayText(e.from)} to ${e.to ? dayText(e.to) : "now"} (${LABELS[e.label].toLowerCase()}): ${e.reports.map((r) => `${r.score}/10 on ${dayText(r.day)}`).join(", ") || "no scores"}`}</li>
                ))}
              </ul>
            </div>
          ))}
          <Button variant="destructive" className="self-start" disabled={!!busy} onClick={() => setDeleting(true)}>Delete pain history</Button>
        </CollapsibleContent>
      </Collapsible>
      {deleting && (
        <Dialog open onOpenChange={(open) => !open && setDeleting(false)}>
          <DialogContent>
            <DialogHeader>
              <DialogTitle>Delete pain history?</DialogTitle>
              <DialogDescription>
                This deletes every pain and soreness answer and choice. Targets go back to following only your training. Injuries in Preferences stay as they are. It cannot be undone.
              </DialogDescription>
            </DialogHeader>
            <Outcome error={action.error} message="" />
            <DialogFooter>
              <Button variant="outline" disabled={!!busy} onClick={() => setDeleting(false)}>Cancel</Button>
              <Button
                variant="destructive"
                disabled={!!busy}
                onClick={() =>
                  act("delete", async () => {
                    await api("/workouts/pain", "DELETE")
                    setDeleting(false)
                  })
                }
              >
                Delete everything
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
    </section>
  )
}
