<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Fakty z oceny dla listy postów i katalogu celów (target-projection)

- **Plan**: context/changes/target-projection/plan.md
- **Scope**: Phase 4 of 4
- **Reviewed phases**: 4
- **Date**: 2026-12-10
- **Verdict**: APPROVED
- **Findings**: 0 critical, 2 warnings, 6 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS (2 observations) |
| Scope Discipline | PASS (1 observation) |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | PASS (2 observations) |
| Success Criteria | PASS |

## Evidence

- Zakres: faza 4 to `6cb56a3` (dokumenty, dowód z PR env), `e24167b` (epilog planu) i części `f1c674e` (poprawki z przeglądu faz 1–3), które dotknęły dokumentów fazy 4 i ścieżki uzupełniania przy starcie. HEAD `f1c674e`.
- Odchylenia od planu (sub-agent, każdy z pięciu punktów „Changes Required” fazy 4 czytany w pliku i porównany z kodem na HEAD): brak DRIFT i MISSING.
  - Dokumenty opisują stan po `f1c674e`: fakty każdego posta osobnym poleceniem, `Missing(written, refused)`, oba teksty ERROR, jedno `POST_FACTS_FAILED`.
  - Żaden dokument nie opisuje już starej ścieżki odczytu (`LATEST_OK`, `FEED`, `INVESTMENT`, `ILIKE`, `output -> 'targets'`).
  - Teksty `EXPLAIN` z kroku 4 runbooka zgadzają się znak w znak z `FEED_COUNTS`, `TARGET_FEED_PAGE`, `TARGET_FEED_COUNT`, `TARGET_STANCES` i `PERIOD_COUNTS`.
  - Zapytanie „Before the merge” ma te same wartości co `CHECK`-i V17 i obejmuje cztery kategorie z planu.
- Bezpieczeństwo (sub-agent, sprawdzone w kodzie):
  - W `pr-env-after.md`, `deploy-plan.md`, PRD i roadmapie nie ma sekretów, adresów kont ani treści postów.
  - Zapytania runbooka są w `BEGIN READ ONLY … ROLLBACK`, a `VACUUM` jest opcjonalny i poza transakcją.
  - Stary kod działa na V17: żadne przejście z `origin/main` nie wyprowadza posta z `assessed` ani nie ustawia `investment`, więc `ck_posts_investment_stage` nie odrzuci jego zapisu (także `claim` i `restore` w oknie deployu).
- Kryteria Automated fazy 4, uruchomione ponownie w przeglądzie:
  - 4.1 `./mvnw -B verify` (lokalnie, HEAD `f1c674e`): BUILD SUCCESS, 1430 testów jednostkowych i 456 IT, 0 błędów. Dwa wcześniejsze uruchomienia padły na środowisku przeglądu, nie na kodzie: brak `LLM_*` w powłoce, potem Testcontainers szukał gniazda Docker Desktop zamiast OrbStack.
  - 4.2 CI na HEAD `f1c674e`: run 48507682755, 14/14 zadań zielonych, `railway-config` i deploy API w PR env `Success`.
  - 4.3 `prd.md:328`: datowane doprecyzowanie pod wymaganiem o czasie odpowiedzi; zdanie wymagania (:327) bez zmian.
  - 4.4 `deploy-plan.md:2878`: sekcja `target-projection` ze statusem w formacie lekcji, zmianami, oknem deployu, krokiem przed merge'em, runbookiem po merge'u i powrotem.
  - 4.5 `roadmap.md:483` oraz bloki S-58 i S-59 mają dopiski. `tools/render_roadmap_svg.py` wyrenderowany do scratchpadu daje plik identyczny bajt w bajt z `docs/visuals/roadmap.svg` (`cmp`).
  - 4.6 `evidence/pr-env-after.md`: dzień 2026-12-07 (faza 1: 2026-12-08). Liczniki 287/382 w obu zakresach, `q=nasdaq` trafia w 12 postów w obu zakresach, katalog 30 dni wzrósł ze 190 do 421 celów. Jest zdanie o braku pushu w trakcie przebiegu. Dowód pochodzi z kodu `8f766b2`; `f1c674e` nie zmienił ścieżki `record`.
