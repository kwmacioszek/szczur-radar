# S-57 — kontrola w PR env (kryterium 4.4)

- **Kiedy:** 2026-12-07, 23:25–23:37 UTC (2026-12-08 w Warszawie, więc D-1 = 2026-12-07).
- **PR:** #209, commit `d766a77` (issue #189).
- **Środowisko:** `szczur-radar-pr-209`, strona `https://szczur-radar-web-szczur-radar-pr-209.up.railway.app`.
- **Kod w środowisku:** `d766a77` zmienia tylko dokumenty, więc Railway pominął jego wdrożenie („watched paths not modified”). Działają wdrożenia API `74f02894` (`e53de7a`, SUCCESS) i strony `321f834a` (`d17178d`). `git diff e53de7a d766a77 -- szczur-radar-api` i `git diff d17178d d766a77 -- szczur-radar-web` są puste, więc to kod commita `d766a77`.
- **Narzędzia:** `curl` na `/api/*` strony z nagłówkiem `Origin`, Chromium przez `playwright-cli` z ciasteczkiem sesji wczytanym ze stanu w scratchpadzie (bez wpisywania hasła).

Sekrety (link aktywacyjny, token, hasło, ciasteczko) były tylko w zmiennych powłoki i w plikach scratchpadu. Po kontroli sesja została wylogowana (`POST /api/auth/logout` → 204), a pliki usunięte.

## Wyniki

| Krok | Wynik |
|---|---|
| 0. CI i wdrożenie | PASS |
| 1. Konto admina i sesja | PASS |
| 2. Przebieg D-1, gdy katalog pusty | PASS |
| 3. „Cele” z nawigacji, Posty = suma koszyków | PASS |
| 4. „Posty” wiersza a lista postów celu | PASS |
| 5. Okres i kolejność zmieniają adres i liczby | PASS, z uwagą |
| 6. Nazwa celu prowadzi do `/posts?q=<klucz>` ze znacznikiem | PASS |
| 7. 375 px bez poziomego przewijania strony | PASS |

### 0. CI i wdrożenie

- `gh pr checks 209`: wszystkie zadania zielone, w tym `backend (Maven verify)`, `mutation (PIT on the core)`, `web E2E tests (Playwright)` (z krokiem wizualnym), `web container smoke test` i `railway config (plan + apply IaC)`. Przebieg CI 47944381922 zakończył się `success`.
- `GET /api/ready` → 200.

### 1. Konto admina

- `RAILWAY_PROJECT_ID=<projekt> railway ssh -s szczur-radar-api -e szczur-radar-pr-209 -- java -jar /app/target/szczur-radar-api.jar create-user --email agent-target-catalog@example.com --role admin` → exit 0, link przechwycony do zmiennej.
- Hasło z `openssl rand`. `POST /api/auth/activation` → 204, `POST /api/auth/login` → 200, `GET /api/auth/me` → `role: admin`.

### 2. Przebieg

- Przed przebiegiem `GET /api/targets?period=30d&scope=all` → `scopeCounts` `{investment: 0, all: 0}`, `total` 0 (także `yesterday` i `7d`).
- `POST /api/admin/pipeline-runs` z `{"from":"2026-12-07","to":"2026-12-07"}` → 202, jeden przebieg `range` z obu źródeł.
- **Przebieg `28d3cbd7-740c-4b41-baa1-20aa1c35d7b2`:** status `partial`, `attentionReasons` puste.
  - fetched 487 (wykop 428 `succeeded`, reddit 59 `succeeded`), skipped 0, new 487;
  - ok 374, failed 113, dead 0, błędy przetwarzania 0;
  - koniec o 23:31:43 UTC.
- Po przebiegu `GET /api/targets?period=7d` → `total` 225 celów, `scopeCounts` `{investment: 282, all: 374}`. `scopeCounts.all` równa się `assessedOk` przebiegu (374). W API we wszystkich 225 wierszach Posty = Wzrostowe + Spadkowe + Pozostałe.

### 3. Ekran „Cele”

- Na `/posts` klik „Cele” w nawigacji „Główna” → `/targets`. „Cele” ma `aria-current="page"`, h1 „Cele”, podtytuł „225 celów w postach z ostatnich 7 dni”.
- Grupy: „Zakres postów: Inwestycyjne 282 (wybrane) | Wszystkie 374” i „Okres: Wczoraj | 7 dni (wybrane) | 30 dni”. Stronicowanie „Strona 1 z 5”.
- Tabela ma 50 wierszy, a w każdym Posty = suma koszyków (0 rozbieżności). Pierwsze wiersze: Nvidia 23 (10/7/6), nvidii 8 (3/5/0), XTB 8 (3/2/3).

