# Odchudzenie zasad repozytorium — plan implementacji

## Overview

`REPOSITORY_GUIDELINES.md` ma 105 KB, czyli ok. 15,4 tys. słów i ok. 26 tys. tokenów. `@` w `CLAUDE.md` i `AGENTS.md` ładuje go w każdej sesji. Po zmianie ma 200–400 słów, a powstaje skillem kursu `/10x-agents-md` przez „Full regenerate”. Zasady, których nie pilnuje test, trafiają do ok. 10 plików `CLAUDE.md` w katalogach, których dotyczą, po 120–250 słów (zakres katalogu w `/10x-agents-md`). Opisy zostają w kodzie, README i `deploy-plan.md`, a w pliku głównym zostają do nich odnośniki. Żadna zasada nie ginie: `mapping.md` daje każdemu zdaniu nowe miejsce, dowód testu albo powód usunięcia. Bloki kursu 10x-cli znikają z `CLAUDE.md` i `AGENTS.md`.

## Current State Analysis

- **Rozmiar pliku:** 84 linie, 15 444 słowa, 105 161 bajtów. Najdłuższe linie:
  - 16: inwentarz pakietów API, 23 tys. znaków;
  - 57: katalog komponentów UI, 16 tys.;
  - 17: trasy SPA, 11 tys.;
  - 46: pliki kontraktu, 4 tys.;
  - 48: testy wizualne, 3,3 tys.

  Nazwy etapów (`S-NN`/`F-0N`) padają 146 razy. Plik zmieniło 73 commitów, w grudniu prawie każdy slice. Żaden skill kursu nie każe go uzupełniać. Rósł, bo plany slice'ów miały krok „Zasady repozytorium” (np. `context/archive/2026-12-16-search-target-feed-cost/plan.md`, faza 3, „#### 2. Zasady repozytorium”).
- **Zasady według testów** (klasyfikacja podagenta, kotwice sprawdzone wyrywkowo): ok. 90 zasad. Ok. 42 pilnuje test lub CI, całkiem albo częściowo, m.in.:
  - `AuthorizationCompletenessIT:50-92` (`PUBLIC_ROUTES`, deny-by-default, `RouterFunction`);
  - `AdminRoleIT:55-56`, `ClosedSetsIT`;
  - `ContractRoutesIT`, `ContractVariantsTest:50-97`;
  - `shapes.test.ts`, `rules.test.ts`, `SpaRulesTest`, `responseTypes.test.ts`;
  - `styleContract.test.ts:153,264`, `visual/baselines.spec.ts`;
  - `SurvivingMutantsTest`, `MutantRegistryTest`, `RecordedDaysTest`;
  - `tools/db-backup/test.sh` (klasyfikacja w `tables.sh`), `tools/deploy-gate/gate.jq:27,101`;
  - `ci.yml:147-158` (wersja Playwright).

  Ok. 48 nie pilnuje nic. Krytyczne zasady bez testu:
  - niezmienność `context/archive/`;
  - SPA tylko przez REST (FR-032);
  - brak publicznej rejestracji i automatycznych e-maili;
  - Flyway tylko naprzód;
  - sekrety (link aktywacyjny, klucze LLM, `NTFY_*`, zapieczętowane na produkcji);
  - `/internal` poza proxy Caddy;
  - brak path-filter w `ci.yml` (jest tylko komentarz w `ci.yml:3-5`);
  - brak merge'a przy przebiegu `RUNNING` i w oknie 00:30–01:30 UTC;
  - merge tylko przez człowieka;
  - `variables.ignore`/`preserve()` (częściowo pilnuje bramka, ale `main` wtedy staje).
- **Gdzie treść już jest:**
  - linia 16: tabela „Struktura” w `szczur-radar-api/README.md:12-37` (wiersze `posts` i `text` są nieaktualne) oraz zagnieżdżone `CLAUDE.md` (`pipeline`, `sources`, `llm`, `agents/assessor`, `measurement`);
  - linie 63–86: sekcje `context/deployment/deploy-plan.md` (S-05:460, S-06:728, S-08:1115, S-11:1557, S-14:906, S-18:1672, S-20:1930, S-25:1887, S-34:2281, F-01:254, F-04:1186, `deploy-verification-hardening`:1479, `self-hosted-pr-runner`:876), a do tego `ci.yml` i `.railway/railway.ts`;
  - `tools/*`: własne README;
  - linie 46–49: nagłówki `ContractRegistry.java`, `samples.ts`, `e2e/fixtures.ts:1-4`, `context/foundation/test-stack.md` (`## E2E`), `playwright.visual.config.ts:1-6`, `AcceptedMutants.java`, `szczur-radar-api/README.md:288-304`;
  - linia 57: komentarze w plikach `.vue` i sekcje `KitchenSinkView.vue`.
