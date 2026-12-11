# S-56: wyszukiwanie w treści w PR env (kryterium 5.4)

Tylko wyniki pomiarów, bez sekretów. Link aktywacyjny, hasło i ciasteczko sesji były wyłącznie w zmiennych powłoki i w plikach scratchpada, usuniętych po kontroli.

- Data: 2026-12-11
- Środowisko: `szczur-radar-pr-213`, web `https://szczur-radar-web-szczur-radar-pr-213.up.railway.app`
- Sprawdzany commit: `95aafda2` (PR #213). CI run 48764088650: próba 1 czerwona tylko w `backend` po 11 s (`wget` nie pobrał dystrybucji Mavena, awaria sieci, nie test), próba 2 po `gh run rerun --failed` zielona (11 z 11 jobów).
- Wdrożenia:
  - API: `fd414ca0-9bc8-4850-a0ab-ba9fc628e48c` (SUCCESS, commit `40eea687`). Wdrożenie dla `95aafda2` (`7e1a8066-b726-451c-8906-7f55a58360f4`) jest SKIPPED z powodu „No changes to watched files”: `git diff 40eea687 95aafda2 -- szczur-radar-api` jest pusty (p4 zmienił tylko web), więc kod API jest ten sam.
  - Web: Railway pominął wdrożenie `95aafda2` (`c5d9ebfb-cecc-4a26-a060-e84104912c11`, SKIPPED, „CI check suite failed”, bo próba 1 CI była czerwona) i nie wdrożył go po zielonej próbie 2. Web zadziałał więc z **wgrania drzewa commita**: `railway up -s szczur-radar-web -e szczur-radar-pr-213` z `git archive 95aafda2 szczur-radar-web`, wdrożenie `c96e21b5-3383-4fa0-82c7-eb820a59e138` (SUCCESS, `commitHash` pusty, bo to wgranie, nie wdrożenie z GitHuba). Treść jest ta sama co w commicie, ale to nie jest wdrożenie z GitHuba.
- Przeglądarka: Chromium przez `playwright-cli`, sesja z ciasteczka (`state-load`).
- Konto: jednorazowy admin `agent-post-content-search@example.com` założony przez `railway ssh … reset-password` (po pierwszym `create-user`, którego link zgubił się między wywołaniami powłoki), aktywowany przez `/api/auth/activation`, zalogowany przez `/api/auth/login`. Zostaje w bazie PR env i znika razem z nim.

## Krok 2: dane

Świeża baza miała `scopeCounts.all = 0`. Przebieg `POST /api/admin/pipeline-runs` (`from` 2026-12-09, `to` 2026-12-10, oba źródła): id `1cec2387-dc61-4273-b4d1-f913360f3eb9`, status końcowy `partial`, `fetched` 1108, `newPosts` 1108, `assessedOk` 876, `assessedFailed` 232, `dead` 0. Po nim `GET /api/posts?scope=all`: `scopeCounts` `{investment: 675, all: 876}`.

## Kroki 3-5: wyszukiwanie w UI (`/posts?scope=all`, 1280 px)

Wybrane słowo (z treści posta Wykopu): `wygląda`. Drugie słowo tego samego posta: `tegoroczne`.

| Kontrola | Wynik |
| --- | --- |
| Pole „Szukaj w postach”, `wyglada` + Enter | adres `/posts?search=wyglada&scope=all`; status „Pasujące do filtra: 6”; przełącznik „Inwestycyjne 6”, „Wszystkie 6”; znacznik „Usuń filtr: Szukaj: wyglada”; post słowa `wygląda` jest na liście (sprawdzone po jego id w linkach listy i w `GET /api/posts?scope=all&search=wyglada`, total 6) |
| `wyglada tegoroczne` + Enter | adres `/posts?search=wyglada+tegoroczne&scope=all`; „Pasujące do filtra: 1” (1 ≤ 6); ten sam post na liście |
| 11 słów (`a1 b2 … k11`) + Enter | błąd „Wpisz najwyżej 10 słów.” pod polem (`aria-invalid="true"`); adres i lista bez zmian (nadal `search=wyglada+tegoroczne`, 1 post) |
| Słowo bez trafień `zzzqxkv` | adres `?search=zzzqxkv&scope=all`; „Żaden post nie pasuje do filtra.”, „Brak postów dla tych filtrów”, 0 wierszy |
| „Wyczyść filtry” | adres `/posts?scope=all` (zakres zostaje), pole puste, 0 znaczników, „Wszystkie posty: 876”, „Inwestycyjne 675”, „Wszystkie 876” (jak bez filtra) |
| Tab z pola na „Szukaj” | fokus na przycisku „Szukaj”, `:focus-visible` prawda |
| 375 px | `document.documentElement.scrollWidth` 375 przy `clientWidth` 375: bez filtra, po `wyglada` i po 11 słowach |

## Zrzuty (poza repozytorium, w scratchpadzie)

- `/private/tmp/claude-501/s/688912982085/scratchpad/pr-env/01-one-word.png` (słowo `wyglada`, 1280 px, jasny motyw)
- `/private/tmp/claude-501/s/688912982085/scratchpad/pr-env/02-error-11-words.png` (błąd przy 11 słowach)
- `/private/tmp/claude-501/s/688912982085/scratchpad/pr-env/03-empty-list.png` (pusta lista po słowie bez trafień)
- `/private/tmp/claude-501/s/688912982085/scratchpad/pr-env/04-focus-szukaj.png` (fokus na „Szukaj”)

Zrzuty pokazują teksty prawdziwych postów, więc zostają poza repozytorium.
