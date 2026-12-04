<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-53 — podświetlone cytaty w panelu posta i przejście do sąsiednich postów

- **Plan**: context/changes/reader-quote-highlighting/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-12-03
- **Verdict**: APPROVED
- **Triage**: 2026-12-04 — F1, F2, F3, F4, F5, F6 fixed or verified; F7 deferred to `/10x-archive`. After the fixes: Vitest 1448, build, E2E 97, `visual:docker` 114 (no baseline changed) green.
- **Findings**: 0 critical, 2 warnings, 5 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | WARNING |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | PASS |
| Success Criteria | PASS |

Kryteria automatyczne sprawdzone 2026-12-03 na `ea9834e`:
- lokalnie: Vitest 1442/1442, `npm run build`, E2E 97/97, `design-check app` OK;
- grep: jedno `const WHITE_SPACE =` (w `src/whitespace.ts`), `v-html` tylko w `IconSprite.vue`;
- CI PR #205 zielone na tym samym SHA, z krokiem „Run visual tests” w `web-e2e`;
- link do galerii jest w opisie PR i w komentarzu w #185.

Wiersz Manual 3.7 (akceptacja zrzutów przez właściciela) czeka, zgodnie z planem.

## Findings

### F1 — Krok przez granicę strony wybiera post po pozycji, nie względem posta startowego

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/FeedView.vue:151-160 (`completeCrossing`), szczur-radar-web/src/views/PostPanel.vue:87-116 (`pendingStep`)
- **Detail**:
  - `completeCrossing` bierze `items[0]` (albo `items.at(-1)`) nowo wczytanej strony. Nie sprawdza, gdzie na niej jest post, od którego ruszył krok.
  - Lista ma sortowanie `published_at DESC` i stronicowanie offsetem. Gdy między wczytaniem bieżącej i sąsiedniej strony przybędą posty (nocny przebieg o 00:30, karta otwarta przez noc, admin uzupełniający „Dni bez danych”), wynik zależy od liczby nowych postów k:
    - **k = 1:** `items[0]` następnej strony to ten sam post X. `router.replace` na identyczny adres nic nie robi, więc `PostPanel.open()` się nie wykonuje. Skutki:
      - fokus, który zajęty (wyłączony) przycisk oddał do `body`, nie wraca;
      - nic nie jest ogłaszane;
      - `pendingStep` zostaje `'next'`, więc następne, niezwiązane otwarcie posta w tym panelu dostanie fokus i komunikat kroku.
    - **k ≥ 2:** „Następny post” cofa się na post sprzed X.
    - **„Poprzedni post”:** przeskakuje k postów.
  - Pager ma tę samą nieświeżość offsetu. Przy „następnym poście” użytkownik oczekuje jednak sąsiada.
- **Fix A ⭐ Recommended**: kotwica na id. Po wczytaniu strony `completeCrossing` szuka `step.id` w jej `items`:
  - jeśli jest i ma sąsiada w kierunku kroku, wybiera tego sąsiada;
  - jeśli jest ostatni (pierwszy), zostaje na nim i oddaje fokus przyciskowi;
  - jeśli go nie ma, bierze pierwszy (ostatni) post jak dziś.

  Do tego test w `FeedView.test.ts`, w którym strona 2 z atrapy zaczyna się od posta startowego.
  - Strength: usuwa wszystkie trzy objawy, a dla danych bez zmian zachowanie jest takie jak dziś.
  - Tradeoff: kilka linii logiki i jeden nowy test; przypadek „ostatni na nowej stronie” wymaga, żeby panel dostał sygnał bez zmiany id (fokus na przycisk).
  - Confidence: MED — ścieżka przeanalizowana w kodzie, ale nieodtworzona w przeglądarce (atrapa nie dodaje postów w trakcie).
  - Blind spot: zachowanie przy k większym niż strona (post startowy wypada z sąsiedniej strony).
- **Fix B**: minimalnie. Gdy `target.id === step.id`, weź następny (poprzedni) element. Dodatkowo `PostPanel` czyści `pendingStep` i oddaje fokus przyciskowi, gdy `stepping` wraca do `null` bez zmiany id.
  - Strength: naprawia zawieszony fokus i `pendingStep` (objaw k = 1) najmniejszą zmianą.
  - Tradeoff: k ≥ 2 nadal trafia w zły post.
  - Confidence: HIGH — wąska, łatwa do przetestowania zmiana.
  - Blind spot: None significant.
- **Decision**: FIXED via Fix A — `completeCrossing` steps from the starting post when it is on the new page (else first/last as before) and ends `stepping` only after the address moved; `failCrossing` ends it after the address is back. `PostPanel` defers a step's focus until `stepping` ends (`arrivedStep`), handles a step that stayed on the post, and gives an error's focus back at the step's end. Tests: 2 in `FeedView.test.ts`, 3 in `PostPanel.test.ts` (both fixes broken once by hand → red). Vitest 1447, build, E2E 97 green; visual left to CI.

### F2 — Dziesięć niezwiązanych grup wzorców F-06 zmienionych poza planem

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Scope Discipline
- **Location**: szczur-radar-web/visual/__screenshots__/{light,dark}-375/kitchen-sink-{czesci-panelu-admina,marka,naglowek-strony,pasek-aplikacji,tabela}.png, state-{czesci-panelu-admina-focus,czesci-panelu-admina-hover,nawigacja-focus,nawigacja-hover,tabela-wiersz-hover}.png
- **Detail**:
  - Plan przewidział zmianę tylko `view-post` i „Panel boczny”.
  - Sekcje kitchen sinku leżące niżej zmieniły się o kilka do kilkuset bajtów. Prawdopodobna przyczyna: subpikselowe przesunięcie pod wyższą sekcją „Panel boczny”.
  - Opis PR #205 wymienia te grupy i powód, zgodnie z regułą repo.
