<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Odchudzenie zasad repozytorium

- **Plan**: context/changes/slim-repository-guidelines/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3, 4
- **Date**: 2026-12-19
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 2 warnings, 4 observations

Przejrzany commit: `f9584591` (head PR #226, gałąź równa `origin/main` + 5 commitów). Wszystkie wiersze Automated przechodzą, a CI na `f9584591` jest zielone. Wiersze Manual 1.6, 2.6, 3.8 i 4.6 czekają: to decyzje właściciela, więc ich status jest poprawny. Przegląd objął fazy 1–4 jawnie, choć każda ma oczekujący wiersz Manual.

Obietnica planu „żadna zasada nie ginie” nie trzyma się w dwóch miejscach (F1, F2). Obie luki przeszły bramki, bo te sprawdzają słowo kluczowe, a nie sens zasady (F6).

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | FAIL |
| Scope Discipline | WARNING |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

## Success criteria

| Kryterium | Wynik w przeglądzie |
| --- | --- |
| 1.1 gałąź, PR szkicowy z `Refs #` | PR #226 szkic, `feature/slim-repository-guidelines`, `Refs #225`; `HEAD..origin/main` pusty |
| 1.2–1.5 dowody fazy 1 | pliki są; karta „przed” ma 5 werdyktów |
| 2.1 pliki w katalogach 120–250 słów | 11 plików, od 200 do 249 słów |
| 2.4 plik główny bez zmian w fazie 2 | `git diff --quiet af970483 75f27d72` → bez zmian |
| 2.5, 4.5 testy i CI | CI na `f9584591`: wszystkie 13 kontroli `pass` |
| 3.1, 4.2 `wc -w REPOSITORY_GUIDELINES.md` | 397 (limit 400) |
| 3.3 ścieżki z mapy katalogów | wszystkie istnieją |
| 3.4 brak bloków kodu i historii | `0` i `0` |
| 3.5 `CLAUDE.md`, `AGENTS.md` | po 1 niepustej linii |
| 3.6 odwołania | zostały `.editorconfig:49`, `sources/CLAUDE.md:6`, `szczur-radar-web/CLAUDE.md:3`; wszystkie prawdziwe |
| 4.1 karta po zmianie | żaden werdykt gorszy, kontrola 5 OK |
| 4.3 zadanie porównawcze | mediana 10 przed i 10 po |
| 4.4 ładowanie plików w katalogach | obie odpowiedzi przytaczają zasadę |
| 1.6, 2.6, 3.8, 4.6 Manual | czekają na właściciela |

## Findings

### F1 — Zakaz pushu na gałąź PR w trakcie przebiegu zniknął z twardych zasad

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Plan Adherence
- **Location**: REPOSITORY_GUIDELINES.md:14
- **Detail**: Stara linia 73 brzmiała: „never merge to `main` (or push to a PR branch under test) while a run is `RUNNING`”. `mapping.md:478` (wiersz 73.2) ma klasę `hard` i cel `REPOSITORY_GUIDELINES.md`. Nowa linia 14 mówi tylko „No merge while a pipeline run is `RUNNING`…”, a połowa o pushu nie ma miejsca w żadnym pliku zasad. Zostaje tylko w `deploy-plan.md:194,1662`, którego agent nie ładuje jako zasad. Push to czynność agenta, a plan klasyfikuje zasady czynności jako `hard`, więc tę agent złamie najłatwiej. Kontrola 3.2 przeszła, bo słowo kluczowe `RUNNING` jest w pliku. Plik ma 397 słów przy limicie 400, więc poprawka wymaga cięcia w innym miejscu.
- **Fix**: Przepisać linię 14 na „Only a human merges to `main`: get CI and the PR env green, then hand over; never `gh pr merge` or push to `main`. No merge, nor push to a PR branch under test, while a pipeline run is `RUNNING`; no merge 00:30–01:30 UTC.” Usunięcie „(production)” odda słowa, a `wc -w` sprawdzi wynik ≤ 400.
  - Strength: Zasada wraca do pliku, który ładuje się zawsze, czyli tam, gdzie mapowanie ją kierowało.
  - Tradeoff: Plik zostaje tuż pod limitem 400 słów, więc każda następna twarda zasada wymusi cięcie.
  - Confidence: HIGH — stare brzmienie i wiersz mapowania są jednoznaczne.
  - Blind spot: Nie sprawdzono, czy zadanie porównawcze zmieniłoby wynik; to jedno zdanie, a lista kontrolna go nie obejmuje.
- **Decision**: FIXED — linia 14: „While a pipeline run is `RUNNING`: no merge, no push to its PR branch; no merge 00:30–01:30 UTC.”, bez „(production)” i „the”; `wc -w` = 399.

### F2 — Zasada „`/internal` poza proxy Caddy” nie ma pliku zasad

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/Caddyfile:29
- **Detail**: Plan („Current State Analysis”) wymienia „`/internal` poza proxy Caddy” wśród krytycznych zasad bez testu. `mapping.md:261` (wiersz 42.2) daje jej klasę `fact` z celem `Caddyfile:29` i słowem `handle /api/*`. Caddyfile nie mówi jednak, że proxy ma się ograniczać do `/api/*`: komentarz w liniach 22–28 opisuje tylko ponawianie. Fakt jest tylko w `szczur-radar-api/README.md:119`. Agent, który edytuje Caddyfile, ładuje `szczur-radar-web/CLAUDE.md`, a ten tej zasady nie ma, więc mógłby rozszerzyć proxy na `/internal/*` albo `/*` bez ostrzeżenia. Trasy nadal chroni token crona, więc ginie warstwa obrony, a nie dostęp.
- **Fix A ⭐ Recommended**: Dodać w Caddyfile nad `handle /api/*` komentarz: „Proxy only `/api/*`: `/internal/**` (cron token) must stay reachable only on Railway's private network.”
  - Strength: Zasada stoi tam, gdzie się ją łamie, i mapowanie (`Caddyfile:29`) staje się prawdziwe bez nowych słów w plikach `CLAUDE.md`.
  - Tradeoff: Plan mówi „nie zmieniamy kodu ani testów poza Javadokiem”. Komentarz w konfiguracji to drobne odstępstwo, które trzeba odnotować w planie.
  - Confidence: HIGH — Caddyfile i tak leży w `szczur-radar-web/**`, który ta zmiana już przebudowuje.
  - Blind spot: Nie sprawdzono, czy `container smoke test` porównuje Caddyfile z czymkolwiek (komentarz nie powinien mieć wpływu).
- **Fix B**: Dopisać zdanie do `szczur-radar-web/CLAUDE.md`, który ma 241 słów, czyli 9 słów zapasu.
  - Strength: Zostaje w plikach zasad, bez zmiany konfiguracji.
  - Tradeoff: Wymaga cięcia, żeby zmieścić się w 250 słowach, i ładuje się przy każdej pracy w SPA, nie tylko przy Caddyfile.
  - Confidence: MED — zmieści się tylko po skróceniu innego zdania.
  - Blind spot: Nie sprawdzono, które zdanie w tym pliku da się skrócić.
- **Decision**: FIXED (Fix A) — komentarz nad `handle /api/*` w `szczur-radar-web/Caddyfile`; poprawność składni sprawdzi `web container smoke test` w CI (lokalnie brak `caddy`).

### F3 — Szczegóły workflow z linii 15 skrócone bez śladu w mapowaniu

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: REPOSITORY_GUIDELINES.md:15
- **Detail**: Wiersze 91.1, 92.1, 93.1 i 98.1 (`hard`) straciły w nowym pliku:
  - termin założenia issue (początek fazy 1 `/10x-implement`, przed pierwszym commitem kodu);
  - tytuł issue dla zmiany spoza roadmapy (`<change-id>: …`);
  - zakaz gałęzi od lokalnego `main` albo od gałęzi innej zmiany;
  - zamknięcie issue krótkim podsumowaniem (merge commit, co sprawdzono).

  „Freshly fetched `origin/main`” pokrywa częściowo tylko zakaz gałęzi. `mapping.md` dalej wskazuje dla tych wierszy cel `REPOSITORY_GUIDELINES.md`, jakby zostały w całości.
- **Fix**: Oznaczyć w `mapping.md` te wiersze jako skrócone świadomie (budżet słów) z listą usuniętych szczegółów, albo przywrócić tytuł issue spoza roadmapy, jeśli właściciel go potrzebuje.
- **Decision**: FIXED — sekcja „Skrócone świadomie” na końcu `mapping.md` (wiersze 91.1, 92.1, 93.1, 98.1).

### F4 — Tytuły pięciu plików web bez opisu

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/CLAUDE.md:1, szczur-radar-web/e2e/CLAUDE.md:1, szczur-radar-web/src/components/CLAUDE.md:1, szczur-radar-web/src/contract/CLAUDE.md:1, szczur-radar-web/visual/CLAUDE.md:1
- **Detail**: Te pliki mają goły tytuł (`# e2e`). Pozostałe pliki, stare i nowe, mają `# <katalog> — <czym jest>` (np. `# szczur-radar-api — Spring Boot backend`). `src/contract/CLAUDE.md` ma 249 słów, więc dłuższy tytuł przekroczy tam 250.
- **Fix**: Ujednolicić tytuły do `# <katalog> — <czym jest>`, a w `src/contract/CLAUDE.md` skrócić jedno zdanie, żeby zostać ≤ 250.
- **Decision**: FIXED — pięć tytułów `# <katalog> — <czym jest>`; w `src/contract/CLAUDE.md` „in the web module” → „here”. Słowa: 244, 235, 204, 249, 249.

### F5 — Drobne odstępstwa od tabeli planu i jeden dopisek

- **Severity**: 💡 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Scope Discipline
- **Location**: szczur-radar-api/README.md (wiersz `pipeline` tabeli „Struktura”), context/foundation/ui-ux-proposals.md:55, szczur-radar-web/CLAUDE.md
- **Detail**:
  - Wiersz `pipeline` w README dostał `NightSummary` i odnośnik do S-34 w `deploy-plan.md`, choć mapowanie (16.3.27) daje mu klasę `history`. Treść jest prawdziwa, bo `pipeline/NightSummary.java` istnieje.
  - `ui-ux-proposals.md:55` wskazuje `szczur-radar-web/CLAUDE.md`, a kitchen sink jest tylko w `src/components/CLAUDE.md`.
  - Tabela fazy 1 kładzie „tylko REST” w `szczur-radar-web/CLAUDE.md`, a zasada jest tylko w Hard Rules pliku głównego. Nic nie ginie.
- **Fix**: Nic nie zmieniać w kodzie. Opcjonalnie dopisać w `ui-ux-proposals.md:55` także `src/components/CLAUDE.md`.
- **Decision**: FIXED — `ui-ux-proposals.md:55` wskazuje też `szczur-radar-web/src/components/CLAUDE.md`; dopisek w README i „tylko REST” w pliku głównym zostają.

### F6 — Bramki mapowania sprawdzają słowo kluczowe, nie sens zasady

- **Severity**: 💡 OBSERVATION
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Plan Adherence
- **Location**: context/changes/slim-repository-guidelines/plan.md:237-238, :309
- **Detail**: Kryteria 2.2, 2.3 i 3.2 uznają zasadę za przeniesioną, gdy jej słowo kluczowe jest w pliku docelowym. F1 przeszedł, bo `RUNNING` zostało, choć część zasady zniknęła. F2 przeszedł, bo `handle /api/*` jest w Caddyfile, choć zasady tam nie ma. Przy przeglądzie ok. 30 wierszy `local`/`enforced` sens się zgadza, więc problem dotyczy metody, nie całej pracy. Ta sama metoda czeka w proponowanej zmianie `slim-pipeline-claude-md`.
- **Fix**: Przed następnym odchudzaniem (`slim-pipeline-claude-md`) dodać do planu krok, w którym podagent bez kontekstu porównuje każde zdanie `hard` i każdą zasadę bez testu ze starym brzmieniem i zgłasza zgubione części. Kandydat na lekcję w `lessons.md`.
  - Strength: Łapie dokładnie te dwie luki, które przeszły bramki.
  - Tradeoff: Jeden dodatkowy przebieg podagenta na zmianę.
  - Confidence: MED — oparte na dwóch przypadkach z tej zmiany.
  - Blind spot: Nie sprawdzono wszystkich ok. 560 wierszy mapowania, tylko ok. 30 i wszystkie `hard`.
- **Decision**: SKIPPED — wpis do `lessons.md` przygotowany, właściciel anulował zapis.
