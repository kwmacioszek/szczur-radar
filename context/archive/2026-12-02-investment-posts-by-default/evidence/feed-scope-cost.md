# Koszt zapytań listy z zakresem (S-52, faza 1)

Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java` (`./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe`), 2026-12-03T17:06:27.491062Z.

- Postgres: `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+2) on aarch64-unknown-linux-gnu, compiled by gcc (Debian 14.2.0-19) 14.2.0, 64-bit` (Testcontainers `postgres:18`, ustawienia domyślne obrazu: `shared_buffers` = 128MB, `work_mem` = 4MB).
- Maszyna: Mac OS X aarch64, 8 procesorów JVM; Docker lokalnie.
- Commit: `7688e20d09500007c6580dd9e22a90ecd9652a8c` (gałąź `feature/investment-posts-by-default`) z niezacommitowanymi zmianami fazy 1.
- Zapytania: stałe `PostRepository.FEED_PAGE` i `PostRepository.FEED_COUNTS` z kodu, z wartościami, które wiąże `findAssessedPage`, wpisanymi jako literały (plan pierwszych wykonań, który Postgres buduje dla podanych wartości). Dla porównania dawna ścieżka domyślna sprzed S-52: strona i zliczanie postów `assessed` bez złączenia z oceną.
- Czas: mediana `Execution Time` z 5 wykonań `EXPLAIN (ANALYZE, BUFFERS)` po 2 rozgrzewających (ciepła pamięć podręczna, jak przy żywej liście). Strona ma 50 postów, offset 0.

## Dane syntetyczne

Posty co minutę wstecz od 2026-12-01, według numeru `i`:

- etap: 2 % `failed` (jedna nieudana próba), 2 % `stored` (bez prób), 96 % `assessed`;
- najnowsza ocena `ok` postu `assessed`: 10 % odsiew (`prefilter`), 10 % model z `not_investment_related`, 80 % model z postem inwestycyjnym, 1–5 celów i tyle samo twierdzeń (`output` około 0,5–2,5 kB); 0,1 % ma cel `Rzadkispol` (rzadki filtr);
- dodatkowe próby nieudane, które LATERAL omija: wcześniejsza dla co 7. postu, późniejsza (nowsza niż ocena `ok`) dla co 11. postu `assessed`.

## 20 000 postów

Wiersze: 20000 postów, 19200 `assessed`, 24146 ocen (25 MB z TOAST i indeksami).

| Zapytanie | Mediana `Execution Time` | Wynik |
| --- | ---: | --- |
| dawna strona (bez oceny) | 0,1 ms | 50 wierszy |
| dawne zliczanie (bez oceny) | 12,9 ms | count = 19200 |
| strona, Inwestycyjne, bez filtra | 0,5 ms | 50 wierszy |
| strona, Wszystkie, bez filtra | 0,3 ms | 50 wierszy |
| zliczanie obu zakresów, bez filtra | 148,8 ms | Inwestycyjne = 15200, Wszystkie = 19200 |
| strona, Inwestycyjne, rzadkie `q` | 201,4 ms | 20 wierszy |
| zliczanie, rzadkie `q` | 265,9 ms | Inwestycyjne = 20, Wszystkie = 20 |
| strona, Inwestycyjne, `q` bez trafień | 303,3 ms | 0 wierszy |
| zliczanie, `q` bez trafień | 220,8 ms | Inwestycyjne = 0, Wszystkie = 0 |

Domyślne żądanie listy (strona „Inwestycyjne” + zliczanie obu zakresów, bez filtra): **149,3 ms**; dawne domyślne żądanie: 13,0 ms.

### Plany w skrócie

Węzły planu z ostatniego wykonania (rzeczywisty czas, wiersze, pętle; `Buffers` węzła głównego).

#### dawna strona (bez oceny)

```
Limit  (cost=0.41..13.31 rows=50 width=661) (actual time=0.048..0.070 rows=50.00 loops=1)
  Buffers: shared hit=7
  ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.41..4954.89 rows=19200 width=661) (actual time=0.024..0.042 rows=50.00 loops=1)