- **Fix**: przejrzeć diffy obrazów w „Files changed” PR #205 (właściciel, razem z 3.7) i potwierdzić, że nic widocznego się nie zmieniło.
- **Decision**: FIXED (verified) — all 20 baselines compared old vs new pixel by pixel (same size; 0.2–8% pixels differ, only on anti-aliased edges) and side by side with a diff map (`kitchen-sink-tabela`, `kitchen-sink-pasek-aplikacji`, light-375): identical content and layout, a sub-pixel vertical shift under the taller "Panel boczny". No change needed.

### F3 — `pendingStep` w panelu żyje dłużej niż krok, który go ustawił

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/PostPanel.vue:112-116
- **Detail**:
  - `pendingStep` jest ustawiany przed `emit('step')`, a czyści go tylko następne `open()` albo `stepError`.
  - Gdy `FeedView.step()` zignoruje krok (strażnik, przerwana lub zduplikowana nawigacja), następne zwykłe otwarcie posta zachowa się jak krok: fokus na przycisku i komunikat.
  - Dziś do tego dochodzi tylko w scenariuszu z F1 (k = 1), bo `off()` paska i strażniki `FeedView` czytają te same wartości.
- **Fix**: rozwiązać razem z F1 (Fix A lub B czyści `pendingStep`, gdy `stepping` wraca do `null` bez nowego id).
- **Decision**: FIXED via F1 — a crossing step that stays on its post now clears `pendingStep` when `stepping` ends; the remaining case (an in-page step FeedView ignores) is unreachable while the bar's `off()` and FeedView's guards read the same values. No further change.

### F4 — Zamiar kroku przez granicę nie sprawdza filtra

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/views/FeedView.vue:118-120 (`crossingCurrent`)
- **Detail**:
  - Plan („Critical Implementation Details”, pkt 3) wymienia zmianę filtra wśród nawigacji unieważniających zamiar.
  - `crossingCurrent` porównuje tylko id posta i stronę.
  - Nieosiągalne z UI: `#app` jest `inert` pod panelem. Do takiego stanu prowadzi tylko ręczna edycja adresu w trakcie kroku.
- **Fix**: zapamiętać w `crossing` filtr (np. `feedFilter` z adresu) i porównywać go w `crossingCurrent`, albo dopisać do planu, że filtr jest nieosiągalny w trakcie kroku.
- **Decision**: FIXED — `crossing` keeps the address's filter and `crossingCurrent` compares it (`sameFilter`); test in `FeedView.test.ts` (same post and page, another filter: the step is dropped), red without the fix.

### F5 — Licznik „N z M” bez podmiotu dla czytnika ekranu

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/PostPanelBar.vue:69
- **Detail**:
  - Licznik to goły tekst „4 z 128”, więc czytnik przechodzący po pasku słyszy liczby bez kontekstu.
  - Komunikat po kroku mówi „Post N z M: …”, więc kontekst jest tylko po kroku.
  - Zgodne z prototypem i projektem (`ui-design.md:466`).
- **Fix**: dodać wizualnie ukryte „Post ” przed liczbą (bez zmiany wyglądu ani wzorców).
- **Decision**: FIXED — visually hidden "Post " before the count in `PostPanelBar` (the bar reads "Post 4 z 128"); the count's exact-text locators updated (13 in `e2e/post.spec.ts`, `visual/targets.ts`, `PostPanel.test.ts`). Vitest 1448, E2E 97 green.

### F6 — Komentarz `rangeAt` obiecuje całą parę surogatów

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/quoteRanges.ts:52-58
- **Detail**:
  - Komentarz mówi, że koniec zakresu „bierze całą parę surogatów”. To prawda tylko wtedy, gdy cytat zawiera całą parę.
  - Cytat kończący się samotnym górnym surogatem dzieli parę granicą `mark`. Sprawdzone: treść `'abc 😀 def'` i cytat `'abc \ud83d'` dają odcinki `['abc \ud83d', '\ude00 def']`.
  - Bez praktycznego wpływu: D6 w Javie przyjąłby to samo, a samotny surogat raczej nie przejdzie przez jsonb.
- **Fix**: poprawić komentarz.
- **Decision**: FIXED — `rangeAt`'s comment now says a quote holding the whole pair marks it whole and one with a lone surrogate splits the pair at the mark's edge, as D6 accepts. No behaviour change.

### F7 — Niezacommitowana zmiana `context/foundation/roadmap.md`

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Scope Discipline
- **Location**: context/foundation/roadmap.md:130,333
- **Detail**:
  - W drzewie roboczym S-53 ma status `proposed → in-progress` i nową datę `updated`, ale nie ma tego w gałęzi.
  - Bez commitu zmiana nie trafi do PR. Przy `/10x-archive` status i tak zmieni się na `done`.
- **Fix**: dołączyć do commitu `/10x-archive` (status `done`) albo zacommitować teraz; pamiętać o `tools/render_roadmap_svg.py`, jeśli dane roadmapy w SVG obejmują status.
- **Decision**: DEFERRED to `/10x-archive` — the archive commit sets S-53 to `done` in `roadmap.md` and in `tools/render_roadmap_svg.py` (still `proposed` at line 242) and regenerates `docs/visuals/roadmap.svg`; the working-tree `in-progress` edit is left uncommitted until then.
