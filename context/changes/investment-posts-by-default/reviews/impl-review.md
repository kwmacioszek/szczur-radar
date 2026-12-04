<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Domyślnie tylko posty inwestycyjne z przełącznikiem zakresu (S-52)

- **Plan**: context/changes/investment-posts-by-default/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-12-03
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 2 warnings, 4 observations

Uwagi do zakresu: wszystkie wiersze Automated faz 1–4 są `[x]`. Wiersze Manual 1.9, 4.5 i 4.6 czekają (`[ ]`); 4.5 i 4.6 to decyzje właściciela, a o 1.9 jest ustalenie F1. Dowody bramek: CI na HEAD `fc8c3b9` zielone (backend verify, mutation, Vitest, E2E z krokiem wizualnym, web i api container smoke, railway-config). Lokalnie przy przeglądzie: `npm test` (1418 testów) i `node tools/design-check/design-check.mjs app` zielone. PR env: `evidence/pr-env/README.md` (Inwestycyjne 187 / Wszystkie 232).

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | WARNING |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

## Findings

### F1 — Koszt: wiersz 1.9 nieodhaczony, a lista z filtrem jest niezmierzona względem starej ścieżki i poza runbookiem

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:125-138; context/deployment/deploy-plan.md (S-52, Runbook krok 3); plan.md Progress 1.9
- **Detail**:
  - **Wiersz 1.9.** Domyślne żądanie przy 20 tys. postów trwa 149,3 ms, czyli poniżej progu 300 ms. Plan mówi wtedy, że agent oznacza wiersz jako niewymagający decyzji, z liczbą z pomiaru. Wiersz 1.9 dalej stoi `[ ]`.
  - **Lista z filtrem.** `findAssessedPage` zawsze uruchamia `countFeed`. Dawne `findMatching(… Pageable)` szło przez Spring Data, który pomija zliczanie, gdy strona 0 ma mniej wierszy niż `size`. Rzadkie albo bezowocne `q` kosztowało więc kiedyś samą stronę.
  - **Liczby pomiaru.** Przy 20 tys. postów żądanie z filtrem trwa 467–524 ms (strona + zliczanie), przy 100 tys. do około 4 s (`q` bez trafień: 1550 + 2500 ms, jedno wykonanie zliczania 10,3 s). Dawna ścieżka z filtrem nie jest zmierzona, więc dowód nie pokazuje, ile kosztuje ta zmiana. Każda zmiana strony i zakresu liczy też całe zliczanie od nowa, choć liczby od nich nie zależą.
  - **Runbook.** Mierzy na produkcji tylko żądanie domyślne. Mierzy też literałami, czyli planem pierwszych wykonań, a pgjdbc po 5 wykonaniach może przejść na plan ogólny, w którym `CAST(:x AS text) IS NULL` się nie upraszcza.
- **Fix A ⭐ Recommended**: Odhacz 1.9 z adnotacją „nie dotyczy: 149,3 ms przy 20 tys.”. W `feed-scope-cost.md` dopisz, że dawna ścieżka z filtrem nie była mierzona i pomijała zliczanie przy krótkiej stronie 0. Krok 3 runbooka S-52 rozszerz o `EXPLAIN` jednego żądania z filtrem `q` oraz o sprawdzenie planu ogólnego (`SET plan_cache_mode = force_generic_plan` w tej samej transakcji tylko do odczytu).
  - Strength: decyzja o projekcji opiera się na produkcji, jak chciał właściciel; bez zmian kodu, a koszt filtra trafia do #184.
  - Tradeoff: regresja ścieżki z filtrem zostaje niezmierzona przed merge'em.
  - Confidence: HIGH — próg planu dotyczył tylko żądania domyślnego, a projekcja i tak jest osobną zmianą.
  - Blind spot: wolumen produkcji jest nieznany; przy kilkudziesięciu tysiącach postów filtr może już przekraczać sekundę.
- **Fix B**: Zrób Fix A i dodatkowo dodaj do `FeedScopeCostProbe` dawną ścieżkę z filtrem (strona i warunkowe zliczanie), uruchom pomiar ponownie i dopisz wynik do dowodu.
  - Strength: przed merge'em widać, o ile S-52 spowalnia wyszukiwanie.
  - Tradeoff: kilka minut pomiaru z Dockerem i kolejna zmiana w klasie pomiarowej; wniosek (projekcja jako osobna zmiana) prawdopodobnie się nie zmieni.
  - Confidence: MED — wynik zależy od danych syntetycznych.
  - Blind spot: rozrzut pomiarów przy 100 tys. jest duży (`shared_buffers` 128 MB, `read=21777`).
- **Decision**: FIXED (Fix A) — 1.9 odhaczony (149,3 ms); notatka o luce na końcu `feed-scope-cost.md`; runbook S-52 krok 3a (plan ogólny, `PREPARE`/`EXECUTE` bez filtra i z `q`; SQL sprawdzony na Postgres 18) i krok 4 z czterema czasami

