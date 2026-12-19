# Karta po zmianie: przegląd zasad `REPOSITORY_GUIDELINES.md`

- Data: 2026-12-18
- Commit: `13077e89` (docs(slim-repository-guidelines): Nowy plik główny (p3))
- Narzędzie: skill `10x-rule-review` (`.claude/skills/10x-rule-review/SKILL.md`), 5 kontroli, werdykty OK / WARN / FAIL
- Plik: `REPOSITORY_GUIDELINES.md` (32 linie, 23 niepuste), nieedytowany. Krok 5c nie dał propozycji, więc w 5d nie było pytania; zgodnie z poleceniem wybrano „Nie, pozostaw sugestię tylko w raporcie”.
- Zakres kontroli 4: nadmiarowość samego pliku głównego. Treść usunięta z pliku żyje w zagnieżdżonych `CLAUDE.md`, README narzędzi i `deploy-plan.md`, do których prowadzi mapa `:22`–`:28`; te pliki nie są tu oceniane.

---

# Rule Review — REPOSITORY_GUIDELINES.md

**Overall:** Krótki plik, gęsty od zasad: twarde zasady na górze, potem polecenia bramek, mapa plików z zasadami i zasada przeciw rozrostowi. Bez bloków kodu i bez nadmiarowej treści. Zostaje jedna niejasna fraza przeniesiona z wersji „przed” (`:8` „Flag code that contradicts the PRD”).

## Scorecard

| # | Check | Verdict | Score |
|---|----------------------|---------|-------|
| 1 | Length | OK | 23 niepuste linie |
| 2 | Direct snippets | OK | 0 oznaczonych bloków |
| 3 | Precise language | WARN | 1 niejasna fraza |
| 4 | Redundant knowledge | OK | 0 nadmiarowych akapitów |
| 5 | Rule ordering | OK | „Hard Rules” zaraz po jednym zdaniu kontekstu; brak INTRO, odwołania na końcu |

## Findings

### 1. Length — OK

- 23 niepuste linie (32 linie, 9 pustych, bez separatorów `---`). Zastrzeżenie z karty „przed” (długość linii) już nie dotyczy: najdłuższa linia `:32` ma 60 słów, po `fold -w 100 -s` plik ma 48 niepustych linii.

### 2. Direct snippets — OK

- Brak bloków ogrodzonych i wieloliniowego kodu w linii; kod w linii to ścieżki i przykłady poleceń (`:19`, `:20`), których skill nie oznacza.

### 3. Precise language — WARN

- `REPOSITORY_GUIDELINES.md:8` — "Flag code that contradicts the PRD; never resolve it silently" — nadal nie mówi, gdzie i w jakiej formie agent zgłasza sprzeczność, więc recenzent nie sprawdzi tego w diffie (to samo ustalenie co w karcie „przed”, `:8`; druga połowa zdania „never resolve it silently” jest sprawdzalna). → „Gdy kod przeczy `context/foundation/prd.md`, nie zmieniaj w tej zmianie ani kodu, ani PRD: zapisz sprzeczność (FR, `path:line` kodu, cytat z PRD) w `context/changes/<id>/plan.md` jako pytanie do właściciela i czekaj na jego decyzję” (założenie: pytania do właściciela w `plan.md`; potwierdzić, jeśli właściciel woli komentarz w issue).
- Sprawdzone i niezaliczone jako niejasne:
  - `:13` „set on production just before its merge” — krok operacyjny, nie intencja jakościowa; doprecyzowany w `.railway/CLAUDE.md:9` („while nothing else merges”), do którego linia odsyła.
  - `:15` „Comment on it at start, milestones, blockers” — wylicza konkretne zdarzenia; „milestones” jest szerokie, ale sprawdzalne w historii issue.
  - `:32` „rules needed before opening any file, and enforced by no test” — kryterium, które recenzent stosuje do dopisanej zasady (czy obowiązuje w całym repo, czy pilnuje jej test); dalej liczbowy limit „≤ 250 words”.