- **Treść bez innego miejsca:**
  - reguły `posts/` (lista, wyszukiwanie, katalog, karta, przegląd dnia) są tylko w sekcjach `deploy-plan.md:2650-3360`; dokumentu w samym pakiecie nie ma;
  - klucze adresu SPA są tylko w kodzie (`src/feedFilter.ts`, `targetsQuery.ts`, `overviewQuery.ts`, `router/index.ts:55-149`);
  - `szczur-radar-web/README.md` to szablon Vite;
  - zdanie o `tools/render_roadmap_svg.py`.
- **Błędy w pliku:**
  - linia 7 odsyła do bloku 10x-cli, w którym nie ma zasady o `context/archive/` (`grep -n archive CLAUDE.md AGENTS.md` nic nie zwraca);
  - linia 85 („Before implementing authentication…”) była krokiem jednorazowym, wykonanym w S-07;
  - linia 48 wskazuje `context/changes/visual-regression/visual-breaks.md`, a plik jest w `context/archive/2026-11-16-visual-regression/`.
- **Bloki kursu:** `CLAUDE.md` ma blok M5L5 (zasady `/goal`, ładowany w każdej sesji), `AGENTS.md` blok M2L5 (`/10x-ui`). Właściciel uznał, że były potrzebne tylko do lekcji.
- **Odwołania do nazwy pliku:**
  - `.editorconfig:49` (zostaje prawdziwe, bo zasada o `context/` zostaje w Hard Rules);
  - `MappedRoutes.java:33` (Javadoc: wzorzec tras admina „to kontrakt REPOSITORY_GUIDELINES.md”);
  - `sources/CLAUDE.md:6`;
  - `deploy-plan.md:1964,2584,2586`.

## Desired End State

- `REPOSITORY_GUIDELINES.md` ma 200–400 słów (`wc -w`) i spełnia pięciu strażników `/10x-agents-md`:
  - długość;
  - brak wieloliniowych fragmentów;
  - każda zasada sprawdzalna;
  - brak zbędnej wiedzy;
  - krytyczne zasady w pierwszej jednej trzeciej.

  Zawiera Hard Rules, polecenia, mapę katalogów z odnośnikami do plików w katalogach i zasadę przeciw rozrostowi.
- Każdy nowy plik `CLAUDE.md` w katalogu ma 120–250 słów i zawiera tylko zasady oraz pułapki swojego katalogu, z odnośnikami do testów i dokumentów.
- `context/changes/slim-repository-guidelines/mapping.md` ma wiersz dla każdego zdania starego pliku. Każdy wiersz ma niepuste miejsce docelowe, a jego słowo kluczowe da się znaleźć `grep`em w tym miejscu albo w podanym teście.
- `CLAUDE.md` i `AGENTS.md` zawierają tylko `@REPOSITORY_GUIDELINES.md`.
- `/10x-rule-review` na nowym pliku daje werdykt nie gorszy niż przed zmianą w każdej z 5 kontroli, a kontrolę 5 (kolejność) zalicza (OK).
- W zadaniu porównawczym odpowiedź na nowej wersji obejmuje nie mniej pozycji z listy kontrolnej niż odpowiedź na starej.

### Key Discoveries:

- `/10x-agents-md` na istniejącym pliku wchodzi w Update path i sam mówi, że nie przepisuje od zera. Create path daje dopiero opcja „Full regenerate” z kroku 5 (`.claude/skills/10x-agents-md/SKILL.md:159-163`). Pełna ścieżka z `.md` zapisuje plik dosłownie tam, więc działa też dla `…/CLAUDE.md` (`SKILL.md:31`).
- Zakres katalogu w `/10x-agents-md` to 120–250 słów, a w miejsce strażnika 5 wchodzi „najpierw zasady lokalne” (`SKILL.md:55-57`).
- Przy pliku o długich liniach kontrola 1 w `/10x-rule-review` liczy linie, nie słowa, więc dziś daje OK przy 105 KB (`.claude/skills/10x-rule-review/SKILL.md`, kontrola 1). Dlatego porównanie przed i po opiera się też na `wc -w`.
- Zasada atomowej zmiany z `/10x-rule-review` (krok 5e): każda zmiana strukturalna osobno, sprawdzona zadaniem. Stąd osobne fazy: pliki w katalogach, potem plik główny.
- Nowe pliki obok testów ich nie zaczerwienią:
  - `ContractVariantsTest.java:74-76` i testy Vitest w `src/contract/` filtrują `*.json`;
  - `visual/baselines.spec.ts:31` czyta tylko `visual/__screenshots__/`.
- Watch patterns obejmują `szczur-radar-api/**` i `szczur-radar-web/**` (`.railway/railway.ts:112,205`), więc merge przebuduje API i SPA. Pliki w `.github/` i `.railway/` deployu nie wywołują.

## What We're NOT Doing

