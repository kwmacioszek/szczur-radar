# Pomiar sterty w produkcji (jvm-memory-limit, faza 1)

Log GC na produkcyjnym `szczur-radar-api` włącza `JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init`, ustawione przez operatora 2026-12-21 ok. 11:09 UTC (sprawdzone 2026-12-21 17:48 UTC: `railway variables … --json`, tylko ten klucz). Zachowanie JVM bez zmian: G1 z ergonomii, maksymalna sterta 1432 MiB.

Surowe linie leżą w `gc-production/`, jeden plik na noc albo sesję. Zrzucono je poleceniem `railway logs --service szczur-radar-api --environment production --since … --until … --filter '"Pause" OR "Heap Max Capacity" OR "Using G1" OR "Picked up JAVA_TOOL_OPTIONS" OR "Started SzczurRadarApiApplication"' --json`. Logi Railway są trzymane 7 dni, więc nocy sprzed 2026-12-28 trzeba zrzucić przed tą datą.

## Start z logiem GC (kryterium 1.1)

Plik: `gc-production/2026-12-21-starts.log` (150 linii, w tym 138 linii „Pause”).

| Proces | Start (UTC) | `Heap Max Capacity` | GC | Linie „Pause” | Najwyższe „po” (MiB) | Najwyższe „po” z Remark/Cleanup/Mixed/Full (MiB) | Najwyższe „zajęte” (MiB) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| pre-deploy `migrate` | 11:09:13 | 478M (25%, oczekiwane) | G1 | 47 | 70 | 70 | 160 |
| serwer | 11:09:28 | **1432M** | **G1** | 48 | 100 | 100 | 183 |
| serwer | 15:33:35 | **1432M** | **G1** | 43 | 113 | 113 | 156 |

Oba starty serwera kończą się „Started SzczurRadarApiApplication” (8,3 s i 17,0 s). Po starcie, w ciszy, nie było żadnej linii GC: bez okresowego GC sterta zostaje taka, jaka była po starcie. Linie startu nie są nocą i nie wchodzą do wymaganych trzech nocy. Wchodzą jednak do okna pomiaru, więc liczą się do najwyższego „po” w regule.

## Noce i sesja dzienna (kryterium 1.2)

Liczy się noc z przebiegiem `succeeded` albo `partial`. Pierwsza noc z logiem GC to 2026-12-22 (cron 00:30 UTC). Zrzut 2026-12-27 ok. 19:30 UTC, w oknie 7-dniowej retencji: linie nocy 00:00–06:00 UTC w `gc-production/2026-12-DD-night.log`, pozostałe godziny od 2026-12-21 17:50 do 2026-12-27 19:34 UTC w `gc-production/2026-12-21_27-day-hours.log`. Wszystkie leżą w jednym wdrożeniu (`d510195e`, 2026-12-21 11:07 UTC), więc `railway logs` dostał jego ID wprost: bez niego CLI 5.75 nie zwraca nic dla wdrożenia w stanie `SLEEPING`. Kompletność: 138 (starty 21.12) + 405 (noce) + 639 (pozostałe godziny) = 1182 linie „Pause”, tyle samo co RailQL `logs{service=szczur-radar-api "Pause"} rollup count` za 21–27.12.

Posty i status z podsumowania nocy crona (`pipeline-trigger`, linie `summary:`). Szczyt kontenera: `metric railway.memory.usage{service=szczur-radar-api} rollup max | sum | to MiB`, okno 00:25–01:30 UTC.

