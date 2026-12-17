# Wyszukiwanie z warunkiem celu w progu sondy kosztu — skrót planu

> Pełny plan: `context/changes/search-target-feed-cost/plan.md`
> Research: `context/changes/search-target-feed-cost/research.md`

## What & Why

Wyszukiwanie po słowach razem z filtrem celu bywa wolniejsze niż przyjęta miara: do ok. 600 ms w sondzie przy progu 450 ms (#217, FR-036 must-have). Postgres zgaduje, ile postów ma dane słowo, i wybiera zły sposób czytania. Dajemy mu dwa zapytania, z których każde ma jedną rozsądną drogę.

## Starting Point

`findSearchedPage` używa jednego zapytania dla każdego wyszukiwania z warunkiem celu. Sonda mierzy trzy takie trasy i nie widzi dwóch najwolniejszych.

## Desired End State

Użytkownik widzi te same posty, kolejność i liczniki, tylko szybciej. Cała sonda jest zielona przy 450 ms, z ośmioma nowymi trasami w bramce. Długie wyszukiwania z wielu częstych słów zostają ponad progiem i dostają osobne issue.

## Key Decisions Made

| Decyzja | Wybór | Dlaczego | Źródło |
| --- | --- | --- | --- |
| Czy naprawiać | Tak | Dwie trasy są dziś ponad progiem | Plan |
| Kształt zapytania | Dwa teksty: G od słowa, E od celów | Jedyny zmierzony zestaw bez pogorszenia wąskich warunków celu | Plan |
| Kiedy G | Dokładnie jeden warunek: rodzaj albo kierunek, bez `q`, `target` i dat, gdy słowo ma indeks | Dwa warunki lub daty zawężają cele i E jest tańsze, zwłaszcza dla częstych słów jak `nie` | Przegląd planu (F1) |
| JIT | Wyłączony na połączeniach API i w sondzie | `na` z samym rodzajem: ok. 350 zamiast 499 ms, bez zwalniania trasy z progu | Plan |
| Fix A z S-56 | Nadal odrzucony | Niestabilny plan: 112 ms na dwóch bazach, 416 ms na trzeciej | Research |
| Indeks na `post_targets` | Nie | Przegląd tej tabeli to kilkanaście ms | Research |

## Scope

**In scope:**
- dwa teksty SQL z wersjami od najstarszych i reguła wyboru w `PostFilter`;
- `jit=off` na połączeniach API;
- osiem tras sondy, raporty „przed” i „po”;
- testy i dokumentacja.

**Out of scope:**
- API, SPA, migracje i indeksy;
- pozostałe zapytania listy;
- zmiana progu 450 ms;
- przyspieszanie wyszukiwań z wielu słów: dziesięć częstych polskich słów z `company` zostaje przy ok. 819 ms (osobne issue).

## Architecture / Approach

Wybór zostaje w Javie, jak przy innych tekstach listy. G najpierw bierze posty ze słowem z indeksu trygramów (istniejący `SEARCH_INDEXED_ROWS`), potem zostawia te, które mają cel o danym rodzaju i kierunku. E najpierw bierze posty pasujących celów, potem sprawdza ich teksty po kluczu.

## Phases at a Glance

| Faza | Co daje | Główne ryzyko |
| --- | --- | --- |
| 1. Sonda | Osiem tras i raport „przed” | Zakłócony pomiar na zajętej maszynie |
| 2. Zapytania i JIT | Trasy w progu, te same wyniki | Sonda przez JDBC pokaże inne liczby niż psql |
| 3. Dokumentacja i PR | PR gotowy do merge'u | Nieaktualny opis w jednym z trzech dokumentów |

**Prerequisites:** Docker lokalnie (OrbStack: `DOCKER_HOST`), gałąź `feature/search-target-feed-cost`, issue #217.
**Estimated effort:** mała zmiana, 1–2 sesje na 3 fazy.

## Open Risks & Assumptions

- Liczby w planie są z psql. Rozstrzyga sonda; gdy trasa przekroczy próg w dwóch biegach, praca staje i decyduje właściciel.
- Dziesięć słów i `nie`, oba z samym rodzajem, zostają przy ok. 400 ms, czyli z ok. 11–12 % zapasu.
- `nie` z pojedynczym wąskim rodzajem (`unknown`) rośnie z ok. 50 do 399 ms.
- `jit=off` dotyczy wszystkich zapytań API, więc sonda sprawdza też pozostałe trasy.
- Dwa zapytania w planowaniu zawisły na odczycie dysku w kontenerze; przyczyna nieustalona.

## Success Criteria (Summary)

- Wyszukiwanie z warunkiem celu zwraca to samo co dziś.
- Sonda z progiem 450 ms jest zielona, razem z ośmioma nowymi trasami.
- Żadna inna trasa listy, katalogu ani przeglądu dnia nie zwolniła zauważalnie.
