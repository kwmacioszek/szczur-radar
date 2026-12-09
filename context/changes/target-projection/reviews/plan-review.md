<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Fakty z oceny dla listy postów i katalogu celów (target-projection)

- **Plan**: context/changes/target-projection/plan.md
- **Mode**: Deep
- **Date**: 2026-12-09
- **Verdict**: REVISE (po triage: SOUND — 8/8 FIXED)
- **Findings**: 1 critical, 6 warnings, 1 observation

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | WARNING |
| Lean Execution | PASS |
| Architectural Fitness | WARNING |
| Blind Spots | FAIL |
| Plan Completeness | WARNING |

## Grounding

27/27 ścieżek ✓; 11/12 symboli ✓ (`LATEST_OK`, `FEED`, `INVESTMENT`, `FEED_PAGE`, `FEED_COUNTS`, `TARGET_STANCES`, `PERIOD_COUNTS` w `PostRepository.java:159–282`, `findLatestOk` `AssessmentRepository.java:28–41`, `record` `PostTransitions.java:93–112`, `ix_posts_stage_published` `V3:125`, `RECOVERY_FAILED`, `NOT_A_VALUE_LIST`; „reguła rejestru dla kolumny bez encji” w `ClosedSetsIT` ✗, zob. F4); brief↔plan ✓; Progress↔Faza ✓ (4/4 fazy, 23/23 wiersze).

Weryfikacja w kodzie (sub-agent), potwierdzone bez ustaleń:
- `PostSeeds` ustawia etap posta przed wstawieniem oceny (`PostSeeds.java:87–98`); żaden wywołujący nie przenosi posta do `assessed` po ocenie. Posty z oceną `ok` w innym etapie (`PostsApiIT:573–575`, `TargetsApiIT:181–182`) mają zostać bez faktów, co reguła `project` daje.
- Pliki kontraktu listy i katalogu powstają tylko w `PostsApiIT` i `TargetsApiIT` przez `PostSeeds`. Inne miejsca wstawiające oceny (`InternalPipelineRunIT`, `NightSummaryIT`, `AssessmentQualityIT`, `AssessmentQualityControllerIT`, `MigrationsIT`, `JpaSchemaIT`) nie czytają listy ani katalogu.
- `findTargetStances` ma jednego wywołującego (`TargetCatalog.java:54`), bez atrap w testach jednostkowych.
- `tables.sh`: format `"<tabela> <wersja> <counted|present>"`; `counted` = tabela tylko rośnie, bez ścieżki usuwania w aplikacji.
- `DbIsolationExtension.java:118` czyści tabele z `CASCADE`; `DELETE FROM posts` w testach działa z `ON DELETE CASCADE`.
- Flyway działa tylko w komendzie `migrate` (`spring.flyway.enabled=false`), bez własnych `ignoreMigrationPatterns`; domyślne `*:future` pozwala staremu obrazowi przejść `migrate` na bazie z V17.
- Kolejność odzyskania przy starcie (`interruptAll` + `releaseOrphans` w jednej transakcji, potem uzupełnianie) zamyka okno, w którym stary egzemplarz zapisze ocenę bez faktów po starcie nowego.

## Findings

### F1 — Nowy CHECK na posts.investment łamie testy, które cofają oceniony post

- **Severity**: ❌ CRITICAL
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Faza 2 §1 (CHECK), §6 (pliki testów)
- **Detail**: Po fazie 2 `record` zapisuje fakty w prawdziwym przebiegu. Ok. 12 testów po takim przebiegu przenosi post oceniony przez model z `assessed` surowym SQL: `PipelineRunIT` :370, :440, :493, :516, :552, :664, :666, :705, :747 (po `assessedDay()`), `RunWatchdogIT` :215, :302, :391; np. `UPDATE posts SET stage = 'stored' WHERE id = ?` (`PipelineRunIT:370`). CHECK „investment tylko w assessed” odrzuci każdy z nich, więc kryterium 2.1 nie przejdzie. Plan nie wymienia tych plików. CHECK jest przy tym potrzebny: odczyt z filtrem celu (faza 3) czyta samo `post_targets`, bez warunku etapu.
- **Fix A ⭐ Recommended**: CHECK zostaje; jeden helper testowy (np. w `PostSeeds`) w jednej transakcji usuwa `post_targets` posta, zeruje `investment` i ustawia etap (i liczbę prób); te ~12 miejsc go woła, wymienione w §6.
  - Strength: Niezmiennik zostaje w bazie i chroni odczyt z filtrem; test odtwarza stan, który na produkcji nie miałby faktów.
  - Tradeoff: Ok. 12 edycji w dwóch klasach testów silnika.
  - Confidence: HIGH — miejsca są wypisane, zmiana mechaniczna.
  - Blind spot: Nie sprawdzono, czy inne testy porównują cały wiersz posta (`SELECT *`) i będą wymagać `investment` w oczekiwaniu.
