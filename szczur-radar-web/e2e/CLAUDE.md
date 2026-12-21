# e2e — Playwright end-to-end flows

Playwright Test on the production build (`vite preview`), `/api/*` answered by `dev/mock-api.js` in the test's process. Runner, seed and commands: `context/foundation/test-stack.md`, section `## E2E`.

## Local rules

- Write new tests through `/10x-e2e`; every new SPA flow gets one.
- Import `test` and `expect` only from `./fixtures.ts`, never from `@playwright/test`: it installs a fresh mock per test and stops the clock at `FIXED_NOW` in the browser and the mock.
- Set mock modes with `test.use({ modes: { AUTH: 'anonymous' } })`, typed by `src/contract/mockModes.ts`. A new mode is an entry in the mock's `MODE_VALUES` and in `MOCK_MODE_VALUES`, a case in `src/contract/mockApi.test.ts` and a line in the mock's header.
- `Date` stands still while timers run, so polling works but a `Date` difference never grows: a test that needs time to pass moves it with another `page.clock.setFixedTime`.
- Locate by role, label (`exact: true`) and text, scoped to `banner`, `main` or a named region; no CSS selectors, XPath or `waitForTimeout`.
- Name each test, in Polish like its siblings, after the risk it guards (see `feed.spec.ts`).

## Running

- `npm run e2e` builds the app, serves it on `E2E_PORT` (default 4173) and runs Chromium; once per Playwright version `npx playwright install chromium`.
- One spec: `npm run e2e -- e2e/feed.spec.ts`.
- CI job `web-e2e` runs them in the pinned Playwright image and keeps the report as an artifact when red.
