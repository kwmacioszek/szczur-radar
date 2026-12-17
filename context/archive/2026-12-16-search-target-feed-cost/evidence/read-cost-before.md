# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58, target-exact-feed-filter)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-16T11:17:29.247497Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `0bb1e748b3e0ca58de9fbb9d2d88c0dd04c02d54` (gałąź `feature/search-target-feed-cost`) z niezacommitowanymi zmianami.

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
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 204,6 ms | 266,4 ms | 117,1 ms | 150,9 ms | **204,6 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 204,4 ms | 266,9 ms | 117,6 ms | 127,6 ms | **204,4 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 150,5 ms | 192,9 ms | 148,0 ms | 190,2 ms | **150,5 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 111,3 ms | 183,4 ms | 100,4 ms | 108,6 ms | **111,3 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 106,8 ms | 174,0 ms | 102,0 ms | 170,9 ms | **106,8 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 92,7 ms | 115,5 ms | 101,7 ms | 106,4 ms | **101,7 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 92,5 ms | 102,5 ms | 85,1 ms | 93,8 ms | **92,5 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 289,1 ms | 300,0 ms | 191,2 ms | 201,4 ms | **289,1 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 181,8 ms | 203,1 ms | 113,4 ms | 180,5 ms | **181,8 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 66,4 ms | 71,0 ms | 65,9 ms | 67,6 ms | **66,4 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 25,2 ms | 26,4 ms | 25,6 ms | 26,2 ms | **25,6 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 61,8 ms | 62,7 ms | 61,9 ms | 64,7 ms | **61,9 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 38,9 ms | 42,1 ms | 38,0 ms | 38,7 ms | **38,9 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 18,5 ms | 19,7 ms | 19,3 ms | 19,9 ms | **19,3 ms** | — | — | w bramce |
| Katalog, jeden dzień | 671 wierszy celów, 410 celów, 50 na stronie; Inwestycyjne 393, Wszystkie 470 | 13,1 ms | 13,8 ms | 13,6 ms | 14,6 ms | **13,6 ms** | — | — | w bramce |
| Karta celu, jeden dzień, częsty cel | 671 wierszy celów, 40 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 13,5 ms | 15,5 ms | 14,1 ms | 14,8 ms | **14,1 ms** | — | — | w bramce |
| Przegląd dnia | 671 wierszy celów, 410 celów, 662 stanowisk, 3 kart, 9 wypowiedzi, 0 ostrożnych stanowisk; Inwestycyjne 393, Wszystkie 470, 2 źródeł; wcześniejszy dzień — | 15,8 ms | 18,4 ms | 17,1 ms | 20,8 ms | **17,1 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,7 ms | 5,8 ms | 4,6 ms | 5,8 ms | **4,7 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,2 ms | 1,2 ms | 1,1 ms | 1,2 ms | **1,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,7 ms | 88,3 ms | 68,4 ms | 84,1 ms | **68,4 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 138,8 ms | 158,4 ms | 142,5 ms | 167,8 ms | **142,5 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 50,0 ms | 51,1 ms | 58,0 ms | 60,8 ms | **58,0 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 175,1 ms | 193,5 ms | 181,7 ms | 201,4 ms | **181,7 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 242,3 ms | 252,0 ms | 247,9 ms | 265,7 ms | **247,9 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 338,7 ms | 363,7 ms | 345,3 ms | 366,4 ms | **345,3 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 2,0 ms | 2,3 ms | 3,3 ms | 3,8 ms | **3,3 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 63,2 ms | 142,8 ms | 95,8 ms | 134,8 ms | **95,8 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 98,3 ms | 173,7 ms | 94,1 ms | 101,9 ms | **98,3 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 408,9 ms | 702,3 ms | 207,4 ms | 281,9 ms | **408,9 ms** | — | — | w bramce |
| Lista od najstarszych, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 200,3 ms | 271,1 ms | 123,8 ms | 133,6 ms | **200,3 ms** | — | — | w bramce |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 280,1 ms | 504,2 ms | 179,3 ms | 190,2 ms | **280,1 ms** | — | — | w bramce |
| Lista od najstarszych, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 95,0 ms | 106,7 ms | 98,0 ms | 106,2 ms | **98,0 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 58,7 ms | 73,3 ms | 70,1 ms | 72,3 ms | **70,1 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 59,1 ms | 61,1 ms | 70,9 ms | 75,1 ms | **70,9 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 231,7 ms | 244,5 ms | 309,5 ms | 384,8 ms | **309,5 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 209,4 ms | 217,1 ms | 290,4 ms | 381,1 ms | **290,4 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 212,5 ms | 221,6 ms | 305,8 ms | 376,0 ms | **305,8 ms** | — | — | bez bramki |
| Lista, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 13,1 ms | 15,1 ms | 84,9 ms | 105,2 ms | **84,9 ms** | — | — | w bramce |
| Lista, rzadki `target` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 6,9 ms | 58,2 ms | 86,0 ms | 104,4 ms | **86,0 ms** | — | — | w bramce |
| Lista, rzadki `target` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 4,7 ms | 8,1 ms | 48,3 ms | 94,8 ms | **48,3 ms** | — | — | w bramce |
| Wyszukiwanie, `jest` i częsty `target` | 50 postów na stronie; Inwestycyjne 1585, Wszystkie 1585 | 354,6 ms | 394,1 ms | 89,4 ms | 106,1 ms | **354,6 ms** | — | — | w bramce |
| Lista, daleka strona z częstym `target` (strona 40) | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 14,7 ms | 16,5 ms | 89,6 ms | 101,2 ms | **89,6 ms** | — | — | w bramce |
| Lista od najstarszych, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 13,1 ms | 16,1 ms | 92,7 ms | 102,5 ms | **92,7 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 881, Wszystkie 881 | 593,0 ms | 910,5 ms | 248,1 ms | 291786,9 ms | **593,0 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), sam rodzaj | 50 postów na stronie; Inwestycyjne 1699, Wszystkie 1699 | 589,3 ms | 676,1 ms | 550,1 ms | 610,7 ms | **589,3 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, sam rodzaj | 50 postów na stronie; Inwestycyjne 7124, Wszystkie 7124 | 258,0 ms | 1724,5 ms | 401,7 ms | 850,1 ms | **401,7 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 206, Wszystkie 206 | 394,0 ms | 611,5 ms | 197,4 ms | 246,2 ms | **394,0 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 21498, Wszystkie 21498 | 401,7 ms | 489,6 ms | 194,3 ms | 230,2 ms | **401,7 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, sam rodzaj | 50 postów na stronie; Inwestycyjne 42200, Wszystkie 42200 | 279,2 ms | 335,4 ms | 402,0 ms | 410,4 ms | **402,0 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 17557, Wszystkie 17557 | 390,2 ms | 398,5 ms | 197,3 ms | 199,4 ms | **390,2 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, sam rodzaj | 50 postów na stronie; Inwestycyjne 34571, Wszystkie 34571 | 287,7 ms | 297,5 ms | 404,9 ms | 416,5 ms | **404,9 ms** | — | — | w bramce |

