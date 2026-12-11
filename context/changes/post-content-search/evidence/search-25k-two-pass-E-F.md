# Wyszukiwanie w treści: pomiar (52 dni, 24960 postów)

posty z faktami 24494, wiersze post_targets 37001; znaki tytułu i treści: 6818210

## E: kolumna search_text (translate+lower) + strpos, bez indeksu

- `ALTER TABLE posts ADD COLUMN search_text text GENERATED ALWAYS AS (translate(lower(coalesc…`: 586 ms
- rozmiar posts z indeksami: 29 MB, sterta+TOAST: 24 MB, indeksy: -
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 16 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 103 / 115 | 33 ms | 28 ms | **33 ms** |
| bez trafień | 0 | 0 / 0 | 29 ms | 33 ms | **33 ms** |
| częste słowo (`jest`) | 50 | 1912 / 2221 | 42 ms | 24 ms | **42 ms** |
| średnie słowo (`market`) | 50 | 1263 / 1474 | 53 ms | 31 ms | **53 ms** |
| 2 znaki (`ai`) | 50 | 2495 / 2945 | 64 ms | 36 ms | **64 ms** |
| 2 znaki wszędzie (`na`) | 50 | 9788 / 11361 | 64 ms | 35 ms | **64 ms** |
| dwa słowa (`market stock`) | 50 | 710 / 834 | 53 ms | 32 ms | **53 ms** |
| 3 znaki (`usd`) | 50 | 684 / 804 | 45 ms | 27 ms | **45 ms** |
| pięć słów | 50 | 461 / 545 | 57 ms | 35 ms | **57 ms** |
| rzadkie słowo i tydzień | 14 | 14 / 14 | 5 ms | 14 ms | **14 ms** |
| częste słowo, strona 40 | 0 | 1912 / 2221 | 41 ms | 44 ms | **44 ms** |
| słowo `market` + rzadki cel | 50 | 50 / 50 | 13 ms | 15 ms | **15 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 522 / 522 | 50 ms | 32 ms | **50 ms** |

## F: ta sama kolumna + GIN pg_trgm; LIKE dla najdłuższego słowa, reszta i słowa < 3 znaków przez strpos

- `CREATE EXTENSION IF NOT EXISTS pg_trgm`: 5 ms
- `CREATE INDEX ix_posts_search_trgm ON posts USING gin (search_text gin_trgm_ops)`: 1666 ms
- rozmiar posts z indeksami: 46 MB, sterta+TOAST: 24 MB, indeksy: ix_posts_search_trgm 16 MB
- `UPDATE posts SET technical_failures = technical_failures, stage = stage WHERE published_at…`: 26 ms

| Wyszukiwanie | strona | liczby (inw. / wsz.) | niestandardowy | ogólny | gorsza mediana |
| --- | ---: | ---: | ---: | ---: | ---: |
| rzadkie słowo | 50 | 103 / 115 | 2 ms | 2 ms | **2 ms** |
| bez trafień | 0 | 0 / 0 | 2 ms | 2 ms | **2 ms** |
| częste słowo (`jest`) | 50 | 1912 / 2221 | 38 ms | 18 ms | **38 ms** |
| średnie słowo (`market`) | 50 | 1263 / 1474 | 52 ms | 40 ms | **52 ms** |
| 2 znaki (`ai`) | 50 | 2495 / 2945 | 64 ms | 67 ms | **67 ms** |
| 2 znaki wszędzie (`na`) | 50 | 9788 / 11361 | 64 ms | 66 ms | **66 ms** |
| dwa słowa (`market stock`) | 50 | 710 / 834 | 54 ms | 41 ms | **54 ms** |
| 3 znaki (`usd`) | 50 | 684 / 804 | 41 ms | 14 ms | **41 ms** |
| pięć słów | 50 | 461 / 545 | 57 ms | 45 ms | **57 ms** |
| rzadkie słowo i tydzień | 14 | 14 / 14 | 2 ms | 2 ms | **2 ms** |
| częste słowo, strona 40 | 0 | 1912 / 2221 | 38 ms | 17 ms | **38 ms** |
| słowo `market` + rzadki cel | 50 | 50 / 50 | 13 ms | 15 ms | **15 ms** |
| słowo `jest` + rodzaj i kierunek | 50 | 522 / 522 | 50 ms | 33 ms | **50 ms** |
