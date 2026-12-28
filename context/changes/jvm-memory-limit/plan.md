# Ograniczenie pamięci JVM w szczur-radar-api — plan implementacji

## Overview

Ograniczyć pamięć JVM produkcyjnego API flagami w obrazie: jawne G1, `-Xmx` z pomiaru, okresowy GC z niższymi progami wolnej sterty, wyjście przy OOM i stały log GC. Cel to przewidywalna pamięć i zabezpieczenie przed skokami, nie oszczędność. Limit sterty wynika z kilku nocy produkcji zmierzonych **przed** merge'em: log GC włącza ręcznie ustawione `JAVA_TOOL_OPTIONS`, które nie zmienia zachowania JVM. Całość to jedna gałąź i jeden PR, issue #229. Weryfikacja produkcji po merge'u idzie do runbooka w `deploy-plan.md` i do komentarzy w #229.

## Current State Analysis

- Obraz uruchamia `java -XX:MaxRAMPercentage=75 -jar …` (`szczur-radar-api/Dockerfile:25`). Przy `API_LIMITS` 2 vCPU / 2 GB (`.railway/railway.ts:57,121`) daje to G1 z ergonomii i maksymalną stertę 1432 MiB (`context/deployment/deploy-plan.md:120-123`).
- G1 w JDK 25 zmienia rozmiar sterty tylko w pauzach Remark i Full GC, a okresowy GC jest domyślnie wyłączony. Produkcja pokazuje, że pamięć raz zajęta nie wraca:
  - noc 18.12: 574 → 698 MiB, potem stała do 02:30;
  - noc 16.12: 869 MiB po zimnym starcie, potem 780–790 MiB do uśpienia (`research.md`, punkt 2).
- Zajętości sterty nikt nie zmierzył. Obraz JRE nie ma `jcmd` (`research.md`, punkt 3). Logi Railway są trzymane 7 dni, metryki 90.
- `JAVA_TOOL_OPTIONS` nie jest ustawione w produkcji (żywa konfiguracja usługi, 2026-12-21). Jest w `variables.ignore` (`.railway/railway.ts:305-331`), więc IaC go nie ustawia ani nie usuwa.
- Pre-deploy `migrate` zastępuje `ENTRYPOINT` (`.railway/railway.ts:118`, `.github/workflows/ci.yml:303-310`). Polecenia operatora przez `railway ssh` to osobny `java -jar`. Nowe flagi ich nie obejmą.
- CI `api-container-smoke` uruchamia serwer bez `--memory` i `--cpus` (`.github/workflows/ci.yml:311-317`). Sprawdza tylko `/api/health` i `/api/ready`.
- API nie ma ustawionej polityki restartu (żywa konfiguracja: brak `restartPolicyType`), więc działa domyślna polityka Railway „przy błędzie”.

## Desired End State

- `ENTRYPOINT` obrazu uruchamia serwer z flagami `-XX:+UseG1GC -Xmx<N>m -XX:G1PeriodicGCInterval=60000 -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:+ExitOnOutOfMemoryError -Xlog:gc,gc+init`, bez `MaxRAMPercentage`.
- `<N>` wynika z reguły (decyzja właściciela): **2 × najwyższa wartość „po” z linii GC** w całym oknie pomiaru produkcji, zaokrąglona w górę do wielokrotności 128 MiB, **co najmniej 384 MiB**. Pomiar i wyliczenie są w `evidence/`.
- CI `api-container-smoke` startuje serwer z limitami Railway (`--cpus 2 --memory 2000000000`) i jest czerwony, gdy log startu nie pokazuje `Using G1`, `Heap Max Capacity: <cap>` zgodnego z `-Xmx` w `Dockerfile` albo `Periodic GC Interval: 60000ms`.
- W PR env API startuje z tymi flagami, pamięć po zimnym starcie jest poniżej 527 MiB (553 MB), a usługa zasypia. Próg jest w MiB, jak zapytania `| to MiB`; 553 MB to spoczynek z #229. To sprawdzenie startu, nie dowód oddawania pamięci po szczycie.
- Dokumentacja opisuje nowe flagi: tabela „Memory, build and cold start” i nowa sekcja `jvm-memory-limit` z runbookiem po merge'u w `deploy-plan.md`, README API, `REPOSITORY_GUIDELINES.md`, `infrastructure.md` i odłożony punkt roadmapy.
- Po merge'u (runbook, nie Progress): noc w produkcji bez OOM, pamięć API spada po nocnym przebiegu (wyraźnie poniżej płaskich 698–790 MiB sprzed zmiany) i w spoczynku jest poniżej 527 MiB (553 MB), `JAVA_TOOL_OPTIONS` usunięte z produkcji, komentarz i zamknięcie #229.