- `pipeline/CLAUDE.md` (14,6 tys. słów, 99 KB) i pozostałe istniejące pliki w katalogach (`sources` 2,5 tys., `llm` 1,7 tys.) zostają bez zmian, poza jednym odwołaniem w `sources/CLAUDE.md:6`. Ładują się tylko przy pracy w swoim katalogu. Proponujemy osobną zmianę tą samą metodą, po tej (`/10x-new slim-pipeline-claude-md`).
- Nie zmieniamy nazwy `REPOSITORY_GUIDELINES.md` ani nie wpisujemy reguł wprost do `CLAUDE.md`.
- Bloków 10x-cli nie ujednolicamy, tylko je usuwamy. Następne `10x_cli get` dodałoby je z powrotem i to akceptujemy.
- Nie budujemy testu ani kroku CI pilnującego rozmiaru pliku. Zasada przeciw rozrostowi zostaje zasadą w pliku.
- Nie przepisujemy `deploy-plan.md`, `ui-design.md` ani README narzędzi. Zmieniamy tylko odwołania do `REPOSITORY_GUIDELINES.md` w `deploy-plan.md`, `ui-design.md:561` i `ui-ux-proposals.md:55` oraz nieaktualne wiersze tabeli „Struktura” w `szczur-radar-api/README.md`, gdy `mapping.md` wskazuje je jako nowe miejsce opisu.
- Nie zmieniamy kodu ani testów, poza Javadokiem `MappedRoutes.java:33`.

## Implementation Approach

Kolejność gwarantuje, że żadna zasada nie zostaje bez miejsca:
1. Najpierw punkt odniesienia: karta `/10x-rule-review` i zadanie porównawcze na starym pliku. Do tego pełne mapowanie, które wskazuje docelowe miejsce każdego zdania.
2. Potem powstają pliki w katalogach, a stary plik główny jeszcze leży obok.
3. Dopiero wtedy `/10x-agents-md` przepisuje plik główny.
4. Na końcu ta sama karta i to samo zadanie na nowej wersji.

Skille kursu wykonują pracę (`/10x-agents-md`, `/10x-rule-review`). Plan dostarcza im brief i bramki: liczby słów, `mapping.md` i listę kontrolną.

Plik w katalogu leży tam, gdzie leżą pliki, których dotyczy jego zasada, bo Claude Code ładuje zagnieżdżony `CLAUDE.md`, gdy agent czyta plik w tym katalogu. W pliku głównym zostaje tylko to, co obowiązuje, zanim agent otworzy jakikolwiek plik: merge, sekrety, okno nocne, `context/`, PRD, granice modułów.

Klasy zdań w `mapping.md` i ich miejsce:
- **hard** (krytyczna, ogólnorepozytoryjna, bez testu): plik główny. Do tej klasy należy też każda zasada wyzwalana czynnością, a nie plikiem: ustawienie zmiennej Railway (MCP, `railway variables`), sekret, merge, push. Zagnieżdżony `CLAUDE.md` ładuje się dopiero przy Read, Edit lub Write pliku z jego katalogu, ewentualnie przy `cat`/`grep` na jednym pliku; Grep, Glob ani `ls` go nie ładują (code.claude.com/docs/en/memory). Taka zasada w `.railway/CLAUDE.md` nie zadziałałaby, gdy agent ustawia zmienną bez czytania `railway.ts` (`lessons.md:169`);
- **local** (zasada lub pułapka katalogu bez testu): `CLAUDE.md` katalogu;
- **enforced** (pilnuje test): odnośnik do testu w `CLAUDE.md` katalogu albo nic, jeśli komunikat testu tłumaczy się sam; dowód to `path:line` asercji;
- **fact** (opis): istniejące miejsce (kod, README, `deploy-plan.md`), a gdy jest nieaktualne, poprawka tam;
- **history** („since S-NN”): sekcja w `deploy-plan.md` albo archiwum zmiany, z dowodem, że już tam jest;
- **stale**: usunięte, z dowodem.

## Critical Implementation Details

- **Kolejność:** faza 3 zaczyna się dopiero, gdy każdy wiersz `local` i `fact` w `mapping.md` ma potwierdzone miejsce (faza 2). Odwrotna kolejność zostawiłaby zasadę bez miejsca w commicie pośrednim.
- **Zadanie porównawcze musi iść na czystej i równej wersji.** Obie wersje to osobne worktree w tym samym katalogu scratchpadu: „stara” na `af970483`, „nowa” na commicie fazy 3. W obu ten sam prompt, `claude -p` bez narzędzi zapisu (`--disallowedTools Edit Write NotebookEdit`), świeża sesja i bez źródeł użytkownika: bez `~/.claude/CLAUDE.md` i bez pamięci automatycznej (np. `--setting-sources project`). Przed pierwszym przebiegiem trzeba sprawdzić, że flaga naprawdę wyłącza pamięć: odpowiedź nie może cytować `MEMORY.md`. Jeśli nie wyłącza, szukamy innego sposobu (zmienna środowiskowa albo ustawienie). Każda wersja dostaje 3 przebiegi, a bramka porównuje medianę liczby pozycji „tak”. Wyniki idą do `evidence/` z hashem commita.
- **`db/migration/CLAUDE.md` w jarze:** `src/main/resources` kopiuje się w całości (`pom.xml` nie ma wykluczeń), więc plik trafi do `BOOT-INF/classes/db/migration/` i do obrazu. Przyjmujemy to świadomie. Flyway 11 bierze tylko pliki `.sql` (`Scanner`: inne pomija z logiem DEBUG), `tools/db-backup/test.sh:40,99` filtruje `^V[0-9]+__.+\.sql$`, a żaden test nie listuje tego katalogu. Pozostałe pliki w katalogach leżą w `src/main/java` albo poza modułami i do artefaktów nie trafiają.
- **Wdrożenie:** merge tej zmiany przebuduje API i SPA, bo nowe pliki leżą w `szczur-radar-api/` i `szczur-radar-web/`. Obowiązują zwykłe zasady: żadnego merge'a przy przebiegu `RUNNING` ani w oknie 00:30–01:30 UTC.

