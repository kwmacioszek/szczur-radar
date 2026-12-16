# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58, target-exact-feed-filter)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-16T12:06:15.689583Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = off (dostępny: f), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `a9ff68e51ecba585eaf998f925a265d0a4f42b68` (gałąź `feature/search-target-feed-cost`) z niezacommitowanymi zmianami.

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
- Trasa wyszukiwania: jedno polecenie (`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` albo z warunkiem celu `SEARCH_TARGET_FEED_INDEXED`, od słowa, gdy warunek celu to sam rodzaj albo sam kierunek i jest słowo dla indeksu (`PostFilter.searchesByWordFirst`), a inaczej `SEARCH_TARGET_FEED`, od celów; jak wybiera `findSearchedPage`) daje identyfikatory strony i liczniki obu zakresów z jednego przejścia, potem posty strony czytane po kluczu.
- Sesje sondy mają ustawienia sesji aplikacji: `options` = `-c jit=off` z `application.properties` (stąd `jit` = off w opisie środowiska).
- Trasy „od najstarszych” (S-54): ten sam wybór z tekstami `_OLDEST` (`FEED_PAGE_OLDEST`, `TARGET_FEED_PAGE_OLDEST`, `SEARCH_FEED_INDEXED_OLDEST` i inne: oba `ORDER BY` rosnąco w obu kolumnach), jak wybiera repozytorium według `PostOrder`; liczniki te same co „od najnowszych”.
- Trasa listy: strona (50 postów) i liczniki obu zakresów, bez warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` (jedna liczba obu zakresów; warunek celu to `q`, rodzaj, kierunek albo klucz `target`, równy `post_targets.target_key`, a pusty warunek klucza jest w każdym tekście z warunkiem celu). Trasa katalogu: jedna transakcja, strumień wierszy celów (`TARGET_STANCES`, fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON. Trasa karty celu: jedna transakcja `REPEATABLE READ`, ten sam strumień do `TargetTally.card` (klucz częstego celu, nazwy rangi 1, albo rzadkiego, rangi 4), potem szczegóły 20 najnowszych postów (`CARD_POSTS`) i ich najnowsze oceny `ok` (`LATEST_WITH_STATUS`, każda kolumna, JSON wyniku czytany), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.
- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09); „Po target-projection”: w raporcie po niej (`context/archive/2026-12-09-target-projection/evidence/read-cost-after.md`), przed dwiema kolumnami więcej w `TARGET_STANCES` (S-58); „—” dla trasy mierzonej dopiero teraz.

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) | Po target-projection (gorsza mediana) | Bramka |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 192,6 ms | 270,1 ms | 136,8 ms | 145,9 ms | **192,6 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 194,6 ms | 203,2 ms | 126,7 ms | 152,7 ms | **194,6 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 104,6 ms | 181,0 ms | 112,8 ms | 186,5 ms | **112,8 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 98,7 ms | 109,0 ms | 111,2 ms | 180,3 ms | **111,2 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 101,1 ms | 109,6 ms | 106,3 ms | 180,8 ms | **106,3 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 72,3 ms | 86,6 ms | 102,0 ms | 112,4 ms | **102,0 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 19,5 ms | 81,3 ms | 81,9 ms | 95,9 ms | **81,9 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 244,9 ms | 296,5 ms | 198,7 ms | 210,1 ms | **244,9 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 103,9 ms | 179,9 ms | 117,6 ms | 185,4 ms | **117,6 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 71,1 ms | 80,4 ms | 69,5 ms | 73,3 ms | **71,1 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 25,2 ms | 26,3 ms | 25,8 ms | 28,0 ms | **25,8 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 64,6 ms | 69,0 ms | 64,0 ms | 66,1 ms | **64,6 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 39,8 ms | 42,3 ms | 39,2 ms | 41,5 ms | **39,8 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 19,1 ms | 21,2 ms | 19,6 ms | 21,0 ms | **19,6 ms** | — | — | w bramce |
| Katalog, jeden dzień | 671 wierszy celów, 410 celów, 50 na stronie; Inwestycyjne 393, Wszystkie 470 | 13,5 ms | 14,5 ms | 13,8 ms | 14,6 ms | **13,8 ms** | — | — | w bramce |
| Karta celu, jeden dzień, częsty cel | 671 wierszy celów, 40 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 13,7 ms | 14,6 ms | 14,5 ms | 17,5 ms | **14,5 ms** | — | — | w bramce |
| Przegląd dnia | 671 wierszy celów, 410 celów, 662 stanowisk, 3 kart, 9 wypowiedzi, 0 ostrożnych stanowisk; Inwestycyjne 393, Wszystkie 470, 2 źródeł; wcześniejszy dzień — | 15,9 ms | 16,6 ms | 16,0 ms | 16,5 ms | **16,0 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,5 ms | 5,0 ms | 4,6 ms | 5,5 ms | **4,6 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,2 ms | 1,2 ms | 1,1 ms | 1,1 ms | **1,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,9 ms | 77,6 ms | 68,4 ms | 76,0 ms | **68,4 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 146,7 ms | 168,8 ms | 156,9 ms | 172,4 ms | **156,9 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 50,1 ms | 60,5 ms | 54,8 ms | 56,0 ms | **54,8 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 186,0 ms | 197,0 ms | 182,6 ms | 200,2 ms | **186,0 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 241,2 ms | 268,0 ms | 249,1 ms | 263,2 ms | **249,1 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 359,4 ms | 373,4 ms | 367,2 ms | 389,0 ms | **367,2 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 3,5 ms | 7,4 ms | 3,5 ms | 4,0 ms | **3,5 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 59,8 ms | 62,2 ms | 74,2 ms | 81,8 ms | **74,2 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 78,0 ms | 103,0 ms | 84,1 ms | 100,6 ms | **84,1 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 187,6 ms | 200,1 ms | 174,5 ms | 186,9 ms | **187,6 ms** | — | — | w bramce |
| Lista od najstarszych, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 196,6 ms | 203,4 ms | 120,7 ms | 127,5 ms | **196,6 ms** | — | — | w bramce |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 252,5 ms | 290,4 ms | 181,8 ms | 185,8 ms | **252,5 ms** | — | — | w bramce |
| Lista od najstarszych, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 79,1 ms | 94,1 ms | 101,4 ms | 110,9 ms | **101,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,5 ms | 58,3 ms | 68,2 ms | 76,4 ms | **68,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 57,3 ms | 61,0 ms | 69,0 ms | 70,1 ms | **69,0 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 229,2 ms | 240,2 ms | 377,5 ms | 498,6 ms | **377,5 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 208,1 ms | 217,1 ms | 312,0 ms | 392,3 ms | **312,0 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 207,1 ms | 216,3 ms | 313,7 ms | 383,4 ms | **313,7 ms** | — | — | bez bramki |
| Lista, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 13,9 ms | 31,2 ms | 94,5 ms | 102,4 ms | **94,5 ms** | — | — | w bramce |
| Lista, rzadki `target` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 5,7 ms | 6,0 ms | 89,5 ms | 99,9 ms | **89,5 ms** | — | — | w bramce |
| Lista, rzadki `target` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 4,6 ms | 49,6 ms | 82,2 ms | 90,6 ms | **82,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest` i częsty `target` | 50 postów na stronie; Inwestycyjne 1585, Wszystkie 1585 | 98,6 ms | 110,8 ms | 87,8 ms | 103,2 ms | **98,6 ms** | — | — | w bramce |
| Lista, daleka strona z częstym `target` (strona 40) | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 14,2 ms | 15,0 ms | 91,7 ms | 106,0 ms | **91,7 ms** | — | — | w bramce |
| Lista od najstarszych, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 13,4 ms | 27,1 ms | 95,7 ms | 102,1 ms | **95,7 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 881, Wszystkie 881 | 241,6 ms | 250,7 ms | 225,6 ms | 242,0 ms | **241,6 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), sam rodzaj | 50 postów na stronie; Inwestycyjne 1699, Wszystkie 1699 | 402,5 ms | 407,8 ms | 407,4 ms | 415,7 ms | **407,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, sam rodzaj | 50 postów na stronie; Inwestycyjne 7124, Wszystkie 7124 | 85,1 ms | 92,3 ms | 174,8 ms | 196,0 ms | **174,8 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 206, Wszystkie 206 | 186,6 ms | 198,4 ms | 175,1 ms | 195,4 ms | **186,6 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 21498, Wszystkie 21498 | 193,7 ms | 201,5 ms | 178,4 ms | 190,8 ms | **193,7 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, sam rodzaj | 50 postów na stronie; Inwestycyjne 42200, Wszystkie 42200 | 354,2 ms | 368,6 ms | 311,5 ms | 320,5 ms | **354,2 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 17557, Wszystkie 17557 | 195,3 ms | 197,8 ms | 182,0 ms | 198,4 ms | **195,3 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, sam rodzaj | 50 postów na stronie; Inwestycyjne 34571, Wszystkie 34571 | 317,7 ms | 331,6 ms | 379,6 ms | 382,9 ms | **379,6 ms** | — | — | w bramce |

Próg: 450 ms gorszej mediany tras w bramce. Każda trasa w bramce się mieści. Bez bramki (wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10, czytają teksty wszystkich postów filtra): Wyszukiwanie, `s&p`, bez słowa dla indeksu: 377,5 ms; Wyszukiwanie, `ai`, bez słowa dla indeksu: 312,0 ms; Wyszukiwanie, `na`, bez słowa dla indeksu: 313,7 ms.

Czas sondy: dane 97 s, pomiar 185 s.