| Data | Posty pobrane / nowe | Linie GC | Najwyższe „po” (MiB) | Najwyższe „po” z Remark/Cleanup/Mixed/Full (MiB) | Najwyższe „zajęte” (MiB) | Szczyt pamięci kontenera (MiB) | Status przebiegu | Plik |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-22 | Wykop 301 / 232; Reddit HTTP 500 | 100 (2 starty) | 137 | 137 | 197 | 668 | retry `partial`, range `partial` | `2026-12-22-night.log` |
| 2026-12-23 | Wykop 461 / 230; Reddit HTTP 500 | 49 | 86 | 86 | 207 | 682 | retry `partial`, range `partial` | `2026-12-23-night.log` |
| 2026-12-24 | Wykop 429 / 204; Reddit HTTP 500 | 101 (2 starty) | 86 | 86 | 179 | 656 | retry `succeeded`, range `partial` | `2026-12-24-night.log` |
| 2026-12-25 | Wykop 283 / 79; Reddit HTTP 301 | 50 | 116 | 116 | 247 | 785 | retry `partial`, range `partial` | `2026-12-25-night.log` |
| 2026-12-26 | Wykop 116 / 37; Reddit HTTP 301 | 55 | 101 | 101 | 233 | 766 | retry `partial`, range `partial` | `2026-12-26-night.log` |
| 2026-12-27 | Wykop 83 / 47; Reddit HTTP 301 | 50 | 69 | 62 | 246 | 823 | retry `partial`, range `partial` | `2026-12-27-night.log` |
| pozostałe godziny 21–27.12 | — | 639 (14 startów) | 100 | 100 | 213 | — | — | `2026-12-21_27-day-hours.log` |
| sesja dzienna 2026-12-27 19:36–19:40 | — | 59 (1 start, obudzenie przy logowaniu) | 90 | 90 | 162 | 554 | — (111 × 200, 1 × 401 przed zalogowaniem) | `2026-12-27-day-session.log` |

Sesja dzienna (kryterium 1.5): właściciel zalogował się sam w widocznym oknie `playwright-cli`, potem agent otworzył `/targets?period=30d` (107 stron), karty `nvidia`, `xtb`, `#bitcoin`, `ai` (zakres wszystkie), `nasdaq` za 30 dni, katalog 30 dni we wszystkich postach, katalog po nazwie na stronie 50 i za 7 dni, przegląd `/` dla wczoraj (dzień domyślny), 26.12, 23.12, 15.12 i 1.12 (wszystkie), kartę dnia `nvidia` 23.12, listę `/posts`, wyszukiwania `nvidia`, `kurs akcji spada`, `bitcoin halving` (wszystkie), `ai` (bez indeksu), `orlen` od najstarszych, listę celu `nvidia` i `xtb` z wyszukiwaniem `konto`. Linie GC po starcie: „po” 56–90 MiB, „zajęte” do 162 MiB.

Wszystkie sześć nocy liczy się do reguły (`partial`: Wykop pobrał i ocenił posty, Reddit zawiódł; to osobny problem, nie pamięci). `OutOfMemory`: 0 linii w całym oknie.

Obserwacje:
- Prawie wszystkie linie GC to start JVM (pierwsze 20 s po obudzeniu). W samym przebiegu, 25 min przy ponad 200 postach, są 0–4 pauzy: „po” 66–92 MiB, „zajęte” do 245 MiB. Najwyższe „po” całego okna (137 MiB) to Cleanup w starcie 2026-12-22 00:32, nie przebieg.
- Szczyt kontenera (656–823 MiB) to głównie pamięć poza stertą i zajęta, ale pusta sterta (pojemność do 372 MiB): G1 bez okresowego GC jej nie oddaje.
- Reddit nie dał żadnego posta w tych nocach, więc przebiegi były mniejsze niż zwykle. Margines reguły (×2, co najmniej 384 MiB) to pokrywa: przebieg dokłada ponad żywe dane startu niewiele.

## Wyliczenie limitu (kryterium 1.3)

`N = max(384, ceil(2 × max_po / 128) × 128)` MiB, gdzie `max_po` to najwyższe „po” ze wszystkich linii GC okna pomiaru. Gdy `N > 1024`, zatrzymaj się przed fazą 2.

- `max_po` = **137 MiB** (2026-12-22 00:32:08, `GC(38) Pause Cleanup 137M->137M(224M)`; wejście: starty 21.12 113, noce 137/86/86/116/101/69, pozostałe godziny 100, sesja dzienna 90);
- `2 × 137` = 274 → `ceil(274 / 128) × 128` = 384;
- **`N = max(384, 384)` = 384 MiB** ≤ 1024, warunek stopu nie zachodzi. `-Xmx384m`, `<cap>` = `384M`.
