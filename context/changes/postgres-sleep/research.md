---
date: 2026-12-20T12:32:59+01:00
researcher: Claude (Opus 5.5)
git_commit: 78fa566ea23df70e6af02ff5839f5bb26b284d82
branch: feature/postgres-sleep
repository: szczur-radar
topic: "Usypianie produkcyjnego Postgresa razem z API (koszt pamięci, #229)"
tags: [research, railway, serverless, postgres, iac, deploy-gate, db-backup, pipeline-trigger, hikari]
status: complete
last_updated: 2026-12-20
last_updated_by: Claude (Opus 5.5)
---

# Research: usypianie produkcyjnego Postgresa razem z API

**Date**: 2026-12-20T12:32:59+01:00
**Researcher**: Claude (Opus 5.5)
**Git Commit**: `78fa566e` (`main` z #228)
**Branch**: `feature/postgres-sleep`
**Repository**: szczur-radar

## Research Question

Czy i jak bezpiecznie włączyć usypianie (`sleepApplication`) produkcyjnego Postgresa, żeby spał razem z API i obniżył rozliczaną pamięć (Postgres ≈ 7–9 GiB·h/dobę, ≈ 3–3,5 USD/mies., #229)? Pięć pytań:

1. Czy Railway budzi uśpionego Postgresa połączeniem z sieci prywatnej i ile to trwa?
2. Kto łączy się z bazą i czy przeżyje budzenie?
3. Co trzyma bazę przy życiu?
4. Jak włączyć to przez IaC, przez bramkę i w jakim oknie, z planem powrotu?
5. Jakie są ryzyka?

Plan ma zawierać test w PR env przed produkcją.

## Summary

- **Railway obiecuje budzenie z sieci prywatnej, ale nie gwarantuje go dla baz.** Dokumentacja mówi, że usługę budzi ruch „from another service in the same project through the private network”. Ten sam Railway w przewodniku z 2026-11-24 wymienia jednak bazy danych jako „bad fit” dla usypiania. W 2026 r. jest kilka zgłoszeń, że uśpiony Postgres się nie budzi, w tym na Metal Amsterdam (kwiecień 2026) i w układzie „API i baza śpią razem” (30–40% zimnych startów). Pracownicy Railway odpowiadają zawsze tak samo: „best effort”, redeploy albo wyłączenie usypiania. Nie ma opublikowanego czasu budzenia z montowaniem wolumenu. Szczegóły w sekcji „Railway”.
- **Nasza historia potwierdza obie strony.** Między 2026-10-06 a 10-09, gdy baza była jeszcze w `sfo`, Postgres spał i budził się dokładnie razem z API: te same przedziały 5-minutowe w `railway.memory.byte_seconds`, zero GiB·h przez dwie doby. Po przeniesieniu do `europe-west4` pierwsza uśpiona baza się nie obudziła (2026-10-09, `deploy-plan.md:231`).
- **Postgres nie wysyła żadnego ruchu poza odpowiedziami klientom.** Gdyby spał razem z API, byłby aktywny ok. 3,0–5,9 h/dobę (pomiar przepływów z 14–16.12), czyli spałby ok. 75–87% doby. Oszczędność to ok. 2–2,5 USD/mies.
- **Kod i narzędzia nie przeżyją wolnego budzenia** (powyżej ok. 10 s):
  - `pipeline-trigger` nie ponawia 500, a API zwraca 500, gdy baza nie odpowiada;
  - `migrate` próbuje połączyć się raz (Flyway `connect-retries` = 0);
  - `db-backup` czeka na bazę ok. 60–145 s;
  - start API wysyła dwa alerty ntfy (`RECOVERY_FAILED`, `POST_FACTS_FAILED`) przy każdym zimnym starcie, gdy baza jeszcze śpi.

  Te poprawki trzeba zrobić przed włączeniem usypiania.
- **IaC:** bramka przepuszcza `postgres deploy.sleepApplication (null → true)` jako `safe` i zapisuje Postgresa jako restartowanego (symulacja `gate.sh`). Ustawienie działa dopiero w nowym kontenerze, więc apply restartuje Postgresa: to ten sam ruch, który 2026-10-12 zawiesił bazę na 9 min. Apply na produkcji wykonuje CI przy merge'u, więc **moment merge'a jest momentem przełączenia** i musi wypaść w bezpiecznym oknie, z operatorem przy produkcji. Powrót przez IaC jest niepewny.

## Detailed Findings

### 1. Railway: budzenie, okno usypiania, rozliczanie

Źródła: dokumentacja `https://docs.railway.com/deployments/serverless` (wersja markdown), przewodnik `https://docs.railway.com/guides/cut-idle-costs-serverless` (`updated: 2026-11-24`), wpis na blogu z premiery (`https://blog.railway.com/p/launch-week-01-scale-to-zero`, 2023-09-29), wątki Central Station.

- **Budzenie z sieci prywatnej.** Dokumentacja: „A service is woken when it receives traffic from the internet or from another service in the same project through the private network.” Pierwsze zapytanie może dostać 502.
  - W chwili premiery to nie działało. Pracownik Railway potwierdził obsługę 2024-06-15: „wake via private networking is now supported!” (Station `sleeping-service-not-waking-in-response-ef6af90e`).
- **Mechanizm budzenia** (blog, 2023). Railway sprawdza co 30 ms, czy w kontenerze nasłuchuje serwer TCP, łącznie przez 10 s. Połączenia przyjęte podczas budzenia idą przez proxy, które zamyka je po 30 min. Zdania „so that the feature also automatically works with databases” nie ma w żadnej sprawdzonej wersji dokumentacji (Wayback 2024-12 – 2026-12); pochodzi z bloga.
  - **Wniosek, niepotwierdzony:** start Postgresa z montowaniem wolumenu dłuższy niż ok. 10 s wypada poza okno sprawdzania.
- **Okno usypiania.** Dokumentacja od ok. 2026-09: „considered inactive after 5 minutes … in practice a service sleeps somewhere between 5 and 10 minutes after its last outbound traffic”. Przewodnik nadal mówi o 10 min.
- **Co liczy się jako aktywność.** Liczą się pakiety wychodzące. Dokumentacja wymienia wprost „Keeping active database connections open, such as a database connection pooler” i ruch z innych usług po sieci prywatnej. **Obserwacja przeczy temu dla API:** API zasypia, choć pula Hikari wysyła keepalive co ok. 2 min, a Spring Session czyści sesje co minutę (sekcja 3).
- **Zastrzeżenia Railway:**
  - „Slept services … de-prioritize your workload and in remote cases, may require a rebuild to re-live the service”.
  - Przewodnik (2026-11-24), „Bad fits”: „Databases” oraz „health-checked production APIs”.
- **Zgłoszenia 2025–2026.** W żadnym nie ma naprawy po stronie Railway; odpowiedzią jest redeploy albo wyłączenie usypiania:
  - 2026-04-06, Metal Amsterdam, baza budzona przez aplikację z sieci prywatnej przestała się budzić (`postgres-serverless-not-waking-up-e3799790`);
  - 2026-04-08, API i baza śpią razem, „Postgres remains in a sleeping state … roughly 30–40% of cold starts”, bez odpowiedzi Railway (`postgres-stays-asleep-when-backend-wakes-b1d473f6`);
  - 2026-02-21 (redeploy przerwany po 23 min), 2026-03-17 („Serverless is best effort”, „disable serverless”), 2026-05-04, 2026-06-20 („a redeploy is the required fix”);
  - 2025-06-21 i 2025-08-21 (po przejściu na Metal; „after a long sleep only … it will never wake up”).
- **Zawieszone „Mounting volume”** zdarza się też bez usypiania, np. awarie hostów 2025-12, 2026-03, 2026-06 i 2026-07 (do 11 min i ponad 5 h). Pasuje to do naszych incydentów 2026-10-09 i 10-12.
- **Czas budzenia.** Nie ma opublikowanej liczby dla bazy z wolumenem. Nasze liczby dotyczą restartu, nie budzenia: redeploy 2026-10-12 od 11:43 do `ready to accept connections` o 11:47:23 (`deploy-plan.md:414`). **Czas budzenia trzeba zmierzyć w PR env.**
- **Zmiana ustawienia.** „Serverless is applied to a container when that container is created … the service must be deployed before it takes effect.” Usługa z wolumenem ma przy wdrożeniu krótki przestój (dokumentacja wolumenów). Status `SLEEPING` istnieje w `DeploymentStatus` (GraphQL Railway).
- **Rozliczanie.** Uśpiona usługa nie nalicza zużycia pamięci ani CPU. Pracownik Railway (2026-03-11) potwierdził, że wykres pamięci pokazuje wtedy ostatnią wartość, a rozliczenie jest bliskie 0, więc mierzyć trzeba `railway.memory.byte_seconds`. Wolumen nalicza się dalej (0,15 USD/GB/mies. za zajęte miejsce, dziś ok. 0,6 GB).

### 2. Kto łączy się z bazą i co się stanie przy wolnym budzeniu

Ustawienia połączeń w `szczur-radar-api/src/main/resources/application.properties`:
- puli Hikari nie zmieniamy;
- `socketTimeout=300` (`:20`), `jit=off` (`:27`), `spring.flyway.enabled=false` (`:35`);
- Hibernate nie łączy się przy starcie (`:43`), `spring.session.jdbc.initialize-schema=never` (`:55`).

Domyślne wartości bibliotek (HikariCP 7.0.2, pgjdbc 42.7.13, Spring Boot 4.0.8; z jarów w `~/.m2`, raport podagenta):
- Hikari: `connectionTimeout` 30 s, `keepaliveTime` 2 min, `maxLifetime` 30 min, pula 10 z `minimumIdle` 10, `initializationFailTimeout` 1 ms;
- pgjdbc: `connectTimeout` 10 s, a czas logowania Hikari ustawia na 30 s;
- pula powstaje leniwie przy pierwszym `getConnection()`. Po nieudanej próbie pula nie istnieje, więc następne użycie próbuje od nowa.

Koszt jednej nieudanej próby zależy od tego, jak sieć Railway traktuje połączenie do uśpionej usługi (nieznane): od ok. 0 s (odrzucenie), przez 10 s (`connectTimeout`), do 30 s (proxy przyjmuje TCP, a Postgres milczy).

| Klient | Pierwszy kontakt z bazą | Ponawianie | Baza gotowa po 10 s | 60 s | 3 min |
|---|---|---|---|---|---|
| Start API (recovery, potem fakty) | przed otwarciem portu (`PipelineStartupRecovery.java:39-46`) | 1 próba każda, błąd łapany (`:99-118`) | zwykle OK | 2 alerty ntfy, port później o 0–62 s, serwer startuje | jak 60 s |
| `pipeline-trigger` `POST /daily` | transakcja `queue()` | ponawia tylko 000 bez połączenia, 502, 503, 504 przez 3 min (`trigger.sh:270-283`); 500 kończy od razu (`:297-298`) | OK | **noc pada** (500, exit 1, alert healthchecks.io, brak podsumowania), chyba że opóźniony start API przeczekał bazę | **pada** |
| `migrate` (pre-deploy) | start Flyway | `connect-retries` 0 (domyślne Spring Boot, w repo nienadpisane) | na granicy | **wdrożenie zatrzymane** (incydent 2026-10-09) | **zatrzymane** |
| `db-backup` 02:00 | pętla `pg_isready` (`backup.sh:209-215`) | 30 × (≤ 3 s + 2 s), czyli ok. 60–145 s; potem `psql`/`pg_dump` bez limitu połączenia, w ramach `BACKUP_TIMEOUT` 2 h (`:101`) | OK | na granicy | **pada** (exit 1, alert healthchecks.io i Railway „crashed”) |
| `/api/ready` (`HealthController.java:43-53`) z `verify-apply.sh` | `SELECT 1` | 503 przy błędzie; `verify-apply` ponawia 3 min (`ci.yml:449`) | OK | OK | na granicy / pada |
| `/api/deploy-safety` z `wait-safe.sh` | zapytanie JPA, 503 przy błędzie (`pipeline/api/DeploySafetyController.java`) | 3 min, potem przepuszcza z ostrzeżeniem | OK | OK | przepuszcza |
| Przeglądarka przez Caddy | sesja z JDBC | Caddy ponawia do 30 s (`szczur-radar-web/Caddyfile:31`); błąd bazy daje 500 (`ApiErrorController`) | pierwszy request wolny | pierwszy request 502/500 | jak 60 s |
| CLI operatora (`create-user` itd.) | kontekst komendy | 1 próba | OK / na granicy | błąd, ponownie ręcznie | błąd |

- `restore-check.sh` nie łączy się z produkcją (używa lokalnego klastra).
- `/api/health` nie dotyka bazy, więc healthcheck Railway przy wdrożeniu nie zależy od niej.
- **Typowa noc:** o 00:30 żądanie crona budzi API, a start API (recovery) jako pierwszy łączy się z bazą i ją budzi. Trigger dostaje odpowiedź dopiero po otwarciu portu, więc jeśli baza wstanie w ciągu ok. 10–30 s, wszystko przejdzie. O 02:00 baza zwykle śpi: przebieg kończy się ok. 01:20, API zasypia, potem baza. `db-backup` sam ją budzi i ma na to 60–145 s.

### 3. Co trzyma bazę przy życiu: pomiar (RailQL, produkcja)

- **Postgres nie wysyła niczego sam z siebie.**
  - `flows{service=postgres direction=egress} rollup count by peer_kind` co godzinę, 14.12 00:00 – 17.12 08:00. W każdej godzinie bez ruchu wychodzącego API Postgres też ma 0.
  - Jedyny wyjątek to 02:00 każdej doby: 7 przepływów z kopii `db-backup`.
  - Autovacuum, checkpointer i WAL nie dają ruchu sieciowego. Wniosek z pomiaru, nie z dokumentacji.
- **Szacunek czasu aktywności.** Przepływy Postgresa w przedziałach 5 min (14–16.12), a baza aktywna do 10–15 min po ostatnim przepływie: 4,2 / 3,0 / 5,1 h (ogon 10 min) albo 5,0 / 3,5 / 5,9 h (ogon 15 min) na dobę. Symulacja jest w scratchpadzie sesji, liczby powtórzone tutaj.
- **Pula i API.**
  - API zasypia mimo puli Hikari (keepalive co ok. 2 min, 10 połączeń) i czyszczenia Spring Session JDBC co minutę (domyślne `cleanup-cron`, w main nienadpisane). Przykład: 2026-12-20 Postgres odpowiadał API co minutę do 10:48:59, zamknięcie połączeń było o 10:49:11, a API ma `SLEEPING` od 10:49:12 (#229).
  - Railway w praktyce nie liczy więc tego ruchu jako aktywności API, wbrew dokumentacji.
  - W październiku w `sfo` (`railway.memory.byte_seconds` co 5 min, 2026-10-06 05:30–15:00) Postgres był aktywny w dokładnie tych samych przedziałach co API: przez 25 min ciągłej pracy API ani razu nie zasnął, a zasypiał w ciągu 1–5 min po API. To wskazuje, że para śpi razem.
  - **Nie wiadomo, czy w `europe-west4` jest tak samo.** Do sprawdzenia w PR env.
- **Narzędzia operatora trzymają bazę przy życiu.** Od 2026-12-20 11:18:41 Postgres wysyła co 10 s pakiet UDP na port 4435 pod adresy Railway (`162.220.232.x`, `208.77.244.x`); wcześniej przez 7 dni takiego ruchu nie było.
  - Zaczyna się minutę przed komentarzem w #229 o „audycie bazy Railway” (11:19). To najpewniej tunel narzędzia bazodanowego Railway (MCP `audit-database` / statystyki). **Wniosek, nie pewność.**
  - Sesja `railway ssh` albo audyt w czasie testu zafałszuje pomiar usypiania.

### 4. IaC, bramka i okno

- **SDK.** `DeployConfig.sleepApplication?: boolean | null`, a `DatabaseNode` dziedziczy `deploy`. Pole jest więc poprawne na węźle `db`, tak jak dziś `limitOverride` (`.railway/railway.ts:91-93`; SDK `railway` 3.11.0, `index-C3uk0ruc.d.ts:80-86, 198-206`).
- **Bramka** (`tools/deploy-gate/gate.jq`):
  - dopuszcza `resource.update` z `severity: "safe"` (`:19`, `:91-109`);
  - nie ma reguły dla `deploy.*`;
  - baza jest wdrażalna (`:51`), więc trafia do `restarts`.
  - Symulacja na kopii `fixtures/postgres-limit-override.json` ze zmianą `deploy.sleepApplication (null → true)`: `gate.sh` exit 0, „restarts: postgres”. Ta sama zmiana z `destructive` daje exit 1. Powrót `true → null` też przechodzi.
  - **Niezaobserwowane:** jaką ważność CLI nada `null → true`. Dla `null → false` było `safe` (`deploy-plan.md:278`).
- **Kontrola po apply** (`verify-apply.sh`):
  - `SUCCESS` i `SLEEPING` przechodzą; `DEPLOYING`/`INITIALIZING` czeka do 15 min (`ci.yml:450`), potem job czerwony;
  - następnie `/api/ready` przez 3 min (`ci.yml:449`).
  - Zawieszone montowanie wolumenu oznacza czerwony job po 15 min i ręczne `railway redeploy -s postgres`. Apply już się wtedy wykonał.
- **Kolejność.** Każdy push na gałąź PR robi apply do `szczur-radar-pr-<N>`, a dopiero push na `main` po merge'u do produkcji (`ci.yml:415-417, 440`). Test w PR env wypada więc naturalnie przed produkcją, ale **merge sam przełącza produkcję**: restart Postgresa w chwili merge'a.
  - Gdyby produkcję trzeba było przełączyć osobno, deklarację można uzależnić od `IAC_SOURCE_BRANCH` (`ci.yml:443`, `railway.ts:71`), który jest niepusty tylko dla PR env.
  - Nie sprawdzono: czy `undefined` w deklaracji znaczy „brak deklaracji”.
  - Nowy PR env dziedziczy konfigurację produkcji, czyli bez usypiania bazy (`context/archive/2026-09-27-admin-bootstrap-and-login/reviews/plan-review.md:34`).
- **Powrót.**
  - Usunięcie deklaracji daje diff `true → null`, który bramka przepuszcza. Nie wiadomo jednak, czy wyłącza usypianie: `limitOverride → null` zostawił stary limit (`railway.ts:52-54`).
  - Deklaracja `false` przywraca stały diff `null → false`, a z nim restart przy każdym apply (`lessons.md:99-104`).
  - Najpewniejszy powrót: wyłączyć w panelu, wdrożyć Postgresa i usunąć deklarację tak, żeby plan był pusty. Trzeba to sprawdzić w PR env.
- **Okno.** Poza nocą: przebieg 00:30–ok. 01:30 UTC i kopia 02:00 (`deploy-plan.md`, S-05, F-01). Poza trwającym przebiegiem (zasada „no merge while RUNNING”). Za dnia, z operatorem gotowym zrobić `railway redeploy -s postgres -e production -y` (runbook `deploy-plan.md:414`).

### 5. Ryzyka

- **Utrata danych: brak znanej ścieżki.** Usypianie zatrzymuje kontener, a dane zostają na wolumenie. „Rebuild to re-live” i redeploy montują ten sam wolumen (2026-10-12: „same volume”, `deploy-plan.md:414`).
- **Dostępność:**
  - baza, która się nie budzi, zatrzymuje logowanie, listę, nocny przebieg i kopię aż do ręcznego redeployu;
  - według zgłoszeń z 2026 r. może to zdarzać się powtarzalnie (30–40% zimnych startów u jednego użytkownika);
  - u nas nic nie budzi bazy na siłę: brak sondy produkcji z wyjątkiem monitora po wdrożeniu (`deploy-plan.md:1212`).
- **Pierwsze zapytanie** po uśpieniu obu usług: dziś ok. 10 s (`deploy-plan.md:69`), do tego budzenie bazy. Caddy ponawia do 30 s, potem 502.
- **Alerty:**
  - nieudane budzenie o 00:30 daje czerwony `pipeline-trigger` (healthchecks.io → Telegram) i brak podsumowania w ntfy;
  - o 02:00 czerwony `db-backup` (healthchecks.io i reguła Railway „deployment crashed”);
  - przy każdym zimnym starcie API przy uśpionej bazie przychodzą 2 alerty ntfy (`RECOVERY_FAILED`, `POST_FACTS_FAILED`), czyli szum, póki kod się nie zmieni.
- **Ostrzeżenia Hikari** `Failed to validate connection` występowały w październiku, gdy baza spała, i zniknęły po wyłączeniu usypiania; przyczyna jest podejrzewana, nie dowiedziona (`deploy-plan.md:146-154`). Należy się ich spodziewać po każdym uśpieniu bazy przy żywej puli.
- **Koszt** (wniosek z pomiarów):
  - aktywność ok. 3–6 h/dobę zamiast 24 h, do tego mniejsza pamięć po każdym budzeniu (zimny cache; w październiku ok. 0,2 GiB, ale baza była wtedy mniejsza);
  - spadek z ok. 7–9 do ok. 1–2,5 GiB·h/dobę, czyli ok. 2–2,5 USD/mies. przy 10 USD/GB-mies.;
  - rachunek Hobby i tak wynosi minimum 5 USD, więc zysk to zapas przed przekroczeniem, nie niższy rachunek (#229).

## Code References

- `.railway/railway.ts:73-93`: komentarz o wyłączonym usypianiu i węzeł `db` z `deploy.limitOverride`.
- `.railway/railway.ts:118-121`: pre-deploy `migrate`, healthcheck `/api/health`, API z `sleepApplication: true`.
- `szczur-radar-api/src/main/resources/application.properties:20, 27, 35, 43, 55`: ustawienia połączeń i startu.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/PipelineStartupRecovery.java:39-60, 99-118`: dostęp do bazy przed portem i alert `RECOVERY_FAILED`.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/health/HealthController.java:43-53`: `/api/ready`, `SELECT 1`, 503.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/api/DeploySafetyController.java`: `/api/deploy-safety`, 503 przy błędzie bazy.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/cli/MigrateCommand.java`: `migrate` bez ponawiania połączenia.
- `tools/pipeline-trigger/trigger.sh:33, 135, 270-298, 328`: czasy budzenia; 500 nie jest ponawiane.
- `tools/db-backup/backup.sh:101, 209-215`: limit 2 h i pętla `pg_isready` (30 × 2 s).
- `tools/deploy-gate/gate.jq:19, 37, 44-51, 91-109`: reguły bramki i `restarts`.
- `tools/deploy-gate/verify-apply.sh`: `SLEEPING` przechodzi, limit 15 min, potem `/api/ready` 3 min.
- `.github/workflows/ci.yml:415-417, 440-450`: cel apply (PR env albo produkcja) i limity.
- `szczur-radar-web/Caddyfile:31`: `lb_try_duration 30s`.

## Architecture Insights

- Usypianie bazy jest dla aplikacji przezroczyste tylko wtedy, gdy baza wstaje w czasie mniejszym od najkrótszego czasu oczekiwania jej klientów. Dziś to `migrate` (1 próba) i trigger (500 bez ponowienia). Zanim cokolwiek włączymy, każdy klient potrzebuje jawnego budżetu na budzenie bazy: ponawianie połączenia, 503 zamiast 500 dla błędu połączenia, dłuższa pętla w kopii.
- Para API i baza zachowuje się jak jedna jednostka: API budzi bazę na starcie i trzyma ją przy życiu, dopóki samo nie śpi. Postgres nie ma własnego ruchu.
- Zmiana `sleepApplication` jest zmianą restartującą bazę, więc podlega zasadzie z `lessons.md:99-104`: przed każdym apply sprawdź w planie, które usługi zrestartuje.

## Historical Context (from prior changes)

- 2026-09-27/29: usypianie włączone w panelu na postgres, api i web; zgodność z IaC (`9b9fbf85`, `deploy-plan.md:3480-3499`, `lessons.md:33-38`). Wciąż prawda dla api i web.
- 2026-10-06 – 10-09 (`sfo`): Postgres spał razem z API (pomiar wyżej). To potwierdza, że budzenie z sieci prywatnej wtedy działało.
- 2026-10-09: pierwsza uśpiona baza w `europe-west4` nie obudziła się, `migrate` przekroczył czas, `/api/ready` dawał 503; usypianie wyłączone (`77fde0ec`, `deploy-plan.md:229-231`). Wciąż prawda: od tego czasu baza nie śpi.
- 2026-10-11/12: stały diff `null → false`; apply zrestartował bazę, która wisiała 9 min; deklarację usunięto (`6bebf82f`, `deploy-plan.md:278, 414-416`, `lessons.md:99-104`). Wciąż prawda: dziś plan produkcji nie ma diffu Postgresa.
- 2026-10-18: ostrzeżenia Hikari `Failed to validate connection` zniknęły po wyłączeniu usypiania bazy (`deploy-plan.md:148-154`). Częściowo prawda: przyczyna jest podejrzewana, nie dowiedziona.
- 2026-12-20 (#229): sonda Railway co 30 s trzymała API przy życiu od 17.12; po wdrożeniu `614995c0` API znów śpi. To warunek wstępny tej zmiany: bez śpiącego API baza też nie zaśnie.

## Related Research

- `context/archive/2026-10-18-safe-deploy-gate/research.md`: reguły bramki i `deploy.*`.
- `context/archive/2026-10-27-deploy-gate-no-deploy-changes/research.md`: historia zmian wywołujących wdrożenie.
- `context/archive/2026-10-23-stuck-run-self-heals/frame.md:41`: otwarte pytanie o ruch puli a usypianie.

## Open Questions

1. **Czas i niezawodność budzenia Postgresa w `europe-west4`.** Ile trwa od połączenia do `ready to accept connections` i jak często baza się nie budzi? Mierzyć wielokrotnie w PR env, także po długim śnie (kilka godzin, noc), bo zgłoszenia mówią o „after a long sleep only”.
2. **Jak zachowuje się połączenie do śpiącej usługi:** odrzucenie, SYN bez odpowiedzi czy proxy z TCP? Od tego zależy koszt próby (0/10/30 s), a więc budżety klientów.
3. **Czy w `europe-west4` baza śpi tylko razem z API**, tak jak w październiku w `sfo`? Nie może zasypiać pod żywą pulą, np. w długim kroku `assess`, gdy zapytania są rzadkie.
4. **Ważność, jaką CLI nada `null → true`**, i czy apply restartuje bazę. Wyjdzie w pierwszym planie PR env.
5. **Działający powrót:** czy `true → null` wyłącza usypianie, czy trzeba panelu i redeployu.
6. **Decyzja właściciela:** czy oszczędność ok. 2–2,5 USD/mies. (zapas w ramach 5 USD, nie niższy rachunek) jest warta ryzyka, które Railway sam opisuje jako „bad fit” i „best effort”. Alternatywa: zostawić bazę bez usypiania i obserwować zużycie (wniosek #229).
