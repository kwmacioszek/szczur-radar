# Koszt odczytu listy, wyszukiwania i katalogu (target-projection, S-56)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-11T09:54:53.730738Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `297678e4ae74b92a1eff278bbfa86ee289ef9640` (gałąź `feature/post-content-search`) z niezacommitowanymi zmianami.

## Dane

Posty po 480 na dzień warszawski przez 425 dni do 2026-12-08 („dziś” to 2026-12-09), generator z ziarnem 20261209:

- posty: 204 000, z nich `assessed` 200 030, `stored` 2 019, `failed` 1 951 (2 % nieocenionych, `failed` po jednej nieudanej próbie);
- najnowsza ocena `ok` posta `assessed`: 8 % prefiltr, 12 % `not_investment_related`, 25 % inwestycyjne bez celów (z nich 20 % `unclear`), 55 % z 1–6 celami (średnio 2,75), każdy cel z własnym twierdzeniem; ok. 3 % postów ocenionych przez model ma wcześniejszą, nieudaną próbę;
- oceny: 207 383 prób, z nich `ok` 200 030; średnio `pg_column_size(output)` 647,7 B (ocen `ok`), wiersz oceny 1918,0 B (produkcja: 596 B i ok. 1,5 kB); `posts` 528 MB, `assessments` 449 MB z TOAST i indeksami;
- teksty postów (prawdziwe, zanonimizowane: Wykop z zestawu złotego `posts.json`, Reddit z `src/test/resources/measurement/search-corpus`; ciągi 4–14 kolejnych słów korpusu do długości wylosowanej z długości próbek): 22 559 postów z Reddita (11,1 %, `0.11`), każdy z tytułem (z tytułem razem 22 559); średnia treść Wykopu 127,0 znaku (produkcja 133,0); znaki tytułu i treści razem 55 099 749 (produkcja 7,0 mln przy 25 007 postach); 911 postów z rzadkim słowem `Żabka`, `ŻABKA`, `żabka` (0,4 %; szukane jako `zabka`); indeks `ix_posts_search_trgm` 170 MB.
- cytaty celów: 23 % jednorazowych fraz, reszta z 3000 nazw o rozkładzie potęgowym rangi (log-jednostajnym), w czterech pisowniach: jak w nazwie, małymi literami, z `#` i wielkimi literami (jeden klucz). Wiersze celów w całej historii: 301 743;
- fakty ocen (`posts.investment`, `post_targets`) zapisane po danych poleceniami backfillu migracji V17, czytanymi z `db/migration/V17__post_facts.sql`: posty z faktami 200 030, wiersze `post_targets` 301 743.

Wartości filtrów (udział w wierszach celów całej historii):

- rzadkie `q`: `Szyrapelo` (nazwa rangi 4): 6 472 (2,1 %);
- szerokie `q`: `ra`: 31 472 (10,4 %);
- `q` bez trafień: `Xiaomi`: 0;
- rodzaj i kierunek: `company` i `bullish`: 55 222 (18,3 %);
- tydzień dat: 2026-12-02…2026-12-08;
- wyszukiwania (`search`): słowa `zabka` (rzadkie), `xiaomiq` (bez trafień), `jest` (częste), `market` (średnie), `usd`, dwa, pięć i dziesięć słów, `s&p`, `ai` i `na` (bez słowa, które znajdzie indeks: ścieżka bez indeksu, bez bramki).

Kształt okna katalogu (zakres „Inwestycyjne”, do 2026-12-08):

| Okno | Posty (inwest. / wszystkie) | Wiersze celów | Cele (klucze) |
| --- | ---: | ---: | ---: |
| 30 dni | 11 281 / 14 124 | 21 244 | 7 133 |
| 7 dni | 2 677 / 3 300 | 5 097 | 2 286 |

Okno 30 dni sprawdzone przed pomiarem: wiersze celów 19 000–24 000, klucze 6 500–8 500 (produkcja 2026-12-09: 21 867 i 7 583).

## Stan bazy i pomiar

