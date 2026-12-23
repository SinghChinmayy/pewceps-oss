import { resolve } from "node:path"
import react from "@vitejs/plugin-react"
import { defineConfig } from "vitest/config"

// Tests are kept apart from the app's vite.config.ts, so nothing about them reaches the production build.
export default defineConfig({
  plugins: [react()],
  resolve: { alias: { "@": resolve(import.meta.dirname, "./src") } },
  test: {
    environment: "jsdom",
    include: ["test/**/*.test.{ts,tsx}"],
    setupFiles: ["test/setup.ts"],
    coverage: {
      provider: "v8",
      include: ["src/pages/Workouts.tsx", "src/pages/HevyRoutine.tsx", "src/pages/MakePlan.tsx", "src/pages/plan-day.tsx", "src/pages/PainCheck.tsx", "src/pages/Recovery.tsx", "src/pages/WorkoutPlanner.tsx", "src/pages/WeeklyCheckin.tsx", "src/pages/WorkoutPreferences.tsx", "src/pages/GoalSuggest.tsx", "src/components/note-dialog.tsx"],
      reporter: ["text"],
    },
  },
})
