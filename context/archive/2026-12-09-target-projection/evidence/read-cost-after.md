# Koszt odczytu listy i katalogu (target-projection)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-09T16:10:07.391738Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `42e5c123f67f594b8c43d58c90b960ec064de7d8` (gałąź `feature/target-projection`) z niezacommitowanymi zmianami.

## Dane

Posty po 480 na dzień warszawski przez 425 dni do 2026-12-08 („dziś” to 2026-12-09), generator z ziarnem 20261209:

- posty: 204 000, z nich `assessed` 199 982, `stored` 2 063, `failed` 1 955 (2 % nieocenionych, `failed` po jednej nieudanej próbie);
- najnowsza ocena `ok` posta `assessed`: 8 % prefiltr, 12 % `not_investment_related`, 25 % inwestycyjne bez celów (z nich 20 % `unclear`), 55 % z 1–6 celami (średnio 2,75), każdy cel z własnym twierdzeniem; ok. 3 % postów ocenionych przez model ma wcześniejszą, nieudaną próbę;
- oceny: 207 492 prób, z nich `ok` 199 982; średnio `pg_column_size(output)` 634,5 B (ocen `ok`), wiersz oceny 1848,5 B (produkcja: 596 B i ok. 1,5 kB); `posts` 297 MB, `assessments` 435 MB z TOAST i indeksami;
- cytaty celów: 23 % jednorazowych fraz, reszta z 3000 nazw o rozkładzie potęgowym rangi (log-jednostajnym), w czterech pisowniach: jak w nazwie, małymi literami, z `#` i wielkimi literami (jeden klucz). Wiersze celów w całej historii: 302 506;
- fakty ocen (`posts.investment`, `post_targets`) zapisane po danych poleceniami backfillu migracji V17, czytanymi z `db/migration/V17__post_facts.sql`: posty z faktami 199 982, wiersze `post_targets` 302 506.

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
- Trasa listy: strona (50 postów) i liczniki obu zakresów, bez warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` (jedna liczba obu zakresów). Trasa katalogu: jedna transakcja, strumień wierszy celów (`TARGET_STANCES`, fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.
- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09).

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 203,4 ms | 277,4 ms | 146,0 ms | 166,4 ms | **203,4 ms** | 892,5 ms |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 206,1 ms | 276,9 ms | 127,9 ms | 140,4 ms | **206,1 ms** | 895,0 ms |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6375, Wszystkie 6375 | 123,2 ms | 182,4 ms | 113,2 ms | 177,6 ms | **123,2 ms** | 1220,0 ms |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 115,4 ms | 177,8 ms | 108,1 ms | 164,3 ms | **115,4 ms** | 2507,4 ms |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27951, Wszystkie 27951 | 121,9 ms | 181,1 ms | 113,3 ms | 179,1 ms | **121,9 ms** | 1236,3 ms |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44627, Wszystkie 44627 | 88,7 ms | 102,1 ms | 100,6 ms | 111,0 ms | **100,6 ms** | 1159,2 ms |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 102, Wszystkie 102 | 92,5 ms | 100,0 ms | 78,6 ms | 96,8 ms | **92,5 ms** | 64,5 ms |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 291,6 ms | 361,8 ms | 196,0 ms | 265,8 ms | **291,6 ms** | 1503,9 ms |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6375, Wszystkie 6375 | 119,3 ms | 190,4 ms | 116,6 ms | 187,8 ms | **119,3 ms** | 1710,8 ms |
| Katalog, 30 dni | 21101 wierszy celów, 7147 celów, 50 na stronie; Inwestycyjne 11301, Wszystkie 14110 | 71,0 ms | 75,5 ms | 69,3 ms | 74,5 ms | **71,0 ms** | 278,0 ms |
| Katalog, 7 dni | 4849 wierszy celów, 2204 celów, 50 na stronie; Inwestycyjne 2635, Wszystkie 3290 | 24,3 ms | 28,0 ms | 25,2 ms | 28,8 ms | **25,2 ms** | 57,2 ms |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21101 wierszy celów, 939 celów, 50 na stronie; Inwestycyjne 1952, Wszystkie 1952 | 50,2 ms | 56,6 ms | 51,8 ms | 54,0 ms | **51,8 ms** | 197,2 ms |

Próg: 450 ms gorszej mediany. Każda trasa się mieści.

Czas sondy: dane 49 s, pomiar 45 s.
