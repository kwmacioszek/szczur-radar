<!-- PLAN-REVIEW-REPORT -->
# Plan Review: S-59: Przegląd dnia (daily-overview)

- **Plan**: context/changes/daily-overview/plan.md
- **Mode**: Deep
- **Date**: 2026-12-13
- **Verdict**: SOUND
- **Findings**: 0 critical, 3 warnings, 3 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding
32/32 paths ✓, 8/8 symbols ✓ (DAY/MAX_YEAR/outOfRange, TargetTally.card, TARGET_STANCES, PERIOD_COUNTS, withinOneScreen, ContractVariantsTest), brief↔plan ✓, Progress↔Faza ✓

Confirmed in the code:
- A single day is `from = to` in `TargetCatalog`.
- `ContractVariantsTest` accepts `period: null` from another file without `KNOWN_GAPS` (jspecify `@Nullable`, keyed by the record's simple name).
- `SHAPES` takes several files per route.
- `TargetStatement`/`StatementStance` have no callers outside `TargetController`.
- Top-3 by (posts, name, key) is computable in one pass if the tally keeps every key's state and sorts at the end.

## Findings

### F1 — Focus returns "to the opening link", but the mechanism only knows the key

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Critical Implementation Details; Faza 4 §2 „Karta”
- **Detail**: `usePanelClose` does nothing with focus. `TargetPanel` emits `closed(key)` (TargetPanel.vue:205), and `TargetsView.onPanelClosed` looks the row up by key (TargetsView.vue:213-243). On the overview one key appears in a top-3 card heading and in its table row, and nothing records which element opened the card. The plan also left out "back" and opening from a direct address.
- **Fix**: `OverviewView` remembers the opener `{ key, origin }` and keeps two maps of elements by key. On close: the opener, otherwise the row, otherwise the heading. From an address or via "back" there is no opener, so focus goes to the row. `TargetPanel` keeps emitting `closed(key)`. Tests in `OverviewView.test.ts` and E2E.
- **Decision**: FIXED (Fix in plan)

### F2 — Tests and files that change the start screen are missing from the plan

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 4 §3–§4
- **Detail**: Not on the plan's list:
  - `e2e/feed.spec.ts:129-139` (old `/?q=…` address → `/posts`): a test with no successor.
  - `LoginView.test.ts:112`.
  - `KitchenSinkView.vue:208-211`.
  - The header of `dev/mock-api.js:181-182`.
  - `e2e/targets.spec.ts:33-43` and `e2e/target.spec.ts:160,175`.
- **Fix**: Files added to Faza 4. The successor test for `feed.spec`: the old address leads to the overview, and the unknown keys change nothing.
- **Decision**: FIXED (Fix in plan)

### F3 — New SPA on the old API: the day's table silently shows 7 days

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 5 §3 (deploy window)
- **Detail**: The old API ignores `day` and takes `period=7d`, so the table and card answer 200 with 7 days of data. Only `/api/overview` gives 404.
- **Fix**: A precise description of the window in the S-59 section of `deploy-plan.md`.
- **Decision**: FIXED (Fix in plan)

### F4 — No rounding rule for the shares

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 4 §2 „Klocki”
- **Detail**: A sum of 99/101, and "0%" for a share above 0.
- **Fix**: `Math.round` per tile, and "<1%" for a share > 0 that would round to 0. Tests in `labels.test.ts`.
- **Decision**: FIXED (Fix in plan)

### F5 — "Pliki kontraktu zapisuje IT" does not match ContractFiles

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §3, Faza 2 §4
- **Detail**: `ContractFiles.assertMatches` only compares, and prints the masked body to paste in (ContractFiles.java:44-61).
- **Fix**: Wording corrected.
- **Decision**: FIXED (Fix in plan)

### F6 — "At most 6 statements" has no check, and SOURCE_COUNTS is not index-only

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 2 §2
- **Detail**: The repo has no statement counter, and `source` is not in the index's `INCLUDE`.
- **Fix**: The order of statements is described, and the probe (2.5) measures the cost. `SOURCE_COUNTS` is described as reading the table rows of the day.
- **Decision**: FIXED (Fix in plan)
