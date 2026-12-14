# S-54: sortowanie listy postów — Plan Brief

> Full plan: `context/changes/post-list-sorting/plan.md`
> Research: `context/changes/post-list-sorting/research.md`

## What & Why

Użytkownik ustawia porządek listy `/posts` polem „Kolejność” w panelu „Filtry”: „od najnowszych” (domyślny) albo „od najstarszych” (FR-008, nice-to-have, wybrany do M-5 przez właściciela). Inne porządki (po źródle, po polach oceny z FR-011b) kosztują nowy indeks albo nowy fakt przy poście i psują nagłówki dni, a nie mają miary „ważności”. Dlatego właściciel je odłożył (2026-12-12), z zapisem w PRD i roadmapie.

## Starting Point

Każda droga `GET /api/posts` sortuje `published_at DESC, id DESC`: bez warunku, z warunkiem na cel i w trzech wyszukiwaniach (5 tekstów SQL, wybieranych w Javie). Lista bez warunku czyta indeks `ix_posts_stage_published` bez sortowania. SPA nie ma parametru porządku. Prototyp `posts-filters` pokazuje pole „Kolejność” z dwiema opcjami daty.

## Desired End State

- **API:** `GET /api/posts?order=oldest` daje listę od najstarszego na każdej drodze, z tymi samymi liczbami. Odpowiedź odsyła `order`, a zła wartość daje 400.
- **SPA:** panel ma ostatnie pole „Kolejność”; „Filtruj” pisze `?order=oldest` do adresu.
- **Znacznik:** nad listą stoi „Kolejność: od najstarszych” i przywraca porządek domyślny. Porządek nie liczy się w „Filtry: N”.
- **Zachowanie listy:** porządek zostaje przy stronach, zakresie i panelu posta. „Następny post” przez brzeg strony idzie w wybranym porządku.
- **Dokumenty:** PRD i roadmapa mówią, co zrobiono, a co odłożono.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Porządki w S-54 | Tylko „od najnowszych” i „od najstarszych” | Bez migracji: ten sam indeks czytany wstecz, a dni i kroki panelu działają bez zmian. | Research + właściciel (Plan) |
| Porządki odłożone | Doprecyzowanie w PRD (FR-008, FR-011b) + wpis w roadmapie `## Parked` z kosztem | PRD i roadmapa nie mogą zaprzeczać kodowi, a koszt z badania ma przetrwać. | Właściciel (Plan) |
| Teksty SQL | Drugi tekst każdej drogi, wybór w Javie; teksty „od najnowszych” bajt w bajt | Repo zakazuje jednego tekstu z przełącznikiem; `PostRepositoryQueriesTest` i sonda przypinają obecne teksty. | Research |
| Kontrakt | `PostOrder` (`newest`/`oldest`), parametr `order`, echo w `PostPage`, `values.postOrder` | `SpaRulesTest` wymaga, żeby każda lista `values` była w odpowiedzi; wzorzec `TargetOrder` katalogu. | Research |
| Porządek w SPA | Klucz filtra `'order'` (tylko `oldest` w adresie), ze znacznikiem, bez liczenia w „Filtry: N” | Wzorzec `search` z S-56; `sameFilter` od razu obejmuje przeładowanie i kroki panelu. | Plan (UI do oceny na zrzutach) |
| „Wyczyść filtry” | Przywraca porządek domyślny, zakres zostaje | Porządek jest polem panelu, a zakres nie. | Plan |
| Weryfikacja kosztu | Trasy „od najstarszych” w `ReadCostProbe`, jeden pomiar z bramką 450 ms | Miara PRD: ok. 1 s na trasę przy ok. 200 tys. postów. | Research |
| PR env | Porządek API jako scenariusz `PrEnvScenariosIT`; w PR env tylko SPA na prawdziwym API | Kroki, które fałszywki odtworzą, idą do CI (S-31). | Plan |

## Scope

