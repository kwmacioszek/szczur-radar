<!-- PLAN-REVIEW-REPORT -->
# Plan Review: S-53 — podświetlone cytaty i sąsiednie posty

- **Plan**: context/changes/reader-quote-highlighting/plan.md
- **Mode**: Deep
- **Date**: 2026-12-03
- **Verdict**: REVISE → SOUND po poprawkach
- **Findings**: 0 critical, 2 warnings, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding
14/14 paths ✓, 6/6 symbols ✓ (WHITE_SPACE, CLEANED, AppButton busy→disabled, installMock, loading-next/error-next, view-post), brief↔plan ✓

## Findings

### F1 — Krok przez granicę strony: drugi przycisk i ścieżka błędu

- **Severity**: ⚠️ WARNING
- **Impact**: 🔬 HIGH — architectural stakes; think carefully before deciding
- **Dimension**: Blind Spots
- **Location**: Critical Implementation Details; Faza 3 §1–§3
- **Detail**:
  - (a) W trakcie kroku przez granicę drugi przycisk jest aktywny. Krok w obrębie strony z `route.query` (już `page=1`) daje niespójność: panel pokazuje post 48, a lista przechodzi na stronę 1.
  - (b) Błąd `load()` ustawia `failed` (`FeedView.vue:151`). Lista pod panelem zamienia się w ErrorState, pozycja to `null`, a powrót adresu wczytuje stronę od nowa w trybie `fresh` (drugie żądanie, szkielet). Nie wiadomo, gdzie trafia fokus: wyłączony przycisk w Chromium oddaje go do `body`.
  - (c) Drugi `replace` przed `nextTick` sprawia, że `open()` pobiera post z API.
- **Fix A ⭐ Recommended**: doprecyzować obecny projekt.
  - Podczas kroku `step` jest ignorowany, a oba przyciski są wyłączone.
  - Krok w obrębie strony liczy sąsiada z `shown.page`.
  - Błąd kroku nie ustawia `failed`, a powrót adresu nic nie wczytuje.
  - Fokus wraca na przycisk, drugi `replace` przychodzi po `nextTick`.
  - Testy wyścigów w `FeedView.test.ts`.
- **Fix B**: krok sam pobiera stronę i robi jeden `replace` po sukcesie, a watcher pomija wczytanie, gdy `shown` odpowiada adresowi.
- **Decision**: FIXED (Fix A)

### F2 — Kryterium 1.4 (grep) jest czerwone z definicji

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1, Automated Verification
- **Detail**: `grep -rn "WHITE_SPACE ="` łapie też `const EDGE_WHITE_SPACE =` (`feedFilter.ts:26`) i daje 2.
- **Fix**: `grep -rn "const WHITE_SPACE =" szczur-radar-web/src | wc -l` → 1.
- **Decision**: FIXED

### F3 — Po kroku przez granicę „wstecz” i „Zamknij post” się rozchodzą

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Desired End State; Faza 3 §5
- **Detail**: Po kroku na stronę 1 `close()` robi `replace` na `/posts?page=1`, a „wstecz” wraca do wpisu `/posts` (strona 0).
- **Fix**: zapisać oba zachowania w planie, a test E2E przy 375 px sprawdza `page` po „wstecz”.
- **Decision**: FIXED

### F4 — Opis atrapy w planie jest nieścisły

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Current State („Atrapa”); Faza 2 §5
- **Detail**:
  - n%6=4 ma ocenę odsiewu `ok` z pustymi celami i tezami (`mock-api.js:440,482`).
  - n%6=1 ma `body: null` i cytat tylko z tytułu (`:388,418`).
  - Anchory są zawsze w `body`.
- **Fix**: poprawić opis i dodać do E2E post 1 z `mark` tylko w nagłówku.
- **Decision**: FIXED
