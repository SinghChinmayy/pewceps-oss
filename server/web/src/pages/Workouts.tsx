import { ArrowLeftIcon } from "lucide-react"
import { Link, useSearchParams } from "react-router"
import { Button } from "@/components/ui/button"
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs"
import { TypePage } from "@/pages/TypePage"
import { WorkoutPlanner } from "@/pages/WorkoutPlanner"
import { WorkoutPreferences } from "@/pages/WorkoutPreferences"

export function Workouts() {
  const [params, setParams] = useSearchParams()
  const setTab = (tab: string) =>
    setParams(
      (p) => {
        p.set("tab", tab)
        return p
      },
      { replace: true },
    )
  return (
    <div className="flex flex-col gap-4">
      <div className="flex items-center gap-2">
        <Button asChild variant="ghost" size="icon" aria-label="Back to home">
          <Link to="/">
            <ArrowLeftIcon />
          </Link>
        </Button>
        <h1 className="text-xl font-semibold">Workouts</h1>
      </div>
      <Tabs value={params.get("tab") ?? "history"} onValueChange={setTab}>
        <TabsList className="w-full">
          <TabsTrigger value="history">History</TabsTrigger>
          <TabsTrigger value="planner">Planner</TabsTrigger>
          <TabsTrigger value="preferences">Preferences</TabsTrigger>
        </TabsList>
        <TabsContent value="history">
          <TypePage type="workouts" embedded />
        </TabsContent>
        <TabsContent value="planner">
          <WorkoutPlanner openPreferences={() => setTab("preferences")} />
        </TabsContent>
        <TabsContent value="preferences">
          <WorkoutPreferences />
        </TabsContent>
      </Tabs>
    </div>
  )
}