### 4. Porównanie z listą postów

Okno katalogu `[from, to]` = 2026-12-01…2026-12-07 (dni warszawskie). Dla każdego klucza skrypt pobrał wszystkie strony `/api/posts?q=<klucz>&scope=all&size=100`. Policzył posty z `publishedAt` (w dniu warszawskim) w oknie, których cel normalizuje się do klucza (NFC, białe znaki, małe litery, wiodące `#`).

| Klucz | „Posty” w katalogu | Lista: wszystkie | Poza oknem | W oknie z celem o kluczu | Równe |
|---|---:|---:|---:|---:|---|
| nvidia | 23 | 24 | 0 | 23 | tak |
| nvidii | 8 | 8 | 0 | 8 | tak |
| xtb | 8 | 8 | 0 | 8 | tak |
| gielda | 6 | 6 | 0 | 6 | tak |
| nasdaq | 6 | 11 | 0 | 6 | tak |
| bitcoina | 5 | 5 | 0 | 5 | tak |

Lista dopasowuje „zawiera”, więc może pokazać więcej postów (nvidia 24, nasdaq 11), zgodnie z decyzją w planie. Liczba postów z celem o danym kluczu jest równa w każdym wierszu, bez różnic z przyczyn z `research.md:235`.

### 5. Okres i kolejność

| Akcja | Adres | Obserwacja |
|---|---|---|
| „Wczoraj” | `/targets?period=yesterday` | „Wczoraj” wybrane, podtytuł „225 celów w postach z wczoraj”, fokus na h1 |
| „30 dni” | `/targets?period=30d` | „30 dni” wybrane, podtytuł „… z ostatnich 30 dni”, fokus na h1 |
| „Kolejność: liczba postów” | `/targets?period=30d&order=name` | pierwsze wiersze zmieniły się z Nvidia 23, nvidii 8, XTB 8 na $ASTS 1, $CRDO 1, $MU 1, $NVDA 2 |
| „Wszystkie” | `/targets?period=30d&scope=all&order=name` | „Wszystkie 374” wybrane, tabela bez zmian (decyzja planu) |

**Uwaga:** liczby celów i postów są takie same dla wszystkich trzech okresów (225 celów, 282/374 postów). PR env ma posty tylko z jednego dnia (D-1, 2026-12-07), który mieści się w każdym okresie. Zmieniają się adres, wybrana opcja, podtytuł i kolejność wierszy. Drugi przebieg dla D-2, który pokazałby różne liczby dla „Wczoraj” i „7 dni”, odrzuciła kontrola uprawnień agenta, więc nie został uruchomiony. Granicę okresów na danych sprawdzają `PrEnvScenariosIT` (7d i 30d na nagranych dniach) i IT trasy (granice dni warszawskich).

### 6. Przejście do postów celu

- Na `/targets?scope=all` klik nazwy „XTB” → `/posts?q=xtb&scope=all`.
- Znacznik „Cel: xtb” (przycisk „Usuń filtr: Cel: xtb”), „Filtry: 1”, „Wyczyść filtry”, status „Pasujące do filtra: 8”. Zakres „Wszystkie 8” jest zachowany i wybrany.

### 7. Szerokość przy 375 px

- Okno 375 px, jasny i ciemny motyw, `/targets` i `/targets?period=30d&order=name`: `document.documentElement.scrollWidth` = 375, `document.body.scrollWidth` = 375.
- Ramka tabeli (`role="region"`, `tabindex="0"`) ma `clientWidth` 349 i `scrollWidth` 787, czyli przewija się wewnątrz siebie.
- **Uwaga do galerii:** nazwy w kolumnie „Cel” się nie łamią (`white-space: nowrap`). Najdłuższa nazwa na stronie ma 43 znaki (fraza zwrócona przez model jako cel), więc kolumna „Cel” ma ok. 478 px i przy 375 px żadna liczba nie mieści się w ramce bez przewijania jej w bok. Prototyp przy 375 px pokazuje kolumnę „Posty”. To do decyzji właściciela, a nie błąd kryterium.

## Galeria

https://claude.ai/artifact/5imdNsLzqhufXgKAGQBbWu (prywatna, do udostępnienia przez właściciela)

Zawiera prototyp `targets-{light,dark}-{375,1280}` obok wzorców `view-targets*`, sekcje kitchen sinka „Pasek proporcji” i „Grupa opcji” (ze stanami hover/focus) oraz pasek aplikacji z „Cele” (`view-posts`, kitchen sink „Pasek aplikacji”). Do tego zrzuty z PR env (`/targets`, jasny i ciemny, 1280 i 375 px) i listę różnic do oceny.