### 4. Redundant knowledge — OK

- Żaden akapit nie przechodzi testów „bez zaskoczenia”, „definicji” ani „zapachu tutoriala”: każda zasada dotyczy tego repozytorium (`context/`, FR-032, komendy operatora, `preserve()`/`variables.ignore`, okno 00:30–01:30 UTC, `feature/<change-id>`). Sprawdzone pod testem „mogłoby być linkiem”:
  - `:3` — jedno zdanie (29 słów) o tym, czym jest system i z czego się składa; orientacja, nie kopia README.
  - `:11`, `:13` — zasada w jednym zdaniu plus odnośnik do pliku katalogu (`sources/CLAUDE.md`, `.railway/CLAUDE.md`); zasada musi być w pliku głównym, bo obowiązuje także poza katalogiem (np. zmienna ustawiona ręcznie w Railway, bez edycji `.railway/`).
  - `:19`–`:20` — wybór poleceń bramek (4 z `scripts` w `szczur-radar-web/package.json` i `./mvnw -B verify`) z odnośnikiem do pełnej listy, a nie opis skryptów jak przed (`:31`, `:33`, `:35` karty „przed”). Granica testu „mogłoby być linkiem”, nie liczę jako nadmiarowe: plik mówi, które skrypty są bramkami, czego `package.json` nie mówi.
  - `:24`–`:28` — **REFERENCE**: mapa ścieżek do plików z zasadami, czyli dokładnie to, co skill zaleca. Ścieżki są w backtickach, nie jako import `@` — to zamierzone: `@` w Claude Code wczytałby je do każdej sesji, a plik katalogu ładuje się sam przy pracy w swoim katalogu.
- Nakładanie się z plikami katalogów sprawdzone `grep`: jedyne powtórzenia to `:12` „local keys come only from the shell” (`szczur-radar-api/CLAUDE.md:18`, `measurement/CLAUDE.md`) i `:13` (`.railway/CLAUDE.md:8`–`:9`); w obu przypadkach plik główny trzyma zasadę przekrojową, a plik katalogu jej szczegół.

### 5. Rule ordering — OK

**5a. Bieżąca struktura**

```
Current order:
1. # Repository Guidelines        (line 1)
2. ## Hard Rules                  (line 5)
3. ## Commands                    (line 17)
4. ## Where the rules live        (line 22)
5. ## Keeping this file small     (line 30)
```

**5b. Komentarz**

1. `# Repository Guidelines` (`:1`–`:3`) — **USEFUL**: jedno zdanie kontekstu, bez powitania i misji.
2. `## Hard Rules` (`:5`–`:15`) — **CRITICAL**: `context/` nietykalne, priorytet FR i sprzeczność z PRD (`:8` także **VAGUE**, kontrola 3), FR-032, brak rejestracji, granica nowego źródła, sekrety, zmienne Railway, merge tylko przez człowieka z oknem nocnym i `RUNNING`, gałąź/PR/issue.
3. `## Commands` (`:17`–`:20`) — **USEFUL** + **REFERENCE**: dwie linie bramek z odnośnikami.
4. `## Where the rules live` (`:22`–`:28`) — **REFERENCE**: mapa plików katalogów, README narzędzi i `deploy-plan.md`.
5. `## Keeping this file small` (`:30`–`:32`) — **USEFUL**: zasada utrzymania pliku (co tu wolno dopisać, dokąd idzie reszta).

Kolejność jest poprawna: twarde zasady zaczynają się w linii 5 (słowo ~35) i kończą w linii 15, polecenia i odwołania są niżej, zasada przeciw rozrostowi na końcu, gdzie uwaga modelu znów rośnie. Wszystkie reguły nośne, które w karcie „przed” były rozproszone w środku pliku (zakaz merge przy `RUNNING` i w oknie 00:30–01:30 UTC, zmienne Railway, sekrety produkcji), są teraz w „Hard Rules”. Reguły, które przeszły do plików katalogów (Flyway fix-forward, deny-by-default, `/internal/**`), czyta agent pracujący w danym katalogu.

