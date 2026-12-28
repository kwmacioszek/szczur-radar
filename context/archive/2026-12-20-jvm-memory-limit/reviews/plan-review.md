<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Ograniczenie pamięci JVM w szczur-radar-api

- **Plan**: context/changes/jvm-memory-limit/plan.md
- **Mode**: Deep
- **Date**: 2026-12-21
- **Verdict**: REVISE → SOUND (after triage: 7/7 fixed)
- **Findings**: 0 critical · 4 warnings · 3 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | WARNING |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding

9/9 paths ✓, 11/11 line refs ✓ (Dockerfile:25, ci.yml:311-317, railway.ts:57/118/121/331, deploy-plan :56/109/114-128/1006-1014/3360-3396, roadmap:497, README:271, infrastructure:15), gc+init lines checked in `eclipse-temurin:25-jre-noble` ✓, brief↔plan ✓, Progress↔Faza ✓ (15/15 rows).

## Findings

### F1 — Przy N = 1024 JVM wypisuje „1G”, a nie „1024M”

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1 (warunek stopu), Faza 2 (straż CI), 3.1, runbook krok 2
- **Detail**: Reguła dopuszcza N = 1024 (stop zaczyna się dopiero powyżej). W obrazie z `--cpus 2 --memory 2000000000` `-Xmx384m` daje `Heap Max Capacity: 384M`, `-Xmx640m` daje `640M`, ale `-Xmx1024m` daje `Heap Max Capacity: 1G`. Straż szukająca `Heap Max Capacity: <N>M` byłaby czerwona przy poprawnych flagach; to samo dotyczy 3.1 i kroku 2 runbooka.
- **Fix**: Niech straż liczy oczekiwany tekst tą samą regułą co JVM (`N % 1024 == 0` → `$((N/1024))G`, inaczej `${N}M`) i napisz to w kontrakcie kroku CI, w 3.1 i w kroku 2 runbooka.
- **Decision**: FIXED (Fix in plan: `<cap>` z regułą formatu w Key Discoveries, użyte w kroku CI, 3.1 i runbooku)

### F2 — Nic nie sprawdza, że pamięć wraca po szczycie nocy

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: End-State Alignment
- **Location**: Faza 3 (3.2), deploy-plan runbook krok 5
- **Detail**: Główny objaw z #229 to „zapadka”: 698 MiB po nocy 18.12 i 780–790 MiB po nocy 16.12 do uśpienia. Kryterium 3.2 mierzy spoczynek tuż po zimnym starcie w PR env, bez przebiegu i przy małej bazie. Spoczynek produkcji po świeżym wdrożeniu też był ok. 553 MB, więc stary obraz mógłby przejść 3.2. Bazy starego obrazu w PR env też nie da się zmierzyć, bo PR z samymi dokumentami nie uruchamia usług (`deploy-plan.md:116`). Krok 5 runbooka nie mówi, kiedy mierzyć. Wszystkie kryteria mogą przejść, choć oddawanie pamięci po szczycie nigdy nie zostało sprawdzone.
- **Fix**: W kroku 5 runbooka zmierz pamięć kontenera ok. 15 min po końcu pierwszego nocnego przebiegu, przed uśpieniem, i porównaj z płaskim 698–790 MiB z nocy przed zmianą (krzywa ma wyraźnie spadać). W 3.2 napisz, że to tylko sprawdzenie zimnego startu, a dowód efektu jest w kroku 5.
  - Strength: Mierzy dokładnie objaw z #229, z metryk, które Railway trzyma 90 dni; bez przebiegu w PR env, którego właściciel nie chce.
  - Tradeoff: Dowód przychodzi dopiero po merge'u, w #229.
  - Confidence: HIGH — zapadka jest zapisana w metrykach 16.12 i 18.12.
  - Blind spot: Wielkość spadku zależy od nocy; trzeba ustalić prosty próg albo zostawić to ocenie właściciela.
- **Decision**: FIXED (Fix in plan: krok 5 runbooka po nocnym przebiegu, przed uśpieniem; 3.2 i End State opisane jako sprawdzenie zimnego startu)

### F3 — 553 „MB” obok zapytań w MiB

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Desired End State, 3.2, runbook krok 5
- **Detail**: Próg jest podany jako 553 MB, a zapytania z planu liczą `| to MiB`. 553 MB to ok. 527 MiB, więc wynik 540 przechodzi albo nie, zależnie od jednostki.
- **Fix**: Podaj próg w jednostce zapytania, np. „poniżej 527 MiB (553 MB z #229)”, albo napisz, z jakiego zapytania pochodzi 553.
- **Decision**: FIXED (Fix in plan: próg 527 MiB (553 MB) wszędzie, z uwagą o jednostce w End State)

### F4 — Kryterium 3.4 przechodzi już dziś dla REPOSITORY_GUIDELINES.md

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 3, kryterium 3.4
- **Detail**: `REPOSITORY_GUIDELINES.md` nie zawiera dziś `MaxRAMPercentage`, więc grep z 3.4 nie sprawdza zmiany linii „API image” i opisu modułu. Zmiany w `infrastructure.md` też nic nie sprawdza.
- **Fix**: Zmień kryterium na grep nowego tekstu, np. `-XX:+UseG1GC` w `REPOSITORY_GUIDELINES.md` i README oraz `jvm-memory-limit` w `infrastructure.md`.
- **Decision**: FIXED (Fix in plan: 3.4 greppuje nowy tekst w README, REPOSITORY_GUIDELINES.md i infrastructure.md)

### F5 — Warunek stopu nie odróżnia wycieku od nieposprzątanych śmieci

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1, punkt 2 (tabela, warunek stopu)
- **Detail**: Przy 1432 MiB maksymalnej sterty „po” z młodych kolekcji zawiera śmieci starej generacji. Kontener miał w nocy 698–869 MiB, więc „po” powyżej 512 MiB jest możliwe bez wycieku. Stop wtedy zadziała, ale tabela nie da właścicielowi danych do decyzji.
- **Fix**: Dodaj do tabeli kolumnę „najwyższe po z Remark/Cleanup/Mixed/Full” obok „najwyższe po” ze wszystkich linii, które zostaje wejściem reguły.
- **Decision**: FIXED (Fix in plan: kolumna „po” z Remark/Cleanup/Mixed/Full w tabeli)

### F6 — JAVA_TOOL_OPTIONS w produkcji obejmie też migrate i railway ssh

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1, kryterium 1.1
- **Detail**: Ustawienie zmiennej wdraża API ponownie, więc uruchamia też pre-deploy `migrate`, który czyta zmienną i wypisuje `Heap Max Capacity: 477M` (25%) i swoje linie „Pause”. Zapytanie z 1.1 może zwrócić dwie wartości. Polecenia przez `railway ssh` też wypiszą linie GC obok linku aktywacyjnego (nieszkodliwe).
- **Fix**: W 1.1 doprecyzuj, że chodzi o linię serwera (po niej „Started SzczurRadarApiApplication”), a 477M z pre-deployu jest oczekiwane; linie GC z okna wdrożenia nie wchodzą do pomiaru.
- **Decision**: FIXED (Fix in plan: 1.1 o procesie serwera, 477M z pre-deployu oczekiwane, uwaga w kontrakcie zmiennej)

### F7 — „jeden PR (#229)”, a #229 to issue

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Overview
- **Detail**: Overview mówi „jeden PR (#229)”, a reszta planu i brief mówią o issue #229.
- **Fix**: „jedna gałąź i jeden PR, issue #229”.
- **Decision**: FIXED (Fix in plan)
