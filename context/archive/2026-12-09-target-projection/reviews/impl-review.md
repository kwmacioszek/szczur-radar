<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Fakty z oceny dla listy postów i katalogu celów (target-projection)

- **Plan**: context/changes/target-projection/plan.md
- **Scope**: Full plan (ukończone fazy; faza 4 ma oczekujący wiersz Manual 4.7, więc jest poza tym przeglądem — osobno `/10x-impl-review target-projection phase 4`)
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-12-09
- **Verdict**: APPROVED
- **Findings**: 0 critical, 1 warning, 5 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS (1 observation) |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS (1 observation) |
| Pattern Consistency | PASS |
| Success Criteria | PASS (1 observation) |

## Evidence

- Zakres: `1d5a48e..e24167b` (8 commitów, 48 plików). Kod Javy bez zmian od `8f766b2` (po nim tylko `pipeline/CLAUDE.md`), więc pomiar sondy i porównania w PR env dotyczą kodu z HEAD.
- Odchylenia od planu (sub-agent, każda zmiana z „Changes Required” faz 1–3 czytana w pliku): brak DRIFT i MISSING. EXTRA: `PostFilter.hasTargetCondition()` (uzasadnione: wybór tekstu zapytania w Javie, którego plan wymaga). Testy `record` są w `PostFactsIT`, a nie w osobnym pliku testów `PostTransitions` — tylko miejsce. „What We're NOT Doing” zachowane (bez zapisanego klucza, bez indeksu poza kluczem głównym, bez `pg_trgm`, bez zmian w `szczur-radar-web`, kontrakcie, mocku, `AssessmentRepository` i `posts/api`).
- Bezpieczeństwo i jakość (sub-agent, ustalenia sprawdzone w kodzie): wszystkie wartości wiązane parametrami (do SQL dokleja się tylko stała `LIKE_ESCAPE`); `record` pisze ocenę i fakty na jednym połączeniu w jednej transakcji, `IllegalStateException` cofa całość, a dispatcher liczy błąd techniczny; `UPDATE … WHERE investment IS NULL` w `PostFacts.PROJECT` blokuje wiersz, więc równoległy zapis faktów tego samego posta nie da duplikatu klucza; strumień katalogu zamykany w try-with-resources; `count(DISTINCT post_id)` zgodne z `GROUP BY` strony.
- Kryteria Automated faz 1–3, uruchomione ponownie w przeglądzie:
  - `./mvnw -B verify` (lokalnie, HEAD `e24167b`): BUILD SUCCESS, 455 IT, 0 błędów.
  - `./mvnw -B -Pmutation test` (lokalnie, HEAD): BUILD SUCCESS; 1193 mutanty, 1149 zabitych (96 %), `SurvivingMutantsTest` zielony.
  - `tools/db-backup/test.sh`: zielony w CI na HEAD (run 48353263240, 14/14 zadań), lokalnie nie powtarzany.
  - 3.3: `grep LATEST_OK` w `src/main` — brak; jedyny odczyt `assessments` w `PostRepository` to `countWhoseLatestAssessmentIsIn` (:94), który plan zostawia.
  - 1.2/1.3/3.4: raporty sondy w `evidence/read-cost-before.md` i `read-cost-after.md` (kształt okna w normie; każda trasa poniżej 450 ms, najgorsza 291,6 ms); sondy nie powtarzano (kod bez zmian od pomiaru).
  - 2.4, 2.5, 3.5 (celowe złamania): wykonane w biegu `/10x-goal-implement` z przywróceniem plików; nie powtarzane.
  - 1.5, 2.6, 3.6: dowody w `evidence/pr-env-before.md` i `pr-env-compare.md` (9/9 odpowiedzi identycznych po fazie 2 i po fazie 3).
