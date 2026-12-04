# Domyślnie tylko posty inwestycyjne (S-52) — Plan Brief

> Full plan: `context/changes/investment-posts-by-default/plan.md`

## What & Why

Lista postów domyślnie pomija posty `not_investment_related` i posty odsiane przed modelem (bez treści, `result_source = prefilter`). Przełącznik „Inwestycyjne N | Wszystkie M” w nagłówku `/posts` pokazuje resztę i przełącza cały widok (FR-007 z doprecyzowaniem v4, decyzja właściciela Q-15). Przełącznik powstaje jako wspólny komponent, bo S-57, S-58 i S-59 postawią go na katalogu celów, karcie celu i przeglądzie dnia, a ich liczby od początku liczą się po tej regule.

## Starting Point

- `GET /api/posts` bez filtra zwraca dziś każdy post `assessed` tanią ścieżką JPA, bez ocen. Z filtrem idzie natywnym zapytaniem z LATERAL po najnowszej ocenie `ok`. Odpowiedź ma jedno `total`.
- Trafność jest tylko w JSONB oceny, a odsiew w kolumnie `result_source`.
- Ekran `/posts` (S-51) pokazuje linię „Ocenione posty: N”.
- Atrapa ma 120 postów bez postów nieinwestycyjnych.

## Desired End State

- **API.** `GET /api/posts?scope=investment|all` zwraca listę zakresu (domyślnie `investment`), `scope` i `scopeCounts {investment, all}` dla bieżących filtrów. Obie liczby liczy jedno zapytanie.
- **Ekran.** `/posts` ma w nagłówku grupę „Zakres postów”. „Wszystkie” daje `?scope=all`, pokazuje wiersze „nie inwestycyjny” i „za mało treści”, a liczby zostają.
- **Zachowanie zakresu.** Zakres przetrwa przeładowanie, panel posta, filtry i stronicowanie.
- **Koszt.** Jest zmierzony przed merge'em, a właściciel ma runbook pomiaru na produkcji.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Wydajność | Bez migracji i projekcji; jedno zliczanie z `count(*) FILTER` | Dwie liczby kosztują tyle co jedno dzisiejsze zliczanie z filtrem; projekcja zostaje odłożoną pozycją roadmapy. | Plan (właściciel) |
| Pomiar | `EXPLAIN ANALYZE` na Testcontainers (20 tys. i 100 tys. postów) plus `EXPLAIN` właściciela na produkcji z runbooka | Agent nie ma odczytu produkcji; liczby przed merge'em, potwierdzenie po nim. | Plan (właściciel) |
| Próg decyzji | Domyślne żądanie ponad 300 ms przy 20 tys. postów → właściciel decyduje przed fazą 2 | Zły kształt zapytania wychodzi przed budową UI. | Plan |
| Pusty zakres | „Brak postów inwestycyjnych” + „Pokaż wszystkie”, gdy brak filtra, 0 inwestycyjnych i są inne | Dzisiejszy tekst „Brak ocenionych postów” byłby nieprawdą. | Plan (właściciel) |
| Zakres a filtry | Tryb widoku, nie filtr: bez znacznika, poza „Filtry: N”, „Wyczyść filtry” go nie rusza; zmiana zakresu → strona 1, filtry zostają | Zgodne z projektem (przełącznik w nagłówku zmienia cały widok) i z S-57–S-59. | Plan (właściciel) |
| Co jest inwestycyjne | Najnowsza ocena `ok` nie z odsiewu i bez `not_investment_related`; `unclear` z modelu zostaje | FR-007 ukrywa tylko te dwa rodzaje. | PRD |
| Kształt API | `scope` w żądaniu i odpowiedzi, `ScopeCounts(investment, all)` do ponownego użycia, `total` = liczba zastosowanego zakresu | `SpaRulesTest` wymaga enuma osiągalnego z odpowiedzi; odpowiedź mówi, czego dotyczy `total`. | Plan |
| Adres | `?scope=all`; brak klucza = „Inwestycyjne” | Jak filtr: tylko klucze z wartością. | Plan |
| Linia statusu | Zostaje tylko dla czytnika, wizualnie ukryta | Prototyp jej nie ma, a zmiana liczby musi być ogłoszona (WCAG 4.1.3). | Plan |
| Dane atrapy | 165 postów, 128 inwestycyjnych (27 odsianych, 10 nieinwestycyjnych) | Liczby i strony jak w prototypach `posts` i `posts-all`. | Plan |

