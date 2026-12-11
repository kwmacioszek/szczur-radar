# Wyszukiwanie w treści: pomiar (425 dni, 204000 postów)

posty z faktami 199922, wiersze post_targets 303288; znaki tytułu i treści: 87705594

## A: ILIKE na title/body, bez migracji

- rozmiar posts z indeksami: 334 MB, sterta+TOAST: 245 MB, indeksy: -
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 19 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo (`żabka`) | 50 | 792 / 927 | 2182 ms | 2113 ms | **2182 ms** |
| bez trafień | 0 | 0 / 0 | 2103 ms | 2100 ms | **2103 ms** |
| częste słowo (`jest`) | 50 | 18140 / 20822 | 1180 ms | 2198 ms | **2198 ms** |
| średnie słowo (`market`) | 50 | 18221 / 21184 | 1105 ms | 2206 ms | **2206 ms** |
| 2 znaki (`ai`) | 50 | 33252 / 38951 | 1051 ms | 1911 ms | **1911 ms** |
| 2 znaki wszędzie (`na`) | 50 | 93171 / 107406 | 1093 ms | 2098 ms | **2098 ms** |
| dwa słowa (`market stock`) | 50 | 11201 / 12931 | 2907 ms | 2943 ms | **2943 ms** |
| rzadkie słowo i tydzień (`żabka`) | 11 | 11 / 11 | 26 ms | 213 ms | **213 ms** |
| częste słowo, strona 40 | 50 | 18140 / 20822 | 1194 ms | 2198 ms | **2198 ms** |
| słowo `market` + rzadki cel | 50 | 724 / 724 | 151 ms | 193 ms | **193 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4979 / 4979 | 1284 ms | 490 ms | **1284 ms** |

## B: kolumna search_text (unaccent+lower), bez indeksu

- `CREATE EXTENSION IF NOT EXISTS unaccent`: 96 ms
- `CREATE FUNCTION search_fold(text) RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT…`: 1 ms
- `ALTER TABLE posts ADD COLUMN search_text text GENERATED ALWAYS AS (search_fold(coalesce(ti…`: 6353 ms
- rozmiar posts z indeksami: 305 MB, sterta+TOAST: 260 MB, indeksy: -
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 18 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 792 / 927 | 785 ms | 716 ms | **785 ms** |
| bez trafień | 0 | 0 / 0 | 708 ms | 697 ms | **708 ms** |
| częste słowo (`jest`) | 50 | 18140 / 20822 | 700 ms | 646 ms | **700 ms** |
| średnie słowo (`market`) | 50 | 18221 / 21184 | 621 ms | 685 ms | **685 ms** |
| 2 znaki (`ai`) | 50 | 33252 / 38951 | 610 ms | 612 ms | **612 ms** |
| 2 znaki wszędzie (`na`) | 50 | 95904 / 110531 | 596 ms | 607 ms | **607 ms** |
| dwa słowa (`market stock`) | 50 | 11201 / 12931 | 818 ms | 887 ms | **887 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 11 | 9 ms | 201 ms | **201 ms** |
| częste słowo, strona 40 | 50 | 18140 / 20822 | 756 ms | 712 ms | **756 ms** |
| słowo `market` + rzadki cel | 50 | 724 / 724 | 150 ms | 151 ms | **151 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4979 / 4979 | 896 ms | 393 ms | **896 ms** |

## C: search_text + GIN pg_trgm

- `CREATE EXTENSION IF NOT EXISTS pg_trgm`: 31 ms
- `CREATE INDEX ix_posts_search_trgm ON posts USING gin (search_text gin_trgm_ops)`: 22858 ms
- rozmiar posts z indeksami: 448 MB, sterta+TOAST: 260 MB, indeksy: ix_posts_search_trgm 142 MB
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 39 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 792 / 927 | 6 ms | 5 ms | **6 ms** |
| bez trafień | 0 | 0 / 0 | 1 ms | 1 ms | **1 ms** |
| częste słowo (`jest`) | 50 | 18140 / 20822 | 251 ms | 272 ms | **272 ms** |
| średnie słowo (`market`) | 50 | 18221 / 21184 | 456 ms | 414 ms | **456 ms** |
| 2 znaki (`ai`) | 50 | 33252 / 38951 | 2511 ms | 2399 ms | **2511 ms** |
| 2 znaki wszędzie (`na`) | 50 | 95904 / 110531 | 2374 ms | 2370 ms | **2374 ms** |
| dwa słowa (`market stock`) | 50 | 11201 / 12931 | 557 ms | 557 ms | **557 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 11 | 3 ms | 5 ms | **5 ms** |
| częste słowo, strona 40 | 50 | 18140 / 20822 | 244 ms | 249 ms | **249 ms** |
| słowo `market` + rzadki cel | 50 | 724 / 724 | 516 ms | 510 ms | **516 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4979 / 4979 | 321 ms | 341 ms | **341 ms** |

## D: tsvector simple (unaccent) + GIN, prefiksy

- `DROP INDEX ix_posts_search_trgm`: 14 ms
- `ALTER TABLE posts ADD COLUMN search_tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple'…`: 16340 ms
- `CREATE INDEX ix_posts_search_tsv ON posts USING gin (search_tsv)`: 4919 ms
- rozmiar posts z indeksami: 536 MB, sterta+TOAST: 436 MB, indeksy: ix_posts_search_tsv 55 MB
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 31 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 792 / 927 | 15 ms | 3 ms | **15 ms** |
| bez trafień | 0 | 0 / 0 | 581 ms | 1 ms | **581 ms** |
| częste słowo (`jest`) | 50 | 18140 / 20822 | 445 ms | 199 ms | **445 ms** |
| średnie słowo (`market`) | 50 | 17956 / 20847 | 416 ms | 194 ms | **416 ms** |
| 2 znaki (`ai`) | 50 | 21877 / 25497 | 403 ms | 204 ms | **403 ms** |
| 2 znaki wszędzie (`na`) | 50 | 58727 / 67532 | 388 ms | 285 ms | **388 ms** |
| dwa słowa (`market stock`) | 50 | 10962 / 12643 | 22 ms | 39 ms | **39 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 11 | 3 ms | 3 ms | **3 ms** |
| częste słowo, strona 40 | 50 | 18140 / 20822 | 400 ms | 187 ms | **400 ms** |
| słowo `market` + rzadki cel | 50 | 718 / 718 | 112 ms | 210 ms | **210 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4979 / 4979 | 493 ms | 990 ms | **990 ms** |
