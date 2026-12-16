<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Lista postów celu po dokładnym kluczu

- **Plan**: context/changes/target-exact-feed-filter/plan.md
- **Scope**: Full plan (faza 4 przejrzana jawnie mimo otwartego wiersza Manual 4.10 — akceptacja właściciela)
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-12-15
- **Verdict**: APPROVED
- **Findings**: 0 critical, 1 warning, 5 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | WARNING |
| Scope Discipline | PASS |
| Safety & Quality | PASS |
| Architecture | PASS |
| Pattern Consistency | PASS |
| Success Criteria | PASS |

## Success criteria — evidence

- CI PR #218 na HEAD `ad1ce23f`: zielone `backend (Maven verify)`, `mutation (PIT on the core)`, `web unit tests`, `web E2E tests` (z krokiem visual), `web container smoke`, `api container smoke`, `db backup test`, `pipeline trigger test`, `deploy gate test`, `healthchecks test`; `railway config` w toku (commit epilogu zmienia tylko `context/`).
- Lokalnie: `npm test` 2073/2073, `npm run build` OK, `design-check doc --stage 4` OK, `design-check app` OK.
- Grepy dokumentów z 4.4: oba puste; `deploy-plan.md:3323` ma „**Status:** delivered by PR #218; …”.
- 4.8: komentarze w #214 (kamień milowy 2026-12-15) i #217 (baza pomiaru) są; opis PR ma V19 (PG 18.7, 39 056 wierszy), koszt i grupy wzorców F-06.
- 4.10 (Manual): oczekuje — akceptacja właściciela i wiersz „Decyzja właściciela” w `ui-design.md`.

## Findings

### F1 — Końcowe NFC w regule klucza poza planem

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:47-51, szczur-radar-api/src/main/resources/db/migration/V19__post_target_key.sql:30
- **Detail**: Plan przewidywał w `AnchorText` tylko zmianę javadocu, a lista kroków reguły kończyła się na obcięciu spacji. Implementacja dokłada drugie NFC na końcu `AnchorText.normalize` i zewnętrzne `pg_catalog.normalize(…, 'NFC')` w `target_key()`. Bez niego reguła nie jest punktem stałym (`İ`+U+033B, `H`+U+0331, `W`+U+030A), więc test punktu stałego z planu by nie przeszedł. Zmiana jest uzasadniona i opisana w V19, `deploy-plan.md`, `REPOSITORY_GUIDELINES.md` i w opisie PR („Do decyzji właściciela”), ma test (`AnchorTextTest`) i kopie w mocku. Zmienia jednak definicję w Javie, której używa też miara S-60 (tylko dla tych sekwencji znaków łączących), a `plan.md` — źródło prawdy dla archiwum — o niej milczy.
- **Fix**: Dopisać w `plan.md` krótki addendum „Odchylenia od planu”: końcowe NFC w `AnchorText.normalize` i `target_key()`, powód (punkt stały), wpływ na S-60 i wskazanie testów.
- **Decision**: FIXED — sekcja „Odchylenia od planu” w `plan.md` (przed `## Progress`)

### F2 — Klucze zapisane w kolumnie nie nadążą za zmianą tablic Unicode

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/resources/db/migration/V19__post_target_key.sql:27-41
- **Detail**: `target_key()` jest `IMMUTABLE`, ale `normalize()` i `lower(… COLLATE pg_unicode_fast)` idą za tablicami Unicode serwera, które zmieniają się między wersjami głównymi Postgresa. `pg_upgrade` do wersji z nowszym Unicode zostawi zapisane `target_key` i indeks w starej regule, a `TargetKeyRuleIT` porównuje reguły tylko na świeżej bazie. To samo dotyczy przyszłego `CREATE OR REPLACE FUNCTION target_key`, które nie przelicza zapisanych wartości. Dump i odtworzenie (`db-backup`) liczą kolumnę od nowa, więc ich to nie dotyczy. Dziś PG 18 i JDK 25 mają Unicode 16.
- **Fix**: Jedna linia w sekcji `target-exact-feed-filter` `deploy-plan.md`: po aktualizacji głównej wersji Postgresa albo po zmianie `target_key()` przeliczyć kolumnę nową migracją (np. `UPDATE post_targets SET quote = quote`) i przebudować indeks.
- **Decision**: FIXED — punkt „Stored keys follow the server's Unicode tables” w sekcji `target-exact-feed-filter` `deploy-plan.md` („What changes”); `UPDATE` przepisuje też wpis indeksu, więc osobny `REINDEX` niepotrzebny

