I read the rule files and the guard code; this is a plan only and I changed nothing. `<X>` / `<x>` are placeholders: say which feature package owns the route and I'll replace them with real names.

## 0. Before any code (repo-wide rules)
- **Check the PRD first.** Look up the FR this serves in `context/foundation/prd.md` and its priority: `must-have` goes first, `nice-to-have` only if you asked for it. If something contradicts the PRD, I'll flag it rather than resolve it myself.
- **Branch, change folder, issue:** a fresh `git fetch`, then branch `feature/<change-id>` from `origin/main`. The first commit holds the change folder `context/changes/<change-id>/`. There is one issue and one PR, and the PR body has `Refs #<issue>`. Comment on the issue at the start, at milestones and at blockers.
- **Merging:** only you merge. CI and the PR env must be green first, no pipeline run may be `RUNNING`, and nothing merges between 00:30 and 01:30 UTC.
- **Variables:** neither change needs a new Railway variable or secret. If one turns up, it gets set on production just before the merge.

## A. `@Nullable` field on an existing response record

**API**
1. **The record:** the nested record in its controller, e.g. `posts/api/<Controller>.java$<Record>`. Add the component with `org.jspecify.annotations.Nullable`. Jackson writes it as `"x": null`.
2. **If the value comes from a new column:** add a Flyway migration in `src/main/resources/db/migration/` (follow that directory's `CLAUDE.md`). Also update the entity, because `ddl-auto=none` and `JpaSchemaIT` checks the schema.
3. **If the value is a closed set:** use an enum. A stored one needs a `CHECK` with exactly its values and an entry in the `ClosedSetsIT` registry. Its values go into `rules.json` `values` (see step 7).
4. **The route's IT** (e.g. `AssessmentQualityControllerIT`, `PostsApiIT`): set up both states. `ContractFiles.assertMatches(body, "<file>.json")` then rewrites and compares one contract file where the field is `null` and one where it isn't.
5. **`contract/ContractVariantsTest.java`:** it fails unless the field has both a null and a non-null variant across the route's files. If one state can't be produced, add a `KNOWN_GAPS` entry with its reason. The entry fails again once both variants exist, so remove it then.
6. **`contract/ContractRegistry.java`:** if the second variant is a new file, add a `new Shape("<file>-<variant>.json", TYPE)` to the route's `SHAPES` list.
7. **Package rules:** follow the owning package's `CLAUDE.md` (`posts/`, `pipeline/`, `llm/`…). For example, `posts` reads facts only through `PostFacts`/`findLatestOk`. A change to a feed or overview read is measured with `ReadCostProbe`. Classes under PIT need their mutants killed or listed in `AcceptedMutants`.

**SPA, in the same PR** (`src/contract/CLAUDE.md`)
8. **Contract files:** `src/contract/<file>.json` gets the field in every file of that record, and `<file>-<variant>.json` is added for the other state.
9. **Samples:** `src/contract/samples.ts` gets the field in each sample. A new file gets a new sample plus its entry in `SAMPLES`. `shapes.test.ts` fails if a file has no sample or they differ.
10. **TS type:** `src/api/<module>.ts` gets `x: T | null`, never `x?:`. `responseTypes.test.ts` refuses optional fields.
11. **Mock:** `dev/mock-api.js` returns the field. If it needs a mode to produce the other state, also update `MODE_VALUES` in the mock, `MOCK_MODE_VALUES` in `src/contract/mockModes.ts`, a case in `src/contract/mockApi.test.ts` and a line in the mock's header.
12. **`src/contract/mockApi.test.ts`:** the route's `ROUTES` entry reads the new mode and lists the new file in its checks. The keys and types of every mock answer must occur in some contract file.
13. **`src/contract/rules.json`:** update it only if the field copies a rule (a value set, a limit, an error code). `SpaRulesTest` and `rules.test.ts` compare it on both sides.
14. **Showing the field in a view:** follow the UI rules in section C.

## B. New admin route `GET /api/admin/<x>` that the SPA reads

**API**
1. **Controller:** `<package>/api/<X>Controller.java` with `@GetMapping("/api/admin/<x>")`. It must be `@RequestMapping`, because a `RouterFunction` bean fails `AuthorizationCompletenessIT`. The response is a package-private record with no optional fields; nullable fields are marked `@Nullable`.
2. **`config/SecurityConfig.java`:** no change. `/api/admin/**` already needs `hasRole(ADMIN)`. Don't add the route to `PUBLIC_ROUTES`: `AuthorizationCompletenessIT` refuses admin routes there.
3. **Admin guard:** `AdminRoleIT` finds every `/api/admin/**` mapping by itself and expects 403 `{"detail":"forbidden"}` for a plain user. Nothing to add, but the route must not have side effects on a GET.
4. **`contract/ContractRegistry.java`:** add `private static final Class<?> X = type("pl.szczurradar.api.<pkg>.api.<X>Controller$<Record>")` and `shapes.put("GET /api/admin/<x>", List.of(new Shape("<x>.json", X), …))`. `ContractRoutesIT` fails if a mapped `/api/` route is in neither `SHAPES` nor `NOT_READ_BY_SPA`. `ContractVariantsTest` fails if a file isn't registered.
5. **New `<pkg>/api/<X>ControllerIT.java`:** it covers admin 200, user 403 and no session 401, plus any validation errors. It pins each contract file with `ContractFiles.assertMatches`, with one file per `@Nullable` or list variant (otherwise a `KNOWN_GAPS` entry).
6. **Error codes:** a new code goes into `config/ErrorCode.java` and `rules.json` `errorCodes` (`SpaRulesTest`).
7. **Reporting:** an error path nothing else reports gets its own `AlertEvent` through `OperatorAlertQueue`.
8. **Fixtures and timing:** an external call needs real payloads in `src/test/resources/fixtures/<service>/`. A test that waits on threads or time goes into PIT's `excludedTestClasses` in `pom.xml`.
9. **PR-env check:** if the PR env should check the route against the fakes, add a scenario to `scenario/PrEnvScenariosIT`, not a manual click.

**SPA**
10. **Contract file:** `src/contract/<x>.json` plus its variants. Only contract JSON belongs in that directory.
11. **Sample:** add it to `src/contract/samples.ts` and to `SAMPLES`.
12. **API client:** `src/api/<x>.ts` (or an existing module) with the response type and a fetch over `client.ts`. Add `src/api/<x>.test.ts` if it has logic.
13. **Mock:** a `GET /api/admin/<x>` handler in `dev/mock-api.js`, plus a header line describing it. Add modes as in A.11 if the variants need them.
14. **`src/contract/mockApi.test.ts`:** a `ROUTES` entry with the request, the checks against `<x>.json` and the variants, and any enum paths against `rules.json`. Nothing detects a missing entry here, so it has to be added by hand.
15. **The view** (if the SPA shows it):
    - **Route:** a child of the `AppShell` / admin panel in `src/router/index.ts` with `meta.section: 'admin'`, `meta.column`, and `admin: true` inherited from the admin parent.
    - **Layout and states:** the view renders content only. It uses `LoadingState`, `EmptyState`, `ErrorState` and `PagerNav`, existing components and `src/style.css` tokens.
    - **Its own test:** `src/views/admin/<X>View.vue` and `<X>View.test.ts`.
    - **Panel link:** if it becomes a new part of the panel, add its link to the admin panel bar.

## C. UI, E2E and visual rules (whenever the SPA shows a new field or view)
- **Design:** `context/foundation/ui-design.md` comes first, and any design change is accepted by you on screenshots.
  - No colour literals or arbitrary values.
  - A new colour role goes into `pairs.json`, then `src/contrastPairs.json`.
  - A new shared component goes in `src/components/` with its test and a kitchen-sink section.
  - Add files that are clean to `CLEANED` in `src/styleContract.test.ts`.
  - Run `design-check app` when the design, tokens or icons change; CI doesn't run it.
- **E2E:** a new SPA flow gets a test via `/10x-e2e` in `e2e/` (e.g. extend `e2e/admin.spec.ts`).
  - Import `test`/`expect` from `./fixtures.ts`, set modes with `test.use({ modes })`, and locate by role, label or text.
  - Test names are in Polish and describe the risk they guard.
- **Visual:** the new view is an entry in `VIEWS` of `visual/targets.ts`, with an admin ready state using `adminPartsLoaded`.
  - Run `npm run visual:update` in Docker. It fails once, then passes on the next run, as `baselines.spec.ts` intends.
  - The PR body says which baseline groups changed and why. axe must pass.
- **Manual screenshots:** existing-view UI work goes through `/10x-ui`. Shoot both themes at 375 px with `dev/mock-api.js`, covering all 7 states or marking one N/A with a reason.

## D. Gates to run
- `cd szczur-radar-api && ./mvnw -B verify` (needs Docker). For a quick check: `./mvnw -B test -Dtest='ContractVariantsTest,SpaRulesTest'`. Add `./mvnw -Pmutation test` if a PIT class changed.
- `cd szczur-radar-web && npm test` (includes `shapes`, `mockApi`, `responseTypes`, `rules` and `styleContract`), `npm run build` (vue-tsc), `npm run e2e`, and `npm run visual:docker`.
- No change to `.github/workflows/ci.yml` is needed, because existing jobs cover all of this.

## Gaps the guards don't catch
- **Mock coverage:** a mock route missing from `ROUTES` in `mockApi.test.ts` fails nothing.
- **Mock data:** a field the mock never returns as non-null passes as long as some contract file has that type. Make the mock produce both states.
- **Admin GETs:** `AdminRoleIT` only proves a 403. Whether a GET is read-only is on the reviewer.
