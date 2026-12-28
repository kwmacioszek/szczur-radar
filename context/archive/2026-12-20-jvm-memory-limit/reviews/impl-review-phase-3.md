<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Ograniczenie pamięci JVM w szczur-radar-api

- **Plan**: context/changes/jvm-memory-limit/plan.md
- **Scope**: Phase 3 of 3
- **Reviewed phases**: 3
- **Date**: 2026-12-28
- **Verdict**: APPROVED
- **Findings**: 0 critical, 2 warnings, 5 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | PASS |
| Success Criteria | PASS |

Success Criteria: every Phase 3 automated check passes again (README without `MaxRAMPercentage=75`; `UseG1GC` in README; `jvm-memory-limit` in `infrastructure.md`; `## jvm-memory-limit` at `deploy-plan.md:3400` with steps 0–6; `render_roadmap_svg.py` passes, SVG unchanged; PR env evidence in `evidence/pr-env.md`). The exception, `UseG1GC` in `REPOSITORY_GUIDELINES.md`, is the owner's decision of 2026-12-28: after #226 the file no longer describes the image. Phase 3 has no Manual rows. Plan drift check: every planned item MATCH (evidence, table, pointers at `:56`/`:109`, section, runbook 0–6, rollback, ignored-variables row, README, infrastructure block, roadmap note); the numbers agree with the Dockerfile, `ci.yml` and `gc-production.md`. No secrets in the files.

## Findings

### F1 — Step 3 claims a variable delete always redeploys

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md:3423, :3430
- **Detail**: "deleting a variable redeploys the service" / "(it redeploys the API)". The same file recorded at :1452 (S-19), :1467 and :2339 (S-34) that `railway variable delete` has no `--skip-deploys` and may redeploy or be staged. If staged, the variable stays live and step 3's check (next start log without `Picked up JAVA_TOOL_OPTIONS`) waits for a start that never comes. The wrong assertion came from the plan itself ("`railway variable delete` wdraża API ponownie").
- **Fix**: Reword both places after S-34: "it may redeploy the API, or the deletion may be staged — then deploy the staged change in the dashboard".
- **Decision**: FIXED

### F2 — Step 3 has no deploy-safety check before the manual delete

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md:3427, :3430
- **Detail**: The merge is protected by CI's deploy guard, a manual variable delete is not. Step 0 says "not while a run is `RUNNING`" without how to check it; S-19 (:1467) says "check `/api/deploy-safety` again before each one".
- **Fix**: Add to step 3: "right before the delete, `GET /api/deploy-safety` answers `safe: true` (or `/admin` shows no running run)".
- **Decision**: FIXED

### F3 — 477 vs 478 MiB for migrate's default heap; undated row

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: context/deployment/deploy-plan.md:122, :3417 (vs :3429)
- **Detail**: The Max heap row and the "Reach" bullet say "≈ 477 MiB"; step 2, `pr-env.md` and `gc-production.md` show `478M`, what the JVM prints. The row "API memory at rest before the change (after `78fa566`, #229)" carries no date, unlike the other rows.
- **Fix**: Use 478 MiB (as printed) in both places and add the measurement date of 553 MB from #229.
- **Decision**: FIXED (478 MiB w obu miejscach; data 2026-12-20 przy wierszu 553 MB)

### F4 — PR env "highest after" claim without its raw lines; "zajęta" ambiguous

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/jvm-memory-limit/evidence/pr-env.md:37, :47
- **Detail**: "Najwyższe „po” startu w PR env: 75 MiB" — the file quotes only `GC(59)` onwards; `GC(1)`–`GC(58)` (read in the session, max after 74 MiB) are not stored, unlike phase 1's raw logs. „zajęta sterta 184 → 90 → 78” means the committed heap here, while the column „zajęte” in `gc-production.md` is the "before" value.
- **Fix**: Store the PR env's server GC lines (RailQL, 7-day retention) in `evidence/pr-env/` and say „zajęta przez JVM (committed)” in `pr-env.md`.
- **Decision**: FIXED (surowe linie w evidence/pr-env/server-gc.log; 74/75 MiB; „committed”)

### F5 — Rollback has no word on the missing variable-only lever

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md:3437
- **Detail**: With `-XX:+ExitOnOutOfMemoryError` repeated OOMs become a restart loop under Railway's on-failure policy, and `JAVA_TOOL_OPTIONS` cannot raise `-Xmx` (the `ENTRYPOINT` wins). The only levers are a revert or a Dockerfile PR (CI + human merge).
- **Fix**: One sentence in Rollback: no variable-only emergency lever; a crash loop shows through the "deployment crashed" rule; the fix is the revert.
- **Decision**: FIXED

### F6 — Older text describes api-container-smoke and the roadmap attempt incompletely

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: context/deployment/deploy-plan.md:111; context/foundation/roadmap.md:497
- **Detail**: `:111` lists `api-container-smoke` as migrate + `/api/health` + `/api/ready`, without the limits and the JVM flag check (not required by the plan). The roadmap note "Ta próba odpada" concerns `-XX:+UseSerialGC` only; `-XX:TieredStopAtLevel=1` through `JAVA_TOOL_OPTIONS` stays possible, and the wording can read as dropping both.
- **Fix**: Append "since `jvm-memory-limit`: with Railway's limits and the JVM memory flag check" at `:111`; make the roadmap note name `-XX:+UseSerialGC` only.
- **Decision**: FIXED (oba: deploy-plan.md:111 i roadmapa)

### F7 — infrastructure.md update block out of date order

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: context/foundation/infrastructure.md:17
- **Detail**: The block "Update 2026-12-28" sits between 2026-10-06 and 2026-10-09; the other blocks are in ascending date order. The plan placed it there (under the `api-docker-image` block), so it follows the plan, not a drift.
- **Fix**: Move it after the 2026-10-20 (F-04) block, ending with a pointer to `api-docker-image`.
- **Decision**: FIXED (blok za 2026-10-20, z odsyłaczem do api-docker-image)