## Scope

**In scope:**
- **API:** `PostScope`, `ScopeCounts`, nowe zapytania natywne, IT i scenariusz PR env.
- **Kontrakt:** plik kontraktu, `samples.ts`, typy TS, `rules.json` z etykietami, atrapa z `mockApi.test.ts`.
- **Pomiar:** `FeedScopeCostProbe` w `measurement/`.
- **SPA:** komponent `ScopeSwitch` z sekcją katalogu i stanami F-06; zakres na `/posts`, pusty stan; E2E i wzorce F-06.
- **Domknięcie:** dokumentacja, runbook S-52 w `deploy-plan.md`, kontrola PR env, galeria.

**Out of scope:**
- Migracja, projekcja oceny i indeksy.
- Przełącznik na katalogu, karcie celu i przeglądzie (S-57–S-59).
- Zapamiętanie zakresu poza adresem.
- Szukanie w treści, daty i sortowanie (S-54–S-56).
- „Pokaż wszystkie” w pustym stanie filtra.

## Architecture / Approach

Jedna ścieżka natywna zastępuje dwie:
1. **Wspólny fragment.** LATERAL wybiera `output` i `result_source` najnowszej oceny `ok`. Warunek celu `EXISTS` obowiązuje tylko przy niepustym filtrze.
2. **Strona.** Dodaje warunek inwestycyjny przy `scope = investment` i `LIMIT`/`OFFSET`.
3. **Zliczanie.** `count(*)` dla „Wszystkie” i `count(*) FILTER (WHERE <warunek inwestycyjny>)` dla „Inwestycyjne”, z jedną stałą warunku dla strony i zliczania.

W SPA `ScopeSwitch` dostaje zakres i liczby z propsów. `FeedView` trzyma zakres w adresie obok filtra i pokazuje liczby ostatniego wyniku dla tego samego filtra, więc przy zmianie zakresu liczby zostają.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. API, kontrakt i koszt zapytania | `scope` + `scopeCounts`, kontrakt i atrapa 165/128, nowe liczby w testach SPA, pomiar kosztu | Domyślne żądanie wolniejsze niż dziś; próg 300 ms przy 20 tys. |
| 2. Komponent przełącznika | `ScopeSwitch` w katalogu ze stanami i zrzutami | Przesunięte wzorce sekcji katalogu |
| 3. Zakres na ekranie postów | Przełącznik w nagłówku, zakres w adresie, pusty stan, E2E i `view-posts-all` | Zgubienie `scope` w którymś z adresów listy |
| 4. Domknięcie i weryfikacja | Dokumentacja, runbook pomiaru na produkcji, kontrola PR env, galeria | Brak postów ukrytych w PR env do pokazania |

**Prerequisites:** S-51 zmergowane (jest na `main`), Docker lokalnie (IT, pomiar, `visual:docker`), issue #184.
**Estimated effort:** ~3–4 sesje w 4 fazach; faza 1 największa.

## Open Risks & Assumptions

- Wolumen produkcji jest nieznany: odczyt statystyk bazy został odmówiony w tej sesji. Szacunek 100–400 ms za domyślne żądanie opiera się na pomiarze S-04 i rośnie z bazą.
- Przy dzisiejszych filtrach (zawsze po celu) obie liczby są równe, bo posty ukryte nie mają celów. Różnica pojawi się dopiero przy szukaniu w treści (S-56); test to przypina.
- Nagrania scenariusza PR env mają 7 postów `not_investment_related` (2 z Wykopu, 5 z Reddita; przegląd planu, F3). Implementujący potwierdza tę liczbę.
- Próg 300 ms to decyzja tego planu, nie wymaganie PRD.

## Success Criteria (Summary)

- Domyślnie lista nie pokazuje postów „nie inwestycyjny” ani „za mało treści”, a „Wszystkie” je pokazuje z tymi samymi liczbami w przełączniku.
- Zakres jest w adresie i przetrwa przeładowanie, panel posta, filtry i stronicowanie.
- CI jest zielone (backend, mutacje, E2E, F-06), koszt jest zmierzony, a właściciel zaakceptował wygląd obok prototypów.