**In scope:**
- Parametr i echo `order` w API, teksty „od najstarszych”, testy IT, scenariusz i sonda kosztu
- Kontrakt po obu stronach: `rules.json`, `posts-page.json`, próbka, typy, etykiety
- Klucz `order` w `feedFilter.ts`, `fetchPosts`, kroki panelu i atrapa
- Pole „Kolejność”, znacznik, katalog komponentów, E2E i wzorce F-06
- PRD, roadmapa z SVG, `ui-design.md`, `REPOSITORY_GUIDELINES.md` i sekcja S-54 w `deploy-plan.md`

**Out of scope:**
- Sortowanie po źródle i po polach oceny (Parked), filtr po źródle
- Migracje, indeksy, nowe fakty, kursor zamiast OFFSET
- Porządek w katalogu celów, na karcie celu i w przeglądzie dnia

## Architecture / Approach

API: enum `PostOrder` wiązany przez `ContractValueBinding`. `findAssessedPage` i `findSearchedPage` dostają porządek i wybierają jedną z dwóch metod `@Query` dla każdej z 5 dróg. Pary tekstów powstają z konkatenacji stałych, a liczniki się nie zmieniają. SPA: `PostFilter.order` przechodzi przez adres (`filterFromQuery`/`filterToQuery`), żądanie (`fetchPosts`), `sameFilter` (przeładowanie i kroki panelu), znacznik (`FilterChips`) i szkic panelu (`FeedFilter`). Porządek na ekranie pochodzi z adresu, a nie z echa, co zabezpiecza okno wdrożenia.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. API, kontrakt i koszt | `order` w API z echem, 5 tekstów „od najstarszych”, kontrakt, IT, scenariusz, sonda | Rozjechany kierunek jednego z dwóch `ORDER BY` psuje porządek po cichu (testy złamań) |
| 2. Model SPA i atrapa | Klucz `order` w adresie i żądaniu, kroki panelu, atrapa sortuje i odrzuca złą wartość | Krok przez brzeg strony w innym porządku, jeśli `order` nie wejdzie do `sameFilter` |
| 3. Panel, znacznik i ekran | Pole „Kolejność”, znacznik, słowa stronicowania („Starsze” wstecz, „Nowsze” dalej przy „od najstarszych”), katalog, E2E, wzorce F-06 | Wzorce wizualne pod emulacją (2–5 min); jednorazowo czerwony strażnik wzorców przy nowym pliku |
| 4. Domknięcie i weryfikacja | PRD, roadmapa + SVG, projekt, zasady, runbook, PR env, galeria | Czy właściciel zaakceptuje wygląd pola i znacznika |

**Prerequisites:** S-51 (lista z panelem) i S-56 (wyszukiwanie) na `main` — są (`be9ac5ec`). Docker do IT, wzorców wizualnych i sondy.
**Estimated effort:** ok. 2–3 sesje w 4 fazach; faza 1 największa (5 par tekstów, kontrakt, pomiar).

## Open Risks & Assumptions

- Koszt „od najstarszych” na dalekiej stronie nie był mierzony. Zakładamy wynik zbliżony do dzisiejszej dalekiej strony (282,7 ms przy bramce 450 ms), a sonda w fazie 1 to rozstrzyga.
- Zakładamy, że Spring na starym API pomija nieznany parametr `order` (okno wdrożenia). SPA nie zależy od echa.
- Wygląd pola i znacznika to decyzja agenta. Właściciel ocenia go na zrzutach i może go zmienić przed merge'em.

## Success Criteria (Summary)

- Użytkownik przełącza listę na „od najstarszych” i z powrotem. Porządek zostaje w adresie, przy stronach, zakresie i krokach panelu posta, a liczby się nie zmieniają.
- Każda trasa „od najstarszych” mieści się w bramce kosztu, a CI i kontrola w PR env są zielone.
- PRD i roadmapa uczciwie mówią, że sortowanie po źródle i po polach oceny jest odłożone, i ile kosztuje.
