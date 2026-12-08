<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-55: filtr listy postów po dacie publikacji

- **Plan**: context/changes/publication-date-filter/plan.md
- **Scope**: Phase 4 of 4 (with the impl-review fixes fa33285 made after the full review)
- **Reviewed phases**: 4
- **Date**: 2026-12-08
- **Verdict**: APPROVED
- **Findings**: 0 critical, 0 warnings, 3 observations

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

- **Commits reviewed:**
  - 88bb788: docs and PR-env check;
  - 45abd0c: epilogue;
  - fa33285: impl-review fixes F1 and F2;
  - 33a5692: owner acceptance of 4.5 and 4.6.
- **Plan↔docs:** every phase-4 contract item matches, and nothing is MISSING or EXTRA.
  - `REPOSITORY_GUIDELINES.md:16-17`: `from`/`to`, the `[publishedFrom, publishedBefore)` bounds, 400 for bad input, the one `'date'` key, and `isDay`/`DAY_MAX_YEAR` in step with `rules.json` and `PostController.MAX_YEAR`.
  - `ui-design.md`: lines 442, 543, 579, 611 and 726.
  - `deploy-plan.md:2763`: section S-55 with the Status line, no migration or variable, and the post-merge check.
  - `evidence/pr-env/README.md`: steps 1–5.
  - PR #208 body: `Refs #187`, the baseline groups, and the `ui-design.md` edit.
- **Secrets:** none in the evidence or in the deploy-plan section. The only identifiers are the public PR-env URL and a run UUID.
- **fa33285 code:**
  - Errors clear on every change of a day and on every way the panel closes (Escape, „Zamknij filtry”, a click outside, `dismiss()`, a submit).
  - The focus goes to the first field in error.
  - Year 0000 cannot show the message: Chromium turns it into `0001-01-01`, which the API accepts.
  - The E2E test uses label and role locators only, and goes red on its break (B6).
  - Making `PostController` public has a precedent in `PipelineRunController` (`MAX_RANGE_DAYS` in the same `LIMITS` map).
  - Vitest `FeedFilter.test.ts` and `rules.test.ts` pass (116 tests).
- **Success criteria:**
  - 4.1–4.3: CI on PR #208 at HEAD 33a5692 is all green: backend verify, mutation, web E2E with the visual step, Vitest, both container smoke tests, `railway config`. The PR env redeployed successfully.
  - 4.4: evidence recorded on d8588f1. The year error came later and is not among the plan's PR-env steps.
  - 4.5 and 4.6: accepted by the owner in this session on 2026-12-08, with the gallery link in Progress.

## Findings

### F1 — "Precedence" of the year error over a reversed pair cannot happen

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: context/foundation/ui-design.md:442; szczur-radar-web/src/components/FeedFilter.test.ts:244
- **Detail**: `dateRangeError` (`feedFilter.ts:68`) reports a reversed pair only when both values pass `isDay`, and a value with a year error never does, so the two errors can never compete.
  - The sentence „Ten błąd ma pierwszeństwo przed błędem odwróconego zakresu.” is true but empty.
  - The test named "puts the year’s error on "Do" before a reversed pair’s" would also pass if the order at `FeedFilter.vue:113` were swapped.
  - Nothing behaves wrongly; the description promises an order that nothing can check.
- **Fix**: Rename the test to what it checks („the year’s error on "Do", then on both fields”). Change the sentence to „Parę porównuje się dopiero, gdy oba pola są dniami.” (a small edit to text the owner already accepted).
- **Decision**: FIXED — test renamed to "puts the year’s error on "Do" alone, a pair being compared only as two days, …"; `ui-design.md:442` says „Parę porównuje się dopiero, gdy oba pola są dniami.” instead of the precedence sentence.

### F2 — A half-typed date gets the browser's bubble, not the app's error

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/FeedFilter.vue:186
- **Detail**: The panel's `<form>` has no `novalidate`, unlike `LoginView.vue:62` and `ActivateView.vue:152`. A date with only the day and month typed has `validity.badInput`, so Chromium blocks „Filtruj” with its own bubble, in the browser's language and outside `FormField`. This was found by a subagent probe in Chromium; I did not re-run it. The code dates from phase 3, not from this commit. The full review assumed that such a date gives `''` and is dropped; in fact the browser stops the submit. Nothing reaches the address or the API in either case.
- **Fix A ⭐ Recommended**: Leave it and record it as known.
  - Strength: The user does get feedback and nothing wrong is applied. A native bubble is better than a silent drop, which `novalidate` alone would bring back.
  - Tradeoff: The message is not in the app's style or language, and screen readers announce it the browser's way.
  - Confidence: HIGH — the data path is unaffected; only the presentation differs.
  - Blind spot: Other browsers (Firefox, Safari) handle a partial date differently and were not probed.
- **Fix B**: Add `novalidate` and give a field with `badInput` an in-app error („Wpisz pełną datę.”), like the year error.
  - Strength: The same pattern as the other forms, with one error style.
  - Tradeoff: A new sentence in `ui-design.md` needs owner acceptance again, plus a unit test, an E2E test and a CI run before archive.
  - Confidence: MED — `badInput` in jsdom is not settable, so only E2E can test it.
  - Blind spot: How Playwright types a partial date in Chromium.
- **Decision**: FIXED via Fix B — `<form novalidate>`; `dayError` gives „Wpisz pełną datę.” for a field with `validity.badInput`, before the year check. Rule first in `ui-design.md` (Filtry, the `posts-filters` row, the S-55 row; owner acceptance pending), then `REPOSITORY_GUIDELINES.md` and `deploy-plan.md`. Tests: a unit test (stubbed `validity`, plus `novalidate` asserted), and an E2E test typing day and month only in Chromium, red on breaks B7 (no `badInput` check) and B8 (no `novalidate`) in `evidence/e2e-breaks.md`. Local: `npm test` 1530, `npm run build`, `npm run e2e` 114.

### F3 — PR body and deploy-plan do not mention the year error

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: PR #208 body; context/deployment/deploy-plan.md:2771
- **Detail**: Both were written before fa33285. The PR body's SPA bullet and its acceptance item leave out „Rok nie może być późniejszy niż 9999.” and `limits.dayMaxYear`, and so does the SPA bullet of the S-55 section in `deploy-plan.md`. They contradict nothing; they are only incomplete.
- **Fix**: Add one sentence on the year error and `limits.dayMaxYear` to the PR body (`gh pr edit 208`) and to the deploy-plan bullet.
- **Decision**: FIXED — PR #208 body: SPA bullet with both field errors and `limits.dayMaxYear`, acceptance status; `deploy-plan.md` S-55 SPA bullet with both field errors.
