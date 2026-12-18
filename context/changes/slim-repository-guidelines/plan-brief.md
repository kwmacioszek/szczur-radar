# Odchudzenie zasad repozytorium — brief planu

> Full plan: `context/changes/slim-repository-guidelines/plan.md`

## What & Why

`REPOSITORY_GUIDELINES.md` ma 105 KB (ok. 15,4 tys. słów, ok. 26 tys. tokenów) i ładuje się w każdej sesji przez `@` w `CLAUDE.md` i `AGENTS.md`. Krytyczne zasady (merge, sekrety, okno nocne) giną w środku pliku, a sam plik rośnie z każdym slice'em. Zmiana sprowadza go do 200–400 słów skillami kursu 10xDevs i nie gubi żadnej zasady.

## Starting Point

Plik ma 84 bardzo długie linie. Inwentarz pakietów, trasy SPA, katalog komponentów i runbooki deployu w większości powtarzają `szczur-radar-api/README.md`, zagnieżdżone `CLAUDE.md` i `deploy-plan.md`. Z ok. 90 zasad ok. 42 pilnuje test lub CI, a ok. 48 nie pilnuje nic. Są w nim trzy błędy:
- odwołanie do bloku 10x-cli, w którym nie ma zasady o `context/archive/`;
- nieaktualna zasada o uwierzytelnianiu;
- ścieżka do zarchiwizowanego pliku.

`CLAUDE.md` i `AGENTS.md` mają dodatkowo bloki lekcji kursu.

## Desired End State

Plik główny ma 200–400 słów:
- Hard Rules na górze;
- 3–6 poleceń;
- mapę katalogów z odnośnikami;
- zasadę przeciw rozrostowi.

Ok. 10 nowych plików `CLAUDE.md` w katalogach (po 120–250 słów) niesie zasady i pułapki swojego katalogu. Claude Code ładuje taki plik, gdy agent dotyka pliku w tym katalogu. Opisy zostają w kodzie, README i `deploy-plan.md`. `CLAUDE.md` i `AGENTS.md` to sam `@REPOSITORY_GUIDELINES.md`.

## Key Decisions Made

| Decyzja | Wybór | Dlaczego |
| --- | --- | --- |
| Rozmiar pliku głównego | Ściśle 200–400 słów | Próg skilla `/10x-agents-md`, zgodny z duchem kursu |
| Narzędzie | `/10x-agents-md` z „Full regenerate”, `/10x-rule-review` przed i po | Pracę wykonują skille kursu, ich strażnicy są bramką |
| Zasady bez testu, które nie są Hard Rules | `CLAUDE.md` w katalogu ich plików (`.github/`, `.railway/`, `db/migration/`, `szczur-radar-api/`, `posts/`, `szczur-radar-web/` i 4 podkatalogi), po 120–250 słów | Zasada ładuje się wtedy, gdy agent dotyka tych plików |
| `posts/` i SPA | Nowe pliki tylko z regułami i pułapkami; opisy przez odnośniki do istniejących miejsc | Bez nowego źródła rozrostu; każdy fakt ma jedno miejsce |
| Bloki 10x-cli | Usunąć z `CLAUDE.md` i `AGENTS.md`, zostawić `@REPOSITORY_GUIDELINES.md` | Bloki były potrzebne tylko do lekcji |
| Brak utraty zasad | `mapping.md` zdanie po zdaniu: nowe miejsce, dowód testu (`path:line`) albo powód usunięcia | Wymóg właściciela; sprawdzane `grep`em |
| Zadanie porównawcze | „Pole `@Nullable` w odpowiedzi czytanej przez SPA + nowa trasa admina”, `claude -p` na starej i nowej wersji, ta sama lista kontrolna | Dotyka API, SPA, kontraktu i bezpieczeństwa, więc sprawdza ładowanie plików w katalogach |
| `pipeline/CLAUDE.md` | Poza zakresem, osobna zmiana tą samą metodą | Ładuje się tylko przy pracy w `pipeline/` |

