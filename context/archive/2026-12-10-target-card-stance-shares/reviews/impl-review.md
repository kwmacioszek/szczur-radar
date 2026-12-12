<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Karta celu z proporcjami stanowisk (S-58)

- **Plan**: context/changes/target-card-stance-shares/plan.md
- **Scope**: Full plan (faza 5 łącznie z oczekującym wierszem Manual 5.9)
- **Reviewed phases**: 1, 2, 3, 4, 5
- **Date**: 2026-12-11
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 4 warnings, 4 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | WARNING |

Dowody kryteriów: CI PR #212 na HEAD `9f55384c` całe zielone (backend verify, mutation, web unit, web E2E + visual, smoke, railway-config); lokalnie `npm test` (1770 zielonych), `npm run build`, `design-check app` OK, `grep` reguł pigułki w `ScopeSwitch.vue` = 0. Manual 5.9 (akceptacja właściciela) oczekuje.

## Findings

### F1 — Przełącznik zakresu na karcie dokłada wpis historii

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/TargetPanel.vue:204-210
- **Detail**: `changeScope` robi `router.push`, a kroki karty `replace`. Po zmianie zakresu historia to katalog(inv) → karta(inv) → karta(all): „wstecz” nie zamyka karty, tylko pokazuje ją w poprzednim zakresie. `close()` (`:226-235`) widzi wtedy za sobą kartę, nie katalog, więc robi `replace(katalog(all))`; historia [katalog(inv), karta(inv), katalog(all)] i „wstecz” po zamknięciu otwiera kartę ponownie. Łamie to regułę „wstecz zamyka kartę” (ui-design, runbook S-58 krok 2). Żaden test nie zamyka karty po zmianie zakresu.
- **Fix**: `router.replace` w `changeScope` + test E2E „zmiana zakresu, potem wstecz/Zamknij cel zamyka kartę”.
- **Decision**: FIXED — `changeScope` przez `replace` (`TargetPanel.vue`); `TargetsView.load` nie zabiera fokusu wierszowi, który odzyskał go po zamknięciu karty w inny zakres (`rowFocused`); dwa nowe E2E w `e2e/target.spec.ts` i asercja `replace`/`push` w `TargetPanel.test.ts`, czerwone przy `push` (sprawdzone).

### F2 — Runbook, komentarze i E2E obiecują równość liczby postów listy z kartą

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: context/deployment/deploy-plan.md:3142; szczur-radar-web/e2e/target.spec.ts:178; szczur-radar-web/src/components/TargetCardContent.vue:41
- **Detail**: Karta liczy posty z kluczem równym `orlen`, a „Wszystkie posty o …” prowadzi do `/posts?q=orlen`, które filtruje „zawiera” (`quote_lower LIKE`), więc pokaże też `pkn orlen`, `Orlenu` (plan: Current State, i sekcja S-57 w deploy-plan to przyznaje). Mimo to runbook S-58 krok 2 każe sprawdzić, że „Inwestycyjne N” listy równa się liczbie karty — na produkcji dla częstych celów to będzie fałszywy alarm. Komentarz `listQuery` („the posts the card counted”) i komentarz E2E twierdzą to samo; E2E przechodzi tylko dlatego, że atrapa nie ma odmian.
- **Fix A ⭐ Recommended**: Przeformułować runbook (lista ma co najmniej tyle postów co karta, bo filtr celu to „zawiera”, jak w S-57), komentarz `listQuery` i komentarz E2E.
  - Strength: Usuwa fałszywy alarm z weryfikacji produkcji; zgodne z decyzją planu o odnośniku do `/posts?q=`.
  - Tradeoff: Rozbieżność liczb zostaje widoczna dla użytkownika („Pokazano 20 z 24” → lista 40).
  - Confidence: HIGH — reguła `MATCHING_TARGETS` i reguła klucza `TargetTally` są w kodzie i różne.
  - Blind spot: Nie sprawdzono, jak duża jest rozbieżność dla częstych celów na produkcji.
- **Fix B**: Jak A, plus osobna zmiana: filtr listy po dokładnym kluczu celu (np. parametr `target=<klucz>`), do którego prowadziłaby karta.
  - Strength: „Wszystkie posty o …” pokazuje dokładnie posty karty (FR-038/FR-011a).
  - Tradeoff: Nowy parametr API, reguła klucza w zapytaniu listy (dziś jej nie ma w SQL) — poza zakresem S-58.
  - Confidence: MED — wymaga planu i pomiaru kosztu.
  - Blind spot: Wpływ na znaczniki filtra i przegląd dnia (S-59).