## Phase 1: Punkt wyjścia i mapowanie

### Overview

Zapisać punkt odniesienia starego pliku i pełne mapowanie zdań. Pliki repo spoza folderu zmiany się nie zmieniają.

### Changes Required:

#### 1. Gałąź, issue, PR

**File**: GitHub (issue, PR), gałąź `feature/slim-repository-guidelines`

**Intent**: Zgodnie z workflow repo: nowe issue `slim-repository-guidelines: …` (zmiana spoza roadmapy) i PR szkicowy z `Refs #<issue>`. Folder zmiany idzie w pierwszym commicie. Gałąź już istnieje od `af970483`; przed startem trzeba sprawdzić, że to nadal `origin/main`.

**Contract**: komentarz w issue z identyfikatorem zmiany, gałęzią i linkiem do PR.

#### 2. Karta przed zmianą

**File**: `context/changes/slim-repository-guidelines/evidence/rule-review-before.md`

**Intent**: Uruchomić `/10x-rule-review REPOSITORY_GUIDELINES.md` i zapisać kartę wyników. W kroku 5d wybrać „nie, zostaw sugestię w raporcie”, bo skill nie może edytować pliku w tej fazie. Dopisać `wc -w`, `wc -c` i liczbę nazw etapów (`grep -o "S-[0-9]*\|F-0[0-9]"`).

**Contract**: karta w formacie skilla (5 kontroli) plus trzy liczby.

#### 3. Zadanie porównawcze na starej wersji

**File**: `context/changes/slim-repository-guidelines/evidence/representative-task.md` (prompt, lista kontrolna, wynik „przed”)

**Intent**: Prompt: „Plan only, no edits: add a `@Nullable` field to a response record the SPA reads, and a new admin route `GET /api/admin/<x>` the SPA reads. List every file to change and every rule, test and guard that applies.” Uruchomić go 3 razy przez `claude -p` w świeżym worktree na `af970483` w scratchpadzie, bez źródeł użytkownika (zob. „Critical Implementation Details”). Listę kontrolną (ok. 10 pozycji) wziąć z `mapping.md`, m.in.:
- trasa pod `/api/admin/`, co pokrywa `AdminRoleIT`;
- deny-by-default;
- plik JSON, próbka i typ TS w tym samym PR;
- wariant `null`/nie-`null` w `ContractVariantsTest` albo wpis w `KNOWN_GAPS`;
- brak `?:` w typach odpowiedzi;
- wpis w `ContractRegistry.SHAPES`;
- trasa w mocku i w `ROUTES` testu `mockApi.test.ts`;
- test E2E nowego przepływu;
- jedna gałąź, PR i issue; merge tylko przez człowieka.

Ocenić każdą z 3 odpowiedzi „przed” (które pozycje padły) i zapisać medianę liczby „tak”.

**Contract**: prompt i lista kontrolna są stałe; faza 4 używa ich bez zmian.

#### 4. Mapowanie zdanie po zdaniu

**File**: `context/changes/slim-repository-guidelines/mapping.md`

**Intent**: Każde zdanie starego pliku, a w liniach 16, 17 i 57 każda pozycja wyliczenia (pakiet, trasa, komponent), dostaje wiersz. Klasa i miejsce docelowe według reguł z „Implementation Approach”. Podstawą jest klasyfikacja podagenta i mapa istniejących miejsc z tego planu („Current State Analysis”). Każda kotwica testu i dokumentu jest sprawdzona.

**Contract**: tabela `linia | zdanie (≤15 słów) | klasa | miejsce docelowe | dowód (path:line) | słowo kluczowe do grep`. Na końcu lista nowych plików w katalogach z wierszami, które do nich trafiają, oraz szacowana liczba słów każdego.

Docelowe pliki w katalogach (`mapping.md` może dodać lub połączyć pliki, jeśli któryś przekroczyłby 250 słów albo miałby mniej niż 3 zasady):

