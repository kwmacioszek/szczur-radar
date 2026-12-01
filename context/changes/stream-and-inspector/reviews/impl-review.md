<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Lista postów z oceną w panelu bocznym (S-51)

- **Plan**: context/changes/stream-and-inspector/plan.md
- **Scope**: Full plan (fazy 1–3 w pełni `[x]`; faza 4 z automatycznymi `[x]`, otwarty tylko wiersz Manual 4.6 — akceptacja galerii przez właściciela)
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-11-24
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 3 warnings, 7 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | WARNING |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | WARNING |

## Kryteria automatyczne (uruchomione 2026-11-24 na 3c62dd7)

| Polecenie | Wynik |
|---|---|
| `npm test` | ✅ 47 plików, 1274 testy |
| `npm run build` | ✅ |
| `npm run e2e` | ✅ 65 passed |
| `npm run visual:docker` | ✅ 100 passed, 44 skipped |
| `node tools/design-check/design-check.mjs app` | ✅ 73 pary |
| `! grep -rn "PostDetailView\|reportFeedLoaded" …` | ✅ brak odwołań |
| `gh pr checks` (PR #204, run 45489725611) | ⚠️ `backend (Maven verify)` czerwony: `wget: Failed to fetch …apache-maven-3.9.16-bin.zip` (awaria sieci runnera, nie zmiany); `mutation` w toku; reszta zielona. Poprzednie runy gałęzi zielone. |

## Findings

### F1 — Pułapka fokusu przecieka po zwinięciu „Surowe dane”

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/SidePanel.vue:31-56 (z PostInspector.vue:133-143)
- **Detail**: `tabbables()` zwraca wszystkie dopasowania `querySelectorAll(TABBABLE)`, także niewidoczne. Obszar surowych danych jest ukrywany przez `v-show` (display:none), a po wczytaniu zawiera `<pre tabindex="0">`, po błędzie przycisk „Spróbuj ponownie”. Po rozwinięciu i zwinięciu „Surowe dane” `last` to ukryty element, a widoczny ostatni to przycisk „Surowe dane”. Tab na nim nie spełnia `active === last`, więc działa domyślny Tab przeglądarki; dialog jest ostatni w `body`, a `#app` jest `inert`, więc fokus wychodzi z dokumentu (do chrome przeglądarki). Test E2E „Tab z ostatniego elementu…” (`post.spec.ts:100`) sprawdza tylko stan bez otwierania surowych danych.
- **Fix**: Filtrować `tabbables()` do elementów rysowanych (`el.getClientRects().length > 0`) i dopisać ten scenariusz do testu Vitest `SidePanel`/E2E (rozwiń → zwiń → Tab wraca na „Zamknij post”).
- **Decision**: FIXED (Fix now; wariant `getComputedStyle(…).display === 'none'` na przodkach w panelu zamiast `getClientRects`, bo jsdom nie liczy układu). `SidePanel.vue` `rendered()`, nowy test Vitest „wraps Tab at the last drawn control…”, test E2E „Tab z ostatniego…” rozszerzony o rozwiń/zwiń/Tab. Złamanie (`&& false` w `rendered`) czerwieni oba (E2E `post.spec.ts:122`).

### F2 — Pięć nowych testów E2E panelu bez udokumentowanego złamania

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Success Criteria
- **Location**: context/changes/stream-and-inspector/evidence/e2e-breaks.md:18-30
- **Detail**: Kryterium 2.6 („Każdy nowy test E2E panelu jest czerwony na swoim złamaniu”) jest odhaczone, a opis PR #204 twierdzi to samo dla wszystkich testów. Sekcja „Faza 2” ma 5 złamań, które czerwienią 6 z 11 nowych testów `post.spec.ts`. Bez złamania zostały: „Tab z ostatniego elementu panelu wraca na pierwszy…”, „„Surowe dane” rozwijają JSON…”, „surowe dane w trakcie wczytywania…”, „błąd surowych danych…”, „nieznany id posta…”. F1 pokazuje, że właśnie pułapka fokusu ma realną lukę.
- **Fix A ⭐ Recommended**: Dopisać po jednym złamaniu na brakujący test (np. SidePanel bez obsługi Tab, `missing` traktowane jak `failed`, `pre` bez `role="region"`, `/raw` od razu `loaded`) i wyniki do `e2e-breaks.md`
  - Strength: Domyka kryterium 2.6 zgodnie z planem i prawdą w opisie PR; tani (5 przebiegów `npx playwright test e2e/post.spec.ts -g`).
  - Tradeoff: Kilkanaście minut pracy agenta; jeśli któryś test okaże się zielony na złamaniu, trzeba go wzmocnić.
  - Confidence: HIGH — fazy 1 i 3 zrobiono tą samą procedurą.
  - Blind spot: Nie sprawdzono, czy któryś z 5 testów faktycznie nie łapie swojego złamania.
- **Fix B**: Poprawić tylko tekst (kryterium i opis PR: „złamania dla testów X, Y; pozostałe bez dowodu”)
  - Strength: Zero kodu, uczciwy stan.
  - Tradeoff: Zostawia testy bez dowodu, że coś pilnują — sprzeczne z zasadą repo.
  - Confidence: MED — zależy, czy właściciel akceptuje lukę.
  - Blind spot: None significant.
- **Decision**: FIXED (Fix A). Pięć złamań (Tab po F1, `pre` bez `role`, brak szkieletu, brak `ErrorState`, 404 jako błąd) — każde czerwieni swój test; wyniki w `evidence/e2e-breaks.md`, sekcja „Uzupełnienie po przeglądzie implementacji”.

### F3 — Selektor CSS w teście E2E

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/e2e/post.spec.ts:47
- **Detail**: `await expect(page.locator('#app')).toHaveAttribute('inert', '')` — zasady E2E w REPOSITORY_GUIDELINES.md zabraniają selektorów CSS, a wyjątek wymaga komentarza z powodem. Złamanie „brak inert” w `e2e-breaks.md` opiera się właśnie na tej asercji.
- **Fix**: Sprawdzać skutek po roli (np. wiersz listy / przycisk „Filtry” w `main` nie przyjmuje fokusu ani kliknięcia, `getByRole('main')` poza drzewem dostępności); samą obecność atrybutu zostawić w `SidePanel.test.ts`.
- **Decision**: FIXED (Fix now). `post.spec.ts:47-50`: `row.focus()` → wiersz nie ma fokusu, fokus zostaje na nagłówku dialogu. Złamanie „brak inert” powtórzone: czerwone na `post.spec.ts:49`.

### F4 — Stany ładowania/błędu/404 panelu nie dają fokusu nagłówkowi stanu

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/views/PostPanel.vue:96-103
- **Detail**: Plan: „po otwarciu na nagłówek posta w panelu (albo stanu)”. Przy pierwszym wczytaniu `if (!retry) return` pomija fokus, a nagłówki `ErrorState`/`EmptyState` nie mają `tabindex`, więc fokus zostaje na samym dialogu. Czytnik i tak ogłasza nazwę dialogu (nagłówek stanu przez `aria-labelledby`), więc szkoda jest mała.
- **Fix**: Dopisać w planie, że w stanach bez posta fokus jest na dialogu nazwanym nagłówkiem stanu (zachowanie jest rozsądne), albo wywołać `panel.focus()` także przy pierwszym błędzie/404.
- **Decision**: FIXED (Fix now: addendum w `plan.md`, faza 2, punkt 3 „Fokus”; kod bez zmian).

### F5 — `PostPanelBar` spoza planu; plan nieaktualny

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/components/PostPanelBar.vue; src/components/PostInspector.vue:16-23
- **Detail**: Plan kładł pasek („Zamknij post”, metadane) i zdarzenie `close` w `PostInspector` przez slot `bar`. Implementacja wydzieliła `PostPanelBar`, który `PostPanel` rysuje także w stanach ładowania/błędu/404 (test `post.spec.ts:181` na tym polega), a `PostInspector` nie ma `close` ani paska. Podział jest lepszy niż w planie i opisany w REPOSITORY_GUIDELINES.md:56, jest w katalogu i w `CLEANED`; brakuje tylko własnego testu jednostkowego (pokrycie pośrednie w `PostPanel.test.ts:109,124`) i aktualizacji planu.
- **Fix**: Dopisać w planie (faza 2, punkt 2) addendum o `PostPanelBar`.
- **Decision**: FIXED (Fix now: addendum w `plan.md`, faza 2, punkt 2 „Pasek”).

### F6 — Podwójne zamknięcie może cofnąć historię o dwa wpisy

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/PostPanel.vue:116-127
- **Detail**: `close()` woła `router.back()` bez blokady. Panel zostaje zamontowany, dopóki nawigacja (z asynchronicznym strażnikiem) się nie zakończy, więc podwójny klik „Zamknij post”, Esc + klik w przyciemnienie albo przytrzymany Esc mogą wywołać `back()` dwa razy i wyjść z listy (np. na `/admin`, `/login` albo poza aplikację). Nie potwierdzone w przeglądarce.
- **Fix**: Flaga `closing` w `PostPanel`, która ignoruje kolejne `close` do odmontowania.
- **Decision**: FIXED (Fix now). Flaga `closing` zerowana przez `router.afterEach` (także po przerwanej nawigacji), zdejmowana przy odmontowaniu; test Vitest „goes back once while its close is under way…” czerwony na złamaniu (`closing && false`).

### F7 — `/api/freshness` czytane przy każdym otwarciu i zamknięciu panelu

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/AppShell.vue:103-106
- **Detail**: Dzwonek pomija nawigację w ekranie postów (`withinPostsScreen`, NotificationBell.vue:82), a `AppShell` nie: `router.afterEach` → `refreshFreshness()` (z limitem 60 s). Plan („Performance Considerations”) mówi tylko o dzwonku, ale ta sama logika dotyczy daty danych; data w pasku może zmienić się pod panelem.
- **Fix**: Użyć `withinPostsScreen(to, from)` także w `AppShell` (i dopisać przypadek w `AppShell.test.ts`).
- **Decision**: FIXED (Fix now). `AppShell.vue` pomija odczyt przy `withinPostsScreen`; nowy test „does not read it again when a post opens and closes over the list…” (czerwony na złamaniu), testy daty przeszły na zmianę strony `/admin`; opis w `screens.ts` i REPOSITORY_GUIDELINES.md (AppShell).

### F8 — Przypadki brzegowe panelu nad listą

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/FeedView.vue:178-180, 254, 320; src/components/SidePanel.vue:60-90; src/components/FeedFilter.vue:87-90, 182
- **Detail**: (a) Klik wiersza strony 0 w trakcie wczytywania strony 1 otwiera `/posts/<id>?page=1`; po wczytaniu lista pod panelem zmienia stronę i przewija się na górę, a fokus po zamknięciu idzie na nagłówek. (b) „Wstecz/dalej” na `/posts/:id` przy otwartym panelu filtrów: panel filtrów (`--z-overlay`) rysuje się nad przyciemnieniem, a jeden Esc zamyka oba i próbuje oddać fokus przyciskowi pod `inert`. (c) `inert`/`overflow` są globalne bez licznika — drugi panel w S-58 odblokowałby stronę po zamknięciu wewnętrznego. Żaden z tych przypadków nie psuje danych.
- **Fix**: Odłożyć: (a)/(b) jako uwagi do S-53, (c) jako warunek wstępny S-58 (licznik otwartych paneli w `SidePanel`).
- **Decision**: FIXED (a, b) + DEFERRED (c). (a) `FeedView.load()` nie przewija i nie bierze fokusu, gdy nad listą jest otwarty post (`panelOpen()`); (b) `FeedFilter.dismiss()` wołane przez `FeedView` przy otwarciu posta. Testy Vitest w `FeedView.test.ts` (3) i `FeedFilter.test.ts` (1), czerwone na złamaniach. (c) w `follow-ups/review-fixes.md` jako warunek wstępny S-58.

### F9 — Drobne pozostałości

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/components/StanceText.vue:14-15; src/components/PostRow.vue:31; REPOSITORY_GUIDELINES.md:56; src/views/FeedView.vue:69
- **Detail**: `StanceText` ma martwą opcję `tag: 'dd'` i komentarz „(PostCard)” — `PostCard` usunięto, `dd` używa tylko jego test. `PostRow` tnie wyciąg `text.slice(0, 200)` po jednostkach UTF-16, więc może rozciąć emoji (�). Wpis `AppBar` w REPOSITORY_GUIDELINES.md wciąż mówi „leading home, the navigation "Główna"” (nieaktualne już na main, ale akapit edytowany w tej gałęzi). „Dziś”/„Wczoraj” liczone w `computed` od `Date.now()` nie odświeżają się po północy w otwartej karcie.
- **Fix**: Usunąć opcję `dd` (lub poprawić komentarz), ciąć po `Array.from(text)`, poprawić wpis `AppBar` („the brand leading to the list, the navigation "Posty"”); północ zostawić.
- **Decision**: FIXED (Fix now). `StanceText` bez propa `tag` (zawsze `span`), test uproszczony; `PostRow` tnie po znakach (`Array.from`), nowy test emoji czerwony na `split("")`; wpis `AppBar` w REPOSITORY_GUIDELINES.md poprawiony. „Dziś” po północy zostawione świadomie.

### F10 — Bieżący run CI na PR czerwony przez awarię pobierania Mavena

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: PR #204, run 45489725611, job `backend (Maven verify)`
- **Detail**: 4.4 odhaczono na wcześniejszym zielonym runie. Run na 3c62dd7 ma czerwony backend po 20 s: `wget: Failed to fetch https://repo.maven.apache.org/…/apache-maven-3.9.16-bin.zip` — chwilowa awaria sieci runnera; gałąź nie zmienia `szczur-radar-api/`. Railway's Wait for CI ocenia cały workflow, więc przed merge'em run musi być zielony.
- **Fix**: `gh run rerun 45489725611 --failed` i potwierdzić zielone `gh pr checks` przed przekazaniem merge'a.
- **Decision**: FIXED (inaczej): zamiast ponowienia starego runu commit i push poprawek z triage uruchamiają nowy run CI; przed commitem lokalnie zielone `npm test` (1282), `build`, `e2e` (65), `visual:docker` (100 passed).

## Triage

| Wynik | Ustalenia |
|---|---|
| Fixed | F1, F2 (Fix A), F3, F4 (addendum planu), F5 (addendum planu), F6, F7, F9, F10 |
| Fixed + deferred | F8: (a), (b) naprawione; (c) w `follow-ups/review-fixes.md` (warunek wstępny S-58) |