### Key Discoveries:

- **Pierwszeństwo flag** (eksperyment w kontenerze, `research.md`, punkt 1): `JAVA_TOOL_OPTIONS` jest czytane przed wierszem poleceń, a wygrywa ostatnia wartość. Dwa różne GC kończą start błędem.
- **Ta sama flaga logu w zmiennej i w `ENTRYPOINT` daje jedną linię logu** (sprawdzone 2026-12-21 w `eclipse-temurin:25-jre-noble`). Zmienna może więc zostać do czasu po merge'u.
- **`-Xlog:gc,gc+init` wypisuje przy starcie** m.in. `Using G1`, `Memory: 1907M`, `Heap Max Capacity: 384M`, `Periodic GC: Enabled`, `Periodic GC Interval: 60000ms` (sprawdzone z `--cpus 2 --memory 2000000000`). Na tych liniach opiera się straż w CI i weryfikacja w PR env.
- **Maksymalną stertę JVM pisze w największej jednostce bez reszty:** `-Xmx384m` → `384M`, `-Xmx640m` → `640M`, ale `-Xmx1024m` → `1G` (sprawdzone 2026-12-21 w tym samym obrazie). Dalej `<cap>` to tekst wyliczony z `N` tą regułą: `$((N/1024))G`, gdy `N % 1024 == 0`, inaczej `${N}M`.
- **SerialGC odpada:** nie oddaje pamięci po szczycie bez Full GC, a w spoczynku oszczędza ok. 5 MB (`research.md`, punkt 2).
- **Pamięć poza stertą to ok. 200–250 MB**, a limity metaspace, code cache i `Xss` nie obniżają RSS (`research.md`, punkt 4). Dlatego plan ich nie dotyka.

## What We're NOT Doing