- **Fix B**: Usunąć CHECK i polegać na tym, że `assessed` jest końcowy w kodzie.
  - Strength: Zero zmian w testach silnika.
  - Tradeoff: Post wycofany z `assessed` (test albo przyszłe przejście) zostaje w wynikach filtra celu, a znika z listy bez filtra — cicha niespójność, której nic nie pilnuje.
  - Confidence: MED
  - Blind spot: Przyszłej „ponownej oceny” nic by nie zatrzymało.
- **Decision**: FIXED (Fix A)

### F2 — Sonda mierzy głównie plany niestandardowe, a ryzykiem jest plan ogólny

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: End-State Alignment
- **Location**: Faza 1 §1 (kontrakt sondy), Faza 3 §4 (próg 250 ms)
- **Detail**: Plan sam wskazuje plan ogólny jako źródło złych złączeń (Key Discoveries, „Osobne teksty zapytań”). Sonda ma iść „z domyślnym `plan_cache_mode`, 3 rozgrzewki i 10 pomiarów”. Repo nie ustawia `prepareThreshold` ani `plan_cache_mode` (`application.properties`: tylko `reWriteBatchedInserts`, `socketTimeout`, `logServerErrorDetail`). pgjdbc przechodzi na polecenie przygotowane na serwerze po 5. wykonaniu, a Postgres rozważa plan ogólny dopiero po 5 planach niestandardowych, więc ok. 6 z 10 mierzonych wykonań idzie na planie niestandardowym i to on wyznacza medianę. Bramka 3.4 może przejść, choć połączenia puli na produkcji wykonują plan ogólny.
- **Fix**: Sonda mierzy każdą trasę na połączeniu z `SET plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`, raportuje oba; próg 250 ms dotyczy gorszej mediany.
  - Strength: Deterministyczne; pokrywa oba stany, w jakich produkcja wykona zapytanie.
  - Tradeoff: Dwa razy dłuższy pomiar.
  - Confidence: HIGH — progi 5/5 to wartości domyślne pgjdbc i Postgresa (z pamięci, niesprawdzone w dokumentacji w tej sesji).
  - Blind spot: Wymuszony plan ogólny może być gorszy niż ten, który Postgres by wybrał; bramka jest raczej za ostra niż za łagodna.
- **Decision**: FIXED

### F3 — Polecenie faktów nie zobaczy zapisanej oceny bez flush

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 2 §3; Critical Implementation Details, „Kolejność w record”
- **Detail**: `Assessment` ma `@GeneratedValue(strategy = UUID)` (`Assessment.java:60–62`), więc `assessments.save` robi `persist`, a INSERT czeka do flush (i `hibernate.jdbc.batch_size=100`). `PostFacts.project` przez `JdbcClient` omija auto-flush Hibernate'a, nie znajdzie oceny i zwróci „nie zapisano”; według planu `record` wtedy rzuca, więc każda ocena `ok` stałaby się błędem technicznym. Plan pisze tylko „zapis oceny widoczny dla SQL”.
- **Fix**: Wprost `assessments.saveAndFlush(assessment)` przed `PostFacts.project` (§3 i „Kolejność w record”).
- **Decision**: FIXED

### F4 — Strażnicy fazy 2 opisani niezgodnie z kodem

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 2 §5, §6
- **Detail**: (a) `ClosedSetsIT` nie ma reguły dla kolumny bez encji: wartości enuma muszą pochodzić z `@Converter` (`ClosedSetsGuard.java:247`, „no @Converter writes this enum”), jedyny wyjątek to zaszyte `pipeline_runs.sources` (`ClosedSetsIT.java:332`); `TargetKind` i `Direction` nie mają konwerterów. Złożony CHECK z etapem nie należy do `NOT_A_VALUE_LIST` (komentarz `:131–133`): strażnik czyta go jako parę kolumna–literał. (b) `PostColumnsIT` ma jeden scenariusz `record ok`, z oceną prefiltra (`:100–103`, `:314–316`), więc nigdy nie da `true`; komentarz klasy (`:57–59`) mówi, że `PostTransitions` ma jedyne UPDATE-y `posts`. (c) `tools/db-backup/test.sh:520` robi `truncate assessments, posts, raw_payloads` bez CASCADE; z kluczem obcym `post_targets → posts` Postgres to odrzuci, więc 2.3 będzie czerwone.
- **Fix**: (a) `StoredEnum` dostaje źródło wartości z `value()` enuma dla kolumn zapisywanych tylko przez SQL (uogólnienie `sources()`), CHECK z etapem bez wpisu; (b) scenariusz `record ok` z oceną modelu z celami → `true`, a komentarz klasy wymienia `PostFacts` jako drugi zapis `posts`; (c) `post_targets` w `truncate` w `test.sh:520`.
- **Decision**: FIXED