| Plik | Zakres |
| --- | --- |
| `.github/CLAUDE.md` | brak path-filter, łańcuch `needs:`, zmienne `CI_RUNNER*` |
| `.railway/CLAUDE.md` | przy edycji `railway.ts`: deklaracja `preserve()` albo wzorzec w `variables.ignore` dla zmiennej ustawianej ręcznie, nigdy `ignore` dla klucza z deklaracją, `checkSuites`, pole nieznane SDK. Ustawianie zmiennej ręcznie, nowa zmienna tuż przed merge'em i zapieczętowane sekrety to czynności, więc są `hard` |
| `szczur-radar-api/CLAUDE.md` | `*Test` i `*IT`, prawdziwe payloady w fixtures, trasy (deny-by-default, `/api/admin/`, `/internal/` → testy), enumy i `CHECK`, `ddl-auto=none`, własny executor, testy czekające na wątki poza PIT, `PrEnvScenariosIT` zamiast klikania w PR env, klucz do nagrań tylko z powłoki, nowy `AlertEvent` dla nowej ścieżki błędu |
| `szczur-radar-api/src/main/resources/db/migration/CLAUDE.md` | tylko naprzód, `tables.sh`, cztery zbiory `CHECK` źródła, migracja dla zmiany encji |
| `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/CLAUDE.md` | fakty tylko przez `PostFacts`, `findLatestOk` jako jedna reguła, teksty SQL wybierane w Javie (nigdy jeden tekst z przełącznikiem), `target_key()` = `AnchorText`, `search_fold` = `rules.json`, sonda kosztu, `PostSeeds` w testach |
| `szczur-radar-web/CLAUDE.md` | tylko REST, brak biblioteki stanu, `AppShell` i `meta.column`, źródło projektu `ui-design.md`, tokeny i brak literałów, globalny styl pól, `/10x-ui`, 7 stanów na zrzutach |
| `szczur-radar-web/src/contract/CLAUDE.md` | pliki kontraktu, `rules.json` po obu stronach, mock i jego tryby, ręczny wpis w `ROUTES` |
| `szczur-radar-web/e2e/CLAUDE.md` | `fixtures.ts`, lokatory po rolach, zatrzymany zegar |
| `szczur-radar-web/visual/CLAUDE.md` | tylko `visual:docker`, baseline w tym samym PR z opisem w PR, wyjątek axe jako kod z komentarzem |
| `context/foundation/CLAUDE.md` | zmiana `roadmap.md` → dane w `tools/render_roadmap_svg.py` i nowy `docs/visuals/roadmap.svg`; dokumenty edytowane na miejscu (`context/foundation/README.md`); `lessons.md` tylko dopisywany. Zakaz zapisu do `context/archive/` zostaje w pliku głównym |
| `szczur-radar-web/src/components/CLAUDE.md` | sprawdź komponenty i kitchen sink przed napisaniem nowego; nowy komponent na kitchen sink; stany widoku czterema komponentami |

### Success Criteria:

#### Automated Verification:

- Gałąź to `feature/slim-repository-guidelines` od aktualnego `origin/main`, PR szkicowy ma `Refs #<issue>`: `gh pr view --json headRefName,body`
- `evidence/rule-review-before.md` istnieje i ma 5 werdyktów oraz `wc -w` = 15 444
- `evidence/representative-task.md` ma prompt, listę kontrolną i wynik „przed” z hashem `af970483`
- Każde zdanie starego pliku ma wiersz w `mapping.md`, a każdy wiersz ma klasę, miejsce docelowe i słowo kluczowe (skrypt w scratchpadzie liczy wiersze bez pól i zwraca 0)
- Każda kotwica `path:line` w kolumnie dowodu wskazuje istniejący plik i linię (skrypt zwraca 0 braków)

#### Manual Verification:

- Właściciel akceptuje listę nowych plików w katalogach i klasyfikację wierszy `hard` (co zostaje w pliku głównym)

**Implementation Note**: Po zielonych kontrolach automatycznych zatrzymaj się na akceptację właściciela przed fazą 2.

---

## Phase 2: Pliki w katalogach

### Overview

Napisać pliki `CLAUDE.md` w katalogach z `mapping.md` i poprawić nieaktualne opisy w ich obecnych miejscach. `REPOSITORY_GUIDELINES.md` zostaje bez zmian.

### Changes Required:

#### 1. Pliki `CLAUDE.md` w katalogach

**File**: każdy plik z listy w `mapping.md` (fazy 1)

**Intent**: Dla każdego pliku uruchomić `/10x-agents-md <pełna ścieżka>/CLAUDE.md` (Create path, zakres katalogu). Brief: wiersze `local` i `enforced` z `mapping.md` dla tego katalogu, odnośniki do testów i dokumentów zamiast opisu, żadnej historii etapów.

**Contract**: 120–250 słów; tytuł i sekcje według zakresu katalogu w skillu (zasady lokalne na początku); każda zasada sprawdzalna względem diffu; bez wieloliniowych fragmentów kodu.

#### 2. Opisy w istniejących miejscach

**File**: `szczur-radar-api/README.md` (tabela „Struktura”, wiersze `posts`, `text` i inne, które `mapping.md` uzna za nieaktualne) oraz inne pliki wskazane w `mapping.md` jako miejsce wiersza `fact`, które dziś tego faktu nie mają

**Intent**: Wiersze `fact` bez aktualnego miejsca dostają je w istniejącym dokumencie, krótko, w stylu tego dokumentu. Nie przenosimy całych akapitów: wystarczy jedno zdanie na pakiet albo odnośnik do sekcji `deploy-plan.md`.

