# Nowy przebieg w środowisku PR na nowym kodzie (target-projection, faza 4)

Ten krok sprawdza zapis faktów przez nowy kod (`PostTransitions.record` → `PostFacts`) na prawdziwym przebiegu, a nie backfill V17 (ten sprawdza `pr-env-compare.md`). Plik nie zawiera treści postów, sekretów ani adresu konta. Ciała odpowiedzi zostały tylko lokalnie, poza repozytorium.

## Przebieg

- **Środowisko:** `szczur-radar-pr-211`, API po wdrożeniu `8f766b2` (faza 3: zapis i odczyt faktów).
- **Start:** 2026-12-09, `POST /api/admin/pipeline-runs` z `{"from":"2026-12-07","to":"2026-12-07"}` jako jednorazowy admin środowiska PR. Faza 1 użyła dnia 2026-12-08 (przebieg `0cb4c867`), ten dzień jest inny.
- **Kolejka:** `2aab2272` (`retry`: zaległe posty dnia 2026-12-08) i `2f3ff647` (`range`: 2026-12-07).
- **Wynik `2f3ff647`:**
  - status `partial`, `attentionReasons` puste;
  - wszystkie kroki `succeeded`;
  - Wykop `succeeded` (427 pobranych), Reddit `succeeded` (59 pobranych);
  - pobrane 486, nowe 486, pominięte 0;
  - ocenione `ok` 382, `failed` 104 (do ponowienia), martwe 0, błędy techniczne 0.
- **Wynik `2aab2272`:** status `partial`, `attentionReasons` puste; `ok` 22, `failed` 70.
- **Push:** żaden push na gałąź nie nastąpił między startem przebiegów a ich końcem.

## Fakty zapisane przez `record`

Zapytania tylko do odczytu (`BEGIN READ ONLY … ROLLBACK` przez `railway ssh -s postgres`) dotyczyły postów zapisanych przez przebieg `2f3ff647` (`posts.first_run_id`).

| Sprawdzenie | Wynik |
| --- | --- |
| Posty `assessed` / z faktami / inwestycyjne | 382 / 382 / 287 |
| Wiersze `post_targets` tych postów | 341 |
| Cele w najnowszej ocenie `ok` postów inwestycyjnych tego przebiegu | 341 (równe wierszom) |
| Posty `assessed` z oceną `ok` bez faktów (cała baza) | 0 |
| Posty spoza zakresu inwestycyjnego z wierszami celów (cała baza, D15) | 0 |

## Lista

`GET /api/posts` z `from` = `to` = `2026-12-07`:

| Żądanie | `total` | `scopeCounts` | Dni publikacji na stronie (UTC) |
| --- | ---: | --- | --- |
| zakres `investment` | 287 | `{"investment":287,"all":382}` | 2026-12-07 |
| zakres `all` | 382 | `{"investment":287,"all":382}` | 2026-12-07 |

- Liczba `all` = 382 = ocen `ok` przebiegu.
- Liczba `investment` = 287 = postów z `posts.investment` = true.
- Trzy strony zakresu `investment` (po 100 postów) dają razem 287 postów.

## Filtr `q` po celu z tego dnia

Cel „nasdaq” wybrałem, bo był w ocenach 8 postów tego dnia jako klucz i w 12 jako fragment cytatu. Faza 1 sprawdzała cel `nvidia`.

`GET /api/posts?from=2026-12-07&to=2026-12-07&q=nasdaq`:

| Zakres | `total` | `scopeCounts` | Postów na stronie | Każdy ma cel z „nasdaq” |
| --- | ---: | --- | ---: | --- |
| `investment` | 12 | `{"investment":12,"all":12}` | 12 | tak |
| `all` | 12 | `{"investment":12,"all":12}` | 12 | tak |

- Liczba trafień równa się liczbie postów dnia, których cel zawiera „nasdaq” w cytacie (12).
- Oba liczniki zakresu są równe.
- Najwcześniejszy post na stronie ma `2026-12-06T23:35:23Z`, czyli 7.12 według czasu Warszawy.

## Katalog 30 dni

- `GET /api/targets?period=30d`:
  - okno 2026-11-09…2026-12-08;
  - `total` 421 celów (przed przebiegiem 190, `pr-env-before.md`);
  - `scopeCounts` `{"investment":502,"all":657}` (przed `{"investment":193,"all":253}`).
- `GET /api/targets?period=30d&q=nasdaq`: 10 wierszy.
  - Wiersz klucza `nasdaq` ma `posts` 10: `bullish` 1, `bearish` 5, `other` 4.
  - W dniu 2026-12-07 było 8 postów z celem o tym kluczu. Liczyłem cytat małymi literami bez `#`, co jest przybliżeniem `AnchorText`.
  - Pozostałe wiersze to inne klucze zawierające „nasdaq”, np. `nasdaqa`, `nasdaq100`.

## Wniosek

Nowy kod zapisuje fakty każdej oceny `ok` w jej transakcji: liczba wierszy celów równa się liczbie celów w ocenach, a żaden oceniony post nie jest bez faktów. Posty nowego dnia są na liście w obu zakresach, filtr `q` po ich celu je znajduje, a katalog 30 dni pokazuje ich cele.
