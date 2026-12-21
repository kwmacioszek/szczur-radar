Plan only; I haven't edited anything. The rules below come from `REPOSITORY_GUIDELINES.md`, and I checked them against the guard classes (`ContractRegistry`, `ContractVariantsTest`, `mockApi.test.ts`). `<Record>`, `<field>` and `<x>` are placeholders.

## 0. Before any code
- **PRD priority:** look up the FR's priority in `context/foundation/prd.md`. Build `must-have` items first, and `nice-to-have` ones only when asked. If the code would contradict the PRD, flag it.
- **Change setup:** create `context/changes/<change-id>/` (`change.md`, `research.md`, `plan.md`). Then:
  - Branch `feature/<change-id>` off a freshly fetched `origin/main`.
  - Use the existing `S-NN` issue, or open a new `<change-id>: …` issue.
  - The change folder goes in the branch's first commit.
  - The PR body carries `Refs #<issue>`. Only a human merges.

## A. `@Nullable` field on a response record the SPA reads

**Files to change**
1. **API record:** add `@Nullable <field>` to the record in its controller package (e.g. `posts/api/...`). Fill it in the controller or service.
2. **Database (only if the value is stored):**
   - A new Flyway migration `V<n+1>__*.sql`. Never edit a deployed migration.
   - Update the entity. `JpaSchemaIT` checks it against the migrated schema.
   - If it is a stored enum: a `CHECK` equal to the enum's values, plus an entry in `persistence/ClosedSetsIT`'s registry.
   - If it is a new table: classify it in `tools/db-backup/tables.sh`, otherwise `db-backup-test` goes red.
3. **Contract JSON:** update every `szczur-radar-web/src/contract/*.json` that holds this record, i.e. the files `ContractRegistry.SHAPES` maps to its type.
4. **The `null` / non-null variant:** `ContractVariantsTest` needs the field `null` in at least one file and non-null in another.
   - Seed both in the ITs that write those files (via `ContractFiles.assertMatches`). This may mean a second file for the same route, plus its `SHAPES` entry and its sample.
   - If no test can produce one of the two values, add an entry to `ContractVariantsTest.KNOWN_GAPS` with the reason. A gap that later gets covered turns red.
5. **SPA sample:** update `src/contract/samples.ts` for each changed or new file, and its `SAMPLES` map for a new file. `shapes.test.ts` fails on a sample without a file, a file without a sample, or a mismatch.
6. **SPA type:** in `src/api/<area>.ts`, add `<field>: T | null`, never `<field>?:`. `responseTypes.test.ts` scans for optional fields.
7. **Mock:** `dev/mock-api.js` must send the key. `src/contract/mockApi.test.ts` compares the mock's keys and types exactly with the contract files.
8. **Shared rules (only if the field brings one):**
   - A new enum with a label goes in `rules.json` `values`, in the Java enum's order. `SpaRulesTest` derives the reachable enums both ways, and `rules.test.ts` checks the labels and TS unions.
   - A new limit goes in `limits`, a new error code in `errorCodes`.
9. **UI that shows the field:**
   - Use the shared components in `src/components/`, tokens only, no literals (the `styleContract.test.ts` scan).
   - Update the visual baselines with `npm run visual:update` and say in the PR body which groups changed and why.
   - Add an E2E test if it is a new flow, and go through `/10x-ui` for an existing view.
10. **Docs:** mention the field in `REPOSITORY_GUIDELINES.md` if it changes a documented rule.