- **Decision**: FIXED via Fix B — runbook S-58 krok 2 (`deploy-plan.md`: „co najmniej” liczba karty, większa to nie usterka), komentarze `TargetCardContent.vue` i `e2e/target.spec.ts`; filtr po dokładnym kluczu jako osobna zmiana: issue #214, `follow-ups/review-fixes.md`.

### F3 — 400 karty pokazany jako awaria serwera z bezużytecznym „Spróbuj ponownie”

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/views/TargetPanel.vue:185-188
- **Detail**: Każdy błąd daje stan `failed` („Nie udało się wczytać celu / Serwer nie odpowiedział”) z ponowieniem. `PostPanel.vue:182-183` rozróżnia 400/404 jako `missing` bez ponowienia. Adres `/targets/%23` (klucz pusty po normalizacji) lub za długi klucz daje pewne 400, a ponowienie nigdy się nie uda.
- **Fix**: Gałąź `error instanceof ApiError && error.status === 400` → stan „nie ma takiego celu” bez ponowienia, jak w `PostPanel`, + test w `TargetPanel.test.ts`.
- **Decision**: FIXED — `TargetPanel.vue`: stan `missing` dla `ApiError` 400 (`EmptyState` „Nie ma takiego celu”, bez ponowienia, fokus na nazwie), jak `PostPanel`; test w `TargetPanel.test.ts`, czerwony bez gałęzi 400 (sprawdzone).

### F4 — Kryterium 5.2 odhaczone, choć zmieniono 20 wzorców spoza trzech grup

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/target-card-stance-shares/plan.md:645; opis PR #212 (sekcja „Zmienione wzorce F-06”)
- **Detail**: 5.2 mówi „po aktualizacji tylko `view-target`, „Panel boczny” i „Pasek proporcji””, a d4eb93b8 zmienia też 20 wzorców arkusza 375 px (`kitchen-sink-{marka,pasek-aplikacji,naglowek-strony,tabela,grupa-opcji}`, `state-{grupa-opcji,nawigacja}-{focus,hover}`, `state-tabela-wiersz-hover`, oba motywy) — przesunięcie sekcji pod większym „Panelem bocznym” (tylko wygładzanie). Opis PR uczciwie to zgłasza jako odstępstwo, ale podaje „22 pliki” zamiast 20; wiersz Progress tego nie odnotowuje.
- **Fix**: Poprawić w opisie PR liczbę na 20 i dopisać do wiersza 5.2 notkę o odstępstwie (bez zmiany tytułu kroku); akceptacja grupy 2 razem z 5.9.
- **Decision**: FIXED — opis PR #212: „20 plików” (było 22) w grupie 2 i w liście do akceptacji; notka o odstępstwie przy 5.2 w Progress (tytuł kroku bez zmian).

### F5 — Choreografia panelu skopiowana z posta do celu

- **Severity**: OBSERVATION
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/views/TargetPanel.vue, TargetsView.vue (kroki), src/components/TargetPanelBar.vue
- **Detail**: Prawie dosłowne kopie z `PostPanel.vue`/`FeedView.vue`/`PostPanelBar.vue`: `pendingStep`/`arrivedStep`/`settleStep`, obserwatory `stepping`/`stepError`, `close()` z `closing`/`afterEach`, `crossing`/`completeCrossing`/`failCrossing`, markup i style kroków. To nie reguła domenowa, więc zakaz drugiej kopii reguły nie jest złamany, ale lekcja „Proaktywnie szukaj okazji do abstrakcji” (lessons.md:61) dotyczy dokładnie tego; F1 pokazuje, że poprawka nawigacji musi trafić w dwa miejsca, a S-59 doda trzecią kopię.
- **Fix A**: Wydzielić teraz `usePanelSteps`/`usePanelClose` i wspólny fragment kroków paska (osobny commit refactor).
  - Strength: Jedna kopia przed S-59; F1 naprawiany raz.
  - Tradeoff: Refaktor przetestowanego kodu tuż przed merge'em; ponowne E2E i wzorce.
  - Confidence: MED — kopie są bliskie, ale różnią się nazwami i stanami.
  - Blind spot: Nie sprawdzono, czy S-59 w ogóle użyje panelu z krokami.
- **Fix B ⭐ Recommended**: Zapisać jako follow-up i wydzielić composable na początku S-59 (lub osobną zmianą przed nią).
  - Strength: Nie ryzykuje gotowego, zweryfikowanego PR; abstrakcja powstaje, gdy znany jest trzeci użytkownik.
  - Tradeoff: Do tego czasu poprawki nawigacji w dwóch miejscach.
  - Confidence: HIGH — lekcja każe proponować, nie przebudowywać bez zgody.
  - Blind spot: Follow-up może zostać pominięty przy planowaniu S-59.
