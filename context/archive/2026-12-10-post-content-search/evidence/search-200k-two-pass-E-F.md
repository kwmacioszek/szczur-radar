# Wyszukiwanie w treści: pomiar (425 dni, 204000 postów)

posty z faktami 199962, wiersze post_targets 302270; znaki tytułu i treści: 54776109

## E: kolumna search_text (translate+lower) + strpos, bez indeksu

- `ALTER TABLE posts ADD COLUMN search_text text GENERATED ALWAYS AS (translate(lower(coalesc…`: 4647 ms
- rozmiar posts z indeksami: 239 MB, sterta+TOAST: 193 MB, indeksy: -
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 32 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 807 / 930 | 290 ms | 285 ms | **290 ms** |
| bez trafień | 0 | 0 / 0 | 596 ms | 597 ms | **597 ms** |
| częste słowo (`jest`) | 50 | 15402 / 17712 | 314 ms | 299 ms | **314 ms** |
| średnie słowo (`market`) | 50 | 10369 / 12051 | 354 ms | 318 ms | **354 ms** |
| 2 znaki (`ai`) | 50 | 20204 / 23620 | 411 ms | 417 ms | **417 ms** |
| 2 znaki wszędzie (`na`) | 50 | 79645 / 91884 | 406 ms | 410 ms | **410 ms** |
| dwa słowa (`market stock`) | 50 | 6102 / 7115 | 384 ms | 385 ms | **385 ms** |
| 3 znaki (`usd`) | 50 | 5443 / 6256 | 349 ms | 307 ms | **349 ms** |
| pięć słów | 50 | 3904 / 4559 | 395 ms | 396 ms | **396 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 14 | 7 ms | 195 ms | **195 ms** |
| częste słowo, strona 40 | 50 | 15402 / 17712 | 595 ms | 352 ms | **595 ms** |
| słowo `market` + rzadki cel | 50 | 408 / 408 | 184 ms | 191 ms | **191 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4259 / 4259 | 715 ms | 591 ms | **715 ms** |

## F: ta sama kolumna + GIN pg_trgm; LIKE dla najdłuższego słowa, reszta i słowa < 3 znaków przez strpos

- `CREATE EXTENSION IF NOT EXISTS pg_trgm`: 26 ms
- `CREATE INDEX ix_posts_search_trgm ON posts USING gin (search_text gin_trgm_ops)`: 14986 ms
- rozmiar posts z indeksami: 358 MB, sterta+TOAST: 194 MB, indeksy: ix_posts_search_trgm 118 MB
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 206 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 807 / 930 | 5 ms | 5 ms | **5 ms** |
| bez trafień | 0 | 0 / 0 | 1 ms | 0 ms | **1 ms** |
| częste słowo (`jest`) | 50 | 15402 / 17712 | 122 ms | 138 ms | **138 ms** |
| średnie słowo (`market`) | 50 | 10369 / 12051 | 372 ms | 415 ms | **415 ms** |
| 2 znaki (`ai`) | 50 | 20204 / 23620 | 491 ms | 414 ms | **491 ms** |
| 2 znaki wszędzie (`na`) | 50 | 79645 / 91884 | 403 ms | 409 ms | **409 ms** |
| dwa słowa (`market stock`) | 50 | 6102 / 7115 | 435 ms | 443 ms | **443 ms** |
| 3 znaki (`usd`) | 50 | 5443 / 6256 | 91 ms | 105 ms | **105 ms** |
| pięć słów | 50 | 3904 / 4559 | 395 ms | 407 ms | **407 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 14 | 3 ms | 4 ms | **4 ms** |
| częste słowo, strona 40 | 50 | 15402 / 17712 | 120 ms | 138 ms | **138 ms** |
| słowo `market` + rzadki cel | 50 | 408 / 408 | 183 ms | 192 ms | **192 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4259 / 4259 | 694 ms | 592 ms | **694 ms** |