## Scope

**W zakresie:**
- przepisanie `REPOSITORY_GUIDELINES.md`;
- ok. 10 nowych plików `CLAUDE.md` w katalogach;
- nieaktualne wiersze tabeli „Struktura” w README API;
- usunięcie bloków kursu;
- odwołania do pliku (Javadoc `MappedRoutes`, `sources/CLAUDE.md`, `deploy-plan.md`);
- `mapping.md` i dowody w `evidence/`.

**Poza zakresem:**
- `pipeline/CLAUDE.md` i inne istniejące pliki w katalogach;
- zmiana nazwy pliku;
- test lub krok CI pilnujący rozmiaru;
- przepisywanie `deploy-plan.md`, `ui-design.md` i README narzędzi;
- zmiany kodu i testów.

## Architecture / Approach

Najpierw punkt odniesienia (karta `/10x-rule-review` i zadanie porównawcze na starym pliku) oraz mapowanie każdego zdania do jednej z sześciu klas:

| Klasa | Miejsce |
| --- | --- |
| hard | plik główny |
| local | `CLAUDE.md` katalogu |
| enforced | odnośnik do testu |
| fact | istniejący dokument |
| history | `deploy-plan.md` lub archiwum |
| stale | usunięte z dowodem |

Potem pliki w katalogach, gdy stary plik jeszcze leży obok. Na końcu przepisanie pliku głównego i te same pomiary na nowej wersji. Kolejność gwarantuje, że żadna zasada nie zostaje bez miejsca w żadnym commicie.

## Phases at a Glance

| Faza | Co daje | Główne ryzyko |
| --- | --- | --- |
| 1. Punkt wyjścia i mapowanie | Karta przed, wynik zadania „przed”, `mapping.md` | Klasyfikacja `hard`/`local` przesądza, co agent zobaczy zawsze |
| 2. Pliki w katalogach | Ok. 10 plików `CLAUDE.md`, poprawione opisy | Przy 250 słowach skill może pominąć zasadę; łapie to `grep` z `mapping.md` |
| 3. Nowy plik główny | 200–400 słów, bez bloków kursu, poprawione odwołania | Hard Rules muszą zmieścić się w 400 słowach |
| 4. Weryfikacja | Karta po, porównanie zadania, kontrola ładowania | Odpowiedź `claude -p` różni się między uruchomieniami |

**Prerequisites:** gałąź `feature/slim-repository-guidelines` od aktualnego `origin/main`; działające `claude -p` lokalnie; nowe issue `slim-repository-guidelines: …`.
**Estimated effort:** ok. 2–3 sesje w 4 fazach; najwięcej pracy wymaga `mapping.md`.

## Open Risks & Assumptions

- **Ładowanie zagnieżdżonych plików.** Zakładamy, że Claude Code ładuje zagnieżdżony `CLAUDE.md` przy odczycie pliku w jego katalogu, także w katalogach z kropką (`.github/`, `.railway/`). Faza 4 to sprawdza.
- **Codex.** Nie rozwija `@` i nie czyta zagnieżdżonych `CLAUDE.md`. Właściciel pracuje w Claude Code, więc akceptujemy to ryzyko.
- **Deploy po merge'u.** Merge przebuduje API i SPA (watch patterns), więc nie wolno mergować przy przebiegu `RUNNING` ani w oknie 00:30–01:30 UTC.
- **Długość kontroli w `/10x-rule-review`.** Kontrola 1 liczy linie, więc przed zmianą daje OK. Porównanie rozmiaru opiera się na `wc -w`.

## Success Criteria (Summary)

- Plik główny ma ≤ 400 słów (z 15 444), a `/10x-rule-review` nie daje gorszego werdyktu w żadnej kontroli i OK w kolejności.
- Każde zdanie starego pliku ma potwierdzone miejsce w `mapping.md`.
- W zadaniu porównawczym nowa wersja wymienia nie mniej zasad z listy kontrolnej niż stara.
