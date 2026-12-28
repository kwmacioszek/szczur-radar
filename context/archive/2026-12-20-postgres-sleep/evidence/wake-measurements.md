# Pomiar budzenia Postgresa w PR env

> **Decyzja właściciela (2026-12-28): no-go.** Zmiana zamknięta po fazie 1. Uzasadnienie w `change.md` (Notes).

Cel: zmierzyć, jak Postgres w `europe-west4` zasypia i budzi się razem z API po zadeklarowaniu `sleepApplication: true` (faza 1 planu `postgres-sleep`), oraz jak każdy klient bazy przeżywa budzenie bez zmian w kodzie. Wynik wyznacza zakres fazy 2 (budżety czekania) i ma dać się porównać z produkcją.

- Środowisko: PR env `szczur-radar-pr-<N>` (gałąź `feature/postgres-sleep`).
- Data rozpoczęcia: 2026-12-21.
- Zasada czystego pomiaru: w czasie pomiarów bez sesji `railway ssh` do Postgresa i bez narzędzi bazodanowych Railway (MCP `audit-database`, `get-database-stats`, `describe-database`), bo ich tunel trzyma bazę przy życiu. Stan i czasy tylko z RailQL (`logs`, `flows`, `metric railway.memory.byte_seconds`) i z `railway` CLI.

## Plan PR env