Czas sondy: dane 98 s, pomiar 513 s.

## Ocena (search-target-feed-cost, faza 1)

Bieg bez `-Dcost.threshold` na niezmienionych zapytaniach (`SEARCH_TARGET_FEED`, JIT włączony), z ośmioma nowymi trasami w bramce. Poza bramką są nadal dokładnie trzy trasy: `s&p`, `ai` i `na` bez warunku celu.

Ponad 450 ms (gorsza mediana) są dwie trasy, obie nowe i obie zgodnie z planem:

- dziesięć słów, rodzaj i kierunek: 593,0 ms (plan niestandardowy);
- dziesięć słów, sam rodzaj: 589,3 ms (plan niestandardowy; ogólny 550,1 ms).

Zgodność z pomiarem psql (`research.md`, „Uzupełnienie z planowania”, i `reviews/plan-review.md`), gorsza mediana w ms:

| Trasa | psql | Sonda |
| --- | ---: | ---: |
| `jest`, rodzaj i kierunek (#217) | 386,3 | 408,9 |
| `jest`, częsty `target` | 350,6 | 354,6 |
| `market`, rzadkie `q` | 94,2 | 98,3 |
| dziesięć słów, rodzaj i kierunek | 597,1 | 593,0 |
| dziesięć słów, sam rodzaj | 595,1 | 589,3 |
| `jest`, sam rodzaj | 386,5 | 401,7 |
| `zabka`, rodzaj i kierunek | 396,9 | 394,0 |
| `na`, rodzaj i kierunek | 383,4 | 401,7 |
| `na`, sam rodzaj | 415,5 | 402,0 |
| `nie`, rodzaj i kierunek | 396,8 | 390,2 |
| `nie`, sam rodzaj | 416,2 | 404,9 |

Różnice mieszczą się w ok. 5 %; sonda dolicza odczyt postów strony po kluczu, którego psql nie mierzy. Przyczyna z `research.md` jest więc potwierdzona przez JDBC w obu planach.

Zastrzeżenie: jedno wykonanie planu ogólnego trasy „dziesięć słów, rodzaj i kierunek” trwało 291 786,9 ms (maksimum w tabeli). To zawieszenie odczytu pliku w kontenerze opisane w `research.md` („Zastrzeżenie do pomiaru”). Mediana tej trasy (248,1 ms) zgadza się z psql (237–248 ms), więc bieg nie był powtarzany, choć przez to zawieszenie trwał dłużej niż 15 minut.