### F2 — Niezacommitowana zmiana roadmapy bez skryptu SVG

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: context/foundation/roadmap.md (working tree); tools/render_roadmap_svg.py:241
- **Detail**: W drzewie roboczym `roadmap.md` zmienia status S-52 z `proposed` na `in-progress` (i `updated`), ale ta zmiana nie jest w commicie. `tools/render_roadmap_svg.py:241` dalej mówi `"proposed"`, a `docs/visuals/roadmap.svg` nie jest wygenerowany na nowo. To łamie regułę z REPOSITORY_GUIDELINES: każda zmiana `roadmap.md` aktualizuje skrypt i SVG.
- **Fix**: Ustaw w `render_roadmap_svg.py` status S-52 taki jak w `roadmap.md`, uruchom `python3 tools/render_roadmap_svg.py` i zacommituj oba pliki razem z `roadmap.md`. Inna droga: zostaw to `/10x-archive`, który ustawi `done`, ale wtedy też ze skryptem i SVG.
- **Decision**: FIXED — `render_roadmap_svg.py` S-52 na `"progress"` (klucz skryptu dla „W toku”; `in-progress` w roadmap.md), SVG wygenerowany; oba pliki z `roadmap.md` czekają na commit poprawek przeglądu

### F3 — Fokus ginie, gdy wczytanie po „Pokaż wszystkie” albo „Wyczyść filtry” się nie uda

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/FeedView.vue:184-192 (`catch` w `load`), :287 (`showAll`)
- **Detail**: „Pokaż wszystkie” wczytuje listę z `after = 'heading'`. Gałąź `catch` obsługuje tylko `'top'` i `'retry'`. Przycisk zastąpił już szkielet, a potem błąd, więc przy błędzie fokus spada na `<body>`. Tę samą lukę ma od przed tej gałęzi „Wyczyść filtry”.
- **Fix**: W `catch` traktuj `'heading'` jak `'top'`, tylko bez przewijania (`header.value?.focus()`), i dodaj test jednostkowy na błąd po „Pokaż wszystkie”.
- **Decision**: FIXED — `catch` w `load` obsługuje `'heading'` (fokus na nagłówek, bez przewijania), co naprawia też „Wyczyść filtry”; nowy test w `FeedView.test.ts`, czerwony bez poprawki; `npm test` (1419) i `npm run build` zielone

### F4 — Post `assessed` bez oceny `ok` znika teraz z listy bez filtra

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:144-152 (`FEED`)
- **Detail**: Dawna ścieżka bez filtra (`findByStageIn(ASSESSED)`) pokazywała każdy post `assessed`, także bez oceny `ok` (z `assessment = null`). Teraz `CROSS JOIN LATERAL` usuwa taki post z obu zakresów. Javadoc to mówi i `PostRepositoryIT` to pokazuje, ale nic nie przypina niezmiennika „`assessed` ma ocenę `ok`”: brak ograniczenia w bazie i brak testu przejścia stanu.
- **Fix**: Zaakceptuj, po potwierdzeniu w `pipeline/state/PostTransitions`, że post przechodzi do `assessed` tylko razem z zapisem oceny `ok`. Bez zmian kodu.
- **Decision**: ACCEPTED — `PostTransitions.Outcome.after` daje `assessed` tylko dla wyniku `ok`; Javadoc `findAssessedPage` opisuje regułę

### F5 — Reguła `INVESTMENT` zależy od aliasu `latest`, a będą jej używać S-57–S-59

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architecture
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java (`INVESTMENT`)
- **Detail**: `PostScope` i `ScopeCounts` nadają się do ponownego użycia. Fragment SQL `INVESTMENT` zakłada jednak alias `latest` z kolumnami `result_source` i `output` oraz parametry `:prefilter` i `:irrelevant`. Katalog celów, karta celu i przegląd dnia użyją tej reguły tylko wtedy, gdy powtórzą ten sam LATERAL. Bez tego powstanie druga kopia reguły.
- **Fix**: Dopisz w Javadoc `INVESTMENT` jedno zdanie o tym, czego fragment wymaga: alias `latest` z LATERAL najnowszej oceny `ok` i dwa parametry. Wspólny fragment `LATEST_OK` wydziel dopiero w S-57, gdy będzie drugi użytkownik.
- **Decision**: FIXED — Javadoc `INVESTMENT` mówi, czego potrzebuje inne zapytanie (alias `latest` z `FEED`, parametry `:prefilter` i `:irrelevant`); wspólny fragment dopiero w S-57

### F6 — Opis `posts` w REPOSITORY_GUIDELINES wkłada `total` do `ScopeCounts`

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: REPOSITORY_GUIDELINES.md (opis pakietu `posts`, „the feed's scope (S-52, FR-007)”)
- **Detail**: Tekst „(`ScopeCounts`: `investment`, `all` after the same filter, `total` the applied scope's)” sugeruje, że `total` jest polem `ScopeCounts`. Jest polem `PostPage`, a następny agent (S-57–S-59) czyta właśnie ten opis.
- **Fix**: Napisz „(`ScopeCounts`: `investment`, `all`, both after the same filter; the page's `total` is the applied scope's)”.
- **Decision**: FIXED — zdanie poprawione: `total` należy do strony, nie do `ScopeCounts`
