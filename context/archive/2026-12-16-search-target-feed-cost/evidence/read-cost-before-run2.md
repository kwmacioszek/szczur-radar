# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58, target-exact-feed-filter)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-16T12:11:42.825361Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `a9ff68e51ecba585eaf998f925a265d0a4f42b68` (gałąź `HEAD`).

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
- `target` (klucz, `post_targets.target_key`; udział w wierszach `post_targets`): częsty `łęto` (nazwa rangi 1): 19 949 (6,6 %), rzadki `szyrapelo` (rangi 4): 6 472 (2,1 %);
- szerokie `q`: `ra`: 31 472 (10,4 %);
- `q` bez trafień: `Xiaomi`: 0;
- rodzaj i kierunek: `company` i `bullish`: 55 222 (18,3 %);
- tydzień dat: 2026-12-02…2026-12-08;
- wyszukiwania (`search`): słowa `zabka` (rzadkie), `xiaomiq` (bez trafień), `jest` (częste), `market` (średnie), `nie` (szerokie), `usd`, dwa, pięć i dziesięć słów, `s&p`, `ai` i `na` (bez słowa, które znajdzie indeks: bez warunku celu ścieżka bez indeksu, bez bramki; z warunkiem celu w bramce).

Kształt okna katalogu (zakres „Inwestycyjne”, do 2026-12-08):

| Okno | Posty (inwest. / wszystkie) | Wiersze celów | Cele (klucze) |
| --- | ---: | ---: | ---: |
| 30 dni | 11 281 / 14 124 | 21 244 | 7 133 |
| 7 dni | 2 677 / 3 300 | 5 097 | 2 286 |

Okno 30 dni sprawdzone przed pomiarem: wiersze celów 19 000–24 000, klucze 6 500–8 500 (produkcja 2026-12-09: 21 867 i 7 583).

## Stan bazy i pomiar

