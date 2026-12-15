<!-- PLAN-REVIEW-REPORT -->
# Plan Review: S-54 sortowanie listy postów (post-list-sorting)

- **Plan**: context/changes/post-list-sorting/plan.md
- **Mode**: Deep
- **Date**: 2026-12-13
- **Verdict**: REVISE → SOUND po poprawkach
- **Findings**: 1 critical, 1 warning, 1 observation

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | FAIL |
| Plan Completeness | WARNING |

## Grounding
21/21 paths ✓, 8/8 symbols ✓, brief↔plan ✓, Progress↔Fazy ✓. Sprawdzone w kodzie:
- `ContractValueBinding` dopasowuje wartość dokładnie, z rozróżnieniem wielkości liter.
- `PostRepositoryQueriesTest` przypina tekst bajt w bajt tylko dla listy i listy z warunkiem na cel.
- Scenariusz PR env: 34 posty przy `size=100`.
- `PostRepository` i `PostOrder` są poza testami mutacyjnymi.
- Sonda wymaga dokładnie 3 tras bez indeksu; nowe trasy z planu korzystają z indeksu.

## Findings

### F1 — „Starsze” prowadzi do nowszych postów przy „od najstarszych”

- **Severity**: ❌ CRITICAL
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Faza 3 (ekran), Faza 4 (ui-design.md)
- **Detail**: `FeedView.vue:451-458` rysuje `PagerNav` z domyślnym wariantem `'time'`. Ten wariant ma na stałe słowa: previous „Nowsze”, next „Starsze” (`PagerNav.vue:23-25`). Przy `order=oldest` strona 0 ma najstarsze posty, więc „Starsze” prowadzi do nowszych. Plan nie wspominał pagera, a żaden z planowanych testów tego nie łapał.
- **Fix A ⭐ Recommended**: wariant `labels: 'time-ascending'` („Starsze” wstecz, „Nowsze” dalej), wybierany przez FeedView według porządku.
  - Strength: słowa dalej mówią o czasie, jak chce ui-design.md.
  - Tradeoff: dochodzi przykład w katalogu, test komponentu, test E2E, zdanie w ui-design.md i wzorzec `kitchen-sink-stronicowanie`.
  - Confidence: HIGH — słowa pagera to jedna mapa `WORDS`.
  - Blind spot: kolejność przycisków do oceny na zrzutach.
- **Fix B**: przy `oldest` wariant `'order'` („Poprzednie”/„Następne”).
  - Strength: bez nowego wariantu.
  - Tradeoff: wyjątek od reguły ui-design.md.
  - Confidence: HIGH.
  - Blind spot: None significant.
- **Decision**: FIXED (Fix A). W planie:
  - Faza 3: nowy podpunkt §3 „Słowa stronicowania”;
  - przykład w katalogu, test E2E, złamanie w 3.4 i wzorzec `kitchen-sink-stronicowanie`;
  - Faza 4: sekcja Stronicowanie w ui-design.md;
  - 3.1 obejmuje `PagerNav.test.ts`;
  - 4.7 obejmuje słowa stronicowania.

### F2 — Plan nie mówi, jak isFilterActive traktuje porządek

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 2, §1 (feedFilter.ts)
- **Detail**: Od `isFilterActive` zależą `noMatch`, `noInvestment` („Pokaż wszystkie”), `resultText` i `errorText` (`FeedView.vue:80-186`). Plan o tej funkcji nie mówił. Gdyby `order` do niej trafił, sam `?order=oldest` zmieniłby puste stany i komunikaty.
- **Fix**: `isFilterActive` pomija `order`, z testem `isFilterActive({ order: 'oldest' }) === false`.
- **Decision**: FIXED

### F3 — Pusty order= jest w atrapie, a w API nie

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §5 (PostsApiIT), Faza 2 §3 (mockApi.test.ts)
- **Detail**: Sondy atrapy przypinają `order=` → 200. W API to zachowanie `defaultValue` Springa, którego żaden test w repo nie przypina.
- **Fix**: w PostsApiIT `order=` → 200 z echem `newest`.
- **Decision**: FIXED
