# Wyszukiwanie w treści: pomiar (425 dni, 204000 postów)

posty z faktami 199962, wiersze post_targets 302270; znaki tytułu i treści: 54776109

## E: kolumna search_text (translate+lower) + strpos, bez indeksu

- `ALTER TABLE posts ADD COLUMN search_text text GENERATED ALWAYS AS (translate(lower(coalesc…`: 5681 ms
- rozmiar posts z indeksami: 238 MB, sterta+TOAST: 193 MB, indeksy: -
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 27 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 807 / 930 | 278 ms | 246 ms | **278 ms** |
| bez trafień | 0 | 0 / 0 | 208 ms | 211 ms | **211 ms** |
| częste słowo (`jest`) | 50 | 15402 / 17712 | 305 ms | 298 ms | **305 ms** |
| średnie słowo (`market`) | 50 | 10369 / 12051 | 385 ms | 386 ms | **386 ms** |
| 2 znaki (`ai`) | 50 | 20204 / 23620 | 417 ms | 407 ms | **417 ms** |
| 2 znaki wszędzie (`na`) | 50 | 79645 / 91884 | 483 ms | 488 ms | **488 ms** |
| dwa słowa (`market stock`) | 50 | 6102 / 7115 | 388 ms | 387 ms | **388 ms** |
| 3 znaki (`usd`) | 50 | 5443 / 6256 | 300 ms | 306 ms | **306 ms** |
| pięć słów | 50 | 3904 / 4559 | 389 ms | 395 ms | **395 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 14 | 6 ms | 97 ms | **97 ms** |
| częste słowo, strona 40 | 50 | 15402 / 17712 | 297 ms | 300 ms | **300 ms** |
| słowo `market` + rzadki cel | 50 | 408 / 408 | 91 ms | 93 ms | **93 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4259 / 4259 | 351 ms | 293 ms | **351 ms** |

## F: ta sama kolumna + GIN pg_trgm; LIKE dla najdłuższego słowa, reszta i słowa < 3 znaków przez strpos

- `CREATE EXTENSION IF NOT EXISTS pg_trgm`: 80 ms
- `CREATE INDEX ix_posts_search_trgm ON posts USING gin (search_text gin_trgm_ops)`: 14322 ms
- rozmiar posts z indeksami: 358 MB, sterta+TOAST: 194 MB, indeksy: ix_posts_search_trgm 118 MB
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 212 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 807 / 930 | 3 ms | 3 ms | **3 ms** |
| bez trafień | 0 | 0 / 0 | 0 ms | 0 ms | **0 ms** |
| częste słowo (`jest`) | 50 | 15402 / 17712 | 67 ms | 76 ms | **76 ms** |
| średnie słowo (`market`) | 50 | 10369 / 12051 | 195 ms | 197 ms | **197 ms** |
| 2 znaki (`ai`) | 50 | 20204 / 23620 | 419 ms | 422 ms | **422 ms** |
| 2 znaki wszędzie (`na`) | 50 | 79645 / 91884 | 451 ms | 448 ms | **451 ms** |
| dwa słowa (`market stock`) | 50 | 6102 / 7115 | 225 ms | 230 ms | **230 ms** |
| 3 znaki (`usd`) | 50 | 5443 / 6256 | 51 ms | 54 ms | **54 ms** |
| pięć słów | 50 | 3904 / 4559 | 217 ms | 224 ms | **224 ms** |
| rzadkie słowo i tydzień | 11 | 11 / 14 | 1 ms | 2 ms | **2 ms** |
| częste słowo, strona 40 | 50 | 15402 / 17712 | 70 ms | 75 ms | **75 ms** |
| słowo `market` + rzadki cel | 50 | 408 / 408 | 91 ms | 96 ms | **96 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 4259 / 4259 | 386 ms | 289 ms | **386 ms** |
