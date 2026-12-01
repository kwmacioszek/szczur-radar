# Review follow-ups: admin-panel-components (S-50)

From `reviews/impl-review.md` (2026-11-24). This is work for after the merge; it is not part of this PR.

## F4: Section reads and section styles shared by the admin panel's parts (refactor, no behaviour change)

- **Why**: the same section-read pattern has five copies:
  - in `AdminRunsView`: `loadSources`, `loadMissing` and `loadRuns`;
  - in `AdminQualityView`: `loadQuality`;
  - in `AdminFailedPostsView`: `loadFailed`.

  Each copy has the `latestX` response-order counter, the `loading`/`error`/`retrying` flags and `finally { settle; panel.sectionLoaded() }`.

  The scoped style repeats too:
  - in all three parts: `.part-section`, `.section-head`, `.section-title`, `.note` and `.section-state`;
  - in `AdminRunsView` and `AdminQualityView`: `.cards`/`.cols-2` and `.card`;
  - in `AdminRunsView.vue`: `.sources legend` is declared twice.

  See the lesson "Proaktywnie szukaj okazji do abstrakcji…".
- **What**:
  - `useSectionRead(fetcher, { heading, errorState, panel })` in `src/views/admin/sectionState.ts`: the counter, the flags, `sectionFocus` and `sectionLoaded`.
  - The section heading and card either as a shared style or as a component in `src/components/`, on the kitchen sink.
- **Done when**:
  - the parts' unit tests, the E2E tests and the visual tests are green without changing any assertion or baseline;
  - every one of the five reads uses `useSectionRead`;
  - the copied CSS is gone from the parts.
- **When**: before or together with S-51 (the post panel), so a new part does not add another copy.
