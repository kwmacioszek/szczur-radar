<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Katalog celów (S-57)

- **Plan**: context/changes/target-catalog/plan.md
- **Mode**: Deep
- **Date**: 2026-12-07
- **Verdict**: REVISE (po triage: SOUND — 9/9 FIXED)
- **Findings**: 0 critical, 6 warnings, 3 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | WARNING |
| Lean Execution | PASS |
| Architectural Fitness | WARNING |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding
22/22 paths ✓; 6/7 symbols ✓ (FEED/INVESTMENT/FEED_COUNTS, AnchorText.normalize, ContractValueBinding, PageLimits, findTargetsWith, ix_posts_stage_published ✓; mapowanie kind/direction na enum ✗, zob. F2); brief↔plan ✓; Progress↔Faza ✓ (4/4 fazy, 21/21 wierszy)

## Findings

### F1 — Mock pomija MODE=empty, wbrew kontraktowi E2E `targets`

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: End-State Alignment
- **Location**: Faza 1 §8 (mock); Faza 4 §1 (edycje ui-design.md)
- **Detail**: Kontrakt E2E w `ui-design.md:580` wymaga dla mocka „nowy tryb dla katalogu (dane, ładowanie, błąd, brak celów)”. Plan chce w mocku tylko `loading`/`error` „jak /api/posts”. Tymczasem `/api/posts` obsługuje też `empty` (`dev/mock-api.js:804`). Pod `MODE=empty` reszta mocka jest pusta, a `/api/targets` dalej zwracałby dane w `30d`. Żaden strażnik tego nie wychwyci: `mockApi.test.ts` sprawdza tryby trasa po trasie (:756-790, :952-974). Edycje `ui-design.md` w fazie 4 nie zmieniają kolumny trybów atrapy w wierszu :580.
- **Fix A ⭐ Recommended**: `/api/targets` obsługuje `MODE` `loading`/`error`/`empty`. Pod `empty` zwraca puste `items` i `scopeCounts` 0/0. Dochodzi do tego przypadek w `mockApi.test.ts`, a w fazie 4 kolumna :580 dostaje brzmienie: „MODE (data, loading, error, empty); dane tylko w 30d”.
  - Strength: Mock zachowuje się spójnie z innymi trasami, a projekt mówi to samo co kod. Bez nowego trybu.
  - Tradeoff: Jeden przypadek testu więcej. Pusty katalog ma wtedy dwie drogi.
  - Confidence: HIGH — ten sam wzorzec co `/api/posts`.
  - Blind spot: None significant.
- **Fix B**: Osobny tryb atrapy dla katalogu, zgodnie z literą projektu.
  - Strength: Zgodność z `ui-design.md` bez edycji tego wiersza.
  - Tradeoff: Nowa wartość w `MODE_VALUES`, w `MOCK_MODE_VALUES`, w nagłówku mocka i w teście, a zysk niewielki.
  - Confidence: MED
  - Blind spot: None significant.
- **Decision**: FIXED (Fix A)

### F2 — Brak mapowania `kind`/`direction` na enumy w strumieniu celów

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §2
- **Detail**: Wzór `findTargetsWith` czyta tylko `(source, channel, quote)` i mapuje wyłącznie `Source.fromValue`. `TargetKind` i `Direction` mają tylko `@JsonValue value()`, bez `fromValue`. Nie wiadomo, co zrobić z nieznaną albo brakującą wartością, a jeden zły wiersz rzucający wyjątek dałby 500 całego katalogu.
- **Fix**: Dodać `fromValue` w `TargetKind` i `Direction` (wzorem `Source.fromValue`) i strażniki `jsonb_typeof(...) = 'string'` w SQL. Zapisać, że wiersze pochodzą tylko z ocen `ok`, które przeszły walidator, więc nieznana wartość to błąd (wyjątek).
- **Decision**: FIXED

### F3 — Wiersz Manual 1.7 i „zatrzymaj się” zatrzymują bieg bez nadzoru

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 — Manual Verification, Implementation Note; Progress 1.7
- **Detail**: Poniżej progu 1.7 jest kontrolą, którą agent wykonuje poleceniem. Lekcja „Kryterium, które agent sprawdzi poleceniem, zapisuj jako Automated” każe trzymać takie kryterium w Automated. `/10x-goal-implement` nie odhacza wierszy Manual, a notatka „zatrzymaj się” zatrzyma `/goal` po fazie 1 nawet wtedy, gdy pomiar jest pod progiem.
- **Fix**: Zamienić 1.7 na kryterium Automated „pomiar 30 dni przy 20 tys. postów ≤ 300 ms”, sprawdzane poleceniem. Zatrzymanie i decyzja właściciela tylko wtedy, gdy to kryterium jest czerwone.
- **Decision**: FIXED