- **Przebieg w PR env, także dużej nocy 7 dni** (decyzja właściciela). Dużą noc pokrywa dolna granica 384 MiB i mnożnik 2.
- Limitów `MaxMetaspaceSize`, `ReservedCodeCacheSize`, `Xss`, `MaxDirectMemorySize` i `TrimNativeHeapInterval`. Nie obniżają RSS albo nie są zmierzone.
- Zmiany `API_LIMITS` w `.railway/railway.ts`. Limit kontenera zostaje 2 vCPU / 2 GB.
- Flag dla pre-deployu `migrate` i dla poleceń operatora: osobne, krótkie procesy z domyślnymi 25%.
- AOT cache JDK 25, Spring AOT i skrócenia startu. To odłożony punkt roadmapy, poza tą zmianą.
- Usypiania Postgresa i jego pamięci (#229, osobny temat).
- Zrzutu sterty przy OOM (`HeapDumpOnOutOfMemoryError`): kontener nie ma wolumenu.
- Testów Java: kod aplikacji się nie zmienia.

## Implementation Approach

Kolejność wynika z danych: najpierw pomiar, potem limit, na końcu weryfikacja.

- **Faza 1** (operator i agent, kilka dni) zbiera linie GC z produkcji. Log włącza zmienna `JAVA_TOOL_OPTIONS`, ustawiona ręcznie, bez kodu i bez zmiany zachowania JVM. Z tych linii faza wylicza `-Xmx`.
- **Faza 2** wpisuje flagi do `ENTRYPOINT` i dodaje do CI straż, że flagi dochodzą do JVM.
- **Faza 3** sprawdza obraz w PR env (start, flagi, spoczynek, usypianie) i aktualizuje dokumentację z runbookiem po merge'u.

Zmienna `JAVA_TOOL_OPTIONS` zostaje w produkcji do czasu po merge'u, bo ta sama flaga logu w obu miejscach nie dubluje linii. Usuwa ją krok runbooka.

## Critical Implementation Details

- **Timing & lifecycle.** Zmiana zmiennej i każde wdrożenie restartują API, a restart przerywa trwający przebieg. Ustawienie i usunięcie `JAVA_TOOL_OPTIONS` w produkcji, tak jak merge, wolno robić tylko:
  - poza ok. 00:30–01:30 UTC (cron), poza kopią o 02:00 UTC;
  - gdy żaden przebieg nie jest `RUNNING` (`REPOSITORY_GUIDELINES.md`, Deployment; `deploy-plan.md`, sekcje S-05, S-14, S-15).

  Reguła auto-mode blokuje agentowi zapis zmiennych produkcji, więc robi to operator albo agent na jego wyraźną prośbę. Logi Railway są trzymane 7 dni: linie GC trzeba zapisać do `evidence/`, zanim wypadną z retencji.
- **Debug & observability.** Na produkcji bez okresowego GC przy 1432 MiB maksymalnej sterty linie to głównie młode kolekcje. Wartość „po” zawiera wtedy jeszcze śmieci starej generacji i jest górnym oszacowaniem żywych danych. Reguła bierze najwyższe „po” z **wszystkich** linii GC (także Remark, Mixed i Full, jeśli wystąpią), więc wynik jest zachowawczy.

## Faza 1: Pomiar sterty w produkcji

### Overview

Włączyć log GC na produkcyjnym API przez `JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init`, zebrać linie GC z co najmniej trzech nocnych przebiegów i z jednej sesji dziennej, i wyliczyć z nich `-Xmx`.

### Changes Required:

#### 1. Log GC w produkcji (operator)

**File**: brak (zmienna usługi `szczur-radar-api` w środowisku `production`)

**Intent**: Włączyć log GC bez zmiany kodu i zachowania JVM, żeby zmierzyć prawdziwe noce przed jedynym PR-em.

**Contract**: `railway variable set JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init -s szczur-radar-api -e production`, bez `--skip-deploys`: restart ma nastąpić, w oknie z „Critical Implementation Details”. IaC jej nie widzi (`variables.ignore`). Nowe PR envy mogą ją skopiować z produkcji (zmienna niezapieczętowana); to nieszkodliwe, bo to tylko log. Zmienną czyta też pre-deploy `migrate` (wypisze `Heap Max Capacity: 477M`, czyli 25%, i swoje linie „Pause”) i polecenia przez `railway ssh` (linie GC obok ich wyjścia). To też nieszkodliwe; linie GC z okna wdrożenia nie wchodzą do pomiaru.

#### 2. Zebranie linii GC i wyliczenie limitu

**File**: `context/changes/jvm-memory-limit/evidence/gc-production.md` i `context/changes/jvm-memory-limit/evidence/gc-production/` (surowe linie, jeden plik na noc lub sesję)

**Intent**: Utrwalić dowody pomiaru przed upływem 7-dniowej retencji logów i policzyć `-Xmx` z reguły właściciela.

**Contract**:
- **Zapytania RailQL.** Linie GC z okna przebiegu: `logs{service=szczur-radar-api "Pause"}` oraz linie startu `"Heap Max Capacity"`. Liczba postów nocy: linie `PostStore` „store …: N post(s)”. Szczyt pamięci kontenera: `metric railway.memory.usage{service=szczur-radar-api} | sum | to MiB`.
- **Tabela w `gc-production.md`**, po jednym wierszu na noc lub sesję: data, posty pobrane i nowe, liczba linii GC, najwyższe „po” ze wszystkich linii (MiB, wejście reguły), najwyższe „po” z linii Remark, Cleanup, Mixed i Full (MiB, bliżej żywych danych; przy warunku stopu pomaga odróżnić wyciek od nieposprzątanych śmieci starej generacji), najwyższe „zajęte” (MiB), szczyt pamięci kontenera (MiB), status przebiegu.
- **Wyliczenie:** `N = max(384, ceil(2 × max_po / 128) × 128)`.
- **Warunek stopu:** jeśli wyliczone `N` przekracza 1024 MiB (szczyt „po” powyżej 512 MiB), zatrzymaj się i przedstaw właścicielowi dane przed fazą 2. To sygnał wycieku albo ścieżki, której badanie nie przewidziało.
- Liczy się noc z przebiegiem `succeeded` albo `partial`. Noc `failed` (np. bez postów) nie wchodzi do co najmniej trzech wymaganych.

#### 3. Sesja dzienna

**File**: wpis w `gc-production.md`

**Intent**: Objąć pomiarem ścieżki odczytu, które trzymają dane w pamięci: katalog celów i karta celu za 30 dni (`posts/TargetTally.java:65,349`), przegląd dnia i wyszukiwanie.

**Contract**: Agent w `playwright-cli` z widoczną przeglądarką; właściciel loguje się w jego oknie (`lessons.md`). Agent otwiera:
- `/targets?period=30d` i kilka kart celu;
- `/` dla kilku dni;
- `/posts` z wyszukiwaniem kilku słów i z warunkiem celu.

Potem zapisuje linie GC z tego okna. Hasło i ciasteczko nie przechodzą przez agenta.

### Success Criteria:

#### Automated Verification:

- Log GC działa na produkcji: start po ustawieniu zmiennej ma w RailQL `logs{service=szczur-radar-api "Heap Max Capacity"}` wartość `1432M` i linię `Using G1` w procesie serwera (po nich „Started SzczurRadarApiApplication”); linia `477M` z pre-deployu `migrate` jest oczekiwana
- `evidence/gc-production.md` ma co najmniej 3 noce z przebiegiem `succeeded`/`partial` i sesję dzienną, każdą z plikiem surowych linii w `evidence/gc-production/`, zapisane przed upływem 7 dni od pierwszej nocy
- `evidence/gc-production.md` zawiera wyliczenie `N` z regułą i wartościami wejściowymi, a `N` ≤ 1024 MiB (inaczej warunek stopu)

#### Manual Verification:

- Operator ustawił `JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init` na produkcyjnym API poza oknem przebiegu i kopii (albo wyraźnie poprosił o to agenta)
- Właściciel zalogował się w oknie agenta do sesji dziennej na produkcji

**Implementation Note**: Faza trwa co najmniej trzy noce. Po zebraniu dowodów i wyliczeniu `N` zatrzymaj się na potwierdzenie właściciela przed fazą 2.

---

## Faza 2: Flagi JVM w obrazie i straż w CI

### Overview

Wpisać flagi do `ENTRYPOINT` z `N` z fazy 1. Dodać do CI sprawdzenie, że te flagi dochodzą do JVM przy limitach Railway.

### Changes Required:

#### 1. ENTRYPOINT

**File**: `szczur-radar-api/Dockerfile`

**Intent**: Zastąpić `-XX:MaxRAMPercentage=75` stałym zestawem flag pamięci. Poprawić komentarz nad `ENTRYPOINT`: co robi każda flaga, skąd `N` (odsyłacz do `deploy-plan.md`, sekcja `jvm-memory-limit`) i że `JAVA_TOOL_OPTIONS` może dodać flagę, ale nie zmieni ustawionej tu, a inny GC zatrzyma start.

**Contract**: `ENTRYPOINT ["java", "-XX:+UseG1GC", "-Xmx<N>m", "-XX:G1PeriodicGCInterval=60000", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:+ExitOnOutOfMemoryError", "-Xlog:gc,gc+init", "-jar", "/app/target/szczur-radar-api.jar"]`, forma exec bez powłoki, jak dotąd.

#### 2. Straż w `api-container-smoke`

**File**: `.github/workflows/ci.yml`

**Intent**: Uruchomić kontener serwera z limitami Railway i sprawdzić po starcie, że JVM przyjął flagi z obrazu. Bez limitów runner wybrałby GC i stertę ze swojej pamięci.

**Contract**:
- Krok „Run server” dostaje `--cpus 2 --memory 2000000000`, z komentarzem wiążącym te wartości z `API_LIMITS` w `.railway/railway.ts`.
- Po `/api/ready` nowy krok czyta `-Xmx<N>m` z `szczur-radar-api/Dockerfile`, wylicza z niego `<cap>` (Key Discoveries) i sprawdza w `docker logs api` linie `Using G1`, `Heap Max Capacity: <cap>` i `Periodic GC Interval: 60000ms`. Gdy którejś brakuje, kończy się `::error::` z nazwą brakującej linii.
- Krok `migrate` zostaje bez zmian, bo odtwarza pre-deploy Railway.

### Success Criteria:

#### Automated Verification:

- `grep -c 'MaxRAMPercentage' szczur-radar-api/Dockerfile` daje 0, a `ENTRYPOINT` ma wszystkie siedem flag (grep każdej)
- Lokalnie: obraz zbudowany z `docker build`, uruchomiony z `--cpus 2 --memory 2000000000` przy Postgresie 18 w kontenerze (jak CI) startuje, `/api/ready` daje 200, a sprawdzenie z kroku CI uruchomione na jego `docker logs` przechodzi
- Celowe złamanie lokalnie: ten sam kontener z `--cpus 1` i `--entrypoint java` bez `-XX:+UseG1GC` (sama `-Xmx<N>m -Xlog:gc,gc+init -jar …`) daje `Using Serial`, a sprawdzenie z kroku CI kończy się błędem
- Job `api-container-smoke` na PR jest zielony, a jego log zawiera trzy sprawdzane linie (`gh run view <run> --log | grep -E 'Using G1|Heap Max Capacity|Periodic GC Interval'`)
- Wszystkie joby CI na PR są zielone (`gh pr checks`)

**Implementation Note**: Po zielonym CI przejdź do fazy 3.

---

## Faza 3: Weryfikacja w PR env i dokumentacja

### Overview

Sprawdzić obraz z nowymi flagami w Railway PR env. Opisać zmianę w dokumentacji, z tabelą pomiarów i runbookiem po merge'u.

### Changes Required:

#### 1. Pomiar w PR env

**File**: `context/changes/jvm-memory-limit/evidence/pr-env.md`

**Intent**: Pokazać przed merge'em, że flagi działają na Railway, a pamięć po zimnym starcie jest poniżej 527 MiB (553 MB, spoczynek produkcji po `78fa566`). To nie dowodzi oddawania pamięci po szczycie nocy: ten dowód daje krok 5 runbooka po merge'u.

**Contract**: RailQL z ID środowiska PR env:
- linie startu (`Using G1`, `Heap Max Capacity: <cap>`, `Periodic GC Interval: 60000ms`) i brak `OutOfMemory`;
- `metric railway.memory.usage{service=szczur-radar-api}` od startu do uśpienia, z wartością ok. 5 min po starcie bez ruchu;
- uśpienie: przerwa w metryce albo status `SLEEPING` po ponad 10 min bez ruchu;
- `/api/ready` przez publiczny adres strony PR env.

Baza PR env jest mniejsza niż produkcyjna, co plik zaznacza obok liczb.

#### 2. Dokumentacja wdrożenia

**File**: `context/deployment/deploy-plan.md`

**Intent**: Uaktualnić tabelę „Memory, build and cold start” i dodać sekcję zmiany z runbookiem po merge'u, zgodnie z lekcją: Status prawdziwy także po merge'u, stan produkcji w issue.

**Contract**:
- Tabela (`deploy-plan.md:114-128`): wiersze GC i maksymalnej sterty na nowe flagi i `N`. Nowe wiersze ze szczytem „po” z nocy produkcji, pamięcią w spoczynku przed (553 MB ≈ 527 MiB) i po (PR env) oraz odsyłaczem do `evidence/`. Zdanie nad tabelą mówi, które wiersze są z 2026-12, a które zostały z 2026-10.
- Wzmianki o `MaxRAMPercentage=75` (`deploy-plan.md:56`, `:109`) dostają odsyłacz „since `jvm-memory-limit`: …”, bez przepisywania historii.
- Nowa sekcja `## jvm-memory-limit: …` przed `## Phases`, na wzór `search-target-feed-cost` (`deploy-plan.md:3360-3396`):
  - Status: „delivered by PR #N; production verification and closure in issue #229.”;
  - What changes: flagi, reguła `N`, straż w CI, zasięg (nie `migrate`, nie `railway ssh`);
  - Deploy window: standardowe zasady;
  - Runbook po merge'u, kroki 0–6:
    0. standardowe zasady;
    1. CI i plan bez zmian;
    2. log startu nowego wdrożenia ma `Heap Max Capacity: <cap>`;
    3. usunięcie `JAVA_TOOL_OPTIONS` z produkcji w oknie (`railway variable delete` wdraża API ponownie);
    4. pierwsza noc: przebieg `succeeded`/`partial`, brak `OutOfMemory`, najwyższe „po” poniżej 75% `N`, inaczej komentarz w #229 i decyzja właściciela;
    5. pamięć kontenera ok. 15 min po końcu pierwszego nocnego przebiegu, przed uśpieniem (`metric railway.memory.usage`, krok 120 s): krzywa wyraźnie spada od szczytu nocy, a nie stoi płasko jak 698 MiB (18.12) i 780–790 MiB (16.12) przed zmianą; ocena właściciela w #229; potem spoczynek poniżej 527 MiB (553 MB) i uśpienie;
    6. komentarz i zamknięcie #229;
  - Rollback: revert commita, bez danych i migracji.
- Wiersz `JAVA_TOOL_OPTIONS` w tabeli ignorowanych zmiennych (`deploy-plan.md:1006-1014`) dostaje dopisek o pierwszeństwie flag.

#### 3. Opisy obrazu i flag

**File**: `szczur-radar-api/README.md`, `REPOSITORY_GUIDELINES.md`, `context/foundation/infrastructure.md`

**Intent**: Zastąpić opis `-XX:MaxRAMPercentage=75` opisem nowych flag i pierwszeństwa `JAVA_TOOL_OPTIONS` w każdym miejscu, które opisuje obraz jako bieżący stan.

**Contract**:
- `szczur-radar-api/README.md:271-272`: punkt o `ENTRYPOINT`.
- `REPOSITORY_GUIDELINES.md`:
  - linia opisu `szczur-radar-api/` (obraz: dopisek o flagach pamięci);
  - linia „API image” (`No start command … extra JVM flags via JAVA_TOOL_OPTIONS` → zmienna dodaje, nie zmienia flag `ENTRYPOINT`, inny GC zatrzymuje start).
- `context/foundation/infrastructure.md`: nowy blok „Update 2026-12-… (`jvm-memory-limit`)” pod blokiem z 2026-10-06 (`infrastructure.md:15`).

#### 4. Odłożony punkt roadmapy

**File**: `context/foundation/roadmap.md`, `docs/visuals/roadmap.svg`

**Intent**: Punkt „Krótszy start API po obudzeniu” (`roadmap.md:497`) każe próbować `-XX:+UseSerialGC` przez `JAVA_TOOL_OPTIONS`. Po tej zmianie to zatrzymałoby start, a badanie pokazało, że SerialGC nie skraca startu. Dopisać to do punktu.

**Contract**: Dopisek w treści punktu, bez zmiany jego statusu. Potem `python3 tools/render_roadmap_svg.py` (reguła repozytorium). SVG zmienia się tylko, jeśli punkt jest w danych skryptu.

### Success Criteria:

#### Automated Verification:

- PR env: log startu API ma `Using G1`, `Heap Max Capacity: <cap>` i `Periodic GC Interval: 60000ms`, bez `OutOfMemory`, a `/api/ready` przez adres strony PR env daje 200 (RailQL i `curl`, zapisane w `evidence/pr-env.md`)
- PR env: pamięć API ok. 5 min po starcie bez ruchu jest poniżej 527 MiB (553 MB; `metric railway.memory.usage | to MiB`, zapisane w `evidence/pr-env.md`)
- PR env: API zasypia po ponad 10 min bez ruchu (przerwa w metryce albo status `SLEEPING`, zapisane w `evidence/pr-env.md`)
- `grep -n 'MaxRAMPercentage=75' szczur-radar-api/README.md` nic nie zwraca; `grep -c 'UseG1GC'` daje co najmniej 1 w `szczur-radar-api/README.md` i `REPOSITORY_GUIDELINES.md`, a `grep -c 'jvm-memory-limit'` co najmniej 1 w `context/foundation/infrastructure.md`; ponadto `deploy-plan.md` ma sekcję `## jvm-memory-limit` z runbookiem kroków 0–6 i uaktualnioną tabelę
- `python3 tools/render_roadmap_svg.py` przechodzi, a `git diff --stat docs/visuals/roadmap.svg` pokazuje tylko zmiany wynikające z dopisku

**Implementation Note**: Po tej fazie PR czeka na `/10x-impl-review`, `/10x-archive` i merge człowieka. Weryfikacja produkcji to runbook i #229, nie Progress.

---

## Testing Strategy

### Unit Tests:

- Brak: kod Java się nie zmienia.

### Integration Tests:

- CI `api-container-smoke` z limitami Railway i sprawdzeniem flag w logu startu (faza 2), z celowym złamaniem wykonanym lokalnie.
- PR env: start, flagi, spoczynek i usypianie z RailQL (faza 3).

### Manual Testing Steps:

1. Operator ustawia `JAVA_TOOL_OPTIONS` w produkcji w bezpiecznym oknie (faza 1).
2. Właściciel loguje się w oknie agenta do sesji dziennej (faza 1).
3. Po merge'u: runbook w `deploy-plan.md`, sekcja `jvm-memory-limit`, prowadzony w #229.

## Performance Considerations

- Okresowy GC co 60 s działa tylko, gdy przez ten czas nie było innego GC. W ciszy to jeden cykl współbieżny na minutę przy małej stercie, w przebiegu zwykle nie występuje. Nie wysyła ruchu sieciowego, więc nie powinien wstrzymywać usypiania; potwierdza to kryterium 3.3.
- Pauzy GC to milisekundy wobec sekund wywołań LLM. Czas przebiegu nie powinien się zmienić (`research.md`, punkt 2).

## Migration Notes

- Bez migracji i danych.
- Przy `ExitOnOutOfMemoryError` proces kończy się kodem różnym od 0. Railway uruchamia go ponownie (domyślna polityka „przy błędzie”), odzyskiwanie przy starcie oznacza trwający przebieg jako przerwany i oddaje posty, a cron zgłasza przerwany przebieg (F-04).

## References

- Research: `context/changes/jvm-memory-limit/research.md`
- Issue: #229
- Narzędzie pomocnicze (niewymagane): `context/changes/jvm-memory-limit/evidence/jattach.pl`
- Wzór sekcji i runbooka: `context/deployment/deploy-plan.md:3360-3396` (`search-target-feed-cost`)
- Decyzja o `ENTRYPOINT`: `context/archive/2026-10-04-api-docker-image/plan-brief.md:23`
- `JAVA_TOOL_OPTIONS` w `variables.ignore`: `context/archive/2026-10-18-safe-deploy-gate/plan.md:258-269`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Pomiar sterty w produkcji

#### Automated

- [x] 1.1 Log GC działa na produkcji: start po ustawieniu zmiennej ma w RailQL `Heap Max Capacity: 1432M` i `Using G1` w procesie serwera — 5c28a0f0
- [x] 1.2 `evidence/gc-production.md` ma co najmniej 3 noce z przebiegiem `succeeded`/`partial` i sesję dzienną, z surowymi liniami w `evidence/gc-production/`, zapisane przed upływem 7 dni — 5c28a0f0
- [x] 1.3 `evidence/gc-production.md` zawiera wyliczenie `N` z regułą i wartościami wejściowymi, a `N` ≤ 1024 MiB — 5c28a0f0

#### Manual

- [ ] 1.4 Operator ustawił `JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init` na produkcyjnym API poza oknem przebiegu i kopii
- [ ] 1.5 Właściciel zalogował się w oknie agenta do sesji dziennej na produkcji

### Phase 2: Flagi JVM w obrazie i straż w CI

#### Automated

- [x] 2.1 `Dockerfile` bez `MaxRAMPercentage`, `ENTRYPOINT` ma wszystkie siedem flag — 25ef6f01
- [x] 2.2 Lokalnie obraz z limitami Railway startuje, `/api/ready` 200, sprawdzenie z kroku CI przechodzi — 25ef6f01
- [x] 2.3 Celowe złamanie lokalnie: `--cpus 1` bez `-XX:+UseG1GC` daje `Using Serial` i sprawdzenie kończy się błędem — 25ef6f01
- [x] 2.4 Job `api-container-smoke` na PR zielony, jego log zawiera trzy sprawdzane linie — 25ef6f01
- [x] 2.5 Wszystkie joby CI na PR zielone — 25ef6f01

### Phase 3: Weryfikacja w PR env i dokumentacja

#### Automated

- [x] 3.1 PR env: log startu ma `Using G1`, `Heap Max Capacity: <cap>`, `Periodic GC Interval: 60000ms`, bez `OutOfMemory`, `/api/ready` 200 — 900c328e
- [x] 3.2 PR env: pamięć API ok. 5 min po starcie bez ruchu poniżej 527 MiB (553 MB) — 900c328e
- [x] 3.3 PR env: API zasypia po ponad 10 min bez ruchu — 900c328e
- [x] 3.4 README bez `MaxRAMPercentage=75`, README i `REPOSITORY_GUIDELINES.md` z `UseG1GC`, `infrastructure.md` z `jvm-memory-limit`, `deploy-plan.md` ma sekcję `jvm-memory-limit` z runbookiem 0–6 i uaktualnioną tabelę — 900c328e
- [x] 3.5 `render_roadmap_svg.py` przechodzi, diff SVG tylko z dopisku — 900c328e
