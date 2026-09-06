import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir: "../tests",
  testMatch: "ui-v2.spec.mjs",
  timeout: 60000,
  expect: { timeout: 15000 },
  workers: 1,
  outputDir: "../output/playwright/v2-results",
  reporter: [
    ["list"],
    ["json", { outputFile: "../output/playwright/v2-results.json" }],
  ],
  use: {
    actionTimeout: 15000,
    baseURL: process.env.UI_BASE_URL || "http://localhost:5173",
    viewport: { width: 1440, height: 1000 },
    reducedMotion: "reduce",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
});
