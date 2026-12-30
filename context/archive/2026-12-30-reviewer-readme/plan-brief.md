# reviewer-readme: README dla osoby oceniającej — Plan Brief

> Full plan: `context/changes/reviewer-readme/plan.md`

## What & Why

Projekt (v0.5, M-5 zamknięty) będzie oceniany z zewnątrz do 2027-01-10. Osoba spoza projektu nie ma dziś jednego miejsca, z którego w kilka minut zrozumie, co produkt robi, jak jest zbudowany, prowadzony i sprawdzany oraz jak go zobaczyć (#223).

## Starting Point

`README.md` w korzeniu ma tylko instrukcję lokalnego uruchomienia na macOS. W repo nie ma zrzutów obecnego UI ani diagramu architektury. Atrapa API `szczur-radar-web/dev/mock-api.js` obsługuje wszystkie widoki, więc zrzuty można zrobić bez produkcji. W PRD jest `hard_deadline: "2027-01"`.

## Desired End State

Polski README prowadzi przez siedem sekcji: produkt ze zrzutami w obu motywach, architekturę (Mermaid i roadmapa SVG), prowadzenie projektu, sprawdzanie, dostęp i ograniczenia. Odsyła do istniejących dokumentów i ich nie kopiuje. Właściciel zatwierdza go na podglądzie GitHuba.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) |
| --- | --- | --- |
| Język README | polski | Dokumentacja projektu i kurs są po polsku. |
| Zrzuty | 5 widoków × 2 motywy, 1280×900, z atrapy, `docs/visuals/readme/` | Pokazują obecne UI bez danych produkcyjnych, a przepis pozwala je odświeżyć. |
| Układ zrzutów | tabela: jasny / ciemny | Oba motywy widać od razu, niezależnie od motywu GitHuba. |
| Diagram | Mermaid w README | GitHub go renderuje, a tekst łatwo zmienić. |
| Część o macOS | przeniesiona bez zmian do `docs/local-development.md` | README jest dla oceniającego, a instrukcja zostaje i README do niej odsyła. |
| Adres produkcji | nie w repo, tylko w formularzu oddania | Tak samo jak dane logowania konta demo. |
| PRD | edycja jednej linii `hard_deadline` → `"2027-01-10"` w miejscu | Drobna poprawka faktu bez przebiegu `/10x-prd`. |

## Scope

**In scope:** nowy `README.md`, 10 zrzutów z przepisem, `docs/local-development.md`, `hard_deadline` w PRD.

**Out of scope:** treść dokumentów, do których README odsyła, angielska wersja, zrzuty z produkcji, test README w CI, zmiany w kodzie.

## Architecture / Approach

Zrzuty przez `playwright-cli` na Vite dev z atrapą (przepis z nagłówka `mock-api.js`, ścieżki widoków z `visual/targets.ts`). README jest spisem treści z odnośnikami do `context/`, README modułów, testów, CI i `.railway/railway.ts`. Kontrola: skrypt sprawdzający względne odnośniki, grep bez sekretów, podgląd na GitHubie.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Zrzuty z atrapy | 10 PNG i przepis | Zrzut złapie stan ładowania albo zły motyw |
| 2. README | README i `docs/local-development.md` | Martwe kotwice albo kopiowanie treści |
| 3. PRD i podgląd | `hard_deadline`, zielone CI, ocena właściciela | Mermaid renderuje się inaczej niż lokalnie |

**Prerequisites:** `playwright-cli` z Chromium, `npm ci` w `szczur-radar-web`.
**Estimated effort:** ~1 sesja, 3 fazy.

## Open Risks & Assumptions

- Konto demo na instancji przygotowuje właściciel poza tą zmianą. README tylko o nim wspomina.
- Dane atrapy są demonstracyjne, więc zrzuty mają podpis, żeby nie udawały produkcji.

## Success Criteria (Summary)

- Oceniający w kilka minut znajduje w README odpowiedź na każdy punkt z #223.
- W repo nie ma adresu produkcji, danych logowania ani linków aktywacyjnych.
- Właściciel zatwierdził README na podglądzie GitHuba.
