# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), 2026-12-13T11:57:31.076534Z.

## Środowisko

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, `shared_buffers` = 128MB, `work_mem` = 4MB, `jit` = on (dostępny: t), `autovacuum` = off, `fsync` = off).
- Limit CPU kontenera bazy: 1.0 CPU (`NanoCpus` = 1000000000).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `eb41638e95e726aedd031e7077229c123fa7c073` (gałąź `feature/daily-overview`) z niezacommitowanymi zmianami.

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
- Trasa listy: strona (50 postów) i liczniki obu zakresów, bez warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` (jedna liczba obu zakresów). Trasa katalogu: jedna transakcja, strumień wierszy celów (`TARGET_STANCES`, fetch size 500) do `TargetTally`, pierwsza strona (50) i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP i JSON. Trasa karty celu: jedna transakcja `REPEATABLE READ`, ten sam strumień do `TargetTally.card` (klucz częstego celu, nazwy rangi 1, albo rzadkiego, rangi 4), potem szczegóły 20 najnowszych postów (`CARD_POSTS`) i ich najnowsze oceny `ok` (`LATEST_WITH_STATUS`, każda kolumna, JSON wyniku czytany), bez HTTP i JSON.
- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, w każdym 3 wykonania rozgrzewki i 10 mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.
- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09); „Po target-projection”: w raporcie po niej (`context/archive/2026-12-09-target-projection/evidence/read-cost-after.md`), przed dwiema kolumnami więcej w `TARGET_STANCES` (S-58); „—” dla trasy mierzonej dopiero teraz.

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) | Po target-projection (gorsza mediana) | Bramka |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 203,9 ms | 278,9 ms | 128,0 ms | 163,3 ms | **203,9 ms** | 892,5 ms | 203,4 ms | w bramce |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 241,6 ms | 318,7 ms | 127,2 ms | 146,2 ms | **241,6 ms** | 895,0 ms | 206,1 ms | w bramce |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 172,5 ms | 186,2 ms | 118,4 ms | 199,2 ms | **172,5 ms** | 1220,0 ms | 123,2 ms | w bramce |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 117,8 ms | 188,9 ms | 109,7 ms | 171,3 ms | **117,8 ms** | 2507,4 ms | 115,4 ms | w bramce |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27621, Wszystkie 27621 | 119,7 ms | 178,6 ms | 108,3 ms | 189,6 ms | **119,7 ms** | 1236,3 ms | 121,9 ms | w bramce |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44105, Wszystkie 44105 | 86,7 ms | 104,0 ms | 103,1 ms | 118,5 ms | **103,1 ms** | 1159,2 ms | 100,6 ms | w bramce |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 114, Wszystkie 114 | 91,5 ms | 108,0 ms | 84,0 ms | 95,9 ms | **91,5 ms** | 64,5 ms | 92,5 ms | w bramce |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 159996, Wszystkie 200030 | 301,6 ms | 374,6 ms | 214,9 ms | 251,7 ms | **301,6 ms** | 1503,9 ms | 291,6 ms | w bramce |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6314, Wszystkie 6314 | 147,4 ms | 181,3 ms | 121,8 ms | 181,3 ms | **147,4 ms** | 1710,8 ms | 119,3 ms | w bramce |
| Katalog, 30 dni | 21244 wierszy celów, 7133 celów, 50 na stronie; Inwestycyjne 11281, Wszystkie 14124 | 83,5 ms | 96,9 ms | 83,2 ms | 93,7 ms | **83,5 ms** | 278,0 ms | 71,0 ms | w bramce |
| Katalog, 7 dni | 5097 wierszy celów, 2286 celów, 50 na stronie; Inwestycyjne 2677, Wszystkie 3300 | 28,3 ms | 31,1 ms | 28,6 ms | 29,4 ms | **28,6 ms** | 57,2 ms | 25,2 ms | w bramce |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21244 wierszy celów, 863 celów, 50 na stronie; Inwestycyjne 1933, Wszystkie 1933 | 76,3 ms | 80,3 ms | 74,8 ms | 79,9 ms | **76,3 ms** | 197,2 ms | 51,8 ms | w bramce |
| Karta celu, 30 dni, częsty cel | 21244 wierszy celów, 1325 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 51,7 ms | 58,8 ms | 49,6 ms | 51,1 ms | **51,7 ms** | — | — | w bramce |
| Karta celu, 7 dni, rzadki cel | 5097 wierszy celów, 114 postów celu, 20 wypowiedzi, 6 ostrożnych stanowisk | 22,6 ms | 27,9 ms | 22,4 ms | 23,8 ms | **22,6 ms** | — | — | w bramce |
| Katalog, jeden dzień | 671 wierszy celów, 410 celów, 50 na stronie; Inwestycyjne 393, Wszystkie 470 | 16,9 ms | 17,9 ms | 15,8 ms | 16,5 ms | **16,9 ms** | — | — | w bramce |
| Karta celu, jeden dzień, częsty cel | 671 wierszy celów, 40 postów celu, 20 wypowiedzi, 3 ostrożnych stanowisk | 15,1 ms | 15,9 ms | 16,2 ms | 16,6 ms | **16,2 ms** | — | — | w bramce |
| Przegląd dnia | 671 wierszy celów, 410 celów, 662 stanowisk, 3 kart, 9 wypowiedzi, 0 ostrożnych stanowisk; Inwestycyjne 393, Wszystkie 470, 2 źródeł; wcześniejszy dzień — | 17,7 ms | 20,7 ms | 18,4 ms | 21,0 ms | **18,4 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka`, rzadkie słowo | 50 postów na stronie; Inwestycyjne 768, Wszystkie 889 | 4,8 ms | 5,5 ms | 5,3 ms | 6,0 ms | **5,3 ms** | — | — | w bramce |
| Wyszukiwanie, `xiaomiq`, bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 1,3 ms | 1,3 ms | 1,2 ms | 1,2 ms | **1,3 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, częste słowo | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 62,4 ms | 74,7 ms | 87,2 ms | 90,2 ms | **87,2 ms** | — | — | w bramce |
| Wyszukiwanie, `market`, średnie słowo | 50 postów na stronie; Inwestycyjne 9936, Wszystkie 11601 | 181,4 ms | 205,0 ms | 179,7 ms | 197,0 ms | **181,4 ms** | — | — | w bramce |
| Wyszukiwanie, `usd`, trzy litery | 50 postów na stronie; Inwestycyjne 6247, Wszystkie 7278 | 52,3 ms | 59,9 ms | 58,2 ms | 64,6 ms | **58,2 ms** | — | — | w bramce |
| Wyszukiwanie, dwa słowa (`market stock`) | 50 postów na stronie; Inwestycyjne 6154, Wszystkie 7141 | 190,5 ms | 218,8 ms | 238,4 ms | 293,5 ms | **238,4 ms** | — | — | w bramce |
| Wyszukiwanie, pięć słów (`market stock price the to`) | 50 postów na stronie; Inwestycyjne 3937, Wszystkie 4518 | 269,9 ms | 285,1 ms | 291,4 ms | 321,3 ms | **291,4 ms** | — | — | w bramce |
| Wyszukiwanie, dziesięć słów (`market stock price the to of and for with this`) | 50 postów na stronie; Inwestycyjne 3073, Wszystkie 3523 | 374,9 ms | 399,7 ms | 367,8 ms | 384,7 ms | **374,9 ms** | — | — | w bramce |
| Wyszukiwanie, `zabka` i tydzień dat | 11 postów na stronie; Inwestycyjne 11, Wszystkie 13 | 2,7 ms | 3,5 ms | 3,1 ms | 3,5 ms | **3,1 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, daleka strona (strona 40) | 50 postów na stronie; Inwestycyjne 13268, Wszystkie 15326 | 58,5 ms | 61,0 ms | 71,9 ms | 76,3 ms | **71,9 ms** | — | — | w bramce |
| Wyszukiwanie, `market` i rzadkie `q` | 50 postów na stronie; Inwestycyjne 413, Wszystkie 413 | 97,6 ms | 106,6 ms | 95,7 ms | 103,8 ms | **97,6 ms** | — | — | w bramce |
| Wyszukiwanie, `jest`, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 3602, Wszystkie 3602 | 501,0 ms | 596,1 ms | 292,6 ms | 305,7 ms | **501,0 ms** | — | — | w bramce |
| Wyszukiwanie, `s&p`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 1663, Wszystkie 1928 | 231,7 ms | 255,8 ms | 404,4 ms | 497,0 ms | **404,4 ms** | — | — | bez bramki |
| Wyszukiwanie, `ai`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 18544, Wszystkie 21796 | 217,1 ms | 226,4 ms | 378,2 ms | 404,6 ms | **378,2 ms** | — | — | bez bramki |
| Wyszukiwanie, `na`, bez słowa dla indeksu | 50 postów na stronie; Inwestycyjne 78472, Wszystkie 90326 | 214,6 ms | 226,5 ms | 312,9 ms | 380,3 ms | **312,9 ms** | — | — | bez bramki |

