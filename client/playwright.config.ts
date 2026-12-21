import { defineConfig, devices } from "@playwright/test";

const windows = process.platform === "win32";

/**
 * Browser tests on the exported web build against the real backend, which runs on a throwaway
 * embedded PostgreSQL (E2eServer). Neither server is ever reused: whatever already runs on port
 * 8080 could be a development backend connected to Supabase, so Playwright refuses to start then.
 */
export default defineConfig({
  testDir: "e2e",
  // The tests share one salon and take the first free time, so they run one after another.
  workers: 1,
  forbidOnly: !!process.env.CI,
  reporter: process.env.CI ? [["list"], ["html", { open: "never" }]] : "list",
  use: {
    ...devices["Desktop Chrome"],
    baseURL: "http://localhost:8081",
    timezoneId: "Asia/Kolkata",
    trace: "retain-on-failure",
  },
  webServer: [
    {
      command: windows ? ".\\gradlew.bat bootTestRun --console=plain" : "./gradlew bootTestRun --console=plain",
      cwd: "../backend",
      // Answers only once Glow Salon exists.
      url: "http://localhost:8080/api/public/salons/glow",
      timeout: 300_000,
      reuseExistingServer: false,
    },
    {
      command: "npx expo export --platform web && node e2e/serve.mjs",
      env: { EXPO_PUBLIC_API_URL: "http://localhost:8080" },
      url: "http://localhost:8081",
      timeout: 300_000,
      reuseExistingServer: false,
    },
  ],
});