**Guards that apply:** `ContractVariantsTest`, `ContractRoutesIT`, the IT that writes each file, `shapes.test.ts`, `responseTypes.test.ts`, `mockApi.test.ts`, `SpaRulesTest` / `rules.test.ts`, `JpaSchemaIT` and `ClosedSetsIT` (if stored), `db-backup-test` (if there's a new table), `npm run build` (vue-tsc), and the web E2E and visual tests.

## B. New route `GET /api/admin/<x>` read by the SPA

**API**
1. **Controller:** a `@RestController` with `@GetMapping("/api/admin/<x>")`, in its feature package's `api/` (e.g. `<feature>/api/<X>Controller.java`).
   - Use `@RequestMapping`, never a `RouterFunction`, which turns `AuthorizationCompletenessIT` red.
   - It returns a record; closed sets are enums.
   - Errors use existing `ErrorCode`s. A new code is an enum value plus `rules.json` `errorCodes`.
   - Paging goes through `PageLimits.MAX_SIZE`.
2. **Security:** nothing to add. `SecurityConfig` denies by default, and `/api/admin/**` is already admin-only.
   - Do **not** add it to `PUBLIC_ROUTES`.
   - `AuthorizationCompletenessIT` (401 without a session) and `AdminRoleIT` (403 for a plain user) find the route automatically and need no list change.
3. **Contract:**
   - New `src/contract/<x>.json`, written and pinned by the route's IT through `ContractFiles.assertMatches`. `AssessmentQualityControllerIT` is a good template.
   - A `SHAPES` entry in `contract/ContractRegistry.java` (`shapes.put("GET /api/admin/<x>", List.of(new Shape("<x>.json", X_TYPE)))`, around line 86) plus a `type(...)` constant.
   - `ContractRoutesIT` checks mapped routes against `SHAPES` + `NOT_READ_BY_SPA` both ways, and `ContractVariantsTest` checks that the directory's files equal the registry.
   - Every `@Nullable` or `List` component of the response needs the variants from step A4: more files or `KNOWN_GAPS`.
4. **Tests:**
   - A `<X>ControllerIT` (`@SpringBootTest`, `MockMvcTester`, Testcontainers) for the behaviour.
   - Unit tests `*Test` for the logic.
   - If the logic sits in a PIT-mutated core class (profile `mutation` in `pom.xml`), surviving mutants get killed or entered in `AcceptedMutants` (`równoważny:` / `obronny:` / `tekst:`).
   - If the route's read can be replayed with the fakes, add a scenario to `scenario/PrEnvScenariosIT` instead of a manual PR-env step.
   - For a heavy read on posts or targets, consider `measurement/ReadCostProbe`.
5. **Persistence (if any):** the same migration, `tables.sh` and `ClosedSetsIT` rules as step A2.

**SPA**
6. **Client:** a fetch function in `src/api/<area>.ts` (or a new file) through `src/api/client.ts`, with response types that have no `?:` fields. Add a unit test like `pipeline.test.ts`.
7. **Sample:** the new file in `src/contract/samples.ts` and its `SAMPLES` map.
8. **Mock:**
   - Add a route in `dev/mock-api.js` and an entry in `ROUTES` of `src/contract/mockApi.test.ts`. A contract file with no route is red, and the session rows (401 / 403) come from `ROUTES`.
   - A new mock mode needs: the mock's `MODE_VALUES`, `MOCK_MODE_VALUES` in `src/contract/mockModes.ts`, a case in `mockApi.test.ts`, and a line in the mock's header.
9. **Shared rules:** a new enum, limit, error code or page-size constant goes in `rules.json`. A page size is a named constant within `limits.pageMaxSize`, which `rules.test.ts` checks.
10. **View (if the SPA shows it):**
    - A child route of `/admin` in `src/router/` with `meta.section: 'admin'` and `meta.column`.
    - A view in `src/views/admin/` and a link in `AdminPartsNav` in `AdminPanelView.vue`.
    - Built from the design in `context/foundation/ui-design.md` and its prototype, using `LoadingState`, `EmptyState`, `ErrorState`, `PagerNav` and `DataTable`.
    - Any new shared component goes on the kitchen sink.
    - Check `src/router/screens.ts` and `scroll.ts` if it shares a screen with another route.
11. **E2E:** a new flow gets a Playwright test in `e2e/` through `/10x-e2e`. It uses the fixtures from `e2e/fixtures.ts` and role/label locators.
12. **Visual:**
    - A `VIEWS` entry in `visual/targets.ts`, then `npm run visual:update` (the first run is red once, by design).
    - Any new hover or focus state goes in `STATES`.
    - axe must pass, and `baselines.spec.ts` checks that baselines and targets match.
    - Manual screenshots for the 7 states the baselines don't cover.
    - `design-check app` if design copies change.

**Docs:** `REPOSITORY_GUIDELINES.md` (the package's role, the admin panel's parts), and `context/deployment/deploy-plan.md` only if operations change.

## Gates to run
- `cd szczur-radar-api && ./mvnw -B verify`, plus `./mvnw -B -Pmutation test` if core classes changed.
- `cd szczur-radar-web && npm test && npm run build && npm run e2e && npm run visual:docker`.
- CI also runs `db-backup-test` (migration) and `api-container-smoke`.

If you want, I can turn this into `context/changes/<change-id>/plan.md` once you name the record, the field and `<x>`.