### F3 — Niepełny zestaw zrzutów karty celu dnia z PR env

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/target-exact-feed-filter/evidence/pr-env/
- **Detail**: Kryterium 4.7 wymaga zrzutów 1280/375 w obu motywach. Karta 30 dni i lista mają po cztery, a karta celu dnia tylko `card-day-light-1280.png`. Sama równość M karty i listy jest sprawdzona i opisana; brakuje tylko trzech zrzutów.
- **Fix**: Dorobić w PR env `card-day-dark-1280`, `card-day-light-375`, `card-day-dark-375` i dodać je do opisu PR — albo dopisać w opisie PR, że karta dnia ma jeden zrzut, bo wygląda jak karta 30 dni.
- **Decision**: FIXED — w PR env (jednorazowe konto agenta, hasło zresetowane, tylko w zmiennych powłoki) dorobione `card-day-dark-1280.png`, `card-day-light-375.png`, `card-day-dark-375.png` z `/day/nvidia?day=2026-12-13` („Pokazano 6 z 6 z tego dnia” w każdym); wiersz „Karta dnia” w opisie PR po pushu

### F4 — Wiersz zmian testów w projekcie UI wymienia 4 grupy wzorców zamiast 13

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: context/foundation/ui-design.md:620
- **Detail**: Nowy wiersz tabeli zmian testów wymienia `view-posts-empty`, `view-posts-filters`, `state-filtry-znacznik-focus` i próbkę „Filtry”. W PR zmieniło się dodatkowo dziewięć grup 375 px (`state-filtry-przycisk-hover`, `state-filtry-szukaj-focus`, `kitchen-sink-karta-celu-dnia`, `-klocek-liczby`, `-panel-boczny`, `-pasek-aplikacji`, `-wiersz-posta` (light), `state-nawigacja-focus`, `state-nawigacja-hover`) — przesunięcie sekcji katalogu po dodaniu znacznika, treść bez zmian. Opis PR je wymienia i uzasadnia; projekt nie.
- **Fix**: Dopisać w wierszu `ui-design.md:620` pozostałe grupy z powodem („sekcje katalogu przesunięte przez dłuższą próbkę „Filtry”, treść bez zmian”).
- **Decision**: FIXED — wiersz `ui-design.md:620` wymienia dziewięć dodatkowych grup 375 px z powodem

### F5 — Test kopii zapasowej nie odtwarza `target_key` z danymi

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: tools/db-backup/test.sh:238-260
- **Detail**: `test.sh` zasiewa `posts` i `assessments`, ale nie `post_targets`, więc odtworzenie kolumny generowanej `target_key` (pod `search_path=''` i w `C.UTF-8`) jest sprawdzone tylko na pustej tabeli, a `search_text` z V18 — z danymi. Forma funkcji jest bezpieczna (ciało SQL-standard, wszystko kwalifikowane `pg_catalog.`), więc to brak dowodu, nie błąd.
- **Fix**: Zasiać w `test.sh` kilka wierszy `post_targets` (np. `#Orlen`, `ŁÓDŹ`) i po odtworzeniu sprawdzić ich `target_key`.
- **Decision**: FIXED — `tools/db-backup/test.sh` zasiewa jeden cel na post (`# #ŁÓDŹ  Orlen`), manifest musi liczyć `post_targets` przed i po, a po kroku 1 dump odtworzony z `restore-check.sh --serve` (C.UTF-8, `pg_restore` z pustym `search_path`) ma klucz `łódź orlen` dla wszystkich 40 celów; `tools/db-backup/test.sh` lokalnie zielony (49 s)

### F6 — Ręczny adres `/posts?target=%23` kończy się błędem listy

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/feedFilter.ts:53-59
- **Detail**: Reguła pliku: ręczny adres traci to, czego API by odmówiło 400. `targetKey()` odrzuca pusty, z NUL i za długi klucz, ale zostawia `#` albo `# #`, na które API odpowiada 400 — lista pokazuje stan błędu, a „Spróbuj ponownie” zawodzi tak samo. Komentarz to przyznaje; odnośniki aplikacji takiego klucza nie tworzą.
- **Fix**: W `targetKey()` odrzucić też wartość pustą po zdjęciu wiodących `#` i białych znaków §10 (sprawdzenie pustości, nie normalizacja) i dodać przypadek w `feedFilter.test.ts`.
- **Decision**: FIXED — `targetKey()` odrzuca tekst złożony tylko z `#` i białych znaków §10 (`NO_KEY`), `#orlen` i `#﻿` zostają; przypadki w `feedFilter.test.ts`, zdanie o `targetKey` w `REPOSITORY_GUIDELINES.md`; `npm test` (2073) i `npm run build` zielone
