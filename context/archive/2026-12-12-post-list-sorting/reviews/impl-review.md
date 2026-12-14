<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-54: sortowanie listy postów (post-list-sorting)

- **Plan**: context/changes/post-list-sorting/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-12-14
- **Verdict**: APPROVED
- **Findings**: 0 critical, 1 warning, 3 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | PASS |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

Kryteria automatyczne uruchomione ponownie 2026-12-13/14 na `5609df90`:

- `./mvnw -B verify`: 481 testów integracyjnych, BUILD SUCCESS;
- `./mvnw -B -Pmutation test`: BUILD SUCCESS, `SurvivingMutantsTest` zielony;
- `npm test`: 1848 testów;
- `npm run build`: przechodzi;
- `npm run e2e`: 154 testy;
- `npm run visual:docker`: 148 testów;
- `design-check app`: OK, 73 pary;
- `roadmap.svg`: regeneracja bez różnicy;
- `gh pr checks 216`: 13/13 pass;
- `ReadCostProbe -Dcost.threshold=450`: BUILD SUCCESS, obciążenie na starcie 4,73.

Kryterium 4.5 ma dowód w `evidence/pr-env/README.md`. Wiersze ręczne 4.6 i 4.7 czekają na właściciela.

Odchylenia od planu:

- Teksty SQL „od najnowszych” są bajt w bajt takie jak na `main`. Sprawdzone ręcznym złożeniem stałych.
- Teksty „od najstarszych” mają `ASC` w obu kolumnach i w obu `ORDER BY`, a wybiera je Java przez `switch`.
- Pliki spoza planu (`src/api/pipeline.test.ts`, `responseTypes.test.ts`, pomocnicze funkcje w `FeedView.test.ts` w fazie 1) są konieczne i uzasadnione.
- Nic z „What We're NOT Doing” nie weszło.

## Findings

### F1 — Panel filtrów w katalogu komponentów nie mieści się w swoim przykładzie

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/views/KitchenSinkView.vue:1740
- **Detail**:
  - Otwarty panel `FeedFilter` jest pozycjonowany absolutnie i urósł o wiersz „Kolejność”, a opisy przykładów w sekcji „Filtry” zajmują teraz po dwie linie. Mimo to `.filter-sample.open { min-height: 47rem; }` zostało bez zmian.
  - We wzorcach `light-375/kitchen-sink-filtry.png` i `dark-375/kitchen-sink-filtry.png` przyciski „Wyczyść filtry” i „Filtruj” są ucięte u dołu.
  - We wzorcach `kitchen-sink-wiersz-posta.png` krawędź i cień panelu nachodzą na nagłówek „Wiersz posta”.
  - Te wzorce trafiły do commitu `42128ac6`, a opis PR #216 zalicza `wiersz-posta` do wzorców „bez widocznej zmiany”. Zasady repozytorium nie pozwalają przyjąć wzorca tylko po to, żeby CI było zielone.
  - Opis PR i commit fazy 3 mówią o 40 wzorcach, a zmieniło się 39.
  - Prawdziwy widok `view-posts-filters` jest poprawny.
- **Fix**:
  - Podnieść `min-height` przykładu tak, żeby otwarty panel mieścił się w sekcji (ok. 53rem).
  - Uruchomić `npm run visual:update` i obejrzeć wzorce `kitchen-sink-*` przy 375 px.
  - Poprawić w opisie PR sekcję wzorców (grupy i liczbę).
- **Decision**: FIXED — `.filter-sample.open` 53rem, wzorce 375 px odświeżone (`npm run visual:update`), opis PR poprawiony

### F2 — Teksty wyszukiwania „od najnowszych” nie są przypięte dosłownie

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryQueriesTest.java:46
- **Detail**:
  - `SEARCH_PAGE_END` został rozbity na `SEARCH_PAGE_ROWS`, `PAGE_LIMIT` i `SEARCH_PAGE_RESULT`.
  - Test przypina dosłownie tylko `FEED_PAGE`, `TARGET_FEED_PAGE` i dwa liczniki. Dla trzech tekstów wyszukiwania sprawdza tylko, że wersja „od najstarszych” to wersja „od najnowszych” z `DESC` zamienionym na `ASC`.
  - Zmiana wspólnego fragmentu przeszłaby więc niezauważona, a `REPOSITORY_GUIDELINES.md` mówi, że test pilnuje bajtów wszystkich tekstów „od najnowszych”.
  - Dziś teksty są identyczne z `main` (sprawdzone ręcznie).
- **Fix**: Przypiąć w `PostRepositoryQueriesTest` dosłowny tekst `SEARCH_PAGE_END` z `main`.
- **Decision**: FIXED — `PostRepositoryQueriesTest.theSearchesPageEndIsTheSameText` przypina dosłowny tekst z `main`; czerwony na zmianie `SEARCH_PAGE_ROWS`

### F3 — Status S-54 w roadmapie i w danych SVG się rozjechał

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: tools/render_roadmap_svg.py:243
- **Detail**:
  - `/10x-goal-implement` przestawił S-54 w `roadmap.md` na `in-progress` (wiersz 131 i blok S-54, commit `13df5ff4`).
  - `render_roadmap_svg.py` nadal ma `"proposed"`, a REPOSITORY_GUIDELINES wymaga aktualizacji danych SVG przy każdej zmianie roadmapy.
  - `/10x-archive` i tak ustawi `done` w obu miejscach.
- **Fix**: Ustawić S-54 w `render_roadmap_svg.py` na status „w toku” (klucz `progress`, jak w `CARD_BORDER`) i wygenerować `docs/visuals/roadmap.svg` ponownie. Można też zostawić to `/10x-archive`.
- **Decision**: FIXED — S-54 `progress` w `render_roadmap_svg.py`, `roadmap.svg` wygenerowane ponownie

### F4 — Zmiana samej kolejności na chwilę wyłącza przełącznik zakresu

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/FeedView.vue:102
- **Detail**:
  - `scopeCounts` jest `null`, dopóki `!sameFilter(shown.filter, filter)`.
  - Po zmianie samej kolejności przełącznik traci więc liczby i jest wyłączony do odpowiedzi, choć liczby są takie same w obu kolejnościach.
  - Zachowanie jest spójne z każdą inną zmianą filtra (szkielet i świeże ładowanie), a lista jest poprawna.
- **Fix**: Zostawić. Ewentualnie porównywać tu filtry bez `order`.
- **Decision**: FIXED — `scopeCounts` porównuje filtry bez `order`; nowy test w `FeedView.test.ts`, czerwony bez poprawki
