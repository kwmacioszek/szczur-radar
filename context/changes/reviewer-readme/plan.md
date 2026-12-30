# reviewer-readme: README dla osoby oceniającej projekt — plan implementacji

## Overview

README w korzeniu repozytorium dla osoby, która ocenia projekt 10xDevs z zewnątrz (termin oddania 2027-01-10). W kilka minut prowadzi przez punkty z issue #223: co robi produkt, jak jest zbudowany, jak był prowadzony, jak jest sprawdzany i jak go zobaczyć. Zmiana jest poza roadmapą (Refs #223). Przy okazji `hard_deadline` w PRD dostaje dokładny dzień.

## Current State Analysis

- `README.md` (51 wierszy, po angielsku) ma tylko część „Local development on macOS” (`README.md:3`). Opisu produktu, zrzutów, architektury i odnośników do `context/` nie ma.
- `szczur-radar-web/README.md` to szablon Vite, nie dokumentacja projektu.
- W `docs/visuals/` są tylko `roadmap.svg` i koncepcje z `ui-ux-proposals/`, a zrzutów obecnego UI brak. Zrzuty w `context/foundation/ui-design/screens/` należą do projektu SPA (design-check), a w `szczur-radar-web/visual/__screenshots__/` leżą wzorce testów. Żadnego z nich README nie powinno używać.
- Atrapa API `szczur-radar-web/dev/mock-api.js` obsługuje wszystkie potrzebne widoki (domyślnie MODE `data`, AUTH `admin`), a przepis na uruchomienie jest w nagłówku pliku (`mock-api.js:212-225`).
- `context/foundation/prd.md:15` ma dziś `hard_deadline: "2027-01"` (2026-12-06 zostało już zmienione w v4), z komentarzem „dokładny dzień nieustalony”.

## Desired End State

- `README.md` po polsku prowadzi kolejno przez: co robi produkt (z 10 zrzutami w dwóch motywach), architekturę (diagram Mermaid i `docs/visuals/roadmap.svg`), sposób prowadzenia projektu, sposób sprawdzania, jak go zobaczyć i znane ograniczenia. Każda sekcja odsyła do istniejących dokumentów i nie kopiuje ich treści.
- `docs/visuals/readme/` ma 10 PNG i krótki `README.md` z przepisem na odświeżenie zrzutów.
- `docs/local-development.md` ma przeniesioną bez zmian treść o lokalnym uruchomieniu na macOS, a README do niej odsyła.
- `prd.md` ma `hard_deadline: "2027-01-10"`.
- Repozytorium nie zawiera adresu produkcji, danych logowania ani linków aktywacyjnych.

### Key Discoveries:

- Sposób uruchomienia atrapy i adresy widoków: `szczur-radar-web/dev/mock-api.js:212-225`. Motyw ustawia się przez `playwright-cli set-color-scheme light|dark`, bez klucza `szczur-radar-theme` w localStorage (`szczur-radar-web/src/theme.ts:10`, `szczur-radar-web/index.html:11-21`).
- Ścieżki widoków z danymi są w `szczur-radar-web/visual/targets.ts`: przegląd `/?day=${OVERVIEW_DAY}` (:208), post w panelu `/posts/${POST_0}` (:413), katalog `/targets?period=30d` (:435), karta `/targets/orlen?period=30d` (:449), admin `/admin` (:510).
- Usługi i crony Railway są w `.railway/railway.ts`: `szczur-radar-api` (:109), `szczur-radar-web` (:206), Postgres (:95), bucket `db-backups` (:235), cron `db-backup` `0 2 * * *` (:241-246) i cron `pipeline-trigger` `30 0 * * *` (:288-293).
- Testy: `szczur-radar-api/README.md:281` (sekcja „Testy”), `:295` (sekcja „Testy mutacyjne (PIT, S-45)”), `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java`, `szczur-radar-web/e2e/`, `szczur-radar-web/visual/` (z `axe.ts`), `.github/workflows/ci.yml` (jeden plik z zadaniami backend, mutation, web-unit, E2E+visual, kontenery, testy narzędzi, railway-config).
- Proces: wydania v0.1–v0.5 (`gh release list`), `context/foundation/roadmap.md` (`## Milestone History`), `context/foundation/lessons.md`, 88 zmian w `context/archive/`.
- Lekcja `context/foundation/lessons.md:159`: wygląd strony sprawdza agent przez `playwright-cli`, a hasła i linki nie przechodzą przez agenta.

