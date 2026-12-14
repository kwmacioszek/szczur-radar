# S-59: Przegląd dnia — Plan Brief

> Full plan: `context/changes/daily-overview/plan.md`

## What & Why

Po zalogowaniu użytkownik ma widzieć obraz wybranego dnia, a nie listę postów (FR-039 z doprecyzowaniem z 2026-11-21, decyzja właściciela z 2026-11-19). Przegląd składa się z:
- pięciu klocków liczb: posty ze źródłami, cele ze stanowiskiem, udział stanowisk wzrostowych, spadkowych i pozostałych jako migawka dnia;
- trzech najczęściej omawianych celów z proporcjami i najnowszymi postami;
- tabeli wszystkich celów dnia.

Wszystkie wybory są jawnie liczbowe: bez „Warto przeczytać” i „Wątku dnia” (`prd.md:311`). Wycinek zamyka strumień C M-5.

## Starting Point

Katalog i karta celu (S-57, S-58) liczą stanowiska jednym `TargetTally` na faktach najnowszej oceny `ok`, a `TargetCatalog` przyjmuje już dowolny zakres dni. Trasy API znają jednak tylko okresy wczoraj/7/30 dni. `/` przekierowuje na `/posts`. Komponentów „Klocek liczby” i „Karta celu dnia” z projektu jeszcze nie ma.

## Desired End State

- `/` to „Przegląd dnia”: domyślnie wczoraj, najpóźniej wczoraj; dzień, zakres i strona tabeli są w adresie.
- Nazwa celu otwiera kartę tego dnia w panelu nad przeglądem, a post z karty celu dnia otwiera się nad listą postów tego celu z dnia.
- „Przegląd” jest pierwszą pozycją nawigacji. Logowanie prowadzi na przegląd.
- Każda trasa dnia mieści się w bramce kosztu sondy.

## Key Decisions Made

| Decyzja | Wybór | Dlaczego | Źródło |
| --- | --- | --- | --- |
| Domyślny i najpóźniejszy dzień | wczoraj (Warszawa); „Następny dzień” wyłączony na wczoraj | Spójne z okresami katalogu i nocnym przebiegiem D-2…D-1 | Plan (właściciel) |
| Pusty dzień | „Brak postów z tego dnia” i „Pokaż ostatni dzień z danymi” (API zwraca `earlierDay`) | Przycisk z projektu; jeden krok z dziury kilku dni | Plan (właściciel) |
| Karta celu | Panel nad przeglądem (`/day/<klucz>`), dane dnia; „N z M” po tabeli | Kontrakt E2E „karta celu dnia”; użytkownik zostaje na przeglądzie | Plan (właściciel) |
| Post z karty celu dnia | `/posts/<id>?q=<klucz>&from=to=dzień` | Istniejący panel posta z krokami; tak samo jak wypowiedzi karty S-58 | Plan (właściciel) |
| Tabela celów dnia | Wszystkie cele, stronami, z `/api/targets?day` | Region „Wszystkie”; stronicowanie i kroki już istnieją | Plan (właściciel) |
| Trzy najczęściej omawiane | Trzy pierwsze wiersze w kolejności katalogu (posty, nazwa, klucz); do 3 najnowszych postów | Jedna reguła z katalogiem; jawnie liczbowa | Plan (właściciel) |
| Dzień w API | `day` zamiast `period` w katalogu i karcie (`period: null`); jedna reguła dnia z listą | Tabela i karta przeglądu to ten sam katalog i ta sama karta | Plan |
| Liczby dnia | Jedno przejście `TargetTally.day` + 4–5 zapytań w jednej transakcji | Bez drugiej kopii reguły; liczby się sumują | Plan |
| Indeks `post_targets(published_at)` | Tylko przy czerwonej sondzie (450 ms) | Miarą jest PRD, nie własny próg | Wytyczne właściciela |
| Karta nad przeglądem | `TargetPanel` z nazwami tras i zakresem z trasy rodzica | Jedna karta nad katalogiem i przeglądem, bez kopii panelu | Plan |

## Scope

