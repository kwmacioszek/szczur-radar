<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Karta celu z proporcjami stanowisk (S-58) — przebieg 2

- **Plan**: context/changes/target-card-stance-shares/plan.md
- **Mode**: Deep
- **Date**: 2026-12-10
- **Verdict**: REVISE → SOUND (po poprawkach)
- **Findings**: 0 critical, 3 warnings, 1 observation
- **Previous review**: `plan-review.md` (F1–F8, all decided)

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | PASS |
| Plan Completeness | WARNING |

## Grounding
20/20 paths ✓, 9/9 symbols ✓, brief↔plan ✓; Progress↔Phase 5/5 phases, 26/26 criteria ✓

## Findings

### F1 — Faza 2 kończy się na czerwonym teście atrapy

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 2 §4, kryterium 2.4; Phase 3 §1
- **Detail**: Faza 2 dodaje `target-card.json` i `target-card-empty.json`, a trasa atrapy przychodzi w fazie 3. `mockApi.test.ts:475` („has a route for every contract file”) sam znajduje pliki, więc `npm test -- src/contract` (2.4) i commit fazy 2 są czerwone. Wyjście istnieje: `NOT_COVERED` (`:63-64`, „A phase that gives the file a route removes it”); plan go nie wymienia. Też: faza 3 §1 „typy … z fazy 3”, a typy są w fazie 2 §4 (ślad po przenumerowaniu).
- **Fix**: faza 2 dopisuje oba pliki do `NOT_COVERED` z powodem „trasa atrapy w fazie 3”, faza 3 je usuwa; „z fazy 3” → „z fazy 2”.
- **Decision**: FIXED

### F2 — Oczekiwania E2E i wzorca nie zgadzają się z danymi atrapy

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 5 §1 (E2E), §2 (`view-target`)
- **Detail**: Nazwa celu to najczęstsza forma, „Orlen” (`e2e/targets.spec.ts:92, :144`), a w domyślnej kolejności (`BY_POSTS`, `:14`) Orlen jest 7. z 11. Plan oczekuje obrazu „Stanowiska wobec orlen”, „Następny cel” → „2 z 11”, gotowości `view-target` na „1 z 11” i „Wszystkie posty o orlen”. Znacznik „Cel: orlen” (z `q`) jest poprawny.
- **Fix**: „Orlen” w nazwie dialogu, obrazie i odnośniku; karta Orlen „7 z 11”, „Następny cel” → PGE „8 z 11”; test wyłączonego „Poprzedni cel” z pierwszego celu (banki); `view-target` gotowy na „7 z 11”.
- **Decision**: FIXED

### F3 — Sonda nie może wysłać „tych samych stałych SQL”

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 2 §2 Contract, §5
- **Detail**: `ReadCostProbe` wysyła przez JDBC stałe repozytorium (`:401-408`). (a) SQL `findLatestOk` jest w adnotacji `@Query` (`AssessmentRepository.java:37-39`), nie w stałej; (b) `findAllById` encji `Post` to SQL Hibernate'a, który ładuje też `body` (wbrew „bez body”). Rekord `TargetStance` dostaje pola, więc zmienia się mapowanie `stance()` sondy (`:396`), a katalog czyta dwie kolumny więcej — jego mediany mogą przesunąć się względem 71 ms.
- **Fix**: dwie stałe — `AssessmentRepository.LATEST_WITH_STATUS` (używana przez `@Query`) i `PostRepository.CARD_POSTS` (tylko potrzebne kolumny, native); sonda wiąże obie, poprawia `stance()`, raport porównuje też trasy katalogu.
- **Decision**: FIXED

### F4 — Uzasadnienie REPEATABLE READ nie trzyma się kodu

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Key Discoveries (ostatni punkt), Critical Implementation Details
- **Detail**: Post z faktami jest `assessed` i nie zostanie oceniony ponownie (`PostTransitions.record` tylko z `assessing`, `claim` tylko `stored`/`failed`, `PostFacts.PROJECT` tylko przy `investment IS NULL`), więc fakty zawsze pochodzą z najnowszej oceny `ok` i „nowa ocena przesunęłaby `ordinal`” nie zachodzi. Izolacja jest tania (precedens `NightSummary`). Test „starsza ocena `ok` nic nie zmienia” zostaje sensowny: `PostSeeds.ok` przepisuje fakty z najnowszej (`refreshFacts`, `:152-155`).
- **Fix**: przeredagować zdanie: fakty i ocena są zgodne z założenia, `REPEATABLE READ` zostaje jako tania asekuracja (albo usunąć izolację).
- **Decision**: FIXED