- Manual 4.7 (oczekuje, decyzja człowieka): zapytanie kontrolne z runbooka uruchomiono na produkcji 2026-12-09 o 21:04 UTC, tylko do odczytu. Przy 24 326 postach `assessed` wszystkie cztery liczby wyszły 0 (komentarz w issue #210). Wiersz czeka na potwierdzenie właściciela. Wynik nie obejmuje ocen, które stary kod zapisał w nocy 2026-12-10 (przebieg o 00:30 UTC). Ponowienie zapytania tuż przed merge'em domknęłoby tę lukę; to opcjonalne, jak cały krok.
  - Aktualizacja (2026-12-10, decyzja właściciela: powtórzyć): kontrola powtórzona o 11:09 UTC tylko do odczytu (`railway ssh -s postgres -e production`, `default_transaction_read_only = on`, `BEGIN READ ONLY … ROLLBACK`). Wynik 0/0/0/0 przy 24 899 postach `assessed`; najnowsza ocena `ok` z 2026-12-10 01:26:57 UTC, więc noc jest objęta. Komentarz: issue #210 (issuecomment-7584012828). Wiersz 4.7 odhaczony.

## Findings

### F1 — Powrót przez revert w PR zaczerwieni CI, jeśli zachowa tylko V17 i `tables.sh`

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md:3099–3100
- **Detail**: Runbook zaleca revert w PR, który przechodzi przez CI, strażnika deployu i Wait for CI, i mówi, że revert zachowuje tylko `V17__post_facts.sql` oraz wpis `post_targets` w `tools/db-backup/tables.sh`. Z V17 w drzewie i resztą cofniętą CI będzie czerwone, akurat wtedy, gdy powrót jest pilny:
  - `MigrationsIT` oczekuje wersji 1–16 i dostaje 17.
  - `ClosedSetsIT` zgłasza `ck_post_targets_kind` i `ck_post_targets_direction` jako niezarejestrowane. Ich wpisy wymagają też zmiany `StoredEnum` z tej gałęzi.
  - `PostColumnsIT` zgłasza `investment` jako niesklasyfikowaną kolumnę `posts`.
  - Listy `TRUNCATE` bez `post_targets` (`NightSummaryIT`, `PipelineRunIT`, `RunWatchdogIT`, `PrEnvScenariosIT` i krok 5 `tools/db-backup/test.sh`) odrzuca klucz obcy do `posts`.

  Powrót obrazu w panelu Railway jest bezpieczny dla schematu, bo Flyway domyślnie pomija zastosowaną migrację nowszą niż znane mu. Runbook o tym nie mówi.
- **Fix A ⭐ Recommended**: dopisać w „Rollback” pełną listę tego, co revert zachowuje: V17, `tables.sh`, strażników schematu (`MigrationsIT` z 17, wpisy `ClosedSetsIT` ze zmianą `StoredEnum`, `investment` w `PostColumnsIT`), listy `TRUNCATE` z `post_targets` i `tools/db-backup/test.sh`. Do tego jedno zdanie, że powrót obrazu w panelu jest bezpieczny dla schematu, z zastrzeżeniami z sekcji S-14.
  - Strength: obejmuje każdy powód powrotu, także błąd zapisu faktów w `record`, który liczyłby każdą ocenę jako błąd techniczny; operator nie odkrywa czerwonych testów pod presją.
  - Tradeoff: kilka linii runbooka; revert staje się częściowy i trzeba go złożyć ręcznie.
  - Confidence: HIGH — każdy z tych strażników został zmieniony w tej gałęzi właśnie z powodu V17 (plan, faza 2 §5–6).
  - Blind spot: nie uruchomiono próbnego revertu; lista pochodzi z odczytu testów, nie z czerwonego biegu.
- **Fix B**: oprócz listy z Fix A nazwać drugi, mniejszy poziom powrotu: cofnięcie samego odczytu (diff `8f766b2`) do stanu fazy 2. CI było na nim zielone (`42e5c12`), a fakty dalej się zapisują, więc powrót do nowego kodu nie wymaga uzupełniania.
  - Strength: przy problemie z odczytem (wynik albo czas) najmniejsza zmiana o znanym zielonym stanie.
  - Tradeoff: więcej tekstu runbooka dla przypadku, który pełny revert z Fix A też obsłuży; nie pomaga przy błędzie zapisu.
  - Confidence: MED — `f1c674e` nie dotknął plików odczytu, ale czysty revert `8f766b2` na `main` po squashu nie był sprawdzany.
  - Blind spot: konflikty revertu z późniejszymi zmianami na `main` (S-58 może zacząć czytać fakty).
- **Decision**: FIXED (Fix A) — `deploy-plan.md`, sekcja `target-projection` › Rollback:
  - zdanie, że powrót obrazu w panelu jest bezpieczny dla schematu (domyślne `ignoreMigrationPatterns` Flyway `*:future`, aplikacja go nie zmienia; sprawdzone w dokumentacji Flyway i w `application.properties` / `MigrateCommand`);
  - lista strażników, które revert zachowuje: `MigrationsIT` (17), wpisy `ClosedSetsIT` ze `StoredEnum.written`, `investment` w `PostColumnsIT`, `post_targets` w listach `TRUNCATE` czterech IT i w kroku 5 `tools/db-backup/test.sh`.

### F2 — Test kolejności odmowy porównuje UUID ze znakiem, a baza bez znaku

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostFactsIT.java:266
- **Detail**: `aPostWhoseFactsTheTableRefusesIsReportedAndThePostsAfterItGetTheirs` wybiera odrzucany post przez `one.compareTo(other) < 0`, żeby szedł pierwszy. `UUID.compareTo` w Javie porównuje połówki jako `long` ze znakiem (`80000000-…` < `10000000-…`). Postgres porządkuje `uuid` bajtami bez znaku, a ten porządek wyznacza `ORDER BY id` w `projectMissing` i `ORDER BY a.post_id` w `findLatestOk`. Identyfikatory z `PostSeeds` są losowe, więc mniej więcej w połowie biegów odrzucany post idzie ostatni. Wtedy regresja, która kończy pętlę na pierwszej odmowie (np. `break` w `catch`), przechodzi. Złamanie „bez `catch`” z poprzedniego przeglądu dalej daje czerwień, niezależnie od kolejności.
- **Fix**: porównywać `one.toString().compareTo(other.toString())`, bo porządek małych liter szesnastkowych jest porządkiem Postgresa (albo zapytać bazę o kolejność).
- **Decision**: FIXED — `PostFactsIT.java:266`: `one.toString().compareTo(other.toString())` z komentarzem o porządku `uuid` w Postgresie. `PostFactsIT` zielony (11/11). Złamanie (`break` w `catch` w `PostFacts.projectMissing`) czerwone w 3 z 3 biegów (`written` 0 zamiast 1); plik przywrócony.

### F3 — Teksty dla operatora przy `POST_FACTS_FAILED` są nieścisłe

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/alerts/AlertEvent.java:69–71; context/deployment/deploy-plan.md:3086
- **Detail**:
  - Opis zdarzenia mówi „or for all when the writing failed”. Kod (`PostFacts.java:101–102`) i runbook (:2898) mówią, że fakty zapisane przed błędem zostają, więc dotyczy to pozostałych postów, nie wszystkich.
  - Krok 7 runbooka wymienia jako przyczyny odmowy `ck_post_targets_kind` / `ck_post_targets_direction` albo `NOT NULL` kolumny `quote`. Cel bez rodzaju albo kierunku przechodzi `CHECK` (NULL), a odrzuca go `NOT NULL` kolumny `kind` albo `direction` (V17:30–31).
  - Krok 7 nie mówi, że odrzucany post daje `POST_FACTS_FAILED` przy każdym starcie. API zasypia, więc to może być kilka wiadomości dziennie aż do poprawki.
- **Fix**: „for the rest when the writing failed” w `AlertEvent`; w kroku 7 „`NOT NULL` of `quote`, `kind` or `direction`” i zdanie, że wiadomość powtarza się przy każdym starcie aż do poprawki.
- **Decision**: FIXED — `AlertEvent.POST_FACTS_FAILED`: „for the rest when the writing failed”; `deploy-plan.md` krok 7: `NOT NULL` of `quote`, `kind` or `direction` i zdanie, że ten sam ERROR i wiadomość wracają przy każdym starcie aż do poprawki. Kompilacja i `PipelineStartupRecoveryTest` (6/6) zielone; żaden test nie przypina tekstu opisu.

### F4 — Inny błąd niż odmowa gubi zebrane odmowy i liczbę zapisanych

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java:106–127; szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/PipelineStartupRecovery.java:138–151
- **Detail**: Gdy pętlę przerwie błąd inny niż `DataIntegrityViolationException` (np. utrata połączenia), `Missing` z dotychczasowymi odmowami i licznikiem nie wraca. Log ma tylko „Writing the facts … failed”, bez identyfikatorów odrzuconych postów. Skutek jest mały: następny start ponawia i zgłasza je. Drobiazg obok: javadoc klasy (:45) mówi, że niedostępna baza opóźnia otwarcie portu „o time-out połączenia”, a start pyta bazę teraz dwa razy (`recover`, potem `projectMissing`).
- **Fix**: bez zmiany kodu (następny start zgłasza odmowy); ewentualnie „dwa razy” w javadocu.
- **Decision**: FIXED (javadoc) — `PipelineStartupRecovery.java:44–46`: niedostępna baza opóźnia otwarcie portu o time-out połączenia dwa razy (odzyskanie przebiegów, potem zapis brakujących faktów). Gubienie zebranych odmów przy innym błędzie zostaje bez zmiany kodu: następny start je zgłasza.

### F5 — Krok 4 runbooka nie mierzy strony listy bez filtra

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: context/deployment/deploy-plan.md:3009–3064
- **Detail**: Plan każe wykonać `EXPLAIN (ANALYZE, BUFFERS)` zapytań listy i katalogu. Krok 4 ma `FEED_COUNTS`, ale nie ma `FEED_PAGE`, czyli drugiej połowy domyślnej trasy `/posts`. W sondzie po zmianie najgorsza była właśnie daleka strona bez filtra (291,6 ms). Krok 5 mierzy czas całych tras, więc sama strona nie jest bez pomiaru; brakuje tylko jej planu i `Heap Fetches`. Literały w `EXPLAIN` pokazują plan niestandardowy, a połączenia puli mogą wykonywać plan ogólny.
- **Fix**: dopisać `EXPLAIN` `FEED_PAGE` (zakres inwestycyjny, `LIMIT 50 OFFSET 0`) i zdanie, że literały pokazują plan niestandardowy, a krok 5 mierzy prawdziwą trasę.
- **Decision**: FIXED — `deploy-plan.md` krok 4:
  - `FEED_PAGE` na liście zapytań i jako `EXPLAIN` (literały z `PostRepository.java:183–197`, `investmentOnly` true, 50 wierszy jak `FEED_PAGE_SIZE`; składnia sprawdzona na jednorazowym Postgresie 18);
  - zdanie o planie niestandardowym przy literałach i kroku 5;
  - `Heap Fetches` czytane także w planie pierwszej strony.

### F6 — Odwołania `prd.md:328` wskazują teraz doprecyzowanie z tej zmiany

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: REPOSITORY_GUIDELINES.md:47; context/foundation/roadmap.md:102, :169, :184, :199, :214, :259
- **Detail**: Te miejsca odsyłają do NFR o testach E2E („Każdy przepływ użytkownika…”) przez `prd.md:328`. Odwołanie było nieaktualne już na `main` (NFR w linii 332). Faza 4 dodała linię doprecyzowania, więc NFR jest teraz w linii 333, a 328 to doprecyzowanie miary z `target-projection`. To błąd sprzed tej zmiany, który ona przesunęła.
- **Fix**: cytować NFR jego treścią („NFR: każdy przepływ użytkownika ma test E2E”) zamiast numerem linii, który przesuwa każde doprecyzowanie.
- **Decision**: FIXED — 15 odwołań zamiast podanych 7:
  - `REPOSITORY_GUIDELINES.md:47`: „the PRD's NFR on E2E tests”;
  - `roadmap.md` (13): „NFR o testach E2E”, w tym tabela F-05–F-08 i S-48 oraz :101–103; w :101 sam numer usunięty;
  - `ui-design.md:558`: „NFR o testach E2E”.

  Pominięte `context/domain/*`: datowana migawka z własnymi numerami linii. `render_roadmap_svg.py` nie ma odwołań do PRD; obraz renderowany od nowa jest identyczny.

### F7 — Pozycja „Porządki granic pakietów” w roadmapie dalej czeka na załatwioną regułę

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: context/foundation/roadmap.md:480
- **Detail**: Pozycja „Parked” mówi, że duplikat reguły „najnowsza ocena `ok`” „idzie z pozycją o wydajności filtra”. Ta pozycja (:483) ma już dopisek, że druga kopia reguły jest usunięta, a :480 tego nie odnotowuje. Plan wymagał dopisku tylko przy :483, więc to brak spójności, nie odchylenie.
- **Fix**: datowany dopisek w :480: reguła „najnowsza ocena `ok`” załatwiona w `target-projection` (2026-12-09).
- **Decision**: FIXED — dopisek na końcu pozycji `roadmap.md:480`: ta część załatwiona (2026-12-09, `target-projection`), reguła tylko w `AssessmentRepository.findLatestOk`, `PostRepository.LATEST_OK` usunięta. Tytuł pozycji (dane `render_roadmap_svg.py:271`) bez zmian, obraz bez zmian.

### F8 — Doprecyzowanie w PRD niesie szczegóły implementacji

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Scope Discipline
- **Location**: context/foundation/prd.md:328
- **Detail**: Plan kazał zapisać miarę: ok. 1 s czasu serwera, rozgrzane API, ok. 200 tys. postów, bez gwarancji, bez budzenia. Wpis dodaje `posts.investment`, `post_targets`, sondę `ReadCostProbe`, próg 450 ms i przelicznik 2,21. To prawda dziś, ale próg sondy zmieni się przy następnej kalibracji, a PRD jest źródłem dla S-58 i S-59. Szczegóły są też w `deploy-plan.md` i `measurement/README.md`.
- **Fix**: zostawić w PRD samą miarę i odsyłacz do sekcji `target-projection` w `deploy-plan.md`.
- **Decision**: FIXED — `prd.md:328`: usunięte zdanie o faktach (`posts.investment`, `post_targets`) i sondzie (450 ms, 2,21); zostaje miara, zastąpienie progów 300 ms S-52/S-57 i odsyłacz („Jak tę miarę mierzyć (sonda i jej próg) i jak ją sprawdzić na produkcji: …”). Sonda, próg i przelicznik dalej są w `deploy-plan.md:2906` i `measurement/README.md:225–229`.
