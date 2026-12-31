<!-- PLAN-REVIEW-REPORT -->
# Plan Review: notification-dismiss — usuwanie przeczytanych powiadomień admina

- **Plan**: context/changes/notification-dismiss/plan.md
- **Mode**: Deep
- **Date**: 2026-12-31
- **Verdict**: REVISE (przed triage) → SOUND (po poprawkach)
- **Findings**: 0 critical, 5 warnings, 1 observation

## Verdicts

Stan przed poprawkami.

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding

Ścieżki ✓ poza `NotificationMenu.test.ts` (nie istnieje), symbole ✓, brief↔plan ✓, Progress↔fazy ✓. DELETE przechodzi przez proxy, `OriginGuardFilter` i ochronę `/api/admin/**`. Sprawdzone statycznie, bez uruchamiania testów.

## Findings

### F1 — Faza 1 pomija pliki, bez których bramki będą czerwone

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — szybka decyzja; poprawka oczywista i wąska
- **Dimension**: Plan Completeness
- **Location**: Faza 1, punkty 2–5
- **Detail**: Plan nie wymieniał `ErrorCodeTest`, `src/api/client.ts`, `rules.test.ts` i `ContractRegistry.NOT_READ_BY_SPA`. `JpaSchemaIT:282,291` nie skompiluje się po zmianie nazwy metody licznika, a `MigrationsIT:38-39` na pewno wymaga wersji `"20"`.
- **Fix**: Dopisać te pliki do kontraktów fazy 1.
- **Decision**: FIXED

### F2 — Fokus i równoległe usuwanie nie są domknięte

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — realny kompromis; warto się zatrzymać
- **Dimension**: Blind Spots
- **Location**: Critical Implementation Details; Faza 3, punkt 2
- **Detail**: `AppButton` w stanie `busy` jest `disabled`, więc fokus może przepaść. Plan nie mówił, gdzie wraca po błędzie, co przy pozycji bez odnośnika, gdy admin przeszedł gdzie indziej, ani co przy drugim usuwaniu w trakcie pierwszego.
- **Fix**: Jedno usuwanie naraz; po błędzie fokus na „Usuń”, po sukcesie na pierwszy element następnej pozycji albo dzwonek; tylko gdy fokus został w panelu lub nigdzie; nowa próba czyści błąd.
  - Strength: domyka obsługę klawiaturą wymaganą w #239.
  - Tradeoff: kilka dodatkowych testów w `NotificationBell.test.ts`.
  - Confidence: HIGH — wynika z kodu `AppButton` i `NotificationMenu`.
  - Blind spot: zachowanie fokusu na wyłączonym przycisku w przeglądarkach nie było sprawdzane.
- **Decision**: FIXED

### F3 — Nazwa przycisku jest niegramatyczna i niejednoznaczna

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — szybka decyzja; poprawka oczywista i wąska
- **Dimension**: Blind Spots
- **Location**: Critical Implementation Details
- **Detail**: Z `formatRelative` wychodzi „Usuń powiadomienie z przed chwilą”, a dwie pozycje z tej samej godziny mają identyczną nazwę.
- **Fix**: „Usuń powiadomienie: <rodzaj przebiegu>, <data i godzina>” z `formatDateTime`; dla niedostępnego przebiegu sama data i godzina.
- **Decision**: FIXED

### F4 — Wzorce wizualne: złe polecenie i zakres

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — szybka decyzja; poprawka oczywista i wąska
- **Dimension**: Plan Completeness
- **Location**: Faza 3, punkt 3
- **Detail**: Wzorce aktualizuje `npm run visual:update`. Widoki nie mają wzorców z otwartym dzwonkiem, zmienia się tylko `kitchen-sink-dzwoneczek.png`. Kitchen sink nie ma próbki błędu usuwania, a `NotificationMenu.test.ts` nie istnieje.
- **Fix**: Poprawić polecenie, zakres i plik testów, dodać próbkę błędu.
- **Decision**: FIXED

### F5 — Kroki ręczne dla agenta i brak danych w PR env

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — realny kompromis; warto się zatrzymać
- **Dimension**: Plan Completeness
- **Location**: Kryteria 1.3 i 3.6
- **Detail**: Według `lessons.md` strony w PR env sprawdza agent, a Manual zostaje dla decyzji człowieka. Plan nie mówił, skąd w PR env weźmie się powiadomienie.
- **Fix**: Usunąć 1.3, przenieść 3.6 do Automated z jednorazowym kontem admina i danymi wstawionymi do bazy PR env.
  - Strength: zgodne z regułami z `lessons.md`; właścicielowi zostaje akceptacja zrzutów.
  - Tradeoff: agent przygotowuje dane w bazie PR env.
  - Confidence: HIGH co do podziału, MEDIUM co do przygotowania danych.
  - Blind spot: nie sprawdzono, czy PR env ma już taki przebieg.
- **Decision**: FIXED

### F6 — Pominięta dokumentacja i niejasna powtórka DELETE w atrapie

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — szybka decyzja; poprawka oczywista i wąska
- **Dimension**: Plan Completeness
- **Location**: Faza 2, punkt 4; Faza 3, punkt 1
- **Detail**: Brakowało `szczur-radar-api/README.md:316-317`, sekcji w `deploy-plan.md` i wiersza `ui-design.md:385`. Kolejność sprawdzeń w atrapie mogła dać przy powtórce 404 zamiast 204.
- **Fix**: Dopisać dokumenty i zaznaczyć, że atrapa najpierw sprawdza `deletedIds`.
- **Decision**: FIXED