**5c. Proponowana kolejność**

Kolejność jest poprawna; nie jest potrzebne przetasowanie.

**5d. Decyzja**

5c nie dało propozycji, więc skill nie zadaje pytania. Zgodnie z poleceniem: **„Nie, pozostaw sugestię tylko w raporcie”** — plik nie został edytowany.

**5e. Przypomnienie o zmianie atomowej**

> **Przetestuj każdą zmianę w następnej sesji agenta.** Zmiana kolejności pliku zasad zmienia kształt kontekstu — jej wpływ na zachowanie agenta ujawni się dopiero przy kolejnym wykonaniu rzeczywistego zadania. Wprowadzaj zmiany pojedynczo (atomowo): zmień kolejność, następnie uruchom reprezentatywne zadanie, a potem przejdź do kolejnej zmiany (podziału, usunięcia duplikatów, przepisania). Łączenie wielu zmian strukturalnych uniemożliwia przypisanie zmiany zachowania do konkretnej edycji.

## Top 3 actions

1. Uruchomić zadanie porównawcze na tej wersji (faza 4, krok 2, `evidence/representative-task.md`), zanim plik zmieni się dalej: ta zmiana połączyła podział, usunięcie powtórzeń i nową kolejność w jednym kroku, więc jedynym dowodem wpływu na zachowanie agenta jest porównanie przed/po (kontrola 5, krok 5e).
2. Doprecyzować `REPOSITORY_GUIDELINES.md:8` „Flag code that contradicts the PRD”: gdzie i w jakiej formie zgłosić sprzeczność (propozycja w kontroli 3). To jedyny werdykt poniżej OK i przechodzi bez zmian z karty „przed”.
3. Pliki sąsiednie: `pipeline/CLAUDE.md` (14 607 słów), `sources/CLAUDE.md` (2 529) i `llm/CLAUDE.md` (1 701), wskazane w mapie `:24`, łamią limit „≤ 250 words” z `:32`. Przejrzeć je tym samym skillem osobno i odchudzić w zapowiedzianej osobnej zmianie (`plan.md`, `slim-pipeline-claude-md`).

---

## Liczby

| Miara | Polecenie | Przed (`af970483`) | Po (`13077e89`) |
|---|---|---|---|
| Słowa | `wc -w REPOSITORY_GUIDELINES.md` | 15 444 | 397 |
| Bajty | `wc -c REPOSITORY_GUIDELINES.md` | 105 161 | 3 375 |
| Nazwy etapów | `grep -o "S-[0-9]*\|F-0[0-9]" REPOSITORY_GUIDELINES.md \| wc -l` | 148 | 1 |

Jedyne trafienie „po” to `S-` z wzorca `S-NN` w `:15` (konwencja nazwy issue slice'a, nie nazwa etapu). Pomocniczo: 32 linie, 23 niepuste (przed: 99 i 84), 48 niepustych linii po `fold -w 100 -s` (przed: 1138); najdłuższa linia `:32` 60 słów (przed: `:16` 3285).

## Porównanie

| Kontrola | Przed | Po |
|---|---|---|
| 1. Length | OK (84 niepuste linie; po złamaniu na 100 znaków 1138) | OK (23 niepuste linie; po złamaniu 48) |
| 2. Direct snippets | OK (0) | OK (0) |
| 3. Precise language | WARN (1: `:8` „flag it”) | WARN (1: `:8` „Flag code that contradicts the PRD”) |
| 4. Redundant knowledge | FAIL (12 nadmiarowych akapitów) | OK (0) |
| 5. Rule ordering | WARN (reguły nośne zakopane po ~6 000–13 000 słów) | OK (wszystkie reguły nośne w „Hard Rules”, linie 5–15) |

Żaden werdykt nie jest gorszy niż przed; kontrola 5 ma OK.