- Przed pomiarem `VACUUM ANALYZE`, po nim zmiana (`UPDATE … updated_at`) najnowszych 85 dni postów: 40 800 postów (najgorszy stan mapy widoczności); autovacuum wyłączony, więc ten stan trwa do końca.
- Zapytania: stałe `PostRepository` i `AssessmentRepository` z wartościami, które wiążą `findAssessedPage`, `findTargetStances`, `countPublishedIn`, `findCardPosts` i `findLatestOk`, jako parametry polecenia przygotowanego na serwerze (pgjdbc `prepareThreshold=1`; każde wystąpienie parametru nazwanego osobno, jak wysyła Hibernate).
- Trasa wyszukiwania: jedno polecenie (`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` albo z warunkiem celu `SEARCH_TARGET_FEED`, jak wybiera `findSearchedPage`) daje identyfikatory strony i liczniki obu zakresów z jednego przejścia, potem posty strony czytane po kluczu.
- Trasy „od najstarszych” (S-54): ten sam wybór z tekstami `_OLDEST` (`FEED_PAGE_OLDEST`, `TARGET_FEED_PAGE_OLDEST`, `SEARCH_FEED_INDEXED_OLDEST` i inne: oba `ORDER BY` rosnąco w obu kolumnach), jak wybiera repozytorium według `PostOrder`; liczniki te same co „od najnowszych”.
- Trasa listy: strona (50 postów) i liczniki obu zakresów, bez warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` (jedna liczba obu zakresów; warunek celu to `q`, rodzaj, kierunek albo klucz `target`, równy `post_targets.target_key`, a pusty warunek klucza jest w każdym tekście z warunkiem celu). Trasa katalogu: jedna transakcja, strumień wierszy celów (`TARGET_STANCES`, fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON. Trasa karty celu: jedna transakcja `REPEATABLE READ`, ten sam strumień do `TargetTally.card` (klucz częstego celu, nazwy rangi 1, albo rzadkiego, rangi 4), potem szczegóły 20 najnowszych postów (`CARD_POSTS`) i ich najnowsze oceny `ok` (`LATEST_WITH_STATUS`, każda kolumna, JSON wyniku czytany), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.
- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09); „Po target-projection”: w raporcie po niej (`context/archive/2026-12-09-target-projection/evidence/read-cost-after.md`), przed dwiema kolumnami więcej w `TARGET_STANCES` (S-58); „—” dla trasy mierzonej dopiero teraz.

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) | Po target-projection (gorsza mediana) | Bramka |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 205,7 ms | 271,1 ms | 120,7 ms | 125,4 ms | **205,7 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 204,4 ms | 266,0 ms | 121,3 ms | 145,7 ms | **204,4 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 181,5 ms | 196,2 ms | 118,9 ms | 191,0 ms | **181,5 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 119,9 ms | 175,4 ms | 99,9 ms | 122,9 ms | **119,9 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 151,5 ms | 179,6 ms | 116,7 ms | 177,2 ms | **151,5 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 91,9 ms | 100,7 ms | 101,7 ms | 117,6 ms | **101,7 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 91,1 ms | 107,4 ms | 86,3 ms | 97,6 ms | **91,1 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 287,6 ms | 299,4 ms | 198,6 ms | 227,5 ms | **287,6 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 178,1 ms | 197,3 ms | 115,2 ms | 183,1 ms | **178,1 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 70,0 ms | 82,8 ms | 66,6 ms | 82,7 ms | **70,0 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 25,3 ms | 26,6 ms | 25,7 ms | 28,4 ms | **25,7 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 63,7 ms | 69,2 ms | 62,4 ms | 67,1 ms | **63,7 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 39,7 ms | 45,8 ms | 38,2 ms | 43,4 ms | **39,7 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 19,1 ms | 20,5 ms | 19,4 ms | 20,5 ms | **19,4 ms** | — | — | w bramce |
| Katalog, jeden dzień | 671 wierszy celów, 410 celów, 50 na stronie; Inwestycyjne 393, Wszystkie 470 | 13,4 ms | 14,1 ms | 13,7 ms | 14,7 ms | **13,7 ms** | — | — | w bramce |
| Karta celu, jeden dzień, częsty cel | 671 wierszy celów, 40 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 13,7 ms | 14,6 ms | 14,1 ms | 14,9 ms | **14,1 ms** | — | — | w bramce |
| Przegląd dnia | 671 wierszy celów, 410 celów, 662 stanowisk, 3 kart, 9 wypowiedzi, 0 ostrożnych stanowisk; Inwestycyjne 393, Wszystkie 470, 2 źródeł; wcześniejszy dzień — | 16,3 ms | 19,0 ms | 16,0 ms | 16,5 ms | **16,3 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,3 ms | 5,7 ms | 4,5 ms | 5,3 ms | **4,5 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,2 ms | 1,2 ms | 1,0 ms | 1,1 ms | **1,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 57,3 ms | 78,9 ms | 68,8 ms | 73,0 ms | **68,8 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 148,6 ms | 168,6 ms | 164,4 ms | 205,3 ms | **164,4 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 50,0 ms | 51,4 ms | 54,7 ms | 54,9 ms | **54,7 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 180,9 ms | 192,6 ms | 180,5 ms | 203,8 ms | **180,9 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 240,2 ms | 267,6 ms | 259,9 ms | 267,9 ms | **259,9 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 352,5 ms | 405,8 ms | 362,2 ms | 370,8 ms | **362,2 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 2,8 ms | 9,1 ms | 3,4 ms | 4,4 ms | **3,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 57,0 ms | 57,7 ms | 68,3 ms | 68,8 ms | **68,3 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 102,2 ms | 178,9 ms | 93,6 ms | 102,7 ms | **102,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 601,3 ms | 785,9 ms | 195,8 ms | 209,8 ms | **601,3 ms** | — | — | w bramce |
| Lista od najstarszych, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 205,0 ms | 265,0 ms | 132,3 ms | 137,2 ms | **205,0 ms** | — | — | w bramce |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 285,9 ms | 294,7 ms | 200,4 ms | 208,1 ms | **285,9 ms** | — | — | w bramce |
| Lista od najstarszych, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 99,1 ms | 105,6 ms | 101,0 ms | 109,6 ms | **101,0 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 61,9 ms | 78,4 ms | 71,9 ms | 74,8 ms | **71,9 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 61,0 ms | 66,8 ms | 73,1 ms | 74,6 ms | **73,1 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 246,9 ms | 257,9 ms | 317,7 ms | 388,4 ms | **317,7 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 218,8 ms | 222,6 ms | 299,0 ms | 311,1 ms | **299,0 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 220,1 ms | 227,0 ms | 318,5 ms | 390,7 ms | **318,5 ms** | — | — | bez bramki |
| Lista, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 15,6 ms | 17,4 ms | 92,9 ms | 98,2 ms | **92,9 ms** | — | — | w bramce |
| Lista, rzadki `target` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 7,1 ms | 23,2 ms | 89,8 ms | 95,5 ms | **89,8 ms** | — | — | w bramce |
| Lista, rzadki `target` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 5,3 ms | 51,3 ms | 49,7 ms | 92,6 ms | **49,7 ms** | — | — | w bramce |
| Wyszukiwanie, `jest` i częsty `target` | 50 postów na stronie; Inwestycyjne 1585, Wszystkie 1585 | 384,8 ms | 409,1 ms | 92,6 ms | 103,9 ms | **384,8 ms** | — | — | w bramce |
| Lista, daleka strona z częstym `target` (strona 40) | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 16,1 ms | 28,6 ms | 93,6 ms | 100,0 ms | **93,6 ms** | — | — | w bramce |
| Lista od najstarszych, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 15,9 ms | 39,9 ms | 91,7 ms | 168,2 ms | **91,7 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 881, Wszystkie 881 | 613,7 ms | 706,7 ms | 259,8 ms | 268,4 ms | **613,7 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), sam rodzaj | 50 postów na stronie; Inwestycyjne 1699, Wszystkie 1699 | 599,4 ms | 677,3 ms | 557,6 ms | 570,8 ms | **599,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, sam rodzaj | 50 postów na stronie; Inwestycyjne 7124, Wszystkie 7124 | 241,9 ms | 250,6 ms | 397,9 ms | 404,4 ms | **397,9 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 206, Wszystkie 206 | 328,4 ms | 391,6 ms | 191,6 ms | 206,3 ms | **328,4 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 21498, Wszystkie 21498 | 409,0 ms | 501,7 ms | 201,6 ms | 235,9 ms | **409,0 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, sam rodzaj | 50 postów na stronie; Inwestycyjne 42200, Wszystkie 42200 | 308,5 ms | 335,7 ms | 418,5 ms | 441,5 ms | **418,5 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 17557, Wszystkie 17557 | 399,7 ms | 471,4 ms | 203,5 ms | 222,8 ms | **399,7 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, sam rodzaj | 50 postów na stronie; Inwestycyjne 34571, Wszystkie 34571 | 296,3 ms | 302,4 ms | 415,0 ms | 428,7 ms | **415,0 ms** | — | — | w bramce |

Czas sondy: dane 99 s, pomiar 225 s.
