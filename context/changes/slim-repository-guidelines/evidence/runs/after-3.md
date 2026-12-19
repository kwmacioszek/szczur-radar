I have the rules and the guard tests. Here's the plan.

# Plan: a new `@Nullable` field on a response record, plus `GET /api/admin/<x>`

## 0. Before any code (repo-wide rules, `REPOSITORY_GUIDELINES.md`)
- Find the FR in `context/foundation/prd.md` and check its priority. Do `must-have` work first; do `nice-to-have` only if you asked for it. If the new field or route contradicts the PRD, flag it.
- Work on branch `feature/<change-id>`, cut from a freshly fetched `origin/main`. The change folder `context/changes/<change-id>/` goes in the first commit. Use one issue (`S-NN` if this is a slice), one PR with `Refs #<issue>`, and comment on the issue at start, at milestones and at blockers.
- Never edit or reformat `context/`, and never write to `context/archive/`.
- Only a human merges. Get CI and the PR env green, then hand it over.

## 1. The `@Nullable` field on an existing response record

**Files to change**
| File | Change |
|---|---|
| `szczur-radar-api/src/main/java/pl/szczurradar/api/<feature>/…Response.java` | Add the component with `org.jspecify.annotations.Nullable` |
| Where the value comes from (service, entity, query) | Fill it in. If it's a new column: an entity change plus a Flyway migration in `src/main/resources/db/migration/` (follow that directory's `CLAUDE.md`) |
| `szczur-radar-web/src/contract/<file>.json` (the existing contract file) | Add the field |
| A second variant file in `src/contract/` (e.g. `<file>-<variant>.json`), or a `KNOWN_GAPS` entry | One file where the field is `null` and one where it isn't |
| `szczur-radar-web/src/contract/samples.ts` | Update the typed sample for each file, and add a `SAMPLES` entry for a new variant file |
| `szczur-radar-web/src/api/<feature>.ts` | Add the field as `T \| null`, **never `?:`** |
| `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java` | Add a `SHAPES` entry if you added a new variant file |
| `szczur-radar-web/dev/mock-api.js` | Return the field. If there's a new variant: add a mock mode in `MODE_VALUES`, `MOCK_MODE_VALUES` in `src/contract/mockModes.ts`, a case in `mockApi.test.ts` and a line in the mock's header |
| The record's IT (e.g. `…/posts/api/OverviewApiIT.java`) | Add a case that makes the API produce both the null and the non-null variant, with `ContractFiles.assertMatches(body, "<file>.json")` for each |
| The view or component that shows the field, plus its `*.test.ts` | Render the `null` case explicitly |

**Rules and guards**
- **One PR** must change the contract file, its sample and the TS type (`src/contract/CLAUDE.md`).
- **`ContractVariantsTest`**: every `@Nullable` component must appear as `null` in one file and as non-null in another, or have a `KNOWN_GAPS` entry with a reason. If the field is a list, it must be empty in one file and non-empty in another.
- **`shapes.test.ts`**: fails if a contract file and its sample are missing or differ.
- **`responseTypes.test.ts`**: fails on any `?:` field.
- **`mockApi.test.ts`**: the mock must match the contract files, and its modes must match `MOCK_MODE_VALUES` both ways.
- **`ContractFiles.assertMatches`** in the ITs checks the real JSON against the file (instants are masked).
- If it's a new column: **`JpaSchemaIT`** (Hibernate uses `ddl-auto=none`).
- If it's a closed set of values: use an enum, a `CHECK` constraint and an entry in the `ClosedSetsIT` registry.
- If it's a rule copied between the API and the SPA (limits, values, error codes): update `rules.json` and both sides, guarded by `SpaRulesTest` and `rules.test.ts`.
- UI: tokens and `src/components/` only (`styleContract.test.ts`), and `LoadingState`/`EmptyState`/`ErrorState`. Changing an existing view goes through `/10x-ui`. Take manual screenshots of the 7 states, both themes, at 375 px. If a baseline changes, run `npm run visual:update` locally, because CI never writes baselines.

## 2. New `GET /api/admin/<x>` that the SPA reads

