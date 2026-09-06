import { defineConfig } from '../frontend/node_modules/@playwright/test/index.mjs';
export default defineConfig({
  testDir: '.', testMatch: 'ui.spec.mjs', timeout: 45000, expect: { timeout: 10000 },
  workers: 1, fullyParallel: false,
  outputDir: '../output/playwright/test-results',
  reporter: [['list'], ['json', { outputFile: '../output/playwright/results.json' }]],
  use: {
    baseURL: process.env.UI_BASE_URL || 'http://localhost:5173',
    viewport: { width: 1440, height: 1000 },
    reducedMotion: 'reduce',
    launchOptions: process.env.PLAYWRIGHT_CHROME === 'true' ? { channel: 'chrome' } : {},
    trace: 'retain-on-failure', screenshot: 'only-on-failure',
  },
});