## What We're NOT Doing

- Nie piszemy treści dokumentów, do których README odsyła. Nie zmieniamy `szczur-radar-api/README.md` ani szablonowego `szczur-radar-web/README.md`.
- Nie robimy zrzutów z produkcji ani z danymi produkcyjnymi.
- Nie wpisujemy adresu produkcji, danych logowania ani informacji o koncie demo poza zdaniem, że dane są w formularzu oddania.
- Nie zmieniamy treści przenoszonej części o macOS. Tylko ją przenosimy.
- Nie robimy wersji angielskiej README.
- Nie zmieniamy PRD przez `/10x-prd`. Edytujemy jedną linię frontmattera w miejscu (`context/foundation/CLAUDE.md`: edycja w miejscu, bez przeformatowania).
- Nie dodajemy testu w CI dla README.

## Implementation Approach

Najpierw zrzuty, bo README się do nich odwołuje. Potem tekst README i przeniesienie części o macOS. Na końcu poprawka PRD i kontrole: działające odnośniki, brak sekretów, podgląd na GitHubie. Zrzuty powstają z atrapy przez `playwright-cli`, tak jak opisuje nagłówek `mock-api.js`. Przepis na ich odświeżenie zapisujemy obok plików.

## Faza 1: Zrzuty ekranu z atrapy API

### Overview

10 zrzutów obecnego UI: 5 widoków w motywie jasnym i ciemnym, z danymi demonstracyjnymi z atrapy.

### Changes Required:

#### 1. Zrzuty

**File**: `docs/visuals/readme/<widok>-<light|dark>.png`

**Intent**: Pokazać produkt bez dostępu do instancji. Widoki: `overview` (przegląd dnia), `post` (lista postów z otwartym panelem posta), `targets` (katalog celów), `target` (karta celu), `admin` (panel admina).

**Contract**: Vite dev na :5173, `playwright-cli open && playwright-cli resize 1280 900` z korzenia repo, `run-code --filename=szczur-radar-web/dev/mock-api.js` (domyślne tryby), `goto` na ścieżki z `visual/targets.ts` (wartości `OVERVIEW_DAY` i `POST_0` odczytane z tego pliku), `set-color-scheme`, `screenshot --filename` w rzucie okna 1280×900, a nie całej strony. Pliki PNG, nazwy jak wyżej.

#### 2. Przepis na odświeżenie

**File**: `docs/visuals/readme/README.md`

**Intent**: Dać kolejnej osobie (lub agentowi) przepis na odtworzenie zrzutów po zmianie UI. Zawiera informację, że dane pochodzą z atrapy.

**Contract**: Lista poleceń `playwright-cli` i adresów dla każdego z 10 plików. Bez treści spoza tego przepisu.

### Success Criteria:

#### Automated Verification:

- W `docs/visuals/readme/` jest dokładnie 10 plików PNG o nazwach `{overview,post,targets,target,admin}-{light,dark}.png`, każdy 1280×900 (`file docs/visuals/readme/*.png`).
- `docs/visuals/readme/README.md` istnieje i wymienia wszystkie 10 plików.

#### Manual Verification:

- Agent ogląda każdy zrzut (Read) i potwierdza: właściwy widok, właściwy motyw, widoczne dane, brak nakładek błędów i stanu ładowania.

**Implementation Note**: Po fazie pokazać właścicielowi zrzuty w galerii (Artifact) przed pisaniem README.