- Przed pomiarem `VACUUM ANALYZE`, po nim zmiana (`UPDATE … updated_at`) najnowszych 85 dni postów: 40 800 postów (najgorszy stan mapy widoczności); autovacuum wyłączony, więc ten stan trwa do końca.
- Zapytania: stałe `PostRepository` z wartościami, które wiążą `findAssessedPage`, `findTargetStances` i `countPublishedIn`, jako parametry polecenia przygotowanego na serwerze (pgjdbc `prepareThreshold=1`; każde wystąpienie parametru nazwanego osobno, jak wysyła Hibernate).
- Trasa wyszukiwania: jedno polecenie (`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` albo z warunkiem celu `SEARCH_TARGET_FEED`, jak wybiera `findSearchedPage`) daje identyfikatory strony i liczniki obu zakresów z jednego przejścia, potem posty strony czytane po kluczu.
- Trasa listy: strona (50 postów) i liczniki obu zakresów, bez warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` (jedna liczba obu zakresów). Trasa katalogu: jedna transakcja, strumień wierszy celów (`TARGET_STANCES`, fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.
- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09).

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) | Bramka |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 201,0 ms | 268,6 ms | 115,9 ms | 128,5 ms | **201,0 ms** | 892,5 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 198,6 ms | 264,7 ms | 116,1 ms | 117,1 ms | **198,6 ms** | 895,0 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 119,6 ms | 186,7 ms | 116,6 ms | 178,6 ms | **119,6 ms** | 1220,0 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 110,9 ms | 179,8 ms | 105,6 ms | 172,1 ms | **110,9 ms** | 2507,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 117,8 ms | 184,1 ms | 112,8 ms | 177,0 ms | **117,8 ms** | 1236,3 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 92,5 ms | 109,9 ms | 99,7 ms | 103,8 ms | **99,7 ms** | 1159,2 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 94,2 ms | 98,0 ms | 85,9 ms | 87,5 ms | **94,2 ms** | 64,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 282,7 ms | 294,5 ms | 189,3 ms | 196,0 ms | **282,7 ms** | 1503,9 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 118,3 ms | 183,5 ms | 111,0 ms | 179,7 ms | **118,3 ms** | 1710,8 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 70,2 ms | 75,7 ms | 69,0 ms | 72,4 ms | **70,2 ms** | 278,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 24,7 ms | 28,7 ms | 25,3 ms | 38,1 ms | **25,3 ms** | 57,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 50,5 ms | 55,2 ms | 49,5 ms | 54,9 ms | **50,5 ms** | 197,2 ms | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,2 ms | 4,6 ms | 4,8 ms | 5,6 ms | **4,8 ms** | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,3 ms | 1,3 ms | 1,1 ms | 1,4 ms | **1,3 ms** | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,1 ms | 76,4 ms | 67,8 ms | 75,7 ms | **67,8 ms** | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 137,0 ms | 158,7 ms | 151,3 ms | 169,3 ms | **151,3 ms** | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 52,8 ms | 55,4 ms | 58,6 ms | 60,7 ms | **58,6 ms** | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 197,2 ms | 202,1 ms | 202,9 ms | 325,0 ms | **202,9 ms** | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 253,5 ms | 313,4 ms | 263,9 ms | 341,5 ms | **263,9 ms** | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 341,2 ms | 370,7 ms | 349,3 ms | 370,1 ms | **349,3 ms** | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 1,7 ms | 1,9 ms | 3,0 ms | 3,2 ms | **3,0 ms** | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,6 ms | 126,8 ms | 67,8 ms | 70,4 ms | **67,8 ms** | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 97,6 ms | 99,6 ms | 93,1 ms | 101,3 ms | **97,6 ms** | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 439,1 ms | 498,6 ms | 289,3 ms | 293,9 ms | **439,1 ms** | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 231,2 ms | 1000,2 ms | 308,4 ms | 377,9 ms | **308,4 ms** | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 206,1 ms | 219,4 ms | 346,8 ms | 590,5 ms | **346,8 ms** | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 224,6 ms | 276,4 ms | 313,3 ms | 417,6 ms | **313,3 ms** | — | bez bramki |

Próg: 450 ms gorszej mediany tras w bramce. Każda trasa w bramce się mieści. Bez bramki (wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10, czytają teksty wszystkich postów filtra): Wyszukiwanie, `s&p`, bez słowa dla indeksu: 308,4 ms; Wyszukiwanie, `ai`, bez słowa dla indeksu: 346,8 ms; Wyszukiwanie, `na`, bez słowa dla indeksu: 313,3 ms.

Czas sondy: dane 92 s, pomiar 113 s.

## Trasy bez bramki wobec researchu

Wyłączenie z bramki (decyzja właściciela z 2026-12-10) oparto na pomiarze z researchu (`evidence/search-200k-one-pass-E-F.md`): słowa bez ciągu 3 liter lub cyfr czytały wszystkie teksty w 417–451 ms (204 tys. postów, 5 miejsc na słowa, bez osłony pustego miejsca).

| Trasa | Research (5 miejsc) | Ten pomiar (10 miejsc z osłoną `= ''`, realistyczne teksty) |
|---|---|---|
| `s&p` | 417–451 ms | 308,4 ms |
| `ai` | 417–451 ms | 346,8 ms |
| `na` | 417–451 ms | 313,3 ms |

Wszystkie trzy mieszczą się dziś w 450 ms, ale zostają poza bramką: ich koszt rośnie liniowo z liczbą postów (skan wszystkich tekstów), a nie z liczbą trafień.

Uwaga o warunkach: pierwszy, próbny przebieg sondy (agent fazy 2) biegł na obciążonej maszynie (równoległe testy E2E i obcy kontener Playwright pod emulacją amd64; load average 8–15) i przekroczył 450 ms także na starych trasach bez wyszukiwania (640–755 ms wobec 208–301 ms w `control-read-cost.md`). Ten raport pochodzi z przebiegu uruchomionego dopiero przy 0 innych kontenerach i load average 3,8.
