# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58, target-exact-feed-filter)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-15T10:58:48.344114Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `ea360c7d0f9323b11fd1e1640b697eed20ae4748` (gałąź `feature/target-exact-feed-filter`) z niezacommitowanymi zmianami.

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
- wyszukiwania (`search`): słowa `zabka` (rzadkie), `xiaomiq` (bez trafień), `jest` (częste), `market` (średnie), `usd`, dwa, pięć i dziesięć słów, `s&p`, `ai` i `na` (bez słowa, które znajdzie indeks: ścieżka bez indeksu, bez bramki).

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
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 247,0 ms | 398,5 ms | 151,1 ms | 254,9 ms | **247,0 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 211,2 ms | 596,5 ms | 134,0 ms | 165,8 ms | **211,2 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 154,9 ms | 188,6 ms | 115,4 ms | 181,2 ms | **154,9 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 113,9 ms | 180,4 ms | 106,2 ms | 166,5 ms | **113,9 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 117,3 ms | 179,8 ms | 108,1 ms | 178,4 ms | **117,3 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 88,3 ms | 102,3 ms | 101,3 ms | 105,1 ms | **101,3 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 92,7 ms | 98,5 ms | 87,1 ms | 93,7 ms | **92,7 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 284,8 ms | 290,8 ms | 195,1 ms | 216,5 ms | **284,8 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 178,1 ms | 190,2 ms | 112,5 ms | 177,0 ms | **178,1 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 66,7 ms | 73,8 ms | 67,3 ms | 68,9 ms | **67,3 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 24,8 ms | 26,7 ms | 25,8 ms | 28,0 ms | **25,8 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 62,2 ms | 65,1 ms | 61,8 ms | 63,9 ms | **62,2 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 39,9 ms | 43,1 ms | 38,3 ms | 40,5 ms | **39,9 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 19,5 ms | 23,4 ms | 19,5 ms | 20,7 ms | **19,5 ms** | — | — | w bramce |
| Katalog, jeden dzień | 671 wierszy celów, 410 celów, 50 na stronie; Inwestycyjne 393, Wszystkie 470 | 13,1 ms | 14,0 ms | 13,3 ms | 14,1 ms | **13,3 ms** | — | — | w bramce |
| Karta celu, jeden dzień, częsty cel | 671 wierszy celów, 40 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 14,4 ms | 15,4 ms | 13,9 ms | 15,4 ms | **14,4 ms** | — | — | w bramce |
| Przegląd dnia | 671 wierszy celów, 410 celów, 662 stanowisk, 3 kart, 9 wypowiedzi, 0 ostrożnych stanowisk; Inwestycyjne 393, Wszystkie 470, 2 źródeł; wcześniejszy dzień — | 15,8 ms | 17,8 ms | 15,7 ms | 16,9 ms | **15,8 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,3 ms | 5,6 ms | 4,6 ms | 4,9 ms | **4,6 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,2 ms | 1,2 ms | 1,0 ms | 1,1 ms | **1,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,4 ms | 66,6 ms | 68,5 ms | 69,3 ms | **68,5 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 147,7 ms | 164,5 ms | 159,7 ms | 197,9 ms | **159,7 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 50,7 ms | 52,3 ms | 55,7 ms | 57,8 ms | **55,7 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 195,7 ms | 203,0 ms | 206,2 ms | 217,1 ms | **206,2 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 249,2 ms | 266,6 ms | 260,5 ms | 276,7 ms | **260,5 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 341,8 ms | 360,2 ms | 346,5 ms | 378,5 ms | **346,5 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 2,7 ms | 3,3 ms | 3,1 ms | 4,4 ms | **3,1 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 57,3 ms | 62,7 ms | 68,8 ms | 70,3 ms | **68,8 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 100,1 ms | 104,6 ms | 92,4 ms | 96,1 ms | **100,1 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 395,9 ms | 485,0 ms | 187,5 ms | 190,1 ms | **395,9 ms** | — | — | w bramce |
| Lista od najstarszych, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 202,3 ms | 207,3 ms | 117,1 ms | 126,4 ms | **202,3 ms** | — | — | w bramce |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 253,2 ms | 288,1 ms | 192,8 ms | 250,9 ms | **253,2 ms** | — | — | w bramce |
| Lista od najstarszych, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 94,6 ms | 103,4 ms | 100,5 ms | 102,6 ms | **100,5 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 56,8 ms | 58,9 ms | 68,7 ms | 70,6 ms | **68,7 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 57,6 ms | 59,8 ms | 69,7 ms | 71,9 ms | **69,7 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 232,5 ms | 244,6 ms | 307,8 ms | 371,1 ms | **307,8 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 209,6 ms | 216,0 ms | 303,7 ms | 378,5 ms | **303,7 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 211,2 ms | 232,7 ms | 295,2 ms | 305,5 ms | **295,2 ms** | — | — | bez bramki |
| Lista, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 15,9 ms | 18,4 ms | 92,7 ms | 97,0 ms | **92,7 ms** | — | — | w bramce |
| Lista, rzadki `target` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 5,5 ms | 6,0 ms | 89,1 ms | 93,1 ms | **89,1 ms** | — | — | w bramce |
| Lista, rzadki `target` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 4,2 ms | 5,0 ms | 83,0 ms | 87,5 ms | **83,0 ms** | — | — | w bramce |
| Wyszukiwanie, `jest` i częsty `target` | 50 postów na stronie; Inwestycyjne 1585, Wszystkie 1585 | 320,5 ms | 390,2 ms | 88,2 ms | 101,2 ms | **320,5 ms** | — | — | w bramce |
| Lista, daleka strona z częstym `target` (strona 40) | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 14,5 ms | 16,0 ms | 95,5 ms | 99,9 ms | **95,5 ms** | — | — | w bramce |
| Lista od najstarszych, częsty `target` | 50 postów na stronie; Inwestycyjne 18363, Wszystkie 18363 | 13,4 ms | 17,0 ms | 93,8 ms | 100,3 ms | **93,8 ms** | — | — | w bramce |