Planning Time: 0.123 ms
Execution Time: 0.092 ms
```

#### dawne zliczanie (bez oceny)

```
Aggregate  (cost=1727.00..1727.01 rows=1 width=8) (actual time=8.725..8.726 rows=1.00 loops=1)
  Buffers: shared hit=1429
  ->  Seq Scan on posts p  (cost=0.00..1679.00 rows=19200 width=0) (actual time=0.026..7.107 rows=19200.00 loops=1)
        Rows Removed by Filter: 800
Planning Time: 0.204 ms
Execution Time: 8.838 ms
```

#### strona, Inwestycyjne, bez filtra

```
Limit  (cost=0.70..430.35 rows=50 width=661) (actual time=0.056..0.434 rows=50.00 loops=1)
  Buffers: shared hit=206
  ->  Nested Loop  (cost=0.70..164986.89 rows=19200 width=661) (actual time=0.056..0.427 rows=50.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.41..4954.89 rows=19200 width=661) (actual time=0.027..0.065 rows=64.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.29..8.32 rows=1 width=0) (actual time=0.005..0.005 rows=0.78 loops=64)
              Rows Removed by Filter: 0
              ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=64)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.003..0.003 rows=1.00 loops=64)
                          Rows Removed by Filter: 0
Planning Time: 0.220 ms
Execution Time: 0.490 ms
```

#### strona, Wszystkie, bez filtra

```
Limit  (cost=0.70..429.98 rows=50 width=661) (actual time=0.043..0.302 rows=50.00 loops=1)
  Buffers: shared hit=161
  ->  Nested Loop  (cost=0.70..164842.89 rows=19200 width=661) (actual time=0.042..0.296 rows=50.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.41..4954.89 rows=19200 width=661) (actual time=0.029..0.059 rows=50.00 loops=1)
        ->  Limit  (cost=0.29..8.31 rows=1 width=88) (actual time=0.004..0.004 rows=1.00 loops=50)
              ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=88) (actual time=0.004..0.004 rows=1.00 loops=50)
                    Rows Removed by Filter: 0
Planning Time: 0.257 ms
Execution Time: 0.338 ms
```

#### zliczanie obu zakresów, bez filtra

```
Aggregate  (cost=161807.00..161807.01 rows=1 width=16) (actual time=147.602..147.603 rows=1.00 loops=1)
  Buffers: shared hit=60775
  ->  Nested Loop  (cost=0.29..161567.00 rows=19200 width=802) (actual time=18.370..120.043 rows=19200.00 loops=1)
        ->  Seq Scan on posts p  (cost=0.00..1679.00 rows=19200 width=16) (actual time=18.322..30.420 rows=19200.00 loops=1)
              Rows Removed by Filter: 800
        ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
              ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                    Rows Removed by Filter: 0
Planning Time: 0.283 ms
Execution Time: 148.842 ms
```

#### strona, Inwestycyjne, rzadkie `q`

```
Limit  (cost=0.70..518.10 rows=50 width=661) (actual time=0.121..199.946 rows=20.00 loops=1)
  Buffers: shared hit=61021
  ->  Nested Loop  (cost=0.70..198682.89 rows=19200 width=661) (actual time=0.119..199.934 rows=20.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.41..4954.89 rows=19200 width=661) (actual time=0.032..13.816 rows=19200.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.29..10.08 rows=1 width=0) (actual time=0.009..0.009 rows=0.00 loops=19200)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.005..0.005 rows=0.00 loops=15200)
                      Rows Removed by Filter: 3
Planning Time: 0.228 ms
Execution Time: 200.008 ms
```

#### zliczanie, rzadkie `q`

```
Aggregate  (cost=195503.00..195503.01 rows=1 width=16) (actual time=229.918..229.920 rows=1.00 loops=1)
  Buffers: shared hit=60775
  ->  Nested Loop  (cost=0.29..195263.00 rows=19200 width=802) (actual time=12.047..229.825 rows=20.00 loops=1)
        ->  Seq Scan on posts p  (cost=0.00..1679.00 rows=19200 width=16) (actual time=11.931..23.140 rows=19200.00 loops=1)
              Rows Removed by Filter: 800
        ->  Subquery Scan on latest  (cost=0.29..10.07 rows=1 width=802) (actual time=0.010..0.010 rows=0.00 loops=19200)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.006..0.006 rows=0.00 loops=19200)
                      Rows Removed by Filter: 2