- **Decision**: FIXED via Fix A — `src/panelSteps.ts` (`useListSteps` w `FeedView`/`TargetsView`, `usePanelSteps` i `usePanelClose` w `PostPanel`/`TargetPanel`, typy `StepDirection`/`PanelPosition`) i `components/PanelSteps.vue` (kroki obu pasków, ten sam DOM); `REPOSITORY_GUIDELINES.md` zaktualizowane; `npm test` (1771), `npm run build`, `npm run e2e` (142) zielone; wzorce wizualne zielone w CI (899563cf). Pierwsza wersja `useListSteps` czytała stronę przed `ready()` i przed sprawdzeniem przejścia, co po nieudanym wczytaniu dawało nieobsłużony błąd w `FeedView.test.ts` (Vitest w CI czerwony); poprawione w następnym commicie.

### F6 — Długość klucza liczona w jednostkach UTF-16, nie w punktach kodowych

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java:125 (i `card()` w dev/mock-api.js)
- **Detail**: `normalized.length() > MAX_QUERY_LENGTH` liczy jednostki UTF-16, a kotwica ma 1–100 punktów kodowych (`agents/assessor/CLAUDE.md`: „never `String.length()`”). Kotwica z ≥51 znakami spoza BMP albo z `İ` (lower-case daje 2 znaki) jest wierszem katalogu, ale jej karta to 400. Bardzo rzadkie w danych inwestycyjnych.
- **Fix**: Liczyć `codePointCount` i dać luźny limit (np. 4×) dla surowego `key`, zamiast ostrego limitu na kluczu po normalizacji; to samo w atrapie.
- **Decision**: FIXED — surowy `key` ograniczony luźno przez `TargetCatalog.MAX_KEY_LENGTH` (400 jednostek UTF-16), po normalizacji odrzucany tylko pusty; limit w `rules.json` (`targetKeyMaxLength`), `SpaRulesTest`, `TARGET_KEY_MAX_LENGTH` w `src/api/targets.ts`, atrapa i `mockApi.test.ts`; `TargetCardApiIT` sprawdza klucz 100 punktów kodowych spoza BMP (200 jednostek) jako kartę; dokumenty zaktualizowane. `SpaRulesTest` i `npm test` zielone; `TargetCardApiIT` do uruchomienia (Docker nie działał lokalnie).

### F7 — Adres z nieznormalizowanym kluczem nie zaznacza wiersza ani pozycji

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/TargetsView.vue (`openKey`, `position`, rejestr wierszy)
- **Detail**: `/targets/ORLEN` lub `/targets/%23orlen` wczytuje właściwą kartę (API normalizuje i zwraca `key: "orlen"`), ale katalog porównuje surowy parametr z `item.key`: wiersz nie jest zaznaczony, brak „N z M”, kroki wyłączone, a zamknięcie daje fokus na nagłówek. Dotyczy tylko ręcznie wpisanych lub zewnętrznych odnośników.
- **Fix**: Po wczytaniu karty, gdy `card.key` ≠ parametr trasy, `router.replace` na adres z `card.key`.
- **Decision**: FIXED — `TargetPanel.canonicalize`: po wczytaniu karty adres z kluczem innym niż `card.key` dostaje `replace` na klucz karty (bez ponownego odczytu karty; obserwator klucza pomija tę zmianę); test w `TargetPanel.test.ts` (czerwony bez poprawki) i E2E „adres karty z kluczem w innej pisowni…”.

### F8 — Drobne odstępstwa i dodatki względem planu

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: TargetController.java:141-152; agents/assessor/contract/ItemType.java:19-25; posts/CardPost.java; posts/TargetCatalogCard.java
- **Detail**: 400 dla złego klucza idzie przez lokalny `@ExceptionHandler(InvalidKeyException)` (plan: „przez istniejący handler”) — ta sama odpowiedź, wzorzec `PostController.InvalidDaysException`. `ItemType.fromValue` (+ `ItemTypeTest` dla PIT) dodane w pakiecie kontraktu oceny dla mapowania `CARD_POSTS`. `CardPost` i `TargetCatalogCard` to rekordy najwyższego poziomu bez logiki (jak `TargetCatalogPage`), więc brak ich w globie PIT nic nie kosztuje. Wszystkie uzasadnione.
- **Fix**: Bez zmiany kodu; przyjąć jako uzasadnione dodatki.
- **Decision**: ACCEPTED — uzasadnione dodatki i zgodny z repozytorium wzorzec handlera; bez zmiany kodu.
