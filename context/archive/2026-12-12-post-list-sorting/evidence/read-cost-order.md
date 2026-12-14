# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-13T13:08:37.649681Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `be9ac5ecc819188998f44daca62021d05a4da390` (gałąź `feature/post-list-sorting`) z niezacommitowanymi zmianami.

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
- Zapytania: stałe `PostRepository` i `AssessmentRepository` z wartościami, które wiążą `findAssessedPage`, `findTargetStances`, `countPublishedIn`, `findCardPosts` i `findLatestOk`, jako parametry polecenia przygotowanego na serwerze (pgjdbc `prepareThreshold=1`; każde wystąpienie parametru nazwanego osobno, jak wysyła Hibernate).
- Trasa wyszukiwania: jedno polecenie (`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` albo z warunkiem celu `SEARCH_TARGET_FEED`, jak wybiera `findSearchedPage`) daje identyfikatory strony i liczniki obu zakresów z jednego przejścia, potem posty strony czytane po kluczu.
- Trasy „od najstarszych” (S-54): ten sam wybór z tekstami `_OLDEST` (`FEED_PAGE_OLDEST`, `TARGET_FEED_PAGE_OLDEST`, `SEARCH_FEED_INDEXED_OLDEST` i inne: oba `ORDER BY` rosnąco w obu kolumnach), jak wybiera repozytorium według `PostOrder`; liczniki te same co „od najnowszych”.
- Trasa listy: strona (50 postów) i liczniki obu zakresów, bez warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` (jedna liczba obu zakresów). Trasa katalogu: jedna transakcja, strumień wierszy celów (`TARGET_STANCES`, fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON. Trasa karty celu: jedna transakcja `REPEATABLE READ`, ten sam strumień do `TargetTally.card` (klucz częstego celu, nazwy rangi 1, albo rzadkiego, rangi 4), potem szczegóły 20 najnowszych postów (`CARD_POSTS`) i ich najnowsze oceny `ok` (`LATEST_WITH_STATUS`, każda kolumna, JSON wyniku czytany), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.
- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09); „Po target-projection”: w raporcie po niej (`context/archive/2026-12-09-target-projection/evidence/read-cost-after.md`), przed dwiema kolumnami więcej w `TARGET_STANCES` (S-58); „—” dla trasy mierzonej dopiero teraz.

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) | Po target-projection (gorsza mediana) | Bramka |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 195,2 ms | 256,4 ms | 115,4 ms | 185,8 ms | **195,2 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 201,9 ms | 210,5 ms | 111,6 ms | 120,1 ms | **201,9 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 118,9 ms | 182,3 ms | 111,1 ms | 181,0 ms | **118,9 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 118,3 ms | 176,5 ms | 107,4 ms | 173,3 ms | **118,3 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 116,3 ms | 182,0 ms | 110,2 ms | 183,2 ms | **116,3 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 88,2 ms | 93,6 ms | 100,7 ms | 104,0 ms | **100,7 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 92,1 ms | 97,6 ms | 85,8 ms | 89,0 ms | **92,1 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 249,4 ms | 283,5 ms | 180,5 ms | 183,7 ms | **249,4 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 118,6 ms | 180,3 ms | 112,1 ms | 173,9 ms | **118,6 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 69,3 ms | 73,3 ms | 69,8 ms | 76,8 ms | **69,8 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 25,1 ms | 25,7 ms | 25,6 ms | 26,7 ms | **25,6 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 51,5 ms | 56,4 ms | 51,3 ms | 52,0 ms | **51,5 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 43,2 ms | 45,7 ms | 42,4 ms | 43,8 ms | **43,2 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 19,1 ms | 19,8 ms | 19,6 ms | 19,8 ms | **19,6 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,0 ms | 4,6 ms | 4,5 ms | 4,8 ms | **4,5 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,2 ms | 1,2 ms | 1,1 ms | 1,1 ms | **1,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 55,6 ms | 67,5 ms | 67,3 ms | 68,2 ms | **67,3 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 133,7 ms | 161,6 ms | 150,3 ms | 164,9 ms | **150,3 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 48,8 ms | 83,1 ms | 53,7 ms | 54,4 ms | **53,7 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 187,1 ms | 196,6 ms | 194,4 ms | 219,9 ms | **194,4 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 249,6 ms | 276,1 ms | 261,3 ms | 286,5 ms | **261,3 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 345,5 ms | 365,5 ms | 364,8 ms | 379,1 ms | **364,8 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 2,6 ms | 2,7 ms | 3,0 ms | 3,0 ms | **3,0 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 55,1 ms | 55,4 ms | 66,9 ms | 67,4 ms | **66,9 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 96,7 ms | 99,0 ms | 93,3 ms | 98,5 ms | **96,7 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 405,1 ms | 590,4 ms | 287,8 ms | 300,5 ms | **405,1 ms** | — | — | w bramce |
| Lista od najstarszych, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 198,6 ms | 202,9 ms | 110,8 ms | 112,0 ms | **198,6 ms** | — | — | w bramce |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 220,9 ms | 284,6 ms | 166,1 ms | 173,0 ms | **220,9 ms** | — | — | w bramce |
| Lista od najstarszych, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 87,5 ms | 99,0 ms | 98,6 ms | 101,5 ms | **98,6 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 55,2 ms | 58,0 ms | 67,2 ms | 67,5 ms | **67,2 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 55,9 ms | 56,1 ms | 67,9 ms | 69,5 ms | **67,9 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 218,4 ms | 232,8 ms | 308,9 ms | 380,3 ms | **308,9 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 204,7 ms | 206,5 ms | 309,4 ms | 380,9 ms | **309,4 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 205,9 ms | 208,8 ms | 308,8 ms | 380,6 ms | **308,8 ms** | — | — | bez bramki |

Próg: 450 ms gorszej mediany tras w bramce. Każda trasa w bramce się mieści. Bez bramki (wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10, czytają teksty wszystkich postów filtra): Wyszukiwanie, `s&p`, bez słowa dla indeksu: 308,9 ms; Wyszukiwanie, `ai`, bez słowa dla indeksu: 309,4 ms; Wyszukiwanie, `na`, bez słowa dla indeksu: 308,8 ms.

## Porównanie z raportem S-56 (S-54, post-list-sorting)

Polecenie: `cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450` (2026-12-13, load average na początku 4,1, na końcu 2,2; zielone). Odniesienie: `context/archive/2026-12-10-post-content-search/evidence/read-cost-search.md` (gorsza mediana).

| Trasa „od najnowszych” (tekst bez zmiany bajtu) | S-56 | Teraz |
| --- | ---: | ---: |
| Lista, Inwestycyjne, bez filtra | 201,0 ms | 195,2 ms |
| Lista, daleka strona bez filtra (strona 2000) | 282,7 ms | 249,4 ms |
| Lista, rodzaj i kierunek | 99,7 ms | 100,7 ms |
| Wyszukiwanie, `jest`, częste słowo | 67,8 ms | 67,3 ms |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 67,8 ms | 66,9 ms |
| Wyszukiwanie, dziesięć słów | 349,3 ms | 364,8 ms |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 439,1 ms | 405,1 ms |

| Trasa „od najstarszych” | Gorsza mediana | Ta sama trasa „od najnowszych” teraz |
| --- | ---: | ---: |
| Lista od najstarszych, Inwestycyjne, bez filtra | 198,6 ms | 195,2 ms |
| Lista od najstarszych, daleka strona bez filtra (strona 2000) | 220,9 ms | 249,4 ms |
| Lista od najstarszych, rodzaj i kierunek | 98,6 ms | 100,7 ms |
| Wyszukiwanie, `jest`, częste słowo, od najstarszych | 67,2 ms | 67,3 ms |
| Wyszukiwanie, `jest`, daleka strona (strona 40), od najstarszych | 67,9 ms | 66,9 ms |

Wniosek: porządek „od najstarszych” kosztuje tyle co „od najnowszych” na każdej drodze (odczyt indeksu `ix_posts_stage_published` wstecz, bez nowego indeksu), także na dalekiej stronie. Trasy „od najnowszych” mieszczą się w szumie raportu S-56.

### Dwa wcześniejsze przebiegi tego dnia (czerwone przez obciążenie maszyny)

Dwa przebiegi przed tym raportem (ok. 12:30 i 12:42) były czerwone przy load average 27–70 na 8 procesorach (równoległa sesja w innym worktree uruchamiała testy z ponad 20 kontenerami `postgres:18`). Ponad progiem były wtedy tylko trasy „od najnowszych” o niezmienionym tekście SQL, w każdym przebiegu inne: najpierw wyszukiwania dwóch, pięciu i dziesięciu słów (470,0 / 548,3 / 690,1 ms), potem `Lista, Wszystkie, bez filtra`, daleka strona, dziesięć słów i `jest` z rodzajem i kierunkiem. Każda trasa „od najstarszych” mieściła się w bramce w obu przebiegach (najgorsza 382,7 ms). Ten raport pochodzi z przebiegu na wolnej maszynie (bez innych kontenerów).