Próg: 450 ms gorszej mediany tras w bramce. Każda trasa w bramce się mieści. Bez bramki (wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10, czytają teksty wszystkich postów filtra): Wyszukiwanie, `s&p`, bez słowa dla indeksu: 307,8 ms; Wyszukiwanie, `ai`, bez słowa dla indeksu: 303,7 ms; Wyszukiwanie, `na`, bez słowa dla indeksu: 295,2 ms.

Czas sondy: dane 94 s, pomiar 147 s.

## Ocena (target-exact-feed-filter, faza 2)

Polecenie (z `szczur-radar-api/`, Docker): `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/target-exact-feed-filter/evidence/read-cost-target.md`. Ten plik jest wynikiem drugiego biegu, na wolnej maszynie (kod wyjścia 0). Pierwszy bieg tego samego dnia szedł równolegle z testami E2E SPA i miał zawyżone pierwsze trasy, także te bez warunku celu („Lista, Wszystkie, bez filtra” 443 ms zamiast 211 ms), więc nie jest podstawą oceny.

Bramka zmiany: każda trasa z warunkiem celu, stara i nowa, poza trasą #217, ma gorszą medianę ≤ 450 ms. **Spełniona.**

| Trasa z warunkiem celu | S-54 (`read-cost-order.md`), gorsza mediana | Ta zmiana, gorsza mediana |
| --- | ---: | ---: |
| Lista, rzadkie `q` | 118,9 ms | 154,9 ms |
| Lista, `q` bez trafień | 118,3 ms | 113,9 ms |
| Lista, szerokie `q` | 116,3 ms | 117,3 ms |
| Lista, rodzaj i kierunek | 100,7 ms | 101,3 ms |
| Lista, rzadkie `q` i tydzień dat | 92,1 ms | 92,7 ms |
| Lista, daleka strona z rzadkim `q` (strona 40) | 118,6 ms | 178,1 ms |
| Wyszukiwanie, `market` i rzadkie `q` | 96,7 ms | 100,1 ms |
| Lista od najstarszych, rodzaj i kierunek | 98,6 ms | 100,5 ms |
| Lista, częsty `target` (nowa) | — | 92,7 ms |
| Lista, rzadki `target` (nowa) | — | 89,1 ms |
| Lista, rzadki `target` i tydzień dat (nowa) | — | 83,0 ms |
| Wyszukiwanie, `jest` i częsty `target` (nowa) | — | 320,5 ms |
| Lista, daleka strona z częstym `target` (strona 40) (nowa) | — | 95,5 ms |
| Lista od najstarszych, częsty `target` (nowa) | — | 93,8 ms |

- Nowe trasy `target` czytają `post_targets` po `ix_post_targets_target_key`: plan niestandardowy 4–16 ms, ogólny 83–96 ms. Indeks `(target_key, published_at)` nie był potrzebny (żadna trasa `target` nie przekroczyła 450 ms), więc V19 zostaje z `(target_key)`.
- Pusty warunek `target` w `MATCHING_TARGETS` nie zmienia tras z `kind`/`direction` ani szerokiego `q`. Dwie trasy z rzadkim `q` mają w planie niestandardowym 155 ms i 178 ms wobec 119 ms w S-54, czyli wciąż daleko pod progiem; plan ogólny jest bez zmian (115 i 113 ms).
- Trasa #217 („Wyszukiwanie, `jest`, rodzaj i kierunek”, `SEARCH_TARGET_ROWS`), osobno, jako baza dla #217: plan niestandardowy mediana 395,9 ms, plan ogólny 187,5 ms, gorsza mediana **395,9 ms** (S-54: 405,1 ms; w pierwszym, zakłóconym biegu tego dnia 492,0 ms). Zakres z issue #217 to 405–604 ms; ten bieg jest tuż pod nim. Trasa pozostaje do osobnej zmiany #217.
