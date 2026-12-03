<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Domyślnie tylko posty inwestycyjne z przełącznikiem zakresu (S-52)

- **Plan**: context/changes/investment-posts-by-default/plan.md
- **Mode**: Deep
- **Date**: 2026-12-03
- **Verdict**: REVISE → SOUND po poprawkach
- **Findings**: 0 critical, 6 warnings, 0 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | WARNING |
| Lean Execution | PASS |
| Architectural Fitness | WARNING |
| Blind Spots | WARNING |
| Plan Completeness | PASS |

## Grounding

24/24 ścieżki ✓; 6/6 symboli ✓ (`Provenance.Source`, `Relevance.NOT_INVESTMENT_RELATED`, `ContractValueBinding`, `ix_posts_stage_published`, `findPage` tylko w `PostRepositoryIT`, `SpaRulesTest.VALUES`); brief↔plan ✓; Progress↔Faza ✓.

Potwierdzone w kodzie:
- Każdy post `assessed` ma ocenę `ok`, zapisaną w tej samej transakcji (`PostTransitions.record`). `output` takiej oceny nie jest `NULL` (V3:166).
- `SpaRulesTest` ma jawną mapę `VALUES`, a `ContractTypes` nie przyjmuje `Map`, więc `ScopeCounts` musi być rekordem.
- Profil `measurement` uruchamia klasę spoza `*Test` przez `-Dtest`, o ile ma ona `@Tag("measurement")`.
- Każda sekcja katalogu ma własny zrzut, więc nowa sekcja nie zmienia zrzutów pozostałych.

## Findings

### F1 — Ziarna PostsApiIT zapisują oceny jako odsiew

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Faza 1, §3 Testy API
- **Detail**: `PostSeeds.ok` (`PostSeeds.java:105-108`) zapisuje `validOutput()` (inwestycyjny, z celami) z `Provenance.prefilter(...)`. W produkcji to połączenie nie występuje. `PostsApiIT` woła `seeds.ok` 30 razy, a `okByModel` tylko 3. Przy domyślnym zakresie `investment` posty z testów listy i filtrów wypadają z wyniku.
- **Fix A ⭐ Recommended**: `ok` zapisuje pochodzenie od modelu, a nowe `prefiltered(postId, at)` zapisuje `Prefilter.noContentOutput()` z pochodzeniem z odsiewu.
  - Strength: S-57–S-59 nie wpadną w tę samą pułapkę, a testy filtrów sprawdzają ścieżkę domyślną.
  - Tradeoff: trzeba przejrzeć trzy inne IT.
  - Confidence: MED.
  - Blind spot: asercja `resultSource` w `PostsApiIT:129`.
- **Fix B**: tylko `PostsApiIT` przechodzi na `okByModel`.
- **Decision**: FIXED (Fix A)

### F2 — Zmiana samego zakresu nie przeładuje listy

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 3, §2 Ekran postów
- **Detail**: `watch([page, filter])` w `FeedView.vue:244-252` kończy się `return`, gdy zmienił się inny klucz adresu.
- **Fix**: zakres wchodzi do źródeł watchera jako trzeci przypadek. Dochodzi test jednostkowy.
- **Decision**: FIXED

### F3 — PrEnvScenariosIT ma jeszcze dwa miejsca do zmiany

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1, §3 (PrEnvScenariosIT)
- **Detail**: Plan nie obejmował :359-360 (`total == WYKOP_FETCHED`) ani szukania posta z r/inwestowanie (:276-280). Nagrania mają 7 postów `not_investment_related`.
- **Fix**: plan opisuje oba miejsca i stałą 7, którą implementujący potwierdza z nagrań.
- **Decision**: FIXED

### F4 — Lista testów SPA łamanych przez nowe dane atrapy jest niepełna

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1, §6
- **Detail**: Plan nie wymieniał tych miejsc:
  - `ORLEN_BULLISH_POSTS` 20 → 24;
  - `shell.spec.ts:125`;
  - podział dni 28/22 → 10/40;
  - `post.spec.ts` (post 104 zamiast 101, „uzytkownik50”);
  - założenie wariantów w `view-posts`.
- **Fix**: plan wymienia je w §6.
- **Decision**: FIXED

### F5 — Kontrola w PR env działa na pustej bazie

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: End-State Alignment
- **Location**: Faza 4, kryterium 4.4
- **Detail**: Świeże PR env ma pustą bazę, jak w S-51. Kroki przeszłyby przy 0/0.
- **Fix**: nowy krok uruchamia jednodniowy przebieg, gdy baza jest pusta, a kontrola wymaga M > N.
- **Decision**: FIXED

### F6 — Nowy pusty stan „Brak postów inwestycyjnych” jest poza projektem UI

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architectural Fitness
- **Location**: Faza 3, §2; Faza 4, §1
- **Detail**: Wiersz `state-empty` w `ui-design.md` nie zna tego stanu, a faza 4 mówiła „innych zmian `ui-design.md` brak”.
- **Fix**: stan trafia do edycji `ui-design.md` i do akceptacji właściciela w 4.6.
- **Decision**: FIXED
