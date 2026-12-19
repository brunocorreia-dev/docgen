import { existsSync } from 'node:fs';
import { defineConfig, devices } from '@playwright/test';

/**
 * Prefer a locally installed Chrome/Chromium binary when present (avoiding extra downloads
 * in air-gapped or local-first environments), falling back to Playwright's managed Chromium.
 */
function resolveChromeExecutable(): string | undefined {
  if (process.env.PLAYWRIGHT_USE_BUNDLED === 'true') return undefined;
  const candidates = [
    process.env.PLAYWRIGHT_CHROME_PATH,
    '/usr/bin/google-chrome',
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
  ].filter((value): value is string => Boolean(value));

  return candidates.find((candidate) => existsSync(candidate));
}

const executablePath = resolveChromeExecutable();

export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  expect: {
    timeout: 8_000,
  },
  fullyParallel: true,
  retries: process.env.CI ? 1 : 0,
  reporter: [['list']],
  use: {
    baseURL: 'http://127.0.0.1:4174',
    trace: 'retain-on-failure',
    launchOptions: executablePath ? { executablePath } : undefined,
  },
  projects: [
    {
      name: 'chromium',
      use: {
        ...devices['Desktop Chrome'],
        viewport: { width: 1280, height: 800 },
      },
    },
  ],
  webServer: [
    {
      // Development server in explicit Demo Mode for multi-domain UI journey coverage.
      command: 'VITE_DOCGEN_DATA_MODE=demo npx vite --host 127.0.0.1 --port 4174 --strictPort',
      url: 'http://127.0.0.1:4174',
      reuseExistingServer: !process.env.CI,
      timeout: 30_000,
    },
    {
      // Production preview server (PROD=true forces strict live mode — no demo fallback).
      command: 'npx vite preview --host 127.0.0.1 --port 4175 --strictPort',
      url: 'http://127.0.0.1:4175',
      reuseExistingServer: !process.env.CI,
      timeout: 30_000,
    },
  ],
});
