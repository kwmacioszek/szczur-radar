No edits made. This plan comes from the rule files (`szczur-radar-api/CLAUDE.md`, `src/contract/CLAUDE.md`, `e2e/`, `visual/`, `components/`, `.github/`) and from how `GET /api/admin/assessment-quality` is wired today. I use `<x>` as a placeholder for your route.

## Before coding
- **PRD:** look up the FR's priority in `context/foundation/prd.md`. Build `must-have` work only; `nice-to-have` only if you asked for it. Flag any conflict with the PRD rather than resolving it quietly.
- **Process:** one issue (`S-NN` if this is a slice) and one branch `feature/<change-id>` from a freshly fetched `origin/main`. The change folder goes in the first commit. One PR with `Refs #<issue>` in its body. Comment on the issue at start, at milestones and on blockers. Only a human merges.

## Part A: a `@Nullable` field on an existing response record

| File | Change |
|---|---|
| `szczur-radar-api/.../<feature>/api/<Controller>.java` | Add a component to the nested response record, annotated with `@Nullable` (jspecify), and fill it in |
| A Flyway migration `V<n>__…sql` + the entity (only if the value is stored) | Hibernate is `ddl-auto=none`, so an entity change needs a migration. `JpaSchemaIT` checks it. Follow `db/migration/CLAUDE.md` |
| The enum, a `CHECK`, the `ClosedSetsIT` registry, and `rules.json` `values` (only if the field is a closed set) | `SpaRulesTest` and `rules.test.ts` compare `rules.json` against both sides |
| `szczur-radar-web/src/contract/<file>.json` (every file of that record) | Add the field |
| `src/contract/samples.ts` | Update the matching `SAMPLES` entries (`shapes.test.ts` fails if the file and sample differ) |
| `src/api/<module>.ts` | Add the TS field as `T \| null`, never `?:` (`responseTypes.test.ts`) |
| A second contract file, or a `KNOWN_GAPS` entry with its reason | `ContractVariantsTest` needs the field `null` in at least one file and non-null in at least one. A new file also needs its entry in `ContractRegistry.SHAPES` and its sample |
| `dev/mock-api.js` | The mock must return the field. `mockApi.test.ts` checks the mock's answer against the contract files |
| `ROUTES` in `mockApi.test.ts` + mock mode (only if you add a variant file) | Add the file's ref under its route. A new mode goes into the mock's `MODE_VALUES`, `MOCK_MODE_VALUES` in `mockModes.ts`, a case in `mockApi.test.ts` and a line in the mock's header |
| The controller's `*IT` | Assert the field for both its null and non-null case |

All of these files go in one PR (contract rule: file, sample and TS type together).

## Part B: a new route `GET /api/admin/<x>`

| File | Change |
|---|---|
| A new controller (or a method on an existing one) | Use `@RequestMapping`/`@GetMapping` only; a `RouterFunction` bean fails. Keep it under `/api/admin/`. It is not public, so `SecurityConfig` and `PUBLIC_ROUTES` don't change |
| `<Controller>IT.java` | Test the response body. If it reads an external service, use a real payload in `src/test/resources/fixtures/<service>/`. A test that waits on threads or time also goes into PIT's `excludedTestClasses` in `pom.xml` |
| `ContractRegistry.java` | Add a `type("…$<Record>")` constant and `shapes.put("GET /api/admin/<x>", …)`. `ContractRoutesIT` fails if a mapped route is in neither `SHAPES` nor `NOT_READ_BY_SPA` |
| `src/contract/<x>.json` (+ variant files) | Add the contract file. Any `@Nullable` fields or lists need both variants, or a `KNOWN_GAPS` entry, as in Part A |
| `src/contract/samples.ts` | Add a typed sample for each file in `SAMPLES` |
| `src/api/<module>.ts` | Add the response type (no `?:`) and the fetch function, through the REST client only (FR-032) |
| `dev/mock-api.js` | Add a handler for the route and document it in the header comment, as the existing routes are |
| `mockApi.test.ts` | Add a `ROUTES` entry with file refs. An error mode gets an error row like the `quality: error` one. The 401/403 rows for admin routes come from `ROUTES` automatically |
| `mockModes.ts` + the mock's `MODE_VALUES` | Only if you add modes |
| SPA view (if new) | Make it a child of `AppShell` in `src/router/index.ts` with `meta.section`/`meta.column`, and no own `<main>`. Use `LoadingState`/`EmptyState`/`ErrorState`/`PagerNav` and existing components. Style with tokens only (`CLEANED` in `styleContract.test.ts`). Look follows `ui-design.md`. A new colour role goes into `pairs.json` and then `contrastPairs.json` |
| `e2e/<x>.spec.ts` | One spec for the new flow, written through `/10x-e2e`: `fixtures.ts` imports, role/label/text locators, named in Polish after the risk |
| `visual/targets.ts` `VIEWS` (+ `STATES`) + baselines | Add the new view. Run `npm run visual:update` in Docker; it fails once, then passes. The PR body says which baseline groups changed |
| `scenario/PrEnvScenariosIT` | Only if this is a PR-env check the fakes can replay. Record with the key from the shell only |
| `AlertEvent` via `OperatorAlertQueue` | Only if the route adds an error path nothing else reports |

## Guards that run without changes
- `AdminRoleIT.everyAdminRouteRejectsPlainUsers` finds the route through `MappedRoutes` with no list, and expects 403 `{"detail":"forbidden"}` for a plain user.
- `AuthorizationCompletenessIT` checks that the route is deny-by-default.
- `ContractVariantsTest` also checks that the files in `src/contract/` are exactly the files in the registry, with exactly the record's JSON names.
- `ContractRoutesIT` checks `SHAPES` and `NOT_READ_BY_SPA` against the mapped routes.
- The `mockApi.test.ts` coverage check fails for any contract file without a route in `ROUTES` (or a `NOT_COVERED` entry with a reason).

## Commands
- `cd szczur-radar-api && ./mvnw -B verify` (needs Docker; includes `ContractVariantsTest`, `SpaRulesTest`, `ContractRoutesIT` and PIT). Kill any surviving mutant or register it in `mutation/AcceptedMutants`.
- `cd szczur-radar-web && npm test` (includes `src/contract`), `npm run build`, `npm run e2e`, `npm run visual:docker`.
- No CI job runs `design-check app`. Run it yourself only if the design, `style.css`, `contrastPairs.json`, the icon sprite or `public/fonts/` changed.
- Manual screenshots against `dev/mock-api.js`: both themes, 375 px, all 7 states, each shot or N/A with a reason.
- Get CI and the PR env green, then hand over. No merge while a pipeline run is `RUNNING` or between 00:30 and 01:30 UTC. Close the issue only after checking production.

## No changes needed
- `ci.yml` (unless you add a CI job).
- Railway variables (unless you add a configuration variable).
- `REPOSITORY_GUIDELINES.md` and `CLAUDE.md` files (no new repo-wide rule).
- No public route, so no `PUBLIC_ROUTES` entry on either side.

One wiring gap to watch: if the SPA starts reading an existing contract file from the new route, nothing reports it missing. You'd have to add it to `ROUTES` and `SHAPES` by hand (`src/contract/CLAUDE.md:10`).
