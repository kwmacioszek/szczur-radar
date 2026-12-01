<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Panel admina w trzech częściach (S-50)

- **Plan**: context/changes/admin-panel-components/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3, 4, 5, 6
- **Date**: 2026-11-24
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 2 warnings, 4 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | WARNING |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

Success criteria were checked locally on 2026-11-24:
- `npm test`: 48 files, 1307 tests;
- `npm run build`;
- `npm run e2e`: 66 tests;
- `jq -e` on `failed-posts-page.json`;
- `! grep AdminView`;
- `design-check.mjs app`.

On HEAD 04209f6, CI run 45488067386 was green for backend `verify`, web-e2e with the visual step, both smoke tests, Vitest and the tool tests. `mutation` was still running when this report was written; the change does not touch the core. Manual 6.8 is the owner's acceptance, recorded in commit 04209f6.

Unplanned additions, all harmless:
- `formatCount` in `labels.ts`: implements the planned pl-PL format;
- `StanceText` `min-width: 0`: the fix for 2.6, listed in the PR body as its own group;
- the `down` class of `DataTable`: the planned destructive tone, documented;
- `views/admin/testing.ts`: test helpers.

## Findings

### F1 — `webUrl` w `href` bez filtra http(s)

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/admin/AdminFailedPostsView.vue:286-288
- **Detail**: The title link uses `:href="post.webUrl"` as is, and Vue does not sanitize `href`. `PostDetailView.vue:50-59` (`original`) lets only `http:` and `https:` through `new URL()`, and `PostDetailView.test.ts` pins that `javascript:`, `ftp:` and garbage get no link. The old `AdminView` did not link `webUrl`, so this is a new place the address reaches. Today the backend always builds the address from a fixed `https://` prefix, so nothing can exploit it, but the two views now treat the same field differently.
- **Fix**: Move the `original` logic to one shared helper (e.g. `originalUrl(address)` in `src/labels.ts`) and use it in both views. Without an http(s) address the title is text. Copy the `it.each` test with bad addresses into `AdminFailedPostsView.test.ts`.
- **Decision**: FIXED — `originalUrl()` in `src/labels.ts` (+ `labels.test.ts`), used by `PostDetailView` and `AdminFailedPostsView` (`originalHref`); `it.each` with bad addresses in `AdminFailedPostsView.test.ts`.

### F2 — Przejście na ostatnią stronę może zostawić sekcję zajętą na zawsze

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/admin/AdminFailedPostsView.vue:93-97
- **Detail**: A page can come back empty with `total > 0` and `target > 0`. The code then sets `moved = true`, calls `void goTo(ceil(total/50)-1, 'replace')` and skips the `finally` reset. If the computed last page equals `target`, `router.replace` changes nothing and `watch(page)` never fires. `loadingPage`, `failedLoading` and `aria-busy` then stay set: a skeleton, or a busy pager, for good. This happens when `items` and `total` disagree (the list and the count are two queries without a transaction, and a run may write failures between them). A rejected `goTo` is swallowed by `void` and leaves the same state.
- **Fix**: Redirect only when the last page is lower than `target`; otherwise render the answer as it is. On a failed `goTo`, reset the state as `finally` does. Add a test with an empty `items` and a `total` pointing at the same page.
- **Decision**: FIXED — the move happens only past the last page (`target > last`), awaits `goTo` and draws the answer when the navigation fails; a failed read clears it. Tests: an empty page that is not past the last one ends its read; each was red on the old code.

### F3 — Po przywróceniu opróżniającym ostatnią stronę fokus ląduje na h2, a `?page=N` zostaje przy pustej liście

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/admin/AdminFailedPostsView.vue:188-194, 129-133
- **Detail**: When a restore empties the last page, `restore()` puts the focus on the outcome message (`focusAfter`). Then the redirected read (`watch(page)` → `loadFailed(…, 'page')`) moves it to the section heading. The message is `role="status"`, so it is still announced, but the focus jumps once more. When a restore empties the whole list on `?page=N`, the empty state shows and `page=N` stays in the address. The test `AdminFailedPostsView.test.ts:331` does not check focus.
- **Fix**: Pass the action's origin to the redirected read (`after: 'none'` when the move comes from a restore) so the focus stays on the message. For `total === 0` with `target > 0`, `goTo(0, 'replace')`. Do this together with F2.
- **Decision**: FIXED (with F2) — `movedRead` gives the read of the page moved to the focus of the read that moved (a restore keeps it on the outcome); `total 0` past page 0 goes to the first page without `page`. Tests: focus on the message, and the address without `page`.

