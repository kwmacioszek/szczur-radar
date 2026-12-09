<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Katalog celów (S-57)

- **Plan**: context/changes/target-catalog/plan.md
- **Scope**: Full plan (phase 4 reviewed explicitly: its only open rows are the owner's Manual 4.5–4.6)
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-12-08
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 4 warnings, 5 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | WARNING |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | WARNING |

Success criteria evidence (2026-12-08):
- CI run 47946359008 on HEAD `517777a` is `success`. It covers backend verify, mutation, web unit tests, web E2E with the visual step, both container smoke tests and railway config.
- Locally on HEAD: `npm test` passed 59 files and 1627 tests, and `npm run build` passed.
- Cost criterion 1.7: `request_ms_20k_30d: 224.5`, which is within the 300 ms threshold.
- `evidence/breaks.md` records three breaks, each red on its guard.
- `evidence/pr-env/README.md` records steps 0–7.
- Manual rows 4.5 and 4.6 are pending, waiting for the owner.

## Findings

### F1 — One unknown kind/direction in the window makes the whole catalogue a 500

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:221-223
- **Detail**: `findTargetStances` maps rows through `TargetKind.fromValue` / `Direction.fromValue`, which throw on an unknown value. This is deliberate: plan Faza 1 §2 calls it "a data error, not a row to skip", and `TargetsApiIT.anUnknownKindIsAnErrorNotARowLeftOut` pins it. The blast radius differs from the feed, though:
  - **Feed:** a bad output breaks only the page that contains that post.
  - **Catalogue:** one such `ok` row anywhere in the last 30 days returns 500 for every user and every period that covers it, until the post leaves the window.
  - **Unchecked:** whether production has any `ok` output with a kind or direction outside today's enums, for example from before contract V2.
- **Fix A ⭐ Recommended**: Keep the rule and add a read-only check to the post-merge runbook (`deploy-plan.md`, section S-57). The check finds `ok` outputs whose `kind` or `direction` falls outside the enums, next to the EXPLAIN.
  - Strength: keeps the plan's decision ("an error, not a silent row") and settles the one unknown, production data, at the cost of one query.
  - Tradeoff: if production does have such a row, the catalogue is red from the deploy until a fix.
  - Confidence: MED — the validator gates `ok` outputs, so such rows are unlikely, but this has not been checked.
  - Blind spot: rows from before validator D-rules existed.
- **Fix B**: Leave such a row out of the tally and log an ERROR, or raise an operator alert.
  - Strength: one bad row never takes the screen down.
  - Tradeoff: reverses the plan's decision and the IT; the catalogue's counts would be silently low.
  - Confidence: HIGH — a small change in the `default` method plus the IT.
  - Blind spot: none significant.
- **Decision**: FIXED via Fix A — read-only check of unknown kinds/directions added to step 3 of the S-57 post-merge runbook (`deploy-plan.md`)

### F2 — Query-only changes on /targets re-read freshness and notifications

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/router/screens.ts:13-18 (used by `AppShell.vue:108`, `NotificationBell.vue:83`)
- **Detail**: Each typing pause, period, scope, order or page change on `/targets` is a navigation that `withinPostsScreen` does not exempt. As a result, `AppShell` re-reads `/api/freshness` and an admin's bell re-reads `/api/notifications`. The same kind of change on `/posts` is exempt. Both reads skip data younger than 60 s, so the extra cost is at most one read per minute. Still, the rule "a query change on the same screen is no page change" now holds on one list and not the other. S-58 and S-59 will hit the same case.
- **Fix**: Extend `screens.ts` so a navigation that stays on `targets` counts as no page change (with a row in its test), and update its header comment.
- **Decision**: FIXED — `router/screens.ts` `withinOneScreen` (posts screen, or `targets` → `targets`) used by `AppShell` and `NotificationBell`; tests in `AppShell.test.ts` and `NotificationBell.test.ts` (red with the rule removed); comments and REPOSITORY_GUIDELINES updated

### F3 — The period's days are not visible on screen

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/views/TargetsView.vue:118-135
- **Detail**: Plan Faza 3 §3 put the `from`–`to` dates in the subtitle's `title` or description. The code instead puts them only in the visually hidden table `caption` (`periodDays`). The subtitle reads "N celów w postach z ostatnich 7 dni", with no dates and no `title`. Consequences:
  - a sighted user never sees which days "wczoraj" or "7 dni" cover;
  - in the empty state there is no table, so the dates appear nowhere.

  The prototype (`targets.html:138`) has no dates either, so this follows the design and drifts from the plan.
- **Fix A ⭐ Recommended**: Record the choice in the plan: the dates go in the caption, as in the prototype, and the plan's `title` is dropped because a `title` attribute is not accessible.
  - Strength: no baseline changes, and the result matches the accepted prototype.
  - Tradeoff: users still cannot see the exact days.
  - Confidence: HIGH — the prototype was accepted by the owner (F-07).
  - Blind spot: whether the owner wants the days visible, which the gallery review (4.5) can settle.
- **Fix B**: Show the days in the visible subtitle, for example "… z ostatnich 7 dni (01.12–07.12.2026)".
  - Strength: users see exactly what is counted, also in the empty state.
  - Tradeoff: changes the `view-targets*` baselines, needs a `ui-design.md` edit and the owner's acceptance.
  - Confidence: MED — a small code change, but it touches the design.
  - Blind spot: line length of the subtitle at 320–375 px.
- **Decision**: FIXED via Fix A — deviation recorded in plan.md, Faza 3 §3 (dates only in the table caption, as in the prototype; no `title`)

### F4 — REPOSITORY_GUIDELINES' AppBar bullet omits "Cele"

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: REPOSITORY_GUIDELINES.md:56 (the `AppBar` item in "UI → Shared components")
- **Detail**: Phase 4 requires the docs to say what the code does. The project-structure section was updated: "Cele" sits between "Posty" and "Panel admina" for every account. The `AppBar` bullet is stale: it still says `the navigation ("Posty", for an admin also "Panel admina")`.
- **Fix**: Change it to `("Posty", "Cele", for an admin also "Panel admina")`.
- **Decision**: FIXED — "Cele" added to the `AppBar` item of REPOSITORY_GUIDELINES.md

### F5 — The E2E test of "Poprzednie"/"Następne" was replaced

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: szczur-radar-web/e2e/targets.spec.ts:125-138
- **Detail**: Plan Faza 3 §4 lists an E2E flow for the pages "Poprzednie"/"Następne". The mock's 11 targets fit on one page of 50, so no pager renders and no E2E test clicks it. The spec covers "page past the end" instead, says so in a comment, and the stepping itself is covered by `TargetsView.test.ts` ("has Poprzednie and Następne…").
- **Fix**: Accept it and note the substitution in the plan's Progress or the PR body. The other option, a mock mode with more than 50 targets, is not worth a new mode now.
- **Decision**: FIXED — substitution recorded in plan.md, Faza 3 §4, as an accepted deviation

### F6 — PR-env step 5 did not see the numbers change between periods

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/target-catalog/evidence/pr-env/README.md (step 5)
- **Detail**: Criterion 4.4 step 5 expects the address and the numbers to change when the period changes. The PR env had posts from one day only, and a D-2 run was refused, so all three periods gave 225 targets and 282/374 posts. The evidence marks the step "PASS, z uwagą". The period boundaries are covered by `TargetsApiIT` (Warsaw day edges) and `PrEnvScenariosIT` (7d vs 30d on recorded days).
- **Fix**: Accept it: the evidence says so plainly, and the CI scenario covers the boundary on real recorded data.
- **Decision**: ACCEPTED — the evidence says so plainly; TargetsApiIT and PrEnvScenariosIT cover the period boundaries

### F7 — OptionGroup copies ScopeSwitch's styles line for line

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/components/OptionGroup.vue:44-78 vs ScopeSwitch.vue:50-83
- **Detail**: The pill and option rules, including `aria-pressed`, are duplicated. The plan chose this on purpose ("ScopeSwitch zostaje bez zmian", Faza 2 §2) to keep its baselines. Still, two copies of one look will drift, and lessons.md asks to look for such abstractions while the code is small.
- **Fix**: Move `ScopeSwitch` onto `OptionGroup` (options with an optional count) in S-58, which reuses both. Note it as a follow-up and leave this PR as is.
- **Decision**: FIXED (deferred) — queued for S-58 in `follow-ups/review-fixes.md`; this PR unchanged

### F8 — targetsQuery.ts re-implements feedFilter's query helpers

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/targetsQuery.ts:33-41 vs src/feedFilter.ts:11-19
- **Detail**: `first()` and `oneOf()` duplicate the private helpers of `feedFilter.ts`; the only difference is that `oneOf` here adds a fallback. S-58 and S-59 will read address keys again.
- **Fix**: Export one `first`/`oneOf` (with an optional fallback) from `feedFilter.ts` and import it in `targetsQuery.ts`.
- **Decision**: FIXED — `first` and `oneOf` exported from `feedFilter.ts` and imported by `targetsQuery.ts` (`oneOf(...) ?? DEFAULT_*`); unit tests and build green

### F9 — PostRepositoryQueriesTest keeps a full copy of the feed SQL

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryQueriesTest.java:14-26
- **Detail**: The plan asked for this pin so the `LATEST_OK` extraction could be proven byte-identical. As a permanent test it will fail on any intended change to the feed SQL, and it is the very kind of copy `INVESTMENT`'s javadoc warns against.
- **Fix**: State in its javadoc that it pins the S-57 refactor and that an intended change of the feed SQL updates the copy in the same commit.
- **Decision**: FIXED — javadoc of `PostRepositoryQueriesTest` says the copy pins the S-57 refactor and is updated in the same commit as an intended change of the feed SQL