Planning Time: 0.417 ms
Execution Time: 232.180 ms
```

#### strona, Inwestycyjne, `q` bez trafień

```
Limit  (cost=0.70..518.10 rows=50 width=661) (actual time=388.223..388.224 rows=0.00 loops=1)
  Buffers: shared hit=61021
  ->  Nested Loop  (cost=0.70..198682.89 rows=19200 width=661) (actual time=388.222..388.223 rows=0.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.41..4954.89 rows=19200 width=661) (actual time=0.029..28.126 rows=19200.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.29..10.08 rows=1 width=0) (actual time=0.016..0.016 rows=0.00 loops=19200)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.006..0.006 rows=1.00 loops=19200)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.006..0.006 rows=1.00 loops=19200)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.010..0.010 rows=0.00 loops=15200)
                      Rows Removed by Filter: 3
Planning Time: 0.236 ms
Execution Time: 388.265 ms
```

#### zliczanie, `q` bez trafień

```
Aggregate  (cost=195503.00..195503.01 rows=1 width=16) (actual time=233.261..233.263 rows=1.00 loops=1)
  Buffers: shared hit=60775
  ->  Nested Loop  (cost=0.29..195263.00 rows=19200 width=802) (actual time=233.223..233.224 rows=0.00 loops=1)
        ->  Seq Scan on posts p  (cost=0.00..1679.00 rows=19200 width=16) (actual time=14.535..26.103 rows=19200.00 loops=1)
              Rows Removed by Filter: 800
        ->  Subquery Scan on latest  (cost=0.29..10.07 rows=1 width=802) (actual time=0.010..0.010 rows=0.00 loops=19200)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.29..8.31 rows=1 width=826) (actual time=0.004..0.004 rows=1.00 loops=19200)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.005..0.005 rows=0.00 loops=19200)
                      Rows Removed by Filter: 2
Planning Time: 0.268 ms
Execution Time: 235.049 ms
```

## 100 000 postów

Wiersze: 100000 postów, 96000 `assessed`, 120728 ocen (127 MB z TOAST i indeksami).

| Zapytanie | Mediana `Execution Time` | Wynik |
| --- | ---: | --- |
| dawna strona (bez oceny) | 0,1 ms | 50 wierszy |
| dawne zliczanie (bez oceny) | 30,2 ms | count = 96000 |
| strona, Inwestycyjne, bez filtra | 0,7 ms | 50 wierszy |
| strona, Wszystkie, bez filtra | 0,4 ms | 50 wierszy |
| zliczanie obu zakresów, bez filtra | 761,3 ms | Inwestycyjne = 76000, Wszystkie = 96000 |
| strona, Inwestycyjne, rzadkie `q` | 675,1 ms | 50 wierszy |
| zliczanie, rzadkie `q` | 1739,6 ms | Inwestycyjne = 100, Wszystkie = 100 |
| strona, Inwestycyjne, `q` bez trafień | 1550,6 ms | 0 wierszy |
| zliczanie, `q` bez trafień | 2500,8 ms | Inwestycyjne = 0, Wszystkie = 0 |

Domyślne żądanie listy (strona „Inwestycyjne” + zliczanie obu zakresów, bez filtra): **762,0 ms**; dawne domyślne żądanie: 30,2 ms.

### Plany w skrócie

Węzły planu z ostatniego wykonania (rzeczywisty czas, wiersze, pętle; `Buffers` węzła głównego).

#### dawna strona (bez oceny)

```
Limit  (cost=0.42..13.24 rows=50 width=661) (actual time=0.026..0.073 rows=50.00 loops=1)
  Buffers: shared hit=7
  ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.42..24678.95 rows=96250 width=661) (actual time=0.025..0.067 rows=50.00 loops=1)