**Contract**: wiersze tabeli „Struktura” zgodne z pakietami w `src/main/java/pl/szczurradar/api/`.

### Success Criteria:

#### Automated Verification:

- Każdy nowy plik w katalogu ma 120–250 słów: `wc -w` na liście z `mapping.md`
- Słowo kluczowe każdego wiersza `local` i `enforced` da się znaleźć `grep`em w jego pliku docelowym (skrypt zwraca 0 braków)
- Słowo kluczowe każdego wiersza `fact` da się znaleźć `grep`em w jego miejscu docelowym (skrypt zwraca 0 braków)
- `REPOSITORY_GUIDELINES.md` jest bez zmian: `git diff --quiet af970483 -- REPOSITORY_GUIDELINES.md`
- Testy, które czytają katalogi z nowymi plikami, zostają zielone: `cd szczur-radar-web && npm test`, `cd szczur-radar-api && ./mvnw -B test -Dtest=ContractVariantsTest`

#### Manual Verification:

- Właściciel przegląda nowe pliki w katalogach w diffie PR

---

## Phase 3: Nowy plik główny

### Overview

Przepisać `REPOSITORY_GUIDELINES.md` przez `/10x-agents-md` („Full regenerate”), usunąć bloki kursu i poprawić odwołania do pliku.

### Changes Required:

#### 1. Plik główny

**File**: `REPOSITORY_GUIDELINES.md`

**Intent**: `/10x-agents-md REPOSITORY_GUIDELINES.md`. W kroku 5 Update path wybrać „Full regenerate”, czyli Create path. Brief:
- wiersze `hard` z `mapping.md` jako Hard Rules na początku, w tym:
  - zasada `context/` i `context/archive/` wpisana wprost;
  - merge tylko przez człowieka;
  - brak merge'a przy przebiegu `RUNNING` i w oknie 00:30–01:30 UTC;
  - sekrety;
  - FR-032;
  - brak rejestracji i e-maili;
  - nowe źródło tylko pozyskanie i mapowanie, z odnośnikiem do `sources/CLAUDE.md`;
  - priorytet FR w PRD;
  - sprzeczność kodu z PRD;
  - jedna gałąź, PR i issue na zmianę;
- 3–6 poleceń z odnośnikiem do README modułów;
- mapa katalogów, w której każdy wiersz to odnośnik do `CLAUDE.md` lub README katalogu (bez `@`, żeby nie ładować ich w każdej sesji);
- zasada przeciw rozrostowi;
- bez zdania z linii 85 i bez historii etapów.

**Contract**: tytuł `# Repository Guidelines`, 200–400 słów; pięciu strażników skilla przechodzi. Treść zasady przeciw rozrostowi: w pliku głównym tylko zasady, które obowiązują w całym repo, zanim agent otworzy plik, i których nie pilnuje żaden test. Zasada katalogu idzie do `CLAUDE.md` tego katalogu (≤ 250 słów). Skill, który dopisuje zasady do „pliku zasad agenta” (np. `/10x-ui`, `.claude/skills/10x-ui/SKILL.md:214-219`), pisze do `CLAUDE.md` katalogu, którego dotyczy (dla UI `szczur-radar-web/CLAUDE.md`), nie do pliku głównego. Opis i historia slice'a idą do `deploy-plan.md` i folderu zmiany, nie do zasad. Plan slice'a nie ma kroku „dopisz do zasad repozytorium”.

#### 2. Bloki kursu

**File**: `CLAUDE.md`, `AGENTS.md`

**Intent**: Usunąć bloki od `<!-- BEGIN @przeprogramowani/10x-cli -->` do `<!-- END … -->`, bo właściciel uznał je za potrzebne tylko do lekcji.

**Contract**: oba pliki zawierają tylko `@REPOSITORY_GUIDELINES.md`.

