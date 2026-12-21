# Pomiar budzenia Postgresa w PR env

Cel: zmierzyć, jak Postgres w `europe-west4` zasypia i budzi się razem z API po zadeklarowaniu `sleepApplication: true` (faza 1 planu `postgres-sleep`), oraz jak każdy klient bazy przeżywa budzenie bez zmian w kodzie. Wynik wyznacza zakres fazy 2 (budżety czekania) i ma dać się porównać z produkcją.

- Środowisko: PR env `szczur-radar-pr-<N>` (gałąź `feature/postgres-sleep`).
- Data rozpoczęcia: 2026-12-21.
- Zasada czystego pomiaru: w czasie pomiarów bez sesji `railway ssh` do Postgresa i bez narzędzi bazodanowych Railway (MCP `audit-database`, `get-database-stats`, `describe-database`), bo ich tunel trzyma bazę przy życiu. Stan i czasy tylko z RailQL (`logs`, `flows`, `metric railway.memory.byte_seconds`) i z `railway` CLI.

## Plan PR env

_Do uzupełnienia pomiarem w PR env._

- Zmiana Postgresa w planie (oczekiwane: dokładnie jedna, `deploy.sleepApplication (null → true)`): –
- Ważność nadana przez CLI (oczekiwane: `safe`): –
- Restarty według bramki (`restarts:`): –
- Żywa konfiguracja Postgresa po apply (`sleepApplication`): –
- Plan kolejnego pusha / `railway config plan --detailed-exit-code` po apply (oczekiwane: brak zmiany Postgresa): –

## Usypianie

_Do uzupełnienia pomiarem w PR env._

- Kiedy API dostało `SLEEPING`: –
- Kiedy Postgres dostał `SLEEPING` (oczekiwane: ≤ 15 min po API): –
- Czy baza zasnęła pod żywą pulą Hikari (API obudzone): –
- Czy baza zasnęła w trakcie przebiegu: –
- Przedziały 5-minutowe `railway.memory.byte_seconds` obu usług (zapytanie i wynik): –

## Połączenie do śpiącej bazy

_Do uzupełnienia pomiarem w PR env._

- Zachowanie połączenia TCP do uśpionego Postgresa (trzymane przez proxy do otwarcia portu / odrzucone / bez odpowiedzi): –
- Czas od pierwszego połączenia do odpowiedzi bazy: –

## Połączenie triggera do API z późno otwieranym portem

_Do uzupełnienia pomiarem w PR env._

- Co widzi `pipeline-trigger`, gdy port API otwiera się później niż ok. 10 s (502 / połączenie trzymane do otwarcia portu): –
- Czas do odpowiedzi `POST /internal/pipeline-runs/daily` (`202`): –
- Czy zmieścił się w `TRIGGER_REQUEST_TIMEOUT` (60 s): –

## Budzenia

_Do uzupełnienia pomiarem w PR env._

| Czas (UTC) | Wyzwalacz | Pierwsze połączenie → `database system is ready to accept connections` | Wynik klienta |
|---|---|---|---|
| – | start API (`curl <web>/api/ready`) | – | – |
| – | `pipeline-trigger` (`POST /daily`) | – | – |
| – | `db-backup` (`pg_isready`, potem `pg_dump`) | – | – |
| – | `migrate` (redeploy API przy śpiącej bazie) | – | – |

## Zapasy klientów

_Do uzupełnienia pomiarem w PR env._

Kolumna „Jak czeka dziś” według kodu na gałęzi (research §2, sprawdzone w plikach źródłowych 2026-12-21). Kolumna „Zapas ≥ 2×?” porównuje ten zapas z najdłuższym zmierzonym budzeniem; „nie” oznacza budżet w fazie 2.

| Klient | Jak czeka dziś (zapas) | Najdłuższe budzenie | Zapas ≥ 2×? | Potrzebny budżet (faza 2) |
|---|---|---|---|---|
| Start API (`PipelineStartupRecovery`: recovery, potem fakty) | 1 próba każda, przed otwarciem portu; Hikari `initializationFailTimeout` 1 ms (domyślne, `application.properties` nie nadpisuje), pgjdbc `connectTimeout` 10 s; błąd → alerty `RECOVERY_FAILED` i `POST_FACTS_FAILED` | – | – | – |
| `pipeline-trigger` (`POST /daily`) | `--connect-timeout 10`, `--max-time` = `TRIGGER_REQUEST_TIMEOUT` 60 s na żądanie; ponawia 000 bez połączenia, 502, 503, 504 przez `TRIGGER_WAKE_TIMEOUT` 3 min; 000 po nawiązanym połączeniu i 500 kończą od razu (`trigger.sh`) | – | – | – |
| `migrate` (pre-deploy) | Flyway `connect-retries` 0 (domyślne, nienadpisane), to samo `DataSource` co serwer (Hikari 1 ms, `connectTimeout` 10 s): 1 próba | – | – | – |
| `db-backup` (02:00) | 30 × `pg_isready` co 2 s (`backup.sh`), ok. 60–145 s; potem `psql`/`pg_dump` w ramach `BACKUP_TIMEOUT` 2 h | – | – | – |
| `/api/ready` (`verify-apply.sh` i monitor po wdrożeniu) | `SELECT 1`, 503 przy błędzie; ponawiane przez `DEPLOY_GUARD_WAKE_TIMEOUT` 3 min (`verify-apply.sh`, `ci.yml`), monitor 3 min | – | – | – |
| `/api/deploy-safety` (`wait-safe.sh`) | brak połączenia lub 5xx ponawiane przez `DEPLOY_GUARD_WAKE_TIMEOUT` 3 min, potem przepuszcza z ostrzeżeniem | – | – | – |
| CLI operatora (`create-user`, `reset-password` itd.) | jak `migrate`: to samo `DataSource`, 1 próba (ten sam budżet Hikari co `migrate`) | – | – | – |
| Przeglądarka przez Caddy | Caddy ponawia połączenie z API do 30 s (`lb_try_duration 30s`, `Caddyfile`); błąd bazy w API → 500 | – | – | bez budżetu: dłuższe budzenie zaakceptowane jako 502 ze stanem błędu SPA (plan, Performance Considerations) |
