# Fakty z oceny dla listy postów i katalogu celów (target-projection) — Plan Brief

> Full plan: `context/changes/target-projection/plan.md`
> Frame brief: `context/changes/target-projection/frame.md`

## What & Why

Lista postów i katalog celów liczą przy każdym żądaniu „najnowszą ocenę `ok`” każdego posta i rozpakowują jej JSON. Na produkcji przy 24 tys. postów katalog 30 dni trwa już 0,66–0,85 s, a przy ok. 200 tys. postów liczniki listy trwałyby ok. 2–3 s. Miara ustalona we frame to ok. 1 s czasu serwera na trasę ekranu, na rozgrzanym API, także przy ok. 200 tys. postów. Zmiana wchodzi przed S-58, żeby karta celu i przegląd dnia czytały już zapisane fakty.

## Starting Point

Ocenę zapisuje jedno miejsce (`PostTransitions.record`), a post oceniony nie wraca do oceny. Odczyt (`PostRepository`) dołącza najnowszą ocenę przez `LATERAL` i filtruje cele w JSON przez `ILIKE`; klucz celu liczy Java (`TargetTally`, `AnchorText`). Druga kopia reguły „najnowsza ocena `ok`” jest w `AssessmentRepository.findLatestOk`.

## Desired End State

Ocena `ok` zapisuje raz, w swojej transakcji, znacznik „post inwestycyjny” na poście i wiersze celów posta. Lista i katalog czytają te fakty, a użytkownik dostaje te same odpowiedzi co dziś, tylko w czasie mieszczącym się w mierze także przy dziesięć razy większej bazie. Ekran, API i mock się nie zmieniają.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Miara | ok. 1 s czasu serwera na trasę, rozgrzane API, także przy ok. 200 tys. postów | Budzenie API to osobny problem, a 1 s wyznacza, czy potrzebne są agregaty. | Frame |
| Zakres | Jedna zmiana przed S-58: liczniki całego zbioru i odczyty po celu | S-58 i S-59 mają powstać już na faktach. | Frame |
| Co zapisać | Same fakty: `posts.investment` i tabela `post_targets` | Pomiar daje katalogowi 30 dni ok. 0,3 s na produkcji, czyli ponad trzykrotny zapas. | Plan |
| Klucz celu | Nie zapisujemy; liczy go Java przy żądaniu | To 5 ms z ok. 60 ms żądania, a reguła zostaje w jednym miejscu. | Plan |
| Gotowe agregaty | Nie teraz | Miara jest spełniona bez nich, a ich utrzymanie przy czterech wątkach oceny to najwięcej mechaniki. | Plan |
| `pg_trgm` | Nie | Kopia cytatu małymi literami skanuje 300 tys. celów w ok. 14 ms, z wynikiem identycznym z `ILIKE`. | Plan |
| Błąd zapisu faktów | Jedna transakcja z oceną | Oceniony post zawsze ma fakty; błąd jest głośny jak każdy błąd zapisu. | Plan |
| Cele tylko postów inwestycyjnych | Reguła D15 kontraktu przeniesiona na fakty | Odczyt z filtrem czyta jedną tabelę i jest przewidywalny w planie ogólnym bazy. | Plan |
| Backfill | Zwykła migracja SQL (V17) | Fakty wynikają wprost z zapisanego JSON, bez przeliczania w Javie. | Plan |
| Okno deployu | Uzupełnianie braków przy starcie serwera | Stary egzemplarz może zapisać ocenę bez faktów. | Plan |
| Dowód miary | Sonda w repozytorium z progiem 250 ms lokalnie i runbook na produkcji | Powtarzalna bramka przed merge'em bez danych syntetycznych poza maszyną dewelopera. | Plan |
| Miejsce miary | Datowane doprecyzowanie w PRD | Plany S-58 i S-59 czytają PRD. | Plan |

## Scope

**In scope:**
- Migracja V17 z backfillem, `PostFacts`, zapis w `record`, uzupełnianie przy starcie.
- Nowe zapytania listy i katalogu, usunięcie `LATEST_OK`.
- Sonda `ReadCostProbe` (zastępuje `FeedScopeCostProbe`) i dowody przed zmianą i po niej.
- PRD, wytyczne repozytorium, runbook, roadmapa.

**Out of scope:**
- Zapisany klucz celu, agregaty, `pg_trgm`, pamięć podręczna.
- Zmiany API, kontraktu, mocka i SPA.
- Karta celu (S-58), przegląd dnia (S-59), budzenie API.

## Architecture / Approach

`PostTransitions.record` zapisuje ocenę `ok`, a potem w tej samej transakcji woła `PostFacts.project`, które jednym poleceniem SQL wyprowadza fakty z wiersza oceny. Lista bez filtra czyta indeks `posts` z dołączonym znacznikiem. Lista z filtrem celu i katalog czytają samą tabelę `post_targets`, która niesie kopię dnia publikacji i cytatu małymi literami. `TargetTally` grupuje w Javie jak dziś. Start serwera uzupełnia fakty postom ocenionym bez nich.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Sonda i punkt odniesienia | Pomiar tras przy ok. 200 tys. postów na dzisiejszym kodzie, kalibracja, odpowiedzi odniesienia z PR env | Przelicznik produkcja/sonda poza 3–5 zatrzymuje pracę |
| 2. Zapis faktów | Schemat, backfill, zapis z oceną, uzupełnianie przy starcie, strażnicy i helper testów | Migracja i kod wyprowadzają fakty różnie (pilnuje `V17BackfillIT`) |
| 3. Odczyt z faktów | Nowe zapytania, `LATEST_OK` znika, sonda poniżej 250 ms | Plan ogólny bazy wybiera złe złączenie (pilnuje sonda) |
| 4. Miara, dokumentacja, PR env | PRD, wytyczne, runbook, roadmapa, nowy przebieg w PR env | Dane produkcji niemieszczące się w nowych ograniczeniach |

**Prerequisites:** Docker lokalnie (Testcontainers), dostęp agenta do środowiska PR, issue `target-projection: …` założone w fazie 1.
**Estimated effort:** ok. 3–4 sesje w 4 fazach.

## Open Risks & Assumptions

- Przelicznik 4 między sondą a produkcją pochodzi z jednej kalibracji; prawdziwe liczby produkcji poznamy po merge'u (runbook).
- Filtr z bardzo szerokim `q` (dwie litery) to ok. 0,45–0,65 s na produkcji przy 200 tys. postów, najbliżej miary.
- Katalog rośnie z liczbą postów dziennie; przy czterokrotnym napływie wraca temat klucza i agregatów.
- Ocena zapisana przez stary egzemplarz w trakcie deployu jest niewidoczna na liście do następnego startu API.
- Zakładamy, że produkcja nie ma ocen łamiących D15; sprawdza to zapytanie z runbooka przed merge'em, za decyzją właściciela.

## Success Criteria (Summary)

- Lista i katalog zwracają te same odpowiedzi co przed zmianą (istniejące testy tras i porównanie w PR env).
- Każda trasa sondy przy ok. 200 tys. postów mieści się w 250 ms lokalnie, czyli ok. 1 s na produkcji.
- Po merge'u na produkcji nie ma ocenionego posta bez faktów, a czasy tras mieszczą się w mierze z PRD.
