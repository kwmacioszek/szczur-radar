<!-- PLAN-REVIEW-REPORT -->
# Plan Review: S-56 wyszukiwanie postów po słowach w tytule i treści

- **Plan**: context/changes/post-content-search/plan.md
- **Mode**: Deep
- **Date**: 2026-12-11
- **Verdict**: REVISE → SOUND po poprawkach
- **Findings**: 0 critical, 3 warnings, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding

14/16 paths ✓ (`PostFilterTest.java` i `src/api/posts.test.ts` nie istnieją; plan pisze „nowy albo istniejący” / „jeśli jest”), 6/6 symbols ✓, brief↔plan ✓.

Potwierdzone w kodzie:
- generowana kolumna niczego nie psuje: każdy `INSERT INTO posts` ma listę kolumn, a `SELECT p.*` już dziś toleruje niemapowane `investment`;
- `tools/db-backup/test.sh` stosuje V18 jako superuser;
- `restore-check.sh` nie porównuje funkcji, rozszerzeń ani kolumn;
- odwołania do `ui-design.md` i kitchen sinka się zgadzają.

## Findings

### F1 — 10 miejsc na słowa bez pomiaru; puste miejsca też liczą strpos

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Faza 1 §4, Faza 2 §2–3, Faza 5 §1
- **Detail**: Sonda z researchu miała `SLOTS = 5` (`evidence/probe/SearchPart.java.txt:44`), a plan 10 miejsc. Puste miejsce (`''`) nadal wywołuje `strpos` na `search_text`, a każde wywołanie rozpakowuje długi tekst. Dotyka to:
  - tras bez bramki (`ai`, `na`, `s&p`: 417–451 ms przy 5 miejscach);
  - `SEARCH_TARGET_FEED` (386 ms przy progu 450).
- **Fix A ⭐ Recommended**: osłona `(CAST(:wN AS text) = '' OR strpos(...) > 0)`; raport fazy 2 i deploy-plan zestawiają trasy bez bramki z liczbami z researchu.
  - Strength: limit 10 słów zostaje, puste miejsca prawie darmowe.
  - Tradeoff: dłuższy tekst SQL.
  - Confidence: MED — koszt rozpakowania na wywołanie wynika z `PG_GETARG_TEXT_PP`; różnicy 5 → 10 nie mierzono.
  - Blind spot: kolejność liczenia `OR` w planie ogólnym (w praktyce od lewej).
- **Fix B**: limit 5 słów, jak w sondzie.
  - Strength: zmierzony kształt.
  - Tradeoff: zmienia decyzję produktową i teksty UI.
  - Confidence: HIGH.
  - Blind spot: None significant.
- **Decision**: FIXED (Fix A)

### F2 — Dwa testy strażnicze będą czerwone, a plan ich nie wymienia

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §1 i §5
- **Detail**:
  - `PostColumnsIT.everyPostColumnIsClassified` (`pipeline/state/PostColumnsIT.java:168-185`) wymaga klasyfikacji każdej kolumny `posts`.
  - `SpaRulesTest:134` wymaga dokładnego zbioru kluczy `rules.json`, a `feedSearchMaxWords` potrzebuje wpisu w `LIMITS` (`:77-85`).
- **Fix**:
  - `search_text` do `SET_ONCE` w `PostColumnsIT`;
  - `SpaRulesTest`: `searchFold` w zbiorze kluczy i `feedSearchMaxWords` → `PostFilter.MAX_SEARCH_WORDS` w `LIMITS`.
- **Decision**: FIXED

### F3 — „findAllById w kolejności id” jest dwuznaczne

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §4
- **Detail**: `findAllById` nie zachowuje kolejności, a sortowanie po UUID zepsułoby chronologię listy.
- **Fix**: układanie w Javie w kolejności listy id z zapytania; asercja kolejności (także przy równym `published_at`) w `PostRepositoryIT`.
- **Decision**: FIXED

### F4 — Kryterium 1.2 (PIT) nie obejmuje nowej reguły

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1, kryterium 1.2
- **Detail**: Profil `mutation` nie obejmuje `posts/PostFilter`, więc warunek „bez nowych wpisów” był spełniony z góry, choć wybór słowa do indeksu decyduje o koszcie.
- **Fix**: `posts/PostFilter` w profilu `mutation` (`pom.xml`); kryterium 1.2 zaktualizowane w fazie i w Progress.
- **Decision**: FIXED

### F5 — SPA ma już normalizeWhitespace

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architectural Fitness
- **Location**: Faza 3 §2
- **Detail**: `src/whitespace.ts:19-24` `normalizeWhitespace` działa jak `Whitespace.normalize` API.
- **Fix**: `searchWords = normalizeWhitespace(text).split(' ')`, pusty tekst daje `[]`.
- **Decision**: FIXED