### F4 — Logika i styl sekcji skopiowane w trzech częściach

- **Severity**: 💡 OBSERVATION
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/views/admin/AdminRunsView.vue:497-560, AdminQualityView.vue:244-300, AdminFailedPostsView.vue (scoped style); `sectionState.ts`
- **Detail**: `sectionState.ts` holds only half of a section read: `sectionFocus` and `Read`. The other half is copied five times: in `loadSources`, `loadMissing` and `loadRuns` of the runs part, in `loadQuality` and in `loadFailed`. That half is:
  - the `latestX` counter;
  - the `loading`, `error` and `retrying` flags;
  - `finally { settle; panel.sectionLoaded() }`.

  The scoped style repeats too: `.part-section`, `.section-head`, `.section-title`, `.note` and `.section-state` are in all three parts, and `.card` and `.cols-2` are in two. `AdminRunsView.vue:552`/`:558` declares `.sources legend` twice. The old `AdminView` had the same repetition within one file; the split spread it over three. The lesson "Proaktywnie szukaj okazji do abstrakcji…" says to propose the clean-up while the code is small.
- **Fix A ⭐ Recommended**: A follow-up change (a refactor without behaviour changes): `useSectionRead(fetcher)` in `sectionState.ts`, and the section head and section card as a shared style or component on the kitchen sink.
  - Strength: this PR stays an approved, verified unit (CI, PR env and the owner's acceptance), and the refactor gets its own review.
  - Tradeoff: the copies stay on `main` until the next change.
  - Confidence: HIGH — the parts' unit tests cover the behaviour that a refactor must keep.
  - Blind spot: S-51 (the post panel) may add another part with the same copy if it comes first.
- **Fix B**: A refactor commit on this branch now, before `/10x-archive`.
  - Strength: no copies ever reach `main`.
  - Tradeoff: it reopens a PR the owner has already accepted, and needs another round of CI, visual tests and perhaps the PR env.
  - Confidence: MED — the CSS stays the same, so the baselines should not change, but that is not checked.
  - Blind spot: the focus timing of `sectionLoaded()` inside a shared function.
- **Decision**: FIXED via Fix A — queued as a follow-up refactor in `follow-ups/review-fixes.md` (after the merge, before or with S-51).

### F5 — „post(ów)” zamiast `plural()` w komunikacie przywrócenia

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/views/admin/AdminFailedPostsView.vue:182
- **Detail**: The restore message still has the hand-written `post(ów)` moved over from the old `AdminView:507`. The retry message in the same file (:338) uses `plural()` from `labels.ts`, as the plan requires for this part. The text is pinned in `AdminFailedPostsView.test.ts:354,552` and `e2e/admin.spec.ts:271`.
- **Fix**: `Przywrócono ${restored} ${plural(restored, 'post', 'posty', 'postów')} do oceny. Oceni je kolejny przebieg.`, and update the three assertions.
- **Decision**: FIXED — `plural(restored, …)` in the restore message; assertions in `AdminFailedPostsView.test.ts` (×2) and `e2e/admin.spec.ts` (×1).

### F6 — Tekst planu rozjechany z wykonaniem (styl paska części, złamanie pierwszego przepływu E2E)

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/components/AdminPartsNav.vue:45,60-62; context/changes/admin-panel-components/evidence/e2e-breaks.md
- **Detail**: Two places where the code differs from the plan's text.
  - Bar style:
    - the plan has the bar's line as `border-bottom` on the `nav`, and the code uses `box-shadow: inset 0 -1px 0 var(--line)`, with the reason in a comment;
    - the plan has a hover on `--surface-2`, and the code changes only the colour, as the prototype does (`prototype.css:908-911`);
    - so the plan was wrong, not the code.
  - First E2E flow (part click, `aria-current`, focus):
    - Phase 6 §1 lists it among the flows to break, but `e2e-breaks.md` has no break for it;
    - the file explains that the test comes from phase 3, not new;
    - criterion 6.2 says "każdy nowy test", so the criterion is met, but the §1 contract is not.
- **Fix**: Nothing in the code. Optionally one line in the PR body saying the bar's style follows the prototype, not the plan's text.
- **Decision**: FIXED — no code change; the PR #203 body has a section „Odstępstwa od tekstu planu” (the bar follows the prototype; flow 1 is a phase-3 test).