### F4 — Sortowanie, filtr i strony w `TargetCatalog`: remisy niedookreślone, kod poza PIT

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 1 §4, §6
- **Detail**: Porządek `POSTS` („potem nazwa”) nie mówi, czy nazwę porównuje `Collator`, czy `compareTo`, i nie ma ostatniego klucza, a stronicowanie wymaga porządku całkowitego. W `targetClasses` jest tylko `TargetTally*`, więc filtr, sortowanie i strony w `TargetCatalog` pilnują tylko testy IT (PIT uruchamia wyłącznie `*Test`).
- **Fix**: Przenieść filtr nazwy, oba porządki i cięcie strony do czystej części `TargetTally`, pod `*Test` i PIT. Zapisać porządek `POSTS`: posty malejąco, potem nazwa według `Collator` `pl`, potem klucz.
- **Decision**: FIXED

### F5 — Kontrola w PR env porównuje liczby bez okresu i z limitem 100

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Faza 4 — kryterium 4.4, krok 4
- **Detail**: Lista postów nie ma filtra dat (S-55), więc przy postach z więcej niż jednego okna równość nie zajdzie. Nie zajdzie też przy ponad 100 postach klucza. Do tego znane wyjątki `ILIKE` (`research.md:235`).
- **Fix**: Porównywać tylko posty z `publishedAt` w `[from, to]`, wybrać wiersz z ≤ 100 postami albo przejść wszystkie strony, a brak zgodności opisać przypadkami z `research.md:235`.
- **Decision**: FIXED

### F6 — Okno scenariusza PR env: Wykop wpada dopiero w `30d`

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §9
- **Detail**: Reddit jest z 2026-10-27 (D-2), a Wykop z 2026-10-01 (D-28) przy `NOW = 2026-10-29`. W `7d` scenariusz przejdzie na samym Reddicie.
- **Fix**: Wpisać wprost `period=30d`. Opcjonalnie dodać `7d` z asercją, że Wykop jest poza oknem. Doprecyzować `scopeCounts.all` jako liczbę postów z najnowszą oceną `ok` i `published_at` w oknie.
- **Decision**: FIXED

### F7 — Pliki, których plan nie wymienia

- **Severity**: ℹ️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architectural Fitness
- **Location**: Faza 3 §1, §5; Faza 1 §10
- **Detail**: `KitchenSinkView.vue:200-235` (demo `AppBar` i wzorce „Pasek aplikacji”), `visual/targets.ts:497-502` (`navigationLink`), nagłówek `dev/mock-api.js`, 56 wzorców widoków, `FeedScopeCostProbe.literal()`, które cytuje tylko `String`.
- **Fix**: Dopisać te pliki i ten szczegół do odpowiednich sekcji.
- **Decision**: FIXED

### F8 — „Kolejność” jako przełącznik, a nie menu z prototypu

- **Severity**: ℹ️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Architectural Fitness
- **Location**: Current State; Faza 3 §3; Faza 4 §1
- **Detail**: W prototypie przycisk ma `aria-expanded` (menu). Plan robi z niego przełącznik dwóch porządków, ale edycje `ui-design.md` tej różnicy nie zapisują, a Current State wciąż mówi o menu.
- **Fix**: W edycji :580 zapisać przełącznik dwóch porządków bez `aria-expanded`. Usunąć „menu kolejności” z listy braków.
- **Decision**: FIXED

### F9 — Status roadmapy zmieniony bez danych SVG

- **Severity**: ℹ️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 4 §1
- **Detail**: `roadmap.md` ma już S-57 jako `planning`, a `render_roadmap_svg.py:246` ma `proposed`. Reguła repo każe przy każdej zmianie roadmapy wygenerować SVG na nowo.
- **Fix**: W fazie 4 zapisać wprost: status S-57 w `render_roadmap_svg.py` plus ponowne wygenerowanie SVG.
- **Decision**: FIXED
