# Koszt odczytu listy i katalogu (target-projection)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-09T15:04:39.724591Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `1d5a48eba4875308a9ab5318eb25e41ac81c3c15` (gałąź `feature/target-projection`) z niezacommitowanymi zmianami.

## Dane

Posty po 480 na dzień warszawski przez 425 dni do 2026-12-08 („dziś” to 2026-12-09), generator z ziarnem 20261209:

- posty: 204 000, z nich `assessed` 199 982, `stored` 2 063, `failed` 1 955 (2 % nieocenionych, `failed` po jednej nieudanej próbie);
- najnowsza ocena `ok` posta `assessed`: 8 % prefiltr, 12 % `not_investment_related`, 25 % inwestycyjne bez celów (z nich 20 % `unclear`), 55 % z 1–6 celami (średnio 2,75), każdy cel z własnym twierdzeniem; ok. 3 % postów ocenionych przez model ma wcześniejszą, nieudaną próbę;
- oceny: 207 492 prób, z nich `ok` 199 982; średnio `pg_column_size(output)` 634,5 B (ocen `ok`), wiersz oceny 1848,5 B (produkcja: 596 B i ok. 1,5 kB); `posts` 158 MB, `assessments` 435 MB z TOAST i indeksami;
- cytaty celów: 23 % jednorazowych fraz, reszta z 3000 nazw o rozkładzie potęgowym rangi (log-jednostajnym), w czterech pisowniach: jak w nazwie, małymi literami, z `#` i wielkimi literami (jeden klucz). Wiersze celów w całej historii: 302 506.

Wartości filtrów (udział w wierszach celów całej historii):

- rzadkie `q`: `Szyrapelo` (nazwa rangi 4): 6 552 (2,2 %);
- szerokie `q`: `ra`: 31 831 (10,5 %);
- `q` bez trafień: `Xiaomi`: 0;
- rodzaj i kierunek: `company` i `bullish`: 55 874 (18,5 %);
- tydzień dat: 2026-12-02…2026-12-08.

Kształt okna katalogu (zakres „Inwestycyjne”, do 2026-12-08):

| Okno | Posty (inwest. / wszystkie) | Wiersze celów | Cele (klucze) |
| --- | ---: | ---: | ---: |
| 30 dni | 11 301 / 14 110 | 21 101 | 7 147 |
| 7 dni | 2 635 / 3 290 | 4 849 | 2 204 |

Okno 30 dni sprawdzone przed pomiarem: wiersze celów 19 000–24 000, klucze 6 500–8 500 (produkcja 2026-12-09: 21 867 i 7 583).

## Stan bazy i pomiar