Planning Time: 0.128 ms
Execution Time: 0.097 ms
```

#### dawne zliczanie (bez oceny)

```
Aggregate  (cost=6829.42..6829.43 rows=1 width=8) (actual time=22.603..22.604 rows=1.00 loops=1)
  Buffers: shared hit=1232
  ->  Index Only Scan using ix_posts_stage_published on posts p  (cost=0.42..6588.79 rows=96250 width=0) (actual time=0.033..13.598 rows=96000.00 loops=1)
Planning Time: 2.162 ms
Execution Time: 22.634 ms
```

#### strona, Inwestycyjne, bez filtra

```
Limit  (cost=0.83..436.90 rows=50 width=661) (actual time=0.076..0.586 rows=50.00 loops=1)
  Buffers: shared hit=270
  ->  Nested Loop  (cost=0.83..839435.20 rows=96250 width=661) (actual time=0.075..0.578 rows=50.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.42..24678.95 rows=96250 width=661) (actual time=0.032..0.081 rows=64.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.42..8.46 rows=1 width=0) (actual time=0.007..0.007 rows=0.78 loops=64)
              Rows Removed by Filter: 0
              ->  Limit  (cost=0.42..8.44 rows=1 width=828) (actual time=0.006..0.006 rows=1.00 loops=64)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=828) (actual time=0.005..0.005 rows=1.00 loops=64)
                          Rows Removed by Filter: 0
Planning Time: 0.303 ms
Execution Time: 0.636 ms
```

#### strona, Wszystkie, bez filtra

```
Limit  (cost=0.83..436.53 rows=50 width=661) (actual time=0.524..1.457 rows=50.00 loops=1)
  Buffers: shared hit=211
  ->  Nested Loop  (cost=0.83..838713.33 rows=96250 width=661) (actual time=0.523..1.449 rows=50.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.42..24678.95 rows=96250 width=661) (actual time=0.499..0.533 rows=50.00 loops=1)
        ->  Limit  (cost=0.42..8.44 rows=1 width=88) (actual time=0.018..0.018 rows=1.00 loops=50)
              ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=88) (actual time=0.017..0.017 rows=1.00 loops=50)
                    Rows Removed by Filter: 0
Planning Time: 0.360 ms
Execution Time: 1.507 ms
```

#### zliczanie obu zakresów, bez filtra

```
Aggregate  (cost=821826.29..821826.30 rows=1 width=16) (actual time=759.586..759.587 rows=1.00 loops=1)
  Buffers: shared hit=393960
  ->  Nested Loop  (cost=0.83..820623.17 rows=96250 width=804) (actual time=176.992..665.748 rows=96000.00 loops=1)
        ->  Index Only Scan using ix_posts_stage_published on posts p  (cost=0.42..6588.79 rows=96250 width=16) (actual time=0.048..20.525 rows=96000.00 loops=1)
        ->  Limit  (cost=0.42..8.44 rows=1 width=828) (actual time=0.004..0.004 rows=1.00 loops=96000)
              ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=828) (actual time=0.004..0.004 rows=1.00 loops=96000)
                    Rows Removed by Filter: 0
Planning Time: 0.402 ms
Execution Time: 761.298 ms
```

#### strona, Inwestycyjne, rzadkie `q`

```
Limit  (cost=0.83..524.65 rows=50 width=661) (actual time=0.155..707.756 rows=50.00 loops=1)
  Buffers: shared hit=196566
  ->  Nested Loop  (cost=0.83..1008353.95 rows=96250 width=661) (actual time=0.154..707.725 rows=50.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.42..24678.95 rows=96250 width=661) (actual time=0.043..45.640 rows=47046.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.42..10.21 rows=1 width=0) (actual time=0.013..0.013 rows=0.00 loops=47046)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.42..8.44 rows=1 width=828) (actual time=0.006..0.006 rows=1.00 loops=47046)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=828) (actual time=0.006..0.006 rows=1.00 loops=47046)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.007..0.007 rows=0.00 loops=37244)
                      Rows Removed by Filter: 3
