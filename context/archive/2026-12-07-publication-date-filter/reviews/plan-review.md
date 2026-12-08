<!-- PLAN-REVIEW-REPORT -->
# Plan Review: S-55: filtr listy postów po dacie publikacji

- **Plan**: context/changes/publication-date-filter/plan.md
- **Mode**: Deep
- **Date**: 2026-12-07
- **Verdict**: SOUND
- **Findings**: 0 critical, 3 warnings, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding

21/21 paths ✓, 10/10 symbols ✓ (`PostFilter`, `FEED`/`FEED_PAGE`/`FEED_COUNTS`, `PipelineRunService.ZONE`, `ApiError.response`, `ContractValueBinding`, `FILTER_KEYS`, `sameFilter`, `compact`, `warsawStart`, `FEED_PAGE_SIZE`), brief↔plan ✓, Progress↔Faza ✓ (3/3/7/6 kryteriów).

Weryfikacja w kodzie (sub-agent):
- Wiązanie `null` jako `Instant` w natywnym zapytaniu: Spring Data JPA 4.0.7 przekazuje `TypedParameterValue` z typem `Instant`, więc `CAST(:x AS timestamptz)` powinno działać. Potwierdza to tylko kod źródłowy bibliotek, w repozytorium nie ma jeszcze takiego przypadku; rozstrzygną testy IT planu.
- Każde miejsce w `FeedView` / `PostPanel`, które buduje adres listy, przechodzi przez `filterToQuery` albo kopiuje cały `route.query`.
- Posty `PrEnvScenariosIT` leżą wyłącznie w dniach warszawskich 1.10 (Wykop, 16; cztery z nich są 30.09 w UTC) i 27.10 (Reddit, 20). `size=100` wystarcza.
- `groupByDay` liczy dni w strefie `Europe/Warsaw`. Konfiguracje E2E i wizualna mają `pl-PL` i `Europe/Warsaw`.

## Findings

### F1 — Plan pomija responseTypes.test.ts i typ FILTER_KEYS

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — szybka decyzja, poprawka oczywista i wąska
- **Dimension**: Plan Completeness
- **Location**: Faza 2, §1 i §2
- **Detail**: Plan twierdził, że `from?:`/`to?:` w `PostFilter` nie łamią `responseTypes.test.ts`. Ten test ma jednak listę dozwolonych pól opcjonalnych `ALLOWED['posts.ts'] = ['q','kind','direction']` (`:16`), więc bez dopisania `from` i `to` byłby czerwony. Poza tym `FILTER_KEYS` ma `satisfies readonly (keyof PostFilter)[]`, `activeFilterKeys` czyta `filter[key]`, a `withoutFilterKey` robi `delete rest[key]`. `'date'` nie jest kluczem `PostFilter`.
- **Fix**: Dopisać `from` i `to` do `ALLOWED['posts.ts']`. W §2: `FILTER_KEYS` traci `satisfies`, a `activeFilterKeys`/`withoutFilterKey` dostają jawny przypadek `'date'`.
- **Decision**: FIXED

### F2 — Test E2E „samo „Od”” niczego nie rozróżnia

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — szybka decyzja, poprawka oczywista i wąska
- **Dimension**: Blind Spots
- **Location**: Faza 3, §5 (Testy E2E)
- **Detail**: Atrapa ma 78 postów z 12.10, lista idzie od najnowszych, a strona ma 50 wierszy. Test `from=2026-10-12` z asercją „ostatni wiersz z 12.10” przechodzi więc także bez filtra i nie byłby czerwony na złamaniu (kryterium 3.4).
- **Fix**: Test „samo „Do”” z `to=2026-10-10` (2 posty), znacznik „Do 10.10.2026”, jeden nagłówek dnia, liczby przełącznika.
- **Decision**: FIXED

### F3 — Kryterium 3.7 wskazuje kontrolę, która nie sprawdza aplikacji

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — szybka decyzja, poprawka oczywista i wąska
- **Dimension**: Plan Completeness
- **Location**: Faza 3, kryterium 3.7
- **Detail**: Kryterium dopuszczało „test E2E albo `pages` design-check”. `design-check pages` sprawdza jednak statyczne prototypy, a nie aplikację (`tools/design-check/README.md:30`), a §5 nie wymieniała testu E2E dla 320 px.
- **Fix**: Nowy test w istniejącym bloku 320 px `e2e/feed.spec.ts` (`:139-160`) z otwartym panelem i datami, `scrollWidth <= 320`. Bez alternatywy `pages`.
- **Decision**: FIXED

### F4 — Nie wiadomo, jak list() odda 400 przy odwróconym zakresie

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🏃 LOW — szybka decyzja, poprawka oczywista i wąska
- **Dimension**: Plan Completeness
- **Location**: Faza 1, §2 (PostController)
- **Detail**: `list()` zwraca `PostPage`, więc wzorca `return ApiError.response(...)` nie da się użyć wprost, a plan zostawiał wybór implementującemu. `ContractRegistry` wiąże trasę z jawną klasą `PostController$PostPage` (`:50`), więc obie drogi działają.
- **Fix**: `list()` zostaje przy `PostPage`. Prywatny wyjątek kontrolera i jego `@ExceptionHandler` → `ApiError.response(ErrorCode.INVALID_REQUEST)`, jak `PostNotFoundException`.
- **Decision**: FIXED

### F5 — Reguła dnia w API nie jest ta sama co w SPA, a dwa uzasadnienia są nieścisłe

- **Severity**: 🔎 OBSERVATION
- **Impact**: 🏃 LOW — szybka decyzja, poprawka oczywista i wąska
- **Dimension**: Blind Spots
- **Location**: Faza 1, §2 i §4; Key Discoveries
- **Detail**:
  - `iso = ISO.DATE` to `DateTimeFormatter.ISO_DATE`, który przyjmuje sufiks strefy (`2026-10-11Z`). SPA i atrapa go odrzucają.
  - 500 przy skrajnym roku daje `LocalDate.MAX.plusDays(1)` i granica `timestamptz` (rok 294276), a nie każdy rok powyżej 9999.
  - Pusty `from=` obsługuje konwersja Springa, a nie `ContractValueBinding`.
- **Fix**: Format dokładnie `yyyy-MM-dd` (`pattern = "uuuu-MM-dd"` albo `ISO.DATE` z regułą `^\d{4}-\d{2}-\d{2}$`) i przypadek 400 `from=2026-10-11Z`. Poprawione uzasadnienie roku i droga pustego parametru (także w `plan-brief.md`).
- **Decision**: FIXED
