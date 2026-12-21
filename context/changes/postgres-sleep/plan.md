# Usypianie produkcyjnego Postgresa razem z API — plan implementacji

## Overview

Włączamy usypianie (`sleepApplication`) Postgresa, żeby spał razem z API (ok. 20 h/dobę) i przestał być największą stałą pozycją w rozliczanej pamięci (≈ 7–9 GiB·h/dobę, ≈ 3–3,5 USD/mies., #229). Robimy to tak, żeby nocny przebieg, kopia zapasowa i logowanie przetrwały budzenie bazy. Najpierw mierzymy budzenie w PR env, potem dajemy klientom bazy zapas czekania tam, gdzie pomiar pokaże, że go brakuje. Przechodzimy do produkcji dopiero po teście go/no-go. Produkcję przełącza merge.

## Current State Analysis

Pełne ustalenia: `context/changes/postgres-sleep/research.md`. Najważniejsze:

- **Postgres nie śpi od 2026-10-09.** Po przeniesieniu do `europe-west4` uśpiona baza się nie obudziła, a `migrate` przekroczył czas. Od 2026-10-12 `sleepApplication` nie jest zadeklarowane, bo stały diff `null → false` restartował bazę przy każdym apply (`.railway/railway.ts:73-93`, `lessons.md` „Nowy bucket w Railway IaC…”).
- **Wcześniej usypianie działało.** W `sfo` (2026-10-06 – 10-09) Postgres spał i budził się w tych samych przedziałach 5-minutowych co API, a przez 25 min ciągłej pracy API ani razu nie zasnął (research, §3).
- **Postgres nie ma własnego ruchu sieciowego.** Śpiąc z API, byłby aktywny ok. 3–6 h/dobę (pomiar przepływów 14–16.12).
- **Railway nie gwarantuje budzenia baz.** Uznaje je za „best effort”, a w przewodniku z 2026-11-24 za „bad fit”. Są zgłoszenia z 2026 r., że baza się nie budzi, także na Metal Amsterdam. Czas budzenia z wolumenem nie jest nigdzie opublikowany. Przy budzeniu Railway trzyma przychodzące połączenie i przez ok. 10 s sprawdza, czy usługa już nasłuchuje (blog z 2023 r.).
- **Klienci bazy dziś:**
  - start API łączy się z bazą przed otwarciem portu: `PipelineStartupRecovery.java:39-60` podejmuje 1 próbę, a przy błędzie wysyła alerty `RECOVERY_FAILED` i `POST_FACTS_FAILED`;
  - Hikari ma `initializationFailTimeout` 1 ms (domyślny), a pgjdbc `connectTimeout` 10 s;
  - `migrate` i komendy CLI używają tego samego `DataSource`, a Flyway `connect-retries` ma 0 (`MigrateCommand.java:14-25`);
  - `pipeline-trigger` ponawia 000/502/503/504 przez 3 min, ale nie 500 (`trigger.sh:270-298`);
  - `db-backup` czeka 30 × `pg_isready` co 2 s (`backup.sh:209-215`).
- **IaC:**
  - bramka przepuszcza `postgres deploy.sleepApplication (null → true)` i wpisuje `postgres` do restartów (symulacja `gate.sh`);
  - ustawienie działa dopiero w nowym kontenerze, więc apply restartuje bazę;
  - `verify-apply.sh` przyjmuje stan `SLEEPING`;
  - apply robi CI: do PR env przy pushu, do produkcji przy merge'u (`ci.yml:415-417, 440`).

## Desired End State

- `.railway/railway.ts` deklaruje `sleepApplication: true` na węźle `db`. W PR env Postgres ma stan `SLEEPING`, gdy śpi API, i budzi się z nim.
- Każdy klient bazy ma zapas na budzenie co najmniej 2× większy od najdłuższego zmierzonego budzenia. Wynika on z samej mechaniki Railway (trzymane połączenie) albo z budżetu czekania z fazy 2. Wyjątek: przeglądarka przez Caddy (30 s) ma jawną akceptację zamiast budżetu. Dowód: `evidence/wake-measurements.md`.
- Test go/no-go w PR env przeszedł:
  - co najmniej 10 budzeń, w tym budzenia przez crony triggera i kopii po nocnym śnie przez 2 noce;
  - 0 nieudanych budzeń, każde budzenie bazy ≤ 60 s;
  - logowanie, przebieg, kopia z restore-check i podsumowanie nocy działają po budzeniu.

  Werdykt: `evidence/go-no-go.md`.
- Droga wyłączenia usypiania jest sprawdzona w PR env i opisana w runbooku.
- `deploy-plan.md` ma sekcję `postgres-sleep`: okno merge'a, przełączenie, obserwacja nocy, reguła „pierwsza awaria = wyłączamy” i sygnał `RECOVERY_FAILED`.
- Po merge'u, poza Progress, w issue: Postgres na produkcji śpi razem z API, kilka nocy przechodzi, a `railway.memory.byte_seconds` Postgresa wyraźnie spada.

### Key Discoveries:

- `railway` SDK 3.11: `DeployConfig.sleepApplication?: boolean | null`, `DatabaseNode` dziedziczy `deploy` (`node_modules/railway/dist/index-C3uk0ruc.d.ts:80-86, 198-206`). Wzorzec: `Object.assign(postgres(...), { deploy: {...} })` w `.railway/railway.ts:91-93`.
- Hikari `initializationFailTimeout` > 0 sprawia, że pierwsze `getConnection()` ponawia tworzenie puli aż do limitu. Ten sam `DataSource` obsługuje start API, `migrate` (Flyway bierze połączenia z niego) i komendy CLI, więc jedno ustawienie obejmuje trzech klientów (`application.properties`, `MigrateCommand.java:14-25`).
- `PipelineStartupRecovery` działa przed otwarciem portu (`:39-46`). Budżet czekania na starcie przesuwa więc otwarcie portu. Trigger ponawia przez 3 min tylko 502/503/504 i 000 bez połączenia. Każde żądanie ma `--max-time` = `TRIGGER_REQUEST_TIMEOUT` 60 s (`trigger.sh:35, :162`), a 000 po nawiązanym połączeniu kończy trigger od razu, bez ponowienia (`trigger.sh:276-279`). Jeśli proxy Railway trzyma połączenie, aż API otworzy port, zimny start API i budzenie bazy razem muszą zmieścić się w 60 s.
- `/api/health` nie dotyka bazy, więc healthcheck Railway przy wdrożeniu nie zależy od budzenia bazy.
- Narzędzia bazodanowe Railway (tunel UDP 4435) i `railway ssh` trzymają bazę przy życiu: od 2026-12-20 11:18 pakiet co 10 s (research, §3). Nie używać ich w czasie pomiarów usypiania.

## What We're NOT Doing

- Nowy kod błędu `database_unavailable` ani zmiany kontraktu API, `rules.json` czy SPA (decyzja: budżety czekania zamiast 503).
- Ponawianie 500 w `pipeline-trigger`. 500 może przyjść po zakolejkowaniu przebiegu, a budżet na starcie API i tak zamienia budzenie w 502.
- Zewnętrzna sonda zdrowia produkcji, bo budziłaby API i bazę. Sygnałem za dnia jest istniejący `RECOVERY_FAILED`.
- Zmiany `shared_buffers` i innych ustawień serwera Postgres (`ALTER SYSTEM` wyprowadza bazę z zakresu wsparcia Railway, #229).
- Retencja `raw_payloads` i ograniczenia JVM w API: osobne decyzje z #229.
- Usypianie cronów i weba: crony już działają tylko na żądanie, web już śpi.
- Kroki po merge'u w Progress (przełączenie i obserwacja produkcji). Trafiają do runbooka w `deploy-plan.md` i do komentarzy w issue (`lessons.md` „Implementacja, przegląd i archiwizacja na jednej gałęzi…”).

## Implementation Approach

Jedna gałąź `feature/postgres-sleep`, jeden PR i jedno issue `postgres-sleep: …` (zmiana spoza roadmapy) z odwołaniem do #229. Deklaracja trafia do PR env od pierwszego pusha, więc faza 1 mierzy budzenie bez zmian w kodzie. Faza 2 dodaje budżety czekania tylko dla klientów, którym pomiar wykazał za mały zapas. Faza 3 to próba generalna w PR env w rytmie produkcji (crony nocne) oraz ćwiczenie wyłączenia. Faza 4 to runbook produkcyjny i dokumentacja. Merge robi człowiek w oknie z runbooka i to on przełącza produkcję.

Przy wyniku no-go w fazie 3 deklarację usuwamy z gałęzi i wyłączamy usypianie w PR env drogą sprawdzoną w fazie 3. PR zostaje z budżetami czekania (nieszkodliwe) i dowodami albo jest zamykany, według decyzji właściciela.

## Critical Implementation Details

- **Kolejność i okno.** Każdy push na gałąź PR robi apply do PR env. Bazę PR env restartuje tylko push, którego plan ma zmianę Postgresa: pierwszy z deklaracją i pushe ćwiczenia wyłączenia. Kolejny plan bez zmiany Postgresa to dowód, że deklaracja nie jest stałym diffem (`lessons.md` „Nowy bucket w Railway IaC…”). Merge raz restartuje bazę produkcyjną. Merge więc tylko:
  - poza oknem 00:30–02:30 UTC;
  - bez przebiegu `RUNNING`;
  - z operatorem gotowym zrobić `railway redeploy -s postgres -e production -y` (2026-10-12 restart wisiał na „Mounting volume”).
- **Czysty pomiar.** W czasie pomiarów nie trzymać otwartej sesji `railway ssh` do Postgresa ani narzędzi bazodanowych Railway (MCP `audit-database`, `get-database-stats`, `describe-database`), bo ich tunel wysyła pakiet co 10 s i baza nie zaśnie. Stan i czasy czytać z RailQL (`logs`, `flows`, `metric railway.memory.byte_seconds`) i z `railway` CLI (status wdrożeń).

## Faza 1: usypianie w PR env i pomiar budzenia

### Overview

Deklarujemy usypianie bazy i przy pierwszym pushu sprawdzamy, co z tym robią CI i Railway. Potem mierzymy, jak baza w `europe-west4` zasypia i się budzi oraz jak każdy klient przeżywa jej budzenie bez zmian w kodzie.

### Changes Required:

#### 1. Deklaracja usypiania bazy

**File**: `.railway/railway.ts`

**Intent**: Włączyć usypianie Postgresa przez IaC tak, jak dla API i weba. Komentarz przy bazie przepisać: historia (2026-10-09, 2026-10-12), warunki bezpieczeństwa (budżety klientów, okno merge'a) i droga wyłączenia (uzupełniana w fazie 3).

**Contract**: `db` dostaje `deploy: { sleepApplication: true, limitOverride: POSTGRES_LIMITS }`. Komentarz w nagłówku pliku (linie 25–28) już nie mówi „Postgres … declare nothing”.

#### 2. Folder dowodów

**File**: `context/changes/postgres-sleep/evidence/wake-measurements.md`

**Intent**: Zapisać pomiary z PR env w formie, którą da się porównać z produkcją: plan IaC, przejście do `SLEEPING`, czasy budzenia i wynik każdego klienta.

**Contract**: Sekcje:
- plan PR env (ważność zmiany, restarty);
- usypianie (kiedy API i baza dostały `SLEEPING`, czy baza zasnęła pod żywą pulą lub w trakcie przebiegu);
- zachowanie połączenia do śpiącej bazy (trzymane, odrzucone, czas);
- zachowanie połączenia triggera do API, którego port otwiera się później niż ok. 10 s: 502 czy połączenie trzymane do otwarcia portu, oraz czas do odpowiedzi `POST /daily`;
- tabela budzeń (czas, wyzwalacz, pierwsze połączenie → `database system is ready to accept connections`, wynik klienta);
- tabela „klient → zapas dziś → najdłuższe budzenie → potrzebny budżet” dla wszystkich klientów z research §2:
  - start API, trigger, `migrate`, kopia;
  - `/api/ready` (`verify-apply` i monitor, 3 min) i `/api/deploy-safety` (`wait-safe`);
  - CLI operatora (ten sam budżet Hikari co `migrate`);
  - przeglądarka przez Caddy (30 s): dłuższe budzenie zaakceptowane jako 502 ze stanem błędu SPA (Performance Considerations), bez budżetu.

### Success Criteria:

#### Automated Verification:

- Bramka i testy narzędzi bez zmian zielone: `tools/deploy-gate/test.sh`.
- Job `railway-config` w PR env zielony, a plan zawiera dokładnie jedną zmianę Postgresa `deploy.sleepApplication (null → true)` z ważnością `safe`: `gh run view <run> --log | grep -E 'sleepApplication|severity'`.
- Żywa konfiguracja Postgresa w PR env ma usypianie: MCP `get-service-config` (lub `railway` CLI) pokazuje `sleepApplication: true`.
- Deklaracja nie jest stałym diffem: po apply kolejny plan PR env nie ma zmiany Postgresa (`railway config plan --detailed-exit-code` na PR env albo plan kolejnego pusha w logu `railway-config`), więc następny apply nie restartuje bazy.
- Postgres w PR env ma `SLEEPING` w ciągu 15 min po uśpieniu API i nie zasypia, gdy API jest obudzone (RailQL `metric railway.memory.byte_seconds` co 5 min dla obu usług w tych samych przedziałach), zapis w `evidence/wake-measurements.md`.
- Każdy klient obudził śpiącą bazę co najmniej raz, a wynik i czasy są w `evidence/wake-measurements.md`:
  - start API przez `curl <web>/api/ready` (200 albo czas do 200);
  - trigger z `TRIGGER_IN_ANY_ENVIRONMENT=true`, tokenem `PIPELINE_TRIGGER_TOKEN` na API (konfiguracja PR env z fazy 3 § 1) i jednorazowym harmonogramem, z zapisem, co widział, gdy port API otwierał się późno (502 albo trzymane połączenie) i ile czekał na `202`;
  - kopia z `BACKUP_IN_ANY_ENVIRONMENT=true`;
  - `migrate` przez redeploy API przy śpiącej bazie.
- Tabela zapasów w `evidence/wake-measurements.md` obejmuje wszystkich klientów z research §2 i wskazuje dla każdego, czy potrzebny jest budżet z fazy 2 (zapas < 2× najdłuższego budzenia), a dla przeglądarki jawną akceptację bez budżetu.

#### Manual Verification:

- Właściciel akceptuje wynik pomiaru i zakres fazy 2 (lista klientów, którzy dostaną budżet, albo „brak zmian”).

**Implementation Note**: Po zielonych kryteriach automatycznych zatrzymaj się na akceptację właściciela przed fazą 2.

---

## Faza 2: budżety czekania na budzenie bazy

### Overview

Dajemy zapas czekania tylko tym klientom, którym faza 1 wykazała zapas mniejszy niż 2× najdłuższe budzenie. Jeśli żaden go nie potrzebuje, faza kończy się zapisem w dowodach i wierszem 2.1 bez zmian w kodzie.

### Changes Required:

#### 1. Start API, `migrate` i CLI (jeśli potrzebne)

**File**: `szczur-radar-api/src/main/resources/application.properties`

**Intent**: Pierwsze połączenie z bazą ma czekać, aż baza się obudzi, zamiast zawieść po jednej próbie. Dzięki temu `PipelineStartupRecovery` nie wysyła alertów przy zwykłym zimnym starcie, a `migrate` nie zatrzymuje wdrożenia. `RECOVERY_FAILED` zaczyna wtedy oznaczać naprawdę nieudane budzenie, co jest sygnałem za dnia.

**Contract**: `spring.datasource.hikari.initialization-fail-timeout` ≥ 2× najdłuższego zmierzonego budzenia, z komentarzem: dlaczego i skąd liczba. Udane budzenie musi zmieścić się w żądaniu triggera: jeśli faza 1 pokazała, że proxy trzyma połączenie triggera do otwarcia portu API, to zimny start API + najdłuższe zmierzone budzenie < `TRIGGER_REQUEST_TIMEOUT` (60 s), z zapasem zapisanym w dowodach. Jeśli tego warunku nie da się spełnić, faza 2 wraca do właściciela z decyzją o zmianie triggera. Limit musi zostać poniżej:
- czasu, w którym `pipeline-trigger` czeka na API (`TRIGGER_WAKE_TIMEOUT` 3 min), gdy dostaje 502;
- `/api/ready` w `verify-apply` (3 min);
- pre-deploy timeoutu Railway;
- healthchecku wdrożenia API przy nieudanym budzeniu: 2 × budżet + 10 s < 300 s (domyślny `healthcheckTimeout` Railway, `railway.ts` go nie deklaruje).

Skąd ten wzór (HikariCP 7.0.2, pgjdbc 42.7.13):
- nieudana inicjalizacja zostawia pulę jako null, więc każde kolejne `getConnection()` czeka cały budżet od nowa (pod jednym `synchronized`);
- start API traci budżet dwa razy, bo `recover()` i `projectMissingFacts()` zawodzą osobno (`PipelineStartupRecovery.java:111-117, :144`);
- jedna próba może przekroczyć budżet o `connectTimeout` 10 s, bo pgjdbc ignoruje `loginTimeout` ustawiany przez Hikari.

Testy uruchamiane bez bazy dostają nadpisanie `spring.datasource.hikari.initialization-fail-timeout=1`, żeby nie czekały 2× budżet na kontekst i pełny budżet na każde `/api/ready`: `HealthIT.java:60-65`, `DeploySafetyIT.java:216-221`.

Jeśli pomiar pokaże, że Flyway nie korzysta z tego oczekiwania, dodać `spring.flyway.connect-retries` z odstępem w tym samym budżecie.

**File**: `szczur-radar-api/src/test/java/...` (nowy lub istniejący test konfiguracji `*Test`/`*IT`)

**Intent**: Zablokować zmianę testem: kontekst serwera z bazą dostępną dopiero po kilku sekundach startuje bez `RECOVERY_FAILED`, a `migrate` kończy się kodem 0.

**Contract**: Test integracyjny na Testcontainers z własnym kontenerem, osobno dla serwera i dla `migrate`:
- baza odrzuca połączenia przez kilka sekund przy starcie kontekstu, a potem jest dostępna. Na przykład proxy TCP w teście, które najpierw odrzuca, a potem przekazuje do kontenera. Przypadek ten sprawdza pętlę ponowień Hikari (`checkFailFast`). Samo `docker pause` sprawdza tylko jedną trzymaną próbę, bo jądro przyjmuje TCP;
- serwer: asercja, że recovery przeszło, a alertu nie było (`@MockitoBean OperatorAlertQueue`, wzorzec `InternalPipelineRunIT.java:157`);
- `migrate`: kontekst komendy wzorem `LinkCommandIT.java:206-211`, asercja kodu wyjścia 0. Dziś jest tylko mockowany `MigrateCommandTest`.

#### 2. Kopia zapasowa (jeśli potrzebne)

**File**: `tools/db-backup/backup.sh`, `tools/db-backup/test.sh`, `tools/db-backup/README.md`

**Intent**: Wydłużyć czekanie na bazę przed kopią do budżetu ≥ 2× najdłuższego budzenia, z czytelnym logiem, ile trwało.

**Contract**: Pętla `pg_isready` (`backup.sh:209-215`) ma budżet czasowy zamiast samej liczby prób, z jawnym `-t` na próbę. `test.sh` dostaje przypadek bazy, która startuje z opóźnieniem, i sprawdza, że kopia przechodzi. README opisuje budżet.

#### 3. Dokumentacja ustawień

**File**: `szczur-radar-api/README.md`

**Intent**: Opisać, dlaczego pierwsze połączenie czeka na bazę (usypianie Postgresa), żeby nikt tego nie skrócił.

**Contract**: Akapit przy ustawieniach bazy.

### Success Criteria:

#### Automated Verification:

- Zmiany fazy 2 odpowiadają tabeli zapasów z fazy 1 (każdy klient z zapasem < 2× ma budżet, innych nie zmieniono), zapis w `evidence/wake-measurements.md`.
- Testy backendu zielone: `cd szczur-radar-api && ./mvnw -B verify`.
- Test kopii zielony: `tools/db-backup/test.sh`, w tym przypadek bazy startującej z opóźnieniem (jeśli kopia dostała budżet).
- CI PR zielone, w tym `api-container-smoke` i `db-backup-test`: `gh pr checks <PR>`.
- W PR env redeploy API przy śpiącej bazie kończy się sukcesem `migrate` i zerem alertów `RECOVERY_FAILED`/`POST_FACTS_FAILED` (RailQL `logs{service=szczur-radar-api}`), zapis w dowodach.

**Implementation Note**: Faza bez zmian (żaden klient nie potrzebuje budżetu) zamyka się samym zapisem w dowodach i zielonym CI.

---

## Faza 3: test go/no-go w PR env i ćwiczenie wyłączenia

### Overview

Próba generalna w rytmie produkcji: dzienne budzenia i dwie noce z cronami. Potem sprawdzamy, jak naprawdę wyłącza się usypianie bazy. Na końcu werdykt go/no-go.

### Changes Required:

#### 1. Konfiguracja PR env na czas testu (ręcznie ustawiane zmienne, ignorowane przez IaC)

**Intent**: Uruchomić w PR env nocne crony, które normalnie działają tylko na produkcji, oraz konto admina do logowania. Zmienne cronów ustawiamy już w fazie 1, bo pomiar klientów uruchamia trigger i kopię.

**Contract**:
- `pipeline-trigger/TRIGGER_IN_ANY_ENVIRONMENT=true` i `db-backup/BACKUP_IN_ANY_ENVIRONMENT=true` (wzorce w `variables.ignore`);
- `szczur-radar-api/PIPELINE_TRIGGER_TOKEN` w PR env (`preserve()`, cron czyta go przez referencję): wartość z `openssl rand -hex 32` w zmiennej powłoki, ustawiona przez `railway variables … --stdin` i nigdy niewypisana; bez niej trigger kończy się `config_error`, a `/internal/**` daje 401;
- jednorazowe konto admina według `lessons.md` „W PR env agent sam zakłada jednorazowe konto admina…”;
- po teście zmienne usunąć.

#### 2. Ćwiczenie wyłączenia

**File**: `.railway/railway.ts` (tymczasowo), `context/changes/postgres-sleep/evidence/go-no-go.md`

**Intent**: Ustalić drogę, która naprawdę wyłącza usypianie bazy bez stałego diffu, bo z niej skorzysta runbook produkcyjny. Potem przywrócić deklarację.

**Contract**: Ćwiczymy kolejność awaryjną, czyli tę, której użyje produkcja. Wyłączenie w panelu działa od razu, a usunięcie deklaracji wymaga PR, merge'a i CI.
1. Przy wciąż zadeklarowanym `true` wyłączyć usypianie w panelu i zrobić redeploy Postgresa. Sprawdzić, że baza nie zasypia, i odczytać plan PR env. Oczekiwane `null → true` jest dowodem, że każdy apply przed usunięciem deklaracji włączy usypianie z powrotem i zrestartuje bazę.
2. Usunąć deklarację, push, a potem sprawdzić, że plan PR env nie ma zmiany Postgresa, a baza dalej nie zasypia.
3. Przywrócić deklarację i sprawdzić, że baza znów śpi.

Wynik to kroki runbooka z czasem przestoju bazy i zasadą „między panelem a merge'em PR usuwającego deklarację nie ma innych merge'ów”.

#### 3. Werdykt

**File**: `context/changes/postgres-sleep/evidence/go-no-go.md`

**Intent**: Jedna strona z wynikiem progu i dowodami, na której właściciel podejmuje decyzję o merge'u.

**Contract**:
- tabela budzeń (≥ 10, w tym crony z 2 nocy), z czasem budzenia bazy i wynikiem;
- spadek `railway.memory.byte_seconds` Postgresa w PR env (doba przed i po);
- droga wyłączenia;
- werdykt `go`/`no-go` z regułą: 0 nieudanych budzeń i każde ≤ 60 s.

### Success Criteria:

#### Automated Verification:

- Co najmniej 10 budzeń bazy w PR env, w tym budzenia przez `pipeline-trigger` (00:30) i `db-backup` (02:00) przez 2 noce. Każde budzenie bazy ≤ 60 s i 0 nieudanych (bez ręcznego redeployu Postgresa). Tabela w `evidence/go-no-go.md` z czasami z RailQL `logs`.
- Po budzeniu działają (dowody w `evidence/go-no-go.md`):
  - logowanie admina i lista postów przez `playwright-cli`;
  - `/api/ready` 200;
  - nocny przebieg zakończony (`succeeded`/`partial`) z podsumowaniem w logu crona (`summary:`);
  - kopia z udanym restore-check (log `db-backup`).
- Postgres w PR env nie zasnął w trakcie przebiegu (ciągłość `railway.memory.byte_seconds` w czasie przebiegu).
- Rozliczana pamięć Postgresa w PR env w dobie z usypianiem jest mniejsza niż w dobie bez niego (RailQL `metric railway.memory.byte_seconds{service=postgres} | to GiB.h`, `environmentId` PR env).
- Droga wyłączenia sprawdzona: po jej wykonaniu baza nie zasypia, a `railway config plan` PR env jest pusty. Po przywróceniu deklaracji baza znów śpi.
- Zmienne testowe usunięte z PR env (`railway variables` dla `pipeline-trigger`, `db-backup` i `PIPELINE_TRIGGER_TOKEN` na `szczur-radar-api`).

#### Manual Verification:

- Właściciel podejmuje decyzję go/no-go na podstawie `evidence/go-no-go.md`.

**Implementation Note**: Przy no-go: usuń deklarację z gałęzi i wyłącz usypianie w PR env sprawdzoną drogą. O dalszym losie PR decyduje właściciel. Faza 4 dokumentuje wtedy tylko wynik, bez runbooka przełączenia.

---

## Faza 4: runbook produkcyjny i dokumentacja

### Overview

Opisujemy przełączenie produkcji przez merge, obserwację po nim i wyłączenie, tak żeby operator miał wszystko w jednym miejscu. Do tego dokumentacja repozytorium.

### Changes Required:

#### 1. Runbook

**File**: `context/deployment/deploy-plan.md`

**Intent**: Sekcja `postgres-sleep` z linią Status prawdziwą także po merge'u („delivered by PR #N; production verification and closure in issue #M”).

**Contract**: Kroki:
- **przed merge'em:** okno poza 00:30–02:30 UTC, brak `RUNNING`, plan produkcji z jedną zmianą `postgres deploy.sleepApplication (null → true)`, operator gotowy;
- **merge i po nim:** `railway-config` zielony, Postgres `SUCCESS`, a potem `SLEEPING` po uśpieniu API, `/api/ready` 200, a przy zawieszonym „Mounting volume” od razu `railway redeploy -s postgres -e production -y`;
- **obserwacja przez kilka nocy:** cron triggera i kopii zielone, podsumowanie w ntfy, budzenia w logach, `railway.memory.byte_seconds` Postgresa przed i po (zapytanie RailQL);
- **reguła:** pierwsze budzenie, które wymagało ręcznego redeployu albo zepsuło noc lub kopię, oznacza wyłączenie drogą z fazy 3: od razu panel i redeploy Postgresa, potem PR usuwający deklarację jako następny merge do `main`, a do tego czasu żadnych innych merge'ów (każdy apply z deklaracją `true` włącza usypianie z powrotem i restartuje bazę);
- **sygnał za dnia:** `RECOVERY_FAILED` w ntfy, który oznacza nieudane budzenie, a odpowiedzią jest redeploy Postgresa i decyzja o wyłączeniu. Do czasu redeployu każde żądanie API do bazy czeka cały budżet (jeśli faza 2 go dodała): `/api/ready` odpowiada po budżecie, a przeglądarka dostaje 502 od Caddy po 30 s.

Sekcje F-01 i `first-assessed-wykop-feed` dostają odwołanie „Update: usypianie wróciło w postgres-sleep”.

#### 2. Dokumentacja repozytorium

**File**: `REPOSITORY_GUIDELINES.md` (sekcja Deployment), `.railway/railway.ts` (komentarz z fazy 1 uzupełniony o drogę wyłączenia), `context/foundation/lessons.md` (tylko jeśli faza 1–3 dały nową regułę, dopisywanie na końcu)

**Intent**: Następny agent ma wiedzieć, że baza śpi razem z API, jakie są budżety klientów i że sesja `railway ssh` albo narzędzia bazodanowe trzymają bazę przy życiu.

**Contract**: Jedno zdanie lub akapit w Deployment. Bez kopiowania runbooka.

### Success Criteria:

#### Automated Verification:

- Sekcja `postgres-sleep` w `deploy-plan.md` istnieje z linią Status w formie „delivered by PR #…; … issue #…” i krokami przed merge'em, po nim, obserwacji i wyłączenia: `grep -n 'postgres-sleep' context/deployment/deploy-plan.md`.
- `REPOSITORY_GUIDELINES.md` i komentarz w `.railway/railway.ts` opisują usypianie bazy i drogę wyłączenia: `grep -n -i 'sleepApplication' .railway/railway.ts REPOSITORY_GUIDELINES.md`.
- CI PR zielone, PR env zweryfikowany: `gh pr checks <PR>`.
- Issue zmiany ma komentarz z wynikiem go/no-go i linkiem do `evidence/go-no-go.md`, a PR body ma `Refs #<issue>` i `Refs #229`: `gh issue view <issue> --comments`, `gh pr view <PR> --json body`.

#### Manual Verification:

- Właściciel akceptuje runbook i wybiera okno merge'a (merge robi tylko człowiek).

---

## Testing Strategy

### Unit Tests:

- Brak nowej logiki domenowej. Testy dotyczą konfiguracji i skryptów.

### Integration Tests:

- (Jeśli faza 2 dodaje budżet API) Kontekst serwera i `migrate` przy bazie dostępnej z opóźnieniem: start bez alertu `RECOVERY_FAILED`, `migrate` z kodem 0.
- (Jeśli faza 2 dodaje budżet kopii) `tools/db-backup/test.sh` z bazą startującą z opóźnieniem.
- Bramka: istniejące `tools/deploy-gate/test.sh`. Fixture dla `deploy.sleepApplication` na bazie tylko wtedy, gdy plan PR env pokaże inną ważność niż `safe` albo inny kształt niż symulacja z researchu.

### Manual Testing Steps:

1. Wszystkie kontrole w PR env wykonuje agent (RailQL, `railway` CLI, `playwright-cli`, crony). Człowiek decyduje: akceptuje pomiar (faza 1), wydaje werdykt go/no-go (faza 3) i wybiera okno merge'a (faza 4).
2. Po merge'u operator i agent przechodzą runbook `deploy-plan.md` § postgres-sleep, a wyniki trafiają do issue (poza Progress).

## Performance Considerations

- Pierwsze zapytanie po uśpieniu obu usług trwa dłużej (dziś ok. 10 s dla API, do tego budzenie bazy). Caddy ponawia połączenie z API do 30 s. Przy budżecie czekania na starcie port API otwiera się po budzeniu bazy, więc dłuższe budzenie może dać przeglądarce 502 po 30 s. Akceptowane, bo SPA ma ponowienie stanem błędu.
- Każde budzenie bazy zaczyna się od zimnej pamięci podręcznej, więc pierwsze zapytania czytają z dysku. Przy bazie 172 MB to sekundy, nie minuty.

## Migration Notes

- Brak migracji danych. Usypianie zatrzymuje kontener, a dane zostają na wolumenie.
- Przełączenie produkcji to restart Postgresa przy merge'u (apply IaC). Wycofanie to droga z fazy 3 (restart bazy).

## References

- Research: `context/changes/postgres-sleep/research.md`
- Issue z pomiarami kosztu: #229 (komentarze z 2026-12-20)
- Incydenty: `context/deployment/deploy-plan.md:229-231` (2026-10-09), `:278, :414-416` (2026-10-11/12)
- Lekcje: `context/foundation/lessons.md` (stałe diffy w `railway.ts`, kroki po merge'u poza Progress, weryfikacja agent-first, jednorazowe konto admina w PR env)
- Wzorzec deklaracji: `.railway/railway.ts:91-93`; bramka `tools/deploy-gate/gate.jq:19-109`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Usypianie w PR env i pomiar budzenia

#### Automated

- [x] 1.1 Bramka i testy narzędzi bez zmian zielone (`tools/deploy-gate/test.sh`)
- [ ] 1.2 Plan PR env: jedna zmiana `postgres deploy.sleepApplication (null → true)` `safe`, `railway-config` zielony
- [ ] 1.3 Żywa konfiguracja Postgresa w PR env ma `sleepApplication: true`
- [ ] 1.4 Kolejny plan PR env po apply nie ma zmiany Postgresa (brak stałego diffu)
- [ ] 1.5 Postgres w PR env śpi razem z API i nie zasypia przy obudzonym API (dowody w `evidence/wake-measurements.md`)
- [ ] 1.6 Każdy klient (start API, trigger, kopia, `migrate`) obudził śpiącą bazę; czasy i wyniki w dowodach
- [ ] 1.7 Tabela zapasów klientów wskazuje zakres fazy 2

#### Manual

- [ ] 1.8 Właściciel akceptuje pomiar i zakres fazy 2

### Phase 2: Budżety czekania na budzenie bazy

#### Automated

- [ ] 2.1 Zmiany fazy 2 odpowiadają tabeli zapasów z fazy 1
- [ ] 2.2 Testy backendu zielone (`./mvnw -B verify`)
- [ ] 2.3 Test kopii zielony, z bazą startującą z opóźnieniem (jeśli kopia dostała budżet)
- [ ] 2.4 CI PR zielone (`gh pr checks`)
- [ ] 2.5 Redeploy API przy śpiącej bazie: `migrate` przechodzi, zero alertów `RECOVERY_FAILED`/`POST_FACTS_FAILED`

### Phase 3: Test go/no-go w PR env i ćwiczenie wyłączenia

#### Automated

- [ ] 3.1 ≥ 10 budzeń bazy, w tym crony z 2 nocy, każde ≤ 60 s, 0 nieudanych
- [ ] 3.2 Po budzeniu działają logowanie, `/api/ready`, nocny przebieg z podsumowaniem i kopia z restore-check
- [ ] 3.3 Postgres nie zasnął w trakcie przebiegu
- [ ] 3.4 Rozliczana pamięć Postgresa w PR env spadła po włączeniu usypiania
- [ ] 3.5 Droga wyłączenia sprawdzona, a po przywróceniu deklaracji baza znów śpi
- [ ] 3.6 Zmienne testowe usunięte z PR env

#### Manual

- [ ] 3.7 Właściciel podejmuje decyzję go/no-go

### Phase 4: Runbook produkcyjny i dokumentacja

#### Automated

- [ ] 4.1 Sekcja `postgres-sleep` w `deploy-plan.md` z linią Status i krokami przełączenia, obserwacji i wyłączenia
- [ ] 4.2 `REPOSITORY_GUIDELINES.md` i komentarz w `.railway/railway.ts` opisują usypianie bazy i drogę wyłączenia
- [ ] 4.3 CI PR zielone, PR env zweryfikowany
- [ ] 4.4 Issue zmiany ma wynik go/no-go, a PR body odwołania do issue i #229

#### Manual

- [ ] 4.5 Właściciel akceptuje runbook i wybiera okno merge'a