PR env `szczur-radar-pr-231` (PR #231, issue #230), commit `2904c63f`, CI run 50919545975 (2026-12-21 23:07 UTC).

- Zmiana Postgresa w planie (oczekiwane: dokładnie jedna, `deploy.sleepApplication (null → true)`): jedna, `~ Update postgres deploy.sleepApplication`; bramka: `deploy gate: 1 change(s) allowed; restarts: postgres`.
- Ważność nadana przez CLI (oczekiwane: `safe`): bramka ją przepuściła (odrzuca każdą inną niż dozwolona); log joba nie wypisuje samej ważności.
- Restarty według bramki (`restarts:`): `postgres`.
- Apply: krok „Apply to szczur-radar-pr-231” zielony. Krok „Check after the apply” czerwony: `/api/ready` przez 3 min dawał 404, bo w PR env nie ma żadnego wdrożenia (niżej).
- Żywa konfiguracja Postgresa po apply (`sleepApplication`): `true` (MCP `describe-service`, 2026-12-22).
- Plan kolejnego pusha / `railway config plan --detailed-exit-code` po apply (oczekiwane: brak zmiany Postgresa): `railway config plan --environment szczur-radar-pr-231 --detailed-exit-code` → kod 0, pusta lista zmian. `true` Railway zapisuje jako `true`, więc deklaracja nie jest stałym diffem (inaczej niż `false` w 2026-10-12).

### PR env bez wdrożeń

PR zmienia tylko `.railway/` i `context/`, czyli żaden obserwowany katalog usług. Według `deploy-plan.md` („PR env of a PR that touches no service directory”) taki PR env nie dostaje żadnego wdrożenia. Potwierdzone 2026-12-22 (MCP `environment-status`):
- wszystkie 5 usług jest `offline` bez wdrożeń;
- Postgres ma `latestDeployment: null` i `volumes: []`.

Bez działającej bazy i API nie da się zmierzyć usypiania ani budzenia. MCP `redeploy` nie daje pierwszego wdrożenia usłudze z obrazem bez repozytorium GitHub (Postgres).

### Push do katalogu usługi (2026-12-28)

Decyzja właściciela (opcja A): akapit o usypianiu bazy z fazy 2 § 3 (`szczur-radar-api/README.md`) wypchnięty wcześniej, commit `7bf6b8d6`, CI run 52253810355.

- Railway wdrożył w PR env Postgresa z wolumenem (08:08:36 UTC, `hasVolume: true`) oraz API i web (po CI, `checkSuites`). Crony nadal `offline` (ich katalogi bez zmian).
- Crony wdrożone ręcznie: `railway redeploy --from-source -s pipeline-trigger|db-backup -e szczur-radar-pr-231` (08:14 UTC, oba `SUCCESS`). Redeploy bez `--from-source` nie działa bez pierwszego wdrożenia.
- `railway-config`: zielony. Plan `0 change(s) allowed; restarts: none`, bo `null → true` przeszło już w runie 50919545975. Drugi dowód, że deklaracja nie jest stałym diffem.
- `/api/ready` przez web: 200 o 08:15:56 UTC.
- Zmienne PR env na pomiar (faza 3 § 1, ustawione 2026-12-28 08:17 UTC z `--skip-deploys`):
  - `pipeline-trigger/TRIGGER_IN_ANY_ENVIRONMENT=true`;
  - `db-backup/BACKUP_IN_ANY_ENVIRONMENT=true`;
  - `szczur-radar-api/PIPELINE_TRIGGER_TOKEN` z `openssl rand -hex 32` przez `--stdin`, niewypisany.
  
  Crony przewdrożone, żeby je wczytały. `IAC_SOURCE_BRANCH=feature/postgres-sleep railway config plan --environment szczur-radar-pr-231 --detailed-exit-code` → 0: ręczne zmienne nie dają diffu.

## Usypianie

**Wynik wiersza 1.5: niespełniony.** Baza śpi razem z API (zasypia 3–5 min po uśpieniu API), ale **zasypia też przy obudzonym API**, co ok. 5 min od ostatniego budzenia: 08:16:39, 08:21:43, 08:53, 09:03:30, 09:08:36. Ruch API → Postgres w sieci prywatnej (pula Hikari, sprzątanie sesji co minutę) nie podtrzymuje bazy. Przy obudzonym API sprzątanie sesji budzi bazę w ciągu ≤ 60 s. Przy śpiącym API baza czeka na pierwszego klienta: 10 min po budzeniu przez kopię (08:27 → 08:37). Szczegóły niżej.

### Pierwsze uśpienie: baza zasnęła pod żywą pulą (2026-12-28)

Oś czasu z RailQL `logs{service=postgres OR service=szczur-radar-api}` (UTC):

| Czas | Zdarzenie |
|---|---|
| 08:08:36 | Postgres startuje w PR env (pierwsze wdrożenie, `ready to accept connections`) |
| 08:15:33 | API startuje: `HikariPool-1 - Start completed`, pula 10 połączeń do bazy |
| 08:15:56 | `/api/ready` 200 (ostatnie żądanie z zewnątrz) |
| 08:16:41 | Postgres `Stopping Container`; `fast shutdown`; 10 połączeń API zamkniętych (`terminating connection due to administrator command`) |
| 08:16:5x | `railway service status`: Postgres `SLEEPING`, API `SUCCESS` (obudzone) |
| 08:17:00.018–.042 | API, wątek `spring-session-1` (sprzątanie sesji co minutę): Hikari `Failed to validate connection … (This connection has been closed.)` × 10 |
| 08:17:00.859 | Postgres `Starting Container` (budzi go nowe połączenie Hikari) |
| 08:17:01.115 | Postgres `database system is ready to accept connections` |
| 08:17:01.122 | jedno połączenie odrzucone: `FATAL: the database system is starting up` |

Kolejne cykle przy wciąż obudzonym API (`railway service status` co 15 s, logi RailQL):

| Uśpienie bazy (`fast shutdown`) | Od poprzedniego budzenia | Budzenie (`Starting Container` → `ready`) | Kto obudził | Odrzucone przy starcie |
|---|---|---|---|---|
| 08:16:39 | 8 min po starcie wdrożenia | 08:17:00.859 → 08:17:01.115 | `spring-session-1` 08:17:00, 10 × martwe połączenie | 1 × `starting up` |
| 08:21:43 | 4 min 42 s | 08:22:00.972 → 08:22:01.085 | `spring-session-1` 08:22:00, 10 × martwe połączenie | 1 × `starting up` |
| 08:26:55 (API śpi od 08:24) | 4 min 54 s | 08:27:12.968 → 08:27:13.214 | `db-backup` (MCP `run-cron` 08:27:1x) | – |

API zasnęło o 08:24:00, ok. 8 min po ostatnim żądaniu z zewnątrz (08:15:56). Baza zasnęła ok. 3 min później w tym samym rytmie ok. 5 min od ostatniego budzenia.

Wnioski z pierwszego uśpienia:
- **Baza zasnęła, chociaż API było obudzone i trzymało pulę.** Według planu (wiersz 1.5) to nie powinno się zdarzyć. Ruch prywatny API → Postgres o 08:15:33–08:15:56 nie odsunął uśpienia: baza zasnęła ok. 8 min po starcie, 45 s po ostatnim zapytaniu.
- Budzenie trwa krótko: ok. 0,26 s od startu kontenera do gotowości, ok. 1,1 s od pierwszej próby połączenia (08:17:00.04) do gotowości.
- Wszystkie połączenia w puli są po uśpieniu martwe. Hikari wykrywa to przy walidacji i otwiera nowe. Połączenie w trakcie startu bazy może dostać `FATAL: the database system is starting up`.

- Kiedy API dostało `SLEEPING`: –
- Kiedy Postgres dostał `SLEEPING` (oczekiwane: ≤ 15 min po API): –
- Czy baza zasnęła pod żywą pulą Hikari (API obudzone): –
- Czy baza zasnęła w trakcie przebiegu: –
- Przedziały 5-minutowe `railway.memory.byte_seconds` obu usług (zapytanie i wynik): –

## Połączenie do śpiącej bazy

- Zachowanie połączenia TCP do uśpionego Postgresa: **nie jest trzymane**. Pierwsza próba budzi bazę, ale sama kończy się błędem po ok. 1–2 s. Zaobserwowane dwa objawy:
  - `FATAL: the database system is starting up` (SQL State 57P03): 08:17:01, 08:22:01, 08:37:59, 08:48:53;
  - `Connection to postgres.railway.internal:5432 refused`: 09:00:55.
  
  Każde budzenie odrzuciło dokładnie jedno połączenie. Kopia (`pg_isready`) trafiła na gotową bazę bez widocznego odrzucenia.
- Czas od pierwszego połączenia do gotowości bazy (`ready to accept connections`): 0,7–1,2 s w 6 budzeniach. Od `Starting Container` do `ready`: 0,1–0,3 s. **Najdłuższe zmierzone budzenie: ok. 1,2 s.**
- Wniosek: przy śpiącej bazie klient z jedną próbą prawie na pewno zawodzi, bo jego pierwsza próba to właśnie ta, która budzi. Rozmiar budżetu ma tu mniejsze znaczenie niż samo ponowienie. Wystarczy druga próba po ok. 1–2 s.

## Połączenie triggera do API z późno otwieranym portem

_Do uzupełnienia pomiarem w PR env._

- Co widzi `pipeline-trigger`, gdy port API otwiera się później niż ok. 10 s (502 / połączenie trzymane do otwarcia portu): ani 502, ani trzymane połączenie. Sieć prywatna budzi API, ale od razu odrzuca połączenie: `curl: (7) Failed to connect to szczur-radar-api.railway.internal:8000 after 1224 ms`. Trigger ponawia (kod 000) do `TRIGGER_WAKE_TIMEOUT` 3 min (08:37:43 → odpowiedź 08:38:01).
- Czas do odpowiedzi `POST /internal/pipeline-runs/daily` (`202`): 16 s od startu triggera (09:00:42 → 09:00:58), w tym 15 s czekania na port API. Za pierwszym razem 18 s (odpowiedź 401, bez tokenu na wdrożeniu API).
- Czy zmieścił się w `TRIGGER_REQUEST_TIMEOUT` (60 s): tak, ale ten limit nie gra roli, bo połączenie nie jest trzymane. Każda próba kończy się po ok. 1 s odmową, a całość mieści się w `TRIGGER_WAKE_TIMEOUT` (3 min) z dużym zapasem.

## Budzenia

_Do uzupełnienia pomiarem w PR env._

| Czas (UTC) | Wyzwalacz | Pierwsze połączenie → `database system is ready to accept connections` | Wynik klienta |
|---|---|---|---|
| 08:37:43 | `pipeline-trigger` (`POST /daily`; MCP `run-cron`; API i baza śpią). Budzi API, a start API budzi bazę, więc to też pomiar startu API | API `Starting Container` 08:37:45.310 → Hikari `Starting…` 08:37:58.357 (pierwsze połączenie) → baza `Starting Container` 08:37:59.727 → `ready` 08:37:59.461 (zegar bazy) → drugie `Starting…` 08:38:00.675 → `Start completed` 08:38:00.895 → port API 08:38:01.091. Pierwsze połączenie → gotowość bazy ok. 1,1 s | **start API:** pierwsze połączenie (`SQLErrorCodesFactory`, odczyt nazwy bazy) dostało `FATAL: the database system is starting up` → `WARN Error while extracting database name`; kolejne `getConnection` utworzyło pulę od nowa i przeszło. Bez `RECOVERY_FAILED`/`POST_FACTS_FAILED`. To był traf: ten sam błąd w `recover()` dałby alert. **trigger:** port API zamknięty → `curl: (7) Failed to connect … after 1224 ms` (proxy nie trzyma połączenia), ponowienie, odpowiedź 08:38:01 (ok. 18 s, budżet 3 min). Odpowiedź `401 not_authenticated`: wdrożenie API sprzed ustawienia `PIPELINE_TRIGGER_TOKEN` (zmienna z `--skip-deploys`), do powtórzenia po redeployu API |
| 09:00:42 | `pipeline-trigger` (powtórka z tokenem; MCP `run-cron` 08:58:2x, kontener wystartował dopiero 09:00:42; API i baza śpią) | API `Starting Container` 09:00:43.574 → Hikari `Starting…` 09:00:53.830 (pierwsze połączenie) → baza `ready` 09:00:55.047 → drugie `Starting…` 09:00:55.956 → `Start completed` 09:00:56.261 → port 09:00:56.411. Pierwsze połączenie → gotowość ok. 1,2 s | **start API:** pierwsze połączenie (`SQLErrorCodesFactory`) dostało `Connection to postgres.railway.internal:5432 refused` (inny objaw niż za pierwszym razem: port bazy jeszcze zamknięty); drugie przeszło, bez `RECOVERY_FAILED`. **trigger:** `curl: (7) … after 1043 ms`, ponowienie, `the API answers (after 15s)`, `started: range 020d5ccf…` (09:00:58), przebieg zakończony (`NIGHT_SUMMARY` 09:01:58) |
| 09:13:46 | start API (`curl <web>/api/ready`, API i baza śpią) | API `Starting Container` 09:13:48.385 → Hikari `Starting…` 09:13:57.277 (pierwsze połączenie) → baza `Starting Container` 09:13:58.182 → drugie `Starting…` 09:13:59.575 → `Start completed` 09:13:59.747 → port 09:13:59.894 | **start API:** trzeci raz z rzędu pierwsze połączenie odrzucone (`FATAL: the database system is starting up`, w `SQLErrorCodesFactory`), drugie przeszło. **przeglądarka/curl:** jedno żądanie, Caddy trzymał je do otwarcia portu: `200` po 14,3 s |
| 08:27:12 | `db-backup` (`pg_isready`, potem `pg_dump`); MCP `run-cron`, API śpi | kontener kopii 08:27:12.470 → baza `Starting Container` 08:27:12.968 → `ready` 08:27:13.214 (0,74 s) | połączenie udane, bez ponowień w logu; kopia odmówiła dalej: `FAILED: posts is empty: refusing to back up an empty database` (08:27:15, pusta baza PR env, straż `backup.sh`, nie budzenie) |
| 08:48:27 | `migrate` (`railway redeploy -s szczur-radar-api` przy śpiącym API i bazie) | wdrożenie `8d5f9f4f` → baza `ready` 08:48:53.561 → `migrate` dostał `FATAL: the database system is starting up` 08:48:53.897 (SQL State 57P03) | **porażka:** `migrate failed: … flywayInitializer … Unable to obtain connection from database: FATAL: the database system is starting up`, `Application run failed`; wdrożenie `FAILED`, zostało poprzednie wdrożenie API. Jedna próba (Hikari 1 ms, Flyway `connect-retries` 0) nie przetrwa budzenia |
| 08:49:20 | `migrate` przy obudzonej bazie (kontrola) | – | wdrożenie `659ccf1c` `SUCCESS` 08:50:16 (API dostało `PIPELINE_TRIGGER_TOKEN`) |

## Zapasy klientów

Kolumna „Jak czeka dziś” według kodu na gałęzi (research §2, sprawdzone w plikach źródłowych 2026-12-21). Kolumna „Zapas ≥ 2×?” porównuje ten zapas z najdłuższym zmierzonym budzeniem; „nie” oznacza budżet w fazie 2.

| Klient | Jak czeka dziś (zapas) | Najdłuższe budzenie | Zapas ≥ 2×? | Potrzebny budżet (faza 2) |
|---|---|---|---|---|
| Start API (`PipelineStartupRecovery`: recovery, potem fakty) | 1 próba każda, przed otwarciem portu; Hikari `initializationFailTimeout` 1 ms (domyślne, `application.properties` nie nadpisuje), pgjdbc `connectTimeout` 10 s; błąd → alerty `RECOVERY_FAILED` i `POST_FACTS_FAILED` | 1,2 s | **nie** (1 próba; 2 × pierwsze połączenie startu odrzucone, na szczęście w `SQLErrorCodesFactory`, nie w `recover()`) | **tak**: `initialization-fail-timeout` ≥ 2× budzenia (np. 10–30 s) |
| `pipeline-trigger` (`POST /daily`) | `--connect-timeout 10`, `--max-time` = `TRIGGER_REQUEST_TIMEOUT` 60 s na żądanie; ponawia 000 bez połączenia, 502, 503, 504 przez `TRIGGER_WAKE_TIMEOUT` 3 min; 000 po nawiązanym połączeniu i 500 kończą od razu (`trigger.sh`) | 15–16 s do odpowiedzi (start API + budzenie bazy) | tak (3 min) | nie. Pod warunkiem budżetu startu API; bez niego `RECOVERY_FAILED` nie zatrzymuje startu, port i tak się otwiera |
| `migrate` (pre-deploy) | Flyway `connect-retries` 0 (domyślne, nienadpisane), to samo `DataSource` co serwer (Hikari 1 ms, `connectTimeout` 10 s): 1 próba | 1,2 s | **nie**: redeploy przy śpiącej bazie `FAILED` (57P03, 08:48) | **tak**: ten sam budżet Hikari; jeśli Flyway go nie używa, `spring.flyway.connect-retries` |
| `db-backup` (02:00) | 30 × `pg_isready` co 2 s (`backup.sh`), ok. 60–145 s; potem `psql`/`pg_dump` w ramach `BACKUP_TIMEOUT` 2 h | 0,74 s | tak (≥ 60 s) | nie |
| `/api/ready` (`verify-apply.sh` i monitor po wdrożeniu) | `SELECT 1`, 503 przy błędzie; ponawiane przez `DEPLOY_GUARD_WAKE_TIMEOUT` 3 min (`verify-apply.sh`, `ci.yml`), monitor 3 min | 1,2 s (+ start API ok. 15 s) | tak (3 min) | nie |
| `/api/deploy-safety` (`wait-safe.sh`) | brak połączenia lub 5xx ponawiane przez `DEPLOY_GUARD_WAKE_TIMEOUT` 3 min, potem przepuszcza z ostrzeżeniem | 1,2 s (+ start API) | tak (3 min) | nie |
| CLI operatora (`create-user`, `reset-password` itd.) | jak `migrate`: to samo `DataSource`, 1 próba (ten sam budżet Hikari co `migrate`) | 1,2 s | **nie** (jak `migrate`; niezmierzone osobno) | **tak**: ten sam budżet Hikari co `migrate` |
| Przeglądarka przez Caddy | Caddy ponawia połączenie z API do 30 s (`lb_try_duration 30s`, `Caddyfile`); błąd bazy w API → 500 | 14,3 s do `200` (start API + budzenie bazy) | tak (30 s) | bez budżetu: dłuższe budzenie zaakceptowane jako 502 ze stanem błędu SPA (plan, Performance Considerations). Żądania do obudzonego API przy śpiącej bazie idą przez zainicjowaną pulę: Hikari odrzuca martwe połączenia i czeka na nowe do `connectionTimeout` (30 s); w cyklach 08:17 i 08:22 sprzątanie sesji przeszło bez błędu |
