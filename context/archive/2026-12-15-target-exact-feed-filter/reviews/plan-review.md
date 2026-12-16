<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Lista postów celu po dokładnym kluczu

- **Plan**: context/changes/target-exact-feed-filter/plan.md
- **Mode**: Deep
- **Date**: 2026-12-15
- **Verdict**: SOUND
- **Findings**: 0 critical, 2 warnings, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding

31/31 paths ✓. Symbols ✓: `MATCHING_TARGETS`, `TARGET_STANCES`, 4/4 call sites of `new TargetStance(`, 4/4 files with `new PostFilter(`, `InvalidKeyException`, `frequentName`/`rareName`, the mock's `targeted`, `FeedFilter.submit`, `FILTER_KEYS`. Progress↔Phases ✓. brief↔plan ✓.

The recorded scenario days have keys contained in others (`ai`⊂`OpenAI`, `etf`⊂`ETFów`, `pl`⊂`PLTR`) and a quote whose lower case differs from its key (`#meczennicyunimlot`). The deliberate break 2.5 therefore really turns the card = list scenario red.

## Findings

### F1 — NUL in `target` gives 500, not 400

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 2 — §1 TargetKey, §2 PostController, §4 PostsApiIT
- **Detail**: The `TargetKey.parse` contract rejects only a key that is too long or empty, and `AnchorText.normalize` keeps NUL. The list sends `target` to SQL, and Postgres refuses `\0` in `text`, which gives 500 `internal_error`. `PostsApiIT` was to expect 400. `q` and `search` have `@Pattern(regexp = "[^\\x00]*")` (`PostController.java:111`, `:118`). The files of the new exception and its handler were not named.
- **Fix**: `@Pattern` on `target` in `PostController.list`, with `TargetKey.parse` and the card unchanged. Name the files `InvalidTargetKeyException` and `InvalidTargetKeyExceptionHandler`.
- **Decision**: FIXED (Fix in plan)

### F2 — The TargetKeyRuleIT corpus has no size and no inputs Postgres can't take

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 — §2 Test zgodności reguły
- **Detail**: The plan said every BMP code point. That includes U+0000, which Postgres refuses in `text`, and U+D800–DFFF, which JDBC sends as "?". `Gen.java` excludes both, but the plan did not say so. The random strings had no count. The test runs one query per input in 2 databases, inside `verify` with `timeout-minutes: 15`.
- **Fix**: Exclusions as in `Gen.ok`, 20 000 random strings, batches through `unnest(?::text[])` compared in Java, the IT within tens of seconds.
- **Decision**: FIXED (Fix in plan)

### F3 — Normalizing a key from the database again is not tested

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1 — §2; Desired End State
- **Detail**: The SPA sends the SQL key back through `TargetKey.parse` (Java). Card = list therefore rests on `AnchorText.normalize(sqlKey) == sqlKey`. The IT checked only SQL(x) == Java(x).
- **Fix**: An assertion of that idempotence in `TargetKeyRuleIT` for every input, the sigma one included.
- **Decision**: FIXED (Fix in plan)

### F4 — Production's PostgreSQL version and the size of post_targets are not read

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Migration Notes; Faza 4 §3
- **Detail**: `pg_unicode_fast` exists only from PostgreSQL 18, and `postgres("postgres", …)` in `railway.ts` pins no version. The lock time of the `ALTER` was an estimate.
- **Fix**: A read-only `SELECT version(), count(*) FROM post_targets` on production before the merge, recorded in the V19 description in `deploy-plan.md`: new criterion 4.9. The owner's manual row became 4.10.
- **Decision**: FIXED (Fix in plan)
