# Kontrola w PR env — S-54 `post-list-sorting` (kryterium 4.5)

- **Data**: 2026-12-13, ok. 20:45–20:55 UTC
- **Środowisko**: Railway `szczur-radar-pr-216` (PR #216), strona `https://szczur-radar-web-szczur-radar-pr-216.up.railway.app`
- **Wdrożony kod**: API i web z `42128ac6` (fazy 1–3, wdrożenie `SUCCESS`). `13df5ff4` (faza 4) zmienia tylko dokumenty; Railway go pominął (`SKIPPED`, brak zmian w obserwowanych plikach), więc kod aplikacji jest ten sam.
- **Narzędzia**: `curl` na `/api/*` z nagłówkiem `Origin` strony; Chromium przez `playwright-cli` z ciasteczkiem sesji wczytanym ze stanu przeglądarki.

## 1. Konto admina

Jednorazowe konto `agent-post-list-sorting@example.com` (`create-user --role admin` przez `railway ssh` w kontenerze API PR env), aktywowane losowym hasłem, według `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina…”).

- aktywacja `POST /api/auth/activation`: 204
- logowanie `POST /api/auth/login`: 200
- `GET /api/auth/me`: `"role":"admin"`

Link, token, hasło i ciasteczko były tylko w zmiennych powłoki i w plikach w scratchpadzie, usuniętych po kontroli. Konto zostaje w bazie PR env i zniknie razem z nim.

## 2. Dane — przebieg

`GET /api/posts?scope=all` dał `scopeCounts.all = 0`, więc agent uruchomił przebieg `POST /api/admin/pipeline-runs` `{"from":"2026-12-11","to":"2026-12-12","sources":["wykop","reddit"]}`.

| Pole | Wartość |
| --- | --- |
| id | `7cf0efc4-3bc8-49ce-9a61-910bb3020309` |
| status | `partial` |
| fetched / newPosts | 576 / 576 |
| assessedOk / assessedFailed | 435 / 141 |
| dead / skipped | 0 / 0 |
| sourcesFailed / sourcesEmpty | 0 / 0 |

Posty z dwóch dni warszawskich (11 i 12.12.2026), czyli tyle, ile kontrola wymaga.

## 3. Porządek „od najstarszych”

API (`size=50`):

| Zapytanie | `order` | `scopeCounts` | `total` | pierwszy `publishedAt` | ostatni `publishedAt` |
| --- | --- | --- | --- | --- | --- |
| `/api/posts?size=50` | `newest` | investment 328, all 435 | 328 | 2026-12-12T22:52:56Z | 2026-12-11T21:12:12Z |
| `/api/posts?size=50&order=oldest` | `oldest` | investment 328, all 435 | 328 | 2026-12-10T23:06:56Z | 2026-12-11T08:23:54Z |

UI (1280 px):

- bez porządku pierwszy nagłówek dnia: „Wczoraj, 12 grudnia”, przełącznik „Inwestycyjne 328” / „Wszystkie 435”;
- „Filtry” → „Kolejność” = „od najstarszych” → „Filtruj”: adres `/posts?order=oldest`, pierwszy nagłówek dnia „Piątek, 11 grudnia” (najstarszy dzień), przełącznik bez zmian „Inwestycyjne 328” / „Wszystkie 435”, przycisk „Filtry” bez licznika, znacznik „Usuń filtr: Kolejność: od najstarszych”;
- `fetch('/api/posts?order=oldest&size=1')` w tej sesji: 200, `"order":"oldest"`, `scopeCounts` 328 / 435.

## 4. Znacznik wraca do domyślnego porządku

Klik „Usuń filtr: Kolejność: od najstarszych”: adres `/posts` (bez `order`), pierwszy nagłówek dnia znów „Wczoraj, 12 grudnia”.

## 5. 375 px

Otwarty panel „Filtry” (`expanded`) z polem „Kolejność” przy 375 × 812: `document.documentElement.scrollWidth = 375`, `clientWidth = 375` — bez przewijania w poziomie.

## Wynik

Wszystkie kroki kryterium 4.5 przeszły.
