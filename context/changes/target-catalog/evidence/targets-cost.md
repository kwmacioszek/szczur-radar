# Koszt katalogu celów (S-57, faza 1)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe -Dtargets.out=…`), 2026-12-07T22:02:34.361686Z.

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, ustawienia domyślne obrazu: `shared_buffers` = 128MB, `work_mem` = 4MB).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `e13815e3f63a99c7c7accfd584054e521bef3645` (gałąź `feature/target-catalog`) z niezacommitowanymi zmianami fazy 1.
- Zapytania: stałe `PostRepository.TARGET_STANCES` i `PostRepository.PERIOD_COUNTS` z kodu, z wartościami, które wiążą `findTargetStances` i `countPublishedIn`, wpisanymi jako literały; granice okna to północe warszawskie jak w `TargetCatalog` (okno kończy się wczoraj, 2026-11-30).
- Całe żądanie: to, co robi `TargetCatalog.page` bez HTTP i JSON — zapytanie celów czytane strumieniem (JDBC, autocommit wyłączony, fetch size 500, jak podpowiedź Hibernate), każdy wiersz przez `TargetKind.fromValue`/`Direction.fromValue` do `TargetTally`, pierwsza strona (`posts`, 50 wierszy, bez `q`) i liczby obu zakresów (`PERIOD_COUNTS`). Mediana z 5 pomiarów po 2 rozgrzewających.
- `EXPLAIN (ANALYZE, BUFFERS)`: mediana `Execution Time` z 5 wykonań po 2 rozgrzewających.

## Dane syntetyczne

Te same co w pomiarze listy (S-52): posty co 320 s, czyli 270 na dzień, wstecz od 2026-12-01; 96 % `assessed`, z nich 10 % odsiew, 10 % model z `not_investment_related`, 80 % post inwestycyjny z 1–5 celami (400 nazw `SpolkaN`, 5 rodzajów, 6 kierunków); nieudane próby przed i po ocenie `ok`. Okno 30 dni (2026-11-01…2026-11-30) obejmuje tę samą część postów przy 20 tys. i 100 tys.; wiersz „wszystkie posty” to okno obejmujące całe dane (najgorszy przypadek dla danej liczby postów).

## 20 000 postów

| Okno | Zakres | Posty okna (inwest. / wszystkie) | Wiersze celów | Cele (klucze) | Zapytanie celów (`EXPLAIN`) | Zliczanie (`EXPLAIN`) | Całe żądanie | w tym zapytanie, strumień i grupowanie |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 7 dni | Inwestycyjne | 1436 / 1814 | 4233 | 401 | 24,3 ms | 6,4 ms | **66,3 ms** | 48,7 ms |
| 7 dni | Wszystkie | 1436 / 1814 | 4233 | 401 | 17,4 ms | 5,8 ms | **55,3 ms** | 43,9 ms |
| 30 dni | Inwestycyjne | 6156 / 7776 | 18144 | 401 | 72,1 ms | 27,5 ms | **224,5 ms** | 192,9 ms |
| 30 dni | Wszystkie | 6156 / 7776 | 18144 | 401 | 66,2 ms | 30,9 ms | **214,6 ms** | 178,1 ms |
| wszystkie posty | Inwestycyjne | 15192 / 19190 | 44777 | 401 | 221,8 ms | 82,5 ms | **526,6 ms** | 439,8 ms |
| wszystkie posty | Wszystkie | 15192 / 19190 | 44777 | 401 | 197,4 ms | 91,9 ms | **545,7 ms** | 470,1 ms |

Domyślne żądanie (30 dni, Inwestycyjne, bez `q`, kolejność `posts`, strona 0) przy 20k postach: **224,5 ms**.

request_ms_20k_30d: 224.5

### Plany w skrócie

Węzły planu z ostatniego wykonania (rzeczywisty czas, wiersze, pętle; `Buffers` węzła głównego).

#### zapytanie celów, 30 dni, Inwestycyjne

```
Nested Loop  (cost=0.31..66891.08 rows=7776 width=112) (actual time=0.094..68.218 rows=18144.00 loops=1)
  Buffers: shared hit=25465
  ->  Nested Loop  (cost=0.29..66591.96 rows=7776 width=812) (actual time=0.062..32.541 rows=6156.00 loops=1)
        ->  Seq Scan on posts p  (cost=0.00..1779.00 rows=7776 width=16) (actual time=0.018..6.673 rows=7776.00 loops=1)
              Rows Removed by Filter: 12224
        ->  Subquery Scan on latest  (cost=0.29..8.32 rows=1 width=796) (actual time=0.003..0.003 rows=0.79 loops=7776)
              Rows Removed by Filter: 0
              ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.002..0.002 rows=1.00 loops=7776)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.002..0.002 rows=1.00 loops=7776)
                          Rows Removed by Filter: 0
  ->  Memoize  (cost=0.02..3.77 rows=1 width=32) (actual time=0.004..0.005 rows=2.95 loops=6156)
        ->  Function Scan on jsonb_array_elements t  (cost=0.01..3.76 rows=1 width=32) (actual time=0.004..0.006 rows=2.95 loops=918)
Planning Time: 0.296 ms
Execution Time: 69.166 ms
```