Próg: 450 ms gorszej mediany tras w bramce. Ponad progiem: Wyszukiwanie, `jest`, rodzaj i kierunek. Bez bramki (wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10, czytają teksty wszystkich postów filtra): Wyszukiwanie, `s&p`, bez słowa dla indeksu: 404,4 ms; Wyszukiwanie, `ai`, bez słowa dla indeksu: 378,2 ms; Wyszukiwanie, `na`, bez słowa dla indeksu: 312,9 ms.

Czas sondy: dane 109 s, pomiar 126 s.

## Ocena (daily-overview, faza 2)

- Trzy trasy dnia są w bramce z dużym zapasem: „Katalog, jeden dzień” 16,9 ms, „Karta celu, jeden dzień, częsty cel” 16,2 ms, „Przegląd dnia” 18,4 ms (próg 450 ms). Kryterium 2.5 planu jest spełnione, więc indeks `post_targets (published_at)` nie wchodzi i nie ma migracji `V19`.
- Sonda jako całość skończyła się czerwono na jednej trasie spoza tej zmiany: „Wyszukiwanie, `jest`, rodzaj i kierunek” (S-56, `SEARCH_TARGET_FEED`), 501,0 ms w planie niestandardowym. Ta sama trasa miała 439,1 ms w raporcie S-56 (`context/archive/2026-12-10-post-content-search/evidence/read-cost-search.md`), tuż pod progiem; jej zapytania ta zmiana nie dotyka (`PostRepository` dostał tylko `SOURCE_COUNTS` i `LATEST_BEFORE`), a pomiar szedł równolegle z budową i testami SPA na tej samej maszynie. Indeks na `published_at` tej trasie by nie pomógł (nie filtruje po dacie). Do decyzji właściciela poza tą zmianą.

