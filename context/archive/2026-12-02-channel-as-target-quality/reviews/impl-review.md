<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-60: miara „kanał jako cel” — plan implementacji

- **Plan**: context/changes/channel-as-target-quality/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-12-03
- **Verdict**: APPROVED
- **Findings**: 0 critical, 1 warning, 2 observations — wszystkie FIXED (triage 2026-12-03)

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

Notatki:

- **Plan Adherence:** żadnej brakującej pozycji. Dwa odchylenia są uzasadnione i nie wymagają działania:
  - `AdminQualityView.vue:140,265` używa form `['celu', 'celów']` zamiast `['cel', 'celów']`. Pierwsza forma to dopełniacz, jak „próby” i „tezy” w pozostałych miarach; z „cel” powstałoby „od 1 cel”.
  - `PrEnvScenariosIT.java:496` ustawia zegar na `Instant.now()` przed podsumowaniem. Bez tego okna nie widziałyby żadnych prób, bo `assessed_at` pochodzi z zegara JVM.
- **Scope Discipline:** trzy pliki spoza planu, wszystkie konieczne:
  - `NtfyAlertsTest` przypina opis `ASSESSMENT_QUALITY`, który ta zmiana edytuje;
  - `AdminFailedPostsView.test.ts` i `AdminRunsView.test.ts` potrzebowały wymaganego teraz `minTargets`, inaczej `vue-tsc` byłby czerwony.
- **Success Criteria:** CI PR #206 na HEAD `ce02e10` jest zielone we wszystkich jobach: `backend (Maven verify)`, `mutation (PIT on the core)`, `pipeline trigger test`, `web unit tests`, `web E2E tests` z krokiem visual, smoke testy i `railway config`.
  - Lokalnie przeszły `AnchorTextTest` (23), `AssessmentQualityTest` (33), `NightSummaryTest` (19) i `SourceTest` (3).
  - Polecenia `grep` z kryterium 2.4 znajdują opis w każdym pliku.
  - Pozycje Manual 4.5 i 4.6 czekają na akceptację właściciela.

## Findings

### F1 — Roadmapa zmieniona bez odświeżenia SVG

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: tools/render_roadmap_svg.py:249
- **Detail**: Niezacommitowana zmiana w `context/foundation/roadmap.md` ustawia S-60 na `in-progress`, w tabeli i w linii `Status:`.
  - `render_roadmap_svg.py:249` wciąż ma `"proposed"`, a `docs/visuals/roadmap.svg` ma `data-status="proposed"`.
  - Reguła z REPOSITORY_GUIDELINES mówi: każda zmiana `roadmap.md` aktualizuje dane skryptu i regeneruje SVG.
  - Precedens: commit S-51 `7688e20` zmienił wszystkie trzy pliki razem. Klucz statusu w skrypcie to `"progress"` (`:32`).
- **Fix**: Zmienić `"proposed"` na `"progress"` w `:249`, uruchomić `python3 tools/render_roadmap_svg.py` i zacommitować `roadmap.md`, skrypt oraz SVG razem.
- **Decision**: FIXED — commit a344647 (roadmap.md, render_roadmap_svg.py, roadmap.svg razem)

### F2 — `normalize` zostawia `#` po naprzemiennych `#` i spacjach

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:34
- **Detail**: `^#+` jest zdejmowane raz, a dopiero potem normalizowane są białe znaki.
  - `normalize("# #gielda")` daje `"#gielda"`, a `normalize("#gielda")` daje `"gielda"`, więc funkcja nie jest idempotentna.
  - Javadoc obiecuje „every leading `#` taken off”, a `namesChannel("# #gielda", "gielda")` zwraca `false`.
  - W praktyce to pomijalne: na produkcji takiej formy nie ma (`evidence/`). Ma to jednak znaczenie dla S-57, dla którego ta funkcja jest „the one definition” grupowania.
- **Fix**: Zdejmować wiodące `#` razem z białymi znakami §10 (np. `^[#<klasa Whitespace>]+`, a potem `Whitespace.normalize`). Dodać `# #gielda` → true do tabeli `AnchorTextTest`.
- **Decision**: FIXED: `LEADING_HASHES` = `^[#<Whitespace.regexClass()>]+`, wiersz tabeli i asercja idempotencji w `AnchorTextTest` (24 testy zielone) — commit 3aa1838

### F3 — `AnchorText` bez NFC, w przeciwieństwie do `LanguageEvidence`

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:32-35
- **Detail**: Sąsiedni `text/LanguageEvidence.java:51` celowo normalizuje do NFC (przegląd S-36, F5: rozłożona litera nie pasowałaby do żadnego wzorca). `AnchorText.normalize` tego nie robi.
  - Dla S-60 nie ma to znaczenia: kanały są ASCII (`gielda`, nazwy subredditów).
  - Javadoc zapowiada tę funkcję jako jedyną definicję dla katalogu celów S-57. Tam `Śnieżka` złożona i rozłożona dałyby dwa wpisy katalogu.
  - FR-011a (`prd.md:140`) nie mówi o NFC.
- **Fix A ⭐ Recommended**: Zostawić kod. Dopisać w javadoc, że NFC jest poza normalizacją S-60, a decyzja należy do S-57.
  - Strength: Trzyma zakres S-60 i FR-011a bez zmian. S-57 i tak będzie projektować grupowanie oraz jego SQL („What We're NOT Doing”).
  - Tradeoff: Ryzyko zostaje odłożone, nie usunięte.
  - Confidence: HIGH — dla kanałów ASCII wynik miary jest identyczny.
  - Blind spot: Nie sprawdzono, czy modele zwracają kiedykolwiek tekst w NFD.
- **Fix B**: Dodać `Normalizer.normalize(text, NFC)` na początku `normalize` i przypadek NFD w `AnchorTextTest`.
  - Strength: Zgodność z `LanguageEvidence`; S-57 dostaje gotową, odporną definicję.
  - Tradeoff: Rozszerza normalizację FR-011a poza zapis w PRD; trzeba by dopisać doprecyzowanie w PRD i ponownie przejść CI.
  - Confidence: MED — prosta zmiana, ale dotyka definicji przypiętej w PRD.
  - Blind spot: S-57 może chcieć grupować w SQL, gdzie NFC w Javie nie pomoże.
- **Decision**: FIXED via Fix B — commit 3aa1838: `normalize` zaczyna od `Normalizer.normalize(text, NFC)` (javadoc odsyła do `LanguageEvidence`); `AnchorTextTest` ma wiersz NFD `#Śnieżka` → true i asercję NFD = NFC (25 testów zielonych). FR-011a (`prd.md:140`) nie wspomina NFC — zmienia się tylko kanoniczna postać tego samego tekstu.
