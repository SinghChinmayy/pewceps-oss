import { useState } from "react"
import { Outcome, useAction } from "@/components/actions"
import { Button } from "@/components/ui/button"
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog"
import { Label } from "@/components/ui/label"
import { Spinner } from "@/components/ui/spinner"

export const NOTE_MAX = 500

/**
 * The dialog that asks the AI helper for something: what is sent (word for word), and an optional note. Mounted fresh each
 * time it opens, so it starts with its own note and no old error. `after` runs when the request is over, whatever came of it.
 */
export function NoteDialog({
  title,
  sent,
  label,
  submit,
  initial,
  required,
  id,
  send,
  close,
  after,
}: {
  title: string
  /** What is sent to Claude, word for word. */
  sent: string
  label: string
  submit: string
  initial: string
  /** The note may not be empty (asking for changes). */
  required: boolean
  /** Prefix of the ids of the note box and its count. */
  id: string
  send: (note: string) => Promise<unknown>
  close: () => void
  after: () => void
}) {
  const [note, setNote] = useState(initial)
  const action = useAction(after)
  const run = () =>
    action.run("request", async () => {
      await send(note.trim())
      close()
    })
  const busy = !!action.busy
  return (
    <Dialog open onOpenChange={(open) => !open && !busy && close()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>{sent}</DialogDescription>
        </DialogHeader>
        <div className="flex flex-col gap-2">
          <Label htmlFor={`${id}-note`}>{label}</Label>
          <textarea
            id={`${id}-note`}
            value={note}
            maxLength={NOTE_MAX}
            rows={4}
            disabled={busy}
            aria-describedby={`${id}-note-count`}
            onChange={(e) => setNote(e.target.value)}
            className="min-h-20 w-full min-w-0 rounded-lg border border-input bg-transparent px-2.5 py-1.5 text-base outline-none placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 disabled:opacity-50 md:text-sm dark:bg-input/30"
          />
          <span id={`${id}-note-count`} className="text-right text-xs text-muted-foreground">{`${note.length} of ${NOTE_MAX}`}</span>
        </div>
        <Outcome error={action.error} message="" />
        <DialogFooter>
          <Button variant="outline" disabled={busy} onClick={close}>
            Cancel
          </Button>
          <Button disabled={busy || (required && !note.trim())} onClick={run}>
            {busy && <Spinner data-icon="inline-start" role="presentation" aria-hidden />}
            {submit}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
