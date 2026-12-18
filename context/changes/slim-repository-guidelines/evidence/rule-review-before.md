# Karta przed zmianą: przegląd zasad `REPOSITORY_GUIDELINES.md`

- Data: 2026-12-18
- Commit bazowy: `af970483` (M-5: zamknięcie kamienia milowego (roadmapa v6.3) (#221))
- Narzędzie: skill `10x-rule-review` (`.claude/skills/10x-rule-review/SKILL.md`), 5 kontroli, werdykty OK / WARN / FAIL
- Plik: `REPOSITORY_GUIDELINES.md` (99 linii, 84 niepuste), nieedytowany. W kroku 5d wybrano „Nie, pozostaw sugestię tylko w raporcie”.

---

# Rule Review — REPOSITORY_GUIDELINES.md

**Overall:** Treść jest specyficzna dla projektu i bez bloków kodu, ale plik ma 15 444 słowa w 84 bardzo długich liniach (dwie linie mają 3285 i 2660 słów). Większość tekstu powtarza zagnieżdżone `CLAUDE.md`, README narzędzi, runbooki `deploy-plan.md` i reguły pilnowane przez testy. Krytyczne zasady leżą rozproszone w środku pliku. Trzeba go podzielić i zastąpić powtórzenia odwołaniami.

## Scorecard

| # | Check | Verdict | Score |
|---|----------------------|---------|-------|
| 1 | Length | OK | 84 niepuste linie (wg tabeli skilla; miara nie widzi długości linii, zob. ustalenia) |
| 2 | Direct snippets | OK | 0 oznaczonych bloków |
| 3 | Precise language | WARN | 1 niejasna fraza |
| 4 | Redundant knowledge | FAIL | 12 nadmiarowych akapitów |
| 5 | Rule ordering | WARN | „Hard Rules” na górze, ale reguły nośne zakopane w środku po ~6 000–13 000 słów opisu modułów |

## Findings

### 1. Length — OK

- 84 niepuste linie (99 linii, 15 pustych, bez linii-separatorów `---`). Według tabeli skilla (0–200) werdykt to OK.
- Uwaga do miary: skill liczy linie, a ten plik trzyma akapity w jednej linii. `REPOSITORY_GUIDELINES.md:16` ma 3285 słów, `:57` ma 2660, `:17` ma 1627, `:46` ma 640. Po złamaniu na 100 znaków (`fold -w 100 -s`) plik ma 1138 niepustych linii, czyli zakres FAIL (501+). Uzasadnienie kontroli („długie pliki zasad wypierają prompt użytkownika z okna kontekstu”) dotyczy tego pliku w pełni: 105 161 bajtów ładuje się do każdej sesji przez `@REPOSITORY_GUIDELINES.md` w `CLAUDE.md` i `AGENTS.md`. Werdykt OK wynika tylko z litery tabeli; porównanie „przed/po” prowadzić po liczbach z sekcji „Liczby”.
- Sugestie skilla dla tego wymiaru i tak mają zastosowanie (zob. Kontrola 4 i Top 3):
  - podzielić zasady obszarów na zagnieżdżone pliki bliżej kodu (`szczur-radar-api/CLAUDE.md`, `szczur-radar-web/CLAUDE.md`, istniejące `pipeline/CLAUDE.md`, `sources/CLAUDE.md`, `llm/CLAUDE.md`, `agents/assessor/CLAUDE.md`, `measurement/CLAUDE.md`);
  - zastąpić zduplikowaną dokumentację odwołaniami `@` do plików kanonicznych;
  - usunąć zasady, których nie wiąże powtarzający się błąd agenta.

### 2. Direct snippets — OK

- Brak bloków ogrodzonych potrójnymi backtickami i brak wieloliniowego kodu w linii. Kod w linii to wyłącznie nazwy plików, klas, zmiennych i przykłady poleceń (`./mvnw -B verify`, `npm run visual:docker`), których skill nie oznacza.

### 3. Precise language — WARN

- `REPOSITORY_GUIDELINES.md:8` — "If code contradicts `context/foundation/prd.md`, flag it" — nie mówi, gdzie i jak zgłosić, więc recenzent nie sprawdzi tego w diffie. → „Jeśli kod przeczy `context/foundation/prd.md`, nie zmieniaj ani kodu, ani PRD w tej zmianie: zapisz sprzeczność (FR, `path:line` kodu, cytat z PRD) w `context/changes/<id>/plan.md` w sekcji pytań do właściciela i zatrzymaj się na jego decyzję” (założenie: sekcja pytań w `plan.md`; potwierdzić, jeśli właściciel woli komentarz w issue).
- Sprawdzone i niezaliczone jako niejasne: `:95` „Keep each issue … in sync with reality” (operacjonalizują je punkty `:96`–`:98`), `:47` „each test is named after the risk it guards” (sprawdzalne w review nazwy testu), `:60` „never an update only to make CI green” (wymóg opisu zmienionych grup baseline'ów w treści PR czyni to sprawdzalnym), `:79` „suspiciously empty database” (zdefiniowane w nawiasie).

### 4. Redundant knowledge — FAIL

Treść nie jest wiedzą z danych treningowych ani tutorialem: niemal każde zdanie dotyczy tego repozytorium. Oznaczone akapity nie przechodzą testu „mogłoby być linkiem” (powtarzają plik kanoniczny, często sam wskazany w tym samym akapicie) albo testu „domyślnego zachowania narzędzia” (opisują regułę, którą test lub skrypt i tak wymusza z własnym komunikatem błędu).

- `REPOSITORY_GUIDELINES.md:16` — opis `szczur-radar-api/` po pakietach (3285 słów): nazwy tekstów SQL, algorytmy listy postów, katalogu celów, przeglądu dnia, kanału alarmów, podsumowania nocy. Powtarza zagnieżdżone `pipeline/CLAUDE.md` (14 607 słów), `sources/CLAUDE.md`, `llm/CLAUDE.md`, `agents/assessor/CLAUDE.md` i `szczur-radar-api/README.md` (sam akapit odsyła do nich: „see its `CLAUDE.md`”). → zastąpić odwołaniem `@`: jedna linia na pakiet + `@szczur-radar-api/src/main/java/pl/szczurradar/api/<pakiet>/CLAUDE.md`; opis `posts/` (którego nie ma w żadnym zagnieżdżonym pliku) przenieść do nowego `posts/CLAUDE.md`. Zostawić w pliku głównym tylko reguły przekrojowe: `ddl-auto=none` + migracja Flyway dla każdej zmiany encji, enum zamiast wolnych stringów, `CHECK` na kolumnie enumu, kod pomiarowy tylko w `src/test/.../measurement/`.
- `REPOSITORY_GUIDELINES.md:17` — opis `szczur-radar-web/` trasa po trasie (1627 słów): teksty komunikatów, klucze adresu, focus, kolejność markerów filtrów. To kontrakt E2E z `context/foundation/ui-design.md` („Kontrakt dla testów E2E”) i zachowanie widoczne w `src/router/`, `src/feedFilter.ts`, `src/targetsQuery.ts`, `src/overviewQuery.ts`. → zastąpić odwołaniem `@context/foundation/ui-design.md` + nowy `szczur-radar-web/CLAUDE.md` z mapą tras; w pliku głównym zostawić tylko FR-032 (już w `:9`) i zasadę „brak biblioteki store”.
- `REPOSITORY_GUIDELINES.md:20`–`:25` — opisy `tools/db-backup/`, `pipeline-trigger/`, `healthchecks/`, `ci-runner/`, `deploy-gate/`, `design-check/`; każdy kończy się „See its `README.md`” i streszcza ten README. → zastąpić odwołaniem: jedna linia celu + `@tools/<narzędzie>/README.md`. Zostawić w pliku głównym dwie reguły z konsekwencją w CI: „migracja dodająca tabelę klasyfikuje ją w `tools/db-backup/tables.sh` w tym samym PR” (`:20`) i „zmiana `RunState`/statusu runu zmienia razem fixture, stub i `trigger.sh`” (`:21`).
- `REPOSITORY_GUIDELINES.md:31`, `:33` — budowa i uruchomienie obrazu API, komendy operatora: powtarzają `szczur-radar-api/README.md` (sekcja „Komendy operatora”, linia 178), do którego odsyła sam `:33`. → zastąpić `@szczur-radar-api/README.md`; zostawić „link aktywacyjny to sekret, nigdy w issue ani logu”.
- `REPOSITORY_GUIDELINES.md:35` — polecenia frontendu: powtarzają `scripts` z `szczur-radar-web/package.json` i `context/foundation/test-stack.md`. → zastąpić `@szczur-radar-web/package.json`; zostawić jedną pułapkę: `visual:*` tylko przez Docker linux/amd64.
- `REPOSITORY_GUIDELINES.md:44` — `PostSeeds` i `ReadCostProbe` (379 słów): powtarza `measurement/CLAUDE.md`, `measurement/README.md` i Javadoc `PostSeeds`. → zastąpić odwołaniem `@szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md`; zostawić regułę „test zapisujący ocenę z pominięciem `PostTransitions.record` musi zapisać fakty przez `PostSeeds`”.
- `REPOSITORY_GUIDELINES.md:45` — scenariusze PR-env (`PrEnvScenariosIT`): procedura nagrywania powtarza `src/test/resources/fixtures/llm/scenario-days/README.md` (akapit sam odsyła: „details in the directory's `README.md`”). → zastąpić odwołaniem; zostawić „krok weryfikacji PR env, który fake'i odtworzą, dodaje się jako scenariusz, nie klika”.
- `REPOSITORY_GUIDELINES.md:46` — katalog `src/contract/` (640 słów): mechanika `shapes.test.ts`, `ContractVariantsTest`, `SpaRulesTest`, `rules.test.ts`, `mockApi.test.ts`. Narzędzie wykrywa każde naruszenie i nazywa brakujący element; proza powtarza komunikaty testów. → zachować tylko wyzwalacze („nowe pole rekordu odpowiedzi → plik JSON + próbka + typ TS w tym samym PR”, „nowa trasa `/api/` czytana przez SPA → wpis w `ContractRegistry.SHAPES`”, „brak `?:` w typach odpowiedzi”), resztę przenieść do `szczur-radar-web/src/contract/README.md` (nowy) i odwołać się przez `@`.
- `REPOSITORY_GUIDELINES.md:48`, `:49` — testy wizualne F-06 (przełączniki Chromium, fonty, CDP) i PIT (lista klas, historia flaky dyspozytora): powtarzają `playwright.visual.config.ts` (komentarze), `context/foundation/test-stack.md` i profil `mutation` w `szczur-radar-api/pom.xml`; `baselines.spec.ts` i `SurvivingMutantsTest` wymuszają reguły same. → zastąpić odwołaniami; zostawić „zmiana wyglądu aktualizuje baseline'y w tym samym PR”, „nowy test czekający na wątki trzymać poza PIT” (to reguła z incydentem 2026-12-02/10/12 — zachować z datą).
- `REPOSITORY_GUIDELINES.md:56`, `:57` — tokeny i katalog komponentów (`:57`: 2660 słów, propsy i zachowanie każdego komponentu). Kod komponentów w `src/components/` i strona `/kitchen-sink` są źródłem; `styleContract.test.ts` i `design-check app` wymuszają tokeny. → zastąpić `@szczur-radar-web/src/components/` + `@context/foundation/ui-design.md`; zostawić jedną regułę: „przed napisaniem przycisku/ikony/komunikatu/… w widoku sprawdź `src/components/`; nowy wspólny komponent idzie tam i na kitchen sink”.
- `REPOSITORY_GUIDELINES.md:60` — lista trybów i danych `dev/mock-api.js`: powtarza nagłówek mocka (`szczur-radar-web/dev/mock-api.js:8` i dalej), na który akapit sam wskazuje („its modes and the procedure are in its header”). → zastąpić `@szczur-radar-web/dev/mock-api.js`.
- `REPOSITORY_GUIDELINES.md:69`, `:70`, `:71`, `:74`–`:77`, `:79`–`:82`, `:83` — CI (lista jobów), runnery, monitor zewnętrzny, deploy guard, watchdog, codzienny przebieg, kanał alarmów, backup, klucze źródeł: powtarzają `.github/workflows/ci.yml` i sekcje runbooka `context/deployment/deploy-plan.md` (F-01 linia 254, S-05 linia 460, S-06 linia 728, `self-hosted-pr-runner` linia 876, S-14 linia 906, F-04 linia 1186, `deploy-verification-hardening` linia 1479, S-34 linia 2281), do których akapity same odsyłają („Runbook: …”). → zastąpić odwołaniami do sekcji; zostawić reguły nośne: nie mergować przy `RUNNING` i w oknie 00:30–01:30 UTC (`:73`, `:76`), brak path-filter w `ci.yml` (`:69`), ręcznie ustawiona zmienna potrzebuje wzorca w `variables.ignore` lub `preserve()` (`:84`), `LLM_API_KEY` produkcji nigdy w CI/PR env (`:86`).

### 5. Rule ordering — WARN

**5a. Bieżąca struktura**

```
Current order:
1. # Repository Guidelines                              (line 1)
2. ## Hard Rules                                        (line 5)
3. ## Project Structure & Module Organization           (line 14)
4. ## Build, Test, and Development Commands             (line 28)
5. ## Coding Style & Testing                            (line 37)
6. ## UI (szczur-radar-web)                             (line 53)
7. ## Deployment                                        (line 63)
8. ## Workflow: branches, PRs and GitHub issues         (line 88)
```

**5b. Komentarz**

1. `# Repository Guidelines` (`:1`–`:3`) — **USEFUL**: 57 słów kontekstu (co robi system, dwa moduły + job). Bez nadmiaru INTRO.
2. `## Hard Rules` (`:5`) — **CRITICAL**: `context/` nietykalne, sprzeczność z PRD, FR-032, brak rejestracji, granica nowego źródła, priorytet FR. Dobrze na górze; `:11` (115 słów rejestracji źródła) jest szczegółem, nie zakazem.
3. `## Project Structure & Module Organization` (`:14`) — **REDUNDANT** (Kontrola 4: `:16`, `:17`, `:20`–`:25`) z wplecionymi regułami **CRITICAL** (`ddl-auto=none` + migracja na każdą zmianę encji, `CHECK` dla enumu w bazie, `tables.sh`). 5 619 słów, czyli 36% pliku.
4. `## Build, Test, and Development Commands` (`:28`) — **USEFUL** + **REFERENCE** w połowie (`:31`, `:33`, `:35` powtarzają README / `package.json`); zawiera **CRITICAL** `:32` (Flyway fix-forward) i `:33` (link aktywacyjny to sekret).
5. `## Coding Style & Testing` (`:37`) — mieszanka: **CRITICAL** `:41`–`:42` (deny-by-default, `PUBLIC_ROUTES`, `/internal/**`), **USEFUL** `:39`, `:43`, `:50`, **REDUNDANT** `:44`–`:49`.
6. `## UI (szczur-radar-web)` (`:53`) — **USEFUL** `:55`, `:58`, `:59`, `:61`, **REDUNDANT** `:56`, `:57`, `:60`. 3 699 słów.
7. `## Deployment` (`:63`) — **CRITICAL** `:68` (API bez publicznej domeny), `:69` (bez path-filter), `:73`/`:76` (zakaz merge przy `RUNNING` i w nocy), `:84`, `:86`; **REDUNDANT** runbooki `:70`–`:71`, `:74`–`:77`, `:79`–`:83`.
8. `## Workflow: branches, PRs and GitHub issues` (`:88`) — **CRITICAL**: tylko człowiek merguje do `main` (= deploy produkcyjny), gałąź z świeżego `origin/main`, issue zamykane dopiero po weryfikacji na produkcji. Na samym końcu pliku (dobra pozycja w „uwadze w kształcie U”).

Problem strukturalny: plik ma tylko 99 linii, więc kryterium FAIL skilla („krytyczne zasady po linii 200”) nie zachodzi literalnie, ale pozycja w kontekście jest inna niż numer linii. „Hard Rules” kończą się na słowie ~295; potem 5 619 słów opisu modułów (`:16`–`:17`) i dopiero od słowa ~6 080 zaczynają się reguły nośne rozproszone po trzech sekcjach: Flyway fix-forward (`:32`, słowo ~6 080; linia ~468 po złamaniu na 100 znaków), deny-by-default (`:41`, słowo ~6 457; linia ~502), `/internal/**` (`:42`), zakaz merge przy `RUNNING` (`:73`, słowo ~13 382; linia ~1000) i w oknie nocnym (`:76`, słowo ~13 959), zmienne Railway (`:84`, `:86`). To środek długiego kontekstu, gdzie uwaga modelu jest najsłabsza. Część reguł krytycznych jest na górze (Hard Rules) i na końcu (Workflow), część zakopana — stąd WARN.

**5c. Proponowana kolejność**

```
Proposed order:
1. # Repository Guidelines + 2–3 zdania kontekstu   (was: line 1–3)        ← kept
2. ## Hard Rules                                    (was: line 5)          ← kept; :11 skrócić do zakazu + @sources/CLAUDE.md
3. ## Merge & deploy safety                         (new, z line 68, 69, 73, 76, 84, 86, 90) ← moved to top
4. ## Security & API rules                          (was: line 41–42)      ← moved up
5. ## Persistence & migrations                      (was: line 16 fragment + line 32, 20 tables.sh) ← moved up
6. ## Build, Test, and Development Commands         (was: line 28)         ← kept, replace :31/:33/:35 with @README / @package.json
7. ## Contracts & tests (wyzwalacze)                (was: line 39–50)      ← kept, skrócone do wyzwalaczy + @refs
8. ## UI                                            (was: line 53)         ← kept, :56/:57/:60 → @refs
9. ## Workflow: branches, PRs and GitHub issues     (was: line 88)         ← kept at bottom
10. ## Module map (odwołania @)                     (was: line 14–25)      ← moved to bottom, jedna linia + @CLAUDE.md/@README.md na moduł
—   ## Deployment runbooks (line 70–71, 74–77, 79–83) ← remove from file, replace with @context/deployment/deploy-plan.md sections
```

**5d. Decyzja**

Wybrana opcja: **„Nie, pozostaw sugestię tylko w raporcie”**. Plik nie został edytowany (zmiana kolejności należy do fazy 2–3 planu `slim-repository-guidelines`).

**5e. Przypomnienie o zmianie atomowej**

> **Przetestuj każdą zmianę w następnej sesji agenta.** Zmiana kolejności pliku zasad zmienia kształt kontekstu — jej wpływ na zachowanie agenta ujawni się dopiero przy kolejnym wykonaniu rzeczywistego zadania. Wprowadzaj zmiany pojedynczo (atomowo): zmień kolejność, następnie uruchom reprezentatywne zadanie, a potem przejdź do kolejnej zmiany (podziału, usunięcia duplikatów, przepisania). Łączenie wielu zmian strukturalnych uniemożliwia przypisanie zmiany zachowania do konkretnej edycji.

## Top 3 actions

1. Wynieść opisy modułów i komponentów (`REPOSITORY_GUIDELINES.md:16`, `:17`, `:57` — razem 7 572 słowa, 49% pliku) do zagnieżdżonych `CLAUDE.md` przy kodzie (`szczur-radar-api/…/posts/CLAUDE.md`, `szczur-radar-web/CLAUDE.md`, istniejące `pipeline/`, `sources/`, `llm/`, `agents/assessor/`) i zostawić w pliku głównym mapę modułów z odwołaniami `@` (Kontrole 1 i 4).
2. Zebrać reguły nośne rozproszone w środku (`:32`, `:41`, `:42`, `:68`, `:69`, `:73`, `:76`, `:84`, `:86`) w sekcje tuż pod „Hard Rules” (Kontrola 5).
3. Zastąpić runbooki i opisy narzędzi (`:20`–`:25`, `:31`, `:33`, `:35`, `:44`–`:49`, `:60`, `:69`–`:83`) jednoliniowymi odwołaniami do `tools/*/README.md`, `szczur-radar-api/README.md`, `package.json`, `dev/mock-api.js` i sekcji `context/deployment/deploy-plan.md`, zostawiając w pliku tylko wyzwalacze („gdy robisz X, zmień też Y”) (Kontrola 4).

Dodatkowo (Kontrola 3): doprecyzować `:8` „flag it” — gdzie i w jakiej formie agent zgłasza sprzeczność z PRD.

---

## Liczby

| Miara | Polecenie | Wynik |
|---|---|---|
| Słowa | `wc -w REPOSITORY_GUIDELINES.md` | 15 444 |
| Bajty | `wc -c REPOSITORY_GUIDELINES.md` | 105 161 |
| Nazwy etapów | `grep -o "S-[0-9]*\|F-0[0-9]" REPOSITORY_GUIDELINES.md \| wc -l` | 148 |

Pomocniczo (nie wymagane przez skill): 99 linii, 84 niepuste, 1138 niepustych linii po `fold -w 100 -s`; najdłuższe linie: `:16` 3285 słów, `:57` 2660, `:17` 1627, `:46` 640, `:48` 479, `:76` 433.
