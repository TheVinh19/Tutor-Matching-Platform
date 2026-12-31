import { defineConfig } from "@playwright/test";

// Against the throwaway stack of infra/compose.e2e.yaml, never against "giasu": the tests make accounts, move money and shift the clock.
export default defineConfig({
  testDir: "tests/e2e",
  globalSetup: "./tests/e2e/ready.ts",
  outputDir: ".next/e2e",
  timeout: 120_000,
  expect: { timeout: 15_000 },
  workers: 1, // one clock for everybody
  reporter: "list",
  use: {
    actionTimeout: 30_000,
    baseURL: process.env.E2E_WEB ?? "http://localhost:13000",
    channel: process.env.E2E_BROWSER ?? "msedge", // comes with Windows, so nothing to download
    locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh", viewport: { width: 1280, height: 900 },
    screenshot: "only-on-failure",
  },
});