### F5 — Błąd uzupełniania faktów zgłaszany jako RECOVERY_FAILED

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architectural Fitness
- **Location**: Faza 2 §4; What We're NOT Doing (ostatni punkt)
- **Detail**: `pipeline/CLAUDE.md` (Rules): nowa ścieżka kończąca się ERROR, której nic innego nie zgłasza, dostaje własną stałą `AlertEvent`, której opis mówi, co sprawdzić. Opis `RECOVERY_FAILED` (`AlertEvent.java:45`) brzmi „a run may stay running; check /admin” — przy brakujących faktach odsyła w złe miejsce. Gdy przy jednym starcie zawiodą oba kroki, kolejka odrzuca drugie zdarzenie (to samo zdarzenie, przebieg `null`, okno 10 min). `recover()` przy błędzie wraca wcześnie (`return List.of()`), a plan nie mówi, czy uzupełnianie ma się mimo to wykonać.
- **Fix**: Nowa stała (np. `POST_FACTS_FAILED`: ocenione posty bez faktów nie są na liście ani w katalogu, dostaną je przy następnym starcie, sprawdź log API); uzupełnianie niezależne od wyniku odzyskania przebiegów; punkt znika z „What We're NOT Doing”.
- **Decision**: FIXED

### F6 — Porównanie z PR env: daty okresu i treść postów w publicznym repo

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1 §3; kryteria 2.6, 3.6
- **Detail**: Odpowiedź `/api/targets` zawiera `from`/`to` okna kończącego się wczoraj (`szczur-radar-web/src/contract/targets-page.json`, `TargetController.java:81/:95`), więc odpowiedzi z dnia fazy 1 i dnia fazy 3 nie będą „identyczne”, a liczniki się przesuną, gdy post wyjdzie z okna. Pełne odpowiedzi `/api/posts` to tytuły, treść i autorzy z Wykopu i Reddita w pliku publicznego repozytorium; frame oraz runbooki S-52 i S-57 celowo nie zapisują treści postów.
- **Fix**: Dowód zapisuje SHA-256 każdej odpowiedzi (bez `from`/`to`), liczniki i liczbę pozycji, bez treści; 2.6 i 3.6 porównują skróty; dzień przebiegu z fazy 1 zostaje w oknie 30 dni do fazy 3.
- **Decision**: FIXED

### F7 — Kryterium 3.3 nie da się spełnić w obecnym brzmieniu

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 3, kryterium 3.3 (i Progress 3.3)
- **Detail**: „W kodzie produkcyjnym nie ma … odczytu `assessments` w `PostRepository`” — ale `countWhoseLatestAssessmentIsIn` (`PostRepository.java:97`, martwe posty w podsumowaniu nocy) czyta `assessments` i zostaje. Agent bez nadzoru albo utknie, albo przeniesie zapytanie nocy poza zakres.
- **Fix**: Zawęzić do zapytań listy i katalogu (`findAssessedPage`, `findTargetStances`, `countPublishedIn`).
- **Decision**: FIXED

### F8 — Skutki migracji dla starego egzemplarza opisane zbyt łagodnie

- **Severity**: ℹ️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Migration Notes; Faza 4 §3 (runbook)
- **Detail**: `ADD COLUMN`, `ADD CONSTRAINT` i `DROP INDEX` biorą na `posts` blokadę ACCESS EXCLUSIVE do końca transakcji Flyway, więc stare API czeka z odczytami (lista, katalog, strona posta) przez cały backfill, nie tylko z zapisami „na czas budowy”. UPDATE wszystkich ocenionych postów czyści mapę widoczności (`Heap Fetches` w licznikach do autovacuum). Stare `SELECT p.*` (`FEED_PAGE`) przygotowane po stronie serwera może raz dostać „cached plan must not change result type”.
- **Fix**: Poprawić Migration Notes (odczyty też czekają, kilka sekund); w runbooku opcjonalny `VACUUM (ANALYZE) posts` przy wysokim `Heap Fetches`.
- **Decision**: FIXED
