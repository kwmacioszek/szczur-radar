This is a plan only; I haven't edited anything. `<x>` stands for your route name and `Foo` for the record. I checked the guard files that exist: `ContractRegistry`, `ContractVariantsTest` (`KNOWN_GAPS`), `AdminRoleIT`, `AuthorizationCompletenessIT`, `mockApi.test.ts` and `samples.ts`. As a model I used how the existing admin route `GET /api/admin/posts/failed` is registered in each of them.

## 0. Before any code (process rules)
- **PRD priority:** check the FR's priority in `context/foundation/prd.md` first. Build it only if it is `must-have`, or a `nice-to-have` that was explicitly asked for. If the code would contradict the PRD, flag it instead of resolving it in code.
- **Change folder:** create `context/changes/<change-id>/` (`change.md`, `research.md`, `plan.md`) through `/10x-new` → `/10x-plan`. Never touch `context/archive/`.
- **Branch, issue, PR:**
  - Branch `feature/<change-id>` from a freshly fetched `origin/main`.
  - One GitHub issue: the slice's `S-NN` issue, or a new `<change-id>: …` issue.
  - One PR whose body carries `Refs #<issue>`.
  - The change folder goes into the first commit.
- **Merging:** only a human merges.

## A. A new `@Nullable` field on a response record the SPA reads

**API (`szczur-radar-api/`)**
1. **The record** (e.g. in `…/posts/api/` or `…/pipeline/api/`): add the component with `@Nullable`.
   - It is always serialized, `null` included.
   - If the value comes from a new column: add a Flyway migration (`src/main/resources/db/migration/V<n>__*.sql`), update the JPA entity, and `JpaSchemaIT` checks it.
   - If it is a stored enum: add a `CHECK` on the column, an entry in the `persistence/ClosedSetsIT` registry, and a converter in `persistence/converters/`.
   - A new table would also need its classification in `tools/db-backup/tables.sh`, otherwise `db-backup-test` goes red.
2. **The controller or service that fills the field.**
3. **The integration test of the route** (e.g. `PostsApiIT`): seed one case where the field is **null** and one where it is **non-null**. Pin each with `ContractFiles.assertMatches` to its contract file.
4. **`contract/ContractVariantsTest`:** every `@Nullable` component must be `null` in at least one contract file and non-null in another.
   - If no test can produce one of the two variants, add an entry to `KNOWN_GAPS` (`ContractVariantsTest.java:50`) with the reason.
   - A `KNOWN_GAPS` entry that is no longer needed is red.

**SPA contract (`szczur-radar-web/src/contract/`)**

These all change in the same PR:

5. **The contract `*.json` files:** add the new key, with a null variant and a non-null variant (for example a second file such as `foo-without-x.json`).
   - A new file also needs a `Shape` in `ContractRegistry.SHAPES` and an entry in `samples.ts` `SAMPLES`.
   - `ContractVariantsTest` checks that the directory's files equal the registry's.
6. **`samples.ts`:** update the typed sample(s). `shapes.test.ts` goes red if a file and its sample differ, or if either lacks the other.
7. **The TS type in `src/api/<module>.ts`:** write `x: T | null`, never `x?:`, because `responseTypes.test.ts` scans for optional fields.
8. **If the field's value is an enum with labels, or brings a new error code or limit:**
   - Update `rules.json` (`values` in Java enum order, `errorCodes`, `limits`).
   - Update the labels in `src/labels.ts`.
   - `SpaRulesTest` (Java side) and `rules.test.ts` (SPA side) both check it. `SpaRulesTest` also requires every enum reachable from `SHAPES` to be in `values`.

**Mock and UI**

9. **`dev/mock-api.js`:** return the new key. `mockApi.test.ts` compares its keys exactly with the contract files.
10. **If the field is shown on screen:**
    - Update the component or view, using the shared components and tokens; the `no literals` scan in `styleContract.test.ts` applies.
    - Add a Vitest test.
    - Add an E2E test in `e2e/` (new flow, via `/10x-e2e`).
    - Run `npm run visual:update` and say in the PR body which baselines changed and why.
    - If the field adds a new shared component, put it on the kitchen sink.
    - Work on an existing view goes through `/10x-ui`.

## B. A new admin route `GET /api/admin/<x>` that the SPA reads