**Files to change**
| File | Change |
|---|---|
| A new or existing `@RestController` in the feature package | `@GetMapping("/api/admin/<x>")`. Use `@RequestMapping` only; a `RouterFunction` fails a test |
| The new response record (package-private) | Mark nullable components `@Nullable`; section 1's variant rule applies here too |
| `config/SecurityConfig.java` | **No change.** Deny-by-default plus the `/api/admin/**` admin rule already cover it. Don't add it to `PUBLIC_ROUTES` |
| `szczur-radar-web/src/contract/<x>.json` (+ variant files) | The new contract file |
| `szczur-radar-web/src/contract/samples.ts` | Its `SAMPLES` entry |
| `…/api/contract/ContractRegistry.java` | A `SHAPES` entry (route → file → record binary name) |
| `szczur-radar-web/src/contract/mockApi.test.ts` | The route in `ROUTES` |
| `szczur-radar-web/dev/mock-api.js` | A handler, plus any modes (header line, `MODE_VALUES`, `mockModes.ts`) |
| `szczur-radar-web/src/api/<feature>.ts` (+ `.test.ts`) | The fetch function and response type (no `?:`) |
| A new `…IT.java` in the feature's `api` test package | Behaviour, plus `ContractFiles.assertMatches` per contract file |
| `szczur-radar-web/src/views/admin/…` (`adminPanel.ts`, a view + `*.test.ts`) | The admin UI. A new view is a child of `AppShell` in `src/router/index.ts`, with `meta.section` and `meta.column`, and no `<main>` or width container of its own |
| `szczur-radar-web/e2e/<flow>.spec.ts` | A new SPA flow, written through `/10x-e2e` |
| `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java` | Only if the PR-env check can be replayed with the fakes |

**Rules and guards**
- **`AdminRoleIT.everyAdminRouteRejectsPlainUsers`** finds the route from the mappings automatically, so no list needs editing. A plain user must get 403 `{"detail":"forbidden"}`. Watch for a route with side effects or an external call reached during that walk (see the `/api/admin/llm/check` note in the test).
- **`AuthorizationCompletenessIT`**: the route must not be public.
- **`ContractRoutesIT`**: every mapped `/api/` route must be in `SHAPES` or in `NOT_READ_BY_SPA`. Missing the `SHAPES` entry fails it.
- **`ContractVariantsTest`**, **`shapes.test.ts`**, **`responseTypes.test.ts`** and **`mockApi.test.ts`** apply as in section 1. One catch: if the SPA reads the new route but it answers with an existing contract file, you must add it to `ROUTES` and `SHAPES` by hand, because no test notices it's missing.
- **FR-032**: the SPA calls only this REST route. No database access or LLM calls from the browser.
- If the route can fail in a way nothing else reports: add its own `AlertEvent` raised through `OperatorAlertQueue`.
- If the handler runs work in parallel: give it its own executor.
- If the new IT waits on threads or time: add it to PIT's `excludedTestClasses` in `pom.xml`. Kill any surviving mutant or register it in `mutation/AcceptedMutants`.
- External payloads used by the IT go in `src/test/resources/fixtures/<service>/` as real payloads.
- Never log secrets.
- E2E: import `test`/`expect` from `e2e/fixtures.ts` only, set modes with `test.use({ modes })`, locate by role, label or text (no CSS selectors or `waitForTimeout`), and name the test in Polish after the risk it guards.

## 3. Checks before handing over
- `cd szczur-radar-api && ./mvnw -B verify` (needs Docker). Quick run: `./mvnw -B test -Dtest='ContractVariantsTest,SpaRulesTest'`.
- `cd szczur-radar-web && npm test` (including `npm test -- src/contract`), `npm run build`, `npm run e2e`, `npm run visual:docker`.
- Run `design-check app` only if you touch `style.css`, tokens, icons or fonts. No CI job runs it.
- CI (`.github/workflows/ci.yml`) needs no edits; don't add a job or path filters. Then get the PR env green, hand over for a human merge, and close the issue only after checking in production.

**Not needed here:** no Railway variable (so no `preserve()` or `variables.ignore`), no `rules.json` change unless a copied rule changes, and no new data source rules.
