# S-56: wyszukiwanie postów po słowach w tytule i treści — Plan Brief

> Full plan: `context/changes/post-content-search/plan.md`
> Research: `context/changes/post-content-search/research.md`

## What & Why

Użytkownik szuka postów po słowach w tytule i treści w dużym polu „Szukaj w postach” nad listą (FR-036, issue #188). Filtr po celu „Spółka lub temat” znajduje tylko fragment, którym post wskazuje cel, więc „Orlen” wspomniany w treści, ale niebędący celem, dziś jest nie do znalezienia. Wyszukiwanie ma się zmieścić w mierze ok. 1 s czasu serwera na trasę przy ok. 200 tys. postów.

## Starting Point

- Lista ma dziś filtr celu `q` (na `post_targets`), rodzaj, kierunek i daty. Każdy z nich ma znacznik, a wszystkie razem liczą się w „Filtry: N”.
- Tytuł i treść postów nie mają indeksu. Zwykły `ILIKE` po 25 tys. postów trwa na produkcji 117 ms na jedno przejście.
- Pomiar z researchu pokazał, że bez indeksu miara pękłaby w okolicy 100 tys. postów.

## Desired End State

- Wpisane słowa i Enter albo przycisk „Szukaj” zawężają listę do postów zawierających każde słowo, bez względu na wielkość liter i polskie znaki („zabka” znajduje „ŻABKA”).
- Wyszukiwanie łączy się z filtrem celu, stanowiskiem i datami. W adresie jest `search=…`, a nad listą znacznik „Szukaj: …”.
- „Wyczyść filtry” je zdejmuje. Ponad 10 słów to błąd pod polem.
- Sonda kosztu mierzy wyszukiwanie na realistycznych tekstach i pilnuje progu.

## Key Decisions Made

| Decyzja | Wybór | Dlaczego | Źródło |
| --- | --- | --- | --- |
| Polskie znaki | Pomijane, razem z wielkością liter | Posty i zapytania często są pisane bez ogonków | Plan |
| Kilka słów | Wszystkie, każde jako fragment wyrazu, najwyżej 10 | Zawęża jak zwykła wyszukiwarka, odporne na nowe linie; limit trzyma koszt | Plan |
| Zatwierdzanie | Enter i przycisk „Szukaj” | Wyraźny przycisk; odstępstwo od prototypu do akceptacji | Plan |
| Miejsce w filtrach | Znacznik „Szukaj: …”, bez liczenia w „Filtry: N”, czyszczone przez „Wyczyść filtry” | Przycisk liczy tylko to, co ukryte pod nim | Plan |
| Mechanizm | Kolumna `search_text` (bez wielkości liter i polskich znaków) + GIN `pg_trgm` | Typowe wyszukiwania 3–230 ms w sondzie przy 204 tys., zapas na wzrost | Research + Plan |
| Kształt zapytania | Liczby i strona z jednego przejścia | Dwa przejścia kosztowały do 715 ms | Research |
| Słowa bez ciągu 3 liter lub cyfr („AI”, „s&p”) | Dozwolone, skanem bez indeksu, poza bramką sondy | Indeks trygramowy ich nie zawęża; ok. 0,6–1,0 s na produkcji za rok | Plan |
| Filtr celu `q` | Bez zmian, osobne pole | Katalog celów linkuje do `/posts?q=` | Research |
| Nazwa parametru | `search` (adres i API) | Odróżnia się od `q` | Plan |

## Scope

**In scope:**
- Migracja V18 (`pg_trgm`, `search_fold`, `search_text`, indeks GIN).
- Parametr `search` z regułami 400 i trzy nowe teksty SQL.
- Testy i scenariusz PR env.
- Rozszerzona `ReadCostProbe`.
- W SPA: model filtra, atrapa, komponent `SearchField`, przycisk „Szukaj”, znacznik.
- `ui-design.md` i prototypy, E2E, wzorce F-06, dokumentacja, kontrola w PR env.

**Out of scope:**
- Zmiana filtra celu i odmiana wyrazów (stemming).
- Frazy, OR i NOT.
- Szukanie na żywo, podświetlanie trafień, kolejność według trafności.
- Wyszukiwanie w katalogu celów.

## Architecture / Approach

Funkcja SQL `search_fold` (`lower` i mapa polskich liter) liczy kolumnę wyliczaną `posts.search_text` i składa wpisane słowa. To jedno miejsce tej reguły; atrapa ma kopię w `rules.json`. `findAssessedPage` wybiera w Javie jeden z trzech tekstów SQL:
- z indeksem, gdy jedno ze słów ma ciąg co najmniej 3 liter lub cyfr: `LIKE` na tym słowie i `strpos` na pozostałych;
- bez indeksu: same `strpos`;
- z warunkiem celu: przez `post_targets`.

Każdy tekst zwraca obie liczby i id strony w jednym przejściu, a posty strony są czytane po kluczu. SPA trzyma `search` w adresie jak inne klucze filtra.

## Phases at a Glance

| Faza | Co daje | Główne ryzyko |
| --- | --- | --- |
| 1. Schemat i API | V18, parametr `search`, trzy zapytania, testy, scenariusz | Wybór tekstu SQL i escapowanie; blokada przy migracji |
| 2. Sonda kosztu | Realistyczne teksty i trasy wyszukiwania z bramką 450 ms | Trasa ze słowem od 3 znaków ponad progiem (powrót do fazy 1) |
| 3. Model filtra w SPA i atrapa | `search` w typie, adresie i atrapie | Znacznik bez licznika przy wspólnych `FILTER_KEYS` |
| 4. Pole, znacznik i ekran | Projekt z „Szukaj”, `SearchField`, E2E, F-06 | Fokus i szkic panelu przy wysłaniu z zamkniętym panelem |
| 5. Domknięcie | Dokumentacja, deploy-plan, PR env, galeria | Akceptacja odstępstwa od prototypu |

**Prerequisites:** S-51 (lista i filtr) zrobione; `pg_trgm` dostępne na produkcji (sprawdzone 2026-12-10); Docker dla IT i sondy.
**Estimated effort:** ok. 4–6 sesji w 5 fazach.

## Open Risks & Assumptions

- Teksty w NFD (litera rozłożona na znak i akcent) nie zostaną złożone. Ich występowania na produkcji nie sprawdzano.
- Przelicznik sondy 2,21 zmierzono na zapytaniach katalogu. Dla skanu tekstu jeden punkt sugeruje ok. 1,4, więc próg może być ostrzejszy niż trzeba.
- Stara instancja w oknie deployu może dać jeden błąd listy (zmiana typu wyniku `SELECT p.*`).

## Success Criteria (Summary)

- „zabka” znajduje post z „ŻABKA”, a dwa słowa zawężają listę razem z filtrem celu i datami, na prawdziwym API w PR env.
- Sonda przy 204 tys. postów: każda trasa ze słowem od 3 liter lub cyfr poniżej 450 ms.
- Właściciel akceptuje pole, przycisk „Szukaj”, znacznik i zmianę projektu na zrzutach.
