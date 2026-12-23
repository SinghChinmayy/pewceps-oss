import { useState } from "react"
import { ErrorAlert } from "@/components/common"
import { Alert, AlertDescription } from "@/components/ui/alert"

/** Runs one request at a time and keeps its outcome for display. */
export function useAction(after: () => void) {
  const [busy, setBusy] = useState("")
  const [error, setError] = useState("")
  const [message, setMessage] = useState("")
  async function run(name: string, action: () => Promise<string | void>) {
    setBusy(name)
    setError("")
    setMessage("")
    try {
      setMessage((await action()) || "")
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy("")
      after()
    }
  }
  return { busy, error, message, run }
}

export function Outcome({ error, message }: { error: string; message: string }) {
  if (error) return <ErrorAlert message={error} />
  if (!message) return null
  return (
    <Alert>
      <AlertDescription>{message}</AlertDescription>
    </Alert>
  )
}