- Przed pomiarem `VACUUM ANALYZE`, po nim zmiana (`UPDATE … updated_at`) najnowszych 85 dni postów: 40 800 postów (najgorszy stan mapy widoczności); autovacuum wyłączony, więc ten stan trwa do końca.
- Zapytania: stałe `PostRepository` z wartościami, które wiążą `findAssessedPage`, `findTargetStances` i `countPublishedIn`, jako parametry polecenia przygotowanego na serwerze (pgjdbc `prepareThreshold=1`; każde wystąpienie parametru nazwanego osobno, jak wysyła Hibernate).
- Trasa listy: strona (50 postów) i liczniki obu zakresów. Trasa katalogu: jedna transakcja, strumień wierszy celów (fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 892,5 ms | 964,0 ms | 866,3 ms | 895,5 ms | **892,5 ms** |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 895,0 ms | 1000,4 ms | 851,6 ms | 887,9 ms | **895,0 ms** |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6375, Wszystkie 6375 | 1220,0 ms | 1286,5 ms | 1173,1 ms | 1204,7 ms | **1220,0 ms** |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 2477,3 ms | 2650,0 ms | 2507,4 ms | 2519,5 ms | **2507,4 ms** |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27951, Wszystkie 27951 | 1236,3 ms | 1308,8 ms | 1184,7 ms | 1194,6 ms | **1236,3 ms** |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44627, Wszystkie 44627 | 1159,2 ms | 1182,3 ms | 1099,1 ms | 1114,1 ms | **1159,2 ms** |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 102, Wszystkie 102 | 26,6 ms | 27,9 ms | 64,5 ms | 65,7 ms | **64,5 ms** |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 1503,9 ms | 1751,5 ms | 1394,6 ms | 1418,4 ms | **1503,9 ms** |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6375, Wszystkie 6375 | 1646,4 ms | 1665,1 ms | 1710,8 ms | 1814,0 ms | **1710,8 ms** |
| Katalog, 30 dni | 21101 wierszy celów, 7147 celów, 50 na stronie; Inwestycyjne 11301, Wszystkie 14110 | 278,0 ms | 283,7 ms | 255,8 ms | 262,2 ms | **278,0 ms** |
| Katalog, 7 dni | 4849 wierszy celów, 2204 celów, 50 na stronie; Inwestycyjne 2635, Wszystkie 3290 | 57,2 ms | 60,3 ms | 57,0 ms | 59,7 ms | **57,2 ms** |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21101 wierszy celów, 939 celów, 50 na stronie; Inwestycyjne 1952, Wszystkie 1952 | 197,2 ms | 208,6 ms | 185,5 ms | 186,4 ms | **197,2 ms** |

## Kalibracja przelicznika produkcja/sonda (tymczasowa, tylko przed zmianą odczytu)

Produkcja: `Execution Time` z `EXPLAIN (ANALYZE, BUFFERS)` (frame, „Weryfikacja na produkcji”, 2026-12-09). Sonda: czas klienta tych samych zapytań, mediana z 10 wykonań; zawiera przesłanie wierszy, więc przelicznik jest raczej zaniżony.

| Zapytanie | Wynik | Produkcja | Sonda, plan niestandardowy | Przelicznik | Sonda, plan ogólny | Przelicznik |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| `TARGET_STANCES`, 30 dni (strumień) | 21101 wierszy celów | 327,0–372,0 ms | 172,3 ms | 1,90–2,16 | 162,2 ms | 2,02–2,29 |
| `PERIOD_COUNTS`, 30 dni | Inwestycyjne 11301, Wszystkie 14110 | 105,0–158,0 ms | 54,3 ms | 1,93–2,91 | 47,4 ms | 2,22–3,34 |

Przelicznik łączny: (349,5 + 131,5) / (167,3 + 50,8) = **2,21** (mediana sondy każdego zapytania to średnia median obu trybów planu); w planie niestandardowym 2,12, w planie ogólnym 2,30.

calibration_factor: 2.21

Czas sondy: dane 33 s, pomiar 313 s.

## Decyzja właściciela o przeliczniku (2026-12-09)

Przelicznik wyszedł 2,21 (trzy uruchomienia: 2,19, 2,22, 2,21), poza przedziałem 3–5 z planu (kryterium 1.4). Jednorazowy `EXPLAIN (ANALYZE, BUFFERS)` po stronie serwera sondy dał ok. 158 ms dla `TARGET_STANCES` i ok. 56 ms dla `PERIOD_COUNTS`, więc różnicy wobec planu nie robi przesyłanie wierszy do klienta. Ta maszyna liczy te zapytania ok. 2,2 raza szybciej niż produkcja, a nie 4 razy.

Właściciel wybrał wariant A: próg sondy w fazie 3 to miara podzielona przez zmierzony przelicznik, 1000 ms / 2,21 ≈ **450 ms** lokalnie (zamiast 250 ms = 1000 / 4). Miara z frame (ok. 1 s czasu serwera na trasę na produkcji, także przy ok. 200 tys. postów) zostaje bez zmian. Kryterium 1.4 jest spełnione zapisem faktycznego przelicznika w tym dowodzie.