#### zliczanie okresu, 30 dni

```
Aggregate  (cost=66630.84..66630.85 rows=1 width=16) (actual time=27.428..27.429 rows=1.00 loops=1)
  Buffers: shared hit=25465
  ->  Nested Loop  (cost=0.29..66533.64 rows=7776 width=802) (actual time=0.044..22.119 rows=7776.00 loops=1)
        ->  Seq Scan on posts p  (cost=0.00..1779.00 rows=7776 width=16) (actual time=0.019..4.658 rows=7776.00 loops=1)
              Rows Removed by Filter: 12224
        ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.002..0.002 rows=1.00 loops=7776)
              ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.002..0.002 rows=1.00 loops=7776)
                    Rows Removed by Filter: 0
Planning Time: 0.323 ms
Execution Time: 27.468 ms
```

## 100 000 postów

| Okno | Zakres | Posty okna (inwest. / wszystkie) | Wiersze celów | Cele (klucze) | Zapytanie celów (`EXPLAIN`) | Zliczanie (`EXPLAIN`) | Całe żądanie | w tym zapytanie, strumień i grupowanie |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 7 dni | Inwestycyjne | 1436 / 1814 | 4233 | 401 | 18,8 ms | 6,6 ms | **61,4 ms** | 48,1 ms |
| 7 dni | Wszystkie | 1436 / 1814 | 4233 | 401 | 23,8 ms | 6,8 ms | **54,4 ms** | 39,7 ms |
| 30 dni | Inwestycyjne | 6156 / 7776 | 18144 | 401 | 97,2 ms | 30,2 ms | **234,4 ms** | 189,3 ms |
| 30 dni | Wszystkie | 6156 / 7776 | 18144 | 401 | 67,7 ms | 43,2 ms | **206,6 ms** | 177,9 ms |
| wszystkie posty | Inwestycyjne | 75992 / 95990 | 223977 | 401 | 1113,9 ms | 510,4 ms | **2930,5 ms** | 2438,8 ms |
| wszystkie posty | Wszystkie | 75992 / 95990 | 223977 | 401 | 1226,0 ms | 521,0 ms | **2709,7 ms** | 2218,5 ms |

Domyślne żądanie (30 dni, Inwestycyjne, bez `q`, kolejność `posts`, strona 0) przy 100k postach: **234,4 ms**.

### Plany w skrócie

Węzły planu z ostatniego wykonania (rzeczywisty czas, wiersze, pętle; `Buffers` węzła głównego).

#### zapytanie celów, 30 dni, Inwestycyjne

```
Nested Loop  (cost=485.46..72487.09 rows=7577 width=112) (actual time=1.328..103.262 rows=18144.00 loops=1)
  Buffers: shared hit=32493
  ->  Nested Loop  (cost=485.44..72195.43 rows=7577 width=805) (actual time=1.260..55.127 rows=6156.00 loops=1)
        ->  Bitmap Heap Scan on posts p  (cost=485.02..8056.13 rows=7577 width=16) (actual time=1.174..4.702 rows=7776.00 loops=1)
              ->  Bitmap Index Scan on ix_posts_stage_published  (cost=0.00..483.13 rows=7577 width=0) (actual time=1.062..1.062 rows=7776.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.42..8.46 rows=1 width=789) (actual time=0.006..0.006 rows=0.79 loops=7776)
              Rows Removed by Filter: 0
              ->  Limit  (cost=0.42..8.44 rows=1 width=819) (actual time=0.005..0.005 rows=1.00 loops=7776)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=819) (actual time=0.004..0.004 rows=1.00 loops=7776)
                          Rows Removed by Filter: 0
  ->  Memoize  (cost=0.02..3.77 rows=1 width=32) (actual time=0.006..0.006 rows=2.95 loops=6156)
        ->  Function Scan on jsonb_array_elements t  (cost=0.01..3.76 rows=1 width=32) (actual time=0.010..0.013 rows=2.95 loops=918)
Planning Time: 0.391 ms
Execution Time: 104.367 ms
```

#### zliczanie okresu, 30 dni

```
Aggregate  (cost=72233.32..72233.33 rows=1 width=16) (actual time=34.636..34.638 rows=1.00 loops=1)
  Buffers: shared hit=32493
  ->  Nested Loop  (cost=485.44..72138.61 rows=7577 width=795) (actual time=0.685..29.165 rows=7776.00 loops=1)
        ->  Bitmap Heap Scan on posts p  (cost=485.02..8056.13 rows=7577 width=16) (actual time=0.662..2.693 rows=7776.00 loops=1)
              ->  Bitmap Index Scan on ix_posts_stage_published  (cost=0.00..483.13 rows=7577 width=0) (actual time=0.580..0.580 rows=7776.00 loops=1)
        ->  Limit  (cost=0.42..8.44 rows=1 width=819) (actual time=0.003..0.003 rows=1.00 loops=7776)
              ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=819) (actual time=0.003..0.003 rows=1.00 loops=7776)
                    Rows Removed by Filter: 0
Planning Time: 0.318 ms
Execution Time: 34.688 ms
```

