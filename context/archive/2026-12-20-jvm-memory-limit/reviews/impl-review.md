<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Ograniczenie pamięci JVM w szczur-radar-api

- **Plan**: context/changes/jvm-memory-limit/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-12-28
- **Verdict**: APPROVED (all findings fixed in triage, 2026-12-28)
- **Findings**: 0 critical, 2 warnings, 4 observations

Phase 1 is in scope although its Manual rows 1.4 and 1.5 are unticked: they are human checks. The evidence shows both were done: 1.4 on 2026-12-21 and 1.5 on 2026-12-27. Phase 3 was already reviewed in `impl-review-phase-3.md`, and its F1–F7 are fixed in 578f3bf4.

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | PASS |
| Success Criteria | WARNING |

## Success criteria re-run (2026-12-28)

- 2.1: `grep -c MaxRAMPercentage szczur-radar-api/Dockerfile` returns 0, and the `ENTRYPOINT` has all seven flags. PASS
- 2.4 and 2.5: `gh pr checks 232` shows 13 of 13 passing, and the job log of run 52265389331 has the three `found:` lines. PASS
- 3.4:
  - README has no `MaxRAMPercentage=75`, and `UseG1GC` appears there once.
  - `infrastructure.md` mentions `jvm-memory-limit` once.
  - `deploy-plan.md:3400` has `## jvm-memory-limit`.
  - `REPOSITORY_GUIDELINES.md` has `UseG1GC` 0 times, by the owner's decision (see F2). PASS except for F2.
- 3.5: `python3 tools/render_roadmap_svg.py` passes with no diff in `docs/visuals/`. PASS
- 1.1–1.3:
  - The raw logs, recounted, give the same numbers as the tables, apart from F3.
  - The highest "after" is 137 MiB (`GC(38) Pause Cleanup 137M->137M(224M)`, 2026-12-22 00:32:08).
  - N = max(384, ceil(274/128)×128) = 384 ≤ 1024.
  - Six nights are recorded plus a day session, dumped within 7 days.
  - Result: PASS.
- Phase 2.2, 2.3 and Phase 3.1–3.3 (local docker runs, PR env) were checked during implementation. The evidence is in `evidence/pr-env.md` and in the phase 2 commit; they were not re-run.
- The secrets scan of `evidence/**` is clean. It found only JVM and GC lines, Spring start lines, PR env IDs and URLs, and the production deployment short ID.

## Findings

### F1 — CI guard reads `-Xmx` from the Dockerfile comment, not the ENTRYPOINT

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: .github/workflows/ci.yml:339 (against szczur-radar-api/Dockerfile:26 and :34)
- **Detail**:
  - `grep -o -- '-Xmx[0-9]*m' szczur-radar-api/Dockerfile | head -n 1` first matches the comment `#   -Xmx384m …` on Dockerfile line 26, not the `ENTRYPOINT` on line 34.
  - Today both say 384. A later change that edits only the `ENTRYPOINT` turns CI red with a misleading error: it expects `384M` while the JVM prints the new value.
  - The check never gives a false green. Still, it does not read "what the image runs", as the plan intends.
  - It also contradicts `deploy-plan.md:3416`: "reads `-Xmx<N>m` from the Dockerfile … A later change of `-Xmx` is a Dockerfile change alone".
- **Fix**: `n=$(grep '^ENTRYPOINT' szczur-radar-api/Dockerfile | grep -o -- '-Xmx[0-9]*m' | head -n 1 | tr -dc '0-9')`
- **Decision**: FIXED (Fix now)

### F2 — Owner's skip of `REPOSITORY_GUIDELINES.md` is not recorded; row 3.4 claims it

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/jvm-memory-limit/plan.md:318, change.md (Notes)
- **Detail**:
  - The ticked row 3.4 says "README i `REPOSITORY_GUIDELINES.md` z `UseG1GC`", but `grep -c UseG1GC REPOSITORY_GUIDELINES.md` returns 0.
  - The owner decided to skip it: after PR #226 the file no longer describes the image, and its own rule forbids slice additions. That decision lives only in the PR body and the phase 3 commit message.
  - Nothing in the change folder records it, and after the squash-merge the archive would state something untrue.
- **Fix**: Add one sentence to `change.md` "## Notes": the `REPOSITORY_GUIDELINES.md` part of criterion 3.4 was skipped by the owner's decision on 2026-12-28, because of #226 and the file's rule.
- **Decision**: FIXED (Fix now)

### F3 — Starts table in `gc-production.md` has wrong per-process counts and a mislabelled column

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: context/changes/jvm-memory-limit/evidence/gc-production.md:13-15
- **Detail**:
  - The "Linie „Pause”" column says 50 / 45 / 43. The raw `2026-12-21-starts.log` gives 47 / 48 / 43; the total of 138 is right.
  - The "Najwyższe „zajęte”" column holds the committed values 189 / 254 / 181. The highest "before" values are 160 / 183 / 156.
  - The nights table and `pr-env.md` use "zajęte" = "before".
  - N is not affected.
- **Fix**: Change the counts to 47 / 48 / 43 and "zajęte" to 160 / 183 / 156.
- **Decision**: FIXED (Fix now)

### F4 — Dockerfile comment calls the measured "after" value "live heap"

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-api/Dockerfile:26
- **Detail**: "2 x the highest live heap measured on production". The plan ("Debug & observability") says "after" is only an upper bound of live data. The README's wording ("sterta po GC") is the accurate one.
- **Fix**: "live heap" → "heap after GC".
- **Decision**: FIXED (Fix now)

### F5 — 384 is repeated as text in several places; deploy-plan says "a Dockerfile change alone"

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md:3416; Dockerfile:26,30; README.md:273,276; deploy-plan runbook steps 2 and 4 (384M, 288 MiB)
- **Detail**: A later change of `-Xmx` has to update about five text locations, and CI enforces only the `ENTRYPOINT` (after F1). The deploy-plan sentence holds only for the CI check.
- **Fix**: In `deploy-plan.md:3416`, change "A later change of `-Xmx` is a Dockerfile change alone" to "A later change of `-Xmx` needs no CI change; the Dockerfile comment, README and this section quote the value".
- **Decision**: FIXED (Fix now)

### F6 — `MaxDirectMemorySize` default drops with `-Xmx`, not mentioned

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md (section `jvm-memory-limit`, "What changes")
- **Detail**:
  - The default limit on direct (NIO) buffers follows the max heap, so it falls from about 1432 MiB to 384 MiB.
  - The app uses the JDK HttpClient and RestClient without heavy direct buffers, and the PR env plus CI ran clean, so a real effect is unlikely.
  - The plan's "NOT doing" covers `MaxDirectMemorySize` as a limit, but not this side effect.
- **Fix**: Add a half-sentence to the `-Xmx384m` bullet in "What changes": the default `MaxDirectMemorySize` follows `-Xmx` (384 MiB); the app has no heavy NIO buffers.
- **Decision**: FIXED (Fix now)