- Manual: jedyny wiersz (4.7) należy do fazy 4 i jest niezaznaczony. Zapytanie kontrolne z runbooka uruchomiono na produkcji 2026-12-09 21:04 UTC tylko do odczytu: wszystkie cztery liczby 0 przy 24 326 postach `assessed` (komentarz w issue #210).

## Findings

### F1 — Jeden zły post blokuje całe uzupełnianie faktów przy starcie

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/PipelineStartupRecovery.java:138, szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java:93–107
- **Detail**: `projectMissingFacts` wykonuje `facts.projectMissing()` w jednej transakcji (`transaction.execute(status -> facts.projectMissing())`), a pętla po postach nie łapie błędu pojedynczego posta. Cel, którego tabela odmówi (`CHECK` rodzaju albo kierunku, `quote` `NULL`), cofa fakty wszystkich brakujących postów. Dane się nie zmieniają, więc to samo dzieje się przy każdym starcie: każdy start daje `POST_FACTS_FAILED`, a wszystkie posty bez faktów zostają poza listą i katalogiem aż do poprawki kodu. Plan kazał tak („w osobnej transakcji woła `PostFacts.projectMissing()`”), a runbook opisuje tę ścieżkę. Prawdopodobieństwo jest bliskie zera:
  - Tę ścieżkę obsługują tylko oceny zapisane przez stary egzemplarz w oknie tego jednego deployu. Od tej zmiany `record` zapisuje fakty razem z oceną.
  - Zapisany `output` to zserializowany typowany rekord kontraktu: `agents/assessor/contract/Target` ma `TargetKind kind`, a `Stance` ma `Direction direction`.
  - Kontrola produkcji przed merge'em dała 0 przy każdym z ograniczeń.
- **Fix A**: izolacja per post: bez zewnętrznej transakcji (`project` to jedno atomowe polecenie), błąd jednego posta łapany i logowany z jego id, `POST_FACTS_FAILED` raz z liczbą pominiętych.
  - Strength: zły post znika z listy sam, reszta dostaje fakty; start nie wpada w powtarzalny błąd.
  - Tradeoff: nowa ścieżka kodu i test w `PipelineStartupRecoveryIT`/`PostFactsIT`, w zmianie, której kod jest już zweryfikowany w PR env; odejście od kontraktu planu.
  - Confidence: HIGH — `project` jest pojedynczym poleceniem z CTE, więc bez transakcji też jest atomowy.
  - Blind spot: zachowanie puli połączeń przy wielu krótkich transakcjach na starcie (przy oczekiwanych 0–kilku postach bez znaczenia).
- **Fix B ⭐ Recommended**: zaakceptować ryzyko, bez zmiany kodu.
  - Strength: ścieżka jest osiągalna tylko w oknie tego deployu, a dane produkcji sprawdzono (0/0/0/0); runbook (krok 7) i `POST_FACTS_FAILED` mówią operatorowi, co robić; zgodne z lekcją „Uzasadniaj zakres celem użytkownika, zanim dodasz mechanizm”.
  - Tradeoff: gdyby jednak się zdarzyło, wszystkie posty bez faktów czekają na poprawkę kodu, a nie tylko zły.
  - Confidence: MED — opiera się na typowanym rekordzie wyjścia i na kontroli produkcji; nie sprawdzono, czy w oknie deployu stary egzemplarz może zapisać ocenę `ok` z pustym `quote`.
  - Blind spot: przyszły deploy, w którym zapis faktów zmieni kształt (np. nowa kolumna), znów oprze się na tej ścieżce.
- **Decision**: FIXED (Fix A) — `PostFacts.projectMissing` zapisuje każdy post osobnym poleceniem poza transakcją i zwraca `Missing(written, refused)`, łapiąc tylko `DataIntegrityViolationException` (wzorzec `PostStore`, S-38); `PipelineStartupRecovery.projectMissingFacts` bez `transaction.execute`, odmowy jako jeden ERROR z id i jeden `POST_FACTS_FAILED`. Testy: `PostFactsIT.aPostWhoseFactsTheTableRefusesIsReportedAndThePostsAfterItGetTheirs`, `PipelineStartupRecoveryTest` (odmowa, brak transakcji). Złamania: bez `catch` nowy test `PostFactsIT` czerwony; z transakcją 5/6 testów `PipelineStartupRecoveryTest` czerwonych; pliki przywrócone. Odstępstwo od kontraktu planu (faza 2 §4: „w osobnej transakcji”), zapisane w `change.md`.

### F2 — Wiersze 1.4 i 3.4 zaznaczone wobec kryteriów, które dosłownie nie są spełnione

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/target-projection/plan.md:434, :455
- **Detail**: 1.4 mówi „przelicznik … mieści się w przedziale 3–5” (zmierzony 2,21), 3.4 „sonda przechodzi z progiem 250 ms” (najgorsza trasa 291,6 ms; przeszła z progiem 450 ms). Decyzja właściciela (wariant A) jest zapisana w `change.md`, `evidence/read-cost-before.md:77–81`, `read-cost-after.md:64`, PRD i runbooku, ale same wiersze Progress na nią nie wskazują. Kto czyta zarchiwizowany plan, widzi zaznaczone kryteria, których wynik im przeczy.
- **Fix**: dopisać za SHA w wierszach 1.4 i 3.4 odsyłacz „(przelicznik 2,21 → próg 450 ms, decyzja właściciela, zob. `change.md`)”, bez zmiany tytułów wierszy.
- **Decision**: FIXED — odsyłacz do decyzji właściciela dopisany za SHA w wierszach 1.4 i 3.4 Progress (tytuły bez zmian).

### F3 — Katalog i odczyty z filtrem celu czytają całe `post_targets`, także dla krótkiego okresu

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:219–227, :276–277; szczur-radar-api/src/main/resources/db/migration/V17__post_facts.sql:32; context/deployment/deploy-plan.md:2913
- **Detail**: `post_targets` ma tylko klucz główny `(post_id, ordinal)` (zgodnie z planem, :53), więc `TARGET_STANCES` (nawet `yesterday`) i każdy odczyt z `q`/rodzajem/kierunkiem to przejście po wszystkich wierszach historii. Plan (:401) i runbook (`deploy-plan.md:2913`) piszą, że katalog „rośnie z liczbą postów dziennie, nie z historią” — tak jest dla `TargetTally`, ale nie dla odczytu. W sondzie: katalog 7 dni 25,2 ms wobec 30 dni 71,0 ms przy 302 506 wierszach; trasa „rzadkie `q` i tydzień dat” przed 64,5 ms, po 92,5 ms, bo tydzień już nie zawęża odczytu. Dziś wszystko daleko pod progiem.
- **Fix**: poprawić zdanie w `deploy-plan.md:2913` (część przejścia po `post_targets` rośnie z historią) i dopisać do S-58/S-59 w roadmapie: przy wzroście czasów sondy indeks (BRIN albo btree) na `post_targets(published_at)`.
- **Decision**: FIXED — `deploy-plan.md` (sekcja `target-projection`, „The measured cost”): zdanie o wzroście katalogu poprawione, z liczbami sondy i indeksem na `post_targets (published_at)` jako pierwszym krokiem; `roadmap.md`: ta sama uwaga w ryzyku S-58 i S-59 (dane `render_roadmap_svg.py` nie mają linii ryzyka, obraz bez zmian).

### F4 — Odczyt z filtrem celu zachowuje przełączniki `IS NULL OR`

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:219–227
- **Detail**: `MATCHING_TARGETS` ma `CAST(:pattern AS text) IS NULL OR …` i takie same przełączniki dla rodzaju, kierunku i obu granic dni. Reguła planu („Osobne teksty zapytań”) dotyczy przełącznika `IS NULL OR EXISTS (…)`, który dawał sondę po celach dla każdego posta — ten jest spełniony (dwa teksty wybierane w Javie). Tu przełączniki działają w jednym przejściu jednej tabeli, a wzorzec `q` liczy się raz (InitPlan). Sonda zmierzyła obie wersje planu (niestandardowy i ogólny) poniżej progu. Zgłoszone jako niepewność w raporcie biegu.
- **Fix**: bez zmiany; ponownie rozważyć osobne teksty tylko wtedy, gdy sonda pokaże różnicę między planami dla tras z filtrem.
- **Decision**: ACCEPTED — reguła planu dotyczy `IS NULL OR EXISTS (…)` (sonda po celach dla każdego posta) i jest spełniona dwoma tekstami wybieranymi w Javie; przełączniki w jednym przejściu jednej tabeli zmierzone w obu trybach planu poniżej progu. Wrócić do osobnych tekstów, gdy sonda pokaże różnicę między trybami dla tras z filtrem.

### F5 — `projectMissing` wczytuje pełne encje ocen

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java:99–106
- **Detail**: `findLatestOk` zwraca całe `Assessment` (z JSON wejścia, wyjścia i surowego tekstu) po 1000 naraz, trzymane w kontekście utrwalania do końca transakcji startu; `project` potrzebuje tylko `(post_id, id)`. Przy oczekiwanych 0–kilku postach bez znaczenia; plan każe użyć `findLatestOk` jako jedynej reguły „najnowszej”.
- **Fix**: bez zmiany; gdyby uzupełnianie miało obsłużyć tysiące postów, czyścić `EntityManager` po każdej porcji.
- **Decision**: ACCEPTED — po F1 każda porcja `findLatestOk` to osobna transakcja tylko do odczytu, więc encje nie gromadzą się między porcjami; porcja 1000 pełnych wierszy przy oczekiwanych 0–kilku postach bez znaczenia; `findLatestOk` zostaje jedyną regułą „najnowszej”.

### F6 — Niezmiennik „cele tylko przy `investment = true`” pilnuje kod, nie baza

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architecture
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:219, :276; szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java
- **Detail**: Odczyty z `post_targets` nie sprawdzają etapu ani `investment`. Baza wiąże znacznik z etapem (`ck_posts_investment_stage`), ale nie cele ze znacznikiem. Dziś to poprawne: żadne przejście nie wyprowadza posta z `assessed`, cele wstawiają tylko `PostFacts` i V17, tylko przy `investment = true`, a `PostSeeds.unassess` czyści oba naraz. Przyszłe przejście albo ręczna naprawa, która wyczyści znacznik, a zostawi cele, zostawiłaby post w katalogu i w liście z filtrem. Reguła jest opisana w `REPOSITORY_GUIDELINES.md` i `pipeline/CLAUDE.md`.
- **Fix**: jedno zdanie w javadocu `PostFacts`: kod, który zmienia `investment` albo etap posta `assessed`, usuwa w tym samym poleceniu jego wiersze `post_targets`.
- **Decision**: FIXED — akapit w javadocu klasy `PostFacts`: odczyty `post_targets` opierają się na tym, że cele ma tylko oceniony post inwestycyjny; kod zmieniający flagę albo wyprowadzający post z `assessed` usuwa jego wiersze `post_targets` w tym samym poleceniu.