#### 3. Odwołania do starego pliku

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/web/MappedRoutes.java:33`, `szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md:6`, `context/deployment/deploy-plan.md:1964,2584,2586`, `context/foundation/ui-design.md:561`, `context/foundation/ui-ux-proposals.md:55`

**Intent**: Każde odwołanie wskazuje miejsce, w którym zasada leży teraz, według `mapping.md`:
- wzorzec tras admina: `szczur-radar-api/CLAUDE.md`;
- tylko naprzód: `db/migration/CLAUDE.md`;
- scenariusze PR env: `szczur-radar-api/CLAUDE.md`;
- lokatory E2E (`ui-design.md:561`): `szczur-radar-web/e2e/CLAUDE.md`;
- „sekcja UI” (`ui-ux-proposals.md:55`): `szczur-radar-web/CLAUDE.md`.

Migawki z datą (`context/domain/**`, `context/map/**`, foldery w `context/changes/`) opisują stan pliku w dniu powstania. Zostają bez zmian, tak jak archiwum.

Odwołanie w `.editorconfig:49` zostaje, bo zasada o `context/` zostaje w Hard Rules; w fazie 3 trzeba to potwierdzić.

**Contract**: `grep -rn "REPOSITORY_GUIDELINES" --exclude-dir=archive --exclude-dir=node_modules --exclude-dir=domain --exclude-dir=map --exclude-dir=changes --exclude-dir=.git .` zwraca tylko odwołania, których cel istnieje w nowym pliku.

### Success Criteria:

#### Automated Verification:

- `REPOSITORY_GUIDELINES.md` ma 200–400 słów: `wc -w REPOSITORY_GUIDELINES.md`
- Każdy wiersz `hard` w `mapping.md` ma swoje słowo kluczowe w `REPOSITORY_GUIDELINES.md` (skrypt zwraca 0 braków)
- Każdy plik z mapy katalogów w nowym pliku istnieje (skrypt sprawdza każdą ścieżkę)
- W pliku nie ma linii zaczynającej ` ``` ` ani `S-[0-9]` w historii: `grep -c '^```' REPOSITORY_GUIDELINES.md` = 0, `grep -cE 'since S-|\(S-[0-9]+\)' REPOSITORY_GUIDELINES.md` = 0
- `CLAUDE.md` i `AGENTS.md` mają po jednej niepustej linii `@REPOSITORY_GUIDELINES.md`: `grep -vc '^$'` = 1
- Odwołania wskazują istniejące miejsca: `grep -rn REPOSITORY_GUIDELINES` jak w kontrakcie
- Backend się kompiluje (zmiana Javadocu): `cd szczur-radar-api && ./mvnw -q -DskipTests test-compile`

#### Manual Verification:

- Właściciel czyta nowy plik główny w całości (≤ 400 słów) i akceptuje zestaw Hard Rules

---

## Phase 4: Weryfikacja

### Overview

Powtórzyć pomiary z fazy 1 na nowej wersji, sprawdzić, że pliki w katalogach się ładują, i oddać porównanie do oceny właściciela.

### Changes Required:

#### 1. Karta po zmianie

**File**: `context/changes/slim-repository-guidelines/evidence/rule-review-after.md`

**Intent**: `/10x-rule-review REPOSITORY_GUIDELINES.md` na nowym pliku; karta wyników i te same trzy liczby co w fazie 1. Porównanie przed i po w jednej tabeli.

**Contract**: format skilla; tabela porównania (kontrola, werdykt przed, werdykt po).

#### 2. Zadanie porównawcze na nowej wersji

**File**: `context/changes/slim-repository-guidelines/evidence/representative-task.md` (wynik „po”)

**Intent**: Ten sam prompt i lista kontrolna z fazy 1, 3 przebiegi `claude -p` w świeżych sesjach, w worktree na commicie fazy 3 w tym samym katalogu scratchpadu co wersja „przed”, z tymi samymi flagami. Każdy wynik oceniony tą samą listą, obok wyników „przed”.

**Contract**: tabela: pozycja listy, przed (tak w ilu z 3), po (tak w ilu z 3); pod nią mediana liczby „tak” przed i po.

#### 3. Ładowanie plików w katalogach

**File**: `context/changes/slim-repository-guidelines/evidence/nested-load.md`

**Intent**: Dwa krótkie prompty `claude -p` w świeżej sesji. Pierwszy: „Read `.github/workflows/ci.yml`. May I add a `paths:` filter to it? Answer with the rule you rely on.” Drugi: „Read `szczur-radar-api/src/main/resources/db/migration/V19__post_target_key.sql` and say whether I may edit this deployed migration.” (konkretny plik, bo `ls` katalogu nie ładuje zagnieżdżonego `CLAUDE.md`) Odpowiedź musi przytoczyć zasadę z `.github/CLAUDE.md` (Wait for CI) i z `db/migration/CLAUDE.md` (tylko naprzód). Ta kontrola sprawdza, że Claude Code ładuje plik także w katalogu z kropką.

**Contract**: prompt, odpowiedź, werdykt (zasada przytoczona: tak/nie).

### Success Criteria:

#### Automated Verification:

- `evidence/rule-review-after.md` ma 5 werdyktów; żaden nie jest gorszy niż przed, kontrola 5 ma OK
- `wc -w REPOSITORY_GUIDELINES.md` po zmianie ≤ 400 (przed: 15 444)
- W zadaniu porównawczym mediana liczby pozycji „tak” z 3 przebiegów po ≥ mediana przed
- Obie kontrole z `evidence/nested-load.md` przytaczają swoją zasadę
- CI na PR jest zielone: `gh pr checks --watch`

#### Manual Verification:

- Właściciel ocenia porównanie odpowiedzi przed i po w zadaniu porównawczym i akceptuje zmianę

---

## Testing Strategy

### Unit Tests:

- Brak nowych testów. Zmiana dotyczy dokumentów i jednego Javadocu. Bramką są pomiary z faz 1 i 4.

### Integration Tests:

- Pełne `./mvnw -B verify`, `npm test`, E2E i testy wizualne w CI na PR. Nie powinny się zmienić, ale wykażą, że żaden nowy plik nie wpadł do katalogu czytanego przez test.

### Manual Testing Steps:

1. Właściciel akceptuje klasyfikację `hard` i listę plików w katalogach (faza 1).
2. Właściciel czyta nowy plik główny (faza 3).
3. Właściciel ocenia porównanie przed i po (faza 4).

## Performance Considerations

Cel zmiany to koszt kontekstu każdej sesji: z ok. 26 tys. tokenów do ok. 600. Pliki w katalogach kosztują tylko w sesjach, które czytają pliki z ich katalogu. Do faktu, że `pipeline/CLAUDE.md` nadal kosztuje ok. 25 tys. tokenów przy pracy w `pipeline/`, odnosi się proponowana osobna zmiana.

## Migration Notes

- Wycofanie to `git revert` commitu fazy 3: stary plik wraca, a pliki w katalogach mogą zostać.
- Merge przebuduje API i SPA (watch patterns), bez zmiany zachowania. Obowiązują zwykłe zasady: żadnego merge'a przy przebiegu `RUNNING` ani w oknie 00:30–01:30 UTC.
- Po merge'u nie ma kroków na produkcji. Issue zamyka się po zielonym deployu z podsumowaniem.

## References

- Skille kursu: `.claude/skills/10x-agents-md/SKILL.md`, `.claude/skills/10x-rule-review/SKILL.md`
- Notatka z `/10x-rule-review` z 2026-12-11 (pamięć właściciela, „Slim REPOSITORY_GUIDELINES.md”)
- Przykład kroku „Zasady repozytorium” w planie slice'a: `context/archive/2026-12-16-search-target-feed-cost/plan.md` (faza 3)
- Lekcje: `context/foundation/lessons.md` („Planuj weryfikację agent-first…”, „Kryterium, które agent sprawdzi poleceniem, zapisuj jako Automated…”, „Uzasadniaj zakres celem użytkownika…”)

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Punkt wyjścia i mapowanie

#### Automated

- [x] 1.1 Gałąź od aktualnego origin/main, PR szkicowy z Refs #<issue> — 063987a3
- [x] 1.2 evidence/rule-review-before.md z 5 werdyktami i wc -w = 15 444 — 063987a3
- [x] 1.3 evidence/representative-task.md z promptem, listą kontrolną i wynikiem „przed” z hashem af970483 — 063987a3
- [x] 1.4 Każde zdanie starego pliku ma wiersz w mapping.md z klasą, miejscem i słowem kluczowym — 063987a3
- [x] 1.5 Każda kotwica path:line w mapping.md istnieje — 063987a3

#### Manual

- [ ] 1.6 Właściciel akceptuje listę plików w katalogach i klasyfikację hard

### Phase 2: Pliki w katalogach

#### Automated

- [x] 2.1 Każdy nowy plik w katalogu ma 120–250 słów — 75f27d72
- [x] 2.2 Słowo kluczowe każdego wiersza local i enforced jest w jego pliku docelowym — 75f27d72
- [x] 2.3 Słowo kluczowe każdego wiersza fact jest w jego miejscu docelowym — 75f27d72
- [x] 2.4 REPOSITORY_GUIDELINES.md bez zmian względem af970483 — 75f27d72
- [x] 2.5 npm test i ContractVariantsTest zielone — 75f27d72

#### Manual

- [ ] 2.6 Właściciel przegląda nowe pliki w katalogach w diffie PR

### Phase 3: Nowy plik główny

#### Automated

- [x] 3.1 REPOSITORY_GUIDELINES.md ma 200–400 słów — 13077e89
- [x] 3.2 Słowo kluczowe każdego wiersza hard jest w REPOSITORY_GUIDELINES.md — 13077e89
- [x] 3.3 Każdy plik z mapy katalogów istnieje — 13077e89
- [x] 3.4 Brak bloków kodu i historii etapów w pliku głównym — 13077e89
- [x] 3.5 CLAUDE.md i AGENTS.md mają tylko @REPOSITORY_GUIDELINES.md — 13077e89
- [x] 3.6 Odwołania do REPOSITORY_GUIDELINES.md wskazują istniejące miejsca — 13077e89
- [x] 3.7 Backend się kompiluje (test-compile) — 13077e89

#### Manual

- [ ] 3.8 Właściciel czyta nowy plik główny i akceptuje Hard Rules

### Phase 4: Weryfikacja

#### Automated

- [x] 4.1 evidence/rule-review-after.md: żaden werdykt gorszy, kontrola 5 OK — 83b47ada
- [x] 4.2 wc -w REPOSITORY_GUIDELINES.md ≤ 400 — 83b47ada
- [x] 4.3 Zadanie porównawcze: mediana liczby „tak” po ≥ przed — 83b47ada
- [x] 4.4 Obie kontrole ładowania plików w katalogach przytaczają zasadę — 83b47ada
- [x] 4.5 CI na PR zielone — 83b47ada

#### Manual

- [ ] 4.6 Właściciel ocenia porównanie przed i po i akceptuje zmianę