**API**
1. **A `@RestController` with `@GetMapping("/api/admin/<x>")`.** Do not use a `RouterFunction`, which turns `AuthorizationCompletenessIT` red.
   - **Access:** no change to `SecurityConfig`. The default denies, and `/api/admin/**` is admin-only. Do **not** add it to `PUBLIC_ROUTES`.
   - **Error responses:** go through the standard `{"detail":code}` path.
   - **Closed value sets:** query parameters with a closed set are enums. A bad value is 400 `invalid_request`.
   - **Paging:** page size at most `PageLimits.MAX_SIZE` (`limits.pageMaxSize`).
   - **Not part of the pipeline:** it does not touch `/internal/**`.
2. **The response record** (with `@Nullable` where needed, then everything in section A applies).
3. **Guards that pick the route up automatically, with nothing to edit:**
   - `AuthorizationCompletenessIT`: 401 without a session.
   - `AdminRoleIT`: 403 for a plain user.
4. **`ContractRegistry.SHAPES`:** add `shapes.put("GET /api/admin/<x>", List.of(new Shape("<x>.json", <X>_TYPE)))`, modelled on line 102.
   - `ContractRoutesIT` checks the registry against the mapped routes in both directions.
   - If the SPA did not read the route, it would go into `NOT_READ_BY_SPA` with a reason instead.
5. **An IT for the route** (e.g. `<X>ApiIT`):
   - 200 as an admin, with the body pinned to `<x>.json` (plus the variant files).
   - 400 cases and the page limits.
   - **`@Nullable` and list fields:** seed both the null and non-null variants, and a non-empty list (`ContractVariantsTest`).
6. **If the route reads new or heavy data:** consider `measurement/ReadCostProbe` (only for feed or catalogue reads).
7. **Mutation testing:** if new core logic goes into a PIT-listed package, kill or register its surviving mutants in `mutation/AcceptedMutants`.
8. **Documentation:** update the package's `CLAUDE.md` if it describes its routes.

**SPA**
9. **`src/contract/<x>.json`** (and its variants) plus their samples in `samples.ts` / `SAMPLES` (`shapes.test.ts`).
10. **The client function in `src/api/<module>.ts`** through `apiFetch` from `client.ts`.
    - The type has no `?:` field.
    - A page size is a named constant that `rules.test.ts` keeps within `pageMaxSize`.
11. **`dev/mock-api.js`:**
    - Add the route, behaving like the controller (admin only, paging, 400s).
    - Update the header doc.
    - If it needs a new mode: add it to the mock's `MODE_VALUES` and to `MOCK_MODE_VALUES` in `mockModes.ts` (compared in both directions), add a case in `mockApi.test.ts`, and add a line in the mock's header.
12. **`src/contract/mockApi.test.ts`:**
    - Add an entry to `ROUTES` (around line 439). Every contract file needs a route there.
    - The session rows (401 without a session, 403 for a user) are derived from `ROUTES` automatically.
    - If the route is paged, add it to the page-limit list (around line 751) and add its behaviour rows.
13. **View or route:**
    - If it is a part of the admin panel: a child of `/admin` in `src/router/` with `meta.section: 'admin'` and `meta.column`, a view in `src/views/admin/`, and an item in `AdminPartsNav`, all via `AdminPanelView`.
    - Use `LoadingState`, `EmptyState`, `ErrorState` and `PagerNav`, `PageHeader` with `focus()`, and `DataTable`.
    - Add the screen to `src/router/screens.ts` / `scroll.ts` if it forms one screen with a panel.
    - If the design does not cover it yet: update `context/foundation/ui-design.md` and its prototype first, and get the owner's acceptance.
14. **Tests:**
    - Vitest for the client and the view (e.g. `src/api/pipeline.test.ts`-style).
    - An E2E spec in `e2e/admin.spec.ts`: fixtures from `e2e/fixtures.ts`, locators by role, label or text, and a test named after the risk.
    - Visual: an entry in `VIEWS` (`visual/targets.ts`), with baselines in all four projects via `npm run visual:update`. `baselines.spec.ts` is red once on the first update and green on the next run.
    - axe runs on the view automatically.
15. **`PrEnvScenariosIT`:** if the PR-env verification has a step the fakes can replay, add it as a scenario here.

## Gates to run
- `cd szczur-radar-api && ./mvnw -B verify` (needs Docker).
- `./mvnw -B -Pmutation test` if a PIT-listed class is touched.
- `cd szczur-radar-web && npm test && npm run build && npm run e2e && npm run visual:docker`.
- `tools/design-check app` only if the design or its copies change.
- CI: all jobs green, then PR-env verification. Then hand the merge over, and close the issue only after production verification.