**W zakresie:**
- `GET /api/overview` i `day` w `/api/targets` i `/api/targets/card`;
- `TargetTally.day`, zliczenie po źródłach, wcześniejszy dzień z postami;
- kontrakt, IT, PIT i sonda kosztu;
- `OverviewView`, `FigureTile`, `DayTargetCard`, uogólniony `TargetPanel`;
- router, ekran startowy, nawigacja i znak aplikacji;
- atrapa z trybem `OVERVIEW`, E2E, wzorce F-06;
- prototyp, `ui-design.md`, wytyczne, sekcja S-59 w `deploy-plan.md`, PR env.

**Poza zakresem:**
- trend i porównanie dni;
- „Warto przeczytać”, „Wątek dnia”;
- dzień dzisiejszy na przeglądzie;
- okres „jeden dzień” w katalogu;
- panel posta nad przeglądem;
- przekierowanie starych `/?q=…` na listę;
- zapamiętanie wyborów;
- indeks bez czerwonej sondy;
- scenariusz w `PrEnvScenariosIT`.

## Architecture / Approach

API, potem SPA. Dzień wchodzi do istniejących tras katalogu i karty, więc tabela i karta przeglądu to ten sam katalog i ta sama karta. Nowa trasa `/api/overview` daje tylko to, czego katalog nie ma: liczby dnia, źródła, trzy karty z najnowszymi postami i wcześniejszy dzień. Liczy je z jednego przejścia `TargetTally` po dniu, w jednej transakcji `REPEATABLE READ`. W SPA `OverviewView` pod `/` składa nagłówek z wyborem dnia i przełącznikiem zakresu, klocki, karty celów dnia i tabelę. Karta celu to `TargetPanel` w trasie potomnej `overview-target` z krokami `useListSteps`, jak w katalogu.

## Phases at a Glance

| Faza | Co daje | Główne ryzyko |
| --- | --- | --- |
| 1. Katalog i karta dla jednego dnia (API) | `day` w dwóch trasach, kontrakt `period: null`, trasy dnia w sondzie | Parametr `period` z domyślną wartością nie odróżnia „nie podano” |
| 2. Trasa przeglądu dnia (API) | `/api/overview`, `TargetTally.day` pod PIT, pomiar, warunkowy indeks | Koszt przejścia całej `post_targets`; migracja i okno bez merge'a |
| 3. Dane i komponenty przeglądu (SPA) | Klient, klucze adresu, atrapa `OVERVIEW`, `FigureTile`, `DayTargetCard`, karta dla dnia | Regresja karty nad katalogiem po uogólnieniu `TargetPanel` |
| 4. Przegląd jako ekran startowy (SPA) | Widok, router, nawigacja, przepięte testy, E2E | Wiele testów wejścia do aplikacji zakłada `/` → `/posts` |
| 5. Wzorce, dokumenty i weryfikacja | F-06 (wszystkie widoki po zalogowaniu się zmieniają), projekt, wytyczne, PR env, zrzuty obok prototypu | Duża zmiana wzorców do świadomej akceptacji |

**Prerequisites:** S-55 i S-58 zmergowane (są); issue #191; Docker do IT, sondy i `visual:docker`.
**Estimated effort:** ~4–5 sesji w 5 fazach.

## Open Risks & Assumptions

- Zakładamy, że jeden dzień mieści się w bramce sondy, tak jak katalog 30 dni (71–74 ms). Jeśli nie, faza 2 dodaje migrację indeksu, a merge podlega oknu 00:30–01:30 UTC.
- PR env może nie mieć ocenionych postów; wtedy agent uruchamia przebieg D-2…D-1, co kosztuje wywołania LLM.
- Nowa pozycja nawigacji zmienia ok. 80 wzorców F-06; akceptacja wymaga przejrzenia różnic.

## Success Criteria (Summary)

- Po zalogowaniu użytkownik widzi przegląd wczorajszego dnia z liczbami, trzema celami i tabelą. Może zmienić dzień i zakres, otworzyć kartę celu i przejść do postów.
- Liczby przeglądu zgadzają się z katalogiem i kartą tego dnia (IT i atrapa), a trasy dnia mieszczą się w mierze PRD.
- Właściciel akceptuje przegląd na zrzutach obok prototypu.