## Powtórka po przeglądzie implementacji (F8, 2026-12-14)

Kod: merge `1c5c1e91` (gałąź po merge'u z `main` z S-54) z niezacommitowanymi poprawkami triage przeglądu. Polecenie bez zmian: `./mvnw -B -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450`. W tej sesji nic innego nie działało równolegle. Load average na końcu wynosił 3,0 / 5,7 / 8,5 na 8 procesorach, więc inne sesje na maszynie mogły pracować. Pełny raport sondy leży w logu sesji i nie jest kopiowany w całości.

| Trasa | Plan niestandardowy (mediana / p95) | Plan ogólny (mediana / p95) | Gorsza mediana |
| --- | --- | --- | --- |
| Katalog, jeden dzień | 13,9 / 15,2 ms | 14,5 / 14,9 ms | **14,5 ms** |
| Karta celu, jeden dzień, częsty cel | 14,1 / 14,7 ms | 14,9 / 15,9 ms | **14,9 ms** |
| Przegląd dnia | 16,9 / 20,0 ms | 16,3 / 16,9 ms | **16,9 ms** |
| Wyszukiwanie, `jest`, rodzaj i kierunek (S-56) | 604,3 / 696,4 ms | 310,4 / 383,6 ms | **604,3 ms** |

- Trasy dnia (S-59) mieszczą się w bramce z dużym zapasem, tak jak w fazie 2.
- Sonda jest znowu czerwona na tej samej jednej trasie spoza tej zmiany. Ta trasa ma w kolejnych raportach w planie niestandardowym 439,1 ms (S-56), 405,1 ms (S-54, `context/archive/2026-12-12-post-list-sorting/evidence/read-cost-order.md`), 501,0 ms (faza 2 tej zmiany) i 604,3 ms (ta powtórka). Plan ogólny daje stale ok. 290–310 ms. Wartość skacze więc z wyborem planu niestandardowego `SEARCH_TARGET_FEED`, a nie z obciążeniem maszyny. S-59 nie dotyka tego zapytania.
- Wniosek, zgodnie z poprawką F8 przeglądu: trasa dalej przekracza 450 ms, więc to osobna zmiana (plan zapytania `SEARCH_TARGET_FEED` z rodzajem i kierunkiem), nie S-59.
