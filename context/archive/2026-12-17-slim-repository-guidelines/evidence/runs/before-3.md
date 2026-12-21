This is a plan only. Nothing has been edited. Each file below follows a rule in `REPOSITORY_GUIDELINES.md`, and I checked the paths in the repo (`contract/`, `src/contract/`, `src/api/`, `auth/*IT`, `dev/mock-api.js`).

## 0. Before code (process)
- **Priority:** check the FR's priority in `context/foundation/prd.md`. If the code contradicts it, say so rather than fixing it quietly.
- **Plan files:** create `context/changes/<change-id>/` with `change.md`, `research.md`, `plan.md` and `plan-brief.md`, via `/10x-new` → `/10x-plan`. Unattended execution needs an approved `plan.md`.
- **Branch:** `feature/<change-id>` from a freshly fetched `origin/main`.
- **Issue and PR:** one issue (`S-NN` or `<change-id>: …`) and one PR with `Refs #<issue>`. The change folder goes in the first commit.

## A. `@Nullable` field on a response record the SPA reads

**API (`szczur-radar-api/`)**
1. **The record:** add the component with `@Nullable`.
2. **Where the value comes from:**
   - If it's computed, change the service or query that fills it.
   - If it's stored, add a Flyway migration `src/main/resources/db/migration/V<n>__*.sql`. Never edit a migration that's already deployed.
   - Update the JPA entity, which `JpaSchemaIT` validates.
   - If the stored value is an enum, the column needs a `CHECK` equal to its values plus an entry in the `persistence/ClosedSetsIT` registry, and the converter goes in `persistence/converters/`.
   - A new table also needs its classification in `tools/db-backup/tables.sh`, or `db-backup-test` goes red.
3. **`contract/ContractVariantsTest`:** the new component must be `null` in at least one contract file and non-null in another. Seed both variants through an IT that writes the files (`ContractFiles.assertMatches`). If no test can produce one of them, add a `KNOWN_GAPS` entry with the reason. An entry that's no longer needed is red.
4. **Enum or closed set:** if the field's type is an enum the SPA labels, `SpaRulesTest` requires it in `rules.json` `values`, in Java enum order.
5. **Core classes:** if the logic sits in a core class on the PIT list, `./mvnw -Pmutation test` and `SurvivingMutantsTest` apply. Kill any survivor with a test, or add an `AcceptedMutants` entry prefixed `równoważny:`, `obronny:` or `tekst:`.
6. **If the route is also in `/internal/**`:** update `tools/pipeline-trigger/fixtures/api/` or `tools/deploy-gate/fixtures/api/` together with `test.sh`.

**SPA (`szczur-radar-web/`)**

7. **Contract file:** update the record's `src/contract/<file>.json`. Every file that contains the record needs the key, including the variant files.
8. **Sample:** update the typed sample in `src/contract/samples.ts`. `shapes.test.ts` is red if the file and the sample differ.
9. **TS type:** add the field to `src/api/<x>.ts` as `field: T | null`, never `field?:`. `responseTypes.test.ts` scans for that.
10. **Mock:** make `dev/mock-api.js` send the key with both variants. `src/contract/mockApi.test.ts` compares the keys exactly. A new mock mode for it goes in both `MODE_VALUES` and `src/contract/mockModes.ts` `MOCK_MODE_VALUES`, plus a test case and a header line.
11. **UI, if the field is shown:**
    - Use the components in `src/components/`, the tokens from `style.css` and no literals (the `styleContract.test.ts` `CLEANED` scan).
    - A new shared component goes on the kitchen sink.
    - Update the F-06 baselines (`npm run visual:update`) and say which groups changed in the PR body.
    - Add an E2E test for a new flow.
    - Cover the 7 states with screenshots or an N/A.
    - Work on an existing view goes through `/10x-ui`.

## B. New admin route `GET /api/admin/<x>` the SPA reads

