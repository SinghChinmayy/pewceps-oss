import { SettingsIcon } from "lucide-react"
import { useState } from "react"
import { BrowserRouter, Link, Navigate, Route, Routes } from "react-router"
import { Button } from "@/components/ui/button"
import { Spinner } from "@/components/ui/spinner"
import { useApi, type DataType, type State } from "@/lib/api"
import { pathOf, TITLES } from "@/lib/format"
import { HeartRate } from "@/pages/HeartRate"
import { Home } from "@/pages/Home"
import { Settings } from "@/pages/Settings"
import { TypePage } from "@/pages/TypePage"
import { Workouts } from "@/pages/Workouts"

export function App() {
  // Poll fast only while something is happening.
  const [syncing, setSyncing] = useState(false)
  const { data: state, error, reload } = useApi<State>("/state", syncing ? 3000 : 20_000)
  if (state && state.syncing !== syncing) setSyncing(state.syncing)
  return (
    <BrowserRouter>
      <header className="border-b">
        <div className="mx-auto flex max-w-5xl items-center justify-between gap-2 px-4 py-2">
          <Link to="/" className="font-semibold">
            Pewceps
          </Link>
          <div className="flex items-center gap-2">
            {state?.syncing && <Spinner aria-label="Syncing" />}
            <Button asChild variant="ghost" size="icon" aria-label="Settings">
              <Link to="/settings">
                <SettingsIcon />
              </Link>
            </Button>
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-5xl p-4">
        <Routes>
          <Route path="/" element={<Home state={state} />} />
          <Route path="/settings" element={<Settings state={state} error={error} reload={reload} />} />
          <Route path="/heart-rate" element={<HeartRate />} />
          <Route path="/workouts" element={<Workouts />} />
          {(Object.keys(TITLES) as DataType[])
            .filter((type) => type !== "heart_rate" && type !== "workouts")
            .map((type) => (
              <Route key={type} path={pathOf(type)} element={<TypePage key={type} type={type} />} />
            ))}
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </BrowserRouter>
  )
}

export default App