---

## Faza 2: README w korzeniu

### Overview

Nowy `README.md` po polsku i przeniesienie części o lokalnym uruchomieniu na macOS.

### Changes Required:

#### 1. Przeniesienie części o macOS

**File**: `docs/local-development.md`

**Intent**: Zachować instrukcję lokalnego uruchomienia z bazą i API bez zaciemniania README dla oceniającego.

**Contract**: Treść `README.md:3-51` przeniesiona bez zmian, z nagłówkiem `# Local development on macOS`. Ścieżki względne poprawione względem nowego położenia (`szczur-radar-api/README.md` → `../szczur-radar-api/README.md`).

#### 2. README

**File**: `README.md`

**Intent**: Jedno miejsce, z którego oceniający w kilka minut zrozumie projekt.

**Contract**: Sekcje w kolejności:
1. Wstęp: 2–3 zdania o produkcie (klasyfikacja postów inwestycyjnych z Wykopu i Reddita przez LLM, dla zaproszonych użytkowników), odnośnik do `context/foundation/prd.md`.
2. „Jak wygląda”: zrzuty w tabeli Markdown z dwiema kolumnami (jasny | ciemny) i podpisem o danych demonstracyjnych z atrapy API.
3. „Architektura”: diagram Mermaid `flowchart` z przeglądarką, `szczur-radar-web` (Caddy, SPA Vue), `szczur-radar-api` (Spring Boot), Postgres, cronami `pipeline-trigger` (00:30 UTC) i `db-backup` (02:00 UTC → bucket `db-backups`) oraz zewnętrznymi: Wykop, Reddit przez Arctic Shift, dostawca LLM, ntfy, healthchecks.io. Krótkie zdanie, że SPA korzysta tylko z REST API (FR-032). Odnośniki do `.railway/railway.ts`, `context/foundation/infrastructure.md` i `context/deployment/deploy-plan.md`. Pod spodem `docs/visuals/roadmap.svg`.
4. „Jak projekt był prowadzony”: M-1–M-5 z odnośnikami do wydań v0.1–v0.5 na GitHubie, `context/foundation/` (PRD, roadmapa, lekcje), `context/archive/` (zmiana = folder z planem, przeglądem i postępem), łańcuch `/10x-new` → plan → implement → impl-review → archive, `REPOSITORY_GUIDELINES.md` i katalogowe `CLAUDE.md`.
5. „Jak jest sprawdzany”: testy jednostkowe i integracyjne z Testcontainers (`szczur-radar-api/README.md#testy`), `PrEnvScenariosIT.java`, PIT (`szczur-radar-api/README.md#testy-mutacyjne-pit-s-45`), Vitest, E2E Playwright na atrapie (`szczur-radar-web/e2e/`), zrzuty porównawcze i axe WCAG A/AA (`szczur-radar-web/visual/`), `.github/workflows/ci.yml` (jedno zdanie o zadaniach), bramka wdrożenia (`tools/deploy-gate/README.md`).
6. „Jak go zobaczyć”: konto demo na instancji (adres i dane logowania tylko w formularzu oddania, nigdy w repo), lokalnie przez UI na atrapie (przepis z `szczur-radar-web/dev/mock-api.js` i `docs/visuals/readme/README.md`) albo pełny stos (`docs/local-development.md`).
7. „Znane ograniczenia”: #233 (Reddit niedostępny po stronie Arctic Shift od 17.12), #219 (koszt wyszukiwania wielu częstych słów).

### Success Criteria:

#### Automated Verification:

- Każdy względny odnośnik i obraz w `README.md` i `docs/local-development.md` wskazuje istniejący plik lub katalog (skrypt w `bash`/`node` w scratchpadzie, wynik 0 błędów).
- Kotwice `#testy` i `#testy-mutacyjne-pit-s-45` odpowiadają nagłówkom w `szczur-radar-api/README.md`.
- `grep -niE 'railway\.app|up\.railway|password|hasło:|activate#|token=' README.md docs/local-development.md docs/visuals/readme/README.md` nie znajduje adresu produkcji, danych logowania ani linków aktywacyjnych (lokalne wartości testowe z części o macOS są wyjątkiem i zostają tylko w `docs/local-development.md`).

#### Manual Verification:

- Agent czyta README od początku do końca jako osoba spoza projektu: każdy punkt z #223 ma swoją sekcję, nie ma skopiowanych fragmentów innych dokumentów.

---

## Faza 3: PRD i podgląd na GitHubie

### Overview

Dokładny dzień `hard_deadline` w PRD i ocena README przez właściciela na podglądzie GitHuba.

### Changes Required:

#### 1. hard_deadline

**File**: `context/foundation/prd.md`

**Intent**: Zapisać ustalony termin oddania.

**Contract**: Wiersz 15: `hard_deadline: "2027-01-10"` z komentarzem, że termin to 2027-01-10 (wcześniej 2026-12-06, potem „2027-01”). Frontmatter `updated:` ustawiony na dzień edycji. Reszta pliku bez zmian.

### Success Criteria:

#### Automated Verification:

- `git diff main -- context/foundation/prd.md` pokazuje zmianę tylko wierszy `hard_deadline` i `updated`.
- Gałąź wypchnięta, a CI na PR zielone.

#### Manual Verification:

- Właściciel ocenia README na podglądzie GitHuba z gałęzi: diagram Mermaid się renderuje, zrzuty widać w obu kolumnach, odnośniki działają.

---

## Testing Strategy

### Manual Testing Steps:

1. Otworzyć README z gałęzi na GitHubie i przejść każdy odnośnik.
2. Sprawdzić, czy diagram Mermaid renderuje się w jasnym i ciemnym motywie GitHuba.
3. Uruchomić przepis z `docs/visuals/readme/README.md` dla jednego zrzutu i porównać wynik.

## References

- Issue: #223 (punkty i „Gotowe, gdy”), ograniczenia: #233, #219
- Atrapa API: `szczur-radar-web/dev/mock-api.js:212-225`
- Widoki: `szczur-radar-web/visual/targets.ts:208,413,435,449,510`
- Infrastruktura: `.railway/railway.ts:95-293`
- Testy: `szczur-radar-api/README.md:281,295`, `.github/workflows/ci.yml`
- Lekcja o sprawdzaniu stron: `context/foundation/lessons.md:159`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Zrzuty ekranu z atrapy API

#### Automated

- [x] 1.1 10 plików PNG {overview,post,targets,target,admin}-{light,dark}.png 1280×900 w docs/visuals/readme/ — 419c8584
- [x] 1.2 docs/visuals/readme/README.md wymienia wszystkie 10 plików — 419c8584

#### Manual

- [x] 1.3 Agent obejrzał każdy zrzut: widok, motyw, dane, brak błędów i ładowania — 419c8584

### Phase 2: README w korzeniu

#### Automated

- [x] 2.1 Względne odnośniki i obrazy w README.md i docs/local-development.md istnieją — 8c865882
- [x] 2.2 Kotwice #testy i #testy-mutacyjne-pit-s-45 pasują do nagłówków — 8c865882
- [x] 2.3 Grep bez adresu produkcji, danych logowania i linków aktywacyjnych — 8c865882

#### Manual

- [x] 2.4 README przeczytane jako osoba z zewnątrz: każdy punkt #223 ma sekcję, bez kopiowania treści — 8c865882

### Phase 3: PRD i podgląd na GitHubie

#### Automated

- [x] 3.1 Diff prd.md tylko w wierszach hard_deadline i updated — 28b4ef9f
- [x] 3.2 Gałąź wypchnięta, CI na PR zielone

#### Manual

- [x] 3.3 Właściciel ocenił README na podglądzie GitHuba
