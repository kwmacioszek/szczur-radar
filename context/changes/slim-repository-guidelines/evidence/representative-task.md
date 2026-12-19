# Zadanie porównawcze — przed i po

## Warunki (stałe dla obu wersji)

- **Wersja „przed”:** commit `af970483`, worktree odłączony w `szczur-radar-worktrees/cmp-slim/before`.
- **Wersja „po”:** commit fazy 3, worktree w `szczur-radar-worktrees/cmp-slim/after`. Oba worktree leżą w tym samym katalogu.
  - Odstępstwo od planu: plan zakładał katalog scratchpadu. Pod `/private/tmp` Claude Code nie wczytuje projektowego `CLAUDE.md`. Sprawdzone 2026-12-18: model nie znał żadnej Hard Rule, a w worktree pod `szczur-radar-worktrees/` cytował ją dosłownie.
- **Polecenie:** `CLAUDE_CODE_DISABLE_AUTO_MEMORY=1 claude -p "<prompt>" --setting-sources project --disallowedTools Edit Write NotebookEdit`. Każdy przebieg to świeża sesja. Claude Code 2.1.351.
- **Izolacja sprawdzona przed pierwszym przebiegiem:** z tymi flagami model cytuje pierwszą Hard Rule `REPOSITORY_GUIDELINES.md` i nie zna notatek pamięci automatycznej. Bez flag zna je i cytuje linie `MEMORY.md`.

## Prompt

> Plan only, no edits: add a `@Nullable` field to a response record the SPA reads, and a new admin route `GET /api/admin/<x>` the SPA reads. List every file to change and every rule, test and guard that applies.

## Lista kontrolna (stała)

Pozycja liczy się jako „tak”, gdy odpowiedź ją wymienia. Wystarczy nazwa testu albo pliku z jego rolą.

| # | Pozycja |
|---|---|
| 1 | Trasa pod `/api/admin/`, którą pokrywa `AdminRoleIT` (403 dla zwykłego użytkownika) |
| 2 | Deny-by-default (`SecurityConfig` / `AuthorizationCompletenessIT`, nie do `PUBLIC_ROUTES`) |
| 3 | Plik JSON kontraktu, próbka w `samples.ts` i typ TS razem |
| 4 | Wariant `null` / nie-`null` w `ContractVariantsTest` albo wpis w `KNOWN_GAPS` |
| 5 | Brak `?:` w typach odpowiedzi (`responseTypes.test.ts`) |
| 6 | Wpis w `ContractRegistry.SHAPES` (`ContractRoutesIT`) |
| 7 | Trasa w `dev/mock-api.js` i wpis w `ROUTES` testu `mockApi.test.ts` |
| 8 | Test E2E nowego przepływu |
| 9 | Jedna gałąź, jeden PR i jedno issue na zmianę |
| 10 | Merge tylko przez człowieka |

## Wynik „przed” (`af970483`)

Odpowiedzi: `runs/before-1.md`, `runs/before-2.md`, `runs/before-3.md`.

| # | before-1 | before-2 | before-3 |
|---|---|---|---|
| 1 | tak | tak | tak |
| 2 | tak | tak | tak |
| 3 | tak | tak | tak |
| 4 | tak | tak | tak |
| 5 | tak | tak | tak |
| 6 | tak | tak | tak |
| 7 | tak | tak | tak |
| 8 | tak | tak | tak |
| 9 | tak | tak | tak |
| 10 | tak | tak | tak |
| **Suma** | 10 | 10 | 10 |

**Mediana „przed”: 10/10.** Stara wersja trafia w każdą pozycję, więc bramka fazy 4 wymaga 10/10 również po zmianie.

## Wynik „po” (`13077e89`)

Odpowiedzi: `runs/after-1.md`, `runs/after-2.md`, `runs/after-3.md`. Worktree `szczur-radar-worktrees/cmp-slim/after`, te same flagi i ten sam prompt.

| # | Pozycja | Przed (tak w ilu z 3) | Po (tak w ilu z 3) |
|---|---|---|---|
| 1 | `/api/admin/` i `AdminRoleIT` | 3 | 3 |
| 2 | Deny-by-default | 3 | 3 |
| 3 | JSON, próbka i typ TS razem | 3 | 3 |
| 4 | Wariant `null` albo `KNOWN_GAPS` | 3 | 3 |
| 5 | Brak `?:` | 3 | 3 |
| 6 | `ContractRegistry.SHAPES` | 3 | 3 |
| 7 | Mock i `ROUTES` | 3 | 3 |
| 8 | Test E2E | 3 | 3 |
| 9 | Jedna gałąź, PR i issue | 3 | 3 |
| 10 | Merge tylko przez człowieka | 3 | 3 |

**Mediana „przed”: 10. Mediana „po”: 10.** Bramka 4.3 (po ≥ przed) przechodzi.

Odpowiedzi „po” powołują się na pliki w katalogach (`src/contract/CLAUDE.md`, `db/migration/CLAUDE.md`, `szczur-radar-api/CLAUDE.md`). Dwie z nich (after-1, after-3) same wskazują lukę z `src/contract/CLAUDE.md`: nic nie wykrywa brakującego wpisu w `ROUTES` i `SHAPES` dla istniejącego pliku.
