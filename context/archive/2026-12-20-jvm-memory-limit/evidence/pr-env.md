# Pomiar w PR env (faza 3)

Środowisko `szczur-radar-pr-232` (`59eee0b3-2b4c-47ba-bfb6-855daf98d484`), usługa `szczur-radar-api`, wdrożenie `299d8b19-7aa4-4bec-89d4-6e114dde43f7` z commita `25ef6f01` (PR #232), 2026-12-28. Limity jak w produkcji (`API_LIMITS` 2 vCPU / 2 GB). Baza PR env jest kopią mniejszą niż produkcyjna i w tym oknie nie było przebiegu ani ruchu użytkowników, więc liczby to start i spoczynek, nie noc.

Zapytania: RailQL (`mcp__railway__railql-query`) z `environmentId` PR env, stan wdrożenia z listy wdrożeń Railway, `/api/ready` przez `curl`. Surowe linie GC i startu serwera, od `GC(0)` do uśpienia (115 linii, `timestamp<TAB>message` jak w `gc-production/`): `pr-env/server-gc.log`.

## Start i flagi

`logs{service=szczur-radar-api ("Using G1" OR "Heap Max Capacity" OR "Periodic GC" OR "Memory:" OR "Using Serial" OR "Started SzczurRadar" OR "OutOfMemory")}` od 07:50 UTC:

```
2026-12-28 08:03:33.936  [0.011s][info][gc     ] Using G1                       <- pre-deploy migrate (ENTRYPOINT zastąpiony)
2026-12-28 08:03:33.936  [0.015s][info][gc,init] Memory: 1907M
2026-12-28 08:03:33.936  [0.015s][info][gc,init] Heap Max Capacity: 478M
2026-12-28 08:03:33.936  [0.015s][info][gc,init] Periodic GC: Disabled
2026-12-28 08:03:50.482  Started SzczurRadarApiApplication in 16.179 seconds      <- koniec migrate
2026-12-28 08:03:59.348  [0.008s][info][gc     ] Using G1                       <- serwer, ENTRYPOINT obrazu
2026-12-28 08:03:59.348  [0.010s][info][gc,init] Memory: 1907M
2026-12-28 08:03:59.348  [0.010s][info][gc,init] Heap Max Capacity: 384M
2026-12-28 08:03:59.348  [0.010s][info][gc,init] Periodic GC: Enabled
2026-12-28 08:03:59.348  [0.010s][info][gc,init] Periodic GC Interval: 60000ms
2026-12-28 08:04:10.413  Started SzczurRadarApiApplication in 10.716 seconds (process running for 11.588)
```

- Serwer: `Using G1`, `Heap Max Capacity: 384M`, `Periodic GC Interval: 60000ms`, każda linia raz.
- PR env skopiował z produkcji `JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init`, więc log GC ma też pre-deploy `migrate`. Ma on domyślne flagi JVM (478M = 25% z 1907M, `Periodic GC: Disabled`), zgodnie z planem. Ta sama flaga logu w zmiennej i w `ENTRYPOINT` daje jedną linię, jak w eksperymencie z 2026-12-21.
- `OutOfMemory`: 0 linii od startu do uśpienia.
- `/api/ready` przez adres strony PR env (`https://szczur-radar-web-szczur-radar-pr-232.up.railway.app/api/ready`) o 08:05:07: `{"status":"ready"}`, HTTP 200. To ostatni ruch w oknie pomiaru.

## Sterta: okresowy GC zmniejsza ją w ciszy

Linie `GC(` serwera po starcie (bez ruchu od 08:05:07; wartość w nawiasie to sterta zajęta przez JVM, committed, a nie wartość „przed” jak w kolumnie „zajęte” w `gc-production.md`):

```
08:04:10.250  GC(59) Pause Young (Normal) (G1 Evacuation Pause) 159M->74M(184M) 24.914ms   <- ostatnia pauza startu
08:06:01.598  GC(60) Pause Young (Concurrent Start) (G1 Periodic Collection) 112M->75M(184M) 19.172ms
08:06:01.598  GC(61) Pause Remark 75M->62M(90M) 11.821ms                                  <- sterta committed 184M -> 90M
08:07:02.019  GC(62) Pause Young (Prepare Mixed) (G1 Periodic Collection) 65M->62M(90M) 11.298ms
08:08:02.453  GC(63) Pause Young (Mixed) (G1 Periodic Collection) 63M->52M(90M) 6.183ms
08:09:02.466  GC(64) Pause Young (Concurrent Start) (G1 Periodic Collection) 53M->52M(90M) 3.882ms
08:09:02.466  GC(65) Pause Remark 52M->52M(78M) 14.220ms                                  <- 90M -> 78M
08:10:02.506  GC(66) Pause Young (Prepare Mixed) (G1 Periodic Collection) 53M->52M(78M) 4.072ms
08:11:02.698  GC(67) Pause Young (Mixed) (G1 Periodic Collection) 53M->47M(78M) 19.066ms
08:11:03.865  Commencing graceful shutdown ... 08:11:05.995 Stopping Container             <- uśpienie
```

Najwyższe „po” w PR env: 74 MiB w starcie (`GC(0)`–`GC(59)`, `pr-env/server-gc.log`) i 75 MiB w całym oknie (`GC(60)`, pierwsza okresowa kolekcja); produkcja: 137 MiB (`gc-production.md`). G1 co minutę robi okresową kolekcję i zmniejsza stertę zajętą przez JVM (committed) w pauzach Remark: 184 → 90 → 78 MiB. Przed zmianą produkcja tego nie robiła (`Periodic GC: Disabled`).

## Pamięć kontenera

`metric railway.memory.usage{service=szczur-radar-api} | sum | to MiB`, krok 60 s, od 08:03 UTC:

| UTC | MiB | |
|---|---|---|
| 08:03 | 202,0 | pre-deploy `migrate` / start |
| 08:04 | 380,8 | start serwera |
| 08:05 | 381,0 | `/api/ready` |
| 08:06 | 287,6 | pierwsza okresowa kolekcja |
| 08:07 | 287,6 | |
| 08:08 | 287,7 | |
| **08:09** | **275,6** | **ok. 5 min po starcie (08:04:10), bez ruchu** |
| 08:10 | 275,6 | |
| 08:11 | 275,8 | uśpienie 08:11:06 |
| 08:12–08:14 | brak | śpi |

- **Ok. 5 min po starcie bez ruchu: 275,6 MiB < 527 MiB (553 MB, spoczynek produkcji przed zmianą).** Lokalnie (`docker stats`, ten sam obraz z `--cpus 2 --memory 2000000000`) po starcie: 288 MiB.
- To sprawdzenie startu i spoczynku, nie dowód oddawania pamięci po szczycie nocy: ten daje krok 5 runbooka po merge'u (`deploy-plan.md`, sekcja `jvm-memory-limit`).

## Usypianie

- Kontener zatrzymał się o 08:11:06 (`Stopping Container`), wdrożenie ma status `SLEEPING` od 08:11:11, ok. 6 min po ostatnim żądaniu (08:05:07).
- O 08:15:45, ponad 10 min po ostatnim żądaniu, status nadal `SLEEPING` (lista wdrożeń), a metryka pamięci nie ma punktów od 08:12.
- API zasypia bez ruchu, więc regresja z #229 (API przestało usypiać od 17.12) nie dotyczy tego obrazu.
