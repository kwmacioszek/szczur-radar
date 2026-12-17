# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58, target-exact-feed-filter)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-16T12:01:01.245218Z.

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
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 197,5 ms | 216,4 ms | 120,6 ms | 124,3 ms | **197,5 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 193,2 ms | 207,5 ms | 119,0 ms | 121,8 ms | **193,2 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 112,1 ms | 180,6 ms | 116,5 ms | 179,4 ms | **116,5 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 96,5 ms | 104,9 ms | 112,4 ms | 178,9 ms | **112,4 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 98,7 ms | 108,2 ms | 116,3 ms | 174,0 ms | **116,3 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 68,0 ms | 95,0 ms | 97,8 ms | 111,8 ms | **97,8 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 49,1 ms | 84,5 ms | 82,5 ms | 94,3 ms | **82,5 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 251,1 ms | 292,2 ms | 194,7 ms | 243,1 ms | **251,1 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 110,1 ms | 190,5 ms | 120,5 ms | 183,3 ms | **120,5 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 69,6 ms | 86,1 ms | 66,2 ms | 76,1 ms | **69,6 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 25,1 ms | 27,3 ms | 25,6 ms | 28,8 ms | **25,6 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 65,8 ms | 97,2 ms | 63,7 ms | 67,4 ms | **65,8 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 40,6 ms | 47,2 ms | 37,1 ms | 41,7 ms | **40,6 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 18,6 ms | 18,9 ms | 19,1 ms | 19,6 ms | **19,1 ms** | — | — | w bramce |
| Katalog, jeden dzień | 671 wierszy celów, 410 celów, 50 na stronie; Inwestycyjne 393, Wszystkie 470 | 13,2 ms | 14,2 ms | 14,0 ms | 14,7 ms | **14,0 ms** | — | — | w bramce |
| Karta celu, jeden dzień, częsty cel | 671 wierszy celów, 40 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 13,5 ms | 14,7 ms | 14,0 ms | 14,8 ms | **14,0 ms** | — | — | w bramce |
| Przegląd dnia | 671 wierszy celów, 410 celów, 662 stanowisk, 3 kart, 9 wypowiedzi, 0 ostrożnych stanowisk; Inwestycyjne 393, Wszystkie 470, 2 źródeł; wcześniejszy dzień — | 16,6 ms | 17,9 ms | 16,0 ms | 16,6 ms | **16,6 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,3 ms | 5,1 ms | 4,8 ms | 5,5 ms | **4,8 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,2 ms | 1,3 ms | 1,1 ms | 1,2 ms | **1,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 57,1 ms | 80,2 ms | 68,4 ms | 68,8 ms | **68,4 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 144,4 ms | 163,4 ms | 152,6 ms | 163,5 ms | **152,6 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 49,9 ms | 52,0 ms | 54,7 ms | 54,9 ms | **54,7 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 193,0 ms | 222,7 ms | 187,6 ms | 207,9 ms | **193,0 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 254,3 ms | 277,0 ms | 266,5 ms | 295,1 ms | **266,5 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 374,5 ms | 383,3 ms | 363,5 ms | 381,9 ms | **374,5 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 2,4 ms | 2,7 ms | 3,4 ms | 4,0 ms | **3,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 61,1 ms | 63,6 ms | 72,3 ms | 75,8 ms | **72,3 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 88,4 ms | 93,5 ms | 83,4 ms | 100,5 ms | **88,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 203,8 ms | 211,9 ms | 184,0 ms | 287,4 ms | **203,8 ms** | — | — | w bramce |
| Lista od najstarszych, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 196,4 ms | 206,8 ms | 133,4 ms | 147,1 ms | **196,4 ms** | — | — | w bramce |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 249,5 ms | 291,8 ms | 198,7 ms | 207,2 ms | **249,5 ms** | — | — | w bramce |
| Lista od najstarszych, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 79,3 ms | 96,3 ms | 98,0 ms | 106,0 ms | **98,0 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 60,1 ms | 62,6 ms | 72,4 ms | 75,2 ms | **72,4 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 62,4 ms | 64,6 ms | 76,7 ms | 106,8 ms | **76,7 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 250,8 ms | 271,2 ms | 307,1 ms | 380,1 ms | **307,1 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 217,4 ms | 221,6 ms | 303,2 ms | 380,8 ms | **303,2 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 216,2 ms | 234,7 ms | 306,3 ms | 376,1 ms | **306,3 ms** | — | — | bez bramki |
| Lista, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 14,7 ms | 18,4 ms | 92,9 ms | 99,3 ms | **92,9 ms** | — | — | w bramce |
| Lista, rzadki `target` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 7,4 ms | 11,0 ms | 86,8 ms | 94,4 ms | **86,8 ms** | — | — | w bramce |
| Lista, rzadki `target` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 5,9 ms | 46,8 ms | 81,0 ms | 91,7 ms | **81,0 ms** | — | — | w bramce |
| Wyszukiwanie, `jest` i częsty `target` | 50 postów na stronie; Inwestycyjne 1585, Wszystkie 1585 | 104,8 ms | 120,8 ms | 93,2 ms | 100,3 ms | **104,8 ms** | — | — | w bramce |
| Lista, daleka strona z częstym `target` (strona 40) | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 15,8 ms | 17,8 ms | 90,2 ms | 102,7 ms | **90,2 ms** | — | — | w bramce |
| Lista od najstarszych, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 15,5 ms | 34,5 ms | 93,5 ms | 101,0 ms | **93,5 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 881, Wszystkie 881 | 282,2 ms | 301,2 ms | 235,5 ms | 256,5 ms | **282,2 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`), sam rodzaj | 50 postów na stronie; Inwestycyjne 1699, Wszystkie 1699 | 430,1 ms | 692,0 ms | 422,2 ms | 436,2 ms | **430,1 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, sam rodzaj | 50 postów na stronie; Inwestycyjne 7124, Wszystkie 7124 | 95,1 ms | 97,1 ms | 180,8 ms | 192,2 ms | **180,8 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 206, Wszystkie 206 | 201,7 ms | 207,8 ms | 180,2 ms | 192,9 ms | **201,7 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 21498, Wszystkie 21498 | 208,4 ms | 221,6 ms | 189,2 ms | 208,5 ms | **208,4 ms** | — | — | w bramce |
| Wyszukiwanie, `na`, sam rodzaj | 50 postów na stronie; Inwestycyjne 42200, Wszystkie 42200 | 382,0 ms | 386,7 ms | 331,9 ms | 373,3 ms | **382,0 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 17557, Wszystkie 17557 | 207,6 ms | 213,4 ms | 192,5 ms | 202,2 ms | **207,6 ms** | — | — | w bramce |
| Wyszukiwanie, `nie`, sam rodzaj | 50 postów na stronie; Inwestycyjne 34571, Wszystkie 34571 | 333,4 ms | 350,2 ms | 393,7 ms | 397,7 ms | **393,7 ms** | — | — | w bramce |

Próg: 450 ms gorszej mediany tras w bramce. Każda trasa w bramce się mieści. Bez bramki (wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10, czytają teksty wszystkich postów filtra): Wyszukiwanie, `s&p`, bez słowa dla indeksu: 307,1 ms; Wyszukiwanie, `ai`, bez słowa dla indeksu: 303,2 ms; Wyszukiwanie, `na`, bez słowa dla indeksu: 306,3 ms.

Czas sondy: dane 99 s, pomiar 191 s.

## Przed / po (search-target-feed-cost, faza 2)

Gorsza mediana obu planów, w ms. „Przed”: `read-cost-before.md` (commit `a9ff68e5`, `SEARCH_TARGET_FEED`, JIT włączony). „Po”: ten raport (E, G, `jit=off`) i drugi bieg `read-cost-after-run2.md`.

Drugie biegi powstały, bo kryterium 2.5 przy przekroczeniu rozstrzyga drugim biegiem: najpierw powtórzono „po”, a potem „przed” (`read-cost-before-run2.md`, już po obu biegach „po”). W drugim biegu „przed” trasa #217 miała 601,3 ms zamiast 408,9 ms, więc baza tej trasy ma duży rozrzut; tabela podaje niższą wartość.

| Trasa | Przed | Po | Po, bieg 2 |
| --- | ---: | ---: | ---: |
| `market` i rzadkie `q` | 98,3 | 88,4 | 84,1 |
| `jest`, rodzaj i kierunek (#217) | 408,9 | 203,8 | 187,6 |
| `jest` i częsty `target` | 354,6 | 104,8 | 98,6 |
| dziesięć słów, rodzaj i kierunek | 593,0 | 282,2 | 241,6 |
| dziesięć słów, sam rodzaj | 589,3 | 430,1 | 407,4 |
| `jest`, sam rodzaj | 401,7 | 180,8 | 174,8 |
| `zabka`, rodzaj i kierunek | 394,0 | 201,7 | 186,6 |
| `na`, rodzaj i kierunek | 401,7 | 208,4 | 193,7 |
| `na`, sam rodzaj | 402,0 | 382,0 | 354,2 |
| `nie`, rodzaj i kierunek | 390,2 | 207,6 | 195,3 |
| `nie`, sam rodzaj | 404,9 | 393,7 | 379,6 |

Każda trasa w bramce ma ≤ 450 ms w obu biegach, więc sonda z `-Dcost.threshold=450` jest zielona.

**Wzrost trasy bez wyszukiwania (kryterium 2.5 nie przechodzi).** Trasa „Lista, rzadki `target` i tydzień dat” (`TARGET_FEED_PAGE`, tekst bez zmian) w planie ogólnym:

| Bieg | Kod | Plan ogólny |
| --- | --- | ---: |
| przed, bieg 1 | `a9ff68e5`, JIT włączony | 48,3 |
| przed, bieg 2 (`read-cost-before-run2.md`) | `a9ff68e5`, JIT włączony | 49,7 |
| po, bieg 1 | `jit=off` | 81,0 |
| po, bieg 2 | `jit=off` | 82,2 |

Wzrost wynosi ok. +65 % i +32 ms w obu biegach, a jedyną zmianą dotyczącą tej trasy jest `jit=off`. Wartość nadal jest daleko od progu (450 ms) i bliska sąsiednim trasom z `target` w planie ogólnym (82–95 ms). Przekracza jednak kryterium planu: wzrost o ponad 25 % i 25 ms naraz. Że przyczyną jest `jit=off`, to wniosek z porównania biegów; planu (`EXPLAIN`) nie sprawdzono. Pozostałe trasy bez wyszukiwania z warunkiem celu nie przekraczają tego kryterium w żadnym biegu.

**Koszt reguły wyboru.** Reguła nie wie, jak szeroki jest podany rodzaj albo kierunek, więc sam wąski warunek z częstym słowem płaci za każdy post ze słowem: `nie` z rodzajem `unknown` zwalnia z 50 do ok. 399 ms (psql, `reviews/plan-review.md`), w progu. Sonda nie ma trasy z wąskim rodzajem ani z samym kierunkiem; `nie` z `company` (393,7 ms, w bramce) kosztuje prawie tyle samo. Dziesięć częstych polskich słów z `company` zwalnia z 789,7 do 818,7 ms i zostaje ponad progiem (#219).

**Decyzja właściciela (2026-12-16):** `jit=off` zostaje na wszystkich połączeniach API. Wzrost tej trasy do ok. 82 ms jest przyjęty: trasa zostaje daleko od progu 450 ms i na poziomie sąsiednich tras z `target`, a 7 z 11 wyszukiwań z warunkiem celu spadło mniej więcej o połowę lub więcej (pozostałe cztery o 3–27 %). Kryterium 2.5 jest spełnione z tym odstępstwem.
