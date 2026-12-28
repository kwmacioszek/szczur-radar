# Usypianie produkcyjnego Postgresa razem z API — Plan Brief

> Full plan: `context/changes/postgres-sleep/plan.md`
> Research: `context/changes/postgres-sleep/research.md`

## What & Why

Postgres to największa stała pozycja w rozliczanej pamięci Railway: ok. 7–9 GiB·h/dobę, czyli ok. 3–3,5 USD/mies. Rośnie razem z danymi, a zapas do 5 USD wliczonych w Hobby to tylko ok. 1–1,5 USD (#229). API śpi ok. 20 h/dobę, a baza wcale. Chcemy, żeby baza spała razem z API, nie psując nocnego przebiegu, kopii zapasowej ani logowania.

## Starting Point

Usypianie bazy jest wyłączone od 2026-10-09: po przeniesieniu do `europe-west4` uśpiona baza się nie obudziła. Od 2026-10-12 `sleepApplication` nie jest zadeklarowane, bo stały diff restartował bazę przy każdym merge'u. Klienci bazy nie mają zapasu na budzenie:
- `migrate` próbuje raz;
- `pipeline-trigger` nie ponawia 500;
- kopia czeka ok. 60–145 s;
- start API przy śpiącej bazie wysyła 2 alerty.

## Desired End State

W PR env baza śpi i budzi się razem z API, a próg go/no-go jest spełniony. Każdy klient bazy ma zapas co najmniej 2× najdłuższe zmierzone budzenie. Merge w wybranym oknie przełącza produkcję. Po nim kilka nocy przechodzi, a rozliczana pamięć Postgresa wyraźnie spada (zapis w issue). Operator ma runbook przełączenia, obserwacji i wyłączenia.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Czy w ogóle usypiać | Tak, ale z progiem go/no-go | Railway nie gwarantuje budzenia baz, a w `sfo` działało; decydują pomiary z `europe-west4` | Research / Plan |
| Próg go/no-go | ≥ 10 budzeń w PR env, w tym crony z 2 nocy, 0 nieudanych, każde ≤ 60 s | Wyłapuje błędy „30–40% zimnych startów” i „after a long sleep” ze zgłoszeń 2026 | Plan |
| Uodpornienie klientów | Najpierw pomiar, potem budżety czekania tylko tam, gdzie zapas < 2× pomiaru | Railway trzyma połączenie ok. 10 s przy budzeniu; przy szybkim budzeniu zmiany kodu mogą być zbędne | Plan |
| Mechanizm budżetu | Hikari `initialization-fail-timeout` (start API, `migrate`, CLI) i dłuższa pętla `pg_isready` w kopii | Jedno ustawienie obejmuje trzech klientów; bez nowego kodu błędu w kontrakcie | Plan |
| 503 `database_unavailable` | Nie | Przy budżecie czekania port API otwiera się dopiero przy żywej bazie, a nowy kod to zmiany kontraktu i SPA | Plan |
| Przełączenie produkcji | Merge = przełączenie, w oknie poza 00:30–02:30 UTC, z operatorem | Jeden PR na zmianę; apply IaC przy merge'u i tak restartuje bazę | Plan |
| Reguła powrotu | Pierwsza awaria budzenia na produkcji = wyłączamy | Dostępność jest ważniejsza niż ok. 2 USD/mies. zapasu | Plan |
| Sygnał awarii za dnia | Istniejący alert `RECOVERY_FAILED` w ntfy | Bez nowej sondy, która budziłaby API i bazę | Plan |
| Kroki po merge'u | W runbooku i w issue, nie w Progress | Lekcja: Progress kończy się na zielonym PR env | Research (lessons) |

## Scope

**In scope:**
- deklaracja `sleepApplication: true` na bazie w `.railway/railway.ts`;
- pomiar budzenia i klientów w PR env;
- warunkowe budżety czekania (API/`migrate`/CLI, kopia);
- próba generalna z cronami przez 2 noce;
- ćwiczenie wyłączenia;
- runbook `deploy-plan.md` i dokumentacja.

**Out of scope:**
- nowy kod błędu i zmiany SPA;
- ponawianie 500 w triggerze;
- zewnętrzna sonda;
- strojenie serwera Postgres (`shared_buffers`);
- retencja `raw_payloads`;
- limity JVM w API;
- kroki produkcyjne w Progress.

## Architecture / Approach

API i baza zachowują się jak para: start API (recovery przed otwarciem portu) łączy się z bazą pierwszy i ją budzi, a baza zasypia po API. Crony budzą API (trigger) albo bazę (kopia). Zapas na budzenie leży u klientów: trzymane połączenie Railway (~10 s), opcjonalnie Hikari `initialization-fail-timeout`, trigger ponawiający 502 przez 3 min i pętla `pg_isready`. Apply IaC idzie do PR env przy każdym pushu, a do produkcji przy merge'u.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Usypianie w PR env i pomiar | Deklaracja, plan IaC, pomiary budzenia i każdego klienta, tabela zapasów | Baza w PR env nie budzi się (wtedy od razu no-go) |
| 2. Budżety czekania | Ustawienia i testy tylko dla klientów z za małym zapasem (albo „brak zmian”) | Budżet dłuższy niż czekanie triggera lub `verify-apply` (3 min) |
| 3. Go/no-go i wyłączenie | 10+ budzeń z 2 nocami, logowanie, przebieg, kopia, droga wyłączenia, werdykt | Rzadka awaria Railway niewidoczna w 10 próbach |
| 4. Runbook i dokumentacja | Sekcja `postgres-sleep` w `deploy-plan.md`, Deployment, komentarze | Merge w złym oknie albo restart bazy wiszący na „Mounting volume” |

**Prerequisites:** API w produkcji znów usypia (#229, od wdrożenia `614995c0`). PR env zmiany istnieje przez ok. 2–3 dni. Nowe issue `postgres-sleep: …` z odwołaniem do #229.
**Estimated effort:** ok. 3–4 sesje w 4 fazach, rozciągnięte na 2–3 dni kalendarzowe z powodu nocnych prób w PR env. Przed zamrożeniem kursu (~03.01).

## Open Risks & Assumptions

- Railway uznaje usypianie baz za „best effort”, więc 10 udanych prób nie wyklucza rzadkiej awarii. Zabezpieczeniem jest reguła „pierwsza awaria = wyłączamy” i sygnały nocne oraz `RECOVERY_FAILED`.
- Zakładamy, że w `europe-west4` baza śpi tylko razem z API, tak jak w `sfo`. Faza 1 to sprawdza. Gdyby zasypiała pod żywą pulą, wynik to no-go albo osobna decyzja.
- Wyłączenie na produkcji idzie w kolejności awaryjnej: najpierw panel i redeploy Postgresa, potem PR usuwający deklarację, bez innych merge'ów w międzyczasie. Każdy apply z deklaracją `true` włączyłby usypianie z powrotem. Faza 3 ćwiczy tę kolejność, zanim runbook na niej polega.
- Oszczędność (ok. 2–2,5 USD/mies.) to zapas w ramach 5 USD, nie niższy rachunek.

## Success Criteria (Summary)

- W PR env: ≥ 10 budzeń bazy (w tym 2 noce cronów), 0 nieudanych, każde ≤ 60 s; logowanie, przebieg, kopia i podsumowanie działają po budzeniu.
- Po merge'u (issue): Postgres na produkcji ma `SLEEPING`, gdy API śpi; kolejne noce przechodzą; `railway.memory.byte_seconds` Postgresa wyraźnie spada.
- Operator ma sprawdzoną drogę wyłączenia i regułę, kiedy jej użyć.