**API**
1. **Controller:** a `@RequestMapping` controller in its feature package's `api/` with `@GetMapping("/api/admin/<x>")`, never a `RouterFunction`.
   - **Session:** deny-by-default in `config/SecurityConfig` already covers it. Don't permit it, and don't add it to `PUBLIC_ROUTES`. `AuthorizationCompletenessIT` checks it's 401 without a session.
   - **Role:** `AdminRoleIT` checks it's 403 for a plain user. It finds the route by itself, with no list to keep.
2. **Response record:** closed sets are enums. Errors go through `{"detail":code}`. A new error code goes in `ErrorCode` and `rules.json` `errorCodes`, and the SPA's `ApiError.detail` union follows from it.
3. **Paging:** if the route is paged, use `PageLimits.MAX_SIZE` (`limits.pageMaxSize`). A new SPA page-size constant goes under `rules.test.ts`.
4. **`contract/ContractRegistry.SHAPES`:** add an entry linking the route to its file(s) and Java type. `ContractRoutesIT` is red if a mapped route is in neither `SHAPES` nor `NOT_READ_BY_SPA`, or in both.
5. **IT:** an IT that calls the route as an admin and pins the body with `ContractFiles.assertMatches`. UUIDs and instants are masked.
   - The `@Nullable` and `List` variant rules from A.3 apply to every component of the new record. Lists need to be non-empty at least once.
   - `ContractVariantsTest` also checks the directory's files equal the registry's.
6. **Enums:** every enum the new response reaches must be in `rules.json` `values`, and the reverse (`SpaRulesTest`).
7. **If the route reads posts or targets:** it reads the facts (`posts.investment`, `post_targets`), never the assessments' JSON. "Latest ok" is only `AssessmentRepository.findLatestOk`. Measure a heavy read with `measurement/ReadCostProbe`.
8. **PrEnvScenariosIT:** if the PR-env verification includes this route, add it as a scenario in `scenario/PrEnvScenariosIT`.

**SPA**

9. **Contract file:** a new `src/contract/<x>.json`, which the IT writes and checks.
10. **Sample:** a sample in `samples.ts` plus its key in the `SAMPLES` map (`shapes.test.ts` works both ways).
11. **Client:** a TS type and fetch function in `src/api/<feature>.ts`, through `src/api/client.ts` only, with no `?:` fields. Add a `*.test.ts` beside it.
12. **Mock:** a route in `dev/mock-api.js`, with `/api/admin/` session and role behaviour as the API's, plus a header note.
    - **`ROUTES`:** add a row to `ROUTES` in `src/contract/mockApi.test.ts`. A contract file without a route is red, and the 401/403 session rows come from `ROUTES`. If an existing file is reused, the row and the `SHAPES` entry are added by hand, since nothing detects a missing one.
13. **View:**
    - It goes under `/admin` in `src/router/` as a child route with `meta.section: 'admin'` and `meta.column`, in `src/views/admin/`.
    - Add an `AdminPartsNav` item in `AdminPanelView.vue` if it's a panel part.
    - Use `LoadingState`, `EmptyState`, `ErrorState` and `PagerNav`, with no `<main>` or width container of its own.
    - If the bell or freshness shouldn't reload on in-screen navigation, update `src/router/screens.ts` and `src/router/scroll.ts`.
14. **E2E:** a spec in `e2e/` using `e2e/fixtures.ts`, role and label locators only, named after the risk (via `/10x-e2e`).
15. **Visual:** a `VIEWS` entry in `visual/targets.ts`, plus `STATES` for hover and focus. Run `npm run visual:update`; the first run is red once because of the baselines guard. axe runs on the new view.

## Gates to run
- **API:** `./mvnw -B verify` (needs Docker) and `./mvnw -B -Pmutation test` if core classes changed.
- **Web:** `npm test`, `npm run build`, `npm run e2e` and `npm run visual:docker`.
- **Database:** `tools/db-backup/test.sh` if there's a migration.
- **Design:** `tools/design-check app` if the design or tokens changed.
- **CI:** the same jobs in CI.

After that, verify in the PR env and hand the merge to a human; agents never merge to `main`.