Planning Time: 2.223 ms
Execution Time: 707.876 ms
```

#### zliczanie, rzadkie `q`

```
Aggregate  (cost=990745.04..990745.05 rows=1 width=16) (actual time=1648.006..1648.007 rows=1.00 loops=1)
  Buffers: shared hit=393960
  ->  Nested Loop  (cost=0.83..989541.92 rows=96250 width=804) (actual time=209.746..1647.672 rows=100.00 loops=1)
        ->  Index Only Scan using ix_posts_stage_published on posts p  (cost=0.42..6588.79 rows=96250 width=16) (actual time=0.136..39.652 rows=96000.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.42..10.20 rows=1 width=804) (actual time=0.016..0.016 rows=0.00 loops=96000)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.42..8.44 rows=1 width=828) (actual time=0.006..0.006 rows=1.00 loops=96000)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=828) (actual time=0.006..0.006 rows=1.00 loops=96000)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.007..0.007 rows=0.00 loops=96000)
                      Rows Removed by Filter: 2
Planning Time: 4.326 ms
Execution Time: 1651.323 ms
```

#### strona, Inwestycyjne, `q` bez trafień

```
Limit  (cost=0.83..524.65 rows=50 width=661) (actual time=1978.756..1978.758 rows=0.00 loops=1)
  Buffers: shared hit=379325 read=21777
  ->  Nested Loop  (cost=0.83..1008353.95 rows=96250 width=661) (actual time=1978.755..1978.756 rows=0.00 loops=1)
        ->  Index Scan using ix_posts_stage_published on posts p  (cost=0.42..24678.95 rows=96250 width=661) (actual time=0.057..192.442 rows=96000.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.42..10.21 rows=1 width=0) (actual time=0.018..0.018 rows=0.00 loops=96000)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.42..8.44 rows=1 width=828) (actual time=0.009..0.009 rows=1.00 loops=96000)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=828) (actual time=0.008..0.008 rows=1.00 loops=96000)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.009..0.009 rows=0.00 loops=76000)
                      Rows Removed by Filter: 3
Planning Time: 0.341 ms
Execution Time: 1978.802 ms
```

#### zliczanie, `q` bez trafień

```
Aggregate  (cost=990745.04..990745.05 rows=1 width=16) (actual time=10284.568..10284.571 rows=1.00 loops=1)
  Buffers: shared hit=393960
  ->  Nested Loop  (cost=0.83..989541.92 rows=96250 width=804) (actual time=10283.014..10283.015 rows=0.00 loops=1)
        ->  Index Only Scan using ix_posts_stage_published on posts p  (cost=0.42..6588.79 rows=96250 width=16) (actual time=0.106..314.046 rows=96000.00 loops=1)
        ->  Subquery Scan on latest  (cost=0.42..10.20 rows=1 width=804) (actual time=0.102..0.102 rows=0.00 loops=96000)
              Rows Removed by Filter: 1
              ->  Limit  (cost=0.42..8.44 rows=1 width=828) (actual time=0.040..0.041 rows=1.00 loops=96000)
                    ->  Index Scan using ix_assessments_post_latest on assessments a  (cost=0.42..8.44 rows=1 width=828) (actual time=0.036..0.036 rows=1.00 loops=96000)
                          Rows Removed by Filter: 0
                ->  Function Scan on jsonb_array_elements t  (cost=0.01..1.76 rows=1 width=0) (actual time=0.034..0.034 rows=0.00 loops=96000)
                      Rows Removed by Filter: 2
Planning Time: 4.813 ms
Execution Time: 10289.177 ms
```

## Uwaga z przeglądu implementacji (F1, dopisane ręcznie)

- Pomiar nie obejmuje dawnej ścieżki z filtrem (`findMatching` przez Spring Data). Ona też liczyła zliczanie, ale pomijała je, gdy strona 0 miała mniej wierszy niż `size`. Rzadkie i bezowocne `q` kosztowało więc wtedy samą stronę. Liczby z filtrem wyżej nie mówią, ile S-52 dodało do wyszukiwania.
- Zapytania mierzono z wartościami wpisanymi jako literały, czyli planem pierwszych wykonań. Plan ogólny, którego API może używać po pięciu wykonaniach, sprawdza na produkcji krok 3a runbooka S-52 w `context/deployment/deploy-plan.md`.
- Ten plik generuje `FeedScopeCostProbe`: ponowne uruchomienie pomiaru nadpisze tę sekcję.
