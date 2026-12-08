<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-55: filtr listy postów po dacie publikacji

- **Plan**: context/changes/publication-date-filter/plan.md
- **Scope**: Full plan (completed phases only; phase 4 has pending Manual rows 4.5, 4.6)
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-12-08
- **Verdict**: APPROVED
- **Findings**: 0 critical, 0 warnings, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

## Evidence

- Plan↔code (phases 1–3, commits a72c720, 821d63c, d8588f1): every contract item MATCH, nothing MISSING. Drift is timing only: the `FilterChips.vue` label went into phase 2 because `Record<FilterKey, string>` stops typechecking once `'date'` joins `FilterKey`. Extras are stronger tests:
  - more 400 cases (`+02:00`, `2026-2-01`, `2026-02-29`);
  - the 0001–9999 bounds reaching Postgres;
  - microsecond bounds in `PostRepositoryIT`;
  - a reversed range dropped from the address;
  - panel and field edges at 320 px.
- Unplanned baselines changed: `kitchen-sink-panel-boczny`, `-pasek-aplikacji`, `-tabela`, `-wiersz-posta`, `state-nawigacja-*`, `state-tabela-wiersz-hover` at 375 px. They moved 160 px down under the taller section „Filtry”. The PR #208 body names them and the reason, so this is not a finding.
- Checked, fine:
  - The SQL conditions use bound parameters only, outside `EXISTS`, so `FEED_PAGE` and `FEED_COUNTS` agree.
  - Every bad input gives 400, never 500: strict `uuuu-MM-dd`, offsets, `+10000-…`, `0000-…`, empty → no bound.
  - DST days work: `plusDays(1).atStartOfDay(ZONE)`, and the 25-hour day is pinned.
  - Every list address in `FeedView` goes through `filterToQuery` or copies `route.query`.
  - E2E locators are role, label and text only.
  - Nothing new in files on the `styleContract` `CLEANED` list.
- A subagent claim was refuted: it said the mock accepts `2026-02-29`. It does not. The mock's `isDay` (`dev/mock-api.js:636-637`) round-trips through `toISOString().startsWith(v)`, and node confirms that `2026-02-29` and `2026-02-30` are false.
- Success criteria:
  - CI on PR #208 at HEAD 45abd0c is all green: backend verify, mutation, web E2E with the visual step, Vitest, both container smoke tests, `railway config`.
  - Locally, `npm test` passes (1526) and `npm run build` passes.
  - Phase 1–3 Progress rows are `[x]` with evidence (`evidence/breaks.md`, `evidence/e2e-breaks.md`).
  - Manual rows 4.5 and 4.6 (owner's gallery and `ui-design.md` acceptance) are pending and outside this scope.

## Findings

### F1 — The day rule is copied in three places without rules.json

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java:72-79; szczur-radar-web/src/feedFilter.ts:42-58; szczur-radar-web/dev/mock-api.js:806
- **Detail**: A day is `yyyy-MM-dd` with a year from 0001 to 9999. That rule lives in three handwritten forms:
  - Java: `MAX_YEAR = 9999` plus `uuuu-MM-dd`;
  - TS: `\d{4}` plus `year >= 1`;
  - the mock: `isDay` plus `!startsWith('0000')`.

  REPOSITORY_GUIDELINES says "a new copy of a rule on the SPA side goes into the registry". The plan's line 69 excludes only a new limit for the length of a range, not the rule of a day. Today the three copies agree, and tests pin the same cases on each side. Still, no single guard would go red if one of them changed.
- **Fix**: Add `limits.dayMaxYear: 9999` to `src/contract/rules.json`. Check it in `SpaRulesTest` against `PostController.MAX_YEAR`, and in `rules.test.ts` against the year bound of `isDay`. Alternatively, record in the plan that the rule stays outside the registry.
- **Decision**: FIXED — `limits.dayMaxYear: 9999` in `rules.json`, checked by `SpaRulesTest` against `PostController.MAX_YEAR` (now `public`, the class too, as `PipelineRunController`) and by `rules.test.ts` against `DAY_MAX_YEAR` of `feedFilter.ts` (used by `isDay`). The mock keeps its 4-digit pattern.

### F2 — The panel silently drops a date it cannot use

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/FeedFilter.vue:102-103
- **Detail**: `submit()` keeps `from` and `to` only when they pass `isDay`. Chromium's date field lets you type a five-digit year (`10000-01-01`), which is a non-empty value that `isDay` refuses. The bound is then dropped without a field error and the panel closes. A partially typed date gives `''` and is dropped as well; the plan decided that on purpose. What the user sees afterwards is a list without the date marker, so the bound is missing but nothing claims it is applied. Nothing is wrong in the address or in the API.
- **Fix**: In `submit()`, treat a non-empty field that fails `isDay` (or has `validity.badInput`) like the reversed pair: put an error on that field and apply nothing. The text, e.g. „Wpisz pełną datę.”, would go into `ui-design.md` first. Alternatively, leave it as is.
- **Decision**: FIXED — `FeedFilter.vue`: each date field has its own error; a non-empty day `isDay` refuses gets „Rok nie może być późniejszy niż 9999.” (from `DAY_MAX_YEAR`) before the reversed pair's, nothing applied, focus on the first field in error. Rule first in `ui-design.md` (Filtry, the `posts-filters` E2E row, the S-55 row; owner's acceptance with 4.6), then `REPOSITORY_GUIDELINES.md`. Tests: two in `FeedFilter.test.ts`, one E2E typing a five-digit year in Chromium; both red on the break (`evidence/e2e-breaks.md`, B6).
